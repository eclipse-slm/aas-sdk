package org.eclipse.slm.aas.clients.submodelregistry;

import org.eclipse.digitaltwin.aas4j.v3.model.SubmodelDescriptor;
import org.eclipse.slm.aas.clients.core.async.BulkHandle;
import org.eclipse.slm.aas.clients.core.async.BulkResponses;
import org.eclipse.slm.aas.clients.core.async.BulkResult;
import org.eclipse.slm.aas.clients.core.async.BulkStatus;
import org.eclipse.slm.aas.clients.core.client.AbstractAasClient;
import org.eclipse.slm.aas.clients.core.client.AbstractAasClientBuilder;
import org.eclipse.slm.aas.clients.core.error.ConflictException;
import org.eclipse.slm.aas.clients.core.error.NotFoundException;
import org.eclipse.slm.aas.clients.core.http.AasClientConfig;
import org.eclipse.slm.aas.clients.core.http.AasFeignClientFactory;
import org.eclipse.slm.aas.clients.core.http.IdEncoder;
import org.eclipse.slm.aas.clients.core.paging.Page;
import org.eclipse.slm.aas.clients.core.paging.PageRequest;
import org.eclipse.slm.aas.clients.core.paging.Pages;
import org.eclipse.slm.aas.clients.core.query.AasQuery;
import org.eclipse.slm.aas.clients.core.query.QueryPage;

import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

import static org.eclipse.slm.aas.clients.submodelregistry.SubmodelRegistryOperation.*;

