package org.eclipse.slm.aas.clients.core.async;

import java.util.Objects;

/**
 * Handle of an asynchronous bulk request. {@code handleId} is used as-is in
 * {@code /bulk/status/{handleId}} and {@code /bulk/result/{handleId}} (the server returns it already encoded).
 */
public record BulkHandle(String handleId) {

    public BulkHandle {
        Objects.requireNonNull(handleId, "handleId");
        if (handleId.isBlank()) {
            throw new IllegalArgumentException("handleId must not be blank");
        }
    }

    /** Takes the last path segment of a {@code Location} header (absolute or relative). */
    public static BulkHandle fromLocation(String location) {
        Objects.requireNonNull(location, "location");
        var path = location.split("[?#]", 2)[0].replaceAll("/+$", "");
        return new BulkHandle(path.substring(path.lastIndexOf('/') + 1));
    }
}
