package org.eclipse.slm.aas.clients.core.error;

import org.eclipse.slm.aas.core.error.Message;

import java.util.List;

/** HTTP 403. */
public class ForbiddenException extends AasClientException {

    public ForbiddenException(int status, String httpMethod, String requestUrl,
                             List<Message> messages, String responseBody) {
        super(status, httpMethod, requestUrl, messages, responseBody);
    }

    public ForbiddenException(String message, AasClientException source) {
        super(message, source);
    }
}
