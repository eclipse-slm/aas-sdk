package org.eclipse.slm.aas.clients.core.valueonly;

import com.fasterxml.jackson.core.JsonFactory;
import com.fasterxml.jackson.core.JsonGenerator;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.JsonToken;

import java.io.IOException;
import java.io.StringWriter;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;

/**
 * Streaming JSON codec for {@link ValueNode}. Numbers keep their exact decimal value ({@code 100000.00}
 * stays {@code 100000.00}, big integers stay exact), duplicate object keys are rejected, and numbers are
 * written in plain notation unless that needs more than {@value #MAX_PLAIN_PADDING} padding zeros
 * ({@code 1E+999} stays {@code 1E+999}).
 *
 * <p>Limits against hostile input: Jackson's defaults (nesting depth 1000 for this Jackson version, number
 * length 1000 characters) and {@value #MAX_NUMBER_SCALE} for the decimal exponent of a number (its
 * {@link BigDecimal#scale()}): {@code 1e100000000} would otherwise make {@code toBigIntegerExact()} or
 * {@code toPlainString()} run for minutes.
 */
final class ValueJson {

    /** Largest accepted {@code abs(BigDecimal.scale())} of a number. */
    static final int MAX_NUMBER_SCALE = 1000;

    /** Longest accepted text that is parsed as a number (the same limit Jackson applies to JSON numbers). */
    static final int MAX_NUMBER_LENGTH = 1000;

    /** Numbers whose plain form needs more padding zeros than this are written with an exponent. */
    static final int MAX_PLAIN_PADDING = 100;

    private static final JsonFactory FACTORY = JsonFactory.builder().build();

    private ValueJson() {
    }

    static ValueNode parse(String json) {
        if (json == null) {
            throw new IllegalArgumentException("Invalid ValueOnly JSON: null");
        }
        try (var parser = FACTORY.createParser(json)) {
            var first = parser.nextToken();
            if (first == null) {
                throw new IllegalArgumentException("Invalid ValueOnly JSON: empty document");
            }
            var node = read(parser, first);
            if (parser.nextToken() != null) {
                throw new IllegalArgumentException("Invalid ValueOnly JSON: trailing content after the root value");
            }
            return node;
        } catch (JsonProcessingException e) {
            throw new IllegalArgumentException("Invalid ValueOnly JSON: " + e.getOriginalMessage(), e);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /**
     * Reads the value that starts at {@code token} (the parser's current token). Also used by the Jackson
     * module, where the parser may be a {@code TokenBuffer}: floats are read with
     * {@link JsonParser#getDecimalValue()}, which stays exact for buffered tokens too.
     *
     * @throws IllegalArgumentException for duplicate keys or numbers out of range
     */
    static ValueNode read(JsonParser parser, JsonToken token) throws IOException {
        return switch (token) {
            case START_OBJECT -> {
                var members = new LinkedHashMap<String, ValueNode>();
                for (var next = parser.nextToken(); next != JsonToken.END_OBJECT; next = parser.nextToken()) {
                    var key = parser.currentName();
                    if (members.containsKey(key)) {
                        throw new IllegalArgumentException("Invalid ValueOnly JSON: duplicate key '" + key + "'");
                    }
                    members.put(key, read(parser, parser.nextToken()));
                }
                yield new ValueNode.ObjectValue(members);
            }
            case START_ARRAY -> {
                var items = new ArrayList<ValueNode>();
                for (var next = parser.nextToken(); next != JsonToken.END_ARRAY; next = parser.nextToken()) {
                    items.add(read(parser, next));
                }
                yield new ValueNode.ListValue(items);
            }
            case VALUE_STRING -> new ValueNode.TextValue(parser.getText());
            case VALUE_NUMBER_INT -> new ValueNode.NumberValue(new BigDecimal(parser.getBigIntegerValue()));
            case VALUE_NUMBER_FLOAT -> {
                var number = parser.getDecimalValue();
                if (!hasBoundedScale(number)) {
                    throw new IllegalArgumentException("Invalid ValueOnly JSON: " + scaleProblem(number));
                }
                yield new ValueNode.NumberValue(number);
            }
            case VALUE_TRUE -> new ValueNode.BooleanValue(true);
            case VALUE_FALSE -> new ValueNode.BooleanValue(false);
            case VALUE_NULL -> ValueNode.NullValue.INSTANCE;
            default -> throw new IllegalArgumentException("Invalid ValueOnly JSON: unexpected token " + token);
        };
    }

    static String write(ValueNode node) {
        var out = new StringWriter();
        try (var generator = FACTORY.createGenerator(out)) {
            write(generator, node);
        } catch (IOException e) {
            throw new IllegalStateException("Cannot write ValueOnly JSON: " + e.getMessage(), e);
        }
        return out.toString();
    }

    /** {@code true} if the decimal exponent of {@code number} is within {@link #MAX_NUMBER_SCALE}. */
    static boolean hasBoundedScale(BigDecimal number) {
        return Math.abs((long) number.scale()) <= MAX_NUMBER_SCALE;
    }

    /** Short description of a number whose exponent is too large; never builds its plain form. */
    static String scaleProblem(BigDecimal number) {
        return "number exponent out of range (" + abbreviate(number.toString())
                + "; at most " + MAX_NUMBER_SCALE + " decimal places or trailing zeros are supported)";
    }

    /**
     * Parses a number written as text, after checking its length and exponent so that hostile input cannot
     * make later conversions slow.
     *
     * @throws IllegalArgumentException      if the text is longer than {@link #MAX_NUMBER_LENGTH} or the
     *                                       exponent is out of range
     * @throws NumberFormatException         if the text is not a {@link BigDecimal}
     */
    static BigDecimal parseBoundedDecimal(String text) {
        if (text.length() > MAX_NUMBER_LENGTH) {
            throw new IllegalArgumentException("number text too long (" + text.length()
                    + " characters, at most " + MAX_NUMBER_LENGTH + ")");
        }
        var number = new BigDecimal(text);
        if (!hasBoundedScale(number)) {
            throw new IllegalArgumentException(scaleProblem(number));
        }
        return number;
    }

    /** JSON text of a number: plain unless that needs more than {@link #MAX_PLAIN_PADDING} padding zeros. */
    static String numberText(BigDecimal number) {
        var scale = (long) number.scale();
        var padding = scale < 0 ? -scale : Math.max(0, scale - number.precision());
        return padding <= MAX_PLAIN_PADDING ? number.toPlainString() : number.toString();
    }

    private static String abbreviate(String text) {
        return text.length() <= 40 ? text : text.substring(0, 37) + "...";
    }

    /** Writes {@code node} with {@code generator}; also used by the Jackson module. */
    static void write(JsonGenerator generator, ValueNode node) throws IOException {
        switch (node) {
            case ValueNode.ObjectValue object -> {
                generator.writeStartObject();
                for (var member : object.members().entrySet()) {
                    generator.writeFieldName(member.getKey());
                    write(generator, member.getValue());
                }
                generator.writeEndObject();
            }
            case ValueNode.ListValue list -> {
                generator.writeStartArray();
                for (var item : list.items()) {
                    write(generator, item);
                }
                generator.writeEndArray();
            }
            case ValueNode.TextValue text -> generator.writeString(text.value());
            case ValueNode.NumberValue number -> generator.writeNumber(numberText(number.value()));
            case ValueNode.BooleanValue bool -> generator.writeBoolean(bool.value());
            case ValueNode.NullValue ignored -> generator.writeNull();
        }
    }
}
