// Compile-only Cronet ABI declarations; never packaged.
package org.chromium.net;
public abstract class UrlResponseInfo { public abstract java.util.Map getAllHeaders(); public abstract java.util.List getAllHeadersAsList(); public abstract int getHttpStatusCode(); public abstract String getHttpStatusText(); public abstract String getNegotiatedProtocol(); public abstract String getProxyServer(); public abstract long getReceivedByteCount(); public abstract String getUrl(); public abstract java.util.List getUrlChain(); public abstract boolean wasCached(); }
