package org.eclipse.slm.aas.core.profile;

import org.eclipse.slm.aas.core.version.ApiVersion;
import org.junit.jupiter.api.Test;

import java.util.Arrays;

import static org.assertj.core.api.Assertions.assertThat;
import static org.eclipse.slm.aas.core.profile.SubmodelRepositoryProfile.*;

class SubmodelRepositoryProfileTest {

    @Test
    void catalogHasEveryProfileOfEveryVersion() {
        assertThat(Arrays.stream(values()).filter(p -> p.version() == ApiVersion.V3_0)).hasSize(4);
        assertThat(Arrays.stream(values()).filter(p -> p.version() == ApiVersion.V3_1)).hasSize(5);
        assertThat(Arrays.stream(values()).filter(p -> p.version() == ApiVersion.V3_2)).hasSize(7);
        assertThat(SSP_005_V3_1.uri())
                .isEqualTo("https://admin-shell.io/aas/API/3/1/SubmodelRepositoryServiceSpecification/SSP-005");
        assertThat(of(ApiVersion.V3_2, "SSP-007")).contains(SSP_007_V3_2);
        assertThat(of(ApiVersion.V3_0, "SSP-005")).isEmpty();
    }

    @Test
    void fullAndReadMapToTheSubmodelServiceProfileOfTheSameVersion() {
        assertThat(SSP_001_V3_0.submodelProfile()).isEqualTo(SubmodelServiceProfile.SSP_001_V3_0);
        assertThat(SSP_002_V3_1.submodelProfile()).isEqualTo(SubmodelServiceProfile.SSP_002_V3_1);
        assertThat(SSP_001_V3_2.submodelProfile()).isEqualTo(SubmodelServiceProfile.SSP_001_V3_2);
        assertThat(SSP_002_V3_2.submodelProfile()).isEqualTo(SubmodelServiceProfile.SSP_002_V3_2);
    }

    @Test
    void templateProfilesOfferExactlyTheirSuperpathOperations() {
        var template = (SubmodelSuperpathProfile) SSP_003_V3_1.submodelProfile();
        var readTemplate = (SubmodelSuperpathProfile) SSP_004_V3_0.submodelProfile();

        assertThat(template.owner()).isEqualTo(SSP_003_V3_1);
        assertThat(template.uri()).isEqualTo(SSP_003_V3_1.uri());
        assertThat(template.operations()).hasSize(23)
                .contains(SubmodelServiceOperation.PUT_SUBMODEL, SubmodelServiceOperation.PUT_FILE_BY_PATH)
                .doesNotContain(SubmodelServiceOperation.GET_SUBMODEL_VALUE, SubmodelServiceOperation.INVOKE_OPERATION,
                        SubmodelServiceOperation.GET_ALL_SUBMODEL_ELEMENTS_VALUE);
        assertThat(readTemplate.operations()).hasSize(11)
                .allMatch(op -> op.name().startsWith("GET") || op.name().startsWith("GENERATE"));
    }

    @Test
    void querySignatureAndHistoryOfferNothingBelowTheSubmodel() {
        for (var profile : new SubmodelRepositoryProfile[] {SSP_005_V3_1, SSP_005_V3_2, SSP_006_V3_2, SSP_007_V3_2}) {
            assertThat(((SubmodelSuperpathProfile) profile.submodelProfile()).operations()).as(profile.name())
                    .isEmpty();
        }
        assertThat(SSP_005_V3_2.operations()).containsExactly(SubmodelRepositoryOperation.QUERY_SUBMODELS);
        assertThat(SSP_006_V3_2.operations()).containsExactly(SubmodelRepositoryOperation.GET_SUBMODEL_BY_ID_SIGNED);
        assertThat(SSP_007_V3_2.operations()).containsExactly(SubmodelRepositoryOperation.GET_SUBMODEL_BY_ID_AND_DATE);
    }

    @Test
    void operationCountsMatchSwaggerHub() {
        // SwaggerHub operation counts of the latest patch of each version, including GET /description
        assertThat(swaggerHubCount(SSP_001_V3_0)).isEqualTo(45);
        assertThat(swaggerHubCount(SSP_001_V3_1)).isEqualTo(45);
        assertThat(swaggerHubCount(SSP_001_V3_2)).isEqualTo(46);
        assertThat(swaggerHubCount(SSP_002_V3_0)).isEqualTo(23);
        assertThat(swaggerHubCount(SSP_003_V3_1)).isEqualTo(29);
        assertThat(swaggerHubCount(SSP_004_V3_1)).isEqualTo(15);
        // V3.2 follows the published YAML of github.com/admin-shell-io/aas-specs-api (v3.2.0, v3.2.1 and main are
        // identical), which differs from SwaggerHub: $recent-changes is in Read, Template and Read Template too, and
        // the Signature profile has only GET $signed
        assertThat(swaggerHubCount(SSP_002_V3_2)).isEqualTo(24);
        assertThat(swaggerHubCount(SSP_003_V3_2)).isEqualTo(30);
        assertThat(swaggerHubCount(SSP_004_V3_2)).isEqualTo(16);
        assertThat(swaggerHubCount(SSP_005_V3_2)).isEqualTo(2);
        assertThat(swaggerHubCount(SSP_006_V3_2)).isEqualTo(2);
        assertThat(swaggerHubCount(SSP_007_V3_2)).isEqualTo(2);
        assertThat(SubmodelRepositoryOperation.GET_ALL_SUBMODEL_RECENT_CHANGES.since()).isEqualTo(ApiVersion.V3_2);
        assertThat(SubmodelRepositoryOperation.QUERY_SUBMODELS.since()).isEqualTo(ApiVersion.V3_1);
    }

    @Test
    void recentChangesIsInEveryV32ProfileThatListsSubmodelsAndInNoOlderOne() {
        for (var profile : new SubmodelRepositoryProfile[] {SSP_001_V3_2, SSP_002_V3_2, SSP_003_V3_2, SSP_004_V3_2}) {
            assertThat(profile.operations()).as(profile.name())
                    .contains(SubmodelRepositoryOperation.GET_ALL_SUBMODEL_RECENT_CHANGES);
        }
        for (var profile : new SubmodelRepositoryProfile[] {SSP_001_V3_0, SSP_002_V3_0, SSP_003_V3_0, SSP_004_V3_0,
                SSP_001_V3_1, SSP_002_V3_1, SSP_003_V3_1, SSP_004_V3_1}) {
            assertThat(profile.operations()).as(profile.name())
                    .doesNotContain(SubmodelRepositoryOperation.GET_ALL_SUBMODEL_RECENT_CHANGES);
        }
    }

    /** Repository and superpath operations ({@code GenerateSerializationByIds} is in both) plus GET /description. */
    private static int swaggerHubCount(SubmodelRepositoryProfile profile) {
        var names = new java.util.HashSet<String>();
        profile.operations().forEach(op -> names.add(op.name()));
        profile.submodelProfile().operations().forEach(op -> names.add(op.name()));
        return names.size() + 1;
    }
}
