package org.eclipse.slm.aas.server.spring;

import org.eclipse.digitaltwin.aas4j.v3.model.Environment;
import org.eclipse.digitaltwin.aas4j.v3.model.Submodel;
import org.eclipse.digitaltwin.aas4j.v3.model.SubmodelElement;
import org.eclipse.digitaltwin.aas4j.v3.model.KeyTypes;
import org.eclipse.slm.aas.clients.core.profile.DetectionFallback;
import org.eclipse.slm.aas.clients.core.profile.OperationNotSupportedByProfileException;
import org.eclipse.slm.aas.clients.submodelrepository.SubmodelFilter;
import org.eclipse.slm.aas.clients.submodelrepository.SubmodelRepositoryClient;
import org.eclipse.slm.aas.core.json.AasJson;
import org.eclipse.slm.aas.core.modifier.Modifiers;
import org.eclipse.slm.aas.core.paging.PageRequest;
import org.eclipse.slm.aas.core.profile.SubmodelRepositoryProfile;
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

/** The SDK's own Submodel Repository client against the three endpoints of {@link TestApplication}. */
@SpringBootTest(classes = TestApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class SubmodelRepositoryContractTest {

    @LocalServerPort
    int port;

    static Stream<Arguments> endpoints() {
        return Stream.of(Arguments.of("/v30/tenant-1", ApiVersion.V3_0), Arguments.of("/v31", ApiVersion.V3_1),
                Arguments.of("/v32", ApiVersion.V3_2));
    }

    private SubmodelRepositoryClient client(String basePath) {
        return SubmodelRepositoryClient.builder("http://localhost:" + port + basePath)
                .detectProfile(DetectionFallback.FAIL).build();
    }

    @ParameterizedTest
    @MethodSource("endpoints")
    void clientDetectsTheReadProfileAndTheVersion(String basePath, ApiVersion version) {
        var client = client(basePath);

        assertThat(client.apiVersion()).isEqualTo(version);
        assertThat(client.activeProfiles().profiles())
                .containsExactly(SubmodelRepositoryProfile.of(version, "SSP-002").orElseThrow());
    }

    @ParameterizedTest
    @MethodSource("endpoints")
    void readsSubmodelsAndTheirRepresentations(String basePath, ApiVersion version) {
        var client = client(basePath);

        assertThat(client.getSubmodel(FIXTURE_ID, Modifiers.of(Modifiers.Extent.WITH_BLOB_VALUE)))
                .isEqualTo(FixtureProvider.fixture());
        assertThat(client.findSubmodel("urn:missing")).isEmpty();
        var submodel = client.submodel(FIXTURE_ID);
        assertThat(submodel.getSubmodelMetadata().getSubmodelElements()).isEmpty();
        assertThat(submodel.getSubmodelValue().get("Nameplate.Address.City").toString()).contains("Berlin");
        assertThat(submodel.getSubmodelReference().getKeys().getFirst().getType()).isEqualTo(KeyTypes.SUBMODEL);
        assertThat(submodel.getSubmodelPath(Modifiers.of(Modifiers.Level.CORE))).hasSize(17).contains("Nameplate", "Device");
        assertThat(submodel.getSubmodel(Modifiers.of(Modifiers.Level.CORE)).getSubmodelElements()).hasSize(17);
    }

    @ParameterizedTest
    @MethodSource("endpoints")
    void listsSubmodelsWithPagingAndFilters(String basePath, ApiVersion version) {
        var client = client(basePath);

        var first = client.getAllSubmodels(PageRequest.of(1));
        assertThat(first.items()).extracting(Submodel::getId).containsExactly(FIXTURE_ID);
        assertThat(client.getAllSubmodels(new PageRequest(1, first.nextCursor().orElseThrow())).items())
                .extracting(Submodel::getId).containsExactly(SECOND_ID);
        assertThat(client.streamAllSubmodels(1)).extracting(Submodel::getId).containsExactly(FIXTURE_ID, SECOND_ID);
        var bySemanticId = SubmodelFilter.none().withSemanticId("urn:aas-sdk:test:semantic:fixture");
        assertThat(client.getAllSubmodels(bySemanticId, PageRequest.unpaged()).items()).hasSize(1);
        assertThat(client.getAllSubmodels(SubmodelFilter.none().withIdShort("Second"), PageRequest.unpaged()).items())
                .extracting(Submodel::getId).containsExactly(SECOND_ID);
        assertThat(client.getAllSubmodelsMetadata(SubmodelFilter.none(), PageRequest.unpaged()).items()).hasSize(2);
        assertThat(client.getAllSubmodelsValue(SubmodelFilter.none(), PageRequest.unpaged()).items()).hasSize(2);
        assertThat(client.getAllSubmodelsReference(SubmodelFilter.none(), PageRequest.unpaged()).items()).hasSize(2);
        assertThat(client.getAllSubmodelsPath(bySemanticId, PageRequest.unpaged(), Modifiers.of(Modifiers.Level.CORE)).items())
                .hasSize(17);
    }

    @ParameterizedTest
    @MethodSource("endpoints")
    void readsSubmodelElements(String basePath, ApiVersion version) {
        var submodel = client(basePath).submodel(FIXTURE_ID);

        assertThat(submodel.streamAllSubmodelElements(3)).extracting(SubmodelElement::getIdShort).hasSize(17)
                .startsWith("Temperature", "Count", "Enabled");
        var values = submodel.getAllSubmodelElementsValue(PageRequest.of(4));
        assertThat(values.hasNext()).isTrue();
        assertThat(submodel.getAllSubmodelElementsMetadata(PageRequest.unpaged()).items()).hasSize(17);
        assertThat(submodel.getAllSubmodelElementsReference(PageRequest.of(2)).items()).hasSize(2);
        assertThat(submodel.getAllSubmodelElementsPath(PageRequest.unpaged()).items())
                .contains("Nameplate.Address.City", "Readings[1]", "Device.Status");

        assertThat(submodel.getSubmodelElement("Nameplate.Address.City").getIdShort()).isEqualTo("City");
        assertThat(submodel.getSubmodelElementValue("Readings[1]").root().toString()).contains("2");
        assertThat(submodel.getSubmodelElementMetadata("Temperature").getIdShort()).isEqualTo("Temperature");
        assertThat(submodel.getSubmodelElementReference("Readings[1]").getKeys()).hasSize(3);
        assertThat(submodel.getSubmodelElementPath("Nameplate")).containsExactly("Nameplate", "Nameplate.Serial",
                "Nameplate.Address", "Nameplate.Address.City");
        assertThat(submodel.findSubmodelElement("Missing")).isEmpty();
    }

    @ParameterizedTest
    @MethodSource("endpoints")
    void generatesTheJsonSerialization(String basePath, ApiVersion version) throws Exception {
        var attachment = client(basePath).generateSerialization(List.of(), List.of(FIXTURE_ID), false,
                SerializationFormat.JSON);

        assertThat(attachment.contentType()).startsWith("application/json");
        var environment = AasJson.mapper().readValue(attachment.content(), Environment.class);
        assertThat(environment.getSubmodels()).containsExactly(FixtureProvider.fixture());
    }

    @ParameterizedTest
    @MethodSource("endpoints")
    void theClientRefusesWritesBecauseTheProfileIsReadOnly(String basePath, ApiVersion version) {
        var client = client(basePath);

        assertThatThrownBy(() -> client.putSubmodel(FixtureProvider.fixture()))
                .isInstanceOf(OperationNotSupportedByProfileException.class);
    }
}
