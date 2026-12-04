package org.eclipse.slm.aas.clients.core.profile;

import org.eclipse.slm.aas.core.profile.ServiceOperation;
import org.eclipse.slm.aas.core.version.ApiVersion;

public enum TestOperation implements ServiceOperation {
    READ(ApiVersion.V3_0),
    WRITE(ApiVersion.V3_0),
    QUERY(ApiVersion.V3_1);

    private final ApiVersion since;

    TestOperation(ApiVersion since) {
        this.since = since;
    }

    @Override
    public ApiVersion since() {
        return since;
    }
}
