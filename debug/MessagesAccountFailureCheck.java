package com.macapk.gms;

import com.macapk.loader.ClassFileRewriter;
import java.util.jar.JarFile;

public final class MessagesAccountFailureCheck {
    public static final class Logger {
        String message; Throwable failure; boolean throwFailure;
        public void k(Throwable failure) { o("recoverable", failure); }
        public void o(String message, Throwable failure) {
            this.message = message; this.failure = failure;
            if (throwFailure) throw new IllegalArgumentException("fixture");
        }
    }
    public static void main(String[] args) throws Throwable {
        GoogleAccountsProvider.prepareForPackage("com.google.android.apps.messaging");
        try (JarFile jar = new JarFile(args[0])) {
            byte[] raw = jar.getInputStream(jar.getJarEntry("arie.class")).readAllBytes();
            var result = ClassFileRewriter.maybeRewrite(raw, "arie");
            if (!result.rewritten || !new String(result.bytes, java.nio.charset.StandardCharsets.ISO_8859_1)
                    .contains("logMessagesRecoverableFailure")) throw new AssertionError("Missing callback diagnostic");
            // JVM verification of the unchanged callback stack and instruction sizes.
            var loader = new com.macapk.loader.AppClassLoader(new java.net.URL[]{java.nio.file.Path.of(args[0]).toUri().toURL()},
                    MessagesAccountFailureCheck.class.getClassLoader(), "", new java.io.File(System.getenv("MACAPK_GMS_DIR")),
                    new java.io.File("runtime/build/bin"), args[0]);
            loader.loadClass("arie").getDeclaredMethods();
            loader.close();
        }
        GmsStore.beginProtectedWorker(new java.util.Properties());
        Logger logger = new Logger();
        Throwable failure = new SecurityException("PRIVATE fixture@example.invalid token=secret");
        GoogleAccountsCompatibility.logMessagesAccountFailure(logger, "original message", failure);
        if (logger.failure != failure || !logger.message.equals("original message")) throw new AssertionError("Logging changed");
        String event = ProtectedAccounts.compatibilityEvent("messages-account-load", failure, 1).toString();
        if (event.contains("PRIVATE") || event.contains("secret") || event.contains("example.invalid")
                || !event.contains("java.lang.SecurityException")) throw new AssertionError("Unsafe diagnostic");
        GoogleAccountsCompatibility.logMessagesRecoverableFailure(logger, failure);
        if (logger.failure != failure || !logger.message.equals("recoverable")) throw new AssertionError("Recoverable logging changed");
        logger.throwFailure = true;
        try { GoogleAccountsCompatibility.logMessagesAccountFailure(logger, "original message", failure);
            throw new AssertionError("Original failure swallowed");
        } catch (IllegalArgumentException expected) { }
        System.out.println("PASS: original Messages callback verifies; redacted cause diagnostics preserve logging");
    }
}
