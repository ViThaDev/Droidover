package com.macapk.loader;

import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.function.Consumer;

/** Loads the HTTP/2 transport separately from app classes and their Kotlin versions. */
public final class AuthenticatorHttp2 {
    private static Class<?> session;

    private static synchronized Class<?> sessionType() throws Exception {
        if (session == null) {
            Path location = Paths.get(AuthenticatorHttp2.class.getProtectionDomain().getCodeSource().getLocation().toURI());
            Path jar = location.getParent().resolve("macapk-http2.jar");
            if (!Files.isRegularFile(jar)) throw new IllegalStateException("HTTP/2 library missing: " + jar);
            URLClassLoader isolated = new URLClassLoader(
                    new java.net.URL[]{jar.toUri().toURL()},
                    ClassLoader.getPlatformClassLoader());
            session = Class.forName("com.macapk.transport.DuplexSession", true, isolated);
        }
        return session;
    }

    public static Object open(String url, String method, String[][] headers, boolean delayed, Consumer<Object[]> events) {
        try {
            return sessionType()
                    .getConstructor(String.class, String.class, String[][].class, boolean.class, Consumer.class)
                    .newInstance(url, method, headers, delayed, events);
        } catch (Exception e) {
            throw new IllegalStateException("HTTP/2 transport unavailable", e);
        }
    }

    private AuthenticatorHttp2() {}
}
