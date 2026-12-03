package org.eclipse.slm.aas.clients.core.async;

import feign.Response;
import org.eclipse.slm.aas.clients.core.error.AasErrorDecoder;
import org.eclipse.slm.aas.clients.core.http.AasJson;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.time.Duration;
import java.util.Collection;
import java.util.Optional;
import java.util.function.Supplier;

/** Interprets the raw responses of the bulk endpoints (shared by all registries). */
public final class BulkResponses {

    private static final AasErrorDecoder ERROR_DECODER = new AasErrorDecoder(AasJson.mapper());

    private BulkResponses() {
    }

    /** POST/PUT/DELETE {@code /bulk/...}: expects 202 Accepted with a {@code Location} header. */
    public static BulkHandle toHandle(String methodKey, Response response) {
        try (response) {
            if (response.status() == 202) {
                var location = header(response, "Location")
                        .orElseThrow(() -> new IllegalStateException("202 Accepted without Location header"));
                return BulkHandle.fromLocation(location);
            }
            throw error(methodKey, response);
        }
    }

    /** GET {@code /bulk/status/{handleId}} (redirects must not be followed). */
    public static BulkStatus toStatus(String methodKey, Response response) {
        try (response) {
            return switch (response.status()) {
                case 200 -> new BulkStatus.Running(read(response, BaseOperationResult.class));
                case 302, 303 -> new BulkStatus.Finished();
                default -> throw error(methodKey, response);
            };
        }
    }

    /** GET {@code /bulk/result/{handleId}}. */
    public static BulkResult toResult(String methodKey, Response response) {
        try (response) {
            return switch (response.status()) {
                case 200, 204 -> new BulkResult(true, java.util.List.of());
                case 400 -> new BulkResult(false, ERROR_DECODER.parseMessages(AasErrorDecoder.readBody(response)));
                default -> throw error(methodKey, response);
            };
        }
    }

    /** Polls {@code status} every {@code pollInterval} until it is finished, then returns {@code result}. */
    public static BulkResult await(Supplier<BulkStatus> status, Supplier<BulkResult> result,
                                   Duration timeout, Duration pollInterval) {
        var deadline = System.nanoTime() + timeout.toNanos();
        while (true) {
            if (status.get() instanceof BulkStatus.Finished) {
                return result.get();
            }
            if (System.nanoTime() >= deadline) {
                throw new AsyncTimeoutException("Bulk request not finished within " + timeout);
            }
            try {
                Thread.sleep(pollInterval.toMillis());
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException("Interrupted while waiting for bulk result", e);
            }
        }
    }

    private static RuntimeException error(String methodKey, Response response) {
        return (RuntimeException) ERROR_DECODER.decode(methodKey, response);
    }

    private static Optional<String> header(Response response, String name) {
        Collection<String> values = response.headers().get(name);
        return values == null ? Optional.empty() : values.stream().findFirst();
    }

    private static <T> T read(Response response, Class<T> type) {
        var body = AasErrorDecoder.readBody(response);
        if (body == null || body.isBlank()) {
            throw new IllegalStateException("Expected a " + type.getSimpleName() + " body but the response was empty");
        }
        try {
            return AasJson.mapper().readValue(body, type);
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot parse " + type.getSimpleName() + ": " + body, e);
        }
    }
}
