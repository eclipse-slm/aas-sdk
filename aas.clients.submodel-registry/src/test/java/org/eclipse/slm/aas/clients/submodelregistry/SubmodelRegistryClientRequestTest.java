package org.eclipse.slm.aas.clients.submodelregistry;

import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import org.eclipse.digitaltwin.aas4j.v3.model.SubmodelDescriptor;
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
import static org.eclipse.slm.aas.clients.submodelregistry.Descriptors.descriptor;
import static org.eclipse.slm.aas.clients.submodelregistry.Descriptors.json;

class SubmodelRegistryClientRequestTest {

    @RegisterExtension
    static WireMockExtension wm = WireMockExtension.newInstance().options(wireMockConfig().dynamicPort()).build();

    // Base64URL("urn:x:1") without padding
    private static final String ENCODED_ID = "dXJuOng6MQ";

    private SubmodelRegistryClient client;

    @BeforeEach
    void setUp() {
        client = SubmodelRegistryClient.builder(wm.baseUrl())
                .auth(new BearerTokenAuthRequestInterceptor("t0k"))
                .build();
    }

    @Test
    void getByIdEncodesIdentifierAndSendsAuth() {
        wm.stubFor(get("/submodel-descriptors/" + ENCODED_ID).willReturn(okJson(json("urn:x:1", "s1"))));

        var descriptor = client.getSubmodelDescriptor("urn:x:1");

        assertThat(descriptor.getId()).isEqualTo("urn:x:1");
        wm.verify(getRequestedFor(urlEqualTo("/submodel-descriptors/" + ENCODED_ID))
                .withHeader("Authorization", equalTo("Bearer t0k")));
    }

    @Test
    void getByIdTranslatesNotFound() {
        wm.stubFor(get("/submodel-descriptors/" + ENCODED_ID).willReturn(aResponse().withStatus(404)
                .withHeader("Content-Type", "application/json")
                .withBody("{\"messages\":[{\"code\":\"404\",\"text\":\"Submodel 'urn:x:1' not found.\"}]}")));

        assertThatThrownBy(() -> client.getSubmodelDescriptor("urn:x:1"))
                .isInstanceOfSatisfying(SubmodelDescriptorNotFoundException.class, e -> {
                    assertThat(e.getSubmodelId()).isEqualTo("urn:x:1");
                    assertThat(e.getStatus()).isEqualTo(404);
                    assertThat(e.getMessages()).extracting("text").containsExactly("Submodel 'urn:x:1' not found.");
                });
        assertThat(client.findSubmodelDescriptor("urn:x:1")).isEmpty();
    }

    @Test
    void findReturnsDescriptor() {
        wm.stubFor(get("/submodel-descriptors/" + ENCODED_ID).willReturn(okJson(json("urn:x:1", "s1"))));

        assertThat(client.findSubmodelDescriptor("urn:x:1")).map(SubmodelDescriptor::getIdShort).contains("s1");
    }

    @Test
    void getAllOmitsUnsetPagingParameters() {
        wm.stubFor(get(urlPathEqualTo("/submodel-descriptors"))
                .willReturn(okJson("{\"paging_metadata\":{},\"result\":[" + json("urn:x:1", "s1") + "]}")));

        var page = client.getAllSubmodelDescriptors(PageRequest.unpaged());

        assertThat(page.items()).extracting(SubmodelDescriptor::getId).containsExactly("urn:x:1");
        assertThat(page.nextCursor()).isEmpty();
        wm.verify(getRequestedFor(urlEqualTo("/submodel-descriptors")));
    }

    @Test
    void getAllSendsLimitAndCursor() {
        wm.stubFor(get(urlPathEqualTo("/submodel-descriptors"))
                .willReturn(okJson("{\"paging_metadata\":{\"cursor\":\"next==\"},\"result\":[]}")));

        var page = client.getAllSubmodelDescriptors(new PageRequest(2, "abc=="));

        assertThat(page.nextCursor()).contains("next==");
        wm.verify(getRequestedFor(urlPathEqualTo("/submodel-descriptors"))
                .withQueryParam("limit", equalTo("2"))
                .withQueryParam("cursor", equalTo("abc==")));
    }

    @Test
    void getAllEncodesSpecialCharactersInCursor() {
        wm.stubFor(get(urlPathEqualTo("/submodel-descriptors"))
                .willReturn(okJson("{\"paging_metadata\":{},\"result\":[]}")));

        client.getAllSubmodelDescriptors(new PageRequest(2, "a+b/c=="));

        wm.verify(getRequestedFor(urlPathEqualTo("/submodel-descriptors"))
                .withQueryParam("cursor", equalTo("a+b/c==")));
        var rawUrl = wm.getAllServeEvents().get(0).getRequest().getUrl();
        // Apache HttpClient 5 re-encodes query values, so "/" is sent as %2F (equivalent)
        assertThat(rawUrl).contains("cursor=a%2Bb%2Fc%3D%3D");
    }

