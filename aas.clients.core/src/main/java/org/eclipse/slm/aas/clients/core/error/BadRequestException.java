package org.eclipse.slm.aas.clients.core.error;

import java.util.List;

/** HTTP 400. */
public class BadRequestException extends AasClientException {

    public BadRequestException(int status, String httpMethod, String requestUrl,
                             List<Message> messages, String responseBody) {
        super(status, httpMethod, requestUrl, messages, responseBody);
    }

    public BadRequestException(String message, AasClientException source) {
        super(message, source);
    }
}
