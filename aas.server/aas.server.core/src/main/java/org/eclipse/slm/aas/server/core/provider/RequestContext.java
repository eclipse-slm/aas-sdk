package org.eclipse.slm.aas.server.core.provider;

import org.eclipse.slm.aas.core.version.ApiVersion;

import java.net.URI;
import java.security.Principal;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * What a provider knows about the request it serves. Immutable; created by the SDK (tests use {@link #of} or
 * {@link #builder()}). A final class with accessors rather than a record, so that further properties can be added
 * without breaking providers.
 */
public final class RequestContext {

    private static final URI DEFAULT_BASE_URL = URI.create("http://localhost");

    private final ApiVersion apiVersion;
    private final URI externalBaseUrl;
    private final Map<String, String> pathVariables;
    private final Optional<Principal> principal;
    private final Optional<String> bearerToken;

    private RequestContext(Builder builder) {
        this.apiVersion = Objects.requireNonNull(builder.apiVersion, "apiVersion");
        this.externalBaseUrl = builder.externalBaseUrl == null ? DEFAULT_BASE_URL : builder.externalBaseUrl;
        this.pathVariables = Map.copyOf(builder.pathVariables);
        this.principal = Optional.ofNullable(builder.principal);
        this.bearerToken = Optional.ofNullable(builder.bearerToken);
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
                && principal.equals(other.principal) && bearerToken.equals(other.bearerToken);
    }

    @Override
    public int hashCode() {
        return Objects.hash(apiVersion, externalBaseUrl, pathVariables, principal, bearerToken);
    }

    @Override
    public String toString() {
        // the bearer token is a secret and is not printed
        return "RequestContext[apiVersion=" + apiVersion + ", externalBaseUrl=" + externalBaseUrl
                + ", pathVariables=" + pathVariables + ", principal=" + principal + ", bearerToken="
                + (bearerToken.isPresent() ? "<present>" : "<none>") + "]";
    }

    /** Builder of {@link RequestContext}; {@code apiVersion} is required. */
    public static final class Builder {

        private ApiVersion apiVersion;
        private URI externalBaseUrl;
        private Map<String, String> pathVariables = Map.of();
        private Principal principal;
        private String bearerToken;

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
         * @throws NullPointerException if the API version is not set
         */
        public RequestContext build() {
            return new RequestContext(this);
        }
    }
}
