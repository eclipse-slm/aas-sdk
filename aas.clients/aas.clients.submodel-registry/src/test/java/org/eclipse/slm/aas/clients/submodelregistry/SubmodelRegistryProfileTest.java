package org.eclipse.slm.aas.clients.submodelregistry;

import org.eclipse.slm.aas.clients.core.profile.ProfileUri;
import org.eclipse.slm.aas.clients.core.version.ApiVersion;
import org.junit.jupiter.api.Test;

import java.util.Arrays;

import static org.assertj.core.api.Assertions.assertThat;
import static org.eclipse.slm.aas.clients.submodelregistry.SubmodelRegistryOperation.*;

class SubmodelRegistryProfileTest {

    @Test
    void catalogCoversAllVersions() {
        assertThat(Arrays.stream(SubmodelRegistryProfile.values()).map(SubmodelRegistryProfile::uri)).containsExactly(
                "https://admin-shell.io/aas/API/3/0/SubmodelRegistryServiceSpecification/SSP-001",
                "https://admin-shell.io/aas/API/3/0/SubmodelRegistryServiceSpecification/SSP-002",
                "https://admin-shell.io/aas/API/3/1/SubmodelRegistryServiceSpecification/SSP-001",
                "https://admin-shell.io/aas/API/3/1/SubmodelRegistryServiceSpecification/SSP-002",
                "https://admin-shell.io/aas/API/3/1/SubmodelRegistryServiceSpecification/SSP-003",
                "https://admin-shell.io/aas/API/3/1/SubmodelRegistryServiceSpecification/SSP-004",
                "https://admin-shell.io/aas/API/3/2/SubmodelRegistryServiceSpecification/SSP-001",
                "https://admin-shell.io/aas/API/3/2/SubmodelRegistryServiceSpecification/SSP-002",
                "https://admin-shell.io/aas/API/3/2/SubmodelRegistryServiceSpecification/SSP-003",
                "https://admin-shell.io/aas/API/3/2/SubmodelRegistryServiceSpecification/SSP-004");
    }

    @Test
    void fullProfileContainsCrud() {
        assertThat(SubmodelRegistryProfile.SSP_001_V3_0.operations()).containsExactlyInAnyOrder(
                GET_ALL_SUBMODEL_DESCRIPTORS, POST_SUBMODEL_DESCRIPTOR, GET_SUBMODEL_DESCRIPTOR_BY_ID,
                PUT_SUBMODEL_DESCRIPTOR_BY_ID, DELETE_SUBMODEL_DESCRIPTOR_BY_ID);
    }

    @Test
    void readProfileIsReadOnly() {
        assertThat(SubmodelRegistryProfile.SSP_002_V3_1.operations())
                .containsExactlyInAnyOrder(GET_ALL_SUBMODEL_DESCRIPTORS, GET_SUBMODEL_DESCRIPTOR_BY_ID);
    }

    @Test
    void bulkAndQueryProfiles() {
        assertThat(SubmodelRegistryProfile.SSP_003_V3_2.operations()).containsExactlyInAnyOrder(
                POST_BULK_SUBMODEL_DESCRIPTORS, PUT_BULK_SUBMODEL_DESCRIPTORS, DELETE_BULK_SUBMODEL_DESCRIPTORS,
                GET_BULK_ASYNC_STATUS, GET_BULK_ASYNC_RESULT);
        assertThat(SubmodelRegistryProfile.SSP_004_V3_1.operations()).containsExactly(QUERY_SUBMODEL_DESCRIPTORS);
    }

    @Test
    void bulkAndQueryNeedV31() {
        assertThat(QUERY_SUBMODEL_DESCRIPTORS.since()).isEqualTo(ApiVersion.V3_1);
        assertThat(POST_BULK_SUBMODEL_DESCRIPTORS.since()).isEqualTo(ApiVersion.V3_1);
        assertThat(GET_ALL_SUBMODEL_DESCRIPTORS.since()).isEqualTo(ApiVersion.V3_0);
    }

    @Test
    void matchesParsedUri() {
        var uri = ProfileUri.parse("https://admin-shell.io/aas/API/3/0/SubmodelRegistryServiceSpecification/SSP-001")
                .orElseThrow();
        assertThat(Arrays.stream(SubmodelRegistryProfile.values()).filter(p -> p.matches(uri)))
                .containsExactly(SubmodelRegistryProfile.SSP_001_V3_0);
    }
}
