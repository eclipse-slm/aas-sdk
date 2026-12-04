package org.eclipse.slm.aas.clients.submodelservice;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import org.eclipse.slm.aas.clients.core.paging.PagingMetadata;
import org.eclipse.slm.aas.clients.core.valueonly.ValueOnly;

import java.util.Optional;

/** Wire format of {@code GetSubmodelElementsValueResult}. */
@JsonIgnoreProperties(ignoreUnknown = true)
record SubmodelElementsValueResultDto(@JsonProperty("paging_metadata") PagingMetadata pagingMetadata,
                                      @JsonProperty("result") ValueOnly result) {

    SubmodelElementsValuePage toPage() {
        var cursor = Optional.ofNullable(pagingMetadata).map(PagingMetadata::cursor).filter(c -> !c.isBlank());
        return new SubmodelElementsValuePage(result, cursor);
    }
}
