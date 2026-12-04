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
 * <p>For BaSyx milestone-15 set {@code aas.aasx-file.base64-url-encoded-form-fields=true} (default {@code false}),
 * which applies {@link AasxFileClient.Builder#base64UrlEncodedFormFields()} to every client of this factory.
 */
@Component
public class AasxFileClientFactory {

    public static final String DISCOVERY_SERVICE_ID = "aasx-file";

    private final String configuredUrl;
    private final DiscoveryClient discoveryClient;
    private final boolean base64UrlEncodedFormFields;

    @Autowired
    public AasxFileClientFactory(@Value("${aas.aasx-file.url:}") String configuredUrl,
                                 ObjectProvider<DiscoveryClient> discoveryClient,
                                 @Value("${aas.aasx-file.base64-url-encoded-form-fields:false}")
                                 boolean base64UrlEncodedFormFields) {
        this(configuredUrl, discoveryClient.getIfAvailable(), base64UrlEncodedFormFields);
    }

    public AasxFileClientFactory(String configuredUrl, DiscoveryClient discoveryClient) {
        this(configuredUrl, discoveryClient, false);
    }

    public AasxFileClientFactory(String configuredUrl, DiscoveryClient discoveryClient,
                                 boolean base64UrlEncodedFormFields) {
        this.configuredUrl = configuredUrl;
        this.discoveryClient = discoveryClient;
        this.base64UrlEncodedFormFields = base64UrlEncodedFormFields;
    }

    public AasxFileClient getClient() {
        return clientBuilder().build();
    }

    public AasxFileClient getClient(AuthRequestInterceptor auth) {
        return clientBuilder().auth(auth).build();
    }

    /**
     * Builder with the resolved URL and the configured form field encoding, for profile, timeout or version
     * settings.
     */
    public AasxFileClient.Builder clientBuilder() {
        var builder = AasxFileClient.builder(
                ServiceUrlResolver.resolve(configuredUrl, discoveryClient, DISCOVERY_SERVICE_ID));
        return base64UrlEncodedFormFields ? builder.base64UrlEncodedFormFields() : builder;
    }
}
