package org.eclipse.slm.aas.clients.core.http;

import feign.Client;

import javax.net.ssl.SSLContext;
import javax.net.ssl.TrustManager;
import javax.net.ssl.X509TrustManager;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.security.cert.X509Certificate;

/** Feign client that accepts every certificate and host name. Only for development setups. */
final class InsecureClient {

    private InsecureClient() {
    }

    static Client create() {
        try {
            TrustManager[] trustAll = {new X509TrustManager() {
                @Override
                public void checkClientTrusted(X509Certificate[] chain, String authType) {
                }

                @Override
                public void checkServerTrusted(X509Certificate[] chain, String authType) {
                }

                @Override
                public X509Certificate[] getAcceptedIssuers() {
                    return new X509Certificate[0];
                }
            }};
            var sslContext = SSLContext.getInstance("TLS");
            sslContext.init(null, trustAll, new SecureRandom());
            return new Client.Default(sslContext.getSocketFactory(), (hostname, session) -> true);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("Failed to initialize insecure SSL client", e);
        }
    }
}
