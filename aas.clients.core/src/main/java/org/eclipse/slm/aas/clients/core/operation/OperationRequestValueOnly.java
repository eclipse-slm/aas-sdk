package org.eclipse.slm.aas.clients.core.operation;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.databind.annotation.JsonSerialize;
import com.fasterxml.jackson.databind.ser.std.ToStringSerializer;
import org.eclipse.slm.aas.clients.core.valueonly.ValueOnly;
import org.eclipse.slm.aas.clients.core.valueonly.ValueOnlyMapper;

import java.time.Duration;

/**
 * Body of {@code POST …/invoke/$value} and {@code …/invoke-async/$value} ({@code OperationRequestValueOnly}):
 * the argument values as ValueOnly objects keyed by idShort, e.g. {@code {"a": 5, "b": "x"}}. Build them from
 * the Operation's variables with {@link ValueOnlyMapper#toValueOnly(java.util.List)}. Fields that are
 * {@code null} are not sent.
 *
 * <p>The non-ValueOnly variant uses aas4j's {@code OperationRequest} ({@code DefaultOperationRequest.Builder}).
 *
 * @param inputArguments        values of the input variables, or {@code null}
 * @param inoutputArguments     values of the in-output variables, or {@code null}
 * @param clientTimeoutDuration how long the client waits, sent as {@code xs:duration} (e.g. {@code PT10S}),
 *                              or {@code null}; required by the asynchronous variant from V3.1.2 on
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record OperationRequestValueOnly(
        @JsonProperty("inputArguments") ValueOnly inputArguments,
        @JsonProperty("inoutputArguments") ValueOnly inoutputArguments,
        @JsonProperty("clientTimeoutDuration") @JsonSerialize(using = ToStringSerializer.class)
        Duration clientTimeoutDuration) {

    /**
     * @throws IllegalArgumentException if {@code clientTimeoutDuration} is zero or negative
     */
    public OperationRequestValueOnly {
        if (clientTimeoutDuration != null && (clientTimeoutDuration.isNegative() || clientTimeoutDuration.isZero())) {
            throw new IllegalArgumentException("clientTimeoutDuration must be positive, was " + clientTimeoutDuration);
        }
    }

    /**
     * Only input arguments and a timeout.
     *
     * @param inputArguments        values of the input variables, or {@code null}
     * @param clientTimeoutDuration how long the client waits, or {@code null}
     * @return the request
     * @throws IllegalArgumentException if {@code clientTimeoutDuration} is zero or negative
     */
    public static OperationRequestValueOnly of(ValueOnly inputArguments, Duration clientTimeoutDuration) {
        return new OperationRequestValueOnly(inputArguments, null, clientTimeoutDuration);
    }
}
