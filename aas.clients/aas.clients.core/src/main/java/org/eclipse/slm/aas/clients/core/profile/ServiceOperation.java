package org.eclipse.slm.aas.clients.core.profile;

import org.eclipse.slm.aas.clients.core.version.ApiVersion;

/**
 * One API operation of a service (usually an enum constant per endpoint and HTTP method).
 */
public interface ServiceOperation {

    String name();

    /** The first API version that offers this operation. */
    default ApiVersion since() {
        return ApiVersion.V3_0;
    }
}
