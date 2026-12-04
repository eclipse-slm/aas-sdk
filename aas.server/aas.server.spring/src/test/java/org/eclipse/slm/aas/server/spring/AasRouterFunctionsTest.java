package org.eclipse.slm.aas.server.spring;

import org.eclipse.slm.aas.server.core.endpoint.AasEndpoint;
import org.junit.jupiter.api.Test;
import org.springframework.http.converter.HttpMessageConverter;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.servlet.function.ServerRequest;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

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

    private org.springframework.mock.web.MockHttpServletResponse answer(MockHttpServletRequest request)
            throws Exception {
        var serverRequest = ServerRequest.create(request, List.<HttpMessageConverter<?>>of());
        var response = new org.springframework.mock.web.MockHttpServletResponse();
        var serverResponse = router.route(serverRequest).orElseThrow().handle(serverRequest);
        serverResponse.writeTo(request, response, new org.springframework.web.servlet.function.ServerResponse.Context() {
            @Override
            public List<HttpMessageConverter<?>> messageConverters() {
                return List.of();
            }
        });
        return response;
    }

    @Test
    void anUnreadableRequestIsAnsweredWithTheSpecificationResultNotSpringsDefault() throws Exception {
        var request = new MockHttpServletRequest("GET", "/api/submodels");
        request.setServerName("not a host");

        var response = answer(request);

        assertThat(response.getStatus()).isEqualTo(400);
        assertThat(response.getContentType()).startsWith("application/json");
        assertThat(response.getContentAsString()).contains("\"messages\"").contains("\"code\":\"400\"");
    }

    @Test
    void refusesEndpointsWithIdenticalOrOverlappingBasePaths() {
        var provider = new FixtureProvider();
        for (var pair : List.of(List.of("/api", "/api"), List.of("/api/{tenant}", "/api/x"),
                List.of("/api", "/api/submodels"), List.of("/api", "/api/{tenant}"))) {
            var endpoints = List.of(AasEndpoint.builder(pair.get(0)).submodels(provider).build(),
                    AasEndpoint.builder(pair.get(1)).submodels(provider).build());

            assertThatThrownBy(() -> AasRouterFunctions.of(endpoints)).as(pair.toString())
                    .isInstanceOf(IllegalStateException.class).hasMessageContaining(pair.get(0))
                    .hasMessageContaining(pair.get(1)).hasMessageContaining("overlap");
        }
        // base paths that only share a prefix are fine
        AasRouterFunctions.of(List.of(AasEndpoint.builder("/resources").submodels(provider).build(),
                AasEndpoint.builder("/resources/types").submodels(provider).build()));
    }

    @Test
    void doesNotClaimQueryPathsOfEndpointsWithoutTheQueryProfile() {
        var v30 = org.eclipse.slm.aas.server.core.endpoint.AasEndpoint.builder("/v30")
                .apiVersion(org.eclipse.slm.aas.core.version.ApiVersion.V3_0).submodels(new FixtureProvider()).build();
        var v31 = AasEndpoint.builder("/v31").apiVersion(org.eclipse.slm.aas.core.version.ApiVersion.V3_1)
                .submodels(new FixtureProvider()).build();
        var both = AasRouterFunctions.of(List.of(v30, v31));
        var claimsV30 = both.route(ServerRequest.create(new MockHttpServletRequest("POST", "/v30/query/submodels"),
                List.<HttpMessageConverter<?>>of())).isPresent();
        var claimsV31 = both.route(ServerRequest.create(new MockHttpServletRequest("POST", "/v31/query/submodels"),
                List.<HttpMessageConverter<?>>of())).isPresent();

        assertThat(claimsV30).isFalse();
        assertThat(claimsV31).isTrue();
    }

    @Test
    void doesNotClaimForeignPaths() {
        assertThat(claims("GET", "/api/health")).isFalse();
    }
}
