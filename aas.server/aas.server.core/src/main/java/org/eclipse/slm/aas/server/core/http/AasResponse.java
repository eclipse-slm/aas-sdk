package org.eclipse.slm.aas.server.core.http;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * A framework-neutral HTTP response produced by {@code AasEndpointHandler}; the adapter copies status, headers and
 * body to its own response type. Immutable; a final class with accessors and a {@linkplain #builder(int) builder}
 * rather than a record, so that further properties can be added without breaking adapters.
 *
 * <ul>
 *   <li>{@link #status()}: the HTTP status</li>
 *   <li>{@link #headers()}: response headers (e.g. {@code Content-Type}), in insertion order</li>
 *   <li>{@link #body()}: writes the body; {@link Body#EMPTY} for none</li>
 * </ul>
 */
public final class AasResponse {

    public static final String CONTENT_TYPE = "Content-Type";
    public static final String APPLICATION_JSON = "application/json";

    /** Writes the response body. Called at most once, after status and headers are sent. */
    @FunctionalInterface
    public interface Body {

        Body EMPTY = out -> {
        };

        void writeTo(OutputStream out) throws IOException;

        /** A body with these bytes. */
        static Body of(byte[] bytes) {
            Objects.requireNonNull(bytes, "bytes");
            return out -> out.write(bytes);
        }
    }

    private final int status;
    private final Map<String, List<String>> headers;
    private final Body body;

    private AasResponse(int status, Map<String, List<String>> headers, Body body) {
        this.status = status;
        var copy = new LinkedHashMap<String, List<String>>();
        headers.forEach((name, values) -> copy.put(name, List.copyOf(values)));
        this.headers = Collections.unmodifiableMap(copy);
        this.body = body == null ? Body.EMPTY : body;
    }

    /** Starts a response with this status, no headers and no body. */
    public static Builder builder(int status) {
        return new Builder(status);
    }

    /** A JSON response ({@code Content-Type: application/json}) with the given bytes. */
    public static AasResponse json(int status, byte[] json) {
        return builder(status).header(CONTENT_TYPE, APPLICATION_JSON).body(json).build();
    }

    public int status() {
        return status;
    }

    public Map<String, List<String>> headers() {
        return headers;
    }

    public Body body() {
        return body;
    }

    /** The first value of a header (case-insensitive name). */
    public Optional<String> header(String name) {
        return headers.entrySet().stream()
                .filter(e -> e.getKey().equalsIgnoreCase(name))
                .flatMap(e -> e.getValue().stream())
                .findFirst();
    }

    /** A copy with the header set to this one value (replacing the others of that name). */
    public AasResponse withHeader(String name, String value) {
        return toBuilder().setHeader(name, value).build();
    }

    /** A copy with the same status and headers and no body, as a {@code HEAD} answer needs. */
    public AasResponse withoutBody() {
        return new AasResponse(status, headers, Body.EMPTY);
    }

    /** A builder initialised with this response. */
    public Builder toBuilder() {
        var builder = new Builder(status).body(body);
        headers.forEach((name, values) -> values.forEach(value -> builder.header(name, value)));
        return builder;
    }

    /** Writes the body into a byte array; for tests and adapters that need the whole body. */
    public byte[] bodyBytes() {
        var out = new ByteArrayOutputStream();
        try {
            body.writeTo(out);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return out.toByteArray();
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof AasResponse other && status == other.status && headers.equals(other.headers)
                && body.equals(other.body);
    }

    @Override
    public int hashCode() {
        return Objects.hash(status, headers, body);
    }

    @Override
    public String toString() {
        return "AasResponse[status=" + status + ", headers=" + headers + "]";
    }

    /** Builder of {@link AasResponse}. */
    public static final class Builder {

        private final int status;
        private final Map<String, List<String>> headers = new LinkedHashMap<>();
        private Body body = Body.EMPTY;

        private Builder(int status) {
            this.status = status;
        }

        /** Adds a value to the header. */
        public Builder header(String name, String value) {
            var values = new java.util.ArrayList<>(headers.getOrDefault(name, List.of()));
            values.add(Objects.requireNonNull(value, "value"));
            headers.put(Objects.requireNonNull(name, "name"), values);
            return this;
        }

        /** Sets the header to this one value, replacing any (case-insensitive) earlier values. */
        public Builder setHeader(String name, String value) {
            headers.keySet().removeIf(existing -> existing.equalsIgnoreCase(name));
            return header(name, value);
        }

        public Builder body(Body body) {
            this.body = Objects.requireNonNull(body, "body");
            return this;
        }

        public Builder body(byte[] bytes) {
            return body(Body.of(bytes));
        }

        public AasResponse build() {
            return new AasResponse(status, headers, body);
        }
    }
}
