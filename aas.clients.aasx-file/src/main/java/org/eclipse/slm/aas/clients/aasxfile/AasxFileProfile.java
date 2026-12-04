package org.eclipse.slm.aas.clients.aasxfile;

import org.eclipse.slm.aas.clients.core.profile.ServiceProfile;
import org.eclipse.slm.aas.clients.core.version.ApiVersion;

import java.util.Optional;
import java.util.Set;

/**
 * Profiles of the AASX File Server Service Specification (SwaggerHub
 * {@code Plattform_i40/AasxFileServerServiceSpecification}): SSP-001 Full (V3.0+) and SSP-002 Async upload (V3.2).
 * The V3.2 example profile list also names {@code 3/1/.../SSP-002}, but SwaggerHub has no such entry; it is not in
 * the catalog.
 */
public enum AasxFileProfile implements ServiceProfile {

    /** Full profile, V3.0. */
    SSP_001_V3_0(ApiVersion.V3_0, "SSP-001", AasxFileOperation.FULL),
    /** Full profile, V3.1. */
    SSP_001_V3_1(ApiVersion.V3_1, "SSP-001", AasxFileOperation.FULL),
    /** Full profile, V3.2. */
    SSP_001_V3_2(ApiVersion.V3_2, "SSP-001", AasxFileOperation.FULL),
    /** Async upload profile, V3.2: only {@code /packages-async}. */
    SSP_002_V3_2(ApiVersion.V3_2, "SSP-002", AasxFileOperation.ASYNC);

    public static final String SPECIFICATION_NAME = "AasxFileServerServiceSpecification";

    private final ApiVersion version;
    private final String profileId;
    private final Set<AasxFileOperation> operations;

    AasxFileProfile(ApiVersion version, String profileId, Set<AasxFileOperation> operations) {
        this.version = version;
        this.profileId = profileId;
        this.operations = operations;
    }

    @Override
    public ApiVersion version() {
        return version;
    }

    @Override
    public String specificationName() {
        return SPECIFICATION_NAME;
    }

    @Override
    public String profileId() {
        return profileId;
    }

    @Override
    public Set<AasxFileOperation> operations() {
        return operations;
    }

    /** The profile with this version and id, e.g. {@code (V3_2, "SSP-002")}. */
    public static Optional<AasxFileProfile> of(ApiVersion version, String profileId) {
        for (var profile : values()) {
            if (profile.version == version && profile.profileId.equals(profileId)) {
                return Optional.of(profile);
            }
        }
        return Optional.empty();
    }
}
