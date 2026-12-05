package org.eclipse.slm.aas.server.core.provider;

import org.eclipse.digitaltwin.aas4j.v3.model.Operation;
import org.eclipse.digitaltwin.aas4j.v3.model.OperationRequest;
import org.eclipse.digitaltwin.aas4j.v3.model.OperationResult;

/**
 * The operation capability of a {@link SubmodelProvider}: {@code POST …/invoke} and {@code …/invoke/$value}, and the
 * asynchronous variants {@code …/invoke-async[/$value]} with {@code …/operation-status/{handleId}} and
 * {@code …/operation-results/{handleId}[/$value]}, which the SDK provides itself by running
 * {@link #invokeOperation} on an executor (see {@code AasEndpoint.Builder.asyncOperations}). Without it, these
 * requests answer 501 for the provider's submodels.
 *
 * <p><b>Asynchronous calls run detached from the request</b> on the executor of {@code AsyncOperations}: thread-bound
 * context of the request thread (Spring's {@code SecurityContextHolder} and {@code RequestContextHolder}, MDC
 * entries, transactions) is not there. Use the {@link RequestContext} passed to {@link #invokeOperation} (principal,
 * bearer token, path variables). Its bearer token is the one of the {@code invoke-async} request and may expire
 * before a long call ends; such calls need their own credentials for downstream services.
 *
 * <p>Before the call the SDK has checked that the element exists (404) and is an {@code Operation} (405), and has
 * read the request: for {@code $value} it turns the ValueOnly arguments into {@code OperationVariable}s with the
 * operation's own variables as the template, so the provider always gets the full form.
 */
public interface OperationProvider extends SubmodelProvider {

    /**
     * Runs the operation synchronously. For a synchronous request it runs on the request thread; the
     * {@code clientTimeoutDuration} of the request is the client's wish and not enforced by the SDK there. For an
     * asynchronous request it runs on the SDK's executor and is interrupted when the timeout (the request's
     * {@code clientTimeoutDuration} or the configured default) expires; the operation then ends in
     * {@code Timeout}.
     *
     * <p>The result's {@code outputArguments} and {@code inoutputArguments} are written as they are (for
     * {@code $value} as ValueOnly). Its {@code executionState} is used if it is final ({@code Completed},
     * {@code Failed}, {@code Canceled}, {@code Timeout}); anything else (including none) becomes {@code Completed}.
     * An {@code AasServerException} is answered with its status for a synchronous call and turns an asynchronous one
     * into {@code Failed} with its message; any other exception into a 500 (synchronous) or {@code Failed} with a
     * correlation id (asynchronous).
     *
     * @param submodelId the submodel id
     * @param path       the idShort path of the operation
     * @param operation  the operation element as {@link #getSubmodelElement} returned it
     * @param request    the input and in-output arguments and the client's timeout
     * @return the result, never {@code null}
     */
    OperationResult invokeOperation(String submodelId, IdShortPath path, Operation operation,
                                    OperationRequest request, RequestContext ctx);
}
