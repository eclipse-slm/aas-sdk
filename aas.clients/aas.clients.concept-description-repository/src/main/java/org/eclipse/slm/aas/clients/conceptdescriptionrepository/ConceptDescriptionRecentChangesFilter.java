package org.eclipse.slm.aas.clients.conceptdescriptionrepository;

import java.time.Instant;

/**
 * Filter of {@code GET /concept-descriptions/$recent-changes} (V3.2). {@code null} components are not sent.
 *
 * @param createdFrom only concept descriptions created at or after this instant, or {@code null}
 * @param updatedFrom only concept descriptions updated at or after this instant, or {@code null}
 */
public record ConceptDescriptionRecentChangesFilter(Instant createdFrom, Instant updatedFrom) {

    /** No filter: all recently changed concept descriptions. */
    public static ConceptDescriptionRecentChangesFilter none() {
        return new ConceptDescriptionRecentChangesFilter(null, null);
    }

    /** Returns a copy with the given created-from bound. */
    public ConceptDescriptionRecentChangesFilter withCreatedFrom(Instant createdFrom) {
        return new ConceptDescriptionRecentChangesFilter(createdFrom, updatedFrom);
    }

    /** Returns a copy with the given updated-from bound. */
    public ConceptDescriptionRecentChangesFilter withUpdatedFrom(Instant updatedFrom) {
        return new ConceptDescriptionRecentChangesFilter(createdFrom, updatedFrom);
    }
}
