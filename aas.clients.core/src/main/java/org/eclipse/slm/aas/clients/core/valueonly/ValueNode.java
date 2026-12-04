package org.eclipse.slm.aas.clients.core.valueonly;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Optional;

/**
 * Immutable JSON-like tree of a ValueOnly payload (IDTA-01001 "Format Value"). It is either an
 * {@link ObjectValue}, a {@link ListValue}, a scalar ({@link TextValue}, {@link NumberValue},
 * {@link BooleanValue}) or {@link NullValue}.
 *
 * <p>The tree does not know the AAS model: {@code {"min":1,"max":2}} is just an object with two members,
 * whether it came from a Range or from a collection with two properties. Use {@link ValueOnlyMapper} with
 * a reference model to get typed aas4j elements.
 *
 * <p>{@link #get(String)}, {@link #find(String)} and {@link #has(String)} take a single member key, not an
 * idShort path: {@code node.get("a.b")} looks up the member named {@code a.b}. To navigate by idShort path
 * ({@code "a.b[0].c"}) use {@link ValueOnly#get(String)} and {@link ValueOnly#find(String)}.
 *
 * <p>The scalar accessors are lenient where servers differ: {@link #asInt()}, {@link #asLong()},
 * {@link #asDecimal()}, {@link #asDouble()} and {@link #asBoolean()} also parse a {@link TextValue},
 * because some servers (e.g. BaSyx 2.0.0-milestone-15) send every property value as a JSON string.
 */
