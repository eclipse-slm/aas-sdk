package org.eclipse.slm.aas.clients.submodelrepository;

import org.eclipse.slm.aas.clients.core.profile.ServiceProfile;
import org.eclipse.slm.aas.clients.core.version.ApiVersion;
import org.eclipse.slm.aas.clients.submodelservice.SubmodelServiceOperation;
import org.eclipse.slm.aas.clients.submodelservice.SubmodelServiceProfile;
import org.eclipse.slm.aas.clients.submodelservice.SubmodelSuperpathProfile;

import java.util.Optional;
import java.util.Set;

/**
 * Profiles of the Submodel Repository Service Specification (SwaggerHub
 * {@code Plattform_i40/SubmodelRepositoryServiceSpecification}): SSP-001 Full, SSP-002 Read, SSP-003 Template,
 * SSP-004 Read Template (V3.0+), SSP-005 Query (V3.1+), SSP-006 Signature and SSP-007 History (V3.2).
 *
 * <p>{@link #operations()} are the repository's own operations; {@link #submodelProfile()} is what the profile
 * offers below {@code /submodels/{id}}, the Submodel Service API.
 */
public enum SubmodelRepositoryProfile implements ServiceProfile {

    /** Full profile, V3.0. */
    SSP_001_V3_0(ApiVersion.V3_0, "SSP-001", SubmodelRepositoryOperation.FULL, SubmodelServiceProfile.SSP_001_V3_0),
    /** Read profile, V3.0. */
    SSP_002_V3_0(ApiVersion.V3_0, "SSP-002", SubmodelRepositoryOperation.READ, SubmodelServiceProfile.SSP_002_V3_0),
    /** Template profile, V3.0. */
    SSP_003_V3_0(ApiVersion.V3_0, "SSP-003", SubmodelRepositoryOperation.TEMPLATE,
            SubmodelRepositoryOperation.TEMPLATE_SUBMODEL),
    /** Read Template profile, V3.0. */
    SSP_004_V3_0(ApiVersion.V3_0, "SSP-004", SubmodelRepositoryOperation.READ_TEMPLATE,
            SubmodelRepositoryOperation.READ_TEMPLATE_SUBMODEL),
    SSP_001_V3_1(ApiVersion.V3_1, "SSP-001", SubmodelRepositoryOperation.FULL, SubmodelServiceProfile.SSP_001_V3_1),
    SSP_002_V3_1(ApiVersion.V3_1, "SSP-002", SubmodelRepositoryOperation.READ, SubmodelServiceProfile.SSP_002_V3_1),
    SSP_003_V3_1(ApiVersion.V3_1, "SSP-003", SubmodelRepositoryOperation.TEMPLATE,
            SubmodelRepositoryOperation.TEMPLATE_SUBMODEL),
    SSP_004_V3_1(ApiVersion.V3_1, "SSP-004", SubmodelRepositoryOperation.READ_TEMPLATE,
            SubmodelRepositoryOperation.READ_TEMPLATE_SUBMODEL),
    /** Query profile, V3.1. */
    SSP_005_V3_1(ApiVersion.V3_1, "SSP-005", SubmodelRepositoryOperation.QUERY, Set.of()),
    /** Full profile, V3.2; adds GET /submodels/$recent-changes. */
    SSP_001_V3_2(ApiVersion.V3_2, "SSP-001", SubmodelRepositoryOperation.FULL_V3_2,
            SubmodelServiceProfile.SSP_001_V3_2),
    SSP_002_V3_2(ApiVersion.V3_2, "SSP-002", SubmodelRepositoryOperation.READ, SubmodelServiceProfile.SSP_002_V3_2),
    SSP_003_V3_2(ApiVersion.V3_2, "SSP-003", SubmodelRepositoryOperation.TEMPLATE,
            SubmodelRepositoryOperation.TEMPLATE_SUBMODEL),
    SSP_004_V3_2(ApiVersion.V3_2, "SSP-004", SubmodelRepositoryOperation.READ_TEMPLATE,
            SubmodelRepositoryOperation.READ_TEMPLATE_SUBMODEL),
    SSP_005_V3_2(ApiVersion.V3_2, "SSP-005", SubmodelRepositoryOperation.QUERY, Set.of()),
    /** Signature profile, V3.2. */
    SSP_006_V3_2(ApiVersion.V3_2, "SSP-006", SubmodelRepositoryOperation.SIGNATURE, Set.of()),
    /** History profile, V3.2. */
    SSP_007_V3_2(ApiVersion.V3_2, "SSP-007", SubmodelRepositoryOperation.HISTORY, Set.of());

    public static final String SPECIFICATION_NAME = "SubmodelRepositoryServiceSpecification";

    private final ApiVersion version;
    private final String profileId;
    private final Set<SubmodelRepositoryOperation> operations;
    private final ServiceProfile submodelProfile;

    /** A profile whose {@code /submodels/{id}} superpath is exactly a Submodel Service profile. */
    SubmodelRepositoryProfile(ApiVersion version, String profileId, Set<SubmodelRepositoryOperation> operations,
                              SubmodelServiceProfile submodelProfile) {
        this.version = version;
        this.profileId = profileId;
        this.operations = operations;
        this.submodelProfile = submodelProfile;
    }

    /** A profile whose {@code /submodels/{id}} superpath offers another set of Submodel Service operations. */
    SubmodelRepositoryProfile(ApiVersion version, String profileId, Set<SubmodelRepositoryOperation> operations,
                              Set<SubmodelServiceOperation> submodelOperations) {
        this.version = version;
        this.profileId = profileId;
        this.operations = operations;
        this.submodelProfile = new SubmodelSuperpathProfile(this, submodelOperations);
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
    public Set<SubmodelRepositoryOperation> operations() {
        return operations;
    }

    /**
     * The profile that applies below {@code /submodels/{id}}: the Submodel Service profile of the same version for
     * Full (SSP-001 → SSP-001) and Read (SSP-002 → SSP-002), whose operation sets are identical there; otherwise a
     * {@link SubmodelSuperpathProfile} with exactly the Submodel Service operations of this profile (Template and
     * Read Template), or none (Query, Signature, History).
     */
    public ServiceProfile submodelProfile() {
        return submodelProfile;
    }

    /** The profile with this version and id, e.g. {@code (V3_1, "SSP-002")}. */
    public static Optional<SubmodelRepositoryProfile> of(ApiVersion version, String profileId) {
        for (var profile : values()) {
            if (profile.version == version && profile.profileId.equals(profileId)) {
                return Optional.of(profile);
            }
        }
        return Optional.empty();
    }
}
