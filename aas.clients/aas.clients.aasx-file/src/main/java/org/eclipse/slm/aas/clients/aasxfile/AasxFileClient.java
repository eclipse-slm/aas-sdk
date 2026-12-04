package org.eclipse.slm.aas.clients.aasxfile;

import org.eclipse.slm.aas.core.profile.AasxFileProfile;
import org.eclipse.slm.aas.core.profile.AasxFileOperation;
import feign.form.FormData;
import org.eclipse.digitaltwin.aas4j.v3.model.PackageDescription;
import org.eclipse.slm.aas.clients.core.async.AsyncHandle;
import org.eclipse.slm.aas.clients.core.async.AsyncResponses;
import org.eclipse.slm.aas.clients.core.async.AsyncStatus;
import org.eclipse.slm.aas.clients.core.async.AsyncTimeoutException;
import org.eclipse.slm.aas.core.async.BaseOperationResult;
import org.eclipse.slm.aas.core.attachment.Attachment;
import org.eclipse.slm.aas.core.attachment.AttachmentInfo;
import org.eclipse.slm.aas.clients.core.client.AbstractAasClient;
import org.eclipse.slm.aas.clients.core.client.AbstractAasClientBuilder;
import org.eclipse.slm.aas.clients.core.error.AasClientException;
import org.eclipse.slm.aas.clients.core.error.NotFoundException;
import org.eclipse.slm.aas.clients.core.http.AasClientConfig;
import org.eclipse.slm.aas.clients.core.http.AasFeignClientFactory;
import org.eclipse.slm.aas.clients.core.http.AttachmentCodec;
import org.eclipse.slm.aas.clients.core.http.Downloads;
import org.eclipse.slm.aas.clients.core.http.FeignOptions;
import org.eclipse.slm.aas.core.http.IdEncoder;
import org.eclipse.slm.aas.core.paging.Page;
import org.eclipse.slm.aas.core.paging.PageRequest;
import org.eclipse.slm.aas.core.paging.Pages;
import org.eclipse.slm.aas.clients.core.profile.OperationNotSupportedByProfileException;

import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Supplier;
import java.util.stream.Stream;

import static org.eclipse.slm.aas.core.profile.AasxFileOperation.*;

/**
 * Client for the AAS AASX File Server Service API (V3.0 - V3.2, profiles SSP-001 Full and SSP-002 Async upload).
 *
 * <p>Packages are uploaded as {@code multipart/form-data} with the fields {@code aasIds} (repeated), {@code file} and
 * {@code fileName}; the content is an {@link Attachment}, which needs a file name. Downloads either return the whole
 * package as an {@link Attachment} ({@link #getPackage(String)}, held in memory) or stream it to an
 * {@link OutputStream} or a file ({@link #downloadPackage(String, OutputStream)},
 * {@link #downloadPackage(String, Path)}) without holding it in memory; use the streaming methods for large
 * packages. Uploads are always held in memory, because Feign buffers every request body.
 *
 * <p>Every operation first checks that the active profile supports it and throws
 * {@link OperationNotSupportedByProfileException} without sending a request otherwise. Identifiers passed to this
 * client are raw; Base64URL encoding is done internally. HTTP errors are mapped to subclasses of
 * {@link AasClientException}; a 404 for one package is a {@link PackageNotFoundException}. Instances are
 * thread-safe.
 *
 * <pre>{@code
 * var files = AasxFileClient.builder("http://localhost:8081")
 *         .base64UrlEncodedFormFields() // BaSyx milestone-15
 *         .detectProfile()
 *         .build();
 * var description = files.postPackage(Attachment.of(bytes, null, "motor.aasx"), List.of(shellId));
 * files.downloadPackage(description.getPackageId(), Path.of("motor.aasx"));
 * }</pre>
 */
public class AasxFileClient extends AbstractAasClient {

    /** Content type of the {@code file} part that the spec defines for AASX packages. */
    public static final String AASX_MEDIA_TYPE = "application/asset-administration-shell-package";

    private final AasxFileApi api;
    private final AasxFileAsyncApi asyncApi;
    private final boolean base64UrlEncodedFormFields;

    AasxFileClient(AasClientConfig config, boolean base64UrlEncodedFormFields) {
        super(config, List.of(AasxFileProfile.values()));
        this.api = AasFeignClientFactory.create(AasxFileApi.class, config,
                FeignOptions.defaults().withEncoder(AttachmentCodec.multipartEncoder()));
        // 302 from the status endpoint means "finished", so redirects must not be followed
        this.asyncApi = AasFeignClientFactory.create(AasxFileAsyncApi.class, config,
                FeignOptions.defaults().withFollowRedirects(false));
        this.base64UrlEncodedFormFields = base64UrlEncodedFormFields;
    }

