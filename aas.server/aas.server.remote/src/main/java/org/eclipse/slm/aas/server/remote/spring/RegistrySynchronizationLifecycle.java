package org.eclipse.slm.aas.server.remote.spring;

import org.eclipse.slm.aas.server.remote.RegistrySynchronizer;
import org.eclipse.slm.aas.server.remote.SyncResult;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.SmartLifecycle;

import java.time.Duration;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.ReentrantLock;

/**
 * Runs registry synchronizers with the application: when the context starts (after the web server), every
 * synchronizer {@linkplain RegistrySynchronizer#synchronize() synchronizes} on a daemon thread
 * ({@code aas-registry-sync}); if a shell fails in a way a retry may cure, all are synchronized again after
 * {@link RegistrySynchronizationProperties#getRetryDelay() retryDelay}, doubled up to {@code maxRetryDelay} until
 * one run is complete (permanent rejections of a registry are logged, not retried); then every {@code syncInterval},
 * if set. Any exception of a run is logged and the run retried, so the schedule never ends silently.
 *
 * <p>When the context stops, the thread is stopped and a running synchronization is waited for (up to
 * {@value #STOP_TIMEOUT_SECONDS} s; it sees the stop between synchronizers), every synchronizer is
 * {@linkplain RegistrySynchronizer#close() closed} (no more updates after writes) and, with
 * {@code unregisterOnShutdown}, every synchronizer {@linkplain RegistrySynchronizer#unregisterAll() unregisters} its
 * shells (before the web server stops) unless a synchronization is still running then (logged). A stopped lifecycle
 * can be started again: it {@linkplain RegistrySynchronizer#reopen() reopens} the synchronizers and starts anew.
 *
 * <p><b>Duration of {@link #stop()}.</b> It blocks the thread that stops the context for up to
 * {@value #STOP_TIMEOUT_SECONDS} s (the running synchronization), then up to 5 s per synchronizer (its
 * {@linkplain RegistrySynchronizer#close() change thread}), and with {@code unregisterOnShutdown} for the registry
 * calls of {@code unregisterAll()}, each bounded by the read timeout of the registry clients. Spring's
 * {@code spring.lifecycle.timeout-per-shutdown-phase} (default 30 s) does not cut this short: the lifecycle stops
 * synchronously (the inherited {@code stop(Runnable)} calls {@code stop()} before signalling completion). With many
 * synchronizers or slow registries, account for it in the platform's shutdown grace period (e.g. Kubernetes'
 * {@code terminationGracePeriodSeconds}).
 */
public final class RegistrySynchronizationLifecycle implements SmartLifecycle {

    static final int STOP_TIMEOUT_SECONDS = 10;

    private static final Logger LOG = LoggerFactory.getLogger(RegistrySynchronizationLifecycle.class);

    private final List<RegistrySynchronizer> synchronizers;
    private final RegistrySynchronizationProperties properties;
    private final ReentrantLock running = new ReentrantLock();
    private ScheduledExecutorService executor;
    private long generation;
    /** The delay of the next retry; written by {@link #start()} and the synchronization thread. */
    private volatile Duration nextRetry;

    /**
     * @throws IllegalArgumentException if {@code retryDelay} or {@code syncInterval} is not positive, or
     *                                  {@code maxRetryDelay} is shorter than {@code retryDelay}
     */
    public RegistrySynchronizationLifecycle(List<RegistrySynchronizer> synchronizers,
                                            RegistrySynchronizationProperties properties) {
        this.synchronizers = List.copyOf(synchronizers);
        this.properties = Objects.requireNonNull(properties, "properties");
        properties.validate();
    }

    @Override
    public synchronized void start() {
        if (executor != null) {
            return;
        }
        synchronizers.forEach(RegistrySynchronizer::reopen);
        executor = Executors.newSingleThreadScheduledExecutor(runnable -> {
            var thread = new Thread(runnable, "aas-registry-sync");
            thread.setDaemon(true);
            return thread;
        });
        generation++;
        nextRetry = properties.getRetryDelay();
        var current = generation;
        executor.execute(() -> synchronizeAll(current));
    }

    private synchronized boolean isCurrent(long run) {
        return executor != null && generation == run;
    }

    private void synchronizeAll(long run) {
        if (!isCurrent(run)) {
            return;
        }
        running.lock();
        try {
            var result = new SyncResult(0, 0);
            for (var synchronizer : synchronizers) {
                if (!isCurrent(run)) {
                    return;
                }
                try {
                    result = result.plus(synchronizer.synchronize());
                } catch (RuntimeException e) {
                    result = result.plus(new SyncResult(0, 1));
                    LOG.warn("Synchronizing {} failed", synchronizer, e);
                }
            }
            if (!result.isComplete()) {
                LOG.warn("Registry synchronization incomplete ({}); retrying in {}", result, nextRetry);
                scheduleRetry(run);
                return;
            }
            if (result.rejected() > 0) {
                LOG.warn("Registry synchronization complete, but the registries rejected {} registrations"
                        + " permanently (see the log above; not retried) ({})", result.rejected(), result);
            } else {
                LOG.info("Registry synchronization complete ({})", result);
            }
            nextRetry = properties.getRetryDelay();
            if (properties.getSyncInterval() != null) {
                schedule(run, properties.getSyncInterval());
            }
        } catch (Throwable t) {
            LOG.error("Registry synchronization failed; retrying in {}", nextRetry, t);
            scheduleRetry(run);
            if (t instanceof Error error && !(t instanceof AssertionError)) {
                throw error;
            }
        } finally {
            running.unlock();
        }
    }

    private synchronized void scheduleRetry(long run) {
        schedule(run, nextRetry);
        var doubled = nextRetry.multipliedBy(2);
        nextRetry = doubled.compareTo(properties.getMaxRetryDelay()) > 0 ? properties.getMaxRetryDelay() : doubled;
    }

    private synchronized void schedule(long run, Duration delay) {
        if (executor != null && generation == run && !executor.isShutdown()) {
            executor.schedule(() -> synchronizeAll(run), delay.toMillis(), TimeUnit.MILLISECONDS);
        }
    }

    @Override
    public void stop() {
        ScheduledExecutorService stopping;
        synchronized (this) {
            stopping = executor;
            executor = null;
            generation++;
        }
        if (stopping == null) {
            return;
        }
        stopping.shutdownNow();
        var joined = false;
        try {
            joined = stopping.awaitTermination(STOP_TIMEOUT_SECONDS, TimeUnit.SECONDS)
                    && running.tryLock(0, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        try {
            if (!joined) {
                LOG.warn("The registry synchronization did not stop within {} s", STOP_TIMEOUT_SECONDS);
            }
            synchronizers.forEach(RegistrySynchronizer::close);
            if (properties.isUnregisterOnShutdown()) {
                if (!joined) {
                    LOG.warn("Not unregistering the shells: a synchronization is still running and could register"
                            + " them again");
                    return;
                }
                for (var synchronizer : synchronizers) {
                    var result = synchronizer.unregisterAll();
                    LOG.info("Unregistered the shells of {} ({})", synchronizer, result);
                }
            }
        } finally {
            if (joined) {
                running.unlock();
            }
        }
    }

    @Override
    public synchronized boolean isRunning() {
        return executor != null;
    }
}
