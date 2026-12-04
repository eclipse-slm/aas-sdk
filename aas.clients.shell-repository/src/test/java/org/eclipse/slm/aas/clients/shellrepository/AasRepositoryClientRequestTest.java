package org.eclipse.slm.aas.clients.shellrepository;

import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import org.eclipse.digitaltwin.aas4j.v3.model.AssetAdministrationShell;
import org.eclipse.slm.aas.clients.core.auth.BearerTokenAuthRequestInterceptor;
import org.eclipse.slm.aas.clients.core.error.ConflictException;
import org.eclipse.slm.aas.clients.core.error.NotFoundException;
import org.eclipse.slm.aas.clients.core.paging.PageRequest;
import org.eclipse.slm.aas.clients.core.serialization.SerializationFormat;
import org.eclipse.slm.aas.clients.core.valueonly.ValueOnly;
import org.eclipse.slm.aas.clients.core.version.ApiVersion;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static com.github.tomakehurst.wiremock.client.WireMock.*;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.eclipse.slm.aas.clients.shellrepository.Shells.*;

class AasRepositoryClientRequestTest {

    @RegisterExtension
    static WireMockExtension wm = WireMockExtension.newInstance().options(wireMockConfig().dynamicPort()).build();

    private AasRepositoryClient client;

    @BeforeEach
    void setUp() {
        client = AasRepositoryClient.builder(wm.baseUrl()).auth(new BearerTokenAuthRequestInterceptor("t0k")).build();
    }

    @Test
    void getAllShellsSendsRepeatedAssetIdsIdShortAndPaging() {
        wm.stubFor(get(urlPathEqualTo("/shells")).willReturn(okJson(page("c2", shellJson(SHELL_ID, "a")))));
        var filter = ShellFilter.none().withIdShort("a")
                .withAssetIds(List.of(assetId("serial", "sn-1"), assetId("globalAssetId", "urn:x:asset:1")));

        var page = client.getAllShells(filter, new PageRequest(5, "c1"));

        assertThat(page.items()).extracting(AssetAdministrationShell::getId).containsExactly(SHELL_ID);
        assertThat(page.nextCursor()).contains("c2");
        wm.verify(getRequestedFor(urlEqualTo("/shells?assetIds=" + SERIAL_B64 + "&assetIds=" + GLOBAL_B64
                + "&idShort=a&limit=5&cursor=c1")).withHeader("Authorization", equalTo("Bearer t0k")));
    }

    @Test
    void unsetFilterIsNotSentAndStreamFollowsCursor() {
        wm.stubFor(get(urlPathEqualTo("/shells")).withQueryParam("cursor", absent())
                .willReturn(okJson(page("c1", shellJson(SHELL_ID, "a")))));
        wm.stubFor(get(urlPathEqualTo("/shells")).withQueryParam("cursor", equalTo("c1"))
                .willReturn(okJson(page(null, shellJson("urn:x:aas:2", "b")))));

        assertThat(client.streamAllShells().map(AssetAdministrationShell::getId))
                .containsExactly(SHELL_ID, "urn:x:aas:2");
        wm.verify(getRequestedFor(urlEqualTo("/shells")));
        wm.verify(getRequestedFor(urlEqualTo("/shells?cursor=c1")));
    }

    @Test
    void referencePage() {
        wm.stubFor(get(urlPathEqualTo("/shells/$reference")).willReturn(okJson(page(null,
                "{\"type\":\"ModelReference\",\"keys\":[{\"type\":\"AssetAdministrationShell\",\"value\":\"urn:x:aas:1\"}]}"))));

        var references = client.getAllShellsReference(ShellFilter.none().withIdShort("a"), PageRequest.of(3));

        assertThat(references.items().get(0).getKeys().get(0).getValue()).isEqualTo(SHELL_ID);
        wm.verify(getRequestedFor(urlEqualTo("/shells/$reference?idShort=a&limit=3")));
    }

    @Test
    void postGetPutAndDeleteShell() {
        wm.stubFor(post("/shells").willReturn(aResponse().withStatus(201)
                .withHeader("Content-Type", "application/json").withBody(shellJson(SHELL_ID, "a"))));
        wm.stubFor(get("/shells/" + SHELL_ID_B64).willReturn(okJson(shellJson(SHELL_ID, "a"))));
        wm.stubFor(put("/shells/" + SHELL_ID_B64).willReturn(noContent()));
        wm.stubFor(delete("/shells/" + SHELL_ID_B64).willReturn(noContent()));

        assertThat(client.postShell(shell(SHELL_ID, "a")).getIdShort()).isEqualTo("a");
        assertThat(client.getShell(SHELL_ID).getId()).isEqualTo(SHELL_ID);
        client.putShell(shell(SHELL_ID, "renamed"));
        client.deleteShell(SHELL_ID);

        wm.verify(postRequestedFor(urlEqualTo("/shells")).withHeader("Content-Type", containing("application/json"))
                .withRequestBody(matchingJsonPath("$.id", equalTo(SHELL_ID))));
        wm.verify(putRequestedFor(urlEqualTo("/shells/" + SHELL_ID_B64))
                .withRequestBody(matchingJsonPath("$.idShort", equalTo("renamed"))));
        wm.verify(deleteRequestedFor(urlEqualTo("/shells/" + SHELL_ID_B64)));
    }

