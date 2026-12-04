package org.eclipse.slm.aas.server.core.error;

import java.util.List;

/**
 * The path exists but not for this HTTP method. Answered with 405 and an {@code Allow} header.
 *
 * <p><b>Internal:</b> thrown by the request handling of the SDK, not by providers.
 */
public final class MethodNotAllowedException extends AasServerException {

    private final List<String> allowedMethods;

    public MethodNotAllowedException(String method, List<String> allowedMethods) {
        super("Method " + method + " is not allowed here; allowed: " + String.join(", ", allowedMethods));
        this.allowedMethods = List.copyOf(allowedMethods);
    }

    public List<String> allowedMethods() {
        return allowedMethods;
    }

    @Override
    public int status() {
        return 405;
    }
}