public sealed interface ValueNode
        permits ValueNode.ObjectValue, ValueNode.ListValue, ValueNode.ScalarValue, ValueNode.NullValue {

    /** Parses a JSON document (any JSON value, also a bare scalar such as {@code 5000}). */
    static ValueNode parse(String json) {
        return ValueJson.parse(json);
    }

    static TextValue text(String value) {
        return new TextValue(value);
    }

    static NumberValue number(BigDecimal value) {
        return new NumberValue(value);
    }

    static NumberValue number(long value) {
        return new NumberValue(BigDecimal.valueOf(value));
    }

    static BooleanValue bool(boolean value) {
        return new BooleanValue(value);
    }

    static NullValue nullValue() {
        return NullValue.INSTANCE;
    }

    /** Object whose members keep the iteration order of {@code members}. */
    static ObjectValue object(Map<String, ? extends ValueNode> members) {
        Objects.requireNonNull(members, "members");
        return new ObjectValue(new LinkedHashMap<>(members));
    }

    static ListValue list(List<? extends ValueNode> items) {
        Objects.requireNonNull(items, "items");
        return new ListValue(List.copyOf(items));
    }

    /** Compact JSON. {@code ValueNode.parse(node.toJson())} equals {@code node}. */
    default String toJson() {
        return ValueJson.write(this);
    }

    default boolean isObject() {
        return this instanceof ObjectValue;
    }

    default boolean isList() {
        return this instanceof ListValue;
    }

    default boolean isScalar() {
        return this instanceof ScalarValue;
    }

    default boolean isText() {
        return this instanceof TextValue;
    }

    default boolean isNumber() {
        return this instanceof NumberValue;
    }

    default boolean isBoolean() {
        return this instanceof BooleanValue;
    }

    default boolean isNull() {
        return this instanceof NullValue;
    }

    /**
     * Member of an object. {@code key} is a single member key, not an idShort path; see
     * {@link ValueOnly#get(String)} for paths.
     *
     * @throws IllegalStateException  if this node is not an object
     * @throws NoSuchElementException if the object has no member {@code key}
     */
    default ValueNode get(String key) {
        Objects.requireNonNull(key, "key");
        if (!(this instanceof ObjectValue)) {
            throw new IllegalStateException("Not an object: " + abbreviated());
        }
        var node = find(key).orElse(null);
        if (node == null) {
            throw new NoSuchElementException("No member '" + key + "' in " + abbreviated());
        }
        return node;
    }

    /**
     * Member of an object, or empty if there is none or this node is not an object (like
     * {@link ValueOnly#find(String)}). {@code key} is a single member key, not an idShort path; see
     * {@link ValueOnly#find(String)} for paths.
     */
    default Optional<ValueNode> find(String key) {
        Objects.requireNonNull(key, "key");
        return this instanceof ObjectValue object ? Optional.ofNullable(object.members().get(key)) : Optional.empty();
    }

    /** {@code true} if this is an object with a member {@code key}; {@code false} for every other node. */
    default boolean has(String key) {
        Objects.requireNonNull(key, "key");
        return this instanceof ObjectValue object && object.members().containsKey(key);
    }

    /**
     * Item of a list.
     *
     * @throws IllegalStateException  if this node is not a list
     * @throws NoSuchElementException if {@code index} is out of range
     */
    default ValueNode get(int index) {
        if (this instanceof ListValue list) {
            if (index < 0 || index >= list.items().size()) {
                throw new NoSuchElementException("No index " + index + " in list of size " + list.items().size());
            }
            return list.items().get(index);
        }
        throw new IllegalStateException("Not a list: " + abbreviated());
    }

    /** Number of members of an object or items of a list; 0 for scalars and null. */
    default int size() {
        return switch (this) {
            case ObjectValue object -> object.members().size();
            case ListValue list -> list.items().size();
            default -> 0;
        };
    }

    /**
     * Text of a scalar: the string itself, the plain number ({@code 100000.00}) or {@code true}/{@code false};
     * {@code null} for {@link NullValue}.
     *
     * @throws IllegalStateException for objects and lists
     */
    default String asText() {
        return switch (this) {
            case TextValue text -> text.value();
            case NumberValue number -> number.value().toPlainString();
            case BooleanValue bool -> Boolean.toString(bool.value());
            case NullValue ignored -> null;
            default -> throw new IllegalStateException("Not a scalar: " + abbreviated());
        };
    }

    /**
     * Exact decimal value of a number, or of a text that is a decimal number.
     *
     * @throws IllegalStateException    if this node is neither
     * @throws IllegalArgumentException if the text is longer than 1000 characters or its decimal exponent is
     *                                  beyond ±1000 (the limits of {@link NumberValue})
     */
    default BigDecimal asDecimal() {
        if (this instanceof NumberValue number) {
            return number.value();
        }
        if (this instanceof TextValue text) {
            try {
                return ValueJson.parseBoundedDecimal(text.value().trim());
            } catch (NumberFormatException e) {
                throw new IllegalStateException("Not a number: " + abbreviated(), e);
            }
        }
        throw new IllegalStateException("Not a number: " + abbreviated());
    }

    /** @throws IllegalStateException if this node is no integral number or does not fit into an {@code int} */
    default int asInt() {
        try {
            return asDecimal().intValueExact();
        } catch (ArithmeticException e) {
            throw new IllegalStateException("Not an int: " + abbreviated(), e);
        }
    }

    /** @throws IllegalStateException if this node is no integral number or does not fit into a {@code long} */
    default long asLong() {
        try {
            return asDecimal().longValueExact();
        } catch (ArithmeticException e) {
            throw new IllegalStateException("Not a long: " + abbreviated(), e);
        }
    }

    /**
     * @throws IllegalStateException    if this node is no integral number
     * @throws IllegalArgumentException for a text number beyond the limits of {@link #asDecimal()}
     */
    default BigInteger asBigInteger() {
        try {
            return asDecimal().toBigIntegerExact();
        } catch (ArithmeticException e) {
            throw new IllegalStateException("Not an integer: " + abbreviated(), e);
        }
    }

    /**
     * The number as a {@code double}; the texts {@code INF}, {@code +INF}, {@code -INF} and {@code NaN} (the
     * {@code xs:double} special values) give the matching {@link Double} constants.
     *
     * @throws IllegalStateException if this node is not a number
     */
    default double asDouble() {
        if (this instanceof TextValue text) {
            switch (text.value().trim()) {
                case "INF", "+INF" -> {
                    return Double.POSITIVE_INFINITY;
                }
                case "-INF" -> {
                    return Double.NEGATIVE_INFINITY;
                }
                case "NaN" -> {
                    return Double.NaN;
                }
                default -> {
                }
            }
        }
        return asDecimal().doubleValue();
    }

    /**
     * A boolean, or a text {@code true}/{@code false}/{@code 1}/{@code 0} (the {@code xs:boolean} lexical forms).
     *
     * @throws IllegalStateException otherwise
     */
    default boolean asBoolean() {
        if (this instanceof BooleanValue bool) {
            return bool.value();
        }
        if (this instanceof TextValue text) {
            switch (text.value().trim()) {
                case "true", "1" -> {
                    return true;
                }
                case "false", "0" -> {
                    return false;
                }
                default -> {
                }
            }
        }
        throw new IllegalStateException("Not a boolean: " + abbreviated());
    }

    private String abbreviated() {
        var json = toJson();
        return json.length() <= 80 ? json : json.substring(0, 77) + "...";
    }

    /** JSON object; member order is kept, equality ignores it. */
    record ObjectValue(Map<String, ValueNode> members) implements ValueNode {
        public ObjectValue {
            Objects.requireNonNull(members, "members");
            var copy = new LinkedHashMap<String, ValueNode>();
            members.forEach((key, value) -> copy.put(
                    Objects.requireNonNull(key, "member key"),
                    Objects.requireNonNull(value, () -> "value of member '" + key + "' (use NullValue)")));
            members = Collections.unmodifiableMap(copy);
        }

        @Override
        public String toString() {
            return toJson();
        }
    }

    /** JSON array. */
    record ListValue(List<ValueNode> items) implements ValueNode {
        public ListValue {
            items = List.copyOf(Objects.requireNonNull(items, "items"));
        }

        @Override
        public String toString() {
            return toJson();
        }
    }

    /** A JSON string, number or boolean. */
    sealed interface ScalarValue extends ValueNode permits TextValue, NumberValue, BooleanValue {
    }

    record TextValue(String value) implements ScalarValue {
        public TextValue {
            Objects.requireNonNull(value, "value");
        }

        @Override
        public String toString() {
            return toJson();
        }
    }

    /**
     * JSON number with its exact decimal value; {@code 1.0} equals {@code 1.00}. The decimal exponent is limited
     * to ±1000 ({@code abs(value.scale()) <= 1000}, e.g. {@code 1E+1000} or {@code 1E-1000}), so that
     * conversions such as {@link #asBigInteger()} stay fast for hostile input.
     *
     * @throws IllegalArgumentException if the exponent is out of range
     */
    record NumberValue(BigDecimal value) implements ScalarValue {
        public NumberValue {
            Objects.requireNonNull(value, "value");
            if (!ValueJson.hasBoundedScale(value)) {
                throw new IllegalArgumentException("Invalid number: " + ValueJson.scaleProblem(value));
            }
        }

        @Override
        public boolean equals(Object other) {
            return other instanceof NumberValue number && value.compareTo(number.value) == 0;
        }

        @Override
        public int hashCode() {
            return value.stripTrailingZeros().hashCode();
        }

        @Override
        public String toString() {
            return toJson();
        }
    }

    record BooleanValue(boolean value) implements ScalarValue {
        @Override
        public String toString() {
            return toJson();
        }
    }

    /** JSON {@code null}. */
    enum NullValue implements ValueNode {
        INSTANCE;

        @Override
        public String toString() {
            return "null";
        }
    }
}
