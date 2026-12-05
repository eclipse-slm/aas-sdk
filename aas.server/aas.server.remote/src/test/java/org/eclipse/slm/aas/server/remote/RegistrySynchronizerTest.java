package org.eclipse.slm.aas.server.remote;

import com.github.tomakehurst.wiremock.WireMockServer;
import org.eclipse.digitaltwin.aas4j.v3.model.AssetAdministrationShellDescriptor;
import org.eclipse.digitaltwin.aas4j.v3.model.Endpoint;
import org.eclipse.digitaltwin.aas4j.v3.model.SubmodelDescriptor;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultAssetAdministrationShellDescriptor;
import org.eclipse.slm.aas.clients.shellregistry.AasRegistryClient;
import org.eclipse.slm.aas.clients.submodelregistry.SubmodelRegistryClient;
import org.eclipse.slm.aas.core.id.IdEncoder;
import org.eclipse.slm.aas.core.json.AasJson;
import org.eclipse.slm.aas.core.version.ApiVersion;
import org.eclipse.slm.aas.server.core.endpoint.AasEndpoint;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.net.URI;
import java.util.List;
import java.util.Map;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.delete;
import static com.github.tomakehurst.wiremock.client.WireMock.deleteRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.put;
import static com.github.tomakehurst.wiremock.client.WireMock.putRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathMatching;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.options;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.eclipse.slm.aas.server.remote.LocalProviders.CONTRIBUTED;
import static org.eclipse.slm.aas.server.remote.LocalProviders.OWN;
import static org.eclipse.slm.aas.server.remote.LocalProviders.SHELL_A;
import static org.eclipse.slm.aas.server.remote.LocalProviders.SHELL_B;
import static org.eclipse.slm.aas.server.remote.RemoteFixtures.descriptor;
import static org.eclipse.slm.aas.server.remote.RemoteFixtures.json;

/**
 * {@link RegistrySynchronizer} against WireMock registries ({@code /registry}, {@code /sm-registry}): an endpoint
 * {@code /api/{tenant}} (V3.1) with {@link LocalProviders}, a {@link RemoteSubmodelProvider} and the AAS Service form
 * for {@link LocalProviders#SHELL_A}, external base URL {@code https://app.example/base}.
 */
class RegistrySynchronizerTest {

    private static final URI BASE = URI.create("https://app.example/base");
    private static final Map<String, String> TENANT = Map.of("tenant", "t1");
    private static final String API = BASE + "/api/t1";

    static WireMockServer wireMock;

