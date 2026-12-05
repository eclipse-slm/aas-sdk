package org.eclipse.slm.aas.server.core.internal.model;

import org.eclipse.digitaltwin.aas4j.v3.model.AnnotatedRelationshipElement;
import org.eclipse.digitaltwin.aas4j.v3.model.DataElement;
import org.eclipse.digitaltwin.aas4j.v3.model.Entity;
import org.eclipse.digitaltwin.aas4j.v3.model.Submodel;
import org.eclipse.digitaltwin.aas4j.v3.model.SubmodelElement;
import org.eclipse.digitaltwin.aas4j.v3.model.SubmodelElementCollection;
import org.eclipse.digitaltwin.aas4j.v3.model.SubmodelElementList;
import org.eclipse.slm.aas.server.core.error.BadRequestException;
import org.eclipse.slm.aas.server.core.error.ConflictException;
import org.eclipse.slm.aas.server.core.error.NotFoundException;
import org.eclipse.slm.aas.server.core.internal.json.AasServerJson;
import org.eclipse.slm.aas.server.core.provider.IdShortPath;
import org.eclipse.slm.aas.server.core.provider.PutResult;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Element edits on a deep copy of a submodel, for the default element writes of {@code WritableSubmodelProvider}
 * and for the checks of the SDK. The argument is never modified. Containers are collections ({@code value}), lists
 * ({@code value}, addressed by index), entities ({@code statements}) and annotated relationships
 * ({@code annotations}, data elements only).
 *
 * <p><b>Internal:</b> used by the server core; not part of the public API and may change without notice. The public
 * default methods of {@code WritableSubmodelProvider} delegate here (see its implementation note), so a change of
 * these rules changes the behaviour of that SPI and must be made with it.
 */
public final class SubmodelEdits {

    /** A changed copy and the path of the added element. */
    public record Inserted(Submodel submodel, IdShortPath path) {
    }

    /** A changed copy and whether the element was added or replaced. */
    public record Replaced(Submodel submodel, PutResult result) {
    }

    private SubmodelEdits() {
    }

    /**
     * Adds {@code element} to the submodel ({@code parent == null}) or to the container at {@code parent}.
     *
     * @throws NotFoundException   if the parent does not exist
     * @throws BadRequestException if the parent cannot contain elements, or the element has no idShort outside of a
     *                             list
     * @throws ConflictException   if the container already has an element with this idShort
     */
    public static Inserted insert(Submodel submodel, IdShortPath parent, SubmodelElement element) {
        Objects.requireNonNull(element, "element");
        var copy = AasServerJson.shared().copy(submodel, Submodel.class);
        var newElement = AasServerJson.shared().copy(element, SubmodelElement.class);
        if (parent == null) {
            if (copy.getSubmodelElements() == null) {
                copy.setSubmodelElements(new ArrayList<>());
            }
            requireUniqueIdShort(copy.getSubmodelElements(), newElement, "submodel '" + copy.getId() + "'");
            copy.getSubmodelElements().add(newElement);
            return new Inserted(copy, new IdShortPath(List.of(new IdShortPath.Key(newElement.getIdShort()))));
        }
        var container = parent.find(copy).orElseThrow(() -> new NotFoundException("Submodel element '" + parent
                + "' not found in submodel '" + copy.getId() + "'"));
        if (container instanceof SubmodelElementList list) {
            if (list.getValue() == null) {
                list.setValue(new ArrayList<>());
            }
            list.getValue().add(newElement);
            return new Inserted(copy, parent.item(list.getValue().size() - 1));
        }
        var children = keyedChildren(container, newElement, parent);
        requireUniqueIdShort(children, newElement, "'" + parent + "'");
        children.add(newElement);
        return new Inserted(copy, parent.child(newElement.getIdShort()));
    }

