package org.eclipse.slm.aas.clients.core.error;

import org.eclipse.slm.aas.core.error.Message;

import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;

/** An AAS service answered with an HTTP error status. */
public class AasClientException extends RuntimeException {

    private static final int MAX_BODY_IN_MESSAGE = 500;

    private final int status;
    private final String httpMethod;
    private final String requestUrl;
    private final List<Message> messages;
    private final String responseBody;

    public AasClientException(int status, String httpMethod, String requestUrl,
                              List<Message> messages, String responseBody) {
        super(describe(status, httpMethod, requestUrl, messages, responseBody));
        this.status = status;
        this.httpMethod = httpMethod;
        this.requestUrl = requestUrl;
        this.messages = messages == null ? List.of() : List.copyOf(messages);
        this.responseBody = responseBody;
    }

    /** Wraps {@code source} with a more specific message, keeping all response details. */
    public AasClientException(String message, AasClientException source) {
        super(message + " (" + source.getMessage() + ")", source);
        this.status = source.status;
        this.httpMethod = source.httpMethod;
        this.requestUrl = source.requestUrl;
        this.messages = source.messages;
        this.responseBody = source.responseBody;
    }

    public int getStatus() {
        return status;
    }

    public String getHttpMethod() {
        return httpMethod;
    }

    public String getRequestUrl() {
        return requestUrl;
    }

    public List<Message> getMessages() {
        return messages;
    }

    public String getResponseBody() {
        return responseBody;
    }

    private static String describe(int status, String httpMethod, String requestUrl,
                                   List<Message> messages, String responseBody) {
        var text = new StringBuilder("HTTP ").append(status);
        if (httpMethod != null || requestUrl != null) {
            text.append(" for ").append(Objects.toString(httpMethod, "?")).append(' ')
                    .append(Objects.toString(requestUrl, "?"));
        }
        var messageTexts = messages == null ? "" : messages.stream()
                .map(Message::text)
                .filter(Objects::nonNull)
                .collect(Collectors.joining("; "));
        if (!messageTexts.isEmpty()) {
            text.append(": ").append(messageTexts);
        } else if (responseBody != null && !responseBody.isBlank()) {
            var body = responseBody.length() > MAX_BODY_IN_MESSAGE
                    ? responseBody.substring(0, MAX_BODY_IN_MESSAGE) + "..."
                    : responseBody;
            text.append(": ").append(body);
        }
        return text.toString();
    }
}
