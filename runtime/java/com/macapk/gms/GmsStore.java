// Broker-worker credential state. Production app processes use ProtectedAccounts.
// Only the isolated worker receives an in-memory snapshot; it never reads or writes credentials on disk.
package com.macapk.gms;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.attribute.PosixFilePermission;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Properties;
import java.util.Set;

public final class GmsStore {

    private static final String K_ANDROID_ID     = "checkin.androidId";
    private static final String K_SECURITY_TOKEN = "checkin.securityToken";
    private static final String K_CHECKIN_MS     = "checkin.lastMs";
    private static final String K_CHECKIN_VER    = "checkin.deviceDataVersionInfo";
    /** `gcm.registered.<pkg>` -> first-registration timestamp. See hasEverRegistered. */
    private static final String K_REG_PREFIX     = "gcm.registered.";
    private static final String P_ACCOUNT        = "account.";       // account.<email>.masterToken
    private static final String P_TOKEN          = "token.";         // token.<email>.<scope>.value / .expiry

    private static final Object LOCK = new Object();
    private static Properties sProps;      // null until first load
    private static boolean sLoadFailed;
    private static boolean protectedWorker;

    static synchronized void beginProtectedWorker(Properties state) {
        synchronized (LOCK) {
            protectedWorker = true;
            sProps = new Properties();
            sProps.putAll(state);
            sLoadFailed = false;
        }
    }
    static Properties protectedWorkerSnapshot() {
        synchronized (LOCK) {
            if (!protectedWorker) throw new SecurityException("Account worker required");
            Properties copy = new Properties(); copy.putAll(props()); return copy;
        }
    }
    static boolean isProtectedWorker() { return protectedWorker; }

    private GmsStore() {}

    // ===================================================================
    // Location
    // ===================================================================

    /** The GMS state directory. Sibling of installed_apps.json on purpose: one
     *  place for "things the Mac.apk installation knows", so a user clearing
     *  Mac.apk's data clears the Google session too. */
    public static File dir() {
        String override = System.getenv("MACAPK_GMS_DIR");
        if (override != null && !override.isEmpty()) return new File(override);
        return new File(System.getProperty("user.home"),
                "Library/Application Support/Mac.apk/gms");
    }

    private static File file() { return new File(dir(), "gms_state.properties"); }

    // ===================================================================
    // Load / save
    // ===================================================================

    private static Properties props() {
        synchronized (LOCK) {
            if (!protectedWorker || sProps == null)
                throw new SecurityException("Credentials are owned by the protected account service");
            return sProps;
        }
    }

    private static void save() {
        if (!protectedWorker) throw new SecurityException("Account worker required");
        // The native service saves the worker snapshot to Keychain after success.
    }

    /** The name of a zero-byte marker that exists iff at least one account is
     *  signed in. */
    private static final String SENTINEL = "accounts.present";

    /**
     * Keep the {@code accounts.present} sentinel in step with {@link #hasAccount}.
     *
     * WHY A SEPARATE EMPTY FILE EXISTS. The launcher wants to show a "Sign in
     * with Google" nudge until an account is added, and hide it once one is. The
     * only truthful source for "is an account signed in" is this store -- but
     * the launcher must NOT read the credentials file (it holds live tokens),
     * and asking the runtime over `--gms accounts` on every launcher start pays a
     * whole JVM boot just to decorate a glyph. So the store drops a marker the
     * launcher can `stat` in microseconds: its mere EXISTENCE is the answer, it
     * carries no content, and it lives in the same 0700 directory, so it reveals
     * nothing a reader of that directory could not already learn.
     *
     * ⚠ IT MUST NOT BE A FILE-EXISTENCE HEURISTIC ON gms_state.properties. That
     * file is created by CHECKIN, which happens with zero accounts, so "the state
     * file exists" is true for a device that has never signed in -- exactly the
     * case the nudge is for. The sentinel is gated on hasAccount(), not on the
     * store file existing, so a checkin-only device correctly still shows it.
     *
     * Called from {@link #save()}, so it is reconciled after EVERY mutation and
     * cannot drift: a sign-in creates it, a sign-out that empties the store
     * removes it, and a checkin (no account) leaves it absent.
     */
    static void syncAccountSentinel() {
        File marker = new File(dir(), SENTINEL);
        try {
            boolean want = hasAccount();
            boolean have = marker.exists();
            if (want && !have) {
                File parent = marker.getParentFile();
                if (parent != null && !parent.isDirectory()) {
                    Files.createDirectories(parent.toPath());
                    chmod700(parent);
                }
                Files.createFile(marker.toPath());
            } else if (!want && have) {
                Files.deleteIfExists(marker.toPath());
            }
        } catch (Throwable ignored) {
            // A missing nudge is a cosmetic loss, never a functional one -- the
            // account still works, and the panel's own probe reports the truth.
        }
    }

