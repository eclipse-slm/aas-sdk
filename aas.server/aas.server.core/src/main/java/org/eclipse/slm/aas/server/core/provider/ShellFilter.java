package org.eclipse.slm.aas.server.core.provider;

import org.eclipse.digitaltwin.aas4j.v3.model.AssetAdministrationShell;
import org.eclipse.digitaltwin.aas4j.v3.model.SpecificAssetId;

import java.util.List;
import java.util.Objects;

/**
 * The filter query parameters of {@code GET /shells} and {@code GET /shells/$reference}, already decoded. Immutable.
 * A final class with accessors rather than a record, so that further filters can be added without breaking
 * providers.
 *
 * <p>On the wire every {@code assetIds} value is the Base64URL (UTF-8, padding optional) of one
 * {@code SpecificAssetId} in AAS JSON, e.g. {@code {"name":"serialNumber","value":"4711"}} (V3.0.1 and later; the SDK
 * also accepts the Base64URL of a JSON array of them). A global asset id is the specific asset id named
 * {@value #GLOBAL_ASSET_ID}.
 */
public final class ShellFilter {

    /** The name under which a filter asset id matches the shell's {@code assetInformation.globalAssetId}. */
    public static final String GLOBAL_ASSET_ID = "globalAssetId";

    private static final ShellFilter NONE = new ShellFilter(List.of(), null);

    private final List<SpecificAssetId> assetIds;
    private final String idShort;

    private ShellFilter(List<SpecificAssetId> assetIds, String idShort) {
        this.assetIds = List.copyOf(assetIds);
        this.idShort = idShort;
    }

    /** No filter. */
    public static ShellFilter none() {
        return NONE;
    }

    public static Builder builder() {
        return new Builder();
    }

    /**
     * The requested asset ids (all must match); empty for no filter. Only their {@code name} and {@code value} are
     * compared. Do not modify them.
     */
    public List<SpecificAssetId> assetIds() {
        return assetIds;
    }

    /** The shell's idShort, or {@code null} for no filter. */
    public String idShort() {
        return idShort;
    }

    /** A copy with these asset ids (empty: no filter). */
    public ShellFilter withAssetIds(List<SpecificAssetId> assetIds) {
        return new ShellFilter(Objects.requireNonNull(assetIds, "assetIds"), idShort);
    }

    /** A copy with this idShort ({@code null}: no filter). */
    public ShellFilter withIdShort(String idShort) {
        return new ShellFilter(assetIds, idShort);
    }

    /** Whether no filter is set. */
    public boolean isEmpty() {
        return assetIds.isEmpty() && idShort == null;
    }

    /**
     * Whether a shell passes all set filters: every asset id matches, either as {@value #GLOBAL_ASSET_ID} the
     * shell's global asset id, or a specific asset id of the shell with the same name and value; {@code idShort}
     * must be equal.
     */
    public boolean matches(AssetAdministrationShell shell) {
        Objects.requireNonNull(shell, "shell");
        if (idShort != null && !idShort.equals(shell.getIdShort())) {
            return false;
        }
        var info = shell.getAssetInformation();
        for (var assetId : assetIds) {
            if (info == null) {
                return false;
            }
            var name = assetId.getName();
            var value = assetId.getValue();
            var global = GLOBAL_ASSET_ID.equals(name) && value != null && value.equals(info.getGlobalAssetId());
            var specific = info.getSpecificAssetIds() != null && info.getSpecificAssetIds().stream()
                    .filter(Objects::nonNull)
                    .anyMatch(s -> Objects.equals(name, s.getName()) && Objects.equals(value, s.getValue()));
            if (!global && !specific) {
                return false;
            }
        }
        return true;
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof ShellFilter other && names(assetIds).equals(names(other.assetIds))
                && Objects.equals(idShort, other.idShort);
    }

    @Override
    public int hashCode() {
        return Objects.hash(names(assetIds), idShort);
    }

    @Override
    public String toString() {
        return "ShellFilter[assetIds=" + names(assetIds) + ", idShort=" + idShort + "]";
    }

    /** {@code name=value} of each asset id, the part the filter compares. */
    private static List<String> names(List<SpecificAssetId> assetIds) {
        return assetIds.stream().map(a -> a.getName() + "=" + a.getValue()).toList();
    }

    /** Builder of {@link ShellFilter}. */
    public static final class Builder {

        private List<SpecificAssetId> assetIds = List.of();
        private String idShort;

        private Builder() {
        }

        public Builder assetIds(List<SpecificAssetId> assetIds) {
            this.assetIds = Objects.requireNonNull(assetIds, "assetIds");
            return this;
        }

        public Builder idShort(String idShort) {
            this.idShort = idShort;
            return this;
        }

        public ShellFilter build() {
            return new ShellFilter(assetIds, idShort);
        }
    }
}