    @Test
    void streamAllFollowsCursor() {
        wm.stubFor(get(urlPathEqualTo("/submodel-descriptors")).withQueryParam("cursor", absent())
                .willReturn(okJson("{\"paging_metadata\":{\"cursor\":\"c1\"},\"result\":[" + json("urn:x:1", "s1") + "]}")));
        wm.stubFor(get(urlPathEqualTo("/submodel-descriptors")).withQueryParam("cursor", equalTo("c1"))
                .willReturn(okJson("{\"paging_metadata\":{},\"result\":[" + json("urn:x:2", "s2") + "]}")));

        var stream = client.streamAllSubmodelDescriptors(1).map(SubmodelDescriptor::getId);
        wm.verify(0, getRequestedFor(urlPathEqualTo("/submodel-descriptors")));

        assertThat(stream).containsExactly("urn:x:1", "urn:x:2");
        wm.verify(2, getRequestedFor(urlPathEqualTo("/submodel-descriptors")));
        wm.verify(getRequestedFor(urlPathEqualTo("/submodel-descriptors")).withQueryParam("limit", equalTo("1"))
                .withQueryParam("cursor", equalTo("c1")));
    }

    @Test
    void postSendsDescriptorJson() {
        wm.stubFor(post("/submodel-descriptors").willReturn(aResponse().withStatus(201)
                .withHeader("Content-Type", "application/json").withBody(json("urn:x:1", "s1"))));

        var created = client.postSubmodelDescriptor(descriptor("urn:x:1", "s1"));

        assertThat(created.getId()).isEqualTo("urn:x:1");
        wm.verify(postRequestedFor(urlEqualTo("/submodel-descriptors"))
                .withHeader("Content-Type", containing("application/json"))
                .withRequestBody(matchingJsonPath("$.id", equalTo("urn:x:1")))
                .withRequestBody(matchingJsonPath("$.endpoints[0].protocolInformation.href",
                        equalTo("http://localhost/submodels/s1"))));
    }

    @Test
    void postConflictIsThrown() {
        wm.stubFor(post("/submodel-descriptors").willReturn(aResponse().withStatus(409)));

        assertThatThrownBy(() -> client.postSubmodelDescriptor(descriptor("urn:x:1", "s1")))
                .isInstanceOf(ConflictException.class);
    }

    @Test
    void putUsesEncodedIdOfDescriptor() {
        wm.stubFor(put("/submodel-descriptors/" + ENCODED_ID).willReturn(noContent()));

        client.putSubmodelDescriptor(descriptor("urn:x:1", "updated"));

        wm.verify(putRequestedFor(urlEqualTo("/submodel-descriptors/" + ENCODED_ID))
                .withHeader("Content-Type", containing("application/json"))
                .withRequestBody(matchingJsonPath("$.idShort", equalTo("updated"))));
    }

    @Test
    void putAcceptsCreatedWithBody() {
        wm.stubFor(put("/submodel-descriptors/" + ENCODED_ID).willReturn(aResponse().withStatus(201)
                .withHeader("Content-Type", "application/json").withBody(json("urn:x:1", "s1"))));

        client.putSubmodelDescriptor(descriptor("urn:x:1", "s1"));

        wm.verify(putRequestedFor(urlEqualTo("/submodel-descriptors/" + ENCODED_ID)));
    }

    @Test
    void upsertPostsThenPutsOnConflict() {
        wm.stubFor(post("/submodel-descriptors").willReturn(aResponse().withStatus(409)));
        wm.stubFor(put("/submodel-descriptors/" + ENCODED_ID).willReturn(noContent()));

        var result = client.upsertSubmodelDescriptor(descriptor("urn:x:1", "s1"));

        assertThat(result.getId()).isEqualTo("urn:x:1");
        wm.verify(postRequestedFor(urlEqualTo("/submodel-descriptors")));
        wm.verify(putRequestedFor(urlEqualTo("/submodel-descriptors/" + ENCODED_ID))
                .withRequestBody(matchingJsonPath("$.id", equalTo("urn:x:1")))
                .withRequestBody(matchingJsonPath("$.idShort", equalTo("s1"))));
    }

    @Test
    void upsertTranslatesNotFoundOfPutAfterConflict() {
        wm.stubFor(post("/submodel-descriptors").willReturn(aResponse().withStatus(409)));
        wm.stubFor(put("/submodel-descriptors/" + ENCODED_ID).willReturn(notFound()));

        assertThatThrownBy(() -> client.upsertSubmodelDescriptor(descriptor("urn:x:1", "s1")))
                .isInstanceOfSatisfying(SubmodelDescriptorNotFoundException.class,
                        e -> assertThat(e.getSubmodelId()).isEqualTo("urn:x:1"));
    }

