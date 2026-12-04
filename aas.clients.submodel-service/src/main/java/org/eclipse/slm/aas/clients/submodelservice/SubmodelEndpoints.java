package org.eclipse.slm.aas.clients.submodelservice;

import org.eclipse.digitaltwin.aas4j.v3.model.Endpoint;
import org.eclipse.digitaltwin.aas4j.v3.model.SubmodelDescriptor;
import org.eclipse.slm.aas.clients.core.auth.AuthRequestInterceptor;
import org.eclipse.slm.aas.clients.core.http.AasClientConfig;
import org.eclipse.slm.aas.clients.core.profile.ActiveProfiles;
import org.eclipse.slm.aas.clients.core.version.ApiVersion;

import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * Creates a {@link SubmodelServiceClient} for the submodel endpoint in a submodel descriptor, whatever kind of
 * server hosts the submodel. This replaces the old {@code SubmodelOperationInvoker}, which dispatched between a
 * standalone Submodel Service and a Submodel Repository: every supported endpoint form is the Submodel Service API,
 * so one bound client covers all of them.
 *
 * <p>Supported endpoint URLs ({@code root} may contain a path prefix):
 * <ul>
 *   <li>{@code {root}/submodel} — standalone Submodel Service</li>
 *   <li>{@code {root}/submodels/{b64}} — Submodel Repository</li>
 *   <li>{@code {root}/aas/submodels/{b64}} — AAS Service</li>
 *   <li>{@code {root}/shells/{b64}/submodels/{b64}} — AAS Repository</li>
 * </ul>
 * {@code /description} and {@code /serialization} of the returned client go to {@code root}. The client is
 * unrestricted (no profile check, no request on creation); its API version comes from the endpoint's
 * {@code interface} (e.g. {@code SUBMODEL-3.1} → V3.1) or the latest version.
 *
 * <pre>{@code
 * var result = SubmodelEndpoints.forDescriptor(descriptor, auth).invokeOperation("Start", request);
 * }</pre>
 */
public final class SubmodelEndpoints {

    private static final Pattern SUBMODEL_URL = Pattern.compile(
            "^(.+?)(/shells/[^/?#]+/submodels/[^/?#]+|/aas/submodels/[^/?#]+|/submodels/[^/?#]+|/submodel)$");
    private static final Pattern INTERFACE_VERSION = Pattern.compile("^SUBMODEL(?:-[A-Z]+)*-(\\d+)\\.(\\d+)$");

    private SubmodelEndpoints() {
    }

    /**
     * Client for the submodel of {@code descriptor}. Uses the first endpoint whose {@code interface} starts with
     * {@code SUBMODEL}, otherwise the first endpoint with an {@code href}.
     *
     * @param descriptor the submodel descriptor, e.g. from a registry
     * @param auth       authentication for the submodel's server, or {@code null}
     * @return an unrestricted client bound to the submodel
     * @throws IllegalArgumentException if the descriptor has no endpoint with an {@code href}, or the {@code href}
     *                                  is not one of the supported forms
     */
    public static SubmodelServiceClient forDescriptor(SubmodelDescriptor descriptor, AuthRequestInterceptor auth) {
        Objects.requireNonNull(descriptor, "descriptor");
        var endpoints = descriptor.getEndpoints() == null ? List.<Endpoint>of() : descriptor.getEndpoints();
        var endpoint = endpoints.stream()
                .filter(SubmodelEndpoints::hasHref)
                .filter(e -> e.get_interface() != null
                        && e.get_interface().toUpperCase(Locale.ROOT).startsWith("SUBMODEL"))
                .findFirst()
                .or(() -> endpoints.stream().filter(SubmodelEndpoints::hasHref).findFirst())
                .orElseThrow(() -> new IllegalArgumentException(
                        "Submodel descriptor " + descriptor.getId() + " has no endpoint with an href"));
        return forUrl(endpoint.getProtocolInformation().getHref(), apiVersion(endpoint.get_interface()), auth);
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
        Objects.requireNonNull(submodelUrl, "submodelUrl");
        Objects.requireNonNull(apiVersion, "apiVersion");
        var url = submodelUrl.trim().replaceAll("/+$", "");
        var matcher = SUBMODEL_URL.matcher(url);
        if (url.contains("?") || url.contains("#") || !matcher.matches()) {
            throw new IllegalArgumentException("Not a submodel URL: '" + submodelUrl + "'; expected {root}/submodel,"
                    + " {root}/submodels/{id}, {root}/aas/submodels/{id} or {root}/shells/{id}/submodels/{id}");
        }
        var rootConfig = new AasClientConfig(matcher.group(1), auth, false, null, null, apiVersion, null);
        return SubmodelServiceClient.boundTo(rootConfig, matcher.group(2), ActiveProfiles.unrestricted(apiVersion));
    }

    private static boolean hasHref(Endpoint endpoint) {
        return endpoint != null && endpoint.getProtocolInformation() != null
                && endpoint.getProtocolInformation().getHref() != null
                && !endpoint.getProtocolInformation().getHref().isBlank();
    }

    /** {@code SUBMODEL-3.1} → V3.1; anything else → the latest version. */
    static ApiVersion apiVersion(String endpointInterface) {
        if (endpointInterface == null) {
            return ApiVersion.latest();
        }
        var matcher = INTERFACE_VERSION.matcher(endpointInterface.trim().toUpperCase(Locale.ROOT));
        if (!matcher.matches()) {
            return ApiVersion.latest();
        }
        return ApiVersion.of(Integer.parseInt(matcher.group(1)), Integer.parseInt(matcher.group(2)))
                .orElse(ApiVersion.latest());
    }
}
