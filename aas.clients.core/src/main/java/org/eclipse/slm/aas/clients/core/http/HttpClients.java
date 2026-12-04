package org.eclipse.slm.aas.clients.core.http;

import feign.Client;
import feign.hc5.ApacheHttp5Client;
import org.apache.hc.client5.http.config.RequestConfig;
import org.apache.hc.client5.http.config.TlsConfig;
import org.apache.hc.client5.http.impl.DefaultHttpRequestRetryStrategy;
import org.apache.hc.client5.http.impl.classic.HttpClientBuilder;
import org.apache.hc.client5.http.impl.io.PoolingHttpClientConnectionManagerBuilder;
import org.apache.hc.client5.http.ssl.TlsSocketStrategy;
import org.apache.hc.core5.http.HttpResponse;
import org.apache.hc.core5.http.protocol.HttpContext;
import org.apache.hc.core5.util.TimeValue;
import org.apache.hc.core5.util.Timeout;

/**
 * Feign clients on Apache HttpClient 5 ({@code feign-hc5}, requires httpclient5 5.4 or later). Feign's default
 * client ({@code HttpURLConnection}) rejects PATCH, which the service APIs need.
 *
 * <p>The standard and the insecure client are each created once and shared by every Feign target, so all
 * AAS clients of an application share one connection pool and creating many clients (e.g. one per
 * submodel) opens no new pools. Connect and read timeouts and redirect handling are set per request by Feign
 * from {@code Request.Options}, so sharing is safe. Proxy and TLS system properties ({@code https.proxyHost},
 * {@code javax.net.ssl.trustStore}, ...) are honoured. Cookies and transparent decompression are off.
 *
 * <p><b>Pool and timeouts.</b> Each pool holds at most {@value #MAX_CONNECTIONS_PER_ROUTE} connections per host
 * and {@value #MAX_CONNECTIONS_TOTAL} in total. A request that finds no free connection waits at most
 * {@link #CONNECTION_REQUEST_TIMEOUT} (30 s) and then fails with a {@code ConnectionRequestTimeoutException}; this
 * wait is not part of the configured connect or read timeout. The TLS handshake is limited to
 * {@link #TLS_HANDSHAKE_TIMEOUT} (30 s). Both are fixed because the pool is shared by clients with different
 * configurations.
 *
 * <p><b>Retries.</b> An idempotent request (GET, HEAD, PUT, DELETE, OPTIONS, TRACE) is sent once more after an
 * I/O error such as a connection reset or {@code NoHttpResponseException}, which happens when the server has
 * closed a pooled keep-alive connection. POST and PATCH are never retried, and no request is retried because of a
 * response (e.g. 503 with {@code Retry-After}); Feign's own retryer is off as well.
 *
 * <p><b>Behaviour changes compared to {@code HttpURLConnection}:</b>
 * <ul>
 *   <li>redirects to another host are not followed when the request carries {@code Authorization} or
 *       {@code Cookie} headers; the 3xx response is returned as it is;</li>
 *   <li>redirects from {@code http} to {@code https} are followed;</li>
 *   <li>POST becomes GET on 301 and 302 (and 303); 307 and 308 keep the method and body;</li>
 *   <li>{@code /} in query parameter values is sent as {@code %2F};</li>
 *   <li>the single retry of idempotent requests described above.</li>
 * </ul>
 */
final class HttpClients {

    static final int MAX_CONNECTIONS_PER_ROUTE = 50;
    static final int MAX_CONNECTIONS_TOTAL = 200;
    /** Longest wait for a free pooled connection. */
    static final Timeout CONNECTION_REQUEST_TIMEOUT = Timeout.ofSeconds(30);
    /** Longest TLS handshake. */
    static final Timeout TLS_HANDSHAKE_TIMEOUT = Timeout.ofSeconds(30);

    private HttpClients() {
    }

    /** Shared client that validates certificates and host names. */
    static Client standard() {
        return Standard.CLIENT;
    }

    /** Shared client that accepts every certificate and host name. Only for development setups. */
    static Client insecure() {
        return Insecure.CLIENT;
    }

    /**
     * Creates a new client with its own connection pool.
     *
     * @param tls TLS strategy, or {@code null} for the JVM defaults and system properties
     */
    static Client create(TlsSocketStrategy tls) {
        return create(tls, MAX_CONNECTIONS_PER_ROUTE, CONNECTION_REQUEST_TIMEOUT);
    }

    /** Like {@link #create(TlsSocketStrategy)} with another pool size per host and lease timeout (tests). */
    static Client create(TlsSocketStrategy tls, int maxConnectionsPerRoute, Timeout connectionRequestTimeout) {
        var connections = PoolingHttpClientConnectionManagerBuilder.create()
                .setMaxConnPerRoute(maxConnectionsPerRoute)
                .setMaxConnTotal(MAX_CONNECTIONS_TOTAL)
                .setDefaultTlsConfig(defaultTlsConfig());
        if (tls != null) {
            connections.setTlsSocketStrategy(tls);
        } else {
            connections.useSystemProperties();
        }
        // feign-hc5 copies the client's default RequestConfig for every request and only overrides the connect
        // and response timeouts and redirects, so the connection request timeout is kept
        return new ApacheHttp5Client(HttpClientBuilder.create()
                .setConnectionManager(connections.build())
                .setDefaultRequestConfig(RequestConfig.copy(defaultRequestConfig())
                        .setConnectionRequestTimeout(connectionRequestTimeout).build())
                .setRetryStrategy(new IdempotentIoRetryStrategy())
                .useSystemProperties()
                .disableCookieManagement()
                .disableContentCompression()
                .build());
    }

    static RequestConfig defaultRequestConfig() {
        return RequestConfig.custom().setConnectionRequestTimeout(CONNECTION_REQUEST_TIMEOUT).build();
    }

    static TlsConfig defaultTlsConfig() {
        return TlsConfig.custom().setHandshakeTimeout(TLS_HANDSHAKE_TIMEOUT).build();
    }

    /**
     * One immediate retry of idempotent requests after I/O errors (HttpClient's default list of non-retriable
     * errors applies: timeouts, unknown hosts, refused connections, TLS errors). Never retries on a response.
     */
    private static final class IdempotentIoRetryStrategy extends DefaultHttpRequestRetryStrategy {

        IdempotentIoRetryStrategy() {
            super(1, TimeValue.ZERO_MILLISECONDS);
        }

        @Override
        public boolean retryRequest(HttpResponse response, int execCount, HttpContext context) {
            return false;
        }
    }

    private static final class Standard {
        static final Client CLIENT = create(null);
    }

    private static final class Insecure {
        static final Client CLIENT = InsecureClient.create();
    }
}
