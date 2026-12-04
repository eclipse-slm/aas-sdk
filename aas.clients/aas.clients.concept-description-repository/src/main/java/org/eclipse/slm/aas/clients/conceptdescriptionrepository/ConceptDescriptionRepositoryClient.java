package org.eclipse.slm.aas.clients.conceptdescriptionrepository;

import org.eclipse.slm.aas.core.profile.ConceptDescriptionRepositoryProfile;
import org.eclipse.slm.aas.core.profile.ConceptDescriptionRepositoryOperation;
import org.eclipse.digitaltwin.aas4j.v3.model.ConceptDescription;
import org.eclipse.digitaltwin.aas4j.v3.model.Reference;
import org.eclipse.slm.aas.core.attachment.Attachment;
import org.eclipse.slm.aas.clients.core.client.AbstractAasClient;
import org.eclipse.slm.aas.clients.core.client.AbstractAasClientBuilder;
import org.eclipse.slm.aas.clients.core.error.AasClientException;
import org.eclipse.slm.aas.clients.core.error.ConflictException;
import org.eclipse.slm.aas.clients.core.error.NotFoundException;
import org.eclipse.slm.aas.clients.core.http.AasClientConfig;
import org.eclipse.slm.aas.clients.core.http.AasFeignClientFactory;
import org.eclipse.slm.aas.core.id.IdEncoder;
import org.eclipse.slm.aas.core.paging.Page;
import org.eclipse.slm.aas.core.paging.PageRequest;
import org.eclipse.slm.aas.core.paging.Pages;
import org.eclipse.slm.aas.clients.core.profile.OperationNotSupportedByProfileException;
import org.eclipse.slm.aas.core.query.AasQuery;
import org.eclipse.slm.aas.core.query.QueryPage;
import org.eclipse.slm.aas.clients.core.serialization.SerializationApi;
import org.eclipse.slm.aas.core.serialization.SerializationFormat;

import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Supplier;
import java.util.stream.Stream;

import static org.eclipse.slm.aas.core.profile.ConceptDescriptionRepositoryOperation.*;

/**
 * Client for the AAS Concept Description Repository Service API (V3.0 - V3.2, profiles SSP-001 Full, SSP-002
 * Query and SSP-003 Signature).
 *
 * <p>Every operation first checks that the active profile supports it and throws
 * {@link OperationNotSupportedByProfileException} without sending a request otherwise. Identifiers passed to this
 * client are raw; Base64URL encoding is done internally. HTTP errors are mapped to subclasses of
 * {@link AasClientException}; a 404 for one concept description is a {@link ConceptDescriptionNotFoundException}.
 * Instances are thread-safe.
 *
 * <pre>{@code
 * var repository = ConceptDescriptionRepositoryClient.builder("http://localhost:8081").detectProfile().build();
 * repository.upsertConceptDescription(conceptDescription);
 * Optional<ConceptDescription> cd = repository.findConceptDescription("0173-1#02-AAA123#001");
 * }</pre>
 */
public class ConceptDescriptionRepositoryClient extends AbstractAasClient {

    private final ConceptDescriptionRepositoryApi api;
    private final SerializationApi serializationApi;

    ConceptDescriptionRepositoryClient(AasClientConfig config) {
        // the IDTA defines no read profile for this service: detection may take the version of other profiles
        super(config, List.of(ConceptDescriptionRepositoryProfile.values()), true);
        this.api = AasFeignClientFactory.create(ConceptDescriptionRepositoryApi.class, config);
        this.serializationApi = AasFeignClientFactory.create(SerializationApi.class, config);
    }

    /**
     * Starts building a client.
     *
     * @param baseUrl base URL of the repository, including an optional path prefix such as
     *                {@code http://host:8081/api/v3.0}; the concept descriptions are at
     *                {@code {baseUrl}/concept-descriptions}
     * @return a new builder
     */
    public static Builder builder(String baseUrl) {
        return new Builder(baseUrl);
    }

    // --- One concept description ------------------------------------------------------------------

    /**
     * Returns a concept description. Requires SSP-001.
     *
     * @param conceptDescriptionId identifier of the concept description (not encoded)
     * @return the concept description
     * @throws ConceptDescriptionNotFoundException     if the repository has no concept description with this id
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on other HTTP errors
     * @throws feign.RetryableException                on transport errors (connection refused, timeouts)
     */
    public ConceptDescription getConceptDescription(String conceptDescriptionId) {
        var encoded = IdEncoder.encode(checkId(conceptDescriptionId));
        require(GET_CONCEPT_DESCRIPTION_BY_ID);
        return onConceptDescription(conceptDescriptionId, () -> api.getConceptDescriptionById(encoded));
    }

