package org.eclipse.slm.aas.clients.submodelregistry;

import org.eclipse.slm.aas.clients.core.profile.ServiceOperation;
import org.eclipse.slm.aas.clients.core.version.ApiVersion;

import java.util.Collections;
import java.util.EnumSet;
import java.util.Set;

/** All operations of the Submodel Registry Service Specification. */
public enum SubmodelRegistryOperation implements ServiceOperation {

    GET_ALL_SUBMODEL_DESCRIPTORS(ApiVersion.V3_0),
    POST_SUBMODEL_DESCRIPTOR(ApiVersion.V3_0),
    GET_SUBMODEL_DESCRIPTOR_BY_ID(ApiVersion.V3_0),
    PUT_SUBMODEL_DESCRIPTOR_BY_ID(ApiVersion.V3_0),
    DELETE_SUBMODEL_DESCRIPTOR_BY_ID(ApiVersion.V3_0),
    POST_BULK_SUBMODEL_DESCRIPTORS(ApiVersion.V3_1),
    PUT_BULK_SUBMODEL_DESCRIPTORS(ApiVersion.V3_1),
    DELETE_BULK_SUBMODEL_DESCRIPTORS(ApiVersion.V3_1),
    GET_BULK_ASYNC_STATUS(ApiVersion.V3_1),
    GET_BULK_ASYNC_RESULT(ApiVersion.V3_1),
    QUERY_SUBMODEL_DESCRIPTORS(ApiVersion.V3_1);

    static final Set<SubmodelRegistryOperation> FULL = Collections.unmodifiableSet(EnumSet.of(
            GET_ALL_SUBMODEL_DESCRIPTORS, POST_SUBMODEL_DESCRIPTOR, GET_SUBMODEL_DESCRIPTOR_BY_ID,
            PUT_SUBMODEL_DESCRIPTOR_BY_ID, DELETE_SUBMODEL_DESCRIPTOR_BY_ID));

    static final Set<SubmodelRegistryOperation> READ = Collections.unmodifiableSet(EnumSet.of(
            GET_ALL_SUBMODEL_DESCRIPTORS, GET_SUBMODEL_DESCRIPTOR_BY_ID));

    static final Set<SubmodelRegistryOperation> BULK = Collections.unmodifiableSet(EnumSet.of(
            POST_BULK_SUBMODEL_DESCRIPTORS, PUT_BULK_SUBMODEL_DESCRIPTORS, DELETE_BULK_SUBMODEL_DESCRIPTORS,
            GET_BULK_ASYNC_STATUS, GET_BULK_ASYNC_RESULT));

    static final Set<SubmodelRegistryOperation> QUERY = Collections.unmodifiableSet(EnumSet.of(
            QUERY_SUBMODEL_DESCRIPTORS));

    private final ApiVersion since;

    SubmodelRegistryOperation(ApiVersion since) {
        this.since = since;
    }

    @Override
    public ApiVersion since() {
        return since;
    }
}
