package org.eclipse.slm.aas.server.core.internal.routing;

import org.eclipse.digitaltwin.aas4j.v3.model.Submodel;
import org.eclipse.slm.aas.core.paging.Page;
import org.eclipse.slm.aas.core.paging.PageRequest;
import org.eclipse.slm.aas.server.core.endpoint.ListErrorPolicy;
import org.eclipse.slm.aas.server.core.error.BadRequestException;
import org.eclipse.slm.aas.server.core.provider.FilterParameter;
import org.eclipse.slm.aas.server.core.provider.RequestContext;
import org.eclipse.slm.aas.server.core.provider.SubmodelFilter;
import org.eclipse.slm.aas.server.core.provider.SubmodelProvider;

import java.util.List;
import java.util.function.Predicate;

/**
 * Builds one page of {@code GET /submodels} from all submodel providers, see {@link MergedLister}. Filters a
 * provider does not declare in {@link SubmodelProvider#supportedFilters()} are applied here.
 *
 * <p><b>Internal:</b> used by the server core; not part of the public API and may change without notice.
 */
public final class SubmodelLister {

    private final MergedLister<SubmodelProvider, Submodel> lister;

    public SubmodelLister(List<SubmodelProvider> providers, ListErrorPolicy errorPolicy) {
        this.lister = new MergedLister<>(CompositeCursor.SUBMODELS, "submodel",
                providers, errorPolicy, Submodel::getId, Submodel::getIdShort);
    }

    /**
     * @param filter  the filters of the request
     * @param request {@code limit} ({@code null}: everything) and the composite cursor of a previous page
     * @param ctx     the request context
     * @throws BadRequestException if the cursor is invalid or does not belong to this list of providers, or a
     *                             provider rejects its inner cursor
     */
    public Page<Submodel> list(SubmodelFilter filter, PageRequest request, RequestContext ctx) {
        return lister.list(request, (provider, page) -> provider.listSubmodels(filter, page, ctx),
                provider -> sdkFilter(provider, filter));
    }

    private static Predicate<Submodel> sdkFilter(SubmodelProvider provider, SubmodelFilter filter) {
        if (filter.isEmpty()) {
            return s -> true;
        }
        var supported = provider.supportedFilters();
        // the filters the provider applies itself are dropped, the SDK applies the others
        var remaining = filter.withSemanticId(supported.contains(FilterParameter.SEMANTIC_ID) ? null : filter.semanticId())
                .withIdShort(supported.contains(FilterParameter.ID_SHORT) ? null : filter.idShort());
        return remaining::matches;
    }
}
