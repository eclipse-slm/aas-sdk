package org.eclipse.slm.aas.server.core.endpoint;

import org.eclipse.slm.aas.core.id.IdEncoder;
import org.eclipse.slm.aas.core.version.ApiVersion;
import org.eclipse.slm.aas.server.core.internal.routing.RouteParser;
import org.eclipse.slm.aas.server.core.provider.ConceptDescriptionProvider;
import org.eclipse.slm.aas.server.core.provider.RequestContext;
import org.eclipse.slm.aas.server.core.provider.ShellProvider;
import org.eclipse.slm.aas.server.core.provider.SubmodelProvider;

import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;

/**
 * One AAS API endpoint of an application: a base path (which may contain variables), an API version and the
 * providers it serves. Immutable and thread-safe; an adapter such as {@code aas.server.spring} turns every
 * {@code AasEndpoint} bean into routes.
 *
 * <pre>{@code
 * AasEndpoint.builder("/services/offerings/{offeringId}/versions")
 *         .apiVersion(ApiVersion.V3_0)
 *         .shells(offeringVersionShells)
 *         .submodels(softwareNameplate, requirements)
 *         .conceptDescriptions(cds)
 *         .listErrors(ListErrorPolicy.SKIP_AND_LOG)
 *         .externalBaseUrl(URI.create("https://slm.example.com/service-management"))   // optional
 *         .build();
 *
 * AasEndpoint.builder("/resources/types")       // a single-shell endpoint: /resources/types/aas, /aas/submodels/…
 *         .shells(resourceTypesShell)
 *         .submodels(resourceTypeSubmodels)
 *         .aasService(ResourceTypesShellProvider.SHELL_ID)
 *         .build();
 * }</pre>
 *
 * <p>The endpoint serves the read profiles of what it has: with submodel providers the Submodel Repository
 * ({@code /submodels/…}), with shell providers the AAS Repository ({@code /shells/…}, including the superpaths
 * {@code /shells/{aasId}/submodels/{smId}/…}; switched off by {@link Builder#shellRepository(boolean)
 * shellRepository(false)}), with {@link Builder#aasService(String) aasService} the AAS Service of one shell
 * ({@code /aas/…}), with concept description providers the Concept Description Repository
 * ({@code /concept-descriptions/…}); always {@code /description} and {@code /serialization}.
 *
 * <p>A resource endpoint that offers only the AAS Service of the shell of one resource, next to its submodels:
 *
 * <pre>{@code
 * AasEndpoint.builder("/resources/{resourceId}")
 *         .shells(resourceShells)
 *         .shellRepository(false)       // no /shells: the shell is reachable as /resources/{resourceId}/aas only
 *         .aasService(ctx -> "Resource_" + ctx.pathVariable("resourceId"))
 *         .submodels(resourceSubmodels)  // still served as /resources/{resourceId}/submodels
 *         .build();
 * }</pre>
 */
public final class AasEndpoint {

    /** The default of {@link Builder#maxRequestBodySize}: 16 MiB. */
    public static final long DEFAULT_MAX_REQUEST_BODY_SIZE = 16L * 1024 * 1024;

    private final BasePath basePath;
    private final ApiVersion apiVersion;
    private final List<ShellProvider> shellProviders;
    private final List<SubmodelProvider> submodelProviders;
    private final List<ConceptDescriptionProvider> conceptDescriptionProviders;
    private final Function<RequestContext, String> aasServiceShellId;
    private final boolean shellRepository;
    private final ListErrorPolicy listErrorPolicy;
    private final URI externalBaseUrl;
    private final AsyncOperations asyncOperations;
    private final long maxRequestBodySize;
    private final List<AasChangeListener> changeListeners;

