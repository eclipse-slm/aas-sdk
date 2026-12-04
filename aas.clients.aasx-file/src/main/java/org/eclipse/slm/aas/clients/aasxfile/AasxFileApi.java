package org.eclipse.slm.aas.clients.aasxfile;

import feign.Headers;
import feign.Param;
import feign.RequestLine;
import feign.Response;
import feign.form.FormData;
import org.eclipse.digitaltwin.aas4j.v3.model.PackageDescription;
import org.eclipse.slm.aas.clients.core.attachment.Attachment;
import org.eclipse.slm.aas.clients.core.paging.PagedResultDto;

import java.util.List;

/**
 * Raw HTTP binding of {@code /packages} and {@code /packages-async}, created with the multipart encoder. Package ids
 * and the {@code aasId} filter are already Base64URL-encoded; unset parameters ({@code null}) are not sent, a
 * {@code null} form field is left out. Use {@link AasxFileClient}.
 */
interface AasxFileApi {

    @RequestLine("GET /packages?aasId={aasId}&limit={limit}&cursor={cursor}")
    PagedResultDto<PackageDescription> getAllAasxPackageIds(@Param("aasId") String aasId,
                                                            @Param("limit") Integer limit,
                                                            @Param("cursor") String cursor);

    @RequestLine("POST /packages")
    @Headers("Content-Type: multipart/form-data")
    PackageDescription postAasxPackage(@Param("aasIds") List<String> aasIds,
                                       @Param("file") FormData file,
                                       @Param("fileName") String fileName);

    /** Buffered download: the whole package in memory. */
    @RequestLine("GET /packages/{packageId}")
    @Headers("Accept: */*")
    Attachment getAasxByPackageId(@Param("packageId") String packageId);

    /** Streamed download: Feign hands over the open response (any status); see {@code Downloads}. */
    @RequestLine("GET /packages/{packageId}")
    @Headers("Accept: */*")
    Response getAasxByPackageIdStreamed(@Param("packageId") String packageId);

    @RequestLine("PUT /packages/{packageId}")
    @Headers("Content-Type: multipart/form-data")
    void putAasxByPackageId(@Param("packageId") String packageId,
                            @Param("aasIds") List<String> aasIds,
                            @Param("file") FormData file,
                            @Param("fileName") String fileName);

    @RequestLine("DELETE /packages/{packageId}")
    void deleteAasxByPackageId(@Param("packageId") String packageId);

    /** Raw response, because the status code and the {@code Location} header carry the protocol. */
    @RequestLine("POST /packages-async")
    @Headers("Content-Type: multipart/form-data")
    Response postAsyncAasxPackage(@Param("aasIds") List<String> aasIds,
                                  @Param("file") FormData file,
                                  @Param("fileName") String fileName);
}
