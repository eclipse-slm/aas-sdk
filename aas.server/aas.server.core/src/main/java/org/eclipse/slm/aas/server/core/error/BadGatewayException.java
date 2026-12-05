package org.eclipse.slm.aas.server.core.error;

/**
 * A server this one depends on failed or answered in a way this server cannot pass on, for example a remote server
 * that refuses the service credentials of a provider or sends a body larger than the provider accepts. Answered with
 * 502 Bad Gateway. The message must not contain internals such as the remote URL; log those where the exception is
 * thrown.
 */
public class BadGatewayException extends AasServerException {

    public BadGatewayException(String message) {
        super(502, message);
    }

    public BadGatewayException(String message, Throwable cause) {
        super(502, message, cause);
    }
}
