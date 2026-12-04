package org.eclipse.slm.aas.clients.shellservice;

import org.eclipse.slm.aas.core.profile.AasSuperpathProfile;
import org.eclipse.slm.aas.core.profile.AasServiceProfile;
import org.eclipse.slm.aas.core.profile.AasServiceOperation;
import org.eclipse.digitaltwin.aas4j.v3.model.AssetAdministrationShell;
import org.eclipse.digitaltwin.aas4j.v3.model.AssetInformation;
import org.eclipse.digitaltwin.aas4j.v3.model.Reference;
import org.eclipse.slm.aas.core.attachment.Attachment;
import org.eclipse.slm.aas.clients.core.client.AbstractAasClient;
import org.eclipse.slm.aas.clients.core.client.AbstractAasClientBuilder;
import org.eclipse.slm.aas.clients.core.error.AasClientException;
import org.eclipse.slm.aas.clients.core.error.NotFoundException;
import org.eclipse.slm.aas.clients.core.http.AasClientConfig;
import org.eclipse.slm.aas.clients.core.http.AasFeignClientFactory;
import org.eclipse.slm.aas.clients.core.http.AttachmentCodec;
import org.eclipse.slm.aas.clients.core.http.FeignOptions;
import org.eclipse.slm.aas.core.http.IdEncoder;
import org.eclipse.slm.aas.core.paging.Page;
import org.eclipse.slm.aas.core.paging.PageRequest;
import org.eclipse.slm.aas.core.paging.Pages;
import org.eclipse.slm.aas.clients.core.profile.ActiveProfiles;
import org.eclipse.slm.aas.clients.core.profile.OperationNotSupportedByProfileException;
import org.eclipse.slm.aas.clients.core.serialization.SerializationApi;
import org.eclipse.slm.aas.core.serialization.SerializationFormat;
import org.eclipse.slm.aas.clients.submodelservice.SubmodelServiceClient;

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Stream;

import static org.eclipse.slm.aas.core.profile.AasServiceOperation.*;

/**
 * Client for the Asset Administration Shell Service API (V3.0 - V3.2, profiles SSP-001 Full and SSP-002 Read).
 *
 * <p>A client is bound to one shell. {@link #builder(String)} creates one for a standalone AAS Service, whose shell
 * lives at {@code {serviceUrl}/aas}. An AAS repository client creates clients bound to {@code /shells/{id}} with
 * {@link #boundTo(AasClientConfig, String, ActiveProfiles)}. The submodels of the shell are reached through
 * {@link #submodel(String)}, which returns a {@link SubmodelServiceClient} bound to
 * {@code {shell}/submodels/{id}}, so the whole Submodel Service API is available there without duplicating it.
 *
 * <p>Every operation first checks that the active profile supports it and throws
 * {@link OperationNotSupportedByProfileException} without sending a request otherwise. Every operation of this
 * client exists since V3.0 (V3.0+). V3.0's {@code DELETE /aas} is intentionally not supported (see
 * {@link AasServiceOperation}). HTTP errors are mapped to subclasses of {@link AasClientException}. Instances are
 * thread-safe.
 *
 * <pre>{@code
 * var shell = AasServiceClient.builder("http://localhost:8081").detectProfile().build();
 * AssetInformation info = shell.getAssetInformation();
 * ValueOnly value = shell.submodel("urn:example:sm:1").getSubmodelElementValue("Temperature");
 * }</pre>
 */
public class AasServiceClient extends AbstractAasClient {

    /** Path of the shell in a standalone AAS Service. */
    public static final String STANDALONE_SHELL_PATH = "/aas";

    private final String shellPath;
    private final AasServiceApi api;
    private final SerializationApi serializationApi;

    AasServiceClient(AasClientConfig config) {
        super(config, List.of(AasServiceProfile.values()));
        this.shellPath = STANDALONE_SHELL_PATH;
        this.api = createApi(config, shellPath);
        this.serializationApi = AasFeignClientFactory.create(SerializationApi.class, config);
    }

    private AasServiceClient(AasClientConfig config, String shellPath, ActiveProfiles activeProfiles) {
        super(config, activeProfiles);
        this.shellPath = validatePath(shellPath);
        this.api = createApi(config, this.shellPath);
        this.serializationApi = AasFeignClientFactory.create(SerializationApi.class, config);
    }

