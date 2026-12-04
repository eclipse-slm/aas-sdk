package org.eclipse.slm.aas.core.profile;

import org.eclipse.slm.aas.core.version.ApiVersion;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.HashSet;

import static org.assertj.core.api.Assertions.assertThat;
import static org.eclipse.slm.aas.core.profile.AasRepositoryProfile.*;

class AasRepositoryProfileTest {

    @Test
    void catalogHasEveryProfileOfEveryVersion() {
        assertThat(Arrays.stream(values()).filter(p -> p.version() == ApiVersion.V3_0)).hasSize(2);
        assertThat(Arrays.stream(values()).filter(p -> p.version() == ApiVersion.V3_1)).hasSize(3);
        assertThat(Arrays.stream(values()).filter(p -> p.version() == ApiVersion.V3_2)).hasSize(6);
        assertThat(SSP_005_V3_2.uri()).isEqualTo(
                "https://admin-shell.io/aas/API/3/2/AssetAdministrationShellRepositoryServiceSpecification/SSP-005");
        assertThat(of(ApiVersion.V3_1, "SSP-003")).contains(SSP_003_V3_1);
        assertThat(of(ApiVersion.V3_0, "SSP-003")).isEmpty();
    }

    @Test
    void fullAndReadMapToTheAasServiceProfileOfTheSameVersion() {
        assertThat(SSP_001_V3_0.shellProfile()).isEqualTo(AasServiceProfile.SSP_001_V3_0);
        assertThat(SSP_002_V3_1.shellProfile()).isEqualTo(AasServiceProfile.SSP_002_V3_1);
        assertThat(SSP_001_V3_2.shellProfile()).isEqualTo(AasServiceProfile.SSP_001_V3_2);
    }

    @Test
    void identifiableOffersExactlyItsShellAndSubmodelOperations() {
        var shell = (AasSuperpathProfile) SSP_005_V3_2.shellProfile();
        var submodel = (SubmodelSuperpathProfile) shell.submodelProfile();

        assertThat(shell.owner()).isEqualTo(SSP_005_V3_2);
        assertThat(shell.operations()).hasSize(11).doesNotContain(
                AasServiceOperation.GET_ASSET_ADMINISTRATION_SHELL_REFERENCE,
                AasServiceOperation.GENERATE_SERIALIZATION_BY_IDS);
        assertThat(submodel.operations()).containsExactlyInAnyOrder(SubmodelServiceOperation.GET_SUBMODEL,
                SubmodelServiceOperation.PUT_SUBMODEL, SubmodelServiceOperation.GET_FILE_BY_PATH,
                SubmodelServiceOperation.PUT_FILE_BY_PATH, SubmodelServiceOperation.DELETE_FILE_BY_PATH);
        for (var profile : new AasRepositoryProfile[] {SSP_003_V3_1, SSP_004_V3_2, SSP_006_V3_2}) {
            var empty = (AasSuperpathProfile) profile.shellProfile();
            assertThat(empty.operations()).as(profile.name()).isEmpty();
            assertThat(empty.submodelProfile().operations()).as(profile.name()).isEmpty();
        }
    }

    @Test
    void readOfV32ContainsRecentChangesAsInTheIdtaYaml() {
        assertThat(SSP_002_V3_2.operations())
                .contains(AasRepositoryOperation.GET_ALL_ASSET_ADMINISTRATION_SHELLS_RECENT_CHANGES);
        assertThat(SSP_002_V3_1.operations())
                .doesNotContain(AasRepositoryOperation.GET_ALL_ASSET_ADMINISTRATION_SHELLS_RECENT_CHANGES);
        assertThat(SSP_002_V3_2.operations()).containsAll(SSP_002_V3_1.operations());
    }

    @Test
    void operationCountsMatchSwaggerHub() {
        // SwaggerHub operation counts of the latest patch of each version, including GET /description
        assertThat(swaggerHubCount(SSP_001_V3_0)).isEqualTo(54);
        assertThat(swaggerHubCount(SSP_001_V3_1)).isEqualTo(54);
        assertThat(swaggerHubCount(SSP_001_V3_2)).isEqualTo(55);
        assertThat(swaggerHubCount(SSP_002_V3_0)).isEqualTo(25);
        assertThat(swaggerHubCount(SSP_002_V3_1)).isEqualTo(25);
        // V3.2 Read follows the IDTA YAML on GitHub, which adds GET /shells/$recent-changes
        assertThat(swaggerHubCount(SSP_002_V3_2)).isEqualTo(26);
        assertThat(swaggerHubCount(SSP_003_V3_1)).isEqualTo(2);
        assertThat(swaggerHubCount(SSP_003_V3_2)).isEqualTo(2);
        assertThat(swaggerHubCount(SSP_004_V3_2)).isEqualTo(2);
        assertThat(swaggerHubCount(SSP_005_V3_2)).isEqualTo(18);
        assertThat(swaggerHubCount(SSP_006_V3_2)).isEqualTo(2);
    }

    /** Repository, shell and submodel operations ({@code GenerateSerializationByIds} in each) plus GET /description. */
    private static int swaggerHubCount(AasRepositoryProfile profile) {
        var names = new HashSet<String>();
        profile.operations().forEach(op -> names.add(op.name()));
        var shell = profile.shellProfile();
        shell.operations().forEach(op -> names.add(op.name()));
        var submodel = shell instanceof AasServiceProfile service ? service.submodelProfile()
                : ((AasSuperpathProfile) shell).submodelProfile();
        submodel.operations().forEach(op -> names.add(op.name()));
        return names.size() + 1;
    }
}
