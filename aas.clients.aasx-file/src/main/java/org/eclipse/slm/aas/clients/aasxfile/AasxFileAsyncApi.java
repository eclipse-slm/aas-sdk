package org.eclipse.slm.aas.clients.aasxfile;

import feign.Param;
import feign.RequestLine;
import feign.Response;
import org.eclipse.slm.aas.clients.core.async.BaseOperationResult;

/**
 * Status and result of asynchronous uploads (V3.2, SSP-002). Created with redirects disabled, because the status
 * endpoint answers 302 when the upload has finished.
 */
interface AasxFileAsyncApi {

    @RequestLine(value = "GET /packages-async/status/{handleId}", decodeSlash = false)
    Response getAasxAsyncStatus(@Param("handleId") String handleId);

    @RequestLine(value = "GET /packages-async/results/{handleId}", decodeSlash = false)
    BaseOperationResult getAasxAsyncResult(@Param("handleId") String handleId);
}
