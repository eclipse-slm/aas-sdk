package org.eclipse.slm.aas.clients.core.profile;

import org.eclipse.slm.aas.clients.core.description.ServiceDescription;
import org.eclipse.slm.aas.clients.core.version.ApiVersion;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ProfileResolverTest {

    private static final List<TestProfile> CATALOG = List.of(TestProfile.values());

    private static Supplier<ServiceDescription> description(String... profiles) {
        return () -> new ServiceDescription(List.of(profiles));
    }

    private static Supplier<ServiceDescription> failingDescription() {
        return () -> {
            throw new IllegalStateException("boom");
        };
    }

    @Test
    void noneIsUnrestrictedWithLatestVersionAndMakesNoCall() {
        var calls = new AtomicInteger();
        var active = ProfileResolver.resolve(ProfileSelection.none(), null, CATALOG, () -> {
            calls.incrementAndGet();
            return new ServiceDescription(List.of());
        });

        assertThat(active.isUnrestricted()).isTrue();
        assertThat(active.apiVersion()).isEqualTo(ApiVersion.latest());
        assertThat(calls).hasValue(0);
    }

    @Test
    void noneUsesConfiguredVersion() {
        var active = ProfileResolver.resolve(ProfileSelection.none(), ApiVersion.V3_0, CATALOG, failingDescription());

        assertThat(active.apiVersion()).isEqualTo(ApiVersion.V3_0);
    }

    @Test
    void explicitTakesVersionFromHighestProfile() {
        var active = ProfileResolver.resolve(
                ProfileSelection.explicit(List.of(TestProfile.READ_V3_0, TestProfile.QUERY_V3_1)),
                null, CATALOG, failingDescription());

        assertThat(active.apiVersion()).isEqualTo(ApiVersion.V3_1);
        assertThat(active.profiles()).containsExactly(TestProfile.READ_V3_0, TestProfile.QUERY_V3_1);
    }

    @Test
    void detectMatchesKnownProfilesAndIgnoresOthers() {
        var active = ProfileResolver.resolve(ProfileSelection.detect(), null, CATALOG, description(
                "https://admin-shell.io/aas/API/3/0/TestServiceSpecification/SSP-002",
                "https://admin-shell.io/aas/API/3/0/OtherServiceSpecification/SSP-001",
                "https://basyx.org/aas/API/3/0/BaSyxServiceSpecification/SSP-001"));

        assertThat(active.isUnrestricted()).isFalse();
        assertThat(active.profiles()).containsExactly(TestProfile.READ_V3_0);
        assertThat(active.apiVersion()).isEqualTo(ApiVersion.V3_0);
    }

    @Test
    void detectFallsBackToUnrestrictedWhenNothingKnownIsReported() {
        var active = ProfileResolver.resolve(ProfileSelection.detect(), null, CATALOG,
                description("https://basyx.org/aas/API/3/0/BaSyxServiceSpecification/SSP-001"));

        assertThat(active.isUnrestricted()).isTrue();
    }

    @Test
    void detectFallsBackToUnrestrictedWhenDescriptionFails() {
        var active = ProfileResolver.resolve(ProfileSelection.detect(), ApiVersion.V3_0, CATALOG, failingDescription());

        assertThat(active.isUnrestricted()).isTrue();
        assertThat(active.apiVersion()).isEqualTo(ApiVersion.V3_0);
    }

    @Test
    void detectWithFailFallbackThrows() {
        assertThatThrownBy(() -> ProfileResolver.resolve(
                ProfileSelection.detect(DetectionFallback.FAIL), null, CATALOG, failingDescription()))
                .isInstanceOf(ProfileDetectionException.class)
                .hasMessageContaining("boom")
                .hasCauseInstanceOf(IllegalStateException.class);

        assertThatThrownBy(() -> ProfileResolver.resolve(
                ProfileSelection.detect(DetectionFallback.FAIL), null, CATALOG, description()))
                .isInstanceOf(ProfileDetectionException.class);
    }

    @Test
    void explicitSelectionRequiresProfiles() {
        assertThatThrownBy(() -> ProfileSelection.explicit(List.of()))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void serviceDescriptionToleratesNullProfiles() {
        assertThat(new ServiceDescription(null).profiles()).isEmpty();
    }
}
