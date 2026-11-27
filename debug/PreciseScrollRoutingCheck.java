package com.macapk.loader;
import android.app.Activity;
import android.content.res.*;
import android.view.*;
public final class PreciseScrollRoutingCheck {
 static final class Target extends Activity {
  String name;int generic,touch;float v,h;
  final Resources resources=new Resources(null,null,new Configuration());
  Target(String name){this.name=name;}
  public String getPackageName(){return name;}
  public Resources getResources(){return resources;}
  public boolean dispatchGenericMotionEvent(MotionEvent event){
   if(event.getAction()!=MotionEvent.ACTION_SCROLL)throw new AssertionError("not a scroll event");
   generic++;v+=event.getAxisValue(MotionEvent.AXIS_VSCROLL);h+=event.getAxisValue(MotionEvent.AXIS_HSCROLL);return true;
  }
  public boolean dispatchTouchEvent(MotionEvent event){touch++;return true;}
 }
 public static void main(String[] args) throws Exception {
  for(String field:new String[]{"sRealW","sRealH"}){var f=DisplayConfig.class.getDeclaredField(field);f.setAccessible(true);f.setInt(null,400);}
  Target target=new Target(com.macapk.gms.GoogleAccountsProvider.AUTHENTICATOR_PACKAGE);ActivityHost.push(target);
  TouchDispatcher dispatcher=new TouchDispatcher();
  if(!dispatcher.dispatchPreciseScroll(10,20,100,200,.25f,-.5f,1,false))throw new AssertionError("not routed");
  dispatcher.dispatchPreciseScroll(10,20,100,200,.25f,-.5f,2,true);
  if(target.generic!=2||target.touch!=0)throw new AssertionError("momentum lost or generated touch");
  ViewConfiguration c=ViewConfiguration.get(target);float scale=TouchDispatcher.macapkBackingScale();
  if(Math.abs(target.v-(-scale/c.getScaledVerticalScrollFactor()))>1e-6 || Math.abs(target.h-(-.5f*scale/c.getScaledHorizontalScrollFactor()))>1e-6)throw new AssertionError("distance/sign scaling");
  target.name="other.app";
  if(dispatcher.dispatchPreciseScroll(0,0,100,100,1,1,1,false))throw new AssertionError("other app changed");
  System.out.println("PASS: fractional trackpad and momentum routing, exact factor conversion, no touch/click, other apps unchanged");System.exit(0);
 }
}
