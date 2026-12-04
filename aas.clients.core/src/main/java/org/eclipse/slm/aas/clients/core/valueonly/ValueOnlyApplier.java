package org.eclipse.slm.aas.clients.core.valueonly;

import com.fasterxml.jackson.core.JsonProcessingException;
import org.eclipse.digitaltwin.aas4j.v3.model.AnnotatedRelationshipElement;
import org.eclipse.digitaltwin.aas4j.v3.model.BasicEventElement;
import org.eclipse.digitaltwin.aas4j.v3.model.Blob;
import org.eclipse.digitaltwin.aas4j.v3.model.Entity;
import org.eclipse.digitaltwin.aas4j.v3.model.EntityType;
import org.eclipse.digitaltwin.aas4j.v3.model.File;
import org.eclipse.digitaltwin.aas4j.v3.model.LangStringTextType;
import org.eclipse.digitaltwin.aas4j.v3.model.MultiLanguageProperty;
import org.eclipse.digitaltwin.aas4j.v3.model.Property;
import org.eclipse.digitaltwin.aas4j.v3.model.Range;
import org.eclipse.digitaltwin.aas4j.v3.model.Reference;
import org.eclipse.digitaltwin.aas4j.v3.model.ReferenceElement;
import org.eclipse.digitaltwin.aas4j.v3.model.RelationshipElement;
import org.eclipse.digitaltwin.aas4j.v3.model.SpecificAssetId;
import org.eclipse.digitaltwin.aas4j.v3.model.SubmodelElement;
import org.eclipse.digitaltwin.aas4j.v3.model.SubmodelElementCollection;
import org.eclipse.digitaltwin.aas4j.v3.model.SubmodelElementList;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultLangStringTextType;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultSpecificAssetId;
import org.eclipse.slm.aas.clients.core.http.AasJson;

import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Set;

/**
 * Writes the values of a ValueOnly tree into aas4j elements <b>in place</b>. {@link ValueOnlyMapper} only
 * hands it deep copies. Members missing from the tree leave the element unchanged; JSON {@code null} clears a
 * value.
 */
final class ValueOnlyApplier {

    private static final Set<String> NORMAL_SPECIFIC_ASSET_ID_KEYS =
            Set.of("name", "value", "externalSubjectId", "semanticId", "supplementalSemanticIds");

    /** Applies an object keyed by idShort to {@code elements}. */
    void elements(List<? extends SubmodelElement> elements, ValueNode node, IdShortPath path) {
        var object = object(node, path, "an object keyed by idShort");
        for (var member : object.members().entrySet()) {
            var childPath = path.key(member.getKey());
            var child = elements == null ? null : elements.stream()
                    .filter(e -> e != null && member.getKey().equals(e.getIdShort()))
                    .findFirst().orElse(null);
            if (child == null) {
                throw new ValueOnlyMappingException(childPath.toString(),
                        "no submodel element with idShort '" + member.getKey() + "' in the reference");
            }
            apply(child, member.getValue(), childPath);
        }
    }

    void apply(SubmodelElement element, ValueNode node, IdShortPath path) {
        if (!ValueOnlySerializer.hasValueOnlyForm(element)) {
            throw new ValueOnlyMappingException(path.toString(),
                    "a " + ValueOnlySerializer.typeName(element) + " has no ValueOnly form");
        }
        switch (element) {
            case Property property -> property.setValue(
                    XsdValues.fromJson(node, property.getValueType(), path, "Property value"));
            case MultiLanguageProperty mlp -> mlp.setValue(multiLanguage(node, path));
            case Range range -> range(range, node, path);
            case File file -> {
                var object = nullableObject(node, path, "an object with contentType and value");
                if (object == null) {
                    file.setValue(null);
                    return;
                }
                checkKeys(object, path, Set.of("contentType", "value"));
                if (object.has("contentType")) {
                    file.setContentType(text(object.get("contentType"), path, "contentType"));
                }
                if (object.has("value")) {
                    file.setValue(text(object.get("value"), path, "value"));
                }
            }
            case Blob blob -> {
                var object = nullableObject(node, path, "an object with contentType and value");
                if (object == null) {
                    blob.setValue(null);
                    return;
                }
                checkKeys(object, path, Set.of("contentType", "value"));
                if (object.has("contentType")) {
                    blob.setContentType(text(object.get("contentType"), path, "contentType"));
                }
                if (object.has("value")) {
                    blob.setValue(base64(object.get("value"), path));
                }
            }
            case ReferenceElement reference -> reference.setValue(
                    node.isNull() ? null : reference(node, path, "the value"));
            case AnnotatedRelationshipElement annotated -> {
                var object = object(node, path, "an object with first, second and annotations");
                checkKeys(object, path, Set.of("first", "second", "annotations", "annotation"));
                firstAndSecond(annotated, object, path);
                if (object.has("annotations") && object.has("annotation")) {
                    throw new ValueOnlyMappingException(path.toString(),
                            "both 'annotations' and 'annotation' are present");
                }
                // "annotation" is the pre-V3.0.2 key that BaSyx milestone-15 still sends
                var annotations = object.has("annotations") ? object.get("annotations")
                        : object.find("annotation").orElse(null);
                if (annotations != null) {
                    elements(annotated.getAnnotations(), mergedObject(annotations, path, "annotations"), path);
                }
            }
            case RelationshipElement relationship -> {
                var object = object(node, path, "an object with first and second");
                checkKeys(object, path, Set.of("first", "second"));
                firstAndSecond(relationship, object, path);
            }
            case Entity entity -> entity(entity, node, path);
            case BasicEventElement event -> {
                var object = object(node, path, "an object with observed");
                checkKeys(object, path, Set.of("observed"));
                if (object.has("observed")) {
                    event.setObserved(nullableReference(object.get("observed"), path, "observed"));
                }
            }
            case SubmodelElementCollection collection -> elements(collection.getValue(), node, path);
            case SubmodelElementList list -> list(list, node, path);
            default -> throw new ValueOnlyMappingException(path.toString(),
                    "unsupported submodel element type " + element.getClass().getName());
        }
    }

