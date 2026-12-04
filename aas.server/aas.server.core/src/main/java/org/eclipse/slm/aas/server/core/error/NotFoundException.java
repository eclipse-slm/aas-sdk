package org.eclipse.slm.aas.server.core.error;

/** The resource does not exist. Answered with 404. */
public class NotFoundException extends AasServerException {

    public NotFoundException(String message) {
        super(message);
    }

    public NotFoundException(String message, Throwable cause) {
        super(message, cause);
    }

    @Override
    public int status() {
        return 404;
    }
}
