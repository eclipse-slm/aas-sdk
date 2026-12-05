package org.eclipse.slm.aas.server.remote;

import com.github.tomakehurst.wiremock.WireMockServer;
import org.eclipse.digitaltwin.aas4j.v3.model.AssetAdministrationShell;
import org.eclipse.digitaltwin.aas4j.v3.model.AssetAdministrationShellDescriptor;
import org.eclipse.digitaltwin.aas4j.v3.model.SubmodelDescriptor;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultAssetAdministrationShellDescriptor;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultEndpoint;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultProtocolInformation;
import org.eclipse.slm.aas.clients.shellregistry.AasRegistryClient;
import org.eclipse.slm.aas.clients.submodelregistry.SubmodelRegistryClient;
import org.eclipse.slm.aas.core.id.IdEncoder;
import org.eclipse.slm.aas.core.json.AasJson;
import org.eclipse.slm.aas.server.core.endpoint.AasChangeEvent;
import org.eclipse.slm.aas.server.core.endpoint.AasEndpoint;
import org.eclipse.slm.aas.server.core.provider.RequestContext;
import org.eclipse.slm.aas.server.remote.internal.Descriptors;
import org.eclipse.slm.aas.server.remote.internal.Descriptors.InterfaceNames;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.anyUrl;
import static com.github.tomakehurst.wiremock.client.WireMock.delete;
import static com.github.tomakehurst.wiremock.client.WireMock.deleteRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathMatching;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.options;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.eclipse.slm.aas.server.remote.RemoteFixtures.descriptor;
import static org.eclipse.slm.aas.server.remote.RemoteFixtures.json;
import static org.eclipse.slm.aas.server.remote.RemoteFixtures.page;

/**
 * Submodels of foreign shells, change events (deletions only unregister), permanent registry rejections, stale
 * descriptors, interface names, long URLs and the serialization of calls for one shell, against WireMock registries
 * ({@code /registry}, {@code /sm-registry}) and {@link WritableProviders} ({@code https://app.example/api}).
 */
class RegistrySynchronizerSubResourceTest {

