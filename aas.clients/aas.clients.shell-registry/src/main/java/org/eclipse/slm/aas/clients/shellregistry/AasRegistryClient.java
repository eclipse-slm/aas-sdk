package org.eclipse.slm.aas.clients.shellregistry;

import org.eclipse.slm.aas.core.profile.AasRegistryProfile;
import org.eclipse.slm.aas.core.profile.AasRegistryOperation;
import org.eclipse.digitaltwin.aas4j.v3.model.AssetAdministrationShellDescriptor;
import org.eclipse.digitaltwin.aas4j.v3.model.AssetKind;
import org.eclipse.digitaltwin.aas4j.v3.model.SpecificAssetId;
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
import org.eclipse.slm.aas.core.http.AasJson;
import org.eclipse.slm.aas.clients.core.http.FeignOptions;
import org.eclipse.slm.aas.core.http.IdEncoder;
import org.eclipse.slm.aas.core.paging.Page;
import org.eclipse.slm.aas.core.paging.PageRequest;
import org.eclipse.slm.aas.core.paging.Pages;
import org.eclipse.slm.aas.clients.core.profile.OperationNotSupportedByProfileException;
import org.eclipse.slm.aas.core.query.AasQuery;
import org.eclipse.slm.aas.core.query.QueryPage;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Stream;

import static org.eclipse.slm.aas.core.profile.AasRegistryOperation.*;

/**
 * Client for the AAS Asset Administration Shell Registry Service API (V3.0 - V3.2, profiles SSP-001 to SSP-005),
 * including the submodel descriptors nested under {@code /shell-descriptors/{aasIdentifier}}.
 *
 * <p>Instances are created with {@link #builder(String)}. Every operation first checks that the active
 * profile supports it and throws {@link OperationNotSupportedByProfileException} without sending a
 * request otherwise. Identifiers passed to this client are raw; Base64URL encoding is done internally.
 * HTTP errors are mapped to subclasses of {@link AasClientException}. Instances are thread-safe.
 *
 * <pre>{@code
 * var client = AasRegistryClient.builder("http://localhost:8082")
 *         .detectProfile()
 *         .build();
 * }</pre>
 */
public class AasRegistryClient extends AbstractAasClient {

    private final AasRegistryApi api;
    private final AasRegistryBulkApi bulkApi;

    AasRegistryClient(AasClientConfig config) {
        super(config, List.of(AasRegistryProfile.values()));
        this.api = AasFeignClientFactory.create(AasRegistryApi.class, config);
        // 302 from the bulk status endpoint means "finished", so redirects must not be followed
        this.bulkApi = AasFeignClientFactory.create(AasRegistryBulkApi.class, config,
                FeignOptions.defaults().withFollowRedirects(false));
    }

    /**
     * Starts building a client.
     *
     * @param baseUrl base URL of the registry, including an optional path prefix such as
     *                {@code http://host:8082/api/v3.0}
     * @return a new builder
     */
    public static Builder builder(String baseUrl) {
        return new Builder(baseUrl);
    }

    // --- Shell descriptors: read ------------------------------------------------------------------

    /**
     * Returns one page of shell descriptors without filter. Requires SSP-001, SSP-002 or SSP-005
     * (V3.0+; SSP-005 from V3.1).
     *
     * @param pageRequest page size and cursor; use {@link PageRequest#unpaged()} for server defaults
     * @return the page, including the cursor of the next page if there is one
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on HTTP errors
     * @throws feign.RetryableException                on transport errors (connection refused, timeouts)
     */
    public Page<AssetAdministrationShellDescriptor> getAllShellDescriptors(PageRequest pageRequest) {
        return getAllShellDescriptors(ShellDescriptorFilter.none(), pageRequest);
    }

