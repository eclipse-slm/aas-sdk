package org.eclipse.slm.aas.clients.core.valueonly;

import com.fasterxml.jackson.core.JsonProcessingException;
import org.eclipse.digitaltwin.aas4j.v3.model.Submodel;
import org.eclipse.digitaltwin.aas4j.v3.model.SubmodelElement;
import org.eclipse.slm.aas.clients.core.http.AasJson;
import org.eclipse.slm.aas.clients.core.version.ApiVersion;

import java.util.ArrayList;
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
 * <p><b>Reading</b> ({@code applyValues}): the ValueOnly JSON alone is ambiguous, so values are merged onto a
 * <b>copy</b> of a reference model that has the full element structure (from a normal GET or a template;
 * {@code $metadata} is not enough for submodels, collections, lists, entities and annotated relationships,
 * because format "Metadata" leaves out their children). The reference is never modified. Elements missing from the payload keep their reference value;
 * JSON {@code null} clears a value. Unknown idShorts, JSON types that do not fit, invalid values and lists
 * longer than the reference throw {@link ValueOnlyMappingException} with the idShort path.
 *
 * <p><b>Versions:</b> V3.0 writes Entity {@code statements} and AnnotatedRelationshipElement
 * {@code annotations} as lists of one-member objects, V3.1 and later as one object.
 * {@link #withLegacyAnnotationKey(boolean)} writes the key {@code annotation} instead. Reading accepts both
 * forms on every version, plus BaSyx's legacy {@code annotation} key and Property values sent as strings.
 *
 * <p>Instances are immutable and thread-safe.
 */
public final class ValueOnlyMapper {

    private final ApiVersion apiVersion;
    private final boolean propertyValuesAsStrings;
    private final boolean legacyAnnotationKey;
    private final ValueOnlySerializer serializer;
    private final ValueOnlyApplier applier = new ValueOnlyApplier();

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

    /**
     * Copy of {@code reference} with the values of {@code values} (an object keyed by idShort).
     *
     * @throws ValueOnlyMappingException if the payload does not fit the reference
     */
    public Submodel applyValues(Submodel reference, ValueOnly values) {
        Objects.requireNonNull(reference, "reference");
        Objects.requireNonNull(values, "values");
        var copy = copy(reference, Submodel.class);
        if (copy.getSubmodelElements() == null) {
            copy.setSubmodelElements(new ArrayList<>());
        }
        applier.elements(copy.getSubmodelElements(), values.root(), IdShortPath.root());
        return copy;
    }

    /**
     * Copy of {@code reference} with the value of {@code values} (the bare value of this element). The copy is
     * an aas4j default implementation ({@code Default…}) of the same element type, so {@code T} should be an
     * aas4j interface type such as {@code Property} or {@code SubmodelElementCollection}: with a custom
     * implementation class as {@code T}, assigning the result throws {@link ClassCastException}.
     *
     * @throws ValueOnlyMappingException if the payload does not fit the reference
     */
    @SuppressWarnings("unchecked")
    public <T extends SubmodelElement> T applyValues(T reference, ValueOnly values) {
        Objects.requireNonNull(reference, "reference");
        Objects.requireNonNull(values, "values");
        var copy = copy(reference, SubmodelElement.class);
        applier.apply(copy, values.root(), IdShortPath.root());
        return (T) copy;
    }

    /**
     * Copies of {@code reference} with the values of {@code values} (an object keyed by idShort), e.g. the
     * {@code outputArguments} of an operation result.
     *
     * @throws ValueOnlyMappingException if the payload does not fit the reference
     */
    public List<SubmodelElement> applyValues(List<? extends SubmodelElement> reference, ValueOnly values) {
        Objects.requireNonNull(reference, "reference");
        Objects.requireNonNull(values, "values");
        var copies = new ArrayList<SubmodelElement>();
        for (var element : reference) {
            copies.add(copy(Objects.requireNonNull(element, "reference element"), SubmodelElement.class));
        }
        applier.elements(copies, values.root(), IdShortPath.root());
        return copies;
    }

    /** Deep copy through the aas4j JSON mapping, so the result shares nothing with the source. */
    private static <T> T copy(Object source, Class<T> type) {
        var mapper = AasJson.mapper();
        try {
            return mapper.treeToValue(mapper.valueToTree(source), type);
        } catch (JsonProcessingException | IllegalArgumentException e) {
            throw new IllegalArgumentException("Cannot copy the reference model: " + e.getMessage(), e);
        }
    }
}
