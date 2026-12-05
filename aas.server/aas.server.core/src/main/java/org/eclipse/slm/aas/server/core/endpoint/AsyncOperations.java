package org.eclipse.slm.aas.server.core.endpoint;

import java.time.Clock;
import java.time.Duration;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;

/**
 * How an endpoint runs asynchronous operation calls ({@code POST …/invoke-async[/$value]}): the SDK runs
 * {@code OperationProvider.invokeOperation} on {@link #executor()}, answers 202 with a {@code Location} to
 * {@code …/operation-status/{handleId}} and keeps the execution in its {@link #store()} until {@link #resultTtl()}
 * after it finished. By default every endpoint keeps its executions in memory ({@link InMemoryAsyncExecutionStore});
 * they are local to the JVM, so behind a load balancer the status requests must reach the same instance. A shared
 * {@link AsyncExecutionStore} lets every instance answer them; the call itself still runs in the JVM that accepted
 * it.
 *
 * <ul>
 *   <li>{@link #executor()}: runs the calls; default a new virtual thread per call.</li>
 *   <li>{@link #defaultTimeout()}: for requests without {@code clientTimeoutDuration} (V3.1 and later require it;
 *   the SDK accepts its absence in every version); default 1 hour. When the timeout expires the call is
 *   interrupted and ends in {@code Timeout}.</li>
 *   <li>{@link #maxTimeout()}: the largest {@code clientTimeoutDuration} a client may ask for; a larger one is
 *   answered 400; default 24 hours. It bounds how long a call can occupy a thread and a place in the store. Not
 *   less than {@link #defaultTimeout()}.</li>
 *   <li>{@link #resultTtl()}: how long a finished execution can be queried; afterwards status and result answer
 *   404; default 10 minutes.</li>
 *   <li>{@link #maxOperations()}: how many executions (running or finished and not yet expired) the endpoint keeps;
 *   another {@code invoke-async} then answers 503; default 1000.</li>
 *   <li>{@link #clock()}: the clock of the expiry; for tests.</li>
 *   <li>{@link #store()}: where the executions are kept; default a new {@link InMemoryAsyncExecutionStore} per
 *   endpoint.</li>
 * </ul>
 *
 * <p>The timeouts run on one daemon timer thread per endpoint handler, which {@code AasEndpointHandler.close()}
 * stops (the Spring adapter closes its handlers with the application context); a finished call cancels its timeout
 * at once.
 *
 * <p><b>Calls run detached from the request.</b> The executor's thread has none of the request thread's bound
 * context: no Spring {@code SecurityContextHolder}, {@code RequestContextHolder}, MDC or transaction. A provider uses
 * the {@code RequestContext} it is passed (principal, bearer token, path variables) instead. The bearer token is the
 * one of the {@code invoke-async} request and may expire while the call runs; long calls that call other services
 * need their own credentials (e.g. a client credentials grant).
 */
public final class AsyncOperations {

    private final Executor executor;
    private final Duration defaultTimeout;
    private final Duration maxTimeout;
    private final Duration resultTtl;
    private final int maxOperations;
    private final Clock clock;
    private final AsyncExecutionStore store;

    private AsyncOperations(Builder builder) {
        this.executor = builder.executor != null ? builder.executor : Executors.newVirtualThreadPerTaskExecutor();
        this.defaultTimeout = builder.defaultTimeout;
        this.maxTimeout = builder.maxTimeout;
        this.resultTtl = builder.resultTtl;
        this.maxOperations = builder.maxOperations;
        this.clock = builder.clock;
        this.store = builder.store;
    }

    /**
     * The defaults: virtual threads, 1 hour default and 24 hours maximum timeout, 10 minutes result TTL, 1000
     * executions, in memory per endpoint.
     */
    public static AsyncOperations defaults() {
        return builder().build();
    }

    public static Builder builder() {
        return new Builder();
    }

    public Executor executor() {
        return executor;
    }

    public Duration defaultTimeout() {
        return defaultTimeout;
    }

    /** The largest {@code clientTimeoutDuration} of an asynchronous call; a larger one is answered 400. */
    public Duration maxTimeout() {
        return maxTimeout;
    }

    public Duration resultTtl() {
        return resultTtl;
    }

    public int maxOperations() {
        return maxOperations;
    }

    public Clock clock() {
        return clock;
    }

    /**
     * The configured store; empty: every endpoint keeps its executions in its own
     * {@link InMemoryAsyncExecutionStore} with {@link #clock()}.
     */
    public Optional<AsyncExecutionStore> store() {
        return Optional.ofNullable(store);
    }

    @Override
    public String toString() {
        return "AsyncOperations{defaultTimeout=" + defaultTimeout + ", maxTimeout=" + maxTimeout + ", resultTtl=" + resultTtl + ", maxOperations="
                + maxOperations + ", store=" + (store != null ? store : "in memory per endpoint") + "}";
    }

    /** Builder of {@link AsyncOperations}. */
    public static final class Builder {

        private Executor executor;
        private Duration defaultTimeout = Duration.ofHours(1);
        private Duration maxTimeout = Duration.ofHours(24);
        private Duration resultTtl = Duration.ofMinutes(10);
        private int maxOperations = 1000;
        private Clock clock = Clock.systemUTC();
        private AsyncExecutionStore store;

        private Builder() {
        }

        /** The executor of the calls; it must run each task on its own thread (no caller-runs policy). */
        public Builder executor(Executor executor) {
            this.executor = Objects.requireNonNull(executor, "executor");
            return this;
        }

        public Builder defaultTimeout(Duration defaultTimeout) {
            this.defaultTimeout = positive(defaultTimeout, "defaultTimeout");
            return this;
        }

        /**
         * The largest {@code clientTimeoutDuration} a client may ask for; default 24 hours. A larger one is
         * answered 400 and not started.
         */
        public Builder maxTimeout(Duration maxTimeout) {
            this.maxTimeout = positive(maxTimeout, "maxTimeout");
            return this;
        }

        public Builder resultTtl(Duration resultTtl) {
            this.resultTtl = positive(resultTtl, "resultTtl");
            return this;
        }

        public Builder maxOperations(int maxOperations) {
            if (maxOperations < 1) {
                throw new IllegalArgumentException("maxOperations must be at least 1, was " + maxOperations);
            }
            this.maxOperations = maxOperations;
            return this;
        }

        public Builder clock(Clock clock) {
            this.clock = Objects.requireNonNull(clock, "clock");
            return this;
        }

        /**
         * Where the executions are kept, e.g. a store shared by the instances of a service. The store gets
         * {@link #maxOperations} with every new execution and the expiry ({@link #resultTtl}) with every finished
         * one; a store shared by several endpoints counts their executions together. Default: a new
         * {@link InMemoryAsyncExecutionStore} per endpoint.
         */
        public Builder store(AsyncExecutionStore store) {
            this.store = Objects.requireNonNull(store, "store");
            return this;
        }

        /** @throws IllegalArgumentException if {@code defaultTimeout} is larger than {@code maxTimeout} */
        public AsyncOperations build() {
            if (defaultTimeout.compareTo(maxTimeout) > 0) {
                throw new IllegalArgumentException("defaultTimeout (" + defaultTimeout + ") must not exceed maxTimeout ("
                        + maxTimeout + ")");
            }
            return new AsyncOperations(this);
        }

        private static Duration positive(Duration duration, String name) {
            Objects.requireNonNull(duration, name);
            if (duration.isNegative() || duration.isZero()) {
                throw new IllegalArgumentException(name + " must be positive, was " + duration);
            }
            return duration;
        }
    }
}