/**
 * Client for the AAS Submodel Registry Service API (V3.0 - V3.2, profiles SSP-001 to SSP-004).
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
        this.bulkApi = AasFeignClientFactory.create(SubmodelRegistryBulkApi.class, config, false);
    }

    public static Builder builder(String baseUrl) {
        return new Builder(baseUrl);
    }

    // --- Read ---------------------------------------------------------------------------------

    public Page<SubmodelDescriptor> getAllSubmodelDescriptors(PageRequest pageRequest) {
        require(GET_ALL_SUBMODEL_DESCRIPTORS);
        return api.getAllSubmodelDescriptors(pageRequest.limit(), pageRequest.cursor()).toPage();
    }

    /** Lazily streams all descriptors using the server's default page size. */
    public Stream<SubmodelDescriptor> streamAllSubmodelDescriptors() {
        require(GET_ALL_SUBMODEL_DESCRIPTORS);
        return Pages.streamAll(PageRequest.unpaged(), this::getAllSubmodelDescriptors);
    }

    /** Lazily streams all descriptors, fetching {@code pageSize} per request. */
    public Stream<SubmodelDescriptor> streamAllSubmodelDescriptors(int pageSize) {
        require(GET_ALL_SUBMODEL_DESCRIPTORS);
        return Pages.streamAll(PageRequest.of(pageSize), this::getAllSubmodelDescriptors);
    }

    /** @throws SubmodelDescriptorNotFoundException if the registry has no descriptor with this id */
    public SubmodelDescriptor getSubmodelDescriptor(String submodelId) {
        require(GET_SUBMODEL_DESCRIPTOR_BY_ID);
        try {
            return api.getSubmodelDescriptorById(IdEncoder.encode(submodelId));
        } catch (NotFoundException e) {
            throw new SubmodelDescriptorNotFoundException(submodelId, e);
        }
    }

    /** Like {@link #getSubmodelDescriptor(String)}, but empty on 404. Other errors are thrown. */
    public Optional<SubmodelDescriptor> findSubmodelDescriptor(String submodelId) {
        try {
            return Optional.of(getSubmodelDescriptor(submodelId));
        } catch (SubmodelDescriptorNotFoundException e) {
            return Optional.empty();
        }
    }

    // --- Write --------------------------------------------------------------------------------

    /** @throws ConflictException if a descriptor with this id already exists */
    public SubmodelDescriptor postSubmodelDescriptor(SubmodelDescriptor descriptor) {
        require(POST_SUBMODEL_DESCRIPTOR);
        return api.postSubmodelDescriptor(descriptor);
    }

    /**
     * Replaces the descriptor with the id of {@code descriptor}. V3.1+ servers create it if missing;
     * V3.0 servers answer 404.
     *
     * @throws SubmodelDescriptorNotFoundException on 404
     */
    public void putSubmodelDescriptor(SubmodelDescriptor descriptor) {
        require(PUT_SUBMODEL_DESCRIPTOR_BY_ID);
        try {
            api.putSubmodelDescriptorById(IdEncoder.encode(descriptor.getId()), descriptor);
        } catch (NotFoundException e) {
            throw new SubmodelDescriptorNotFoundException(descriptor.getId(), e);
        }
    }

    /** POST, and PUT if the descriptor already exists (409). Works with V3.0 servers. */
    public SubmodelDescriptor upsertSubmodelDescriptor(SubmodelDescriptor descriptor) {
        require(POST_SUBMODEL_DESCRIPTOR);
        require(PUT_SUBMODEL_DESCRIPTOR_BY_ID);
        try {
            return api.postSubmodelDescriptor(descriptor);
        } catch (ConflictException e) {
            api.putSubmodelDescriptorById(IdEncoder.encode(descriptor.getId()), descriptor);
            return descriptor;
        }
    }

    /** @throws SubmodelDescriptorNotFoundException on 404 */
    public void deleteSubmodelDescriptor(String submodelId) {
        require(DELETE_SUBMODEL_DESCRIPTOR_BY_ID);
        try {
            api.deleteSubmodelDescriptorById(IdEncoder.encode(submodelId));
        } catch (NotFoundException e) {
            throw new SubmodelDescriptorNotFoundException(submodelId, e);
        }
    }

    // --- Query (SSP-004, V3.1+) -----------------------------------------------------------------

    public QueryPage<SubmodelDescriptor> querySubmodelDescriptors(AasQuery query, PageRequest pageRequest) {
        require(QUERY_SUBMODEL_DESCRIPTORS);
        return api.querySubmodelDescriptors(pageRequest.limit(), pageRequest.cursor(), query)
                .toQueryPage(SubmodelDescriptor.class);
    }

    // --- Bulk (SSP-003, V3.1+) ------------------------------------------------------------------

    public BulkHandle postSubmodelDescriptorsBulk(List<SubmodelDescriptor> descriptors) {
        require(POST_BULK_SUBMODEL_DESCRIPTORS);
        return BulkResponses.toHandle("SubmodelRegistry#postBulk",
                bulkApi.postBulkSubmodelDescriptors(descriptors));
    }

    public BulkHandle putSubmodelDescriptorsBulk(List<SubmodelDescriptor> descriptors) {
        require(PUT_BULK_SUBMODEL_DESCRIPTORS);
        return BulkResponses.toHandle("SubmodelRegistry#putBulk",
                bulkApi.putBulkSubmodelDescriptors(descriptors));
    }

    /** @param submodelIds raw (not encoded) identifiers */
    public BulkHandle deleteSubmodelDescriptorsBulk(List<String> submodelIds) {
        require(DELETE_BULK_SUBMODEL_DESCRIPTORS);
        return BulkResponses.toHandle("SubmodelRegistry#deleteBulk",
                bulkApi.deleteBulkSubmodelDescriptors(submodelIds));
    }

    public BulkStatus getBulkStatus(BulkHandle handle) {
        require(GET_BULK_ASYNC_STATUS);
        return BulkResponses.toStatus("SubmodelRegistry#bulkStatus", bulkApi.getBulkAsyncStatus(handle.handleId()));
    }

    public BulkResult getBulkResult(BulkHandle handle) {
        require(GET_BULK_ASYNC_RESULT);
        return BulkResponses.toResult("SubmodelRegistry#bulkResult", bulkApi.getBulkAsyncResult(handle.handleId()));
    }

    /** Polls the status until finished, then returns the result. */
    public BulkResult awaitBulkResult(BulkHandle handle, Duration timeout, Duration pollInterval) {
        return BulkResponses.await(() -> getBulkStatus(handle), () -> getBulkResult(handle), timeout, pollInterval);
    }

    // --- Builder --------------------------------------------------------------------------------

    public static final class Builder
            extends AbstractAasClientBuilder<SubmodelRegistryProfile, Builder, SubmodelRegistryClient> {

        private Builder(String baseUrl) {
            super(baseUrl);
        }

        @Override
        protected Builder self() {
            return this;
        }

        @Override
        public SubmodelRegistryClient build() {
            return new SubmodelRegistryClient(config());
        }
    }
}
