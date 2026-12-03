package org.eclipse.slm.aas.clients.core.http;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Objects;

/** UTF8-BASE64-URL encoding of identifiers used in AAS API paths (RFC 4648 §5, no padding). */
public final class IdEncoder {

    private IdEncoder() {
    }

    public static String encode(String identifier) {
        Objects.requireNonNull(identifier, "identifier");
        if (identifier.isBlank()) {
            throw new IllegalArgumentException("AAS identifiers must not be empty");
        }
        return Base64.getUrlEncoder().withoutPadding()
                .encodeToString(identifier.getBytes(StandardCharsets.UTF_8));
    }

    public static String decode(String encoded) {
        Objects.requireNonNull(encoded, "encoded");
        try {
            return new String(Base64.getUrlDecoder().decode(encoded), StandardCharsets.UTF_8);
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("Not a valid Base64URL identifier: '" + encoded + "'", e);
        }
    }
}
