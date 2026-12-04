package org.eclipse.slm.aas.server.core.internal.routing;

import org.eclipse.slm.aas.server.core.error.BadRequestException;

import java.nio.charset.StandardCharsets;
import java.util.Base64;

/**
 * The opaque cursor of {@code GET /submodels/{id}/submodel-elements} and its representations: the position of the
 * next top-level element, as Base64URL (no padding) of {@code e:<offset>}. The elements are paged in model order.
 *
 * <p><b>Internal:</b> used by the server core; not part of the public API and may change without notice.
 */
public final class OffsetCursor {

    private OffsetCursor() {
    }

    public static String encode(int offset) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(("e:" + offset).getBytes(StandardCharsets.UTF_8));
    }

    /**
     * @throws BadRequestException if the cursor was not produced by {@link #encode(int)}
     */
    public static int decode(String cursor) {
        try {
            var plain = new String(Base64.getUrlDecoder().decode(cursor), StandardCharsets.UTF_8);
            if (!plain.startsWith("e:")) {
                throw new IllegalArgumentException("unexpected format");
            }
            var offset = Integer.parseInt(plain.substring(2));
            if (offset < 0) {
                throw new IllegalArgumentException("negative offset");
            }
            return offset;
        } catch (IllegalArgumentException e) {
            throw new BadRequestException("Invalid cursor '" + cursor + "'", e);
        }
    }
}
