package org.eclipse.slm.aas.server.core.endpoint;

import org.eclipse.digitaltwin.aas4j.v3.model.ExecutionState;
import org.eclipse.digitaltwin.aas4j.v3.model.OperationResult;
import org.eclipse.slm.aas.server.core.provider.IdShortPath;

import java.time.Instant;
import java.util.Objects;
import java.util.Optional;

/**
 * The state of one asynchronous operation call ({@code POST …/invoke-async[/$value]}) as an
 * {@link AsyncExecutionStore} keeps it. Immutable: the SDK creates a new instance for every change
 * ({@link #toBuilder()}) and hands it to the store. A final class with accessors rather than a record, so that
 * further properties can be added without breaking stores.
 *
 * <p>The owner binding ({@link #endpoint()}, {@link #submodelId()}, {@link #idShortPath()}, {@link #principal()}) is
 * checked by the SDK: a status or result request through another endpoint, for another operation or by another
 * principal is answered 404, like an unknown handle. A store only keeps the values.
 *
 * <p>{@link #result()} is an AAS4J {@code OperationResult}, which is mutable; the SDK never changes it after handing
 * it to the store, and stores must not change it either. Stores that share executions between JVMs serialize it, e.g.
 * with the mapper of {@code org.eclipse.slm.aas.core.json.AasJson}.
 */
public final class AsyncExecution {

    private final String handleId;
    private final String endpoint;
    private final String submodelId;
    private final IdShortPath idShortPath;
    private final String principal;
    private final boolean valueOnly;
    private final ExecutionState state;
    private final OperationResult result;
    private final Instant createdAt;
    private final Instant timeoutAt;
    private final Instant finishedAt;
    private final Instant expiresAt;

    private AsyncExecution(Builder builder) {
        this.handleId = Objects.requireNonNull(builder.handleId, "handleId");
        this.endpoint = Objects.requireNonNull(builder.endpoint, "endpoint");
        this.submodelId = Objects.requireNonNull(builder.submodelId, "submodelId");
        this.idShortPath = Objects.requireNonNull(builder.idShortPath, "idShortPath");
        this.principal = builder.principal;
        this.valueOnly = builder.valueOnly;
        this.state = Objects.requireNonNull(builder.state, "state");
        this.result = builder.result;
        this.createdAt = Objects.requireNonNull(builder.createdAt, "createdAt");
        this.timeoutAt = Objects.requireNonNull(builder.timeoutAt, "timeoutAt");
        this.finishedAt = builder.finishedAt;
        this.expiresAt = builder.expiresAt;
        if ((finishedAt == null) != (expiresAt == null) || (finishedAt == null) != (result == null)) {
            throw new IllegalArgumentException("result, finishedAt and expiresAt are set together (when the "
                    + "execution finishes) or not at all");
        }
    }

    public static Builder builder() {
        return new Builder();
    }

    /** A builder with the values of this execution, to derive a changed copy. */
    public Builder toBuilder() {
        var builder = new Builder();
        builder.handleId = handleId;
        builder.endpoint = endpoint;
        builder.submodelId = submodelId;
        builder.idShortPath = idShortPath;
        builder.principal = principal;
        builder.valueOnly = valueOnly;
        builder.state = state;
        builder.result = result;
        builder.createdAt = createdAt;
        builder.timeoutAt = timeoutAt;
        builder.finishedAt = finishedAt;
        builder.expiresAt = expiresAt;
        return builder;
    }

    /** The handle id of the {@code Location}s, a random UUID; unique in the store. */
    public String handleId() {
        return handleId;
    }

    /**
     * The endpoint that accepted the call (owner binding): its base path with the values of its variables, e.g.
     * {@code /resources/42} for {@code /resources/{resourceId}}, {@code ""} for the root. A store shared by several
     * endpoints therefore never answers a handle through another endpoint, nor through the same endpoint for other
     * path variables.
     */
    public String endpoint() {
        return endpoint;
    }

    /** The id of the submodel of the operation (owner binding). */
    public String submodelId() {
        return submodelId;
    }

    /** The idShort path of the operation (owner binding). */
    public IdShortPath idShortPath() {
        return idShortPath;
    }

    /** The name of the caller's principal (owner binding); empty for anonymous calls. */
    public Optional<String> principal() {
        return Optional.ofNullable(principal);
    }

    /** Whether the call was started with {@code invoke-async/$value}; its status then redirects to {@code …/$value}. */
    public boolean valueOnly() {
        return valueOnly;
    }

    /**
     * {@code Initiated} until the executor starts the call, {@code Running} while it runs, then the final state
     * ({@code Completed}, {@code Canceled}, {@code Failed} or {@code Timeout}).
     */
    public ExecutionState state() {
        return state;
    }

    /** The final result; empty until the execution has finished. */
    public Optional<OperationResult> result() {
        return Optional.ofNullable(result);
    }

