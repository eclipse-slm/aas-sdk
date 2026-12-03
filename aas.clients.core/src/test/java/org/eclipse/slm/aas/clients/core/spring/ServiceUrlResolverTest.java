package org.eclipse.slm.aas.clients.core.spring;

import org.junit.jupiter.api.Test;
import org.springframework.cloud.client.DefaultServiceInstance;
import org.springframework.cloud.client.ServiceInstance;
import org.springframework.cloud.client.discovery.DiscoveryClient;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class ServiceUrlResolverTest {

    @Test
    void prefersDiscoveredInstanceIncludingPathMetadata() {
        var discovery = mock(DiscoveryClient.class);
        when(discovery.getInstances("submodel-registry")).thenReturn(List.<ServiceInstance>of(
                new DefaultServiceInstance("i1", "submodel-registry", "reg-host", 8083, false, Map.of("path", "/api/v3.0"))));

        assertThat(ServiceUrlResolver.resolve("http://configured", discovery, "submodel-registry"))
                .isEqualTo("http://reg-host:8083/api/v3.0");
    }

    @Test
    void fallsBackToConfiguredUrl() {
        var discovery = mock(DiscoveryClient.class);
        when(discovery.getInstances("submodel-registry")).thenReturn(List.of());

        assertThat(ServiceUrlResolver.resolve("http://configured", discovery, "submodel-registry"))
                .isEqualTo("http://configured");
        assertThat(ServiceUrlResolver.resolve("http://configured", null, "submodel-registry"))
                .isEqualTo("http://configured");
    }

    @Test
    void failsWithoutAnyUrl() {
        assertThatThrownBy(() -> ServiceUrlResolver.resolve("", null, "submodel-registry"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("submodel-registry");
    }
}
