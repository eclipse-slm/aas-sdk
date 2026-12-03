package org.eclipse.slm.aas.clients.core.query;

import java.util.List;
import java.util.Optional;

/**
 * One page of query results. Depending on {@code $select}, the server returns full objects ({@link #items()})
 * or only identifiers ({@link #identifiers()}).
 */
public record QueryPage<T>(List<T> items, List<String> identifiers, Optional<String> nextCursor) {

    public QueryPage {
        items = List.copyOf(items);
        identifiers = List.copyOf(identifiers);
        nextCursor = nextCursor == null ? Optional.empty() : nextCursor;
    }

    public boolean hasNext() {
        return nextCursor.isPresent();
    }

    /** The full-object items with the same cursor, as a plain {@link org.eclipse.slm.aas.clients.core.paging.Page}. */
    public org.eclipse.slm.aas.clients.core.paging.Page<T> toPage() {
        return new org.eclipse.slm.aas.clients.core.paging.Page<>(items, nextCursor);
    }
}
