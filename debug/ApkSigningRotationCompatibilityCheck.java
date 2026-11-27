import android.app.Application;
import android.content.Context;
import android.content.pm.PackageManager;
import android.content.pm.Signature;
import com.macapk.loader.AppClassLoader;
import com.macapk.loader.MacApkPackageManager;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Path;
import java.io.File;
import java.io.RandomAccessFile;
import java.lang.reflect.InvocationTargetException;
import java.security.MessageDigest;

public final class ApkSigningRotationCompatibilityCheck {
    static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }
    static String digest(String algorithm, Signature signature) throws Exception {
        return java.util.HexFormat.of().formatHex(MessageDigest.getInstance(algorithm).digest(signature.toByteArray()));
    }
    static ByteBuffer lp(ByteBuffer buffer) {
        int count = buffer.getInt();
        ByteBuffer value = buffer.slice().order(ByteOrder.LITTLE_ENDIAN);
        value.limit(count); buffer.position(buffer.position()+count); return value;
    }
    static Object call(String name, Class<?>[] types, Object... args) throws Exception {
        var method = MacApkPackageManager.class.getDeclaredMethod(name, types);
        method.setAccessible(true); return method.invoke(null,args);
    }
    static void rejects(byte[] proof, byte[] leaf) throws Exception {
        try {
            call("verifySigningHistory",new Class<?>[]{ByteBuffer.class,byte[].class},
                ByteBuffer.wrap(proof).order(ByteOrder.LITTLE_ENDIAN),leaf);
            throw new AssertionError("Invalid signing history was accepted");
        } catch (InvocationTargetException failure) {
            check(failure.getCause() instanceof SecurityException,"Signing proof must fail closed");
        }
    }
    public static void main(String[] args) throws Exception {
        final var pm = new MacApkPackageManager("com.xiaomi.smarthome",args[0],null,null);
        int flags = PackageManager.GET_SIGNATURES | PackageManager.GET_SIGNING_CERTIFICATES;
        var info = pm.getPackageInfo("com.xiaomi.smarthome",flags);
        var current = info.signingInfo.getApkContentsSigners()[0];
        var history = info.signingInfo.getSigningCertificateHistory();
        check(history.length == 2 && info.signingInfo.hasPastSigningCertificates(),"Authenticated rotation history");
        check(info.signatures[0].equals(history[0]) && current.equals(history[1]),"Legacy oldest / modern current identity");
        check(digest("MD5",info.signatures[0]).equals("d52e033c39b6f47a0248b2505a2d6a91"),"Original certificate from APK");
        check(digest("SHA-1",current).equals("44bf8434ee0c17a79c61b67d446b3152e353ad42"),"Current signer remains unchanged");
        var archive = pm.getPackageArchiveInfo(args[0],flags);
        check(archive.signatures[0].equals(history[0]) && archive.signingInfo.getApkContentsSigners()[0].equals(current),
            "Archive identity follows the same Android API contract");
        if (args.length > 2) pm.getPackageArchiveInfo(args[2],flags);
        check(pm.getPackageInfo("com.xiaomi.smarthome",flags).signatures[0].equals(history[0]),"Archive reads cannot contaminate self identity");
        try (var file = new RandomAccessFile(args[0],"r")) {
            long central = (Long)call("findCentralDirOffset",new Class<?>[]{RandomAccessFile.class},file);
            var block = (ByteBuffer)call("findApkSigningBlock",new Class<?>[]{RandomAccessFile.class,long.class},file,central);
            var scheme = (ByteBuffer)call("findSchemeBlock",new Class<?>[]{ByteBuffer.class,int.class},block,0xf05368c0);
            var signer=lp(lp(scheme)); var signed=lp(signer);
            lp(signed); lp(signed); signed.getInt(); signed.getInt(); var attributes=lp(signed);
            while(attributes.hasRemaining()) {
                var attribute=lp(attributes);
                if(attribute.getInt()!=0x3ba06f8c) continue;
                byte[] proof=new byte[attribute.remaining()]; attribute.get(proof);
                byte[] tampered=proof.clone(); tampered[tampered.length-1]^=1;
                rejects(tampered,current.toByteArray());
                rejects(proof,history[0].toByteArray());
                rejects(java.util.Arrays.copyOf(proof,proof.length-1),current.toByteArray());
            }
        }
        // Run Xiaomi's unchanged check, rather than replacing its expected hash.
        Application context = new Application() {
            @Override public PackageManager getPackageManager() { return pm; }
            @Override public String getPackageName() { return "com.xiaomi.smarthome"; }
        };
        try(var loader=new AppClassLoader(new java.net.URL[]{Path.of(args[1]).toUri().toURL()},
                ApkSigningRotationCompatibilityCheck.class.getClassLoader(),"com.xiaomi.smarthome",
                new File("test-runs/checks"),new File("test-runs/checks"),args[0])) {
            Class<?> beanClass=loader.loadClass("com.xiaomi.safedata.complete.CompleteBean");
            Object bean=beanClass.getConstructor().newInstance();
            loader.loadClass("_m_j.sb5").getMethod("OooO0oo",Context.class,beanClass).invoke(null,context,bean);
            check(beanClass.getMethod("getSignMD5").invoke(bean).equals(digest("MD5",history[0])),"Actual Xiaomi signature check MD5");
            check(beanClass.getMethod("getSignSHA1").invoke(bean).equals(digest("SHA-1",history[0])),"Actual Xiaomi signature check SHA-1");
        }
        System.out.println("PASS: authenticated key rotation, legacy/modern/archive identity, malformed-proof rejection and actual Xiaomi check");
    }
}
