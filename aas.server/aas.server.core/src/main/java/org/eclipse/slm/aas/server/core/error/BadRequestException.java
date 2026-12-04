package org.eclipse.slm.aas.server.core.error;

/** The request is invalid, e.g. a malformed identifier, idShort path or modifier. Answered with 400. */
public class BadRequestException extends AasServerException {

    public BadRequestException(String message) {
        super(400, message);
    }

    public BadRequestException(String message, Throwable cause) {
        super(400, message, cause);
    }
}
