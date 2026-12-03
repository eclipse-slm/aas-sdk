package org.eclipse.slm.aas.clients.submodelregistry;

import org.eclipse.slm.aas.clients.core.error.NotFoundException;

/**
 * Thrown when the registry answers 404 for an operation addressing a single submodel descriptor
 * (get, put, delete, or the PUT fallback of upsert). Carries the requested submodel id.
 */
public class SubmodelDescriptorNotFoundException extends NotFoundException {

    private final String submodelId;

    /**
     * @param submodelId the (raw, not encoded) id of the submodel whose descriptor was not found
     * @param source     the underlying 404 error; its status, messages and cause are preserved
     */
    public SubmodelDescriptorNotFoundException(String submodelId, NotFoundException source) {
        super("Submodel descriptor '" + submodelId + "' not found", source);
        this.submodelId = submodelId;
    }

    /** @return the raw (not encoded) id of the submodel whose descriptor was not found */
    public String getSubmodelId() {
        return submodelId;
    }
}
