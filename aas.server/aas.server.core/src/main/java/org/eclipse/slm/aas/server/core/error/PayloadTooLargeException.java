package org.eclipse.slm.aas.server.core.error;

/**
 * The request body is larger than the endpoint accepts ({@code AasEndpoint.Builder.maxRequestBodySize}), or than the
 * adapter's framework accepts (e.g. Spring's multipart limits). Answered with 413 Payload Too Large, a status the
 * specification does not list but HTTP defines for exactly this case.
 */
public class PayloadTooLargeException extends AasServerException {

    public PayloadTooLargeException(String message) {
        super(413, message);
    }

    public PayloadTooLargeException(String message, Throwable cause) {
        super(413, message, cause);
    }
}
