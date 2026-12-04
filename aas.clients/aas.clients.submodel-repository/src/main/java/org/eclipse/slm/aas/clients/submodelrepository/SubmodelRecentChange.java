package org.eclipse.slm.aas.clients.submodelrepository;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import org.eclipse.digitaltwin.aas4j.v3.model.Reference;

import java.util.List;

/**
 * One entry of {@code GET /submodels/$recent-changes} (V3.2).
 *
 * @param type                    the kind of change as sent by the server (the spec's {@code RecentChangeType}
 *                                schema is missing on SwaggerHub, so its values are not checked)
 * @param id                      identifier of the submodel
 * @param semanticId              semantic id of the submodel, or {@code null}
 * @param supplementalSemanticIds supplemental semantic ids; empty if none
 * @param createdAt               creation time as sent by the server (ISO 8601), or {@code null}
 * @param updatedAt               time of the last change as sent by the server (ISO 8601), or {@code null}
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record SubmodelRecentChange(@JsonProperty("type") String type,
                                   @JsonProperty("id") String id,
                                   @JsonProperty("semanticId") Reference semanticId,
                                   @JsonProperty("supplementalSemanticIds") List<Reference> supplementalSemanticIds,
                                   @JsonProperty("createdAt") String createdAt,
                                   @JsonProperty("updatedAt") String updatedAt) {

    public SubmodelRecentChange {
        supplementalSemanticIds = supplementalSemanticIds == null ? List.of() : List.copyOf(supplementalSemanticIds);
    }
}
