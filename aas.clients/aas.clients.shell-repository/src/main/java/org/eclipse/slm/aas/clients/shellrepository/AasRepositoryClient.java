package org.eclipse.slm.aas.clients.shellrepository;

import org.eclipse.slm.aas.core.profile.AasRepositoryProfile;
import org.eclipse.slm.aas.core.profile.AasRepositoryOperation;
import org.eclipse.digitaltwin.aas4j.v3.model.AssetAdministrationShell;
import org.eclipse.digitaltwin.aas4j.v3.model.Reference;
import org.eclipse.digitaltwin.aas4j.v3.model.SpecificAssetId;
import org.eclipse.slm.aas.core.attachment.Attachment;
import org.eclipse.slm.aas.clients.core.client.AbstractAasClient;
import org.eclipse.slm.aas.clients.core.client.AbstractAasClientBuilder;
import org.eclipse.slm.aas.clients.core.error.AasClientException;
import org.eclipse.slm.aas.clients.core.error.ConflictException;
import org.eclipse.slm.aas.clients.core.error.NotFoundException;
import org.eclipse.slm.aas.clients.core.http.AasClientConfig;
import org.eclipse.slm.aas.clients.core.http.AasFeignClientFactory;
import org.eclipse.slm.aas.core.http.IdEncoder;
import org.eclipse.slm.aas.core.paging.Page;
import org.eclipse.slm.aas.core.paging.PageRequest;
import org.eclipse.slm.aas.core.paging.Pages;
import org.eclipse.slm.aas.clients.core.profile.ActiveProfiles;
import org.eclipse.slm.aas.clients.core.profile.OperationNotSupportedByProfileException;
import org.eclipse.slm.aas.core.query.AasQuery;
import org.eclipse.slm.aas.core.query.QueryPage;
import org.eclipse.slm.aas.clients.core.serialization.SerializationApi;
import org.eclipse.slm.aas.core.serialization.SerializationFormat;
import org.eclipse.slm.aas.clients.shellservice.AasServiceClient;
import org.eclipse.slm.aas.core.profile.AasServiceOperation;

import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Supplier;
import java.util.stream.Stream;

import static org.eclipse.slm.aas.core.profile.AasRepositoryOperation.*;

/**
 * Client for the Asset Administration Shell Repository Service API (V3.0 - V3.2, profiles SSP-001 Full to SSP-006
 * History).
 *
 * <p>The repository's own operations (listing, creating and deleting shells, query, recent changes, signed and
 * historic shells, serialization) are methods of this client. Everything below {@code /shells/{id}} is the AAS
 * Service API: {@link #shell(String)} returns an {@link AasServiceClient} bound to that path, whose
 * {@link AasServiceClient#submodel(String)} reaches {@code /shells/{id}/submodels/{id}}. The bound clients check
 * their operations against {@link AasRepositoryProfile#shellProfile()} of the active profiles. The shortcuts
 * {@link #getShell(String)}, {@link #findShell(String)}, {@link #putShell(AssetAdministrationShell)} and
 * {@link #upsertShell(AssetAdministrationShell)} use the bound client and map a 404 to
 * {@link ShellNotFoundException}.
 *
 * <p>Every operation first checks that the active profile supports it and throws
 * {@link OperationNotSupportedByProfileException} without sending a request otherwise. Identifiers passed to this
 * client are raw; Base64URL encoding is done internally. HTTP errors are mapped to subclasses of
 * {@link AasClientException}. Instances are thread-safe.
 *
 * <pre>{@code
 * var repository = AasRepositoryClient.builder("http://localhost:8081").detectProfile().build();
 * repository.postShell(shell);
 * repository.shell(shell.getId()).postSubmodelReference(submodelReference);
 * }</pre>
 */
public class AasRepositoryClient extends AbstractAasClient {

    private final AasRepositoryApi api;
    private final SerializationApi serializationApi;

    AasRepositoryClient(AasClientConfig config) {
        super(config, List.of(AasRepositoryProfile.values()));
        this.api = AasFeignClientFactory.create(AasRepositoryApi.class, config);
        this.serializationApi = AasFeignClientFactory.create(SerializationApi.class, config);
    }

    /**
     * Starts building a client.
     *
     * @param baseUrl base URL of the repository, including an optional path prefix such as
     *                {@code http://host:8081/api/v3.0}; the shells are at {@code {baseUrl}/shells}
     * @return a new builder
     */
    public static Builder builder(String baseUrl) {
        return new Builder(baseUrl);
    }

