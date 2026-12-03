package org.eclipse.slm.aas.clients.core.profile;

import org.eclipse.slm.aas.clients.core.version.ApiVersion;

import java.util.Optional;
import java.util.regex.Pattern;

/**
 * A parsed IDTA service profile URI, e.g.
 * {@code https://admin-shell.io/aas/API/3/0/SubmodelRegistryServiceSpecification/SSP-001}.
 */
public record ProfileUri(ApiVersion version, String specificationName, String profileId) {

    private static final Pattern PATTERN = Pattern.compile(
            "^(?i:https?://admin-shell\\.io)/aas/API/(\\d{1,3})/(\\d{1,3})/([A-Za-z0-9]+)/(SSP-\\d+)/?$");

    public static Optional<ProfileUri> parse(String uri) {
        if (uri == null) {
            return Optional.empty();
        }
        var matcher = PATTERN.matcher(uri.trim());
        if (!matcher.matches()) {
            return Optional.empty();
        }
        var major = Integer.parseInt(matcher.group(1));
        var minor = Integer.parseInt(matcher.group(2));
        return ApiVersion.of(major, minor)
                .map(version -> new ProfileUri(version, matcher.group(3), matcher.group(4)));
    }
}
