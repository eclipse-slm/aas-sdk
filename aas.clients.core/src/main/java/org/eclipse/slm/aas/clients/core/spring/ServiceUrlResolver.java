package org.eclipse.slm.aas.clients.core.spring;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.cloud.client.ServiceInstance;
import org.springframework.cloud.client.discovery.DiscoveryClient;

import java.util.List;
import java.util.Map;

/**
 * Resolves the base URL of a service: first via Spring Cloud {@link DiscoveryClient} (optional metadata
 * {@code path} is normalised and appended), then from the configured URL. Uses the first instance; no load
 * balancing. If the discovery client fails, the configured URL is used when set, otherwise the failure is rethrown.
 *
 * <p><b>Internal:</b> used by client implementations; not part of the public API and may change without notice.
 */
public final class ServiceUrlResolver {

    private static final Logger LOG = LoggerFactory.getLogger(ServiceUrlResolver.class);

    private ServiceUrlResolver() {
    }

    public static String resolve(String configuredUrl, DiscoveryClient discoveryClient, String serviceId) {
        boolean hasConfigured = configuredUrl != null && !configuredUrl.isBlank();
        if (discoveryClient != null) {
            List<ServiceInstance> instances = null;
            try {
                instances = discoveryClient.getInstances(serviceId);
            } catch (RuntimeException e) {
                LOG.warn("Discovery client failed for service '{}': {}", serviceId, e.toString());
                if (!hasConfigured) {
                    throw e;
                }
            }
            if (instances != null && !instances.isEmpty()) {
                var instance = instances.get(0);
                var url = instance.getUri().toString() + normalisePath(instance.getMetadata());
                LOG.debug("Using URL '{}' of service '{}' from discovery client", url, serviceId);
                return url;
            }
            if (instances != null) {
                LOG.debug("No instance of service '{}' found via discovery client, using configured URL", serviceId);
            }
        }
        if (!hasConfigured) {
            throw new IllegalStateException("No URL configured for service '" + serviceId
                    + "' and no instance found via discovery client");
        }
        return configuredUrl;
    }

    private static String normalisePath(Map<String, String> metadata) {
        var path = metadata == null ? null : metadata.get("path");
        if (path == null || path.isBlank()) {
            return "";
        }
        path = path.trim();
        return path.startsWith("/") ? path : "/" + path;
    }
}