    private void list(SubmodelElementList list, ValueNode node, IdShortPath path) {
        if (!(node instanceof ValueNode.ListValue items)) {
            throw expected(path, "a list", node);
        }
        var existing = list.getValue() == null ? 0 : list.getValue().size();
        if (items.items().size() > existing) {
            throw new ValueOnlyMappingException(path.index(existing).toString(),
                    "the reference list has only " + existing + " element(s); ValueOnly cannot add elements");
        }
        for (var i = 0; i < items.items().size(); i++) {
            apply(list.getValue().get(i), items.items().get(i), path.index(i));
        }
    }

    private static List<LangStringTextType> multiLanguage(ValueNode node, IdShortPath path) {
        var texts = new ArrayList<LangStringTextType>();
        if (node.isNull()) {
            return texts;
        }
        // Part 1: a list of one-member objects; V3.0 OpenAPI also allows one object with all languages
        var parts = node instanceof ValueNode.ObjectValue object ? List.<ValueNode>of(object)
                : node instanceof ValueNode.ListValue list ? list.items() : null;
        if (parts == null) {
            throw expected(path, "a list of {\"<language>\": \"<text>\"} objects", node);
        }
        for (var part : parts) {
            if (!(part instanceof ValueNode.ObjectValue languages)) {
                throw expected(path, "a {\"<language>\": \"<text>\"} object", part);
            }
            for (var entry : languages.members().entrySet()) {
                texts.add(new DefaultLangStringTextType.Builder()
                        .language(entry.getKey())
                        .text(text(entry.getValue(), path, "text of language '" + entry.getKey() + "'"))
                        .build());
            }
        }
        return texts;
    }

    private static void range(Range range, ValueNode node, IdShortPath path) {
        var object = nullableObject(node, path, "an object with min and max");
        if (object == null) {
            range.setMin(null);
            range.setMax(null);
            return;
        }
        checkKeys(object, path, Set.of("min", "max"));
        if (object.has("min")) {
            range.setMin(XsdValues.fromJson(object.get("min"), range.getValueType(), path, "Range min"));
        }
        if (object.has("max")) {
            range.setMax(XsdValues.fromJson(object.get("max"), range.getValueType(), path, "Range max"));
        }
    }

    private static void firstAndSecond(RelationshipElement relationship, ValueNode.ObjectValue object,
                                       IdShortPath path) {
        if (object.has("first")) {
            relationship.setFirst(nullableReference(object.get("first"), path, "first"));
        }
        if (object.has("second")) {
            relationship.setSecond(nullableReference(object.get("second"), path, "second"));
        }
    }

    private void entity(Entity entity, ValueNode node, IdShortPath path) {
        var object = object(node, path, "an object with statements, entityType, globalAssetId and specificAssetIds");
        checkKeys(object, path, Set.of("statements", "entityType", "globalAssetId", "specificAssetIds"));
        if (object.has("statements")) {
            elements(entity.getStatements(), mergedObject(object.get("statements"), path, "statements"), path);
        }
        if (object.has("entityType")) {
            var text = text(object.get("entityType"), path, "entityType");
            entity.setEntityType(text == null ? null : entityType(text, path));
        }
        if (object.has("globalAssetId")) {
            entity.setGlobalAssetId(text(object.get("globalAssetId"), path, "globalAssetId"));
        }
        if (object.has("specificAssetIds")) {
            var ids = new ArrayList<SpecificAssetId>();
            var value = object.get("specificAssetIds");
            if (!value.isNull()) {
                if (!(value instanceof ValueNode.ListValue list)) {
                    throw expected(path, "specificAssetIds as a list", value);
                }
                for (var item : list.items()) {
                    ids.add(specificAssetId(item, path));
                }
            }
            entity.setSpecificAssetIds(ids);
        }
    }

    private static EntityType entityType(String text, IdShortPath path) {
        try {
            return AasJson.mapper().convertValue(text, EntityType.class);
        } catch (IllegalArgumentException e) {
            throw new ValueOnlyMappingException(path.toString(), "unknown entityType '" + text + "'", e);
        }
    }

