package org.eclipse.slm.aas.clients.core.async;

import java.util.List;
import java.util.Objects;
import java.util.concurrent.TimeUnit;
import org.eclipse.slm.aas.clients.core.error.Message;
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

    private static final int MAX_FALLBACK_TEXT = 500;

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
                case 204 -> throw new IllegalStateException(
                        "bulk status redirect was followed; the status API must be created with followRedirects=false");
                default -> throw error(methodKey, response);
            };
        }
    }

    /** GET {@code /bulk/result/{handleId}}. */
    public static BulkResult toResult(String methodKey, Response response) {
        try (response) {
            return switch (response.status()) {
                case 200, 204 -> new BulkResult(true, java.util.List.of());
                case 400 -> badRequestResult(AasErrorDecoder.readBody(response));
                default -> throw error(methodKey, response);
            };
        }
    }

    private static BulkResult badRequestResult(String body) {
        var messages = ERROR_DECODER.parseMessages(body);
        if (messages.isEmpty() && body != null && !body.isBlank()) {
            var text = body.length() > MAX_FALLBACK_TEXT ? body.substring(0, MAX_FALLBACK_TEXT) : body;
            messages = List.of(new Message(null, null, null, text, null));
        }
        return new BulkResult(false, messages);
    }

    /**
     * Polls {@code status} every {@code pollInterval} (never sleeping past the deadline) until it is finished
     * (HTTP 302, or an {@code executionState} that is final), then returns {@code result}.
     */
    public static BulkResult await(Supplier<BulkStatus> status, Supplier<BulkResult> result,
                                   Duration timeout, Duration pollInterval) {
        Objects.requireNonNull(timeout, "timeout");
        Objects.requireNonNull(pollInterval, "pollInterval");
        if (pollInterval.isZero() || pollInterval.isNegative()) {
            throw new IllegalArgumentException("pollInterval must be positive, was " + pollInterval);
        }
        if (timeout.isNegative()) {
            throw new IllegalArgumentException("timeout must not be negative, was " + timeout);
        }
        var deadline = System.nanoTime() + timeout.toNanos();
        ExecutionState lastState = null;
        while (true) {
            var current = status.get();
            if (current instanceof BulkStatus.Finished) {
                return result.get();
            }
            if (current instanceof BulkStatus.Running running && running.result() != null) {
                lastState = running.result().executionState();
                if (lastState != null && lastState.isFinal()) {
                    return result.get();
                }
            }
            var remaining = deadline - System.nanoTime();
            if (remaining <= 0) {
                throw new AsyncTimeoutException("Bulk request not finished within " + timeout
                        + (lastState == null ? "" : " (last execution state: " + lastState.value() + ")"));
            }
            try {
                TimeUnit.NANOSECONDS.sleep(Math.min(pollInterval.toNanos(), remaining));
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
