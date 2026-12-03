package org.eclipse.slm.aas.clients.submodelregistry;

import feign.Headers;
import feign.Param;
import feign.RequestLine;
import feign.Response;
import org.eclipse.digitaltwin.aas4j.v3.model.SubmodelDescriptor;

import java.util.List;

/** Bulk endpoints; raw responses because status codes and Location headers carry the protocol. */
interface SubmodelRegistryBulkApi {

    @RequestLine("POST /bulk/submodel-descriptors")
    @Headers("Content-Type: application/json")
    Response postBulkSubmodelDescriptors(List<SubmodelDescriptor> descriptors);

    @RequestLine("PUT /bulk/submodel-descriptors")
    @Headers("Content-Type: application/json")
    Response putBulkSubmodelDescriptors(List<SubmodelDescriptor> descriptors);

    @RequestLine("DELETE /bulk/submodel-descriptors")
    @Headers("Content-Type: application/json")
    Response deleteBulkSubmodelDescriptors(List<String> submodelIdentifiers);

    @RequestLine(value = "GET /bulk/status/{handleId}", decodeSlash = false)
    Response getBulkAsyncStatus(@Param("handleId") String handleId);

    @RequestLine(value = "GET /bulk/result/{handleId}", decodeSlash = false)
    Response getBulkAsyncResult(@Param("handleId") String handleId);
}
