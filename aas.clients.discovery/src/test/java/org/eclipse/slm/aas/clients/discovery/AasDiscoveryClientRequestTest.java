package org.eclipse.slm.aas.clients.discovery;

import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import org.eclipse.digitaltwin.aas4j.v3.model.SpecificAssetId;
import org.eclipse.slm.aas.clients.core.auth.BearerTokenAuthRequestInterceptor;
import org.eclipse.slm.aas.clients.core.error.BadRequestException;
import org.eclipse.slm.aas.clients.core.error.ConflictException;
import org.eclipse.slm.aas.clients.core.error.ServerErrorException;
import org.eclipse.slm.aas.clients.core.error.UnauthorizedException;
import org.eclipse.slm.aas.clients.core.paging.PageRequest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import java.util.List;

import static com.github.tomakehurst.wiremock.client.WireMock.*;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.eclipse.slm.aas.clients.discovery.AssetIds.globalAssetId;
import static org.eclipse.slm.aas.clients.discovery.AssetIds.serial;

class AasDiscoveryClientRequestTest {

    @RegisterExtension
    static WireMockExtension wm = WireMockExtension.newInstance().options(wireMockConfig().dynamicPort()).build();

    // Base64URL("urn:x:aas:1") without padding
    private static final String ENCODED_ID = "dXJuOng6YWFzOjE";
    private static final String LINKS_PATH = "/lookup/shells/" + ENCODED_ID;
    // Base64URL({"name":"serial","value":"sn-1"}) and Base64URL({"name":"globalAssetId","value":"urn:asset:1"})
    private static final String ENCODED_SERIAL = "eyJuYW1lIjoic2VyaWFsIiwidmFsdWUiOiJzbi0xIn0";
    private static final String ENCODED_GLOBAL = "eyJuYW1lIjoiZ2xvYmFsQXNzZXRJZCIsInZhbHVlIjoidXJuOmFzc2V0OjEifQ";
    private static final String LINKS_JSON =
            "[{\"name\":\"serial\",\"value\":\"sn-1\"},{\"name\":\"globalAssetId\",\"value\":\"urn:asset:1\"}]";
    // BaSyx discovery (milestone-15) answers errors with a bare message array instead of a Result
    private static final String BASYX_NOT_FOUND = "[{\"code\":404,\"messageType\":\"Error\","
            + "\"correlationId\":\"AssetLinkDoesNotExistException-404\","
            + "\"text\":\"Asset link for shell Id urn:x:aas:1 does not exist\"}]";

    private AasDiscoveryClient client;

    @BeforeEach
    void setUp() {
        client = AasDiscoveryClient.builder(wm.baseUrl())
                .auth(new BearerTokenAuthRequestInterceptor("t0k"))
                .build();
    }

    // --- GET /lookup/shells -----------------------------------------------------------------------

    @Test
    void lookupSendsEachAssetIdAsRepeatedBase64UrlJsonParameter() {
        wm.stubFor(get(urlPathEqualTo("/lookup/shells"))
                .willReturn(okJson("{\"paging_metadata\":{\"cursor\":\"urn:x:aas:1\"},\"result\":[\"urn:x:aas:1\"]}")));

        var page = client.getAllShellIdsByAssetIds(List.of(serial("sn-1"), globalAssetId("urn:asset:1")),
                PageRequest.of(1));

        assertThat(page.items()).containsExactly("urn:x:aas:1");
        assertThat(page.nextCursor()).contains("urn:x:aas:1");
        wm.verify(getRequestedFor(urlPathEqualTo("/lookup/shells"))
                .withQueryParam("assetIds", havingExactly(ENCODED_SERIAL, ENCODED_GLOBAL))
                .withQueryParam("limit", equalTo("1"))
                .withQueryParam("cursor", absent())
                .withHeader("Authorization", equalTo("Bearer t0k")));
    }

