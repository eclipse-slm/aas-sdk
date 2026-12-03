package org.eclipse.slm.aas.clients.core.profile;

import org.eclipse.slm.aas.clients.core.description.ServiceDescription;
import org.eclipse.slm.aas.clients.core.version.ApiVersion;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;

import static org.eclipse.slm.aas.clients.core.profile.TestProfile.*;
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
    void explicitTakesVersionFromItsProfiles() {
        var active = ProfileResolver.resolve(
                ProfileSelection.explicit(List.of(FULL_V3_1, QUERY_V3_1)),
                null, CATALOG, failingDescription());
        assertThat(active.apiVersion()).isEqualTo(ApiVersion.V3_1);
        assertThat(active.profiles()).containsExactly(FULL_V3_1, QUERY_V3_1);
    }

    @Test
    void explicitRejectsMixedVersions() {
        assertThatThrownBy(() -> ProfileResolver.resolve(
                ProfileSelection.explicit(List.of(READ_V3_0, QUERY_V3_1)), null, CATALOG, failingDescription()))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void explicitRejectsVersionMismatchWithConfiguredVersion() {
        assertThatThrownBy(() -> ProfileResolver.resolve(
                ProfileSelection.explicit(List.of(READ_V3_0)), ApiVersion.V3_1, CATALOG, failingDescription()))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void explicitAcceptsMatchingConfiguredVersion() {
        var active = ProfileResolver.resolve(
                ProfileSelection.explicit(List.of(READ_V3_0)), ApiVersion.V3_0, CATALOG, failingDescription());
        assertThat(active.apiVersion()).isEqualTo(ApiVersion.V3_0);
    }

    @Test
    void explicitRejectsProfileNotInCatalog() {
        assertThatThrownBy(() -> ProfileResolver.resolve(
                ProfileSelection.explicit(List.of(QUERY_V3_1)), null, List.of(READ_V3_0), failingDescription()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining(QUERY_V3_1.uri());
    }

    @Test
    void detectWithConfiguredVersionKeepsOnlyThatVersion() {
        var active = ProfileResolver.resolve(ProfileSelection.detect(), ApiVersion.V3_0, CATALOG, description(
                "https://admin-shell.io/aas/API/3/0/TestServiceSpecification/SSP-002",
                "https://admin-shell.io/aas/API/3/1/TestServiceSpecification/SSP-003"));
        assertThat(active.profiles()).containsExactly(READ_V3_0);
        assertThat(active.apiVersion()).isEqualTo(ApiVersion.V3_0);
    }

    @Test
    void detectWithoutConfiguredVersionTakesHighestVersionOnly() {
        var active = ProfileResolver.resolve(ProfileSelection.detect(), null, CATALOG, description(
                "https://admin-shell.io/aas/API/3/0/TestServiceSpecification/SSP-002",
                "https://admin-shell.io/aas/API/3/1/TestServiceSpecification/SSP-003",
                "https://admin-shell.io/aas/API/3/1/TestServiceSpecification/SSP-001"));
        assertThat(active.profiles()).containsExactly(QUERY_V3_1, FULL_V3_1);
        assertThat(active.apiVersion()).isEqualTo(ApiVersion.V3_1);
    }

    @Test
    void detectFallsBackWhenNoMatchedProfileHasConfiguredVersion() {
        var desc = description("https://admin-shell.io/aas/API/3/1/TestServiceSpecification/SSP-003");
        var active = ProfileResolver.resolve(ProfileSelection.detect(), ApiVersion.V3_0, CATALOG, desc);
        assertThat(active.isUnrestricted()).isTrue();
        assertThat(active.apiVersion()).isEqualTo(ApiVersion.V3_0);
        assertThatThrownBy(() -> ProfileResolver.resolve(
                ProfileSelection.detect(DetectionFallback.FAIL), ApiVersion.V3_0, CATALOG, desc))
                .isInstanceOf(ProfileDetectionException.class)
                .hasMessageContaining("V3.0")
                .hasMessageContaining("SSP-003");
    }

    @Test
    void detectTreatsNullDescriptionAsFailure() {
        assertThat(ProfileResolver.resolve(ProfileSelection.detect(), null, CATALOG, () -> null)
                .isUnrestricted()).isTrue();
        assertThatThrownBy(() -> ProfileResolver.resolve(
                ProfileSelection.detect(DetectionFallback.FAIL), null, CATALOG, () -> null))
                .isInstanceOf(ProfileDetectionException.class);
    }

    @Test
    void resolveRejectsNullArguments() {
        assertThatThrownBy(() -> ProfileResolver.resolve(null, null, CATALOG, failingDescription()))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> ProfileResolver.resolve(ProfileSelection.none(), null, null, failingDescription()))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> ProfileResolver.resolve(ProfileSelection.none(), null, CATALOG, null))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    void serviceDescriptionIgnoresUnknownPropertiesAndNullElements() throws Exception {
        var d = new com.fasterxml.jackson.databind.ObjectMapper()
                .readValue("{\"profiles\":[\"a\",null,\"b\"],\"x\":1}", ServiceDescription.class);
        assertThat(d.profiles()).containsExactly("a", "b");
    }

    @Test
    void detectMatchesKnownProfilesAndIgnoresOthers() {
        var active = ProfileResolver.resolve(ProfileSelection.detect(), null, CATALOG, description(
                "https://admin-shell.io/aas/API/3/0/TestServiceSpecification/SSP-002",
                "https://admin-shell.io/aas/API/3/0/OtherServiceSpecification/SSP-001",
                "https://basyx.org/aas/API/3/0/BaSyxServiceSpecification/SSP-001"));

        assertThat(active.isUnrestricted()).isFalse();
        assertThat(active.profiles()).containsExactly(READ_V3_0);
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
