#import <AppKit/AppKit.h>
#import <Security/Security.h>
#include "macapk/account_protocol.h"
#include "macapk/account_installation.h"
#include <jni.h>
#include <pwd.h>
#include <sys/stat.h>
#include <libproc.h>
#include <mutex>
#include "macapk/isolated_guest.h"

static bool AccountServerTrusted(int socket) {
    pid_t pid = 0; socklen_t length = sizeof(pid);
    uid_t uid; gid_t gid;
    if (getpeereid(socket, &uid, &gid) || uid != getuid()
            || getsockopt(socket, SOL_LOCAL, LOCAL_PEERPID, &pid, &length)) return false;
    NSDictionary* attributes = @{(__bridge NSString*)kSecGuestAttributePid:@(pid)};
    SecCodeRef peer = nullptr; SecStaticCodeRef installed = nullptr;
    NSString* executable = @"/Library/Application Support/Mac.apk/ProtectedAccounts/Resources/macapk-accounts";
    // The broker validates the entire dependency tree before opening Keychain.
    if (!macapk_accounts::ProtectedNode(std::filesystem::path(executable.UTF8String))) return false;
    NSURL* path = [NSURL fileURLWithPath:executable];
    if (SecCodeCopyGuestWithAttributes(nullptr, (__bridge CFDictionaryRef)attributes, kSecCSDefaultFlags, &peer)) return false;
    CFDictionaryRef liveInfo = nullptr, fileInfo = nullptr;
    bool trusted = false;
    if (!SecStaticCodeCreateWithPath((__bridge CFURLRef)path, kSecCSDefaultFlags, &installed)
            && !SecStaticCodeCheckValidity(installed, kSecCSStrictValidate | kSecCSCheckAllArchitectures, nullptr)
            && !SecCodeCheckValidity(peer, kSecCSStrictValidate, nullptr)
            && !SecCodeCopySigningInformation(peer, kSecCSSigningInformation, &liveInfo)
            && !SecCodeCopySigningInformation(installed, kSecCSSigningInformation, &fileInfo)) {
        NSData* actual = (__bridge NSData*)CFDictionaryGetValue(liveInfo, kSecCodeInfoUnique);
        NSData* expected = (__bridge NSData*)CFDictionaryGetValue(fileInfo, kSecCodeInfoUnique);
        trusted = actual && expected && [actual isEqualToData:expected];
    }
    if (liveInfo) CFRelease(liveInfo); if (fileInfo) CFRelease(fileInfo);
    if (installed) CFRelease(installed); CFRelease(peer);
    return trusted;
}

