package android.webkit;

import android.app.Application;
import android.content.Context;
import android.view.View;
import android.widget.FrameLayout;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.Map;

/** Exercise Java-to-native placement across a same-size activity restoration.
 *  The native fixture records host selection, without WebKit or user data. */
public final class WebViewHostRestoreCheck {
    private static final Map<Integer, int[]> frames = new HashMap<>();
    private static int host = 1;
    public static void record(int id, int w, int h, boolean visible) {
        frames.put(id, new int[]{host, w, h, visible ? 1 : 0});
    }
    private static Field field(String name) throws Exception {
        Field f = WebView.class.getDeclaredField(name); f.setAccessible(true); return f;
    }
    private static int id(WebView view) throws Exception { return field("macapkViewId").getInt(view); }
    private static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }
    private static FrameLayout tree(Context activity, WebView child) {
        FrameLayout root = new FrameLayout(activity);
        root.addView(child, new FrameLayout.LayoutParams(-1, -1));
        root.measure(View.MeasureSpec.makeMeasureSpec(640, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(800, View.MeasureSpec.EXACTLY));
        root.layout(0, 0, 640, 800);
        root.macapkDispatchAttachedToWindow();
        return root;
    }
    public static void main(String[] args) throws Exception {
        System.load(new java.io.File(args[0]).getAbsolutePath());
        Application activity = new Application() {
            private final android.content.res.Resources resources = new android.content.res.Resources(
                    null, new android.util.DisplayMetrics(), new android.content.res.Configuration());
            @Override public android.content.res.Resources getResources() { return resources; }
        };
        WebView current = new WebView(activity), background = new WebView(activity);
        FrameLayout root = tree(activity, current), covered = tree(new Application(), background);
        field("macapkPeerCreated").setBoolean(current, true);
        field("macapkPeerCreated").setBoolean(background, true);
        check(current.isAttachedToWindow() && current.isShown() && current.getWidth() == 640,
                "Fixture page must be attached, shown and measured");
        Method push = WebView.class.getDeclaredMethod("macapkPushFrame", boolean.class);
        push.setAccessible(true);
        WebView.macapkRenderHostChanged(covered);
        WebView.macapkRenderHostChanged(root);
        check(frames.get(id(current))[3] == 1, "Attached visible page is placed");
        host = 2;
        push.invoke(current, false);
        check(frames.get(id(current))[0] == 1, "Same-size frame cache alone retains the old host");
        WebView.macapkRenderHostChanged(root);
        check(frames.get(id(current))[0] == 2 && frames.get(id(current))[3] == 1,
                "Explicit restoration places the existing page on the new host without a draw");
        check(frames.get(id(background))[0] == 1, "Covered activity is not moved");
        current.setVisibility(View.INVISIBLE);
        WebView.macapkRenderHostChanged(root);
        check(frames.get(id(current))[3] == 0, "App-requested invisibility is preserved");
        current.setVisibility(View.VISIBLE);
        root.macapkDispatchDetachedFromWindow();
        host = 3;
        WebView.macapkRenderHostChanged(root);
        check(frames.get(id(current))[0] != 3 && frames.get(id(current))[3] == 0,
                "Detached tree stays hidden");
        root.macapkDispatchAttachedToWindow();
        push.invoke(current, false);
        check(frames.get(id(current))[0] == 3 && frames.get(id(current))[3] == 1,
                "Reattached page places itself at its existing bounds");
        host = 4;
        field("macapkDestroyed").setBoolean(current, true);
        WebView.macapkRenderHostChanged(root);
        check(frames.get(id(current))[0] == 3, "Destroyed page is not restored");
        WebView fresh = new WebView(activity);
        WebView.macapkRenderHostChanged(tree(activity, fresh));
        check(!field("macapkPeerCreated").getBoolean(fresh), "Notification does not create a native page");
        WebView.macapkRenderHostChanged(null);
        System.out.println("PASS: unchanged bounds rehost without a draw; background, hidden, detached, destroyed and uncreated pages preserve their state");
    }
}
