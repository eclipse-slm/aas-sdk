package org.eclipse.slm.aas.server.core.internal.routing;

import org.eclipse.slm.aas.server.core.error.BadRequestException;

import org.eclipse.slm.aas.server.core.provider.SubmodelProvider;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * The opaque cursor of the merged {@code GET /submodels} list: the index of the provider to continue with, a short
 * fingerprint of that provider and how to continue there. On the wire it is the Base64URL (no padding) of
 * {@code 2:<index>:<fingerprint>:<kind>:<inner>}.
 *
 * <p>The fingerprint (8 hex characters of the SHA-256 of the provider's class name, {@link #END_FINGERPRINT} for the
 * position behind the last provider) makes a cursor from another provider list, for example from before a
 * deployment that reordered or replaced providers, a 400 instead of a silently wrong page.
 *
 * <p><b>Internal:</b> used by the server core; not part of the public API and may change without notice.
 *
 * @param providerIndex index of the provider in registration order
 * @param fingerprint   {@link #fingerprint(SubmodelProvider)} of that provider
 * @param kind          {@link Kind#START}: start that provider from its beginning; {@link Kind#NATIVE}: pass
 *                      {@code inner} back as the provider's own cursor; {@link Kind#SDK}: the provider does not page,
 *                      continue after the submodel id {@code inner} in id order
 * @param inner         the provider cursor or last id; {@code null} for {@code START}
 */
public record CompositeCursor(int providerIndex, String fingerprint, Kind kind, String inner) {

    /** The fingerprint of the position behind the last provider. */
    public static final String END_FINGERPRINT = "00000000";

    private static final String VERSION = "2";
    private static final Pattern FINGERPRINT = Pattern.compile("[0-9a-f]{8}");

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
        if (fingerprint == null || !FINGERPRINT.matcher(fingerprint).matches()) {
            throw new IllegalArgumentException("fingerprint must be 8 hex characters");
        }
        if ((kind == Kind.START) != (inner == null)) {
            throw new IllegalArgumentException("START has no inner cursor, NATIVE and SDK need one");
        }
    }

    public static CompositeCursor start(int providerIndex, String fingerprint) {
        return new CompositeCursor(providerIndex, fingerprint, Kind.START, null);
    }

    /** 8 hex characters of the SHA-256 of the provider's class name. */
    public static String fingerprint(SubmodelProvider provider) {
        try {
            var hash = MessageDigest.getInstance("SHA-256")
                    .digest(provider.getClass().getName().getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash, 0, 4);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is not available", e);
        }
    }

    public String encode() {
        var plain = VERSION + ":" + providerIndex + ":" + fingerprint + ":" + kind.code + ":"
                + (inner == null ? "" : inner);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(plain.getBytes(StandardCharsets.UTF_8));
    }

    /**
     * @throws BadRequestException if the cursor was not produced by {@link #encode()}
     */
    public static CompositeCursor decode(String cursor) {
        try {
            var plain = new String(Base64.getUrlDecoder().decode(cursor), StandardCharsets.UTF_8);
            var parts = plain.split(":", 5);
            if (parts.length != 5 || !parts[0].equals(VERSION) || parts[3].length() != 1) {
                throw new IllegalArgumentException("unexpected format");
            }
            var kind = Kind.of(parts[3].charAt(0));
            return new CompositeCursor(Integer.parseInt(parts[1]), parts[2], kind,
                    kind == Kind.START ? null : parts[4]);
        } catch (IllegalArgumentException e) {
            throw new BadRequestException("Invalid cursor '" + cursor + "'", e);
        }
    }
}
