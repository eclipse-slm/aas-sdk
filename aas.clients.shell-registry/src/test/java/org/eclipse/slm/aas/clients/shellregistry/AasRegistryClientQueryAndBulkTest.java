package org.eclipse.slm.aas.clients.shellregistry;

import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import org.eclipse.digitaltwin.aas4j.v3.model.AssetAdministrationShellDescriptor;
import org.eclipse.digitaltwin.aas4j.v3.model.AssetKind;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultSpecificAssetId;
import org.eclipse.slm.aas.clients.core.async.AsyncHandle;
import org.eclipse.slm.aas.clients.core.async.AsyncStatus;
import org.eclipse.slm.aas.clients.core.async.ExecutionState;
import org.eclipse.slm.aas.clients.core.paging.PageRequest;
import org.eclipse.slm.aas.clients.core.profile.OperationNotSupportedByProfileException;
import org.eclipse.slm.aas.clients.core.query.AasQuery;
import org.eclipse.slm.aas.clients.core.version.ApiVersion;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

import static com.github.tomakehurst.wiremock.client.WireMock.*;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static com.github.tomakehurst.wiremock.stubbing.Scenario.STARTED;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.eclipse.slm.aas.clients.shellregistry.Descriptors.shell;
import static org.eclipse.slm.aas.clients.shellregistry.Descriptors.shellJson;

class AasRegistryClientQueryAndBulkTest {

    @RegisterExtension
    static WireMockExtension wm = WireMockExtension.newInstance().options(wireMockConfig().dynamicPort()).build();

    private static final String QUERY_JSON =
            "{\"$condition\":{\"$eq\":[{\"$field\":\"$aasdesc#idShort\"},{\"$strVal\":\"a1\"}]}}";
    private static final String RECENT_PATH = "/shell-descriptors/$recent-changes";
    // Base64URL("urn:type:B")
    private static final String ENCODED_ASSET_TYPE = "dXJuOnR5cGU6Qg";
    // Base64URL({"name":"serial","value":"sn-1"}) and Base64URL({"name":"globalAssetId","value":"urn:asset:1"})
    private static final String ENCODED_SERIAL = "eyJuYW1lIjoic2VyaWFsIiwidmFsdWUiOiJzbi0xIn0";
    private static final String ENCODED_GLOBAL = "eyJuYW1lIjoiZ2xvYmFsQXNzZXRJZCIsInZhbHVlIjoidXJuOmFzc2V0OjEifQ";

    private AasRegistryClient client;

    @BeforeEach
    void setUp() {
        client = AasRegistryClient.builder(wm.baseUrl()).build();
    }

    // --- Query ------------------------------------------------------------------------------------

    @Test
    void queryPostsQueryAndPagingAndDecodesBothResultForms() {
        wm.stubFor(post(urlPathEqualTo("/query/shell-descriptors")).willReturn(okJson("""
                {"paging_metadata":{"cursor":"n1","resultType":"AssetAdministrationShellDescriptor"},
                 "result":[%s,"urn:x:aas:2"]}""".formatted(shellJson("urn:x:aas:1", "a1")))));

        var page = client.queryShellDescriptors(AasQuery.parse(QUERY_JSON), PageRequest.of(10));

        assertThat(page.items()).extracting(AssetAdministrationShellDescriptor::getId).containsExactly("urn:x:aas:1");
        assertThat(page.identifiers()).containsExactly("urn:x:aas:2");
        assertThat(page.nextCursor()).contains("n1");
        wm.verify(postRequestedFor(urlPathEqualTo("/query/shell-descriptors"))
                .withQueryParam("limit", equalTo("10"))
                .withQueryParam("cursor", absent())
                .withRequestBody(equalToJson(QUERY_JSON)));
    }

    // --- Recent changes ---------------------------------------------------------------------------

