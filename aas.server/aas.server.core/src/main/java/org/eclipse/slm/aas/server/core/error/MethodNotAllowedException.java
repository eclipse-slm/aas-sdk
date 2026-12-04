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
        this("Method " + method + " is not allowed here; allowed: " + String.join(", ", allowedMethods),
                allowedMethods, true);
    }

    private MethodNotAllowedException(String message, List<String> allowedMethods, boolean unused) {
        super(405, message);
        this.allowedMethods = List.copyOf(allowedMethods);
    }

    /** A 405 with a specific message, e.g. for an attachment request on an element that has none. */
    public static MethodNotAllowedException withMessage(String message, List<String> allowedMethods) {
        return new MethodNotAllowedException(message, allowedMethods, true);
    }

    public List<String> allowedMethods() {
        return allowedMethods;
    }
}
