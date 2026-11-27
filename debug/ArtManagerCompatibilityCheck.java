import android.content.pm.PackageManager;
import android.content.pm.dex.ArtManager;
import android.os.ParcelFileDescriptor;
import com.macapk.loader.MacApkPackageManager;

public final class ArtManagerCompatibilityCheck {
    public static void main(String[] args) {
        PackageManager packages = new MacApkPackageManager("com.macapk.test");
        ArtManager art = packages.getArtManager();
        if (art.isRuntimeProfilingEnabled(ArtManager.PROFILE_APPS)
                || art.isRuntimeProfilingEnabled(ArtManager.PROFILE_BOOT_IMAGE)) {
            throw new AssertionError("The host JVM must not claim to provide ART profiles");
        }

        try {
            art.snapshotRuntimeProfile(ArtManager.PROFILE_APPS, "com.macapk.test", "/base.apk",
                    Runnable::run, new ArtManager.SnapshotRuntimeProfileCallback() {
                        @Override public void onSuccess(ParcelFileDescriptor profileReadFd) {
                            throw new AssertionError("An ART profile was unexpectedly returned");
                        }

                        @Override public void onError(int errorCode) {
                            throw new AssertionError("The call must reject disabled profiling directly");
                        }
                    });
            throw new AssertionError("A profile request must fail when ART profiling is disabled");
        } catch (IllegalStateException expected) {
            System.out.println("PASS: PackageManager exposes ArtManager with profiling disabled");
        }
    }
}
