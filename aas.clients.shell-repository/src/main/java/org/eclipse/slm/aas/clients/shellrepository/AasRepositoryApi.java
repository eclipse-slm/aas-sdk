package org.eclipse.slm.aas.clients.shellrepository;

import feign.Headers;
import feign.Param;
import feign.RequestLine;
import org.eclipse.digitaltwin.aas4j.v3.model.AssetAdministrationShell;
import org.eclipse.digitaltwin.aas4j.v3.model.Reference;
import org.eclipse.slm.aas.clients.core.paging.PagedResultDto;
import org.eclipse.slm.aas.clients.core.query.AasQuery;
import org.eclipse.slm.aas.clients.core.query.QueryResultDto;

import java.util.List;

/**
 * Raw HTTP binding of the repository's own endpoints (everything below {@code /shells/{id}} that is AAS Service API
 * is served by the bound {@code AasServiceClient}). Identifiers and {@code assetIds} are already Base64URL-encoded;
 * unset query parameters ({@code null}) are not sent. Use {@link AasRepositoryClient}.
 */
interface AasRepositoryApi {

    @RequestLine("GET /shells?assetIds={assetIds}&idShort={idShort}&limit={limit}&cursor={cursor}")
    PagedResultDto<AssetAdministrationShell> getAllAssetAdministrationShells(@Param("assetIds") List<String> assetIds,
                                                                             @Param("idShort") String idShort,
                                                                             @Param("limit") Integer limit,
                                                                             @Param("cursor") String cursor);

    @RequestLine("GET /shells/$reference?assetIds={assetIds}&idShort={idShort}&limit={limit}&cursor={cursor}")
    PagedResultDto<Reference> getAllAssetAdministrationShellsReference(@Param("assetIds") List<String> assetIds,
                                                                       @Param("idShort") String idShort,
                                                                       @Param("limit") Integer limit,
                                                                       @Param("cursor") String cursor);

    @RequestLine("POST /shells")
    @Headers("Content-Type: application/json")
    AssetAdministrationShell postAssetAdministrationShell(AssetAdministrationShell shell);

    @RequestLine("DELETE /shells/{aasIdentifier}")
    void deleteAssetAdministrationShellById(@Param("aasIdentifier") String aasIdentifier);

    @RequestLine("GET /shells/$recent-changes?assetIds={assetIds}&createdFrom={createdFrom}"
            + "&updatedFrom={updatedFrom}&limit={limit}&cursor={cursor}")
    PagedResultDto<ShellRecentChange> getAllAssetAdministrationShellsRecentChanges(
            @Param("assetIds") List<String> assetIds,
            @Param("createdFrom") String createdFrom,
            @Param("updatedFrom") String updatedFrom,
            @Param("limit") Integer limit,
            @Param("cursor") String cursor);

    @RequestLine("POST /query/shells?limit={limit}&cursor={cursor}")
    @Headers("Content-Type: application/json")
    QueryResultDto queryAssetAdministrationShells(@Param("limit") Integer limit, @Param("cursor") String cursor,
                                                  AasQuery query);

    @RequestLine("GET /shells/{aasIdentifier}/$signed")
    @Headers("Accept: text/plain")
    String getAssetAdministrationShellByIdSigned(@Param("aasIdentifier") String aasIdentifier);

    @RequestLine("GET /shells/{aasIdentifier}/$history?date={date}")
    AssetAdministrationShell getAssetAdministrationShellVersionByIdAndDate(
            @Param("aasIdentifier") String aasIdentifier, @Param("date") String date);
}
