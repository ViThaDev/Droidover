package com.macapk.gms;

import android.content.Context;
import android.content.ContextWrapper;
import com.macapk.loader.AppClassLoader;
import java.nio.file.Path;
import java.util.Properties;

/** Runs the real Messages AccountDataService wrapper with a synthetic account. */
public final class MessagesAccountIdCheck {
    static Context context(String name, ClassLoader loader) {
        return new ContextWrapper(null) {
            public String getPackageName() { return name; }
            public ClassLoader getClassLoader() { return loader; }
        };
    }
    static Object result(Object task) throws Exception {
        Class<?> type = task.getClass().getSuperclass();
        var completed = type.getMethod("k");
        long end = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(4);
        while (!(boolean)completed.invoke(task) && System.nanoTime() < end) Thread.sleep(5);
        if (!(boolean)completed.invoke(task)) throw new AssertionError("Account ID task did not finish");
        return type.getMethod("h").invoke(task);
    }
    static void field(Object object, String name, Object value) throws Exception {
        java.lang.reflect.Field f = object.getClass().getField(name); f.setAccessible(true); f.set(object, value);
    }
    public static void main(String[] args) throws Throwable {
        String packageName = "com.google.android.apps.messaging";
        GoogleAccountsProvider.prepareForPackage(packageName);
        boolean unavailable = args.length > 1 && args[1].equals("unavailable");
        if (!unavailable) {
            GmsStore.beginProtectedWorker(new Properties());
            GmsStore.putAccount("approved@example.invalid", "test-only");
            GmsStore.putAccountData("approved@example.invalid", "accountId", "google-id-fixture");
        }
        var f = sun.misc.Unsafe.class.getDeclaredField("theUnsafe"); f.setAccessible(true);
        var unsafe = (sun.misc.Unsafe)f.get(null);
        try (var loader = new AppClassLoader(new java.net.URL[]{Path.of(args[0]).toUri().toURL()},
                MessagesAccountIdCheck.class.getClassLoader(), "", new java.io.File(System.getenv("MACAPK_GMS_DIR")),
                new java.io.File("runtime/build/bin"), args[0])) {
            Class<?> type = loader.loadClass("eixt");
            Object client = unsafe.allocateInstance(type);
            field(client, "c", context(packageName, loader));
            Object task = type.getMethod("a", String.class).invoke(client, "google-id-fixture");
            if (unavailable) {
                try { result(task); throw new AssertionError("Missing broker granted account access"); }
                catch (java.lang.reflect.InvocationTargetException expected) { }
                Object failure = task.getClass().getSuperclass().getMethod("g").invoke(task);
                if (!(failure instanceof SecurityException)) throw new AssertionError("Missing broker must fail closed");
                System.out.println("PASS: Messages AccountDataService fails closed when broker is unavailable");
                return;
            }
            if (!"approved@example.invalid".equals(result(task))) throw new AssertionError("Approved ID did not resolve");
            Object missing = type.getMethod("a", String.class).invoke(client, "missing-id");
            try { result(missing); throw new AssertionError("Unknown account resolved"); }
            catch (java.lang.reflect.InvocationTargetException expected) { }
            Object missingError = missing.getClass().getSuperclass().getMethod("g").invoke(missing);
            if (!missingError.getClass().getName().equals("ejrh")) throw new AssertionError("Unknown ID must use the SDK's account error");
            GmsStore.putAccount("second@example.invalid", "test-only");
            GmsStore.putAccountData("second@example.invalid", "accountId", "google-id-fixture");
            Object ambiguous = type.getMethod("a", String.class).invoke(client, "google-id-fixture");
            try { result(ambiguous); throw new AssertionError("Ambiguous IDs resolved"); }
            catch (java.lang.reflect.InvocationTargetException expected) { }
            field(client, "c", context("different.app", loader));
            Object denied = type.getMethod("a", String.class).invoke(client, "google-id-fixture");
            try { result(denied); throw new AssertionError("Other app received account name"); }
            catch (java.lang.reflect.InvocationTargetException expected) { }
            Object deniedError = denied.getClass().getSuperclass().getMethod("g").invoke(denied);
            if (!(deniedError instanceof SecurityException)) throw new AssertionError("Wrong caller must fail closed");
        }
        System.out.println("PASS: actual Messages AccountDataService task, known ID, unknown ID, and app isolation");
    }
}
