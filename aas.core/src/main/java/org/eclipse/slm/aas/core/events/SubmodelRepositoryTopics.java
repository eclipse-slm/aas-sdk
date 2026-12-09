package org.eclipse.slm.aas.core.events;

import java.util.Objects;
import java.util.Optional;

/**
 * The MQTT topics of submodel lifecycle events in the format of the Eclipse BaSyx submodel repository
 * (2.0.0-milestone-17, {@code MqttSubmodelRepositoryTopicFactory}):
 * {@code sm-repository/<repositoryName>/submodels/{created|updated|deleted}}. The payload of all three is the
 * submodel as JSON (for {@code deleted} the submodel before the deletion); the submodel id is not part of the topic.
 *
 * <p>Shared by the publisher ({@code aas.server.mqtt}) and the subscriber ({@code aas.clients.events}), so that both
 * speak exactly what a BaSyx repository speaks.
 */
public final class SubmodelRepositoryTopics {

    public static final String ROOT = "sm-repository";
    private static final String SUBMODELS = "submodels";

    /** The lifecycle events. */
    public enum Type {
        CREATED, UPDATED, DELETED;

        /** The last topic level, e.g. {@code created}. */
        public String segment() {
            return name().toLowerCase(java.util.Locale.ROOT);
        }
    }

    /** A parsed topic. */
    public record Topic(String repositoryName, Type type) {
    }

    private SubmodelRepositoryTopics() {
    }

    /**
     * The topic of the event.
     *
     * @throws IllegalArgumentException if the repository name is empty or contains {@code /}, {@code +} or {@code #}
     */
    public static String topic(String repositoryName, Type type) {
        Objects.requireNonNull(type, "type");
        return ROOT + "/" + checkRepositoryName(repositoryName) + "/" + SUBMODELS + "/" + type.segment();
    }

    /** The filter for all submodel lifecycle events of all repositories: {@code sm-repository/+/submodels/+}. */
    public static String allRepositoriesFilter() {
        return ROOT + "/+/" + SUBMODELS + "/+";
    }

    /** The topic as lifecycle event, empty for every other topic (e.g. submodel element events). */
    public static Optional<Topic> parse(String topic) {
        if (topic == null) {
            return Optional.empty();
        }
        var levels = topic.split("/", -1);
        if (levels.length != 4 || !ROOT.equals(levels[0]) || levels[1].isEmpty() || !SUBMODELS.equals(levels[2])) {
            return Optional.empty();
        }
        for (var type : Type.values()) {
            if (type.segment().equals(levels[3])) {
                return Optional.of(new Topic(levels[1], type));
            }
        }
        return Optional.empty();
    }

    /** @throws IllegalArgumentException if the name cannot be a topic level of its own */
    public static String checkRepositoryName(String repositoryName) {
        if (repositoryName == null || repositoryName.isEmpty() || repositoryName.contains("/")
                || repositoryName.contains("+") || repositoryName.contains("#")) {
            throw new IllegalArgumentException("Invalid repository name for an MQTT topic: '" + repositoryName + "'");
        }
        return repositoryName;
    }
}
