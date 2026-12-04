package org.eclipse.slm.aas.clients.submodelservice;

import org.eclipse.slm.aas.clients.core.profile.ServiceOperation;

import java.util.Collections;
import java.util.EnumSet;
import java.util.Set;

/**
 * All operations of the Submodel Service Specification (named after the spec's operationIds). Every operation
 * exists since V3.0; {@code GET /description} is always allowed and therefore not listed.
 */
public enum SubmodelServiceOperation implements ServiceOperation {

    GET_SUBMODEL,
    PUT_SUBMODEL,
    PATCH_SUBMODEL,
    GET_SUBMODEL_METADATA,
    PATCH_SUBMODEL_METADATA,
    GET_SUBMODEL_VALUE,
    PATCH_SUBMODEL_VALUE,
    GET_SUBMODEL_REFERENCE,
    GET_SUBMODEL_PATH,
    GET_ALL_SUBMODEL_ELEMENTS,
    POST_SUBMODEL_ELEMENT,
    GET_ALL_SUBMODEL_ELEMENTS_METADATA,
    GET_ALL_SUBMODEL_ELEMENTS_VALUE,
    GET_ALL_SUBMODEL_ELEMENTS_REFERENCE,
    GET_ALL_SUBMODEL_ELEMENTS_PATH,
    GET_SUBMODEL_ELEMENT_BY_PATH,
    PUT_SUBMODEL_ELEMENT_BY_PATH,
    POST_SUBMODEL_ELEMENT_BY_PATH,
    PATCH_SUBMODEL_ELEMENT_BY_PATH,
    DELETE_SUBMODEL_ELEMENT_BY_PATH,
    GET_SUBMODEL_ELEMENT_BY_PATH_METADATA,
    PATCH_SUBMODEL_ELEMENT_BY_PATH_METADATA,
    GET_SUBMODEL_ELEMENT_BY_PATH_VALUE,
    PATCH_SUBMODEL_ELEMENT_BY_PATH_VALUE,
    GET_SUBMODEL_ELEMENT_BY_PATH_REFERENCE,
    GET_SUBMODEL_ELEMENT_BY_PATH_PATH,
    GET_FILE_BY_PATH,
    PUT_FILE_BY_PATH,
    DELETE_FILE_BY_PATH,
    INVOKE_OPERATION,
    INVOKE_OPERATION_VALUE_ONLY,
    INVOKE_OPERATION_ASYNC,
    INVOKE_OPERATION_ASYNC_VALUE_ONLY,
    GET_OPERATION_ASYNC_STATUS,
    GET_OPERATION_ASYNC_RESULT,
    GET_OPERATION_ASYNC_RESULT_VALUE_ONLY,
    GENERATE_SERIALIZATION_BY_IDS;

    /** SSP-001 (Full): every operation. */
    static final Set<SubmodelServiceOperation> FULL =
            Collections.unmodifiableSet(EnumSet.allOf(SubmodelServiceOperation.class));

    /** SSP-002 (Read): every GET except operation status and results. */
    static final Set<SubmodelServiceOperation> READ = Collections.unmodifiableSet(EnumSet.of(
            GET_SUBMODEL, GET_SUBMODEL_METADATA, GET_SUBMODEL_VALUE, GET_SUBMODEL_REFERENCE, GET_SUBMODEL_PATH,
            GET_ALL_SUBMODEL_ELEMENTS, GET_ALL_SUBMODEL_ELEMENTS_METADATA, GET_ALL_SUBMODEL_ELEMENTS_VALUE,
            GET_ALL_SUBMODEL_ELEMENTS_REFERENCE, GET_ALL_SUBMODEL_ELEMENTS_PATH,
            GET_SUBMODEL_ELEMENT_BY_PATH, GET_SUBMODEL_ELEMENT_BY_PATH_METADATA, GET_SUBMODEL_ELEMENT_BY_PATH_VALUE,
            GET_SUBMODEL_ELEMENT_BY_PATH_REFERENCE, GET_SUBMODEL_ELEMENT_BY_PATH_PATH,
            GET_FILE_BY_PATH, GENERATE_SERIALIZATION_BY_IDS));

    /** SSP-003 (Value): the submodel, its value and synchronous invocation. */
    static final Set<SubmodelServiceOperation> VALUE = Collections.unmodifiableSet(EnumSet.of(
            GET_SUBMODEL, GET_SUBMODEL_VALUE, INVOKE_OPERATION, INVOKE_OPERATION_VALUE_ONLY));
}
