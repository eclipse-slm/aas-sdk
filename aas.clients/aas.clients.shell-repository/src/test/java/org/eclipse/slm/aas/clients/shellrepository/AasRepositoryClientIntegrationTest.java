package org.eclipse.slm.aas.clients.shellrepository;

import org.eclipse.slm.aas.core.profile.AasRepositoryProfile;
import org.eclipse.digitaltwin.aas4j.v3.model.AssetAdministrationShell;
import org.eclipse.digitaltwin.aas4j.v3.model.KeyTypes;
import org.eclipse.digitaltwin.aas4j.v3.model.ReferenceTypes;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultKey;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultReference;
import org.eclipse.slm.aas.clients.core.error.AasClientException;
import org.eclipse.slm.aas.clients.core.error.ConflictException;
import org.eclipse.slm.aas.clients.core.error.NotFoundException;
import org.eclipse.slm.aas.core.paging.PageRequest;
import org.eclipse.slm.aas.clients.core.profile.DetectionFallback;
import org.eclipse.slm.aas.core.serialization.SerializationFormat;
import org.eclipse.slm.aas.core.version.ApiVersion;
import org.eclipse.slm.aas.testcontainers.AasEnvironmentTestContainer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.eclipse.slm.aas.clients.shellrepository.Shells.assetId;

/**
 * AAS Repository API of the BaSyx AAS environment (milestone-15), including the AAS Service API below
 * {@code /shells/{id}} through {@link AasRepositoryClient#shell(String)}. Milestone-15 answers 404 for the nested
 * {@code /shells/{id}/submodels/{id}} superpath, so the nested Submodel Service client is covered by the WireMock tests.
 */
@Testcontainers
class AasRepositoryClientIntegrationTest {

    @Container
    static final AasEnvironmentTestContainer ENVIRONMENT = AasEnvironmentTestContainer.builder().build();

    private String prefix;
    private AasRepositoryClient client;

    @BeforeEach
    void setUp() {
        prefix = "urn:it:" + UUID.randomUUID() + ":";
        client = AasRepositoryClient.builder(ENVIRONMENT.getExternalUrl())
                .detectProfile(DetectionFallback.FAIL)
                .build();
    }

    private AssetAdministrationShell shell(String name) {
        var shell = Shells.shell(prefix + name, name);
        shell.getAssetInformation().setGlobalAssetId(prefix + "asset-" + name);
        shell.getAssetInformation().setSpecificAssetIds(List.of(assetId("serial", prefix + "sn")));
        return shell;
    }

    @Test
    void detectsTheRepositoryProfilesOfMilestone15() {
        assertThat(client.apiVersion()).isEqualTo(ApiVersion.V3_0);
        assertThat(client.activeProfiles().profiles()).containsExactly(AasRepositoryProfile.SSP_001_V3_0,
                AasRepositoryProfile.SSP_002_V3_0);
    }

    @Test
    void createsReadsReplacesAndDeletesShells() {
        client.postShell(shell("A"));
        assertThatThrownBy(() -> client.postShell(shell("A"))).isInstanceOf(ConflictException.class);

        var renamed = shell("A");
        renamed.setIdShort("Renamed");
        client.putShell(renamed);
        client.upsertShell(renamed);
        assertThatThrownBy(() -> client.putShell(shell("Missing")))
                .isInstanceOfSatisfying(ShellNotFoundException.class,
                        e -> assertThat(e.getAasId()).isEqualTo(prefix + "Missing"));

        assertThat(client.getShell(prefix + "A").getIdShort()).isEqualTo("Renamed");
        client.deleteShell(prefix + "A");
        assertThat(client.findShell(prefix + "A")).isEmpty();
        assertThatThrownBy(() -> client.deleteShell(prefix + "A")).isInstanceOf(ShellNotFoundException.class);
    }

    @Test
    void filtersByAssetIdsAndIdShortAndPagesWithCursor() {
        client.postShell(shell("A"));
        client.postShell(shell("B"));
        var bySerial = ShellFilter.none().withAssetIds(List.of(assetId("serial", prefix + "sn")));
        var bySerialAndGlobal = bySerial.withAssetIds(List.of(assetId("serial", prefix + "sn"),
                assetId("globalAssetId", prefix + "asset-B")));

        var first = client.getAllShells(bySerial, PageRequest.of(1));

        assertThat(first.items()).hasSize(1);
        assertThat(first.nextCursor()).isPresent();
        assertThat(client.streamAllShells(bySerial, 1).map(AssetAdministrationShell::getId))
                .containsExactlyInAnyOrder(prefix + "A", prefix + "B");
        // milestone-15 combines several asset ids with AND
        assertThat(client.streamAllShells(bySerialAndGlobal).map(AssetAdministrationShell::getId))
                .containsExactly(prefix + "B");
        assertThat(client.streamAllShells(ShellFilter.none().withIdShort("A")).map(AssetAdministrationShell::getId))
                .contains(prefix + "A").doesNotContain(prefix + "B");
    }

    @Test
    void boundClientWorksBelowTheShell() {
        client.postShell(shell("A"));
        var bound = client.shell(prefix + "A");
        var submodelRef = new DefaultReference.Builder().type(ReferenceTypes.MODEL_REFERENCE)
                .keys(new DefaultKey.Builder().type(KeyTypes.SUBMODEL).value(prefix + "sm").build()).build();

        bound.postSubmodelReference(submodelRef);

        assertThat(bound.getAssetInformation().getGlobalAssetId()).isEqualTo(prefix + "asset-A");
        assertThat(bound.streamAllSubmodelReferences().map(r -> r.getKeys().get(0).getValue()))
                .containsExactly(prefix + "sm");
        assertThatThrownBy(() -> bound.postSubmodelReference(submodelRef)).isInstanceOf(ConflictException.class);
        bound.deleteSubmodelReference(prefix + "sm");
        assertThat(bound.streamAllSubmodelReferences()).isEmpty();
        // milestone-15 has no /shells/{id}/submodels/{id} superpath
        assertThatThrownBy(() -> bound.submodel(prefix + "sm").getSubmodel()).isInstanceOf(NotFoundException.class);
    }

    @Test
    void serializesShellsAtTheRepositoryRoot() {
        client.postShell(shell("A"));

        var json = client.generateSerialization(List.of(prefix + "A"), List.of(), false, SerializationFormat.JSON);

        assertThat(json.contentType()).startsWith("application/json");
        assertThat(new String(json.content(), StandardCharsets.UTF_8)).contains(prefix + "A");
    }

    @Test
    void endpointsMilestone15DoesNotImplement() {
        client.postShell(shell("A"));
        // the $reference segment is parsed as a Base64 id
        assertThatThrownBy(() -> client.getAllShellsReference(ShellFilter.none(), PageRequest.unpaged()))
                .isInstanceOfSatisfying(AasClientException.class,
                        e -> assertThat(e.getStatus()).isIn(400, 404));
        // an existing shell: the 404 means "endpoint not supported", so it is no ShellNotFoundException
        var v32 = AasRepositoryClient.builder(ENVIRONMENT.getExternalUrl()).apiVersion(ApiVersion.V3_2).build();
        assertThatThrownBy(() -> v32.getSignedShell(prefix + "A"))
                .isInstanceOf(NotFoundException.class).isNotInstanceOf(ShellNotFoundException.class);
        assertThatThrownBy(() -> v32.getShellAtDate(prefix + "A", Instant.now()))
                .isInstanceOf(NotFoundException.class).isNotInstanceOf(ShellNotFoundException.class);
    }
}
