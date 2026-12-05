package org.eclipse.slm.aas.server.core.internal.handler;

import org.eclipse.digitaltwin.aas4j.v3.model.ExecutionState;
import org.eclipse.digitaltwin.aas4j.v3.model.MessageType;
import org.eclipse.digitaltwin.aas4j.v3.model.OperationResult;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultMessage;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultOperationResult;
import org.eclipse.slm.aas.server.core.endpoint.AsyncExecution;
import org.eclipse.slm.aas.server.core.endpoint.AsyncExecutionStore;
import org.eclipse.slm.aas.server.core.endpoint.AsyncOperations;
import org.eclipse.slm.aas.server.core.endpoint.InMemoryAsyncExecutionStore;
import org.eclipse.slm.aas.server.core.error.AasServerException;
import org.eclipse.slm.aas.server.core.provider.IdShortPath;
import org.eclipse.slm.aas.server.core.provider.RequestContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.security.Principal;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

/**
 * The asynchronous executions of one endpoint, kept in its {@link AsyncExecutionStore} (by default a new
 * {@link InMemoryAsyncExecutionStore}). Each execution has a random UUID as handle id, is bound to the submodel id
 * and idShort path of its operation and to the name of the caller's principal (a status or result request for
 * another operation or by another principal is 404, like an unknown handle), and remembers whether it was started
 * with {@code $value} (its status then redirects to {@code operation-results/{id}/$value}).
 *
 * <p>States: {@code Initiated} until the executor starts the call, {@code Running} while it runs, then the state of
 * the normalized result, {@code Failed} if the call threw, or {@code Timeout} if the timeout expired first (the call
 * is then interrupted and its late result ignored). {@code Unknown} is never written. Finished executions expire
 * {@link AsyncOperations#resultTtl()} after they finished. The calls run in this JVM, whatever the store.
 *
 * <p><b>Internal:</b> used by the server core; not part of the public API and may change without notice.
 */
public final class AsyncExecutions {

    private static final Logger LOG = LoggerFactory.getLogger(AsyncExecutions.class);

    private final AsyncOperations settings;
    private final AsyncExecutionStore store;
    private final Supplier<String> correlationIds;

    public AsyncExecutions(AsyncOperations settings, Supplier<String> correlationIds) {
        this.settings = settings;
        this.store = settings.store().orElseGet(() -> new InMemoryAsyncExecutionStore(settings.clock()));
        this.correlationIds = correlationIds;
    }

    /** Thrown by {@link #start} when the store keeps {@link AsyncOperations#maxOperations()} executions. */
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
    public AsyncExecution start(String submodelId, IdShortPath path, boolean value, Duration timeout,
                                RequestContext ctx, Supplier<OperationResult> call) {
        var effective = timeout != null ? timeout : settings.defaultTimeout();
        var now = now();
        var execution = AsyncExecution.builder().handleId(UUID.randomUUID().toString()).submodelId(submodelId)
                .idShortPath(path).principal(principalOf(ctx)).valueOnly(value).state(ExecutionState.INITIATED)
                .createdAt(now).timeoutAt(now.plus(effective)).build();
        if (!store.add(execution, settings.maxOperations())) {
            throw new CapacityExceededException(settings.maxOperations());
        }
        var task = new FutureTask<Void>(() -> run(execution, call), null);
        CompletableFuture.delayedExecutor(effective.toMillis(), TimeUnit.MILLISECONDS).execute(() -> {
            if (finish(execution, failed(ExecutionState.TIMEOUT, "The operation did not finish within " + effective,
                    null))) {
                task.cancel(true);
            }
        });
        try {
            settings.executor().execute(task);
        } catch (RuntimeException e) {
            store.remove(execution.handleId());
            throw e;
        }
        return execution;
    }

    /**
     * The execution of the handle, if it exists, has not expired and belongs to this operation and caller.
     */
    public Optional<AsyncExecution> find(String handleId, String submodelId, IdShortPath path, RequestContext ctx) {
        return store.find(handleId)
                .filter(e -> e.submodelId().equals(submodelId) && e.idShortPath().equals(path)
                        && e.principal().equals(Optional.ofNullable(principalOf(ctx))));
    }

    /** The final result, or while the call runs a result with the current state and {@code success: false}. */
    public static OperationResult resultOf(AsyncExecution execution) {
        return execution.result().orElseGet(() -> new DefaultOperationResult.Builder()
                .executionState(execution.state()).success(false).build());
    }

    private void run(AsyncExecution execution, Supplier<OperationResult> call) {
        store.update(execution.toBuilder().state(ExecutionState.RUNNING).build());
        OperationResult result = null;
        try {
            result = OperationCalls.normalize(call.get());
        } catch (AasServerException e) {
            result = failed(ExecutionState.FAILED, e.getMessage(), null);
        } catch (RuntimeException e) {
            if (!isFinished(execution)) { // otherwise interrupted after the timeout
                var correlationId = correlationIds.get();
                LOG.error("Asynchronous operation call {} failed, correlation id {}", execution.handleId(),
                        correlationId, e);
                result = failed(ExecutionState.FAILED, "Internal server error (correlation id " + correlationId
                        + ")", correlationId);
            }
        } finally {
            // an Error passes, but the execution still ends
            finish(execution, result != null ? result : failed(ExecutionState.FAILED, "Internal server error", null));
        }
    }

    /** Writes the final result unless the execution has finished already; whether it was written. */
    private boolean finish(AsyncExecution execution, OperationResult result) {
        var now = now();
        return store.update(execution.toBuilder().state(result.getExecutionState()).result(result).finishedAt(now)
                .expiresAt(now.plus(settings.resultTtl())).build());
    }

    private boolean isFinished(AsyncExecution execution) {
        return store.find(execution.handleId()).map(AsyncExecution::isFinished).orElse(true);
    }

    private OperationResult failed(ExecutionState state, String text, String correlationId) {
        return new DefaultOperationResult.Builder().executionState(state).success(false)
                .messages(List.of(new DefaultMessage.Builder().messageType(state == ExecutionState.TIMEOUT
                                ? MessageType.ERROR : MessageType.EXCEPTION)
                        .text(text).correlationId(correlationId).timestamp(now().toString()).build()))
                .build();
    }

    private Instant now() {
        return settings.clock().instant();
    }

    private static String principalOf(RequestContext ctx) {
        return ctx.principal().map(Principal::getName).orElse(null);
    }
}
