package org.eclipse.slm.aas.clients.submodelservice;

import feign.Headers;
import feign.Param;
import feign.RequestLine;
import feign.form.FormData;
import org.eclipse.digitaltwin.aas4j.v3.model.OperationRequest;
import org.eclipse.digitaltwin.aas4j.v3.model.OperationResult;
import org.eclipse.digitaltwin.aas4j.v3.model.Reference;
import org.eclipse.digitaltwin.aas4j.v3.model.Submodel;
import org.eclipse.digitaltwin.aas4j.v3.model.SubmodelElement;
import org.eclipse.slm.aas.clients.core.attachment.Attachment;
import org.eclipse.slm.aas.clients.core.operation.OperationRequestValueOnly;
import org.eclipse.slm.aas.clients.core.operation.OperationResultValueOnly;
import org.eclipse.slm.aas.clients.core.paging.PagedResultDto;
import org.eclipse.slm.aas.clients.core.valueonly.ValueOnly;

import java.util.List;

/**
 * Raw HTTP binding of the Submodel Service API, relative to the URL of the submodel itself
 * ({@code {service}/submodel}, {@code {repository}/submodels/{id}} or {@code {shell}/submodels/{id}}). The
 * idShort paths are encoded by Feign ({@code [} and {@code ]} become {@code %5B}/{@code %5D}). Unset query
 * parameters ({@code null}) are not sent. Use {@link SubmodelServiceClient}.
 */
interface SubmodelServiceApi {

    // --- Submodel ---------------------------------------------------------------------------------

    @RequestLine("GET ?level={level}&extent={extent}")
    Submodel getSubmodel(@Param("level") String level, @Param("extent") String extent);

    @RequestLine("PUT")
    void putSubmodel(Submodel submodel);

    @RequestLine("PATCH")
    void patchSubmodel(Submodel submodel);

    @RequestLine("GET /$metadata")
    Submodel getSubmodelMetadata();

    @RequestLine("PATCH /$metadata")
    void patchSubmodelMetadata(Submodel metadata);

    @RequestLine("GET /$value?level={level}&extent={extent}")
    ValueOnly getSubmodelValue(@Param("level") String level, @Param("extent") String extent);

    @RequestLine("PATCH /$value")
    void patchSubmodelValue(ValueOnly value);

    @RequestLine("GET /$reference")
    Reference getSubmodelReference();

    @RequestLine("GET /$path?level={level}")
    List<String> getSubmodelPath(@Param("level") String level);

    // --- All submodel elements --------------------------------------------------------------------

    @RequestLine("GET /submodel-elements?limit={limit}&cursor={cursor}&level={level}&extent={extent}")
    PagedResultDto<SubmodelElement> getAllSubmodelElements(@Param("limit") Integer limit,
                                                           @Param("cursor") String cursor,
                                                           @Param("level") String level,
                                                           @Param("extent") String extent);

    @RequestLine("POST /submodel-elements")
    SubmodelElement postSubmodelElement(SubmodelElement element);

    @RequestLine("GET /submodel-elements/$metadata?limit={limit}&cursor={cursor}")
    PagedResultDto<SubmodelElement> getAllSubmodelElementsMetadata(@Param("limit") Integer limit,
                                                                   @Param("cursor") String cursor);

    @RequestLine("GET /submodel-elements/$value?limit={limit}&cursor={cursor}&level={level}&extent={extent}")
    SubmodelElementsValueResultDto getAllSubmodelElementsValue(@Param("limit") Integer limit,
                                                               @Param("cursor") String cursor,
                                                               @Param("level") String level,
                                                               @Param("extent") String extent);

    @RequestLine("GET /submodel-elements/$reference?limit={limit}&cursor={cursor}")
    PagedResultDto<Reference> getAllSubmodelElementsReference(@Param("limit") Integer limit,
                                                              @Param("cursor") String cursor);

    @RequestLine("GET /submodel-elements/$path?limit={limit}&cursor={cursor}&level={level}")
    PagedResultDto<String> getAllSubmodelElementsPath(@Param("limit") Integer limit,
                                                      @Param("cursor") String cursor,
                                                      @Param("level") String level);

    // --- One submodel element ---------------------------------------------------------------------

