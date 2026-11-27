import android.app.Application;
import android.content.Context;
import java.io.File;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

public final class ApplicationContextCacheCheck {
    public static void main(String[] args) throws Exception {
        var app = new Application() {
            @Override public File getDataDir() { return new File(args[0]); }
        };
        var worker = new FutureTask<>(() -> {
            var service = app.getSystemService(Context.POWER_SERVICE);
            var prefs = app.getSharedPreferences("startup", Context.MODE_PRIVATE);
            if (service == null || service != app.getSystemService(Context.POWER_SERVICE)
                    || prefs == null || prefs != app.getSharedPreferences("startup", Context.MODE_PRIVATE)) {
                throw new AssertionError("Service and preferences lookups must reuse their cached objects");
            }
            return null;
        });
        synchronized (app) {
            new Thread(worker, "app-startup-worker").start();
            worker.get(3, TimeUnit.SECONDS);
        }
        System.out.println("PASS: application workers can fetch preferences and services during startup");
    }
}
