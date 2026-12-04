package org.eclipse.slm.aas.clients.submodelrepository;

import org.eclipse.slm.aas.clients.core.error.NotFoundException;

/**
 * Thrown when the repository answers 404 to a request that addresses one submodel by id. Carries the requested
 * submodel id. Exactly these methods of {@link SubmodelRepositoryClient} throw it:
 * <ul>
 *   <li>{@link SubmodelRepositoryClient#getSubmodel(String)} and
 *       {@link SubmodelRepositoryClient#getSubmodel(String, org.eclipse.slm.aas.clients.core.modifier.Modifiers)}</li>
 *   <li>{@link SubmodelRepositoryClient#putSubmodel(org.eclipse.digitaltwin.aas4j.v3.model.Submodel)}</li>
 *   <li>{@link SubmodelRepositoryClient#deleteSubmodel(String)}</li>
 *   <li>{@link SubmodelRepositoryClient#upsertSubmodel(org.eclipse.digitaltwin.aas4j.v3.model.Submodel)} (PUT
 *       fallback)</li>
 * </ul>
 * {@link SubmodelRepositoryClient#findSubmodel(String)} turns it into an empty result. The {@code $signed} and
 * {@code $history} methods throw a plain {@link NotFoundException}, because there a 404 may also mean "endpoint not
 * supported" or "no version at that date". Operations of the bound client returned by
 * {@link SubmodelRepositoryClient#submodel(String)} throw the Submodel Service exceptions instead.
 */
public class SubmodelNotFoundException extends NotFoundException {

    private final String submodelId;

    /**
     * @param submodelId the (raw, not encoded) id of the submodel that was not found
     * @param source     the underlying 404 error; its status, messages and cause are preserved
     */
    public SubmodelNotFoundException(String submodelId, NotFoundException source) {
        super("Submodel '" + submodelId + "' not found", source);
        this.submodelId = submodelId;
    }

    /** @return the raw (not encoded) id of the submodel that was not found */
    public String getSubmodelId() {
        return submodelId;
    }
}
