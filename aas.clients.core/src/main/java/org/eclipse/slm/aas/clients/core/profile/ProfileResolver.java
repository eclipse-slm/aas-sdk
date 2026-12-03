package org.eclipse.slm.aas.clients.core.profile;

import org.eclipse.slm.aas.clients.core.description.ServiceDescription;
import org.eclipse.slm.aas.clients.core.version.ApiVersion;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.function.Supplier;

/** Turns a {@link ProfileSelection} into {@link ActiveProfiles}. */
public final class ProfileResolver {

    private static final Logger LOG = LoggerFactory.getLogger(ProfileResolver.class);

    private ProfileResolver() {
    }

    /**
     * @param selection          how to select profiles
     * @param configuredVersion  API version set by the user, or {@code null}
     * @param catalog            all profiles the client knows for its service
     * @param descriptionSupplier performs GET /description; only called for {@link ProfileSelection.Detect}
     */
    public static ActiveProfiles resolve(ProfileSelection selection,
                                         ApiVersion configuredVersion,
                                         List<? extends ServiceProfile> catalog,
                                         Supplier<ServiceDescription> descriptionSupplier) {
        return switch (selection) {
            case ProfileSelection.None none -> ActiveProfiles.unrestricted(orLatest(configuredVersion));
            case ProfileSelection.Explicit explicit ->
                    ActiveProfiles.of(versionOf(configuredVersion, explicit.profiles()), explicit.profiles());
            case ProfileSelection.Detect detect ->
                    detect(detect.fallback(), configuredVersion, catalog, descriptionSupplier);
        };
    }

    private static ActiveProfiles detect(DetectionFallback fallback,
                                         ApiVersion configuredVersion,
                                         List<? extends ServiceProfile> catalog,
                                         Supplier<ServiceDescription> descriptionSupplier) {
        List<ServiceProfile> matched = List.of();
        String failure;
        RuntimeException cause = null;
        try {
            var reported = descriptionSupplier.get().profiles();
            matched = reported.stream()
                    .map(ProfileUri::parse)
                    .flatMap(Optional::stream)
                    .flatMap(uri -> catalog.stream().filter(p -> p.matches(uri)))
                    .distinct()
                    .map(ServiceProfile.class::cast)
                    .toList();
            failure = "no known profile in GET /description, reported profiles: " + reported;
        } catch (RuntimeException e) {
            failure = "GET /description failed: " + e.getMessage();
            cause = e;
        }

        if (!matched.isEmpty()) {
            return ActiveProfiles.of(versionOf(configuredVersion, matched), matched);
        }
        if (fallback == DetectionFallback.FAIL) {
            throw new ProfileDetectionException("Profile detection failed: " + failure, cause);
        }
        LOG.warn("Profile detection failed ({}); allowing all operations", failure);
        return ActiveProfiles.unrestricted(orLatest(configuredVersion));
    }

    private static ApiVersion versionOf(ApiVersion configuredVersion, List<? extends ServiceProfile> profiles) {
        if (configuredVersion != null) {
            return configuredVersion;
        }
        return profiles.stream()
                .map(ServiceProfile::version)
                .max(Comparator.naturalOrder())
                .orElse(ApiVersion.latest());
    }

    private static ApiVersion orLatest(ApiVersion configuredVersion) {
        return configuredVersion != null ? configuredVersion : ApiVersion.latest();
    }
}
