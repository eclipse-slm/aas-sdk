package org.eclipse.slm.aas.clients.aasxfile;

import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import org.eclipse.slm.aas.clients.core.error.ServerErrorException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static com.github.tomakehurst.wiremock.client.WireMock.*;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.eclipse.slm.aas.clients.aasxfile.Packages.*;

/** Streaming downloads: the package is copied to the target, never held in memory, and the connection is freed. */
class AasxFileClientDownloadTest {

    @RegisterExtension
    static WireMockExtension wm = WireMockExtension.newInstance().options(wireMockConfig().dynamicPort()).build();

    private static final byte[] LARGE = largePackage();
    private static final String PATH = "/packages/" + PACKAGE_ID_B64;

    private AasxFileClient client;

    @BeforeEach
    void setUp() {
        client = AasxFileClient.builder(wm.baseUrl()).build();
    }

    private static void stubLargePackage() {
        wm.stubFor(get(PATH).willReturn(aResponse().withStatus(200)
                .withHeader("Content-Type", AasxFileClient.AASX_MEDIA_TYPE)
                .withHeader("X-FileName", "motor.aasx")
                .withBody(LARGE)
                .withChunkedDribbleDelay(16, 50)));
    }

    @Test
    void downloadsLargePackagesToAStream() {
        stubLargePackage();
        var out = new ByteArrayOutputStream();

        var info = client.downloadPackage(PACKAGE_ID, out);

        assertThat(out.toByteArray()).isEqualTo(LARGE);
        assertThat(info.size()).isEqualTo(LARGE.length);
        assertThat(info.contentType()).isEqualTo(AasxFileClient.AASX_MEDIA_TYPE);
        assertThat(info.fileName()).contains("motor.aasx");
        wm.verify(getRequestedFor(urlEqualTo(PATH)).withHeader("Accept", equalTo("*/*")));
    }

    @Test
    void downloadsToAFileAndTakesTheFileNameFromContentDisposition(@TempDir Path dir) throws IOException {
        // BaSyx milestone-15 sends no X-FileName, only a fixed Content-Disposition
        wm.stubFor(get(PATH).willReturn(aResponse().withStatus(200)
                .withHeader("Content-Type", AasxFileClient.AASX_MEDIA_TYPE)
                .withHeader("Content-Disposition", "attachment; filename=test.aasx")
                .withBody(LARGE)));
        var target = dir.resolve("download.aasx");

        var info = client.downloadPackage(PACKAGE_ID, target);

        assertThat(Files.readAllBytes(target)).isEqualTo(LARGE);
        assertThat(info.fileName()).contains("test.aasx");
    }

    @Test
    void notFoundIsThrownBeforeAnythingIsWritten(@TempDir Path dir) throws IOException {
        wm.stubFor(get(PATH).willReturn(aResponse().withStatus(404)
                .withHeader("Content-Type", "application/json")
                .withBody("[{\"code\":404,\"messageType\":\"Error\",\"text\":\"no package\"}]")));
        var out = new ByteArrayOutputStream();
        var existing = Files.writeString(dir.resolve("keep.aasx"), "old");

        assertThatThrownBy(() -> client.downloadPackage(PACKAGE_ID, out))
                .isInstanceOfSatisfying(PackageNotFoundException.class, e -> {
                    assertThat(e.getPackageId()).isEqualTo(PACKAGE_ID);
                    assertThat(e.getMessages().get(0).text()).isEqualTo("no package");
                });
        assertThatThrownBy(() -> client.downloadPackage(PACKAGE_ID, existing))
                .isInstanceOf(PackageNotFoundException.class);

        assertThat(out.size()).isZero();
        assertThat(Files.readString(existing)).isEqualTo("old");
    }

    @Test
    void otherErrorsAreMappedToo() {
        wm.stubFor(get(PATH).willReturn(aResponse().withStatus(500)));

        assertThatThrownBy(() -> client.downloadPackage(PACKAGE_ID, new ByteArrayOutputStream()))
                .isInstanceOf(ServerErrorException.class);
    }

    @Test
    void aFailingTargetDoesNotLeakTheConnection() {
        stubLargePackage();
        OutputStream full = new OutputStream() {
            @Override
            public void write(int b) throws IOException {
                throw new IOException("disk full");
            }

            @Override
            public void write(byte[] b, int off, int len) throws IOException {
                throw new IOException("disk full");
            }
        };

        // more failures than the pool has connections per route (50): a leak would block the last downloads.
        // The fast variant with a single-connection pool is core DownloadsTest.failingTargetStreamReleasesTheConnection.
        for (int i = 0; i < 60; i++) {
            assertThatThrownBy(() -> client.downloadPackage(PACKAGE_ID, full))
                    .isInstanceOf(UncheckedIOException.class).hasMessageContaining("disk full");
        }
        var out = new ByteArrayOutputStream();
        client.downloadPackage(PACKAGE_ID, out);
        assertThat(out.toByteArray()).isEqualTo(LARGE);
    }

    @Test
    void argumentsAreCheckedBeforeAnyRequest() {
        assertThatThrownBy(() -> client.downloadPackage(PACKAGE_ID, (OutputStream) null))
                .isInstanceOf(NullPointerException.class).hasMessage("out");
        assertThatThrownBy(() -> client.downloadPackage(PACKAGE_ID, (Path) null))
                .isInstanceOf(NullPointerException.class).hasMessage("target");
        assertThatThrownBy(() -> client.downloadPackage(" ", new ByteArrayOutputStream()))
                .isInstanceOf(IllegalArgumentException.class);
        wm.verify(0, anyRequestedFor(anyUrl()));
    }
}
