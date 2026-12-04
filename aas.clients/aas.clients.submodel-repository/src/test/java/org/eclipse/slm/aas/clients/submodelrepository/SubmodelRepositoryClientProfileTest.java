package org.eclipse.slm.aas.clients.submodelrepository;

import org.eclipse.slm.aas.core.profile.SubmodelRepositoryProfile;
import org.eclipse.slm.aas.core.profile.SubmodelRepositoryOperation;
import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import org.eclipse.slm.aas.core.paging.PageRequest;
import org.eclipse.slm.aas.clients.core.profile.DetectionFallback;
import org.eclipse.slm.aas.clients.core.profile.OperationNotSupportedByProfileException;
import org.eclipse.slm.aas.clients.core.profile.ProfileDetectionException;
import org.eclipse.slm.aas.core.query.AasQuery;
import org.eclipse.slm.aas.core.valueonly.ValueOnly;
import org.eclipse.slm.aas.core.version.ApiVersion;
import org.eclipse.slm.aas.core.profile.SubmodelServiceOperation;
import org.eclipse.slm.aas.core.profile.SubmodelServiceProfile;
import org.eclipse.slm.aas.core.profile.SubmodelSuperpathProfile;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import java.time.Instant;

import static com.github.tomakehurst.wiremock.client.WireMock.*;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.eclipse.slm.aas.clients.submodelrepository.Submodels.*;

class SubmodelRepositoryClientProfileTest {

    @RegisterExtension
    static WireMockExtension wm = WireMockExtension.newInstance().options(wireMockConfig().dynamicPort()).build();

    @Test
    void readProfileRejectsWritesOnRepositoryAndBoundSubmodels() {
        var client = SubmodelRepositoryClient.builder(wm.baseUrl())
                .profile(SubmodelRepositoryProfile.SSP_002_V3_1).build();
        var bound = client.submodel(SUBMODEL_ID);

        assertThatThrownBy(() -> client.postSubmodel(submodel(SUBMODEL_ID, "a")))
                .isInstanceOf(OperationNotSupportedByProfileException.class);
        assertThatThrownBy(() -> client.deleteSubmodel(SUBMODEL_ID))
                .isInstanceOf(OperationNotSupportedByProfileException.class);
        assertThatThrownBy(() -> client.putSubmodel(submodel(SUBMODEL_ID, "a")))
                .isInstanceOf(OperationNotSupportedByProfileException.class);
        assertThatThrownBy(() -> client.upsertSubmodel(submodel(SUBMODEL_ID, "a")))
                .isInstanceOf(OperationNotSupportedByProfileException.class);
        assertThatThrownBy(() -> client.querySubmodels(AasQuery.parse("{\"$condition\":true}"), PageRequest.unpaged()))
                .isInstanceOf(OperationNotSupportedByProfileException.class);
        assertThatThrownBy(() -> bound.patchSubmodelValue(ValueOnly.parse("{}")))
                .isInstanceOf(OperationNotSupportedByProfileException.class);
        assertThat(bound.activeProfiles().profiles()).containsExactly(SubmodelServiceProfile.SSP_002_V3_1);
        assertThat(bound.supports(SubmodelServiceOperation.GET_SUBMODEL_ELEMENT_BY_PATH_VALUE)).isTrue();
        wm.verify(0, anyRequestedFor(anyUrl()));
    }

    @Test
    void detectionFailsWhenOnlyProfilesOfOtherServicesAreAnnounced() {
        wm.stubFor(get("/description").willReturn(okJson("""
                {"profiles":["https://admin-shell.io/aas/API/3/0/AssetAdministrationShellRepositoryServiceSpecification/SSP-002"]}""")));

        assertThatThrownBy(() -> SubmodelRepositoryClient.builder(wm.baseUrl())
                .detectProfile(DetectionFallback.FAIL).build()).isInstanceOf(ProfileDetectionException.class);
    }

    @Test
    void templateProfileAllowsElementWritesButNoValuesOfWholeSubmodelsOrInvocation() {
        var client = SubmodelRepositoryClient.builder(wm.baseUrl())
                .profile(SubmodelRepositoryProfile.SSP_003_V3_0).build();
        var bound = client.submodel(SUBMODEL_ID);

        assertThat(bound.supports(SubmodelServiceOperation.PUT_SUBMODEL_ELEMENT_BY_PATH)).isTrue();
        assertThat(bound.supports(SubmodelServiceOperation.INVOKE_OPERATION)).isFalse();
        assertThatThrownBy(bound::getSubmodelValue).isInstanceOf(OperationNotSupportedByProfileException.class)
                .hasMessageContaining("SubmodelRepositoryServiceSpecification/SSP-003");
        assertThatThrownBy(() -> client.getAllSubmodelsReference(SubmodelFilter.none(), PageRequest.unpaged()))
                .isInstanceOf(OperationNotSupportedByProfileException.class);
        assertThat(client.supports(SubmodelRepositoryOperation.POST_SUBMODEL)).isTrue();
        wm.verify(0, anyRequestedFor(anyUrl()));
    }

