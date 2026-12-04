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
 * body to its own response type.
 *
 * @param status  the HTTP status
 * @param headers response headers (e.g. {@code Content-Type}), in insertion order
 * @param body    writes the body; {@link Body#EMPTY} for none
 */
public record AasResponse(int status, Map<String, List<String>> headers, Body body) {

    public static final String CONTENT_TYPE = "Content-Type";
    public static final String APPLICATION_JSON = "application/json";

    /** Writes the response body. Called at most once, after status and headers are sent. */
    @FunctionalInterface
    public interface Body {

        Body EMPTY = out -> {
        };

        void writeTo(OutputStream out) throws IOException;
    }

    public AasResponse {
        var copy = new LinkedHashMap<String, List<String>>();
        if (headers != null) {
            headers.forEach((name, values) -> copy.put(name, List.copyOf(values)));
        }
        headers = Collections.unmodifiableMap(copy);
        body = body == null ? Body.EMPTY : body;
    }

    /** A JSON response ({@code Content-Type: application/json}) with the given bytes. */
    public static AasResponse json(int status, byte[] json) {
        Objects.requireNonNull(json, "json");
        return new AasResponse(status, Map.of(CONTENT_TYPE, List.of(APPLICATION_JSON)), out -> out.write(json));
    }

    /** The first value of a header (case-insensitive name). */
    public Optional<String> header(String name) {
        return headers.entrySet().stream()
                .filter(e -> e.getKey().equalsIgnoreCase(name))
                .flatMap(e -> e.getValue().stream())
                .findFirst();
    }

    public AasResponse withHeader(String name, String value) {
        var copy = new LinkedHashMap<>(headers);
        copy.put(name, List.of(value));
        return new AasResponse(status, copy, body);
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
}
