package org.eclipse.slm.aas.clients.shellregistry;

import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import org.eclipse.digitaltwin.aas4j.v3.model.SubmodelDescriptor;
import org.eclipse.slm.aas.clients.core.error.ConflictException;
import org.eclipse.slm.aas.clients.core.error.ServerErrorException;
import org.eclipse.slm.aas.clients.core.paging.PageRequest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import static com.github.tomakehurst.wiremock.client.WireMock.*;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.eclipse.slm.aas.clients.shellregistry.Descriptors.submodel;
import static org.eclipse.slm.aas.clients.shellregistry.Descriptors.submodelJson;

class AasRegistryClientSubmodelDescriptorTest {

    @RegisterExtension
    static WireMockExtension wm = WireMockExtension.newInstance().options(wireMockConfig().dynamicPort()).build();

    // Base64URL("urn:x:aas:1") and Base64URL("urn:x:sm:1") without padding
    private static final String AAS = "dXJuOng6YWFzOjE";
    private static final String SM = "dXJuOng6c206MQ";
    private static final String LIST_PATH = "/shell-descriptors/" + AAS + "/submodel-descriptors";
    private static final String ITEM_PATH = LIST_PATH + "/" + SM;

    private AasRegistryClient client;

    @BeforeEach
    void setUp() {
        client = AasRegistryClient.builder(wm.baseUrl()).build();
    }

    @Test
    void getAllEncodesShellIdAndSendsPaging() {
        wm.stubFor(get(urlPathEqualTo(LIST_PATH)).willReturn(okJson(
                "{\"paging_metadata\":{\"cursor\":\"next==\"},\"result\":[" + submodelJson("urn:x:sm:1", "s1") + "]}")));

        var page = client.getAllSubmodelDescriptors("urn:x:aas:1", new PageRequest(2, "abc=="));

        assertThat(page.items()).extracting(SubmodelDescriptor::getId).containsExactly("urn:x:sm:1");
        assertThat(page.nextCursor()).contains("next==");
        wm.verify(getRequestedFor(urlPathEqualTo(LIST_PATH))
                .withQueryParam("limit", equalTo("2"))
                .withQueryParam("cursor", equalTo("abc==")));
    }

    @Test
    void getAllOfUnknownShellIsShellNotFound() {
        wm.stubFor(get(urlPathEqualTo(LIST_PATH)).willReturn(aResponse().withStatus(404)
                .withHeader("Content-Type", "application/json")
                .withBody("{\"messages\":[{\"code\":\"404\",\"text\":\"AasDescriptor 'urn:x:aas:1' not found.\"}]}")));

        assertThatThrownBy(() -> client.getAllSubmodelDescriptors("urn:x:aas:1", PageRequest.unpaged()))
                .isInstanceOfSatisfying(ShellDescriptorNotFoundException.class, e -> {
                    assertThat(e.getAasId()).isEqualTo("urn:x:aas:1");
                    assertThat(e.getMessages()).extracting("text")
                            .containsExactly("AasDescriptor 'urn:x:aas:1' not found.");
                });
    }

    @Test
    void streamAllFollowsCursor() {
        wm.stubFor(get(urlPathEqualTo(LIST_PATH)).withQueryParam("cursor", absent())
                .willReturn(okJson("{\"paging_metadata\":{\"cursor\":\"c1\"},\"result\":["
                        + submodelJson("urn:x:sm:1", "s1") + "]}")));
        wm.stubFor(get(urlPathEqualTo(LIST_PATH)).withQueryParam("cursor", equalTo("c1"))
                .willReturn(okJson("{\"paging_metadata\":{},\"result\":[" + submodelJson("urn:x:sm:2", "s2") + "]}")));

        var stream = client.streamAllSubmodelDescriptors("urn:x:aas:1", 1).map(SubmodelDescriptor::getId);
        wm.verify(0, getRequestedFor(urlPathEqualTo(LIST_PATH)));

        assertThat(stream).containsExactly("urn:x:sm:1", "urn:x:sm:2");
        wm.verify(2, getRequestedFor(urlPathEqualTo(LIST_PATH)).withQueryParam("limit", equalTo("1")));
    }

    @Test
    void streamAllWithServerDefaultPageSizeSendsNoLimit() {
        wm.stubFor(get(urlPathEqualTo(LIST_PATH))
                .willReturn(okJson("{\"paging_metadata\":{},\"result\":[" + submodelJson("urn:x:sm:1", "s1") + "]}")));

        assertThat(client.streamAllSubmodelDescriptors("urn:x:aas:1").map(SubmodelDescriptor::getId))
                .containsExactly("urn:x:sm:1");
        wm.verify(getRequestedFor(urlEqualTo(LIST_PATH)));
    }

