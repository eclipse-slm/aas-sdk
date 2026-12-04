# Server Redesign Phase 2: Server Core and Submodel Repository (read) — Implementation Plan, Part B

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

Part B of `docs/superpowers/plans/2026-12-04-server-phase2-core-submodels.md`. Read that file's **Context for the engineer** (conventions, verified Spring facts, Decisions 1 – 13, route table) first; Part A (Tasks 1 – 9) must be done. The conventions apply unchanged: `-Dgpg.skip=true` on every Maven run, never `-pl` without `-am`, no `mvn install`, explicit `git add` paths, **no AI or co-author attribution in any commit message**.

**Goal of Part B:** the Spring Web MVC adapter `aas.server.spring` (auto-configured `RouterFunction`, request conversion, caller propagation), the HTTP contract tests with the SDK's own Submodel Repository client in V3.0, V3.1 and V3.2, the BaSyx comparison, the BOM entries and the spec update.

---

### Task 10: Module `aas.server.spring` with the router function and auto-configuration

**Files:**
- Modify: `aas.server/pom.xml` (second module)
- Create: `aas.server/aas.server.spring/pom.xml`
- Create in `aas.server/aas.server.spring/src/main/java/org/eclipse/slm/aas/server/spring/`: `SpringAasRequests.java`, `AasRouterFunctions.java`, `AasServerAutoConfiguration.java`
- Create: `aas.server/aas.server.spring/src/main/resources/META-INF/spring/org.springframework.boot.autoconfigure.AutoConfiguration.imports`
- Test: `aas.server/aas.server.spring/src/test/resources/fixtures/fixture-submodel.json`, `…/src/test/java/org/eclipse/slm/aas/server/spring/FixtureProvider.java`, `SpringAasRequestsTest.java`, `AasServerAutoConfigurationTest.java`

- [ ] **Step 1: Add the module**

In `aas.server/pom.xml`, the `<modules>` list becomes:

```xml
    <modules>
        <module>aas.server.core</module>
        <module>aas.server.spring</module>
    </modules>
```

`aas.server/aas.server.spring/pom.xml` (versions of Spring, Jakarta Servlet and Testcontainers come from the root's `dependencyManagement`; `spring-boot-starter-test` comes from the root's `dependencies`):

```xml
<?xml version="1.0" encoding="UTF-8"?>
<project xmlns="http://maven.apache.org/POM/4.0.0"
         xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance"
         xsi:schemaLocation="http://maven.apache.org/POM/4.0.0 http://maven.apache.org/xsd/maven-4.0.0.xsd">
    <modelVersion>4.0.0</modelVersion>

    <parent>
        <groupId>org.eclipse.slm</groupId>
        <artifactId>aas.server.parent</artifactId>
        <version>1.1.0-SNAPSHOT</version>
    </parent>

    <artifactId>aas.server.spring</artifactId>

    <name>Eclipse SLM AAS SDK Server - Spring</name>
    <description>Spring Web MVC adapter of the AAS server: registers every AasEndpoint bean as a RouterFunction.</description>

    <dependencies>
        <dependency>
            <groupId>org.eclipse.slm</groupId>
            <artifactId>aas.server.core</artifactId>
            <version>${project.version}</version>
        </dependency>
        <dependency>
            <groupId>org.springframework</groupId>
            <artifactId>spring-webmvc</artifactId>
        </dependency>
        <dependency>
            <groupId>org.springframework.boot</groupId>
            <artifactId>spring-boot-autoconfigure</artifactId>
        </dependency>
        <!-- The application's servlet container provides the servlet API -->
        <dependency>
            <groupId>jakarta.servlet</groupId>
            <artifactId>jakarta.servlet-api</artifactId>
            <scope>provided</scope>
        </dependency>
        <!-- Only to read the bearer token of an OAuth2 resource server; guarded by a class-presence check -->
        <dependency>
            <groupId>org.springframework.security</groupId>
            <artifactId>spring-security-oauth2-resource-server</artifactId>
            <optional>true</optional>
        </dependency>

        <!-- Testing -->
        <dependency>
            <groupId>org.springframework.boot</groupId>
            <artifactId>spring-boot-starter-webmvc</artifactId>
            <scope>test</scope>
        </dependency>
        <dependency>
            <groupId>org.springframework.boot</groupId>
            <artifactId>spring-boot-starter-security</artifactId>
            <scope>test</scope>
        </dependency>
        <dependency>
            <groupId>org.springframework.boot</groupId>
            <artifactId>spring-boot-starter-oauth2-resource-server</artifactId>
            <scope>test</scope>
        </dependency>
        <dependency>
            <groupId>org.eclipse.slm</groupId>
            <artifactId>aas.clients.submodel-repository</artifactId>
            <version>${project.version}</version>
            <scope>test</scope>
        </dependency>
        <dependency>
            <groupId>org.eclipse.slm</groupId>
            <artifactId>aas.test</artifactId>
            <version>${project.version}</version>
            <scope>test</scope>
        </dependency>
        <dependency>
            <groupId>org.testcontainers</groupId>
            <artifactId>junit-jupiter</artifactId>
            <scope>test</scope>
        </dependency>
    </dependencies>
</project>
```

- [ ] **Step 2: Write the test fixture and the failing tests**

The fixture submodel (also used for the BaSyx comparison in Task 12; every element kind BaSyx m15 compares alike):

```json
{"modelType":"Submodel","id":"urn:aas-sdk:test:sm:fixture","idShort":"Fixture","kind":"Instance",
 "semanticId":{"type":"ExternalReference","keys":[{"type":"GlobalReference","value":"urn:aas-sdk:test:semantic:fixture"}]},
 "submodelElements":[
  {"modelType":"Property","idShort":"Temperature","valueType":"xs:double","value":"21.5"},
  {"modelType":"Property","idShort":"Count","valueType":"xs:int","value":"42"},
  {"modelType":"Property","idShort":"Enabled","valueType":"xs:boolean","value":"true"},
  {"modelType":"MultiLanguageProperty","idShort":"Name","value":[{"language":"en","text":"Pump"},{"language":"de","text":"Pumpe"}]},
  {"modelType":"Range","idShort":"Limits","valueType":"xs:int","min":"0","max":"100"},
  {"modelType":"File","idShort":"Manual","contentType":"application/pdf","value":"/docs/manual.pdf"},
  {"modelType":"ReferenceElement","idShort":"Ref","value":{"type":"ExternalReference","keys":[{"type":"GlobalReference","value":"urn:x"}]}},
  {"modelType":"SubmodelElementCollection","idShort":"Nameplate","value":[
     {"modelType":"Property","idShort":"Serial","valueType":"xs:string","value":"SN-1"},
     {"modelType":"SubmodelElementCollection","idShort":"Address","value":[{"modelType":"Property","idShort":"City","valueType":"xs:string","value":"Berlin"}]}]},
  {"modelType":"SubmodelElementList","idShort":"Readings","orderRelevant":true,"typeValueListElement":"Property","valueTypeListElement":"xs:int","value":[
     {"modelType":"Property","valueType":"xs:int","value":"1"},{"modelType":"Property","valueType":"xs:int","value":"2"}]},
  {"modelType":"Entity","idShort":"Device","entityType":"SelfManagedEntity","globalAssetId":"urn:asset:1","statements":[{"modelType":"Property","idShort":"Status","valueType":"xs:string","value":"ok"}]}
 ]}
```

