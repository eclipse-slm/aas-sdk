package org.eclipse.slm.aas.clients.shellregistry;

import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import org.eclipse.digitaltwin.aas4j.v3.model.AssetAdministrationShellDescriptor;
import org.eclipse.digitaltwin.aas4j.v3.model.AssetKind;
import org.eclipse.slm.aas.clients.core.auth.BearerTokenAuthRequestInterceptor;
import org.eclipse.slm.aas.clients.core.error.BadRequestException;
import org.eclipse.slm.aas.clients.core.error.ConflictException;
import org.eclipse.slm.aas.clients.core.error.ServerErrorException;
import org.eclipse.slm.aas.clients.core.error.UnauthorizedException;
import org.eclipse.slm.aas.clients.core.paging.PageRequest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import static com.github.tomakehurst.wiremock.client.WireMock.*;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.eclipse.slm.aas.clients.shellregistry.Descriptors.shell;
import static org.eclipse.slm.aas.clients.shellregistry.Descriptors.shellJson;

class AasRegistryClientRequestTest {

    @RegisterExtension
    static WireMockExtension wm = WireMockExtension.newInstance().options(wireMockConfig().dynamicPort()).build();

    // Base64URL("urn:x:aas:1") without padding
    private static final String ENCODED_ID = "dXJuOng6YWFzOjE";
    // Base64URL("urn:type:B") without padding
    private static final String ENCODED_ASSET_TYPE = "dXJuOnR5cGU6Qg";

    private AasRegistryClient client;

    @BeforeEach
    void setUp() {
        client = AasRegistryClient.builder(wm.baseUrl())
                .auth(new BearerTokenAuthRequestInterceptor("t0k"))
                .build();
    }

    @Test
    void getByIdEncodesIdentifierAndSendsAuth() {
        wm.stubFor(get("/shell-descriptors/" + ENCODED_ID).willReturn(okJson(shellJson("urn:x:aas:1", "a1"))));

        var descriptor = client.getShellDescriptor("urn:x:aas:1");

        assertThat(descriptor.getId()).isEqualTo("urn:x:aas:1");
        assertThat(descriptor.getAssetKind()).isEqualTo(AssetKind.INSTANCE);
        assertThat(descriptor.getEndpoints()).singleElement()
                .satisfies(e -> assertThat(e.getProtocolInformation().getHref()).isEqualTo("http://localhost/shells/a1"));
        wm.verify(getRequestedFor(urlEqualTo("/shell-descriptors/" + ENCODED_ID))
                .withHeader("Authorization", equalTo("Bearer t0k")));
    }

    @Test
    void getByIdTranslatesNotFound() {
        wm.stubFor(get("/shell-descriptors/" + ENCODED_ID).willReturn(aResponse().withStatus(404)
                .withHeader("Content-Type", "application/json")
                .withBody("{\"messages\":[{\"code\":\"404\",\"text\":\"AasDescriptor 'urn:x:aas:1' not found.\"}]}")));

        assertThatThrownBy(() -> client.getShellDescriptor("urn:x:aas:1"))
                .isInstanceOfSatisfying(ShellDescriptorNotFoundException.class, e -> {
                    assertThat(e.getAasId()).isEqualTo("urn:x:aas:1");
                    assertThat(e.getStatus()).isEqualTo(404);
                    assertThat(e.getMessages()).extracting("text")
                            .containsExactly("AasDescriptor 'urn:x:aas:1' not found.");
                });
        assertThat(client.findShellDescriptor("urn:x:aas:1")).isEmpty();
    }

    @Test
    void findReturnsDescriptor() {
        wm.stubFor(get("/shell-descriptors/" + ENCODED_ID).willReturn(okJson(shellJson("urn:x:aas:1", "a1"))));

        assertThat(client.findShellDescriptor("urn:x:aas:1"))
                .map(AssetAdministrationShellDescriptor::getIdShort).contains("a1");
    }

    @Test
    void findPropagatesServerError() {
        wm.stubFor(get("/shell-descriptors/" + ENCODED_ID).willReturn(serverError()));

        assertThatThrownBy(() -> client.findShellDescriptor("urn:x:aas:1")).isInstanceOf(ServerErrorException.class);
    }

    @Test
    void getAllOmitsUnsetParameters() {
        wm.stubFor(get(urlPathEqualTo("/shell-descriptors"))
                .willReturn(okJson("{\"paging_metadata\":{},\"result\":[" + shellJson("urn:x:aas:1", "a1") + "]}")));

        var page = client.getAllShellDescriptors(PageRequest.unpaged());

        assertThat(page.items()).extracting(AssetAdministrationShellDescriptor::getId).containsExactly("urn:x:aas:1");
        assertThat(page.nextCursor()).isEmpty();
        wm.verify(getRequestedFor(urlEqualTo("/shell-descriptors")));
    }

