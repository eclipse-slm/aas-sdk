package org.eclipse.slm.aas.clients.core.http;

import feign.Client;
import feign.hc5.ApacheHttp5Client;
import org.apache.hc.client5.http.impl.classic.HttpClientBuilder;
import org.apache.hc.client5.http.impl.io.PoolingHttpClientConnectionManagerBuilder;
import org.apache.hc.client5.http.ssl.TlsSocketStrategy;

/**
 * Feign clients on Apache HttpClient 5 ({@code feign-hc5}). Feign's default client
 * ({@code HttpURLConnection}) rejects PATCH, which the service APIs need.
 *
 * <p>The standard and the insecure client are each created once and shared by every Feign target, so all
 * AAS clients of an application share one connection pool and creating many clients (e.g. one per
 * submodel) opens no new pools. Timeouts and redirect handling are set per request by Feign from
 * {@code Request.Options}, so sharing is safe. Automatic retries are off (the factory never retries),
 * and so are cookies and transparent decompression, as with {@code HttpURLConnection}. Proxy and TLS
 * system properties ({@code https.proxyHost}, {@code javax.net.ssl.trustStore}, ...) are honoured.
 */
final class HttpClients {

    static final int MAX_CONNECTIONS_PER_ROUTE = 50;
    static final int MAX_CONNECTIONS_TOTAL = 200;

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
        var connections = PoolingHttpClientConnectionManagerBuilder.create()
                .setMaxConnPerRoute(MAX_CONNECTIONS_PER_ROUTE)
                .setMaxConnTotal(MAX_CONNECTIONS_TOTAL);
        if (tls != null) {
            connections.setTlsSocketStrategy(tls);
        } else {
            connections.useSystemProperties();
        }
        return new ApacheHttp5Client(HttpClientBuilder.create()
                .setConnectionManager(connections.build())
                .useSystemProperties()
                .disableAutomaticRetries()
                .disableCookieManagement()
                .disableContentCompression()
                .build());
    }

    private static final class Standard {
        static final Client CLIENT = create(null);
    }

    private static final class Insecure {
        static final Client CLIENT = InsecureClient.create();
    }
}