    /**
     * Returns one page of shell descriptors that match {@code filter}. Requires SSP-001, SSP-002 or SSP-005
     * (V3.0+; SSP-005 from V3.1).
     *
     * @param filter      asset kind and asset type to filter by; {@link ShellDescriptorFilter#none()} for all
     * @param pageRequest page size and cursor; use {@link PageRequest#unpaged()} for server defaults
     * @return the page, including the cursor of the next page if there is one
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on HTTP errors
     * @throws feign.RetryableException                on transport errors (connection refused, timeouts)
     */
    public Page<AssetAdministrationShellDescriptor> getAllShellDescriptors(ShellDescriptorFilter filter,
                                                                           PageRequest pageRequest) {
        Objects.requireNonNull(filter, "filter");
        Objects.requireNonNull(pageRequest, "pageRequest");
        require(GET_ALL_SHELL_DESCRIPTORS);
        return api.getAllShellDescriptors(pageRequest.limit(), pageRequest.cursor(),
                assetKindParam(filter.assetKind()), assetTypeParam(filter.assetType())).toPage();
    }

    /**
     * Lazily streams all shell descriptors using the server's default page size. Pages are fetched while the
     * stream is consumed. Requires SSP-001, SSP-002 or SSP-005
     * (V3.0+; SSP-005 from V3.1).
     *
     * @return the stream of all descriptors
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      (from the terminal operation) on HTTP errors
     * @throws feign.RetryableException                (from the terminal operation) on transport errors (connection refused, timeouts)
     */
    public Stream<AssetAdministrationShellDescriptor> streamAllShellDescriptors() {
        require(GET_ALL_SHELL_DESCRIPTORS);
        return Pages.streamAll(PageRequest.unpaged(), this::getAllShellDescriptors);
    }

    /**
     * Lazily streams all shell descriptors, fetching {@code pageSize} per request. Requires SSP-001, SSP-002 or
     * SSP-005 (V3.0+; SSP-005 from V3.1).
     *
     * @param pageSize number of descriptors requested per page
     * @return the stream of all descriptors
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      (from the terminal operation) on HTTP errors
     * @throws feign.RetryableException                (from the terminal operation) on transport errors (connection refused, timeouts)
     */
    public Stream<AssetAdministrationShellDescriptor> streamAllShellDescriptors(int pageSize) {
        require(GET_ALL_SHELL_DESCRIPTORS);
        return Pages.streamAll(PageRequest.of(pageSize), this::getAllShellDescriptors);
    }

    /**
     * Lazily streams all shell descriptors that match {@code filter}, using the server's default page size.
     * Requires SSP-001, SSP-002 or SSP-005
     * (V3.0+; SSP-005 from V3.1).
     *
     * @param filter asset kind and asset type to filter by
     * @return the stream of matching descriptors
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      (from the terminal operation) on HTTP errors
     * @throws feign.RetryableException                (from the terminal operation) on transport errors (connection refused, timeouts)
     */
    public Stream<AssetAdministrationShellDescriptor> streamAllShellDescriptors(ShellDescriptorFilter filter) {
        Objects.requireNonNull(filter, "filter");
        require(GET_ALL_SHELL_DESCRIPTORS);
        return Pages.streamAll(PageRequest.unpaged(), page -> getAllShellDescriptors(filter, page));
    }

    /**
     * Lazily streams all shell descriptors that match {@code filter}, fetching {@code pageSize} per request.
     * Requires SSP-001, SSP-002 or SSP-005
     * (V3.0+; SSP-005 from V3.1).
     *
     * @param filter   asset kind and asset type to filter by
     * @param pageSize number of descriptors requested per page
     * @return the stream of matching descriptors
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      (from the terminal operation) on HTTP errors
     * @throws feign.RetryableException                (from the terminal operation) on transport errors (connection refused, timeouts)
     */
    public Stream<AssetAdministrationShellDescriptor> streamAllShellDescriptors(ShellDescriptorFilter filter,
                                                                               int pageSize) {
        Objects.requireNonNull(filter, "filter");
        require(GET_ALL_SHELL_DESCRIPTORS);
        return Pages.streamAll(PageRequest.of(pageSize), page -> getAllShellDescriptors(filter, page));
    }

