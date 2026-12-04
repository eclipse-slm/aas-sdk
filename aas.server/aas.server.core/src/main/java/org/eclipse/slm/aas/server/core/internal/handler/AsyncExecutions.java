package org.eclipse.slm.aas.server.core.internal.handler;

import org.eclipse.digitaltwin.aas4j.v3.model.ExecutionState;
import org.eclipse.digitaltwin.aas4j.v3.model.MessageType;
import org.eclipse.digitaltwin.aas4j.v3.model.OperationResult;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultMessage;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultOperationResult;
import org.eclipse.slm.aas.server.core.endpoint.AsyncOperations;
import org.eclipse.slm.aas.server.core.error.AasServerException;
import org.eclipse.slm.aas.server.core.provider.IdShortPath;
import org.eclipse.slm.aas.server.core.provider.RequestContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.security.Principal;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

/**
 * The asynchronous executions of one endpoint, in memory. Each execution has a random UUID as handle id, is bound to
 * the submodel id and idShort path of its operation and to the name of the caller's principal (a status or result
 * request for another operation or by another principal is 404, like an unknown handle), and remembers whether it
 * was started with {@code $value} (its status then redirects to {@code operation-results/{id}/$value}).
 *
 * <p>States: {@code Initiated} until the executor starts the call, {@code Running} while it runs, then the state of
 * the normalized result, {@code Failed} if the call threw, or {@code Timeout} if the timeout expired first (the call
 * is then interrupted and its late result ignored). {@code Unknown} is never written. Finished executions are
 * removed {@link AsyncOperations#resultTtl()} after they finished, on the next access of the store.
 *
 * <p><b>Internal:</b> used by the server core; not part of the public API and may change without notice.
 */
public final class AsyncExecutions {

    private static final Logger LOG = LoggerFactory.getLogger(AsyncExecutions.class);

    /** One execution. */
    public static final class Execution {

        private final String handleId;
        private final String submodelId;
        private final IdShortPath path;
        private final String principal;
        private final boolean value;
        private volatile ExecutionState state = ExecutionState.INITIATED;
        private volatile OperationResult result;
        private volatile Instant finishedAt;

        private Execution(String handleId, String submodelId, IdShortPath path, String principal, boolean value) {
            this.handleId = handleId;
            this.submodelId = submodelId;
            this.path = path;
            this.principal = principal;
            this.value = value;
        }

        public String handleId() {
            return handleId;
        }

        /** Whether the call was started with {@code invoke-async/$value}. */
        public boolean value() {
            return value;
        }

        public ExecutionState state() {
            return state;
        }

        public boolean isFinished() {
            return finishedAt != null;
        }

        /** The final result, or while the call runs a result with the current state and {@code success: false}. */
        public OperationResult result() {
            var finished = result;
            return finished != null ? finished
                    : new DefaultOperationResult.Builder().executionState(state).success(false).build();
        }

        private synchronized void running() {
            if (finishedAt == null) {
                state = ExecutionState.RUNNING;
            }
        }

        private synchronized boolean finish(OperationResult finalResult, Instant now) {
            if (finishedAt != null) {
                return false;
            }
            result = finalResult;
            state = finalResult.getExecutionState();
            finishedAt = now;
            return true;
        }
    }

    private final AsyncOperations settings;
    private final Supplier<String> correlationIds;
    private final Map<String, Execution> executions = new ConcurrentHashMap<>();

    public AsyncExecutions(AsyncOperations settings, Supplier<String> correlationIds) {
        this.settings = settings;
        this.correlationIds = correlationIds;
    }

    /** Thrown by {@link #start} when the endpoint keeps {@link AsyncOperations#maxOperations()} executions. */
    public static final class CapacityExceededException extends RuntimeException {
        CapacityExceededException(int max) {
            super("This endpoint already keeps " + max + " asynchronous operation executions; try again later");
        }
    }

    /**
     * Starts {@code call} on the executor and returns the new execution.
     *
     * @param timeout the timeout of the call, or {@code null} for the configured default
     * @throws CapacityExceededException if the store is full
     */
    public Execution start(String submodelId, IdShortPath path, boolean value, Duration timeout, RequestContext ctx,
                           Supplier<OperationResult> call) {
        evictExpired();
        if (executions.size() >= settings.maxOperations()) {
            throw new CapacityExceededException(settings.maxOperations());
        }
        var execution = new Execution(UUID.randomUUID().toString(), submodelId, path, principalOf(ctx), value);
        executions.put(execution.handleId, execution);
        var task = new FutureTask<Void>(() -> run(execution, call), null);
        var effective = timeout != null ? timeout : settings.defaultTimeout();
        CompletableFuture.delayedExecutor(effective.toMillis(), TimeUnit.MILLISECONDS).execute(() -> {
            if (execution.finish(failed(ExecutionState.TIMEOUT, "The operation did not finish within " + effective,
                    null), now())) {
                task.cancel(true);
            }
        });
        try {
            settings.executor().execute(task);
        } catch (RuntimeException e) {
            executions.remove(execution.handleId);
            throw e;
        }
        return execution;
    }

    /**
     * The execution of the handle, if it exists, has not expired and belongs to this operation and caller.
     */
    public Optional<Execution> find(String handleId, String submodelId, IdShortPath path, RequestContext ctx) {
        evictExpired();
        return Optional.ofNullable(executions.get(handleId))
                .filter(e -> e.submodelId.equals(submodelId) && e.path.equals(path)
                        && Objects.equals(e.principal, principalOf(ctx)));
    }

    /** The number of executions kept (running or not yet expired). */
    public int size() {
        evictExpired();
        return executions.size();
    }

    private void run(Execution execution, Supplier<OperationResult> call) {
        execution.running();
        OperationResult result = null;
        try {
            result = OperationCalls.normalize(call.get());
        } catch (AasServerException e) {
            result = failed(ExecutionState.FAILED, e.getMessage(), null);
        } catch (RuntimeException e) {
            if (!execution.isFinished()) { // otherwise interrupted after the timeout
                var correlationId = correlationIds.get();
                LOG.error("Asynchronous operation call {} failed, correlation id {}", execution.handleId,
                        correlationId, e);
                result = failed(ExecutionState.FAILED, "Internal server error (correlation id " + correlationId
                        + ")", correlationId);
            }
        } finally {
            // an Error passes, but the execution still ends
            execution.finish(result != null ? result
                    : failed(ExecutionState.FAILED, "Internal server error", null), now());
        }
    }

    private OperationResult failed(ExecutionState state, String text, String correlationId) {
        return new DefaultOperationResult.Builder().executionState(state).success(false)
                .messages(List.of(new DefaultMessage.Builder().messageType(state == ExecutionState.TIMEOUT
                                ? MessageType.ERROR : MessageType.EXCEPTION)
                        .text(text).correlationId(correlationId).timestamp(now().toString()).build()))
                .build();
    }

    private void evictExpired() {
        var oldest = now().minus(settings.resultTtl());
        executions.values().removeIf(e -> e.finishedAt != null && e.finishedAt.isBefore(oldest));
    }

    private Instant now() {
        return settings.clock().instant();
    }

    private static String principalOf(RequestContext ctx) {
        return ctx.principal().map(Principal::getName).orElse(null);
    }
}