```java
package org.eclipse.slm.aas.server.spring;

import org.eclipse.digitaltwin.aas4j.v3.model.Submodel;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultSubmodel;
import org.eclipse.slm.aas.core.json.AasJson;
import org.eclipse.slm.aas.core.paging.Page;
import org.eclipse.slm.aas.core.paging.PageRequest;
import org.eclipse.slm.aas.server.core.provider.RequestContext;
import org.eclipse.slm.aas.server.core.provider.SubmodelFilter;
import org.eclipse.slm.aas.server.core.provider.SubmodelProvider;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Serves {@code fixtures/fixture-submodel.json} and an empty second submodel; the SDK pages the list. Remembers the
 * last request context.
 */
public class FixtureProvider implements SubmodelProvider {

    public static final String FIXTURE_ID = "urn:aas-sdk:test:sm:fixture";
    public static final String SECOND_ID = "urn:aas-sdk:test:sm:second";

    private final List<Submodel> submodels = List.of(fixture(),
            new DefaultSubmodel.Builder().id(SECOND_ID).idShort("Second").build());
    public final AtomicReference<RequestContext> lastContext = new AtomicReference<>();

    public static Submodel fixture() {
        try (var in = FixtureProvider.class.getResourceAsStream("/fixtures/fixture-submodel.json")) {
            return AasJson.mapper().readValue(in, Submodel.class);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @Override
    public boolean handles(String submodelId) {
        return submodels.stream().anyMatch(s -> s.getId().equals(submodelId));
    }

    @Override
    public Optional<Submodel> getSubmodel(String submodelId, RequestContext ctx) {
        lastContext.set(ctx);
        return submodels.stream().filter(s -> s.getId().equals(submodelId)).findFirst();
    }

    /** Returns everything at once; the SDK filters, sorts by id and pages. */
    @Override
    public Page<Submodel> listSubmodels(SubmodelFilter filter, PageRequest page, RequestContext ctx) {
        lastContext.set(ctx);
        return new Page<>(submodels, Optional.empty());
    }
}
```

```java
package org.eclipse.slm.aas.server.spring;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;

import java.net.URI;

import static org.assertj.core.api.Assertions.assertThat;

class SpringAasRequestsTest {

    private static MockHttpServletRequest request(String scheme, String host, int port, String contextPath) {
        var request = new MockHttpServletRequest("GET", contextPath + "/submodels");
        request.setScheme(scheme);
        request.setServerName(host);
        request.setServerPort(port);
        request.setContextPath(contextPath);
        return request;
    }

    @Test
    void baseUrlOmitsDefaultPortsAndKeepsTheContextPath() {
        assertThat(SpringAasRequests.baseUrl(request("https", "slm.example.com", 443, "/ctx")))
                .isEqualTo(URI.create("https://slm.example.com/ctx"));
        assertThat(SpringAasRequests.baseUrl(request("http", "localhost", 80, "")))
                .isEqualTo(URI.create("http://localhost"));
        assertThat(SpringAasRequests.baseUrl(request("http", "localhost", 8080, "")))
                .isEqualTo(URI.create("http://localhost:8080"));
        assertThat(SpringAasRequests.baseUrl(request("https", "::1", 8443, "")))
                .isEqualTo(URI.create("https://[::1]:8443"));
    }
}
```

```java
package org.eclipse.slm.aas.server.spring;

import org.eclipse.slm.aas.server.core.endpoint.AasEndpoint;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.boot.test.context.runner.WebApplicationContextRunner;
import org.springframework.web.servlet.function.RouterFunction;
import org.springframework.web.servlet.function.RouterFunctions;
import org.springframework.web.servlet.function.ServerResponse;

import static org.assertj.core.api.Assertions.assertThat;

class AasServerAutoConfigurationTest {

    private final WebApplicationContextRunner web = new WebApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(AasServerAutoConfiguration.class));

    private static AasEndpoint endpoint() {
        return AasEndpoint.builder("/api").submodels(new FixtureProvider()).build();
    }

    @Test
    void registersARouterFunctionForEndpointBeans() {
        web.withBean("endpoint", AasEndpoint.class, AasServerAutoConfigurationTest::endpoint)
                .run(context -> assertThat(context).hasBean("aasRouterFunction"));
    }

    @Test
    void backsOffWithoutEndpoints() {
        web.run(context -> assertThat(context).doesNotHaveBean("aasRouterFunction"));
    }

    @Test
    void backsOffOutsideServletWebApplications() {
        new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(AasServerAutoConfiguration.class))
                .withBean("endpoint", AasEndpoint.class, AasServerAutoConfigurationTest::endpoint)
                .run(context -> assertThat(context).doesNotHaveBean("aasRouterFunction"));
    }

    @Test
    void backsOffForAnApplicationDefinedRouterFunction() {
        RouterFunction<ServerResponse> own = RouterFunctions.route(request -> false, request -> ServerResponse.ok().build());
        web.withBean("endpoint", AasEndpoint.class, AasServerAutoConfigurationTest::endpoint)
                .withBean("aasRouterFunction", RouterFunction.class, () -> own)
                .run(context -> assertThat(context.getBean("aasRouterFunction")).isSameAs(own));
    }
}
```

- [ ] **Step 3: Run them and see them fail**

```bash
mvn -B verify -Dgpg.skip=true -pl aas.server/aas.server.spring -am -Dtest='org.eclipse.slm.aas.server.spring.**' -Dsurefire.failIfNoSpecifiedTests=false 2>&1 | grep -E 'ERROR.*cannot find symbol|BUILD' | head -5
```

Expected: `cannot find symbol` for `SpringAasRequests` / `AasServerAutoConfiguration`, `BUILD FAILURE`. (`-am` builds `aas.core`, `aas.clients.core`, `aas.test`, `aas.clients.submodel-service`, `aas.clients.submodel-repository` and `aas.server.core` from the reactor; with the `-Dtest` filter they run no tests.)

- [ ] **Step 4: Implement the request conversion**

