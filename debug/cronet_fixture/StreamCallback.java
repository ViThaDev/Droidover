package macapk.fixture;
import org.chromium.net.*;
public final class StreamCallback extends BidirectionalStream$Callback {
 public final java.util.concurrent.CountDownLatch terminal=new java.util.concurrent.CountDownLatch(1);
 public volatile String outcome;
 public void onStreamReady(BidirectionalStream s) {}
 public void onResponseHeadersReceived(BidirectionalStream s,UrlResponseInfo i) {}
 public void onReadCompleted(BidirectionalStream s,UrlResponseInfo i,java.nio.ByteBuffer b,boolean e) {}
 public void onWriteCompleted(BidirectionalStream s,UrlResponseInfo i,java.nio.ByteBuffer b,boolean e) {}
 public void onSucceeded(BidirectionalStream s,UrlResponseInfo i) { outcome="success";terminal.countDown(); }
 public void onFailed(BidirectionalStream s,UrlResponseInfo i,CronetException e) { outcome="failed";terminal.countDown(); }
 public void onCanceled(BidirectionalStream s,UrlResponseInfo i) { outcome="canceled";terminal.countDown(); }
}
