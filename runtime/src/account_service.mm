// This process never loads guest APK code. All persistent state, including
// grants, is a native Keychain item; Google transport runs in a private worker.
#import <AppKit/AppKit.h>
#import <Security/Security.h>
#import <LocalAuthentication/LocalAuthentication.h>
#import <CommonCrypto/CommonDigest.h>
#include "macapk/account_protocol.h"
#include "macapk/account_installation.h"
#include "macapk/gms_signin.h"
#include <libproc.h>
#include <sys/stat.h>
#include <sys/file.h>
#include <pwd.h>
#include <mach-o/dyld.h>
#include <mutex>
#include <map>
#include <set>
#include <algorithm>
#include <cstdio>
#include <vector>
#include <spawn.h>
#include <sys/wait.h>

using namespace macapk_accounts;
#ifdef MACAPK_ACCOUNT_SERVICE_TESTING
static NSString* const kVault = @"org.macapk.accounts.v2.regression";
#else
static NSString* const kVault = @"org.macapk.accounts.v2";
#endif
static NSString* const kVaultItem = @"protected-state";
static NSString* ServiceRoot() {
    const passwd* user = getpwuid(getuid());
    return [[NSString stringWithUTF8String:user->pw_dir] stringByAppendingPathComponent:@"Library/Application Support/Mac.apk/accounts-v2"];
}
static NSDictionary* Failure(NSString* reason) { return @{@"ok":@NO, @"error":reason}; }
static NSData* Encode(id value) { return [NSJSONSerialization dataWithJSONObject:value options:0 error:nil]; }
static id Decode(NSData* value) { return value ? [NSJSONSerialization JSONObjectWithData:value options:NSJSONReadingMutableContainers error:nil] : nil; }
static NSString* ExecutablePath(pid_t pid = getpid()) {
    char path[PROC_PIDPATHINFO_MAXSIZE] = {};
    return proc_pidpath(pid, path, sizeof(path)) > 0 ? [NSString stringWithUTF8String:path] : nil;
}
static NSData* SignatureHash(NSString* path) {
    SecStaticCodeRef code = nullptr;
    if (!path || SecStaticCodeCreateWithPath((__bridge CFURLRef)[NSURL fileURLWithPath:path], kSecCSDefaultFlags, &code)) return nil;
    CFDictionaryRef info = nullptr;
    OSStatus result = SecStaticCodeCheckValidity(code, kSecCSStrictValidate | kSecCSCheckAllArchitectures, nullptr);
    if (!result) result = SecCodeCopySigningInformation(code, kSecCSSigningInformation, &info);
    NSData* hash = !result ? [((__bridge NSDictionary*)info)[(__bridge NSString*)kSecCodeInfoUnique] copy] : nil;
    if (info) CFRelease(info); CFRelease(code);
    return hash;
}
static bool ProcessMatches(pid_t pid, NSString* expected) {
    NSDictionary* attributes = @{(__bridge NSString*)kSecGuestAttributePid:@(pid)};
    SecCodeRef live = nullptr;
    if (SecCodeCopyGuestWithAttributes(nullptr, (__bridge CFDictionaryRef)attributes, kSecCSDefaultFlags, &live)) return false;
    CFDictionaryRef info = nullptr;
    OSStatus result = SecCodeCheckValidity(live, kSecCSStrictValidate, nullptr);
    if (!result) result = SecCodeCopySigningInformation(live, kSecCSSigningInformation, &info);
    NSData* actual = !result ? (__bridge NSData*)CFDictionaryGetValue(info, kSecCodeInfoUnique) : nil;
    NSData* wanted = SignatureHash(expected);
    bool matches = actual && wanted && [actual isEqualToData:wanted];
    if (info) CFRelease(info); CFRelease(live);
    return matches;
}
static uint64_t Birth(pid_t pid) {
    proc_bsdinfo info = {};
    if (proc_pidinfo(pid, PROC_PIDTBSDINFO, 0, &info, sizeof(info)) != sizeof(info)) return 0;
    return static_cast<uint64_t>(info.pbi_start_tvsec) * 1000000 + info.pbi_start_tvusec;
}

@interface ProtectedVault : NSObject
- (NSMutableDictionary*)load:(NSString**)error interactive:(BOOL)interactive;
- (BOOL)save:(NSDictionary*)state error:(NSString**)error;
@end
@implementation ProtectedVault
- (NSMutableDictionary*)load:(NSString**)error interactive:(BOOL)interactive {
    LAContext* context = [LAContext new]; context.interactionNotAllowed = !interactive;
    NSDictionary* query = @{(__bridge NSString*)kSecClass:(__bridge NSString*)kSecClassGenericPassword,
        (__bridge NSString*)kSecAttrService:kVault, (__bridge NSString*)kSecAttrAccount:kVaultItem,
        (__bridge NSString*)kSecReturnData:@YES, (__bridge NSString*)kSecUseAuthenticationContext:context};
    CFTypeRef result = nullptr;
    OSStatus status = SecItemCopyMatching((__bridge CFDictionaryRef)query, &result);
    if (status == errSecItemNotFound) return [@{@"properties":[NSMutableDictionary new], @"grants":[NSMutableArray new]} mutableCopy];
    if (status) { *error = @"Keychain is locked or access was denied. Unlock it and reopen Mac.apk Accounts."; return nil; }
    id state = Decode(CFBridgingRelease(result));
    if (![state isKindOfClass:NSMutableDictionary.class] || ![state[@"properties"] isKindOfClass:NSMutableDictionary.class]
            || ![state[@"grants"] isKindOfClass:NSMutableArray.class]) { *error = @"Protected account state is invalid"; return nil; }
    return state;
}
- (BOOL)save:(NSDictionary*)state error:(NSString**)error {
    NSData* bytes = Encode(state);
    if (!bytes || bytes.length > kMaxFrame) { *error = @"Account state is too large"; return NO; }
    NSDictionary* query = @{(__bridge NSString*)kSecClass:(__bridge NSString*)kSecClassGenericPassword,
        (__bridge NSString*)kSecAttrService:kVault, (__bridge NSString*)kSecAttrAccount:kVaultItem};
    NSDictionary* changes = @{(__bridge NSString*)kSecValueData:bytes};
    OSStatus status = SecItemUpdate((__bridge CFDictionaryRef)query, (__bridge CFDictionaryRef)changes);
    if (status == errSecItemNotFound) {
        NSMutableDictionary* item = [query mutableCopy];
        item[(__bridge NSString*)kSecValueData] = bytes;
        item[(__bridge NSString*)kSecAttrSynchronizable] = @NO;
        status = SecItemAdd((__bridge CFDictionaryRef)item, nullptr);
    }
    if (status) { *error = @"Keychain could not save the account. No plaintext fallback was used."; return NO; }
    NSString* readError = nil;
    NSDictionary* readback = [self load:&readError interactive:NO];
    if (!readback || ![readback isEqualToDictionary:state]) { *error = @"Keychain readback verification failed"; return NO; }
    #ifndef MACAPK_ACCOUNT_SERVICE_TESTING
    bool hasAccount = false;
    for (NSString* key in state[@"properties"]) if ([key hasPrefix:@"account."] && [key hasSuffix:@".masterToken"]) { hasAccount = true; break; }
    NSString* marker = [ServiceRoot() stringByAppendingPathComponent:@"accounts.present"];
    if (hasAccount) [NSData.data writeToFile:marker atomically:YES];
    else [NSFileManager.defaultManager removeItemAtPath:marker error:nil];
#endif
    return YES;
}
@end

struct AccountSession { uint64_t birth; NSDictionary* identity; NSString* executable; bool probe = false; bool diagnostic = false; };
static std::map<pid_t, AccountSession> sessions;
static NSMutableSet* denied;
static NSMutableDictionary* cachedTokens;
static NSMutableDictionary* cachedProfiles;
static NSMutableDictionary* guestResults;
static NSMutableArray* accountEvents;
static NSString* runtimePath;
static NSString* managerPath;
static ProtectedVault* vault;
static std::mutex requestMutex;
static std::mutex cancelMutex;
static std::set<std::string> cancelledSignIns;
static std::string activeSignIn;
#ifdef MACAPK_ACCOUNT_SERVICE_TESTING
static NSDictionary* (*testWorker)(NSDictionary*) = nullptr;
static bool testApprove = false;
static NSInteger testAccountChoice = -1;
#endif

static NSDictionary* CancelSignIn(pid_t peer, NSDictionary* request) {
    if (!ProcessMatches(peer, managerPath)) return Failure(@"Only Mac.apk Accounts can cancel this sign-in");
    NSString* requestID = request[@"requestID"];
    if (![requestID isKindOfClass:NSString.class] || requestID.length > 128) return Failure(@"Invalid sign-in request");
    std::string id(requestID.UTF8String);
    bool active;
    {
        std::lock_guard<std::mutex> guard(cancelMutex);
        if (cancelledSignIns.size() > 256) cancelledSignIns.clear();
        cancelledSignIns.insert(id); active = activeSignIn == id;
    }
    if (active) dispatch_async(dispatch_get_main_queue(), ^{
        for (NSWindow* window in NSApp.windows) if ([window.title isEqual:@"Sign in to Google"]) [window performClose:nil];
    });
    return @{@"ok":@YES};
}

