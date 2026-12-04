package org.eclipse.slm.aas.server.spring;

import org.eclipse.digitaltwin.aas4j.v3.model.AssetAdministrationShell;
import org.eclipse.digitaltwin.aas4j.v3.model.Environment;
import org.eclipse.digitaltwin.aas4j.v3.model.KeyTypes;
import org.eclipse.digitaltwin.aas4j.v3.model.Reference;
import org.eclipse.digitaltwin.aas4j.v3.model.Submodel;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultSpecificAssetId;
import org.eclipse.slm.aas.clients.core.error.NotFoundException;
import org.eclipse.slm.aas.clients.core.error.NotImplementedException;
import org.eclipse.slm.aas.clients.core.profile.DetectionFallback;
import org.eclipse.slm.aas.clients.core.profile.OperationNotSupportedByProfileException;
import org.eclipse.slm.aas.clients.shellrepository.AasRepositoryClient;
import org.eclipse.slm.aas.clients.shellrepository.ShellFilter;
import org.eclipse.slm.aas.core.json.AasJson;
import org.eclipse.slm.aas.core.modifier.Modifiers;
import org.eclipse.slm.aas.core.paging.PageRequest;
import org.eclipse.slm.aas.core.profile.AasRepositoryProfile;
import org.eclipse.slm.aas.core.serialization.SerializationFormat;
import org.eclipse.slm.aas.core.version.ApiVersion;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;

import java.util.List;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.eclipse.slm.aas.server.spring.FixtureProvider.FIXTURE_ID;
import static org.eclipse.slm.aas.server.spring.FixtureProvider.SECOND_ID;
import static org.eclipse.slm.aas.server.spring.FixtureShellProvider.COMPARABLE_SHELL_ID;
import static org.eclipse.slm.aas.server.spring.FixtureShellProvider.FIXTURE_SHELL_ID;
import static org.eclipse.slm.aas.server.spring.FixtureShellProvider.THUMBNAIL_SHELL_ID;

/**
 * The SDK's own AAS Repository client, with its bound AAS Service and Submodel Service clients for the superpaths,
 * against the three endpoints of {@link TestApplication}.
 */
