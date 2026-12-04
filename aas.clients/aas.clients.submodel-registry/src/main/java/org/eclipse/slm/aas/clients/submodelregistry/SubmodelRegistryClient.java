package org.eclipse.slm.aas.clients.submodelregistry;

import org.eclipse.slm.aas.core.profile.SubmodelRegistryProfile;
import org.eclipse.slm.aas.core.profile.SubmodelRegistryOperation;
import org.eclipse.digitaltwin.aas4j.v3.model.SubmodelDescriptor;
import org.eclipse.slm.aas.clients.core.async.AsyncHandle;
import org.eclipse.slm.aas.clients.core.async.AsyncResponses;
import org.eclipse.slm.aas.clients.core.async.AsyncStatus;
import org.eclipse.slm.aas.clients.core.async.AsyncTimeoutException;
import org.eclipse.slm.aas.clients.core.async.BulkResult;
import org.eclipse.slm.aas.clients.core.client.AbstractAasClient;
import org.eclipse.slm.aas.clients.core.client.AbstractAasClientBuilder;
import org.eclipse.slm.aas.clients.core.error.AasClientException;
import org.eclipse.slm.aas.clients.core.error.ConflictException;
import org.eclipse.slm.aas.clients.core.error.NotFoundException;
import org.eclipse.slm.aas.clients.core.http.AasClientConfig;
import org.eclipse.slm.aas.clients.core.http.AasFeignClientFactory;
import org.eclipse.slm.aas.clients.core.http.FeignOptions;
import org.eclipse.slm.aas.core.http.IdEncoder;
import org.eclipse.slm.aas.core.paging.Page;
import org.eclipse.slm.aas.core.paging.PageRequest;
import org.eclipse.slm.aas.core.paging.Pages;
import org.eclipse.slm.aas.core.query.AasQuery;
import org.eclipse.slm.aas.core.query.QueryPage;
import org.eclipse.slm.aas.clients.core.profile.OperationNotSupportedByProfileException;

import java.time.Duration;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Stream;

import static org.eclipse.slm.aas.core.profile.SubmodelRegistryOperation.*;

/**
 * Client for the AAS Submodel Registry Service API (V3.0 - V3.2, profiles SSP-001 to SSP-004).
 *
 * <p>Instances are created with {@link #builder(String)}. Every operation first checks that the active
 * profile supports it and throws {@link OperationNotSupportedByProfileException} without sending a
 * request otherwise. Identifiers passed to this client are raw; Base64URL encoding is done internally.
 * HTTP errors are mapped to subclasses of {@link AasClientException}. Instances are thread-safe.
 *
 * <pre>{@code
 * var client = SubmodelRegistryClient.builder("http://localhost:8083")
 *         .detectProfile()
 *         .build();
 * }</pre>
 */
public class SubmodelRegistryClient extends AbstractAasClient {

    private final SubmodelRegistryApi api;
    private final SubmodelRegistryBulkApi bulkApi;

    SubmodelRegistryClient(AasClientConfig config) {
        super(config, List.of(SubmodelRegistryProfile.values()));
        this.api = AasFeignClientFactory.create(SubmodelRegistryApi.class, config);
        // 302 from the bulk status endpoint means "finished", so redirects must not be followed
        this.bulkApi = AasFeignClientFactory.create(SubmodelRegistryBulkApi.class, config,
                FeignOptions.defaults().withFollowRedirects(false));
    }

    /**
     * Starts building a client.
     *
     * @param baseUrl base URL of the registry, including an optional path prefix such as
     *                {@code http://host:8083/api/v3.0}
     * @return a new builder
     */
    public static Builder builder(String baseUrl) {
        return new Builder(baseUrl);
    }

    // --- Read ---------------------------------------------------------------------------------

    /**
     * Returns one page of submodel descriptors. Requires SSP-001 or SSP-002 (V3.0+).
     *
     * @param pageRequest page size and cursor; use {@link PageRequest#unpaged()} for server defaults
     * @return the page, including the cursor of the next page if there is one
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on HTTP errors
     * @throws feign.RetryableException                on transport errors (connection refused, timeouts)
     */
    public Page<SubmodelDescriptor> getAllSubmodelDescriptors(PageRequest pageRequest) {
        Objects.requireNonNull(pageRequest, "pageRequest");
        require(GET_ALL_SUBMODEL_DESCRIPTORS);
        return api.getAllSubmodelDescriptors(pageRequest.limit(), pageRequest.cursor()).toPage();
    }