    /**
     * Returns the descriptor of a shell. Requires SSP-001, SSP-002 or SSP-005
     * (V3.0+; SSP-005 from V3.1).
     *
     * @param aasId raw (not encoded) id of the shell
     * @return the descriptor
     * @throws ShellDescriptorNotFoundException        if the registry has no descriptor with this id
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on other HTTP errors
     * @throws feign.RetryableException                on transport errors (connection refused, timeouts)
     */
    public AssetAdministrationShellDescriptor getShellDescriptor(String aasId) {
        Objects.requireNonNull(aasId, "aasId");
        require(GET_SHELL_DESCRIPTOR_BY_ID);
        try {
            return api.getShellDescriptorById(IdEncoder.encode(aasId));
        } catch (NotFoundException e) {
            throw new ShellDescriptorNotFoundException(aasId, e);
        }
    }

    /**
     * Like {@link #getShellDescriptor(String)}, but returns empty on 404. Other errors are thrown. Note that a
     * 404 caused by a misconfigured base URL also yields empty. Requires SSP-001, SSP-002 or SSP-005
     * (V3.0+; SSP-005 from V3.1).
     *
     * @param aasId raw (not encoded) id of the shell
     * @return the descriptor, or empty if the registry answered 404
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on HTTP errors other than 404
     * @throws feign.RetryableException                on transport errors (connection refused, timeouts)
     */
    public Optional<AssetAdministrationShellDescriptor> findShellDescriptor(String aasId) {
        Objects.requireNonNull(aasId, "aasId");
        try {
            return Optional.of(getShellDescriptor(aasId));
        } catch (ShellDescriptorNotFoundException e) {
            return Optional.empty();
        }
    }

    // --- Shell descriptors: write -----------------------------------------------------------------

    /**
     * Creates a shell descriptor. Requires SSP-001 (V3.0+).
     *
     * @param descriptor the descriptor to create
     * @return the descriptor as represented by the server
     * @throws ConflictException                       if a descriptor with this id already exists
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on other HTTP errors
     * @throws feign.RetryableException                on transport errors (connection refused, timeouts)
     */
    public AssetAdministrationShellDescriptor postShellDescriptor(AssetAdministrationShellDescriptor descriptor) {
        Objects.requireNonNull(descriptor, "descriptor");
        require(POST_SHELL_DESCRIPTOR);
        return api.postShellDescriptor(descriptor);
    }

    /**
     * Replaces the shell descriptor with the id of {@code descriptor}, including its nested submodel descriptors
     * (a descriptor without them removes them). V3.1+ servers create it if missing; V3.0 servers answer 404.
     * Requires SSP-001 (V3.0+).
     *
     * @param descriptor the new descriptor; its id selects the descriptor to replace
     * @throws ShellDescriptorNotFoundException        on 404
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on other HTTP errors
     * @throws feign.RetryableException                on transport errors (connection refused, timeouts)
     */
    public void putShellDescriptor(AssetAdministrationShellDescriptor descriptor) {
        Objects.requireNonNull(descriptor, "descriptor");
        Objects.requireNonNull(descriptor.getId(), "descriptor.id");
        require(PUT_SHELL_DESCRIPTOR_BY_ID);
        try {
            api.putShellDescriptorById(IdEncoder.encode(descriptor.getId()), descriptor);
        } catch (NotFoundException e) {
            throw new ShellDescriptorNotFoundException(descriptor.getId(), e);
        }
    }

    /**
     * Creates the shell descriptor with POST, or replaces it with PUT if it already exists (409). Works with
     * V3.0 servers. Requires SSP-001 (V3.0+).
     *
     * <p>The two paths return different things: after a successful POST the result is the server's
     * representation of the descriptor; after the PUT fallback it is the given {@code descriptor} itself,
     * because PUT answers 204 without a body.
     *
     * @param descriptor the descriptor to create or replace
     * @return the server's representation (POST path) or {@code descriptor} (PUT path)
     * @throws ShellDescriptorNotFoundException        if the PUT fallback answers 404, e.g. because the
     *                                                 descriptor was deleted concurrently
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on other HTTP errors
     * @throws feign.RetryableException                on transport errors (connection refused, timeouts)
     */
    public AssetAdministrationShellDescriptor upsertShellDescriptor(AssetAdministrationShellDescriptor descriptor) {
        Objects.requireNonNull(descriptor, "descriptor");
        Objects.requireNonNull(descriptor.getId(), "descriptor.id");
        require(POST_SHELL_DESCRIPTOR);
        require(PUT_SHELL_DESCRIPTOR_BY_ID);
        try {
            return api.postShellDescriptor(descriptor);
        } catch (ConflictException e) {
            putShellDescriptor(descriptor);
            return descriptor;
        }
    }

