package org.eclipse.slm.aas.server.core.handler;

import com.fasterxml.jackson.databind.JsonNode;
import org.eclipse.slm.aas.core.id.IdEncoder;
import org.eclipse.slm.aas.core.json.AasJson;
import org.eclipse.slm.aas.server.core.endpoint.AasEndpoint;
import org.eclipse.slm.aas.server.core.http.AasRequest;
import org.eclipse.slm.aas.server.core.http.AasResponse;
import org.eclipse.slm.aas.server.core.internal.error.ErrorResponses;
import org.eclipse.slm.aas.server.core.testing.TestProviders;
import org.eclipse.slm.aas.server.core.testing.TestShells;
import org.eclipse.slm.aas.server.core.testing.TestSubmodels;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** An endpoint with {@code shellRepository(false)} serves {@code /aas} (and submodels) but claims no {@code /shells}. */
class AasServiceOnlyEndpointTest {

    private static final String ROBOT_ID = "urn:test:aas:robot";
    private static final String NAMEPLATE = IdEncoder.encode("urn:test:sm:nameplate");
    private static final String OTHER = IdEncoder.encode("urn:test:sm:other");
    private static final String ROBOT = IdEncoder.encode(ROBOT_ID);

    private final AasEndpointHandler aasOnly = new AasEndpointHandler(
            AasEndpoint.builder("/resources/{resourceId}")
                    .shells(new TestProviders.FixedShells(TestShells.shell(ROBOT_ID, "Robot", "urn:test:sm:nameplate"),
                            TestShells.shell("urn:test:aas:other", "Other", "urn:test:sm:other")))
                    .submodels(new TestProviders.Contributing(Map.of(ROBOT_ID, List.of("urn:test:sm:other")),
                            TestSubmodels.nameplate(),
                            TestSubmodels.plain("urn:test:sm:other", "Other", "urn:test:sem:other")))
                    .shellRepository(false).aasService(ctx -> ROBOT_ID).build(),
            new ErrorResponses(Clock.systemUTC(), () -> "c"));

    private AasResponse get(String path) {
        return aasOnly.handle(AasRequest.of("GET", "/resources/A" + path));
    }

    @Test
    void servesTheAasServiceAndSubmodelsButClaimsNoShells() throws Exception {
        assertThat(aasOnly.matches("/resources/A/aas")).isTrue();
        assertThat(aasOnly.matches("/resources/A/submodels")).isTrue();
        assertThat(aasOnly.matches("/resources/A/shells")).isFalse();
        assertThat(aasOnly.matches("/resources/A/shells/" + ROBOT)).isFalse();
        assertThat(aasOnly.matches("/resources/A/shells/" + ROBOT + "/submodels/" + NAMEPLATE)).isFalse();
        assertThat(aasOnly.matches("/resources/A/shells/$reference")).isFalse();
        assertThat(get("/aas").status()).isEqualTo(200);
        assertThat(get("/aas/submodels/" + OTHER).status()).isEqualTo(200);
        assertThat(get("/shells").status()).isEqualTo(404);
        assertThat(AasJson.mapper().readTree(get("/description").bodyBytes()).get("profiles")).extracting(JsonNode::asText).containsExactly(
                "https://admin-shell.io/aas/API/3/2/AssetAdministrationShellServiceSpecification/SSP-002",
                "https://admin-shell.io/aas/API/3/2/SubmodelRepositoryServiceSpecification/SSP-002");
    }

    @Test
    void serializationContainsOnlyTheAasServiceShell() throws Exception {
        var response = get("/serialization");

        assertThat(response.status()).isEqualTo(200);
        var shells = AasJson.mapper().readTree(response.bodyBytes()).get("assetAdministrationShells");
        assertThat(shells).extracting(n -> n.get("id").asText()).containsExactly(ROBOT_ID);
    }

    @Test
    void serializationAnswersOnlyTheIdOfTheAasServiceShell() throws Exception {
        var own = get("/serialization?aasIds=" + ROBOT);
        assertThat(own.status()).isEqualTo(200);
        assertThat(AasJson.mapper().readTree(own.bodyBytes()).get("assetAdministrationShells")).hasSize(1);
        assertThat(get("/serialization?aasIds=" + IdEncoder.encode("urn:test:aas:other")).status()).isEqualTo(404);
        assertThat(get("/serialization?aasIds=" + ROBOT + "&aasIds=" + IdEncoder.encode("urn:test:aas:other"))
                .status()).isEqualTo(404);
    }
}
