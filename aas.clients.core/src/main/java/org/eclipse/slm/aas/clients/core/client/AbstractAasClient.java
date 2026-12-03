package org.eclipse.slm.aas.clients.core.client;

import org.eclipse.slm.aas.clients.core.description.DescriptionClient;
import org.eclipse.slm.aas.clients.core.description.ServiceDescription;
import org.eclipse.slm.aas.clients.core.http.AasClientConfig;
import org.eclipse.slm.aas.clients.core.profile.ActiveProfiles;
import org.eclipse.slm.aas.clients.core.profile.ProfileResolver;
import org.eclipse.slm.aas.clients.core.profile.ServiceOperation;
import org.eclipse.slm.aas.clients.core.profile.ServiceProfile;
import org.eclipse.slm.aas.clients.core.version.ApiVersion;

import java.util.List;

/**
 * Base class of all service clients: resolves the active profiles on construction and checks operations
 * against them.
 */
public abstract class AbstractAasClient {

    private final AasClientConfig config;
    private final DescriptionClient descriptionClient;
    private final ActiveProfiles activeProfiles;

    protected AbstractAasClient(AasClientConfig config, List<? extends ServiceProfile> profileCatalog) {
        this.config = config;
        this.descriptionClient = new DescriptionClient(config);
        this.activeProfiles = ProfileResolver.resolve(
                config.profileSelection(), config.apiVersion(), profileCatalog, descriptionClient::getDescription);
    }

    public AasClientConfig config() {
        return config;
    }

    public String baseUrl() {
        return config.baseUrl();
    }

    public ActiveProfiles activeProfiles() {
        return activeProfiles;
    }

    public ApiVersion apiVersion() {
        return activeProfiles.apiVersion();
    }

    public boolean supports(ServiceOperation operation) {
        return activeProfiles.supports(operation);
    }

    /** GET /description; always allowed, independent of the active profiles. */
    public ServiceDescription getDescription() {
        return descriptionClient.getDescription();
    }

    /** Throws {@code OperationNotSupportedByProfileException} if the operation is not available. */
    protected void require(ServiceOperation operation) {
        activeProfiles.require(operation);
    }
}
