package org.eclipse.slm.aas.core.paging;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import org.eclipse.slm.aas.core.valueonly.ValueOnly;

import java.util.Objects;
import java.util.Optional;

/**
 * Wire format of the paged ValueOnly results {@code GetSubmodelElementsValueResult} ({@code result}: one object keyed
 * by the idShorts of the elements on the page, from V3.0.4 on) and {@code GetSubmodelsValueResult} ({@code result}:
 * a list of submodel values). Unlike {@link PagedResultDto}, {@code result} is not a list of model objects but one
 * ValueOnly tree, written exactly by the ValueOnly Jackson module of {@code AasJson}.
 *
 * <p><b>Internal:</b> used by the AAS SDK clients and server; not part of the public API and may change without notice.
 *
 * @param pagingMetadata the paging metadata; never {@code null} ({@code {}} without a cursor, as the schema requires
 *                       {@code paging_metadata})
 * @param result         the values of the page
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record PagedValueResultDto(@JsonProperty("paging_metadata") PagingMetadata pagingMetadata,
                                  @JsonProperty("result") ValueOnly result) {

    public PagedValueResultDto {
        pagingMetadata = pagingMetadata == null ? new PagingMetadata(null, null) : pagingMetadata;
        Objects.requireNonNull(result, "result");
    }

    /**
     * @param result     the values of the page
     * @param nextCursor the cursor of the next page, if there is one
     * @return the envelope
     */
    public static PagedValueResultDto of(ValueOnly result, Optional<String> nextCursor) {
        return new PagedValueResultDto(new PagingMetadata(nextCursor.orElse(null), null), result);
    }
}
