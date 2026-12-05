package org.eclipse.slm.aas.server.core.internal.handler;

import org.eclipse.digitaltwin.aas4j.v3.model.Submodel;
import org.eclipse.slm.aas.server.core.error.BadRequestException;
import org.eclipse.slm.aas.server.core.http.AasRequest;
import org.eclipse.slm.aas.server.core.http.FormPart;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class RequestBodiesTest {

    private static AasRequest request(String contentType, String body) {
        var bytes = body.getBytes(StandardCharsets.UTF_8);
        var builder = AasRequest.builder().method("PUT").rawPath("/x").body(() -> new ByteArrayInputStream(bytes));
        return contentType == null ? builder.build() : builder.header("Content-Type", contentType).build();
    }

    @Test
    void readsAasJsonAndRejectsEmptyOrInvalidBodies() {
        var submodel = RequestBodies.json(request(null, "{\"modelType\":\"Submodel\",\"id\":\"urn:x\"}"),
                Submodel.class, "Submodel");
        assertThat(submodel.getId()).isEqualTo("urn:x");
        assertThatThrownBy(() -> RequestBodies.json(request(null, " "), Submodel.class, "Submodel"))
                .isInstanceOf(BadRequestException.class).hasMessageContaining("must contain a Submodel");
        assertThatThrownBy(() -> RequestBodies.json(request(null, "{\"id\":"), Submodel.class, "Submodel"))
                .isInstanceOf(BadRequestException.class).hasMessageContaining("not a valid Submodel");
        assertThatThrownBy(() -> RequestBodies.json(request(null, "null"), Submodel.class, "Submodel"))
                .isInstanceOf(BadRequestException.class);
        assertThat(RequestBodies.valueOnly(request(null, "{\"a\":5}")).toJson()).isEqualTo("{\"a\":5}");
        assertThatThrownBy(() -> RequestBodies.valueOnly(request(null, "{")))
                .isInstanceOf(BadRequestException.class);
    }

    @Test
    void parsesMultipartUploadsOfV30AndV32() {
        var v30 = "--b1\r\nContent-Disposition: form-data; name=\"fileName\"\r\n\r\nmanual.pdf\r\n"
                + "--b1\r\nContent-Disposition: form-data; name=\"file\"; filename=\"x.bin\"\r\n"
                + "Content-Type: application/pdf\r\n\r\n%PDF\r\n--b1--\r\n";
        var attachment = RequestBodies.file(request("multipart/form-data; boundary=b1", v30));
        assertThat(attachment.fileName()).contains("manual.pdf");
        assertThat(attachment.contentType()).isEqualTo("application/pdf");
        assertThat(new String(attachment.content(), StandardCharsets.UTF_8)).isEqualTo("%PDF");

        var v32 = "--q\r\nContent-Disposition: form-data; name=\"file\"; filename=\"a.png\"; "
                + "filename*=UTF-8''%C3%A4.png\r\n\r\n\r\n--q--";
        var named = RequestBodies.file(request("multipart/form-data; boundary=\"q\"", v32));
        assertThat(named.fileName()).contains("ä.png");
        assertThat(named.contentType()).isEqualTo("application/octet-stream");
        assertThat(named.size()).isZero();
    }

    @Test
    void prefersPartsParsedByTheAdapterAndRejectsMalformedForms() {
        var parsed = AasRequest.builder().method("PUT").rawPath("/x")
                .formParts(List.of(FormPart.of("file", "t.png", "image/png", new byte[] {1, 2}))).build();
        assertThat(RequestBodies.file(parsed).fileName()).contains("t.png");

        assertThatThrownBy(() -> RequestBodies.file(request("application/json", "{}")))
                .isInstanceOf(BadRequestException.class).hasMessageContaining("multipart/form-data");
        assertThatThrownBy(() -> RequestBodies.file(request("multipart/form-data", "x")))
                .isInstanceOf(BadRequestException.class).hasMessageContaining("boundary");
        assertThatThrownBy(() -> RequestBodies.file(request("multipart/form-data; boundary=b",
                "--b\r\nContent-Disposition: form-data; name=\"other\"\r\n\r\nx\r\n--b--")))
                .isInstanceOf(BadRequestException.class).hasMessageContaining("'file'");
        assertThatThrownBy(() -> RequestBodies.file(request("multipart/form-data; boundary=b", "--b\r\nx")))
                .isInstanceOf(BadRequestException.class).hasMessageContaining("Malformed");
    }

    private static java.util.Optional<String> uploadedName(String fileNamePart, String fileName) {
        var parts = new java.util.ArrayList<FormPart>();
        if (fileNamePart != null) {
            parts.add(FormPart.of("fileName", null, null, fileNamePart.getBytes(StandardCharsets.UTF_8)));
        }
        parts.add(FormPart.of("file", fileName, "image/png", new byte[] {1}));
        return RequestBodies.file(AasRequest.builder().method("PUT").rawPath("/x").formParts(parts).build())
                .fileName();
    }

    @Test
    void uploadedFileNamesAreSanitized() {
        assertThat(uploadedName("../../etc/passwd", null)).contains("passwd");
        assertThat(uploadedName(null, "C:\\Users\\me\\photo.png")).contains("photo.png");
        assertThat(uploadedName("a\u0000b\r\n.pdf", null)).contains("ab.pdf");
        assertThat(uploadedName("..", "fallback.png")).contains("fallback.png");
        assertThat(uploadedName("dir/.", null)).isEmpty();
        assertThat(uploadedName(null, "/")).isEmpty();
        assertThat(uploadedName(null, "ok name.png")).contains("ok name.png");
    }
}