    // --- One shell: the AAS Service API ---------------------------------------------------------

    /**
     * Returns a client for the AAS Service API of one shell, at {@code {baseUrl}/shells/{Base64URL(aasId)}}. No
     * request is sent. The returned client shares this client's configuration and checks its operations against the
     * {@link AasRepositoryProfile#shellProfile()} of the active profiles; an unrestricted client returns an
     * unrestricted one. Its {@link AasServiceClient#submodel(String)} reaches the submodels of the shell.
     *
     * @param aasId identifier of the shell (not encoded)
     * @return the bound AAS Service client
     */
    public AasServiceClient shell(String aasId) {
        var encoded = IdEncoder.encode(checkId(aasId));
        return AasServiceClient.boundTo(config(), "/shells/" + encoded, shellProfiles());
    }

    private ActiveProfiles shellProfiles() {
        var active = activeProfiles();
        if (active.isUnrestricted()) {
            return ActiveProfiles.unrestricted(active.apiVersion());
        }
        return ActiveProfiles.of(active.apiVersion(), active.profiles().stream()
                .map(p -> ((AasRepositoryProfile) p).shellProfile())
                .distinct()
                .toList());
    }

    /**
     * Returns a shell ({@code GET /shells/{id}}) through {@link #shell(String)}. Requires SSP-001, SSP-002 or SSP-005.
     *
     * @param aasId identifier of the shell (not encoded)
     * @return the shell
     * @throws ShellNotFoundException                  if the repository has no shell with this id
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on other HTTP errors
     * @throws feign.RetryableException                on transport errors (connection refused, timeouts)
     */
    public AssetAdministrationShell getShell(String aasId) {
        var bound = shell(aasId);
        return onShell(aasId, bound::getAssetAdministrationShell);
    }

    /**
     * Like {@link #getShell(String)}, but returns empty on 404. Other errors are thrown.
     *
     * @param aasId identifier of the shell (not encoded)
     * @return the shell, or empty if the repository answered 404
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on HTTP errors other than 404
     * @throws feign.RetryableException                on transport errors (connection refused, timeouts)
     */
    public Optional<AssetAdministrationShell> findShell(String aasId) {
        try {
            return Optional.of(getShell(aasId));
        } catch (ShellNotFoundException e) {
            return Optional.empty();
        }
    }

    /**
     * Replaces the shell with the id of {@code shell} ({@code PUT /shells/{id}}) through {@link #shell(String)}.
     * V3.1+ servers may create it if missing; V3.0 servers (and BaSyx milestone-15) answer 404. Requires SSP-001 or
     * SSP-005.
     *
     * @param shell the new shell; its id selects the shell to replace
     * @throws ShellNotFoundException                  on 404
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on other HTTP errors
     * @throws feign.RetryableException                on transport errors (connection refused, timeouts)
     */
    public void putShell(AssetAdministrationShell shell) {
        var id = checkId(Objects.requireNonNull(shell, "shell").getId());
        var bound = shell(id);
        onShell(id, () -> {
            bound.putAssetAdministrationShell(shell);
            return null;
        });
    }

    /**
     * Creates the shell with POST, or replaces it with PUT if it already exists (409). Works with V3.0 servers.
     * Requires SSP-001; both operations are checked before the first request.
     *
     * <p>After a successful POST the result is the server's representation; after the PUT fallback it is the given
     * {@code shell} itself, because PUT answers 204 without a body.
     *
     * @param shell the shell to create or replace
     * @return the server's representation (POST path) or {@code shell} (PUT path)
     * @throws ShellNotFoundException                  if the PUT fallback answers 404, e.g. after a concurrent delete
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on other HTTP errors
     * @throws feign.RetryableException                on transport errors (connection refused, timeouts)
     */
    public AssetAdministrationShell upsertShell(AssetAdministrationShell shell) {
        var id = checkId(Objects.requireNonNull(shell, "shell").getId());
        require(POST_ASSET_ADMINISTRATION_SHELL);
        shell(id).activeProfiles().require(AasServiceOperation.PUT_ASSET_ADMINISTRATION_SHELL);
        try {
            return api.postAssetAdministrationShell(shell);
        } catch (ConflictException e) {
            putShell(shell);
            return shell;
        }
    }

