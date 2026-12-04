package org.eclipse.slm.aas.clients.submodelrepository;

import org.eclipse.slm.aas.core.profile.SubmodelRepositoryProfile;
import org.eclipse.slm.aas.core.profile.SubmodelRepositoryOperation;
import org.eclipse.digitaltwin.aas4j.v3.model.Reference;
import org.eclipse.digitaltwin.aas4j.v3.model.Submodel;
import org.eclipse.slm.aas.core.attachment.Attachment;
import org.eclipse.slm.aas.clients.core.client.AbstractAasClient;
import org.eclipse.slm.aas.clients.core.client.AbstractAasClientBuilder;
import org.eclipse.slm.aas.clients.core.error.AasClientException;
import org.eclipse.slm.aas.clients.core.error.ConflictException;
import org.eclipse.slm.aas.clients.core.error.NotFoundException;
import org.eclipse.slm.aas.clients.core.http.AasClientConfig;
import org.eclipse.slm.aas.clients.core.http.AasFeignClientFactory;
import org.eclipse.slm.aas.core.id.IdEncoder;
import org.eclipse.slm.aas.core.modifier.ModifierChecks;
import org.eclipse.slm.aas.core.modifier.Modifiers;
import org.eclipse.slm.aas.core.modifier.Modifiers.Level;
import org.eclipse.slm.aas.core.paging.Page;
import org.eclipse.slm.aas.core.paging.PageRequest;
import org.eclipse.slm.aas.core.paging.Pages;
import org.eclipse.slm.aas.clients.core.profile.ActiveProfiles;
import org.eclipse.slm.aas.clients.core.profile.OperationNotSupportedByProfileException;
import org.eclipse.slm.aas.core.query.AasQuery;
import org.eclipse.slm.aas.core.query.QueryPage;
import org.eclipse.slm.aas.clients.core.serialization.SerializationApi;
import org.eclipse.slm.aas.core.serialization.SerializationFormat;
import org.eclipse.slm.aas.core.valueonly.ValueOnly;
import org.eclipse.slm.aas.clients.submodelservice.SubmodelServiceClient;
import org.eclipse.slm.aas.core.profile.SubmodelServiceOperation;

import java.time.Instant;
import java.util.EnumSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;
import java.util.stream.Stream;

import static org.eclipse.slm.aas.core.profile.SubmodelRepositoryOperation.*;

/**
 * Client for the AAS Submodel Repository Service API (V3.0 - V3.2, profiles SSP-001 Full to SSP-007 History).
 *
 * <p>The repository's own operations (listing, creating and deleting submodels, query, recent changes, signed and
 * historic submodels, serialization) are methods of this client. Everything below {@code /submodels/{id}} is the
 * Submodel Service API: {@link #submodel(String)} returns a {@link SubmodelServiceClient} bound to that path, which
 * checks its operations against {@link SubmodelRepositoryProfile#submodelProfile()} of the active profiles. The
 * shortcuts {@link #getSubmodel(String)}, {@link #findSubmodel(String)}, {@link #putSubmodel(Submodel)} and
 * {@link #upsertSubmodel(Submodel)} use that bound client and map a 404 to {@link SubmodelNotFoundException}.
 *
 * <p>Every operation first checks that the active profile supports it and throws
 * {@link OperationNotSupportedByProfileException} without sending a request otherwise. Identifiers passed to this
 * client are raw; Base64URL encoding is done internally. HTTP errors are mapped to subclasses of
 * {@link AasClientException}. Instances are thread-safe.
 *
 * <pre>{@code
 * var repository = SubmodelRepositoryClient.builder("http://localhost:8081").detectProfile().build();
 * repository.postSubmodel(submodel);
 * ValueOnly temperature = repository.submodel(submodel.getId()).getSubmodelElementValue("Temperature");
 * }</pre>
 */
public class SubmodelRepositoryClient extends AbstractAasClient {

    private static final Set<Level> ALL_LEVELS = EnumSet.allOf(Level.class);

    private final SubmodelRepositoryApi api;
    private final SerializationApi serializationApi;

    SubmodelRepositoryClient(AasClientConfig config) {
        super(config, List.of(SubmodelRepositoryProfile.values()));
        this.api = AasFeignClientFactory.create(SubmodelRepositoryApi.class, config);
        this.serializationApi = AasFeignClientFactory.create(SerializationApi.class, config);
    }

