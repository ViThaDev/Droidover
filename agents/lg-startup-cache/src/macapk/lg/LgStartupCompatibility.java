package macapk.lg;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.IOException;
import java.lang.instrument.ClassFileTransformer;
import java.lang.instrument.Instrumentation;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.MessageDigest;
import java.security.ProtectionDomain;
import java.security.SecureRandom;
import java.util.Collections;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * Memoizes SecurityCheckerUtil.decryptString across calls and (for static
 * SecurityStringEnum compile-time constants only) across launches using an
 * AES-256-GCM cache bound to the APK's SecurityCheckerUtil SHA-256.
 */
public final class LgStartupCompatibility {
    private static final ConcurrentHashMap<String, String> MEMO = new ConcurrentHashMap<>(512);
    private static final Object NATIVE_LOCK = new Object();
    private static volatile byte[] sClassSha;
    private static volatile boolean sDiskLoaded;
    private static volatile boolean sSavePending;
    private static volatile Set<String> sEnumCipherTexts;

    public static void premain(String args, Instrumentation inst) throws Exception {
        byte[] expectedSha = res("SecurityCheckerUtil.sha256");
        byte[] replacement = res("SecurityCheckerUtil.replacement");
        sClassSha = expectedSha;
        inst.addTransformer(new ClassFileTransformer() {
            @Override
            public byte[] transform(ClassLoader loader, String name, Class<?> cls,
                    ProtectionDomain domain, byte[] original) {
                if (!"com/lge/securitychecker/util/SecurityCheckerUtil".equals(name)) return null;
                try {
                    byte[] digest = MessageDigest.getInstance("SHA-256").digest(original);
                    if (!MessageDigest.isEqual(digest, expectedSha)) {
                        System.err.println("[lg-startup] Skipping SecurityCheckerUtil (APK build changed)");
                        return null;
                    }
                    return replacement;
                } catch (Exception e) {
                    throw new IllegalStateException(e);
                }
            }
        });
    }

    public static String decryptMemoized(Class<?> utilClass, String cipherText) {
        if (cipherText == null || cipherText.isEmpty()) return null;
        ensureDiskLoaded();
        String hit = MEMO.get(cipherText);
        if (hit != null) return hit;

        String plain;
        synchronized (NATIVE_LOCK) {
            hit = MEMO.get(cipherText);
            if (hit != null) return hit;
            plain = invokeNative(utilClass, cipherText);
            if (plain != null) {
                MEMO.put(cipherText, plain);
                if (isStaticEnumConstant(utilClass.getClassLoader(), cipherText)) {
                    scheduleSaveDiskCache();
                }
            }
        }
        return plain;
    }

