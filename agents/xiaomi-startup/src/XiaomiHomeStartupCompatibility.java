import java.io.InputStream;
import java.lang.instrument.ClassFileTransformer;
import java.lang.instrument.Instrumentation;
import java.security.MessageDigest;
import java.security.ProtectionDomain;
import java.util.HexFormat;
import java.util.Map;

public final class XiaomiHomeStartupCompatibility {
    private static final String TARGET = "com/miot/provider/internal/impl/TinyRuntimeProviderImpl";
    private static final Map<String, String> PATCHES = Map.of(
        "39b4bf49cd6ac7d9d176fc321631066e19310b2dfe3eaf8b95df70a5b52ea12e",
        "/" + TARGET + ".bin",
        "54fdc89ac3a3a40b4977920c78f4875ff0d6ce40804089b976b435a302c3e6c1",
        "/" + TARGET + "_11_9_704.bin"
    );

    public static void premain(String arguments, Instrumentation instrumentation) throws Exception {
        var loaded = new java.util.HashMap<String, byte[]>();
        for (var entry : PATCHES.entrySet()) {
            try (InputStream in = XiaomiHomeStartupCompatibility.class.getResourceAsStream(entry.getValue())) {
                if (in != null) loaded.put(entry.getKey(), in.readAllBytes());
            }
        }
        if (loaded.isEmpty()) return;
        instrumentation.addTransformer(new ClassFileTransformer() {
            @Override public byte[] transform(ClassLoader loader, String name, Class<?> existing,
                    ProtectionDomain domain, byte[] bytes) {
                if (!TARGET.equals(name) || existing != null) return null;
                try {
                    String hex = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
                    byte[] replacement = loaded.get(hex);
                    if (replacement != null) {
                        System.err.println("[Xiaomi Home] Applied cold-start plug-in compatibility fix (" + hex.substring(0, 12) + ").");
                        return replacement.clone();
                    }
                    System.err.println("[Xiaomi Home] Cold-start plug-in class differs from the tested build (" + hex + ").");
                } catch (java.security.NoSuchAlgorithmException error) {
                    throw new IllegalStateException(error);
                }
                return null;
            }
        });
    }
}
