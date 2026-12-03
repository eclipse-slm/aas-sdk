package org.eclipse.slm.aas.clients.core.auth;

import feign.RequestInterceptor;
import feign.RequestTemplate;

/** Sets the {@code Authorization} header on every request. */
public abstract class AuthRequestInterceptor implements RequestInterceptor {

    @Override
    public void apply(RequestTemplate requestTemplate) {
        requestTemplate.header("Authorization", this.getAuthorizationHeaderValue());
    }

    public abstract String getAuthorizationHeaderValue();
}
