package org.eclipse.slm.aas.clients.aasxfile;

import org.eclipse.slm.aas.clients.core.auth.AuthRequestInterceptor;
import org.eclipse.slm.aas.clients.core.spring.ServiceUrlResolver;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.cloud.client.discovery.DiscoveryClient;
import org.springframework.stereotype.Component;

/**
 * Spring entry point. The URL comes from the discovery service {@code aasx-file} (optional metadata {@code path}) or
 * the property {@code aas.aasx-file.url}. The old {@code aas.clients} module had no AASX File Server client.
 *
 * <p>For BaSyx milestone-15 configure {@code clientBuilder().base64UrlEncodedFormFields()}.
 */
@Component
public class AasxFileClientFactory {

    public static final String DISCOVERY_SERVICE_ID = "aasx-file";

    private final String configuredUrl;
    private final DiscoveryClient discoveryClient;

    @Autowired
    public AasxFileClientFactory(@Value("${aas.aasx-file.url:}") String configuredUrl,
                                 ObjectProvider<DiscoveryClient> discoveryClient) {
        this(configuredUrl, discoveryClient.getIfAvailable());
    }

    public AasxFileClientFactory(String configuredUrl, DiscoveryClient discoveryClient) {
        this.configuredUrl = configuredUrl;
        this.discoveryClient = discoveryClient;
    }

    public AasxFileClient getClient() {
        return clientBuilder().build();
    }

    public AasxFileClient getClient(AuthRequestInterceptor auth) {
        return clientBuilder().auth(auth).build();
    }

    /** Builder with the resolved URL, for profile, timeout, version or form field settings. */
    public AasxFileClient.Builder clientBuilder() {
        return AasxFileClient.builder(ServiceUrlResolver.resolve(configuredUrl, discoveryClient, DISCOVERY_SERVICE_ID));
    }
}