    @Test
    void getByIdEncodesBothIdentifiers() {
        wm.stubFor(get(ITEM_PATH).willReturn(okJson(submodelJson("urn:x:sm:1", "s1"))));

        assertThat(client.getSubmodelDescriptor("urn:x:aas:1", "urn:x:sm:1").getIdShort()).isEqualTo("s1");
        assertThat(client.findSubmodelDescriptor("urn:x:aas:1", "urn:x:sm:1"))
                .map(SubmodelDescriptor::getId).contains("urn:x:sm:1");
        wm.verify(2, getRequestedFor(urlEqualTo(ITEM_PATH)));
    }

    @Test
    void getByIdTranslatesNotFoundAndFindReturnsEmpty() {
        wm.stubFor(get(ITEM_PATH).willReturn(aResponse().withStatus(404)
                .withHeader("Content-Type", "application/json")
                .withBody("{\"messages\":[{\"code\":\"404\","
                        + "\"text\":\"Submodel 'urn:x:sm:1' not found for descriptor 'urn:x:aas:1'.\"}]}")));

        assertThatThrownBy(() -> client.getSubmodelDescriptor("urn:x:aas:1", "urn:x:sm:1"))
                .isInstanceOfSatisfying(ShellSubmodelDescriptorNotFoundException.class, e -> {
                    assertThat(e.getAasId()).isEqualTo("urn:x:aas:1");
                    assertThat(e.getSubmodelId()).isEqualTo("urn:x:sm:1");
                    assertThat(e.getStatus()).isEqualTo(404);
                    assertThat(e.getMessages()).extracting("text")
                            .containsExactly("Submodel 'urn:x:sm:1' not found for descriptor 'urn:x:aas:1'.");
                });
        assertThat(client.findSubmodelDescriptor("urn:x:aas:1", "urn:x:sm:1")).isEmpty();
    }

    @Test
    void findPropagatesServerError() {
        wm.stubFor(get(ITEM_PATH).willReturn(serverError()));

        assertThatThrownBy(() -> client.findSubmodelDescriptor("urn:x:aas:1", "urn:x:sm:1"))
                .isInstanceOf(ServerErrorException.class);
    }

    @Test
    void postSendsDescriptorToShell() {
        wm.stubFor(post(LIST_PATH).willReturn(aResponse().withStatus(201)
                .withHeader("Content-Type", "application/json").withBody(submodelJson("urn:x:sm:1", "s1"))));

        var created = client.postSubmodelDescriptor("urn:x:aas:1", submodel("urn:x:sm:1", "s1"));

        assertThat(created.getId()).isEqualTo("urn:x:sm:1");
        wm.verify(postRequestedFor(urlEqualTo(LIST_PATH))
                .withHeader("Content-Type", containing("application/json"))
                .withRequestBody(matchingJsonPath("$.id", equalTo("urn:x:sm:1")))
                .withRequestBody(matchingJsonPath("$.endpoints[0].protocolInformation.href",
                        equalTo("http://localhost/submodels/s1"))));
    }

    @Test
    void postToUnknownShellIsShellNotFound() {
        wm.stubFor(post(LIST_PATH).willReturn(notFound()));

        assertThatThrownBy(() -> client.postSubmodelDescriptor("urn:x:aas:1", submodel("urn:x:sm:1", "s1")))
                .isInstanceOfSatisfying(ShellDescriptorNotFoundException.class,
                        e -> assertThat(e.getAasId()).isEqualTo("urn:x:aas:1"));
    }

    @Test
    void postConflictIsThrown() {
        wm.stubFor(post(LIST_PATH).willReturn(aResponse().withStatus(409)));

        assertThatThrownBy(() -> client.postSubmodelDescriptor("urn:x:aas:1", submodel("urn:x:sm:1", "s1")))
                .isInstanceOf(ConflictException.class);
    }

    @Test
    void putUsesEncodedIdsAndTranslatesNotFound() {
        wm.stubFor(put(ITEM_PATH).willReturn(noContent()));

        client.putSubmodelDescriptor("urn:x:aas:1", submodel("urn:x:sm:1", "updated"));

        wm.verify(putRequestedFor(urlEqualTo(ITEM_PATH))
                .withHeader("Content-Type", containing("application/json"))
                .withRequestBody(matchingJsonPath("$.idShort", equalTo("updated"))));

        wm.stubFor(put(ITEM_PATH).willReturn(notFound()));
        assertThatThrownBy(() -> client.putSubmodelDescriptor("urn:x:aas:1", submodel("urn:x:sm:1", "updated")))
                .isInstanceOfSatisfying(ShellSubmodelDescriptorNotFoundException.class, e -> {
                    assertThat(e.getAasId()).isEqualTo("urn:x:aas:1");
                    assertThat(e.getSubmodelId()).isEqualTo("urn:x:sm:1");
                });
    }