namespace {
int accountChannel = -1;
std::mutex channelMutex;
std::string isolatedBinaryRoot, isolatedHome;
}
namespace macapk {
const std::string& IsolatedBinaryRoot() { return isolatedBinaryRoot; }
const std::string& IsolatedHome() { return isolatedHome; }
int PrepareIsolatedGuest(int argc, char** argv, std::vector<std::string>& arguments) {
    @autoreleasepool {
        SecCodeRef self = nullptr; CFDictionaryRef info = nullptr;
        if (SecCodeCopySelf(kSecCSDefaultFlags, &self)) return -1;
        OSStatus status = SecCodeCopySigningInformation(self, kSecCSSigningInformation, &info);
        NSDictionary* entitlements = !status ? ((__bridge NSDictionary*)info)[(__bridge NSString*)kSecCodeInfoEntitlementsDict] : nil;
        if (status) { if (info) CFRelease(info); CFRelease(self); return -1; }
        bool sandboxed = [entitlements[@"com.apple.security.app-sandbox"] boolValue];
        if (info) CFRelease(info); CFRelease(self);
        if (!sandboxed) return 0;
        NSBundle* bundle = NSBundle.mainBundle;
        NSString* path = bundle.bundlePath;
        NSString* guests = @"/Library/Application Support/Mac.apk/ProtectedAccounts/Guests/";
        if (![path hasPrefix:guests] || ![bundle.infoDictionary[@"MacApkProtectedGuest"] boolValue]
                || !macapk_accounts::ProtectedNode(std::filesystem::path(path.UTF8String))) return -1;
        // A pinned Dock item has no private bootstrap FD. Ask LaunchServices
        // to enter the canonical manager, which re-verifies the installed APK
        // and creates the authenticated session; never load guest code here.
        if (argc == 1) {
            NSString* base=bundle.infoDictionary[@"MacApkBaseApk"];
            if (![base isKindOfClass:NSString.class] || ![base.lastPathComponent isEqual:base] || ![base.pathExtension isEqual:@"apk"]) return -1;
            NSString* apk=[path stringByAppendingPathComponent:[@"Contents/app" stringByAppendingPathComponent:base]];
            NSURL* manager=[NSFileManager.defaultManager fileExistsAtPath:@"/Applications/Droidover.app"]
                ? [NSURL fileURLWithPath:@"/Applications/Droidover.app"]
                : [NSURL fileURLWithPath:@"/Applications/Mac.apk.app"];
            NSWorkspaceOpenConfiguration* config=[NSWorkspaceOpenConfiguration configuration];
            config.arguments=@[@"--protected-launch",apk];config.createsNewApplicationInstance=YES;
            __block bool finished=false, succeeded=false;
            [NSWorkspace.sharedWorkspace openApplicationAtURL:manager configuration:config completionHandler:^(NSRunningApplication* application,NSError* error) {
                dispatch_async(dispatch_get_main_queue(), ^{succeeded=application!=nil && error==nil;finished=true;});
            }];
            NSDate* deadline=[NSDate dateWithTimeIntervalSinceNow:15];
            while (!finished && deadline.timeIntervalSinceNow>0) [NSRunLoop.currentRunLoop runUntilDate:[NSDate dateWithTimeIntervalSinceNow:0.05]];
            return succeeded ? 2 : -1;
        }
        if (argc != 3 || strcmp(argv[1], "--account-session-fd") || strcmp(argv[2], "3") || !AccountServerTrusted(3)) return -1;
        // The broker's private channel is installed before any guest classes run.
        // Descendant helpers do not inherit it unless the approved app explicitly delegates it.
        fcntl(3, F_SETFD, FD_CLOEXEC);
        int noSignal = 1; setsockopt(3, SOL_SOCKET, SO_NOSIGPIPE, &noSignal, sizeof(noSignal));
        std::string handshake;
        if (!macapk_accounts::readFrame(3, handshake)) return -1;
        NSDictionary* start = [NSJSONSerialization JSONObjectWithData:[NSData dataWithBytes:handshake.data() length:handshake.size()] options:0 error:nil];
        if (![start isKindOfClass:NSDictionary.class] || ![start[@"ok"] boolValue]) return -1;
        NSString* home = NSHomeDirectory();
        NSString* identifier = bundle.bundleIdentifier;
        NSString* expected = [NSString stringWithFormat:@"/Library/Containers/%@/Data", identifier];
        if (![home hasSuffix:expected]) return -1;
        NSString* base = bundle.infoDictionary[@"MacApkBaseApk"];
        if (![base isKindOfClass:NSString.class] || ![base.lastPathComponent isEqual:base] || ![base.pathExtension isEqual:@"apk"]) return -1;
        NSString* apk = [path stringByAppendingPathComponent:[@"Contents/app" stringByAppendingPathComponent:base]];
        NSString* android = [home stringByAppendingPathComponent:@"Library/Application Support/Mac.apk/android"];
        isolatedHome = home.UTF8String;
        isolatedBinaryRoot = "/Library/Application Support/Mac.apk/ProtectedAccounts/Resources";
        accountChannel = 3;
        setenv("HOME", home.UTF8String, 1);
        setenv("TMPDIR", NSTemporaryDirectory().UTF8String, 1);
        NSString* uiMode=start[@"uiDiagnostics"];
        if ([@[@"baseline", @"no-shadow", @"draw-only"] containsObject:uiMode ?: @""])
            setenv("MACAPK_AUTH_UI_DIAGNOSTICS", uiMode.UTF8String, 1);
        else unsetenv("MACAPK_AUTH_UI_DIAGNOSTICS");
        setenv("MACAPK_GMS", "1", 1);
        setenv("MACAPK_ANDROID_ROOT", android.UTF8String, 1);
        NSString* label = bundle.infoDictionary[@"CFBundleName"];
        if ([label isKindOfClass:NSString.class] && label.length > 0) {
            setenv("MACAPK_APP_LABEL", label.UTF8String, 1);
            NSString* icon=[bundle pathForResource:@"AppIcon" ofType:@"png"];
            if (icon) setenv("MACAPK_APP_ICON",icon.UTF8String,1);
        }
        for (const char* key : {"MACAPK_JVM_OPTS", "MACAPK_AOT_CACHE", "MACAPK_AOT_RECORD", "MACAPK_AOT_DIR", "JAVA_TOOL_OPTIONS", "_JAVA_OPTIONS", "JDK_JAVA_OPTIONS"}) unsetenv(key);
        if ([start[@"probe"] boolValue]) arguments = {"macapk-runtime", "--gms", "isolation-selftest"};
        else arguments = {"macapk-runtime", "--apk", apk.UTF8String, "--android-root", android.UTF8String};
        return 1;
    }
}
}

