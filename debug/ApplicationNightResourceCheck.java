import android.app.Application;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.util.TypedValue;
import com.macapk.loader.ResourceIndex;

/** Real LG colour selectors and DayNight styles, without account data or UI. */
public final class ApplicationNightResourceCheck {
    static void check(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }
    static Configuration mode(boolean night) {
        Configuration cfg = Configuration.macapkPhoneDefaults();
        cfg.uiMode = Configuration.UI_MODE_TYPE_NORMAL | (night
            ? Configuration.UI_MODE_NIGHT_YES : Configuration.UI_MODE_NIGHT_NO);
        return cfg;
    }
    public static void main(String[] args) {
        Resources resources = new Resources(null, null, mode(true));
        Application app = new Application();
        app.macapkInit("com.lgeha.nuts", null, null, null, resources);
        ResourceIndex first = new ResourceIndex(mode(true), args[0]);
        first.setApplicationThemeName("Theme.AppCompat.DayNight");
        Resources.macapkSetResourceIndex(first);
        Resources.Theme theme = resources.newTheme();
        theme.applyStyle(first.idOfName("Theme.AppCompat.DayNight", "style", "com.lgeha.nuts"), true);
        int selector = first.idOfName("bottom_navigation_text_color", "color", "com.lgeha.nuts");
        check(selector != 0, "Real LG bottom selector exists");
        for (boolean night : new boolean[]{true, false, false, true, false, true}) {
            Object before = Resources.macapkGetResourceIndex();
            boolean unchanged = resources.getConfiguration().isNightModeActive() == night;
            resources.updateConfiguration(mode(night), null);
            ResourceIndex index = (ResourceIndex) Resources.macapkGetResourceIndex();
            check(!unchanged || before == index, "Unchanged mode must reuse index");
            check("Theme.AppCompat.DayNight".equals(index.getApplicationThemeName()), "Active theme anchor survives");
            var colors = resources.getColorStateList(selector);
            int checked = colors.getColorForState(new int[]{android.R.attr.state_checked}, 0);
            int idle = colors.getColorForState(new int[0], 0);
            check(checked == (night ? 0xffffffff : 0xff111111), "Checked colour follows merged configuration");
            check(idle == (night ? 0xffa1acbf : 0xff606c80), "Inactive colour follows merged configuration");
            TypedValue light = new TypedValue();
            check(theme.resolveAttribute(android.R.attr.isLightTheme, light, true)
                && (light.data == 0) == night, "Existing DayNight theme resolves new palette");
        }
        Object current = Resources.macapkGetResourceIndex();
        new Resources(null, null, mode(true)).updateConfiguration(mode(false), null);
        Resources.getSystem().updateConfiguration(mode(false), null);
        check(current == Resources.macapkGetResourceIndex(), "Temporary/system Resources do not replace app index");
        resources.getConfiguration().uiMode = mode(false).uiMode;
        resources.updateConfiguration(resources.getConfiguration(), null);
        check(resources.getColorStateList(selector).getColorForState(new int[0], 0) == 0xff606c80,
            "Self-update after direct configuration mutation refreshes palette");
        System.out.println("PASS: real LG selector, app night overrides, repeated changes, retained theme and isolated system resources");
    }
}
