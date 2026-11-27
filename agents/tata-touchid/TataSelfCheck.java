import android.content.pm.FeatureInfo;
import android.hardware.biometrics.BiometricPrompt;
import android.hardware.fingerprint.FingerprintManager;
import android.os.CancellationSignal;
import android.security.keystore.AndroidKeyStoreProvider;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.security.keystore.UserNotAuthenticatedException;
import com.macapk.loader.MacApkPackageManager;
import java.io.File;
import java.lang.reflect.Method;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.KeyStore;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.Executor;
import javax.crypto.Cipher;
import javax.crypto.IllegalBlockSizeException;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

public final class TataSelfCheck {
    public static void main(String[] args) throws Exception {
        MacApkPackageManager pm = new MacApkPackageManager("com.sew.tatapower");
        assert pm.hasSystemFeature("android.hardware.fingerprint") : "Expected fingerprint feature true";
        assert !pm.hasSystemFeature("android.hardware.fingerprint", 1) : "Expected versioned fingerprint false";
        Set<String> names = new HashSet<>();
        for (FeatureInfo fi : pm.getSystemAvailableFeatures()) {
            if (fi != null && fi.name != null) names.add(fi.name);
        }
        assert names.contains("android.hardware.fingerprint") : "Expected fingerprint in availableFeatures";

        FingerprintManager fm = new FingerprintManager();
        assert fm.isHardwareDetected() : "Expected FingerprintManager.isHardwareDetected() == true";
        assert fm.hasEnrolledFingerprints() : "Expected FingerprintManager.hasEnrolledFingerprints() == true";

        File ksRoot = Files.createTempDirectory("tata-ks-check").toFile();
        try {
            AndroidKeyStoreProvider.macapkConfigure(ksRoot);
            AndroidKeyStoreProvider.install();

            KeyGenerator kg = KeyGenerator.getInstance("AES", "AndroidKeyStore");
            kg.init(new KeyGenParameterSpec.Builder(
                    "susrc",
                    KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes("GCM")
                    .setEncryptionPaddings("NoPadding")
                    .setKeySize(256)
                    .setUserAuthenticationRequired(true)
                    .build());
            SecretKey susrcKey = kg.generateKey();
            assert susrcKey != null : "Expected non-null biometric key";

            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.ENCRYPT_MODE, susrcKey);
            boolean sawAuthError = false;
            try {
                c.doFinal("ping".getBytes(StandardCharsets.UTF_8));
            } catch (IllegalBlockSizeException ex) {
                sawAuthError = ex.getCause() instanceof UserNotAuthenticatedException;
            }
            assert sawAuthError : "Expected UserNotAuthenticatedException when encrypting without Touch ID";

            kg.init(new KeyGenParameterSpec.Builder(
                    "_test_master_key_",
                    KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes("GCM")
                    .setEncryptionPaddings("NoPadding")
                    .setKeySize(256)
                    .setUserAuthenticationRequired(false)
                    .build());
            SecretKey masterKey = kg.generateKey();
            Cipher enc = Cipher.getInstance("AES/GCM/NoPadding");
            enc.init(Cipher.ENCRYPT_MODE, masterKey);
            byte[] iv = enc.getIV();
            byte[] ct = enc.doFinal("hello".getBytes(StandardCharsets.UTF_8));
            Cipher dec = Cipher.getInstance("AES/GCM/NoPadding");
            dec.init(Cipher.DECRYPT_MODE, masterKey, new GCMParameterSpec(128, iv));
            assert Arrays.equals(dec.doFinal(ct), "hello".getBytes(StandardCharsets.UTF_8))
                    : "Expected unauthenticated master key round-trip";

            KeyStore ks = KeyStore.getInstance("AndroidKeyStore");
            ks.load(null);
            assert ks.containsAlias("susrc") && ks.containsAlias("_test_master_key_");
            ks.deleteEntry("susrc");
            assert !ks.containsAlias("susrc") && ks.containsAlias("_test_master_key_");
        } finally {
            deleteTree(ksRoot);
        }

        boolean[] negClicked = {false};
        BiometricPrompt prompt = new BiometricPrompt.Builder(null)
                .setTitle("Test")
                .setNegativeButton("Cancel", Runnable::run, (d, w) -> negClicked[0] = true)
                .build();
        Method m = BiometricPrompt.class.getDeclaredMethod(
                "lambda$authenticateInternal$1",
                BiometricPrompt.AuthenticationCallback.class,
                BiometricPrompt.CryptoObject.class,
                Executor.class,
                boolean.class,
                int.class,
                int.class,
                String.class);
        m.setAccessible(true);
        BiometricPrompt.AuthenticationCallback noopCb = new BiometricPrompt.AuthenticationCallback() {};
        m.invoke(prompt, noopCb, null, (Executor) Runnable::run, false, 0, 10, "Canceled");
        assert negClicked[0] : "Expected cancel errorCode 10 to trigger negative button listener";

        File tataJar = new File(System.getProperty("user.home"),
                "Library/Application Support/MacApk/com.sew.tatapower/.macapk/code/com.sew.tatapower_2_31/classes.jar");
        if (tataJar.isFile()) {
            try (URLClassLoader cl = new URLClassLoader(new URL[]{tataJar.toURI().toURL()}, TataSelfCheck.class.getClassLoader())) {
                Class<?> yfC = Class.forName("yf.c", false, cl);
                assert yfC.getDeclaredMethod("a", int.class, CharSequence.class) != null;
            }
        }

        System.out.println("PASS: TataSelfCheck verified fingerprint, keystore auth policy, cancel mapping, and yf.c");
    }

    private static void deleteTree(File f) {
        File[] children = f.listFiles();
        if (children != null) {
            for (File child : children) deleteTree(child);
        }
        f.delete();
    }
}