    /**
     * Starts building a client.
     *
     * @param baseUrl base URL of the repository, including an optional path prefix such as
     *                {@code http://host:8081/api/v3.0}; the submodels are at {@code {baseUrl}/submodels}
     * @return a new builder
     */
    public static Builder builder(String baseUrl) {
        return new Builder(baseUrl);
    }

    // --- One submodel: the Submodel Service API -------------------------------------------------

    /**
     * Returns a client for the Submodel Service API of one submodel, at
     * {@code {baseUrl}/submodels/{Base64URL(submodelId)}}. No request is sent. The returned client shares this
     * client's configuration and checks its operations against the {@link SubmodelRepositoryProfile#submodelProfile()}
     * of the active profiles; an unrestricted client returns an unrestricted one.
     *
     * @param submodelId identifier of the submodel (not encoded)
     * @return the bound Submodel Service client
     */
    public SubmodelServiceClient submodel(String submodelId) {
        var encoded = IdEncoder.encode(checkId(submodelId));
        return SubmodelServiceClient.boundTo(config(), "/submodels/" + encoded, submodelProfiles());
    }

    private ActiveProfiles submodelProfiles() {
        var active = activeProfiles();
        if (active.isUnrestricted()) {
            return ActiveProfiles.unrestricted(active.apiVersion());
        }
        return ActiveProfiles.of(active.apiVersion(), active.profiles().stream()
                .map(p -> ((SubmodelRepositoryProfile) p).submodelProfile())
                .distinct()
                .toList());
    }

    /**
     * Returns a submodel ({@code GET /submodels/{id}}) through {@link #submodel(String)}. Requires a profile with
     * {@code GetSubmodelById}: SSP-001 to SSP-004.
     *
     * @param submodelId identifier of the submodel (not encoded)
     * @return the submodel
     * @throws SubmodelNotFoundException               if the repository has no submodel with this id
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on other HTTP errors
     * @throws feign.RetryableException                on transport errors (connection refused, timeouts)
     */
    public Submodel getSubmodel(String submodelId) {
        return getSubmodel(submodelId, Modifiers.defaults());
    }

    /**
     * Like {@link #getSubmodel(String)}, with {@code level} and {@code extent}.
     *
     * @param submodelId identifier of the submodel (not encoded)
     * @param modifiers  level and extent; both are allowed
     * @return the submodel
     * @throws SubmodelNotFoundException               if the repository has no submodel with this id
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on other HTTP errors
     * @throws feign.RetryableException                on transport errors (connection refused, timeouts)
     */
    public Submodel getSubmodel(String submodelId, Modifiers modifiers) {
        var bound = submodel(submodelId);
        return onSubmodel(submodelId, () -> bound.getSubmodel(modifiers));
    }

    /**
     * Like {@link #getSubmodel(String)}, but returns empty on 404. Other errors are thrown.
     *
     * @param submodelId identifier of the submodel (not encoded)
     * @return the submodel, or empty if the repository answered 404
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on HTTP errors other than 404
     * @throws feign.RetryableException                on transport errors (connection refused, timeouts)
     */
    public Optional<Submodel> findSubmodel(String submodelId) {
        try {
            return Optional.of(getSubmodel(submodelId));
        } catch (SubmodelNotFoundException e) {
            return Optional.empty();
        }
    }

    /**
     * Replaces the submodel with the id of {@code submodel} ({@code PUT /submodels/{id}}) through
     * {@link #submodel(String)}. V3.1+ servers may create it if missing; V3.0 servers (and BaSyx milestone-15)
     * answer 404. Requires SSP-001 or SSP-003.
     *
     * @param submodel the new submodel; its id selects the submodel to replace
     * @throws SubmodelNotFoundException               on 404
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on other HTTP errors
     * @throws feign.RetryableException                on transport errors (connection refused, timeouts)
     */
    public void putSubmodel(Submodel submodel) {
        var id = checkId(Objects.requireNonNull(submodel, "submodel").getId());
        var bound = submodel(id);
        onSubmodel(id, () -> {
            bound.putSubmodel(submodel);
            return null;
        });
    }

