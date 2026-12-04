package org.eclipse.slm.aas.clients.shellrepository;

import org.eclipse.slm.aas.clients.core.error.NotFoundException;

/**
 * Thrown when the repository answers 404 for an operation addressing one shell by id (get, put, delete, or the PUT
 * fallback of upsert). Carries the requested shell id. Operations of the bound client returned by
 * {@link AasRepositoryClient#shell(String)} throw the AAS Service exceptions instead.
 */
public class ShellNotFoundException extends NotFoundException {

    private final String aasId;

    /**
     * @param aasId  the (raw, not encoded) id of the shell that was not found
     * @param source the underlying 404 error; its status, messages and cause are preserved
     */
    public ShellNotFoundException(String aasId, NotFoundException source) {
        super("Asset Administration Shell '" + aasId + "' not found", source);
        this.aasId = aasId;
    }

    /** @return the raw (not encoded) id of the shell that was not found */
    public String getAasId() {
        return aasId;
    }
}
