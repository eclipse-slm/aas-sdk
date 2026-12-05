package org.eclipse.slm.aas.server.remote.spring;

import org.eclipse.slm.aas.server.core.endpoint.AasChangeEvent;
import org.eclipse.slm.aas.server.core.endpoint.AasChangeListener;
import org.eclipse.slm.aas.server.remote.RegistrySynchronizer;

import java.util.List;

/**
 * The {@link AasChangeListener} bean of {@link RegistrySynchronizationAutoConfiguration}: passes every change to the
 * {@link RegistrySynchronizer#changeListener() change listener} of every synchronizer, each of which acts only on the
 * changes of its own endpoint. The Spring adapter ({@code aas.server.spring}) gives every {@code AasChangeListener}
 * bean to the handlers of the endpoints it serves, so writes through an endpoint update the registry of its
 * synchronizer. Never throws.
 */
public final class RegistrySynchronizationChangeListener implements AasChangeListener {

    private final List<AasChangeListener> listeners;

    public RegistrySynchronizationChangeListener(List<RegistrySynchronizer> synchronizers) {
        this.listeners = synchronizers.stream().map(RegistrySynchronizer::changeListener).toList();
    }

    @Override
    public void onChange(AasChangeEvent event) {
        listeners.forEach(listener -> listener.onChange(event));
    }

    @Override
    public String toString() {
        return "RegistrySynchronizationChangeListener" + listeners;
    }
}
