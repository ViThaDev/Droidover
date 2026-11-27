package com.macapk.gms;

import org.json.JSONArray;
import org.json.JSONObject;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** Only scoped account operations cross the native broker boundary. There is
 * deliberately no master-token read operation in this protocol. */
public final class ProtectedAccounts {
    private ProtectedAccounts() {}
    private static native String requestNative(String request);

    static JSONObject request(JSONObject request) {
        try {
            JSONObject response = new JSONObject(requestNative(request.toString()));
            if (!response.optBoolean("ok", false))
                throw new SecurityException(response.optString("error", "Account service denied access"));
            return response;
        } catch (org.json.JSONException invalid) {
            throw new SecurityException("Invalid protected account response");
        } catch (UnsatisfiedLinkError unavailable) {
            throw new SecurityException("Protected account service is unavailable. Open Mac.apk Accounts.");
        }
    }

    private static JSONObject query(String op, Object... pairs) {
        try {
            JSONObject q = new JSONObject().put("op", op);
            for (int i = 0; i < pairs.length; i += 2) q.put((String)pairs[i], pairs[i + 1]);
            return q;
        } catch (org.json.JSONException invalid) { throw new SecurityException("Invalid account request"); }
    }
    private interface JsonCall<T> { T run() throws org.json.JSONException; }
    private static <T> T checked(JsonCall<T> call) {
        try { return call.run(); }
        catch (org.json.JSONException invalid) { throw new SecurityException("Invalid protected account response"); }
    }

    private static final java.util.Set<String> webProgressStages = java.util.Set.of(
            "start", "finish", "handshake_resource", "port_created", "port_sent", "port_received", "port_reply", "picker_ok", "picker_cancel", "picker_orphaned", "activity_result", "renderer_gone", "load_error",
            "switch_enter", "switch_return", "switch_wait", "switch_done", "switch_failed",
            "host_restored", "view_detached", "view_unlaid", "view_visible", "view_hidden",
            "selected_host_restored", "selected_view_detached", "selected_view_unlaid", "selected_view_visible", "selected_view_hidden",
            "selected_switch_enter", "selected_switch_return", "selected_switch_wait", "selected_switch_done", "selected_switch_failed",
            "selected_start", "selected_finish", "selected_handshake_resource", "selected_port_created", "selected_port_sent", "selected_port_received", "selected_port_reply", "selected_renderer_gone", "selected_load_error");
    private static final java.util.Set<String> reportedWebStages = java.util.concurrent.ConcurrentHashMap.newKeySet();
    private static final java.util.concurrent.Executor webProgressExecutor = java.util.concurrent.Executors.newSingleThreadExecutor(task -> {
        Thread thread = new Thread(task, "macapk-web-progress"); thread.setDaemon(true); return thread;
    });

    static JSONObject webProgressEvent(String stage) {
        if (stage == null || !webProgressStages.contains(stage)) throw new IllegalArgumentException("Unknown web progress stage");
        return query("compatibility-event", "phase", "webview-progress", "category", "ok", "site", stage, "count", 0);
    }

    /** Fixed lifecycle markers only; never page addresses, content, messages or account data. */
    public static void reportWebViewProgress(android.content.Context context, String stage) {
        if (context == null || stage == null || !webProgressStages.contains(stage)) return;
        try {
            Object provider = android.content.ContentProviderRegistry.get(GoogleAccountsProvider.AUTHORITY);
            if (!(provider instanceof GoogleAccountsProvider accounts) || !accounts.isForPackage(context.getPackageName())) return;
            String recordedStage = reportedWebStages.contains("picker_ok") && webProgressStages.contains("selected_" + stage)
                    ? "selected_" + stage : stage;
            if (!reportedWebStages.add(recordedStage)) return;
            webProgressExecutor.execute(() -> {
                try { request(webProgressEvent(recordedStage)); } catch (Throwable ignored) { }
            });
        } catch (Throwable ignored) { }
    }

    /** HTTP/2 stage/status only; never URL, headers, body, token or server text. */
    public static void reportHttp2(String stage, int status) {
        if (!java.util.Set.of("ready", "headers", "trailers", "success", "failed", "canceled").contains(stage)) return;
        try { request(query("compatibility-event", "phase", "authenticator-http2", "category", "ok",
                "site", stage, "statusCode", Math.min(100000, Math.max(-1, status)), "count", 0)); }
        catch (Throwable ignored) { }
    }