static NSDictionary* Worker(NSDictionary* request) {
#ifdef MACAPK_ACCOUNT_SERVICE_TESTING
    if (testWorker) return testWorker(request);
#endif
    NSTask* task = [NSTask new];
    task.executableURL = [NSURL fileURLWithPath:runtimePath];
    task.arguments = @[@"--gms", @"protected-worker"];
    // No guest overrides, injected Java options, proxy settings or alternate credential paths.
    task.environment = @{@"PATH":@"/usr/bin:/bin:/usr/sbin:/sbin", @"MACAPK_LOG_LEVEL":@"7",
                         @"MACAPK_GMS_HONEST_IDENTITY":@"1"};
    NSPipe* input = [NSPipe pipe]; NSPipe* output = [NSPipe pipe];
    task.standardInput = input; task.standardOutput = output; task.standardError = [NSFileHandle fileHandleWithNullDevice];
    if (![task launchAndReturnError:nil]) return Failure(@"Account transport worker could not start");
    [input.fileHandleForWriting writeData:Encode(request)];
    [input.fileHandleForWriting closeFile];
    int seconds = [request[@"op"] isEqual:@"audit-record"] ? 120 : 60;
    dispatch_after(dispatch_time(DISPATCH_TIME_NOW, seconds * NSEC_PER_SEC), dispatch_get_global_queue(QOS_CLASS_UTILITY, 0), ^{
        if (task.running) [task terminate];
    });
    NSMutableData* bytes = [NSMutableData new];
    while (true) {
        NSData* part = [output.fileHandleForReading readDataOfLength:16384];
        if (!part.length) break;
        if (bytes.length + part.length > kMaxFrame) {
            [task terminate]; [output.fileHandleForReading closeFile]; [task waitUntilExit];
            return Failure(@"Account transport response exceeded its limit");
        }
        [bytes appendData:part];
    }
    [task waitUntilExit];
    // Startup diagnostics are not part of the protocol. Accept exactly one JSON result line.
    NSString* text = [[NSString alloc] initWithData:bytes encoding:NSUTF8StringEncoding];
    for (NSString* line in [text componentsSeparatedByString:@"\n"]) {
        NSDictionary* response = Decode([line dataUsingEncoding:NSUTF8StringEncoding]);
        if ([response isKindOfClass:NSDictionary.class] && response[@"ok"]) return response;
    }
    return Failure(@"Account transport worker did not return a valid result");
}
// Compatibility with the old opt-in Keychain layout. No command-line tool and
// no secret in arguments. Deletion occurs only after the new vault readback.
static NSArray* LegacyKeychain(NSString** error) {
    NSDictionary* query = @{(__bridge NSString*)kSecClass:(__bridge NSString*)kSecClassGenericPassword,
        (__bridge NSString*)kSecAttrService:@"Mac.apk GMS", (__bridge NSString*)kSecMatchLimit:(__bridge NSString*)kSecMatchLimitAll,
        (__bridge NSString*)kSecReturnAttributes:@YES, (__bridge NSString*)kSecReturnData:@YES,
        (__bridge NSString*)kSecReturnPersistentRef:@YES};
    CFTypeRef value = nullptr;
    OSStatus status = SecItemCopyMatching((__bridge CFDictionaryRef)query, &value);
    if (status == errSecItemNotFound) return @[];
    if (status) { *error = @"Legacy Keychain access was denied. No legacy credentials were removed."; return nil; }
    id rows = CFBridgingRelease(value);
    if (![rows isKindOfClass:NSArray.class]) { *error = @"Legacy Keychain data was invalid"; return nil; }
    return rows;
}
static NSArray<NSString*>* Accounts(NSDictionary* state) {
    NSMutableArray* names = [NSMutableArray new];
    for (NSString* key in state[@"properties"]) {
        if ([key hasPrefix:@"account."] && [key hasSuffix:@".masterToken"])
            [names addObject:[key substringWithRange:NSMakeRange(8, key.length - 8 - 12)]];
    }
    return [names sortedArrayUsingSelector:@selector(compare:)];
}
static NSString* GrantKey(NSDictionary* identity, NSString* account, NSString* scope) {
    NSData* bytes = Encode(@[identity[@"package"], identity[@"signer"], account, scope]);
    unsigned char hash[CC_SHA256_DIGEST_LENGTH]; CC_SHA256(bytes.bytes, (CC_LONG)bytes.length, hash);
    NSMutableString* key = [NSMutableString new];
    for (auto c : hash) [key appendFormat:@"%02x", c];
    return key;
}
static void RemoveAppData(NSMutableDictionary* state, NSDictionary* grant) {
    NSString* prefix = [NSString stringWithFormat:@"app.%@.", GrantKey(grant, grant[@"account"], @"data")];
    for (NSString* key in [state[@"properties"] allKeys])
        if ([key hasPrefix:prefix]) [state[@"properties"] removeObjectForKey:key];
    NSMutableArray* queue = state[@"auditQueue"];
    [queue filterUsingPredicate:[NSPredicate predicateWithBlock:^BOOL(NSDictionary* row, NSDictionary* bindings) {
        return !([row[@"account"] isEqual:grant[@"account"]] && [row[@"package"] isEqual:grant[@"package"]]
                && [row[@"signer"] isEqual:grant[@"signer"]]);
    }]];
}
static bool Prompt(NSString* title, NSString* detail, NSString* action) {
#ifdef MACAPK_ACCOUNT_SERVICE_TESTING
    return testApprove;
#endif
    __block bool approved = false;
    dispatch_sync(dispatch_get_main_queue(), ^{
        NSAlert* alert = [NSAlert new]; alert.messageText = title; alert.informativeText = detail;
        [alert addButtonWithTitle:action]; [alert addButtonWithTitle:@"Cancel"];
        [NSApp activateIgnoringOtherApps:YES];
        approved = [alert runModal] == NSAlertFirstButtonReturn;
    });
    return approved;
}
static void ConsentFailureNotice(NSString* error) {
#ifndef MACAPK_ACCOUNT_SERVICE_TESTING
    dispatch_sync(dispatch_get_main_queue(), ^{
        NSAlert* alert = [NSAlert new]; alert.messageText = @"Authenticator sign-in could not finish";
        alert.informativeText = [NSString stringWithFormat:@"%@\n\nYour saved Google account remains in Mac.apk. Signing in again will not repair this service error.", error];
        [alert addButtonWithTitle:@"Close"]; [NSApp activateIgnoringOtherApps:YES]; [alert runModal];
    });
#endif
}
// -1 cancels, -2 explicitly requests another Google sign-in. Account names
// are displayed only in the native chooser, never in diagnostics.
static NSInteger ChooseSavedAccount(NSArray* names) {
#ifdef MACAPK_ACCOUNT_SERVICE_TESTING
    return testAccountChoice;
#else
    __block NSInteger choice = -1;
    dispatch_sync(dispatch_get_main_queue(), ^{
        NSAlert* alert = [NSAlert new];
        alert.messageText = @"Choose a Google account";
        alert.informativeText = @"Use an account already saved in Mac.apk for Authenticator.";
        NSPopUpButton* accounts = [[NSPopUpButton alloc] initWithFrame:NSMakeRect(0, 0, 360, 28) pullsDown:NO];
        [accounts addItemsWithTitles:names]; alert.accessoryView = accounts;
        [alert addButtonWithTitle:@"Use selected account"];
        [alert addButtonWithTitle:@"Cancel"];
        [alert addButtonWithTitle:@"Add another account…"];
        [NSApp activateIgnoringOtherApps:YES];
        NSModalResponse result = [alert runModal];
        if (result == NSAlertFirstButtonReturn) choice = accounts.indexOfSelectedItem;
        else if (result == NSAlertThirdButtonReturn) choice = -2;
    });
    return choice;
#endif
}
static bool Approve(NSMutableDictionary* state, NSDictionary* identity, NSString* account, NSString* scope, NSString** error) {
    NSString* key = GrantKey(identity, account, scope);
    for (NSDictionary* grant in state[@"grants"]) if ([grant[@"id"] isEqual:key]) return true;
    if ([denied containsObject:key]) { *error = @"Account access was denied. Change app access in Mac.apk Accounts."; return false; }
    NSString* permission = [scope isEqual:@"consent-recording"] ? @"Send your Authenticator sign-in consent to Google" : [scope isEqual:@"profile-photo"] ? @"Read your Google profile name and photo for Authenticator" : scope;
    NSString* detail = [NSString stringWithFormat:@"App: %@\nSigner: %@\nAccount: %@\nPermission: %@\n\nOnly this account and permission will be granted.",
                        identity[@"package"], identity[@"signer"], account, permission];
    if (!Prompt(@"Allow Google account access?", detail, @"Allow")) {
        [denied addObject:key]; *error = @"Account access was denied"; return false;
    }
    [state[@"grants"] addObject:@{@"id":key, @"package":identity[@"package"], @"signer":identity[@"signer"], @"account":account, @"scope":scope}];
    return [vault save:state error:error];
}
static bool SaveWorker(NSMutableDictionary* state, NSDictionary* response, NSString** error) {
    if (![response[@"ok"] boolValue]) { *error = response[@"error"] ?: @"Google account request failed"; return false; }
    if ([response[@"properties"] isKindOfClass:NSDictionary.class]) state[@"properties"] = [response[@"properties"] mutableCopy];
    return [vault save:state error:error];
}
// Fixed labels only. Neither Google's free-form message nor a consent payload
// belongs in diagnostics, even when a server embeds private text in its error.
static NSString* AccountFailureCode(NSString* error) {
    if ([error isEqual:@"Google account is unavailable"]) return @"account-unavailable";
    if ([error isEqual:@"Google consent was not delivered"]) return @"consent-acknowledgement-missing";
    if ([error isEqual:@"Google token was not issued"]) return @"token-not-issued";
    if ([error isEqual:@"Google token request requires consent"]) return @"token-consent-required";
    if ([error containsString:@"CALLER_IDENTITY_REQUIRED"]) return @"caller-identity-required";
    if ([error isEqual:@"Google consent connection failed"]) return @"consent-connection";
    for (NSString* code in @[@"BadAuthentication", @"NeedsBrowser", @"UNREGISTERED_ON_API_CONSOLE", @"ServiceUnavailable", @"DeviceManagementRequired", @"CaptchaRequired", @"NeedsPermission", @"BadRequest"])
        if ([error hasSuffix:[@": " stringByAppendingString:code]]) return code;
    if ([error hasPrefix:@"Google consent authorization failed"]) return @"consent-authorization";
    if ([error isEqual:@"Google profile authorization failed"]) return @"profile-authorization";
    if ([error isEqual:@"Google profile identity did not match"]) return @"profile-identity-mismatch";
    if ([error isEqual:@"Unsupported Google photo destination"]) return @"profile-photo-destination";
    if ([error isEqual:@"Google profile response size invalid"]) return @"profile-response-size";
    if ([error isEqual:@"Google userinfo response size invalid"]) return @"profile-userinfo-size";
    if ([error isEqual:@"Google userinfo response empty"]) return @"profile-userinfo-empty";
    if ([error isEqual:@"Google photo response empty"]) return @"profile-photo-empty";
    if ([error isEqual:@"Google photo source size invalid"]) return @"profile-photo-source-size";
    if ([error isEqual:@"Google photo dimensions invalid"]) return @"profile-photo-dimensions";
    if ([error isEqual:@"Google photo format unsupported"]) return @"profile-photo-format";
    if ([error isEqual:@"Google photo thumbnail size invalid"]) return @"profile-thumbnail-size";
    for (NSNumber* code in @[@400,@401,@403,@404,@408,@429,@500,@502,@503,@504])
        if ([error isEqual:[NSString stringWithFormat:@"Google profile HTTP_%@",code]])
            return [NSString stringWithFormat:@"profile-http-%@",code];
    for (NSNumber* code in @[@400, @401, @403, @404, @408, @429, @500, @502, @503, @504])
        if ([error isEqual:[NSString stringWithFormat:@"Google consent recording failed: HTTP_%@", code]])
            return [NSString stringWithFormat:@"consent-http-%@", code];
    return @"request-failed";
}
static NSMutableArray* ConsentQueue(NSMutableDictionary* state) {
    id queue = state[@"auditQueue"];
    if (!queue) { queue = [NSMutableArray new]; state[@"auditQueue"] = queue; }
    return [queue isKindOfClass:NSMutableArray.class] ? queue : nil;
}
static bool HasGrant(NSDictionary* state, NSDictionary* item, NSString* scope) {
    NSString* key = GrantKey(item, item[@"account"], scope);
    for (NSDictionary* grant in state[@"grants"]) if ([grant[@"id"] isEqual:key]) return true;
    return false;
}
static bool FinishConsentUpload(NSMutableDictionary* state, NSDictionary* job, NSDictionary* response, NSString** error) {
    if (!state) return false;
    NSMutableArray* queue = ConsentQueue(state);
    NSUInteger index = [queue indexOfObjectPassingTest:^BOOL(NSDictionary* item, NSUInteger i, BOOL* stop) {
        return [item[@"id"] isEqual:job[@"id"]];
    }];
    if (!queue || index == NSNotFound) return true; // Revoked/sign-out work stays removed.
    bool delivered = [response[@"ok"] boolValue] && [response[@"delivered"] isEqual:@YES];
    if (delivered) [queue removeObjectAtIndex:index];
    else queue[index][@"failureCode"] = AccountFailureCode(response[@"error"]);
    // Never merge a stale worker snapshot over newer accounts or permissions.
    return [vault save:state error:error];
}
// Call while holding requestMutex. Upload never holds that mutex while doing
// network I/O, so code-sync token requests can proceed independently.
static bool consentUploadRunning = false;
static void ScheduleConsentUpload() {
#ifndef MACAPK_ACCOUNT_SERVICE_TESTING
    if (consentUploadRunning) return;
    consentUploadRunning = true;
    dispatch_async(dispatch_get_global_queue(QOS_CLASS_UTILITY, 0), ^{
        @autoreleasepool {
            NSMutableDictionary* job = nil;
            {
                std::lock_guard<std::mutex> guard(requestMutex);
                NSString* error = nil; NSMutableDictionary* state = [vault load:&error interactive:NO];
                double now = NSDate.date.timeIntervalSince1970;
                for (NSMutableDictionary* item in ConsentQueue(state)) {
                    if (![Accounts(state) containsObject:item[@"account"]] || !HasGrant(state, item, @"accounts")
                            || !HasGrant(state, item, @"consent-recording")) continue;
                    if (now - [item[@"lastAttempt"] doubleValue] < 900) continue;
                    item[@"lastAttempt"] = @(now);
                    if (![vault save:state error:&error]) break;
                    job = [item mutableCopy]; job[@"properties"] = state[@"properties"]; break;
                }
            }
            NSDictionary* response = nil;
            if (job) {
                NSDictionary* current = Worker(@{@"op":@"describe-apk", @"apk":job[@"apk"]});
                if ([current[@"ok"] boolValue] && [current[@"apkDigest"] isEqual:job[@"apkDigest"]]) {
                    NSMutableDictionary* q = [job mutableCopy]; q[@"op"] = @"audit-record";
                    bool authorized = false;
                    {
                        std::lock_guard<std::mutex> guard(requestMutex);
                        NSString* error = nil; NSMutableDictionary* fresh = [vault load:&error interactive:NO];
                        for (NSDictionary* item in fresh[@"auditQueue"]) if ([item[@"id"] isEqual:job[@"id"]]) {
                            authorized = [Accounts(fresh) containsObject:job[@"account"]]
                                    && HasGrant(fresh, job, @"accounts") && HasGrant(fresh, job, @"consent-recording");
                            if (authorized) q[@"properties"] = fresh[@"properties"];
                        }
                    }
                    response = authorized ? Worker(q) : Failure(@"Account access was denied");
                } else response = Failure(@"App package changed. Reopen it from Mac.apk.");
            }
            {
                std::lock_guard<std::mutex> guard(requestMutex);
                if (job) {
                    NSString* error = nil; NSMutableDictionary* state = [vault load:&error interactive:NO];
                    bool delivered = [response[@"ok"] boolValue] && [response[@"delivered"] isEqual:@YES];
                    NSString* code = delivered ? @"delivered" : AccountFailureCode(response[@"error"]);
                    FinishConsentUpload(state, job, response, &error);
                    [accountEvents addObject:@{@"operation":@"audit-upload", @"caller":job[@"package"], @"ok":@(delivered), @"category":code}];
                    if (accountEvents.count > 64) [accountEvents removeObjectAtIndex:0];
                }
                consentUploadRunning = false;
            }
        }
    });
#endif
}

