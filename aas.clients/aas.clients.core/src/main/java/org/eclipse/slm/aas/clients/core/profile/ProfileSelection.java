package org.eclipse.slm.aas.clients.core.profile;

import org.eclipse.slm.aas.core.profile.ServiceProfile;

import java.util.List;
import java.util.Objects;

/** How a client determines its active profiles. */
public sealed interface ProfileSelection {

    /** No restriction: every operation of the API version is allowed. */
    record None() implements ProfileSelection {
    }

    /** The given profiles apply. */
    record Explicit(List<ServiceProfile> profiles) implements ProfileSelection {
        public Explicit {
            if (profiles == null || profiles.isEmpty()) {
                throw new IllegalArgumentException("At least one profile is required");
            }
            profiles = List.copyOf(profiles);
        }
    }

    /** Profiles are read from GET /description when the client is built. */
    record Detect(DetectionFallback fallback) implements ProfileSelection {
        public Detect {
            Objects.requireNonNull(fallback, "fallback");
        }
    }

    static ProfileSelection none() {
        return new None();
    }

    static ProfileSelection explicit(List<? extends ServiceProfile> profiles) {
        return new Explicit(profiles == null ? null : List.copyOf(profiles));
    }

    static ProfileSelection detect() {
        return new Detect(DetectionFallback.ALLOW_ALL_WITH_WARNING);
    }

    static ProfileSelection detect(DetectionFallback fallback) {
        return new Detect(fallback);
    }
}
