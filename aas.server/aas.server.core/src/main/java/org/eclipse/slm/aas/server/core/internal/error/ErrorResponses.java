package org.eclipse.slm.aas.server.core.internal.error;

import org.eclipse.slm.aas.core.error.Message;
import org.eclipse.slm.aas.core.error.Result;
import org.eclipse.slm.aas.server.core.error.AasServerException;
import org.eclipse.slm.aas.server.core.error.MethodNotAllowedException;
import org.eclipse.slm.aas.server.core.error.UnauthorizedException;
import org.eclipse.slm.aas.server.core.http.AasResponse;
import org.eclipse.slm.aas.server.core.internal.json.AasServerJson;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Clock;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * Turns errors into the specification's error body: a {@code Result} with one {@code Message}
 * ({@code messageType}, {@code text}, {@code code} = the HTTP status, {@code correlationId}, {@code timestamp}).
 *
 * <p>{@link AasServerException}s keep their status and message; a 401 carries {@code WWW-Authenticate: Bearer}. Any other exception becomes a 500 whose text
 * carries only a fresh correlation id; the exception itself is logged at ERROR with the same id.
 *
 * <p><b>Internal:</b> used by the server core; not part of the public API and may change without notice.
 */
public final class ErrorResponses {

    private static final Logger LOG = LoggerFactory.getLogger(ErrorResponses.class);

    private final Clock clock;
    private final Supplier<String> correlationIds;

    public ErrorResponses() {
        this(Clock.systemUTC(), () -> UUID.randomUUID().toString());
    }

    public ErrorResponses(Clock clock, Supplier<String> correlationIds) {
        this.clock = Objects.requireNonNull(clock, "clock");
        this.correlationIds = Objects.requireNonNull(correlationIds, "correlationIds");
    }

    /** The answer for a domain error: its status and message, {@code messageType} {@code Error}. */
    public AasResponse of(AasServerException e) {
        var response = response(e.status(), "Error", e.getMessage(), null);
        if (e instanceof MethodNotAllowedException notAllowed) {
            response = response.withHeader("Allow", String.join(", ", notAllowed.allowedMethods()));
        }
        if (e.status() == 503) {
            response = response.withHeader("Retry-After", String.valueOf(RETRY_AFTER_SECONDS));
        }
        if (e instanceof UnauthorizedException) {
            response = response.withHeader("WWW-Authenticate", "Bearer");
        }
        return response;
    }

    /** The {@code Retry-After} of {@link #unavailable}, in seconds. */
    public static final int RETRY_AFTER_SECONDS = 60;

    /**
     * 503 Service Unavailable with {@code Retry-After: 60}, e.g. when an endpoint keeps as many asynchronous
     * executions as it may; outside the statuses of {@code AasServerException}, because a provider has no reason to
     * answer it.
     */
    public AasResponse unavailable(String text) {
        return response(503, "Error", text, null).withHeader("Retry-After", String.valueOf(RETRY_AFTER_SECONDS));
    }

    /**
     * The answer for an unexpected exception: 500, {@code messageType} {@code Exception}, a text without internals
     * and a new correlation id, which is also logged with the exception.
     */
    public AasResponse internalError(Throwable e) {
        var correlationId = correlationIds.get();
        LOG.error("Internal server error, correlation id {}", correlationId, e);
        return response(500, "Exception", "Internal server error (correlation id " + correlationId + ")",
                correlationId);
    }

    private AasResponse response(int status, String messageType, String text, String correlationId) {
        var message = new Message(String.valueOf(status), correlationId, messageType, text,
                clock.instant().toString());
        return AasResponse.json(status, AasServerJson.shared().write(new Result(List.of(message)), Result.class));
    }
}
