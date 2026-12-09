package org.eclipse.slm.aas.clients.events;

import org.eclipse.paho.client.mqttv3.MqttClient;
import org.eclipse.paho.client.mqttv3.MqttConnectOptions;
import org.eclipse.paho.client.mqttv3.persist.MemoryPersistence;
import org.eclipse.slm.aas.core.events.SubmodelRepositoryTopics.Type;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.nio.charset.StandardCharsets;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/** Receives events as an aas-environment of BaSyx 2.0.0-milestone-17 publishes them, from a broker with users. */
@Testcontainers(disabledWithoutDocker = true)
class SubmodelEventSubscriberTest {

    private static final String PAYLOAD = """
            {"modelType":"Submodel","id":"AssetInterfacesDescription-1","idShort":"AssetInterfacesDescription",
             "semanticId":{"type":"ExternalReference","keys":[{"type":"GlobalReference",
               "value":"https://admin-shell.io/idta/AssetInterfacesDescription/1/2/Submodel"}]}}
            """;

    @Container
    private static final GenericContainer<?> BROKER = new GenericContainer<>("eclipse-mosquitto:2.0.23")
            .withExposedPorts(1883)
            .withCommand("sh", "-c", "mosquitto_passwd -b -c /mosquitto/config/passwd reader r-pw"
                    + " && mosquitto_passwd -b /mosquitto/config/passwd writer w-pw"
                    + " && printf 'listener 1883\\nallow_anonymous false\\npassword_file /mosquitto/config/passwd\\n'"
                    + " > /mosquitto/config/test.conf"
                    // mosquitto reads the password file after dropping root: it must belong to its user
                    + " && chown mosquitto:mosquitto /mosquitto/config/passwd && chmod 0700 /mosquitto/config/passwd"
                    + " && exec mosquitto -c /mosquitto/config/test.conf")
            .waitingFor(Wait.forListeningPort());

    private static String uri() {
        return "tcp://" + BROKER.getHost() + ":" + BROKER.getMappedPort(1883);
    }

    @Test
    void deliversLifecycleEventsAfterConnecting() throws Exception {
        var events = new LinkedBlockingQueue<Object>();
        var listener = new SubmodelEventSubscriber.Listener() {
            @Override
            public void onEvent(SubmodelEvent event) {
                events.add(event);
            }

            @Override
            public void onConnected(boolean reconnect) {
                events.add("connected " + reconnect);
            }
        };
        try (var subscriber = new SubmodelEventSubscriber(
                new SubmodelEventSubscriber.Settings(uri(), "reader-test", "reader", "r-pw", 1), listener).start()) {
            assertThat(events.poll(20, TimeUnit.SECONDS)).isEqualTo("connected false");

            var publisher = new MqttClient(uri(), "writer-test", new MemoryPersistence());
            var options = new MqttConnectOptions();
            options.setUserName("writer");
            options.setPassword("w-pw".toCharArray());
            publisher.connect(options);
            publisher.publish("sm-repository/sm-repo/submodels/created", PAYLOAD.getBytes(StandardCharsets.UTF_8), 1, false);
            publisher.publish("sm-repository/sm-repo/submodels/U00/submodelElements/x/updated", PAYLOAD.getBytes(StandardCharsets.UTF_8), 1, false);
            publisher.publish("sm-repository/resource-management/submodels/deleted", "not json".getBytes(StandardCharsets.UTF_8), 1, false);
            publisher.publish("sm-repository/resource-management/submodels/deleted", PAYLOAD.getBytes(StandardCharsets.UTF_8), 1, false);
            publisher.disconnect();
            publisher.close();

            var created = (SubmodelEvent) events.poll(10, TimeUnit.SECONDS);
            assertThat(created.type()).isEqualTo(Type.CREATED);
            assertThat(created.repositoryName()).isEqualTo("sm-repo");
            assertThat(created.submodelId()).isEqualTo("AssetInterfacesDescription-1");
            assertThat(created.semanticId()).contains("https://admin-shell.io/idta/AssetInterfacesDescription/1/2/Submodel");
            var deleted = (SubmodelEvent) events.poll(10, TimeUnit.SECONDS);
            assertThat(deleted.type()).isEqualTo(Type.DELETED);
            assertThat(deleted.repositoryName()).isEqualTo("resource-management");
            assertThat(events.poll(1, TimeUnit.SECONDS)).isNull();
            assertThat(subscriber.isConnected()).isTrue();
        }
    }
}
