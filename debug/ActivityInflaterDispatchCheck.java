import android.app.Activity;
import android.content.Context;
import android.util.AttributeSet;
import android.view.ContextThemeWrapper;
import android.view.LayoutInflater;
import android.view.View;

/** Activity-supplied XML views must survive themed inflater cloning. */
public final class ActivityInflaterDispatchCheck {
    static final class Host extends Activity {
        final View supplied = new View(this);
        Context seen;
        @Override public View onCreateView(View parent, String name, Context context, AttributeSet attrs) {
            if (!"fixture.fragment".equals(name)) return null;
            seen = context;
            return supplied;
        }
    }
    public static void main(String[] args) {
        Host host = new Host();
        LayoutInflater original = LayoutInflater.from(host);
        if (original.getPrivateFactory().onCreateView(null, "fixture.fragment", host, null) != host.supplied)
            throw new AssertionError("Activity's virtual factory was not called");
        ContextThemeWrapper themed = new ContextThemeWrapper(host, 0);
        LayoutInflater clone = LayoutInflater.from(themed);
        if (clone.getPrivateFactory().onCreateView(null, "fixture.fragment", themed, null) != host.supplied
                || host.seen != themed)
            throw new AssertionError("Themed inflater lost its Activity factory or view context");
        if (original.getPrivateFactory().onCreateView(null, "ordinary", host, null) != null)
            throw new AssertionError("Unclaimed view should fall through to default inflation");
        System.out.println("PASS: Activity XML view dispatch, themed clones and default fallback");
    }
}
