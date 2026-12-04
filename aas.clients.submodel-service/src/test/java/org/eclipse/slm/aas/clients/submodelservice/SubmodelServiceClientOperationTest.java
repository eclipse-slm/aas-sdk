package org.eclipse.slm.aas.clients.submodelservice;

import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import org.eclipse.digitaltwin.aas4j.v3.model.ExecutionState;
import org.eclipse.digitaltwin.aas4j.v3.model.OperationRequest;
import org.eclipse.digitaltwin.aas4j.v3.model.Property;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultOperationRequest;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultOperationVariable;
import org.eclipse.slm.aas.clients.core.async.AsyncHandle;
import org.eclipse.slm.aas.clients.core.async.AsyncStatus;
import org.eclipse.slm.aas.clients.core.async.AsyncTimeoutException;
import org.eclipse.slm.aas.clients.core.attachment.Attachment;
import org.eclipse.slm.aas.clients.core.error.AasClientException;
import org.eclipse.slm.aas.clients.core.error.NotFoundException;
import org.eclipse.slm.aas.clients.core.operation.OperationRequestValueOnly;
import org.eclipse.slm.aas.clients.core.serialization.SerializationFormat;
import org.eclipse.slm.aas.clients.core.valueonly.ValueOnly;
import org.eclipse.slm.aas.clients.core.version.ApiVersion;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import javax.xml.datatype.DatatypeFactory;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;

import static com.github.tomakehurst.wiremock.client.WireMock.*;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static com.github.tomakehurst.wiremock.stubbing.Scenario.STARTED;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.eclipse.slm.aas.clients.submodelservice.Submodels.property;
import static org.eclipse.slm.aas.clients.submodelservice.Submodels.propertyJson;

/** Attachments, operation invocation (sync, async, ValueOnly) and serialization. */
class SubmodelServiceClientOperationTest {

    @RegisterExtension
    static WireMockExtension wm = WireMockExtension.newInstance().options(wireMockConfig().dynamicPort()).build();

    private static final String OP = "/submodel/submodel-elements/Ops.Add";

    private SubmodelServiceClient client;

    @BeforeEach
    void setUp() {
        client = SubmodelServiceClient.builder(wm.baseUrl()).build();
    }

    private static OperationRequest request() throws Exception {
        return new DefaultOperationRequest.Builder()
                .inputArguments(new DefaultOperationVariable.Builder().value(property("a", "5")).build())
                .clientTimeoutDuration(DatatypeFactory.newInstance().newDuration("PT10S"))
                .build();
    }

    // --- Attachments ------------------------------------------------------------------------------

    @Test
    void uploadsAttachmentAsMultipart() {
        wm.stubFor(put("/submodel/submodel-elements/Docs.Manual/attachment").willReturn(noContent()));
        var pdf = Attachment.of("%PDF".getBytes(StandardCharsets.US_ASCII), "application/pdf", "manual.pdf");

        client.putAttachment("Docs.Manual", pdf);

        wm.verify(putRequestedFor(urlEqualTo("/submodel/submodel-elements/Docs.Manual/attachment"))
                .withHeader("Content-Type", containing("multipart/form-data"))
                .withRequestBodyPart(aMultipart().withName("fileName").withBody(equalTo("manual.pdf")).build())
                .withRequestBodyPart(aMultipart().withName("file")
                        .withHeader("Content-Type", equalTo("application/pdf"))
                        .withBody(binaryEqualTo("%PDF".getBytes(StandardCharsets.US_ASCII))).build()));
    }

    @Test
    void uploadWithoutFileNameIsRejectedBeforeSending() {
        assertThatThrownBy(() -> client.putAttachment("Docs.Manual", Attachment.of(new byte[] {1}, null, null)))
                .isInstanceOf(IllegalArgumentException.class);
        wm.verify(0, anyRequestedFor(anyUrl()));
    }

