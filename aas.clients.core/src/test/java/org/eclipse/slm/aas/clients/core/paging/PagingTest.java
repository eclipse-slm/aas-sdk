package org.eclipse.slm.aas.clients.core.paging;

import com.fasterxml.jackson.core.type.TypeReference;
import org.eclipse.digitaltwin.aas4j.v3.model.SubmodelDescriptor;
import org.eclipse.slm.aas.clients.core.http.AasJson;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PagingTest {

    @Test
    void decodesPagedResultWithCursor() throws Exception {
        var json = """
                {"paging_metadata":{"cursor":"dXJuOng6Mw=="},
                 "result":[{"id":"urn:x:1","endpoints":[{"interface":"SUBMODEL-3.0","protocolInformation":{"href":"http://x"}}]}]}
                """;

        PagedResultDto<SubmodelDescriptor> dto = AasJson.mapper().readValue(json, new TypeReference<>() {});
        var page = dto.toPage();

        assertThat(page.items()).extracting(SubmodelDescriptor::getId).containsExactly("urn:x:1");
        assertThat(page.nextCursor()).contains("dXJuOng6Mw==");
        assertThat(page.hasNext()).isTrue();
    }

    @Test
    void lastPageHasNoCursor() throws Exception {
        PagedResultDto<SubmodelDescriptor> dto = AasJson.mapper()
                .readValue("{\"paging_metadata\":{},\"result\":[]}", new TypeReference<>() {});

        assertThat(dto.toPage().nextCursor()).isEmpty();
        assertThat(dto.toPage().items()).isEmpty();
    }

    @Test
    void pageRequestValidatesLimit() {
        assertThat(PageRequest.of(5).limit()).isEqualTo(5);
        assertThat(PageRequest.unpaged().limit()).isNull();
        assertThat(PageRequest.of(5).withCursor("c").cursor()).isEqualTo("c");
        assertThatThrownBy(() -> PageRequest.of(0)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void streamAllFollowsCursorsLazily() {
        var pages = Map.of(
                "", new Page<>(List.of("a", "b"), Optional.of("c1")),
                "c1", new Page<>(List.of("c"), Optional.of("c2")),
                "c2", new Page<>(List.<String>of(), Optional.empty()));
        var requested = new ArrayList<PageRequest>();

        var stream = Pages.streamAll(PageRequest.of(2), request -> {
            requested.add(request);
            return pages.get(request.cursor() == null ? "" : request.cursor());
        });

        assertThat(requested).isEmpty();
        assertThat(stream.toList()).containsExactly("a", "b", "c");
        assertThat(requested).extracting(PageRequest::cursor).containsExactly(null, "c1", "c2");
        assertThat(requested).extracting(PageRequest::limit).containsOnly(2);
    }

    @Test
    void streamAllStopsAfterFirstElementsWhenLimited() {
        var requested = new ArrayList<PageRequest>();

        var first = Pages.streamAll(PageRequest.unpaged(), request -> {
            requested.add(request);
            return new Page<>(List.of("x", "y"), Optional.of("more"));
        }).findFirst();

        assertThat(first).contains("x");
        assertThat(requested).hasSize(1);
    }
}