    /**
     * Creates the submodel with POST, or replaces it with PUT if it already exists (409). Works with V3.0 servers.
     * Requires SSP-001 or SSP-003; both operations are checked before the first request.
     *
     * <p>After a successful POST the result is the server's representation; after the PUT fallback it is the given
     * {@code submodel} itself, because PUT answers 204 without a body.
     *
     * @param submodel the submodel to create or replace
     * @return the server's representation (POST path) or {@code submodel} (PUT path)
     * @throws SubmodelNotFoundException               if the PUT fallback answers 404, e.g. after a concurrent delete
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on other HTTP errors
     * @throws feign.RetryableException                on transport errors (connection refused, timeouts)
     */
    public Submodel upsertSubmodel(Submodel submodel) {
        var id = checkId(Objects.requireNonNull(submodel, "submodel").getId());
        require(POST_SUBMODEL);
        submodel(id).activeProfiles().require(SubmodelServiceOperation.PUT_SUBMODEL);
        try {
            return api.postSubmodel(submodel);
        } catch (ConflictException e) {
            putSubmodel(submodel);
            return submodel;
        }
    }

    // --- Repository: write ------------------------------------------------------------------------

    /**
     * Creates a submodel. Requires SSP-001 or SSP-003.
     *
     * @param submodel the submodel to create
     * @return the submodel as represented by the server
     * @throws ConflictException                       if a submodel with this id already exists
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on other HTTP errors
     * @throws feign.RetryableException                on transport errors (connection refused, timeouts)
     */
    public Submodel postSubmodel(Submodel submodel) {
        Objects.requireNonNull(submodel, "submodel");
        require(POST_SUBMODEL);
        return api.postSubmodel(submodel);
    }

    /**
     * Deletes a submodel. Shells that reference it keep their reference (the AAS Repository is a separate service).
     * Requires SSP-001 or SSP-003.
     *
     * @param submodelId identifier of the submodel (not encoded)
     * @throws SubmodelNotFoundException               on 404
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on other HTTP errors
     * @throws feign.RetryableException                on transport errors (connection refused, timeouts)
     */
    public void deleteSubmodel(String submodelId) {
        var encoded = IdEncoder.encode(checkId(submodelId));
        require(DELETE_SUBMODEL_BY_ID);
        onSubmodel(submodelId, () -> {
            api.deleteSubmodelById(encoded);
            return null;
        });
    }

    // --- Repository: read -------------------------------------------------------------------------

    /**
     * Returns one page of submodels without filter. Requires SSP-001 to SSP-004.
     *
     * @param pageRequest page size and cursor; use {@link PageRequest#unpaged()} for server defaults
     * @return the page, including the cursor of the next page if there is one
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on HTTP errors
     * @throws feign.RetryableException                on transport errors (connection refused, timeouts)
     */
    public Page<Submodel> getAllSubmodels(PageRequest pageRequest) {
        return getAllSubmodels(SubmodelFilter.none(), pageRequest, Modifiers.defaults());
    }

    /**
     * Returns one page of the submodels that match {@code filter}. Requires SSP-001 to SSP-004.
     *
     * @param filter      semantic id and idShort; {@link SubmodelFilter#none()} for all
     * @param pageRequest page size and cursor; use {@link PageRequest#unpaged()} for server defaults
     * @return the page, including the cursor of the next page if there is one
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on HTTP errors
     * @throws feign.RetryableException                on transport errors (connection refused, timeouts)
     */
    public Page<Submodel> getAllSubmodels(SubmodelFilter filter, PageRequest pageRequest) {
        return getAllSubmodels(filter, pageRequest, Modifiers.defaults());
    }

    /**
     * Like {@link #getAllSubmodels(SubmodelFilter, PageRequest)}, with {@code level} and {@code extent}.
     *
     * @param filter      semantic id and idShort; {@link SubmodelFilter#none()} for all
     * @param pageRequest page size and cursor; use {@link PageRequest#unpaged()} for server defaults
     * @param modifiers   level and extent; both are allowed
     * @return the page, including the cursor of the next page if there is one
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on HTTP errors
     * @throws feign.RetryableException                on transport errors (connection refused, timeouts)
     */
    public Page<Submodel> getAllSubmodels(SubmodelFilter filter, PageRequest pageRequest, Modifiers modifiers) {
        Objects.requireNonNull(filter, "filter");
        Objects.requireNonNull(pageRequest, "pageRequest");
        ModifierChecks.check(modifiers, "GET /submodels", ALL_LEVELS, true);
        require(GET_ALL_SUBMODELS);
        return api.getAllSubmodels(semanticIdParam(filter.semanticId()), filter.idShort(), pageRequest.limit(),
                pageRequest.cursor(), modifiers.levelParameter(), modifiers.extentParameter()).toPage();
    }

