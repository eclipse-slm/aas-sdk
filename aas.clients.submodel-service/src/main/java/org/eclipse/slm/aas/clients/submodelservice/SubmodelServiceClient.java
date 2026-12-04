package org.eclipse.slm.aas.clients.submodelservice;

import org.eclipse.digitaltwin.aas4j.v3.model.OperationRequest;
import org.eclipse.digitaltwin.aas4j.v3.model.OperationResult;
import org.eclipse.digitaltwin.aas4j.v3.model.Reference;
import org.eclipse.digitaltwin.aas4j.v3.model.Submodel;
import org.eclipse.digitaltwin.aas4j.v3.model.SubmodelElement;
import org.eclipse.slm.aas.clients.core.async.AsyncHandle;
import org.eclipse.slm.aas.clients.core.async.AsyncResponses;
import org.eclipse.slm.aas.clients.core.async.AsyncStatus;
import org.eclipse.slm.aas.clients.core.async.AsyncTimeoutException;
import org.eclipse.slm.aas.clients.core.attachment.Attachment;
import org.eclipse.slm.aas.clients.core.client.AbstractAasClient;
import org.eclipse.slm.aas.clients.core.client.AbstractAasClientBuilder;
import org.eclipse.slm.aas.clients.core.error.AasClientException;
import org.eclipse.slm.aas.clients.core.error.NotFoundException;
import org.eclipse.slm.aas.clients.core.http.AasClientConfig;
import org.eclipse.slm.aas.clients.core.http.AasFeignClientFactory;
import org.eclipse.slm.aas.clients.core.http.AttachmentCodec;
import org.eclipse.slm.aas.clients.core.http.FeignOptions;
import org.eclipse.slm.aas.clients.core.http.IdEncoder;
import org.eclipse.slm.aas.clients.core.modifier.Modifiers;
import org.eclipse.slm.aas.clients.core.modifier.Modifiers.Level;
import org.eclipse.slm.aas.clients.core.operation.OperationRequestValueOnly;
import org.eclipse.slm.aas.clients.core.operation.OperationResultValueOnly;
import org.eclipse.slm.aas.clients.core.paging.Page;
import org.eclipse.slm.aas.clients.core.paging.PageRequest;
import org.eclipse.slm.aas.clients.core.paging.Pages;
import org.eclipse.slm.aas.clients.core.profile.ActiveProfiles;
import org.eclipse.slm.aas.clients.core.profile.OperationNotSupportedByProfileException;
import org.eclipse.slm.aas.clients.core.serialization.SerializationApi;
import org.eclipse.slm.aas.clients.core.serialization.SerializationFormat;
import org.eclipse.slm.aas.clients.core.valueonly.ValueOnly;
import org.eclipse.slm.aas.clients.core.valueonly.ValueOnlyMapper;

import java.time.Duration;
import java.util.EnumSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;
import java.util.stream.Stream;

import static org.eclipse.slm.aas.clients.submodelservice.SubmodelServiceOperation.*;

/**
 * Client for the AAS Submodel Service API (V3.0 - V3.2, profiles SSP-001 Full, SSP-002 Read, SSP-003 Value).
 *
 * <p>A client is bound to one submodel. {@link #builder(String)} creates one for a standalone Submodel Service,
 * whose submodel lives at {@code {serviceUrl}/submodel}. Repository and shell clients create clients bound to
 * {@code /submodels/{id}} of their own URL with {@link #boundTo(AasClientConfig, String, ActiveProfiles)}.
 * {@code GET /description} and {@code GET /serialization} always go to the service root.
 *
 * <p>Every operation first checks that the active profile supports it and throws
 * {@link OperationNotSupportedByProfileException} without sending a request otherwise. Modifiers that the spec does
 * not allow for an endpoint cause an {@link IllegalArgumentException} before any request. idShort paths are passed
 * as they are ({@code Coll.List[0].Prop}); URL encoding is done internally. HTTP errors are mapped to subclasses of
 * {@link AasClientException}; a 404 for an operation on one element is a {@link SubmodelElementNotFoundException}.
 * Instances are thread-safe.
 *
 * <pre>{@code
 * var client = SubmodelServiceClient.builder("http://localhost:8081").detectProfile().build();
 * Submodel submodel = client.getSubmodel();
 * ValueOnly temperature = client.getSubmodelElementValue("Sensors.Temperature");
 * }</pre>
 */
