package org.eclipse.slm.aas.clients.submodelservice;

import org.eclipse.digitaltwin.aas4j.v3.model.Endpoint;
import org.eclipse.digitaltwin.aas4j.v3.model.SubmodelDescriptor;
import org.eclipse.slm.aas.clients.core.auth.AuthRequestInterceptor;
import org.eclipse.slm.aas.clients.core.http.AasClientConfig;
import org.eclipse.slm.aas.clients.core.profile.ActiveProfiles;
import org.eclipse.slm.aas.core.version.ApiVersion;

import java.net.URI;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * Creates a {@link SubmodelServiceClient} for the submodel endpoint in a submodel descriptor, whatever kind of
 * server hosts the submodel. This replaces the old {@code SubmodelOperationInvoker}, which dispatched between a
 * standalone Submodel Service and a Submodel Repository, and the old
 * {@code SubmodelRepositoryClientFactory.FromSubmodelDescriptor}: every supported endpoint form is the Submodel
 * Service API, so one bound client covers all of them.
 *
 * <p>Supported endpoint URLs ({@code root} may contain a path prefix):
 * <ul>
 *   <li>{@code {root}/submodel} — standalone Submodel Service</li>
 *   <li>{@code {root}/submodels/{b64}} — Submodel Repository</li>
 *   <li>{@code {root}/aas/submodels/{b64}} — AAS Service</li>
 *   <li>{@code {root}/shells/{b64}/submodels/{b64}} — AAS Repository</li>
 * </ul>
 * The URL must be absolute, with scheme {@code http} or {@code https}, a host that is a valid RFC 1123 host name (names with underscores are rejected, because the HTTP client cannot reach them), and no query or fragment. Only the
 * end of its (raw, still percent-encoded) path is matched against these forms; scheme, authority and the rest of
 * the path become {@code root}. A host is therefore never taken for a superpath ({@code http://submodel} is
 * rejected), and a path prefix that itself looks like a superpath stays part of {@code root}:
 * {@code http://h/submodels/YQ/submodel} is a standalone Submodel Service below the prefix {@code /submodels/YQ},
 * not submodel {@code YQ} of a repository. {@code /description} and {@code /serialization} of the returned client go
 * to {@code root}. The client is unrestricted (no profile check, no request on creation); its API version comes
 * from the endpoint's {@code interface} (e.g. {@code SUBMODEL-3.1} → V3.1) or the latest version.
 *
 * <p><b>Credentials.</b> The returned client sends {@code auth} (or the template's authentication) to the host
 * named in the descriptor or URL. A descriptor from an untrusted registry can thus make the client send your
 * credentials to any host: use only descriptors from registries you trust.
 *
 * <pre>{@code
 * var result = SubmodelEndpoints.forDescriptor(descriptor, auth).invokeOperation("Start", request);
 * }</pre>
 */
public final class SubmodelEndpoints {


    private static final Pattern SUBMODEL_PATH = Pattern.compile(
            "^(.*?)(/shells/[^/]+/submodels/[^/]+|/aas/submodels/[^/]+|/submodels/[^/]+|/submodel)$");
    private static final Pattern SUBMODEL_INTERFACE = Pattern.compile("^SUBMODEL(-REPOSITORY)?-\\d.*$");
    private static final Pattern INTERFACE_VERSION =
            Pattern.compile("^SUBMODEL(?:-REPOSITORY)?-(\\d+)\\.(\\d+)(?:\\.\\d+)?$");

    private SubmodelEndpoints() {
    }

    /**
     * Client for the submodel of {@code descriptor}. Uses the first endpoint whose {@code interface} is
     * {@code SUBMODEL-<version>} or {@code SUBMODEL-REPOSITORY-<version>} (case-insensitive), otherwise the first
     * endpoint with an {@code href}.
     *
     * @param descriptor the submodel descriptor, e.g. from a registry; see the class description on credentials
     * @param auth       authentication for the submodel's server, or {@code null}
     * @return an unrestricted client bound to the submodel
     * @throws IllegalArgumentException if the descriptor has no endpoint with an {@code href}, or the {@code href}
     *                                  is not one of the supported forms
     */
    public static SubmodelServiceClient forDescriptor(SubmodelDescriptor descriptor, AuthRequestInterceptor auth) {
        var endpoint = selectEndpoint(descriptor);
        return forUrl(endpoint.getProtocolInformation().getHref(),
                interfaceVersion(endpoint.get_interface(), ApiVersion.latest()), auth);
    }

    /**
     * Like {@link #forDescriptor(SubmodelDescriptor, AuthRequestInterceptor)}, with the settings of
     * {@code template} (authentication, timeouts, SSL validation). Its {@code baseUrl} is replaced by the
     * endpoint's root and its profile selection is ignored (the client is unrestricted). The API version comes from
     * the endpoint's {@code interface}, otherwise from {@code template}, otherwise it is the latest version.
     *
     * @param descriptor the submodel descriptor, e.g. from a registry; see the class description on credentials
     * @param template   configuration whose settings the client uses; its {@code baseUrl} is not used
     * @return an unrestricted client bound to the submodel
     * @throws IllegalArgumentException if the descriptor has no endpoint with an {@code href}, or the {@code href}
     *                                  is not one of the supported forms
     */
    public static SubmodelServiceClient forDescriptor(SubmodelDescriptor descriptor, AasClientConfig template) {
        return forDescriptor(descriptor, template, 0);
    }

    /**
     * Like {@link #forDescriptor(SubmodelDescriptor, AasClientConfig)}, but the client refuses response bodies
     * larger than {@code maxResponseSize} bytes with
     * {@link org.eclipse.slm.aas.clients.core.error.ResponseTooLargeException} (checked against
     * {@code Content-Length} and while reading), so that a remote server cannot make the caller read an unbounded
     * body into memory.
     *
     * @param maxResponseSize the largest response body in bytes; 0: unbounded
     * @throws IllegalArgumentException as above, or if {@code maxResponseSize} is negative
     */
    public static SubmodelServiceClient forDescriptor(SubmodelDescriptor descriptor, AasClientConfig template,
                                                      long maxResponseSize) {
        return forDescriptor(descriptor, template, maxResponseSize, true);
    }

    /**
     * Like {@link #forDescriptor(SubmodelDescriptor, AasClientConfig, long)}; with {@code followRedirects}
     * {@code false} the client follows no HTTP redirect, and a 3xx answer fails with
     * {@link org.eclipse.slm.aas.clients.core.error.RedirectException}. A caller that checked the descriptor's host
     * against an allow-list needs this: a followed redirect would reach a host it never checked (the HTTP client
     * keeps credentials from other hosts, but not the request itself).
     *
     * @param followRedirects whether redirects are followed (as by the other factory methods)
     * @throws IllegalArgumentException as above
     */
    public static SubmodelServiceClient forDescriptor(SubmodelDescriptor descriptor, AasClientConfig template,
                                                      long maxResponseSize, boolean followRedirects) {
        Objects.requireNonNull(template, "template");
        var endpoint = selectEndpoint(descriptor);
        var fallback = template.apiVersion() != null ? template.apiVersion() : ApiVersion.latest();
        return bind(endpoint.getProtocolInformation().getHref(), template,
                interfaceVersion(endpoint.get_interface(), fallback), maxResponseSize, followRedirects);
    }

    /**
     * Client for the submodel at {@code submodelUrl}.
     *
     * @param submodelUrl the URL of the submodel itself, in one of the supported forms
     * @param apiVersion  the API version of the server
     * @param auth        authentication for the submodel's server, or {@code null}
     * @return an unrestricted client bound to the submodel
     * @throws IllegalArgumentException if the URL is not one of the supported forms
     */
    public static SubmodelServiceClient forUrl(String submodelUrl, ApiVersion apiVersion, AuthRequestInterceptor auth) {
        Objects.requireNonNull(apiVersion, "apiVersion");
        var template = new AasClientConfig("http://placeholder", auth, false, null, null, apiVersion, null);
        return bind(submodelUrl, template, apiVersion, 0, true);
    }

    /**
     * Client for the submodel at {@code submodelUrl}, with the settings of {@code template} (authentication,
     * timeouts, SSL validation). Its {@code baseUrl} is replaced by the URL's root and its profile selection is
     * ignored (the client is unrestricted). The API version is the template's, or the latest version.
     *
     * @param submodelUrl the URL of the submodel itself, in one of the supported forms
     * @param template    configuration whose settings the client uses; its {@code baseUrl} is not used
     * @return an unrestricted client bound to the submodel
     * @throws IllegalArgumentException if the URL is not one of the supported forms
     */
    public static SubmodelServiceClient forUrl(String submodelUrl, AasClientConfig template) {
        Objects.requireNonNull(template, "template");
        return bind(submodelUrl, template,
                template.apiVersion() != null ? template.apiVersion() : ApiVersion.latest(), 0, true);
    }

    private static SubmodelServiceClient bind(String submodelUrl, AasClientConfig template, ApiVersion apiVersion,
                                              long maxResponseSize, boolean followRedirects) {
        Objects.requireNonNull(submodelUrl, "submodelUrl");
        var invalid = "Not a submodel URL: '" + submodelUrl + "'; expected an http(s) URL {root}/submodel,"
                + " {root}/submodels/{id}, {root}/aas/submodels/{id} or {root}/shells/{id}/submodels/{id}";
        URI uri;
        try {
            uri = URI.create(submodelUrl.trim());
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException(invalid, e);
        }
        var scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
        if (!(scheme.equals("http") || scheme.equals("https")) || uri.isOpaque() || uri.getRawAuthority() == null
                || uri.getRawQuery() != null || uri.getRawFragment() != null) {
            throw new IllegalArgumentException(invalid);
        }
        if (uri.getHost() == null) {
            // java.net.URI reports no host for names that are not RFC 1123 (e.g. with '_'); HttpClient 5 cannot send to them
            throw new IllegalArgumentException("Host name in '" + submodelUrl + "' is not a valid RFC 1123 host name (e.g. contains '_'); the HTTP client cannot reach it");
        }
        var path = uri.getRawPath() == null ? "" : uri.getRawPath().replaceAll("/+$", "");
        var matcher = SUBMODEL_PATH.matcher(path);
        if (!matcher.matches()) {
            throw new IllegalArgumentException(invalid);
        }
        var root = scheme + "://" + uri.getRawAuthority() + matcher.group(1);
        var rootConfig = template.withBaseUrl(root);
        rootConfig = new AasClientConfig(rootConfig.baseUrl(), rootConfig.auth(),
                rootConfig.disableSslCertificateValidation(), rootConfig.connectTimeout(), rootConfig.readTimeout(),
                apiVersion, null);
        return SubmodelServiceClient.boundTo(rootConfig, matcher.group(2), ActiveProfiles.unrestricted(apiVersion),
                maxResponseSize, followRedirects);
    }

    private static Endpoint selectEndpoint(SubmodelDescriptor descriptor) {
        Objects.requireNonNull(descriptor, "descriptor");
        var endpoints = descriptor.getEndpoints() == null ? List.<Endpoint>of() : descriptor.getEndpoints();
        return endpoints.stream()
                .filter(SubmodelEndpoints::hasHref)
                .filter(e -> e.get_interface() != null
                        && SUBMODEL_INTERFACE.matcher(e.get_interface().trim().toUpperCase(Locale.ROOT)).matches())
                .findFirst()
                .or(() -> endpoints.stream().filter(SubmodelEndpoints::hasHref).findFirst())
                .orElseThrow(() -> new IllegalArgumentException(
                        "Submodel descriptor " + descriptor.getId() + " has no endpoint with an href"));
    }

    private static boolean hasHref(Endpoint endpoint) {
        return endpoint != null && endpoint.getProtocolInformation() != null
                && endpoint.getProtocolInformation().getHref() != null
                && !endpoint.getProtocolInformation().getHref().isBlank();
    }

    /** {@code SUBMODEL-3.1}, {@code SUBMODEL-REPOSITORY-3.0.1} → V3.1, V3.0; anything else → the latest version. */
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
