package android.app;

import android.content.Intent;
import android.os.Bundle;
import android.view.Window;

/** Legacy Android activity-group manager. Its type is still used in method
 *  signatures inspected by lifecycle observers, even by apps that use no
 *  embedded activities. An empty manager has no current child or saved state.
 *  Embedded activity windows are not supported by this host yet. */
@Deprecated
public class LocalActivityManager {
    private boolean created;
    public LocalActivityManager(Activity parent, boolean singleMode) { }
    public void dispatchCreate(Bundle state) { created = true; }
    public void dispatchResume() { }
    public void dispatchPause(boolean finishing) { }
    public void dispatchStop() { }
    public void dispatchDestroy(boolean finishing) { created = false; }
    public Activity getActivity(String id) { return null; }
    public Activity getCurrentActivity() { return null; }
    public String getCurrentId() { return null; }
    public Bundle saveInstanceState() { return null; }
    public void removeAllActivities() { }
    public Window destroyActivity(String id, boolean finish) { return null; }
    public Window startActivity(String id, Intent intent) {
        if (!created) throw new IllegalStateException("Activities can't be added until dispatchCreate() is called");
        throw new UnsupportedOperationException("Embedded activity windows are not supported by this host");
    }
}
