package org.eclipse.slm.aas.server.spring;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import org.eclipse.slm.aas.clients.submodelrepository.SubmodelRepositoryClient;
import org.eclipse.slm.aas.core.id.IdEncoder;
import org.eclipse.slm.aas.core.json.AasJson;
import org.eclipse.slm.aas.core.version.ApiVersion;
import org.eclipse.slm.aas.testcontainers.AasEnvironmentTestContainer;
import org.junit.jupiter.api.BeforeAll;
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
 */
@Testcontainers
@SpringBootTest(classes = TestApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class BasyxComparisonTest {

    @Container
    static final AasEnvironmentTestContainer BASYX = AasEnvironmentTestContainer.builder().build();

    private static final String FIXTURE = IdEncoder.encode(FixtureProvider.COMPARABLE_ID);

    @LocalServerPort
    int port;

    private final HttpClient http = HttpClient.newHttpClient();

    @BeforeAll
    static void uploadFixture() {
        SubmodelRepositoryClient.builder(BASYX.getExternalUrl()).apiVersion(ApiVersion.V3_0).allowAllOperations()
                .build().postSubmodel(FixtureProvider.comparable());
    }

    private JsonNode get(String baseUrl, String path) throws Exception {
        var response = http.send(HttpRequest.newBuilder(URI.create(baseUrl + path)).GET().build(),
                HttpResponse.BodyHandlers.ofByteArray());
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

    static JsonNode normalise(JsonNode node, boolean valueOnly, String path) {
        return normalise(node, valueOnly, path.endsWith("/submodel-elements"), false);
    }

    private static JsonNode normalise(JsonNode node, boolean valueOnly, boolean sortResult, boolean sortThis) {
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
                copy.set(entry.getKey(), normalise(value, valueOnly, false,
                        sortResult && entry.getKey().equals("result")));
            });
            return copy;
        }
        if (node.isArray()) {
            var items = new ArrayList<JsonNode>();
            node.forEach(item -> items.add(normalise(item, valueOnly, false, false)));
            if (sortThis) {
                items.sort(Comparator.comparing(item -> item.get("idShort").asText()));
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