    // --- Repository: write ------------------------------------------------------------------------

    /**
     * Creates a shell. Requires SSP-001.
     *
     * @param shell the shell to create
     * @return the shell as represented by the server
     * @throws ConflictException                       if a shell with this id already exists
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on other HTTP errors
     * @throws feign.RetryableException                on transport errors (connection refused, timeouts)
     */
    public AssetAdministrationShell postShell(AssetAdministrationShell shell) {
        Objects.requireNonNull(shell, "shell");
        require(POST_ASSET_ADMINISTRATION_SHELL);
        return api.postAssetAdministrationShell(shell);
    }

    /**
     * Deletes a shell. The submodels it references are not deleted (they live in the Submodel Repository). Requires
     * SSP-001 or SSP-005.
     *
     * @param aasId identifier of the shell (not encoded)
     * @throws ShellNotFoundException                  on 404
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on other HTTP errors
     * @throws feign.RetryableException                on transport errors (connection refused, timeouts)
     */
    public void deleteShell(String aasId) {
        var encoded = IdEncoder.encode(checkId(aasId));
        require(DELETE_ASSET_ADMINISTRATION_SHELL_BY_ID);
        onShell(aasId, () -> {
            api.deleteAssetAdministrationShellById(encoded);
            return null;
        });
    }

    // --- Repository: read -------------------------------------------------------------------------

    /**
     * Returns one page of shells without filter. Requires SSP-001 or SSP-002.
     *
     * @param pageRequest page size and cursor; use {@link PageRequest#unpaged()} for server defaults
     * @return the page, including the cursor of the next page if there is one
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on HTTP errors
     * @throws feign.RetryableException                on transport errors (connection refused, timeouts)
     */
    public Page<AssetAdministrationShell> getAllShells(PageRequest pageRequest) {
        return getAllShells(ShellFilter.none(), pageRequest);
    }

    /**
     * Returns one page of the shells that match {@code filter}. Requires SSP-001 or SSP-002.
     *
     * @param filter      asset ids and idShort; {@link ShellFilter#none()} for all
     * @param pageRequest page size and cursor; use {@link PageRequest#unpaged()} for server defaults
     * @return the page, including the cursor of the next page if there is one
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on HTTP errors
     * @throws feign.RetryableException                on transport errors (connection refused, timeouts)
     */
    public Page<AssetAdministrationShell> getAllShells(ShellFilter filter, PageRequest pageRequest) {
        Objects.requireNonNull(filter, "filter");
        Objects.requireNonNull(pageRequest, "pageRequest");
        require(GET_ALL_ASSET_ADMINISTRATION_SHELLS);
        return api.getAllAssetAdministrationShells(assetIdsParam(filter.assetIds()), filter.idShort(),
                pageRequest.limit(), pageRequest.cursor()).toPage();
    }

    /**
     * Lazily streams all shells using the server's default page size. Requires SSP-001 or SSP-002.
     *
     * @return the stream of all shells
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      (from the terminal operation) on HTTP errors
     * @throws feign.RetryableException                (from the terminal operation) on transport errors (connection refused, timeouts)
     */
    public Stream<AssetAdministrationShell> streamAllShells() {
        return streamAllShells(ShellFilter.none());
    }

    /**
     * Lazily streams all shells, fetching {@code pageSize} per request. Requires SSP-001 or SSP-002.
     *
     * @param pageSize number of shells requested per page
     * @return the stream of all shells
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      (from the terminal operation) on HTTP errors
     * @throws feign.RetryableException                (from the terminal operation) on transport errors (connection refused, timeouts)
     */
    public Stream<AssetAdministrationShell> streamAllShells(int pageSize) {
        return streamAllShells(ShellFilter.none(), pageSize);
    }

    /**
     * Lazily streams all shells that match {@code filter}, using the server's default page size. Requires SSP-001
     * or SSP-002.
     *
     * @param filter asset ids and idShort
     * @return the stream of matching shells
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      (from the terminal operation) on HTTP errors
     * @throws feign.RetryableException                (from the terminal operation) on transport errors (connection refused, timeouts)
     */
    public Stream<AssetAdministrationShell> streamAllShells(ShellFilter filter) {
        Objects.requireNonNull(filter, "filter");
        require(GET_ALL_ASSET_ADMINISTRATION_SHELLS);
        return Pages.streamAll(PageRequest.unpaged(), page -> getAllShells(filter, page));
    }