    /**
     * Deletes a shell descriptor together with its nested submodel descriptors. Requires SSP-001 (V3.0+).
     *
     * @param aasId raw (not encoded) id of the shell
     * @throws ShellDescriptorNotFoundException        on 404
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on other HTTP errors
     * @throws feign.RetryableException                on transport errors (connection refused, timeouts)
     */
    public void deleteShellDescriptor(String aasId) {
        Objects.requireNonNull(aasId, "aasId");
        require(DELETE_SHELL_DESCRIPTOR_BY_ID);
        try {
            api.deleteShellDescriptorById(IdEncoder.encode(aasId));
        } catch (NotFoundException e) {
            throw new ShellDescriptorNotFoundException(aasId, e);
        }
    }

    // --- Submodel descriptors of a shell: read ----------------------------------------------------

    /**
     * Returns one page of the submodel descriptors of a shell. Requires SSP-001 or SSP-002 (V3.0+).
     *
     * @param aasId       raw (not encoded) id of the shell
     * @param pageRequest page size and cursor; use {@link PageRequest#unpaged()} for server defaults
     * @return the page, including the cursor of the next page if there is one
     * @throws ShellDescriptorNotFoundException        if the registry has no descriptor for this shell
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on other HTTP errors
     * @throws feign.RetryableException                on transport errors (connection refused, timeouts)
     */
    public Page<SubmodelDescriptor> getAllSubmodelDescriptors(String aasId, PageRequest pageRequest) {
        Objects.requireNonNull(aasId, "aasId");
        Objects.requireNonNull(pageRequest, "pageRequest");
        require(GET_ALL_SUBMODEL_DESCRIPTORS);
        try {
            return api.getAllSubmodelDescriptors(IdEncoder.encode(aasId), pageRequest.limit(), pageRequest.cursor())
                    .toPage();
        } catch (NotFoundException e) {
            throw new ShellDescriptorNotFoundException(aasId, e);
        }
    }

    /**
     * Lazily streams all submodel descriptors of a shell using the server's default page size. Requires SSP-001
     * or SSP-002 (V3.0+).
     *
     * @param aasId raw (not encoded) id of the shell
     * @return the stream of the shell's submodel descriptors
     * @throws ShellDescriptorNotFoundException        (from the terminal operation) if the shell has no descriptor
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      (from the terminal operation) on HTTP errors
     * @throws feign.RetryableException                (from the terminal operation) on transport errors (connection refused, timeouts)
     */
    public Stream<SubmodelDescriptor> streamAllSubmodelDescriptors(String aasId) {
        Objects.requireNonNull(aasId, "aasId");
        require(GET_ALL_SUBMODEL_DESCRIPTORS);
        return Pages.streamAll(PageRequest.unpaged(), page -> getAllSubmodelDescriptors(aasId, page));
    }

    /**
     * Lazily streams all submodel descriptors of a shell, fetching {@code pageSize} per request. Requires SSP-001
     * or SSP-002 (V3.0+).
     *
     * @param aasId    raw (not encoded) id of the shell
     * @param pageSize number of descriptors requested per page
     * @return the stream of the shell's submodel descriptors
     * @throws ShellDescriptorNotFoundException        (from the terminal operation) if the shell has no descriptor
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      (from the terminal operation) on HTTP errors
     * @throws feign.RetryableException                (from the terminal operation) on transport errors (connection refused, timeouts)
     */
    public Stream<SubmodelDescriptor> streamAllSubmodelDescriptors(String aasId, int pageSize) {
        Objects.requireNonNull(aasId, "aasId");
        require(GET_ALL_SUBMODEL_DESCRIPTORS);
        return Pages.streamAll(PageRequest.of(pageSize), page -> getAllSubmodelDescriptors(aasId, page));
    }

