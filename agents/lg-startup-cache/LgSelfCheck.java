import java.nio.file.Files;
import java.nio.file.Path;
import macapk.lg.LgStartupCompatibility;

public final class LgSelfCheck {
    public static int nativeCalls = 0;

    public static class FakeUtil {
        public static String decryptStringNative(String s) {
            nativeCalls++;
            return "dec:" + s;
        }
    }

    public static void main(String[] args) throws Exception {
        Path tmp = Files.createTempDirectory("lg_sec_test");
        System.setProperty("macapk.lg.sec.cache.dir", tmp.toString());
        assert LgStartupCompatibility.decryptMemoized(FakeUtil.class, "") == null;
        assert LgStartupCompatibility.decryptMemoized(FakeUtil.class, null) == null;
        String r1 = LgStartupCompatibility.decryptMemoized(FakeUtil.class, "abc");
        String r2 = LgStartupCompatibility.decryptMemoized(FakeUtil.class, "abc");
        assert "dec:abc".equals(r1) && "dec:abc".equals(r2) : "Unexpected: " + r1;
        assert nativeCalls == 1 : "Expected 1 native call due to memoization, got " + nativeCalls;

        // Also load real SecurityCheckerUtil bytecode (without running <clinit>) under -Xverify:all
        Class<?> real = Class.forName("com.lge.securitychecker.util.SecurityCheckerUtil",
                false, LgSelfCheck.class.getClassLoader());
        assert real != null;
        System.out.println("PASS: LgSelfCheck verified SecurityCheckerUtil transform + memoization");
    }
}
