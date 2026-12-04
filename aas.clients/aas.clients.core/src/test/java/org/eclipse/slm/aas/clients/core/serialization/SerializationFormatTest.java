package org.eclipse.slm.aas.clients.core.serialization;

import org.eclipse.slm.aas.clients.core.version.ApiVersion;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SerializationFormatTest {

    @Test
    void mediaTypesFollowTheApiVersion() {
        assertThat(SerializationFormat.JSON.mediaType(ApiVersion.V3_0)).isEqualTo("application/json");
        assertThat(SerializationFormat.XML.mediaType(ApiVersion.V3_2)).isEqualTo("application/xml");
        assertThat(SerializationFormat.AASX.mediaType(ApiVersion.V3_0))
                .isEqualTo("application/asset-administration-shell-package+xml");
        assertThat(SerializationFormat.AASX.mediaType(ApiVersion.V3_1))
                .isEqualTo("application/asset-administration-shell-package+xml");
        assertThat(SerializationFormat.AASX.mediaType(ApiVersion.V3_2)).isEqualTo("application/aas+zip");
        assertThatThrownBy(() -> SerializationFormat.JSON.mediaType(null)).isInstanceOf(NullPointerException.class);
    }
}
