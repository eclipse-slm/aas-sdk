package org.eclipse.slm.aas.clients.submodelregistry;

import org.eclipse.slm.aas.core.profile.SubmodelRegistryProfile;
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

class SubmodelRegistryClientFactoryTest {

    @Test
    void usesConfiguredUrlWithoutDiscovery() {
        var factory = new SubmodelRegistryClientFactory("http://configured:8083", (DiscoveryClient) null);

        var client = factory.getClient();

        assertThat(client.baseUrl()).isEqualTo("http://configured:8083");
        assertThat(client.config().auth()).isNull();
    }

    @Test
    void usesDiscoveredInstanceAndAuth() {
        var discovery = mock(DiscoveryClient.class);
        when(discovery.getInstances(SubmodelRegistryClientFactory.DISCOVERY_SERVICE_ID)).thenReturn(List.<ServiceInstance>of(
                new DefaultServiceInstance("i1", "submodel-registry", "reg", 8083, false, Map.of())));
        var auth = new BearerTokenAuthRequestInterceptor("x");

        var client = new SubmodelRegistryClientFactory("http://configured", discovery).getClient(auth);

        assertThat(client.baseUrl()).isEqualTo("http://reg:8083");
        assertThat(client.config().auth()).isSameAs(auth);
    }

    @Test
    void builderAllowsFurtherConfiguration() {
        var client = new SubmodelRegistryClientFactory("http://configured", (DiscoveryClient) null)
                .clientBuilder()
                .profile(SubmodelRegistryProfile.SSP_002_V3_0)
                .build();

        assertThat(client.activeProfiles().profiles()).containsExactly(SubmodelRegistryProfile.SSP_002_V3_0);
    }
}
