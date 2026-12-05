package org.eclipse.slm.aas.server.core.internal.handler;

import org.eclipse.slm.aas.server.core.endpoint.AsyncExecution;
import org.eclipse.slm.aas.server.core.error.NotFoundException;
import org.eclipse.slm.aas.server.core.http.AasRequest;
import org.eclipse.slm.aas.server.core.http.AasResponse;
import org.eclipse.slm.aas.server.core.internal.routing.Representation;
import org.eclipse.slm.aas.server.core.internal.routing.Route;
import org.eclipse.slm.aas.server.core.provider.RequestContext;

/**
 * The operation calls of the Submodel Service: {@code POST …/invoke[/$value]} runs
 * {@code OperationProvider.invokeOperation} on the request thread and answers 200 with the normalized result (an
 * exception of the provider is answered like any other); {@code POST …/invoke-async[/$value]} starts it on the
 * executor of {@link AsyncExecutions} (state and result in the endpoint's {@code AsyncExecutionStore}) and
 * answers 202 with the {@code Location} of
 * {@code …/operation-status/{handleId}} (503 if the store is full).
 *
 * <p>{@code GET …/operation-status/{handleId}} answers 200 with a {@code BaseOperationResult}
 * ({@code Initiated} or {@code Running}) while the call runs, and 302 with the {@code Location} of
 * {@code …/operation-results/{handleId}} ({@code /$value} if started with {@code $value}) and no body once it has
 * finished, in every version. {@code GET …/operation-results/{handleId}[/$value]} answers 200 with the result in
 * the requested form, while running with the current state and {@code success: false}. An unknown, expired or
 * foreign handle is 404.
 *
 * <p><b>Internal:</b> used by the server core; not part of the public API and may change without notice.
 */
public final class Operations {

    private final OperationCalls calls;
    private final AsyncExecutions executions;

    public Operations(OperationCalls calls, AsyncExecutions executions) {
        this.calls = calls;
        this.executions = executions;
    }

    public AasResponse invoke(Route route, AasRequest request, RequestContext ctx) {
        var target = calls.target(route, ctx);
        var operationRequest = calls.read(route, request, target.operation());
        var result = OperationCalls.normalize(target.provider().invokeOperation(target.submodelId(), target.path(),
                target.operation(), operationRequest, ctx));
        return AasResponse.json(200, calls.write(result, route.representation() == Representation.VALUE));
    }

    public AasResponse invokeAsync(Route route, AasRequest request, RequestContext ctx) {
        var target = calls.target(route, ctx);
        var operationRequest = calls.read(route, request, target.operation());
        var timeout = OperationCalls.timeoutOf(operationRequest);
        var execution = executions.start(target.submodelId(), target.path(),
                route.representation() == Representation.VALUE, timeout, ctx,
                () -> target.provider().invokeOperation(target.submodelId(), target.path(), target.operation(),
                        operationRequest, ctx));
        return AasResponse.builder(202)
                .header("Location", Locations.operationStatusUrl(ctx, request.rawPath(),
                        route.representation() == Representation.VALUE, execution.handleId()))
                .build();
    }

    public AasResponse status(Route route, AasRequest request, RequestContext ctx) {
        var execution = execution(route, ctx);
        if (!execution.isFinished()) {
            return AasResponse.json(200, OperationCalls.writeStatus(execution.state()));
        }
        return AasResponse.builder(302).header("Location", Locations.operationResultUrl(ctx, request.rawPath(),
                execution.handleId(), execution.valueOnly())).build();
    }

    public AasResponse result(Route route, RequestContext ctx) {
        var execution = execution(route, ctx);
        return AasResponse.json(200, calls.write(AsyncExecutions.resultOf(execution),
                route.representation() == Representation.VALUE));
    }

    private AsyncExecution execution(Route route, RequestContext ctx) {
        var target = calls.target(route, ctx);
        return executions.find(route.handleId(), target.submodelId(), target.path(), ctx)
                .orElseThrow(() -> new NotFoundException("No asynchronous execution '" + route.handleId()
                        + "' of operation '" + target.path() + "' in submodel '" + target.submodelId() + "'"));
    }
}
