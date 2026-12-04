package org.eclipse.slm.aas.clients.core.auth;

/** Sends the API key as the raw {@code Authorization} header value. */
public class ApiKeyAuthRequestInterceptor extends AuthRequestInterceptor {

    private final String apiKey;

    public ApiKeyAuthRequestInterceptor(String apiKey) {
        this.apiKey = apiKey;
    }

    @Override
    public String getAuthorizationHeaderValue() {
        return apiKey;
    }
}
