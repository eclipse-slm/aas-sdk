package org.eclipse.slm.aas.clients.submodelrepository;

import java.time.Instant;

/**
 * Filter of {@code GET /submodels/$recent-changes} (V3.2). {@code null} components are not sent.
 *
 * @param semanticId  only submodels with this semantic id (raw key value; the client Base64URL-encodes it), or
 *                    {@code null}
 * @param createdFrom only submodels created at or after this instant, or {@code null}
 * @param updatedFrom only submodels updated at or after this instant, or {@code null}
 */
public record SubmodelRecentChangesFilter(String semanticId, Instant createdFrom, Instant updatedFrom) {

    public SubmodelRecentChangesFilter {
        if (semanticId != null && semanticId.isBlank()) {
            throw new IllegalArgumentException("semanticId must not be blank");
        }
    }

    /** No filter: all recently changed submodels. */
    public static SubmodelRecentChangesFilter none() {
        return new SubmodelRecentChangesFilter(null, null, null);
    }

    /** Returns a copy with the given (raw) semantic id. */
    public SubmodelRecentChangesFilter withSemanticId(String semanticId) {
        return new SubmodelRecentChangesFilter(semanticId, createdFrom, updatedFrom);
    }

    /** Returns a copy with the given created-from bound. */
    public SubmodelRecentChangesFilter withCreatedFrom(Instant createdFrom) {
        return new SubmodelRecentChangesFilter(semanticId, createdFrom, updatedFrom);
    }

    /** Returns a copy with the given updated-from bound. */
    public SubmodelRecentChangesFilter withUpdatedFrom(Instant updatedFrom) {
        return new SubmodelRecentChangesFilter(semanticId, createdFrom, updatedFrom);
    }
}
