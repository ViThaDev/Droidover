import android.app.Application;import android.content.res.*;import android.graphics.*;import android.view.*;import android.widget.FrameLayout;
import com.macapk.loader.WindowOverlayStack;
public final class ElevationShadowOutlineCheck {
 public static void main(String[] args)throws Exception{
  Application app=new Application();app.macapkInit("fixture",null,null,null,new Resources(null,null,new Configuration()));
  FrameLayout parent=new FrameLayout(app);View child=new View(app);child.layout(30,40,90,100);child.setElevation(8);
  var draw=ViewGroup.class.getDeclaredMethod("macapkDrawElevationShadow",Canvas.class,View.class,float.class);draw.setAccessible(true);
  for(float alpha:new float[]{1f,.5f,0f}){
   child.setOutlineProvider(new ViewOutlineProvider(){public void getOutline(View v,Outline o){o.setRoundRect(10,12,50,48,8);o.setAlpha(alpha);}});
   Bitmap actual=Bitmap.createBitmap(140,150,Bitmap.Config.ARGB_8888),expected=Bitmap.createBitmap(140,150,Bitmap.Config.ARGB_8888);
   Canvas ac=new Canvas(actual),ec=new Canvas(expected);ac.drawColor(0xffffffff);ec.drawColor(0xffffffff);
   draw.invoke(parent,ac,child,1f);ec.translate(30,40);WindowOverlayStack.paintSoftShadow(ec,new Rect(10,12,50,48),8,8,alpha,app.getResources().getDisplayMetrics().density);
   if(!java.util.Arrays.equals(actual.macapkAwtImage().getRGB(0,0,140,150,null,0,140),expected.macapkAwtImage().getRGB(0,0,140,150,null,0,140)))throw new AssertionError("shadow ignores actual outline bounds/alpha: "+alpha);
  }
  System.out.println("PASS: inset outline bounds and alpha 1/0.5/0 preserve exact shadow pixels; zero-opacity outline casts none");System.exit(0);
 }
}
