package org.eclipse.slm.aas.clients.core.operation;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import org.eclipse.slm.aas.clients.core.async.ExecutionState;
import org.eclipse.slm.aas.clients.core.error.Message;
import org.eclipse.slm.aas.clients.core.valueonly.ValueOnly;
import org.eclipse.slm.aas.clients.core.valueonly.ValueOnlyMapper;

import java.util.List;
import java.util.Optional;

/**
 * Result of {@code POST …/invoke/$value} and {@code GET …/operation-results/{handleId}/$value}
 * ({@code OperationResultValueOnly}): the output values as ValueOnly objects keyed by idShort. Merge them onto
 * the Operation's variables with {@link ValueOnlyMapper#applyValues(java.util.List, ValueOnly)}.
 *
 * <p>The non-ValueOnly variant uses aas4j's {@code OperationResult}. Unknown {@code executionState} values map
 * to {@link ExecutionState#UNKNOWN}; a missing one stays {@code null}.
 *
 * @param messages          messages of the server, never {@code null}
 * @param executionState    state of the execution, or {@code null} if not sent
 * @param success           whether the operation succeeded, or {@code null} if not sent
 * @param outputArguments   values of the output variables, or {@code null} if not sent
 * @param inoutputArguments values of the in-output variables, or {@code null} if not sent
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record OperationResultValueOnly(
        @JsonProperty("messages") List<Message> messages,
        @JsonProperty("executionState") ExecutionState executionState,
        @JsonProperty("success") Boolean success,
        @JsonProperty("outputArguments") ValueOnly outputArguments,
        @JsonProperty("inoutputArguments") ValueOnly inoutputArguments) {

    public OperationResultValueOnly {
        messages = messages == null ? List.of() : List.copyOf(messages);
    }

    /** {@code true} only if the server reported {@code success: true}. */
    public boolean isSuccess() {
        return Boolean.TRUE.equals(success);
    }

    public Optional<ValueOnly> output() {
        return Optional.ofNullable(outputArguments);
    }

    public Optional<ValueOnly> inoutput() {
        return Optional.ofNullable(inoutputArguments);
    }
}
