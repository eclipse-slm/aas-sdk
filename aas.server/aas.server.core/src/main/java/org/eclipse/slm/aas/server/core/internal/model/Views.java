package org.eclipse.slm.aas.server.core.internal.model;

import org.eclipse.digitaltwin.aas4j.v3.model.AnnotatedRelationshipElement;
import org.eclipse.digitaltwin.aas4j.v3.model.BasicEventElement;
import org.eclipse.digitaltwin.aas4j.v3.model.Blob;
import org.eclipse.digitaltwin.aas4j.v3.model.Entity;
import org.eclipse.digitaltwin.aas4j.v3.model.File;
import org.eclipse.digitaltwin.aas4j.v3.model.MultiLanguageProperty;
import org.eclipse.digitaltwin.aas4j.v3.model.Operation;
import org.eclipse.digitaltwin.aas4j.v3.model.Property;
import org.eclipse.digitaltwin.aas4j.v3.model.Range;
import org.eclipse.digitaltwin.aas4j.v3.model.ReferenceElement;
import org.eclipse.digitaltwin.aas4j.v3.model.RelationshipElement;
import org.eclipse.digitaltwin.aas4j.v3.model.Submodel;
import org.eclipse.digitaltwin.aas4j.v3.model.SubmodelElement;
import org.eclipse.digitaltwin.aas4j.v3.model.SubmodelElementCollection;
import org.eclipse.digitaltwin.aas4j.v3.model.SubmodelElementList;
import org.eclipse.slm.aas.core.modifier.Modifiers.Extent;
import org.eclipse.slm.aas.core.modifier.Modifiers.Level;
import org.eclipse.slm.aas.server.core.internal.json.AasServerJson;

import java.util.ArrayList;

/**
 * The representations of submodels and elements that the server derives from what a provider returned. Every
 * method works on a deep copy and never modifies its argument.
 *
 * <ul>
 *   <li>{@code level=core}: the object and its direct children; the children of those children (collection and list
 *   items, entity statements, relationship annotations) are left out. {@code deep} (default) keeps everything. A
 *   submodel and the list of its elements are the same content: both give the top-level elements without their
 *   children ({@link #topLevel}); an element gives itself and its direct children.</li>
 *   <li>{@code extent=withoutBlobValue} (default): the {@code value} of every Blob is left out, also inside operation
 *   variables; {@code withBlobValue} keeps it.</li>
 *   <li>{@code $metadata}: the attributes the specification's {@code …Metadata} schemas leave out are removed
 *   (identical in V3.0.4, V3.1.3 and V3.2.0): Submodel {@code submodelElements}; Property and MultiLanguageProperty
 *   {@code value}, {@code valueId}; Range {@code min}, {@code max}; File and Blob {@code value},
 *   {@code contentType}; ReferenceElement {@code value}; RelationshipElement {@code first}, {@code second};
 *   AnnotatedRelationshipElement also {@code annotations}; Entity {@code statements}, {@code entityType},
 *   {@code globalAssetId}, {@code specificAssetIds}; collection and list {@code value}; BasicEventElement
 *   {@code observed}; Operation its variables; Capability nothing.</li>
 * </ul>
 *
 * <p><b>Internal:</b> used by the server core; not part of the public API and may change without notice.
 */
public final class Views {

    private Views() {
    }

    /** A copy of the submodel with {@code level} and {@code extent} applied ({@code null}: the defaults). */
    public static Submodel withModifiers(Submodel submodel, Level level, Extent extent) {
        var copy = AasServerJson.shared().copy(submodel, Submodel.class);
        var elements = copy.getSubmodelElements() == null ? java.util.List.<SubmodelElement>of()
                : copy.getSubmodelElements();
        if (level == Level.CORE) {
            elements.forEach(ElementTree::removeChildren);
        }
        if (extent != Extent.WITH_BLOB_VALUE) {
            elements.forEach(Views::removeBlobValues);
        }
        return copy;
    }

    /** A copy of the element with {@code level} and {@code extent} applied ({@code null}: the defaults). */
    public static SubmodelElement withModifiers(SubmodelElement element, Level level, Extent extent) {
        var copy = AasServerJson.shared().copy(element, SubmodelElement.class);
        if (level == Level.CORE) {
            ElementTree.children(copy).forEach(ElementTree::removeChildren);
        }
        if (extent != Extent.WITH_BLOB_VALUE) {
            removeBlobValues(copy);
        }
        return copy;
    }

    /**
     * A copy of a top-level element of a submodel, for the list of elements: like the elements in
     * {@link #withModifiers(Submodel, Level, Extent)}, {@code core} leaves out the element's children.
     */
    public static SubmodelElement topLevel(SubmodelElement element, Level level, Extent extent) {
        var copy = AasServerJson.shared().copy(element, SubmodelElement.class);
        if (level == Level.CORE) {
            ElementTree.removeChildren(copy);
        }
        if (extent != Extent.WITH_BLOB_VALUE) {
            removeBlobValues(copy);
        }
        return copy;
    }

    /** The {@code $metadata} representation of a submodel: a copy without its elements. */
    public static Submodel metadata(Submodel submodel) {
        var copy = AasServerJson.shared().copy(submodel, Submodel.class);
        copy.setSubmodelElements(new ArrayList<>());
        return copy;
    }

    /** The {@code $metadata} representation of an element (see the class description). */
    public static SubmodelElement metadata(SubmodelElement element) {
        var copy = AasServerJson.shared().copy(element, SubmodelElement.class);
        switch (copy) {
            case Property p -> {
                p.setValue(null);
                p.setValueId(null);
            }
            case MultiLanguageProperty p -> {
                p.setValue(new ArrayList<>());
                p.setValueId(null);
            }
            case Range r -> {
                r.setMin(null);
                r.setMax(null);
            }
            case File f -> {
                f.setValue(null);
                f.setContentType(null);
            }
            case Blob b -> {
                b.setValue(null);
                b.setContentType(null);
            }
            case ReferenceElement r -> r.setValue(null);
            case AnnotatedRelationshipElement r -> {
                r.setFirst(null);
                r.setSecond(null);
                r.setAnnotations(new ArrayList<>());
            }
            case RelationshipElement r -> {
                r.setFirst(null);
                r.setSecond(null);
            }
            case Entity e -> {
                e.setStatements(new ArrayList<>());
                e.setEntityType(null);
                e.setGlobalAssetId(null);
                e.setSpecificAssetIds(new ArrayList<>());
            }
            case SubmodelElementCollection c -> c.setValue(new ArrayList<>());
            case SubmodelElementList l -> l.setValue(new ArrayList<>());
            case BasicEventElement b -> b.setObserved(null);
            case Operation o -> {
                o.setInputVariables(new ArrayList<>());
                o.setOutputVariables(new ArrayList<>());
                o.setInoutputVariables(new ArrayList<>());
            }
            default -> {
            }
        }
        return copy;
    }

    private static void removeBlobValues(SubmodelElement element) {
        if (element instanceof Blob blob) {
            blob.setValue(null);
        }
        ElementTree.children(element).forEach(Views::removeBlobValues);
        ElementTree.variableValues(element).forEach(Views::removeBlobValues);
    }
}
