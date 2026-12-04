package org.eclipse.slm.aas.server.spring;

import org.eclipse.digitaltwin.aas4j.v3.model.ConceptDescription;
import org.eclipse.slm.aas.clients.conceptdescriptionrepository.ConceptDescriptionFilter;
import org.eclipse.slm.aas.clients.conceptdescriptionrepository.ConceptDescriptionRepositoryClient;
import org.eclipse.slm.aas.clients.core.error.NotImplementedException;
import org.eclipse.slm.aas.clients.core.profile.DetectionFallback;
import org.eclipse.slm.aas.clients.core.profile.ProfileDetectionException;
import org.eclipse.slm.aas.core.paging.PageRequest;
import org.eclipse.slm.aas.core.version.ApiVersion;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;

import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.eclipse.slm.aas.server.spring.FixtureConceptDescriptionProvider.IEC61360;
import static org.eclipse.slm.aas.server.spring.FixtureConceptDescriptionProvider.PLAIN_ID;
import static org.eclipse.slm.aas.server.spring.FixtureConceptDescriptionProvider.TEMPERATURE_ID;
import static org.eclipse.slm.aas.server.spring.FixtureConceptDescriptionProvider.TEMPERATURE_IRDI;
import static org.eclipse.slm.aas.server.spring.FixtureConceptDescriptionProvider.globalReference;

/**
 * The SDK's own Concept Description Repository client against the three endpoints of {@link TestApplication}. The
 * repository has no read profile, so the endpoints announce none for it: profile detection falls back (unrestricted
 * with a warning, or a {@link ProfileDetectionException} with {@link DetectionFallback#FAIL}) and the server answers
 * writes with 501. The fallback cannot learn the version from the description, so the client is given it (without,
 * it assumes the latest).
 */
@SpringBootTest(classes = TestApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class ConceptDescriptionRepositoryContractTest {

    @LocalServerPort
    int port;

    static Stream<Arguments> endpoints() {
        return Stream.of(Arguments.of("/v30/tenant-1", ApiVersion.V3_0), Arguments.of("/v31", ApiVersion.V3_1),
                Arguments.of("/v32", ApiVersion.V3_2));
    }

    private ConceptDescriptionRepositoryClient client(String basePath, ApiVersion version) {
        return ConceptDescriptionRepositoryClient.builder("http://localhost:" + port + basePath).apiVersion(version)
                .detectProfile(DetectionFallback.ALLOW_ALL_WITH_WARNING).build();
    }

    @ParameterizedTest
    @MethodSource("endpoints")
    void detectionFallsBackBecauseNoConceptDescriptionProfileIsAnnounced(String basePath, ApiVersion version) {
        var client = client(basePath, version);

        assertThat(client.apiVersion()).isEqualTo(version);
        assertThat(client.activeProfiles().isUnrestricted()).isTrue();
        assertThatThrownBy(() -> ConceptDescriptionRepositoryClient.builder("http://localhost:" + port + basePath)
                .detectProfile(DetectionFallback.FAIL).build()).isInstanceOf(ProfileDetectionException.class);
    }

    @ParameterizedTest
    @MethodSource("endpoints")
    void readsFiltersAndPagesConceptDescriptions(String basePath, ApiVersion version) {
        var client = client(basePath, version);

        assertThat(client.getConceptDescription(TEMPERATURE_ID).getIdShort()).isEqualTo("Temperature");
        assertThat(client.findConceptDescription("urn:missing")).isEmpty();
        var first = client.getAllConceptDescriptions(PageRequest.of(1));
        assertThat(first.items()).extracting(ConceptDescription::getId).containsExactly(PLAIN_ID);
        assertThat(client.getAllConceptDescriptions(new PageRequest(1, first.nextCursor().orElseThrow())).items())
                .extracting(ConceptDescription::getId).containsExactly(TEMPERATURE_ID);
        assertThat(client.getAllConceptDescriptions(ConceptDescriptionFilter.none().withIdShort("Plain"),
                PageRequest.unpaged()).items()).extracting(ConceptDescription::getId).containsExactly(PLAIN_ID);
        assertThat(client.getAllConceptDescriptions(ConceptDescriptionFilter.none()
                .withIsCaseOf(globalReference(TEMPERATURE_IRDI)), PageRequest.unpaged()).items())
                .extracting(ConceptDescription::getId).containsExactly(TEMPERATURE_ID);
        assertThat(client.getAllConceptDescriptions(ConceptDescriptionFilter.none()
                .withDataSpecificationRef(globalReference(IEC61360)), PageRequest.unpaged()).items())
                .extracting(ConceptDescription::getId).containsExactly(TEMPERATURE_ID);
    }

    @ParameterizedTest
    @MethodSource("endpoints")
    void writesAreNotImplemented(String basePath, ApiVersion version) {
        assertThatThrownBy(() -> client(basePath, version).deleteConceptDescription(PLAIN_ID))
                .isInstanceOf(NotImplementedException.class);
    }
}