public class SubmodelServiceClient extends AbstractAasClient {

    /** Path of the submodel in a standalone Submodel Service. */
    public static final String STANDALONE_SUBMODEL_PATH = "/submodel";

    private static final Set<Level> ALL_LEVELS = EnumSet.allOf(Level.class);

    private final String submodelPath;
    private final SubmodelServiceApi api;
    private final SubmodelServiceAsyncApi asyncApi;
    private final SerializationApi serializationApi;

    SubmodelServiceClient(AasClientConfig config) {
        super(config, List.of(SubmodelServiceProfile.values()));
        this.submodelPath = STANDALONE_SUBMODEL_PATH;
        this.api = createApi(config, submodelPath);
        this.asyncApi = createAsyncApi(config, submodelPath);
        this.serializationApi = AasFeignClientFactory.create(SerializationApi.class, config);
    }

    private SubmodelServiceClient(AasClientConfig config, String submodelPath, ActiveProfiles activeProfiles) {
        super(config, activeProfiles);
        this.submodelPath = validatePath(submodelPath);
        this.api = createApi(config, this.submodelPath);
        this.asyncApi = createAsyncApi(config, this.submodelPath);
        this.serializationApi = AasFeignClientFactory.create(SerializationApi.class, config);
    }

    private static SubmodelServiceApi createApi(AasClientConfig config, String submodelPath) {
        return AasFeignClientFactory.create(SubmodelServiceApi.class, config.withBaseUrl(config.baseUrl() + submodelPath),
                FeignOptions.defaults().withEncoder(AttachmentCodec.multipartEncoder()));
    }

    private static SubmodelServiceAsyncApi createAsyncApi(AasClientConfig config, String submodelPath) {
        // 302 from the status endpoint means "finished", so redirects must not be followed
        return AasFeignClientFactory.create(SubmodelServiceAsyncApi.class,
                config.withBaseUrl(config.baseUrl() + submodelPath),
                FeignOptions.defaults().withFollowRedirects(false));
    }

    private static String validatePath(String submodelPath) {
        Objects.requireNonNull(submodelPath, "submodelPath");
        if (!submodelPath.startsWith("/") || submodelPath.endsWith("/") || submodelPath.contains("?")) {
            throw new IllegalArgumentException("submodelPath must start with '/', not end with '/' and have no query: "
                    + submodelPath);
        }
        return submodelPath;
    }

    /**
     * Starts building a client for a standalone Submodel Service.
     *
     * @param serviceUrl root URL of the service, including an optional path prefix such as
     *                   {@code http://host:8081/api/v3.0}; the submodel is at {@code {serviceUrl}/submodel}
     * @return a new builder
     */
    public static Builder builder(String serviceUrl) {
        return new Builder(serviceUrl);
    }

    /**
     * Creates a client for the Submodel Service API that a repository or shell exposes under a superpath, e.g.
     * {@code /submodels/{id}} of a Submodel Repository or {@code /aas/submodels/{id}} of an AAS Service. No request
     * is sent: the profiles are given, not resolved.
     *
     * <p><b>Internal:</b> used by client implementations; not part of the public API and may change without notice.
     *
     * @param rootConfig     configuration whose base URL is the root of the service that exposes the superpath
     *                       (where {@code /description} and {@code /serialization} are)
     * @param submodelPath   path of the submodel below the root, with Base64URL-encoded identifiers, e.g.
     *                       {@code /submodels/dXJuOng}
     * @param activeProfiles the Submodel Service profiles the client checks its operations against
     * @return the bound client
     */
    public static SubmodelServiceClient boundTo(AasClientConfig rootConfig, String submodelPath,
                                                ActiveProfiles activeProfiles) {
        return new SubmodelServiceClient(Objects.requireNonNull(rootConfig, "rootConfig"), submodelPath,
                activeProfiles);
    }

