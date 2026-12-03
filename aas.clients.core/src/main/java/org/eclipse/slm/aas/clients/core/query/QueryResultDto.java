package org.eclipse.slm.aas.clients.core.query;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.databind.JsonNode;
import org.eclipse.slm.aas.clients.core.http.AasJson;
import org.eclipse.slm.aas.clients.core.paging.PagingMetadata;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Wire format of {@code QueryResult*} responses.
 *
 * <p><b>Internal:</b> used by client implementations; not part of the public API and may change without notice.
 */
public record QueryResultDto(@JsonProperty("paging_metadata") PagingMetadata pagingMetadata,
                             @JsonProperty("result") List<JsonNode> result) {

    public <T> QueryPage<T> toQueryPage(Class<T> type) {
        var items = new ArrayList<T>();
        var identifiers = new ArrayList<String>();
        for (var node : result == null ? List.<JsonNode>of() : result) {
            if (node == null || node.isNull()) {
                continue;
            }
            if (node.isTextual()) {
                identifiers.add(node.asText());
            } else {
                items.add(AasJson.mapper().convertValue(node, type));
            }
        }
        var cursor = Optional.ofNullable(pagingMetadata)
                .map(PagingMetadata::cursor)
                .filter(c -> !c.isBlank());
        return new QueryPage<>(items, identifiers, cursor);
    }
}
