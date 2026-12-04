package org.eclipse.slm.aas.clients.core.valueonly;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.time.Duration;
import java.util.NoSuchElementException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

class ValueNodeTest {

    @Test
    void navigatesObjectsAndLists() {
        var node = ValueNode.parse("""
                {"a":{"b":[{"c":"x"},{"c":42}]},"flag":true,"none":null}""");

        assertThat(node.isObject()).isTrue();
        assertThat(node.get("a").get("b").get(0).get("c").asText()).isEqualTo("x");
        assertThat(node.get("a").get("b").get(1).get("c").asInt()).isEqualTo(42);
        assertThat(node.get("flag").asBoolean()).isTrue();
        assertThat(node.get("none").isNull()).isTrue();
        assertThat(node.get("none").asText()).isNull();
        assertThat(node.size()).isEqualTo(3);
        assertThat(node.get("a").get("b").size()).isEqualTo(2);
        assertThat(node.has("flag")).isTrue();
        assertThat(node.has("nope")).isFalse();
        assertThat(node.find("nope")).isEmpty();
        assertThat(node.get("flag").has("x")).isFalse();
    }

    @Test
    void missingMembersAndWrongKindsFailClearly() {
        var node = ValueNode.parse("{\"a\":[1]}");

        assertThatThrownBy(() -> node.get("b")).isInstanceOf(NoSuchElementException.class)
                .hasMessageContaining("'b'");
        assertThatThrownBy(() -> node.get("a").get(1)).isInstanceOf(NoSuchElementException.class)
                .hasMessageContaining("index 1");
        assertThatThrownBy(() -> node.get(0)).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Not a list");
        assertThatThrownBy(() -> node.get("a").get("x")).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Not an object");
        assertThatThrownBy(node::asText).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Not a scalar");
        assertThatThrownBy(() -> ValueNode.text("abc").asInt()).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Not a number");
        assertThatThrownBy(() -> ValueNode.number(new BigDecimal("1.5")).asInt())
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("Not an int");
        assertThatThrownBy(() -> ValueNode.text("yes").asBoolean()).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Not a boolean");
    }

    @Test
    void findTakesOneMemberKeyAndIsEmptyForNonObjects() {
        var node = ValueNode.parse("{\"a\":{\"b\":1},\"a.b\":2,\"l\":[1]}");

        assertThat(node.find("a.b")).contains(ValueNode.number(2));
        assertThat(node.get("a.b")).isEqualTo(ValueNode.number(2));
        assertThat(node.get("l").find("x")).isEmpty();
        assertThat(ValueNode.text("x").find("x")).isEmpty();
        assertThat(ValueNode.nullValue().find("x")).isEmpty();
    }

    @Test
    void asDoubleReadsTheXsSpecialValues() {
        assertThat(ValueNode.text("INF").asDouble()).isEqualTo(Double.POSITIVE_INFINITY);
        assertThat(ValueNode.text("+INF").asDouble()).isEqualTo(Double.POSITIVE_INFINITY);
        assertThat(ValueNode.text(" -INF ").asDouble()).isEqualTo(Double.NEGATIVE_INFINITY);
        assertThat(ValueNode.text("NaN").asDouble()).isNaN();
        assertThatThrownBy(() -> ValueNode.text("Infinity").asDouble()).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Not a number");
    }

    @Test
    void scalarAccessorsAlsoParseTextBecauseSomeServersSendStrings() {
        assertThat(ValueNode.text("5000").asInt()).isEqualTo(5000);
        assertThat(ValueNode.text(" 9007199254740993 ").asLong()).isEqualTo(9007199254740993L);
        assertThat(ValueNode.text("100000.00").asDecimal()).isEqualTo(new BigDecimal("100000.00"));
        assertThat(ValueNode.text("2.5").asDouble()).isEqualTo(2.5);
        assertThat(ValueNode.text("1").asBoolean()).isTrue();
        assertThat(ValueNode.text("0").asBoolean()).isFalse();
        assertThat(ValueNode.text("false").asBoolean()).isFalse();
        assertThat(ValueNode.parse("126789675432332938792837429837429837429").asBigInteger())
                .isEqualTo(new BigInteger("126789675432332938792837429837429837429"));
        assertThat(ValueNode.number(new BigDecimal("100000.00")).asText()).isEqualTo("100000.00");
        assertThat(ValueNode.bool(false).asText()).isEqualTo("false");
    }

    @Test
    void factoriesAndKindChecks() {
        assertThat(ValueNode.text("x").isText()).isTrue();
        assertThat(ValueNode.text("x").isScalar()).isTrue();
        assertThat(ValueNode.number(1).isNumber()).isTrue();
        assertThat(ValueNode.bool(true).isBoolean()).isTrue();
        assertThat(ValueNode.nullValue().isNull()).isTrue();
        assertThat(ValueNode.nullValue().isScalar()).isFalse();
        assertThat(ValueNode.list(List.of(ValueNode.number(1))).isList()).isTrue();
        assertThat(ValueNode.object(Map.of()).isObject()).isTrue();
    }

    @Test
    void isImmutableAndKeepsMemberOrder() {
        var source = new LinkedHashMap<String, ValueNode>();
        source.put("z", ValueNode.number(1));
        source.put("a", ValueNode.number(2));
        var object = ValueNode.object(source);
        source.put("late", ValueNode.number(3));

        assertThat(object.members()).containsOnlyKeys("z", "a");
        assertThat(object.members().keySet()).containsExactly("z", "a");
        assertThatThrownBy(() -> object.members().put("x", ValueNode.nullValue()))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> ValueNode.list(List.of()).items().add(ValueNode.nullValue()))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void rejectsJavaNullInsteadOfNullValue() {
        var members = new LinkedHashMap<String, ValueNode>();
        members.put("a", null);

        assertThatThrownBy(() -> ValueNode.object(members)).isInstanceOf(NullPointerException.class)
                .hasMessageContaining("'a'");
        assertThatThrownBy(() -> ValueNode.text(null)).isInstanceOf(NullPointerException.class);
    }

    @Test
    void equalityIsStructuralAndIgnoresNumberScaleAndMemberOrder() {
        assertThat(ValueNode.parse("{\"a\":1.0,\"b\":[true]}"))
                .isEqualTo(ValueNode.parse("{\"b\":[true],\"a\":1.00}"))
                .hasSameHashCodeAs(ValueNode.parse("{\"b\":[true],\"a\":1.00}"));
        assertThat(ValueNode.parse("1")).isNotEqualTo(ValueNode.parse("\"1\""));
        assertThat(ValueNode.parse("[1,2]")).isNotEqualTo(ValueNode.parse("[2,1]"));
    }

    @Test
    void rejectsTextNumbersWithHugeExponentsFast() {
        assertTimeoutPreemptively(Duration.ofSeconds(2), () -> {
            assertThatThrownBy(() -> ValueNode.text("1e100000000").asBigInteger())
                    .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("exponent");
            assertThatThrownBy(() -> ValueNode.text("1e100000000").asDecimal())
                    .isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> ValueNode.text("1".repeat(100_000)).asDecimal())
                    .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("too long");
        });
        assertThat(ValueNode.text("1e999").asDecimal()).isEqualByComparingTo("1e999");
    }
}
