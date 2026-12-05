package org.eclipse.slm.aas.server.spring;

import org.eclipse.slm.aas.core.version.ApiVersion;
import org.eclipse.slm.aas.server.core.endpoint.AasEndpoint;
import org.eclipse.slm.aas.server.core.endpoint.AsyncOperations;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.oauth2.jwt.BadJwtException;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

import java.time.Duration;
import java.time.Instant;

/**
 * Three endpoints (V3.0 with a path variable, V3.1, V3.2) over one {@link FixtureProvider}, one
 * {@link FixtureShellProvider} and one {@link FixtureConceptDescriptionProvider}, each with the AAS Service form for
 * {@link FixtureShellProvider#FIXTURE_SHELL_ID} (V3.0 only for the tenant {@code tenant-1}); a fourth endpoint with
 * submodels only; an application controller below the base paths; and an OAuth2 resource server whose tokens are
 * {@code t-<user>}. Three writable endpoints ({@code /w30/{tenant}}, {@code /w31}, {@code /w32}) with in-memory
 * providers of every capability ({@link MemorySubmodelProvider}, {@link MemoryShellProvider},
 * {@link MemoryConceptDescriptionProvider}), one set per endpoint, and the AAS Service form for
 * {@link MemoryShellProvider#WRITABLE_SHELL_ID}. A mixed endpoint ({@code /mixed}) with the fixture providers
 * and in-memory providers side by side.
 */
@SpringBootApplication
public class TestApplication {

    @Bean
    FixtureProvider fixtureProvider() {
        return new FixtureProvider();
    }

    @Bean
    FixtureShellProvider fixtureShellProvider() {
        return new FixtureShellProvider();
    }

    @Bean
    FixtureConceptDescriptionProvider fixtureConceptDescriptionProvider() {
        return new FixtureConceptDescriptionProvider();
    }

    /** The AAS Service form serves the fixture shell for the tenant {@code tenant-1} only (404 for others). */
    @Bean
    AasEndpoint v30Endpoint(FixtureProvider provider, FixtureShellProvider shells,
                            FixtureConceptDescriptionProvider conceptDescriptions) {
        return AasEndpoint.builder("/v30/{tenant}").apiVersion(ApiVersion.V3_0).submodels(provider).shells(shells)
                .conceptDescriptions(conceptDescriptions)
                .aasService(ctx -> "tenant-1".equals(ctx.pathVariable("tenant"))
                        ? FixtureShellProvider.FIXTURE_SHELL_ID : null)
                .build();
    }

    @Bean
    AasEndpoint v31Endpoint(FixtureProvider provider, FixtureShellProvider shells,
                            FixtureConceptDescriptionProvider conceptDescriptions) {
        return AasEndpoint.builder("/v31").apiVersion(ApiVersion.V3_1).submodels(provider).shells(shells)
                .conceptDescriptions(conceptDescriptions).aasService(FixtureShellProvider.FIXTURE_SHELL_ID).build();
    }

    @Bean
    AasEndpoint v32Endpoint(FixtureProvider provider, FixtureShellProvider shells,
                            FixtureConceptDescriptionProvider conceptDescriptions) {
        return AasEndpoint.builder("/v32").apiVersion(ApiVersion.V3_2).submodels(provider).shells(shells)
                .conceptDescriptions(conceptDescriptions).aasService(FixtureShellProvider.FIXTURE_SHELL_ID).build();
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

    /**
     * Shells and concept descriptions from two providers each, the second one paging natively; no submodels.
     * {@code /multi-shells/shells} and {@code /multi-shells/concept-descriptions} merge both.
     */
    @Bean
    AasEndpoint multiShellEndpoint(FixtureShellProvider shells, FixtureConceptDescriptionProvider conceptDescriptions) {
        return AasEndpoint.builder("/multi-shells").apiVersion(ApiVersion.V3_2)
                .shells(shells, new PagedShellProvider())
                .conceptDescriptions(conceptDescriptions, new PagedConceptDescriptionProvider()).build();
    }

    /** A resource endpoint with the AAS Service form only: {@code /resources/{resourceId}/aas}, no {@code /shells}. */
    @Bean
    AasEndpoint resourceEndpoint(FixtureProvider provider) {
        return AasEndpoint.builder("/resources/{resourceId}").apiVersion(ApiVersion.V3_2)
                .shells(new ResourceShellProvider()).shellRepository(false)
                .aasService(ctx -> "Resource_" + ctx.pathVariable("resourceId")).submodels(provider).build();
    }

    /**
     * A mixed endpoint: the read-only fixture providers first, then an in-memory provider of every capability, which
     * handles all other ids. It announces the Full profiles; writes of the fixture resources answer 501.
     */
    @Bean
    AasEndpoint mixedEndpoint(FixtureProvider provider, FixtureShellProvider shells,
                              FixtureConceptDescriptionProvider conceptDescriptions) {
        return AasEndpoint.builder("/mixed").apiVersion(ApiVersion.V3_2)
                .shells(shells, new MemoryShellProvider()).submodels(provider, new MemorySubmodelProvider())
                .conceptDescriptions(conceptDescriptions, new MemoryConceptDescriptionProvider()).build();
    }

    @Bean
    AasEndpoint w30Endpoint() {
        return writable("/w30/{tenant}", ApiVersion.V3_0);
    }

    @Bean
    AasEndpoint w31Endpoint() {
        return writable("/w31", ApiVersion.V3_1);
    }

    @Bean
    AasEndpoint w32Endpoint() {
        return writable("/w32", ApiVersion.V3_2);
    }

    private static AasEndpoint writable(String basePath, ApiVersion version) {
        return AasEndpoint.builder(basePath).apiVersion(version).submodels(new MemorySubmodelProvider())
                .shells(new MemoryShellProvider()).conceptDescriptions(new MemoryConceptDescriptionProvider())
                .aasService(MemoryShellProvider.WRITABLE_SHELL_ID)
                .asyncOperations(AsyncOperations.builder().defaultTimeout(Duration.ofSeconds(30)).build()).build();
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

    /**
     * Application routes below the base paths, which the AAS endpoints must leave alone: {@code /multi} serves no
     * shells, so {@code /multi/shells} stays with the application.
     */
    @RestController
    static class ApplicationController {

        @GetMapping("/v32/health")
        String health() {
            return "app-health";
        }

        @GetMapping("/multi/shells")
        String shells() {
            return "app-shells";
        }

        @GetMapping("/resources/{resourceId}/shells")
        String resourceShells(@PathVariable("resourceId") String resourceId) {
            return "app-resource-shells-" + resourceId;
        }
    }
}
