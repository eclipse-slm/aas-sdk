package org.eclipse.slm.aas.server.core.provider;

import org.eclipse.digitaltwin.aas4j.v3.model.AnnotatedRelationshipElement;
import org.eclipse.digitaltwin.aas4j.v3.model.Entity;
import org.eclipse.digitaltwin.aas4j.v3.model.Submodel;
import org.eclipse.digitaltwin.aas4j.v3.model.SubmodelElement;
import org.eclipse.digitaltwin.aas4j.v3.model.SubmodelElementCollection;
import org.eclipse.digitaltwin.aas4j.v3.model.SubmodelElementList;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * A validated idShort path such as {@code Nameplate.Address.City} or {@code Readings[1]}: idShorts
 * ({@code [A-Za-z][A-Za-z0-9_-]*}) separated by {@code .}, each optionally followed by list indices {@code [n]}.
 * The first segment is always an idShort (an element of the submodel). The same rule as the SDK clients.
 *
 * @param segments the segments, at least one
 */
public record IdShortPath(List<Segment> segments) {

    private static final Pattern PATH = Pattern.compile(
            "[A-Za-z][A-Za-z0-9_-]*(?:\\[(?:0|[1-9][0-9]{0,8})])*(?:\\.[A-Za-z][A-Za-z0-9_-]*(?:\\[(?:0|[1-9][0-9]{0,8})])*)*");
    private static final Pattern SEGMENT = Pattern.compile("([A-Za-z][A-Za-z0-9_-]*)|\\[([0-9]+)]");

    /** A path segment. */
    public sealed interface Segment permits Key, Index {
    }

    /** An idShort. */
    public record Key(String idShort) implements Segment {
        public Key {
            Objects.requireNonNull(idShort, "idShort");
        }
    }

    /** A list index. */
    public record Index(int index) implements Segment {
        public Index {
            if (index < 0) {
                throw new IllegalArgumentException("index must not be negative");
            }
        }
    }

    public IdShortPath {
        segments = List.copyOf(segments);
        if (segments.isEmpty() || !(segments.getFirst() instanceof Key)) {
            throw new IllegalArgumentException("An idShort path starts with an idShort");
        }
    }

    /**
     * Parses a path.
     *
     * @throws IllegalArgumentException if the path does not follow the rule above
     */
    public static IdShortPath parse(String path) {
        Objects.requireNonNull(path, "path");
        if (!PATH.matcher(path).matches()) {
            throw new IllegalArgumentException("Invalid idShort path '" + path
                    + "': expected idShorts ([A-Za-z][A-Za-z0-9_-]*) separated by '.', each optionally followed by"
                    + " list indices such as [0]");
        }
        var segments = new ArrayList<Segment>();
        var matcher = SEGMENT.matcher(path);
        while (matcher.find()) {
            segments.add(matcher.group(1) != null ? new Key(matcher.group(1))
                    : new Index(Integer.parseInt(matcher.group(2))));
        }
        return new IdShortPath(segments);
    }

    /** The path of a direct child: {@code this.idShort}. */
    public IdShortPath child(String idShort) {
        var copy = new ArrayList<>(segments);
        copy.add(new Key(idShort));
        return new IdShortPath(copy);
    }

    /** The path of a list item: {@code this[index]}. */
    public IdShortPath item(int index) {
        var copy = new ArrayList<>(segments);
        copy.add(new Index(index));
        return new IdShortPath(copy);
    }

    /**
     * Resolves the path in a submodel: the elements from the top-level element down to the addressed one.
     * Keys address the children of submodels, collections, entities ({@code statements}) and annotated
     * relationships ({@code annotations}); indices address the items of lists.
     *
     * @return the chain of elements, or empty if an element on the way does not exist
     */
    public Optional<List<SubmodelElement>> resolve(Submodel submodel) {
        Objects.requireNonNull(submodel, "submodel");
        var chain = new ArrayList<SubmodelElement>();
        SubmodelElement current = null;
        for (var segment : segments) {
            Optional<SubmodelElement> next = switch (segment) {
                case Key key -> byIdShort(current == null ? submodel.getSubmodelElements() : keyedChildren(current),
                        key.idShort());
                case Index index -> current instanceof SubmodelElementList list && list.getValue() != null
                        && index.index() < list.getValue().size()
                        ? Optional.ofNullable(list.getValue().get(index.index())) : Optional.empty();
            };
            if (next.isEmpty()) {
                return Optional.empty();
            }
            current = next.get();
            chain.add(current);
        }
        return Optional.of(List.copyOf(chain));
    }

    /** The addressed element of a submodel, if it exists. */
    public Optional<SubmodelElement> find(Submodel submodel) {
        return resolve(submodel).map(List::getLast);
    }

    private static Collection<? extends SubmodelElement> keyedChildren(SubmodelElement element) {
        return switch (element) {
            case SubmodelElementCollection collection -> collection.getValue();
            case Entity entity -> entity.getStatements();
            case AnnotatedRelationshipElement relationship -> relationship.getAnnotations();
            default -> null;
        };
    }

    private static Optional<SubmodelElement> byIdShort(Collection<? extends SubmodelElement> elements, String idShort) {
        if (elements == null) {
            return Optional.empty();
        }
        return elements.stream().filter(e -> e != null && idShort.equals(e.getIdShort()))
                .<SubmodelElement>map(e -> e).findFirst();
    }

    @Override
    public String toString() {
        var builder = new StringBuilder();
        for (var segment : segments) {
            switch (segment) {
                case Key key -> builder.append(builder.isEmpty() ? "" : ".").append(key.idShort());
                case Index index -> builder.append('[').append(index.index()).append(']');
            }
        }
        return builder.toString();
    }
}