    private AasEndpoint(Builder builder) {
        this.basePath = builder.basePath;
        this.apiVersion = builder.apiVersion;
        this.shellProviders = List.copyOf(builder.shellProviders);
        this.submodelProviders = List.copyOf(builder.submodelProviders);
        this.conceptDescriptionProviders = List.copyOf(builder.conceptDescriptionProviders);
        this.aasServiceShellId = builder.aasServiceShellId;
        this.shellRepository = builder.shellRepository;
        this.listErrorPolicy = builder.listErrorPolicy;
        this.externalBaseUrl = builder.externalBaseUrl;
        this.asyncOperations = builder.asyncOperations != null ? builder.asyncOperations : AsyncOperations.defaults();
        this.maxRequestBodySize = builder.maxRequestBodySize;
        this.changeListeners = List.copyOf(builder.changeListeners);
    }

    /**
     * Starts an endpoint.
     *
     * @param basePath the path below the application root, e.g. {@code /resources} or
     *                 {@code /services/offerings/{offeringId}/versions}; {@code ""} or {@code "/"} for the root
     * @throws IllegalArgumentException if the base path is invalid (see {@link BasePath#parse(String)})
     */
    public static Builder builder(String basePath) {
        return new Builder(BasePath.parse(basePath));
    }

    public BasePath basePath() {
        return basePath;
    }

    public ApiVersion apiVersion() {
        return apiVersion;
    }

    /** The shell providers in registration order (the first that handles an id wins). */
    public List<ShellProvider> shellProviders() {
        return shellProviders;
    }

    /** The submodel providers in registration order (the first that handles an id wins). */
    public List<SubmodelProvider> submodelProviders() {
        return submodelProviders;
    }

    /** The concept description providers in registration order (the first that handles an id wins). */
    public List<ConceptDescriptionProvider> conceptDescriptionProviders() {
        return conceptDescriptionProviders;
    }

    /**
     * Whether the endpoint serves the AAS Repository ({@code /shells/…}): it has shell providers and
     * {@link Builder#shellRepository(boolean) shellRepository} is not switched off. The shell providers of an
     * endpoint without it only resolve the shell of the AAS Service form.
     */
    public boolean servesShellRepository() {
        return shellRepository && !shellProviders.isEmpty();
    }

    /** Whether the endpoint serves the AAS Service form {@code /aas/…} (see {@link Builder#aasService(String)}). */
    public boolean hasAasService() {
        return aasServiceShellId != null;
    }

    /**
     * The id of the shell that {@code /aas/…} serves for this request, or empty if the endpoint has no AAS Service
     * form or the configured function returned {@code null} or a blank id. An exception of the function is passed on.
     */
    public Optional<String> aasServiceShellId(RequestContext ctx) {
        if (aasServiceShellId == null) {
            return Optional.empty();
        }
        return Optional.ofNullable(aasServiceShellId.apply(ctx)).filter(id -> !id.isBlank());
    }

    public ListErrorPolicy listErrorPolicy() {
        return listErrorPolicy;
    }

    /** The configured external base URL; if empty, the adapter derives it from each request. */
    public Optional<URI> externalBaseUrl() {
        return Optional.ofNullable(externalBaseUrl);
    }

    /** How asynchronous operation calls run (see {@link Builder#asyncOperations}). */
    public AsyncOperations asyncOperations() {
        return asyncOperations;
    }

    /** The largest request body the endpoint reads, in bytes (see {@link Builder#maxRequestBodySize}). */
    public long maxRequestBodySize() {
        return maxRequestBodySize;
    }

    /** The listeners told about the changes of successful writes, in registration order (see {@link AasChangeListener}). */
    public List<AasChangeListener> changeListeners() {
        return changeListeners;
    }

    /**
     * The URL of the endpoint itself, e.g. {@code https://host/app/services/offerings/42/versions}.
     *
     * @param baseUrl       the application root as the client sees it (e.g. {@link RequestContext#externalBaseUrl()})
     * @param pathVariables values of all base path variables
     * @throws IllegalArgumentException if a path variable is missing
     */
    public String serviceUrl(URI baseUrl, Map<String, String> pathVariables) {
        Objects.requireNonNull(baseUrl, "baseUrl");
        var root = baseUrl.toString();
        while (root.endsWith("/")) {
            root = root.substring(0, root.length() - 1);
        }
        return root + basePath.expand(pathVariables);
    }