    @Test
    void lookupWithoutAssetIdsSendsNoAssetIdsParameter() {
        wm.stubFor(get(urlPathEqualTo("/lookup/shells")).willReturn(okJson("{\"paging_metadata\":{},\"result\":[]}")));

        assertThat(client.getAllShellIdsByAssetIds(List.of(), PageRequest.unpaged()).items()).isEmpty();
        wm.verify(getRequestedFor(urlEqualTo("/lookup/shells")));
    }

    @Test
    void lookupSendsRawIdCursorPercentEncoded() {
        wm.stubFor(get(urlPathEqualTo("/lookup/shells")).willReturn(okJson("{\"paging_metadata\":{},\"result\":[]}")));
        var cursor = "https://example.com/ids/aas/1?x=ä";

        client.getAllShellIdsByAssetIds(List.of(serial("sn-1")), new PageRequest(1, cursor));

        wm.verify(getRequestedFor(urlPathEqualTo("/lookup/shells")).withQueryParam("cursor", equalTo(cursor)));
    }

    @Test
    void streamAllLookupFollowsRawIdCursors() {
        wm.stubFor(get(urlPathEqualTo("/lookup/shells")).withQueryParam("cursor", absent())
                .willReturn(okJson("{\"paging_metadata\":{\"cursor\":\"urn:x:aas:1\"},\"result\":[\"urn:x:aas:1\"]}")));
        wm.stubFor(get(urlPathEqualTo("/lookup/shells")).withQueryParam("cursor", equalTo("urn:x:aas:1"))
                .willReturn(okJson("{\"paging_metadata\":{},\"result\":[\"urn:x:aas:2\"]}")));

        var stream = client.streamAllShellIdsByAssetIds(List.of(serial("sn-1")), 1);
        wm.verify(0, getRequestedFor(urlPathEqualTo("/lookup/shells")));

        assertThat(stream).containsExactly("urn:x:aas:1", "urn:x:aas:2");
        wm.verify(2, getRequestedFor(urlPathEqualTo("/lookup/shells"))
                .withQueryParam("assetIds", havingExactly(ENCODED_SERIAL))
                .withQueryParam("limit", equalTo("1")));
    }

    // --- POST /lookup/shellsByAssetLink -----------------------------------------------------------

    @Test
    void searchPostsAssetLinksWithPaging() {
        wm.stubFor(post(urlPathEqualTo("/lookup/shellsByAssetLink"))
                .willReturn(okJson("{\"paging_metadata\":{\"cursor\":\"n1\"},\"result\":[\"urn:x:aas:1\"]}")));

        var page = client.searchShellIdsByAssetLinks(
                List.of(AssetLink.of("serial", "sn-1"), AssetLink.globalAssetId("urn:asset:1")), PageRequest.of(10));

        assertThat(page.items()).containsExactly("urn:x:aas:1");
        assertThat(page.nextCursor()).contains("n1");
        wm.verify(postRequestedFor(urlPathEqualTo("/lookup/shellsByAssetLink"))
                .withHeader("Content-Type", containing("application/json"))
                .withQueryParam("limit", equalTo("10"))
                .withQueryParam("cursor", absent())
                .withRequestBody(equalToJson(LINKS_JSON)));
    }

    @Test
    void streamAllSearchResultsFollowCursor() {
        wm.stubFor(post(urlPathEqualTo("/lookup/shellsByAssetLink")).withQueryParam("cursor", absent())
                .willReturn(okJson("{\"paging_metadata\":{\"cursor\":\"c1\"},\"result\":[\"urn:x:aas:1\"]}")));
        wm.stubFor(post(urlPathEqualTo("/lookup/shellsByAssetLink")).withQueryParam("cursor", equalTo("c1"))
                .willReturn(okJson("{\"paging_metadata\":{},\"result\":[\"urn:x:aas:2\"]}")));

        assertThat(client.streamAllShellIdsByAssetLinks(List.of(AssetLink.of("serial", "sn-1"))))
                .containsExactly("urn:x:aas:1", "urn:x:aas:2");
        wm.verify(2, postRequestedFor(urlPathEqualTo("/lookup/shellsByAssetLink"))
                .withRequestBody(equalToJson("[{\"name\":\"serial\",\"value\":\"sn-1\"}]")));
    }

