package org.eclipse.slm.aas.server.remote;

/**
 * A remote submodel server or a registry could not be used: it was unreachable, timed out or answered with a status
 * that the SDK does not pass on to its own caller (5xx, 405, 413, ...). The SDK answers it like any unexpected
 * exception: 500 with a correlation id, and the message (which names the remote URL) is logged, not sent.
 */
public class RemoteAccessException extends RuntimeException {

    public RemoteAccessException(String message, Throwable cause) {
        super(message, cause);
    }
}
