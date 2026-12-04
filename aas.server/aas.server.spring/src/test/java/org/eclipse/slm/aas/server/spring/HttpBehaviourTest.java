package org.eclipse.slm.aas.server.spring;

import com.fasterxml.jackson.databind.JsonNode;
import org.eclipse.slm.aas.core.id.IdEncoder;
import org.eclipse.slm.aas.core.json.AasJson;
import org.eclipse.slm.aas.core.version.ApiVersion;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** Status codes, error bodies, coexistence and caller propagation over real HTTP. */
@SpringBootTest(classes = TestApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class HttpBehaviourTest {

    private static final String FIXTURE = IdEncoder.encode(FixtureProvider.FIXTURE_ID);

    @LocalServerPort
    int port;

    @Autowired
    FixtureProvider provider;

    private final HttpClient http = HttpClient.newHttpClient();

    private HttpResponse<String> send(String method, String path, String... headers) throws Exception {
        var builder = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .method(method, HttpRequest.BodyPublishers.noBody());
        if (headers.length > 0) {
            builder.headers(headers);
        }
        return http.send(builder.build(), HttpResponse.BodyHandlers.ofString());
    }

    private static JsonNode firstMessage(HttpResponse<String> response) throws Exception {
        assertThat(response.headers().firstValue("Content-Type")).hasValueSatisfying(type ->
                assertThat(type).startsWith("application/json"));
        return AasJson.mapper().readTree(response.body()).get("messages").get(0);
    }

    @Test
    void errorsAreSpecificationResults() throws Exception {
        var notFound = send("GET", "/v32/submodels/" + IdEncoder.encode("urn:missing"));
        assertThat(notFound.statusCode()).isEqualTo(404);
        assertThat(firstMessage(notFound).get("text").asText()).isEqualTo("Submodel 'urn:missing' not found");

        assertThat(send("GET", "/v32/submodels/" + FIXTURE + "/unknown").statusCode()).isEqualTo(404);
        var badLimit = send("GET", "/v32/submodels?limit=0");
        assertThat(badLimit.statusCode()).isEqualTo(400);
        assertThat(firstMessage(badLimit).get("code").asText()).isEqualTo("400");
        assertThat(send("GET", "/v32/submodels/" + FIXTURE + "/$metadata?level=core").statusCode()).isEqualTo(400);
    }

    @Test
    void writesAndLaterFeaturesAre501AndUnknownMethods405() throws Exception {
        var post = send("POST", "/v32/submodels");
        assertThat(post.statusCode()).isEqualTo(501);
        assertThat(firstMessage(post).get("text").asText()).isEqualTo("POST /submodels is not implemented by this server");
        assertThat(send("GET", "/v32/submodels/" + FIXTURE + "/submodel-elements/Manual/attachment").statusCode())
                .isEqualTo(501);
        var delete = send("DELETE", "/v32/submodels");
        assertThat(delete.statusCode()).isEqualTo(405);
        assertThat(delete.headers().firstValue("Allow")).contains("GET, HEAD, POST");
    }

    @Test
    void headIsAnsweredLikeGetWithoutBodyAndMethodsAreCheckedBeforeIds() throws Exception {
        var get = send("GET", "/v32/submodels/" + FIXTURE);
        var head = send("HEAD", "/v32/submodels/" + FIXTURE);

        assertThat(head.statusCode()).isEqualTo(200);
        assertThat(head.headers().firstValue("Content-Type")).isEqualTo(get.headers().firstValue("Content-Type"));
        assertThat(head.body()).isEmpty();
        assertThat(send("HEAD", "/v32/submodels/" + IdEncoder.encode("urn:missing")).statusCode()).isEqualTo(404);
        assertThat(send("PUT", "/v32/submodels/!!!").statusCode()).isEqualTo(501);
        assertThat(send("GET", "/v32/submodels/!!!").statusCode()).isEqualTo(400);
    }

    @Test
    void optionsPreflightIsNotAnsweredByTheCore() throws Exception {
        var preflight = send("OPTIONS", "/v32/submodels", "Origin", "http://example.org",
                "Access-Control-Request-Method", "GET");

        assertThat(preflight.statusCode()).isNotEqualTo(405);
        assertThat(preflight.body()).doesNotContain("\"messages\"");
        var plain = send("OPTIONS", "/v32/submodels");
        assertThat(plain.statusCode()).isNotEqualTo(405);
        assertThat(plain.body()).doesNotContain("\"messages\"");
    }

    @Test
    void encodedBracketsAndDollarSegmentsReachTheEndpoint() throws Exception {
        var response = send("GET", "/v32/submodels/" + FIXTURE + "/submodel-elements/Readings%5B1%5D/%24value");

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.body()).isEqualTo("2");
    }

    @Test
    void applicationRoutesBelowTheBasePathStayWithTheApplication() throws Exception {
        assertThat(send("GET", "/v32/health").body()).isEqualTo("app-health");
        assertThat(send("GET", "/multi/shells").body()).isEqualTo("app-shells");
        // an endpoint that serves shells claims the path
        assertThat(send("GET", "/v32/shells").statusCode()).isEqualTo(200);
        assertThat(send("GET", "/v32/shells").body()).startsWith("{\"paging_metadata\"");
    }

    @Test
    void providersSeeVersionPathVariablesCallerAndBaseUrl() throws Exception {
        var response = send("GET", "/v30/tenant-7/submodels/" + FIXTURE, "Authorization", "Bearer t-alice");

        assertThat(response.statusCode()).isEqualTo(200);
        var ctx = provider.lastContext.get();
        assertThat(ctx.apiVersion()).isEqualTo(ApiVersion.V3_0);
        assertThat(ctx.pathVariables()).isEqualTo(Map.of("tenant", "tenant-7"));
        assertThat(ctx.principal()).hasValueSatisfying(p -> assertThat(p.getName()).isEqualTo("alice"));
        assertThat(ctx.bearerToken()).contains("t-alice");
        assertThat(ctx.externalBaseUrl()).isEqualTo(URI.create("http://localhost:" + port));
    }

    @Test
    void anonymousCallersHaveNoPrincipalAndInvalidTokensAreRejectedBySecurity() throws Exception {
        send("GET", "/v32/submodels/" + FIXTURE);
        assertThat(provider.lastContext.get().principal()).isEmpty();
        assertThat(provider.lastContext.get().bearerToken()).isEmpty();

        assertThat(send("GET", "/v32/submodels/" + FIXTURE, "Authorization", "Bearer invalid").statusCode())
                .isEqualTo(401);
    }
}
