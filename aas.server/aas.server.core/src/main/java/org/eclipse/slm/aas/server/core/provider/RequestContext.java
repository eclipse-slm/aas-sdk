package org.eclipse.slm.aas.server.core.provider;

import org.eclipse.slm.aas.core.version.ApiVersion;

import java.net.URI;
import java.security.Principal;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * What a provider knows about the request it serves.
 *
 * @param apiVersion      the API version of the endpoint
 * @param externalBaseUrl the URL of the application root as the client sees it (the endpoint's
 *                        {@code externalBaseUrl} if set, otherwise derived from the request), without the endpoint's
 *                        base path; pass it to {@code AasEndpoint.submodelUrl(...)} to build links
 * @param pathVariables   the values of the base path's variables, decoded, e.g. {@code offeringId -> 42}
 * @param principal       the authenticated caller, if any
 * @param bearerToken     the caller's bearer token, if the adapter knows it (Spring: from the
 *                        {@code JwtAuthenticationToken}); forward it to call other services on the caller's behalf
 */
public record RequestContext(ApiVersion apiVersion, URI externalBaseUrl, Map<String, String> pathVariables,
                             Optional<Principal> principal, Optional<String> bearerToken) {

    public RequestContext {
        Objects.requireNonNull(apiVersion, "apiVersion");
        Objects.requireNonNull(externalBaseUrl, "externalBaseUrl");
        pathVariables = pathVariables == null ? Map.of() : Map.copyOf(pathVariables);
        principal = principal == null ? Optional.empty() : principal;
        bearerToken = bearerToken == null ? Optional.empty() : bearerToken;
    }

    /** A context without caller and path variables, base URL {@code http://localhost}; for tests. */
    public static RequestContext of(ApiVersion apiVersion) {
        return new RequestContext(apiVersion, URI.create("http://localhost"), Map.of(), Optional.empty(),
                Optional.empty());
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
}