    // --- /lookup/shells/{aasIdentifier} -----------------------------------------------------------

    @Test
    void getAssetLinksEncodesIdAndDecodesSpecificAssetIds() {
        wm.stubFor(get(LINKS_PATH).willReturn(okJson(LINKS_JSON)));

        var links = client.getAssetLinks("urn:x:aas:1");

        assertThat(links).extracting(SpecificAssetId::getName).containsExactly("serial", "globalAssetId");
        assertThat(links).extracting(SpecificAssetId::getValue).containsExactly("sn-1", "urn:asset:1");
        wm.verify(getRequestedFor(urlEqualTo(LINKS_PATH)).withHeader("Authorization", equalTo("Bearer t0k")));
    }

    @Test
    void getAssetLinksTranslatesBasyxNotFound() {
        wm.stubFor(get(LINKS_PATH).willReturn(aResponse().withStatus(404)
                .withHeader("Content-Type", "application/json").withBody(BASYX_NOT_FOUND)));

        assertThatThrownBy(() -> client.getAssetLinks("urn:x:aas:1"))
                .isInstanceOfSatisfying(AssetLinksNotFoundException.class, e -> {
                    assertThat(e.getAasId()).isEqualTo("urn:x:aas:1");
                    assertThat(e.getStatus()).isEqualTo(404);
                    assertThat(e.getMessages()).extracting("text")
                            .containsExactly("Asset link for shell Id urn:x:aas:1 does not exist");
                });
        assertThat(client.findAssetLinks("urn:x:aas:1")).isEmpty();
    }

    @Test
    void findReturnsLinks() {
        wm.stubFor(get(LINKS_PATH).willReturn(okJson(LINKS_JSON)));

        assertThat(client.findAssetLinks("urn:x:aas:1")).hasValueSatisfying(links -> assertThat(links).hasSize(2));
    }

    @Test
    void findPropagatesServerError() {
        wm.stubFor(get(LINKS_PATH).willReturn(serverError()));

        assertThatThrownBy(() -> client.findAssetLinks("urn:x:aas:1")).isInstanceOf(ServerErrorException.class);
    }

    @Test
    void postSendsLinksAndReturnsCreatedLinks() {
        wm.stubFor(post(LINKS_PATH).willReturn(aResponse().withStatus(201)
                .withHeader("Content-Type", "application/json").withBody(LINKS_JSON)));

        var created = client.postAssetLinks("urn:x:aas:1", List.of(serial("sn-1"), globalAssetId("urn:asset:1")));

        assertThat(created).extracting(SpecificAssetId::getValue).containsExactly("sn-1", "urn:asset:1");
        wm.verify(postRequestedFor(urlEqualTo(LINKS_PATH))
                .withHeader("Content-Type", containing("application/json"))
                .withRequestBody(equalToJson(LINKS_JSON)));
    }

    @Test
    void postSendsExternalSubjectId() {
        wm.stubFor(post(LINKS_PATH).willReturn(aResponse().withStatus(201)
                .withHeader("Content-Type", "application/json").withBody("[]")));

        client.postAssetLinks("urn:x:aas:1", List.of(AssetIds.withExternalSubject("serial", "sn-1", "urn:ext")));

        wm.verify(postRequestedFor(urlEqualTo(LINKS_PATH))
                .withRequestBody(matchingJsonPath("$[0].externalSubjectId.type", equalTo("ExternalReference")))
                .withRequestBody(matchingJsonPath("$[0].externalSubjectId.keys[0].value", equalTo("urn:ext"))));
    }

    @Test
    void postConflictIsThrown() {
        wm.stubFor(post(LINKS_PATH).willReturn(aResponse().withStatus(409)));

        assertThatThrownBy(() -> client.postAssetLinks("urn:x:aas:1", List.of(serial("sn-1"))))
                .isInstanceOf(ConflictException.class);
    }

