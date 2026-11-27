import android.app.ActivityManager;
import android.content.pm.ConfigurationInfo;
import android.content.pm.FeatureInfo;
import com.macapk.loader.MacApkPackageManager;
import java.lang.reflect.Method;
import java.util.*;

public final class SelfCheck {
    public static void main(String[] args) throws Exception {
        ConfigurationInfo ci = new ActivityManager().getDeviceConfigurationInfo();
        assert ci.reqGlEsVersion == 0x00030001 : "Expected GLES 3.1, got 0x" + Integer.toHexString(ci.reqGlEsVersion);
        assert ci.reqTouchScreen == 3 : "Expected TOUCHSCREEN_FINGER=3, got " + ci.reqTouchScreen;

        MacApkPackageManager pm = new MacApkPackageManager("com.android.vending");
        List<String> required = List.of(
                "android.hardware.camera",
                "android.hardware.camera.front",
                "android.hardware.camera.any",
                "android.hardware.location",
                "android.hardware.bluetooth",
                "android.hardware.bluetooth_le",
                "android.hardware.fingerprint",
                "android.hardware.wifi",
                "android.hardware.touchscreen",
                "android.hardware.faketouch"
        );
        Set<String> listed = new HashSet<>();
        int gles = 0;
        for (FeatureInfo fi : pm.getSystemAvailableFeatures()) {
            if (fi.name == null) gles = fi.reqGlEsVersion;
            else listed.add(fi.name);
        }
        assert gles == 0x00030001 : "Expected FeatureInfo GLES 3.1, got 0x" + Integer.toHexString(gles);
        for (String feat : required) {
            assert pm.hasSystemFeature(feat) : "hasSystemFeature false for " + feat;
            assert !pm.hasSystemFeature(feat, 1) : "hasSystemFeature(v=1) should be false for " + feat;
            assert listed.contains(feat) : "getSystemAvailableFeatures missing " + feat;
        }

        Class<?> systemClient = Class.forName("com.macapk.loader.SystemClient");
        Method apkOf = systemClient.getDeclaredMethod("apkOf", String.class);
        apkOf.setAccessible(true);
        String authApk = (String) apkOf.invoke(null, "com.google.android.apps.authenticator2");
        assert authApk != null && authApk.endsWith("/base.apk") : "Expected Authenticator base.apk, got " + authApk;
        assert apkOf.invoke(null, "com.nonexistent.pkg") == null : "Expected null for unknown pkg";
        System.out.println("PASS: SelfCheck verified GLES=0x" + Integer.toHexString(ci.reqGlEsVersion)
                + " features=" + listed.size() + " authApk=" + authApk);
    }
}
