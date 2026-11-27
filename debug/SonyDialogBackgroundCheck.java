import android.app.Application;
import android.content.res.*;
import android.graphics.drawable.*;
import com.macapk.loader.ResourceIndex;
/** Dialog fallback follows an explicitly configured Sony dialog background. */
public class SonyDialogBackgroundCheck {
 public static void main(String[] args) throws Exception {
  for(boolean night:new boolean[]{true,false}) {
   Configuration cfg=Configuration.macapkPhoneDefaults();cfg.uiMode=Configuration.UI_MODE_TYPE_NORMAL|(night?Configuration.UI_MODE_NIGHT_YES:Configuration.UI_MODE_NIGHT_NO);
   ResourceIndex index=new ResourceIndex(cfg,args[0]);index.setApplicationThemeName("AppTheme.FollowSystem");Resources.macapkSetResourceIndex(index);
   Application app=new Application();app.macapkInit("com.sony.songpal.mdr",null,null,null,new Resources(null,null,cfg));
   app.setTheme(index.idOfName("AppTheme.FollowSystem.Dialog.Alert","style","com.sony.songpal.mdr"));
   var theme=app.getTheme();int expected=theme.resolveAttrColor("android:background",0x01020304);
   if(expected==0x01020304)throw new AssertionError("Sony dialog background missing");
   var method=Class.forName("android.app.Dialog$DialogWindow").getDeclaredMethod("macapkDialogBackground",android.content.Context.class);method.setAccessible(true);
   InsetDrawable bg=(InsetDrawable)method.invoke(null,app); GradientDrawable shape=(GradientDrawable)bg.getDrawable();
   int got=shape.getColor().getDefaultColor();if(got!=expected)throw new AssertionError("Dialog color differs from themed content");
  }
  System.out.println("PASS: Sony dialog panel follows its light and dark theme");System.exit(0);
 }
}
