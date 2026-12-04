package org.eclipse.slm.aas.clients.shellrepository;

import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import org.eclipse.digitaltwin.aas4j.v3.model.AssetAdministrationShell;
import org.eclipse.slm.aas.clients.core.error.NotFoundException;
import org.eclipse.slm.aas.clients.core.paging.PageRequest;
import org.eclipse.slm.aas.clients.core.query.AasQuery;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import java.time.Instant;
import java.util.List;

import static com.github.tomakehurst.wiremock.client.WireMock.*;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.eclipse.slm.aas.clients.shellrepository.Shells.*;

/** Query (V3.1), recent changes, signature and history (V3.2): WireMock only, BaSyx milestone-15 lacks them. */
class AasRepositoryClientQueryTest {

    @RegisterExtension
    static WireMockExtension wm = WireMockExtension.newInstance().options(wireMockConfig().dynamicPort()).build();

    private static final String QUERY_JSON =
            "{\"$condition\":{\"$eq\":[{\"$field\":\"$aas#idShort\"},{\"$strVal\":\"a\"}]}}";
    private static final String RECENT_PATH = "/shells/$recent-changes";

    private AasRepositoryClient client;

    @BeforeEach
    void setUp() {
        client = AasRepositoryClient.builder(wm.baseUrl()).build();
    }

    @Test
    void queryPostsQueryAndPagingAndDecodesBothResultForms() {
        wm.stubFor(post(urlPathEqualTo("/query/shells")).willReturn(okJson("""
                {"paging_metadata":{"cursor":"n1","resultType":"AssetAdministrationShell"},"result":[%s,"urn:x:aas:2"]}"""
                .formatted(shellJson(SHELL_ID, "a")))));

        var page = client.queryShells(AasQuery.parse(QUERY_JSON), new PageRequest(10, "c0"));

        assertThat(page.items()).extracting(AssetAdministrationShell::getId).containsExactly(SHELL_ID);
        assertThat(page.identifiers()).containsExactly("urn:x:aas:2");
        assertThat(page.nextCursor()).contains("n1");
        wm.verify(postRequestedFor(urlEqualTo("/query/shells?limit=10&cursor=c0"))
                .withRequestBody(equalToJson(QUERY_JSON)));
    }

    @Test
    void recentChangesSendAllFilterParametersAndDecodeEntries() {
        wm.stubFor(get(urlPathEqualTo(RECENT_PATH)).willReturn(okJson(page("n1", """
                {"type":"Created","id":"urn:x:aas:1","globalAssetId":"urn:x:asset:1",
                 "specificAssetIds":[{"name":"serial","value":"sn-1"}],"createdAt":"2026-12-01T00:00:00Z"}"""))));
        var filter = ShellRecentChangesFilter.none()
                .withAssetIds(List.of(assetId("serial", "sn-1"), assetId("globalAssetId", "urn:x:asset:1")))
                .withCreatedFrom(Instant.parse("2026-12-01T00:00:00Z"))
                .withUpdatedFrom(Instant.parse("2026-12-02T10:15:30Z"));

        var page = client.getRecentlyChangedShells(filter, PageRequest.of(5));

        var change = page.items().get(0);
        assertThat(change.id()).isEqualTo(SHELL_ID);
        assertThat(change.globalAssetId()).isEqualTo("urn:x:asset:1");
        assertThat(change.specificAssetIds()).singleElement()
                .satisfies(id -> assertThat(id.getValue()).isEqualTo("sn-1"));
        assertThat(change.updatedAt()).isNull();
        wm.verify(getRequestedFor(urlEqualTo(RECENT_PATH + "?assetIds=" + SERIAL_B64 + "&assetIds=" + GLOBAL_B64
                + "&createdFrom=2026-12-01T00%3A00%3A00Z&updatedFrom=2026-12-02T10%3A15%3A30Z&limit=5")));
    }

    @Test
    void streamAllRecentChangesFollowsCursor() {
        wm.stubFor(get(urlPathEqualTo(RECENT_PATH)).withQueryParam("cursor", absent())
                .willReturn(okJson(page("c1", "{\"type\":\"Created\",\"id\":\"urn:x:aas:1\"}"))));
        wm.stubFor(get(urlPathEqualTo(RECENT_PATH)).withQueryParam("cursor", equalTo("c1"))
                .willReturn(okJson(page(null, "{\"type\":\"Deleted\",\"id\":\"urn:x:aas:2\"}"))));

        assertThat(client.streamAllRecentlyChangedShells(ShellRecentChangesFilter.none(), 1)
                .map(ShellRecentChange::id)).containsExactly(SHELL_ID, "urn:x:aas:2");
    }

    @Test
    void signedAndHistoricShells() {
        wm.stubFor(get("/shells/" + SHELL_ID_B64 + "/$signed").willReturn(aResponse().withStatus(200)
                .withHeader("Content-Type", "text/plain").withBody("eyJhbGciOiJFUzI1NiJ9.e30.c2ln")));
        wm.stubFor(get(urlPathEqualTo("/shells/" + SHELL_ID_B64 + "/$history"))
                .willReturn(okJson(shellJson(SHELL_ID, "old"))));
        wm.stubFor(get(urlPathMatching("/shells/dXJuOng6YWFzOjI/.*")).willReturn(aResponse().withStatus(404)));

        assertThat(client.getSignedShell(SHELL_ID)).isEqualTo("eyJhbGciOiJFUzI1NiJ9.e30.c2ln");
        assertThat(client.getShellAtDate(SHELL_ID, Instant.parse("2026-01-01T00:00:00Z")).getIdShort())
                .isEqualTo("old");
        // 404 may mean "endpoint not supported" or "no version at that date", not necessarily "no such shell"
        assertThatThrownBy(() -> client.getSignedShell("urn:x:aas:2"))
                .isInstanceOf(NotFoundException.class).isNotInstanceOf(ShellNotFoundException.class);
        assertThatThrownBy(() -> client.getShellAtDate("urn:x:aas:2", Instant.EPOCH))
                .isInstanceOf(NotFoundException.class).isNotInstanceOf(ShellNotFoundException.class);
        wm.verify(getRequestedFor(urlEqualTo("/shells/" + SHELL_ID_B64 + "/$signed"))
                .withHeader("Accept", equalTo("text/plain")));
        wm.verify(getRequestedFor(urlEqualTo("/shells/" + SHELL_ID_B64 + "/$history?date=2026-01-01T00%3A00%3A00Z")));
    }
}
