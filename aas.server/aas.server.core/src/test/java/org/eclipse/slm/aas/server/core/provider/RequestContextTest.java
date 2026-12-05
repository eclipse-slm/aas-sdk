package org.eclipse.slm.aas.server.core.provider;

import org.eclipse.slm.aas.core.version.ApiVersion;
import org.junit.jupiter.api.Test;

import java.net.URI;
import java.security.Principal;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class RequestContextTest {

    @Test
    void builderSetsEveryAccessorAndDefaultsTheOptionalOnes() {
        Principal alice = () -> "alice";
        var ctx = RequestContext.builder().apiVersion(ApiVersion.V3_1).externalBaseUrl(URI.create("https://h/app"))
                .pathVariables(Map.of("tenant", "t1")).principal(alice).bearerToken("tok").build();

        assertThat(ctx.apiVersion()).isEqualTo(ApiVersion.V3_1);
        assertThat(ctx.externalBaseUrl()).isEqualTo(URI.create("https://h/app"));
        assertThat(ctx.pathVariable("tenant")).isEqualTo("t1");
        assertThat(ctx.principal()).containsSame(alice);
        assertThat(ctx.bearerToken()).contains("tok");
        var minimal = RequestContext.builder().apiVersion(ApiVersion.V3_0).build();
        assertThat(minimal.externalBaseUrl()).isEqualTo(URI.create("http://localhost"));
        assertThat(minimal.pathVariables()).isEmpty();
        assertThat(minimal.principal()).isEmpty();
        assertThat(minimal.bearerToken()).isEmpty();
        assertThat(minimal.servicePath()).isEmpty();
        assertThat(minimal.serviceUrl()).isEqualTo("http://localhost");
        assertThat(minimal.headers()).isEmpty();
    }

    @Test
    void carriesTheServicePathAndTheRequestHeaders() {
        var ctx = RequestContext.builder().apiVersion(ApiVersion.V3_0).externalBaseUrl(URI.create("https://h/app/"))
                .servicePath("/api/t1/").headers(Map.of("Accept", List.of("a", "b"))).header("ACCEPT", "c")
                .header("X-Secret", "s3cr3t").build();

        assertThat(ctx.servicePath()).isEqualTo("/api/t1");
        assertThat(ctx.serviceUrl()).isEqualTo("https://h/app/api/t1");
        assertThat(ctx.header("accept")).containsExactly("a", "b", "c");
        assertThat(ctx.header("X-Missing")).isEmpty();
        assertThat(ctx.toString()).contains("X-Secret").doesNotContain("s3cr3t");
        assertThat(ctx).isNotEqualTo(RequestContext.builder().apiVersion(ApiVersion.V3_0)
                .externalBaseUrl(URI.create("https://h/app/")).servicePath("/api/t1").build());
        assertThatThrownBy(() -> RequestContext.builder().apiVersion(ApiVersion.V3_0).servicePath("api").build())
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void requiresTheApiVersionAndHasValueSemantics() {
        assertThatThrownBy(() -> RequestContext.builder().build()).isInstanceOf(NullPointerException.class)
                .hasMessageContaining("apiVersion");
        assertThat(RequestContext.of(ApiVersion.V3_2)).isEqualTo(RequestContext.of(ApiVersion.V3_2))
                .hasSameHashCodeAs(RequestContext.of(ApiVersion.V3_2)).isNotEqualTo(RequestContext.of(ApiVersion.V3_0));
        assertThat(RequestContext.of(ApiVersion.V3_2).toString()).contains("apiVersion=" + ApiVersion.V3_2);
        assertThatThrownBy(() -> RequestContext.of(ApiVersion.V3_2).pathVariable("x"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void leavesOutCookiesAndProxyCredentials() {
        var ctx = RequestContext.builder().apiVersion(ApiVersion.V3_0).header("cookie", "SESSION=1")
                .headers(Map.of("Proxy-Authorization", List.of("Basic eA"))).header("Authorization", "Bearer t")
                .build();
        assertThat(ctx.headers()).containsOnlyKeys("Authorization");
        assertThat(ctx.header("Cookie")).isEmpty();
    }
}
