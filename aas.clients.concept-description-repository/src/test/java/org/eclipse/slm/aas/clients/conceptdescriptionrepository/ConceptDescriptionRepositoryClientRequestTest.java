package org.eclipse.slm.aas.clients.conceptdescriptionrepository;

import com.github.tomakehurst.wiremock.client.ResponseDefinitionBuilder;
import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import org.eclipse.digitaltwin.aas4j.v3.model.ConceptDescription;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultReference;
import org.eclipse.slm.aas.clients.core.auth.BearerTokenAuthRequestInterceptor;
import org.eclipse.slm.aas.clients.core.error.ConflictException;
import org.eclipse.slm.aas.clients.core.error.ServerErrorException;
import org.eclipse.slm.aas.clients.core.http.AasJson;
import org.eclipse.slm.aas.clients.core.http.IdEncoder;
import org.eclipse.slm.aas.clients.core.paging.PageRequest;
import org.eclipse.slm.aas.clients.core.serialization.SerializationFormat;
import org.eclipse.slm.aas.clients.core.version.ApiVersion;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import java.util.ArrayList;
import java.util.Base64;
import java.util.Collections;
import java.util.List;

import static com.github.tomakehurst.wiremock.client.WireMock.*;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.eclipse.slm.aas.clients.conceptdescriptionrepository.ConceptDescriptions.*;

class ConceptDescriptionRepositoryClientRequestTest {

    @RegisterExtension
    static WireMockExtension wm = WireMockExtension.newInstance().options(wireMockConfig().dynamicPort()).build();

    private static final String NOT_FOUND = "[{\"code\":404,\"messageType\":\"Error\",\"text\":\"not found\"}]";

    private ConceptDescriptionRepositoryClient client;

    @BeforeEach
    void setUp() {
        client = ConceptDescriptionRepositoryClient.builder(wm.baseUrl())
                .auth(new BearerTokenAuthRequestInterceptor("t0k")).build();
    }

    // --- Listing ----------------------------------------------------------------------------------

    @Test
    void getAllConceptDescriptionsSendsFilterAndPaging() {
        wm.stubFor(get(urlPathEqualTo("/concept-descriptions"))
                .willReturn(okJson(page("c2", conceptDescriptionJson(CD_ID, "Temperature")))));
        var filter = ConceptDescriptionFilter.none().withIdShort("Temperature")
                .withIsCaseOf(globalReference(ECLASS_IRDI)).withDataSpecificationRef(globalReference(IEC61360));

        var page = client.getAllConceptDescriptions(filter, new PageRequest(5, "c1"));

        assertThat(page.items()).extracting(ConceptDescription::getId).containsExactly(CD_ID);
        assertThat(page.nextCursor()).contains("c2");
        wm.verify(getRequestedFor(urlEqualTo("/concept-descriptions?idShort=Temperature"
                + "&isCaseOf=" + IdEncoder.encodeReference(globalReference(ECLASS_IRDI))
                + "&dataSpecificationRef=" + IdEncoder.encodeReference(globalReference(IEC61360))
                + "&limit=5&cursor=c1"))
                .withHeader("Authorization", equalTo("Bearer t0k")));
    }

    @Test
    void referenceFiltersAreTheBase64UrlOfTheReferenceJson() throws Exception {
        wm.stubFor(get(urlPathEqualTo("/concept-descriptions")).willReturn(okJson(page(null))));

        client.getAllConceptDescriptions(ConceptDescriptionFilter.none().withIsCaseOf(globalReference(ECLASS_IRDI)),
                PageRequest.unpaged());

        var sent = wm.findAll(getRequestedFor(urlPathEqualTo("/concept-descriptions"))).get(0)
                .queryParameter("isCaseOf").firstValue();
        assertThat(sent).doesNotContain("=", "+", "/");
        // BaSyx milestone-15 accepts any member order
        assertThat(AasJson.mapper().readTree(Base64.getUrlDecoder().decode(sent))).isEqualTo(AasJson.mapper().readTree(
                "{\"type\":\"ExternalReference\",\"keys\":[{\"type\":\"GlobalReference\",\"value\":\"" + ECLASS_IRDI
                        + "\"}]}"));
    }

    @Test
    void unsetFilterIsNotSent() {
        wm.stubFor(get(urlPathEqualTo("/concept-descriptions")).willReturn(okJson(page(null))));

        assertThat(client.getAllConceptDescriptions(PageRequest.unpaged()).items()).isEmpty();
        wm.verify(getRequestedFor(urlEqualTo("/concept-descriptions")));
    }

