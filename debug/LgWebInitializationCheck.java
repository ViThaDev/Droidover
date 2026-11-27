import com.macapk.loader.AppClassLoader;
import java.io.File;
import java.lang.reflect.*;
import java.nio.file.Path;
import java.util.ArrayList;

/** Offline production-loader reproduction with LG's actual handler and listener.
 * No app data, network requests, UI or appliance commands. Allocate only the
 * objects needed for this callback and set their listener/action dependencies.
 * Args: converted classes.jar, APK, optional "baseline" (disable iterator gate).
 * Run with MACAPK_QUIET_CLASSLOAD=1 MACAPK_LOG_LEVEL=100 on a bare JVM. */
public final class LgWebInitializationCheck {
 static Object empty(Class<?> type) throws Exception {
  var field=sun.misc.Unsafe.class.getDeclaredField("theUnsafe");field.setAccessible(true);
  return ((sun.misc.Unsafe)field.get(null)).allocateInstance(type);
 }
 static void set(Object object,String name,Object value) throws Exception {
  var field=object.getClass().getDeclaredField(name);field.setAccessible(true);field.set(object,value);
 }
 public static void main(String[] args) throws Exception {
  try(var loader=new AppClassLoader(new java.net.URL[]{Path.of(args[0]).toUri().toURL()},LgWebInitializationCheck.class.getClassLoader(),"",new File("test-runs/lg-screen"),null,args[1])) {
   var fragmentClass=loader.loadClass("com.lgeha.nuts.ui.webview.ThinQWebviewFragment");
   Object fragment=empty(fragmentClass);
   var callbacks=new ArrayList<>();set(fragment,"initializedListeners",callbacks);
   var action=loader.loadClass("com.lgeha.nuts.ui.webview.ThinQWebAction").getField("GO_TO_CARE_MODULE").get(null);
   set(fragment,"webAction",action);
   var managerClass=loader.loadClass("com.lgeha.nuts.navigation.WebViewManager");
   Object manager=empty(managerClass);set(manager,"reactWebViewFragment",fragment);
   var listenerClass=loader.loadClass("com.lgeha.nuts.navigation.WebViewManager$prepareReactWebView$1$1");
   var listenerConstructor=listenerClass.getDeclaredConstructor(managerClass);listenerConstructor.setAccessible(true);
   callbacks.add(listenerConstructor.newInstance(manager));
   var handlerClass=loader.loadClass("com.lgeha.nuts.ui.webview.ThinQWebviewFragment$3");
   var handlerConstructor=handlerClass.getDeclaredConstructor(fragmentClass,android.os.Looper.class);handlerConstructor.setAccessible(true);
   Object handler=handlerConstructor.newInstance(fragment,android.os.Looper.getMainLooper());
   var handle=handlerClass.getMethod("handleMessage",android.os.Message.class);handle.setAccessible(true);
   var message=android.os.Message.obtain();message.what=1012;message.obj="GCM_INIT";
   try {handle.invoke(handler,message);}
   catch(InvocationTargetException e) {
    if(args.length>2 && args[2].equals("baseline") && e.getCause() instanceof java.util.ConcurrentModificationException) {
     System.out.println("PASS: original LG handler and actual self-removing LG listener reproduce baseline failure");return;
    }
    throw e;
   }
   if(args.length>2) throw new AssertionError("Baseline failed to reproduce");
   if(!callbacks.isEmpty()) throw new AssertionError("Actual LG listener was not invoked");
   System.out.println("PASS: actual LG web handler and actual LG listener complete initialization callback without modification error");
  }
 }
}
