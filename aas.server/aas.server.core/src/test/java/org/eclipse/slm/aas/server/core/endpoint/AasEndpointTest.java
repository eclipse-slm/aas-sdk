package org.eclipse.slm.aas.server.core.endpoint;

import org.eclipse.slm.aas.core.version.ApiVersion;
import org.eclipse.slm.aas.server.core.provider.RequestContext;
import org.eclipse.slm.aas.server.core.testing.TestProviders;
import org.junit.jupiter.api.Test;

import java.net.URI;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AasEndpointTest {

    private final TestProviders.Fixed provider = new TestProviders.Fixed();

    @Test
    void defaults() {
        var endpoint = AasEndpoint.builder("/api").submodels(provider).build();

        assertThat(endpoint.apiVersion()).isEqualTo(ApiVersion.V3_2);
        assertThat(endpoint.listErrorPolicy()).isEqualTo(ListErrorPolicy.FAIL);
        assertThat(endpoint.externalBaseUrl()).isEmpty();
        assertThat(endpoint.submodelProviders()).containsExactly(provider);
    }

    @Test
    void buildsSubmodelUrlsWithBase64UrlIdsAndPathVariables() {
        var endpoint = AasEndpoint.builder("/services/offerings/{offeringId}/versions").submodels(provider).build();
        var base = URI.create("https://slm.example.com/service-management/");

        assertThat(endpoint.serviceUrl(base, Map.of("offeringId", "42")))
                .isEqualTo("https://slm.example.com/service-management/services/offerings/42/versions");
        assertThat(endpoint.submodelUrl(base, Map.of("offeringId", "42"), "urn:x:sm?1"))
                .isEqualTo("https://slm.example.com/service-management/services/offerings/42/versions/submodels/"
                        + "dXJuOng6c20_MQ");
        var ctx = RequestContext.builder().apiVersion(ApiVersion.V3_0).externalBaseUrl(URI.create("http://h:8080"))
                .pathVariables(Map.of("offeringId", "7")).build();
        assertThat(endpoint.submodelUrl(ctx, "a")).isEqualTo("http://h:8080/services/offerings/7/versions/submodels/YQ");
        assertThatThrownBy(() -> endpoint.submodelUrl(base, Map.of(), "a"))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("offeringId");
    }

    @Test
    void rejectsEndpointsWithoutProvidersAndRelativeExternalUrls() {
        assertThatThrownBy(() -> AasEndpoint.builder("/api").build()).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> AasEndpoint.builder("/api").externalBaseUrl(URI.create("/relative")))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
