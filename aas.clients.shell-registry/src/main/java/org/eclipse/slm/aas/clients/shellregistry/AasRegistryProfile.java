package org.eclipse.slm.aas.clients.shellregistry;

import org.eclipse.slm.aas.clients.core.profile.ServiceProfile;
import org.eclipse.slm.aas.clients.core.version.ApiVersion;

import java.util.Set;

/**
 * Profiles of the Asset Administration Shell Registry Service Specification
 * (SwaggerHub {@code Plattform_i40/AssetAdministrationShellRegistryServiceSpecification}).
 *
 * <p>SSP-001 Full, SSP-002 Read, SSP-003 Bulk (V3.1+), SSP-004 Query (V3.1+), SSP-005 Minimal Read (V3.1+).
 */
public enum AasRegistryProfile implements ServiceProfile {

    /** Full profile, V3.0. */
    SSP_001_V3_0(ApiVersion.V3_0, "SSP-001", AasRegistryOperation.FULL),
    /** Read profile, V3.0. */
    SSP_002_V3_0(ApiVersion.V3_0, "SSP-002", AasRegistryOperation.READ),
    SSP_001_V3_1(ApiVersion.V3_1, "SSP-001", AasRegistryOperation.FULL),
    SSP_002_V3_1(ApiVersion.V3_1, "SSP-002", AasRegistryOperation.READ),
    /** Bulk profile, V3.1. */
    SSP_003_V3_1(ApiVersion.V3_1, "SSP-003", AasRegistryOperation.BULK),
    /** Query profile, V3.1. */
    SSP_004_V3_1(ApiVersion.V3_1, "SSP-004", AasRegistryOperation.QUERY),
    /** Minimal read profile, V3.1. */
    SSP_005_V3_1(ApiVersion.V3_1, "SSP-005", AasRegistryOperation.MINIMAL_READ),
    /** Full profile, V3.2; adds GET /shell-descriptors/$recent-changes. */
    SSP_001_V3_2(ApiVersion.V3_2, "SSP-001", AasRegistryOperation.FULL_V3_2),
    SSP_002_V3_2(ApiVersion.V3_2, "SSP-002", AasRegistryOperation.READ),
    SSP_003_V3_2(ApiVersion.V3_2, "SSP-003", AasRegistryOperation.BULK),
    SSP_004_V3_2(ApiVersion.V3_2, "SSP-004", AasRegistryOperation.QUERY),
    SSP_005_V3_2(ApiVersion.V3_2, "SSP-005", AasRegistryOperation.MINIMAL_READ);

    public static final String SPECIFICATION_NAME = "AssetAdministrationShellRegistryServiceSpecification";

    private final ApiVersion version;
    private final String profileId;
    private final Set<AasRegistryOperation> operations;

    AasRegistryProfile(ApiVersion version, String profileId, Set<AasRegistryOperation> operations) {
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
    public Set<AasRegistryOperation> operations() {
        return operations;
    }
}
