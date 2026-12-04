package org.eclipse.slm.aas.clients.core.valueonly;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ValueJsonTest {

    @ParameterizedTest
    @ValueSource(strings = {
            "5000", "\"hello\"", "true", "null", "[]", "{}", "-1.23", "100000.00",
            "126789675432332938792837429837429837429", "[[\"A\"],[],[\"B\",\"C\"]]",
            "{\"RotationSpeed\":{\"MaxRotationSpeed\":5000}}",
            "[{\"de\":\"Das ist ein deutscher Bezeichner\"},{\"en\":\"That's an English label\"}]",
            "{\"text\":\"quote \\\" backslash \\\\ unicode \\u00e4\"}"})
    void roundTripsCompactJson(String json) {
        assertThat(ValueNode.parse(json).toJson()).isEqualTo(json.replace("\\u00e4", "ä"));
    }

    @Test
    void keepsExactNumbers() {
        var node = ValueNode.parse("{\"d\":100000.00,\"big\":126789672374892739424.543233,\"e\":234.567e8}");

        assertThat(node.get("d").asDecimal()).isEqualTo(new BigDecimal("100000.00"));
        assertThat(node.get("big").asDecimal()).isEqualTo(new BigDecimal("126789672374892739424.543233"));
        assertThat(node.get("e").asDecimal()).isEqualByComparingTo("23456700000");
        assertThat(node.toJson()).isEqualTo("{\"d\":100000.00,\"big\":126789672374892739424.543233,\"e\":23456700000}");
    }

    @Test
    void keepsMemberOrderWhenWriting() {
        assertThat(ValueNode.parse("{\"z\":1,\"a\":2}").toJson()).isEqualTo("{\"z\":1,\"a\":2}");
    }

    @Test
    void rejectsInvalidJson() {
        assertThatThrownBy(() -> ValueNode.parse("{\"a\":")).isInstanceOf(IllegalArgumentException.class)
                .hasMessageStartingWith("Invalid ValueOnly JSON");
        assertThatThrownBy(() -> ValueNode.parse("")).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("empty document");
        assertThatThrownBy(() -> ValueNode.parse("1 2")).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("trailing content");
        assertThatThrownBy(() -> ValueNode.parse(null)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void rejectsDuplicateKeys() {
        assertThatThrownBy(() -> ValueNode.parse("{\"a\":1,\"a\":2}")).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("duplicate key 'a'");
    }
}