```java
package org.eclipse.slm.aas.server.spring;

import jakarta.servlet.http.HttpServletRequest;
import org.eclipse.slm.aas.server.core.http.AasRequest;
import org.springframework.util.ClassUtils;
import org.springframework.web.servlet.function.ServerRequest;

import java.net.URI;
import java.security.Principal;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** Turns a Spring {@link ServerRequest} into the core's {@link AasRequest}. */
final class SpringAasRequests {

    private static final boolean OAUTH2_RESOURCE_SERVER_PRESENT = ClassUtils.isPresent(
            "org.springframework.security.oauth2.server.resource.authentication.AbstractOAuth2TokenAuthenticationToken",
            SpringAasRequests.class.getClassLoader());

    private SpringAasRequests() {
    }

    /** The raw path within the application: percent-encoded, without context path and query. */
    static String rawPath(ServerRequest request) {
        return request.requestPath().pathWithinApplication().value();
    }

    static AasRequest from(ServerRequest request) {
        var servlet = request.servletRequest();
        Map<String, List<String>> headers = new LinkedHashMap<>();
        for (var name : Collections.list(servlet.getHeaderNames())) {
            headers.put(name, Collections.list(servlet.getHeaders(name)));
        }
        var principal = request.principal();
        return new AasRequest(servlet.getMethod(), rawPath(request), servlet.getQueryString(), headers,
                baseUrl(servlet), principal, principal.flatMap(SpringAasRequests::bearerToken),
                servlet::getInputStream);
    }

    /**
     * {@code scheme://host[:port]/contextPath} as the client sees it. Behind a proxy this is only right with
     * {@code server.forward-headers-strategy}; set {@code AasEndpoint.Builder.externalBaseUrl} otherwise.
     */
    static URI baseUrl(HttpServletRequest servlet) {
        var scheme = servlet.getScheme();
        var port = servlet.getServerPort();
        var defaultPort = ("http".equals(scheme) && port == 80) || ("https".equals(scheme) && port == 443);
        var host = servlet.getServerName();
        if (host.contains(":") && !host.startsWith("[")) {
            host = "[" + host + "]";
        }
        return URI.create(scheme + "://" + host + (defaultPort || port < 0 ? "" : ":" + port)
                + servlet.getContextPath());
    }

    private static Optional<String> bearerToken(Principal principal) {
        return OAUTH2_RESOURCE_SERVER_PRESENT ? OAuth2Tokens.tokenValue(principal) : Optional.empty();
    }

    /** Only loaded when spring-security-oauth2-resource-server is on the classpath. */
    private static final class OAuth2Tokens {

        static Optional<String> tokenValue(Principal principal) {
            if (principal instanceof org.springframework.security.oauth2.server.resource.authentication
                    .AbstractOAuth2TokenAuthenticationToken<?> token) {
                return Optional.of(token.getToken().getTokenValue());
            }
            return Optional.empty();
        }
    }
}
```

- [ ] **Step 5: Implement the router function and the auto-configuration**

```java
package org.eclipse.slm.aas.server.spring;

import org.eclipse.slm.aas.server.core.endpoint.AasEndpoint;
import org.eclipse.slm.aas.server.core.handler.AasEndpointHandler;
import org.springframework.web.servlet.function.RouterFunction;
import org.springframework.web.servlet.function.RouterFunctions;
import org.springframework.web.servlet.function.ServerResponse;

import java.util.List;
import java.util.Objects;

/**
 * Builds the Spring {@link RouterFunction} of {@link AasEndpoint}s. A route matches only the API roots below an
 * endpoint's base path ({@link AasEndpointHandler#matches(String)}), because router functions take precedence over
 * {@code @RequestMapping} controllers: all other paths stay with the application.
 */
public final class AasRouterFunctions {

    private AasRouterFunctions() {
    }

    /**
     * One route per endpoint, in the given order.
     *
     * @throws IllegalArgumentException if {@code endpoints} is empty
     */
    public static RouterFunction<ServerResponse> of(List<AasEndpoint> endpoints) {
        Objects.requireNonNull(endpoints, "endpoints");
        if (endpoints.isEmpty()) {
            throw new IllegalArgumentException("At least one AasEndpoint is required");
        }
        RouterFunction<ServerResponse> routes = null;
        for (var endpoint : endpoints) {
            var route = of(new AasEndpointHandler(endpoint));
            routes = routes == null ? route : routes.and(route);
        }
        return routes;
    }

    /** The route of one handler. */
    public static RouterFunction<ServerResponse> of(AasEndpointHandler handler) {
        Objects.requireNonNull(handler, "handler");
        return RouterFunctions.route(request -> handler.matches(SpringAasRequests.rawPath(request)), request -> {
            var response = handler.handle(SpringAasRequests.from(request));
            var builder = ServerResponse.status(response.status());
            response.headers().forEach((name, values) -> builder.header(name, values.toArray(String[]::new)));
            return builder.build((servletRequest, servletResponse) -> {
                response.body().writeTo(servletResponse.getOutputStream());
                return null;
            });
        });
    }
}
```

```java
package org.eclipse.slm.aas.server.spring;

import org.eclipse.slm.aas.server.core.endpoint.AasEndpoint;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.web.servlet.function.RouterFunction;
import org.springframework.web.servlet.function.ServerResponse;

/**
 * Serves every {@link AasEndpoint} bean of a servlet web application through one {@link RouterFunction} bean named
 * {@code aasRouterFunction} (in bean order, see {@link org.springframework.core.annotation.Order}). Define a bean of
 * that name to take over the registration.
 */
@AutoConfiguration
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
@ConditionalOnClass(RouterFunction.class)
public class AasServerAutoConfiguration {

    @Bean
    @ConditionalOnBean(AasEndpoint.class)
    @ConditionalOnMissingBean(name = "aasRouterFunction")
    public RouterFunction<ServerResponse> aasRouterFunction(ObjectProvider<AasEndpoint> endpoints) {
        return AasRouterFunctions.of(endpoints.orderedStream().toList());
    }
}
```

`src/main/resources/META-INF/spring/org.springframework.boot.autoconfigure.AutoConfiguration.imports` (one line):

```text
org.eclipse.slm.aas.server.spring.AasServerAutoConfiguration
```

- [ ] **Step 6: Run the tests**

```bash
mvn -B verify -Dgpg.skip=true -pl aas.server/aas.server.spring -am -Dtest='org.eclipse.slm.aas.server.spring.**' -Dsurefire.failIfNoSpecifiedTests=false 2>&1 | grep -E 'Tests run: [0-9]+, Failures: [0-9]+, Errors: [0-9]+, Skipped: [0-9]+$|BUILD'
```

Expected: `Tests run: 5, Failures: 0, Errors: 0, Skipped: 0`, `BUILD SUCCESS`.

- [ ] **Step 7: Commit**

```bash
git add aas.server/pom.xml aas.server/aas.server.spring/pom.xml aas.server/aas.server.spring/src
git commit -m "feat(server): Add aas.server.spring, which serves AasEndpoint beans through a RouterFunction"
```