    /** URL of the submodel this client is bound to, e.g. {@code http://host/submodel}. */
    public String submodelUrl() {
        return baseUrl() + submodelPath;
    }

    /**
     * A {@link ValueOnlyMapper} for the active API version, to convert between aas4j elements and the ValueOnly
     * payloads of this client.
     */
    public ValueOnlyMapper valueOnlyMapper() {
        return ValueOnlyMapper.forVersion(apiVersion());
    }

    // --- Submodel ---------------------------------------------------------------------------------

    /**
     * Returns the submodel. Requires SSP-001, SSP-002 or SSP-003.
     *
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on HTTP or transport errors
     */
    public Submodel getSubmodel() {
        return getSubmodel(Modifiers.defaults());
    }

    /**
     * Returns the submodel with the given {@code level} and {@code extent}. Requires SSP-001, SSP-002 or SSP-003.
     *
     * @param modifiers level and extent; both are allowed
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on HTTP or transport errors
     */
    public Submodel getSubmodel(Modifiers modifiers) {
        Objects.requireNonNull(modifiers, "modifiers").check("GET /submodel", ALL_LEVELS, true);
        require(GET_SUBMODEL);
        return api.getSubmodel(modifiers.levelParameter(), modifiers.extentParameter());
    }

    /**
     * Replaces the submodel. Requires SSP-001.
     *
     * @param submodel the new submodel
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on HTTP or transport errors
     */
    public void putSubmodel(Submodel submodel) {
        Objects.requireNonNull(submodel, "submodel");
        require(PUT_SUBMODEL);
        api.putSubmodel(submodel);
    }

    /**
     * Updates the submodel with the attributes and elements given in {@code submodel}. Requires SSP-001.
     *
     * @param submodel the attributes and elements to change
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on HTTP or transport errors
     */
    public void patchSubmodel(Submodel submodel) {
        Objects.requireNonNull(submodel, "submodel");
        require(PATCH_SUBMODEL);
        api.patchSubmodel(submodel);
    }

    /**
     * Returns the submodel in format "Metadata": its attributes without {@code submodelElements}. Requires SSP-001
     * or SSP-002. The endpoint takes no modifiers.
     *
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on HTTP or transport errors
     */
    public Submodel getSubmodelMetadata() {
        require(GET_SUBMODEL_METADATA);
        return api.getSubmodelMetadata();
    }

    /**
     * Updates the attributes of the submodel (format "Metadata", without elements). Requires SSP-001.
     *
     * @param metadata the attributes to change
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on HTTP or transport errors
     */
    public void patchSubmodelMetadata(Submodel metadata) {
        Objects.requireNonNull(metadata, "metadata");
        require(PATCH_SUBMODEL_METADATA);
        api.patchSubmodelMetadata(metadata);
    }

    /**
     * Returns the values of the submodel (format "Value", an object keyed by idShort). Requires SSP-001, SSP-002
     * or SSP-003.
     *
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on HTTP or transport errors
     */
    public ValueOnly getSubmodelValue() {
        return getSubmodelValue(Modifiers.defaults());
    }

    /**
     * Returns the values of the submodel with the given modifiers. Requires SSP-001, SSP-002 or SSP-003.
     *
     * @param modifiers level and extent; both are allowed
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on HTTP or transport errors
     */
    public ValueOnly getSubmodelValue(Modifiers modifiers) {
        Objects.requireNonNull(modifiers, "modifiers").check("GET /submodel/$value", ALL_LEVELS, true);
        require(GET_SUBMODEL_VALUE);
        return api.getSubmodelValue(modifiers.levelParameter(), modifiers.extentParameter());
    }

