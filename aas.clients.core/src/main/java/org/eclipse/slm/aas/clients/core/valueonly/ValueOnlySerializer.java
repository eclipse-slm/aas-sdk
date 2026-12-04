package org.eclipse.slm.aas.clients.core.valueonly;

import com.fasterxml.jackson.core.JsonProcessingException;
import org.eclipse.digitaltwin.aas4j.v3.model.AnnotatedRelationshipElement;
import org.eclipse.digitaltwin.aas4j.v3.model.BasicEventElement;
import org.eclipse.digitaltwin.aas4j.v3.model.Blob;
import org.eclipse.digitaltwin.aas4j.v3.model.Capability;
import org.eclipse.digitaltwin.aas4j.v3.model.DataTypeDefXsd;
import org.eclipse.digitaltwin.aas4j.v3.model.Entity;
import org.eclipse.digitaltwin.aas4j.v3.model.File;
import org.eclipse.digitaltwin.aas4j.v3.model.MultiLanguageProperty;
import org.eclipse.digitaltwin.aas4j.v3.model.Operation;
import org.eclipse.digitaltwin.aas4j.v3.model.Property;
import org.eclipse.digitaltwin.aas4j.v3.model.Range;
import org.eclipse.digitaltwin.aas4j.v3.model.Reference;
import org.eclipse.digitaltwin.aas4j.v3.model.ReferenceElement;
import org.eclipse.digitaltwin.aas4j.v3.model.RelationshipElement;
import org.eclipse.digitaltwin.aas4j.v3.model.SpecificAssetId;
import org.eclipse.digitaltwin.aas4j.v3.model.SubmodelElement;
import org.eclipse.digitaltwin.aas4j.v3.model.SubmodelElementCollection;
import org.eclipse.digitaltwin.aas4j.v3.model.SubmodelElementList;
import org.eclipse.slm.aas.clients.core.http.AasJson;
import org.eclipse.slm.aas.clients.core.version.ApiVersion;

import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** aas4j elements to ValueOnly trees. Stateless apart from its options; see {@link ValueOnlyMapper}. */
final class ValueOnlySerializer {

    private final ApiVersion version;
    private final boolean propertyValuesAsStrings;
    private final boolean legacyAnnotationKey;

    ValueOnlySerializer(ApiVersion version, boolean propertyValuesAsStrings, boolean legacyAnnotationKey) {
        this.version = version;
        this.propertyValuesAsStrings = propertyValuesAsStrings;
        this.legacyAnnotationKey = legacyAnnotationKey;
    }

    /** Operations, Capabilities and lists of them have no ValueOnly form. */
    static boolean hasValueOnlyForm(SubmodelElement element) {
        if (element instanceof Operation || element instanceof Capability) {
            return false;
        }
        if (element instanceof SubmodelElementList list) {
            return list.getValue() == null || list.getValue().stream().allMatch(ValueOnlySerializer::hasValueOnlyForm);
        }
        return true;
    }

    /** Elements keyed by idShort; elements without a ValueOnly form or without a value are left out. */
    ValueNode.ObjectValue elements(List<? extends SubmodelElement> elements, IdShortPath parent) {
        var members = new LinkedHashMap<String, ValueNode>();
        if (elements == null) {
            return new ValueNode.ObjectValue(members);
        }
        for (var element : elements) {
            if (element == null || !hasValueOnlyForm(element)) {
                continue;
            }
            var idShort = element.getIdShort();
            if (idShort == null || idShort.isEmpty()) {
                throw new ValueOnlyMappingException(parent.toString(), withArticle(typeName(element))
                        + " without idShort cannot be written as a member of a ValueOnly object");
            }
            var path = parent.key(idShort);
            if (members.containsKey(idShort)) {
                throw new ValueOnlyMappingException(path.toString(), "duplicate idShort '" + idShort + "'");
            }
            var value = value(element, path);
            if (!isOmittedInObject(element, value)) {
                members.put(idShort, value);
            }
        }
        return new ValueNode.ObjectValue(members);
    }

    /**
     * Value of one element. Never omits anything: a Property without value gives {@code null}, an empty
     * MultiLanguageProperty {@code []}, a Range without min and max {@code {}}.
     *
     * @throws ValueOnlyMappingException for Operations, Capabilities and invalid values
     */
    ValueNode value(SubmodelElement element, IdShortPath path) {
        return value(element, path, null);
    }

