package org.eclipse.slm.aas.clients.conceptdescriptionrepository;

import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import org.eclipse.digitaltwin.aas4j.v3.model.ConceptDescription;
import org.eclipse.slm.aas.clients.core.error.NotFoundException;
import org.eclipse.slm.aas.clients.core.paging.PageRequest;
import org.eclipse.slm.aas.clients.core.query.AasQuery;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import java.time.Instant;

import static com.github.tomakehurst.wiremock.client.WireMock.*;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.eclipse.slm.aas.clients.conceptdescriptionrepository.ConceptDescriptions.*;

/** Query (V3.1), recent changes and signature (V3.2): WireMock only, BaSyx milestone-15 lacks them. */
class ConceptDescriptionRepositoryClientQueryTest {

    @RegisterExtension
    static WireMockExtension wm = WireMockExtension.newInstance().options(wireMockConfig().dynamicPort()).build();

    private static final String QUERY_JSON =
            "{\"$condition\":{\"$eq\":[{\"$field\":\"$cd#idShort\"},{\"$strVal\":\"Temperature\"}]}}";
    private static final String RECENT_PATH = "/concept-descriptions/$recent-changes";

    private ConceptDescriptionRepositoryClient client;

    @BeforeEach
    void setUp() {
        client = ConceptDescriptionRepositoryClient.builder(wm.baseUrl()).build();
    }

    @Test
    void queryPostsQueryAndPagingAndDecodesBothResultForms() {
        wm.stubFor(post(urlPathEqualTo("/query/concept-descriptions")).willReturn(okJson("""
                {"paging_metadata":{"cursor":"n1","resultType":"ConceptDescription"},"result":[%s,"urn:x:cd:2"]}"""
                .formatted(conceptDescriptionJson(CD_ID, "Temperature")))));

        var page = client.queryConceptDescriptions(AasQuery.parse(QUERY_JSON), PageRequest.of(10));

        assertThat(page.items()).extracting(ConceptDescription::getId).containsExactly(CD_ID);
        assertThat(page.identifiers()).containsExactly(CD_ID_2);
        assertThat(page.nextCursor()).contains("n1");
        wm.verify(postRequestedFor(urlEqualTo("/query/concept-descriptions?limit=10"))
                .withHeader("Content-Type", containing("application/json"))
                .withRequestBody(equalToJson(QUERY_JSON)));
    }

    @Test
    void recentChangesSendTimeBoundsAndDecodeEntries() {
        wm.stubFor(get(urlPathEqualTo(RECENT_PATH)).willReturn(okJson(page("n1", """
                {"type":"Updated","id":"urn:x:cd:1","createdAt":"2026-12-01T00:00:00Z",
                 "updatedAt":"2026-12-02T10:15:30Z"}"""))));
        var filter = ConceptDescriptionRecentChangesFilter.none()
                .withCreatedFrom(Instant.parse("2026-12-01T00:00:00Z"))
                .withUpdatedFrom(Instant.parse("2026-12-02T10:15:30Z"));

        var page = client.getRecentlyChangedConceptDescriptions(filter, new PageRequest(5, "c0"));

        var change = page.items().get(0);
        assertThat(change.id()).isEqualTo(CD_ID);
        assertThat(change.type()).isEqualTo("Updated");
        assertThat(Instant.parse(change.updatedAt())).isEqualTo(Instant.parse("2026-12-02T10:15:30Z"));
        assertThat(page.nextCursor()).contains("n1");
        wm.verify(getRequestedFor(urlEqualTo(RECENT_PATH
                + "?createdFrom=2026-12-01T00%3A00%3A00Z&updatedFrom=2026-12-02T10%3A15%3A30Z&limit=5&cursor=c0")));
    }

    @Test
    void recentChangesAlsoReadFullConceptDescriptionsAsEntries() {
        // the V3.2 spec declares the response as a ConceptDescription; entries with all its members are accepted
        wm.stubFor(get(urlPathEqualTo(RECENT_PATH)).willReturn(okJson(page(null,
                conceptDescriptionJson(CD_ID, "Temperature")))));

        var page = client.getRecentlyChangedConceptDescriptions(ConceptDescriptionRecentChangesFilter.none(),
                PageRequest.unpaged());

        assertThat(page.items()).singleElement().satisfies(change -> {
            assertThat(change.id()).isEqualTo(CD_ID);
            assertThat(change.type()).isNull();
        });
        wm.verify(getRequestedFor(urlEqualTo(RECENT_PATH)));
    }

    @Test
    void streamAllRecentChangesFollowsCursor() {
        wm.stubFor(get(urlPathEqualTo(RECENT_PATH)).withQueryParam("cursor", absent())
                .willReturn(okJson(page("c1", "{\"type\":\"Created\",\"id\":\"urn:x:cd:1\"}"))));
        wm.stubFor(get(urlPathEqualTo(RECENT_PATH)).withQueryParam("cursor", equalTo("c1"))
                .willReturn(okJson(page(null, "{\"type\":\"Deleted\",\"id\":\"urn:x:cd:2\"}"))));

        assertThat(client.streamAllRecentlyChangedConceptDescriptions(ConceptDescriptionRecentChangesFilter.none(), 1)
                .map(ConceptDescriptionRecentChange::id)).containsExactly(CD_ID, CD_ID_2);
    }

    @Test
    void signedConceptDescriptionIsTheJwsText() {
        var path = "/concept-descriptions/" + CD_ID_B64 + "/$signed";
        wm.stubFor(get(path).willReturn(aResponse().withStatus(200).withHeader("Content-Type", "text/plain")
                .withBody("eyJhbGciOiJFUzI1NiJ9.eyJpZCI6InVybjp4In0.c2ln")));

        assertThat(client.getSignedConceptDescription(CD_ID))
                .isEqualTo("eyJhbGciOiJFUzI1NiJ9.eyJpZCI6InVybjp4In0.c2ln");
        wm.verify(getRequestedFor(urlEqualTo(path)).withHeader("Accept", equalTo("text/plain")));
    }

    @Test
    void notFoundOnTheSignedEndpointStaysPlainNotFound() {
        // 404 may mean "endpoint not supported" (e.g. BaSyx milestone-15), not necessarily "no such concept"
        wm.stubFor(get(urlPathMatching("/concept-descriptions/.*/\\$signed")).willReturn(aResponse().withStatus(404)));

        assertThatThrownBy(() -> client.getSignedConceptDescription(CD_ID))
                .isInstanceOf(NotFoundException.class).isNotInstanceOf(ConceptDescriptionNotFoundException.class);
    }
}
