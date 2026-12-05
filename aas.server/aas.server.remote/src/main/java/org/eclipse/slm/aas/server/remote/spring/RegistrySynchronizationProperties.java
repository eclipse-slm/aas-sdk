package org.eclipse.slm.aas.server.remote.spring;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

/**
 * Settings of the registry synchronization ({@code aas.server.registry.*}) that
 * {@link RegistrySynchronizationAutoConfiguration} runs for every {@code RegistrySynchronizer} bean.
 */
@ConfigurationProperties("aas.server.registry")
public class RegistrySynchronizationProperties {

    /** Whether the synchronizer beans are run at all. */
    private boolean enabled = true;

    /** The delay before the first retry of a synchronization that failed for some shell; doubled on each retry. */
    private Duration retryDelay = Duration.ofSeconds(30);

    /** The longest delay between retries. */
    private Duration maxRetryDelay = Duration.ofMinutes(10);

    /**
     * The interval of the periodic synchronization after the first complete one, which repairs registries that lost
     * their data (e.g. in-memory registries after a restart); none (the default): no periodic synchronization.
     */
    private Duration syncInterval;

    /** Whether the registered shells are unregistered when the application stops. */
    private boolean unregisterOnShutdown;

    /**
     * Whether writes through the endpoints (shells and submodels created, replaced or deleted, submodel references
     * changed) update the registry at once, through the synchronizers' change listeners.
     */
    private boolean syncOnChange = true;

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public Duration getRetryDelay() {
        return retryDelay;
    }

    public void setRetryDelay(Duration retryDelay) {
        this.retryDelay = retryDelay;
    }

    public Duration getMaxRetryDelay() {
        return maxRetryDelay;
    }

    public void setMaxRetryDelay(Duration maxRetryDelay) {
        this.maxRetryDelay = maxRetryDelay;
    }

    public Duration getSyncInterval() {
        return syncInterval;
    }

    public void setSyncInterval(Duration syncInterval) {
        this.syncInterval = syncInterval;
    }

    public boolean isUnregisterOnShutdown() {
        return unregisterOnShutdown;
    }

    public void setUnregisterOnShutdown(boolean unregisterOnShutdown) {
        this.unregisterOnShutdown = unregisterOnShutdown;
    }

    public boolean isSyncOnChange() {
        return syncOnChange;
    }

    public void setSyncOnChange(boolean syncOnChange) {
        this.syncOnChange = syncOnChange;
    }
}
