package org.eclipse.slm.aas.server.core.endpoint;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.List;
import java.util.Objects;

/**
 * Reports changes that an application made without a write through an endpoint, for example to its own store that a
 * provider serves from. The listeners are the same as for a write through the endpoint: first the endpoint's own
 * ({@link AasEndpoint#changeListeners()}), then the additional ones given here (in Spring: every
 * {@link AasChangeListener} bean, as for the endpoints' handlers). The contract of {@link AasChangeListener} holds:
 * called on the caller's thread, in order, a failing listener is logged and the others are still called.
 *
 * <p>Typical use: after a transaction that changed what a provider serves,
 * {@code publisher.publish(AasChangeEvent.builder(SUBMODEL_UPDATED, endpoint, RequestContext.of(endpoint.apiVersion()))
 * .submodelId(id).submodel(submodel).build())}.
 */
public final class AasChangePublisher {

    private static final Logger LOG = LoggerFactory.getLogger(AasChangePublisher.class);

    private final List<AasChangeListener> additionalListeners;

    /** A publisher that calls only the endpoints' own listeners. */
    public AasChangePublisher() {
        this(List.of());
    }

    /** A publisher that also calls {@code additionalListeners}, after the endpoint's own. */
    public AasChangePublisher(List<? extends AasChangeListener> additionalListeners) {
        Objects.requireNonNull(additionalListeners, "additionalListeners");
        this.additionalListeners = additionalListeners.stream()
                .map(l -> (AasChangeListener) Objects.requireNonNull(l, "listener")).toList();
    }

    /** Calls the listeners for the event. Never throws because of a listener. */
    public void publish(AasChangeEvent event) {
        Objects.requireNonNull(event, "event");
        for (var listener : event.endpoint().changeListeners()) {
            call(listener, event);
        }
        for (var listener : additionalListeners) {
            call(listener, event);
        }
    }

    private static void call(AasChangeListener listener, AasChangeEvent event) {
        try {
            listener.onChange(event);
        } catch (Exception e) {
            LOG.warn("The change listener {} failed for {}", listener, event, e);
        }
    }
}
