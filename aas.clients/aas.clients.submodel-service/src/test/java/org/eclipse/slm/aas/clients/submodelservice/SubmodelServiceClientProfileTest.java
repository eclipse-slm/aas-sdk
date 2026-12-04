package org.eclipse.slm.aas.clients.submodelservice;

import org.eclipse.slm.aas.core.profile.SubmodelServiceProfile;
import org.eclipse.slm.aas.core.profile.SubmodelServiceOperation;
import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultOperationRequest;
import org.eclipse.slm.aas.clients.core.async.AsyncHandle;
import org.eclipse.slm.aas.core.attachment.Attachment;
import org.eclipse.slm.aas.clients.core.http.AasClientConfig;
import org.eclipse.slm.aas.core.paging.PageRequest;
import org.eclipse.slm.aas.clients.core.profile.ActiveProfiles;
import org.eclipse.slm.aas.clients.core.profile.DetectionFallback;
import org.eclipse.slm.aas.clients.core.profile.OperationNotSupportedByProfileException;
import org.eclipse.slm.aas.clients.core.profile.ProfileDetectionException;
import org.eclipse.slm.aas.core.serialization.SerializationFormat;
import org.eclipse.slm.aas.core.valueonly.ValueOnly;
import org.eclipse.slm.aas.core.version.ApiVersion;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import java.time.Duration;
import java.util.List;

import static com.github.tomakehurst.wiremock.client.WireMock.*;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.eclipse.slm.aas.clients.submodelservice.Submodels.property;
import static org.eclipse.slm.aas.clients.submodelservice.Submodels.submodel;

class SubmodelServiceClientProfileTest {

    @RegisterExtension
    static WireMockExtension wm = WireMockExtension.newInstance().options(wireMockConfig().dynamicPort()).build();

    @Test
    void readProfileRejectsWritesAndInvocationWithoutSendingRequests() {
        var client = SubmodelServiceClient.builder(wm.baseUrl()).profile(SubmodelServiceProfile.SSP_002_V3_1).build();
        var handle = new AsyncHandle("aDE");

        assertThatThrownBy(() -> client.putSubmodel(submodel("urn:x", "s")))
                .isInstanceOf(OperationNotSupportedByProfileException.class);
        assertThatThrownBy(() -> client.patchSubmodelValue(ValueOnly.parse("{}")))
                .isInstanceOf(OperationNotSupportedByProfileException.class);
        assertThatThrownBy(() -> client.postSubmodelElement(property("P", "1")))
                .isInstanceOf(OperationNotSupportedByProfileException.class);
        assertThatThrownBy(() -> client.deleteSubmodelElement("P"))
                .isInstanceOf(OperationNotSupportedByProfileException.class);
        assertThatThrownBy(() -> client.putAttachment("F", Attachment.of(new byte[0], null, "f.txt")))
                .isInstanceOf(OperationNotSupportedByProfileException.class);
        assertThatThrownBy(() -> client.invokeOperation("Op", new DefaultOperationRequest.Builder().build()))
                .isInstanceOf(OperationNotSupportedByProfileException.class);
        assertThatThrownBy(() -> client.getOperationStatus("Op", handle))
                .isInstanceOf(OperationNotSupportedByProfileException.class);
        assertThatThrownBy(() -> client.awaitOperationResult("Op", handle, Duration.ofSeconds(1), Duration.ofMillis(10)))
                .isInstanceOf(OperationNotSupportedByProfileException.class);
        assertThat(client.supports(SubmodelServiceOperation.GET_SUBMODEL_ELEMENT_BY_PATH_VALUE)).isTrue();
        wm.verify(0, anyRequestedFor(anyUrl()));
    }

    @Test
    void valueProfileAllowsValuesAndSynchronousInvocationOnly() {
        var client = SubmodelServiceClient.builder(wm.baseUrl()).profile(SubmodelServiceProfile.SSP_003_V3_2).build();

        assertThatThrownBy(() -> client.getSubmodelElement("P"))
                .isInstanceOf(OperationNotSupportedByProfileException.class);
        assertThatThrownBy(() -> client.getAllSubmodelElements(PageRequest.unpaged()))
                .isInstanceOf(OperationNotSupportedByProfileException.class);
        assertThatThrownBy(() -> client.invokeOperationAsync("Op", new DefaultOperationRequest.Builder().build()))
                .isInstanceOf(OperationNotSupportedByProfileException.class);
        assertThatThrownBy(() -> client.generateSerialization(List.of(), List.of(), true, SerializationFormat.JSON))
                .isInstanceOf(OperationNotSupportedByProfileException.class);
        assertThat(client.supports(SubmodelServiceOperation.GET_SUBMODEL_VALUE)).isTrue();
        assertThat(client.supports(SubmodelServiceOperation.INVOKE_OPERATION_VALUE_ONLY)).isTrue();
        wm.verify(0, anyRequestedFor(anyUrl()));
    }

    @Test
    void boundClientChecksTheGivenProfiles() {
        var config = new AasClientConfig(wm.baseUrl(), null, false, null, null, null, null);
        var bound = SubmodelServiceClient.boundTo(config, "/submodels/eA",
                ActiveProfiles.of(ApiVersion.V3_0, List.of(SubmodelServiceProfile.SSP_002_V3_0)));

        assertThatThrownBy(() -> bound.patchSubmodelElementValue("P", ValueOnly.parse("1")))
                .isInstanceOf(OperationNotSupportedByProfileException.class);
        assertThat(bound.activeProfiles().profiles()).containsExactly(SubmodelServiceProfile.SSP_002_V3_0);
        wm.verify(0, anyRequestedFor(anyUrl()));
    }

    @Test
    void detectsCombinedProfilesOfV31() {
        wm.stubFor(get("/description").willReturn(okJson("""
                {"profiles":["https://admin-shell.io/aas/API/3/1/SubmodelServiceSpecification/SSP-002",
                "https://admin-shell.io/aas/API/3/1/SubmodelServiceSpecification/SSP-003"]}""")));

        var client = SubmodelServiceClient.builder(wm.baseUrl()).detectProfile().build();

        assertThat(client.apiVersion()).isEqualTo(ApiVersion.V3_1);
        assertThat(client.activeProfiles().profiles())
                .containsExactly(SubmodelServiceProfile.SSP_002_V3_1, SubmodelServiceProfile.SSP_003_V3_1);
        assertThat(client.supports(SubmodelServiceOperation.INVOKE_OPERATION)).isTrue();
        assertThat(client.supports(SubmodelServiceOperation.PUT_SUBMODEL)).isFalse();
    }

    @Test
    void basyxEmptyProfileListFallsBack() {
        // BaSyx submodel-service milestone-15 reports {"profiles":[]}
        wm.stubFor(get("/description").willReturn(okJson("{\"profiles\":[]}")));

        var client = SubmodelServiceClient.builder(wm.baseUrl()).detectProfile().build();

        assertThat(client.activeProfiles().isUnrestricted()).isTrue();
        assertThatThrownBy(() -> SubmodelServiceClient.builder(wm.baseUrl())
                .detectProfile(DetectionFallback.FAIL).build())
                .isInstanceOf(ProfileDetectionException.class);
    }

    @Test
    void explicitProfilesMustMatchTheConfiguredVersion() {
        assertThatThrownBy(() -> SubmodelServiceClient.builder(wm.baseUrl())
                .apiVersion(ApiVersion.V3_0)
                .profile(SubmodelServiceProfile.SSP_001_V3_2)
                .build())
                .isInstanceOf(IllegalArgumentException.class);
    }
}
