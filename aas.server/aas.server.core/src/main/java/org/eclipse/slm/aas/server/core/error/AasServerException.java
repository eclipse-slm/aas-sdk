package org.eclipse.slm.aas.server.core.error;

/**
 * Base class of the domain errors that providers throw to answer a request with a specific HTTP status. The server
 * answers with that status and a specification {@code Result} whose message text is {@link #getMessage()}, so the
 * message must not contain internals. Every other exception from a provider becomes a 500 with a correlation id.
 */
public abstract class AasServerException extends RuntimeException {

    protected AasServerException(String message) {
        super(message);
    }

    protected AasServerException(String message, Throwable cause) {
        super(message, cause);
    }

    /** The HTTP status of the answer, e.g. 404. */
    public abstract int status();
}
