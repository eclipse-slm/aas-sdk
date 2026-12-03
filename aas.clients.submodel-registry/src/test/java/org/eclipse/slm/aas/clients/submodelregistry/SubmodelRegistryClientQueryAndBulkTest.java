package org.eclipse.slm.aas.clients.submodelregistry;

import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import org.eclipse.digitaltwin.aas4j.v3.model.SubmodelDescriptor;
import org.eclipse.slm.aas.clients.core.async.AsyncHandle;
import org.eclipse.slm.aas.clients.core.profile.OperationNotSupportedByProfileException;
import org.eclipse.slm.aas.clients.core.version.ApiVersion;
import org.eclipse.slm.aas.clients.core.async.AsyncStatus;
import org.eclipse.slm.aas.clients.core.async.ExecutionState;
import org.eclipse.slm.aas.clients.core.paging.PageRequest;
import org.eclipse.slm.aas.clients.core.query.AasQuery;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import java.time.Duration;
import java.util.List;

import static com.github.tomakehurst.wiremock.client.WireMock.*;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static com.github.tomakehurst.wiremock.stubbing.Scenario.STARTED;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.eclipse.slm.aas.clients.submodelregistry.Descriptors.descriptor;
import static org.eclipse.slm.aas.clients.submodelregistry.Descriptors.json;

class SubmodelRegistryClientQueryAndBulkTest {

    @RegisterExtension
    static WireMockExtension wm = WireMockExtension.newInstance().options(wireMockConfig().dynamicPort()).build();

    private static final String QUERY_JSON =
            "{\"$condition\":{\"$eq\":[{\"$field\":\"$smdesc#idShort\"},{\"$strVal\":\"Nameplate\"}]}}";

    private SubmodelRegistryClient client;

    @BeforeEach
    void setUp() {
        client = SubmodelRegistryClient.builder(wm.baseUrl()).build();
    }

    @Test
    void queryPostsQueryAndPagingAndDecodesBothResultForms() {
        wm.stubFor(post(urlPathEqualTo("/query/submodel-descriptors")).willReturn(okJson("""
                {"paging_metadata":{"cursor":"n1","resultType":"SubmodelDescriptor"},
                 "result":[%s,"urn:x:2"]}""".formatted(json("urn:x:1", "Nameplate")))));

        var page = client.querySubmodelDescriptors(AasQuery.parse(QUERY_JSON), PageRequest.of(10));

        assertThat(page.items()).extracting(SubmodelDescriptor::getId).containsExactly("urn:x:1");
        assertThat(page.identifiers()).containsExactly("urn:x:2");
        assertThat(page.nextCursor()).contains("n1");
        wm.verify(postRequestedFor(urlPathEqualTo("/query/submodel-descriptors"))
                .withQueryParam("limit", equalTo("10"))
                .withQueryParam("cursor", absent())
                .withRequestBody(equalToJson(QUERY_JSON)));
    }

    @Test
    void bulkPostReturnsHandleFromLocation() {
        wm.stubFor(post("/bulk/submodel-descriptors").willReturn(aResponse().withStatus(202)
                .withHeader("Location", wm.baseUrl() + "/bulk/status/aDE")));

        var handle = client.postSubmodelDescriptorsBulk(List.of(descriptor("urn:x:1", "a"), descriptor("urn:x:2", "b")));

        assertThat(handle).isEqualTo(new AsyncHandle("aDE"));
        wm.verify(postRequestedFor(urlEqualTo("/bulk/submodel-descriptors"))
                .withRequestBody(matchingJsonPath("$[1].id", equalTo("urn:x:2"))));
    }

