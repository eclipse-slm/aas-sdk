package org.eclipse.slm.aas.server.spring;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import org.eclipse.slm.aas.clients.conceptdescriptionrepository.ConceptDescriptionRepositoryClient;
import org.eclipse.slm.aas.clients.shellrepository.AasRepositoryClient;
import org.eclipse.slm.aas.clients.submodelrepository.SubmodelRepositoryClient;
import org.eclipse.slm.aas.core.id.IdEncoder;
import org.eclipse.slm.aas.core.json.AasJson;
import org.eclipse.slm.aas.core.version.ApiVersion;
import org.eclipse.slm.aas.testcontainers.AasEnvironmentTestContainer;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Compares the V3.0 endpoint with BaSyx (aas-environment, see {@code BasyxImages}) for the representations both
 * implement alike, using {@link FixtureProvider#COMPARABLE_ID}. Not compared, because BaSyx m15 answers 404 or
 * ignores the modifier: {@code $reference}, {@code $path}, element {@code $metadata}, the representations of the
 * element list, and {@code level=core}.
 *
 * <p>Normalised (all compared otherwise, including the order of collection and list elements and the presence of
 * {@code paging_metadata}): object key order; ValueOnly scalars as text (BaSyx writes every value as a string);
 * empty {@code specificAssetIds} (BaSyx adds them to Entity values); the value of a paging cursor (opaque); and the
 * order of the top-level {@code result} of {@code /submodel-elements}, which the specification leaves open and
 * BaSyx sorts by idShort.
 *
 * <p>Genuine BaSyx m15 deviations, which the comparable submodel therefore leaves out and the HTTP tests of
 * {@code SubmodelRepositoryContractTest} cover instead:
 * <ul>
 *   <li>Blob ValueOnly: BaSyx writes the decoded text ({@code "png"}), the specification the Base64 value, and only
 *       with {@code extent=withBlobValue}; BaSyx also ignores that extent.</li>
 *   <li>Operation and Capability {@code $value}: BaSyx answers 500, the specification 400.</li>
 *   <li>AnnotatedRelationshipElement ValueOnly: BaSyx names the member {@code annotation}, the specification
 *       {@code annotations}.</li>
 *   <li>BaSyx has no {@code $path} and no {@code $reference} at all (404) and does not cut {@code level=core}.</li>
 * </ul>
 *
 * <p>Shells ({@link FixtureShellProvider#comparable()}, which references the comparable submodel and gets no
 * contributed references) and concept descriptions ({@link FixtureConceptDescriptionProvider#all()}) are compared
 * for the shell, its asset information and submodel references, the filtered lists and the concept descriptions with
 * their filters. Known deviations, asserted in {@link #knownDeviationsFromBasyx()} so that a BaSyx upgrade shows
 * them:
 * <ul>
 *   <li>{@code GET /shells/{id}/$reference}: BaSyx 404, the SDK the reference (SSP-002); the list
 *       {@code GET /shells/$reference}: BaSyx 400 (it reads {@code $reference} as an id), so only the unfiltered
 *       {@code /shells} list is compared, with the {@code result} sorted by id (the order is open in the
 *       specification) and the other two shells of the V3.0 endpoint uploaded to BaSyx too, the fixture shell with
 *       the reference that the SDK's submodel provider contributes.</li>
 *   <li>Superpaths {@code /shells/{id}/submodels/{smId}}: BaSyx (aas-environment) 404, the SDK the submodel.</li>
 *   <li>{@code GET /serialization} without ids: BaSyx 400, the SDK everything (the specification makes the ids
 *       optional); BaSyx never includes concept descriptions, the SDK does unless
 *       {@code includeConceptDescriptions=false}.</li>
 *   <li>Paging: BaSyx returns a cursor with every full page, even the last; the SDK only when more follow (for
 *       {@code submodel-refs} of the comparable shell with {@code limit=1}, so that one is not compared).</li>
 * </ul>
 */
@Testcontainers
@SpringBootTest(classes = TestApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class BasyxComparisonTest {

    @Container
    static final AasEnvironmentTestContainer BASYX = AasEnvironmentTestContainer.builder().build();

    private static final String FIXTURE = IdEncoder.encode(FixtureProvider.COMPARABLE_ID);
    private static final String SHELL = IdEncoder.encode(FixtureShellProvider.COMPARABLE_SHELL_ID);

    @LocalServerPort
    int port;

    private final HttpClient http = HttpClient.newHttpClient();

    @BeforeAll
    static void uploadFixture() {
        SubmodelRepositoryClient.builder(BASYX.getExternalUrl()).apiVersion(ApiVersion.V3_0).allowAllOperations()
                .build().postSubmodel(FixtureProvider.comparable());
        var shells = AasRepositoryClient.builder(BASYX.getExternalUrl()).apiVersion(ApiVersion.V3_0)
                .allowAllOperations().build();
        shells.postShell(FixtureShellProvider.comparable());
        // the other shells of the V3.0 endpoint, for the unfiltered lists; the fixture shell with the reference that
        // the SDK's submodel provider contributes
        shells.postShell(FixtureShellProvider.thumbnailShell());
        shells.postShell(FixtureShellProvider.fixtureWithContributedReference());
        var conceptDescriptions = ConceptDescriptionRepositoryClient.builder(BASYX.getExternalUrl())
                .apiVersion(ApiVersion.V3_0).allowAllOperations().build();
        FixtureConceptDescriptionProvider.all().forEach(conceptDescriptions::postConceptDescription);
    }

    private static String base64Json(Object model) {
        try {
            return IdEncoder.encode(AasJson.mapper().writeValueAsString(model));
        } catch (java.io.IOException e) {
            throw new AssertionError(e);
        }
    }

    private int status(String baseUrl, String path) throws Exception {
        return http.send(HttpRequest.newBuilder(URI.create(baseUrl + path)).header("Accept", "application/json").GET()
                        .build(),
                HttpResponse.BodyHandlers.discarding()).statusCode();
    }

    private JsonNode get(String baseUrl, String path) throws Exception {
        // BaSyx answers /serialization without an explicit Accept with 400 or 500
        var response = http.send(HttpRequest.newBuilder(URI.create(baseUrl + path)).header("Accept",
                        "application/json").GET().build(), HttpResponse.BodyHandlers.ofByteArray());
        assertThat(response.statusCode()).as(baseUrl + path).isEqualTo(200);
        return AasJson.mapper().readTree(response.body());
    }

    private void assertSameAsBasyx(String path, boolean valueOnly) throws Exception {
        var ours = normalise(get("http://localhost:" + port + "/v30/tenant-1", path), valueOnly, path);
        var basyx = normalise(get(BASYX.getExternalUrl(), path), valueOnly, path);
        assertThat(ours).as(path).isEqualTo(basyx);
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "/$metadata", "/submodel-elements"})
    void submodelRepresentationsMatch(String suffix) throws Exception {
        assertSameAsBasyx("/submodels/" + FIXTURE + suffix, false);
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "?extent=withBlobValue", "?level=deep"})
    void submodelValueMatches(String query) throws Exception {
        assertSameAsBasyx("/submodels/" + FIXTURE + "/$value" + query, true);
    }

    @ParameterizedTest
    @ValueSource(strings = {"Temperature", "Count", "Enabled", "Name", "Limits", "Manual", "Ref", "Nameplate",
            "Nameplate.Address.City", "Readings", "Readings%5B1%5D", "Device", "Link", "Alarm", "Rows", "Rows%5B1%5D.Cell"})
    void elementsAndTheirValuesMatch(String path) throws Exception {
        assertSameAsBasyx("/submodels/" + FIXTURE + "/submodel-elements/" + path, false);
        assertSameAsBasyx("/submodels/" + FIXTURE + "/submodel-elements/" + path + "/$value", true);
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "/asset-information", "/submodel-refs"})
    void shellRepresentationsMatch(String suffix) throws Exception {
        assertSameAsBasyx("/shells/" + SHELL + suffix, false);
    }

    @Test
    void unfilteredShellListsMatch() throws Exception {
        // BaSyx lists the shells in no defined order: compared sorted by id
        assertSameAsBasyx("/shells", false);
    }

    @Test
    void filteredShellListsMatch() throws Exception {
        var serial = new org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultSpecificAssetId.Builder().name("serial")
                .value("ComparableShell-sn").build();
        var global = new org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultSpecificAssetId.Builder()
                .name("globalAssetId").value("urn:aas-sdk:test:asset:ComparableShell").build();
        assertSameAsBasyx("/shells?idShort=ComparableShell", false);
        assertSameAsBasyx("/shells?assetIds=" + base64Json(serial), false);
        assertSameAsBasyx("/shells?assetIds=" + base64Json(global), false);
    }

    @Test
    void conceptDescriptionsAndTheirFiltersMatch() throws Exception {
        for (var conceptDescription : FixtureConceptDescriptionProvider.all()) {
            assertSameAsBasyx("/concept-descriptions/" + IdEncoder.encode(conceptDescription.getId()), false);
        }
        assertSameAsBasyx("/concept-descriptions", false);
        assertSameAsBasyx("/concept-descriptions?limit=1", false);
        assertSameAsBasyx("/concept-descriptions?idShort=Temperature", false);
        assertSameAsBasyx("/concept-descriptions?isCaseOf=" + base64Json(FixtureConceptDescriptionProvider
                .globalReference(FixtureConceptDescriptionProvider.TEMPERATURE_IRDI)), false);
        assertSameAsBasyx("/concept-descriptions?dataSpecificationRef=" + base64Json(FixtureConceptDescriptionProvider
                .globalReference(FixtureConceptDescriptionProvider.IEC61360)), false);
    }

    @Test
    void knownDeviationsFromBasyx() throws Exception {
        var ours = "http://localhost:" + port + "/v30/tenant-1";
        var basyx = BASYX.getExternalUrl();
        for (var path : List.of("/shells/" + SHELL + "/$reference", "/shells/" + SHELL + "/submodels/" + FIXTURE)) {
            assertThat(status(ours, path)).as(path).isEqualTo(200);
            assertThat(status(basyx, path)).as(path).isEqualTo(404);
        }
        // BaSyx m15 reads "$reference" as a shell id (400); the SDK lists the references (SSP-002)
        assertThat(status(ours, "/shells/$reference")).isEqualTo(200);
        assertThat(status(basyx, "/shells/$reference")).isEqualTo(400);
        assertThat(status(ours, "/serialization")).isEqualTo(200);
        assertThat(status(basyx, "/serialization")).isEqualTo(400);
        var withConceptDescriptions = "/serialization?aasIds=" + SHELL + "&includeConceptDescriptions=true";
        assertThat(get(ours, withConceptDescriptions).get("conceptDescriptions")).hasSize(2);
        assertThat(get(basyx, withConceptDescriptions).path("conceptDescriptions")).isEmpty();
    }

    static JsonNode normalise(JsonNode node, boolean valueOnly, String path) {
        return normalise(node, valueOnly, resultOrder(path), false);
    }

    /** How the top-level {@code result} of a list is ordered before comparing, or {@code null} to keep the order. */
    private static Comparator<JsonNode> resultOrder(String path) {
        if (path.endsWith("/submodel-elements")) {
            return Comparator.comparing(item -> item.get("idShort").asText());
        }
        if (path.equals("/shells")) {
            return Comparator.comparing(item -> item.get("id").asText());
        }
        return null;
    }

    private static JsonNode normalise(JsonNode node, boolean valueOnly, Comparator<JsonNode> sortResult,
                                      boolean sortThis) {
        if (node.isObject()) {
            var copy = JsonNodeFactory.instance.objectNode();
            node.properties().forEach(entry -> {
                var value = entry.getValue();
                if (entry.getKey().equals("specificAssetIds") && value.isArray() && value.isEmpty()) {
                    return;
                }
                if (entry.getKey().equals("cursor") && value.isTextual()) {
                    copy.set("cursor", JsonNodeFactory.instance.textNode("<cursor>"));
                    return;
                }
                var order = entry.getKey().equals("result") ? sortResult : null;
                copy.set(entry.getKey(), normalise(value, valueOnly, order, order != null));
            });
            return copy;
        }
        if (node.isArray()) {
            var items = new ArrayList<JsonNode>();
            node.forEach(item -> items.add(normalise(item, valueOnly, null, false)));
            if (sortThis) {
                items.sort(sortResult);
            }
            ArrayNode array = JsonNodeFactory.instance.arrayNode();
            items.forEach(array::add);
            return array;
        }
        if (valueOnly && node.isValueNode() && !node.isNull()) {
            return JsonNodeFactory.instance.textNode(node.asText());
        }
        return node;
    }
}
