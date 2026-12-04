package org.eclipse.slm.aas.clients.submodelservice;

import com.github.tomakehurst.wiremock.WireMockServer;
import org.eclipse.digitaltwin.aas4j.v3.model.Property;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultOperationRequest;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultOperationVariable;
import org.eclipse.slm.aas.clients.core.attachment.Attachment;
import org.eclipse.slm.aas.clients.core.error.AasClientException;
import org.eclipse.slm.aas.clients.core.error.NotFoundException;
import org.eclipse.slm.aas.clients.core.http.AasClientConfig;
import org.eclipse.slm.aas.clients.core.http.IdEncoder;
import org.eclipse.slm.aas.clients.core.profile.ActiveProfiles;
import org.eclipse.slm.aas.clients.core.version.ApiVersion;
import org.eclipse.slm.aas.testcontainers.AasEnvironmentTestContainer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.UUID;

import static com.github.tomakehurst.wiremock.client.WireMock.*;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.eclipse.slm.aas.clients.submodelservice.Submodels.property;

/**
 * Submodel Service API under the {@code /submodels/{id}} superpath of the BaSyx AAS environment (milestone-15),
 * with a client created by {@link SubmodelServiceClient#boundTo}. Operations are delegated by BaSyx to a WireMock
 * server on the host (qualifier {@code invocationDelegation}).
 */
@Testcontainers
class SubmodelServiceClientBoundIntegrationTest {

    // started before the container, because its port must be exposed to containers before they start
    static final WireMockServer DELEGATE = startDelegate();

    @Container
    static final AasEnvironmentTestContainer ENVIRONMENT = AasEnvironmentTestContainer.builder()
            .withOperationDelegationAllowedHosts("host.testcontainers.internal")
            .build();

    private static WireMockServer startDelegate() {
        var server = new WireMockServer(wireMockConfig().dynamicPort());
        server.start();
        org.testcontainers.Testcontainers.exposeHostPorts(server.port());
        return server;
    }

    @AfterAll
    static void stopDelegate() {
        DELEGATE.stop();
    }

    private String submodelId;
    private SubmodelServiceClient client;

    @BeforeEach
    void createSubmodel() throws Exception {
        submodelId = "urn:it:sm:" + UUID.randomUUID();
        var delegateUrl = "http://host.testcontainers.internal:" + DELEGATE.port() + "/add";
        postJson("/submodels", """
                {"modelType":"Submodel","id":"%s","idShort":"BoundSM","submodelElements":[
                 {"modelType":"Property","idShort":"Temp","valueType":"xs:int","value":"21"},
                 {"modelType":"File","idShort":"Doc","contentType":"text/plain"},
                 {"modelType":"Operation","idShort":"Add","qualifiers":[{"type":"invocationDelegation",
                  "valueType":"xs:string","value":"%s"}],
                  "inputVariables":[{"value":{"modelType":"Property","idShort":"a","valueType":"xs:int"}}],
                  "outputVariables":[{"value":{"modelType":"Property","idShort":"sum","valueType":"xs:int"}}]},
                 {"modelType":"Operation","idShort":"Local"}]}""".formatted(submodelId, delegateUrl));
        client = SubmodelServiceClient.boundTo(
                new AasClientConfig(ENVIRONMENT.getExternalUrl(), null, false, null, null, null, null),
                "/submodels/" + IdEncoder.encode(submodelId), ActiveProfiles.unrestricted(ApiVersion.V3_0));
    }

    private static void postJson(String path, String json) throws IOException, InterruptedException {
        var response = HttpClient.newHttpClient().send(HttpRequest.newBuilder(
                        URI.create(ENVIRONMENT.getExternalUrl() + path))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(json)).build(), HttpResponse.BodyHandlers.ofString());
        assertThat(response.statusCode()).as(response.body()).isEqualTo(201);
    }

    @Test
    void replacesSubmodelAndReadsRepresentations() {
        var submodel = client.getSubmodel();
        submodel.setIdShort("Renamed");

        client.putSubmodel(submodel);

        assertThat(client.getSubmodel().getIdShort()).isEqualTo("Renamed");
        assertThat(client.getSubmodelMetadata().getSubmodelElements()).isEmpty();
        assertThat(client.getSubmodelMetadata().getIdShort()).isEqualTo("Renamed");
        // BaSyx leaves Operations out of $value
        assertThat(client.getSubmodelValue().get("Temp").asInt()).isEqualTo(21);
        assertThat(client.getSubmodelValue().find("Add")).isEmpty();
    }

    @Test
    void attachmentCarriesFileNameAndDeleteAnswers200() {
        client.putAttachment("Doc", Attachment.of("hi".getBytes(StandardCharsets.UTF_8), "text/plain", "hi.txt"));

        var downloaded = client.getAttachment("Doc");
        client.deleteAttachment("Doc");

        assertThat(downloaded.fileName()).contains("hi.txt");
        assertThat(downloaded.content()).asString(StandardCharsets.UTF_8).isEqualTo("hi");
        assertThatThrownBy(() -> client.getAttachment("Doc")).isInstanceOf(SubmodelElementNotFoundException.class);
    }

    @Test
    void invokesDelegatedOperationSynchronously() {
        DELEGATE.stubFor(post("/add").willReturn(okJson("""
                [{"value":{"modelType":"Property","idShort":"sum","valueType":"xs:int","value":"42"}}]""")));

        var result = client.invokeOperation("Add", new DefaultOperationRequest.Builder()
                .inputArguments(new DefaultOperationVariable.Builder().value(property("a", "40")).build())
                .build());

        assertThat(result.getSuccess()).isTrue();
        // BaSyx milestone-15 sends neither executionState nor messages
        assertThat(result.getExecutionState()).isNull();
        assertThat(((Property) result.getOutputArguments().get(0).getValue()).getValue()).isEqualTo("42");
        // BaSyx posts the input (and in-output) variables as one flat array to the delegate
        DELEGATE.verify(postRequestedFor(urlEqualTo("/add"))
                .withRequestBody(matchingJsonPath("$[0].value.idShort", equalTo("a")))
                .withRequestBody(matchingJsonPath("$[0].value.value", equalTo("40"))));
    }

    @Test
    void operationWithoutDelegationAndAsyncInvocationAreNotSupported() {
        var request = new DefaultOperationRequest.Builder().build();

        assertThatThrownBy(() -> client.invokeOperation("Local", request))
                .isInstanceOfSatisfying(AasClientException.class, e -> assertThat(e.getStatus()).isEqualTo(405));
        // milestone-15 has no invoke-async route
        assertThatThrownBy(() -> client.invokeOperationAsync("Add", request)).isInstanceOf(NotFoundException.class);
    }
}
