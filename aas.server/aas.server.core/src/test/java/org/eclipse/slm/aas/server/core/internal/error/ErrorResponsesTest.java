package org.eclipse.slm.aas.server.core.internal.error;

import org.eclipse.slm.aas.server.core.error.MethodNotAllowedException;
import org.eclipse.slm.aas.server.core.error.NotFoundException;
import org.eclipse.slm.aas.core.error.Result;
import org.eclipse.slm.aas.core.json.AasJson;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class ErrorResponsesTest {

    private final ErrorResponses errors = new ErrorResponses(
            Clock.fixed(Instant.parse("2026-12-04T10:15:30Z"), ZoneOffset.UTC), () -> "corr-1");

    @Test
    void domainErrorKeepsStatusAndMessage() throws Exception {
        var response = errors.of(new NotFoundException("Submodel 'urn:x' not found"));

        assertThat(response.status()).isEqualTo(404);
        assertThat(response.header("Content-Type")).contains("application/json");
        var result = AasJson.mapper().readValue(response.bodyBytes(), Result.class);
        assertThat(result.messages()).singleElement().satisfies(m -> {
            assertThat(m.code()).isEqualTo("404");
            assertThat(m.messageType()).isEqualTo("Error");
            assertThat(m.text()).isEqualTo("Submodel 'urn:x' not found");
            assertThat(m.correlationId()).isNull();
            assertThat(m.timestamp()).isEqualTo("2026-12-04T10:15:30Z");
        });
    }

    @Test
    void methodNotAllowedCarriesAllowHeader() {
        var response = errors.of(new MethodNotAllowedException("DELETE", List.of("GET", "POST")));

        assertThat(response.status()).isEqualTo(405);
        assertThat(response.header("Allow")).contains("GET, POST");
    }

    @Test
    void unexpectedErrorHidesInternalsAndCarriesCorrelationId() throws Exception {
        var response = errors.internalError(new IllegalStateException("database password is hunter2"));

        assertThat(response.status()).isEqualTo(500);
        var body = new String(response.bodyBytes(), java.nio.charset.StandardCharsets.UTF_8);
        assertThat(body).doesNotContain("hunter2").doesNotContain("IllegalStateException");
        var message = AasJson.mapper().readValue(body, Result.class).messages().getFirst();
        assertThat(message.messageType()).isEqualTo("Exception");
        assertThat(message.correlationId()).isEqualTo("corr-1");
        assertThat(message.text()).contains("corr-1");
    }
}