    /**
     * Lazily streams all submodels using the server's default page size. Requires SSP-001 to SSP-004.
     *
     * @return the stream of all submodels
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      (from the terminal operation) on HTTP errors
     * @throws feign.RetryableException                (from the terminal operation) on transport errors (connection refused, timeouts)
     */
    public Stream<Submodel> streamAllSubmodels() {
        return streamAllSubmodels(SubmodelFilter.none());
    }

    /**
     * Lazily streams all submodels, fetching {@code pageSize} per request. Requires SSP-001 to SSP-004.
     *
     * @param pageSize number of submodels requested per page
     * @return the stream of all submodels
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      (from the terminal operation) on HTTP errors
     * @throws feign.RetryableException                (from the terminal operation) on transport errors (connection refused, timeouts)
     */
    public Stream<Submodel> streamAllSubmodels(int pageSize) {
        return streamAllSubmodels(SubmodelFilter.none(), pageSize);
    }

    /**
     * Lazily streams all submodels that match {@code filter}, using the server's default page size. Requires
     * SSP-001 to SSP-004.
     *
     * @param filter semantic id and idShort
     * @return the stream of matching submodels
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      (from the terminal operation) on HTTP errors
     * @throws feign.RetryableException                (from the terminal operation) on transport errors (connection refused, timeouts)
     */
    public Stream<Submodel> streamAllSubmodels(SubmodelFilter filter) {
        Objects.requireNonNull(filter, "filter");
        require(GET_ALL_SUBMODELS);
        return Pages.streamAll(PageRequest.unpaged(), page -> getAllSubmodels(filter, page));
    }

    /**
     * Lazily streams all submodels that match {@code filter}, fetching {@code pageSize} per request. Requires
     * SSP-001 to SSP-004.
     *
     * @param filter   semantic id and idShort
     * @param pageSize number of submodels requested per page
     * @return the stream of matching submodels
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      (from the terminal operation) on HTTP errors
     * @throws feign.RetryableException                (from the terminal operation) on transport errors (connection refused, timeouts)
     */
    public Stream<Submodel> streamAllSubmodels(SubmodelFilter filter, int pageSize) {
        Objects.requireNonNull(filter, "filter");
        require(GET_ALL_SUBMODELS);
        return Pages.streamAll(PageRequest.of(pageSize), page -> getAllSubmodels(filter, page));
    }

    /**
     * Returns one page of submodels in format "Metadata" (without elements). Requires SSP-001 to SSP-004.
     *
     * @param filter      semantic id and idShort; {@link SubmodelFilter#none()} for all
     * @param pageRequest page size and cursor; use {@link PageRequest#unpaged()} for server defaults
     * @return the page, including the cursor of the next page if there is one
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on HTTP errors
     * @throws feign.RetryableException                on transport errors (connection refused, timeouts)
     */
    public Page<Submodel> getAllSubmodelsMetadata(SubmodelFilter filter, PageRequest pageRequest) {
        Objects.requireNonNull(filter, "filter");
        Objects.requireNonNull(pageRequest, "pageRequest");
        require(GET_ALL_SUBMODELS_METADATA);
        return api.getAllSubmodelsMetadata(semanticIdParam(filter.semanticId()), filter.idShort(),
                pageRequest.limit(), pageRequest.cursor()).toPage();
    }

    /**
     * Returns one page of submodel values (format "ValueOnly", one object per submodel keyed by idShort). Requires
     * SSP-001 to SSP-004.
     *
     * @param filter      semantic id and idShort; {@link SubmodelFilter#none()} for all
     * @param pageRequest page size and cursor; use {@link PageRequest#unpaged()} for server defaults
     * @return the page, including the cursor of the next page if there is one
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on HTTP errors
     * @throws feign.RetryableException                on transport errors (connection refused, timeouts)
     */
    public Page<ValueOnly> getAllSubmodelsValue(SubmodelFilter filter, PageRequest pageRequest) {
        return getAllSubmodelsValue(filter, pageRequest, Modifiers.defaults());
    }

