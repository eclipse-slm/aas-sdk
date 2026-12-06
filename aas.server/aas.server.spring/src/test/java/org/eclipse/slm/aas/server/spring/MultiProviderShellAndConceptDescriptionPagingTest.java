package org.eclipse.slm.aas.server.spring;

import org.eclipse.digitaltwin.aas4j.v3.model.AssetAdministrationShell;
import org.eclipse.digitaltwin.aas4j.v3.model.ConceptDescription;
import org.eclipse.slm.aas.clients.conceptdescriptionrepository.ConceptDescriptionRepositoryClient;
import org.eclipse.slm.aas.clients.core.error.BadRequestException;
import org.eclipse.slm.aas.clients.core.profile.DetectionFallback;
import org.eclipse.slm.aas.clients.shellrepository.AasRepositoryClient;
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

/**
 * Shells and concept descriptions from two providers each, the second one paging natively
 * ({@link PagedShellProvider}, {@link PagedConceptDescriptionProvider}), merged by the server, read with the SDK
 * clients.
 */
@SpringBootTest(classes = TestApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class MultiProviderShellAndConceptDescriptionPagingTest {

    private static final List<String> SHELLS = List.of(FixtureShellProvider.FIXTURE_SHELL_ID,
            FixtureShellProvider.THUMBNAIL_SHELL_ID, FixtureShellProvider.COMPARABLE_SHELL_ID,
            PagedShellProvider.FIRST_ID, PagedShellProvider.SECOND_ID, PagedShellProvider.THIRD_ID);
    private static final List<String> CONCEPT_DESCRIPTIONS = List.of(FixtureConceptDescriptionProvider.PLAIN_ID,
            FixtureConceptDescriptionProvider.TEMPERATURE_ID, PagedConceptDescriptionProvider.FIRST_ID,
            PagedConceptDescriptionProvider.SECOND_ID, PagedConceptDescriptionProvider.THIRD_ID);

    @LocalServerPort
    int port;

    private String baseUrl() {
        return "http://localhost:" + port + "/multi-shells";
    }

    private AasRepositoryClient shells() {
        return AasRepositoryClient.builder(baseUrl()).detectProfile(DetectionFallback.FAIL).build();
    }

    private ConceptDescriptionRepositoryClient conceptDescriptions() {
        return ConceptDescriptionRepositoryClient.builder(baseUrl()).detectProfile(DetectionFallback.FAIL).build();
    }

    @Test
    void streamsTheMergedShellListWithEveryPageSize() {
        for (var size : List.of(1, 2, 3, 4, 6, 10)) {
            assertThat(shells().streamAllShells(size)).as("page size " + size)
                    .extracting(AssetAdministrationShell::getId)
                    .containsExactlyInAnyOrderElementsOf(SHELLS).doesNotHaveDuplicates();
        }
        assertThat(shells().streamAllShells()).extracting(AssetAdministrationShell::getId)
                .containsExactlyInAnyOrderElementsOf(SHELLS);
    }

    @Test
    void pagesThroughShellsWithExplicitLimitAndCursor() {
        var client = shells();
        var seen = new ArrayList<String>();
        var page = client.getAllShells(PageRequest.of(2));
        var pages = 1;
        page.items().forEach(s -> seen.add(s.getId()));
        while (page.nextCursor().isPresent()) {
            page = client.getAllShells(new PageRequest(2, page.nextCursor().get()));
            page.items().forEach(s -> seen.add(s.getId()));
            assertThat(page.items()).hasSizeLessThanOrEqualTo(2);
            pages++;
        }
        assertThat(seen).containsExactlyInAnyOrderElementsOf(SHELLS).doesNotHaveDuplicates();
        assertThat(pages).isGreaterThanOrEqualTo(3);
    }

    @Test
    void anUnpagedShellRequestReturnsEverythingOrFollowableCursors() {
        var client = shells();
        var page = client.getAllShells(PageRequest.unpaged());
        var ids = new ArrayList<>(page.items().stream().map(AssetAdministrationShell::getId).toList());
        while (page.nextCursor().isPresent()) {
            page = client.getAllShells(new PageRequest(null, page.nextCursor().get()));
            page.items().forEach(s -> ids.add(s.getId()));
        }
        assertThat(ids).containsExactlyInAnyOrderElementsOf(SHELLS);
    }

    @Test
    void streamsTheMergedConceptDescriptionListWithEveryPageSize() {
        for (var size : List.of(1, 2, 3, 4, 5, 10)) {
            assertThat(conceptDescriptions().streamAllConceptDescriptions(size)).as("page size " + size)
                    .extracting(ConceptDescription::getId)
                    .containsExactlyInAnyOrderElementsOf(CONCEPT_DESCRIPTIONS).doesNotHaveDuplicates();
        }
        assertThat(conceptDescriptions().streamAllConceptDescriptions()).extracting(ConceptDescription::getId)
                .containsExactlyInAnyOrderElementsOf(CONCEPT_DESCRIPTIONS);
    }

    @Test
    void pagesThroughConceptDescriptionsWithExplicitLimitAndCursor() {
        var client = conceptDescriptions();
        var seen = new ArrayList<String>();
        var page = client.getAllConceptDescriptions(PageRequest.of(2));
        var pages = 1;
        page.items().forEach(c -> seen.add(c.getId()));
        while (page.nextCursor().isPresent()) {
            page = client.getAllConceptDescriptions(new PageRequest(2, page.nextCursor().get()));
            page.items().forEach(c -> seen.add(c.getId()));
            assertThat(page.items()).hasSizeLessThanOrEqualTo(2);
            pages++;
        }
        assertThat(seen).containsExactlyInAnyOrderElementsOf(CONCEPT_DESCRIPTIONS).doesNotHaveDuplicates();
        assertThat(pages).isGreaterThanOrEqualTo(3);
    }

    @Test
    void aCursorOfOneListIsRejectedOnTheOthers() throws Exception {
        var shellCursor = shells().getAllShells(PageRequest.of(1)).nextCursor().orElseThrow();
        var conceptDescriptionCursor = conceptDescriptions().getAllConceptDescriptions(PageRequest.of(1))
                .nextCursor().orElseThrow();

        assertThatThrownBy(() -> conceptDescriptions().getAllConceptDescriptions(new PageRequest(1, shellCursor)))
                .isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> shells().getAllShells(new PageRequest(1, conceptDescriptionCursor)))
                .isInstanceOf(BadRequestException.class);

        var response = HttpClient.newHttpClient().send(HttpRequest.newBuilder(URI.create(baseUrl()
                + "/concept-descriptions?limit=1&cursor=" + shellCursor)).GET().build(),
                HttpResponse.BodyHandlers.ofByteArray());
        assertThat(response.statusCode()).isEqualTo(400);
        assertThat(AasJson.mapper().readTree(response.body()).get("messages").get(0).get("code").asString())
                .isEqualTo("400");
    }
}
