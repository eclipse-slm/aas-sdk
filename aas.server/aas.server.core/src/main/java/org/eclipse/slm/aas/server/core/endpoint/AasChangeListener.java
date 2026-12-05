package org.eclipse.slm.aas.server.core.endpoint;

/**
 * Is told about the changes that writes through an {@link AasEndpoint} made, e.g. to update a registry
 * ({@code RegistrySynchronizer.changeListener()} of {@code aas.server.remote}) or to invalidate a cache. Registered
 * on the endpoint ({@link AasEndpoint.Builder#changeListeners}) or on its handler
 * ({@code AasEndpointHandler.of(endpoint, listeners)}).
 *
 * <p><b>When.</b> The handler calls the listeners after the provider call of a write succeeded and before it returns
 * the 2xx response, on the request thread, in registration order, once per {@link AasChangeEvent} (a write may cause
 * several). A write that fails (any 4xx or 5xx answer) causes no event, even if a provider changed something before
 * the failure. Changes that bypass the endpoint (an application writing to its own store) are never reported.
 *
 * <p><b>Contract.</b> A listener must be fast and must not block: anything slow (remote calls) belongs on an
 * executor of its own. An exception it throws is logged and changes nothing: the response stays the same and the
 * other listeners are still called. Implementations must be thread-safe, since concurrent requests call them
 * concurrently.
 */
@FunctionalInterface
public interface AasChangeListener {

    /** Called after a successful write; see the class comment for the contract. */
    void onChange(AasChangeEvent event);
}