    @Test
    void notFoundOnOneShellIsShellNotFound() {
        wm.stubFor(any(urlPathMatching("/shells/" + SHELL_ID_B64 + ".*")).willReturn(aResponse().withStatus(404)));

        assertThatThrownBy(() -> client.getShell(SHELL_ID)).isInstanceOfSatisfying(ShellNotFoundException.class,
                e -> assertThat(e.getAasId()).isEqualTo(SHELL_ID));
        assertThat(client.findShell(SHELL_ID)).isEmpty();
        assertThatThrownBy(() -> client.putShell(shell(SHELL_ID, "a"))).isInstanceOf(ShellNotFoundException.class);
        assertThatThrownBy(() -> client.deleteShell(SHELL_ID)).isInstanceOf(ShellNotFoundException.class);
        assertThatThrownBy(() -> client.shell(SHELL_ID).getAssetInformation())
                .isInstanceOf(NotFoundException.class).isNotInstanceOf(ShellNotFoundException.class);
    }

    @Test
    void upsertPostsOnceAndFallsBackToPutOnConflict() {
        wm.stubFor(post("/shells").willReturn(aResponse().withStatus(409)));
        wm.stubFor(put("/shells/" + SHELL_ID_B64).willReturn(noContent()));
        var shell = shell(SHELL_ID, "a");

        assertThat(client.upsertShell(shell)).isSameAs(shell);

        assertThat(requestsInOrder()).containsExactly("POST /shells", "PUT /shells/" + SHELL_ID_B64);
        wm.verify(1, putRequestedFor(urlEqualTo("/shells/" + SHELL_ID_B64))
                .withRequestBody(matchingJsonPath("$.id", equalTo(SHELL_ID)))
                .withRequestBody(matchingJsonPath("$.idShort", equalTo("a"))));
    }

    @Test
    void upsertReturnsTheServerRepresentationWhenPostCreates() {
        wm.stubFor(post("/shells").willReturn(aResponse().withStatus(201)
                .withHeader("Content-Type", "application/json").withBody(shellJson(SHELL_ID, "fromServer"))));

        assertThat(client.upsertShell(shell(SHELL_ID, "a")).getIdShort()).isEqualTo("fromServer");
        wm.verify(1, postRequestedFor(urlEqualTo("/shells")));
        wm.verify(0, putRequestedFor(anyUrl()));
    }

    @Test
    void postOfAnExistingShellIsConflict() {
        wm.stubFor(post("/shells").willReturn(aResponse().withStatus(409)));

        assertThatThrownBy(() -> client.postShell(shell(SHELL_ID, "a"))).isInstanceOf(ConflictException.class);
    }

    /** Method and URL of every request, oldest first. */
    private static List<String> requestsInOrder() {
        var events = new ArrayList<>(wm.getAllServeEvents());
        Collections.reverse(events); // WireMock lists the newest first
        return events.stream().map(e -> e.getRequest().getMethod() + " " + e.getRequest().getUrl()).toList();
    }

    @Test
    void boundShellAndNestedSubmodelUseTheSuperpaths() {
        var prefixed = AasRepositoryClient.builder(wm.baseUrl() + "/api").apiVersion(ApiVersion.V3_1).build();
        var nested = "/api/shells/" + SHELL_ID_B64 + "/submodels/" + SUBMODEL_ID_B64;
        wm.stubFor(get("/api/shells/" + SHELL_ID_B64 + "/asset-information")
                .willReturn(okJson("{\"assetKind\":\"Instance\",\"globalAssetId\":\"urn:x:asset:1\"}")));
        wm.stubFor(get(urlPathEqualTo(nested + "/submodel-elements/Temp/$value")).willReturn(okJson("\"21\"")));
        wm.stubFor(patch(urlEqualTo(nested + "/$value")).willReturn(noContent()));

        var shell = prefixed.shell(SHELL_ID);
        var submodel = shell.submodel(SUBMODEL_ID);

        assertThat(shell.getAssetInformation().getGlobalAssetId()).isEqualTo("urn:x:asset:1");
        assertThat(submodel.getSubmodelElementValue("Temp").root().asInt()).isEqualTo(21);
        submodel.patchSubmodelValue(ValueOnly.parse("{\"Temp\":22}"));
        assertThat(shell.shellUrl()).isEqualTo(wm.baseUrl() + "/api/shells/" + SHELL_ID_B64);
        assertThat(submodel.submodelUrl()).isEqualTo(wm.baseUrl() + nested);
        assertThat(submodel.apiVersion()).isEqualTo(ApiVersion.V3_1);
        wm.verify(patchRequestedFor(urlEqualTo(nested + "/$value")).withRequestBody(equalToJson("{\"Temp\":22}")));
    }

    @Test
    void argumentsAreCheckedBeforeAnyRequest() {
        assertThatThrownBy(() -> client.getAllShells(null, PageRequest.unpaged()))
                .isInstanceOf(NullPointerException.class).hasMessage("filter");
        assertThatThrownBy(() -> ShellFilter.none().withAssetIds(List.of(assetId("serial", " "))))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> ShellFilter.none().withIdShort("")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> client.shell(" ")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> client.putShell(shell(null, "a"))).isInstanceOf(NullPointerException.class);
        wm.verify(0, anyRequestedFor(anyUrl()));
    }

    @Test
    void serializationGoesToTheRepositoryRoot() {
        wm.stubFor(get(urlPathEqualTo("/serialization")).willReturn(aResponse().withStatus(200)
                .withHeader("Content-Type", "application/xml").withBody("<environment/>")));

        var xml = client.generateSerialization(List.of(SHELL_ID), List.of(SUBMODEL_ID), true, SerializationFormat.XML);

        assertThat(xml.content()).asString(StandardCharsets.UTF_8).isEqualTo("<environment/>");
        wm.verify(getRequestedFor(urlEqualTo("/serialization?aasIds=" + SHELL_ID_B64 + "&submodelIds="
                + SUBMODEL_ID_B64 + "&includeConceptDescriptions=true")).withHeader("Accept", equalTo("application/xml")));
    }
}