    @Test
    void getAllSendsPagingAndEncodedFilters() {
        wm.stubFor(get(urlPathEqualTo("/shell-descriptors"))
                .willReturn(okJson("{\"paging_metadata\":{\"cursor\":\"next==\"},\"result\":[]}")));

        var filter = ShellDescriptorFilter.none().withAssetKind(AssetKind.NOT_APPLICABLE).withAssetType("urn:type:B");
        var page = client.getAllShellDescriptors(filter, new PageRequest(2, "abc=="));

        assertThat(page.nextCursor()).contains("next==");
        wm.verify(getRequestedFor(urlPathEqualTo("/shell-descriptors"))
                .withQueryParam("limit", equalTo("2"))
                .withQueryParam("cursor", equalTo("abc=="))
                .withQueryParam("assetKind", equalTo("NotApplicable"))
                .withQueryParam("assetType", equalTo(ENCODED_ASSET_TYPE)));
    }

    @Test
    void getAllEncodesSpecialCharactersInCursor() {
        wm.stubFor(get(urlPathEqualTo("/shell-descriptors"))
                .willReturn(okJson("{\"paging_metadata\":{},\"result\":[]}")));

        client.getAllShellDescriptors(new PageRequest(2, "a+b/c=="));

        wm.verify(getRequestedFor(urlPathEqualTo("/shell-descriptors"))
                .withQueryParam("cursor", equalTo("a+b/c==")));
        var rawUrl = wm.getAllServeEvents().get(0).getRequest().getUrl();
        // Apache HttpClient 5 re-encodes query values, so "/" is sent as %2F (equivalent)
        assertThat(rawUrl).contains("cursor=a%2Bb%2Fc%3D%3D");
    }

    @Test
    void streamAllFollowsCursor() {
        wm.stubFor(get(urlPathEqualTo("/shell-descriptors")).withQueryParam("cursor", absent())
                .willReturn(okJson("{\"paging_metadata\":{\"cursor\":\"c1\"},\"result\":["
                        + shellJson("urn:x:aas:1", "a1") + "]}")));
        wm.stubFor(get(urlPathEqualTo("/shell-descriptors")).withQueryParam("cursor", equalTo("c1"))
                .willReturn(okJson("{\"paging_metadata\":{},\"result\":[" + shellJson("urn:x:aas:2", "a2") + "]}")));

        var stream = client.streamAllShellDescriptors(1).map(AssetAdministrationShellDescriptor::getId);
        wm.verify(0, getRequestedFor(urlPathEqualTo("/shell-descriptors")));

        assertThat(stream).containsExactly("urn:x:aas:1", "urn:x:aas:2");
        wm.verify(2, getRequestedFor(urlPathEqualTo("/shell-descriptors")));
        wm.verify(getRequestedFor(urlPathEqualTo("/shell-descriptors")).withQueryParam("limit", equalTo("1"))
                .withQueryParam("cursor", equalTo("c1")));
    }

    @Test
    void streamAllWithFilterSendsFilterOnEveryPage() {
        wm.stubFor(get(urlPathEqualTo("/shell-descriptors")).withQueryParam("cursor", absent())
                .willReturn(okJson("{\"paging_metadata\":{\"cursor\":\"c1\"},\"result\":["
                        + shellJson("urn:x:aas:1", "a1") + "]}")));
        wm.stubFor(get(urlPathEqualTo("/shell-descriptors")).withQueryParam("cursor", equalTo("c1"))
                .willReturn(okJson("{\"paging_metadata\":{},\"result\":[" + shellJson("urn:x:aas:2", "a2") + "]}")));

        var ids = client.streamAllShellDescriptors(ShellDescriptorFilter.none().withAssetKind(AssetKind.TYPE), 1)
                .map(AssetAdministrationShellDescriptor::getId)
                .toList();

        assertThat(ids).containsExactly("urn:x:aas:1", "urn:x:aas:2");
        wm.verify(2, getRequestedFor(urlPathEqualTo("/shell-descriptors"))
                .withQueryParam("assetKind", equalTo("Type"))
                .withQueryParam("limit", equalTo("1")));
    }

