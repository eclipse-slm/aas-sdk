package org.eclipse.slm.aas.clients.submodelregistry;

import org.eclipse.slm.aas.core.profile.SubmodelRegistryProfile;
import org.eclipse.digitaltwin.aas4j.v3.model.SubmodelDescriptor;
import org.eclipse.slm.aas.clients.core.error.ConflictException;
import org.eclipse.slm.aas.core.paging.PageRequest;
import org.eclipse.slm.aas.clients.core.profile.DetectionFallback;
import org.eclipse.slm.aas.clients.core.profile.OperationNotSupportedByProfileException;
import org.eclipse.slm.aas.core.query.AasQuery;
import org.eclipse.slm.aas.core.version.ApiVersion;
import org.eclipse.slm.aas.testcontainers.SubmodelRegistryTestContainer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.eclipse.slm.aas.clients.submodelregistry.Descriptors.descriptor;

@Testcontainers
class SubmodelRegistryClientIntegrationTest {

    @Container
    static final SubmodelRegistryTestContainer REGISTRY = SubmodelRegistryTestContainer.builder().build();

    private SubmodelRegistryClient client;

    @BeforeEach
    void setUp() {
        client = SubmodelRegistryClient.builder(REGISTRY.getExternalUrl())
                .detectProfile(DetectionFallback.FAIL)
                .build();
    }

    private static String uniqueId() {
        return "https://example.com/ids/sm/" + UUID.randomUUID() + "?x=ä";
    }

    @Test
    void detectsBasyxProfile() {
        assertThat(client.activeProfiles().profiles()).containsExactly(SubmodelRegistryProfile.SSP_001_V3_0);
        assertThat(client.apiVersion()).isEqualTo(ApiVersion.V3_0);
    }

    @Test
    void createGetFindDelete() {
        var id = uniqueId();

        client.postSubmodelDescriptor(descriptor(id, "s1"));

        assertThat(client.getSubmodelDescriptor(id).getIdShort()).isEqualTo("s1");
        assertThat(client.findSubmodelDescriptor(id)).isPresent();

        client.deleteSubmodelDescriptor(id);

        assertThat(client.findSubmodelDescriptor(id)).isEmpty();
        assertThatThrownBy(() -> client.getSubmodelDescriptor(id))
                .isInstanceOf(SubmodelDescriptorNotFoundException.class);
        assertThatThrownBy(() -> client.deleteSubmodelDescriptor(id))
                .isInstanceOf(SubmodelDescriptorNotFoundException.class);
    }

    @Test
    void duplicatePostConflicts() {
        var id = uniqueId();
        client.postSubmodelDescriptor(descriptor(id, "s1"));

        assertThatThrownBy(() -> client.postSubmodelDescriptor(descriptor(id, "s1")))
                .isInstanceOf(ConflictException.class)
                .satisfies(e -> assertThat(((ConflictException) e).getMessages()).isNotEmpty());
    }

    @Test
    void putUpdatesAndUpsertWorksForBothCases() {
        var id = uniqueId();
        client.postSubmodelDescriptor(descriptor(id, "s1"));

        client.putSubmodelDescriptor(descriptor(id, "updated"));
        assertThat(client.getSubmodelDescriptor(id).getIdShort()).isEqualTo("updated");

        client.upsertSubmodelDescriptor(descriptor(id, "upserted"));
        assertThat(client.getSubmodelDescriptor(id).getIdShort()).isEqualTo("upserted");

        var newId = uniqueId();
        client.upsertSubmodelDescriptor(descriptor(newId, "fresh"));
        assertThat(client.getSubmodelDescriptor(newId).getIdShort()).isEqualTo("fresh");
    }

    @Test
    void putOfUnknownIdIsNotFoundOnV30() {
        assertThatThrownBy(() -> client.putSubmodelDescriptor(descriptor(uniqueId(), "x")))
                .isInstanceOf(SubmodelDescriptorNotFoundException.class);
    }

    @Test
    void pagingWithRealCursors() {
        var ids = java.util.stream.Stream.generate(SubmodelRegistryClientIntegrationTest::uniqueId).limit(3).toList();
        ids.forEach(id -> client.postSubmodelDescriptor(descriptor(id, "p")));

        var firstPage = client.getAllSubmodelDescriptors(PageRequest.of(1));
        assertThat(firstPage.items()).hasSize(1);
        assertThat(firstPage.nextCursor()).isPresent();

        assertThat(client.streamAllSubmodelDescriptors(1).map(SubmodelDescriptor::getId))
                .containsAll(ids)
                .doesNotHaveDuplicates();
        assertThat(client.streamAllSubmodelDescriptors().map(SubmodelDescriptor::getId)).containsAll(ids);
    }

    @Test
    void queryIsRejectedLocallyForV30Server() {
        var query = AasQuery.parse("{\"$condition\":{\"$eq\":[{\"$strVal\":\"a\"},{\"$strVal\":\"a\"}]}}");

        assertThatThrownBy(() -> client.querySubmodelDescriptors(query, PageRequest.unpaged()))
                .isInstanceOf(OperationNotSupportedByProfileException.class);
    }
}
