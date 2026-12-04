package org.eclipse.slm.aas.server.core.error;

/** The caller is not authenticated (or its credentials are not valid). Answered with 401. */
public class UnauthorizedException extends AasServerException {

    public UnauthorizedException(String message) {
        super(401, message);
    }

    public UnauthorizedException(String message, Throwable cause) {
        super(401, message, cause);
    }
}
