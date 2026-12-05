package org.eclipse.slm.aas.server.spring.openapi;

import org.eclipse.slm.aas.server.core.endpoint.AasEndpoint;
import org.eclipse.slm.aas.server.spring.FixtureProvider;
import org.junit.jupiter.api.Test;
import org.springdoc.core.models.GroupedOpenApi;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.FilteredClassLoader;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.boot.test.context.runner.WebApplicationContextRunner;

import java.util.LinkedHashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;

class AasOpenApiAutoConfigurationTest {

    private final WebApplicationContextRunner web = new WebApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(AasOpenApiAutoConfiguration.class))
            .withBean("submodelEndpoint", AasEndpoint.class,
                    () -> AasEndpoint.builder("/api/{tenant}").submodels(new FixtureProvider()).build())
            .withBean("otherEndpoint", AasEndpoint.class,
                    () -> AasEndpoint.builder("/other").submodels(new FixtureProvider()).build());

    @Test
    void registersOneGroupPerEndpointBean() {
        web.run(context -> {
            assertThat(context.getBeansOfType(GroupedOpenApi.class)).containsOnlyKeys(
                    "aasOpenApiGroup.submodelEndpoint", "aasOpenApiGroup.otherEndpoint");
            assertThat(context.getBean("aasOpenApiGroup.submodelEndpoint", GroupedOpenApi.class).getGroup())
                    .isEqualTo("aas-api-tenant");
            assertThat(context.getBean("aasOpenApiGroup.otherEndpoint", GroupedOpenApi.class).getGroup())
                    .isEqualTo("aas-other");
        });
    }

    @Test
    void failsAtStartupWhenTwoEndpointsGetTheSameGroupName() {
        new WebApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(AasOpenApiAutoConfiguration.class))
                .withBean("dashed", AasEndpoint.class,
                        () -> AasEndpoint.builder("/a-b").submodels(new FixtureProvider()).build())
                .withBean("nested", AasEndpoint.class,
                        () -> AasEndpoint.builder("/a/b").submodels(new FixtureProvider()).build())
                .run(context -> {
                    assertThat(context).hasFailed();
                    assertThat(context.getStartupFailure()).rootCause()
                            .isInstanceOf(IllegalStateException.class)
                            .hasMessageContaining("/a-b").hasMessageContaining("/a/b")
                            .hasMessageContaining("'aas-a-b'");
                });
    }

    @Test
    void checkUniqueGroupNamesRefusesALiteralAndAVariableOfTheSameName() {
        var literal = AasEndpoint.builder("/x").submodels(new FixtureProvider()).build();
        var variable = AasEndpoint.builder("/{x}").submodels(new FixtureProvider()).build();
        var endpoints = new LinkedHashMap<String, AasEndpoint>();
        endpoints.put("literal", literal);
        endpoints.put("variable", variable);
        assertThatIllegalStateException()
                .isThrownBy(() -> AasOpenApiAutoConfiguration.checkUniqueGroupNames(endpoints))
                .withMessageContaining("/x (bean 'literal')").withMessageContaining("/{x} (bean 'variable')");
        AasOpenApiAutoConfiguration.checkUniqueGroupNames(Map.of("literal", literal));
    }

    @Test
    void canBeSwitchedOff() {
        web.withPropertyValues("aas.server.openapi.enabled=false")
                .run(context -> assertThat(context).doesNotHaveBean(GroupedOpenApi.class));
    }

    @Test
    void backsOffWithoutSpringdoc() {
        web.withClassLoader(new FilteredClassLoader(GroupedOpenApi.class))
                .run(context -> assertThat(context).doesNotHaveBean("aasOpenApiGroup.submodelEndpoint"));
    }

    @Test
    void backsOffOutsideServletWebApplications() {
        new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(AasOpenApiAutoConfiguration.class))
                .withBean("endpoint", AasEndpoint.class,
                        () -> AasEndpoint.builder("/api").submodels(new FixtureProvider()).build())
                .run(context -> assertThat(context).doesNotHaveBean(GroupedOpenApi.class));
    }
}
