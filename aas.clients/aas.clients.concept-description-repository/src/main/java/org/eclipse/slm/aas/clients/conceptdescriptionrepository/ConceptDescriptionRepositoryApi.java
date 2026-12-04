package org.eclipse.slm.aas.clients.conceptdescriptionrepository;

import feign.Headers;
import feign.Param;
import feign.RequestLine;
import org.eclipse.digitaltwin.aas4j.v3.model.ConceptDescription;
import org.eclipse.slm.aas.clients.core.paging.PagedResultDto;
import org.eclipse.slm.aas.clients.core.query.AasQuery;
import org.eclipse.slm.aas.clients.core.query.QueryResultDto;

/**
 * Raw HTTP binding of the Concept Description Repository API. Identifiers and references are already
 * Base64URL-encoded; unset query parameters ({@code null}) are not sent. Use
 * {@link ConceptDescriptionRepositoryClient}.
 */
interface ConceptDescriptionRepositoryApi {

    @RequestLine("GET /concept-descriptions?idShort={idShort}&isCaseOf={isCaseOf}"
            + "&dataSpecificationRef={dataSpecificationRef}&limit={limit}&cursor={cursor}")
    PagedResultDto<ConceptDescription> getAllConceptDescriptions(@Param("idShort") String idShort,
                                                                 @Param("isCaseOf") String isCaseOf,
                                                                 @Param("dataSpecificationRef")
                                                                 String dataSpecificationRef,
                                                                 @Param("limit") Integer limit,
                                                                 @Param("cursor") String cursor);

    @RequestLine("POST /concept-descriptions")
    @Headers("Content-Type: application/json")
    ConceptDescription postConceptDescription(ConceptDescription conceptDescription);

    @RequestLine("GET /concept-descriptions/{cdIdentifier}")
    ConceptDescription getConceptDescriptionById(@Param("cdIdentifier") String cdIdentifier);

    @RequestLine("PUT /concept-descriptions/{cdIdentifier}")
    @Headers("Content-Type: application/json")
    void putConceptDescriptionById(@Param("cdIdentifier") String cdIdentifier, ConceptDescription conceptDescription);

    @RequestLine("DELETE /concept-descriptions/{cdIdentifier}")
    void deleteConceptDescriptionById(@Param("cdIdentifier") String cdIdentifier);

    // --- Recent changes (V3.2), query (V3.1+) and signature (V3.2) ----------------------------------

    @RequestLine("GET /concept-descriptions/$recent-changes?createdFrom={createdFrom}&updatedFrom={updatedFrom}"
            + "&limit={limit}&cursor={cursor}")
    PagedResultDto<ConceptDescriptionRecentChange> getAllConceptDescriptionRecentChanges(
            @Param("createdFrom") String createdFrom,
            @Param("updatedFrom") String updatedFrom,
            @Param("limit") Integer limit,
            @Param("cursor") String cursor);

    @RequestLine("POST /query/concept-descriptions?limit={limit}&cursor={cursor}")
    @Headers("Content-Type: application/json")
    QueryResultDto queryConceptDescriptions(@Param("limit") Integer limit, @Param("cursor") String cursor,
                                            AasQuery query);

    @RequestLine("GET /concept-descriptions/{cdIdentifier}/$signed")
    @Headers("Accept: text/plain")
    String getConceptDescriptionByIdSigned(@Param("cdIdentifier") String cdIdentifier);
}
