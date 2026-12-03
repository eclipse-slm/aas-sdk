package org.eclipse.slm.aas.clients.core.paging;

/**
 * Paging parameters ({@code limit}, {@code cursor}). {@code null} values are not sent,
 * so the server applies its defaults.
 */
public record PageRequest(Integer limit, String cursor) {

    public PageRequest {
        if (limit != null && limit < 1) {
            throw new IllegalArgumentException("limit must be >= 1, was " + limit);
        }
        cursor = cursor == null || cursor.isBlank() ? null : cursor;
    }

    public static PageRequest of(int limit) {
        return new PageRequest(limit, null);
    }

    /** No limit and no cursor: the server's default page size applies. */
    public static PageRequest unpaged() {
        return new PageRequest(null, null);
    }

    public PageRequest withCursor(String cursor) {
        return new PageRequest(limit, cursor);
    }
}