    private static AasServiceApi createApi(AasClientConfig config, String shellPath) {
        return AasFeignClientFactory.create(AasServiceApi.class, config.withBaseUrl(config.baseUrl() + shellPath),
                FeignOptions.defaults().withEncoder(AttachmentCodec.multipartEncoder()));
    }

    private static String validatePath(String shellPath) {
        Objects.requireNonNull(shellPath, "shellPath");
        if (!shellPath.startsWith("/") || shellPath.endsWith("/") || shellPath.contains("?")) {
            throw new IllegalArgumentException("shellPath must start with '/', not end with '/' and have no query: "
                    + shellPath);
        }
        return shellPath;
    }

    /**
     * Starts building a client for a standalone AAS Service.
     *
     * @param serviceUrl root URL of the service, including an optional path prefix such as
     *                   {@code http://host:8081/api/v3.0}; the shell is at {@code {serviceUrl}/aas}
     * @return a new builder
     */
    public static Builder builder(String serviceUrl) {
        return new Builder(serviceUrl);
    }

    /**
     * Creates a client for the AAS Service API that a repository exposes under {@code /shells/{id}}. No request
     * is sent: the profiles are given, not resolved.
     *
     * <p><b>Internal:</b> used by client implementations; not part of the public API and may change without notice.
     *
     * @param rootConfig     configuration whose base URL is the root of the service that exposes the superpath
     * @param shellPath      path of the shell below the root, with a Base64URL-encoded identifier, e.g.
     *                       {@code /shells/dXJuOng}
     * @param activeProfiles the profiles the client checks its operations against: {@link AasServiceProfile}s, or
     *                       {@link AasSuperpathProfile}s for superpaths that offer another set of operations
     * @return the bound client
     * @throws IllegalArgumentException if a profile is neither an {@link AasServiceProfile} nor an
     *                                  {@link AasSuperpathProfile}
     */
    public static AasServiceClient boundTo(AasClientConfig rootConfig, String shellPath,
                                           ActiveProfiles activeProfiles) {
        Objects.requireNonNull(rootConfig, "rootConfig");
        for (var profile : Objects.requireNonNull(activeProfiles, "activeProfiles").profiles()) {
            if (!(profile instanceof AasServiceProfile) && !(profile instanceof AasSuperpathProfile)) {
                throw new IllegalArgumentException("An AAS Service client needs AasServiceProfile or"
                        + " AasSuperpathProfile profiles, got " + profile);
            }
        }
        return new AasServiceClient(rootConfig, shellPath, activeProfiles);
    }

    /** URL of the shell this client is bound to, e.g. {@code http://host/aas}. */
    public String shellUrl() {
        return baseUrl() + shellPath;
    }

    // --- Shell ------------------------------------------------------------------------------------

    /**
     * Returns the shell. Requires SSP-001 or SSP-002.
     *
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on HTTP errors
     * @throws feign.RetryableException                on transport errors (connection refused, timeouts)
     */
    public AssetAdministrationShell getAssetAdministrationShell() {
        require(GET_ASSET_ADMINISTRATION_SHELL);
        return api.getAssetAdministrationShell();
    }

    /**
     * Replaces the shell. Requires SSP-001.
     *
     * @param shell the new shell; its {@code id} must match the shell this client is bound to
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on HTTP errors
     * @throws feign.RetryableException                on transport errors (connection refused, timeouts)
     */
    public void putAssetAdministrationShell(AssetAdministrationShell shell) {
        Objects.requireNonNull(shell, "shell");
        require(PUT_ASSET_ADMINISTRATION_SHELL);
        api.putAssetAdministrationShell(shell);
    }

    /**
     * Returns a model reference to the shell. Requires SSP-001 or SSP-002.
     *
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on HTTP errors
     * @throws feign.RetryableException                on transport errors (connection refused, timeouts)
     */
    public Reference getAssetAdministrationShellReference() {
        require(GET_ASSET_ADMINISTRATION_SHELL_REFERENCE);
        return api.getAssetAdministrationShellReference();
    }

