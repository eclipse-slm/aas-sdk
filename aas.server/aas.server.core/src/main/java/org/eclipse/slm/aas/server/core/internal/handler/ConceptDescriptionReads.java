package org.eclipse.slm.aas.server.core.internal.handler;

import org.eclipse.digitaltwin.aas4j.v3.model.ConceptDescription;
import org.eclipse.slm.aas.core.version.ApiVersion;
import org.eclipse.slm.aas.server.core.error.NotFoundException;
import org.eclipse.slm.aas.server.core.http.AasResponse;
import org.eclipse.slm.aas.server.core.internal.json.AasServerJson;
import org.eclipse.slm.aas.server.core.internal.routing.ConceptDescriptionLister;
import org.eclipse.slm.aas.server.core.internal.routing.ConceptDescriptionResolver;
import org.eclipse.slm.aas.server.core.internal.routing.ModifierRules;
import org.eclipse.slm.aas.server.core.internal.routing.Route;
import org.eclipse.slm.aas.server.core.provider.RequestContext;

import java.util.List;
import java.util.Map;

/**
 * The GETs of the Concept Description Repository: {@code /concept-descriptions} ({@code idShort}, {@code isCaseOf},
 * {@code dataSpecificationRef}, paging; V3.2 {@code createdFrom}/{@code updatedFrom} answer 501) and
 * {@code /concept-descriptions/{cdId}}.
 *
 * <p><b>Internal:</b> used by the server core; not part of the public API and may change without notice.
 */
public final class ConceptDescriptionReads {

    private final ApiVersion apiVersion;
    private final ConceptDescriptionResolver resolver;
    private final ConceptDescriptionLister lister;
    private final AasServerJson json = AasServerJson.shared();

    public ConceptDescriptionReads(ApiVersion apiVersion, ConceptDescriptionResolver resolver,
                                   ConceptDescriptionLister lister) {
        this.apiVersion = apiVersion;
        this.resolver = resolver;
        this.lister = lister;
    }

    public AasResponse read(Route route, Map<String, List<String>> query, RequestContext ctx) {
        ModifierRules.parse(route, query, "GET");
        return switch (route.kind()) {
            case CONCEPT_DESCRIPTIONS -> {
                QueryFilters.rejectChangeTracking(apiVersion, query);
                var page = lister.list(QueryFilters.conceptDescriptionFilter(query), SubmodelReads.pageRequest(query),
                        ctx);
                yield AasResponse.json(200, json.writePage(page.items(), page.nextCursor(), ConceptDescription.class));
            }
            case CONCEPT_DESCRIPTION -> {
                var id = route.conceptDescriptionId();
                var conceptDescription = resolver.conceptDescription(id, ctx).orElseThrow(() ->
                        new NotFoundException("Concept description '" + id + "' not found"));
                yield AasResponse.json(200, json.write(conceptDescription, ConceptDescription.class));
            }
            default -> throw new IllegalStateException("Not a concept description read route: " + route);
        };
    }
}
