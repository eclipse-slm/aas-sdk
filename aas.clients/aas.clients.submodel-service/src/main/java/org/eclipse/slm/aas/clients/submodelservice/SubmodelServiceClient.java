package org.eclipse.slm.aas.clients.submodelservice;

import org.eclipse.slm.aas.core.profile.SubmodelSuperpathProfile;
import org.eclipse.slm.aas.core.profile.SubmodelServiceProfile;
import org.eclipse.slm.aas.core.profile.SubmodelServiceOperation;
import org.eclipse.digitaltwin.aas4j.v3.model.OperationRequest;
import org.eclipse.digitaltwin.aas4j.v3.model.OperationResult;
import org.eclipse.digitaltwin.aas4j.v3.model.Reference;
import org.eclipse.digitaltwin.aas4j.v3.model.Submodel;
import org.eclipse.digitaltwin.aas4j.v3.model.SubmodelElement;
import org.eclipse.slm.aas.clients.core.async.AsyncHandle;
import org.eclipse.slm.aas.clients.core.async.AsyncResponses;
import org.eclipse.slm.aas.clients.core.async.AsyncStatus;
import org.eclipse.slm.aas.clients.core.async.AsyncTimeoutException;
import org.eclipse.slm.aas.core.attachment.Attachment;
import org.eclipse.slm.aas.clients.core.client.AbstractAasClient;
import org.eclipse.slm.aas.clients.core.client.AbstractAasClientBuilder;
import org.eclipse.slm.aas.clients.core.error.AasClientException;
import org.eclipse.slm.aas.clients.core.error.NotFoundException;
import org.eclipse.slm.aas.clients.core.http.AasClientConfig;
import org.eclipse.slm.aas.clients.core.http.AasFeignClientFactory;
import org.eclipse.slm.aas.clients.core.http.AttachmentCodec;
import org.eclipse.slm.aas.clients.core.http.SizeLimitingDecoder;
import org.eclipse.slm.aas.clients.core.http.FeignOptions;
import org.eclipse.slm.aas.core.id.IdEncoder;
import org.eclipse.slm.aas.core.modifier.ModifierChecks;
import org.eclipse.slm.aas.core.modifier.Modifiers;
import org.eclipse.slm.aas.core.modifier.Modifiers.Level;
import org.eclipse.slm.aas.core.operation.OperationRequestValueOnly;
import org.eclipse.slm.aas.core.operation.OperationResultValueOnly;
import org.eclipse.slm.aas.core.paging.Page;
import org.eclipse.slm.aas.core.paging.PageRequest;
import org.eclipse.slm.aas.core.paging.Pages;
import org.eclipse.slm.aas.clients.core.profile.ActiveProfiles;
import org.eclipse.slm.aas.clients.core.profile.OperationNotSupportedByProfileException;
import org.eclipse.slm.aas.clients.core.serialization.SerializationApi;
import org.eclipse.slm.aas.core.serialization.SerializationFormat;
import org.eclipse.slm.aas.core.valueonly.ValueOnly;
import org.eclipse.slm.aas.core.valueonly.ValueOnlyMapper;

