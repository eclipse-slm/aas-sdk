package org.eclipse.slm.aas.clients.submodelservice;

import org.eclipse.slm.aas.core.profile.SubmodelServiceProfile;
import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import org.eclipse.digitaltwin.aas4j.v3.model.SubmodelDescriptor;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultEndpoint;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultProtocolInformation;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultSubmodelDescriptor;
import org.eclipse.slm.aas.clients.core.auth.AuthRequestInterceptor;
import org.eclipse.slm.aas.clients.core.auth.BearerTokenAuthRequestInterceptor;
import org.eclipse.slm.aas.clients.core.http.AasClientConfig;
import org.eclipse.slm.aas.clients.core.profile.ProfileSelection;
import org.eclipse.slm.aas.core.version.ApiVersion;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import java.time.Duration;
import java.util.List;

import static com.github.tomakehurst.wiremock.client.WireMock.*;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SubmodelEndpointsTest {

    @RegisterExtension
    static WireMockExtension wm = WireMockExtension.newInstance().options(wireMockConfig().dynamicPort()).build();

    @Test
    void bindsEveryEndpointFormBelowItsRoot() {
        assertThat(SubmodelEndpoints.forUrl("http://h:1/api/submodel", ApiVersion.V3_0, null).submodelUrl())
                .isEqualTo("http://h:1/api/submodel");
        assertThat(SubmodelEndpoints.forUrl("http://h:1/api/submodels/YQ/", ApiVersion.V3_0, null).submodelUrl())
                .isEqualTo("http://h:1/api/submodels/YQ");
        assertThat(SubmodelEndpoints.forUrl("http://h:1/aas/submodels/YQ", ApiVersion.V3_0, null).baseUrl())
                .isEqualTo("http://h:1");
        var nested = SubmodelEndpoints.forUrl("http://h:1/x/shells/QQ/submodels/YQ", ApiVersion.V3_1, null);
        assertThat(nested.baseUrl()).isEqualTo("http://h:1/x");
        assertThat(nested.submodelUrl()).isEqualTo("http://h:1/x/shells/QQ/submodels/YQ");
        assertThat(nested.activeProfiles().isUnrestricted()).isTrue();
        assertThat(nested.apiVersion()).isEqualTo(ApiVersion.V3_1);
    }

    @Test
    void rejectsUnderscoreHostNamesWithAClearMessage() {
        for (var url : List.of("http://my_svc:8081/submodel", "http://u:p@sub_env.local/submodels/YQ")) {
            assertThatThrownBy(() -> SubmodelEndpoints.forUrl(url, ApiVersion.V3_0, null))
                    .as(url).isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("not a valid RFC 1123 host name").hasMessageContaining(url);
        }
    }

    @Test
    void rejectsUnderscoreAuthoritiesThatAreNotServerBased() {
        for (var url : List.of("http://my_svc:/submodel", "http://my_svc:x/submodel", "http://my svc_/submodel",
                "http://my_svc:8081?x=1", "http://@/submodel", "http://my_svc:8081/submodel?x=1")) {
            assertThatThrownBy(() -> SubmodelEndpoints.forUrl(url, ApiVersion.V3_0, null))
                    .as(url).isInstanceOf(IllegalArgumentException.class);
        }
    }

    @Test
    void rejectsUrlsThatAreNotASubmodel() {
        for (var url : List.of("http://h/shells/QQ", "http://h/submodels", "http://h/submodels/YQ/submodel-elements/P",
                "http://h/submodels/YQ?level=core", "http://h/submodel#x", "/submodel", "h/submodel",
                // no superpath in the path: the host is never split
                "http://submodel", "http://submodel/", "https://submodels", "http://h:1",
                // other schemes, no host, unparseable
                "ftp://h/submodel", "file:///submodel", "http:///submodel", "mailto:a@b/submodel",
                "http://h/sub model/submodel")) {
            assertThatThrownBy(() -> SubmodelEndpoints.forUrl(url, ApiVersion.V3_0, null))
                    .as(url).isInstanceOf(IllegalArgumentException.class);
        }
    }

    @Test
    void schemeIsCaseInsensitiveAndPathPrefixMayLookLikeASuperpath() {
        assertThat(SubmodelEndpoints.forUrl("HTTPS://h/submodel", ApiVersion.V3_0, null).baseUrl())
                .isEqualTo("https://h");
        // only the end of the path is the superpath: this is a Submodel Service below the prefix /submodels/YQ,
        // not submodel YQ of a repository
        var service = SubmodelEndpoints.forUrl("http://h/submodels/YQ/submodel", ApiVersion.V3_0, null);
        assertThat(service.baseUrl()).isEqualTo("http://h/submodels/YQ");
        assertThat(service.submodelUrl()).isEqualTo("http://h/submodels/YQ/submodel");
        // percent-encoding in the path is kept as is
        assertThat(SubmodelEndpoints.forUrl("http://u:p@h/a%20b/submodels/YQ", ApiVersion.V3_0, null).baseUrl())
                .isEqualTo("http://u:p@h/a%20b");
    }

    @Test
    void urlWithConfigTemplateKeepsItsSettings() {
        var auth = new BearerTokenAuthRequestInterceptor("t0k");
        var template = new AasClientConfig("http://ignored", auth, true, Duration.ofSeconds(3), Duration.ofSeconds(4),
                ApiVersion.V3_1, ProfileSelection.explicit(List.of(SubmodelServiceProfile.SSP_002_V3_1)));

        var client = SubmodelEndpoints.forUrl("http://h/x/submodels/YQ", template);

        assertThat(client.baseUrl()).isEqualTo("http://h/x");
        assertThat(client.submodelUrl()).isEqualTo("http://h/x/submodels/YQ");
        assertThat(client.config().auth()).isSameAs(auth);
        assertThat(client.config().disableSslCertificateValidation()).isTrue();
        assertThat(client.config().connectTimeout()).isEqualTo(Duration.ofSeconds(3));
        assertThat(client.config().readTimeout()).isEqualTo(Duration.ofSeconds(4));
        assertThat(client.apiVersion()).isEqualTo(ApiVersion.V3_1);
        assertThat(client.activeProfiles().isUnrestricted()).isTrue();
        var withoutVersion = new AasClientConfig("http://ignored", null, false, null, null, null, null);
        assertThat(SubmodelEndpoints.forUrl("http://h/submodel", withoutVersion).apiVersion())
                .isEqualTo(ApiVersion.latest());
    }

    @Test
    void descriptorWithConfigTemplateTakesVersionFromInterfaceThenTemplate() {
        wm.stubFor(get("/repo/submodels/YQ").willReturn(okJson(
                "{\"modelType\":\"Submodel\",\"id\":\"a\",\"idShort\":\"A\"}")));
        var template = new AasClientConfig("http://ignored", new BearerTokenAuthRequestInterceptor("t0k"), false,
                null, Duration.ofSeconds(7), ApiVersion.V3_1, null);

        var client = SubmodelEndpoints.forDescriptor(descriptor(
                endpoint("SUBMODEL-3.0", wm.baseUrl() + "/repo/submodels/YQ")), template);
        var noVersion = SubmodelEndpoints.forDescriptor(descriptor(endpoint(null, "http://h/submodel")), template);

        assertThat(client.getSubmodel().getId()).isEqualTo("a");
        assertThat(client.apiVersion()).isEqualTo(ApiVersion.V3_0);
        assertThat(client.config().readTimeout()).isEqualTo(Duration.ofSeconds(7));
        assertThat(noVersion.apiVersion()).isEqualTo(ApiVersion.V3_1);
        wm.verify(getRequestedFor(urlEqualTo("/repo/submodels/YQ")).withHeader("Authorization", equalTo("Bearer t0k")));
    }

    @Test
    void onlySubmodelAndSubmodelRepositoryInterfacesArePreferred() {
        var client = SubmodelEndpoints.forDescriptor(descriptor(
                endpoint("SUBMODEL-REGISTRY-3.0", "http://registry/submodels/YQ"),
                endpoint("SUBMODELX-3.0", "http://x/submodels/YQ"),
                endpoint("submodel-repository-3.1.1", "http://repo/submodels/YQ")), (AuthRequestInterceptor) null);

        assertThat(client.submodelUrl()).isEqualTo("http://repo/submodels/YQ");
        assertThat(client.apiVersion()).isEqualTo(ApiVersion.V3_1);
    }

    @Test
    void interfaceVersionMayHaveAPatchComponent() {
        assertThat(SubmodelEndpoints.apiVersion("SUBMODEL-3.0")).isEqualTo(ApiVersion.V3_0);
        assertThat(SubmodelEndpoints.apiVersion("SUBMODEL-3.0.1")).isEqualTo(ApiVersion.V3_0);
        assertThat(SubmodelEndpoints.apiVersion("SUBMODEL-REPOSITORY-3.2.0")).isEqualTo(ApiVersion.V3_2);
        assertThat(SubmodelEndpoints.apiVersion("SUBMODEL-3.1.2.4")).isEqualTo(ApiVersion.latest());
        assertThat(SubmodelEndpoints.apiVersion("SUBMODEL-REGISTRY-3.0")).isEqualTo(ApiVersion.latest());
        assertThat(SubmodelEndpoints.apiVersion("SUBMODEL-DISCOVERY-3.0")).isEqualTo(ApiVersion.latest());
    }

    @Test
    void descriptorPrefersSubmodelInterfaceAndTakesItsVersion() {
        wm.stubFor(get("/repo/submodels/YQ").willReturn(okJson(
                "{\"modelType\":\"Submodel\",\"id\":\"a\",\"idShort\":\"A\"}")));
        var descriptor = descriptor(
                endpoint("AAS-3.0", "http://other/shells/QQ"),
                endpoint("SUBMODEL-3.0", wm.baseUrl() + "/repo/submodels/YQ"));

        var client = SubmodelEndpoints.forDescriptor(descriptor, new BearerTokenAuthRequestInterceptor("t0k"));

        assertThat(client.getSubmodel().getId()).isEqualTo("a");
        assertThat(client.apiVersion()).isEqualTo(ApiVersion.V3_0);
        wm.verify(getRequestedFor(urlEqualTo("/repo/submodels/YQ")).withHeader("Authorization", equalTo("Bearer t0k")));
    }

    @Test
    void descriptorFallsBackToFirstEndpointAndLatestVersion() {
        var client = SubmodelEndpoints.forDescriptor(descriptor(
                endpoint(null, " "), endpoint("CUSTOM", "http://h/submodel")), (AuthRequestInterceptor) null);

        assertThat(client.submodelUrl()).isEqualTo("http://h/submodel");
        assertThat(client.apiVersion()).isEqualTo(ApiVersion.latest());
        assertThat(SubmodelEndpoints.apiVersion("submodel-repository-3.1")).isEqualTo(ApiVersion.V3_1);
        assertThat(SubmodelEndpoints.apiVersion("SUBMODEL-9.9")).isEqualTo(ApiVersion.latest());
        assertThatThrownBy(() -> SubmodelEndpoints.forDescriptor(descriptor(), (AuthRequestInterceptor) null))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("urn:x:sm:1");
    }

    private static SubmodelDescriptor descriptor(org.eclipse.digitaltwin.aas4j.v3.model.Endpoint... endpoints) {
        return new DefaultSubmodelDescriptor.Builder().id("urn:x:sm:1").endpoints(List.of(endpoints)).build();
    }

    private static org.eclipse.digitaltwin.aas4j.v3.model.Endpoint endpoint(String iface, String href) {
        return new DefaultEndpoint.Builder()._interface(iface)
                .protocolInformation(new DefaultProtocolInformation.Builder().href(href).build())
                .build();
    }
}
