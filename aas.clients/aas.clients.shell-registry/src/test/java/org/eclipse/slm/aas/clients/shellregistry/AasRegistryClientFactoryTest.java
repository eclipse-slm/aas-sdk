package org.eclipse.slm.aas.clients.shellregistry;

import org.eclipse.slm.aas.core.profile.AasRegistryProfile;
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

class AasRegistryClientFactoryTest {

    @Test
    void usesConfiguredUrlWithoutDiscovery() {
        var factory = new AasRegistryClientFactory("http://configured:8082", (DiscoveryClient) null);

        var client = factory.getClient();

        assertThat(client.baseUrl()).isEqualTo("http://configured:8082");
        assertThat(client.config().auth()).isNull();
    }

    @Test
    void usesDiscoveredInstanceWithPathAndAuth() {
        var discovery = mock(DiscoveryClient.class);
        when(discovery.getInstances(AasRegistryClientFactory.DISCOVERY_SERVICE_ID)).thenReturn(List.<ServiceInstance>of(
                new DefaultServiceInstance("i1", "aas-registry", "reg", 8082, false, Map.of("path", "api/v3.0"))));
        var auth = new BearerTokenAuthRequestInterceptor("x");

        var client = new AasRegistryClientFactory("http://configured", discovery).getClient(auth);

        assertThat(AasRegistryClientFactory.DISCOVERY_SERVICE_ID).isEqualTo("aas-registry");
        assertThat(client.baseUrl()).isEqualTo("http://reg:8082/api/v3.0");
        assertThat(client.config().auth()).isSameAs(auth);
    }

    @Test
    void builderAllowsFurtherConfiguration() {
        var client = new AasRegistryClientFactory("http://configured", (DiscoveryClient) null)
                .clientBuilder()
                .profile(AasRegistryProfile.SSP_002_V3_0)
                .build();

        assertThat(client.activeProfiles().profiles()).containsExactly(AasRegistryProfile.SSP_002_V3_0);
    }
}
