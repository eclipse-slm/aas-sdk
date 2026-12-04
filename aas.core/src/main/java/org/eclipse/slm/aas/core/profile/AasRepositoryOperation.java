package org.eclipse.slm.aas.core.profile;

import org.eclipse.slm.aas.core.version.ApiVersion;

import java.util.Collections;
import java.util.EnumSet;
import java.util.Set;

/**
 * Operations of the Asset Administration Shell Repository Service Specification that are not AAS Service or
 * Submodel Service operations (named after the spec's operationIds). The operations below
 * {@code /shells/{aasIdentifier}} are AAS Service operations (see {@link AasServiceOperation}), those below
 * {@code /shells/{aasIdentifier}/submodels/{submodelIdentifier}} are Submodel Service operations
 * (see {@link SubmodelServiceOperation}). {@code GET /description} is always allowed and therefore not listed.
 *
 * <p>The V3.1 and V3.2 tables follow the published OpenAPI files of {@code github.com/admin-shell-io/aas-specs-api}
 * ({@code V3.1_SSP-00x.yaml} on branch {@code IDTA-01002-3-1-4_final}, {@code V3.2_SSP-00x.yaml} on {@code main}),
 * not SwaggerHub: in V3.2 {@code $recent-changes} is also part of the Read profile.
 */
public enum AasRepositoryOperation implements ServiceOperation {

    GET_ALL_ASSET_ADMINISTRATION_SHELLS(ApiVersion.V3_0),
    GET_ALL_ASSET_ADMINISTRATION_SHELLS_REFERENCE(ApiVersion.V3_0),
    POST_ASSET_ADMINISTRATION_SHELL(ApiVersion.V3_0),
    DELETE_ASSET_ADMINISTRATION_SHELL_BY_ID(ApiVersion.V3_0),
    GENERATE_SERIALIZATION_BY_IDS(ApiVersion.V3_0),
    /** POST /query/shells (Query profile). */
    QUERY_ASSET_ADMINISTRATION_SHELLS(ApiVersion.V3_1),
    /** GET /shells/$recent-changes (Full and Read profiles, V3.2). */
    GET_ALL_ASSET_ADMINISTRATION_SHELLS_RECENT_CHANGES(ApiVersion.V3_2),
    /** GET /shells/{id}/$signed (Signature profile). */
    GET_ASSET_ADMINISTRATION_SHELL_BY_ID_SIGNED(ApiVersion.V3_2),
    /** GET /shells/{id}/$history (History profile). */
    GET_ASSET_ADMINISTRATION_SHELL_VERSION_BY_ID_AND_DATE(ApiVersion.V3_2);

    /** SSP-001 Full, V3.0 and V3.1. */
    static final Set<AasRepositoryOperation> FULL = Collections.unmodifiableSet(EnumSet.of(
            GET_ALL_ASSET_ADMINISTRATION_SHELLS, GET_ALL_ASSET_ADMINISTRATION_SHELLS_REFERENCE,
            POST_ASSET_ADMINISTRATION_SHELL, DELETE_ASSET_ADMINISTRATION_SHELL_BY_ID, GENERATE_SERIALIZATION_BY_IDS));

    /** SSP-001 Full, V3.2: adds GET /shells/$recent-changes. */
    static final Set<AasRepositoryOperation> FULL_V3_2 = with(FULL, GET_ALL_ASSET_ADMINISTRATION_SHELLS_RECENT_CHANGES);

    /** SSP-002 Read, V3.0 and V3.1. */
    static final Set<AasRepositoryOperation> READ = Collections.unmodifiableSet(EnumSet.of(
            GET_ALL_ASSET_ADMINISTRATION_SHELLS, GET_ALL_ASSET_ADMINISTRATION_SHELLS_REFERENCE,
            GENERATE_SERIALIZATION_BY_IDS));

    /** SSP-002 Read, V3.2: adds GET /shells/$recent-changes. */
    static final Set<AasRepositoryOperation> READ_V3_2 = with(READ, GET_ALL_ASSET_ADMINISTRATION_SHELLS_RECENT_CHANGES);

    /** SSP-003 Query (V3.1+). */
    static final Set<AasRepositoryOperation> QUERY = Collections.unmodifiableSet(EnumSet.of(
            QUERY_ASSET_ADMINISTRATION_SHELLS));

    /** SSP-004 Signature (V3.2). */
    static final Set<AasRepositoryOperation> SIGNATURE = Collections.unmodifiableSet(EnumSet.of(
            GET_ASSET_ADMINISTRATION_SHELL_BY_ID_SIGNED));

    /** SSP-005 Identifiable (V3.2): of the repository's own operations only DELETE /shells/{id}. */
    static final Set<AasRepositoryOperation> IDENTIFIABLE = Collections.unmodifiableSet(EnumSet.of(
            DELETE_ASSET_ADMINISTRATION_SHELL_BY_ID));

    /** SSP-006 History (V3.2). */
    static final Set<AasRepositoryOperation> HISTORY = Collections.unmodifiableSet(EnumSet.of(
            GET_ASSET_ADMINISTRATION_SHELL_VERSION_BY_ID_AND_DATE));

    /** AAS Service operations below {@code /shells/{id}} in the Identifiable profile: no {@code $reference}. */
    static final Set<AasServiceOperation> IDENTIFIABLE_SHELL = Collections.unmodifiableSet(EnumSet.of(
            AasServiceOperation.GET_ASSET_ADMINISTRATION_SHELL, AasServiceOperation.PUT_ASSET_ADMINISTRATION_SHELL,
            AasServiceOperation.GET_ASSET_INFORMATION, AasServiceOperation.PUT_ASSET_INFORMATION,
            AasServiceOperation.GET_THUMBNAIL, AasServiceOperation.PUT_THUMBNAIL, AasServiceOperation.DELETE_THUMBNAIL,
            AasServiceOperation.GET_ALL_SUBMODEL_REFERENCES, AasServiceOperation.POST_SUBMODEL_REFERENCE,
            AasServiceOperation.DELETE_SUBMODEL_REFERENCE, AasServiceOperation.DELETE_SUBMODEL_BY_ID));

    /** Submodel Service operations below {@code /shells/{id}/submodels/{id}} in the Identifiable profile. */
    static final Set<SubmodelServiceOperation> IDENTIFIABLE_SUBMODEL = Collections.unmodifiableSet(EnumSet.of(
            SubmodelServiceOperation.GET_SUBMODEL, SubmodelServiceOperation.PUT_SUBMODEL,
            SubmodelServiceOperation.GET_FILE_BY_PATH, SubmodelServiceOperation.PUT_FILE_BY_PATH,
            SubmodelServiceOperation.DELETE_FILE_BY_PATH));

    private static Set<AasRepositoryOperation> with(Set<AasRepositoryOperation> base, AasRepositoryOperation added) {
        var result = EnumSet.copyOf(base);
        result.add(added);
        return Collections.unmodifiableSet(result);
    }

    private final ApiVersion since;

    AasRepositoryOperation(ApiVersion since) {
        this.since = since;
    }

    @Override
    public ApiVersion since() {
        return since;
    }
}
