package org.eclipse.slm.aas.server.remote.spring;

import org.eclipse.slm.aas.server.core.endpoint.AasChangeListener;
import org.eclipse.slm.aas.server.remote.RegistrySynchronizer;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;

/**
 * Runs every {@link RegistrySynchronizer} bean of the application with a {@link RegistrySynchronizationLifecycle}
 * (properties {@code aas.server.registry.*}, see {@link RegistrySynchronizationProperties}): register at startup,
 * retry until complete, optionally resynchronize periodically and unregister on shutdown. The application defines
 * the synchronizers itself, one per endpoint whose shells it registers:
 *
 * <pre>{@code
 * @Bean
 * RegistrySynchronizer resourcesRegistration(AasEndpoint resourcesEndpoint, AasRegistryClientFactory registries) {
 *     return RegistrySynchronizer.builder(resourcesEndpoint).aasRegistry(registries.getClient())
 *             .externalBaseUrl(URI.create("https://slm.example.com/resource-management")).build();
 * }
 * }</pre>
 *
 * Off with {@code aas.server.registry.enabled=false}; replaced by a bean of type
 * {@link RegistrySynchronizationLifecycle}.
 *
 * <p>It also defines the {@link AasChangeListener} bean {@code registrySynchronizationChangeListener}
 * ({@link RegistrySynchronizationChangeListener}), which the Spring adapter ({@code aas.server.spring}) gives to the
 * handlers of all endpoints it serves: a shell or submodel created, replaced or deleted through an endpoint updates the
 * registry of the endpoint's synchronizer at once, asynchronously (see {@link RegistrySynchronizer#changeListener()}).
 * Off with {@code aas.server.registry.sync-on-change=false}; replaced by a bean of that name. An application that
 * builds its own {@code aasRouterFunction} registers the listeners itself.
 *
 * <p>The condition on {@code RegistrySynchronizer} beans sees the application's bean definitions (auto-configurations
 * are processed after the user configuration) and is ordered after {@code AasServerAutoConfiguration}; a synchronizer
 * defined by another auto-configuration must be ordered before this one.
 */
@AutoConfiguration(afterName = "org.eclipse.slm.aas.server.spring.AasServerAutoConfiguration")
@ConditionalOnBean(RegistrySynchronizer.class)
@ConditionalOnBooleanProperty(name = "aas.server.registry.enabled", matchIfMissing = true)
@EnableConfigurationProperties(RegistrySynchronizationProperties.class)
public class RegistrySynchronizationAutoConfiguration {

    @Bean
    @ConditionalOnMissingBean
    public RegistrySynchronizationLifecycle registrySynchronizationLifecycle(
            ObjectProvider<RegistrySynchronizer> synchronizers, RegistrySynchronizationProperties properties) {
        return new RegistrySynchronizationLifecycle(synchronizers.orderedStream().toList(), properties);
    }

    @Bean
    @ConditionalOnBooleanProperty(name = "aas.server.registry.sync-on-change", matchIfMissing = true)
    @ConditionalOnMissingBean(name = "registrySynchronizationChangeListener")
    public AasChangeListener registrySynchronizationChangeListener(ObjectProvider<RegistrySynchronizer> synchronizers) {
        return new RegistrySynchronizationChangeListener(synchronizers.orderedStream().toList());
    }
}
