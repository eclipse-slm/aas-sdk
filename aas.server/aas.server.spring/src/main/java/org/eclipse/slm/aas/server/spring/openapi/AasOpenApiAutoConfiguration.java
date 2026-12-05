package org.eclipse.slm.aas.server.spring.openapi;

import org.eclipse.slm.aas.server.core.endpoint.AasEndpoint;
import org.eclipse.slm.aas.server.spring.AasServerAutoConfiguration;
import org.springdoc.core.models.GroupedOpenApi;
import org.springframework.beans.factory.ListableBeanFactory;
import org.springframework.beans.factory.support.BeanDefinitionBuilder;
import org.springframework.beans.factory.support.BeanDefinitionRegistry;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.ImportBeanDefinitionRegistrar;
import org.springframework.core.type.AnnotationMetadata;

/**
 * Documents every {@link AasEndpoint} bean in its own springdoc group ({@link AasOpenApi#group(AasEndpoint)}), named
 * after its base path, e.g. {@code /v3/api-docs/aas-resources-resourceId}. Active when springdoc
 * ({@code springdoc-openapi-starter-common}, e.g. through {@code springdoc-openapi-starter-webmvc-ui}) is on the class
 * path; {@code aas.server.openapi.enabled=false} switches it off.
 *
 * <p>The groups are registered as bean definitions {@code aasOpenApiGroup.<endpoint bean name>} while the
 * configuration is read, before springdoc decides whether the application has groups, so that the group endpoints
 * exist even if the application defines no group itself. Therefore the endpoint beans must be defined by the
 * application's configuration (or an auto-configuration ordered before this one). Applications that define their own
 * groups keep them; {@link AasOpenApi#customizer(AasEndpoint)} adds an endpoint to any other document.
 */
@AutoConfiguration(after = AasServerAutoConfiguration.class,
        beforeName = "org.springdoc.webmvc.core.configuration.MultipleOpenApiSupportConfiguration")
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
@ConditionalOnClass(name = "org.springdoc.core.models.GroupedOpenApi")
@ConditionalOnBooleanProperty(name = "aas.server.openapi.enabled", matchIfMissing = true)
@Import(AasOpenApiAutoConfiguration.Groups.class)
public class AasOpenApiAutoConfiguration {

    /** The prefix of the bean names of the groups; the endpoint's bean name follows. */
    public static final String GROUP_BEAN_PREFIX = "aasOpenApiGroup.";

    /** Registers one {@link GroupedOpenApi} per {@link AasEndpoint} bean definition. */
    static class Groups implements ImportBeanDefinitionRegistrar {

        @Override
        public void registerBeanDefinitions(AnnotationMetadata metadata, BeanDefinitionRegistry registry) {
            if (!(registry instanceof ListableBeanFactory beanFactory)) {
                return;
            }
            for (var endpointName : beanFactory.getBeanNamesForType(AasEndpoint.class, true, false)) {
                var groupName = GROUP_BEAN_PREFIX + endpointName;
                if (registry.containsBeanDefinition(groupName)) {
                    continue;
                }
                registry.registerBeanDefinition(groupName, BeanDefinitionBuilder.genericBeanDefinition(
                        GroupedOpenApi.class,
                        () -> AasOpenApi.group(beanFactory.getBean(endpointName, AasEndpoint.class)))
                        .getBeanDefinition());
            }
        }
    }
}
