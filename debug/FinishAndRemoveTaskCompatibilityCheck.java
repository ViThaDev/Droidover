import android.app.Activity;
import com.macapk.loader.ActivityHost;
import java.lang.reflect.Field;
import java.util.Deque;

/** Exercises the activity override pattern used by Xiaomi's purifier screen. */
public final class FinishAndRemoveTaskCompatibilityCheck {
    static class PluginActivity extends Activity {
        int calls;
        @Override public void finish() {
            if (++calls > 1) throw new AssertionError("recursive finish override");
            finishAndRemoveTask();
        }
    }
    static void check(boolean condition, String why) {
        if (!condition) throw new AssertionError(why);
    }
    @SuppressWarnings("unchecked")
    public static void main(String[] args) throws Exception {
        Field field = ActivityHost.class.getDeclaredField("stack");
        field.setAccessible(true);
        Deque<Activity> stack = (Deque<Activity>) field.get(null);
        Activity root = new Activity();
        PluginActivity plugin = new PluginActivity();
        stack.push(root);
        stack.push(plugin);
        plugin.finish();
        check(plugin.calls == 1 && plugin.isFinishing(), "plugin finishes once");
        check(!root.isFinishing() && stack.size() == 1 && stack.peek() == root,
                "non-root finish restores and preserves the root");
        plugin.finishAndRemoveTask();
        check(stack.size() == 1 && !root.isFinishing(), "repeated finish remains harmless");
        ActivityHost.macapkFinishAndRemoveTask(root);
        check(root.isFinishing() && stack.isEmpty(), "root finish still removes the task");
        System.out.println("PASS: overridden finish, repeated finish and root task removal");
        System.exit(0);
    }
}
