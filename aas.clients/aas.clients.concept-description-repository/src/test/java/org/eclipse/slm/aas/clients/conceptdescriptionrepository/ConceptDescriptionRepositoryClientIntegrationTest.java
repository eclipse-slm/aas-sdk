package org.eclipse.slm.aas.clients.conceptdescriptionrepository;

import org.eclipse.slm.aas.core.profile.ConceptDescriptionRepositoryProfile;
import org.eclipse.digitaltwin.aas4j.v3.model.ConceptDescription;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultDataSpecificationIec61360;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultEmbeddedDataSpecification;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultLangStringPreferredNameTypeIec61360;
import org.eclipse.slm.aas.clients.core.error.AasClientException;
import org.eclipse.slm.aas.clients.core.error.BadRequestException;
import org.eclipse.slm.aas.clients.core.error.ConflictException;
import org.eclipse.slm.aas.clients.core.error.NotFoundException;
import org.eclipse.slm.aas.core.paging.PageRequest;
import org.eclipse.slm.aas.clients.core.profile.DetectionFallback;
import org.eclipse.slm.aas.core.query.AasQuery;
import org.eclipse.slm.aas.core.version.ApiVersion;
import org.eclipse.slm.aas.testcontainers.AasEnvironmentTestContainer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.eclipse.slm.aas.clients.conceptdescriptionrepository.ConceptDescriptions.IEC61360;
import static org.eclipse.slm.aas.clients.conceptdescriptionrepository.ConceptDescriptions.globalReference;

/**
 * Concept Description Repository API of the BaSyx AAS environment (milestone-15), which reports it as
 * {@code ConceptDescriptionServiceSpecification/SSP-001}. Query, recent changes and signature are not implemented by
 * milestone-15 and are covered by the WireMock tests; {@code /serialization} of the environment needs shells and is
 * covered by the WireMock tests as well.
 */
@Testcontainers
class ConceptDescriptionRepositoryClientIntegrationTest {

    @Container
    static final AasEnvironmentTestContainer ENVIRONMENT = AasEnvironmentTestContainer.builder().build();

    private String prefix;
    private ConceptDescriptionRepositoryClient client;

    @BeforeEach
    void setUp() {
        prefix = "urn:it:" + UUID.randomUUID() + ":";
        client = ConceptDescriptionRepositoryClient.builder(ENVIRONMENT.getExternalUrl())
                .detectProfile(DetectionFallback.FAIL)
                .build();
    }

    /** A concept description with a unique {@code isCaseOf} and an IEC 61360 data specification. */
    private ConceptDescription conceptDescription(String name) {
        var cd = ConceptDescriptions.conceptDescription(prefix + name, name);
        cd.setIsCaseOf(List.of(globalReference(prefix + "case:" + name)));
        cd.setEmbeddedDataSpecifications(List.of(new DefaultEmbeddedDataSpecification.Builder()
                .dataSpecification(globalReference(IEC61360))
                .dataSpecificationContent(new DefaultDataSpecificationIec61360.Builder()
                        .preferredName(new DefaultLangStringPreferredNameTypeIec61360.Builder()
                                .language("en").text(name).build())
                        .build())
                .build()));
        return cd;
    }

    @Test
    void detectsTheRepositoryProfileUnderTheBasyxName() {
        assertThat(client.apiVersion()).isEqualTo(ApiVersion.V3_0);
        assertThat(client.activeProfiles().profiles()).containsExactly(ConceptDescriptionRepositoryProfile.SSP_001_V3_0);
    }

