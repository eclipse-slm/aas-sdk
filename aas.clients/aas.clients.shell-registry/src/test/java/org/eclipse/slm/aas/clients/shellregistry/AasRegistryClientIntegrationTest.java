package org.eclipse.slm.aas.clients.shellregistry;

import org.eclipse.slm.aas.core.profile.AasRegistryProfile;
import org.eclipse.digitaltwin.aas4j.v3.model.AssetAdministrationShellDescriptor;
import org.eclipse.digitaltwin.aas4j.v3.model.AssetKind;
import org.eclipse.digitaltwin.aas4j.v3.model.SubmodelDescriptor;
import org.eclipse.slm.aas.clients.core.error.ConflictException;
import org.eclipse.slm.aas.core.paging.PageRequest;
import org.eclipse.slm.aas.clients.core.profile.DetectionFallback;
import org.eclipse.slm.aas.clients.core.profile.OperationNotSupportedByProfileException;
import org.eclipse.slm.aas.core.query.AasQuery;
import org.eclipse.slm.aas.core.version.ApiVersion;
import org.eclipse.slm.aas.testcontainers.AasRegistryTestContainer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.eclipse.slm.aas.clients.shellregistry.Descriptors.shell;
import static org.eclipse.slm.aas.clients.shellregistry.Descriptors.submodel;

@Testcontainers
class AasRegistryClientIntegrationTest {

    @Container
    static final AasRegistryTestContainer REGISTRY = AasRegistryTestContainer.builder().build();

    private AasRegistryClient client;

    @BeforeEach
    void setUp() {
        client = AasRegistryClient.builder(REGISTRY.getExternalUrl())
                .detectProfile(DetectionFallback.FAIL)
                .build();
    }

    private static String uniqueId(String kind) {
        return "https://example.com/ids/" + kind + "/" + UUID.randomUUID() + "?x=ä";
    }

    @Test
    void detectsBasyxProfile() {
        assertThat(client.activeProfiles().profiles()).containsExactly(AasRegistryProfile.SSP_001_V3_0);
        assertThat(client.apiVersion()).isEqualTo(ApiVersion.V3_0);
    }

    @Test
    void createGetFindDelete() {
        var id = uniqueId("aas");

        client.postShellDescriptor(shell(id, "a1"));

        assertThat(client.getShellDescriptor(id).getIdShort()).isEqualTo("a1");
        assertThat(client.findShellDescriptor(id)).isPresent();

        client.deleteShellDescriptor(id);

        assertThat(client.findShellDescriptor(id)).isEmpty();
        assertThatThrownBy(() -> client.getShellDescriptor(id)).isInstanceOf(ShellDescriptorNotFoundException.class);
        assertThatThrownBy(() -> client.deleteShellDescriptor(id))
                .isInstanceOfSatisfying(ShellDescriptorNotFoundException.class,
                        e -> assertThat(e.getMessages()).isNotEmpty());
    }

    @Test
    void duplicatePostConflicts() {
        var id = uniqueId("aas");
        client.postShellDescriptor(shell(id, "a1"));

        assertThatThrownBy(() -> client.postShellDescriptor(shell(id, "a1")))
                .isInstanceOf(ConflictException.class)
                .satisfies(e -> assertThat(((ConflictException) e).getMessages()).isNotEmpty());
    }

    @Test
    void putUpdatesAndUpsertWorksForBothCases() {
        var id = uniqueId("aas");
        client.postShellDescriptor(shell(id, "a1"));

        client.putShellDescriptor(shell(id, "updated"));
        assertThat(client.getShellDescriptor(id).getIdShort()).isEqualTo("updated");

        client.upsertShellDescriptor(shell(id, "upserted"));
        assertThat(client.getShellDescriptor(id).getIdShort()).isEqualTo("upserted");

        var newId = uniqueId("aas");
        client.upsertShellDescriptor(shell(newId, "fresh"));
        assertThat(client.getShellDescriptor(newId).getIdShort()).isEqualTo("fresh");
    }

    @Test
    void putOfUnknownIdIsNotFoundOnV30() {
        assertThatThrownBy(() -> client.putShellDescriptor(shell(uniqueId("aas"), "x")))
                .isInstanceOf(ShellDescriptorNotFoundException.class);
    }

    @Test
    void pagingWithRealCursors() {
        var ids = Stream.generate(() -> uniqueId("aas")).limit(3).toList();
        ids.forEach(id -> client.postShellDescriptor(shell(id, "p")));

        var firstPage = client.getAllShellDescriptors(PageRequest.of(1));
        assertThat(firstPage.items()).hasSize(1);
        assertThat(firstPage.nextCursor()).isPresent();

        assertThat(client.streamAllShellDescriptors(1).map(AssetAdministrationShellDescriptor::getId))
                .containsAll(ids)
                .doesNotHaveDuplicates();
        assertThat(client.streamAllShellDescriptors().map(AssetAdministrationShellDescriptor::getId)).containsAll(ids);
    }