    @Test
    void downloadsAndDeletesAttachment() {
        wm.stubFor(get("/submodel/submodel-elements/Docs.Manual/attachment").willReturn(aResponse().withStatus(200)
                .withHeader("Content-Type", "application/pdf")
                .withHeader("Content-Disposition", "attachment; filename=\"manual.pdf\"")
                .withBody("%PDF")));
        // BaSyx answers DELETE with 200 and an empty body
        wm.stubFor(delete("/submodel/submodel-elements/Docs.Manual/attachment").willReturn(ok()));

        var attachment = client.getAttachment("Docs.Manual");
        client.deleteAttachment("Docs.Manual");

        assertThat(attachment.content()).asString(StandardCharsets.US_ASCII).isEqualTo("%PDF");
        assertThat(attachment.contentType()).isEqualTo("application/pdf");
        assertThat(attachment.fileName()).contains("manual.pdf");
        wm.verify(getRequestedFor(urlEqualTo("/submodel/submodel-elements/Docs.Manual/attachment"))
                .withHeader("Accept", equalTo("*/*")));
        wm.verify(deleteRequestedFor(urlEqualTo("/submodel/submodel-elements/Docs.Manual/attachment")));
    }

    @Test
    void missingAttachmentIsElementNotFound() {
        wm.stubFor(get("/submodel/submodel-elements/Docs.Manual/attachment").willReturn(notFound()));
        // BaSyx answers 412 for elements that are not Files
        wm.stubFor(get("/submodel/submodel-elements/Blob/attachment").willReturn(aResponse().withStatus(412)));

        assertThatThrownBy(() -> client.getAttachment("Docs.Manual"))
                .isInstanceOf(SubmodelElementNotFoundException.class);
        assertThatThrownBy(() -> client.getAttachment("Blob"))
                .isInstanceOfSatisfying(AasClientException.class, e -> assertThat(e.getStatus()).isEqualTo(412));
    }

    // --- Synchronous invocation -------------------------------------------------------------------

    @Test
    void invokesSynchronously() throws Exception {
        wm.stubFor(post(OP + "/invoke").willReturn(okJson("""
                {"executionState":"Completed","success":true,"outputArguments":[{"value":%s}]}"""
                .formatted(propertyJson("sum", "42")))));

        var result = client.invokeOperation("Ops.Add", request());

        assertThat(result.getExecutionState()).isEqualTo(ExecutionState.COMPLETED);
        assertThat(result.getSuccess()).isTrue();
        assertThat(((Property) result.getOutputArguments().get(0).getValue()).getValue()).isEqualTo("42");
        wm.verify(postRequestedFor(urlEqualTo(OP + "/invoke"))
                .withRequestBody(matchingJsonPath("$.inputArguments[0].value.idShort", equalTo("a")))
                .withRequestBody(matchingJsonPath("$.clientTimeoutDuration", equalTo("PT10S"))));
    }

    @Test
    void invokesSynchronouslyWithValueOnly() {
        wm.stubFor(post(OP + "/invoke/$value").willReturn(okJson(
                "{\"executionState\":\"Completed\",\"success\":true,\"outputArguments\":{\"sum\":42}}")));

        var result = client.invokeOperationValueOnly("Ops.Add",
                OperationRequestValueOnly.of(ValueOnly.parse("{\"a\":5,\"b\":37}"), Duration.ofSeconds(10)));

        assertThat(result.isSuccess()).isTrue();
        assertThat(result.outputArguments().get("sum").asInt()).isEqualTo(42);
        wm.verify(postRequestedFor(urlEqualTo(OP + "/invoke/$value")).withRequestBody(
                equalTo("{\"inputArguments\":{\"a\":5,\"b\":37},\"clientTimeoutDuration\":\"PT10S\"}")));
    }

    @Test
    void invokeOnMissingOperationIsElementNotFound() throws Exception {
        wm.stubFor(post(OP + "/invoke").willReturn(notFound()));
        // BaSyx answers 405 for an Operation without invocation delegation
        wm.stubFor(post("/submodel/submodel-elements/Prop/invoke").willReturn(aResponse().withStatus(405)));

        assertThatThrownBy(() -> client.invokeOperation("Ops.Add", request()))
                .isInstanceOfSatisfying(SubmodelElementNotFoundException.class,
                        e -> assertThat(e.getIdShortPath()).isEqualTo("Ops.Add"));
        assertThatThrownBy(() -> client.invokeOperation("Prop", request()))
                .isInstanceOfSatisfying(AasClientException.class, e -> assertThat(e.getStatus()).isEqualTo(405));
    }

