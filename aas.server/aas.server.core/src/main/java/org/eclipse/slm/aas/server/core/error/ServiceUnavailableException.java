package org.eclipse.slm.aas.server.core.error;

/**
 * This server cannot take the request now, for example because a provider already runs as many remote reads as it
 * may. Answered with 503 Service Unavailable; the caller may retry later.
 */
public class ServiceUnavailableException extends AasServerException {

    public ServiceUnavailableException(String message) {
        super(503, message);
    }
}