    // --- Asset information ------------------------------------------------------------------------

    /**
     * Returns the asset information. Requires SSP-001 or SSP-002.
     *
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on HTTP errors
     * @throws feign.RetryableException                on transport errors (connection refused, timeouts)
     */
    public AssetInformation getAssetInformation() {
        require(GET_ASSET_INFORMATION);
        return api.getAssetInformation();
    }

    /**
     * Replaces the asset information. Requires SSP-001.
     *
     * @param assetInformation the new asset information
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on HTTP errors
     * @throws feign.RetryableException                on transport errors (connection refused, timeouts)
     */
    public void putAssetInformation(AssetInformation assetInformation) {
        Objects.requireNonNull(assetInformation, "assetInformation");
        require(PUT_ASSET_INFORMATION);
        api.putAssetInformation(assetInformation);
    }

    /**
     * Downloads the thumbnail. The content is held in memory. Requires SSP-001 or SSP-002.
     *
     * @throws NotFoundException                       if the shell has no thumbnail
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on other HTTP errors
     * @throws feign.RetryableException                on transport errors (connection refused, timeouts)
     */
    public Attachment getThumbnail() {
        require(GET_THUMBNAIL);
        return api.getThumbnail();
    }

    /**
     * Downloads the thumbnail, or returns an empty result if there is none (404). Requires SSP-001 or SSP-002.
     *
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on other HTTP errors
     * @throws feign.RetryableException                on transport errors (connection refused, timeouts)
     */
    public Optional<Attachment> findThumbnail() {
        try {
            return Optional.of(getThumbnail());
        } catch (NotFoundException e) {
            return Optional.empty();
        }
    }

    /**
     * Uploads the thumbnail as {@code multipart/form-data} (fields {@code fileName} and {@code file}). Requires
     * SSP-001.
     *
     * @param thumbnail content, content type and file name; the file name is required
     * @throws IllegalArgumentException                if the attachment has no file name
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on HTTP errors
     * @throws feign.RetryableException                on transport errors (connection refused, timeouts)
     */
    public void putThumbnail(Attachment thumbnail) {
        var file = AttachmentCodec.toFormData(Objects.requireNonNull(thumbnail, "thumbnail"));
        require(PUT_THUMBNAIL);
        api.putThumbnail(file.getFileName(), file);
    }

    /**
     * Deletes the thumbnail. Requires SSP-001.
     *
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on HTTP errors
     * @throws feign.RetryableException                on transport errors (connection refused, timeouts)
     */
    public void deleteThumbnail() {
        require(DELETE_THUMBNAIL);
        api.deleteThumbnail();
    }

    // --- Submodel references ----------------------------------------------------------------------

    /**
     * Returns one page of the shell's submodel references. Requires SSP-001 or SSP-002.
     *
     * @param pageRequest page size and cursor; use {@link PageRequest#unpaged()} for server defaults
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on HTTP errors
     * @throws feign.RetryableException                on transport errors (connection refused, timeouts)
     */
    public Page<Reference> getAllSubmodelReferences(PageRequest pageRequest) {
        Objects.requireNonNull(pageRequest, "pageRequest");
        require(GET_ALL_SUBMODEL_REFERENCES);
        return api.getAllSubmodelReferences(pageRequest.limit(), pageRequest.cursor()).toPage();
    }

    /**
     * Lazily streams all submodel references using the server's default page size. Requires SSP-001 or SSP-002.
     *
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     */
    public Stream<Reference> streamAllSubmodelReferences() {
        require(GET_ALL_SUBMODEL_REFERENCES);
        return Pages.streamAll(PageRequest.unpaged(), this::getAllSubmodelReferences);
    }

    /**
     * Lazily streams all submodel references, {@code pageSize} per request. Requires SSP-001 or SSP-002.
     *
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     */
    public Stream<Reference> streamAllSubmodelReferences(int pageSize) {
        var first = PageRequest.of(pageSize);
        require(GET_ALL_SUBMODEL_REFERENCES);
        return Pages.streamAll(first, this::getAllSubmodelReferences);
    }

