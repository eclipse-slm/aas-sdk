package org.eclipse.slm.aas.clients.submodelservice;

import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import org.eclipse.digitaltwin.aas4j.v3.model.SubmodelDescriptor;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultEndpoint;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultProtocolInformation;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultSubmodelDescriptor;
import org.eclipse.slm.aas.clients.core.auth.BearerTokenAuthRequestInterceptor;
import org.eclipse.slm.aas.clients.core.version.ApiVersion;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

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
    void rejectsUrlsThatAreNotASubmodel() {
        for (var url : List.of("http://h/shells/QQ", "http://h/submodels", "http://h/submodels/YQ/submodel-elements/P",
                "http://h/submodels/YQ?level=core", "/submodel")) {
            assertThatThrownBy(() -> SubmodelEndpoints.forUrl(url, ApiVersion.V3_0, null))
                    .as(url).isInstanceOf(IllegalArgumentException.class);
        }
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
                endpoint(null, " "), endpoint("CUSTOM", "http://h/submodel")), null);

        assertThat(client.submodelUrl()).isEqualTo("http://h/submodel");
        assertThat(client.apiVersion()).isEqualTo(ApiVersion.latest());
        assertThat(SubmodelEndpoints.apiVersion("submodel-repository-3.1")).isEqualTo(ApiVersion.V3_1);
        assertThat(SubmodelEndpoints.apiVersion("SUBMODEL-9.9")).isEqualTo(ApiVersion.latest());
        assertThatThrownBy(() -> SubmodelEndpoints.forDescriptor(descriptor(), null))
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
