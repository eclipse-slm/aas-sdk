package org.eclipse.slm.aas.server.core.provider;

import org.eclipse.digitaltwin.aas4j.v3.model.ConceptDescription;
import org.eclipse.slm.aas.server.core.error.NotFoundException;

/**
 * The write capability of a {@link ConceptDescriptionProvider}: {@code POST /concept-descriptions}, {@code PUT} and
 * {@code DELETE /concept-descriptions/{cdId}}. Without it these requests answer 501 for the provider's concept
 * descriptions. With it on every concept description provider of an endpoint, {@code /description} announces the
 * Concept Description Repository Full profile (SSP-001). The SDK has checked ids (400) and duplicates (409) before a
 * method is called.
 */
public interface WritableConceptDescriptionProvider extends ConceptDescriptionProvider {

    /**
     * {@code PUT /concept-descriptions/{cdId}}.
     *
     * @return {@link PutResult#CREATED} if it did not exist, otherwise {@link PutResult#REPLACED}
     * @throws NotFoundException if it does not exist and the provider does not create on {@code PUT}
     */
    PutResult putConceptDescription(String conceptDescriptionId, ConceptDescription conceptDescription,
                                    RequestContext ctx);

    /**
     * {@code DELETE /concept-descriptions/{cdId}}.
     *
     * @return {@code false} if it did not exist (answered with 404)
     */
    boolean deleteConceptDescription(String conceptDescriptionId, RequestContext ctx);

    /**
     * {@code POST /concept-descriptions}; the SDK has checked that the id is new. Default:
     * {@link #putConceptDescription}.
     *
     * @return the concept description as stored
     */
    default ConceptDescription createConceptDescription(ConceptDescription conceptDescription, RequestContext ctx) {
        putConceptDescription(conceptDescription.getId(), conceptDescription, ctx);
        return conceptDescription;
    }
}
