package org.eclipse.slm.aas.server.core.error;

/** The request conflicts with the current state, e.g. a duplicate identifier. Answered with 409. */
public class ConflictException extends AasServerException {

    public ConflictException(String message) {
        super(409, message);
    }

    public ConflictException(String message, Throwable cause) {
        super(409, message, cause);
    }
}
