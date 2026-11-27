package android.webkit;

import android.content.ContextWrapper;
import android.content.res.Configuration;
import android.content.res.Resources;
import com.macapk.loader.ResourceIndex;

/** Real resource/theme resolution; no JNI, UI, user preferences or network. */
public final class WebViewAppearanceCheck {
    static void check(boolean value, String message) { if (!value) throw new AssertionError(message); }
    static final class Themed extends ContextWrapper {
        final Resources resources;
        final Resources.Theme theme;
        Themed(Resources r) { super(null); resources=r; theme=r.newTheme(); }
        public Resources getResources() { return resources; }
        public Resources.Theme getTheme() { return theme; }
    }
    public static void main(String[] args) {
        for (boolean night : new boolean[]{false,true}) {
            Configuration cfg=new Configuration();cfg.uiMode=Configuration.UI_MODE_TYPE_NORMAL
                | (night?Configuration.UI_MODE_NIGHT_YES:Configuration.UI_MODE_NIGHT_NO);
            ResourceIndex index=new ResourceIndex(cfg,args[0]);Resources.macapkSetResourceIndex(index);
            Resources resources=new Resources(null,null,cfg);
            Themed context=new Themed(resources);
            check(!WebViewAppearance.isDark(context),"Absent isLightTheme means light");
            int light=index.idOfFrameworkStyleName("Theme.Material.Light");
            int dark=index.idOfFrameworkStyleName("Theme.Material");
            check(light!=0&&dark!=0,"Real platform themes loaded");
            context.theme.applyStyle(light,true);
            check(!WebViewAppearance.isDark(context),"Explicit light wins even on dark system");
            context.theme.applyStyle(dark,true);
            check(WebViewAppearance.isDark(context),"Explicit dark wins even on light system; live same-theme update");
            int dayNight=index.idOfName("Theme.AppCompat.DayNight","style","com.lgeha.nuts");
            check(dayNight!=0,"LG bundles DayNight theme");
            Themed system=new Themed(resources);system.theme.applyStyle(dayNight,true);
            check(WebViewAppearance.isDark(system)==night,"DayNight follows guest system configuration");
        }
        check(!WebViewAppearance.isDark(null),"Null context defaults light");
        System.out.println("PASS: real Android themes, system DayNight, explicit overrides, mutable theme and missing-attribute default");
    }
}
