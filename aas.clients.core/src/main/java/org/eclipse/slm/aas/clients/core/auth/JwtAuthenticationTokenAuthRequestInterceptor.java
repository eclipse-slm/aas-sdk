package org.eclipse.slm.aas.clients.core.auth;

import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

/**
 * Forwards the token of a Spring Security {@link JwtAuthenticationToken}.
 * Requires {@code spring-security-oauth2-resource-server} on the classpath (optional dependency).
 */
public class JwtAuthenticationTokenAuthRequestInterceptor extends AuthRequestInterceptor {

    private final JwtAuthenticationToken jwtAuthenticationToken;

    public JwtAuthenticationTokenAuthRequestInterceptor(JwtAuthenticationToken jwtAuthenticationToken) {
        this.jwtAuthenticationToken = jwtAuthenticationToken;
    }

    @Override
    public String getAuthorizationHeaderValue() {
        return "Bearer " + jwtAuthenticationToken.getToken().getTokenValue();
    }
}
