package org.eclipse.slm.aas.clients.core.valueonly;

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
        return resolve(path).orElseThrow(() -> new NoSuchElementException(
                "No value at idShort path '" + idShortPath + "'"));
    }

    /**
     * Node at an idShort path, or empty if the path does not exist in this payload.
     *
     * @throws IllegalArgumentException if the path is malformed
     */
    public Optional<ValueNode> find(String idShortPath) {
        return resolve(IdShortPath.parse(idShortPath));
    }

    private Optional<ValueNode> resolve(IdShortPath path) {
        ValueNode current = root;
        for (var segment : path.segments()) {
            switch (segment) {
                case IdShortPath.Key key -> {
                    if (!(current instanceof ValueNode.ObjectValue object) || !object.members().containsKey(key.name())) {
                        return Optional.empty();
                    }
                    current = object.members().get(key.name());
                }
                case IdShortPath.Index index -> {
                    if (!(current instanceof ValueNode.ListValue list) || index.position() >= list.items().size()) {
                        return Optional.empty();
                    }
                    current = list.items().get(index.position());
                }
            }
        }
        return Optional.of(current);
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
