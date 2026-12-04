package org.eclipse.slm.aas.clients.submodelservice;

import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import org.eclipse.digitaltwin.aas4j.v3.model.Property;
import org.eclipse.digitaltwin.aas4j.v3.model.SubmodelElement;
import org.eclipse.slm.aas.clients.core.auth.BearerTokenAuthRequestInterceptor;
import org.eclipse.slm.aas.clients.core.error.ConflictException;
import org.eclipse.slm.aas.clients.core.error.NotFoundException;
import org.eclipse.slm.aas.clients.core.error.ServerErrorException;
import org.eclipse.slm.aas.clients.core.http.AasClientConfig;
import org.eclipse.slm.aas.clients.core.modifier.Modifiers;
import org.eclipse.slm.aas.clients.core.modifier.Modifiers.Extent;
import org.eclipse.slm.aas.clients.core.modifier.Modifiers.Level;
import org.eclipse.slm.aas.clients.core.paging.PageRequest;
import org.eclipse.slm.aas.clients.core.profile.ActiveProfiles;
import org.eclipse.slm.aas.clients.core.valueonly.ValueOnly;
import org.eclipse.slm.aas.clients.core.version.ApiVersion;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import static com.github.tomakehurst.wiremock.client.WireMock.*;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.eclipse.slm.aas.clients.submodelservice.Submodels.*;

class SubmodelServiceClientRequestTest {

    @RegisterExtension
    static WireMockExtension wm = WireMockExtension.newInstance().options(wireMockConfig().dynamicPort()).build();

    private SubmodelServiceClient client;

    @BeforeEach
    void setUp() {
        client = SubmodelServiceClient.builder(wm.baseUrl())
                .auth(new BearerTokenAuthRequestInterceptor("t0k"))
                .build();
    }

    // --- Submodel ---------------------------------------------------------------------------------

    @Test
    void getSubmodelSendsNoModifiersByDefault() {
        wm.stubFor(get(urlPathEqualTo("/submodel")).willReturn(okJson(submodelJson(SUBMODEL_ID, "sm"))));

        var submodel = client.getSubmodel();

        assertThat(submodel.getId()).isEqualTo(SUBMODEL_ID);
        assertThat(submodel.getSubmodelElements()).singleElement()
                .satisfies(e -> assertThat(((Property) e).getValue()).isEqualTo("21"));
        wm.verify(getRequestedFor(urlEqualTo("/submodel"))
                .withHeader("Authorization", equalTo("Bearer t0k"))
                .withHeader("Accept", equalTo("application/json")));
    }

    @Test
    void getSubmodelSendsModifiers() {
        wm.stubFor(get(urlPathEqualTo("/submodel")).willReturn(okJson(submodelJson(SUBMODEL_ID, "sm"))));

        client.getSubmodel(Modifiers.of(Level.CORE).withExtent(Extent.WITH_BLOB_VALUE));

        wm.verify(getRequestedFor(urlEqualTo("/submodel?level=core&extent=withBlobValue")));
    }

    @Test
    void putAndPatchSubmodel() {
        wm.stubFor(put("/submodel").willReturn(noContent()));
        wm.stubFor(patch(urlEqualTo("/submodel")).willReturn(noContent()));

        client.putSubmodel(submodel(SUBMODEL_ID, "sm"));
        client.patchSubmodel(submodel(SUBMODEL_ID, "patched"));

        wm.verify(putRequestedFor(urlEqualTo("/submodel"))
                .withHeader("Content-Type", containing("application/json"))
                .withRequestBody(matchingJsonPath("$.id", equalTo(SUBMODEL_ID)))
                .withRequestBody(matchingJsonPath("$.submodelElements[0].idShort", equalTo("Temp"))));
        wm.verify(patchRequestedFor(urlEqualTo("/submodel"))
                .withRequestBody(matchingJsonPath("$.idShort", equalTo("patched"))));
    }

