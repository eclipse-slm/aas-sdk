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

/**
 * Runs registry synchronizers with the application: when the context starts (after the web server), every
 * synchronizer {@linkplain RegistrySynchronizer#synchronize() synchronizes} on a daemon thread
 * ({@code aas-registry-sync}); if a shell fails, all are synchronized again after
 * {@link RegistrySynchronizationProperties#getRetryDelay() retryDelay}, doubled up to {@code maxRetryDelay} until
 * one run is complete; then every {@code syncInterval}, if set. When the context stops, the thread is stopped, every
 * synchronizer is {@linkplain RegistrySynchronizer#close() closed} (no more updates after writes) and, with
 * {@code unregisterOnShutdown}, every synchronizer {@linkplain RegistrySynchronizer#unregisterAll()
 * unregisters} its shells (before the web server stops).
 */
public final class RegistrySynchronizationLifecycle implements SmartLifecycle {

    private static final Logger LOG = LoggerFactory.getLogger(RegistrySynchronizationLifecycle.class);

    private final List<RegistrySynchronizer> synchronizers;
    private final RegistrySynchronizationProperties properties;
    private ScheduledExecutorService executor;
    private Duration nextRetry;

    public RegistrySynchronizationLifecycle(List<RegistrySynchronizer> synchronizers,
                                            RegistrySynchronizationProperties properties) {
        this.synchronizers = List.copyOf(synchronizers);
        this.properties = Objects.requireNonNull(properties, "properties");
    }

    @Override
    public synchronized void start() {
        if (executor != null) {
            return;
        }
        executor = Executors.newSingleThreadScheduledExecutor(runnable -> {
            var thread = new Thread(runnable, "aas-registry-sync");
            thread.setDaemon(true);
            return thread;
        });
        nextRetry = properties.getRetryDelay();
        executor.execute(this::synchronizeAll);
    }

    private void synchronizeAll() {
        var result = new SyncResult(0, 0);
        for (var synchronizer : synchronizers) {
            try {
                result = result.plus(synchronizer.synchronize());
            } catch (RuntimeException e) {
                result = result.plus(new SyncResult(0, 1));
                LOG.warn("Synchronizing {} failed", synchronizer, e);
            }
        }
        if (!result.isComplete()) {
            LOG.warn("Registry synchronization incomplete ({}); retrying in {}", result, nextRetry);
            schedule(nextRetry);
            var doubled = nextRetry.multipliedBy(2);
            nextRetry = doubled.compareTo(properties.getMaxRetryDelay()) > 0 ? properties.getMaxRetryDelay() : doubled;
            return;
        }
        LOG.info("Registry synchronization complete ({})", result);
        nextRetry = properties.getRetryDelay();
        if (properties.getSyncInterval() != null) {
            schedule(properties.getSyncInterval());
        }
    }

    private synchronized void schedule(Duration delay) {
        if (executor != null && !executor.isShutdown()) {
            executor.schedule(this::synchronizeAll, delay.toMillis(), TimeUnit.MILLISECONDS);
        }
    }

    @Override
    public void stop() {
        ScheduledExecutorService running;
        synchronized (this) {
            running = executor;
            executor = null;
        }
        if (running == null) {
            return;
        }
        running.shutdownNow();
        try {
            if (!running.awaitTermination(10, TimeUnit.SECONDS)) {
                LOG.warn("The registry synchronization did not stop within 10 s");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        synchronizers.forEach(RegistrySynchronizer::close);
        if (properties.isUnregisterOnShutdown()) {
            for (var synchronizer : synchronizers) {
                var result = synchronizer.unregisterAll();
                LOG.info("Unregistered the shells of {} ({})", synchronizer, result);
            }
        }
    }

    @Override
    public synchronized boolean isRunning() {
        return executor != null;
    }
}
