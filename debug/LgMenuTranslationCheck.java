import android.app.Application;
import android.content.res.Configuration;
import android.content.res.Resources;
import com.macapk.loader.ResourceIndex;
import java.nio.file.Path;
import java.util.Locale;

/** Real LG menu translation, without app data, network, or UI.
 * Args: complete LG APK, converted classes.jar; set MACAPK_LOG_LEVEL=100 and
 * MACAPK_FW_RES_APK to the built platform APK on a bare JVM. */
public final class LgMenuTranslationCheck {
    static void check(boolean ok, String text) { if (!ok) throw new AssertionError(text); }
    public static void main(String[] args) throws Exception {
        Configuration cfg = new Configuration(); cfg.setLocale(Locale.forLanguageTag("en-IN"));
        ResourceIndex index = new ResourceIndex(cfg, args[0]);
        Resources.macapkSetResourceIndex(index);
        Resources resources = new Resources(null, null, cfg);
        Application app = new Application();
        app.macapkInit("com.lgeha.nuts", null, null, null, resources);
        try (var loader = new java.net.URLClassLoader(new java.net.URL[]{Path.of(args[1]).toUri().toURL()}, LgMenuTranslationCheck.class.getClassLoader())) {
            Class<?> translator = loader.loadClass("com.lgeha.nuts.utils.StringKT");
            Object instance = translator.getField("INSTANCE").get(null);
            var translate = translator.getMethod("translate", String.class, android.content.Context.class);
            for (var row : java.util.Map.of("CP_UX50_TAB_HOME", "Home", "CP_UX50_TAB_REPORT", "Report", "CP_UX50_TAB_MENU", "Menu").entrySet()) {
                String name = row.getKey();
                int id = resources.getIdentifier(name, "string", "com.lgeha.nuts");
                check(id != 0, "APK resource exists");
                for (String form : new String[]{"@"+name, "@string/"+name, "@com.lgeha.nuts:string/"+name})
                    check(resources.getIdentifier(form, "string", "com.lgeha.nuts") == id, "Reference-name lookup: "+form);
                check(row.getValue().equals(translate.invoke(instance, "@"+name, app)), "Actual LG translation: "+name);
            }
            check(resources.getIdentifier("@", "string", "com.lgeha.nuts") == 0, "Empty reference fails");
            check(resources.getIdentifier("@MISSING_FIXTURE_STRING", "string", "com.lgeha.nuts") == 0, "Missing name stays missing");
            check("@MISSING_FIXTURE_STRING".equals(translate.invoke(instance,"@MISSING_FIXTURE_STRING",app)), "No invented translation");
        }
        System.out.println("PASS: reference-prefixed resource names and actual LG Home/Report/Menu translation");
    }
}
