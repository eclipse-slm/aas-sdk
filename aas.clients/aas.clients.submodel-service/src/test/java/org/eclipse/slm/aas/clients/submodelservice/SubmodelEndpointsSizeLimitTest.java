package org.eclipse.slm.aas.clients.submodelservice;

import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultEndpoint;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultProtocolInformation;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultSubmodelDescriptor;
import org.eclipse.slm.aas.clients.core.error.RedirectException;
import org.eclipse.slm.aas.clients.core.error.ResponseTooLargeException;
import org.eclipse.slm.aas.clients.core.http.AasClientConfig;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import java.util.List;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** {@link SubmodelEndpoints#forDescriptor(org.eclipse.digitaltwin.aas4j.v3.model.SubmodelDescriptor, AasClientConfig, long)}. */
class SubmodelEndpointsSizeLimitTest {

    @RegisterExtension
    static WireMockExtension wm = WireMockExtension.newInstance().options(wireMockConfig().dynamicPort()).build();

    private SubmodelServiceClient client(long maxBytes) {
        return client(maxBytes, true);
    }

    private SubmodelServiceClient client(long maxBytes, boolean followRedirects) {
        var descriptor = new DefaultSubmodelDescriptor.Builder().id("urn:x").endpoints(List.of(
                new DefaultEndpoint.Builder()._interface("SUBMODEL-3.0").protocolInformation(
                        new DefaultProtocolInformation.Builder().href(wm.baseUrl() + "/submodels/eA").build())
                        .build())).build();
        return SubmodelEndpoints.forDescriptor(descriptor, new AasClientConfig("http://unused", null, false, null,
                null, null, null), maxBytes, followRedirects);
    }

    @Test
    void refusesBodiesAboveTheLimitByLengthAndWhileReading() {
        var body = "x".repeat(20_000);
        wm.stubFor(get(urlPathEqualTo("/submodels/eA/submodel-elements/File/attachment")).willReturn(aResponse()
                .withStatus(200).withHeader("Content-Type", "application/octet-stream").withBody(body)));
        wm.stubFor(get(urlPathEqualTo("/submodels/eA/submodel-elements/Chunked/attachment")).willReturn(aResponse()
                .withStatus(200).withHeader("Content-Type", "application/octet-stream").withBody(body)
                .withChunkedDribbleDelay(4, 10)));

        assertThatThrownBy(() -> client(10_000).getAttachment("File")).isInstanceOf(ResponseTooLargeException.class)
                .hasMessageContaining("limit of 10000 bytes");
        assertThatThrownBy(() -> client(10_000).getAttachment("Chunked"))
                .isInstanceOf(ResponseTooLargeException.class)
                .satisfies(e -> assertThat(((ResponseTooLargeException) e).maxBytes()).isEqualTo(10_000));
        assertThat(client(20_000).getAttachment("File").content()).hasSize(20_000);
        assertThat(client(0).getAttachment("Chunked").content()).hasSize(20_000);
        assertThatThrownBy(() -> client(-1)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void refusesLargeJsonBodies() {
        wm.stubFor(get(urlPathEqualTo("/submodels/eA")).willReturn(aResponse().withStatus(200)
                .withHeader("Content-Type", "application/json")
                .withBody("{\"modelType\":\"Submodel\",\"id\":\"urn:x\",\"idShort\":\"" + "a".repeat(5_000) + "\"}")
                .withChunkedDribbleDelay(3, 10)));

        assertThatThrownBy(() -> client(1_000).getSubmodel()).isInstanceOf(ResponseTooLargeException.class);
        assertThat(client(10_000).getSubmodel().getId()).isEqualTo("urn:x");
    }

    @Test
    void followsNoRedirectIfAsked() {
        wm.stubFor(get(urlPathEqualTo("/submodels/eA")).willReturn(aResponse().withStatus(302)
                .withHeader("Location", wm.baseUrl() + "/elsewhere")));
        wm.stubFor(get(urlPathEqualTo("/elsewhere")).willReturn(aResponse().withStatus(200)
                .withHeader("Content-Type", "application/json")
                .withBody("{\"modelType\":\"Submodel\",\"id\":\"urn:x\"}")));

        assertThatThrownBy(() -> client(1_000, false).getSubmodel())
                .isInstanceOfSatisfying(RedirectException.class, e -> {
                    assertThat(e.getStatus()).isEqualTo(302);
                    assertThat(e.getLocation()).hasValue(wm.baseUrl() + "/elsewhere");
                });
        wm.verify(0, com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor(urlPathEqualTo("/elsewhere")));
        assertThat(client(1_000, true).getSubmodel().getId()).isEqualTo("urn:x");
    }
}
