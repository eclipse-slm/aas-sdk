package org.eclipse.slm.aas.clients.core.error;

import org.eclipse.slm.aas.core.error.Message;

import java.util.List;

/** HTTP 404. */
public class NotFoundException extends AasClientException {

    public NotFoundException(int status, String httpMethod, String requestUrl,
                             List<Message> messages, String responseBody) {
        super(status, httpMethod, requestUrl, messages, responseBody);
    }

    public NotFoundException(String message, AasClientException source) {
        super(message, source);
    }
}
