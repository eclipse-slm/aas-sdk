package org.eclipse.slm.aas.clients.shellregistry;

import org.eclipse.slm.aas.clients.core.error.NotFoundException;

/**
 * Thrown when the registry answers 404 for an operation addressing one submodel descriptor of a shell
 * (get, put, delete, the PUT fallback of upsert). The HTTP API does not say whether the shell descriptor or the
 * submodel descriptor is missing; {@link #getMessages()} usually tells. Carries both requested ids.
 */
public class ShellSubmodelDescriptorNotFoundException extends NotFoundException {

    private final String aasId;
    private final String submodelId;

    /**
     * @param aasId      the (raw, not encoded) id of the shell
     * @param submodelId the (raw, not encoded) id of the submodel whose descriptor was not found
     * @param source     the underlying 404 error; its status, messages and cause are preserved
     */
    public ShellSubmodelDescriptorNotFoundException(String aasId, String submodelId, NotFoundException source) {
        super("Submodel descriptor '" + submodelId + "' of shell descriptor '" + aasId + "' not found", source);
        this.aasId = aasId;
        this.submodelId = submodelId;
    }

    /** @return the raw (not encoded) id of the shell */
    public String getAasId() {
        return aasId;
    }

    /** @return the raw (not encoded) id of the submodel whose descriptor was not found */
    public String getSubmodelId() {
        return submodelId;
    }
}
