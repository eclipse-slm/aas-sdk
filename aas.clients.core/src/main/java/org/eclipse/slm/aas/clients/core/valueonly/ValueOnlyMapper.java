package org.eclipse.slm.aas.clients.core.valueonly;

import org.eclipse.digitaltwin.aas4j.v3.model.Submodel;
import org.eclipse.digitaltwin.aas4j.v3.model.SubmodelElement;
import org.eclipse.slm.aas.clients.core.version.ApiVersion;

import java.util.List;
import java.util.Objects;

/**
 * Converts between aas4j submodels/elements and ValueOnly payloads (IDTA-01001 "Format Value").
 *
 * <p><b>Writing</b> ({@code toValueOnly}): Property and Range values get the JSON type of their
 * {@code valueType} ({@code xs:int} → number, {@code xs:boolean} → boolean, {@code xs:dateTime} → string).
 * Operations and Capabilities are left out, as are elements without a value inside objects. Inside lists
 * every item is written ({@code null} for a Property without value) so that indices stay stable.
 *
 * <p><b>Versions:</b> V3.0 writes Entity {@code statements} and AnnotatedRelationshipElement
 * {@code annotations} as lists of one-member objects, V3.1 and later as one object.
 * {@link #withLegacyAnnotationKey(boolean)} writes the key {@code annotation} instead.
 *
 * <p>Instances are immutable and thread-safe.
 */
public final class ValueOnlyMapper {

    private final ApiVersion apiVersion;
    private final boolean propertyValuesAsStrings;
    private final boolean legacyAnnotationKey;
    private final ValueOnlySerializer serializer;

    private ValueOnlyMapper(ApiVersion apiVersion, boolean propertyValuesAsStrings, boolean legacyAnnotationKey) {
        this.apiVersion = Objects.requireNonNull(apiVersion, "apiVersion");
        this.propertyValuesAsStrings = propertyValuesAsStrings;
        this.legacyAnnotationKey = legacyAnnotationKey;
        this.serializer = new ValueOnlySerializer(apiVersion, propertyValuesAsStrings, legacyAnnotationKey);
    }

    /** Mapper for {@link ApiVersion#latest()} with typed property values and the key {@code annotations}. */
    public static ValueOnlyMapper create() {
        return forVersion(ApiVersion.latest());
    }

    /**
     * Mapper that writes the ValueOnly form of {@code apiVersion}, with typed property values and the key
     * {@code annotations}.
     */
    public static ValueOnlyMapper forVersion(ApiVersion apiVersion) {
        return new ValueOnlyMapper(apiVersion, false, false);
    }

    /**
     * Copy of this mapper that writes Property values as JSON strings ({@code "5000"} instead of
     * {@code 5000}). The spec requires typed values; use this only for servers that reject them, such as
     * BaSyx 2.0.0-milestone-15, whose {@code PATCH …/$value} answers 500 to a JSON number or boolean.
     */
    public ValueOnlyMapper withPropertyValuesAsStrings(boolean propertyValuesAsStrings) {
        return new ValueOnlyMapper(apiVersion, propertyValuesAsStrings, legacyAnnotationKey);
    }

    /**
     * Copy of this mapper that writes the annotations of an AnnotatedRelationshipElement under the key
     * {@code annotation} (before V3.0.2) instead of {@code annotations}; their shape still follows the API
     * version. The spec requires {@code annotations}; use this only for servers that need the old key, such as
     * BaSyx 2.0.0-milestone-15, whose {@code PATCH …/$value} answers 500 to {@code annotations}. Reading
     * accepts both keys whatever this option says.
     */
    public ValueOnlyMapper withLegacyAnnotationKey(boolean legacyAnnotationKey) {
        return new ValueOnlyMapper(apiVersion, propertyValuesAsStrings, legacyAnnotationKey);
    }

    public ApiVersion apiVersion() {
        return apiVersion;
    }

    public boolean propertyValuesAsStrings() {
        return propertyValuesAsStrings;
    }

    public boolean legacyAnnotationKey() {
        return legacyAnnotationKey;
    }

    /**
     * ValueOnly of a submodel: an object keyed by the idShorts of its elements (body of
     * {@code GET/PATCH /submodels/{id}/$value}).
     *
     * @throws ValueOnlyMappingException if an element cannot be written (see class description)
     */
    public ValueOnly toValueOnly(Submodel submodel) {
        Objects.requireNonNull(submodel, "submodel");
        return ValueOnly.of(serializer.elements(submodel.getSubmodelElements(), IdShortPath.root()));
    }

    /**
     * ValueOnly of one element: its bare value without idShort, e.g. {@code 5000} for a Property (body of
     * {@code GET/PATCH …/submodel-elements/{idShortPath}/$value}). A Property without value gives
     * {@code null}.
     *
     * @throws ValueOnlyMappingException for Operations, Capabilities and invalid values
     */
    public ValueOnly toValueOnly(SubmodelElement element) {
        Objects.requireNonNull(element, "element");
        return ValueOnly.of(serializer.value(element, IdShortPath.root()));
    }

    /**
     * ValueOnly of several elements as one object keyed by idShort, as used for operation arguments
     * ({@code inputArguments} of {@code …/invoke/$value}).
     *
     * @throws ValueOnlyMappingException if an element cannot be written (see class description)
     */
    public ValueOnly toValueOnly(List<? extends SubmodelElement> elements) {
        Objects.requireNonNull(elements, "elements");
        return ValueOnly.of(serializer.elements(elements, IdShortPath.root()));
    }
}
