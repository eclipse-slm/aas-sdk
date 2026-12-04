package org.eclipse.slm.aas.clients.aasxfile;

import org.eclipse.slm.aas.clients.core.version.ApiVersion;
import org.junit.jupiter.api.Test;

import java.util.Arrays;

import static org.assertj.core.api.Assertions.assertThat;
import static org.eclipse.slm.aas.clients.aasxfile.AasxFileOperation.*;
import static org.eclipse.slm.aas.clients.aasxfile.AasxFileProfile.*;

class AasxFileProfileTest {

    @Test
    void catalogHasEveryProfileOfEveryVersion() {
        assertThat(Arrays.stream(AasxFileProfile.values()).filter(p -> p.version() == ApiVersion.V3_0)).hasSize(1);
        assertThat(Arrays.stream(AasxFileProfile.values()).filter(p -> p.version() == ApiVersion.V3_1)).hasSize(1);
        assertThat(Arrays.stream(AasxFileProfile.values()).filter(p -> p.version() == ApiVersion.V3_2)).hasSize(2);
        assertThat(SSP_002_V3_2.uri())
                .isEqualTo("https://admin-shell.io/aas/API/3/2/AasxFileServerServiceSpecification/SSP-002");
        assertThat(of(ApiVersion.V3_1, "SSP-001")).contains(SSP_001_V3_1);
        assertThat(of(ApiVersion.V3_1, "SSP-002")).isEmpty();
    }

    @Test
    void operationCountsMatchSwaggerHub() {
        // SwaggerHub operation counts of the latest patch of each version, including GET /description
        assertThat(SSP_001_V3_0.operations()).hasSize(6 - 1);
        assertThat(SSP_001_V3_1.operations()).hasSize(6 - 1);
        assertThat(SSP_001_V3_2.operations()).hasSize(6 - 1);
        assertThat(SSP_002_V3_2.operations()).hasSize(4 - 1)
                .containsExactly(POST_ASYNC_AASX_PACKAGE, GET_AASX_ASYNC_STATUS, GET_AASX_ASYNC_RESULT);
        assertThat(POST_ASYNC_AASX_PACKAGE.since()).isEqualTo(ApiVersion.V3_2);
        assertThat(GET_AASX_BY_PACKAGE_ID.since()).isEqualTo(ApiVersion.V3_0);
    }
}
