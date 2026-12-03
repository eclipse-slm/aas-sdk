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
    }
}
