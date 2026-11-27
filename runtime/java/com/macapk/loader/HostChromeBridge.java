package com.macapk.loader;

import android.content.Intent;
import java.io.File;
import java.net.URI;
import java.lang.reflect.InvocationTargetException;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.function.Supplier;

/** LG's Android browser matcher needs an explicit adapter for a Mac browser.
 * This never supplies an Android Chrome package or Google Android certificate.
 * Only LG WelcomeActivity call sites are adapted; the original matcher runs
 * first and remains authoritative for actual Android browsers. */
public final class HostChromeBridge {
    static final String OWNER = "com.lgeha.nuts";
    static final String SCHEME = "com.lge.lgthinq";
    private static final String TAG = "Mac.apk.Chrome";
    private static Session pending;
    private static final Set<String> received = new LinkedHashSet<>();
    private static String cachedPath;
    private static long checkedAt;

    private HostChromeBridge() {}

    public static boolean matches(Object matcher, Object descriptor) {
        return matches(matcher, descriptor, HostChromeBridge::verifiedPath);
    }

    static boolean matches(Object matcher, Object descriptor, Supplier<String> verified) {
        if (matcher == null || descriptor == null) return false;
        try {
            Class<?> type = matcher.getClass();
            if (!"net.openid.appauth.browser.VersionedBrowserMatcher".equals(type.getName())
                    || !"net.openid.appauth.browser.BrowserDescriptor".equals(descriptor.getClass().getName()))
                return false;
            boolean original = (Boolean)type.getMethod("matches", descriptor.getClass()).invoke(matcher, descriptor);
            if (original) return true;
            if (matcher != type.getField("CHROME_BROWSER").get(null)) return false;
            if (!MacApkPackageManager.MACAPK_HOST_PACKAGE.equals(
                    descriptor.getClass().getField("packageName").get(descriptor))) return false;
            if (!Boolean.FALSE.equals(descriptor.getClass().getField("useCustomTab").get(descriptor))) return false;
            String path = verified.get();
            return path != null && !path.isEmpty();
        } catch (InvocationTargetException e) {
            Throwable cause = e.getCause();
            if (cause instanceof RuntimeException r) throw r;
            if (cause instanceof Error error) throw error;
            return false;
        } catch (ReflectiveOperationException e) {
            NativeLog.w(TAG, "Browser adapter unavailable: " + e.getClass().getSimpleName());
            return false;
        }
    }

    private static synchronized String verifiedPath() {
        long now = System.nanoTime();
        if (checkedAt == 0 || now - checkedAt > 30_000_000_000L) {
            try { cachedPath = NativeCocoa.verifiedChromePath(); }
            catch (LinkageError e) { cachedPath = null; }
            checkedAt = now;
        }
        return cachedPath;
    }

    static boolean handles(String owner, String url) {
        if (!OWNER.equals(owner)) return false;
        try {
            URI request = new URI(url);
            String redirect = AppLinks.redirectUriOf(url);
            return "https".equals(request.getScheme()) && request.getHost() != null
                    && redirect != null && SCHEME.equals(new URI(redirect).getScheme());
        } catch (Exception e) { return false; }
    }

