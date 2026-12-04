package org.eclipse.slm.aas.core.profile;

import org.eclipse.slm.aas.core.version.ApiVersion;

import java.util.Collections;
import java.util.EnumSet;
import java.util.Set;

import static org.eclipse.slm.aas.core.profile.SubmodelServiceOperation.*;

/**
 * Operations of the Submodel Repository Service Specification that are not Submodel Service operations (named after
 * the spec's operationIds). The operations below {@code /submodels/{submodelIdentifier}} that the Submodel Service
 * also has are Submodel Service operations (see {@link SubmodelServiceOperation}), e.g. as exposed by the
 * SDK's {@code SubmodelRepositoryClient.submodel(String)}. {@code GET /description} is always allowed and therefore not
 * listed.
 *
 * <p>The V3.2 tables follow the published OpenAPI files of
 * {@code github.com/admin-shell-io/aas-specs-api} ({@code V3.2_SSP-00x.yaml}; tags v3.2.0 and v3.2.1 and
 * {@code main} are identical), not SwaggerHub: there {@code $recent-changes} is also part of Read, Template and
 * Read Template, and the Signature profile has only {@code GET $signed}.
 */
public enum SubmodelRepositoryOperation implements ServiceOperation {

    GET_ALL_SUBMODELS(ApiVersion.V3_0),
    GET_ALL_SUBMODELS_METADATA(ApiVersion.V3_0),
    GET_ALL_SUBMODELS_VALUE_ONLY(ApiVersion.V3_0),
    GET_ALL_SUBMODELS_REFERENCE(ApiVersion.V3_0),
    GET_ALL_SUBMODELS_PATH(ApiVersion.V3_0),
    POST_SUBMODEL(ApiVersion.V3_0),
    DELETE_SUBMODEL_BY_ID(ApiVersion.V3_0),
    GENERATE_SERIALIZATION_BY_IDS(ApiVersion.V3_0),
    /** POST /query/submodels (Query profile). */
    QUERY_SUBMODELS(ApiVersion.V3_1),
    /** GET /submodels/$recent-changes (Full profile, V3.2). */
    GET_ALL_SUBMODEL_RECENT_CHANGES(ApiVersion.V3_2),
    /** GET /submodels/{id}/$signed (Signature profile; the only operation of that profile). */
    GET_SUBMODEL_BY_ID_SIGNED(ApiVersion.V3_2),
    /** GET /submodels/{id}/$history (History profile). */
    GET_SUBMODEL_BY_ID_AND_DATE(ApiVersion.V3_2);

    /** SSP-001 Full, V3.0 and V3.1. */
    static final Set<SubmodelRepositoryOperation> FULL = Collections.unmodifiableSet(EnumSet.of(
            GET_ALL_SUBMODELS, GET_ALL_SUBMODELS_METADATA, GET_ALL_SUBMODELS_VALUE_ONLY, GET_ALL_SUBMODELS_REFERENCE,
            GET_ALL_SUBMODELS_PATH, POST_SUBMODEL, DELETE_SUBMODEL_BY_ID, GENERATE_SERIALIZATION_BY_IDS));

    /** SSP-001 Full, V3.2: adds GET /submodels/$recent-changes. */
    static final Set<SubmodelRepositoryOperation> FULL_V3_2 = with(FULL, GET_ALL_SUBMODEL_RECENT_CHANGES);

    /** SSP-002 Read, V3.0 and V3.1. */
    static final Set<SubmodelRepositoryOperation> READ = Collections.unmodifiableSet(EnumSet.of(
            GET_ALL_SUBMODELS, GET_ALL_SUBMODELS_METADATA, GET_ALL_SUBMODELS_VALUE_ONLY, GET_ALL_SUBMODELS_REFERENCE,
            GET_ALL_SUBMODELS_PATH, GENERATE_SERIALIZATION_BY_IDS));

    /** SSP-002 Read, V3.2: adds GET /submodels/$recent-changes. */
    static final Set<SubmodelRepositoryOperation> READ_V3_2 = with(READ, GET_ALL_SUBMODEL_RECENT_CHANGES);

    /** SSP-003 Template, V3.0 and V3.1: no {@code $reference} and {@code $path} of all submodels. */
    static final Set<SubmodelRepositoryOperation> TEMPLATE = Collections.unmodifiableSet(EnumSet.of(
            GET_ALL_SUBMODELS, GET_ALL_SUBMODELS_METADATA, GET_ALL_SUBMODELS_VALUE_ONLY, POST_SUBMODEL,
            DELETE_SUBMODEL_BY_ID, GENERATE_SERIALIZATION_BY_IDS));

    /** SSP-003 Template, V3.2: adds GET /submodels/$recent-changes. */
    static final Set<SubmodelRepositoryOperation> TEMPLATE_V3_2 = with(TEMPLATE, GET_ALL_SUBMODEL_RECENT_CHANGES);

