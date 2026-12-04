package org.eclipse.slm.aas.clients.shellservice;

import org.eclipse.slm.aas.clients.core.profile.ServiceProfile;
import org.eclipse.slm.aas.clients.core.version.ApiVersion;
import org.eclipse.slm.aas.clients.submodelservice.SubmodelServiceProfile;

import java.util.Optional;
import java.util.Set;

/**
 * Profiles of the Asset Administration Shell Service Specification (SwaggerHub
 * {@code Plattform_i40/AssetAdministrationShellServiceSpecification}). The operation sets are the same in V3.0,
 * V3.1 and V3.2. Each profile includes the Submodel Service API under {@code /aas/submodels/{id}} with the
 * corresponding Submodel Service profile ({@link #submodelProfile()}).
 */
public enum AasServiceProfile implements ServiceProfile {

    /** Full profile, V3.0. */
    SSP_001_V3_0(ApiVersion.V3_0, "SSP-001", AasServiceOperation.FULL, SubmodelServiceProfile.SSP_001_V3_0),
    /** Read profile, V3.0. */
    SSP_002_V3_0(ApiVersion.V3_0, "SSP-002", AasServiceOperation.READ, SubmodelServiceProfile.SSP_002_V3_0),
    SSP_001_V3_1(ApiVersion.V3_1, "SSP-001", AasServiceOperation.FULL, SubmodelServiceProfile.SSP_001_V3_1),
    SSP_002_V3_1(ApiVersion.V3_1, "SSP-002", AasServiceOperation.READ, SubmodelServiceProfile.SSP_002_V3_1),
    SSP_001_V3_2(ApiVersion.V3_2, "SSP-001", AasServiceOperation.FULL, SubmodelServiceProfile.SSP_001_V3_2),
    SSP_002_V3_2(ApiVersion.V3_2, "SSP-002", AasServiceOperation.READ, SubmodelServiceProfile.SSP_002_V3_2);

    public static final String SPECIFICATION_NAME = "AssetAdministrationShellServiceSpecification";

    private final ApiVersion version;
    private final String profileId;
    private final Set<AasServiceOperation> operations;
    private final SubmodelServiceProfile submodelProfile;

    AasServiceProfile(ApiVersion version, String profileId, Set<AasServiceOperation> operations,
                      SubmodelServiceProfile submodelProfile) {
        this.version = version;
        this.profileId = profileId;
        this.operations = operations;
        this.submodelProfile = submodelProfile;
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
    public Set<AasServiceOperation> operations() {
        return operations;
    }

    /**
     * The Submodel Service profile that applies to {@code /aas/submodels/{id}}: SSP-001 (Full) for SSP-001 and
     * SSP-002 (Read) for SSP-002, in the same version.
     */
    public SubmodelServiceProfile submodelProfile() {
        return submodelProfile;
    }

    /** The profile with this version and id, e.g. {@code (V3_1, "SSP-002")}. */
    public static Optional<AasServiceProfile> of(ApiVersion version, String profileId) {
        for (var profile : values()) {
            if (profile.version == version && profile.profileId.equals(profileId)) {
                return Optional.of(profile);
            }
        }
        return Optional.empty();
    }
}
