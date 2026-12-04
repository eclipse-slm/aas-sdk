package org.eclipse.slm.aas.core.id;

import com.fasterxml.jackson.core.JsonProcessingException;
import org.eclipse.digitaltwin.aas4j.v3.model.Reference;
import org.eclipse.digitaltwin.aas4j.v3.model.SpecificAssetId;
import org.eclipse.slm.aas.core.json.AasJson;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Objects;

/**
 * UTF8-BASE64-URL encoding (RFC 4648 §5, no padding) of identifiers used in AAS API paths, of the
 * specific asset ids used in {@code assetIds} query parameters and of the references used in query parameters such
 * as {@code isCaseOf}.
 */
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

    /**
     * Encodes a specific asset id for an {@code assetIds} query parameter: UTF8-BASE64-URL (no padding) of its AAS
     * JSON serialization, e.g. {@code {"name":"serial","value":"sn-1"}}. Used by GET {@code /lookup/shells}
     * (Discovery) and GET {@code /shell-descriptors/$recent-changes} (AAS Registry V3.2).
     *
     * @param specificAssetId the specific asset id; name and value are required
     * @return the encoded value of one {@code assetIds} parameter
     * @throws IllegalArgumentException if name or value is missing or blank
     */
    public static String encodeSpecificAssetId(SpecificAssetId specificAssetId) {
        Objects.requireNonNull(specificAssetId, "specificAssetId");
        if (specificAssetId.getName() == null || specificAssetId.getName().isBlank()) {
            throw new IllegalArgumentException("A specific asset id needs a name");
        }
        if (specificAssetId.getValue() == null || specificAssetId.getValue().isBlank()) {
            throw new IllegalArgumentException("A specific asset id needs a value");
        }
        byte[] json;
        try {
            json = AasJson.mapper().writeValueAsBytes(specificAssetId);
        } catch (JsonProcessingException e) {
            throw new IllegalArgumentException("Cannot serialize specific asset id: " + e.getOriginalMessage(), e);
        }
        return Base64.getUrlEncoder().withoutPadding().encodeToString(json);
    }

    /**
     * Encodes a reference for a query parameter such as {@code isCaseOf} or {@code dataSpecificationRef}
     * (GET {@code /concept-descriptions}): UTF8-BASE64-URL (no padding) of its AAS JSON serialization, e.g.
     * {@code {"type":"ExternalReference","keys":[{"type":"GlobalReference","value":"0173-1#02-AAA123#001"}]}}.
     *
     * @param reference the reference; type and at least one key are required
     * @return the encoded parameter value
     * @throws IllegalArgumentException if the type or the keys are missing
     */
    public static String encodeReference(Reference reference) {
        Objects.requireNonNull(reference, "reference");
        if (reference.getType() == null) {
            throw new IllegalArgumentException("A reference needs a type");
        }
        if (reference.getKeys() == null || reference.getKeys().isEmpty()) {
            throw new IllegalArgumentException("A reference needs at least one key");
        }
        byte[] json;
        try {
            json = AasJson.mapper().writeValueAsBytes(reference);
        } catch (JsonProcessingException e) {
            throw new IllegalArgumentException("Cannot serialize reference: " + e.getOriginalMessage(), e);
        }
        return Base64.getUrlEncoder().withoutPadding().encodeToString(json);
    }
}
