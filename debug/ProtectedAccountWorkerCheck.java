package com.macapk.gms;

import org.json.JSONObject;
import java.nio.file.*;
import java.util.*;

/** Synthetic state only; run with MACAPK_GMS_DIR set to a disposable directory. */
public final class ProtectedAccountWorkerCheck {
    static void check(boolean condition, String message) { if (!condition) throw new AssertionError(message); }
    public static void main(String[] args) throws Exception {
        Path scratch = Path.of(System.getenv("MACAPK_GMS_DIR"));
        check(scratch.toString().contains("test-runs"), "isolated credential directory required");
        Files.createDirectories(scratch);
        Path legacy = scratch.resolve("gms_state.properties");
        Files.writeString(legacy, "account.fixture@example.invalid.masterToken=synthetic-master\n"
                + "token.fixture@example.invalid.oauth2\\:fixture.value=synthetic-scoped\n"
                + "account.fixture@example.invalid.data.signin.fixture=synthetic-identity\n"
                + "checkin.securityToken=12345\ncheckin.androidId=42\n");
        Files.write(scratch.resolve("platform.key"), new byte[]{1,2,3,4});
        JSONObject migrated = ProtectedAccountWorker.execute(new JSONObject().put("op", "read-legacy"));
        check(migrated.getJSONObject("properties").getString("account.fixture@example.invalid.masterToken").equals("synthetic-master"), "legacy decoded into worker memory");
        check(Files.readString(legacy).contains("synthetic-master"), "read phase preserves migration source");
        ProtectedAccountWorker.execute(new JSONObject().put("op", "clean-legacy"));
        String clean = Files.readString(legacy);
        check(!clean.contains("synthetic-master") && !clean.contains("synthetic-scoped") && !clean.contains("securityToken") && !clean.contains("synthetic-identity"), "legacy credentials removed");
        check(!Files.exists(scratch.resolve("platform.key")), "unused platform private key removed after migration");
        check(clean.contains("checkin.androidId"), "non-secret device metadata preserved");

        // Reject unsupported or mismatched consent before any token/network
        // operation, even when the request arrives over the private worker pipe.
        JSONObject consent = new JSONObject().put("op", "audit-record")
                .put("package", GoogleAccountsProvider.AUTHENTICATOR_PACKAGE).put("mode", 2).put("component", 234)
                .put("account", "fixture@example.invalid").put("records", new org.json.JSONArray().put(
                        Base64.getEncoder().encodeToString(AuditRecordClientCheck.record("different-id"))))
                .put("properties", new JSONObject().put("account.fixture@example.invalid.data.accountId", "invented-id"));
        try { ProtectedAccountWorker.execute(consent); throw new AssertionError("different consent actor accepted"); }
        catch (SecurityException expected) { }

        Path source = Path.of(args[0]);
        Path apks = scratch.resolve("apks"); Files.createDirectories(apks);
        try (var files = Files.list(source.getParent())) {
            for (Path file : files.filter(p -> p.toString().endsWith(".apk")).toList())
                Files.copy(file, apks.resolve(file.getFileName()), StandardCopyOption.REPLACE_EXISTING);
        }
        Path apk = apks.resolve(source.getFileName());
        JSONObject verified = ProtectedAccountWorker.execute(new JSONObject().put("op", "describe-apk").put("apk", apk.toString()));
        check(verified.getString("package").equals("com.google.android.apps.authenticator2"), "real app identity");
        check(verified.getString("signer").length() == 64, "verified certificate fingerprint");
        check(verified.getString("versionName").equals("7.2") && verified.getInt("versionCode") > 0,
                "consent metadata comes from the verified APK");
        byte[] tampered = Files.readAllBytes(apk); tampered[100] ^= 1; Files.write(apk, tampered);
        boolean rejected = false;
        try { ProtectedAccountWorker.execute(new JSONObject().put("op", "describe-apk").put("apk", apk.toString())); }
        catch (Exception invalid) { rejected = true; }
        check(rejected, "tampered signed APK rejected");

        // Leaving worker mode cannot expose its in-memory secrets through normal APIs.
        java.lang.reflect.Field mode = GmsStore.class.getDeclaredField("protectedWorker"); mode.setAccessible(true); mode.setBoolean(null, false);
        try { GmsStore.masterToken("fixture@example.invalid"); throw new AssertionError("master escaped worker"); }
        catch (SecurityException expected) { }
        try { GmsStore.putAccount("fixture@example.invalid", "synthetic"); throw new AssertionError("guest wrote store"); }
        catch (SecurityException expected) { }
        try { GmsStore.currentAccountNames(); throw new AssertionError("guest bypassed broker"); }
        catch (SecurityException expected) { }
        check(GmsCli.run(new String[]{"signin", "synthetic-oauth"}) != 0, "no credential command-line API");
        System.out.println("PASS: migration, cleanup, signed APK sets, tamper rejection, guest credential isolation, command-line credential denial");
    }
}
