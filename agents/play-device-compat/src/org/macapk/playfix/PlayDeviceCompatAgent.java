package org.macapk.playfix;

import android.content.pm.ConfigurationInfo;
import android.content.pm.FeatureInfo;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.content.res.Resources;
import com.macapk.loader.CameraBridge;
import com.macapk.loader.LocationBridge;
import com.macapk.loader.SharedStorage;
import java.io.File;
import java.io.IOException;
import java.lang.instrument.ClassFileTransformer;
import java.lang.instrument.Instrumentation;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.security.ProtectionDomain;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class PlayDeviceCompatAgent {
    private static final String FEATURE_BLUETOOTH = "android.hardware.bluetooth";
    private static final String FEATURE_BLUETOOTH_LE = "android.hardware.bluetooth_le";
    private static final Pattern PKG_FIELD = Pattern.compile("\"package\"\\s*:\\s*\"([^\"]+)\"");
    private static final Pattern APK_FIELD = Pattern.compile("\"apkPath\"\\s*:\\s*\"([^\"]+)\"");
    private static volatile Boolean sHostBluetooth;
    private static volatile Boolean sHostFingerprint;
    private static volatile boolean sLogged;

    private record Patch(byte[] sha256, byte[] replacement) {}

    public static void premain(String args, Instrumentation inst) throws Exception {
        Map<String, Patch> patches = new HashMap<>();
        patches.put("android/app/ActivityManager",
                new Patch(res("ActivityManager.sha256"), res("ActivityManager.replacement")));
        patches.put("com/macapk/loader/MacApkPackageManager",
                new Patch(res("MacApkPackageManager.sha256"), res("MacApkPackageManager.replacement")));
        patches.put("com/macapk/loader/SystemClient",
                new Patch(res("SystemClient.sha256"), res("SystemClient.replacement")));
        inst.addTransformer(new ClassFileTransformer() {
            @Override
            public byte[] transform(ClassLoader loader, String name, Class<?> cls,
                    ProtectionDomain domain, byte[] original) {
                Patch patch = patches.get(name);
                if (patch == null) return null;
                try {
                    byte[] digest = MessageDigest.getInstance("SHA-256").digest(original);
                    if (!MessageDigest.isEqual(digest, patch.sha256())) {
                        System.err.println("[play-device-compat] Skipping " + name + " (runtime build changed)");
                        return null;
                    }
                    return patch.replacement();
                } catch (Exception e) {
                    throw new IllegalStateException(e);
                }
            }
        });
    }

    public static ConfigurationInfo deviceConfig(ConfigurationInfo info) {
        if (info == null) info = new ConfigurationInfo();
        try {
            Configuration c = Resources.getSystem().getConfiguration();
            info.reqTouchScreen = c.touchscreen != 0 ? c.touchscreen : Configuration.TOUCHSCREEN_FINGER;
            info.reqKeyboardType = c.keyboard != 0 ? c.keyboard : Configuration.KEYBOARD_NOKEYS;
            info.reqNavigation = c.navigation != 0 ? c.navigation : Configuration.NAVIGATION_NONAV;
            if (c.keyboard != Configuration.KEYBOARD_UNDEFINED && c.keyboard != Configuration.KEYBOARD_NOKEYS) {
                info.reqInputFeatures |= ConfigurationInfo.INPUT_FEATURE_HARD_KEYBOARD;
            }
            if (c.navigation == Configuration.NAVIGATION_DPAD || c.navigation == Configuration.NAVIGATION_TRACKBALL) {
                info.reqInputFeatures |= ConfigurationInfo.INPUT_FEATURE_FIVE_WAY_NAV;
            }
        } catch (Throwable ignored) {
            info.reqTouchScreen = Configuration.TOUCHSCREEN_FINGER;
            info.reqKeyboardType = Configuration.KEYBOARD_NOKEYS;
            info.reqNavigation = Configuration.NAVIGATION_NONAV;
        }
        info.reqGlEsVersion = 0x00030001;
        return info;
    }

    public static boolean hasFeature(boolean stock, String name, int version) {
        if (name == null || version > 0) return stock;
        return switch (name) {
            case PackageManager.FEATURE_CAMERA,
                 PackageManager.FEATURE_CAMERA_FRONT,
                 PackageManager.FEATURE_CAMERA_ANY -> hasCamera();
            case PackageManager.FEATURE_LOCATION -> hasLocation();
            case FEATURE_BLUETOOTH, FEATURE_BLUETOOTH_LE -> hasBluetooth();
            case PackageManager.FEATURE_FINGERPRINT -> hasFingerprint();
            default -> stock;
        };
    }

    public static FeatureInfo[] availableFeatures(FeatureInfo[] stock) {
        ArrayList<FeatureInfo> out = new ArrayList<>(stock.length + 5);
        Set<String> seen = new LinkedHashSet<>();
        FeatureInfo glEntry = null;
        for (FeatureInfo fi : stock) {
            if (fi == null) continue;
            if (fi.name == null) {
                fi.reqGlEsVersion = 0x00030001;
                glEntry = fi;
                continue;
            }
            seen.add(fi.name);
            out.add(fi);
        }
        if (hasCamera()) {
            addIfAbsent(out, seen, PackageManager.FEATURE_CAMERA);
            addIfAbsent(out, seen, PackageManager.FEATURE_CAMERA_FRONT);
            addIfAbsent(out, seen, PackageManager.FEATURE_CAMERA_ANY);
        }
        if (hasLocation()) {
            addIfAbsent(out, seen, PackageManager.FEATURE_LOCATION);
        }
        if (hasBluetooth()) {
            addIfAbsent(out, seen, FEATURE_BLUETOOTH);
            addIfAbsent(out, seen, FEATURE_BLUETOOTH_LE);
        }
        if (hasFingerprint()) {
            addIfAbsent(out, seen, PackageManager.FEATURE_FINGERPRINT);
        }
        if (glEntry == null) {
            glEntry = new FeatureInfo();
            glEntry.reqGlEsVersion = 0x00030001;
        }
        out.add(glEntry);
        if (!sLogged) {
            sLogged = true;
            System.err.println("[play-device-compat] features=" + seen + " gles=0x" + Integer.toHexString(glEntry.reqGlEsVersion));
        }
        return out.toArray(new FeatureInfo[0]);
    }

    /** Fallback when SystemServer booted before Play Store installed a new package. */
    @SuppressWarnings("unchecked")
    public static String resolveApkOf(String stock, String pkg) {
        if (stock != null || pkg == null || pkg.isEmpty()) return stock;
        try {
            Class<?> sc = Class.forName("com.macapk.loader.SystemClient");
            Field selfField = sc.getDeclaredField("sPackage");
            selfField.setAccessible(true);
            if (pkg.equals(selfField.get(null))) return null;

            Field knownField = sc.getDeclaredField("sKnown");
            knownField.setAccessible(true);
            Map<String, String> known = (Map<String, String>) knownField.get(null);
            // Never retain negative "" cache entries for newly installed packages.
            known.remove(pkg, "");

            String found = findInstalledApkPath(pkg);
            if (found != null) {
                known.put(pkg, found);
                return found;
            }
        } catch (Throwable ignored) {}
        return null;
    }

    static String findInstalledApkPath(String pkg) {
        try {
            File json = new File(SharedStorage.hostHome(), "Library/Application Support/Mac.apk/installed_apps.json");
            if (!json.isFile()) return null;
            String text = Files.readString(json.toPath(), StandardCharsets.UTF_8);
            int appsIdx = text.indexOf("\"apps\"");
            if (appsIdx < 0) return null;
            int arrStart = text.indexOf('[', appsIdx);
            if (arrStart < 0) return null;
            boolean inStr = false, esc = false;
            int depth = 0, objStart = -1;
            for (int i = arrStart + 1; i < text.length(); i++) {
                char c = text.charAt(i);
                if (esc) { esc = false; continue; }
                if (inStr) {
                    if (c == '\\') esc = true;
                    else if (c == '"') inStr = false;
                    continue;
                }
                if (c == '"') { inStr = true; continue; }
                if (c == '{') {
                    if (depth == 0) objStart = i;
                    depth++;
                } else if (c == '}') {
                    depth--;
                    if (depth == 0 && objStart >= 0) {
                        String block = text.substring(objStart, i + 1);
                        Matcher pm = PKG_FIELD.matcher(block);
                        if (pm.find() && pkg.equals(pm.group(1))) {
                            Matcher am = APK_FIELD.matcher(block);
                            if (am.find()) {
                                String apk = am.group(1).replace("\\/", "/");
                                if (new File(apk).isFile()) return apk;
                            }
                        }
                        objStart = -1;
                    }
                } else if (c == ']' && depth == 0) {
                    break;
                }
            }
        } catch (Throwable ignored) {}
        return null;
    }

    private static void addIfAbsent(ArrayList<FeatureInfo> out, Set<String> seen, String name) {
        if (seen.add(name)) {
            FeatureInfo fi = new FeatureInfo();
            fi.name = name;
            out.add(fi);
        }
    }

    private static boolean hasCamera() {
        try {
            if (CameraBridge.isAvailable()) return CameraBridge.getDeviceCount() > 0;
        } catch (Throwable ignored) {}
        return "1".equals(System.getProperty("macapk.selfcheck"));
    }

    private static boolean hasLocation() {
        try {
            if (LocationBridge.available()) return true;
        } catch (Throwable ignored) {}
        return new File("/Applications/Mac.apk.app/Contents/Helpers/Mac.apk Location.app/Contents/MacOS/macapk-location").isFile();
    }

    static boolean hasBluetooth() {
        Boolean cached = sHostBluetooth;
        if (cached != null) return cached;
        boolean found = runIoregContains("IOBluetoothHCIController");
        sHostBluetooth = found;
        return found;
    }

    static boolean hasFingerprint() {
        Boolean cached = sHostFingerprint;
        if (cached != null) return cached;
        boolean found = runIoregContains("AppleBiometricSensor");
        sHostFingerprint = found;
        return found;
    }

    private static boolean runIoregContains(String cls) {
        try {
            Process p = new ProcessBuilder("/usr/sbin/ioreg", "-rc", cls, "-d", "1")
                    .redirectErrorStream(true)
                    .start();
            p.getOutputStream().close();
            byte[] out = p.getInputStream().readAllBytes();
            p.waitFor(2, TimeUnit.SECONDS);
            return new String(out, StandardCharsets.UTF_8).contains(cls);
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static byte[] res(String name) throws IOException {
        try (var in = PlayDeviceCompatAgent.class.getResourceAsStream("/" + name)) {
            if (in == null) throw new IOException("Missing resource: " + name);
            return in.readAllBytes();
        }
    }
}
