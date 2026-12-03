package org.eclipse.slm.aas.clients.core.error;

import org.eclipse.slm.aas.clients.core.http.AasJson;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.eclipse.slm.aas.clients.core.TestResponses.response;

class AasErrorDecoderTest {

    private final AasErrorDecoder decoder = new AasErrorDecoder(AasJson.mapper());

    @ParameterizedTest
    @CsvSource({
            "400, org.eclipse.slm.aas.clients.core.error.BadRequestException",
            "401, org.eclipse.slm.aas.clients.core.error.UnauthorizedException",
            "403, org.eclipse.slm.aas.clients.core.error.ForbiddenException",
            "404, org.eclipse.slm.aas.clients.core.error.NotFoundException",
            "409, org.eclipse.slm.aas.clients.core.error.ConflictException",
            "501, org.eclipse.slm.aas.clients.core.error.NotImplementedException",
            "500, org.eclipse.slm.aas.clients.core.error.ServerErrorException",
            "503, org.eclipse.slm.aas.clients.core.error.ServerErrorException",
            "418, org.eclipse.slm.aas.clients.core.error.AasClientException"
    })
    void mapsStatusToExceptionType(int status, String expectedType) throws Exception {
        var exception = decoder.decode("Api#call()", response(status, null));

        assertThat(exception).isExactlyInstanceOf(Class.forName(expectedType));
        assertThat(((AasClientException) exception).getStatus()).isEqualTo(status);
    }

    @Test
    void parsesResultMessages() {
        var body = """
                {"messages":[{"code":"404","messageType":"Exception","text":"Submodel 'x' not found.",
                "timestamp":"2026-12-03T18:50:17.123Z","correlationId":"c-1"}]}
                """;

        var exception = (AasClientException) decoder.decode("Api#call()", response(404, body));

        assertThat(exception.getMessages()).singleElement().satisfies(m -> {
            assertThat(m.code()).isEqualTo("404");
            assertThat(m.messageType()).isEqualTo("Exception");
            assertThat(m.text()).isEqualTo("Submodel 'x' not found.");
            assertThat(m.correlationId()).isEqualTo("c-1");
        });
        assertThat(exception.getResponseBody()).isEqualTo(body);
        assertThat(exception.getHttpMethod()).isEqualTo("GET");
        assertThat(exception.getRequestUrl()).isEqualTo("http://localhost/test");
        assertThat(exception.getMessage()).contains("404").contains("Submodel 'x' not found.");
    }

    @Test
    void keepsNonJsonBody() {
        var exception = (AasClientException) decoder.decode("Api#call()", response(500, "<html>oops</html>"));

        assertThat(exception.getMessages()).isEmpty();
        assertThat(exception.getResponseBody()).isEqualTo("<html>oops</html>");
        assertThat(exception.getMessage()).contains("<html>oops</html>");
    }

    @Test
    void copyConstructorKeepsDetails() {
        var source = (NotFoundException) decoder.decode("Api#call()", response(404, "{\"messages\":[]}"));

        var wrapped = new NotFoundException("Descriptor 'x' not found", source);

        assertThat(wrapped.getStatus()).isEqualTo(404);
        assertThat(wrapped.getRequestUrl()).isEqualTo("http://localhost/test");
        assertThat(wrapped.getCause()).isSameAs(source);
        assertThat(wrapped.getMessage()).startsWith("Descriptor 'x' not found");
    }
}
