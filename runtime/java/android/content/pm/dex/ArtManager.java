package android.content.pm.dex;

import android.os.ParcelFileDescriptor;
import java.util.concurrent.Executor;

/** Mac.apk runs converted code on a JVM and does not produce Android ART profiles. */
public final class ArtManager {
    public static final int PROFILE_APPS = 0;
    public static final int PROFILE_BOOT_IMAGE = 1;

    public boolean isRuntimeProfilingEnabled(int profileType) {
        if (profileType != PROFILE_APPS && profileType != PROFILE_BOOT_IMAGE) {
            throw new IllegalArgumentException("Invalid profile type: " + profileType);
        }
        return false;
    }

    public void snapshotRuntimeProfile(int profileType, String packageName, String codePath,
            Executor executor, SnapshotRuntimeProfileCallback callback) {
        isRuntimeProfilingEnabled(profileType);
        throw new IllegalStateException("ART runtime profiling is disabled");
    }

    public abstract static class SnapshotRuntimeProfileCallback {
        public abstract void onSuccess(ParcelFileDescriptor profileReadFd);
        public abstract void onError(int errorCode);
    }
}
