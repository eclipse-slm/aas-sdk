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
        if (location == null || location.isBlank()) {
            throw new IllegalStateException("Location header is missing or blank");
        }
        String rawPath;
        try {
            rawPath = java.net.URI.create(location.trim()).getRawPath();
        } catch (IllegalArgumentException e) {
            throw new IllegalStateException("Location header is not a valid URI: " + location, e);
        }
        var path = rawPath == null ? "" : rawPath.replaceAll("/+$", "");
        var handleId = path.substring(path.lastIndexOf('/') + 1);
        if (handleId.isEmpty()) {
            throw new IllegalStateException("Location header has no path to take a handle id from: " + location);
        }
        return new BulkHandle(handleId);
    }
}
