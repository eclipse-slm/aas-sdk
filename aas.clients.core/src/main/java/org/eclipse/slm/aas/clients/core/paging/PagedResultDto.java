package org.eclipse.slm.aas.clients.core.paging;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.Optional;

/** Wire format of AAS {@code PagedResult} responses. */
public record PagedResultDto<T>(@JsonProperty("paging_metadata") PagingMetadata pagingMetadata,
                                @JsonProperty("result") java.util.List<T> result) {

    public Page<T> toPage() {
        var cursor = Optional.ofNullable(pagingMetadata)
                .map(PagingMetadata::cursor)
                .filter(c -> !c.isBlank());
        return new Page<>(result, cursor);
    }
}
