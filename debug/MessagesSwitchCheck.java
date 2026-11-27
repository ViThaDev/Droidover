package com.macapk.gms;

import com.macapk.loader.AppClassLoader;
import java.nio.file.Path;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicInteger;

/** Validate the actual Messages callback and listener wrappers without real account data. */
public final class MessagesSwitchCheck {
    public static void main(String[] args) throws Throwable {
        GoogleAccountsProvider.prepareForPackage("com.google.android.apps.messaging");
        try (var loader = new AppClassLoader(new java.net.URL[]{Path.of(args[0]).toUri().toURL()},
                MessagesSwitchCheck.class.getClassLoader(), "", new java.io.File(System.getenv("MACAPK_GMS_DIR")),
                new java.io.File("runtime/build/bin"), args[0])) {
            try (var jar = new java.util.jar.JarFile(args[0])) {
                for (String name : new String[]{"ftzg", "ftzh", "fube"}) {
                    byte[] raw = jar.getInputStream(jar.getJarEntry(name + ".class")).readAllBytes();
                    var rewritten = com.macapk.loader.ClassFileRewriter.maybeRewrite(raw, name);
                    String marker = name.equals("fube") ? "messagesObserveSwitchFuture" : "messagesSwitchAccount";
                    if (!rewritten.rewritten || !new String(rewritten.bytes, java.nio.charset.StandardCharsets.ISO_8859_1).contains(marker))
                        throw new AssertionError("Missing observer for " + name);
                    loader.loadClass(name).getDeclaredMethods();
                }
            }
            Class<?> futures = loader.loadClass("gdlo");
            AtomicInteger count = new AtomicInteger();
            Executor direct = Runnable::run;
            Object success = futures.getMethod("i", Object.class).invoke(null, "fixture");
            GoogleAccountsCompatibility.messagesObserveSwitchFuture(success, count::incrementAndGet, direct);
            if (count.get() != 1 || !"fixture".equals(((java.util.concurrent.Future<?>)success).get()))
                throw new AssertionError("Success listener or result changed");
            Object failure = futures.getMethod("h", Throwable.class).invoke(null, new IllegalStateException("private fixture"));
            GoogleAccountsCompatibility.messagesObserveSwitchFuture(failure, count::incrementAndGet, direct);
            if (count.get() != 2) throw new AssertionError("Failure listener changed");
            try { ((java.util.concurrent.Future<?>)failure).get(); throw new AssertionError("Failure swallowed"); }
            catch (java.util.concurrent.ExecutionException expected) { }
            Class<?> iface = loader.loadClass("com.google.common.util.concurrent.ListenableFuture");
            Object throwing = java.lang.reflect.Proxy.newProxyInstance(loader, new Class<?>[]{iface}, (proxy, method, values) -> {
                if (method.getName().equals("b")) throw new IllegalArgumentException("original listener error");
                return null;
            });
            try { GoogleAccountsCompatibility.messagesObserveSwitchFuture(throwing, () -> {}, direct);
                throw new AssertionError("Original listener error swallowed");
            } catch (IllegalArgumentException expected) { }
        }
        System.out.println("PASS: original switch callbacks verify; future listeners, results and errors preserved");
    }
}
