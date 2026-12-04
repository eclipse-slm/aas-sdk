package org.eclipse.slm.aas.clients.aasxfile;

import org.eclipse.slm.aas.core.profile.AasxFileProfile;
import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import com.github.tomakehurst.wiremock.stubbing.Scenario;
import org.eclipse.slm.aas.clients.core.async.AsyncHandle;
import org.eclipse.slm.aas.clients.core.async.AsyncStatus;
import org.eclipse.slm.aas.clients.core.async.AsyncTimeoutException;
import org.eclipse.slm.aas.clients.core.error.NotFoundException;
import org.eclipse.slm.aas.core.version.ApiVersion;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import java.time.Duration;
import java.util.List;

import static com.github.tomakehurst.wiremock.client.WireMock.*;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.eclipse.slm.aas.clients.aasxfile.Packages.*;

/** Asynchronous upload (V3.2, SSP-002): WireMock only, BaSyx milestone-15 lacks {@code /packages-async}. */
class AasxFileClientAsyncTest {

    @RegisterExtension
    static WireMockExtension wm = WireMockExtension.newInstance().options(wireMockConfig().dynamicPort()).build();

    private static final String RESULT = """
            {"executionState":"Completed","success":true,"messages":[]}""";

    private AasxFileClient client;

    @BeforeEach
    void setUp() {
        client = AasxFileClient.builder(wm.baseUrl()).profile(AasxFileProfile.SSP_002_V3_2).build();
    }

    @Test
    void postPackageAsyncSendsTheUploadAndReturnsTheHandleOfTheLocation() {
        wm.stubFor(post("/packages-async").willReturn(aResponse().withStatus(202)
                .withHeader("Location", wm.baseUrl() + "/packages-async/status/h-1")));

        var handle = client.postPackageAsync(aasx("motor.aasx"), List.of(AAS_ID));

        assertThat(handle.handleId()).isEqualTo("h-1");
        wm.verify(postRequestedFor(urlEqualTo("/packages-async"))
                .withHeader("Content-Type", containing("multipart/form-data"))
                .withRequestBodyPart(aMultipart().withName("aasIds").withBody(equalTo(AAS_ID)).build())
                .withRequestBodyPart(aMultipart().withName("fileName").withBody(equalTo("motor.aasx")).build())
                .withRequestBodyPart(aMultipart().withName("file").withBody(binaryEqualTo(ZIP_BYTES)).build()));
    }

    @Test
    void postPackageAsyncRejectsAnswersWithoutTheAsyncProtocol() {
        wm.stubFor(post("/packages-async").willReturn(aResponse().withStatus(201)));

        assertThatThrownBy(() -> client.postPackageAsync(aasx("motor.aasx"), List.of()))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("202");
    }

    @Test
    void statusIsRunningUntilTheServerRedirects() {
        wm.stubFor(get("/packages-async/status/h-1").inScenario("upload").whenScenarioStateIs(Scenario.STARTED)
                .willReturn(okJson("{\"executionState\":\"Running\"}")).willSetStateTo("done"));
        wm.stubFor(get("/packages-async/status/h-1").inScenario("upload").whenScenarioStateIs("done")
                .willReturn(aResponse().withStatus(302).withHeader("Location", "/packages-async/results/h-1")));

        assertThat(client.getPackageUploadStatus(new AsyncHandle("h-1"))).isInstanceOf(AsyncStatus.Running.class);
        assertThat(client.getPackageUploadStatus(new AsyncHandle("h-1"))).isInstanceOf(AsyncStatus.Finished.class);
        // redirects are not followed
        wm.verify(0, getRequestedFor(urlEqualTo("/packages-async/results/h-1")));
    }

    @Test
    void awaitPollsUntilFinishedAndReturnsTheResult() {
        wm.stubFor(get("/packages-async/status/h-1").inScenario("await").whenScenarioStateIs(Scenario.STARTED)
                .willReturn(okJson("{\"executionState\":\"Running\"}")).willSetStateTo("done"));
        wm.stubFor(get("/packages-async/status/h-1").inScenario("await").whenScenarioStateIs("done")
                .willReturn(aResponse().withStatus(302)));
        wm.stubFor(get("/packages-async/results/h-1").willReturn(okJson(RESULT)));

        var result = client.awaitPackageUpload(new AsyncHandle("h-1"), Duration.ofSeconds(5), Duration.ofMillis(10));

        assertThat(result.success()).isTrue();
        wm.verify(2, getRequestedFor(urlEqualTo("/packages-async/status/h-1")));
        wm.verify(1, getRequestedFor(urlEqualTo("/packages-async/results/h-1")));
    }

    @Test
    void awaitTimesOutWhileTheUploadRuns() {
        wm.stubFor(get("/packages-async/status/h-1").willReturn(okJson("{\"executionState\":\"Running\"}")));

        assertThatThrownBy(() -> client.awaitPackageUpload(new AsyncHandle("h-1"), Duration.ofMillis(100),
                Duration.ofMillis(20))).isInstanceOf(AsyncTimeoutException.class);
        wm.verify(0, getRequestedFor(urlPathMatching("/packages-async/results/.*")));
    }

    @Test
    void unknownHandleIsPlainNotFound() {
        wm.stubFor(get(urlPathMatching("/packages-async/.*")).willReturn(aResponse().withStatus(404)));

        assertThatThrownBy(() -> client.getPackageUploadStatus(new AsyncHandle("gone")))
                .isInstanceOf(NotFoundException.class).isNotInstanceOf(PackageNotFoundException.class);
        assertThatThrownBy(() -> client.getPackageUploadResult(new AsyncHandle("gone")))
                .isInstanceOf(NotFoundException.class).isNotInstanceOf(PackageNotFoundException.class);
    }

    @Test
    void asyncUploadNeedsV32() {
        var v31 = AasxFileClient.builder(wm.baseUrl()).apiVersion(ApiVersion.V3_1).build();

        assertThatThrownBy(() -> v31.postPackageAsync(aasx("motor.aasx"), List.of()))
                .hasMessageContaining("requires V3.2");
        wm.verify(0, anyRequestedFor(anyUrl()));
    }
}
