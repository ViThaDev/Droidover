import android.app.Application;
import android.content.res.*;
import android.view.*;
import android.widget.*;
/** A bounded match-parent viewport must never see an intermediate full-parent height. */
public class RelativeScrollRangeCheck {
 static class Viewport extends View {
  int offset=0, calls=0, largest=0;
  Viewport(Application a){super(a);}
  @Override protected void onMeasure(int w,int h){int height=MeasureSpec.getSize(h);calls++;largest=Math.max(largest,height);offset=Math.min(offset,Math.max(0,800-height));setMeasuredDimension(MeasureSpec.getSize(w),height);}
 }
 public static void main(String[] args){
  Application app=new Application();app.macapkInit("fixture",null,null,null,new Resources(null,null,new Configuration()));
  RelativeLayout root=new RelativeLayout(app); View header=new View(app);header.setId(101); View footer=new View(app);footer.setId(102);
  RelativeLayout.LayoutParams top=new RelativeLayout.LayoutParams(-1,100);top.addRule(RelativeLayout.ALIGN_PARENT_TOP);root.addView(header,top);
  RelativeLayout.LayoutParams bottom=new RelativeLayout.LayoutParams(-1,100);bottom.addRule(RelativeLayout.ALIGN_PARENT_BOTTOM);root.addView(footer,bottom);
  Viewport content=new Viewport(app);content.setId(103);RelativeLayout.LayoutParams cp=new RelativeLayout.LayoutParams(-1,-1);cp.addRule(RelativeLayout.BELOW,101);cp.addRule(RelativeLayout.ABOVE,102);root.addView(content,cp);
  int w=View.MeasureSpec.makeMeasureSpec(400,View.MeasureSpec.EXACTLY),h=View.MeasureSpec.makeMeasureSpec(600,View.MeasureSpec.EXACTLY);
  root.measure(w,h);root.layout(0,0,400,600);
  if(content.getMeasuredHeight()!=400||content.largest!=400)throw new AssertionError("Unexpected transient height "+content.largest);
  content.offset=350;content.largest=0;root.measure(w,h);root.layout(0,0,400,600);
  if(content.offset!=350||content.largest!=400)throw new AssertionError("Scroll position was clamped during stable layout");
  h=View.MeasureSpec.makeMeasureSpec(750,View.MeasureSpec.EXACTLY);root.measure(w,h);root.layout(0,0,400,750);
  if(content.offset!=250)throw new AssertionError("Resize did not clamp to new range: "+content.offset);
  System.out.println("PASS: bounded viewport keeps its scroll position and clamps on resize");System.exit(0);
 }
}
