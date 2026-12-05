package org.eclipse.slm.aas.server.core.handler;

import com.fasterxml.jackson.databind.JsonNode;
import org.eclipse.digitaltwin.aas4j.v3.model.ExecutionState;
import org.eclipse.digitaltwin.aas4j.v3.model.Operation;
import org.eclipse.digitaltwin.aas4j.v3.model.OperationRequest;
import org.eclipse.digitaltwin.aas4j.v3.model.OperationResult;
import org.eclipse.digitaltwin.aas4j.v3.model.Property;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultOperationResult;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultOperationVariable;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultProperty;
import org.eclipse.slm.aas.core.id.IdEncoder;
import org.eclipse.slm.aas.core.json.AasJson;
import org.eclipse.slm.aas.server.core.endpoint.AasEndpoint;
import org.eclipse.slm.aas.server.core.error.ConflictException;
import org.eclipse.slm.aas.server.core.http.AasRequest;
import org.eclipse.slm.aas.server.core.http.AasResponse;
import org.eclipse.slm.aas.server.core.internal.error.ErrorResponses;
import org.eclipse.slm.aas.server.core.testing.MemoryProviders;
import org.eclipse.slm.aas.server.core.testing.TestProviders;
import org.eclipse.slm.aas.server.core.testing.TestShells;
import org.eclipse.slm.aas.server.core.testing.TestSubmodels;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

class OperationHandlerTest {

    static final String OPERATIONS = "/submodels/" + IdEncoder.encode("urn:test:sm:operations")
            + "/submodel-elements/";

    final AtomicReference<OperationRequest> lastRequest = new AtomicReference<>();

    /** Adds the inputs a and b; "fail" in the idShort of the submodel is not needed: b = 0 → 409. */
    OperationResult add(Operation operation, OperationRequest request) {
        lastRequest.set(request);
        var a = intValue(request, 0);
        var b = intValue(request, 1);
        if (b == 0) {
            throw new ConflictException("b must not be 0");
        }
        var sum = new DefaultProperty.Builder().idShort("sum").valueType(
                org.eclipse.digitaltwin.aas4j.v3.model.DataTypeDefXsd.INT).value(String.valueOf(a + b)).build();
        return new DefaultOperationResult.Builder().success(true).executionState(ExecutionState.RUNNING)
                .outputArguments(new DefaultOperationVariable.Builder().value(sum).build()).build();
    }

    private static int intValue(OperationRequest request, int index) {
        return Integer.parseInt(((Property) request.getInputArguments().get(index).getValue()).getValue());
    }

    AasEndpointHandler handler() {
        var endpoint = AasEndpoint.builder("/api")
                .shells(new TestProviders.FixedShells(TestShells.shell("urn:test:aas:1", "Robot",
                        "urn:test:sm:operations")))
                .submodels(new MemoryProviders.Full("urn:test:", this::add, TestSubmodels.operations()),
                        new TestProviders.Fixed(TestSubmodels.plain("urn:ro:sm:1", "ReadOnly", null)))
                .build();
        return new AasEndpointHandler(endpoint, new ErrorResponses(Clock.systemUTC(), () -> "corr"));
    }

    static AasResponse post(AasEndpointHandler handler, String path, String body) {
        var bytes = body.getBytes(StandardCharsets.UTF_8);
        return handler.handle(AasRequest.builder().method("POST").baseUrl(URI.create("http://h"))
                .rawPath("/api" + path).body(() -> new ByteArrayInputStream(bytes)).build());
    }

    static JsonNode json(AasResponse response) {
        try {
            return AasJson.mapper().readTree(response.bodyBytes());
        } catch (Exception e) {
            throw new AssertionError(e);
        }
    }

    static String fullRequest(int a, int b) {
        return "{\"inputArguments\":[" + variable("a", a) + "," + variable("b", b) + "],"
                + "\"clientTimeoutDuration\":\"PT10S\"}";
    }

    private static String variable(String idShort, int value) {
        return "{\"value\":{\"modelType\":\"Property\",\"idShort\":\"" + idShort + "\",\"valueType\":\"xs:int\","
                + "\"value\":\"" + value + "\"}}";
    }

    @Test
    void invokesSynchronouslyInBothForms() {
        var handler = handler();
        var full = post(handler, OPERATIONS + "Add/invoke", fullRequest(2, 3));
        assertThat(full.status()).isEqualTo(200);
        assertThat(json(full).get("executionState").asText()).isEqualTo("Completed");
        assertThat(json(full).get("outputArguments").get(0).get("value").get("value").asText()).isEqualTo("5");
        assertThat(lastRequest.get().getClientTimeoutDuration().getSeconds()).isEqualTo(10);

        var value = post(handler, OPERATIONS + "Calc.Add/invoke/$value",
                "{\"inputArguments\":{\"a\":4,\"b\":5},\"clientTimeoutDuration\":\"PT1M\"}");
        assertThat(value.status()).isEqualTo(200);
        var body = json(value);
        assertThat(body.get("executionState").asText()).isEqualTo("Completed");
        assertThat(body.get("success").asBoolean()).isTrue();
        assertThat(body.get("outputArguments").get("sum").asInt()).isEqualTo(9);
        assertThat(body.has("inoutputArguments")).isFalse();
    }

    @Test
    void answersErrorsOfTheCallAndOfTheProvider() {
        var handler = handler();
        assertThat(post(handler, OPERATIONS + "Add/invoke", fullRequest(1, 0)).status()).isEqualTo(409);
        assertThat(post(handler, OPERATIONS + "Temperature/invoke", fullRequest(1, 2)).status()).isEqualTo(405);
        assertThat(post(handler, OPERATIONS + "Missing/invoke", fullRequest(1, 2)).status()).isEqualTo(404);
        assertThat(post(handler, OPERATIONS + "Add/invoke/$value", "{\"inputArguments\":{\"c\":1}}").status())
                .isEqualTo(400);
        assertThat(post(handler, OPERATIONS + "Add/invoke", "{").status()).isEqualTo(400);
        assertThat(post(handler, "/submodels/" + IdEncoder.encode("urn:ro:sm:1") + "/submodel-elements/A/invoke",
                fullRequest(1, 2)).status()).isEqualTo(404);
        assertThat(post(handler, "/shells/" + IdEncoder.encode("urn:test:aas:1") + "/submodels/"
                + IdEncoder.encode("urn:test:sm:operations") + "/submodel-elements/Add/invoke", fullRequest(1, 1))
                .status()).isEqualTo(200);
        assertThat(post(handler, "/shells/" + IdEncoder.encode("urn:test:aas:1") + "/submodels/"
                + IdEncoder.encode("urn:ro:sm:1") + "/submodel-elements/Add/invoke", fullRequest(1, 1)).status())
                .isEqualTo(404);
    }

    @Test
    void readOnlyEndpointsAnswer501() {
        var endpoint = AasEndpoint.builder("/api").submodels(new TestProviders.Fixed(TestSubmodels.operations()))
                .build();
        var handler = new AasEndpointHandler(endpoint, new ErrorResponses(Clock.systemUTC(), () -> "corr"));
        assertThat(post(handler, OPERATIONS + "Add/invoke", fullRequest(1, 2)).status()).isEqualTo(501);
        assertThat(List.of(post(handler, OPERATIONS + "Add/invoke-async", fullRequest(1, 2)).status()))
                .containsExactly(501);
    }
}
