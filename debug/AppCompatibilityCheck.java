import org.json.*;
import android.app.Application;
import android.content.Context;
import android.content.res.Resources;
import android.content.res.Configuration;
import android.system.OsConstants;
import java.net.URLClassLoader;
import java.nio.file.Path;

public final class AppCompatibilityCheck {
    static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }
    public static void main(String[] args) throws Exception {
        JSONTokener t = new JSONTokener("a,b  x\nZ");
        check(t.next() == 'a' && t.next(',') == ',', "character reads");
        check(t.nextTo(' ') .equals("b"), "delimiter read");
        check(t.next(3).equals("  x"), "substring read");
        check(t.nextClean() == 'Z', "whitespace");
        check(t.next() == 0 && t.end(), "EOF");
        t = new JSONTokener("ab");
        check(t.skipTo('x') == 0 && t.next() == 'a', "failed skip preserves cursor");
        t.skipPast("b"); check(!t.more(), "skipPast");
        check(JSONTokener.dehexchar('F') == 15 && JSONTokener.dehexchar('q') == -1, "hex");
        check(new JSONObject("{/*comment*/'a':[1,true,null]}").getJSONArray("a").length() == 3, "JSON parse");
        Application app = new Application() {
            @Override public Resources getResources() { throw new AssertionError("virtual resource recursion"); }
        };
        Resources resources = new Resources(null, null, new Configuration());
        app.macapkInit("fixture", null, null, null, resources);
        Application wrapper = new Application();
        check(Application.macapk_get() == app, "wrapper must not replace the process Application");
        check(app.getResourcesDirect() == resources, "direct app resources");
        Context config = app.createConfigurationContext(new Configuration());
        check(config.getResources() == resources, "configuration context resources");
        check(OsConstants.PROT_READ == 1 && OsConstants.PROT_WRITE == 2 && OsConstants.PROT_EXEC == 4, "Bionic constants");
        try (var androidLoader = new dalvik.system.BaseDexClassLoader("fixture.jar", null, "fixture-lib", app.getClassLoader())) {
            var pathField = dalvik.system.BaseDexClassLoader.class.getDeclaredField("pathList");
            pathField.setAccessible(true);
            check(pathField.getType() == dalvik.system.DexPathList.class && pathField.get(androidLoader) != null,
                "Native class-loader pathList field is initialized with the Android JNI descriptor");
            var elementsField = dalvik.system.DexPathList.class.getDeclaredField("dexElements");
            check(elementsField.getType().getName().equals("[Ldalvik.system.DexPathList$Element;"),
                "Native dexElements field has the Android JNI array descriptor");
        }
        if (args.length != 0) {
            try (var androidLoader = new dalvik.system.BaseDexClassLoader(args[0], null, null, app.getClassLoader())) {
                var pathField = dalvik.system.BaseDexClassLoader.class.getDeclaredField("pathList");
                pathField.setAccessible(true);
                Object paths = pathField.get(androidLoader);
                var elementsField = dalvik.system.DexPathList.class.getDeclaredField("dexElements");
                elementsField.setAccessible(true);
                Object[] elements = (Object[]) elementsField.get(paths);
                var fileField = elements[0].getClass().getDeclaredField("dexFile");
                fileField.setAccessible(true);
                var dex = (dalvik.system.DexFile) fileField.get(elements[0]);
                check(dex != null && dex.getName().equals(args[0]), "Loader element wraps the actual converted code path");
                boolean found = false;
                var names = dex.entries();
                while (names.hasMoreElements()) if (names.nextElement().replace('/', '.').equals("org.json.XML")) found = true;
                check(found, "Loader metadata enumerates the actual bundled XML class");
                dex.close();
            }
            try (URLClassLoader loader = new URLClassLoader(new java.net.URL[]{Path.of(args[0]).toUri().toURL()})) {
                Class<?> xml = loader.loadClass("org.json.XML");
                Object result = xml.getMethod("toJSONObject", String.class).invoke(null,
                    "<?xml version=\"1.0\"?><outage><reason>Power &amp; supply</reason><count>2</count></outage>");
                JSONObject parsed = (JSONObject) result;
                check(parsed.getJSONObject("outage").getString("reason").equals("Power & supply"), "real XML parser");
                System.out.println("Bundled Tata Power XML parser passed");
            }
        }
        System.out.println("JSON and application resource compatibility checks passed");
    }
}
