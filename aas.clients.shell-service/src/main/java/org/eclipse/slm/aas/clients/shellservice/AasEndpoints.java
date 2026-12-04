package org.eclipse.slm.aas.clients.shellservice;

import org.eclipse.digitaltwin.aas4j.v3.model.AssetAdministrationShellDescriptor;
import org.eclipse.digitaltwin.aas4j.v3.model.Endpoint;
import org.eclipse.slm.aas.clients.core.auth.AuthRequestInterceptor;
import org.eclipse.slm.aas.clients.core.http.AasClientConfig;
import org.eclipse.slm.aas.clients.core.profile.ActiveProfiles;
import org.eclipse.slm.aas.clients.core.version.ApiVersion;

import java.net.URI;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * Creates an {@link AasServiceClient} for the shell endpoint in a shell descriptor, whether the shell is hosted by a
 * standalone AAS Service ({@code {root}/aas}) or an AAS Repository ({@code {root}/shells/{b64}}). This replaces the
 * old {@code AasRepositoryClientFactory.FromShellDescriptor}.
 *
 * <p>The URL must be absolute, with scheme {@code http} or {@code https}, a host (underscores in host names are accepted), and no query or fragment. Only the
 * end of its (raw, still percent-encoded) path is matched against the two forms; scheme, authority and the rest of
 * the path become {@code root}. A host is therefore never taken for a superpath ({@code http://aas} is rejected),
 * and a path prefix that itself looks like a superpath stays part of {@code root}: {@code http://h/shells/QQ/aas}
 * is a standalone AAS Service below the prefix {@code /shells/QQ}. {@code /description} and {@code /serialization}
 * of the returned client go to {@code root}. The client is unrestricted (no profile check, no request on creation);
 * its API version comes from the endpoint's {@code interface} (e.g. {@code AAS-3.0} → V3.0) or the latest version.
 *
 * <p><b>Credentials.</b> The returned client sends {@code auth} (or the template's authentication) to the host
 * named in the descriptor or URL. A descriptor from an untrusted registry can thus make the client send your
 * credentials to any host: use only descriptors from registries you trust.
 *
 * <pre>{@code
 * var info = AasEndpoints.forDescriptor(descriptor, auth).getAssetInformation();
 * }</pre>
 */
public final class AasEndpoints {

    private static final Pattern SERVER_AUTHORITY = Pattern.compile("(?:[^@/\\[\\]]+@)?[A-Za-z0-9_.-]+(?::[0-9]+)?");

    private static final Pattern SHELL_PATH = Pattern.compile("^(.*?)(/shells/[^/]+|/aas)$");
    private static final Pattern AAS_INTERFACE = Pattern.compile("^AAS(-REPOSITORY)?-\\d.*$");
    private static final Pattern INTERFACE_VERSION =
            Pattern.compile("^AAS(?:-REPOSITORY)?-(\\d+)\\.(\\d+)(?:\\.\\d+)?$");

    private AasEndpoints() {
    }

    /**
     * Client for the shell of {@code descriptor}. Uses the first endpoint whose {@code interface} is
     * {@code AAS-<version>} or {@code AAS-REPOSITORY-<version>} (case-insensitive), otherwise the first endpoint
     * with an {@code href}.
     *
     * @param descriptor the shell descriptor, e.g. from a registry; see the class description on credentials
     * @param auth       authentication for the shell's server, or {@code null}
     * @return an unrestricted client bound to the shell
     * @throws IllegalArgumentException if the descriptor has no endpoint with an {@code href}, or the {@code href}
     *                                  is not one of the supported forms
     */
    public static AasServiceClient forDescriptor(AssetAdministrationShellDescriptor descriptor,
                                                 AuthRequestInterceptor auth) {
        var endpoint = selectEndpoint(descriptor);
        return forUrl(endpoint.getProtocolInformation().getHref(),
                interfaceVersion(endpoint.get_interface(), ApiVersion.latest()), auth);
    }

    /**
     * Like {@link #forDescriptor(AssetAdministrationShellDescriptor, AuthRequestInterceptor)}, with the settings of
     * {@code template} (authentication, timeouts, SSL validation). Its {@code baseUrl} is replaced by the
     * endpoint's root and its profile selection is ignored (the client is unrestricted). The API version comes from
     * the endpoint's {@code interface}, otherwise from {@code template}, otherwise it is the latest version.
     *
     * @param descriptor the shell descriptor, e.g. from a registry; see the class description on credentials
     * @param template   configuration whose settings the client uses; its {@code baseUrl} is not used
     * @return an unrestricted client bound to the shell
     * @throws IllegalArgumentException if the descriptor has no endpoint with an {@code href}, or the {@code href}
     *                                  is not one of the supported forms
     */
    public static AasServiceClient forDescriptor(AssetAdministrationShellDescriptor descriptor,
                                                 AasClientConfig template) {
        Objects.requireNonNull(template, "template");
        var endpoint = selectEndpoint(descriptor);
        var fallback = template.apiVersion() != null ? template.apiVersion() : ApiVersion.latest();
        return bind(endpoint.getProtocolInformation().getHref(), template,
                interfaceVersion(endpoint.get_interface(), fallback));
    }

    /**
     * Client for the shell at {@code shellUrl}.
     *
     * @param shellUrl   the URL of the shell itself: {@code {root}/aas} or {@code {root}/shells/{b64}}
     * @param apiVersion the API version of the server
     * @param auth       authentication for the shell's server, or {@code null}
     * @return an unrestricted client bound to the shell
     * @throws IllegalArgumentException if the URL is not one of the supported forms
     */
    public static AasServiceClient forUrl(String shellUrl, ApiVersion apiVersion, AuthRequestInterceptor auth) {
        Objects.requireNonNull(apiVersion, "apiVersion");
        var template = new AasClientConfig("http://placeholder", auth, false, null, null, apiVersion, null);
        return bind(shellUrl, template, apiVersion);
    }

    /**
     * Client for the shell at {@code shellUrl}, with the settings of {@code template} (authentication, timeouts, SSL
     * validation). Its {@code baseUrl} is replaced by the URL's root and its profile selection is ignored (the client
     * is unrestricted). The API version is the template's, or the latest version.
     *
     * @param shellUrl the URL of the shell itself: {@code {root}/aas} or {@code {root}/shells/{b64}}
     * @param template configuration whose settings the client uses; its {@code baseUrl} is not used
     * @return an unrestricted client bound to the shell
     * @throws IllegalArgumentException if the URL is not one of the supported forms
     */
    public static AasServiceClient forUrl(String shellUrl, AasClientConfig template) {
        Objects.requireNonNull(template, "template");
        return bind(shellUrl, template, template.apiVersion() != null ? template.apiVersion() : ApiVersion.latest());
    }

    /**
     * {@code java.net.URI} returns a null host for names with underscores (docker-compose service names such as
     * {@code my_svc}); those are accepted when the raw authority is a server-based one.
     */
    private static boolean hasServerAuthority(URI uri) {
        return uri.getHost() != null
                || (uri.getRawAuthority() != null && SERVER_AUTHORITY.matcher(uri.getRawAuthority()).matches());
    }

    private static AasServiceClient bind(String shellUrl, AasClientConfig template, ApiVersion apiVersion) {
        Objects.requireNonNull(shellUrl, "shellUrl");
        var invalid = "Not a shell URL: '" + shellUrl + "'; expected an http(s) URL {root}/aas or {root}/shells/{id}";
        URI uri;
        try {
            uri = URI.create(shellUrl.trim());
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException(invalid, e);
        }
        var scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
        if (!(scheme.equals("http") || scheme.equals("https")) || uri.isOpaque() || !hasServerAuthority(uri)
                || uri.getRawQuery() != null || uri.getRawFragment() != null) {
            throw new IllegalArgumentException(invalid);
        }
        var path = uri.getRawPath() == null ? "" : uri.getRawPath().replaceAll("/+$", "");
        var matcher = SHELL_PATH.matcher(path);
        if (!matcher.matches()) {
            throw new IllegalArgumentException(invalid);
        }
        var root = scheme + "://" + uri.getRawAuthority() + matcher.group(1);
        var rootConfig = template.withBaseUrl(root);
        rootConfig = new AasClientConfig(rootConfig.baseUrl(), rootConfig.auth(),
                rootConfig.disableSslCertificateValidation(), rootConfig.connectTimeout(), rootConfig.readTimeout(),
                apiVersion, null);
        return AasServiceClient.boundTo(rootConfig, matcher.group(2), ActiveProfiles.unrestricted(apiVersion));
    }

    private static Endpoint selectEndpoint(AssetAdministrationShellDescriptor descriptor) {
        Objects.requireNonNull(descriptor, "descriptor");
        var endpoints = descriptor.getEndpoints() == null ? List.<Endpoint>of() : descriptor.getEndpoints();
        return endpoints.stream()
                .filter(AasEndpoints::hasHref)
                .filter(e -> e.get_interface() != null
                        && AAS_INTERFACE.matcher(e.get_interface().trim().toUpperCase(Locale.ROOT)).matches())
                .findFirst()
                .or(() -> endpoints.stream().filter(AasEndpoints::hasHref).findFirst())
                .orElseThrow(() -> new IllegalArgumentException(
                        "Shell descriptor " + descriptor.getId() + " has no endpoint with an href"));
    }

    private static boolean hasHref(Endpoint endpoint) {
        return endpoint != null && endpoint.getProtocolInformation() != null
                && endpoint.getProtocolInformation().getHref() != null
                && !endpoint.getProtocolInformation().getHref().isBlank();
    }

    /** {@code AAS-3.0}, {@code AAS-REPOSITORY-3.1.2} → V3.0, V3.1; anything else → the latest version. */
    static ApiVersion apiVersion(String endpointInterface) {
        return interfaceVersion(endpointInterface, ApiVersion.latest());
    }

    private static ApiVersion interfaceVersion(String endpointInterface, ApiVersion fallback) {
        if (endpointInterface == null) {
            return fallback;
        }
        var matcher = INTERFACE_VERSION.matcher(endpointInterface.trim().toUpperCase(Locale.ROOT));
        if (!matcher.matches()) {
            return fallback;
        }
        return ApiVersion.of(Integer.parseInt(matcher.group(1)), Integer.parseInt(matcher.group(2)))
                .orElse(fallback);
    }
}
