package org.eclipse.slm.aas.clients.core.query;

import org.eclipse.digitaltwin.aas4j.v3.model.SubmodelDescriptor;
import org.eclipse.slm.aas.clients.core.http.AasJson;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class QueryTest {

    private static final String QUERY = """
            {"$condition":{"$eq":[{"$field":"$sm#idShort"},{"$strVal":"Nameplate"}]}}""";

    @Test
    void serializesAsRawJson() throws Exception {
        var query = AasQuery.parse(QUERY);

        assertThat(AasJson.mapper().writeValueAsString(query))
                .isEqualTo(AasJson.mapper().readTree(QUERY).toString());
    }

    @Test
    void requiresCondition() {
        assertThatThrownBy(() -> AasQuery.parse("{\"$select\":\"id\"}"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("$condition");
        assertThatThrownBy(() -> AasQuery.parse("not json"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void decodesDescriptorsAndIdentifiers() throws Exception {
        var json = """
                {"paging_metadata":{"cursor":"next","resultType":"SubmodelDescriptor"},
                 "result":[{"id":"urn:x:1","endpoints":[{"interface":"SUBMODEL-3.0","protocolInformation":{"href":"http://x"}}]},
                           "urn:x:2"]}""";

        var page = AasJson.mapper().readValue(json, QueryResultDto.class).toQueryPage(SubmodelDescriptor.class);

        assertThat(page.items()).extracting(SubmodelDescriptor::getId).containsExactly("urn:x:1");
        assertThat(page.identifiers()).containsExactly("urn:x:2");
        assertThat(page.nextCursor()).contains("next");
    }

    @Test
    void queryPageNormalisesNullCursorAndConvertsToPage() {
        var page = new QueryPage<>(java.util.List.of("a"), java.util.List.of("id"), null);

        assertThat(page.nextCursor()).isEmpty();
        assertThat(page.hasNext()).isFalse();

        var withCursor = new QueryPage<>(java.util.List.of("a"), java.util.List.of(), java.util.Optional.of("c"));
        assertThat(withCursor.hasNext()).isTrue();
        assertThat(withCursor.toPage().items()).containsExactly("a");
        assertThat(withCursor.toPage().nextCursor()).contains("c");
    }

    @Test
    void queryResultSkipsNullEntries() throws Exception {
        var json = "{\"result\":[null,\"urn:x:2\",null]}";

        var page = AasJson.mapper().readValue(json, QueryResultDto.class).toQueryPage(SubmodelDescriptor.class);

        assertThat(page.items()).isEmpty();
        assertThat(page.identifiers()).containsExactly("urn:x:2");
    }
}
