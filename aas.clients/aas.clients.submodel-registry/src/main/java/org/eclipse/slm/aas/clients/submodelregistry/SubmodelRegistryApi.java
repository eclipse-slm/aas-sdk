package org.eclipse.slm.aas.clients.submodelregistry;

import feign.Headers;
import feign.Param;
import feign.RequestLine;
import org.eclipse.digitaltwin.aas4j.v3.model.SubmodelDescriptor;
import org.eclipse.slm.aas.clients.core.paging.PagedResultDto;
import org.eclipse.slm.aas.clients.core.query.AasQuery;
import org.eclipse.slm.aas.clients.core.query.QueryResultDto;

/** Raw HTTP binding; identifiers are already Base64URL-encoded. Use {@link SubmodelRegistryClient}. */
interface SubmodelRegistryApi {

    @RequestLine("GET /submodel-descriptors?limit={limit}&cursor={cursor}")
    PagedResultDto<SubmodelDescriptor> getAllSubmodelDescriptors(@Param("limit") Integer limit,
                                                                @Param("cursor") String cursor);

    @RequestLine("POST /submodel-descriptors")
    @Headers("Content-Type: application/json")
    SubmodelDescriptor postSubmodelDescriptor(SubmodelDescriptor descriptor);

    @RequestLine("GET /submodel-descriptors/{submodelIdentifier}")
    SubmodelDescriptor getSubmodelDescriptorById(@Param("submodelIdentifier") String submodelIdentifier);

    @RequestLine("PUT /submodel-descriptors/{submodelIdentifier}")
    @Headers("Content-Type: application/json")
    void putSubmodelDescriptorById(@Param("submodelIdentifier") String submodelIdentifier,
                                   SubmodelDescriptor descriptor);

    @RequestLine("DELETE /submodel-descriptors/{submodelIdentifier}")
    void deleteSubmodelDescriptorById(@Param("submodelIdentifier") String submodelIdentifier);

    @RequestLine("POST /query/submodel-descriptors?limit={limit}&cursor={cursor}")
    @Headers("Content-Type: application/json")
    QueryResultDto querySubmodelDescriptors(@Param("limit") Integer limit,
                                            @Param("cursor") String cursor,
                                            AasQuery query);
}
