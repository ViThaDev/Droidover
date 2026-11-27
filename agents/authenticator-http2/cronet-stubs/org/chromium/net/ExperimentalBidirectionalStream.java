package org.chromium.net;

import java.nio.ByteBuffer;

public abstract class ExperimentalBidirectionalStream {
    public abstract void start();
    public abstract void read(ByteBuffer buffer);
    public abstract void write(ByteBuffer buffer, boolean endOfStream);
    public abstract void flush();
    public abstract void cancel();
    public abstract boolean isDone();
}
