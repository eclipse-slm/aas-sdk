package org.eclipse.slm.aas.server.remote;

import org.eclipse.slm.aas.server.core.error.ServiceUnavailableException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Duration;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

/**
 * Bounds how many reads of remote submodels run at once. Each read may hold a body of several megabytes in memory, so
 * the limit bounds the memory a burst of slow or large reads can take. A read that finds all permits taken waits up
 * to the queue timeout and then fails with {@link ServiceUnavailableException} (503); the caller may retry later.
 *
 * <p>The {@link RemoteSubmodelProvider} has one of its own. Other code that reads submodels of other servers
 * creates its own instance (one budget per kind of read), so that a burst of one kind does not use up the permits of
 * the others.
 */
public final class RemoteReadLimiter {

    private static final Logger LOG = LoggerFactory.getLogger(RemoteReadLimiter.class);

    private final Semaphore permits;
    private final Duration queueTimeout;

    /**
     * @param maxConcurrentReads how many reads run at once; 0: unbounded
     * @param queueTimeout       how long a read waits for a permit; {@link Duration#ZERO}: fail at once
     */
    public RemoteReadLimiter(int maxConcurrentReads, Duration queueTimeout) {
        if (maxConcurrentReads < 0) {
            throw new IllegalArgumentException("maxConcurrentReads must not be negative: " + maxConcurrentReads);
        }
        if (queueTimeout == null || queueTimeout.isNegative()) {
            throw new IllegalArgumentException("queueTimeout must not be negative: " + queueTimeout);
        }
        this.permits = maxConcurrentReads > 0 ? new Semaphore(maxConcurrentReads, true) : null;
        this.queueTimeout = queueTimeout;
    }

    /**
     * Runs the read within the limit.
     *
     * @param what what is read, for the messages
     * @throws ServiceUnavailableException if no permit is free in time
     */
    public <T> T run(String what, Supplier<T> read) {
        if (permits == null) {
            return read.get();
        }
        boolean acquired;
        try {
            acquired = permits.tryAcquire(queueTimeout.toMillis(), TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new ServiceUnavailableException("Interrupted while waiting to read " + what);
        }
        if (!acquired) {
            LOG.warn("Too many remote reads at once; refusing to read {}", what);
            throw new ServiceUnavailableException("Too many remote reads at once; try again later");
        }
        try {
            return read.get();
        } finally {
            permits.release();
        }
    }
}