    /**
     * The URL of a submodel in this endpoint's Submodel Repository: {@code serviceUrl + /submodels/<Base64URL(id)>};
     * for submodel descriptors and links.
     *
     * @throws IllegalArgumentException if a path variable is missing or the id is blank
     * @throws IllegalStateException    if the endpoint has no submodel providers
     */
    public String submodelUrl(URI baseUrl, Map<String, String> pathVariables, String submodelId) {
        require(!submodelProviders.isEmpty(), "submodel providers", "/submodels");
        return serviceUrl(baseUrl, pathVariables) + "/submodels/" + IdEncoder.encode(submodelId);
    }

    /** {@link #submodelUrl(URI, Map, String)} with the base URL and path variables of the current request. */
    public String submodelUrl(RequestContext ctx, String submodelId) {
        return submodelUrl(ctx.externalBaseUrl(), ctx.pathVariables(), submodelId);
    }

    /**
     * The URL of a shell in this endpoint's AAS Repository: {@code serviceUrl + /shells/<Base64URL(id)>}; the
     * endpoint of an AAS descriptor.
     *
     * @throws IllegalArgumentException if a path variable is missing or the id is blank
     * @throws IllegalStateException    if the endpoint does not serve the AAS Repository (no shell providers, or
     *                                   {@link Builder#shellRepository(boolean) shellRepository(false)})
     */
    public String shellUrl(URI baseUrl, Map<String, String> pathVariables, String shellId) {
        require(servesShellRepository(), "AAS Repository (shell providers)", "/shells");
        return serviceUrl(baseUrl, pathVariables) + "/shells/" + IdEncoder.encode(shellId);
    }

    /** {@link #shellUrl(URI, Map, String)} with the base URL and path variables of the current request. */
    public String shellUrl(RequestContext ctx, String shellId) {
        return shellUrl(ctx.externalBaseUrl(), ctx.pathVariables(), shellId);
    }

    /**
     * The URL of a submodel below its shell: {@code serviceUrl + /shells/<Base64URL(shellId)>/submodels/
     * <Base64URL(submodelId)>}; the endpoint of a submodel descriptor inside an AAS descriptor.
     *
     * @throws IllegalArgumentException if a path variable is missing or an id is blank
     * @throws IllegalStateException    if the endpoint does not serve the AAS Repository
     */
    public String superpathSubmodelUrl(URI baseUrl, Map<String, String> pathVariables, String shellId,
                                       String submodelId) {
        return shellUrl(baseUrl, pathVariables, shellId) + "/submodels/" + IdEncoder.encode(submodelId);
    }

    /** {@link #superpathSubmodelUrl(URI, Map, String, String)} with the base URL and path variables of the request. */
    public String superpathSubmodelUrl(RequestContext ctx, String shellId, String submodelId) {
        return superpathSubmodelUrl(ctx.externalBaseUrl(), ctx.pathVariables(), shellId, submodelId);
    }

    /**
     * The URL of the AAS Service form of this endpoint: {@code serviceUrl + /aas}.
     *
     * @throws IllegalArgumentException if a path variable is missing
     * @throws IllegalStateException    if the endpoint has no AAS Service form, or if its shell id function yields
     *                                   {@code null} or a blank id for these path variables (the function sees a
     *                                   context with the base URL and path variables only, no caller)
     */
    public String aasServiceUrl(URI baseUrl, Map<String, String> pathVariables) {
        require(hasAasService(), "an AAS Service form", "/aas");
        var ctx = RequestContext.builder().apiVersion(apiVersion).externalBaseUrl(baseUrl)
                .pathVariables(pathVariables).build();
        requireShellId(ctx);
        return serviceUrl(baseUrl, pathVariables) + "/aas";
    }

    /** {@link #aasServiceUrl(URI, Map)} with the base URL and path variables of the current request. */
    public String aasServiceUrl(RequestContext ctx) {
        require(hasAasService(), "an AAS Service form", "/aas");
        requireShellId(ctx);
        return serviceUrl(ctx.externalBaseUrl(), ctx.pathVariables()) + "/aas";
    }