static void RecordAccountReply(pid_t peer, NSDictionary* request, NSDictionary* reply) {
    NSString* op = request[@"op"];
    if (![@[@"accounts", @"account-data", @"set-account-data", @"cached-token", @"token", @"audit-record", @"signin", @"choose-account", @"register", @"launch-isolated", @"profile-photo"] containsObject:op]) return;
    auto session = sessions.find(peer);
    NSString* caller = session == sessions.end() ? @"manager-or-unregistered" : (session->second.identity[@"package"] ?: @"isolated-app");
    NSMutableDictionary* event = [@{@"operation":op, @"caller":caller, @"ok":@([reply[@"ok"] boolValue])} mutableCopy];
    if ([op isEqual:@"accounts"] && [reply[@"accounts"] isKindOfClass:NSArray.class]) event[@"count"] = @([reply[@"accounts"] count]);
    if ([op isEqual:@"account-data"]) {
        NSString* key = request[@"key"];
        if ([@[@"services", @"accountId", @"firstName", @"lastName"] containsObject:key]) {
            event[@"attribute"] = key;
            event[@"available"] = @(reply[@"value"] && reply[@"value"] != NSNull.null);
        } else event[@"attribute"] = @"app-state";
    }
    if (![reply[@"ok"] boolValue]) {
        NSString* error = reply[@"error"];
        NSString* category = @"request-failed";
        if ([error hasPrefix:@"Keychain"]) category = @"keychain";
        else if ([error containsString:@"attribute"]) category = @"account-attribute";
        else if ([error containsString:@"Unsupported"]) category = @"unsupported";
        else if ([error containsString:@"denied"]) category = @"permission";
        else if ([error hasPrefix:@"Google"]) {
            category = @"google-request";
            if ([error containsString:@"CALLER_IDENTITY_REQUIRED"]) category = @"caller-identity-required";
            for (NSString* code in @[@"BadAuthentication", @"NeedsBrowser", @"UNREGISTERED_ON_API_CONSOLE", @"ServiceUnavailable", @"DeviceManagementRequired", @"CaptchaRequired"])
                if ([error hasSuffix:[@": " stringByAppendingString:code]]) category = code;
        }
        event[@"category"] = category;
        event[@"failureCode"] = AccountFailureCode(error);
    }
    [accountEvents addObject:event]; if (accountEvents.count > 64) [accountEvents removeObjectAtIndex:0];
}

