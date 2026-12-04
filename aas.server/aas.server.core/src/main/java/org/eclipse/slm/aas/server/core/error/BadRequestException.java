package org.eclipse.slm.aas.server.core.error;

/** The request is invalid, e.g. a malformed identifier, idShort path or modifier. Answered with 400. */
public class BadRequestException extends AasServerException {

    public BadRequestException(String message) {
        super(message);
    }

    public BadRequestException(String message, Throwable cause) {
        super(message, cause);
    }

    @Override
    public int status() {
        return 400;
    }
}
