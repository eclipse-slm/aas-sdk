package org.eclipse.slm.aas.clients.core.http;

import org.eclipse.slm.aas.clients.core.auth.BearerTokenAuthRequestInterceptor;
import org.eclipse.slm.aas.clients.core.profile.ProfileSelection;
import org.eclipse.slm.aas.clients.core.version.ApiVersion;
import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AasClientConfigTest {

    @Test
    void withBaseUrlKeepsAllOtherSettings() {
        var auth = new BearerTokenAuthRequestInterceptor("t");
        var config = new AasClientConfig("http://host/api", auth, true, Duration.ofSeconds(3),
                Duration.ofSeconds(4), ApiVersion.V3_1, ProfileSelection.detect());

        var rebased = config.withBaseUrl("http://host/api/submodels/abc/");

        assertThat(rebased.baseUrl()).isEqualTo("http://host/api/submodels/abc");
        assertThat(rebased.auth()).isSameAs(auth);
        assertThat(rebased.disableSslCertificateValidation()).isTrue();
        assertThat(rebased.connectTimeout()).isEqualTo(Duration.ofSeconds(3));
        assertThat(rebased.readTimeout()).isEqualTo(Duration.ofSeconds(4));
        assertThat(rebased.apiVersion()).isEqualTo(ApiVersion.V3_1);
        assertThat(rebased.profileSelection()).isEqualTo(ProfileSelection.detect());
        assertThat(config.baseUrl()).isEqualTo("http://host/api");
        assertThatThrownBy(() -> config.withBaseUrl(" ")).isInstanceOf(IllegalArgumentException.class);
    }
}