    @Test
    void deleteUsesEncodedIdAndTranslatesNotFound() {
        wm.stubFor(delete(LINKS_PATH).willReturn(noContent()));
        client.deleteAssetLinks("urn:x:aas:1");
        wm.verify(deleteRequestedFor(urlEqualTo(LINKS_PATH)));

        wm.stubFor(delete(LINKS_PATH).willReturn(aResponse().withStatus(404)
                .withHeader("Content-Type", "application/json").withBody(BASYX_NOT_FOUND)));
        assertThatThrownBy(() -> client.deleteAssetLinks("urn:x:aas:1"))
                .isInstanceOfSatisfying(AssetLinksNotFoundException.class,
                        e -> assertThat(e.getAasId()).isEqualTo("urn:x:aas:1"));
    }

    // --- Errors and arguments ---------------------------------------------------------------------

    @Test
    void otherErrorsKeepTheirType() {
        var assetIds = List.of(serial("sn-1"));
        wm.stubFor(get(urlPathEqualTo("/lookup/shells")).willReturn(aResponse().withStatus(400)));
        assertThatThrownBy(() -> client.getAllShellIdsByAssetIds(assetIds, PageRequest.unpaged()))
                .isInstanceOf(BadRequestException.class);

        wm.stubFor(get(urlPathEqualTo("/lookup/shells")).willReturn(aResponse().withStatus(401)));
        assertThatThrownBy(() -> client.getAllShellIdsByAssetIds(assetIds, PageRequest.unpaged()))
                .isInstanceOf(UnauthorizedException.class);

        wm.stubFor(get(urlPathEqualTo("/lookup/shells")).willReturn(serverError()));
        assertThatThrownBy(() -> client.getAllShellIdsByAssetIds(assetIds, PageRequest.unpaged()))
                .isInstanceOf(ServerErrorException.class);
    }

    @Test
    void nullArgumentsAreRejectedBeforeAnyRequest() {
        var links = List.of(serial("sn-1"));
        assertThatThrownBy(() -> client.getAllShellIdsByAssetIds(null, PageRequest.unpaged()))
                .isInstanceOf(NullPointerException.class).hasMessage("assetIds");
        assertThatThrownBy(() -> client.getAllShellIdsByAssetIds(links, null))
                .isInstanceOf(NullPointerException.class).hasMessage("pageRequest");
        assertThatThrownBy(() -> client.streamAllShellIdsByAssetIds(null))
                .isInstanceOf(NullPointerException.class).hasMessage("assetIds");
        assertThatThrownBy(() -> client.searchShellIdsByAssetLinks(null, PageRequest.unpaged()))
                .isInstanceOf(NullPointerException.class).hasMessage("assetLinks");
        assertThatThrownBy(() -> client.streamAllShellIdsByAssetLinks(null, 10))
                .isInstanceOf(NullPointerException.class).hasMessage("assetLinks");
        assertThatThrownBy(() -> client.streamAllShellIdsByAssetLinks(null))
                .isInstanceOf(NullPointerException.class).hasMessage("assetLinks");
        assertThatThrownBy(() -> client.streamAllShellIdsByAssetIds(null, 10))
                .isInstanceOf(NullPointerException.class).hasMessage("assetIds");
        assertThatThrownBy(() -> client.postAssetLinks(null, links))
                .isInstanceOf(NullPointerException.class).hasMessage("aasId");
        assertThatThrownBy(() -> client.getAssetLinks(null))
                .isInstanceOf(NullPointerException.class).hasMessage("aasId");
        assertThatThrownBy(() -> client.findAssetLinks(null))
                .isInstanceOf(NullPointerException.class).hasMessage("aasId");
        assertThatThrownBy(() -> client.postAssetLinks("urn:x:aas:1", null))
                .isInstanceOf(NullPointerException.class).hasMessage("assetLinks");
        assertThatThrownBy(() -> client.deleteAssetLinks(null))
                .isInstanceOf(NullPointerException.class).hasMessage("aasId");
        wm.verify(0, anyRequestedFor(anyUrl()));
    }

