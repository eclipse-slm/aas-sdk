package org.eclipse.slm.aas.clients.core.http;

import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import feign.Headers;
import feign.Param;
import feign.RequestLine;
import feign.form.FormData;
import org.eclipse.slm.aas.clients.core.attachment.Attachment;
import org.eclipse.slm.aas.clients.core.error.NotFoundException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import java.nio.charset.StandardCharsets;

import static com.github.tomakehurst.wiremock.client.WireMock.*;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AttachmentCodecTest {

    @RegisterExtension
    static WireMockExtension wm = WireMockExtension.newInstance().options(wireMockConfig().dynamicPort()).build();

    interface FileApi {
        @RequestLine("PUT /files/{path}/attachment")
        @Headers("Content-Type: multipart/form-data")
        void put(@Param("path") String path, @Param("fileName") String fileName, @Param("file") FormData file);

        @RequestLine("GET /files/{path}/attachment")
        Attachment get(@Param("path") String path);
    }

    private static FileApi api() {
        return AasFeignClientFactory.create(FileApi.class,
                new AasClientConfig(wm.baseUrl(), null, false, null, null, null, null),
                FeignOptions.defaults().withEncoder(AttachmentCodec.multipartEncoder()));
    }

    @Test
    void uploadsMultipartWithFileNameAndContentType() {
        wm.stubFor(put("/files/Doc/attachment").willReturn(noContent()));
        var attachment = Attachment.of("%PDF-1.7".getBytes(StandardCharsets.US_ASCII), "application/pdf", "manual.pdf");

        api().put("Doc", AttachmentCodec.requireFileName(attachment), AttachmentCodec.toFormData(attachment));

        wm.verify(putRequestedFor(urlEqualTo("/files/Doc/attachment"))
                .withHeader("Content-Type", containing("multipart/form-data; charset=UTF-8; boundary="))
                .withRequestBodyPart(aMultipart().withName("fileName").withBody(equalTo("manual.pdf")).build())
                .withRequestBodyPart(aMultipart().withName("file")
                        .withHeader("Content-Type", equalTo("application/pdf"))
                        .withHeader("Content-Disposition", containing("filename=\"manual.pdf\""))
                        .withBody(binaryEqualTo("%PDF-1.7".getBytes(StandardCharsets.US_ASCII))).build()));
    }

    @Test
    void multipartEncoderStillWritesJsonBodies() {
        wm.stubFor(post("/json").willReturn(noContent()));

        AasFeignClientFactory.create(JsonApi.class,
                new AasClientConfig(wm.baseUrl(), null, false, null, null, null, null),
                FeignOptions.defaults().withEncoder(AttachmentCodec.multipartEncoder())).post(java.util.Map.of("a", 1));

        wm.verify(postRequestedFor(urlEqualTo("/json"))
                .withHeader("Content-Type", containing("application/json"))
                .withRequestBody(equalToJson("{\"a\":1}")));
    }

    interface JsonApi {
        @RequestLine("POST /json")
        void post(Object body);
    }

    @Test
    void uploadNeedsFileName() {
        var attachment = Attachment.of(new byte[] {1}, null, null);

        assertThatThrownBy(() -> AttachmentCodec.toFormData(attachment))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("An uploaded attachment needs a file name");
    }

    @Test
    void downloadsBodyWithContentTypeAndFileName() {
        wm.stubFor(get("/files/Doc/attachment").willReturn(aResponse().withStatus(200)
                .withHeader("Content-Type", "application/pdf")
                .withHeader("Content-Disposition", "attachment; filename=\"manual.pdf\"")
                .withBody(new byte[] {37, 80, 68, 70})));

        var attachment = api().get("Doc");

        assertThat(attachment.content()).containsExactly(37, 80, 68, 70);
        assertThat(attachment.contentType()).isEqualTo("application/pdf");
        assertThat(attachment.fileName()).contains("manual.pdf");
    }

    @Test
    void downloadPrefersTheXFileNameHeaderOfTheAasxFileServer() {
        wm.stubFor(get("/files/Pkg/attachment").willReturn(aResponse().withStatus(200)
                .withHeader("X-FileName", "../packages/motor.aasx")
                .withHeader("Content-Disposition", "attachment; filename=test.aasx")
                .withBody(new byte[] {1})));

        assertThat(api().get("Pkg").fileName()).contains("motor.aasx");
    }

    @Test
    void stripsSurroundingQuotesOfTheXFileNameHeader() {
        wm.stubFor(get("/files/Quoted/attachment").willReturn(aResponse().withStatus(200)
                .withHeader("X-FileName", " \"../packages/motor.aasx\" ")
                .withBody(new byte[] {1})));
        wm.stubFor(get("/files/Empty/attachment").willReturn(aResponse().withStatus(200)
                .withHeader("X-FileName", "\"\"")
                .withHeader("Content-Disposition", "attachment; filename=fallback.aasx")
                .withBody(new byte[] {1})));

        assertThat(api().get("Quoted").fileName()).contains("motor.aasx");
        assertThat(api().get("Empty").fileName()).contains("fallback.aasx");
    }

    @Test
    void downloadWithoutHeadersUsesDefaults() {
        wm.stubFor(get("/files/Raw/attachment").willReturn(aResponse().withStatus(200).withBody(new byte[] {9})));

        var attachment = api().get("Raw");

        assertThat(attachment.contentType()).isEqualTo("application/octet-stream");
        assertThat(attachment.fileName()).isEmpty();
    }

    @Test
    void downloadErrorsAreMapped() {
        wm.stubFor(get("/files/Missing/attachment").willReturn(notFound()));

        assertThatThrownBy(() -> api().get("Missing")).isInstanceOf(NotFoundException.class);
    }

    @Test
    void parsesContentDispositionVariants() {
        assertThat(AttachmentCodec.fileName("attachment; filename=\"a b.pdf\"")).isEqualTo("a b.pdf");
        assertThat(AttachmentCodec.fileName("attachment; filename=plain.txt")).isEqualTo("plain.txt");
        assertThat(AttachmentCodec.fileName("attachment; filename=\"q\\\"uote.txt\"")).isEqualTo("q\"uote.txt");
        assertThat(AttachmentCodec.fileName("attachment; filename=\"fallback.pdf\"; filename*=UTF-8''%E2%82%AC%20rates+1.pdf"))
                .isEqualTo("€ rates+1.pdf");
        assertThat(AttachmentCodec.fileName("inline; FILENAME=\"upper.png\"")).isEqualTo("upper.png");
        assertThat(AttachmentCodec.fileName("attachment; filename*=bogus''x; filename=\"ok.txt\"")).isEqualTo("ok.txt");
        assertThat(AttachmentCodec.fileName("attachment")).isNull();
        assertThat(AttachmentCodec.fileName(null)).isNull();
    }

    @Test
    void sanitizesServerSuppliedFileNames() {
        assertThat(AttachmentCodec.fileName("attachment; filename=\"../../etc/passwd\"")).isEqualTo("passwd");
        assertThat(AttachmentCodec.fileName("attachment; filename=\"C:\\\\temp\\\\evil.exe\"")).isEqualTo("evil.exe");
        assertThat(AttachmentCodec.fileName("attachment; filename*=UTF-8''..%2F..%2Fx.pdf")).isEqualTo("x.pdf");
        assertThat(AttachmentCodec.fileName("attachment; filename*=UTF-8''a%0D%0Ab%00c.txt")).isEqualTo("abc.txt");
        assertThat(AttachmentCodec.fileName("attachment; filename=\"dir/\"")).isNull();
        assertThat(AttachmentCodec.fileName("attachment; filename=\"..\"")).isNull();
        assertThat(AttachmentCodec.fileName("attachment; filename=\".\"")).isNull();
        assertThat(AttachmentCodec.fileName("attachment; filename*=UTF-8''%E2%82%AC.pdf")).isEqualTo("\u20ac.pdf");
    }

    @Test
    void downloadUsesSanitizedFileName() {
        wm.stubFor(get("/files/Evil/attachment").willReturn(aResponse().withStatus(200)
                .withHeader("Content-Disposition", "attachment; filename=\"../secret/x.bin\"")
                .withBody(new byte[] {1})));

        assertThat(api().get("Evil").fileName()).contains("x.bin");
    }

    @Test
    void uploadsNonAsciiFileNamesAsUtf8() {
        wm.stubFor(put("/files/Doc/attachment").willReturn(noContent()));
        var attachment = Attachment.of(new byte[] {1}, "application/pdf", "Prüfbericht €.pdf");

        api().put("Doc", AttachmentCodec.requireFileName(attachment), AttachmentCodec.toFormData(attachment));

        var body = wm.findAll(putRequestedFor(urlEqualTo("/files/Doc/attachment"))).get(0).getBody();
        var utf8 = "Prüfbericht €.pdf".getBytes(StandardCharsets.UTF_8);
        // the fileName field and the filename parameter of the file part both carry the UTF-8 bytes
        assertThat(indexOf(body, utf8, 0)).isNotNegative();
        assertThat(indexOf(body, utf8, indexOf(body, utf8, 0) + 1)).isNotNegative();
        wm.verify(putRequestedFor(urlEqualTo("/files/Doc/attachment"))
                .withRequestBodyPart(aMultipart().withName("fileName").withBody(equalTo("Prüfbericht €.pdf")).build()));
    }

    private static int indexOf(byte[] haystack, byte[] needle, int from) {
        outer:
        for (var i = from; i <= haystack.length - needle.length; i++) {
            for (var j = 0; j < needle.length; j++) {
                if (haystack[i + j] != needle[j]) {
                    continue outer;
                }
            }
            return i;
        }
        return -1;
    }
}
