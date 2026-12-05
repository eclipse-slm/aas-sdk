package org.eclipse.slm.aas.server.core.handler;

import org.eclipse.digitaltwin.aas4j.v3.model.AssetAdministrationShell;
import org.eclipse.digitaltwin.aas4j.v3.model.AssetInformation;
import org.eclipse.digitaltwin.aas4j.v3.model.Reference;
import org.eclipse.slm.aas.core.id.IdEncoder;
import org.eclipse.slm.aas.core.json.AasJson;
import org.eclipse.slm.aas.core.version.ApiVersion;
import org.eclipse.slm.aas.server.core.endpoint.AasEndpoint;
import org.eclipse.slm.aas.server.core.http.AasRequest;
import org.eclipse.slm.aas.server.core.http.AasResponse;
import org.eclipse.slm.aas.server.core.http.FormPart;
import org.eclipse.slm.aas.server.core.internal.error.ErrorResponses;
import org.eclipse.slm.aas.server.core.internal.model.References;
import org.eclipse.slm.aas.server.core.testing.MemoryProviders;
import org.eclipse.slm.aas.server.core.testing.TestProviders;
import org.eclipse.slm.aas.server.core.testing.TestShells;
import org.eclipse.slm.aas.server.core.testing.TestSubmodels;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class ShellWritesHandlerTest {

    private static final String ROBOT_ID = "urn:test:aas:1";
    private static final String ROBOT = "/shells/" + IdEncoder.encode(ROBOT_ID);
    private static final String NAMEPLATE_ID = "urn:test:sm:nameplate";

    private final MemoryProviders.Shells shells = new MemoryProviders.Shells("urn:test:aas:",
            TestShells.shell(ROBOT_ID, "Robot", NAMEPLATE_ID));
    private final MemoryProviders.Submodels submodels = new MemoryProviders.Submodels("urn:test:sm:",
            TestSubmodels.nameplate());
    private final TestProviders.Contributing contributing = new TestProviders.Contributing(
            Map.of(ROBOT_ID, List.of("urn:c:sm:1")), TestSubmodels.plain("urn:c:sm:1", "Contributed", null));
    private final TestProviders.FixedShells readOnlyShells = new TestProviders.FixedShells(
            TestShells.shellWithThumbnail("urn:ro:aas:1", "ReadOnly"));

    private AasEndpointHandler handler(ApiVersion version) {
        var endpoint = AasEndpoint.builder("/api").apiVersion(version).shells(shells, readOnlyShells)
                .submodels(submodels, contributing).aasService(ctx -> ROBOT_ID).build();
        return new AasEndpointHandler(endpoint, new ErrorResponses(Clock.systemUTC(), () -> "corr"));
    }

    private AasResponse send(String method, String path, String body) {
        return send(handler(ApiVersion.V3_2), method, path, body);
    }

    private static AasResponse send(AasEndpointHandler handler, String method, String path, String body) {
        var bytes = body == null ? new byte[0] : body.getBytes(StandardCharsets.UTF_8);
        return handler.handle(AasRequest.builder().method(method).baseUrl(URI.create("http://h"))
                .rawPath("/api" + path).body(() -> new ByteArrayInputStream(bytes)).build());
    }

    private static String json(Object model, Class<?> type) {
        try {
            return AasJson.mapper().writerFor(type).writeValueAsString(model);
        } catch (Exception e) {
            throw new AssertionError(e);
        }
    }

    /** A PUT that creates answers 201 only where the YAML of the version defines it, otherwise 204. */
    @Test
    void createdByPutIs201OnlyWhereTheVersionDefinesIt() {
        var nameplate = json(TestSubmodels.nameplate(), org.eclipse.digitaltwin.aas4j.v3.model.Submodel.class);
        var encoded = IdEncoder.encode(NAMEPLATE_ID);
        for (var version : List.of(ApiVersion.V3_0, ApiVersion.V3_1, ApiVersion.V3_2)) {
            var handler = handler(version);
            var expected = version == ApiVersion.V3_0 ? 204 : 201;
            submodels.store.remove(NAMEPLATE_ID);
            assertThat(send(handler, "PUT", "/submodels/" + encoded, nameplate).status()).as("repository %s", version)
                    .isEqualTo(expected);
            submodels.store.remove(NAMEPLATE_ID);
            var superpath = send(handler, "PUT", ROBOT + "/submodels/" + encoded, nameplate);
            assertThat(superpath.status()).as("superpath %s", version).isEqualTo(expected);
            if (expected == 201) {
                assertThat(superpath.header("Location")).contains("http://h/api" + ROBOT + "/submodels/" + encoded);
            }
            submodels.store.remove(NAMEPLATE_ID);
            assertThat(send(handler, "PUT", "/aas/submodels/" + encoded, nameplate).status()).as("aas %s", version)
                    .isEqualTo(204);
            assertThat(submodels.store).containsKey(NAMEPLATE_ID);

            var robot = shells.store.remove(ROBOT_ID);
            assertThat(send(handler, "PUT", "/aas", json(robot, AssetAdministrationShell.class)).status())
                    .as("/aas %s", version).isEqualTo(204);
            shells.store.remove(ROBOT_ID);
            assertThat(send(handler, "PUT", ROBOT, json(robot, AssetAdministrationShell.class)).status())
                    .as("/shells %s", version).isEqualTo(expected);
        }
    }

    @Test
    void putShellDropsReferencesThatSubmodelProvidersContribute() {
        // what a client sends back after GET /shells/{id}: the merged references, including the contributed one
        var body = TestShells.shell(ROBOT_ID, "Robot", NAMEPLATE_ID, "urn:c:sm:1", "urn:test:sm:new");
        assertThat(send("PUT", ROBOT, json(body, AssetAdministrationShell.class)).status()).isEqualTo(204);
        assertThat(shells.store.get(ROBOT_ID).getSubmodels()).extracting(r -> References.submodelIdOf(r)
                .orElseThrow()).containsExactly(NAMEPLATE_ID, "urn:test:sm:new");

        // a reference the shell stores itself stays, even if a submodel provider contributes the same id
        shells.store.put(ROBOT_ID, TestShells.shell(ROBOT_ID, "Robot", "urn:c:sm:1"));
        assertThat(send("PUT", ROBOT, json(body, AssetAdministrationShell.class)).status()).isEqualTo(204);
        assertThat(shells.store.get(ROBOT_ID).getSubmodels()).extracting(r -> References.submodelIdOf(r)
                .orElseThrow()).containsExactly(NAMEPLATE_ID, "urn:c:sm:1", "urn:test:sm:new");
    }

    @Test
    void postsPutsAndDeletesShells() {
        var created = send("POST", "/shells", json(TestShells.shell("urn:test:aas:2", "Second"),
                AssetAdministrationShell.class));
        assertThat(created.status()).isEqualTo(201);
        assertThat(created.header("Location")).contains("http://h/api/shells/" + IdEncoder.encode("urn:test:aas:2"));
        assertThat(send("POST", "/shells", json(TestShells.shell(ROBOT_ID, "Robot"), AssetAdministrationShell.class))
                .status()).isEqualTo(409);
        assertThat(send("POST", "/shells", json(TestShells.shell("urn:x:1", "X"), AssetAdministrationShell.class))
                .status()).isEqualTo(400);
        assertThat(send("POST", "/shells", json(TestShells.shell("urn:ro:aas:1", "R"), AssetAdministrationShell.class))
                .status()).isEqualTo(501);

        var renamed = TestShells.shell(ROBOT_ID, "Renamed", NAMEPLATE_ID);
        assertThat(send("PUT", ROBOT, json(renamed, AssetAdministrationShell.class)).status()).isEqualTo(204);
        assertThat(shells.store.get(ROBOT_ID).getIdShort()).isEqualTo("Renamed");
        assertThat(send("PUT", ROBOT, json(TestShells.shell("urn:test:aas:2", "X"), AssetAdministrationShell.class))
                .status()).isEqualTo(400);
        assertThat(send("PUT", "/aas", json(TestShells.shell(ROBOT_ID, "Service", NAMEPLATE_ID),
                AssetAdministrationShell.class)).status()).isEqualTo(204);
        assertThat(shells.store.get(ROBOT_ID).getIdShort()).isEqualTo("Service");
        var put3 = send("PUT", "/shells/" + IdEncoder.encode("urn:test:aas:3"),
                json(TestShells.shell("urn:test:aas:3", "Third"), AssetAdministrationShell.class));
        assertThat(put3.status()).isEqualTo(201);
        assertThat(send(handler(ApiVersion.V3_0), "PUT", "/shells/" + IdEncoder.encode("urn:test:aas:4"),
                json(TestShells.shell("urn:test:aas:4", "Fourth"), AssetAdministrationShell.class)).status())
                .isEqualTo(204);

        assertThat(send("DELETE", "/shells/" + IdEncoder.encode("urn:test:aas:2"), null).status()).isEqualTo(204);
        assertThat(send("DELETE", "/shells/" + IdEncoder.encode("urn:test:aas:2"), null).status()).isEqualTo(404);
        assertThat(send("DELETE", "/shells/" + IdEncoder.encode("urn:ro:aas:1"), null).status()).isEqualTo(501);
        assertThat(send("DELETE", "/aas", null).status()).isEqualTo(405);
    }

    @Test
    void putsAssetInformationAndThumbnails() {
        var info = TestShells.shell(ROBOT_ID, "Robot").getAssetInformation();
        info.setGlobalAssetId("urn:asset:changed");
        assertThat(send("PUT", ROBOT + "/asset-information", json(info, AssetInformation.class)).status())
                .isEqualTo(204);
        assertThat(shells.store.get(ROBOT_ID).getAssetInformation().getGlobalAssetId())
                .isEqualTo("urn:asset:changed");

        var handler = handler(ApiVersion.V3_2);
        assertThat(send(handler, "GET", "/aas/asset-information/thumbnail", null).status()).isEqualTo(404);
        var upload = handler.handle(AasRequest.builder().method("PUT").rawPath("/api/aas/asset-information/thumbnail")
                .formParts(List.of(FormPart.of("file", "robot.png", "image/png", new byte[] {1, 2, 3}))).build());
        assertThat(upload.status()).isEqualTo(204);
        var download = send(handler, "GET", ROBOT + "/asset-information/thumbnail", null);
        assertThat(download.status()).isEqualTo(200);
        assertThat(download.header(AasResponse.CONTENT_TYPE)).contains("image/png");
        assertThat(download.bodyBytes()).containsExactly(1, 2, 3);
        assertThat(send(handler, "DELETE", ROBOT + "/asset-information/thumbnail", null).status()).isEqualTo(200);
        assertThat(send(handler, "DELETE", ROBOT + "/asset-information/thumbnail", null).status()).isEqualTo(404);

        var readOnly = "/shells/" + IdEncoder.encode("urn:ro:aas:1") + "/asset-information/thumbnail";
        assertThat(send(handler, "GET", readOnly, null).status()).isEqualTo(501);
        assertThat(send(handler, "DELETE", readOnly, null).status()).isEqualTo(501);
    }

    @Test
    void aFailingReferenceRemovalAfterTheSubmodelDeletionIsAnsweredAndLeavesTheSubmodelDeleted() {
        var failing = new MemoryProviders.Shells("urn:test:aas:", TestShells.shell(ROBOT_ID, "Robot", NAMEPLATE_ID)) {
            @Override
            public boolean deleteSubmodelReference(String shellId, String submodelId,
                                                   org.eclipse.slm.aas.server.core.provider.RequestContext ctx) {
                throw new IllegalStateException("store down");
            }
        };
        var endpoint = AasEndpoint.builder("/api").shells(failing).submodels(submodels).build();
        var handler = new AasEndpointHandler(endpoint, new ErrorResponses(Clock.systemUTC(), () -> "corr"));
        assertThat(send(handler, "DELETE", ROBOT + "/submodels/" + IdEncoder.encode(NAMEPLATE_ID), null).status())
                .isEqualTo(500);
        assertThat(submodels.store).doesNotContainKey(NAMEPLATE_ID);
        assertThat(failing.store.get(ROBOT_ID).getSubmodels()).hasSize(1);
    }

    @Test
    void addsAndDeletesOwnSubmodelReferencesOnly() {
        var reference = json(References.ofSubmodel("urn:test:sm:other"), Reference.class);
        var added = send("POST", ROBOT + "/submodel-refs", reference);
        assertThat(added.status()).isEqualTo(201);
        assertThat(added.header("Location")).contains("http://h/api" + ROBOT + "/submodels/"
                + IdEncoder.encode("urn:test:sm:other"));
        assertThat(send("POST", ROBOT + "/submodel-refs", reference).status()).isEqualTo(409);
        assertThat(send("POST", "/aas/submodel-refs", json(References.ofSubmodel("urn:c:sm:1"), Reference.class))
                .status()).isEqualTo(409);
        assertThat(send("POST", ROBOT + "/submodel-refs", json(References.ofShell("urn:x"), Reference.class))
                .status()).isEqualTo(400);

        var other = "/submodel-refs/" + IdEncoder.encode("urn:test:sm:other");
        assertThat(send("DELETE", ROBOT + other, null).status()).isEqualTo(204);
        assertThat(send("DELETE", ROBOT + other, null).status()).isEqualTo(404);
        assertThat(send("DELETE", "/aas/submodel-refs/" + IdEncoder.encode("urn:c:sm:1"), null).status())
                .isEqualTo(409);
    }

    @Test
    void deletingASubmodelBelowTheShellDeletesItsOwnReferenceToo() {
        assertThat(send("DELETE", ROBOT + "/submodels/" + IdEncoder.encode("urn:test:sm:missing"), null).status())
                .isEqualTo(404);
        assertThat(send("DELETE", "/aas/submodels/" + IdEncoder.encode("urn:c:sm:1"), null).status())
                .isEqualTo(501);
        assertThat(send("DELETE", ROBOT + "/submodels/" + IdEncoder.encode(NAMEPLATE_ID), null).status())
                .isEqualTo(204);
        assertThat(submodels.store).doesNotContainKey(NAMEPLATE_ID);
        assertThat(shells.store.get(ROBOT_ID).getSubmodels()).isEmpty();
    }
}
