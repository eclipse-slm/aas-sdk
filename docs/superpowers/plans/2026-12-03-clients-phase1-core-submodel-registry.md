# Clients Redesign Phase 1: Core and Submodel Registry Client — Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Build the new shared module `aas.clients.core` (configuration, Feign infrastructure, API version and profile handling, `/description`, errors, paging, query and bulk support) and the first client built on it, `aas.clients.submodel-registry`, covering every endpoint of every Submodel Registry profile from V3.0 to V3.2.

**Architecture:** Each client extends `AbstractAasClient`. On construction, the client resolves its `ActiveProfiles`: from profiles given explicitly, from `GET /description`, or unrestricted. Every public client method calls `require(operation)` before it sends a request. Calls to operations that the active API version or profiles do not offer fail fast with `OperationNotSupportedByProfileException`. HTTP goes through plain OpenFeign (`feign-core`, `feign-jackson`). JSON uses the aas4j `JsonMapperFactory` mapper. HTTP errors map to a typed exception hierarchy that carries the server's `Result` messages. Spring is used only for an optional `@Component` factory per client (`spring-context`, `spring-cloud-commons`).

**Tech Stack:** Java 21, Maven, OpenFeign 13.8 (`feign-core`, `feign-jackson`), aas4j 2.0.2 (`aas4j-dataformat-json`), Spring Framework 6.1 (via Spring Boot 3.3.9 BOM), Spring Cloud Commons 2023.0.3, JUnit 5, AssertJ, Mockito, WireMock 3.13.2, Testcontainers 1.21.4, BaSyx `submodel-registry-log-mem:2.0.0-milestone-15`.

**Spec:** `docs/superpowers/specs/2026-12-03-aas-clients-redesign-design.md`

---

## Context for the engineer

- Repo root: `/home/operation/Development/aas-sdk`. This is a multi-module Maven build. The parent is `pom.xml` (groupId `org.eclipse.slm`, artifactId `aas`, version `1.0.0-SNAPSHOT`). Existing modules: `aas.model`, `aas.repositories`, `aas.clients` (old clients, removed in phase 7; **do not touch in this phase**), `aas.test` (Testcontainers for BaSyx).
- Work happens on the branch `feature/clients-redesign` (it already exists and holds the spec).
- **Commit messages must not contain any AI or co-author attribution lines** (no `Co-Authored-By`, no "Generated with").
- The root POM puts JUnit 5, AssertJ, and `spring-boot-starter-test` (which includes Mockito) on every module's test classpath. You do not need to declare them.
- The old module `aas.clients` contains the package `org.eclipse.slm.aas.clients.submodelregistry`, and the new module reuses that package name. This is intended: the old module is deleted in phase 7, and no module depends on both.
- AAS identifiers in URL paths are Base64URL-encoded (RFC 4648 §5, without padding). Callers always pass raw IDs; the client encodes them.
- AAS Part 2 HTTP error bodies have the form `{"messages":[{"code":"404","messageType":"Exception","text":"...","timestamp":"..."}]}`.
- Facts checked against BaSyx `submodel-registry-log-mem:2.0.0-milestone-15` (on 2026-12-03):
  - `GET /description` → `{"profiles":["https://admin-shell.io/aas/API/3/0/SubmodelRegistryServiceSpecification/SSP-001","https://basyx.org/aas/API/3/0/BaSyxServiceSpecification/SSP-001"]}`
  - `GET /submodel-descriptors?limit=2` → `{"paging_metadata":{"cursor":"dXJuOng6Mw=="},"result":[...]}`; on the last page, `paging_metadata` is `{}`.
  - POST of an existing ID → 409 with a `Result` body. GET or DELETE of an unknown ID → 404 with a `Result` body. PUT of an unknown ID → 404 (V3.0 semantics). A successful PUT → 204.
  - `POST /query/submodel-descriptors` and `/bulk/...` → 500 (not implemented). These are tested only against WireMock.
- Testcontainers 1.20.1 cannot talk to Docker 29 ("client version 1.32 is too old"). Task 1 upgrades it to 1.21.4, which was checked to work.
- Submodel Registry endpoints by profile (from SwaggerHub `SubmodelRegistryServiceSpecification`; note that `V3.1.3_SSP-003` on SwaggerHub is mislabeled, so V3.1.2_SSP-003 was used for the bulk profile):

| Profile | V3.0 | V3.1 | V3.2 | Operations |
|---|---|---|---|---|
| SSP-001 Full | ✓ | ✓ | ✓ | GET/POST `/submodel-descriptors`, GET/PUT/DELETE `/submodel-descriptors/{id}` |
| SSP-002 Read | ✓ | ✓ | ✓ | GET `/submodel-descriptors`, GET `/submodel-descriptors/{id}` |
| SSP-003 Bulk | – | ✓ | ✓ | POST/PUT/DELETE `/bulk/submodel-descriptors` (202 + `Location`), GET `/bulk/status/{handleId}` (200 running / 302 done), GET `/bulk/result/{handleId}` (204 ok / 400 failed + `Result`) |
| SSP-004 Query | – | ✓ | ✓ | POST `/query/submodel-descriptors?limit&cursor` with body `{"$condition":...}` → `{"paging_metadata":{"cursor","resultType"},"result":[descriptor or id string]}` |

  Every profile also has `GET /description`. In all versions, GET `/submodel-descriptors` takes only `limit` and `cursor`.

## File structure

```
pom.xml                                                     (modify: modules, testcontainers + wiremock versions)
aas.test/src/main/java/org/eclipse/slm/aas/testcontainers/
    BasyxImages.java                                        (create: pinned image version)
    AasRegistryTestContainer.java, SubmodelRegistryTestContainer.java,
    AasEnvironmentTestContainer.java, AasDiscoveryTestContainer.java   (modify: use BasyxImages)

aas.clients.core/pom.xml
aas.clients.core/src/main/java/org/eclipse/slm/aas/clients/core/
    version/ApiVersion.java                 API versions V3_0, V3_1, V3_2
    profile/ServiceOperation.java           marker for operations (with minimum version)
    profile/ServiceProfile.java             profile = version + spec name + SSP id + operations
    profile/ProfileUri.java                 parse https://admin-shell.io/aas/API/3/0/<Spec>/SSP-001
    profile/ProfileSelection.java           none / explicit / detect
    profile/DetectionFallback.java          ALLOW_ALL_WITH_WARNING / FAIL
    profile/ActiveProfiles.java             resolved version + profiles; supports()/require()
    profile/ProfileResolver.java            selection + /description → ActiveProfiles
    profile/ProfileDetectionException.java
    profile/OperationNotSupportedByProfileException.java
    description/ServiceDescription.java     DTO of GET /description
    description/DescriptionApi.java         Feign interface
    description/DescriptionClient.java
    error/Message.java, error/Result.java   AAS Result DTOs
    error/AasClientException.java (+ BadRequest/Unauthorized/Forbidden/NotFound/Conflict/NotImplemented/ServerError)
    error/AasErrorDecoder.java              HTTP status → exception
    http/AasJson.java                       aas4j-based ObjectMapper
    http/AasJsonEncoder.java                Feign encoder (runtime type, Content-Type)
    http/IdEncoder.java                     Base64URL without padding
    http/AasClientConfig.java               immutable config
    http/InsecureClient.java                trust-all Feign client
    http/AasFeignClientFactory.java         builds Feign targets
    auth/AuthRequestInterceptor.java (+ Bearer/Basic/ApiKey/OAuth2/JwtAuthenticationToken)
    paging/PageRequest.java, Page.java, PagingMetadata.java, PagedResultDto.java, Pages.java
    query/AasQuery.java, QueryResultDto.java, QueryPage.java
    async/ExecutionState.java, BaseOperationResult.java, BulkHandle.java, BulkStatus.java,
          BulkResult.java, BulkResponses.java, AsyncTimeoutException.java
    client/AbstractAasClient.java, AbstractAasClientBuilder.java
    spring/ServiceUrlResolver.java

aas.clients.submodel-registry/pom.xml
aas.clients.submodel-registry/src/main/java/org/eclipse/slm/aas/clients/submodelregistry/
    SubmodelRegistryOperation.java          operations + per-profile operation sets
    SubmodelRegistryProfile.java            catalog of SSP-001..004 for V3.0..V3.2
    SubmodelRegistryApi.java                Feign interface (CRUD + query)
    SubmodelRegistryBulkApi.java            Feign interface (bulk, raw Response)
    SubmodelRegistryClient.java             public client + Builder
    SubmodelDescriptorNotFoundException.java
    SubmodelRegistryClientFactory.java      Spring @Component
```

**Deliberately deferred** (record them in the spec in Task 21): the BOM module moves to phase 7, when all clients exist (a BOM must not inherit the root POM, which would leak the Spring Boot BOM to consumers). `feign-form` is added in phase 4 (multipart is not needed yet). A typed AAS Query Language DSL is out of scope; `AasQuery` wraps raw JSON.

---

### Task 1: Upgrade Testcontainers and pin BaSyx images

**Files:**
- Modify: `pom.xml` (property `testcontainers.version`)
- Create: `aas.test/src/main/java/org/eclipse/slm/aas/testcontainers/BasyxImages.java`
- Modify: `aas.test/src/main/java/org/eclipse/slm/aas/testcontainers/AasRegistryTestContainer.java`, `SubmodelRegistryTestContainer.java`, `AasEnvironmentTestContainer.java`, `AasDiscoveryTestContainer.java` (the `IMAGE_NAME` constants)

- [ ] **Step 1: Bump Testcontainers**

In `pom.xml`, change `<testcontainers.version>1.20.1</testcontainers.version>` to:

```xml
        <testcontainers.version>1.21.4</testcontainers.version>
```

- [ ] **Step 2: Create `BasyxImages`**

```java
package org.eclipse.slm.aas.testcontainers;

/**
 * Pinned Eclipse BaSyx image version used by all test containers.
 * Keep in sync with the {@code basyx.version} property of the root POM.
 */
public final class BasyxImages {

    public static final String VERSION = "2.0.0-milestone-15";

    private BasyxImages() {
    }

    public static String image(String name) {
        return "eclipsebasyx/" + name + ":" + VERSION;
    }
}
```

- [ ] **Step 3: Use it in the four containers**

Replace each `IMAGE_NAME` constant (leave `AasWebUiTestContainer` unchanged, because the GUI has no milestone tags):

```java
// AasRegistryTestContainer
public static final String IMAGE_NAME = BasyxImages.image("aas-registry-log-mem");
// SubmodelRegistryTestContainer
public static final String IMAGE_NAME = BasyxImages.image("submodel-registry-log-mem");
// AasEnvironmentTestContainer
public static final String IMAGE_NAME = BasyxImages.image("aas-environment");
// AasDiscoveryTestContainer
public static final String IMAGE_NAME = BasyxImages.image("aas-discovery");
```

- [ ] **Step 4: Run the existing tests that use containers**

Run: `mvn -q -pl aas.clients -am verify -Dgpg.skip=true 2>&1 | tail -30`
Expected: BUILD SUCCESS, no "client version 1.32 is too old".
If a test fails **because of the image pin** (it passed with `2.0.0-SNAPSHOT`), stop and report the failing test and its message; do not change the tests.

- [ ] **Step 5: Commit**

```bash
git add pom.xml aas.test/src/main/java/org/eclipse/slm/aas/testcontainers/
git commit -m "test: Upgrade Testcontainers to 1.21.4 and pin BaSyx images to milestone-15"
```

---

### Task 2: Module scaffolding

**Files:**
- Modify: `pom.xml`
- Create: `aas.clients.core/pom.xml`
- Create: `aas.clients.submodel-registry/pom.xml`

- [ ] **Step 1: Register modules and the WireMock version in the root POM**

In `pom.xml`, extend `<modules>`:

```xml
    <modules>
        <module>aas.clients</module>
        <module>aas.clients.core</module>
        <module>aas.clients.submodel-registry</module>
        <module>aas.model</module>
        <module>aas.repositories</module>
        <module>aas.test</module>
    </modules>
```

Add to `<properties>` (after `assertj.version`):

```xml
        <wiremock.version>3.13.2</wiremock.version>
```

- [ ] **Step 2: Create `aas.clients.core/pom.xml`**

```xml
<?xml version="1.0" encoding="UTF-8"?>
<project xmlns="http://maven.apache.org/POM/4.0.0"
         xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance"
         xsi:schemaLocation="http://maven.apache.org/POM/4.0.0 http://maven.apache.org/xsd/maven-4.0.0.xsd">
    <modelVersion>4.0.0</modelVersion>

    <parent>
        <groupId>org.eclipse.slm</groupId>
        <artifactId>aas</artifactId>
        <version>1.0.0-SNAPSHOT</version>
    </parent>

    <artifactId>aas.clients.core</artifactId>
    <packaging>jar</packaging>

    <name>Eclipse SLM AAS SDK Clients - Core</name>
    <description>Shared infrastructure for the AAS Part 2 HTTP API clients.</description>

    <dependencies>
        <!-- HTTP -->
        <dependency>
            <groupId>io.github.openfeign</groupId>
            <artifactId>feign-core</artifactId>
            <version>${feign.version}</version>
        </dependency>
        <dependency>
            <groupId>io.github.openfeign</groupId>
            <artifactId>feign-jackson</artifactId>
            <version>${feign.version}</version>
        </dependency>
        <!-- AAS -->
        <dependency>
            <groupId>org.eclipse.digitaltwin.aas4j</groupId>
            <artifactId>aas4j-dataformat-json</artifactId>
            <version>${aas.aas4j.version}</version>
        </dependency>
        <!-- Spring (only what is needed for factories and discovery) -->
        <dependency>
            <groupId>org.springframework</groupId>
            <artifactId>spring-context</artifactId>
        </dependency>
        <dependency>
            <groupId>org.springframework.cloud</groupId>
            <artifactId>spring-cloud-commons</artifactId>
        </dependency>
        <!-- Optional: only for JwtAuthenticationTokenAuthRequestInterceptor -->
        <dependency>
            <groupId>org.springframework.security</groupId>
            <artifactId>spring-security-oauth2-resource-server</artifactId>
            <optional>true</optional>
        </dependency>
        <!-- Logging -->
        <dependency>
            <groupId>org.slf4j</groupId>
            <artifactId>slf4j-api</artifactId>
        </dependency>
        <!-- Testing -->
        <dependency>
            <groupId>org.wiremock</groupId>
            <artifactId>wiremock-standalone</artifactId>
            <version>${wiremock.version}</version>
            <scope>test</scope>
        </dependency>
    </dependencies>

    <build>
        <plugins>
            <plugin>
                <groupId>org.apache.maven.plugins</groupId>
                <artifactId>maven-source-plugin</artifactId>
                <version>${maven.plugin.source}</version>
                <executions>
                    <execution>
                        <id>attach-sources</id>
                        <goals>
                            <goal>jar-no-fork</goal>
                        </goals>
                    </execution>
                </executions>
            </plugin>
            <plugin>
                <groupId>org.apache.maven.plugins</groupId>
                <artifactId>maven-javadoc-plugin</artifactId>
                <version>${maven.plugin.javadoc}</version>
                <configuration>
                    <doclint>none</doclint>
                    <source>${maven.compiler.source}</source>
                </configuration>
                <executions>
                    <execution>
                        <id>attach-javadocs</id>
                        <goals>
                            <goal>jar</goal>
                        </goals>
                    </execution>
                </executions>
            </plugin>
        </plugins>
    </build>
</project>
```

- [ ] **Step 3: Create `aas.clients.submodel-registry/pom.xml`**

```xml
<?xml version="1.0" encoding="UTF-8"?>
<project xmlns="http://maven.apache.org/POM/4.0.0"
         xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance"
         xsi:schemaLocation="http://maven.apache.org/POM/4.0.0 http://maven.apache.org/xsd/maven-4.0.0.xsd">
    <modelVersion>4.0.0</modelVersion>

    <parent>
        <groupId>org.eclipse.slm</groupId>
        <artifactId>aas</artifactId>
        <version>1.0.0-SNAPSHOT</version>
    </parent>

    <artifactId>aas.clients.submodel-registry</artifactId>
    <packaging>jar</packaging>

    <name>Eclipse SLM AAS SDK Clients - Submodel Registry</name>
    <description>Client for the AAS Submodel Registry Service API (V3.0 - V3.2).</description>

    <dependencies>
        <dependency>
            <groupId>org.eclipse.slm</groupId>
            <artifactId>aas.clients.core</artifactId>
            <version>${project.version}</version>
        </dependency>
        <!-- Testing -->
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
        <dependency>
            <groupId>org.wiremock</groupId>
            <artifactId>wiremock-standalone</artifactId>
            <version>${wiremock.version}</version>
            <scope>test</scope>
        </dependency>
    </dependencies>

    <build>
        <plugins>
            <plugin>
                <groupId>org.apache.maven.plugins</groupId>
                <artifactId>maven-source-plugin</artifactId>
                <version>${maven.plugin.source}</version>
                <executions>
                    <execution>
                        <id>attach-sources</id>
                        <goals>
                            <goal>jar-no-fork</goal>
                        </goals>
                    </execution>
                </executions>
            </plugin>
            <plugin>
                <groupId>org.apache.maven.plugins</groupId>
                <artifactId>maven-javadoc-plugin</artifactId>
                <version>${maven.plugin.javadoc}</version>
                <configuration>
                    <doclint>none</doclint>
                    <source>${maven.compiler.source}</source>
                </configuration>
                <executions>
                    <execution>
                        <id>attach-javadocs</id>
                        <goals>
                            <goal>jar</goal>
                        </goals>
                    </execution>
                </executions>
            </plugin>
        </plugins>
    </build>
</project>
```

- [ ] **Step 4: Verify the reactor resolves**

Run: `mvn -q -pl aas.clients.core,aas.clients.submodel-registry -am validate -Dgpg.skip=true && echo OK`
Expected: `OK`

- [ ] **Step 5: Check that no unwanted Spring artifacts are pulled in**

Run: `mvn -q -pl aas.clients.core dependency:tree -Dscope=compile -DoutputFile=/dev/stdout | grep -E "springframework" `
Expected: only `spring-context` and what it pulls in (`spring-aop`, `spring-beans`, `spring-core`, `spring-expression`, `spring-jcl`, `micrometer-observation`), `spring-cloud-commons`, `spring-security-crypto` (from spring-cloud-commons), and the optional `spring-security-oauth2-resource-server` subtree (it may contain `spring-web` / `spring-security-web`; these are optional and are **not** passed on to consumers). Outside that optional subtree: **no** `spring-boot*`, `spring-web*`, or `spring-cloud-openfeign`.

- [ ] **Step 6: Commit**

```bash
git add pom.xml aas.clients.core/pom.xml aas.clients.submodel-registry/pom.xml
git commit -m "build: Add aas.clients.core and aas.clients.submodel-registry modules"
```

---

### Task 3: `ApiVersion` and `ProfileUri`

**Files:**
- Create: `aas.clients.core/src/main/java/org/eclipse/slm/aas/clients/core/version/ApiVersion.java`
- Create: `aas.clients.core/src/main/java/org/eclipse/slm/aas/clients/core/profile/ProfileUri.java`
- Test: `aas.clients.core/src/test/java/org/eclipse/slm/aas/clients/core/version/ApiVersionTest.java`
- Test: `aas.clients.core/src/test/java/org/eclipse/slm/aas/clients/core/profile/ProfileUriTest.java`

- [ ] **Step 1: Write the failing tests**

`ApiVersionTest.java`:

```java
package org.eclipse.slm.aas.clients.core.version;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class ApiVersionTest {

    @Test
    void latestIsTheHighestVersion() {
        assertThat(ApiVersion.latest()).isEqualTo(ApiVersion.V3_2);
    }

    @Test
    void resolvesFromMajorAndMinor() {
        assertThat(ApiVersion.of(3, 0)).contains(ApiVersion.V3_0);
        assertThat(ApiVersion.of(3, 1)).contains(ApiVersion.V3_1);
        assertThat(ApiVersion.of(3, 9)).isEmpty();
    }

    @Test
    void comparesVersions() {
        assertThat(ApiVersion.V3_1.isAtLeast(ApiVersion.V3_0)).isTrue();
        assertThat(ApiVersion.V3_1.isAtLeast(ApiVersion.V3_1)).isTrue();
        assertThat(ApiVersion.V3_0.isAtLeast(ApiVersion.V3_1)).isFalse();
    }
}
```

`ProfileUriTest.java`:

```java
package org.eclipse.slm.aas.clients.core.profile;

import org.eclipse.slm.aas.clients.core.version.ApiVersion;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class ProfileUriTest {

    @Test
    void parsesIdtaProfileUri() {
        var uri = ProfileUri.parse("https://admin-shell.io/aas/API/3/1/SubmodelRegistryServiceSpecification/SSP-002");

        assertThat(uri).contains(new ProfileUri(ApiVersion.V3_1, "SubmodelRegistryServiceSpecification", "SSP-002"));
    }

    @Test
    void ignoresProprietaryUris() {
        assertThat(ProfileUri.parse("https://basyx.org/aas/API/3/0/BaSyxServiceSpecification/SSP-001")).isEmpty();
    }

    @Test
    void ignoresUnknownVersionsAndGarbage() {
        assertThat(ProfileUri.parse("https://admin-shell.io/aas/API/4/0/SubmodelRegistryServiceSpecification/SSP-001")).isEmpty();
        assertThat(ProfileUri.parse("not a uri")).isEmpty();
        assertThat(ProfileUri.parse(null)).isEmpty();
    }

    @Test
    void acceptsTrailingSlash() {
        assertThat(ProfileUri.parse("https://admin-shell.io/aas/API/3/0/DiscoveryServiceSpecification/SSP-001/"))
                .contains(new ProfileUri(ApiVersion.V3_0, "DiscoveryServiceSpecification", "SSP-001"));
    }
}
```

- [ ] **Step 2: Run the tests to verify they fail**

Run: `mvn -q -pl aas.clients.core test -Dtest='ApiVersionTest,ProfileUriTest' -Dgpg.skip=true`
Expected: compilation failure (`ApiVersion` / `ProfileUri` not found).

- [ ] **Step 3: Implement**

`ApiVersion.java`:

```java
package org.eclipse.slm.aas.clients.core.version;

import java.util.Arrays;
import java.util.Optional;

/**
 * Versions of the AAS Part 2 HTTP/REST API supported by the clients.
 * Constants are declared in ascending order; {@link #latest()} relies on that.
 */
public enum ApiVersion {

    V3_0(3, 0),
    V3_1(3, 1),
    V3_2(3, 2);

    private final int major;
    private final int minor;

    ApiVersion(int major, int minor) {
        this.major = major;
        this.minor = minor;
    }

    public int major() {
        return major;
    }

    public int minor() {
        return minor;
    }

    public boolean isAtLeast(ApiVersion other) {
        return this.compareTo(other) >= 0;
    }

    public static ApiVersion latest() {
        var all = values();
        return all[all.length - 1];
    }

    public static Optional<ApiVersion> of(int major, int minor) {
        return Arrays.stream(values())
                .filter(v -> v.major == major && v.minor == minor)
                .findFirst();
    }

    @Override
    public String toString() {
        return "V" + major + "." + minor;
    }
}
```

`ProfileUri.java`:

