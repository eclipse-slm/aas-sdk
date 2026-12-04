package org.eclipse.slm.aas.clients.core.valueonly;

import com.fasterxml.jackson.core.JsonGenerator;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.DeserializationContext;
import com.fasterxml.jackson.databind.JsonMappingException;
import com.fasterxml.jackson.databind.SerializerProvider;
import com.fasterxml.jackson.databind.deser.std.StdDeserializer;
import com.fasterxml.jackson.databind.module.SimpleModule;
import com.fasterxml.jackson.databind.ser.std.StdSerializer;

import java.io.IOException;

/**
 * Jackson module for {@link ValueOnly} and {@link ValueNode} (and each {@code ValueNode} subtype) as fields of
 * DTOs, using the exact streaming codec {@link ValueJson}: numbers stay exact {@code BigDecimal}s, duplicate
 * keys are rejected, and the JSON written is the same as {@code toJson()}.
 *
 * <p>JSON {@code null} gives {@code ValueOnly.of(NullValue)} for a {@code ValueOnly} and {@link ValueNode.NullValue}
 * for a {@code ValueNode}, like the {@code $value} body {@code null}; a missing property stays {@code null}.
 */
final class ValueOnlyJsonModule extends SimpleModule {

    ValueOnlyJsonModule() {
        super("ValueOnlyJsonModule");
        addSerializer(ValueOnly.class, new ValueOnlyBodySerializer());
        addSerializer(ValueNode.class, new NodeSerializer());
        addDeserializer(ValueOnly.class, new ValueOnlyDeserializer());
        addNodeDeserializer(ValueNode.class);
        addNodeDeserializer(ValueNode.ObjectValue.class);
        addNodeDeserializer(ValueNode.ListValue.class);
        addNodeDeserializer(ValueNode.ScalarValue.class);
        addNodeDeserializer(ValueNode.TextValue.class);
        addNodeDeserializer(ValueNode.NumberValue.class);
        addNodeDeserializer(ValueNode.BooleanValue.class);
        addNodeDeserializer(ValueNode.NullValue.class);
    }

    private <T extends ValueNode> void addNodeDeserializer(Class<T> type) {
        addDeserializer(type, new NodeDeserializer<>(type));
    }

    private static ValueNode read(JsonParser parser) throws IOException {
        try {
            return ValueJson.read(parser, parser.currentToken());
        } catch (IllegalArgumentException e) {
            throw JsonMappingException.from(parser, e.getMessage(), e);
        }
    }

    private static final class ValueOnlyBodySerializer extends StdSerializer<ValueOnly> {
        ValueOnlyBodySerializer() {
            super(ValueOnly.class);
        }

        @Override
        public void serialize(ValueOnly value, JsonGenerator generator, SerializerProvider provider)
                throws IOException {
            ValueJson.write(generator, value.root());
        }
    }

    private static final class NodeSerializer extends StdSerializer<ValueNode> {
        NodeSerializer() {
            super(ValueNode.class);
        }

        @Override
        public void serialize(ValueNode value, JsonGenerator generator, SerializerProvider provider)
                throws IOException {
            ValueJson.write(generator, value);
        }
    }

    private static final class ValueOnlyDeserializer extends StdDeserializer<ValueOnly> {
        ValueOnlyDeserializer() {
            super(ValueOnly.class);
        }

        @Override
        public ValueOnly deserialize(JsonParser parser, DeserializationContext context) throws IOException {
            return ValueOnly.of(read(parser));
        }

        @Override
        public ValueOnly getNullValue(DeserializationContext context) {
            return ValueOnly.of(ValueNode.nullValue());
        }

        @Override
        public Object getAbsentValue(DeserializationContext context) {
            return null;
        }
    }

    private static final class NodeDeserializer<T extends ValueNode> extends StdDeserializer<T> {
        private final Class<T> type;

        NodeDeserializer(Class<T> type) {
            super(type);
            this.type = type;
        }

        @Override
        public T deserialize(JsonParser parser, DeserializationContext context) throws IOException {
            var node = read(parser);
            if (!type.isInstance(node)) {
                return context.reportInputMismatch(this, "Expected a %s, got %s", type.getSimpleName(),
                        node.getClass().getSimpleName());
            }
            return type.cast(node);
        }

        @Override
        public T getNullValue(DeserializationContext context) {
            return type.isInstance(ValueNode.nullValue()) ? type.cast(ValueNode.nullValue()) : null;
        }

        @Override
        public Object getAbsentValue(DeserializationContext context) {
            return null;
        }
    }
}
