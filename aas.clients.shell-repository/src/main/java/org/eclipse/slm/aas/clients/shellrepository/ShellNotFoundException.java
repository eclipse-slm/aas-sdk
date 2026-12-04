package org.eclipse.slm.aas.clients.shellrepository;

import org.eclipse.slm.aas.clients.core.error.NotFoundException;

/**
 * Thrown when the repository answers 404 to a request that addresses one shell by id. Carries the requested shell
 * id. Exactly these methods of {@link AasRepositoryClient} throw it:
 * <ul>
 *   <li>{@link AasRepositoryClient#getShell(String)}</li>
 *   <li>{@link AasRepositoryClient#putShell(org.eclipse.digitaltwin.aas4j.v3.model.AssetAdministrationShell)}</li>
 *   <li>{@link AasRepositoryClient#deleteShell(String)}</li>
 *   <li>{@link AasRepositoryClient#upsertShell(org.eclipse.digitaltwin.aas4j.v3.model.AssetAdministrationShell)}
 *       (PUT fallback)</li>
 * </ul>
 * {@link AasRepositoryClient#findShell(String)} turns it into an empty result.
 * {@link AasRepositoryClient#getSignedShell(String)} and
 * {@link AasRepositoryClient#getShellAtDate(String, java.time.Instant)} throw a plain {@link NotFoundException},
 * because there a 404 may also mean "endpoint not supported" or "no version at that date". Operations of the bound
 * client returned by {@link AasRepositoryClient#shell(String)} throw the AAS Service exceptions instead.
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
