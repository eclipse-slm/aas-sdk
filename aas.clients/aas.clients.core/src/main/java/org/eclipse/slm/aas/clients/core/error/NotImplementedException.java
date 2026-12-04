package org.eclipse.slm.aas.clients.core.error;

import org.eclipse.slm.aas.core.error.Message;

import java.util.List;

/** HTTP 501. */
public class NotImplementedException extends AasClientException {

    public NotImplementedException(int status, String httpMethod, String requestUrl,
                             List<Message> messages, String responseBody) {
        super(status, httpMethod, requestUrl, messages, responseBody);
    }

    public NotImplementedException(String message, AasClientException source) {
        super(message, source);
    }
}
