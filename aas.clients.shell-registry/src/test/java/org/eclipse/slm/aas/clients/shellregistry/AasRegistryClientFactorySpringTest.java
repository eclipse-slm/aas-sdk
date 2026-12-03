package org.eclipse.slm.aas.clients.shellregistry;

import org.junit.jupiter.api.Test;
import org.springframework.cloud.client.discovery.DiscoveryClient;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.core.env.MapPropertySource;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** Wires the factory with plain spring-context (no Boot, no Spring Cloud discovery). */
class AasRegistryClientFactorySpringTest {

    @Test
    void factoryBeanUsesConfiguredUrlWithoutDiscoveryClientBean() {
        try (var context = new AnnotationConfigApplicationContext()) {
            context.getEnvironment().getPropertySources().addFirst(new MapPropertySource("test",
                    Map.of("aas.aas-registry.url", "http://configured-registry:8082/api/v3.0")));
            context.register(AasRegistryClientFactory.class);
            context.refresh();

            assertThat(context.getBeanProvider(DiscoveryClient.class).getIfAvailable()).isNull();
            var client = context.getBean(AasRegistryClientFactory.class).getClient();

            assertThat(client.baseUrl()).isEqualTo("http://configured-registry:8082/api/v3.0");
        }
    }
}
