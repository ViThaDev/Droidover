package com.macapk.transport;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.concurrent.*;
import java.util.function.Consumer;
import okhttp3.*;
import okio.BufferedSink;

/** Real duplex HTTP/2 transport. No account store, disk cache, logging, or redirects. */
public final class DuplexSession {
    // Only isolated fixtures inject this sink; production never retains exception details.
    java.util.function.Consumer<Throwable> fixtureErrors = ignored -> {};
    private final OkHttpClient client;
    private final String url, method;
    private final String[][] headers;
    private final Consumer<Object[]> listener;
    private final ExecutorService callbacks = lane("callbacks"), writes = lane("writes"), reads = lane("reads");
    private final CountDownLatch sinkReady = new CountDownLatch(1);
    private volatile BufferedSink sink;
    private volatile Response response;
    private volatile Call call;
    private boolean delayed, dispatched;
    private boolean started, done, readPending, inputEnded, outputEnded, endQueued, inputEventsQueued, outputEventsQueued;

    private record PendingWrite(ByteBuffer buffer, boolean end) {}
    private final java.util.List<PendingWrite> pendingWrites = new java.util.ArrayList<>();

    public DuplexSession(String url, String method, String[][] headers, Consumer<Object[]> listener) {
        this(hostClient(), url, method, headers, listener);
        if (!url.startsWith("https://")) throw new IllegalArgumentException("HTTPS required");
    }
    private static OkHttpClient hostClient() {
        try {
            // An APK may register its Android TLS provider globally. This host
            // transport uses only the bundled JDK's provider, without changing
            // provider order, trust stores, or any guest/global TLS defaults.
            java.security.Provider provider=java.security.Security.getProvider("SunJSSE");
            if(provider==null || provider.getClass().getModule()!=Object.class.getModule())
                throw new java.security.GeneralSecurityException("Host TLS provider unavailable");
            javax.net.ssl.TrustManagerFactory factory=javax.net.ssl.TrustManagerFactory.getInstance("PKIX",provider);
            factory.init((java.security.KeyStore)null);
            javax.net.ssl.X509TrustManager trust=null;
            for(javax.net.ssl.TrustManager manager:factory.getTrustManagers())
                if(manager instanceof javax.net.ssl.X509TrustManager) trust=(javax.net.ssl.X509TrustManager)manager;
            if(trust==null) throw new java.security.GeneralSecurityException("Host trust manager unavailable");
            javax.net.ssl.SSLContext context=javax.net.ssl.SSLContext.getInstance("TLS",provider);
            context.init(null,new javax.net.ssl.TrustManager[]{trust},null);
            return new OkHttpClient.Builder().sslSocketFactory(context.getSocketFactory(),trust)
                .followRedirects(false).followSslRedirects(false).retryOnConnectionFailure(false)
                .connectTimeout(15,TimeUnit.SECONDS).readTimeout(60,TimeUnit.SECONDS)
                .writeTimeout(30,TimeUnit.SECONDS).build();
        } catch(java.security.GeneralSecurityException failure) {
            throw new IllegalStateException("Host TLS initialization failed",failure);
        }
    }
    // Test-only client injection permits an in-process HTTP/2 peer; production uses normal TLS validation.
    DuplexSession(OkHttpClient client, String url, String method, String[][] headers, Consumer<Object[]> listener) {
        this.client=client; this.url=url; this.method=method; this.headers=headers; this.listener=listener;
    }
    private static ExecutorService lane(String name) {
        return Executors.newSingleThreadExecutor(r -> { Thread t=new Thread(r,"Mac.apk-http2-"+name); t.setDaemon(true); return t; });
    }
    private void emit(Object... event) {
        try { callbacks.execute(() -> { try { listener.accept(event); } catch (Throwable e) { fail(new CompletionException(e)); } }); }
        catch (RejectedExecutionException ignored) { }
    }
    public DuplexSession(String url, String method, String[][] headers, boolean delayed, Consumer<Object[]> listener) {
        this(url,method,headers,listener); this.delayed=delayed;
    }
    void delayHeadersForFixture(boolean value) { delayed=value; }
    public synchronized boolean isDone() { return done; }
    public void start() {
        synchronized(this) { if(started || done) throw new IllegalStateException("Already started"); started=true; }
        try {
            RequestBody body=new RequestBody() {
                public MediaType contentType() { return null; }
                public boolean isDuplex() { return true; }
                public boolean isOneShot() { return true; }
                public void writeTo(BufferedSink value) { sink=value; sinkReady.countDown(); if(!delayed) emit("ready"); }
            };
            Request.Builder builder=new Request.Builder().url(url).method(method,body);
            for(String[] header:headers) builder.addHeader(header[0],header[1]);
            call=client.newCall(builder.build());
            if(isDone()) { call.cancel(); return; }
            if(delayed) emit("ready"); else dispatch();
        } catch (RuntimeException e) { fail(e); }
    }
    private void dispatch() {
        synchronized(this) { if(dispatched || done) return; dispatched=true; }
        call.enqueue(new Callback() {
                public void onFailure(Call ignored, IOException error) { fixtureErrors.accept(error); fail(error); }
                public void onResponse(Call ignored, Response value) {
                    if(isDone()) { value.close(); return; }
                    if(value.protocol()!=Protocol.HTTP_2 && value.protocol()!=Protocol.H2_PRIOR_KNOWLEDGE) {
                        value.close(); fail(); return;
                    }
                    response=value;
                    emit("headers", value.code(), pairs(value.headers()));
                }
            });
    }
    public void read(ByteBuffer buffer) {
        synchronized(this) {
            if(done || !started || response==null || readPending || inputEnded) throw new IllegalStateException("Read unavailable");
            if(!buffer.isDirect() || buffer.isReadOnly() || !buffer.hasRemaining()) throw new IllegalArgumentException("Writable direct buffer required");
            readPending=true;
        }
        reads.execute(() -> {
            try {
                byte[] bytes=new byte[Math.min(buffer.remaining(),16384)];
                int n=response.body().byteStream().read(bytes);
                if(n>0) buffer.put(bytes,0,n);
                synchronized(this) { readPending=false; if(n<0) inputEnded=true; }
                if(isDone()) return;
                emit("read",buffer,n<0);
                if(n<0) { emit("trailers", (Object)pairs(response.trailers())); synchronized(this) { inputEventsQueued=true; } succeedIfFinished(); }
            } catch(Exception e) { fixtureErrors.accept(e); fail(e); }
        });
    }
    public synchronized void write(ByteBuffer buffer, boolean end) {
        if(done || !started || endQueued) throw new IllegalStateException("Write unavailable");
        if(!buffer.isDirect() || (!buffer.hasRemaining() && !end)) throw new IllegalArgumentException("Nonempty direct buffer required unless ending stream");
        // Cronet queues multiple buffers before flush. Ownership remains with
        // the stream until each original buffer's completion callback.
        pendingWrites.add(new PendingWrite(buffer,end));
        endQueued=end;
    }
    public synchronized void flush() {
        if(done || !started) return;
        dispatch();
        java.util.List<PendingWrite> batch=new java.util.ArrayList<>(pendingWrites);
        pendingWrites.clear();
        writes.execute(() -> {
            try {
                if(!sinkReady.await(20,TimeUnit.SECONDS)) { fail(); return; }
                if(isDone() || outputEnded) return;
                for(PendingWrite pending:batch) {
                    ByteBuffer buffer=pending.buffer();
                    byte[] bytes=new byte[Math.min(Math.max(buffer.remaining(),1),16384)];
                    while(buffer.hasRemaining()) {
                        if(isDone()) return;
                        int n=Math.min(buffer.remaining(),bytes.length); buffer.get(bytes,0,n); sink.write(bytes,0,n);
                    }
                    if(pending.end()) { sink.close(); synchronized(this) { outputEnded=true; } }
                    if(isDone()) return;
                    emit("write",buffer,pending.end());
                    if(pending.end()) { synchronized(this) { outputEventsQueued=true; } succeedIfFinished(); }
                }
                if(!outputEnded && !isDone()) sink.flush();
            } catch(Exception e) { fixtureErrors.accept(e); fail(e); }
        });
    }
    public void cancel() { finish("canceled"); }
    private void fail() { fail(new IllegalStateException("HTTP/2 transport operation failed")); }
    private void fail(Throwable failure) { finish("failed",failure); }
    private void succeedIfFinished() { synchronized(this) { if(!inputEventsQueued || !outputEventsQueued) return; } finish("success"); }
    private void finish(String event) { finish(event,null); }
    private void finish(String event, Throwable failure) {
        synchronized(this) { if(done) return; done=true; pendingWrites.clear(); }
        sinkReady.countDown();
        if(call!=null && !event.equals("success")) call.cancel();
        if(response!=null) response.close();
        writes.shutdownNow(); reads.shutdownNow();
        if(failure==null) emit(event); else emit(event,failure,failureCode(failure)); callbacks.shutdown();
        client.connectionPool().evictAll(); client.dispatcher().executorService().shutdown();
    }
    private static int failureCode(Throwable failure) {
        Throwable root=failure;
        boolean callback=false, tls=false;
        for(int i=0;i<9;i++) {
            callback |= root instanceof ExecutionException || root instanceof CompletionException;
            tls |= root instanceof javax.net.ssl.SSLException;
            if(root.getCause()==null || i==8) break;
            root=root.getCause();
        }
        if(callback) return 1006;
        if(tls) return 1001;
        if(root instanceof java.net.UnknownHostException) return 1002;
        if(root instanceof java.io.InterruptedIOException) return 1003;
        if(root instanceof java.net.ConnectException || root instanceof java.net.NoRouteToHostException) return 1004;
        if(root instanceof java.net.ProtocolException) return 1005;
        if(root instanceof java.net.SocketException) {
            String text=root.getMessage();
            if(text!=null && (text.contains("Operation not permitted") || text.contains("Permission denied"))) return 1007;
        }
        return 1009;
    }
    private static String[][] pairs(Headers headers) {
        String[][] out=new String[headers.size()][2];
        for(int i=0;i<out.length;i++) { out[i][0]=headers.name(i); out[i][1]=headers.value(i); }
        return out;
    }
}