    @Test
    void upsertUnderTemplateProfilePassesBothChecks() {
        wm.stubFor(post("/submodels").willReturn(aResponse().withStatus(409)));
        wm.stubFor(put("/submodels/" + SUBMODEL_ID_B64).willReturn(noContent()));
        var client = SubmodelRepositoryClient.builder(wm.baseUrl())
                .profile(SubmodelRepositoryProfile.SSP_003_V3_0).build();
        var submodel = submodel(SUBMODEL_ID, "a");

        assertThat(client.upsertSubmodel(submodel)).isSameAs(submodel);
        wm.verify(1, postRequestedFor(urlEqualTo("/submodels")));
        wm.verify(1, putRequestedFor(urlEqualTo("/submodels/" + SUBMODEL_ID_B64)));
    }

    @Test
    void queryOnlyProfileOffersNothingBelowTheSubmodel() {
        var client = SubmodelRepositoryClient.builder(wm.baseUrl())
                .profile(SubmodelRepositoryProfile.SSP_005_V3_2).build();

        assertThatThrownBy(() -> client.getSubmodel(SUBMODEL_ID))
                .isInstanceOf(OperationNotSupportedByProfileException.class);
        assertThatThrownBy(() -> client.getAllSubmodels(PageRequest.unpaged()))
                .isInstanceOf(OperationNotSupportedByProfileException.class);
        assertThatThrownBy(() -> client.getSignedSubmodel(SUBMODEL_ID))
                .isInstanceOf(OperationNotSupportedByProfileException.class);
        wm.verify(0, anyRequestedFor(anyUrl()));
    }

    @Test
    void versionGatesRecentChangesAndSignature() {
        var v31 = SubmodelRepositoryClient.builder(wm.baseUrl()).apiVersion(ApiVersion.V3_1).build();

        assertThatThrownBy(() -> v31.getRecentlyChangedSubmodels(SubmodelRecentChangesFilter.none(),
                PageRequest.unpaged())).isInstanceOf(OperationNotSupportedByProfileException.class)
                .hasMessageContaining("requires V3.2");
        assertThatThrownBy(() -> v31.getSubmodelAtDate(SUBMODEL_ID, Instant.EPOCH))
                .isInstanceOf(OperationNotSupportedByProfileException.class);
        assertThat(v31.supports(SubmodelRepositoryOperation.QUERY_SUBMODELS)).isTrue();
        wm.verify(0, anyRequestedFor(anyUrl()));
    }

    @Test
    void readProfileOfV32OffersRecentChangesButNotThatOfV31() {
        var v32 = SubmodelRepositoryClient.builder(wm.baseUrl()).profile(SubmodelRepositoryProfile.SSP_002_V3_2).build();
        var v31 = SubmodelRepositoryClient.builder(wm.baseUrl()).profile(SubmodelRepositoryProfile.SSP_002_V3_1).build();

        assertThat(v32.supports(SubmodelRepositoryOperation.GET_ALL_SUBMODEL_RECENT_CHANGES)).isTrue();
        assertThat(v31.supports(SubmodelRepositoryOperation.GET_ALL_SUBMODEL_RECENT_CHANGES)).isFalse();
        wm.verify(0, anyRequestedFor(anyUrl()));
    }

    @Test
    void detectsBasyxProfilesAndCombinesThemForBoundClients() {
        // what BaSyx milestone-15 (aas-environment) reports
        wm.stubFor(get("/description").willReturn(okJson("""
                {"profiles":[
                 "https://admin-shell.io/aas/API/3/0/AssetAdministrationShellRepositoryServiceSpecification/SSP-001",
                 "https://admin-shell.io/aas/API/3/0/SubmodelRepositoryServiceSpecification/SSP-001",
                 "https://admin-shell.io/aas/API/3/0/SubmodelRepositoryServiceSpecification/SSP-002",
                 "https://admin-shell.io/aas/API/3/0/SubmodelRepositoryServiceSpecification/SSP-003",
                 "https://admin-shell.io/aas/API/3/0/SubmodelRepositoryServiceSpecification/SSP-004",
                 "https://basyx.org/aas/API/3/0/BaSyxServiceSpecification/SSP-001"]}""")));

        var client = SubmodelRepositoryClient.builder(wm.baseUrl()).detectProfile().build();
        var bound = client.submodel(SUBMODEL_ID);

        assertThat(client.apiVersion()).isEqualTo(ApiVersion.V3_0);
        assertThat(client.activeProfiles().profiles()).containsExactly(SubmodelRepositoryProfile.SSP_001_V3_0,
                SubmodelRepositoryProfile.SSP_002_V3_0, SubmodelRepositoryProfile.SSP_003_V3_0,
                SubmodelRepositoryProfile.SSP_004_V3_0);
        assertThat(bound.activeProfiles().profiles()).hasSize(4)
                .startsWith(SubmodelServiceProfile.SSP_001_V3_0, SubmodelServiceProfile.SSP_002_V3_0)
                .last().isInstanceOf(SubmodelSuperpathProfile.class);
        assertThat(bound.supports(SubmodelServiceOperation.INVOKE_OPERATION)).isTrue();
        wm.verify(1, getRequestedFor(urlEqualTo("/description")));
    }
}
