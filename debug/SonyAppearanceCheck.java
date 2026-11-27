import android.app.Application;
import android.content.res.*;
import android.view.*;
import android.widget.*;
import com.macapk.loader.ResourceIndex;

/** Use the unchanged Sony resources to check light/dark selector and tint serving. */
public final class SonyAppearanceCheck {
    static void check(boolean result,String message) { if(!result) throw new AssertionError(message); }
    public static void main(String[] args) {
        for(boolean night:new boolean[]{true,false}) {
            Configuration cfg=Configuration.macapkPhoneDefaults();
            cfg.uiMode=Configuration.UI_MODE_TYPE_NORMAL|(night?Configuration.UI_MODE_NIGHT_YES:Configuration.UI_MODE_NIGHT_NO);
            ResourceIndex index=new ResourceIndex(cfg,args[0]); index.setApplicationThemeName("AppTheme.FollowSystem");
            Resources.macapkSetResourceIndex(index);
            Resources resources=new Resources(null,null,cfg);
            Application app=new Application(); app.macapkInit("com.sony.songpal.mdr",null,null,null,resources);
            app.setTheme(index.idOfName("AppTheme.FollowSystem","style","com.sony.songpal.mdr"));
            int id=index.idOfName("ui_welcome_agree_checkbox_title_bg","drawable","com.sony.songpal.mdr");
            ColorStateList colors=resources.getColorStateList(id,app.getTheme());
            check(colors!=null && colors.isStateful(),"Drawable-folder colour selector remains stateful");
            int primary=resources.getColor(index.idOfName("ui_common_color_c1","color","com.sony.songpal.mdr"),app.getTheme());
            int disabled=resources.getColor(index.idOfName("ui_common_color_c3","color","com.sony.songpal.mdr"),app.getTheme());
            check(colors.getColorForState(new int[]{android.R.attr.state_enabled},0)==primary,"Enabled label uses Sony text colour");
            check(colors.getColorForState(new int[0],0)==disabled,"Disabled label uses Sony disabled colour");
            // Invoke the production attribute application without requiring app
            // ConstraintLayout classes. Explicit selector loading must not flatten it.
            CheckBox box=new CheckBox(app);
            try {
                var apply=LayoutInflater.class.getDeclaredMethod("applyAttribute",View.class,String.class,String.class);
                apply.setAccessible(true); apply.invoke(LayoutInflater.from(app),box,"textColor","@drawable/ui_welcome_agree_checkbox_title_bg");
            } catch(ReflectiveOperationException e) { throw new AssertionError(e); }
            check(box.getTextColors().isStateful(),"Inflater retains selector rows");
            check(box.getCurrentTextColor()==primary,"Inflated enabled label uses correct theme");
            box.setEnabled(false); check(box.getCurrentTextColor()==disabled,"Disabled widget updates selector");
            ProgressBar spinner=new ProgressBar(app);
            int tint=app.getTheme().resolveAttrColor("android:colorControlActivated",0);
            check(tint!=0,"Theme provides activated control colour");
            if(spinner.getIndeterminateTintList()!=null)
                check(spinner.getIndeterminateTintList().getDefaultColor()==tint,"Spinner reads its styled tint");
        }
        System.out.println("PASS: Sony light/dark drawable selectors, inflated checkbox state and progress tint");
    }
}