    /**
     * Like {@link #getConceptDescription(String)}, but returns empty on 404. Other errors are thrown.
     *
     * @param conceptDescriptionId identifier of the concept description (not encoded)
     * @return the concept description, or empty if the repository answered 404
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on HTTP errors other than 404
     * @throws feign.RetryableException                on transport errors (connection refused, timeouts)
     */
    public Optional<ConceptDescription> findConceptDescription(String conceptDescriptionId) {
        try {
            return Optional.of(getConceptDescription(conceptDescriptionId));
        } catch (ConceptDescriptionNotFoundException e) {
            return Optional.empty();
        }
    }

    /**
     * Creates a concept description. Requires SSP-001.
     *
     * @param conceptDescription the concept description to create
     * @return the concept description as represented by the server
     * @throws ConflictException                       if a concept description with this id already exists
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on other HTTP errors
     * @throws feign.RetryableException                on transport errors (connection refused, timeouts)
     */
    public ConceptDescription postConceptDescription(ConceptDescription conceptDescription) {
        Objects.requireNonNull(conceptDescription, "conceptDescription");
        require(POST_CONCEPT_DESCRIPTION);
        return api.postConceptDescription(conceptDescription);
    }

    /**
     * Replaces the concept description with the id of {@code conceptDescription}. V3.1+ servers may create it if
     * missing; V3.0 servers (and BaSyx milestone-15) answer 404. Requires SSP-001.
     *
     * @param conceptDescription the new concept description; its id selects the one to replace
     * @throws ConceptDescriptionNotFoundException     on 404
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on other HTTP errors
     * @throws feign.RetryableException                on transport errors (connection refused, timeouts)
     */
    public void putConceptDescription(ConceptDescription conceptDescription) {
        var id = checkId(Objects.requireNonNull(conceptDescription, "conceptDescription").getId());
        require(PUT_CONCEPT_DESCRIPTION_BY_ID);
        onConceptDescription(id, () -> {
            api.putConceptDescriptionById(IdEncoder.encode(id), conceptDescription);
            return null;
        });
    }

    /**
     * Creates the concept description with POST, or replaces it with PUT if it already exists (409). Works with
     * V3.0 servers. Requires SSP-001; both operations are checked before the first request.
     *
     * <p>After a successful POST the result is the server's representation; after the PUT fallback it is the given
     * {@code conceptDescription} itself, because PUT answers 204 without a body.
     *
     * @param conceptDescription the concept description to create or replace
     * @return the server's representation (POST path) or {@code conceptDescription} (PUT path)
     * @throws ConceptDescriptionNotFoundException     if the PUT fallback answers 404, e.g. after a concurrent delete
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on other HTTP errors
     * @throws feign.RetryableException                on transport errors (connection refused, timeouts)
     */
    public ConceptDescription upsertConceptDescription(ConceptDescription conceptDescription) {
        checkId(Objects.requireNonNull(conceptDescription, "conceptDescription").getId());
        require(POST_CONCEPT_DESCRIPTION);
        require(PUT_CONCEPT_DESCRIPTION_BY_ID);
        try {
            return api.postConceptDescription(conceptDescription);
        } catch (ConflictException e) {
            putConceptDescription(conceptDescription);
            return conceptDescription;
        }
    }

    /**
     * Deletes a concept description. Requires SSP-001.
     *
     * @param conceptDescriptionId identifier of the concept description (not encoded)
     * @throws ConceptDescriptionNotFoundException     on 404
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on other HTTP errors
     * @throws feign.RetryableException                on transport errors (connection refused, timeouts)
     */
    public void deleteConceptDescription(String conceptDescriptionId) {
        var encoded = IdEncoder.encode(checkId(conceptDescriptionId));
        require(DELETE_CONCEPT_DESCRIPTION_BY_ID);
        onConceptDescription(conceptDescriptionId, () -> {
            api.deleteConceptDescriptionById(encoded);
            return null;
        });
    }

    // --- All concept descriptions -----------------------------------------------------------------

    /**
     * Returns one page of concept descriptions without filter. Requires SSP-001.
     *
     * @param pageRequest page size and cursor; use {@link PageRequest#unpaged()} for server defaults
     * @return the page, including the cursor of the next page if there is one
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on HTTP errors
     * @throws feign.RetryableException                on transport errors (connection refused, timeouts)
     */
    public Page<ConceptDescription> getAllConceptDescriptions(PageRequest pageRequest) {
        return getAllConceptDescriptions(ConceptDescriptionFilter.none(), pageRequest);
    }

