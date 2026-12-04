package org.eclipse.slm.aas.clients.discovery;

import org.eclipse.slm.aas.core.profile.AasDiscoveryProfile;
import org.eclipse.slm.aas.core.profile.AasDiscoveryOperation;
import org.eclipse.digitaltwin.aas4j.v3.model.SpecificAssetId;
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
import org.eclipse.slm.aas.clients.core.profile.OperationNotSupportedByProfileException;

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Stream;

import static org.eclipse.slm.aas.core.profile.AasDiscoveryOperation.*;

/**
 * Client for the AAS Discovery Service API (V3.0 - V3.2, profiles SSP-001 and SSP-002).
 *
 * <p>The discovery service maps specific asset ids ("asset links") to shell ids. Shells are looked up with
 * {@link #getAllShellIdsByAssetIds} (GET {@code /lookup/shells}, all versions, deprecated since V3.1) or
 * {@link #searchShellIdsByAssetLinks} (POST {@code /lookup/shellsByAssetLink}, V3.1+). The asset links of one
 * shell are managed with {@link #getAssetLinks}, {@link #postAssetLinks} and
 * {@link #deleteAssetLinks}.
 *
 * <p>Instances are created with {@link #builder(String)}. Every operation first checks that the active
 * profile supports it and throws {@link OperationNotSupportedByProfileException} without sending a
 * request otherwise. Identifiers passed to this client are raw; Base64URL encoding is done internally.
 * HTTP errors are mapped to subclasses of {@link AasClientException}. Instances are thread-safe.
 *
 * <pre>{@code
 * var client = AasDiscoveryClient.builder("http://localhost:8084")
 *         .detectProfile()
 *         .build();
 * }</pre>
 */
public class AasDiscoveryClient extends AbstractAasClient {

    private final AasDiscoveryApi api;

    AasDiscoveryClient(AasClientConfig config) {
        super(config, List.of(AasDiscoveryProfile.values()));
        this.api = AasFeignClientFactory.create(AasDiscoveryApi.class, config);
    }

    /**
     * Starts building a client.
     *
     * @param baseUrl base URL of the discovery service, including an optional path prefix such as
     *                {@code http://host:8084/api/v3.0}
     * @return a new builder
     */
    public static Builder builder(String baseUrl) {
        return new Builder(baseUrl);
    }

    // --- Lookup by specific asset ids (GET /lookup/shells) ---------------------------------------

    /**
     * Returns one page of the ids of shells linked to the given specific asset ids (GET {@code /lookup/shells}).
     * Each asset id is sent as the Base64URL-encoded JSON of the {@code SpecificAssetId} in its own
     * {@code assetIds} parameter; an empty list sends none. How several asset ids combine is up to the server
     * (BaSyx milestone-15 returns shells that match any of them). Deprecated by the specification since V3.1 in
     * favour of {@link #searchShellIdsByAssetLinks}, but still part of SSP-001. Requires SSP-001 (V3.0+).
     *
     * @param assetIds    the specific asset ids to look up; name and value are required
     * @param pageRequest page size and cursor; use {@link PageRequest#unpaged()} for server defaults
     * @return the page of shell ids, including the cursor of the next page if there is one
     * @throws IllegalArgumentException if an asset id has a blank name or value
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on HTTP errors
     * @throws feign.RetryableException                on transport errors (connection refused, timeouts)
     */
    public Page<String> getAllShellIdsByAssetIds(List<SpecificAssetId> assetIds, PageRequest pageRequest) {
        Objects.requireNonNull(assetIds, "assetIds");
        Objects.requireNonNull(pageRequest, "pageRequest");
        require(GET_ALL_SHELL_IDS_BY_ASSET_LINK);
        return getShellIdsPage(encodeAssetIds(assetIds), pageRequest);
    }

    private static List<String> encodeAssetIds(List<SpecificAssetId> assetIds) {
        return assetIds.stream().map(IdEncoder::encodeSpecificAssetId).toList();
    }

    private Page<String> getShellIdsPage(List<String> encoded, PageRequest pageRequest) {
        // Feign renders an empty list as a dangling "?assetIds", so send null instead
        return api.getAllShellIdsByAssetLink(encoded.isEmpty() ? null : encoded, pageRequest.limit(),
                pageRequest.cursor()).toPage();
    }

    private Page<String> searchShellIdsPage(List<AssetLink> assetLinks, PageRequest pageRequest) {
        return api.searchAllShellIdsByAssetLink(pageRequest.limit(), pageRequest.cursor(), assetLinks).toPage();
    }

