package org.eclipse.slm.aas.server.core.internal.handler;

import org.eclipse.slm.aas.server.core.error.BadRequestException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class RequestParsingTest {

    @Test
    void pathSegmentsArePercentDecodedOneByOne() {
        assertThat(PathSegments.decode("/api/submodels/abc/submodel-elements/A%5B0%5D/%24value"))
                .contains(List.of("api", "submodels", "abc", "submodel-elements", "A[0]", "$value"));
        assertThat(PathSegments.decode("/a+b/%C3%BC/x%2Fy")).contains(List.of("a+b", "ü", "x/y"));
        assertThat(PathSegments.decode("/")).contains(List.of());
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "api", "/a//b", "/a/", "/a/./b", "/a/../b", "/a%2", "/a%zz", "/a%C3"})
    void malformedPathsHaveNoSegments(String rawPath) {
        assertThat(PathSegments.decode(rawPath)).isEmpty();
    }

    @Test
    void queryParametersAreFormDecodedAndRepeatable() {
        assertThat(QueryParameters.parse("level=core&submodelIds=a&submodelIds=b%3D&flag&x=a+b"))
                .isEqualTo(Map.of("level", List.of("core"), "submodelIds", List.of("a", "b="), "flag", List.of(""),
                        "x", List.of("a b")));
        assertThat(QueryParameters.parse(null)).isEmpty();
        assertThatThrownBy(() -> QueryParameters.parse("a=%zz")).isInstanceOf(BadRequestException.class);
    }
}
