package org.eclipse.slm.aas.server.spring;

import org.eclipse.slm.aas.server.core.endpoint.AasChangeListener;
import org.eclipse.slm.aas.server.core.endpoint.AasChangePublisher;
import org.eclipse.slm.aas.server.core.endpoint.AasEndpoint;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.web.servlet.function.RouterFunction;
import org.springframework.web.servlet.function.ServerResponse;

/**
 * Serves every {@link AasEndpoint} bean of a servlet web application through one {@link RouterFunction} bean named
 * {@code aasRouterFunction} (in bean order, see {@link org.springframework.core.annotation.Order}). Define a bean of
 * that name to take over the registration. The bean is {@link AutoCloseable} and closed with the context, which
 * stops the timers of asynchronous operation timeouts of its endpoint handlers.
 *
 * <p>Every {@link AasChangeListener} bean (in bean order) is told about the successful writes of every endpoint, in
 * addition to the endpoint's own listeners; {@code aas.server.remote} contributes one that updates the registries of
 * its {@code RegistrySynchronizer} beans.
 */
@AutoConfiguration
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
@ConditionalOnClass(RouterFunction.class)
public class AasServerAutoConfiguration {

    @Bean
    @ConditionalOnBean(AasEndpoint.class)
    @ConditionalOnMissingBean(name = "aasRouterFunction")
    public RouterFunction<ServerResponse> aasRouterFunction(ObjectProvider<AasEndpoint> endpoints,
                                                            ObjectProvider<AasChangeListener> changeListeners) {
        return AasRouterFunctions.of(endpoints.orderedStream().toList(), changeListeners.orderedStream().toList());
    }

    /**
     * Reports changes the application made without a write through an endpoint to the same listeners as the
     * endpoints' handlers: the endpoint's own, then every {@link AasChangeListener} bean.
     */
    @Bean
    @ConditionalOnBean(AasEndpoint.class)
    @ConditionalOnMissingBean
    public AasChangePublisher aasChangePublisher(ObjectProvider<AasChangeListener> changeListeners) {
        return new AasChangePublisher(changeListeners.orderedStream().toList());
    }
}
