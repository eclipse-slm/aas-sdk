package org.eclipse.slm.aas.server.remote;

import com.github.tomakehurst.wiremock.WireMockServer;
import org.eclipse.digitaltwin.aas4j.v3.model.AssetAdministrationShell;
import org.eclipse.digitaltwin.aas4j.v3.model.AssetAdministrationShellDescriptor;
import org.eclipse.digitaltwin.aas4j.v3.model.Reference;
import org.eclipse.digitaltwin.aas4j.v3.model.Submodel;
import org.eclipse.digitaltwin.aas4j.v3.model.SubmodelDescriptor;
import org.eclipse.slm.aas.clients.shellregistry.AasRegistryClient;
import org.eclipse.slm.aas.clients.submodelregistry.SubmodelRegistryClient;
import org.eclipse.slm.aas.core.id.IdEncoder;
import org.eclipse.slm.aas.core.json.AasJson;
import org.eclipse.slm.aas.server.core.endpoint.AasChangeEvent;
import org.eclipse.slm.aas.server.core.endpoint.AasEndpoint;
import org.eclipse.slm.aas.server.core.handler.AasEndpointHandler;
import org.eclipse.slm.aas.server.core.provider.RequestContext;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.ArrayDeque;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.anyRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.anyUrl;
import static com.github.tomakehurst.wiremock.client.WireMock.delete;
import static com.github.tomakehurst.wiremock.client.WireMock.deleteRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.put;
import static com.github.tomakehurst.wiremock.client.WireMock.putRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.options;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.eclipse.slm.aas.server.remote.WritableProviders.json;
import static org.eclipse.slm.aas.server.remote.WritableProviders.send;
import static org.eclipse.slm.aas.server.remote.WritableProviders.shell;
import static org.eclipse.slm.aas.server.remote.WritableProviders.submodel;

/**
 * The {@link RegistrySynchronizer#changeListener()}: writes through an {@link AasEndpointHandler} over
 * {@link WritableProviders} update WireMock registries ({@code /registry}, {@code /sm-registry}).
 */
class RegistrySynchronizerChangeTest {

    private static final String SHELL = "urn:w:shell:1";
    private static final String SM = "urn:w:sm:1";
    private static final String SHELLS = "/api/shells";

    static WireMockServer wireMock;

