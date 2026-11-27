package com.macapk.gms;

import org.json.JSONObject;

/** Private-pipe acknowledgement double for the original bytecode check only.
 * Does not load Keychain, issue a token, contact Google or enter the installer. */
public final class AuditNativeFixture {
    static int calls;
    public static String reply(String value) throws Exception {
        JSONObject q = new JSONObject(value);
        if ("compatibility-event".equals(q.getString("op"))) return "{\"ok\":true}";
        if (!"audit-record".equals(q.getString("op")) || !"one@example.invalid".equals(q.getString("account"))
                || q.getInt("mode") != 2 || q.getInt("component") != 234
                || q.getJSONArray("records").length() != 1
                || !AuditRecordClient.actor(AuditRecordClient.decode(q.getJSONArray("records").getString(0)))
                        .equals("synthetic-google-id-1"))
            throw new SecurityException("Invalid invented consent fixture");
        calls++;
        return "{\"ok\":true,\"cached\":true,\"delivered\":false}";
    }
}