    /**
     * Updates the values of the submodel. Requires SSP-001. Build the payload with {@link #valueOnlyMapper()}.
     *
     * @param value the values to change, an object keyed by idShort
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on HTTP or transport errors
     */
    public void patchSubmodelValue(ValueOnly value) {
        Objects.requireNonNull(value, "value");
        require(PATCH_SUBMODEL_VALUE);
        api.patchSubmodelValue(value);
    }

    /**
     * Returns the model reference of the submodel. Requires SSP-001 or SSP-002.
     *
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on HTTP or transport errors
     */
    public Reference getSubmodelReference() {
        require(GET_SUBMODEL_REFERENCE);
        return api.getSubmodelReference();
    }

    /**
     * Returns the idShort paths of all elements of the submodel. Requires SSP-001 or SSP-002.
     *
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on HTTP or transport errors
     */
    public List<String> getSubmodelPath() {
        return getSubmodelPath(Modifiers.defaults());
    }

    /**
     * Returns the idShort paths of the elements of the submodel; {@code level=core} lists only the top level.
     * Requires SSP-001 or SSP-002.
     *
     * @param modifiers only {@code level} is allowed
     * @throws IllegalArgumentException                if {@code extent} is set
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on HTTP or transport errors
     */
    public List<String> getSubmodelPath(Modifiers modifiers) {
        Objects.requireNonNull(modifiers, "modifiers").check("GET /submodel/$path", ALL_LEVELS, false);
        require(GET_SUBMODEL_PATH);
        return api.getSubmodelPath(modifiers.levelParameter());
    }

    // --- All submodel elements --------------------------------------------------------------------

    /**
     * Returns one page of the top-level submodel elements. Requires SSP-001 or SSP-002.
     *
     * @param pageRequest page size and cursor; use {@link PageRequest#unpaged()} for server defaults
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on HTTP or transport errors
     */
    public Page<SubmodelElement> getAllSubmodelElements(PageRequest pageRequest) {
        return getAllSubmodelElements(pageRequest, Modifiers.defaults());
    }

    /**
     * Returns one page of the top-level submodel elements with the given modifiers. Requires SSP-001 or SSP-002.
     *
     * @param pageRequest page size and cursor
     * @param modifiers   level and extent; both are allowed
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on HTTP or transport errors
     */
    public Page<SubmodelElement> getAllSubmodelElements(PageRequest pageRequest, Modifiers modifiers) {
        Objects.requireNonNull(pageRequest, "pageRequest");
        Objects.requireNonNull(modifiers, "modifiers").check("GET /submodel/submodel-elements", ALL_LEVELS, true);
        require(GET_ALL_SUBMODEL_ELEMENTS);
        return api.getAllSubmodelElements(pageRequest.limit(), pageRequest.cursor(),
                modifiers.levelParameter(), modifiers.extentParameter()).toPage();
    }

    /**
     * Lazily streams all top-level submodel elements using the server's default page size. Requires SSP-001 or
     * SSP-002.
     *
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      (from the terminal operation) on HTTP or transport errors
     */
    public Stream<SubmodelElement> streamAllSubmodelElements() {
        require(GET_ALL_SUBMODEL_ELEMENTS);
        return Pages.streamAll(PageRequest.unpaged(), this::getAllSubmodelElements);
    }

    /**
     * Lazily streams all top-level submodel elements, fetching {@code pageSize} per request. Requires SSP-001 or
     * SSP-002.
     *
     * @param pageSize number of elements requested per page
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      (from the terminal operation) on HTTP or transport errors
     */
    public Stream<SubmodelElement> streamAllSubmodelElements(int pageSize) {
        var first = PageRequest.of(pageSize);
        require(GET_ALL_SUBMODEL_ELEMENTS);
        return Pages.streamAll(first, this::getAllSubmodelElements);
    }

