package org.eclipse.slm.aas.clients.core.valueonly;

import org.eclipse.digitaltwin.aas4j.v3.model.DataTypeDefXsd;
import org.eclipse.slm.aas.clients.core.http.AasJson;

import java.math.BigDecimal;
import java.util.EnumSet;
import java.util.Set;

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
     * exponent such as {@code 1E+300}); text is taken as it is after checking that it is
     * valid for numeric and boolean types (servers such as BaSyx send every value as a string).
     *
     * @throws ValueOnlyMappingException if the JSON type or the value does not fit {@code type}
     */
    static String fromJson(ValueNode node, DataTypeDefXsd type, IdShortPath path, String what) {
        return switch (node) {
            case ValueNode.NullValue ignored -> null;
            case ValueNode.TextValue text -> {
                if (type == DataTypeDefXsd.BOOLEAN) {
                    toJson(text.value(), type, path, what);
                } else if (isNumeric(type) && !isSpecialFloat(text.value(), type)) {
                    parseNumber(text.value(), type, path, what);
                }
                yield text.value();
            }
            case ValueNode.NumberValue number -> {
                if (!isNumeric(type)) {
                    throw mismatch(path, what, "a number", type);
                }
                if (INTEGERS.contains(type)) {
                    try {
                        yield number.value().toBigIntegerExact().toString();
                    } catch (ArithmeticException e) {
                        throw new ValueOnlyMappingException(path.toString(),
                                what + " " + number.value() + " is not an integer, but valueType is " + name(type));
                    }
                }
                // xs:decimal has no exponent form; xs:double/xs:float keep large exponents short (1E+300)
                yield type == DataTypeDefXsd.DECIMAL ? number.value().toPlainString() : number.value().toString();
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

    private static BigDecimal parseNumber(String lexical, DataTypeDefXsd type, IdShortPath path, String what) {
        if (isSpecialFloat(lexical, type)) {
            throw new ValueOnlyMappingException(path.toString(), what + " '" + lexical
                    + "' cannot be written as a JSON number (INF, -INF and NaN have no JSON form)");
        }
        BigDecimal number;
        try {
            number = new BigDecimal(lexical.trim());
        } catch (NumberFormatException e) {
            throw new ValueOnlyMappingException(path.toString(),
                    what + " '" + lexical + "' is not a valid " + name(type), e);
        }
        if (INTEGERS.contains(type)) {
            try {
                number.toBigIntegerExact();
            } catch (ArithmeticException e) {
                throw new ValueOnlyMappingException(path.toString(),
                        what + " '" + lexical + "' is not a valid " + name(type), e);
            }
        }
        return number;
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