    /**
     * Like {@link #getAllSubmodelsValue(SubmodelFilter, PageRequest)}, with {@code level} and {@code extent}.
     *
     * @param filter      semantic id and idShort; {@link SubmodelFilter#none()} for all
     * @param pageRequest page size and cursor; use {@link PageRequest#unpaged()} for server defaults
     * @param modifiers   level and extent; both are allowed
     * @return the page, including the cursor of the next page if there is one
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on HTTP errors
     * @throws feign.RetryableException                on transport errors (connection refused, timeouts)
     */
    public Page<ValueOnly> getAllSubmodelsValue(SubmodelFilter filter, PageRequest pageRequest, Modifiers modifiers) {
        Objects.requireNonNull(filter, "filter");
        Objects.requireNonNull(pageRequest, "pageRequest");
        ModifierChecks.check(modifiers, "GET /submodels/$value", ALL_LEVELS, true);
        require(GET_ALL_SUBMODELS_VALUE_ONLY);
        return api.getAllSubmodelsValueOnly(semanticIdParam(filter.semanticId()), filter.idShort(),
                pageRequest.limit(), pageRequest.cursor(), modifiers.levelParameter(), modifiers.extentParameter())
                .toPage();
    }

    /**
     * Returns one page of model references to submodels. Requires SSP-001 or SSP-002.
     *
     * @param filter      semantic id and idShort; {@link SubmodelFilter#none()} for all
     * @param pageRequest page size and cursor; use {@link PageRequest#unpaged()} for server defaults
     * @return the page, including the cursor of the next page if there is one
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on HTTP errors
     * @throws feign.RetryableException                on transport errors (connection refused, timeouts)
     */
    public Page<Reference> getAllSubmodelsReference(SubmodelFilter filter, PageRequest pageRequest) {
        return getAllSubmodelsReference(filter, pageRequest, Modifiers.defaults());
    }

    /**
     * Like {@link #getAllSubmodelsReference(SubmodelFilter, PageRequest)}, with {@code level}.
     *
     * @param filter      semantic id and idShort; {@link SubmodelFilter#none()} for all
     * @param pageRequest page size and cursor; use {@link PageRequest#unpaged()} for server defaults
     * @param modifiers   level only; {@code extent} is rejected
     * @return the page, including the cursor of the next page if there is one
     * @throws IllegalArgumentException                if {@code extent} is set
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on HTTP errors
     * @throws feign.RetryableException                on transport errors (connection refused, timeouts)
     */
    public Page<Reference> getAllSubmodelsReference(SubmodelFilter filter, PageRequest pageRequest,
                                                    Modifiers modifiers) {
        Objects.requireNonNull(filter, "filter");
        Objects.requireNonNull(pageRequest, "pageRequest");
        ModifierChecks.check(modifiers, "GET /submodels/$reference", ALL_LEVELS, false);
        require(GET_ALL_SUBMODELS_REFERENCE);
        return api.getAllSubmodelsReference(semanticIdParam(filter.semanticId()), filter.idShort(),
                pageRequest.limit(), pageRequest.cursor(), modifiers.levelParameter()).toPage();
    }

    /**
     * Returns one page of the idShort paths of the elements of all submodels. Requires SSP-001 or SSP-002.
     *
     * @param filter      semantic id and idShort; {@link SubmodelFilter#none()} for all
     * @param pageRequest page size and cursor; use {@link PageRequest#unpaged()} for server defaults
     * @return the page, including the cursor of the next page if there is one
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on HTTP errors
     * @throws feign.RetryableException                on transport errors (connection refused, timeouts)
     */
    public Page<String> getAllSubmodelsPath(SubmodelFilter filter, PageRequest pageRequest) {
        return getAllSubmodelsPath(filter, pageRequest, Modifiers.defaults());
    }

