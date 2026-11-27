package com.macapk.loader;

import java.io.File;
import java.lang.reflect.*;
import java.net.URL;
import java.nio.file.Path;
import java.util.*;

/** Offline tests use invented OAuth values. Chrome trust itself is tested by
 * host_chrome_check.mm; injecting a cached verified path here tests Java routing. */
public final class LgChromeCompatibilityCheck {
    static void check(boolean value, String message) { if (!value) throw new AssertionError(message); }
    static Object allocate(Class<?> cls) throws Exception {
        Field f = sun.misc.Unsafe.class.getDeclaredField("theUnsafe"); f.setAccessible(true);
        return ((sun.misc.Unsafe)f.get(null)).allocateInstance(cls);
    }
    public static void main(String[] args) throws Exception {
        try (var cl = new AppClassLoader(new URL[]{Path.of(args[0]).toUri().toURL()},
                LgChromeCompatibilityCheck.class.getClassLoader(), "", new File("test-runs/lg-chrome/checks"),
                new File("runtime/build/bin"), args[1])) {
            Class<?> matcher = cl.loadClass("net.openid.appauth.browser.VersionedBrowserMatcher");
            Class<?> descriptor = cl.loadClass("net.openid.appauth.browser.BrowserDescriptor");
            Constructor<?> desc = descriptor.getConstructor(String.class, Set.class, String.class, boolean.class);
            Object chrome = matcher.getField("CHROME_BROWSER").get(null);
            Object tab = matcher.getField("CHROME_CUSTOM_TAB").get(null);
            Object host = desc.newInstance("com.macapk.host", Set.of(), "1.0", false);
            check(!(Boolean)matcher.getMethod("matches", descriptor).invoke(chrome, host), "original matcher must reject host");
            check(HostChromeBridge.matches(chrome, host, () -> "/verified/Chrome.app"), "verified host browser");
            check(!HostChromeBridge.matches(chrome, host, () -> null), "missing or untrusted Chrome");
            check(!HostChromeBridge.matches(tab, host, () -> "/verified/Chrome.app"), "no fake custom tabs");
            Object androidBad = desc.newInstance("com.android.chrome", Set.of("invalid"), "130.0", false);
            check(!HostChromeBridge.matches(chrome, androidBad, () -> "/verified/Chrome.app"), "Android certificate checks preserved");
            Object signatures = cl.loadClass("net.openid.appauth.browser.Browsers$Chrome").getField("SIGNATURE_SET").get(null);
            Object androidGood = desc.newInstance("com.android.chrome", signatures, "130.0", false);
            check(HostChromeBridge.matches(chrome, androidGood, () -> null), "original Android browser still accepted");
            // Exercise the actual rewritten LG method, not a copy of its logic.
            Field cache = HostChromeBridge.class.getDeclaredField("cachedPath"); cache.setAccessible(true); cache.set(null, "/verified/Chrome.app");
            Field when = HostChromeBridge.class.getDeclaredField("checkedAt"); when.setAccessible(true); when.setLong(null, System.nanoTime());
            Class<?> welcome = cl.loadClass("com.lgeha.nuts.login.lmplogin.WelcomeActivity");
            Object activity = allocate(welcome);
            Method supported = welcome.getDeclaredMethod("z1", descriptor); supported.setAccessible(true);
            check((Boolean)supported.invoke(activity, host), "actual LG browser check accepts verified host");
            cache.set(null, null); when.setLong(null, System.nanoTime());
            check(!(Boolean)supported.invoke(activity, host), "actual LG check rejects unavailable Chrome");

            Class<?> config = cl.loadClass("net.openid.appauth.AuthorizationServiceConfiguration");
            Class<?> request = cl.loadClass("net.openid.appauth.AuthorizationRequest");
            Class<?> builder = cl.loadClass("net.openid.appauth.AuthorizationRequest$Builder");
            var uri = android.net.Uri.class;
            Object endpoints = config.getConstructor(uri, uri).newInstance(android.net.Uri.parse("https://example.invalid/auth"), android.net.Uri.parse("https://example.invalid/token"));
            Object b = builder.getConstructor(config, String.class, String.class, uri).newInstance(endpoints, "invented-client", "code", android.net.Uri.parse("com.lge.lgthinq:/oauth2redirect"));
            builder.getMethod("setState", String.class).invoke(b, "invented-state");
            Object req = builder.getMethod("build").invoke(b);
            Class<?> manager = cl.loadClass("net.openid.appauth.AuthorizationManagementActivity");
            Object management = allocate(manager);
            for (Field f : manager.getDeclaredFields()) if (f.getType().getName().equals("net.openid.appauth.AuthorizationManagementRequest")) { f.setAccessible(true); f.set(management, req); }
            Method response = manager.getDeclaredMethod("y", uri); response.setAccessible(true);
            Object valid = response.invoke(management, android.net.Uri.parse("com.lge.lgthinq:/oauth2redirect?code=invented-code&state=invented-state"));
            Object wrong = response.invoke(management, android.net.Uri.parse("com.lge.lgthinq:/oauth2redirect?code=invented-code&state=wrong"));
            Class<?> authException = cl.loadClass("net.openid.appauth.AuthorizationException");
            check(authException.getMethod("fromIntent", android.content.Intent.class).invoke(null, valid) == null, "matching state");
            Class<?> authResponse = cl.loadClass("net.openid.appauth.AuthorizationResponse");
            Object accepted = authResponse.getMethod("fromIntent", android.content.Intent.class).invoke(null, valid);
            check(accepted != null && "invented-code".equals(authResponse.getField("authorizationCode").get(accepted)), "original response and authorization code preserved");
            check(authException.getMethod("fromIntent", android.content.Intent.class).invoke(null, wrong) != null, "mismatched state rejected by original AppAuth");
            Method cancel = manager.getDeclaredMethod("A"); cancel.setAccessible(true); cancel.invoke(management);
            Field resultCode = android.app.Activity.class.getDeclaredField("mResultCode"); resultCode.setAccessible(true);
            Field resultData = android.app.Activity.class.getDeclaredField("mResultData"); resultData.setAccessible(true);
            check(resultCode.getInt(management) == android.app.Activity.RESULT_CANCELED, "original AppAuth cancellation result");
            check(authException.getMethod("fromIntent", android.content.Intent.class).invoke(null, resultData.get(management)) != null, "cancellation retains AppAuth error");
            check(HostChromeBridge.handles("com.lgeha.nuts", "https://example.invalid/auth?redirect_uri=com.lge.lgthinq%3A%2Foauth2redirect"), "LG routing");
            check(!HostChromeBridge.handles("another.app", "https://example.invalid/auth?redirect_uri=com.lge.lgthinq%3A%2Foauth2redirect"), "other app unchanged");
            check(HostChromeBridge.sameReturn("com.lge.lgthinq:/oauth2redirect", "com.lge.lgthinq:/oauth2redirect?code=invented"), "callback path");
            check(!HostChromeBridge.sameReturn("com.lge.lgthinq:/oauth2redirect", "com.lge.lgthinq:/other?code=invented"), "wrong callback path");
            Class<?> session = Class.forName("com.macapk.loader.HostChromeBridge$Session");
            Constructor<?> sessionCtor = session.getDeclaredConstructor(String.class, SpecialAccessHandler.Cover.class); sessionCtor.setAccessible(true);
            int[] uncovers = {0}, abandons = {0};
            SpecialAccessHandler.Cover cover = new SpecialAccessHandler.Cover() {
                public void cover() {} public void uncover() { ++uncovers[0]; }
                public void abandon() { ++abandons[0]; }
            };
            Field pending = HostChromeBridge.class.getDeclaredField("pending"); pending.setAccessible(true);
            pending.set(null, sessionCtor.newInstance("com.lge.lgthinq:/oauth2redirect", cover));
            String callback = "com.lge.lgthinq:/oauth2redirect?code=invented-code&state=invented-state";
            check(!HostChromeBridge.isDuplicate(callback), "new callback");
            check(HostChromeBridge.acceptCallback("com.lge.lgthinq:/other?code=invented") == null, "unrelated callback leaves request pending");
            Runnable after = HostChromeBridge.acceptCallback(callback);
            check(after != null && uncovers[0] == 0, "callback must be delivered before uncovering");
            after.run();
            check(uncovers[0] == 0 && abandons[0] == 1 && HostChromeBridge.isDuplicate(callback),
                    "callback transfers restoration to activity stack; never resumes AppAuth before onNewIntent");
            check(HostChromeBridge.acceptCallback(callback) == null, "duplicate cannot complete twice");
            String logged = HostUrlIntake.redact("https://example.invalid/auth?state=invented-secret#token=invented-token");
            check(!logged.contains("secret") && !logged.contains("token"), "log redaction");
            System.out.println("PASS: actual LG browser selection, original Android certificate checks, actual AppAuth state validation, routing and log redaction");
        }
    }
}