    /**
     * Returns one page of the top-level submodel elements in format "Metadata". Requires SSP-001 or SSP-002. The
     * endpoint takes no modifiers.
     *
     * @param pageRequest page size and cursor
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on HTTP or transport errors
     */
    public Page<SubmodelElement> getAllSubmodelElementsMetadata(PageRequest pageRequest) {
        Objects.requireNonNull(pageRequest, "pageRequest");
        require(GET_ALL_SUBMODEL_ELEMENTS_METADATA);
        return api.getAllSubmodelElementsMetadata(pageRequest.limit(), pageRequest.cursor()).toPage();
    }

    /**
     * Returns the values of one page of top-level submodel elements. Requires SSP-001 or SSP-002.
     *
     * @param pageRequest page size and cursor
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on HTTP or transport errors
     */
    public SubmodelElementsValuePage getAllSubmodelElementsValue(PageRequest pageRequest) {
        return getAllSubmodelElementsValue(pageRequest, Modifiers.defaults());
    }

    /**
     * Returns the values of one page of top-level submodel elements with the given modifiers. Requires SSP-001 or
     * SSP-002.
     *
     * @param pageRequest page size and cursor
     * @param modifiers   level and extent; both are allowed
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on HTTP or transport errors
     */
    public SubmodelElementsValuePage getAllSubmodelElementsValue(PageRequest pageRequest, Modifiers modifiers) {
        Objects.requireNonNull(pageRequest, "pageRequest");
        Objects.requireNonNull(modifiers, "modifiers")
                .check("GET /submodel/submodel-elements/$value", ALL_LEVELS, true);
        require(GET_ALL_SUBMODEL_ELEMENTS_VALUE);
        return api.getAllSubmodelElementsValue(pageRequest.limit(), pageRequest.cursor(),
                modifiers.levelParameter(), modifiers.extentParameter()).toPage();
    }

    /**
     * Returns the model references of one page of top-level submodel elements. Requires SSP-001 or SSP-002.
     *
     * @param pageRequest page size and cursor
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on HTTP or transport errors
     */
    public Page<Reference> getAllSubmodelElementsReference(PageRequest pageRequest) {
        Objects.requireNonNull(pageRequest, "pageRequest");
        require(GET_ALL_SUBMODEL_ELEMENTS_REFERENCE);
        return api.getAllSubmodelElementsReference(pageRequest.limit(), pageRequest.cursor()).toPage();
    }

    /**
     * Returns one page of the idShort paths of the submodel elements. Requires SSP-001 or SSP-002.
     *
     * @param pageRequest page size and cursor
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on HTTP or transport errors
     */
    public Page<String> getAllSubmodelElementsPath(PageRequest pageRequest) {
        return getAllSubmodelElementsPath(pageRequest, Modifiers.defaults());
    }

    /**
     * Returns one page of the idShort paths of the submodel elements with the given level. Requires SSP-001 or
     * SSP-002.
     *
     * @param pageRequest page size and cursor
     * @param modifiers   only {@code level} is allowed
     * @throws IllegalArgumentException                if {@code extent} is set
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on HTTP or transport errors
     */
    public Page<String> getAllSubmodelElementsPath(PageRequest pageRequest, Modifiers modifiers) {
        Objects.requireNonNull(pageRequest, "pageRequest");
        Objects.requireNonNull(modifiers, "modifiers")
                .check("GET /submodel/submodel-elements/$path", ALL_LEVELS, false);
        require(GET_ALL_SUBMODEL_ELEMENTS_PATH);
        return api.getAllSubmodelElementsPath(pageRequest.limit(), pageRequest.cursor(),
                modifiers.levelParameter()).toPage();
    }

