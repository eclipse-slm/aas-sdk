package org.eclipse.slm.aas.clients.submodelservice;

import org.eclipse.slm.aas.core.profile.SubmodelServiceProfile;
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

class SubmodelServiceClientFactoryTest {

    @Test
    void usesConfiguredUrlWithoutDiscovery() {
        var factory = new SubmodelServiceClientFactory("http://configured:8081", (DiscoveryClient) null);

        var client = factory.getClient();

        assertThat(client.baseUrl()).isEqualTo("http://configured:8081");
        assertThat(client.submodelUrl()).isEqualTo("http://configured:8081/submodel");
        assertThat(client.config().auth()).isNull();
    }

    @Test
    void usesDiscoveredInstanceAndAuth() {
        var discovery = mock(DiscoveryClient.class);
        when(discovery.getInstances(SubmodelServiceClientFactory.DISCOVERY_SERVICE_ID)).thenReturn(List.<ServiceInstance>of(
                new DefaultServiceInstance("i1", "submodel-service", "sm", 8081, false, Map.of("path", "api"))));
        var auth = new BearerTokenAuthRequestInterceptor("x");

        var client = new SubmodelServiceClientFactory("http://configured", discovery).getClient(auth);

        assertThat(client.baseUrl()).isEqualTo("http://sm:8081/api");
        assertThat(client.config().auth()).isSameAs(auth);
    }

    @Test
    void builderAllowsFurtherConfiguration() {
        var client = new SubmodelServiceClientFactory("http://configured", (DiscoveryClient) null)
                .clientBuilder()
                .profile(SubmodelServiceProfile.SSP_003_V3_0)
                .build();

        assertThat(client.activeProfiles().profiles()).containsExactly(SubmodelServiceProfile.SSP_003_V3_0);
    }
}
