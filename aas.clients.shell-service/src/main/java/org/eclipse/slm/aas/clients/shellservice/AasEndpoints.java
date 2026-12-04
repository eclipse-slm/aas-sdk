package org.eclipse.slm.aas.clients.shellservice;

import org.eclipse.digitaltwin.aas4j.v3.model.AssetAdministrationShellDescriptor;
import org.eclipse.digitaltwin.aas4j.v3.model.Endpoint;
import org.eclipse.slm.aas.clients.core.auth.AuthRequestInterceptor;
import org.eclipse.slm.aas.clients.core.http.AasClientConfig;
import org.eclipse.slm.aas.clients.core.profile.ActiveProfiles;
import org.eclipse.slm.aas.clients.core.version.ApiVersion;

import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * Creates an {@link AasServiceClient} for the shell endpoint in a shell descriptor, whether the shell is hosted by a
 * standalone AAS Service ({@code {root}/aas}) or an AAS Repository ({@code {root}/shells/{b64}}). This replaces the
 * old {@code AasRepositoryClientFactory.FromShellDescriptor}. {@code /description} and {@code /serialization} of the
 * returned client go to {@code root}. The client is unrestricted (no profile check, no request on creation); its
 * API version comes from the endpoint's {@code interface} (e.g. {@code AAS-3.0} → V3.0) or the latest version.
 *
 * <pre>{@code
 * var info = AasEndpoints.forDescriptor(descriptor, auth).getAssetInformation();
 * }</pre>
 */
public final class AasEndpoints {

    private static final Pattern SHELL_URL = Pattern.compile("^(.+?)(/shells/[^/?#]+|/aas)$");
    private static final Pattern INTERFACE_VERSION = Pattern.compile("^AAS(?:-[A-Z]+)*-(\\d+)\\.(\\d+)$");

    private AasEndpoints() {
    }

    /**
     * Client for the shell of {@code descriptor}. Uses the first endpoint whose {@code interface} starts with
     * {@code AAS}, otherwise the first endpoint with an {@code href}.
     *
     * @param descriptor the shell descriptor, e.g. from a registry
     * @param auth       authentication for the shell's server, or {@code null}
     * @return an unrestricted client bound to the shell
     * @throws IllegalArgumentException if the descriptor has no endpoint with an {@code href}, or the {@code href}
     *                                  is not one of the supported forms
     */
    public static AasServiceClient forDescriptor(AssetAdministrationShellDescriptor descriptor,
                                                 AuthRequestInterceptor auth) {
        Objects.requireNonNull(descriptor, "descriptor");
        var endpoints = descriptor.getEndpoints() == null ? List.<Endpoint>of() : descriptor.getEndpoints();
        var endpoint = endpoints.stream()
                .filter(AasEndpoints::hasHref)
                .filter(e -> e.get_interface() != null && e.get_interface().toUpperCase(Locale.ROOT).startsWith("AAS"))
                .findFirst()
                .or(() -> endpoints.stream().filter(AasEndpoints::hasHref).findFirst())
                .orElseThrow(() -> new IllegalArgumentException(
                        "Shell descriptor " + descriptor.getId() + " has no endpoint with an href"));
        return forUrl(endpoint.getProtocolInformation().getHref(), apiVersion(endpoint.get_interface()), auth);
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
        Objects.requireNonNull(shellUrl, "shellUrl");
        Objects.requireNonNull(apiVersion, "apiVersion");
        var url = shellUrl.trim().replaceAll("/+$", "");
        var matcher = SHELL_URL.matcher(url);
        if (url.contains("?") || url.contains("#") || !matcher.matches()) {
            throw new IllegalArgumentException("Not a shell URL: '" + shellUrl
                    + "'; expected {root}/aas or {root}/shells/{id}");
        }
        var rootConfig = new AasClientConfig(matcher.group(1), auth, false, null, null, apiVersion, null);
        return AasServiceClient.boundTo(rootConfig, matcher.group(2), ActiveProfiles.unrestricted(apiVersion));
    }

    private static boolean hasHref(Endpoint endpoint) {
        return endpoint != null && endpoint.getProtocolInformation() != null
                && endpoint.getProtocolInformation().getHref() != null
                && !endpoint.getProtocolInformation().getHref().isBlank();
    }

    /** {@code AAS-3.0} → V3.0; anything else → the latest version. */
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
