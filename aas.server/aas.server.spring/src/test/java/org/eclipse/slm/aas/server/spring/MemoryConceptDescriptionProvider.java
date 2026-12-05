package org.eclipse.slm.aas.server.spring;

import org.eclipse.digitaltwin.aas4j.v3.model.ConceptDescription;
import org.eclipse.slm.aas.core.paging.Page;
import org.eclipse.slm.aas.core.paging.PageRequest;
import org.eclipse.slm.aas.server.core.provider.ConceptDescriptionFilter;
import org.eclipse.slm.aas.server.core.provider.PutResult;
import org.eclipse.slm.aas.server.core.provider.RequestContext;
import org.eclipse.slm.aas.server.core.provider.WritableConceptDescriptionProvider;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentSkipListMap;

/** A concept description repository in memory, for the HTTP tests of the writes; handles every id. */
public class MemoryConceptDescriptionProvider implements WritableConceptDescriptionProvider {

    private final Map<String, ConceptDescription> conceptDescriptions = new ConcurrentSkipListMap<>();

    @Override
    public boolean handles(String conceptDescriptionId) {
        return true;
    }

    @Override
    public Optional<ConceptDescription> getConceptDescription(String conceptDescriptionId, RequestContext ctx) {
        return Optional.ofNullable(conceptDescriptions.get(conceptDescriptionId));
    }

    @Override
    public Page<ConceptDescription> listConceptDescriptions(ConceptDescriptionFilter filter, PageRequest page,
                                                            RequestContext ctx) {
        return new Page<>(List.copyOf(conceptDescriptions.values()), Optional.empty());
    }

    @Override
    public PutResult putConceptDescription(String conceptDescriptionId, ConceptDescription conceptDescription,
                                           RequestContext ctx) {
        return conceptDescriptions.put(conceptDescriptionId, conceptDescription) == null ? PutResult.CREATED
                : PutResult.REPLACED;
    }

    @Override
    public boolean deleteConceptDescription(String conceptDescriptionId, RequestContext ctx) {
        return conceptDescriptions.remove(conceptDescriptionId) != null;
    }
}
