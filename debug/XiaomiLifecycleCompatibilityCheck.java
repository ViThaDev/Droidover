import com.macapk.loader.AppClassLoader;
import java.io.File;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Set;

/** The same reflection operation that Xiaomi's lifecycle observer performs. */
public final class XiaomiLifecycleCompatibilityCheck {
    static final Set<Class<?>> visited = new HashSet<>();
    static void inspect(Class<?> cls) {
        if (cls == null || !visited.add(cls)) return;
        cls.getDeclaredMethods();
        inspect(cls.getSuperclass());
        for (Class<?> parent : cls.getInterfaces()) inspect(parent);
    }
    public static void main(String[] args) throws Exception {
        try (var loader = new AppClassLoader(new java.net.URL[]{Path.of(args[0]).toUri().toURL()},
                XiaomiLifecycleCompatibilityCheck.class.getClassLoader(), "com.xiaomi.smarthome",
                new File("test-runs/checks"), new File("test-runs/checks"), args[1])) {
            inspect(Class.forName("com.xiaomi.smarthome.SmartHomeMainActivityLifecycle", false, loader));
            System.out.println("PASS: actual Xiaomi lifecycle observer and inherited method signatures resolve (" + visited.size() + " classes)");
        }
    }
}
