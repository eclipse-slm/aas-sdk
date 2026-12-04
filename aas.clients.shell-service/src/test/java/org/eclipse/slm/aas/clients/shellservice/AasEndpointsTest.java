package org.eclipse.slm.aas.clients.shellservice;

import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import org.eclipse.digitaltwin.aas4j.v3.model.AssetAdministrationShellDescriptor;
import org.eclipse.digitaltwin.aas4j.v3.model.Endpoint;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultAssetAdministrationShellDescriptor;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultEndpoint;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultProtocolInformation;
import org.eclipse.slm.aas.clients.core.auth.AuthRequestInterceptor;
import org.eclipse.slm.aas.clients.core.auth.BearerTokenAuthRequestInterceptor;
import org.eclipse.slm.aas.clients.core.http.AasClientConfig;
import org.eclipse.slm.aas.clients.core.profile.ProfileSelection;
import org.eclipse.slm.aas.clients.core.version.ApiVersion;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import java.time.Duration;
import java.util.List;

import static com.github.tomakehurst.wiremock.client.WireMock.*;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.eclipse.slm.aas.clients.shellservice.Shells.*;

class AasEndpointsTest {

    @RegisterExtension
    static WireMockExtension wm = WireMockExtension.newInstance().options(wireMockConfig().dynamicPort()).build();

    @Test
    void bindsServiceAndRepositoryShells() {
        assertThat(AasEndpoints.forUrl("http://h/api/aas/", ApiVersion.V3_0, null).shellUrl())
                .isEqualTo("http://h/api/aas");
        var inRepository = AasEndpoints.forUrl("http://h/api/shells/QQ", ApiVersion.V3_1, null);
        assertThat(inRepository.baseUrl()).isEqualTo("http://h/api");
        assertThat(inRepository.shellUrl()).isEqualTo("http://h/api/shells/QQ");
        assertThat(inRepository.submodel(SUBMODEL_ID).submodelUrl())
                .isEqualTo("http://h/api/shells/QQ/submodels/" + SUBMODEL_ID_B64);
        assertThat(inRepository.activeProfiles().isUnrestricted()).isTrue();
        for (var url : List.of("http://h/shells", "http://h/shells/QQ/submodels/YQ", "http://h/aas?x=1", "/aas",
                "http://h/aas#x", "h/aas",
                // no superpath in the path: the host is never split
                "http://aas", "http://aas/", "https://shells", "http://h:1",
                // other schemes, no host, unparseable
                "ftp://h/aas", "file:///aas", "http:///aas", "mailto:a@b/aas", "http://h/a b/aas")) {
            assertThatThrownBy(() -> AasEndpoints.forUrl(url, ApiVersion.V3_0, null))
                    .as(url).isInstanceOf(IllegalArgumentException.class);
        }
    }

    @Test
    void acceptsUnderscoreHostNames() {
        var client = AasEndpoints.forUrl("http://aas_env/shells/QQ/aas", ApiVersion.V3_0, null);
        assertThat(client.baseUrl()).isEqualTo("http://aas_env/shells/QQ");
        assertThat(AasEndpoints.forUrl("http://my_svc:8081/aas", ApiVersion.V3_0, null).baseUrl())
                .isEqualTo("http://my_svc:8081");
        assertThat(AasEndpoints.forUrl("http://u:p@my_svc:8081/shells/QQ", ApiVersion.V3_0, null).baseUrl())
                .isEqualTo("http://u:p@my_svc:8081");
    }

    @Test
    void rejectsUnderscoreAuthoritiesThatAreNotServerBased() {
        for (var url : List.of("http://my_svc:/aas", "http://my_svc:x/aas", "http://my svc_/aas",
                "http://@/aas", "http://my_svc:8081/aas?x=1")) {
            assertThatThrownBy(() -> AasEndpoints.forUrl(url, ApiVersion.V3_0, null))
                    .as(url).isInstanceOf(IllegalArgumentException.class);
        }
    }

    @Test
    void schemeIsCaseInsensitiveAndPathPrefixMayLookLikeASuperpath() {
        assertThat(AasEndpoints.forUrl("HTTPS://h/aas", ApiVersion.V3_0, null).baseUrl()).isEqualTo("https://h");
        // only the end of the path is the superpath: an AAS Service below the prefix /shells/QQ
        var service = AasEndpoints.forUrl("http://h/shells/QQ/aas", ApiVersion.V3_0, null);
        assertThat(service.baseUrl()).isEqualTo("http://h/shells/QQ");
        assertThat(service.shellUrl()).isEqualTo("http://h/shells/QQ/aas");
    }

