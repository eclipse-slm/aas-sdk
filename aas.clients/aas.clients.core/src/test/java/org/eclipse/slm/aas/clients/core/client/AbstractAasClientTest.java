package org.eclipse.slm.aas.clients.core.client;

import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import org.eclipse.slm.aas.clients.core.auth.BearerTokenAuthRequestInterceptor;
import org.eclipse.slm.aas.clients.core.http.AasClientConfig;
import org.eclipse.slm.aas.clients.core.profile.ActiveProfiles;
import org.eclipse.slm.aas.clients.core.profile.DetectionFallback;
import org.eclipse.slm.aas.clients.core.profile.OperationNotSupportedByProfileException;
import org.eclipse.slm.aas.clients.core.profile.ProfileDetectionException;
import org.eclipse.slm.aas.clients.core.profile.ProfileSelection;
import org.eclipse.slm.aas.clients.core.profile.TestOperation;
import org.eclipse.slm.aas.clients.core.profile.TestProfile;
import org.eclipse.slm.aas.core.version.ApiVersion;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import java.time.Duration;
import java.util.List;

import static com.github.tomakehurst.wiremock.client.WireMock.*;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AbstractAasClientTest {

    @RegisterExtension
    static WireMockExtension wm = WireMockExtension.newInstance().options(wireMockConfig().dynamicPort()).build();

    static final class TestClient extends AbstractAasClient {
        TestClient(AasClientConfig config) {
            super(config, List.of(TestProfile.values()));
        }

        TestClient(AasClientConfig config, boolean adoptVersionOfOtherServices) {
            super(config, List.of(TestProfile.values()), adoptVersionOfOtherServices);
        }

        TestClient(AasClientConfig config, ActiveProfiles activeProfiles) {
            super(config, activeProfiles);
        }

        void write() {
            require(TestOperation.WRITE);
        }

        static Builder builder(String baseUrl) {
            return new Builder(baseUrl);
        }

        static final class Builder extends AbstractAasClientBuilder<TestProfile, Builder, TestClient> {
            Builder(String baseUrl) {
                super(baseUrl);
            }

            @Override
            protected Builder self() {
                return this;
            }

            @Override
            public TestClient build() {
                return new TestClient(config());
            }
        }
    }

    @Test
    void builderPassesAllSettings() {
        var auth = new BearerTokenAuthRequestInterceptor("x");
        var client = TestClient.builder(wm.baseUrl() + "/")
                .auth(auth)
                .connectTimeout(Duration.ofSeconds(1))
                .readTimeout(Duration.ofSeconds(2))
                .apiVersion(ApiVersion.V3_0)
                .disableSslCertificateValidation()
                .profile(TestProfile.READ_V3_0)
                .allowAllOperations()
                .build();

        assertThat(client.baseUrl()).isEqualTo(wm.baseUrl());
        assertThat(client.config().auth()).isSameAs(auth);
        assertThat(client.config().connectTimeout()).isEqualTo(Duration.ofSeconds(1));
        assertThat(client.config().readTimeout()).isEqualTo(Duration.ofSeconds(2));
        assertThat(client.config().disableSslCertificateValidation()).isTrue();
        assertThat(client.apiVersion()).isEqualTo(ApiVersion.V3_0);
        assertThat(client.activeProfiles().isUnrestricted()).isTrue();
        wm.verify(0, anyRequestedFor(anyUrl()));
    }

    @Test
    void explicitProfileRestrictsOperations() {
        var client = TestClient.builder(wm.baseUrl()).profile(TestProfile.READ_V3_0).build();

        assertThat(client.supports(TestOperation.READ)).isTrue();
        assertThat(client.supports(TestOperation.WRITE)).isFalse();
        assertThatThrownBy(client::write).isInstanceOf(OperationNotSupportedByProfileException.class);
    }

    @Test
    void detectProfileCallsDescriptionOnBuild() {
        wm.stubFor(get("/description").willReturn(okJson(
                "{\"profiles\":[\"https://admin-shell.io/aas/API/3/1/TestServiceSpecification/SSP-001\"]}")));

        var client = TestClient.builder(wm.baseUrl()).detectProfile().build();

        wm.verify(1, getRequestedFor(urlEqualTo("/description")));
        assertThat(client.activeProfiles().profiles()).containsExactly(TestProfile.FULL_V3_1);
        assertThat(client.apiVersion()).isEqualTo(ApiVersion.V3_1);
        assertThat(client.getDescription().profiles()).hasSize(1);
    }

    @Test
    void detectProfileTakesTheVersionOfOtherServicesProfilesWhenNoOwnProfileIsAnnounced() {
        wm.stubFor(get("/description").willReturn(okJson("{\"profiles\":["
                + "\"https://admin-shell.io/aas/API/3/0/AssetAdministrationShellRepositoryServiceSpecification/SSP-002\","
                + "\"https://admin-shell.io/aas/API/3/0/SubmodelRepositoryServiceSpecification/SSP-002\"]}")));

        var client = new TestClient(TestClient.builder(wm.baseUrl()).detectProfile(DetectionFallback.FAIL).config(), true);

        assertThat(client.activeProfiles().isUnrestricted()).isTrue();
        assertThat(client.apiVersion()).isEqualTo(ApiVersion.V3_0);
        client.write();
    }

    @Test
    void detectProfileFailsWithoutOptInWhenOnlyOtherServicesProfilesAreAnnounced() {
        wm.stubFor(get("/description").willReturn(okJson("{\"profiles\":["
                + "\"https://admin-shell.io/aas/API/3/0/SubmodelRepositoryServiceSpecification/SSP-002\"]}")));

        assertThatThrownBy(() -> TestClient.builder(wm.baseUrl()).detectProfile(DetectionFallback.FAIL).build())
                .isInstanceOf(ProfileDetectionException.class);
    }

    @Test
    void detectProfileWithFailFallback() {
        wm.stubFor(get("/description").willReturn(notFound()));

        assertThatThrownBy(() -> TestClient.builder(wm.baseUrl()).detectProfile(DetectionFallback.FAIL).build())
                .isInstanceOf(ProfileDetectionException.class)
                .hasMessageContaining("404");
    }

    @Test
    void detectProfileDefaultFallbackIsUnrestrictedOn404() {
        wm.stubFor(get("/description").willReturn(notFound()));

        var client = TestClient.builder(wm.baseUrl()).detectProfile().build();

        assertThat(client.activeProfiles().isUnrestricted()).isTrue();
    }

    @Test
    void preResolvedProfilesSkipResolution() {
        wm.stubFor(get("/description").willReturn(okJson(
                "{\"profiles\":[\"https://admin-shell.io/aas/API/3/1/TestServiceSpecification/SSP-001\"]}")));
        // Would trigger detection via /description if the profiles were resolved again
        var config = new AasClientConfig(wm.baseUrl(), null, false, null, null, null,
                new ProfileSelection.Detect(DetectionFallback.FAIL));
        var resolved = ActiveProfiles.of(ApiVersion.V3_0, List.of(TestProfile.READ_V3_0));

        var client = new TestClient(config, resolved);

        wm.verify(0, anyRequestedFor(anyUrl()));
        assertThat(client.activeProfiles()).isSameAs(resolved);
        assertThat(client.apiVersion()).isEqualTo(ApiVersion.V3_0);
        assertThat(client.config()).isSameAs(config);
        assertThat(client.supports(TestOperation.READ)).isTrue();
        assertThatThrownBy(client::write).isInstanceOf(OperationNotSupportedByProfileException.class);
        assertThat(client.getDescription().profiles()).hasSize(1);
    }

    @Test
    void preResolvedProfilesConstructorRejectsNull() {
        var config = new AasClientConfig(wm.baseUrl(), null, false, null, null, null, null);

        assertThatThrownBy(() -> new TestClient(config, (ActiveProfiles) null))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new TestClient(null, ActiveProfiles.unrestricted(ApiVersion.V3_0)))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    void explicitProfileWithMismatchedApiVersionFails() {
        assertThatThrownBy(() -> TestClient.builder(wm.baseUrl())
                .profile(TestProfile.READ_V3_0).apiVersion(ApiVersion.V3_1).build())
                .isInstanceOf(IllegalArgumentException.class);
    }
}
