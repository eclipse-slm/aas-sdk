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
 * implement alike. Not compared, because BaSyx m15 answers 404 or ignores the modifier: {@code $reference},
 * {@code $path}, element {@code $metadata}, the representations of the element list, and {@code level=core}.
 * Normalised: object key order, ValueOnly scalars as text (BaSyx writes every value as a string), empty
 * {@code specificAssetIds} (BaSyx adds them to Entity values), and element lists ordered by idShort (BaSyx sorts).
 */
@Testcontainers
@SpringBootTest(classes = TestApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class BasyxComparisonTest {

    @Container
    static final AasEnvironmentTestContainer BASYX = AasEnvironmentTestContainer.builder().build();

    private static final String FIXTURE = IdEncoder.encode(FixtureProvider.FIXTURE_ID);

    @LocalServerPort
    int port;

    private final HttpClient http = HttpClient.newHttpClient();

    @BeforeAll
    static void uploadFixture() {
        SubmodelRepositoryClient.builder(BASYX.getExternalUrl()).apiVersion(ApiVersion.V3_0).allowAllOperations()
                .build().postSubmodel(FixtureProvider.fixture());
    }

    private JsonNode get(String baseUrl, String path) throws Exception {
        var response = http.send(HttpRequest.newBuilder(URI.create(baseUrl + path)).GET().build(),
                HttpResponse.BodyHandlers.ofByteArray());
        assertThat(response.statusCode()).as(baseUrl + path).isEqualTo(200);
        return AasJson.mapper().readTree(response.body());
    }

    private void assertSameAsBasyx(String path, boolean valueOnly) throws Exception {
        var ours = normalise(get("http://localhost:" + port + "/v30/tenant-1", path), valueOnly);
        var basyx = normalise(get(BASYX.getExternalUrl(), path), valueOnly);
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
            "Nameplate.Address.City", "Readings", "Readings%5B1%5D", "Device"})
    void elementsAndTheirValuesMatch(String path) throws Exception {
        assertSameAsBasyx("/submodels/" + FIXTURE + "/submodel-elements/" + path, false);
        assertSameAsBasyx("/submodels/" + FIXTURE + "/submodel-elements/" + path + "/$value", true);
    }

    static JsonNode normalise(JsonNode node, boolean valueOnly) {
        if (node.isObject()) {
            var copy = JsonNodeFactory.instance.objectNode();
            node.properties().forEach(entry -> {
                var value = entry.getValue();
                if (entry.getKey().equals("specificAssetIds") && value.isArray() && value.isEmpty()) {
                    return;
                }
                if (entry.getKey().equals("paging_metadata")) {
                    return;
                }
                copy.set(entry.getKey(), normalise(value, valueOnly));
            });
            return copy;
        }
        if (node.isArray()) {
            var items = new ArrayList<JsonNode>();
            node.forEach(item -> items.add(normalise(item, valueOnly)));
            if (items.stream().allMatch(item -> item.isObject() && item.has("idShort") && item.has("modelType"))) {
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
