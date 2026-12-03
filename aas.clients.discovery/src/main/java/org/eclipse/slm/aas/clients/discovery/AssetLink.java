package org.eclipse.slm.aas.clients.discovery;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.Objects;

/**
 * Name/value pair to search shells with POST {@code /lookup/shellsByAssetLink} (V3.1+). Use
 * {@link #globalAssetId(String)} to search for the global asset id (Constraint AASd-116).
 *
 * @param name  name of the specific asset id, or {@value #GLOBAL_ASSET_ID}
 * @param value value of the specific asset id
 */
public record AssetLink(@JsonProperty("name") String name, @JsonProperty("value") String value) {

    /** Name under which the global asset id is searched. */
    public static final String GLOBAL_ASSET_ID = "globalAssetId";

    public AssetLink {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(value, "value");
        if (name.isBlank()) {
            throw new IllegalArgumentException("name must not be blank");
        }
        if (value.isBlank()) {
            throw new IllegalArgumentException("value must not be blank");
        }
    }

    /**
     * Link that matches shells with the specific asset id {@code name} and {@code value}.
     *
     * @param name  name of the specific asset id
     * @param value value of the specific asset id
     * @return the asset link
     * @throws NullPointerException     if name or value is null
     * @throws IllegalArgumentException if name or value is blank
     */
    public static AssetLink of(String name, String value) {
        return new AssetLink(name, value);
    }

    /** Link that matches shells whose global asset id is {@code value}. */
    public static AssetLink globalAssetId(String value) {
        return new AssetLink(GLOBAL_ASSET_ID, value);
    }
}
