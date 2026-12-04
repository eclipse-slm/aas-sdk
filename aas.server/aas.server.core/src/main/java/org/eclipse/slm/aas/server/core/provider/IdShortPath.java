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
 * A parsed idShort path such as {@code Nameplate.Address.City} or {@code Readings[1]}: keys separated by {@code .},
 * each optionally followed by list indices {@code [n]}. The first segment is always a key (an element of the
 * submodel).
 *
 * <p><b>Two rules.</b> {@link #parse(String)} is lenient and is what every read uses: AAS4J does not validate
 * idShorts, and virtual providers may publish ones such as {@code 3abc} or {@code Name With Space}, so reads accept
 * every path the server itself publishes. A key is any non-empty text without {@code .}, {@code [} and {@code ]};
 * an index is {@code [n]} with {@code n} a number without leading zeros of at most nine digits. Empty segments and
 * unbalanced brackets are rejected. {@link #parseStrict(String)} follows the specification's idShort rule
 * ({@code [A-Za-z][A-Za-z0-9_-]*}), for writes, which phase 4 validates against the specification.
 *
 * @param segments the segments, at least one
 */
public record IdShortPath(List<Segment> segments) {

    private static final Pattern STRICT_PATH = Pattern.compile(
            "[A-Za-z][A-Za-z0-9_-]*(?:\\[(?:0|[1-9][0-9]{0,8})])*(?:\\.[A-Za-z][A-Za-z0-9_-]*(?:\\[(?:0|[1-9][0-9]{0,8})])*)*");
    private static final Pattern STRICT_ID_SHORT = Pattern.compile("[A-Za-z][A-Za-z0-9_-]*");
    private static final Pattern INDEX = Pattern.compile("0|[1-9][0-9]{0,8}");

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
     * Parses a path leniently (see the class description); this is the rule of all reads.
     *
     * @throws IllegalArgumentException for an empty path or segment, a path that starts with an index, or
     *                                  unbalanced or malformed brackets
     */
    public static IdShortPath parse(String path) {
        Objects.requireNonNull(path, "path");
        var segments = new ArrayList<Segment>();
        var i = 0;
        var n = path.length();
        while (true) {
            var start = i;
            while (i < n && !isSeparator(path.charAt(i))) {
                i++;
            }
            if (i == start) {
                throw invalid(path, i < n && path.charAt(i) == '[' ? "a key must come before '['"
                        : "empty segment");
            }
            segments.add(new Key(path.substring(start, i)));
            while (i < n && path.charAt(i) == '[') {
                var close = path.indexOf(']', i + 1);
                if (close < 0) {
                    throw invalid(path, "unbalanced '['");
                }
                var digits = path.substring(i + 1, close);
                if (!INDEX.matcher(digits).matches()) {
                    throw invalid(path, "'[" + digits + "]' is not a list index (a number without leading zeros)");
                }
                segments.add(new Index(Integer.parseInt(digits)));
                i = close + 1;
            }
            if (i == n) {
                return new IdShortPath(segments);
            }
            if (path.charAt(i) != '.') {
                throw invalid(path, path.charAt(i) == ']' ? "unbalanced ']'" : "unexpected '" + path.charAt(i) + "'");
            }
            i++;
        }
    }

    /**
     * Parses a path with the specification's idShort rule ({@code [A-Za-z][A-Za-z0-9_-]*} per key), for writes.
     *
     * @throws IllegalArgumentException if the path does not follow the rule
     */
    public static IdShortPath parseStrict(String path) {
        Objects.requireNonNull(path, "path");
        if (!STRICT_PATH.matcher(path).matches()) {
            throw new IllegalArgumentException("Invalid idShort path '" + path
                    + "': expected idShorts ([A-Za-z][A-Za-z0-9_-]*) separated by '.', each optionally followed by"
                    + " list indices such as [0]");
        }
        return parse(path);
    }

    /** Whether the idShort follows the specification's rule {@code [A-Za-z][A-Za-z0-9_-]*}. */
    public static boolean isStrictIdShort(String idShort) {
        return idShort != null && STRICT_ID_SHORT.matcher(idShort).matches();
    }

    /**
     * Whether the idShort can be a key of a path that {@link #parse(String)} reads back and that fits into one URL
     * path segment: not empty and without {@code .}, {@code [}, {@code ]}, {@code /} and {@code \}. Top-level
     * idShorts that equal a representation segment ({@code $value}, {@code $metadata}, {@code $reference},
     * {@code $path}, …) are not addressable either, because the router reads them as the representation; the
     * {@code $path} lists leave them out as well.
     */
    public static boolean isPathSafeIdShort(String idShort) {
        return idShort != null && !idShort.isEmpty() && idShort.chars().noneMatch(c -> isSeparator((char) c) || c == '/' || c == '\\');
    }

    private static boolean isSeparator(char c) {
        return c == '.' || c == '[' || c == ']';
    }

    private static IllegalArgumentException invalid(String path, String reason) {
        return new IllegalArgumentException("Invalid idShort path '" + path + "': " + reason);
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