extern "C" jstring MacApkProtectedAccountRequest(JNIEnv* env, jclass, jstring value) {
    @autoreleasepool {
        const char* input = env->GetStringUTFChars(value, nullptr);
        if (!input) return nullptr;
        std::string request(input); env->ReleaseStringUTFChars(value, input);
        auto fail = [&](const char* message) -> jstring {
            env->ThrowNew(env->FindClass("java/lang/SecurityException"), message); return nullptr;
        };
        if (request.empty() || request.size() > macapk_accounts::kMaxFrame) return fail("Invalid protected account request");
        if (accountChannel >= 0) {
            std::lock_guard<std::mutex> serial(channelMutex);
            std::string response;
            if (!macapk_accounts::sendFrame(accountChannel, request) || !macapk_accounts::readFrame(accountChannel, response))
                return fail("Protected app account session ended. Reopen the app from Mac.apk.");
            return env->NewStringUTF(response.c_str());
        }
        const passwd* user = getpwuid(getuid());
        if (!user) return fail("Current macOS user is unavailable");
        NSString* path = [[NSString stringWithUTF8String:user->pw_dir] stringByAppendingPathComponent:
                         @"Library/Application Support/Mac.apk/accounts-v2/service.sock"];
        struct stat info;
        if (lstat(path.fileSystemRepresentation, &info) || !S_ISSOCK(info.st_mode) || info.st_uid != getuid() || (info.st_mode & 0077))
            return fail("Protected account service is unavailable. Open Mac.apk Accounts.");
        sockaddr_un address = {}; address.sun_family = AF_UNIX;
        if (strlen(path.fileSystemRepresentation) >= sizeof(address.sun_path)) return fail("Account service path is too long");
        strlcpy(address.sun_path, path.fileSystemRepresentation, sizeof(address.sun_path));
        int socket = ::socket(AF_UNIX, SOCK_STREAM, 0);
        if (socket < 0) return fail("Account service connection failed");
        int noSigPipe = 1; setsockopt(socket, SOL_SOCKET, SO_NOSIGPIPE, &noSigPipe, sizeof(noSigPipe));
        timeval timeout = {660, 0}; setsockopt(socket, SOL_SOCKET, SO_RCVTIMEO, &timeout, sizeof(timeout));
        bool connected = !connect(socket, (sockaddr*)&address, sizeof(address)) && AccountServerTrusted(socket);
        std::string response;
        bool ok = connected && macapk_accounts::sendFrame(socket, request) && macapk_accounts::readFrame(socket, response);
        close(socket);
        if (!ok) return fail("Protected account service identity or connection could not be verified");
        return env->NewStringUTF(response.c_str());
    }
}
