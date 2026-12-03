package org.eclipse.slm.aas.clients.core.profile;

import org.eclipse.slm.aas.clients.core.version.ApiVersion;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class ProfileUriTest {

    @Test
    void parsesIdtaProfileUri() {
        var uri = ProfileUri.parse("https://admin-shell.io/aas/API/3/1/SubmodelRegistryServiceSpecification/SSP-002");

        assertThat(uri).contains(new ProfileUri(ApiVersion.V3_1, "SubmodelRegistryServiceSpecification", "SSP-002"));
    }

    @Test
    void ignoresProprietaryUris() {
        assertThat(ProfileUri.parse("https://basyx.org/aas/API/3/0/BaSyxServiceSpecification/SSP-001")).isEmpty();
    }

    @Test
    void ignoresUnknownVersionsAndGarbage() {
        assertThat(ProfileUri.parse("https://admin-shell.io/aas/API/4/0/SubmodelRegistryServiceSpecification/SSP-001")).isEmpty();
        assertThat(ProfileUri.parse("not a uri")).isEmpty();
        assertThat(ProfileUri.parse(null)).isEmpty();
    }

    @Test
    void acceptsTrailingSlash() {
        assertThat(ProfileUri.parse("https://admin-shell.io/aas/API/3/0/DiscoveryServiceSpecification/SSP-001/"))
                .contains(new ProfileUri(ApiVersion.V3_0, "DiscoveryServiceSpecification", "SSP-001"));
    }

    @Test
    void neverThrowsOnHugeNumbers() {
        assertThat(ProfileUri.parse("https://admin-shell.io/aas/API/99999999999999999999/0/X/SSP-001")).isEmpty();
        assertThat(ProfileUri.parse("https://admin-shell.io/aas/API/3/0/X/SSP-99999999999999999999")).isPresent();
    }

    @Test
    void schemeAndHostAreCaseInsensitive() {
        assertThat(ProfileUri.parse("HTTPS://Admin-Shell.IO/aas/API/3/0/DiscoveryServiceSpecification/SSP-001"))
                .contains(new ProfileUri(ApiVersion.V3_0, "DiscoveryServiceSpecification", "SSP-001"));
    }
}
