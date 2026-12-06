package org.eclipse.slm.aas.core.valueonly;

import tools.jackson.core.JsonGenerator;
import tools.jackson.core.JsonParser;
import tools.jackson.databind.DeserializationContext;
import tools.jackson.databind.DatabindException;
import tools.jackson.databind.SerializationContext;
import tools.jackson.databind.deser.std.StdDeserializer;
import tools.jackson.databind.module.SimpleModule;
import tools.jackson.databind.ser.std.StdSerializer;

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

    private static ValueNode read(JsonParser parser) {
        try {
            return ValueJson.read(parser, parser.currentToken());
        } catch (IllegalArgumentException e) {
            throw DatabindException.from(parser, e.getMessage(), e);
        }
    }

    private static final class ValueOnlyBodySerializer extends StdSerializer<ValueOnly> {
        ValueOnlyBodySerializer() {
            super(ValueOnly.class);
        }

        @Override
        public void serialize(ValueOnly value, JsonGenerator generator, SerializationContext provider) {
            ValueJson.write(generator, value.root());
        }
    }

    private static final class NodeSerializer extends StdSerializer<ValueNode> {
        NodeSerializer() {
            super(ValueNode.class);
        }

        @Override
        public void serialize(ValueNode value, JsonGenerator generator, SerializationContext provider) {
            ValueJson.write(generator, value);
        }
    }

    private static final class ValueOnlyDeserializer extends StdDeserializer<ValueOnly> {
        ValueOnlyDeserializer() {
            super(ValueOnly.class);
        }

        @Override
        public ValueOnly deserialize(JsonParser parser, DeserializationContext context) {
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
        public T deserialize(JsonParser parser, DeserializationContext context) {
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
