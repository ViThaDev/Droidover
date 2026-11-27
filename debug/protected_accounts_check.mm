#define MACAPK_ACCOUNT_SERVICE_TESTING 1
#include "../runtime/src/account_service.mm"
#include <spawn.h>
#include <sys/wait.h>
#include <iostream>

// The memory-vault regression suite never opens a real Google sign-in window.
std::string MacApkPresentGoogleSignIn(std::function<bool()>) { return {}; }

@interface MemoryAccountVault : ProtectedVault
@property NSMutableDictionary* state;
@property BOOL denyRead;
@property BOOL denyWrite;
@end
@implementation MemoryAccountVault
- (NSMutableDictionary*)load:(NSString**)error interactive:(BOOL)interactive {
    if (_denyRead) { *error = @"Synthetic locked vault"; return nil; }
    return Decode(Encode(_state));
}
- (BOOL)save:(NSDictionary*)state error:(NSString**)error {
    if (_denyWrite) { *error = @"Synthetic readback denial"; return NO; }
    _state = Decode(Encode(state)); return YES;
}
@end
static int cleanups = 0;
static bool changedAPK = false;
static int auditCalls = 0;
static int profileCalls = 0;
static bool auditDelivered = true;
static NSDictionary* WorkerFixture(NSDictionary* q) {
    if ([q[@"op"] isEqual:@"read-legacy"]) return @{@"ok":@YES, @"properties":@{@"account.fixture@example.invalid.masterToken":@"synthetic-master"}};
    if ([q[@"op"] isEqual:@"clean-legacy"]) { cleanups++; return @{@"ok":@YES}; }
    if ([q[@"op"] isEqual:@"describe-apk"]) return @{@"ok":@YES, @"package":@"org.fixture.app", @"signer":@"fixture-signer", @"signature":@"fixture-sha1", @"apkDigest":changedAPK ? @"changed" : @"original"};
    if ([q[@"op"] isEqual:@"token"]) {
        if (![q[@"package"] isEqual:@"org.fixture.app"] || ![q[@"signature"] isEqual:@"fixture-sha1"]) abort();
        return @{@"ok":@YES, @"properties":q[@"properties"], @"response":@{@"Auth":@"synthetic-scoped", @"Expiry":@"9999999999"}};
    }
    if ([q[@"op"] isEqual:@"profile-photo"]) {
        profileCalls++;
        if (![q[@"package"] isEqual:@"com.google.android.apps.authenticator2"] || ![q[@"signature"] isEqual:@"fixture-sha1"] || q[@"url"] || q[@"scope"] || q[@"Auth"]) abort();
        return @{@"ok":@YES, @"properties":q[@"properties"], @"profile":@{@"name":@"Synthetic Name"}};
    }
    if ([q[@"op"] isEqual:@"audit-record"]) {
        auditCalls++;
        if (![q[@"package"] isEqual:@"com.google.android.apps.authenticator2"]
                || ![q[@"signature"] isEqual:@"fixture-sha1"] || q[@"url"] || q[@"scope"] || q[@"Auth"]) abort();
        return @{@"ok":@YES, @"delivered":@(auditDelivered), @"properties":q[@"properties"]};
    }
    if ([q[@"op"] isEqual:@"audit-validate"]) return @{@"ok":@YES, @"validated":@YES};
    return Failure(@"Unsupported fixture");
}
static void Check(bool value, const char* message) { if (!value) { std::cerr << "FAIL: " << message << "\n"; exit(1); } }
int main(int argc, char** argv) {
    @autoreleasepool {
        if (argc == 2) {
            NSString* error = nil;
            ProtectedVault* real = [ProtectedVault new];
            if (!strcmp(argv[1], "--keychain-write")) {
                NSDictionary* fixture = @{@"properties":@{@"regression.fixture":@"synthetic-not-a-google-token"}, @"grants":@[]};
                Check([real save:fixture error:&error], "native Keychain save and readback");
            } else if (!strcmp(argv[1], "--keychain-read-delete")) {
                NSDictionary* read = [real load:&error interactive:NO];
                Check([read[@"properties"][@"regression.fixture"] isEqual:@"synthetic-not-a-google-token"], "Keychain persists across process restart");
                NSDictionary* query = @{(__bridge NSString*)kSecClass:(__bridge NSString*)kSecClassGenericPassword,
                    (__bridge NSString*)kSecAttrService:kVault, (__bridge NSString*)kSecAttrAccount:kVaultItem};
                Check(SecItemDelete((__bridge CFDictionaryRef)query) == errSecSuccess, "synthetic Keychain cleanup");
            } else return 2;
            std::cout << "PASS: isolated native Keychain fixture (no real accounts)\n";
            return 0;
        }
        managerPath = ExecutablePath(); runtimePath = [managerPath.stringByDeletingLastPathComponent stringByAppendingPathComponent:@"account-guest"];
        Check(IsInstalledProtectedProcess(@"/Applications/Mac.apk.app/Contents/MacOS/MacApk"), "update recognizes canonical launcher");
        Check(!IsInstalledProtectedProcess(@"/Applications/Authenticator.app/Contents/MacOS/Authenticator"), "update preserves original Authenticator");
        Check(IsInstalledProtectedProcess(@"/Library/Application Support/Mac.apk/ProtectedAccounts/Resources/macapk-accounts"), "update recognizes only protected service");
        Check(IsInstalledProtectedGuest(@"/Library/Application Support/Mac.apk/ProtectedAccounts/Guests/signer/version/Authenticator.app/Contents/MacOS/macapk-runtime"),
              "update can detect a running protected guest");
        Check(!IsInstalledProtectedGuest(@"/Applications/My-Tata-Power.app/Contents/MacOS/macapk-runtime"),
              "ordinary Android apps do not block a protected service update");
        Check(!ProtectedInstallation(managerPath.UTF8String), "relocated helper installation rejected");
        Check(!ProtectedNode(std::filesystem::path(managerPath.UTF8String)), "user-writable code rejected");
        Check(ProtectedNode("/usr/bin/true"), "system-owned file accepted");
        Check(ProcessMatches(getpid(), managerPath), "manager code identity");
        Check(!ProcessMatches(getpid(), runtimePath), "different executable rejected");
        pid_t app; char* args[] = {(char*)runtimePath.fileSystemRepresentation, nullptr}; char* env[] = {nullptr};
        Check(posix_spawn(&app, runtimePath.fileSystemRepresentation, nullptr, nullptr, args, env) == 0, "app fixture spawned");
        usleep(50000);
        Check(ProcessMatches(app, runtimePath), "live app code identity");
        auto memory = [MemoryAccountVault new];
        memory.state = [@{@"properties":[NSMutableDictionary new], @"grants":[NSMutableArray new]} mutableCopy];
        vault = memory; denied = [NSMutableSet new]; cachedTokens = [NSMutableDictionary new]; cachedProfiles = [NSMutableDictionary new]; testWorker = WorkerFixture;
        auto authLaunch = @{@"op":@"launch-authenticator", @"apk":@"fixture.apk"};
        Check(![HandleAccountRequest(app, authLaunch)[@"ok"] boolValue], "ordinary process cannot use Authenticator launch");
        Check(![HandleAccountRequest(getpid(), authLaunch)[@"ok"] boolValue], "Authenticator launch requires its fixed executable path");
        Check([LaunchIsolatedGuest(authLaunch, kAuthenticatorPackage)[@"error"] isEqual:@"The selected APK is not Google Authenticator"],
              "dedicated launcher cannot start another package");
        Check(![HandleAccountRequest(app, @{@"op":@"accounts"})[@"ok"] boolValue], "unregistered process denied");
        Check(![HandleAccountRequest(app, @{@"op":@"register", @"pid":@(app), @"apk":@"fixture.apk"})[@"ok"] boolValue], "guest cannot enroll");
        Check([HandleAccountRequest(getpid(), @{@"op":@"register", @"pid":@(app), @"apk":@"fixture.apk"})[@"ok"] boolValue], "launcher enrollment");
        Check([HandleAccountRequest(app, @{@"op":@"accounts"})[@"accounts"] count] == 0, "empty broker account list");
        memory.denyWrite = YES;
        Check(![HandleAccountRequest(getpid(), @{@"op":@"migrate"})[@"ok"] boolValue] && cleanups == 0, "failed Keychain migration keeps legacy source");
        memory.denyWrite = NO;
        Check([HandleAccountRequest(getpid(), @{@"op":@"migrate"})[@"ok"] boolValue] && cleanups == 1, "verified migration cleans legacy source");
        memory.denyRead = YES;
        Check(![HandleAccountRequest(app, @{@"op":@"accounts"})[@"ok"] boolValue], "locked Keychain fails closed"); memory.denyRead = NO;
        testApprove = NO;
        Check(![HandleAccountRequest(app, @{@"op":@"accounts"})[@"ok"] boolValue], "account consent denial");
        [denied removeAllObjects]; testApprove = YES;
        Check([HandleAccountRequest(app, @{@"op":@"accounts"})[@"accounts"] count] == 1, "approved account list");
        memory.state[@"properties"][@"account.second@example.invalid.masterToken"] = @"synthetic-second-master";
        Check([HandleAccountRequest(app, @{@"op":@"accounts"})[@"accounts"] count] == 2, "multiple broker accounts");
        [memory.state[@"properties"] removeObjectForKey:@"account.second@example.invalid.masterToken"];
        NSDictionary* token = @{@"op":@"token", @"account":@"fixture@example.invalid", @"scope":@"oauth2:fixture", @"package":@"forged", @"signature":@"forged"};
        Check([HandleAccountRequest(app, token)[@"response"][@"Auth"] isEqual:@"synthetic-scoped"], "session identity overrides caller identity");
        Check(![HandleAccountRequest(app, @{@"op":@"master-token", @"account":@"fixture@example.invalid"})[@"ok"] boolValue], "no master credential operation");
        Check(![HandleAccountRequest(app, @{@"op":@"account-data", @"account":@"fixture@example.invalid", @"key":@"masterToken"})[@"ok"] boolValue], "no credential attribute escape");
        Check([HandleAccountRequest(app, @{@"op":@"cached-token", @"account":@"fixture@example.invalid", @"scope":@"oauth2:fixture"})[@"token"] isEqual:@"synthetic-scoped"], "approved cached token");
        HandleAccountRequest(app, @{@"op":@"invalidate", @"account":@"fixture@example.invalid", @"scope":@"*"});
        Check(HandleAccountRequest(app, @{@"op":@"cached-token", @"account":@"fixture@example.invalid", @"scope":@"oauth2:fixture"})[@"token"] == NSNull.null, "wildcard invalidates app cache");
        changedAPK = true;
        Check(![HandleAccountRequest(app, token)[@"ok"] boolValue], "changed APK denied"); changedAPK = false;
        Check([HandleAccountRequest(app, @{@"op":@"set-account-data", @"account":@"fixture@example.invalid", @"key":@"signin.fixture", @"value":@"synthetic-state"})[@"ok"] boolValue], "app-specific state stored");
        Check(HandleAccountRequest(app, @{@"op":@"choose-account"})[@"email"] == NSNull.null, "shared chooser supports cancellation for other verified packages");
        NSDictionary* originalIdentity = sessions[app].identity;
        Check(ReusableGuest(originalIdentity,runtimePath)==app,"normal launch reuses the verified live guest");
        sessions[app].probe=true;
        Check(ReusableGuest(originalIdentity,runtimePath)==0,"normal launch does not reuse a diagnostic probe");sessions[app].probe=false;
        sessions[app].diagnostic=true;
        Check(ReusableGuest(originalIdentity,runtimePath)==0,"normal launch does not reuse a shadow/layout experiment");sessions[app].diagnostic=false;
        sessions[app].birth++;
        Check(ReusableGuest(originalIdentity,runtimePath)==0,"normal launch cannot reuse a recycled PID");sessions[app].birth=Birth(app);
        NSMutableDictionary* differentIdentity=[originalIdentity mutableCopy];differentIdentity[@"apkDigest"]=@"different";
        Check(ReusableGuest(differentIdentity,runtimePath)==0,"normal launch cannot reuse another APK version");
        Check(ReusableGuest(originalIdentity,managerPath)==0,"normal launch cannot reuse another executable");
        NSMutableDictionary* authenticatorIdentity = [originalIdentity mutableCopy];
        authenticatorIdentity[@"package"] = @"com.google.android.apps.authenticator2";
        sessions[app].identity = authenticatorIdentity;
        NSArray* grantsBeforeProfile=[memory.state[@"grants"] copy];
        testApprove=YES; HandleAccountRequest(app,@{@"op":@"accounts"});
        NSDictionary* profileRequest=@{@"op":@"profile-photo", @"account":@"fixture@example.invalid", @"url":@"https://invalid.example", @"scope":@"forged", @"package":@"forged", @"signature":@"forged"};
        testApprove=NO;
        Check(![HandleAccountRequest(app,profileRequest)[@"ok"] boolValue] && profileCalls==0,"profile requires separate permission");
        [denied removeAllObjects];testApprove=YES;
        Check([HandleAccountRequest(app,profileRequest)[@"profile"][@"name"] isEqual:@"Synthetic Name"] && profileCalls==1,"profile worker gets verified caller identity, no guest destinations/scopes");
        Check([HandleAccountRequest(app,profileRequest)[@"ok"] boolValue] && profileCalls==1,"profile memory cache prevents repeat network requests");
        changedAPK=YES;
        Check(![HandleAccountRequest(app,profileRequest)[@"ok"] boolValue] && profileCalls==1,"changed APK blocks profile request");changedAPK=NO;
        sessions[app].identity=originalIdentity;
        Check(![HandleAccountRequest(app,profileRequest)[@"ok"] boolValue],"other apps cannot use Authenticator photo bridge");
        sessions[app].identity=authenticatorIdentity;
        memory.state[@"grants"]=[grantsBeforeProfile mutableCopy];[denied removeAllObjects];
        NSArray* grantsBeforeConsent = [memory.state[@"grants"] copy];
        NSDictionary* consent = @{@"op":@"audit-record", @"account":@"fixture@example.invalid", @"mode":@1,
            @"component":@234, @"records":@[@"invented-record"], @"package":@"forged", @"signature":@"forged",
            @"url":@"https://example.invalid", @"scope":@"forged", @"Auth":@"forged"};
        testApprove = NO;
        Check(![HandleAccountRequest(app, consent)[@"ok"] boolValue] && auditCalls == 0, "consent delivery requires separate approval");
        [denied removeAllObjects]; testApprove = YES;
        Check([HandleAccountRequest(app, consent)[@"delivered"] boolValue] && auditCalls == 1, "consent worker gets only verified identity and fixed operation");
        auditDelivered = false;
        Check(![HandleAccountRequest(app, consent)[@"ok"] boolValue], "missing server acknowledgement fails closed");
        auditDelivered = true; changedAPK = true;
        int priorAuditCalls = auditCalls;
        Check(![HandleAccountRequest(app, consent)[@"ok"] boolValue] && auditCalls == priorAuditCalls, "package replacement blocks consent transport");
        changedAPK = false;
        Check(![HandleAccountRequest(getpid(), consent)[@"ok"] boolValue], "manager cannot submit app consent");
        sessions[app].identity = originalIdentity;
        Check(![HandleAccountRequest(app, consent)[@"ok"] boolValue], "other apps cannot use Authenticator consent adapter");
        sessions[app].identity = authenticatorIdentity;
        NSMutableDictionary* cachedConsent = [consent mutableCopy]; cachedConsent[@"mode"] = @2;
        int deliveriesBeforeCaching = auditCalls;
        NSDictionary* cachedReply = HandleAccountRequest(app, cachedConsent);
        Check([cachedReply[@"cached"] boolValue] && ![cachedReply[@"delivered"] boolValue]
                && auditCalls == deliveriesBeforeCaching, "mode 2 acknowledges protected cache, not Google acceptance");
        Check(ConsentQueue(memory.state).count == 1, "original consent persisted in vault");
        Check(ConsentQueue(Decode(Encode(memory.state))).count == 1, "queue survives service restart serialization");
        Check([HandleAccountRequest(app, cachedConsent)[@"cached"] boolValue] && ConsentQueue(memory.state).count == 1,
                "repeated identical consent does not fill queue");
        NSMutableDictionary* differentConsent = [cachedConsent mutableCopy]; differentConsent[@"records"] = @[@"different-record"];
        memory.denyWrite = YES;
        Check(![HandleAccountRequest(app, differentConsent)[@"ok"] boolValue] && ConsentQueue(memory.state).count == 1,
                "failed protected persistence cannot return cached success");
        memory.denyWrite = NO;
        NSDictionary* cachedJob = [ConsentQueue(memory.state)[0] copy];
        NSString* uploadError = nil;
        Check(FinishConsentUpload(memory.state, cachedJob, Failure(@"Google consent recording failed: HTTP_403"), &uploadError),
                "failed upload status saved");
        Check(ConsentQueue(memory.state).count == 1 && [ConsentQueue(memory.state)[0][@"failureCode"] isEqual:@"consent-http-403"],
                "server rejection keeps actual record and explicit failure");
        memory.state[@"properties"][@"newer.permission.state"] = @"preserve";
        Check(FinishConsentUpload(memory.state, cachedJob, @{@"ok":@YES, @"delivered":@YES, @"properties":@{}}, &uploadError)
                && ConsentQueue(memory.state).count == 0 && [memory.state[@"properties"][@"newer.permission.state"] isEqual:@"preserve"],
                "delivery removes only its queue item and preserves newer state");
        Check([HandleAccountRequest(app, cachedConsent)[@"cached"] boolValue], "queue another synthetic consent");
        RemoveAppData(memory.state, @{@"package":authenticatorIdentity[@"package"], @"signer":authenticatorIdentity[@"signer"], @"account":@"fixture@example.invalid"});
        Check(ConsentQueue(memory.state).count == 0, "revocation discards pending consent");
        Check(FinishConsentUpload(memory.state, cachedJob, @{@"ok":@YES, @"delivered":@YES}, &uploadError)
                && ConsentQueue(memory.state).count == 0, "late delivery cannot restore revoked work");
        memory.state[@"grants"] = [grantsBeforeConsent mutableCopy];
        memory.denyRead = YES;
        Check(![HandleAccountRequest(app, @{@"op":@"choose-account"})[@"ok"] boolValue], "locked Keychain cannot become an empty chooser");
        memory.denyRead = NO;
        testAccountChoice = -1;
        Check(HandleAccountRequest(app, @{@"op":@"choose-account"})[@"email"] == NSNull.null, "chooser cancellation preserves saved account");
        NSDictionary* beforeSharedChooser = sessions[app].identity;
        NSMutableDictionary* messagesIdentity = [beforeSharedChooser mutableCopy];
        messagesIdentity[@"package"] = @"com.google.android.apps.messaging";
        sessions[app].identity = messagesIdentity;
        testAccountChoice = 0; testApprove = NO;
        Check(![HandleAccountRequest(app, @{@"op":@"choose-account"})[@"ok"] boolValue], "Messages cannot inherit Authenticator permission");
        [denied removeAllObjects]; testApprove = YES;
        Check([HandleAccountRequest(app, @{@"op":@"choose-account"})[@"email"] isEqual:@"fixture@example.invalid"], "Messages can select a saved account after its own permission");
        sessions[app].identity = beforeSharedChooser;
        testAccountChoice = 0; testApprove = NO;
        Check(![HandleAccountRequest(app, @{@"op":@"choose-account"})[@"ok"] boolValue], "selecting saved account still requires permission");
        [denied removeAllObjects]; testApprove = YES;
        Check([HandleAccountRequest(app, @{@"op":@"choose-account"})[@"email"] isEqual:@"fixture@example.invalid"], "single saved account selected without Google exchange");
        memory.state[@"properties"][@"account.second@example.invalid.masterToken"] = @"synthetic-second-master";
        testAccountChoice = 1;
        Check([HandleAccountRequest(app, @{@"op":@"choose-account"})[@"email"] isEqual:@"second@example.invalid"], "multiple saved accounts remain selectable");
        testAccountChoice = 99;
        Check(![HandleAccountRequest(app, @{@"op":@"choose-account"})[@"ok"] boolValue], "invalid account selection rejected");
        testAccountChoice = -2; testApprove = NO;
        Check(![HandleAccountRequest(app, @{@"op":@"choose-account"})[@"ok"] boolValue], "adding another account requires explicit sign-in confirmation");
        [memory.state[@"properties"] removeObjectForKey:@"account.second@example.invalid.masterToken"];
        sessions[app].identity = originalIdentity;
        NSArray* grants = HandleAccountRequest(getpid(), @{@"op":@"grants"})[@"grants"];
        for (NSDictionary* grant in grants) HandleAccountRequest(getpid(), @{@"op":@"revoke", @"id":grant[@"id"]});
        for (NSString* key in memory.state[@"properties"]) Check(![key hasPrefix:@"app."], "revocation removes app account state");
        testApprove = NO;
        Check(![HandleAccountRequest(app, token)[@"ok"] boolValue], "revoked permission blocks cached access");
        sessions[app].birth++;
        Check(![HandleAccountRequest(app, @{@"op":@"accounts"})[@"ok"] boolValue], "PID reuse rejected");
        Check([HandleAccountRequest(getpid(), @{@"op":@"signout", @"account":@"fixture@example.invalid"})[@"ok"] boolValue], "manager signs out");
        Check([Accounts(memory.state) count] == 0, "sign-out removes master and account");
        sessions[app].identity = authenticatorIdentity; sessions[app].birth = Birth(app); testApprove = NO;
        Check(![HandleAccountRequest(app, @{@"op":@"choose-account"})[@"ok"] boolValue], "zero accounts requires explicit sign-in, never invents an account");
        sessions[app].identity = originalIdentity;

        accountEvents = [NSMutableArray new];
        NSDictionary* apiDiagnostic = @{@"op":@"compatibility-event", @"phase":@"authenticator-task-error",
            @"category":@"runtime", @"site":@"ox.o", @"statusCode":@17, @"api":@"Audit.API",
            @"sites":@[@"ox.o", @"SyntheticService.connect", @"bad / private path"]};
        for (int repeat = 0; repeat < 100; repeat++) HandleAccountRequest(app, apiDiagnostic);
        Check(accountEvents.count == 1, "repeated API failures cannot erase earlier events");
        Check([accountEvents[0][@"statusCode"] intValue] == 17 && [accountEvents[0][@"sites"] count] == 2,
            "diagnostics retain numeric status and code identifiers only");
        Check([accountEvents[0][@"api"] isEqual:@"Audit.API"], "required consent service is identified");
        NSMutableDictionary* unknownApi = [apiDiagnostic mutableCopy];
        unknownApi[@"api"] = @"PRIVATE synthetic account token";
        HandleAccountRequest(app, unknownApi);
        Check(accountEvents.lastObject[@"api"] == nil, "unknown API text cannot enter diagnostics");
        Check([HandleAccountRequest(app, @{@"op":@"compatibility-event", @"phase":@"authenticator-pointer",
            @"category":@"ok", @"count":@1, @"site":@"overlayReturn.handled",
            @"sites":@[@"android.widget.FrameLayout.enabled"],
            @"text":@"fixture@example.invalid", @"token":@"synthetic-secret-value", @"x":@123})[@"ok"] boolValue],
            "bounded pointer event accepted");
        NSDictionary* pointer = accountEvents.lastObject;
        Check(pointer[@"text"] == nil && pointer[@"token"] == nil && pointer[@"x"] == nil,
            "pointer events cannot copy view contents or pointer positions");
        Check([HandleAccountRequest(app, @{@"op":@"compatibility-event", @"phase":@"webview-progress",
            @"category":@"ok", @"site":@"port_received"})[@"ok"] boolValue], "fixed WebView stage accepted");
        Check([accountEvents.lastObject[@"site"] isEqual:@"port_received"], "WebView stage survives broker sanitization");
        for (NSString* stage in @[@"start", @"finish", @"handshake_resource", @"port_created", @"port_sent",
                @"port_received", @"port_reply", @"picker_ok", @"picker_cancel", @"picker_orphaned", @"activity_result", @"renderer_gone", @"load_error",
                @"switch_enter", @"switch_return", @"switch_wait", @"switch_done", @"switch_failed",
                @"host_restored", @"view_detached", @"view_unlaid", @"view_visible", @"view_hidden",
                @"selected_host_restored", @"selected_view_detached", @"selected_view_unlaid", @"selected_view_visible", @"selected_view_hidden",
                @"selected_switch_enter", @"selected_switch_return", @"selected_switch_wait", @"selected_switch_done", @"selected_switch_failed",
                @"selected_start", @"selected_finish", @"selected_handshake_resource", @"selected_port_created", @"selected_port_sent", @"selected_port_received", @"selected_port_reply", @"selected_renderer_gone", @"selected_load_error"]) {
            Check([HandleAccountRequest(app, @{@"op":@"compatibility-event", @"phase":@"webview-progress",
                @"category":@"ok", @"site":stage})[@"ok"] boolValue], "WebView stage accepted");
            Check([accountEvents.lastObject[@"site"] isEqual:stage], "WebView stage preserved exactly");
        }

        Check(![HandleAccountRequest(app, @{@"op":@"compatibility-event", @"phase":@"webview-progress",
            @"category":@"ok", @"site":@"private@example.invalid"})[@"ok"] boolValue], "private WebView labels rejected");
        RecordAccountReply(app, token, @{@"ok":@YES, @"response":@{@"Auth":@"synthetic-scoped"}});
        RecordAccountReply(app, @{@"op":@"accounts"}, @{@"ok":@YES, @"accounts":@[@"fixture@example.invalid"]});
        RecordAccountReply(app, token, Failure(@"Google request failed: synthetic-secret-value"));
        NSString* diagnosticText = [[NSString alloc] initWithData:Encode(HandleAccountRequest(getpid(), @{@"op":@"diagnostics"})) encoding:NSUTF8StringEncoding];
        Check(![diagnosticText containsString:@"fixture@example.invalid"] && ![diagnosticText containsString:@"synthetic-scoped"] && ![diagnosticText containsString:@"synthetic-secret-value"], "diagnostics redact accounts, tokens and raw errors");
        Check(![HandleAccountRequest(app, @{@"op":@"diagnostics"})[@"ok"] boolValue], "guest cannot read diagnostics");
        kill(app, SIGTERM); waitpid(app, nullptr, 0);
        std::cout << "PASS: process identity, session enrollment, consent, migration/readback denial, scoped tokens, saved-account chooser, package changes, revocation, PID reuse, sign-out, diagnostic redaction\n";
    }
}
