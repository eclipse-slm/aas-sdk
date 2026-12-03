package org.eclipse.slm.aas.clients.discovery;

import feign.Headers;
import feign.Param;
import feign.RequestLine;
import org.eclipse.digitaltwin.aas4j.v3.model.SpecificAssetId;
import org.eclipse.slm.aas.clients.core.paging.PagedResultDto;

import java.util.List;

/**
 * Raw HTTP binding; identifiers and {@code assetIds} are already Base64URL-encoded. {@code assetIds} must be
 * {@code null} rather than empty. Use {@link AasDiscoveryClient}.
 */
interface AasDiscoveryApi {

    @RequestLine("GET /lookup/shells?assetIds={assetIds}&limit={limit}&cursor={cursor}")
    PagedResultDto<String> getAllShellIdsByAssetLink(@Param("assetIds") List<String> assetIds,
                                                    @Param("limit") Integer limit,
                                                    @Param("cursor") String cursor);

    @RequestLine("POST /lookup/shellsByAssetLink?limit={limit}&cursor={cursor}")
    @Headers("Content-Type: application/json")
    PagedResultDto<String> searchAllShellIdsByAssetLink(@Param("limit") Integer limit,
                                                       @Param("cursor") String cursor,
                                                       List<AssetLink> assetLinks);

    @RequestLine("GET /lookup/shells/{aasIdentifier}")
    List<SpecificAssetId> getAllAssetLinksById(@Param("aasIdentifier") String aasIdentifier);

    @RequestLine("POST /lookup/shells/{aasIdentifier}")
    @Headers("Content-Type: application/json")
    List<SpecificAssetId> postAllAssetLinksById(@Param("aasIdentifier") String aasIdentifier,
                                                List<SpecificAssetId> assetLinks);

    @RequestLine("DELETE /lookup/shells/{aasIdentifier}")
    void deleteAllAssetLinksById(@Param("aasIdentifier") String aasIdentifier);
}
