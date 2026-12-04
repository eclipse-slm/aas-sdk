package org.eclipse.slm.aas.clients.submodelrepository;

import com.github.tomakehurst.wiremock.client.ResponseDefinitionBuilder;
import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import org.eclipse.digitaltwin.aas4j.v3.model.Submodel;
import org.eclipse.slm.aas.clients.core.auth.BearerTokenAuthRequestInterceptor;
import org.eclipse.slm.aas.clients.core.error.ConflictException;
import org.eclipse.slm.aas.clients.core.error.NotFoundException;
import org.eclipse.slm.aas.clients.core.modifier.Modifiers;
import org.eclipse.slm.aas.clients.core.modifier.Modifiers.Extent;
import org.eclipse.slm.aas.clients.core.modifier.Modifiers.Level;
import org.eclipse.slm.aas.clients.core.paging.PageRequest;
import org.eclipse.slm.aas.clients.core.serialization.SerializationFormat;
import org.eclipse.slm.aas.clients.core.valueonly.ValueOnly;
import org.eclipse.slm.aas.clients.core.version.ApiVersion;
import org.eclipse.slm.aas.clients.submodelservice.SubmodelElementNotFoundException;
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
import static org.eclipse.slm.aas.clients.submodelrepository.Submodels.*;

class SubmodelRepositoryClientRequestTest {

    @RegisterExtension
    static WireMockExtension wm = WireMockExtension.newInstance().options(wireMockConfig().dynamicPort()).build();

    private static final String NOT_FOUND = "[{\"code\":404,\"messageType\":\"Error\",\"text\":\"not found\"}]";

    private SubmodelRepositoryClient client;

    @BeforeEach
    void setUp() {
        client = SubmodelRepositoryClient.builder(wm.baseUrl()).auth(new BearerTokenAuthRequestInterceptor("t0k"))
                .build();
    }

    // --- Listing ----------------------------------------------------------------------------------

    @Test
    void getAllSubmodelsSendsFilterPagingAndModifiers() {
        wm.stubFor(get(urlPathEqualTo("/submodels")).willReturn(okJson(page("c2", submodelJson(SUBMODEL_ID, "a")))));

        var page = client.getAllSubmodels(SubmodelFilter.none().withSemanticId(SEMANTIC_ID).withIdShort("a"),
                new PageRequest(5, "c1"), Modifiers.of(Level.CORE).withExtent(Extent.WITH_BLOB_VALUE));

        assertThat(page.items()).extracting(Submodel::getId).containsExactly(SUBMODEL_ID);
        assertThat(page.nextCursor()).contains("c2");
        wm.verify(getRequestedFor(urlEqualTo("/submodels?semanticId=" + SEMANTIC_ID_B64
                + "&idShort=a&limit=5&cursor=c1&level=core&extent=withBlobValue"))
                .withHeader("Authorization", equalTo("Bearer t0k")));
    }

    @Test
    void unsetFilterAndModifiersAreNotSent() {
        wm.stubFor(get(urlPathEqualTo("/submodels")).willReturn(okJson(page(null))));

        assertThat(client.getAllSubmodels(PageRequest.unpaged()).items()).isEmpty();
        wm.verify(getRequestedFor(urlEqualTo("/submodels")));
    }

    @Test
    void streamAllSubmodelsFollowsCursorWithFilter() {
        wm.stubFor(get(urlPathEqualTo("/submodels")).withQueryParam("cursor", absent())
                .willReturn(okJson(page("c1", submodelJson(SUBMODEL_ID, "a")))));
        wm.stubFor(get(urlPathEqualTo("/submodels")).withQueryParam("cursor", equalTo("c1"))
                .willReturn(okJson(page(null, submodelJson("urn:x:sm:2", "b")))));

        assertThat(client.streamAllSubmodels(SubmodelFilter.none().withSemanticId(SEMANTIC_ID), 1)
                .map(Submodel::getId)).containsExactly(SUBMODEL_ID, "urn:x:sm:2");
        wm.verify(2, getRequestedFor(urlPathEqualTo("/submodels"))
                .withQueryParam("semanticId", equalTo(SEMANTIC_ID_B64))
                .withQueryParam("limit", equalTo("1")));
    }