    /**
     * Adds a submodel reference. Requires SSP-001.
     *
     * @param reference model reference to the submodel
     * @return the reference as stored by the server
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on HTTP errors ({@code ConflictException} if
     *                                                 the reference exists)
     * @throws feign.RetryableException                on transport errors (connection refused, timeouts)
     */
    public Reference postSubmodelReference(Reference reference) {
        Objects.requireNonNull(reference, "reference");
        require(POST_SUBMODEL_REFERENCE);
        return api.postSubmodelReference(reference);
    }

    /**
     * Removes the reference to the submodel with this identifier; the submodel itself is kept. Requires SSP-001.
     *
     * @param submodelId identifier of the submodel (not encoded)
     * @throws NotFoundException                       if the shell has no reference to this submodel
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on other HTTP errors
     * @throws feign.RetryableException                on transport errors (connection refused, timeouts)
     */
    public void deleteSubmodelReference(String submodelId) {
        var encoded = IdEncoder.encode(checkId(submodelId));
        require(DELETE_SUBMODEL_REFERENCE);
        api.deleteSubmodelReference(encoded);
    }

    // --- Submodels --------------------------------------------------------------------------------

    /**
     * Returns a client for the Submodel Service API of one submodel of this shell, at
     * {@code {shell}/submodels/{Base64URL(submodelId)}}. No request is sent. The returned client shares this
     * client's configuration and checks its operations against the Submodel Service profile that belongs to the
     * active AAS Service profile ({@link AasServiceProfile#submodelProfile()} or
     * {@link AasSuperpathProfile#submodelProfile()}); an unrestricted client returns an unrestricted one.
     *
     * @param submodelId identifier of the submodel (not encoded)
     * @return the bound Submodel Service client
     */
    public SubmodelServiceClient submodel(String submodelId) {
        var encoded = IdEncoder.encode(checkId(submodelId));
        return SubmodelServiceClient.boundTo(config(), shellPath + "/submodels/" + encoded, submodelProfiles());
    }

    private ActiveProfiles submodelProfiles() {
        var active = activeProfiles();
        if (active.isUnrestricted()) {
            return ActiveProfiles.unrestricted(active.apiVersion());
        }
        return ActiveProfiles.of(active.apiVersion(), active.profiles().stream()
                .map(p -> p instanceof AasServiceProfile service ? service.submodelProfile()
                        : ((AasSuperpathProfile) p).submodelProfile())
                .distinct()
                .toList());
    }

    /**
     * Deletes the submodel with this identifier and its reference from the shell. Requires SSP-001.
     *
     * @param submodelId identifier of the submodel (not encoded)
     * @throws NotFoundException                       if the submodel or the shell does not exist
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on other HTTP errors
     * @throws feign.RetryableException                on transport errors (connection refused, timeouts)
     */
    public void deleteSubmodel(String submodelId) {
        var encoded = IdEncoder.encode(checkId(submodelId));
        require(DELETE_SUBMODEL_BY_ID);
        api.deleteSubmodel(encoded);
    }

    // --- Serialization ----------------------------------------------------------------------------

    /**
     * Generates a serialization ({@code GET /serialization} at the service root) of the given shells and
     * submodels. Requires SSP-001 or SSP-002.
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

    private static List<String> encodeAll(List<String> ids) {
        return ids.isEmpty() ? null : ids.stream().map(IdEncoder::encode).toList();
    }

    private static String checkId(String id) {
        Objects.requireNonNull(id, "submodelId");
        if (id.isBlank()) {
            throw new IllegalArgumentException("submodelId must not be blank");
        }
        return id;
    }

    // --- Builder ----------------------------------------------------------------------------------

    /**
     * Builder for {@link AasServiceClient}. Configure the profile, API version, authentication and HTTP options
     * through the inherited methods, then call {@link #build()}.
     */
    public static final class Builder extends AbstractAasClientBuilder<AasServiceProfile, Builder, AasServiceClient> {

        private Builder(String serviceUrl) {
            super(serviceUrl);
        }

        @Override
        protected Builder self() {
            return this;
        }

        /** Creates the client; with {@code detectProfile()} configured, this queries {@code /description}. */
        @Override
        public AasServiceClient build() {
            return new AasServiceClient(config());
        }
    }
}