    public static void reportUiMetric(String metric,int count,int value) {
        if(!java.util.Set.of("session","frames","layouts","gestures","momentum","refresh").contains(metric))return;
        try { request(query("compatibility-event","phase","authenticator-ui-metrics","category","ok",
            "site",metric,"count",Math.max(0,Math.min(256,count)),"statusCode",Math.max(0,Math.min(100000,value)))); }
        catch(Throwable ignored){}
    }

    /** Typed diagnostic metadata only: never exception messages or account data. */
    public static void reportAuthenticatorUi(android.content.Context context, String phase, Throwable failure, int count) {
        if (context != null && GoogleAccountsProvider.AUTHENTICATOR_PACKAGE.equals(context.getPackageName()))
            reportCompatibility(phase, failure, count);
    }

    /** Bounded input routing metadata. Never inspect labels, editors, account
     * names, pointer coordinates or other contents of the view tree. */
    public static void reportAuthenticatorPointer(android.content.Context context, String stage,
            android.view.View root, int action, boolean handled) {
        if (context == null || !GoogleAccountsProvider.AUTHENTICATOR_PACKAGE.equals(context.getPackageName())
                || (action != android.view.MotionEvent.ACTION_DOWN && action != android.view.MotionEvent.ACTION_UP)) return;
        if (!java.util.Set.of("received", "delivered", "overlayInside", "overlayOutside", "overlayReturn", "overlayNotTouchable", "activityReturn").contains(stage)) return;
        try {
            JSONObject event = query("compatibility-event", "phase", "authenticator-pointer", "category", "ok",
                    "count", action, "site", stage + (handled ? ".handled" : ".pending"));
            if (root != null) {
                String type = root.getClass().getName();
                if (type.length() <= 145 && type.matches("[A-Za-z0-9_.$<>]+")) {
                    JSONArray types = new JSONArray();
                    types.put(type + (root.isEnabled() ? ".enabled" : ".disabled"));
                    event.put("sites", types);
                }
            }
            request(event);
        } catch (Throwable ignored) { }
    }

    public static void reportCompatibility(String phase, Throwable failure, int count) {
        try { request(compatibilityEvent(phase, failure, count)); }
        catch (Throwable ignored) { }
    }

    public static void reportUnavailableAuthenticatorService(android.content.Context context, android.content.Intent intent) {
        if (context == null || intent == null
                || !GoogleAccountsProvider.AUTHENTICATOR_PACKAGE.equals(context.getPackageName())) return;
        String action = intent.getAction();
        if (action == null || !action.startsWith("com.google.android.gms.")
                || action.length() > 160 || !action.matches("[A-Za-z0-9_.$<>]+")) return;
        try { request(query("compatibility-event", "phase", "authenticator-service-unavailable",
                "category", "unavailable", "count", 0, "site", action)); }
        catch (Throwable ignored) { }
    }

    /** Package-private so privacy and bundled-status extraction can be checked offline. */
    static JSONObject compatibilityEvent(String phase, Throwable failure, int count) throws org.json.JSONException {
        String category = failure == null ? "ok" : failure instanceof SecurityException ? "permission"
                : failure instanceof NoSuchMethodException ? "missing-method"
                : failure instanceof ClassNotFoundException ? "missing-class"
                : failure instanceof IllegalAccessException ? "reflection-access"
                : failure instanceof IllegalStateException ? "unavailable"
                : failure instanceof LinkageError ? "linkage" : "runtime";
            JSONObject event = query("compatibility-event", "phase", phase, "category", category, "count", Math.min(256, Math.max(0, count)));
            if (failure != null) {
                String type = failure.getClass().getName();
                if (type.length() <= 160 && type.matches("[A-Za-z0-9_.$<>]+")) event.put("exception", type);
            }
            if (failure != null && failure.getStackTrace().length > 0) {
                StackTraceElement frame = failure.getStackTrace()[0];
                String site = frame.getClassName() + "." + frame.getMethodName();
                // Bytecode identifiers only; never messages, arguments or file paths.
                if (site.length() <= 160 && site.matches("[A-Za-z0-9_.$<>]+")) event.put("site", site);
                JSONArray sites = new JSONArray();
                for (StackTraceElement entry : failure.getStackTrace()) {
                    String identifier = entry.getClassName() + "." + entry.getMethodName();
                    if (identifier.length() <= 160 && identifier.matches("[A-Za-z0-9_.$<>]+")) sites.put(identifier);
                    if (sites.length() == 8) break;
                }
                event.put("sites", sites);
            }
            // Authenticator 7.2's bundled ApiException stores Status in `a`,
            // and that bundled Status stores its numeric code in `f`. Read
            // only these pinned fields, never the status message or toString.
            if (failure != null && (failure.getClass().getName().equals("cmm")
                    || failure.getClass().getName().equals("cnb"))) {
                try {
                    Object status = failure.getClass().getField("a").get(failure);
                    if (status != null && status.getClass().getName().equals("com.google.android.gms.common.api.Status")) {
                        int code = status.getClass().getField("f").getInt(status);
                        if (code >= -1 && code <= 100000) event.put("statusCode", code);
                        Object message = status.getClass().getField("g").get(status);
                        if (message instanceof String) {
                            // Emit only a fixed API label, never Google's free-form
                            // status text (which can contain account or request data).
                            for (String api : new String[]{"AccountDataService.API", "People.API_1P", "People.API",
                                    "GoogleAuth.API", "Audit.API", "MdiSync.API", "MobStoreFile.API", "Phenotype.API",
                                    "ClearcutLogger.API", "ClearcutLoggerSampling.API", "ClientTelemetry.API"}) {
                                if (((String)message).contains("API: " + api + " ")) { event.put("api", api); break; }
                            }
                        }
                    }
                } catch (ReflectiveOperationException ignored) { }
            }
            return event;
    }