    @Test
    void filtersByAssetKindAndBase64EncodedAssetType() {
        var assetType = "urn:type:" + UUID.randomUUID();
        var instanceId = uniqueId("aas");
        var typeId = uniqueId("aas");
        client.postShellDescriptor(shell(instanceId, "i", AssetKind.INSTANCE, assetType));
        client.postShellDescriptor(shell(typeId, "t", AssetKind.TYPE, assetType));

        var byType = client.streamAllShellDescriptors(ShellDescriptorFilter.none().withAssetType(assetType))
                .map(AssetAdministrationShellDescriptor::getId).toList();
        var byTypeAndKind = client.streamAllShellDescriptors(
                        ShellDescriptorFilter.none().withAssetType(assetType).withAssetKind(AssetKind.TYPE), 1)
                .map(AssetAdministrationShellDescriptor::getId).toList();

        assertThat(byType).containsExactlyInAnyOrder(instanceId, typeId);
        assertThat(byTypeAndKind).containsExactly(typeId);
    }

    @Test
    void nestedSubmodelDescriptorLifecycle() {
        var aasId = uniqueId("aas");
        client.postShellDescriptor(shell(aasId, "n1"));
        var smIds = Stream.generate(() -> uniqueId("sm")).limit(3).toList();
        smIds.forEach(smId -> client.postSubmodelDescriptor(aasId, submodel(smId, "s")));

        var firstPage = client.getAllSubmodelDescriptors(aasId, PageRequest.of(2));
        assertThat(firstPage.items()).hasSize(2);
        assertThat(firstPage.nextCursor()).isPresent();
        assertThat(client.streamAllSubmodelDescriptors(aasId, 1).map(SubmodelDescriptor::getId))
                .containsExactlyInAnyOrderElementsOf(smIds);

        client.putSubmodelDescriptor(aasId, submodel(smIds.get(0), "updated"));
        assertThat(client.getSubmodelDescriptor(aasId, smIds.get(0)).getIdShort()).isEqualTo("updated");
        assertThat(client.getShellDescriptor(aasId).getSubmodelDescriptors())
                .extracting(SubmodelDescriptor::getId).containsExactlyInAnyOrderElementsOf(smIds);

        client.deleteSubmodelDescriptor(aasId, smIds.get(2));
        assertThat(client.findSubmodelDescriptor(aasId, smIds.get(2))).isEmpty();
        assertThatThrownBy(() -> client.deleteSubmodelDescriptor(aasId, smIds.get(2)))
                .isInstanceOfSatisfying(ShellSubmodelDescriptorNotFoundException.class, e -> {
                    assertThat(e.getAasId()).isEqualTo(aasId);
                    assertThat(e.getSubmodelId()).isEqualTo(smIds.get(2));
                });
    }

    @Test
    void nestedConflictsUpsertAndNotFound() {
        var aasId = uniqueId("aas");
        client.postShellDescriptor(shell(aasId, "n2"));
        var smId = uniqueId("sm");
        client.postSubmodelDescriptor(aasId, submodel(smId, "s1"));

        assertThatThrownBy(() -> client.postSubmodelDescriptor(aasId, submodel(smId, "s1")))
                .isInstanceOf(ConflictException.class);

        client.upsertSubmodelDescriptor(aasId, submodel(smId, "upserted"));
        assertThat(client.getSubmodelDescriptor(aasId, smId).getIdShort()).isEqualTo("upserted");
        var newSmId = uniqueId("sm");
        client.upsertSubmodelDescriptor(aasId, submodel(newSmId, "fresh"));
        assertThat(client.getSubmodelDescriptor(aasId, newSmId).getIdShort()).isEqualTo("fresh");

        assertThatThrownBy(() -> client.putSubmodelDescriptor(aasId, submodel(uniqueId("sm"), "x")))
                .isInstanceOf(ShellSubmodelDescriptorNotFoundException.class);
        var unknownShell = uniqueId("aas");
        assertThatThrownBy(() -> client.getAllSubmodelDescriptors(unknownShell, PageRequest.unpaged()))
                .isInstanceOf(ShellDescriptorNotFoundException.class);
        assertThatThrownBy(() -> client.postSubmodelDescriptor(unknownShell, submodel(uniqueId("sm"), "x")))
                .isInstanceOf(ShellDescriptorNotFoundException.class);
    }

    @Test
    void queryBulkAndRecentChangesAreRejectedLocallyForV30Server() {
        var query = AasQuery.parse("{\"$condition\":{\"$eq\":[{\"$strVal\":\"a\"},{\"$strVal\":\"a\"}]}}");

        assertThatThrownBy(() -> client.queryShellDescriptors(query, PageRequest.unpaged()))
                .isInstanceOf(OperationNotSupportedByProfileException.class);
        assertThatThrownBy(() -> client.deleteShellDescriptorsBulk(List.of(uniqueId("aas"))))
                .isInstanceOf(OperationNotSupportedByProfileException.class);
        assertThatThrownBy(() -> client.getRecentlyChangedShellDescriptors(RecentChangesFilter.none(), PageRequest.unpaged()))
                .isInstanceOf(OperationNotSupportedByProfileException.class);
    }
}
