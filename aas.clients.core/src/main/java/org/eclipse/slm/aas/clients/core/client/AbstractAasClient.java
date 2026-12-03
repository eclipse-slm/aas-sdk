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
import java.util.Objects;

/**
 * Base class of all service clients: resolves the active profiles on construction (or takes already resolved
 * ones) and checks operations against them.
 */
public abstract class AbstractAasClient {

    private final AasClientConfig config;
    private final DescriptionClient descriptionClient;
    private final ActiveProfiles activeProfiles;

    /**
     * Resolves the active profiles from {@code config.profileSelection()}; with profile detection this
     * queries {@code /description}.
     *
     * @param config         connection and profile settings
     * @param profileCatalog all profiles of the service type, used to map detected or explicit profiles
     */
    protected AbstractAasClient(AasClientConfig config, List<? extends ServiceProfile> profileCatalog) {
        this.config = Objects.requireNonNull(config, "config");
        this.descriptionClient = new DescriptionClient(config);
        this.activeProfiles = ProfileResolver.resolve(
                config.profileSelection(), config.apiVersion(), profileCatalog, descriptionClient::getDescription);
    }

    /**
     * Uses already resolved profiles and skips resolution: {@code config.profileSelection()} and
     * {@code config.apiVersion()} are ignored and no request is sent. Meant for clients created by other
     * clients, e.g. a repository handing a service client the profiles it resolved itself.
     *
     * @param config         connection settings
     * @param activeProfiles the profiles to check operations against
     */
    protected AbstractAasClient(AasClientConfig config, ActiveProfiles activeProfiles) {
        this.config = Objects.requireNonNull(config, "config");
        this.activeProfiles = Objects.requireNonNull(activeProfiles, "activeProfiles");
        this.descriptionClient = new DescriptionClient(config);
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
