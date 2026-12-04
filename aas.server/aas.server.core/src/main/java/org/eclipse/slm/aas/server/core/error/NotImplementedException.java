package org.eclipse.slm.aas.server.core.error;

/** The endpoint exists in the specification but this server does not implement it. Answered with 501. */
public class NotImplementedException extends AasServerException {

    public NotImplementedException(String message) {
        super(message);
    }

    public NotImplementedException(String message, Throwable cause) {
        super(message, cause);
    }

    @Override
    public int status() {
        return 501;
    }
}
