package org.eclipse.slm.aas.clients.core.client;

import org.eclipse.slm.aas.clients.core.auth.AuthRequestInterceptor;
import org.eclipse.slm.aas.clients.core.http.AasClientConfig;
import org.eclipse.slm.aas.clients.core.profile.DetectionFallback;
import org.eclipse.slm.aas.clients.core.profile.ProfileSelection;
import org.eclipse.slm.aas.clients.core.profile.ServiceProfile;
import org.eclipse.slm.aas.clients.core.version.ApiVersion;

import java.time.Duration;
import java.util.List;

/**
 * Common builder of all clients.
 *
 * @param <P> the profile enum of the service
 * @param <B> the concrete builder type
 * @param <C> the client type
 */
public abstract class AbstractAasClientBuilder<P extends ServiceProfile, B extends AbstractAasClientBuilder<P, B, C>, C extends AbstractAasClient> {

    private final String baseUrl;
    private AuthRequestInterceptor auth;
    private boolean disableSslCertificateValidation;
    private Duration connectTimeout;
    private Duration readTimeout;
    private ApiVersion apiVersion;
    private ProfileSelection profileSelection = ProfileSelection.none();

    protected AbstractAasClientBuilder(String baseUrl) {
        this.baseUrl = baseUrl;
    }

    protected abstract B self();

    public abstract C build();

    public B auth(AuthRequestInterceptor auth) {
        this.auth = auth;
        return self();
    }

    /** Accept every TLS certificate. Only for development setups. */
    public B disableSslCertificateValidation() {
        this.disableSslCertificateValidation = true;
        return self();
    }

    public B connectTimeout(Duration connectTimeout) {
        this.connectTimeout = connectTimeout;
        return self();
    }

    public B readTimeout(Duration readTimeout) {
        this.readTimeout = readTimeout;
        return self();
    }

    /** Fix the API version instead of deriving it from the profiles. */
    public B apiVersion(ApiVersion apiVersion) {
        this.apiVersion = apiVersion;
        return self();
    }

    /** Restrict the client to these profiles. */
    @SafeVarargs
    public final B profile(P... profiles) {
        this.profileSelection = ProfileSelection.explicit(List.of(profiles));
        return self();
    }

    /** Read the profiles from GET /description on build; fall back to "allow all" with a warning. */
    public B detectProfile() {
        return detectProfile(DetectionFallback.ALLOW_ALL_WITH_WARNING);
    }

    public B detectProfile(DetectionFallback fallback) {
        this.profileSelection = ProfileSelection.detect(fallback);
        return self();
    }

    /** No profile restriction (default). */
    public B allowAllOperations() {
        this.profileSelection = ProfileSelection.none();
        return self();
    }

    protected AasClientConfig config() {
        return new AasClientConfig(baseUrl, auth, disableSslCertificateValidation,
                connectTimeout, readTimeout, apiVersion, profileSelection);
    }
}
