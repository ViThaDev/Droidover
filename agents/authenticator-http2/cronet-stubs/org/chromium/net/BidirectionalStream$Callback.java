package org.chromium.net;

import java.nio.ByteBuffer;

public abstract class BidirectionalStream$Callback {
    public void onStreamReady(ExperimentalBidirectionalStream stream) {}
    public void onResponseHeadersReceived(ExperimentalBidirectionalStream stream, UrlResponseInfo info) {}
    public void onReadCompleted(ExperimentalBidirectionalStream stream, UrlResponseInfo info, ByteBuffer buffer, boolean endOfStream) {}
    public void onWriteCompleted(ExperimentalBidirectionalStream stream, UrlResponseInfo info, ByteBuffer buffer, boolean endOfStream) {}
    public void onResponseTrailersReceived(ExperimentalBidirectionalStream stream, UrlResponseInfo info, UrlResponseInfo$HeaderBlock trailers) {}
    public void onSucceeded(ExperimentalBidirectionalStream stream, UrlResponseInfo info) {}
    public void onCanceled(ExperimentalBidirectionalStream stream, UrlResponseInfo info) {}
    public void onFailed(ExperimentalBidirectionalStream stream, UrlResponseInfo info, CronetException error) {}
}
