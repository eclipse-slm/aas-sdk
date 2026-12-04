package org.eclipse.slm.aas.clients.submodelrepository;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import org.eclipse.slm.aas.clients.core.paging.Page;
import org.eclipse.slm.aas.clients.core.paging.PagingMetadata;
import org.eclipse.slm.aas.clients.core.valueonly.ValueNode;
import org.eclipse.slm.aas.clients.core.valueonly.ValueOnly;

import java.util.List;
import java.util.Optional;

/**
 * Wire format of {@code GetSubmodelsValueResult}. Servers send {@code result} as a list of submodel values; the
 * schema declares a single {@code SubmodelValue} (a spec error), so an object is read as a page with one item.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
record SubmodelsValueResultDto(@JsonProperty("paging_metadata") PagingMetadata pagingMetadata,
                               @JsonProperty("result") ValueOnly result) {

    Page<ValueOnly> toPage() {
        var cursor = Optional.ofNullable(pagingMetadata).map(PagingMetadata::cursor).filter(c -> !c.isBlank());
        List<ValueOnly> items;
        if (result == null || result.root().isNull()) {
            items = List.of();
        } else if (result.root() instanceof ValueNode.ListValue list) {
            items = list.items().stream().map(ValueOnly::of).toList();
        } else {
            items = List.of(result);
        }
        return new Page<>(items, cursor);
    }
}
