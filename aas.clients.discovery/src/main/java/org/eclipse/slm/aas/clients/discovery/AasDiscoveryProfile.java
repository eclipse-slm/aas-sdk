package org.eclipse.slm.aas.clients.discovery;

import org.eclipse.slm.aas.clients.core.profile.ServiceProfile;
import org.eclipse.slm.aas.clients.core.version.ApiVersion;

import java.util.Set;

/**
 * Profiles of the Discovery Service Specification (SwaggerHub {@code Plattform_i40/DiscoveryServiceSpecification}).
 *
 * <p>SSP-001 Full, SSP-002 Read (V3.1+). The V3.2 SSP-001 entry on SwaggerHub is mislabeled; V3.2 SSP-001 is
 * taken to equal V3.1.3 SSP-001.
 */
public enum AasDiscoveryProfile implements ServiceProfile {

    /** Full profile, V3.0. */
    SSP_001_V3_0(ApiVersion.V3_0, "SSP-001", AasDiscoveryOperation.FULL_V3_0),
    /** Full profile, V3.1; adds POST /lookup/shellsByAssetLink. */
    SSP_001_V3_1(ApiVersion.V3_1, "SSP-001", AasDiscoveryOperation.FULL),
    /** Read profile, V3.1. */
    SSP_002_V3_1(ApiVersion.V3_1, "SSP-002", AasDiscoveryOperation.READ),
    SSP_001_V3_2(ApiVersion.V3_2, "SSP-001", AasDiscoveryOperation.FULL),
    SSP_002_V3_2(ApiVersion.V3_2, "SSP-002", AasDiscoveryOperation.READ);

    public static final String SPECIFICATION_NAME = "DiscoveryServiceSpecification";

    private final ApiVersion version;
    private final String profileId;
    private final Set<AasDiscoveryOperation> operations;

    AasDiscoveryProfile(ApiVersion version, String profileId, Set<AasDiscoveryOperation> operations) {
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
    public Set<AasDiscoveryOperation> operations() {
        return operations;
    }
}