```java
package org.eclipse.slm.aas.clients.core.profile;

import org.eclipse.slm.aas.clients.core.version.ApiVersion;

import java.util.Optional;
import java.util.regex.Pattern;

/**
 * A parsed IDTA service profile URI, e.g.
 * {@code https://admin-shell.io/aas/API/3/0/SubmodelRegistryServiceSpecification/SSP-001}.
 */
public record ProfileUri(ApiVersion version, String specificationName, String profileId) {

    private static final Pattern PATTERN = Pattern.compile(
            "^https?://admin-shell\\.io/aas/API/(\\d+)/(\\d+)/([A-Za-z0-9]+)/(SSP-\\d+)/?$");

    public static Optional<ProfileUri> parse(String uri) {
        if (uri == null) {
            return Optional.empty();
        }
        var matcher = PATTERN.matcher(uri.trim());
        if (!matcher.matches()) {
            return Optional.empty();
        }
        var major = Integer.parseInt(matcher.group(1));
        var minor = Integer.parseInt(matcher.group(2));
        return ApiVersion.of(major, minor)
                .map(version -> new ProfileUri(version, matcher.group(3), matcher.group(4)));
    }
}
```

- [ ] **Step 4: Run the tests to verify they pass**

Run: `mvn -q -pl aas.clients.core test -Dtest='ApiVersionTest,ProfileUriTest' -Dgpg.skip=true`
Expected: BUILD SUCCESS, 7 tests passed.

- [ ] **Step 5: Commit**

```bash
git add aas.clients.core/src
git commit -m "feat(clients-core): Add ApiVersion and profile URI parsing"
```

---

### Task 4: Profile model and `ActiveProfiles`

**Files:**
- Create: `aas.clients.core/src/main/java/org/eclipse/slm/aas/clients/core/profile/ServiceOperation.java`
- Create: `aas.clients.core/src/main/java/org/eclipse/slm/aas/clients/core/profile/ServiceProfile.java`
- Create: `aas.clients.core/src/main/java/org/eclipse/slm/aas/clients/core/profile/ActiveProfiles.java`
- Create: `aas.clients.core/src/main/java/org/eclipse/slm/aas/clients/core/profile/OperationNotSupportedByProfileException.java`
- Test: `aas.clients.core/src/test/java/org/eclipse/slm/aas/clients/core/profile/TestOperation.java`
- Test: `aas.clients.core/src/test/java/org/eclipse/slm/aas/clients/core/profile/TestProfile.java`
- Test: `aas.clients.core/src/test/java/org/eclipse/slm/aas/clients/core/profile/ActiveProfilesTest.java`

- [ ] **Step 1: Write the test fixtures and the failing test**

`TestOperation.java` (test sources):

```java
package org.eclipse.slm.aas.clients.core.profile;

import org.eclipse.slm.aas.clients.core.version.ApiVersion;

public enum TestOperation implements ServiceOperation {
    READ(ApiVersion.V3_0),
    WRITE(ApiVersion.V3_0),
    QUERY(ApiVersion.V3_1);

    private final ApiVersion since;

    TestOperation(ApiVersion since) {
        this.since = since;
    }

    @Override
    public ApiVersion since() {
        return since;
    }
}
```

`TestProfile.java` (test sources):

```java
package org.eclipse.slm.aas.clients.core.profile;

import org.eclipse.slm.aas.clients.core.version.ApiVersion;

import java.util.Set;

public enum TestProfile implements ServiceProfile {
    FULL_V3_0(ApiVersion.V3_0, "SSP-001", Set.of(TestOperation.READ, TestOperation.WRITE)),
    READ_V3_0(ApiVersion.V3_0, "SSP-002", Set.of(TestOperation.READ)),
    FULL_V3_1(ApiVersion.V3_1, "SSP-001", Set.of(TestOperation.READ, TestOperation.WRITE)),
    QUERY_V3_1(ApiVersion.V3_1, "SSP-003", Set.of(TestOperation.QUERY));

    public static final String SPEC = "TestServiceSpecification";

    private final ApiVersion version;
    private final String profileId;
    private final Set<TestOperation> operations;

    TestProfile(ApiVersion version, String profileId, Set<TestOperation> operations) {
        this.version = version;
        this.profileId = profileId;
        this.operations = operations;
    }

    @Override public ApiVersion version() { return version; }
    @Override public String specificationName() { return SPEC; }
    @Override public String profileId() { return profileId; }
    @Override public Set<TestOperation> operations() { return operations; }
}
```

`ActiveProfilesTest.java`:

```java
package org.eclipse.slm.aas.clients.core.profile;

import org.eclipse.slm.aas.clients.core.version.ApiVersion;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ActiveProfilesTest {

    @Test
    void unrestrictedAllowsEverythingTheVersionOffers() {
        var active = ActiveProfiles.unrestricted(ApiVersion.V3_1);

        assertThat(active.isUnrestricted()).isTrue();
        assertThat(active.supports(TestOperation.READ)).isTrue();
        assertThat(active.supports(TestOperation.QUERY)).isTrue();
    }

    @Test
    void unrestrictedStillRespectsTheApiVersion() {
        var active = ActiveProfiles.unrestricted(ApiVersion.V3_0);

        assertThat(active.supports(TestOperation.QUERY)).isFalse();
    }

    @Test
    void profilesRestrictOperations() {
        var active = ActiveProfiles.of(ApiVersion.V3_0, List.of(TestProfile.READ_V3_0));

        assertThat(active.supports(TestOperation.READ)).isTrue();
        assertThat(active.supports(TestOperation.WRITE)).isFalse();
    }

    @Test
    void multipleProfilesAreUnited() {
        var active = ActiveProfiles.of(ApiVersion.V3_1, List.of(TestProfile.FULL_V3_1, TestProfile.QUERY_V3_1));

        assertThat(active.supports(TestOperation.WRITE)).isTrue();
        assertThat(active.supports(TestOperation.QUERY)).isTrue();
    }

    @Test
    void requireThrowsWithProfileInformation() {
        var active = ActiveProfiles.of(ApiVersion.V3_0, List.of(TestProfile.READ_V3_0));

        assertThatThrownBy(() -> active.require(TestOperation.WRITE))
                .isInstanceOf(OperationNotSupportedByProfileException.class)
                .hasMessageContaining("WRITE")
                .hasMessageContaining("https://admin-shell.io/aas/API/3/0/TestServiceSpecification/SSP-002")
                .satisfies(e -> assertThat(((OperationNotSupportedByProfileException) e).getOperation())
                        .isEqualTo(TestOperation.WRITE));
    }

    @Test
    void profileBuildsItsUri() {
        assertThat(TestProfile.QUERY_V3_1.uri())
                .isEqualTo("https://admin-shell.io/aas/API/3/1/TestServiceSpecification/SSP-003");
        assertThat(TestProfile.QUERY_V3_1.matches(
                new ProfileUri(ApiVersion.V3_1, "TestServiceSpecification", "SSP-003"))).isTrue();
        assertThat(TestProfile.QUERY_V3_1.matches(
                new ProfileUri(ApiVersion.V3_0, "TestServiceSpecification", "SSP-003"))).isFalse();
    }
}
```

- [ ] **Step 2: Run the test to verify it fails**

Run: `mvn -q -pl aas.clients.core test -Dtest=ActiveProfilesTest -Dgpg.skip=true`
Expected: compilation failure (`ServiceOperation`, `ServiceProfile`, `ActiveProfiles` not found).

- [ ] **Step 3: Implement**

`ServiceOperation.java`:

```java
package org.eclipse.slm.aas.clients.core.profile;

import org.eclipse.slm.aas.clients.core.version.ApiVersion;

/**
 * One API operation of a service (usually an enum constant per endpoint and HTTP method).
 */
public interface ServiceOperation {

    String name();

    /** The first API version that offers this operation. */
    default ApiVersion since() {
        return ApiVersion.V3_0;
    }
}
```

`ServiceProfile.java`:

```java
package org.eclipse.slm.aas.clients.core.profile;

import org.eclipse.slm.aas.clients.core.version.ApiVersion;

import java.util.Set;

/**
 * An IDTA service specification profile (e.g. SubmodelRegistryServiceSpecification/SSP-002 in V3.1)
 * together with the operations it contains.
 */
public interface ServiceProfile {

    String URI_PREFIX = "https://admin-shell.io/aas/API/";

    ApiVersion version();

    /** E.g. {@code SubmodelRegistryServiceSpecification}. */
    String specificationName();

    /** E.g. {@code SSP-001}. */
    String profileId();

    Set<? extends ServiceOperation> operations();

    default String uri() {
        return URI_PREFIX + version().major() + "/" + version().minor() + "/" + specificationName() + "/" + profileId();
    }

    default boolean matches(ProfileUri profileUri) {
        return version() == profileUri.version()
                && specificationName().equals(profileUri.specificationName())
                && profileId().equals(profileUri.profileId());
    }
}
```

`OperationNotSupportedByProfileException.java`:

```java
package org.eclipse.slm.aas.clients.core.profile;

import org.eclipse.slm.aas.clients.core.version.ApiVersion;

import java.util.List;

/**
 * Thrown before any request is sent when the active API version or profiles do not offer an operation.
 */
public class OperationNotSupportedByProfileException extends RuntimeException {

    private final ServiceOperation operation;
    private final ApiVersion apiVersion;
    private final List<ServiceProfile> profiles;

    public OperationNotSupportedByProfileException(ServiceOperation operation, ApiVersion apiVersion,
                                                   List<ServiceProfile> profiles) {
        super("Operation " + operation.name() + " is not supported by API version " + apiVersion
                + (profiles.isEmpty() ? "" : " with active profiles "
                + profiles.stream().map(ServiceProfile::uri).toList())
                + (apiVersion.isAtLeast(operation.since()) ? "" : " (requires " + operation.since() + ")"));
        this.operation = operation;
        this.apiVersion = apiVersion;
        this.profiles = profiles;
    }

    public ServiceOperation getOperation() {
        return operation;
    }

    public ApiVersion getApiVersion() {
        return apiVersion;
    }

    public List<ServiceProfile> getProfiles() {
        return profiles;
    }
}
```

`ActiveProfiles.java`:

```java
package org.eclipse.slm.aas.clients.core.profile;

import org.eclipse.slm.aas.clients.core.version.ApiVersion;

import java.util.List;
import java.util.Objects;

/**
 * The API version and profiles a client works with. When unrestricted, every operation the API version
 * offers is allowed and the server decides.
 */
public final class ActiveProfiles {

    private final ApiVersion apiVersion;
    private final List<ServiceProfile> profiles;
    private final boolean unrestricted;

    private ActiveProfiles(ApiVersion apiVersion, List<ServiceProfile> profiles, boolean unrestricted) {
        this.apiVersion = Objects.requireNonNull(apiVersion, "apiVersion");
        this.profiles = profiles;
        this.unrestricted = unrestricted;
    }

    public static ActiveProfiles unrestricted(ApiVersion apiVersion) {
        return new ActiveProfiles(apiVersion, List.of(), true);
    }

    public static ActiveProfiles of(ApiVersion apiVersion, List<? extends ServiceProfile> profiles) {
        if (profiles == null || profiles.isEmpty()) {
            throw new IllegalArgumentException("At least one profile is required; use unrestricted() otherwise");
        }
        return new ActiveProfiles(apiVersion, List.copyOf(profiles), false);
    }

    public ApiVersion apiVersion() {
        return apiVersion;
    }

    public List<ServiceProfile> profiles() {
        return profiles;
    }

    public boolean isUnrestricted() {
        return unrestricted;
    }

    public boolean supports(ServiceOperation operation) {
        if (!apiVersion.isAtLeast(operation.since())) {
            return false;
        }
        return unrestricted || profiles.stream().anyMatch(p -> p.operations().contains(operation));
    }

    public void require(ServiceOperation operation) {
        if (!supports(operation)) {
            throw new OperationNotSupportedByProfileException(operation, apiVersion, profiles);
        }
    }

    @Override
    public String toString() {
        return "ActiveProfiles{apiVersion=" + apiVersion
                + (unrestricted ? ", unrestricted" : ", profiles=" + profiles.stream().map(ServiceProfile::uri).toList())
                + "}";
    }
}
```

- [ ] **Step 4: Run the test to verify it passes**

Run: `mvn -q -pl aas.clients.core test -Dtest=ActiveProfilesTest -Dgpg.skip=true`
Expected: BUILD SUCCESS, 6 tests passed.

- [ ] **Step 5: Commit**

```bash
git add aas.clients.core/src
git commit -m "feat(clients-core): Add service profile model and runtime operation check"
```

---

### Task 5: Profile selection and resolution (`/description` DTO)

**Files:**
- Create: `aas.clients.core/src/main/java/org/eclipse/slm/aas/clients/core/profile/DetectionFallback.java`
- Create: `aas.clients.core/src/main/java/org/eclipse/slm/aas/clients/core/profile/ProfileSelection.java`
- Create: `aas.clients.core/src/main/java/org/eclipse/slm/aas/clients/core/profile/ProfileDetectionException.java`
- Create: `aas.clients.core/src/main/java/org/eclipse/slm/aas/clients/core/profile/ProfileResolver.java`
- Create: `aas.clients.core/src/main/java/org/eclipse/slm/aas/clients/core/description/ServiceDescription.java`
- Test: `aas.clients.core/src/test/java/org/eclipse/slm/aas/clients/core/profile/ProfileResolverTest.java`

- [ ] **Step 1: Write the failing test**

```java
package org.eclipse.slm.aas.clients.core.profile;

import org.eclipse.slm.aas.clients.core.description.ServiceDescription;
import org.eclipse.slm.aas.clients.core.version.ApiVersion;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ProfileResolverTest {

    private static final List<TestProfile> CATALOG = List.of(TestProfile.values());

    private static Supplier<ServiceDescription> description(String... profiles) {
        return () -> new ServiceDescription(List.of(profiles));
    }

    private static Supplier<ServiceDescription> failingDescription() {
        return () -> {
            throw new IllegalStateException("boom");
        };
    }

    @Test
    void noneIsUnrestrictedWithLatestVersionAndMakesNoCall() {
        var calls = new AtomicInteger();
        var active = ProfileResolver.resolve(ProfileSelection.none(), null, CATALOG, () -> {
            calls.incrementAndGet();
            return new ServiceDescription(List.of());
        });

        assertThat(active.isUnrestricted()).isTrue();
        assertThat(active.apiVersion()).isEqualTo(ApiVersion.latest());
        assertThat(calls).hasValue(0);
    }

    @Test
    void noneUsesConfiguredVersion() {
        var active = ProfileResolver.resolve(ProfileSelection.none(), ApiVersion.V3_0, CATALOG, failingDescription());

        assertThat(active.apiVersion()).isEqualTo(ApiVersion.V3_0);
    }

    @Test
    void explicitTakesVersionFromHighestProfile() {
        var active = ProfileResolver.resolve(
                ProfileSelection.explicit(List.of(TestProfile.READ_V3_0, TestProfile.QUERY_V3_1)),
                null, CATALOG, failingDescription());

        assertThat(active.apiVersion()).isEqualTo(ApiVersion.V3_1);
        assertThat(active.profiles()).containsExactly(TestProfile.READ_V3_0, TestProfile.QUERY_V3_1);
    }

    @Test
    void detectMatchesKnownProfilesAndIgnoresOthers() {
        var active = ProfileResolver.resolve(ProfileSelection.detect(), null, CATALOG, description(
                "https://admin-shell.io/aas/API/3/0/TestServiceSpecification/SSP-002",
                "https://admin-shell.io/aas/API/3/0/OtherServiceSpecification/SSP-001",
                "https://basyx.org/aas/API/3/0/BaSyxServiceSpecification/SSP-001"));

        assertThat(active.isUnrestricted()).isFalse();
        assertThat(active.profiles()).containsExactly(TestProfile.READ_V3_0);
        assertThat(active.apiVersion()).isEqualTo(ApiVersion.V3_0);
    }

    @Test
    void detectFallsBackToUnrestrictedWhenNothingKnownIsReported() {
        var active = ProfileResolver.resolve(ProfileSelection.detect(), null, CATALOG,
                description("https://basyx.org/aas/API/3/0/BaSyxServiceSpecification/SSP-001"));

        assertThat(active.isUnrestricted()).isTrue();
    }

    @Test
    void detectFallsBackToUnrestrictedWhenDescriptionFails() {
        var active = ProfileResolver.resolve(ProfileSelection.detect(), ApiVersion.V3_0, CATALOG, failingDescription());

        assertThat(active.isUnrestricted()).isTrue();
        assertThat(active.apiVersion()).isEqualTo(ApiVersion.V3_0);
    }

    @Test
    void detectWithFailFallbackThrows() {
        assertThatThrownBy(() -> ProfileResolver.resolve(
                ProfileSelection.detect(DetectionFallback.FAIL), null, CATALOG, failingDescription()))
                .isInstanceOf(ProfileDetectionException.class)
                .hasMessageContaining("boom")
                .hasCauseInstanceOf(IllegalStateException.class);

        assertThatThrownBy(() -> ProfileResolver.resolve(
                ProfileSelection.detect(DetectionFallback.FAIL), null, CATALOG, description()))
                .isInstanceOf(ProfileDetectionException.class);
    }

    @Test
    void explicitSelectionRequiresProfiles() {
        assertThatThrownBy(() -> ProfileSelection.explicit(List.of()))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void serviceDescriptionToleratesNullProfiles() {
        assertThat(new ServiceDescription(null).profiles()).isEmpty();
    }
}
```

- [ ] **Step 2: Run the test to verify it fails**

Run: `mvn -q -pl aas.clients.core test -Dtest=ProfileResolverTest -Dgpg.skip=true`
Expected: compilation failure.

- [ ] **Step 3: Implement**

`DetectionFallback.java`:

```java
package org.eclipse.slm.aas.clients.core.profile;

/** What to do when profile detection via GET /description yields no known profile. */
public enum DetectionFallback {
    /** Log a warning and allow every operation (the server decides). */
    ALLOW_ALL_WITH_WARNING,
    /** Throw {@link ProfileDetectionException} when the client is built. */
    FAIL
}
```

`ProfileSelection.java`:

```java
package org.eclipse.slm.aas.clients.core.profile;

import java.util.List;
import java.util.Objects;

/** How a client determines its active profiles. */
public sealed interface ProfileSelection {

    /** No restriction: every operation of the API version is allowed. */
    record None() implements ProfileSelection {
    }

    /** The given profiles apply. */
    record Explicit(List<ServiceProfile> profiles) implements ProfileSelection {
        public Explicit {
            if (profiles == null || profiles.isEmpty()) {
                throw new IllegalArgumentException("At least one profile is required");
            }
            profiles = List.copyOf(profiles);
        }
    }

    /** Profiles are read from GET /description when the client is built. */
    record Detect(DetectionFallback fallback) implements ProfileSelection {
        public Detect {
            Objects.requireNonNull(fallback, "fallback");
        }
    }

    static ProfileSelection none() {
        return new None();
    }

    static ProfileSelection explicit(List<? extends ServiceProfile> profiles) {
        return new Explicit(profiles == null ? null : List.copyOf(profiles));
    }

    static ProfileSelection detect() {
        return new Detect(DetectionFallback.ALLOW_ALL_WITH_WARNING);
    }

    static ProfileSelection detect(DetectionFallback fallback) {
        return new Detect(fallback);
    }
}
```

`ProfileDetectionException.java`:

```java
package org.eclipse.slm.aas.clients.core.profile;

public class ProfileDetectionException extends RuntimeException {

    public ProfileDetectionException(String message, Throwable cause) {
        super(message, cause);
    }
}
```

`ServiceDescription.java`:

```java
package org.eclipse.slm.aas.clients.core.description;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.List;

/** Response of GET /description. Additional proprietary attributes are ignored. */
public record ServiceDescription(@JsonProperty("profiles") List<String> profiles) {

    public ServiceDescription {
        profiles = profiles == null ? List.of() : List.copyOf(profiles);
    }
}
```

`ProfileResolver.java`:

```java
package org.eclipse.slm.aas.clients.core.profile;

import org.eclipse.slm.aas.clients.core.description.ServiceDescription;
import org.eclipse.slm.aas.clients.core.version.ApiVersion;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.function.Supplier;

/** Turns a {@link ProfileSelection} into {@link ActiveProfiles}. */
public final class ProfileResolver {

    private static final Logger LOG = LoggerFactory.getLogger(ProfileResolver.class);

    private ProfileResolver() {
    }

    /**
     * @param selection          how to select profiles
     * @param configuredVersion  API version set by the user, or {@code null}
     * @param catalog            all profiles the client knows for its service
     * @param descriptionSupplier performs GET /description; only called for {@link ProfileSelection.Detect}
     */
    public static ActiveProfiles resolve(ProfileSelection selection,
                                         ApiVersion configuredVersion,
                                         List<? extends ServiceProfile> catalog,
                                         Supplier<ServiceDescription> descriptionSupplier) {
        return switch (selection) {
            case ProfileSelection.None none -> ActiveProfiles.unrestricted(orLatest(configuredVersion));
            case ProfileSelection.Explicit explicit ->
                    ActiveProfiles.of(versionOf(configuredVersion, explicit.profiles()), explicit.profiles());
            case ProfileSelection.Detect detect ->
                    detect(detect.fallback(), configuredVersion, catalog, descriptionSupplier);
        };
    }

    private static ActiveProfiles detect(DetectionFallback fallback,
                                         ApiVersion configuredVersion,
                                         List<? extends ServiceProfile> catalog,
                                         Supplier<ServiceDescription> descriptionSupplier) {
        List<ServiceProfile> matched = List.of();
        String failure;
        RuntimeException cause = null;
        try {
            var reported = descriptionSupplier.get().profiles();
            matched = reported.stream()
                    .map(ProfileUri::parse)
                    .flatMap(Optional::stream)
                    .flatMap(uri -> catalog.stream().filter(p -> p.matches(uri)))
                    .distinct()
                    .map(ServiceProfile.class::cast)
                    .toList();
            failure = "no known profile in GET /description, reported profiles: " + reported;
        } catch (RuntimeException e) {
            failure = "GET /description failed: " + e.getMessage();
            cause = e;
        }

        if (!matched.isEmpty()) {
            return ActiveProfiles.of(versionOf(configuredVersion, matched), matched);
        }
        if (fallback == DetectionFallback.FAIL) {
            throw new ProfileDetectionException("Profile detection failed: " + failure, cause);
        }
        LOG.warn("Profile detection failed ({}); allowing all operations", failure);
        return ActiveProfiles.unrestricted(orLatest(configuredVersion));
    }

    private static ApiVersion versionOf(ApiVersion configuredVersion, List<? extends ServiceProfile> profiles) {
        if (configuredVersion != null) {
            return configuredVersion;
        }
        return profiles.stream()
                .map(ServiceProfile::version)
                .max(Comparator.naturalOrder())
                .orElse(ApiVersion.latest());
    }

    private static ApiVersion orLatest(ApiVersion configuredVersion) {
        return configuredVersion != null ? configuredVersion : ApiVersion.latest();
    }
}
```

- [ ] **Step 4: Run the test to verify it passes**

Run: `mvn -q -pl aas.clients.core test -Dtest=ProfileResolverTest -Dgpg.skip=true`
Expected: BUILD SUCCESS, 9 tests passed.