    /** The absolute path of the sentinel, for the launcher to check. */
    public static File accountSentinelFile() { return new File(dir(), SENTINEL); }

    private static void chmod600(File f) {
        try {
            Set<PosixFilePermission> perms =
                EnumSet.of(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE);
            Files.setPosixFilePermissions(f.toPath(), perms);
        } catch (Throwable ignored) {}
    }

    private static void chmod700(File d) {
        try {
            Set<PosixFilePermission> perms = EnumSet.of(PosixFilePermission.OWNER_READ,
                    PosixFilePermission.OWNER_WRITE, PosixFilePermission.OWNER_EXECUTE);
            Files.setPosixFilePermissions(d.toPath(), perms);
        } catch (Throwable ignored) {}
    }

    // ===================================================================
    // Checkin identity
    // ===================================================================

    /** The device's checkin android_id, or 0 if this device has never checked
     *  in. 0 is a meaningful answer, not a failure: it is what a device reports
     *  before registration, and callers that need one must trigger a checkin
     *  rather than invent a value. */
    public static long androidId() {
        if (!protectedWorker) return 0; // Device registration is broker-owned.
        return parseLong(props().getProperty(K_ANDROID_ID), 0L);
    }

    public static long securityToken() {
        return parseLong(props().getProperty(K_SECURITY_TOKEN), 0L);
    }

    public static long lastCheckinMs() {
        return parseLong(props().getProperty(K_CHECKIN_MS), 0L);
    }

    public static String deviceDataVersionInfo() {
        return props().getProperty(K_CHECKIN_VER);
    }

    public static void setCheckin(long androidId, long securityToken, String versionInfo) {
        Properties p = props();
        synchronized (LOCK) {
            p.setProperty(K_ANDROID_ID, Long.toUnsignedString(androidId));
            p.setProperty(K_SECURITY_TOKEN, Long.toUnsignedString(securityToken));
            p.setProperty(K_CHECKIN_MS, Long.toString(System.currentTimeMillis()));
            if (versionInfo != null) p.setProperty(K_CHECKIN_VER, versionInfo);
        }
        save();
    }

    // ===================================================================
    // FCM registration record
    // ===================================================================

    /** "Has this package EVER obtained an FCM token from us?"
     *
     *  This exists so the MCS receive channel can start LAZILY without breaking
     *  correctness. An app registers once and then caches its token in its own
     *  storage; on every later launch it does NOT register again, but it still
     *  expects push to arrive. So "start the socket when someone registers" is
     *  only correct if we also remember who registered on a PREVIOUS run --
     *  otherwise a cached-token app silently never receives anything, which is
     *  the sort of bug that looks like a flaky network rather than a logic error.
     *
     *  Deliberately a package-keyed flag, not a stored token: we do not need the
     *  token (the app has it), and storing one would be a second copy to keep
     *  coherent with Google. */
    public static boolean hasEverRegistered(String pkg) {
        if (!protectedWorker) return false; // Protected push registration is not implemented.
        if (pkg == null || pkg.isEmpty()) return false;
        Properties p = props();
        synchronized (LOCK) {
            return p.getProperty(K_REG_PREFIX + pkg) != null;
        }
    }

    public static void markRegistered(String pkg) {
        if (pkg == null || pkg.isEmpty()) return;
        Properties p = props();
        synchronized (LOCK) {
            if (p.getProperty(K_REG_PREFIX + pkg) != null) return;   // no needless rewrite
            p.setProperty(K_REG_PREFIX + pkg, Long.toString(System.currentTimeMillis()));
        }
        save();
    }

    // ===================================================================
    // Accounts
    // ===================================================================

    /** Every signed-in Google account name (the email), in insertion-stable
     *  order. Empty when nobody has signed in -- which is exactly what a fresh
     *  device reports, so callers already handle it. */
    public static List<String> accountNames() {
        if (!protectedWorker) return ProtectedAccounts.accounts();
        List<String> out = new ArrayList<>();
        Properties p = props();
        for (String key : p.stringPropertyNames()) {
            if (key.startsWith(P_ACCOUNT) && key.endsWith(".masterToken")) {
                String name = key.substring(P_ACCOUNT.length(),
                        key.length() - ".masterToken".length());
                if (!name.isEmpty()) out.add(name);
            }
        }
        java.util.Collections.sort(out);
        return out;
    }