    @Test
    void putTranslatesNotFound() {
        wm.stubFor(put("/submodel-descriptors/" + ENCODED_ID).willReturn(notFound()));

        assertThatThrownBy(() -> client.putSubmodelDescriptor(descriptor("urn:x:1", "s1")))
                .isInstanceOfSatisfying(SubmodelDescriptorNotFoundException.class,
                        e -> assertThat(e.getSubmodelId()).isEqualTo("urn:x:1"));
    }

    @Test
    void findPropagatesServerError() {
        wm.stubFor(get("/submodel-descriptors/" + ENCODED_ID).willReturn(serverError()));

        assertThatThrownBy(() -> client.findSubmodelDescriptor("urn:x:1")).isInstanceOf(ServerErrorException.class);
    }

    @Test
    void nullArgumentsAreRejectedBeforeAnyRequest() {
        assertThatThrownBy(() -> client.getAllSubmodelDescriptors(null))
                .isInstanceOf(NullPointerException.class).hasMessage("pageRequest");
        assertThatThrownBy(() -> client.getSubmodelDescriptor(null))
                .isInstanceOf(NullPointerException.class).hasMessage("submodelId");
        assertThatThrownBy(() -> client.findSubmodelDescriptor(null))
                .isInstanceOf(NullPointerException.class).hasMessage("submodelId");
        assertThatThrownBy(() -> client.postSubmodelDescriptor(null))
                .isInstanceOf(NullPointerException.class).hasMessage("descriptor");
        assertThatThrownBy(() -> client.putSubmodelDescriptor(null))
                .isInstanceOf(NullPointerException.class).hasMessage("descriptor");
        assertThatThrownBy(() -> client.upsertSubmodelDescriptor(null))
                .isInstanceOf(NullPointerException.class).hasMessage("descriptor");
        assertThatThrownBy(() -> client.deleteSubmodelDescriptor(null))
                .isInstanceOf(NullPointerException.class).hasMessage("submodelId");
        wm.verify(0, anyRequestedFor(anyUrl()));
    }

    @Test
    void deleteUsesEncodedIdAndTranslatesNotFound() {
        wm.stubFor(delete("/submodel-descriptors/" + ENCODED_ID).willReturn(noContent()));
        client.deleteSubmodelDescriptor("urn:x:1");
        wm.verify(deleteRequestedFor(urlEqualTo("/submodel-descriptors/" + ENCODED_ID)));

        wm.stubFor(delete("/submodel-descriptors/" + ENCODED_ID).willReturn(notFound()));
        assertThatThrownBy(() -> client.deleteSubmodelDescriptor("urn:x:1"))
                .isInstanceOf(SubmodelDescriptorNotFoundException.class);
    }

    @Test
    void otherErrorsKeepTheirType() {
        wm.stubFor(get(urlPathEqualTo("/submodel-descriptors")).willReturn(aResponse().withStatus(400)));
        assertThatThrownBy(() -> client.getAllSubmodelDescriptors(PageRequest.unpaged()))
                .isInstanceOf(BadRequestException.class);

        wm.stubFor(get(urlPathEqualTo("/submodel-descriptors")).willReturn(aResponse().withStatus(401)));
        assertThatThrownBy(() -> client.getAllSubmodelDescriptors(PageRequest.unpaged()))
                .isInstanceOf(UnauthorizedException.class);

        wm.stubFor(get(urlPathEqualTo("/submodel-descriptors")).willReturn(serverError()));
        assertThatThrownBy(() -> client.getAllSubmodelDescriptors(PageRequest.unpaged()))
                .isInstanceOf(ServerErrorException.class);
    }

    @Test
    void baseUrlWithPathPrefixIsKept() {
        wm.stubFor(get("/api/v3.0/submodel-descriptors/" + ENCODED_ID).willReturn(okJson(json("urn:x:1", "s1"))));

        var prefixed = SubmodelRegistryClient.builder(wm.baseUrl() + "/api/v3.0/").build();

        assertThat(prefixed.getSubmodelDescriptor("urn:x:1").getId()).isEqualTo("urn:x:1");
    }

    @Test
    void descriptorWithoutIdSendsNoRequest() {
        var noId = descriptor(null, "s1");
        assertThatThrownBy(() -> client.putSubmodelDescriptor(noId))
                .isInstanceOf(NullPointerException.class).hasMessage("descriptor.id");
        assertThatThrownBy(() -> client.upsertSubmodelDescriptor(noId))
                .isInstanceOf(NullPointerException.class).hasMessage("descriptor.id");
        wm.verify(0, anyRequestedFor(anyUrl()));
    }
}