- [ ] **Step 5: Commit**

```bash
git add aas.clients.core/src
git commit -m "feat(clients-core): Resolve active profiles from explicit selection or /description"
```

---

### Task 6: Error model and `AasErrorDecoder`

**Files:**
- Create in `aas.clients.core/src/main/java/org/eclipse/slm/aas/clients/core/error/`: `Message.java`, `Result.java`, `AasClientException.java`, `BadRequestException.java`, `UnauthorizedException.java`, `ForbiddenException.java`, `NotFoundException.java`, `ConflictException.java`, `NotImplementedException.java`, `ServerErrorException.java`, `AasErrorDecoder.java`
- Create: `aas.clients.core/src/main/java/org/eclipse/slm/aas/clients/core/http/AasJson.java` (needed by the decoder)
- Test: `aas.clients.core/src/test/java/org/eclipse/slm/aas/clients/core/error/AasErrorDecoderTest.java`
- Test: `aas.clients.core/src/test/java/org/eclipse/slm/aas/clients/core/TestResponses.java`

- [ ] **Step 1: Write the test helper and the failing test**

`TestResponses.java` (test sources; reused by later tests):

```java
package org.eclipse.slm.aas.clients.core;

import feign.Request;
import feign.Response;

import java.nio.charset.StandardCharsets;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

public final class TestResponses {

    private TestResponses() {
    }

    public static Response response(int status, String body) {
        return response(status, Map.of(), body);
    }

    public static Response response(int status, Map<String, String> headers, String body) {
        Map<String, Collection<String>> headerMap = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        headers.forEach((k, v) -> headerMap.put(k, List.of(v)));
        var builder = Response.builder()
                .status(status)
                .reason("test")
                .headers(headerMap)
                .request(Request.create(Request.HttpMethod.GET, "http://localhost/test", Map.of(), null,
                        StandardCharsets.UTF_8, null));
        if (body != null) {
            builder.body(body, StandardCharsets.UTF_8);
        }
        return builder.build();
    }
}
```

`AasErrorDecoderTest.java`:

```java
package org.eclipse.slm.aas.clients.core.error;

import org.eclipse.slm.aas.clients.core.http.AasJson;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.eclipse.slm.aas.clients.core.TestResponses.response;

class AasErrorDecoderTest {

    private final AasErrorDecoder decoder = new AasErrorDecoder(AasJson.mapper());

    @ParameterizedTest
    @CsvSource({
            "400, org.eclipse.slm.aas.clients.core.error.BadRequestException",
            "401, org.eclipse.slm.aas.clients.core.error.UnauthorizedException",
            "403, org.eclipse.slm.aas.clients.core.error.ForbiddenException",
            "404, org.eclipse.slm.aas.clients.core.error.NotFoundException",
            "409, org.eclipse.slm.aas.clients.core.error.ConflictException",
            "501, org.eclipse.slm.aas.clients.core.error.NotImplementedException",
            "500, org.eclipse.slm.aas.clients.core.error.ServerErrorException",
            "503, org.eclipse.slm.aas.clients.core.error.ServerErrorException",
            "418, org.eclipse.slm.aas.clients.core.error.AasClientException"
    })
    void mapsStatusToExceptionType(int status, String expectedType) throws Exception {
        var exception = decoder.decode("Api#call()", response(status, null));

        assertThat(exception).isExactlyInstanceOf(Class.forName(expectedType));
        assertThat(((AasClientException) exception).getStatus()).isEqualTo(status);
    }

    @Test
    void parsesResultMessages() {
        var body = """
                {"messages":[{"code":"404","messageType":"Exception","text":"Submodel 'x' not found.",
                "timestamp":"2026-12-03T18:50:17.123Z","correlationId":"c-1"}]}
                """;

        var exception = (AasClientException) decoder.decode("Api#call()", response(404, body));

        assertThat(exception.getMessages()).singleElement().satisfies(m -> {
            assertThat(m.code()).isEqualTo("404");
            assertThat(m.messageType()).isEqualTo("Exception");
            assertThat(m.text()).isEqualTo("Submodel 'x' not found.");
            assertThat(m.correlationId()).isEqualTo("c-1");
        });
        assertThat(exception.getResponseBody()).isEqualTo(body);
        assertThat(exception.getHttpMethod()).isEqualTo("GET");
        assertThat(exception.getRequestUrl()).isEqualTo("http://localhost/test");
        assertThat(exception.getMessage()).contains("404").contains("Submodel 'x' not found.");
    }

    @Test
    void keepsNonJsonBody() {
        var exception = (AasClientException) decoder.decode("Api#call()", response(500, "<html>oops</html>"));

        assertThat(exception.getMessages()).isEmpty();
        assertThat(exception.getResponseBody()).isEqualTo("<html>oops</html>");
        assertThat(exception.getMessage()).contains("<html>oops</html>");
    }

    @Test
    void copyConstructorKeepsDetails() {
        var source = (NotFoundException) decoder.decode("Api#call()", response(404, "{\"messages\":[]}"));

        var wrapped = new NotFoundException("Descriptor 'x' not found", source);

        assertThat(wrapped.getStatus()).isEqualTo(404);
        assertThat(wrapped.getRequestUrl()).isEqualTo("http://localhost/test");
        assertThat(wrapped.getCause()).isSameAs(source);
        assertThat(wrapped.getMessage()).startsWith("Descriptor 'x' not found");
    }
}
```

`junit-jupiter-params` is part of `spring-boot-starter-test`, which the root POM provides.

- [ ] **Step 2: Run the test to verify it fails**

Run: `mvn -q -pl aas.clients.core test -Dtest=AasErrorDecoderTest -Dgpg.skip=true`
Expected: compilation failure.

- [ ] **Step 3: Implement `AasJson`**

```java
package org.eclipse.slm.aas.clients.core.http;

import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.json.JsonMapper;
import org.eclipse.digitaltwin.aas4j.v3.dataformat.json.JsonMapperFactory;
import org.eclipse.digitaltwin.aas4j.v3.dataformat.json.SimpleAbstractTypeResolverFactory;

/**
 * Jackson mapper configured like aas4j's JSON (de)serializer: it knows the AAS model interfaces,
 * their default implementations and the AAS enum spelling, and ignores unknown properties.
 */
public final class AasJson {

    private static final JsonMapper MAPPER = create();

    private AasJson() {
    }

    /** Shared, fully configured mapper. Do not reconfigure it. */
    public static JsonMapper mapper() {
        return MAPPER;
    }

    public static JsonMapper create() {
        var mapper = new JsonMapperFactory().create(new SimpleAbstractTypeResolverFactory().create());
        mapper.disable(SerializationFeature.INDENT_OUTPUT);
        return mapper;
    }
}
```

- [ ] **Step 4: Implement the error classes**

`Message.java`:

```java
package org.eclipse.slm.aas.clients.core.error;

import com.fasterxml.jackson.annotation.JsonProperty;

/** One message of an AAS {@code Result}. */
public record Message(@JsonProperty("code") String code,
                      @JsonProperty("correlationId") String correlationId,
                      @JsonProperty("messageType") String messageType,
                      @JsonProperty("text") String text,
                      @JsonProperty("timestamp") String timestamp) {
}
```

`Result.java`:

```java
package org.eclipse.slm.aas.clients.core.error;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.List;

/** AAS {@code Result} object returned in error responses. */
public record Result(@JsonProperty("messages") List<Message> messages) {

    public Result {
        messages = messages == null ? List.of() : List.copyOf(messages);
    }
}
```

`AasClientException.java`:

```java
package org.eclipse.slm.aas.clients.core.error;

import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;

/** An AAS service answered with an HTTP error status. */
public class AasClientException extends RuntimeException {

    private static final int MAX_BODY_IN_MESSAGE = 500;

    private final int status;
    private final String httpMethod;
    private final String requestUrl;
    private final List<Message> messages;
    private final String responseBody;

    public AasClientException(int status, String httpMethod, String requestUrl,
                              List<Message> messages, String responseBody) {
        super(describe(status, httpMethod, requestUrl, messages, responseBody));
        this.status = status;
        this.httpMethod = httpMethod;
        this.requestUrl = requestUrl;
        this.messages = messages == null ? List.of() : List.copyOf(messages);
        this.responseBody = responseBody;
    }

    /** Wraps {@code source} with a more specific message, keeping all response details. */
    public AasClientException(String message, AasClientException source) {
        super(message + " (" + source.getMessage() + ")", source);
        this.status = source.status;
        this.httpMethod = source.httpMethod;
        this.requestUrl = source.requestUrl;
        this.messages = source.messages;
        this.responseBody = source.responseBody;
    }

    public int getStatus() {
        return status;
    }

    public String getHttpMethod() {
        return httpMethod;
    }

    public String getRequestUrl() {
        return requestUrl;
    }

    public List<Message> getMessages() {
        return messages;
    }

    public String getResponseBody() {
        return responseBody;
    }

    private static String describe(int status, String httpMethod, String requestUrl,
                                   List<Message> messages, String responseBody) {
        var text = new StringBuilder("HTTP ").append(status);
        if (httpMethod != null || requestUrl != null) {
            text.append(" for ").append(Objects.toString(httpMethod, "?")).append(' ')
                    .append(Objects.toString(requestUrl, "?"));
        }
        var messageTexts = messages == null ? "" : messages.stream()
                .map(Message::text)
                .filter(Objects::nonNull)
                .collect(Collectors.joining("; "));
        if (!messageTexts.isEmpty()) {
            text.append(": ").append(messageTexts);
        } else if (responseBody != null && !responseBody.isBlank()) {
            var body = responseBody.length() > MAX_BODY_IN_MESSAGE
                    ? responseBody.substring(0, MAX_BODY_IN_MESSAGE) + "..."
                    : responseBody;
            text.append(": ").append(body);
        }
        return text.toString();
    }
}
```

Create the seven subclasses. Each has exactly the two constructors of the base class. `NotFoundException.java`:

```java
package org.eclipse.slm.aas.clients.core.error;

import java.util.List;

/** HTTP 404. */
public class NotFoundException extends AasClientException {

    public NotFoundException(int status, String httpMethod, String requestUrl,
                             List<Message> messages, String responseBody) {
        super(status, httpMethod, requestUrl, messages, responseBody);
    }

    public NotFoundException(String message, AasClientException source) {
        super(message, source);
    }
}
```

Create `BadRequestException` (`/** HTTP 400. */`), `UnauthorizedException` (`/** HTTP 401. */`), `ForbiddenException` (`/** HTTP 403. */`), `ConflictException` (`/** HTTP 409. */`), `NotImplementedException` (`/** HTTP 501. */`), and `ServerErrorException` (`/** HTTP 5xx other than 501. */`) in the same package, with the same body as `NotFoundException` and only the class name and Javadoc changed.

`AasErrorDecoder.java`:

```java
package org.eclipse.slm.aas.clients.core.error;

import com.fasterxml.jackson.databind.ObjectMapper;
import feign.Response;
import feign.codec.ErrorDecoder;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;

/** Maps non-2xx responses to the {@link AasClientException} hierarchy. */
public class AasErrorDecoder implements ErrorDecoder {

    private final ObjectMapper mapper;

    public AasErrorDecoder(ObjectMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    public Exception decode(String methodKey, Response response) {
        var body = readBody(response);
        var messages = parseMessages(body);
        var request = response.request();
        var method = request != null ? request.httpMethod().name() : null;
        var url = request != null ? request.url() : null;
        var status = response.status();

        return switch (status) {
            case 400 -> new BadRequestException(status, method, url, messages, body);
            case 401 -> new UnauthorizedException(status, method, url, messages, body);
            case 403 -> new ForbiddenException(status, method, url, messages, body);
            case 404 -> new NotFoundException(status, method, url, messages, body);
            case 409 -> new ConflictException(status, method, url, messages, body);
            case 501 -> new NotImplementedException(status, method, url, messages, body);
            default -> status >= 500
                    ? new ServerErrorException(status, method, url, messages, body)
                    : new AasClientException(status, method, url, messages, body);
        };
    }

    /** Parses an AAS {@code Result} body; returns an empty list if the body is missing or not a Result. */
    public List<Message> parseMessages(String body) {
        if (body == null || body.isBlank()) {
            return List.of();
        }
        try {
            return mapper.readValue(body, Result.class).messages();
        } catch (IOException | RuntimeException e) {
            return List.of();
        }
    }

    /** Reads the whole body as UTF-8; returns {@code null} if there is none or it cannot be read. */
    public static String readBody(Response response) {
        if (response.body() == null) {
            return null;
        }
        try (var in = response.body().asInputStream()) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            return null;
        }
    }
}
```

- [ ] **Step 5: Run the test to verify it passes**

Run: `mvn -q -pl aas.clients.core test -Dtest=AasErrorDecoderTest -Dgpg.skip=true`
Expected: BUILD SUCCESS, 12 tests passed.

- [ ] **Step 6: Commit**

```bash
git add aas.clients.core/src
git commit -m "feat(clients-core): Add AAS error model and status-based exception mapping"
```

---

### Task 7: `IdEncoder`

**Files:**
- Create: `aas.clients.core/src/main/java/org/eclipse/slm/aas/clients/core/http/IdEncoder.java`
- Test: `aas.clients.core/src/test/java/org/eclipse/slm/aas/clients/core/http/IdEncoderTest.java`

- [ ] **Step 1: Write the failing test**

```java
package org.eclipse.slm.aas.clients.core.http;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class IdEncoderTest {

    @Test
    void encodesBase64UrlWithoutPadding() {
        assertThat(IdEncoder.encode("urn:x:1")).isEqualTo("dXJuOng6MQ");
        assertThat(IdEncoder.encode("sm-1")).isEqualTo("c20tMQ");
    }

    @Test
    void usesUrlAlphabet() {
        assertThat(IdEncoder.encode("~~~")).isEqualTo("fn5-");
        assertThat(IdEncoder.encode("???")).isEqualTo("Pz8_");
    }

    @Test
    void encodesUtf8() {
        assertThat(IdEncoder.encode("https://example.com/ids/sm/1234?x=ä"))
                .isEqualTo("aHR0cHM6Ly9leGFtcGxlLmNvbS9pZHMvc20vMTIzND94PcOk");
    }

    @Test
    void decodesWithAndWithoutPadding() {
        assertThat(IdEncoder.decode("dXJuOng6MQ")).isEqualTo("urn:x:1");
        assertThat(IdEncoder.decode("dXJuOng6MQ==")).isEqualTo("urn:x:1");
    }

    @Test
    void rejectsNull() {
        assertThatThrownBy(() -> IdEncoder.encode(null)).isInstanceOf(NullPointerException.class);
    }
}
```

- [ ] **Step 2: Run the test to verify it fails**

Run: `mvn -q -pl aas.clients.core test -Dtest=IdEncoderTest -Dgpg.skip=true`
Expected: compilation failure.

- [ ] **Step 3: Implement**

```java
package org.eclipse.slm.aas.clients.core.http;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Objects;

/** UTF8-BASE64-URL encoding of identifiers used in AAS API paths (RFC 4648 §5, no padding). */
public final class IdEncoder {

    private IdEncoder() {
    }

    public static String encode(String identifier) {
        Objects.requireNonNull(identifier, "identifier");
        return Base64.getUrlEncoder().withoutPadding()
                .encodeToString(identifier.getBytes(StandardCharsets.UTF_8));
    }

    public static String decode(String encoded) {
        Objects.requireNonNull(encoded, "encoded");
        return new String(Base64.getUrlDecoder().decode(encoded), StandardCharsets.UTF_8);
    }
}
```

- [ ] **Step 4: Run the test to verify it passes**

Run: `mvn -q -pl aas.clients.core test -Dtest=IdEncoderTest -Dgpg.skip=true`
Expected: BUILD SUCCESS, 5 tests passed.

- [ ] **Step 5: Commit**

```bash
git add aas.clients.core/src
git commit -m "feat(clients-core): Add Base64URL identifier encoding"
```

---

### Task 8: Auth interceptors

**Files:**
- Create in `aas.clients.core/src/main/java/org/eclipse/slm/aas/clients/core/auth/`: `AuthRequestInterceptor.java`, `BearerTokenAuthRequestInterceptor.java`, `BasicAuthRequestInterceptor.java`, `ApiKeyAuthRequestInterceptor.java`, `OAuth2AuthRequestInterceptor.java`, `JwtAuthenticationTokenAuthRequestInterceptor.java`
- Test: `aas.clients.core/src/test/java/org/eclipse/slm/aas/clients/core/auth/AuthRequestInterceptorTest.java`

These are the classes from `aas.clients/src/main/java/org/eclipse/slm/aas/clients/auth/`, moved to the new package. Basic auth now uses `java.util.Base64` instead of log4j's `Base64Util`.

- [ ] **Step 1: Write the failing test**

```java
package org.eclipse.slm.aas.clients.core.auth;

import feign.RequestTemplate;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class AuthRequestInterceptorTest {

    private static String authorizationOf(AuthRequestInterceptor interceptor) {
        var template = new RequestTemplate();
        interceptor.apply(template);
        return template.headers().get("Authorization").iterator().next();
    }

    @Test
    void bearer() {
        assertThat(authorizationOf(new BearerTokenAuthRequestInterceptor("abc"))).isEqualTo("Bearer abc");
    }

    @Test
    void basic() {
        assertThat(authorizationOf(new BasicAuthRequestInterceptor("user", "pass"))).isEqualTo("Basic dXNlcjpwYXNz");
    }

    @Test
    void apiKey() {
        assertThat(authorizationOf(new ApiKeyAuthRequestInterceptor("key-1"))).isEqualTo("key-1");
    }
}
```

- [ ] **Step 2: Run the test to verify it fails**

Run: `mvn -q -pl aas.clients.core test -Dtest=AuthRequestInterceptorTest -Dgpg.skip=true`
Expected: compilation failure.

- [ ] **Step 3: Implement**

`AuthRequestInterceptor.java`:

```java
package org.eclipse.slm.aas.clients.core.auth;

import feign.RequestInterceptor;
import feign.RequestTemplate;

/** Sets the {@code Authorization} header on every request. */
public abstract class AuthRequestInterceptor implements RequestInterceptor {

    @Override
    public void apply(RequestTemplate requestTemplate) {
        requestTemplate.header("Authorization", this.getAuthorizationHeaderValue());
    }

    public abstract String getAuthorizationHeaderValue();
}
```

`BearerTokenAuthRequestInterceptor.java`:

```java
package org.eclipse.slm.aas.clients.core.auth;

public class BearerTokenAuthRequestInterceptor extends AuthRequestInterceptor {

    private final String bearerToken;

    public BearerTokenAuthRequestInterceptor(String bearerToken) {
        this.bearerToken = bearerToken;
    }

    @Override
    public String getAuthorizationHeaderValue() {
        return "Bearer " + bearerToken;
    }
}
```

`BasicAuthRequestInterceptor.java`:

```java
package org.eclipse.slm.aas.clients.core.auth;

import java.nio.charset.StandardCharsets;
import java.util.Base64;

public class BasicAuthRequestInterceptor extends AuthRequestInterceptor {

    private final String username;
    private final String password;

    public BasicAuthRequestInterceptor(String username, String password) {
        this.username = username;
        this.password = password;
    }

    @Override
    public String getAuthorizationHeaderValue() {
        var credentials = username + ":" + password;
        return "Basic " + Base64.getEncoder().encodeToString(credentials.getBytes(StandardCharsets.UTF_8));
    }
}
```

`ApiKeyAuthRequestInterceptor.java`:

```java
package org.eclipse.slm.aas.clients.core.auth;

/** Sends the API key as the raw {@code Authorization} header value. */
public class ApiKeyAuthRequestInterceptor extends AuthRequestInterceptor {

    private final String apiKey;

    public ApiKeyAuthRequestInterceptor(String apiKey) {
        this.apiKey = apiKey;
    }

    @Override
    public String getAuthorizationHeaderValue() {
        return apiKey;
    }
}
```

`OAuth2AuthRequestInterceptor.java`:

```java
package org.eclipse.slm.aas.clients.core.auth;

import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.Base64;

/** OAuth2 client-credentials flow; caches the token until 30 s before it expires. */
public class OAuth2AuthRequestInterceptor extends AuthRequestInterceptor {

    private final String tokenUrl;
    private final String clientId;
    private final String clientSecret;
    private final ObjectMapper mapper = new ObjectMapper();

    private String accessToken;
    private long expiresAt;

    public OAuth2AuthRequestInterceptor(String tokenUrl, String clientId, String clientSecret) {
        this.tokenUrl = tokenUrl;
        this.clientId = clientId;
        this.clientSecret = clientSecret;
    }

    @Override
    public synchronized String getAuthorizationHeaderValue() {
        try {
            if (accessToken == null || System.currentTimeMillis() > expiresAt) {
                fetchToken();
            }
            return "Bearer " + accessToken;
        } catch (IOException e) {
            throw new IllegalStateException("Failed to get OAuth2 token from '" + tokenUrl + "': " + e.getMessage(), e);
        }
    }

    public synchronized String fetchToken() throws IOException {
        var connection = (HttpURLConnection) URI.create(tokenUrl).toURL().openConnection();
        connection.setRequestMethod("POST");
        connection.setDoOutput(true);
        connection.setRequestProperty("Content-Type", "application/x-www-form-urlencoded");
        var basicAuth = Base64.getEncoder()
                .encodeToString((clientId + ":" + clientSecret).getBytes(StandardCharsets.UTF_8));
        connection.setRequestProperty("Authorization", "Basic " + basicAuth);
        try (OutputStream os = connection.getOutputStream()) {
            os.write("grant_type=client_credentials".getBytes(StandardCharsets.UTF_8));
        }
        var status = connection.getResponseCode();
        var stream = (status >= 200 && status < 300) ? connection.getInputStream() : connection.getErrorStream();
        var json = mapper.readTree(stream);
        if (json == null || !json.has("access_token")) {
            throw new IOException("Token response contains no access_token: " + json);
        }
        accessToken = json.get("access_token").asText();
        var expiresIn = json.has("expires_in") ? json.get("expires_in").asInt() : 3600;
        expiresAt = System.currentTimeMillis() + (expiresIn - 30) * 1000L;
        return accessToken;
    }
}
```

`JwtAuthenticationTokenAuthRequestInterceptor.java` (compiles against the optional `spring-security-oauth2-resource-server` dependency; users of this class must have it on their classpath):

```java
package org.eclipse.slm.aas.clients.core.auth;

import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

/**
 * Forwards the token of a Spring Security {@link JwtAuthenticationToken}.
 * Requires {@code spring-security-oauth2-resource-server} on the classpath (optional dependency).
 */
public class JwtAuthenticationTokenAuthRequestInterceptor extends AuthRequestInterceptor {

    private final JwtAuthenticationToken jwtAuthenticationToken;

    public JwtAuthenticationTokenAuthRequestInterceptor(JwtAuthenticationToken jwtAuthenticationToken) {
        this.jwtAuthenticationToken = jwtAuthenticationToken;
    }

    @Override
    public String getAuthorizationHeaderValue() {
        return "Bearer " + jwtAuthenticationToken.getToken().getTokenValue();
    }
}
```

- [ ] **Step 4: Run the test to verify it passes**