    /**
     * Like {@link #getAllSubmodelsPath(SubmodelFilter, PageRequest)}, with {@code level}.
     *
     * @param filter      semantic id and idShort; {@link SubmodelFilter#none()} for all
     * @param pageRequest page size and cursor; use {@link PageRequest#unpaged()} for server defaults
     * @param modifiers   level only; {@code extent} is rejected
     * @return the page, including the cursor of the next page if there is one
     * @throws IllegalArgumentException                if {@code extent} is set
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on HTTP errors
     * @throws feign.RetryableException                on transport errors (connection refused, timeouts)
     */
    public Page<String> getAllSubmodelsPath(SubmodelFilter filter, PageRequest pageRequest, Modifiers modifiers) {
        Objects.requireNonNull(filter, "filter");
        Objects.requireNonNull(pageRequest, "pageRequest");
        ModifierChecks.check(modifiers, "GET /submodels/$path", ALL_LEVELS, false);
        require(GET_ALL_SUBMODELS_PATH);
        return api.getAllSubmodelsPath(semanticIdParam(filter.semanticId()), filter.idShort(), pageRequest.limit(),
                pageRequest.cursor(), modifiers.levelParameter()).toPage();
    }

    // --- Recent changes (SSP-001, V3.2) -----------------------------------------------------------

    /**
     * Returns one page of recently changed submodels ({@code GET /submodels/$recent-changes}). Requires SSP-001,
     * V3.2+.
     *
     * @param filter      semantic id and time bounds; {@link SubmodelRecentChangesFilter#none()} for all
     * @param pageRequest page size and cursor; use {@link PageRequest#unpaged()} for server defaults
     * @return the page, including the cursor of the next page if there is one
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on HTTP errors
     * @throws feign.RetryableException                on transport errors (connection refused, timeouts)
     */
    public Page<SubmodelRecentChange> getRecentlyChangedSubmodels(SubmodelRecentChangesFilter filter,
                                                                  PageRequest pageRequest) {
        Objects.requireNonNull(filter, "filter");
        Objects.requireNonNull(pageRequest, "pageRequest");
        require(GET_ALL_SUBMODEL_RECENT_CHANGES);
        return api.getAllSubmodelRecentChanges(semanticIdParam(filter.semanticId()),
                instantParam(filter.createdFrom()), instantParam(filter.updatedFrom()),
                pageRequest.limit(), pageRequest.cursor()).toPage();
    }

    /**
     * Lazily streams all recently changed submodels that match {@code filter}, fetching {@code pageSize} per
     * request. Requires SSP-001, V3.2+.
     *
     * @param filter   semantic id and time bounds
     * @param pageSize number of entries requested per page
     * @return the stream of changes
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      (from the terminal operation) on HTTP errors
     * @throws feign.RetryableException                (from the terminal operation) on transport errors (connection refused, timeouts)
     */
    public Stream<SubmodelRecentChange> streamAllRecentlyChangedSubmodels(SubmodelRecentChangesFilter filter,
                                                                          int pageSize) {
        Objects.requireNonNull(filter, "filter");
        require(GET_ALL_SUBMODEL_RECENT_CHANGES);
        return Pages.streamAll(PageRequest.of(pageSize), page -> getRecentlyChangedSubmodels(filter, page));
    }

    // --- Query (SSP-005, V3.1+) -------------------------------------------------------------------

    /**
     * Queries submodels with an AAS query. Requires SSP-005, V3.1+.
     *
     * @param query       the query to run
     * @param pageRequest page size and cursor; use {@link PageRequest#unpaged()} for server defaults
     * @return one page of results, which may contain submodels or only identifiers ({@code $select: "id"})
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on HTTP errors
     * @throws feign.RetryableException                on transport errors (connection refused, timeouts)
     */
    public QueryPage<Submodel> querySubmodels(AasQuery query, PageRequest pageRequest) {
        Objects.requireNonNull(query, "query");
        Objects.requireNonNull(pageRequest, "pageRequest");
        require(QUERY_SUBMODELS);
        return api.querySubmodels(pageRequest.limit(), pageRequest.cursor(), query).toQueryPage(Submodel.class);
    }

    // --- Signature (SSP-006, V3.2) ----------------------------------------------------------------

    /**
     * Returns the submodel as a signed JSON Web Signature in compact serialization
     * ({@code GET /submodels/{id}/$signed}). The client does not verify the signature. Requires SSP-006, V3.2+.
     *
     * <p>A 404 is thrown as a plain {@link NotFoundException}, not as {@link SubmodelNotFoundException}: it may
     * mean that the submodel does not exist, but also that the server does not implement this endpoint (BaSyx
     * milestone-15 answers 404 for every {@code $signed} request).
     *
     * @param submodelId identifier of the submodel (not encoded)
     * @return the JWS as sent by the server
     * @throws NotFoundException                       on 404 (see above)
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on other HTTP errors
     * @throws feign.RetryableException                on transport errors (connection refused, timeouts)
     */
    public String getSignedSubmodel(String submodelId) {
        var encoded = IdEncoder.encode(checkId(submodelId));
        require(GET_SUBMODEL_BY_ID_SIGNED);
        return api.getSubmodelByIdSigned(encoded);
    }

