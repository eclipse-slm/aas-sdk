package org.eclipse.slm.aas.clients.discovery;

import org.eclipse.slm.aas.clients.core.auth.AuthRequestInterceptor;
import org.eclipse.slm.aas.clients.core.spring.ServiceUrlResolver;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.cloud.client.discovery.DiscoveryClient;
import org.springframework.stereotype.Component;

/**
 * Spring entry point. The URL comes from the Spring Cloud discovery service id {@code discovery}
 * (optional metadata {@code path}) or the property {@code aas.discovery.url}.
 */
@Component
public class AasDiscoveryClientFactory {

    public static final String DISCOVERY_SERVICE_ID = "discovery";

    private final String configuredUrl;
    private final DiscoveryClient discoveryClient;

    @Autowired
    public AasDiscoveryClientFactory(@Value("${aas.discovery.url:}") String configuredUrl,
                                     ObjectProvider<DiscoveryClient> discoveryClient) {
        this(configuredUrl, discoveryClient.getIfAvailable());
    }

    public AasDiscoveryClientFactory(String configuredUrl, DiscoveryClient discoveryClient) {
        this.configuredUrl = configuredUrl;
        this.discoveryClient = discoveryClient;
    }

    public AasDiscoveryClient getClient() {
        return clientBuilder().build();
    }

    public AasDiscoveryClient getClient(AuthRequestInterceptor auth) {
        return clientBuilder().auth(auth).build();
    }

    /** Builder with the resolved URL, for profile, timeout or version settings. */
    public AasDiscoveryClient.Builder clientBuilder() {
        return AasDiscoveryClient.builder(
                ServiceUrlResolver.resolve(configuredUrl, discoveryClient, DISCOVERY_SERVICE_ID));
    }
}