    @Test
    void upsertPostsThenPutsOnConflict() {
        wm.stubFor(post(LIST_PATH).willReturn(aResponse().withStatus(409)));
        wm.stubFor(put(ITEM_PATH).willReturn(noContent()));

        var result = client.upsertSubmodelDescriptor("urn:x:aas:1", submodel("urn:x:sm:1", "s1"));

        assertThat(result.getId()).isEqualTo("urn:x:sm:1");
        wm.verify(postRequestedFor(urlEqualTo(LIST_PATH)));
        wm.verify(putRequestedFor(urlEqualTo(ITEM_PATH)).withRequestBody(matchingJsonPath("$.idShort", equalTo("s1"))));
    }

    @Test
    void upsertTranslatesNotFoundOfPutAfterConflict() {
        wm.stubFor(post(LIST_PATH).willReturn(aResponse().withStatus(409)));
        wm.stubFor(put(ITEM_PATH).willReturn(notFound()));

        assertThatThrownBy(() -> client.upsertSubmodelDescriptor("urn:x:aas:1", submodel("urn:x:sm:1", "s1")))
                .isInstanceOf(ShellSubmodelDescriptorNotFoundException.class);
    }

    @Test
    void upsertOfUnknownShellIsShellNotFoundWithoutPut() {
        wm.stubFor(post(LIST_PATH).willReturn(notFound()));

        assertThatThrownBy(() -> client.upsertSubmodelDescriptor("urn:x:aas:1", submodel("urn:x:sm:1", "s1")))
                .isInstanceOf(ShellDescriptorNotFoundException.class);
        wm.verify(0, putRequestedFor(anyUrl()));
    }

    @Test
    void deleteUsesEncodedIdsAndTranslatesNotFound() {
        wm.stubFor(delete(ITEM_PATH).willReturn(noContent()));
        client.deleteSubmodelDescriptor("urn:x:aas:1", "urn:x:sm:1");
        wm.verify(deleteRequestedFor(urlEqualTo(ITEM_PATH)));

        wm.stubFor(delete(ITEM_PATH).willReturn(notFound()));
        assertThatThrownBy(() -> client.deleteSubmodelDescriptor("urn:x:aas:1", "urn:x:sm:1"))
                .isInstanceOf(ShellSubmodelDescriptorNotFoundException.class);
    }

    @Test
    void nullArgumentsAreRejectedBeforeAnyRequest() {
        var descriptor = submodel("urn:x:sm:1", "s1");
        assertThatThrownBy(() -> client.getAllSubmodelDescriptors(null, PageRequest.unpaged()))
                .isInstanceOf(NullPointerException.class).hasMessage("aasId");
        assertThatThrownBy(() -> client.getAllSubmodelDescriptors("urn:x:aas:1", null))
                .isInstanceOf(NullPointerException.class).hasMessage("pageRequest");
        assertThatThrownBy(() -> client.streamAllSubmodelDescriptors(null))
                .isInstanceOf(NullPointerException.class).hasMessage("aasId");
        assertThatThrownBy(() -> client.streamAllSubmodelDescriptors(null, 10))
                .isInstanceOf(NullPointerException.class).hasMessage("aasId");
        assertThatThrownBy(() -> client.getSubmodelDescriptor(null, "urn:x:sm:1"))
                .isInstanceOf(NullPointerException.class).hasMessage("aasId");
        assertThatThrownBy(() -> client.getSubmodelDescriptor("urn:x:aas:1", null))
                .isInstanceOf(NullPointerException.class).hasMessage("submodelId");
        assertThatThrownBy(() -> client.findSubmodelDescriptor("urn:x:aas:1", null))
                .isInstanceOf(NullPointerException.class).hasMessage("submodelId");
        assertThatThrownBy(() -> client.postSubmodelDescriptor(null, descriptor))
                .isInstanceOf(NullPointerException.class).hasMessage("aasId");
        assertThatThrownBy(() -> client.postSubmodelDescriptor("urn:x:aas:1", null))
                .isInstanceOf(NullPointerException.class).hasMessage("descriptor");
        assertThatThrownBy(() -> client.putSubmodelDescriptor("urn:x:aas:1", null))
                .isInstanceOf(NullPointerException.class).hasMessage("descriptor");
        assertThatThrownBy(() -> client.upsertSubmodelDescriptor(null, descriptor))
                .isInstanceOf(NullPointerException.class).hasMessage("aasId");
        assertThatThrownBy(() -> client.deleteSubmodelDescriptor("urn:x:aas:1", null))
                .isInstanceOf(NullPointerException.class).hasMessage("submodelId");
        wm.verify(0, anyRequestedFor(anyUrl()));
    }

    @Test
    void submodelDescriptorWithoutIdSendsNoRequest() {
        var noId = submodel(null, "s1");
        assertThatThrownBy(() -> client.putSubmodelDescriptor("urn:x:aas:1", noId))
                .isInstanceOf(NullPointerException.class).hasMessage("descriptor.id");
        assertThatThrownBy(() -> client.upsertSubmodelDescriptor("urn:x:aas:1", noId))
                .isInstanceOf(NullPointerException.class).hasMessage("descriptor.id");
        wm.verify(0, anyRequestedFor(anyUrl()));
    }
}
