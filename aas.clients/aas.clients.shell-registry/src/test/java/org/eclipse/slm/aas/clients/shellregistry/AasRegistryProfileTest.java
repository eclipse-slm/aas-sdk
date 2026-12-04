package org.eclipse.slm.aas.clients.shellregistry;

import org.eclipse.slm.aas.clients.core.profile.ProfileUri;
import org.eclipse.slm.aas.clients.core.version.ApiVersion;
import org.junit.jupiter.api.Test;

import java.util.Arrays;

import static org.assertj.core.api.Assertions.assertThat;
import static org.eclipse.slm.aas.clients.shellregistry.AasRegistryOperation.*;

class AasRegistryProfileTest {

    private static final String PREFIX = "https://admin-shell.io/aas/API/";
    private static final String SPEC = "/AssetAdministrationShellRegistryServiceSpecification/";

    @Test
    void catalogCoversAllVersions() {
        assertThat(Arrays.stream(AasRegistryProfile.values()).map(AasRegistryProfile::uri)).containsExactly(
                PREFIX + "3/0" + SPEC + "SSP-001",
                PREFIX + "3/0" + SPEC + "SSP-002",
                PREFIX + "3/1" + SPEC + "SSP-001",
                PREFIX + "3/1" + SPEC + "SSP-002",
                PREFIX + "3/1" + SPEC + "SSP-003",
                PREFIX + "3/1" + SPEC + "SSP-004",
                PREFIX + "3/1" + SPEC + "SSP-005",
                PREFIX + "3/2" + SPEC + "SSP-001",
                PREFIX + "3/2" + SPEC + "SSP-002",
                PREFIX + "3/2" + SPEC + "SSP-003",
                PREFIX + "3/2" + SPEC + "SSP-004",
                PREFIX + "3/2" + SPEC + "SSP-005");
    }

    @Test
    void fullProfileContainsShellAndNestedSubmodelCrud() {
        assertThat(AasRegistryProfile.SSP_001_V3_0.operations()).containsExactlyInAnyOrder(
                GET_ALL_SHELL_DESCRIPTORS, POST_SHELL_DESCRIPTOR, GET_SHELL_DESCRIPTOR_BY_ID,
                PUT_SHELL_DESCRIPTOR_BY_ID, DELETE_SHELL_DESCRIPTOR_BY_ID,
                GET_ALL_SUBMODEL_DESCRIPTORS, POST_SUBMODEL_DESCRIPTOR, GET_SUBMODEL_DESCRIPTOR_BY_ID,
                PUT_SUBMODEL_DESCRIPTOR_BY_ID, DELETE_SUBMODEL_DESCRIPTOR_BY_ID);
        assertThat(AasRegistryProfile.SSP_001_V3_1.operations()).isEqualTo(AasRegistryProfile.SSP_001_V3_0.operations());
    }

    @Test
    void fullProfileV32AddsRecentChanges() {
        assertThat(AasRegistryProfile.SSP_001_V3_2.operations())
                .containsAll(AasRegistryProfile.SSP_001_V3_1.operations())
                .contains(GET_RECENTLY_CHANGED_SHELL_DESCRIPTORS)
                .hasSize(AasRegistryProfile.SSP_001_V3_1.operations().size() + 1);
    }

    @Test
    void readProfilesAreReadOnly() {
        assertThat(AasRegistryProfile.SSP_002_V3_1.operations()).containsExactlyInAnyOrder(
                GET_ALL_SHELL_DESCRIPTORS, GET_SHELL_DESCRIPTOR_BY_ID,
                GET_ALL_SUBMODEL_DESCRIPTORS, GET_SUBMODEL_DESCRIPTOR_BY_ID);
        assertThat(AasRegistryProfile.SSP_005_V3_2.operations())
                .containsExactlyInAnyOrder(GET_ALL_SHELL_DESCRIPTORS, GET_SHELL_DESCRIPTOR_BY_ID);
        assertThat(AasRegistryProfile.SSP_002_V3_2.operations()).doesNotContain(GET_RECENTLY_CHANGED_SHELL_DESCRIPTORS);
    }

    @Test
    void bulkAndQueryProfiles() {
        assertThat(AasRegistryProfile.SSP_003_V3_1.operations()).containsExactlyInAnyOrder(
                POST_BULK_SHELL_DESCRIPTORS, PUT_BULK_SHELL_DESCRIPTORS, DELETE_BULK_SHELL_DESCRIPTORS,
                GET_BULK_ASYNC_STATUS, GET_BULK_ASYNC_RESULT);
        assertThat(AasRegistryProfile.SSP_004_V3_2.operations()).containsExactly(QUERY_SHELL_DESCRIPTORS);
    }

    @Test
    void minimumVersions() {
        assertThat(GET_ALL_SHELL_DESCRIPTORS.since()).isEqualTo(ApiVersion.V3_0);
        assertThat(PUT_SUBMODEL_DESCRIPTOR_BY_ID.since()).isEqualTo(ApiVersion.V3_0);
        assertThat(QUERY_SHELL_DESCRIPTORS.since()).isEqualTo(ApiVersion.V3_1);
        assertThat(POST_BULK_SHELL_DESCRIPTORS.since()).isEqualTo(ApiVersion.V3_1);
        assertThat(GET_RECENTLY_CHANGED_SHELL_DESCRIPTORS.since()).isEqualTo(ApiVersion.V3_2);
    }

    @Test
    void matchesParsedUri() {
        var uri = ProfileUri.parse(PREFIX + "3/0" + SPEC + "SSP-001").orElseThrow();

        assertThat(Arrays.stream(AasRegistryProfile.values()).filter(p -> p.matches(uri)))
                .containsExactly(AasRegistryProfile.SSP_001_V3_0);
    }
}
