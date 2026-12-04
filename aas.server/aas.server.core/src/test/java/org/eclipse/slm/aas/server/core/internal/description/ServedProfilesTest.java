package org.eclipse.slm.aas.server.core.internal.description;

import org.eclipse.slm.aas.core.profile.SubmodelRepositoryProfile;
import org.eclipse.slm.aas.core.version.ApiVersion;
import org.eclipse.slm.aas.server.core.endpoint.AasEndpoint;
import org.eclipse.slm.aas.server.core.testing.TestProviders;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import static org.assertj.core.api.Assertions.assertThat;

class ServedProfilesTest {

    @ParameterizedTest
    @EnumSource(ApiVersion.class)
    void submodelProvidersAnnounceTheSubmodelRepositoryReadProfileOfTheVersion(ApiVersion version) {
        var endpoint = AasEndpoint.builder("/api").apiVersion(version).submodels(new TestProviders.Fixed()).build();

        assertThat(ServedProfiles.of(endpoint))
                .containsExactly(SubmodelRepositoryProfile.of(version, "SSP-002").orElseThrow());
        assertThat(ServedProfiles.uris(endpoint)).containsExactly("https://admin-shell.io/aas/API/"
                + version.major() + "/" + version.minor() + "/SubmodelRepositoryServiceSpecification/SSP-002");
    }
}