    /**
     * Replaces a submodel through the Signature profile ({@code PUT /submodels/{id}/$signed}; the body is a plain
     * JSON submodel). Requires SSP-006, V3.2+.
     *
     * <p>A 404 is thrown as a plain {@link NotFoundException}, not as {@link SubmodelNotFoundException}: it may
     * mean that the submodel does not exist, but also that the server does not implement this endpoint (BaSyx
     * milestone-15 answers 404 for every {@code $signed} request).
     *
     * @param submodel the new submodel; its id selects the submodel to replace
     * @throws NotFoundException                       on 404 (see above)
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on other HTTP errors
     * @throws feign.RetryableException                on transport errors (connection refused, timeouts)
     */
    public void putSignedSubmodel(Submodel submodel) {
        var id = checkId(Objects.requireNonNull(submodel, "submodel").getId());
        require(PUT_SUBMODEL_BY_ID_SIGNED);
        api.putSubmodelByIdSigned(IdEncoder.encode(id), submodel);
    }

    /**
     * Updates a submodel through the Signature profile ({@code PATCH /submodels/{id}/$signed}). Requires SSP-006,
     * V3.2+. The spec's optional {@code level} parameter of this request is not modelled (never sent).
     *
     * <p>A 404 is thrown as a plain {@link NotFoundException}, not as {@link SubmodelNotFoundException}: it may
     * mean that the submodel does not exist, but also that the server does not implement this endpoint (BaSyx
     * milestone-15 answers 404 for every {@code $signed} request).
     *
     * @param submodel the changes; its id selects the submodel to update
     * @throws NotFoundException                       on 404 (see above)
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on other HTTP errors
     * @throws feign.RetryableException                on transport errors (connection refused, timeouts)
     */
    public void patchSignedSubmodel(Submodel submodel) {
        var id = checkId(Objects.requireNonNull(submodel, "submodel").getId());
        require(PATCH_SUBMODEL_BY_ID_SIGNED);
        api.patchSubmodelByIdSigned(IdEncoder.encode(id), submodel);
    }

    /**
     * Deletes a submodel through the Signature profile ({@code DELETE /submodels/{id}/$signed}). Requires SSP-006,
     * V3.2+.
     *
     * <p>A 404 is thrown as a plain {@link NotFoundException}, not as {@link SubmodelNotFoundException}: it may
     * mean that the submodel does not exist, but also that the server does not implement this endpoint (BaSyx
     * milestone-15 answers 404 for every {@code $signed} request).
     *
     * @param submodelId identifier of the submodel (not encoded)
     * @throws NotFoundException                       on 404 (see above)
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on other HTTP errors
     * @throws feign.RetryableException                on transport errors (connection refused, timeouts)
     */
    public void deleteSignedSubmodel(String submodelId) {
        var encoded = IdEncoder.encode(checkId(submodelId));
        require(DELETE_SUBMODEL_BY_ID_SIGNED);
        api.deleteSubmodelByIdSigned(encoded);
    }

    // --- History (SSP-007, V3.2) ------------------------------------------------------------------

    /**
     * Returns the submodel as it was at {@code date} ({@code GET /submodels/{id}/$history}). Requires SSP-007, V3.2+.
     *
     * <p>A 404 is thrown as a plain {@link NotFoundException}, not as {@link SubmodelNotFoundException}: it may
     * mean that the submodel does not exist, that it has no version at {@code date}, or that the server does not
     * implement this endpoint (BaSyx milestone-15 answers 404 for every {@code $history} request).
     *
     * @param submodelId identifier of the submodel (not encoded)
     * @param date       the point in time
     * @return the submodel at that time
     * @throws NotFoundException                       on 404 (see above)
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on other HTTP errors
     * @throws feign.RetryableException                on transport errors (connection refused, timeouts)
     */
    public Submodel getSubmodelAtDate(String submodelId, Instant date) {
        return getSubmodelAtDate(submodelId, date, Modifiers.defaults());
    }