    @Test
    void createsReadsReplacesAndDeletesConceptDescriptions() {
        var created = client.postConceptDescription(conceptDescription("A"));
        assertThatThrownBy(() -> client.postConceptDescription(conceptDescription("A")))
                .isInstanceOf(ConflictException.class);

        var renamed = conceptDescription("A");
        renamed.setIdShort("Renamed");
        client.putConceptDescription(renamed);
        var upserted = conceptDescription("A");
        upserted.setIdShort("Upserted");
        assertThat(client.upsertConceptDescription(upserted).getIdShort()).isEqualTo("Upserted");
        assertThat(client.getConceptDescription(prefix + "A").getIdShort()).isEqualTo("Upserted");
        client.putConceptDescription(renamed);
        // milestone-15 does not create on PUT
        assertThatThrownBy(() -> client.putConceptDescription(conceptDescription("Missing")))
                .isInstanceOfSatisfying(ConceptDescriptionNotFoundException.class,
                        e -> assertThat(e.getConceptDescriptionId()).isEqualTo(prefix + "Missing"));

        assertThat(created.getId()).isEqualTo(prefix + "A");
        assertThat(client.getConceptDescription(prefix + "A").getIdShort()).isEqualTo("Renamed");
        client.deleteConceptDescription(prefix + "A");
        assertThat(client.findConceptDescription(prefix + "A")).isEmpty();
        assertThatThrownBy(() -> client.deleteConceptDescription(prefix + "A"))
                .isInstanceOf(ConceptDescriptionNotFoundException.class);
    }

    @Test
    void filtersByIdShortIsCaseOfAndDataSpecification() {
        client.postConceptDescription(conceptDescription("A"));
        client.postConceptDescription(conceptDescription("B"));

        var byCase = client.getAllConceptDescriptions(
                ConceptDescriptionFilter.none().withIsCaseOf(globalReference(prefix + "case:B")), PageRequest.unpaged());
        var byIdShort = client.streamAllConceptDescriptions(ConceptDescriptionFilter.none().withIdShort("A"))
                .map(ConceptDescription::getId);
        var byDataSpecification = client.streamAllConceptDescriptions(
                ConceptDescriptionFilter.none().withDataSpecificationRef(globalReference(IEC61360)))
                .map(ConceptDescription::getId);

        assertThat(byCase.items()).extracting(ConceptDescription::getId).containsExactly(prefix + "B");
        assertThat(byIdShort).contains(prefix + "A").doesNotContain(prefix + "B");
        assertThat(byDataSpecification).contains(prefix + "A", prefix + "B");
    }

    @Test
    void pagesWithCursor() {
        client.postConceptDescription(conceptDescription("A"));
        client.postConceptDescription(conceptDescription("B"));

        var first = client.getAllConceptDescriptions(PageRequest.of(1));

        assertThat(first.items()).hasSize(1);
        assertThat(first.nextCursor()).isPresent();
        assertThat(client.streamAllConceptDescriptions(1).map(ConceptDescription::getId))
                .contains(prefix + "A", prefix + "B");
    }

    @Test
    void behaviourMilestone15DeviatesIn() {
        // more than one filter criterion per request
        assertThatThrownBy(() -> client.getAllConceptDescriptions(ConceptDescriptionFilter.none().withIdShort("A")
                .withIsCaseOf(globalReference(prefix + "case:A")), PageRequest.unpaged()))
                .isInstanceOf(BadRequestException.class);
        var v32 = ConceptDescriptionRepositoryClient.builder(ENVIRONMENT.getExternalUrl())
                .apiVersion(ApiVersion.V3_2).build();
        assertThatThrownBy(() -> v32.queryConceptDescriptions(AasQuery.parse("{\"$condition\":{\"$boolean\":true}}"),
                PageRequest.unpaged())).isInstanceOf(NotFoundException.class);
        client.postConceptDescription(conceptDescription("A"));
        assertThatThrownBy(() -> v32.getSignedConceptDescription(prefix + "A")).isInstanceOf(NotFoundException.class);
        // the $recent-changes segment is parsed as a Base64 id
        assertThatThrownBy(() -> v32.getRecentlyChangedConceptDescriptions(
                ConceptDescriptionRecentChangesFilter.none(), PageRequest.unpaged()))
                .isInstanceOfSatisfying(AasClientException.class, e -> assertThat(e.getStatus()).isEqualTo(400));
    }
}
