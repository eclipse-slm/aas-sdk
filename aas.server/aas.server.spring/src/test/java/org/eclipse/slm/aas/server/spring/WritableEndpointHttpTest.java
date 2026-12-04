package org.eclipse.slm.aas.server.spring;

import org.eclipse.slm.aas.core.id.IdEncoder;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;

import java.io.ByteArrayOutputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The writable endpoints over raw HTTP where the request format matters: {@code multipart/form-data} uploads in the
 * V3.0/V3.1 form (part {@code fileName}) and the V3.2 form (file name in the part), and a write to a read-only
 * endpoint.
 */
@SpringBootTest(classes = TestApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class WritableEndpointHttpTest {

    private static final String MANUAL = "/submodels/" + IdEncoder.encode(MemorySubmodelProvider.WRITABLE_ID)
            + "/submodel-elements/Manual/attachment";

    @LocalServerPort
    int port;

    private final HttpClient http = HttpClient.newHttpClient();

    private HttpResponse<byte[]> send(String method, String path, String contentType, byte[] body) throws Exception {
        var builder = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .method(method, body == null ? HttpRequest.BodyPublishers.noBody()
                        : HttpRequest.BodyPublishers.ofByteArray(body));
        if (contentType != null) {
            builder.header("Content-Type", contentType);
        }
        return http.send(builder.build(), HttpResponse.BodyHandlers.ofByteArray());
    }

    private static byte[] form(boolean fileNamePart, String fileName, String content) {
        var out = new ByteArrayOutputStream();
        if (fileNamePart) {
            out.writeBytes(("--b\r\nContent-Disposition: form-data; name=\"fileName\"\r\n\r\n" + fileName + "\r\n")
                    .getBytes(StandardCharsets.UTF_8));
        }
        out.writeBytes(("--b\r\nContent-Disposition: form-data; name=\"file\"; filename=\""
                + (fileNamePart ? "blob" : fileName) + "\"\r\nContent-Type: application/pdf\r\n\r\n" + content
                + "\r\n--b--\r\n").getBytes(StandardCharsets.UTF_8));
        return out.toByteArray();
    }

    @Test
    void uploadsFilesInTheFormsOfAllVersions() throws Exception {
        assertThat(send("PUT", "/w30/t1" + MANUAL, "multipart/form-data; boundary=b",
                form(true, "v30.pdf", "%PDF-30")).statusCode()).isEqualTo(204);
        var v30 = send("GET", "/w30/t1" + MANUAL, null, null);
        assertThat(v30.statusCode()).isEqualTo(200);
        assertThat(new String(v30.body(), StandardCharsets.UTF_8)).isEqualTo("%PDF-30");
        assertThat(v30.headers().firstValue("Content-Disposition")).hasValueSatisfying(v -> assertThat(v)
                .contains("filename=\"v30.pdf\""));

        assertThat(send("PUT", "/w32" + MANUAL, "multipart/form-data; boundary=b", form(false, "v32.pdf", "%PDF-32"))
                .statusCode()).isEqualTo(204);
        var v32 = send("GET", "/w32" + MANUAL, null, null);
        assertThat(v32.headers().firstValue("Content-Type")).contains("application/pdf");
        assertThat(v32.headers().firstValue("Content-Disposition")).hasValueSatisfying(v -> assertThat(v)
                .contains("filename=\"v32.pdf\""));
        assertThat(send("DELETE", "/w32" + MANUAL, null, null).statusCode()).isEqualTo(200);
        assertThat(send("GET", "/w32" + MANUAL, null, null).statusCode()).isEqualTo(404);
        assertThat(send("PUT", "/w32" + MANUAL, "application/json", "{}".getBytes(StandardCharsets.UTF_8))
                .statusCode()).isEqualTo(400);
    }

    @Test
    void readOnlyEndpointsStillAnswer501ForWrites() throws Exception {
        var fixture = "/v32/submodels/" + IdEncoder.encode(FixtureProvider.FIXTURE_ID);
        assertThat(send("PUT", fixture + "/submodel-elements/Manual/attachment", "multipart/form-data; boundary=b",
                form(false, "x.pdf", "x")).statusCode()).isEqualTo(501);
        assertThat(send("DELETE", fixture, null, null).statusCode()).isEqualTo(501);
    }
}
