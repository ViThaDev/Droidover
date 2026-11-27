package com.macapk.gms;

import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;

/** Consent delivery in the trusted worker, never in the APK process. No
 * cached-success response: acknowledgement requires Google's successful reply. */
final class AuditRecordClient {
    static final String SCOPE = "oauth2:https://www.googleapis.com/auth/auditrecording-pa";
    static final String ENDPOINT = "https://auditrecording-pa.googleapis.com/$rpc/"
            + "google.internal.api.auditrecording.v1.AuditRecordingMobileService/CreateAuditRecord";
    static final int MAX_RECORD = 65536;
    interface Transport { Reply post(byte[] body, String accessToken) throws IOException; }
    record Reply(int status, String contentType, byte[] body) { }
    static final class Rejected extends IOException {
        Rejected(String reason) { super("Google consent recording failed: " + reason); }
    }

    static byte[] decode(String value) {
        if (value == null || value.length() > (MAX_RECORD + 2) / 3 * 4)
            throw new IllegalArgumentException("Invalid consent record size");
        byte[] bytes = Base64.getDecoder().decode(value);
        if (bytes.length == 0 || bytes.length > MAX_RECORD)
            throw new IllegalArgumentException("Invalid consent record size");
        return bytes;
    }

    // Authenticator 7.2's original consent payload: actor.account.gaia_id.
    // Reject duplicate identity fields instead of authorizing a different actor
    // than a protobuf parser would eventually use.
    static String actor(byte[] payload) throws IOException {
        byte[] actor = unique(payload, 4), account = unique(actor, 1), id = unique(account, 1);
        String value = new String(id, StandardCharsets.UTF_8);
        if (value.isEmpty() || value.length() > 256 || !value.matches("[A-Za-z0-9_-]+"))
            throw new IOException("Invalid consent account ID");
        return value;
    }
    private static byte[] unique(byte[] payload, int field) throws IOException {
        Protobuf.Reader reader = new Protobuf.Reader(payload);
        byte[] found = null;
        for (int tag; (tag = reader.readTag()) != -1;) {
            if (Protobuf.Reader.fieldOf(tag) == field) {
                if (Protobuf.Reader.wireOf(tag) != Protobuf.WIRE_LEN || found != null)
                    throw new IOException("Ambiguous consent identity");
                found = reader.bytes();
            } else reader.skip(Protobuf.Reader.wireOf(tag));
        }
        if (found == null) throw new IOException("Missing consent account ID");
        return found;
    }

    static byte[] envelope(byte[] payload, String packageName, String versionName,
            int versionCode, byte[] traceToken, byte[] auditToken, long recorded, long uploaded) {
        // Only verified APK metadata. Mac.apk does not claim Google's GMS
        // version, device attestation, private module metadata or API key.
        Protobuf.Writer caller = Protobuf.writer().string(3, packageName)
                .string(7, versionName).int32(8, versionCode);
        return Protobuf.writer().bytes(1, payload).int32(2, 234)
                .message(3, Protobuf.writer().message(1, caller))
                .message(4, Protobuf.writer().int64(1, recorded).int64(2, uploaded))
                .bytes(5, auditToken).bytes(6, traceToken).toByteArray();
    }

    static void deliver(List<byte[]> records, String expectedId, String packageName,
            String versionName, int versionCode, byte[] trace, byte[] audit,
            String accessToken, Transport transport) throws IOException {
        deliver(records, expectedId, packageName, versionName, versionCode, trace, audit,
                accessToken, System.currentTimeMillis(), transport);
    }
    static void deliver(List<byte[]> records, String expectedId, String packageName,
            String versionName, int versionCode, byte[] trace, byte[] audit,
            String accessToken, long recorded, Transport transport) throws IOException {
        if (!GoogleAccountsProvider.AUTHENTICATOR_PACKAGE.equals(packageName)
                || records == null || records.isEmpty() || records.size() > 8
                || accessToken == null || accessToken.isBlank())
            throw new Rejected("INVALID_REQUEST");
        int size = 0;
        for (byte[] record : records) {
            if (record == null || record.length == 0 || (size += record.length) > MAX_RECORD
                    || !actor(record).equals(expectedId)) throw new Rejected("ACCOUNT_MISMATCH");
        }
        for (byte[] record : records) {
            Reply reply = transport.post(envelope(record, packageName, versionName, versionCode,
                    trace, audit, recorded, System.currentTimeMillis()), accessToken);
            verify(reply);
        }
    }

    static void verify(Reply reply) throws IOException {
        if (reply.status != 200) {
            String reason = "HTTP_" + reply.status;
            if (reply.contentType != null && reply.contentType.startsWith("application/x-protobuf")) {
                String message = Protobuf.pathString(reply.body, 2);
                if (message != null && message.startsWith("Method doesn't allow unregistered callers"))
                    reason = "CALLER_IDENTITY_REQUIRED (HTTP_" + reply.status + ")";
            }
            throw new Rejected(reason); // Never forward raw server messages.
        }
        if (reply.contentType == null || !(reply.contentType.startsWith("application/x-protobuf")
                || reply.contentType.startsWith("application/protobuf")))
            throw new Rejected("INVALID_RESPONSE_TYPE");
        Protobuf.Reader reader = new Protobuf.Reader(reply.body);
        for (int tag; (tag = reader.readTag()) != -1;) reader.skip(Protobuf.Reader.wireOf(tag));
    }

    static Reply post(byte[] body, String accessToken) throws IOException {
        HttpURLConnection connection = (HttpURLConnection)new URL(ENDPOINT).openConnection();
        try {
            connection.setConnectTimeout(15000); connection.setReadTimeout(30000);
            connection.setInstanceFollowRedirects(false); connection.setUseCaches(false);
            connection.setRequestMethod("POST");
            connection.setRequestProperty("Content-Type", "application/x-protobuf");
            connection.setRequestProperty("User-Agent", GmsHttp.USER_AGENT);
            connection.setRequestProperty("Authorization", "Bearer " + accessToken);
            connection.setDoOutput(true); connection.setFixedLengthStreamingMode(body.length);
            try (var output = connection.getOutputStream()) { output.write(body); }
            int status = connection.getResponseCode();
            var stream = status >= 200 && status < 300 ? connection.getInputStream() : connection.getErrorStream();
            byte[] reply = new byte[0];
            if (stream != null) try (stream) { reply = stream.readNBytes(MAX_RECORD + 1); }
            if (reply.length > MAX_RECORD) throw new Rejected("RESPONSE_TOO_LARGE");
            return new Reply(status, connection.getContentType(), reply);
        } finally { connection.disconnect(); }
    }
}
