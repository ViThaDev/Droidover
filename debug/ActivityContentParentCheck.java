import android.app.Activity;
import android.view.View;
import android.view.ViewGroup;
import java.lang.reflect.Method;

/** Verify the real content installation tree without creating a native window. */
public final class ActivityContentParentCheck {
    public static void main(String[] args) throws Exception {
        Activity activity = new Activity();
        Object window = activity.getWindow();
        Method install = window.getClass().getDeclaredMethod("macapkActivityContentRootFor", View.class);
        install.setAccessible(true);
        View first = new View(activity);
        View root = (View) install.invoke(window, first);
        ViewGroup frame = root.findViewById(android.R.id.content);
        if (root == first || frame == null || first.getParent() != frame || frame.getChildCount() != 1)
            throw new AssertionError("Activity content must have the window content frame as its parent");
        if (install.invoke(window, first) != root || frame.getChildCount() != 1)
            throw new AssertionError("Reinstalling current content must not duplicate it");
        View second = new View(activity);
        if (install.invoke(window, second) != root || first.getParent() != null
                || second.getParent() != frame || frame.getChildCount() != 1)
            throw new AssertionError("Replacement must preserve decor and replace the old child");
        if (install.invoke(window, root) != root)
            throw new AssertionError("Restoring the installed decor must not reparent it");
        System.out.println("PASS: window content parent, replacement, repeated install and decor restoration");
    }
}
