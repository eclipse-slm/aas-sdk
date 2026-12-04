package org.eclipse.slm.aas.clients.shellrepository;

import org.eclipse.slm.aas.clients.core.profile.ServiceProfile;
import org.eclipse.slm.aas.clients.core.version.ApiVersion;
import org.eclipse.slm.aas.clients.shellservice.AasServiceOperation;
import org.eclipse.slm.aas.clients.shellservice.AasServiceProfile;
import org.eclipse.slm.aas.clients.shellservice.AasSuperpathProfile;
import org.eclipse.slm.aas.clients.submodelservice.SubmodelServiceOperation;
import org.eclipse.slm.aas.clients.submodelservice.SubmodelSuperpathProfile;

import java.util.Optional;
import java.util.Set;

/**
 * Profiles of the Asset Administration Shell Repository Service Specification (SwaggerHub
 * {@code Plattform_i40/AssetAdministrationShellRepositoryServiceSpecification}): SSP-001 Full, SSP-002 Read (V3.0+),
 * SSP-003 Query (V3.1+), SSP-004 Signature, SSP-005 Identifiable and SSP-006 History (V3.2).
 *
 * <p>{@link #operations()} are the repository's own operations; {@link #shellProfile()} is what the profile offers
 * below {@code /shells/{id}}, the AAS Service API (including its submodels).
 */
public enum AasRepositoryProfile implements ServiceProfile {

    /** Full profile, V3.0. */
    SSP_001_V3_0(ApiVersion.V3_0, "SSP-001", AasRepositoryOperation.FULL, AasServiceProfile.SSP_001_V3_0),
    /** Read profile, V3.0. */
    SSP_002_V3_0(ApiVersion.V3_0, "SSP-002", AasRepositoryOperation.READ, AasServiceProfile.SSP_002_V3_0),
    SSP_001_V3_1(ApiVersion.V3_1, "SSP-001", AasRepositoryOperation.FULL, AasServiceProfile.SSP_001_V3_1),
    SSP_002_V3_1(ApiVersion.V3_1, "SSP-002", AasRepositoryOperation.READ, AasServiceProfile.SSP_002_V3_1),
    /** Query profile, V3.1. */
    SSP_003_V3_1(ApiVersion.V3_1, "SSP-003", AasRepositoryOperation.QUERY, Set.of(), Set.of()),
    /** Full profile, V3.2; adds GET /shells/$recent-changes. */
    SSP_001_V3_2(ApiVersion.V3_2, "SSP-001", AasRepositoryOperation.FULL_V3_2, AasServiceProfile.SSP_001_V3_2),
    SSP_002_V3_2(ApiVersion.V3_2, "SSP-002", AasRepositoryOperation.READ, AasServiceProfile.SSP_002_V3_2),
    SSP_003_V3_2(ApiVersion.V3_2, "SSP-003", AasRepositoryOperation.QUERY, Set.of(), Set.of()),
    /** Signature profile, V3.2. */
    SSP_004_V3_2(ApiVersion.V3_2, "SSP-004", AasRepositoryOperation.SIGNATURE, Set.of(), Set.of()),
    /** Identifiable profile, V3.2. */
    SSP_005_V3_2(ApiVersion.V3_2, "SSP-005", AasRepositoryOperation.IDENTIFIABLE,
            AasRepositoryOperation.IDENTIFIABLE_SHELL, AasRepositoryOperation.IDENTIFIABLE_SUBMODEL),
    /** History profile, V3.2. */
    SSP_006_V3_2(ApiVersion.V3_2, "SSP-006", AasRepositoryOperation.HISTORY, Set.of(), Set.of());

    public static final String SPECIFICATION_NAME = "AssetAdministrationShellRepositoryServiceSpecification";

    private final ApiVersion version;
    private final String profileId;
    private final Set<AasRepositoryOperation> operations;
    private final ServiceProfile shellProfile;

    /** A profile whose {@code /shells/{id}} superpath is exactly an AAS Service profile. */
    AasRepositoryProfile(ApiVersion version, String profileId, Set<AasRepositoryOperation> operations,
                         AasServiceProfile shellProfile) {
        this.version = version;
        this.profileId = profileId;
        this.operations = operations;
        this.shellProfile = shellProfile;
    }

    /** A profile whose {@code /shells/{id}} superpath offers another set of operations. */
    AasRepositoryProfile(ApiVersion version, String profileId, Set<AasRepositoryOperation> operations,
                         Set<AasServiceOperation> shellOperations, Set<SubmodelServiceOperation> submodelOperations) {
        this.version = version;
        this.profileId = profileId;
        this.operations = operations;
        this.shellProfile = new AasSuperpathProfile(this, shellOperations,
                new SubmodelSuperpathProfile(this, submodelOperations));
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
    public Set<AasRepositoryOperation> operations() {
        return operations;
    }

    /**
     * The profile that applies below {@code /shells/{id}}: the AAS Service profile of the same version for Full
     * (SSP-001 → SSP-001) and Read (SSP-002 → SSP-002), whose operation sets (including the nested submodels) are
     * identical there; otherwise an {@link AasSuperpathProfile} with exactly the operations of this profile
     * (Identifiable), or none (Query, Signature, History).
     */
    public ServiceProfile shellProfile() {
        return shellProfile;
    }

    /** The profile with this version and id, e.g. {@code (V3_1, "SSP-002")}. */
    public static Optional<AasRepositoryProfile> of(ApiVersion version, String profileId) {
        for (var profile : values()) {
            if (profile.version == version && profile.profileId.equals(profileId)) {
                return Optional.of(profile);
            }
        }
        return Optional.empty();
    }
}
