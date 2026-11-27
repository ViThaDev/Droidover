package android.app.sdksandbox;

public final class SdkSandboxManager {
    public static final int SDK_SANDBOX_STATE_DISABLED = 0;

    private SdkSandboxManager() {}

    public static int getSdkSandboxState() { return SDK_SANDBOX_STATE_DISABLED; }
}
