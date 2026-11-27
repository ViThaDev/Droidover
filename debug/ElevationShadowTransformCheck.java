import android.app.Application;
import android.content.res.*;
import android.graphics.*;
import android.view.*;
import android.widget.FrameLayout;
import com.macapk.loader.WindowOverlayStack;
public final class ElevationShadowTransformCheck {
 public static void main(String[] args) throws Exception {
  Application app=new Application();app.macapkInit("fixture",null,null,null,new Resources(null,null,new Configuration()));
  FrameLayout parent=new FrameLayout(app);parent.layout(0,0,160,160);parent.scrollTo(10,20);
  View child=new View(app);child.layout(40,60,80,100);child.setElevation(8);child.setTranslationX(12);
  child.setOutlineProvider(new ViewOutlineProvider(){public void getOutline(View v,Outline o){o.setRoundRect(0,0,40,40,8);}});
  Bitmap actual=Bitmap.createBitmap(160,160,Bitmap.Config.ARGB_8888), expected=Bitmap.createBitmap(160,160,Bitmap.Config.ARGB_8888);
  Canvas ac=new Canvas(actual), ec=new Canvas(expected);ac.drawColor(0xffffffff);ec.drawColor(0xffffffff);
  var method=ViewGroup.class.getDeclaredMethod("macapkDrawElevationShadow",Canvas.class,View.class,float.class);method.setAccessible(true);method.invoke(parent,ac,child,1f);
  ec.translate(30,40);child.macapkApplyTransform(ec);WindowOverlayStack.paintSoftShadow(ec,new Rect(0,0,40,40),8,8,1,app.getResources().getDisplayMetrics().density);
  for(int y=0;y<160;y++)for(int x=0;x<160;x++)if(actual.getPixel(x,y)!=expected.getPixel(x,y))throw new AssertionError("shadow does not follow parent scrolling and child transform");
  System.out.println("PASS: shadow follows scrolling and child translation with exact pixel equivalence");System.exit(0);
 }
}
