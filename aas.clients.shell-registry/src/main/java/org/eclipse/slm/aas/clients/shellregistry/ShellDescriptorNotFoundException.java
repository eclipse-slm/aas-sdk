package org.eclipse.slm.aas.clients.shellregistry;

import org.eclipse.slm.aas.clients.core.error.NotFoundException;

/**
 * Thrown when the registry answers 404 for an operation addressing a shell descriptor (get, put, delete, the PUT
 * fallback of upsert), or for listing or creating submodel descriptors under a shell that does not exist.
 * Carries the requested shell id.
 */
public class ShellDescriptorNotFoundException extends NotFoundException {

    private final String aasId;

    /**
     * @param aasId  the (raw, not encoded) id of the shell whose descriptor was not found
     * @param source the underlying 404 error; its status, messages and cause are preserved
     */
    public ShellDescriptorNotFoundException(String aasId, NotFoundException source) {
        super("Shell descriptor '" + aasId + "' not found", source);
        this.aasId = aasId;
    }

    /** @return the raw (not encoded) id of the shell whose descriptor was not found */
    public String getAasId() {
        return aasId;
    }
}