    private final LocalProviders.Submodels submodels = new LocalProviders.Submodels();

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
        wireMock.stubFor(get(urlPathEqualTo(shellDescriptorPath(SHELL_A))).willReturn(aResponse().withStatus(404)));
        wireMock.stubFor(get(urlPathEqualTo(shellDescriptorPath(SHELL_B))).willReturn(aResponse().withStatus(404)));
        wireMock.stubFor(post(urlPathEqualTo("/registry/shell-descriptors")).willReturn(aResponse().withStatus(201)
                .withHeader("Content-Type", "application/json").withBody("{}")));
        wireMock.stubFor(put(urlPathEqualTo(shellDescriptorPath(SHELL_A))).willReturn(aResponse().withStatus(204)));
        wireMock.stubFor(delete(urlPathEqualTo(shellDescriptorPath(SHELL_A))).willReturn(aResponse().withStatus(204)));
        wireMock.stubFor(post(urlPathEqualTo("/sm-registry/submodel-descriptors")).willReturn(aResponse()
                .withStatus(201).withHeader("Content-Type", "application/json").withBody("{}")));
        wireMock.stubFor(delete(urlPathEqualTo(submodelDescriptorPath(OWN))).willReturn(aResponse().withStatus(204)));
        wireMock.stubFor(delete(urlPathEqualTo(submodelDescriptorPath(CONTRIBUTED)))
                .willReturn(aResponse().withStatus(404)));
    }

    private static String shellDescriptorPath(String shellId) {
        return "/registry/shell-descriptors/" + IdEncoder.encode(shellId);
    }

    private static String submodelDescriptorPath(String submodelId) {
        return "/sm-registry/submodel-descriptors/" + IdEncoder.encode(submodelId);
    }

    private AasEndpoint endpoint() {
        var remote = RemoteSubmodelProvider.builder()
                .aasRegistry(AasRegistryClient.builder(wireMock.baseUrl() + "/registry").build()).allowAnyHost().build();
        return AasEndpoint.builder("/api/{tenant}").apiVersion(ApiVersion.V3_1).shells(new LocalProviders.Shells())
                .submodels(submodels, remote).aasService(SHELL_A).build();
    }

    private RegistrySynchronizer.Builder synchronizer() {
        return RegistrySynchronizer.builder(endpoint()).externalBaseUrl(BASE)
                .aasRegistry(AasRegistryClient.builder(wireMock.baseUrl() + "/registry").build());
    }

    private static AssetAdministrationShellDescriptor sent(String body) throws Exception {
        return AasJson.mapper().readValue(body, AssetAdministrationShellDescriptor.class);
    }

    private static List<String> hrefs(List<Endpoint> endpoints) {
        return endpoints.stream().map(e -> e.get_interface() + " " + e.getProtocolInformation().getHref()).toList();
    }

    @Test
    void registersTheShellWithItsLocalSubmodels() throws Exception {
        assertThat(synchronizer().build().register(SHELL_A, TENANT)).isTrue();

        var posted = wireMock.findAll(postRequestedFor(urlPathEqualTo("/registry/shell-descriptors")));
        assertThat(posted).hasSize(1);
        var descriptor = sent(posted.get(0).getBodyAsString());
        assertThat(descriptor.getId()).isEqualTo(SHELL_A);
        assertThat(descriptor.getGlobalAssetId()).isEqualTo(SHELL_A + ":asset");
        assertThat(hrefs(descriptor.getEndpoints())).containsExactly(
                "AAS-3.1 " + API + "/shells/" + IdEncoder.encode(SHELL_A), "AAS-3.1 " + API + "/aas");
        assertThat(descriptor.getEndpoints().get(0).getProtocolInformation().getEndpointProtocol())
                .isEqualTo("HTTPS");
        assertThat(descriptor.getEndpoints().get(0).getProtocolInformation().getEndpointProtocolVersion())
                .containsExactly("1.1");
        assertThat(descriptor.getSubmodelDescriptors()).extracting(SubmodelDescriptor::getId)
                .containsExactly(OWN, CONTRIBUTED);
        var own = descriptor.getSubmodelDescriptors().get(0);
        assertThat(hrefs(own.getEndpoints())).containsExactly("SUBMODEL-3.1 " + API + "/submodels/"
                + IdEncoder.encode(OWN), "SUBMODEL-3.1 " + API + "/shells/" + IdEncoder.encode(SHELL_A)
                + "/submodels/" + IdEncoder.encode(OWN));
        assertThat(own.getSemanticId().getKeys().get(0).getValue()).isEqualTo("urn:test:semantic:" + OWN);

        assertThat(synchronizer().build().register("urn:test:shell:missing", TENANT)).isFalse();
        assertThatThrownBy(() -> synchronizer().build().register(SHELL_A))
                .isInstanceOf(IllegalArgumentException.class);
    }

    private static String subResource(String shellId) {
        return shellDescriptorPath(shellId) + "/submodel-descriptors";
    }

    @Test
    void managesItsOwnSubmodelDescriptorsOneByOneAndKeepsThoseOfOtherServers() throws Exception {
        var existing = new DefaultAssetAdministrationShellDescriptor.Builder().id(SHELL_A).submodelDescriptors(List.of(
                descriptor("urn:remote:foreign", "http://other.example/submodels/eA"),
                descriptor("urn:test:sm:stale", API + "/submodels/c3RhbGU"),
                descriptor("urn:other:root", BASE + "/other-service/submodels/eA"))).build();
        wireMock.stubFor(get(urlPathEqualTo(shellDescriptorPath(SHELL_A))).willReturn(okJson(json(existing))));
        wireMock.stubFor(post(urlPathEqualTo(subResource(SHELL_A))).willReturn(aResponse().withStatus(201)
                .withHeader("Content-Type", "application/json").withBody("{}")));
        wireMock.stubFor(delete(urlPathMatching(subResource(SHELL_A) + "/.*")).willReturn(aResponse().withStatus(204)));

        synchronizer().build().register(SHELL_A, TENANT);

        // the shell's own attributes changed: PUT with the submodel descriptors the registry had
        var put = wireMock.findAll(putRequestedFor(urlPathEqualTo(shellDescriptorPath(SHELL_A))));
        assertThat(put).hasSize(1);
        assertThat(sent(put.get(0).getBodyAsString()).getSubmodelDescriptors()).extracting(SubmodelDescriptor::getId)
                .containsExactly("urn:remote:foreign", "urn:test:sm:stale", "urn:other:root");
        // ours added through the sub-resource, the stale one of ours deleted, the others untouched
        var posted = wireMock.findAll(postRequestedFor(urlPathEqualTo(subResource(SHELL_A))));
        assertThat(posted).extracting(r -> AasJson.mapper().readValue(r.getBodyAsString(), SubmodelDescriptor.class)
                .getId()).containsExactly(OWN, CONTRIBUTED);
        wireMock.verify(1, deleteRequestedFor(urlPathMatching(subResource(SHELL_A) + "/.*")));
        wireMock.verify(deleteRequestedFor(urlPathEqualTo(subResource(SHELL_A) + "/"
                + IdEncoder.encode("urn:test:sm:stale"))));
    }

    @Test
    void touchesNothingWhenTheRegisteredDescriptorIsCurrent() throws Exception {
        var sync = synchronizer().build();
        sync.register(SHELL_A, TENANT);
        var created = sent(wireMock.findAll(postRequestedFor(urlPathEqualTo("/registry/shell-descriptors"))).get(0)
                .getBodyAsString());
        wireMock.stubFor(get(urlPathEqualTo(shellDescriptorPath(SHELL_A))).willReturn(okJson(json(created))));
        wireMock.resetRequests();

        sync.register(SHELL_A, TENANT);

        wireMock.verify(0, putRequestedFor(urlPathMatching("/registry/.*")));
        wireMock.verify(0, postRequestedFor(urlPathMatching("/registry/.*")));
        wireMock.verify(0, deleteRequestedFor(urlPathMatching("/registry/.*")));
    }

    @Test
    void registersAllListedShellsCountsFailuresAndUnregistersThem() {
        wireMock.stubFor(get(urlPathEqualTo(shellDescriptorPath(SHELL_B))).willReturn(aResponse().withStatus(500)));
        var sync = synchronizer().build();

        assertThat(sync.registerAll(TENANT)).isEqualTo(new SyncResult(1, 1));
        assertThat(sync.registeredShellIds()).containsExactly(SHELL_A);
        assertThat(sync.synchronize()).isEqualTo(new SyncResult(1, 0));
        assertThat(sync.unregisterAll()).isEqualTo(new SyncResult(1, 0));
        wireMock.verify(deleteRequestedFor(urlPathEqualTo(shellDescriptorPath(SHELL_A))));
        assertThat(sync.registeredShellIds()).isEmpty();
    }

    @Test
    void registersTheSubmodelsInTheSubmodelRegistryAndRemovesThoseThatAreGone() {
        var sync = synchronizer()
                .submodelRegistry(SubmodelRegistryClient.builder(wireMock.baseUrl() + "/sm-registry").build()).build();
        sync.register(SHELL_A, TENANT);
        wireMock.verify(2, postRequestedFor(urlPathEqualTo("/sm-registry/submodel-descriptors")));

        submodels.contribute = false;
        sync.register(SHELL_A, TENANT);
        wireMock.verify(deleteRequestedFor(urlPathEqualTo(submodelDescriptorPath(CONTRIBUTED))));

        sync.unregister(SHELL_A, TENANT);
        wireMock.verify(deleteRequestedFor(urlPathEqualTo(submodelDescriptorPath(OWN))));
        wireMock.stubFor(delete(urlPathEqualTo(shellDescriptorPath(SHELL_A))).willReturn(aResponse().withStatus(500)));
        assertThatThrownBy(() -> sync.unregister(SHELL_A, TENANT)).isInstanceOf(RemoteAccessException.class)
                .hasMessageStartingWith("Could not unregister shell '" + SHELL_A + "' from the AAS Registry");
    }

    @Test
    void needsARegistryAndAnExternalBaseUrl() {
        assertThatThrownBy(() -> RegistrySynchronizer.builder(endpoint()).externalBaseUrl(BASE).build())
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("AAS Registry");
        assertThatThrownBy(() -> RegistrySynchronizer.builder(endpoint())
                .aasRegistry(AasRegistryClient.builder(wireMock.baseUrl()).build()).build())
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("external base URL");
        assertThatThrownBy(() -> synchronizer().externalBaseUrl(URI.create("/relative")))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
