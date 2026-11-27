package com.macapk.gms;
import com.macapk.loader.*;
import java.nio.file.*;
import java.util.jar.*;
public final class CronetBridgeCheck {
 static void check(boolean b,String text) { if(!b) throw new AssertionError(text); }
 public static void main(String[] args) throws Exception {
  byte[] raw;
  try(JarFile jar=new JarFile(args[0])) { raw=jar.getInputStream(jar.getJarEntry("ljf.class")).readAllBytes(); }
  check(!new String(ClassFileRewriter.maybeRewrite(raw,"ljf").bytes,java.nio.charset.StandardCharsets.ISO_8859_1).contains("macapk/compat/AuthenticatorStream"),"other apps unchanged");
  GoogleAccountsProvider.prepareForPackage(GoogleAccountsProvider.AUTHENTICATOR_PACKAGE);
  check(new String(ClassFileRewriter.maybeRewrite(raw,"ljf").bytes,java.nio.charset.StandardCharsets.ISO_8859_1).contains("macapk/compat/AuthenticatorStream"),"actual failing engine routed");
  try(AppClassLoader loader=new AppClassLoader(new java.net.URL[]{Path.of(args[0]).toUri().toURL(),Path.of(args[1]).toUri().toURL()},CronetBridgeCheck.class.getClassLoader(),"",new java.io.File("test-runs/protected-accounts/http2/guest"),new java.io.File("runtime/build/bin"),args[0])) {
   Class<?> engine=loader.loadClass("ljf");
   java.lang.reflect.Field f=sun.misc.Unsafe.class.getDeclaredField("theUnsafe"); f.setAccessible(true);
   Object instance=((sun.misc.Unsafe)f.get(null)).allocateInstance(engine);
   Class<?> cbType=loader.loadClass("org.chromium.net.BidirectionalStream$Callback");
   Object cb=loader.loadClass("macapk.fixture.StreamCallback").getConstructor().newInstance();
   Object builder=engine.getMethod("newBidirectionalStreamBuilder",String.class,cbType,java.util.concurrent.Executor.class).invoke(instance,"https://localhost:1/fixture",cb,(java.util.concurrent.Executor)Runnable::run);
   builder.getClass().getMethod("delayRequestHeadersUntilFirstFlush",boolean.class).invoke(builder,true);
   Object stream=builder.getClass().getMethod("build").invoke(builder);
   check(loader.loadClass("org.chromium.net.ExperimentalBidirectionalStream").isInstance(stream),"original Cronet ABI preserved");
   // The original gRPC header validator requires the HTTP/2 :status
   // pseudo-header in Cronet's header list, not only getHttpStatusCode().
   Class<?> infoType=loader.loadClass("macapk.compat.AuthenticatorStream$Info");
   var infoConstructor=infoType.getDeclaredConstructor(stream.getClass(),int.class,String[][].class);infoConstructor.setAccessible(true);
   for(int httpStatus:new int[]{200,403}) {
    Object info=infoConstructor.newInstance(stream,httpStatus,new String[][]{{"content-type","application/grpc"}});
    var headersMethod=infoType.getMethod("getAllHeadersAsList");headersMethod.setAccessible(true);
    java.util.List<java.util.Map.Entry<String,String>> headers=(java.util.List<java.util.Map.Entry<String,String>>)headersMethod.invoke(info);
    check(headers.stream().anyMatch(e->e.getKey().equals(":status") && e.getValue().equals(Integer.toString(httpStatus))),"actual HTTP status preserved in original Cronet headers");
    if(httpStatus==200) {
     Object[] bytes=new Object[headers.size()*2];int index=0;
     for(var header:headers) { bytes[index++]=header.getKey().getBytes(java.nio.charset.StandardCharsets.UTF_8);bytes[index++]=header.getValue().getBytes(java.nio.charset.StandardCharsets.UTF_8); }
     var metadataConstructor=loader.loadClass("kaa").getDeclaredConstructor(int.class,Object[].class);metadataConstructor.setAccessible(true);
     Object metadata=metadataConstructor.newInstance(headers.size(),bytes);
     Object status=loader.loadClass("khg").getMethod("i",loader.loadClass("kaa")).invoke(null,metadata);
     check(status==null,"original gRPC validator accepts real HTTP 200 and application/grpc headers");
    }
   }
   stream.getClass().getMethod("cancel").invoke(stream);
   java.util.concurrent.CountDownLatch terminal=(java.util.concurrent.CountDownLatch)cb.getClass().getField("terminal").get(cb);
   check(terminal.await(5,java.util.concurrent.TimeUnit.SECONDS),"original callback invoked");
   check("canceled".equals(cb.getClass().getField("outcome").get(cb)),"cancellation propagated");
   check((Boolean)stream.getClass().getMethod("isDone").invoke(stream),"done");
  }
  System.out.println("PASS: original failing engine bytecode, original Cronet ABI, isolated host stack and original cancellation callback; other apps unchanged");
 }
}
