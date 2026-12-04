package org.eclipse.slm.aas.clients.shellservice;

import org.eclipse.slm.aas.core.profile.AasServiceProfile;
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

class AasServiceClientFactoryTest {

    @Test
    void usesConfiguredUrlWithoutDiscovery() {
        var client = new AasServiceClientFactory("http://configured:8081", (DiscoveryClient) null).getClient();

        assertThat(client.baseUrl()).isEqualTo("http://configured:8081");
        assertThat(client.shellUrl()).isEqualTo("http://configured:8081/aas");
    }

    @Test
    void usesDiscoveredInstanceAndAuth() {
        var discovery = mock(DiscoveryClient.class);
        when(discovery.getInstances(AasServiceClientFactory.DISCOVERY_SERVICE_ID)).thenReturn(List.<ServiceInstance>of(
                new DefaultServiceInstance("i1", "aas-service", "aas", 8081, false, Map.of("path", "api"))));
        var auth = new BearerTokenAuthRequestInterceptor("x");

        var client = new AasServiceClientFactory("http://configured", discovery).getClient(auth);

        assertThat(client.baseUrl()).isEqualTo("http://aas:8081/api");
        assertThat(client.config().auth()).isSameAs(auth);
    }

    @Test
    void builderAllowsFurtherConfiguration() {
        var client = new AasServiceClientFactory("http://configured", (DiscoveryClient) null)
                .clientBuilder()
                .profile(AasServiceProfile.SSP_002_V3_2)
                .build();

        assertThat(client.activeProfiles().profiles()).containsExactly(AasServiceProfile.SSP_002_V3_2);
    }
}
