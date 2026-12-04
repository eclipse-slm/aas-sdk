package org.eclipse.slm.aas.clients.core.http;

import com.github.tomakehurst.wiremock.http.Fault;
import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import feign.Client;
import feign.Request;
import feign.Response;
import org.apache.hc.core5.util.Timeout;
import org.eclipse.slm.aas.clients.core.attachment.AttachmentInfo;
import org.eclipse.slm.aas.clients.core.error.NotFoundException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.io.Reader;
import java.io.UncheckedIOException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.concurrent.TimeUnit;

import static com.github.tomakehurst.wiremock.client.WireMock.*;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Streams responses through a pool with a single connection per host: if a download did not return its connection,
 * the next request would fail with a connection request timeout after 500 ms.
 */
class DownloadsTest {

    @RegisterExtension
    static WireMockExtension wm = WireMockExtension.newInstance().options(wireMockConfig().dynamicPort()).build();

    private static final byte[] LARGE = new byte[256 * 1024];

    static {
        new Random(42).nextBytes(LARGE);
    }

    private final Client client = HttpClients.create(null, 1, Timeout.ofMilliseconds(500));

    private Response send(String path) throws IOException {
        var request = Request.create(Request.HttpMethod.GET, wm.baseUrl() + path, Map.of(), null,
                StandardCharsets.UTF_8, null);
        return client.execute(request, new Request.Options(1, TimeUnit.SECONDS, 10, TimeUnit.SECONDS, true));
    }

    @Test
    void streamsLargeBodiesAndReleasesTheConnection() throws Exception {
        wm.stubFor(get(urlEqualTo("/pkg")).willReturn(aResponse().withStatus(200)
                .withHeader("Content-Type", "application/asset-administration-shell-package")
                .withHeader("Content-Disposition", "attachment; filename=\"motor.aasx\"")
                .withBody(LARGE).withChunkedDribbleDelay(4, 20)));

        for (var i = 0; i < 3; i++) {
            var out = new ByteArrayOutputStream();

            var info = Downloads.writeTo("Api#get", send("/pkg"), out);

            assertThat(out.toByteArray()).isEqualTo(LARGE);
            assertThat(info).isEqualTo(new AttachmentInfo("application/asset-administration-shell-package",
                    "motor.aasx", LARGE.length));
        }
    }

    @Test
    void mapsErrorsBeforeWritingAndReleasesTheConnection() throws Exception {
        wm.stubFor(get(urlEqualTo("/missing")).willReturn(aResponse().withStatus(404)
                .withHeader("Content-Type", "application/json")
                .withBody("[{\"code\":404,\"messageType\":\"Error\",\"text\":\"no such package\"}]")));
        var out = new ByteArrayOutputStream();

        for (var i = 0; i < 3; i++) {
            assertThatThrownBy(() -> Downloads.writeTo("Api#get", send("/missing"), out))
                    .isInstanceOfSatisfying(NotFoundException.class,
                            e -> assertThat(e.getMessages()).singleElement()
                                    .satisfies(m -> assertThat(m.text()).isEqualTo("no such package")));
        }
        assertThat(out.size()).isZero();
    }

    @Test
    void failingTargetStreamReleasesTheConnection() throws Exception {
        wm.stubFor(get(urlEqualTo("/pkg")).willReturn(aResponse().withStatus(200).withBody(LARGE)));
        var failing = new OutputStream() {
            @Override
            public void write(int b) throws IOException {
                throw new IOException("disk full");
            }

            @Override
            public void write(byte[] b, int off, int len) throws IOException {
                throw new IOException("disk full");
            }
        };

        assertThatThrownBy(() -> Downloads.writeTo("Api#get", send("/pkg"), failing))
                .isInstanceOf(UncheckedIOException.class).hasMessageContaining("disk full");
        assertThat(Downloads.writeTo("Api#get", send("/pkg"), new ByteArrayOutputStream()).size())
                .isEqualTo(LARGE.length);
    }

