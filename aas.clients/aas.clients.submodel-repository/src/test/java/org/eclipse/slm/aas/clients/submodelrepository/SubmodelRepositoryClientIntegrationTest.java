package org.eclipse.slm.aas.clients.submodelrepository;

import org.eclipse.slm.aas.core.profile.SubmodelRepositoryProfile;
import org.eclipse.digitaltwin.aas4j.v3.model.KeyTypes;
import org.eclipse.digitaltwin.aas4j.v3.model.ReferenceTypes;
import org.eclipse.digitaltwin.aas4j.v3.model.Submodel;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultKey;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultReference;
import org.eclipse.slm.aas.clients.core.error.AasClientException;
import org.eclipse.slm.aas.clients.core.error.BadRequestException;
import org.eclipse.slm.aas.clients.core.error.ConflictException;
import org.eclipse.slm.aas.clients.core.error.NotFoundException;
import org.eclipse.slm.aas.core.paging.PageRequest;
import org.eclipse.slm.aas.clients.core.profile.DetectionFallback;
import org.eclipse.slm.aas.core.query.AasQuery;
import org.eclipse.slm.aas.core.serialization.SerializationFormat;
import org.eclipse.slm.aas.core.valueonly.ValueOnly;
import org.eclipse.slm.aas.core.version.ApiVersion;
import org.eclipse.slm.aas.clients.submodelservice.SubmodelElementNotFoundException;
import org.eclipse.slm.aas.core.profile.SubmodelServiceOperation;
import org.eclipse.slm.aas.testcontainers.AasEnvironmentTestContainer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Submodel Repository API of the BaSyx AAS environment (milestone-15), including the Submodel Service API below
 * {@code /submodels/{id}} through {@link SubmodelRepositoryClient#submodel(String)}. Query, recent changes, signature,
 * history and the {@code $metadata}/{@code $value}/{@code $reference}/{@code $path} lists of all submodels are not
 * implemented by milestone-15 and are covered by the WireMock tests.
 */
@Testcontainers
class SubmodelRepositoryClientIntegrationTest {

    @Container
    static final AasEnvironmentTestContainer ENVIRONMENT = AasEnvironmentTestContainer.builder().build();

    private String prefix;
    private SubmodelRepositoryClient client;

    @BeforeEach
    void setUp() {
        prefix = "urn:it:" + UUID.randomUUID() + ":";
        client = SubmodelRepositoryClient.builder(ENVIRONMENT.getExternalUrl())
                .detectProfile(DetectionFallback.FAIL)
                .build();
    }

    private Submodel submodel(String name, String semanticId) {
        var submodel = Submodels.submodel(prefix + name, name);
        submodel.setSemanticId(new DefaultReference.Builder().type(ReferenceTypes.EXTERNAL_REFERENCE)
                .keys(new DefaultKey.Builder().type(KeyTypes.GLOBAL_REFERENCE).value(semanticId).build())
                .build());
        return submodel;
    }

    @Test
    void detectsTheRepositoryProfilesOfMilestone15() {
        assertThat(client.apiVersion()).isEqualTo(ApiVersion.V3_0);
        assertThat(client.activeProfiles().profiles()).containsExactly(SubmodelRepositoryProfile.SSP_001_V3_0,
                SubmodelRepositoryProfile.SSP_002_V3_0, SubmodelRepositoryProfile.SSP_003_V3_0,
                SubmodelRepositoryProfile.SSP_004_V3_0);
    }

    @Test
    void createsReadsReplacesAndDeletesSubmodels() {
        var created = client.postSubmodel(submodel("A", prefix + "sem"));
        assertThatThrownBy(() -> client.postSubmodel(submodel("A", prefix + "sem")))
                .isInstanceOf(ConflictException.class);

        var renamed = submodel("A", prefix + "sem");
        renamed.setIdShort("Renamed");
        client.putSubmodel(renamed);
        client.upsertSubmodel(renamed);
        // milestone-15 does not create on PUT
        assertThatThrownBy(() -> client.putSubmodel(submodel("Missing", prefix + "sem")))
                .isInstanceOfSatisfying(SubmodelNotFoundException.class,
                        e -> assertThat(e.getSubmodelId()).isEqualTo(prefix + "Missing"));

        assertThat(created.getId()).isEqualTo(prefix + "A");
        assertThat(client.getSubmodel(prefix + "A").getIdShort()).isEqualTo("Renamed");
        client.deleteSubmodel(prefix + "A");
        assertThat(client.findSubmodel(prefix + "A")).isEmpty();
        assertThatThrownBy(() -> client.deleteSubmodel(prefix + "A")).isInstanceOf(SubmodelNotFoundException.class);
    }

    @Test
    void filtersBySemanticIdAndPagesWithCursor() {
        var semanticId = prefix + "sem";
        client.postSubmodel(submodel("A", semanticId));
        client.postSubmodel(submodel("B", semanticId));
        client.postSubmodel(submodel("C", prefix + "other"));
        var filter = SubmodelFilter.none().withSemanticId(semanticId);

        var first = client.getAllSubmodels(filter, PageRequest.of(1));

        assertThat(first.items()).hasSize(1);
        assertThat(first.nextCursor()).isPresent();
        assertThat(client.streamAllSubmodels(filter, 1).map(Submodel::getId))
                .containsExactly(prefix + "A", prefix + "B");
        assertThat(client.streamAllSubmodels().map(Submodel::getId)).contains(prefix + "A", prefix + "C");
    }

    @Test
    void boundClientWorksBelowTheSubmodel() {
        client.postSubmodel(submodel("A", prefix + "sem"));
        var bound = client.submodel(prefix + "A");

        bound.patchSubmodelElementValue("Temp", ValueOnly.parse("\"42\""));

        assertThat(bound.getSubmodelElementValue("Temp").root().asInt()).isEqualTo(42);
        assertThat(bound.getSubmodelValue().get("Temp").asInt()).isEqualTo(42);
        assertThat(bound.getSubmodelMetadata().getSubmodelElements()).isEmpty();
        assertThatThrownBy(() -> bound.getSubmodelElement("Missing"))
                .isInstanceOf(SubmodelElementNotFoundException.class);
        assertThat(bound.supports(SubmodelServiceOperation.INVOKE_OPERATION)).isTrue();
    }

    @Test
    void serializesSubmodelsAtTheRepositoryRoot() {
        client.postSubmodel(submodel("A", prefix + "sem"));

        var json = client.generateSerialization(List.of(), List.of(prefix + "A"), false, SerializationFormat.JSON);

        assertThat(json.contentType()).startsWith("application/json");
        assertThat(new String(json.content(), StandardCharsets.UTF_8)).contains(prefix + "A");
    }

    @Test
    void endpointsMilestone15DoesNotImplement() {
        // the $metadata segment is parsed as a Base64 id
        assertThatThrownBy(() -> client.getAllSubmodelsMetadata(SubmodelFilter.none(), PageRequest.unpaged()))
                .isInstanceOf(BadRequestException.class);
        var v31 = SubmodelRepositoryClient.builder(ENVIRONMENT.getExternalUrl()).apiVersion(ApiVersion.V3_1).build();
        assertThatThrownBy(() -> v31.querySubmodels(AasQuery.parse("{\"$condition\":{\"$boolean\":true}}"),
                PageRequest.unpaged())).isInstanceOf(NotFoundException.class);
        client.postSubmodel(submodel("A", prefix + "sem"));
        assertThatThrownBy(() -> client.submodel(prefix + "A").getSubmodelReference())
                .isInstanceOf(NotFoundException.class);
        assertThatThrownBy(() -> client.submodel(prefix + "A").patchSubmodel(submodel("A", prefix + "sem")))
                .isInstanceOfSatisfying(AasClientException.class, e -> assertThat(e.getStatus()).isEqualTo(405));
    }
}