    /** SSP-004 Read Template, V3.0 and V3.1. */
    static final Set<SubmodelRepositoryOperation> READ_TEMPLATE = Collections.unmodifiableSet(EnumSet.of(
            GET_ALL_SUBMODELS, GET_ALL_SUBMODELS_METADATA, GET_ALL_SUBMODELS_VALUE_ONLY,
            GENERATE_SERIALIZATION_BY_IDS));

    /** SSP-004 Read Template, V3.2: adds GET /submodels/$recent-changes. */
    static final Set<SubmodelRepositoryOperation> READ_TEMPLATE_V3_2 =
            with(READ_TEMPLATE, GET_ALL_SUBMODEL_RECENT_CHANGES);

    /** SSP-005 Query (V3.1+). */
    static final Set<SubmodelRepositoryOperation> QUERY = Collections.unmodifiableSet(EnumSet.of(QUERY_SUBMODELS));

    /** SSP-006 Signature (V3.2): only GET {@code $signed}. */
    static final Set<SubmodelRepositoryOperation> SIGNATURE = Collections.unmodifiableSet(EnumSet.of(
            GET_SUBMODEL_BY_ID_SIGNED));

    /** SSP-007 History (V3.2). */
    static final Set<SubmodelRepositoryOperation> HISTORY = Collections.unmodifiableSet(EnumSet.of(
            GET_SUBMODEL_BY_ID_AND_DATE));

    /**
     * Submodel Service operations below {@code /submodels/{id}} in the Template profile (SSP-003): everything except
     * {@code $value}, {@code $reference} and {@code $path} of the whole submodel, the {@code $value},
     * {@code $reference} and {@code $path} lists of all elements, and operation invocation.
     */
    static final Set<SubmodelServiceOperation> TEMPLATE_SUBMODEL = Collections.unmodifiableSet(EnumSet.of(
            GET_SUBMODEL, PUT_SUBMODEL, PATCH_SUBMODEL, GET_SUBMODEL_METADATA, PATCH_SUBMODEL_METADATA,
            GET_ALL_SUBMODEL_ELEMENTS, POST_SUBMODEL_ELEMENT, GET_ALL_SUBMODEL_ELEMENTS_METADATA,
            GET_SUBMODEL_ELEMENT_BY_PATH, POST_SUBMODEL_ELEMENT_BY_PATH, PUT_SUBMODEL_ELEMENT_BY_PATH,
            PATCH_SUBMODEL_ELEMENT_BY_PATH, DELETE_SUBMODEL_ELEMENT_BY_PATH,
            GET_SUBMODEL_ELEMENT_BY_PATH_METADATA, PATCH_SUBMODEL_ELEMENT_BY_PATH_METADATA,
            GET_SUBMODEL_ELEMENT_BY_PATH_VALUE, PATCH_SUBMODEL_ELEMENT_BY_PATH_VALUE,
            GET_SUBMODEL_ELEMENT_BY_PATH_REFERENCE, GET_SUBMODEL_ELEMENT_BY_PATH_PATH,
            GET_FILE_BY_PATH, PUT_FILE_BY_PATH, DELETE_FILE_BY_PATH,
            SubmodelServiceOperation.GENERATE_SERIALIZATION_BY_IDS));

    /** Submodel Service operations below {@code /submodels/{id}} in the Read Template profile (SSP-004). */
    static final Set<SubmodelServiceOperation> READ_TEMPLATE_SUBMODEL = Collections.unmodifiableSet(EnumSet.of(
            GET_SUBMODEL, GET_SUBMODEL_METADATA, GET_ALL_SUBMODEL_ELEMENTS, GET_ALL_SUBMODEL_ELEMENTS_METADATA,
            GET_SUBMODEL_ELEMENT_BY_PATH, GET_SUBMODEL_ELEMENT_BY_PATH_METADATA, GET_SUBMODEL_ELEMENT_BY_PATH_VALUE,
            GET_SUBMODEL_ELEMENT_BY_PATH_REFERENCE, GET_SUBMODEL_ELEMENT_BY_PATH_PATH, GET_FILE_BY_PATH,
            SubmodelServiceOperation.GENERATE_SERIALIZATION_BY_IDS));

    private static Set<SubmodelRepositoryOperation> with(Set<SubmodelRepositoryOperation> base,
            SubmodelRepositoryOperation added) {
        var result = EnumSet.copyOf(base);
        result.add(added);
        return Collections.unmodifiableSet(result);
    }

    private final ApiVersion since;

    SubmodelRepositoryOperation(ApiVersion since) {
        this.since = since;
    }

    @Override
    public ApiVersion since() {
        return since;
    }
}