    /**
     * Replaces the element at {@code path}, or adds it if its parent exists and it does not (keyed paths only).
     *
     * @throws NotFoundException   if the parent does not exist or a list index is out of range
     * @throws BadRequestException if the parent cannot contain elements
     */
    public static Replaced replace(Submodel submodel, IdShortPath path, SubmodelElement element) {
        Objects.requireNonNull(element, "element");
        var copy = AasServerJson.shared().copy(submodel, Submodel.class);
        var newElement = AasServerJson.shared().copy(element, SubmodelElement.class);
        var segments = path.segments();
        var last = segments.getLast();
        List<SubmodelElement> siblings;
        if (segments.size() == 1) {
            if (copy.getSubmodelElements() == null) {
                copy.setSubmodelElements(new ArrayList<>());
            }
            siblings = copy.getSubmodelElements();
        } else {
            var parentPath = new IdShortPath(segments.subList(0, segments.size() - 1));
            var parent = parentPath.find(copy).orElseThrow(() -> new NotFoundException("Submodel element '"
                    + parentPath + "' not found in submodel '" + copy.getId() + "'"));
            if (last instanceof IdShortPath.Index index) {
                if (!(parent instanceof SubmodelElementList list) || list.getValue() == null
                        || index.index() >= list.getValue().size()) {
                    throw new NotFoundException("Submodel element '" + path + "' not found in submodel '"
                            + copy.getId() + "'");
                }
                list.getValue().set(index.index(), newElement);
                return new Replaced(copy, PutResult.REPLACED);
            }
            siblings = keyedChildren(parent, newElement, parentPath);
        }
        var idShort = ((IdShortPath.Key) last).idShort();
        for (var i = 0; i < siblings.size(); i++) {
            if (siblings.get(i) != null && idShort.equals(siblings.get(i).getIdShort())) {
                siblings.set(i, newElement);
                return new Replaced(copy, PutResult.REPLACED);
            }
        }
        siblings.add(newElement);
        return new Replaced(copy, PutResult.CREATED);
    }

    /** A copy without the element at {@code path}, or empty if it does not exist. */
    public static Optional<Submodel> remove(Submodel submodel, IdShortPath path) {
        var copy = AasServerJson.shared().copy(submodel, Submodel.class);
        var segments = path.segments();
        List<? extends SubmodelElement> siblings;
        if (segments.size() == 1) {
            siblings = copy.getSubmodelElements();
        } else {
            var parent = new IdShortPath(segments.subList(0, segments.size() - 1)).find(copy);
            if (parent.isEmpty()) {
                return Optional.empty();
            }
            siblings = segments.getLast() instanceof IdShortPath.Index
                    ? (parent.get() instanceof SubmodelElementList list ? list.getValue() : null)
                    : ElementTree.childrenList(parent.get());
        }
        if (siblings == null) {
            return Optional.empty();
        }
        switch (segments.getLast()) {
            case IdShortPath.Index index -> {
                if (index.index() >= siblings.size()) {
                    return Optional.empty();
                }
                siblings.remove(index.index());
                return Optional.of(copy);
            }
            case IdShortPath.Key key -> {
                return siblings.removeIf(e -> e != null && key.idShort().equals(e.getIdShort()))
                        ? Optional.of(copy) : Optional.empty();
            }
        }
    }

    /** The idShort-addressed child list of a container, created if missing. */
    @SuppressWarnings("unchecked")
    private static List<SubmodelElement> keyedChildren(SubmodelElement container, SubmodelElement child,
                                                       IdShortPath parentPath) {
        switch (container) {
            case SubmodelElementCollection collection -> {
                if (collection.getValue() == null) {
                    collection.setValue(new ArrayList<>());
                }
                return collection.getValue();
            }
            case Entity entity -> {
                if (entity.getStatements() == null) {
                    entity.setStatements(new ArrayList<>());
                }
                return entity.getStatements();
            }
            case AnnotatedRelationshipElement relationship -> {
                if (!(child instanceof DataElement)) {
                    throw new BadRequestException("Annotations of '" + parentPath + "' must be data elements");
                }
                if (relationship.getAnnotations() == null) {
                    relationship.setAnnotations(new ArrayList<>());
                }
                return (List<SubmodelElement>) (List<?>) relationship.getAnnotations();
            }
            default -> throw new BadRequestException("Submodel element '" + parentPath
                    + "' cannot contain elements");
        }
    }

    private static void requireUniqueIdShort(List<? extends SubmodelElement> siblings, SubmodelElement element,
                                             String container) {
        if (element.getIdShort() == null || element.getIdShort().isBlank()) {
            throw new BadRequestException("The submodel element needs an idShort");
        }
        for (var sibling : siblings) {
            if (sibling != null && element.getIdShort().equals(sibling.getIdShort())) {
                throw new ConflictException("A submodel element with idShort '" + element.getIdShort()
                        + "' already exists in " + container);
            }
        }
    }
}
