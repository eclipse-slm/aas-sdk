package org.eclipse.slm.aas.clients.core.profile;

import org.eclipse.slm.aas.core.profile.ProfileUri;
import org.eclipse.slm.aas.core.version.ApiVersion;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ActiveProfilesTest {

    @Test
    void unrestrictedAllowsEverythingTheVersionOffers() {
        var active = ActiveProfiles.unrestricted(ApiVersion.V3_1);

        assertThat(active.isUnrestricted()).isTrue();
        assertThat(active.supports(TestOperation.READ)).isTrue();
        assertThat(active.supports(TestOperation.QUERY)).isTrue();
    }

    @Test
    void unrestrictedStillRespectsTheApiVersion() {
        var active = ActiveProfiles.unrestricted(ApiVersion.V3_0);

        assertThat(active.supports(TestOperation.QUERY)).isFalse();
    }

    @Test
    void profilesRestrictOperations() {
        var active = ActiveProfiles.of(ApiVersion.V3_0, List.of(TestProfile.READ_V3_0));

        assertThat(active.supports(TestOperation.READ)).isTrue();
        assertThat(active.supports(TestOperation.WRITE)).isFalse();
    }

    @Test
    void multipleProfilesAreUnited() {
        var active = ActiveProfiles.of(ApiVersion.V3_1, List.of(TestProfile.FULL_V3_1, TestProfile.QUERY_V3_1));

        assertThat(active.supports(TestOperation.WRITE)).isTrue();
        assertThat(active.supports(TestOperation.QUERY)).isTrue();
    }

    @Test
    void requireThrowsWithProfileInformation() {
        var active = ActiveProfiles.of(ApiVersion.V3_0, List.of(TestProfile.READ_V3_0));

        assertThatThrownBy(() -> active.require(TestOperation.WRITE))
                .isInstanceOf(OperationNotSupportedByProfileException.class)
                .hasMessageContaining("WRITE")
                .hasMessageContaining("https://admin-shell.io/aas/API/3/0/TestServiceSpecification/SSP-002")
                .satisfies(e -> assertThat(((OperationNotSupportedByProfileException) e).getOperation())
                        .isEqualTo(TestOperation.WRITE));
    }

    @Test
    void profileBuildsItsUri() {
        assertThat(TestProfile.QUERY_V3_1.uri())
                .isEqualTo("https://admin-shell.io/aas/API/3/1/TestServiceSpecification/SSP-003");
        assertThat(TestProfile.QUERY_V3_1.matches(
                new ProfileUri(ApiVersion.V3_1, "TestServiceSpecification", "SSP-003"))).isTrue();
        assertThat(TestProfile.QUERY_V3_1.matches(
                new ProfileUri(ApiVersion.V3_0, "TestServiceSpecification", "SSP-003"))).isFalse();
    }

    @Test
    void isAValueType() {
        var a = ActiveProfiles.of(ApiVersion.V3_0, List.of(TestProfile.READ_V3_0));
        var b = ActiveProfiles.of(ApiVersion.V3_0, List.of(TestProfile.READ_V3_0));
        assertThat(a).isEqualTo(b).hasSameHashCodeAs(b);
        assertThat(a).isNotEqualTo(ActiveProfiles.unrestricted(ApiVersion.V3_0));
        assertThat(ActiveProfiles.unrestricted(ApiVersion.V3_0)).isEqualTo(ActiveProfiles.unrestricted(ApiVersion.V3_0));
    }
}