    @Test
    void writesFilesAndLeavesThemUntouchedOnErrors(@TempDir Path dir) throws Exception {
        wm.stubFor(get(urlEqualTo("/pkg")).willReturn(aResponse().withStatus(200)
                .withHeader("X-FileName", "motor.aasx").withBody(LARGE)));
        wm.stubFor(get(urlEqualTo("/missing")).willReturn(aResponse().withStatus(404)));
        var target = dir.resolve("download.aasx");
        Files.writeString(target, "old");

        assertThatThrownBy(() -> Downloads.writeTo("Api#get", send("/missing"), target))
                .isInstanceOf(NotFoundException.class);
        assertThat(Files.readString(target)).isEqualTo("old");

        var info = Downloads.writeTo("Api#get", send("/pkg"), target);

        assertThat(Files.readAllBytes(target)).isEqualTo(LARGE);
        assertThat(info.fileName()).contains("motor.aasx");
        assertThat(info.contentType()).isEqualTo("application/octet-stream");
    }

    @Test
    void failsWithoutWritingWhenTheTargetDirectoryIsMissing(@TempDir Path dir) throws Exception {
        wm.stubFor(get(urlEqualTo("/pkg")).willReturn(aResponse().withStatus(200).withBody(LARGE)));
        var target = dir.resolve("missing-dir").resolve("download.aasx");

        assertThatThrownBy(() -> Downloads.writeTo("Api#get", send("/pkg"), target))
                .isInstanceOf(UncheckedIOException.class);
        assertThat(target.getParent()).doesNotExist();
        assertThat(Downloads.writeTo("Api#get", send("/pkg"), dir.resolve("ok.aasx")).size())
                .isEqualTo(LARGE.length);
    }

    @Test
    void keepsAnExistingTargetWhenTheTempFileCannotBeCreated(@TempDir Path dir) throws Exception {
        wm.stubFor(get(urlEqualTo("/pkg")).willReturn(aResponse().withStatus(200).withBody(LARGE)));
        var target = dir.resolve("download.aasx");
        Files.writeString(target, "old");
        target.toFile().setReadOnly();
        dir.toFile().setWritable(false);
        try {
            // Root (and file systems without POSIX permissions) ignore the read-only directory.
            org.junit.jupiter.api.Assumptions.assumeFalse(Files.isWritable(dir),
                    "directory permissions are not enforced here");
            assertThatThrownBy(() -> Downloads.writeTo("Api#get", send("/pkg"), target))
                    .isInstanceOf(UncheckedIOException.class);
            assertThat(Files.readString(target)).isEqualTo("old");
            try (var files = Files.list(dir)) {
                assertThat(files).containsExactly(target);
            }
        } finally {
            dir.toFile().setWritable(true);
        }
        assertThat(Downloads.writeTo("Api#get", send("/pkg"), dir.resolve("ok.aasx")).size())
                .isEqualTo(LARGE.length);
    }

    @Test
    void neverDeletesWhatItCannotReplace(@TempDir Path dir) throws Exception {
        wm.stubFor(get(urlEqualTo("/pkg")).willReturn(aResponse().withStatus(200).withBody(LARGE)));
        var target = Files.createDirectory(dir.resolve("download.aasx"));

        assertThatThrownBy(() -> Downloads.writeTo("Api#get", send("/pkg"), target))
                .isInstanceOf(UncheckedIOException.class);
        assertThat(target).isDirectory();
        try (var files = Files.list(dir)) {
            assertThat(files).containsExactly(target);
        }
    }

    @Test
    void keepsTheOldFileWhenTheTransferBreaksOff(@TempDir Path dir) throws Exception {
        wm.stubFor(get(urlEqualTo("/broken")).willReturn(aResponse().withFault(Fault.MALFORMED_RESPONSE_CHUNK)));
        wm.stubFor(get(urlEqualTo("/pkg")).willReturn(aResponse().withStatus(200).withBody(LARGE)));
        var target = dir.resolve("download.aasx");
        Files.writeString(target, "old");

        assertThatThrownBy(() -> Downloads.writeTo("Api#get", send("/broken"), target))
                .isInstanceOf(UncheckedIOException.class);
        assertThat(Files.readString(target)).isEqualTo("old");
        try (var files = Files.list(dir)) {
            assertThat(files).containsExactly(target);
        }
        assertThat(Downloads.writeTo("Api#get", send("/pkg"), dir.resolve("ok.aasx")).size())
                .isEqualTo(LARGE.length);
    }