    /**
     * Starts building a client.
     *
     * @param baseUrl base URL of the file server, including an optional path prefix such as
     *                {@code http://host:8081/api/v3.0}; the packages are at {@code {baseUrl}/packages}
     * @return a new builder
     */
    public static Builder builder(String baseUrl) {
        return new Builder(baseUrl);
    }

    /** Whether the {@code aasIds} and {@code fileName} form fields are sent Base64URL-encoded (BaSyx). */
    public boolean base64UrlEncodedFormFields() {
        return base64UrlEncodedFormFields;
    }

    // --- Package descriptions ---------------------------------------------------------------------

    /**
     * Returns one page of package descriptions. Requires SSP-001.
     *
     * @param pageRequest page size and cursor; use {@link PageRequest#unpaged()} for server defaults
     * @return the page, including the cursor of the next page if there is one
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on HTTP errors
     * @throws feign.RetryableException                on transport errors (connection refused, timeouts)
     */
    public Page<PackageDescription> getAllPackages(PageRequest pageRequest) {
        Objects.requireNonNull(pageRequest, "pageRequest");
        require(GET_ALL_AASX_PACKAGE_IDS);
        return api.getAllAasxPackageIds(null, pageRequest.limit(), pageRequest.cursor()).toPage();
    }

    /**
     * Returns one page of the descriptions of the packages that contain the shell {@code aasId}. Requires SSP-001.
     *
     * @param aasId       identifier of the shell (not encoded)
     * @param pageRequest page size and cursor; use {@link PageRequest#unpaged()} for server defaults
     * @return the page, including the cursor of the next page if there is one
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on HTTP errors
     * @throws feign.RetryableException                on transport errors (connection refused, timeouts)
     */
    public Page<PackageDescription> getAllPackages(String aasId, PageRequest pageRequest) {
        var encoded = IdEncoder.encode(checkId(aasId, "aasId"));
        Objects.requireNonNull(pageRequest, "pageRequest");
        require(GET_ALL_AASX_PACKAGE_IDS);
        return api.getAllAasxPackageIds(encoded, pageRequest.limit(), pageRequest.cursor()).toPage();
    }

    /**
     * Lazily streams all package descriptions using the server's default page size. Requires SSP-001.
     *
     * @return the stream of all package descriptions
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      (from the terminal operation) on HTTP errors
     * @throws feign.RetryableException                (from the terminal operation) on transport errors (connection refused, timeouts)
     */
    public Stream<PackageDescription> streamAllPackages() {
        require(GET_ALL_AASX_PACKAGE_IDS);
        return Pages.streamAll(PageRequest.unpaged(), this::getAllPackages);
    }

    /**
     * Lazily streams all package descriptions, fetching {@code pageSize} per request. Requires SSP-001.
     *
     * @param pageSize number of descriptions requested per page
     * @return the stream of all package descriptions
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      (from the terminal operation) on HTTP errors
     * @throws feign.RetryableException                (from the terminal operation) on transport errors (connection refused, timeouts)
     */
    public Stream<PackageDescription> streamAllPackages(int pageSize) {
        require(GET_ALL_AASX_PACKAGE_IDS);
        return Pages.streamAll(PageRequest.of(pageSize), this::getAllPackages);
    }

    /**
     * Lazily streams the descriptions of all packages that contain the shell {@code aasId}, using the server's
     * default page size. Requires SSP-001.
     *
     * @param aasId identifier of the shell (not encoded)
     * @return the stream of matching package descriptions
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      (from the terminal operation) on HTTP errors
     * @throws feign.RetryableException                (from the terminal operation) on transport errors (connection refused, timeouts)
     */
    public Stream<PackageDescription> streamAllPackages(String aasId) {
        checkId(aasId, "aasId");
        require(GET_ALL_AASX_PACKAGE_IDS);
        return Pages.streamAll(PageRequest.unpaged(), page -> getAllPackages(aasId, page));
    }

    /**
     * Lazily streams the descriptions of all packages that contain the shell {@code aasId}, fetching
     * {@code pageSize} per request. Requires SSP-001.
     *
     * @param aasId    identifier of the shell (not encoded)
     * @param pageSize number of descriptions requested per page
     * @return the stream of matching package descriptions
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      (from the terminal operation) on HTTP errors
     * @throws feign.RetryableException                (from the terminal operation) on transport errors (connection refused, timeouts)
     */
    public Stream<PackageDescription> streamAllPackages(String aasId, int pageSize) {
        checkId(aasId, "aasId");
        require(GET_ALL_AASX_PACKAGE_IDS);
        return Pages.streamAll(PageRequest.of(pageSize), page -> getAllPackages(aasId, page));
    }

