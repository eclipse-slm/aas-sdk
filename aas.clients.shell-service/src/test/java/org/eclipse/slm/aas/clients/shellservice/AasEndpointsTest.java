package org.eclipse.slm.aas.clients.shellservice;

import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import org.eclipse.digitaltwin.aas4j.v3.model.AssetAdministrationShellDescriptor;
import org.eclipse.digitaltwin.aas4j.v3.model.Endpoint;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultAssetAdministrationShellDescriptor;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultEndpoint;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultProtocolInformation;
import org.eclipse.slm.aas.clients.core.auth.BearerTokenAuthRequestInterceptor;
import org.eclipse.slm.aas.clients.core.version.ApiVersion;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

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
        for (var url : List.of("http://h/shells", "http://h/shells/QQ/submodels/YQ", "http://h/aas?x=1", "/aas")) {
            assertThatThrownBy(() -> AasEndpoints.forUrl(url, ApiVersion.V3_0, null))
                    .as(url).isInstanceOf(IllegalArgumentException.class);
        }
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
        assertThatThrownBy(() -> AasEndpoints.forDescriptor(descriptor(), null))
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
