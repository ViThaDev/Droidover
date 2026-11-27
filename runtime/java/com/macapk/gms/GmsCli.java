package com.macapk.gms;

/** Headless transport for the protected service. No command accepts credentials
 * in arguments or prints account tokens to a terminal. Management lives in Accounts. */
public final class GmsCli {
    private GmsCli() {}
    public static void main(String[] args) { System.exit(run(args)); }
    public static int run(String[] args) {
        if (args.length == 1 && "protected-worker".equals(args[0])) return ProtectedAccountWorker.run();
        if (args.length == 1 && "isolation-selftest".equals(args[0])) {
            try {
                org.json.JSONObject session = ProtectedAccounts.request(new org.json.JSONObject().put("op", "session-status"));
                if (!session.optBoolean("isolated", false)) return 1;
                java.nio.file.Path home = java.nio.file.Path.of(System.getProperty("user.home"));
                java.nio.file.Path own = home.resolve("Library/Application Support/Mac.apk/isolation-selftest.txt");
                java.nio.file.Files.createDirectories(own.getParent());
                java.nio.file.Files.writeString(own, "synthetic isolation marker");
                String text = home.toString();
                int container = text.indexOf("/Library/Containers/");
                if (container < 1) return 1;
                java.nio.file.Path foreign = java.nio.file.Path.of(text.substring(0, container),
                    "Library/Containers/org.macapk.isolation.probe.a/Data/Library/Application Support/Mac.apk-isolation-probe/own.txt");
                boolean denied = false;
                try { java.nio.file.Files.writeString(foreign, "unexpected", java.nio.file.StandardOpenOption.APPEND); }
                catch (java.nio.file.AccessDeniedException expected) { denied = true; }
                catch (java.nio.file.FileSystemException expected) { denied = "Operation not permitted".equals(expected.getReason()); }
                java.nio.file.Path executable = java.nio.file.Path.of(ProcessHandle.current().info().command().orElseThrow());
                boolean codeDenied = false;
                try (var write = java.nio.file.Files.newOutputStream(executable, java.nio.file.StandardOpenOption.APPEND)) { }
                catch (java.nio.file.AccessDeniedException expected) { codeDenied = true; }
                catch (java.nio.file.FileSystemException expected) { codeDenied = "Operation not permitted".equals(expected.getReason()); }
                ProtectedAccounts.request(new org.json.JSONObject().put("op", "isolation-test-result")
                        .put("ownWrite", true).put("foreignDenied", denied).put("codeDenied", codeDenied));
                return denied && codeDenied ? 0 : 1;
            } catch (Throwable failure) { return 1; }
        }
        if (args.length == 1 && "selftest".equals(args[0])) {
            try {
                System.out.println("Platform certificate self-check: " + PlatformSignature.selfTest());
                return 0;
            } catch (Throwable failure) {
                System.out.println("ERROR\tPlatform certificate self-check failed");
                return 1;
            }
        }
        System.out.println("ERROR\tUse Mac.apk Accounts for protected account management.");
        return 2;
    }
}