    // --- Upload -----------------------------------------------------------------------------------

    /**
     * Uploads a new package ({@code POST /packages}). The server assigns the package id. Requires SSP-001.
     *
     * <p>The {@code file} part gets the content type of {@code file}; the generic
     * {@value Attachment#DEFAULT_CONTENT_TYPE} is replaced by {@value #AASX_MEDIA_TYPE}, the type the spec defines.
     *
     * @param file   the package; content, content type and file name (required)
     * @param aasIds identifiers (not encoded) of the shells in the package; may be empty (then the field is not
     *               sent; BaSyx milestone-15 answers 400)
     * @return the description of the new package, with its id
     * @throws IllegalArgumentException                if {@code file} has no file name or an id is blank
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on HTTP errors
     * @throws feign.RetryableException                on transport errors (connection refused, timeouts)
     */
    public PackageDescription postPackage(Attachment file, List<String> aasIds) {
        var upload = upload(file, aasIds);
        require(POST_AASX_PACKAGE);
        return api.postAasxPackage(upload.aasIds(), upload.file(), upload.fileName());
    }

    /**
     * Replaces a package ({@code PUT /packages/{packageId}}). V3.1+ servers may create it if missing; V3.0 servers
     * (and BaSyx milestone-15) answer 404. Requires SSP-001.
     *
     * @param packageId identifier of the package (not encoded)
     * @param file      the new package; content, content type and file name (required)
     * @param aasIds    identifiers (not encoded) of the shells in the package; may be empty
     * @throws IllegalArgumentException                if {@code file} has no file name or an id is blank
     * @throws PackageNotFoundException                on 404
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on other HTTP errors
     * @throws feign.RetryableException                on transport errors (connection refused, timeouts)
     */
    public void putPackage(String packageId, Attachment file, List<String> aasIds) {
        var encoded = IdEncoder.encode(checkId(packageId, "packageId"));
        var upload = upload(file, aasIds);
        require(PUT_AASX_BY_PACKAGE_ID);
        onPackage(packageId, () -> {
            api.putAasxByPackageId(encoded, upload.aasIds(), upload.file(), upload.fileName());
            return null;
        });
    }

    /**
     * Deletes a package. Requires SSP-001.
     *
     * @param packageId identifier of the package (not encoded)
     * @throws PackageNotFoundException                on 404
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on other HTTP errors
     * @throws feign.RetryableException                on transport errors (connection refused, timeouts)
     */
    public void deletePackage(String packageId) {
        var encoded = IdEncoder.encode(checkId(packageId, "packageId"));
        require(DELETE_AASX_BY_PACKAGE_ID);
        onPackage(packageId, () -> {
            api.deleteAasxByPackageId(encoded);
            return null;
        });
    }

    // --- Download ---------------------------------------------------------------------------------

    /**
     * Downloads a package into memory. The file name comes from the {@code X-FileName} header of the spec, else from
     * {@code Content-Disposition} (BaSyx milestone-15 always sends {@code test.aasx}). Use
     * {@link #downloadPackage(String, OutputStream)} or {@link #downloadPackage(String, Path)} for packages that
     * should not be held in memory. Requires SSP-001.
     *
     * @param packageId identifier of the package (not encoded)
     * @return the package with its content type and file name
     * @throws PackageNotFoundException                on 404
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on other HTTP errors
     * @throws feign.RetryableException                on transport errors (connection refused, timeouts)
     */
    public Attachment getPackage(String packageId) {
        var encoded = IdEncoder.encode(checkId(packageId, "packageId"));
        require(GET_AASX_BY_PACKAGE_ID);
        return onPackage(packageId, () -> api.getAasxByPackageId(encoded));
    }

    /**
     * Like {@link #getPackage(String)}, but returns empty on 404. Other errors are thrown.
     *
     * @param packageId identifier of the package (not encoded)
     * @return the package, or empty if the server answered 404
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on HTTP errors other than 404
     * @throws feign.RetryableException                on transport errors (connection refused, timeouts)
     */
    public Optional<Attachment> findPackage(String packageId) {
        try {
            return Optional.of(getPackage(packageId));
        } catch (PackageNotFoundException e) {
            return Optional.empty();
        }
    }

