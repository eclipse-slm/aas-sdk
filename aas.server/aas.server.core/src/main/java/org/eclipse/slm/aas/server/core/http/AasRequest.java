package org.eclipse.slm.aas.server.core.http;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.security.Principal;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.TreeMap;
import java.util.function.Supplier;

/**
 * A framework-neutral HTTP request, as an adapter (e.g. {@code aas.server.spring}) hands it to
 * {@code AasEndpointHandler}. The core parses path, query and ids itself, so that every adapter behaves the same.
 * Immutable; a final class with accessors and a {@linkplain #builder() builder} rather than a record, so that
 * further properties can be added without breaking adapters.
 *
 * <ul>
 *   <li>{@link #method()}: the HTTP method in upper case, e.g. {@code GET}</li>
 *   <li>{@link #rawPath()}: the path within the application, still percent-encoded, starting with {@code /},
 *   without context path and query, e.g. {@code /api/submodels/dXJuOng/submodel-elements/A%5B0%5D}</li>
 *   <li>{@link #rawQuery()}: the query string, still percent-encoded and without {@code ?}; {@code null} or
 *   empty if none</li>
 *   <li>{@link #headers()}: request headers; names are matched case-insensitively</li>
 *   <li>{@link #baseUrl()}: the URL of the application root as the client sees it
 *   ({@code scheme://host[:port][/context]}), used for {@code RequestContext.externalBaseUrl()} unless the
 *   endpoint sets its own</li>
 *   <li>{@link #principal()}: the authenticated caller, if any</li>
 *   <li>{@link #bearerToken()}: the caller's bearer token, if the adapter knows it</li>
 *   <li>{@link #body()}: opens the request body; read at most once (unused by the read endpoints)</li>
 *   <li>{@link #formParts()}: the parts of a {@code multipart/form-data} body if the adapter's framework has
 *   already parsed it (and thereby consumed the body); empty otherwise, and the core parses {@link #body()}. An
 *   adapter may hand them over lazily ({@link Builder#formPartsSupplier}), so that only uploads read them.</li>
 * </ul>
 */
public final class AasRequest {

    /** Opens the request body. */
    @FunctionalInterface
    public interface Body {

        Body EMPTY = InputStream::nullInputStream;

        InputStream open() throws IOException;
    }

    private static final URI DEFAULT_BASE_URL = URI.create("http://localhost");

    private final String method;
    private final String rawPath;
    private final String rawQuery;
    private final Map<String, List<String>> headers;
    private final URI baseUrl;
    private final Optional<Principal> principal;
    private final Optional<String> bearerToken;
    private final Body body;
    private final Optional<List<FormPart>> formParts;
    private final Supplier<List<FormPart>> formPartsSupplier;
    private volatile Optional<List<FormPart>> suppliedFormParts;

    private AasRequest(Builder builder) {
        this.method = Objects.requireNonNull(builder.method, "method").toUpperCase(Locale.ROOT);
        this.rawPath = Objects.requireNonNull(builder.rawPath, "rawPath");
        if (!rawPath.startsWith("/")) {
            throw new IllegalArgumentException("rawPath must start with '/': " + rawPath);
        }
        this.rawQuery = builder.rawQuery;
        var copy = new TreeMap<String, List<String>>(String.CASE_INSENSITIVE_ORDER);
        builder.headers.forEach((name, values) -> copy.put(name, List.copyOf(values)));
        this.headers = Collections.unmodifiableMap(copy);
        this.baseUrl = builder.baseUrl == null ? DEFAULT_BASE_URL : builder.baseUrl;
        this.principal = Optional.ofNullable(builder.principal);
        this.bearerToken = Optional.ofNullable(builder.bearerToken);
        this.body = builder.body == null ? Body.EMPTY : builder.body;
        this.formParts = Optional.ofNullable(builder.formParts).map(List::copyOf);
        this.formPartsSupplier = builder.formParts == null ? builder.formPartsSupplier : null;
    }

    public static Builder builder() {
        return new Builder();
    }

    /**
     * A request without headers, caller and body, with base URL {@code http://localhost}; for tests and simple
     * adapters.
     *
     * @param method       the HTTP method
     * @param pathAndQuery raw path with optional raw query, e.g. {@code /submodels?limit=2}
     */
    public static AasRequest of(String method, String pathAndQuery) {
        var q = pathAndQuery.indexOf('?');
        return builder().method(method).rawPath(q < 0 ? pathAndQuery : pathAndQuery.substring(0, q))
                .rawQuery(q < 0 ? null : pathAndQuery.substring(q + 1)).build();
    }

    public String method() {
        return method;
    }

    public String rawPath() {
        return rawPath;
    }

    public String rawQuery() {
        return rawQuery;
    }

    public Map<String, List<String>> headers() {
        return headers;
    }

    public URI baseUrl() {
        return baseUrl;
    }

    public Optional<Principal> principal() {
        return principal;
    }

    public Optional<String> bearerToken() {
        return bearerToken;
    }

    public Body body() {
        return body;
    }

    /**
     * The parsed parts of a {@code multipart/form-data} body, if the adapter supplied them. A
     * {@linkplain Builder#formPartsSupplier supplier} is called on the first call only; its exceptions (e.g. an
     * {@code AasServerException} for a body that is too large) are passed on.
     */
    public Optional<List<FormPart>> formParts() {
        if (formPartsSupplier == null) {
            return formParts;
        }
        var supplied = suppliedFormParts;
        if (supplied == null) {
            synchronized (this) {
                supplied = suppliedFormParts;
                if (supplied == null) {
                    supplied = Optional.ofNullable(formPartsSupplier.get()).map(List::copyOf);
                    suppliedFormParts = supplied;
                }
            }
        }
        return supplied;
    }