    /**
     * Adds a top-level submodel element. Requires SSP-001.
     *
     * @param element the element to add
     * @return the element as represented by the server
     * @throws org.eclipse.slm.aas.clients.core.error.ConflictException if an element with this idShort exists
     * @throws OperationNotSupportedByProfileException                  if the active profile does not support this
     *                                                                  operation
     * @throws AasClientException                                       on other HTTP or transport errors
     */
    public SubmodelElement postSubmodelElement(SubmodelElement element) {
        Objects.requireNonNull(element, "element");
        require(POST_SUBMODEL_ELEMENT);
        return api.postSubmodelElement(element);
    }

    // --- One submodel element ---------------------------------------------------------------------

    /**
     * Returns the submodel element at {@code idShortPath}. Requires SSP-001 or SSP-002.
     *
     * @param idShortPath e.g. {@code Coll.List[0].Prop}
     * @throws SubmodelElementNotFoundException        on 404
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on other HTTP or transport errors
     */
    public SubmodelElement getSubmodelElement(String idShortPath) {
        return getSubmodelElement(idShortPath, Modifiers.defaults());
    }

    /**
     * Returns the submodel element at {@code idShortPath} with the given modifiers. Requires SSP-001 or SSP-002.
     *
     * @param idShortPath e.g. {@code Coll.List[0].Prop}
     * @param modifiers   level and extent; both are allowed
     * @throws SubmodelElementNotFoundException        on 404
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on other HTTP or transport errors
     */
    public SubmodelElement getSubmodelElement(String idShortPath, Modifiers modifiers) {
        var path = checkPath(idShortPath);
        Objects.requireNonNull(modifiers, "modifiers")
                .check("GET /submodel/submodel-elements/{idShortPath}", ALL_LEVELS, true);
        require(GET_SUBMODEL_ELEMENT_BY_PATH);
        return onElement(path, () -> api.getSubmodelElement(path, modifiers.levelParameter(),
                modifiers.extentParameter()));
    }

    /**
     * Like {@link #getSubmodelElement(String)}, but returns empty on 404. Other errors are thrown. Requires
     * SSP-001 or SSP-002.
     *
     * @param idShortPath e.g. {@code Coll.List[0].Prop}
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on HTTP errors other than 404, or transport errors
     */
    public Optional<SubmodelElement> findSubmodelElement(String idShortPath) {
        try {
            return Optional.of(getSubmodelElement(idShortPath));
        } catch (SubmodelElementNotFoundException e) {
            return Optional.empty();
        }
    }

    /**
     * Adds {@code element} as a child of the collection, list or entity at {@code parentPath}. Requires SSP-001.
     *
     * @param parentPath idShort path of the parent
     * @param element    the element to add
     * @return the element as represented by the server
     * @throws SubmodelElementNotFoundException                         if the parent does not exist
     * @throws org.eclipse.slm.aas.clients.core.error.ConflictException if an element with this idShort exists
     * @throws OperationNotSupportedByProfileException                  if the active profile does not support this
     *                                                                  operation
     * @throws AasClientException                                       on other HTTP or transport errors
     */
    public SubmodelElement postSubmodelElement(String parentPath, SubmodelElement element) {
        var path = checkPath(parentPath);
        Objects.requireNonNull(element, "element");
        require(POST_SUBMODEL_ELEMENT_BY_PATH);
        return onElement(path, () -> api.postSubmodelElement(path, element));
    }

    /**
     * Replaces the submodel element at {@code idShortPath}. V3.1+ servers may create it (201). Requires SSP-001.
     *
     * @param idShortPath e.g. {@code Coll.Prop}
     * @param element     the new element
     * @throws SubmodelElementNotFoundException        on 404
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on other HTTP or transport errors
     */
    public void putSubmodelElement(String idShortPath, SubmodelElement element) {
        var path = checkPath(idShortPath);
        Objects.requireNonNull(element, "element");
        require(PUT_SUBMODEL_ELEMENT_BY_PATH);
        onElement(path, () -> api.putSubmodelElement(path, element));
    }

