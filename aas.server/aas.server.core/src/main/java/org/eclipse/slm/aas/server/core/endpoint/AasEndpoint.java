package org.eclipse.slm.aas.server.core.endpoint;

import org.eclipse.slm.aas.core.id.IdEncoder;
import org.eclipse.slm.aas.core.version.ApiVersion;
import org.eclipse.slm.aas.server.core.internal.routing.RouteParser;
import org.eclipse.slm.aas.server.core.provider.RequestContext;
import org.eclipse.slm.aas.server.core.provider.SubmodelProvider;

import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * One AAS API endpoint of an application: a base path (which may contain variables), an API version and the
 * providers it serves. Immutable and thread-safe; an adapter such as {@code aas.server.spring} turns every
 * {@code AasEndpoint} bean into routes.
 *
 * <pre>{@code
 * AasEndpoint.builder("/services/offerings/{offeringId}/versions")
 *         .apiVersion(ApiVersion.V3_0)
 *         .submodels(softwareNameplate, requirements)
 *         .listErrors(ListErrorPolicy.SKIP_AND_LOG)
 *         .externalBaseUrl(URI.create("https://slm.example.com/service-management"))   // optional
 *         .build();
 * }</pre>
 *
 * <p>Phase 2 serves the Submodel Repository read profile ({@code /submodels/…}), {@code /description} and
 * {@code /serialization}; shells and concept descriptions follow in phase 3.
 */
public final class AasEndpoint {

    private final BasePath basePath;
    private final ApiVersion apiVersion;
    private final List<SubmodelProvider> submodelProviders;
    private final ListErrorPolicy listErrorPolicy;
    private final URI externalBaseUrl;

    private AasEndpoint(Builder builder) {
        this.basePath = builder.basePath;
        this.apiVersion = builder.apiVersion;
        this.submodelProviders = List.copyOf(builder.submodelProviders);
        this.listErrorPolicy = builder.listErrorPolicy;
        this.externalBaseUrl = builder.externalBaseUrl;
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

    /** The submodel providers in registration order (the first that handles an id wins). */
    public List<SubmodelProvider> submodelProviders() {
        return submodelProviders;
    }

    public ListErrorPolicy listErrorPolicy() {
        return listErrorPolicy;
    }

    /** The configured external base URL; if empty, the adapter derives it from each request. */
    public Optional<URI> externalBaseUrl() {
        return Optional.ofNullable(externalBaseUrl);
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
     */
    public String submodelUrl(URI baseUrl, Map<String, String> pathVariables, String submodelId) {
        return serviceUrl(baseUrl, pathVariables) + "/submodels/" + IdEncoder.encode(submodelId);
    }

    /** {@link #submodelUrl(URI, Map, String)} with the base URL and path variables of the current request. */
    public String submodelUrl(RequestContext ctx, String submodelId) {
        return submodelUrl(ctx.externalBaseUrl(), ctx.pathVariables(), submodelId);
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
                + ", submodelProviders=" + submodelProviders.size() + "}";
    }

    /** Builder of {@link AasEndpoint}. */
    public static final class Builder {

        private final BasePath basePath;
        private ApiVersion apiVersion = ApiVersion.latest();
        private final List<SubmodelProvider> submodelProviders = new ArrayList<>();
        private ListErrorPolicy listErrorPolicy = ListErrorPolicy.FAIL;
        private URI externalBaseUrl;

        private Builder(BasePath basePath) {
            this.basePath = basePath;
        }

        /** The API version this endpoint serves; default {@link ApiVersion#latest()} (V3.2). */
        public Builder apiVersion(ApiVersion apiVersion) {
            this.apiVersion = Objects.requireNonNull(apiVersion, "apiVersion");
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
         * @throws IllegalStateException if no provider is registered
         */
        public AasEndpoint build() {
            if (submodelProviders.isEmpty()) {
                throw new IllegalStateException("An AasEndpoint needs at least one provider: " + basePath);
            }
            return new AasEndpoint(this);
        }
    }
}
