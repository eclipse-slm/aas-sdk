package org.eclipse.slm.aas.clients.events;

import org.eclipse.digitaltwin.aas4j.v3.model.Submodel;
import org.eclipse.paho.client.mqttv3.IMqttDeliveryToken;
import org.eclipse.paho.client.mqttv3.MqttCallbackExtended;
import org.eclipse.paho.client.mqttv3.MqttClient;
import org.eclipse.paho.client.mqttv3.MqttConnectOptions;
import org.eclipse.paho.client.mqttv3.MqttException;
import org.eclipse.paho.client.mqttv3.MqttMessage;
import org.eclipse.paho.client.mqttv3.persist.MemoryPersistence;
import org.eclipse.slm.aas.core.events.SubmodelRepositoryTopics;
import org.eclipse.slm.aas.core.json.AasJson;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/**
 * Subscribes to the submodel lifecycle events of all repositories on a broker
 * ({@code sm-repository/+/submodels/+}, see {@link SubmodelRepositoryTopics}) and hands them to a
 * {@link Listener}.
 *
 * <p>The listener is called on one thread of its own, in the order the events arrive; it may block (e.g. read the
 * submodel over HTTP) without stalling the MQTT client. Events may be lost while the subscriber is not connected:
 * {@link Listener#onConnected(boolean)} is called after every (re)connection, so that the consumer can catch up with
 * a full synchronization.
 */
public final class SubmodelEventSubscriber implements AutoCloseable {

    private static final Logger LOG = LoggerFactory.getLogger(SubmodelEventSubscriber.class);
    private static final Duration MAX_RETRY_DELAY = Duration.ofSeconds(30);

    /** What the subscriber tells its consumer. */
    public interface Listener {
        /** An event; called on the subscriber's delivery thread. */
        void onEvent(SubmodelEvent event);

        /**
         * The subscriber is (again) connected and subscribed; called on the delivery thread before the events that
         * follow. {@code reconnect}: not the first connection, events may have been missed in between.
         */
        default void onConnected(boolean reconnect) {
        }
    }

    /**
     * Settings of the subscriber.
     *
     * @param serverUri the broker, e.g. {@code tcp://aas-broker:1884}
     * @param clientId  the MQTT client id, unique per broker
     * @param username  user name, {@code null} or blank: connect without credentials
     * @param password  password of the user
     * @param qos       quality of service of the subscription
     */
    public record Settings(String serverUri, String clientId, String username, String password, int qos) {
        public Settings {
            Objects.requireNonNull(serverUri, "serverUri");
            Objects.requireNonNull(clientId, "clientId");
            if (qos < 0 || qos > 2) {
                throw new IllegalArgumentException("qos must be 0, 1 or 2: " + qos);
            }
        }

        @Override
        public String toString() {
            return "Settings[serverUri=" + serverUri + ", clientId=" + clientId + ", username=" + username
                    + ", qos=" + qos + "]";
        }
    }

    private final Settings settings;
    private final Listener listener;
    private final ExecutorService delivery;
    private final Thread connector;
    private volatile boolean closed;
    private volatile boolean everConnected;
    private MqttClient client;

    public SubmodelEventSubscriber(Settings settings, Listener listener) {
        this.settings = Objects.requireNonNull(settings, "settings");
        this.listener = Objects.requireNonNull(listener, "listener");
        this.delivery = Executors.newSingleThreadExecutor(r -> Thread.ofPlatform().daemon().name("aas-events-delivery").unstarted(r));
        this.connector = Thread.ofPlatform().daemon().name("aas-events-connect").unstarted(this::connectUntilConnected);
    }

    /** Connects in the background (retrying until the broker accepts) and subscribes. */
    public synchronized SubmodelEventSubscriber start() {
        if (connector.getState() == Thread.State.NEW) {
            connector.start();
        }
        return this;
    }

