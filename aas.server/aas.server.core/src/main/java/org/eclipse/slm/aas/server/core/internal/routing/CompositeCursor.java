package org.eclipse.slm.aas.server.core.internal.routing;

import org.eclipse.slm.aas.server.core.error.BadRequestException;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Objects;

/**
 * The opaque cursor of the merged {@code GET /submodels} list: the index of the provider to continue with and how
 * to continue there. On the wire it is the Base64URL (no padding) of {@code 1:<index>:<kind>:<inner>}.
 *
 * <p><b>Internal:</b> used by the server core; not part of the public API and may change without notice.
 *
 * @param providerIndex index of the provider in registration order
 * @param kind          {@link Kind#START}: start that provider from its beginning; {@link Kind#NATIVE}: pass
 *                      {@code inner} back as the provider's own cursor; {@link Kind#SDK}: the provider does not page,
 *                      continue after the submodel id {@code inner} in id order
 * @param inner         the provider cursor or last id; {@code null} for {@code START}
 */
public record CompositeCursor(int providerIndex, Kind kind, String inner) {

    private static final String VERSION = "1";

    /** How to continue at the provider. */
    public enum Kind {
        START('B'), NATIVE('N'), SDK('S');

        private final char code;

        Kind(char code) {
            this.code = code;
        }

        static Kind of(char code) {
            for (var kind : values()) {
                if (kind.code == code) {
                    return kind;
                }
            }
            throw new IllegalArgumentException("unknown kind " + code);
        }
    }

    public CompositeCursor {
        Objects.requireNonNull(kind, "kind");
        if (providerIndex < 0) {
            throw new IllegalArgumentException("providerIndex must not be negative");
        }
        if ((kind == Kind.START) != (inner == null)) {
            throw new IllegalArgumentException("START has no inner cursor, NATIVE and SDK need one");
        }
    }

    public static CompositeCursor start(int providerIndex) {
        return new CompositeCursor(providerIndex, Kind.START, null);
    }

    public String encode() {
        var plain = VERSION + ":" + providerIndex + ":" + kind.code + ":" + (inner == null ? "" : inner);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(plain.getBytes(StandardCharsets.UTF_8));
    }

    /**
     * @throws BadRequestException if the cursor was not produced by {@link #encode()}
     */
    public static CompositeCursor decode(String cursor) {
        try {
            var plain = new String(Base64.getUrlDecoder().decode(cursor), StandardCharsets.UTF_8);
            var parts = plain.split(":", 4);
            if (parts.length != 4 || !parts[0].equals(VERSION) || parts[2].length() != 1) {
                throw new IllegalArgumentException("unexpected format");
            }
            var kind = Kind.of(parts[2].charAt(0));
            return new CompositeCursor(Integer.parseInt(parts[1]), kind, kind == Kind.START ? null : parts[3]);
        } catch (IllegalArgumentException e) {
            throw new BadRequestException("Invalid cursor '" + cursor + "'", e);
        }
    }
}