static NSString* const kAuthenticatorLauncher = @"/Library/Application Support/Mac.apk/ProtectedAccounts/Authenticator Launcher.app/Contents/MacOS/AuthenticatorLaunch";
static NSString* const kAuthenticatorPackage = @"com.google.android.apps.authenticator2";

static bool AuthenticatorLauncherInstalled() {
    for (std::filesystem::path path(kAuthenticatorLauncher.fileSystemRepresentation); !path.empty(); path = path.parent_path()) {
        if (!ProtectedNode(path)) return false;
        if (path == path.root_path()) break;
    }
    return SignatureHash(kAuthenticatorLauncher) != nil;
}

static NSDictionary* LaunchIsolatedGuest(NSDictionary* request, NSString* requiredPackage = nil);

static NSDictionary* HandleAccountRequest(pid_t peer, NSDictionary* request) {
    if (![request isKindOfClass:NSDictionary.class] || ![request[@"op"] isKindOfClass:NSString.class]) return Failure(@"Invalid account request");
    NSString* op = request[@"op"];
    if ([op isEqual:@"launch-authenticator"]) {
        if (![ExecutablePath(peer) isEqual:kAuthenticatorLauncher] || !AuthenticatorLauncherInstalled()
                || !ProcessMatches(peer, kAuthenticatorLauncher)) return Failure(@"Open the installed Authenticator launcher to start this app");
        // This launcher can start Authenticator only, with no diagnostic or account-manager access.
        return LaunchIsolatedGuest(@{@"apk":request[@"apk"] ?: NSNull.null, @"reuseExisting":@YES}, kAuthenticatorPackage);
    }
    bool manager = ProcessMatches(peer, managerPath);
    #ifndef MACAPK_ACCOUNT_SERVICE_TESTING
    if (manager && !ProtectedManagerInstallation()) return Failure(@"Complete Google account support setup, then reopen Mac.apk.");
    #endif
    if ([op isEqual:@"launch-isolated"]) {
        if (!manager) return Failure(@"Only the Mac.apk launcher can start protected apps");
        return LaunchIsolatedGuest(request);
    }
    if ([op isEqual:@"register"]) {
        if (!manager) return Failure(@"Only the Mac.apk launcher can register app sessions");
        #ifndef MACAPK_ACCOUNT_SERVICE_TESTING
        // APK signatures attest the package, not the writable converted-code
        // cache a guest actually loads. Fail closed until a trusted launch
        // pipeline binds the verified package to the executing code.
        return Failure(@"Protected app login is not enabled: app execution isolation still needs verification.");
#endif
        pid_t pid = [request[@"pid"] intValue];
        if (!Birth(pid) || !ProcessMatches(pid, runtimePath)) return Failure(@"App runtime identity could not be verified");
        if (![request[@"apk"] isKindOfClass:NSString.class]) return Failure(@"Missing app package");
        NSDictionary* identity = Worker(@{@"op":@"describe-apk", @"apk":request[@"apk"]});
        if (![identity[@"ok"] boolValue]) return Failure(@"The APK contents and signing identity could not be verified");
        NSMutableDictionary* stored = [identity mutableCopy]; stored[@"apk"] = request[@"apk"];
        sessions[pid] = {Birth(pid), stored, runtimePath};
        return @{@"ok":@YES};
    }
    NSDictionary* identity = nil;
    auto found = sessions.find(peer);
    if (!manager) {
        if (found == sessions.end() || !Birth(peer) || found->second.birth != Birth(peer)
                || !ProcessMatches(peer, found->second.executable)) return Failure(@"Open this app from the Mac.apk launcher to enable protected accounts");
        identity = found->second.identity;
    }
    if ([op isEqual:@"diagnostics"]) {
        if (!manager) return Failure(@"Only the launcher can inspect account diagnostics");
        NSString* error = nil; NSDictionary* state = [vault load:&error interactive:NO];
        NSMutableArray* queueStatus = [NSMutableArray new];
        for (NSDictionary* item in state[@"auditQueue"])
            [queueStatus addObject:@{@"state":item[@"failureCode"] ?: @"pending", @"lastAttempt":item[@"lastAttempt"] ?: @0}];
        return @{@"ok":@YES, @"events":[accountEvents copy] ?: @[], @"consentUploads":queueStatus,
                 @"consentQueueAccessible":@(state != nil)};
    }
    if (!manager && [op isEqual:@"compatibility-event"]) {
        NSString* phase = request[@"phase"]; NSString* category = request[@"category"];
        if (![@[@"webview-progress", @"messages-account-load", @"authenticator-pointer", @"authenticator-profiles", @"authenticator-selectable", @"authenticator-features", @"authenticator-click", @"authenticator-click-return", @"authenticator-click-error", @"authenticator-overlay-error", @"authenticator-activity-start", @"authenticator-task-error", @"authenticator-service-unavailable", @"authenticator-account-id", @"authenticator-consent", @"authenticator-http2", @"authenticator-ui-metrics", @"authenticator-avatar"] containsObject:phase]
                || ![@[@"ok", @"permission", @"missing-method", @"missing-class", @"reflection-access", @"unavailable", @"runtime", @"linkage"] containsObject:category])
            return Failure(@"Unsupported diagnostic category");
        NSMutableDictionary* event = [@{@"operation":phase, @"caller":identity[@"package"], @"category":category,
            @"count":@(std::min(256, std::max(0, [request[@"count"] intValue])))} mutableCopy];
        NSString* site = request[@"site"];
        if ([phase isEqual:@"webview-progress"] && ![@[@"start", @"finish", @"handshake_resource", @"port_created",
                @"port_sent", @"port_received", @"port_reply", @"picker_ok", @"picker_cancel", @"picker_orphaned", @"activity_result", @"renderer_gone", @"load_error",
                @"switch_enter", @"switch_return", @"switch_wait", @"switch_done", @"switch_failed",
                @"host_restored", @"view_detached", @"view_unlaid", @"view_visible", @"view_hidden",
                @"selected_host_restored", @"selected_view_detached", @"selected_view_unlaid", @"selected_view_visible", @"selected_view_hidden",
                @"selected_switch_enter", @"selected_switch_return", @"selected_switch_wait", @"selected_switch_done", @"selected_switch_failed",
                @"selected_start", @"selected_finish", @"selected_handshake_resource", @"selected_port_created", @"selected_port_sent", @"selected_port_received", @"selected_port_reply", @"selected_renderer_gone", @"selected_load_error"] containsObject:site ?: NSNull.null])
            return Failure(@"Unsupported web progress stage");
        NSCharacterSet* identifiers = [NSCharacterSet characterSetWithCharactersInString:@"ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789_.$<>"];
        if ([site isKindOfClass:NSString.class] && site.length > 0 && site.length <= 160
                && [site rangeOfCharacterFromSet:identifiers.invertedSet].location == NSNotFound) event[@"site"] = site;
        NSString* exception = request[@"exception"];
        if ([exception isKindOfClass:NSString.class] && exception.length > 0 && exception.length <= 160
                && [exception rangeOfCharacterFromSet:identifiers.invertedSet].location == NSNotFound) event[@"exception"] = exception;
        if ([request[@"sites"] isKindOfClass:NSArray.class]) {
            NSMutableArray* sites = [NSMutableArray array];
            for (id entry in request[@"sites"]) {
                if (sites.count == 8) break;
                if ([entry isKindOfClass:NSString.class] && [entry length] > 0 && [entry length] <= 160
                        && [entry rangeOfCharacterFromSet:identifiers.invertedSet].location == NSNotFound) [sites addObject:entry];
            }
            event[@"sites"] = sites;
        }
        if ([request[@"statusCode"] isKindOfClass:NSNumber.class]) {
            int code = [request[@"statusCode"] intValue];
            if (code >= -1 && code <= 100000) event[@"statusCode"] = @(code);
        }
        if ([@[@"AccountDataService.API", @"People.API_1P", @"People.API", @"GoogleAuth.API", @"Audit.API", @"MdiSync.API",
                @"MobStoreFile.API", @"Phenotype.API", @"ClearcutLogger.API", @"ClearcutLoggerSampling.API",
                @"ClientTelemetry.API"] containsObject:request[@"api"] ?: NSNull.null]) event[@"api"] = request[@"api"];
        // Repeated background failures must not erase the user-action trace.
        // Retain the latest occurrence of each identical sanitized event.
        [accountEvents removeObject:event];
        [accountEvents addObject:event];
        if (accountEvents.count > 64) [accountEvents removeObjectAtIndex:0];
        return @{@"ok":@YES};
    }
    if ([op isEqual:@"guest-status"]) {
        if (!manager) return Failure(@"Only the launcher can inspect isolated launches");
        return @{@"ok":@YES, @"status":guestResults[[request[@"pid"] description]] ?: @{}};
    }
    if (!manager && [op isEqual:@"session-status"])
        return @{@"ok":@YES, @"package":identity[@"package"], @"isolated":@YES};
    if (!manager && [op isEqual:@"isolation-test-result"]) {
        if (!found->second.probe) return Failure(@"This app is not an isolation self-test");
        guestResults[[@(peer) description]] = @{@"running":@YES, @"ownWrite":@([request[@"ownWrite"] boolValue]),
            @"foreignDenied":@([request[@"foreignDenied"] boolValue]), @"codeDenied":@([request[@"codeDenied"] boolValue]), @"isolated":@YES};
        return @{@"ok":@YES};
    }
    NSString* error = nil;
    NSMutableDictionary* state = [vault load:&error interactive:manager];
    if (!state) return Failure(error);
    if ([op isEqual:@"migrate"]) {
        if (!manager) return Failure(@"Only Mac.apk Accounts can migrate credentials");
        NSDictionary* legacy = Worker(@{@"op":@"read-legacy"});
        if (![legacy[@"ok"] boolValue]) return Failure(@"Legacy account state could not be read");
        NSArray* keychainRows = @[];
#ifndef MACAPK_ACCOUNT_SERVICE_TESTING
        keychainRows = LegacyKeychain(&error);
        if (!keychainRows) return Failure(error);
        for (NSDictionary* row in keychainRows) {
            NSString* key = row[(__bridge NSString*)kSecAttrAccount];
            NSData* data = row[(__bridge NSString*)kSecValueData];
            NSString* value = [data isKindOfClass:NSData.class] ? [[NSString alloc] initWithData:data encoding:NSUTF8StringEncoding] : nil;
            if (![key isKindOfClass:NSString.class] || !value) return Failure(@"Legacy Keychain credential is invalid. Migration stopped.");
            if (!state[@"properties"][key]) state[@"properties"][key] = value;
        }
#endif
        // Never replace an existing Keychain credential with a stale legacy copy.
        for (NSString* key in legacy[@"properties"]) if (!state[@"properties"][key]) state[@"properties"][key] = legacy[@"properties"][key];
        if (![vault save:state error:&error]) return Failure(error);
        for (NSDictionary* row in keychainRows) {
            NSData* reference = row[(__bridge NSString*)kSecValuePersistentRef];
            if (!reference || SecItemDelete((__bridge CFDictionaryRef)@{(__bridge NSString*)kSecValuePersistentRef:reference}))
                return Failure(@"Keychain migration succeeded; a legacy Keychain item could not be removed.");
        }
        NSDictionary* cleaned = Worker(@{@"op":@"clean-legacy"});
        return [cleaned[@"ok"] boolValue] ? @{@"ok":@YES} : Failure(@"Keychain migration succeeded; the legacy copy could not be removed");
    }
    if ([op isEqual:@"grants"]) {
        if (!manager) return Failure(@"Only Mac.apk Accounts can inspect grants");
        return @{@"ok":@YES, @"grants":state[@"grants"]};
    }
    if ([op isEqual:@"revoke"]) {
        if (!manager) return Failure(@"Only Mac.apk Accounts can revoke grants");
        NSIndexSet* matches = [state[@"grants"] indexesOfObjectsPassingTest:^BOOL(NSDictionary* grant, NSUInteger i, BOOL* stop) {
            return [grant[@"id"] isEqual:request[@"id"]];
        }];
        for (NSDictionary* grant in [state[@"grants"] objectsAtIndexes:matches]) RemoveAppData(state, grant);
        [state[@"grants"] removeObjectsAtIndexes:matches]; [cachedTokens removeAllObjects]; [cachedProfiles removeAllObjects];
        [denied removeAllObjects];
        return [vault save:state error:&error] ? @{@"ok":@YES} : Failure(error);
    }
    if ([op isEqual:@"choose-account"]) {
        // The existing verified app session and per-account approval apply to
        // every app using the shared chooser.
        if (manager) return Failure(@"Only an app session can use the shared account chooser");
        NSArray* names = Accounts(state);
        NSInteger choice = names.count ? ChooseSavedAccount(names) : -2;
        if (choice == -1) return @{@"ok":@YES, @"email":NSNull.null};
        if (choice == -2) return HandleAccountRequest(peer, @{@"op":@"signin"});
        if (choice < 0 || (NSUInteger)choice >= names.count) return Failure(@"Invalid account selection");
        NSString* email = names[choice];
        if (!Approve(state, identity, email, @"accounts", &error)) return Failure(error);
        return @{@"ok":@YES, @"email":email};
    }
    if ([op isEqual:@"signin"]) {
        NSString* requestID = [request[@"requestID"] isKindOfClass:NSString.class] ? request[@"requestID"] : NSUUID.UUID.UUIDString;
        std::string signInID(requestID.UTF8String);
        {
            std::lock_guard<std::mutex> guard(cancelMutex);
            if (cancelledSignIns.erase(signInID)) return @{@"ok":@YES, @"email":[NSNull null]};
            activeSignIn = signInID;
        }
        if (!manager && !Prompt(@"Add a Google account?", @"This app requests a new Google account. The protected Mac.apk account service will open Google's sign-in page.", @"Continue"))
            return Failure(@"Sign-in cancelled");
        std::string oauth = MacApkPresentGoogleSignIn([signInID] {
            std::lock_guard<std::mutex> guard(cancelMutex);
            return cancelledSignIns.count(signInID) != 0;
        });
        bool cancelled;
        {
            std::lock_guard<std::mutex> guard(cancelMutex);
            activeSignIn.clear(); cancelled = cancelledSignIns.erase(signInID) > 0;
        }
        if (cancelled) { std::fill(oauth.begin(), oauth.end(), '\0'); return @{@"ok":@YES, @"email":[NSNull null]}; }
        if (oauth.empty()) return @{@"ok":@YES, @"email":[NSNull null]};
        NSDictionary* response = Worker(@{@"op":@"exchange", @"oauth":[NSString stringWithUTF8String:oauth.c_str()], @"properties":state[@"properties"]});
        std::fill(oauth.begin(), oauth.end(), '\0');
        if (!SaveWorker(state, response, &error)) return Failure(error);
        return @{@"ok":@YES, @"email":response[@"email"]};
    }
    if ([op isEqual:@"accounts"]) {
        NSMutableArray* rows = [NSMutableArray new];
        for (NSString* email in Accounts(state)) {
            if (!manager && !Approve(state, identity, email, @"accounts", &error)) continue;
            NSString* services = state[@"properties"][[NSString stringWithFormat:@"account.%@.data.services", email]] ?: @"";
            [rows addObject:@{@"email":email, @"services":services}];
        }
        if (error && !rows.count) return Failure(error);
        return @{@"ok":@YES, @"accounts":rows};
    }
    NSString* account = request[@"account"];
    if (![account isKindOfClass:NSString.class] || ![Accounts(state) containsObject:account]) return Failure(@"Google account is unavailable");
    if ([op isEqual:@"signout"]) {
        if (!manager) return Failure(@"Remove accounts in Mac.apk Accounts");
        NSString* prefix = [NSString stringWithFormat:@"account.%@.", account];
        NSString* tokens = [NSString stringWithFormat:@"token.%@.", account];
        for (NSString* key in [state[@"properties"] allKeys]) if ([key hasPrefix:prefix] || [key hasPrefix:tokens]) [state[@"properties"] removeObjectForKey:key];
        NSIndexSet* grants = [state[@"grants"] indexesOfObjectsPassingTest:^BOOL(NSDictionary* row, NSUInteger i, BOOL* stop) { return [row[@"account"] isEqual:account]; }];
        for (NSDictionary* grant in [state[@"grants"] objectsAtIndexes:grants]) RemoveAppData(state, grant);
        [state[@"grants"] removeObjectsAtIndexes:grants]; [cachedTokens removeAllObjects]; [cachedProfiles removeAllObjects];
        return [vault save:state error:&error] ? @{@"ok":@YES} : Failure(error);
    }
    if (manager) return Failure(@"The account manager does not issue app tokens");
    if (!Approve(state, identity, account, @"accounts", &error)) return Failure(error);
    if ([op isEqual:@"account-data"] || [op isEqual:@"set-account-data"]) {
        NSString* key = request[@"key"];
        if (![key isKindOfClass:NSString.class] || key.length > 1024) return Failure(@"Invalid account attribute");
        bool publicKey = [@[@"services", @"accountId", @"firstName", @"lastName"] containsObject:key];
        bool ownKey = [key hasPrefix:@"signin."];
        if (!publicKey && !ownKey) return Failure(@"Account attribute is not accessible");
        NSString* storage = publicKey ? [NSString stringWithFormat:@"account.%@.data.%@", account, key]
                : [NSString stringWithFormat:@"app.%@.%@", GrantKey(identity, account, @"data"), key];
        if ([op isEqual:@"set-account-data"]) {
            if (!ownKey) return Failure(@"Google account metadata is read-only");
            id value = request[@"value"];
            if (value == [NSNull null]) [state[@"properties"] removeObjectForKey:storage];
            else if ([value isKindOfClass:NSString.class] && [value length] <= 8192) state[@"properties"][storage] = value;
            else return Failure(@"Invalid account attribute value");
            if (![vault save:state error:&error]) return Failure(error);
        }
        return @{@"ok":@YES, @"value":state[@"properties"][storage] ?: [NSNull null]};
    }
    if ([op isEqual:@"profile-photo"]) {
        if (![identity[@"package"] isEqual:@"com.google.android.apps.authenticator2"])
            return Failure(@"Unsupported profile caller");
        if (!Approve(state, identity, account, @"profile-photo", &error)) return Failure(error);
        NSString* key=GrantKey(identity, account, @"profile-photo");
        NSDictionary* current=Worker(@{@"op":@"describe-apk", @"apk":identity[@"apk"]});
        if (![current[@"ok"] boolValue] || ![current[@"apkDigest"] isEqual:identity[@"apkDigest"]])
            return Failure(@"App package changed. Reopen it from Mac.apk.");
        NSDictionary* cached=cachedProfiles[key];
        if ([cached[@"expiry"] doubleValue]>NSDate.date.timeIntervalSince1970)
            return @{@"ok":@YES, @"profile":cached[@"profile"]};
        NSDictionary* response=Worker(@{@"op":@"profile-photo", @"account":account,
            @"package":identity[@"package"], @"signature":identity[@"signature"], @"properties":state[@"properties"]});
        if (!SaveWorker(state,response,&error)) return Failure(error);
        NSDictionary* profile=response[@"profile"];
        if (![profile isKindOfClass:NSDictionary.class]) return Failure(@"Google profile response was invalid");
        if (cachedProfiles.count>=32) [cachedProfiles removeObjectForKey:cachedProfiles.allKeys.firstObject];
        cachedProfiles[key]=@{@"profile":profile, @"expiry":@(NSDate.date.timeIntervalSince1970+3600)};
        return @{@"ok":@YES, @"profile":profile};
    }
    if ([op isEqual:@"audit-record"]) {
        if (![identity[@"package"] isEqual:@"com.google.android.apps.authenticator2"]
                || ![request[@"mode"] isKindOfClass:NSNumber.class]
                || ![@[@1, @2] containsObject:request[@"mode"]]
                || ![request[@"component"] isEqual:@234]
                || ![request[@"records"] isKindOfClass:NSArray.class] || [request[@"records"] count] != 1)
            return Failure(@"Unsupported consent request");
        for (id record in request[@"records"])
            if (![record isKindOfClass:NSString.class] || ![record length] || [record length] > 87384)
                return Failure(@"Invalid consent record size");
        for (NSString* key in @[@"trace", @"audit"])
            if (request[key] && (![request[key] isKindOfClass:NSString.class] || [request[key] length] > 87384))
                return Failure(@"Invalid consent token size");
        if (!Approve(state, identity, account, @"consent-recording", &error)) return Failure(error);
        NSDictionary* current = Worker(@{@"op":@"describe-apk", @"apk":identity[@"apk"]});
        if (![current[@"ok"] boolValue] || ![current[@"apkDigest"] isEqual:identity[@"apkDigest"]])
            return Failure(@"App package changed. Reopen it from Mac.apk.");
        // Construct the worker request explicitly: guest-supplied identities,
        // destinations, scopes and credential fields cannot cross this boundary.
        NSMutableDictionary* q = [@{@"op":@"audit-record", @"account":account,
            @"package":identity[@"package"], @"signature":identity[@"signature"],
            @"versionName":current[@"versionName"] ?: @"", @"versionCode":current[@"versionCode"] ?: @0,
            @"properties":state[@"properties"], @"mode":request[@"mode"],
            @"component":@234, @"records":request[@"records"]} mutableCopy];
        for (NSString* key in @[@"trace", @"audit"]) if (request[key]) q[key] = request[key];
        if ([request[@"mode"] intValue] == 2) {
            q[@"op"] = @"audit-validate";
            NSDictionary* validated = Worker(q);
            if (![validated[@"ok"] boolValue] || ![validated[@"validated"] isEqual:@YES])
                return Failure(@"Consent record could not be validated");
            NSMutableArray* queue = ConsentQueue(state);
            NSData* identityBytes = Encode(@[account, identity[@"package"], identity[@"signer"], identity[@"apkDigest"],
                    request[@"records"], request[@"trace"] ?: NSNull.null, request[@"audit"] ?: NSNull.null]);
            unsigned char digest[CC_SHA256_DIGEST_LENGTH]; CC_SHA256(identityBytes.bytes, (CC_LONG)identityBytes.length, digest);
            NSMutableString* recordID = [NSMutableString new]; for (auto c : digest) [recordID appendFormat:@"%02x", c];
            for (NSDictionary* existing in queue) if ([existing[@"id"] isEqual:recordID]) {
                ScheduleConsentUpload();
                return @{@"ok":@YES, @"cached":@YES, @"delivered":@NO};
            }
            if (!queue || queue.count >= 8) return Failure(@"Consent upload queue is full. No new consent was saved.");
            [q removeObjectForKey:@"properties"]; [q removeObjectForKey:@"op"];
            q[@"id"] = recordID; q[@"signer"] = identity[@"signer"];
            q[@"apk"] = identity[@"apk"]; q[@"apkDigest"] = identity[@"apkDigest"];
            q[@"recorded"] = @(NSDate.date.timeIntervalSince1970 * 1000);
            [queue addObject:q];
            if (![vault save:state error:&error]) return Failure(error);
            ScheduleConsentUpload();
            // SUCCESS_CACHE acknowledges verified Keychain persistence only;
            // it does not claim Google's acceptance or successful code sync.
            return @{@"ok":@YES, @"cached":@YES, @"delivered":@NO};
        }
        NSDictionary* response = Worker(q);
        if (![response[@"ok"] boolValue]) {
            NSString* reason = response[@"error"] ?: @"Google consent delivery failed";
            ConsentFailureNotice(reason);
            return Failure(reason);
        }
        if (![response[@"delivered"] isEqual:@YES]) return Failure(@"Google consent was not delivered");
        if (!SaveWorker(state, response, &error)) return Failure(error);
        return @{@"ok":@YES, @"delivered":@YES};
    }
    NSString* scope = request[@"scope"];
    if (![scope isKindOfClass:NSString.class] || !scope.length || scope.length > 8192) return Failure(@"Invalid account permission");
    NSString* cacheKey = GrantKey(identity, account, scope);
    if ([op isEqual:@"invalidate"]) {
        for (NSString* key in [cachedTokens allKeys]) {
            NSDictionary* cached = cachedTokens[key];
            if ([cached[@"package"] isEqual:identity[@"package"]] && [cached[@"signer"] isEqual:identity[@"signer"]]
                    && [cached[@"account"] isEqual:account] && ([scope isEqual:@"*"] || [key isEqual:cacheKey]))
                [cachedTokens removeObjectForKey:key];
        }
        return @{@"ok":@YES};
    }
    if (![@[@"token", @"cached-token"] containsObject:op]) return Failure(@"Unsupported protected account operation");
    if (!Approve(state, identity, account, scope, &error)) return Failure(error);
    NSDictionary* cached = cachedTokens[cacheKey];
    if ([op isEqual:@"cached-token"]) {
        bool valid = cached && [cached[@"expiry"] doubleValue] > NSDate.date.timeIntervalSince1970 + 300;
        return @{@"ok":@YES, @"token":valid ? cached[@"token"] : [NSNull null]};
    }
    // Recheck the APK before minting a token; a replaced package invalidates its session.
    NSDictionary* current = Worker(@{@"op":@"describe-apk", @"apk":identity[@"apk"]});
    if (![current[@"ok"] boolValue] || ![current[@"apkDigest"] isEqual:identity[@"apkDigest"]]) return Failure(@"App package changed. Reopen it from Mac.apk.");
    NSMutableDictionary* q = [request mutableCopy];
    q[@"properties"] = state[@"properties"]; q[@"package"] = identity[@"package"]; q[@"signature"] = identity[@"signature"];
    // Only known Google request options can be forwarded, never identity fields or a master token.
    NSMutableDictionary* extra = [NSMutableDictionary new];
    NSDictionary* requested = request[@"extra"];
    if (requested && ![requested isKindOfClass:NSDictionary.class]) return Failure(@"Invalid Google token options");
    for (NSString* key in @[@"oauth2_prompt", @"it_caveat_types", @"include_granted_scopes"]) {
        if ([requested[key] isKindOfClass:NSString.class]) extra[key] = requested[key];
    }
    q[@"extra"] = extra;
    NSDictionary* response = Worker(q);
    if (!SaveWorker(state, response, &error)) return Failure(error);
    NSDictionary* values = response[@"response"];
    if (values[@"Auth"] && values[@"Expiry"]) cachedTokens[cacheKey] = @{@"token":values[@"Auth"], @"expiry":@([values[@"Expiry"] doubleValue]), @"package":identity[@"package"], @"signer":identity[@"signer"], @"account":account};
    return @{@"ok":@YES, @"response":values ?: @{}};
}