Run: `mvn -q -pl aas.clients.core test -Dtest=AuthRequestInterceptorTest -Dgpg.skip=true`
Expected: BUILD SUCCESS, 3 tests passed.

- [ ] **Step 5: Commit**

```bash
git add aas.clients.core/src
git commit -m "feat(clients-core): Move auth request interceptors to core"
```

---

### Task 9: Client config, Feign factory and `DescriptionClient`

**Files:**
- Create: `aas.clients.core/src/main/java/org/eclipse/slm/aas/clients/core/http/AasClientConfig.java`
- Create: `aas.clients.core/src/main/java/org/eclipse/slm/aas/clients/core/http/AasJsonEncoder.java`
- Create: `aas.clients.core/src/main/java/org/eclipse/slm/aas/clients/core/http/InsecureClient.java`
- Create: `aas.clients.core/src/main/java/org/eclipse/slm/aas/clients/core/http/AasFeignClientFactory.java`
- Create: `aas.clients.core/src/main/java/org/eclipse/slm/aas/clients/core/description/DescriptionApi.java`
- Create: `aas.clients.core/src/main/java/org/eclipse/slm/aas/clients/core/description/DescriptionClient.java`
- Test: `aas.clients.core/src/test/java/org/eclipse/slm/aas/clients/core/http/AasFeignClientFactoryTest.java`
- Test: `aas.clients.core/src/test/java/org/eclipse/slm/aas/clients/core/description/DescriptionClientTest.java`

- [ ] **Step 1: Write the failing tests**

`AasFeignClientFactoryTest.java`:

```java
package org.eclipse.slm.aas.clients.core.http;

import com.fasterxml.jackson.databind.JsonNode;
import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import feign.Param;
import feign.RequestLine;
import feign.RetryableException;
import org.eclipse.digitaltwin.aas4j.v3.model.SubmodelDescriptor;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultEndpoint;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultProtocolInformation;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultSubmodelDescriptor;
import org.eclipse.slm.aas.clients.core.auth.BearerTokenAuthRequestInterceptor;
import org.eclipse.slm.aas.clients.core.error.NotFoundException;
import org.eclipse.slm.aas.clients.core.profile.ProfileSelection;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import java.time.Duration;

import static com.github.tomakehurst.wiremock.client.WireMock.*;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AasFeignClientFactoryTest {

    @RegisterExtension
    static WireMockExtension wm = WireMockExtension.newInstance().options(wireMockConfig().dynamicPort()).build();

    interface TestApi {
        @RequestLine("GET /things/{id}")
        SubmodelDescriptor get(@Param("id") String id);

        @RequestLine("POST /things")
        void post(SubmodelDescriptor body);

        @RequestLine("GET /raw")
        JsonNode raw();
    }

    private static AasClientConfig config(String baseUrl) {
        return new AasClientConfig(baseUrl, null, false, null, null, null, null);
    }

    @Test
    void sendsAcceptHeaderAndAuthAndDecodesAasModel() {
        wm.stubFor(get("/things/abc").willReturn(okJson("""
                {"id":"urn:x:1","idShort":"s1","endpoints":[{"interface":"SUBMODEL-3.0",
                "protocolInformation":{"href":"http://x/submodels/1"}}]}""")));
        var config = new AasClientConfig(wm.baseUrl(), new BearerTokenAuthRequestInterceptor("t0k"),
                false, null, null, null, null);

        var descriptor = AasFeignClientFactory.create(TestApi.class, config).get("abc");

        assertThat(descriptor.getId()).isEqualTo("urn:x:1");
        assertThat(descriptor.getEndpoints()).singleElement()
                .satisfies(e -> assertThat(e.getProtocolInformation().getHref()).isEqualTo("http://x/submodels/1"));
        wm.verify(getRequestedFor(urlEqualTo("/things/abc"))
                .withHeader("Accept", equalTo("application/json"))
                .withHeader("Authorization", equalTo("Bearer t0k")));
    }

    @Test
    void encodesBodyAsCompactJsonWithContentType() {
        wm.stubFor(post("/things").willReturn(created()));
        var descriptor = new DefaultSubmodelDescriptor.Builder()
                .id("urn:x:1")
                .endpoints(new DefaultEndpoint.Builder()._interface("SUBMODEL-3.0")
                        .protocolInformation(new DefaultProtocolInformation.Builder().href("http://x").build())
                        .build())
                .build();

        AasFeignClientFactory.create(TestApi.class, config(wm.baseUrl())).post(descriptor);

        wm.verify(postRequestedFor(urlEqualTo("/things"))
                .withHeader("Content-Type", containing("application/json"))
                .withRequestBody(matchingJsonPath("$.id", equalTo("urn:x:1")))
                .withRequestBody(matchingJsonPath("$.endpoints[0].interface", equalTo("SUBMODEL-3.0")))
                .withRequestBody(notContaining("\n")));
    }

    @Test
    void mapsErrorsToAasExceptions() {
        wm.stubFor(get("/things/missing").willReturn(notFound()));

        assertThatThrownBy(() -> AasFeignClientFactory.create(TestApi.class, config(wm.baseUrl())).get("missing"))
                .isInstanceOf(NotFoundException.class);
    }

    @Test
    void appliesReadTimeoutWithoutRetrying() {
        wm.stubFor(get("/raw").willReturn(okJson("{}").withFixedDelay(1500)));
        var config = new AasClientConfig(wm.baseUrl(), null, false, null, Duration.ofMillis(200), null, null);

        assertThatThrownBy(() -> AasFeignClientFactory.create(TestApi.class, config).raw())
                .isInstanceOf(RetryableException.class);
        wm.verify(1, getRequestedFor(urlEqualTo("/raw")));
    }

    @Test
    void configNormalizesBaseUrlAndAppliesDefaults() {
        var config = new AasClientConfig("http://host/api/v3.0/", null, false, null, null, null, null);

        assertThat(config.baseUrl()).isEqualTo("http://host/api/v3.0");
        assertThat(config.connectTimeout()).isEqualTo(AasClientConfig.DEFAULT_CONNECT_TIMEOUT);
        assertThat(config.readTimeout()).isEqualTo(AasClientConfig.DEFAULT_READ_TIMEOUT);
        assertThat(config.profileSelection()).isEqualTo(ProfileSelection.none());
        assertThatThrownBy(() -> new AasClientConfig(" ", null, false, null, null, null, null))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
```

`DescriptionClientTest.java`:

```java
package org.eclipse.slm.aas.clients.core.description;

import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import org.eclipse.slm.aas.clients.core.http.AasClientConfig;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import static com.github.tomakehurst.wiremock.client.WireMock.*;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.assertj.core.api.Assertions.assertThat;

class DescriptionClientTest {

    @RegisterExtension
    static WireMockExtension wm = WireMockExtension.newInstance().options(wireMockConfig().dynamicPort()).build();

    @Test
    void readsProfilesAndIgnoresUnknownAttributes() {
        wm.stubFor(get("/description").willReturn(okJson("""
                {"profiles":["https://admin-shell.io/aas/API/3/0/SubmodelRegistryServiceSpecification/SSP-001",
                "https://basyx.org/aas/API/3/0/BaSyxServiceSpecification/SSP-001"],"vendor":"x"}""")));

        var client = new DescriptionClient(new AasClientConfig(wm.baseUrl(), null, false, null, null, null, null));

        assertThat(client.getDescription().profiles()).containsExactly(
                "https://admin-shell.io/aas/API/3/0/SubmodelRegistryServiceSpecification/SSP-001",
                "https://basyx.org/aas/API/3/0/BaSyxServiceSpecification/SSP-001");
    }
}
```

- [ ] **Step 2: Run the tests to verify they fail**

Run: `mvn -q -pl aas.clients.core test -Dtest='AasFeignClientFactoryTest,DescriptionClientTest' -Dgpg.skip=true`
Expected: compilation failure.

- [ ] **Step 3: Implement**

`AasClientConfig.java`:

```java
package org.eclipse.slm.aas.clients.core.http;

import org.eclipse.slm.aas.clients.core.auth.AuthRequestInterceptor;
import org.eclipse.slm.aas.clients.core.profile.ProfileSelection;
import org.eclipse.slm.aas.clients.core.version.ApiVersion;

import java.time.Duration;

/**
 * Immutable client configuration. {@code null} values for timeouts and profile selection are
 * replaced by defaults; {@code apiVersion} and {@code auth} may stay {@code null}.
 *
 * @param baseUrl       base URL including any path prefix such as {@code /api/v3.0}; trailing slashes are removed
 * @param apiVersion    API version to use, or {@code null} to derive it from the profiles (default: latest)
 */
public record AasClientConfig(String baseUrl,
                              AuthRequestInterceptor auth,
                              boolean disableSslCertificateValidation,
                              Duration connectTimeout,
                              Duration readTimeout,
                              ApiVersion apiVersion,
                              ProfileSelection profileSelection) {

    public static final Duration DEFAULT_CONNECT_TIMEOUT = Duration.ofSeconds(10);
    public static final Duration DEFAULT_READ_TIMEOUT = Duration.ofSeconds(60);

    public AasClientConfig {
        if (baseUrl == null || baseUrl.isBlank()) {
            throw new IllegalArgumentException("baseUrl must not be null or blank");
        }
        baseUrl = baseUrl.trim().replaceAll("/+$", "");
        connectTimeout = connectTimeout != null ? connectTimeout : DEFAULT_CONNECT_TIMEOUT;
        readTimeout = readTimeout != null ? readTimeout : DEFAULT_READ_TIMEOUT;
        profileSelection = profileSelection != null ? profileSelection : ProfileSelection.none();
    }
}
```

`AasJsonEncoder.java`:

```java
package org.eclipse.slm.aas.clients.core.http;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import feign.RequestTemplate;
import feign.codec.EncodeException;
import feign.codec.Encoder;

import java.lang.reflect.Type;
import java.nio.charset.StandardCharsets;

/** Serializes request bodies by their runtime type with the AAS mapper. */
public class AasJsonEncoder implements Encoder {

    private final ObjectMapper mapper;

    public AasJsonEncoder(ObjectMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    public void encode(Object object, Type bodyType, RequestTemplate template) {
        try {
            template.body(mapper.writeValueAsBytes(object), StandardCharsets.UTF_8);
        } catch (JsonProcessingException e) {
            throw new EncodeException("Failed to serialize request body: " + e.getMessage(), e);
        }
        if (!template.headers().containsKey("Content-Type")) {
            template.header("Content-Type", "application/json");
        }
    }
}
```

`InsecureClient.java`:

```java
package org.eclipse.slm.aas.clients.core.http;

import feign.Client;

import javax.net.ssl.SSLContext;
import javax.net.ssl.TrustManager;
import javax.net.ssl.X509TrustManager;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.security.cert.X509Certificate;

/** Feign client that accepts every certificate and host name. Only for development setups. */
final class InsecureClient {

    private InsecureClient() {
    }

    static Client create() {
        try {
            TrustManager[] trustAll = {new X509TrustManager() {
                @Override
                public void checkClientTrusted(X509Certificate[] chain, String authType) {
                }

                @Override
                public void checkServerTrusted(X509Certificate[] chain, String authType) {
                }

                @Override
                public X509Certificate[] getAcceptedIssuers() {
                    return new X509Certificate[0];
                }
            }};
            var sslContext = SSLContext.getInstance("TLS");
            sslContext.init(null, trustAll, new SecureRandom());
            return new Client.Default(sslContext.getSocketFactory(), (hostname, session) -> true);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("Failed to initialize insecure SSL client", e);
        }
    }
}
```

`AasFeignClientFactory.java`:

```java
package org.eclipse.slm.aas.clients.core.http;

import feign.Feign;
import feign.Request;
import feign.Retryer;
import feign.jackson.JacksonDecoder;
import org.eclipse.slm.aas.clients.core.error.AasErrorDecoder;

import java.util.concurrent.TimeUnit;

/** Creates Feign targets with AAS JSON handling, error mapping, auth and timeouts. */
public final class AasFeignClientFactory {

    private AasFeignClientFactory() {
    }

    public static <T> T create(Class<T> apiType, AasClientConfig config) {
        return create(apiType, config, true);
    }

    /**
     * @param followRedirects {@code false} for endpoints where a redirect is part of the protocol
     *                        (e.g. bulk status: 302 means "finished")
     */
    public static <T> T create(Class<T> apiType, AasClientConfig config, boolean followRedirects) {
        var mapper = AasJson.mapper();
        var builder = Feign.builder()
                .encoder(new AasJsonEncoder(mapper))
                .decoder(new JacksonDecoder(mapper))
                .errorDecoder(new AasErrorDecoder(mapper))
                .retryer(Retryer.NEVER_RETRY)
                .options(new Request.Options(
                        config.connectTimeout().toMillis(), TimeUnit.MILLISECONDS,
                        config.readTimeout().toMillis(), TimeUnit.MILLISECONDS,
                        followRedirects))
                .requestInterceptor(template -> {
                    if (!template.headers().containsKey("Accept")) {
                        template.header("Accept", "application/json");
                    }
                });
        if (config.disableSslCertificateValidation()) {
            builder.client(InsecureClient.create());
        }
        if (config.auth() != null) {
            builder.requestInterceptor(config.auth());
        }
        return builder.target(apiType, config.baseUrl());
    }
}
```

`DescriptionApi.java`:

```java
package org.eclipse.slm.aas.clients.core.description;

import feign.RequestLine;

/** GET /description, offered by every AAS service. */
public interface DescriptionApi {

    @RequestLine("GET /description")
    ServiceDescription getDescription();
}
```

`DescriptionClient.java`:

```java
package org.eclipse.slm.aas.clients.core.description;

import org.eclipse.slm.aas.clients.core.http.AasClientConfig;
import org.eclipse.slm.aas.clients.core.http.AasFeignClientFactory;

/** Reads the self-description (supported profiles) of an AAS service. */
public class DescriptionClient {

    private final DescriptionApi api;

    public DescriptionClient(AasClientConfig config) {
        this.api = AasFeignClientFactory.create(DescriptionApi.class, config);
    }

    public ServiceDescription getDescription() {
        return api.getDescription();
    }
}
```

- [ ] **Step 4: Run the tests to verify they pass**

Run: `mvn -q -pl aas.clients.core test -Dtest='AasFeignClientFactoryTest,DescriptionClientTest' -Dgpg.skip=true`
Expected: BUILD SUCCESS, 6 tests passed.

- [ ] **Step 5: Commit**

```bash
git add aas.clients.core/src
git commit -m "feat(clients-core): Add client config, Feign factory and description client"
```

---

### Task 10: Paging

**Files:**
- Create in `aas.clients.core/src/main/java/org/eclipse/slm/aas/clients/core/paging/`: `PageRequest.java`, `Page.java`, `PagingMetadata.java`, `PagedResultDto.java`, `Pages.java`
- Test: `aas.clients.core/src/test/java/org/eclipse/slm/aas/clients/core/paging/PagingTest.java`

- [ ] **Step 1: Write the failing test**

```java
package org.eclipse.slm.aas.clients.core.paging;

import com.fasterxml.jackson.core.type.TypeReference;
import org.eclipse.digitaltwin.aas4j.v3.model.SubmodelDescriptor;
import org.eclipse.slm.aas.clients.core.http.AasJson;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PagingTest {

    @Test
    void decodesPagedResultWithCursor() throws Exception {
        var json = """
                {"paging_metadata":{"cursor":"dXJuOng6Mw=="},
                 "result":[{"id":"urn:x:1","endpoints":[{"interface":"SUBMODEL-3.0","protocolInformation":{"href":"http://x"}}]}]}
                """;

        PagedResultDto<SubmodelDescriptor> dto = AasJson.mapper().readValue(json, new TypeReference<>() {});
        var page = dto.toPage();

        assertThat(page.items()).extracting(SubmodelDescriptor::getId).containsExactly("urn:x:1");
        assertThat(page.nextCursor()).contains("dXJuOng6Mw==");
        assertThat(page.hasNext()).isTrue();
    }

    @Test
    void lastPageHasNoCursor() throws Exception {
        PagedResultDto<SubmodelDescriptor> dto = AasJson.mapper()
                .readValue("{\"paging_metadata\":{},\"result\":[]}", new TypeReference<>() {});

        assertThat(dto.toPage().nextCursor()).isEmpty();
        assertThat(dto.toPage().items()).isEmpty();
    }

    @Test
    void pageRequestValidatesLimit() {
        assertThat(PageRequest.of(5).limit()).isEqualTo(5);
        assertThat(PageRequest.unpaged().limit()).isNull();
        assertThat(PageRequest.of(5).withCursor("c").cursor()).isEqualTo("c");
        assertThatThrownBy(() -> PageRequest.of(0)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void streamAllFollowsCursorsLazily() {
        var pages = Map.of(
                "", new Page<>(List.of("a", "b"), Optional.of("c1")),
                "c1", new Page<>(List.of("c"), Optional.of("c2")),
                "c2", new Page<>(List.<String>of(), Optional.empty()));
        var requested = new ArrayList<PageRequest>();

        var stream = Pages.streamAll(PageRequest.of(2), request -> {
            requested.add(request);
            return pages.get(request.cursor() == null ? "" : request.cursor());
        });

        assertThat(requested).isEmpty();
        assertThat(stream.toList()).containsExactly("a", "b", "c");
        assertThat(requested).extracting(PageRequest::cursor).containsExactly(null, "c1", "c2");
        assertThat(requested).extracting(PageRequest::limit).containsOnly(2);
    }

    @Test
    void streamAllStopsAfterFirstElementsWhenLimited() {
        var requested = new ArrayList<PageRequest>();

        var first = Pages.streamAll(PageRequest.unpaged(), request -> {
            requested.add(request);
            return new Page<>(List.of("x", "y"), Optional.of("more"));
        }).findFirst();

        assertThat(first).contains("x");
        assertThat(requested).hasSize(1);
    }
}
```

- [ ] **Step 2: Run the test to verify it fails**

Run: `mvn -q -pl aas.clients.core test -Dtest=PagingTest -Dgpg.skip=true`
Expected: compilation failure.

- [ ] **Step 3: Implement**

`PageRequest.java`:

```java
package org.eclipse.slm.aas.clients.core.paging;

/**
 * Paging parameters ({@code limit}, {@code cursor}). {@code null} values are not sent,
 * so the server applies its defaults.
 */
public record PageRequest(Integer limit, String cursor) {

    public PageRequest {
        if (limit != null && limit < 1) {
            throw new IllegalArgumentException("limit must be >= 1, was " + limit);
        }
    }

    public static PageRequest of(int limit) {
        return new PageRequest(limit, null);
    }

    /** No limit and no cursor: the server's default page size applies. */
    public static PageRequest unpaged() {
        return new PageRequest(null, null);
    }

    public PageRequest withCursor(String cursor) {
        return new PageRequest(limit, cursor);
    }
}
```

`Page.java`:

```java
package org.eclipse.slm.aas.clients.core.paging;

import java.util.List;
import java.util.Optional;

/** One page of results and the cursor of the next page, if there is one. */
public record Page<T>(List<T> items, Optional<String> nextCursor) {

    public Page {
        items = items == null ? List.of() : List.copyOf(items);
        nextCursor = nextCursor == null ? Optional.empty() : nextCursor;
    }

    public boolean hasNext() {
        return nextCursor.isPresent();
    }
}
```

`PagingMetadata.java`:

```java
package org.eclipse.slm.aas.clients.core.paging;

import com.fasterxml.jackson.annotation.JsonProperty;

/** {@code paging_metadata} of paged and query results. {@code resultType} is only set by query endpoints. */
public record PagingMetadata(@JsonProperty("cursor") String cursor,
                             @JsonProperty("resultType") String resultType) {
}
```

`PagedResultDto.java`:

```java
package org.eclipse.slm.aas.clients.core.paging;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.Optional;

/** Wire format of AAS {@code PagedResult} responses. */
public record PagedResultDto<T>(@JsonProperty("paging_metadata") PagingMetadata pagingMetadata,
                                @JsonProperty("result") java.util.List<T> result) {

    public Page<T> toPage() {
        var cursor = Optional.ofNullable(pagingMetadata)
                .map(PagingMetadata::cursor)
                .filter(c -> !c.isBlank());
        return new Page<>(result, cursor);
    }
}
```

`Pages.java`:

```java
package org.eclipse.slm.aas.clients.core.paging;

import java.util.Collections;
import java.util.Iterator;
import java.util.NoSuchElementException;
import java.util.Spliterator;
import java.util.Spliterators;
import java.util.function.Function;
import java.util.stream.Stream;
import java.util.stream.StreamSupport;

public final class Pages {

    private Pages() {
    }

    /**
     * Lazily streams all items, fetching the next page only when the previous one is used up.
     * No request is made until the stream is consumed.
     */
    public static <T> Stream<T> streamAll(PageRequest first, Function<PageRequest, Page<T>> fetcher) {
        Iterator<T> iterator = new Iterator<>() {
            private PageRequest next = first;
            private Iterator<T> current = Collections.emptyIterator();
            private boolean lastPageFetched = false;

            @Override
            public boolean hasNext() {
                while (!current.hasNext()) {
                    if (lastPageFetched) {
                        return false;
                    }
                    var page = fetcher.apply(next);
                    current = page.items().iterator();
                    if (page.nextCursor().isPresent()) {
                        next = next.withCursor(page.nextCursor().get());
                    } else {
                        lastPageFetched = true;
                    }
                }
                return true;
            }

            @Override
            public T next() {
                if (!hasNext()) {
                    throw new NoSuchElementException();
                }
                return current.next();
            }
        };
        return StreamSupport.stream(Spliterators.spliteratorUnknownSize(iterator, Spliterator.ORDERED), false);
    }
}
```

- [ ] **Step 4: Run the test to verify it passes**

Run: `mvn -q -pl aas.clients.core test -Dtest=PagingTest -Dgpg.skip=true`
Expected: BUILD SUCCESS, 5 tests passed.

- [ ] **Step 5: Commit**

```bash
git add aas.clients.core/src
git commit -m "feat(clients-core): Add cursor paging with lazy streaming"
```

---

### Task 11: Query support

**Files:**
- Create in `aas.clients.core/src/main/java/org/eclipse/slm/aas/clients/core/query/`: `AasQuery.java`, `QueryResultDto.java`, `QueryPage.java`
- Test: `aas.clients.core/src/test/java/org/eclipse/slm/aas/clients/core/query/QueryTest.java`

- [ ] **Step 1: Write the failing test**

```java
package org.eclipse.slm.aas.clients.core.query;

import org.eclipse.digitaltwin.aas4j.v3.model.SubmodelDescriptor;
import org.eclipse.slm.aas.clients.core.http.AasJson;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class QueryTest {

    private static final String QUERY = """
            {"$condition":{"$eq":[{"$field":"$sm#idShort"},{"$strVal":"Nameplate"}]}}""";

    @Test
    void serializesAsRawJson() throws Exception {
        var query = AasQuery.parse(QUERY);

        assertThat(AasJson.mapper().writeValueAsString(query))
                .isEqualTo(AasJson.mapper().readTree(QUERY).toString());
    }

    @Test
    void requiresCondition() {
        assertThatThrownBy(() -> AasQuery.parse("{\"$select\":\"id\"}"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("$condition");
        assertThatThrownBy(() -> AasQuery.parse("not json"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void decodesDescriptorsAndIdentifiers() throws Exception {
        var json = """
                {"paging_metadata":{"cursor":"next","resultType":"SubmodelDescriptor"},
                 "result":[{"id":"urn:x:1","endpoints":[{"interface":"SUBMODEL-3.0","protocolInformation":{"href":"http://x"}}]},
                           "urn:x:2"]}""";

        var page = AasJson.mapper().readValue(json, QueryResultDto.class).toQueryPage(SubmodelDescriptor.class);

        assertThat(page.items()).extracting(SubmodelDescriptor::getId).containsExactly("urn:x:1");
        assertThat(page.identifiers()).containsExactly("urn:x:2");
        assertThat(page.nextCursor()).contains("next");
    }
}
```

