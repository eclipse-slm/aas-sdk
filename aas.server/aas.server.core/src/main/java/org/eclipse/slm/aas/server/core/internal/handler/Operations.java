package org.eclipse.slm.aas.server.core.internal.handler;

import org.eclipse.slm.aas.server.core.http.AasRequest;
import org.eclipse.slm.aas.server.core.http.AasResponse;
import org.eclipse.slm.aas.server.core.internal.routing.Representation;
import org.eclipse.slm.aas.server.core.internal.routing.Route;
import org.eclipse.slm.aas.server.core.provider.RequestContext;

/**
 * {@code POST …/invoke} and {@code …/invoke/$value}: runs {@code OperationProvider.invokeOperation} on the request
 * thread and answers 200 with the normalized result. An exception of the provider is answered like any other (an
 * {@code AasServerException} with its status, anything else with 500).
 *
 * <p><b>Internal:</b> used by the server core; not part of the public API and may change without notice.
 */
public final class Operations {

    private final OperationCalls calls;

    public Operations(OperationCalls calls) {
        this.calls = calls;
    }

    public AasResponse invoke(Route route, AasRequest request, RequestContext ctx) {
        var target = calls.target(route, ctx);
        var operationRequest = calls.read(route, request, target.operation());
        var result = OperationCalls.normalize(target.provider().invokeOperation(target.submodelId(), target.path(),
                target.operation(), operationRequest, ctx));
        return AasResponse.json(200, calls.write(result, route.representation() == Representation.VALUE));
    }
}
