package org.eclipse.slm.aas.server.core.handler;

import org.eclipse.digitaltwin.aas4j.v3.model.Blob;
import org.eclipse.slm.aas.core.id.IdEncoder;
import org.eclipse.slm.aas.server.core.endpoint.AasEndpoint;
import org.eclipse.slm.aas.server.core.http.AasRequest;
import org.eclipse.slm.aas.server.core.http.AasResponse;
import org.eclipse.slm.aas.server.core.http.FormPart;
import org.eclipse.slm.aas.server.core.internal.error.ErrorResponses;
import org.eclipse.slm.aas.server.core.provider.IdShortPath;
import org.eclipse.slm.aas.server.core.provider.SubmodelProvider;
import org.eclipse.slm.aas.server.core.testing.MemoryProviders;
import org.eclipse.slm.aas.server.core.testing.TestProviders;
import org.eclipse.slm.aas.server.core.testing.TestSubmodels;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class AttachmentHandlerTest {

    private static final String BASE = "/api/t1/submodels/" + IdEncoder.encode("urn:test:sm:attachments")
            + "/submodel-elements/";

    private static AasEndpointHandler handler(SubmodelProvider provider) {
        var endpoint = AasEndpoint.builder("/api/{tenant}").submodels(provider).build();
        return new AasEndpointHandler(endpoint, new ErrorResponses(Clock.systemUTC(), () -> "corr"));
    }

    private static AasResponse upload(AasEndpointHandler handler, String path, String content) {
        return handler.handle(AasRequest.builder().method("PUT").rawPath(BASE + path)
                .formParts(List.of(FormPart.of("fileName", null, null, "doc.pdf".getBytes(StandardCharsets.UTF_8)),
                        FormPart.of("file", "x.bin", "application/pdf", content.getBytes(StandardCharsets.UTF_8))))
                .build());
    }

    @Test
    void filesGoToTheAttachmentProvider() {
        var provider = new MemoryProviders.Attachments("urn:test:", TestSubmodels.attachments());
        var handler = handler(provider);
        assertThat(handler.handle(AasRequest.of("GET", BASE + "Manual/attachment")).status()).isEqualTo(404);
        assertThat(upload(handler, "Manual/attachment", "%PDF").status()).isEqualTo(204);
        assertThat(provider.files.get("urn:test:sm:attachments/Manual").fileName()).contains("doc.pdf");

        var download = handler.handle(AasRequest.of("GET", BASE + "Manual/attachment"));
        assertThat(download.status()).isEqualTo(200);
        assertThat(download.header(AasResponse.CONTENT_TYPE)).contains("application/pdf");
        assertThat(download.header("Content-Disposition")).hasValueSatisfying(v -> assertThat(v)
                .contains("filename=\"doc.pdf\""));
        assertThat(new String(download.bodyBytes(), StandardCharsets.UTF_8)).isEqualTo("%PDF");

        assertThat(handler.handle(AasRequest.of("DELETE", BASE + "Manual/attachment")).status()).isEqualTo(200);
        assertThat(handler.handle(AasRequest.of("DELETE", BASE + "Manual/attachment")).status()).isEqualTo(404);
        assertThat(upload(handler, "Temperature/attachment", "x").status()).isEqualTo(405);
        assertThat(upload(handler, "Missing/attachment", "x").status()).isEqualTo(404);
        assertThat(handler.handle(AasRequest.builder().method("PUT").rawPath(BASE + "Manual/attachment")
                .header("Content-Type", "application/json").build()).status()).isEqualTo(400);
    }

    @Test
    void blobsAreWrittenThroughTheWritableSubmodelProvider() {
        var provider = new MemoryProviders.Submodels("urn:test:", TestSubmodels.attachments());
        var handler = handler(provider);
        assertThat(upload(handler, "Empty/attachment", "new").status()).isEqualTo(204);
        var blob = (Blob) IdShortPath.parse("Empty").find(provider.store.get("urn:test:sm:attachments")).orElseThrow();
        assertThat(new String(blob.getValue(), StandardCharsets.UTF_8)).isEqualTo("new");
        assertThat(blob.getContentType()).isEqualTo("application/pdf");
        assertThat(handler.handle(AasRequest.of("DELETE", BASE + "Image/attachment")).status()).isEqualTo(200);
        assertThat(handler.handle(AasRequest.of("GET", BASE + "Image/attachment")).status()).isEqualTo(404);
        assertThat(handler.handle(AasRequest.of("DELETE", BASE + "Image/attachment")).status()).isEqualTo(404);
        // the provider is writable but no AttachmentProvider: Files are 501
        assertThat(upload(handler, "Manual/attachment", "x").status()).isEqualTo(501);
        assertThat(handler.handle(AasRequest.of("GET", BASE + "Manual/attachment")).status()).isEqualTo(501);
    }

    @Test
    void readOnlyProvidersAnswer501ForAttachmentWrites() {
        var handler = handler(new TestProviders.Fixed(TestSubmodels.attachments()));
        assertThat(upload(handler, "Image/attachment", "x").status()).isEqualTo(501);
        assertThat(handler.handle(AasRequest.of("DELETE", BASE + "Image/attachment")).status()).isEqualTo(501);
    }
}
