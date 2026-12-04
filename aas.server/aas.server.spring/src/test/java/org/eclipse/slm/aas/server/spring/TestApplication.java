package org.eclipse.slm.aas.server.spring;

import org.eclipse.slm.aas.core.version.ApiVersion;
import org.eclipse.slm.aas.server.core.endpoint.AasEndpoint;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.oauth2.jwt.BadJwtException;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;

/**
 * Three endpoints (V3.0 with a path variable, V3.1, V3.2) over one {@link FixtureProvider}, an application
 * controller below the V3.2 base path, and an OAuth2 resource server whose tokens are {@code t-<user>}.
 */
@SpringBootApplication
public class TestApplication {

    @Bean
    FixtureProvider fixtureProvider() {
        return new FixtureProvider();
    }

    @Bean
    AasEndpoint v30Endpoint(FixtureProvider provider) {
        return AasEndpoint.builder("/v30/{tenant}").apiVersion(ApiVersion.V3_0).submodels(provider).build();
    }

    @Bean
    AasEndpoint v31Endpoint(FixtureProvider provider) {
        return AasEndpoint.builder("/v31").apiVersion(ApiVersion.V3_1).submodels(provider).build();
    }

    @Bean
    AasEndpoint v32Endpoint(FixtureProvider provider) {
        return AasEndpoint.builder("/v32").apiVersion(ApiVersion.V3_2).submodels(provider).build();
    }

    @Bean
    PagedProvider pagedProvider() {
        return new PagedProvider();
    }

    /** Two providers: {@link FixtureProvider} (the SDK pages) and {@link PagedProvider} (native paging). */
    @Bean
    AasEndpoint multiEndpoint(FixtureProvider fixtures, PagedProvider paged) {
        return AasEndpoint.builder("/multi").apiVersion(ApiVersion.V3_2).submodels(fixtures, paged).build();
    }

    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
        return http.authorizeHttpRequests(requests -> requests.anyRequest().permitAll())
                .csrf(csrf -> csrf.disable())
                .oauth2ResourceServer(oauth2 -> oauth2.jwt(Customizer.withDefaults()))
                .build();
    }

    @Bean
    JwtDecoder jwtDecoder() {
        return token -> {
            if (!token.startsWith("t-")) {
                throw new BadJwtException("Unknown test token");
            }
            return Jwt.withTokenValue(token).header("alg", "none").subject(token.substring(2))
                    .issuedAt(Instant.now()).expiresAt(Instant.now().plusSeconds(60)).build();
        };
    }

    /** Application routes below the V3.2 base path, which the AAS endpoint must leave alone. */
    @RestController
    static class ApplicationController {

        @GetMapping("/v32/health")
        String health() {
            return "app-health";
        }

        @GetMapping("/v32/shells")
        String shells() {
            return "app-shells";
        }
    }
}
