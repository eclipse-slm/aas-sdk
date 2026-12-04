package org.eclipse.slm.aas.clients.submodelservice;

import org.eclipse.slm.aas.clients.core.profile.ProfileUri;
import org.eclipse.slm.aas.clients.core.version.ApiVersion;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.EnumSet;

import static org.assertj.core.api.Assertions.assertThat;
import static org.eclipse.slm.aas.clients.submodelservice.SubmodelServiceOperation.*;

class SubmodelServiceProfileTest {

    @Test
    void catalogCoversAllVersionsAndProfiles() {
        assertThat(Arrays.stream(SubmodelServiceProfile.values()).map(SubmodelServiceProfile::uri)).containsExactly(
                "https://admin-shell.io/aas/API/3/0/SubmodelServiceSpecification/SSP-001",
                "https://admin-shell.io/aas/API/3/0/SubmodelServiceSpecification/SSP-002",
                "https://admin-shell.io/aas/API/3/0/SubmodelServiceSpecification/SSP-003",
                "https://admin-shell.io/aas/API/3/1/SubmodelServiceSpecification/SSP-001",
                "https://admin-shell.io/aas/API/3/1/SubmodelServiceSpecification/SSP-002",
                "https://admin-shell.io/aas/API/3/1/SubmodelServiceSpecification/SSP-003",
                "https://admin-shell.io/aas/API/3/2/SubmodelServiceSpecification/SSP-001",
                "https://admin-shell.io/aas/API/3/2/SubmodelServiceSpecification/SSP-002",
                "https://admin-shell.io/aas/API/3/2/SubmodelServiceSpecification/SSP-003");
    }

    @Test
    void fullProfileHasAll37Operations() {
        assertThat(SubmodelServiceProfile.SSP_001_V3_2.operations()).hasSize(37)
                .containsExactlyInAnyOrderElementsOf(EnumSet.allOf(SubmodelServiceOperation.class));
    }

    @Test
    void readProfileHasEveryGetExceptAsyncStatusAndResults() {
        assertThat(SubmodelServiceProfile.SSP_002_V3_0.operations()).hasSize(17)
                .contains(GET_SUBMODEL, GET_SUBMODEL_PATH, GET_ALL_SUBMODEL_ELEMENTS_VALUE, GET_FILE_BY_PATH,
                        GET_SUBMODEL_ELEMENT_BY_PATH_REFERENCE, GENERATE_SERIALIZATION_BY_IDS)
                .doesNotContain(GET_OPERATION_ASYNC_STATUS, GET_OPERATION_ASYNC_RESULT, INVOKE_OPERATION,
                        PUT_SUBMODEL, PATCH_SUBMODEL_ELEMENT_BY_PATH_VALUE, PUT_FILE_BY_PATH);
    }

    @Test
    void valueProfileReadsValuesAndInvokesSynchronously() {
        assertThat(SubmodelServiceProfile.SSP_003_V3_1.operations()).containsExactlyInAnyOrder(
                GET_SUBMODEL, GET_SUBMODEL_VALUE, INVOKE_OPERATION, INVOKE_OPERATION_VALUE_ONLY);
    }

    @Test
    void everyOperationExistsSinceV30() {
        assertThat(EnumSet.allOf(SubmodelServiceOperation.class))
                .allSatisfy(op -> assertThat(op.since()).isEqualTo(ApiVersion.V3_0));
    }

    @Test
    void matchesParsedUriAndLooksUpByVersionAndId() {
        var uri = ProfileUri.parse("https://admin-shell.io/aas/API/3/1/SubmodelServiceSpecification/SSP-003")
                .orElseThrow();

        assertThat(Arrays.stream(SubmodelServiceProfile.values()).filter(p -> p.matches(uri)))
                .containsExactly(SubmodelServiceProfile.SSP_003_V3_1);
        assertThat(SubmodelServiceProfile.of(ApiVersion.V3_2, "SSP-002")).contains(SubmodelServiceProfile.SSP_002_V3_2);
        assertThat(SubmodelServiceProfile.of(ApiVersion.V3_2, "SSP-009")).isEmpty();
    }
}
