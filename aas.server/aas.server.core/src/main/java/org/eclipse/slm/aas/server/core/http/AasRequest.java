package org.eclipse.slm.aas.server.core.http;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.security.Principal;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.TreeMap;

/**
 * A framework-neutral HTTP request, as an adapter (e.g. {@code aas.server.spring}) hands it to
 * {@code AasEndpointHandler}. The core parses path, query and ids itself, so that every adapter behaves the same.
 *
 * @param method      the HTTP method in upper case, e.g. {@code GET}
 * @param rawPath     the path within the application, still percent-encoded, starting with {@code /}, without
 *                    context path and query, e.g. {@code /api/submodels/dXJuOng/submodel-elements/A%5B0%5D}
 * @param rawQuery    the query string, still percent-encoded and without {@code ?}; {@code null} or empty if none
 * @param headers     request headers; names are matched case-insensitively
 * @param baseUrl     the URL of the application root as the client sees it ({@code scheme://host[:port][/context]}),
 *                    used for {@code RequestContext.externalBaseUrl()} unless the endpoint sets its own
 * @param principal   the authenticated caller, if any
 * @param bearerToken the caller's bearer token, if the adapter knows it
 * @param body        opens the request body; read at most once (unused by the read endpoints)
 */
public record AasRequest(String method, String rawPath, String rawQuery, Map<String, List<String>> headers,
                         URI baseUrl, Optional<Principal> principal, Optional<String> bearerToken, Body body) {

    /** Opens the request body. */
    @FunctionalInterface
    public interface Body {

        Body EMPTY = InputStream::nullInputStream;

        InputStream open() throws IOException;
    }

    public AasRequest {
        method = Objects.requireNonNull(method, "method").toUpperCase(Locale.ROOT);
        Objects.requireNonNull(rawPath, "rawPath");
        if (!rawPath.startsWith("/")) {
            throw new IllegalArgumentException("rawPath must start with '/': " + rawPath);
        }
        var copy = new TreeMap<String, List<String>>(String.CASE_INSENSITIVE_ORDER);
        if (headers != null) {
            headers.forEach((name, values) -> copy.put(name, List.copyOf(values)));
        }
        headers = java.util.Collections.unmodifiableMap(copy);
        Objects.requireNonNull(baseUrl, "baseUrl");
        principal = principal == null ? Optional.empty() : principal;
        bearerToken = bearerToken == null ? Optional.empty() : bearerToken;
        body = body == null ? Body.EMPTY : body;
    }

    /**
     * A request without headers, caller and body, with base URL {@code http://localhost}; for tests and simple
     * adapters.
     *
     * @param method    the HTTP method
     * @param pathAndQuery raw path with optional raw query, e.g. {@code /submodels?limit=2}
     */
    public static AasRequest of(String method, String pathAndQuery) {
        var q = pathAndQuery.indexOf('?');
        var path = q < 0 ? pathAndQuery : pathAndQuery.substring(0, q);
        var query = q < 0 ? null : pathAndQuery.substring(q + 1);
        return new AasRequest(method, path, query, Map.of(), URI.create("http://localhost"), Optional.empty(),
                Optional.empty(), Body.EMPTY);
    }

    /** All values of a header; empty if absent. */
    public List<String> header(String name) {
        return headers.getOrDefault(name, List.of());
    }

    public AasRequest withHeader(String name, String value) {
        var copy = new TreeMap<String, List<String>>(String.CASE_INSENSITIVE_ORDER);
        copy.putAll(headers);
        var values = new ArrayList<>(copy.getOrDefault(name, List.of()));
        values.add(value);
        copy.put(name, values);
        return new AasRequest(method, rawPath, rawQuery, copy, baseUrl, principal, bearerToken, body);
    }

    public AasRequest withBaseUrl(URI baseUrl) {
        return new AasRequest(method, rawPath, rawQuery, headers, baseUrl, principal, bearerToken, body);
    }

    public AasRequest withCaller(Principal principal, String bearerToken) {
        return new AasRequest(method, rawPath, rawQuery, headers, baseUrl, Optional.ofNullable(principal),
                Optional.ofNullable(bearerToken), body);
    }
}
