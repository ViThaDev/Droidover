import android.app.Application;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.graphics.Bitmap;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;

/** An asynchronously installed bitmap must cause a previously empty view to remeasure. */
public final class ImageBitmapLayoutCheck {
    public static void main(String[] args) {
        Application app = new Application();
        app.macapkInit("fixture", null, null, null, new Resources(null, null, new Configuration()));
        FrameLayout parent = new FrameLayout(app);
        ImageView image = new ImageView(app);
        image.setAdjustViewBounds(true);
        parent.addView(image, new FrameLayout.LayoutParams(-1, -2));
        int width = View.MeasureSpec.makeMeasureSpec(100, View.MeasureSpec.EXACTLY);
        int height = View.MeasureSpec.makeMeasureSpec(200, View.MeasureSpec.AT_MOST);
        parent.measure(width, height);
        parent.layout(0, 0, 100, parent.getMeasuredHeight());
        if (image.getHeight() != 0) throw new AssertionError("initial empty image must have zero height");
        Bitmap bitmap = Bitmap.createBitmap(40, 40, Bitmap.Config.ARGB_8888);
        image.setImageBitmap(bitmap);
        if (!image.isLayoutRequested() || !parent.isLayoutRequested())
            throw new AssertionError("bitmap update did not request parent layout");
        parent.measure(width, height);
        parent.layout(0, 0, 100, parent.getMeasuredHeight());
        if (image.getHeight() != 100 || image.getDrawable() == null || image.getDrawingCache() != bitmap)
            throw new AssertionError("bitmap did not receive aspect-correct layout: " + image.getHeight());
        image.setImageBitmap(null);
        if (!image.isLayoutRequested() || image.getDrawable() != null || image.getDrawingCache() != null)
            throw new AssertionError("clearing the bitmap must also request layout");
        System.out.println("PASS: late bitmap and clearing it request layout and update dimensions");
        System.exit(0);
    }
}
