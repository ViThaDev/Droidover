import android.app.Application;
import android.content.res.*;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.view.*;
import android.widget.FrameLayout;
/** No account, network, code strings or real app data. */
public final class SyntheticFabStabilityCheck {
 static class FloatingActionButton extends View {
  FloatingActionButton(Application app){super(app);GradientDrawable bg=new GradientDrawable();bg.setColor(0xff332922);bg.setCornerRadius(16);setBackground(bg);setElevation(8);setOutlineProvider(new ViewOutlineProvider(){public void getOutline(View v,Outline o){o.setRoundRect(0,0,v.getWidth(),v.getHeight(),16);}});}
  protected void onDraw(Canvas canvas){Paint paint=new Paint();paint.setColor(0xffffb680);canvas.drawRect(25,14,31,42,paint);canvas.drawRect(14,25,42,31,paint);}
 }
 static Bitmap render(FrameLayout root){Bitmap b=Bitmap.createBitmap(200,280,Bitmap.Config.ARGB_8888);Canvas c=new Canvas(b);c.drawColor(0xff17100b);root.draw(c);return b;}
 public static void main(String[] args)throws Exception{
  Application app=new Application();app.macapkInit("fixture",null,null,null,new Resources(null,null,new Configuration()));
  FrameLayout root=new FrameLayout(app);root.setBackgroundColor(0xff17100b);
  FloatingActionButton fab=new FloatingActionButton(app);FrameLayout.LayoutParams p=new FrameLayout.LayoutParams(56,56);p.leftMargin=128;p.topMargin=208;root.addView(fab,p);
  int w=View.MeasureSpec.makeMeasureSpec(200,View.MeasureSpec.EXACTLY),h=View.MeasureSpec.makeMeasureSpec(280,View.MeasureSpec.EXACTLY);
  root.measure(w,h);root.layout(0,0,200,280);Bitmap baseline=render(root);int[] expected=baseline.macapkAwtImage().getRGB(0,0,200,280,null,0,200);
  for(int frame=0;frame<120;frame++){
   if(frame%30==0){root.requestLayout();root.measure(w,h);root.layout(0,0,200,280);}
   Bitmap next=render(root);
   if(!java.util.Arrays.equals(expected,next.macapkAwtImage().getRGB(0,0,200,280,null,0,200)))throw new AssertionError("idle full-layout/draw-only mismatch");
  }
  try(var output=new java.io.FileOutputStream(args[0])){baseline.compress(Bitmap.CompressFormat.PNG,100,output);}
  System.out.println("PASS: synthetic button bounds, rounded fill, icon and shadow stable over 120 alternating layout/draw frames");System.exit(0);
 }
}
