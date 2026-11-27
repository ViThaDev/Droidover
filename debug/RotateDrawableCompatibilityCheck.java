import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.RotateDrawable;
import java.lang.reflect.Field;

/** Executable compatibility checks, including the unchanged app's initializer. */
public final class RotateDrawableCompatibilityCheck {
    static void check(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }
    static final class Child extends Drawable {
        int draws;
        public void draw(Canvas canvas) { draws++; }
        public void setAlpha(int alpha) {}
        public void setColorFilter(ColorFilter filter) {}
        public int getOpacity() { return -3; }
        public ConstantState getConstantState() {
            return new ConstantState() {
                public Drawable newDrawable() { return new Child(); }
                public int getChangingConfigurations() { return 0; }
            };
        }
    }
    static final class RecordingCanvas extends Canvas {
        float degrees, x, y;
        int restored;
        public int save() { return 7; }
        public void rotate(float d, float px, float py) { degrees=d; x=px; y=py; }
        public void restoreToCount(int count) { restored=count; }
    }
    public static void main(String[] args) throws Exception {
        Child child = new Child();
        RotateDrawable original = new RotateDrawable(child);
        original.setBounds(10, 20, 110, 220);
        original.setFromDegrees(10);
        original.setToDegrees(110);
        original.setLevel(5000);
        RecordingCanvas canvas = new RecordingCanvas();
        original.draw(canvas);
        check(canvas.degrees == 60 && canvas.x == 60 && canvas.y == 120,
              "level interpolation and relative pivots");
        check(child.draws == 1 && canvas.restored == 7, "child draw and restore");
        original.setPivotXRelative(false);
        original.setPivotX(4);
        original.draw(canvas);
        check(canvas.x == 14, "absolute pivot");
        Field state = RotateDrawable.class.getDeclaredField("mState");
        state.setAccessible(true);
        check(state.get(original).getClass().getSimpleName().equals("RotateState"),
              "Android-compatible reflected state");
        Field angle = state.get(original).getClass().getDeclaredField("mCurrentDegrees");
        angle.setAccessible(true);
        angle.setFloat(state.get(original), 23);
        original.draw(canvas);
        check(canvas.degrees == 23, "reflection changes real rendering state");
        RotateDrawable clone = (RotateDrawable) original.getConstantState().newDrawable();
        check(clone != original && clone.getDrawable() != child, "independent instances");
        check(clone.getToDegrees() == 110 && clone.getPivotX() == 4, "cloned settings");
        clone.mutate();
        clone.setToDegrees(300);
        check(original.getToDegrees() == 110, "mutation isolates constant state");
        check(clone.mutate() == clone, "mutation is idempotent");
        if (args.length > 0) {
            // ih.a is the real library initializer that failed in Tata Power.
            Class.forName("ih.a");
            System.out.println("PASS: unchanged Tata Power button-library initializer");
        }
        System.out.println("PASS: rotation, pivots, child drawing, reflection, cloning, mutation");
    }
}
