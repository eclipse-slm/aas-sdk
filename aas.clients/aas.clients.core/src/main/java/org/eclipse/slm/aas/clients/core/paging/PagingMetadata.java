package org.eclipse.slm.aas.clients.core.paging;

import com.fasterxml.jackson.annotation.JsonProperty;

/** {@code paging_metadata} of paged and query results. {@code resultType} is only set by query endpoints. */
public record PagingMetadata(@JsonProperty("cursor") String cursor,
                             @JsonProperty("resultType") String resultType) {
}
