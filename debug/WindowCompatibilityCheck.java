import android.app.*;
import android.content.res.*;
import android.graphics.*;
import android.view.*;
import android.widget.*;
import com.macapk.loader.*;

public final class WindowCompatibilityCheck {
    static void check(boolean ok, String why) { if (!ok) throw new AssertionError(why); }
    public static void main(String[] args) throws Exception {
        try { run(args); } catch (Throwable t) { t.printStackTrace(); System.exit(1); }
    }
    static void run(String[] args) throws Exception {
        Application app = new Application();
        Resources resources = new Resources(null, null, new Configuration());
        app.macapkInit("fixture", null, null, null, resources);
        int[] contentChanges = {0};
        Dialog dialog = new Dialog(app) {
            @Override public void onContentChanged() { contentChanges[0]++; }
        };
        dialog.setContentView(new FrameLayout(app));
        dialog.addContentView(new View(app), new ViewGroup.LayoutParams(10,10));
        check(contentChanges[0] == 2, "Dialog window content callbacks");
        FrameLayout root = new FrameLayout(app);
        TextView text = new TextView(app); text.setText("modal content"); root.addView(text);
        int[] events = {0,0,0};
        root.getViewTreeObserver().addOnGlobalLayoutListener(() -> events[0]++);
        root.getViewTreeObserver().addOnPreDrawListener(() -> { events[1]++; return true; });
        root.getViewTreeObserver().addOnDrawListener(() -> events[2]++);
        WindowManager.LayoutParams params = new WindowManager.LayoutParams();
        params.width = params.height = ViewGroup.LayoutParams.MATCH_PARENT;
        WindowOverlayStack.add(root, params);
        WindowOverlayStack.Layer layer = WindowOverlayStack.snapshot().get(0);
        WindowOverlayStack.measureAndLayout(layer, 200, 400);
        check(events[0] > 0 && root.getWidth() == 200, "Modal global layout after measurement");
        Bitmap bitmap = Bitmap.createBitmap(200,400,Bitmap.Config.ARGB_8888);
        WindowOverlayStack.drawWindow(new Canvas(bitmap), layer);
        check(events[1] > 0 && events[2] > 0, "Modal pre-draw and draw notifications");
        WindowOverlayStack.remove(root);
        FrameLayout fixedPanel = new FrameLayout(app);
        View anchored = new View(app);
        FrameLayout.LayoutParams anchorParams = new FrameLayout.LayoutParams(40, 30,
                Gravity.RIGHT | Gravity.BOTTOM);
        fixedPanel.addView(anchored, anchorParams);
        WindowManager.LayoutParams fixedParams = new WindowManager.LayoutParams();
        fixedParams.width = 896; fixedParams.height = 1832;
        WindowOverlayStack.add(fixedPanel, fixedParams);
        var fixedLayer = WindowOverlayStack.snapshot().get(0);
        for (int[] size : new int[][]{{896,1832}, {582,1188}, {896,1832}}) {
            WindowOverlayStack.measureAndLayout(fixedLayer, size[0], size[1]);
            check(fixedPanel.getMeasuredWidth() == size[0]
                    && fixedPanel.getMeasuredHeight() == size[1], "Panel measured at current window size");
            check(anchored.getRight() == size[0] && anchored.getBottom() == size[1],
                    "Panel content remains visible through shrinking and enlarging");
        }
        WindowOverlayStack.remove(fixedPanel);
        FrameLayout firstWindow = new FrameLayout(app), secondWindow = new FrameLayout(app);
        View movingChild = new View(app);
        firstWindow.addView(movingChild);
        var firstObserver = movingChild.getViewTreeObserver();
        final int[] separateEvents = {0,0};
        firstObserver.addOnGlobalLayoutListener(() -> separateEvents[0]++);
        firstWindow.removeView(movingChild);
        secondWindow.addView(movingChild);
        var secondObserver = movingChild.getViewTreeObserver();
        secondObserver.addOnGlobalLayoutListener(() -> separateEvents[1]++);
        check(firstObserver.isAlive() && firstObserver != secondObserver,
            "Reparenting must not kill or steal the previous window's observer");
        firstObserver.dispatchOnGlobalLayout();
        check(separateEvents[0] == 1 && separateEvents[1] == 0, "Activity observer stays independent");
        secondObserver.dispatchOnGlobalLayout();
        check(separateEvents[0] == 1 && separateEvents[1] == 1, "Dialog observer stays independent");
        LayoutInflater inflater = LayoutInflater.from(app);
        var method = LayoutInflater.class.getDeclaredMethod("applyKnownWidgetIntrinsicSize", View.class,String.class,boolean.class);
        method.setAccessible(true);
        FrameLayout real = new FrameLayout(app);
        method.invoke(inflater, real, "com.google.android.material.appbar.AppBarLayout", false);
        check(real.getMinimumHeight() == 0, "No synthetic minimum for real app bar");
        method.invoke(inflater, real, "com.google.android.material.appbar.AppBarLayout", true);
        check(real.getMinimumHeight() == 112, "Placeholder fallback preserved");
        if (args.length > 0) {
            ResourceIndex index = new ResourceIndex(new Configuration(), args[0]);
            check(index.pathFor(0x7f030038).startsWith("r/"), "Optimized resource ZIP path");
            try (var stream = index.openRaw(0x7f030038)) {
                String xml = new String(stream.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
                check(xml.contains("ContentFrameLayout") || xml.contains("FitWindowsLinearLayout"), "Real Xiaomi compiled layout decoded");
            }
            try (var stream = index.openRaw(0x7f0303c4)) {
                String xml = new String(stream.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
                check(xml.contains("layout_constraintTop_toTopOf=\"0\""), "Compiled parent enum stays numeric");
            }
            if (args.length > 1) {
                var loader = new AppClassLoader(new java.net.URL[]{java.nio.file.Path.of(args[1]).toUri().toURL()},
                    WindowCompatibilityCheck.class.getClassLoader(), "com.xiaomi.smarthome",
                    new java.io.File("test-runs/checks"), new java.io.File("test-runs/checks"), args[0]);
                app.macapkSetClassLoader(loader);
                Thread.currentThread().setContextClassLoader(loader);
                Resources.macapkSetResourceIndex(index);
                // Exercise the real optimized layout and bundled constraint solver;
                // unrelated Xiaomi widgets require its full native application boot.
                var factory = javax.xml.parsers.DocumentBuilderFactory.newInstance();
                factory.setNamespaceAware(true);
                var document = factory.newDocumentBuilder().parse(index.openRaw(0x7f0303c4));
                var constraintElement = document.getElementsByTagName("androidx.constraintlayout.widget.ConstraintLayout").item(0);
                int fixtureChild=0;
                for(var node=constraintElement.getFirstChild();node!=null;node=node.getNextSibling()) {
                    if(!(node instanceof org.w3c.dom.Element element)) continue;
                    while(element.hasChildNodes()) element.removeChild(element.getFirstChild());
                    document.renameNode(element,null,"View");
                    element.setAttributeNS("http://schemas.android.com/apk/res/android","android:layout_height",
                        fixtureChild++ < 2 ? "100dp" : "0dp");
                }
                var inflate = LayoutInflater.class.getDeclaredMethod("macapkInflateDocument",
                    org.w3c.dom.Document.class,ViewGroup.class,boolean.class,int.class);
                inflate.setAccessible(true);
                ViewGroup consent = (ViewGroup) inflate.invoke(LayoutInflater.from(app),document,null,false,0x7f0303c4);
                consent.measure(View.MeasureSpec.makeMeasureSpec(896,View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(1832,View.MeasureSpec.EXACTLY));
                consent.layout(0,0,896,1832);
                ViewGroup constraints = (ViewGroup)consent.getChildAt(0);
                View header = constraints.getChildAt(0), footer = constraints.getChildAt(1);
                check(header.getBottom() <= footer.getTop(), "Consent header and footer must not overlap: "
                    + header.getBottom() + " > " + footer.getTop());
            }
        }
        System.out.println("Window callbacks, modal traversal, app-bar sizing and optimized resources passed");
    }
}
