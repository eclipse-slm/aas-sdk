package org.eclipse.slm.aas.core.paging;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.Optional;

/**
 * Wire format of AAS {@code PagedResult} responses.
 *
 * <p><b>Internal:</b> used by the AAS SDK clients and server; not part of the public API and may change without notice.
 */
public record PagedResultDto<T>(@JsonProperty("paging_metadata") PagingMetadata pagingMetadata,
                                @JsonProperty("result") java.util.List<T> result) {

    public Page<T> toPage() {
        var cursor = Optional.ofNullable(pagingMetadata)
                .map(PagingMetadata::cursor)
                .filter(c -> !c.isBlank());
        var items = result == null ? java.util.List.<T>of()
                : result.stream().filter(java.util.Objects::nonNull).toList();
        return new Page<>(items, cursor);
    }
}
