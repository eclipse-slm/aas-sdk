package org.eclipse.slm.aas.server.mqtt.spring;

import org.eclipse.slm.aas.server.core.endpoint.AasChangeListener;
import org.eclipse.slm.aas.server.mqtt.MqttChangeListener;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;

/**
 * Publishes the submodel changes of all AAS server endpoints of the application as MQTT events
 * ({@link MqttChangeListener}) when {@code aas.server.mqtt.enabled=true}: writes through the endpoints and changes
 * the application reports through {@code AasChangePublisher}. The listener is an {@link AasChangeListener} bean, which
 * the Spring adapter ({@code aas.server.spring}) gives to every endpoint; it is started with the context and closed
 * with it. Replaced by a bean named {@code mqttChangeListener}.
 */
@AutoConfiguration(beforeName = "org.eclipse.slm.aas.server.spring.AasServerAutoConfiguration")
@ConditionalOnBooleanProperty(name = "aas.server.mqtt.enabled")
@EnableConfigurationProperties(MqttEventsProperties.class)
public class MqttEventsAutoConfiguration {

    @Bean(destroyMethod = "close")
    @ConditionalOnMissingBean(name = "mqttChangeListener")
    public MqttChangeListener mqttChangeListener(MqttEventsProperties properties) {
        return new MqttChangeListener(properties.toSettings()).start();
    }
}
