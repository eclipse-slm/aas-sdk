package org.eclipse.slm.aas.clients.conceptdescriptionrepository;

import org.eclipse.slm.aas.clients.core.auth.AuthRequestInterceptor;
import org.eclipse.slm.aas.clients.core.spring.ServiceUrlResolver;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.cloud.client.discovery.DiscoveryClient;
import org.springframework.stereotype.Component;

/**
 * Spring entry point. The URL comes from the discovery service {@code concept-description-repository}
 * (optional metadata {@code path}) or the property {@code aas.concept-descriptions-repository.url}, the key of the
 * old {@code aas.clients} module (note the plural "descriptions").
 *
 * <p>The old {@code aas.clients} module had no factory: its {@code ConceptDescriptionRepositoryClient} was itself
 * the Spring component. The new client is created by this factory instead.
 */
@Component
public class ConceptDescriptionRepositoryClientFactory {

    public static final String DISCOVERY_SERVICE_ID = "concept-description-repository";

    private final String configuredUrl;
    private final DiscoveryClient discoveryClient;

    @Autowired
    public ConceptDescriptionRepositoryClientFactory(
            @Value("${aas.concept-descriptions-repository.url:}") String configuredUrl,
            ObjectProvider<DiscoveryClient> discoveryClient) {
        this(configuredUrl, discoveryClient.getIfAvailable());
    }

    public ConceptDescriptionRepositoryClientFactory(String configuredUrl, DiscoveryClient discoveryClient) {
        this.configuredUrl = configuredUrl;
        this.discoveryClient = discoveryClient;
    }

    public ConceptDescriptionRepositoryClient getClient() {
        return clientBuilder().build();
    }

    public ConceptDescriptionRepositoryClient getClient(AuthRequestInterceptor auth) {
        return clientBuilder().auth(auth).build();
    }

    /** Builder with the resolved URL, for profile, timeout or version settings. */
    public ConceptDescriptionRepositoryClient.Builder clientBuilder() {
        return ConceptDescriptionRepositoryClient.builder(
                ServiceUrlResolver.resolve(configuredUrl, discoveryClient, DISCOVERY_SERVICE_ID));
    }
}
