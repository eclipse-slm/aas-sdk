package org.eclipse.slm.aas.clients.shellservice;

import org.eclipse.digitaltwin.aas4j.v3.model.AssetKind;
import org.eclipse.digitaltwin.aas4j.v3.model.Reference;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultAssetInformation;
import org.eclipse.slm.aas.clients.core.attachment.Attachment;
import org.eclipse.slm.aas.clients.core.error.ConflictException;
import org.eclipse.slm.aas.clients.core.error.NotFoundException;
import org.eclipse.slm.aas.clients.core.http.AasClientConfig;
import org.eclipse.slm.aas.clients.core.http.IdEncoder;
import org.eclipse.slm.aas.clients.core.paging.PageRequest;
import org.eclipse.slm.aas.clients.core.profile.ActiveProfiles;
import org.eclipse.slm.aas.clients.core.version.ApiVersion;
import org.eclipse.slm.aas.testcontainers.AasEnvironmentTestContainer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.eclipse.slm.aas.clients.shellservice.Shells.submodelReference;

/**
 * AAS Service API under the {@code /shells/{id}} superpath of the BaSyx AAS environment (milestone-15), with a
 * client created by {@link AasServiceClient#boundTo}. BaSyx does not ship a standalone AAS Service, and it does
 * not implement the {@code /shells/{id}/submodels/{id}} superpath (404), so nested submodel access is covered by
 * the WireMock tests only.
 */
@Testcontainers
class AasServiceClientIntegrationTest {

    @Container
    static final AasEnvironmentTestContainer ENVIRONMENT = AasEnvironmentTestContainer.builder().build();

    private String shellId;
    private AasServiceClient client;

    @BeforeEach
    void createShell() throws Exception {
        shellId = "urn:it:aas:" + UUID.randomUUID();
        var response = HttpClient.newHttpClient().send(HttpRequest.newBuilder(
                        URI.create(ENVIRONMENT.getExternalUrl() + "/shells"))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString("""
                        {"modelType":"AssetAdministrationShell","id":"%s","idShort":"ItShell",
                         "assetInformation":{"assetKind":"Instance","globalAssetId":"urn:it:asset"}}"""
                        .formatted(shellId))).build(), HttpResponse.BodyHandlers.ofString());
        assertThat(response.statusCode()).as(response.body()).isEqualTo(201);
        client = AasServiceClient.boundTo(
                new AasClientConfig(ENVIRONMENT.getExternalUrl(), null, false, null, null, null, null),
                "/shells/" + IdEncoder.encode(shellId), ActiveProfiles.unrestricted(ApiVersion.V3_0));
    }

    @Test
    void readsAndReplacesShellAndAssetInformation() {
        var shell = client.getAssetAdministrationShell();
        shell.setIdShort("Renamed");

        client.putAssetAdministrationShell(shell);
        client.putAssetInformation(new DefaultAssetInformation.Builder().assetKind(AssetKind.TYPE)
                .globalAssetId("urn:it:asset:type").build());

        assertThat(client.getAssetAdministrationShell().getIdShort()).isEqualTo("Renamed");
        assertThat(client.getAssetInformation().getAssetKind()).isEqualTo(AssetKind.TYPE);
        // milestone-15 has no $reference route
        assertThatThrownBy(() -> client.getAssetAdministrationShellReference()).isInstanceOf(NotFoundException.class);
    }

    @Test
    void thumbnailRoundTrip() {
        var png = Attachment.of(new byte[] {(byte) 0x89, 'P', 'N', 'G'}, "image/png", "logo.png");

        assertThat(client.findThumbnail()).isEmpty();
        client.putThumbnail(png);
        var downloaded = client.getThumbnail();
        client.deleteThumbnail();

        assertThat(downloaded.content()).isEqualTo(png.content());
        assertThat(downloaded.contentType()).isEqualTo("image/png");
        assertThat(client.findThumbnail()).isEmpty();
    }

    @Test
    void submodelReferences() {
        client.postSubmodelReference(submodelReference("urn:it:sm:b"));
        client.postSubmodelReference(submodelReference("urn:it:sm:a"));
        assertThatThrownBy(() -> client.postSubmodelReference(submodelReference("urn:it:sm:a")))
                .isInstanceOf(ConflictException.class);

        var firstPage = client.getAllSubmodelReferences(PageRequest.of(1));
        assertThat(firstPage.items()).hasSize(1);
        assertThat(firstPage.nextCursor()).isPresent();
        assertThat(client.streamAllSubmodelReferences(1).map(AasServiceClientIntegrationTest::firstKey))
                .containsExactlyInAnyOrder("urn:it:sm:a", "urn:it:sm:b");

        client.deleteSubmodelReference("urn:it:sm:a");
        assertThat(client.streamAllSubmodelReferences().map(AasServiceClientIntegrationTest::firstKey))
                .containsExactly("urn:it:sm:b");
    }

    private static String firstKey(Reference reference) {
        return reference.getKeys().get(0).getValue();
    }
}