    /**
     * Streams a package to {@code out} without holding it in memory. {@code out} is flushed but not closed. Errors
     * (e.g. 404) are thrown before anything is written. If the transfer fails half way, {@code out} has received
     * part of the package. The HTTP connection is always released; after a failed write the rest of the package
     * is still read (and discarded) first to keep the connection reusable, so a failure early in a large download
     * still costs the time of the whole download. Requires SSP-001.
     *
     * @param packageId identifier of the package (not encoded)
     * @param out       the target stream
     * @return content type, file name (as for {@link #getPackage(String)}) and size
     * @throws PackageNotFoundException                on 404
     * @throws UncheckedIOException                    if the package cannot be read or {@code out} cannot be written
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on other HTTP errors
     * @throws feign.RetryableException                on transport errors (connection refused, timeouts)
     */
    public AttachmentInfo downloadPackage(String packageId, OutputStream out) {
        var encoded = IdEncoder.encode(checkId(packageId, "packageId"));
        Objects.requireNonNull(out, "out");
        require(GET_AASX_BY_PACKAGE_ID);
        return onPackage(packageId, () -> Downloads.writeTo("AasxFileApi#getAasxByPackageId",
                api.getAasxByPackageIdStreamed(encoded), out));
    }

    /**
     * Streams a package into the file {@code target} (created, or replaced if it exists) without holding it in
     * memory. After a successful response the package is written to a temporary {@code .download-*.part} file in
     * the directory of {@code target}, which is then moved to {@code target} (atomically where supported). So an
     * error (e.g. 404), a transfer that fails half way or any other failure leaves an existing {@code target}
     * untouched and only deletes the temporary file. A symbolic link at {@code target} is replaced by a regular
     * file. If the file cannot be written, the rest of the package is still read (and discarded) first to keep the
     * connection reusable. Requires SSP-001.
     *
     * @param packageId identifier of the package (not encoded)
     * @param target    the file to write; its directory must exist and be writable
     * @return content type, file name (as for {@link #getPackage(String)}) and size
     * @throws PackageNotFoundException                on 404
     * @throws UncheckedIOException                    if the package cannot be read or the file cannot be written
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on other HTTP errors
     * @throws feign.RetryableException                on transport errors (connection refused, timeouts)
     */
    public AttachmentInfo downloadPackage(String packageId, Path target) {
        var encoded = IdEncoder.encode(checkId(packageId, "packageId"));
        Objects.requireNonNull(target, "target");
        require(GET_AASX_BY_PACKAGE_ID);
        return onPackage(packageId, () -> Downloads.writeTo("AasxFileApi#getAasxByPackageId",
                api.getAasxByPackageIdStreamed(encoded), target));
    }

    // --- Asynchronous upload (SSP-002, V3.2) ------------------------------------------------------

    /**
     * Starts an asynchronous upload ({@code POST /packages-async}), answered with 202 and a {@code Location} header.
     * Requires SSP-002, V3.2+.
     *
     * @param file   the package; content, content type and file name (required)
     * @param aasIds identifiers (not encoded) of the shells in the package; may be empty
     * @return the handle for {@link #getPackageUploadStatus}, {@link #getPackageUploadResult} and
     *         {@link #awaitPackageUpload}
     * @throws IllegalArgumentException                if {@code file} has no file name or an id is blank
     * @throws IllegalStateException                   if the server answers another 2xx than 202, or no
     *                                                 {@code Location}
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on HTTP errors
     * @throws feign.RetryableException                on transport errors (connection refused, timeouts)
     */
    public AsyncHandle postPackageAsync(Attachment file, List<String> aasIds) {
        var upload = upload(file, aasIds);
        require(POST_ASYNC_AASX_PACKAGE);
        return AsyncResponses.toHandle("AasxFileApi#postAsyncAasxPackage",
                api.postAsyncAasxPackage(upload.aasIds(), upload.file(), upload.fileName()));
    }

    /**
     * Returns the status of an asynchronous upload (redirects are not followed: 302 means finished). Requires
     * SSP-002, V3.2+.
     *
     * @param handle the handle returned by {@link #postPackageAsync}
     * @return running (with the server's intermediate result) or finished
     * @throws NotFoundException                       if the handle is unknown or expired
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on other HTTP errors
     * @throws feign.RetryableException                on transport errors (connection refused, timeouts)
     */
    public AsyncStatus getPackageUploadStatus(AsyncHandle handle) {
        Objects.requireNonNull(handle, "handle");
        require(GET_AASX_ASYNC_STATUS);
        return AsyncResponses.toStatus("AasxFileAsyncApi#getAasxAsyncStatus",
                asyncApi.getAasxAsyncStatus(handle.handleId()));
    }