- [ ] **Step 2: Run the test to verify it fails**

Run: `mvn -q -pl aas.clients.core test -Dtest=QueryTest -Dgpg.skip=true`
Expected: compilation failure.

- [ ] **Step 3: Implement**

`AasQuery.java`:

```java
package org.eclipse.slm.aas.clients.core.query;

import com.fasterxml.jackson.annotation.JsonValue;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import org.eclipse.slm.aas.clients.core.http.AasJson;

import java.util.Objects;

/**
 * An AAS Query Language query (body of the {@code /query/...} endpoints), kept as raw JSON.
 * A typed query builder is out of scope.
 */
public final class AasQuery {

    private final JsonNode json;

    private AasQuery(JsonNode json) {
        this.json = json;
    }

    public static AasQuery of(JsonNode json) {
        Objects.requireNonNull(json, "json");
        if (!json.isObject() || !json.has("$condition")) {
            throw new IllegalArgumentException("A query must be a JSON object with a '$condition' member: " + json);
        }
        return new AasQuery(json.deepCopy());
    }

    public static AasQuery parse(String json) {
        try {
            return of(AasJson.mapper().readTree(json));
        } catch (JsonProcessingException e) {
            throw new IllegalArgumentException("Query is not valid JSON: " + e.getOriginalMessage(), e);
        }
    }

    @JsonValue
    public JsonNode json() {
        return json.deepCopy();
    }

    @Override
    public String toString() {
        return json.toString();
    }
}
```

`QueryPage.java`:

```java
package org.eclipse.slm.aas.clients.core.query;

import java.util.List;
import java.util.Optional;

/**
 * One page of query results. Depending on {@code $select}, the server returns full objects ({@link #items()})
 * or only identifiers ({@link #identifiers()}).
 */
public record QueryPage<T>(List<T> items, List<String> identifiers, Optional<String> nextCursor) {

    public QueryPage {
        items = List.copyOf(items);
        identifiers = List.copyOf(identifiers);
    }
}
```

`QueryResultDto.java`:

```java
package org.eclipse.slm.aas.clients.core.query;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.databind.JsonNode;
import org.eclipse.slm.aas.clients.core.http.AasJson;
import org.eclipse.slm.aas.clients.core.paging.PagingMetadata;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/** Wire format of {@code QueryResult*} responses. */
public record QueryResultDto(@JsonProperty("paging_metadata") PagingMetadata pagingMetadata,
                             @JsonProperty("result") List<JsonNode> result) {

    public <T> QueryPage<T> toQueryPage(Class<T> type) {
        var items = new ArrayList<T>();
        var identifiers = new ArrayList<String>();
        for (var node : result == null ? List.<JsonNode>of() : result) {
            if (node.isTextual()) {
                identifiers.add(node.asText());
            } else {
                items.add(AasJson.mapper().convertValue(node, type));
            }
        }
        var cursor = Optional.ofNullable(pagingMetadata)
                .map(PagingMetadata::cursor)
                .filter(c -> !c.isBlank());
        return new QueryPage<>(items, identifiers, cursor);
    }
}
```

- [ ] **Step 4: Run the test to verify it passes**

Run: `mvn -q -pl aas.clients.core test -Dtest=QueryTest -Dgpg.skip=true`
Expected: BUILD SUCCESS, 3 tests passed.

- [ ] **Step 5: Commit**

```bash
git add aas.clients.core/src
git commit -m "feat(clients-core): Add AAS query request and result types"
```

---

### Task 12: Bulk / async support

**Files:**
- Create in `aas.clients.core/src/main/java/org/eclipse/slm/aas/clients/core/async/`: `ExecutionState.java`, `BaseOperationResult.java`, `BulkHandle.java`, `BulkStatus.java`, `BulkResult.java`, `AsyncTimeoutException.java`, `BulkResponses.java`
- Test: `aas.clients.core/src/test/java/org/eclipse/slm/aas/clients/core/async/BulkResponsesTest.java`

- [ ] **Step 1: Write the failing test**

```java
package org.eclipse.slm.aas.clients.core.async;

import org.eclipse.slm.aas.clients.core.error.BadRequestException;
import org.eclipse.slm.aas.clients.core.error.NotFoundException;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.ArrayDeque;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.eclipse.slm.aas.clients.core.TestResponses.response;

class BulkResponsesTest {

    @Test
    void acceptedResponseYieldsHandleFromLocation() {
        var handle = BulkResponses.toHandle("Api#bulk()",
                response(202, Map.of("Location", "http://host/api/v3.1/bulk/status/aGFuZGxlLTE"), null));

        assertThat(handle.handleId()).isEqualTo("aGFuZGxlLTE");
    }

    @Test
    void relativeLocationWorksToo() {
        assertThat(BulkHandle.fromLocation("bulk/status/abc/").handleId()).isEqualTo("abc");
        assertThat(BulkHandle.fromLocation("/bulk/status/abc?x=1").handleId()).isEqualTo("abc");
    }

    @Test
    void acceptedWithoutLocationFails() {
        assertThatThrownBy(() -> BulkResponses.toHandle("Api#bulk()", response(202, null)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Location");
    }

    @Test
    void errorOnSubmitIsThrown() {
        assertThatThrownBy(() -> BulkResponses.toHandle("Api#bulk()",
                response(400, "{\"messages\":[{\"text\":\"bad\"}]}")))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("bad");
    }

    @Test
    void statusRunningAndFinished() {
        var running = BulkResponses.toStatus("Api#status()",
                response(200, "{\"executionState\":\"Running\",\"success\":false,\"messages\":[]}"));
        var finished = BulkResponses.toStatus("Api#status()",
                response(302, Map.of("Location", "/bulk/result/abc"), null));

        assertThat(running).isInstanceOfSatisfying(BulkStatus.Running.class,
                r -> assertThat(r.result().executionState()).isEqualTo(ExecutionState.RUNNING));
        assertThat(finished).isInstanceOf(BulkStatus.Finished.class);
        assertThatThrownBy(() -> BulkResponses.toStatus("Api#status()", response(404, null)))
                .isInstanceOf(NotFoundException.class);
    }

    @Test
    void resultSuccessAndFailure() {
        var ok = BulkResponses.toResult("Api#result()", response(204, null));
        var failed = BulkResponses.toResult("Api#result()",
                response(400, "{\"messages\":[{\"messageType\":\"Error\",\"text\":\"element 2 invalid\"}]}"));

        assertThat(ok.success()).isTrue();
        assertThat(ok.messages()).isEmpty();
        assertThat(failed.success()).isFalse();
        assertThat(failed.messages()).extracting("text").containsExactly("element 2 invalid");
        assertThatThrownBy(() -> BulkResponses.toResult("Api#result()", response(404, null)))
                .isInstanceOf(NotFoundException.class);
    }

    @Test
    void awaitPollsUntilFinished() {
        var states = new ArrayDeque<BulkStatus>(List.of(
                new BulkStatus.Running(new BaseOperationResult(List.of(), ExecutionState.RUNNING, false)),
                new BulkStatus.Running(new BaseOperationResult(List.of(), ExecutionState.RUNNING, false)),
                new BulkStatus.Finished()));

        var result = BulkResponses.await(states::pop, () -> new BulkResult(true, List.of()),
                Duration.ofSeconds(5), Duration.ofMillis(1));

        assertThat(result.success()).isTrue();
        assertThat(states).isEmpty();
    }

    @Test
    void awaitTimesOut() {
        var running = new BulkStatus.Running(new BaseOperationResult(List.of(), ExecutionState.RUNNING, false));

        assertThatThrownBy(() -> BulkResponses.await(() -> running, () -> new BulkResult(true, List.of()),
                Duration.ofMillis(30), Duration.ofMillis(5)))
                .isInstanceOf(AsyncTimeoutException.class);
    }
}
```

- [ ] **Step 2: Run the test to verify it fails**

Run: `mvn -q -pl aas.clients.core test -Dtest=BulkResponsesTest -Dgpg.skip=true`
Expected: compilation failure.

- [ ] **Step 3: Implement**

`ExecutionState.java`:

```java
package org.eclipse.slm.aas.clients.core.async;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;

public enum ExecutionState {
    INITIATED("Initiated"),
    RUNNING("Running"),
    COMPLETED("Completed"),
    CANCELED("Canceled"),
    FAILED("Failed"),
    TIMEOUT("Timeout");

    private final String value;

    ExecutionState(String value) {
        this.value = value;
    }

    @JsonValue
    public String value() {
        return value;
    }

    @JsonCreator
    public static ExecutionState fromValue(String value) {
        for (var state : values()) {
            if (state.value.equalsIgnoreCase(value)) {
                return state;
            }
        }
        throw new IllegalArgumentException("Unknown execution state: " + value);
    }
}
```

`BaseOperationResult.java`:

```java
package org.eclipse.slm.aas.clients.core.async;

import com.fasterxml.jackson.annotation.JsonProperty;
import org.eclipse.slm.aas.clients.core.error.Message;

import java.util.List;

/** AAS {@code BaseOperationResult}: state of an asynchronous operation. */
public record BaseOperationResult(@JsonProperty("messages") List<Message> messages,
                                  @JsonProperty("executionState") ExecutionState executionState,
                                  @JsonProperty("success") Boolean success) {

    public BaseOperationResult {
        messages = messages == null ? List.of() : List.copyOf(messages);
    }
}
```

`BulkHandle.java`:

```java
package org.eclipse.slm.aas.clients.core.async;

import java.util.Objects;

/**
 * Handle of an asynchronous bulk request. {@code handleId} is used as-is in
 * {@code /bulk/status/{handleId}} and {@code /bulk/result/{handleId}} (the server returns it already encoded).
 */
public record BulkHandle(String handleId) {

    public BulkHandle {
        Objects.requireNonNull(handleId, "handleId");
        if (handleId.isBlank()) {
            throw new IllegalArgumentException("handleId must not be blank");
        }
    }

    /** Takes the last path segment of a {@code Location} header (absolute or relative). */
    public static BulkHandle fromLocation(String location) {
        Objects.requireNonNull(location, "location");
        var path = location.split("[?#]", 2)[0].replaceAll("/+$", "");
        return new BulkHandle(path.substring(path.lastIndexOf('/') + 1));
    }
}
```

`BulkStatus.java`:

```java
package org.eclipse.slm.aas.clients.core.async;

/** State of a bulk request: still running (HTTP 200) or finished (HTTP 302 to the result). */
public sealed interface BulkStatus {

    record Running(BaseOperationResult result) implements BulkStatus {
    }

    record Finished() implements BulkStatus {
    }
}
```

`BulkResult.java`:

```java
package org.eclipse.slm.aas.clients.core.async;

import org.eclipse.slm.aas.clients.core.error.Message;

import java.util.List;

/**
 * Outcome of a bulk request: {@code success} if all elements were processed (HTTP 204); otherwise the whole
 * transaction was rolled back (HTTP 400) and {@code messages} explain why.
 */
public record BulkResult(boolean success, List<Message> messages) {

    public BulkResult {
        messages = messages == null ? List.of() : List.copyOf(messages);
    }
}
```

`AsyncTimeoutException.java`:

```java
package org.eclipse.slm.aas.clients.core.async;

public class AsyncTimeoutException extends RuntimeException {

    public AsyncTimeoutException(String message) {
        super(message);
    }
}
```

`BulkResponses.java`:

```java
package org.eclipse.slm.aas.clients.core.async;

import feign.Response;
import org.eclipse.slm.aas.clients.core.error.AasErrorDecoder;
import org.eclipse.slm.aas.clients.core.http.AasJson;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.time.Duration;
import java.util.Collection;
import java.util.Optional;
import java.util.function.Supplier;

/** Interprets the raw responses of the bulk endpoints (shared by all registries). */
public final class BulkResponses {

    private static final AasErrorDecoder ERROR_DECODER = new AasErrorDecoder(AasJson.mapper());

    private BulkResponses() {
    }

    /** POST/PUT/DELETE {@code /bulk/...}: expects 202 Accepted with a {@code Location} header. */
    public static BulkHandle toHandle(String methodKey, Response response) {
        try (response) {
            if (response.status() == 202) {
                var location = header(response, "Location")
                        .orElseThrow(() -> new IllegalStateException("202 Accepted without Location header"));
                return BulkHandle.fromLocation(location);
            }
            throw error(methodKey, response);
        }
    }

    /** GET {@code /bulk/status/{handleId}} (redirects must not be followed). */
    public static BulkStatus toStatus(String methodKey, Response response) {
        try (response) {
            return switch (response.status()) {
                case 200 -> new BulkStatus.Running(read(response, BaseOperationResult.class));
                case 302, 303 -> new BulkStatus.Finished();
                default -> throw error(methodKey, response);
            };
        }
    }

    /** GET {@code /bulk/result/{handleId}}. */
    public static BulkResult toResult(String methodKey, Response response) {
        try (response) {
            return switch (response.status()) {
                case 200, 204 -> new BulkResult(true, java.util.List.of());
                case 400 -> new BulkResult(false, ERROR_DECODER.parseMessages(AasErrorDecoder.readBody(response)));
                default -> throw error(methodKey, response);
            };
        }
    }

    /** Polls {@code status} every {@code pollInterval} until it is finished, then returns {@code result}. */
    public static BulkResult await(Supplier<BulkStatus> status, Supplier<BulkResult> result,
                                   Duration timeout, Duration pollInterval) {
        var deadline = System.nanoTime() + timeout.toNanos();
        while (true) {
            if (status.get() instanceof BulkStatus.Finished) {
                return result.get();
            }
            if (System.nanoTime() >= deadline) {
                throw new AsyncTimeoutException("Bulk request not finished within " + timeout);
            }
            try {
                Thread.sleep(pollInterval.toMillis());
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException("Interrupted while waiting for bulk result", e);
            }
        }
    }

    private static RuntimeException error(String methodKey, Response response) {
        return (RuntimeException) ERROR_DECODER.decode(methodKey, response);
    }

    private static Optional<String> header(Response response, String name) {
        Collection<String> values = response.headers().get(name);
        return values == null ? Optional.empty() : values.stream().findFirst();
    }

    private static <T> T read(Response response, Class<T> type) {
        var body = AasErrorDecoder.readBody(response);
        if (body == null || body.isBlank()) {
            throw new IllegalStateException("Expected a " + type.getSimpleName() + " body but the response was empty");
        }
        try {
            return AasJson.mapper().readValue(body, type);
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot parse " + type.getSimpleName() + ": " + body, e);
        }
    }
}
```

- [ ] **Step 4: Run the test to verify it passes**

Run: `mvn -q -pl aas.clients.core test -Dtest=BulkResponsesTest -Dgpg.skip=true`
Expected: BUILD SUCCESS, 8 tests passed.

- [ ] **Step 5: Commit**

```bash
git add aas.clients.core/src
git commit -m "feat(clients-core): Add bulk request handles, status, result and polling"
```

---

### Task 13: `AbstractAasClient` and `AbstractAasClientBuilder`

**Files:**
- Create: `aas.clients.core/src/main/java/org/eclipse/slm/aas/clients/core/client/AbstractAasClient.java`
- Create: `aas.clients.core/src/main/java/org/eclipse/slm/aas/clients/core/client/AbstractAasClientBuilder.java`
- Test: `aas.clients.core/src/test/java/org/eclipse/slm/aas/clients/core/client/AbstractAasClientTest.java`

- [ ] **Step 1: Write the failing test**

```java
package org.eclipse.slm.aas.clients.core.client;

import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import org.eclipse.slm.aas.clients.core.auth.BearerTokenAuthRequestInterceptor;
import org.eclipse.slm.aas.clients.core.http.AasClientConfig;
import org.eclipse.slm.aas.clients.core.profile.DetectionFallback;
import org.eclipse.slm.aas.clients.core.profile.OperationNotSupportedByProfileException;
import org.eclipse.slm.aas.clients.core.profile.ProfileDetectionException;
import org.eclipse.slm.aas.clients.core.profile.TestOperation;
import org.eclipse.slm.aas.clients.core.profile.TestProfile;
import org.eclipse.slm.aas.clients.core.version.ApiVersion;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import java.time.Duration;
import java.util.List;

import static com.github.tomakehurst.wiremock.client.WireMock.*;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AbstractAasClientTest {

    @RegisterExtension
    static WireMockExtension wm = WireMockExtension.newInstance().options(wireMockConfig().dynamicPort()).build();

    static final class TestClient extends AbstractAasClient {
        TestClient(AasClientConfig config) {
            super(config, List.of(TestProfile.values()));
        }

        void write() {
            require(TestOperation.WRITE);
        }

        static Builder builder(String baseUrl) {
            return new Builder(baseUrl);
        }

        static final class Builder extends AbstractAasClientBuilder<TestProfile, Builder, TestClient> {
            Builder(String baseUrl) {
                super(baseUrl);
            }

            @Override
            protected Builder self() {
                return this;
            }

            @Override
            public TestClient build() {
                return new TestClient(config());
            }
        }
    }

    @Test
    void builderPassesAllSettings() {
        var auth = new BearerTokenAuthRequestInterceptor("x");
        var client = TestClient.builder(wm.baseUrl() + "/")
                .auth(auth)
                .connectTimeout(Duration.ofSeconds(1))
                .readTimeout(Duration.ofSeconds(2))
                .apiVersion(ApiVersion.V3_0)
                .build();

        assertThat(client.baseUrl()).isEqualTo(wm.baseUrl());
        assertThat(client.config().auth()).isSameAs(auth);
        assertThat(client.config().connectTimeout()).isEqualTo(Duration.ofSeconds(1));
        assertThat(client.config().readTimeout()).isEqualTo(Duration.ofSeconds(2));
        assertThat(client.apiVersion()).isEqualTo(ApiVersion.V3_0);
        assertThat(client.activeProfiles().isUnrestricted()).isTrue();
        wm.verify(0, anyRequestedFor(anyUrl()));
    }

    @Test
    void explicitProfileRestrictsOperations() {
        var client = TestClient.builder(wm.baseUrl()).profile(TestProfile.READ_V3_0).build();

        assertThat(client.supports(TestOperation.READ)).isTrue();
        assertThat(client.supports(TestOperation.WRITE)).isFalse();
        assertThatThrownBy(client::write).isInstanceOf(OperationNotSupportedByProfileException.class);
    }

    @Test
    void detectProfileCallsDescriptionOnBuild() {
        wm.stubFor(get("/description").willReturn(okJson(
                "{\"profiles\":[\"https://admin-shell.io/aas/API/3/1/TestServiceSpecification/SSP-001\"]}")));

        var client = TestClient.builder(wm.baseUrl()).detectProfile().build();

        assertThat(client.activeProfiles().profiles()).containsExactly(TestProfile.FULL_V3_1);
        assertThat(client.apiVersion()).isEqualTo(ApiVersion.V3_1);
        assertThat(client.getDescription().profiles()).hasSize(1);
    }

    @Test
    void detectProfileWithFailFallback() {
        wm.stubFor(get("/description").willReturn(notFound()));

        assertThatThrownBy(() -> TestClient.builder(wm.baseUrl()).detectProfile(DetectionFallback.FAIL).build())
                .isInstanceOf(ProfileDetectionException.class)
                .hasMessageContaining("404");
    }
}
```

- [ ] **Step 2: Run the test to verify it fails**

Run: `mvn -q -pl aas.clients.core test -Dtest=AbstractAasClientTest -Dgpg.skip=true`
Expected: compilation failure.

- [ ] **Step 3: Implement**

`AbstractAasClient.java`:

```java
package org.eclipse.slm.aas.clients.core.client;

import org.eclipse.slm.aas.clients.core.description.DescriptionClient;
import org.eclipse.slm.aas.clients.core.description.ServiceDescription;
import org.eclipse.slm.aas.clients.core.http.AasClientConfig;
import org.eclipse.slm.aas.clients.core.profile.ActiveProfiles;
import org.eclipse.slm.aas.clients.core.profile.ProfileResolver;
import org.eclipse.slm.aas.clients.core.profile.ServiceOperation;
import org.eclipse.slm.aas.clients.core.profile.ServiceProfile;
import org.eclipse.slm.aas.clients.core.version.ApiVersion;

import java.util.List;

/**
 * Base class of all service clients: resolves the active profiles on construction and checks operations
 * against them.
 */
public abstract class AbstractAasClient {

    private final AasClientConfig config;
    private final DescriptionClient descriptionClient;
    private final ActiveProfiles activeProfiles;

    protected AbstractAasClient(AasClientConfig config, List<? extends ServiceProfile> profileCatalog) {
        this.config = config;
        this.descriptionClient = new DescriptionClient(config);
        this.activeProfiles = ProfileResolver.resolve(
                config.profileSelection(), config.apiVersion(), profileCatalog, descriptionClient::getDescription);
    }

    public AasClientConfig config() {
        return config;
    }

    public String baseUrl() {
        return config.baseUrl();
    }

    public ActiveProfiles activeProfiles() {
        return activeProfiles;
    }

    public ApiVersion apiVersion() {
        return activeProfiles.apiVersion();
    }

    public boolean supports(ServiceOperation operation) {
        return activeProfiles.supports(operation);
    }

    /** GET /description; always allowed, independent of the active profiles. */
    public ServiceDescription getDescription() {
        return descriptionClient.getDescription();
    }

    /** Throws {@code OperationNotSupportedByProfileException} if the operation is not available. */
    protected void require(ServiceOperation operation) {
        activeProfiles.require(operation);
    }
}
```

`AbstractAasClientBuilder.java`:

