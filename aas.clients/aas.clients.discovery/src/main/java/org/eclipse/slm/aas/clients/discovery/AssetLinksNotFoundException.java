package org.eclipse.slm.aas.clients.discovery;

import org.eclipse.slm.aas.clients.core.error.NotFoundException;

/**
 * Thrown when the discovery service answers 404 for the asset links of a shell (get or delete). Carries the
 * requested shell id.
 */
public class AssetLinksNotFoundException extends NotFoundException {

    private final String aasId;

    /**
     * @param aasId  the (raw, not encoded) id of the shell whose asset links were not found
     * @param source the underlying 404 error; its status, messages and cause are preserved
     */
    public AssetLinksNotFoundException(String aasId, NotFoundException source) {
        super("Asset links of shell '" + aasId + "' not found", source);
        this.aasId = aasId;
    }

    /** @return the raw (not encoded) id of the shell whose asset links were not found */
    public String getAasId() {
        return aasId;
    }
}
