package org.eclipse.slm.aas.clients.core.http;

import com.fasterxml.jackson.databind.JsonNode;
import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import feign.Headers;
import feign.Param;
import feign.RequestLine;
import feign.RetryableException;
import org.eclipse.digitaltwin.aas4j.v3.model.SubmodelDescriptor;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultEndpoint;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultProtocolInformation;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultSubmodelDescriptor;
import org.eclipse.slm.aas.clients.core.auth.BearerTokenAuthRequestInterceptor;
import org.eclipse.slm.aas.clients.core.error.AasClientException;
import org.eclipse.slm.aas.clients.core.error.NotFoundException;
import org.eclipse.slm.aas.clients.core.profile.ProfileSelection;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.Duration;

import static com.github.tomakehurst.wiremock.client.WireMock.*;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AasFeignClientFactoryTest {

    @RegisterExtension
    static WireMockExtension wm = WireMockExtension.newInstance().options(wireMockConfig().dynamicPort()).build();

    interface TestApi {
        @RequestLine("GET /things/{id}")
        SubmodelDescriptor get(@Param("id") String id);

        @RequestLine("POST /things")
        void post(SubmodelDescriptor body);

        @RequestLine("GET /raw")
        JsonNode raw();
    }

    private static AasClientConfig config(String baseUrl) {
        return new AasClientConfig(baseUrl, null, false, null, null, null, null);
    }

    @Test
    void sendsAcceptHeaderAndAuthAndDecodesAasModel() {
        wm.stubFor(get("/things/abc").willReturn(okJson("""
                {"id":"urn:x:1","idShort":"s1","endpoints":[{"interface":"SUBMODEL-3.0",
                "protocolInformation":{"href":"http://x/submodels/1"}}]}""")));
        var config = new AasClientConfig(wm.baseUrl(), new BearerTokenAuthRequestInterceptor("t0k"),
                false, null, null, null, null);

        var descriptor = AasFeignClientFactory.create(TestApi.class, config).get("abc");

        assertThat(descriptor.getId()).isEqualTo("urn:x:1");
        assertThat(descriptor.getEndpoints()).singleElement()
                .satisfies(e -> assertThat(e.getProtocolInformation().getHref()).isEqualTo("http://x/submodels/1"));
        wm.verify(getRequestedFor(urlEqualTo("/things/abc"))
                .withHeader("Accept", equalTo("application/json"))
                .withHeader("Authorization", equalTo("Bearer t0k")));
    }

    @Test
    void encodesBodyAsCompactJsonWithContentType() {
        wm.stubFor(post("/things").willReturn(created()));
        var descriptor = new DefaultSubmodelDescriptor.Builder()
                .id("urn:x:1")
                .endpoints(new DefaultEndpoint.Builder()._interface("SUBMODEL-3.0")
                        .protocolInformation(new DefaultProtocolInformation.Builder().href("http://x").build())
                        .build())
                .build();

        AasFeignClientFactory.create(TestApi.class, config(wm.baseUrl())).post(descriptor);

        wm.verify(postRequestedFor(urlEqualTo("/things"))
                .withHeader("Content-Type", containing("application/json"))
                .withRequestBody(matchingJsonPath("$.id", equalTo("urn:x:1")))
                .withRequestBody(matchingJsonPath("$.endpoints[0].interface", equalTo("SUBMODEL-3.0")))
                .withRequestBody(notContaining("\n")));
    }

    @Test
    void mapsErrorsToAasExceptions() {
        wm.stubFor(get("/things/missing").willReturn(notFound()));

        assertThatThrownBy(() -> AasFeignClientFactory.create(TestApi.class, config(wm.baseUrl())).get("missing"))
                .isInstanceOf(NotFoundException.class);
    }

    @Test
    void appliesReadTimeoutWithoutRetrying() {
        wm.stubFor(get("/raw").willReturn(okJson("{}").withFixedDelay(1500)));
        var config = new AasClientConfig(wm.baseUrl(), null, false, null, Duration.ofMillis(200), null, null);

        assertThatThrownBy(() -> AasFeignClientFactory.create(TestApi.class, config).raw())
                .isInstanceOf(RetryableException.class);
        wm.verify(1, getRequestedFor(urlEqualTo("/raw")));
    }

    @Test
    void errorExceptionCarriesMessageText() {
        wm.stubFor(get("/things/gone").willReturn(aResponse().withStatus(404)
                .withHeader("Content-Type", "application/json")
                .withBody("{\"messages\":[{\"code\":\"404\",\"messageType\":\"Error\",\"text\":\"gone\"}]}")));

        assertThatThrownBy(() -> AasFeignClientFactory.create(TestApi.class, config(wm.baseUrl())).get("gone"))
                .isInstanceOf(NotFoundException.class)
                .hasMessageContaining("gone");
    }

    @Test
    void doesNotFollowRedirectWhenDisabled() {
        wm.stubFor(get("/redir").willReturn(aResponse().withStatus(302).withHeader("Location", wm.baseUrl() + "/target")));
        wm.stubFor(get("/target").willReturn(okJson("{}")));

        assertThatThrownBy(() -> AasFeignClientFactory.create(RedirApi.class, config(wm.baseUrl()),
                FeignOptions.defaults().withFollowRedirects(false)).redir())
                .isInstanceOf(AasClientException.class)
                .satisfies(e -> assertThat(((AasClientException) e).getStatus()).isEqualTo(302));
        wm.verify(0, getRequestedFor(urlEqualTo("/target")));
    }

    @Test
    void keepsCallerSetAcceptHeader() {
        wm.stubFor(get("/accept").willReturn(okJson("{}")));

        AasFeignClientFactory.create(AcceptApi.class, config(wm.baseUrl())).accept();

        wm.verify(getRequestedFor(urlEqualTo("/accept")).withHeader("Accept", equalTo("text/plain")));
    }

    interface RawApi {
        @RequestLine("GET /bytes")
        byte[] bytes();

        @RequestLine("GET /text")
        String text();

        @RequestLine("GET /stream")
        InputStream stream();

        @RequestLine("GET /model")
        SubmodelDescriptor model();
    }

    @Test
    void defaultDecoderPassesRawTypesThroughAndUsesJacksonOtherwise() throws Exception {
        // A JSON body would be parsed by Jackson; raw types must receive it verbatim.
        var json = "{\"id\":\"urn:x:1\"}";
        wm.stubFor(get("/bytes").willReturn(aResponse().withStatus(200)
                .withHeader("Content-Type", "application/octet-stream").withBody(new byte[] {1, 2, 3})));
        wm.stubFor(get("/text").willReturn(okJson(json)));
        wm.stubFor(get("/stream").willReturn(okJson(json)));
        wm.stubFor(get("/model").willReturn(okJson(json)));

        var api = AasFeignClientFactory.create(RawApi.class, config(wm.baseUrl()));

        assertThat(api.bytes()).containsExactly(1, 2, 3);
        assertThat(api.text()).isEqualTo(json);
        try (var in = api.stream()) {
            assertThat(new String(in.readAllBytes(), StandardCharsets.UTF_8)).isEqualTo(json);
        }
        assertThat(api.model().getId()).isEqualTo("urn:x:1");
    }

    @Test
    void usesCustomEncoderAndDecoderFromOptions() {
        wm.stubFor(post("/things").willReturn(okJson("{}")));
        wm.stubFor(get("/things/x").willReturn(okJson("{}")));
        var marker = new DefaultSubmodelDescriptor.Builder().id("custom").build();
        var options = FeignOptions.defaults()
                .withEncoder((object, bodyType, template) -> template.body("encoded-by-custom"))
                .withDecoder((response, type) -> marker);

        var api = AasFeignClientFactory.create(TestApi.class, config(wm.baseUrl()), options);
        api.post(new DefaultSubmodelDescriptor.Builder().id("ignored").build());

        assertThat(api.get("x")).isSameAs(marker);
        wm.verify(postRequestedFor(urlEqualTo("/things")).withRequestBody(equalTo("encoded-by-custom")));
    }

    @Test
    void feignOptionsDefaultsAndValidation() {
        var defaults = FeignOptions.defaults();

        assertThat(defaults.followRedirects()).isTrue();
        assertThat(defaults.encoder()).isInstanceOf(AasJsonEncoder.class);
        assertThat(defaults.decoder()).isInstanceOf(AasDecoder.class);
        assertThat(defaults.withFollowRedirects(false).followRedirects()).isFalse();
        assertThat(defaults.withFollowRedirects(false).encoder()).isSameAs(defaults.encoder());
        assertThatThrownBy(() -> defaults.withEncoder(null)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> defaults.withDecoder(null)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> AasFeignClientFactory.create(TestApi.class, config(wm.baseUrl()), null))
                .isInstanceOf(NullPointerException.class);
    }

    interface RedirApi {
        @RequestLine("GET /redir")
        JsonNode redir();
    }

    interface AcceptApi {
        @RequestLine("GET /accept")
        @Headers("Accept: text/plain")
        JsonNode accept();
    }

    @Test
    void configRejectsNonPositiveTimeouts() {
        assertThatThrownBy(() -> new AasClientConfig("http://h", null, false, Duration.ZERO, null, null, null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new AasClientConfig("http://h", null, false, null, Duration.ofSeconds(-1), null, null))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void configRejectsEmptyBaseUrlAfterStrippingSlashes() {
        assertThatThrownBy(() -> new AasClientConfig("/", null, false, null, null, null, null))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void configNormalizesBaseUrlAndAppliesDefaults() {
        var config = new AasClientConfig("http://host/api/v3.0/", null, false, null, null, null, null);

        assertThat(config.baseUrl()).isEqualTo("http://host/api/v3.0");
        assertThat(config.connectTimeout()).isEqualTo(AasClientConfig.DEFAULT_CONNECT_TIMEOUT);
        assertThat(config.readTimeout()).isEqualTo(AasClientConfig.DEFAULT_READ_TIMEOUT);
        assertThat(config.profileSelection()).isEqualTo(ProfileSelection.none());
        assertThatThrownBy(() -> new AasClientConfig(" ", null, false, null, null, null, null))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