    /** Whether the client is connected right now. */
    public boolean isConnected() {
        var c = client;
        return c != null && c.isConnected();
    }

    private void connectUntilConnected() {
        var delay = Duration.ofSeconds(1);
        while (!closed) {
            try {
                connect();
                return;
            } catch (MqttException e) {
                LOG.warn("Cannot connect to MQTT broker {} ({}), retrying in {} s", settings.serverUri(),
                        e.getMessage(), delay.toSeconds());
                try {
                    Thread.sleep(delay);
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    return;
                }
                delay = delay.multipliedBy(2).compareTo(MAX_RETRY_DELAY) > 0 ? MAX_RETRY_DELAY : delay.multipliedBy(2);
            }
        }
    }

    private synchronized void connect() throws MqttException {
        if (closed) {
            return;
        }
        if (client == null) {
            client = new MqttClient(settings.serverUri(), settings.clientId(), new MemoryPersistence());
            client.setCallback(new Callback());
        }
        var options = new MqttConnectOptions();
        options.setCleanSession(true);
        options.setAutomaticReconnect(true);
        options.setConnectionTimeout(10);
        if (settings.username() != null && !settings.username().isBlank()) {
            options.setUserName(settings.username());
            options.setPassword(settings.password() == null ? new char[0] : settings.password().toCharArray());
        }
        client.connect(options);
    }

    private final class Callback implements MqttCallbackExtended {
        @Override
        public void connectComplete(boolean reconnect, String serverUri) {
            try {
                client.subscribe(SubmodelRepositoryTopics.allRepositoriesFilter(), settings.qos());
            } catch (MqttException e) {
                LOG.warn("Cannot subscribe to {} on {}: {}", SubmodelRepositoryTopics.allRepositoriesFilter(),
                        serverUri, e.getMessage());
                return;
            }
            var again = everConnected;
            everConnected = true;
            LOG.info("Subscribed to submodel events on {}{}", serverUri, again ? " (reconnected)" : "");
            deliver(() -> listener.onConnected(again));
        }

        @Override
        public void connectionLost(Throwable cause) {
            LOG.warn("Lost the connection to MQTT broker {}: {}", settings.serverUri(), String.valueOf(cause));
        }

        @Override
        public void messageArrived(String topic, MqttMessage message) {
            var parsed = SubmodelRepositoryTopics.parse(topic);
            if (parsed.isEmpty()) {
                return;
            }
            var submodel = parse(message.getPayload());
            if (submodel.isEmpty() || submodel.get().getId() == null) {
                LOG.debug("Ignored event on {}: payload is no submodel with id", topic);
                return;
            }
            var event = new SubmodelEvent(parsed.get().type(), parsed.get().repositoryName(), submodel.get().getId(), submodel);
            deliver(() -> listener.onEvent(event));
        }

        @Override
        public void deliveryComplete(IMqttDeliveryToken token) {
        }
    }

    static Optional<Submodel> parse(byte[] payload) {
        try {
            return Optional.ofNullable(AasJson.mapper().readValue(new String(payload, StandardCharsets.UTF_8), Submodel.class));
        } catch (Exception e) {
            return Optional.empty();
        }
    }

    private void deliver(Runnable call) {
        if (closed) {
            return;
        }
        delivery.execute(() -> {
            try {
                call.run();
            } catch (Exception e) {
                LOG.warn("The submodel event listener failed: {}", e.toString(), e);
            }
        });
    }

    /** Disconnects and stops the delivery thread. Idempotent. */
    @Override
    public synchronized void close() {
        if (closed) {
            return;
        }
        closed = true;
        connector.interrupt();
        if (client != null) {
            try {
                if (client.isConnected()) {
                    client.disconnect(1000);
                }
                client.close();
            } catch (MqttException e) {
                LOG.debug("Closing the MQTT client failed: {}", e.toString());
            }
        }
        delivery.shutdown();
        try {
            delivery.awaitTermination(5, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