### Task 11: HTTP contract tests with the SDK client

A Boot application with three endpoints: V3.0 below `/v30/{tenant}` (base-path variable), V3.1 below `/v31`, V3.2 below `/v32`; an application controller with `/v32/health` and `/v32/shells` (must stay with the application); Spring Security as an OAuth2 resource server whose test `JwtDecoder` accepts tokens `t-<user>`, with `permitAll`, so anonymous and authenticated calls both reach the endpoints. The client tests use `SubmodelRepositoryClient` with `detectProfile(DetectionFallback.FAIL)`, so the version and profile come from `/description`; every body is read back with AAS4J by the client. Status codes and caller propagation are tested with the JDK `HttpClient`.

**Files:**
- Test: `aas.server/aas.server.spring/src/test/java/org/eclipse/slm/aas/server/spring/TestApplication.java`, `SubmodelRepositoryContractTest.java`, `HttpBehaviourTest.java`

These tests exercise code that already exists (Tasks 2 – 10); they are the acceptance tests of the phase. Write all three files, then run them.

- [ ] **Step 1: Write the test application**

```java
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
```

- [ ] **Step 2: Write the client contract test**

```java
package org.eclipse.slm.aas.server.spring;

import org.eclipse.digitaltwin.aas4j.v3.model.Environment;
import org.eclipse.digitaltwin.aas4j.v3.model.Submodel;
import org.eclipse.digitaltwin.aas4j.v3.model.SubmodelElement;
import org.eclipse.digitaltwin.aas4j.v3.model.KeyTypes;
import org.eclipse.slm.aas.clients.core.profile.DetectionFallback;
import org.eclipse.slm.aas.clients.core.profile.OperationNotSupportedByProfileException;
import org.eclipse.slm.aas.clients.submodelrepository.SubmodelFilter;
import org.eclipse.slm.aas.clients.submodelrepository.SubmodelRepositoryClient;
import org.eclipse.slm.aas.core.json.AasJson;
import org.eclipse.slm.aas.core.modifier.Modifiers;
import org.eclipse.slm.aas.core.paging.PageRequest;
import org.eclipse.slm.aas.core.profile.SubmodelRepositoryProfile;
import org.eclipse.slm.aas.core.serialization.SerializationFormat;
import org.eclipse.slm.aas.core.version.ApiVersion;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;

import java.util.List;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.eclipse.slm.aas.server.spring.FixtureProvider.FIXTURE_ID;
import static org.eclipse.slm.aas.server.spring.FixtureProvider.SECOND_ID;

/** The SDK's own Submodel Repository client against the three endpoints of {@link TestApplication}. */
@SpringBootTest(classes = TestApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class SubmodelRepositoryContractTest {

    @LocalServerPort
    int port;

    static Stream<Arguments> endpoints() {
        return Stream.of(Arguments.of("/v30/tenant-1", ApiVersion.V3_0), Arguments.of("/v31", ApiVersion.V3_1),
                Arguments.of("/v32", ApiVersion.V3_2));
    }

    private SubmodelRepositoryClient client(String basePath) {
        return SubmodelRepositoryClient.builder("http://localhost:" + port + basePath)
                .detectProfile(DetectionFallback.FAIL).build();
    }

    @ParameterizedTest
    @MethodSource("endpoints")
    void clientDetectsTheReadProfileAndTheVersion(String basePath, ApiVersion version) {
        var client = client(basePath);

        assertThat(client.apiVersion()).isEqualTo(version);
        assertThat(client.activeProfiles().profiles())
                .containsExactly(SubmodelRepositoryProfile.of(version, "SSP-002").orElseThrow());
    }

    @ParameterizedTest
    @MethodSource("endpoints")
    void readsSubmodelsAndTheirRepresentations(String basePath, ApiVersion version) {
        var client = client(basePath);

        assertThat(client.getSubmodel(FIXTURE_ID)).isEqualTo(FixtureProvider.fixture());
        assertThat(client.findSubmodel("urn:missing")).isEmpty();
        var submodel = client.submodel(FIXTURE_ID);
        assertThat(submodel.getSubmodelMetadata().getSubmodelElements()).isEmpty();
        assertThat(submodel.getSubmodelValue().get("Nameplate.Address.City").toString()).contains("Berlin");
        assertThat(submodel.getSubmodelReference().getKeys().getFirst().getType()).isEqualTo(KeyTypes.SUBMODEL);
        assertThat(submodel.getSubmodelPath(Modifiers.of(Modifiers.Level.CORE))).hasSize(10).contains("Nameplate", "Device");
        assertThat(submodel.getSubmodel(Modifiers.of(Modifiers.Level.CORE)).getSubmodelElements()).hasSize(10);
    }

    @ParameterizedTest
    @MethodSource("endpoints")
    void listsSubmodelsWithPagingAndFilters(String basePath, ApiVersion version) {
        var client = client(basePath);

        var first = client.getAllSubmodels(PageRequest.of(1));
        assertThat(first.items()).extracting(Submodel::getId).containsExactly(FIXTURE_ID);
        assertThat(client.getAllSubmodels(new PageRequest(1, first.nextCursor().orElseThrow())).items())
                .extracting(Submodel::getId).containsExactly(SECOND_ID);
        assertThat(client.streamAllSubmodels(1)).extracting(Submodel::getId).containsExactly(FIXTURE_ID, SECOND_ID);
        var bySemanticId = SubmodelFilter.none().withSemanticId("urn:aas-sdk:test:semantic:fixture");
        assertThat(client.getAllSubmodels(bySemanticId, PageRequest.unpaged()).items()).hasSize(1);
        assertThat(client.getAllSubmodels(SubmodelFilter.none().withIdShort("Second"), PageRequest.unpaged()).items())
                .extracting(Submodel::getId).containsExactly(SECOND_ID);
        assertThat(client.getAllSubmodelsMetadata(SubmodelFilter.none(), PageRequest.unpaged()).items()).hasSize(2);
        assertThat(client.getAllSubmodelsValue(SubmodelFilter.none(), PageRequest.unpaged()).items()).hasSize(2);
        assertThat(client.getAllSubmodelsReference(SubmodelFilter.none(), PageRequest.unpaged()).items()).hasSize(2);
        assertThat(client.getAllSubmodelsPath(bySemanticId, PageRequest.unpaged(), Modifiers.of(Modifiers.Level.CORE)).items())
                .hasSize(10);
    }

    @ParameterizedTest
    @MethodSource("endpoints")
    void readsSubmodelElements(String basePath, ApiVersion version) {
        var submodel = client(basePath).submodel(FIXTURE_ID);

        assertThat(submodel.streamAllSubmodelElements(3)).extracting(SubmodelElement::getIdShort).hasSize(10)
                .startsWith("Temperature", "Count", "Enabled");
        var values = submodel.getAllSubmodelElementsValue(PageRequest.of(4));
        assertThat(values.hasNext()).isTrue();
        assertThat(submodel.getAllSubmodelElementsMetadata(PageRequest.unpaged()).items()).hasSize(10);
        assertThat(submodel.getAllSubmodelElementsReference(PageRequest.of(2)).items()).hasSize(2);
        assertThat(submodel.getAllSubmodelElementsPath(PageRequest.unpaged()).items())
                .contains("Nameplate.Address.City", "Readings[1]", "Device.Status");

        assertThat(submodel.getSubmodelElement("Nameplate.Address.City").getIdShort()).isEqualTo("City");
        assertThat(submodel.getSubmodelElementValue("Readings[1]").root().toString()).contains("2");
        assertThat(submodel.getSubmodelElementMetadata("Temperature").getIdShort()).isEqualTo("Temperature");
        assertThat(submodel.getSubmodelElementReference("Readings[1]").getKeys()).hasSize(3);
        assertThat(submodel.getSubmodelElementPath("Nameplate")).containsExactly("Nameplate", "Nameplate.Serial",
                "Nameplate.Address", "Nameplate.Address.City");
        assertThat(submodel.findSubmodelElement("Missing")).isEmpty();
    }

    @ParameterizedTest
    @MethodSource("endpoints")
    void generatesTheJsonSerialization(String basePath, ApiVersion version) throws Exception {
        var attachment = client(basePath).generateSerialization(List.of(), List.of(FIXTURE_ID), false,
                SerializationFormat.JSON);

        assertThat(attachment.contentType()).startsWith("application/json");
        var environment = AasJson.mapper().readValue(attachment.content(), Environment.class);
        assertThat(environment.getSubmodels()).containsExactly(FixtureProvider.fixture());
    }

    @ParameterizedTest
    @MethodSource("endpoints")
    void theClientRefusesWritesBecauseTheProfileIsReadOnly(String basePath, ApiVersion version) {
        var client = client(basePath);

        assertThatThrownBy(() -> client.putSubmodel(FixtureProvider.fixture()))
                .isInstanceOf(OperationNotSupportedByProfileException.class);
    }
}
```

