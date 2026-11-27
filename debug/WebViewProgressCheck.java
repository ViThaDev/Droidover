package com.macapk.gms;

/** Only fixed, nonsensitive WebView progress labels may enter diagnostics. */
public final class WebViewProgressCheck {
    public static void main(String[] args) throws Exception {
        String event = ProtectedAccounts.webProgressEvent("port_received").toString();
        if (!event.contains("webview-progress") || !event.contains("port_received")) throw new AssertionError(event);
        for (String invalid : new String[]{"secret-token", "https://private.example/", "account@example.invalid"}) {
            try { ProtectedAccounts.webProgressEvent(invalid); throw new AssertionError("Private data accepted"); }
            catch (IllegalArgumentException expected) { }
        }
        GoogleAccountsProvider.prepareForPackage("com.google.android.apps.messaging");
        android.content.Context context = new android.content.ContextWrapper(null) {
            @Override public String getPackageName() { return "com.google.android.apps.messaging"; }
        };
        ProtectedAccounts.reportWebViewProgress(context, "switch_wait");
        ProtectedAccounts.reportWebViewProgress(context, "picker_ok");
        ProtectedAccounts.reportWebViewProgress(context, "switch_wait");
        java.lang.reflect.Field field = ProtectedAccounts.class.getDeclaredField("reportedWebStages");
        field.setAccessible(true);
        java.util.Set<?> stages = (java.util.Set<?>)field.get(null);
        if (!stages.contains("switch_wait") || !stages.contains("selected_switch_wait"))
            throw new AssertionError("Selected-account progress was merged with startup");
        System.out.println("PASS: fixed progress labels reject private data and distinguish selected-account events");
    }
}
