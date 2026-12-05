package org.eclipse.slm.aas.server.core.endpoint;

import java.time.Clock;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The default {@link AsyncExecutionStore}: the executions in memory of this JVM. They are lost on restart and not
 * shared between instances, so behind a load balancer the status requests must reach the instance that accepted
 * the call. Expired executions are removed on the next {@link #add}, {@link #find} or {@link #size}. Thread-safe.
 */
public final class InMemoryAsyncExecutionStore implements AsyncExecutionStore {

    private final Clock clock;
    private final Map<String, AsyncExecution> executions = new ConcurrentHashMap<>();

    /** A store whose expiry uses the system clock (UTC). */
    public InMemoryAsyncExecutionStore() {
        this(Clock.systemUTC());
    }

    /**
     * @param clock the clock of the expiry; the same as {@link AsyncOperations#clock()}
     */
    public InMemoryAsyncExecutionStore(Clock clock) {
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    @Override
    public synchronized boolean add(AsyncExecution execution, int maxExecutions) {
        Objects.requireNonNull(execution, "execution");
        evictExpired();
        if (executions.size() >= maxExecutions) {
            return false;
        }
        if (executions.putIfAbsent(execution.handleId(), execution) != null) {
            throw new IllegalArgumentException("Duplicate handle id " + execution.handleId());
        }
        return true;
    }

    @Override
    public Optional<AsyncExecution> find(String handleId) {
        evictExpired();
        return Optional.ofNullable(executions.get(handleId));
    }

    @Override
    public boolean update(AsyncExecution execution) {
        var replaced = new boolean[1];
        var now = clock.instant();
        executions.computeIfPresent(execution.handleId(), (id, stored) -> {
            if (stored.isFinished() || stored.isExpiredAt(now)) {
                return stored;
            }
            replaced[0] = true;
            return execution;
        });
        return replaced[0];
    }

    @Override
    public void remove(String handleId) {
        executions.remove(handleId);
    }

    /** The number of executions kept (running or finished and not yet expired). */
    public int size() {
        evictExpired();
        return executions.size();
    }

    private void evictExpired() {
        var now = clock.instant();
        executions.values().removeIf(e -> e.isExpiredAt(now));
    }

    @Override
    public String toString() {
        return "InMemoryAsyncExecutionStore{size=" + executions.size() + "}";
    }
}