    public static JSONObject profilePhoto(String account) {
        return checked(()->request(query("profile-photo","account",account)).getJSONObject("profile"));
    }

    public static List<String> accounts() {
        return checked(() -> {
            JSONArray rows = request(query("accounts")).getJSONArray("accounts");
            ArrayList<String> out = new ArrayList<>();
            for (int i = 0; i < rows.length(); i++) out.add(rows.getJSONObject(i).getString("email"));
            return out;
        });
    }
    public static String accountData(String account, String key) {
        return checked(() -> nullable(request(query("account-data", "account", account, "key", key)), "value"));
    }
    public static void putAccountData(String account, String key, String value) {
        request(query("set-account-data", "account", account, "key", key, "value", value == null ? JSONObject.NULL : value));
    }
    public static String chooseAccount() { return checked(() -> nullable(request(query("choose-account")), "email")); }
    public static String signIn() { return checked(() -> nullable(request(query("signin")), "email")); }
    public static String cachedToken(String account, String scope) {
        return checked(() -> nullable(request(query("cached-token", "account", account, "scope", scope)), "token"));
    }
    static int recordConsent(String account, int mode, int component, byte[][] records, byte[] trace, byte[] audit) {
        return checked(() -> {
            JSONArray encoded = new JSONArray();
            for (byte[] record : records) encoded.put(java.util.Base64.getEncoder().encodeToString(record));
            JSONObject q = query("audit-record", "account", account, "mode", mode, "component", component, "records", encoded);
            if (trace != null && trace.length != 0) q.put("trace", java.util.Base64.getEncoder().encodeToString(trace));
            if (audit != null && audit.length != 0) q.put("audit", java.util.Base64.getEncoder().encodeToString(audit));
            JSONObject reply = request(q);
            if (reply.optBoolean("delivered", false)) return 0;
            if (mode == 2 && reply.optBoolean("cached", false)) return -1;
            throw new SecurityException("Google consent was neither delivered nor saved");
        });
    }
    public static Map<String, String> token(String account, String scope, boolean includeEmail,
            boolean includeProfile, String options, Map<String, String> extra) {
        return checked(() -> {
            JSONObject q = query("token", "account", account, "scope", scope,
                    "includeEmail", includeEmail, "includeProfile", includeProfile);
            if (options != null) q.put("options", options);
            if (extra != null) q.put("extra", new JSONObject(extra));
            JSONObject values = request(q).getJSONObject("response");
            java.util.LinkedHashMap<String, String> result = new java.util.LinkedHashMap<>();
            for (String key : keys(values)) result.put(key, values.getString(key));
            return result;
        });
    }
    public static void invalidate(String account, String scope) {
        request(query("invalidate", "account", account, "scope", scope));
    }
    static String nullable(JSONObject object, String key) throws org.json.JSONException {
        return object.isNull(key) || !object.has(key) ? null : object.getString(key);
    }
    static List<String> keys(JSONObject object) {
        ArrayList<String> result = new ArrayList<>();
        java.util.Iterator<String> iterator = object.keys();
        while (iterator.hasNext()) result.add(iterator.next());
        return result;
    }
}
