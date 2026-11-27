package com.macapk.transport;
import java.nio.ByteBuffer;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import okhttp3.*;
import okhttp3.mockwebserver.*;
import okhttp3.mockwebserver.internal.duplex.*;
public class DuplexTransportCheck {
 static ByteBuffer data(String s) { ByteBuffer b=ByteBuffer.allocateDirect(s.length()); b.put(s.getBytes(java.nio.charset.StandardCharsets.US_ASCII)); return b.flip(); }
 public static final class GuestTlsProvider extends java.security.Provider {
  public GuestTlsProvider() { super("GuestTlsFixture","1.0","Invented unavailable Android TLS provider"); put("SSLContext.TLS",GuestTlsContext.class.getName()); }
 }
 public static final class GuestTlsContext extends javax.net.ssl.SSLContextSpi {
  static final AtomicInteger calls=new AtomicInteger();
  protected void engineInit(javax.net.ssl.KeyManager[] k,javax.net.ssl.TrustManager[] t,java.security.SecureRandom r) {}
  protected javax.net.ssl.SSLSocketFactory engineGetSocketFactory() { calls.incrementAndGet();throw new IllegalStateException("invented guest provider unavailable"); }
  protected javax.net.ssl.SSLServerSocketFactory engineGetServerSocketFactory() { throw new UnsupportedOperationException(); }
  protected javax.net.ssl.SSLEngine engineCreateSSLEngine() { throw new UnsupportedOperationException(); }
  protected javax.net.ssl.SSLEngine engineCreateSSLEngine(String h,int p) { throw new UnsupportedOperationException(); }
  protected javax.net.ssl.SSLSessionContext engineGetServerSessionContext() { return null; }
  protected javax.net.ssl.SSLSessionContext engineGetClientSessionContext() { return null; }
 }
 public static void main(String[] args) throws Exception {
  // Match the live guest registering a TLS provider ahead of SunJSSE.
  // Host transport must avoid it while still rejecting an untrusted certificate.
  try(MockWebServer server=new MockWebServer()) {
   okhttp3.tls.HeldCertificate cert=new okhttp3.tls.HeldCertificate.Builder().commonName("fixture").addSubjectAlternativeName("localhost").build();
   okhttp3.tls.HandshakeCertificates certificates=new okhttp3.tls.HandshakeCertificates.Builder().heldCertificate(cert).build();
   server.useHttps(certificates.sslSocketFactory(),false);server.enqueue(new MockResponse().setBody("fixture"));server.start();
   java.security.Provider guest=new GuestTlsProvider();
   if(java.security.Security.insertProviderAt(guest,1)!=1) throw new AssertionError("fixture provider not installed");
   try {
    if(javax.net.ssl.SSLContext.getInstance("TLS").getProvider()!=guest) throw new AssertionError("guest provider is not preferred");
    AtomicInteger code=new AtomicInteger();CountDownLatch failed=new CountDownLatch(1);
    DuplexSession session=new DuplexSession(server.url("/guest-provider").toString(),"POST",new String[0][0],e->{
     if(e[0].equals("failed")) { code.set((Integer)e[2]);failed.countDown(); }
    });session.start();
    if(!failed.await(5,TimeUnit.SECONDS) || code.get()!=1001 || GuestTlsContext.calls.get()!=0) throw new AssertionError("host used guest TLS or bypassed certificate validation");
    if(java.security.Security.getProviders()[0]!=guest) throw new AssertionError("global provider order changed");
    System.out.println("PASS: unavailable guest TLS provider bypassed only for host transport; untrusted certificate rejected; global provider order preserved");
   } finally { java.security.Security.removeProvider(guest.getName()); }
  }
  // Match Authenticator's onStreamReady: drain multiple queued gRPC buffers
  // synchronously, including an empty final buffer, before the first flush.
  try(MockWebServer server=new MockWebServer()) {
   server.setProtocols(Arrays.asList(Protocol.H2_PRIOR_KNOWLEDGE));
   server.enqueue(new MockResponse().setBody("batch-response")); server.start();
   AtomicReference<DuplexSession> ref=new AtomicReference<>();
   CountDownLatch done=new CountDownLatch(1); AtomicReference<String> outcome=new AtomicReference<>();
   List<ByteBuffer> completed=new CopyOnWriteArrayList<>();
   ByteBuffer first=data("grpc-header"), second=data("grpc-message"), last=data("");
   DuplexSession session=new DuplexSession(new OkHttpClient.Builder().protocols(Arrays.asList(Protocol.H2_PRIOR_KNOWLEDGE)).build(),server.url("/batch").toString(),"POST",new String[0][0],e->{
    DuplexSession current=ref.get();
    if(e[0].equals("ready")) {
     current.write(first,false); current.write(second,false); current.write(last,true);
     if(first.position()!=0 || second.position()!=0 || !completed.isEmpty()) throw new AssertionError("write consumed before flush");
     current.flush();
    }
    if(e[0].equals("write")) completed.add((ByteBuffer)e[1]);
    if(e[0].equals("headers") || e[0].equals("read") && !(Boolean)e[2]) current.read(ByteBuffer.allocateDirect(64));
    if(e[0].equals("success") || e[0].equals("failed")) { outcome.set((String)e[0]); done.countDown(); }
   });
   session.delayHeadersForFixture(true); ref.set(session); session.start();
   if(!done.await(5,TimeUnit.SECONDS) || !"success".equals(outcome.get())) throw new AssertionError("Authenticator queued writes failed: "+outcome.get());
   RecordedRequest request=server.takeRequest(2,TimeUnit.SECONDS);
   if(request==null || !request.getBody().readUtf8().equals("grpc-headergrpc-message")) throw new AssertionError("queued request lost or reordered");
   if(completed.size()!=3 || completed.get(0)!=first || completed.get(1)!=second || completed.get(2)!=last) throw new AssertionError("buffer callback identity/order lost");
   System.out.println("PASS: Authenticator multiple queued writes before flush, empty final buffer, original callback order");
  }
  for(boolean delayed : new boolean[]{false,true}) try(MockWebServer server=new MockWebServer()) {
   server.setProtocols(Arrays.asList(Protocol.H2_PRIOR_KNOWLEDGE));
   MockDuplexResponseBody body=new MockDuplexResponseBody().receiveRequest("one").sendResponse("two").receiveRequest("three").sendResponse("four").exhaustRequest().exhaustResponse();
   MockResponse response=new MockResponse();
   java.lang.reflect.Method setter=MockResponse.class.getDeclaredMethod("setBody",DuplexResponseBody.class); setter.setAccessible(true); setter.invoke(response,body); response.removeHeader("Content-Length");
   server.enqueue(response); server.start();
   OkHttpClient client=new OkHttpClient.Builder().protocols(Arrays.asList(Protocol.H2_PRIOR_KNOWLEDGE)).build();
   AtomicReference<DuplexSession> ref=new AtomicReference<>(); CountDownLatch completed=new CountDownLatch(1);
   StringBuilder received=new StringBuilder(); List<String> events=new CopyOnWriteArrayList<>(); AtomicReference<Throwable> error=new AtomicReference<>();
   DuplexSession session=new DuplexSession(client,server.url("/fixture").toString(),"POST",new String[0][0],event -> {
    try {
     String kind=(String)event[0]; events.add(kind); DuplexSession s=ref.get();
     if(kind.equals("ready")) { s.write(data("one"),false); s.flush(); }
     if(kind.equals("headers")) s.read(ByteBuffer.allocateDirect(16));
     if(kind.equals("read")) {
      ByteBuffer b=(ByteBuffer)event[1]; b.flip(); while(b.hasRemaining()) received.append((char)b.get());
      if(received.toString().equals("two")) { s.write(data("three"),true); s.flush(); }
      if(!(Boolean)event[2]) s.read(ByteBuffer.allocateDirect(16));
     }
     if(kind.equals("success") || kind.equals("failed") || kind.equals("canceled")) completed.countDown();
    } catch(Throwable t) { error.set(t); completed.countDown(); }
   });
   session.delayHeadersForFixture(delayed); session.fixtureErrors=error::set; ref.set(session); session.start();
   if(!completed.await(15,TimeUnit.SECONDS)) throw new AssertionError("timeout "+events);
   if(error.get()!=null) throw new AssertionError(error.get());
   if(!received.toString().equals("twofour") || !events.contains("success") || !events.contains("trailers")) throw new AssertionError(events+" "+received,error.get());
   body.awaitSuccess();
   if(!session.isDone()) throw new AssertionError("not done");
   System.out.println("PASS: interleaved HTTP/2 request/response, EOF, trailers callback and success; delayed="+delayed);
  }
  try(MockWebServer server=new MockWebServer()) {
   server.setProtocols(Arrays.asList(Protocol.H2_PRIOR_KNOWLEDGE));
   server.enqueue(new MockResponse().setResponseCode(403).setBody("denied-fixture").setTrailers(new Headers.Builder().add("grpc-status","7").build())); server.start();
   AtomicReference<DuplexSession> ref=new AtomicReference<>(); CountDownLatch done=new CountDownLatch(1); AtomicInteger status=new AtomicInteger(); AtomicReference<String> trailer=new AtomicReference<>();
   DuplexSession s=new DuplexSession(new OkHttpClient.Builder().protocols(Arrays.asList(Protocol.H2_PRIOR_KNOWLEDGE)).build(),server.url("/denied").toString(),"POST",new String[0][0],e -> {
    if(e[0].equals("ready")) { ref.get().write(data(""),true); ref.get().flush(); }
    if(e[0].equals("headers")) { status.set((Integer)e[1]); ref.get().read(ByteBuffer.allocateDirect(32)); }
    if(e[0].equals("read") && !(Boolean)e[2]) ref.get().read(ByteBuffer.allocateDirect(32));
    if(e[0].equals("trailers")) for(String[] h:(String[][])e[1]) if(h[0].equals("grpc-status")) trailer.set(h[1]);
    if(e[0].equals("success") || e[0].equals("failed")) done.countDown();
   }); ref.set(s); s.start();
   if(!done.await(5,TimeUnit.SECONDS) || status.get()!=403 || !"7".equals(trailer.get())) throw new AssertionError("lost HTTP/gRPC failure status");
   System.out.println("PASS: HTTP 403 and nonempty gRPC error trailers preserved (transport success is not RPC success)");
  }
  try(MockWebServer server=new MockWebServer()) {
   okhttp3.tls.HeldCertificate cert=new okhttp3.tls.HeldCertificate.Builder().commonName("fixture").addSubjectAlternativeName("localhost").build();
   okhttp3.tls.HandshakeCertificates serverCerts=new okhttp3.tls.HandshakeCertificates.Builder().heldCertificate(cert).build();
   okhttp3.tls.HandshakeCertificates trusted=new okhttp3.tls.HandshakeCertificates.Builder().addTrustedCertificate(cert.certificate()).build();
   server.useHttps(serverCerts.sslSocketFactory(),false); server.enqueue(new MockResponse().setBody("tls-fixture")); server.start();
   AtomicReference<DuplexSession> ref=new AtomicReference<>(); CountDownLatch done=new CountDownLatch(1); AtomicReference<String> outcome=new AtomicReference<>();
   DuplexSession session=new DuplexSession(new OkHttpClient.Builder().sslSocketFactory(trusted.sslSocketFactory(),trusted.trustManager()).build(),server.url("/tls-ok").toString(),"POST",new String[0][0],e->{
    if(e[0].equals("ready")) { ref.get().write(data(""),true); ref.get().flush(); }
    if(e[0].equals("headers") || e[0].equals("read") && !(Boolean)e[2]) ref.get().read(ByteBuffer.allocateDirect(32));
    if(e[0].equals("success") || e[0].equals("failed")) { outcome.set((String)e[0]);done.countDown(); }
   });ref.set(session);session.start();
   if(!done.await(5,TimeUnit.SECONDS) || !"success".equals(outcome.get())) throw new AssertionError("trusted TLS HTTP/2 failed");
   System.out.println("PASS: real TLS with matching hostname and HTTP/2 negotiation");
  }
  // Normal TLS verification must reject a self-signed fixture, and trusted TLS
  // must still enforce the requested hostname.
  for(boolean wrongHost : new boolean[]{false,true}) try(MockWebServer server=new MockWebServer()) {
   okhttp3.tls.HeldCertificate cert=new okhttp3.tls.HeldCertificate.Builder().commonName("fixture").addSubjectAlternativeName(wrongHost?"wrong.invalid":"localhost").build();
   okhttp3.tls.HandshakeCertificates serverCerts=new okhttp3.tls.HandshakeCertificates.Builder().heldCertificate(cert).build();
   server.useHttps(serverCerts.sslSocketFactory(),false); server.enqueue(new MockResponse().setBody("fixture")); server.start();
   OkHttpClient client;
   if(wrongHost) {
    okhttp3.tls.HandshakeCertificates trusted=new okhttp3.tls.HandshakeCertificates.Builder().addTrustedCertificate(cert.certificate()).build();
    client=new OkHttpClient.Builder().sslSocketFactory(trusted.sslSocketFactory(),trusted.trustManager()).build();
   } else client=new OkHttpClient();
   CountDownLatch failed=new CountDownLatch(1); AtomicInteger headers=new AtomicInteger();
   DuplexSession s=new DuplexSession(client,server.url("/tls").toString(),"POST",new String[0][0],e->{ if(e[0].equals("headers")) headers.incrementAndGet(); if(e[0].equals("failed")) failed.countDown(); });
   s.start(); if(!failed.await(5,TimeUnit.SECONDS) || headers.get()!=0) throw new AssertionError("TLS verification bypassed");
   System.out.println("PASS: TLS rejection; wrongHost="+wrongHost);
  }
  try(MockWebServer server=new MockWebServer()) {
   server.setProtocols(Arrays.asList(Protocol.H2_PRIOR_KNOWLEDGE));server.enqueue(new MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE));server.start();
   CountDownLatch ready=new CountDownLatch(1), finished=new CountDownLatch(1); AtomicInteger terminals=new AtomicInteger();
   DuplexSession s=new DuplexSession(new OkHttpClient.Builder().protocols(Arrays.asList(Protocol.H2_PRIOR_KNOWLEDGE)).build(),server.url("/blocked").toString(),"POST",new String[0][0],e->{ if(e[0].equals("ready")) ready.countDown(); if(e[0].equals("canceled") || e[0].equals("failed") || e[0].equals("success")) { terminals.incrementAndGet();finished.countDown(); } });
   s.start(); if(!ready.await(5,TimeUnit.SECONDS)) throw new AssertionError("not ready"); s.cancel();
   if(!finished.await(5,TimeUnit.SECONDS) || terminals.get()!=1) throw new AssertionError("blocked cancellation");
   System.out.println("PASS: in-flight cancellation while peer sends no response");
  }
  CountDownLatch callbackFailed=new CountDownLatch(1);
  DuplexSession callbackSession=new DuplexSession("https://localhost:1/fixture","POST",new String[0][0],true,e->{
   if(e[0].equals("ready")) throw new IllegalArgumentException("invented fixture callback error");
   if(e[0].equals("failed") && ((Integer)e[2])==1006) callbackFailed.countDown();
  });callbackSession.start();if(!callbackFailed.await(5,TimeUnit.SECONDS)) throw new AssertionError("callback failure lost");
  System.out.println("PASS: callback failure distinguished from network failure");
  CountDownLatch canceled=new CountDownLatch(1); AtomicInteger terminal=new AtomicInteger();
  DuplexSession session=new DuplexSession("https://localhost:1/fixture","POST",new String[0][0],e -> { if(e[0].equals("canceled")) { terminal.incrementAndGet(); canceled.countDown(); } });
  session.cancel(); session.cancel(); if(!canceled.await(3,TimeUnit.SECONDS) || terminal.get()!=1 || !session.isDone()) throw new AssertionError("cancel");
  System.out.println("PASS: cancellation is terminal and idempotent");
  try { new DuplexSession("http://example.invalid/","POST",new String[0][0],e -> {}); throw new AssertionError("cleartext permitted"); } catch(IllegalArgumentException expected) { }
  System.out.println("PASS: production transport rejects cleartext");
 }
}
