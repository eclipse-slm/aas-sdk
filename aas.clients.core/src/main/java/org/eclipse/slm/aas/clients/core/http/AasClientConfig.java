package org.eclipse.slm.aas.clients.core.http;

import org.eclipse.slm.aas.clients.core.auth.AuthRequestInterceptor;
import org.eclipse.slm.aas.clients.core.profile.ProfileSelection;
import org.eclipse.slm.aas.clients.core.version.ApiVersion;

import java.time.Duration;

/**
 * Immutable client configuration. {@code null} values for timeouts and profile selection are
 * replaced by defaults; {@code apiVersion} and {@code auth} may stay {@code null}.
 *
 * @param baseUrl       base URL including any path prefix such as {@code /api/v3.0}; trailing slashes are removed
 * @param apiVersion    API version to use, or {@code null} to derive it from the profiles (default: latest)
 */
public record AasClientConfig(String baseUrl,
                              AuthRequestInterceptor auth,
                              boolean disableSslCertificateValidation,
                              Duration connectTimeout,
                              Duration readTimeout,
                              ApiVersion apiVersion,
                              ProfileSelection profileSelection) {

    public static final Duration DEFAULT_CONNECT_TIMEOUT = Duration.ofSeconds(10);
    public static final Duration DEFAULT_READ_TIMEOUT = Duration.ofSeconds(60);

    public AasClientConfig {
        if (baseUrl == null || baseUrl.isBlank()) {
            throw new IllegalArgumentException("baseUrl must not be null or blank");
        }
        baseUrl = baseUrl.trim().replaceAll("/+$", "");
        if (baseUrl.isEmpty()) {
            throw new IllegalArgumentException("baseUrl must not be empty after removing trailing slashes");
        }
        connectTimeout = connectTimeout != null ? connectTimeout : DEFAULT_CONNECT_TIMEOUT;
        readTimeout = readTimeout != null ? readTimeout : DEFAULT_READ_TIMEOUT;
        if (connectTimeout.isZero() || connectTimeout.isNegative()) {
            throw new IllegalArgumentException("connectTimeout must be positive");
        }
        if (readTimeout.isZero() || readTimeout.isNegative()) {
            throw new IllegalArgumentException("readTimeout must be positive");
        }
        profileSelection = profileSelection != null ? profileSelection : ProfileSelection.none();
    }

    /**
     * The same configuration for another base URL, e.g. the URL of one submodel inside a repository
     * ({@code http://host/submodels/<id>}) for a client bound to it.
     *
     * @param baseUrl the new base URL; normalized like in the constructor
     * @return a copy with the new base URL and all other settings unchanged
     */
    public AasClientConfig withBaseUrl(String baseUrl) {
        return new AasClientConfig(baseUrl, auth, disableSslCertificateValidation, connectTimeout, readTimeout,
                apiVersion, profileSelection);
    }
}
