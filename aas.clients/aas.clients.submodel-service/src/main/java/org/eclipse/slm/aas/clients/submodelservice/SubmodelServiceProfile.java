package org.eclipse.slm.aas.clients.submodelservice;

import org.eclipse.slm.aas.clients.core.profile.ServiceProfile;
import org.eclipse.slm.aas.clients.core.version.ApiVersion;

import java.util.Optional;
import java.util.Set;

/**
 * Profiles of the Submodel Service Specification (SwaggerHub {@code Plattform_i40/SubmodelServiceSpecification}).
 * The operation sets are the same in V3.0, V3.1 and V3.2.
 */
public enum SubmodelServiceProfile implements ServiceProfile {

    /** Full profile, V3.0. */
    SSP_001_V3_0(ApiVersion.V3_0, "SSP-001", SubmodelServiceOperation.FULL),
    /** Read profile, V3.0. */
    SSP_002_V3_0(ApiVersion.V3_0, "SSP-002", SubmodelServiceOperation.READ),
    /** Value profile, V3.0. */
    SSP_003_V3_0(ApiVersion.V3_0, "SSP-003", SubmodelServiceOperation.VALUE),
    SSP_001_V3_1(ApiVersion.V3_1, "SSP-001", SubmodelServiceOperation.FULL),
    SSP_002_V3_1(ApiVersion.V3_1, "SSP-002", SubmodelServiceOperation.READ),
    SSP_003_V3_1(ApiVersion.V3_1, "SSP-003", SubmodelServiceOperation.VALUE),
    SSP_001_V3_2(ApiVersion.V3_2, "SSP-001", SubmodelServiceOperation.FULL),
    SSP_002_V3_2(ApiVersion.V3_2, "SSP-002", SubmodelServiceOperation.READ),
    SSP_003_V3_2(ApiVersion.V3_2, "SSP-003", SubmodelServiceOperation.VALUE);

    public static final String SPECIFICATION_NAME = "SubmodelServiceSpecification";

    private final ApiVersion version;
    private final String profileId;
    private final Set<SubmodelServiceOperation> operations;

    SubmodelServiceProfile(ApiVersion version, String profileId, Set<SubmodelServiceOperation> operations) {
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
    public Set<SubmodelServiceOperation> operations() {
        return operations;
    }

    /** The profile with this version and id, e.g. {@code (V3_1, "SSP-002")}. */
    public static Optional<SubmodelServiceProfile> of(ApiVersion version, String profileId) {
        for (var profile : values()) {
            if (profile.version == version && profile.profileId.equals(profileId)) {
                return Optional.of(profile);
            }
        }
        return Optional.empty();
    }
}
