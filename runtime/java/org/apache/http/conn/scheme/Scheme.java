package org.apache.http.conn.scheme;
public final class Scheme {
    private final String name;
    private final int defaultPort;
    private final Object factory;
    public Scheme(String name, SocketFactory factory, int port) {
        this(name, port, factory);
    }
    public Scheme(String name, int port, Object factory) {
        this.name = name; this.defaultPort = port;
        this.factory = factory;
    }
    public String getName() { return name; }
    public int getDefaultPort() { return defaultPort; }
    public SocketFactory getSocketFactory() { return (SocketFactory) factory; }
}
