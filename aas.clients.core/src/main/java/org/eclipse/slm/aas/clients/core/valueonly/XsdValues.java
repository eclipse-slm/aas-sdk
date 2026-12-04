package org.eclipse.slm.aas.clients.core.valueonly;

import org.eclipse.digitaltwin.aas4j.v3.model.DataTypeDefXsd;
import org.eclipse.slm.aas.clients.core.http.AasJson;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Converts between the lexical {@code xs:} value of a Property or Range (aas4j keeps it as a string) and its
 * ValueOnly JSON type (IDTA-01001 "Data type to value mapping"): numeric types become JSON numbers,
 * {@code xs:boolean} a JSON boolean, everything else (dates, durations, binary, URIs, strings) a JSON string.
 */
final class XsdValues {

    private static final Set<DataTypeDefXsd> INTEGERS = EnumSet.of(
            DataTypeDefXsd.INTEGER, DataTypeDefXsd.LONG, DataTypeDefXsd.INT, DataTypeDefXsd.SHORT,
            DataTypeDefXsd.BYTE, DataTypeDefXsd.UNSIGNED_LONG, DataTypeDefXsd.UNSIGNED_INT,
            DataTypeDefXsd.UNSIGNED_SHORT, DataTypeDefXsd.UNSIGNED_BYTE, DataTypeDefXsd.POSITIVE_INTEGER,
            DataTypeDefXsd.NON_NEGATIVE_INTEGER, DataTypeDefXsd.NEGATIVE_INTEGER,
            DataTypeDefXsd.NON_POSITIVE_INTEGER);

    private static final Set<DataTypeDefXsd> FLOATING = EnumSet.of(DataTypeDefXsd.DOUBLE, DataTypeDefXsd.FLOAT);

    /** Lexical space of {@code xs:integer} and its derived types (XSD 1.1 Part 2, 3.4.13). */
    private static final Pattern INTEGER_LEXICAL = Pattern.compile("[+-]?[0-9]+");

    /** Lexical space of {@code xs:decimal} (XSD 1.1 Part 2, 3.3.3): no exponent. */
    private static final Pattern DECIMAL_LEXICAL = Pattern.compile("[+-]?([0-9]+(\\.[0-9]*)?|\\.[0-9]+)");

    /** Value space {@code [min, max]} of the derived integer types; {@code null} means unbounded. */
    private static final Map<DataTypeDefXsd, BigInteger[]> INTEGER_RANGES = new EnumMap<>(DataTypeDefXsd.class);

    static {
        range(DataTypeDefXsd.BYTE, Byte.MIN_VALUE, Byte.MAX_VALUE);
        range(DataTypeDefXsd.SHORT, Short.MIN_VALUE, Short.MAX_VALUE);
        range(DataTypeDefXsd.INT, Integer.MIN_VALUE, Integer.MAX_VALUE);
        range(DataTypeDefXsd.LONG, Long.MIN_VALUE, Long.MAX_VALUE);
        range(DataTypeDefXsd.UNSIGNED_BYTE, 0, 255);
        range(DataTypeDefXsd.UNSIGNED_SHORT, 0, 65_535);
        range(DataTypeDefXsd.UNSIGNED_INT, 0, 4_294_967_295L);
        INTEGER_RANGES.put(DataTypeDefXsd.UNSIGNED_LONG,
                new BigInteger[]{BigInteger.ZERO, new BigInteger("18446744073709551615")});
        INTEGER_RANGES.put(DataTypeDefXsd.POSITIVE_INTEGER, new BigInteger[]{BigInteger.ONE, null});
        INTEGER_RANGES.put(DataTypeDefXsd.NON_NEGATIVE_INTEGER, new BigInteger[]{BigInteger.ZERO, null});
        INTEGER_RANGES.put(DataTypeDefXsd.NEGATIVE_INTEGER, new BigInteger[]{null, BigInteger.ONE.negate()});
        INTEGER_RANGES.put(DataTypeDefXsd.NON_POSITIVE_INTEGER, new BigInteger[]{null, BigInteger.ZERO});
    }