    private void requireShellId(RequestContext ctx) {
        if (aasServiceShellId(ctx).isEmpty()) {
            throw new IllegalStateException("The AAS Service form of the endpoint '" + basePath
                    + "' has no shell id for the path variables " + ctx.pathVariables()
                    + ": the function returned null or a blank id, so /aas answers 404 here");
        }
    }

    /**
     * The URL of a submodel in the AAS Service form: {@code serviceUrl + /aas/submodels/<Base64URL(id)>}.
     *
     * @throws IllegalArgumentException if a path variable is missing or the id is blank
     * @throws IllegalStateException    if the endpoint has no AAS Service form
     */
    public String aasServiceSubmodelUrl(URI baseUrl, Map<String, String> pathVariables, String submodelId) {
        return aasServiceUrl(baseUrl, pathVariables) + "/submodels/" + IdEncoder.encode(submodelId);
    }

    /** {@link #aasServiceSubmodelUrl(URI, Map, String)} with the base URL and path variables of the request. */
    public String aasServiceSubmodelUrl(RequestContext ctx, String submodelId) {
        return aasServiceUrl(ctx) + "/submodels/" + IdEncoder.encode(submodelId);
    }

    /**
     * The URL of a concept description: {@code serviceUrl + /concept-descriptions/<Base64URL(id)>}.
     *
     * @throws IllegalArgumentException if a path variable is missing or the id is blank
     * @throws IllegalStateException    if the endpoint has no concept description providers
     */
    public String conceptDescriptionUrl(URI baseUrl, Map<String, String> pathVariables, String conceptDescriptionId) {
        require(!conceptDescriptionProviders.isEmpty(), "concept description providers", "/concept-descriptions");
        return serviceUrl(baseUrl, pathVariables) + "/concept-descriptions/" + IdEncoder.encode(conceptDescriptionId);
    }

    /** {@link #conceptDescriptionUrl(URI, Map, String)} with the base URL and path variables of the request. */
    public String conceptDescriptionUrl(RequestContext ctx, String conceptDescriptionId) {
        return conceptDescriptionUrl(ctx.externalBaseUrl(), ctx.pathVariables(), conceptDescriptionId);
    }

    private void require(boolean served, String what, String path) {
        if (!served) {
            throw new IllegalStateException("The endpoint '" + basePath + "' has no " + what + ", so it does not serve "
                    + path);
        }
    }

    /**
     * Whether a request could belong to this endpoint and to {@code other}, see
     * {@link BasePath#conflictsWith(BasePath, java.util.function.Predicate)}. Adapters refuse to serve such endpoints
     * together.
     */
    public boolean conflictsWith(AasEndpoint other) {
        return basePath.conflictsWith(other.basePath, RouteParser::isApiRoot);
    }

    @Override
    public String toString() {
        return "AasEndpoint{" + (basePath.toString().isEmpty() ? "/" : basePath) + ", " + apiVersion
                + ", shellProviders=" + (servesShellRepository() ? shellProviders.size() : 0) + ", submodelProviders=" + submodelProviders.size()
                + ", conceptDescriptionProviders=" + conceptDescriptionProviders.size()
                + (hasAasService() ? ", aasService" : "") + "}";
    }

    /** Builder of {@link AasEndpoint}. */
    public static final class Builder {

        private final BasePath basePath;
        private ApiVersion apiVersion = ApiVersion.latest();
        private final List<ShellProvider> shellProviders = new ArrayList<>();
        private final List<SubmodelProvider> submodelProviders = new ArrayList<>();
        private final List<ConceptDescriptionProvider> conceptDescriptionProviders = new ArrayList<>();
        private Function<RequestContext, String> aasServiceShellId;
        private boolean shellRepository = true;
        private ListErrorPolicy listErrorPolicy = ListErrorPolicy.FAIL;
        private URI externalBaseUrl;
        private AsyncOperations asyncOperations;
        private long maxRequestBodySize = DEFAULT_MAX_REQUEST_BODY_SIZE;
        private final List<AasChangeListener> changeListeners = new ArrayList<>();

