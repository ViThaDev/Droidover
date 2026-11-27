// Disposable synthetic item only. Never opens the account vault.
#import <Foundation/Foundation.h>
#import <Security/Security.h>
#import <LocalAuthentication/LocalAuthentication.h>
int main() { @autoreleasepool {
    LAContext* context = [LAContext new]; NSError* error = nil;
    BOOL supported = [context canEvaluatePolicy:LAPolicyDeviceOwnerAuthenticationWithBiometrics error:&error];
    CFErrorRef aclError = nullptr;
    SecAccessControlRef access = SecAccessControlCreateWithFlags(nullptr, kSecAttrAccessibleWhenUnlockedThisDeviceOnly, kSecAccessControlUserPresence, &aclError);
    if (!access) { puts("FAIL: cannot create user-presence policy"); if(aclError) CFRelease(aclError); return 1; }
    NSString* item = NSUUID.UUID.UUIDString;
    NSDictionary* query = @{(__bridge NSString*)kSecClass:(__bridge NSString*)kSecClassGenericPassword,
      (__bridge NSString*)kSecAttrService:@"org.macapk.accounts.touchid.synthetic-probe",
      (__bridge NSString*)kSecAttrAccount:item, (__bridge NSString*)kSecUseDataProtectionKeychain:@YES};
    NSMutableDictionary* add = [query mutableCopy];
    add[(__bridge NSString*)kSecAttrAccessControl] = (__bridge id)access;
    add[(__bridge NSString*)kSecValueData] = [@"synthetic-not-a-credential" dataUsingEncoding:NSUTF8StringEncoding];
    OSStatus status = SecItemAdd((__bridge CFDictionaryRef)add, nullptr); CFRelease(access);
    printf("biometricsAvailable=%s protectedItemCreateStatus=%d\n", supported ? "yes":"no", (int)status);
    if (!status) { OSStatus cleanup=SecItemDelete((__bridge CFDictionaryRef)query); printf("syntheticCleanupStatus=%d\n",(int)cleanup); return cleanup ? 1:0; }
    return 1;
} }