    /**
     * Lazily streams all shells that match {@code filter}, fetching {@code pageSize} per request. Requires SSP-001
     * or SSP-002.
     *
     * @param filter   asset ids and idShort
     * @param pageSize number of shells requested per page
     * @return the stream of matching shells
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      (from the terminal operation) on HTTP errors
     * @throws feign.RetryableException                (from the terminal operation) on transport errors (connection refused, timeouts)
     */
    public Stream<AssetAdministrationShell> streamAllShells(ShellFilter filter, int pageSize) {
        Objects.requireNonNull(filter, "filter");
        require(GET_ALL_ASSET_ADMINISTRATION_SHELLS);
        return Pages.streamAll(PageRequest.of(pageSize), page -> getAllShells(filter, page));
    }

    /**
     * Returns one page of model references to shells. Requires SSP-001 or SSP-002.
     *
     * @param filter      asset ids and idShort; {@link ShellFilter#none()} for all
     * @param pageRequest page size and cursor; use {@link PageRequest#unpaged()} for server defaults
     * @return the page, including the cursor of the next page if there is one
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on HTTP errors
     * @throws feign.RetryableException                on transport errors (connection refused, timeouts)
     */
    public Page<Reference> getAllShellsReference(ShellFilter filter, PageRequest pageRequest) {
        Objects.requireNonNull(filter, "filter");
        Objects.requireNonNull(pageRequest, "pageRequest");
        require(GET_ALL_ASSET_ADMINISTRATION_SHELLS_REFERENCE);
        return api.getAllAssetAdministrationShellsReference(assetIdsParam(filter.assetIds()), filter.idShort(),
                pageRequest.limit(), pageRequest.cursor()).toPage();
    }

    // --- Recent changes (SSP-001, V3.2) -----------------------------------------------------------

    /**
     * Returns one page of recently changed shells ({@code GET /shells/$recent-changes}). Requires SSP-001, V3.2+.
     *
     * @param filter      asset ids and time bounds; {@link ShellRecentChangesFilter#none()} for all
     * @param pageRequest page size and cursor; use {@link PageRequest#unpaged()} for server defaults
     * @return the page, including the cursor of the next page if there is one
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on HTTP errors
     * @throws feign.RetryableException                on transport errors (connection refused, timeouts)
     */
    public Page<ShellRecentChange> getRecentlyChangedShells(ShellRecentChangesFilter filter, PageRequest pageRequest) {
        Objects.requireNonNull(filter, "filter");
        Objects.requireNonNull(pageRequest, "pageRequest");
        require(GET_ALL_ASSET_ADMINISTRATION_SHELLS_RECENT_CHANGES);
        return api.getAllAssetAdministrationShellsRecentChanges(assetIdsParam(filter.assetIds()),
                instantParam(filter.createdFrom()), instantParam(filter.updatedFrom()),
                pageRequest.limit(), pageRequest.cursor()).toPage();
    }

    /**
     * Lazily streams all recently changed shells that match {@code filter}, fetching {@code pageSize} per request.
     * Requires SSP-001, V3.2+.
     *
     * @param filter   asset ids and time bounds
     * @param pageSize number of entries requested per page
     * @return the stream of changes
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      (from the terminal operation) on HTTP errors
     * @throws feign.RetryableException                (from the terminal operation) on transport errors (connection refused, timeouts)
     */
    public Stream<ShellRecentChange> streamAllRecentlyChangedShells(ShellRecentChangesFilter filter, int pageSize) {
        Objects.requireNonNull(filter, "filter");
        require(GET_ALL_ASSET_ADMINISTRATION_SHELLS_RECENT_CHANGES);
        return Pages.streamAll(PageRequest.of(pageSize), page -> getRecentlyChangedShells(filter, page));
    }

    // --- Query (SSP-003, V3.1+) -------------------------------------------------------------------

    /**
     * Queries shells with an AAS query. Requires SSP-003, V3.1+.
     *
     * @param query       the query to run
     * @param pageRequest page size and cursor; use {@link PageRequest#unpaged()} for server defaults
     * @return one page of results, which may contain shells or only identifiers ({@code $select: "id"})
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on HTTP errors
     * @throws feign.RetryableException                on transport errors (connection refused, timeouts)
     */
    public QueryPage<AssetAdministrationShell> queryShells(AasQuery query, PageRequest pageRequest) {
        Objects.requireNonNull(query, "query");
        Objects.requireNonNull(pageRequest, "pageRequest");
        require(QUERY_ASSET_ADMINISTRATION_SHELLS);
        return api.queryAssetAdministrationShells(pageRequest.limit(), pageRequest.cursor(), query)
                .toQueryPage(AssetAdministrationShell.class);
    }

