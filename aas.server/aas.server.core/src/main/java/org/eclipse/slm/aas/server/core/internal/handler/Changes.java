package org.eclipse.slm.aas.server.core.internal.handler;

import org.eclipse.slm.aas.server.core.endpoint.AasChangeEvent;
import org.eclipse.slm.aas.server.core.endpoint.AasEndpoint;
import org.eclipse.slm.aas.server.core.provider.RequestContext;

import java.util.ArrayList;
import java.util.List;

/**
 * The changes of one write request, recorded by the write handlers after the provider calls succeeded and passed to
 * the listeners by the endpoint handler once the response is a success. Not thread-safe: one per request.
 *
 * <p><b>Internal:</b> used by the server core; not part of the public API and may change without notice.
 */
public final class Changes {

    private final AasEndpoint endpoint;
    private final RequestContext ctx;
    private final List<AasChangeEvent> events = new ArrayList<>();
    private String shellId;

    public Changes(AasEndpoint endpoint, RequestContext ctx) {
        this.endpoint = endpoint;
        this.ctx = ctx;
    }

    /** The shell below which the submodel of this request is written (superpath); added to submodel events. */
    public void belowShell(String shellId) {
        this.shellId = shellId;
    }

    void shell(AasChangeEvent.Type type, String shellId) {
        events.add(AasChangeEvent.builder(type, endpoint, ctx).shellId(shellId).build());
    }

    void submodel(AasChangeEvent.Type type, String submodelId) {
        events.add(AasChangeEvent.builder(type, endpoint, ctx).shellId(shellId).submodelId(submodelId).build());
    }

    void reference(AasChangeEvent.Type type, String shellId, String submodelId) {
        events.add(AasChangeEvent.builder(type, endpoint, ctx).shellId(shellId).submodelId(submodelId).build());
    }

    /** The recorded events in the order of the changes. */
    public List<AasChangeEvent> events() {
        return List.copyOf(events);
    }
}
