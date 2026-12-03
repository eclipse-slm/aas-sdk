package org.eclipse.slm.aas.clients.shellregistry;

import feign.Headers;
import feign.Param;
import feign.RequestLine;
import feign.Response;
import org.eclipse.digitaltwin.aas4j.v3.model.AssetAdministrationShellDescriptor;

import java.util.List;

/** Bulk endpoints; raw responses because status codes and Location headers carry the protocol. */
interface AasRegistryBulkApi {

    @RequestLine("POST /bulk/shell-descriptors")
    @Headers("Content-Type: application/json")
    Response postBulkShellDescriptors(List<AssetAdministrationShellDescriptor> descriptors);

    @RequestLine("PUT /bulk/shell-descriptors")
    @Headers("Content-Type: application/json")
    Response putBulkShellDescriptors(List<AssetAdministrationShellDescriptor> descriptors);

    @RequestLine("DELETE /bulk/shell-descriptors")
    @Headers("Content-Type: application/json")
    Response deleteBulkShellDescriptors(List<String> aasIdentifiers);

    @RequestLine(value = "GET /bulk/status/{handleId}", decodeSlash = false)
    Response getBulkAsyncStatus(@Param("handleId") String handleId);

    @RequestLine(value = "GET /bulk/result/{handleId}", decodeSlash = false)
    Response getBulkAsyncResult(@Param("handleId") String handleId);
}