    @Test
    void representationPages() {
        wm.stubFor(get(urlPathEqualTo("/submodels/$metadata")).willReturn(okJson(page(null,
                "{\"modelType\":\"Submodel\",\"id\":\"urn:x:sm:1\",\"idShort\":\"a\"}"))));
        wm.stubFor(get(urlPathEqualTo("/submodels/$value")).willReturn(okJson(page("v1",
                "{\"Temp\":21}", "{\"Temp\":22}"))));
        wm.stubFor(get(urlPathEqualTo("/submodels/$reference")).willReturn(okJson(page(null,
                "{\"type\":\"ModelReference\",\"keys\":[{\"type\":\"Submodel\",\"value\":\"urn:x:sm:1\"}]}"))));
        wm.stubFor(get(urlPathEqualTo("/submodels/$path")).willReturn(okJson(page(null, "\"Temp\"", "\"Coll.P\""))));
        var filter = SubmodelFilter.none().withIdShort("a");

        var metadata = client.getAllSubmodelsMetadata(filter, PageRequest.of(2));
        var values = client.getAllSubmodelsValue(filter, PageRequest.unpaged(), Modifiers.of(Level.CORE));
        var references = client.getAllSubmodelsReference(filter, PageRequest.unpaged(), Modifiers.of(Level.CORE));
        var paths = client.getAllSubmodelsPath(filter, PageRequest.unpaged(), Modifiers.of(Level.DEEP));

        assertThat(metadata.items()).extracting(Submodel::getId).containsExactly(SUBMODEL_ID);
        assertThat(values.items()).extracting(v -> v.get("Temp").asInt()).containsExactly(21, 22);
        assertThat(values.nextCursor()).contains("v1");
        assertThat(references.items().get(0).getKeys().get(0).getValue()).isEqualTo(SUBMODEL_ID);
        assertThat(paths.items()).containsExactly("Temp", "Coll.P");
        wm.verify(getRequestedFor(urlEqualTo("/submodels/$metadata?idShort=a&limit=2")));
        wm.verify(getRequestedFor(urlEqualTo("/submodels/$value?idShort=a&level=core")));
        wm.verify(getRequestedFor(urlEqualTo("/submodels/$reference?idShort=a&level=core")));
        wm.verify(getRequestedFor(urlEqualTo("/submodels/$path?idShort=a&level=deep")));
    }

    @Test
    void referencePageWithoutModifiersSendsNoLevelAndRejectsExtent() {
        wm.stubFor(get(urlPathEqualTo("/submodels/$reference")).willReturn(okJson(page(null))));

        client.getAllSubmodelsReference(SubmodelFilter.none(), PageRequest.of(3));

        wm.verify(getRequestedFor(urlEqualTo("/submodels/$reference?limit=3")));
        assertThatThrownBy(() -> client.getAllSubmodelsReference(SubmodelFilter.none(), PageRequest.unpaged(),
                Modifiers.of(Extent.WITH_BLOB_VALUE))).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("GET /submodels/$reference").hasMessageContaining("extent");
        wm.verify(1, anyRequestedFor(anyUrl()));
    }

    @Test
    void filterEncodesIdShortWithSpaceAndAmpersand() {
        wm.stubFor(get(urlPathEqualTo("/submodels")).willReturn(okJson(page(null))));

        client.getAllSubmodels(SubmodelFilter.none().withIdShort("a b&c"), PageRequest.unpaged());

        wm.verify(getRequestedFor(urlEqualTo("/submodels?idShort=a%20b%26c"))
                .withQueryParam("idShort", equalTo("a b&c")));
    }

    @Test
    void valuePageAcceptsTheSingleObjectOfTheSchema() {
        wm.stubFor(get(urlPathEqualTo("/submodels/$value"))
                .willReturn(okJson("{\"paging_metadata\":{},\"result\":{\"Temp\":21}}")));

        var values = client.getAllSubmodelsValue(SubmodelFilter.none(), PageRequest.unpaged());

        assertThat(values.items()).singleElement().satisfies(v -> assertThat(v.get("Temp").asInt()).isEqualTo(21));
    }

