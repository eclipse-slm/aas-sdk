package org.eclipse.slm.aas.clients.shellrepository;

import org.eclipse.digitaltwin.aas4j.v3.model.SpecificAssetId;
import org.eclipse.slm.aas.clients.core.http.IdEncoder;

import java.util.List;

/**
 * Filter of {@code GET /shells} and {@code GET /shells/$reference}. {@code null} components and an empty
 * {@code assetIds} list are not sent. Asset ids are validated and encoded when the filter is created.
 *
 * <p>Each asset id is serialized with all its fields. BaSyx milestone-15 answers 500 when an asset id has
 * {@code externalSubjectId} or {@code semanticId} set; for it, use asset ids with name and value only.
 *
 * <pre>{@code
 * var filter = ShellFilter.none().withAssetIds(List.of(
 *         new DefaultSpecificAssetId.Builder().name("globalAssetId").value("urn:example:asset:1").build()));
 * }</pre>
 *
 * @param assetIds only shells with all of these asset ids; a global asset id is given as a specific asset id named
 *                 {@code globalAssetId}. Each is sent as one {@code assetIds} parameter, the Base64URL of its JSON.
 *                 Empty for no restriction
 * @param idShort  only shells with this idShort, or {@code null} for all
 * @throws IllegalArgumentException if {@code idShort} is blank, or an asset id has a blank name or value
 */
public record ShellFilter(List<SpecificAssetId> assetIds, String idShort) {

    public ShellFilter {
        assetIds = assetIds == null ? List.of() : List.copyOf(assetIds);
        assetIds.forEach(IdEncoder::encodeSpecificAssetId);
        if (idShort != null && idShort.isBlank()) {
            throw new IllegalArgumentException("idShort must not be blank");
        }
    }

    /** No filter: all shells. */
    public static ShellFilter none() {
        return new ShellFilter(List.of(), null);
    }

    /** Returns a copy with the given asset ids (empty for no restriction). */
    public ShellFilter withAssetIds(List<SpecificAssetId> assetIds) {
        return new ShellFilter(assetIds, idShort);
    }

    /** Returns a copy with the given idShort. */
    public ShellFilter withIdShort(String idShort) {
        return new ShellFilter(assetIds, idShort);
    }
}
