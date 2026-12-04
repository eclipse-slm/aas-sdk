package org.eclipse.slm.aas.clients.shellservice;

import org.eclipse.slm.aas.clients.core.profile.ProfileUri;
import org.eclipse.slm.aas.clients.core.version.ApiVersion;
import org.eclipse.slm.aas.clients.submodelservice.SubmodelServiceProfile;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.EnumSet;

import static org.assertj.core.api.Assertions.assertThat;
import static org.eclipse.slm.aas.clients.shellservice.AasServiceOperation.*;

class AasServiceProfileTest {

    @Test
    void catalogCoversAllVersionsAndProfiles() {
        assertThat(Arrays.stream(AasServiceProfile.values()).map(AasServiceProfile::uri)).containsExactly(
                "https://admin-shell.io/aas/API/3/0/AssetAdministrationShellServiceSpecification/SSP-001",
                "https://admin-shell.io/aas/API/3/0/AssetAdministrationShellServiceSpecification/SSP-002",
                "https://admin-shell.io/aas/API/3/1/AssetAdministrationShellServiceSpecification/SSP-001",
                "https://admin-shell.io/aas/API/3/1/AssetAdministrationShellServiceSpecification/SSP-002",
                "https://admin-shell.io/aas/API/3/2/AssetAdministrationShellServiceSpecification/SSP-001",
                "https://admin-shell.io/aas/API/3/2/AssetAdministrationShellServiceSpecification/SSP-002");
    }

    @Test
    void fullProfileHasAllOperationsAndReadProfileOnlyGets() {
        assertThat(AasServiceProfile.SSP_001_V3_1.operations())
                .containsExactlyInAnyOrderElementsOf(EnumSet.allOf(AasServiceOperation.class));
        assertThat(AasServiceProfile.SSP_002_V3_0.operations()).containsExactlyInAnyOrder(
                GET_ASSET_ADMINISTRATION_SHELL, GET_ASSET_ADMINISTRATION_SHELL_REFERENCE, GET_ASSET_INFORMATION,
                GET_THUMBNAIL, GET_ALL_SUBMODEL_REFERENCES, GENERATE_SERIALIZATION_BY_IDS);
    }

    @Test
    void mapsToSubmodelServiceProfileOfSameVersion() {
        assertThat(Arrays.stream(AasServiceProfile.values()).map(AasServiceProfile::submodelProfile)).containsExactly(
                SubmodelServiceProfile.SSP_001_V3_0, SubmodelServiceProfile.SSP_002_V3_0,
                SubmodelServiceProfile.SSP_001_V3_1, SubmodelServiceProfile.SSP_002_V3_1,
                SubmodelServiceProfile.SSP_001_V3_2, SubmodelServiceProfile.SSP_002_V3_2);
        assertThat(AasServiceProfile.values())
                .allSatisfy(p -> assertThat(p.submodelProfile().version()).isEqualTo(p.version()));
    }

    @Test
    void matchesParsedUriAndLooksUpByVersionAndId() {
        var uri = ProfileUri.parse(
                "https://admin-shell.io/aas/API/3/2/AssetAdministrationShellServiceSpecification/SSP-002").orElseThrow();

        assertThat(Arrays.stream(AasServiceProfile.values()).filter(p -> p.matches(uri)))
                .containsExactly(AasServiceProfile.SSP_002_V3_2);
        assertThat(AasServiceProfile.of(ApiVersion.V3_1, "SSP-001")).contains(AasServiceProfile.SSP_001_V3_1);
        assertThat(AasServiceProfile.of(ApiVersion.V3_1, "SSP-003")).isEmpty();
    }
}
