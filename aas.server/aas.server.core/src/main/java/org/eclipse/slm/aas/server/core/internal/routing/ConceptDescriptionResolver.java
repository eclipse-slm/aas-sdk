package org.eclipse.slm.aas.server.core.internal.routing;

import org.eclipse.digitaltwin.aas4j.v3.model.ConceptDescription;
import org.eclipse.slm.aas.server.core.provider.ConceptDescriptionProvider;
import org.eclipse.slm.aas.server.core.provider.RequestContext;

import java.util.List;
import java.util.Optional;

/**
 * Routes one concept description id to its provider: the first provider, in registration order, whose
 * {@link ConceptDescriptionProvider#handles(String)} returns {@code true}.
 *
 * <p><b>Internal:</b> used by the server core; not part of the public API and may change without notice.
 */
public final class ConceptDescriptionResolver {

    private final List<ConceptDescriptionProvider> providers;

    public ConceptDescriptionResolver(List<ConceptDescriptionProvider> providers) {
        this.providers = List.copyOf(providers);
    }

    /** The provider of a concept description id: the first that handles it. */
    public Optional<ConceptDescriptionProvider> providerFor(String conceptDescriptionId) {
        return providers.stream().filter(p -> p.handles(conceptDescriptionId)).findFirst();
    }

    /** The concept description, or empty if no provider handles the id or it does not have it. */
    public Optional<ConceptDescription> conceptDescription(String conceptDescriptionId, RequestContext ctx) {
        return providerFor(conceptDescriptionId).flatMap(p -> p.getConceptDescription(conceptDescriptionId, ctx));
    }
}
