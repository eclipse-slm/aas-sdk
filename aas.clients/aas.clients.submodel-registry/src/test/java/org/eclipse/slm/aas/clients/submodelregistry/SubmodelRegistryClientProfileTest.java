package org.eclipse.slm.aas.clients.submodelregistry;

import org.eclipse.slm.aas.core.profile.SubmodelRegistryProfile;
import org.eclipse.slm.aas.core.profile.SubmodelRegistryOperation;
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
import static org.eclipse.slm.aas.clients.submodelregistry.Descriptors.descriptor;

class SubmodelRegistryClientProfileTest {

    @RegisterExtension
    static WireMockExtension wm = WireMockExtension.newInstance().options(wireMockConfig().dynamicPort()).build();

    private static final AasQuery QUERY = AasQuery.parse("{\"$condition\":{\"$eq\":[{\"$strVal\":\"a\"},{\"$strVal\":\"a\"}]}}");

    @Test
    void readProfileRejectsWritesWithoutSendingRequests() {
        var client = SubmodelRegistryClient.builder(wm.baseUrl())
                .profile(SubmodelRegistryProfile.SSP_002_V3_1)
                .build();

        assertThatThrownBy(() -> client.postSubmodelDescriptor(descriptor("urn:x:1", "s1")))
                .isInstanceOf(OperationNotSupportedByProfileException.class);
        assertThatThrownBy(() -> client.deleteSubmodelDescriptor("urn:x:1"))
                .isInstanceOf(OperationNotSupportedByProfileException.class);
        assertThatThrownBy(() -> client.upsertSubmodelDescriptor(descriptor("urn:x:1", "s1")))
                .isInstanceOf(OperationNotSupportedByProfileException.class);
        assertThatThrownBy(() -> client.putSubmodelDescriptor(descriptor("urn:x:1", "s1")))
                .isInstanceOf(OperationNotSupportedByProfileException.class);
        assertThat(client.supports(SubmodelRegistryOperation.GET_SUBMODEL_DESCRIPTOR_BY_ID)).isTrue();
        wm.verify(0, anyRequestedFor(anyUrl()));
    }

    @Test
    void readProfileRejectsBulkWithoutSendingRequests() {
        var client = SubmodelRegistryClient.builder(wm.baseUrl())
                .profile(SubmodelRegistryProfile.SSP_002_V3_1)
                .build();
        var handle = new AsyncHandle("aDE");
        var descriptors = List.of(descriptor("urn:x:1", "s1"));

        assertThatThrownBy(() -> client.postSubmodelDescriptorsBulk(descriptors))
                .isInstanceOf(OperationNotSupportedByProfileException.class);
        assertThatThrownBy(() -> client.putSubmodelDescriptorsBulk(descriptors))
                .isInstanceOf(OperationNotSupportedByProfileException.class);
        assertThatThrownBy(() -> client.deleteSubmodelDescriptorsBulk(List.of("urn:x:1")))
                .isInstanceOf(OperationNotSupportedByProfileException.class);
        assertThatThrownBy(() -> client.getBulkStatus(handle))
                .isInstanceOf(OperationNotSupportedByProfileException.class);
        assertThatThrownBy(() -> client.getBulkResult(handle))
                .isInstanceOf(OperationNotSupportedByProfileException.class);
        assertThatThrownBy(() -> client.awaitBulkResult(handle, Duration.ofSeconds(1), Duration.ofMillis(10)))
                .isInstanceOf(OperationNotSupportedByProfileException.class);
        wm.verify(0, anyRequestedFor(anyUrl()));
    }

    @Test
    void v30RejectsQueryAndBulkEvenWithoutProfiles() {
        var client = SubmodelRegistryClient.builder(wm.baseUrl()).apiVersion(ApiVersion.V3_0).build();

        assertThatThrownBy(() -> client.querySubmodelDescriptors(QUERY, PageRequest.unpaged()))
                .isInstanceOf(OperationNotSupportedByProfileException.class)
                .hasMessageContaining("requires V3.1");
        assertThatThrownBy(() -> client.deleteSubmodelDescriptorsBulk(List.of("urn:x:1")))
                .isInstanceOf(OperationNotSupportedByProfileException.class);
        wm.verify(0, anyRequestedFor(anyUrl()));
    }

    @Test
    void detectsBasyxStyleDescription() {
        wm.stubFor(get("/description").willReturn(okJson("""
                {"profiles":["https://admin-shell.io/aas/API/3/0/SubmodelRegistryServiceSpecification/SSP-001",
                "https://basyx.org/aas/API/3/0/BaSyxServiceSpecification/SSP-001"]}""")));

        var client = SubmodelRegistryClient.builder(wm.baseUrl()).detectProfile().build();

        assertThat(client.activeProfiles().profiles()).containsExactly(SubmodelRegistryProfile.SSP_001_V3_0);
        assertThat(client.apiVersion()).isEqualTo(ApiVersion.V3_0);
        assertThat(client.supports(SubmodelRegistryOperation.QUERY_SUBMODEL_DESCRIPTORS)).isFalse();
    }

    @Test
    void detectsCombinedV31Profiles() {
        wm.stubFor(get("/description").willReturn(okJson("""
                {"profiles":["https://admin-shell.io/aas/API/3/1/SubmodelRegistryServiceSpecification/SSP-002",
                "https://admin-shell.io/aas/API/3/1/SubmodelRegistryServiceSpecification/SSP-004"]}""")));

        var client = SubmodelRegistryClient.builder(wm.baseUrl()).detectProfile().build();

        assertThat(client.apiVersion()).isEqualTo(ApiVersion.V3_1);
        assertThat(client.supports(SubmodelRegistryOperation.QUERY_SUBMODEL_DESCRIPTORS)).isTrue();
        assertThat(client.supports(SubmodelRegistryOperation.GET_ALL_SUBMODEL_DESCRIPTORS)).isTrue();
        assertThat(client.supports(SubmodelRegistryOperation.POST_SUBMODEL_DESCRIPTOR)).isFalse();
    }

    @Test
    void missingDescriptionFallsBackToAllowAll() {
        wm.stubFor(get("/description").willReturn(notFound()));

        var client = SubmodelRegistryClient.builder(wm.baseUrl()).detectProfile().build();

        assertThat(client.activeProfiles().isUnrestricted()).isTrue();
        assertThat(client.supports(SubmodelRegistryOperation.POST_SUBMODEL_DESCRIPTOR)).isTrue();
    }
}
