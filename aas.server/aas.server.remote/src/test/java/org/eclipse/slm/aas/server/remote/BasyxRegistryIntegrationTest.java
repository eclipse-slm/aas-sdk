package org.eclipse.slm.aas.server.remote;

import org.eclipse.digitaltwin.aas4j.v3.model.AssetAdministrationShell;
import org.eclipse.digitaltwin.aas4j.v3.model.Endpoint;
import org.eclipse.digitaltwin.aas4j.v3.model.Submodel;
import org.eclipse.digitaltwin.aas4j.v3.model.SubmodelDescriptor;
import org.eclipse.slm.aas.clients.shellregistry.AasRegistryClient;
import org.eclipse.slm.aas.clients.submodelregistry.SubmodelRegistryClient;
import org.eclipse.slm.aas.core.id.IdEncoder;
import org.eclipse.slm.aas.core.version.ApiVersion;
import org.eclipse.slm.aas.server.core.endpoint.AasEndpoint;
import org.eclipse.slm.aas.server.core.handler.AasEndpointHandler;
import org.eclipse.slm.aas.server.core.http.AasRequest;
import org.eclipse.slm.aas.testcontainers.AasEnvironmentTestContainer;
import org.eclipse.slm.aas.testcontainers.AasRegistryTestContainer;
import org.eclipse.slm.aas.testcontainers.SubmodelRegistryTestContainer;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.eclipse.slm.aas.server.remote.LocalProviders.CONTRIBUTED;
import static org.eclipse.slm.aas.server.remote.LocalProviders.OWN;
import static org.eclipse.slm.aas.server.remote.LocalProviders.SHELL_A;
import static org.eclipse.slm.aas.server.remote.RemoteFixtures.descriptor;
import static org.eclipse.slm.aas.server.remote.RemoteFixtures.json;
import static org.eclipse.slm.aas.server.remote.RemoteFixtures.submodel;

/**
 * The synchronizer and the remote provider against BaSyx (see {@code BasyxImages}): an AAS Registry, a Submodel
 * Registry and an aas-environment that holds the remote submodel {@link #REMOTE}. The local endpoint {@code /api}
 * (V3.0) serves {@link LocalProviders} and a {@link RemoteSubmodelProvider} over the BaSyx registries; writes through
 * an endpoint over {@link WritableProviders} update the registries through the synchronizer's change listener.
 */
@Testcontainers
class BasyxRegistryIntegrationTest {

    private static final String REMOTE = "urn:basyx:sm:remote";
    private static final URI APP = URI.create("https://app.example");

    @Container
    static final AasRegistryTestContainer AAS_REGISTRY = AasRegistryTestContainer.builder().build();

    @Container
    static final SubmodelRegistryTestContainer SUBMODEL_REGISTRY = SubmodelRegistryTestContainer.builder().build();

    @Container
    static final AasEnvironmentTestContainer ENVIRONMENT = AasEnvironmentTestContainer.builder().build();

    private final AasRegistryClient aasRegistry = AasRegistryClient.builder(AAS_REGISTRY.getExternalUrl()).build();
    private final SubmodelRegistryClient submodelRegistry =
            SubmodelRegistryClient.builder(SUBMODEL_REGISTRY.getExternalUrl()).build();

