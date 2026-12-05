package org.eclipse.slm.aas.server.remote;

import org.eclipse.slm.aas.core.version.ApiVersion;
import org.eclipse.slm.aas.server.core.endpoint.AasEndpoint;

/** Endpoints over {@link LocalProviders} for tests outside this package. */
public final class TestEndpoints {

    public static final String SHELL_A = LocalProviders.SHELL_A;
    public static final String SHELL_B = LocalProviders.SHELL_B;

    private TestEndpoints() {
    }

    /** {@code /api} (V3.0) with the local shells and submodels, no remote provider. */
    public static AasEndpoint local() {
        return AasEndpoint.builder("/api").apiVersion(ApiVersion.V3_0).shells(new LocalProviders.Shells())
                .submodels(new LocalProviders.Submodels()).build();
    }
}
