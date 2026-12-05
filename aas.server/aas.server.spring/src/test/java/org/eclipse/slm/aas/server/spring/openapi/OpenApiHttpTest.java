package org.eclipse.slm.aas.server.spring.openapi;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.eclipse.slm.aas.server.spring.TestApplication;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The springdoc groups of the {@link TestApplication}'s endpoints over HTTP: one per endpoint, with the served paths
 * only, and the application's own documentation unchanged.
 */
@SpringBootTest(classes = TestApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class OpenApiHttpTest {

    private static final ObjectMapper JSON = new ObjectMapper();

    @LocalServerPort
    int port;

    private HttpResponse<String> get(String path) throws Exception {
        return HttpClient.newHttpClient().send(HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .GET().build(), HttpResponse.BodyHandlers.ofString());
    }

    private JsonNode document(String group) throws Exception {
        var response = get("/v3/api-docs/" + group);
        assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
        return JSON.readTree(response.body());
    }

    private static List<String> paths(JsonNode document) {
        var paths = new ArrayList<String>();
        document.get("paths").fieldNames().forEachRemaining(paths::add);
        return paths;
    }

    @Test
    void servesOneGroupPerEndpointWithItsPathsOnly() throws Exception {
        var v32 = document("aas-v32");

        assertThat(v32.get("info").get("version").asText()).isEqualTo("3.2");
        assertThat(paths(v32)).contains("/v32/description", "/v32/shells/{aasIdentifier}", "/v32/aas",
                "/v32/submodels/{submodelIdentifier}/submodel-elements/{idShortPath}/$value",
                "/v32/concept-descriptions/{cdIdentifier}");
        assertThat(paths(v32)).allMatch(path -> path.startsWith("/v32/")).doesNotContain("/v32/health");
        var getSubmodel = v32.get("paths").get("/v32/submodels/{submodelIdentifier}").get("get");
        assertThat(getSubmodel.get("responses").get("200").get("content").get("application/json").get("schema")
                .get("$ref").asText()).isEqualTo("#/components/schemas/Submodel");
        assertThat(v32.get("paths").get("/v32/submodels").has("post")).isFalse();
        assertThat(v32.get("components").get("schemas").get("GetSubmodelsResult").get("properties")
                .has("paging_metadata")).isTrue();
        assertThat(v32.get("components").get("schemas").get("Submodel").get("type").toString()).contains("object");
    }

    @Test
    void documentsBasePathVariablesAndTheCapabilitiesOfWritableEndpoints() throws Exception {
        var w30 = document("aas-w30-tenant");

        var post = w30.get("paths").get("/w30/{tenant}/submodels").get("post");
        assertThat(post).isNotNull();
        assertThat(post.get("parameters").get(0).get("name").asText()).isEqualTo("tenant");
        assertThat(post.get("parameters").get(0).get("in").asText()).isEqualTo("path");
        assertThat(post.get("responses").has("201")).isTrue();
        assertThat(paths(w30)).contains("/w30/{tenant}/submodels/{submodelIdentifier}/submodel-elements/"
                + "{idShortPath}/invoke-async");
    }

    @Test
    void anAasServiceEndpointHasNoShellRepository() throws Exception {
        var resources = document("aas-resources-resourceId");

        assertThat(paths(resources)).contains("/resources/{resourceId}/aas", "/resources/{resourceId}/submodels")
                .noneMatch(path -> path.contains("/shells"));
    }

    @Test
    void keepsTheApplicationsOwnDocumentation() throws Exception {
        var response = get("/v3/api-docs");

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(paths(JSON.readTree(response.body()))).contains("/v32/health");
    }
}
