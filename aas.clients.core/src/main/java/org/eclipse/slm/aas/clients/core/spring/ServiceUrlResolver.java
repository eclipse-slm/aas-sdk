package org.eclipse.slm.aas.clients.core.spring;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.cloud.client.discovery.DiscoveryClient;

/**
 * Resolves the base URL of a service: first via Spring Cloud {@link DiscoveryClient} (optional metadata
 * {@code path} is appended), then from the configured URL.
 */
public final class ServiceUrlResolver {

    private static final Logger LOG = LoggerFactory.getLogger(ServiceUrlResolver.class);

    private ServiceUrlResolver() {
    }

    public static String resolve(String configuredUrl, DiscoveryClient discoveryClient, String serviceId) {
        if (discoveryClient != null) {
            var instances = discoveryClient.getInstances(serviceId);
            if (!instances.isEmpty()) {
                var instance = instances.get(0);
                var path = instance.getMetadata() == null ? "" : instance.getMetadata().getOrDefault("path", "");
                var url = instance.getUri().toString() + path;
                LOG.debug("Using URL '{}' of service '{}' from discovery client", url, serviceId);
                return url;
            }
            LOG.debug("No instance of service '{}' found via discovery client", serviceId);
        }
        if (configuredUrl == null || configuredUrl.isBlank()) {
            throw new IllegalStateException("No URL configured for service '" + serviceId
                    + "' and no instance found via discovery client");
        }
        return configuredUrl;
    }
}
