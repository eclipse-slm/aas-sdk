package org.eclipse.slm.aas.clients.submodelrepository;

import org.eclipse.slm.aas.clients.core.profile.ServiceOperation;
import org.eclipse.slm.aas.clients.core.version.ApiVersion;
import org.eclipse.slm.aas.clients.submodelservice.SubmodelServiceOperation;

import java.util.Collections;
import java.util.EnumSet;
import java.util.Set;

import static org.eclipse.slm.aas.clients.submodelservice.SubmodelServiceOperation.*;

/**
 * Operations of the Submodel Repository Service Specification that are not Submodel Service operations (named after
 * the spec's operationIds). The operations below {@code /submodels/{submodelIdentifier}} that the Submodel Service
 * also has are checked by the {@code SubmodelServiceClient} returned from
 * {@link SubmodelRepositoryClient#submodel(String)}. {@code GET /description} is always allowed and therefore not
 * listed.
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
    /** GET /submodels/{id}/$signed (Signature profile). */
    GET_SUBMODEL_BY_ID_SIGNED(ApiVersion.V3_2),
    /** PUT /submodels/{id}/$signed (Signature profile). */
    PUT_SUBMODEL_BY_ID_SIGNED(ApiVersion.V3_2),
    /** PATCH /submodels/{id}/$signed (Signature profile). */
    PATCH_SUBMODEL_BY_ID_SIGNED(ApiVersion.V3_2),
    /** DELETE /submodels/{id}/$signed (Signature profile). */
    DELETE_SUBMODEL_BY_ID_SIGNED(ApiVersion.V3_2),
    /** GET /submodels/{id}/$history (History profile). */
    GET_SUBMODEL_BY_ID_AND_DATE(ApiVersion.V3_2);

    /** SSP-001 Full, V3.0 and V3.1. */
    static final Set<SubmodelRepositoryOperation> FULL = Collections.unmodifiableSet(EnumSet.of(
            GET_ALL_SUBMODELS, GET_ALL_SUBMODELS_METADATA, GET_ALL_SUBMODELS_VALUE_ONLY, GET_ALL_SUBMODELS_REFERENCE,
            GET_ALL_SUBMODELS_PATH, POST_SUBMODEL, DELETE_SUBMODEL_BY_ID, GENERATE_SERIALIZATION_BY_IDS));

    /** SSP-001 Full, V3.2: adds GET /submodels/$recent-changes. */
    static final Set<SubmodelRepositoryOperation> FULL_V3_2 = with(FULL, GET_ALL_SUBMODEL_RECENT_CHANGES);

    /** SSP-002 Read. */
    static final Set<SubmodelRepositoryOperation> READ = Collections.unmodifiableSet(EnumSet.of(
            GET_ALL_SUBMODELS, GET_ALL_SUBMODELS_METADATA, GET_ALL_SUBMODELS_VALUE_ONLY, GET_ALL_SUBMODELS_REFERENCE,
            GET_ALL_SUBMODELS_PATH, GENERATE_SERIALIZATION_BY_IDS));

    /** SSP-003 Template: no {@code $reference} and {@code $path} of all submodels. */
    static final Set<SubmodelRepositoryOperation> TEMPLATE = Collections.unmodifiableSet(EnumSet.of(
            GET_ALL_SUBMODELS, GET_ALL_SUBMODELS_METADATA, GET_ALL_SUBMODELS_VALUE_ONLY, POST_SUBMODEL,
            DELETE_SUBMODEL_BY_ID, GENERATE_SERIALIZATION_BY_IDS));

    /** SSP-004 Read Template. */
    static final Set<SubmodelRepositoryOperation> READ_TEMPLATE = Collections.unmodifiableSet(EnumSet.of(
            GET_ALL_SUBMODELS, GET_ALL_SUBMODELS_METADATA, GET_ALL_SUBMODELS_VALUE_ONLY,
            GENERATE_SERIALIZATION_BY_IDS));

    /** SSP-005 Query (V3.1+). */
    static final Set<SubmodelRepositoryOperation> QUERY = Collections.unmodifiableSet(EnumSet.of(QUERY_SUBMODELS));

    /** SSP-006 Signature (V3.2). */
    static final Set<SubmodelRepositoryOperation> SIGNATURE = Collections.unmodifiableSet(EnumSet.of(
            GET_SUBMODEL_BY_ID_SIGNED, PUT_SUBMODEL_BY_ID_SIGNED, PATCH_SUBMODEL_BY_ID_SIGNED,
            DELETE_SUBMODEL_BY_ID_SIGNED));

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
