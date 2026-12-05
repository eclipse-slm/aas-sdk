package org.eclipse.slm.aas.server.core.endpoint;

import java.util.Optional;

/**
 * Where an endpoint keeps its asynchronous operation calls ({@link AsyncExecution}s): handle, owner binding, state,
 * result and expiry. Configured with {@link AsyncOperations.Builder#store}; without one, every endpoint keeps its
 * executions in its own {@link InMemoryAsyncExecutionStore}.
 *
 * <p><b>The store shares state, not work.</b> The JVM that accepted {@code POST …/invoke-async} runs the operation
 * on its executor, enforces the timeout and writes every change of the execution to the store. A store that is
 * shared between instances (a database, a distributed cache) lets any instance answer
 * {@code GET …/operation-status} and {@code …/operation-results}, so that status requests need not reach the
 * instance that runs the call. Calls are not handed over: if that JVM stops, its running executions stay
 * {@code Initiated}/{@code Running} until the store drops them (see the contract below).
 *
 * <p><b>Contract.</b>
 * <ul>
 *   <li>Implementations must be thread-safe: the SDK calls them concurrently from request threads, the executor
 *   and the timeout timer, for the same and for different handles.</li>
 *   <li>{@link #find} and {@link #add} must not return or count an execution that has expired
 *   ({@link AsyncExecution#isExpiredAt}); when the store removes expired executions is up to it.</li>
 *   <li>{@link #update} is a compare-and-set: it replaces an execution only while the stored one has not finished,
 *   atomically. The SDK relies on it to let the first final state win when the result and the timeout race.</li>
 *   <li>A store should treat an unfinished execution well past its {@link AsyncExecution#timeoutAt()} (plus a
 *   grace period of a few minutes) as expired and free its capacity slot. Normally the SDK writes its
 *   {@code Timeout} state, retrying a failed {@link #update} a few times with a backoff; an execution whose
 *   updates kept failing, or whose JVM stopped, would otherwise stay {@code Initiated}/{@code Running} and count
 *   against {@code maxExecutions} for ever. {@link InMemoryAsyncExecutionStore} lives and dies with its JVM and
 *   its updates do not fail, so it needs no such rule.</li>
 *   <li>Exceptions of the store are answered with 500 (with a correlation id), like exceptions of providers.</li>
 * </ul>
 *
 * <p>The SDK checks the owner binding of {@link #find}'s result itself (endpoint, operation, principal, see
 * {@link AsyncExecution}); handle ids are random UUIDs. A store may be shared by several endpoints: the endpoint
 * binding keeps their handles apart, and the capacity ({@code maxExecutions}) counts their executions together.
 */
public interface AsyncExecutionStore {

    /**
     * Adds a new, unfinished execution, unless the store already keeps {@code maxExecutions} executions (running
     * or finished and not yet expired); the SDK then answers the call with 503 and does not start it.
     *
     * @param execution     the new execution, in state {@code Initiated}
     * @param maxExecutions {@link AsyncOperations#maxOperations()}
     * @return {@code true} if added, {@code false} if the store is full
     */
    boolean add(AsyncExecution execution, int maxExecutions);

    /**
     * The execution of the handle, if the store keeps it and it has not expired.
     */
    Optional<AsyncExecution> find(String handleId);

    /**
     * Replaces the execution with the same handle id by {@code execution}, but only if the stored one exists, has
     * not expired and has not finished; atomically.
     *
     * @return {@code true} if replaced
     */
    boolean update(AsyncExecution execution);

    /**
     * Removes the execution of the handle, if any; used when the executor refused to run an added call.
     */
    void remove(String handleId);
}