    /**
     * Lazily streams the ids of all shells linked to the given specific asset ids, using the server's default
     * page size. Requires SSP-001 (V3.0+).
     *
     * @param assetIds the specific asset ids to look up; name and value are required
     * @return the stream of shell ids
     * @throws IllegalArgumentException if an asset id has a blank name or value
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      (from the terminal operation) on HTTP errors
     * @throws feign.RetryableException                (from the terminal operation) on transport errors (connection refused, timeouts)
     */
    public Stream<String> streamAllShellIdsByAssetIds(List<SpecificAssetId> assetIds) {
        Objects.requireNonNull(assetIds, "assetIds");
        require(GET_ALL_SHELL_IDS_BY_ASSET_LINK);
        var encoded = encodeAssetIds(assetIds);
        return Pages.streamAll(PageRequest.unpaged(), page -> getShellIdsPage(encoded, page));
    }

    /**
     * Lazily streams the ids of all shells linked to the given specific asset ids, fetching {@code pageSize} per
     * request. Requires SSP-001 (V3.0+).
     *
     * @param assetIds the specific asset ids to look up; name and value are required
     * @param pageSize number of ids requested per page
     * @return the stream of shell ids
     * @throws IllegalArgumentException if an asset id has a blank name or value
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      (from the terminal operation) on HTTP errors
     * @throws feign.RetryableException                (from the terminal operation) on transport errors (connection refused, timeouts)
     */
    public Stream<String> streamAllShellIdsByAssetIds(List<SpecificAssetId> assetIds, int pageSize) {
        Objects.requireNonNull(assetIds, "assetIds");
        require(GET_ALL_SHELL_IDS_BY_ASSET_LINK);
        var encoded = encodeAssetIds(assetIds);
        return Pages.streamAll(PageRequest.of(pageSize), page -> getShellIdsPage(encoded, page));
    }

    // --- Search by asset links (POST /lookup/shellsByAssetLink, V3.1+) ---------------------------

    /**
     * Returns one page of the ids of shells linked to the given asset links (POST
     * {@code /lookup/shellsByAssetLink}). Requires SSP-001 or SSP-002, V3.1+.
     *
     * @param assetLinks  the name/value pairs to search for; {@link AssetLink#globalAssetId(String)} searches the
     *                    global asset id
     * @param pageRequest page size and cursor; use {@link PageRequest#unpaged()} for server defaults
     * @return the page of shell ids, including the cursor of the next page if there is one
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on HTTP errors
     * @throws feign.RetryableException                on transport errors (connection refused, timeouts)
     */
    public Page<String> searchShellIdsByAssetLinks(List<AssetLink> assetLinks, PageRequest pageRequest) {
        Objects.requireNonNull(assetLinks, "assetLinks");
        Objects.requireNonNull(pageRequest, "pageRequest");
        require(SEARCH_ALL_SHELL_IDS_BY_ASSET_LINK);
        return searchShellIdsPage(List.copyOf(assetLinks), pageRequest);
    }

    /**
     * Lazily streams the ids of all shells linked to the given asset links, using the server's default page
     * size. Requires SSP-001 or SSP-002, V3.1+.
     *
     * @param assetLinks the name/value pairs to search for
     * @return the stream of shell ids
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      (from the terminal operation) on HTTP errors
     * @throws feign.RetryableException                (from the terminal operation) on transport errors (connection refused, timeouts)
     */
    public Stream<String> streamAllShellIdsByAssetLinks(List<AssetLink> assetLinks) {
        Objects.requireNonNull(assetLinks, "assetLinks");
        require(SEARCH_ALL_SHELL_IDS_BY_ASSET_LINK);
        var snapshot = List.copyOf(assetLinks);
        return Pages.streamAll(PageRequest.unpaged(), page -> searchShellIdsPage(snapshot, page));
    }

    /**
     * Lazily streams the ids of all shells linked to the given asset links, fetching {@code pageSize} per request.
     * Requires SSP-001 or SSP-002, V3.1+.
     *
     * @param assetLinks the name/value pairs to search for
     * @param pageSize   number of ids requested per page
     * @return the stream of shell ids
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      (from the terminal operation) on HTTP errors
     * @throws feign.RetryableException                (from the terminal operation) on transport errors (connection refused, timeouts)
     */
    public Stream<String> streamAllShellIdsByAssetLinks(List<AssetLink> assetLinks, int pageSize) {
        Objects.requireNonNull(assetLinks, "assetLinks");
        require(SEARCH_ALL_SHELL_IDS_BY_ASSET_LINK);
        var snapshot = List.copyOf(assetLinks);
        return Pages.streamAll(PageRequest.of(pageSize), page -> searchShellIdsPage(snapshot, page));
    }

