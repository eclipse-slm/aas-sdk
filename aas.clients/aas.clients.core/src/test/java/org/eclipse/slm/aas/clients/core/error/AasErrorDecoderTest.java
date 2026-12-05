package org.eclipse.slm.aas.clients.core.error;

import org.eclipse.slm.aas.core.error.Message;
import org.eclipse.slm.aas.core.json.AasJson;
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
    void mapsARedirectThatWasNotFollowedWithItsLocation() {
        var exception = decoder.decode("Api#call()", response(302,
                java.util.Map.of("Location", "https://elsewhere.example/x"), null));

        assertThat(exception).isInstanceOfSatisfying(RedirectException.class, e -> {
            assertThat(e.getStatus()).isEqualTo(302);
            assertThat(e.getLocation()).hasValue("https://elsewhere.example/x");
        });
        assertThat(((RedirectException) decoder.decode("Api#call()", response(307, null))).getLocation()).isEmpty();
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

    @Test
    void decodesBodyWithResponseCharset() {
        var body = "{\"messages\":[{\"text\":\"äöü\"}]}";

        var exception = (AasClientException) decoder.decode("Api#call()",
                response(400, java.util.Map.of("Content-Type", "application/json; charset=ISO-8859-1"), body,
                        java.nio.charset.StandardCharsets.ISO_8859_1));

        assertThat(exception.getResponseBody()).isEqualTo(body);
        assertThat(exception.getMessages()).singleElement().satisfies(m -> assertThat(m.text()).isEqualTo("äöü"));
    }

    @Test
    void truncatesOversizedBody() {
        var body = "a".repeat(AasErrorDecoder.MAX_BODY_BYTES + 100);

        var exception = (AasClientException) decoder.decode("Api#call()", response(500, body));

        assertThat(exception.getResponseBody())
                .startsWith("a".repeat(AasErrorDecoder.MAX_BODY_BYTES))
                .endsWith("…[truncated]")
                .hasSize(AasErrorDecoder.MAX_BODY_BYTES + "…[truncated]".length());
    }

    @Test
    void keepsBodyAtExactLimit() {
        var body = "a".repeat(AasErrorDecoder.MAX_BODY_BYTES);

        var exception = (AasClientException) decoder.decode("Api#call()", response(500, body));

        assertThat(exception.getResponseBody()).isEqualTo(body);
    }

    @Test
    void fallsBackToBodyWhenMessageTextsAreNull() {
        var body = "{\"messages\":[{\"code\":\"500\"}]}";

        var exception = (AasClientException) decoder.decode("Api#call()", response(500, body));

        assertThat(exception.getMessages()).hasSize(1);
        assertThat(exception.getMessage()).contains(body);
    }

    @Test
    void toleratesUnparseableJson() {
        var exception = (AasClientException) decoder.decode("Api#call()", response(400, "{\"messages\": [oops"));

        assertThat(exception.getMessages()).isEmpty();
        assertThat(exception.getResponseBody()).isEqualTo("{\"messages\": [oops");
    }

    @Test
    void parsesBareMessageArrayOfBasyxDiscovery() {
        var body = """
                [{"code":404,"messageType":"Error","correlationId":"AssetLinkDoesNotExistException-404",
                "text":"Asset link for shell Id urn:x:1 does not exist","timestamp":"2026-12-03T22:24:14.853Z"}]
                """;

        var exception = (AasClientException) decoder.decode("Api#call()", response(404, body));

        assertThat(exception).isExactlyInstanceOf(NotFoundException.class);
        assertThat(exception.getMessages()).singleElement().satisfies(m -> {
            assertThat(m.code()).isEqualTo("404");
            assertThat(m.messageType()).isEqualTo("Error");
            assertThat(m.correlationId()).isEqualTo("AssetLinkDoesNotExistException-404");
            assertThat(m.text()).isEqualTo("Asset link for shell Id urn:x:1 does not exist");
        });
        assertThat(exception.getMessage()).contains("Asset link for shell Id urn:x:1 does not exist");
    }

    @Test
    void skipsNullEntriesOfBareMessageArray() {
        assertThat(decoder.parseMessages("[null,{\"text\":\"t\"}]")).extracting(Message::text).containsExactly("t");
    }

    @Test
    void dropsMessagesWithoutAnyField() {
        assertThat(decoder.parseMessages("[{\"foo\":1}]")).isEmpty();
        assertThat(decoder.parseMessages("{\"messages\":[{},{\"text\":\"t\"}]}")).extracting(Message::text)
                .containsExactly("t");
    }

    @Test
    void ignoresJsonThatIsNeitherResultNorMessageArray() {
        assertThat(decoder.parseMessages("\"just a string\"")).isEmpty();
        assertThat(decoder.parseMessages("null")).isEmpty();
        assertThat(decoder.parseMessages("[1,2]")).isEmpty();
        assertThat(decoder.parseMessages("[]")).isEmpty();
    }

    @Test
    void mapsMethodNotAllowedToGenericException() {
        var exception = decoder.decode("Api#call()", response(405, null));

        assertThat(exception).isExactlyInstanceOf(AasClientException.class);
        assertThat(((AasClientException) exception).getStatus()).isEqualTo(405);
    }

    @Test
    void exceptionWithMessagesIsSerializable() throws Exception {
        var source = (AasClientException) decoder.decode("Api#call()", response(404,
                "{\"messages\":[{\"code\":\"404\",\"text\":\"nope\"}]}"));

        var bytes = new java.io.ByteArrayOutputStream();
        try (var out = new java.io.ObjectOutputStream(bytes)) {
            out.writeObject(source);
        }
        try (var in = new java.io.ObjectInputStream(new java.io.ByteArrayInputStream(bytes.toByteArray()))) {
            var copy = (AasClientException) in.readObject();
            assertThat(copy.getStatus()).isEqualTo(404);
            assertThat(copy.getMessages()).isEqualTo(source.getMessages());
        }
    }
}
