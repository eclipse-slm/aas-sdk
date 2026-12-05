package org.eclipse.slm.aas.clients.core.error;

import org.eclipse.slm.aas.core.error.Message;

import java.util.List;
import java.util.Optional;

/**
 * HTTP 3xx that was not followed: the client was created with redirects disabled (e.g. a client bound to a submodel
 * descriptor from a registry, where following would leave the hosts the caller allowed), or the HTTP client refused
 * to follow it (a redirect to another host of a request with credentials).
 */
public class RedirectException extends AasClientException {

    private final String location;

    public RedirectException(int status, String httpMethod, String requestUrl, List<Message> messages,
                             String responseBody, String location) {
        super(status, httpMethod, requestUrl, messages, responseBody);
        this.location = location;
    }

    /** The {@code Location} header of the response, if any; it names a URL the server chose, so treat it as untrusted. */
    public Optional<String> getLocation() {
        return Optional.ofNullable(location);
    }
}
