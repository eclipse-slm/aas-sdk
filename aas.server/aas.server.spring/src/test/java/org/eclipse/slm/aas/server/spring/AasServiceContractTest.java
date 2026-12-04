package org.eclipse.slm.aas.server.spring;

import org.eclipse.digitaltwin.aas4j.v3.model.Reference;
import org.eclipse.slm.aas.clients.core.error.NotFoundException;
import org.eclipse.slm.aas.clients.core.profile.DetectionFallback;
import org.eclipse.slm.aas.clients.core.profile.OperationNotSupportedByProfileException;
import org.eclipse.slm.aas.clients.shellservice.AasServiceClient;
import org.eclipse.slm.aas.core.paging.PageRequest;
import org.eclipse.slm.aas.core.profile.AasServiceProfile;
import org.eclipse.slm.aas.core.version.ApiVersion;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;

import java.util.List;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.eclipse.slm.aas.server.spring.FixtureProvider.FIXTURE_ID;
import static org.eclipse.slm.aas.server.spring.FixtureProvider.SECOND_ID;
import static org.eclipse.slm.aas.server.spring.FixtureShellProvider.FIXTURE_SHELL_ID;

/** The SDK's own AAS Service client against the AAS Service form ({@code /aas}) of the endpoints of {@link TestApplication}. */
@SpringBootTest(classes = TestApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class AasServiceContractTest {

    @LocalServerPort
    int port;

    static Stream<Arguments> endpoints() {
        return Stream.of(Arguments.of("/v30/tenant-1", ApiVersion.V3_0), Arguments.of("/v31", ApiVersion.V3_1),
                Arguments.of("/v32", ApiVersion.V3_2));
    }

    private AasServiceClient client(String basePath) {
        return AasServiceClient.builder("http://localhost:" + port + basePath)
                .detectProfile(DetectionFallback.FAIL).build();
    }

    private static List<String> submodelIds(List<Reference> references) {
        return references.stream().map(r -> r.getKeys().getFirst().getValue()).toList();
    }

    @ParameterizedTest
    @MethodSource("endpoints")
    void clientDetectsTheReadProfileAndReadsTheShell(String basePath, ApiVersion version) {
        var client = client(basePath);

        assertThat(client.apiVersion()).isEqualTo(version);
        assertThat(client.activeProfiles().profiles())
                .containsExactly(AasServiceProfile.of(version, "SSP-002").orElseThrow());
        assertThat(client.getAssetAdministrationShell().getId()).isEqualTo(FIXTURE_SHELL_ID);
        assertThat(client.getAssetAdministrationShellReference().getKeys().getFirst().getValue())
                .isEqualTo(FIXTURE_SHELL_ID);
        assertThat(client.getAssetInformation().getGlobalAssetId()).isEqualTo("urn:aas-sdk:test:asset:FixtureShell");
        var first = client.getAllSubmodelReferences(PageRequest.of(1));
        assertThat(submodelIds(first.items())).containsExactly(FIXTURE_ID);
        assertThat(submodelIds(client.streamAllSubmodelReferences().toList())).containsExactly(FIXTURE_ID, SECOND_ID);
        assertThat(client.submodel(SECOND_ID).getSubmodelMetadata().getIdShort()).isEqualTo("Second");
        assertThat(client.submodel(FIXTURE_ID).getSubmodelReference().getKeys().getFirst().getValue())
                .isEqualTo(FIXTURE_ID);
    }

    @ParameterizedTest
    @MethodSource("endpoints")
    void theClientRefusesWritesBecauseTheProfileIsReadOnly(String basePath, ApiVersion version) {
        assertThatThrownBy(() -> client(basePath).putAssetAdministrationShell(FixtureShellProvider.comparable()))
                .isInstanceOf(OperationNotSupportedByProfileException.class);
    }

    @Test
    void aShellIdChosenPerRequestCanServeNothing() {
        var client = AasServiceClient.builder("http://localhost:" + port + "/v30/tenant-2")
                .detectProfile(DetectionFallback.FAIL).build();

        assertThatThrownBy(client::getAssetAdministrationShell).isInstanceOf(NotFoundException.class);
    }
}
