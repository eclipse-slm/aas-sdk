package org.eclipse.slm.aas.clients.conceptdescriptionrepository;

import org.eclipse.slm.aas.core.profile.ConceptDescriptionRepositoryProfile;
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

class ConceptDescriptionRepositoryClientFactoryTest {

    @Test
    void usesConfiguredUrlWithoutDiscovery() {
        var factory = new ConceptDescriptionRepositoryClientFactory("http://configured:8081", (DiscoveryClient) null);

        var client = factory.getClient();

        assertThat(client.baseUrl()).isEqualTo("http://configured:8081");
        assertThat(client.config().auth()).isNull();
    }

    @Test
    void usesDiscoveredInstanceWithPathAndAuth() {
        var discovery = mock(DiscoveryClient.class);
        when(discovery.getInstances(ConceptDescriptionRepositoryClientFactory.DISCOVERY_SERVICE_ID))
                .thenReturn(List.<ServiceInstance>of(new DefaultServiceInstance("i1", "concept-description-repository",
                        "cds", 8081, false, Map.of("path", "api/v3.0"))));
        var auth = new BearerTokenAuthRequestInterceptor("x");

        var client = new ConceptDescriptionRepositoryClientFactory("http://configured", discovery).getClient(auth);

        assertThat(ConceptDescriptionRepositoryClientFactory.DISCOVERY_SERVICE_ID)
                .isEqualTo("concept-description-repository");
        assertThat(client.baseUrl()).isEqualTo("http://cds:8081/api/v3.0");
        assertThat(client.config().auth()).isSameAs(auth);
    }

    @Test
    void builderAllowsFurtherConfiguration() {
        var client = new ConceptDescriptionRepositoryClientFactory("http://configured", (DiscoveryClient) null)
                .clientBuilder()
                .profile(ConceptDescriptionRepositoryProfile.SSP_002_V3_2)
                .build();

        assertThat(client.activeProfiles().profiles()).containsExactly(ConceptDescriptionRepositoryProfile.SSP_002_V3_2);
    }
}
