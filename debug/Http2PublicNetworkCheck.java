package com.macapk.transport;
/** Anonymous reachability check. No account lookup, authorization header or user payload. */
public final class Http2PublicNetworkCheck {
 public static void main(String[] args) throws Exception {
  System.setProperty("java.vm.name","Dalvik");System.setProperty("java.vendor","The Android Project");System.setProperty("java.runtime.name","Android Runtime");
  if(args.length>0 && args[0].equals("guest-provider")) java.security.Security.insertProviderAt(new DuplexTransportCheck.GuestTlsProvider(),1);
  java.util.concurrent.atomic.AtomicReference<DuplexSession> ref=new java.util.concurrent.atomic.AtomicReference<>();
  java.util.concurrent.CountDownLatch done=new java.util.concurrent.CountDownLatch(1);
  DuplexSession session=new DuplexSession("https://www.google.com/","POST",new String[0][0],false,event->{
   String stage=(String)event[0];
   if(stage.equals("ready")) { ref.get().write(java.nio.ByteBuffer.allocateDirect(0),true); ref.get().flush(); }
   if(stage.equals("headers")) { System.out.println("HTTP status: "+event[1]);ref.get().read(java.nio.ByteBuffer.allocateDirect(4096)); }
   if(stage.equals("read") && !(Boolean)event[2]) ref.get().read(java.nio.ByteBuffer.allocateDirect(4096));
   if(stage.equals("failed") || stage.equals("success") || stage.equals("canceled")) {System.out.println("Transport: "+stage);done.countDown();}
  });
  session.fixtureErrors=e->{System.out.println("Failure type: "+e.getClass().getName()); for(StackTraceElement f:e.getStackTrace()) System.out.println(f.getClassName()+"."+f.getMethodName());};
  ref.set(session);session.start();if(!done.await(25,java.util.concurrent.TimeUnit.SECONDS)) {session.cancel();throw new AssertionError("anonymous Google probe timed out");}
 }
}
