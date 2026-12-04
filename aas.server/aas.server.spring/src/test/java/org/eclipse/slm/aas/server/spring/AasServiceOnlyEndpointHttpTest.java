package org.eclipse.slm.aas.server.spring;

import com.fasterxml.jackson.databind.JsonNode;
import org.eclipse.slm.aas.clients.core.profile.DetectionFallback;
import org.eclipse.slm.aas.clients.shellservice.AasServiceClient;
import org.eclipse.slm.aas.core.json.AasJson;
import org.eclipse.slm.aas.core.profile.AasServiceProfile;
import org.eclipse.slm.aas.core.version.ApiVersion;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * {@code /resources/{resourceId}} serves {@code /aas} with {@code shellRepository(false)}: {@code /shells} stays with
 * the application ({@link TestApplication}), {@code /description} announces the AAS Service and the Submodel
 * Repository only.
 */
@SpringBootTest(classes = TestApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class AasServiceOnlyEndpointHttpTest {

    @LocalServerPort
    int port;

    private HttpResponse<String> get(String path) throws Exception {
        return HttpClient.newHttpClient().send(HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .GET().build(), HttpResponse.BodyHandlers.ofString());
    }

    @Test
    void theAasServiceFormServesTheShellOfTheResource() {
        var client = AasServiceClient.builder("http://localhost:" + port + "/resources/A")
                .detectProfile(DetectionFallback.FAIL).build();

        assertThat(client.apiVersion()).isEqualTo(ApiVersion.V3_2);
        assertThat(client.activeProfiles().profiles())
                .containsExactly(AasServiceProfile.of(ApiVersion.V3_2, "SSP-002").orElseThrow());
        assertThat(client.getAssetAdministrationShell().getId()).isEqualTo("Resource_A");
        assertThat(client.getAssetInformation().getGlobalAssetId()).isEqualTo("urn:aas-sdk:test:asset:Resource_A");
    }

    @Test
    void shellsFallThroughToTheApplicationAndSubmodelsAreStillServed() throws Exception {
        assertThat(get("/resources/A/shells").body()).isEqualTo("app-resource-shells-A");
        assertThat(get("/resources/A/aas").statusCode()).isEqualTo(200);
        assertThat(get("/resources/A/submodels").statusCode()).isEqualTo(200);
    }

    @Test
    void descriptionAnnouncesTheAasServiceAndTheSubmodelRepositoryOnly() throws Exception {
        JsonNode description = AasJson.mapper().readTree(get("/resources/A/description").body());

        assertThat(description.get("profiles")).extracting(JsonNode::asText).containsExactly(
                "https://admin-shell.io/aas/API/3/2/AssetAdministrationShellServiceSpecification/SSP-002",
                "https://admin-shell.io/aas/API/3/2/SubmodelRepositoryServiceSpecification/SSP-002");
    }

    @Test
    void serializationDoesNotExposeTheShellOfAnotherResource() throws Exception {
        var all = AasJson.mapper().readTree(get("/resources/A/serialization").body());
        assertThat(all.get("assetAdministrationShells")).extracting(n -> n.get("id").asText())
                .containsExactly("Resource_A");

        var other = org.eclipse.slm.aas.core.id.IdEncoder.encode("Resource_B");
        assertThat(get("/resources/A/serialization?aasIds=" + other).statusCode()).isEqualTo(404);
    }
}