    /**
     * Lazily streams all descriptors using the server's default page size. Pages are fetched while the
     * stream is consumed. Requires SSP-001 or SSP-002 (V3.0+).
     *
     * @return the stream of all descriptors
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      (from the terminal operation) on HTTP errors
     * @throws feign.RetryableException                (from the terminal operation) on transport errors (connection refused, timeouts)
     */
    public Stream<SubmodelDescriptor> streamAllSubmodelDescriptors() {
        require(GET_ALL_SUBMODEL_DESCRIPTORS);
        return Pages.streamAll(PageRequest.unpaged(), this::getAllSubmodelDescriptors);
    }

    /**
     * Lazily streams all descriptors, fetching {@code pageSize} per request. Pages are fetched while the
     * stream is consumed. Requires SSP-001 or SSP-002 (V3.0+).
     *
     * @param pageSize number of descriptors requested per page
     * @return the stream of all descriptors
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      (from the terminal operation) on HTTP errors
     * @throws feign.RetryableException                (from the terminal operation) on transport errors (connection refused, timeouts)
     */
    public Stream<SubmodelDescriptor> streamAllSubmodelDescriptors(int pageSize) {
        require(GET_ALL_SUBMODEL_DESCRIPTORS);
        return Pages.streamAll(PageRequest.of(pageSize), this::getAllSubmodelDescriptors);
    }

    /**
     * Returns the descriptor of a submodel. Requires SSP-001 or SSP-002 (V3.0+).
     *
     * @param submodelId raw (not encoded) id of the submodel
     * @return the descriptor
     * @throws SubmodelDescriptorNotFoundException     if the registry has no descriptor with this id
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on other HTTP errors
     * @throws feign.RetryableException                on transport errors (connection refused, timeouts)
     */
    public SubmodelDescriptor getSubmodelDescriptor(String submodelId) {
        Objects.requireNonNull(submodelId, "submodelId");
        require(GET_SUBMODEL_DESCRIPTOR_BY_ID);
        try {
            return api.getSubmodelDescriptorById(IdEncoder.encode(submodelId));
        } catch (NotFoundException e) {
            throw new SubmodelDescriptorNotFoundException(submodelId, e);
        }
    }

    /**
     * Like {@link #getSubmodelDescriptor(String)}, but returns empty on 404. Other errors are thrown.
     * Note that a 404 caused by a misconfigured base URL also yields empty. Requires SSP-001 or SSP-002
     * (V3.0+).
     *
     * @param submodelId raw (not encoded) id of the submodel
     * @return the descriptor, or empty if the registry answered 404
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on HTTP errors other than 404
     * @throws feign.RetryableException                on transport errors (connection refused, timeouts)
     */
    public Optional<SubmodelDescriptor> findSubmodelDescriptor(String submodelId) {
        Objects.requireNonNull(submodelId, "submodelId");
        try {
            return Optional.of(getSubmodelDescriptor(submodelId));
        } catch (SubmodelDescriptorNotFoundException e) {
            return Optional.empty();
        }
    }

    // --- Write --------------------------------------------------------------------------------

    /**
     * Creates a descriptor. Requires SSP-001 (V3.0+); read-only SSP-002 does not allow it.
     *
     * @param descriptor the descriptor to create
     * @return the descriptor as represented by the server
     * @throws ConflictException                       if a descriptor with this id already exists
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on other HTTP errors
     * @throws feign.RetryableException                on transport errors (connection refused, timeouts)
     */
    public SubmodelDescriptor postSubmodelDescriptor(SubmodelDescriptor descriptor) {
        Objects.requireNonNull(descriptor, "descriptor");
        require(POST_SUBMODEL_DESCRIPTOR);
        return api.postSubmodelDescriptor(descriptor);
    }

    /**
     * Replaces the descriptor with the id of {@code descriptor}. V3.1+ servers create it if missing;
     * V3.0 servers answer 404. Requires SSP-001 (V3.0+); read-only SSP-002 does not allow it.
     *
     * @param descriptor the new descriptor; its id selects the descriptor to replace
     * @throws SubmodelDescriptorNotFoundException     on 404
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on other HTTP errors
     * @throws feign.RetryableException                on transport errors (connection refused, timeouts)
     */
    public void putSubmodelDescriptor(SubmodelDescriptor descriptor) {
        Objects.requireNonNull(descriptor, "descriptor");
        Objects.requireNonNull(descriptor.getId(), "descriptor.id");
        require(PUT_SUBMODEL_DESCRIPTOR_BY_ID);
        try {
            api.putSubmodelDescriptorById(IdEncoder.encode(descriptor.getId()), descriptor);
        } catch (NotFoundException e) {
            throw new SubmodelDescriptorNotFoundException(descriptor.getId(), e);
        }
    }

