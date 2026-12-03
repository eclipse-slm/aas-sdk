package org.eclipse.slm.aas.clients.shellregistry;

import org.eclipse.digitaltwin.aas4j.v3.model.AssetKind;

/**
 * Filter of GET {@code /shell-descriptors}. {@code null} components are not sent. {@code assetType} is the raw
 * asset type; the client Base64URL-encodes it as the specification requires.
 *
 * <pre>{@code
 * var filter = ShellDescriptorFilter.none().withAssetKind(AssetKind.TYPE).withAssetType("urn:type:pump");
 * }</pre>
 *
 * @param assetKind only descriptors of this asset kind, or {@code null} for all
 * @param assetType only descriptors of this (raw, not encoded) asset type, or {@code null} for all
 */
public record ShellDescriptorFilter(AssetKind assetKind, String assetType) {

    public ShellDescriptorFilter {
        if (assetType != null && assetType.isBlank()) {
            throw new IllegalArgumentException("assetType must not be blank");
        }
    }

    /** No filter: all descriptors. */
    public static ShellDescriptorFilter none() {
        return new ShellDescriptorFilter(null, null);
    }

    /** Returns a copy with the given asset kind. */
    public ShellDescriptorFilter withAssetKind(AssetKind assetKind) {
        return new ShellDescriptorFilter(assetKind, assetType);
    }

    /** Returns a copy with the given (raw) asset type. */
    public ShellDescriptorFilter withAssetType(String assetType) {
        return new ShellDescriptorFilter(assetKind, assetType);
    }
}
