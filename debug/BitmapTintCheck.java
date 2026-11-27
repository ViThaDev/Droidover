import android.app.Application;
import android.content.res.*;
import android.graphics.*;
import android.graphics.drawable.*;
import android.widget.ImageView;
public final class BitmapTintCheck {
 static void check(int actual,int expected,String message) {
  if(actual!=expected) throw new AssertionError(message+" got "+Integer.toHexString(actual)+" expected "+Integer.toHexString(expected));
 }
 public static void main(String[] args) {
  Application app=new Application(); app.macapkInit("fixture",null,null,null,new Resources(null,null,new Configuration()));
  Bitmap source=Bitmap.createBitmap(4,4,Bitmap.Config.ARGB_8888); source.eraseColor(0xff000000);
  BitmapDrawable drawable=new BitmapDrawable(source); drawable.setTint(0xffbbccff); drawable.setBounds(0,0,8,8);
  Bitmap output=Bitmap.createBitmap(8,8,Bitmap.Config.ARGB_8888);
  drawable.draw(new Canvas(output)); check(output.getPixel(4,4),0xffbbccff,"Drawable tint");
  drawable.setColorFilter(new PorterDuffColorFilter(0xff00ff00,PorterDuff.Mode.SRC_IN));
  output.eraseColor(0); drawable.draw(new Canvas(output)); check(output.getPixel(4,4),0xff00ff00,"Explicit filter wins");
  drawable.setColorFilter(null);
  for(ImageView.ScaleType type:ImageView.ScaleType.values()) {
   ImageView view=new ImageView(app); view.setScaleType(type); view.setImageDrawable(drawable); view.layout(0,0,8,8);
   output.eraseColor(0); view.draw(new Canvas(output)); check(output.getPixel(2,2),0xffbbccff,"ImageView tint "+type);
   view.setColorFilter(0xffee1122,PorterDuff.Mode.SRC_IN);
   output.eraseColor(0); view.draw(new Canvas(output)); check(output.getPixel(2,2),0xffee1122,"ImageView filter "+type);
   view.clearColorFilter(); drawable.setTint(0xffbbccff);
  }
  drawable.setTint(0); output.eraseColor(0); drawable.draw(new Canvas(output)); check(output.getPixel(4,4),0,"Transparent tint");
  ColorStateList selector=new ColorStateList(new int[][]{{android.R.attr.state_enabled},{}},new int[]{0xff123456,0xffabcdef});
  drawable.setTintList(selector); drawable.setState(new int[]{android.R.attr.state_enabled}); output.eraseColor(0); drawable.draw(new Canvas(output));check(output.getPixel(4,4),0xff123456,"Enabled tint");
  drawable.setState(new int[0]);output.eraseColor(0);drawable.draw(new Canvas(output));check(output.getPixel(4,4),0xffabcdef,"Disabled tint");
  System.out.println("PASS: bitmap drawable and ImageView tint, all scale types, explicit filters, transparency and state");
 }
}