@SpringBootTest(classes = TestApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class AasRepositoryContractTest {

    @LocalServerPort
    int port;

    static Stream<Arguments> endpoints() {
        return Stream.of(Arguments.of("/v30/tenant-1", ApiVersion.V3_0), Arguments.of("/v31", ApiVersion.V3_1),
                Arguments.of("/v32", ApiVersion.V3_2));
    }

    private AasRepositoryClient client(String basePath) {
        return AasRepositoryClient.builder("http://localhost:" + port + basePath)
                .detectProfile(DetectionFallback.FAIL).build();
    }

    private static List<String> submodelIds(List<Reference> references) {
        return references.stream().map(r -> r.getKeys().getFirst().getValue()).toList();
    }

    @ParameterizedTest
    @MethodSource("endpoints")
    void clientDetectsTheReadProfileAndTheVersion(String basePath, ApiVersion version) {
        var client = client(basePath);

        assertThat(client.apiVersion()).isEqualTo(version);
        assertThat(client.activeProfiles().profiles())
                .containsExactly(AasRepositoryProfile.of(version, "SSP-002").orElseThrow());
    }

    @ParameterizedTest
    @MethodSource("endpoints")
    void readsShellsWithTheirMergedSubmodelReferences(String basePath, ApiVersion version) {
        var client = client(basePath);

        var shell = client.getShell(FIXTURE_SHELL_ID);
        assertThat(shell.getIdShort()).isEqualTo("FixtureShell");
        // its own reference first, then the one FixtureProvider contributes
        assertThat(submodelIds(shell.getSubmodels())).containsExactly(FIXTURE_ID, SECOND_ID);
        assertThat(client.findShell("urn:missing")).isEmpty();
        var bound = client.shell(FIXTURE_SHELL_ID);
        assertThat(bound.getAssetAdministrationShellReference().getKeys().getFirst().getType())
                .isEqualTo(KeyTypes.ASSET_ADMINISTRATION_SHELL);
        assertThat(bound.getAssetInformation().getGlobalAssetId()).isEqualTo("urn:aas-sdk:test:asset:FixtureShell");
        assertThat(bound.findThumbnail()).isEmpty();
        assertThatThrownBy(() -> client.shell(THUMBNAIL_SHELL_ID).getThumbnail())
                .isInstanceOf(NotImplementedException.class);
        assertThat(submodelIds(bound.streamAllSubmodelReferences(1).toList())).containsExactly(FIXTURE_ID, SECOND_ID);
    }

    @ParameterizedTest
    @MethodSource("endpoints")
    void listsShellsWithPagingAndFilters(String basePath, ApiVersion version) {
        var client = client(basePath);

        var first = client.getAllShells(PageRequest.of(2));
        assertThat(first.items()).extracting(AssetAdministrationShell::getId)
                .containsExactly(COMPARABLE_SHELL_ID, FIXTURE_SHELL_ID);
        assertThat(client.getAllShells(new PageRequest(2, first.nextCursor().orElseThrow())).items())
                .extracting(AssetAdministrationShell::getId).containsExactly(THUMBNAIL_SHELL_ID);
        assertThat(client.streamAllShells(1)).hasSize(3);
        assertThat(client.getAllShells(ShellFilter.none().withIdShort("ThumbnailShell"), PageRequest.unpaged())
                .items()).extracting(AssetAdministrationShell::getId).containsExactly(THUMBNAIL_SHELL_ID);
        var serial = new DefaultSpecificAssetId.Builder().name("serial").value("FixtureShell-sn").build();
        var global = new DefaultSpecificAssetId.Builder().name("globalAssetId")
                .value("urn:aas-sdk:test:asset:ComparableShell").build();
        assertThat(client.getAllShells(ShellFilter.none().withAssetIds(List.of(serial)), PageRequest.unpaged())
                .items()).extracting(AssetAdministrationShell::getId).containsExactly(FIXTURE_SHELL_ID);
        assertThat(client.getAllShells(ShellFilter.none().withAssetIds(List.of(global)), PageRequest.unpaged())
                .items()).extracting(AssetAdministrationShell::getId).containsExactly(COMPARABLE_SHELL_ID);
        assertThat(client.getAllShellsReference(ShellFilter.none(), PageRequest.unpaged()).items()).hasSize(3);
    }

    @ParameterizedTest
    @MethodSource("endpoints")
    void readsTheSubmodelsOfAShellThroughTheSuperpath(String basePath, ApiVersion version) {
        var shell = client(basePath).shell(FIXTURE_SHELL_ID);

        assertThat(shell.submodel(FIXTURE_ID).getSubmodel(Modifiers.of(Modifiers.Extent.WITH_BLOB_VALUE)))
                .isEqualTo(FixtureProvider.fixture());
        assertThat(shell.submodel(SECOND_ID).getSubmodelMetadata().getIdShort()).isEqualTo("Second");
        assertThat(shell.submodel(FIXTURE_ID).getSubmodelValue().get("Nameplate.Address.City").toString())
                .contains("Berlin");
        // the submodel exists, but the shell does not reference it
        assertThatThrownBy(() -> client(basePath).shell(THUMBNAIL_SHELL_ID).submodel(FIXTURE_ID).getSubmodelMetadata())
                .isInstanceOf(NotFoundException.class);
    }

    @ParameterizedTest
    @MethodSource("endpoints")
    void generatesTheJsonSerializationWithShellsAndConceptDescriptions(String basePath, ApiVersion version)
            throws Exception {
        var attachment = client(basePath).generateSerialization(List.of(FIXTURE_SHELL_ID), List.of(SECOND_ID), true,
                SerializationFormat.JSON);

        var environment = AasJson.mapper().readValue(attachment.content(), Environment.class);
        assertThat(environment.getAssetAdministrationShells()).extracting(AssetAdministrationShell::getId)
                .containsExactly(FIXTURE_SHELL_ID);
        assertThat(environment.getSubmodels()).extracting(Submodel::getId).containsExactly(SECOND_ID);
        assertThat(environment.getConceptDescriptions()).containsExactlyElementsOf(
                FixtureConceptDescriptionProvider.all());
    }

    @ParameterizedTest
    @MethodSource("endpoints")
    void theClientRefusesWritesBecauseTheProfileIsReadOnly(String basePath, ApiVersion version) {
        var client = client(basePath);

        assertThatThrownBy(() -> client.putShell(FixtureShellProvider.comparable()))
                .isInstanceOf(OperationNotSupportedByProfileException.class);
        assertThatThrownBy(() -> client.shell(FIXTURE_SHELL_ID).deleteThumbnail())
                .isInstanceOf(OperationNotSupportedByProfileException.class);
    }
}
