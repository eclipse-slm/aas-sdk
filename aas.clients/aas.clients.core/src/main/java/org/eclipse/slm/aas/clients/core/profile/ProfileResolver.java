package org.eclipse.slm.aas.clients.core.profile;

import org.eclipse.slm.aas.core.profile.ServiceProfile;
import org.eclipse.slm.aas.core.profile.ProfileUri;
import org.eclipse.slm.aas.core.description.ServiceDescription;
import org.eclipse.slm.aas.core.version.ApiVersion;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.function.Supplier;

/**
 * Turns a {@link ProfileSelection} into {@link ActiveProfiles}.
 *
 * <p>Detection: the profiles of the client's own service in {@code GET /description} decide; if there are none, the
 * {@link DetectionFallback} applies. Only for clients whose service has no read profile in the IDTA specification
 * (the Concept Description Repository client), which opt in with {@code adoptVersionOfOtherServices}: when
 * {@code GET /description} lists none of the client's profiles but profiles of other services that all agree on one
 * API version (and the configured version, if any, is that version), the client is unrestricted for that version
 * and does not fall back.
 *
 * <p><b>Internal:</b> used by client implementations; not part of the public API and may change without notice.
 */
public final class ProfileResolver {

    private static final Logger LOG = LoggerFactory.getLogger(ProfileResolver.class);

    private ProfileResolver() {
    }

    /**
     * Resolves without taking the API version from other services' profiles; see
     * {@link #resolve(ProfileSelection, ApiVersion, List, boolean, Supplier)}.
     */
    public static ActiveProfiles resolve(ProfileSelection selection,
                                         ApiVersion configuredVersion,
                                         List<? extends ServiceProfile> catalog,
                                         Supplier<ServiceDescription> descriptionSupplier) {
        return resolve(selection, configuredVersion, catalog, false, descriptionSupplier);
    }

    /**
     * @param selection          how to select profiles
     * @param configuredVersion  API version set by the user, or {@code null}
     * @param catalog            all profiles the client knows for its service
     * @param adoptVersionOfOtherServices whether detection may take the API version from the profiles of other
     *                           services when none of this service's profiles is announced; only for services
     *                           without a read profile in the IDTA specification
     * @param descriptionSupplier performs GET /description; only called for {@link ProfileSelection.Detect}
     */
    public static ActiveProfiles resolve(ProfileSelection selection,
                                         ApiVersion configuredVersion,
                                         List<? extends ServiceProfile> catalog,
                                         boolean adoptVersionOfOtherServices,
                                         Supplier<ServiceDescription> descriptionSupplier) {
        Objects.requireNonNull(selection, "selection");
        Objects.requireNonNull(catalog, "catalog");
        Objects.requireNonNull(descriptionSupplier, "descriptionSupplier");
        return switch (selection) {
            case ProfileSelection.None none -> ActiveProfiles.unrestricted(orLatest(configuredVersion));
            case ProfileSelection.Explicit explicit -> explicit(explicit.profiles(), configuredVersion, catalog);
            case ProfileSelection.Detect detect ->
                    detect(detect.fallback(), configuredVersion, catalog, adoptVersionOfOtherServices,
                            descriptionSupplier);
        };
    }

    private static ActiveProfiles explicit(List<ServiceProfile> profiles,
                                           ApiVersion configuredVersion,
                                           List<? extends ServiceProfile> catalog) {
        for (var profile : profiles) {
            if (!catalog.contains(profile)) {
                throw new IllegalArgumentException("Profile " + profile.uri() + " is not supported by this client");
            }
        }
        var versions = profiles.stream().map(ServiceProfile::version).distinct().toList();
        if (versions.size() > 1) {
            throw new IllegalArgumentException("Explicit profiles must share one API version, but got " + versions);
        }
        var version = versions.get(0);
        if (configuredVersion != null && configuredVersion != version) {
            throw new IllegalArgumentException("Configured API version " + configuredVersion
                    + " does not match the version " + version + " of the explicit profiles");
        }
        return ActiveProfiles.of(version, profiles);
    }

    private static ActiveProfiles detect(DetectionFallback fallback,
                                         ApiVersion configuredVersion,
                                         List<? extends ServiceProfile> catalog,
                                         boolean adoptVersionOfOtherServices,
                                         Supplier<ServiceDescription> descriptionSupplier) {
        ServiceDescription description = null;
        String failure;
        RuntimeException cause = null;
        try {
            description = descriptionSupplier.get();
            failure = description == null ? "GET /description returned no description" : null;
        } catch (RuntimeException e) {
            failure = "GET /description failed: " + e.getMessage();
            cause = e;
        }
        if (description != null) {
            var reported = description.profiles();
            var matched = new ArrayList<ServiceProfile>();
            var announcedVersions = new LinkedHashSet<ApiVersion>();
            for (var raw : reported) {
                ProfileUri.parse(raw).ifPresent(uri -> announcedVersions.add(uri.version()));
                var found = ProfileUri.parse(raw)
                        .map(uri -> catalog.stream().filter(p -> p.matches(uri)).toList())
                        .orElse(List.of());
                if (found.isEmpty()) {
                    LOG.debug("Reported profile {} matches no known profile; ignored", raw);
                }
                for (var p : found) {
                    if (!matched.contains(p)) {
                        matched.add(p);
                    }
                }
            }
            ApiVersion version = configuredVersion != null ? configuredVersion
                    : matched.stream().map(ServiceProfile::version).max(Comparator.naturalOrder()).orElse(null);
            var kept = matched.stream().filter(p -> p.version() == version).toList();
            if (!kept.isEmpty()) {
                return ActiveProfiles.of(version, kept);
            }
            if (adoptVersionOfOtherServices && matched.isEmpty() && announcedVersions.size() == 1
                    && (configuredVersion == null || configuredVersion == announcedVersions.iterator().next())) {
                // The service announces profiles of other services only (e.g. a read-only Concept Description
                // Repository, for which the IDTA defines no read profile): take the API version from them.
                var announced = announcedVersions.iterator().next();
                LOG.debug("No profile of this service in GET /description; using API version {} of the other "
                        + "announced profiles {} and allowing all operations", announced, reported);
                return ActiveProfiles.unrestricted(announced);
            }
            failure = "no known profile" + (configuredVersion != null ? " for API version " + configuredVersion : "")
                    + " in GET /description, reported profiles: " + reported;
        }
        if (fallback == DetectionFallback.FAIL) {
            throw new ProfileDetectionException("Profile detection failed: " + failure, cause);
        }
        LOG.warn("Profile detection failed ({}); allowing all operations", failure);
        return ActiveProfiles.unrestricted(orLatest(configuredVersion));
    }

    private static ApiVersion orLatest(ApiVersion configuredVersion) {
        return configuredVersion != null ? configuredVersion : ApiVersion.latest();
    }
}
