package org.eclipse.slm.aas.server.core.internal.description;

import org.eclipse.digitaltwin.aas4j.v3.model.Operation;
import org.eclipse.digitaltwin.aas4j.v3.model.OperationRequest;
import org.eclipse.digitaltwin.aas4j.v3.model.OperationResult;
import org.eclipse.slm.aas.core.profile.AasRepositoryProfile;
import org.eclipse.slm.aas.core.profile.AasServiceProfile;
import org.eclipse.slm.aas.core.profile.ConceptDescriptionRepositoryProfile;
import org.eclipse.slm.aas.core.profile.SubmodelRepositoryProfile;
import org.eclipse.slm.aas.core.version.ApiVersion;
import org.eclipse.slm.aas.server.core.endpoint.AasEndpoint;
import org.eclipse.slm.aas.server.core.provider.IdShortPath;
import org.eclipse.slm.aas.server.core.provider.OperationProvider;
import org.eclipse.slm.aas.server.core.provider.RequestContext;
import org.eclipse.slm.aas.server.core.testing.MemoryProviders;
import org.eclipse.slm.aas.server.core.testing.TestProviders;
import org.junit.jupiter.api.Test;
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

    @ParameterizedTest
    @EnumSource(ApiVersion.class)
    void shellsAndTheAasServiceFormAnnounceTheirReadProfilesAndConceptDescriptionsNone(ApiVersion version) {
        var endpoint = AasEndpoint.builder("/api").apiVersion(version).shells(new TestProviders.FixedShells())
                .submodels(new TestProviders.Fixed()).conceptDescriptions(new TestProviders.FixedConceptDescriptions())
                .aasService("urn:aas:1").build();
        var conceptDescriptionsOnly = AasEndpoint.builder("/api").apiVersion(version)
                .conceptDescriptions(new TestProviders.FixedConceptDescriptions()).build();

        assertThat(ServedProfiles.of(endpoint)).containsExactly(AasRepositoryProfile.of(version, "SSP-002").orElseThrow(),
                AasServiceProfile.of(version, "SSP-002").orElseThrow(),
                SubmodelRepositoryProfile.of(version, "SSP-002").orElseThrow());
        assertThat(ServedProfiles.uris(endpoint).getFirst()).isEqualTo("https://admin-shell.io/aas/API/"
                + version.major() + "/" + version.minor() + "/AssetAdministrationShellRepositoryServiceSpecification/SSP-002");
        assertThat(ServedProfiles.of(conceptDescriptionsOnly)).isEmpty();
    }

    @Test
    void withoutTheShellRepositoryOnlyTheAasServiceAndOtherProfilesAreAnnounced() {
        var endpoint = AasEndpoint.builder("/api").shells(new TestProviders.FixedShells())
                .shellRepository(false).submodels(new TestProviders.Fixed()).aasService("urn:aas:1").build();

        assertThat(ServedProfiles.of(endpoint)).containsExactly(
                AasServiceProfile.of(ApiVersion.V3_2, "SSP-002").orElseThrow(),
                SubmodelRepositoryProfile.of(ApiVersion.V3_2, "SSP-002").orElseThrow());
    }

    @ParameterizedTest
    @EnumSource(ApiVersion.class)
    void fullProfilesAreAnnouncedIfTheProvidersTogetherHaveEveryCapability(ApiVersion version) {
        var full = new MemoryProviders.Full("urn:test:", (operation, request) -> null);
        var shells = new MemoryProviders.Shells("urn:test:aas:");
        var conceptDescriptions = new MemoryProviders.ConceptDescriptions("urn:test:cd:");
        var endpoint = AasEndpoint.builder("/api").apiVersion(version).shells(shells).submodels(full)
                .conceptDescriptions(conceptDescriptions).aasService("urn:test:aas:1").build();

        assertThat(ServedProfiles.of(endpoint)).containsExactly(
                AasRepositoryProfile.of(version, "SSP-001").orElseThrow(),
                AasServiceProfile.of(version, "SSP-001").orElseThrow(),
                SubmodelRepositoryProfile.of(version, "SSP-001").orElseThrow(),
                ConceptDescriptionRepositoryProfile.of(version, "SSP-001").orElseThrow());

        var withoutOperations = AasEndpoint.builder("/api").apiVersion(version).shells(shells)
                .submodels(new MemoryProviders.Attachments("urn:test:")).build();
        assertThat(ServedProfiles.of(withoutOperations)).containsExactly(
                AasRepositoryProfile.of(version, "SSP-002").orElseThrow(),
                SubmodelRepositoryProfile.of(version, "SSP-002").orElseThrow());

        var shellsOnly = AasEndpoint.builder("/api").apiVersion(version).shells(shells).build();
        assertThat(ServedProfiles.of(shellsOnly)).containsExactly(
                AasRepositoryProfile.of(version, "SSP-001").orElseThrow());
    }

    @ParameterizedTest
    @EnumSource(ApiVersion.class)
    void mixedEndpointsAnnounceTheFullProfilesOfTheirWritableProviders(ApiVersion version) {
        var full = new MemoryProviders.Full("urn:test:", (operation, request) -> null);
        var shells = new MemoryProviders.Shells("urn:test:aas:");
        var conceptDescriptions = new MemoryProviders.ConceptDescriptions("urn:test:cd:");

        var mixed = AasEndpoint.builder("/api").apiVersion(version).shells(new TestProviders.FixedShells(), shells)
                .submodels(new TestProviders.Fixed(), full)
                .conceptDescriptions(new TestProviders.FixedConceptDescriptions(), conceptDescriptions)
                .aasService("urn:test:aas:1").build();
        assertThat(ServedProfiles.of(mixed)).containsExactly(
                AasRepositoryProfile.of(version, "SSP-001").orElseThrow(),
                AasServiceProfile.of(version, "SSP-001").orElseThrow(),
                SubmodelRepositoryProfile.of(version, "SSP-001").orElseThrow(),
                ConceptDescriptionRepositoryProfile.of(version, "SSP-001").orElseThrow());

        // the capabilities may be spread over the providers
        var spread = AasEndpoint.builder("/api").apiVersion(version)
                .submodels(new MemoryProviders.Attachments("urn:test:a:"), new FixedWithOperations()).build();
        assertThat(ServedProfiles.of(spread)).containsExactly(
                SubmodelRepositoryProfile.of(version, "SSP-001").orElseThrow());

        // the shells are Full only with a Full submodel side
        var readOnlySubmodels = AasEndpoint.builder("/api").apiVersion(version)
                .shells(new TestProviders.FixedShells(), shells).submodels(new TestProviders.Fixed()).build();
        assertThat(ServedProfiles.of(readOnlySubmodels)).containsExactly(
                AasRepositoryProfile.of(version, "SSP-002").orElseThrow(),
                SubmodelRepositoryProfile.of(version, "SSP-002").orElseThrow());

        var readOnly = AasEndpoint.builder("/api").apiVersion(version)
                .shells(new TestProviders.FixedShells(), new TestProviders.FixedShells())
                .submodels(new TestProviders.Fixed(), new TestProviders.Fixed())
                .conceptDescriptions(new TestProviders.FixedConceptDescriptions()).build();
        assertThat(ServedProfiles.of(readOnly)).containsExactly(
                AasRepositoryProfile.of(version, "SSP-002").orElseThrow(),
                SubmodelRepositoryProfile.of(version, "SSP-002").orElseThrow());
    }

    /** A read-only provider with operations only. */
    static final class FixedWithOperations extends TestProviders.Fixed implements OperationProvider {

        @Override
        public OperationResult invokeOperation(String submodelId, IdShortPath path, Operation operation,
                                               OperationRequest request, RequestContext ctx) {
            return null;
        }
    }
}
