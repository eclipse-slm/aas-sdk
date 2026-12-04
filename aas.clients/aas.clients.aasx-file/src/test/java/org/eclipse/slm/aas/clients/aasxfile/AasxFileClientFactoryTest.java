package org.eclipse.slm.aas.clients.aasxfile;

import org.eclipse.slm.aas.core.profile.AasxFileProfile;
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

class AasxFileClientFactoryTest {

    @Test
    void usesConfiguredUrlWithoutDiscovery() {
        var factory = new AasxFileClientFactory("http://configured:8081", (DiscoveryClient) null);

        var client = factory.getClient();

        assertThat(client.baseUrl()).isEqualTo("http://configured:8081");
        assertThat(client.config().auth()).isNull();
    }

    @Test
    void usesDiscoveredInstanceWithPathAndAuth() {
        var discovery = mock(DiscoveryClient.class);
        when(discovery.getInstances(AasxFileClientFactory.DISCOVERY_SERVICE_ID))
                .thenReturn(List.<ServiceInstance>of(new DefaultServiceInstance("i1", "aasx-file",
                        "aasx", 8081, false, Map.of("path", "api/v3.0"))));
        var auth = new BearerTokenAuthRequestInterceptor("x");

        var client = new AasxFileClientFactory("http://configured", discovery).getClient(auth);

        assertThat(AasxFileClientFactory.DISCOVERY_SERVICE_ID)
                .isEqualTo("aasx-file");
        assertThat(client.baseUrl()).isEqualTo("http://aasx:8081/api/v3.0");
        assertThat(client.config().auth()).isSameAs(auth);
    }

    @Test
    void builderAllowsFurtherConfiguration() {
        var client = new AasxFileClientFactory("http://configured", (DiscoveryClient) null)
                .clientBuilder()
                .profile(AasxFileProfile.SSP_002_V3_2)
                .build();

        assertThat(client.activeProfiles().profiles()).containsExactly(AasxFileProfile.SSP_002_V3_2);
    }
}
