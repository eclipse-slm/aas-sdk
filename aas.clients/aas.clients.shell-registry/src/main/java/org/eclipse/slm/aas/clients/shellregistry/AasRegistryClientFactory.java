package org.eclipse.slm.aas.clients.shellregistry;

import org.eclipse.slm.aas.clients.core.auth.AuthRequestInterceptor;
import org.eclipse.slm.aas.clients.core.spring.ServiceUrlResolver;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.cloud.client.discovery.DiscoveryClient;
import org.springframework.stereotype.Component;

/**
 * Spring entry point. The URL comes from the discovery service {@code aas-registry}
 * (optional metadata {@code path}) or the property {@code aas.aas-registry.url}.
 */
@Component
public class AasRegistryClientFactory {

    public static final String DISCOVERY_SERVICE_ID = "aas-registry";

    private final String configuredUrl;
    private final DiscoveryClient discoveryClient;

    @Autowired
    public AasRegistryClientFactory(@Value("${aas.aas-registry.url:}") String configuredUrl,
                                    ObjectProvider<DiscoveryClient> discoveryClient) {
        this(configuredUrl, discoveryClient.getIfAvailable());
    }

    public AasRegistryClientFactory(String configuredUrl, DiscoveryClient discoveryClient) {
        this.configuredUrl = configuredUrl;
        this.discoveryClient = discoveryClient;
    }

    public AasRegistryClient getClient() {
        return clientBuilder().build();
    }

    public AasRegistryClient getClient(AuthRequestInterceptor auth) {
        return clientBuilder().auth(auth).build();
    }

    /** Builder with the resolved URL, for profile, timeout or version settings. */
    public AasRegistryClient.Builder clientBuilder() {
        return AasRegistryClient.builder(
                ServiceUrlResolver.resolve(configuredUrl, discoveryClient, DISCOVERY_SERVICE_ID));
    }
}
