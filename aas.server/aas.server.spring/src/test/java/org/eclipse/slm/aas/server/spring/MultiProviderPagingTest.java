package org.eclipse.slm.aas.server.spring;

import org.eclipse.digitaltwin.aas4j.v3.model.Submodel;
import org.eclipse.slm.aas.clients.core.error.BadRequestException;
import org.eclipse.slm.aas.clients.core.profile.DetectionFallback;
import org.eclipse.slm.aas.clients.submodelrepository.SubmodelRepositoryClient;
import org.eclipse.slm.aas.core.json.AasJson;
import org.eclipse.slm.aas.core.paging.PageRequest;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Two providers, the second one paging natively ({@link PagedProvider}), merged by the server. */
@SpringBootTest(classes = TestApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class MultiProviderPagingTest {

    private static final List<String> ALL = List.of(FixtureProvider.FIXTURE_ID, FixtureProvider.SECOND_ID,
            PagedProvider.FIRST_ID, PagedProvider.SECOND_ID, PagedProvider.LENIENT_ID);

    @LocalServerPort
    int port;

    private SubmodelRepositoryClient client() {
        return SubmodelRepositoryClient.builder("http://localhost:" + port + "/multi")
                .detectProfile(DetectionFallback.FAIL).build();
    }

    @Test
    void streamsTheMergedListWithEveryPageSize() {
        for (var size : List.of(1, 2, 3, 4, 5, 10)) {
            assertThat(client().streamAllSubmodels(size)).as("page size " + size).extracting(Submodel::getId)
                    .containsExactlyInAnyOrderElementsOf(ALL).doesNotHaveDuplicates();
        }
        assertThat(client().streamAllSubmodels()).extracting(Submodel::getId).containsExactlyInAnyOrderElementsOf(ALL);
    }

    @Test
    void pagesThroughWithExplicitLimitAndCursor() {
        var seen = new ArrayList<String>();
        var page = client().getAllSubmodels(PageRequest.of(2));
        var pages = 1;
        page.items().forEach(s -> seen.add(s.getId()));
        while (page.nextCursor().isPresent()) {
            page = client().getAllSubmodels(new PageRequest(2, page.nextCursor().get()));
            page.items().forEach(s -> seen.add(s.getId()));
            assertThat(page.items()).hasSizeLessThanOrEqualTo(2);
            pages++;
        }
        assertThat(seen).containsExactlyInAnyOrderElementsOf(ALL).doesNotHaveDuplicates();
        assertThat(pages).isGreaterThanOrEqualTo(3);
    }

    @Test
    void anUnpagedRequestReturnsEverythingOrFollowableCursors() {
        var page = client().getAllSubmodels(PageRequest.unpaged());
        var ids = new ArrayList<>(page.items().stream().map(Submodel::getId).toList());
        while (page.nextCursor().isPresent()) {
            page = client().getAllSubmodels(new PageRequest(null, page.nextCursor().get()));
            page.items().forEach(s -> ids.add(s.getId()));
        }
        assertThat(ids).containsExactlyInAnyOrderElementsOf(ALL);
    }

    @Test
    void invalidAndForeignCursorsAreBadRequests() throws Exception {
        for (var cursor : List.of("garbage", "MjoxMjpmZmZmZmZmZjpOOjA", "MToyOjA", "!!!")) {
            assertThatThrownBy(() -> client().getAllSubmodels(new PageRequest(2, cursor)))
                    .as(cursor).isInstanceOf(BadRequestException.class);
        }
        // a genuine cursor whose provider fingerprint does not match (another provider list)
        var genuine = client().getAllSubmodels(PageRequest.of(3)).nextCursor().orElseThrow();
        var parts = new String(java.util.Base64.getUrlDecoder().decode(genuine), java.nio.charset.StandardCharsets.UTF_8)
                .split(":", 5);
        var foreign = java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(
                String.join(":", parts[0], parts[1], "deadbeef", parts[3], parts[4])
                        .getBytes(java.nio.charset.StandardCharsets.UTF_8));
        assertThat(foreign).isNotEqualTo(genuine);
        assertThatThrownBy(() -> client().getAllSubmodels(new PageRequest(3, foreign)))
                .isInstanceOf(BadRequestException.class);

        var response = HttpClient.newHttpClient().send(HttpRequest.newBuilder(URI.create(
                "http://localhost:" + port + "/multi/submodels?cursor=garbage")).GET().build(),
                HttpResponse.BodyHandlers.ofByteArray());
        assertThat(response.statusCode()).isEqualTo(400);
        assertThat(AasJson.mapper().readTree(response.body()).get("messages").get(0).get("code").asString())
                .isEqualTo("400");
    }

    @Test
    void theSerializationContainsEverySubmodelOfEveryPage() throws Exception {
        var response = HttpClient.newHttpClient().send(HttpRequest.newBuilder(URI.create(
                "http://localhost:" + port + "/multi/serialization")).GET().build(),
                HttpResponse.BodyHandlers.ofByteArray());
        assertThat(response.statusCode()).isEqualTo(200);
        var ids = new ArrayList<String>();
        AasJson.mapper().readTree(response.body()).get("submodels").forEach(s -> ids.add(s.get("id").asString()));
        assertThat(ids).containsExactlyInAnyOrderElementsOf(ALL);
    }
}
