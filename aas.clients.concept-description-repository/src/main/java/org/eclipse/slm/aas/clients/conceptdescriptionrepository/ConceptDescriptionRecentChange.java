package org.eclipse.slm.aas.clients.conceptdescriptionrepository;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * One entry of {@code GET /concept-descriptions/$recent-changes} (V3.2). The spec declares the response as a
 * single {@code ConceptDescription} (a SwaggerHub defect: the other repositories answer a paged list of
 * {@code RecentChange} entries); the client reads the paged form of the other repositories, with the
 * {@code RecentChange} fields and the identifier. Unknown members are ignored, so full concept descriptions in the
 * list are read as well.
 *
 * @param type      the kind of change as sent by the server (the spec's {@code RecentChangeType} schema is missing
 *                  on SwaggerHub, so its values are not checked), or {@code null}
 * @param id        identifier of the concept description
 * @param createdAt creation time as sent by the server (ISO 8601), or {@code null}
 * @param updatedAt time of the last change as sent by the server (ISO 8601), or {@code null}
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record ConceptDescriptionRecentChange(@JsonProperty("type") String type,
                                             @JsonProperty("id") String id,
                                             @JsonProperty("createdAt") String createdAt,
                                             @JsonProperty("updatedAt") String updatedAt) {
}