static pid_t ReusableGuest(NSDictionary* wanted, NSString* executable) {
    for (const auto& entry : sessions) {
        const AccountSession& session = entry.second;
        if (!session.probe && !session.diagnostic && session.birth && session.birth == Birth(entry.first)
                && [session.executable isEqual:executable]
                && [session.identity[@"package"] isEqual:wanted[@"package"]]
                && [session.identity[@"signer"] isEqual:wanted[@"signer"]]
                && [session.identity[@"apkDigest"] isEqual:wanted[@"apkDigest"]]
                && ProcessMatches(entry.first, executable)) return entry.first;
    }
    return 0;
}

static NSDictionary* LaunchIsolatedGuest(NSDictionary* request, NSString* requiredPackage) {
    NSString* source = request[@"apk"];
    if (![source isKindOfClass:NSString.class]) return Failure(@"Choose an installed APK to launch");
    NSDictionary* wanted = Worker(@{@"op":@"describe-apk", @"apk":source});
    if (![wanted[@"ok"] boolValue]) return Failure(@"The selected APK could not be verified");
    if (requiredPackage && ![wanted[@"package"] isEqual:requiredPackage]) return Failure(@"The selected APK is not Google Authenticator");
    // The installed package and executable are administrator-owned. User-writable
    // converted jars and launch arguments never determine an app session identity.
    NSData* pair = Encode(@[wanted[@"package"], wanted[@"signer"]]);
    unsigned char digest[CC_SHA256_DIGEST_LENGTH]; CC_SHA256(pair.bytes, (CC_LONG)pair.length, digest);
    NSMutableString* key = [NSMutableString new]; for (auto c : digest) [key appendFormat:@"%02x", c];
    NSString* root = @"/Library/Application Support/Mac.apk/ProtectedAccounts";
    NSString* displayName = @{@"com.google.android.apps.authenticator2":@"Authenticator",
                              @"com.google.android.apps.messaging":@"Messages"}[wanted[@"package"]];
    NSString* relative = displayName
        ? [NSString stringWithFormat:@"Guests/%@/%@/%@.app", key, wanted[@"apkDigest"], displayName]
        : [NSString stringWithFormat:@"Guests/%@/%@.app", key, wanted[@"apkDigest"]];
    NSString* bundlePath = [root stringByAppendingPathComponent:relative];
    NSString* executable = [bundlePath stringByAppendingPathComponent:@"Contents/MacOS/macapk-runtime"];
    if (!ProtectedNode(std::filesystem::path(executable.UTF8String)) || !SignatureHash(executable))
        return Failure(@"This verified app version has no installed isolated runtime. Build and install its matching protected account package first.");
    NSDictionary* metadata = [NSDictionary dictionaryWithContentsOfFile:[bundlePath stringByAppendingPathComponent:@"Contents/Info.plist"]];
    NSString* base = metadata[@"MacApkBaseApk"];
    if (![base isKindOfClass:NSString.class] || ![base.lastPathComponent isEqual:base] || ![base.pathExtension isEqual:@"apk"])
        return Failure(@"Protected app package metadata is invalid");
    NSString* apk = [bundlePath stringByAppendingPathComponent:[@"Contents/app" stringByAppendingPathComponent:base]];
    NSDictionary* installed = Worker(@{@"op":@"describe-apk", @"apk":apk});
    if (![installed[@"ok"] boolValue] || ![installed[@"apkDigest"] isEqual:wanted[@"apkDigest"]]
            || ![installed[@"signer"] isEqual:wanted[@"signer"]] || ![installed[@"package"] isEqual:wanted[@"package"]])
        return Failure(@"Installed protected APK identity does not match the selected app");
    if ([request[@"reuseExisting"] boolValue] && !request[@"uiDiagnostics"] && ![request[@"probe"] boolValue]) {
        pid_t existing = ReusableGuest(installed, executable);
        if (existing) return @{@"ok":@YES, @"pid":@(existing), @"reused":@YES};
    }
    // socketpair is an unguessable inherited capability, not a shared filename.
    int channel[2];
    if (socketpair(AF_UNIX, SOCK_STREAM, 0, channel)) return Failure(@"Could not create an isolated app session");
    fcntl(channel[0], F_SETFD, FD_CLOEXEC); fcntl(channel[1], F_SETFD, FD_CLOEXEC);
    posix_spawn_file_actions_t actions; posix_spawn_file_actions_init(&actions);
    posix_spawnattr_t attributes; posix_spawnattr_init(&attributes);
    posix_spawnattr_setflags(&attributes, POSIX_SPAWN_CLOEXEC_DEFAULT);
    posix_spawn_file_actions_addopen(&actions, 0, "/dev/null", O_RDONLY, 0);
    posix_spawn_file_actions_addopen(&actions, 1, "/dev/null", O_WRONLY, 0);
    posix_spawn_file_actions_addopen(&actions, 2, "/dev/null", O_WRONLY, 0);
    posix_spawn_file_actions_adddup2(&actions, channel[1], 3);
    if (channel[0] != 3) posix_spawn_file_actions_addclose(&actions, channel[0]);
    if (channel[1] != 3) posix_spawn_file_actions_addclose(&actions, channel[1]);
    char* arguments[] = {(char*)executable.fileSystemRepresentation, (char*)"--account-session-fd", (char*)"3", nullptr};
    NSString* diagnostic = request[@"uiDiagnostics"];
    if (diagnostic && (![@[@"baseline", @"no-shadow", @"draw-only"] containsObject:diagnostic]
            || ![wanted[@"package"] isEqual:@"com.google.android.apps.authenticator2"])) {
        close(channel[0]); close(channel[1]);
        posix_spawnattr_destroy(&attributes); posix_spawn_file_actions_destroy(&actions);
        return Failure(@"Unsupported UI diagnostic mode");
    }
    std::string diagnosticEnv = "MACAPK_AUTH_UI_DIAGNOSTICS=" + std::string(diagnostic ? diagnostic.UTF8String : "");
    char* environment[] = {(char*)"PATH=/usr/bin:/bin:/usr/sbin:/sbin", (char*)"MACAPK_LOG_LEVEL=4", (char*)"MACAPK_GMS_HONEST_IDENTITY=1", diagnosticEnv.data(), nullptr};
    pid_t pid = 0;
    int result = posix_spawn(&pid, executable.fileSystemRepresentation, &actions, &attributes, arguments, environment);
    posix_spawnattr_destroy(&attributes); posix_spawn_file_actions_destroy(&actions); close(channel[1]);
    if (result) { close(channel[0]); return Failure(@"The macOS isolated app could not start"); }
    // Kernel birth and code identity are checked before the app receives its
    // bootstrap frame or can load a single guest class.
    bool valid = false;
    for (int i = 0; i < 100; ++i) { if (Birth(pid) && ProcessMatches(pid, executable)) { valid = true; break; } usleep(10000); }
    if (!valid) { close(channel[0]); kill(pid, SIGTERM); waitpid(pid, nullptr, 0); return Failure(@"Isolated app process identity could not be verified"); }
    NSMutableDictionary* identity = [installed mutableCopy]; identity[@"apk"] = apk;
    bool probe = [request[@"probe"] boolValue];
    sessions[pid] = {Birth(pid), identity, executable, probe, diagnostic != nil};
    guestResults[[@(pid) description]] = @{@"running":@YES};
    NSData* bootstrap = Encode(@{@"ok":@YES, @"probe":@(probe), @"uiDiagnostics":diagnostic ?: @""});
    if (!sendFrame(channel[0], std::string((const char*)bootstrap.bytes, bootstrap.length))) {
        sessions.erase(pid); close(channel[0]); kill(pid, SIGTERM); waitpid(pid, nullptr, 0); return Failure(@"Isolated app session handshake failed");
    }
    int connection = channel[0];
    dispatch_async(dispatch_get_global_queue(QOS_CLASS_USER_INITIATED, 0), ^{
        @autoreleasepool {
            std::string frame;
            while (readFrame(connection, frame)) {
                NSDictionary* request = Decode([NSData dataWithBytes:frame.data() length:frame.size()]);
                NSDictionary* answer;
                { std::lock_guard<std::mutex> serial(requestMutex);
                  @try { answer = HandleAccountRequest(pid, request); }
                  @catch (NSException* exception) { answer = Failure(@"Protected app request was rejected"); }
                  RecordAccountReply(pid, request, answer); }
                NSData* data = Encode(answer);
                if (!sendFrame(connection, std::string((const char*)data.bytes, data.length))) break;
            }
            close(connection); int status = 0; waitpid(pid, &status, 0);
            std::lock_guard<std::mutex> serial(requestMutex);
            NSString* key = [@(pid) description];
            NSMutableDictionary* result = [guestResults[key] mutableCopy] ?: [NSMutableDictionary new];
            result[@"running"] = @NO; result[@"exitStatus"] = @(WIFEXITED(status) ? WEXITSTATUS(status) : -1);
            guestResults[key] = result; sessions.erase(pid);
        }
    });
    return @{@"ok":@YES, @"pid":@(pid), @"uiDiagnostics":diagnostic ?: @""};
}