    private static final String SHELL = "urn:w:shell:1";
    private static final String FOREIGN = "urn:foreign:shell:1";
    private static final String SM = "urn:w:sm:1";
    private static final String API = WritableProviders.APP + "/api";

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
        wireMock.stubFor(get(urlPathMatching("/registry/shell-descriptors/[^/]+")).willReturn(aResponse()
                .withStatus(404)));
        wireMock.stubFor(post(urlPathEqualTo("/registry/shell-descriptors")).willReturn(created()));
        wireMock.stubFor(post(urlPathMatching("/registry/shell-descriptors/[^/]+/submodel-descriptors"))
                .willReturn(created()));
        wireMock.stubFor(delete(anyUrl()).willReturn(aResponse().withStatus(204)));
        wireMock.stubFor(post(urlPathEqualTo("/sm-registry/submodel-descriptors")).willReturn(created()));
        wireMock.stubFor(get(urlPathMatching("/sm-registry/submodel-descriptors/[^/]+"))
                .willReturn(aResponse().withStatus(404)));
    }

    private static com.github.tomakehurst.wiremock.client.ResponseDefinitionBuilder created() {
        return aResponse().withStatus(201).withHeader("Content-Type", "application/json").withBody("{}");
    }

    private static String shellPath(String id) {
        return "/registry/shell-descriptors/" + IdEncoder.encode(id);
    }

    private static String smPath(String id) {
        return "/sm-registry/submodel-descriptors/" + IdEncoder.encode(id);
    }

    private RegistrySynchronizer.Builder synchronizer() {
        return RegistrySynchronizer.builder(endpoint).externalBaseUrl(WritableProviders.APP).changeExecutor(Runnable::run)
                .aasRegistry(AasRegistryClient.builder(wireMock.baseUrl() + "/registry").build())
                .submodelRegistry(SubmodelRegistryClient.builder(wireMock.baseUrl() + "/sm-registry").build());
    }

    private void event(RegistrySynchronizer sync, AasChangeEvent.Type type, String shellId, String submodelId) {
        var builder = AasChangeEvent.builder(type, endpoint, RequestContext.of(endpoint.apiVersion()));
        if (shellId != null) {
            builder.shellId(shellId);
        }
        if (submodelId != null) {
            builder.submodelId(submodelId);
        }
        sync.changeListener().onChange(builder.build());
    }

    @Test
    void registersSubmodelsBelowForeignShellsAndRepeatsThem() throws Exception {
        submodels.store.put(SM, WritableProviders.submodel(SM, "Foreign"));
        var sync = synchronizer().build();

        assertThat(sync.registerSubmodel(FOREIGN, SM)).isTrue();
        var posted = wireMock.findAll(postRequestedFor(urlPathEqualTo(shellPath(FOREIGN) + "/submodel-descriptors")));
        assertThat(posted).hasSize(1);
        var descriptor = AasJson.mapper().readValue(posted.get(0).getBodyAsString(), SubmodelDescriptor.class);
        assertThat(descriptor.getEndpoints()).singleElement().satisfies(e -> assertThat(
                e.getProtocolInformation().getHref()).isEqualTo(API + "/submodels/" + IdEncoder.encode(SM)));
        wireMock.verify(1, postRequestedFor(urlPathEqualTo("/sm-registry/submodel-descriptors")));
        wireMock.verify(0, postRequestedFor(urlPathEqualTo("/registry/shell-descriptors")));

        assertThat(sync.synchronize().succeeded()).isEqualTo(1);
        wireMock.verify(2, postRequestedFor(urlPathEqualTo(shellPath(FOREIGN) + "/submodel-descriptors")));

        // the submodel is deleted through the endpoint: its descriptors go
        submodels.store.remove(SM);
        event(sync, AasChangeEvent.Type.SUBMODEL_DELETED, null, SM);
        wireMock.verify(deleteRequestedFor(urlPathEqualTo(shellPath(FOREIGN) + "/submodel-descriptors/"
                + IdEncoder.encode(SM))));
        wireMock.verify(deleteRequestedFor(urlPathEqualTo(smPath(SM))));
        assertThat(sync.registerSubmodel(FOREIGN, SM)).isFalse();

        // the foreign shell is not registered (yet): a failure a retry may cure
        submodels.store.put(SM, WritableProviders.submodel(SM, "Foreign"));
        wireMock.stubFor(post(urlPathEqualTo(shellPath(FOREIGN) + "/submodel-descriptors"))
                .willReturn(aResponse().withStatus(404)));
        assertThatThrownBy(() -> sync.registerSubmodel(FOREIGN, SM)).isInstanceOf(RemoteAccessException.class);

        sync.unregisterSubmodel(FOREIGN, SM);
    }

    @Test
    void registersListedSubmodelsInTheSubmodelRegistryAlone() {
        submodels.store.put(SM, WritableProviders.submodel(SM, "One"));
        submodels.store.put("urn:w:sm:2", WritableProviders.submodel("urn:w:sm:2", "Two"));
        var sync = synchronizer().build();

        assertThat(sync.registerSubmodels()).isEqualTo(new SyncResult(2, 0));
        wireMock.verify(2, postRequestedFor(urlPathEqualTo("/sm-registry/submodel-descriptors")));

        submodels.store.remove("urn:w:sm:2");
        assertThat(sync.synchronize().isComplete()).isTrue();
        wireMock.verify(deleteRequestedFor(urlPathEqualTo(smPath("urn:w:sm:2"))));
        assertThatThrownBy(() -> RegistrySynchronizer.builder(endpoint).externalBaseUrl(WritableProviders.APP)
                .aasRegistry(AasRegistryClient.builder(wireMock.baseUrl()).build()).build().registerSubmodels())
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void unregistersOnlyAfterADeletionNotWhenTheProvidersDoNotFindTheShellAfterAnotherChange() {
        var sync = synchronizer().build();
        // updated, but the providers do not find it without caller: left as it is
        event(sync, AasChangeEvent.Type.SHELL_UPDATED, SHELL, null);
        event(sync, AasChangeEvent.Type.SUBMODEL_REFERENCE_ADDED, SHELL, SM);
        wireMock.verify(0, deleteRequestedFor(anyUrl()));

        shells.store.put(SHELL, WritableProviders.shell(SHELL));
        assertThat(sync.register(SHELL)).isTrue();
        shells.store.remove(SHELL);
        event(sync, AasChangeEvent.Type.SHELL_UPDATED, SHELL, null);
        wireMock.verify(0, deleteRequestedFor(anyUrl()));
        assertThat(sync.registeredShellIds()).containsExactly(SHELL);

        event(sync, AasChangeEvent.Type.SHELL_DELETED, SHELL, null);
        wireMock.verify(1, deleteRequestedFor(urlPathEqualTo(shellPath(SHELL))));
        assertThat(sync.registeredShellIds()).isEmpty();

        // register() of a shell that vanished removes what this synchronizer registered
        shells.store.put(SHELL, WritableProviders.shell(SHELL));
        sync.register(SHELL);
        shells.store.remove(SHELL);
        assertThat(sync.register(SHELL)).isFalse();
        wireMock.verify(2, deleteRequestedFor(urlPathEqualTo(shellPath(SHELL))));
    }

    @Test
    void deletesTheSubmodelRegistryDescriptorOfADeletedSubmodelIfItPointsHere() {
        var sync = synchronizer().build();
        wireMock.stubFor(get(urlPathEqualTo(smPath(SM))).willReturn(okJson(json(descriptor(SM,
                API + "/submodels/" + IdEncoder.encode(SM))))));
        event(sync, AasChangeEvent.Type.SUBMODEL_DELETED, null, SM);
        wireMock.verify(1, deleteRequestedFor(urlPathEqualTo(smPath(SM))));

        wireMock.stubFor(get(urlPathEqualTo(smPath("urn:w:sm:elsewhere"))).willReturn(okJson(json(descriptor(
                "urn:w:sm:elsewhere", "https://other.example/api/submodels/eA")))));
        event(sync, AasChangeEvent.Type.SUBMODEL_DELETED, null, "urn:w:sm:elsewhere");
        wireMock.verify(0, deleteRequestedFor(urlPathEqualTo(smPath("urn:w:sm:elsewhere"))));
    }

    @Test
    void countsPermanentRejectionsApartFromFailures() {
        shells.store.put(SHELL, WritableProviders.shell(SHELL));
        shells.store.put("urn:w:shell:2", WritableProviders.shell("urn:w:shell:2"));
        wireMock.stubFor(post(urlPathEqualTo("/registry/shell-descriptors")).willReturn(aResponse().withStatus(400)));
        var result = synchronizer().build().registerAll();
        assertThat(result).isEqualTo(new SyncResult(0, 0, 2));
        assertThat(result.isComplete()).isTrue();

        wireMock.stubFor(post(urlPathEqualTo("/registry/shell-descriptors")).willReturn(aResponse().withStatus(503)));
        assertThat(synchronizer().build().registerAll()).isEqualTo(new SyncResult(0, 2, 0));
    }

    @Test
    void removesStaleDescriptorsThatAreExactlyOursIfAsked() {
        var stale = shellDescriptor("urn:w:shell:gone", API + "/shells/" + IdEncoder.encode("urn:w:shell:gone"));
        var mixed = shellDescriptor("urn:w:shell:mixed", API + "/shells/" + IdEncoder.encode("urn:w:shell:mixed"),
                "https://other.example/shells/eA");
        var foreign = shellDescriptor("urn:x:shell", "https://other.example/api/shells/eA");
        wireMock.stubFor(get(urlPathEqualTo("/registry/shell-descriptors")).willReturn(okJson(page(stale, mixed,
                foreign))));
        wireMock.stubFor(get(urlPathEqualTo("/sm-registry/submodel-descriptors")).willReturn(okJson(page(
                descriptor("urn:w:sm:gone", API + "/submodels/" + IdEncoder.encode("urn:w:sm:gone")),
                descriptor("urn:x:sm", API + "/submodels/" + IdEncoder.encode("urn:other"))))));

        synchronizer().build().synchronize();
        wireMock.verify(0, deleteRequestedFor(anyUrl()));

        synchronizer().removeStaleDescriptors(true).build().synchronize();
        wireMock.verify(1, deleteRequestedFor(urlPathMatching("/registry/.*")));
        wireMock.verify(deleteRequestedFor(urlPathEqualTo(shellPath("urn:w:shell:gone"))));
        wireMock.verify(1, deleteRequestedFor(urlPathMatching("/sm-registry/.*")));
        wireMock.verify(deleteRequestedFor(urlPathEqualTo(smPath("urn:w:sm:gone"))));
    }

    private static AssetAdministrationShellDescriptor shellDescriptor(String id, String... hrefs) {
        var endpoints = new ArrayList<org.eclipse.digitaltwin.aas4j.v3.model.Endpoint>();
        for (var href : hrefs) {
            endpoints.add(new DefaultEndpoint.Builder()._interface("AAS-3.0").protocolInformation(
                    new DefaultProtocolInformation.Builder().href(href).build()).build());
        }
        return new DefaultAssetAdministrationShellDescriptor.Builder().id(id).endpoints(endpoints).build();
    }

    @Test
    void usesTheConfiguredInterfaceNamesAndLeavesOutUrlsThatAreTooLong() throws Exception {
        shells.store.put(SHELL, WritableProviders.shell(SHELL));
        synchronizer().interfaceNames("AAS-3.0", "SUBMODEL-3.0").build().register(SHELL);
        var posted = AasJson.mapper().readValue(wireMock.findAll(postRequestedFor(
                urlPathEqualTo("/registry/shell-descriptors"))).get(0).getBodyAsString(),
                AssetAdministrationShellDescriptor.class);
        assertThat(posted.getEndpoints()).singleElement().satisfies(e ->
                assertThat(e.get_interface()).isEqualTo("AAS-3.0"));

        wireMock.resetRequests();
        var longId = "urn:w:shell:" + "x".repeat(2_000);
        shells.store.put(longId, WritableProviders.shell(longId));
        assertThat(synchronizer().build().register(longId)).isFalse();
        wireMock.verify(0, postRequestedFor(urlPathEqualTo("/registry/shell-descriptors")));
    }

    @Test
    void serializesTheRegistryCallsForOneShell() throws Exception {
        var active = new AtomicInteger();
        var most = new AtomicInteger();
        var counting = new WritableProviders.Shells() {
            @Override
            public Optional<AssetAdministrationShell> getShell(String shellId, RequestContext ctx) {
                most.accumulateAndGet(active.incrementAndGet(), Math::max);
                try {
                    Thread.sleep(20);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
                active.decrementAndGet();
                return Optional.of(WritableProviders.shell(shellId));
            }
        };
        var sync = RegistrySynchronizer.builder(WritableProviders.endpoint(counting, submodels))
                .externalBaseUrl(WritableProviders.APP)
                .aasRegistry(AasRegistryClient.builder(wireMock.baseUrl() + "/registry").build()).build();
        var pool = Executors.newFixedThreadPool(4);
        try {
            var futures = new ArrayList<java.util.concurrent.Future<Boolean>>();
            for (int i = 0; i < 8; i++) {
                futures.add(pool.submit(() -> sync.register(SHELL, Map.of())));
            }
            for (var future : futures) {
                assertThat(future.get(10, TimeUnit.SECONDS)).isTrue();
            }
        } finally {
            pool.shutdownNow();
        }
        assertThat(most.get()).isEqualTo(1);
        assertThat(List.copyOf(sync.registeredShellIds())).containsExactly(SHELL);
    }

    private static SubmodelDescriptor mixedDescriptor(String id, String... hrefs) {
        var endpoints = new ArrayList<org.eclipse.digitaltwin.aas4j.v3.model.Endpoint>();
        for (var href : hrefs) {
            endpoints.add(new DefaultEndpoint.Builder()._interface("SUBMODEL-3.0").protocolInformation(
                    new DefaultProtocolInformation.Builder().href(href).build()).build());
        }
        return new org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultSubmodelDescriptor.Builder().id(id)
                .endpoints(endpoints).build();
    }

    private static List<String> hrefsOf(String body) throws Exception {
        return AasJson.mapper().readValue(body, SubmodelDescriptor.class).getEndpoints().stream()
                .map(e -> e.getProtocolInformation().getHref()).toList();
    }

    @Test
    void unregistersADeletedShellItDidNotRegisterOnlyIfTheDescriptorIsThisEndpoints() {
        var sync = synchronizer().build();
        wireMock.stubFor(get(urlPathEqualTo(shellPath(SHELL))).willReturn(okJson(json(shellDescriptor(SHELL,
                "https://other.example/api/shells/" + IdEncoder.encode(SHELL))))));
        event(sync, AasChangeEvent.Type.SHELL_DELETED, SHELL, null);
        wireMock.verify(0, deleteRequestedFor(anyUrl()));

        wireMock.stubFor(get(urlPathEqualTo(shellPath(SHELL))).willReturn(okJson(json(shellDescriptor(SHELL,
                API + "/shells/" + IdEncoder.encode(SHELL), "https://other.example/api/shells/eA")))));
        event(sync, AasChangeEvent.Type.SHELL_DELETED, SHELL, null);
        wireMock.verify(0, deleteRequestedFor(anyUrl()));

        wireMock.stubFor(get(urlPathEqualTo(shellPath(SHELL))).willReturn(okJson(json(shellDescriptor(SHELL,
                API + "/shells/" + IdEncoder.encode(SHELL))))));
        event(sync, AasChangeEvent.Type.SHELL_DELETED, SHELL, null);
        wireMock.verify(1, deleteRequestedFor(urlPathEqualTo(shellPath(SHELL))));
    }

    @Test
    void removesOnlyItsOwnEndpointsFromADeletedSubmodelsDescriptorWithForeignOnes() throws Exception {
        var sync = synchronizer().build();
        wireMock.stubFor(get(urlPathEqualTo(smPath(SM))).willReturn(okJson(json(mixedDescriptor(SM,
                API + "/submodels/" + IdEncoder.encode(SM), "https://other.example/api/submodels/eA")))));
        event(sync, AasChangeEvent.Type.SUBMODEL_DELETED, null, SM);
        wireMock.verify(0, deleteRequestedFor(anyUrl()));
        var posted = wireMock.findAll(postRequestedFor(urlPathEqualTo("/sm-registry/submodel-descriptors")));
        assertThat(posted).hasSize(1);
        assertThat(hrefsOf(posted.get(0).getBodyAsString())).containsExactly("https://other.example/api/submodels/eA");
    }

    @Test
    void keepsForeignEndpointsOfASubmodelDescriptorTheShellNoLongerHas() throws Exception {
        shells.store.put(SHELL, WritableProviders.shell(SHELL));
        var registered = Descriptors.shell(endpoint, WritableProviders.shell(SHELL), List.of(
                mixedDescriptor("urn:w:sm:gone", API + "/submodels/" + IdEncoder.encode("urn:w:sm:gone"),
                        "https://other.example/api/submodels/eA"),
                mixedDescriptor("urn:w:sm:ours", API + "/submodels/" + IdEncoder.encode("urn:w:sm:ours"))),
                context(), InterfaceNames.of(endpoint.apiVersion())).orElseThrow();
        wireMock.stubFor(get(urlPathEqualTo(shellPath(SHELL))).willReturn(okJson(json(registered))));

        assertThat(synchronizer().build().register(SHELL)).isTrue();
        wireMock.verify(1, deleteRequestedFor(anyUrl()));
        wireMock.verify(deleteRequestedFor(urlPathEqualTo(shellPath(SHELL) + "/submodel-descriptors/"
                + IdEncoder.encode("urn:w:sm:ours"))));
        var posted = wireMock.findAll(postRequestedFor(urlPathEqualTo(shellPath(SHELL) + "/submodel-descriptors")));
        assertThat(posted).hasSize(1);
        assertThat(hrefsOf(posted.get(0).getBodyAsString())).containsExactly("https://other.example/api/submodels/eA");
    }

    @Test
    void replacesTheShellDescriptorOnlyIfAnAttributeItSetsChangedAndKeepsWhatOthersAdded() throws Exception {
        shells.store.put(SHELL, WritableProviders.shell(SHELL));
        var ours = Descriptors.shell(endpoint, WritableProviders.shell(SHELL), List.of(), context(),
                InterfaceNames.of(endpoint.apiVersion())).orElseThrow();
        var added = Descriptors.withSubmodels(ours, List.of());
        var endpoints = new ArrayList<>(ours.getEndpoints());
        endpoints.add(new DefaultEndpoint.Builder()._interface("AAS-3.0").protocolInformation(
                new DefaultProtocolInformation.Builder().href("https://mirror.example/shells/eA").build()).build());
        added.setEndpoints(endpoints);
        added.setExtensions(List.of(new org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultExtension.Builder()
                .name("registeredBy").value("registry").build()));
        wireMock.stubFor(get(urlPathEqualTo(shellPath(SHELL))).willReturn(okJson(json(added))));
        wireMock.stubFor(com.github.tomakehurst.wiremock.client.WireMock.put(urlPathEqualTo(shellPath(SHELL)))
                .willReturn(aResponse().withStatus(204)));

        synchronizer().build().register(SHELL);
        wireMock.verify(0, com.github.tomakehurst.wiremock.client.WireMock.putRequestedFor(anyUrl()));

        shells.store.put(SHELL, new org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultAssetAdministrationShell
                .Builder().id(SHELL).idShort("Renamed").assetInformation(WritableProviders.shell(SHELL)
                .getAssetInformation()).build());
        synchronizer().build().register(SHELL);
        var put = wireMock.findAll(com.github.tomakehurst.wiremock.client.WireMock.putRequestedFor(
                urlPathEqualTo(shellPath(SHELL))));
        assertThat(put).hasSize(1);
        var replaced = AasJson.mapper().readValue(put.get(0).getBodyAsString(), AssetAdministrationShellDescriptor.class);
        assertThat(replaced.getIdShort()).isEqualTo("Renamed");
        assertThat(replaced.getEndpoints()).extracting(e -> e.getProtocolInformation().getHref())
                .contains("https://mirror.example/shells/eA");
        assertThat(replaced.getExtensions()).singleElement().satisfies(e -> assertThat(e.getName())
                .isEqualTo("registeredBy"));
    }

    @Test
    void keepsTheSubmodelsOfRegisterSubmodelsUpToDateOnChanges() {
        var sync = synchronizer().build();
        assertThat(sync.registerSubmodels()).isEqualTo(new SyncResult(0, 0));

        submodels.store.put(SM, WritableProviders.submodel(SM, "New"));
        event(sync, AasChangeEvent.Type.SUBMODEL_CREATED, null, SM);
        wireMock.verify(1, postRequestedFor(urlPathEqualTo("/sm-registry/submodel-descriptors")));
        event(sync, AasChangeEvent.Type.SUBMODEL_UPDATED, null, SM);
        wireMock.verify(2, postRequestedFor(urlPathEqualTo("/sm-registry/submodel-descriptors")));

        submodels.store.remove(SM);
        event(sync, AasChangeEvent.Type.SUBMODEL_DELETED, null, SM);
        wireMock.verify(1, deleteRequestedFor(urlPathEqualTo(smPath(SM))));
        assertThat(sync.unregisterAll()).isEqualTo(new SyncResult(0, 0));
    }

    @Test
    void repeatsAFailedRegistrationBelowAForeignShell() {
        submodels.store.put(SM, WritableProviders.submodel(SM, "Foreign"));
        wireMock.stubFor(post(urlPathEqualTo(shellPath(FOREIGN) + "/submodel-descriptors"))
                .willReturn(aResponse().withStatus(503)));
        var sync = synchronizer().build();
        assertThatThrownBy(() -> sync.registerSubmodel(FOREIGN, SM)).isInstanceOf(RemoteAccessException.class);

        wireMock.stubFor(post(urlPathEqualTo(shellPath(FOREIGN) + "/submodel-descriptors")).willReturn(created()));
        assertThat(sync.synchronize().isComplete()).isTrue();
        wireMock.verify(2, postRequestedFor(urlPathEqualTo(shellPath(FOREIGN) + "/submodel-descriptors")));
        wireMock.verify(1, postRequestedFor(urlPathEqualTo("/sm-registry/submodel-descriptors")));
    }

    @Test
    void validatesTheInterfaceNames() {
        for (var invalid : new String[]{"", "  ", "A".repeat(129)}) {
            assertThatThrownBy(() -> synchronizer().interfaceNames(invalid, "SUBMODEL-3.0")).as(invalid)
                    .isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> synchronizer().interfaceNames("AAS-3.0", invalid)).as(invalid)
                    .isInstanceOf(IllegalArgumentException.class);
        }
        assertThat(synchronizer().interfaceNames("A".repeat(128), "SUBMODEL-3.0").build()).isNotNull();
    }

    @Test
    void aChangeThatRunsWhenTheSynchronizerIsClosedWritesNothingMore() {
        var holder = new RegistrySynchronizer[1];
        var closing = new WritableProviders.Shells() {
            @Override
            public Optional<AssetAdministrationShell> getShell(String shellId, RequestContext ctx) {
                holder[0].close();
                return Optional.of(WritableProviders.shell(shellId));
            }
        };
        var other = WritableProviders.endpoint(closing, submodels);
        var sync = RegistrySynchronizer.builder(other).externalBaseUrl(WritableProviders.APP)
                .changeExecutor(Runnable::run)
                .aasRegistry(AasRegistryClient.builder(wireMock.baseUrl() + "/registry").build()).build();
        holder[0] = sync;
        sync.changeListener().onChange(AasChangeEvent.builder(AasChangeEvent.Type.SHELL_UPDATED, other,
                RequestContext.of(other.apiVersion())).shellId(SHELL).build());
        wireMock.verify(0, postRequestedFor(anyUrl()));
        assertThat(sync.registeredShellIds()).isEmpty();

        // direct calls still work after close()
        assertThat(sync.register(SHELL)).isTrue();
        wireMock.verify(1, postRequestedFor(urlPathEqualTo("/registry/shell-descriptors")));
    }

    private RequestContext context() {
        return RequestContext.builder().apiVersion(endpoint.apiVersion()).externalBaseUrl(WritableProviders.APP)
                .servicePath("/api").build();
    }
}
