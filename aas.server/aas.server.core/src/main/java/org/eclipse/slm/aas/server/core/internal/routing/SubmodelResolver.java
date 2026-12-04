package org.eclipse.slm.aas.server.core.internal.routing;

import org.eclipse.digitaltwin.aas4j.v3.model.Submodel;
import org.eclipse.digitaltwin.aas4j.v3.model.SubmodelElement;
import org.eclipse.slm.aas.server.core.provider.IdShortPath;
import org.eclipse.slm.aas.server.core.provider.RequestContext;
import org.eclipse.slm.aas.server.core.provider.SubmodelProvider;

import java.util.List;
import java.util.Optional;

/**
 * Routes one submodel id to its provider: the first provider, in registration order, whose
 * {@link SubmodelProvider#handles(String)} returns {@code true}.
 *
 * <p><b>Internal:</b> used by the server core; not part of the public API and may change without notice.
 */
public final class SubmodelResolver {

    private final List<SubmodelProvider> providers;

    public SubmodelResolver(List<SubmodelProvider> providers) {
        this.providers = List.copyOf(providers);
    }

    /** The responsible provider, if any. */
    public Optional<SubmodelProvider> providerFor(String submodelId) {
        return providers.stream().filter(p -> p.handles(submodelId)).findFirst();
    }

    /** The submodel, or empty if no provider handles the id or the provider does not have it. */
    public Optional<Submodel> submodel(String submodelId, RequestContext ctx) {
        return providerFor(submodelId).flatMap(p -> p.getSubmodel(submodelId, ctx));
    }

    /** The element, through {@link SubmodelProvider#getSubmodelElement}, or empty. */
    public Optional<SubmodelElement> element(String submodelId, IdShortPath path, RequestContext ctx) {
        return providerFor(submodelId).flatMap(p -> p.getSubmodelElement(submodelId, path, ctx));
    }
}