    /**
     * Returns one page of the concept descriptions that match {@code filter}. Requires SSP-001.
     *
     * @param filter      idShort, {@code isCaseOf} and data specification; {@link ConceptDescriptionFilter#none()}
     *                    for all
     * @param pageRequest page size and cursor; use {@link PageRequest#unpaged()} for server defaults
     * @return the page, including the cursor of the next page if there is one
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on HTTP errors
     * @throws feign.RetryableException                on transport errors (connection refused, timeouts)
     */
    public Page<ConceptDescription> getAllConceptDescriptions(ConceptDescriptionFilter filter,
                                                              PageRequest pageRequest) {
        Objects.requireNonNull(filter, "filter");
        Objects.requireNonNull(pageRequest, "pageRequest");
        require(GET_ALL_CONCEPT_DESCRIPTIONS);
        return api.getAllConceptDescriptions(filter.idShort(), referenceParam(filter.isCaseOf()),
                referenceParam(filter.dataSpecificationRef()), pageRequest.limit(), pageRequest.cursor()).toPage();
    }

    /**
     * Lazily streams all concept descriptions using the server's default page size. Requires SSP-001.
     *
     * @return the stream of all concept descriptions
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      (from the terminal operation) on HTTP errors
     * @throws feign.RetryableException                (from the terminal operation) on transport errors (connection refused, timeouts)
     */
    public Stream<ConceptDescription> streamAllConceptDescriptions() {
        return streamAllConceptDescriptions(ConceptDescriptionFilter.none());
    }

    /**
     * Lazily streams all concept descriptions, fetching {@code pageSize} per request. Requires SSP-001.
     *
     * @param pageSize number of concept descriptions requested per page
     * @return the stream of all concept descriptions
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      (from the terminal operation) on HTTP errors
     * @throws feign.RetryableException                (from the terminal operation) on transport errors (connection refused, timeouts)
     */
    public Stream<ConceptDescription> streamAllConceptDescriptions(int pageSize) {
        return streamAllConceptDescriptions(ConceptDescriptionFilter.none(), pageSize);
    }

    /**
     * Lazily streams all concept descriptions that match {@code filter}, using the server's default page size.
     * Requires SSP-001.
     *
     * @param filter idShort, {@code isCaseOf} and data specification
     * @return the stream of matching concept descriptions
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      (from the terminal operation) on HTTP errors
     * @throws feign.RetryableException                (from the terminal operation) on transport errors (connection refused, timeouts)
     */
    public Stream<ConceptDescription> streamAllConceptDescriptions(ConceptDescriptionFilter filter) {
        Objects.requireNonNull(filter, "filter");
        require(GET_ALL_CONCEPT_DESCRIPTIONS);
        return Pages.streamAll(PageRequest.unpaged(), page -> getAllConceptDescriptions(filter, page));
    }

    /**
     * Lazily streams all concept descriptions that match {@code filter}, fetching {@code pageSize} per request.
     * Requires SSP-001.
     *
     * @param filter   idShort, {@code isCaseOf} and data specification
     * @param pageSize number of concept descriptions requested per page
     * @return the stream of matching concept descriptions
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      (from the terminal operation) on HTTP errors
     * @throws feign.RetryableException                (from the terminal operation) on transport errors (connection refused, timeouts)
     */
    public Stream<ConceptDescription> streamAllConceptDescriptions(ConceptDescriptionFilter filter, int pageSize) {
        Objects.requireNonNull(filter, "filter");
        require(GET_ALL_CONCEPT_DESCRIPTIONS);
        return Pages.streamAll(PageRequest.of(pageSize), page -> getAllConceptDescriptions(filter, page));
    }

    // --- Recent changes (SSP-001, V3.2) -----------------------------------------------------------

    /**
     * Returns one page of recently changed concept descriptions ({@code GET /concept-descriptions/$recent-changes}).
     * Requires SSP-001, V3.2+.
     *
     * @param filter      time bounds; {@link ConceptDescriptionRecentChangesFilter#none()} for all
     * @param pageRequest page size and cursor; use {@link PageRequest#unpaged()} for server defaults
     * @return the page, including the cursor of the next page if there is one
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on HTTP errors
     * @throws feign.RetryableException                on transport errors (connection refused, timeouts)
     */
    public Page<ConceptDescriptionRecentChange> getRecentlyChangedConceptDescriptions(
            ConceptDescriptionRecentChangesFilter filter, PageRequest pageRequest) {
        Objects.requireNonNull(filter, "filter");
        Objects.requireNonNull(pageRequest, "pageRequest");
        require(GET_ALL_CONCEPT_DESCRIPTION_RECENT_CHANGES);
        return api.getAllConceptDescriptionRecentChanges(instantParam(filter.createdFrom()),
                instantParam(filter.updatedFrom()), pageRequest.limit(), pageRequest.cursor()).toPage();
    }