- [ ] **Step 3: Write the HTTP behaviour test**

```java
package org.eclipse.slm.aas.server.spring;

import com.fasterxml.jackson.databind.JsonNode;
import org.eclipse.slm.aas.core.id.IdEncoder;
import org.eclipse.slm.aas.core.json.AasJson;
import org.eclipse.slm.aas.core.version.ApiVersion;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** Status codes, error bodies, coexistence and caller propagation over real HTTP. */
@SpringBootTest(classes = TestApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class HttpBehaviourTest {

    private static final String FIXTURE = IdEncoder.encode(FixtureProvider.FIXTURE_ID);

    @LocalServerPort
    int port;

    @Autowired
    FixtureProvider provider;

    private final HttpClient http = HttpClient.newHttpClient();

    private HttpResponse<String> send(String method, String path, String... headers) throws Exception {
        var builder = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .method(method, HttpRequest.BodyPublishers.noBody());
        if (headers.length > 0) {
            builder.headers(headers);
        }
        return http.send(builder.build(), HttpResponse.BodyHandlers.ofString());
    }

    private static JsonNode firstMessage(HttpResponse<String> response) throws Exception {
        assertThat(response.headers().firstValue("Content-Type")).hasValueSatisfying(type ->
                assertThat(type).startsWith("application/json"));
        return AasJson.mapper().readTree(response.body()).get("messages").get(0);
    }

    @Test
    void errorsAreSpecificationResults() throws Exception {
        var notFound = send("GET", "/v32/submodels/" + IdEncoder.encode("urn:missing"));
        assertThat(notFound.statusCode()).isEqualTo(404);
        assertThat(firstMessage(notFound).get("text").asText()).isEqualTo("Submodel 'urn:missing' not found");

        assertThat(send("GET", "/v32/submodels/" + FIXTURE + "/unknown").statusCode()).isEqualTo(404);
        var badLimit = send("GET", "/v32/submodels?limit=0");
        assertThat(badLimit.statusCode()).isEqualTo(400);
        assertThat(firstMessage(badLimit).get("code").asText()).isEqualTo("400");
        assertThat(send("GET", "/v32/submodels/" + FIXTURE + "/$metadata?level=core").statusCode()).isEqualTo(400);
    }

    @Test
    void writesAndLaterFeaturesAre501AndUnknownMethods405() throws Exception {
        var post = send("POST", "/v32/submodels");
        assertThat(post.statusCode()).isEqualTo(501);
        assertThat(firstMessage(post).get("text").asText()).isEqualTo("POST /submodels is not implemented by this server");
        assertThat(send("GET", "/v32/submodels/" + FIXTURE + "/submodel-elements/Manual/attachment").statusCode())
                .isEqualTo(501);
        var delete = send("DELETE", "/v32/submodels");
        assertThat(delete.statusCode()).isEqualTo(405);
        assertThat(delete.headers().firstValue("Allow")).contains("GET, POST");
    }

    @Test
    void encodedBracketsAndDollarSegmentsReachTheEndpoint() throws Exception {
        var response = send("GET", "/v32/submodels/" + FIXTURE + "/submodel-elements/Readings%5B1%5D/%24value");

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.body()).isEqualTo("2");
    }

    @Test
    void applicationRoutesBelowTheBasePathStayWithTheApplication() throws Exception {
        assertThat(send("GET", "/v32/health").body()).isEqualTo("app-health");
        assertThat(send("GET", "/v32/shells").body()).isEqualTo("app-shells");
    }

    @Test
    void providersSeeVersionPathVariablesCallerAndBaseUrl() throws Exception {
        var response = send("GET", "/v30/tenant-7/submodels/" + FIXTURE, "Authorization", "Bearer t-alice");

        assertThat(response.statusCode()).isEqualTo(200);
        var ctx = provider.lastContext.get();
        assertThat(ctx.apiVersion()).isEqualTo(ApiVersion.V3_0);
        assertThat(ctx.pathVariables()).isEqualTo(Map.of("tenant", "tenant-7"));
        assertThat(ctx.principal()).hasValueSatisfying(p -> assertThat(p.getName()).isEqualTo("alice"));
        assertThat(ctx.bearerToken()).contains("t-alice");
        assertThat(ctx.externalBaseUrl()).isEqualTo(URI.create("http://localhost:" + port));
    }

    @Test
    void anonymousCallersHaveNoPrincipalAndInvalidTokensAreRejectedBySecurity() throws Exception {
        send("GET", "/v32/submodels/" + FIXTURE);
        assertThat(provider.lastContext.get().principal()).isEmpty();
        assertThat(provider.lastContext.get().bearerToken()).isEmpty();

        assertThat(send("GET", "/v32/submodels/" + FIXTURE, "Authorization", "Bearer invalid").statusCode())
                .isEqualTo(401);
    }
}
```

