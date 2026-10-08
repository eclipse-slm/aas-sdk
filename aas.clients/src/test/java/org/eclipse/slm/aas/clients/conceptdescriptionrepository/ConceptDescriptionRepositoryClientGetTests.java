package org.eclipse.slm.aas.clients.conceptdescriptionrepository;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

class ConceptDescriptionRepositoryClientGetTests {

    private static final String CONCEPT_ID = "https://example.com/cd/spindle-override";

    private HttpServer server;
    private final AtomicReference<String> requestedPath = new AtomicReference<>();

    @BeforeEach
    void startServer() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        var encodedId = Base64.getUrlEncoder().withoutPadding().encodeToString(CONCEPT_ID.getBytes(StandardCharsets.UTF_8));
        server.createContext("/", exchange -> {
            requestedPath.set(exchange.getRequestURI().getRawPath());
            var found = exchange.getRequestURI().getRawPath().equals("/concept-descriptions/" + encodedId);
            var body = found
                    ? """
                      {"id":"%s","modelType":"ConceptDescription","embeddedDataSpecifications":[{
                        "dataSpecificationContent":{"modelType":"DataSpecificationIec61360",
                          "preferredName":[{"language":"en","text":"Spindle override"}],"unit":"%%"}}]}
                      """.formatted(CONCEPT_ID)
                    : "{}";
            var bytes = body.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(found ? 200 : 404, bytes.length);
            exchange.getResponseBody().write(bytes);
            exchange.close();
        });
        server.start();
    }

    @AfterEach
    void stopServer() {
        server.stop(0);
    }

    private ConceptDescriptionRepositoryClient client() {
        return new ConceptDescriptionRepositoryClient("http://127.0.0.1:" + server.getAddress().getPort());
    }

    @Test
    void getConceptDescriptionReadsTheConceptByItsBase64UrlEncodedId() {
        var conceptDescription = client().getConceptDescription(CONCEPT_ID);

        assertThat(conceptDescription).isPresent();
        assertThat(conceptDescription.get().getId()).isEqualTo(CONCEPT_ID);
        assertThat(requestedPath.get()).startsWith("/concept-descriptions/");
    }

    @Test
    void getConceptDescriptionReturnsEmptyWhenTheConceptDoesNotExist() {
        assertThat(client().getConceptDescription("https://example.com/cd/unknown")).isEmpty();
    }

    @Test
    void getConceptDescriptionReturnsEmptyWhenTheRepositoryIsNotReachable() {
        server.stop(0);

        assertThat(client().getConceptDescription(CONCEPT_ID)).isEmpty();
    }
}
