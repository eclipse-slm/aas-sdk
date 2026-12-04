package org.eclipse.slm.aas.clients.submodelservice;

import feign.Param;
import feign.RequestLine;
import feign.Response;
import org.eclipse.digitaltwin.aas4j.v3.model.OperationRequest;
import org.eclipse.slm.aas.clients.core.operation.OperationRequestValueOnly;

/**
 * Asynchronous invocation; raw responses because status codes and {@code Location} headers carry the protocol.
 * Created with redirects disabled, because 302 from the status endpoint means "finished".
 */
interface SubmodelServiceAsyncApi {

    @RequestLine("POST /submodel-elements/{idShortPath}/invoke-async")
    Response invokeOperationAsync(@Param("idShortPath") String idShortPath, OperationRequest request);

    @RequestLine("POST /submodel-elements/{idShortPath}/invoke-async/$value")
    Response invokeOperationAsyncValueOnly(@Param("idShortPath") String idShortPath,
                                           OperationRequestValueOnly request);

    @RequestLine(value = "GET /submodel-elements/{idShortPath}/operation-status/{handleId}", decodeSlash = false)
    Response getOperationStatus(@Param("idShortPath") String idShortPath,
                                @Param(value = "handleId", encoded = true) String handleId);
}
