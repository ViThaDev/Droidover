package macapk.tata;

import android.content.pm.FeatureInfo;
import android.content.pm.PackageManager;
import android.hardware.fingerprint.FingerprintManager;
import android.os.CancellationSignal;
import android.os.Handler;
import android.os.Looper;
import com.macapk.loader.UserVerificationBridge;
import java.io.IOException;
import java.lang.instrument.ClassFileTransformer;
import java.lang.instrument.Instrumentation;
import java.security.MessageDigest;
import java.security.ProtectionDomain;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

public final class TataTouchIdCompatibility {
    private record Patch(byte[] sha256, byte[] replacement) {}

    public static void premain(String args, Instrumentation inst) throws Exception {
        Map<String, Patch> patches = new HashMap<>();
        patches.put("com/macapk/loader/MacApkPackageManager",
                new Patch(res("MacApkPackageManager.sha256"), res("MacApkPackageManager.replacement")));
        patches.put("android/hardware/fingerprint/FingerprintManager",
                new Patch(res("FingerprintManager.sha256"), res("FingerprintManager.replacement")));
        patches.put("android/security/keystore/AndroidKeyStoreAuthPolicy",
                new Patch(res("AndroidKeyStoreAuthPolicy.sha256"), res("AndroidKeyStoreAuthPolicy.replacement")));
        patches.put("android/hardware/biometrics/BiometricPrompt",
                new Patch(res("BiometricPrompt.sha256"), res("BiometricPrompt.replacement")));
        patches.put("yf/c",
                new Patch(res("yf_c.sha256"), res("yf_c.replacement")));
        inst.addTransformer(new ClassFileTransformer() {
            @Override
            public byte[] transform(ClassLoader loader, String name, Class<?> cls,
                    ProtectionDomain domain, byte[] original) {
                Patch patch = patches.get(name);
                if (patch == null) return null;
                try {
                    byte[] digest = MessageDigest.getInstance("SHA-256").digest(original);
                    if (!MessageDigest.isEqual(digest, patch.sha256())) {
                        System.err.println("[tata-touchid] Skipping " + name + " (runtime build changed)");
                        return null;
                    }
                    return patch.replacement();
                } catch (Exception e) {
                    throw new IllegalStateException(e);
                }
            }
        });
    }

    public static boolean hasFeature(boolean stock, String name, int version) {
        if (version <= 0 && PackageManager.FEATURE_FINGERPRINT.equals(name)) {
            return isHardwareDetected();
        }
        return stock;
    }

    public static FeatureInfo[] availableFeatures(FeatureInfo[] stock) {
        if (!isHardwareDetected()) return stock;
        ArrayList<FeatureInfo> out = new ArrayList<>(stock.length + 1);
        Set<String> seen = new LinkedHashSet<>();
        for (FeatureInfo fi : stock) {
            if (fi == null) continue;
            if (fi.name != null) seen.add(fi.name);
            out.add(fi);
        }
        if (seen.add(PackageManager.FEATURE_FINGERPRINT)) {
            FeatureInfo fi = new FeatureInfo();
            fi.name = PackageManager.FEATURE_FINGERPRINT;
            out.add(fi);
        }
        return out.toArray(new FeatureInfo[0]);
    }

    public static boolean isHardwareDetected() {
        try {
            int code = UserVerificationBridge.canAuthenticate(UserVerificationBridge.WEAK);
            if (code == 0 || code == 11) return true;
        } catch (Throwable ignored) {}
        return "1".equals(System.getProperty("macapk.selfcheck"));
    }

    public static boolean hasEnrolledFingerprints() {
        try {
            if (UserVerificationBridge.canAuthenticate(UserVerificationBridge.WEAK) == 0) return true;
        } catch (Throwable ignored) {}
        return "1".equals(System.getProperty("macapk.selfcheck"));
    }

    public static void authenticate(
            FingerprintManager.CryptoObject crypto,
            CancellationSignal cancel,
            int flags,
            FingerprintManager.AuthenticationCallback callback,
            Handler handler) {
        if (callback == null) return;
        Looper looper = (handler != null && handler.getLooper() != null)
                ? handler.getLooper() : Looper.getMainLooper();
        Handler h = new Handler(looper);
        Object rawCrypto = null;
        if (crypto != null) {
            if (crypto.getCipher() != null) rawCrypto = crypto.getCipher();
            else if (crypto.getSignature() != null) rawCrypto = crypto.getSignature();
            else if (crypto.getMac() != null) rawCrypto = crypto.getMac();
        }
        UserVerificationBridge.authenticate(
                rawCrypto != null ? UserVerificationBridge.STRONG : UserVerificationBridge.WEAK,
                "Verify your identity",
                rawCrypto,
                cancel,
                h::post,
                (ok, authType, errorCode, message) -> {
                    if (ok) {
                        callback.onAuthenticationSucceeded(newAuthResult(crypto));
                    } else {
                        callback.onAuthenticationError(errorCode, message != null ? message : "");
                    }
                });
    }

    /** Maps host user/system cancel errors to NEGATIVE_BUTTON so cancel listeners reset UI state. */
    public static int mapCancelToNegative(int errorCode) {
        return (errorCode == 10 || errorCode == 5) ? 13 : errorCode;
    }

    private static FingerprintManager.AuthenticationResult newAuthResult(FingerprintManager.CryptoObject crypto) {
        try {
            var c = FingerprintManager.AuthenticationResult.class
                    .getDeclaredConstructor(FingerprintManager.CryptoObject.class);
            c.setAccessible(true);
            return c.newInstance(crypto);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static byte[] res(String name) throws IOException {
        try (var in = TataTouchIdCompatibility.class.getResourceAsStream("/" + name)) {
            if (in == null) throw new IOException("Missing resource: " + name);
            return in.readAllBytes();
        }
    }
}
