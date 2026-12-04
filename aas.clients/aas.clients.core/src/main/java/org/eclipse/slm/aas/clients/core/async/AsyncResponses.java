package org.eclipse.slm.aas.clients.core.async;

import java.util.List;
import java.util.Objects;
import java.util.concurrent.TimeUnit;
import org.eclipse.slm.aas.core.async.BaseOperationResult;
import org.eclipse.slm.aas.core.async.ExecutionState;
import org.eclipse.slm.aas.core.error.Message;
import feign.Response;
import org.eclipse.slm.aas.clients.core.error.AasErrorDecoder;
import org.eclipse.slm.aas.clients.core.http.AasJson;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.time.Duration;
import java.util.Collection;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * Interprets the raw responses of the asynchronous AAS endpoints: bulk requests of registries and
 * repositories, and asynchronous operation invocation. All of them answer the request with 202 Accepted and
 * a {@code Location} header, report progress on a status endpoint (200 with a {@link BaseOperationResult}
 * while running, 302 when done) and deliver the outcome on a result endpoint.
 *
 * <p><b>Internal:</b> used by client implementations; not part of the public API and may change without notice.
 */
public final class AsyncResponses {

    private static final AasErrorDecoder ERROR_DECODER = new AasErrorDecoder(AasJson.mapper());

    private static final int MAX_FALLBACK_TEXT = 500;

    private AsyncResponses() {
    }

    /**
     * Response of the request that starts the asynchronous work: expects 202 Accepted with a {@code Location}
     * header. Other 2xx answers are a protocol violation ({@link IllegalStateException}); error statuses are
     * mapped like any other AAS error.
     */
    public static AsyncHandle toHandle(String methodKey, Response response) {
        try (response) {
            var status = response.status();
            if (status == 202) {
                var location = header(response, "Location")
                        .orElseThrow(() -> new IllegalStateException("202 Accepted without Location header"));
                return AsyncHandle.fromLocation(location);
            }
            if (status >= 200 && status < 300) {
                throw new IllegalStateException("expected 202 Accepted, got " + status);
            }
            throw error(methodKey, response);
        }
    }

    /**
     * Status endpoint, e.g. GET {@code /bulk/status/{handleId}} or {@code .../operation-status/{handleId}}.
     * The Feign target must be created with redirects disabled, because 302 means "finished".
     */
    public static AsyncStatus toStatus(String methodKey, Response response) {
        try (response) {
            return switch (response.status()) {
                case 200 -> new AsyncStatus.Running(read(response, BaseOperationResult.class));
                case 302, 303 -> new AsyncStatus.Finished();
                case 204 -> throw new IllegalStateException(
                        "async status redirect was followed; the status API must be created with followRedirects=false");
                default -> throw error(methodKey, response);
            };
        }
    }

    /**
     * Bulk result endpoint GET {@code /bulk/result/{handleId}}: 200/204 means every element was processed,
     * 400 means the whole transaction was rolled back (reported in the result, not thrown).
     */
    public static BulkResult toBulkResult(String methodKey, Response response) {
        try (response) {
            return switch (response.status()) {
                case 200, 204 -> new BulkResult(true, List.of());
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
     * (HTTP 302, or an {@code executionState} that is final), then fetches and returns {@code result}.
     *
     * @param <R> type of the result, e.g. {@link BulkResult} or an operation result
     * @throws AsyncTimeoutException if the request has not finished within {@code timeout}
     */
    public static <R> R await(Supplier<AsyncStatus> status, Supplier<R> result,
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
            if (current instanceof AsyncStatus.Finished) {
                return result.get();
            }
            if (current instanceof AsyncStatus.Running running && running.result() != null) {
                lastState = running.result().executionState();
                if (lastState != null && lastState.isFinal()) {
                    return result.get();
                }
            }
            var remaining = deadline - System.nanoTime();
            if (remaining <= 0) {
                throw new AsyncTimeoutException("Asynchronous request not finished within " + timeout
                        + (lastState == null ? "" : " (last execution state: " + lastState.value() + ")"));
            }
            try {
                TimeUnit.NANOSECONDS.sleep(Math.min(pollInterval.toNanos(), remaining));
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException("Interrupted while waiting for asynchronous result", e);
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
