package org.eclipse.slm.aas.clients.conceptdescriptionrepository;

import com.sun.net.httpserver.HttpsConfigurator;
import com.sun.net.httpserver.HttpsServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;
import java.io.InputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import java.time.Duration;
import java.util.Base64;

import static org.assertj.core.api.Assertions.assertThat;

/** A repository behind a self-signed certificate (wrong host name) is read only when validation is disabled. */
class ConceptDescriptionRepositoryClientTlsTests {

    private static final String CONCEPT_ID = "https://example.com/cd/spindle-override";

    private HttpsServer server;

    @BeforeEach
    void startHttpsServer() throws Exception {
        var keyStore = KeyStore.getInstance("PKCS12");
        try (InputStream in = getClass().getResourceAsStream("/self-signed-test.p12")) {
            keyStore.load(in, "changeit".toCharArray());
        }
        var keyManagers = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
        keyManagers.init(keyStore, "changeit".toCharArray());
        var sslContext = SSLContext.getInstance("TLS");
        sslContext.init(keyManagers.getKeyManagers(), null, null);

        server = HttpsServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.setHttpsConfigurator(new HttpsConfigurator(sslContext));
        var encodedId = Base64.getUrlEncoder().withoutPadding().encodeToString(CONCEPT_ID.getBytes(StandardCharsets.UTF_8));
        server.createContext("/", exchange -> {
            var found = exchange.getRequestURI().getRawPath().equals("/concept-descriptions/" + encodedId);
            var body = found
                    ? "{\"id\":\"%s\",\"modelType\":\"ConceptDescription\"}".formatted(CONCEPT_ID)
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

    private String url() {
        return "https://127.0.0.1:" + server.getAddress().getPort();
    }

    @Test
    void selfSignedCertificateIsRejectedByDefault() {
        var client = new ConceptDescriptionRepositoryClient(url(), Duration.ofSeconds(2), Duration.ofSeconds(5));

        assertThat(client.getConceptDescription(CONCEPT_ID)).isEmpty();
    }

    @Test
    void selfSignedCertificateIsAcceptedWhenValidationIsDisabled() {
        var client = new ConceptDescriptionRepositoryClient(url(), Duration.ofSeconds(2), Duration.ofSeconds(5), true);

        assertThat(client.getConceptDescription(CONCEPT_ID)).isPresent();
    }

    @Test
    void validationCanBeDisabledWithoutTimeouts() {
        var client = new ConceptDescriptionRepositoryClient(url(), null, null, true);

        assertThat(client.getConceptDescription(CONCEPT_ID)).isPresent();
    }
}