    @BeforeAll
    static void uploadTheRemoteSubmodel() throws Exception {
        var response = HttpClient.newHttpClient().send(HttpRequest.newBuilder(
                        URI.create(ENVIRONMENT.getExternalUrl() + "/submodels"))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(json(submodel(REMOTE)))).build(),
                HttpResponse.BodyHandlers.ofString());
        assertThat(response.statusCode()).isEqualTo(201);
    }

    private static String remoteHref() {
        return ENVIRONMENT.getExternalUrl() + "/submodels/" + IdEncoder.encode(REMOTE);
    }

    private static AasEndpoint endpoint(RemoteSubmodelProvider remote) {
        return AasEndpoint.builder("/api").apiVersion(ApiVersion.V3_0).shells(new LocalProviders.Shells())
                .submodels(new LocalProviders.Submodels(), remote).build();
    }

    private static String get(AasEndpointHandler handler, String path) {
        var q = path.indexOf('?');
        var response = handler.handle(AasRequest.builder().method("GET").rawPath(q < 0 ? path : path.substring(0, q))
                .rawQuery(q < 0 ? null : path.substring(q + 1)).baseUrl(APP).build());
        assertThat(response.status()).as(path).isEqualTo(200);
        return new String(response.bodyBytes(), StandardCharsets.UTF_8);
    }

    private static String href(SubmodelDescriptor descriptor) {
        return descriptor.getEndpoints().stream().map(Endpoint::getProtocolInformation).findFirst().orElseThrow()
                .getHref();
    }

    @Test
    void registersTheShellKeepsTheSubmodelsOfOthersAndServesThem() {
        var remote = RemoteSubmodelProvider.builder().aasRegistry(aasRegistry).allowAnyHost().build();
        var endpoint = endpoint(remote);
        var sync = RegistrySynchronizer.builder(endpoint).aasRegistry(aasRegistry).submodelRegistry(submodelRegistry)
                .externalBaseUrl(APP).build();

        assertThat(sync.register(SHELL_A)).isTrue();
        var registered = aasRegistry.getShellDescriptor(SHELL_A);
        assertThat(registered.getEndpoints()).singleElement().satisfies(e -> {
            assertThat(e.get_interface()).isEqualTo("AAS-3.0");
            assertThat(e.getProtocolInformation().getHref())
                    .isEqualTo(APP + "/api/shells/" + IdEncoder.encode(SHELL_A));
        });
        assertThat(registered.getSubmodelDescriptors()).extracting(SubmodelDescriptor::getId)
                .containsExactly(OWN, CONTRIBUTED);
        assertThat(href(submodelRegistry.getSubmodelDescriptor(OWN)))
                .isEqualTo(APP + "/api/submodels/" + IdEncoder.encode(OWN));

        // another server adds its submodel to the shell; registering again keeps it
        aasRegistry.postSubmodelDescriptor(SHELL_A, descriptor(REMOTE, remoteHref()));
        sync.register(SHELL_A);
        assertThat(aasRegistry.getShellDescriptor(SHELL_A).getSubmodelDescriptors())
                .extracting(SubmodelDescriptor::getId).containsExactlyInAnyOrder(OWN, CONTRIBUTED, REMOTE);

        try (var handler = AasEndpointHandler.of(endpoint)) {
            assertThat(get(handler, "/api/shells/" + IdEncoder.encode(SHELL_A) + "/submodel-refs"))
                    .contains(OWN, CONTRIBUTED, REMOTE);
            assertThat(get(handler, "/api/shells/" + IdEncoder.encode(SHELL_A) + "/submodels/"
                    + IdEncoder.encode(REMOTE) + "/submodel-elements/Nameplate.Serial/$value")).isEqualTo("\"SN-1\"");
        }

        sync.unregister(SHELL_A);
        assertThat(aasRegistry.findShellDescriptor(SHELL_A)).isEmpty();
        assertThat(submodelRegistry.findSubmodelDescriptor(OWN)).isEmpty();
    }

    @Test
    void writesThroughTheEndpointUpdateTheRegistries() {
        var shellId = "urn:w:shell:basyx";
        var submodelId = "urn:w:sm:basyx";
        var shellPath = "/api/shells/" + IdEncoder.encode(shellId);
        var submodelPath = "/api/submodels/" + IdEncoder.encode(submodelId);
        var endpoint = WritableProviders.endpoint(new WritableProviders.Shells(), new WritableProviders.Submodels());
        try (var sync = RegistrySynchronizer.builder(endpoint).aasRegistry(aasRegistry)
                .submodelRegistry(submodelRegistry).externalBaseUrl(APP).build();
             var handler = AasEndpointHandler.of(endpoint, List.of(sync.changeListener()))) {
            assertThat(WritableProviders.send(handler, "POST", "/api/submodels", WritableProviders.json(
                    WritableProviders.submodel(submodelId, "First"), Submodel.class)).status()).isEqualTo(201);
            assertThat(WritableProviders.send(handler, "POST", "/api/shells", WritableProviders.json(
                    WritableProviders.shell(shellId, submodelId), AssetAdministrationShell.class)).status())
                    .isEqualTo(201);
            await().atMost(Duration.ofSeconds(20)).untilAsserted(() -> {
                assertThat(aasRegistry.findShellDescriptor(shellId)).hasValueSatisfying(d ->
                        assertThat(d.getSubmodelDescriptors()).extracting(SubmodelDescriptor::getId)
                                .containsExactly(submodelId));
                assertThat(submodelRegistry.findSubmodelDescriptor(submodelId)).hasValueSatisfying(d ->
                        assertThat(href(d)).isEqualTo(APP + submodelPath));
            });

            assertThat(WritableProviders.send(handler, "PUT", submodelPath, WritableProviders.json(
                    WritableProviders.submodel(submodelId, "Second"), Submodel.class)).status()).isEqualTo(204);
            await().atMost(Duration.ofSeconds(20)).untilAsserted(() ->
                    assertThat(submodelRegistry.findSubmodelDescriptor(submodelId)).hasValueSatisfying(d ->
                            assertThat(d.getIdShort()).isEqualTo("Second")));

            assertThat(WritableProviders.send(handler, "DELETE", submodelPath, null).status()).isEqualTo(204);
            await().atMost(Duration.ofSeconds(20)).untilAsserted(() -> {
                assertThat(submodelRegistry.findSubmodelDescriptor(submodelId)).isEmpty();
                assertThat(aasRegistry.findShellDescriptor(shellId)).hasValueSatisfying(d ->
                        assertThat(d.getSubmodelDescriptors()).isNullOrEmpty());
            });

            assertThat(WritableProviders.send(handler, "DELETE", shellPath, null).status()).isEqualTo(204);
            await().atMost(Duration.ofSeconds(20)).untilAsserted(() ->
                    assertThat(aasRegistry.findShellDescriptor(shellId)).isEmpty());
        }
    }

    @Test
    void managesSubmodelDescriptorsThroughTheSubResourcesOfTheRegistry() {
        // a shell another server registered; this endpoint adds its submodel below it and removes it again
        var foreignShell = "urn:basyx:shell:foreign";
        aasRegistry.postShellDescriptor(new org.eclipse.digitaltwin.aas4j.v3.model.impl
                .DefaultAssetAdministrationShellDescriptor.Builder().id(foreignShell).idShort("Foreign")
                .submodelDescriptors(List.of(descriptor(REMOTE, remoteHref()))).build());
        var endpoint = endpoint(RemoteSubmodelProvider.builder().aasRegistry(aasRegistry).allowAnyHost().build());
        var sync = RegistrySynchronizer.builder(endpoint).aasRegistry(aasRegistry).submodelRegistry(submodelRegistry)
                .externalBaseUrl(APP).build();

        assertThat(sync.registerSubmodel(foreignShell, OWN)).isTrue();
        assertThat(sync.registerSubmodel(foreignShell, OWN)).isTrue();
        assertThat(aasRegistry.getShellDescriptor(foreignShell).getSubmodelDescriptors())
                .extracting(SubmodelDescriptor::getId).containsExactlyInAnyOrder(REMOTE, OWN);
        assertThat(href(aasRegistry.getSubmodelDescriptor(foreignShell, OWN)))
                .isEqualTo(APP + "/api/submodels/" + IdEncoder.encode(OWN));

        sync.unregisterSubmodel(foreignShell, OWN);
        assertThat(aasRegistry.getShellDescriptor(foreignShell).getSubmodelDescriptors())
                .extracting(SubmodelDescriptor::getId).containsExactly(REMOTE);
        assertThat(submodelRegistry.findSubmodelDescriptor(OWN)).isEmpty();
        aasRegistry.deleteShellDescriptor(foreignShell);
    }

    @Test
    void findsRemoteSubmodelsInTheSubmodelRegistry() {
        submodelRegistry.upsertSubmodelDescriptor(descriptor(REMOTE, remoteHref()));
        var remote = RemoteSubmodelProvider.builder().submodelRegistry(submodelRegistry).allowAnyHost().build();
        try (var handler = AasEndpointHandler.of(endpoint(remote))) {
            assertThat(get(handler, "/api/submodels/" + IdEncoder.encode(REMOTE) + "?level=core"))
                    .contains("\"idShort\":\"Nameplate\"").doesNotContain("SN-1");
            assertThat(get(handler, "/api/submodels/" + IdEncoder.encode(REMOTE) + "/$value"))
                    .contains("\"Serial\":\"SN-1\"");
        }
    }
}
