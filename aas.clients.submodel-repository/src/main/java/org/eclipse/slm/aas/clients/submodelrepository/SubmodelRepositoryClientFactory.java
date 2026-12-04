package org.eclipse.slm.aas.clients.submodelrepository;

import org.eclipse.slm.aas.clients.core.auth.AuthRequestInterceptor;
import org.eclipse.slm.aas.clients.core.spring.ServiceUrlResolver;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.cloud.client.discovery.DiscoveryClient;
import org.springframework.stereotype.Component;

/**
 * Spring entry point. The URL comes from the discovery service {@code submodel-repository}
 * (optional metadata {@code path}) or the property {@code aas.submodel-repository.url}.
 *
 * <p>For a submodel found in a registry (the old static {@code FromSubmodelDescriptor}) use
 * {@link org.eclipse.slm.aas.clients.submodelservice.SubmodelEndpoints#forDescriptor SubmodelEndpoints}.
 */
@Component
public class SubmodelRepositoryClientFactory {

    public static final String DISCOVERY_SERVICE_ID = "submodel-repository";

    private final String configuredUrl;
    private final DiscoveryClient discoveryClient;

    @Autowired
    public SubmodelRepositoryClientFactory(@Value("${aas.submodel-repository.url:}") String configuredUrl,
                                           ObjectProvider<DiscoveryClient> discoveryClient) {
        this(configuredUrl, discoveryClient.getIfAvailable());
    }

    public SubmodelRepositoryClientFactory(String configuredUrl, DiscoveryClient discoveryClient) {
        this.configuredUrl = configuredUrl;
        this.discoveryClient = discoveryClient;
    }

    public SubmodelRepositoryClient getClient() {
        return clientBuilder().build();
    }

    public SubmodelRepositoryClient getClient(AuthRequestInterceptor auth) {
        return clientBuilder().auth(auth).build();
    }

    /** Builder with the resolved URL, for profile, timeout or version settings. */
    public SubmodelRepositoryClient.Builder clientBuilder() {
        return SubmodelRepositoryClient.builder(
                ServiceUrlResolver.resolve(configuredUrl, discoveryClient, DISCOVERY_SERVICE_ID));
    }
}
