package org.eclipse.slm.aas.clients.core.profile;

import org.eclipse.slm.aas.core.profile.ServiceProfile;
import org.eclipse.slm.aas.core.profile.ServiceOperation;
import org.eclipse.slm.aas.core.version.ApiVersion;

import java.util.List;
import java.util.Objects;

/**
 * The API version and profiles a client works with. When unrestricted, every operation the API version
 * offers is allowed and the server decides.
 */
public final class ActiveProfiles {

    private final ApiVersion apiVersion;
    private final List<ServiceProfile> profiles;
    private final boolean unrestricted;

    private ActiveProfiles(ApiVersion apiVersion, List<ServiceProfile> profiles, boolean unrestricted) {
        this.apiVersion = Objects.requireNonNull(apiVersion, "apiVersion");
        this.profiles = profiles;
        this.unrestricted = unrestricted;
    }

    public static ActiveProfiles unrestricted(ApiVersion apiVersion) {
        return new ActiveProfiles(apiVersion, List.of(), true);
    }

    public static ActiveProfiles of(ApiVersion apiVersion, List<? extends ServiceProfile> profiles) {
        if (profiles == null || profiles.isEmpty()) {
            throw new IllegalArgumentException("At least one profile is required; use unrestricted() otherwise");
        }
        return new ActiveProfiles(apiVersion, List.copyOf(profiles), false);
    }

    public ApiVersion apiVersion() {
        return apiVersion;
    }

    public List<ServiceProfile> profiles() {
        return profiles;
    }

    public boolean isUnrestricted() {
        return unrestricted;
    }

    public boolean supports(ServiceOperation operation) {
        if (!apiVersion.isAtLeast(operation.since())) {
            return false;
        }
        return unrestricted || profiles.stream().anyMatch(p -> p.operations().contains(operation));
    }

    public void require(ServiceOperation operation) {
        if (!supports(operation)) {
            throw new OperationNotSupportedByProfileException(operation, apiVersion, profiles);
        }
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof ActiveProfiles that
                && unrestricted == that.unrestricted
                && apiVersion == that.apiVersion
                && profiles.equals(that.profiles);
    }

    @Override
    public int hashCode() {
        return Objects.hash(apiVersion, profiles, unrestricted);
    }

    @Override
    public String toString() {
        return "ActiveProfiles{apiVersion=" + apiVersion
                + (unrestricted ? ", unrestricted" : ", profiles=" + profiles.stream().map(ServiceProfile::uri).toList())
                + "}";
    }
}
