package org.eclipse.slm.aas.clients.core.auth;

import java.nio.charset.StandardCharsets;
import java.util.Base64;

public class BasicAuthRequestInterceptor extends AuthRequestInterceptor {

    private final String username;
    private final String password;

    public BasicAuthRequestInterceptor(String username, String password) {
        this.username = username;
        this.password = password;
    }

    @Override
    public String getAuthorizationHeaderValue() {
        var credentials = username + ":" + password;
        return "Basic " + Base64.getEncoder().encodeToString(credentials.getBytes(StandardCharsets.UTF_8));
    }
}
