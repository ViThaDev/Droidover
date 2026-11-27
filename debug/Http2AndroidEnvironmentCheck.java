import java.net.*;
import java.nio.file.*;
import java.util.function.Consumer;
public class Http2AndroidEnvironmentCheck {
 public static void main(String[] args) throws Exception {
  System.setProperty("java.vm.name","Dalvik"); System.setProperty("java.vendor","The Android Project");System.setProperty("java.runtime.name","Android Runtime");
  try(URLClassLoader loader=new URLClassLoader(new URL[]{Path.of(args[0]).toUri().toURL()},ClassLoader.getPlatformClassLoader())) {
   Class<?> type=Class.forName("com.macapk.transport.DuplexSession",true,loader);
   Object session=type.getConstructor(String.class,String.class,String[][].class,boolean.class,Consumer.class).newInstance("https://localhost:1/fixture","POST",new String[0][0],true,(Consumer<Object[]>) e -> {});
   type.getMethod("cancel").invoke(session);
   System.out.println("PASS: isolated transport initializes under actual Android VM properties");
  }
 }
}
