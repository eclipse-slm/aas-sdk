package org.eclipse.slm.aas.server.core.internal.handler;

import org.eclipse.digitaltwin.aas4j.v3.model.Reference;
import org.eclipse.digitaltwin.aas4j.v3.model.SpecificAssetId;
import org.eclipse.slm.aas.core.id.IdEncoder;
import org.eclipse.slm.aas.core.version.ApiVersion;
import org.eclipse.slm.aas.server.core.error.BadRequestException;
import org.eclipse.slm.aas.server.core.error.NotImplementedException;
import org.eclipse.slm.aas.server.core.internal.json.AasServerJson;
import org.eclipse.slm.aas.server.core.provider.ConceptDescriptionFilter;
import org.eclipse.slm.aas.server.core.provider.ShellFilter;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Decodes the filter parameters of {@code GET /shells} and {@code GET /concept-descriptions}: {@code assetIds} (each
 * the Base64URL of a {@code SpecificAssetId}, or of a JSON array of them), {@code isCaseOf} and
 * {@code dataSpecificationRef} (the Base64URL of a {@code Reference}), all in AAS JSON. A value that does not decode is
 * a 400.
 *
 * <p><b>Internal:</b> used by the server core; not part of the public API and may change without notice.
 */
final class QueryFilters {

    private static final AasServerJson JSON = AasServerJson.shared();

    private QueryFilters() {
    }

    static ShellFilter shellFilter(Map<String, List<String>> query) {
        var assetIds = new ArrayList<SpecificAssetId>();
        for (var value : query.getOrDefault("assetIds", List.of())) {
            assetIds.addAll(assetIds(value));
        }
        return ShellFilter.builder().assetIds(assetIds).idShort(SubmodelReads.single(query, "idShort")).build();
    }

    static ConceptDescriptionFilter conceptDescriptionFilter(Map<String, List<String>> query) {
        return ConceptDescriptionFilter.builder()
                .idShort(SubmodelReads.single(query, "idShort"))
                .isCaseOf(reference(query, "isCaseOf"))
                .dataSpecificationRef(reference(query, "dataSpecificationRef"))
                .build();
    }

    /**
     * V3.2 defines {@code createdFrom} and {@code updatedFrom} (change tracking) on the lists; a virtual repository
     * has no change history, so they answer 501 instead of an unfiltered list. Older versions ignore them.
     */
    static void rejectChangeTracking(ApiVersion version, Map<String, List<String>> query) {
        if (!version.isAtLeast(ApiVersion.V3_2)) {
            return;
        }
        for (var parameter : List.of("createdFrom", "updatedFrom")) {
            if (query.containsKey(parameter)) {
                throw new NotImplementedException("The '" + parameter + "' parameter (change tracking) is not"
                        + " implemented by this server");
            }
        }
    }

    private static List<SpecificAssetId> assetIds(String value) {
        var json = decode("assetIds", value);
        List<SpecificAssetId> decoded;
        try {
            if (json.stripLeading().startsWith("[")) {
                decoded = JSON.readList(json, SpecificAssetId.class);
            } else {
                var single = JSON.read(json, SpecificAssetId.class);
                // JSON "null" decodes to null
                decoded = single == null ? List.of() : List.of(single);
            }
        } catch (IllegalArgumentException e) {
            throw new BadRequestException("Invalid assetIds value '" + value
                    + "': not the Base64URL of a SpecificAssetId in AAS JSON", e);
        }
        if (decoded.isEmpty()) {
            throw new BadRequestException("Invalid assetIds value '" + value + "': no SpecificAssetId");
        }
        for (var assetId : decoded) {
            if (assetId == null || isBlank(assetId.getName()) || isBlank(assetId.getValue())) {
                throw new BadRequestException("Invalid assetIds value '" + value + "': name and value are required");
            }
        }
        return decoded;
    }

    private static Reference reference(Map<String, List<String>> query, String name) {
        var value = SubmodelReads.single(query, name);
        if (value == null) {
            return null;
        }
        Reference reference;
        try {
            reference = JSON.read(decode(name, value), Reference.class);
        } catch (IllegalArgumentException e) {
            throw new BadRequestException("Invalid " + name + " '" + value
                    + "': not the Base64URL of a Reference in AAS JSON", e);
        }
        if (reference == null || reference.getType() == null || reference.getKeys() == null
                || reference.getKeys().isEmpty()) {
            throw new BadRequestException("Invalid " + name + " '" + value + "': a reference needs a type and keys");
        }
        return reference;
    }

    private static String decode(String name, String value) {
        try {
            return IdEncoder.decodeStrict(value);
        } catch (IllegalArgumentException e) {
            throw new BadRequestException("Invalid " + name + " value '" + value
                    + "': not Base64URL-encoded UTF-8 text", e);
        }
    }

    private static boolean isBlank(String text) {
        return text == null || text.isBlank();
    }
}
