package org.eclipse.slm.aas.clients.submodelregistry;

import org.eclipse.slm.aas.clients.core.profile.ServiceProfile;
import org.eclipse.slm.aas.clients.core.version.ApiVersion;

import java.util.Set;

/**
 * Profiles of the Submodel Registry Service Specification
 * (SwaggerHub {@code Plattform_i40/SubmodelRegistryServiceSpecification}).
 */
public enum SubmodelRegistryProfile implements ServiceProfile {

    /** Full profile, V3.0. */
    SSP_001_V3_0(ApiVersion.V3_0, "SSP-001", SubmodelRegistryOperation.FULL),
    /** Read profile, V3.0. */
    SSP_002_V3_0(ApiVersion.V3_0, "SSP-002", SubmodelRegistryOperation.READ),
    SSP_001_V3_1(ApiVersion.V3_1, "SSP-001", SubmodelRegistryOperation.FULL),
    SSP_002_V3_1(ApiVersion.V3_1, "SSP-002", SubmodelRegistryOperation.READ),
    /** Bulk profile, V3.1. */
    SSP_003_V3_1(ApiVersion.V3_1, "SSP-003", SubmodelRegistryOperation.BULK),
    /** Query profile, V3.1. */
    SSP_004_V3_1(ApiVersion.V3_1, "SSP-004", SubmodelRegistryOperation.QUERY),
    SSP_001_V3_2(ApiVersion.V3_2, "SSP-001", SubmodelRegistryOperation.FULL),
    SSP_002_V3_2(ApiVersion.V3_2, "SSP-002", SubmodelRegistryOperation.READ),
    SSP_003_V3_2(ApiVersion.V3_2, "SSP-003", SubmodelRegistryOperation.BULK),
    SSP_004_V3_2(ApiVersion.V3_2, "SSP-004", SubmodelRegistryOperation.QUERY);

    public static final String SPECIFICATION_NAME = "SubmodelRegistryServiceSpecification";

    private final ApiVersion version;
    private final String profileId;
    private final Set<SubmodelRegistryOperation> operations;

    SubmodelRegistryProfile(ApiVersion version, String profileId, Set<SubmodelRegistryOperation> operations) {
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
    public Set<SubmodelRegistryOperation> operations() {
        return operations;
    }
}
