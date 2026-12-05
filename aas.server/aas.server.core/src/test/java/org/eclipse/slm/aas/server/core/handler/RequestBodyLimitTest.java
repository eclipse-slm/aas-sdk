package org.eclipse.slm.aas.server.core.handler;

import com.fasterxml.jackson.databind.JsonNode;
import org.eclipse.digitaltwin.aas4j.v3.model.Submodel;
import org.eclipse.slm.aas.core.id.IdEncoder;
import org.eclipse.slm.aas.core.json.AasJson;
import org.eclipse.slm.aas.server.core.endpoint.AasEndpoint;
import org.eclipse.slm.aas.server.core.error.PayloadTooLargeException;
import org.eclipse.slm.aas.server.core.http.AasRequest;
import org.eclipse.slm.aas.server.core.http.AasResponse;
import org.eclipse.slm.aas.server.core.http.FormPart;
import org.eclipse.slm.aas.server.core.internal.error.ErrorResponses;
import org.eclipse.slm.aas.server.core.testing.MemoryProviders;
import org.eclipse.slm.aas.server.core.testing.TestSubmodels;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** {@code AasEndpoint.Builder.maxRequestBodySize}: larger bodies are answered 413 in the AAS error format. */
class RequestBodyLimitTest {

    private static final String SUBMODEL = "/api/submodels/" + IdEncoder.encode("urn:test:sm:attachments");
    private static final String ATTACHMENT = SUBMODEL + "/submodel-elements/Manual/attachment";

    private final MemoryProviders.Attachments provider = new MemoryProviders.Attachments("urn:test:",
            TestSubmodels.attachments());

    private AasEndpointHandler handler(long limit) {
        var endpoint = AasEndpoint.builder("/api").submodels(provider).maxRequestBodySize(limit).build();
        return new AasEndpointHandler(endpoint, new ErrorResponses(Clock.systemUTC(), () -> "corr"));
    }

    private static String submodelJson() {
        try {
            return AasJson.mapper().writerFor(Submodel.class).writeValueAsString(TestSubmodels.attachments());
        } catch (Exception e) {
            throw new AssertionError(e);
        }
    }

    private static AasRequest.Builder put(String path, byte[] body) {
        return AasRequest.builder().method("PUT").rawPath(path).body(() -> new ByteArrayInputStream(body));
    }

    private static void assertPayloadTooLarge(AasResponse response) throws Exception {
        assertThat(response.status()).isEqualTo(413);
        JsonNode message = AasJson.mapper().readTree(response.bodyBytes()).get("messages").get(0);
        assertThat(message.get("code").asText()).isEqualTo("413");
        assertThat(message.get("text").asText()).contains("exceeds");
    }

    @Test
    void theDefaultLimitIs16MiBAndTheLimitMustBePositive() {
        assertThat(AasEndpoint.builder("/api").submodels(provider).build().maxRequestBodySize())
                .isEqualTo(16L * 1024 * 1024);
        assertThatThrownBy(() -> AasEndpoint.builder("/api").maxRequestBodySize(0))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void jsonBodiesOverTheLimitAre413() throws Exception {
        var body = submodelJson().getBytes(StandardCharsets.UTF_8);
        assertThat(handler(body.length).handle(put(SUBMODEL, body).build()).status()).isEqualTo(204);
        assertPayloadTooLarge(handler(body.length - 1).handle(put(SUBMODEL, body).build()));
        // a Content-Length over the limit is refused before the body is read
        var opened = new AtomicInteger();
        assertPayloadTooLarge(handler(100).handle(AasRequest.builder().method("PUT").rawPath(SUBMODEL)
                .header("Content-Length", "101").body(() -> {
                    opened.incrementAndGet();
                    return InputStream.nullInputStream();
                }).build()));
        assertThat(opened).hasValue(0);
    }

    @Test
    void uploadsOverTheLimitAre413WhetherTheCoreOrTheAdapterParsedThem() throws Exception {
        var raw = ("--b\r\nContent-Disposition: form-data; name=\"file\"; filename=\"m.pdf\"\r\n"
                + "Content-Type: application/pdf\r\n\r\n" + "x".repeat(200) + "\r\n--b--\r\n")
                .getBytes(StandardCharsets.UTF_8);
        assertPayloadTooLarge(handler(100).handle(put(ATTACHMENT, raw)
                .header("Content-Type", "multipart/form-data; boundary=b").build()));
        assertThat(handler(1000).handle(put(ATTACHMENT, raw)
                .header("Content-Type", "multipart/form-data; boundary=b").build()).status()).isEqualTo(204);

        var parts = List.of(FormPart.of("file", "m.pdf", "application/pdf", new byte[200]));
        assertPayloadTooLarge(handler(100).handle(AasRequest.builder().method("PUT").rawPath(ATTACHMENT)
                .formParts(parts).build()));
        assertPayloadTooLarge(handler(1000).handle(AasRequest.builder().method("PUT").rawPath(ATTACHMENT)
                .formPartsSupplier(() -> {
                    throw new PayloadTooLargeException("The multipart body exceeds the limit of the adapter");
                }).build()));
    }

    @Test
    void lazyFormPartsAreOnlyReadForUploads() {
        var calls = new AtomicInteger();
        var request = AasRequest.builder().method("PUT").rawPath(ATTACHMENT).formPartsSupplier(() -> {
            calls.incrementAndGet();
            return List.of(FormPart.of("file", "m.pdf", "application/pdf", new byte[] {1}));
        });
        assertThat(handler(1000).handle(request.rawPath(SUBMODEL + "/submodel-elements/Missing/attachment").build())
                .status()).isEqualTo(404);
        assertThat(calls).hasValue(0);
        var upload = request.rawPath(ATTACHMENT).build();
        assertThat(handler(1000).handle(upload).status()).isEqualTo(204);
        assertThat(upload.formParts()).isPresent();
        assertThat(calls).hasValue(1);
    }
}