    /**
     * Updates the submodel element at {@code idShortPath} with the attributes given in {@code element}. Requires
     * SSP-001.
     *
     * @param idShortPath e.g. {@code Coll.Prop}
     * @param element     the attributes to change
     * @throws SubmodelElementNotFoundException        on 404
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on other HTTP or transport errors
     */
    public void patchSubmodelElement(String idShortPath, SubmodelElement element) {
        var path = checkPath(idShortPath);
        Objects.requireNonNull(element, "element");
        require(PATCH_SUBMODEL_ELEMENT_BY_PATH);
        onElement(path, () -> api.patchSubmodelElement(path, element));
    }

    /**
     * Deletes the submodel element at {@code idShortPath}. Requires SSP-001.
     *
     * @param idShortPath e.g. {@code Coll.Prop}
     * @throws SubmodelElementNotFoundException        on 404
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on other HTTP or transport errors
     */
    public void deleteSubmodelElement(String idShortPath) {
        var path = checkPath(idShortPath);
        require(DELETE_SUBMODEL_ELEMENT_BY_PATH);
        onElement(path, () -> api.deleteSubmodelElement(path));
    }

    /**
     * Returns the submodel element at {@code idShortPath} in format "Metadata" (without value and children).
     * Requires SSP-001 or SSP-002. The endpoint takes no modifiers.
     *
     * @param idShortPath e.g. {@code Coll.Prop}
     * @throws SubmodelElementNotFoundException        on 404
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on other HTTP or transport errors
     */
    public SubmodelElement getSubmodelElementMetadata(String idShortPath) {
        var path = checkPath(idShortPath);
        require(GET_SUBMODEL_ELEMENT_BY_PATH_METADATA);
        return onElement(path, () -> api.getSubmodelElementMetadata(path));
    }

    /**
     * Updates the attributes of the submodel element at {@code idShortPath} (format "Metadata"). Requires SSP-001.
     *
     * @param idShortPath e.g. {@code Coll.Prop}
     * @param metadata    the attributes to change
     * @throws SubmodelElementNotFoundException        on 404
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on other HTTP or transport errors
     */
    public void patchSubmodelElementMetadata(String idShortPath, SubmodelElement metadata) {
        var path = checkPath(idShortPath);
        Objects.requireNonNull(metadata, "metadata");
        require(PATCH_SUBMODEL_ELEMENT_BY_PATH_METADATA);
        onElement(path, () -> api.patchSubmodelElementMetadata(path, metadata));
    }

    /**
     * Returns the bare value of the submodel element at {@code idShortPath} (e.g. {@code 5000} for a Property).
     * Requires SSP-001 or SSP-002.
     *
     * @param idShortPath e.g. {@code Coll.Prop}
     * @throws SubmodelElementNotFoundException        on 404
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on other HTTP or transport errors
     */
    public ValueOnly getSubmodelElementValue(String idShortPath) {
        return getSubmodelElementValue(idShortPath, Modifiers.defaults());
    }

    /**
     * Returns the bare value of the submodel element at {@code idShortPath} with the given modifiers. Requires
     * SSP-001 or SSP-002.
     *
     * @param idShortPath e.g. {@code Coll}
     * @param modifiers   level and extent; both are allowed
     * @throws SubmodelElementNotFoundException        on 404
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on other HTTP or transport errors
     */
    public ValueOnly getSubmodelElementValue(String idShortPath, Modifiers modifiers) {
        var path = checkPath(idShortPath);
        Objects.requireNonNull(modifiers, "modifiers")
                .check("GET /submodel/submodel-elements/{idShortPath}/$value", ALL_LEVELS, true);
        require(GET_SUBMODEL_ELEMENT_BY_PATH_VALUE);
        return onElement(path, () -> api.getSubmodelElementValue(path, modifiers.levelParameter(),
                modifiers.extentParameter()));
    }