static NSString* const kAccountBrokerPath = @"/Library/Application Support/Mac.apk/ProtectedAccounts/Resources/macapk-accounts";

static bool IsInstalledProtectedGuest(NSString* path) {
    return [path hasPrefix:@"/Library/Application Support/Mac.apk/ProtectedAccounts/Guests/"]
        && [path hasSuffix:@".app/Contents/MacOS/macapk-runtime"];
}

static bool IsInstalledProtectedProcess(NSString* path) {
    NSString* root = @"/Library/Application Support/Mac.apk/ProtectedAccounts/";
    return [path isEqual:@"/Applications/Droidover.app/Contents/MacOS/MacApk"]
        || [path isEqual:@"/Applications/Mac.apk.app/Contents/MacOS/MacApk"]
        || [path isEqual:kAuthenticatorLauncher]
        || [path isEqual:kAccountBrokerPath]
        || [path isEqual:[root stringByAppendingString:@"manager/Mac.apk Protected Test.app/Contents/MacOS/MacApk"]]
        || IsInstalledProtectedGuest(path);
}
// Installer-only lifecycle operation. It can stop only the fixed protected test
// processes; it never opens Keychain or touches application data.
static int StopInstalledProtectedProcesses() {
    int count = proc_listallpids(nullptr, 0);
    if (count <= 0) return 1;
    std::vector<pid_t> pids(count + 128);
    count = proc_listallpids(pids.data(), (int)(pids.size() * sizeof(pid_t)));
    for (int i = 0; i < count && i < (int)pids.size(); ++i) {
        pid_t pid = pids[i]; if (pid <= 1 || pid == getpid()) continue;
        char path[PROC_PIDPATHINFO_MAXSIZE] = {};
        if (proc_pidpath(pid, path, sizeof(path)) > 0 && IsInstalledProtectedProcess([NSString stringWithUTF8String:path])) kill(pid, SIGTERM);
    }
    return 0;
}