    @Test
    void streamAllConceptDescriptionsFollowsCursorWithFilter() {
        wm.stubFor(get(urlPathEqualTo("/concept-descriptions")).withQueryParam("cursor", absent())
                .willReturn(okJson(page("c1", conceptDescriptionJson(CD_ID, "a")))));
        wm.stubFor(get(urlPathEqualTo("/concept-descriptions")).withQueryParam("cursor", equalTo("c1"))
                .willReturn(okJson(page(null, conceptDescriptionJson(CD_ID_2, "b")))));

        assertThat(client.streamAllConceptDescriptions(ConceptDescriptionFilter.none().withIdShort("x"), 1)
                .map(ConceptDescription::getId)).containsExactly(CD_ID, CD_ID_2);
        wm.verify(2, getRequestedFor(urlPathEqualTo("/concept-descriptions"))
                .withQueryParam("idShort", equalTo("x"))
                .withQueryParam("limit", equalTo("1")));
    }

    @Test
    void argumentsAreCheckedBeforeAnyRequest() {
        assertThatThrownBy(() -> client.getAllConceptDescriptions(null, PageRequest.unpaged()))
                .isInstanceOf(NullPointerException.class).hasMessage("filter");
        assertThatThrownBy(() -> ConceptDescriptionFilter.none().withIdShort(" "))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> ConceptDescriptionFilter.none().withIsCaseOf(new DefaultReference()))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> client.getConceptDescription(" ")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> client.deleteConceptDescription(null)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> client.postConceptDescription(null)).isInstanceOf(NullPointerException.class);
        wm.verify(0, anyRequestedFor(anyUrl()));
    }

    // --- One concept description ------------------------------------------------------------------

    @Test
    void postGetPutAndDeleteConceptDescription() {
        wm.stubFor(post("/concept-descriptions").willReturn(aResponse().withStatus(201)
                .withHeader("Content-Type", "application/json").withBody(conceptDescriptionJson(CD_ID, "a"))));
        wm.stubFor(get("/concept-descriptions/" + CD_ID_B64).willReturn(okJson(conceptDescriptionJson(CD_ID, "a"))));
        wm.stubFor(put("/concept-descriptions/" + CD_ID_B64).willReturn(noContent()));
        wm.stubFor(delete("/concept-descriptions/" + CD_ID_B64).willReturn(noContent()));

        assertThat(client.postConceptDescription(conceptDescription(CD_ID, "a")).getIdShort()).isEqualTo("a");
        var read = client.getConceptDescription(CD_ID);
        client.putConceptDescription(conceptDescription(CD_ID, "renamed"));
        client.deleteConceptDescription(CD_ID);

        assertThat(read.getIsCaseOf().get(0).getKeys().get(0).getValue()).isEqualTo(ECLASS_IRDI);
        wm.verify(postRequestedFor(urlEqualTo("/concept-descriptions"))
                .withHeader("Content-Type", containing("application/json"))
                .withRequestBody(matchingJsonPath("$.id", equalTo(CD_ID)))
                .withRequestBody(matchingJsonPath("$.modelType", equalTo("ConceptDescription"))));
        wm.verify(getRequestedFor(urlEqualTo("/concept-descriptions/" + CD_ID_B64)));
        wm.verify(putRequestedFor(urlEqualTo("/concept-descriptions/" + CD_ID_B64))
                .withRequestBody(matchingJsonPath("$.idShort", equalTo("renamed"))));
        wm.verify(deleteRequestedFor(urlEqualTo("/concept-descriptions/" + CD_ID_B64)));
    }

    @Test
    void notFoundOnOneConceptDescriptionIsConceptDescriptionNotFound() {
        wm.stubFor(any(urlPathEqualTo("/concept-descriptions/" + CD_ID_B64))
                .willReturn(aResponse().withStatus(404).withHeader("Content-Type", "application/json")
                        .withBody(NOT_FOUND)));

        assertThatThrownBy(() -> client.getConceptDescription(CD_ID))
                .isInstanceOfSatisfying(ConceptDescriptionNotFoundException.class, e -> {
                    assertThat(e.getConceptDescriptionId()).isEqualTo(CD_ID);
                    assertThat(e.getStatus()).isEqualTo(404);
                    assertThat(e.getMessages()).singleElement().satisfies(m -> assertThat(m.text()).isEqualTo("not found"));
                });
        assertThat(client.findConceptDescription(CD_ID)).isEmpty();
        assertThatThrownBy(() -> client.putConceptDescription(conceptDescription(CD_ID, "a")))
                .isInstanceOf(ConceptDescriptionNotFoundException.class);
        assertThatThrownBy(() -> client.deleteConceptDescription(CD_ID))
                .isInstanceOf(ConceptDescriptionNotFoundException.class);
    }

    @Test
    void findThrowsErrorsOtherThanNotFound() {
        wm.stubFor(get("/concept-descriptions/" + CD_ID_B64).willReturn(aResponse().withStatus(500)));

        assertThatThrownBy(() -> client.findConceptDescription(CD_ID))
                .isInstanceOf(ServerErrorException.class);
    }

    @Test
    void upsertPostsOnceAndFallsBackToPutOnConflict() {
        wm.stubFor(post("/concept-descriptions").willReturn(conflict()));
        wm.stubFor(put("/concept-descriptions/" + CD_ID_B64).willReturn(noContent()));
        var conceptDescription = conceptDescription(CD_ID, "a");

        assertThat(client.upsertConceptDescription(conceptDescription)).isSameAs(conceptDescription);

        assertThat(requestsInOrder()).containsExactly("POST /concept-descriptions",
                "PUT /concept-descriptions/" + CD_ID_B64);
        wm.verify(1, putRequestedFor(urlEqualTo("/concept-descriptions/" + CD_ID_B64))
                .withRequestBody(matchingJsonPath("$.id", equalTo(CD_ID))));
    }

    @Test
    void upsertPutFallbackOn404IsConceptDescriptionNotFound() {
        wm.stubFor(post("/concept-descriptions").willReturn(conflict()));
        wm.stubFor(put("/concept-descriptions/" + CD_ID_B64).willReturn(aResponse().withStatus(404)));

        assertThatThrownBy(() -> client.upsertConceptDescription(conceptDescription(CD_ID, "a")))
                .isInstanceOfSatisfying(ConceptDescriptionNotFoundException.class,
                        e -> assertThat(e.getConceptDescriptionId()).isEqualTo(CD_ID));
        assertThat(requestsInOrder()).containsExactly("POST /concept-descriptions",
                "PUT /concept-descriptions/" + CD_ID_B64);
    }

    @Test
    void upsertReturnsTheServerRepresentationWhenPostCreates() {
        wm.stubFor(post("/concept-descriptions").willReturn(aResponse().withStatus(201)
                .withHeader("Content-Type", "application/json")
                .withBody(conceptDescriptionJson(CD_ID, "fromServer"))));

        assertThat(client.upsertConceptDescription(conceptDescription(CD_ID, "a")).getIdShort())
                .isEqualTo("fromServer");
        wm.verify(0, putRequestedFor(anyUrl()));
    }

    @Test
    void postOfAnExistingConceptDescriptionIsConflict() {
        wm.stubFor(post("/concept-descriptions").willReturn(conflict()));

        assertThatThrownBy(() -> client.postConceptDescription(conceptDescription(CD_ID, "a")))
                .isInstanceOf(ConflictException.class);
        wm.verify(0, putRequestedFor(anyUrl()));
    }

    @Test
    void pathPrefixOfTheBaseUrlIsKept() {
        var prefixed = ConceptDescriptionRepositoryClient.builder(wm.baseUrl() + "/api/v3.0")
                .apiVersion(ApiVersion.V3_0).build();
        wm.stubFor(get("/api/v3.0/concept-descriptions/" + CD_ID_B64)
                .willReturn(okJson(conceptDescriptionJson(CD_ID, "a"))));

        assertThat(prefixed.getConceptDescription(CD_ID).getId()).isEqualTo(CD_ID);
    }

    @Test
    void serializationGoesToTheRepositoryRoot() {
        wm.stubFor(get(urlPathEqualTo("/serialization")).willReturn(aResponse().withStatus(200)
                .withHeader("Content-Type", "application/aas+zip").withBody(new byte[] {80, 75})));

        var aasx = client.generateSerialization(List.of("urn:x:aas:1"), List.of(), true, SerializationFormat.AASX);

        assertThat(aasx.content()).containsExactly(80, 75);
        wm.verify(getRequestedFor(urlEqualTo("/serialization?aasIds=" + IdEncoder.encode("urn:x:aas:1")
                + "&includeConceptDescriptions=true"))
                .withHeader("Accept", equalTo("application/aas+zip")));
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
}
