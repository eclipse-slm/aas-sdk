package org.eclipse.slm.aas.clients.shellregistry;

import org.eclipse.slm.aas.core.profile.AasRegistryProfile;
import org.eclipse.slm.aas.core.profile.AasRegistryOperation;
import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import org.eclipse.slm.aas.clients.core.async.AsyncHandle;
import org.eclipse.slm.aas.core.paging.PageRequest;
import org.eclipse.slm.aas.clients.core.profile.OperationNotSupportedByProfileException;
import org.eclipse.slm.aas.core.query.AasQuery;
import org.eclipse.slm.aas.core.version.ApiVersion;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import java.time.Duration;
import java.util.List;

import static com.github.tomakehurst.wiremock.client.WireMock.*;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.eclipse.slm.aas.clients.shellregistry.Descriptors.shell;
import static org.eclipse.slm.aas.clients.shellregistry.Descriptors.submodel;

class AasRegistryClientProfileTest {

    @RegisterExtension
    static WireMockExtension wm = WireMockExtension.newInstance().options(wireMockConfig().dynamicPort()).build();

    private static final AasQuery QUERY = AasQuery.parse("{\"$condition\":{\"$eq\":[{\"$strVal\":\"a\"},{\"$strVal\":\"a\"}]}}");

    @Test
    void readProfileRejectsWritesWithoutSendingRequests() {
        var client = AasRegistryClient.builder(wm.baseUrl()).profile(AasRegistryProfile.SSP_002_V3_1).build();
        var shell = shell("urn:x:aas:1", "a1");
        var submodel = submodel("urn:x:sm:1", "s1");

        assertThatThrownBy(() -> client.postShellDescriptor(shell)).isInstanceOf(OperationNotSupportedByProfileException.class);
        assertThatThrownBy(() -> client.putShellDescriptor(shell)).isInstanceOf(OperationNotSupportedByProfileException.class);
        assertThatThrownBy(() -> client.upsertShellDescriptor(shell)).isInstanceOf(OperationNotSupportedByProfileException.class);
        assertThatThrownBy(() -> client.deleteShellDescriptor("urn:x:aas:1"))
                .isInstanceOf(OperationNotSupportedByProfileException.class);
        assertThatThrownBy(() -> client.postSubmodelDescriptor("urn:x:aas:1", submodel))
                .isInstanceOf(OperationNotSupportedByProfileException.class);
        assertThatThrownBy(() -> client.putSubmodelDescriptor("urn:x:aas:1", submodel))
                .isInstanceOf(OperationNotSupportedByProfileException.class);
        assertThatThrownBy(() -> client.upsertSubmodelDescriptor("urn:x:aas:1", submodel))
                .isInstanceOf(OperationNotSupportedByProfileException.class);
        assertThatThrownBy(() -> client.deleteSubmodelDescriptor("urn:x:aas:1", "urn:x:sm:1"))
                .isInstanceOf(OperationNotSupportedByProfileException.class);
        assertThat(client.supports(AasRegistryOperation.GET_SHELL_DESCRIPTOR_BY_ID)).isTrue();
        assertThat(client.supports(AasRegistryOperation.GET_SUBMODEL_DESCRIPTOR_BY_ID)).isTrue();
        wm.verify(0, anyRequestedFor(anyUrl()));
    }

    @Test
    void minimalReadProfileRejectsNestedReadsWithoutSendingRequests() {
        var client = AasRegistryClient.builder(wm.baseUrl()).profile(AasRegistryProfile.SSP_005_V3_1).build();

        assertThatThrownBy(() -> client.getAllSubmodelDescriptors("urn:x:aas:1", PageRequest.unpaged()))
                .isInstanceOf(OperationNotSupportedByProfileException.class);
        assertThatThrownBy(() -> client.streamAllSubmodelDescriptors("urn:x:aas:1"))
                .isInstanceOf(OperationNotSupportedByProfileException.class);
        assertThatThrownBy(() -> client.getSubmodelDescriptor("urn:x:aas:1", "urn:x:sm:1"))
                .isInstanceOf(OperationNotSupportedByProfileException.class);
        assertThatThrownBy(() -> client.findSubmodelDescriptor("urn:x:aas:1", "urn:x:sm:1"))
                .isInstanceOf(OperationNotSupportedByProfileException.class);
        assertThat(client.supports(AasRegistryOperation.GET_ALL_SHELL_DESCRIPTORS)).isTrue();
        assertThat(client.supports(AasRegistryOperation.GET_SHELL_DESCRIPTOR_BY_ID)).isTrue();
        wm.verify(0, anyRequestedFor(anyUrl()));
    }

    @Test
    void readProfileRejectsBulkQueryAndRecentChangesWithoutSendingRequests() {
        var client = AasRegistryClient.builder(wm.baseUrl()).profile(AasRegistryProfile.SSP_002_V3_2).build();
        var handle = new AsyncHandle("aDE");
        var shells = List.of(shell("urn:x:aas:1", "a1"));

        assertThatThrownBy(() -> client.postShellDescriptorsBulk(shells))
                .isInstanceOf(OperationNotSupportedByProfileException.class);
        assertThatThrownBy(() -> client.putShellDescriptorsBulk(shells))
                .isInstanceOf(OperationNotSupportedByProfileException.class);
        assertThatThrownBy(() -> client.deleteShellDescriptorsBulk(List.of("urn:x:aas:1")))
                .isInstanceOf(OperationNotSupportedByProfileException.class);
        assertThatThrownBy(() -> client.getBulkStatus(handle)).isInstanceOf(OperationNotSupportedByProfileException.class);
        assertThatThrownBy(() -> client.getBulkResult(handle)).isInstanceOf(OperationNotSupportedByProfileException.class);
        assertThatThrownBy(() -> client.awaitBulkResult(handle, Duration.ofSeconds(1), Duration.ofMillis(10)))
                .isInstanceOf(OperationNotSupportedByProfileException.class);
        assertThatThrownBy(() -> client.queryShellDescriptors(QUERY, PageRequest.unpaged()))
                .isInstanceOf(OperationNotSupportedByProfileException.class);
        assertThatThrownBy(() -> client.getRecentlyChangedShellDescriptors(RecentChangesFilter.none(), PageRequest.unpaged()))
                .isInstanceOf(OperationNotSupportedByProfileException.class);
        assertThatThrownBy(() -> client.streamAllRecentlyChangedShellDescriptors(RecentChangesFilter.none()))
                .isInstanceOf(OperationNotSupportedByProfileException.class);
        wm.verify(0, anyRequestedFor(anyUrl()));
    }

