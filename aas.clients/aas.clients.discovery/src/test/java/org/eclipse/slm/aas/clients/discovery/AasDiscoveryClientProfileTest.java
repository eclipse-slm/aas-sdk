package org.eclipse.slm.aas.clients.discovery;

import org.eclipse.slm.aas.core.profile.AasDiscoveryProfile;
import org.eclipse.slm.aas.core.profile.AasDiscoveryOperation;
import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import org.eclipse.slm.aas.core.paging.PageRequest;
import org.eclipse.slm.aas.clients.core.profile.OperationNotSupportedByProfileException;
import org.eclipse.slm.aas.core.version.ApiVersion;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import java.util.List;

import static com.github.tomakehurst.wiremock.client.WireMock.*;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.eclipse.slm.aas.clients.discovery.AssetIds.serial;

class AasDiscoveryClientProfileTest {

    @RegisterExtension
    static WireMockExtension wm = WireMockExtension.newInstance().options(wireMockConfig().dynamicPort()).build();

    @Test
    void readProfileRejectsWritesAndDeprecatedLookupWithoutSendingRequests() {
        var client = AasDiscoveryClient.builder(wm.baseUrl()).profile(AasDiscoveryProfile.SSP_002_V3_1).build();
        var links = List.of(serial("sn-1"));

        assertThatThrownBy(() -> client.getAllShellIdsByAssetIds(links, PageRequest.unpaged()))
                .isInstanceOf(OperationNotSupportedByProfileException.class);
        assertThatThrownBy(() -> client.streamAllShellIdsByAssetIds(links))
                .isInstanceOf(OperationNotSupportedByProfileException.class);
        assertThatThrownBy(() -> client.postAssetLinks("urn:x:aas:1", links))
                .isInstanceOf(OperationNotSupportedByProfileException.class);
        assertThatThrownBy(() -> client.deleteAssetLinks("urn:x:aas:1"))
                .isInstanceOf(OperationNotSupportedByProfileException.class);
        assertThat(client.supports(AasDiscoveryOperation.SEARCH_ALL_SHELL_IDS_BY_ASSET_LINK)).isTrue();
        assertThat(client.supports(AasDiscoveryOperation.GET_ALL_ASSET_LINKS_BY_ID)).isTrue();
        wm.verify(0, anyRequestedFor(anyUrl()));
    }

    @Test
    void v30RejectsSearchEvenWithoutProfiles() {
        var client = AasDiscoveryClient.builder(wm.baseUrl()).apiVersion(ApiVersion.V3_0).build();
        var links = List.of(AssetLink.of("serial", "sn-1"));

        assertThatThrownBy(() -> client.searchShellIdsByAssetLinks(links, PageRequest.unpaged()))
                .isInstanceOf(OperationNotSupportedByProfileException.class)
                .hasMessageContaining("requires V3.1");
        assertThatThrownBy(() -> client.streamAllShellIdsByAssetLinks(links, 10))
                .isInstanceOf(OperationNotSupportedByProfileException.class);
        assertThat(client.supports(AasDiscoveryOperation.GET_ALL_SHELL_IDS_BY_ASSET_LINK)).isTrue();
        wm.verify(0, anyRequestedFor(anyUrl()));
    }

    @Test
    void detectsBasyxStyleDescription() {
        wm.stubFor(get("/description").willReturn(okJson("""
                {"profiles":["https://admin-shell.io/aas/API/3/0/DiscoveryServiceSpecification/SSP-001",
                "https://basyx.org/aas/API/3/0/BaSyxServiceSpecification/SSP-001"]}""")));

        var client = AasDiscoveryClient.builder(wm.baseUrl()).detectProfile().build();

        assertThat(client.activeProfiles().profiles()).containsExactly(AasDiscoveryProfile.SSP_001_V3_0);
        assertThat(client.apiVersion()).isEqualTo(ApiVersion.V3_0);
        assertThat(client.supports(AasDiscoveryOperation.POST_ALL_ASSET_LINKS_BY_ID)).isTrue();
        assertThat(client.supports(AasDiscoveryOperation.SEARCH_ALL_SHELL_IDS_BY_ASSET_LINK)).isFalse();
    }

    @Test
    void detectsV31ReadProfile() {
        wm.stubFor(get("/description").willReturn(okJson("""
                {"profiles":["https://admin-shell.io/aas/API/3/1/DiscoveryServiceSpecification/SSP-002"]}""")));

        var client = AasDiscoveryClient.builder(wm.baseUrl()).detectProfile().build();

        assertThat(client.activeProfiles().profiles()).containsExactly(AasDiscoveryProfile.SSP_002_V3_1);
        assertThat(client.supports(AasDiscoveryOperation.SEARCH_ALL_SHELL_IDS_BY_ASSET_LINK)).isTrue();
        assertThat(client.supports(AasDiscoveryOperation.GET_ALL_SHELL_IDS_BY_ASSET_LINK)).isFalse();
    }

    @Test
    void missingDescriptionFallsBackToAllowAll() {
        wm.stubFor(get("/description").willReturn(notFound()));

        var client = AasDiscoveryClient.builder(wm.baseUrl()).detectProfile().build();

        assertThat(client.activeProfiles().isUnrestricted()).isTrue();
        assertThat(client.supports(AasDiscoveryOperation.DELETE_ALL_ASSET_LINKS_BY_ID)).isTrue();
    }
}