    /**
     * Value of one element; {@code listValueType} is the {@code valueTypeListElement} of the enclosing list,
     * used for Property and Range items without their own {@code valueType}.
     */
    private ValueNode value(SubmodelElement element, IdShortPath path, DataTypeDefXsd listValueType) {
        return switch (element) {
            case Property property -> propertyValuesAsStrings
                    ? (property.getValue() == null ? ValueNode.nullValue() : ValueNode.text(property.getValue()))
                    : XsdValues.toJson(property.getValue(), valueType(property.getValueType(), listValueType),
                            path, "Property value");
            case MultiLanguageProperty mlp -> multiLanguage(mlp, path);
            case Range range -> range(range, valueType(range.getValueType(), listValueType), path);
            case File file -> contentObject(file.getContentType(),
                    file.getValue() == null || file.getValue().isEmpty() ? null : file.getValue());
            case Blob blob -> contentObject(blob.getContentType(),
                    blob.getValue() == null || blob.getValue().length == 0
                            ? null : Base64.getEncoder().encodeToString(blob.getValue()));
            case ReferenceElement reference -> reference.getValue() == null
                    ? ValueNode.nullValue() : reference(reference.getValue());
            case AnnotatedRelationshipElement annotated -> annotated(annotated, path);
            case RelationshipElement relationship -> relationship(relationship);
            case Entity entity -> entity(entity, path);
            case BasicEventElement event -> {
                var members = new LinkedHashMap<String, ValueNode>();
                if (event.getObserved() != null) {
                    members.put("observed", reference(event.getObserved()));
                }
                yield new ValueNode.ObjectValue(members);
            }
            case SubmodelElementCollection collection -> elements(collection.getValue(), path);
            case SubmodelElementList list -> list(list, path);
            case Operation ignored -> throw noValueOnlyForm(element, path);
            case Capability ignored -> throw noValueOnlyForm(element, path);
            default -> throw new ValueOnlyMappingException(path.toString(),
                    "unsupported submodel element type " + element.getClass().getName());
        };
    }

    /** Inside objects, empty values are left out; collections and lists are always written. */
    private static boolean isOmittedInObject(SubmodelElement element, ValueNode value) {
        if (element instanceof SubmodelElementCollection || element instanceof SubmodelElementList) {
            return false;
        }
        return value.isNull() || ((value.isObject() || value.isList()) && value.size() == 0);
    }

    private ValueNode list(SubmodelElementList list, IdShortPath path) {
        if (!hasValueOnlyForm(list)) {
            throw noValueOnlyForm(list, path);
        }
        var items = new ArrayList<ValueNode>();
        if (list.getValue() != null) {
            for (var i = 0; i < list.getValue().size(); i++) {
                var item = list.getValue().get(i);
                items.add(item == null ? ValueNode.nullValue()
                        : value(item, path.index(i), list.getValueTypeListElement()));
            }
        }
        return new ValueNode.ListValue(items);
    }

    private static ValueNode multiLanguage(MultiLanguageProperty mlp, IdShortPath path) {
        var items = new ArrayList<ValueNode>();
        if (mlp.getValue() != null) {
            for (var text : mlp.getValue()) {
                if (text.getLanguage() == null || text.getText() == null) {
                    throw new ValueOnlyMappingException(path.toString(),
                            "MultiLanguageProperty text without language or text");
                }
                items.add(new ValueNode.ObjectValue(Map.of(text.getLanguage(), ValueNode.text(text.getText()))));
            }
        }
        return new ValueNode.ListValue(items);
    }

    /** The element's own {@code valueType}, or else the {@code valueTypeListElement} of its list. */
    static DataTypeDefXsd valueType(DataTypeDefXsd own, DataTypeDefXsd listValueType) {
        return own != null ? own : listValueType;
    }

    private static ValueNode range(Range range, DataTypeDefXsd valueType, IdShortPath path) {
        var members = new LinkedHashMap<String, ValueNode>();
        if (range.getMin() != null) {
            members.put("min", XsdValues.toJson(range.getMin(), valueType, path, "Range min"));
        }
        if (range.getMax() != null) {
            members.put("max", XsdValues.toJson(range.getMax(), valueType, path, "Range max"));
        }
        return new ValueNode.ObjectValue(members);
    }

    private static ValueNode contentObject(String contentType, String value) {
        var members = new LinkedHashMap<String, ValueNode>();
        if (contentType != null) {
            members.put("contentType", ValueNode.text(contentType));
        }
        if (value != null) {
            members.put("value", ValueNode.text(value));
        }
        return new ValueNode.ObjectValue(members);
    }

    private static LinkedHashMap<String, ValueNode> firstAndSecond(RelationshipElement relationship) {
        var members = new LinkedHashMap<String, ValueNode>();
        if (relationship.getFirst() != null) {
            members.put("first", reference(relationship.getFirst()));
        }
        if (relationship.getSecond() != null) {
            members.put("second", reference(relationship.getSecond()));
        }
        return members;
    }

