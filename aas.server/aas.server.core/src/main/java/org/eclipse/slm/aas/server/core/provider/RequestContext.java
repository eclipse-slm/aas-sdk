package org.eclipse.slm.aas.server.core.provider;

import org.eclipse.slm.aas.core.version.ApiVersion;

import java.net.URI;
import java.security.Principal;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.TreeMap;

/**
 * What a provider knows about the request it serves. Immutable; created by the SDK (tests use {@link #of} or
 * {@link #builder()}). A final class with accessors rather than a record, so that further properties can be added
 * without breaking providers.
 */
public final class RequestContext {

    private static final URI DEFAULT_BASE_URL = URI.create("http://localhost");

    /**
     * Request headers that are never put into a context: session cookies and proxy credentials are of no use to a
     * provider and would only spread secrets (into change events, logs of listeners, ...).
     */
    private static final java.util.Set<String> EXCLUDED_HEADERS = excludedHeaders();

    private final ApiVersion apiVersion;
    private final URI externalBaseUrl;
    private final Map<String, String> pathVariables;
    private final Optional<Principal> principal;
    private final Optional<String> bearerToken;
    private final String servicePath;
    private final Map<String, List<String>> headers;

    private RequestContext(Builder builder) {
        this.apiVersion = Objects.requireNonNull(builder.apiVersion, "apiVersion");
        this.externalBaseUrl = builder.externalBaseUrl == null ? DEFAULT_BASE_URL : builder.externalBaseUrl;
        this.pathVariables = Map.copyOf(builder.pathVariables);
        this.principal = Optional.ofNullable(builder.principal);
        this.bearerToken = Optional.ofNullable(builder.bearerToken);
        this.servicePath = builder.servicePath == null ? "" : builder.servicePath.replaceAll("/+$", "");
        if (!servicePath.isEmpty() && !servicePath.startsWith("/")) {
            throw new IllegalArgumentException("servicePath must start with '/': " + builder.servicePath);
        }
        var copy = new TreeMap<String, List<String>>(String.CASE_INSENSITIVE_ORDER);
        builder.headers.forEach((name, values) -> {
            if (!EXCLUDED_HEADERS.contains(name)) {
                copy.put(name, List.copyOf(values));
            }
        });
        this.headers = Collections.unmodifiableMap(copy);
    }

    private static java.util.Set<String> excludedHeaders() {
        var names = new java.util.TreeSet<String>(String.CASE_INSENSITIVE_ORDER);
        names.addAll(List.of("Cookie", "Proxy-Authorization"));
        return Collections.unmodifiableSet(names);
    }

    /** A context without caller and path variables, base URL {@code http://localhost}; for tests. */
    public static RequestContext of(ApiVersion apiVersion) {
        return builder().apiVersion(apiVersion).build();
    }

    public static Builder builder() {
        return new Builder();
    }

    /** The API version of the endpoint. */
    public ApiVersion apiVersion() {
        return apiVersion;
    }

    /**
     * The URL of the application root as the client sees it (the endpoint's {@code externalBaseUrl} if set,
     * otherwise derived from the request), without the endpoint's base path; pass it to
     * {@code AasEndpoint.submodelUrl(...)} to build links.
     */
    public URI externalBaseUrl() {
        return externalBaseUrl;
    }

    /** The values of the base path's variables, decoded, e.g. {@code offeringId -> 42}. */
    public Map<String, String> pathVariables() {
        return pathVariables;
    }

    /** The authenticated caller, if any. */
    public Optional<Principal> principal() {
        return principal;
    }

    /**
     * The caller's bearer token, if the adapter knows it (Spring: the token of the OAuth2 authentication, else the
     * {@code Authorization: Bearer} request header); forward it to call other services on the caller's behalf.
     *
     * <p>A token taken from the {@code Authorization} header (the fallback) is not validated by the SDK and may
     * not belong to {@link #principal()}. Never use it for authorisation decisions; use it only to forward it
     * downstream.
     */
    public Optional<String> bearerToken() {
        return bearerToken;
    }

    /**
     * The endpoint's base path with its variables filled in, percent-encoded, e.g. {@code /api/t1}; empty for an
     * endpoint at the application root (and in contexts built without it).
     */
    public String servicePath() {
        return servicePath;
    }

