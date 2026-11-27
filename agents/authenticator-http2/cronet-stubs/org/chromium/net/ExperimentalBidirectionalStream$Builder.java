package org.chromium.net;

public abstract class ExperimentalBidirectionalStream$Builder {
    public abstract ExperimentalBidirectionalStream$Builder addHeader(String name, String value);
    public abstract ExperimentalBidirectionalStream$Builder addRequestAnnotation(Object annotation);
    public abstract ExperimentalBidirectionalStream$Builder setHttpMethod(String method);
    public abstract ExperimentalBidirectionalStream$Builder setPriority(int priority);
    public abstract ExperimentalBidirectionalStream$Builder setTrafficStatsTag(int tag);
    public abstract ExperimentalBidirectionalStream$Builder setTrafficStatsUid(int uid);
    public abstract ExperimentalBidirectionalStream$Builder delayRequestHeadersUntilFirstFlush(boolean delay);
    public abstract ExperimentalBidirectionalStream build();
}
