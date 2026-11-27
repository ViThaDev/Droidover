package com.macapk.gms;
import com.macapk.loader.*;import java.nio.file.*;import java.util.jar.*;import java.util.concurrent.*;import org.json.JSONObject;
public final class ProfilePhotoBridgeCheck {
 static volatile int mode;
 static String encoded;
 public static String reply(String text)throws Exception{
  JSONObject request=new JSONObject(text);
  if(!request.getString("op").equals("profile-photo")||!request.getString("account").equals("photo@example.invalid"))throw new AssertionError("unexpected broker request");
  if(mode==1)return new JSONObject().put("ok",false).put("error","Synthetic profile refusal").toString();
  JSONObject photo=new JSONObject().put("name","Fixture Name");if(mode==0)photo.put("image",encoded);
  return new JSONObject().put("ok",true).put("profile",photo).toString();
 }
 public static void main(String[] args)throws Exception{
  System.load(args[1]);
  var image=new java.awt.image.BufferedImage(8,8,java.awt.image.BufferedImage.TYPE_INT_ARGB);var output=new java.io.ByteArrayOutputStream();javax.imageio.ImageIO.write(image,"png",output);encoded=java.util.Base64.getEncoder().encodeToString(output.toByteArray());
  byte[] raw;try(JarFile jar=new JarFile(args[0])){raw=jar.getInputStream(jar.getJarEntry("egy.class")).readAllBytes();}
  if(new String(ClassFileRewriter.maybeRewrite(raw,"egy").bytes,java.nio.charset.StandardCharsets.ISO_8859_1).contains("profilePhoto"))throw new AssertionError("other apps affected");
  GoogleAccountsProvider.prepareForPackage(GoogleAccountsProvider.AUTHENTICATOR_PACKAGE);
  try(var loader=new AppClassLoader(new java.net.URL[]{Path.of(args[0]).toUri().toURL()},ProfilePhotoBridgeCheck.class.getClassLoader(),"",new java.io.File("/private/tmp/macapk-profile-fixture"),new java.io.File("runtime/build/bin"),args[0])){
   Class<?> repository=loader.loadClass("egy");var uf=sun.misc.Unsafe.class.getDeclaredField("theUnsafe");uf.setAccessible(true);Object instance=((sun.misc.Unsafe)uf.get(null)).allocateInstance(repository);
   var context=repository.getDeclaredField("c");context.setAccessible(true);context.set(instance,new android.content.ContextWrapper(null){public String getPackageName(){return GoogleAccountsProvider.AUTHENTICATOR_PACKAGE;}});
   var get=repository.getMethod("d",String.class,int.class);Class<?> futureType=loader.loadClass("hvi");
   for(mode=0;mode<3;mode++){
    Object result=get.invoke(instance,"photo@example.invalid",1);if(!futureType.isInstance(result))throw new AssertionError("wrong original future type");
    CountDownLatch callback=new CountDownLatch(1);futureType.getMethod("c",Runnable.class,Executor.class).invoke(result,(Runnable)callback::countDown,(Executor)Runnable::run);
    try{Object bitmap=((Future<?>)result).get(5,TimeUnit.SECONDS);if(mode==1)throw new AssertionError("refusal became success");if(mode==0 && (!(bitmap instanceof android.graphics.Bitmap)||((android.graphics.Bitmap)bitmap).getWidth()!=8))throw new AssertionError("bitmap lost");if(mode==2 && bitmap!=null)throw new AssertionError("missing photo fabricated");}
    catch(ExecutionException error){if(mode!=1)throw error;}
    if(!callback.await(2,TimeUnit.SECONDS))throw new AssertionError("original future listener not run");
   }
  }
  System.out.println("PASS: original avatar bytecode/future ABI, async bitmap delivery, listener, refusal and no-photo fallback; other apps unchanged");System.exit(0);
 }
}
