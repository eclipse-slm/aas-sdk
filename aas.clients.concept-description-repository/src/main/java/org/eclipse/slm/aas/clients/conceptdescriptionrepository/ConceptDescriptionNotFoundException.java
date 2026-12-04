package org.eclipse.slm.aas.clients.conceptdescriptionrepository;

import org.eclipse.slm.aas.clients.core.error.NotFoundException;

/**
 * Thrown when the repository answers 404 to a request that addresses one concept description by id. Carries the
 * requested id. Exactly these methods of {@link ConceptDescriptionRepositoryClient} throw it:
 * <ul>
 *   <li>{@link ConceptDescriptionRepositoryClient#getConceptDescription(String)}</li>
 *   <li>{@link ConceptDescriptionRepositoryClient#putConceptDescription(
 *       org.eclipse.digitaltwin.aas4j.v3.model.ConceptDescription)}</li>
 *   <li>{@link ConceptDescriptionRepositoryClient#deleteConceptDescription(String)}</li>
 *   <li>{@link ConceptDescriptionRepositoryClient#upsertConceptDescription(
 *       org.eclipse.digitaltwin.aas4j.v3.model.ConceptDescription)} (PUT fallback)</li>
 * </ul>
 * {@link ConceptDescriptionRepositoryClient#findConceptDescription(String)} turns it into an empty result.
 * {@link ConceptDescriptionRepositoryClient#getSignedConceptDescription(String)} throws a plain
 * {@link NotFoundException}, because there a 404 may also mean "endpoint not supported".
 */
public class ConceptDescriptionNotFoundException extends NotFoundException {

    private final String conceptDescriptionId;

    /**
     * @param conceptDescriptionId the (raw, not encoded) id of the concept description that was not found
     * @param source               the underlying 404 error; its status, messages and cause are preserved
     */
    public ConceptDescriptionNotFoundException(String conceptDescriptionId, NotFoundException source) {
        super("Concept description '" + conceptDescriptionId + "' not found", source);
        this.conceptDescriptionId = conceptDescriptionId;
    }

    /** @return the raw (not encoded) id of the concept description that was not found */
    public String getConceptDescriptionId() {
        return conceptDescriptionId;
    }
}