    private final WritableProviders.Shells shells = new WritableProviders.Shells();
    private final WritableProviders.Submodels submodels = new WritableProviders.Submodels();
    private final AasEndpoint endpoint = WritableProviders.endpoint(shells, submodels);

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
        wireMock.stubFor(get(urlPathEqualTo(shellDescriptorPath(SHELL))).willReturn(aResponse().withStatus(404)));
        wireMock.stubFor(post(urlPathEqualTo("/registry/shell-descriptors")).willReturn(aResponse().withStatus(201)
                .withHeader("Content-Type", "application/json").withBody("{}")));
        wireMock.stubFor(delete(urlPathEqualTo(shellDescriptorPath(SHELL))).willReturn(aResponse().withStatus(204)));
        wireMock.stubFor(post(urlPathEqualTo("/sm-registry/submodel-descriptors")).willReturn(aResponse()
                .withStatus(201).withHeader("Content-Type", "application/json").withBody("{}")));
        wireMock.stubFor(put(urlPathEqualTo(submodelDescriptorPath(SM))).willReturn(aResponse().withStatus(204)));
        wireMock.stubFor(delete(urlPathEqualTo(submodelDescriptorPath(SM))).willReturn(aResponse().withStatus(204)));
    }

    private static String shellDescriptorPath(String shellId) {
        return "/registry/shell-descriptors/" + IdEncoder.encode(shellId);
    }

    private static String submodelDescriptorPath(String submodelId) {
        return "/sm-registry/submodel-descriptors/" + IdEncoder.encode(submodelId);
    }

    private RegistrySynchronizer.Builder synchronizer() {
        return RegistrySynchronizer.builder(endpoint).externalBaseUrl(WritableProviders.APP)
                .aasRegistry(AasRegistryClient.builder(wireMock.baseUrl() + "/registry").build())
                .submodelRegistry(SubmodelRegistryClient.builder(wireMock.baseUrl() + "/sm-registry").build());
    }

    private static List<String> postedSubmodelDescriptors() throws Exception {
        var posted = wireMock.findAll(postRequestedFor(urlPathEqualTo("/registry/shell-descriptors")));
        var last = AasJson.mapper().readValue(posted.getLast().getBodyAsString(),
                AssetAdministrationShellDescriptor.class);
        return last.getSubmodelDescriptors().stream().map(SubmodelDescriptor::getId).toList();
    }

    @Test
    void registersCreatedShellsAndUnregistersDeletedOnes() throws Exception {
        try (var sync = synchronizer().changeExecutor(Runnable::run).build();
             var handler = AasEndpointHandler.of(endpoint, List.of(sync.changeListener()))) {
            assertThat(send(handler, "POST", SHELLS, json(shell(SHELL), AssetAdministrationShell.class)).status())
                    .isEqualTo(201);
            wireMock.verify(1, postRequestedFor(urlPathEqualTo("/registry/shell-descriptors")));
            assertThat(sync.registeredShellIds()).containsExactly(SHELL);

            // a new reference and the submodel itself (created through /submodels after the reference)
            assertThat(send(handler, "POST", SHELLS + "/" + IdEncoder.encode(SHELL) + "/submodel-refs",
                    json(LocalProviders.submodelReference(SM), Reference.class)).status()).isEqualTo(201);
            assertThat(postedSubmodelDescriptors()).isEmpty();
            assertThat(send(handler, "POST", "/api/submodels", json(submodel(SM, "First"), Submodel.class))
                    .status()).isEqualTo(201);
            assertThat(postedSubmodelDescriptors()).containsExactly(SM);
            wireMock.verify(1, postRequestedFor(urlPathEqualTo("/sm-registry/submodel-descriptors")));

            // a change of the submodel updates its descriptors
            assertThat(send(handler, "PUT", "/api/submodels/" + IdEncoder.encode(SM),
                    json(submodel(SM, "Second"), Submodel.class)).status()).isEqualTo(204);
            wireMock.verify(4, postRequestedFor(urlPathEqualTo("/registry/shell-descriptors")));
            wireMock.verify(2, postRequestedFor(urlPathEqualTo("/sm-registry/submodel-descriptors")));

            // deleting the submodel removes its descriptor; deleting the shell the shell's
            assertThat(send(handler, "DELETE", "/api/submodels/" + IdEncoder.encode(SM), null).status())
                    .isEqualTo(204);
            wireMock.verify(deleteRequestedFor(urlPathEqualTo(submodelDescriptorPath(SM))));
            assertThat(postedSubmodelDescriptors()).isEmpty();
            assertThat(send(handler, "DELETE", SHELLS + "/" + IdEncoder.encode(SHELL), null).status())
                    .isEqualTo(204);
            wireMock.verify(deleteRequestedFor(urlPathEqualTo(shellDescriptorPath(SHELL))));
            assertThat(sync.registeredShellIds()).isEmpty();
        }
    }

    @Test
    void deletesTheDescriptorOfAShellDeletedBeforeThisInstanceRegisteredIt() {
        shells.store.put(SHELL, shell(SHELL));
        // registered by an earlier run of this application: its only endpoint is this endpoint's URL of the shell
        wireMock.stubFor(get(urlPathEqualTo(shellDescriptorPath(SHELL))).willReturn(aResponse().withStatus(200)
                .withHeader("Content-Type", "application/json").withBody("{\"id\":\"" + SHELL + "\",\"endpoints\":"
                        + "[{\"interface\":\"AAS-3.0\",\"protocolInformation\":{\"href\":\"" + WritableProviders.APP
                        + "/api/shells/" + IdEncoder.encode(SHELL) + "\"}}]}")));
        try (var sync = synchronizer().changeExecutor(Runnable::run).build();
             var handler = AasEndpointHandler.of(endpoint, List.of(sync.changeListener()))) {
            assertThat(send(handler, "DELETE", SHELLS + "/" + IdEncoder.encode(SHELL), null).status())
                    .isEqualTo(204);
            wireMock.verify(1, deleteRequestedFor(urlPathEqualTo(shellDescriptorPath(SHELL))));
        }
    }

    @Test
    void aFailingRegistryDoesNotFailTheWriteAndOtherEndpointsAreIgnored() {
        wireMock.stubFor(post(urlPathEqualTo("/registry/shell-descriptors")).willReturn(aResponse().withStatus(500)));
        try (var sync = synchronizer().changeExecutor(Runnable::run).build();
             var handler = AasEndpointHandler.of(endpoint, List.of(sync.changeListener()))) {
            assertThat(send(handler, "POST", SHELLS, json(shell(SHELL), AssetAdministrationShell.class)).status())
                    .isEqualTo(201);
            assertThat(sync.registeredShellIds()).isEmpty();

            wireMock.resetRequests();
            var other = WritableProviders.endpoint(shells, submodels);
            sync.changeListener().onChange(AasChangeEvent.builder(AasChangeEvent.Type.SHELL_UPDATED, other,
                    RequestContext.of(other.apiVersion())).shellId(SHELL).build());
            wireMock.verify(0, anyRequestedFor(anyUrl()));
        }
    }

    @Test
    void coalescesQueuedChangesAndDropsThemWhenClosed() {
        var queued = new ArrayDeque<Runnable>();
        Executor manual = queued::add;
        shells.store.put(SHELL, shell(SHELL));
        var sync = synchronizer().changeExecutor(manual).build();
        var updated = AasChangeEvent.builder(AasChangeEvent.Type.SHELL_UPDATED, endpoint,
                RequestContext.of(endpoint.apiVersion())).shellId(SHELL).build();
        sync.changeListener().onChange(updated);
        sync.changeListener().onChange(updated);
        assertThat(queued).hasSize(1);
        queued.poll().run();
        wireMock.verify(1, postRequestedFor(urlPathEqualTo("/registry/shell-descriptors")));

        sync.changeListener().onChange(updated);
        assertThat(queued).hasSize(1);
        sync.close();
        queued.poll().run();
        sync.changeListener().onChange(updated);
        assertThat(queued).isEmpty();
        wireMock.verify(1, postRequestedFor(urlPathEqualTo("/registry/shell-descriptors")));
    }

    @Test
    void runsTheRegistryCallsOnItsOwnBoundedThread() throws Exception {
        var release = new CountDownLatch(1);
        shells.store.put(SHELL, shell(SHELL));
        shells.store.put("urn:w:shell:2", shell("urn:w:shell:2"));
        var blocking = new WritableProviders.Shells() {
            @Override
            public java.util.Optional<AssetAdministrationShell> getShell(String shellId, RequestContext ctx) {
                try {
                    release.await(10, TimeUnit.SECONDS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
                return shells.getShell(shellId, ctx);
            }
        };
        var slow = AasEndpoint.builder("/api").shells(blocking).build();
        try (var sync = RegistrySynchronizer.builder(slow).externalBaseUrl(WritableProviders.APP)
                .aasRegistry(AasRegistryClient.builder(wireMock.baseUrl() + "/registry").build())
                .maxPendingChanges(1).build()) {
            var ctx = RequestContext.of(slow.apiVersion());
            for (var id : List.of(SHELL, "urn:w:shell:2", "urn:w:shell:3")) {
                // the first runs (and blocks), the second waits, the third is dropped: the listener never blocks
                sync.changeListener().onChange(AasChangeEvent.builder(AasChangeEvent.Type.SHELL_UPDATED, slow, ctx)
                        .shellId(id).build());
            }
            release.countDown();
            await().atMost(Duration.ofSeconds(10)).untilAsserted(() ->
                    assertThat(sync.registeredShellIds()).containsExactlyInAnyOrder(SHELL, "urn:w:shell:2"));
        }
    }
}
