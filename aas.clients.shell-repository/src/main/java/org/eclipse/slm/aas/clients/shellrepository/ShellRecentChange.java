package org.eclipse.slm.aas.clients.shellrepository;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import org.eclipse.digitaltwin.aas4j.v3.model.SpecificAssetId;

import java.util.List;

/**
 * One entry of {@code GET /shells/$recent-changes} (V3.2).
 *
 * @param type             the kind of change as sent by the server (the spec's {@code RecentChangeType} schema is
 *                         missing on SwaggerHub, so its values are not checked)
 * @param id               identifier of the shell
 * @param globalAssetId    global asset id of the shell, or {@code null}
 * @param specificAssetIds specific asset ids of the shell; empty if none
 * @param createdAt        creation time as sent by the server (ISO 8601), or {@code null}
 * @param updatedAt        time of the last change as sent by the server (ISO 8601), or {@code null}
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record ShellRecentChange(@JsonProperty("type") String type,
                                @JsonProperty("id") String id,
                                @JsonProperty("globalAssetId") String globalAssetId,
                                @JsonProperty("specificAssetIds") List<SpecificAssetId> specificAssetIds,
                                @JsonProperty("createdAt") String createdAt,
                                @JsonProperty("updatedAt") String updatedAt) {

    public ShellRecentChange {
        specificAssetIds = specificAssetIds == null ? List.of() : List.copyOf(specificAssetIds);
    }
}