    @Test
    void recentChangesSendsAllFilterParameters() {
        wm.stubFor(get(urlPathEqualTo(RECENT_PATH)).willReturn(okJson(
                "{\"paging_metadata\":{\"cursor\":\"n1\"},\"result\":[" + shellJson("urn:x:aas:1", "a1") + "]}")));
        var filter = RecentChangesFilter.none()
                .withAssetKind(AssetKind.TYPE)
                .withAssetType("urn:type:B")
                .withAssetIds(List.of(
                        new DefaultSpecificAssetId.Builder().name("serial").value("sn-1").build(),
                        new DefaultSpecificAssetId.Builder().name("globalAssetId").value("urn:asset:1").build()))
                .withCreatedFrom(Instant.parse("2026-12-01T00:00:00Z"))
                .withUpdatedFrom(Instant.parse("2026-12-02T10:15:30Z"));

        var page = client.getRecentlyChangedShellDescriptors(filter, new PageRequest(5, "c0"));

        assertThat(page.items()).extracting(AssetAdministrationShellDescriptor::getId).containsExactly("urn:x:aas:1");
        assertThat(page.nextCursor()).contains("n1");
        wm.verify(getRequestedFor(urlPathEqualTo(RECENT_PATH))
                .withQueryParam("assetKind", equalTo("Type"))
                .withQueryParam("assetType", equalTo(ENCODED_ASSET_TYPE))
                .withQueryParam("assetIds", havingExactly(ENCODED_SERIAL, ENCODED_GLOBAL))
                .withQueryParam("createdFrom", equalTo("2026-12-01T00:00:00Z"))
                .withQueryParam("updatedFrom", equalTo("2026-12-02T10:15:30Z"))
                .withQueryParam("limit", equalTo("5"))
                .withQueryParam("cursor", equalTo("c0")));
    }

    @Test
    void recentChangesOmitsUnsetParameters() {
        wm.stubFor(get(urlPathEqualTo(RECENT_PATH)).willReturn(okJson("{\"paging_metadata\":{},\"result\":[]}")));

        assertThat(client.getRecentlyChangedShellDescriptors(RecentChangesFilter.none(), PageRequest.unpaged()).items())
                .isEmpty();
        wm.verify(getRequestedFor(urlEqualTo(RECENT_PATH)));
    }

    @Test
    void streamAllRecentChangesFollowsCursor() {
        wm.stubFor(get(urlPathEqualTo(RECENT_PATH)).withQueryParam("cursor", absent())
                .willReturn(okJson("{\"paging_metadata\":{\"cursor\":\"c1\"},\"result\":["
                        + shellJson("urn:x:aas:1", "a1") + "]}")));
        wm.stubFor(get(urlPathEqualTo(RECENT_PATH)).withQueryParam("cursor", equalTo("c1"))
                .willReturn(okJson("{\"paging_metadata\":{},\"result\":[" + shellJson("urn:x:aas:2", "a2") + "]}")));

        var filter = RecentChangesFilter.none().withUpdatedFrom(Instant.parse("2026-12-02T00:00:00Z"));

        assertThat(client.streamAllRecentlyChangedShellDescriptors(filter, 1).map(AssetAdministrationShellDescriptor::getId))
                .containsExactly("urn:x:aas:1", "urn:x:aas:2");
        wm.verify(2, getRequestedFor(urlPathEqualTo(RECENT_PATH))
                .withQueryParam("updatedFrom", equalTo("2026-12-02T00:00:00Z")));
    }

    @Test
    void recentChangesArgumentsAreCheckedBeforeAnyRequest() {
        assertThatThrownBy(() -> client.getRecentlyChangedShellDescriptors(null, PageRequest.unpaged()))
                .isInstanceOf(NullPointerException.class).hasMessage("filter");
        assertThatThrownBy(() -> client.getRecentlyChangedShellDescriptors(RecentChangesFilter.none(), null))
                .isInstanceOf(NullPointerException.class).hasMessage("pageRequest");
        assertThatThrownBy(() -> client.streamAllRecentlyChangedShellDescriptors(null))
                .isInstanceOf(NullPointerException.class).hasMessage("filter");
        assertThatThrownBy(() -> RecentChangesFilter.none().withAssetType(""))
                .isInstanceOf(IllegalArgumentException.class);
        wm.verify(0, anyRequestedFor(anyUrl()));
    }

    @Test
    void recentChangesFilterRejectsBlankAssetIdNameOrValueAtConstruction() {
        var withoutValue = List.<org.eclipse.digitaltwin.aas4j.v3.model.SpecificAssetId>of(
                new DefaultSpecificAssetId.Builder().name("serial").build());
        var blankName = List.<org.eclipse.digitaltwin.aas4j.v3.model.SpecificAssetId>of(
                new DefaultSpecificAssetId.Builder().name(" ").value("sn-1").build());
        assertThatThrownBy(() -> RecentChangesFilter.none().withAssetIds(withoutValue))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("value");
        assertThatThrownBy(() -> new RecentChangesFilter(null, null, blankName, null, null))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("name");
        wm.verify(0, anyRequestedFor(anyUrl()));
    }