        private Builder(BasePath basePath) {
            this.basePath = basePath;
        }

        /** The API version this endpoint serves; default {@link ApiVersion#latest()} (V3.2). */
        public Builder apiVersion(ApiVersion apiVersion) {
            this.apiVersion = Objects.requireNonNull(apiVersion, "apiVersion");
            return this;
        }

        /** Adds shell providers; the order is the routing order. */
        public Builder shells(ShellProvider... providers) {
            return shells(List.of(providers));
        }

        /** Adds shell providers; the order is the routing order. */
        public Builder shells(List<? extends ShellProvider> providers) {
            providers.forEach(p -> shellProviders.add(Objects.requireNonNull(p, "provider")));
            return this;
        }

        /** Adds submodel providers; the order is the routing order. */
        public Builder submodels(SubmodelProvider... providers) {
            return submodels(List.of(providers));
        }

        /** Adds submodel providers; the order is the routing order. */
        public Builder submodels(List<? extends SubmodelProvider> providers) {
            providers.forEach(p -> submodelProviders.add(Objects.requireNonNull(p, "provider")));
            return this;
        }

        /** Adds concept description providers; the order is the routing order. */
        public Builder conceptDescriptions(ConceptDescriptionProvider... providers) {
            return conceptDescriptions(List.of(providers));
        }

        /** Adds concept description providers; the order is the routing order. */
        public Builder conceptDescriptions(List<? extends ConceptDescriptionProvider> providers) {
            providers.forEach(p -> conceptDescriptionProviders.add(Objects.requireNonNull(p, "provider")));
            return this;
        }

        /**
         * Serves the AAS Service form {@code {base}/aas}, {@code /aas/asset-information}, {@code /aas/submodel-refs},
         * {@code /aas/submodels/{smId}/…} for the shell with this id, which the shell providers resolve like any
         * other id. Replaces the {@code aasServiceForm(boolean)} of the design draft: a boolean cannot say which
         * shell a single-shell endpoint serves.
         *
         * @param shellId the id of the shell, e.g. the fixed id of SLM's resource types shell
         */
        public Builder aasService(String shellId) {
            Objects.requireNonNull(shellId, "shellId");
            if (shellId.isBlank()) {
                throw new IllegalArgumentException("shellId must not be blank");
            }
            return aasService(ctx -> shellId);
        }

        /**
         * Serves the AAS Service form for a shell that depends on the request, typically on a base path variable:
         * {@code builder("/resources/{resourceId}").aasService(ctx -> "Resource_" +
         * ctx.pathVariables().get("resourceId"))}.
         *
         * <p>A {@code null} or blank result is answered with 404 and makes {@code aasServiceUrl} fail with an
         * {@code IllegalStateException}. An exception thrown by the function becomes a 500 {@code Result} while
         * serving a request, unless it is an {@code AasServerException}, which keeps its status (for example a
         * {@code ForbiddenException}). The function is called for every {@code /aas} request and must be fast.
         */
        public Builder aasService(Function<RequestContext, String> shellId) {
            this.aasServiceShellId = Objects.requireNonNull(shellId, "shellId");
            return this;
        }

        /**
         * Whether the endpoint serves the AAS Repository ({@code /shells}, its superpaths, {@code $reference} and
         * lists) for its shell providers; default {@code true}. With {@code false} the router does not claim
         * {@code /shells…} (the application keeps that path), AAS Repository SSP-002 is not announced in
         * {@code /description}, and {@code shellUrl} and {@code superpathSubmodelUrl} throw
         * {@code IllegalStateException}. The shell providers are still used to resolve the shell of the AAS Service
         * form, so {@code false} requires {@link #aasService}. Submodel providers are unaffected: {@code /submodels}
         * stays served if any are registered. {@code /serialization} contains only the AAS Service shell of the request
         * (any other {@code aasIds} value is a 404), plus the listable submodels and concept descriptions as usual.
         */
        public Builder shellRepository(boolean shellRepository) {
            this.shellRepository = shellRepository;
            return this;
        }

