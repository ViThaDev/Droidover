import android.app.Application;
import android.content.res.*;
import android.graphics.*;
import android.graphics.drawable.Drawable;
import android.widget.ImageView;
import com.macapk.loader.*;
import java.io.File;
import java.nio.file.Path;

/** Render unchanged APK animations through ImageView and compare with intrinsic-space rendering. */
public final class XiaomiIconCompatibilityCheck {
    static void check(boolean ok, String why) { if (!ok) throw new AssertionError(why); }
    static Bitmap render(ImageView image, int w, int h) {
        image.measure(android.view.View.MeasureSpec.makeMeasureSpec(w, 0x40000000),
                android.view.View.MeasureSpec.makeMeasureSpec(h, 0x40000000));
        image.layout(0, 0, w, h);
        Bitmap b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        image.draw(new Canvas(b));
        return b;
    }
    public static void main(String[] args) throws Exception {
        try { run(args); System.exit(0); }
        catch (Throwable t) { t.printStackTrace(); System.exit(1); }
    }
    static void run(String[] args) throws Exception {
        Application app = new Application();
        Resources res = new Resources(null, null, new Configuration());
        app.macapkInit("fixture", null, null, null, res);
        Drawable intrinsicOnly = new Drawable() {
            public int getIntrinsicWidth() { return 156; }
            public int getIntrinsicHeight() { return 156; }
            public void draw(Canvas c) { Paint p = new Paint(); p.setColor(0xffee2233); c.drawRect(60,60,120,120,p); }
            public void setAlpha(int a) {} public void setColorFilter(ColorFilter f) {}
            public int getOpacity() { return -3; }
        };
        ImageView image = new ImageView(app);
        image.setImageDrawable(intrinsicOnly);
        Bitmap scaled = render(image,52,52);
        check(scaled.getPixel(30,30) == 0xffee2233 && scaled.getPixel(10,10) == 0,
                "Intrinsic-space icon scales into its view instead of clipping");
        var index = new ResourceIndex(new Configuration(),args[0]);
        try (var loader = new AppClassLoader(new java.net.URL[]{Path.of(args[1]).toUri().toURL()},
                XiaomiIconCompatibilityCheck.class.getClassLoader(), "com.xiaomi.smarthome",
                new File("test-runs/checks"),new File("test-runs/checks"),args[0])) {
            app.macapkSetClassLoader(loader);
            Thread.currentThread().setContextClassLoader(loader);
            Class<?> factory = loader.loadClass("com.airbnb.lottie.LottieCompositionFactory");
            Class<?> composition = loader.loadClass("com.airbnb.lottie.LottieComposition");
            Class<?> drawableClass = loader.loadClass("com.airbnb.lottie.LottieDrawable");
            for (int id : new int[]{0x7f060007,0x7f06001d,0x7f06002c}) {
                Object result = factory.getMethod("fromJsonInputStreamSync",java.io.InputStream.class,String.class)
                        .invoke(null,index.openRaw(id),null);
                Object comp = result.getClass().getMethod("getValue").invoke(result);
                check(comp != null,"Actual Xiaomi composition parses: " + Integer.toHexString(id));
                for (float progress : new float[]{0f,1f}) {
                    Drawable d = (Drawable)drawableClass.getConstructor().newInstance();
                    drawableClass.getMethod("setComposition",composition).invoke(d,comp);
                    drawableClass.getMethod("setProgress",float.class).invoke(d,progress);
                    ImageView realIcon = new ImageView(app);
                    realIcon.setImageDrawable(d);
                    Bitmap actual = render(realIcon,52,52);
                    Bitmap expected = Bitmap.createBitmap(52,52,Bitmap.Config.ARGB_8888);
                    Canvas c = new Canvas(expected);
                    d.setBounds(0,0,d.getIntrinsicWidth(),d.getIntrinsicHeight());
                    c.scale(52f/d.getIntrinsicWidth(),52f/d.getIntrinsicHeight());
                    d.draw(c);
                    int ink = 0;
                    for (int y=0;y<52;y++) for(int x=0;x<52;x++) {
                        check(actual.getPixel(x,y)==expected.getPixel(x,y),"Complete animation fitted at " + x+","+y);
                        if ((actual.getPixel(x,y)>>>24)!=0) ink++;
                    }
                    check(ink > 40,"Animation contains visible artwork");
                }
            }
        }
        System.out.println("PASS: intrinsic-space icon and six unchanged Xiaomi animation frames fit completely");
    }
}
