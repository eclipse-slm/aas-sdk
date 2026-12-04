package org.eclipse.slm.aas.server.core.handler;

import com.fasterxml.jackson.databind.JsonNode;
import org.eclipse.digitaltwin.aas4j.v3.model.AssetAdministrationShell;
import org.eclipse.digitaltwin.aas4j.v3.model.Environment;
import org.eclipse.digitaltwin.aas4j.v3.model.SpecificAssetId;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultSpecificAssetId;
import org.eclipse.slm.aas.core.id.IdEncoder;
import org.eclipse.slm.aas.core.json.AasJson;
import org.eclipse.slm.aas.core.version.ApiVersion;
import org.eclipse.slm.aas.server.core.endpoint.AasEndpoint;
import org.eclipse.slm.aas.server.core.http.AasRequest;
import org.eclipse.slm.aas.server.core.http.AasResponse;
import org.eclipse.slm.aas.server.core.internal.error.ErrorResponses;
import org.eclipse.slm.aas.server.core.testing.TestProviders;
import org.eclipse.slm.aas.server.core.testing.TestShells;
import org.eclipse.slm.aas.server.core.testing.TestSubmodels;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class ShellAndConceptDescriptionHandlerTest {

    private static final String ROBOT_ID = "urn:test:aas:robot";
    private static final String ROBOT = IdEncoder.encode(ROBOT_ID);
    private static final String NAMEPLATE = IdEncoder.encode("urn:test:sm:nameplate");
    private static final String OTHER = IdEncoder.encode("urn:test:sm:other");
    private static final String TEMPERATURE_CD = IdEncoder.encode("urn:test:cd:temperature");

    private final TestProviders.FixedShells shells = new TestProviders.FixedShells(
            TestShells.shell(ROBOT_ID, "Robot", "urn:test:sm:nameplate"),
            TestShells.shellWithThumbnail("urn:test:aas:camera", "Camera"));
    // contributes the second submodel to the robot through submodelIdsOf
    private final TestProviders.Contributing submodels = new TestProviders.Contributing(
            Map.of(ROBOT_ID, List.of("urn:test:sm:other", "urn:test:sm:nameplate")),
            TestSubmodels.nameplate(), TestSubmodels.plain("urn:test:sm:other", "Other", "urn:test:sem:other"),
            TestSubmodels.plain("urn:test:sm:foreign", "Foreign", "urn:test:sem:foreign"));
    private final TestProviders.FixedConceptDescriptions conceptDescriptions =
            new TestProviders.FixedConceptDescriptions(
                    TestShells.conceptDescription("urn:test:cd:temperature", "Temperature", "0173-1#02-AAA#001"),
                    TestShells.conceptDescription("urn:test:cd:plain", "Plain", null));
    private final AasEndpointHandler handler = handler(ApiVersion.V3_2);

    private AasEndpointHandler handler(ApiVersion version) {
        var endpoint = AasEndpoint.builder("/api/{tenant}").apiVersion(version).shells(shells).submodels(submodels)
                .conceptDescriptions(conceptDescriptions).aasService(ROBOT_ID).build();
        return new AasEndpointHandler(endpoint, new ErrorResponses(Clock.systemUTC(), () -> "corr-42"));
    }

    private AasResponse get(String pathAndQuery) {
        return handler.handle(AasRequest.of("GET", "/api/t1" + pathAndQuery));
    }

    private static JsonNode json(AasResponse response) {
        try {
            return AasJson.mapper().readTree(response.bodyBytes());
        } catch (java.io.IOException e) {
            throw new AssertionError(e);
        }
    }

    private static List<String> ids(JsonNode page) {
        var ids = new java.util.ArrayList<String>();
        page.get("result").forEach(item -> ids.add(item.get("id").asText()));
        return ids;
    }

    private static List<String> referencedIds(JsonNode references) {
        var ids = new java.util.ArrayList<String>();
        references.forEach(reference -> ids.add(reference.get("keys").get(0).get("value").asText()));
        return ids;
    }

    private static String base64(Object model) {
        try {
            return IdEncoder.encode(AasJson.mapper().writeValueAsString(model));
        } catch (java.io.IOException e) {
            throw new AssertionError(e);
        }
    }

    @Test
    void claimsTheShellAasAndConceptDescriptionRootsWhenServed() {
        assertThat(handler.matches("/api/t1/shells")).isTrue();
        assertThat(handler.matches("/api/t1/shells/" + ROBOT + "/submodels/" + NAMEPLATE + "/$value")).isTrue();
        assertThat(handler.matches("/api/t1/aas")).isTrue();
        assertThat(handler.matches("/api/t1/aas/submodel-refs")).isTrue();
        assertThat(handler.matches("/api/t1/concept-descriptions")).isTrue();
        assertThat(handler.matches("/api/t1/concept-descriptions/" + TEMPERATURE_CD)).isTrue();
    }

    @Test
    void servesAShellWithItsMergedSubmodelReferencesAndItsReference() throws Exception {
        var shell = AasJson.mapper().readValue(get("/shells/" + ROBOT).bodyBytes(), AssetAdministrationShell.class);
        assertThat(shell.getIdShort()).isEqualTo("Robot");
        assertThat(shell.getSubmodels()).hasSize(2);
        assertThat(shell.getSubmodels().get(1).getKeys().getFirst().getValue()).isEqualTo("urn:test:sm:other");

        var reference = json(get("/shells/" + ROBOT + "/$reference"));
        assertThat(reference.get("type").asText()).isEqualTo("ModelReference");
        assertThat(reference.get("keys").get(0).get("type").asText()).isEqualTo("AssetAdministrationShell");
        assertThat(reference.get("keys").get(0).get("value").asText()).isEqualTo(ROBOT_ID);

        var missing = get("/shells/" + IdEncoder.encode("urn:missing"));
        assertThat(missing.status()).isEqualTo(404);
        assertThat(json(missing).get("messages").get(0).get("text").asText())
                .isEqualTo("Asset Administration Shell 'urn:missing' not found");
    }

    @Test
    void listsShellsWithFiltersPagingAndReferences() {
        assertThat(ids(json(get("/shells")))).containsExactly("urn:test:aas:camera", ROBOT_ID);
        assertThat(ids(json(get("/shells?idShort=Robot")))).containsExactly(ROBOT_ID);
        SpecificAssetId serial = new DefaultSpecificAssetId.Builder().name("serial").value("Camera-sn").build();
        SpecificAssetId global = new DefaultSpecificAssetId.Builder().name("globalAssetId").value("urn:asset:Robot")
                .build();
        assertThat(ids(json(get("/shells?assetIds=" + base64(serial))))).containsExactly("urn:test:aas:camera");
        assertThat(ids(json(get("/shells?assetIds=" + base64(global))))).containsExactly(ROBOT_ID);
        assertThat(ids(json(get("/shells?assetIds=" + base64(List.of(serial, global)))))).isEmpty();
        assertThat(get("/shells?assetIds=" + IdEncoder.encode("{\"name\":\"serial\"}")).status()).isEqualTo(400);
        assertThat(get("/shells?assetIds=not*base64").status()).isEqualTo(400);

        var first = json(get("/shells?limit=1"));
        assertThat(ids(first)).containsExactly("urn:test:aas:camera");
        var cursor = first.get("paging_metadata").get("cursor").asText();
        assertThat(ids(json(get("/shells?limit=1&cursor=" + cursor)))).containsExactly(ROBOT_ID);
        // every listed shell carries its merged submodel references
        assertThat(json(get("/shells?idShort=Robot")).get("result").get(0).get("submodels")).hasSize(2);

        var references = json(get("/shells/$reference"));
        assertThat(referencedIds(references.get("result"))).containsExactly("urn:test:aas:camera", ROBOT_ID);
    }

    @Test
    void undecodableAssetIdsAreBadRequestsNotServerErrors() {
        for (var value : List.of(IdEncoder.encode("null"), IdEncoder.encode("[]"), IdEncoder.encode("[null]"),
                IdEncoder.encode("not json"), IdEncoder.encode("42"), "")) {
            assertThat(get("/shells?assetIds=" + value).status()).as("assetIds=" + value).isEqualTo(400);
        }
    }

    @Test
    void servesAssetInformationThumbnailAndPagedSubmodelReferences() {
        var info = json(get("/shells/" + ROBOT + "/asset-information"));
        assertThat(info.get("globalAssetId").asText()).isEqualTo("urn:asset:Robot");
        assertThat(get("/shells/" + ROBOT + "/asset-information/thumbnail").status()).isEqualTo(404);
        assertThat(get("/shells/" + IdEncoder.encode("urn:test:aas:camera") + "/asset-information/thumbnail")
                .status()).isEqualTo(501);

        var all = json(get("/shells/" + ROBOT + "/submodel-refs"));
        assertThat(referencedIds(all.get("result"))).containsExactly("urn:test:sm:nameplate", "urn:test:sm:other");
        var first = json(get("/shells/" + ROBOT + "/submodel-refs?limit=1"));
        assertThat(referencedIds(first.get("result"))).containsExactly("urn:test:sm:nameplate");
        var cursor = first.get("paging_metadata").get("cursor").asText();
        var second = json(get("/shells/" + ROBOT + "/submodel-refs?limit=1&cursor=" + cursor));
        assertThat(referencedIds(second.get("result"))).containsExactly("urn:test:sm:other");
        assertThat(second.has("paging_metadata") && second.get("paging_metadata").has("cursor")).isFalse();
        assertThat(get("/shells/" + ROBOT + "/submodel-refs?cursor=" + IdEncoder.encode("r:9")).status())
                .isEqualTo(400);
        assertThat(get("/shells/" + ROBOT + "/submodel-refs?cursor=" + IdEncoder.encode("e:1")).status())
                .isEqualTo(400);
    }

    @Test
    void superpathsServeReferencedSubmodelsOnly() {
        var nested = get("/shells/" + ROBOT + "/submodels/" + NAMEPLATE);
        assertThat(nested.status()).isEqualTo(200);
        assertThat(json(nested).get("idShort").asText()).isEqualTo("Nameplate");
        // contributed through submodelIdsOf
        assertThat(get("/shells/" + ROBOT + "/submodels/" + OTHER + "/$metadata").status()).isEqualTo(200);
        assertThat(get("/shells/" + ROBOT + "/submodels/" + NAMEPLATE + "/submodel-elements/Temperature/$value")
                .status()).isEqualTo(200);
        assertThat(get("/shells/" + ROBOT + "/submodels/" + IdEncoder.encode("urn:test:sm:foreign")).status())
                .isEqualTo(404);
        assertThat(get("/shells/" + IdEncoder.encode("urn:missing") + "/submodels/" + NAMEPLATE).status())
                .isEqualTo(404);
        // modifiers are checked before the shell, and date is no superpath parameter
        assertThat(get("/shells/" + IdEncoder.encode("urn:missing") + "/submodels/" + NAMEPLATE + "?level=bad")
                .status()).isEqualTo(400);
        assertThat(get("/shells/" + ROBOT + "/submodels/" + NAMEPLATE + "?date=2026-01-01T00:00:00Z").status())
                .isEqualTo(200);
        assertThat(get("/shells/" + ROBOT + "/submodels/" + NAMEPLATE + "/$reference").status()).isEqualTo(200);
    }

    @Test
    void theAasServiceFormServesTheConfiguredShell() {
        assertThat(json(get("/aas")).get("id").asText()).isEqualTo(ROBOT_ID);
        assertThat(json(get("/aas/$reference")).get("keys").get(0).get("value").asText()).isEqualTo(ROBOT_ID);
        assertThat(referencedIds(json(get("/aas/submodel-refs")).get("result")))
                .containsExactly("urn:test:sm:nameplate", "urn:test:sm:other");
        assertThat(get("/aas/submodels/" + OTHER).status()).isEqualTo(200);
        assertThat(get("/aas/submodels/" + IdEncoder.encode("urn:test:sm:foreign")).status()).isEqualTo(404);
        var put = handler.handle(AasRequest.of("PUT", "/api/t1/aas"));
        assertThat(put.status()).isEqualTo(501);
        var delete = handler.handle(AasRequest.of("DELETE", "/api/t1/aas"));
        assertThat(delete.status()).isEqualTo(405);
        assertThat(delete.header("Allow")).contains("GET, HEAD, PUT");
    }

    @Test
    void anAasServiceShellIdThatResolvesToNothingIsNotFound() {
        var endpoint = AasEndpoint.builder("/api/{tenant}").shells(shells)
                .aasService(ctx -> ctx.pathVariable("tenant").equals("t1") ? ROBOT_ID : null).build();
        var perTenant = new AasEndpointHandler(endpoint, new ErrorResponses(Clock.systemUTC(), () -> "c"));

        assertThat(perTenant.handle(AasRequest.of("GET", "/api/t1/aas")).status()).isEqualTo(200);
        assertThat(perTenant.handle(AasRequest.of("GET", "/api/t2/aas")).status()).isEqualTo(404);
    }

    @Test
    void shellRoutesRejectModifiersAndAnswer501Or405ForEverythingElse() {
        assertThat(get("/shells/" + ROBOT + "?level=core").status()).isEqualTo(400);
        assertThat(get("/shells?extent=withBlobValue").status()).isEqualTo(400);
        assertThat(get("/shells?createdFrom=2026-01-01T00:00:00Z").status()).isEqualTo(501);
        assertThat(handler(ApiVersion.V3_1).handle(AasRequest.of("GET", "/api/t1/shells?createdFrom=x")).status())
                .isEqualTo(200);
        assertThat(get("/shells/$recent-changes").status()).isEqualTo(501);
        assertThat(get("/shells/" + ROBOT + "/$signed").status()).isEqualTo(501);
        assertThat(handler(ApiVersion.V3_1).handle(AasRequest.of("GET", "/api/t1/shells/$recent-changes")).status())
                .isEqualTo(404);
        assertThat(handler.handle(AasRequest.of("POST", "/api/t1/shells")).status()).isEqualTo(501);
        assertThat(handler.handle(AasRequest.of("DELETE", "/api/t1/shells/" + ROBOT)).status()).isEqualTo(501);
        assertThat(handler.handle(AasRequest.of("DELETE", "/api/t1/shells/" + ROBOT + "/submodel-refs/" + NAMEPLATE))
                .status()).isEqualTo(501);
        var notAllowed = handler.handle(AasRequest.of("DELETE", "/api/t1/shells"));
        assertThat(notAllowed.status()).isEqualTo(405);
        assertThat(notAllowed.header("Allow")).contains("GET, HEAD, POST");
        assertThat(handler.handle(AasRequest.of("HEAD", "/api/t1/shells/" + ROBOT)).status()).isEqualTo(200);
    }

    @Test
    void servesAndFiltersConceptDescriptions() {
        assertThat(json(get("/concept-descriptions/" + TEMPERATURE_CD)).get("idShort").asText())
                .isEqualTo("Temperature");
        assertThat(get("/concept-descriptions/" + IdEncoder.encode("urn:missing")).status()).isEqualTo(404);
        assertThat(ids(json(get("/concept-descriptions")))).containsExactly("urn:test:cd:plain",
                "urn:test:cd:temperature");
        assertThat(ids(json(get("/concept-descriptions?idShort=Plain")))).containsExactly("urn:test:cd:plain");
        assertThat(ids(json(get("/concept-descriptions?isCaseOf="
                + base64(TestShells.globalReference("0173-1#02-AAA#001")))))).containsExactly("urn:test:cd:temperature");
        assertThat(ids(json(get("/concept-descriptions?dataSpecificationRef="
                + base64(TestShells.globalReference(TestShells.IEC61360)))))).containsExactly("urn:test:cd:temperature");
        assertThat(get("/concept-descriptions?isCaseOf=" + IdEncoder.encode("{}")).status()).isEqualTo(400);
        assertThat(get("/concept-descriptions?level=core").status()).isEqualTo(400);
        assertThat(get("/concept-descriptions?updatedFrom=2026-01-01T00:00:00Z").status()).isEqualTo(501);
        var first = json(get("/concept-descriptions?limit=1"));
        var cursor = first.get("paging_metadata").get("cursor").asText();
        assertThat(ids(json(get("/concept-descriptions?limit=1&cursor=" + cursor))))
                .containsExactly("urn:test:cd:temperature");
        assertThat(get("/concept-descriptions/$recent-changes").status()).isEqualTo(501);
        assertThat(handler.handle(AasRequest.of("PUT", "/api/t1/concept-descriptions/" + TEMPERATURE_CD)).status())
                .isEqualTo(501);
    }

    @Test
    void descriptionAnnouncesShellAndServiceProfiles() {
        assertThat(json(get("/description")).get("profiles")).extracting(JsonNode::asText).containsExactly(
                "https://admin-shell.io/aas/API/3/2/AssetAdministrationShellRepositoryServiceSpecification/SSP-002",
                "https://admin-shell.io/aas/API/3/2/AssetAdministrationShellServiceSpecification/SSP-002",
                "https://admin-shell.io/aas/API/3/2/SubmodelRepositoryServiceSpecification/SSP-002");
    }

    @Test
    void serializationIncludesShellsAndConceptDescriptions() throws Exception {
        var everything = AasJson.mapper().readValue(get("/serialization").bodyBytes(), Environment.class);
        assertThat(everything.getAssetAdministrationShells()).extracting(AssetAdministrationShell::getId)
                .containsExactly("urn:test:aas:camera", ROBOT_ID);
        assertThat(everything.getAssetAdministrationShells().get(1).getSubmodels()).hasSize(2);
        assertThat(everything.getSubmodels()).hasSize(3);
        assertThat(everything.getConceptDescriptions()).hasSize(2);

        var robotOnly = AasJson.mapper().readValue(get("/serialization?aasIds=" + ROBOT
                + "&includeConceptDescriptions=false").bodyBytes(), Environment.class);
        assertThat(robotOnly.getAssetAdministrationShells()).extracting(AssetAdministrationShell::getId)
                .containsExactly(ROBOT_ID);
        assertThat(robotOnly.getSubmodels()).isEmpty();
        assertThat(robotOnly.getConceptDescriptions()).isEmpty();

        var both = AasJson.mapper().readValue(get("/serialization?aasIds=" + ROBOT + "&submodelIds=" + OTHER)
                .bodyBytes(), Environment.class);
        assertThat(both.getSubmodels()).extracting(s -> s.getId()).containsExactly("urn:test:sm:other");
        assertThat(both.getConceptDescriptions()).hasSize(2);
        assertThat(get("/serialization?aasIds=" + IdEncoder.encode("urn:missing")).status()).isEqualTo(404);
    }
}
