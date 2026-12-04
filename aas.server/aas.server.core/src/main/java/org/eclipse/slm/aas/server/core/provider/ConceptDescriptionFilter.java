package org.eclipse.slm.aas.server.core.provider;

import org.eclipse.digitaltwin.aas4j.v3.model.ConceptDescription;
import org.eclipse.digitaltwin.aas4j.v3.model.Key;
import org.eclipse.digitaltwin.aas4j.v3.model.Reference;

import java.util.List;
import java.util.Objects;

/**
 * The filter query parameters of {@code GET /concept-descriptions}, already decoded. Immutable. A final class with
 * accessors rather than a record, so that further filters can be added without breaking providers.
 *
 * <p>On the wire {@code isCaseOf} and {@code dataSpecificationRef} are the Base64URL (UTF-8) of a {@code Reference} in
 * AAS JSON, e.g. {@code {"type":"ExternalReference","keys":[{"type":"GlobalReference","value":"0173-1#02-AAA123#001"}]}}.
 * References are compared by their type and their keys (type and value, in order); {@code referredSemanticId} is
 * ignored.
 */
public final class ConceptDescriptionFilter {

    private static final ConceptDescriptionFilter NONE = new ConceptDescriptionFilter(null, null, null);

    private final String idShort;
    private final Reference isCaseOf;
    private final Reference dataSpecificationRef;

    private ConceptDescriptionFilter(String idShort, Reference isCaseOf, Reference dataSpecificationRef) {
        this.idShort = idShort;
        this.isCaseOf = isCaseOf;
        this.dataSpecificationRef = dataSpecificationRef;
    }

    /** No filter. */
    public static ConceptDescriptionFilter none() {
        return NONE;
    }

    public static Builder builder() {
        return new Builder();
    }

    /** The concept description's idShort, or {@code null} for no filter. */
    public String idShort() {
        return idShort;
    }

    /** A reference the concept description must have in {@code isCaseOf}, or {@code null}. Do not modify it. */
    public Reference isCaseOf() {
        return isCaseOf;
    }

    /**
     * A reference that must be the {@code dataSpecification} of one of the concept description's
     * {@code embeddedDataSpecifications}, or {@code null}. Do not modify it.
     */
    public Reference dataSpecificationRef() {
        return dataSpecificationRef;
    }

    /** A copy with this idShort ({@code null}: no filter). */
    public ConceptDescriptionFilter withIdShort(String idShort) {
        return new ConceptDescriptionFilter(idShort, isCaseOf, dataSpecificationRef);
    }

    /** A copy with this isCaseOf reference ({@code null}: no filter). */
    public ConceptDescriptionFilter withIsCaseOf(Reference isCaseOf) {
        return new ConceptDescriptionFilter(idShort, isCaseOf, dataSpecificationRef);
    }

    /** A copy with this data specification reference ({@code null}: no filter). */
    public ConceptDescriptionFilter withDataSpecificationRef(Reference dataSpecificationRef) {
        return new ConceptDescriptionFilter(idShort, isCaseOf, dataSpecificationRef);
    }

    /** Whether no filter is set. */
    public boolean isEmpty() {
        return idShort == null && isCaseOf == null && dataSpecificationRef == null;
    }

    /** Whether a concept description passes all set filters. */
    public boolean matches(ConceptDescription conceptDescription) {
        Objects.requireNonNull(conceptDescription, "conceptDescription");
        if (idShort != null && !idShort.equals(conceptDescription.getIdShort())) {
            return false;
        }
        if (isCaseOf != null && (conceptDescription.getIsCaseOf() == null
                || conceptDescription.getIsCaseOf().stream().noneMatch(r -> sameReference(r, isCaseOf)))) {
            return false;
        }
        return dataSpecificationRef == null || (conceptDescription.getEmbeddedDataSpecifications() != null
                && conceptDescription.getEmbeddedDataSpecifications().stream()
                .filter(Objects::nonNull)
                .anyMatch(e -> sameReference(e.getDataSpecification(), dataSpecificationRef)));
    }

    /** Same type and the same keys (type and value) in the same order. */
    static boolean sameReference(Reference a, Reference b) {
        if (a == null || b == null || a.getType() != b.getType()) {
            return false;
        }
        return keys(a).equals(keys(b));
    }

    private static List<String> keys(Reference reference) {
        if (reference.getKeys() == null) {
            return List.of();
        }
        return reference.getKeys().stream().map(ConceptDescriptionFilter::key).toList();
    }

    private static String key(Key key) {
        return key == null ? "null" : key.getType() + "\u0000" + key.getValue();
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof ConceptDescriptionFilter other && Objects.equals(idShort, other.idShort)
                && equalReferences(isCaseOf, other.isCaseOf)
                && equalReferences(dataSpecificationRef, other.dataSpecificationRef);
    }

    private static boolean equalReferences(Reference a, Reference b) {
        return a == null ? b == null : sameReference(a, b);
    }

    @Override
    public int hashCode() {
        return Objects.hash(idShort, isCaseOf == null ? null : keys(isCaseOf),
                dataSpecificationRef == null ? null : keys(dataSpecificationRef));
    }

    @Override
    public String toString() {
        return "ConceptDescriptionFilter[idShort=" + idShort + ", isCaseOf=" + describe(isCaseOf)
                + ", dataSpecificationRef=" + describe(dataSpecificationRef) + "]";
    }

    /** The key values, e.g. {@code [0173-1#02-AAA123#001]}. */
    private static String describe(Reference reference) {
        return reference == null || reference.getKeys() == null ? null
                : reference.getKeys().stream().map(k -> k == null ? null : k.getValue()).toList().toString();
    }

    /** Builder of {@link ConceptDescriptionFilter}. */
    public static final class Builder {

        private String idShort;
        private Reference isCaseOf;
        private Reference dataSpecificationRef;

        private Builder() {
        }

        public Builder idShort(String idShort) {
            this.idShort = idShort;
            return this;
        }

        public Builder isCaseOf(Reference isCaseOf) {
            this.isCaseOf = isCaseOf;
            return this;
        }

        public Builder dataSpecificationRef(Reference dataSpecificationRef) {
            this.dataSpecificationRef = dataSpecificationRef;
            return this;
        }

        public ConceptDescriptionFilter build() {
            return new ConceptDescriptionFilter(idShort, isCaseOf, dataSpecificationRef);
        }
    }
}
