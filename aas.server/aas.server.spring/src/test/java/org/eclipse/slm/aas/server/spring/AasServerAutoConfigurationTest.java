package org.eclipse.slm.aas.server.spring;

import org.eclipse.slm.aas.server.core.endpoint.AasEndpoint;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.boot.test.context.runner.WebApplicationContextRunner;
import org.springframework.web.servlet.function.RouterFunction;
import org.springframework.web.servlet.function.RouterFunctions;
import org.springframework.web.servlet.function.ServerResponse;

import static org.assertj.core.api.Assertions.assertThat;

class AasServerAutoConfigurationTest {

    private final WebApplicationContextRunner web = new WebApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(AasServerAutoConfiguration.class));

    private static AasEndpoint endpoint() {
        return AasEndpoint.builder("/api").submodels(new FixtureProvider()).build();
    }

    @Test
    void registersARouterFunctionForEndpointBeans() {
        web.withBean("endpoint", AasEndpoint.class, AasServerAutoConfigurationTest::endpoint)
                .run(context -> assertThat(context).hasBean("aasRouterFunction"));
    }

    @Test
    void closesTheEndpointHandlersWithTheContext() {
        var router = new java.util.concurrent.atomic.AtomicReference<Object>();
        web.withBean("endpoint", AasEndpoint.class, AasServerAutoConfigurationTest::endpoint)
                .run(context -> {
                    router.set(context.getBean("aasRouterFunction"));
                    assertThat(router.get()).isInstanceOf(AutoCloseable.class);
                    assertThat(((AasRouterFunctions.HandlerRoutes) router.get()).isClosed()).isFalse();
                });
        assertThat(((AasRouterFunctions.HandlerRoutes) router.get()).isClosed()).isTrue();
    }

    @Test
    void backsOffWithoutEndpoints() {
        web.run(context -> assertThat(context).doesNotHaveBean("aasRouterFunction"));
    }

    @Test
    void backsOffOutsideServletWebApplications() {
        new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(AasServerAutoConfiguration.class))
                .withBean("endpoint", AasEndpoint.class, AasServerAutoConfigurationTest::endpoint)
                .run(context -> assertThat(context).doesNotHaveBean("aasRouterFunction"));
    }

    @Test
    void backsOffForAnApplicationDefinedRouterFunction() {
        RouterFunction<ServerResponse> own = RouterFunctions.route(request -> false, request -> ServerResponse.ok().build());
        web.withBean("endpoint", AasEndpoint.class, AasServerAutoConfigurationTest::endpoint)
                .withBean("aasRouterFunction", RouterFunction.class, () -> own)
                .run(context -> assertThat(context.getBean("aasRouterFunction")).isSameAs(own));
    }

    @Test
    void failsTheStartupForEndpointsWithOverlappingBasePaths() {
        web.withBean("one", AasEndpoint.class, () -> AasEndpoint.builder("/api").submodels(new FixtureProvider()).build())
                .withBean("two", AasEndpoint.class,
                        () -> AasEndpoint.builder("/api/{tenant}").submodels(new FixtureProvider()).build())
                .run(context -> assertThat(context).hasFailed().getFailure().rootCause()
                        .isInstanceOf(IllegalStateException.class).hasMessageContaining("/api/{tenant}"));
    }
}
