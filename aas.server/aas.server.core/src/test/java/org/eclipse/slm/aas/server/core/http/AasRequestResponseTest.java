package org.eclipse.slm.aas.server.core.http;

import org.junit.jupiter.api.Test;

import java.net.URI;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AasRequestResponseTest {

    @Test
    void requestBuilderNormalisesAndOfParsesQuery() {
        var request = AasRequest.builder().method("get").rawPath("/a/b").rawQuery("x=1").header("Accept", "text/plain")
                .header("accept", "application/json").baseUrl(URI.create("https://h")).bearerToken("t").build();

        assertThat(request.method()).isEqualTo("GET");
        assertThat(request.rawPath()).isEqualTo("/a/b");
        assertThat(request.rawQuery()).isEqualTo("x=1");
        assertThat(request.header("ACCEPT")).containsExactly("text/plain", "application/json");
        assertThat(request.baseUrl()).isEqualTo(URI.create("https://h"));
        assertThat(request.bearerToken()).contains("t");
        assertThat(request.principal()).isEmpty();
        var simple = AasRequest.of("HEAD", "/a?q=1");
        assertThat(simple.rawPath()).isEqualTo("/a");
        assertThat(simple.rawQuery()).isEqualTo("q=1");
        assertThat(simple.withHeader("X", "1").header("x")).containsExactly("1");
        assertThat(simple).isEqualTo(AasRequest.of("HEAD", "/a?q=1")).hasSameHashCodeAs(AasRequest.of("HEAD", "/a?q=1"));
        assertThatThrownBy(() -> AasRequest.builder().method("GET").rawPath("a").build())
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> AasRequest.builder().rawPath("/a").build()).isInstanceOf(NullPointerException.class);
    }

    @Test
    void responseBuilderAndFactories() {
        var response = AasResponse.builder(200).header("Content-Type", "text/plain").header("X-A", "1")
                .body("hi".getBytes()).build();

        assertThat(response.status()).isEqualTo(200);
        assertThat(response.header("content-type")).contains("text/plain");
        assertThat(response.headers()).isEqualTo(Map.of("Content-Type", List.of("text/plain"), "X-A", List.of("1")));
        assertThat(response.bodyBytes()).isEqualTo("hi".getBytes());
        assertThat(AasResponse.json(200, "{}".getBytes()).header("Content-Type")).contains("application/json");
        assertThat(response.withHeader("X-A", "2").header("X-A")).contains("2");
        assertThat(response.withoutBody().bodyBytes()).isEmpty();
        assertThat(response.withoutBody().header("Content-Type")).contains("text/plain");
        assertThat(AasResponse.builder(204).build().bodyBytes()).isEmpty();
        assertThat(AasResponse.builder(204).build()).hasSameHashCodeAs(AasResponse.builder(204).build())
                .isEqualTo(AasResponse.builder(204).build());
        assertThat(response.toString()).contains("status=200");
    }
}
