package org.eclipse.slm.aas.server.spring;

import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultConceptDescription;
import org.eclipse.slm.aas.clients.conceptdescriptionrepository.ConceptDescriptionRepositoryClient;
import org.eclipse.slm.aas.clients.core.error.NotImplementedException;
import org.eclipse.slm.aas.clients.core.profile.DetectionFallback;
import org.eclipse.slm.aas.clients.shellrepository.AasRepositoryClient;
import org.eclipse.slm.aas.clients.submodelrepository.SubmodelRepositoryClient;
import org.eclipse.slm.aas.core.profile.AasRepositoryProfile;
import org.eclipse.slm.aas.core.profile.ConceptDescriptionRepositoryProfile;
import org.eclipse.slm.aas.core.profile.SubmodelRepositoryProfile;
import org.eclipse.slm.aas.core.valueonly.ValueOnly;
import org.eclipse.slm.aas.core.version.ApiVersion;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The SDK's clients with profile detection ({@link DetectionFallback#FAIL}) against the mixed endpoint
 * {@code /mixed} of {@link TestApplication}: read-only fixture providers beside in-memory providers of every
 * capability. The endpoint announces the Full profiles (SSP-001), so the clients allow the writes: the writable
 * providers serve them, the read-only providers answer 501.
 */
@SpringBootTest(classes = TestApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class MixedEndpointContractTest {

    @LocalServerPort
    int port;

    private String url() {
        return "http://localhost:" + port + "/mixed";
    }

    @Test
    void writesSubmodelsOfTheWritableProviderAndGets501FromTheReadOnlyOne() {
        var client = SubmodelRepositoryClient.builder(url()).detectProfile(DetectionFallback.FAIL).build();
        assertThat(client.activeProfiles().profiles())
                .containsExactly(SubmodelRepositoryProfile.of(ApiVersion.V3_2, "SSP-001").orElseThrow());

        var submodel = FixtureProvider.fixture();
        submodel.setId("urn:aas-sdk:test:sm:mixed");
        submodel.setIdShort("Mixed");
        assertThat(client.postSubmodel(submodel).getId()).isEqualTo(submodel.getId());
        client.submodel(submodel.getId()).patchSubmodelElementValue("Count", ValueOnly.parse("7"));
        assertThat(client.submodel(submodel.getId()).getSubmodelElementValue("Count").root().toString())
                .isEqualTo("7");
        client.deleteSubmodel(submodel.getId());
        assertThat(client.findSubmodel(submodel.getId())).isEmpty();

        assertThat(client.getSubmodel(FixtureProvider.FIXTURE_ID).getId()).isEqualTo(FixtureProvider.FIXTURE_ID);
        assertThatThrownBy(() -> client.putSubmodel(FixtureProvider.fixture()))
                .isInstanceOf(NotImplementedException.class);
        assertThatThrownBy(() -> client.submodel(FixtureProvider.FIXTURE_ID)
                .patchSubmodelElementValue("Count", ValueOnly.parse("7"))).isInstanceOf(NotImplementedException.class);
        assertThatThrownBy(() -> client.deleteSubmodel(FixtureProvider.FIXTURE_ID))
                .isInstanceOf(NotImplementedException.class);
    }

    @Test
    void writesShellsAndConceptDescriptionsOfTheWritableProvidersAndGets501FromTheReadOnlyOnes() {
        var shells = AasRepositoryClient.builder(url()).detectProfile(DetectionFallback.FAIL).build();
        assertThat(shells.activeProfiles().profiles())
                .containsExactly(AasRepositoryProfile.of(ApiVersion.V3_2, "SSP-001").orElseThrow());
        var shell = FixtureShellProvider.shell("urn:aas-sdk:test:aas:mixed", "Mixed");
        assertThat(shells.postShell(shell).getId()).isEqualTo(shell.getId());
        shells.deleteShell(shell.getId());
        assertThat(shells.findShell(shell.getId())).isEmpty();
        assertThatThrownBy(() -> shells.deleteShell(FixtureShellProvider.FIXTURE_SHELL_ID))
                .isInstanceOf(NotImplementedException.class);

        var conceptDescriptions = ConceptDescriptionRepositoryClient.builder(url())
                .detectProfile(DetectionFallback.FAIL).build();
        assertThat(conceptDescriptions.activeProfiles().profiles())
                .containsExactly(ConceptDescriptionRepositoryProfile.of(ApiVersion.V3_2, "SSP-001").orElseThrow());
        var conceptDescription = new DefaultConceptDescription.Builder().id("urn:aas-sdk:test:cd:mixed")
                .idShort("Mixed").build();
        assertThat(conceptDescriptions.postConceptDescription(conceptDescription).getIdShort()).isEqualTo("Mixed");
        conceptDescriptions.deleteConceptDescription(conceptDescription.getId());
        assertThatThrownBy(() -> conceptDescriptions
                .deleteConceptDescription(FixtureConceptDescriptionProvider.PLAIN_ID))
                .isInstanceOf(NotImplementedException.class);
    }
}
