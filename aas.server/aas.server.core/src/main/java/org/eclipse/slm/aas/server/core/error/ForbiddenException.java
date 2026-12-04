package org.eclipse.slm.aas.server.core.error;

/** The caller may not access the resource. Answered with 403. */
public class ForbiddenException extends AasServerException {

    public ForbiddenException(String message) {
        super(403, message);
    }

    public ForbiddenException(String message, Throwable cause) {
        super(403, message, cause);
    }
}