    @Test
    void urlWithConfigTemplateKeepsItsSettings() {
        var auth = new BearerTokenAuthRequestInterceptor("t0k");
        var template = new AasClientConfig("http://ignored", auth, true, Duration.ofSeconds(3), Duration.ofSeconds(4),
                ApiVersion.V3_1, ProfileSelection.explicit(List.of(AasServiceProfile.SSP_002_V3_1)));

        var client = AasEndpoints.forUrl("http://h/x/shells/QQ", template);

        assertThat(client.baseUrl()).isEqualTo("http://h/x");
        assertThat(client.shellUrl()).isEqualTo("http://h/x/shells/QQ");
        assertThat(client.config().auth()).isSameAs(auth);
        assertThat(client.config().disableSslCertificateValidation()).isTrue();
        assertThat(client.config().connectTimeout()).isEqualTo(Duration.ofSeconds(3));
        assertThat(client.config().readTimeout()).isEqualTo(Duration.ofSeconds(4));
        assertThat(client.apiVersion()).isEqualTo(ApiVersion.V3_1);
        assertThat(client.activeProfiles().isUnrestricted()).isTrue();
        var withoutVersion = new AasClientConfig("http://ignored", null, false, null, null, null, null);
        assertThat(AasEndpoints.forUrl("http://h/aas", withoutVersion).apiVersion()).isEqualTo(ApiVersion.latest());
    }

    @Test
    void descriptorWithConfigTemplateTakesVersionFromInterfaceThenTemplate() {
        wm.stubFor(get("/repo/shells/QQ").willReturn(okJson(shellJson(SHELL_ID, "shell"))));
        var template = new AasClientConfig("http://ignored", new BearerTokenAuthRequestInterceptor("t0k"), false,
                null, Duration.ofSeconds(7), ApiVersion.V3_1, null);

        var client = AasEndpoints.forDescriptor(descriptor(endpoint("AAS-3.0", wm.baseUrl() + "/repo/shells/QQ")),
                template);
        var noVersion = AasEndpoints.forDescriptor(descriptor(endpoint(null, "http://h/aas")), template);

        assertThat(client.getAssetAdministrationShell().getId()).isEqualTo(SHELL_ID);
        assertThat(client.apiVersion()).isEqualTo(ApiVersion.V3_0);
        assertThat(client.config().readTimeout()).isEqualTo(Duration.ofSeconds(7));
        assertThat(noVersion.apiVersion()).isEqualTo(ApiVersion.V3_1);
        wm.verify(getRequestedFor(urlEqualTo("/repo/shells/QQ")).withHeader("Authorization", equalTo("Bearer t0k")));
    }

    @Test
    void onlyAasAndAasRepositoryInterfacesArePreferred() {
        var client = AasEndpoints.forDescriptor(descriptor(
                endpoint("AAS-REGISTRY-3.0", "http://registry/shells/QQ"),
                endpoint("AAS-DISCOVERY-3.0", "http://discovery/shells/QQ"),
                endpoint("AASX-FILE-3.0", "http://files/shells/QQ"),
                endpoint("aas-repository-3.1.1", "http://repo/shells/QQ")), (AuthRequestInterceptor) null);

        assertThat(client.shellUrl()).isEqualTo("http://repo/shells/QQ");
        assertThat(client.apiVersion()).isEqualTo(ApiVersion.V3_1);
    }

    @Test
    void interfaceVersionMayHaveAPatchComponent() {
        assertThat(AasEndpoints.apiVersion("AAS-3.0.1")).isEqualTo(ApiVersion.V3_0);
        assertThat(AasEndpoints.apiVersion("AAS-REPOSITORY-3.2.0")).isEqualTo(ApiVersion.V3_2);
        assertThat(AasEndpoints.apiVersion("AAS-3.1.2.4")).isEqualTo(ApiVersion.latest());
        assertThat(AasEndpoints.apiVersion("AAS-REGISTRY-3.0")).isEqualTo(ApiVersion.latest());
        assertThat(AasEndpoints.apiVersion("AAS-DISCOVERY-3.0")).isEqualTo(ApiVersion.latest());
    }

    @Test
    void descriptorPrefersAasInterfaceAndTakesItsVersion() {
        wm.stubFor(get("/repo/shells/QQ").willReturn(okJson(shellJson(SHELL_ID, "shell"))));
        var descriptor = descriptor(
                endpoint("SUBMODEL-3.1", "http://other/submodels/YQ"),
                endpoint("AAS-3.0", wm.baseUrl() + "/repo/shells/QQ"));

        var client = AasEndpoints.forDescriptor(descriptor, new BearerTokenAuthRequestInterceptor("t0k"));

        assertThat(client.getAssetAdministrationShell().getId()).isEqualTo(SHELL_ID);
        assertThat(client.apiVersion()).isEqualTo(ApiVersion.V3_0);
        assertThat(AasEndpoints.apiVersion("AAS-REPOSITORY-3.1")).isEqualTo(ApiVersion.V3_1);
        assertThat(AasEndpoints.apiVersion(null)).isEqualTo(ApiVersion.latest());
        assertThatThrownBy(() -> AasEndpoints.forDescriptor(descriptor(), (AuthRequestInterceptor) null))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining(SHELL_ID);
        wm.verify(getRequestedFor(urlEqualTo("/repo/shells/QQ")).withHeader("Authorization", equalTo("Bearer t0k")));
    }

    private static AssetAdministrationShellDescriptor descriptor(Endpoint... endpoints) {
        return new DefaultAssetAdministrationShellDescriptor.Builder().id(SHELL_ID).endpoints(List.of(endpoints))
                .build();
    }

    private static Endpoint endpoint(String iface, String href) {
        return new DefaultEndpoint.Builder()._interface(iface)
                .protocolInformation(new DefaultProtocolInformation.Builder().href(href).build())
                .build();
    }
}