    /** Called only after ActivityHost's user-input and external-URL gates. */
    static boolean start(String url) {
        android.app.Application app = android.app.ActivityThread.currentApplication();
        if (app == null || !handles(app.getPackageName(), url)) return false;
        String redirect = AppLinks.redirectUriOf(url);
        File bundle = HostUrlIntake.chromeCallbackBundle(redirect);
        if (bundle == null) {
            showFailure("LG sign-in cannot return to this app. Please reopen LG ThinQ and try again.");
            return true; // handled failure: never fall through to an embedded browser
        }
        final Session session;
        synchronized (HostChromeBridge.class) {
            if (pending != null) { showFailure("A Chrome sign-in is already in progress."); return true; }
            session = new Session(redirect, ActivityHost.hostCover(true));
            pending = session;
        }
        session.cover.cover();
        Thread worker = new Thread(() -> {
            try {
                // Cache is only for UI discovery. The native opener validates again.
                String path = NativeCocoa.verifiedChromePath();
                if (path == null) { fail(session, "A verified installation of Google Chrome is required for LG sign-in."); return; }
                int status = NativeCocoa.openVerifiedChrome(url, path, bundle.getPath());
                if (status != 1) {
                    NativeLog.w(TAG, "Chrome sign-in handoff failed (status " + status + ")");
                    fail(session, "Could not open LG sign-in in Chrome. Please try again."); return;
                }
                NativeLog.i(TAG, "LG sign-in opened in verified Mac Chrome; awaiting return");
                boolean sawInactive = false;
                long deadline = System.nanoTime() + 600_000_000_000L;
                while (isPending(session) && System.nanoTime() < deadline) {
                    boolean active = NativeCocoa.hostChromeAppActive();
                    if (!active) sawInactive = true;
                    if (active && sawInactive) {
                        // Apple Events and the stub doorbell can trail activation.
                        Thread.sleep(1000);
                        ActivityHost.macapkPostOnOwner(() -> {
                            HostUrlIntake.drainNow();
                            if (complete(session)) session.cover.uncover();
                        });
                        return;
                    }
                    Thread.sleep(200);
                }
                if (isPending(session)) fail(session, "LG sign-in timed out. Please try again.");
            } catch (Throwable e) {
                NativeLog.w(TAG, "Chrome handoff unavailable: " + e.getClass().getSimpleName());
                fail(session, "Could not open LG sign-in in Chrome. Please try again.");
            }
        }, "macapk-lg-chrome");
        worker.setDaemon(true);
        worker.start();
        return true;
    }

    private static synchronized boolean isPending(Session s) { return pending == s; }
    private static synchronized boolean complete(Session s) {
        if (pending != s) return false;
        pending = null; return true;
    }
    private static void fail(Session session, String message) {
        if (!complete(session)) return;
        session.cover.uncover();
        showFailure(message);
    }
    private static void showFailure(String message) {
        ActivityHost.macapkPostOnOwner(() -> {
            android.app.Activity a = ActivityHost.peek();
            if (a != null && !a.isFinishing()) new android.app.AlertDialog.Builder(a)
                    .setTitle("LG sign-in").setMessage(message).setPositiveButton("OK", null).show();
        });
    }
    static boolean sameReturn(String expected, String actual) {
        try {
            URI a = new URI(expected), b = new URI(actual);
            return SCHEME.equals(b.getScheme()) && java.util.Objects.equals(a.getRawAuthority(), b.getRawAuthority())
                    && java.util.Objects.equals(a.getRawPath(), b.getRawPath());
        } catch (Exception e) { return false; }
    }
    private static String fingerprint(String url) {
        try { return java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256")
                    .digest(url.getBytes(java.nio.charset.StandardCharsets.UTF_8))); }
        catch (Exception e) { return null; }
    }
    static synchronized boolean isDuplicate(String url) {
        return url != null && received.contains(fingerprint(url));
    }
    /** Delivery stays on HostUrlIntake's original path. The receiver starts the
     * original singleTask management activity. Its stack transition must own
     * restoration: an independent uncover could resume it before onNewIntent
     * and AppAuth would interpret that early resume as cancellation. */
    static synchronized Runnable acceptCallback(String url) {
        Session s = pending;
        if (s == null || !sameReturn(s.redirect, url)) return null;
        pending = null;
        String hash = fingerprint(url);
        if (hash != null) received.add(hash);
        if (received.size() > 16) received.remove(received.iterator().next());
        return s.cover::abandon;
    }
    private static final class Session {
        final String redirect;
        final SpecialAccessHandler.Cover cover;
        Session(String redirect, SpecialAccessHandler.Cover cover) { this.redirect=redirect; this.cover=cover; }
    }
}
