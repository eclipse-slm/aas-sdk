package org.eclipse.slm.aas.server.remote;

import com.github.tomakehurst.wiremock.WireMockServer;
import org.eclipse.digitaltwin.aas4j.v3.model.Property;
import org.eclipse.slm.aas.clients.core.auth.BearerTokenAuthRequestInterceptor;
import org.eclipse.slm.aas.clients.shellregistry.AasRegistryClient;
import org.eclipse.slm.aas.clients.submodelregistry.SubmodelRegistryClient;
import org.eclipse.slm.aas.core.id.IdEncoder;
import org.eclipse.slm.aas.core.version.ApiVersion;
import org.eclipse.slm.aas.server.core.error.ForbiddenException;
import org.eclipse.slm.aas.server.core.provider.IdShortPath;
import org.eclipse.slm.aas.server.core.provider.RequestContext;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.net.URI;
import java.time.Duration;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.options;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.eclipse.slm.aas.server.remote.RemoteFixtures.descriptor;
import static org.eclipse.slm.aas.server.remote.RemoteFixtures.json;
import static org.eclipse.slm.aas.server.remote.RemoteFixtures.page;
import static org.eclipse.slm.aas.server.remote.RemoteFixtures.submodel;

/**
 * {@link RemoteSubmodelProvider} against WireMock: an AAS Registry below {@code /registry}, a Submodel Registry below
 * {@code /sm-registry} and the remote server below {@code /remote}.
 */
class RemoteSubmodelProviderTest {

    private static final String SHELL = "urn:test:shell:1";
    private static final String REMOTE = "urn:test:sm:remote";
    private static final String SELF = "urn:test:sm:self";
    private static final String OTHER = "urn:test:sm:other";
    private static final URI APP = URI.create("http://app.example/api");

    static WireMockServer wireMock;

    private final MutableClock clock = new MutableClock();

    @BeforeAll
    static void start() {
        wireMock = new WireMockServer(options().dynamicPort());
        wireMock.start();
    }

    @AfterAll
    static void stop() {
        wireMock.stop();
    }

    @BeforeEach
    void reset() {
        wireMock.resetAll();
    }

    private static String remoteHref(String id) {
        return wireMock.baseUrl() + "/remote/submodels/" + IdEncoder.encode(id);
    }

    private static RequestContext ctx(String bearerToken) {
        return RequestContext.builder().apiVersion(ApiVersion.V3_0).externalBaseUrl(APP).bearerToken(bearerToken)
                .build();
    }

    private RemoteSubmodelProvider.Builder provider() {
        return RemoteSubmodelProvider.builder()
                .aasRegistry(AasRegistryClient.builder(wireMock.baseUrl() + "/registry").build()).clock(clock)
                .trustedHosts("localhost").allowInsecureHttp();
    }

    private static void stubShell(String shellId, String body) {
        wireMock.stubFor(get(urlPathEqualTo("/registry/shell-descriptors/" + IdEncoder.encode(shellId)
                + "/submodel-descriptors")).willReturn(okJson(body)));
    }

    private static void stubRemoteSubmodel(String id) {
        wireMock.stubFor(get(urlPathEqualTo("/remote/submodels/" + IdEncoder.encode(id)))
                .willReturn(okJson(json(submodel(id)))));
    }

