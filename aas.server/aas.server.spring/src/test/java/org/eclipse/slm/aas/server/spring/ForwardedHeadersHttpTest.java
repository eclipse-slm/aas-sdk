package org.eclipse.slm.aas.server.spring;

import org.eclipse.slm.aas.core.id.IdEncoder;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The external base URL behind a path-rewriting proxy: with Spring Boot's {@code framework} strategy and
 * {@code use-prefix}, {@code X-Forwarded-Proto/Host/Prefix} reach {@code RequestContext.externalBaseUrl()}, seen here
 * in the {@code Location} of a created submodel.
 */
@SpringBootTest(classes = TestApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"server.request.header.forwarded.strategy=framework",
                "server.request.header.forwarded.use-prefix=true"})
class ForwardedHeadersHttpTest {

    @LocalServerPort
    int port;

    private HttpResponse<String> create(String id, boolean forwarded) throws Exception {
        var builder = HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/w32/submodels"))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString("{\"modelType\":\"Submodel\",\"id\":\"" + id + "\"}"));
        if (forwarded) {
            builder.header("X-Forwarded-Proto", "https").header("X-Forwarded-Host", "gw.example.com")
                    .header("X-Forwarded-Prefix", "/gateway/sm");
        }
        return HttpClient.newHttpClient().send(builder.build(), HttpResponse.BodyHandlers.ofString());
    }

    @Test
    void buildsUrlsWithTheForwardedSchemeHostAndPrefix() throws Exception {
        var forwarded = create("urn:test:forwarded:1", true);
        assertThat(forwarded.statusCode()).isEqualTo(201);
        assertThat(forwarded.headers().firstValue("Location")).contains(
                "https://gw.example.com/gateway/sm/w32/submodels/" + IdEncoder.encode("urn:test:forwarded:1"));

        var direct = create("urn:test:forwarded:2", false);
        assertThat(direct.headers().firstValue("Location")).contains("http://localhost:" + port + "/w32/submodels/"
                + IdEncoder.encode("urn:test:forwarded:2"));
    }
}