```java
package org.eclipse.slm.aas.clients.core.client;

import org.eclipse.slm.aas.clients.core.auth.AuthRequestInterceptor;
import org.eclipse.slm.aas.clients.core.http.AasClientConfig;
import org.eclipse.slm.aas.clients.core.profile.DetectionFallback;
import org.eclipse.slm.aas.clients.core.profile.ProfileSelection;
import org.eclipse.slm.aas.clients.core.profile.ServiceProfile;
import org.eclipse.slm.aas.clients.core.version.ApiVersion;

import java.time.Duration;
import java.util.List;

/**
 * Common builder of all clients.
 *
 * @param <P> the profile enum of the service
 * @param <B> the concrete builder type
 * @param <C> the client type
 */
public abstract class AbstractAasClientBuilder<P extends ServiceProfile, B extends AbstractAasClientBuilder<P, B, C>, C> {

    private final String baseUrl;
    private AuthRequestInterceptor auth;
    private boolean disableSslCertificateValidation;
    private Duration connectTimeout;
    private Duration readTimeout;
    private ApiVersion apiVersion;
    private ProfileSelection profileSelection = ProfileSelection.none();

    protected AbstractAasClientBuilder(String baseUrl) {
        this.baseUrl = baseUrl;
    }

    protected abstract B self();

    public abstract C build();

    public B auth(AuthRequestInterceptor auth) {
        this.auth = auth;
        return self();
    }

    /** Accept every TLS certificate. Only for development setups. */
    public B disableSslCertificateValidation() {
        this.disableSslCertificateValidation = true;
        return self();
    }

    public B connectTimeout(Duration connectTimeout) {
        this.connectTimeout = connectTimeout;
        return self();
    }

    public B readTimeout(Duration readTimeout) {
        this.readTimeout = readTimeout;
        return self();
    }

    /** Fix the API version instead of deriving it from the profiles. */
    public B apiVersion(ApiVersion apiVersion) {
        this.apiVersion = apiVersion;
        return self();
    }

    /** Restrict the client to these profiles. */
    @SafeVarargs
    public final B profile(P... profiles) {
        this.profileSelection = ProfileSelection.explicit(List.of(profiles));
        return self();
    }

    /** Read the profiles from GET /description on build; fall back to "allow all" with a warning. */
    public B detectProfile() {
        return detectProfile(DetectionFallback.ALLOW_ALL_WITH_WARNING);
    }

    public B detectProfile(DetectionFallback fallback) {
        this.profileSelection = ProfileSelection.detect(fallback);
        return self();
    }

    /** No profile restriction (default). */
    public B allowAllOperations() {
        this.profileSelection = ProfileSelection.none();
        return self();
    }

    protected AasClientConfig config() {
        return new AasClientConfig(baseUrl, auth, disableSslCertificateValidation,
                connectTimeout, readTimeout, apiVersion, profileSelection);
    }
}
```

- [ ] **Step 4: Run the test to verify it passes**

Run: `mvn -q -pl aas.clients.core test -Dtest=AbstractAasClientTest -Dgpg.skip=true`
Expected: BUILD SUCCESS, 4 tests passed.

- [ ] **Step 5: Commit**

```bash
git add aas.clients.core/src
git commit -m "feat(clients-core): Add client and builder base classes"
```

---

### Task 14: `ServiceUrlResolver` (Spring Cloud discovery)

**Files:**
- Create: `aas.clients.core/src/main/java/org/eclipse/slm/aas/clients/core/spring/ServiceUrlResolver.java`
- Test: `aas.clients.core/src/test/java/org/eclipse/slm/aas/clients/core/spring/ServiceUrlResolverTest.java`

- [ ] **Step 1: Write the failing test**

```java
package org.eclipse.slm.aas.clients.core.spring;

import org.junit.jupiter.api.Test;
import org.springframework.cloud.client.DefaultServiceInstance;
import org.springframework.cloud.client.ServiceInstance;
import org.springframework.cloud.client.discovery.DiscoveryClient;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class ServiceUrlResolverTest {

    @Test
    void prefersDiscoveredInstanceIncludingPathMetadata() {
        var discovery = mock(DiscoveryClient.class);
        when(discovery.getInstances("submodel-registry")).thenReturn(List.<ServiceInstance>of(
                new DefaultServiceInstance("i1", "submodel-registry", "reg-host", 8083, false, Map.of("path", "/api/v3.0"))));

        assertThat(ServiceUrlResolver.resolve("http://configured", discovery, "submodel-registry"))
                .isEqualTo("http://reg-host:8083/api/v3.0");
    }

    @Test
    void fallsBackToConfiguredUrl() {
        var discovery = mock(DiscoveryClient.class);
        when(discovery.getInstances("submodel-registry")).thenReturn(List.of());

        assertThat(ServiceUrlResolver.resolve("http://configured", discovery, "submodel-registry"))
                .isEqualTo("http://configured");
        assertThat(ServiceUrlResolver.resolve("http://configured", null, "submodel-registry"))
                .isEqualTo("http://configured");
    }

    @Test
    void failsWithoutAnyUrl() {
        assertThatThrownBy(() -> ServiceUrlResolver.resolve("", null, "submodel-registry"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("submodel-registry");
    }
}
```

- [ ] **Step 2: Run the test to verify it fails**

Run: `mvn -q -pl aas.clients.core test -Dtest=ServiceUrlResolverTest -Dgpg.skip=true`
Expected: compilation failure.

- [ ] **Step 3: Implement**

```java
package org.eclipse.slm.aas.clients.core.spring;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.cloud.client.discovery.DiscoveryClient;

/**
 * Resolves the base URL of a service: first via Spring Cloud {@link DiscoveryClient} (optional metadata
 * {@code path} is appended), then from the configured URL.
 */
public final class ServiceUrlResolver {

    private static final Logger LOG = LoggerFactory.getLogger(ServiceUrlResolver.class);

    private ServiceUrlResolver() {
    }

    public static String resolve(String configuredUrl, DiscoveryClient discoveryClient, String serviceId) {
        if (discoveryClient != null) {
            var instances = discoveryClient.getInstances(serviceId);
            if (!instances.isEmpty()) {
                var instance = instances.get(0);
                var path = instance.getMetadata() == null ? "" : instance.getMetadata().getOrDefault("path", "");
                var url = instance.getUri().toString() + path;
                LOG.debug("Using URL '{}' of service '{}' from discovery client", url, serviceId);
                return url;
            }
            LOG.debug("No instance of service '{}' found via discovery client", serviceId);
        }
        if (configuredUrl == null || configuredUrl.isBlank()) {
            throw new IllegalStateException("No URL configured for service '" + serviceId
                    + "' and no instance found via discovery client");
        }
        return configuredUrl;
    }
}
```

- [ ] **Step 4: Run all core tests**

Run: `mvn -q -pl aas.clients.core test -Dgpg.skip=true`
Expected: BUILD SUCCESS. All 71 core tests pass.

- [ ] **Step 5: Commit**

```bash
git add aas.clients.core/src
git commit -m "feat(clients-core): Add service URL resolution via discovery client"
```

---

### Task 15: Submodel Registry operation and profile catalog

**Files:**
- Create: `aas.clients.submodel-registry/src/main/java/org/eclipse/slm/aas/clients/submodelregistry/SubmodelRegistryOperation.java`
- Create: `aas.clients.submodel-registry/src/main/java/org/eclipse/slm/aas/clients/submodelregistry/SubmodelRegistryProfile.java`
- Test: `aas.clients.submodel-registry/src/test/java/org/eclipse/slm/aas/clients/submodelregistry/SubmodelRegistryProfileTest.java`

- [ ] **Step 1: Write the failing test**

```java
package org.eclipse.slm.aas.clients.submodelregistry;

import org.eclipse.slm.aas.clients.core.profile.ProfileUri;
import org.eclipse.slm.aas.clients.core.version.ApiVersion;
import org.junit.jupiter.api.Test;

import java.util.Arrays;

import static org.assertj.core.api.Assertions.assertThat;
import static org.eclipse.slm.aas.clients.submodelregistry.SubmodelRegistryOperation.*;

class SubmodelRegistryProfileTest {

    @Test
    void catalogCoversAllVersions() {
        assertThat(Arrays.stream(SubmodelRegistryProfile.values()).map(SubmodelRegistryProfile::uri)).containsExactly(
                "https://admin-shell.io/aas/API/3/0/SubmodelRegistryServiceSpecification/SSP-001",
                "https://admin-shell.io/aas/API/3/0/SubmodelRegistryServiceSpecification/SSP-002",
                "https://admin-shell.io/aas/API/3/1/SubmodelRegistryServiceSpecification/SSP-001",
                "https://admin-shell.io/aas/API/3/1/SubmodelRegistryServiceSpecification/SSP-002",
                "https://admin-shell.io/aas/API/3/1/SubmodelRegistryServiceSpecification/SSP-003",
                "https://admin-shell.io/aas/API/3/1/SubmodelRegistryServiceSpecification/SSP-004",
                "https://admin-shell.io/aas/API/3/2/SubmodelRegistryServiceSpecification/SSP-001",
                "https://admin-shell.io/aas/API/3/2/SubmodelRegistryServiceSpecification/SSP-002",
                "https://admin-shell.io/aas/API/3/2/SubmodelRegistryServiceSpecification/SSP-003",
                "https://admin-shell.io/aas/API/3/2/SubmodelRegistryServiceSpecification/SSP-004");
    }

    @Test
    void fullProfileContainsCrud() {
        assertThat(SubmodelRegistryProfile.SSP_001_V3_0.operations()).containsExactlyInAnyOrder(
                GET_ALL_SUBMODEL_DESCRIPTORS, POST_SUBMODEL_DESCRIPTOR, GET_SUBMODEL_DESCRIPTOR_BY_ID,
                PUT_SUBMODEL_DESCRIPTOR_BY_ID, DELETE_SUBMODEL_DESCRIPTOR_BY_ID);
    }

    @Test
    void readProfileIsReadOnly() {
        assertThat(SubmodelRegistryProfile.SSP_002_V3_1.operations())
                .containsExactlyInAnyOrder(GET_ALL_SUBMODEL_DESCRIPTORS, GET_SUBMODEL_DESCRIPTOR_BY_ID);
    }

    @Test
    void bulkAndQueryProfiles() {
        assertThat(SubmodelRegistryProfile.SSP_003_V3_2.operations()).containsExactlyInAnyOrder(
                POST_BULK_SUBMODEL_DESCRIPTORS, PUT_BULK_SUBMODEL_DESCRIPTORS, DELETE_BULK_SUBMODEL_DESCRIPTORS,
                GET_BULK_ASYNC_STATUS, GET_BULK_ASYNC_RESULT);
        assertThat(SubmodelRegistryProfile.SSP_004_V3_1.operations()).containsExactly(QUERY_SUBMODEL_DESCRIPTORS);
    }

    @Test
    void bulkAndQueryNeedV31() {
        assertThat(QUERY_SUBMODEL_DESCRIPTORS.since()).isEqualTo(ApiVersion.V3_1);
        assertThat(POST_BULK_SUBMODEL_DESCRIPTORS.since()).isEqualTo(ApiVersion.V3_1);
        assertThat(GET_ALL_SUBMODEL_DESCRIPTORS.since()).isEqualTo(ApiVersion.V3_0);
    }

    @Test
    void matchesParsedUri() {
        var uri = ProfileUri.parse("https://admin-shell.io/aas/API/3/0/SubmodelRegistryServiceSpecification/SSP-001")
                .orElseThrow();
        assertThat(Arrays.stream(SubmodelRegistryProfile.values()).filter(p -> p.matches(uri)))
                .containsExactly(SubmodelRegistryProfile.SSP_001_V3_0);
    }
}
```

- [ ] **Step 2: Run the test to verify it fails**

Run: `mvn -q -pl aas.clients.submodel-registry -am test -Dtest=SubmodelRegistryProfileTest -Dsurefire.failIfNoSpecifiedTests=false -Dgpg.skip=true`
Expected: compilation failure.

- [ ] **Step 3: Implement**

`SubmodelRegistryOperation.java`:

```java
package org.eclipse.slm.aas.clients.submodelregistry;

import org.eclipse.slm.aas.clients.core.profile.ServiceOperation;
import org.eclipse.slm.aas.clients.core.version.ApiVersion;

import java.util.Collections;
import java.util.EnumSet;
import java.util.Set;

/** All operations of the Submodel Registry Service Specification. */
public enum SubmodelRegistryOperation implements ServiceOperation {

    GET_ALL_SUBMODEL_DESCRIPTORS(ApiVersion.V3_0),
    POST_SUBMODEL_DESCRIPTOR(ApiVersion.V3_0),
    GET_SUBMODEL_DESCRIPTOR_BY_ID(ApiVersion.V3_0),
    PUT_SUBMODEL_DESCRIPTOR_BY_ID(ApiVersion.V3_0),
    DELETE_SUBMODEL_DESCRIPTOR_BY_ID(ApiVersion.V3_0),
    POST_BULK_SUBMODEL_DESCRIPTORS(ApiVersion.V3_1),
    PUT_BULK_SUBMODEL_DESCRIPTORS(ApiVersion.V3_1),
    DELETE_BULK_SUBMODEL_DESCRIPTORS(ApiVersion.V3_1),
    GET_BULK_ASYNC_STATUS(ApiVersion.V3_1),
    GET_BULK_ASYNC_RESULT(ApiVersion.V3_1),
    QUERY_SUBMODEL_DESCRIPTORS(ApiVersion.V3_1);

    static final Set<SubmodelRegistryOperation> FULL = Collections.unmodifiableSet(EnumSet.of(
            GET_ALL_SUBMODEL_DESCRIPTORS, POST_SUBMODEL_DESCRIPTOR, GET_SUBMODEL_DESCRIPTOR_BY_ID,
            PUT_SUBMODEL_DESCRIPTOR_BY_ID, DELETE_SUBMODEL_DESCRIPTOR_BY_ID));

    static final Set<SubmodelRegistryOperation> READ = Collections.unmodifiableSet(EnumSet.of(
            GET_ALL_SUBMODEL_DESCRIPTORS, GET_SUBMODEL_DESCRIPTOR_BY_ID));

    static final Set<SubmodelRegistryOperation> BULK = Collections.unmodifiableSet(EnumSet.of(
            POST_BULK_SUBMODEL_DESCRIPTORS, PUT_BULK_SUBMODEL_DESCRIPTORS, DELETE_BULK_SUBMODEL_DESCRIPTORS,
            GET_BULK_ASYNC_STATUS, GET_BULK_ASYNC_RESULT));

    static final Set<SubmodelRegistryOperation> QUERY = Collections.unmodifiableSet(EnumSet.of(
            QUERY_SUBMODEL_DESCRIPTORS));

    private final ApiVersion since;

    SubmodelRegistryOperation(ApiVersion since) {
        this.since = since;
    }

    @Override
    public ApiVersion since() {
        return since;
    }
}
```

`SubmodelRegistryProfile.java`:

```java
package org.eclipse.slm.aas.clients.submodelregistry;

import org.eclipse.slm.aas.clients.core.profile.ServiceProfile;
import org.eclipse.slm.aas.clients.core.version.ApiVersion;

import java.util.Set;

/**
 * Profiles of the Submodel Registry Service Specification
 * (SwaggerHub {@code Plattform_i40/SubmodelRegistryServiceSpecification}).
 */
public enum SubmodelRegistryProfile implements ServiceProfile {

    /** Full profile, V3.0. */
    SSP_001_V3_0(ApiVersion.V3_0, "SSP-001", SubmodelRegistryOperation.FULL),
    /** Read profile, V3.0. */
    SSP_002_V3_0(ApiVersion.V3_0, "SSP-002", SubmodelRegistryOperation.READ),
    SSP_001_V3_1(ApiVersion.V3_1, "SSP-001", SubmodelRegistryOperation.FULL),
    SSP_002_V3_1(ApiVersion.V3_1, "SSP-002", SubmodelRegistryOperation.READ),
    /** Bulk profile, V3.1. */
    SSP_003_V3_1(ApiVersion.V3_1, "SSP-003", SubmodelRegistryOperation.BULK),
    /** Query profile, V3.1. */
    SSP_004_V3_1(ApiVersion.V3_1, "SSP-004", SubmodelRegistryOperation.QUERY),
    SSP_001_V3_2(ApiVersion.V3_2, "SSP-001", SubmodelRegistryOperation.FULL),
    SSP_002_V3_2(ApiVersion.V3_2, "SSP-002", SubmodelRegistryOperation.READ),
    SSP_003_V3_2(ApiVersion.V3_2, "SSP-003", SubmodelRegistryOperation.BULK),
    SSP_004_V3_2(ApiVersion.V3_2, "SSP-004", SubmodelRegistryOperation.QUERY);

    public static final String SPECIFICATION_NAME = "SubmodelRegistryServiceSpecification";

    private final ApiVersion version;
    private final String profileId;
    private final Set<SubmodelRegistryOperation> operations;

    SubmodelRegistryProfile(ApiVersion version, String profileId, Set<SubmodelRegistryOperation> operations) {
        this.version = version;
        this.profileId = profileId;
        this.operations = operations;
    }

    @Override
    public ApiVersion version() {
        return version;
    }

    @Override
    public String specificationName() {
        return SPECIFICATION_NAME;
    }

    @Override
    public String profileId() {
        return profileId;
    }

    @Override
    public Set<SubmodelRegistryOperation> operations() {
        return operations;
    }
}
```

- [ ] **Step 4: Run the test to verify it passes**

Run: `mvn -q -pl aas.clients.submodel-registry -am test -Dtest=SubmodelRegistryProfileTest -Dsurefire.failIfNoSpecifiedTests=false -Dgpg.skip=true`
Expected: BUILD SUCCESS, 6 tests passed.

- [ ] **Step 5: Commit**

```bash
git add aas.clients.submodel-registry/src
git commit -m "feat(submodel-registry-client): Add operation and profile catalog for V3.0-V3.2"
```

---

### Task 16: `SubmodelRegistryClient` CRUD and paging

**Files:**
- Create: `aas.clients.submodel-registry/src/main/java/org/eclipse/slm/aas/clients/submodelregistry/SubmodelRegistryApi.java`
- Create: `aas.clients.submodel-registry/src/main/java/org/eclipse/slm/aas/clients/submodelregistry/SubmodelRegistryBulkApi.java`
- Create: `aas.clients.submodel-registry/src/main/java/org/eclipse/slm/aas/clients/submodelregistry/SubmodelDescriptorNotFoundException.java`
- Create: `aas.clients.submodel-registry/src/main/java/org/eclipse/slm/aas/clients/submodelregistry/SubmodelRegistryClient.java`
- Test: `aas.clients.submodel-registry/src/test/java/org/eclipse/slm/aas/clients/submodelregistry/Descriptors.java`
- Test: `aas.clients.submodel-registry/src/test/java/org/eclipse/slm/aas/clients/submodelregistry/SubmodelRegistryClientRequestTest.java`

The client is written in full in this task, including query and bulk; Task 18 adds their tests. The bulk API is a separate Feign target because it must not follow redirects.

- [ ] **Step 1: Write the test helper and the failing contract tests**

`Descriptors.java` (test sources):

```java
package org.eclipse.slm.aas.clients.submodelregistry;

import org.eclipse.digitaltwin.aas4j.v3.model.SubmodelDescriptor;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultEndpoint;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultProtocolInformation;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultSubmodelDescriptor;

final class Descriptors {

    private Descriptors() {
    }

    static SubmodelDescriptor descriptor(String id, String idShort) {
        return new DefaultSubmodelDescriptor.Builder()
                .id(id)
                .idShort(idShort)
                .endpoints(new DefaultEndpoint.Builder()
                        ._interface("SUBMODEL-3.0")
                        .protocolInformation(new DefaultProtocolInformation.Builder()
                                .endpointProtocol("http")
                                .href("http://localhost/submodels/" + idShort)
                                .build())
                        .build())
                .build();
    }

    static String json(String id, String idShort) {
        return """
                {"id":"%s","idShort":"%s","endpoints":[{"interface":"SUBMODEL-3.0",
                "protocolInformation":{"href":"http://localhost/submodels/%s"}}]}""".formatted(id, idShort, idShort);
    }
}
```

`SubmodelRegistryClientRequestTest.java`:

