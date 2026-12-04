package org.eclipse.slm.aas.clients.conceptdescriptionrepository;

import org.eclipse.slm.aas.core.profile.ConceptDescriptionRepositoryProfile;
import org.eclipse.slm.aas.core.profile.ConceptDescriptionRepositoryOperation;
import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import org.eclipse.slm.aas.core.paging.PageRequest;
import org.eclipse.slm.aas.clients.core.profile.DetectionFallback;
import org.eclipse.slm.aas.clients.core.profile.OperationNotSupportedByProfileException;
import org.eclipse.slm.aas.clients.core.profile.ProfileDetectionException;
import org.eclipse.slm.aas.core.query.AasQuery;
import org.eclipse.slm.aas.core.version.ApiVersion;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import static com.github.tomakehurst.wiremock.client.WireMock.*;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.eclipse.slm.aas.clients.conceptdescriptionrepository.ConceptDescriptions.*;

class ConceptDescriptionRepositoryClientProfileTest {

    @RegisterExtension
    static WireMockExtension wm = WireMockExtension.newInstance().options(wireMockConfig().dynamicPort()).build();

    @Test
    void queryProfileRejectsEverythingElseBeforeSending() {
        var client = ConceptDescriptionRepositoryClient.builder(wm.baseUrl())
                .profile(ConceptDescriptionRepositoryProfile.SSP_002_V3_1).build();

        assertThatThrownBy(() -> client.getConceptDescription(CD_ID))
                .isInstanceOf(OperationNotSupportedByProfileException.class)
                .hasMessageContaining("ConceptDescriptionRepositoryServiceSpecification/SSP-002");
        assertThatThrownBy(() -> client.findConceptDescription(CD_ID))
                .isInstanceOf(OperationNotSupportedByProfileException.class);
        assertThatThrownBy(() -> client.upsertConceptDescription(conceptDescription(CD_ID, "a")))
                .isInstanceOf(OperationNotSupportedByProfileException.class);
        assertThatThrownBy(() -> client.streamAllConceptDescriptions())
                .isInstanceOf(OperationNotSupportedByProfileException.class);
        assertThat(client.supports(ConceptDescriptionRepositoryOperation.QUERY_CONCEPT_DESCRIPTIONS)).isTrue();
        wm.verify(0, anyRequestedFor(anyUrl()));
    }

    @Test
    void fullProfileOfV31HasNoQueryAndNoSignature() {
        var client = ConceptDescriptionRepositoryClient.builder(wm.baseUrl())
                .profile(ConceptDescriptionRepositoryProfile.SSP_001_V3_1).build();

        assertThatThrownBy(() -> client.queryConceptDescriptions(AasQuery.parse("{\"$condition\":true}"),
                PageRequest.unpaged())).isInstanceOf(OperationNotSupportedByProfileException.class);
        assertThatThrownBy(() -> client.getSignedConceptDescription(CD_ID))
                .isInstanceOf(OperationNotSupportedByProfileException.class);
        assertThatThrownBy(() -> client.getRecentlyChangedConceptDescriptions(
                ConceptDescriptionRecentChangesFilter.none(), PageRequest.unpaged()))
                .isInstanceOf(OperationNotSupportedByProfileException.class);
        wm.verify(0, anyRequestedFor(anyUrl()));
    }

    @Test
    void versionGatesRecentChangesSignatureAndQuery() {
        var v30 = ConceptDescriptionRepositoryClient.builder(wm.baseUrl()).apiVersion(ApiVersion.V3_0).build();

        assertThatThrownBy(() -> v30.queryConceptDescriptions(AasQuery.parse("{\"$condition\":true}"),
                PageRequest.unpaged())).isInstanceOf(OperationNotSupportedByProfileException.class)
                .hasMessageContaining("requires V3.1");
        assertThatThrownBy(() -> v30.getSignedConceptDescription(CD_ID))
                .isInstanceOf(OperationNotSupportedByProfileException.class).hasMessageContaining("requires V3.2");
        assertThatThrownBy(() -> v30.getRecentlyChangedConceptDescriptions(
                ConceptDescriptionRecentChangesFilter.none(), PageRequest.unpaged()))
                .isInstanceOf(OperationNotSupportedByProfileException.class).hasMessageContaining("requires V3.2");
        assertThat(v30.supports(ConceptDescriptionRepositoryOperation.POST_CONCEPT_DESCRIPTION)).isTrue();

        var v31 = ConceptDescriptionRepositoryClient.builder(wm.baseUrl()).apiVersion(ApiVersion.V3_1).build();

        assertThatThrownBy(() -> v31.getRecentlyChangedConceptDescriptions(
                ConceptDescriptionRecentChangesFilter.none(), PageRequest.unpaged()))
                .isInstanceOf(OperationNotSupportedByProfileException.class).hasMessageContaining("requires V3.2");
        assertThatThrownBy(() -> v31.getSignedConceptDescription(CD_ID))
                .isInstanceOf(OperationNotSupportedByProfileException.class).hasMessageContaining("requires V3.2");
        wm.verify(0, anyRequestedFor(anyUrl()));
    }

