package org.eclipse.slm.aas.clients.core.valueonly;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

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

    @Test
    void rejectsHugeExponentsFast() {
        assertTimeoutPreemptively(Duration.ofSeconds(2), () -> {
            assertThatThrownBy(() -> ValueNode.parse("1e100000000")).isInstanceOf(IllegalArgumentException.class)
                    .hasMessageStartingWith("Invalid ValueOnly JSON").hasMessageContaining("exponent");
            assertThatThrownBy(() -> ValueNode.parse("{\"a\":[-2.5e-100000000]}"))
                    .isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> ValueNode.parse("1e1001")).isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> ValueNode.number(new BigDecimal("1e100000000")))
                    .isInstanceOf(IllegalArgumentException.class);
        });
    }

    @Test
    void roundTripsLargeExponents() {
        for (var json : List.of("1e999", "-1.5e-990", "1e1000", "1e-1000", "1e50", "123456789e-120")) {
            var node = ValueNode.parse(json);
            assertThat(ValueNode.parse(node.toJson())).as(json).isEqualTo(node);
        }
        assertThat(ValueNode.parse("1e999").toJson()).isEqualTo("1E+999");
        assertThat(ValueNode.parse("1e50").toJson()).isEqualTo("1" + "0".repeat(50));
    }

    @Test
    void toStringWorksForLargeScales() {
        assertThat(ValueNode.number(new BigDecimal("1e1000")).toString()).isEqualTo("1E+1000");
        assertThat(ValueNode.number(new BigDecimal("1e-1000")).toString()).isEqualTo("1E-1000");
        assertThat(ValueNode.parse("{\"a\":1e999}").toString()).isEqualTo("{\"a\":1E+999}");
    }

    @Test
    void rejectsDeeplyNestedDocuments() {
        var deep = "[".repeat(5000) + "]".repeat(5000);

        assertThatThrownBy(() -> ValueNode.parse(deep)).isInstanceOf(IllegalArgumentException.class)
                .hasMessageStartingWith("Invalid ValueOnly JSON").hasMessageContaining("nesting depth");
    }

    @Test
    void rejectsOverlongNumbers() {
        assertThat(ValueNode.parse("1".repeat(1000)).asBigInteger()).hasToString("1".repeat(1000));
        assertThatThrownBy(() -> ValueNode.parse("1".repeat(1001))).isInstanceOf(IllegalArgumentException.class)
                .hasMessageStartingWith("Invalid ValueOnly JSON").hasMessageContaining("Number value length");
    }
}