- [ ] **Step 4: Run the tests**

Command of Task 10, Step 6. Expected: `Tests run: 29, Failures: 0, Errors: 0, Skipped: 0`, `BUILD SUCCESS`. If a contract test fails, fix the core, not the test: the client is the reference of the SDK's reading of the specification.

- [ ] **Step 5: Commit**

```bash
git add aas.server/aas.server.spring/src/test/java/org/eclipse/slm/aas/server/spring/TestApplication.java \
        aas.server/aas.server.spring/src/test/java/org/eclipse/slm/aas/server/spring/SubmodelRepositoryContractTest.java \
        aas.server/aas.server.spring/src/test/java/org/eclipse/slm/aas/server/spring/HttpBehaviourTest.java
git commit -m "test(server): Exercise the Submodel Repository endpoints with the SDK client in V3.0, V3.1 and V3.2"
```

### Task 12: BaSyx comparison

The fixture is posted to BaSyx `aas-environment` m15 (Testcontainers, `aas.test`) and served by the V3.0 endpoint of `TestApplication`; the normalised JSON of both must be equal. What BaSyx m15 does not implement alike is listed in the class javadoc (verified facts, Part A).

**Files:**
- Test: `aas.server/aas.server.spring/src/test/java/org/eclipse/slm/aas/server/spring/BasyxComparisonTest.java`

- [ ] **Step 1: Write the test**

```java
package org.eclipse.slm.aas.server.spring;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import org.eclipse.slm.aas.clients.submodelrepository.SubmodelRepositoryClient;
import org.eclipse.slm.aas.core.id.IdEncoder;
import org.eclipse.slm.aas.core.json.AasJson;
import org.eclipse.slm.aas.core.version.ApiVersion;
import org.eclipse.slm.aas.testcontainers.AasEnvironmentTestContainer;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.Comparator;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Compares the V3.0 endpoint with BaSyx (aas-environment, see {@code BasyxImages}) for the representations both
 * implement alike. Not compared, because BaSyx m15 answers 404 or ignores the modifier: {@code $reference},
 * {@code $path}, element {@code $metadata}, the representations of the element list, and {@code level=core}.
 * Normalised: object key order, ValueOnly scalars as text (BaSyx writes every value as a string), empty
 * {@code specificAssetIds} (BaSyx adds them to Entity values), and element lists ordered by idShort (BaSyx sorts).
 */
@Testcontainers
@SpringBootTest(classes = TestApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class BasyxComparisonTest {

    @Container
    static final AasEnvironmentTestContainer BASYX = AasEnvironmentTestContainer.builder().build();

    private static final String FIXTURE = IdEncoder.encode(FixtureProvider.FIXTURE_ID);

    @LocalServerPort
    int port;

    private final HttpClient http = HttpClient.newHttpClient();

    @BeforeAll
    static void uploadFixture() {
        SubmodelRepositoryClient.builder(BASYX.getExternalUrl()).apiVersion(ApiVersion.V3_0).allowAllOperations()
                .build().postSubmodel(FixtureProvider.fixture());
    }

    private JsonNode get(String baseUrl, String path) throws Exception {
        var response = http.send(HttpRequest.newBuilder(URI.create(baseUrl + path)).GET().build(),
                HttpResponse.BodyHandlers.ofByteArray());
        assertThat(response.statusCode()).as(baseUrl + path).isEqualTo(200);
        return AasJson.mapper().readTree(response.body());
    }

    private void assertSameAsBasyx(String path, boolean valueOnly) throws Exception {
        var ours = normalise(get("http://localhost:" + port + "/v30/tenant-1", path), valueOnly);
        var basyx = normalise(get(BASYX.getExternalUrl(), path), valueOnly);
        assertThat(ours).as(path).isEqualTo(basyx);
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "/$metadata", "/submodel-elements"})
    void submodelRepresentationsMatch(String suffix) throws Exception {
        assertSameAsBasyx("/submodels/" + FIXTURE + suffix, false);
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "?extent=withBlobValue", "?level=deep"})
    void submodelValueMatches(String query) throws Exception {
        assertSameAsBasyx("/submodels/" + FIXTURE + "/$value" + query, true);
    }

    @ParameterizedTest
    @ValueSource(strings = {"Temperature", "Count", "Enabled", "Name", "Limits", "Manual", "Ref", "Nameplate",
            "Nameplate.Address.City", "Readings", "Readings%5B1%5D", "Device"})
    void elementsAndTheirValuesMatch(String path) throws Exception {
        assertSameAsBasyx("/submodels/" + FIXTURE + "/submodel-elements/" + path, false);
        assertSameAsBasyx("/submodels/" + FIXTURE + "/submodel-elements/" + path + "/$value", true);
    }

    static JsonNode normalise(JsonNode node, boolean valueOnly) {
        if (node.isObject()) {
            var copy = JsonNodeFactory.instance.objectNode();
            node.properties().forEach(entry -> {
                var value = entry.getValue();
                if (entry.getKey().equals("specificAssetIds") && value.isArray() && value.isEmpty()) {
                    return;
                }
                if (entry.getKey().equals("paging_metadata")) {
                    return;
                }
                copy.set(entry.getKey(), normalise(value, valueOnly));
            });
            return copy;
        }
        if (node.isArray()) {
            var items = new ArrayList<JsonNode>();
            node.forEach(item -> items.add(normalise(item, valueOnly)));
            if (items.stream().allMatch(item -> item.isObject() && item.has("idShort") && item.has("modelType"))) {
                items.sort(Comparator.comparing(item -> item.get("idShort").asText()));
            }
            ArrayNode array = JsonNodeFactory.instance.arrayNode();
            items.forEach(array::add);
            return array;
        }
        if (valueOnly && node.isValueNode() && !node.isNull()) {
            return JsonNodeFactory.instance.textNode(node.asText());
        }
        return node;
    }
}
```

- [ ] **Step 2: Run the tests (needs Docker)**

Command of Task 10, Step 6. Expected: `Tests run: 47, Failures: 0, Errors: 0, Skipped: 0`, `BUILD SUCCESS` (18 comparisons: 3 submodel representations, 3 `$value` variants, 12 elements with their `$value`).

- [ ] **Step 3: Commit**

```bash
git add aas.server/aas.server.spring/src/test/java/org/eclipse/slm/aas/server/spring/BasyxComparisonTest.java
git commit -m "test(server): Compare the Submodel Repository responses with BaSyx milestone-15"
```

### Task 13: Server modules in `aas.bom`

**Files:**
- Modify: `aas.bom/pom.xml`, `aas.bom/src/it/spring-cloud-consumer/pom.xml`, `aas.bom/src/it/spring-cloud-consumer/verify.groovy`

- [ ] **Step 1: Extend the consumer check (the test)**