    private static void range(DataTypeDefXsd type, long min, long max) {
        INTEGER_RANGES.put(type, new BigInteger[]{BigInteger.valueOf(min), BigInteger.valueOf(max)});
    }

    private XsdValues() {
    }

    static boolean isNumeric(DataTypeDefXsd type) {
        return type == DataTypeDefXsd.DECIMAL || INTEGERS.contains(type) || FLOATING.contains(type);
    }

    /**
     * JSON value for a lexical value; {@code null} gives {@link ValueNode.NullValue}.
     *
     * @throws ValueOnlyMappingException if a numeric or boolean value is not valid for {@code type}
     */
    static ValueNode toJson(String lexical, DataTypeDefXsd type, IdShortPath path, String what) {
        if (lexical == null) {
            return ValueNode.nullValue();
        }
        if (type == DataTypeDefXsd.BOOLEAN) {
            return switch (lexical.trim()) {
                case "true", "1" -> ValueNode.bool(true);
                case "false", "0" -> ValueNode.bool(false);
                default -> throw new ValueOnlyMappingException(path.toString(),
                        what + " '" + lexical + "' is not a valid xs:boolean");
            };
        }
        if (isNumeric(type)) {
            return ValueNode.number(parseNumber(lexical, type, path, what));
        }
        return ValueNode.text(lexical);
    }

    /**
     * Lexical value for a JSON value; {@link ValueNode.NullValue} gives {@code null}. Numbers become their
     * decimal form ({@code 5000}, {@code 100000.00}; {@code xs:double} and {@code xs:float} may use an
     * exponent such as {@code 1E+300}). For integer types JSON numbers are accepted if integral
     * ({@code 5000}, {@code 5E+3} and {@code 5000.0} give {@code 5000}; {@code 5000.5} is rejected) and within
     * the range of the type. Text is accepted for every type (servers such as BaSyx send every value as a
     * string); for numeric and boolean types it must use the {@code xs:} lexical form (so {@code "5000.0"} is
     * not a valid {@code xs:int}) and is returned trimmed.
     *
     * @throws ValueOnlyMappingException if the JSON type or the value does not fit {@code type}
     */
    static String fromJson(ValueNode node, DataTypeDefXsd type, IdShortPath path, String what) {
        return switch (node) {
            case ValueNode.NullValue ignored -> null;
            case ValueNode.TextValue text -> {
                if (type == DataTypeDefXsd.BOOLEAN) {
                    toJson(text.value(), type, path, what);
                    yield text.value().trim();
                }
                if (isNumeric(type)) {
                    if (!isSpecialFloat(text.value(), type)) {
                        parseNumber(text.value(), type, path, what);
                    }
                    yield text.value().trim();
                }
                yield text.value();
            }
            case ValueNode.NumberValue number -> {
                if (!isNumeric(type)) {
                    throw mismatch(path, what, "a number", type);
                }
                var value = number.value();
                if (INTEGERS.contains(type)) {
                    // the scale is bounded (NumberValue), so stripTrailingZeros and toBigIntegerExact stay cheap
                    if (value.stripTrailingZeros().scale() > 0) {
                        throw new ValueOnlyMappingException(path.toString(),
                                what + " " + value + " is not an integer, but valueType is " + name(type));
                    }
                    var integer = value.toBigIntegerExact();
                    checkRange(integer, value.toString(), type, path, what);
                    yield integer.toString();
                }
                // xs:decimal has no exponent form; xs:double/xs:float keep large exponents short (1E+300)
                yield type == DataTypeDefXsd.DECIMAL ? value.toPlainString() : value.toString();
            }
            case ValueNode.BooleanValue bool -> {
                if (type != DataTypeDefXsd.BOOLEAN) {
                    throw mismatch(path, what, "a boolean", type);
                }
                yield Boolean.toString(bool.value());
            }
            case ValueNode.ObjectValue ignored -> throw mismatch(path, what, "an object", type);
            case ValueNode.ListValue ignored -> throw mismatch(path, what, "a list", type);
        };
    }

