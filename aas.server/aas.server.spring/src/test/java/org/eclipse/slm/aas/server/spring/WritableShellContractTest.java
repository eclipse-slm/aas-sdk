package org.eclipse.slm.aas.server.spring;

import org.eclipse.digitaltwin.aas4j.v3.model.ConceptDescription;
import org.eclipse.digitaltwin.aas4j.v3.model.DataTypeDefXsd;
import org.eclipse.digitaltwin.aas4j.v3.model.KeyTypes;
import org.eclipse.digitaltwin.aas4j.v3.model.Property;
import org.eclipse.digitaltwin.aas4j.v3.model.Reference;
import org.eclipse.digitaltwin.aas4j.v3.model.ReferenceTypes;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultConceptDescription;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultKey;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultProperty;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultReference;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultSubmodel;
import org.eclipse.slm.aas.clients.conceptdescriptionrepository.ConceptDescriptionRepositoryClient;
import org.eclipse.slm.aas.clients.core.error.ConflictException;
import org.eclipse.slm.aas.clients.core.error.NotFoundException;
import org.eclipse.slm.aas.clients.core.profile.DetectionFallback;
import org.eclipse.slm.aas.clients.shellrepository.AasRepositoryClient;
import org.eclipse.slm.aas.clients.shellservice.AasServiceClient;
import org.eclipse.slm.aas.clients.submodelrepository.SubmodelRepositoryClient;
import org.eclipse.slm.aas.core.attachment.Attachment;
import org.eclipse.slm.aas.core.paging.PageRequest;
import org.eclipse.slm.aas.core.profile.AasRepositoryProfile;
import org.eclipse.slm.aas.core.profile.AasServiceProfile;
import org.eclipse.slm.aas.core.profile.ConceptDescriptionRepositoryProfile;
import org.eclipse.slm.aas.core.version.ApiVersion;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;