    /** Account-provider requests must distinguish an unreadable store from no accounts. */
    public static List<String> accountNamesOrThrow() {
        if (!protectedWorker) return ProtectedAccounts.accounts();
        synchronized (LOCK) {
            props();
            if (sLoadFailed) throw new IllegalStateException("Google account store could not be read");
            return accountNames();
        }
    }

    /** Account lists are shared across app processes. Observe Accounts-panel
     * changes instead of retaining the snapshot from this app's first lookup. */
    public static List<String> currentAccountNames() {
        if (!protectedWorker) return ProtectedAccounts.accounts();
        synchronized (LOCK) {
            reload();
            return accountNamesOrThrow();
        }
    }

    public static boolean hasAccount() { return !accountNames().isEmpty(); }

    /** The single account most callers want. AOSP's AccountManager has no
     *  concept of a "primary" account, so this is only a convenience for our own
     *  CLI and for services that must pick one; it deliberately returns the
     *  FIRST in sorted order rather than guessing at a preference. */
    public static String primaryAccount() {
        List<String> a = accountNames();
        return a.isEmpty() ? null : a.get(0);
    }

    public static String masterToken(String account) {
        if (!protectedWorker) throw new SecurityException("Master credentials cannot leave the account service");
        if (account == null) return null;
        return keychainAware(P_ACCOUNT + account + ".masterToken");
    }

    public static void putAccount(String account, String masterToken) {
        if (!protectedWorker) throw new SecurityException("Use protected Google sign-in to add an account");
        if (account == null || masterToken == null) return;
        putKeychainAware(P_ACCOUNT + account + ".masterToken", masterToken);
        save();
    }

    /** A non-secret per-account attribute (the `services=` list Google returns
     *  at sign-in, the display name, ...). Deliberately NOT keychain-routed:
     *  these are not credentials, and putting them behind an opt-in flag would
     *  make an account look half-present when the flag is off. */
    public static String accountData(String account, String key) {
        if (!protectedWorker) return ProtectedAccounts.accountData(account, key);
        if (account == null || key == null) return null;
        return props().getProperty(P_ACCOUNT + account + ".data." + key);
    }

    public static void putAccountData(String account, String key, String value) {
        if (!protectedWorker) { ProtectedAccounts.putAccountData(account, key, value); return; }
        if (account == null || key == null) return;
        synchronized (LOCK) {
            if (value == null) props().remove(P_ACCOUNT + account + ".data." + key);
            else               props().setProperty(P_ACCOUNT + account + ".data." + key, value);
        }
        save();
    }

    public static void removeAccount(String account) {
        if (!protectedWorker) throw new SecurityException("Remove accounts in Mac.apk Accounts");
        if (account == null) return;
        Properties p = props();
        synchronized (LOCK) {
            List<String> doomed = new ArrayList<>();
            for (String key : p.stringPropertyNames()) {
                if (key.startsWith(P_ACCOUNT + account + ".")
                 || key.startsWith(P_TOKEN + account + ".")) {
                    doomed.add(key);
                }
            }
            for (String key : doomed) {
                p.remove(key);
                keychainDelete(key);
            }
        }
        save();
    }

    // ===================================================================
    // Scoped auth tokens
    // ===================================================================

    /** A cached scoped token, or null if absent OR expired.
     *
     *  Expiry is enforced HERE rather than at the call site because every caller
     *  would otherwise have to remember to, and the failure mode of forgetting
     *  is the worst kind: a stale token produces an HTTP 401 from Google that
     *  reads to the caller like "not licensed" rather than "re-authenticate".
     *
     *  The 5-minute skew is the usual clock-drift guard: a token that expires in
     *  three minutes is treated as already gone, because the request it would be
     *  used for may not land inside that window. */
    public static String authToken(String account, String scope) {
        if (!protectedWorker) return ProtectedAccounts.cachedToken(account, scope);
        if (account == null || scope == null) return null;
        String base = P_TOKEN + account + "." + scope;
        String value = keychainAware(base + ".value");
        if (value == null || value.isEmpty()) return null;
        long expiry = parseLong(props().getProperty(base + ".expiry"), 0L);
        if (expiry > 0 && System.currentTimeMillis() > expiry - 300_000L) {
            return null;    // expired or about to be
        }
        return value;
    }

