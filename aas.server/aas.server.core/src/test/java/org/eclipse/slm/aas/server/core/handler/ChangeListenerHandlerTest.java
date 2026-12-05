package org.eclipse.slm.aas.server.core.handler;

import org.eclipse.digitaltwin.aas4j.v3.model.AssetAdministrationShell;
import org.eclipse.digitaltwin.aas4j.v3.model.AssetInformation;
import org.eclipse.digitaltwin.aas4j.v3.model.Reference;
import org.eclipse.digitaltwin.aas4j.v3.model.Submodel;
import org.eclipse.digitaltwin.aas4j.v3.model.SubmodelElement;
import org.eclipse.slm.aas.core.id.IdEncoder;
import org.eclipse.slm.aas.core.json.AasJson;
import org.eclipse.slm.aas.core.version.ApiVersion;
import org.eclipse.slm.aas.server.core.endpoint.AasChangeEvent;
import org.eclipse.slm.aas.server.core.endpoint.AasChangeEvent.Type;
import org.eclipse.slm.aas.server.core.endpoint.AasChangeListener;
import org.eclipse.slm.aas.server.core.endpoint.AasEndpoint;
import org.eclipse.slm.aas.server.core.http.AasRequest;
import org.eclipse.slm.aas.server.core.http.AasResponse;
import org.eclipse.slm.aas.server.core.internal.error.ErrorResponses;
import org.eclipse.slm.aas.server.core.provider.PutResult;
import org.eclipse.slm.aas.server.core.provider.RequestContext;
import org.eclipse.slm.aas.server.core.testing.MemoryProviders;
import org.eclipse.slm.aas.server.core.testing.TestShells;
import org.eclipse.slm.aas.server.core.testing.TestSubmodels;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** The {@link AasChangeListener}s of an endpoint: which writes they hear about, and that they cannot fail a write. */
class ChangeListenerHandlerTest {

    private static final String ROBOT_ID = "urn:test:aas:1";
    private static final String ROBOT = "/shells/" + IdEncoder.encode(ROBOT_ID);
    private static final String NAMEPLATE_ID = "urn:test:sm:nameplate";
    private static final String NAMEPLATE = "/submodels/" + IdEncoder.encode(NAMEPLATE_ID);

    private final MemoryProviders.Shells shells = new MemoryProviders.Shells("urn:test:aas:",
            TestShells.shell(ROBOT_ID, "Robot", NAMEPLATE_ID));
    private final MemoryProviders.Submodels submodels = new MemoryProviders.Submodels("urn:test:sm:",
            TestSubmodels.nameplate());
    private final List<AasChangeEvent> events = new CopyOnWriteArrayList<>();
    private final AasEndpoint endpoint = AasEndpoint.builder("/api/{tenant}").apiVersion(ApiVersion.V3_1)
            .shells(shells).submodels(submodels).aasService(ctx -> ROBOT_ID).changeListeners(events::add).build();
    private final AasEndpointHandler handler = new AasEndpointHandler(endpoint,
            new ErrorResponses(Clock.systemUTC(), () -> "corr"));

    private AasResponse send(String method, String path, String body) {
        return send(handler, method, path, body);
    }

    private static AasResponse send(AasEndpointHandler handler, String method, String path, String body) {
        var bytes = body == null ? new byte[0] : body.getBytes(StandardCharsets.UTF_8);
        var q = path.indexOf('?');
        return handler.handle(AasRequest.builder().method(method).baseUrl(URI.create("http://h"))
                .rawPath("/api/t1" + (q < 0 ? path : path.substring(0, q))).rawQuery(q < 0 ? null : path.substring(q + 1))
                .body(() -> new ByteArrayInputStream(bytes)).build());
    }

    private static String json(Object model, Class<?> type) {
        try {
            return AasJson.mapper().writerFor(type).writeValueAsString(model);
        } catch (Exception e) {
            throw new AssertionError(e);
        }
    }

    private static String describe(AasChangeEvent event) {
        return event.type() + " " + event.shellId().orElse("-") + " " + event.submodelId().orElse("-");
    }

    private List<String> drain() {
        var described = events.stream().map(ChangeListenerHandlerTest::describe).toList();
        events.clear();
        return described;
    }