    @Test
    void nullArgumentsFailBeforeTheProfileCheck() {
        var client = ConceptDescriptionRepositoryClient.builder(wm.baseUrl())
                .profile(ConceptDescriptionRepositoryProfile.SSP_002_V3_1).build();

        assertThatThrownBy(() -> client.getConceptDescription(null)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> client.postConceptDescription(null)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> client.putConceptDescription(null)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> client.upsertConceptDescription(null)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> client.deleteConceptDescription(null)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> client.getAllConceptDescriptions(null, PageRequest.unpaged()))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> client.getRecentlyChangedConceptDescriptions(null, PageRequest.unpaged()))
                .isInstanceOf(NullPointerException.class);
        wm.verify(0, anyRequestedFor(anyUrl()));
    }

    @Test
    void detectsTheBasyxSpecificationName() {
        // what BaSyx milestone-15 (conceptdescription-repository and aas-environment) reports
        wm.stubFor(get("/description").willReturn(okJson("""
                {"profiles":[
                 "https://admin-shell.io/aas/API/3/0/SubmodelRepositoryServiceSpecification/SSP-001",
                 "https://admin-shell.io/aas/API/3/0/ConceptDescriptionServiceSpecification/SSP-001",
                 "https://basyx.org/aas/API/3/0/BaSyxServiceSpecification/SSP-001"]}""")));

        var client = ConceptDescriptionRepositoryClient.builder(wm.baseUrl())
                .detectProfile(DetectionFallback.FAIL).build();

        assertThat(client.apiVersion()).isEqualTo(ApiVersion.V3_0);
        assertThat(client.activeProfiles().profiles()).containsExactly(ConceptDescriptionRepositoryProfile.SSP_001_V3_0);
        wm.verify(1, getRequestedFor(urlEqualTo("/description")));
    }

    @Test
    void detectsTheSpecificationProfilesOfTheHighestVersion() {
        wm.stubFor(get("/description").willReturn(okJson("""
                {"profiles":[
                 "https://admin-shell.io/aas/API/3/1/ConceptDescriptionRepositoryServiceSpecification/SSP-001",
                 "https://admin-shell.io/aas/API/3/2/ConceptDescriptionRepositoryServiceSpecification/SSP-001",
                 "https://admin-shell.io/aas/API/3/2/ConceptDescriptionRepositoryServiceSpecification/SSP-002",
                 "https://admin-shell.io/aas/API/3/2/ConceptDescriptionRepositoryServiceSpecification/SSP-003"]}""")));

        var client = ConceptDescriptionRepositoryClient.builder(wm.baseUrl()).detectProfile().build();

        assertThat(client.apiVersion()).isEqualTo(ApiVersion.V3_2);
        assertThat(client.activeProfiles().profiles()).containsExactly(ConceptDescriptionRepositoryProfile.SSP_001_V3_2,
                ConceptDescriptionRepositoryProfile.SSP_002_V3_2, ConceptDescriptionRepositoryProfile.SSP_003_V3_2);
        assertThat(client.supports(ConceptDescriptionRepositoryOperation.GET_CONCEPT_DESCRIPTION_BY_ID_SIGNED)).isTrue();
    }

    @Test
    void detectionTakesTheVersionOfOtherServicesProfilesWhenNoConceptDescriptionProfileIsReported() {
        wm.stubFor(get("/description").willReturn(okJson("""
                {"profiles":["https://admin-shell.io/aas/API/3/0/SubmodelRepositoryServiceSpecification/SSP-001"]}""")));

        for (var fallback : DetectionFallback.values()) {
            var client = ConceptDescriptionRepositoryClient.builder(wm.baseUrl()).detectProfile(fallback).build();
            assertThat(client.apiVersion()).as(fallback.name()).isEqualTo(ApiVersion.V3_0);
            assertThat(client.activeProfiles().isUnrestricted()).as(fallback.name()).isTrue();
        }
    }

    @Test
    void detectionFailsWhenNoConceptDescriptionProfileIsReportedAndTheOthersDisagreeOnTheVersion() {
        wm.stubFor(get("/description").willReturn(okJson("""
                {"profiles":["https://admin-shell.io/aas/API/3/0/SubmodelRepositoryServiceSpecification/SSP-001",
                 "https://admin-shell.io/aas/API/3/1/SubmodelRepositoryServiceSpecification/SSP-001"]}""")));

        assertThatThrownBy(() -> ConceptDescriptionRepositoryClient.builder(wm.baseUrl())
                .detectProfile(DetectionFallback.FAIL).build()).isInstanceOf(ProfileDetectionException.class);
        assertThat(ConceptDescriptionRepositoryClient.builder(wm.baseUrl()).detectProfile().build()
                .activeProfiles().isUnrestricted()).isTrue();
    }
}