    @Test
    void contributesTheShellsDescriptorsWithoutThoseOfThisApplicationAndCachesThem() {
        stubShell(SHELL, page(descriptor(REMOTE, remoteHref(REMOTE)),
                descriptor(SELF, APP + "/shells/eA/submodels/" + IdEncoder.encode(SELF)),
                descriptor(OTHER, "http://other.example/submodels/eA")));
        wireMock.stubFor(get(urlPathEqualTo("/registry/shell-descriptors/" + IdEncoder.encode("urn:unknown")
                + "/submodel-descriptors")).willReturn(aResponse().withStatus(404)));
        var remote = provider().exclude(d -> d.getId().equals(OTHER)).build();

        assertThat(remote.submodelIdsOf(SHELL, ctx(null))).containsExactly(REMOTE);
        assertThat(remote.submodelIdsOf(SHELL, ctx(null))).containsExactly(REMOTE);
        wireMock.verify(1, getRequestedFor(urlPathEqualTo("/registry/shell-descriptors/" + IdEncoder.encode(SHELL)
                + "/submodel-descriptors")));
        clock.advance(RemoteSubmodelProvider.DEFAULT_CACHE_TTL);
        remote.submodelIdsOf(SHELL, ctx(null));
        wireMock.verify(2, getRequestedFor(urlPathEqualTo("/registry/shell-descriptors/" + IdEncoder.encode(SHELL)
                + "/submodel-descriptors")));

        assertThat(remote.submodelIdsOf("urn:unknown", ctx(null))).isEmpty();
        assertThat(provider().shells(id -> false).build().submodelIdsOf(SHELL, ctx(null))).isEmpty();
        assertThat(provider().excludeSelf(false).allowAnyHost().build().submodelIdsOf(SHELL, ctx(null)))
                .containsExactly(REMOTE, SELF, OTHER);
        assertThat(remote.getSubmodel(SELF, ctx(null))).isEmpty();
    }

    @Test
    void readsSubmodelsAndElementsWithTheCallersToken() {
        stubShell(SHELL, page(descriptor(REMOTE, remoteHref(REMOTE))));
        stubRemoteSubmodel(REMOTE);
        wireMock.stubFor(get(urlPathEqualTo("/remote/submodels/" + IdEncoder.encode(REMOTE)
                + "/submodel-elements/Nameplate.Serial")).willReturn(okJson(json(RemoteFixtures.property("Serial",
                "SN-1")))));
        wireMock.stubFor(get(urlPathEqualTo("/remote/submodels/" + IdEncoder.encode(REMOTE)
                + "/submodel-elements/Missing")).willReturn(aResponse().withStatus(404)));
        var remote = provider().build();

        assertThat(remote.getSubmodel(REMOTE, ctx("caller-token"))).isEmpty();
        remote.submodelIdsOf(SHELL, ctx(null));
        assertThat(remote.getSubmodel(REMOTE, ctx("caller-token"))).hasValueSatisfying(s ->
                assertThat(s.getSubmodelElements()).hasSize(2));
        wireMock.verify(getRequestedFor(urlPathEqualTo("/remote/submodels/" + IdEncoder.encode(REMOTE)))
                .withHeader("Authorization", equalTo("Bearer caller-token"))
                .withQueryParam("extent", equalTo("withBlobValue")));

        assertThat(remote.getSubmodelElement(REMOTE, IdShortPath.parse("Nameplate.Serial"), ctx(null)))
                .hasValueSatisfying(e -> assertThat(((Property) e).getValue()).isEqualTo("SN-1"));
        wireMock.verify(getRequestedFor(urlPathEqualTo("/remote/submodels/" + IdEncoder.encode(REMOTE)
                + "/submodel-elements/Nameplate.Serial")).withoutHeader("Authorization"));
        assertThat(remote.getSubmodelElement(REMOTE, IdShortPath.parse("Missing"), ctx(null))).isEmpty();
        assertThat(remote.getSubmodelElement(REMOTE, IdShortPath.parse("Name With Space"), ctx(null))).isEmpty();
        assertThat(remote.listSubmodels(null, null, ctx(null)).items()).isEmpty();
    }