    @Test
    void metadataRepresentation() {
        wm.stubFor(get("/submodel/$metadata").willReturn(okJson("""
                {"modelType":"Submodel","id":"urn:x:sm:1","idShort":"sm","kind":"Instance"}""")));
        wm.stubFor(patch(urlEqualTo("/submodel/$metadata")).willReturn(noContent()));

        var metadata = client.getSubmodelMetadata();
        client.patchSubmodelMetadata(metadata);

        assertThat(metadata.getIdShort()).isEqualTo("sm");
        assertThat(metadata.getSubmodelElements()).isEmpty();
        wm.verify(patchRequestedFor(urlEqualTo("/submodel/$metadata"))
                .withRequestBody(matchingJsonPath("$.id", equalTo(SUBMODEL_ID))));
    }

    @Test
    void valueRepresentationKeepsNumbersExact() {
        wm.stubFor(get(urlPathEqualTo("/submodel/$value"))
                .willReturn(okJson("{\"Temp\":21.50,\"Coll\":{\"Inner\":\"x\"}}")));
        wm.stubFor(patch(urlEqualTo("/submodel/$value")).willReturn(noContent()));

        var value = client.getSubmodelValue(Modifiers.of(Level.CORE));
        client.patchSubmodelValue(ValueOnly.parse("{\"Temp\":22.00}"));

        assertThat(value.get("Temp").asDecimal()).isEqualByComparingTo("21.5");
        assertThat(value.get("Coll.Inner").asText()).isEqualTo("x");
        wm.verify(getRequestedFor(urlEqualTo("/submodel/$value?level=core")));
        wm.verify(patchRequestedFor(urlEqualTo("/submodel/$value")).withRequestBody(equalTo("{\"Temp\":22.00}")));
    }

    @Test
    void referenceAndPathRepresentations() {
        wm.stubFor(get("/submodel/$reference").willReturn(okJson(referenceJson(SUBMODEL_ID))));
        wm.stubFor(get(urlPathEqualTo("/submodel/$path")).willReturn(okJson("[\"Temp\",\"Coll\",\"Coll.Inner\"]")));

        var reference = client.getSubmodelReference();
        var paths = client.getSubmodelPath(Modifiers.of(Level.DEEP));

        assertThat(reference.getKeys()).singleElement().satisfies(k -> assertThat(k.getValue()).isEqualTo(SUBMODEL_ID));
        assertThat(paths).containsExactly("Temp", "Coll", "Coll.Inner");
        wm.verify(getRequestedFor(urlEqualTo("/submodel/$path?level=deep")));
    }

