package com.macapk.gms;

import android.accounts.Account;
import android.content.Context;
import android.content.ContextWrapper;
import com.macapk.loader.AppClassLoader;
import com.macapk.loader.ClassFileRewriter;
import java.nio.file.Path;
import java.util.Properties;
import java.util.jar.JarFile;

/** Uses Messages' unchanged GoogleAuthUtil bytecode and invented accounts only. */
public final class SharedGoogleAccountsCheck {
    static void check(boolean result, String message) { if (!result) throw new AssertionError(message); }
    static Context context(String name, ClassLoader loader) {
        return new ContextWrapper(null) {
            public String getPackageName() { return name; }
            public ClassLoader getClassLoader() { return loader; }
        };
    }
    public static void main(String[] args) throws Throwable {
        String packageName = "com.google.android.apps.messaging";
        GoogleAccountsProvider provider = GoogleAccountsProvider.prepareForPackage(packageName);
        check(provider != null, "Messages must have the shared provider");
        if (args.length > 1 && args[1].equals("unavailable")) {
            try {
                GoogleAccountsCompatibility.getAccounts(context(packageName, SharedGoogleAccountsCheck.class.getClassLoader()));
                throw new AssertionError("Unavailable broker must not become a successful empty account list");
            } catch (SecurityException expected) { }
            try {
                GoogleAccountsCompatibility.requestGoogleAccountsAccess(context(packageName, SharedGoogleAccountsCheck.class.getClassLoader()));
                throw new AssertionError("Unavailable broker must not grant accounts access");
            } catch (SecurityException expected) { }
            System.out.println("PASS: missing account service still fails closed");
            return;
        }
        GmsStore.beginProtectedWorker(new Properties());
        GmsStore.putAccount("fixture@example.invalid", "invented-test-credential");
        GmsStore.putAccountData("fixture@example.invalid", "accountId", "fixture-google-id");
        GmsStore.putAccountData("fixture@example.invalid", "services", "fixture-service");
        byte[] raw;
        try (JarFile jar = new JarFile(args[0])) {
            raw = jar.getInputStream(jar.getJarEntry("eivi.class")).readAllBytes();
            byte[] availability = jar.getInputStream(jar.getJarEntry("ejqs.class")).readAllBytes();
            check(!new String(ClassFileRewriter.maybeRewrite(availability, "ejqs").bytes,
                    java.nio.charset.StandardCharsets.ISO_8859_1).contains("GoogleAccountsCompatibility"),
                    "Unrelated Google Play services availability checks must stay unchanged");
        }
        var changed = ClassFileRewriter.maybeRewrite(raw, "eivi");
        check(changed.rewritten && new String(changed.bytes,
                java.nio.charset.StandardCharsets.ISO_8859_1).contains("GoogleAccountsCompatibility"),
                "Actual Messages account lookup must use the shared provider");
        check(new String(changed.bytes, java.nio.charset.StandardCharsets.ISO_8859_1).contains("getTokenData"),
                "Standard token lookup must use the protected broker");
        Path work = Path.of(System.getenv("MACAPK_GMS_DIR")).resolve("guest");
        try (AppClassLoader loader = new AppClassLoader(new java.net.URL[]{Path.of(args[0]).toUri().toURL()},
                SharedGoogleAccountsCheck.class.getClassLoader(), "", work.toFile(),
                Path.of("runtime/build/bin").toFile(), args[0])) {
            // Exercise Messages' real inlined requestGoogleAccountsAccess Callable.
            Class<?> clientType = loader.loadClass("fjeh");
            java.lang.reflect.Field unsafeField = sun.misc.Unsafe.class.getDeclaredField("theUnsafe");
            unsafeField.setAccessible(true);
            sun.misc.Unsafe unsafe = (sun.misc.Unsafe) unsafeField.get(null);
            Object client = unsafe.allocateInstance(clientType);
            java.lang.reflect.Field contextField = clientType.getField("b");
            contextField.setAccessible(true);
            contextField.set(client, context(packageName, loader));
            Class<?> accessType = loader.loadClass("fjee");
            Object access = accessType.getConstructor(clientType).newInstance(client);
            check(Boolean.TRUE.equals(accessType.getMethod("call").invoke(access)),
                    "Actual Messages permission request must accept this broker-approved account");
            Class<?> ownerLoaderType = loader.loadClass("fjgx");
            Object ownerLoader = unsafe.allocateInstance(ownerLoaderType);
            java.lang.reflect.Field ownerContext = ownerLoaderType.getDeclaredField("d");
            ownerContext.setAccessible(true);
            ownerContext.set(ownerLoader, context(packageName, loader));
            Object avatarFuture = ownerLoaderType.getMethod("d", String.class, loader.loadClass("fjen"))
                    .invoke(ownerLoader, "fixture@example.invalid", null);
            check(((java.util.concurrent.Future<?>) avatarFuture).get() == null,
                    "Messages owner avatar lookup must return a completed nullable Bitmap future");
            Object missingAvatar = ownerLoaderType.getMethod("d", String.class, loader.loadClass("fjen"))
                    .invoke(ownerLoader, "missing@example.invalid", null);
            try {
                ((java.util.concurrent.Future<?>) missingAvatar).get();
                throw new AssertionError("Unknown account avatar lookup accepted");
            } catch (java.util.concurrent.ExecutionException expected) {
                check(expected.getCause() instanceof IllegalStateException,
                        "Unknown account avatar lookup must fail closed");
            }
            Account[] accounts = (Account[]) loader.loadClass("eivi").getMethod("i", Context.class)
                    .invoke(null, context(packageName, loader));
            check(accounts.length == 1 && "fixture@example.invalid".equals(accounts[0].name),
                    "Messages must receive the real provider result");
            Context guest = context(packageName, loader);
            check("fixture-google-id".equals(loader.loadClass("eivi").getMethod("c", Context.class, String.class)
                    .invoke(null, guest, "fixture@example.invalid")), "Messages must receive Google's stored account ID");
            check(((Account[]) loader.loadClass("eivi").getMethod("j", Context.class, String[].class)
                    .invoke(null, guest, new String[]{"fixture-service"})).length == 1,
                    "Messages must use the shared account-feature filter");
            try {
                loader.loadClass("eivi").getMethod("a", Context.class, Account.class, String.class,
                        android.os.Bundle.class, long.class, java.util.concurrent.Executor.class)
                        .invoke(null, guest, accounts[0], "", null, 0L, (java.util.concurrent.Executor) Runnable::run);
                throw new AssertionError("Invalid token scope accepted");
            } catch (java.lang.reflect.InvocationTargetException expected) {
                check(expected.getCause() instanceof IllegalArgumentException,
                        "Actual Messages token method must retain scope validation");
            }
            for (String rejected : new String[]{"googleplay", "weblogin:", "weblogin:url=https://untrusted.example"}) {
                try {
                    GoogleAccountsCompatibility.getTokenData(guest, accounts[0], rejected, null, 0L, null);
                    throw new AssertionError("Untrusted scope accepted: " + rejected);
                } catch (IllegalArgumentException expected) { }
            }
            try {
                var buildWebLoginScope = loader.loadClass("eivw").getDeclaredMethod("a", String[].class);
                buildWebLoginScope.setAccessible(true);
                String scope = (String) buildWebLoginScope.invoke(null, (Object) new String[]{"https://messages.google.com/web/"});
                check("weblogin:url=https://messages.google.com".equals(scope),
                        "Unexpected WebLoginHelper scope: " + scope);
                loader.loadClass("eivi").getMethod("d", Context.class, Account.class, String.class)
                        .invoke(null, guest, accounts[0], scope);
                throw new AssertionError("Unavailable native broker should fail after scope acceptance");
            } catch (java.lang.reflect.InvocationTargetException expected) {
                check(expected.getCause() instanceof SecurityException,
                        "Messages weblogin scope should reach protected broker, got: " + expected.getCause());
            }
        }
        try {
            GoogleAccountsCompatibility.requestGoogleAccountsAccess(context("different.app", SharedGoogleAccountsCheck.class.getClassLoader()));
            throw new AssertionError("Mismatched permission caller accepted");
        } catch (SecurityException expected) { }
        try {
            GoogleAccountsCompatibility.getAccounts(context("different.app", SharedGoogleAccountsCheck.class.getClassLoader()));
            throw new AssertionError("Mismatched provider caller accepted");
        } catch (SecurityException expected) { }
        GoogleAccountsProvider.prepareForPackage("another.supported.app");
        check(GoogleAccountsCompatibility.getAccounts(context("another.supported.app",
                SharedGoogleAccountsCheck.class.getClassLoader())).length == 1,
                "Shared enumeration must not be restricted to named applications");
        System.out.println("PASS: Messages bytecode, shared enumeration, caller matching and unrelated GMS checks");
    }
}