    @Test
    void replacesTheTargetWithoutLeavingTempFiles(@TempDir Path dir) throws Exception {
        wm.stubFor(get(urlEqualTo("/pkg")).willReturn(aResponse().withStatus(200).withBody(LARGE)));
        var target = dir.resolve("download.aasx");
        Files.writeString(target, "old");

        Downloads.writeTo("Api#get", send("/pkg"), target);

        assertThat(Files.readAllBytes(target)).isEqualTo(LARGE);
        try (var files = Files.list(dir)) {
            assertThat(files).containsExactly(target);
        }
    }

    @Test
    void writesAnEmptyBody(@TempDir Path dir) {
        var out = new ByteArrayOutputStream();

        assertThat(Downloads.writeTo("Api#get", response(200, null), out).size()).isZero();
        assertThat(out.size()).isZero();

        var target = dir.resolve("empty.aasx");
        assertThat(Downloads.writeTo("Api#get", response(200, null), target).size()).isZero();
        assertThat(target).isEmptyFile();
    }

    // --- the response is closed on every path (try-with-resources on the response) -----------------

    @Test
    void closesTheResponseAfterACopy() {
        var body = new RecordingBody(() -> new ByteArrayInputStream("abc".getBytes(StandardCharsets.UTF_8)));
        var out = new ByteArrayOutputStream();

        assertThat(Downloads.writeTo("Api#get", response(200, body), out).size()).isEqualTo(3);
        assertThat(out.toString(StandardCharsets.UTF_8)).isEqualTo("abc");
        assertThat(body.closed).isTrue();
    }

    @Test
    void closesTheResponseWhenTheBodyCannotBeRead() {
        var body = new RecordingBody(() -> {
            throw new IOException("connection reset");
        });

        assertThatThrownBy(() -> Downloads.writeTo("Api#get", response(200, body), new ByteArrayOutputStream()))
                .isInstanceOf(UncheckedIOException.class).hasMessageContaining("connection reset");
        assertThat(body.closed).isTrue();
    }

    @Test
    void closesTheResponseOfAnError() {
        var body = new RecordingBody(() -> new ByteArrayInputStream(
                "[{\"code\":404,\"messageType\":\"Error\",\"text\":\"gone\"}]".getBytes(StandardCharsets.UTF_8)));

        assertThatThrownBy(() -> Downloads.writeTo("Api#get", response(404, body), new ByteArrayOutputStream()))
                .isInstanceOf(NotFoundException.class);
        assertThat(body.closed).isTrue();
    }

    private static Response response(int status, Response.Body body) {
        var request = Request.create(Request.HttpMethod.GET, "http://localhost/pkg", Map.of(), null,
                StandardCharsets.UTF_8, null);
        return Response.builder().status(status).request(request)
                .headers(Map.of("Content-Type", List.of("application/json"))).body(body).build();
    }

    private interface StreamSupplier {
        InputStream get() throws IOException;
    }

    private static final class RecordingBody implements Response.Body {

        private final StreamSupplier stream;
        boolean closed;

        RecordingBody(StreamSupplier stream) {
            this.stream = stream;
        }

        @Override
        public Integer length() {
            return null;
        }

        @Override
        public boolean isRepeatable() {
            return false;
        }

        @Override
        public InputStream asInputStream() throws IOException {
            return stream.get();
        }

        @Override
        public Reader asReader(Charset charset) throws IOException {
            return new InputStreamReader(asInputStream(), charset);
        }

        @Override
        public void close() {
            closed = true;
        }
    }
}
