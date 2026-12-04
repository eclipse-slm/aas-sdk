package org.eclipse.slm.aas.clients.core.http;

import org.eclipse.slm.aas.core.json.AasJson;
import com.fasterxml.jackson.databind.JsonNode;
import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import com.github.tomakehurst.wiremock.http.Fault;
import com.github.tomakehurst.wiremock.stubbing.Scenario;
import feign.Headers;
import feign.Request;
import feign.RequestLine;
import feign.RetryableException;
import org.apache.hc.core5.http.ConnectionRequestTimeoutException;
import org.apache.hc.core5.util.Timeout;
import org.eclipse.slm.aas.clients.core.error.ServerErrorException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import javax.net.ssl.SSLException;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import static com.github.tomakehurst.wiremock.client.WireMock.*;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** The Feign factory sends requests with Apache HttpClient 5 (PATCH, TLS, redirects, retries, pool limits). */
class HttpClientsTest {

    @RegisterExtension
    static WireMockExtension wm = WireMockExtension.newInstance()
            .options(wireMockConfig().dynamicPort().dynamicHttpsPort()).build();

    interface Api {
        @RequestLine("PATCH /things/1")
        @Headers("Content-Type: application/json")
        void patch(JsonNode body);

        @RequestLine("GET /things/1")
        JsonNode get();

        @RequestLine("POST /things")
        @Headers("Content-Type: application/json")
        void post(JsonNode body);
    }

    private static Api api(String baseUrl, boolean insecure) {
        return AasFeignClientFactory.create(Api.class,
                new AasClientConfig(baseUrl, null, insecure, null, null, null, null));
    }

    private static String httpUrl() {
        return "http://localhost:" + wm.getRuntimeInfo().getHttpPort();
    }

    private static String httpsUrl() {
        return "https://localhost:" + wm.getRuntimeInfo().getHttpsPort();
    }

    @Test
    void sendsPatchWithBody() throws Exception {
        wm.stubFor(patch(urlEqualTo("/things/1")).willReturn(noContent()));

        api(httpUrl(), false).patch(AasJson.mapper().readTree("{\"idShort\":\"x\"}"));

        wm.verify(patchRequestedFor(urlEqualTo("/things/1"))
                .withHeader("Content-Type", containing("application/json"))
                .withRequestBody(equalToJson("{\"idShort\":\"x\"}")));
    }

    @Test
    void sharesOneClientPerTrustMode() {
        assertThat(HttpClients.standard()).isSameAs(HttpClients.standard());
        assertThat(HttpClients.insecure()).isSameAs(HttpClients.insecure());
        assertThat(HttpClients.standard()).isNotSameAs(HttpClients.insecure());
    }

    @Test
    void rejectsSelfSignedCertificateByDefault() {
        wm.stubFor(get("/things/1").willReturn(okJson("{}")));

        assertThatThrownBy(() -> api(httpsUrl(), false).get())
                .isInstanceOf(RetryableException.class)
                .hasCauseInstanceOf(SSLException.class);
    }

    @Test
    void insecureClientAcceptsSelfSignedCertificateAndAnyHostName() {
        wm.stubFor(get("/things/1").willReturn(okJson("{\"ok\":true}")));

        // WireMock's certificate is issued for "localhost", not for 127.0.0.1
        var body = api("https://127.0.0.1:" + wm.getRuntimeInfo().getHttpsPort(), true).get();

        assertThat(body.get("ok").asBoolean()).isTrue();
    }

    @Test
    void doesNotRetryServiceUnavailable() {
        wm.stubFor(get("/things/1").willReturn(aResponse().withStatus(503).withHeader("Retry-After", "1")));

        assertThatThrownBy(() -> api(httpUrl(), false).get()).isInstanceOf(ServerErrorException.class);
        wm.verify(1, getRequestedFor(urlEqualTo("/things/1")));
    }

