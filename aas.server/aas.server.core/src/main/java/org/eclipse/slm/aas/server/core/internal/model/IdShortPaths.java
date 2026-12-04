package org.eclipse.slm.aas.server.core.internal.model;

import org.eclipse.digitaltwin.aas4j.v3.model.Submodel;
import org.eclipse.digitaltwin.aas4j.v3.model.SubmodelElement;
import org.eclipse.slm.aas.core.modifier.Modifiers.Level;
import org.eclipse.slm.aas.server.core.internal.routing.Representation;
import org.eclipse.slm.aas.server.core.provider.IdShortPath;

import java.util.ArrayList;
import java.util.List;

/**
 * The {@code $path} representation: the idShort paths of a submodel's or an element's tree, in model order (an
 * element before its children). {@code level=deep} (default) lists all descendants, {@code core} only the direct
 * children (for a submodel or the list of its elements: the top-level elements, for an element: the element and its
 * direct children). Only paths that the read routes accept are listed: children without idShort outside of lists and
 * elements whose idShort is empty or contains {@code .}, {@code [}, {@code ]}, {@code /} or {@code \} are
 * skipped (with their descendants), and so are top-level elements whose idShort is a representation segment such
 * as {@code $value} (see {@link IdShortPath#isPathSafeIdShort(String)}); list items use their index.
 *
 * <p><b>Internal:</b> used by the server core; not part of the public API and may change without notice.
 */
public final class IdShortPaths {

    private IdShortPaths() {
    }

    /** The paths of all elements of a submodel ({@code core}: only the top-level elements). */
    public static List<String> of(Submodel submodel, Level level) {
        var paths = new ArrayList<String>();
        var elements = submodel.getSubmodelElements() == null ? List.<SubmodelElement>of()
                : submodel.getSubmodelElements();
        for (var element : elements) {
            if (element != null && isAddressableTopLevel(element.getIdShort())) {
                var path = new IdShortPath(List.of(new IdShortPath.Key(element.getIdShort())));
                paths.add(path.toString());
                if (level != Level.CORE) {
                    addDescendants(element, path, true, paths);
                }
            }
        }
        return paths;
    }

    /** The path of an element followed by those of its children ({@code core}) or all descendants. */
    public static List<String> of(SubmodelElement element, IdShortPath path, Level level) {
        var paths = new ArrayList<String>();
        paths.add(path.toString());
        addDescendants(element, path, level != Level.CORE, paths);
        return paths;
    }

    /**
     * The paths of a top-level element of a submodel, for the list of elements: like {@link #of(Submodel, Level)},
     * {@code core} gives only the element itself, not its children.
     */
    public static List<String> ofTopLevel(SubmodelElement element, Level level) {
        var paths = new ArrayList<String>();
        if (!isAddressableTopLevel(element.getIdShort())) {
            return paths;
        }
        var path = new IdShortPath(List.of(new IdShortPath.Key(element.getIdShort())));
        paths.add(path.toString());
        if (level != Level.CORE) {
            addDescendants(element, path, true, paths);
        }
        return paths;
    }

    private static boolean isAddressableTopLevel(String idShort) {
        return IdShortPath.isPathSafeIdShort(idShort) && Representation.ofSegment(idShort).isEmpty();
    }

    private static void addDescendants(SubmodelElement element, IdShortPath path, boolean deep, List<String> paths) {
        var children = ElementTree.children(element);
        for (var i = 0; i < children.size(); i++) {
            var child = children.get(i);
            IdShortPath childPath;
            if (ElementTree.isList(element)) {
                childPath = path.item(i);
            } else if (IdShortPath.isPathSafeIdShort(child.getIdShort())) {
                childPath = path.child(child.getIdShort());
            } else {
                continue;
            }
            paths.add(childPath.toString());
            if (deep) {
                addDescendants(child, childPath, true, paths);
            }
        }
    }
}
