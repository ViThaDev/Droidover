import android.app.Activity;
import android.content.Intent;
import com.macapk.gms.GoogleAccountSettingsActivity;
import com.macapk.gms.GoogleAccountsProvider;
import java.net.URLClassLoader;
import java.nio.file.Path;

public class AuthenticatorSettingsCompatibilityCheck {
    static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }
    static final class Caller extends Activity {
        Intent requested;
        public String getPackageName() { return GoogleAccountsProvider.AUTHENTICATOR_PACKAGE; }
        public void startActivity(Intent in) { requested = in; }
    }
    public static void main(String[] args) throws Exception {
        Caller caller = new Caller();
        try (URLClassLoader loader = new URLClassLoader(new java.net.URL[]{Path.of(args[0]).toUri().toURL()}, AuthenticatorSettingsCompatibilityCheck.class.getClassLoader())) {
            Class<?> callback = loader.loadClass("dsd");
            for (int branch : new int[]{3, 2}) {
                Object click = callback.getConstructor(Object.class, int.class).newInstance(caller, branch);
                callback.getMethod("a", android.view.View.class, Object.class).invoke(click, null, null);
                check(caller.requested != null, "actual callback starts settings");
                Intent routed = GoogleAccountSettingsActivity.route(caller, caller.requested);
                check(routed != null && routed.getComponent().getClassName().equals(GoogleAccountSettingsActivity.class.getName()), "actual callback resolves to settings bridge");
                check(routed.getAction().equals(caller.requested.getAction()), "action retained");
                check(caller.requested.getComponent() == null, "original request not mutated");
            }
        }
        Intent add = new Intent(android.provider.Settings.ACTION_ADD_ACCOUNT).putExtra("account_types", new String[]{"other"});
        check(GoogleAccountSettingsActivity.route(caller, add) == null, "other account types unchanged");
        add.putExtra("account_types", new String[]{"com.google"});
        Activity other = new Activity() { public String getPackageName() { return "other.app"; } };
        check(GoogleAccountSettingsActivity.route(other, add) == null, "other apps unchanged");
        check(GoogleAccountSettingsActivity.route(caller, new Intent("other.action")) == null, "other actions unchanged");
        System.out.println("PASS: actual Authenticator settings callbacks, narrow routing, original intents preserved");
    }
}
