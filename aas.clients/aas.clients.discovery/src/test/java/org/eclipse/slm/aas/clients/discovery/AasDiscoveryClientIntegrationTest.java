package org.eclipse.slm.aas.clients.discovery;

import org.eclipse.slm.aas.core.profile.AasDiscoveryProfile;
import org.eclipse.digitaltwin.aas4j.v3.model.SpecificAssetId;
import org.eclipse.slm.aas.clients.core.error.ConflictException;
import org.eclipse.slm.aas.core.paging.PageRequest;
import org.eclipse.slm.aas.clients.core.profile.DetectionFallback;
import org.eclipse.slm.aas.clients.core.profile.OperationNotSupportedByProfileException;
import org.eclipse.slm.aas.core.version.ApiVersion;
import org.eclipse.slm.aas.testcontainers.AasDiscoveryTestContainer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.eclipse.slm.aas.clients.discovery.AssetIds.assetId;
import static org.eclipse.slm.aas.clients.discovery.AssetIds.globalAssetId;
import static org.eclipse.slm.aas.clients.discovery.AssetIds.serial;

@Testcontainers
class AasDiscoveryClientIntegrationTest {

    @Container
    static final AasDiscoveryTestContainer DISCOVERY = AasDiscoveryTestContainer.builder().build();

    private AasDiscoveryClient client;

    @BeforeEach
    void setUp() {
        client = AasDiscoveryClient.builder(DISCOVERY.getExternalUrl())
                .detectProfile(DetectionFallback.FAIL)
                .build();
    }

    private static String uniqueAasId() {
        return "https://example.com/ids/aas/" + UUID.randomUUID() + "?x=ä";
    }

    private static String uniqueValue() {
        return UUID.randomUUID().toString();
    }

    @Test
    void detectsBasyxProfile() {
        assertThat(client.activeProfiles().profiles()).containsExactly(AasDiscoveryProfile.SSP_001_V3_0);
        assertThat(client.apiVersion()).isEqualTo(ApiVersion.V3_0);
    }

    @Test
    void postGetFindDelete() {
        var aasId = uniqueAasId();
        var value = uniqueValue();

        var created = client.postAssetLinks(aasId, List.of(serial(value), globalAssetId("urn:asset:" + value)));

        assertThat(created).extracting(SpecificAssetId::getName).containsExactly("serial", "globalAssetId");
        assertThat(client.getAssetLinks(aasId)).extracting(SpecificAssetId::getValue)
                .containsExactly(value, "urn:asset:" + value);
        assertThat(client.findAssetLinks(aasId)).isPresent();

        client.deleteAssetLinks(aasId);

        assertThat(client.findAssetLinks(aasId)).isEmpty();
        assertThatThrownBy(() -> client.getAssetLinks(aasId))
                .isInstanceOfSatisfying(AssetLinksNotFoundException.class, e -> {
                    assertThat(e.getAasId()).isEqualTo(aasId);
                    // BaSyx sends a bare message array; core parses it (Task 1)
                    assertThat(e.getMessages()).isNotEmpty();
                });
        assertThatThrownBy(() -> client.deleteAssetLinks(aasId)).isInstanceOf(AssetLinksNotFoundException.class);
    }

    @Test
    void duplicatePostConflictsAndDeleteThenPostReplaces() {
        var aasId = uniqueAasId();
        client.postAssetLinks(aasId, List.of(serial(uniqueValue())));

        assertThatThrownBy(() -> client.postAssetLinks(aasId, List.of(serial(uniqueValue()))))
                .isInstanceOf(ConflictException.class);

        // there is no replace operation: callers delete and post again
        var replacement = uniqueValue();
        client.deleteAssetLinks(aasId);
        client.postAssetLinks(aasId, List.of(serial(replacement)));

        assertThat(client.getAssetLinks(aasId)).extracting(SpecificAssetId::getValue).containsExactly(replacement);
    }

    @Test
    void lookupByAssetIdAndGlobalAssetId() {
        var first = uniqueAasId();
        var second = uniqueAasId();
        var firstSerial = uniqueValue();
        var globalId = "urn:asset:" + uniqueValue();
        client.postAssetLinks(first, List.of(serial(firstSerial), globalAssetId(globalId)));
        client.postAssetLinks(second, List.of(serial(uniqueValue())));

        assertThat(client.getAllShellIdsByAssetIds(List.of(serial(firstSerial)), PageRequest.unpaged()).items())
                .containsExactly(first);
        assertThat(client.getAllShellIdsByAssetIds(List.of(globalAssetId(globalId)), PageRequest.unpaged()).items())
                .containsExactly(first);
        assertThat(client.getAllShellIdsByAssetIds(List.of(serial(uniqueValue())), PageRequest.unpaged()).items())
                .isEmpty();
    }

    @Test
    void lookupPagingWithRawIdCursors() {
        var line = uniqueValue();
        var ids = Stream.generate(AasDiscoveryClientIntegrationTest::uniqueAasId).limit(3).toList();
        ids.forEach(id -> client.postAssetLinks(id, List.of(assetId("line", line))));
        var lineId = List.of(assetId("line", line));

        var firstPage = client.getAllShellIdsByAssetIds(lineId, PageRequest.of(1));
        assertThat(firstPage.items()).hasSize(1);
        assertThat(firstPage.nextCursor()).isPresent();

        // BaSyx cursors are raw ids such as "https://example.com/ids/aas/…?x=ä"
        assertThat(client.streamAllShellIdsByAssetIds(lineId, 1)).containsExactlyInAnyOrderElementsOf(ids);
        assertThat(client.streamAllShellIdsByAssetIds(lineId, 3)).containsExactlyInAnyOrderElementsOf(ids);
        assertThat(client.streamAllShellIdsByAssetIds(lineId)).containsExactlyInAnyOrderElementsOf(ids);
    }

    @Test
    void externalSubjectIdRoundTrips() {
        var aasId = uniqueAasId();
        var value = uniqueValue();
        var withSubject = AssetIds.withExternalSubject("serial", value, "urn:ext:" + value);

        client.postAssetLinks(aasId, List.of(withSubject));

        assertThat(client.getAssetLinks(aasId)).singleElement().satisfies(link -> {
            assertThat(link.getValue()).isEqualTo(value);
            // BaSyx milestone-15 drops the reference type; only the keys survive
            assertThat(link.getExternalSubjectId().getKeys()).singleElement()
                    .satisfies(key -> assertThat(key.getValue()).isEqualTo("urn:ext:" + value));
        });
        assertThat(client.getAllShellIdsByAssetIds(List.of(withSubject), PageRequest.unpaged()).items())
                .containsExactly(aasId);
    }

    @Test
    void searchIsRejectedLocallyForV30Server() {
        assertThatThrownBy(() -> client.searchShellIdsByAssetLinks(
                List.of(AssetLink.of("serial", uniqueValue())), PageRequest.unpaged()))
                .isInstanceOf(OperationNotSupportedByProfileException.class);
    }
}
