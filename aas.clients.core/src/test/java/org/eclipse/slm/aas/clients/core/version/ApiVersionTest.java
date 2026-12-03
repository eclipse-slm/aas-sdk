package org.eclipse.slm.aas.clients.core.version;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class ApiVersionTest {

    @Test
    void latestIsTheHighestVersion() {
        assertThat(ApiVersion.latest()).isEqualTo(ApiVersion.V3_2);
    }

    @Test
    void resolvesFromMajorAndMinor() {
        assertThat(ApiVersion.of(3, 0)).contains(ApiVersion.V3_0);
        assertThat(ApiVersion.of(3, 1)).contains(ApiVersion.V3_1);
        assertThat(ApiVersion.of(3, 9)).isEmpty();
    }

    @Test
    void comparesVersions() {
        assertThat(ApiVersion.V3_1.isAtLeast(ApiVersion.V3_0)).isTrue();
        assertThat(ApiVersion.V3_1.isAtLeast(ApiVersion.V3_1)).isTrue();
        assertThat(ApiVersion.V3_0.isAtLeast(ApiVersion.V3_1)).isFalse();
    }
}