import java.time.Duration;
import java.util.EnumSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.eclipse.slm.aas.core.profile.SubmodelServiceOperation.*;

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
 * as they are ({@code Coll.List[0].Prop}); URL encoding is done internally. They are validated before any request:
 * idShorts ({@code [A-Za-z][A-Za-z0-9_-]*}) separated by {@code .}, each optionally followed by list indices
 * {@code [n]}; anything else ({@code /}, {@code %}, {@code ?}, {@code #}, whitespace, ...) is rejected with an
 * {@link IllegalArgumentException}, so a path can never address another endpoint. HTTP errors are mapped to
 * subclasses of {@link AasClientException}; a 404 for an operation on one element is a
 * {@link SubmodelElementNotFoundException} (also when the server lacks the route), except for the status and
 * result of an asynchronous execution, where a 404 is a plain {@link NotFoundException}. Instances are thread-safe.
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
    private static final String ID_SHORT = "[A-Za-z][A-Za-z0-9_-]*(?:\\[[0-9]+])*";
    private static final Pattern ID_SHORT_PATH = Pattern.compile(ID_SHORT + "(?:\\." + ID_SHORT + ")*");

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

    private SubmodelServiceClient(AasClientConfig config, String submodelPath, ActiveProfiles activeProfiles,
                                  long maxResponseSize, boolean followRedirects) {
        super(config, activeProfiles);
        this.submodelPath = validatePath(submodelPath);
        this.api = createApi(config, this.submodelPath, maxResponseSize, followRedirects);
        this.asyncApi = createAsyncApi(config, this.submodelPath, maxResponseSize);
        this.serializationApi = AasFeignClientFactory.create(SerializationApi.class, config,
                FeignOptions.defaults().withFollowRedirects(followRedirects));
    }

    private static SubmodelServiceApi createApi(AasClientConfig config, String submodelPath) {
        return createApi(config, submodelPath, 0, true);
    }

    /** {@code maxResponseSize} 0: unbounded. */
    private static SubmodelServiceApi createApi(AasClientConfig config, String submodelPath, long maxResponseSize,
                                                boolean followRedirects) {
        return AasFeignClientFactory.create(SubmodelServiceApi.class, config.withBaseUrl(config.baseUrl() + submodelPath),
                bounded(FeignOptions.defaults().withEncoder(AttachmentCodec.multipartEncoder())
                        .withFollowRedirects(followRedirects), maxResponseSize));
    }

    private static SubmodelServiceAsyncApi createAsyncApi(AasClientConfig config, String submodelPath) {
        return createAsyncApi(config, submodelPath, 0);
    }

    private static SubmodelServiceAsyncApi createAsyncApi(AasClientConfig config, String submodelPath,
                                                          long maxResponseSize) {
        // 302 from the status endpoint means "finished", so redirects must not be followed
        return AasFeignClientFactory.create(SubmodelServiceAsyncApi.class,
                config.withBaseUrl(config.baseUrl() + submodelPath),
                bounded(FeignOptions.defaults().withFollowRedirects(false), maxResponseSize));
    }

    private static FeignOptions bounded(FeignOptions options, long maxResponseSize) {
        return maxResponseSize > 0 ? options.withDecoder(new SizeLimitingDecoder(options.decoder(), maxResponseSize))
                : options;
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
     * @param activeProfiles the profiles the client checks its operations against: {@link SubmodelServiceProfile}s,
     *                       or {@link SubmodelSuperpathProfile}s for superpaths that offer another set of operations
     * @return the bound client
     * @throws IllegalArgumentException if a profile is neither a {@link SubmodelServiceProfile} nor a
     *                                  {@link SubmodelSuperpathProfile}, or the path is invalid
     */
    public static SubmodelServiceClient boundTo(AasClientConfig rootConfig, String submodelPath,
                                                ActiveProfiles activeProfiles) {
        Objects.requireNonNull(rootConfig, "rootConfig");
        for (var profile : Objects.requireNonNull(activeProfiles, "activeProfiles").profiles()) {
            if (!(profile instanceof SubmodelServiceProfile) && !(profile instanceof SubmodelSuperpathProfile)) {
                throw new IllegalArgumentException("A Submodel Service client needs SubmodelServiceProfile or"
                        + " SubmodelSuperpathProfile profiles, got " + profile);
            }
        }
        return boundTo(rootConfig, submodelPath, activeProfiles, 0);
    }

    /**
     * Like {@link #boundTo(AasClientConfig, String, ActiveProfiles)}, but every decoded response body (submodels,
     * elements, attachments, operation results) may have at most {@code maxResponseSize} bytes; a larger one fails
     * with {@link org.eclipse.slm.aas.clients.core.error.ResponseTooLargeException} without being read to its end.
     *
     * <p><b>Internal:</b> used by client implementations; not part of the public API and may change without notice.
     *
     * @param maxResponseSize the largest response body in bytes; 0: unbounded
     * @throws IllegalArgumentException if {@code maxResponseSize} is negative, or as above
     */
    public static SubmodelServiceClient boundTo(AasClientConfig rootConfig, String submodelPath,
                                                ActiveProfiles activeProfiles, long maxResponseSize) {
        return boundTo(rootConfig, submodelPath, activeProfiles, maxResponseSize, true);
    }

    /**
     * Like {@link #boundTo(AasClientConfig, String, ActiveProfiles, long)}, and with {@code followRedirects}
     * {@code false} no HTTP redirect is followed: a 3xx answer fails with
     * {@link org.eclipse.slm.aas.clients.core.error.RedirectException} (which carries the {@code Location}). Use it
     * for URLs from untrusted sources (e.g. registry descriptors) whose host was checked against an allow-list, so
     * that a redirect cannot lead the client to another host.
     *
     * <p><b>Internal:</b> used by client implementations; not part of the public API and may change without notice.
     *
     * @param followRedirects whether redirects are followed (as by the other factory methods)
     */
    public static SubmodelServiceClient boundTo(AasClientConfig rootConfig, String submodelPath,
                                                ActiveProfiles activeProfiles, long maxResponseSize,
                                                boolean followRedirects) {
        Objects.requireNonNull(rootConfig, "rootConfig");
        if (maxResponseSize < 0) {
            throw new IllegalArgumentException("maxResponseSize must not be negative, was " + maxResponseSize);
        }
        for (var profile : Objects.requireNonNull(activeProfiles, "activeProfiles").profiles()) {
            if (!(profile instanceof SubmodelServiceProfile) && !(profile instanceof SubmodelSuperpathProfile)) {
                throw new IllegalArgumentException("A Submodel Service client needs SubmodelServiceProfile or"
                        + " SubmodelSuperpathProfile profiles, got " + profile);
            }
        }
        return new SubmodelServiceClient(rootConfig, submodelPath, activeProfiles, maxResponseSize, followRedirects);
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
     * @throws AasClientException                      on HTTP errors
     * @throws feign.RetryableException                on transport errors (connection refused, timeouts)
     */
    public Submodel getSubmodel() {
        return getSubmodel(Modifiers.defaults());
    }

    /**
     * Returns the submodel with the given {@code level} and {@code extent}. Requires SSP-001, SSP-002 or SSP-003.
     *
     * @param modifiers level and extent; both are allowed
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on HTTP errors
     * @throws feign.RetryableException                on transport errors (connection refused, timeouts)
     */
    public Submodel getSubmodel(Modifiers modifiers) {
        ModifierChecks.check(modifiers, "GET /submodel", ALL_LEVELS, true);
        require(GET_SUBMODEL);
        return api.getSubmodel(modifiers.levelParameter(), modifiers.extentParameter());
    }

    /**
     * Replaces the submodel. Requires SSP-001.
     *
     * @param submodel the new submodel
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on HTTP errors
     * @throws feign.RetryableException                on transport errors (connection refused, timeouts)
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
     * @throws AasClientException                      on HTTP errors
     * @throws feign.RetryableException                on transport errors (connection refused, timeouts)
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
     * @throws AasClientException                      on HTTP errors
     * @throws feign.RetryableException                on transport errors (connection refused, timeouts)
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
     * @throws AasClientException                      on HTTP errors
     * @throws feign.RetryableException                on transport errors (connection refused, timeouts)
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
     * @throws AasClientException                      on HTTP errors
     * @throws feign.RetryableException                on transport errors (connection refused, timeouts)
     */
    public ValueOnly getSubmodelValue() {
        return getSubmodelValue(Modifiers.defaults());
    }

    /**
     * Returns the values of the submodel with the given modifiers. Requires SSP-001, SSP-002 or SSP-003.
     *
     * @param modifiers level and extent; both are allowed
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on HTTP errors
     * @throws feign.RetryableException                on transport errors (connection refused, timeouts)
     */
    public ValueOnly getSubmodelValue(Modifiers modifiers) {
        ModifierChecks.check(modifiers, "GET /submodel/$value", ALL_LEVELS, true);
        require(GET_SUBMODEL_VALUE);
        return api.getSubmodelValue(modifiers.levelParameter(), modifiers.extentParameter());
    }

    /**
     * Updates the values of the submodel. Requires SSP-001. Build the payload with {@link #valueOnlyMapper()}.
     *
     * @param value the values to change, an object keyed by idShort
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on HTTP errors
     * @throws feign.RetryableException                on transport errors (connection refused, timeouts)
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
     * @throws AasClientException                      on HTTP errors
     * @throws feign.RetryableException                on transport errors (connection refused, timeouts)
     */
    public Reference getSubmodelReference() {
        require(GET_SUBMODEL_REFERENCE);
        return api.getSubmodelReference();
    }

    /**
     * Returns the idShort paths of all elements of the submodel. Requires SSP-001 or SSP-002.
     *
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on HTTP errors
     * @throws feign.RetryableException                on transport errors (connection refused, timeouts)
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
     * @throws AasClientException                      on HTTP errors
     * @throws feign.RetryableException                on transport errors (connection refused, timeouts)
     */
    public List<String> getSubmodelPath(Modifiers modifiers) {
        ModifierChecks.check(modifiers, "GET /submodel/$path", ALL_LEVELS, false);
        require(GET_SUBMODEL_PATH);
        return api.getSubmodelPath(modifiers.levelParameter());
    }

    // --- All submodel elements --------------------------------------------------------------------

    /**
     * Returns one page of the top-level submodel elements. Requires SSP-001 or SSP-002.
     *
     * @param pageRequest page size and cursor; use {@link PageRequest#unpaged()} for server defaults
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on HTTP errors
     * @throws feign.RetryableException                on transport errors (connection refused, timeouts)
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
     * @throws AasClientException                      on HTTP errors
     * @throws feign.RetryableException                on transport errors (connection refused, timeouts)
     */
    public Page<SubmodelElement> getAllSubmodelElements(PageRequest pageRequest, Modifiers modifiers) {
        Objects.requireNonNull(pageRequest, "pageRequest");
        ModifierChecks.check(modifiers, "GET /submodel/submodel-elements", ALL_LEVELS, true);
        require(GET_ALL_SUBMODEL_ELEMENTS);
        return api.getAllSubmodelElements(pageRequest.limit(), pageRequest.cursor(),
                modifiers.levelParameter(), modifiers.extentParameter()).toPage();
    }

    /**
     * Lazily streams all top-level submodel elements using the server's default page size. Requires SSP-001 or
     * SSP-002.
     *
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      (from the terminal operation) on HTTP errors
     * @throws feign.RetryableException                (from the terminal operation) on transport errors (connection refused, timeouts)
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
     * @throws AasClientException                      (from the terminal operation) on HTTP errors
     * @throws feign.RetryableException                (from the terminal operation) on transport errors (connection refused, timeouts)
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
     * @throws AasClientException                      on HTTP errors
     * @throws feign.RetryableException                on transport errors (connection refused, timeouts)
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
     * @throws AasClientException                      on HTTP errors
     * @throws feign.RetryableException                on transport errors (connection refused, timeouts)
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
     * @throws AasClientException                      on HTTP errors
     * @throws feign.RetryableException                on transport errors (connection refused, timeouts)
     */
    public SubmodelElementsValuePage getAllSubmodelElementsValue(PageRequest pageRequest, Modifiers modifiers) {
        Objects.requireNonNull(pageRequest, "pageRequest");
        ModifierChecks.check(modifiers, "GET /submodel/submodel-elements/$value", ALL_LEVELS, true);
        require(GET_ALL_SUBMODEL_ELEMENTS_VALUE);
        return api.getAllSubmodelElementsValue(pageRequest.limit(), pageRequest.cursor(),
                modifiers.levelParameter(), modifiers.extentParameter()).toPage();
    }

    /**
     * Returns the model references of one page of top-level submodel elements. Requires SSP-001 or SSP-002.
     *
     * @param pageRequest page size and cursor
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on HTTP errors
     * @throws feign.RetryableException                on transport errors (connection refused, timeouts)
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
     * @throws AasClientException                      on HTTP errors
     * @throws feign.RetryableException                on transport errors (connection refused, timeouts)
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
     * @throws AasClientException                      on HTTP errors
     * @throws feign.RetryableException                on transport errors (connection refused, timeouts)
     */
    public Page<String> getAllSubmodelElementsPath(PageRequest pageRequest, Modifiers modifiers) {
        Objects.requireNonNull(pageRequest, "pageRequest");
        ModifierChecks.check(modifiers, "GET /submodel/submodel-elements/$path", ALL_LEVELS, false);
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
     * @throws AasClientException                                       on other HTTP errors
     * @throws feign.RetryableException                                 on transport errors (connection refused, timeouts)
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
     * @throws AasClientException                      on other HTTP errors
     * @throws feign.RetryableException                on transport errors (connection refused, timeouts)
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
     * @throws AasClientException                      on other HTTP errors
     * @throws feign.RetryableException                on transport errors (connection refused, timeouts)
     */
    public SubmodelElement getSubmodelElement(String idShortPath, Modifiers modifiers) {
        var path = checkPath(idShortPath);
        ModifierChecks.check(modifiers, "GET /submodel/submodel-elements/{idShortPath}", ALL_LEVELS, true);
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
     * @throws AasClientException                      on HTTP errors other than 404
     * @throws feign.RetryableException                on transport errors (connection refused, timeouts)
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
     * @throws AasClientException                                       on other HTTP errors
     * @throws feign.RetryableException                                 on transport errors (connection refused, timeouts)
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
     * @throws AasClientException                      on other HTTP errors
     * @throws feign.RetryableException                on transport errors (connection refused, timeouts)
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
     * @throws AasClientException                      on other HTTP errors
     * @throws feign.RetryableException                on transport errors (connection refused, timeouts)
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
     * @throws AasClientException                      on other HTTP errors
     * @throws feign.RetryableException                on transport errors (connection refused, timeouts)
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
     * @throws AasClientException                      on other HTTP errors
     * @throws feign.RetryableException                on transport errors (connection refused, timeouts)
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
     * @throws AasClientException                      on other HTTP errors
     * @throws feign.RetryableException                on transport errors (connection refused, timeouts)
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
     * @throws AasClientException                      on other HTTP errors
     * @throws feign.RetryableException                on transport errors (connection refused, timeouts)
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
     * @throws AasClientException                      on other HTTP errors
     * @throws feign.RetryableException                on transport errors (connection refused, timeouts)
     */
    public ValueOnly getSubmodelElementValue(String idShortPath, Modifiers modifiers) {
        var path = checkPath(idShortPath);
        ModifierChecks.check(modifiers, "GET /submodel/submodel-elements/{idShortPath}/$value", ALL_LEVELS, true);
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
     * @throws AasClientException                      on other HTTP errors
     * @throws feign.RetryableException                on transport errors (connection refused, timeouts)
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
     * @throws AasClientException                      on other HTTP errors
     * @throws feign.RetryableException                on transport errors (connection refused, timeouts)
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
     * @throws AasClientException                      on other HTTP errors
     * @throws feign.RetryableException                on transport errors (connection refused, timeouts)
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
     * @throws AasClientException                      on other HTTP errors
     * @throws feign.RetryableException                on transport errors (connection refused, timeouts)
     */
    public List<String> getSubmodelElementPath(String idShortPath, Modifiers modifiers) {
        var path = checkPath(idShortPath);
        ModifierChecks.check(modifiers, "GET /submodel/submodel-elements/{idShortPath}/$path", ALL_LEVELS, false);
        require(GET_SUBMODEL_ELEMENT_BY_PATH_PATH);
        return onElement(path, () -> api.getSubmodelElementPath(path, modifiers.levelParameter()));
    }

    // --- Attachments ------------------------------------------------------------------------------

    /**
     * Downloads the file of the File element at {@code idShortPath}. The content is held in memory. Requires
     * SSP-001 or SSP-002.
     *
     * @param idShortPath idShort path of a File element
     * @return the content with the server's {@code Content-Type} and the file name from
     *         {@code Content-Disposition}, if sent
     * @throws SubmodelElementNotFoundException        on 404 (also when the element has no file)
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on other HTTP errors (405 or, with BaSyx, 412
     *                                                 if the element is not a File)
     * @throws feign.RetryableException                on transport errors (connection refused, timeouts)
     */
    public Attachment getAttachment(String idShortPath) {
        var path = checkPath(idShortPath);
        require(GET_FILE_BY_PATH);
        return onElement(path, () -> api.getFile(path));
    }

    /**
     * Uploads the file of the File element at {@code idShortPath} as {@code multipart/form-data} (fields
     * {@code fileName} and {@code file}). Requires SSP-001.
     *
     * @param idShortPath idShort path of a File element
     * @param attachment  content, content type and file name; the file name is required
     * @throws IllegalArgumentException                if the attachment has no file name
     * @throws SubmodelElementNotFoundException        on 404
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on other HTTP errors
     * @throws feign.RetryableException                on transport errors (connection refused, timeouts)
     */
    public void putAttachment(String idShortPath, Attachment attachment) {
        var path = checkPath(idShortPath);
        var file = AttachmentCodec.toFormData(Objects.requireNonNull(attachment, "attachment"));
        require(PUT_FILE_BY_PATH);
        onElement(path, () -> api.putFile(path, file.getFileName(), file));
    }

    /**
     * Deletes the file of the File element at {@code idShortPath}. Requires SSP-001.
     *
     * @param idShortPath idShort path of a File element
     * @throws SubmodelElementNotFoundException        on 404
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on other HTTP errors
     * @throws feign.RetryableException                on transport errors (connection refused, timeouts)
     */
    public void deleteAttachment(String idShortPath) {
        var path = checkPath(idShortPath);
        require(DELETE_FILE_BY_PATH);
        onElement(path, () -> api.deleteFile(path));
    }

    // --- Operations -------------------------------------------------------------------------------

    /**
     * Invokes the Operation at {@code idShortPath} synchronously. Requires SSP-001 or SSP-003.
     *
     * @param idShortPath idShort path of an Operation
     * @param request     input and in-output variables (aas4j {@code DefaultOperationRequest.Builder})
     * @return the result; a failed execution is reported in the result, not thrown
     * @throws SubmodelElementNotFoundException        on 404
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on other HTTP errors
     * @throws feign.RetryableException                on transport errors (connection refused, timeouts)
     */
    public OperationResult invokeOperation(String idShortPath, OperationRequest request) {
        var path = checkPath(idShortPath);
        Objects.requireNonNull(request, "request");
        require(INVOKE_OPERATION);
        return onElement(path, () -> api.invokeOperation(path, request));
    }

    /**
     * Invokes the Operation at {@code idShortPath} synchronously with ValueOnly arguments. Requires SSP-001 or
     * SSP-003.
     *
     * @param idShortPath idShort path of an Operation
     * @param request     argument values keyed by idShort
     * @throws SubmodelElementNotFoundException        on 404
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on other HTTP errors
     * @throws feign.RetryableException                on transport errors (connection refused, timeouts)
     */
    public OperationResultValueOnly invokeOperationValueOnly(String idShortPath, OperationRequestValueOnly request) {
        var path = checkPath(idShortPath);
        Objects.requireNonNull(request, "request");
        require(INVOKE_OPERATION_VALUE_ONLY);
        return onElement(path, () -> api.invokeOperationValueOnly(path, request));
    }

    /**
     * Starts the Operation at {@code idShortPath} asynchronously. Returns after the server's 202 response; track
     * the execution with {@link #getOperationStatus} or {@link #awaitOperationResult}. V3.1.2+ servers require
     * {@code clientTimeoutDuration}. Requires SSP-001.
     *
     * @param idShortPath idShort path of an Operation
     * @param request     input and in-output variables
     * @return the handle of the execution
     * @throws SubmodelElementNotFoundException        on 404 (the Operation does not exist, or the server has no
     *                                                 asynchronous invocation route)
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws IllegalStateException                   if the server answers 2xx other than 202 or sends no
     *                                                 {@code Location}
     * @throws AasClientException                      on other HTTP errors
     * @throws feign.RetryableException                on transport errors (connection refused, timeouts)
     */
    public AsyncHandle invokeOperationAsync(String idShortPath, OperationRequest request) {
        var path = checkPath(idShortPath);
        Objects.requireNonNull(request, "request");
        require(INVOKE_OPERATION_ASYNC);
        return onElement(path, () -> AsyncResponses.toHandle("SubmodelService#invokeAsync",
                asyncApi.invokeOperationAsync(path, request)));
    }

    /**
     * Starts the Operation at {@code idShortPath} asynchronously with ValueOnly arguments. V3.1.2+ servers require
     * {@code clientTimeoutDuration}. Requires SSP-001.
     *
     * @param idShortPath idShort path of an Operation
     * @param request     argument values keyed by idShort
     * @return the handle of the execution
     * @throws SubmodelElementNotFoundException        on 404 (the Operation does not exist, or the server has no
     *                                                 asynchronous invocation route)
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws IllegalStateException                   if the server answers 2xx other than 202 or sends no
     *                                                 {@code Location}
     * @throws AasClientException                      on other HTTP errors
     * @throws feign.RetryableException                on transport errors (connection refused, timeouts)
     */
    public AsyncHandle invokeOperationAsyncValueOnly(String idShortPath, OperationRequestValueOnly request) {
        var path = checkPath(idShortPath);
        Objects.requireNonNull(request, "request");
        require(INVOKE_OPERATION_ASYNC_VALUE_ONLY);
        return onElement(path, () -> AsyncResponses.toHandle("SubmodelService#invokeAsyncValueOnly",
                asyncApi.invokeOperationAsyncValueOnly(path, request)));
    }

    /**
     * Returns the status of an asynchronous execution: running (with its {@code BaseOperationResult}) or finished.
     * Requires SSP-001.
     *
     * @param idShortPath idShort path of the Operation
     * @param handle      the handle returned by {@link #invokeOperationAsync}
     * @throws NotFoundException                      on 404: the handle is unknown or expired, the Operation does
     *                                                 not exist or the server has no such route (they cannot be
     *                                                 told apart, so this is not a
     *                                                 {@link SubmodelElementNotFoundException})
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on other HTTP errors
     * @throws feign.RetryableException                on transport errors (connection refused, timeouts)
     */
    public AsyncStatus getOperationStatus(String idShortPath, AsyncHandle handle) {
        var path = checkPath(idShortPath);
        Objects.requireNonNull(handle, "handle");
        require(GET_OPERATION_ASYNC_STATUS);
        return AsyncResponses.toStatus("SubmodelService#operationStatus",
                asyncApi.getOperationStatus(path, handle.handleId()));
    }

    /**
     * Returns the result of a finished asynchronous execution. Requires SSP-001.
     *
     * @param idShortPath idShort path of the Operation
     * @param handle      the handle returned by {@link #invokeOperationAsync}
     * @throws NotFoundException                      on 404: the handle is unknown or expired, the Operation does
     *                                                 not exist or the server has no such route (they cannot be
     *                                                 told apart, so this is not a
     *                                                 {@link SubmodelElementNotFoundException})
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on other HTTP errors
     * @throws feign.RetryableException                on transport errors (connection refused, timeouts)
     */
    public OperationResult getOperationResult(String idShortPath, AsyncHandle handle) {
        var path = checkPath(idShortPath);
        Objects.requireNonNull(handle, "handle");
        require(GET_OPERATION_ASYNC_RESULT);
        return api.getOperationResult(path, handle.handleId());
    }

    /**
     * Returns the result of a finished asynchronous execution with ValueOnly arguments. Requires SSP-001.
     *
     * @param idShortPath idShort path of the Operation
     * @param handle      the handle returned by {@link #invokeOperationAsyncValueOnly}
     * @throws NotFoundException                      on 404: the handle is unknown or expired, the Operation does
     *                                                 not exist or the server has no such route (they cannot be
     *                                                 told apart, so this is not a
     *                                                 {@link SubmodelElementNotFoundException})
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on other HTTP errors
     * @throws feign.RetryableException                on transport errors (connection refused, timeouts)
     */
    public OperationResultValueOnly getOperationResultValueOnly(String idShortPath, AsyncHandle handle) {
        var path = checkPath(idShortPath);
        Objects.requireNonNull(handle, "handle");
        require(GET_OPERATION_ASYNC_RESULT_VALUE_ONLY);
        return api.getOperationResultValueOnly(path, handle.handleId());
    }

    /**
     * Polls the status until the execution has finished (302, or a final {@code executionState}), then returns
     * the result. Requires SSP-001; the profile is checked before the first request.
     *
     * @param idShortPath  idShort path of the Operation
     * @param handle       the handle returned by {@link #invokeOperationAsync}
     * @param timeout      maximum time to wait
     * @param pollInterval time between status requests
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AsyncTimeoutException                   if the execution has not finished within {@code timeout}
     * @throws NotFoundException                       on 404 (see {@link #getOperationStatus})
     * @throws AasClientException                      on HTTP errors
     * @throws feign.RetryableException                on transport errors (connection refused, timeouts)
     */
    public OperationResult awaitOperationResult(String idShortPath, AsyncHandle handle, Duration timeout,
                                                Duration pollInterval) {
        checkPath(idShortPath);
        Objects.requireNonNull(handle, "handle");
        require(GET_OPERATION_ASYNC_STATUS);
        require(GET_OPERATION_ASYNC_RESULT);
        return AsyncResponses.await(() -> getOperationStatus(idShortPath, handle),
                () -> getOperationResult(idShortPath, handle), timeout, pollInterval);
    }

    /**
     * Like {@link #awaitOperationResult}, but fetches the ValueOnly result. Requires SSP-001.
     *
     * @param idShortPath  idShort path of the Operation
     * @param handle       the handle returned by {@link #invokeOperationAsyncValueOnly}
     * @param timeout      maximum time to wait
     * @param pollInterval time between status requests
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AsyncTimeoutException                   if the execution has not finished within {@code timeout}
     * @throws NotFoundException                       on 404 (see {@link #getOperationStatus})
     * @throws AasClientException                      on HTTP errors
     * @throws feign.RetryableException                on transport errors (connection refused, timeouts)
     */
    public OperationResultValueOnly awaitOperationResultValueOnly(String idShortPath, AsyncHandle handle,
                                                                  Duration timeout, Duration pollInterval) {
        checkPath(idShortPath);
        Objects.requireNonNull(handle, "handle");
        require(GET_OPERATION_ASYNC_STATUS);
        require(GET_OPERATION_ASYNC_RESULT_VALUE_ONLY);
        return AsyncResponses.await(() -> getOperationStatus(idShortPath, handle),
                () -> getOperationResultValueOnly(idShortPath, handle), timeout, pollInterval);
    }

    // --- Serialization ----------------------------------------------------------------------------

    /**
     * {@code GET /serialization} at the service root: an environment with the given shells and submodels, as
     * JSON, XML or AASX. Requires SSP-001 or SSP-002.
     *
     * @param aasIds                     raw identifiers of shells; empty for none
     * @param submodelIds                raw identifiers of submodels; empty for none
     * @param includeConceptDescriptions whether concept descriptions are included
     * @param format                     the format; selects the {@code Accept} header for the active API version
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

    // --- Helpers ----------------------------------------------------------------------------------

    /**
     * Validates an idShort path before it becomes part of a URL: idShorts separated by {@code .}, each optionally
     * followed by list indices. The idShort rule is the AAS metamodel's (AASd-002 as of V3.0/V3.1: a letter, then
     * letters, digits, {@code _} and {@code -}); the server checks the finer details, such as a trailing hyphen.
     */
    private static String checkPath(String idShortPath) {
        Objects.requireNonNull(idShortPath, "idShortPath");
        if (idShortPath.isBlank()) {
            throw new IllegalArgumentException("idShortPath must not be blank");
        }
        if (!ID_SHORT_PATH.matcher(idShortPath).matches()) {
            throw new IllegalArgumentException("Invalid idShortPath '" + idShortPath
                    + "': expected idShorts ([A-Za-z][A-Za-z0-9_-]*) separated by '.', each optionally followed by"
                    + " list indices such as [0]");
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
