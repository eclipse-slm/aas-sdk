package org.eclipse.slm.aas.clients.core.valueonly;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.NoSuchElementException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ValueOnlyTest {

    // IDTA-01001 V3.1 "Example Value-Only serialization for a Submodel"
    private static final String SPEC_EXAMPLE = """
            { "ProductClassifications":
               [
                {
                "ProductClassificationSystem": "ECLASS",
                "ProductClassId": "27-01-88-77",
                "ProductClassificationVersion": "9.0"
                },
                {
                "ProductClassificationSystem": "IEC CDD",
                "ProductClassId": "0112/2///61987#ABA827#003"
                }
               ],
              "MaxRotationSpeed": 5000
            }""";

    @Test
    void navigatesByIdShortPath() {
        var values = ValueOnly.parse(SPEC_EXAMPLE);

        assertThat(values.get("MaxRotationSpeed").asInt()).isEqualTo(5000);
        assertThat(values.get("ProductClassifications[1].ProductClassificationSystem").asText()).isEqualTo("IEC CDD");
        assertThat(values.get("ProductClassifications").size()).isEqualTo(2);
        assertThat(values.get("")).isSameAs(values.root());
        assertThat(values.find("ProductClassifications[1].ProductClassificationVersion")).isEmpty();
        assertThat(values.find("MaxRotationSpeed.x")).isEmpty();
        assertThat(values.find("ProductClassifications[2]")).isEmpty();
    }

    @Test
    void navigatesRootListsAndNestedLists() {
        var values = ValueOnly.parse("[[\"A\"],[],[\"B\",\"C\"]]");

        assertThat(values.get("[2][1]").asText()).isEqualTo("C");
        assertThat(values.get("[1]").size()).isZero();
    }

    @Test
    void missingPathThrowsNoSuchElement() {
        var values = ValueOnly.parse(SPEC_EXAMPLE);

        assertThatThrownBy(() -> values.get("Nope.x")).isInstanceOf(NoSuchElementException.class)
                .hasMessageContaining("'Nope.x'");
    }

    @ParameterizedTest
    @ValueSource(strings = {"a..b", "a.", ".a", "a[", "a[x]", "a[-1]", "a[0]b", "a]"})
    void rejectsMalformedPaths(String path) {
        var values = ValueOnly.parse("{}");

        assertThatThrownBy(() -> values.find(path)).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Invalid idShort path '" + path + "'");
    }

    @Test
    void wrapsScalarRootsOfSingleElements() {
        var values = ValueOnly.parse("5000");

        assertThat(values.root().asInt()).isEqualTo(5000);
        assertThat(values.toJson()).isEqualTo("5000");
    }

    @Test
    void equalityFollowsTheTree() {
        assertThat(ValueOnly.parse("{\"a\":1}")).isEqualTo(ValueOnly.of(ValueNode.parse("{ \"a\" : 1.0 }")))
                .hasSameHashCodeAs(ValueOnly.parse("{\"a\":1}"));
        assertThat(ValueOnly.parse("{\"a\":1}").toString()).isEqualTo("{\"a\":1}");
    }

    @Test
    void idShortPathFormatsKeysAndIndices() {
        assertThat(IdShortPath.root().key("a").index(0).key("b").index(1).index(2))
                .hasToString("a[0].b[1][2]");
        assertThat(IdShortPath.root().index(3).key("c")).hasToString("[3].c");
        assertThat(IdShortPath.parse("a[0].b")).isEqualTo(IdShortPath.root().key("a").index(0).key("b"));
    }
}
