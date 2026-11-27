/** Reproduce Boot's guest-facing properties while exercising the actual packaged stack. */
public final class Http2AndroidFixtureRunner {
 public static void main(String[] args) throws Exception {
  System.setProperty("java.vm.name","Dalvik");
  System.setProperty("java.vendor","The Android Project");
  System.setProperty("java.runtime.name","Android Runtime");
  System.setProperty("os.name","Linux");System.setProperty("os.arch","aarch64");System.setProperty("os.version","5.10.0");
  com.macapk.transport.DuplexTransportCheck.main(args);
  if(!"Dalvik".equals(System.getProperty("java.vm.name"))) throw new AssertionError("global guest properties changed");
  System.out.println("PASS: TLS/HTTP2 tests under Boot's Android properties; guest properties preserved");
 }
}
