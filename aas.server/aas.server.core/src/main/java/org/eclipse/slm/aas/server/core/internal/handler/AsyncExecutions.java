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
import org.eclipse.slm.aas.server.core.error.BadRequestException;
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
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.FutureTask;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * The asynchronous executions of one endpoint, kept in its {@link AsyncExecutionStore} (by default a new
 * {@link InMemoryAsyncExecutionStore}). Each execution has a random UUID as handle id, is bound to the endpoint (its
 * expanded base path), the submodel id and idShort path of its operation and the name of the caller's principal (a
 * status or result request through another endpoint, for another operation or by another principal is 404, like an
 * unknown handle), and remembers whether it was started with {@code $value} (its status then redirects to
 * {@code operation-results/{id}/$value}).
 *
 * <p>Timeouts run on a timer of this instance (one daemon thread, created with the first call); the scheduled task
 * of an execution is kept here, never in the store, and cancelled (and removed from the timer's queue) as soon as
 * the execution finishes. A {@code clientTimeoutDuration} over {@link AsyncOperations#maxTimeout()} is a 400.
 * {@link #close()} stops the timer; afterwards no execution starts (503).
 *
 * <p>States: {@code Initiated} until the executor starts the call, {@code Running} while it runs, then the state of
 * the normalized result, {@code Failed} if the call threw, or {@code Timeout} if the timeout expired first (the call
 * is then interrupted and its late result ignored). {@code Unknown} is never written. Finished executions expire
 * {@link AsyncOperations#resultTtl()} after they finished. The calls run in this JVM, whatever the store.
 *
 * <p><b>Internal:</b> used by the server core; not part of the public API and may change without notice.
 */
public final class AsyncExecutions implements AutoCloseable {

    private static final Logger LOG = LoggerFactory.getLogger(AsyncExecutions.class);

    private final AsyncOperations settings;
    private final AsyncExecutionStore store;
    private final Function<RequestContext, String> endpointOf;
    private final Supplier<String> correlationIds;
    private final Map<String, ScheduledFuture<?>> timeouts = new ConcurrentHashMap<>();
    private ScheduledThreadPoolExecutor timer;
    private boolean closed;

    /**
     * @param endpointOf the endpoint identity of a request for the owner binding, e.g. the expanded base path
     */
    public AsyncExecutions(AsyncOperations settings, Function<RequestContext, String> endpointOf,
                           Supplier<String> correlationIds) {
        this.settings = settings;
        this.store = settings.store().orElseGet(() -> new InMemoryAsyncExecutionStore(settings.clock()));
        this.endpointOf = endpointOf;
        this.correlationIds = correlationIds;
    }

    /**
     * Thrown by {@link #start} when no execution can start now: the store keeps
     * {@link AsyncOperations#maxOperations()} executions, or the handler has been closed. Answered 503.
     */
    public static final class UnavailableException extends RuntimeException {
        UnavailableException(String message) {
            super(message);
        }
    }

    /**
     * Starts {@code call} on the executor and returns the new execution.
     *
     * @param timeout the timeout of the call, or {@code null} for the configured default
     * @throws BadRequestException  if {@code timeout} exceeds {@link AsyncOperations#maxTimeout()}
     * @throws UnavailableException if the store is full or this instance is closed
     */
    public AsyncExecution start(String submodelId, IdShortPath path, boolean value, Duration timeout,
                                RequestContext ctx, Supplier<OperationResult> call) {
        if (timeout != null && timeout.compareTo(settings.maxTimeout()) > 0) {
            throw new BadRequestException("clientTimeoutDuration " + timeout + " exceeds the maximum of "
                    + settings.maxTimeout() + " of this endpoint");
        }
        var timer = timer();
        var effective = timeout != null ? timeout : settings.defaultTimeout();
        var now = now();
        var execution = AsyncExecution.builder().handleId(UUID.randomUUID().toString()).endpoint(endpointOf.apply(ctx))
                .submodelId(submodelId).idShortPath(path).principal(principalOf(ctx)).valueOnly(value)
                .state(ExecutionState.INITIATED).createdAt(now).timeoutAt(now.plus(effective)).build();
        if (!store.add(execution, settings.maxOperations())) {
            throw new UnavailableException("This endpoint already keeps " + settings.maxOperations()
                    + " asynchronous operation executions; try again later");
        }
        var handleId = execution.handleId();
        var task = new FutureTask<Void>(() -> run(execution, call), null);
        try {
            var timeoutTask = timer.schedule(() -> {
                try {
                    if (finish(execution, failed(ExecutionState.TIMEOUT, "The operation did not finish within "
                            + effective, null))) {
                        task.cancel(true);
                    }
                } finally {
                    timeouts.remove(handleId);
                }
            }, effective.toNanos(), TimeUnit.NANOSECONDS);
            timeouts.put(handleId, timeoutTask);
            if (timeoutTask.isDone()) { // a very short timeout that has already run
                timeouts.remove(handleId, timeoutTask);
            }
            settings.executor().execute(task);
        } catch (RuntimeException e) {
            cancelTimeout(handleId);
            store.remove(handleId);
            if (e instanceof java.util.concurrent.RejectedExecutionException && isClosed()) {
                throw new UnavailableException("This endpoint has been shut down");
            }
            throw e;
        }
        return execution;
    }

    /**
     * The execution of the handle, if it exists, has not expired and belongs to this endpoint, operation and caller.
     */
    public Optional<AsyncExecution> find(String handleId, String submodelId, IdShortPath path, RequestContext ctx) {
        var endpoint = endpointOf.apply(ctx);
        return store.find(handleId)
                .filter(e -> e.endpoint().equals(endpoint) && e.submodelId().equals(submodelId)
                        && e.idShortPath().equals(path)
                        && e.principal().equals(Optional.ofNullable(principalOf(ctx))));
    }

    /** The final result, or while the call runs a result with the current state and {@code success: false}. */
    public static OperationResult resultOf(AsyncExecution execution) {
        return execution.result().orElseGet(() -> new DefaultOperationResult.Builder()
                .executionState(execution.state()).success(false).build());
    }

    /** The number of timeouts the timer still holds; for tests. */
    int pendingTimeouts() {
        synchronized (this) {
            return timer == null ? 0 : timer.getQueue().size();
        }
    }

    /**
     * Stops the timer: pending timeouts are dropped (the running calls go on, but no longer time out) and no further
     * execution starts. Idempotent.
     */
    @Override
    public void close() {
        ScheduledThreadPoolExecutor stopping;
        synchronized (this) {
            closed = true;
            stopping = timer;
        }
        if (stopping != null) {
            stopping.shutdownNow();
        }
        timeouts.clear();
    }

    private synchronized boolean isClosed() {
        return closed;
    }

    private synchronized ScheduledThreadPoolExecutor timer() {
        if (closed) {
            throw new UnavailableException("This endpoint has been shut down");
        }
        if (timer == null) {
            var created = new ScheduledThreadPoolExecutor(1, runnable -> {
                var thread = new Thread(runnable, "aas-async-operation-timeouts");
                thread.setDaemon(true);
                return thread;
            });
            created.setRemoveOnCancelPolicy(true);
            created.setExecuteExistingDelayedTasksAfterShutdownPolicy(false);
            timer = created;
        }
        return timer;
    }

    private void cancelTimeout(String handleId) {
        var timeout = timeouts.remove(handleId);
        if (timeout != null) {
            timeout.cancel(false);
        }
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
            try {
                finish(execution, result != null ? result : failed(ExecutionState.FAILED, "Internal server error",
                        null));
            } finally {
                cancelTimeout(execution.handleId());
            }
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
