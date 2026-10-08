package org.eclipse.slm.aas.clients.utils;

import org.junit.jupiter.api.Test;

import javax.net.ssl.SSLContext;

import static org.assertj.core.api.Assertions.assertThat;

class ClientUtilsTlsTests {

    @Test
    void httpClientBuilderValidatesCertificatesByDefault() throws Exception {
        var sslContext = ClientUtils.getHttpClientBuilder().build().sslContext();

        assertThat(sslContext).isSameAs(SSLContext.getDefault());
    }

    @Test
    void insecureHttpClientBuilderIsOnlyAvailableOnExplicitRequest() throws Exception {
        var sslContext = ClientUtils.getInsecureHttpClientBuilder().build().sslContext();

        assertThat(sslContext).isNotSameAs(SSLContext.getDefault());
    }

    @Test
    void apiClientCanBeCreatedSecureAndInsecure() {
        assertThat(ClientUtils.getApiClient("http://localhost:1", null)).isNotNull();
        assertThat(ClientUtils.getApiClient("http://localhost:1", null, true)).isNotNull();
    }
}