    // --- Signature (SSP-004) and history (SSP-006), V3.2 ----------------------------------------------

    /**
     * Returns the shell as a signed JSON Web Signature in compact serialization ({@code GET /shells/{id}/$signed}).
     * The client does not verify the signature. Requires SSP-004, V3.2+.
     *
     * <p>A 404 is thrown as a plain {@link NotFoundException}, not as {@link ShellNotFoundException}: it may mean
     * that the shell does not exist, but also that the server does not implement this endpoint (BaSyx milestone-15
     * answers 404 for every {@code $signed} request).
     *
     * @param aasId identifier of the shell (not encoded)
     * @return the JWS as sent by the server
     * @throws NotFoundException                       on 404 (see above)
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on other HTTP errors
     * @throws feign.RetryableException                on transport errors (connection refused, timeouts)
     */
    public String getSignedShell(String aasId) {
        var encoded = IdEncoder.encode(checkId(aasId));
        require(GET_ASSET_ADMINISTRATION_SHELL_BY_ID_SIGNED);
        return api.getAssetAdministrationShellByIdSigned(encoded);
    }

    /**
     * Returns the shell as it was at {@code date} ({@code GET /shells/{id}/$history}). Requires SSP-006, V3.2+.
     *
     * <p>A 404 is thrown as a plain {@link NotFoundException}, not as {@link ShellNotFoundException}: it may mean
     * that the shell does not exist, that it has no version at {@code date}, or that the server does not implement
     * this endpoint (BaSyx milestone-15 answers 404 for every {@code $history} request).
     *
     * @param aasId identifier of the shell (not encoded)
     * @param date  the point in time
     * @return the shell at that time
     * @throws NotFoundException                       on 404 (see above)
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on other HTTP errors
     * @throws feign.RetryableException                on transport errors (connection refused, timeouts)
     */
    public AssetAdministrationShell getShellAtDate(String aasId, Instant date) {
        var encoded = IdEncoder.encode(checkId(aasId));
        Objects.requireNonNull(date, "date");
        require(GET_ASSET_ADMINISTRATION_SHELL_VERSION_BY_ID_AND_DATE);
        return api.getAssetAdministrationShellVersionByIdAndDate(encoded, date.toString());
    }

    // --- Serialization ----------------------------------------------------------------------------

    /**
     * Generates a serialization ({@code GET /serialization}) of the given shells and submodels. Requires SSP-001 or
     * SSP-002.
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

    /** {@code null} for an empty list: Feign would otherwise send a dangling {@code assetIds} parameter. */
    private static List<String> assetIdsParam(List<SpecificAssetId> assetIds) {
        return assetIds.isEmpty() ? null : assetIds.stream().map(IdEncoder::encodeSpecificAssetId).toList();
    }

    private static String instantParam(Instant instant) {
        return instant == null ? null : instant.toString();
    }

    private static String checkId(String id) {
        Objects.requireNonNull(id, "aasId");
        if (id.isBlank()) {
            throw new IllegalArgumentException("aasId must not be blank");
        }
        return id;
    }

    private static <T> T onShell(String aasId, Supplier<T> call) {
        try {
            return call.get();
        } catch (ShellNotFoundException e) {
            throw e;
        } catch (NotFoundException e) {
            throw new ShellNotFoundException(aasId, e);
        }
    }

    // --- Builder ----------------------------------------------------------------------------------

    /**
     * Builder for {@link AasRepositoryClient}. Configure the profile, API version, authentication and HTTP options
     * through the inherited methods, then call {@link #build()}.
     */
    public static final class Builder
            extends AbstractAasClientBuilder<AasRepositoryProfile, Builder, AasRepositoryClient> {

        private Builder(String baseUrl) {
            super(baseUrl);
        }

        @Override
        protected Builder self() {
            return this;
        }

        /** Creates the client; with {@code detectProfile()} configured, this queries {@code /description}. */
        @Override
        public AasRepositoryClient build() {
            return new AasRepositoryClient(config());
        }
    }
}
