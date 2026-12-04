package org.eclipse.slm.aas.clients.core.error;

import org.eclipse.slm.aas.core.error.Message;

import java.util.List;

/** HTTP 409. */
public class ConflictException extends AasClientException {

    public ConflictException(int status, String httpMethod, String requestUrl,
                             List<Message> messages, String responseBody) {
        super(status, httpMethod, requestUrl, messages, responseBody);
    }

    public ConflictException(String message, AasClientException source) {
        super(message, source);
    }
}
