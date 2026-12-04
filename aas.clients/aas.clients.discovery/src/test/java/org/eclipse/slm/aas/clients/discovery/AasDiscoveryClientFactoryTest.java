package org.eclipse.slm.aas.clients.discovery;

import org.eclipse.slm.aas.core.profile.AasDiscoveryProfile;
import org.eclipse.slm.aas.clients.core.auth.BearerTokenAuthRequestInterceptor;
import org.junit.jupiter.api.Test;
import org.springframework.cloud.client.DefaultServiceInstance;
import org.springframework.cloud.client.ServiceInstance;
import org.springframework.cloud.client.discovery.DiscoveryClient;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class AasDiscoveryClientFactoryTest {

    @Test
    void usesConfiguredUrlWithoutDiscovery() {
        var factory = new AasDiscoveryClientFactory("http://configured:8084", (DiscoveryClient) null);

        var client = factory.getClient();

        assertThat(client.baseUrl()).isEqualTo("http://configured:8084");
        assertThat(client.config().auth()).isNull();
    }

    @Test
    void usesDiscoveredInstanceWithPathAndAuth() {
        var discovery = mock(DiscoveryClient.class);
        when(discovery.getInstances(AasDiscoveryClientFactory.DISCOVERY_SERVICE_ID)).thenReturn(List.<ServiceInstance>of(
                new DefaultServiceInstance("i1", "discovery", "disc", 8084, false, Map.of("path", "/api/v3.0"))));
        var auth = new BearerTokenAuthRequestInterceptor("x");

        var client = new AasDiscoveryClientFactory("http://configured", discovery).getClient(auth);

        assertThat(AasDiscoveryClientFactory.DISCOVERY_SERVICE_ID).isEqualTo("discovery");
        assertThat(client.baseUrl()).isEqualTo("http://disc:8084/api/v3.0");
        assertThat(client.config().auth()).isSameAs(auth);
    }

    @Test
    void builderAllowsFurtherConfiguration() {
        var client = new AasDiscoveryClientFactory("http://configured", (DiscoveryClient) null)
                .clientBuilder()
                .profile(AasDiscoveryProfile.SSP_002_V3_1)
                .build();

        assertThat(client.activeProfiles().profiles()).containsExactly(AasDiscoveryProfile.SSP_002_V3_1);
    }
}