    private static ValueNode relationship(RelationshipElement relationship) {
        return new ValueNode.ObjectValue(firstAndSecond(relationship));
    }

    /** {@code annotations}, or the pre-V3.0.2 key {@code annotation} if requested; the shape follows the version. */
    private ValueNode annotated(AnnotatedRelationshipElement annotated, IdShortPath path) {
        var members = firstAndSecond(annotated);
        var annotations = elements(annotated.getAnnotations(), path);
        if (annotations.size() > 0) {
            members.put(legacyAnnotationKey ? "annotation" : "annotations", versionedObject(annotations));
        }
        return new ValueNode.ObjectValue(members);
    }

    private ValueNode entity(Entity entity, IdShortPath path) {
        var members = new LinkedHashMap<String, ValueNode>();
        var statements = elements(entity.getStatements(), path);
        if (statements.size() > 0) {
            members.put("statements", versionedObject(statements));
        }
        if (entity.getEntityType() != null) {
            members.put("entityType", ValueNode.text(AasJson.mapper().convertValue(entity.getEntityType(), String.class)));
        }
        if (entity.getGlobalAssetId() != null) {
            members.put("globalAssetId", ValueNode.text(entity.getGlobalAssetId()));
        }
        if (entity.getSpecificAssetIds() != null && !entity.getSpecificAssetIds().isEmpty()) {
            var ids = new ArrayList<ValueNode>();
            for (var id : entity.getSpecificAssetIds()) {
                ids.add(specificAssetId(id, path));
            }
            members.put("specificAssetIds", new ValueNode.ListValue(ids));
        }
        return new ValueNode.ObjectValue(members);
    }

    /**
     * V3.0 writes {@code statements} and {@code annotations} as a list of one-member objects
     * ({@code [{"a":1},{"b":2}]}); V3.1 and later as one object ({@code {"a":1,"b":2}}).
     */
    private ValueNode versionedObject(ValueNode.ObjectValue object) {
        if (version.isAtLeast(ApiVersion.V3_1)) {
            return object;
        }
        var items = new ArrayList<ValueNode>();
        object.members().forEach((key, value) -> items.add(new ValueNode.ObjectValue(Map.of(key, value))));
        return new ValueNode.ListValue(items);
    }

    /**
     * {@code {"<name>": "<value>"}} plus {@code externalSubjectId} when set (the form BaSyx uses). An id without
     * name or value, or named {@code externalSubjectId} (it would collide with that member), has no such form.
     */
    private static ValueNode specificAssetId(SpecificAssetId id, IdShortPath path) {
        if (id == null || id.getName() == null || id.getValue() == null) {
            throw new ValueOnlyMappingException(path.toString(),
                    "specific asset id without name or value cannot be written as ValueOnly");
        }
        if (id.getName().equals("externalSubjectId")) {
            throw new ValueOnlyMappingException(path.toString(), "specific asset id named 'externalSubjectId'"
                    + " cannot be written as ValueOnly (it collides with the externalSubjectId member)");
        }
        var members = new LinkedHashMap<String, ValueNode>();
        members.put(id.getName(), ValueNode.text(id.getValue()));
        if (id.getExternalSubjectId() != null) {
            members.put("externalSubjectId", reference(id.getExternalSubjectId()));
        }
        return new ValueNode.ObjectValue(members);
    }

    /** A Reference in format "Normal", exactly as the aas4j JSON serializer writes it. */
    static ValueNode reference(Reference reference) {
        try {
            return ValueJson.parse(AasJson.mapper().writeValueAsString(reference));
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Cannot serialize reference: " + e.getOriginalMessage(), e);
        }
    }

    private static ValueOnlyMappingException noValueOnlyForm(SubmodelElement element, IdShortPath path) {
        return new ValueOnlyMappingException(path.toString(), withArticle(typeName(element)) + " has no ValueOnly form");
    }

    /** {@code "an Operation"}, {@code "a Property"}: the indefinite article chosen by the first letter. */
    static String withArticle(String noun) {
        return ("AEIOUaeiou".indexOf(noun.charAt(0)) >= 0 ? "an " : "a ") + noun;
    }

    static String typeName(SubmodelElement element) {
        for (var type : List.of(AnnotatedRelationshipElement.class, BasicEventElement.class, Blob.class,
                Capability.class, Entity.class, File.class, MultiLanguageProperty.class, Operation.class,
                Property.class, Range.class, ReferenceElement.class, RelationshipElement.class,
                SubmodelElementCollection.class, SubmodelElementList.class)) {
            if (type.isInstance(element)) {
                return type.getSimpleName();
            }
        }
        return element.getClass().getSimpleName();
    }
}
