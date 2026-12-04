package org.eclipse.slm.aas.clients.submodelrepository;

import org.eclipse.slm.aas.clients.core.error.NotFoundException;

/**
 * Thrown when the repository answers 404 for an operation addressing one submodel by id (get, put, delete, or the
 * PUT fallback of upsert). Carries the requested submodel id. Operations of the bound client returned by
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
