package com.macapk.gms;

import android.content.Context;
import android.content.ContextWrapper;
import com.macapk.loader.AppClassLoader;
import java.nio.file.Path;
import java.util.List;
import java.util.Properties;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

/** Exercise the original Messages owner repository/model with invented broker metadata. */
public final class MessagesProfilesCheck {
    static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }
    static Context context(String name, ClassLoader loader) {
        return new ContextWrapper(null) {
            public String getPackageName() { return name; }
            public ClassLoader getClassLoader() { return loader; }
        };
    }
    static void field(Object object, String name, Object value) throws Exception {
        var field = object.getClass().getDeclaredField(name); field.setAccessible(true); field.set(object, value);
    }
    public static void main(String[] args) throws Throwable {
        GoogleAccountsProvider.prepareForPackage("com.google.android.apps.messaging");
        GmsStore.beginProtectedWorker(new Properties());
        GmsStore.putAccount("approved@example.invalid", "test-only");
        GmsStore.putAccountData("approved@example.invalid", "accountId", "google-fixture-id");
        GmsStore.putAccountData("approved@example.invalid", "services", "service_googleone");
        GmsStore.putAccount("no-id@example.invalid", "test-only");
        var unsafeField = sun.misc.Unsafe.class.getDeclaredField("theUnsafe"); unsafeField.setAccessible(true);
        sun.misc.Unsafe unsafe = (sun.misc.Unsafe)unsafeField.get(null);
        try (var loader = new AppClassLoader(new java.net.URL[]{Path.of(args[0]).toUri().toURL()},
                MessagesProfilesCheck.class.getClassLoader(), "", new java.io.File(System.getenv("MACAPK_GMS_DIR")),
                new java.io.File("runtime/build/bin"), args[0])) {
            Class<?> repositoryType = loader.loadClass("fjgx");
            Object repository = unsafe.allocateInstance(repositoryType);
            field(repository, "d", context("com.google.android.apps.messaging", loader));
            // All Android GMS client fields are intentionally null: this must use the broker.
            Future<?> future = (Future<?>)repositoryType.getMethod("e").invoke(repository);
            List<?> owners = (List<?>)future.get(3, TimeUnit.SECONDS);
            check(owners.size() == 2, "Only broker accounts should populate the original owner list");
            Class<?> ownerType = loader.loadClass("fjek");
            for (Object owner : owners) {
                String name = (String)ownerType.getMethod("a").invoke(owner);
                boolean approved = name.equals("approved@example.invalid");
                check(approved || name.equals("no-id@example.invalid"), "Unknown account fabricated");
                check(Boolean.valueOf(approved).equals(ownerType.getMethod("i").invoke(owner)), "Missing ID must not claim available metadata");
                check(Boolean.FALSE.equals(ownerType.getMethod("h").invoke(owner)), "Service list must not imply paid G1 membership");
                if (approved) check(owner.toString().contains("google-fixture-id"), "Google-returned ID must be preserved");
            }
            field(repository, "d", context("different.app", loader));
            try {
                ((Future<?>)repositoryType.getMethod("e").invoke(repository)).get(3, TimeUnit.SECONDS);
                throw new AssertionError("Mismatched app received profile data");
            } catch (java.util.concurrent.ExecutionException expected) {
                check(expected.getCause() instanceof SecurityException, "Wrong failed-future cause");
            }
            // Both error branches must report before returning the original recovery Intent.
            android.content.Intent recovery = new android.content.Intent("fixture.recover");
            Throwable recoverable = (Throwable)loader.loadClass("ejqq")
                    .getConstructor(int.class, String.class, android.content.Intent.class).newInstance(2, "private", recovery);
            check("fixture.recover".equals(GoogleAccountsCompatibility.messagesRecoveryIntent(recoverable).getAction()),
                    "Original recovery action changed");
            loader.loadClass("arie").getDeclaredMethods();
        }
        System.out.println("PASS: actual Messages owner repository, Google IDs, metadata flags, G1 truthfulness, async denial and recovery Intent");
    }
}