    private List<FormPart> formParts0() {
        return formParts().orElse(null);
    }

    /** All values of a header; empty if absent. */
    public List<String> header(String name) {
        return headers.getOrDefault(name, List.of());
    }

    /** A copy with one more value for the header. */
    public AasRequest withHeader(String name, String value) {
        return toBuilder().header(name, value).build();
    }

    public AasRequest withBaseUrl(URI baseUrl) {
        return toBuilder().baseUrl(baseUrl).build();
    }

    public AasRequest withCaller(Principal principal, String bearerToken) {
        return toBuilder().principal(principal).bearerToken(bearerToken).build();
    }

    /** A builder initialised with this request. */
    public Builder toBuilder() {
        var builder = new Builder().method(method).rawPath(rawPath).rawQuery(rawQuery).baseUrl(baseUrl)
                .principal(principal.orElse(null)).bearerToken(bearerToken.orElse(null)).body(body)
                .formParts(formParts.orElse(null));
        if (formPartsSupplier != null) {
            builder.formPartsSupplier(this::formParts0);
        }
        headers.forEach((name, values) -> values.forEach(value -> builder.header(name, value)));
        return builder;
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof AasRequest other && method.equals(other.method) && rawPath.equals(other.rawPath)
                && Objects.equals(rawQuery, other.rawQuery) && headers.equals(other.headers)
                && baseUrl.equals(other.baseUrl) && principal.equals(other.principal)
                && bearerToken.equals(other.bearerToken) && body.equals(other.body)
                && formParts.equals(other.formParts) && Objects.equals(formPartsSupplier, other.formPartsSupplier);
    }

    @Override
    public int hashCode() {
        return Objects.hash(method, rawPath, rawQuery, headers, baseUrl, principal, bearerToken, body, formParts,
                formPartsSupplier);
    }

    @Override
    public String toString() {
        // header values and the bearer token may be secrets: only the header names are printed
        return "AasRequest[method=" + method + ", rawPath=" + rawPath + ", rawQuery=" + rawQuery
                + ", headers=" + headers.keySet() + ", baseUrl=" + baseUrl + ", principal=" + principal
                + ", bearerToken=" + (bearerToken.isPresent() ? "<present>" : "<none>") + "]";
    }

    /** Builder of {@link AasRequest}; {@code method} and {@code rawPath} are required. */
    public static final class Builder {

        private String method;
        private String rawPath;
        private String rawQuery;
        private final Map<String, List<String>> headers = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        private URI baseUrl;
        private Principal principal;
        private String bearerToken;
        private Body body;
        private List<FormPart> formParts;
        private Supplier<List<FormPart>> formPartsSupplier;

        private Builder() {
        }

        public Builder method(String method) {
            this.method = method;
            return this;
        }

        public Builder rawPath(String rawPath) {
            this.rawPath = rawPath;
            return this;
        }

        public Builder rawQuery(String rawQuery) {
            this.rawQuery = rawQuery;
            return this;
        }

        /** Adds a value to the header (names are case-insensitive). */
        public Builder header(String name, String value) {
            var values = new ArrayList<>(headers.getOrDefault(name, List.of()));
            values.add(Objects.requireNonNull(value, "value"));
            headers.put(Objects.requireNonNull(name, "name"), values);
            return this;
        }

        /** Adds all values of all headers. */
        public Builder headers(Map<String, List<String>> headers) {
            if (headers != null) {
                headers.forEach((name, values) -> values.forEach(value -> header(name, value)));
            }
            return this;
        }

        /** Default {@code http://localhost}. */
        public Builder baseUrl(URI baseUrl) {
            this.baseUrl = baseUrl;
            return this;
        }

        public Builder principal(Principal principal) {
            this.principal = principal;
            return this;
        }

        public Builder bearerToken(String bearerToken) {
            this.bearerToken = bearerToken;
            return this;
        }

        /** Default: an empty body. */
        public Builder body(Body body) {
            this.body = body;
            return this;
        }

        /**
         * The parts of a {@code multipart/form-data} body that the adapter's framework has already parsed;
         * {@code null} (default) lets the core parse {@link #body(Body)}.
         */
        public Builder formParts(List<FormPart> formParts) {
            this.formParts = formParts;
            return this;
        }

        /**
         * The parts of a {@code multipart/form-data} body, read only when the core needs them (an attachment or
         * thumbnail upload), so that other requests never parse the form. The supplier is called at most once; it
         * returns {@code null} to let the core parse {@link #body(Body)}, and may throw an
         * {@code AasServerException}, e.g. a {@code PayloadTooLargeException} when the framework refuses the size.
         * Ignored if {@link #formParts(List)} is set.
         */
        public Builder formPartsSupplier(Supplier<List<FormPart>> formPartsSupplier) {
            this.formPartsSupplier = formPartsSupplier;
            return this;
        }

        /**
         * @throws NullPointerException     if method or path is missing
         * @throws IllegalArgumentException if the path does not start with {@code /}
         */
        public AasRequest build() {
            return new AasRequest(this);
        }
    }
}