    /**
     * Returns the result of a finished asynchronous upload. The spec's result is a {@link BaseOperationResult}
     * ({@code success}, {@code executionState}, messages); it does not contain the package id, which callers find
     * with {@link #getAllPackages(String, PageRequest)}. Requires SSP-002, V3.2+.
     *
     * @param handle the handle returned by {@link #postPackageAsync}
     * @return the result
     * @throws NotFoundException                       if the handle is unknown or expired
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on other HTTP errors
     * @throws feign.RetryableException                on transport errors (connection refused, timeouts)
     */
    public BaseOperationResult getPackageUploadResult(AsyncHandle handle) {
        Objects.requireNonNull(handle, "handle");
        require(GET_AASX_ASYNC_RESULT);
        return asyncApi.getAasxAsyncResult(handle.handleId());
    }

    /**
     * Polls the status until the upload has finished, then returns its result. Requires SSP-002, V3.2+; the profile
     * is checked before the first request.
     *
     * @param handle       the handle returned by {@link #postPackageAsync}
     * @param timeout      maximum time to wait
     * @param pollInterval time between status requests
     * @return the result of the finished upload
     * @throws AsyncTimeoutException                   if the upload has not finished within {@code timeout}
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on HTTP errors
     * @throws feign.RetryableException                on transport errors (connection refused, timeouts)
     */
    public BaseOperationResult awaitPackageUpload(AsyncHandle handle, Duration timeout, Duration pollInterval) {
        Objects.requireNonNull(handle, "handle");
        Objects.requireNonNull(timeout, "timeout");
        Objects.requireNonNull(pollInterval, "pollInterval");
        require(GET_AASX_ASYNC_STATUS);
        require(GET_AASX_ASYNC_RESULT);
        return AsyncResponses.await(() -> getPackageUploadStatus(handle), () -> getPackageUploadResult(handle),
                timeout, pollInterval);
    }

    // --- Helpers ----------------------------------------------------------------------------------

    /** The form fields of an upload. */
    private record Upload(List<String> aasIds, FormData file, String fileName) {
    }

    private Upload upload(Attachment file, List<String> aasIds) {
        Objects.requireNonNull(file, "file");
        Objects.requireNonNull(aasIds, "aasIds");
        var fileName = AttachmentCodec.requireFileName(file);
        aasIds.forEach(id -> checkId(id, "aasIds"));
        var contentType = Attachment.DEFAULT_CONTENT_TYPE.equals(file.contentType())
                ? AASX_MEDIA_TYPE : file.contentType();
        var part = new FormData(contentType, fileName, file.content());
        if (base64UrlEncodedFormFields) {
            return new Upload(aasIds.isEmpty() ? null : aasIds.stream().map(IdEncoder::encode).toList(), part,
                    IdEncoder.encode(fileName));
        }
        return new Upload(aasIds.isEmpty() ? null : List.copyOf(aasIds), part, fileName);
    }

    private static String checkId(String id, String name) {
        Objects.requireNonNull(id, name);
        if (id.isBlank()) {
            throw new IllegalArgumentException(name + " must not be blank");
        }
        return id;
    }

    private static <T> T onPackage(String packageId, Supplier<T> call) {
        try {
            return call.get();
        } catch (PackageNotFoundException e) {
            throw e;
        } catch (NotFoundException e) {
            throw new PackageNotFoundException(packageId, e);
        }
    }

    // --- Builder ----------------------------------------------------------------------------------

    /**
     * Builder for {@link AasxFileClient}. Configure the profile, API version, authentication and HTTP options
     * through the inherited methods, then call {@link #build()}.
     */
    public static final class Builder extends AbstractAasClientBuilder<AasxFileProfile, Builder, AasxFileClient> {

        private boolean base64UrlEncodedFormFields;

        private Builder(String baseUrl) {
            super(baseUrl);
        }

        @Override
        protected Builder self() {
            return this;
        }

        /**
         * Sends the {@code aasIds} and {@code fileName} form fields of uploads Base64URL-encoded. The spec defines
         * them as plain strings (the default); BaSyx milestone-15 decodes them and answers 400 to plain values.
         *
         * @return this builder
         */
        public Builder base64UrlEncodedFormFields() {
            this.base64UrlEncodedFormFields = true;
            return this;
        }

        /** Creates the client; with {@code detectProfile()} configured, this queries {@code /description}. */
        @Override
        public AasxFileClient build() {
            return new AasxFileClient(config(), base64UrlEncodedFormFields);
        }
    }
}
