package org.eclipse.slm.aas.clients.core.error;

import java.util.List;

/** HTTP 5xx other than 501. */
public class ServerErrorException extends AasClientException {

    public ServerErrorException(int status, String httpMethod, String requestUrl,
                             List<Message> messages, String responseBody) {
        super(status, httpMethod, requestUrl, messages, responseBody);
    }

    public ServerErrorException(String message, AasClientException source) {
        super(message, source);
    }
}
