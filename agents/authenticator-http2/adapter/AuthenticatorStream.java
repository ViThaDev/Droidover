import java.lang.reflect.*;
import java.nio.ByteBuffer;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import org.chromium.net.*;

public final class AuthenticatorStream extends ExperimentalBidirectionalStream {
    private final BidirectionalStream$Callback callback;
    private final Executor executor;
    private final Object session;
    private final String url;
    private volatile Info info;

    public AuthenticatorStream(
            String url,
            BidirectionalStream$Callback callback,
            Executor executor,
            String method,
            boolean delayed,
            String[][] headers) {
        this.callback = callback;
        this.executor = executor;
        this.url = url;
        try {
            Class<?> host = Class.forName("com.macapk.loader.AuthenticatorHttp2");
            session = host.getMethod("open", String.class, String.class, String[][].class, boolean.class, Consumer.class)
                    .invoke(null, url, method, headers, delayed, (Consumer<Object[]>) this::event);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("HTTP/2 transport unavailable", e);
        }
    }

    private Object call(String method, Class<?>[] types, Object... args) {
        try {
            return session.getClass().getMethod(method, types).invoke(session, args);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("HTTP/2 operation failed", e);
        }
    }

    public void start() { call("start", new Class<?>[0]); }
    public void read(ByteBuffer buffer) { call("read", new Class<?>[]{ByteBuffer.class}, buffer); }
    public void write(ByteBuffer buffer, boolean end) { call("write", new Class<?>[]{ByteBuffer.class, boolean.class}, buffer, end); }
    public void flush() { call("flush", new Class<?>[0]); }
    public void cancel() { call("cancel", new Class<?>[0]); }
    public boolean isDone() { return (Boolean) call("isDone", new Class<?>[0]); }

    private void event(Object[] event) {
        CompletableFuture<Void> finished = new CompletableFuture<>();
        executor.execute(() -> {
            try {
                switch ((String) event[0]) {
                    case "ready" -> callback.onStreamReady(this);
                    case "headers" -> {
                        info = new Info(url, (Integer) event[1], (String[][]) event[2]);
                        callback.onResponseHeadersReceived(this, info);
                    }
                    case "read" -> {
                        info.received += ((ByteBuffer) event[1]).position();
                        callback.onReadCompleted(this, info, (ByteBuffer) event[1], (Boolean) event[2]);
                    }
                    case "write" -> callback.onWriteCompleted(this, info, (ByteBuffer) event[1], (Boolean) event[2]);
                    case "trailers" -> callback.onResponseTrailersReceived(this, info, new Block((String[][]) event[1]));
                    case "success" -> callback.onSucceeded(this, info);
                    case "canceled" -> callback.onCanceled(this, info);
                    case "failed" -> callback.onFailed(this, info, new Failure());
                    default -> throw new IllegalArgumentException("Unknown transport event");
                }
                finished.complete(null);
            } catch (Throwable t) {
                finished.completeExceptionally(t);
            }
        });
        try {
            finished.get(30, TimeUnit.SECONDS);
        } catch (Exception e) {
            throw new IllegalStateException("Cronet callback did not complete", e);
        }
    }

    public static final class Builder extends ExperimentalBidirectionalStream$Builder {
        final String url;
        final BidirectionalStream$Callback callback;
        final Executor executor;
        String method = "POST";
        boolean delayed;
        final List<String[]> headers = new ArrayList<>();

        public Builder(String url, BidirectionalStream$Callback callback, Executor executor) {
            this.url = url;
            this.callback = Objects.requireNonNull(callback);
            this.executor = Objects.requireNonNull(executor);
        }

        public ExperimentalBidirectionalStream$Builder addHeader(String name, String value) { headers.add(new String[]{name, value}); return this; }
        public ExperimentalBidirectionalStream$Builder addRequestAnnotation(Object annotation) { return this; }
        public ExperimentalBidirectionalStream$Builder setHttpMethod(String value) { method = value; return this; }
        public ExperimentalBidirectionalStream$Builder setPriority(int priority) { return this; }
        public ExperimentalBidirectionalStream$Builder setTrafficStatsTag(int tag) { return this; }
        public ExperimentalBidirectionalStream$Builder setTrafficStatsUid(int uid) { return this; }
        public ExperimentalBidirectionalStream$Builder delayRequestHeadersUntilFirstFlush(boolean value) { delayed = value; return this; }
        public ExperimentalBidirectionalStream build() {
            return new AuthenticatorStream(url, callback, executor, method, delayed, headers.toArray(new String[0][]));
        }
    }

    static final class Info extends UrlResponseInfo {
        final String url;
        final int status;
        final Block headers;
        volatile long received;

        Info(String url, int status, String[][] headers) {
            this.url = url;
            this.status = status;
            String[][] complete = new String[headers.length + 1][];
            complete[0] = new String[]{":status", Integer.toString(status)};
            System.arraycopy(headers, 0, complete, 1, headers.length);
            this.headers = new Block(complete);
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
        final List<Map.Entry<String, String>> list = new ArrayList<>();
        final Map<String, List<String>> map = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);

        Block(String[][] headers) {
            for (String[] h : headers) {
                list.add(new AbstractMap.SimpleImmutableEntry<>(h[0], h[1]));
                map.computeIfAbsent(h[0], k -> new ArrayList<>()).add(h[1]);
            }
        }

        public List getAsList() { return Collections.unmodifiableList(list); }
        public Map getAsMap() {
            Map<String, List<String>> out = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
            map.forEach((k, v) -> out.put(k, Collections.unmodifiableList(v)));
            return Collections.unmodifiableMap(out);
        }
    }

    static final class Failure extends CronetException {
        Failure() { super("HTTP/2 connection failed", null); }
    }
}