    @Test
    void postSendsDescriptorJson() {
        wm.stubFor(post("/shell-descriptors").willReturn(aResponse().withStatus(201)
                .withHeader("Content-Type", "application/json").withBody(shellJson("urn:x:aas:1", "a1"))));

        var created = client.postShellDescriptor(shell("urn:x:aas:1", "a1"));

        assertThat(created.getId()).isEqualTo("urn:x:aas:1");
        wm.verify(postRequestedFor(urlEqualTo("/shell-descriptors"))
                .withHeader("Content-Type", containing("application/json"))
                .withRequestBody(matchingJsonPath("$.id", equalTo("urn:x:aas:1")))
                .withRequestBody(matchingJsonPath("$.assetKind", equalTo("Instance")))
                .withRequestBody(matchingJsonPath("$.endpoints[0].protocolInformation.href",
                        equalTo("http://localhost/shells/a1"))));
    }

    @Test
    void postConflictIsThrown() {
        wm.stubFor(post("/shell-descriptors").willReturn(aResponse().withStatus(409)));

        assertThatThrownBy(() -> client.postShellDescriptor(shell("urn:x:aas:1", "a1")))
                .isInstanceOf(ConflictException.class);
    }

    @Test
    void putUsesEncodedIdOfDescriptor() {
        wm.stubFor(put("/shell-descriptors/" + ENCODED_ID).willReturn(noContent()));

        client.putShellDescriptor(shell("urn:x:aas:1", "updated"));

        wm.verify(putRequestedFor(urlEqualTo("/shell-descriptors/" + ENCODED_ID))
                .withHeader("Content-Type", containing("application/json"))
                .withRequestBody(matchingJsonPath("$.idShort", equalTo("updated"))));
    }

    @Test
    void putAcceptsCreatedWithBody() {
        wm.stubFor(put("/shell-descriptors/" + ENCODED_ID).willReturn(aResponse().withStatus(201)
                .withHeader("Content-Type", "application/json").withBody(shellJson("urn:x:aas:1", "a1"))));

        client.putShellDescriptor(shell("urn:x:aas:1", "a1"));

        wm.verify(putRequestedFor(urlEqualTo("/shell-descriptors/" + ENCODED_ID)));
    }

    @Test
    void putTranslatesNotFound() {
        wm.stubFor(put("/shell-descriptors/" + ENCODED_ID).willReturn(notFound()));

        assertThatThrownBy(() -> client.putShellDescriptor(shell("urn:x:aas:1", "a1")))
                .isInstanceOfSatisfying(ShellDescriptorNotFoundException.class,
                        e -> assertThat(e.getAasId()).isEqualTo("urn:x:aas:1"));
    }

    @Test
    void upsertPostsThenPutsOnConflict() {
        wm.stubFor(post("/shell-descriptors").willReturn(aResponse().withStatus(409)));
        wm.stubFor(put("/shell-descriptors/" + ENCODED_ID).willReturn(noContent()));

        var result = client.upsertShellDescriptor(shell("urn:x:aas:1", "a1"));

        assertThat(result.getId()).isEqualTo("urn:x:aas:1");
        wm.verify(postRequestedFor(urlEqualTo("/shell-descriptors")));
        wm.verify(putRequestedFor(urlEqualTo("/shell-descriptors/" + ENCODED_ID))
                .withRequestBody(matchingJsonPath("$.id", equalTo("urn:x:aas:1")))
                .withRequestBody(matchingJsonPath("$.idShort", equalTo("a1"))));
    }

    @Test
    void upsertReturnsServerRepresentationAfterPost() {
        wm.stubFor(post("/shell-descriptors").willReturn(aResponse().withStatus(201)
                .withHeader("Content-Type", "application/json").withBody(shellJson("urn:x:aas:1", "fromServer"))));

        var result = client.upsertShellDescriptor(shell("urn:x:aas:1", "a1"));

        assertThat(result.getIdShort()).isEqualTo("fromServer");
        wm.verify(0, putRequestedFor(anyUrl()));
    }

    @Test
    void upsertTranslatesNotFoundOfPutAfterConflict() {
        wm.stubFor(post("/shell-descriptors").willReturn(aResponse().withStatus(409)));
        wm.stubFor(put("/shell-descriptors/" + ENCODED_ID).willReturn(notFound()));

        assertThatThrownBy(() -> client.upsertShellDescriptor(shell("urn:x:aas:1", "a1")))
                .isInstanceOfSatisfying(ShellDescriptorNotFoundException.class,
                        e -> assertThat(e.getAasId()).isEqualTo("urn:x:aas:1"));
    }

