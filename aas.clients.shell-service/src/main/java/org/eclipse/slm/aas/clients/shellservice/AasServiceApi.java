package org.eclipse.slm.aas.clients.shellservice;

import feign.Headers;
import feign.Param;
import feign.RequestLine;
import feign.form.FormData;
import org.eclipse.digitaltwin.aas4j.v3.model.AssetAdministrationShell;
import org.eclipse.digitaltwin.aas4j.v3.model.AssetInformation;
import org.eclipse.digitaltwin.aas4j.v3.model.Reference;
import org.eclipse.slm.aas.clients.core.attachment.Attachment;
import org.eclipse.slm.aas.clients.core.paging.PagedResultDto;

/**
 * Raw HTTP binding of the AAS Service API, relative to the URL of the shell itself ({@code {service}/aas} or
 * {@code {repository}/shells/{id}}). Submodel identifiers are already Base64URL-encoded. Unset query parameters
 * ({@code null}) are not sent. Use {@link AasServiceClient}.
 */
interface AasServiceApi {

    @RequestLine("GET")
    AssetAdministrationShell getAssetAdministrationShell();

    @RequestLine("PUT")
    void putAssetAdministrationShell(AssetAdministrationShell shell);

    @RequestLine("GET /$reference")
    Reference getAssetAdministrationShellReference();

    @RequestLine("GET /asset-information")
    AssetInformation getAssetInformation();

    @RequestLine("PUT /asset-information")
    void putAssetInformation(AssetInformation assetInformation);

    @RequestLine("GET /asset-information/thumbnail")
    @Headers("Accept: */*")
    Attachment getThumbnail();

    @RequestLine("PUT /asset-information/thumbnail")
    @Headers("Content-Type: multipart/form-data")
    void putThumbnail(@Param("fileName") String fileName, @Param("file") FormData file);

    @RequestLine("DELETE /asset-information/thumbnail")
    void deleteThumbnail();

    @RequestLine("GET /submodel-refs?limit={limit}&cursor={cursor}")
    PagedResultDto<Reference> getAllSubmodelReferences(@Param("limit") Integer limit, @Param("cursor") String cursor);

    @RequestLine("POST /submodel-refs")
    Reference postSubmodelReference(Reference reference);

    @RequestLine("DELETE /submodel-refs/{submodelId}")
    void deleteSubmodelReference(@Param("submodelId") String encodedSubmodelId);

    @RequestLine("DELETE /submodels/{submodelId}")
    void deleteSubmodel(@Param("submodelId") String encodedSubmodelId);
}
