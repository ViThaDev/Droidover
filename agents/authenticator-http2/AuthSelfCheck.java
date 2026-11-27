import java.lang.reflect.Method;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.ByteBuffer;
import java.nio.file.Path;
import java.util.concurrent.Executor;
import sun.misc.Unsafe;

public final class AuthSelfCheck {
    public static void main(String[] args) throws Exception {
        Path authJar = Path.of(args[0]);
        try (URLClassLoader appLoader = new URLClassLoader(
                new URL[]{authJar.toUri().toURL()}, ClassLoader.getSystemClassLoader())) {
            Class<?> lma = Class.forName("lma", false, appLoader);
            Class<?> cbCls = Class.forName("org.chromium.net.BidirectionalStream$Callback", false, appLoader);
            var f = Unsafe.class.getDeclaredField("theUnsafe");
            f.setAccessible(true);
            Unsafe unsafe = (Unsafe) f.get(null);
            Object engine = unsafe.allocateInstance(lma);
            Object dummyCb = unsafe.allocateInstance(Class.forName("org.chromium.net.UrlResponseInfo", false, appLoader).getClassLoader().loadClass("lma"));
            // Create a minimal anonymous callback subclass via proxy? BidirectionalStream$Callback is abstract class:
            // test AuthenticatorCompatibility.newStreamBuilder up to null-check or subclass!
            Method m = lma.getMethod("newBidirectionalStreamBuilder", String.class, cbCls, Executor.class);
            try {
                m.invoke(engine, "https://example.com", null, (Executor) Runnable::run);
                throw new AssertionError("Expected NullPointerException from Builder(Objects.requireNonNull(callback))");
            } catch (java.lang.reflect.InvocationTargetException ite) {
                assert ite.getCause() instanceof NullPointerException
                        : "Expected NPE inside AuthenticatorStream$Builder, got " + ite.getCause();
            }
            Class<?> stream = Class.forName("AuthenticatorStream", true, appLoader);
            assert stream.getClassLoader() == appLoader : "Expected AuthenticatorStream in appLoader";

            Class<?> http2 = Class.forName("com.macapk.loader.AuthenticatorHttp2");
            var st = http2.getDeclaredMethod("sessionType");
            st.setAccessible(true);
            Class<?> duplex = (Class<?>) st.invoke(null);
            assert "com.macapk.transport.DuplexSession".equals(duplex.getName()) : "Unexpected DuplexSession: " + duplex;
            System.out.println("PASS: AuthSelfCheck verified lma.newBidirectionalStreamBuilder -> AuthenticatorStream$Builder + DuplexSession");
        }
    }
}
