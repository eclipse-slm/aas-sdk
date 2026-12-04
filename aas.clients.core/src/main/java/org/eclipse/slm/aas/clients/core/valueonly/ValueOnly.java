package org.eclipse.slm.aas.clients.core.valueonly;

import java.util.ArrayList;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Optional;

/**
 * A ValueOnly payload (the body of the {@code /$value} endpoints): an immutable wrapper around its root
 * {@link ValueNode}.
 *
 * <p>For a submodel the root is an object keyed by the idShorts of its elements. For a single submodel element
 * the root is the bare value of that element, e.g. {@code 5000} for a Property, without its idShort.
 *
 * <p>{@link #get(String)} navigates the JSON structure with an idShort path such as {@code "a.b[0].c"}: dots
 * select object members, brackets select list items. Navigation is purely structural, so composite values
 * are reached the same way ({@code "MyRange.min"}, {@code "MyEntity.statements.MaxRotationSpeed"}).
 */
public final class ValueOnly {

    private final ValueNode root;

    private ValueOnly(ValueNode root) {
        this.root = Objects.requireNonNull(root, "root");
    }

    public static ValueOnly of(ValueNode root) {
        return new ValueOnly(root);
    }

    /**
     * Parses a ValueOnly JSON document.
     *
     * @throws IllegalArgumentException if {@code json} is not valid JSON or has duplicate keys
     */
    public static ValueOnly parse(String json) {
        return new ValueOnly(ValueJson.parse(json));
    }

    public ValueNode root() {
        return root;
    }

    /** Compact JSON of the root. */
    public String toJson() {
        return root.toJson();
    }

    /**
     * Node at an idShort path; the empty path is the root.
     *
     * @throws IllegalArgumentException if the path is malformed
     * @throws NoSuchElementException   if the path does not exist in this payload
     */
    public ValueNode get(String idShortPath) {
        var path = IdShortPath.parse(idShortPath);
        ValueNode current = root;
        var resolved = new ArrayList<IdShortPath.Segment>();
        for (var segment : path.segments()) {
            var next = step(current, segment);
            if (next == null) {
                throw new NoSuchElementException("No value at idShort path '" + idShortPath + "': segment '"
                        + segmentText(segment) + "' does not exist ("
                        + reason(current, segment, new IdShortPath(resolved)) + ")");
            }
            current = next;
            resolved.add(segment);
        }
        return current;
    }

    /**
     * Node at an idShort path, or empty if the path does not exist in this payload.
     *
     * @throws IllegalArgumentException if the path is malformed
     */
    public Optional<ValueNode> find(String idShortPath) {
        ValueNode current = root;
        for (var segment : IdShortPath.parse(idShortPath).segments()) {
            current = step(current, segment);
            if (current == null) {
                return Optional.empty();
            }
        }
        return Optional.of(current);
    }

    /** The child selected by {@code segment}, or {@code null} if there is none. */
    private static ValueNode step(ValueNode current, IdShortPath.Segment segment) {
        return switch (segment) {
            case IdShortPath.Key key -> current instanceof ValueNode.ObjectValue object
                    ? object.members().get(key.name()) : null;
            case IdShortPath.Index index -> current instanceof ValueNode.ListValue list
                    && index.position() < list.items().size() ? list.items().get(index.position()) : null;
        };
    }

    private static String segmentText(IdShortPath.Segment segment) {
        return switch (segment) {
            case IdShortPath.Key key -> key.name();
            case IdShortPath.Index index -> "[" + index.position() + "]";
        };
    }

    private static String reason(ValueNode parent, IdShortPath.Segment segment, IdShortPath parentPath) {
        var where = parentPath.segments().isEmpty() ? "the root" : "'" + parentPath + "'";
        return switch (segment) {
            case IdShortPath.Key key -> parent instanceof ValueNode.ObjectValue
                    ? "no member '" + key.name() + "' in the object at " + where
                    : where + " is " + kind(parent) + ", not an object";
            case IdShortPath.Index ignored -> parent instanceof ValueNode.ListValue list
                    ? "index out of range, the list at " + where + " has " + list.items().size() + " items"
                    : where + " is " + kind(parent) + ", not a list";
        };
    }

    private static String kind(ValueNode node) {
        return switch (node) {
            case ValueNode.ObjectValue ignored -> "an object";
            case ValueNode.ListValue ignored -> "a list";
            case ValueNode.TextValue ignored -> "a string";
            case ValueNode.NumberValue ignored -> "a number";
            case ValueNode.BooleanValue ignored -> "a boolean";
            case ValueNode.NullValue ignored -> "null";
        };
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof ValueOnly valueOnly && root.equals(valueOnly.root);
    }

    @Override
    public int hashCode() {
        return root.hashCode();
    }

    @Override
    public String toString() {
        return toJson();
    }
}
