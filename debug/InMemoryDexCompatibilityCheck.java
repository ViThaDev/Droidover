import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.io.IOException;
import java.util.ArrayList;
import dalvik.system.BaseDexClassLoader;
import dalvik.system.DexPathList;

/** Exercise the native SDK's real Android reflection route with unchanged APK DEX. */
public final class InMemoryDexCompatibilityCheck {
    static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }
    public static void main(String[] args) throws Exception {
        var make = DexPathList.class.getDeclaredMethod("makeInMemoryDexElements", ByteBuffer[].class, java.util.List.class);
        var failures = new ArrayList<IOException>();
        ByteBuffer input = ByteBuffer.wrap(Files.readAllBytes(Path.of(args[0])));
        int position = input.position(), limit = input.limit();
        Object[] elements = (Object[]) make.invoke(null,
            new ByteBuffer[]{ByteBuffer.wrap(new byte[]{1,2,3,4}), input}, failures);
        check(failures.size() == 1 && elements.length == 1, "Malformed DEX is reported and valid DEX remains usable");
        check(input.position() == position && input.limit() == limit, "Caller buffer position and limit are preserved");
        try (var loader = new BaseDexClassLoader("", null, null, InMemoryDexCompatibilityCheck.class.getClassLoader())) {
            var paths = BaseDexClassLoader.class.getDeclaredField("pathList");
            paths.setAccessible(true);
            var dexElements = DexPathList.class.getDeclaredField("dexElements");
            dexElements.setAccessible(true);
            dexElements.set(paths.get(loader), elements);
            Class<?> xml = loader.loadClass("org.json.XML");
            check(xml.getClassLoader() == loader, "Injected code is defined by the receiving Android loader");
            Object json = xml.getMethod("toJSONObject", String.class).invoke(null, "<outage><reason>fixture</reason></outage>");
            check(json.toString().contains("fixture"), "Injected code executes with the framework JSON implementation");
        }
        System.out.println("PASS: real in-memory DEX conversion, reflection installation, execution and error reporting");
    }
}