        /** What list endpoints do when a provider fails; default {@link ListErrorPolicy#FAIL}. */
        public Builder listErrors(ListErrorPolicy policy) {
            this.listErrorPolicy = Objects.requireNonNull(policy, "policy");
            return this;
        }

        /**
         * The application root as clients see it, e.g. {@code https://slm.example.com/service-management}; used
         * instead of the request URL for {@link RequestContext#externalBaseUrl()}. Must be absolute.
         */
        public Builder externalBaseUrl(URI externalBaseUrl) {
            Objects.requireNonNull(externalBaseUrl, "externalBaseUrl");
            if (!externalBaseUrl.isAbsolute() || externalBaseUrl.getRawQuery() != null
                    || externalBaseUrl.getRawFragment() != null) {
                throw new IllegalArgumentException("externalBaseUrl must be absolute, without query and fragment: "
                        + externalBaseUrl);
            }
            this.externalBaseUrl = externalBaseUrl;
            return this;
        }

        /**
         * How asynchronous operation calls of {@code OperationProvider}s run: executor, default timeout, result TTL
         * and the maximum number of executions; default {@link AsyncOperations#defaults()}.
         */
        public Builder asyncOperations(AsyncOperations asyncOperations) {
            this.asyncOperations = Objects.requireNonNull(asyncOperations, "asyncOperations");
            return this;
        }

        /**
         * The largest request body the endpoint reads, in bytes; default {@value AasEndpoint#DEFAULT_MAX_REQUEST_BODY_SIZE}
         * (16 MiB). Bodies are held in memory, so this bounds the memory of a write. A larger body is answered with
         * 413 Payload Too Large in the AAS error format: at once if its {@code Content-Length} says so, otherwise as
         * soon as more bytes are read. For {@code multipart/form-data} uploads that the adapter's framework parses,
         * the sum of the part sizes counts, and the framework's own limits apply first (Spring Boot:
         * {@code spring.servlet.multipart.max-file-size}, default 1 MB, and {@code max-request-size}, default 10 MB).
         *
         * @throws IllegalArgumentException if not positive
         */
        public Builder maxRequestBodySize(long bytes) {
            if (bytes < 1) {
                throw new IllegalArgumentException("maxRequestBodySize must be positive, was " + bytes);
            }
            this.maxRequestBodySize = bytes;
            return this;
        }

        /**
         * Adds listeners that are told about the changes of successful writes (shells and submodels created, updated
         * or deleted, submodel references added or removed); see {@link AasChangeListener} for when and how they are
         * called. A listener that needs the built endpoint, such as {@code RegistrySynchronizer.changeListener()}, is
         * registered on the handler instead: {@code AasEndpointHandler.of(endpoint, listeners)}, which the Spring
         * adapter does for every {@code AasChangeListener} bean.
         */
        public Builder changeListeners(AasChangeListener... listeners) {
            return changeListeners(List.of(listeners));
        }

        /** Adds listeners, see {@link #changeListeners(AasChangeListener...)}. */
        public Builder changeListeners(List<? extends AasChangeListener> listeners) {
            listeners.forEach(l -> changeListeners.add(Objects.requireNonNull(l, "listener")));
            return this;
        }

        /**
         * @throws IllegalStateException if no provider is registered, the AAS Service form is configured without
         *                               shell providers, or {@code shellRepository(false)} is set without an AAS
         *                               Service form
         */
        public AasEndpoint build() {
            if (shellProviders.isEmpty() && submodelProviders.isEmpty() && conceptDescriptionProviders.isEmpty()) {
                throw new IllegalStateException("An AasEndpoint needs at least one provider: " + basePath);
            }
            if (aasServiceShellId != null && shellProviders.isEmpty()) {
                throw new IllegalStateException("The AAS Service form of " + basePath + " needs a shell provider");
            }
            if (!shellRepository && aasServiceShellId == null) {
                throw new IllegalStateException("shellRepository(false) of " + basePath
                        + " requires aasService(...): the shell providers would serve nothing");
            }
            return new AasEndpoint(this);
        }
    }
}