In `aas.bom/src/it/spring-cloud-consumer/pom.xml`, after the `aas.repositories` dependency, add:

```xml
        <dependency>
            <groupId>org.eclipse.slm</groupId>
            <artifactId>aas.server.core</artifactId>
        </dependency>
        <dependency>
            <groupId>org.eclipse.slm</groupId>
            <artifactId>aas.server.spring</artifactId>
        </dependency>
```

In `aas.bom/src/it/spring-cloud-consumer/verify.groovy`, replace

```groovy
// All SDK artifacts the BOM manages: aas.core, the ten aas.clients.* modules, aas.model, aas.repositories
def sdkArtifacts = ['aas.core', 'aas.model', 'aas.repositories'] + [
```

with

```groovy
// All SDK artifacts the BOM manages: aas.core, the ten aas.clients.* modules, aas.model, aas.repositories and the
// two aas.server.* modules
def sdkArtifacts = ['aas.core', 'aas.model', 'aas.repositories', 'aas.server.core', 'aas.server.spring'] + [
```

and `assert sdkArtifacts.size() == 13` with `assert sdkArtifacts.size() == 15`.

- [ ] **Step 2: Run the check and see it fail**

```bash
mvn -B verify -Dgpg.skip=true -pl aas.bom 2>&1 | grep -E 'Passed: [0-9]+, Failed|BUILD'
```

