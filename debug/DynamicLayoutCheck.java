import android.app.Application;
import android.content.res.*;
import android.view.*;
import android.widget.*;
public class DynamicLayoutCheck {
 static class Row extends View {
  int height=40, measures,layouts; boolean grow;
  Row(Application app){super(app);}
  protected void onMeasure(int w,int h){measures++;setMeasuredDimension(100,height);}
  protected void onLayout(boolean c,int l,int t,int r,int b){layouts++;if(grow){grow=false;height=90;requestLayout();}}
 }
 public static void main(String[] args){
  Application app=new Application();app.macapkInit("fixture",null,null,null,new Resources(null,null,new Configuration()));
  LinearLayout list=new LinearLayout(app);list.setOrientation(1);
  Row row=new Row(app); View next=new View(app);
  list.addView(row,new LinearLayout.LayoutParams(100,-2));list.addView(next,new LinearLayout.LayoutParams(100,30));
  int w=View.MeasureSpec.makeMeasureSpec(100,View.MeasureSpec.EXACTLY),h=View.MeasureSpec.makeMeasureSpec(500,View.MeasureSpec.AT_MOST);
  list.measure(w,h);list.layout(0,0,100,list.getMeasuredHeight());
  int m=row.measures,l=row.layouts;
  list.measure(w,h);list.layout(0,0,100,list.getMeasuredHeight());
  if(row.measures!=m||row.layouts!=l)throw new AssertionError("Stable traversal repeated layout");
  row.grow=true;row.requestLayout();list.measure(w,h);list.layout(0,0,100,list.getMeasuredHeight());
  if(!list.isLayoutRequested())throw new AssertionError("Layout-time request lost");
  list.measure(w,h);list.layout(0,0,100,list.getMeasuredHeight());
  if(next.getTop()!=90)throw new AssertionError("Following row did not move: "+next.getTop());
  row.setLayoutParams(new LinearLayout.LayoutParams(100,120));
  if(!list.isLayoutRequested())throw new AssertionError("Layout parameter change lost");
  System.out.println("PASS: stable measurement, dynamic heights, layout-time requests and parameter changes");System.exit(0);
 }
}