    @Test
    void invalidAssetIdsAndLinksAreRejectedBeforeAnyRequest() {
        assertThatThrownBy(() -> client.getAllShellIdsByAssetIds(List.of(AssetIds.assetId("serial", " ")),
                PageRequest.unpaged()))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("value");
        assertThatThrownBy(() -> AssetLink.of(" ", "v")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> AssetLink.of("n", "")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> AssetLink.of(null, "v")).isInstanceOf(NullPointerException.class).hasMessage("name");
        wm.verify(0, anyRequestedFor(anyUrl()));
    }

    @Test
    void streamRejectsInvalidAssetIdsImmediately() {
        var invalid = List.of(AssetIds.assetId("serial", " "));
        assertThatThrownBy(() -> client.streamAllShellIdsByAssetIds(invalid))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> client.streamAllShellIdsByAssetIds(invalid, 10))
                .isInstanceOf(IllegalArgumentException.class);
        wm.verify(0, anyRequestedFor(anyUrl()));
    }

    @Test
    void streamUsesSnapshotOfArgumentsTakenAtCreation() {
        wm.stubFor(get(urlPathEqualTo("/lookup/shells")).withQueryParam("cursor", absent())
                .willReturn(okJson("{\"paging_metadata\":{\"cursor\":\"c1\"},\"result\":[\"urn:x:aas:1\"]}")));
        wm.stubFor(get(urlPathEqualTo("/lookup/shells")).withQueryParam("cursor", equalTo("c1"))
                .willReturn(okJson("{\"paging_metadata\":{},\"result\":[\"urn:x:aas:2\"]}")));
        var assetIds = new java.util.ArrayList<>(List.of(serial("sn-1")));

        var stream = client.streamAllShellIdsByAssetIds(assetIds, 1);
        assetIds.add(globalAssetId("urn:asset:1"));

        assertThat(stream).containsExactly("urn:x:aas:1", "urn:x:aas:2");
        wm.verify(2, getRequestedFor(urlPathEqualTo("/lookup/shells"))
                .withQueryParam("assetIds", havingExactly(ENCODED_SERIAL)));
    }

    @Test
    void searchStreamUsesSnapshotOfAssetLinks() {
        wm.stubFor(post(urlPathEqualTo("/lookup/shellsByAssetLink")).withQueryParam("cursor", absent())
                .willReturn(okJson("{\"paging_metadata\":{\"cursor\":\"c1\"},\"result\":[\"urn:x:aas:1\"]}")));
        wm.stubFor(post(urlPathEqualTo("/lookup/shellsByAssetLink")).withQueryParam("cursor", equalTo("c1"))
                .willReturn(okJson("{\"paging_metadata\":{},\"result\":[\"urn:x:aas:2\"]}")));
        var links = new java.util.ArrayList<>(List.of(AssetLink.of("serial", "sn-1")));

        var stream = client.streamAllShellIdsByAssetLinks(links, 1);
        links.add(AssetLink.of("other", "x"));

        assertThat(stream).containsExactly("urn:x:aas:1", "urn:x:aas:2");
        wm.verify(2, postRequestedFor(urlPathEqualTo("/lookup/shellsByAssetLink"))
                .withRequestBody(equalToJson("[{\"name\":\"serial\",\"value\":\"sn-1\"}]")));
    }

    @Test
    void baseUrlWithPathPrefixIsKept() {
        wm.stubFor(get("/api/v3.0" + LINKS_PATH).willReturn(okJson(LINKS_JSON)));

        var prefixed = AasDiscoveryClient.builder(wm.baseUrl() + "/api/v3.0/").build();

        assertThat(prefixed.getAssetLinks("urn:x:aas:1")).hasSize(2);
    }
}