    @RequestLine(value = "GET /submodel-elements/{idShortPath}?level={level}&extent={extent}", decodeSlash = false)
    SubmodelElement getSubmodelElement(@Param("idShortPath") String idShortPath,
                                       @Param("level") String level,
                                       @Param("extent") String extent);

    @RequestLine(value = "PUT /submodel-elements/{idShortPath}", decodeSlash = false)
    void putSubmodelElement(@Param("idShortPath") String idShortPath, SubmodelElement element);

    @RequestLine(value = "POST /submodel-elements/{idShortPath}", decodeSlash = false)
    SubmodelElement postSubmodelElement(@Param("idShortPath") String idShortPath, SubmodelElement element);

    @RequestLine(value = "PATCH /submodel-elements/{idShortPath}", decodeSlash = false)
    void patchSubmodelElement(@Param("idShortPath") String idShortPath, SubmodelElement element);

    @RequestLine(value = "DELETE /submodel-elements/{idShortPath}", decodeSlash = false)
    void deleteSubmodelElement(@Param("idShortPath") String idShortPath);

    @RequestLine(value = "GET /submodel-elements/{idShortPath}/$metadata", decodeSlash = false)
    SubmodelElement getSubmodelElementMetadata(@Param("idShortPath") String idShortPath);

    @RequestLine(value = "PATCH /submodel-elements/{idShortPath}/$metadata", decodeSlash = false)
    void patchSubmodelElementMetadata(@Param("idShortPath") String idShortPath, SubmodelElement metadata);

    @RequestLine(value = "GET /submodel-elements/{idShortPath}/$value?level={level}&extent={extent}", decodeSlash = false)
    ValueOnly getSubmodelElementValue(@Param("idShortPath") String idShortPath,
                                      @Param("level") String level,
                                      @Param("extent") String extent);

    @RequestLine(value = "PATCH /submodel-elements/{idShortPath}/$value", decodeSlash = false)
    void patchSubmodelElementValue(@Param("idShortPath") String idShortPath, ValueOnly value);

    @RequestLine(value = "GET /submodel-elements/{idShortPath}/$reference", decodeSlash = false)
    Reference getSubmodelElementReference(@Param("idShortPath") String idShortPath);

    @RequestLine(value = "GET /submodel-elements/{idShortPath}/$path?level={level}", decodeSlash = false)
    List<String> getSubmodelElementPath(@Param("idShortPath") String idShortPath, @Param("level") String level);

    // --- Attachments ------------------------------------------------------------------------------

    @RequestLine(value = "GET /submodel-elements/{idShortPath}/attachment", decodeSlash = false)
    @Headers("Accept: */*")
    Attachment getFile(@Param("idShortPath") String idShortPath);

    @RequestLine(value = "PUT /submodel-elements/{idShortPath}/attachment", decodeSlash = false)
    @Headers("Content-Type: multipart/form-data")
    void putFile(@Param("idShortPath") String idShortPath,
                 @Param("fileName") String fileName,
                 @Param("file") FormData file);

    @RequestLine(value = "DELETE /submodel-elements/{idShortPath}/attachment", decodeSlash = false)
    void deleteFile(@Param("idShortPath") String idShortPath);

    // --- Operations (synchronous and results) -----------------------------------------------------

    @RequestLine(value = "POST /submodel-elements/{idShortPath}/invoke", decodeSlash = false)
    OperationResult invokeOperation(@Param("idShortPath") String idShortPath, OperationRequest request);

    @RequestLine(value = "POST /submodel-elements/{idShortPath}/invoke/$value", decodeSlash = false)
    OperationResultValueOnly invokeOperationValueOnly(@Param("idShortPath") String idShortPath,
                                                      OperationRequestValueOnly request);

    @RequestLine(value = "GET /submodel-elements/{idShortPath}/operation-results/{handleId}", decodeSlash = false)
    OperationResult getOperationResult(@Param("idShortPath") String idShortPath,
                                       @Param(value = "handleId", encoded = true) String handleId);

    @RequestLine(value = "GET /submodel-elements/{idShortPath}/operation-results/{handleId}/$value",
            decodeSlash = false)
    OperationResultValueOnly getOperationResultValueOnly(@Param("idShortPath") String idShortPath,
                                                         @Param(value = "handleId", encoded = true) String handleId);
}
