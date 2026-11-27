import android.net.wifi.WifiManager;

/** Offline check of the real converted LG call site that failed at plugin setup.
 * Pass LG 5.0.12120's converted classes.jar as the only argument. */
public final class LgWifiCapabilityCheck {
    public static void main(String[] args) throws Exception {
        try (var loader = new java.net.URLClassLoader(new java.net.URL[] {
                java.nio.file.Path.of(args[0]).toUri().toURL()
        }, LgWifiCapabilityCheck.class.getClassLoader())) {
            var call = loader.loadClass("com.lgeha.nuts.npm.network.k")
                .getMethod("a", WifiManager.class);
            if (!Boolean.FALSE.equals(call.invoke(null, new WifiManager()))) {
                throw new AssertionError("Secondary local-only Wi-Fi must report unsupported");
            }
        }
        System.out.println("PASS: LG's actual Wi-Fi capability call resolves and reports unsupported");
    }
}
