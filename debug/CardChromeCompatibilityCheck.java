import android.app.Application;
import android.content.res.*;
import android.graphics.*;
import android.widget.FrameLayout;

/** An app-owned CardView suffix must not acquire a synthetic white fill or clip. */
public final class CardChromeCompatibilityCheck {
    static final class CustomCardView extends FrameLayout {
        CustomCardView(Application app) { super(app); setWillNotDraw(false); }
        @Override protected void onDraw(Canvas canvas) {
            Paint paint = new Paint(); paint.setAntiAlias(true); paint.setColor(0x20ffffff);
            canvas.drawRoundRect(new RectF(0,0,getWidth(),getHeight()),20,20,paint);
        }
    }
    public static void main(String[] args) {
        Application app = new Application();
        app.macapkInit("fixture",null,null,null,new Resources(null,null,new Configuration()));
        Bitmap image = Bitmap.createBitmap(100,50,Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(image); canvas.drawColor(0xff303030);
        CustomCardView card = new CustomCardView(app); card.layout(0,0,100,50); card.draw(canvas);
        int center=image.getPixel(50,25), corner=image.getPixel(0,0);
        if(center != 0xff4a4a4a || corner != 0xff303030)
            throw new AssertionError("Custom card changed by synthetic chrome: "
                +Integer.toHexString(center)+" "+Integer.toHexString(corner));
        System.out.println("Custom rounded card transparency and corners passed");
    }
}
