package org.eclipse.slm.aas.server.mqtt.spring;

import org.eclipse.slm.aas.server.mqtt.MqttEventsSettings;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.UUID;

/** Settings of the MQTT events of the AAS server endpoints ({@code aas.server.mqtt.*}), see {@link MqttEventsSettings}. */
@ConfigurationProperties("aas.server.mqtt")
public class MqttEventsProperties {

    /** Whether submodel changes are published at all. */
    private boolean enabled;
    /** The broker, e.g. {@code tcp://aas-broker:1884}. */
    private String url;
    /** The MQTT client id; default: {@code aas-server-<random>}. */
    private String clientId;
    private String username;
    private String password;
    /** The second topic level, e.g. {@code resource-management}. */
    private String repositoryName;
    private int qos = MqttEventsSettings.DEFAULT_QOS;
    private int queueCapacity = MqttEventsSettings.DEFAULT_QUEUE_CAPACITY;

    /** @throws IllegalArgumentException if a required setting is missing or invalid */
    public MqttEventsSettings toSettings() {
        if (url == null || url.isBlank()) {
            throw new IllegalArgumentException("aas.server.mqtt.url is required when aas.server.mqtt.enabled=true");
        }
        var id = clientId == null || clientId.isBlank() ? "aas-server-" + UUID.randomUUID() : clientId;
        return new MqttEventsSettings(url, id, username, password, repositoryName, qos, queueCapacity);
    }

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public String getUrl() {
        return url;
    }

    public void setUrl(String url) {
        this.url = url;
    }

    public String getClientId() {
        return clientId;
    }

    public void setClientId(String clientId) {
        this.clientId = clientId;
    }

    public String getUsername() {
        return username;
    }

    public void setUsername(String username) {
        this.username = username;
    }

    public String getPassword() {
        return password;
    }

    public void setPassword(String password) {
        this.password = password;
    }

    public String getRepositoryName() {
        return repositoryName;
    }

    public void setRepositoryName(String repositoryName) {
        this.repositoryName = repositoryName;
    }

    public int getQos() {
        return qos;
    }

    public void setQos(int qos) {
        this.qos = qos;
    }

    public int getQueueCapacity() {
        return queueCapacity;
    }

    public void setQueueCapacity(int queueCapacity) {
        this.queueCapacity = queueCapacity;
    }
}
