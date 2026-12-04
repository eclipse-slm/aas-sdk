package org.eclipse.slm.aas.server.core.provider;

import org.eclipse.digitaltwin.aas4j.v3.model.Submodel;
import org.eclipse.digitaltwin.aas4j.v3.model.SubmodelElement;
import org.eclipse.slm.aas.core.paging.Page;
import org.eclipse.slm.aas.core.paging.PageRequest;

import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * Supplies the submodels of one submodel type, for example "DeviceInfo of any resource": the provider derives the
 * entity from the requested id and generates the submodel. Registered on an {@code AasEndpoint}; the first provider
 * whose {@link #handles(String)} returns {@code true} answers a request for an id.
 *
 * <p>Implementations must be thread-safe. They return AAS4J model objects and may cache them: the SDK never
 * modifies what a provider returns. Not found is {@code Optional.empty()}; domain errors are
 * {@code AasServerException}s (for example {@code ForbiddenException}); any other exception becomes a 500.
 *
 * <p>Cursors of {@link #listSubmodels list requests} are bound to the provider's class name, so provider classes
 * must have stable names across replicas (no JDK dynamic proxies with generated names).
 *
 * <p>For the common case "id prefix + entity key" extend {@link TypedSubmodelProvider}.
 */
public interface SubmodelProvider {

    /**
     * Whether this provider is responsible for the submodel id. Must be cheap and must not throw: the SDK asks the
     * providers in registration order and the first one that answers {@code true} serves the request.
     */
    boolean handles(String submodelId);

    /**
     * The submodel with this id, or empty if it does not exist (answered with 404). Only called if
     * {@link #handles(String)} returned {@code true}.
     */
    Optional<Submodel> getSubmodel(String submodelId, RequestContext ctx);

    /**
     * Submodel ids this provider contributes to a shell; the SDK adds them as submodel references (for
     * {@code GET /shells/{id}}, {@code /submodel-refs} and the superpath check).
     *
     * <p><b>Cost.</b> This is called for every shell of every list page ({@code /shells}, {@code /serialization})
     * and on every superpath request, by every submodel provider, with the id of any shell of the endpoint. It must
     * be fast (no remote call per invocation unless cached) and must return an empty list immediately for shell ids
     * it does not know. A failure fails single-resource reads ({@code GET /shells/{id}}, {@code /aas},
     * {@code /submodel-refs}, superpaths) whatever the {@code ListErrorPolicy}; only list endpoints apply that
     * policy.
     */
    default List<String> submodelIdsOf(String shellId, RequestContext ctx) {
        return List.of();
    }

    /**
     * The submodels this provider lists in {@code GET /submodels}. Listable sources override this; otherwise the
     * submodels are reachable by id (and, from phase 3, through their shell).
     *
     * <p><b>Paging.</b> A provider without native paging ignores {@code page} and returns all its submodels without a
     * cursor; the SDK then sorts them by id and pages them itself. A provider with native paging returns at most
     * {@code page.limit()} submodels and the cursor of its next page; the SDK passes that cursor back unchanged and
     * never pages such a page again. {@code page.limit()} is {@code null} when the client asked for everything.
     *
     * <p><b>Unpaged requests.</b> A request without limit ({@code page.limit() == null}) means "everything", but a
     * provider is free to answer it with a page of its own default size and a cursor, for example to bound its
     * memory. The SDK follows such cursors wherever it needs everything ({@code GET /serialization} without ids);
     * for {@code GET /submodels} without {@code limit} it returns the provider's page with the composite cursor, as
     * the specification allows a server to page. A provider that returns a cursor must make progress: it must not
     * return the same cursor again. A provider that does not return a cursor is complete, whatever the limit.
     *
     * <p><b>Cursors.</b> A cursor from the provider's own page is passed back unchanged and unparsed by the SDK. A
     * provider that finds a cursor invalid (for example because it expired) throws {@code BadRequestException}; an
     * {@code IllegalArgumentException} from parsing it is also answered with 400.
     *
     * <p><b>Ids.</b> Every submodel needs an id; submodels without one are left out of lists (and logged).
     *
     * <p><b>Filters.</b> {@code filter} carries all filters of the request; the SDK applies those that are not in
     * {@link #supportedFilters()} to the returned submodels.
     */
    default Page<Submodel> listSubmodels(SubmodelFilter filter, PageRequest page, RequestContext ctx) {
        return Page.empty();
    }

    /**
     * The element at {@code path}, or empty if the submodel or the element does not exist. Optional optimisation:
     * by default the SDK derives the element from {@link #getSubmodel(String, RequestContext)}.
     */
    default Optional<SubmodelElement> getSubmodelElement(String submodelId, IdShortPath path, RequestContext ctx) {
        return getSubmodel(submodelId, ctx).flatMap(path::find);
    }

    /** The filters {@link #listSubmodels} applies itself; the SDK applies the others. Default: none. */
    default Set<FilterParameter> supportedFilters() {
        return Set.of();
    }
}
