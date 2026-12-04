package org.eclipse.slm.aas.clients.core.serialization;

import org.eclipse.slm.aas.core.serialization.SerializationFormat;
import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import org.eclipse.slm.aas.clients.core.http.AasClientConfig;
import org.eclipse.slm.aas.clients.core.http.AasFeignClientFactory;
import org.eclipse.slm.aas.core.version.ApiVersion;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import java.util.List;

import static com.github.tomakehurst.wiremock.client.WireMock.*;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.assertj.core.api.Assertions.assertThat;

class SerializationApiTest {

    @RegisterExtension
    static WireMockExtension wm = WireMockExtension.newInstance().options(wireMockConfig().dynamicPort()).build();

    private SerializationApi api() {
        return AasFeignClientFactory.create(SerializationApi.class,
                new AasClientConfig(wm.baseUrl(), null, false, null, null, null, null));
    }

    @Test
    void repeatsIdsAndSendsAcceptHeader() {
        wm.stubFor(get(urlPathEqualTo("/serialization")).willReturn(aResponse().withStatus(200)
                .withHeader("Content-Type", "application/aas+zip").withBody(new byte[] {80, 75})));

        var aasx = api().generateSerialization(List.of("YQ"), List.of("Yg", "Yw"), false,
                SerializationFormat.AASX.mediaType(ApiVersion.V3_2));

        assertThat(aasx.content()).containsExactly(80, 75);
        assertThat(aasx.contentType()).isEqualTo("application/aas+zip");
        wm.verify(getRequestedFor(urlEqualTo(
                "/serialization?aasIds=YQ&submodelIds=Yg&submodelIds=Yw&includeConceptDescriptions=false"))
                .withHeader("Accept", equalTo("application/aas+zip")));
    }

    @Test
    void leavesOutNullParameters() {
        wm.stubFor(get(urlPathEqualTo("/serialization")).willReturn(okJson("{}")));

        var json = api().generateSerialization(null, null, null, SerializationFormat.JSON.mediaType(ApiVersion.V3_0));

        assertThat(json.contentType()).startsWith("application/json");
        wm.verify(getRequestedFor(urlEqualTo("/serialization")).withHeader("Accept", equalTo("application/json")));
    }

    @Test
    void emptyIdListsAreNotSent() {
        wm.stubFor(get(urlPathEqualTo("/serialization")).willReturn(okJson("{}")));

        api().generateSerialization(List.of(), List.of(), true, SerializationFormat.JSON.mediaType(ApiVersion.V3_0));

        wm.verify(getRequestedFor(urlEqualTo("/serialization?includeConceptDescriptions=true")));
    }
}
