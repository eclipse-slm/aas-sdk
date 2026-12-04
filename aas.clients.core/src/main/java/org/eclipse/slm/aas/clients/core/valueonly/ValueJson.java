package org.eclipse.slm.aas.clients.core.valueonly;

import com.fasterxml.jackson.core.JsonFactory;
import com.fasterxml.jackson.core.JsonGenerator;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.JsonToken;
import com.fasterxml.jackson.core.StreamWriteFeature;

import java.io.IOException;
import java.io.StringWriter;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;

/**
 * Streaming JSON codec for {@link ValueNode}. Numbers keep their exact decimal value ({@code 100000.00}
 * stays {@code 100000.00}, big integers stay exact), duplicate object keys are rejected, and numbers are
 * written in plain notation.
 */
final class ValueJson {

    private static final JsonFactory FACTORY = JsonFactory.builder()
            .enable(StreamWriteFeature.WRITE_BIGDECIMAL_AS_PLAIN)
            .build();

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

    private static ValueNode read(JsonParser parser, JsonToken token) throws IOException {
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
            case VALUE_NUMBER_FLOAT -> new ValueNode.NumberValue(parser.getDecimalValue());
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
            throw new UncheckedIOException(e);
        }
        return out.toString();
    }

    private static void write(JsonGenerator generator, ValueNode node) throws IOException {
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
            case ValueNode.NumberValue number -> generator.writeNumber(number.value());
            case ValueNode.BooleanValue bool -> generator.writeBoolean(bool.value());
            case ValueNode.NullValue ignored -> generator.writeNull();
        }
    }
}
