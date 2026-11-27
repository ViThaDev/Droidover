// Compile-only Cronet ABI declarations; never packaged.
package org.chromium.net;
public abstract class BidirectionalStream { public abstract void start(); public abstract void read(java.nio.ByteBuffer b); public abstract void write(java.nio.ByteBuffer b,boolean e); public abstract void flush(); public abstract void cancel(); public abstract boolean isDone(); }