    @Test
    void rejectsModifiersTheEndpointDoesNotAllowBeforeSending() {
        assertThatThrownBy(() -> client.getSubmodelPath(Modifiers.of(Extent.WITH_BLOB_VALUE)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("extent");
        assertThatThrownBy(() -> client.getAllSubmodelElementsPath(PageRequest.unpaged(),
                Modifiers.of(Extent.WITHOUT_BLOB_VALUE))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> client.getSubmodelElementPath("Coll", Modifiers.of(Extent.WITH_BLOB_VALUE)))
                .isInstanceOf(IllegalArgumentException.class);
        wm.verify(0, anyRequestedFor(anyUrl()));
    }

    // --- All submodel elements --------------------------------------------------------------------

    @Test
    void getAllSubmodelElementsPagesWithCursorAndModifiers() {
        wm.stubFor(get(urlPathEqualTo("/submodel/submodel-elements")).willReturn(okJson(
                "{\"paging_metadata\":{\"cursor\":\"VGVtcA\"},\"result\":[" + propertyJson("Temp", "21") + "]}")));

        var page = client.getAllSubmodelElements(new PageRequest(1, "QQ"), Modifiers.of(Extent.WITH_BLOB_VALUE));

        assertThat(page.items()).extracting(SubmodelElement::getIdShort).containsExactly("Temp");
        assertThat(page.nextCursor()).contains("VGVtcA");
        wm.verify(getRequestedFor(urlEqualTo("/submodel/submodel-elements?limit=1&cursor=QQ&extent=withBlobValue")));
    }

    @Test
    void streamAllFollowsCursors() {
        wm.stubFor(get(urlPathEqualTo("/submodel/submodel-elements")).withQueryParam("cursor", absent())
                .willReturn(okJson("{\"paging_metadata\":{\"cursor\":\"c1\"},\"result\":["
                        + propertyJson("A", "1") + "]}")));
        wm.stubFor(get(urlPathEqualTo("/submodel/submodel-elements")).withQueryParam("cursor", equalTo("c1"))
                .willReturn(okJson("{\"paging_metadata\":{},\"result\":[" + propertyJson("B", "2") + "]}")));

        assertThat(client.streamAllSubmodelElements(1).map(SubmodelElement::getIdShort)).containsExactly("A", "B");
        assertThat(client.streamAllSubmodelElements().map(SubmodelElement::getIdShort)).containsExactly("A", "B");
        wm.verify(getRequestedFor(urlEqualTo("/submodel/submodel-elements?limit=1&cursor=c1")));
    }

    @Test
    void elementListRepresentations() {
        wm.stubFor(get(urlPathEqualTo("/submodel/submodel-elements/$metadata")).willReturn(okJson(
                "{\"paging_metadata\":{},\"result\":[{\"modelType\":\"Property\",\"idShort\":\"Temp\",\"valueType\":\"xs:int\"}]}")));
        wm.stubFor(get(urlPathEqualTo("/submodel/submodel-elements/$value")).willReturn(okJson(
                "{\"paging_metadata\":{\"cursor\":\"x\"},\"result\":{\"Temp\":21}}")));
        wm.stubFor(get(urlPathEqualTo("/submodel/submodel-elements/$reference")).willReturn(okJson(
                "{\"paging_metadata\":{},\"result\":[" + referenceJson(SUBMODEL_ID, "Temp") + "]}")));
        wm.stubFor(get(urlPathEqualTo("/submodel/submodel-elements/$path")).willReturn(okJson(
                "{\"paging_metadata\":{},\"result\":[\"Temp\",\"Coll.Inner\"]}")));

        var metadata = client.getAllSubmodelElementsMetadata(PageRequest.of(5));
        var values = client.getAllSubmodelElementsValue(PageRequest.of(5), Modifiers.of(Level.CORE));
        var references = client.getAllSubmodelElementsReference(PageRequest.unpaged());
        var paths = client.getAllSubmodelElementsPath(PageRequest.unpaged(), Modifiers.of(Level.CORE));

        assertThat(metadata.items()).singleElement().satisfies(e -> assertThat(((Property) e).getValue()).isNull());
        assertThat(values.values().get("Temp").asInt()).isEqualTo(21);
        assertThat(values.nextCursor()).contains("x");
        assertThat(references.items()).singleElement().satisfies(r -> assertThat(r.getKeys()).hasSize(2));
        assertThat(paths.items()).containsExactly("Temp", "Coll.Inner");
        wm.verify(getRequestedFor(urlEqualTo("/submodel/submodel-elements/$metadata?limit=5")));
        wm.verify(getRequestedFor(urlEqualTo("/submodel/submodel-elements/$value?limit=5&level=core")));
        wm.verify(getRequestedFor(urlEqualTo("/submodel/submodel-elements/$reference")));
        wm.verify(getRequestedFor(urlEqualTo("/submodel/submodel-elements/$path?level=core")));
    }

    @Test
    void elementValueListOfOldServersIsAList() {
        wm.stubFor(get(urlPathEqualTo("/submodel/submodel-elements/$value"))
                .willReturn(okJson("{\"paging_metadata\":{},\"result\":[21,\"x\"]}")));

        var values = client.getAllSubmodelElementsValue(PageRequest.unpaged());

        assertThat(values.values().get("[1]").asText()).isEqualTo("x");
        assertThat(values.hasNext()).isFalse();
    }

    @Test
    void postTopLevelElementAndConflict() {
        wm.stubFor(post("/submodel/submodel-elements").willReturn(aResponse().withStatus(201)
                .withHeader("Content-Type", "application/json").withBody(propertyJson("New", "1"))));

        var created = client.postSubmodelElement(property("New", "1"));

        assertThat(created.getIdShort()).isEqualTo("New");
        wm.verify(postRequestedFor(urlEqualTo("/submodel/submodel-elements"))
                .withRequestBody(matchingJsonPath("$.modelType", equalTo("Property"))));

        wm.stubFor(post("/submodel/submodel-elements").willReturn(aResponse().withStatus(409)));
        assertThatThrownBy(() -> client.postSubmodelElement(property("New", "1")))
                .isInstanceOf(ConflictException.class);
    }

    // --- One submodel element ---------------------------------------------------------------------

    @Test
    void getElementEncodesBracketsOfIdShortPath() {
        wm.stubFor(get(urlPathEqualTo("/submodel/submodel-elements/Coll.List%5B0%5D"))
                .willReturn(okJson(propertyJson("Item", "7"))));

        var element = client.getSubmodelElement("Coll.List[0]", Modifiers.of(Level.DEEP));

        assertThat(((Property) element).getValue()).isEqualTo("7");
        wm.verify(getRequestedFor(urlEqualTo("/submodel/submodel-elements/Coll.List%5B0%5D?level=deep")));
    }

    @Test
    void elementNotFoundCarriesPathAndFindIsEmpty() {
        wm.stubFor(get(urlPathEqualTo("/submodel/submodel-elements/Nope")).willReturn(aResponse().withStatus(404)
                .withHeader("Content-Type", "application/json")
                .withBody("[{\"code\":404,\"messageType\":\"Error\",\"text\":\"Element with Id Nope does not exist\"}]")));

        assertThatThrownBy(() -> client.getSubmodelElement("Nope"))
                .isInstanceOfSatisfying(SubmodelElementNotFoundException.class, e -> {
                    assertThat(e.getIdShortPath()).isEqualTo("Nope");
                    assertThat(e.getStatus()).isEqualTo(404);
                    assertThat(e.getMessages()).extracting("text").containsExactly("Element with Id Nope does not exist");
                });
        assertThat(client.findSubmodelElement("Nope")).isEmpty();
    }

    @Test
    void writeElementByPath() {
        wm.stubFor(post("/submodel/submodel-elements/Coll").willReturn(aResponse().withStatus(201)
                .withHeader("Content-Type", "application/json").withBody(propertyJson("Child", "1"))));
        wm.stubFor(put("/submodel/submodel-elements/Coll.Child").willReturn(noContent()));
        wm.stubFor(patch(urlEqualTo("/submodel/submodel-elements/Coll.Child")).willReturn(noContent()));
        wm.stubFor(delete("/submodel/submodel-elements/Coll.Child").willReturn(noContent()));

        assertThat(client.postSubmodelElement("Coll", property("Child", "1")).getIdShort()).isEqualTo("Child");
        client.putSubmodelElement("Coll.Child", property("Child", "2"));
        client.patchSubmodelElement("Coll.Child", property("Child", "3"));
        client.deleteSubmodelElement("Coll.Child");

        wm.verify(postRequestedFor(urlEqualTo("/submodel/submodel-elements/Coll")));
        wm.verify(putRequestedFor(urlEqualTo("/submodel/submodel-elements/Coll.Child"))
                .withRequestBody(matchingJsonPath("$.value", equalTo("2"))));
        wm.verify(patchRequestedFor(urlEqualTo("/submodel/submodel-elements/Coll.Child"))
                .withRequestBody(matchingJsonPath("$.value", equalTo("3"))));
        wm.verify(deleteRequestedFor(urlEqualTo("/submodel/submodel-elements/Coll.Child")));
    }

    @Test
    void writeErrorsOnElementsAreMapped() {
        wm.stubFor(put("/submodel/submodel-elements/Gone").willReturn(notFound()));
        wm.stubFor(delete("/submodel/submodel-elements/Gone").willReturn(notFound()));
        wm.stubFor(patch(urlEqualTo("/submodel/submodel-elements/Bad/$value")).willReturn(serverError()));

        assertThatThrownBy(() -> client.putSubmodelElement("Gone", property("Gone", "1")))
                .isInstanceOf(SubmodelElementNotFoundException.class);
        assertThatThrownBy(() -> client.deleteSubmodelElement("Gone"))
                .isInstanceOf(SubmodelElementNotFoundException.class);
        assertThatThrownBy(() -> client.patchSubmodelElementValue("Bad", ValueOnly.parse("1")))
                .isInstanceOf(ServerErrorException.class);
    }

    @Test
    void elementRepresentations() {
        wm.stubFor(get("/submodel/submodel-elements/Temp/$metadata").willReturn(okJson(
                "{\"modelType\":\"Property\",\"idShort\":\"Temp\",\"valueType\":\"xs:int\"}")));
        wm.stubFor(patch(urlEqualTo("/submodel/submodel-elements/Temp/$metadata")).willReturn(noContent()));
        wm.stubFor(get(urlPathEqualTo("/submodel/submodel-elements/Temp/$value")).willReturn(okJson("21")));
        wm.stubFor(patch(urlEqualTo("/submodel/submodel-elements/Temp/$value")).willReturn(noContent()));
        wm.stubFor(get("/submodel/submodel-elements/Temp/$reference")
                .willReturn(okJson(referenceJson(SUBMODEL_ID, "Temp"))));
        wm.stubFor(get(urlPathEqualTo("/submodel/submodel-elements/Coll/$path"))
                .willReturn(okJson("[\"Coll\",\"Coll.Inner\"]")));

        assertThat(client.getSubmodelElementMetadata("Temp").getIdShort()).isEqualTo("Temp");
        client.patchSubmodelElementMetadata("Temp", property("Temp", null));
        assertThat(client.getSubmodelElementValue("Temp", Modifiers.of(Extent.WITH_BLOB_VALUE)).root().asInt()).isEqualTo(21);
        client.patchSubmodelElementValue("Temp", ValueOnly.parse("22"));
        assertThat(client.getSubmodelElementReference("Temp").getKeys()).hasSize(2);
        assertThat(client.getSubmodelElementPath("Coll")).containsExactly("Coll", "Coll.Inner");

        wm.verify(getRequestedFor(urlEqualTo("/submodel/submodel-elements/Temp/$value?extent=withBlobValue")));
        wm.verify(patchRequestedFor(urlEqualTo("/submodel/submodel-elements/Temp/$value")).withRequestBody(equalTo("22")));
        wm.verify(patchRequestedFor(urlEqualTo("/submodel/submodel-elements/Temp/$metadata"))
                .withRequestBody(matchingJsonPath("$.idShort", equalTo("Temp"))));
        wm.verify(getRequestedFor(urlEqualTo("/submodel/submodel-elements/Coll/$path")));
    }

    @Test
    void rejectsBlankIdShortPathBeforeSending() {
        assertThatThrownBy(() -> client.getSubmodelElement(" ")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> client.deleteSubmodelElement(null)).isInstanceOf(NullPointerException.class);
        wm.verify(0, anyRequestedFor(anyUrl()));
    }

    @Test
    void rejectsSlashInIdShortPathBeforeSending() {
        assertThatThrownBy(() -> client.getSubmodelElement("Temp/attachment"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Temp/attachment");
        assertThatThrownBy(() -> client.deleteSubmodelElement("Coll\\Temp")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> client.getSubmodelElementValue("../submodel")).isInstanceOf(IllegalArgumentException.class);
        wm.verify(0, anyRequestedFor(anyUrl()));
    }

    @Test
    void rejectsEncodedAndReservedCharactersInIdShortPathBeforeSending() {
        for (var path : new String[] {"a%2Fb", "Temp?x=1", "Temp#frag", "Te mp", "Temp\t", "1Temp", "_Temp",
                "Coll..Temp", ".Temp", "Temp.", "List[]", "List[-1]", "List[a]", "List[0", "[0]", "Coll.[0]",
                "Tem\u00e4p"}) {
            assertThatThrownBy(() -> client.getSubmodelElement(path))
                    .as(path).isInstanceOf(IllegalArgumentException.class);
        }
        wm.verify(0, anyRequestedFor(anyUrl()));
    }

    @Test
    void acceptsIdShortPathsWithIndicesHyphensAndUnderscores() {
        wm.stubFor(get(urlPathMatching("/submodel/submodel-elements/.*")).willReturn(okJson(propertyJson("X", "1"))));

        for (var path : new String[] {"Temp", "a", "Coll.List[0]", "List[0][12].Inner_1", "Max-Temp.X_y-2", "L[3]"}) {
            client.getSubmodelElement(path);
        }

        wm.verify(getRequestedFor(urlEqualTo("/submodel/submodel-elements/List%5B0%5D%5B12%5D.Inner_1")));
        wm.verify(getRequestedFor(urlEqualTo("/submodel/submodel-elements/Max-Temp.X_y-2")));
    }

    @Test
    void submodelNotFoundIsPlainNotFound() {
        wm.stubFor(get(urlPathEqualTo("/submodel")).willReturn(notFound()));

        assertThatThrownBy(() -> client.getSubmodel())
                .isInstanceOf(NotFoundException.class)
                .isNotInstanceOf(SubmodelElementNotFoundException.class);
    }

    // --- Bound clients ----------------------------------------------------------------------------

    @Test
    void boundClientUsesSuperpathAndRootDescription() {
        var config = new AasClientConfig(wm.baseUrl() + "/api", null, false, null, null, null, null);
        var bound = SubmodelServiceClient.boundTo(config, "/submodels/dXJuOng6c206MQ",
                ActiveProfiles.unrestricted(ApiVersion.V3_0));
        wm.stubFor(get(urlPathEqualTo("/api/submodels/dXJuOng6c206MQ/submodel-elements/Temp/$value"))
                .willReturn(okJson("\"21\"")));
        wm.stubFor(get("/api/description").willReturn(okJson("{\"profiles\":[]}")));

        assertThat(bound.getSubmodelElementValue("Temp").root().asInt()).isEqualTo(21);
        assertThat(bound.getDescription().profiles()).isEmpty();
        assertThat(bound.submodelUrl()).isEqualTo(wm.baseUrl() + "/api/submodels/dXJuOng6c206MQ");
        assertThat(bound.apiVersion()).isEqualTo(ApiVersion.V3_0);
        assertThat(bound.valueOnlyMapper().apiVersion()).isEqualTo(ApiVersion.V3_0);
        assertThat(client.submodelUrl()).isEqualTo(wm.baseUrl() + "/submodel");
    }

    @Test
    void boundToValidatesItsPath() {
        var config = new AasClientConfig(wm.baseUrl(), null, false, null, null, null, null);
        var profiles = ActiveProfiles.unrestricted(ApiVersion.V3_1);

        assertThatThrownBy(() -> SubmodelServiceClient.boundTo(config, "submodels/x", profiles))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> SubmodelServiceClient.boundTo(config, "/submodels/x/", profiles))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> SubmodelServiceClient.boundTo(config, "/submodels/x", null))
                .isInstanceOf(NullPointerException.class);
        wm.verify(0, anyRequestedFor(anyUrl()));
    }

    @Test
    void boundClientRejectsExtentOnPathBeforeSending() {
        var config = new AasClientConfig(wm.baseUrl(), null, false, null, null, null, null);
        var bound = SubmodelServiceClient.boundTo(config, "/submodels/dXJuOng6c206MQ",
                ActiveProfiles.unrestricted(ApiVersion.V3_1));

        assertThatThrownBy(() -> bound.getSubmodelPath(Modifiers.of(Extent.WITH_BLOB_VALUE)))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("extent");
        assertThatThrownBy(() -> bound.getSubmodelElementPath("Coll", Modifiers.of(Extent.WITHOUT_BLOB_VALUE)))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("extent");
        wm.verify(0, anyRequestedFor(anyUrl()));
    }
}