    /**
     * Creates the descriptor with POST, or replaces it with PUT if it already exists (409). Works with
     * V3.0 servers. Requires SSP-001 (V3.0+); read-only SSP-002 does not allow it.
     *
     * <p>The two paths return different things: after a successful POST the result is the server's
     * representation of the descriptor; after the PUT fallback it is the given {@code descriptor}
     * itself, because PUT answers 204 without a body.
     *
     * @param descriptor the descriptor to create or replace
     * @return the server's representation (POST path) or {@code descriptor} (PUT path)
     * @throws SubmodelDescriptorNotFoundException     if the PUT fallback answers 404, e.g. because the
     *                                                 descriptor was deleted concurrently
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on other HTTP errors
     * @throws feign.RetryableException                on transport errors (connection refused, timeouts)
     */
    public SubmodelDescriptor upsertSubmodelDescriptor(SubmodelDescriptor descriptor) {
        Objects.requireNonNull(descriptor, "descriptor");
        Objects.requireNonNull(descriptor.getId(), "descriptor.id");
        require(POST_SUBMODEL_DESCRIPTOR);
        require(PUT_SUBMODEL_DESCRIPTOR_BY_ID);
        try {
            return api.postSubmodelDescriptor(descriptor);
        } catch (ConflictException e) {
            putSubmodelDescriptor(descriptor);
            return descriptor;
        }
    }

    /**
     * Deletes a descriptor. Requires SSP-001 (V3.0+); read-only SSP-002 does not allow it.
     *
     * @param submodelId raw (not encoded) id of the submodel
     * @throws SubmodelDescriptorNotFoundException     on 404
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on other HTTP errors
     * @throws feign.RetryableException                on transport errors (connection refused, timeouts)
     */
    public void deleteSubmodelDescriptor(String submodelId) {
        Objects.requireNonNull(submodelId, "submodelId");
        require(DELETE_SUBMODEL_DESCRIPTOR_BY_ID);
        try {
            api.deleteSubmodelDescriptorById(IdEncoder.encode(submodelId));
        } catch (NotFoundException e) {
            throw new SubmodelDescriptorNotFoundException(submodelId, e);
        }
    }

    // --- Query (SSP-004, V3.1+) -----------------------------------------------------------------

    /**
     * Queries descriptors with an AAS query. Requires SSP-004, V3.1+.
     *
     * @param query       the query to run
     * @param pageRequest page size and cursor; use {@link PageRequest#unpaged()} for server defaults
     * @return one page of results, which may contain descriptors or only identifiers
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on HTTP errors
     * @throws feign.RetryableException                on transport errors (connection refused, timeouts)
     */
    public QueryPage<SubmodelDescriptor> querySubmodelDescriptors(AasQuery query, PageRequest pageRequest) {
        Objects.requireNonNull(query, "query");
        Objects.requireNonNull(pageRequest, "pageRequest");
        require(QUERY_SUBMODEL_DESCRIPTORS);
        return api.querySubmodelDescriptors(pageRequest.limit(), pageRequest.cursor(), query)
                .toQueryPage(SubmodelDescriptor.class);
    }

    // --- Bulk (SSP-003, V3.1+) ------------------------------------------------------------------

    /**
     * Starts creating several descriptors asynchronously. Returns after the server's 202 response, before
     * the work is done; track it with {@link #getBulkStatus} or {@link #awaitBulkResult}.
     * Requires SSP-003, V3.1+.
     *
     * @param descriptors the descriptors to create
     * @return the handle of the asynchronous operation
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws IllegalStateException                   if the server answers 2xx other than 202 or sends no
     *                                                 {@code Location}
     * @throws AasClientException                      on HTTP errors
     * @throws feign.RetryableException                on transport errors (connection refused, timeouts)
     */
    public AsyncHandle postSubmodelDescriptorsBulk(List<SubmodelDescriptor> descriptors) {
        Objects.requireNonNull(descriptors, "descriptors");
        require(POST_BULK_SUBMODEL_DESCRIPTORS);
        return AsyncResponses.toHandle("SubmodelRegistry#postBulk",
                bulkApi.postBulkSubmodelDescriptors(descriptors));
    }

