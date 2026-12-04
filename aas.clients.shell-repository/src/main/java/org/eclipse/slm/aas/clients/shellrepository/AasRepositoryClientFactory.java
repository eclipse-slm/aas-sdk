package org.eclipse.slm.aas.clients.shellrepository;

import org.eclipse.slm.aas.clients.core.auth.AuthRequestInterceptor;
import org.eclipse.slm.aas.clients.core.spring.ServiceUrlResolver;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.cloud.client.discovery.DiscoveryClient;
import org.springframework.stereotype.Component;

/**
 * Spring entry point. The URL comes from the discovery service {@code aas-repository}
 * (optional metadata {@code path}) or the property {@code aas.aas-repository.url}.
 *
 * <p>For a shell found in a registry (the old static {@code FromShellDescriptor}) use
 * {@link org.eclipse.slm.aas.clients.shellservice.AasEndpoints#forDescriptor AasEndpoints}.
 */
@Component
public class AasRepositoryClientFactory {

    public static final String DISCOVERY_SERVICE_ID = "aas-repository";

    private final String configuredUrl;
    private final DiscoveryClient discoveryClient;

    @Autowired
    public AasRepositoryClientFactory(@Value("${aas.aas-repository.url:}") String configuredUrl,
                                    ObjectProvider<DiscoveryClient> discoveryClient) {
        this(configuredUrl, discoveryClient.getIfAvailable());
    }

    public AasRepositoryClientFactory(String configuredUrl, DiscoveryClient discoveryClient) {
        this.configuredUrl = configuredUrl;
        this.discoveryClient = discoveryClient;
    }

    public AasRepositoryClient getClient() {
        return clientBuilder().build();
    }

    public AasRepositoryClient getClient(AuthRequestInterceptor auth) {
        return clientBuilder().auth(auth).build();
    }

    /** Builder with the resolved URL, for profile, timeout or version settings. */
    public AasRepositoryClient.Builder clientBuilder() {
        return AasRepositoryClient.builder(
                ServiceUrlResolver.resolve(configuredUrl, discoveryClient, DISCOVERY_SERVICE_ID));
    }
}
