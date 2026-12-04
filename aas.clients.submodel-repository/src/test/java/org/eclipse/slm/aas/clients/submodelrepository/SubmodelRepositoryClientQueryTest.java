package org.eclipse.slm.aas.clients.submodelrepository;

import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import org.eclipse.digitaltwin.aas4j.v3.model.Submodel;
import org.eclipse.slm.aas.clients.core.error.NotFoundException;
import org.eclipse.slm.aas.clients.core.modifier.Modifiers;
import org.eclipse.slm.aas.clients.core.modifier.Modifiers.Level;
import org.eclipse.slm.aas.clients.core.paging.PageRequest;
import org.eclipse.slm.aas.clients.core.query.AasQuery;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import java.time.Instant;
import java.util.List;

import static com.github.tomakehurst.wiremock.client.WireMock.*;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.eclipse.slm.aas.clients.submodelrepository.Submodels.*;

/** Query (V3.1), recent changes, signature and history (V3.2): WireMock only, BaSyx milestone-15 lacks them. */
class SubmodelRepositoryClientQueryTest {

    @RegisterExtension
    static WireMockExtension wm = WireMockExtension.newInstance().options(wireMockConfig().dynamicPort()).build();

    private static final String QUERY_JSON =
            "{\"$condition\":{\"$eq\":[{\"$field\":\"$sm#idShort\"},{\"$strVal\":\"a\"}]}}";
    private static final String RECENT_PATH = "/submodels/$recent-changes";

    private SubmodelRepositoryClient client;

    @BeforeEach
    void setUp() {
        client = SubmodelRepositoryClient.builder(wm.baseUrl()).build();
    }

    @Test
    void queryPostsQueryAndPagingAndDecodesBothResultForms() {
        wm.stubFor(post(urlPathEqualTo("/query/submodels")).willReturn(okJson("""
                {"paging_metadata":{"cursor":"n1","resultType":"Submodel"},"result":[%s,"urn:x:sm:2"]}"""
                .formatted(submodelJson(SUBMODEL_ID, "a")))));

        var page = client.querySubmodels(AasQuery.parse(QUERY_JSON), PageRequest.of(10));

        assertThat(page.items()).extracting(Submodel::getId).containsExactly(SUBMODEL_ID);
        assertThat(page.identifiers()).containsExactly("urn:x:sm:2");
        assertThat(page.nextCursor()).contains("n1");
        wm.verify(postRequestedFor(urlEqualTo("/query/submodels?limit=10"))
                .withHeader("Content-Type", containing("application/json"))
                .withRequestBody(equalToJson(QUERY_JSON)));
    }

    @Test
    void recentChangesSendAllFilterParametersAndDecodeEntries() {
        wm.stubFor(get(urlPathEqualTo(RECENT_PATH)).willReturn(okJson(page("n1", """
                {"type":"Updated","id":"urn:x:sm:1","createdAt":"2026-12-01T00:00:00Z",
                 "updatedAt":"2026-12-02T10:15:30Z",
                 "semanticId":{"type":"ExternalReference","keys":[{"type":"GlobalReference","value":"urn:x:sem:1"}]}}
                """))));
        var filter = SubmodelRecentChangesFilter.none().withSemanticId(SEMANTIC_ID)
                .withCreatedFrom(Instant.parse("2026-12-01T00:00:00Z"))
                .withUpdatedFrom(Instant.parse("2026-12-02T10:15:30Z"));

        var page = client.getRecentlyChangedSubmodels(filter, new PageRequest(5, "c0"));

        var change = page.items().get(0);
        assertThat(change.id()).isEqualTo(SUBMODEL_ID);
        assertThat(change.type()).isEqualTo("Updated");
        assertThat(change.semanticId().getKeys().get(0).getValue()).isEqualTo(SEMANTIC_ID);
        assertThat(change.supplementalSemanticIds()).isEmpty();
        assertThat(Instant.parse(change.updatedAt())).isEqualTo(Instant.parse("2026-12-02T10:15:30Z"));
        assertThat(page.nextCursor()).contains("n1");
        wm.verify(getRequestedFor(urlEqualTo(RECENT_PATH + "?semanticId=" + SEMANTIC_ID_B64
                + "&createdFrom=2026-12-01T00%3A00%3A00Z&updatedFrom=2026-12-02T10%3A15%3A30Z&limit=5&cursor=c0")));
    }

