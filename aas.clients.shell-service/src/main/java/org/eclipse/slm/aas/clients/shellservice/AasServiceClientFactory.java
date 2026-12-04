package org.eclipse.slm.aas.clients.shellservice;

import org.eclipse.slm.aas.clients.core.auth.AuthRequestInterceptor;
import org.eclipse.slm.aas.clients.core.spring.ServiceUrlResolver;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.cloud.client.discovery.DiscoveryClient;
import org.springframework.stereotype.Component;

/**
 * Spring entry point for one standalone AAS Service. The URL comes from the discovery service {@code aas-service}
 * (optional metadata {@code path}) or the property {@code aas.aas-service.url}. For shells whose URL is only known
 * at runtime (e.g. from a shell descriptor), use {@link AasServiceClient#builder(String)} directly.
 */
@Component
public class AasServiceClientFactory {

    public static final String DISCOVERY_SERVICE_ID = "aas-service";

    private final String configuredUrl;
    private final DiscoveryClient discoveryClient;

    @Autowired
    public AasServiceClientFactory(@Value("${aas.aas-service.url:}") String configuredUrl,
                                   ObjectProvider<DiscoveryClient> discoveryClient) {
        this(configuredUrl, discoveryClient.getIfAvailable());
    }

    public AasServiceClientFactory(String configuredUrl, DiscoveryClient discoveryClient) {
        this.configuredUrl = configuredUrl;
        this.discoveryClient = discoveryClient;
    }

    public AasServiceClient getClient() {
        return clientBuilder().build();
    }

    public AasServiceClient getClient(AuthRequestInterceptor auth) {
        return clientBuilder().auth(auth).build();
    }

    /** Builder with the resolved URL, for profile, timeout or version settings. */
    public AasServiceClient.Builder clientBuilder() {
        return AasServiceClient.builder(ServiceUrlResolver.resolve(configuredUrl, discoveryClient, DISCOVERY_SERVICE_ID));
    }
}
