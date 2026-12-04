package org.eclipse.slm.aas.server.core.provider;

import org.eclipse.digitaltwin.aas4j.v3.model.ConceptDescription;
import org.eclipse.slm.aas.core.paging.Page;
import org.eclipse.slm.aas.core.paging.PageRequest;

import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * Supplies concept descriptions, for example those of the semantic ids an application's submodels use. Registered
 * on an {@code AasEndpoint}; the first provider whose {@link #handles(String)} returns {@code true} answers a request
 * for an id. The same rules as for {@link SubmodelProvider} apply: thread-safe, never modified by the SDK, not found
 * is {@code Optional.empty()}, domain errors are {@code AasServerException}s, cursors are bound to the class name.
 */
public interface ConceptDescriptionProvider {

    /** Whether this provider is responsible for the id. Must be cheap and must not throw. */
    boolean handles(String conceptDescriptionId);

    /** The concept description, or empty if it does not exist (404). Only called if {@link #handles} is true. */
    Optional<ConceptDescription> getConceptDescription(String conceptDescriptionId, RequestContext ctx);

    /**
     * The concept descriptions this provider lists in {@code GET /concept-descriptions} and in {@code /serialization};
     * paging, cursors and filters as for
     * {@link SubmodelProvider#listSubmodels(SubmodelFilter, PageRequest, RequestContext)}. Default: none.
     */
    default Page<ConceptDescription> listConceptDescriptions(ConceptDescriptionFilter filter, PageRequest page,
                                                             RequestContext ctx) {
        return new Page<>(List.of(), Optional.empty());
    }

    /**
     * The filters {@link #listConceptDescriptions} applies itself ({@link FilterParameter#ID_SHORT},
     * {@link FilterParameter#IS_CASE_OF}, {@link FilterParameter#DATA_SPECIFICATION_REF}); the SDK applies the
     * others. Default: none.
     */
    default Set<FilterParameter> supportedFilters() {
        return Set.of();
    }
}
