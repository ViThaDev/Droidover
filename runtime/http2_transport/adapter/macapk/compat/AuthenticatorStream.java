package macapk.compat;

import java.lang.reflect.*;
import java.nio.ByteBuffer;
import java.util.*;
import java.util.concurrent.Executor;
import java.util.function.Consumer;
import org.chromium.net.*;

/** Guest-loader adapter for the original Cronet callback ABI. Not an account model. */
public final class AuthenticatorStream extends ExperimentalBidirectionalStream {
    private final BidirectionalStream$Callback callback;
    private final Executor executor;
    private final Object session;
    private final String url;
    private volatile Info info;
    private AuthenticatorStream(Builder b) {
        callback=b.callback; executor=b.executor; url=b.url;
        try {
            Class<?> host=Class.forName("com.macapk.loader.AuthenticatorHttp2");
            session=host.getMethod("open",String.class,String.class,String[][].class,boolean.class,Consumer.class)
                .invoke(null,b.url,b.method,b.headers.toArray(new String[0][]),b.delayed,(Consumer<Object[]>)this::event);
        } catch (ReflectiveOperationException e) { throw new IllegalStateException("HTTP/2 transport unavailable",e); }
    }
    public static ExperimentalBidirectionalStream$Builder builder(String url,BidirectionalStream$Callback cb,Executor executor) { return new Builder(url,cb,executor); }
    private Object call(String method,Class<?>[] types,Object... args) {
        try { return session.getClass().getMethod(method,types).invoke(session,args); }
        catch(ReflectiveOperationException e) { throw new IllegalStateException("HTTP/2 operation failed",e); }
    }
    public void start() { call("start",new Class<?>[0]); }
    public void read(ByteBuffer buffer) { call("read",new Class<?>[]{ByteBuffer.class},buffer); }
    public void write(ByteBuffer buffer,boolean end) { call("write",new Class<?>[]{ByteBuffer.class,boolean.class},buffer,end); }
    public void flush() { call("flush",new Class<?>[0]); }
    public void cancel() { call("cancel",new Class<?>[0]); }
    public boolean isDone() { return (Boolean)call("isDone",new Class<?>[0]); }
    private void event(Object[] event) {
        // The host delivers events serially; run each on the caller executor and
        // wait for it to finish so pooled executors cannot reorder headers/data.
        java.util.concurrent.CompletableFuture<Void> finished=new java.util.concurrent.CompletableFuture<>();
        executor.execute(() -> {
            try {
                switch((String)event[0]) {
                    case "ready": callback.onStreamReady(this); break;
                    case "headers": info=new Info((Integer)event[1],(String[][])event[2]); callback.onResponseHeadersReceived(this,info); break;
                    case "read": info.received+=((ByteBuffer)event[1]).position(); callback.onReadCompleted(this,info,(ByteBuffer)event[1],(Boolean)event[2]); break;
                    case "write": callback.onWriteCompleted(this,info,(ByteBuffer)event[1],(Boolean)event[2]); break;
                    case "trailers": callback.onResponseTrailersReceived(this,info,new Block((String[][])event[1])); break;
                    case "success": callback.onSucceeded(this,info); break;
                    case "canceled": callback.onCanceled(this,info); break;
                    case "failed": callback.onFailed(this,info,new Failure()); break;
                    default: throw new IllegalArgumentException("Unknown transport event");
                }
                finished.complete(null);
            } catch(Throwable t) { finished.completeExceptionally(t); }
        });
        try { finished.get(30,java.util.concurrent.TimeUnit.SECONDS); }
        catch(Exception e) { throw new IllegalStateException("Cronet callback did not complete",e); }
    }
    public static final class Builder extends ExperimentalBidirectionalStream$Builder {
        final String url; final BidirectionalStream$Callback callback; final Executor executor;
        String method="POST"; boolean delayed; final List<String[]> headers=new ArrayList<>();
        Builder(String url,BidirectionalStream$Callback callback,Executor executor) { this.url=url; this.callback=Objects.requireNonNull(callback); this.executor=Objects.requireNonNull(executor); }
        public Builder addHeader(String name,String value) { headers.add(new String[]{name,value}); return this; }
        public Builder setHttpMethod(String value) { method=value; return this; }
        public Builder setPriority(int priority) { return this; }
        public Builder delayRequestHeadersUntilFirstFlush(boolean value) { delayed=value; return this; }
        public AuthenticatorStream build() { return new AuthenticatorStream(this); }
    }
    final class Info extends UrlResponseInfo {
        final int status; final Block headers; volatile long received;
        Info(int status,String[][] headers) {
            this.status=status;
            // OkHttp keeps HTTP/2 :status outside Headers. Original Cronet
            // exposes it in this list and gRPC validates it there.
            String[][] complete=new String[headers.length+1][];
            complete[0]=new String[]{":status",Integer.toString(status)};
            System.arraycopy(headers,0,complete,1,headers.length);
            this.headers=new Block(complete);
        }
        public Map getAllHeaders() { return headers.getAsMap(); }
        public List getAllHeadersAsList() { return headers.getAsList(); }
        public int getHttpStatusCode() { return status; }
        public String getHttpStatusText() { return ""; }
        public String getNegotiatedProtocol() { return "h2"; }
        public String getProxyServer() { return ""; }
        public long getReceivedByteCount() { return received; }
        public String getUrl() { return url; }
        public List getUrlChain() { return Collections.singletonList(url); }
        public boolean wasCached() { return false; }
    }
    static final class Block extends UrlResponseInfo$HeaderBlock {
        final List<Map.Entry<String,String>> list=new ArrayList<>();
        final Map<String,List<String>> map=new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        Block(String[][] headers) { for(String[] h:headers) { list.add(new AbstractMap.SimpleImmutableEntry<>(h[0],h[1])); map.computeIfAbsent(h[0],k->new ArrayList<>()).add(h[1]); } }
        public List getAsList() { return Collections.unmodifiableList(list); }
        public Map getAsMap() { Map<String,List<String>> out=new TreeMap<>(String.CASE_INSENSITIVE_ORDER); map.forEach((k,v)->out.put(k,Collections.unmodifiableList(v))); return Collections.unmodifiableMap(out); }
    }
    static final class Failure extends CronetException { Failure() { super("HTTP/2 connection failed",null); } }
}