    /** @param expirySeconds seconds-from-now, as Google's /auth reports it; <= 0
     *                       means the server did not say, and we cache without an
     *                       expiry rather than inventing one. */
    public static void putAuthToken(String account, String scope, String token, long expirySeconds) {
        if (!protectedWorker) throw new SecurityException("Apps cannot write the shared credential store");
        if (account == null || scope == null || token == null) return;
        String base = P_TOKEN + account + "." + scope;
        putKeychainAware(base + ".value", token);
        synchronized (LOCK) {
            if (expirySeconds > 0) {
                props().setProperty(base + ".expiry",
                        Long.toString(System.currentTimeMillis() + expirySeconds * 1000L));
            } else {
                props().remove(base + ".expiry");
            }
        }
        save();
    }

    /** Every scope we hold a token for on this account. Needed because AOSP's
     *  invalidateAuthToken identifies a token by its VALUE, not by its scope, so
     *  the caller has to search. */
    public static java.util.List<String> scopesFor(String account) {
        if (!protectedWorker) return java.util.Collections.emptyList();
        java.util.List<String> out = new ArrayList<>();
        if (account == null) return out;
        String prefix = P_TOKEN + account + ".";
        for (String key : props().stringPropertyNames()) {
            if (key.startsWith(prefix) && key.endsWith(".value")) {
                out.add(key.substring(prefix.length(), key.length() - ".value".length()));
            }
        }
        return out;
    }

    /** The cached token WITHOUT the expiry check. Only for identifying a token
     *  by value during invalidation -- an expired token still has to be found
     *  and removed, and {@link #authToken} would hide it. */
    public static String authTokenRaw(String account, String scope) {
        if (!protectedWorker) return ProtectedAccounts.cachedToken(account, scope);
        if (account == null || scope == null) return null;
        return keychainAware(P_TOKEN + account + "." + scope + ".value");
    }

    /** AOSP AccountManager.invalidateAuthToken semantics: drop the cached copy so
     *  the next request re-fetches. Does NOT tell Google anything -- neither does
     *  a device. */
    public static void invalidateAuthToken(String account, String scope) {
        if (!protectedWorker) { ProtectedAccounts.invalidate(account, scope); return; }
        if (account == null || scope == null) return;
        String base = P_TOKEN + account + "." + scope;
        synchronized (LOCK) {
            props().remove(base + ".value");
            props().remove(base + ".expiry");
        }
        keychainDelete(base + ".value");
        save();
    }

    /** Drop every cached scoped token for an account, keeping the master token.
     *  Used when Google rejects a token for a reason that invalidates the whole
     *  cache (a password change, a revoked app grant). */
    public static void invalidateAllTokens(String account) {
        if (!protectedWorker) { ProtectedAccounts.invalidate(account, "*"); return; }
        if (account == null) return;
        Properties p = props();
        synchronized (LOCK) {
            List<String> doomed = new ArrayList<>();
            for (String key : p.stringPropertyNames()) {
                if (key.startsWith(P_TOKEN + account + ".")) doomed.add(key);
            }
            for (String key : doomed) { p.remove(key); keychainDelete(key); }
        }
        save();
    }

    // ===================================================================
    // Keychain (opt-in; see the file header for why it is not the default)
    // ===================================================================

    private static String keychainAware(String key) { return props().getProperty(key); }
    private static void putKeychainAware(String key, String value) {
        synchronized (LOCK) { props().setProperty(key, value); }
    }
    private static void keychainDelete(String key) { props().remove(key); }

    private static long parseLong(String s, long def) {
        if (s == null || s.isEmpty()) return def;
        try { return Long.parseUnsignedLong(s.trim()); } catch (NumberFormatException e) { return def; }
    }

    /** Forget everything cached in memory so the next read re-reads the file.
     *  The CLI needs this because it mutates the store in one JVM and a second
     *  process must see it; a long-lived app process never calls it. */
    public static void reload() {
        synchronized (LOCK) { if (!protectedWorker) { sProps = null; sLoadFailed = false; } }
    }

    private static void warn(String msg) {
        try { com.macapk.loader.NativeLog.w("Mac.apk.GMS", "GmsStore: " + msg); }
        catch (Throwable t) { System.err.println("[GmsStore] " + msg); }
    }
}
