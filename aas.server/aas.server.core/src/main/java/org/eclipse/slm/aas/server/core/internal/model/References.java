package org.eclipse.slm.aas.server.core.internal.model;

import org.eclipse.digitaltwin.aas4j.v3.model.AnnotatedRelationshipElement;
import org.eclipse.digitaltwin.aas4j.v3.model.BasicEventElement;
import org.eclipse.digitaltwin.aas4j.v3.model.Blob;
import org.eclipse.digitaltwin.aas4j.v3.model.Capability;
import org.eclipse.digitaltwin.aas4j.v3.model.Entity;
import org.eclipse.digitaltwin.aas4j.v3.model.File;
import org.eclipse.digitaltwin.aas4j.v3.model.Key;
import org.eclipse.digitaltwin.aas4j.v3.model.KeyTypes;
import org.eclipse.digitaltwin.aas4j.v3.model.MultiLanguageProperty;
import org.eclipse.digitaltwin.aas4j.v3.model.Operation;
import org.eclipse.digitaltwin.aas4j.v3.model.Property;
import org.eclipse.digitaltwin.aas4j.v3.model.Range;
import org.eclipse.digitaltwin.aas4j.v3.model.Reference;
import org.eclipse.digitaltwin.aas4j.v3.model.ReferenceElement;
import org.eclipse.digitaltwin.aas4j.v3.model.ReferenceTypes;
import org.eclipse.digitaltwin.aas4j.v3.model.RelationshipElement;
import org.eclipse.digitaltwin.aas4j.v3.model.SubmodelElement;
import org.eclipse.digitaltwin.aas4j.v3.model.SubmodelElementCollection;
import org.eclipse.digitaltwin.aas4j.v3.model.SubmodelElementList;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultKey;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultReference;
import org.eclipse.slm.aas.server.core.provider.IdShortPath;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * The {@code $reference} representation: a {@code ModelReference} whose first key is the submodel and whose further
 * keys follow the idShort path, typed by the element (e.g. {@code SubmodelElementCollection}, {@code Property});
 * list items are keyed by their index. A shell's reference has one {@code AssetAdministrationShell} key.
 *
 * <p><b>Internal:</b> used by the server core; not part of the public API and may change without notice.
 */
public final class References {

    private References() {
    }

    /** The reference of a shell: one key {@code AssetAdministrationShell} with its id. */
    public static Reference ofShell(String shellId) {
        return new DefaultReference.Builder()
                .type(ReferenceTypes.MODEL_REFERENCE)
                .keys(key(KeyTypes.ASSET_ADMINISTRATION_SHELL, shellId))
                .build();
    }

    /**
     * The submodel id a submodel reference of a shell points to: the value of its first key if that key is of type
     * {@code Submodel}; empty for any other reference.
     */
    public static Optional<String> submodelIdOf(Reference reference) {
        if (reference == null || reference.getKeys() == null || reference.getKeys().isEmpty()) {
            return Optional.empty();
        }
        var first = reference.getKeys().getFirst();
        return first != null && first.getType() == KeyTypes.SUBMODEL ? Optional.ofNullable(first.getValue())
                : Optional.empty();
    }

    /** The reference of a submodel: one key {@code Submodel} with its id. */
    public static Reference ofSubmodel(String submodelId) {
        return new DefaultReference.Builder()
                .type(ReferenceTypes.MODEL_REFERENCE)
                .keys(key(KeyTypes.SUBMODEL, submodelId))
                .build();
    }

    /**
     * The reference of an element.
     *
     * @param submodelId the submodel id
     * @param path       the element's idShort path
     * @param chain      the elements along the path, as {@link IdShortPath#resolve} returns them
     */
    public static Reference ofElement(String submodelId, IdShortPath path, List<SubmodelElement> chain) {
        if (chain.size() != path.segments().size()) {
            throw new IllegalArgumentException("chain and path differ in length");
        }
        var keys = new ArrayList<Key>();
        keys.add(key(KeyTypes.SUBMODEL, submodelId));
        for (var i = 0; i < chain.size(); i++) {
            var value = switch (path.segments().get(i)) {
                case IdShortPath.Key k -> k.idShort();
                case IdShortPath.Index index -> String.valueOf(index.index());
            };
            keys.add(key(keyType(chain.get(i)), value));
        }
        return new DefaultReference.Builder().type(ReferenceTypes.MODEL_REFERENCE).keys(keys).build();
    }

    static KeyTypes keyType(SubmodelElement element) {
        return switch (element) {
            case AnnotatedRelationshipElement e -> KeyTypes.ANNOTATED_RELATIONSHIP_ELEMENT;
            case RelationshipElement e -> KeyTypes.RELATIONSHIP_ELEMENT;
            case BasicEventElement e -> KeyTypes.BASIC_EVENT_ELEMENT;
            case Blob e -> KeyTypes.BLOB;
            case Capability e -> KeyTypes.CAPABILITY;
            case Entity e -> KeyTypes.ENTITY;
            case File e -> KeyTypes.FILE;
            case MultiLanguageProperty e -> KeyTypes.MULTI_LANGUAGE_PROPERTY;
            case Operation e -> KeyTypes.OPERATION;
            case Property e -> KeyTypes.PROPERTY;
            case Range e -> KeyTypes.RANGE;
            case ReferenceElement e -> KeyTypes.REFERENCE_ELEMENT;
            case SubmodelElementCollection e -> KeyTypes.SUBMODEL_ELEMENT_COLLECTION;
            case SubmodelElementList e -> KeyTypes.SUBMODEL_ELEMENT_LIST;
            default -> KeyTypes.SUBMODEL_ELEMENT;
        };
    }

    private static Key key(KeyTypes type, String value) {
        return new DefaultKey.Builder().type(type).value(value).build();
    }
}