    @Test
    void bulkPutAndDeleteSendBodies() {
        wm.stubFor(put("/bulk/submodel-descriptors").willReturn(aResponse().withStatus(202)
                .withHeader("Location", "/bulk/status/aDI")));
        wm.stubFor(delete("/bulk/submodel-descriptors").willReturn(aResponse().withStatus(202)
                .withHeader("Location", "/bulk/status/aDM")));

        assertThat(client.putSubmodelDescriptorsBulk(List.of(descriptor("urn:x:1", "a"))).handleId()).isEqualTo("aDI");
        assertThat(client.deleteSubmodelDescriptorsBulk(List.of("urn:x:1", "urn:x:2")).handleId()).isEqualTo("aDM");

        wm.verify(deleteRequestedFor(urlEqualTo("/bulk/submodel-descriptors"))
                .withRequestBody(equalToJson("[\"urn:x:1\",\"urn:x:2\"]")));
    }

    @Test
    void statusDoesNotFollowRedirect() {
        wm.stubFor(get("/bulk/status/aDE").willReturn(aResponse().withStatus(302)
                .withHeader("Location", "/bulk/result/aDE")));

        assertThat(client.getBulkStatus(new AsyncHandle("aDE"))).isInstanceOf(AsyncStatus.Finished.class);
        wm.verify(0, getRequestedFor(urlEqualTo("/bulk/result/aDE")));
    }

    @Test
    void handleIdWithEncodedSlashIsKept() {
        wm.stubFor(get(urlEqualTo("/bulk/status/a%2Fb")).willReturn(okJson("{\"executionState\":\"Running\"}")));
        wm.stubFor(get(urlEqualTo("/bulk/result/a%2Fb")).willReturn(noContent()));

        assertThat(client.getBulkStatus(new AsyncHandle("a%2Fb"))).isInstanceOf(AsyncStatus.Running.class);
        assertThat(client.getBulkResult(new AsyncHandle("a%2Fb")).success()).isTrue();
    }

    @Test
    void awaitFailsFastWithoutRequestsWhenProfileLacksBulk() {
        var v30 = SubmodelRegistryClient.builder(wm.baseUrl()).apiVersion(ApiVersion.V3_0).build();

        assertThatThrownBy(() -> v30.awaitBulkResult(new AsyncHandle("aDE"), Duration.ofSeconds(1), Duration.ofMillis(10)))
                .isInstanceOf(OperationNotSupportedByProfileException.class);
        wm.verify(0, anyRequestedFor(anyUrl()));
    }

    @Test
    void statusRunning() {
        wm.stubFor(get("/bulk/status/aDE").willReturn(okJson("{\"executionState\":\"Running\",\"success\":false}")));

        assertThat(client.getBulkStatus(new AsyncHandle("aDE"))).isInstanceOfSatisfying(AsyncStatus.Running.class,
                r -> assertThat(r.result().executionState()).isEqualTo(ExecutionState.RUNNING));
    }

    @Test
    void awaitPollsStatusThenFetchesFailedResult() {
        wm.stubFor(get("/bulk/status/aDE").inScenario("bulk").whenScenarioStateIs(STARTED)
                .willReturn(okJson("{\"executionState\":\"Running\"}")).willSetStateTo("done"));
        wm.stubFor(get("/bulk/status/aDE").inScenario("bulk").whenScenarioStateIs("done")
                .willReturn(aResponse().withStatus(302).withHeader("Location", "/bulk/result/aDE")));
        wm.stubFor(get("/bulk/result/aDE").willReturn(aResponse().withStatus(400)
                .withHeader("Content-Type", "application/json")
                .withBody("{\"messages\":[{\"messageType\":\"Error\",\"text\":\"urn:x:2 invalid\"}]}")));

        var result = client.awaitBulkResult(new AsyncHandle("aDE"), Duration.ofSeconds(5), Duration.ofMillis(10));

        assertThat(result.success()).isFalse();
        assertThat(result.messages()).extracting("text").containsExactly("urn:x:2 invalid");
        wm.verify(2, getRequestedFor(urlEqualTo("/bulk/status/aDE")));
    }

    @Test
    void successfulResult() {
        wm.stubFor(get("/bulk/result/aDE").willReturn(noContent()));

        assertThat(client.getBulkResult(new AsyncHandle("aDE")).success()).isTrue();
    }
}
