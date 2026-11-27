package com.macapk.gms;

import org.json.JSONObject;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.*;

/** Trusted broker subprocess. No APK code is ever put on this JVM's classpath.
 * Requests and results (including credentials) travel over private pipes only. */
public final class ProtectedAccountWorker {
    private ProtectedAccountWorker() {}
    public static int run() {
        try {
            byte[] input = System.in.readNBytes(1_048_577);
            if (input.length > 1_048_576) throw new IOException("Account request too large");
            JSONObject request = new JSONObject(new String(input, StandardCharsets.UTF_8));
            JSONObject response = execute(request);
            System.out.println(response.toString());
            return 0;
        } catch (Throwable failure) {
            // Exception messages may contain URLs, account names or server tokens.
            System.out.println("{\"ok\":false,\"error\":\"Protected account operation failed\"}");
            return 1;
        }
    }

    static JSONObject execute(JSONObject request) throws Exception {
        String op = request.getString("op");
        Properties properties = new Properties();
        JSONObject state = request.optJSONObject("properties");
        if (state != null) for (String key : ProtectedAccounts.keys(state)) properties.setProperty(key, state.getString(key));
        GmsStore.beginProtectedWorker(properties);
        JSONObject response = new JSONObject().put("ok", true);
        switch (op) {
            case "describe-apk": {
                File apk = new File(request.getString("apk")).getCanonicalFile();
                // apksig verifies the signed contents, not merely the certificate's presence.
                Class<?> builderType = Class.forName("com.android.apksig.ApkVerifier$Builder");
                Object builder = builderType.getConstructor(File.class).newInstance(apk);
                Object verifier = builderType.getMethod("build").invoke(builder);
                Object verified = verifier.getClass().getMethod("verify").invoke(verifier);
                if (!(Boolean) verified.getClass().getMethod("isVerified").invoke(verified))
                    throw new SecurityException("APK signature verification failed");
                @SuppressWarnings("unchecked") List<java.security.cert.X509Certificate> certificates =
                        (List<java.security.cert.X509Certificate>) verified.getClass().getMethod("getSignerCertificates").invoke(verified);
                if (certificates.size() != 1) throw new SecurityException("A single verified APK signer is required");
                com.macapk.loader.Manifest manifest = com.macapk.loader.Manifest.parse(apk, apk.getPath());
                response.put("package", manifest.packageName);
                response.put("versionName", manifest.versionNameRaw);
                response.put("versionCode", manifest.versionCode);
                response.put("signer", hex(MessageDigest.getInstance("SHA-256").digest(certificates.get(0).getEncoded())));
                response.put("signature", hex(MessageDigest.getInstance("SHA-1").digest(certificates.get(0).getEncoded())));
                MessageDigest packageDigest = MessageDigest.getInstance("SHA-256");
                List<File> members = com.macapk.loader.InstalledSplits.of(apk.getPath());
                if (members.isEmpty()) throw new SecurityException("APK set is unavailable");
                for (File member : members) {
                    Object partBuilder = builderType.getConstructor(File.class).newInstance(member);
                    Object partVerifier = builderType.getMethod("build").invoke(partBuilder);
                    Object part = partVerifier.getClass().getMethod("verify").invoke(partVerifier);
                    if (!(Boolean) part.getClass().getMethod("isVerified").invoke(part))
                        throw new SecurityException("Split signature verification failed");
                    @SuppressWarnings("unchecked") List<java.security.cert.X509Certificate> partCertificates =
                            (List<java.security.cert.X509Certificate>) part.getClass().getMethod("getSignerCertificates").invoke(part);
                    if (partCertificates.size() != 1 || !Arrays.equals(certificates.get(0).getEncoded(), partCertificates.get(0).getEncoded()))
                        throw new SecurityException("Split signer differs from the base APK");
                    com.macapk.loader.Manifest partManifest = com.macapk.loader.Manifest.parse(member, member.getPath());
                    if (!manifest.packageName.equals(partManifest.packageName) || manifest.versionCode != partManifest.versionCode)
                        throw new SecurityException("Split package identity differs from the base APK");
                    packageDigest.update(member.getName().getBytes(StandardCharsets.UTF_8));
                    try (InputStream bytes = Files.newInputStream(member.toPath())) {
                        byte[] buffer = new byte[65536];
                        for (int n; (n = bytes.read(buffer)) >= 0;) packageDigest.update(buffer, 0, n);
                    }
                }
                response.put("apkDigest", hex(packageDigest.digest()));
                break;
            }
            case "exchange": {
                String email = GoogleAuthClient.exchangeOAuthToken(request.getString("oauth"));
                if (email == null) return response.put("ok", false).put("error", googleFailure("Google did not accept the sign-in"));
                response.put("email", email);
                try { CheckinClient.ensureAndroidId(); }
                catch (Exception unavailable) { response.put("deviceRegistrationPending", true); }
                break;
            }
            case "audit-validate":
            case "audit-record": {
                if (!GoogleAccountsProvider.AUTHENTICATOR_PACKAGE.equals(request.getString("package"))
                        || request.getInt("component") != 234
                        || (request.getInt("mode") != 1 && request.getInt("mode") != 2))
                    throw new SecurityException("Unsupported consent request");
                String account = request.getString("account");
                String accountId = GmsStore.accountData(account, "accountId");
                var encoded = request.getJSONArray("records");
                if (encoded.length() != 1) throw new SecurityException("Unsupported consent batch");
                byte[] payload = AuditRecordClient.decode(encoded.getString(0));
                if (accountId == null || !accountId.equals(AuditRecordClient.actor(payload)))
                    throw new SecurityException("Consent account does not match the saved account");
                byte[] trace = request.has("trace") ? AuditRecordClient.decode(request.getString("trace")) : null;
                byte[] audit = request.has("audit") ? AuditRecordClient.decode(request.getString("audit")) : null;
                if (op.equals("audit-validate")) { response.put("validated", true); break; }
                if (GmsStore.androidId() == 0) CheckinClient.ensureAndroidId();
                Map<String, String> token = GoogleAuthClient.fetchAppToken(account, AuditRecordClient.SCOPE,
                        request.getString("package"), request.getString("signature"), false, false, true, null, Map.of());
                if (token == null || token.get("Auth") == null || token.get("Auth").isBlank())
                    return response.put("ok", false).put("error", googleFailure("Google consent authorization failed"));
                try {
                    AuditRecordClient.deliver(List.of(payload), accountId, request.getString("package"),
                            request.optString("versionName", ""), request.getInt("versionCode"), trace, audit,
                            token.get("Auth"), request.has("recorded") ? request.getLong("recorded") : System.currentTimeMillis(), AuditRecordClient::post);
                } catch (AuditRecordClient.Rejected rejected) {
                    return response.put("ok", false).put("error", rejected.getMessage());
                } catch (IOException unavailable) {
                    return response.put("ok", false).put("error", "Google consent connection failed");
                }
                response.put("delivered", true);
                break;
            }
            case "profile-photo": {
                try {
                    JSONObject profile=GoogleProfileClient.fetch(request.getString("account"),request.getString("package"),request.getString("signature"));
                    response.put("profile",profile);
                } catch (Exception failure) {
                    String detail=failure.getMessage(), safe="Google profile request failed";
                    if ("Google profile authorization failed".equals(detail)) safe=googleFailure(detail);
                    else if (java.util.Set.of("Google profile identity did not match", "Saved Google identity is unavailable", "Unsupported Google photo destination", "Invalid Google profile field", "Google userinfo response size invalid", "Google userinfo response empty", "Google photo response empty", "Google photo source size invalid", "Google photo format unsupported", "Google photo dimensions invalid", "Google photo thumbnail size invalid").contains(detail==null?"":detail)) safe=detail;
                    else if(detail!=null && detail.matches("Google profile HTTP_[0-9]{3}"))safe=detail;
                    return response.put("ok",false).put("error",safe);
                }
                break;
            }
            case "token": {
                if (GmsStore.androidId() == 0) CheckinClient.ensureAndroidId();
                JSONObject extra = request.optJSONObject("extra");
                Map<String, String> extras = new LinkedHashMap<>();
                if (extra != null) for (String key : ProtectedAccounts.keys(extra)) extras.put(key, extra.getString(key));
                Map<String, String> result = GoogleAuthClient.fetchAppToken(request.getString("account"),
                        request.getString("scope"), request.getString("package"), request.getString("signature"),
                        request.optBoolean("includeEmail", false), request.optBoolean("includeProfile", false),
                        true, request.has("options") ? request.getString("options") : null, extras);
                if (result == null) return response.put("ok", false).put("error", googleFailure("Google account token request failed"));
                if (result.get("Auth") == null || result.get("Auth").isBlank())
                    return response.put("ok", false).put("error", result.containsKey("Permission")
                            || result.containsKey("ConsentDataBase64") ? "Google token request requires consent"
                            : "Google token was not issued");
                // Only values the caller's token API expects can leave the worker.
                JSONObject allowed = new JSONObject();
                for (String key : List.of("Auth", "Expiry", "grantedScopes", "issueAdvice"))
                    if (result.containsKey(key)) allowed.put(key, result.get(key));
                response.put("response", allowed);
                break;
            }
            case "read-legacy": {
                Path file = GmsStore.dir().toPath().resolve("gms_state.properties");
                if (Files.exists(file)) try (InputStream in = Files.newInputStream(file)) { properties.load(in); }
                Path platformKey = file.getParent().resolve("platform.key");
                if (Files.exists(platformKey)) properties.setProperty("legacy.platform.privateKey",
                        Base64.getEncoder().encodeToString(Files.readAllBytes(platformKey)));
                GmsStore.beginProtectedWorker(properties);
                break;
            }
            case "clean-legacy": {
                Path file = GmsStore.dir().toPath().resolve("gms_state.properties");
                if (Files.exists(file)) {
                    Properties legacy = new Properties();
                    try (InputStream in = Files.newInputStream(file)) { legacy.load(in); }
                    for (String key : new ArrayList<>(legacy.stringPropertyNames()))
                        if (isCredential(key)) legacy.remove(key);
                    Path staged = Files.createTempFile(file.getParent(), ".accounts-migration-", ".tmp",
                            java.nio.file.attribute.PosixFilePermissions.asFileAttribute(
                                    java.nio.file.attribute.PosixFilePermissions.fromString("rw-------")));
                    try {
                        try (OutputStream out = Files.newOutputStream(staged)) { legacy.store(out, "Non-secret legacy device metadata"); }
                        Files.move(staged, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
                    } finally { Files.deleteIfExists(staged); }
                }
                Files.deleteIfExists(file.getParent().resolve("platform.key"));
                break;
            }
            default: throw new IllegalArgumentException("Unsupported account worker operation");
        }
        JSONObject updated = new JSONObject();
        Properties snapshot = GmsStore.protectedWorkerSnapshot();
        for (String key : snapshot.stringPropertyNames()) updated.put(key, snapshot.getProperty(key));
        return response.put("properties", updated);
    }

    // Return a symbolic Google failure only. Never forward raw response bodies,
    // URLs, exception messages, or challenge values to apps or logs.
    static String googleFailure(String fallback) {
        String detail = GoogleAuthClient.lastError();
        if (detail == null) return fallback;
        java.util.regex.Matcher code = java.util.regex.Pattern.compile("(?:^|[ \n])Error=([A-Za-z_]{2,64})(?:$|[ \n(])").matcher(detail);
        return code.find() ? fallback + ": " + code.group(1) : fallback;
    }

    static boolean isCredential(String key) {
        return key.startsWith("account.") || key.endsWith(".masterToken") || key.startsWith("token.") || key.equals("checkin.securityToken")
                || key.startsWith("signin.");
    }
    static String hex(byte[] bytes) { return java.util.HexFormat.of().formatHex(bytes); }
}
