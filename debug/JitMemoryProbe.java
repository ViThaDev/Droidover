/** Run with the Mac JDK: java JitMemoryProbe /absolute/path/to/probe.dylib. */
public final class JitMemoryProbe {
    private static native void probe();
    public static void main(String[] args) {
        System.load(args[0]);
        probe();
    }
}