    /**
     * The URL of the endpoint as the client sees it: {@link #externalBaseUrl()} (without trailing slashes) followed
     * by {@link #servicePath()}, e.g. {@code https://host/app/api/t1}; the same as
     * {@code AasEndpoint.serviceUrl(ctx.externalBaseUrl(), ctx.pathVariables())}.
     */
    public String serviceUrl() {
        return externalBaseUrl.toString().replaceAll("/+$", "") + servicePath;
    }

    /**
     * The request headers (names case-insensitive); empty for contexts without request, such as those of a
     * {@code RegistrySynchronizer}. {@code Cookie} and {@code Proxy-Authorization} are left out (also when given to
     * the builder); {@code Authorization} is kept, like {@link #bearerToken()}. Header values may still be secrets
     * (credentials, API keys): never log them.
     */
    public Map<String, List<String>> headers() {
        return headers;
    }

    /** All values of a request header (name case-insensitive); empty if absent. */
    public List<String> header(String name) {
        return headers.getOrDefault(Objects.requireNonNull(name, "name"), List.of());
    }

    /**
     * The value of a base path variable.
     *
     * @throws IllegalArgumentException if the endpoint's base path has no such variable
     */
    public String pathVariable(String name) {
        var value = pathVariables.get(name);
        if (value == null) {
            throw new IllegalArgumentException("No path variable '" + name + "'; known: " + pathVariables.keySet());
        }
        return value;
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof RequestContext other && apiVersion == other.apiVersion
                && externalBaseUrl.equals(other.externalBaseUrl) && pathVariables.equals(other.pathVariables)
                && principal.equals(other.principal) && bearerToken.equals(other.bearerToken)
                && servicePath.equals(other.servicePath) && headers.equals(other.headers);
    }

    @Override
    public int hashCode() {
        return Objects.hash(apiVersion, externalBaseUrl, pathVariables, principal, bearerToken, servicePath, headers);
    }

    @Override
    public String toString() {
        // the bearer token and header values may be secrets and are not printed
        return "RequestContext[apiVersion=" + apiVersion + ", externalBaseUrl=" + externalBaseUrl
                + ", servicePath=" + servicePath + ", pathVariables=" + pathVariables + ", principal=" + principal
                + ", bearerToken=" + (bearerToken.isPresent() ? "<present>" : "<none>") + ", headers="
                + headers.keySet() + "]";
    }

    /** Builder of {@link RequestContext}; {@code apiVersion} is required. */
    public static final class Builder {

        private ApiVersion apiVersion;
        private URI externalBaseUrl;
        private Map<String, String> pathVariables = Map.of();
        private Principal principal;
        private String bearerToken;
        private String servicePath;
        private final Map<String, List<String>> headers = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);

        private Builder() {
        }

        public Builder apiVersion(ApiVersion apiVersion) {
            this.apiVersion = apiVersion;
            return this;
        }

        /** Default {@code http://localhost}. */
        public Builder externalBaseUrl(URI externalBaseUrl) {
            this.externalBaseUrl = externalBaseUrl;
            return this;
        }

        public Builder pathVariables(Map<String, String> pathVariables) {
            this.pathVariables = pathVariables == null ? Map.of() : pathVariables;
            return this;
        }

        /** {@code null}: no caller. */
        public Builder principal(Principal principal) {
            this.principal = principal;
            return this;
        }

        /** {@code null}: no token. */
        public Builder bearerToken(String bearerToken) {
            this.bearerToken = bearerToken;
            return this;
        }

        /**
         * The endpoint's expanded base path, e.g. {@code /api/t1}; default empty (endpoint at the root).
         *
         * @throws IllegalArgumentException (from {@link #build()}) if not empty and not starting with {@code /}
         */
        public Builder servicePath(String servicePath) {
            this.servicePath = servicePath;
            return this;
        }

        /** Adds the request headers (all values of all names); {@code null}: none. */
        public Builder headers(Map<String, List<String>> headers) {
            if (headers != null) {
                headers.forEach((name, values) -> {
                    var all = new java.util.ArrayList<>(this.headers.getOrDefault(name, List.of()));
                    all.addAll(values);
                    this.headers.put(Objects.requireNonNull(name, "name"), all);
                });
            }
            return this;
        }

        /** Adds a value to a request header. */
        public Builder header(String name, String value) {
            return headers(Map.of(name, List.of(Objects.requireNonNull(value, "value"))));
        }

        /**
         * @throws NullPointerException if the API version is not set
         */
        public RequestContext build() {
            return new RequestContext(this);
        }
    }
}