    /**
     * Returns one submodel descriptor of a shell. Requires SSP-001 or SSP-002 (V3.0+).
     *
     * @param aasId      raw (not encoded) id of the shell
     * @param submodelId raw (not encoded) id of the submodel
     * @return the descriptor
     * @throws ShellSubmodelDescriptorNotFoundException if the shell or its submodel descriptor does not exist
     * @throws OperationNotSupportedByProfileException  if the active profile does not support this operation
     * @throws AasClientException                       on other HTTP errors
     * @throws feign.RetryableException                 on transport errors (connection refused, timeouts)
     */
    public SubmodelDescriptor getSubmodelDescriptor(String aasId, String submodelId) {
        Objects.requireNonNull(aasId, "aasId");
        Objects.requireNonNull(submodelId, "submodelId");
        require(GET_SUBMODEL_DESCRIPTOR_BY_ID);
        try {
            return api.getSubmodelDescriptorById(IdEncoder.encode(aasId), IdEncoder.encode(submodelId));
        } catch (NotFoundException e) {
            throw new ShellSubmodelDescriptorNotFoundException(aasId, submodelId, e);
        }
    }

    /**
     * Like {@link #getSubmodelDescriptor(String, String)}, but returns empty on 404. Other errors are thrown.
     * Requires SSP-001 or SSP-002 (V3.0+).
     *
     * @param aasId      raw (not encoded) id of the shell
     * @param submodelId raw (not encoded) id of the submodel
     * @return the descriptor, or empty if the registry answered 404
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on HTTP errors other than 404
     * @throws feign.RetryableException                on transport errors (connection refused, timeouts)
     */
    public Optional<SubmodelDescriptor> findSubmodelDescriptor(String aasId, String submodelId) {
        Objects.requireNonNull(aasId, "aasId");
        Objects.requireNonNull(submodelId, "submodelId");
        try {
            return Optional.of(getSubmodelDescriptor(aasId, submodelId));
        } catch (ShellSubmodelDescriptorNotFoundException e) {
            return Optional.empty();
        }
    }

    // --- Submodel descriptors of a shell: write ---------------------------------------------------

    /**
     * Adds a submodel descriptor to a shell descriptor. Requires SSP-001 (V3.0+).
     *
     * @param aasId      raw (not encoded) id of the shell
     * @param descriptor the submodel descriptor to create
     * @return the descriptor as represented by the server
     * @throws ShellDescriptorNotFoundException        if the registry has no descriptor for this shell
     * @throws ConflictException                       if the shell already has a submodel descriptor with this id
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on other HTTP errors
     * @throws feign.RetryableException                on transport errors (connection refused, timeouts)
     */
    public SubmodelDescriptor postSubmodelDescriptor(String aasId, SubmodelDescriptor descriptor) {
        Objects.requireNonNull(aasId, "aasId");
        Objects.requireNonNull(descriptor, "descriptor");
        require(POST_SUBMODEL_DESCRIPTOR);
        try {
            return api.postSubmodelDescriptor(IdEncoder.encode(aasId), descriptor);
        } catch (NotFoundException e) {
            throw new ShellDescriptorNotFoundException(aasId, e);
        }
    }

    /**
     * Replaces the submodel descriptor with the id of {@code descriptor} in a shell descriptor. V3.1+ servers
     * create it if missing; V3.0 servers answer 404. Requires SSP-001 (V3.0+).
     *
     * @param aasId      raw (not encoded) id of the shell
     * @param descriptor the new submodel descriptor; its id selects the descriptor to replace
     * @throws ShellSubmodelDescriptorNotFoundException on 404 (shell or submodel descriptor missing)
     * @throws OperationNotSupportedByProfileException  if the active profile does not support this operation
     * @throws AasClientException                       on other HTTP errors
     * @throws feign.RetryableException                 on transport errors (connection refused, timeouts)
     */
    public void putSubmodelDescriptor(String aasId, SubmodelDescriptor descriptor) {
        Objects.requireNonNull(aasId, "aasId");
        Objects.requireNonNull(descriptor, "descriptor");
        Objects.requireNonNull(descriptor.getId(), "descriptor.id");
        require(PUT_SUBMODEL_DESCRIPTOR_BY_ID);
        try {
            api.putSubmodelDescriptorById(IdEncoder.encode(aasId), IdEncoder.encode(descriptor.getId()), descriptor);
        } catch (NotFoundException e) {
            throw new ShellSubmodelDescriptorNotFoundException(aasId, descriptor.getId(), e);
        }
    }

