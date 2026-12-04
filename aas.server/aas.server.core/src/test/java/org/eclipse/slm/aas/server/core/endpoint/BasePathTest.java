package org.eclipse.slm.aas.server.core.endpoint;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class BasePathTest {

    @Test
    void matchesLiteralsAndVariables() {
        var basePath = BasePath.parse("/services/offerings/{offeringId}/versions");

        assertThat(basePath.variableNames()).containsExactly("offeringId");
        assertThat(basePath.match(List.of("services", "offerings", "42", "versions", "submodels")))
                .hasValueSatisfying(m -> {
                    assertThat(m.variables()).containsExactly(Map.entry("offeringId", "42"));
                    assertThat(m.consumed()).isEqualTo(4);
                });
        assertThat(basePath.match(List.of("services", "offerings", "42"))).isEmpty();
        assertThat(basePath.match(List.of("services", "other", "42", "versions"))).isEmpty();
    }

    @Test
    void rootMatchesEverything() {
        assertThat(BasePath.parse("/").match(List.of("submodels"))).hasValueSatisfying(m ->
                assertThat(m.consumed()).isZero());
        assertThat(BasePath.parse("").expand(Map.of())).isEmpty();
    }

    @Test
    void expandsWithPercentEncodedValues() {
        var basePath = BasePath.parse("/t/{tenant}/x");

        assertThat(basePath.expand(Map.of("tenant", "a b/ä"))).isEqualTo("/t/a%20b%2F%C3%A4/x");
    }

    @Test
    void missingVariableIsRejectedSoNoPlaceholderLeaks() {
        var basePath = BasePath.parse("/services/offerings/{offeringId}/versions");

        assertThatThrownBy(() -> basePath.expand(Map.of()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("offeringId");
        assertThatThrownBy(() -> basePath.expand(Map.of("offeringId", " ")))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {"api", "/api/", "/a//b", "/a/{x}{y}", "/a/x{y}", "/{x}/{x}", "/a b", "/{1x}"})
    void rejectsInvalidTemplates(String template) {
        assertThatThrownBy(() -> BasePath.parse(template)).isInstanceOf(IllegalArgumentException.class);
    }
}
