package org.eclipse.slm.aas.clients.events;

import org.eclipse.digitaltwin.aas4j.v3.model.Submodel;
import org.eclipse.slm.aas.core.events.SubmodelRepositoryTopics;

import java.util.Optional;

/**
 * A submodel lifecycle event received by {@link SubmodelEventSubscriber}.
 *
 * <p>The payload comes from whoever can publish to the broker: use it to decide whether the event is of interest
 * (e.g. by its semantic id), but read the submodel itself from where its descriptor points before trusting it.
 *
 * @param type           created, updated or deleted
 * @param repositoryName the repository level of the topic, e.g. {@code sm-repo} or {@code resource-management}
 * @param submodelId     the id of the submodel from the payload
 * @param submodel       the submodel of the payload, empty if the payload is no submodel (then the event is not
 *                       delivered at all, as there is no id)
 */
public record SubmodelEvent(SubmodelRepositoryTopics.Type type, String repositoryName, String submodelId,
                            Optional<Submodel> submodel) {

    /** The first key of the payload's semantic id, if any. */
    public Optional<String> semanticId() {
        return submodel.map(Submodel::getSemanticId)
                .filter(r -> r.getKeys() != null && !r.getKeys().isEmpty())
                .map(r -> r.getKeys().get(0).getValue());
    }
}