    @Test
    void findsSubmodelsInTheSubmodelRegistryWithFixedCredentials() {
        wireMock.stubFor(get(urlPathEqualTo("/sm-registry/submodel-descriptors/" + IdEncoder.encode(REMOTE)))
                .willReturn(okJson(json(descriptor(REMOTE, remoteHref(REMOTE))))));
        wireMock.stubFor(get(urlPathEqualTo("/sm-registry/submodel-descriptors/" + IdEncoder.encode(OTHER)))
                .willReturn(aResponse().withStatus(404)));
        stubRemoteSubmodel(REMOTE);
        var remote = RemoteSubmodelProvider.builder()
                .submodelRegistry(SubmodelRegistryClient.builder(wireMock.baseUrl() + "/sm-registry").build())
                .serviceAuth(new BearerTokenAuthRequestInterceptor("service-token")).trustedHosts("localhost")
                .allowInsecureHttp().clock(clock).build();

        assertThat(remote.getSubmodel(REMOTE, ctx("caller-token"))).isPresent();
        wireMock.verify(getRequestedFor(urlPathEqualTo("/remote/submodels/" + IdEncoder.encode(REMOTE)))
                .withHeader("Authorization", equalTo("Bearer service-token")));
        assertThat(remote.getSubmodel(OTHER, ctx(null))).isEmpty();
        assertThat(remote.submodelIdsOf(SHELL, ctx(null))).isEmpty();
        assertThatThrownBy(() -> RemoteSubmodelProvider.builder().allowAnyHost().build())
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void boundsConcurrentRemoteReadsAndAnswers503WhenNoPermitIsFree() throws Exception {
        stubShell(SHELL, page(descriptor(REMOTE, remoteHref(REMOTE))));
        wireMock.stubFor(get(urlPathEqualTo("/remote/submodels/" + IdEncoder.encode(REMOTE)))
                .willReturn(okJson(json(submodel(REMOTE))).withFixedDelay(1500)));
        var remote = provider().maxConcurrentReads(1).readQueueTimeout(Duration.ofMillis(100)).build();
        remote.submodelIdsOf(SHELL, ctx(null));

        var slow = java.util.concurrent.CompletableFuture.supplyAsync(() -> remote.getSubmodel(REMOTE, ctx(null)));
        Thread.sleep(500);
        assertThatThrownBy(() -> remote.getSubmodel(REMOTE, ctx(null)))
                .isInstanceOf(org.eclipse.slm.aas.server.core.error.ServiceUnavailableException.class);
        assertThat(slow.get()).isPresent();
        assertThat(remote.getSubmodel(REMOTE, ctx(null))).isPresent();
    }

    @Test
    void mapsRemoteErrorsAndKeepsTheLastKnownIdsWhenTheRegistryFails() {
        stubShell(SHELL, page(descriptor(REMOTE, remoteHref(REMOTE))));
        var remote = provider().cacheTtl(Duration.ofSeconds(5)).build();
        assertThat(remote.submodelIdsOf(SHELL, ctx(null))).containsExactly(REMOTE);

        wireMock.stubFor(get(urlPathEqualTo("/remote/submodels/" + IdEncoder.encode(REMOTE))).willReturn(
                aResponse().withStatus(403).withHeader("Content-Type", "application/json")
                        .withBody("{\"messages\":[{\"messageType\":\"Error\",\"text\":\"No access\"}]}")));
        assertThatThrownBy(() -> remote.getSubmodel(REMOTE, ctx(null))).isInstanceOf(ForbiddenException.class)
                .hasMessage("The server of submodel '" + REMOTE + "' answered 403: No access");
        wireMock.stubFor(get(urlPathEqualTo("/remote/submodels/" + IdEncoder.encode(REMOTE)))
                .willReturn(aResponse().withStatus(502)));
        assertThatThrownBy(() -> remote.getSubmodel(REMOTE, ctx(null))).isInstanceOf(org.eclipse.slm.aas.server.core.error.BadGatewayException.class)
                .hasMessage("The server of submodel '" + REMOTE + "' answered 502");

        clock.advance(Duration.ofSeconds(5));
        wireMock.stubFor(get(urlPathEqualTo("/registry/shell-descriptors/" + IdEncoder.encode(SHELL)
                + "/submodel-descriptors")).willReturn(aResponse().withStatus(503)));
        assertThat(remote.submodelIdsOf(SHELL, ctx(null))).containsExactly(REMOTE);
    }
}
