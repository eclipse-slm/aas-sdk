package org.eclipse.slm.aas.clients.core.error;

import org.eclipse.slm.aas.core.error.Message;

import java.util.List;

/** HTTP 401. */
public class UnauthorizedException extends AasClientException {

    public UnauthorizedException(int status, String httpMethod, String requestUrl,
                             List<Message> messages, String responseBody) {
        super(status, httpMethod, requestUrl, messages, responseBody);
    }

    public UnauthorizedException(String message, AasClientException source) {
        super(message, source);
    }
}
