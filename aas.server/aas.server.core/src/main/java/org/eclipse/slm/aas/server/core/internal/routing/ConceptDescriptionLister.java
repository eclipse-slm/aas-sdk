package org.eclipse.slm.aas.server.core.internal.routing;

import org.eclipse.digitaltwin.aas4j.v3.model.ConceptDescription;
import org.eclipse.slm.aas.core.paging.Page;
import org.eclipse.slm.aas.core.paging.PageRequest;
import org.eclipse.slm.aas.server.core.endpoint.ListErrorPolicy;
import org.eclipse.slm.aas.server.core.error.BadRequestException;
import org.eclipse.slm.aas.server.core.provider.ConceptDescriptionFilter;
import org.eclipse.slm.aas.server.core.provider.ConceptDescriptionProvider;
import org.eclipse.slm.aas.server.core.provider.FilterParameter;
import org.eclipse.slm.aas.server.core.provider.RequestContext;

import java.util.List;
import java.util.function.Predicate;

/**
 * Builds one page of {@code GET /concept-descriptions} from all concept description providers, see
 * {@link MergedLister}. Filters a provider does not declare in {@link ConceptDescriptionProvider#supportedFilters()}
 * are applied here.
 *
 * <p><b>Internal:</b> used by the server core; not part of the public API and may change without notice.
 */
public final class ConceptDescriptionLister {

    private final MergedLister<ConceptDescriptionProvider, ConceptDescription> lister;

    public ConceptDescriptionLister(List<ConceptDescriptionProvider> providers, ListErrorPolicy errorPolicy) {
        this.lister = new MergedLister<>(CompositeCursor.CONCEPT_DESCRIPTIONS, "concept description",
                providers, errorPolicy, ConceptDescription::getId, ConceptDescription::getIdShort);
    }

    /**
     * @throws BadRequestException if the cursor is invalid or does not belong to this list of providers, or a
     *                             provider rejects its inner cursor
     */
    public Page<ConceptDescription> list(ConceptDescriptionFilter filter, PageRequest request, RequestContext ctx) {
        return lister.list(request, (provider, page) -> provider.listConceptDescriptions(filter, page, ctx),
                provider -> sdkFilter(provider, filter));
    }

    private static Predicate<ConceptDescription> sdkFilter(ConceptDescriptionProvider provider,
                                                           ConceptDescriptionFilter filter) {
        if (filter.isEmpty()) {
            return c -> true;
        }
        var supported = provider.supportedFilters();
        var remaining = filter.withIdShort(supported.contains(FilterParameter.ID_SHORT) ? null : filter.idShort())
                .withIsCaseOf(supported.contains(FilterParameter.IS_CASE_OF) ? null : filter.isCaseOf())
                .withDataSpecificationRef(supported.contains(FilterParameter.DATA_SPECIFICATION_REF) ? null
                        : filter.dataSpecificationRef());
        return remaining::matches;
    }
}