    // --- Asynchronous invocation ------------------------------------------------------------------

    @Test
    void invokeAsyncReturnsHandleFromLocation() throws Exception {
        wm.stubFor(post(OP + "/invoke-async").willReturn(aResponse().withStatus(202)
                .withHeader("Location", OP + "/operation-status/aDE")));
        wm.stubFor(post(OP + "/invoke-async/$value").willReturn(aResponse().withStatus(202)
                .withHeader("Location", wm.baseUrl() + OP + "/operation-status/aDI")));

        assertThat(client.invokeOperationAsync("Ops.Add", request())).isEqualTo(new AsyncHandle("aDE"));
        assertThat(client.invokeOperationAsyncValueOnly("Ops.Add",
                OperationRequestValueOnly.of(ValueOnly.parse("{\"a\":5}"), Duration.ofSeconds(5))))
                .isEqualTo(new AsyncHandle("aDI"));
        wm.verify(postRequestedFor(urlEqualTo(OP + "/invoke-async"))
                .withRequestBody(matchingJsonPath("$.clientTimeoutDuration", equalTo("PT10S"))));
    }

    @Test
    void invokeAsyncWithoutAcceptedIsAProtocolError() throws Exception {
        wm.stubFor(post(OP + "/invoke-async").willReturn(okJson("{}")));

        assertThatThrownBy(() -> client.invokeOperationAsync("Ops.Add", request()))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("expected 202 Accepted, got 200");
    }

    @Test
    void invokeAsyncOnMissingOperationIsElementNotFound() throws Exception {
        wm.stubFor(post(OP + "/invoke-async").willReturn(notFound()));
        wm.stubFor(post(OP + "/invoke-async/$value").willReturn(notFound()));

        assertThatThrownBy(() -> client.invokeOperationAsync("Ops.Add", request()))
                .isInstanceOfSatisfying(SubmodelElementNotFoundException.class,
                        e -> assertThat(e.getIdShortPath()).isEqualTo("Ops.Add"));
        assertThatThrownBy(() -> client.invokeOperationAsyncValueOnly("Ops.Add",
                OperationRequestValueOnly.of(ValueOnly.parse("{}"), Duration.ofSeconds(5))))
                .isInstanceOf(SubmodelElementNotFoundException.class);
    }

    @Test
    void unknownHandleIsPlainNotFound() {
        wm.stubFor(get(OP + "/operation-status/eA").willReturn(notFound()));
        wm.stubFor(get(OP + "/operation-results/eA").willReturn(notFound()));
        wm.stubFor(get(OP + "/operation-results/eA/$value").willReturn(notFound()));
        var handle = new AsyncHandle("eA");

        assertThatThrownBy(() -> client.getOperationStatus("Ops.Add", handle))
                .isInstanceOf(NotFoundException.class).isNotInstanceOf(SubmodelElementNotFoundException.class);
        assertThatThrownBy(() -> client.getOperationResult("Ops.Add", handle))
                .isInstanceOf(NotFoundException.class).isNotInstanceOf(SubmodelElementNotFoundException.class);
        assertThatThrownBy(() -> client.getOperationResultValueOnly("Ops.Add", handle))
                .isInstanceOf(NotFoundException.class).isNotInstanceOf(SubmodelElementNotFoundException.class);
    }

    @Test
    void statusIsRunningOrFinishedWithoutFollowingTheRedirect() {
        wm.stubFor(get(OP + "/operation-status/aDE").willReturn(okJson(
                "{\"executionState\":\"Running\",\"success\":false}")));
        wm.stubFor(get(OP + "/operation-status/aDI").willReturn(aResponse().withStatus(302)
                .withHeader("Location", OP + "/operation-results/aDI")));

        var running = client.getOperationStatus("Ops.Add", new AsyncHandle("aDE"));
        var finished = client.getOperationStatus("Ops.Add", new AsyncHandle("aDI"));

        assertThat(running).isInstanceOfSatisfying(AsyncStatus.Running.class, r -> assertThat(r.result()
                .executionState()).isEqualTo(org.eclipse.slm.aas.clients.core.async.ExecutionState.RUNNING));
        assertThat(finished).isInstanceOf(AsyncStatus.Finished.class);
        wm.verify(0, getRequestedFor(urlEqualTo(OP + "/operation-results/aDI")));
    }