    @Test
    void followsRedirectsByDefault() {
        wm.stubFor(get("/things/1").willReturn(aResponse().withStatus(302).withHeader("Location", "/things/2")));
        wm.stubFor(get("/things/2").willReturn(okJson("{\"moved\":true}")));

        assertThat(api(httpUrl(), false).get().get("moved").asBoolean()).isTrue();
    }

    @Test
    void retriesIdempotentRequestOnceAfterConnectionReset() {
        wm.stubFor(get("/things/1").inScenario("reset").whenScenarioStateIs(Scenario.STARTED)
                .willReturn(aResponse().withFault(Fault.CONNECTION_RESET_BY_PEER)).willSetStateTo("recovered"));
        wm.stubFor(get("/things/1").inScenario("reset").whenScenarioStateIs("recovered")
                .willReturn(okJson("{\"ok\":true}")));

        assertThat(api(httpUrl(), false).get().get("ok").asBoolean()).isTrue();
        wm.verify(2, getRequestedFor(urlEqualTo("/things/1")));
    }

    @Test
    void retriesIdempotentRequestOnlyOnce() {
        wm.stubFor(get("/things/1").willReturn(aResponse().withFault(Fault.CONNECTION_RESET_BY_PEER)));

        assertThatThrownBy(() -> api(httpUrl(), false).get()).isInstanceOf(RetryableException.class);
        wm.verify(2, getRequestedFor(urlEqualTo("/things/1")));
    }

    @Test
    void doesNotRetryNonIdempotentRequestAfterConnectionReset() {
        wm.stubFor(post("/things").willReturn(aResponse().withFault(Fault.CONNECTION_RESET_BY_PEER)));

        assertThatThrownBy(() -> api(httpUrl(), false).post(AasJson.mapper().createObjectNode()))
                .isInstanceOf(RetryableException.class);
        wm.verify(1, postRequestedFor(urlEqualTo("/things")));
    }

    @Test
    void defaultsBoundConnectionLeasesAndTlsHandshakes() {
        assertThat(HttpClients.defaultRequestConfig().getConnectionRequestTimeout())
                .isEqualTo(HttpClients.CONNECTION_REQUEST_TIMEOUT);
        assertThat(HttpClients.CONNECTION_REQUEST_TIMEOUT).isEqualTo(Timeout.ofSeconds(30));
        assertThat(HttpClients.defaultTlsConfig().getHandshakeTimeout()).isEqualTo(HttpClients.TLS_HANDSHAKE_TIMEOUT);
        assertThat(HttpClients.TLS_HANDSHAKE_TIMEOUT).isEqualTo(Timeout.ofSeconds(30));
    }

    @Test
    void waitsForAPooledConnectionOnlyUntilTheLeaseTimeout() throws Exception {
        wm.stubFor(get("/slow").willReturn(ok("slow").withFixedDelay(3000)));
        wm.stubFor(get("/fast").willReturn(ok("fast")));
        // one connection per host; the slow request holds it
        var client = HttpClients.create(null, 1, Timeout.ofMilliseconds(200));
        var options = new Request.Options(1, TimeUnit.SECONDS, 10, TimeUnit.SECONDS, true);
        var slow = CompletableFuture.runAsync(() -> {
            try {
                client.execute(request("/slow"), options).close();
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        });
        while (wm.findAll(getRequestedFor(urlEqualTo("/slow"))).isEmpty()) {
            Thread.onSpinWait();
        }

        var start = System.nanoTime();
        assertThatThrownBy(() -> client.execute(request("/fast"), options))
                .isInstanceOf(ConnectionRequestTimeoutException.class);
        assertThat(TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start)).isLessThan(2000);
        slow.get(10, TimeUnit.SECONDS);
    }

    private static Request request(String path) {
        return Request.create(Request.HttpMethod.GET, httpUrl() + path, Map.of(), null, StandardCharsets.UTF_8, null);
    }
}
