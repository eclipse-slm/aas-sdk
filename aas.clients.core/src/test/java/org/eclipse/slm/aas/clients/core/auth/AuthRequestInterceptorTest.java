package org.eclipse.slm.aas.clients.core.auth;

import feign.RequestTemplate;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class AuthRequestInterceptorTest {

    private static String authorizationOf(AuthRequestInterceptor interceptor) {
        var template = new RequestTemplate();
        interceptor.apply(template);
        return template.headers().get("Authorization").iterator().next();
    }

    @Test
    void bearer() {
        assertThat(authorizationOf(new BearerTokenAuthRequestInterceptor("abc"))).isEqualTo("Bearer abc");
    }

    @Test
    void basic() {
        assertThat(authorizationOf(new BasicAuthRequestInterceptor("user", "pass"))).isEqualTo("Basic dXNlcjpwYXNz");
    }

    @Test
    void apiKey() {
        assertThat(authorizationOf(new ApiKeyAuthRequestInterceptor("key-1"))).isEqualTo("key-1");
    }
}