    // --- Asset links of one shell (/lookup/shells/{aasIdentifier}) --------------------------------

    /**
     * Returns the specific asset ids linked to a shell. Since V3.1 the global asset id is included with the name
     * {@code globalAssetId}. Requires SSP-001 (V3.0+) or SSP-002 (V3.1+).
     *
     * @param aasId raw (not encoded) id of the shell
     * @return the asset links of the shell
     * @throws AssetLinksNotFoundException             if the service has no asset links for this shell
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on other HTTP errors
     * @throws feign.RetryableException                on transport errors (connection refused, timeouts)
     */
    public List<SpecificAssetId> getAssetLinks(String aasId) {
        Objects.requireNonNull(aasId, "aasId");
        require(GET_ALL_ASSET_LINKS_BY_ID);
        try {
            return api.getAllAssetLinksById(IdEncoder.encode(aasId));
        } catch (NotFoundException e) {
            throw new AssetLinksNotFoundException(aasId, e);
        }
    }

    /**
     * Like {@link #getAssetLinks(String)}, but returns empty on 404. Other errors are thrown.
     * Note that a 404 caused by a misconfigured base URL or an unimplemented endpoint also yields empty.
     * Requires SSP-001 (V3.0+) or SSP-002 (V3.1+).
     *
     * @param aasId raw (not encoded) id of the shell
     * @return the asset links, or empty if the service answered 404
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on HTTP errors other than 404
     * @throws feign.RetryableException                on transport errors (connection refused, timeouts)
     */
    public Optional<List<SpecificAssetId>> findAssetLinks(String aasId) {
        Objects.requireNonNull(aasId, "aasId");
        try {
            return Optional.of(getAssetLinks(aasId));
        } catch (AssetLinksNotFoundException e) {
            return Optional.empty();
        }
    }

    /**
     * Links specific asset ids to a shell. V3.0 to V3.1.2 servers (and BaSyx milestone-15) answer 409 if the shell
     * already has asset links; V3.1.3+ servers replace them. To replace on any version, call
     * {@link #deleteAssetLinks} first and then this method (not atomic). Requires SSP-001 (V3.0+).
     *
     * @param aasId      raw (not encoded) id of the shell
     * @param assetLinks the specific asset ids to link
     * @return the asset links as stored by the server
     * @throws ConflictException                       if the shell already has asset links (V3.0 semantics)
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on other HTTP errors; V3.0 to V3.1.2 servers
     *                                                 may answer 404 for an unknown shell, which surfaces as
     *                                                 {@link NotFoundException}
     * @throws feign.RetryableException                on transport errors (connection refused, timeouts)
     */
    public List<SpecificAssetId> postAssetLinks(String aasId, List<SpecificAssetId> assetLinks) {
        Objects.requireNonNull(aasId, "aasId");
        Objects.requireNonNull(assetLinks, "assetLinks");
        require(POST_ALL_ASSET_LINKS_BY_ID);
        return api.postAllAssetLinksById(IdEncoder.encode(aasId), List.copyOf(assetLinks));
    }

    /**
     * Removes all asset links of a shell. Requires SSP-001 (V3.0+).
     *
     * @param aasId raw (not encoded) id of the shell
     * @throws AssetLinksNotFoundException             if the service has no asset links for this shell
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on other HTTP errors
     * @throws feign.RetryableException                on transport errors (connection refused, timeouts)
     */
    public void deleteAssetLinks(String aasId) {
        Objects.requireNonNull(aasId, "aasId");
        require(DELETE_ALL_ASSET_LINKS_BY_ID);
        try {
            api.deleteAllAssetLinksById(IdEncoder.encode(aasId));
        } catch (NotFoundException e) {
            throw new AssetLinksNotFoundException(aasId, e);
        }
    }

    // --- Builder ----------------------------------------------------------------------------------

    /**
     * Builder for {@link AasDiscoveryClient}. Configure the profile, API version, authentication and HTTP
     * options through the inherited methods, then call {@link #build()}.
     */
    public static final class Builder
            extends AbstractAasClientBuilder<AasDiscoveryProfile, Builder, AasDiscoveryClient> {

        private Builder(String baseUrl) {
            super(baseUrl);
        }

        @Override
        protected Builder self() {
            return this;
        }

        /** Creates the client; with {@code detectProfile()} configured, this queries {@code /description}. */
        @Override
        public AasDiscoveryClient build() {
            return new AasDiscoveryClient(config());
        }
    }
}
