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
    @ValueSource(strings = {"", "[0]", "a.", ".a", "a..b", "1a", "a b", "a/b", "a%2Fb", "a[01]", "a[-1]", "a[x]",
            "a]", "$value", "a[0]b"})
    void rejectsInvalidPaths(String path) {
        assertThatThrownBy(() -> IdShortPath.parse(path)).isInstanceOf(IllegalArgumentException.class);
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
