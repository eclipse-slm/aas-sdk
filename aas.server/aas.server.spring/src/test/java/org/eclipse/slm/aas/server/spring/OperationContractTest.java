package org.eclipse.slm.aas.server.spring;

import org.eclipse.digitaltwin.aas4j.v3.model.DataTypeDefXsd;
import org.eclipse.digitaltwin.aas4j.v3.model.ExecutionState;
import org.eclipse.digitaltwin.aas4j.v3.model.OperationVariable;
import org.eclipse.digitaltwin.aas4j.v3.model.Property;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultOperationRequest;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultOperationVariable;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultProperty;
import org.eclipse.slm.aas.clients.core.async.AsyncHandle;
import org.eclipse.slm.aas.clients.core.async.AsyncStatus;
import org.eclipse.slm.aas.clients.core.error.ConflictException;
import org.eclipse.slm.aas.clients.core.error.NotFoundException;
import org.eclipse.slm.aas.clients.core.profile.DetectionFallback;
import org.eclipse.slm.aas.clients.submodelrepository.SubmodelRepositoryClient;
import org.eclipse.slm.aas.clients.submodelservice.SubmodelServiceClient;
import org.eclipse.slm.aas.core.operation.OperationRequestValueOnly;
import org.eclipse.slm.aas.core.valueonly.ValueOnly;
import org.eclipse.slm.aas.core.version.ApiVersion;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;

import javax.xml.datatype.DatatypeFactory;
import java.time.Duration;
import java.util.List;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Synchronous and asynchronous operation calls with the SDK's Submodel Service client against the writable
 * endpoints, in both forms (full and ValueOnly), including the 302 of the status endpoint, failures and timeouts.
 */
@SpringBootTest(classes = TestApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class OperationContractTest {

    private static final Duration WAIT = Duration.ofSeconds(10);
    private static final Duration POLL = Duration.ofMillis(20);

    @LocalServerPort
    int port;

    static Stream<Arguments> endpoints() {
        return Stream.of(Arguments.of("/w30/tenant-1", ApiVersion.V3_0), Arguments.of("/w31", ApiVersion.V3_1),
                Arguments.of("/w32", ApiVersion.V3_2));
    }

    private SubmodelServiceClient operations(String basePath) {
        return SubmodelRepositoryClient.builder("http://localhost:" + port + basePath)
                .detectProfile(DetectionFallback.FAIL).build().submodel(MemorySubmodelProvider.OPERATIONS_ID);
    }

    private static OperationVariable variable(String idShort, int value) {
        return new DefaultOperationVariable.Builder().value(new DefaultProperty.Builder().idShort(idShort)
                .valueType(DataTypeDefXsd.INT).value(String.valueOf(value)).build()).build();
    }

    private static DefaultOperationRequest request(List<OperationVariable> inputs, Duration timeout)
            throws Exception {
        return new DefaultOperationRequest.Builder().inputArguments(inputs)
                .clientTimeoutDuration(DatatypeFactory.newInstance().newDuration(timeout.toMillis())).build();
    }

    @ParameterizedTest
    @MethodSource("endpoints")
    void invokesSynchronously(String basePath, ApiVersion version) throws Exception {
        var client = operations(basePath);

        var result = client.invokeOperation("Add", request(List.of(variable("a", 2), variable("b", 3)), WAIT));
        assertThat(result.getExecutionState()).isEqualTo(ExecutionState.COMPLETED);
        assertThat(result.getSuccess()).isTrue();
        assertThat(((Property) result.getOutputArguments().getFirst().getValue()).getValue()).isEqualTo("5");

        var value = client.invokeOperationValueOnly("Add",
                OperationRequestValueOnly.of(ValueOnly.parse("{\"a\":4,\"b\":5}"), WAIT));
        assertThat(value.isSuccess()).isTrue();
        assertThat(value.output().orElseThrow().get("sum").toString()).isEqualTo("9");

        assertThatThrownBy(() -> client.invokeOperation("Fail", request(List.of(), WAIT)))
                .isInstanceOf(ConflictException.class);
    }

    @ParameterizedTest
    @MethodSource("endpoints")
    void invokesAsynchronouslyAndAwaitsTheResult(String basePath, ApiVersion version) throws Exception {
        var client = operations(basePath);

        var handle = client.invokeOperationAsync("Add", request(List.of(variable("a", 1), variable("b", 2)), WAIT));
        var result = client.awaitOperationResult("Add", handle, WAIT, POLL);
        assertThat(result.getExecutionState()).isEqualTo(ExecutionState.COMPLETED);
        assertThat(((Property) result.getOutputArguments().getFirst().getValue()).getValue()).isEqualTo("3");
        assertThat(client.getOperationStatus("Add", handle)).isInstanceOf(AsyncStatus.Finished.class);

        var valueHandle = client.invokeOperationAsyncValueOnly("Add",
                OperationRequestValueOnly.of(ValueOnly.parse("{\"a\":10,\"b\":20}"), WAIT));
        var value = client.awaitOperationResultValueOnly("Add", valueHandle, WAIT, POLL);
        assertThat(value.output().orElseThrow().get("sum").toString()).isEqualTo("30");

        assertThatThrownBy(() -> client.getOperationStatus("Add", new AsyncHandle("unknown")))
                .isInstanceOf(NotFoundException.class);
        assertThatThrownBy(() -> client.getOperationResult("Sleep", handle))
                .isInstanceOf(NotFoundException.class);
    }

    @ParameterizedTest
    @MethodSource("endpoints")
    void reportsRunningFailedAndTimedOutExecutions(String basePath, ApiVersion version) throws Exception {
        var client = operations(basePath);

        var running = client.invokeOperationAsync("Sleep", request(List.of(variable("millis", 500)), WAIT));
        assertThat(client.getOperationStatus("Sleep", running)).isInstanceOfSatisfying(AsyncStatus.Running.class,
                status -> assertThat(status.result().executionState().value()).isIn("Initiated", "Running"));
        assertThat(client.awaitOperationResult("Sleep", running, WAIT, POLL).getExecutionState())
                .isEqualTo(ExecutionState.COMPLETED);

        var failed = client.awaitOperationResult("Fail",
                client.invokeOperationAsync("Fail", request(List.of(), WAIT)), WAIT, POLL);
        assertThat(failed.getExecutionState()).isEqualTo(ExecutionState.FAILED);
        assertThat(failed.getSuccess()).isFalse();
        assertThat(failed.getMessages().getFirst().getText()).isEqualTo("Operation Fail always fails");

        var timedOut = client.awaitOperationResult("Sleep", client.invokeOperationAsync("Sleep",
                request(List.of(variable("millis", 60_000)), Duration.ofMillis(200))), WAIT, POLL);
        assertThat(timedOut.getExecutionState()).isEqualTo(ExecutionState.TIMEOUT);
    }
}
