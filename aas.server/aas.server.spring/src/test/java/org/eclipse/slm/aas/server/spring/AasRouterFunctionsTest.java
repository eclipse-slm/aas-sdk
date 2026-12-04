package org.eclipse.slm.aas.server.spring;

import org.eclipse.slm.aas.server.core.endpoint.AasEndpoint;
import org.junit.jupiter.api.Test;
import org.springframework.http.converter.HttpMessageConverter;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.servlet.function.ServerRequest;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class AasRouterFunctionsTest {

    private final org.springframework.web.servlet.function.RouterFunction<?> router =
            AasRouterFunctions.of(List.of(AasEndpoint.builder("/api").submodels(new FixtureProvider()).build()));

    private boolean claims(String method, String path) {
        var request = new MockHttpServletRequest(method, path);
        var serverRequest = ServerRequest.create(request, List.<HttpMessageConverter<?>>of());
        return router.route(serverRequest).isPresent();
    }

    @Test
    void claimsApiPathsForOtherMethods() {
        assertThat(claims("GET", "/api/submodels")).isTrue();
        assertThat(claims("DELETE", "/api/submodels/abc")).isTrue();
    }

    @Test
    void doesNotClaimOptionsRequestsSoThatCorsPreflightStaysWithSpring() {
        assertThat(claims("OPTIONS", "/api/submodels")).isFalse();
        assertThat(claims("OPTIONS", "/api/description")).isFalse();
    }

    @Test
    void doesNotClaimForeignPaths() {
        assertThat(claims("GET", "/api/health")).isFalse();
    }
}