    @Test
    void awaitPollsUntilFinishedThenFetchesResult() {
        wm.stubFor(get(OP + "/operation-status/aDE").inScenario("op").whenScenarioStateIs(STARTED)
                .willReturn(okJson("{\"executionState\":\"Running\"}")).willSetStateTo("done"));
        wm.stubFor(get(OP + "/operation-status/aDE").inScenario("op").whenScenarioStateIs("done")
                .willReturn(aResponse().withStatus(302).withHeader("Location", OP + "/operation-results/aDE")));
        wm.stubFor(get(OP + "/operation-results/aDE").willReturn(okJson("""
                {"executionState":"Completed","success":true,"outputArguments":[{"value":%s}]}"""
                .formatted(propertyJson("sum", "42")))));
        wm.stubFor(get(OP + "/operation-results/aDE/$value").willReturn(okJson(
                "{\"executionState\":\"Completed\",\"success\":true,\"outputArguments\":{\"sum\":42}}")));

        var result = client.awaitOperationResult("Ops.Add", new AsyncHandle("aDE"),
                Duration.ofSeconds(5), Duration.ofMillis(10));
        var valueOnly = client.awaitOperationResultValueOnly("Ops.Add", new AsyncHandle("aDE"),
                Duration.ofSeconds(5), Duration.ofMillis(10));

        assertThat(result.getSuccess()).isTrue();
        assertThat(valueOnly.outputArguments().get("sum").asInt()).isEqualTo(42);
        wm.verify(3, getRequestedFor(urlEqualTo(OP + "/operation-status/aDE")));
    }

    @Test
    void awaitTimesOutWhileRunning() {
        wm.stubFor(get(OP + "/operation-status/aDE").willReturn(okJson("{\"executionState\":\"Running\"}")));

        assertThatThrownBy(() -> client.awaitOperationResult("Ops.Add", new AsyncHandle("aDE"),
                Duration.ofMillis(50), Duration.ofMillis(10)))
                .isInstanceOf(AsyncTimeoutException.class)
                .hasMessageContaining("Running");
    }

    @Test
    void handleIdIsSentAsReceived() {
        wm.stubFor(get(OP + "/operation-results/a%2Fb").willReturn(okJson("{\"success\":true}")));

        assertThat(client.getOperationResult("Ops.Add", new AsyncHandle("a%2Fb")).getSuccess()).isTrue();
    }

    // --- Serialization ----------------------------------------------------------------------------

    @Test
    void serializationEncodesIdsAndSelectsFormatByVersion() {
        wm.stubFor(get(urlPathEqualTo("/serialization")).willReturn(aResponse().withStatus(200)
                .withHeader("Content-Type", "application/aas+zip").withBody(new byte[] {80, 75})));
        var v32 = SubmodelServiceClient.builder(wm.baseUrl()).apiVersion(ApiVersion.V3_2).build();
        var v30 = SubmodelServiceClient.builder(wm.baseUrl()).apiVersion(ApiVersion.V3_0).build();

        var aasx = v32.generateSerialization(List.of("urn:x:aas:1"), List.of("urn:x:sm:1", "urn:x:sm:2"), false,
                SerializationFormat.AASX);
        v30.generateSerialization(List.of(), List.of("urn:x:sm:1"), true, SerializationFormat.AASX);

        assertThat(aasx.content()).containsExactly(80, 75);
        assertThat(aasx.contentType()).isEqualTo("application/aas+zip");
        wm.verify(getRequestedFor(urlEqualTo("/serialization?aasIds=dXJuOng6YWFzOjE"
                + "&submodelIds=dXJuOng6c206MQ&submodelIds=dXJuOng6c206Mg&includeConceptDescriptions=false"))
                .withHeader("Accept", equalTo("application/aas+zip")));
        wm.verify(getRequestedFor(urlEqualTo("/serialization?submodelIds=dXJuOng6c206MQ&includeConceptDescriptions=true"))
                .withHeader("Accept", equalTo("application/asset-administration-shell-package+xml")));
    }
}
