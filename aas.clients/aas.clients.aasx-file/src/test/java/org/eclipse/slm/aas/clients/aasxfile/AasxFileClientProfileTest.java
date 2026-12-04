package org.eclipse.slm.aas.clients.aasxfile;

import org.eclipse.slm.aas.core.profile.AasxFileProfile;
import org.eclipse.slm.aas.core.profile.AasxFileOperation;
import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import org.eclipse.slm.aas.clients.core.async.AsyncHandle;
import org.eclipse.slm.aas.core.paging.PageRequest;
import org.eclipse.slm.aas.clients.core.profile.DetectionFallback;
import org.eclipse.slm.aas.clients.core.profile.OperationNotSupportedByProfileException;
import org.eclipse.slm.aas.core.version.ApiVersion;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import java.io.ByteArrayOutputStream;
import java.time.Duration;
import java.util.List;

import static com.github.tomakehurst.wiremock.client.WireMock.*;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.eclipse.slm.aas.clients.aasxfile.Packages.*;

class AasxFileClientProfileTest {

    @RegisterExtension
    static WireMockExtension wm = WireMockExtension.newInstance().options(wireMockConfig().dynamicPort()).build();

    @Test
    void asyncProfileRejectsTheSynchronousOperationsBeforeSending() {
        var client = AasxFileClient.builder(wm.baseUrl()).profile(AasxFileProfile.SSP_002_V3_2).build();

        assertThatThrownBy(() -> client.getPackage(PACKAGE_ID))
                .isInstanceOf(OperationNotSupportedByProfileException.class)
                .hasMessageContaining("AasxFileServerServiceSpecification/SSP-002");
        assertThatThrownBy(() -> client.downloadPackage(PACKAGE_ID, new ByteArrayOutputStream()))
                .isInstanceOf(OperationNotSupportedByProfileException.class);
        assertThatThrownBy(() -> client.postPackage(aasx("a.aasx"), List.of()))
                .isInstanceOf(OperationNotSupportedByProfileException.class);
        assertThatThrownBy(() -> client.streamAllPackages())
                .isInstanceOf(OperationNotSupportedByProfileException.class);
        wm.verify(0, anyRequestedFor(anyUrl()));
    }

    @Test
    void fullProfileRejectsAsyncUploadBeforeSending() {
        var client = AasxFileClient.builder(wm.baseUrl()).profile(AasxFileProfile.SSP_001_V3_2).build();

        assertThatThrownBy(() -> client.postPackageAsync(aasx("a.aasx"), List.of()))
                .isInstanceOf(OperationNotSupportedByProfileException.class);
        assertThatThrownBy(() -> client.awaitPackageUpload(new AsyncHandle("h"), Duration.ofSeconds(1),
                Duration.ofMillis(10))).isInstanceOf(OperationNotSupportedByProfileException.class);
        assertThat(client.supports(AasxFileOperation.GET_ALL_AASX_PACKAGE_IDS)).isTrue();
        wm.verify(0, anyRequestedFor(anyUrl()));
    }

    @Test
    void detectsWhatBasyxReports() {
        // what BaSyx aasxfileserver milestone-15 reports
        wm.stubFor(get("/description").willReturn(okJson("""
                {"profiles":[
                 "https://admin-shell.io/aas/API/3/0/AasxFileServerServiceSpecification/SSP-001",
                 "https://basyx.org/aas/API/3/0/BaSyxServiceSpecification/SSP-001"]}""")));
        wm.stubFor(get(urlPathEqualTo("/packages")).willReturn(okJson(page(null))));

        var client = AasxFileClient.builder(wm.baseUrl()).detectProfile(DetectionFallback.FAIL).build();

        assertThat(client.apiVersion()).isEqualTo(ApiVersion.V3_0);
        assertThat(client.activeProfiles().profiles()).containsExactly(AasxFileProfile.SSP_001_V3_0);
        assertThat(client.getAllPackages(PageRequest.unpaged()).items()).isEmpty();
        assertThatThrownBy(() -> client.postPackageAsync(aasx("a.aasx"), List.of()))
                .isInstanceOf(OperationNotSupportedByProfileException.class);
    }

    @Test
    void detectsBothProfilesOfV32() {
        wm.stubFor(get("/description").willReturn(okJson("""
                {"profiles":[
                 "https://admin-shell.io/aas/API/3/2/AasxFileServerServiceSpecification/SSP-001",
                 "https://admin-shell.io/aas/API/3/2/AasxFileServerServiceSpecification/SSP-002"]}""")));

        var client = AasxFileClient.builder(wm.baseUrl()).detectProfile().build();

        assertThat(client.apiVersion()).isEqualTo(ApiVersion.V3_2);
        assertThat(client.supports(AasxFileOperation.POST_ASYNC_AASX_PACKAGE)).isTrue();
        assertThat(client.supports(AasxFileOperation.POST_AASX_PACKAGE)).isTrue();
    }
}
