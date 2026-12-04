package org.eclipse.slm.aas.server.core.provider;

import org.eclipse.slm.aas.server.core.testing.TestSubmodels;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class IdShortPathTest {

    @Test
    void parsesKeysAndIndices() {
        var path = IdShortPath.parse("Coll.List[0][12].Inner_1-x");

        assertThat(path.segments()).containsExactly(new IdShortPath.Key("Coll"), new IdShortPath.Key("List"),
                new IdShortPath.Index(0), new IdShortPath.Index(12), new IdShortPath.Key("Inner_1-x"));
        assertThat(path).hasToString("Coll.List[0][12].Inner_1-x");
        assertThat(path.child("A").item(3)).hasToString("Coll.List[0][12].Inner_1-x.A[3]");
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "[0]", "a.", ".a", "a..b", "a]", "a[", "a[0", "a[]", "a[x]", "a[-1]", "a[01]", "a[0]b",
            "a[0]]", "a[[0]]", "a.[0]", "a[1234567890]", "a.b]"})
    void rejectsMalformedPaths(String path) {
        assertThatThrownBy(() -> IdShortPath.parse(path)).isInstanceOf(IllegalArgumentException.class);
    }

    /** AAS4J does not validate idShorts and virtual providers may publish any text, so reads accept it. */
    @ParameterizedTest
    @ValueSource(strings = {"3abc", "Name With Space", "a b", "a/b", "$value", "Straße", "-x", "a_b-c", "Üa"})
    void readsAcceptAnyKeyWithoutSeparators(String key) {
        assertThat(IdShortPath.parse(key).segments()).containsExactly(new IdShortPath.Key(key));
        assertThat(IdShortPath.parse("Coll." + key + "[2]")).hasToString("Coll." + key + "[2]");
    }

    @Test
    void strictParsingKeepsTheIdShortRuleOfTheSpecification() {
        assertThat(IdShortPath.parseStrict("Coll.List[0][12].Inner_1-x")).isEqualTo(
                IdShortPath.parse("Coll.List[0][12].Inner_1-x"));
        for (var path : List.of("", "[0]", "a.", "1a", "a b", "a/b", "3abc", "Name With Space", "a[01]", "a[x]", "a]",
                "$value", "a[0]b")) {
            assertThatThrownBy(() -> IdShortPath.parseStrict(path)).as(path)
                    .isInstanceOf(IllegalArgumentException.class);
        }
        assertThat(IdShortPath.isStrictIdShort("Valid_1")).isTrue();
        assertThat(IdShortPath.isStrictIdShort("1abc")).isFalse();
        assertThat(IdShortPath.isPathSafeIdShort("1abc")).isTrue();
        assertThat(IdShortPath.isPathSafeIdShort("a.b")).isFalse();
        assertThat(IdShortPath.isPathSafeIdShort("a[0]")).isFalse();
        assertThat(IdShortPath.isPathSafeIdShort("")).isFalse();
        assertThat(IdShortPath.isPathSafeIdShort("a/b")).isFalse();
        assertThat(IdShortPath.isPathSafeIdShort("a\\b")).isFalse();
    }

    @Test
    void resolvesCollectionsListsAndEntityStatements() {
        var submodel = TestSubmodels.nameplate();

        assertThat(IdShortPath.parse("Nameplate.Address.City").resolve(submodel)).hasValueSatisfying(chain ->
                assertThat(chain).extracting(e -> e.getIdShort()).containsExactly("Nameplate", "Address", "City"));
        assertThat(IdShortPath.parse("Readings[1]").find(submodel)).hasValueSatisfying(e ->
                assertThat(((org.eclipse.digitaltwin.aas4j.v3.model.Property) e).getValue()).isEqualTo("2"));
        assertThat(IdShortPath.parse("Device.Status").find(submodel)).isPresent();
    }

    @Test
    void missingElementsAndWrongStructureAreEmpty() {
        var submodel = TestSubmodels.nameplate();

        for (var path : List.of("Missing", "Nameplate.Missing", "Readings[2]", "Nameplate[0]", "Readings.Serial",
                "Temperature.Inner")) {
            assertThat(IdShortPath.parse(path).resolve(submodel)).as(path).isEmpty();
        }
    }
}
