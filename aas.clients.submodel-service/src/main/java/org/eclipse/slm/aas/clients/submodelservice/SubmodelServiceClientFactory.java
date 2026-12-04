package org.eclipse.slm.aas.clients.submodelservice;

import org.eclipse.slm.aas.clients.core.auth.AuthRequestInterceptor;
import org.eclipse.slm.aas.clients.core.spring.ServiceUrlResolver;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.cloud.client.discovery.DiscoveryClient;
import org.springframework.stereotype.Component;

/**
 * Spring entry point for one standalone Submodel Service. The URL comes from the discovery service
 * {@code submodel-service} (optional metadata {@code path}) or the property {@code aas.submodel-service.url}.
 * For submodels whose URL is only known at runtime (e.g. from a submodel descriptor), use
 * {@link SubmodelServiceClient#builder(String)} directly.
 */
@Component
public class SubmodelServiceClientFactory {

    public static final String DISCOVERY_SERVICE_ID = "submodel-service";

    private final String configuredUrl;
    private final DiscoveryClient discoveryClient;

    @Autowired
    public SubmodelServiceClientFactory(@Value("${aas.submodel-service.url:}") String configuredUrl,
                                        ObjectProvider<DiscoveryClient> discoveryClient) {
        this(configuredUrl, discoveryClient.getIfAvailable());
    }

    public SubmodelServiceClientFactory(String configuredUrl, DiscoveryClient discoveryClient) {
        this.configuredUrl = configuredUrl;
        this.discoveryClient = discoveryClient;
    }

    public SubmodelServiceClient getClient() {
        return clientBuilder().build();
    }

    public SubmodelServiceClient getClient(AuthRequestInterceptor auth) {
        return clientBuilder().auth(auth).build();
    }

    /** Builder with the resolved URL, for profile, timeout or version settings. */
    public SubmodelServiceClient.Builder clientBuilder() {
        return SubmodelServiceClient.builder(
                ServiceUrlResolver.resolve(configuredUrl, discoveryClient, DISCOVERY_SERVICE_ID));
    }
}