    /**
     * Number of a numeric lexical value. Integer types must match {@code [+-]?[0-9]+} and lie in the range of
     * the type, {@code xs:decimal} must match {@code [+-]?([0-9]+(\.[0-9]*)?|\.[0-9]+)}; {@code xs:double}
     * and {@code xs:float} accept everything {@link BigDecimal} accepts (INF and NaN are handled by the
     * caller). Long texts and huge exponents are rejected before any expensive conversion.
     */
    private static BigDecimal parseNumber(String lexical, DataTypeDefXsd type, IdShortPath path, String what) {
        if (isSpecialFloat(lexical, type)) {
            throw new ValueOnlyMappingException(path.toString(), what + " '" + lexical
                    + "' cannot be written as a JSON number (INF, -INF and NaN have no JSON form)");
        }
        var trimmed = lexical.trim();
        if (trimmed.length() > ValueJson.MAX_NUMBER_LENGTH) {
            throw new ValueOnlyMappingException(path.toString(), what + " is too long for a number ("
                    + trimmed.length() + " characters, at most " + ValueJson.MAX_NUMBER_LENGTH + ")");
        }
        if (INTEGERS.contains(type)) {
            if (!INTEGER_LEXICAL.matcher(trimmed).matches()) {
                throw invalid(path, what, lexical, type, null);
            }
            var integer = new BigInteger(trimmed);
            checkRange(integer, lexical, type, path, what);
            return new BigDecimal(integer);
        }
        if (type == DataTypeDefXsd.DECIMAL && !DECIMAL_LEXICAL.matcher(trimmed).matches()) {
            throw invalid(path, what, lexical, type, null);
        }
        BigDecimal number;
        try {
            number = new BigDecimal(trimmed);
        } catch (NumberFormatException e) {
            throw invalid(path, what, lexical, type, e);
        }
        if (!ValueJson.hasBoundedScale(number)) {
            throw new ValueOnlyMappingException(path.toString(), what + " is not supported: "
                    + ValueJson.scaleProblem(number));
        }
        return number;
    }

    private static void checkRange(BigInteger value, String shown, DataTypeDefXsd type, IdShortPath path,
                                   String what) {
        var range = INTEGER_RANGES.get(type);
        if (range == null) {
            return;
        }
        if ((range[0] != null && value.compareTo(range[0]) < 0) || (range[1] != null && value.compareTo(range[1]) > 0)) {
            throw new ValueOnlyMappingException(path.toString(), what + " '" + shown + "' is out of range for "
                    + name(type) + " [" + (range[0] == null ? "*" : range[0]) + ", "
                    + (range[1] == null ? "*" : range[1]) + "]");
        }
    }

    private static ValueOnlyMappingException invalid(IdShortPath path, String what, String lexical,
                                                     DataTypeDefXsd type, Throwable cause) {
        return new ValueOnlyMappingException(path.toString(),
                what + " '" + lexical + "' is not a valid " + name(type), cause);
    }

    private static boolean isSpecialFloat(String lexical, DataTypeDefXsd type) {
        if (!FLOATING.contains(type)) {
            return false;
        }
        var trimmed = lexical.trim();
        return trimmed.equals("INF") || trimmed.equals("-INF") || trimmed.equals("+INF") || trimmed.equals("NaN");
    }

    private static ValueOnlyMappingException mismatch(IdShortPath path, String what, String found,
                                                      DataTypeDefXsd type) {
        return new ValueOnlyMappingException(path.toString(),
                what + " is " + found + ", which does not fit valueType " + name(type));
    }

    /** Spec spelling, e.g. {@code xs:dateTime}. */
    static String name(DataTypeDefXsd type) {
        return type == null ? "(none)" : AasJson.mapper().convertValue(type, String.class);
    }
}
