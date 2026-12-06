package org.eclipse.slm.aas.server.spring;

import tools.jackson.databind.JsonNode;
import org.eclipse.slm.aas.core.id.IdEncoder;
import org.eclipse.slm.aas.core.json.AasJson;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.ArrayList;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Every element type of the fixture and the lenient submodel over HTTP, in all representations, with the modifiers
 * {@code extent} and {@code level}.
 */
@SpringBootTest(classes = TestApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class SubmodelElementTypesHttpTest {

    private static final String FIXTURE = IdEncoder.encode(FixtureProvider.FIXTURE_ID);
    private static final String LENIENT = IdEncoder.encode(PagedProvider.LENIENT_ID);

    @LocalServerPort
    int port;

    private final HttpClient http = HttpClient.newHttpClient();

    private HttpResponse<byte[]> send(String path) throws Exception {
        return http.send(HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/multi" + path)).GET()
                .build(), HttpResponse.BodyHandlers.ofByteArray());
    }

    private JsonNode json(String path) throws Exception {
        var response = send(path);
        assertThat(response.statusCode()).as(path).isEqualTo(200);
        return AasJson.mapper().readTree(response.body());
    }

    private static String element(String idShortPath) {
        return "/submodels/" + FIXTURE + "/submodel-elements/" + idShortPath;
    }

    @Test
    void blobValueFollowsTheExtent() throws Exception {
        var without = json(element("Image"));
        assertThat(without.has("value")).isFalse();
        assertThat(without.get("contentType").asString()).isEqualTo("image/png");
        assertThat(json(element("Image") + "?extent=withoutBlobValue").has("value")).isFalse();
        assertThat(json(element("Image") + "?extent=withBlobValue").get("value").asString()).isEqualTo("cG5n");

        assertThat(json(element("Image/$value")).has("value")).isFalse();
        assertThat(json(element("Image/$value")).get("contentType").asString()).isEqualTo("image/png");
        assertThat(json(element("Image/$value?extent=withBlobValue")).get("value").asString()).isEqualTo("cG5n");

        var submodel = json("/submodels/" + FIXTURE + "?extent=withBlobValue");
        assertThat(submodel.toString()).contains("cG5n").contains("b2s=");
        assertThat(json("/submodels/" + FIXTURE).toString()).doesNotContain("cG5n").doesNotContain("b2s=");
        assertThat(json("/submodels/" + FIXTURE + "/$value?extent=withBlobValue").get("Image").get("value").asString())
                .isEqualTo("cG5n");
    }

    @Test
    void readsTheStructureOfEveryElementType() throws Exception {
        var operation = json(element("Reset"));
        assertThat(operation.get("modelType").asString()).isEqualTo("Operation");
        assertThat(operation.get("inputVariables").get(0).get("value").get("idShort").asString()).isEqualTo("Force");
        assertThat(operation.get("outputVariables").get(0).get("value").get("idShort").asString()).isEqualTo("Report");
        assertThat(json(element("Weld")).get("modelType").asString()).isEqualTo("Capability");
        assertThat(json(element("Link")).get("first").get("keys").get(1).get("value").asString())
                .isEqualTo("Temperature");
        var annotated = json(element("Annotated"));
        assertThat(annotated.get("annotations")).hasSize(2);
        assertThat(json(element("Annotated/$value")).get("annotations")).hasSize(2);
        assertThat(json(element("Alarm")).get("state").asString()).isEqualTo("on");
        assertThat(json(element("Alarm/$value")).get("observed").get("keys")).hasSize(2);
        assertThat(json(element("Device")).get("statements")).hasSize(1);
        assertThat(json(element("Device/$value")).get("statements")).hasSize(1);
        assertThat(json(element("Rows%5B1%5D.Cell")).get("value").asString())
                .isEqualTo("r1");
        assertThat(json(element("Rows/$value"))).hasSize(2);
        assertThat(json(element("Rows")).get("value")).hasSize(2);
    }

    @ParameterizedTest
    @ValueSource(strings = {"Reset", "Weld"})
    void operationsAndCapabilitiesHaveNoValueOnlyRepresentation(String idShort) throws Exception {
        var response = send(element(idShort + "/$value"));
        assertThat(response.statusCode()).isEqualTo(400);
        assertThat(AasJson.mapper().readTree(response.body()).get("messages").get(0).get("text").asString())
                .contains("no ValueOnly representation");
    }

    @ParameterizedTest
    @CsvSource({"Nameplate,Address", "Device,Status", "Annotated,Note", "Rows,", "Reset,"})
    void levelCoreCutsTheChildrenOfEveryContainerType(String idShort, String child) throws Exception {
        var core = json(element(idShort) + "?level=core");
        var deep = json(element(idShort) + "?level=deep");
        assertThat(core.get("idShort").asString()).isEqualTo(idShort);
        assertThat(deep.toString()).hasSizeGreaterThanOrEqualTo(core.toString().length());
        var children = switch (idShort) {
            case "Nameplate" -> core.get("value");
            case "Device" -> core.get("statements");
            case "Annotated" -> core.get("annotations");
            case "Rows" -> core.get("value");
            default -> null;
        };
        if (children != null) {
            assertThat(children).isNotEmpty();
            // the direct children are kept, their own children are not
            children.forEach(c -> assertThat(c.has("value") && c.get("value").isArray()
                    && "SubmodelElementCollection".equals(c.path("modelType").asString())).as(c.toString()).isFalse());
        }
        if ("Nameplate".equals(idShort)) {
            assertThat(core.get("value").toString()).contains(child).doesNotContain("Berlin");
            assertThat(deep.toString()).contains("Berlin");
        }
        var value = json(element(idShort.equals("Reset") ? "Nameplate" : idShort) + "/$value?level=core");
        assertThat(value).isNotNull();
        assertThat(json(element(idShort.equals("Reset") ? "Nameplate" : idShort) + "/$path?level=core")).isNotEmpty();
    }

    @Test
    void levelCoreOfTheSubmodelAndItsElementListAgree() throws Exception {
        var submodel = json("/submodels/" + FIXTURE + "?level=core").get("submodelElements");
        var list = json("/submodels/" + FIXTURE + "/submodel-elements?level=core").get("result");
        assertThat(list).isEqualTo(submodel);
        var path = json("/submodels/" + FIXTURE + "/$path?level=core");
        var listPath = json("/submodels/" + FIXTURE + "/submodel-elements/$path?level=core").get("result");
        var names = new ArrayList<String>();
        path.forEach(n -> names.add(n.asString()));
        assertThat(names).hasSize(17).noneMatch(n -> n.contains("."));
        assertThat(listPath).isEqualTo(path);
    }

    @Test
    void readsIdShortsThatTheSpecificationDoesNotAllow() throws Exception {
        assertThat(json("/submodels/" + LENIENT + "/submodel-elements/3abc").get("value").asString())
                .isEqualTo("digit");
        assertThat(json("/submodels/" + LENIENT + "/submodel-elements/Name%20With%20Space/$value").asString())
                .isEqualTo("space");
        assertThat(json("/submodels/" + LENIENT + "/submodel-elements/Group%201.Child%201").get("value").asString())
                .isEqualTo("child");
        var paths = new ArrayList<String>();
        json("/submodels/" + LENIENT + "/$path").forEach(n -> paths.add(n.asString()));
        assertThat(paths).containsExactly("3abc", "Name With Space", "Group 1", "Group 1.Child 1");
        assertThat(json("/submodels/" + LENIENT + "/submodel-elements").get("result")).hasSize(3);
        assertThat(send("/submodels/" + LENIENT + "/submodel-elements/a%5B0").statusCode()).isEqualTo(400);
    }

    @Test
    void servesBlobAttachmentsAndNotYetFileAttachments() throws Exception {
        var blob = send(element("Image/attachment"));
        assertThat(blob.statusCode()).isEqualTo(200);
        assertThat(blob.headers().firstValue("Content-Type")).hasValueSatisfying(v -> assertThat(v).contains("image/png"));
        assertThat(new String(blob.body())).isEqualTo("png");
        assertThat(send(element("Manual/attachment")).statusCode()).isEqualTo(501);
        assertThat(send(element("Temperature/attachment")).statusCode()).isEqualTo(405);
    }
}