#ifndef MACAPK_ACCOUNT_SERVICE_TESTING
static int PrepareAuthenticatorUpdate(bool stopBroker) {
    int count = proc_listallpids(nullptr, 0);
    if (count <= 0) return 1;
    std::vector<pid_t> pids(count + 128);
    count = proc_listallpids(pids.data(), (int)(pids.size() * sizeof(pid_t)));
    if (count <= 0 || count >= (int)pids.size()) return 1;
    std::vector<std::pair<pid_t, uint64_t>> brokers;
    for (int i = 0; i < count; ++i) {
        if (pids[i] <= 1) continue;
        NSString* path = ExecutablePath(pids[i]);
        if (IsInstalledProtectedGuest(path) || [path isEqual:kAuthenticatorLauncher]) {
            std::fprintf(stderr, "Close the open protected app before updating Authenticator.\n");
            return 1;
        }
        if ([path isEqual:kAccountBrokerPath]) {
            uint64_t birth = Birth(pids[i]);
            if (birth) brokers.emplace_back(pids[i], birth);
        }
    }
    if (!stopBroker) {
        std::printf("Update ready. Running account services: %zu\n", brokers.size());
        return 0;
    }
    for (const auto& [pid, birth] : brokers) {
        if (Birth(pid) == birth && [ExecutablePath(pid) isEqual:kAccountBrokerPath]
                && kill(pid, SIGTERM) && errno != ESRCH) return 1;
    }
    for (int attempt = 0; attempt < 50; ++attempt) {
        if (std::none_of(brokers.begin(), brokers.end(), [](const auto& broker) {
            return Birth(broker.first) == broker.second;
        })) return 0;
        usleep(100000);
    }
    std::fprintf(stderr, "The old Mac.apk account service did not exit.\n");
    return 1;
}

