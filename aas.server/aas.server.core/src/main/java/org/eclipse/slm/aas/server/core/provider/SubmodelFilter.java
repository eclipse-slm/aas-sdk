package org.eclipse.slm.aas.server.core.provider;

import org.eclipse.digitaltwin.aas4j.v3.model.Key;
import org.eclipse.digitaltwin.aas4j.v3.model.Submodel;

import java.util.Objects;

/**
 * The filter query parameters of {@code GET /submodels} and its representations, already decoded. Immutable.
 * A final class with accessors rather than a record, so that further filters can be added without breaking
 * providers.
 */
public final class SubmodelFilter {

    private static final SubmodelFilter NONE = new SubmodelFilter(null, null);

    private final String semanticId;
    private final String idShort;

    private SubmodelFilter(String semanticId, String idShort) {
        this.semanticId = semanticId;
        this.idShort = idShort;
    }

    /** No filter. */
    public static SubmodelFilter none() {
        return NONE;
    }

    public static Builder builder() {
        return new Builder();
    }

    /**
     * The value of a key of the submodel's {@code semanticId} (the query parameter carries its Base64URL, as the
     * clients and BaSyx send it; this is the decoded value), or {@code null} for no filter.
     */
    public String semanticId() {
        return semanticId;
    }

    /** The submodel's idShort, or {@code null} for no filter. */
    public String idShort() {
        return idShort;
    }

    /** A copy with this semanticId ({@code null}: no filter). */
    public SubmodelFilter withSemanticId(String semanticId) {
        return new SubmodelFilter(semanticId, idShort);
    }

    /** A copy with this idShort ({@code null}: no filter). */
    public SubmodelFilter withIdShort(String idShort) {
        return new SubmodelFilter(semanticId, idShort);
    }

    /** Whether no filter is set. */
    public boolean isEmpty() {
        return semanticId == null && idShort == null;
    }

    /**
     * Whether a submodel passes the filters selected by {@code apply}: {@code semanticId} matches if any key of
     * the submodel's semanticId has this value; {@code idShort} must be equal.
     */
    public boolean matches(Submodel submodel, boolean applySemanticId, boolean applyIdShort) {
        Objects.requireNonNull(submodel, "submodel");
        if (applySemanticId && semanticId != null) {
            var reference = submodel.getSemanticId();
            if (reference == null || reference.getKeys() == null
                    || reference.getKeys().stream().map(Key::getValue).noneMatch(semanticId::equals)) {
                return false;
            }
        }
        return !applyIdShort || idShort == null || idShort.equals(submodel.getIdShort());
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof SubmodelFilter other && Objects.equals(semanticId, other.semanticId)
                && Objects.equals(idShort, other.idShort);
    }

    @Override
    public int hashCode() {
        return Objects.hash(semanticId, idShort);
    }

    @Override
    public String toString() {
        return "SubmodelFilter[semanticId=" + semanticId + ", idShort=" + idShort + "]";
    }

    /** Builder of {@link SubmodelFilter}. */
    public static final class Builder {

        private String semanticId;
        private String idShort;

        private Builder() {
        }

        public Builder semanticId(String semanticId) {
            this.semanticId = semanticId;
            return this;
        }

        public Builder idShort(String idShort) {
            this.idShort = idShort;
            return this;
        }

        public SubmodelFilter build() {
            return new SubmodelFilter(semanticId, idShort);
        }
    }
}