import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The SDK's AAS Repository, AAS Service and Concept Description Repository clients against the writable endpoints:
 * they detect the Full profiles (SSP-001) with {@link DetectionFallback#FAIL} and use shell, asset information,
 * thumbnail, submodel reference, superpath and concept description writes.
 */
@SpringBootTest(classes = TestApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class WritableShellContractTest {

    @LocalServerPort
    int port;

    static Stream<Arguments> endpoints() {
        return Stream.of(Arguments.of("/w30/tenant-1", ApiVersion.V3_0), Arguments.of("/w31", ApiVersion.V3_1),
                Arguments.of("/w32", ApiVersion.V3_2));
    }

    private String url(String basePath) {
        return "http://localhost:" + port + basePath;
    }

    private AasRepositoryClient shells(String basePath) {
        return AasRepositoryClient.builder(url(basePath)).detectProfile(DetectionFallback.FAIL).build();
    }

    private static String id(String kind, String name, ApiVersion version) {
        return "urn:aas-sdk:test:" + kind + ":" + name + ":" + version;
    }

    @ParameterizedTest
    @MethodSource("endpoints")
    void detectsTheFullProfiles(String basePath, ApiVersion version) {
        assertThat(shells(basePath).activeProfiles().profiles())
                .containsExactly(AasRepositoryProfile.of(version, "SSP-001").orElseThrow());
        assertThat(AasServiceClient.builder(url(basePath)).detectProfile(DetectionFallback.FAIL).build()
                .activeProfiles().profiles()).containsExactly(AasServiceProfile.of(version, "SSP-001").orElseThrow());
        assertThat(ConceptDescriptionRepositoryClient.builder(url(basePath)).detectProfile(DetectionFallback.FAIL)
                .build().activeProfiles().profiles())
                .containsExactly(ConceptDescriptionRepositoryProfile.of(version, "SSP-001").orElseThrow());
    }

    @ParameterizedTest
    @MethodSource("endpoints")
    void createsReplacesAndDeletesShells(String basePath, ApiVersion version) {
        var client = shells(basePath);
        var shell = FixtureShellProvider.shell(id("aas", "Crud", version), "Crud");

        assertThat(client.postShell(shell).getId()).isEqualTo(shell.getId());
        assertThatThrownBy(() -> client.postShell(shell)).isInstanceOf(ConflictException.class);
        shell.setIdShort("Replaced");
        client.putShell(shell);
        assertThat(client.getShell(shell.getId()).getIdShort()).isEqualTo("Replaced");
        assertThat(client.upsertShell(FixtureShellProvider.shell(id("aas", "Upserted", version), "Upserted"))
                .getIdShort()).isEqualTo("Upserted");
        client.deleteShell(shell.getId());
        assertThat(client.findShell(shell.getId())).isEmpty();
        assertThatThrownBy(() -> client.deleteShell(shell.getId())).isInstanceOf(NotFoundException.class);
    }

    @ParameterizedTest
    @MethodSource("endpoints")
    void writesAssetInformationThumbnailsAndReferences(String basePath, ApiVersion version) {
        var client = shells(basePath);
        var shellId = id("aas", "Parts", version);
        client.postShell(FixtureShellProvider.shell(shellId, "Parts"));
        var shell = client.shell(shellId);

        var info = shell.getAssetInformation();
        info.setGlobalAssetId("urn:aas-sdk:test:asset:changed");
        shell.putAssetInformation(info);
        assertThat(shell.getAssetInformation().getGlobalAssetId()).isEqualTo("urn:aas-sdk:test:asset:changed");

        assertThat(shell.findThumbnail()).isEmpty();
        shell.putThumbnail(Attachment.of(new byte[] {1, 2, 3}, "image/png", "parts.png"));
        assertThat(shell.getThumbnail().content()).containsExactly(1, 2, 3);
        shell.deleteThumbnail();
        assertThat(shell.findThumbnail()).isEmpty();

        var submodelId = id("sm", "Referenced", version);
        Reference reference = new DefaultReference.Builder().type(ReferenceTypes.MODEL_REFERENCE)
                .keys(new DefaultKey.Builder().type(KeyTypes.SUBMODEL).value(submodelId).build()).build();
        shell.postSubmodelReference(reference);
        assertThatThrownBy(() -> shell.postSubmodelReference(reference)).isInstanceOf(ConflictException.class);
        assertThat(shell.getAllSubmodelReferences(PageRequest.unpaged()).items()).hasSize(1);
        shell.deleteSubmodelReference(submodelId);
        assertThat(shell.getAllSubmodelReferences(PageRequest.unpaged()).items()).isEmpty();
    }

    @ParameterizedTest
    @MethodSource("endpoints")
    void writesThroughTheSuperpathsAndDeletesSubmodelsWithTheirReference(String basePath, ApiVersion version) {
        var submodelId = id("sm", "Superpath", version);
        SubmodelRepositoryClient.builder(url(basePath)).build()
                .postSubmodel(new DefaultSubmodel.Builder().id(submodelId).idShort("Superpath").build());
        var shellId = id("aas", "Superpath", version);
        var client = shells(basePath);
        client.postShell(FixtureShellProvider.shell(shellId, "Superpath", submodelId));
        var shell = client.shell(shellId);

        shell.submodel(submodelId).postSubmodelElement(new DefaultProperty.Builder().idShort("Speed")
                .valueType(DataTypeDefXsd.INT).value("7").build());
        assertThat(((Property) shell.submodel(submodelId).getSubmodelElement("Speed")).getValue()).isEqualTo("7");

        shell.deleteSubmodel(submodelId);
        assertThat(SubmodelRepositoryClient.builder(url(basePath)).build().findSubmodel(submodelId)).isEmpty();
        assertThat(client.getShell(shellId).getSubmodels()).isEmpty();
    }

    @ParameterizedTest
    @MethodSource("endpoints")
    void replacesTheShellOfTheAasServiceForm(String basePath, ApiVersion version) {
        var service = AasServiceClient.builder(url(basePath)).detectProfile(DetectionFallback.FAIL).build();
        var shell = service.getAssetAdministrationShell();
        shell.setIdShort("Renamed" + version.minor());
        service.putAssetAdministrationShell(shell);
        assertThat(service.getAssetAdministrationShell().getIdShort()).isEqualTo("Renamed" + version.minor());
    }

    @ParameterizedTest
    @MethodSource("endpoints")
    void createsReplacesAndDeletesConceptDescriptions(String basePath, ApiVersion version) {
        var client = ConceptDescriptionRepositoryClient.builder(url(basePath)).detectProfile(DetectionFallback.FAIL)
                .build();
        ConceptDescription conceptDescription = new DefaultConceptDescription.Builder()
                .id(id("cd", "Speed", version)).idShort("Speed").build();

        assertThat(client.postConceptDescription(conceptDescription).getIdShort()).isEqualTo("Speed");
        assertThatThrownBy(() -> client.postConceptDescription(conceptDescription))
                .isInstanceOf(ConflictException.class);
        conceptDescription.setIdShort("Velocity");
        client.putConceptDescription(conceptDescription);
        assertThat(client.getConceptDescription(conceptDescription.getId()).getIdShort()).isEqualTo("Velocity");
        client.deleteConceptDescription(conceptDescription.getId());
        assertThat(client.findConceptDescription(conceptDescription.getId())).isEmpty();
        assertThat(client.getAllConceptDescriptions(PageRequest.unpaged()).items())
                .extracting(ConceptDescription::getId).doesNotContain(conceptDescription.getId());
    }
}
