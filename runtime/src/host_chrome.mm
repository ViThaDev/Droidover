#include "macapk/host_chrome.h"
#import <AppKit/AppKit.h>
#import <Security/Security.h>
#include <condition_variable>
#include <mutex>
#include <memory>
#include <chrono>

namespace macapk {
std::string HostChromeVerifiedPath(const char* path) {
    @autoreleasepool {
        NSURL* url = path ? [NSURL fileURLWithPath:[NSString stringWithUTF8String:path]]
            : [[NSWorkspace sharedWorkspace] URLForApplicationWithBundleIdentifier:@"com.google.Chrome"];
        if (!url) return {};
        SecStaticCodeRef code = nullptr;
        SecRequirementRef requirement = nullptr;
        OSStatus status = SecStaticCodeCreateWithPath((__bridge CFURLRef)url, kSecCSDefaultFlags, &code);
        if (status == errSecSuccess) {
            status = SecRequirementCreateWithString(CFSTR("anchor apple generic and identifier \"com.google.Chrome\" and certificate leaf[subject.OU] = \"EQHXZ8M8AV\""),
                                                    kSecCSDefaultFlags, &requirement);
        }
        if (status == errSecSuccess)
            status = SecStaticCodeCheckValidity(code, kSecCSStrictValidate | kSecCSCheckAllArchitectures, requirement);
        if (requirement) CFRelease(requirement);
        if (code) CFRelease(code);
        return status == errSecSuccess ? std::string(url.path.UTF8String) : std::string();
    }
}

bool HostChromeAppActive() { return [NSApp isActive]; }

int HostChromeCallbackStatus(const char* bundlePath, const char* rawScheme) {
    if (!bundlePath || !rawScheme) return -33;
    @autoreleasepool {
        NSString* scheme = [NSString stringWithUTF8String:rawScheme];
        NSURL* bundle = [NSURL fileURLWithPath:[NSString stringWithUTF8String:bundlePath]];
        NSDictionary* info = [NSDictionary dictionaryWithContentsOfURL:[bundle URLByAppendingPathComponent:@"Contents/Info.plist"] error:nil];
        if (![scheme isEqualToString:@"com.lge.lgthinq"]) return -32;
        if (![info[@"MacapkPackage"] isEqualToString:@"com.lgeha.nuts"]) return -33;
        for (NSDictionary* entry in info[@"CFBundleURLTypes"])
            if ([entry[@"CFBundleURLSchemes"] containsObject:scheme]) return 1;
        return -34;
    }
}

// Runs on a worker. Completion handlers can run on AppKit's main thread, so
// waiting from that thread would deadlock. The shared result outlives a timeout.
int HostChromeOpen(const char* rawUrl, const char* chromePath, const char* bundlePath,
                   const char* rawScheme) {
    if ([NSThread isMainThread] || !rawUrl || !chromePath || !bundlePath || !rawScheme) return -1;
    @autoreleasepool {
        if (HostChromeVerifiedPath(chromePath).empty()) return -2;
        NSString* scheme = [NSString stringWithUTF8String:rawScheme];
        NSURL* url = [NSURL URLWithString:[NSString stringWithUTF8String:rawUrl]];
        NSURL* chrome = [NSURL fileURLWithPath:[NSString stringWithUTF8String:chromePath]];
        NSURL* bundle = [NSURL fileURLWithPath:[NSString stringWithUTF8String:bundlePath]];
        if (!url || ![url.scheme.lowercaseString isEqualToString:@"https"]) return -31;
        // Read current metadata: NSBundle can cache an older wrapper version.
        int callbackStatus = HostChromeCallbackStatus(bundlePath, rawScheme);
        if (callbackStatus != 1) return callbackStatus;
        struct Result { std::mutex mutex; std::condition_variable cv; bool done=false; bool canceled=false; int value=-1; };
        auto result = std::make_shared<Result>();
        auto finish = [result](int value) {
            std::lock_guard<std::mutex> lock(result->mutex);
            result->value=value; result->done=true; result->cv.notify_all();
        };
        dispatch_async(dispatch_get_main_queue(), ^{
            NSWorkspace* ws = [NSWorkspace sharedWorkspace];
            NSURL* probe = [NSURL URLWithString:[scheme stringByAppendingString:@":/probe"]];
            void (^launch)(NSError*) = ^(NSError* error) {
                { std::lock_guard<std::mutex> lock(result->mutex); if (result->canceled) return; }
                NSURL* current = [ws URLForApplicationToOpenURL:probe];
                if (error || ![current.path.stringByStandardizingPath isEqualToString:bundle.path.stringByStandardizingPath]) {
                    finish(-4); return;
                }
                // Revalidate immediately before launching the exact application.
                if (HostChromeVerifiedPath(chrome.path.UTF8String).empty()) { finish(-2); return; }
                NSWorkspaceOpenConfiguration* config = [NSWorkspaceOpenConfiguration configuration];
                config.activates = YES;
                [ws openURLs:@[url] withApplicationAtURL:chrome configuration:config
                    completionHandler:^(NSRunningApplication* running, NSError* openError) {
                        finish(running && !openError ? 1 : -5);
                    }];
            };
            NSURL* current = [ws URLForApplicationToOpenURL:probe];
            if ([current.path.stringByStandardizingPath isEqualToString:bundle.path.stringByStandardizingPath]) launch(nil);
            else [ws setDefaultApplicationAtURL:bundle toOpenURLsWithScheme:scheme completionHandler:launch];
        });
        std::unique_lock<std::mutex> lock(result->mutex);
        if (!result->cv.wait_for(lock, std::chrono::seconds(20), [&]{return result->done;})) {
            result->canceled=true; return -6;
        }
        return result->value;
    }
}
}
