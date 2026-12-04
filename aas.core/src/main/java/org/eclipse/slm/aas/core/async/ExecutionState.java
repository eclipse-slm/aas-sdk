package org.eclipse.slm.aas.core.async;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;

public enum ExecutionState {
    INITIATED("Initiated"),
    RUNNING("Running"),
    COMPLETED("Completed"),
    CANCELED("Canceled"),
    FAILED("Failed"),
    TIMEOUT("Timeout"),
    /** Only for reading a state that is not known to this SDK; a server must never write it. */
    UNKNOWN("Unknown");

    private final String value;

    ExecutionState(String value) {
        this.value = value;
    }

    @JsonValue
    public String value() {
        return value;
    }

    /** {@code true} for the states in which the operation will not change any more. */
    public boolean isFinal() {
        return this == COMPLETED || this == FAILED || this == CANCELED || this == TIMEOUT;
    }

    @JsonCreator
    public static ExecutionState fromValue(String value) {
        for (var state : values()) {
            if (state.value.equalsIgnoreCase(value)) {
                return state;
            }
        }
        return UNKNOWN;
    }
}