    // --- Bulk -------------------------------------------------------------------------------------

    @Test
    void bulkPostReturnsHandleFromLocation() {
        wm.stubFor(post("/bulk/shell-descriptors").willReturn(aResponse().withStatus(202)
                .withHeader("Location", wm.baseUrl() + "/bulk/status/aDE")));

        var handle = client.postShellDescriptorsBulk(List.of(shell("urn:x:aas:1", "a"), shell("urn:x:aas:2", "b")));

        assertThat(handle).isEqualTo(new AsyncHandle("aDE"));
        wm.verify(postRequestedFor(urlEqualTo("/bulk/shell-descriptors"))
                .withRequestBody(matchingJsonPath("$[1].id", equalTo("urn:x:aas:2"))));
    }

    @Test
    void bulkPutAndDeleteSendBodies() {
        wm.stubFor(put("/bulk/shell-descriptors").willReturn(aResponse().withStatus(202)
                .withHeader("Location", "/bulk/status/aDI")));
        wm.stubFor(delete("/bulk/shell-descriptors").willReturn(aResponse().withStatus(202)
                .withHeader("Location", "/bulk/status/aDM")));

        assertThat(client.putShellDescriptorsBulk(List.of(shell("urn:x:aas:1", "a"))).handleId()).isEqualTo("aDI");
        assertThat(client.deleteShellDescriptorsBulk(List.of("urn:x:aas:1", "urn:x:aas:2")).handleId()).isEqualTo("aDM");

        wm.verify(putRequestedFor(urlEqualTo("/bulk/shell-descriptors"))
                .withRequestBody(matchingJsonPath("$[0].id", equalTo("urn:x:aas:1"))));
        wm.verify(deleteRequestedFor(urlEqualTo("/bulk/shell-descriptors"))
                .withRequestBody(equalToJson("[\"urn:x:aas:1\",\"urn:x:aas:2\"]")));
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
                .withBody("{\"messages\":[{\"messageType\":\"Error\",\"text\":\"urn:x:aas:2 invalid\"}]}")));

        var result = client.awaitBulkResult(new AsyncHandle("aDE"), Duration.ofSeconds(5), Duration.ofMillis(10));

        assertThat(result.success()).isFalse();
        assertThat(result.messages()).extracting("text").containsExactly("urn:x:aas:2 invalid");
        wm.verify(2, getRequestedFor(urlEqualTo("/bulk/status/aDE")));
    }

    @Test
    void successfulResult() {
        wm.stubFor(get("/bulk/result/aDE").willReturn(noContent()));

        assertThat(client.getBulkResult(new AsyncHandle("aDE")).success()).isTrue();
    }

    @Test
    void awaitFailsFastWithoutRequestsWhenVersionLacksBulk() {
        var v30 = AasRegistryClient.builder(wm.baseUrl()).apiVersion(ApiVersion.V3_0).build();

        assertThatThrownBy(() -> v30.awaitBulkResult(new AsyncHandle("aDE"), Duration.ofSeconds(1), Duration.ofMillis(10)))
                .isInstanceOf(OperationNotSupportedByProfileException.class);
        wm.verify(0, anyRequestedFor(anyUrl()));
    }

    @Test
    void bulkAndQueryArgumentsAreCheckedBeforeAnyRequest() {
        assertThatThrownBy(() -> client.queryShellDescriptors(null, PageRequest.unpaged()))
                .isInstanceOf(NullPointerException.class).hasMessage("query");
        assertThatThrownBy(() -> client.postShellDescriptorsBulk(null))
                .isInstanceOf(NullPointerException.class).hasMessage("descriptors");
        assertThatThrownBy(() -> client.deleteShellDescriptorsBulk(null))
                .isInstanceOf(NullPointerException.class).hasMessage("aasIds");
        assertThatThrownBy(() -> client.awaitBulkResult(new AsyncHandle("aDE"), null, Duration.ofMillis(10)))
                .isInstanceOf(NullPointerException.class).hasMessage("timeout");
        wm.verify(0, anyRequestedFor(anyUrl()));
    }
}
