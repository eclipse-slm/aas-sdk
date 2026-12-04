package org.eclipse.slm.aas.clients.core.http;

import feign.Client;
import org.apache.hc.client5.http.ssl.DefaultClientTlsStrategy;
import org.apache.hc.client5.http.ssl.HostnameVerificationPolicy;
import org.apache.hc.client5.http.ssl.NoopHostnameVerifier;

import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLEngine;
import javax.net.ssl.TrustManager;
import javax.net.ssl.X509ExtendedTrustManager;
import java.net.Socket;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.security.cert.X509Certificate;

/**
 * Feign client on Apache HttpClient 5 that accepts every certificate and host name (trust-all
 * {@link SSLContext}, {@link NoopHostnameVerifier}). Only for development setups. Use the shared instance
 * {@link HttpClients#insecure()}.
 *
 * <p>The trust manager is an {@link X509ExtendedTrustManager}, so the JDK does not add its own host name
 * check, and the TLS strategy uses {@link HostnameVerificationPolicy#CLIENT}, so HttpClient does not ask
 * the JDK for one either; only the (no-op) client verifier runs.
 */
final class InsecureClient {

    private InsecureClient() {
    }

    static Client create() {
        return HttpClients.create(new DefaultClientTlsStrategy(trustAllContext(),
                HostnameVerificationPolicy.CLIENT, NoopHostnameVerifier.INSTANCE));
    }

    static SSLContext trustAllContext() {
        try {
            TrustManager[] trustAll = {new X509ExtendedTrustManager() {
                @Override
                public void checkClientTrusted(X509Certificate[] chain, String authType) {
                }

                @Override
                public void checkServerTrusted(X509Certificate[] chain, String authType) {
                }

                @Override
                public void checkClientTrusted(X509Certificate[] chain, String authType, Socket socket) {
                }

                @Override
                public void checkServerTrusted(X509Certificate[] chain, String authType, Socket socket) {
                }

                @Override
                public void checkClientTrusted(X509Certificate[] chain, String authType, SSLEngine engine) {
                }

                @Override
                public void checkServerTrusted(X509Certificate[] chain, String authType, SSLEngine engine) {
                }

                @Override
                public X509Certificate[] getAcceptedIssuers() {
                    return new X509Certificate[0];
                }
            }};
            var sslContext = SSLContext.getInstance("TLS");
            sslContext.init(null, trustAll, new SecureRandom());
            return sslContext;
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("Failed to initialize insecure SSL client", e);
        }
    }
}