    /**
     * Updates the value of the submodel element at {@code idShortPath}. Requires SSP-001. Build the payload with
     * {@link #valueOnlyMapper()}.
     *
     * @param idShortPath e.g. {@code Coll.Prop}
     * @param value       the bare value, e.g. {@code ValueOnly.parse("5000")}
     * @throws SubmodelElementNotFoundException        on 404
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on other HTTP or transport errors
     */
    public void patchSubmodelElementValue(String idShortPath, ValueOnly value) {
        var path = checkPath(idShortPath);
        Objects.requireNonNull(value, "value");
        require(PATCH_SUBMODEL_ELEMENT_BY_PATH_VALUE);
        onElement(path, () -> api.patchSubmodelElementValue(path, value));
    }

    /**
     * Returns the model reference of the submodel element at {@code idShortPath}. Requires SSP-001 or SSP-002.
     *
     * @param idShortPath e.g. {@code Coll.Prop}
     * @throws SubmodelElementNotFoundException        on 404
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on other HTTP or transport errors
     */
    public Reference getSubmodelElementReference(String idShortPath) {
        var path = checkPath(idShortPath);
        require(GET_SUBMODEL_ELEMENT_BY_PATH_REFERENCE);
        return onElement(path, () -> api.getSubmodelElementReference(path));
    }

    /**
     * Returns the idShort paths of the element at {@code idShortPath} and its children. Requires SSP-001 or
     * SSP-002.
     *
     * @param idShortPath e.g. {@code Coll}
     * @throws SubmodelElementNotFoundException        on 404
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on other HTTP or transport errors
     */
    public List<String> getSubmodelElementPath(String idShortPath) {
        return getSubmodelElementPath(idShortPath, Modifiers.defaults());
    }

    /**
     * Returns the idShort paths of the element at {@code idShortPath} and its children with the given level.
     * Requires SSP-001 or SSP-002.
     *
     * @param idShortPath e.g. {@code Coll}
     * @param modifiers   only {@code level} is allowed
     * @throws IllegalArgumentException                if {@code extent} is set
     * @throws SubmodelElementNotFoundException        on 404
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on other HTTP or transport errors
     */
    public List<String> getSubmodelElementPath(String idShortPath, Modifiers modifiers) {
        var path = checkPath(idShortPath);
        Objects.requireNonNull(modifiers, "modifiers")
                .check("GET /submodel/submodel-elements/{idShortPath}/$path", ALL_LEVELS, false);
        require(GET_SUBMODEL_ELEMENT_BY_PATH_PATH);
        return onElement(path, () -> api.getSubmodelElementPath(path, modifiers.levelParameter()));
    }

    // --- Helpers ----------------------------------------------------------------------------------

    private static String checkPath(String idShortPath) {
        Objects.requireNonNull(idShortPath, "idShortPath");
        if (idShortPath.isBlank()) {
            throw new IllegalArgumentException("idShortPath must not be blank");
        }
        return idShortPath;
    }

    private static <T> T onElement(String idShortPath, Supplier<T> call) {
        try {
            return call.get();
        } catch (SubmodelElementNotFoundException e) {
            throw e;
        } catch (NotFoundException e) {
            throw new SubmodelElementNotFoundException(idShortPath, e);
        }
    }

    private static void onElement(String idShortPath, Runnable call) {
        onElement(idShortPath, () -> {
            call.run();
            return null;
        });
    }

    // --- Builder ----------------------------------------------------------------------------------

    /**
     * Builder for {@link SubmodelServiceClient}. Configure the profile, API version, authentication and HTTP
     * options through the inherited methods, then call {@link #build()}.
     */
    public static final class Builder
            extends AbstractAasClientBuilder<SubmodelServiceProfile, Builder, SubmodelServiceClient> {

        private Builder(String serviceUrl) {
            super(serviceUrl);
        }

        @Override
        protected Builder self() {
            return this;
        }

        /** Creates the client; with {@code detectProfile()} configured, this queries {@code /description}. */
        @Override
        public SubmodelServiceClient build() {
            return new SubmodelServiceClient(config());
        }
    }
}