    /**
     * Adds the submodel descriptor to the shell with POST, or replaces it with PUT if it already exists (409).
     * Works with V3.0 servers. Requires SSP-001 (V3.0+).
     *
     * <p>After a successful POST the result is the server's representation; after the PUT fallback it is the
     * given {@code descriptor} itself, because PUT answers 204 without a body.
     *
     * @param aasId      raw (not encoded) id of the shell
     * @param descriptor the submodel descriptor to create or replace
     * @return the server's representation (POST path) or {@code descriptor} (PUT path)
     * @throws ShellDescriptorNotFoundException         if the shell has no descriptor (POST answered 404)
     * @throws ShellSubmodelDescriptorNotFoundException if the PUT fallback answers 404, e.g. after a concurrent delete
     * @throws OperationNotSupportedByProfileException  if the active profile does not support this operation
     * @throws AasClientException                       on other HTTP errors
     * @throws feign.RetryableException                 on transport errors (connection refused, timeouts)
     */
    public SubmodelDescriptor upsertSubmodelDescriptor(String aasId, SubmodelDescriptor descriptor) {
        Objects.requireNonNull(aasId, "aasId");
        Objects.requireNonNull(descriptor, "descriptor");
        Objects.requireNonNull(descriptor.getId(), "descriptor.id");
        require(POST_SUBMODEL_DESCRIPTOR);
        require(PUT_SUBMODEL_DESCRIPTOR_BY_ID);
        try {
            return postSubmodelDescriptor(aasId, descriptor);
        } catch (ConflictException e) {
            putSubmodelDescriptor(aasId, descriptor);
            return descriptor;
        }
    }

    /**
     * Removes a submodel descriptor from a shell descriptor. Requires SSP-001 (V3.0+).
     *
     * @param aasId      raw (not encoded) id of the shell
     * @param submodelId raw (not encoded) id of the submodel
     * @throws ShellSubmodelDescriptorNotFoundException on 404 (shell or submodel descriptor missing)
     * @throws OperationNotSupportedByProfileException  if the active profile does not support this operation
     * @throws AasClientException                       on other HTTP errors
     * @throws feign.RetryableException                 on transport errors (connection refused, timeouts)
     */
    public void deleteSubmodelDescriptor(String aasId, String submodelId) {
        Objects.requireNonNull(aasId, "aasId");
        Objects.requireNonNull(submodelId, "submodelId");
        require(DELETE_SUBMODEL_DESCRIPTOR_BY_ID);
        try {
            api.deleteSubmodelDescriptorById(IdEncoder.encode(aasId), IdEncoder.encode(submodelId));
        } catch (NotFoundException e) {
            throw new ShellSubmodelDescriptorNotFoundException(aasId, submodelId, e);
        }
    }

    // --- Recent changes (SSP-001, V3.2) -----------------------------------------------------------

    /**
     * Returns one page of the shell descriptors changed recently ({@code GET /shell-descriptors/$recent-changes}).
     * Requires SSP-001, V3.2+.
     *
     * @param filter      asset kind, asset type, asset ids and time bounds; {@link RecentChangesFilter#none()} for all
     * @param pageRequest page size and cursor; use {@link PageRequest#unpaged()} for server defaults
     * @return the page, including the cursor of the next page if there is one
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on HTTP errors
     * @throws feign.RetryableException                on transport errors (connection refused, timeouts)
     */
    public Page<AssetAdministrationShellDescriptor> getRecentlyChangedShellDescriptors(RecentChangesFilter filter,
                                                                                       PageRequest pageRequest) {
        Objects.requireNonNull(filter, "filter");
        Objects.requireNonNull(pageRequest, "pageRequest");
        require(GET_RECENTLY_CHANGED_SHELL_DESCRIPTORS);
        return api.getRecentlyChangedShellDescriptors(assetKindParam(filter.assetKind()),
                assetTypeParam(filter.assetType()), assetIdsParam(filter.assetIds()),
                instantParam(filter.createdFrom()), instantParam(filter.updatedFrom()),
                pageRequest.limit(), pageRequest.cursor()).toPage();
    }

