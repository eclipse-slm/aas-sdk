package org.eclipse.slm.aas.server.core.handler;

import org.eclipse.digitaltwin.aas4j.v3.model.ConceptDescription;
import org.eclipse.slm.aas.core.id.IdEncoder;
import org.eclipse.slm.aas.core.json.AasJson;
import org.eclipse.slm.aas.server.core.endpoint.AasEndpoint;
import org.eclipse.slm.aas.server.core.http.AasRequest;
import org.eclipse.slm.aas.server.core.http.AasResponse;
import org.eclipse.slm.aas.server.core.internal.error.ErrorResponses;
import org.eclipse.slm.aas.server.core.testing.MemoryProviders;
import org.eclipse.slm.aas.server.core.testing.TestProviders;
import org.eclipse.slm.aas.server.core.testing.TestShells;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Clock;

import static org.assertj.core.api.Assertions.assertThat;

class ConceptDescriptionWritesHandlerTest {

    private final MemoryProviders.ConceptDescriptions writable = new MemoryProviders.ConceptDescriptions("urn:test:",
            TestShells.conceptDescription("urn:test:cd:1", "Temperature", null));
    private final AasEndpointHandler handler = new AasEndpointHandler(AasEndpoint.builder("/api")
            .conceptDescriptions(writable, new TestProviders.FixedConceptDescriptions(
                    TestShells.conceptDescription("urn:ro:cd:1", "ReadOnly", null))).build(),
            new ErrorResponses(Clock.systemUTC(), () -> "corr"));

    private AasResponse send(String method, String path, ConceptDescription body) {
        byte[] bytes;
        try {
            bytes = body == null ? new byte[0] : AasJson.mapper().writerFor(ConceptDescription.class)
                    .writeValueAsBytes(body);
        } catch (Exception e) {
            throw new AssertionError(e);
        }
        return handler.handle(AasRequest.builder().method(method).baseUrl(URI.create("http://h"))
                .rawPath("/api/concept-descriptions" + path).body(() -> new ByteArrayInputStream(bytes)).build());
    }

    private static String id(String id) {
        return "/" + IdEncoder.encode(id);
    }

    @Test
    void postsPutsAndDeletesConceptDescriptions() {
        var created = send("POST", "", TestShells.conceptDescription("urn:test:cd:2", "Pressure", null));
        assertThat(created.status()).isEqualTo(201);
        assertThat(created.header("Location")).contains("http://h/api/concept-descriptions" + id("urn:test:cd:2"));
        assertThat(new String(created.bodyBytes(), StandardCharsets.UTF_8)).contains("\"idShort\":\"Pressure\"");
        assertThat(send("POST", "", TestShells.conceptDescription("urn:test:cd:1", "T", null)).status())
                .isEqualTo(409);
        assertThat(send("POST", "", TestShells.conceptDescription("urn:x:cd", "X", null)).status()).isEqualTo(400);
        assertThat(send("POST", "", TestShells.conceptDescription("urn:test:cd:3", "3x", null)).status())
                .isEqualTo(400);

        assertThat(send("PUT", id("urn:test:cd:1"), TestShells.conceptDescription("urn:test:cd:1", "Renamed", null))
                .status()).isEqualTo(204);
        assertThat(writable.store.get("urn:test:cd:1").getIdShort()).isEqualTo("Renamed");
        assertThat(send("PUT", id("urn:test:cd:1"), TestShells.conceptDescription("urn:test:cd:2", "X", null))
                .status()).isEqualTo(400);
        assertThat(send("PUT", id("urn:test:cd:4"), TestShells.conceptDescription("urn:test:cd:4", "New", null))
                .status()).isEqualTo(201);
        assertThat(send("PUT", id("urn:ro:cd:1"), TestShells.conceptDescription("urn:ro:cd:1", "R", null))
                .status()).isEqualTo(501);

        assertThat(send("DELETE", id("urn:test:cd:2"), null).status()).isEqualTo(204);
        assertThat(send("DELETE", id("urn:test:cd:2"), null).status()).isEqualTo(404);
        assertThat(send("DELETE", id("urn:ro:cd:1"), null).status()).isEqualTo(501);
        assertThat(send("DELETE", id("urn:nobody"), null).status()).isEqualTo(404);
    }
}
