package org.eclipse.slm.aas.clients.shellregistry;

import org.eclipse.slm.aas.clients.core.profile.ServiceOperation;
import org.eclipse.slm.aas.clients.core.version.ApiVersion;

import java.util.Collections;
import java.util.EnumSet;
import java.util.Set;

/** All operations of the Asset Administration Shell Registry Service Specification. */
public enum AasRegistryOperation implements ServiceOperation {

    GET_ALL_SHELL_DESCRIPTORS(ApiVersion.V3_0),
    POST_SHELL_DESCRIPTOR(ApiVersion.V3_0),
    GET_SHELL_DESCRIPTOR_BY_ID(ApiVersion.V3_0),
    PUT_SHELL_DESCRIPTOR_BY_ID(ApiVersion.V3_0),
    DELETE_SHELL_DESCRIPTOR_BY_ID(ApiVersion.V3_0),
    /** GET /shell-descriptors/{aasIdentifier}/submodel-descriptors */
    GET_ALL_SUBMODEL_DESCRIPTORS(ApiVersion.V3_0),
    /** POST /shell-descriptors/{aasIdentifier}/submodel-descriptors */
    POST_SUBMODEL_DESCRIPTOR(ApiVersion.V3_0),
    GET_SUBMODEL_DESCRIPTOR_BY_ID(ApiVersion.V3_0),
    PUT_SUBMODEL_DESCRIPTOR_BY_ID(ApiVersion.V3_0),
    DELETE_SUBMODEL_DESCRIPTOR_BY_ID(ApiVersion.V3_0),
    /** GET /shell-descriptors/$recent-changes */
    GET_RECENTLY_CHANGED_SHELL_DESCRIPTORS(ApiVersion.V3_2),
    POST_BULK_SHELL_DESCRIPTORS(ApiVersion.V3_1),
    PUT_BULK_SHELL_DESCRIPTORS(ApiVersion.V3_1),
    DELETE_BULK_SHELL_DESCRIPTORS(ApiVersion.V3_1),
    GET_BULK_ASYNC_STATUS(ApiVersion.V3_1),
    GET_BULK_ASYNC_RESULT(ApiVersion.V3_1),
    QUERY_SHELL_DESCRIPTORS(ApiVersion.V3_1);

    /** SSP-001 in V3.0 and V3.1. */
    static final Set<AasRegistryOperation> FULL = Collections.unmodifiableSet(EnumSet.of(
            GET_ALL_SHELL_DESCRIPTORS, POST_SHELL_DESCRIPTOR, GET_SHELL_DESCRIPTOR_BY_ID,
            PUT_SHELL_DESCRIPTOR_BY_ID, DELETE_SHELL_DESCRIPTOR_BY_ID,
            GET_ALL_SUBMODEL_DESCRIPTORS, POST_SUBMODEL_DESCRIPTOR, GET_SUBMODEL_DESCRIPTOR_BY_ID,
            PUT_SUBMODEL_DESCRIPTOR_BY_ID, DELETE_SUBMODEL_DESCRIPTOR_BY_ID));

    /** SSP-001 in V3.2: adds GET /shell-descriptors/$recent-changes. */
    static final Set<AasRegistryOperation> FULL_V3_2 = Collections.unmodifiableSet(EnumSet.of(
            GET_ALL_SHELL_DESCRIPTORS, POST_SHELL_DESCRIPTOR, GET_SHELL_DESCRIPTOR_BY_ID,
            PUT_SHELL_DESCRIPTOR_BY_ID, DELETE_SHELL_DESCRIPTOR_BY_ID,
            GET_ALL_SUBMODEL_DESCRIPTORS, POST_SUBMODEL_DESCRIPTOR, GET_SUBMODEL_DESCRIPTOR_BY_ID,
            PUT_SUBMODEL_DESCRIPTOR_BY_ID, DELETE_SUBMODEL_DESCRIPTOR_BY_ID,
            GET_RECENTLY_CHANGED_SHELL_DESCRIPTORS));

    static final Set<AasRegistryOperation> READ = Collections.unmodifiableSet(EnumSet.of(
            GET_ALL_SHELL_DESCRIPTORS, GET_SHELL_DESCRIPTOR_BY_ID,
            GET_ALL_SUBMODEL_DESCRIPTORS, GET_SUBMODEL_DESCRIPTOR_BY_ID));

    static final Set<AasRegistryOperation> BULK = Collections.unmodifiableSet(EnumSet.of(
            POST_BULK_SHELL_DESCRIPTORS, PUT_BULK_SHELL_DESCRIPTORS, DELETE_BULK_SHELL_DESCRIPTORS,
            GET_BULK_ASYNC_STATUS, GET_BULK_ASYNC_RESULT));

    static final Set<AasRegistryOperation> QUERY = Collections.unmodifiableSet(EnumSet.of(
            QUERY_SHELL_DESCRIPTORS));

    static final Set<AasRegistryOperation> MINIMAL_READ = Collections.unmodifiableSet(EnumSet.of(
            GET_ALL_SHELL_DESCRIPTORS, GET_SHELL_DESCRIPTOR_BY_ID));

    private final ApiVersion since;

    AasRegistryOperation(ApiVersion since) {
        this.since = since;
    }

    @Override
    public ApiVersion since() {
        return since;
    }
}