    /**
     * Lazily streams all recently changed shell descriptors that match {@code filter}, using the server's default
     * page size. Requires SSP-001, V3.2+.
     *
     * @param filter asset kind, asset type, asset ids and time bounds
     * @return the stream of matching descriptors
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      (from the terminal operation) on HTTP errors
     * @throws feign.RetryableException                (from the terminal operation) on transport errors (connection refused, timeouts)
     */
    public Stream<AssetAdministrationShellDescriptor> streamAllRecentlyChangedShellDescriptors(
            RecentChangesFilter filter) {
        Objects.requireNonNull(filter, "filter");
        require(GET_RECENTLY_CHANGED_SHELL_DESCRIPTORS);
        return Pages.streamAll(PageRequest.unpaged(), page -> getRecentlyChangedShellDescriptors(filter, page));
    }

    /**
     * Lazily streams all recently changed shell descriptors that match {@code filter}, fetching {@code pageSize}
     * per request. Requires SSP-001, V3.2+.
     *
     * @param filter   asset kind, asset type, asset ids and time bounds
     * @param pageSize number of descriptors requested per page
     * @return the stream of matching descriptors
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      (from the terminal operation) on HTTP errors
     * @throws feign.RetryableException                (from the terminal operation) on transport errors (connection refused, timeouts)
     */
    public Stream<AssetAdministrationShellDescriptor> streamAllRecentlyChangedShellDescriptors(
            RecentChangesFilter filter, int pageSize) {
        Objects.requireNonNull(filter, "filter");
        require(GET_RECENTLY_CHANGED_SHELL_DESCRIPTORS);
        return Pages.streamAll(PageRequest.of(pageSize), page -> getRecentlyChangedShellDescriptors(filter, page));
    }

    // --- Query (SSP-004, V3.1+) -------------------------------------------------------------------

    /**
     * Queries shell descriptors with an AAS query. Requires SSP-004, V3.1+.
     *
     * @param query       the query to run
     * @param pageRequest page size and cursor; use {@link PageRequest#unpaged()} for server defaults
     * @return one page of results, which may contain descriptors or only identifiers
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on HTTP errors
     * @throws feign.RetryableException                on transport errors (connection refused, timeouts)
     */
    public QueryPage<AssetAdministrationShellDescriptor> queryShellDescriptors(AasQuery query, PageRequest pageRequest) {
        Objects.requireNonNull(query, "query");
        Objects.requireNonNull(pageRequest, "pageRequest");
        require(QUERY_SHELL_DESCRIPTORS);
        return api.queryShellDescriptors(pageRequest.limit(), pageRequest.cursor(), query)
                .toQueryPage(AssetAdministrationShellDescriptor.class);
    }

    // --- Bulk (SSP-003, V3.1+) --------------------------------------------------------------------

    /**
     * Starts creating several shell descriptors asynchronously. Returns after the server's 202 response, before
     * the work is done; track it with {@link #getBulkStatus} or {@link #awaitBulkResult}. Requires SSP-003, V3.1+.
     *
     * @param descriptors the descriptors to create
     * @return the handle of the asynchronous operation
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws IllegalStateException                   if the server answers 2xx other than 202 or sends no
     *                                                 {@code Location}
     * @throws AasClientException                      on HTTP errors
     * @throws feign.RetryableException                on transport errors (connection refused, timeouts)
     */
    public AsyncHandle postShellDescriptorsBulk(List<AssetAdministrationShellDescriptor> descriptors) {
        Objects.requireNonNull(descriptors, "descriptors");
        require(POST_BULK_SHELL_DESCRIPTORS);
        return AsyncResponses.toHandle("AasRegistry#postBulk", bulkApi.postBulkShellDescriptors(descriptors));
    }

