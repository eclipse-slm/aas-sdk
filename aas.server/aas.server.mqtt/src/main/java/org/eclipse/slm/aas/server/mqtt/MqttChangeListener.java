package org.eclipse.slm.aas.server.mqtt;

import org.eclipse.digitaltwin.aas4j.v3.model.Submodel;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultSubmodel;
import org.eclipse.paho.client.mqttv3.MqttClient;
import org.eclipse.paho.client.mqttv3.MqttConnectOptions;
import org.eclipse.paho.client.mqttv3.MqttException;
import org.eclipse.paho.client.mqttv3.MqttMessage;
import org.eclipse.paho.client.mqttv3.persist.MemoryPersistence;
import org.eclipse.slm.aas.core.events.SubmodelRepositoryTopics;
import org.eclipse.slm.aas.core.json.AasJson;
import org.eclipse.slm.aas.server.core.endpoint.AasChangeEvent;
import org.eclipse.slm.aas.server.core.endpoint.AasChangeListener;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Publishes the submodel changes of AAS server endpoints ({@code SUBMODEL_CREATED}, {@code _UPDATED},
 * {@code _DELETED}) as MQTT events in the format of the Eclipse BaSyx submodel repository
 * ({@link SubmodelRepositoryTopics}): topic {@code sm-repository/<repositoryName>/submodels/<type>}, payload the
 * submodel as JSON. Other changes are ignored.
 *
 * <p><b>Payload.</b> The submodel of {@link AasChangeEvent#submodel()} if set; otherwise, for created and updated,
 * the submodel as the endpoint's provider serves it (read on the publishing thread with the event's context);
 * otherwise (deleted, or not readable) a submodel with only the id.
 *
 * <p><b>Never blocks a request.</b> {@link #onChange} only puts the event into a bounded queue; one thread connects,
 * reads the payload and publishes. If the queue is full the event is dropped and logged ({@link #droppedEvents()}).
 * While the broker cannot be reached the thread retries with a growing delay and keeps the queued events.
 */
public final class MqttChangeListener implements AasChangeListener, AutoCloseable {

    private static final Logger LOG = LoggerFactory.getLogger(MqttChangeListener.class);
    private static final Duration MAX_RETRY_DELAY = Duration.ofSeconds(30);

    private final MqttEventsSettings settings;
    private final BlockingQueue<AasChangeEvent> queue;
    private final AtomicLong dropped = new AtomicLong();
    private final AtomicLong published = new AtomicLong();
    private final Thread worker;
    private volatile boolean closed;
    private MqttClient client;

    public MqttChangeListener(MqttEventsSettings settings) {
        this.settings = Objects.requireNonNull(settings, "settings");
        this.queue = new ArrayBlockingQueue<>(settings.queueCapacity());
        this.worker = Thread.ofPlatform().daemon().name("aas-mqtt-events").unstarted(this::run);
    }

    /** Starts the publishing thread; events queued before are published then. */
    public synchronized MqttChangeListener start() {
        if (worker.getState() == Thread.State.NEW) {
            worker.start();
        }
        return this;
    }

    @Override
    public void onChange(AasChangeEvent event) {
        if (closed || !event.type().isSubmodelChange()) {
            return;
        }
        if (!queue.offer(event)) {
            var n = dropped.incrementAndGet();
            LOG.warn("MQTT event queue full ({} events), dropped {} (dropped so far: {})",
                    settings.queueCapacity(), event, n);
        }
    }

    /** The number of events dropped because the queue was full. */
    public long droppedEvents() {
        return dropped.get();
    }

    /** The number of events published. */
    public long publishedEvents() {
        return published.get();
    }

    /** The number of events waiting to be published. */
    public int pendingEvents() {
        return queue.size();
    }

    private void run() {
        AasChangeEvent pending = null;
        var delay = Duration.ofSeconds(1);
        while (!closed) {
            try {
                if (pending == null) {
                    pending = queue.poll(1, TimeUnit.SECONDS);
                    if (pending == null) {
                        continue;
                    }
                }
                ensureConnected();
                publish(pending);
                published.incrementAndGet();
                pending = null;
                delay = Duration.ofSeconds(1);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            } catch (MqttException e) {
                LOG.warn("Cannot publish to MQTT broker {} ({}), retrying in {} s", settings.serverUri(),
                        e.getMessage(), delay.toSeconds());
                disconnectQuietly();
                sleep(delay);
                delay = delay.multipliedBy(2).compareTo(MAX_RETRY_DELAY) > 0 ? MAX_RETRY_DELAY : delay.multipliedBy(2);
            } catch (RuntimeException e) {
                LOG.warn("Dropped MQTT event {}: {}", pending, e.toString(), e);
                dropped.incrementAndGet();
                pending = null;
            }
        }
    }

    private void ensureConnected() throws MqttException {
        if (client != null && client.isConnected()) {
            return;
        }
        if (client == null) {
            client = new MqttClient(settings.serverUri(), settings.clientId(), new MemoryPersistence());
        }
        var options = new MqttConnectOptions();
        options.setCleanSession(true);
        options.setAutomaticReconnect(false);
        options.setConnectionTimeout(10);
        if (settings.username() != null && !settings.username().isBlank()) {
            options.setUserName(settings.username());
            options.setPassword(settings.password() == null ? new char[0] : settings.password().toCharArray());
        }
        client.connect(options);
        LOG.info("Connected to MQTT broker {} as {}", settings.serverUri(), settings.clientId());
    }

    private void publish(AasChangeEvent event) throws MqttException {
        var type = switch (event.type()) {
            case SUBMODEL_CREATED -> SubmodelRepositoryTopics.Type.CREATED;
            case SUBMODEL_UPDATED -> SubmodelRepositoryTopics.Type.UPDATED;
            case SUBMODEL_DELETED -> SubmodelRepositoryTopics.Type.DELETED;
            default -> throw new IllegalStateException("Not a submodel change: " + event.type());
        };
        var topic = SubmodelRepositoryTopics.topic(settings.repositoryName(), type);
        var message = new MqttMessage(payload(event).getBytes(StandardCharsets.UTF_8));
        message.setQos(settings.qos());
        client.publish(topic, message);
    }

    private static String payload(AasChangeEvent event) {
        var submodelId = event.submodelId().orElseThrow();
        var submodel = event.submodel()
                .or(() -> event.type() == AasChangeEvent.Type.SUBMODEL_DELETED ? Optional.empty() : read(event, submodelId))
                .orElseGet(() -> new DefaultSubmodel.Builder().id(submodelId).build());
        try {
            return AasJson.mapper().writerFor(Submodel.class).writeValueAsString(submodel);
        } catch (Exception e) {
            throw new IllegalStateException("Cannot serialize submodel " + submodelId, e);
        }
    }

    private static Optional<Submodel> read(AasChangeEvent event, String submodelId) {
        for (var provider : event.endpoint().submodelProviders()) {
            if (provider.handles(submodelId)) {
                try {
                    return provider.getSubmodel(submodelId, event.context());
                } catch (Exception e) {
                    LOG.debug("Cannot read submodel {} for its MQTT event: {}", submodelId, e.toString());
                    return Optional.empty();
                }
            }
        }
        return Optional.empty();
    }

    private void disconnectQuietly() {
        if (client == null) {
            return;
        }
        try {
            if (client.isConnected()) {
                client.disconnect(1000);
            }
        } catch (MqttException e) {
            LOG.debug("Disconnect failed: {}", e.toString());
        }
    }

    private void sleep(Duration delay) {
        try {
            Thread.sleep(delay);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    /** Stops the thread; events still queued are not published. Idempotent. */
    @Override
    public synchronized void close() {
        if (closed) {
            return;
        }
        closed = true;
        worker.interrupt();
        try {
            worker.join(5000);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        disconnectQuietly();
        if (client != null) {
            try {
                client.close();
            } catch (MqttException e) {
                LOG.debug("Close failed: {}", e.toString());
            }
        }
        if (!queue.isEmpty()) {
            LOG.info("{} MQTT events were not published before shutdown", queue.size());
        }
    }

    @Override
    public String toString() {
        return "MqttChangeListener[" + settings.serverUri() + ", repository=" + settings.repositoryName() + "]";
    }
}
