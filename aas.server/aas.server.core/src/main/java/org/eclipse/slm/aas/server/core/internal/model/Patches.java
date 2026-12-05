package org.eclipse.slm.aas.server.core.internal.model;

import com.fasterxml.jackson.databind.node.ObjectNode;
import org.eclipse.digitaltwin.aas4j.v3.model.Submodel;
import org.eclipse.digitaltwin.aas4j.v3.model.SubmodelElement;
import org.eclipse.slm.aas.server.core.error.BadRequestException;
import org.eclipse.slm.aas.server.core.internal.json.AasServerJson;

import java.util.Map;
import java.util.Set;

/**
 * The {@code PATCH} semantics of the server, computed on the AAS JSON of the current resource; the result is then
 * written with a {@code PUT} of the provider.
 *
 * <ul>
 *   <li>{@code PATCH} of a submodel or element: every attribute present in the body replaces the current one;
 *   attributes absent from the body are kept (lists such as {@code submodelElements} or {@code value} are replaced
 *   as a whole). The {@code modelType} must not change. The merge works on the raw JSON tree of the body, not on
 *   the AAS4J object read from it: that object carries defaults the client did not send ({@code kind: Instance},
 *   {@code orderRelevant: false}, a {@code null} {@code valueType} of a {@code Range}), which would overwrite the
 *   current values.</li>
 *   <li>{@code PATCH …/$metadata}: the body is the metadata representation; it replaces all metadata attributes,
 *   while the value attributes (those {@link Views#metadata} leaves out, e.g. {@code submodelElements},
 *   {@code value}, {@code statements}) are kept from the current resource.</li>
 *   <li>{@code PATCH …/$value} is done with the ValueOnly codec of {@code aas.core}, not here.</li>
 * </ul>
 *
 * <p><b>Internal:</b> used by the server core; not part of the public API and may change without notice.
 */
public final class Patches {

    /** The attributes of the value representation per {@code modelType}, as {@link Views#metadata} removes them. */
    private static final Map<String, Set<String>> VALUE_ATTRIBUTES = Map.ofEntries(
            Map.entry("Submodel", Set.of("submodelElements")),
            Map.entry("Property", Set.of("value", "valueId")),
            Map.entry("MultiLanguageProperty", Set.of("value", "valueId")),
            Map.entry("Range", Set.of("min", "max")),
            Map.entry("File", Set.of("value", "contentType")),
            Map.entry("Blob", Set.of("value", "contentType")),
            Map.entry("ReferenceElement", Set.of("value")),
            Map.entry("RelationshipElement", Set.of("first", "second")),
            Map.entry("AnnotatedRelationshipElement", Set.of("first", "second", "annotations")),
            Map.entry("Entity", Set.of("statements", "entityType", "globalAssetId", "specificAssetIds")),
            Map.entry("SubmodelElementCollection", Set.of("value")),
            Map.entry("SubmodelElementList", Set.of("value")),
            Map.entry("BasicEventElement", Set.of("observed")),
            Map.entry("Operation", Set.of("inputVariables", "outputVariables", "inoutputVariables")));

    private Patches() {
    }

    /**
     * {@code PATCH} of a submodel: the attributes of the body's raw JSON tree over the current ones.
     *
     * @param patch the JSON object of the request body, already validated as a {@code Submodel}
     */
    public static Submodel merge(Submodel current, ObjectNode patch) {
        return merge(current, patch, Submodel.class);
    }

    /**
     * {@code PATCH} of an element: the attributes of the body's raw JSON tree over the current ones; 400 if the type
     * differs.
     *
     * @param patch the JSON object of the request body, already validated as a {@code SubmodelElement}
     */
    public static SubmodelElement merge(SubmodelElement current, ObjectNode patch) {
        return merge(current, patch, SubmodelElement.class);
    }

    /** {@code PATCH …/$metadata} of a submodel: the body with the current {@code submodelElements}. */
    public static Submodel withMetadata(Submodel current, Submodel metadata) {
        return withMetadata(current, metadata, Submodel.class);
    }

    /** {@code PATCH …/$metadata} of an element: the body with the current value attributes; 400 if the type differs. */
    public static SubmodelElement withMetadata(SubmodelElement current, SubmodelElement metadata) {
        return withMetadata(current, metadata, SubmodelElement.class);
    }

    private static <T> T merge(T current, ObjectNode patch, Class<T> type) {
        var json = AasServerJson.shared();
        var result = json.tree(current, type);
        if (patch.has("modelType")) { // a Submodel body may omit it
            requireSameType(result, patch);
        }
        patch.properties().forEach(entry -> result.set(entry.getKey(), entry.getValue().deepCopy()));
        try {
            return json.fromTree(result, type);
        } catch (IllegalArgumentException e) {
            throw new BadRequestException("The patched " + type.getSimpleName() + " is not valid: " + e.getMessage(),
                    e);
        }
    }

    private static <T> T withMetadata(T current, T metadata, Class<T> type) {
        var json = AasServerJson.shared();
        var source = json.tree(current, type);
        var result = json.tree(metadata, type);
        requireSameType(source, result);
        for (var attribute : VALUE_ATTRIBUTES.getOrDefault(modelType(source), Set.of())) {
            result.remove(attribute);
            if (source.has(attribute)) {
                result.set(attribute, source.get(attribute));
            }
        }
        return json.fromTree(result, type);
    }

    private static void requireSameType(ObjectNode current, ObjectNode body) {
        if (!modelType(current).equals(modelType(body))) {
            throw new BadRequestException("The body is a " + modelType(body) + ", but the resource is a "
                    + modelType(current));
        }
    }

    private static String modelType(ObjectNode node) {
        return node.path("modelType").asText("");
    }
}
