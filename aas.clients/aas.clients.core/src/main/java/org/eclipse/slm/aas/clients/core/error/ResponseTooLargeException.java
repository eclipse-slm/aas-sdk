package org.eclipse.slm.aas.clients.core.error;

import feign.FeignException;
import feign.Request;

/**
 * A response body was larger than the client accepts (see {@code SizeLimitingDecoder}): its {@code Content-Length}
 * said so, or more bytes arrived while it was read. The rest of the body is not read. A {@link FeignException}, so
 * that Feign passes it on unwrapped.
 */
public class ResponseTooLargeException extends FeignException {

    private final long maxBytes;

    public ResponseTooLargeException(int status, long maxBytes, Long contentLength, Request request) {
        super(status, "The response body " + (contentLength == null ? "" : "(" + contentLength + " bytes) ")
                + "exceeds the limit of " + maxBytes + " bytes" + (request == null ? ""
                : " for " + request.httpMethod() + " " + request.url()), request);
        this.maxBytes = maxBytes;
    }

    /** The limit that was exceeded, in bytes. */
    public long maxBytes() {
        return maxBytes;
    }
}
