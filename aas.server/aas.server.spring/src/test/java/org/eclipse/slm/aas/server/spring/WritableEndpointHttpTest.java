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
 * V3.0/V3.1 form (part {@code fileName}) and the V3.2 form (file name in the part), the {@code invoke-asnyc} path
 * of the V3.0 and V3.1 AAS Service, and every route of the capabilities on a read-only endpoint (501).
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
    void servesTheInvokeAsyncTypoOfTheV30AndV31AasServiceOnly() throws Exception {
        var add = "/submodels/" + IdEncoder.encode(MemorySubmodelProvider.OPERATIONS_ID) + "/submodel-elements/Add/";
        var body = ("{\"inputArguments\":[" + argument("a", 2) + "," + argument("b", 3)
                + "],\"clientTimeoutDuration\":\"PT10S\"}").getBytes(StandardCharsets.UTF_8);

        var started = send("POST", "/w31/aas" + add + "invoke-asnyc", "application/json", body);
        assertThat(started.statusCode()).isEqualTo(202);
        var status = started.headers().firstValue("Location").orElseThrow();
        assertThat(status).startsWith("http://localhost:" + port + "/w31/aas" + add + "operation-status/");
        var deadline = System.nanoTime() + 10_000_000_000L;
        HttpResponse<byte[]> polled;
        do {
            polled = send("GET", status.substring(("http://localhost:" + port).length()), null, null);
        } while (polled.statusCode() == 200 && System.nanoTime() < deadline);
        assertThat(polled.statusCode()).isEqualTo(302);
        var result = send("GET", polled.headers().firstValue("Location").orElseThrow()
                .substring(("http://localhost:" + port).length()), null, null);
        assertThat(new String(result.body(), StandardCharsets.UTF_8)).contains("\"Completed\"").contains("\"5\"");

        assertThat(send("POST", "/w31/aas" + add + "invoke-asnyc/$value", "application/json", body).statusCode())
                .isEqualTo(404);
        assertThat(send("POST", "/w31" + add + "invoke-asnyc", "application/json", body).statusCode()).isEqualTo(404);
        assertThat(send("POST", "/w32/aas" + add + "invoke-asnyc", "application/json", body).statusCode())
                .isEqualTo(404);
        assertThat(send("POST", "/w30/tenant-1/aas" + add + "invoke-asnyc", "application/json", body).statusCode())
                .isEqualTo(202);
        assertThat(send("POST", "/w30/tenant-1/aas" + add + "invoke-asnyc/$value", "application/json", body)
                .statusCode()).isEqualTo(404);
    }

    private static String argument(String idShort, int value) {
        return "{\"value\":{\"modelType\":\"Property\",\"idShort\":\"" + idShort
                + "\",\"valueType\":\"xs:int\",\"value\":\"" + value + "\"}}";
    }

    @Test
    void readOnlyEndpointsAnswer501ForEveryNewRoute() throws Exception {
        var shell = "/shells/" + IdEncoder.encode(FixtureShellProvider.FIXTURE_SHELL_ID);
        var submodel = "/submodels/" + IdEncoder.encode(FixtureProvider.FIXTURE_ID);
        var element = submodel + "/submodel-elements/Reset";
        var cd = "/concept-descriptions/" + IdEncoder.encode(FixtureConceptDescriptionProvider.PLAIN_ID);
        var routes = new String[][] {
                {"POST", "/shells"}, {"PUT", shell}, {"DELETE", shell}, {"PUT", "/aas"},
                {"PUT", shell + "/asset-information"}, {"PUT", shell + "/asset-information/thumbnail"},
                {"DELETE", "/aas/asset-information/thumbnail"}, {"POST", shell + "/submodel-refs"},
                {"DELETE", shell + "/submodel-refs/" + IdEncoder.encode(FixtureProvider.FIXTURE_ID)},
                {"POST", "/submodels"}, {"PUT", submodel}, {"PATCH", submodel}, {"DELETE", submodel},
                {"PATCH", submodel + "/$metadata"}, {"PATCH", submodel + "/$value"},
                {"POST", submodel + "/submodel-elements"}, {"PUT", element}, {"POST", element}, {"PATCH", element},
                {"DELETE", element}, {"PATCH", element + "/$metadata"}, {"PATCH", element + "/$value"},
                {"PUT", submodel + "/submodel-elements/Manual/attachment"},
                {"DELETE", submodel + "/submodel-elements/Manual/attachment"},
                {"POST", element + "/invoke"}, {"POST", element + "/invoke/$value"},
                {"POST", element + "/invoke-async"}, {"POST", element + "/invoke-async/$value"},
                {"GET", element + "/operation-status/h"}, {"GET", element + "/operation-results/h"},
                {"GET", element + "/operation-results/h/$value"}, {"DELETE", shell + "/submodels/x"},
                {"POST", "/concept-descriptions"}, {"PUT", cd}, {"DELETE", cd}};
        for (var route : routes) {
            assertThat(send(route[0], "/v32" + route[1], "application/json", "{}".getBytes(StandardCharsets.UTF_8))
                    .statusCode()).as(route[0] + " " + route[1]).isEqualTo(501);
        }
    }
}
