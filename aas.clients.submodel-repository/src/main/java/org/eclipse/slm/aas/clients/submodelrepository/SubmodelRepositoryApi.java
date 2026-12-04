package org.eclipse.slm.aas.clients.submodelrepository;

import feign.Headers;
import feign.Param;
import feign.RequestLine;
import org.eclipse.digitaltwin.aas4j.v3.model.Reference;
import org.eclipse.digitaltwin.aas4j.v3.model.Submodel;
import org.eclipse.slm.aas.clients.core.paging.PagedResultDto;
import org.eclipse.slm.aas.clients.core.query.AasQuery;
import org.eclipse.slm.aas.clients.core.query.QueryResultDto;

/**
 * Raw HTTP binding of the repository's own endpoints (everything below {@code /submodels/{id}} that is Submodel
 * Service API is served by the bound {@code SubmodelServiceClient}). Identifiers and {@code semanticId} are already
 * Base64URL-encoded; unset query parameters ({@code null}) are not sent. Use {@link SubmodelRepositoryClient}.
 */
interface SubmodelRepositoryApi {

    // --- All submodels ----------------------------------------------------------------------------

    @RequestLine("GET /submodels?semanticId={semanticId}&idShort={idShort}&limit={limit}&cursor={cursor}"
            + "&level={level}&extent={extent}")
    PagedResultDto<Submodel> getAllSubmodels(@Param("semanticId") String semanticId,
                                             @Param("idShort") String idShort,
                                             @Param("limit") Integer limit,
                                             @Param("cursor") String cursor,
                                             @Param("level") String level,
                                             @Param("extent") String extent);

    @RequestLine("GET /submodels/$metadata?semanticId={semanticId}&idShort={idShort}&limit={limit}&cursor={cursor}")
    PagedResultDto<Submodel> getAllSubmodelsMetadata(@Param("semanticId") String semanticId,
                                                     @Param("idShort") String idShort,
                                                     @Param("limit") Integer limit,
                                                     @Param("cursor") String cursor);

    @RequestLine("GET /submodels/$value?semanticId={semanticId}&idShort={idShort}&limit={limit}&cursor={cursor}"
            + "&level={level}&extent={extent}")
    SubmodelsValueResultDto getAllSubmodelsValueOnly(@Param("semanticId") String semanticId,
                                                     @Param("idShort") String idShort,
                                                     @Param("limit") Integer limit,
                                                     @Param("cursor") String cursor,
                                                     @Param("level") String level,
                                                     @Param("extent") String extent);

    @RequestLine("GET /submodels/$reference?semanticId={semanticId}&idShort={idShort}&limit={limit}&cursor={cursor}"
            + "&level={level}")
    PagedResultDto<Reference> getAllSubmodelsReference(@Param("semanticId") String semanticId,
                                                       @Param("idShort") String idShort,
                                                       @Param("limit") Integer limit,
                                                       @Param("cursor") String cursor,
                                                       @Param("level") String level);

    @RequestLine("GET /submodels/$path?semanticId={semanticId}&idShort={idShort}&limit={limit}&cursor={cursor}"
            + "&level={level}")
    PagedResultDto<String> getAllSubmodelsPath(@Param("semanticId") String semanticId,
                                               @Param("idShort") String idShort,
                                               @Param("limit") Integer limit,
                                               @Param("cursor") String cursor,
                                               @Param("level") String level);

    @RequestLine("POST /submodels")
    @Headers("Content-Type: application/json")
    Submodel postSubmodel(Submodel submodel);

    @RequestLine("DELETE /submodels/{submodelIdentifier}")
    void deleteSubmodelById(@Param("submodelIdentifier") String submodelIdentifier);

    // --- Recent changes (V3.2) and query (V3.1+) ----------------------------------------------------

    @RequestLine("GET /submodels/$recent-changes?semanticId={semanticId}&createdFrom={createdFrom}"
            + "&updatedFrom={updatedFrom}&limit={limit}&cursor={cursor}")
    PagedResultDto<SubmodelRecentChange> getAllSubmodelRecentChanges(@Param("semanticId") String semanticId,
                                                                     @Param("createdFrom") String createdFrom,
                                                                     @Param("updatedFrom") String updatedFrom,
                                                                     @Param("limit") Integer limit,
                                                                     @Param("cursor") String cursor);

    @RequestLine("POST /query/submodels?limit={limit}&cursor={cursor}")
    @Headers("Content-Type: application/json")
    QueryResultDto querySubmodels(@Param("limit") Integer limit, @Param("cursor") String cursor, AasQuery query);

    // --- Signature and history (V3.2) ---------------------------------------------------------------

    @RequestLine("GET /submodels/{submodelIdentifier}/$signed")
    @Headers("Accept: text/plain")
    String getSubmodelByIdSigned(@Param("submodelIdentifier") String submodelIdentifier);

    @RequestLine("PUT /submodels/{submodelIdentifier}/$signed")
    @Headers("Content-Type: application/json")
    void putSubmodelByIdSigned(@Param("submodelIdentifier") String submodelIdentifier, Submodel submodel);

    @RequestLine("PATCH /submodels/{submodelIdentifier}/$signed")
    @Headers("Content-Type: application/json")
    void patchSubmodelByIdSigned(@Param("submodelIdentifier") String submodelIdentifier, Submodel submodel);

    @RequestLine("DELETE /submodels/{submodelIdentifier}/$signed")
    void deleteSubmodelByIdSigned(@Param("submodelIdentifier") String submodelIdentifier);

    @RequestLine("GET /submodels/{submodelIdentifier}/$history?date={date}&level={level}&extent={extent}")
    Submodel getSubmodelByIdAndDate(@Param("submodelIdentifier") String submodelIdentifier,
                                    @Param("date") String date,
                                    @Param("level") String level,
                                    @Param("extent") String extent);
}
