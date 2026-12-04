package org.eclipse.slm.aas.core.paging;

import org.eclipse.slm.aas.core.json.AasJson;
import org.eclipse.slm.aas.core.valueonly.ValueOnly;
import org.junit.jupiter.api.Test;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

class PagedValueResultDtoTest {

    @Test
    void writesTheObjectEnvelopeWithCursor() throws Exception {
        var dto = PagedValueResultDto.of(ValueOnly.parse("{\"Temp\":21.50,\"On\":true}"), Optional.of("abc"));

        assertThat(AasJson.mapper().writeValueAsString(dto))
                .isEqualTo("{\"paging_metadata\":{\"cursor\":\"abc\"},\"result\":{\"Temp\":21.50,\"On\":true}}");
    }

    @Test
    void writesEmptyPagingMetadataWithoutCursor() throws Exception {
        var dto = PagedValueResultDto.of(ValueOnly.parse("[{\"a\":1},{\"b\":2}]"), Optional.empty());

        assertThat(AasJson.mapper().writeValueAsString(dto))
                .isEqualTo("{\"paging_metadata\":{},\"result\":[{\"a\":1},{\"b\":2}]}");
    }

    @Test
    void readsWhatItWrites() throws Exception {
        var json = "{\"paging_metadata\":{\"cursor\":\"x\"},\"result\":{\"Coll\":{\"Inner\":\"v\"}}}";

        var dto = AasJson.mapper().readValue(json, PagedValueResultDto.class);

        assertThat(dto.pagingMetadata().cursor()).isEqualTo("x");
        assertThat(dto.result()).isEqualTo(ValueOnly.parse("{\"Coll\":{\"Inner\":\"v\"}}"));
    }
}
