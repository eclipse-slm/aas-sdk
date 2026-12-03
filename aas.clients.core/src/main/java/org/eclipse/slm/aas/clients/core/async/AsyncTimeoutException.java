package org.eclipse.slm.aas.clients.core.async;

public class AsyncTimeoutException extends RuntimeException {

    public AsyncTimeoutException(String message) {
        super(message);
    }
}