    @Test
    void reportsShellWritesWithTheRequestContext() {
        var second = TestShells.shell("urn:test:aas:2", "Second");
        assertThat(send("POST", "/shells", json(second, AssetAdministrationShell.class)).status()).isEqualTo(201);
        var event = events.getFirst();
        assertThat(event.endpoint()).isSameAs(endpoint);
        assertThat(event.context().pathVariables()).isEqualTo(Map.of("tenant", "t1"));
        assertThat(event.context().externalBaseUrl()).isEqualTo(URI.create("http://h"));
        assertThat(drain()).containsExactly("SHELL_CREATED urn:test:aas:2 -");

        assertThat(send("PUT", ROBOT, json(TestShells.shell(ROBOT_ID, "Robot2", NAMEPLATE_ID),
                AssetAdministrationShell.class)).status()).isEqualTo(204);
        assertThat(send("PUT", "/shells/" + IdEncoder.encode("urn:test:aas:3"), json(TestShells.shell(
                "urn:test:aas:3", "Third"), AssetAdministrationShell.class)).status()).isEqualTo(201);
        assertThat(send("PUT", "/aas", json(TestShells.shell(ROBOT_ID, "Robot3", NAMEPLATE_ID),
                AssetAdministrationShell.class)).status()).isEqualTo(204);
        var assetInformation = shells.store.get(ROBOT_ID).getAssetInformation();
        assertThat(send("PUT", ROBOT + "/asset-information", json(assetInformation, AssetInformation.class))
                .status()).isEqualTo(204);
        assertThat(send("DELETE", "/shells/" + IdEncoder.encode("urn:test:aas:2"), null).status()).isEqualTo(204);
        assertThat(drain()).containsExactly("SHELL_UPDATED urn:test:aas:1 -", "SHELL_CREATED urn:test:aas:3 -",
                "SHELL_UPDATED urn:test:aas:1 -", "SHELL_UPDATED urn:test:aas:1 -", "SHELL_DELETED urn:test:aas:2 -");
    }

    @Test
    void reportsReferenceAndSubmodelWrites() {
        var reference = TestShells.submodelReference("urn:test:sm:other");
        assertThat(send("POST", ROBOT + "/submodel-refs", json(reference, Reference.class)).status()).isEqualTo(201);
        assertThat(send("DELETE", ROBOT + "/submodel-refs/" + IdEncoder.encode("urn:test:sm:other"), null).status())
                .isEqualTo(204);
        assertThat(drain()).containsExactly("SUBMODEL_REFERENCE_ADDED urn:test:aas:1 urn:test:sm:other",
                "SUBMODEL_REFERENCE_REMOVED urn:test:aas:1 urn:test:sm:other");

        var other = TestSubmodels.plain("urn:test:sm:other", "Other", null);
        assertThat(send("POST", "/submodels", json(other, Submodel.class)).status()).isEqualTo(201);
        assertThat(send("PUT", NAMEPLATE, json(TestSubmodels.nameplate(), Submodel.class)).status()).isEqualTo(204);
        assertThat(send("PATCH", NAMEPLATE, "{\"idShort\":\"Renamed\"}").status()).isEqualTo(204);
        assertThat(send("PATCH", NAMEPLATE + "/$value", "{\"Temperature\":22.5}").status()).isEqualTo(204);
        assertThat(send("DELETE", "/submodels/" + IdEncoder.encode("urn:test:sm:other"), null).status())
                .isEqualTo(204);
        submodels.store.remove(NAMEPLATE_ID);
        assertThat(send("PUT", NAMEPLATE, json(TestSubmodels.nameplate(), Submodel.class)).status()).isEqualTo(201);
        assertThat(drain()).containsExactly("SUBMODEL_CREATED - urn:test:sm:other",
                "SUBMODEL_UPDATED - urn:test:sm:nameplate", "SUBMODEL_UPDATED - urn:test:sm:nameplate",
                "SUBMODEL_UPDATED - urn:test:sm:nameplate", "SUBMODEL_DELETED - urn:test:sm:other",
                "SUBMODEL_CREATED - urn:test:sm:nameplate");
    }

    @Test
    void reportsTheShellOfSubmodelWritesBelowIt() {
        assertThat(send("PUT", ROBOT + NAMEPLATE, json(TestSubmodels.nameplate(), Submodel.class)).status())
                .isEqualTo(204);
        assertThat(send("PATCH", "/aas" + NAMEPLATE + "/$metadata", "{\"idShort\":\"Meta\"}").status())
                .isEqualTo(204);
        assertThat(send("DELETE", ROBOT + NAMEPLATE, null).status()).isEqualTo(204);
        assertThat(drain()).containsExactly("SUBMODEL_UPDATED urn:test:aas:1 urn:test:sm:nameplate",
                "SUBMODEL_UPDATED urn:test:aas:1 urn:test:sm:nameplate",
                "SUBMODEL_DELETED urn:test:aas:1 urn:test:sm:nameplate",
                "SUBMODEL_REFERENCE_REMOVED urn:test:aas:1 urn:test:sm:nameplate");
    }