```java
package org.eclipse.slm.aas.clients.submodelregistry;

import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import org.eclipse.digitaltwin.aas4j.v3.model.SubmodelDescriptor;
import org.eclipse.slm.aas.clients.core.auth.BearerTokenAuthRequestInterceptor;
import org.eclipse.slm.aas.clients.core.error.BadRequestException;
import org.eclipse.slm.aas.clients.core.error.ConflictException;
import org.eclipse.slm.aas.clients.core.error.ServerErrorException;
import org.eclipse.slm.aas.clients.core.error.UnauthorizedException;
import org.eclipse.slm.aas.clients.core.paging.PageRequest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import static com.github.tomakehurst.wiremock.client.WireMock.*;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.eclipse.slm.aas.clients.submodelregistry.Descriptors.descriptor;
import static org.eclipse.slm.aas.clients.submodelregistry.Descriptors.json;

class SubmodelRegistryClientRequestTest {

    @RegisterExtension
    static WireMockExtension wm = WireMockExtension.newInstance().options(wireMockConfig().dynamicPort()).build();

    // Base64URL("urn:x:1") without padding
    private static final String ENCODED_ID = "dXJuOng6MQ";

    private SubmodelRegistryClient client;

    @BeforeEach
    void setUp() {
        client = SubmodelRegistryClient.builder(wm.baseUrl())
                .auth(new BearerTokenAuthRequestInterceptor("t0k"))
                .build();
    }

    @Test
    void getByIdEncodesIdentifierAndSendsAuth() {
        wm.stubFor(get("/submodel-descriptors/" + ENCODED_ID).willReturn(okJson(json("urn:x:1", "s1"))));

        var descriptor = client.getSubmodelDescriptor("urn:x:1");

        assertThat(descriptor.getId()).isEqualTo("urn:x:1");
        wm.verify(getRequestedFor(urlEqualTo("/submodel-descriptors/" + ENCODED_ID))
                .withHeader("Authorization", equalTo("Bearer t0k")));
    }

    @Test
    void getByIdTranslatesNotFound() {
        wm.stubFor(get("/submodel-descriptors/" + ENCODED_ID).willReturn(aResponse().withStatus(404)
                .withHeader("Content-Type", "application/json")
                .withBody("{\"messages\":[{\"code\":\"404\",\"text\":\"Submodel 'urn:x:1' not found.\"}]}")));

        assertThatThrownBy(() -> client.getSubmodelDescriptor("urn:x:1"))
                .isInstanceOfSatisfying(SubmodelDescriptorNotFoundException.class, e -> {
                    assertThat(e.getSubmodelId()).isEqualTo("urn:x:1");
                    assertThat(e.getStatus()).isEqualTo(404);
                    assertThat(e.getMessages()).extracting("text").containsExactly("Submodel 'urn:x:1' not found.");
                });
        assertThat(client.findSubmodelDescriptor("urn:x:1")).isEmpty();
    }

    @Test
    void findReturnsDescriptor() {
        wm.stubFor(get("/submodel-descriptors/" + ENCODED_ID).willReturn(okJson(json("urn:x:1", "s1"))));

        assertThat(client.findSubmodelDescriptor("urn:x:1")).map(SubmodelDescriptor::getIdShort).contains("s1");
    }

    @Test
    void getAllOmitsUnsetPagingParameters() {
        wm.stubFor(get(urlPathEqualTo("/submodel-descriptors"))
                .willReturn(okJson("{\"paging_metadata\":{},\"result\":[" + json("urn:x:1", "s1") + "]}")));

        var page = client.getAllSubmodelDescriptors(PageRequest.unpaged());

        assertThat(page.items()).extracting(SubmodelDescriptor::getId).containsExactly("urn:x:1");
        assertThat(page.nextCursor()).isEmpty();
        wm.verify(getRequestedFor(urlEqualTo("/submodel-descriptors")));
    }

    @Test
    void getAllSendsLimitAndCursor() {
        wm.stubFor(get(urlPathEqualTo("/submodel-descriptors"))
                .willReturn(okJson("{\"paging_metadata\":{\"cursor\":\"next==\"},\"result\":[]}")));

        var page = client.getAllSubmodelDescriptors(new PageRequest(2, "abc=="));

        assertThat(page.nextCursor()).contains("next==");
        wm.verify(getRequestedFor(urlPathEqualTo("/submodel-descriptors"))
                .withQueryParam("limit", equalTo("2"))
                .withQueryParam("cursor", equalTo("abc==")));
    }

    @Test
    void streamAllFollowsCursor() {
        wm.stubFor(get(urlPathEqualTo("/submodel-descriptors")).withQueryParam("cursor", absent())
                .willReturn(okJson("{\"paging_metadata\":{\"cursor\":\"c1\"},\"result\":[" + json("urn:x:1", "s1") + "]}")));
        wm.stubFor(get(urlPathEqualTo("/submodel-descriptors")).withQueryParam("cursor", equalTo("c1"))
                .willReturn(okJson("{\"paging_metadata\":{},\"result\":[" + json("urn:x:2", "s2") + "]}")));

        assertThat(client.streamAllSubmodelDescriptors(1).map(SubmodelDescriptor::getId))
                .containsExactly("urn:x:1", "urn:x:2");
        wm.verify(getRequestedFor(urlPathEqualTo("/submodel-descriptors")).withQueryParam("limit", equalTo("1"))
                .withQueryParam("cursor", equalTo("c1")));
    }

    @Test
    void postSendsDescriptorJson() {
        wm.stubFor(post("/submodel-descriptors").willReturn(aResponse().withStatus(201)
                .withHeader("Content-Type", "application/json").withBody(json("urn:x:1", "s1"))));

        var created = client.postSubmodelDescriptor(descriptor("urn:x:1", "s1"));

        assertThat(created.getId()).isEqualTo("urn:x:1");
        wm.verify(postRequestedFor(urlEqualTo("/submodel-descriptors"))
                .withHeader("Content-Type", containing("application/json"))
                .withRequestBody(matchingJsonPath("$.id", equalTo("urn:x:1")))
                .withRequestBody(matchingJsonPath("$.endpoints[0].protocolInformation.href",
                        equalTo("http://localhost/submodels/s1"))));
    }

    @Test
    void postConflictIsThrown() {
        wm.stubFor(post("/submodel-descriptors").willReturn(aResponse().withStatus(409)));

        assertThatThrownBy(() -> client.postSubmodelDescriptor(descriptor("urn:x:1", "s1")))
                .isInstanceOf(ConflictException.class);
    }

    @Test
    void putUsesEncodedIdOfDescriptor() {
        wm.stubFor(put("/submodel-descriptors/" + ENCODED_ID).willReturn(noContent()));

        client.putSubmodelDescriptor(descriptor("urn:x:1", "updated"));

        wm.verify(putRequestedFor(urlEqualTo("/submodel-descriptors/" + ENCODED_ID))
                .withRequestBody(matchingJsonPath("$.idShort", equalTo("updated"))));
    }

    @Test
    void putAcceptsCreatedWithBody() {
        wm.stubFor(put("/submodel-descriptors/" + ENCODED_ID).willReturn(aResponse().withStatus(201)
                .withHeader("Content-Type", "application/json").withBody(json("urn:x:1", "s1"))));

        client.putSubmodelDescriptor(descriptor("urn:x:1", "s1"));

        wm.verify(putRequestedFor(urlEqualTo("/submodel-descriptors/" + ENCODED_ID)));
    }

    @Test
    void upsertPostsThenPutsOnConflict() {
        wm.stubFor(post("/submodel-descriptors").willReturn(aResponse().withStatus(409)));
        wm.stubFor(put("/submodel-descriptors/" + ENCODED_ID).willReturn(noContent()));

        var result = client.upsertSubmodelDescriptor(descriptor("urn:x:1", "s1"));

        assertThat(result.getId()).isEqualTo("urn:x:1");
        wm.verify(postRequestedFor(urlEqualTo("/submodel-descriptors")));
        wm.verify(putRequestedFor(urlEqualTo("/submodel-descriptors/" + ENCODED_ID)));
    }

    @Test
    void deleteUsesEncodedIdAndTranslatesNotFound() {
        wm.stubFor(delete("/submodel-descriptors/" + ENCODED_ID).willReturn(noContent()));
        client.deleteSubmodelDescriptor("urn:x:1");
        wm.verify(deleteRequestedFor(urlEqualTo("/submodel-descriptors/" + ENCODED_ID)));

        wm.stubFor(delete("/submodel-descriptors/" + ENCODED_ID).willReturn(notFound()));
        assertThatThrownBy(() -> client.deleteSubmodelDescriptor("urn:x:1"))
                .isInstanceOf(SubmodelDescriptorNotFoundException.class);
    }

    @Test
    void otherErrorsKeepTheirType() {
        wm.stubFor(get(urlPathEqualTo("/submodel-descriptors")).willReturn(aResponse().withStatus(400)));
        assertThatThrownBy(() -> client.getAllSubmodelDescriptors(PageRequest.unpaged()))
                .isInstanceOf(BadRequestException.class);

        wm.stubFor(get(urlPathEqualTo("/submodel-descriptors")).willReturn(aResponse().withStatus(401)));
        assertThatThrownBy(() -> client.getAllSubmodelDescriptors(PageRequest.unpaged()))
                .isInstanceOf(UnauthorizedException.class);

        wm.stubFor(get(urlPathEqualTo("/submodel-descriptors")).willReturn(serverError()));
        assertThatThrownBy(() -> client.getAllSubmodelDescriptors(PageRequest.unpaged()))
                .isInstanceOf(ServerErrorException.class);
    }

    @Test
    void baseUrlWithPathPrefixIsKept() {
        wm.stubFor(get("/api/v3.0/submodel-descriptors/" + ENCODED_ID).willReturn(okJson(json("urn:x:1", "s1"))));

        var prefixed = SubmodelRegistryClient.builder(wm.baseUrl() + "/api/v3.0/").build();

        assertThat(prefixed.getSubmodelDescriptor("urn:x:1").getId()).isEqualTo("urn:x:1");
    }
}
```

- [ ] **Step 2: Run the test to verify it fails**

Run: `mvn -q -pl aas.clients.submodel-registry -am test -Dtest=SubmodelRegistryClientRequestTest -Dsurefire.failIfNoSpecifiedTests=false -Dgpg.skip=true`
Expected: compilation failure.

- [ ] **Step 3: Implement the Feign interfaces**

`SubmodelRegistryApi.java`:

```java
package org.eclipse.slm.aas.clients.submodelregistry;

import feign.Headers;
import feign.Param;
import feign.RequestLine;
import org.eclipse.digitaltwin.aas4j.v3.model.SubmodelDescriptor;
import org.eclipse.slm.aas.clients.core.paging.PagedResultDto;
import org.eclipse.slm.aas.clients.core.query.AasQuery;
import org.eclipse.slm.aas.clients.core.query.QueryResultDto;

/** Raw HTTP binding; identifiers are already Base64URL-encoded. Use {@link SubmodelRegistryClient}. */
interface SubmodelRegistryApi {

    @RequestLine("GET /submodel-descriptors?limit={limit}&cursor={cursor}")
    PagedResultDto<SubmodelDescriptor> getAllSubmodelDescriptors(@Param("limit") Integer limit,
                                                                @Param("cursor") String cursor);

    @RequestLine("POST /submodel-descriptors")
    @Headers("Content-Type: application/json")
    SubmodelDescriptor postSubmodelDescriptor(SubmodelDescriptor descriptor);

    @RequestLine("GET /submodel-descriptors/{submodelIdentifier}")
    SubmodelDescriptor getSubmodelDescriptorById(@Param("submodelIdentifier") String submodelIdentifier);

    @RequestLine("PUT /submodel-descriptors/{submodelIdentifier}")
    @Headers("Content-Type: application/json")
    void putSubmodelDescriptorById(@Param("submodelIdentifier") String submodelIdentifier,
                                   SubmodelDescriptor descriptor);

    @RequestLine("DELETE /submodel-descriptors/{submodelIdentifier}")
    void deleteSubmodelDescriptorById(@Param("submodelIdentifier") String submodelIdentifier);

    @RequestLine("POST /query/submodel-descriptors?limit={limit}&cursor={cursor}")
    @Headers("Content-Type: application/json")
    QueryResultDto querySubmodelDescriptors(@Param("limit") Integer limit,
                                            @Param("cursor") String cursor,
                                            AasQuery query);
}
```

`SubmodelRegistryBulkApi.java`:

```java
package org.eclipse.slm.aas.clients.submodelregistry;

import feign.Headers;
import feign.Param;
import feign.RequestLine;
import feign.Response;
import org.eclipse.digitaltwin.aas4j.v3.model.SubmodelDescriptor;

import java.util.List;

/** Bulk endpoints; raw responses because status codes and Location headers carry the protocol. */
interface SubmodelRegistryBulkApi {

    @RequestLine("POST /bulk/submodel-descriptors")
    @Headers("Content-Type: application/json")
    Response postBulkSubmodelDescriptors(List<SubmodelDescriptor> descriptors);

    @RequestLine("PUT /bulk/submodel-descriptors")
    @Headers("Content-Type: application/json")
    Response putBulkSubmodelDescriptors(List<SubmodelDescriptor> descriptors);

    @RequestLine("DELETE /bulk/submodel-descriptors")
    @Headers("Content-Type: application/json")
    Response deleteBulkSubmodelDescriptors(List<String> submodelIdentifiers);

    @RequestLine("GET /bulk/status/{handleId}")
    Response getBulkAsyncStatus(@Param("handleId") String handleId);

    @RequestLine("GET /bulk/result/{handleId}")
    Response getBulkAsyncResult(@Param("handleId") String handleId);
}
```

- [ ] **Step 4: Implement the exception and the client**

`SubmodelDescriptorNotFoundException.java`:

```java
package org.eclipse.slm.aas.clients.submodelregistry;

import org.eclipse.slm.aas.clients.core.error.NotFoundException;

public class SubmodelDescriptorNotFoundException extends NotFoundException {

    private final String submodelId;

    public SubmodelDescriptorNotFoundException(String submodelId, NotFoundException source) {
        super("Submodel descriptor '" + submodelId + "' not found", source);
        this.submodelId = submodelId;
    }

    public String getSubmodelId() {
        return submodelId;
    }
}
```

`SubmodelRegistryClient.java`:

```java
package org.eclipse.slm.aas.clients.submodelregistry;

import org.eclipse.digitaltwin.aas4j.v3.model.SubmodelDescriptor;
import org.eclipse.slm.aas.clients.core.async.BulkHandle;
import org.eclipse.slm.aas.clients.core.async.BulkResponses;
import org.eclipse.slm.aas.clients.core.async.BulkResult;
import org.eclipse.slm.aas.clients.core.async.BulkStatus;
import org.eclipse.slm.aas.clients.core.client.AbstractAasClient;
import org.eclipse.slm.aas.clients.core.client.AbstractAasClientBuilder;
import org.eclipse.slm.aas.clients.core.error.ConflictException;
import org.eclipse.slm.aas.clients.core.error.NotFoundException;
import org.eclipse.slm.aas.clients.core.http.AasClientConfig;
import org.eclipse.slm.aas.clients.core.http.AasFeignClientFactory;
import org.eclipse.slm.aas.clients.core.http.IdEncoder;
import org.eclipse.slm.aas.clients.core.paging.Page;
import org.eclipse.slm.aas.clients.core.paging.PageRequest;
import org.eclipse.slm.aas.clients.core.paging.Pages;
import org.eclipse.slm.aas.clients.core.query.AasQuery;
import org.eclipse.slm.aas.clients.core.query.QueryPage;

import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

import static org.eclipse.slm.aas.clients.submodelregistry.SubmodelRegistryOperation.*;

/**
 * Client for the AAS Submodel Registry Service API (V3.0 - V3.2, profiles SSP-001 to SSP-004).
 *
 * <pre>{@code
 * var client = SubmodelRegistryClient.builder("http://localhost:8083")
 *         .detectProfile()
 *         .build();
 * }</pre>
 */
public class SubmodelRegistryClient extends AbstractAasClient {

    private final SubmodelRegistryApi api;
    private final SubmodelRegistryBulkApi bulkApi;

    SubmodelRegistryClient(AasClientConfig config) {
        super(config, List.of(SubmodelRegistryProfile.values()));
        this.api = AasFeignClientFactory.create(SubmodelRegistryApi.class, config);
        this.bulkApi = AasFeignClientFactory.create(SubmodelRegistryBulkApi.class, config, false);
    }

    public static Builder builder(String baseUrl) {
        return new Builder(baseUrl);
    }

    // --- Read ---------------------------------------------------------------------------------

    public Page<SubmodelDescriptor> getAllSubmodelDescriptors(PageRequest pageRequest) {
        require(GET_ALL_SUBMODEL_DESCRIPTORS);
        return api.getAllSubmodelDescriptors(pageRequest.limit(), pageRequest.cursor()).toPage();
    }

    /** Lazily streams all descriptors using the server's default page size. */
    public Stream<SubmodelDescriptor> streamAllSubmodelDescriptors() {
        require(GET_ALL_SUBMODEL_DESCRIPTORS);
        return Pages.streamAll(PageRequest.unpaged(), this::getAllSubmodelDescriptors);
    }

    /** Lazily streams all descriptors, fetching {@code pageSize} per request. */
    public Stream<SubmodelDescriptor> streamAllSubmodelDescriptors(int pageSize) {
        require(GET_ALL_SUBMODEL_DESCRIPTORS);
        return Pages.streamAll(PageRequest.of(pageSize), this::getAllSubmodelDescriptors);
    }

    /** @throws SubmodelDescriptorNotFoundException if the registry has no descriptor with this id */
    public SubmodelDescriptor getSubmodelDescriptor(String submodelId) {
        require(GET_SUBMODEL_DESCRIPTOR_BY_ID);
        try {
            return api.getSubmodelDescriptorById(IdEncoder.encode(submodelId));
        } catch (NotFoundException e) {
            throw new SubmodelDescriptorNotFoundException(submodelId, e);
        }
    }

    /** Like {@link #getSubmodelDescriptor(String)}, but empty on 404. Other errors are thrown. */
    public Optional<SubmodelDescriptor> findSubmodelDescriptor(String submodelId) {
        try {
            return Optional.of(getSubmodelDescriptor(submodelId));
        } catch (SubmodelDescriptorNotFoundException e) {
            return Optional.empty();
        }
    }

    // --- Write --------------------------------------------------------------------------------

    /** @throws ConflictException if a descriptor with this id already exists */
    public SubmodelDescriptor postSubmodelDescriptor(SubmodelDescriptor descriptor) {
        require(POST_SUBMODEL_DESCRIPTOR);
        return api.postSubmodelDescriptor(descriptor);
    }

    /**
     * Replaces the descriptor with the id of {@code descriptor}. V3.1+ servers create it if missing;
     * V3.0 servers answer 404.
     *
     * @throws SubmodelDescriptorNotFoundException on 404
     */
    public void putSubmodelDescriptor(SubmodelDescriptor descriptor) {
        require(PUT_SUBMODEL_DESCRIPTOR_BY_ID);
        try {
            api.putSubmodelDescriptorById(IdEncoder.encode(descriptor.getId()), descriptor);
        } catch (NotFoundException e) {
            throw new SubmodelDescriptorNotFoundException(descriptor.getId(), e);
        }
    }

    /** POST, and PUT if the descriptor already exists (409). Works with V3.0 servers. */
    public SubmodelDescriptor upsertSubmodelDescriptor(SubmodelDescriptor descriptor) {
        require(POST_SUBMODEL_DESCRIPTOR);
        require(PUT_SUBMODEL_DESCRIPTOR_BY_ID);
        try {
            return api.postSubmodelDescriptor(descriptor);
        } catch (ConflictException e) {
            api.putSubmodelDescriptorById(IdEncoder.encode(descriptor.getId()), descriptor);
            return descriptor;
        }
    }

    /** @throws SubmodelDescriptorNotFoundException on 404 */
    public void deleteSubmodelDescriptor(String submodelId) {
        require(DELETE_SUBMODEL_DESCRIPTOR_BY_ID);
        try {
            api.deleteSubmodelDescriptorById(IdEncoder.encode(submodelId));
        } catch (NotFoundException e) {
            throw new SubmodelDescriptorNotFoundException(submodelId, e);
        }
    }

    // --- Query (SSP-004, V3.1+) -----------------------------------------------------------------

    public QueryPage<SubmodelDescriptor> querySubmodelDescriptors(AasQuery query, PageRequest pageRequest) {
        require(QUERY_SUBMODEL_DESCRIPTORS);
        return api.querySubmodelDescriptors(pageRequest.limit(), pageRequest.cursor(), query)
                .toQueryPage(SubmodelDescriptor.class);
    }

    // --- Bulk (SSP-003, V3.1+) ------------------------------------------------------------------

    public BulkHandle postSubmodelDescriptorsBulk(List<SubmodelDescriptor> descriptors) {
        require(POST_BULK_SUBMODEL_DESCRIPTORS);
        return BulkResponses.toHandle("SubmodelRegistry#postBulk",
                bulkApi.postBulkSubmodelDescriptors(descriptors));
    }

    public BulkHandle putSubmodelDescriptorsBulk(List<SubmodelDescriptor> descriptors) {
        require(PUT_BULK_SUBMODEL_DESCRIPTORS);
        return BulkResponses.toHandle("SubmodelRegistry#putBulk",
                bulkApi.putBulkSubmodelDescriptors(descriptors));
    }

    /** @param submodelIds raw (not encoded) identifiers */
    public BulkHandle deleteSubmodelDescriptorsBulk(List<String> submodelIds) {
        require(DELETE_BULK_SUBMODEL_DESCRIPTORS);
        return BulkResponses.toHandle("SubmodelRegistry#deleteBulk",
                bulkApi.deleteBulkSubmodelDescriptors(submodelIds));
    }

    public BulkStatus getBulkStatus(BulkHandle handle) {
        require(GET_BULK_ASYNC_STATUS);
        return BulkResponses.toStatus("SubmodelRegistry#bulkStatus", bulkApi.getBulkAsyncStatus(handle.handleId()));
    }

    public BulkResult getBulkResult(BulkHandle handle) {
        require(GET_BULK_ASYNC_RESULT);
        return BulkResponses.toResult("SubmodelRegistry#bulkResult", bulkApi.getBulkAsyncResult(handle.handleId()));
    }

    /** Polls the status until finished, then returns the result. */
    public BulkResult awaitBulkResult(BulkHandle handle, Duration timeout, Duration pollInterval) {
        return BulkResponses.await(() -> getBulkStatus(handle), () -> getBulkResult(handle), timeout, pollInterval);
    }

    // --- Builder --------------------------------------------------------------------------------

    public static final class Builder
            extends AbstractAasClientBuilder<SubmodelRegistryProfile, Builder, SubmodelRegistryClient> {

        private Builder(String baseUrl) {
            super(baseUrl);
        }

        @Override
        protected Builder self() {
            return this;
        }

        @Override
        public SubmodelRegistryClient build() {
            return new SubmodelRegistryClient(config());
        }
    }
}
```

- [ ] **Step 5: Run the test to verify it passes**

Run: `mvn -q -pl aas.clients.submodel-registry -am test -Dtest=SubmodelRegistryClientRequestTest -Dsurefire.failIfNoSpecifiedTests=false -Dgpg.skip=true`
Expected: BUILD SUCCESS, 14 tests passed.
If `getAllSendsLimitAndCursor` fails because WireMock sees a different `cursor` value, look at the request URL in the WireMock output. Feign must percent-encode `=` (or leave it as is); both decode to `abc==`. A double-encoded value (`%253D`) is a bug in the API declaration, so do not "fix" the test.

- [ ] **Step 6: Commit**

```bash
git add aas.clients.submodel-registry/src
git commit -m "feat(submodel-registry-client): Add Submodel Registry client with CRUD and paging"
```

---

### Task 17: Profile enforcement and detection in the client

**Files:**
- Test: `aas.clients.submodel-registry/src/test/java/org/eclipse/slm/aas/clients/submodelregistry/SubmodelRegistryClientProfileTest.java`

The implementation already exists (Tasks 13 and 16). This task proves the wiring for the concrete client.

- [ ] **Step 1: Write the tests**

```java
package org.eclipse.slm.aas.clients.submodelregistry;

import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import org.eclipse.slm.aas.clients.core.paging.PageRequest;
import org.eclipse.slm.aas.clients.core.profile.OperationNotSupportedByProfileException;
import org.eclipse.slm.aas.clients.core.query.AasQuery;
import org.eclipse.slm.aas.clients.core.version.ApiVersion;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import java.util.List;

import static com.github.tomakehurst.wiremock.client.WireMock.*;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.eclipse.slm.aas.clients.submodelregistry.Descriptors.descriptor;

class SubmodelRegistryClientProfileTest {

    @RegisterExtension
    static WireMockExtension wm = WireMockExtension.newInstance().options(wireMockConfig().dynamicPort()).build();

    private static final AasQuery QUERY = AasQuery.parse("{\"$condition\":{\"$eq\":[{\"$strVal\":\"a\"},{\"$strVal\":\"a\"}]}}");

    @Test
    void readProfileRejectsWritesWithoutSendingRequests() {
        var client = SubmodelRegistryClient.builder(wm.baseUrl())
                .profile(SubmodelRegistryProfile.SSP_002_V3_1)
                .build();

        assertThatThrownBy(() -> client.postSubmodelDescriptor(descriptor("urn:x:1", "s1")))
                .isInstanceOf(OperationNotSupportedByProfileException.class);
        assertThatThrownBy(() -> client.deleteSubmodelDescriptor("urn:x:1"))
                .isInstanceOf(OperationNotSupportedByProfileException.class);
        assertThatThrownBy(() -> client.upsertSubmodelDescriptor(descriptor("urn:x:1", "s1")))
                .isInstanceOf(OperationNotSupportedByProfileException.class);
        assertThat(client.supports(SubmodelRegistryOperation.GET_SUBMODEL_DESCRIPTOR_BY_ID)).isTrue();
        wm.verify(0, anyRequestedFor(anyUrl()));
    }

    @Test
    void v30RejectsQueryAndBulkEvenWithoutProfiles() {
        var client = SubmodelRegistryClient.builder(wm.baseUrl()).apiVersion(ApiVersion.V3_0).build();

        assertThatThrownBy(() -> client.querySubmodelDescriptors(QUERY, PageRequest.unpaged()))
                .isInstanceOf(OperationNotSupportedByProfileException.class)
                .hasMessageContaining("requires V3.1");
        assertThatThrownBy(() -> client.deleteSubmodelDescriptorsBulk(List.of("urn:x:1")))
                .isInstanceOf(OperationNotSupportedByProfileException.class);
        wm.verify(0, anyRequestedFor(anyUrl()));
    }

    @Test
    void detectsBasyxStyleDescription() {
        wm.stubFor(get("/description").willReturn(okJson("""
                {"profiles":["https://admin-shell.io/aas/API/3/0/SubmodelRegistryServiceSpecification/SSP-001",
                "https://basyx.org/aas/API/3/0/BaSyxServiceSpecification/SSP-001"]}""")));

        var client = SubmodelRegistryClient.builder(wm.baseUrl()).detectProfile().build();

        assertThat(client.activeProfiles().profiles()).containsExactly(SubmodelRegistryProfile.SSP_001_V3_0);
        assertThat(client.apiVersion()).isEqualTo(ApiVersion.V3_0);
        assertThat(client.supports(SubmodelRegistryOperation.QUERY_SUBMODEL_DESCRIPTORS)).isFalse();
    }

    @Test
    void detectsCombinedV31Profiles() {
        wm.stubFor(get("/description").willReturn(okJson("""
                {"profiles":["https://admin-shell.io/aas/API/3/1/SubmodelRegistryServiceSpecification/SSP-002",
                "https://admin-shell.io/aas/API/3/1/SubmodelRegistryServiceSpecification/SSP-004"]}""")));

        var client = SubmodelRegistryClient.builder(wm.baseUrl()).detectProfile().build();

        assertThat(client.apiVersion()).isEqualTo(ApiVersion.V3_1);
        assertThat(client.supports(SubmodelRegistryOperation.QUERY_SUBMODEL_DESCRIPTORS)).isTrue();
        assertThat(client.supports(SubmodelRegistryOperation.GET_ALL_SUBMODEL_DESCRIPTORS)).isTrue();
        assertThat(client.supports(SubmodelRegistryOperation.POST_SUBMODEL_DESCRIPTOR)).isFalse();
    }

    @Test
    void missingDescriptionFallsBackToAllowAll() {
        wm.stubFor(get("/description").willReturn(notFound()));

        var client = SubmodelRegistryClient.builder(wm.baseUrl()).detectProfile().build();

        assertThat(client.activeProfiles().isUnrestricted()).isTrue();
        assertThat(client.supports(SubmodelRegistryOperation.POST_SUBMODEL_DESCRIPTOR)).isTrue();
    }
}
```