    @Test
    void fullV32ProfileSupportsRecentChanges() {
        var client = AasRegistryClient.builder(wm.baseUrl()).profile(AasRegistryProfile.SSP_001_V3_2).build();

        assertThat(client.supports(AasRegistryOperation.GET_RECENTLY_CHANGED_SHELL_DESCRIPTORS)).isTrue();
        assertThat(client.supports(AasRegistryOperation.QUERY_SHELL_DESCRIPTORS)).isFalse();
    }

    @Test
    void v30RejectsQueryBulkAndRecentChangesEvenWithoutProfiles() {
        var client = AasRegistryClient.builder(wm.baseUrl()).apiVersion(ApiVersion.V3_0).build();

        assertThatThrownBy(() -> client.queryShellDescriptors(QUERY, PageRequest.unpaged()))
                .isInstanceOf(OperationNotSupportedByProfileException.class)
                .hasMessageContaining("requires V3.1");
        assertThatThrownBy(() -> client.deleteShellDescriptorsBulk(List.of("urn:x:aas:1")))
                .isInstanceOf(OperationNotSupportedByProfileException.class);
        assertThatThrownBy(() -> client.getRecentlyChangedShellDescriptors(RecentChangesFilter.none(), PageRequest.unpaged()))
                .isInstanceOf(OperationNotSupportedByProfileException.class)
                .hasMessageContaining("requires V3.2");
        wm.verify(0, anyRequestedFor(anyUrl()));
    }

    @Test
    void v31RejectsRecentChangesEvenWithoutProfiles() {
        var client = AasRegistryClient.builder(wm.baseUrl()).apiVersion(ApiVersion.V3_1).build();

        assertThatThrownBy(() -> client.streamAllRecentlyChangedShellDescriptors(RecentChangesFilter.none(), 10))
                .isInstanceOf(OperationNotSupportedByProfileException.class)
                .hasMessageContaining("requires V3.2");
        assertThat(client.supports(AasRegistryOperation.QUERY_SHELL_DESCRIPTORS)).isTrue();
        wm.verify(0, anyRequestedFor(anyUrl()));
    }

    @Test
    void detectsBasyxStyleDescription() {
        wm.stubFor(get("/description").willReturn(okJson("""
                {"profiles":["https://admin-shell.io/aas/API/3/0/AssetAdministrationShellRegistryServiceSpecification/SSP-001",
                "https://basyx.org/aas/API/3/0/BaSyxServiceSpecification/SSP-001"]}""")));

        var client = AasRegistryClient.builder(wm.baseUrl()).detectProfile().build();

        assertThat(client.activeProfiles().profiles()).containsExactly(AasRegistryProfile.SSP_001_V3_0);
        assertThat(client.apiVersion()).isEqualTo(ApiVersion.V3_0);
        assertThat(client.supports(AasRegistryOperation.POST_SUBMODEL_DESCRIPTOR)).isTrue();
        assertThat(client.supports(AasRegistryOperation.QUERY_SHELL_DESCRIPTORS)).isFalse();
    }

    @Test
    void detectsCombinedV32Profiles() {
        wm.stubFor(get("/description").willReturn(okJson("""
                {"profiles":["https://admin-shell.io/aas/API/3/2/AssetAdministrationShellRegistryServiceSpecification/SSP-002",
                "https://admin-shell.io/aas/API/3/2/AssetAdministrationShellRegistryServiceSpecification/SSP-004"]}""")));

        var client = AasRegistryClient.builder(wm.baseUrl()).detectProfile().build();

        assertThat(client.apiVersion()).isEqualTo(ApiVersion.V3_2);
        assertThat(client.activeProfiles().profiles())
                .containsExactlyInAnyOrder(AasRegistryProfile.SSP_002_V3_2, AasRegistryProfile.SSP_004_V3_2);
        assertThat(client.supports(AasRegistryOperation.QUERY_SHELL_DESCRIPTORS)).isTrue();
        assertThat(client.supports(AasRegistryOperation.GET_ALL_SUBMODEL_DESCRIPTORS)).isTrue();
        assertThat(client.supports(AasRegistryOperation.GET_RECENTLY_CHANGED_SHELL_DESCRIPTORS)).isFalse();
        assertThat(client.supports(AasRegistryOperation.POST_SHELL_DESCRIPTOR)).isFalse();
    }

    @Test
    void missingDescriptionFallsBackToAllowAll() {
        wm.stubFor(get("/description").willReturn(notFound()));

        var client = AasRegistryClient.builder(wm.baseUrl()).detectProfile().build();

        assertThat(client.activeProfiles().isUnrestricted()).isTrue();
        assertThat(client.supports(AasRegistryOperation.POST_SHELL_DESCRIPTOR)).isTrue();
    }
}