    @Test
    void reportsNoReadsElementWritesOrFailedWrites() {
        assertThat(send("GET", ROBOT, null).status()).isEqualTo(200);
        assertThat(send("PATCH", NAMEPLATE + "/submodel-elements/Temperature/$value", "22.5").status())
                .isEqualTo(204);
        assertThat(send("POST", NAMEPLATE + "/submodel-elements", json(TestSubmodels.property("Extra",
                org.eclipse.digitaltwin.aas4j.v3.model.DataTypeDefXsd.STRING, "x"), SubmodelElement.class))
                .status()).isEqualTo(201);
        // 409, 404, 400 and a failing provider (500)
        assertThat(send("POST", "/shells", json(shells.store.get(ROBOT_ID), AssetAdministrationShell.class))
                .status()).isEqualTo(409);
        assertThat(send("DELETE", "/submodels/" + IdEncoder.encode("urn:test:sm:missing"), null).status())
                .isEqualTo(404);
        assertThat(send("PUT", NAMEPLATE, "{").status()).isEqualTo(400);
        var failing = new MemoryProviders.Submodels("urn:test:sm:") {
            @Override
            public PutResult putSubmodel(String submodelId, Submodel submodel, RequestContext ctx) {
                throw new IllegalStateException("store down");
            }
        };
        failing.store.put(NAMEPLATE_ID, TestSubmodels.nameplate());
        var failingHandler = new AasEndpointHandler(AasEndpoint.builder("/api/{tenant}").submodels(failing)
                .changeListeners(events::add).build(), new ErrorResponses(Clock.systemUTC(), () -> "corr"));
        assertThat(send(failingHandler, "PUT", NAMEPLATE, json(TestSubmodels.nameplate(), Submodel.class)).status())
                .isEqualTo(500);
        assertThat(events).isEmpty();
    }

    @Test
    void aFailingListenerChangesNothingAndTheOthersAreStillCalled() {
        AasChangeListener failing = event -> {
            throw new IllegalStateException("listener down");
        };
        var later = new CopyOnWriteArrayList<AasChangeEvent>();
        var endpoint = AasEndpoint.builder("/api/{tenant}").shells(shells).submodels(submodels)
                .changeListeners(failing, events::add).build();
        try (var handler = AasEndpointHandler.of(endpoint, List.of(failing, later::add))) {
            var response = send(handler, "POST", "/shells", json(TestShells.shell("urn:test:aas:9", "Nine"),
                    AssetAdministrationShell.class));
            assertThat(response.status()).isEqualTo(201);
            assertThat(shells.store).containsKey("urn:test:aas:9");
        }
        assertThat(events).hasSize(1);
        assertThat(later).singleElement().extracting(AasChangeEvent::type).isEqualTo(Type.SHELL_CREATED);
    }

    @Test
    void eventsCheckTheirIds() {
        var ctx = RequestContext.of(ApiVersion.V3_1);
        assertThatThrownBy(() -> AasChangeEvent.builder(Type.SHELL_CREATED, endpoint, ctx).build())
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("shell id");
        assertThatThrownBy(() -> AasChangeEvent.builder(Type.SUBMODEL_DELETED, endpoint, ctx).build())
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("submodel id");
        assertThatThrownBy(() -> AasChangeEvent.builder(Type.SHELL_DELETED, endpoint, ctx).shellId("a")
                .submodelId("b").build()).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> AasChangeEvent.builder(Type.SUBMODEL_REFERENCE_ADDED, endpoint, ctx).shellId("a")
                .build()).isInstanceOf(IllegalStateException.class);
        var event = AasChangeEvent.builder(Type.SUBMODEL_UPDATED, endpoint, ctx).submodelId("sm").build();
        assertThat(event).isEqualTo(AasChangeEvent.builder(Type.SUBMODEL_UPDATED, endpoint, ctx).submodelId("sm")
                .build()).hasSameHashCodeAs(AasChangeEvent.builder(Type.SUBMODEL_UPDATED, endpoint, ctx)
                .submodelId("sm").build());
        assertThat(event.shellId()).isEmpty();
        assertThat(event.toString()).contains("SUBMODEL_UPDATED", "submodelId=sm").doesNotContain("shellId");
        assertThat(endpoint.changeListeners()).hasSize(1);
    }
}