    /**
     * Lazily streams all recently changed concept descriptions that match {@code filter}, fetching {@code pageSize}
     * per request. Requires SSP-001, V3.2+.
     *
     * @param filter   time bounds
     * @param pageSize number of entries requested per page
     * @return the stream of changes
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      (from the terminal operation) on HTTP errors
     * @throws feign.RetryableException                (from the terminal operation) on transport errors (connection refused, timeouts)
     */
    public Stream<ConceptDescriptionRecentChange> streamAllRecentlyChangedConceptDescriptions(
            ConceptDescriptionRecentChangesFilter filter, int pageSize) {
        Objects.requireNonNull(filter, "filter");
        require(GET_ALL_CONCEPT_DESCRIPTION_RECENT_CHANGES);
        return Pages.streamAll(PageRequest.of(pageSize), page -> getRecentlyChangedConceptDescriptions(filter, page));
    }

    // --- Query (SSP-002, V3.1+) -------------------------------------------------------------------

    /**
     * Queries concept descriptions with an AAS query. Requires SSP-002, V3.1+.
     *
     * @param query       the query to run
     * @param pageRequest page size and cursor; use {@link PageRequest#unpaged()} for server defaults
     * @return one page of results, which may contain concept descriptions or only identifiers
     *         ({@code $select: "id"})
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on HTTP errors
     * @throws feign.RetryableException                on transport errors (connection refused, timeouts)
     */
    public QueryPage<ConceptDescription> queryConceptDescriptions(AasQuery query, PageRequest pageRequest) {
        Objects.requireNonNull(query, "query");
        Objects.requireNonNull(pageRequest, "pageRequest");
        require(QUERY_CONCEPT_DESCRIPTIONS);
        return api.queryConceptDescriptions(pageRequest.limit(), pageRequest.cursor(), query)
                .toQueryPage(ConceptDescription.class);
    }

    // --- Signature (SSP-003, V3.2) ----------------------------------------------------------------

    /**
     * Returns the concept description as a signed JSON Web Signature in compact serialization
     * ({@code GET /concept-descriptions/{id}/$signed}). The client does not verify the signature. Requires SSP-003,
     * V3.2+.
     *
     * <p>A 404 is thrown as a plain {@link NotFoundException}, not as {@link ConceptDescriptionNotFoundException}:
     * it may mean that the concept description does not exist, but also that the server does not implement this
     * endpoint (BaSyx milestone-15 answers 404 for every {@code $signed} request).
     *
     * @param conceptDescriptionId identifier of the concept description (not encoded)
     * @return the JWS as sent by the server
     * @throws NotFoundException                       on 404 (see above)
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on other HTTP errors
     * @throws feign.RetryableException                on transport errors (connection refused, timeouts)
     */
    public String getSignedConceptDescription(String conceptDescriptionId) {
        var encoded = IdEncoder.encode(checkId(conceptDescriptionId));
        require(GET_CONCEPT_DESCRIPTION_BY_ID_SIGNED);
        return api.getConceptDescriptionByIdSigned(encoded);
    }

    // --- Serialization ----------------------------------------------------------------------------

    /**
     * Generates a serialization ({@code GET /serialization}) of the given shells and submodels. Requires SSP-001.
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

    private static String referenceParam(Reference reference) {
        return reference == null ? null : IdEncoder.encodeReference(reference);
    }

    private static String instantParam(Instant instant) {
        return instant == null ? null : instant.toString();
    }

    private static String checkId(String id) {
        Objects.requireNonNull(id, "conceptDescriptionId");
        if (id.isBlank()) {
            throw new IllegalArgumentException("conceptDescriptionId must not be blank");
        }
        return id;
    }

    private static <T> T onConceptDescription(String conceptDescriptionId, Supplier<T> call) {
        try {
            return call.get();
        } catch (ConceptDescriptionNotFoundException e) {
            throw e;
        } catch (NotFoundException e) {
            throw new ConceptDescriptionNotFoundException(conceptDescriptionId, e);
        }
    }

    // --- Builder ----------------------------------------------------------------------------------

    /**
     * Builder for {@link ConceptDescriptionRepositoryClient}. Configure the profile, API version, authentication and
     * HTTP options through the inherited methods, then call {@link #build()}.
     */
    public static final class Builder extends AbstractAasClientBuilder<ConceptDescriptionRepositoryProfile, Builder,
            ConceptDescriptionRepositoryClient> {

        private Builder(String baseUrl) {
            super(baseUrl);
        }

        @Override
        protected Builder self() {
            return this;
        }

        /** Creates the client; with {@code detectProfile()} configured, this queries {@code /description}. */
        @Override
        public ConceptDescriptionRepositoryClient build() {
            return new ConceptDescriptionRepositoryClient(config());
        }
    }
}