    @Test
    void modifiersAndArgumentsAreCheckedBeforeAnyRequest() {
        assertThatThrownBy(() -> client.getAllSubmodelsPath(SubmodelFilter.none(), PageRequest.unpaged(),
                Modifiers.of(Extent.WITH_BLOB_VALUE))).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("extent");
        assertThatThrownBy(() -> client.getAllSubmodels(null, PageRequest.unpaged()))
                .isInstanceOf(NullPointerException.class).hasMessage("filter");
        assertThatThrownBy(() -> SubmodelFilter.none().withSemanticId(" "))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> client.submodel(" ")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> client.deleteSubmodel(null)).isInstanceOf(NullPointerException.class);
        wm.verify(0, anyRequestedFor(anyUrl()));
    }

    // --- One submodel -----------------------------------------------------------------------------

    @Test
    void postGetPutAndDeleteSubmodel() {
        wm.stubFor(post("/submodels").willReturn(aResponse().withStatus(201)
                .withHeader("Content-Type", "application/json").withBody(submodelJson(SUBMODEL_ID, "a"))));
        wm.stubFor(get(urlPathEqualTo("/submodels/" + SUBMODEL_ID_B64)).willReturn(okJson(
                submodelJson(SUBMODEL_ID, "a"))));
        wm.stubFor(put("/submodels/" + SUBMODEL_ID_B64).willReturn(noContent()));
        wm.stubFor(delete("/submodels/" + SUBMODEL_ID_B64).willReturn(noContent()));

        assertThat(client.postSubmodel(submodel(SUBMODEL_ID, "a")).getIdShort()).isEqualTo("a");
        assertThat(client.getSubmodel(SUBMODEL_ID, Modifiers.of(Level.CORE)).getId()).isEqualTo(SUBMODEL_ID);
        client.putSubmodel(submodel(SUBMODEL_ID, "renamed"));
        client.deleteSubmodel(SUBMODEL_ID);

        wm.verify(postRequestedFor(urlEqualTo("/submodels"))
                .withHeader("Content-Type", containing("application/json"))
                .withRequestBody(matchingJsonPath("$.id", equalTo(SUBMODEL_ID))));
        wm.verify(getRequestedFor(urlEqualTo("/submodels/" + SUBMODEL_ID_B64 + "?level=core")));
        wm.verify(putRequestedFor(urlEqualTo("/submodels/" + SUBMODEL_ID_B64))
                .withRequestBody(matchingJsonPath("$.idShort", equalTo("renamed"))));
        wm.verify(deleteRequestedFor(urlEqualTo("/submodels/" + SUBMODEL_ID_B64)));
    }

    @Test
    void notFoundOnOneSubmodelIsSubmodelNotFound() {
        wm.stubFor(any(urlPathMatching("/submodels/" + SUBMODEL_ID_B64 + ".*"))
                .willReturn(aResponse().withStatus(404).withHeader("Content-Type", "application/json")
                        .withBody(NOT_FOUND)));

        assertThatThrownBy(() -> client.getSubmodel(SUBMODEL_ID))
                .isInstanceOfSatisfying(SubmodelNotFoundException.class,
                        e -> assertThat(e.getSubmodelId()).isEqualTo(SUBMODEL_ID));
        assertThat(client.findSubmodel(SUBMODEL_ID)).isEmpty();
        assertThatThrownBy(() -> client.putSubmodel(submodel(SUBMODEL_ID, "a")))
                .isInstanceOf(SubmodelNotFoundException.class);
        assertThatThrownBy(() -> client.deleteSubmodel(SUBMODEL_ID)).isInstanceOf(SubmodelNotFoundException.class);
        // the bound client keeps the Submodel Service mapping
        assertThatThrownBy(() -> client.submodel(SUBMODEL_ID).getSubmodelElement("Temp"))
                .isInstanceOf(SubmodelElementNotFoundException.class);
        assertThatThrownBy(() -> client.submodel(SUBMODEL_ID).getSubmodel())
                .isInstanceOf(NotFoundException.class).isNotInstanceOf(SubmodelNotFoundException.class);
    }

    @Test
    void upsertPostsOnceAndFallsBackToPutOnConflict() {
        wm.stubFor(post("/submodels").willReturn(conflict()));
        wm.stubFor(put("/submodels/" + SUBMODEL_ID_B64).willReturn(noContent()));
        var submodel = submodel(SUBMODEL_ID, "a");

        assertThat(client.upsertSubmodel(submodel)).isSameAs(submodel);

        assertThat(requestsInOrder()).containsExactly("POST /submodels", "PUT /submodels/" + SUBMODEL_ID_B64);
        wm.verify(1, postRequestedFor(urlEqualTo("/submodels")));
        wm.verify(1, putRequestedFor(urlEqualTo("/submodels/" + SUBMODEL_ID_B64))
                .withHeader("Content-Type", containing("application/json"))
                .withRequestBody(matchingJsonPath("$.id", equalTo(SUBMODEL_ID)))
                .withRequestBody(matchingJsonPath("$.idShort", equalTo("a"))));
    }

    @Test
    void upsertReturnsTheServerRepresentationWhenPostCreates() {
        wm.stubFor(post("/submodels").willReturn(aResponse().withStatus(201)
                .withHeader("Content-Type", "application/json").withBody(submodelJson(SUBMODEL_ID, "fromServer"))));

        assertThat(client.upsertSubmodel(submodel(SUBMODEL_ID, "a")).getIdShort()).isEqualTo("fromServer");
        wm.verify(0, putRequestedFor(anyUrl()));
    }

    @Test
    void postOfAnExistingSubmodelIsConflict() {
        wm.stubFor(post("/submodels").willReturn(conflict()));

        assertThatThrownBy(() -> client.postSubmodel(submodel(SUBMODEL_ID, "a")))
                .isInstanceOf(ConflictException.class);
        wm.verify(0, putRequestedFor(anyUrl()));
    }

    private static ResponseDefinitionBuilder conflict() {
        return aResponse().withStatus(409).withHeader("Content-Type", "application/json")
                .withBody("[{\"code\":409,\"messageType\":\"Error\",\"text\":\"duplicate\"}]");
    }

    /** Method and URL of every request, oldest first. */
    private static List<String> requestsInOrder() {
        var events = new ArrayList<>(wm.getAllServeEvents());
        Collections.reverse(events); // WireMock lists the newest first
        return events.stream().map(e -> e.getRequest().getMethod() + " " + e.getRequest().getUrl()).toList();
    }

    @Test
    void boundSubmodelClientUsesTheSuperpath() {
        var prefixed = SubmodelRepositoryClient.builder(wm.baseUrl() + "/api").apiVersion(ApiVersion.V3_1).build();
        wm.stubFor(get(urlPathEqualTo("/api/submodels/" + SUBMODEL_ID_B64 + "/submodel-elements/Temp/$value"))
                .willReturn(okJson("\"21\"")));
        wm.stubFor(patch(urlEqualTo("/api/submodels/" + SUBMODEL_ID_B64 + "/$value")).willReturn(noContent()));

        var bound = prefixed.submodel(SUBMODEL_ID);
        var value = bound.getSubmodelElementValue("Temp");
        bound.patchSubmodelValue(ValueOnly.parse("{\"Temp\":22}"));

        assertThat(value.root().asInt()).isEqualTo(21);
        assertThat(bound.submodelUrl()).isEqualTo(wm.baseUrl() + "/api/submodels/" + SUBMODEL_ID_B64);
        assertThat(bound.apiVersion()).isEqualTo(ApiVersion.V3_1);
        assertThat(bound.activeProfiles().isUnrestricted()).isTrue();
        wm.verify(patchRequestedFor(urlEqualTo("/api/submodels/" + SUBMODEL_ID_B64 + "/$value"))
                .withRequestBody(equalToJson("{\"Temp\":22}")));
    }

    @Test
    void serializationGoesToTheRepositoryRoot() {
        wm.stubFor(get(urlPathEqualTo("/serialization")).willReturn(aResponse().withStatus(200)
                .withHeader("Content-Type", "application/json").withBody("{}")));

        var json = client.generateSerialization(List.of(), List.of(SUBMODEL_ID, "urn:x:sm:2"), false,
                SerializationFormat.JSON);

        assertThat(json.content()).asString(StandardCharsets.UTF_8).isEqualTo("{}");
        wm.verify(getRequestedFor(urlEqualTo("/serialization?submodelIds=" + SUBMODEL_ID_B64
                + "&submodelIds=dXJuOng6c206Mg&includeConceptDescriptions=false"))
                .withHeader("Accept", equalTo("application/json")));
    }
}
