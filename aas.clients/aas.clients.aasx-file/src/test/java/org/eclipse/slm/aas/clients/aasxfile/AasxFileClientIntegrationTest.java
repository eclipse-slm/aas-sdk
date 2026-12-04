package org.eclipse.slm.aas.clients.aasxfile;

import org.eclipse.slm.aas.core.profile.AasxFileProfile;
import org.eclipse.digitaltwin.aas4j.v3.model.PackageDescription;
import org.eclipse.slm.aas.core.attachment.Attachment;
import org.eclipse.slm.aas.clients.core.error.BadRequestException;
import org.eclipse.slm.aas.clients.core.error.NotFoundException;
import org.eclipse.slm.aas.core.paging.PageRequest;
import org.eclipse.slm.aas.clients.core.profile.DetectionFallback;
import org.eclipse.slm.aas.core.version.ApiVersion;
import org.eclipse.slm.aas.testcontainers.AasxFileServerTestContainer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.eclipse.slm.aas.clients.aasxfile.Packages.largePackage;

/**
 * BaSyx AASX File Server milestone-15. It needs Base64URL-encoded {@code aasIds} and {@code fileName} form fields,
 * has no {@code /packages-async} and always names downloads {@code test.aasx}.
 */
@Testcontainers
class AasxFileClientIntegrationTest {

    @Container
    static final AasxFileServerTestContainer SERVER = AasxFileServerTestContainer.builder().build();

    private static final byte[] PACKAGE = largePackage();

    private String shellId;
    private AasxFileClient client;

    @BeforeEach
    void setUp() {
        shellId = "urn:it:" + UUID.randomUUID() + ":aas";
        client = AasxFileClient.builder(SERVER.getExternalUrl())
                .detectProfile(DetectionFallback.FAIL)
                .base64UrlEncodedFormFields()
                .build();
    }

    @Test
    void detectsTheFullProfile() {
        assertThat(client.apiVersion()).isEqualTo(ApiVersion.V3_0);
        assertThat(client.activeProfiles().profiles()).containsExactly(AasxFileProfile.SSP_001_V3_0);
    }

    @Test
    void uploadsListsDownloadsReplacesAndDeletesPackages(@TempDir Path dir) throws IOException {
        var created = client.postPackage(Attachment.of(PACKAGE, null, "motor.aasx"), List.of(shellId));

        var packageId = created.getPackageId();
        assertThat(created.getAasIds()).containsExactly(shellId);
        assertThat(client.getAllPackages(shellId, PageRequest.unpaged()).items())
                .extracting(PackageDescription::getPackageId).containsExactly(packageId);

        var buffered = client.getPackage(packageId);
        assertThat(buffered.content()).isEqualTo(PACKAGE);
        assertThat(buffered.contentType()).isEqualTo(AasxFileClient.AASX_MEDIA_TYPE);
        assertThat(buffered.fileName()).contains("test.aasx"); // fixed by milestone-15

        var out = new ByteArrayOutputStream();
        assertThat(client.downloadPackage(packageId, out).size()).isEqualTo(PACKAGE.length);
        assertThat(out.toByteArray()).isEqualTo(PACKAGE);
        var target = dir.resolve("motor.aasx");
        client.downloadPackage(packageId, target);
        assertThat(Files.readAllBytes(target)).isEqualTo(PACKAGE);

        client.putPackage(packageId, Attachment.of(new byte[] {'P', 'K', 5, 6}, null, "v2.aasx"), List.of(shellId));
        assertThat(client.getPackage(packageId).content()).containsExactly('P', 'K', 5, 6);

        client.deletePackage(packageId);
        assertThat(client.findPackage(packageId)).isEmpty();
        assertThatThrownBy(() -> client.downloadPackage(packageId, target))
                .isInstanceOf(PackageNotFoundException.class);
        assertThat(Files.readAllBytes(target)).isEqualTo(PACKAGE); // untouched by the failed download
        assertThatThrownBy(() -> client.deletePackage(packageId)).isInstanceOf(PackageNotFoundException.class);
    }

    @Test
    void pagesWithCursor() {
        client.postPackage(Attachment.of(new byte[] {'P', 'K'}, null, "a.aasx"), List.of(shellId));
        client.postPackage(Attachment.of(new byte[] {'P', 'K'}, null, "b.aasx"), List.of(shellId));

        var first = client.getAllPackages(shellId, PageRequest.of(1));

        assertThat(first.items()).hasSize(1);
        assertThat(first.nextCursor()).isPresent();
        assertThat(client.streamAllPackages(shellId, 1)).hasSize(2);
    }

    @Test
    void behaviourMilestone15DeviatesIn() {
        var plain = AasxFileClient.builder(SERVER.getExternalUrl()).build();
        // plain form fields, as the spec defines them, are rejected
        assertThatThrownBy(() -> plain.postPackage(Attachment.of(new byte[] {'P', 'K'}, null, "a.aasx"),
                List.of(shellId))).isInstanceOf(BadRequestException.class);
        // PUT does not create
        assertThatThrownBy(() -> client.putPackage("missing", Attachment.of(new byte[] {'P', 'K'}, null, "a.aasx"),
                List.of(shellId))).isInstanceOf(PackageNotFoundException.class);
        // no asynchronous upload
        var v32 = AasxFileClient.builder(SERVER.getExternalUrl()).apiVersion(ApiVersion.V3_2)
                .base64UrlEncodedFormFields().build();
        assertThatThrownBy(() -> v32.postPackageAsync(Attachment.of(new byte[] {'P', 'K'}, null, "a.aasx"),
                List.of(shellId))).isInstanceOf(NotFoundException.class);
    }
}
