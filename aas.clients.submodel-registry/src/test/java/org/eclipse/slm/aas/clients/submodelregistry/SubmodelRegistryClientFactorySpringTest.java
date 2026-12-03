package org.eclipse.slm.aas.clients.submodelregistry;

import org.junit.jupiter.api.Test;
import org.springframework.cloud.client.discovery.DiscoveryClient;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.core.env.MapPropertySource;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** Wires the factory with plain spring-context (no Boot, no Spring Cloud discovery). */
class SubmodelRegistryClientFactorySpringTest {

    @Test
    void factoryBeanUsesConfiguredUrlWithoutDiscoveryClientBean() {
        try (var context = new AnnotationConfigApplicationContext()) {
            context.getEnvironment().getPropertySources().addFirst(new MapPropertySource("test",
                    Map.of("aas.submodel-registry.url", "http://configured-registry:8083/api/v3.0")));
            context.register(SubmodelRegistryClientFactory.class);
            context.refresh();

            assertThat(context.getBeanProvider(DiscoveryClient.class).getIfAvailable()).isNull();
            var client = context.getBean(SubmodelRegistryClientFactory.class).getClient();

            assertThat(client.baseUrl()).isEqualTo("http://configured-registry:8083/api/v3.0");
        }
    }
}
