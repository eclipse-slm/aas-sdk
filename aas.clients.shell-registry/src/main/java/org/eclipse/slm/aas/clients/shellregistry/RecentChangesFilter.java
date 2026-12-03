package org.eclipse.slm.aas.clients.shellregistry;

import org.eclipse.digitaltwin.aas4j.v3.model.AssetKind;
import org.eclipse.digitaltwin.aas4j.v3.model.SpecificAssetId;

import org.eclipse.slm.aas.clients.core.http.IdEncoder;

import java.time.Instant;
import java.util.List;

/**
 * Filter of GET {@code /shell-descriptors/$recent-changes} (V3.2). {@code null} components and an empty
 * {@code assetIds} list are not sent. {@code assetType} is raw; the client Base64URL-encodes it and every asset id.
 *
 * @param assetKind   only descriptors of this asset kind, or {@code null}
 * @param assetType   only descriptors of this (raw) asset type, or {@code null}
 * @param assetIds    only descriptors with these specific asset ids; empty for no restriction
 * @param createdFrom only descriptors created at or after this instant, or {@code null}
 * @param updatedFrom only descriptors updated at or after this instant, or {@code null}
 * @throws IllegalArgumentException if {@code assetType} is blank, or an asset id has a blank name or value
 */
public record RecentChangesFilter(AssetKind assetKind, String assetType, List<SpecificAssetId> assetIds,
                                  Instant createdFrom, Instant updatedFrom) {

    public RecentChangesFilter {
        if (assetType != null && assetType.isBlank()) {
            throw new IllegalArgumentException("assetType must not be blank");
        }
        assetIds = assetIds == null ? List.of() : List.copyOf(assetIds);
        assetIds.forEach(IdEncoder::encodeSpecificAssetId);
    }

    /** No filter: all recently changed descriptors. */
    public static RecentChangesFilter none() {
        return new RecentChangesFilter(null, null, List.of(), null, null);
    }

    /** Returns a copy with the given asset kind. */
    public RecentChangesFilter withAssetKind(AssetKind assetKind) {
        return new RecentChangesFilter(assetKind, assetType, assetIds, createdFrom, updatedFrom);
    }

    /** Returns a copy with the given asset type. */
    public RecentChangesFilter withAssetType(String assetType) {
        return new RecentChangesFilter(assetKind, assetType, assetIds, createdFrom, updatedFrom);
    }

    /** Returns a copy with the given asset ids (empty for no restriction). */
    public RecentChangesFilter withAssetIds(List<SpecificAssetId> assetIds) {
        return new RecentChangesFilter(assetKind, assetType, assetIds, createdFrom, updatedFrom);
    }

    /** Returns a copy with the given created-from bound. */
    public RecentChangesFilter withCreatedFrom(Instant createdFrom) {
        return new RecentChangesFilter(assetKind, assetType, assetIds, createdFrom, updatedFrom);
    }

    /** Returns a copy with the given updated-from bound. */
    public RecentChangesFilter withUpdatedFrom(Instant updatedFrom) {
        return new RecentChangesFilter(assetKind, assetType, assetIds, createdFrom, updatedFrom);
    }
}
