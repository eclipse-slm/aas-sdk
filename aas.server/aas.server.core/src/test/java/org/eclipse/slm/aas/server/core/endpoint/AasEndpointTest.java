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
        assertThat(endpoint.shellProviders()).isEmpty();
        assertThat(endpoint.conceptDescriptionProviders()).isEmpty();
        assertThat(endpoint.hasAasService()).isFalse();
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
    void buildsShellSuperpathConceptDescriptionAndAasServiceUrls() {
        var shells = new TestProviders.FixedShells();
        var cds = new TestProviders.FixedConceptDescriptions();
        var endpoint = AasEndpoint.builder("/t/{tenant}").shells(shells).submodels(provider).conceptDescriptions(cds)
                .aasService("urn:aas:1").build();
        var base = URI.create("http://h");
        var vars = Map.of("tenant", "a b");

        assertThat(endpoint.shellUrl(base, vars, "urn:aas:1")).isEqualTo("http://h/t/a%20b/shells/dXJuOmFhczox");
        assertThat(endpoint.superpathSubmodelUrl(base, vars, "urn:aas:1", "a"))
                .isEqualTo("http://h/t/a%20b/shells/dXJuOmFhczox/submodels/YQ");
        assertThat(endpoint.conceptDescriptionUrl(base, vars, "a")).isEqualTo("http://h/t/a%20b/concept-descriptions/YQ");
        assertThat(endpoint.aasServiceUrl(base, vars)).isEqualTo("http://h/t/a%20b/aas");
        assertThat(endpoint.aasServiceSubmodelUrl(base, vars, "a")).isEqualTo("http://h/t/a%20b/aas/submodels/YQ");
        var ctx = RequestContext.builder().apiVersion(ApiVersion.V3_2).externalBaseUrl(base)
                .pathVariables(Map.of("tenant", "x")).build();
        assertThat(endpoint.shellUrl(ctx, "a")).isEqualTo("http://h/t/x/shells/YQ");
        assertThat(endpoint.superpathSubmodelUrl(ctx, "a", "b")).isEqualTo("http://h/t/x/shells/YQ/submodels/Yg");
        assertThat(endpoint.conceptDescriptionUrl(ctx, "a")).isEqualTo("http://h/t/x/concept-descriptions/YQ");
        assertThat(endpoint.aasServiceUrl(ctx)).isEqualTo("http://h/t/x/aas");
        assertThat(endpoint.aasServiceSubmodelUrl(ctx, "b")).isEqualTo("http://h/t/x/aas/submodels/Yg");
        assertThat(endpoint.aasServiceShellId(ctx)).contains("urn:aas:1");
    }

    @Test
    void urlsOfApisTheEndpointDoesNotServeAreRefused() {
        var submodelsOnly = AasEndpoint.builder("/api").submodels(provider).build();
        var shellsOnly = AasEndpoint.builder("/api").shells(new TestProviders.FixedShells()).build();
        var base = URI.create("http://h");

        assertThatThrownBy(() -> submodelsOnly.shellUrl(base, Map.of(), "a")).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("/shells");
        assertThatThrownBy(() -> submodelsOnly.aasServiceUrl(base, Map.of())).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> submodelsOnly.conceptDescriptionUrl(base, Map.of(), "a"))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> shellsOnly.submodelUrl(base, Map.of(), "a")).isInstanceOf(IllegalStateException.class);
        assertThat(submodelsOnly.hasAasService()).isFalse();
        assertThat(submodelsOnly.aasServiceShellId(RequestContext.of(ApiVersion.V3_2))).isEmpty();
    }

    @Test
    void theAasServiceFormNeedsAShellProviderAndMayDependOnTheRequest() {
        assertThatThrownBy(() -> AasEndpoint.builder("/api").submodels(provider).aasService("urn:aas:1").build())
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("shell provider");
        assertThatThrownBy(() -> AasEndpoint.builder("/api").aasService(" ")).isInstanceOf(IllegalArgumentException.class);
        var perResource = AasEndpoint.builder("/resources/{id}").shells(new TestProviders.FixedShells())
                .aasService(ctx -> ctx.pathVariables().get("id").equals("none") ? null : "Resource_"
                        + ctx.pathVariables().get("id")).build();
        var ctx = RequestContext.builder().apiVersion(ApiVersion.V3_2).pathVariables(Map.of("id", "7")).build();
        var none = RequestContext.builder().apiVersion(ApiVersion.V3_2).pathVariables(Map.of("id", "none")).build();

        assertThat(perResource.aasServiceShellId(ctx)).contains("Resource_7");
        assertThat(perResource.aasServiceShellId(none)).isEmpty();
        assertThat(perResource.toString()).contains("shellProviders=1").contains("aasService");
    }

    @Test
    void theShellRepositoryCanBeSwitchedOffForAnAasServiceOnlyEndpoint() {
        var shells = new TestProviders.FixedShells();
        var base = URI.create("http://h");
        var aasOnly = AasEndpoint.builder("/resources/{id}").shells(shells).shellRepository(false)
                .aasService(ctx -> "Resource_" + ctx.pathVariable("id")).build();

        assertThat(AasEndpoint.builder("/api").shells(shells).build().servesShellRepository()).isTrue();
        assertThat(aasOnly.servesShellRepository()).isFalse();
        assertThat(aasOnly.hasAasService()).isTrue();
        // the providers still resolve the shell of the AAS Service form
        assertThat(aasOnly.shellProviders()).containsExactly(shells);
        assertThat(aasOnly.aasServiceUrl(base, Map.of("id", "A"))).isEqualTo("http://h/resources/A/aas");
        assertThatThrownBy(() -> aasOnly.shellUrl(base, Map.of("id", "A"), "x"))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("/shells");
        assertThatThrownBy(() -> aasOnly.superpathSubmodelUrl(base, Map.of("id", "A"), "x", "y"))
                .isInstanceOf(IllegalStateException.class);
        assertThat(aasOnly.toString()).doesNotContain("shellProviders=1").contains("aasService");
    }

    @Test
    void withoutTheShellRepositoryTheAasServiceFormIsRequired() {
        assertThatThrownBy(() -> AasEndpoint.builder("/api").shells(new TestProviders.FixedShells())
                .shellRepository(false).build()).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("aasService");
        assertThatThrownBy(() -> AasEndpoint.builder("/api").submodels(provider).shellRepository(false).build())
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("aasService");
    }

    @Test
    void aasServiceUrlsFailClearlyWhenTheShellIdIsNullOrBlank() {
        var perResource = AasEndpoint.builder("/resources/{id}").shells(new TestProviders.FixedShells())
                .aasService(ctx -> ctx.pathVariable("id").equals("none") ? null : " ").build();
        var base = URI.create("http://h");

        assertThatThrownBy(() -> perResource.aasServiceUrl(base, Map.of("id", "none")))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("no shell id");
        assertThatThrownBy(() -> perResource.aasServiceSubmodelUrl(base, Map.of("id", "x"), "a"))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("no shell id");
    }

    @Test
    void rejectsEndpointsWithoutProvidersAndRelativeExternalUrls() {
        assertThatThrownBy(() -> AasEndpoint.builder("/api").build()).isInstanceOf(IllegalStateException.class);
        assertThat(AasEndpoint.builder("/api").conceptDescriptions(new TestProviders.FixedConceptDescriptions()).build()
                .conceptDescriptionProviders()).hasSize(1);
        assertThatThrownBy(() -> AasEndpoint.builder("/api").externalBaseUrl(URI.create("/relative")))
                .isInstanceOf(IllegalArgumentException.class);
    }

    private AasEndpoint at(String basePath) {
        return AasEndpoint.builder(basePath).submodels(provider).build();
    }

    @Test
    void endpointsConflictWhenARequestCouldBelongToBoth() {
        // identical, also with variables as wildcards
        assertThat(at("/api").conflictsWith(at("/api"))).isTrue();
        assertThat(at("/api/{tenant}").conflictsWith(at("/api/x"))).isTrue();
        assertThat(at("/api/{a}").conflictsWith(at("/api/{b}"))).isTrue();
        // one is the prefix of the other and the longer one continues with an API root or a variable
        assertThat(at("/api").conflictsWith(at("/api/submodels"))).isTrue();
        assertThat(at("/api/submodels").conflictsWith(at("/api"))).isTrue();
        assertThat(at("/api").conflictsWith(at("/api/{tenant}"))).isTrue();
        assertThat(at("").conflictsWith(at("/description"))).isTrue();
        assertThat(at("").conflictsWith(at("/api"))).isFalse();
        // a prefix whose continuation is no API root cannot take over the requests of the longer base path
        assertThat(at("/resources").conflictsWith(at("/resources/types"))).isFalse();
        assertThat(at("/resources/types").conflictsWith(at("/resources"))).isFalse();
        assertThat(at("/resources/{id}").conflictsWith(at("/resources/types"))).isTrue();
        assertThat(at("/a/{x}/b").conflictsWith(at("/a/{y}/c"))).isFalse();
        assertThat(at("/v1").conflictsWith(at("/v2"))).isFalse();
        // shells, aas and concept-descriptions are API roots too, whatever the endpoints serve
        assertThat(at("/api").conflictsWith(at("/api/shells"))).isTrue();
        assertThat(at("/api").conflictsWith(at("/api/aas"))).isTrue();
        assertThat(at("/api/concept-descriptions").conflictsWith(at("/api"))).isTrue();
    }
}