    @Test
    void deleteUsesEncodedIdAndTranslatesNotFound() {
        wm.stubFor(delete("/shell-descriptors/" + ENCODED_ID).willReturn(noContent()));
        client.deleteShellDescriptor("urn:x:aas:1");
        wm.verify(deleteRequestedFor(urlEqualTo("/shell-descriptors/" + ENCODED_ID)));

        wm.stubFor(delete("/shell-descriptors/" + ENCODED_ID).willReturn(notFound()));
        assertThatThrownBy(() -> client.deleteShellDescriptor("urn:x:aas:1"))
                .isInstanceOf(ShellDescriptorNotFoundException.class);
    }

    @Test
    void otherErrorsKeepTheirType() {
        wm.stubFor(get(urlPathEqualTo("/shell-descriptors")).willReturn(aResponse().withStatus(400)));
        assertThatThrownBy(() -> client.getAllShellDescriptors(PageRequest.unpaged()))
                .isInstanceOf(BadRequestException.class);

        wm.stubFor(get(urlPathEqualTo("/shell-descriptors")).willReturn(aResponse().withStatus(401)));
        assertThatThrownBy(() -> client.getAllShellDescriptors(PageRequest.unpaged()))
                .isInstanceOf(UnauthorizedException.class);

        wm.stubFor(get(urlPathEqualTo("/shell-descriptors")).willReturn(serverError()));
        assertThatThrownBy(() -> client.getAllShellDescriptors(PageRequest.unpaged()))
                .isInstanceOf(ServerErrorException.class);
    }

    @Test
    void nullArgumentsAreRejectedBeforeAnyRequest() {
        assertThatThrownBy(() -> client.getAllShellDescriptors(null))
                .isInstanceOf(NullPointerException.class).hasMessage("pageRequest");
        assertThatThrownBy(() -> client.getAllShellDescriptors(null, PageRequest.unpaged()))
                .isInstanceOf(NullPointerException.class).hasMessage("filter");
        assertThatThrownBy(() -> client.streamAllShellDescriptors((ShellDescriptorFilter) null))
                .isInstanceOf(NullPointerException.class).hasMessage("filter");
        assertThatThrownBy(() -> client.streamAllShellDescriptors(null, 10))
                .isInstanceOf(NullPointerException.class).hasMessage("filter");
        assertThatThrownBy(() -> client.getShellDescriptor(null))
                .isInstanceOf(NullPointerException.class).hasMessage("aasId");
        assertThatThrownBy(() -> client.findShellDescriptor(null))
                .isInstanceOf(NullPointerException.class).hasMessage("aasId");
        assertThatThrownBy(() -> client.postShellDescriptor(null))
                .isInstanceOf(NullPointerException.class).hasMessage("descriptor");
        assertThatThrownBy(() -> client.putShellDescriptor(null))
                .isInstanceOf(NullPointerException.class).hasMessage("descriptor");
        assertThatThrownBy(() -> client.upsertShellDescriptor(null))
                .isInstanceOf(NullPointerException.class).hasMessage("descriptor");
        assertThatThrownBy(() -> client.deleteShellDescriptor(null))
                .isInstanceOf(NullPointerException.class).hasMessage("aasId");
        wm.verify(0, anyRequestedFor(anyUrl()));
    }

    @Test
    void blankFilterValuesAndIdsAreRejected() {
        assertThatThrownBy(() -> ShellDescriptorFilter.none().withAssetType(" "))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("assetType");
        assertThatThrownBy(() -> client.getShellDescriptor(" "))
                .isInstanceOf(IllegalArgumentException.class);
        wm.verify(0, anyRequestedFor(anyUrl()));
    }

    @Test
    void baseUrlWithPathPrefixIsKept() {
        wm.stubFor(get("/api/v3.0/shell-descriptors/" + ENCODED_ID).willReturn(okJson(shellJson("urn:x:aas:1", "a1"))));

        var prefixed = AasRegistryClient.builder(wm.baseUrl() + "/api/v3.0/").build();

        assertThat(prefixed.getShellDescriptor("urn:x:aas:1").getId()).isEqualTo("urn:x:aas:1");
    }

    @Test
    void shellDescriptorWithoutIdSendsNoRequest() {
        var noId = shell(null, "a1");
        assertThatThrownBy(() -> client.putShellDescriptor(noId))
                .isInstanceOf(NullPointerException.class).hasMessage("descriptor.id");
        assertThatThrownBy(() -> client.upsertShellDescriptor(noId))
                .isInstanceOf(NullPointerException.class).hasMessage("descriptor.id");
        wm.verify(0, anyRequestedFor(anyUrl()));
    }
}
