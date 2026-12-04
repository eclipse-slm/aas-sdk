package org.eclipse.slm.aas.server.core.provider;

import org.eclipse.digitaltwin.aas4j.v3.model.AssetAdministrationShell;
import org.eclipse.slm.aas.core.paging.Page;
import org.eclipse.slm.aas.core.paging.PageRequest;

import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * Supplies the Asset Administration Shells of one kind of entity, for example "the shell of any resource": the
 * provider derives the entity from the requested id and generates the shell. Registered on an {@code AasEndpoint};
 * the first provider whose {@link #handles(String)} returns {@code true} answers a request for an id.
 *
 * <p>The submodel references of a shell are those of {@link #getShell} plus the ids that the endpoint's submodel
 * providers contribute through {@link SubmodelProvider#submodelIdsOf(String, RequestContext)}; a shell provider
 * therefore only lists the references it knows itself. Mind the cost: the SDK calls {@code submodelIdsOf} of every
 * submodel provider for every shell it lists and on every superpath request, so those methods must be fast and
 * return quickly for shells they do not know.
 *
 * <p>Implementations must be thread-safe. They return AAS4J model objects and may cache them: the SDK never
 * modifies what a provider returns. Not found is {@code Optional.empty()}; domain errors are
 * {@code AasServerException}s (for example {@code ForbiddenException}); any other exception becomes a 500.
 * Cursors of {@link #listShells list requests} are bound to the provider's class name, as for
 * {@link SubmodelProvider}.
 *
 * <p>For the common case "id prefix + entity key" extend {@link TypedShellProvider}.
 */
public interface ShellProvider {

    /**
     * Whether this provider is responsible for the shell id. Must be cheap and must not throw: the SDK asks the
     * providers in registration order and the first one that answers {@code true} serves the request.
     */
    boolean handles(String shellId);

    /**
     * The shell with this id, or empty if it does not exist (answered with 404). Only called if
     * {@link #handles(String)} returned {@code true}.
     */
    Optional<AssetAdministrationShell> getShell(String shellId, RequestContext ctx);

    /**
     * The shells this provider lists in {@code GET /shells}. Listable sources override this; otherwise the shells
     * are reachable by id only. Paging, cursors and filters work exactly as for
     * {@link SubmodelProvider#listSubmodels(SubmodelFilter, PageRequest, RequestContext)}: without native paging return
     * everything without a cursor (the SDK sorts by id and pages); with native paging return at most
     * {@code page.limit()} shells and your own cursor. Shells without id are left out of lists (and logged).
     */
    default Page<AssetAdministrationShell> listShells(ShellFilter filter, PageRequest page, RequestContext ctx) {
        return Page.empty();
    }

    /**
     * The filters {@link #listShells} applies itself ({@link FilterParameter#ASSET_IDS},
     * {@link FilterParameter#ID_SHORT}); the SDK applies the others. Default: none.
     */
    default Set<FilterParameter> supportedFilters() {
        return Set.of();
    }
}
