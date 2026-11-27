package com.macapk.loader;
import android.app.Application;import android.content.res.*;import android.view.*;import android.widget.*;import android.graphics.Rect;
public final class PreciseScrollTargetCheck {
 static class Root extends FrameLayout{Root(Application a){super(a);}public boolean getGlobalVisibleRect(Rect r){r.set(0,0,200,300);return true;}}
 static class ListView extends ScrollView{ListView(Application a){super(a);}public boolean getGlobalVisibleRect(Rect r){r.set(0,0,200,300);return true;}public boolean canScrollVertically(int direction){return false;}}
 static class Decoration extends View{Decoration(Application a){super(a);}public boolean getGlobalVisibleRect(Rect r){r.set(0,0,200,300);return true;}}
 public static void main(String[] args)throws Exception{
  for(String field:new String[]{"sRealW","sRealH"}){var f=DisplayConfig.class.getDeclaredField(field);f.setAccessible(true);f.setInt(null,400);}
  Application a=new Application();a.macapkInit("fixture",null,null,null,new Resources(null,null,new Configuration()));
  Root root=new Root(a);root.addView(new ListView(a));Decoration overlay=new Decoration(a);root.addView(overlay);
  var method=TouchDispatcher.class.getDeclaredMethod("preciseListAtTop",View.class,float.class,float.class);method.setAccessible(true);
  if(!(Boolean)method.invoke(null,root,50f,50f))throw new AssertionError("decoration hides top list");
  overlay.setClickable(true);if((Boolean)method.invoke(null,root,50f,50f))throw new AssertionError("refresh starts behind a button");
  overlay.setAlpha(0);if(!(Boolean)method.invoke(null,root,50f,50f))throw new AssertionError("invisible scrim hides top list");
  System.out.println("PASS: refresh hits list through decoration/transparent scrims and respects real buttons");System.exit(0);
 }
}
