package org.eclipse.slm.aas.clients.conceptdescriptionrepository;

import org.eclipse.slm.aas.clients.core.profile.ProfileUri;
import org.eclipse.slm.aas.clients.core.profile.ServiceProfile;
import org.eclipse.slm.aas.clients.core.version.ApiVersion;

import java.util.Optional;
import java.util.Set;

/**
 * Profiles of the Concept Description Repository Service Specification (SwaggerHub
 * {@code Plattform_i40/ConceptDescriptionRepositoryServiceSpecification}): SSP-001 Full (V3.0+), SSP-002 Query
 * (V3.1+) and SSP-003 Signature (V3.2).
 *
 * <p>Profile detection also accepts the specification name {@value #BASYX_SPECIFICATION_NAME}, under which BaSyx
 * (milestone-15) reports this service, e.g.
 * {@code https://admin-shell.io/aas/API/3/0/ConceptDescriptionServiceSpecification/SSP-001}.
 */
public enum ConceptDescriptionRepositoryProfile implements ServiceProfile {

    /** Full profile, V3.0. */
    SSP_001_V3_0(ApiVersion.V3_0, "SSP-001", ConceptDescriptionRepositoryOperation.FULL),
    /** Full profile, V3.1. */
    SSP_001_V3_1(ApiVersion.V3_1, "SSP-001", ConceptDescriptionRepositoryOperation.FULL),
    /** Query profile, V3.1. */
    SSP_002_V3_1(ApiVersion.V3_1, "SSP-002", ConceptDescriptionRepositoryOperation.QUERY),
    /** Full profile, V3.2; adds GET /concept-descriptions/$recent-changes. */
    SSP_001_V3_2(ApiVersion.V3_2, "SSP-001", ConceptDescriptionRepositoryOperation.FULL_V3_2),
    /** Query profile, V3.2. */
    SSP_002_V3_2(ApiVersion.V3_2, "SSP-002", ConceptDescriptionRepositoryOperation.QUERY),
    /** Signature profile, V3.2. */
    SSP_003_V3_2(ApiVersion.V3_2, "SSP-003", ConceptDescriptionRepositoryOperation.SIGNATURE);

    public static final String SPECIFICATION_NAME = "ConceptDescriptionRepositoryServiceSpecification";

    /** The (wrong) specification name in the profile URIs of BaSyx milestone-15; accepted by profile detection. */
    public static final String BASYX_SPECIFICATION_NAME = "ConceptDescriptionServiceSpecification";

    private final ApiVersion version;
    private final String profileId;
    private final Set<ConceptDescriptionRepositoryOperation> operations;

    ConceptDescriptionRepositoryProfile(ApiVersion version, String profileId,
                                        Set<ConceptDescriptionRepositoryOperation> operations) {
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
    public Set<ConceptDescriptionRepositoryOperation> operations() {
        return operations;
    }

    /** Matches the URI of this profile, also under the specification name {@value #BASYX_SPECIFICATION_NAME}. */
    @Override
    public boolean matches(ProfileUri profileUri) {
        return version == profileUri.version()
                && profileId.equals(profileUri.profileId())
                && (SPECIFICATION_NAME.equals(profileUri.specificationName())
                        || BASYX_SPECIFICATION_NAME.equals(profileUri.specificationName()));
    }

    /** The profile with this version and id, e.g. {@code (V3_1, "SSP-002")}. */
    public static Optional<ConceptDescriptionRepositoryProfile> of(ApiVersion version, String profileId) {
        for (var profile : values()) {
            if (profile.version == version && profile.profileId.equals(profileId)) {
                return Optional.of(profile);
            }
        }
        return Optional.empty();
    }
}
