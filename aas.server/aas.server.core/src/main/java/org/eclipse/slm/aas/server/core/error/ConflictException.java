package org.eclipse.slm.aas.server.core.error;

/** The request conflicts with the current state, e.g. a duplicate identifier. Answered with 409. */
public class ConflictException extends AasServerException {

    public ConflictException(String message) {
        super(message);
    }

    public ConflictException(String message, Throwable cause) {
        super(message, cause);
    }

    @Override
    public int status() {
        return 409;
    }
}
