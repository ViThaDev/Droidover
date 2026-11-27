package com.macapk.gms;

import android.accounts.Account;
import android.content.ContentProviderRegistry;
import android.content.ContextWrapper;
import android.os.Bundle;
import com.macapk.loader.ClassFileRewriter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.jar.JarFile;

/** Run with MACAPK_GMS_DIR pointing to an empty, disposable directory. */
public final class GoogleAccountsCompatibilityCheck {
    static void check(boolean value, String message) { if (!value) throw new AssertionError(message); }
    static Account[] accounts(GoogleAccountsProvider p, String type) {
        return (Account[]) p.call("get_accounts", type, null).getParcelableArray("accounts");
    }
    public static void main(String[] args) throws Throwable {
        Path dir = Path.of(System.getenv("MACAPK_GMS_DIR"));
        check(!Files.exists(dir.resolve("gms_state.properties")), "test store must be empty");
        GmsStore.beginProtectedWorker(new java.util.Properties());
        GoogleAccountsProvider provider = new GoogleAccountsProvider();
        check(accounts(provider, "com.google").length == 0, "empty account list");
        GmsStore.putAccount("one@example.invalid", "invented-token-1");
        check(accounts(provider, "com.google").length == 1, "one account");
        GmsStore.putAccount("two@example.invalid", "invented-token-2");
        check(accounts(provider, "com.google").length == 2, "two accounts");
        check(accounts(provider, "other").length == 0, "different account type");
        try { provider.call("unknown", "com.google", null); throw new AssertionError("unknown operation accepted"); }
        catch (IllegalArgumentException expected) { }
        byte[] raw;
        try (JarFile jar = new JarFile(args[0])) { raw = jar.getInputStream(jar.getJarEntry("cho.class")).readAllBytes(); }
        ClassFileRewriter.Result before = ClassFileRewriter.maybeRewrite(raw, "cho");
        check(!new String(before.bytes, java.nio.charset.StandardCharsets.ISO_8859_1).contains("GoogleAccountsCompatibility"), "other apps unchanged");
        check(!new String(before.bytes, java.nio.charset.StandardCharsets.ISO_8859_1).contains("getTokenData"),
                "other apps keep the original token request");
        try (JarFile jar = new JarFile(args[0])) {
            for (String callback : new String[]{"fzo", "fyw"}) {
                byte[] callbackRaw = jar.getInputStream(jar.getJarEntry(callback + ".class")).readAllBytes();
                check(!new String(ClassFileRewriter.maybeRewrite(callbackRaw, callback).bytes,
                        java.nio.charset.StandardCharsets.ISO_8859_1).contains("updateSelectableAccounts"),
                        "other apps keep original selectable-account callbacks");
            }
            byte[] menuRaw = jar.getInputStream(jar.getJarEntry("dti.class")).readAllBytes();
            check(!new String(ClassFileRewriter.maybeRewrite(menuRaw, "dti").bytes,
                    java.nio.charset.StandardCharsets.ISO_8859_1).contains("updateAccountMenu"),
                    "other apps keep original chooser behavior");
            byte[] idRaw = jar.getInputStream(jar.getJarEntry("ciw.class")).readAllBytes();
            check(!new String(ClassFileRewriter.maybeRewrite(idRaw, "ciw").bytes,
                    java.nio.charset.StandardCharsets.ISO_8859_1).contains("accountNameFromId"),
                    "account-ID adapter is not enabled for other apps");
            byte[] auditRaw = jar.getInputStream(jar.getJarEntry("chb.class")).readAllBytes();
            check(!new String(ClassFileRewriter.maybeRewrite(auditRaw, "chb").bytes,
                    java.nio.charset.StandardCharsets.ISO_8859_1).contains("recordConsent"),
                    "consent adapter is not enabled for other apps");
        }
        check(GoogleAccountsProvider.prepareForPackage("other.app") != null, "shared account provider is available to other apps");
        GoogleAccountsProvider early = GoogleAccountsProvider.prepareForPackage(GoogleAccountsProvider.AUTHENTICATOR_PACKAGE);
        check(early != null && ContentProviderRegistry.get(GoogleAccountsProvider.AUTHORITY) == early, "authority prepared before guest class definition");
        check(GoogleAccountsProvider.prepareForPackage(GoogleAccountsProvider.AUTHENTICATOR_PACKAGE) == early, "late attachment reuses the early provider");
        ClassFileRewriter.Result after = ClassFileRewriter.maybeRewrite(raw, "cho");
        check(after.rewritten && new String(after.bytes, java.nio.charset.StandardCharsets.ISO_8859_1).contains("GoogleAccountsCompatibility"), "actual Authenticator class routed");
        check(new String(after.bytes, java.nio.charset.StandardCharsets.ISO_8859_1).contains("getTokenData"),
                "actual Authenticator token request is routed to the protected broker");
        Files.write(Path.of(args[1]), after.bytes);
        try (JarFile jar = new JarFile(args[0])) {
            byte[] futureClass = jar.getInputStream(jar.getJarEntry("hvw.class")).readAllBytes();
            ClassFileRewriter.Result traced = ClassFileRewriter.maybeRewrite(futureClass, "hvw");
            check(traced.rewritten && new String(traced.bytes, java.nio.charset.StandardCharsets.ISO_8859_1)
                    .contains("completeFailure"), "actual failed-future bytecode is traced");
        }
        ContextWrapper context = new ContextWrapper(null) {
            @Override public String getPackageName() { return GoogleAccountsProvider.AUTHENTICATOR_PACKAGE; }
        };
        int[] changes = {0};
        ContextWrapper notifications = new ContextWrapper(null) {
            @Override public android.content.Context getApplicationContext() { return this; }
            @Override public String getPackageName() { return GoogleAccountsProvider.AUTHENTICATOR_PACKAGE; }
            @Override public void sendBroadcast(android.content.Intent intent) {
                check(android.accounts.AccountManager.LOGIN_ACCOUNTS_CHANGED_ACTION.equals(intent.getAction()), "account change action"); changes[0]++;
            }
        };
        android.accounts.AccountManager.get(notifications);
        android.accounts.AccountManager.notifyGoogleAccountsChanged();
        check(changes[0] == 1, "shared sign-in notifies the app");
        GoogleAccountsCompatibility.check(context, 8400000);
        check(GoogleAccountsCompatibility.getAccountsWithFeatures(context, new String[0]).length == 2, "empty feature filter");
        GmsStore.putAccountData("one@example.invalid", "services", "fixture,googleone,mail");
        check(GoogleAccountsCompatibility.getAccountsWithFeatures(context, new String[]{"service_fixture"}).length == 1, "feature filter");
        check(GoogleAccountsCompatibility.getAccountsWithFeatures(context, new String[]{"service_missing"}).length == 0, "unknown feature rejected");
        check(GoogleAccountsCompatibility.getAccountsWithFeatures(context, new String[]{"service_googleone"}).length == 1, "Google One code matches Android feature prefix");
        check(GoogleAccountsCompatibility.getAccountsWithFeatures(context, new String[]{"service_googleone", "service_mail"}).length == 1, "all requested services match");
        check(GoogleAccountsCompatibility.getAccountsWithFeatures(context, new String[]{"service_googleone", "service_missing"}).length == 0, "all requested services required");
        check(GoogleAccountsCompatibility.getAccountsWithFeatures(context, new String[]{"fixture"}).length == 1, "non-service features match exactly");
        check(!GoogleAuthenticator.hasFeatures(new Account("two@example.invalid", "com.google"), new String[]{"service_googleone"}), "missing metadata never invents Google One");
        GmsStore.putAccountData("two@example.invalid", "services", "service_googleone");
        check(!GoogleAuthenticator.hasFeatures(new Account("two@example.invalid", "com.google"), new String[]{"service_googleone"}), "stored service codes are not feature names");
        GmsStore.putAccountData("one@example.invalid", "accountId", "synthetic-google-id-1");

        try (JarFile jar = new JarFile(args[0])) {
            for (String name : new String[]{"fvt", "avc"}) {
                byte[] client = jar.getInputStream(jar.getJarEntry(name + ".class")).readAllBytes();
                ClassFileRewriter.Result rewritten = ClassFileRewriter.maybeRewrite(client, name);
                check(rewritten.rewritten && new String(rewritten.bytes, java.nio.charset.StandardCharsets.ISO_8859_1)
                        .contains("getAccountsWithFeatures"), name + " feature lookup routed");
            }
        }
        try (com.macapk.loader.AppClassLoader loader = new com.macapk.loader.AppClassLoader(
                new java.net.URL[]{Path.of(args[0]).toUri().toURL()},
                GoogleAccountsCompatibilityCheck.class.getClassLoader(), "",
                new java.io.File("test-runs/protected-accounts/guest-checks"),
                new java.io.File("runtime/build/bin"), args[0])) {
            ContextWrapper guest = new ContextWrapper(null) {
                @Override public String getPackageName() { return GoogleAccountsProvider.AUTHENTICATOR_PACKAGE; }
                @Override public ClassLoader getClassLoader() { return loader; }
                @Override public android.content.Context getApplicationContext() { return this; }
                @Override public android.content.pm.PackageManager getPackageManager() {
                    return new com.macapk.loader.MacApkPackageManager(getPackageName(), null, null, null,
                            java.util.Map.of("com.google.android.gms.version", "263005000"));
                }
            };
            Account[] actual = (Account[]) loader.loadClass("cho").getMethod("h", android.content.Context.class)
                    .invoke(null, guest);
            check(actual.length == 2, "actual Authenticator account lookup");
            Class<?> tasks = loader.loadClass("dih");
            Class<?> auditRequestType = loader.loadClass("chd");
            Object auditClient = loader.loadClass("chb").getConstructor(android.content.Context.class).newInstance(guest);
            if (args.length > 2) {
                System.load(Path.of(args[2]).toAbsolutePath().toString());
                Object request = auditRequestType.getConstructor(int.class, int.class, String.class,
                        byte[][].class, byte[].class, byte[].class).newInstance(2, 234, "",
                                new byte[][]{AuditRecordClientCheck.record("synthetic-google-id-1")}, null, null);
                Object task = auditClient.getClass().getMethod("a", auditRequestType).invoke(auditClient, request);
                Object future = tasks.getMethod("d", loader.loadClass("ddi")).invoke(null, task);
                Object status = ((java.util.concurrent.Future<?>)future).get(5, java.util.concurrent.TimeUnit.SECONDS);
                check(status.getClass().getField("f").getInt(status) == -1 && AuditNativeFixture.calls == 1,
                        "original Audit Task returns SUCCESS_CACHE only after the broker's cache acknowledgement");
            }
            for (Object[] values : new Object[][]{
                    {2, 999, "", new byte[][]{AuditRecordClientCheck.record("synthetic-google-id-1")}},
                    {2, 234, "", new byte[][]{AuditRecordClientCheck.record("unknown-id")}},
                    {2, 234, "", new byte[][]{new byte[]{0}}}}) {
                Object auditRequest = auditRequestType.getConstructor(int.class, int.class, String.class,
                        byte[][].class, byte[].class, byte[].class).newInstance(values[0], values[1], values[2], values[3], null, null);
                Object task = auditClient.getClass().getMethod("a", auditRequestType).invoke(auditClient, auditRequest);
                Object future = tasks.getMethod("d", loader.loadClass("ddi")).invoke(null, task);
                try {
                    ((java.util.concurrent.Future<?>)future).get(5, java.util.concurrent.TimeUnit.SECONDS);
                    throw new AssertionError("invalid consent request succeeded");
                } catch (java.util.concurrent.ExecutionException expected) {
                    check(expected.getCause() instanceof Exception, "original Audit Task carries actual failure");
                }
            }
            android.content.Intent originalSignIn = GoogleAccountsCompatibility.signInIntent(guest);
            check(GoogleAccountsProvider.AUTHENTICATOR_PACKAGE.equals(originalSignIn.getComponent().getPackageName())
                    && originalSignIn.getComponent().getClassName().endsWith(".ExpressSignInActivity"),
                    "actual app Intent factory opens its own account activation selector");
            Object apiStatus = loader.loadClass("com.google.android.gms.common.api.Status")
                    .getConstructor(int.class, String.class, android.app.PendingIntent.class, loader.loadClass("clg"))
                    .newInstance(17, "API: AccountDataService.API is not available. PRIVATE synthetic token", null, null);
            Throwable apiFailure = (Throwable) loader.loadClass("cmm")
                    .getConstructor(loader.loadClass("com.google.android.gms.common.api.Status")).newInstance(apiStatus);
            apiFailure.setStackTrace(new StackTraceElement[]{
                    new StackTraceElement("ox", "o", "PRIVATE-file-path", 1),
                    new StackTraceElement("SyntheticService", "connect", "PRIVATE-file-path", 2)});
            org.json.JSONObject diagnostic = ProtectedAccounts.compatibilityEvent("authenticator-task-error", apiFailure, 0);
            check(diagnostic.getInt("statusCode") == 17, "actual bundled API failure retains numeric status");
            check("AccountDataService.API".equals(diagnostic.getString("api")), "only fixed API name extracted from private message");
            check(diagnostic.getJSONArray("sites").length() == 2, "diagnostic identifies caller beyond common exception factory");
            check(!diagnostic.toString().contains("PRIVATE"), "diagnostic excludes messages and file paths");
            Object auditStatus = loader.loadClass("com.google.android.gms.common.api.Status")
                    .getConstructor(int.class, String.class, android.app.PendingIntent.class, loader.loadClass("clg"))
                    .newInstance(17, "API: Audit.API is not available. PRIVATE account token", null, null);
            Throwable auditFailure = (Throwable) loader.loadClass("cmm")
                    .getConstructor(loader.loadClass("com.google.android.gms.common.api.Status")).newInstance(auditStatus);
            org.json.JSONObject auditDiagnostic = ProtectedAccounts.compatibilityEvent("authenticator-task-error", auditFailure, 0);
            check("Audit.API".equals(auditDiagnostic.getString("api")), "consent failure identifies required Audit API");
            check(!auditDiagnostic.toString().contains("PRIVATE"), "consent failure never retains raw account/status text");
            Object failedConsent = loader.loadClass("hvw").getConstructor(Throwable.class).newInstance(auditFailure);
            try {
                ((java.util.concurrent.Future<?>)failedConsent).get();
                throw new AssertionError("unsupported consent was treated as success");
            } catch (java.util.concurrent.ExecutionException expected) {
                check(expected.getCause() == auditFailure, "consent failure remains the exact original error");
            }
            RuntimeException originalFailure = new IllegalStateException("synthetic-future-failure");
            Object failed = loader.loadClass("hvw").getConstructor(Throwable.class).newInstance(originalFailure);
            try {
                ((java.util.concurrent.Future<?>)failed).get();
                throw new AssertionError("failure instrumentation lost failed result");
            } catch (java.util.concurrent.ExecutionException expected) {
                check(expected.getCause() == originalFailure, "failure instrumentation preserves exact cause");
            }
            long tokenExpiry = System.currentTimeMillis() / 1000 + 3600;
            Object tokenData = GoogleAccountsCompatibility.tokenData(loader, java.util.Map.of(
                    "Auth", "synthetic-access-token", "Expiry", Long.toString(tokenExpiry),
                    "grantedScopes", "scope-one scope-two"));
            check(tokenData.getClass() == loader.loadClass("com.google.android.gms.auth.TokenData"),
                    "token response uses the actual guest TokenData type");
            check("synthetic-access-token".equals(tokenData.getClass().getField("b").get(tokenData))
                    && Long.valueOf(tokenExpiry).equals(tokenData.getClass().getField("c").get(tokenData)),
                    "token and absolute expiry are preserved");
            check(java.util.List.of("scope-one", "scope-two").equals(tokenData.getClass().getField("f").get(tokenData)),
                    "only Google-returned granted scopes are reported");
            Object noExpiry = GoogleAccountsCompatibility.tokenData(loader,
                    java.util.Map.of("Auth", "synthetic-access-token"));
            check(noExpiry.getClass().getField("c").get(noExpiry) == null
                    && noExpiry.getClass().getField("f").get(noExpiry) == null,
                    "missing expiry and granted scopes are not invented");
            for (java.util.Map<String, String> bad : java.util.List.of(
                    java.util.Map.<String, String>of(), java.util.Map.of("Auth", ""),
                    java.util.Map.of("Auth", "synthetic", "Expiry", "not-an-expiry"),
                    java.util.Map.of("Auth", "synthetic", "Expiry", "1"))) {
                try { GoogleAccountsCompatibility.tokenData(loader, bad);
                    throw new AssertionError("invalid token response accepted"); }
                catch (android.accounts.AuthenticatorException expected) { }
            }
            java.lang.reflect.Method tokenRequest = loader.loadClass("cho").getMethod("a",
                    android.content.Context.class, Account.class, String.class, Bundle.class,
                    long.class, java.util.concurrent.Executor.class);
            Bundle unsupported = new Bundle(); unsupported.putString("unimplemented", "value");
            try { tokenRequest.invoke(null, guest, new Account("one@example.invalid", "com.google"),
                    "oauth2:scope-one", unsupported, 1000L, null);
                throw new AssertionError("unsupported token options accepted"); }
            catch (java.lang.reflect.InvocationTargetException expected) {
                check(expected.getCause() instanceof IllegalArgumentException,
                        "actual token entry point reaches adapter and rejects unsupported options");
            }
            try { GoogleAccountsCompatibility.getTokenData(guest,
                    new Account("absent@example.invalid", "com.google"), "oauth2:scope-one", null, 1000L, null);
                throw new AssertionError("unknown account accepted by token adapter"); }
            catch (SecurityException expected) { }
            try { GoogleAccountsCompatibility.getTokenData(new ContextWrapper(null) {
                    @Override public String getPackageName() { return "other.app"; }
                }, new Account("one@example.invalid", "com.google"), "oauth2:scope-one", null, 1000L, null);
                throw new AssertionError("other app accepted by Authenticator token adapter"); }
            catch (SecurityException expected) { }
            try { GoogleAccountsCompatibility.getTokenData(context,
                    new Account("one@example.invalid", "com.google"), "googleplay", null, 1000L, null);
                throw new AssertionError("unsupported token scope accepted"); }
            catch (IllegalArgumentException expected) { }
            Object accountTask = tasks.getMethod("w", Object.class).invoke(null, (Object)actual);
            Object accountFuture = tasks.getMethod("d", loader.loadClass("ddi")).invoke(null, accountTask);
            check(((java.util.concurrent.Future<?>)accountFuture).get(3, java.util.concurrent.TimeUnit.SECONDS) == actual,
                    "actual account Task-to-future bridge completes");
            Class<?> repositoryType = loader.loadClass("egy");
            java.lang.reflect.Field unsafeField = sun.misc.Unsafe.class.getDeclaredField("theUnsafe");
            unsafeField.setAccessible(true);
            Class<?> gmsAccountsType = loader.loadClass("fvw");
            Object gmsAccounts = ((sun.misc.Unsafe) unsafeField.get(null)).allocateInstance(gmsAccountsType);
            Object idClient = loader.loadClass("ciw").getConstructor(android.content.Context.class).newInstance(guest);
            java.lang.reflect.Field idClientField = gmsAccountsType.getField("g");
            idClientField.setAccessible(true); idClientField.set(gmsAccounts, idClient);
            Object reverseLookup = loader.loadClass("bwr").getConstructor(Object.class, Object.class, int.class)
                    .newInstance(gmsAccounts, "synthetic-google-id-1", 12);
            Object reverseFuture = reverseLookup.getClass().getMethod("a").invoke(reverseLookup);
            check("one@example.invalid".equals(((java.util.concurrent.Future<?>)reverseFuture).get(3, java.util.concurrent.TimeUnit.SECONDS)),
                    "actual account activation callback resolves saved ID to its visible account");
            for (String missingId : new String[]{"unknown-id", "", "two@example.invalid"}) {
                Object missingTask = idClient.getClass().getMethod("a", String.class).invoke(idClient, missingId);
                Object missingFuture = tasks.getMethod("d", loader.loadClass("ddi")).invoke(null, missingTask);
                try {
                    ((java.util.concurrent.Future<?>)missingFuture).get(3, java.util.concurrent.TimeUnit.SECONDS);
                    throw new AssertionError("unknown ID must not select an account");
                } catch (java.util.concurrent.ExecutionException expected) {
                    Object status = expected.getCause().getClass().getField("a").get(expected.getCause());
                    check(status.getClass().getField("f").getInt(status) == 5, "unknown ID returns INVALID_ACCOUNT");
                }
            }
            GmsStore.putAccountData("two@example.invalid", "accountId", "synthetic-google-id-1");
            Object duplicateTask = idClient.getClass().getMethod("a", String.class).invoke(idClient, "synthetic-google-id-1");
            Object duplicateFuture = tasks.getMethod("d", loader.loadClass("ddi")).invoke(null, duplicateTask);
            try {
                ((java.util.concurrent.Future<?>)duplicateFuture).get(3, java.util.concurrent.TimeUnit.SECONDS);
                throw new AssertionError("ambiguous ID selected an account");
            } catch (java.util.concurrent.ExecutionException expected) {
                check(expected.getCause() instanceof IllegalStateException, "ambiguous account IDs fail explicitly");
            }
            GmsStore.putAccountData("two@example.invalid", "accountId", null);
            Class<?> clientType = loader.loadClass("chp");
            Object client = clientType.getConstructor(android.content.Context.class).newInstance(guest);
            java.lang.reflect.Field clientField = gmsAccountsType.getField("f");
            clientField.setAccessible(true); clientField.set(gmsAccounts, client);
            Object executor = java.lang.reflect.Proxy.newProxyInstance(loader, new Class[]{loader.loadClass("hvl")},
                    (proxy, method, values) -> {
                        if ("execute".equals(method.getName())) { ((Runnable)values[0]).run(); return null; }
                        throw new UnsupportedOperationException(method.getName());
                    });
            java.lang.reflect.Field executorField = gmsAccountsType.getField("b");
            executorField.setAccessible(true); executorField.set(gmsAccounts, executor);
            Object forwardTask = java.util.concurrent.CompletableFuture.supplyAsync(() -> {
                try { return clientType.getMethod("a", String.class).invoke(client, "one@example.invalid"); }
                catch (ReflectiveOperationException e) { throw new java.util.concurrent.CompletionException(e); }
            }).get(5, java.util.concurrent.TimeUnit.SECONDS);
            Object forwardFuture = tasks.getMethod("d", loader.loadClass("ddi")).invoke(null, forwardTask);
            check("synthetic-google-id-1".equals(((java.util.concurrent.Future<?>)forwardFuture)
                    .get(3, java.util.concurrent.TimeUnit.SECONDS)), "actual Play services forward account-ID lookup uses saved ID");
            Object originalForward = gmsAccountsType.getMethod("a", String.class)
                    .invoke(gmsAccounts, "one@example.invalid");
            check("synthetic-google-id-1".equals(((java.util.concurrent.Future<?>)originalForward)
                    .get(3, java.util.concurrent.TimeUnit.SECONDS)), "actual GmsAccounts forward pipeline completes");
            for (String unavailableName : new String[]{"unknown@example.invalid", "two@example.invalid", ""}) {
                try { GoogleAccountsCompatibility.accountIdFromName(guest, unavailableName);
                    throw new AssertionError("missing account or ID accepted");
                } catch (IllegalArgumentException | IllegalStateException expected) { }
            }
            try { GoogleAccountsCompatibility.accountIdFromName(context, null);
                throw new AssertionError("null account accepted");
            } catch (IllegalArgumentException expected) { }
            try { GoogleAccountsCompatibility.accountIdFromName(new ContextWrapper(null) {
                @Override public String getPackageName() { return "other.app"; }
            }, "one@example.invalid"); throw new AssertionError("other caller accepted");
            } catch (SecurityException expected) { }
            Object enumeration = loader.loadClass("fvt").getConstructor(gmsAccountsType).newInstance(gmsAccounts);
            Object enumerationFuture = enumeration.getClass().getMethod("a").invoke(enumeration);
            Object enumerationResult = ((java.util.concurrent.Future<?>)enumerationFuture).get(3, java.util.concurrent.TimeUnit.SECONDS);
            check(enumerationResult != null, "actual account and eligibility enumeration completes");
            Object repository = ((sun.misc.Unsafe) unsafeField.get(null)).allocateInstance(repositoryType);
            java.lang.reflect.Field contextField = repositoryType.getDeclaredField("c");
            contextField.setAccessible(true); contextField.set(repository, guest);
            Object future = repositoryType.getMethod("b").invoke(repository);
            Object profiles = ((java.util.concurrent.Future<?>)future).get();
            check(((java.util.List<?>)profiles).size() == 2, "actual repository returns local profiles");
            for (Object profile : (java.util.List<?>) profiles) {
                check(profile.getClass().getField("b").get(profile) == null, "remote profile details remain absent");
                check(!profile.getClass().getField("f").getBoolean(profile),
                        "Google One service capability must not invent paid membership");
                String name = (String) profile.getClass().getField("a").get(profile);
                Object id = profile.getClass().getField("e").get(profile);
                check("one@example.invalid".equals(name) ? "synthetic-google-id-1".equals(id) : id == null,
                        "real account ID retained; absent ID never invented");
                java.lang.reflect.Field metadata = profile.getClass().getDeclaredField("j");
                metadata.setAccessible(true);
                check(metadata.getBoolean(profile) == (id != null), "metadata availability reflects actual saved ID");
            }
            java.lang.reflect.Field secondExecutor = gmsAccountsType.getField("c");
            secondExecutor.setAccessible(true); secondExecutor.set(gmsAccounts, executor);
            Object combined = loader.loadClass("cap").getConstructor(Object.class, Object.class, Object.class, int.class)
                    .newInstance(gmsAccounts, future, enumerationFuture, 8);
            Object combinedFuture = combined.getClass().getMethod("a").invoke(combined);
            Object activeRecords = ((java.util.concurrent.Future<?>)combinedFuture).get(5, java.util.concurrent.TimeUnit.SECONDS);
            check(activeRecords instanceof java.util.List && ((java.util.List<?>)activeRecords).size() == 1,
                    "full original account creation pipeline retains the account with a Google ID");
            Object converterProxy = java.lang.reflect.Proxy.newProxyInstance(loader,
                    new Class[]{loader.loadClass("dov")}, (proxy, method, values) -> {
                        if (method.getReturnType() == String.class) return "synthetic-google-id-1";
                        return null;
                    });
            Object selectableModel = loader.loadClass("drb").getConstructor(loader.loadClass("dov"))
                    .newInstance(converterProxy);
            GoogleAccountsCompatibility.updateSelectableAccounts(selectableModel, activeRecords);
            check(((java.util.Collection<?>)selectableModel.getClass().getMethod("g").invoke(selectableModel)).size() == 1,
                    "selectable observer preserves original model update");
            Object emptyRecords = loader.loadClass("hnu").getMethod("ac", java.util.Collection.class)
                    .invoke(null, java.util.List.of());
            GoogleAccountsCompatibility.updateSelectableAccounts(selectableModel, emptyRecords);
            check(((java.util.Collection<?>)selectableModel.getClass().getMethod("g").invoke(selectableModel)).isEmpty(),
                    "selectable observer preserves account removal");
            try { GoogleAccountsCompatibility.updateSelectableAccounts(selectableModel, null);
                throw new AssertionError("invalid model update accepted");
            } catch (NullPointerException expected) { }
            for (String callback : new String[]{"fzo", "fyw"}) {
                try (JarFile callbackJar = new JarFile(args[0])) {
                    byte[] callbackRaw = callbackJar.getInputStream(callbackJar.getJarEntry(callback + ".class")).readAllBytes();
                    check(new String(ClassFileRewriter.maybeRewrite(callbackRaw, callback).bytes,
                            java.nio.charset.StandardCharsets.ISO_8859_1).contains("updateSelectableAccounts"),
                            "actual selectable-account callback is observed");
                }
                Class<?> callbackType = loader.loadClass(callback);
                check(callbackType != null, "original selectable callback passes bytecode verification");
            }
            // Exercise the chooser's actual model classes: fallback profiles must
            // not shadow the same account supplied by its selectable state.
            Class<?> ownerType = loader.loadClass("ehr");
            var ownerCtor = ownerType.getConstructor(loader.loadClass("jit"), boolean.class,
                    String.class, String.class, String.class, String.class, boolean.class);
            Object ownerOne = ownerCtor.newInstance(null, true, null, "one@example.invalid", null, null, false);
            Object ownerTwo = ownerCtor.newInstance(null, true, null, "two@example.invalid", null, null, false);
            Object activeEntry = loader.loadClass("ehs").getConstructor(ownerType, String.class,
                    loader.loadClass("dke"), int.class).newInstance(ownerOne, null, null, 1);
            java.util.List<Object> menuEntries = new java.util.ArrayList<>();
            Object menuState = java.lang.reflect.Proxy.newProxyInstance(loader,
                    new Class[]{loader.loadClass("ehv")}, (proxy, method, values) -> {
                        if (method.getName().equals("d")) return menuEntries;
                        return null;
                    });
            java.util.List<?> fallback = java.util.List.of(ownerOne, ownerTwo);
            check(GoogleAccountsCompatibility.unavailableProfiles(fallback, menuState).equals(fallback),
                    "no selectable records: unavailable profiles stay unavailable");
            menuEntries.add(activeEntry);
            check(GoogleAccountsCompatibility.unavailableProfiles(fallback, menuState).equals(java.util.List.of(ownerTwo)),
                    "selectable record takes priority over the duplicate fallback profile");
            check(fallback.size() == 2, "source profiles are not mutated");
            check(GoogleAccountsCompatibility.unavailableProfiles(java.util.List.of(), menuState).isEmpty(),
                    "no fallback profiles are invented");
            Object secondEntry = loader.loadClass("ehs").getConstructor(ownerType, String.class,
                    loader.loadClass("dke"), int.class).newInstance(ownerTwo, null, null, 1);
            menuEntries.add(secondEntry);
            check(GoogleAccountsCompatibility.unavailableProfiles(fallback, menuState).isEmpty(),
                    "multiple selectable records are not rendered as deactivated");
            // Invoke the original renderer's real early-return path through
            // the bridge, including Kotlin's default state/profile arguments.
            Object menu = ((sun.misc.Unsafe)unsafeField.get(null)).allocateInstance(loader.loadClass("dtj"));
            Object differentStateId = ((sun.misc.Unsafe)unsafeField.get(null)).allocateInstance(loader.loadClass("dkr"));
            Object stateSource = java.lang.reflect.Proxy.newProxyInstance(loader,
                    new Class[]{loader.loadClass("eia")}, (proxy, method, values) -> differentStateId);
            var sourceField = menu.getClass().getDeclaredField("i");
            sourceField.setAccessible(true); sourceField.set(menu, stateSource);
            menu.getClass().getField("b").set(menu, menuState);
            menu.getClass().getField("g").set(menu, fallback);
            GoogleAccountsCompatibility.updateAccountMenu(menu, menuState, null, null, null, null, fallback, 0);
            GoogleAccountsCompatibility.updateAccountMenu(menu, null, null, null, null, null, null, 33);
            check(menu.getClass().getField("g").get(menu) == fallback,
                    "original renderer invocation and default arguments preserve stored profiles");
            Object failedState = java.lang.reflect.Proxy.newProxyInstance(loader,
                    new Class[]{loader.loadClass("ehv")}, (proxy, method, values) -> {
                        throw new IllegalStateException("synthetic model failure");
                    });
            try { GoogleAccountsCompatibility.unavailableProfiles(fallback, failedState);
                throw new AssertionError("model failure swallowed");
            } catch (IllegalStateException expected) { }
            for (String callback : new String[]{"dti", "dth"}) {
                try (JarFile callbackJar = new JarFile(args[0])) {
                    byte[] original = callbackJar.getInputStream(callbackJar.getJarEntry(callback + ".class")).readAllBytes();
                    check(new String(ClassFileRewriter.maybeRewrite(original, callback).bytes,
                            java.nio.charset.StandardCharsets.ISO_8859_1).contains("updateAccountMenu"),
                            "original chooser callback is routed: " + callback);
                }
                check(loader.loadClass(callback) != null, "chooser callback verifies");
            }
            Object identified = ((java.util.List<?>)profiles).stream()
                    .filter(p -> { try { return "synthetic-google-id-1".equals(p.getClass().getField("e").get(p)); }
                        catch (ReflectiveOperationException e) { throw new AssertionError(e); } }).findFirst().orElseThrow();
            Object identifiedList = loader.loadClass("hnu").getMethod("ac", java.util.Collection.class)
                    .invoke(null, java.util.List.of(identified));
            Object converter = loader.loadClass("fvq").getConstructor(loader.loadClass("hel"), java.util.Map.class,
                    java.util.Map.class, loader.loadClass("qi")).newInstance(identifiedList, enumerationResult,
                            java.util.Map.of(), loader.loadClass("qi").getConstructor().newInstance());
            Object converted = converter.getClass().getMethod("call").invoke(converter);
            check(converted instanceof java.util.Map && ((java.util.Map<?,?>)converted).containsKey("synthetic-google-id-1"),
                    "actual GoogleOwner-to-account record conversion retains the eligible saved account");
            Object originalInfo = ((java.util.Map<?,?>)((java.util.Map<?,?>)converted)
                    .get("synthetic-google-id-1")).get("one@example.invalid");
            Class<?> protoBase = loader.loadClass("jkp"), infoType = loader.loadClass("ful");
            byte[] encoded = (byte[])originalInfo.getClass().getMethod("f").invoke(originalInfo);
            Object restoredInfo = protoBase.getMethod("r", protoBase, byte[].class)
                    .invoke(null, infoType.getField("a").get(null), encoded);
            check("synthetic-google-id-1".equals(infoType.getField("c").get(restoredInfo))
                    && "one@example.invalid".equals(infoType.getField("g").get(restoredInfo))
                    && "google".equals(infoType.getField("k").get(restoredInfo)),
                    "original account serialization preserves Google ID, email and account type");
            check("".equals(infoType.getField("d").get(restoredInfo)),
                    "missing optional display name does not overwrite account email");
        }
        // Production broker transport is tested by protected_accounts_check.mm.
        // This harness verifies the actual guest bytecode using synthetic worker state only.
        check(!Files.exists(dir.resolve("gms_state.properties")), "worker never writes credentials to disk");
        System.out.println("PASS: account provider, store failure and actual Authenticator bytecode routing");
        System.exit(0); // Guest telemetry starts non-daemon workers in this standalone harness.
    }
}
