package org.eclipse.slm.aas.clients.shellregistry;

import org.junit.jupiter.api.Test;
import org.springframework.cloud.client.DefaultServiceInstance;
import org.springframework.cloud.client.ServiceInstance;
import org.springframework.cloud.client.discovery.DiscoveryClient;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.core.env.MapPropertySource;

import java.util.List;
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

    @Test
    void factoryBeanResolvesUrlFromDiscoveryClientBean() {
        DiscoveryClient stub = new DiscoveryClient() {
            @Override
            public String description() {
                return "stub";
            }

            @Override
            public List<ServiceInstance> getInstances(String serviceId) {
                return AasRegistryClientFactory.DISCOVERY_SERVICE_ID.equals(serviceId)
                        ? List.of(new DefaultServiceInstance("i1", serviceId, "registry.example", 1234, false,
                                Map.of("path", "/api")))
                        : List.of();
            }

            @Override
            public List<String> getServices() {
                return List.of(AasRegistryClientFactory.DISCOVERY_SERVICE_ID);
            }
        };
        try (var context = new AnnotationConfigApplicationContext()) {
            context.registerBean(DiscoveryClient.class, () -> stub);
            context.register(AasRegistryClientFactory.class);
            context.refresh();

            var client = context.getBean(AasRegistryClientFactory.class).getClient();

            assertThat(client.baseUrl()).isEqualTo("http://registry.example:1234/api");
        }
    }
}