    /** When the call was accepted. */
    public Instant createdAt() {
        return createdAt;
    }

    /**
     * When the call times out ({@code clientTimeoutDuration} or the configured default after {@link #createdAt()}).
     * The executing JVM finishes the execution with {@code Timeout} then; a store may use it to expire executions
     * whose JVM has gone away and that therefore never finish.
     */
    public Instant timeoutAt() {
        return timeoutAt;
    }

    /** When the execution finished; empty while it runs. */
    public Optional<Instant> finishedAt() {
        return Optional.ofNullable(finishedAt);
    }

    /**
     * From when on the store must no longer return the execution ({@link #finishedAt()} plus the result TTL of
     * {@link AsyncOperations#resultTtl()}); empty while it runs.
     */
    public Optional<Instant> expiresAt() {
        return Optional.ofNullable(expiresAt);
    }

    /** Whether the execution has finished, i.e. has its final result. */
    public boolean isFinished() {
        return finishedAt != null;
    }

    /** Whether the execution has expired at {@code now}: finished and {@code now} after {@link #expiresAt()}. */
    public boolean isExpiredAt(Instant now) {
        return expiresAt != null && expiresAt.isBefore(now);
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof AsyncExecution other && handleId.equals(other.handleId)
                && endpoint.equals(other.endpoint) && submodelId.equals(other.submodelId) && idShortPath.equals(other.idShortPath)
                && Objects.equals(principal, other.principal) && valueOnly == other.valueOnly
                && state == other.state && Objects.equals(result, other.result) && createdAt.equals(other.createdAt)
                && timeoutAt.equals(other.timeoutAt) && Objects.equals(finishedAt, other.finishedAt)
                && Objects.equals(expiresAt, other.expiresAt);
    }

    @Override
    public int hashCode() {
        return Objects.hash(handleId, endpoint, submodelId, idShortPath, principal, valueOnly, state, result, createdAt,
                timeoutAt, finishedAt, expiresAt);
    }

    @Override
    public String toString() {
        return "AsyncExecution[handleId=" + handleId + ", endpoint=" + endpoint + ", submodelId=" + submodelId + ", idShortPath=" + idShortPath
                + ", principal=" + principal + ", valueOnly=" + valueOnly + ", state=" + state + ", createdAt="
                + createdAt + ", timeoutAt=" + timeoutAt + ", finishedAt=" + finishedAt + ", expiresAt=" + expiresAt
                + "]";
    }

    /**
     * Builder of {@link AsyncExecution}. Required: handle id, endpoint, submodel id, idShort path, state, {@code createdAt},
     * {@code timeoutAt}; {@code result}, {@code finishedAt} and {@code expiresAt} are set together or not at all.
     */
    public static final class Builder {

        private String handleId;
        private String endpoint;
        private String submodelId;
        private IdShortPath idShortPath;
        private String principal;
        private boolean valueOnly;
        private ExecutionState state = ExecutionState.INITIATED;
        private OperationResult result;
        private Instant createdAt;
        private Instant timeoutAt;
        private Instant finishedAt;
        private Instant expiresAt;

        private Builder() {
        }

        public Builder handleId(String handleId) {
            this.handleId = handleId;
            return this;
        }

        /** The base path of the accepting endpoint with its variables' values, see {@link AsyncExecution#endpoint()}. */
        public Builder endpoint(String endpoint) {
            this.endpoint = endpoint;
            return this;
        }

        public Builder submodelId(String submodelId) {
            this.submodelId = submodelId;
            return this;
        }

        public Builder idShortPath(IdShortPath idShortPath) {
            this.idShortPath = idShortPath;
            return this;
        }

        /** {@code null}: anonymous. */
        public Builder principal(String principal) {
            this.principal = principal;
            return this;
        }

        public Builder valueOnly(boolean valueOnly) {
            this.valueOnly = valueOnly;
            return this;
        }

        /** Default {@code Initiated}. */
        public Builder state(ExecutionState state) {
            this.state = state;
            return this;
        }

        public Builder result(OperationResult result) {
            this.result = result;
            return this;
        }

        public Builder createdAt(Instant createdAt) {
            this.createdAt = createdAt;
            return this;
        }

        public Builder timeoutAt(Instant timeoutAt) {
            this.timeoutAt = timeoutAt;
            return this;
        }

        public Builder finishedAt(Instant finishedAt) {
            this.finishedAt = finishedAt;
            return this;
        }

        public Builder expiresAt(Instant expiresAt) {
            this.expiresAt = expiresAt;
            return this;
        }

        /**
         * @throws NullPointerException     if a required value is missing
         * @throws IllegalArgumentException if only some of result, {@code finishedAt} and {@code expiresAt} are set
         */
        public AsyncExecution build() {
            return new AsyncExecution(this);
        }
    }
}