    /**
     * Accepts both {@code {"name":"serial","value":"sn-1"}} (format "Normal", IDTA-01001 text) and
     * {@code {"serial":"sn-1"}} (the OpenAPI description and BaSyx), the latter optionally with
     * {@code externalSubjectId}.
     */
    private static SpecificAssetId specificAssetId(ValueNode node, IdShortPath path) {
        if (!(node instanceof ValueNode.ObjectValue object)) {
            throw expected(path, "a specific asset id object", node);
        }
        var keys = object.members().keySet();
        if (keys.contains("name") && keys.contains("value") && NORMAL_SPECIFIC_ASSET_ID_KEYS.containsAll(keys)) {
            try {
                return AasJson.mapper().readValue(object.toJson(), SpecificAssetId.class);
            } catch (JsonProcessingException e) {
                throw new ValueOnlyMappingException(path.toString(),
                        "invalid specific asset id " + object.toJson(), e);
            }
        }
        var names = keys.stream().filter(k -> !k.equals("externalSubjectId")).toList();
        if (names.size() != 1) {
            throw new ValueOnlyMappingException(path.toString(), "a specific asset id needs exactly one"
                    + " {\"<name>\": \"<value>\"} member, found " + object.toJson());
        }
        var name = names.get(0);
        var builder = new DefaultSpecificAssetId.Builder()
                .name(name)
                .value(text(object.get(name), path, "specific asset id '" + name + "'"));
        if (object.has("externalSubjectId")) {
            builder.externalSubjectId(nullableReference(object.get("externalSubjectId"), path, "externalSubjectId"));
        }
        return builder.build();
    }

    /**
     * {@code statements} and {@code annotations} are one object since V3.1 and a list of one-member objects in
     * V3.0 (and in BaSyx milestone-15); both are accepted and merged into one object.
     */
    private static ValueNode.ObjectValue mergedObject(ValueNode node, IdShortPath path, String what) {
        if (node instanceof ValueNode.ObjectValue object) {
            return object;
        }
        if (!(node instanceof ValueNode.ListValue list)) {
            throw expected(path, what + " as an object or a list of objects", node);
        }
        var merged = new LinkedHashMap<String, ValueNode>();
        for (var item : list.items()) {
            if (!(item instanceof ValueNode.ObjectValue object)) {
                throw expected(path, what + " as a list of objects", item);
            }
            for (var member : object.members().entrySet()) {
                if (merged.put(member.getKey(), member.getValue()) != null) {
                    throw new ValueOnlyMappingException(path.key(member.getKey()).toString(),
                            "duplicate idShort '" + member.getKey() + "' in " + what);
                }
            }
        }
        return new ValueNode.ObjectValue(merged);
    }

    private static Reference nullableReference(ValueNode node, IdShortPath path, String what) {
        return node.isNull() ? null : reference(node, path, what);
    }

    /** A Reference in format "Normal": an object with {@code type} and {@code keys}. */
    private static Reference reference(ValueNode node, IdShortPath path, String what) {
        if (!(node instanceof ValueNode.ObjectValue object)
                || !(object.members().get("type") instanceof ValueNode.TextValue)
                || !(object.members().get("keys") instanceof ValueNode.ListValue)) {
            throw expected(path, what + " as a Reference with type and keys", node);
        }
        try {
            return AasJson.mapper().readValue(object.toJson(), Reference.class);
        } catch (JsonProcessingException e) {
            throw new ValueOnlyMappingException(path.toString(), what + " is not a valid Reference: "
                    + e.getOriginalMessage(), e);
        }
    }

    private static byte[] base64(ValueNode node, IdShortPath path) {
        var text = text(node, path, "value");
        if (text == null) {
            return null;
        }
        try {
            return Base64.getDecoder().decode(text);
        } catch (IllegalArgumentException e) {
            throw new ValueOnlyMappingException(path.toString(), "Blob value is not valid Base64", e);
        }
    }

    private static String text(ValueNode node, IdShortPath path, String what) {
        return switch (node) {
            case ValueNode.TextValue text -> text.value();
            case ValueNode.NullValue ignored -> null;
            default -> throw expected(path, what + " as a string", node);
        };
    }

    private static ValueNode.ObjectValue object(ValueNode node, IdShortPath path, String expected) {
        if (node instanceof ValueNode.ObjectValue object) {
            return object;
        }
        throw expected(path, expected, node);
    }

    private static ValueNode.ObjectValue nullableObject(ValueNode node, IdShortPath path, String expected) {
        return node.isNull() ? null : object(node, path, expected);
    }

    private static void checkKeys(ValueNode.ObjectValue object, IdShortPath path, Set<String> allowed) {
        for (var key : object.members().keySet()) {
            if (!allowed.contains(key)) {
                throw new ValueOnlyMappingException(path.toString(), "unexpected member '" + key
                        + "' (allowed: " + allowed.stream().sorted().toList() + ")");
            }
        }
    }

    private static ValueOnlyMappingException expected(IdShortPath path, String expected, ValueNode found) {
        var json = found.toJson();
        return new ValueOnlyMappingException(path.toString(), "expected " + expected + ", found "
                + (json.length() <= 80 ? json : json.substring(0, 77) + "..."));
    }
}