    private static String invokeNative(Class<?> utilClass, String cipherText) {
        try {
            Method m = utilClass.getDeclaredMethod("decryptStringNative", String.class);
            return (String) m.invoke(null, cipherText);
        } catch (java.lang.reflect.InvocationTargetException ite) {
            if (ite.getCause() instanceof RuntimeException re) throw re;
            if (ite.getCause() instanceof Error err) throw err;
            throw new IllegalStateException(ite.getCause());
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static boolean isStaticEnumConstant(ClassLoader loader, String cipherText) {
        Set<String> allowed = sEnumCipherTexts;
        if (allowed == null) {
            Set<String> built = new HashSet<>(512);
            try {
                Class<?> enumCls = Class.forName(
                        "com.lgeha.nuts.sharedlib.secureValue.SecurityStringEnum", false, loader);
                Method getKey = enumCls.getMethod("getEncrypedKey");
                Object[] constants = enumCls.getEnumConstants();
                if (constants != null) {
                    for (Object c : constants) {
                        Object k = getKey.invoke(c);
                        if (k instanceof String s && !s.isEmpty()) built.add(s);
                    }
                }
            } catch (Throwable ignored) {}
            allowed = Collections.unmodifiableSet(built);
            sEnumCipherTexts = allowed;
        }
        return allowed.contains(cipherText);
    }

    private static Path cacheDir() {
        String custom = System.getProperty("macapk.lg.sec.cache.dir");
        if (custom != null && !custom.isEmpty()) return Path.of(custom);
        String tmp = System.getProperty("java.io.tmpdir");
        if (tmp == null || tmp.isEmpty()) return null;
        return Path.of(tmp);
    }

    private static void ensureDiskLoaded() {
        if (sDiskLoaded) return;
        synchronized (NATIVE_LOCK) {
            if (sDiskLoaded) return;
            sDiskLoaded = true;
            try {
                Path dir = cacheDir();
                if (dir == null) return;
                Path keyFile = dir.resolve(".lg_sec_enum.key");
                Path dataFile = dir.resolve(".lg_sec_enum.cache");
                if (!Files.isRegularFile(keyFile) || !Files.isRegularFile(dataFile)) return;
                byte[] key = Files.readAllBytes(keyFile);
                byte[] blob = Files.readAllBytes(dataFile);
                if (key.length != 32 || blob.length < 28) return;
                Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
                c.init(Cipher.DECRYPT_MODE, new SecretKeySpec(key, "AES"), new GCMParameterSpec(128, blob, 0, 12));
                if (sClassSha != null) c.updateAAD(sClassSha);
                byte[] raw = c.doFinal(blob, 12, blob.length - 12);
                try (DataInputStream in = new DataInputStream(new ByteArrayInputStream(raw))) {
                    int n = in.readInt();
                    if (n < 0 || n > 2000) return;
                    for (int i = 0; i < n; i++) {
                        String k = in.readUTF();
                        String v = in.readUTF();
                        MEMO.putIfAbsent(k, v);
                    }
                }
            } catch (Throwable ignored) {}
        }
    }

    private static void scheduleSaveDiskCache() {
        if (sSavePending) return;
        sSavePending = true;
        Thread t = new Thread(() -> {
            try { Thread.sleep(600); } catch (InterruptedException ignored) {}
            sSavePending = false;
            synchronized (NATIVE_LOCK) {
                saveDiskCache();
            }
        }, "lg-sec-cache-save");
        t.setDaemon(true);
        t.start();
    }

    private static void saveDiskCache() {
        try {
            Path dir = cacheDir();
            if (dir == null) return;
            Files.createDirectories(dir);
            Path keyFile = dir.resolve(".lg_sec_enum.key");
            byte[] key;
            if (Files.isRegularFile(keyFile)) {
                key = Files.readAllBytes(keyFile);
                if (key.length != 32) key = null;
            } else {
                key = null;
            }
            if (key == null) {
                key = new byte[32];
                new SecureRandom().nextBytes(key);
                Path tmpKey = dir.resolve(".lg_sec_enum.key.tmp");
                Files.write(tmpKey, key);
                setOwnerOnly(tmpKey);
                Files.move(tmpKey, keyFile, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            }
            Set<String> allowed = sEnumCipherTexts;
            ByteArrayOutputStream bos = new ByteArrayOutputStream(8192);
            try (DataOutputStream out = new DataOutputStream(bos)) {
                int count = 0;
                for (String k : MEMO.keySet()) {
                    if (allowed == null || allowed.contains(k)) count++;
                }
                out.writeInt(count);
                for (Map.Entry<String, String> e : MEMO.entrySet()) {
                    if (allowed == null || allowed.contains(e.getKey())) {
                        out.writeUTF(e.getKey());
                        out.writeUTF(e.getValue());
                    }
                }
            }
            byte[] iv = new byte[12];
            new SecureRandom().nextBytes(iv);
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(key, "AES"), new GCMParameterSpec(128, iv));
            if (sClassSha != null) c.updateAAD(sClassSha);
            byte[] ct = c.doFinal(bos.toByteArray());
            byte[] blob = new byte[12 + ct.length];
            System.arraycopy(iv, 0, blob, 0, 12);
            System.arraycopy(ct, 0, blob, 12, ct.length);
            Path tmpData = dir.resolve(".lg_sec_enum.cache.tmp");
            Files.write(tmpData, blob);
            setOwnerOnly(tmpData);
            Files.move(tmpData, dir.resolve(".lg_sec_enum.cache"),
                    StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (Throwable ignored) {}
    }

    private static void setOwnerOnly(Path p) {
        try {
            Files.setPosixFilePermissions(p, PosixFilePermissions.fromString("rw-------"));
        } catch (Throwable ignored) {
            File f = p.toFile();
            f.setReadable(false, false);
            f.setReadable(true, true);
            f.setWritable(false, false);
            f.setWritable(true, true);
        }
    }

    private static byte[] res(String name) throws IOException {
        try (var in = LgStartupCompatibility.class.getResourceAsStream("/" + name)) {
            if (in == null) throw new IOException("Missing resource: " + name);
            return in.readAllBytes();
        }
    }
}
