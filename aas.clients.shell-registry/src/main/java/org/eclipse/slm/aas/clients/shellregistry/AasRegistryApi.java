package org.eclipse.slm.aas.clients.shellregistry;

import feign.Headers;
import feign.Param;
import feign.RequestLine;
import org.eclipse.digitaltwin.aas4j.v3.model.AssetAdministrationShellDescriptor;
import org.eclipse.digitaltwin.aas4j.v3.model.SubmodelDescriptor;
import org.eclipse.slm.aas.clients.core.paging.PagedResultDto;
import org.eclipse.slm.aas.clients.core.query.AasQuery;
import org.eclipse.slm.aas.clients.core.query.QueryResultDto;

import java.util.List;

/**
 * Raw HTTP binding; identifiers, {@code assetType} and {@code assetIds} are already Base64URL-encoded and
 * {@code assetKind} is in spec spelling. Use {@link AasRegistryClient}.
 */
interface AasRegistryApi {

    // --- Shell descriptors ------------------------------------------------------------------------

    @RequestLine("GET /shell-descriptors?limit={limit}&cursor={cursor}&assetKind={assetKind}&assetType={assetType}")
    PagedResultDto<AssetAdministrationShellDescriptor> getAllShellDescriptors(@Param("limit") Integer limit,
                                                                             @Param("cursor") String cursor,
                                                                             @Param("assetKind") String assetKind,
                                                                             @Param("assetType") String assetType);

    @RequestLine("POST /shell-descriptors")
    @Headers("Content-Type: application/json")
    AssetAdministrationShellDescriptor postShellDescriptor(AssetAdministrationShellDescriptor descriptor);

    @RequestLine("GET /shell-descriptors/{aasIdentifier}")
    AssetAdministrationShellDescriptor getShellDescriptorById(@Param("aasIdentifier") String aasIdentifier);

    @RequestLine("PUT /shell-descriptors/{aasIdentifier}")
    @Headers("Content-Type: application/json")
    void putShellDescriptorById(@Param("aasIdentifier") String aasIdentifier,
                                AssetAdministrationShellDescriptor descriptor);

    @RequestLine("DELETE /shell-descriptors/{aasIdentifier}")
    void deleteShellDescriptorById(@Param("aasIdentifier") String aasIdentifier);

    // --- Submodel descriptors through the shell superpath ----------------------------------------

    @RequestLine("GET /shell-descriptors/{aasIdentifier}/submodel-descriptors?limit={limit}&cursor={cursor}")
    PagedResultDto<SubmodelDescriptor> getAllSubmodelDescriptors(@Param("aasIdentifier") String aasIdentifier,
                                                                @Param("limit") Integer limit,
                                                                @Param("cursor") String cursor);

    @RequestLine("POST /shell-descriptors/{aasIdentifier}/submodel-descriptors")
    @Headers("Content-Type: application/json")
    SubmodelDescriptor postSubmodelDescriptor(@Param("aasIdentifier") String aasIdentifier,
                                              SubmodelDescriptor descriptor);

    @RequestLine("GET /shell-descriptors/{aasIdentifier}/submodel-descriptors/{submodelIdentifier}")
    SubmodelDescriptor getSubmodelDescriptorById(@Param("aasIdentifier") String aasIdentifier,
                                                 @Param("submodelIdentifier") String submodelIdentifier);

    @RequestLine("PUT /shell-descriptors/{aasIdentifier}/submodel-descriptors/{submodelIdentifier}")
    @Headers("Content-Type: application/json")
    void putSubmodelDescriptorById(@Param("aasIdentifier") String aasIdentifier,
                                   @Param("submodelIdentifier") String submodelIdentifier,
                                   SubmodelDescriptor descriptor);

    @RequestLine("DELETE /shell-descriptors/{aasIdentifier}/submodel-descriptors/{submodelIdentifier}")
    void deleteSubmodelDescriptorById(@Param("aasIdentifier") String aasIdentifier,
                                      @Param("submodelIdentifier") String submodelIdentifier);

    // --- Recent changes (V3.2) and query (V3.1+) ---------------------------------------------------

    @RequestLine("GET /shell-descriptors/$recent-changes?assetKind={assetKind}&assetType={assetType}"
            + "&assetIds={assetIds}&createdFrom={createdFrom}&updatedFrom={updatedFrom}&limit={limit}&cursor={cursor}")
    PagedResultDto<AssetAdministrationShellDescriptor> getRecentlyChangedShellDescriptors(
            @Param("assetKind") String assetKind,
            @Param("assetType") String assetType,
            @Param("assetIds") List<String> assetIds,
            @Param("createdFrom") String createdFrom,
            @Param("updatedFrom") String updatedFrom,
            @Param("limit") Integer limit,
            @Param("cursor") String cursor);

    @RequestLine("POST /query/shell-descriptors?limit={limit}&cursor={cursor}")
    @Headers("Content-Type: application/json")
    QueryResultDto queryShellDescriptors(@Param("limit") Integer limit,
                                         @Param("cursor") String cursor,
                                         AasQuery query);
}
