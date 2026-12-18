package org.eclipse.slm.aas.server.core.error;

import java.util.Set;

/**
 * Base class of the domain errors that providers throw to answer a request with a specific HTTP status. The server
 * answers with that status and a specification {@code Result} whose message text is {@link #getMessage()}, so the
 * message must not contain internals. Every other exception from a provider becomes a 500 with a correlation id.
 *
 * <p>The ready-made subclasses cover the statuses the server answers: 400 {@link BadRequestException}, 401
 * {@link UnauthorizedException}, 403 {@link ForbiddenException}, 404 {@link NotFoundException}, 405
 * {@link MethodNotAllowedException}, 409 {@link ConflictException}, 413 {@link PayloadTooLargeException}, 501
 * {@link NotImplementedException}, 502 {@link BadGatewayException} and 503 {@link ServiceUnavailableException}. An own
 * subclass must pass one of these statuses; the constructor rejects any other.
 */
public abstract class AasServerException extends RuntimeException {

    private static final Set<Integer> STATUSES = Set.of(400, 401, 403, 404, 405, 409, 413, 501, 502, 503);

    private final int status;

    protected AasServerException(int status, String message) {
        super(message);
        this.status = checked(status);
    }

    protected AasServerException(int status, String message, Throwable cause) {
        super(message, cause);
        this.status = checked(status);
    }

    private static int checked(int status) {
        if (!STATUSES.contains(status)) {
            throw new IllegalArgumentException("Unsupported status " + status + "; allowed: " + new java.util.TreeSet<>(STATUSES));
        }
        return status;
    }

    /** The HTTP status of the answer, e.g. 404. */
    public final int status() {
        return status;
    }
}
