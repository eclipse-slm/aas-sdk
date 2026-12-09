package org.eclipse.slm.aas.server.mqtt;

import org.eclipse.slm.aas.core.events.SubmodelRepositoryTopics;

import java.util.Objects;

/**
 * Settings of {@link MqttChangeListener}.
 *
 * @param serverUri      the broker, e.g. {@code tcp://aas-broker:1884}
 * @param clientId       the MQTT client id, unique per broker
 * @param username       user name, {@code null} or blank: connect without credentials
 * @param password       password of the user
 * @param repositoryName the second topic level, e.g. {@code resource-management}; it tells consumers which server
 *                       the event comes from (BaSyx uses {@code sm-repo})
 * @param qos            quality of service, 0 to 2
 * @param queueCapacity  how many events wait at most for publishing; further events are dropped
 */
public record MqttEventsSettings(String serverUri, String clientId, String username, String password,
                                 String repositoryName, int qos, int queueCapacity) {

    public static final int DEFAULT_QOS = 1;
    public static final int DEFAULT_QUEUE_CAPACITY = 10_000;

    public MqttEventsSettings {
        Objects.requireNonNull(serverUri, "serverUri");
        Objects.requireNonNull(clientId, "clientId");
        SubmodelRepositoryTopics.checkRepositoryName(repositoryName);
        if (qos < 0 || qos > 2) {
            throw new IllegalArgumentException("qos must be 0, 1 or 2: " + qos);
        }
        if (queueCapacity < 1) {
            throw new IllegalArgumentException("queueCapacity must be positive: " + queueCapacity);
        }
    }

    /** Leaves the password out. */
    @Override
    public String toString() {
        return "MqttEventsSettings[serverUri=" + serverUri + ", clientId=" + clientId + ", username=" + username
                + ", repositoryName=" + repositoryName + ", qos=" + qos + ", queueCapacity=" + queueCapacity + "]";
    }
}