    /**
     * Starts replacing (or creating) several shell descriptors asynchronously. Returns after the server's 202
     * response; track it with {@link #getBulkStatus} or {@link #awaitBulkResult}. Requires SSP-003, V3.1+.
     *
     * @param descriptors the descriptors to put
     * @return the handle of the asynchronous operation
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws IllegalStateException                   if the server answers 2xx other than 202 or sends no
     *                                                 {@code Location}
     * @throws AasClientException                      on HTTP errors
     * @throws feign.RetryableException                on transport errors (connection refused, timeouts)
     */
    public AsyncHandle putShellDescriptorsBulk(List<AssetAdministrationShellDescriptor> descriptors) {
        Objects.requireNonNull(descriptors, "descriptors");
        require(PUT_BULK_SHELL_DESCRIPTORS);
        return AsyncResponses.toHandle("AasRegistry#putBulk", bulkApi.putBulkShellDescriptors(descriptors));
    }

    /**
     * Starts deleting several shell descriptors asynchronously. Returns after the server's 202 response; track it
     * with {@link #getBulkStatus} or {@link #awaitBulkResult}. Requires SSP-003, V3.1+.
     *
     * @param aasIds raw (not encoded) identifiers of the shells
     * @return the handle of the asynchronous operation
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws IllegalStateException                   if the server answers 2xx other than 202 or sends no
     *                                                 {@code Location}
     * @throws AasClientException                      on HTTP errors
     * @throws feign.RetryableException                on transport errors (connection refused, timeouts)
     */
    public AsyncHandle deleteShellDescriptorsBulk(List<String> aasIds) {
        Objects.requireNonNull(aasIds, "aasIds");
        require(DELETE_BULK_SHELL_DESCRIPTORS);
        return AsyncResponses.toHandle("AasRegistry#deleteBulk", bulkApi.deleteBulkShellDescriptors(aasIds));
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
        return AsyncResponses.toStatus("AasRegistry#bulkStatus", bulkApi.getBulkAsyncStatus(handle.handleId()));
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
        return AsyncResponses.toBulkResult("AasRegistry#bulkResult", bulkApi.getBulkAsyncResult(handle.handleId()));
    }

    /**
     * Polls the status until the bulk operation has finished, then returns the result. Requires SSP-003, V3.1+;
     * the profile is checked before the first request.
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

    // --- Parameter encoding -----------------------------------------------------------------------

    /** Spec spelling of the asset kind ({@code Instance}, {@code Type}, {@code NotApplicable}). */
    private static String assetKindParam(AssetKind assetKind) {
        return assetKind == null ? null : AasJson.mapper().convertValue(assetKind, String.class);
    }

    private static String assetTypeParam(String assetType) {
        return assetType == null ? null : IdEncoder.encode(assetType);
    }

    /** {@code null} for an empty list: Feign would otherwise send a dangling {@code assetIds} parameter. */
    private static List<String> assetIdsParam(List<SpecificAssetId> assetIds) {
        return assetIds.isEmpty() ? null : assetIds.stream().map(IdEncoder::encodeSpecificAssetId).toList();
    }

    private static String instantParam(Instant instant) {
        return instant == null ? null : instant.toString();
    }

    // --- Builder ----------------------------------------------------------------------------------

    /**
     * Builder for {@link AasRegistryClient}. Configure the profile, API version, authentication and HTTP
     * options through the inherited methods, then call {@link #build()}.
     */
    public static final class Builder
            extends AbstractAasClientBuilder<AasRegistryProfile, Builder, AasRegistryClient> {

        private Builder(String baseUrl) {
            super(baseUrl);
        }

        @Override
        protected Builder self() {
            return this;
        }

        /** Creates the client; with {@code detectProfile()} configured, this queries {@code /description}. */
        @Override
        public AasRegistryClient build() {
            return new AasRegistryClient(config());
        }
    }
}
