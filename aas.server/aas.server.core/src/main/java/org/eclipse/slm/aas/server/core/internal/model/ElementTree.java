package org.eclipse.slm.aas.server.core.internal.model;

import org.eclipse.digitaltwin.aas4j.v3.model.AnnotatedRelationshipElement;
import org.eclipse.digitaltwin.aas4j.v3.model.Entity;
import org.eclipse.digitaltwin.aas4j.v3.model.Operation;
import org.eclipse.digitaltwin.aas4j.v3.model.OperationVariable;
import org.eclipse.digitaltwin.aas4j.v3.model.SubmodelElement;
import org.eclipse.digitaltwin.aas4j.v3.model.SubmodelElementCollection;
import org.eclipse.digitaltwin.aas4j.v3.model.SubmodelElementList;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * The child structure of submodel elements: the children of collections ({@code value}), lists ({@code value}),
 * entities ({@code statements}) and annotated relationships ({@code annotations}). Operation variables are not
 * children in this sense (they are the operation's signature), but {@link #variableValues(SubmodelElement)} reaches
 * them for the {@code extent} modifier.
 *
 * <p><b>Internal:</b> used by the server core; not part of the public API and may change without notice.
 */
public final class ElementTree {

    private ElementTree() {
    }

    /** The children of an element, in model order; empty for elements without children. */
    public static List<SubmodelElement> children(SubmodelElement element) {
        Objects.requireNonNull(element, "element");
        var children = switch (element) {
            case SubmodelElementCollection collection -> collection.getValue();
            case SubmodelElementList list -> list.getValue();
            case Entity entity -> entity.getStatements();
            case AnnotatedRelationshipElement relationship -> relationship.getAnnotations();
            default -> null;
        };
        return children == null ? List.of()
                : children.stream().filter(Objects::nonNull).<SubmodelElement>map(c -> c).toList();
    }

    /**
     * The child list of a container itself (not a copy), for edits on a copy: the {@code value} of collections and
     * lists, the {@code statements} of entities, the {@code annotations} of annotated relationships; {@code null}
     * for other elements or if the list is not set.
     */
    public static List<? extends SubmodelElement> childrenList(SubmodelElement element) {
        return switch (element) {
            case SubmodelElementCollection collection -> collection.getValue();
            case SubmodelElementList list -> list.getValue();
            case Entity entity -> entity.getStatements();
            case AnnotatedRelationshipElement relationship -> relationship.getAnnotations();
            default -> null;
        };
    }

    /** Removes all children of an element (in place; call it on a copy). */
    public static void removeChildren(SubmodelElement element) {
        switch (element) {
            case SubmodelElementCollection collection -> collection.setValue(new ArrayList<>());
            case SubmodelElementList list -> list.setValue(new ArrayList<>());
            case Entity entity -> entity.setStatements(new ArrayList<>());
            case AnnotatedRelationshipElement relationship -> relationship.setAnnotations(new ArrayList<>());
            default -> {
            }
        }
    }

    /** Whether the element is a list, whose children are addressed by index instead of idShort. */
    public static boolean isList(SubmodelElement element) {
        return element instanceof SubmodelElementList;
    }

    /** The values of an operation's input, output and in-output variables; empty for other elements. */
    public static List<SubmodelElement> variableValues(SubmodelElement element) {
        if (!(element instanceof Operation operation)) {
            return List.of();
        }
        var values = new ArrayList<SubmodelElement>();
        for (var variables : List.of(nonNull(operation.getInputVariables()), nonNull(operation.getOutputVariables()),
                nonNull(operation.getInoutputVariables()))) {
            variables.stream().map(OperationVariable::getValue).filter(Objects::nonNull).forEach(values::add);
        }
        return values;
    }

    private static List<OperationVariable> nonNull(List<OperationVariable> variables) {
        return variables == null ? List.of() : variables;
    }
}