    /**
     * Like {@link #getSubmodelAtDate(String, Instant)}, with {@code level} and {@code extent}.
     *
     * <p>A 404 is thrown as a plain {@link NotFoundException}, not as {@link SubmodelNotFoundException}: it may
     * mean that the submodel does not exist, that it has no version at {@code date}, or that the server does not
     * implement this endpoint (BaSyx milestone-15 answers 404 for every {@code $history} request).
     *
     * @param submodelId identifier of the submodel (not encoded)
     * @param date       the point in time
     * @param modifiers  level and extent; both are allowed
     * @return the submodel at that time
     * @throws NotFoundException                       on 404 (see above)
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on other HTTP errors
     * @throws feign.RetryableException                on transport errors (connection refused, timeouts)
     */
    public Submodel getSubmodelAtDate(String submodelId, Instant date, Modifiers modifiers) {
        var encoded = IdEncoder.encode(checkId(submodelId));
        Objects.requireNonNull(date, "date");
        ModifierChecks.check(modifiers, "GET /submodels/{id}/$history", ALL_LEVELS, true);
        require(GET_SUBMODEL_BY_ID_AND_DATE);
        return api.getSubmodelByIdAndDate(encoded, date.toString(), modifiers.levelParameter(),
                modifiers.extentParameter());
    }

    // --- Serialization ----------------------------------------------------------------------------

    /**
     * Generates a serialization ({@code GET /serialization}) of the given shells and submodels. Requires SSP-001 to
     * SSP-004.
     *
     * @param aasIds                     shell identifiers (not encoded); may be empty
     * @param submodelIds                submodel identifiers (not encoded); may be empty
     * @param includeConceptDescriptions whether to include the concept descriptions
     * @param format                     JSON, XML or AASX; selects the {@code Accept} header for the API version
     * @return the serialization with the server's content type
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on HTTP errors
     * @throws feign.RetryableException                on transport errors (connection refused, timeouts)
     */
    public Attachment generateSerialization(List<String> aasIds, List<String> submodelIds,
                                            boolean includeConceptDescriptions, SerializationFormat format) {
        var encodedAasIds = encodeAll(Objects.requireNonNull(aasIds, "aasIds"));
        var encodedSubmodelIds = encodeAll(Objects.requireNonNull(submodelIds, "submodelIds"));
        Objects.requireNonNull(format, "format");
        require(GENERATE_SERIALIZATION_BY_IDS);
        return serializationApi.generateSerialization(encodedAasIds, encodedSubmodelIds, includeConceptDescriptions,
                format.mediaType(apiVersion()));
    }

    // --- Helpers ----------------------------------------------------------------------------------

    private static List<String> encodeAll(List<String> ids) {
        return ids.isEmpty() ? null : ids.stream().map(IdEncoder::encode).toList();
    }

    private static String semanticIdParam(String semanticId) {
        return semanticId == null ? null : IdEncoder.encode(semanticId);
    }

    private static String instantParam(Instant instant) {
        return instant == null ? null : instant.toString();
    }

    private static String checkId(String id) {
        Objects.requireNonNull(id, "submodelId");
        if (id.isBlank()) {
            throw new IllegalArgumentException("submodelId must not be blank");
        }
        return id;
    }

    private static <T> T onSubmodel(String submodelId, Supplier<T> call) {
        try {
            return call.get();
        } catch (SubmodelNotFoundException e) {
            throw e;
        } catch (NotFoundException e) {
            throw new SubmodelNotFoundException(submodelId, e);
        }
    }

    // --- Builder ----------------------------------------------------------------------------------

    /**
     * Builder for {@link SubmodelRepositoryClient}. Configure the profile, API version, authentication and HTTP
     * options through the inherited methods, then call {@link #build()}.
     */
    public static final class Builder
            extends AbstractAasClientBuilder<SubmodelRepositoryProfile, Builder, SubmodelRepositoryClient> {

        private Builder(String baseUrl) {
            super(baseUrl);
        }

        @Override
        protected Builder self() {
            return this;
        }

        /** Creates the client; with {@code detectProfile()} configured, this queries {@code /description}. */
        @Override
        public SubmodelRepositoryClient build() {
            return new SubmodelRepositoryClient(config());
        }
    }
}
