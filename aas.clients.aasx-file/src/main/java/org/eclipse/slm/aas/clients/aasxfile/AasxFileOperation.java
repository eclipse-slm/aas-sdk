package org.eclipse.slm.aas.clients.aasxfile;

import org.eclipse.slm.aas.clients.core.profile.ServiceOperation;
import org.eclipse.slm.aas.clients.core.version.ApiVersion;

import java.util.Collections;
import java.util.EnumSet;
import java.util.Set;

/**
 * Operations of the AASX File Server Service Specification (named after the spec's operationIds).
 * {@code GET /description} is always allowed and therefore not listed.
 */
public enum AasxFileOperation implements ServiceOperation {

    GET_ALL_AASX_PACKAGE_IDS(ApiVersion.V3_0),
    POST_AASX_PACKAGE(ApiVersion.V3_0),
    GET_AASX_BY_PACKAGE_ID(ApiVersion.V3_0),
    PUT_AASX_BY_PACKAGE_ID(ApiVersion.V3_0),
    DELETE_AASX_BY_PACKAGE_ID(ApiVersion.V3_0),
    /** POST /packages-async (Async profile, V3.2). */
    POST_ASYNC_AASX_PACKAGE(ApiVersion.V3_2),
    /** GET /packages-async/status/{handleId} (Async profile, V3.2). */
    GET_AASX_ASYNC_STATUS(ApiVersion.V3_2),
    /** GET /packages-async/results/{handleId} (Async profile, V3.2). */
    GET_AASX_ASYNC_RESULT(ApiVersion.V3_2);

    /** SSP-001 Full, V3.0 - V3.2. */
    static final Set<AasxFileOperation> FULL = Collections.unmodifiableSet(EnumSet.of(
            GET_ALL_AASX_PACKAGE_IDS, POST_AASX_PACKAGE, GET_AASX_BY_PACKAGE_ID, PUT_AASX_BY_PACKAGE_ID,
            DELETE_AASX_BY_PACKAGE_ID));

    /** SSP-002 Async upload (V3.2). */
    static final Set<AasxFileOperation> ASYNC = Collections.unmodifiableSet(EnumSet.of(
            POST_ASYNC_AASX_PACKAGE, GET_AASX_ASYNC_STATUS, GET_AASX_ASYNC_RESULT));

    private final ApiVersion since;

    AasxFileOperation(ApiVersion since) {
        this.since = since;
    }

    @Override
    public ApiVersion since() {
        return since;
    }
}
