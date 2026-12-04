package org.eclipse.slm.aas.clients.conceptdescriptionrepository;

import org.eclipse.slm.aas.clients.core.profile.ProfileUri;
import org.eclipse.slm.aas.clients.core.version.ApiVersion;
import org.junit.jupiter.api.Test;

import java.util.Arrays;

import static org.assertj.core.api.Assertions.assertThat;
import static org.eclipse.slm.aas.clients.conceptdescriptionrepository.ConceptDescriptionRepositoryOperation.*;
import static org.eclipse.slm.aas.clients.conceptdescriptionrepository.ConceptDescriptionRepositoryProfile.*;

class ConceptDescriptionRepositoryProfileTest {

    @Test
    void catalogHasEveryProfileOfEveryVersion() {
        assertThat(Arrays.stream(ConceptDescriptionRepositoryProfile.values()).filter(p -> p.version() == ApiVersion.V3_0)).hasSize(1);
        assertThat(Arrays.stream(ConceptDescriptionRepositoryProfile.values()).filter(p -> p.version() == ApiVersion.V3_1)).hasSize(2);
        assertThat(Arrays.stream(ConceptDescriptionRepositoryProfile.values()).filter(p -> p.version() == ApiVersion.V3_2)).hasSize(3);
        assertThat(SSP_002_V3_1.uri()).isEqualTo(
                "https://admin-shell.io/aas/API/3/1/ConceptDescriptionRepositoryServiceSpecification/SSP-002");
        assertThat(of(ApiVersion.V3_2, "SSP-003")).contains(SSP_003_V3_2);
        assertThat(of(ApiVersion.V3_0, "SSP-002")).isEmpty();
    }

    @Test
    void operationCountsMatchSwaggerHub() {
        // SwaggerHub operation counts of the latest patch of each version, including GET /description
        assertThat(SSP_001_V3_0.operations()).hasSize(7 - 1);
        assertThat(SSP_001_V3_1.operations()).hasSize(7 - 1);
        assertThat(SSP_001_V3_2.operations()).hasSize(8 - 1).contains(GET_ALL_CONCEPT_DESCRIPTION_RECENT_CHANGES);
        assertThat(SSP_002_V3_2.operations()).containsExactly(QUERY_CONCEPT_DESCRIPTIONS);
        assertThat(SSP_003_V3_2.operations()).containsExactly(GET_CONCEPT_DESCRIPTION_BY_ID_SIGNED);
        assertThat(QUERY_CONCEPT_DESCRIPTIONS.since()).isEqualTo(ApiVersion.V3_1);
        assertThat(GET_ALL_CONCEPT_DESCRIPTION_RECENT_CHANGES.since()).isEqualTo(ApiVersion.V3_2);
    }

    @Test
    void matchesTheSpecificationNameAndTheBasyxAlias() {
        var spec = ProfileUri.parse(
                "https://admin-shell.io/aas/API/3/0/ConceptDescriptionRepositoryServiceSpecification/SSP-001")
                .orElseThrow();
        var basyx = ProfileUri.parse(
                "https://admin-shell.io/aas/API/3/0/ConceptDescriptionServiceSpecification/SSP-001").orElseThrow();
        var otherService = ProfileUri.parse(
                "https://admin-shell.io/aas/API/3/0/SubmodelRepositoryServiceSpecification/SSP-001").orElseThrow();

        assertThat(SSP_001_V3_0.matches(spec)).isTrue();
        assertThat(SSP_001_V3_0.matches(basyx)).isTrue();
        assertThat(SSP_001_V3_1.matches(basyx)).isFalse();
        assertThat(SSP_001_V3_0.matches(otherService)).isFalse();
    }
}