    @Test
    void streamAllRecentChangesFollowsCursor() {
        wm.stubFor(get(urlPathEqualTo(RECENT_PATH)).withQueryParam("cursor", absent())
                .willReturn(okJson(page("c1", "{\"type\":\"Created\",\"id\":\"urn:x:sm:1\"}"))));
        wm.stubFor(get(urlPathEqualTo(RECENT_PATH)).withQueryParam("cursor", equalTo("c1"))
                .willReturn(okJson(page(null, "{\"type\":\"Deleted\",\"id\":\"urn:x:sm:2\"}"))));

        assertThat(client.streamAllRecentlyChangedSubmodels(SubmodelRecentChangesFilter.none(), 1)
                .map(SubmodelRecentChange::id)).containsExactly(SUBMODEL_ID, "urn:x:sm:2");
    }

    @Test
    void signedSubmodelEndpoints() {
        var path = "/submodels/" + SUBMODEL_ID_B64 + "/$signed";
        wm.stubFor(get(path).willReturn(aResponse().withStatus(200).withHeader("Content-Type", "text/plain")
                .withBody("eyJhbGciOiJFUzI1NiJ9.eyJpZCI6InVybjp4In0.c2ln")));
        wm.stubFor(put(path).willReturn(noContent()));
        wm.stubFor(patch(urlEqualTo(path)).willReturn(noContent()));
        wm.stubFor(delete(path).willReturn(noContent()));

        assertThat(client.getSignedSubmodel(SUBMODEL_ID)).isEqualTo("eyJhbGciOiJFUzI1NiJ9.eyJpZCI6InVybjp4In0.c2ln");
        client.putSignedSubmodel(submodel(SUBMODEL_ID, "a"));
        client.patchSignedSubmodel(submodel(SUBMODEL_ID, "b"));
        client.deleteSignedSubmodel(SUBMODEL_ID);

        wm.verify(getRequestedFor(urlEqualTo(path)).withHeader("Accept", equalTo("text/plain")));
        wm.verify(putRequestedFor(urlEqualTo(path)).withRequestBody(matchingJsonPath("$.idShort", equalTo("a"))));
        wm.verify(patchRequestedFor(urlEqualTo(path)).withRequestBody(matchingJsonPath("$.idShort", equalTo("b"))));
        wm.verify(deleteRequestedFor(urlEqualTo(path)));
    }

    @Test
    void notFoundOnSignedEndpointsStaysPlainNotFound() {
        // 404 may mean "endpoint not supported" (e.g. BaSyx milestone-15), not necessarily "no such submodel"
        wm.stubFor(any(urlPathMatching("/submodels/.*/\\$signed")).willReturn(aResponse().withStatus(404)));

        for (ThrowingCallable call : List.<ThrowingCallable>of(
                () -> client.getSignedSubmodel(SUBMODEL_ID),
                () -> client.putSignedSubmodel(submodel(SUBMODEL_ID, "a")),
                () -> client.patchSignedSubmodel(submodel(SUBMODEL_ID, "a")),
                () -> client.deleteSignedSubmodel(SUBMODEL_ID))) {
            assertThatThrownBy(call).isInstanceOf(NotFoundException.class)
                    .isNotInstanceOf(SubmodelNotFoundException.class);
        }
        wm.verify(4, anyRequestedFor(urlPathMatching("/submodels/.*/\\$signed")));
    }

    @Test
    void historySendsDateAndModifiersAndKeepsPlainNotFound() {
        var path = "/submodels/" + SUBMODEL_ID_B64 + "/$history";
        wm.stubFor(get(urlPathEqualTo(path)).willReturn(okJson(submodelJson(SUBMODEL_ID, "old"))));
        wm.stubFor(get(urlPathEqualTo("/submodels/dXJuOng6c206Mg/$history")).willReturn(aResponse().withStatus(404)));

        var old = client.getSubmodelAtDate(SUBMODEL_ID, Instant.parse("2026-01-01T00:00:00Z"), Modifiers.of(Level.CORE));

        assertThat(old.getIdShort()).isEqualTo("old");
        wm.verify(getRequestedFor(urlEqualTo(path + "?date=2026-01-01T00%3A00%3A00Z&level=core")));
        // 404 may mean "no version at that date" or "endpoint not supported", not necessarily "no such submodel"
        assertThatThrownBy(() -> client.getSubmodelAtDate("urn:x:sm:2", Instant.EPOCH))
                .isInstanceOf(NotFoundException.class).isNotInstanceOf(SubmodelNotFoundException.class);
        assertThatThrownBy(() -> client.getSubmodelAtDate(SUBMODEL_ID, null)).isInstanceOf(NullPointerException.class);
    }
}