Expected: `Passed: 0, Failed: 1, Errors: 0, Skipped: 0`, `BUILD FAILURE` (the consumer's server dependencies have no managed version). `aas.bom` is parentless and depends on no module, so `-pl aas.bom` alone is safe.

- [ ] **Step 3: Manage the server modules**

In `aas.bom/pom.xml`, after the `aas.repositories` entry of `dependencyManagement` (before the comment `<!-- Feign: … -->`), add:

```xml
            <!-- AAS SDK: server -->
            <dependency>
                <groupId>org.eclipse.slm</groupId>
                <artifactId>aas.server.core</artifactId>
                <version>${project.version}</version>
            </dependency>
            <dependency>
                <groupId>org.eclipse.slm</groupId>
                <artifactId>aas.server.spring</artifactId>
                <version>${project.version}</version>
            </dependency>
```

- [ ] **Step 4: Run the check**

Command of Step 2. Expected: `Passed: 1, Failed: 0, Errors: 0, Skipped: 0` (twice), `BUILD SUCCESS`.

- [ ] **Step 5: Commit**

```bash
git add aas.bom/pom.xml aas.bom/src/it/spring-cloud-consumer/pom.xml aas.bom/src/it/spring-cloud-consumer/verify.groovy
git commit -m "build(bom): Manage aas.server.core and aas.server.spring"
```

### Task 14: Spec update and final verification

`docs/server/README.md` and the migration guides are phase 6; OpenAPI groups too. This task only records what phase 2 decided.

**Files:**
- Modify: `docs/superpowers/specs/2026-12-04-aas-server-redesign-design.md`

- [ ] **Step 1: Edit the spec**

Apply these 8 replacements (each old text occurs exactly once):

1. *Status.* Replace

```markdown
**Status:** Approved design; phase 1 implemented (`aas.core`, `aas.bom`; final list in §2.1)
```

with

```markdown
**Status:** Approved design; phases 1 and 2 implemented (phase 1: `aas.core`, `aas.bom`, final list in §2.1; phase 2: `aas.server.core`, `aas.server.spring` with the Submodel Repository read profile, notes in §3.2, §3.5 – §3.7 and §5)
```

2. *§2.1: the `$value` list envelope.* Replace

```markdown
| Paging | `paging.Page`, `PageRequest`, `PagingMetadata`, `PagedResultDto`, `Pages` |
```

with

```markdown
| Paging | `paging.Page`, `PageRequest`, `PagingMetadata`, `PagedResultDto`, `Pages`; since phase 2 `PagedValueResultDto` (writer of the `$value` list envelope, used by the server) |
```

3. *§3.2: cursor format.* Replace

```markdown
- **Lists** merge all providers. The cursor is opaque: Base64URL of "provider index + inner cursor".
```

with

```markdown
- **Lists** merge all providers. The cursor is opaque: Base64URL of "provider index + inner cursor".
  Phase 2: `1:<index>:<B|N|S>:<inner>` (B: start the provider, N: its native cursor, S: SDK paging after the last id); element lists page over the top-level elements with `e:<offset>`; foreign cursors answer 400; without `limit` the whole list is returned.
```

4. *§3.5: external base URL.* Replace

```markdown
- **External base URL:** from the request, honouring `X-Forwarded-*` through Spring's `ForwardedHeaderFilter`, or set per endpoint.
```

with

```markdown
- **External base URL:** from the request, honouring `X-Forwarded-*` through Spring's `ForwardedHeaderFilter`, or set per endpoint.
  Phase 2: the adapter uses scheme, host, port (default ports omitted) and context path of the servlet request. With `server.forward-headers-strategy=framework`, `X-Forwarded-Proto/Host/Port` are applied; `X-Forwarded-Prefix` was not, so deployments behind a path-rewriting proxy set `externalBaseUrl`.
```

5. *§3.6: methods the server does not serve.* Replace

```markdown
- **Error body.** Every error answer is the specification's `Result` with `messages` (`messageType`, `text`, `code`, `correlationId`, `timestamp`).
```

with

```markdown
- **Error body.** Every error answer is the specification's `Result` with `messages` (`messageType`, `text`, `code`, `correlationId`, `timestamp`).
- **Methods.** A method the specification defines for a path but the server does not serve answers 501; any other method 405 with `Allow` (`MethodNotAllowedException`). Routes of a later API version are unknown (404) on older endpoints.
```

6. *§3.7: caller.* Replace

```markdown
  - `principal` comes from the `SecurityContext`, and `bearerToken` from `JwtAuthenticationToken`; Spring Security is optional.
```

with

```markdown
  - `principal` comes from the `SecurityContext`, and `bearerToken` from `JwtAuthenticationToken`; Spring Security is optional.
    Phase 2: `principal` is `ServerRequest.principal()`; `bearerToken` is read from any `AbstractOAuth2TokenAuthenticationToken` (JWT and opaque tokens) when `spring-security-oauth2-resource-server` is present.
```

7. *§3.7: registration.* Replace

```markdown
- **Auto-configuration** is active when the module is on the classpath. A component scan of `org.eclipse.slm.aas` is no longer needed.
```

with

```markdown
- **Auto-configuration** is active when the module is on the classpath. A component scan of `org.eclipse.slm.aas` is no longer needed.
  Phase 2: `AasServerAutoConfiguration` registers one `RouterFunction` bean `aasRouterFunction` for all `AasEndpoint` beans of a servlet web application. Router functions take precedence over controllers, so a route matches only the API roots (`submodels`, `description`, `serialization`, `query`) below an endpoint's base path. Responses are written by the core with its own mapper, bypassing Spring's message converters.
```

8. *§5: phase 2 done, `/serialization` moved.* Replace

```markdown
| 2 | `aas.server.core` + `aas.server.spring` (foundation): providers, `TypedSubmodelProvider`, `AasEndpoint`, read access to the Submodel Repository (elements, `$value`, `$metadata`, `$reference`, `$path`, `level`/`extent`, paging), errors, `/description`, base-path variables, AAS4J mapper, `RequestContext`, URL building. |
| 3 | Shells and concept descriptions, read access: AAS Repository with superpaths, `submodelIdsOf`, `TypedShellProvider`, AAS Service form, Concept Description Repository, `/serialization`. |
```

with

```markdown
| 2 | `aas.server.core` + `aas.server.spring` (foundation): providers, `TypedSubmodelProvider`, `AasEndpoint`, read access to the Submodel Repository (elements, `$value`, `$metadata`, `$reference`, `$path`, `level`/`extent`, paging), errors, `/description`, base-path variables, AAS4J mapper, `RequestContext`, URL building. `/serialization` was pulled forward as JSON of submodels (part of SSP-002, which `/description` announces). **Done** (`docs/superpowers/plans/2026-12-04-server-phase2-core-submodels.md`). |
| 3 | Shells and concept descriptions, read access: AAS Repository with superpaths, `submodelIdsOf`, `TypedShellProvider`, AAS Service form, Concept Description Repository, `/serialization` with shells, concept descriptions, XML and AASX. |
```

- [ ] **Step 2: Commit the spec**

```bash
git add docs/superpowers/specs/2026-12-04-aas-server-redesign-design.md
git commit -m "docs: Record the phase 2 decisions and mark server phase 2 as done"
```

- [ ] **Step 3: Final full build from a clean tree**

```bash
git status --short
mvn -B clean verify -Dgpg.skip=true > /tmp/aas-build.log 2>&1; grep -E 'BUILD|Tests run: [0-9]+, Failures: [0-9]+, Errors: [0-9]+, Skipped: [0-9]+$' /tmp/aas-build.log | awk -F'[:,]' '/Tests run/ {r+=$2; s+=$8} /BUILD/ {print} END {print "total", r, "skipped", s}'
for d in aas.core aas.clients/aas.clients.* aas.model aas.repositories aas.test aas.server/aas.server.*; do [ -d $d/target/surefire-reports ] && printf '%-55s %s\n' $d "$(perl -ne '$t+=$1 if /<testsuite\b[^>]*\btests="(\d+)"/; END{print $t+0}' $d/target/surefire-reports/TEST-*.xml)"; done
grep -E 'Passed: [0-9]+, Failed' /tmp/aas-build.log
```

Expected: `git status --short` lists only the untracked `.claude/` and `docs/superpowers/plans/2026-09-17-aas-operation-invoke.md` (if present); `[INFO] BUILD SUCCESS`; `total 1108 skipped 1`; per module `aas.core` 357, `aas.clients.aasx-file` 40, `aas.clients.concept-description-repository` 37, `aas.clients.core` 171, `aas.clients.discovery` 38, `aas.clients.shell-registry` 79, `aas.clients.shell-repository` 30, `aas.clients.shell-service` 34, `aas.clients.submodel-registry` 47, `aas.clients.submodel-repository` 38, `aas.clients.submodel-service` 76, `aas.model` 1, `aas.repositories` 12, `aas.test` 1, `aas.server.core` 100, `aas.server.spring` 47; `Passed: 1, Failed: 0, Errors: 0, Skipped: 0` (twice, the BOM consumer check). The build takes about 4 minutes.

- [ ] **Step 4: Final checklist**

Run each command; each expectation must hold.

1. `aas.server.core` is free of Spring and the servlet API (the enforcer checks the dependencies; this checks the sources):

   ```bash
   grep -rlE 'org\.springframework|jakarta\.servlet|import feign\.|org\.eclipse\.slm\.aas\.clients' aas.server/aas.server.core/src/main
   ```

   Expected: no output.

2. The server writes only with its own mapper:

   ```bash
   grep -rn 'AasJson.mapper()' aas.server/*/src/main
   ```

   Expected: no output (tests may use `AasJson.mapper()` to read responses).

3. The auto-configuration is registered and the BOM manages both modules:

   ```bash
   cat aas.server/aas.server.spring/src/main/resources/META-INF/spring/org.springframework.boot.autoconfigure.AutoConfiguration.imports
   grep -c 'aas.server.' aas.bom/pom.xml
   ```

   Expected: `org.eclipse.slm.aas.server.spring.AasServerAutoConfiguration`; `2`.

4. No attribution in the commits of this phase:

   ```bash
   git log --format='%H%n%B' main..HEAD | grep -inE 'co-authored|claude|generated with|anthropic'
   ```

   Expected: no output. (If the branch was created from another base, use that base instead of `main`.)

- [ ] **Step 5: Remove the build log**

```bash
rm -f /tmp/aas-build.log
```

The branch is ready for review and the `--no-ff` merge into `main` (spec §5).

---

## Risks and open questions

1. **SSP-002 and `/attachment`.** `SubmodelRepositoryProfile` SSP-002 (from the submodel service profile) includes `GET …/attachment`, which answers 501 until phase 4 adds `AttachmentProvider`. The announcement is therefore slightly too strong for `File`/`Blob` downloads. Alternative: announce nothing, which breaks `detectProfile()` for every client. Decision 5 keeps SSP-002; phase 4 closes the gap.
2. **`/serialization` pulled forward.** Phase 2 serves it as JSON without shells and concept descriptions (Decision 6); phase 3 must extend `ServiceReads.serialization`, not add a second implementation.
3. **`X-Forwarded-Prefix`.** Not applied to the context path in the probed setup (Spring's `ForwardedHeaderFilter` bean may be needed instead of the Tomcat strategy). SLM behind its gateway should set `externalBaseUrl` until this is verified in phase 5 (registry URLs).
4. **No default page limit.** `GET /submodels` without `limit` asks every provider for everything. Fine for SLM's generated submodels; a configurable default limit can be added to `AasEndpoint.Builder` without breaking the cursor format.
5. **CORS and `OPTIONS`.** `OPTIONS` on an API path is answered 405 by the core unless Spring's CORS processing answers the pre-flight first (it does for `CorsConfigurationSource` beans applied by Spring Security or `WebMvcConfigurer.addCorsMappings` on handler mappings). Not tested in phase 2.
6. **Tomcat and firewall rejections** (`[`, `%2F`, `%25`, `;`, `//`) produce HTML or Boot JSON errors, not a `Result`, because they happen before the router. The SDK client never sends them; other clients may receive a non-specification 400.