- [ ] **Step 2: Run the tests**

Run: `mvn -q -pl aas.clients.submodel-registry -am test -Dtest=SubmodelRegistryClientProfileTest -Dsurefire.failIfNoSpecifiedTests=false -Dgpg.skip=true`
Expected: BUILD SUCCESS, 5 tests passed. If a test fails, fix the implementation from Tasks 13 or 16, not the test.

- [ ] **Step 3: Commit**

```bash
git add aas.clients.submodel-registry/src
git commit -m "test(submodel-registry-client): Cover profile enforcement and detection"
```

---

### Task 18: Query and bulk contract tests

**Files:**
- Test: `aas.clients.submodel-registry/src/test/java/org/eclipse/slm/aas/clients/submodelregistry/SubmodelRegistryClientQueryAndBulkTest.java`

- [ ] **Step 1: Write the tests**

```java
package org.eclipse.slm.aas.clients.submodelregistry;

import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import org.eclipse.digitaltwin.aas4j.v3.model.SubmodelDescriptor;
import org.eclipse.slm.aas.clients.core.async.BulkHandle;
import org.eclipse.slm.aas.clients.core.async.BulkStatus;
import org.eclipse.slm.aas.clients.core.async.ExecutionState;
import org.eclipse.slm.aas.clients.core.paging.PageRequest;
import org.eclipse.slm.aas.clients.core.query.AasQuery;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import java.time.Duration;
import java.util.List;

import static com.github.tomakehurst.wiremock.client.WireMock.*;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static com.github.tomakehurst.wiremock.stubbing.Scenario.STARTED;
import static org.assertj.core.api.Assertions.assertThat;
import static org.eclipse.slm.aas.clients.submodelregistry.Descriptors.descriptor;
import static org.eclipse.slm.aas.clients.submodelregistry.Descriptors.json;

class SubmodelRegistryClientQueryAndBulkTest {

    @RegisterExtension
    static WireMockExtension wm = WireMockExtension.newInstance().options(wireMockConfig().dynamicPort()).build();

    private static final String QUERY_JSON =
            "{\"$condition\":{\"$eq\":[{\"$field\":\"$smdesc#idShort\"},{\"$strVal\":\"Nameplate\"}]}}";

    private SubmodelRegistryClient client;

    @BeforeEach
    void setUp() {
        client = SubmodelRegistryClient.builder(wm.baseUrl()).build();
    }

    @Test
    void queryPostsQueryAndPagingAndDecodesBothResultForms() {
        wm.stubFor(post(urlPathEqualTo("/query/submodel-descriptors")).willReturn(okJson("""
                {"paging_metadata":{"cursor":"n1","resultType":"SubmodelDescriptor"},
                 "result":[%s,"urn:x:2"]}""".formatted(json("urn:x:1", "Nameplate")))));

        var page = client.querySubmodelDescriptors(AasQuery.parse(QUERY_JSON), PageRequest.of(10));

        assertThat(page.items()).extracting(SubmodelDescriptor::getId).containsExactly("urn:x:1");
        assertThat(page.identifiers()).containsExactly("urn:x:2");
        assertThat(page.nextCursor()).contains("n1");
        wm.verify(postRequestedFor(urlPathEqualTo("/query/submodel-descriptors"))
                .withQueryParam("limit", equalTo("10"))
                .withQueryParam("cursor", absent())
                .withRequestBody(equalToJson(QUERY_JSON)));
    }

    @Test
    void bulkPostReturnsHandleFromLocation() {
        wm.stubFor(post("/bulk/submodel-descriptors").willReturn(aResponse().withStatus(202)
                .withHeader("Location", wm.baseUrl() + "/bulk/status/aDE")));

        var handle = client.postSubmodelDescriptorsBulk(List.of(descriptor("urn:x:1", "a"), descriptor("urn:x:2", "b")));

        assertThat(handle).isEqualTo(new BulkHandle("aDE"));
        wm.verify(postRequestedFor(urlEqualTo("/bulk/submodel-descriptors"))
                .withRequestBody(matchingJsonPath("$[1].id", equalTo("urn:x:2"))));
    }

    @Test
    void bulkPutAndDeleteSendBodies() {
        wm.stubFor(put("/bulk/submodel-descriptors").willReturn(aResponse().withStatus(202)
                .withHeader("Location", "/bulk/status/aDI")));
        wm.stubFor(delete("/bulk/submodel-descriptors").willReturn(aResponse().withStatus(202)
                .withHeader("Location", "/bulk/status/aDM")));

        assertThat(client.putSubmodelDescriptorsBulk(List.of(descriptor("urn:x:1", "a"))).handleId()).isEqualTo("aDI");
        assertThat(client.deleteSubmodelDescriptorsBulk(List.of("urn:x:1", "urn:x:2")).handleId()).isEqualTo("aDM");

        wm.verify(deleteRequestedFor(urlEqualTo("/bulk/submodel-descriptors"))
                .withRequestBody(equalToJson("[\"urn:x:1\",\"urn:x:2\"]")));
    }

    @Test
    void statusDoesNotFollowRedirect() {
        wm.stubFor(get("/bulk/status/aDE").willReturn(aResponse().withStatus(302)
                .withHeader("Location", "/bulk/result/aDE")));

        assertThat(client.getBulkStatus(new BulkHandle("aDE"))).isInstanceOf(BulkStatus.Finished.class);
        wm.verify(0, getRequestedFor(urlEqualTo("/bulk/result/aDE")));
    }

    @Test
    void statusRunning() {
        wm.stubFor(get("/bulk/status/aDE").willReturn(okJson("{\"executionState\":\"Running\",\"success\":false}")));

        assertThat(client.getBulkStatus(new BulkHandle("aDE"))).isInstanceOfSatisfying(BulkStatus.Running.class,
                r -> assertThat(r.result().executionState()).isEqualTo(ExecutionState.RUNNING));
    }

    @Test
    void awaitPollsStatusThenFetchesFailedResult() {
        wm.stubFor(get("/bulk/status/aDE").inScenario("bulk").whenScenarioStateIs(STARTED)
                .willReturn(okJson("{\"executionState\":\"Running\"}")).willSetStateTo("done"));
        wm.stubFor(get("/bulk/status/aDE").inScenario("bulk").whenScenarioStateIs("done")
                .willReturn(aResponse().withStatus(302).withHeader("Location", "/bulk/result/aDE")));
        wm.stubFor(get("/bulk/result/aDE").willReturn(aResponse().withStatus(400)
                .withHeader("Content-Type", "application/json")
                .withBody("{\"messages\":[{\"messageType\":\"Error\",\"text\":\"urn:x:2 invalid\"}]}")));

        var result = client.awaitBulkResult(new BulkHandle("aDE"), Duration.ofSeconds(5), Duration.ofMillis(10));

        assertThat(result.success()).isFalse();
        assertThat(result.messages()).extracting("text").containsExactly("urn:x:2 invalid");
        wm.verify(2, getRequestedFor(urlEqualTo("/bulk/status/aDE")));
    }

    @Test
    void successfulResult() {
        wm.stubFor(get("/bulk/result/aDE").willReturn(noContent()));

        assertThat(client.getBulkResult(new BulkHandle("aDE")).success()).isTrue();
    }
}
```

- [ ] **Step 2: Run the tests**

Run: `mvn -q -pl aas.clients.submodel-registry -am test -Dtest=SubmodelRegistryClientQueryAndBulkTest -Dsurefire.failIfNoSpecifiedTests=false -Dgpg.skip=true`
Expected: BUILD SUCCESS, 7 tests passed. If a test fails, fix the implementation from Tasks 11, 12 or 16, not the test.

- [ ] **Step 3: Commit**

```bash
git add aas.clients.submodel-registry/src
git commit -m "test(submodel-registry-client): Cover query and bulk endpoints"
```

---

### Task 19: Spring factory

**Files:**
- Create: `aas.clients.submodel-registry/src/main/java/org/eclipse/slm/aas/clients/submodelregistry/SubmodelRegistryClientFactory.java`
- Test: `aas.clients.submodel-registry/src/test/java/org/eclipse/slm/aas/clients/submodelregistry/SubmodelRegistryClientFactoryTest.java`

- [ ] **Step 1: Write the failing test**

```java
package org.eclipse.slm.aas.clients.submodelregistry;

import org.eclipse.slm.aas.clients.core.auth.BearerTokenAuthRequestInterceptor;
import org.junit.jupiter.api.Test;
import org.springframework.cloud.client.DefaultServiceInstance;
import org.springframework.cloud.client.ServiceInstance;
import org.springframework.cloud.client.discovery.DiscoveryClient;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class SubmodelRegistryClientFactoryTest {

    @Test
    void usesConfiguredUrlWithoutDiscovery() {
        var factory = new SubmodelRegistryClientFactory("http://configured:8083", (DiscoveryClient) null);

        var client = factory.getClient();

        assertThat(client.baseUrl()).isEqualTo("http://configured:8083");
        assertThat(client.config().auth()).isNull();
    }

    @Test
    void usesDiscoveredInstanceAndAuth() {
        var discovery = mock(DiscoveryClient.class);
        when(discovery.getInstances(SubmodelRegistryClientFactory.DISCOVERY_SERVICE_ID)).thenReturn(List.<ServiceInstance>of(
                new DefaultServiceInstance("i1", "submodel-registry", "reg", 8083, false, Map.of())));
        var auth = new BearerTokenAuthRequestInterceptor("x");

        var client = new SubmodelRegistryClientFactory("http://configured", discovery).getClient(auth);

        assertThat(client.baseUrl()).isEqualTo("http://reg:8083");
        assertThat(client.config().auth()).isSameAs(auth);
    }

    @Test
    void builderAllowsFurtherConfiguration() {
        var client = new SubmodelRegistryClientFactory("http://configured", (DiscoveryClient) null)
                .clientBuilder()
                .profile(SubmodelRegistryProfile.SSP_002_V3_0)
                .build();

        assertThat(client.activeProfiles().profiles()).containsExactly(SubmodelRegistryProfile.SSP_002_V3_0);
    }
}
```

- [ ] **Step 2: Run the test to verify it fails**

Run: `mvn -q -pl aas.clients.submodel-registry -am test -Dtest=SubmodelRegistryClientFactoryTest -Dsurefire.failIfNoSpecifiedTests=false -Dgpg.skip=true`
Expected: compilation failure.

- [ ] **Step 3: Implement**

```java
package org.eclipse.slm.aas.clients.submodelregistry;

import org.eclipse.slm.aas.clients.core.auth.AuthRequestInterceptor;
import org.eclipse.slm.aas.clients.core.spring.ServiceUrlResolver;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.cloud.client.discovery.DiscoveryClient;
import org.springframework.stereotype.Component;

/**
 * Spring entry point. The URL comes from the discovery service {@code submodel-registry}
 * (optional metadata {@code path}) or the property {@code aas.submodel-registry.url}.
 */
@Component
public class SubmodelRegistryClientFactory {

    public static final String DISCOVERY_SERVICE_ID = "submodel-registry";

    private final String configuredUrl;
    private final DiscoveryClient discoveryClient;

    @Autowired
    public SubmodelRegistryClientFactory(@Value("${aas.submodel-registry.url:}") String configuredUrl,
                                         ObjectProvider<DiscoveryClient> discoveryClient) {
        this(configuredUrl, discoveryClient.getIfAvailable());
    }

    public SubmodelRegistryClientFactory(String configuredUrl, DiscoveryClient discoveryClient) {
        this.configuredUrl = configuredUrl;
        this.discoveryClient = discoveryClient;
    }

    public SubmodelRegistryClient getClient() {
        return clientBuilder().build();
    }

    public SubmodelRegistryClient getClient(AuthRequestInterceptor auth) {
        return clientBuilder().auth(auth).build();
    }

    /** Builder with the resolved URL, for profile, timeout or version settings. */
    public SubmodelRegistryClient.Builder clientBuilder() {
        return SubmodelRegistryClient.builder(
                ServiceUrlResolver.resolve(configuredUrl, discoveryClient, DISCOVERY_SERVICE_ID));
    }
}
```

- [ ] **Step 4: Run the test to verify it passes**

Run: `mvn -q -pl aas.clients.submodel-registry -am test -Dtest=SubmodelRegistryClientFactoryTest -Dsurefire.failIfNoSpecifiedTests=false -Dgpg.skip=true`
Expected: BUILD SUCCESS, 3 tests passed.

- [ ] **Step 5: Commit**

```bash
git add aas.clients.submodel-registry/src
git commit -m "feat(submodel-registry-client): Add Spring client factory"
```

---

### Task 20: Integration tests against BaSyx (Testcontainers)

**Files:**
- Test: `aas.clients.submodel-registry/src/test/java/org/eclipse/slm/aas/clients/submodelregistry/SubmodelRegistryClientIntegrationTest.java`

Requires a running Docker daemon.

- [ ] **Step 1: Write the tests**

```java
package org.eclipse.slm.aas.clients.submodelregistry;

import org.eclipse.digitaltwin.aas4j.v3.model.SubmodelDescriptor;
import org.eclipse.slm.aas.clients.core.error.ConflictException;
import org.eclipse.slm.aas.clients.core.paging.PageRequest;
import org.eclipse.slm.aas.clients.core.profile.DetectionFallback;
import org.eclipse.slm.aas.clients.core.profile.OperationNotSupportedByProfileException;
import org.eclipse.slm.aas.clients.core.query.AasQuery;
import org.eclipse.slm.aas.clients.core.version.ApiVersion;
import org.eclipse.slm.aas.testcontainers.SubmodelRegistryTestContainer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.eclipse.slm.aas.clients.submodelregistry.Descriptors.descriptor;

@Testcontainers
class SubmodelRegistryClientIntegrationTest {

    @Container
    static final SubmodelRegistryTestContainer REGISTRY = SubmodelRegistryTestContainer.builder().build();

    private SubmodelRegistryClient client;

    @BeforeEach
    void setUp() {
        client = SubmodelRegistryClient.builder(REGISTRY.getExternalUrl())
                .detectProfile(DetectionFallback.FAIL)
                .build();
    }

    private static String uniqueId() {
        return "https://example.com/ids/sm/" + UUID.randomUUID() + "?x=ä";
    }

    @Test
    void detectsBasyxProfile() {
        assertThat(client.activeProfiles().profiles()).containsExactly(SubmodelRegistryProfile.SSP_001_V3_0);
        assertThat(client.apiVersion()).isEqualTo(ApiVersion.V3_0);
    }

    @Test
    void createGetFindDelete() {
        var id = uniqueId();

        client.postSubmodelDescriptor(descriptor(id, "s1"));

        assertThat(client.getSubmodelDescriptor(id).getIdShort()).isEqualTo("s1");
        assertThat(client.findSubmodelDescriptor(id)).isPresent();

        client.deleteSubmodelDescriptor(id);

        assertThat(client.findSubmodelDescriptor(id)).isEmpty();
        assertThatThrownBy(() -> client.getSubmodelDescriptor(id))
                .isInstanceOf(SubmodelDescriptorNotFoundException.class);
        assertThatThrownBy(() -> client.deleteSubmodelDescriptor(id))
                .isInstanceOf(SubmodelDescriptorNotFoundException.class);
    }

    @Test
    void duplicatePostConflicts() {
        var id = uniqueId();
        client.postSubmodelDescriptor(descriptor(id, "s1"));

        assertThatThrownBy(() -> client.postSubmodelDescriptor(descriptor(id, "s1")))
                .isInstanceOf(ConflictException.class)
                .satisfies(e -> assertThat(((ConflictException) e).getMessages()).isNotEmpty());
    }

    @Test
    void putUpdatesAndUpsertWorksForBothCases() {
        var id = uniqueId();
        client.postSubmodelDescriptor(descriptor(id, "s1"));

        client.putSubmodelDescriptor(descriptor(id, "updated"));
        assertThat(client.getSubmodelDescriptor(id).getIdShort()).isEqualTo("updated");

        client.upsertSubmodelDescriptor(descriptor(id, "upserted"));
        assertThat(client.getSubmodelDescriptor(id).getIdShort()).isEqualTo("upserted");

        var newId = uniqueId();
        client.upsertSubmodelDescriptor(descriptor(newId, "fresh"));
        assertThat(client.getSubmodelDescriptor(newId).getIdShort()).isEqualTo("fresh");
    }

    @Test
    void putOfUnknownIdIsNotFoundOnV30() {
        assertThatThrownBy(() -> client.putSubmodelDescriptor(descriptor(uniqueId(), "x")))
                .isInstanceOf(SubmodelDescriptorNotFoundException.class);
    }

    @Test
    void pagingWithRealCursors() {
        var ids = java.util.stream.Stream.generate(SubmodelRegistryClientIntegrationTest::uniqueId).limit(3).toList();
        ids.forEach(id -> client.postSubmodelDescriptor(descriptor(id, "p")));

        var firstPage = client.getAllSubmodelDescriptors(PageRequest.of(1));
        assertThat(firstPage.items()).hasSize(1);
        assertThat(firstPage.nextCursor()).isPresent();

        assertThat(client.streamAllSubmodelDescriptors(1).map(SubmodelDescriptor::getId))
                .containsAll(ids)
                .doesNotHaveDuplicates();
        assertThat(client.streamAllSubmodelDescriptors().map(SubmodelDescriptor::getId)).containsAll(ids);
    }

    @Test
    void queryIsRejectedLocallyForV30Server() {
        var query = AasQuery.parse("{\"$condition\":{\"$eq\":[{\"$strVal\":\"a\"},{\"$strVal\":\"a\"}]}}");

        assertThatThrownBy(() -> client.querySubmodelDescriptors(query, PageRequest.unpaged()))
                .isInstanceOf(OperationNotSupportedByProfileException.class);
    }
}
```

- [ ] **Step 2: Run the tests**

Run: `mvn -q -pl aas.clients.submodel-registry -am test -Dtest=SubmodelRegistryClientIntegrationTest -Dsurefire.failIfNoSpecifiedTests=false -Dgpg.skip=true`
Expected: BUILD SUCCESS, 7 tests passed.
If `pagingWithRealCursors` fails on the second page, check that the cursor (BaSyx returns values like `dXJuOng6Mw==`) arrives undamaged. Run the probe below and compare. Fix the client, not the test.

```bash
docker run -d --rm --name smreg-probe -p 18083:8080 eclipsebasyx/submodel-registry-log-mem:2.0.0-milestone-15
curl -s 'localhost:18083/submodel-descriptors?limit=1'
docker stop smreg-probe
```

- [ ] **Step 3: Commit**

```bash
git add aas.clients.submodel-registry/src
git commit -m "test(submodel-registry-client): Add integration tests against BaSyx submodel registry"
```

---

### Task 21: Update the spec and run the full build

**Files:**
- Modify: `docs/superpowers/specs/2026-12-03-aas-clients-redesign-design.md`

- [ ] **Step 1: Record the decisions taken in phase 1**

Make these edits to the spec:

1. Section 2, list item "Dependencies of `core`": replace `` `feign-form`, `` with nothing, and append the sentence: "`feign-form` is added in phase 4 together with the first multipart endpoint. `spring-security-oauth2-resource-server` is an optional dependency (only for `JwtAuthenticationTokenAuthRequestInterceptor`)."
2. Section 2, module tree: delete the line `aas.clients.bom                   (BOM for consumers)`, and add after the tree: "A BOM module (`aas.clients.bom`) is created in phase 7, once all clients exist. It must not inherit the root POM, because otherwise importing it would also import the Spring Boot BOM."
3. Section 3.5: replace the code example with:

```java
Page<SubmodelDescriptor> page = client.getAllSubmodelDescriptors(PageRequest.of(100));
page.items(); page.nextCursor();                     // Optional<String>
client.streamAllSubmodelDescriptors(100);            // lazy stream over all pages
```

4. Section 3.7, after "Covered element types…", add a new subsection:

```markdown
### 3.7a Query

`AasQuery` wraps the raw JSON of an AAS Query Language query (`{"$condition": …}`); a typed query builder is out of scope. Query results are returned as `QueryPage<T>` with `items()` (full objects) and `identifiers()` (when `$select: "id"` is used).
```

5. Section 4, table: replace the rows for `submodel-service, shell-service` and `aasx-file` with:

```markdown
| submodel-service | `submodel-service` image (exists for milestone-15), plus `aas-environment` via the `/submodels/{id}` superpath |
| shell-service | `aas-environment` via the `/shells/{id}` superpath (BaSyx has no standalone shell service image) |
| aasx-file | `aasxfileserver` image (exists for milestone-15) |
```

   and replace the bullet "Container images are pinned to `2.0.0-milestone-15` …" with: "Container images are pinned to `2.0.0-milestone-15` via `BasyxImages.VERSION` in `aas.test`. Testcontainers is 1.21.4 (1.20.x cannot talk to Docker 29)."
6. Section 5, phase 1: remove "Also check which BaSyx images exist for Submodel Service and AASX File Server, and pin the container image tags." and remove "and BOM" from "New module layout and BOM". Phase 7: add "create `aas.clients.bom`;".

- [ ] **Step 2: Run the whole build**

Run: `mvn -q clean verify -Dgpg.skip=true 2>&1 | tail -40`
Expected: BUILD SUCCESS for all modules (including the old `aas.clients` and `aas.repositories`).

- [ ] **Step 3: Check that no attribution slipped into commits**

Run: `git log main..HEAD --format=%B | grep -ci -E 'co-authored-by|generated with|claude'`
Expected: `0`

- [ ] **Step 4: Commit**

```bash
git add docs/superpowers/specs/2026-12-03-aas-clients-redesign-design.md
git commit -m "docs: Record phase 1 decisions in clients design spec"
```
