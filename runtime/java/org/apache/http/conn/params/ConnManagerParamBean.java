package org.apache.http.conn.params;

import org.apache.http.params.HttpParams;

public class ConnManagerParamBean {
    private final HttpParams params;

    public ConnManagerParamBean(HttpParams params) {
        this.params = java.util.Objects.requireNonNull(params);
    }

    public void setTimeout(long timeout) { ConnManagerParams.setTimeout(params, timeout); }

    public void setMaxTotalConnections(int count) {
        ConnManagerParams.setMaxTotalConnections(params, count);
    }

    public void setConnectionsPerRoute(ConnPerRouteBean limits) {
        ConnManagerParams.setMaxConnectionsPerRoute(params, limits);
    }
}
