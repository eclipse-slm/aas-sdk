package org.eclipse.slm.aas.server.mqtt;

import org.eclipse.digitaltwin.aas4j.v3.model.Submodel;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultSubmodel;
import org.eclipse.paho.client.mqttv3.MqttClient;
import org.eclipse.paho.client.mqttv3.MqttConnectOptions;
import org.eclipse.paho.client.mqttv3.MqttException;
import org.eclipse.paho.client.mqttv3.persist.MemoryPersistence;
import org.eclipse.slm.aas.core.json.AasJson;
import org.eclipse.slm.aas.core.version.ApiVersion;
import org.eclipse.slm.aas.server.core.endpoint.AasChangeEvent;
import org.eclipse.slm.aas.server.core.endpoint.AasChangeEvent.Type;
import org.eclipse.slm.aas.server.core.endpoint.AasEndpoint;
import org.eclipse.slm.aas.server.core.provider.RequestContext;
import org.eclipse.slm.aas.server.core.provider.SubmodelProvider;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.nio.charset.StandardCharsets;
import java.util.Optional;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/** Publishes to a Mosquitto broker that requires a user and password, as the broker of the SLM stack. */
@Testcontainers(disabledWithoutDocker = true)
class MqttChangeListenerTest {

    private static final String USER = "resource-management";
    private static final String PASSWORD = "test-password";

    @Container
    private static final GenericContainer<?> BROKER = new GenericContainer<>("eclipse-mosquitto:2.0.23")
            .withExposedPorts(1883)
            .withCommand("sh", "-c", "mosquitto_passwd -b -c /mosquitto/config/passwd " + USER + " " + PASSWORD
                    + " && printf 'listener 1883\\nallow_anonymous false\\npassword_file /mosquitto/config/passwd\\n'"
                    + " > /mosquitto/config/test.conf"
                    // mosquitto reads the password file after dropping root: it must belong to its user
                    + " && chown mosquitto:mosquitto /mosquitto/config/passwd && chmod 0700 /mosquitto/config/passwd"
                    + " && exec mosquitto -c /mosquitto/config/test.conf")
            .waitingFor(Wait.forListeningPort());

    private static final Submodel SERVED = new DefaultSubmodel.Builder().id("urn:test:sm:aid").idShort("served").build();

    private final AasEndpoint endpoint = AasEndpoint.builder("/api").apiVersion(ApiVersion.V3_0)
            .submodels(new SubmodelProvider() {
                @Override
                public boolean handles(String submodelId) {
                    return submodelId.startsWith("urn:test:sm:");
                }

                @Override
                public Optional<Submodel> getSubmodel(String submodelId, RequestContext ctx) {
                    return SERVED.getId().equals(submodelId) ? Optional.of(SERVED) : Optional.empty();
                }
            })
            .build();

    private MqttChangeListener listener;
    private MqttClient subscriber;

    private static String brokerUri() {
        return "tcp://" + BROKER.getHost() + ":" + BROKER.getMappedPort(1883);
    }

    private MqttEventsSettings settings(String password) {
        return new MqttEventsSettings(brokerUri(), "publisher-test", USER, password, "resource-management", 1, 100);
    }

    private BlockingQueue<String> subscribe() throws MqttException {
        var received = new LinkedBlockingQueue<String>();
        subscriber = new MqttClient(brokerUri(), "subscriber-test", new MemoryPersistence());
        var options = new MqttConnectOptions();
        options.setUserName(USER);
        options.setPassword(PASSWORD.toCharArray());
        subscriber.connect(options);
        subscriber.subscribe("sm-repository/+/submodels/+", 1,
                (topic, message) -> received.add(topic + " " + new String(message.getPayload(), StandardCharsets.UTF_8)));
        return received;
    }

    private AasChangeEvent event(Type type, String submodelId, Submodel submodel) {
        return AasChangeEvent.builder(type, endpoint, RequestContext.of(ApiVersion.V3_0))
                .submodelId(submodelId).submodel(submodel).build();
    }

    private static Submodel parse(String json) throws Exception {
        return AasJson.mapper().readValue(json, Submodel.class);
    }

    @AfterEach
    void close() throws MqttException {
        if (listener != null) {
            listener.close();
        }
        if (subscriber != null && subscriber.isConnected()) {
            subscriber.disconnect();
            subscriber.close();
        }
    }

    @Test
    void publishesSubmodelChangesInTheBasyxFormat() throws Exception {
        var received = subscribe();
        listener = new MqttChangeListener(settings(PASSWORD)).start();
        var given = new DefaultSubmodel.Builder().id("urn:test:sm:given").idShort("given").build();

        listener.onChange(event(Type.SUBMODEL_CREATED, "urn:test:sm:given", given));
        listener.onChange(event(Type.SUBMODEL_UPDATED, "urn:test:sm:aid", null));
        listener.onChange(event(Type.SUBMODEL_DELETED, "urn:test:sm:gone", null));
        listener.onChange(AasChangeEvent.builder(Type.SHELL_CREATED, endpoint, RequestContext.of(ApiVersion.V3_0))
                .shellId("urn:test:aas:1").build());

        var created = received.poll(20, TimeUnit.SECONDS);
        var updated = received.poll(10, TimeUnit.SECONDS);
        var deleted = received.poll(10, TimeUnit.SECONDS);
        assertThat(created).startsWith("sm-repository/resource-management/submodels/created ");
        assertThat(parse(created.substring(created.indexOf(' ') + 1)).getIdShort()).isEqualTo("given");
        assertThat(updated).startsWith("sm-repository/resource-management/submodels/updated ");
        assertThat(parse(updated.substring(updated.indexOf(' ') + 1)).getIdShort()).isEqualTo("served");
        assertThat(deleted).startsWith("sm-repository/resource-management/submodels/deleted ");
        assertThat(parse(deleted.substring(deleted.indexOf(' ') + 1)).getId()).isEqualTo("urn:test:sm:gone");
        assertThat(received.poll(1, TimeUnit.SECONDS)).as("shell events are not published").isNull();
        assertThat(listener.publishedEvents()).isEqualTo(3);
    }

    @Test
    void keepsEventsWhileTheBrokerRejectsTheCredentials() throws Exception {
        var received = subscribe();
        listener = new MqttChangeListener(settings("wrong")).start();

        listener.onChange(event(Type.SUBMODEL_CREATED, "urn:test:sm:aid", SERVED));

        assertThat(received.poll(3, TimeUnit.SECONDS)).isNull();
        assertThat(listener.publishedEvents()).isZero();
    }
}