    /**
     * Starts replacing (or creating) several descriptors asynchronously. Returns after the server's 202
     * response, before the work is done; track it with {@link #getBulkStatus} or
     * {@link #awaitBulkResult}. Requires SSP-003, V3.1+.
     *
     * @param descriptors the descriptors to put
     * @return the handle of the asynchronous operation
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws IllegalStateException                   if the server answers 2xx other than 202 or sends no
     *                                                 {@code Location}
     * @throws AasClientException                      on HTTP errors
     * @throws feign.RetryableException                on transport errors (connection refused, timeouts)
     */
    public AsyncHandle putSubmodelDescriptorsBulk(List<SubmodelDescriptor> descriptors) {
        Objects.requireNonNull(descriptors, "descriptors");
        require(PUT_BULK_SUBMODEL_DESCRIPTORS);
        return AsyncResponses.toHandle("SubmodelRegistry#putBulk",
                bulkApi.putBulkSubmodelDescriptors(descriptors));
    }

    /**
     * Starts deleting several descriptors asynchronously. Returns after the server's 202 response, before
     * the work is done; track it with {@link #getBulkStatus} or {@link #awaitBulkResult}.
     * Requires SSP-003, V3.1+.
     *
     * @param submodelIds raw (not encoded) identifiers of the submodels
     * @return the handle of the asynchronous operation
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws IllegalStateException                   if the server answers 2xx other than 202 or sends no
     *                                                 {@code Location}
     * @throws AasClientException                      on HTTP errors
     * @throws feign.RetryableException                on transport errors (connection refused, timeouts)
     */
    public AsyncHandle deleteSubmodelDescriptorsBulk(List<String> submodelIds) {
        Objects.requireNonNull(submodelIds, "submodelIds");
        require(DELETE_BULK_SUBMODEL_DESCRIPTORS);
        return AsyncResponses.toHandle("SubmodelRegistry#deleteBulk",
                bulkApi.deleteBulkSubmodelDescriptors(submodelIds));
    }

    /**
     * Returns the status of an asynchronous bulk operation. Requires SSP-003, V3.1+.
     *
     * @param handle the handle returned by a bulk method
     * @return the current status (running or finished)
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on HTTP errors
     * @throws feign.RetryableException                on transport errors (connection refused, timeouts)
     */
    public AsyncStatus getBulkStatus(AsyncHandle handle) {
        Objects.requireNonNull(handle, "handle");
        require(GET_BULK_ASYNC_STATUS);
        return AsyncResponses.toStatus("SubmodelRegistry#bulkStatus", bulkApi.getBulkAsyncStatus(handle.handleId()));
    }

    /**
     * Returns the result of a finished asynchronous bulk operation. Requires SSP-003, V3.1+.
     *
     * @param handle the handle returned by a bulk method
     * @return the result; a failed bulk operation is reported in the result, not thrown
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on HTTP errors
     * @throws feign.RetryableException                on transport errors (connection refused, timeouts)
     */
    public BulkResult getBulkResult(AsyncHandle handle) {
        Objects.requireNonNull(handle, "handle");
        require(GET_BULK_ASYNC_RESULT);
        return AsyncResponses.toBulkResult("SubmodelRegistry#bulkResult", bulkApi.getBulkAsyncResult(handle.handleId()));
    }

    /**
     * Polls the status until the bulk operation has finished, then returns the result. Requires
     * SSP-003, V3.1+; the profile is checked before the first request.
     *
     * @param handle       the handle returned by a bulk method
     * @param timeout      maximum time to wait for the operation to finish
     * @param pollInterval time between status requests
     * @return the result of the finished operation
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on HTTP errors
     * @throws feign.RetryableException                on transport errors (connection refused, timeouts)
     * @throws AsyncTimeoutException                   if the operation has not finished within {@code timeout}
     */
    public BulkResult awaitBulkResult(AsyncHandle handle, Duration timeout, Duration pollInterval) {
        Objects.requireNonNull(handle, "handle");
        Objects.requireNonNull(timeout, "timeout");
        Objects.requireNonNull(pollInterval, "pollInterval");
        require(GET_BULK_ASYNC_STATUS);
        require(GET_BULK_ASYNC_RESULT);
        return AsyncResponses.await(() -> getBulkStatus(handle), () -> getBulkResult(handle), timeout, pollInterval);
    }

    // --- Builder --------------------------------------------------------------------------------

    /**
     * Builder for {@link SubmodelRegistryClient}. Configure the profile, API version, authentication and
     * HTTP options through the inherited methods, then call {@link #build()}.
     */
    public static final class Builder
            extends AbstractAasClientBuilder<SubmodelRegistryProfile, Builder, SubmodelRegistryClient> {

        private Builder(String baseUrl) {
            super(baseUrl);
        }

        @Override
        protected Builder self() {
            return this;
        }

        /** Creates the client; with {@code detectProfile()} configured, this queries {@code /description}. */
        @Override
        public SubmodelRegistryClient build() {
            return new SubmodelRegistryClient(config());
        }
    }
}
