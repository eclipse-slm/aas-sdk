package org.eclipse.slm.aas.clients.core.http;

import org.eclipse.slm.aas.core.http.AasJson;
import com.fasterxml.jackson.annotation.JsonSubTypes;
import com.fasterxml.jackson.annotation.JsonTypeInfo;
import com.fasterxml.jackson.databind.JsonMappingException;
import feign.Request;
import feign.RequestTemplate;
import feign.Response;
import org.eclipse.slm.aas.core.valueonly.ValueNode;
import org.eclipse.slm.aas.core.valueonly.ValueOnly;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** {@link AasJson} (de)serializes {@link ValueOnly} and {@link ValueNode} fields of DTOs exactly. */
class ValueOnlyJacksonTest {

    private static final String BIG = "126789675432332938792837429837429837429";

    record Request1(String name, ValueOnly value) {
    }

    record Nodes(ValueNode any, ValueNode.ObjectValue object, ValueNode.NumberValue number,
                 ValueNode.NullValue none) {
    }

    @JsonTypeInfo(use = JsonTypeInfo.Id.NAME, property = "type")
    @JsonSubTypes(@JsonSubTypes.Type(value = Typed.class, name = "typed"))
    interface Polymorphic {
    }

    /** The type id comes after the value in the tests, so Jackson buffers the value in a TokenBuffer. */
    record Typed(ValueOnly value) implements Polymorphic {
    }

    @Test
    void roundTripsARecordWithAValueOnlyField() throws Exception {
        var json = "{\"name\":\"add\",\"value\":{\"arg1\":100000.00,\"arg2\":" + BIG + ",\"l\":[true,null,\"x\"]}}";

        var dto = AasJson.mapper().readValue(json, Request1.class);

        assertThat(dto.value().get("arg1").asDecimal()).isEqualTo(new BigDecimal("100000.00"))
                .hasToString("100000.00");
        assertThat(dto.value().get("arg2").asBigInteger()).isEqualTo(new BigInteger(BIG));
        assertThat(AasJson.mapper().writeValueAsString(dto)).isEqualTo(json);
    }

    @Test
    void keepsNumbersExactWhenJacksonBuffersTokens() throws Exception {
        var json = "{\"value\":{\"d\":100000.00,\"i\":" + BIG + ",\"f\":0.1000000000000000000001},\"type\":\"typed\"}";

        var dto = (Typed) AasJson.mapper().readValue(json, Polymorphic.class);

        assertThat(dto.value().get("d").asDecimal()).hasToString("100000.00");
        assertThat(dto.value().get("i").asBigInteger()).isEqualTo(new BigInteger(BIG));
        assertThat(dto.value().get("f").asDecimal()).isEqualTo(new BigDecimal("0.1000000000000000000001"));
        assertThat(dto.value().toJson()).isEqualTo("{\"d\":100000.00,\"i\":" + BIG + ",\"f\":0.1000000000000000000001}");
    }

    @Test
    void keepsNumbersExactThroughConvertValue() {
        var value = ValueOnly.parse("{\"d\":100000.00,\"i\":" + BIG + "}");

        var copy = AasJson.mapper().convertValue(new Request1("x", value), Request1.class);

        assertThat(copy.value()).isEqualTo(value);
        assertThat(copy.value().toJson()).isEqualTo(value.toJson());
    }

    @Test
    void rejectsDuplicateKeysInsideAValueOnlyField() {
        assertThatThrownBy(() -> AasJson.mapper().readValue("{\"value\":{\"a\":1,\"a\":2}}", Request1.class))
                .isInstanceOf(JsonMappingException.class)
                .hasRootCauseInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("duplicate key 'a'");
    }

    @Test
    void jsonNullIsANullValueAndAMissingFieldIsNull() throws Exception {
        assertThat(AasJson.mapper().readValue("{\"value\":null}", Request1.class).value())
                .isEqualTo(ValueOnly.of(ValueNode.nullValue()));
        assertThat(AasJson.mapper().readValue("{\"name\":\"x\"}", Request1.class).value()).isNull();
        assertThat(AasJson.mapper().readValue("null", ValueOnly.class)).isEqualTo(ValueOnly.of(ValueNode.nullValue()));
    }

    @Test
    void serializesValueNodesAsTheirJson() throws Exception {
        var object = ValueNode.object(Map.of("a", ValueNode.list(List.of(ValueNode.number(new BigDecimal("1.50"))))));
        var nodes = new Nodes(ValueNode.text("t"), (ValueNode.ObjectValue) object,
                ValueNode.number(new BigDecimal("100000.00")), ValueNode.nullValue());

        var json = AasJson.mapper().writeValueAsString(nodes);

        assertThat(json).isEqualTo(
                "{\"any\":\"t\",\"object\":{\"a\":[1.50]},\"number\":100000.00,\"none\":null}");
        assertThat(AasJson.mapper().writeValueAsString(ValueNode.bool(true))).isEqualTo("true");
        assertThat(AasJson.mapper().readValue(json, Nodes.class)).isEqualTo(nodes);
    }

    @Test
    void rejectsAValueOfTheWrongNodeType() {
        assertThatThrownBy(() -> AasJson.mapper().readValue(
                "{\"object\":[1]}", Nodes.class))
                .isInstanceOf(JsonMappingException.class)
                .hasMessageContaining("ObjectValue");
    }

    @Test
    void encoderAndDecoderRoundTripADtoWithAValueOnlyField() throws Exception {
        var dto = new Request1("add", ValueOnly.parse("{\"arg1\":100000.00,\"arg2\":" + BIG + "}"));
        var template = new RequestTemplate();

        new AasJsonEncoder(AasJson.mapper()).encode(dto, Request1.class, template);
        var body = new String(template.body(), StandardCharsets.UTF_8);
        var decoded = new AasDecoder(AasJson.mapper()).decode(response(body), Request1.class);

        assertThat(body).isEqualTo("{\"name\":\"add\",\"value\":{\"arg1\":100000.00,\"arg2\":" + BIG + "}}");
        assertThat(template.headers()).containsKey("Content-Type");
        assertThat(decoded).isEqualTo(dto);
    }

    @Test
    void encoderWritesValueOnlyBodiesExactly() {
        var template = new RequestTemplate();

        new AasJsonEncoder(AasJson.mapper()).encode(ValueOnly.parse("1E+999"), ValueOnly.class, template);

        assertThat(new String(template.body(), StandardCharsets.UTF_8)).isEqualTo("1E+999");
    }

    @Test
    void decoderMapsEmptyAndNullBodies() throws Exception {
        var decoder = new AasDecoder(AasJson.mapper());

        assertThat(decoder.decode(response(""), ValueOnly.class)).isNull();
        assertThat(decoder.decode(response("null"), ValueOnly.class)).isEqualTo(ValueOnly.of(ValueNode.nullValue()));
        assertThat(decoder.decode(response("5000.0"), ValueOnly.class)).isEqualTo(ValueOnly.parse("5000.0"));
    }

    private static Response response(String body) {
        return Response.builder().status(200).reason("OK").headers(Map.of())
                .request(Request.create(Request.HttpMethod.GET, "/x", Map.of(), null, StandardCharsets.UTF_8, null))
                .body(body, StandardCharsets.UTF_8).build();
    }
}
