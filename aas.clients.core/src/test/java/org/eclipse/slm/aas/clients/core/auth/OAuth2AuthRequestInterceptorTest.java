package org.eclipse.slm.aas.clients.core.auth;

import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import feign.RequestTemplate;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import java.time.Duration;

import static com.github.tomakehurst.wiremock.client.WireMock.*;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class OAuth2AuthRequestInterceptorTest {

    @RegisterExtension
    static WireMockExtension wm = WireMockExtension.newInstance().options(wireMockConfig().dynamicPort()).build();

    private String tokenUrl() {
        return wm.baseUrl() + "/token";
    }

    private static void apply(AuthRequestInterceptor interceptor) {
        interceptor.apply(new RequestTemplate());
    }

    @Test
    void cachesTokenAcrossCalls() {
        wm.stubFor(post("/token").willReturn(okJson("{\"access_token\":\"t1\",\"expires_in\":3600}")));
        var interceptor = new OAuth2AuthRequestInterceptor(tokenUrl(), "id", "secret");

        apply(interceptor);
        apply(interceptor);

        wm.verify(1, postRequestedFor(urlEqualTo("/token")));
    }

    @Test
    void refetchesWhenInsideRefreshMargin() {
        // expires_in=1 -> margin 0.5 s, cached for half its lifetime only
        wm.stubFor(post("/token").willReturn(okJson("{\"access_token\":\"t1\",\"expires_in\":1}")));
        var interceptor = new OAuth2AuthRequestInterceptor(tokenUrl(), "id", "secret");

        apply(interceptor);
        apply(interceptor);
        wm.verify(1, postRequestedFor(urlEqualTo("/token")));

        sleep(700);
        apply(interceptor);
        wm.verify(2, postRequestedFor(urlEqualTo("/token")));
    }

    @Test
    void zeroExpiresInIsAlwaysRefetched() {
        wm.stubFor(post("/token").willReturn(okJson("{\"access_token\":\"t1\",\"expires_in\":0}")));
        var interceptor = new OAuth2AuthRequestInterceptor(tokenUrl(), "id", "secret");

        apply(interceptor);
        apply(interceptor);

        wm.verify(2, postRequestedFor(urlEqualTo("/token")));
    }

    @Test
    void unauthorizedWithJsonBodyFailsWithTokenUrl() {
        wm.stubFor(post("/token").willReturn(aResponse().withStatus(401)
                .withHeader("Content-Type", "application/json").withBody("{\"error\":\"invalid_client\"}")));
        var interceptor = new OAuth2AuthRequestInterceptor(tokenUrl(), "id", "secret");

        assertThatThrownBy(() -> apply(interceptor))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining(tokenUrl());
    }

    @Test
    void errorWithoutBodyFailsWithTokenUrl() {
        wm.stubFor(post("/token").willReturn(aResponse().withStatus(500)));
        var interceptor = new OAuth2AuthRequestInterceptor(tokenUrl(), "id", "secret");

        assertThatThrownBy(() -> apply(interceptor))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining(tokenUrl());
    }

    @Test
    void encodesCredentialsBeforeBase64() {
        wm.stubFor(post("/token").willReturn(okJson("{\"access_token\":\"t1\",\"expires_in\":3600}")));
        var interceptor = new OAuth2AuthRequestInterceptor(tokenUrl(), "my id", "p:a+ss&");

        apply(interceptor);

        var expected = java.util.Base64.getEncoder().encodeToString(
                "my+id:p%3Aa%2Bss%26".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        wm.verify(postRequestedFor(urlEqualTo("/token")).withHeader("Authorization", equalTo("Basic " + expected)));
    }

    @Test
    void readTimeoutIsApplied() {
        wm.stubFor(post("/token").willReturn(okJson("{\"access_token\":\"t1\",\"expires_in\":3600}")
                .withFixedDelay(1500)));
        var interceptor = new OAuth2AuthRequestInterceptor(tokenUrl(), "id", "secret",
                Duration.ofSeconds(2), Duration.ofMillis(200));

        assertThatThrownBy(() -> apply(interceptor))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining(tokenUrl());
    }

    private static void sleep(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