int main(int argc, char** argv) {
    @autoreleasepool {
        if (argc == 2 && !strcmp(argv[1], "--stop-installed")) return StopInstalledProtectedProcesses();
        if (argc == 2 && !strcmp(argv[1], "--check-authenticator-update")) return PrepareAuthenticatorUpdate(false);
        if (argc == 2 && !strcmp(argv[1], "--prepare-authenticator-update")) return PrepareAuthenticatorUpdate(true);
        if (argc != 2 || (strcmp(argv[1], "--serve") && strcmp(argv[1], "--check-installation"))) return 2;
        signal(SIGPIPE, SIG_IGN); umask(0077);
        NSString* executable = ExecutablePath();
        if (!executable || !ProtectedInstallation(executable.UTF8String)) return 3;
        NSString* resources = executable.stringByDeletingLastPathComponent;
        runtimePath = [resources stringByAppendingPathComponent:@"macapk-runtime"];
        managerPath = [[NSFileManager defaultManager] isExecutableFileAtPath:@"/Applications/Droidover.app/Contents/MacOS/MacApk"]
            ? @"/Applications/Droidover.app/Contents/MacOS/MacApk"
            : @"/Applications/Mac.apk.app/Contents/MacOS/MacApk";
        if (!SignatureHash(runtimePath)) return 3;
        if (!(ProtectedManagerInstallation() && SignatureHash(managerPath)) && !AuthenticatorLauncherInstalled()) return 3;
        if (!strcmp(argv[1], "--check-installation")) return 0;
        NSString* root = ServiceRoot();
        if (![NSFileManager.defaultManager createDirectoryAtPath:root withIntermediateDirectories:YES attributes:@{NSFilePosixPermissions:@0700} error:nil]) return 4;
        struct stat info;
        if (lstat(root.fileSystemRepresentation, &info) || !S_ISDIR(info.st_mode) || info.st_uid != getuid() || (info.st_mode & 0077)) return 4;
        NSString* lockPath = [root stringByAppendingPathComponent:@"service.lock"];
        int lock = open(lockPath.fileSystemRepresentation, O_CREAT | O_NOFOLLOW | O_RDWR, 0600);
        if (lock < 0 || flock(lock, LOCK_EX | LOCK_NB)) return 0;
        NSString* socketPath = [root stringByAppendingPathComponent:@"service.sock"];
        sockaddr_un address = {}; address.sun_family = AF_UNIX;
        if (socketPath.length >= sizeof(address.sun_path)) return 4;
        strlcpy(address.sun_path, socketPath.fileSystemRepresentation, sizeof(address.sun_path));
        unlink(address.sun_path);
        int listener = socket(AF_UNIX, SOCK_STREAM, 0);
        if (listener >= 0) fcntl(listener, F_SETFD, FD_CLOEXEC);
        if (listener < 0 || bind(listener, (sockaddr*)&address, sizeof(address)) || chmod(address.sun_path, 0600) || listen(listener, 16)) return 4;
        vault = [ProtectedVault new]; denied = [NSMutableSet new]; cachedTokens = [NSMutableDictionary new]; cachedProfiles = [NSMutableDictionary new]; guestResults = [NSMutableDictionary new]; accountEvents = [NSMutableArray new];
        static dispatch_source_t consentTimer = dispatch_source_create(DISPATCH_SOURCE_TYPE_TIMER, 0, 0, dispatch_get_global_queue(QOS_CLASS_UTILITY, 0));
        dispatch_source_set_timer(consentTimer, DISPATCH_TIME_NOW, 900 * NSEC_PER_SEC, 30 * NSEC_PER_SEC);
        dispatch_source_set_event_handler(consentTimer, ^{ std::lock_guard<std::mutex> guard(requestMutex); ScheduleConsentUpload(); });
        dispatch_resume(consentTimer);
        [NSApplication sharedApplication]; [NSApp setActivationPolicy:NSApplicationActivationPolicyAccessory];
        dispatch_async(dispatch_get_global_queue(QOS_CLASS_USER_INITIATED, 0), ^{
            while (true) {
                int client = accept(listener, nullptr, nullptr);
                if (client < 0) continue;
                fcntl(client, F_SETFD, FD_CLOEXEC);
                dispatch_async(dispatch_get_global_queue(QOS_CLASS_USER_INITIATED, 0), ^{
                    @autoreleasepool {
                        uid_t uid; gid_t gid; pid_t pid = 0; socklen_t size = sizeof(pid);
                        timeval timeout = {15, 0}; setsockopt(client, SOL_SOCKET, SO_RCVTIMEO, &timeout, sizeof(timeout));
                        std::string frame;
                        if (!getpeereid(client, &uid, &gid) && uid == getuid()
                                && !getsockopt(client, SOL_LOCAL, LOCAL_PEERPID, &pid, &size) && readFrame(client, frame)) {
                            NSDictionary* q = Decode([NSData dataWithBytes:frame.data() length:frame.size()]);
                            NSDictionary* response;
                            if (![q isKindOfClass:NSDictionary.class]) response = Failure(@"Invalid account request");
                            else if ([q[@"op"] isEqual:@"cancel-signin"]) response = CancelSignIn(pid, q);
                            else { std::lock_guard<std::mutex> serial(requestMutex); @try { response = HandleAccountRequest(pid, q); }
                                @catch (NSException* exception) { response = Failure(@"Account request was rejected"); }
                                RecordAccountReply(pid, q, response); }
                            NSData* bytes = Encode(response);
                            sendFrame(client, std::string((const char*)bytes.bytes, bytes.length));
                        }
                        close(client);
                    }
                });
            }
        });
        [NSApp run];
    }
    return 0;
}
#endif
