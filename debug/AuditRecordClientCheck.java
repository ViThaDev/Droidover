package com.macapk.gms;

import java.util.List;
import java.util.Arrays;

/** Invented account and in-memory transport only. Never contacts Google. */
public final class AuditRecordClientCheck {
    static void check(boolean value, String message) { if (!value) throw new AssertionError(message); }
    static void rejects(Throwing action, String message) throws Exception {
        try { action.run(); throw new AssertionError(message); }
        catch (java.io.IOException | IllegalArgumentException expected) { }
    }
    interface Throwing { void run() throws Exception; }
    static byte[] record(String id) {
        return Protobuf.writer().message(4, Protobuf.writer().message(1,
                Protobuf.writer().string(1, id))).toByteArray();
    }
    public static void main(String[] args) throws Exception {
        String id = "invented-id", pkg = GoogleAccountsProvider.AUTHENTICATOR_PACKAGE;
        byte[] payload = record(id);
        check(AuditRecordClient.actor(payload).equals(id), "original actor wire path");
        rejects(() -> AuditRecordClient.actor(new byte[]{0}), "malformed protobuf");
        rejects(() -> AuditRecordClient.actor(Protobuf.writer().bytes(4, new byte[0]).toByteArray()), "missing actor ID");
        rejects(() -> AuditRecordClient.actor(Protobuf.writer().bytes(4, new byte[0]).bytes(4, new byte[0]).toByteArray()), "duplicate actor");
        rejects(() -> AuditRecordClient.decode("x".repeat(90000)), "size bound");
        int[] posts = {0};
        AuditRecordClient.Transport accepted = (body, token) -> {
            posts[0]++;
            check(token.equals("synthetic-access"), "worker token stays in transport");
            check(Arrays.equals(payload, Protobuf.path(body, 1)), "original consent bytes preserved");
            check(Protobuf.scalar(body, 2, -1) == 234, "actual component ID");
            check(pkg.equals(Protobuf.pathString(body, 3, 1, 3)), "verified caller metadata");
            check("7.2".equals(Protobuf.pathString(body, 3, 1, 7)), "verified APK version");
            check(Protobuf.path(body, 3, 1, 4) == null, "no invented GMS version");
            check(Protobuf.scalar(Protobuf.path(body, 4), 2, 0) > 0, "upload time");
            return new AuditRecordClient.Reply(200, "application/x-protobuf", new byte[0]);
        };
        AuditRecordClient.deliver(List.of(payload), id, pkg, "7.2", 1, null, null, "synthetic-access", accepted);
        check(posts[0] == 1, "one real acknowledgement required");
        rejects(() -> AuditRecordClient.deliver(List.of(payload), "different-id", pkg, "7.2", 1,
                null, null, "synthetic-access", accepted), "different actor blocked before transport");
        rejects(() -> AuditRecordClient.deliver(List.of(payload), id, "other.app", "7.2", 1,
                null, null, "synthetic-access", accepted), "other package blocked");
        check(posts[0] == 1, "invalid requests issue no network request");
        byte[] error = Protobuf.writer().int32(1, 7).string(2,
                "Method doesn't allow unregistered callers. PRIVATE ACCOUNT TOKEN").toByteArray();
        try {
            AuditRecordClient.verify(new AuditRecordClient.Reply(403, "application/x-protobuf", error));
            throw new AssertionError("Google rejection treated as success");
        } catch (AuditRecordClient.Rejected expected) {
            check(expected.getMessage().contains("CALLER_IDENTITY_REQUIRED"), "specific consumer identity error");
            check(!expected.getMessage().contains("PRIVATE"), "no raw Google response escapes");
        }
        rejects(() -> AuditRecordClient.verify(new AuditRecordClient.Reply(200, "text/html", new byte[0])), "HTML not an acknowledgement");
        rejects(() -> AuditRecordClient.verify(new AuditRecordClient.Reply(200, "application/x-protobuf", new byte[]{0})), "invalid response");
        rejects(() -> AuditRecordClient.deliver(List.of(payload), id, pkg, "7.2", 1,
                null, null, "synthetic-access", (b,t) -> { throw new java.io.IOException("offline"); }), "offline is not cached success");
        System.out.println("PASS: consent identity binding, reference wire envelope, bounds, delivery acknowledgement, server failure and privacy");
    }
}
