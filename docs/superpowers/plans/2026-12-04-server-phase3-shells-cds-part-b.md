# Server Redesign Phase 3: Shells and Concept Descriptions (read) — Implementation Plan, Part B

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

Part B of the phase 3 plan: Tasks 8 – 11. **Part A** (`2026-12-04-server-phase3-shells-cds.md`) has the context, the decisions, the route table and the cursor semantics, and must be executed first. All conventions of Part A apply, in particular: **commit messages without any AI or co-author attribution** (no `Co-Authored-By`, no `Claude-Session`, no "Generated with"), tell every subagent that commits the same; stage explicit paths only (never `.claude/` or `docs/superpowers/plans/2026-09-17-aas-operation-invoke.md`); Maven always with `-Dgpg.skip=true`, `verify` not `install`, `-pl` only with `-am`. Docker is needed for Task 9 and Task 11.

---

## Tasks (continued)

### Task 8: Spring fixtures and contract tests with the SDK clients

The test application serves shells, concept descriptions and the AAS Service form on the V3.0, V3.1 and V3.2 endpoints (Decision 13). The contract tests use the SDK's own clients with profile detection: `AasRepositoryClient` (including `shell(id)` and `shell(id).submodel(id)` superpaths), `AasServiceClient` on `/aas` and `ConceptDescriptionRepositoryClient` (detection takes the version from the other announced profiles, Decision 9; changed after the dry run). The module gets test-scoped dependencies on the three clients. `HttpBehaviourTest` now expects the application controller at `/multi/shells`.

**Files:**
- Modify: `aas.server/aas.server.spring/pom.xml`
- Create: `aas.server/aas.server.spring/src/test/java/org/eclipse/slm/aas/server/spring/AasRepositoryContractTest.java`
- Create: `aas.server/aas.server.spring/src/test/java/org/eclipse/slm/aas/server/spring/AasServiceContractTest.java`
- Create: `aas.server/aas.server.spring/src/test/java/org/eclipse/slm/aas/server/spring/ConceptDescriptionRepositoryContractTest.java`
- Create: `aas.server/aas.server.spring/src/test/java/org/eclipse/slm/aas/server/spring/FixtureConceptDescriptionProvider.java`
- Modify: `aas.server/aas.server.spring/src/test/java/org/eclipse/slm/aas/server/spring/FixtureProvider.java`
- Create: `aas.server/aas.server.spring/src/test/java/org/eclipse/slm/aas/server/spring/FixtureShellProvider.java`
- Modify: `aas.server/aas.server.spring/src/test/java/org/eclipse/slm/aas/server/spring/HttpBehaviourTest.java`
- Modify: `aas.server/aas.server.spring/src/test/java/org/eclipse/slm/aas/server/spring/TestApplication.java`

- [ ] **Step 1: Make the changes**

Apply the patches with `git apply` (or make the same edits by hand) and create the new files exactly as shown.

`aas.server/aas.server.spring/pom.xml` (patch):

```diff
diff --git a/aas.server/aas.server.spring/pom.xml b/aas.server/aas.server.spring/pom.xml
index 1fa8478..609530c 100644
--- a/aas.server/aas.server.spring/pom.xml
+++ b/aas.server/aas.server.spring/pom.xml
@@ -64,6 +64,24 @@
             <version>${project.version}</version>
             <scope>test</scope>
         </dependency>
+        <dependency>
+            <groupId>org.eclipse.slm</groupId>
+            <artifactId>aas.clients.shell-repository</artifactId>
+            <version>${project.version}</version>
+            <scope>test</scope>
+        </dependency>
+        <dependency>
+            <groupId>org.eclipse.slm</groupId>
+            <artifactId>aas.clients.shell-service</artifactId>
+            <version>${project.version}</version>
+            <scope>test</scope>
+        </dependency>
+        <dependency>
+            <groupId>org.eclipse.slm</groupId>
+            <artifactId>aas.clients.concept-description-repository</artifactId>
+            <version>${project.version}</version>
+            <scope>test</scope>
+        </dependency>
         <dependency>
             <groupId>org.eclipse.slm</groupId>
             <artifactId>aas.test</artifactId>
```

`aas.server/aas.server.spring/src/test/java/org/eclipse/slm/aas/server/spring/AasRepositoryContractTest.java` (new, complete content):

```java
package org.eclipse.slm.aas.server.spring;

import org.eclipse.digitaltwin.aas4j.v3.model.AssetAdministrationShell;
import org.eclipse.digitaltwin.aas4j.v3.model.Environment;
import org.eclipse.digitaltwin.aas4j.v3.model.KeyTypes;
import org.eclipse.digitaltwin.aas4j.v3.model.Reference;
import org.eclipse.digitaltwin.aas4j.v3.model.Submodel;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultSpecificAssetId;
import org.eclipse.slm.aas.clients.core.error.NotFoundException;
import org.eclipse.slm.aas.clients.core.error.NotImplementedException;
import org.eclipse.slm.aas.clients.core.profile.DetectionFallback;
import org.eclipse.slm.aas.clients.core.profile.OperationNotSupportedByProfileException;
import org.eclipse.slm.aas.clients.shellrepository.AasRepositoryClient;
import org.eclipse.slm.aas.clients.shellrepository.ShellFilter;
import org.eclipse.slm.aas.core.json.AasJson;
import org.eclipse.slm.aas.core.modifier.Modifiers;
import org.eclipse.slm.aas.core.paging.PageRequest;
import org.eclipse.slm.aas.core.profile.AasRepositoryProfile;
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
import static org.eclipse.slm.aas.server.spring.FixtureShellProvider.COMPARABLE_SHELL_ID;
import static org.eclipse.slm.aas.server.spring.FixtureShellProvider.FIXTURE_SHELL_ID;
import static org.eclipse.slm.aas.server.spring.FixtureShellProvider.THUMBNAIL_SHELL_ID;

/**
 * The SDK's own AAS Repository client, with its bound AAS Service and Submodel Service clients for the superpaths,
 * against the three endpoints of {@link TestApplication}.
 */
@SpringBootTest(classes = TestApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class AasRepositoryContractTest {

    @LocalServerPort
    int port;

    static Stream<Arguments> endpoints() {
        return Stream.of(Arguments.of("/v30/tenant-1", ApiVersion.V3_0), Arguments.of("/v31", ApiVersion.V3_1),
                Arguments.of("/v32", ApiVersion.V3_2));
    }

    private AasRepositoryClient client(String basePath) {
        return AasRepositoryClient.builder("http://localhost:" + port + basePath)
                .detectProfile(DetectionFallback.FAIL).build();
    }

    private static List<String> submodelIds(List<Reference> references) {
        return references.stream().map(r -> r.getKeys().getFirst().getValue()).toList();
    }

    @ParameterizedTest
    @MethodSource("endpoints")
    void clientDetectsTheReadProfileAndTheVersion(String basePath, ApiVersion version) {
        var client = client(basePath);

        assertThat(client.apiVersion()).isEqualTo(version);
        assertThat(client.activeProfiles().profiles())
                .containsExactly(AasRepositoryProfile.of(version, "SSP-002").orElseThrow());
    }

    @ParameterizedTest
    @MethodSource("endpoints")
    void readsShellsWithTheirMergedSubmodelReferences(String basePath, ApiVersion version) {
        var client = client(basePath);

        var shell = client.getShell(FIXTURE_SHELL_ID);
        assertThat(shell.getIdShort()).isEqualTo("FixtureShell");
        // its own reference first, then the one FixtureProvider contributes
        assertThat(submodelIds(shell.getSubmodels())).containsExactly(FIXTURE_ID, SECOND_ID);
        assertThat(client.findShell("urn:missing")).isEmpty();
        var bound = client.shell(FIXTURE_SHELL_ID);
        assertThat(bound.getAssetAdministrationShellReference().getKeys().getFirst().getType())
                .isEqualTo(KeyTypes.ASSET_ADMINISTRATION_SHELL);
        assertThat(bound.getAssetInformation().getGlobalAssetId()).isEqualTo("urn:aas-sdk:test:asset:FixtureShell");
        assertThat(bound.findThumbnail()).isEmpty();
        assertThatThrownBy(() -> client.shell(THUMBNAIL_SHELL_ID).getThumbnail())
                .isInstanceOf(NotImplementedException.class);
        assertThat(submodelIds(bound.streamAllSubmodelReferences(1).toList())).containsExactly(FIXTURE_ID, SECOND_ID);
    }

    @ParameterizedTest
    @MethodSource("endpoints")
    void listsShellsWithPagingAndFilters(String basePath, ApiVersion version) {
        var client = client(basePath);

        var first = client.getAllShells(PageRequest.of(2));
        assertThat(first.items()).extracting(AssetAdministrationShell::getId)
                .containsExactly(COMPARABLE_SHELL_ID, FIXTURE_SHELL_ID);
        assertThat(client.getAllShells(new PageRequest(2, first.nextCursor().orElseThrow())).items())
                .extracting(AssetAdministrationShell::getId).containsExactly(THUMBNAIL_SHELL_ID);
        assertThat(client.streamAllShells(1)).hasSize(3);
        assertThat(client.getAllShells(ShellFilter.none().withIdShort("ThumbnailShell"), PageRequest.unpaged())
                .items()).extracting(AssetAdministrationShell::getId).containsExactly(THUMBNAIL_SHELL_ID);
        var serial = new DefaultSpecificAssetId.Builder().name("serial").value("FixtureShell-sn").build();
        var global = new DefaultSpecificAssetId.Builder().name("globalAssetId")
                .value("urn:aas-sdk:test:asset:ComparableShell").build();
        assertThat(client.getAllShells(ShellFilter.none().withAssetIds(List.of(serial)), PageRequest.unpaged())
                .items()).extracting(AssetAdministrationShell::getId).containsExactly(FIXTURE_SHELL_ID);
        assertThat(client.getAllShells(ShellFilter.none().withAssetIds(List.of(global)), PageRequest.unpaged())
                .items()).extracting(AssetAdministrationShell::getId).containsExactly(COMPARABLE_SHELL_ID);
        assertThat(client.getAllShellsReference(ShellFilter.none(), PageRequest.unpaged()).items()).hasSize(3);
    }

    @ParameterizedTest
    @MethodSource("endpoints")
    void readsTheSubmodelsOfAShellThroughTheSuperpath(String basePath, ApiVersion version) {
        var shell = client(basePath).shell(FIXTURE_SHELL_ID);

        assertThat(shell.submodel(FIXTURE_ID).getSubmodel(Modifiers.of(Modifiers.Extent.WITH_BLOB_VALUE)))
                .isEqualTo(FixtureProvider.fixture());
        assertThat(shell.submodel(SECOND_ID).getSubmodelMetadata().getIdShort()).isEqualTo("Second");
        assertThat(shell.submodel(FIXTURE_ID).getSubmodelValue().get("Nameplate.Address.City").toString())
                .contains("Berlin");
        // the submodel exists, but the shell does not reference it
        assertThatThrownBy(() -> client(basePath).shell(THUMBNAIL_SHELL_ID).submodel(FIXTURE_ID).getSubmodelMetadata())
                .isInstanceOf(NotFoundException.class);
    }

    @ParameterizedTest
    @MethodSource("endpoints")
    void generatesTheJsonSerializationWithShellsAndConceptDescriptions(String basePath, ApiVersion version)
            throws Exception {
        var attachment = client(basePath).generateSerialization(List.of(FIXTURE_SHELL_ID), List.of(SECOND_ID), true,
                SerializationFormat.JSON);

        var environment = AasJson.mapper().readValue(attachment.content(), Environment.class);
        assertThat(environment.getAssetAdministrationShells()).extracting(AssetAdministrationShell::getId)
                .containsExactly(FIXTURE_SHELL_ID);
        assertThat(environment.getSubmodels()).extracting(Submodel::getId).containsExactly(SECOND_ID);
        assertThat(environment.getConceptDescriptions()).containsExactlyElementsOf(
                FixtureConceptDescriptionProvider.all());
    }

    @ParameterizedTest
    @MethodSource("endpoints")
    void theClientRefusesWritesBecauseTheProfileIsReadOnly(String basePath, ApiVersion version) {
        var client = client(basePath);

        assertThatThrownBy(() -> client.putShell(FixtureShellProvider.comparable()))
                .isInstanceOf(OperationNotSupportedByProfileException.class);
        assertThatThrownBy(() -> client.shell(FIXTURE_SHELL_ID).deleteThumbnail())
                .isInstanceOf(OperationNotSupportedByProfileException.class);
    }
}
```

`aas.server/aas.server.spring/src/test/java/org/eclipse/slm/aas/server/spring/AasServiceContractTest.java` (new, complete content):

```java
package org.eclipse.slm.aas.server.spring;

import org.eclipse.digitaltwin.aas4j.v3.model.Reference;
import org.eclipse.slm.aas.clients.core.error.NotFoundException;
import org.eclipse.slm.aas.clients.core.profile.DetectionFallback;
import org.eclipse.slm.aas.clients.core.profile.OperationNotSupportedByProfileException;
import org.eclipse.slm.aas.clients.shellservice.AasServiceClient;
import org.eclipse.slm.aas.core.paging.PageRequest;
import org.eclipse.slm.aas.core.profile.AasServiceProfile;
import org.eclipse.slm.aas.core.version.ApiVersion;
import org.junit.jupiter.api.Test;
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
import static org.eclipse.slm.aas.server.spring.FixtureShellProvider.FIXTURE_SHELL_ID;

/** The SDK's own AAS Service client against the AAS Service form ({@code /aas}) of the endpoints of {@link TestApplication}. */
@SpringBootTest(classes = TestApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class AasServiceContractTest {

    @LocalServerPort
    int port;

    static Stream<Arguments> endpoints() {
        return Stream.of(Arguments.of("/v30/tenant-1", ApiVersion.V3_0), Arguments.of("/v31", ApiVersion.V3_1),
                Arguments.of("/v32", ApiVersion.V3_2));
    }

    private AasServiceClient client(String basePath) {
        return AasServiceClient.builder("http://localhost:" + port + basePath)
                .detectProfile(DetectionFallback.FAIL).build();
    }

    private static List<String> submodelIds(List<Reference> references) {
        return references.stream().map(r -> r.getKeys().getFirst().getValue()).toList();
    }

    @ParameterizedTest
    @MethodSource("endpoints")
    void clientDetectsTheReadProfileAndReadsTheShell(String basePath, ApiVersion version) {
        var client = client(basePath);

        assertThat(client.apiVersion()).isEqualTo(version);
        assertThat(client.activeProfiles().profiles())
                .containsExactly(AasServiceProfile.of(version, "SSP-002").orElseThrow());
        assertThat(client.getAssetAdministrationShell().getId()).isEqualTo(FIXTURE_SHELL_ID);
        assertThat(client.getAssetAdministrationShellReference().getKeys().getFirst().getValue())
                .isEqualTo(FIXTURE_SHELL_ID);
        assertThat(client.getAssetInformation().getGlobalAssetId()).isEqualTo("urn:aas-sdk:test:asset:FixtureShell");
        var first = client.getAllSubmodelReferences(PageRequest.of(1));
        assertThat(submodelIds(first.items())).containsExactly(FIXTURE_ID);
        assertThat(submodelIds(client.streamAllSubmodelReferences().toList())).containsExactly(FIXTURE_ID, SECOND_ID);
        assertThat(client.submodel(SECOND_ID).getSubmodelMetadata().getIdShort()).isEqualTo("Second");
        assertThat(client.submodel(FIXTURE_ID).getSubmodelReference().getKeys().getFirst().getValue())
                .isEqualTo(FIXTURE_ID);
    }

    @ParameterizedTest
    @MethodSource("endpoints")
    void theClientRefusesWritesBecauseTheProfileIsReadOnly(String basePath, ApiVersion version) {
        assertThatThrownBy(() -> client(basePath).putAssetAdministrationShell(FixtureShellProvider.comparable()))
                .isInstanceOf(OperationNotSupportedByProfileException.class);
    }

    @Test
    void aShellIdChosenPerRequestCanServeNothing() {
        var client = AasServiceClient.builder("http://localhost:" + port + "/v30/tenant-2")
                .detectProfile(DetectionFallback.FAIL).build();

        assertThatThrownBy(client::getAssetAdministrationShell).isInstanceOf(NotFoundException.class);
    }
}
```

`aas.server/aas.server.spring/src/test/java/org/eclipse/slm/aas/server/spring/ConceptDescriptionRepositoryContractTest.java` (new, complete content):

```java
package org.eclipse.slm.aas.server.spring;

import org.eclipse.digitaltwin.aas4j.v3.model.ConceptDescription;
import org.eclipse.slm.aas.clients.conceptdescriptionrepository.ConceptDescriptionFilter;
import org.eclipse.slm.aas.clients.conceptdescriptionrepository.ConceptDescriptionRepositoryClient;
import org.eclipse.slm.aas.clients.core.error.NotImplementedException;
import org.eclipse.slm.aas.clients.core.profile.DetectionFallback;
import org.eclipse.slm.aas.clients.core.profile.ProfileDetectionException;
import org.eclipse.slm.aas.core.paging.PageRequest;
import org.eclipse.slm.aas.core.version.ApiVersion;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;

import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.eclipse.slm.aas.server.spring.FixtureConceptDescriptionProvider.IEC61360;
import static org.eclipse.slm.aas.server.spring.FixtureConceptDescriptionProvider.PLAIN_ID;
import static org.eclipse.slm.aas.server.spring.FixtureConceptDescriptionProvider.TEMPERATURE_ID;
import static org.eclipse.slm.aas.server.spring.FixtureConceptDescriptionProvider.TEMPERATURE_IRDI;
import static org.eclipse.slm.aas.server.spring.FixtureConceptDescriptionProvider.globalReference;

/**
 * The SDK's own Concept Description Repository client against the three endpoints of {@link TestApplication}. The
 * repository has no read profile, so the endpoints announce none for it: profile detection falls back (unrestricted
 * with a warning, or a {@link ProfileDetectionException} with {@link DetectionFallback#FAIL}) and the server answers
 * writes with 501. The fallback cannot learn the version from the description, so the client is given it (without,
 * it assumes the latest).
 */
@SpringBootTest(classes = TestApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class ConceptDescriptionRepositoryContractTest {

    @LocalServerPort
    int port;

    static Stream<Arguments> endpoints() {
        return Stream.of(Arguments.of("/v30/tenant-1", ApiVersion.V3_0), Arguments.of("/v31", ApiVersion.V3_1),
                Arguments.of("/v32", ApiVersion.V3_2));
    }

    private ConceptDescriptionRepositoryClient client(String basePath, ApiVersion version) {
        return ConceptDescriptionRepositoryClient.builder("http://localhost:" + port + basePath).apiVersion(version)
                .detectProfile(DetectionFallback.ALLOW_ALL_WITH_WARNING).build();
    }

    @ParameterizedTest
    @MethodSource("endpoints")
    void detectionFallsBackBecauseNoConceptDescriptionProfileIsAnnounced(String basePath, ApiVersion version) {
        var client = client(basePath, version);

        assertThat(client.apiVersion()).isEqualTo(version);
        assertThat(client.activeProfiles().isUnrestricted()).isTrue();
        assertThatThrownBy(() -> ConceptDescriptionRepositoryClient.builder("http://localhost:" + port + basePath)
                .detectProfile(DetectionFallback.FAIL).build()).isInstanceOf(ProfileDetectionException.class);
    }

    @ParameterizedTest
    @MethodSource("endpoints")
    void readsFiltersAndPagesConceptDescriptions(String basePath, ApiVersion version) {
        var client = client(basePath, version);

        assertThat(client.getConceptDescription(TEMPERATURE_ID).getIdShort()).isEqualTo("Temperature");
        assertThat(client.findConceptDescription("urn:missing")).isEmpty();
        var first = client.getAllConceptDescriptions(PageRequest.of(1));
        assertThat(first.items()).extracting(ConceptDescription::getId).containsExactly(PLAIN_ID);
        assertThat(client.getAllConceptDescriptions(new PageRequest(1, first.nextCursor().orElseThrow())).items())
                .extracting(ConceptDescription::getId).containsExactly(TEMPERATURE_ID);
        assertThat(client.getAllConceptDescriptions(ConceptDescriptionFilter.none().withIdShort("Plain"),
                PageRequest.unpaged()).items()).extracting(ConceptDescription::getId).containsExactly(PLAIN_ID);
        assertThat(client.getAllConceptDescriptions(ConceptDescriptionFilter.none()
                .withIsCaseOf(globalReference(TEMPERATURE_IRDI)), PageRequest.unpaged()).items())
                .extracting(ConceptDescription::getId).containsExactly(TEMPERATURE_ID);
        assertThat(client.getAllConceptDescriptions(ConceptDescriptionFilter.none()
                .withDataSpecificationRef(globalReference(IEC61360)), PageRequest.unpaged()).items())
                .extracting(ConceptDescription::getId).containsExactly(TEMPERATURE_ID);
    }

    @ParameterizedTest
    @MethodSource("endpoints")
    void writesAreNotImplemented(String basePath, ApiVersion version) {
        assertThatThrownBy(() -> client(basePath, version).deleteConceptDescription(PLAIN_ID))
                .isInstanceOf(NotImplementedException.class);
    }
}
```

`aas.server/aas.server.spring/src/test/java/org/eclipse/slm/aas/server/spring/FixtureConceptDescriptionProvider.java` (new, complete content):

```java
package org.eclipse.slm.aas.server.spring;

import org.eclipse.digitaltwin.aas4j.v3.model.ConceptDescription;
import org.eclipse.digitaltwin.aas4j.v3.model.KeyTypes;
import org.eclipse.digitaltwin.aas4j.v3.model.Reference;
import org.eclipse.digitaltwin.aas4j.v3.model.ReferenceTypes;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultConceptDescription;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultDataSpecificationIec61360;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultEmbeddedDataSpecification;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultKey;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultLangStringPreferredNameTypeIec61360;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultReference;
import org.eclipse.slm.aas.core.paging.Page;
import org.eclipse.slm.aas.core.paging.PageRequest;
import org.eclipse.slm.aas.server.core.provider.ConceptDescriptionFilter;
import org.eclipse.slm.aas.server.core.provider.ConceptDescriptionProvider;
import org.eclipse.slm.aas.server.core.provider.RequestContext;

import java.util.List;
import java.util.Optional;

/**
 * Serves two concept descriptions, both listed (the SDK filters, sorts by id and pages) and uploaded to BaSyx:
 * {@link #TEMPERATURE_ID} (with {@code isCaseOf} {@link #TEMPERATURE_IRDI} and IEC 61360 content) and
 * {@link #PLAIN_ID} (without either).
 */
public class FixtureConceptDescriptionProvider implements ConceptDescriptionProvider {

    public static final String PLAIN_ID = "urn:aas-sdk:test:cd:plain";
    public static final String TEMPERATURE_ID = "urn:aas-sdk:test:cd:temperature";
    public static final String TEMPERATURE_IRDI = "0173-1#02-AAA001#001";
    public static final String IEC61360 =
            "https://admin-shell.io/DataSpecificationTemplates/DataSpecificationIec61360/3";

    private static final List<ConceptDescription> ALL = List.of(plain(), temperature());

    public static List<ConceptDescription> all() {
        return ALL;
    }

    public static Reference globalReference(String value) {
        return new DefaultReference.Builder().type(ReferenceTypes.EXTERNAL_REFERENCE)
                .keys(new DefaultKey.Builder().type(KeyTypes.GLOBAL_REFERENCE).value(value).build()).build();
    }

    private static ConceptDescription plain() {
        return new DefaultConceptDescription.Builder().id(PLAIN_ID).idShort("Plain").build();
    }

    private static ConceptDescription temperature() {
        return new DefaultConceptDescription.Builder().id(TEMPERATURE_ID).idShort("Temperature")
                .isCaseOf(globalReference(TEMPERATURE_IRDI))
                .embeddedDataSpecifications(new DefaultEmbeddedDataSpecification.Builder()
                        .dataSpecification(globalReference(IEC61360))
                        .dataSpecificationContent(new DefaultDataSpecificationIec61360.Builder()
                                .preferredName(new DefaultLangStringPreferredNameTypeIec61360.Builder()
                                        .language("en").text("Temperature").build())
                                .build())
                        .build())
                .build();
    }

    @Override
    public boolean handles(String conceptDescriptionId) {
        return ALL.stream().anyMatch(c -> c.getId().equals(conceptDescriptionId));
    }

    @Override
    public Optional<ConceptDescription> getConceptDescription(String conceptDescriptionId, RequestContext ctx) {
        return ALL.stream().filter(c -> c.getId().equals(conceptDescriptionId)).findFirst();
    }

    @Override
    public Page<ConceptDescription> listConceptDescriptions(ConceptDescriptionFilter filter, PageRequest page,
                                                            RequestContext ctx) {
        return new Page<>(ALL, Optional.empty());
    }
}
```

`aas.server/aas.server.spring/src/test/java/org/eclipse/slm/aas/server/spring/FixtureProvider.java` (patch):

```diff
diff --git a/aas.server/aas.server.spring/src/test/java/org/eclipse/slm/aas/server/spring/FixtureProvider.java b/aas.server/aas.server.spring/src/test/java/org/eclipse/slm/aas/server/spring/FixtureProvider.java
index b103476..20b167d 100644
--- a/aas.server/aas.server.spring/src/test/java/org/eclipse/slm/aas/server/spring/FixtureProvider.java
+++ b/aas.server/aas.server.spring/src/test/java/org/eclipse/slm/aas/server/spring/FixtureProvider.java
@@ -19,6 +19,8 @@ import java.util.concurrent.atomic.AtomicReference;
  * Serves {@code fixtures/fixture-submodel.json}, an empty second submodel and, reachable by id only (not listed),
  * {@link #COMPARABLE_ID}: the fixture without the elements whose ValueOnly BaSyx does not produce like the
  * specification (see {@code BasyxComparisonTest}). The SDK pages the list. Remembers the last request context.
+ * Contributes {@link #SECOND_ID} to the shell {@link FixtureShellProvider#FIXTURE_SHELL_ID} through
+ * {@link #submodelIdsOf}.
  */
 public class FixtureProvider implements SubmodelProvider {
 
@@ -68,6 +70,11 @@ public class FixtureProvider implements SubmodelProvider {
         return submodels.stream().filter(s -> s.getId().equals(submodelId)).findFirst();
     }
 
+    @Override
+    public List<String> submodelIdsOf(String shellId, RequestContext ctx) {
+        return FixtureShellProvider.FIXTURE_SHELL_ID.equals(shellId) ? List.of(SECOND_ID) : List.of();
+    }
+
     /** Returns everything at once; the SDK filters, sorts by id and pages. */
     @Override
     public Page<Submodel> listSubmodels(SubmodelFilter filter, PageRequest page, RequestContext ctx) {
```

`aas.server/aas.server.spring/src/test/java/org/eclipse/slm/aas/server/spring/FixtureShellProvider.java` (new, complete content):

```java
package org.eclipse.slm.aas.server.spring;

import org.eclipse.digitaltwin.aas4j.v3.model.AssetAdministrationShell;
import org.eclipse.digitaltwin.aas4j.v3.model.AssetKind;
import org.eclipse.digitaltwin.aas4j.v3.model.KeyTypes;
import org.eclipse.digitaltwin.aas4j.v3.model.Reference;
import org.eclipse.digitaltwin.aas4j.v3.model.ReferenceTypes;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultAssetAdministrationShell;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultAssetInformation;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultKey;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultReference;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultResource;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultSpecificAssetId;
import org.eclipse.slm.aas.core.paging.Page;
import org.eclipse.slm.aas.core.paging.PageRequest;
import org.eclipse.slm.aas.server.core.provider.RequestContext;
import org.eclipse.slm.aas.server.core.provider.ShellFilter;
import org.eclipse.slm.aas.server.core.provider.ShellProvider;

import java.util.List;
import java.util.Optional;

/**
 * Serves three shells, all listed (the SDK filters, sorts by id and pages):
 * <ul>
 *   <li>{@link #FIXTURE_SHELL_ID}: references {@link FixtureProvider#FIXTURE_ID} itself; {@link FixtureProvider}
 *   contributes {@link FixtureProvider#SECOND_ID} through {@code submodelIdsOf}.</li>
 *   <li>{@link #THUMBNAIL_SHELL_ID}: no submodels, a default thumbnail (501 until phase 4).</li>
 *   <li>{@link #COMPARABLE_SHELL_ID}: references {@link FixtureProvider#COMPARABLE_ID}; uploaded to BaSyx too.</li>
 * </ul>
 */
public class FixtureShellProvider implements ShellProvider {

    public static final String FIXTURE_SHELL_ID = "urn:aas-sdk:test:aas:fixture";
    public static final String THUMBNAIL_SHELL_ID = "urn:aas-sdk:test:aas:thumbnail";
    public static final String COMPARABLE_SHELL_ID = "urn:aas-sdk:test:aas:comparable";

    private final List<AssetAdministrationShell> shells = List.of(
            shell(FIXTURE_SHELL_ID, "FixtureShell", FixtureProvider.FIXTURE_ID),
            thumbnailShell(),
            comparable());

    /** The shell uploaded to BaSyx for {@code BasyxComparisonTest}. */
    public static AssetAdministrationShell comparable() {
        return shell(COMPARABLE_SHELL_ID, "ComparableShell", FixtureProvider.COMPARABLE_ID);
    }

    /** A shell with the global asset id {@code urn:aas-sdk:test:asset:<idShort>} and {@code serial=<idShort>-sn}. */
    public static AssetAdministrationShell shell(String id, String idShort, String... submodelIds) {
        return new DefaultAssetAdministrationShell.Builder()
                .id(id)
                .idShort(idShort)
                .assetInformation(new DefaultAssetInformation.Builder()
                        .assetKind(AssetKind.INSTANCE)
                        .globalAssetId("urn:aas-sdk:test:asset:" + idShort)
                        .specificAssetIds(new DefaultSpecificAssetId.Builder().name("serial").value(idShort + "-sn")
                                .build())
                        .build())
                .submodels(java.util.Arrays.stream(submodelIds).<Reference>map(smId -> new DefaultReference.Builder()
                        .type(ReferenceTypes.MODEL_REFERENCE)
                        .keys(new DefaultKey.Builder().type(KeyTypes.SUBMODEL).value(smId).build())
                        .build()).toList())
                .build();
    }

    private static AssetAdministrationShell thumbnailShell() {
        var shell = shell(THUMBNAIL_SHELL_ID, "ThumbnailShell");
        shell.getAssetInformation().setDefaultThumbnail(new DefaultResource.Builder().path("thumbnail.png")
                .contentType("image/png").build());
        return shell;
    }

    @Override
    public boolean handles(String shellId) {
        return shells.stream().anyMatch(s -> s.getId().equals(shellId));
    }

    @Override
    public Optional<AssetAdministrationShell> getShell(String shellId, RequestContext ctx) {
        return shells.stream().filter(s -> s.getId().equals(shellId)).findFirst();
    }

    @Override
    public Page<AssetAdministrationShell> listShells(ShellFilter filter, PageRequest page, RequestContext ctx) {
        return new Page<>(shells, Optional.empty());
    }
}
```

`aas.server/aas.server.spring/src/test/java/org/eclipse/slm/aas/server/spring/HttpBehaviourTest.java` (patch):

```diff
diff --git a/aas.server/aas.server.spring/src/test/java/org/eclipse/slm/aas/server/spring/HttpBehaviourTest.java b/aas.server/aas.server.spring/src/test/java/org/eclipse/slm/aas/server/spring/HttpBehaviourTest.java
index e95ce32..7b587ba 100644
--- a/aas.server/aas.server.spring/src/test/java/org/eclipse/slm/aas/server/spring/HttpBehaviourTest.java
+++ b/aas.server/aas.server.spring/src/test/java/org/eclipse/slm/aas/server/spring/HttpBehaviourTest.java
@@ -107,7 +107,10 @@ class HttpBehaviourTest {
     @Test
     void applicationRoutesBelowTheBasePathStayWithTheApplication() throws Exception {
         assertThat(send("GET", "/v32/health").body()).isEqualTo("app-health");
-        assertThat(send("GET", "/v32/shells").body()).isEqualTo("app-shells");
+        assertThat(send("GET", "/multi/shells").body()).isEqualTo("app-shells");
+        // an endpoint that serves shells claims the path
+        assertThat(send("GET", "/v32/shells").statusCode()).isEqualTo(200);
+        assertThat(send("GET", "/v32/shells").body()).startsWith("{\"paging_metadata\"");
     }
 
     @Test
```

`aas.server/aas.server.spring/src/test/java/org/eclipse/slm/aas/server/spring/TestApplication.java` (patch):

```diff
diff --git a/aas.server/aas.server.spring/src/test/java/org/eclipse/slm/aas/server/spring/TestApplication.java b/aas.server/aas.server.spring/src/test/java/org/eclipse/slm/aas/server/spring/TestApplication.java
index 2215ae2..556ffa9 100644
--- a/aas.server/aas.server.spring/src/test/java/org/eclipse/slm/aas/server/spring/TestApplication.java
+++ b/aas.server/aas.server.spring/src/test/java/org/eclipse/slm/aas/server/spring/TestApplication.java
@@ -16,8 +16,11 @@ import org.springframework.web.bind.annotation.RestController;
 import java.time.Instant;
 
 /**
- * Three endpoints (V3.0 with a path variable, V3.1, V3.2) over one {@link FixtureProvider}, an application
- * controller below the V3.2 base path, and an OAuth2 resource server whose tokens are {@code t-<user>}.
+ * Three endpoints (V3.0 with a path variable, V3.1, V3.2) over one {@link FixtureProvider}, one
+ * {@link FixtureShellProvider} and one {@link FixtureConceptDescriptionProvider}, each with the AAS Service form for
+ * {@link FixtureShellProvider#FIXTURE_SHELL_ID} (V3.0 only for the tenant {@code tenant-1}); a fourth endpoint with
+ * submodels only; an application controller below the base paths; and an OAuth2 resource server whose tokens are
+ * {@code t-<user>}.
  */
 @SpringBootApplication
 public class TestApplication {
@@ -28,18 +31,38 @@ public class TestApplication {
     }
 
     @Bean
-    AasEndpoint v30Endpoint(FixtureProvider provider) {
-        return AasEndpoint.builder("/v30/{tenant}").apiVersion(ApiVersion.V3_0).submodels(provider).build();
+    FixtureShellProvider fixtureShellProvider() {
+        return new FixtureShellProvider();
     }
 
     @Bean
-    AasEndpoint v31Endpoint(FixtureProvider provider) {
-        return AasEndpoint.builder("/v31").apiVersion(ApiVersion.V3_1).submodels(provider).build();
+    FixtureConceptDescriptionProvider fixtureConceptDescriptionProvider() {
+        return new FixtureConceptDescriptionProvider();
     }
 
+    /** The AAS Service form serves the fixture shell for the tenant {@code tenant-1} only (404 for others). */
     @Bean
-    AasEndpoint v32Endpoint(FixtureProvider provider) {
-        return AasEndpoint.builder("/v32").apiVersion(ApiVersion.V3_2).submodels(provider).build();
+    AasEndpoint v30Endpoint(FixtureProvider provider, FixtureShellProvider shells,
+                            FixtureConceptDescriptionProvider conceptDescriptions) {
+        return AasEndpoint.builder("/v30/{tenant}").apiVersion(ApiVersion.V3_0).submodels(provider).shells(shells)
+                .conceptDescriptions(conceptDescriptions)
+                .aasService(ctx -> "tenant-1".equals(ctx.pathVariable("tenant"))
+                        ? FixtureShellProvider.FIXTURE_SHELL_ID : null)
+                .build();
+    }
+
+    @Bean
+    AasEndpoint v31Endpoint(FixtureProvider provider, FixtureShellProvider shells,
+                            FixtureConceptDescriptionProvider conceptDescriptions) {
+        return AasEndpoint.builder("/v31").apiVersion(ApiVersion.V3_1).submodels(provider).shells(shells)
+                .conceptDescriptions(conceptDescriptions).aasService(FixtureShellProvider.FIXTURE_SHELL_ID).build();
+    }
+
+    @Bean
+    AasEndpoint v32Endpoint(FixtureProvider provider, FixtureShellProvider shells,
+                            FixtureConceptDescriptionProvider conceptDescriptions) {
+        return AasEndpoint.builder("/v32").apiVersion(ApiVersion.V3_2).submodels(provider).shells(shells)
+                .conceptDescriptions(conceptDescriptions).aasService(FixtureShellProvider.FIXTURE_SHELL_ID).build();
     }
 
     @Bean
@@ -72,7 +95,10 @@ public class TestApplication {
         };
     }
 
-    /** Application routes below the V3.2 base path, which the AAS endpoint must leave alone. */
+    /**
+     * Application routes below the base paths, which the AAS endpoints must leave alone: {@code /multi} serves no
+     * shells, so {@code /multi/shells} stays with the application.
+     */
     @RestController
     static class ApplicationController {
 
@@ -81,7 +107,7 @@ public class TestApplication {
             return "app-health";
         }
 
-        @GetMapping("/v32/shells")
+        @GetMapping("/multi/shells")
         String shells() {
             return "app-shells";
         }
```

- [ ] **Step 2: Run the tests**

```bash
mvn -B verify -Dgpg.skip=true -pl aas.server/aas.server.spring -am \
    -Dtest='org.eclipse.slm.aas.server.spring.**' -Dsurefire.failIfNoSpecifiedTests=false \
    2>&1 | grep -E 'Tests run: [0-9]+, Failures: [0-9]+, Errors: [0-9]+, Skipped: [0-9]+$|BUILD'
```

Expected: the last `Tests run` line is `Tests run: 113, Failures: 0, Errors: 0, Skipped: 0`, then `BUILD SUCCESS`. Per class: `AasRepositoryContractTest` 18, `AasServiceContractTest` 7, `ConceptDescriptionRepositoryContractTest` 9, `HttpBehaviourTest` 8, `BasyxComparisonTest` 22 (unchanged).

- [ ] **Step 3: Commit**

```bash
git add aas.server/aas.server.spring/pom.xml \
        aas.server/aas.server.spring/src/test/java/org/eclipse/slm/aas/server/spring/AasRepositoryContractTest.java \
        aas.server/aas.server.spring/src/test/java/org/eclipse/slm/aas/server/spring/AasServiceContractTest.java \
        aas.server/aas.server.spring/src/test/java/org/eclipse/slm/aas/server/spring/ConceptDescriptionRepositoryContractTest.java \
        aas.server/aas.server.spring/src/test/java/org/eclipse/slm/aas/server/spring/FixtureConceptDescriptionProvider.java \
        aas.server/aas.server.spring/src/test/java/org/eclipse/slm/aas/server/spring/FixtureProvider.java \
        aas.server/aas.server.spring/src/test/java/org/eclipse/slm/aas/server/spring/FixtureShellProvider.java \
        aas.server/aas.server.spring/src/test/java/org/eclipse/slm/aas/server/spring/HttpBehaviourTest.java \
        aas.server/aas.server.spring/src/test/java/org/eclipse/slm/aas/server/spring/TestApplication.java
git commit -m "test(spring): Cover the AAS Repository, AAS Service and Concept Description Repository with the SDK clients"
```

### Task 9: BaSyx comparison for shells and concept descriptions

`BasyxComparisonTest` uploads `FixtureShellProvider.comparable()` and both concept descriptions to BaSyx and compares the comparable representations (normalised as in phase 2). The deviations of the verified facts are asserted in `knownDeviationsFromBasyx`, so that a BaSyx upgrade shows them. Requests now send `Accept: application/json` (BaSyx needs it on `/serialization`). `/submodel-refs?limit=1` is not compared: BaSyx returns a cursor on a full last page, the SDK only when more follow.

**Files:**
- Modify: `aas.server/aas.server.spring/src/test/java/org/eclipse/slm/aas/server/spring/BasyxComparisonTest.java`

- [ ] **Step 1: Make the changes**

Apply the patches with `git apply` (or make the same edits by hand) and create the new files exactly as shown.


`aas.server/aas.server.spring/src/test/java/org/eclipse/slm/aas/server/spring/BasyxComparisonTest.java` (patch):

```diff
diff --git a/aas.server/aas.server.spring/src/test/java/org/eclipse/slm/aas/server/spring/BasyxComparisonTest.java b/aas.server/aas.server.spring/src/test/java/org/eclipse/slm/aas/server/spring/BasyxComparisonTest.java
index fba2f7e..6ae39f9 100644
--- a/aas.server/aas.server.spring/src/test/java/org/eclipse/slm/aas/server/spring/BasyxComparisonTest.java
+++ b/aas.server/aas.server.spring/src/test/java/org/eclipse/slm/aas/server/spring/BasyxComparisonTest.java
@@ -3,12 +3,15 @@ package org.eclipse.slm.aas.server.spring;
 import com.fasterxml.jackson.databind.JsonNode;
 import com.fasterxml.jackson.databind.node.ArrayNode;
 import com.fasterxml.jackson.databind.node.JsonNodeFactory;
+import org.eclipse.slm.aas.clients.conceptdescriptionrepository.ConceptDescriptionRepositoryClient;
+import org.eclipse.slm.aas.clients.shellrepository.AasRepositoryClient;
 import org.eclipse.slm.aas.clients.submodelrepository.SubmodelRepositoryClient;
 import org.eclipse.slm.aas.core.id.IdEncoder;
 import org.eclipse.slm.aas.core.json.AasJson;
 import org.eclipse.slm.aas.core.version.ApiVersion;
 import org.eclipse.slm.aas.testcontainers.AasEnvironmentTestContainer;
 import org.junit.jupiter.api.BeforeAll;
+import org.junit.jupiter.api.Test;
 import org.junit.jupiter.params.ParameterizedTest;
 import org.junit.jupiter.params.provider.ValueSource;
 import org.springframework.boot.test.context.SpringBootTest;
@@ -22,6 +25,7 @@ import java.net.http.HttpRequest;
 import java.net.http.HttpResponse;
 import java.util.ArrayList;
 import java.util.Comparator;
+import java.util.List;
 
 import static org.assertj.core.api.Assertions.assertThat;
 
@@ -47,6 +51,21 @@ import static org.assertj.core.api.Assertions.assertThat;
  *       {@code annotations}.</li>
  *   <li>BaSyx has no {@code $path} and no {@code $reference} at all (404) and does not cut {@code level=core}.</li>
  * </ul>
+ *
+ * <p>Shells ({@link FixtureShellProvider#comparable()}, which references the comparable submodel and gets no
+ * contributed references) and concept descriptions ({@link FixtureConceptDescriptionProvider#all()}) are compared
+ * for the shell, its asset information and submodel references, the filtered lists and the concept descriptions with
+ * their filters. Known deviations, asserted in {@link #knownDeviationsFromBasyx()} so that a BaSyx upgrade shows
+ * them:
+ * <ul>
+ *   <li>{@code GET /shells/{id}/$reference}: BaSyx 404, the SDK the reference (SSP-002).</li>
+ *   <li>Superpaths {@code /shells/{id}/submodels/{smId}}: BaSyx (aas-environment) 404, the SDK the submodel.</li>
+ *   <li>{@code GET /serialization} without ids: BaSyx 400, the SDK everything (the specification makes the ids
+ *       optional); BaSyx never includes concept descriptions, the SDK does unless
+ *       {@code includeConceptDescriptions=false}.</li>
+ *   <li>Paging: BaSyx returns a cursor with every full page, even the last; the SDK only when more follow (for
+ *       {@code submodel-refs} of the comparable shell with {@code limit=1}, so that one is not compared).</li>
+ * </ul>
  */
 @Testcontainers
 @SpringBootTest(classes = TestApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@@ -56,6 +75,7 @@ class BasyxComparisonTest {
     static final AasEnvironmentTestContainer BASYX = AasEnvironmentTestContainer.builder().build();
 
     private static final String FIXTURE = IdEncoder.encode(FixtureProvider.COMPARABLE_ID);
+    private static final String SHELL = IdEncoder.encode(FixtureShellProvider.COMPARABLE_SHELL_ID);
 
     @LocalServerPort
     int port;
@@ -66,11 +86,31 @@ class BasyxComparisonTest {
     static void uploadFixture() {
         SubmodelRepositoryClient.builder(BASYX.getExternalUrl()).apiVersion(ApiVersion.V3_0).allowAllOperations()
                 .build().postSubmodel(FixtureProvider.comparable());
+        AasRepositoryClient.builder(BASYX.getExternalUrl()).apiVersion(ApiVersion.V3_0).allowAllOperations()
+                .build().postShell(FixtureShellProvider.comparable());
+        var conceptDescriptions = ConceptDescriptionRepositoryClient.builder(BASYX.getExternalUrl())
+                .apiVersion(ApiVersion.V3_0).allowAllOperations().build();
+        FixtureConceptDescriptionProvider.all().forEach(conceptDescriptions::postConceptDescription);
+    }
+
+    private static String base64Json(Object model) {
+        try {
+            return IdEncoder.encode(AasJson.mapper().writeValueAsString(model));
+        } catch (java.io.IOException e) {
+            throw new AssertionError(e);
+        }
+    }
+
+    private int status(String baseUrl, String path) throws Exception {
+        return http.send(HttpRequest.newBuilder(URI.create(baseUrl + path)).header("Accept", "application/json").GET()
+                        .build(),
+                HttpResponse.BodyHandlers.discarding()).statusCode();
     }
 
     private JsonNode get(String baseUrl, String path) throws Exception {
-        var response = http.send(HttpRequest.newBuilder(URI.create(baseUrl + path)).GET().build(),
-                HttpResponse.BodyHandlers.ofByteArray());
+        // BaSyx answers /serialization without an explicit Accept with 400 or 500
+        var response = http.send(HttpRequest.newBuilder(URI.create(baseUrl + path)).header("Accept",
+                        "application/json").GET().build(), HttpResponse.BodyHandlers.ofByteArray());
         assertThat(response.statusCode()).as(baseUrl + path).isEqualTo(200);
         return AasJson.mapper().readTree(response.body());
     }
@@ -101,6 +141,52 @@ class BasyxComparisonTest {
         assertSameAsBasyx("/submodels/" + FIXTURE + "/submodel-elements/" + path + "/$value", true);
     }
 
+    @ParameterizedTest
+    @ValueSource(strings = {"", "/asset-information", "/submodel-refs"})
+    void shellRepresentationsMatch(String suffix) throws Exception {
+        assertSameAsBasyx("/shells/" + SHELL + suffix, false);
+    }
+
+    @Test
+    void filteredShellListsMatch() throws Exception {
+        var serial = new org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultSpecificAssetId.Builder().name("serial")
+                .value("ComparableShell-sn").build();
+        var global = new org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultSpecificAssetId.Builder()
+                .name("globalAssetId").value("urn:aas-sdk:test:asset:ComparableShell").build();
+        assertSameAsBasyx("/shells?idShort=ComparableShell", false);
+        assertSameAsBasyx("/shells?assetIds=" + base64Json(serial), false);
+        assertSameAsBasyx("/shells?assetIds=" + base64Json(global), false);
+    }
+
+    @Test
+    void conceptDescriptionsAndTheirFiltersMatch() throws Exception {
+        for (var conceptDescription : FixtureConceptDescriptionProvider.all()) {
+            assertSameAsBasyx("/concept-descriptions/" + IdEncoder.encode(conceptDescription.getId()), false);
+        }
+        assertSameAsBasyx("/concept-descriptions", false);
+        assertSameAsBasyx("/concept-descriptions?limit=1", false);
+        assertSameAsBasyx("/concept-descriptions?idShort=Temperature", false);
+        assertSameAsBasyx("/concept-descriptions?isCaseOf=" + base64Json(FixtureConceptDescriptionProvider
+                .globalReference(FixtureConceptDescriptionProvider.TEMPERATURE_IRDI)), false);
+        assertSameAsBasyx("/concept-descriptions?dataSpecificationRef=" + base64Json(FixtureConceptDescriptionProvider
+                .globalReference(FixtureConceptDescriptionProvider.IEC61360)), false);
+    }
+
+    @Test
+    void knownDeviationsFromBasyx() throws Exception {
+        var ours = "http://localhost:" + port + "/v30/tenant-1";
+        var basyx = BASYX.getExternalUrl();
+        for (var path : List.of("/shells/" + SHELL + "/$reference", "/shells/" + SHELL + "/submodels/" + FIXTURE)) {
+            assertThat(status(ours, path)).as(path).isEqualTo(200);
+            assertThat(status(basyx, path)).as(path).isEqualTo(404);
+        }
+        assertThat(status(ours, "/serialization")).isEqualTo(200);
+        assertThat(status(basyx, "/serialization")).isEqualTo(400);
+        var withConceptDescriptions = "/serialization?aasIds=" + SHELL + "&includeConceptDescriptions=true";
+        assertThat(get(ours, withConceptDescriptions).get("conceptDescriptions")).hasSize(2);
+        assertThat(get(basyx, withConceptDescriptions).path("conceptDescriptions")).isEmpty();
+    }
+
     static JsonNode normalise(JsonNode node, boolean valueOnly, String path) {
         return normalise(node, valueOnly, path.endsWith("/submodel-elements"), false);
     }
```

- [ ] **Step 2: Run the tests**

```bash
mvn -B verify -Dgpg.skip=true -pl aas.server/aas.server.spring -am \
    -Dtest='org.eclipse.slm.aas.server.spring.BasyxComparisonTest' -Dsurefire.failIfNoSpecifiedTests=false \
    2>&1 | grep -E 'Tests run: [0-9]+, Failures: [0-9]+, Errors: [0-9]+, Skipped: [0-9]+$|BUILD'
```

Expected: the last `Tests run` line is `Tests run: 28, Failures: 0, Errors: 0, Skipped: 0`, then `BUILD SUCCESS`. (needs Docker; about 20 s with a cached image.) Then run the Spring command of Task 8: the last `Tests run` line is `Tests run: 119, Failures: 0, Errors: 0, Skipped: 0`, then `BUILD SUCCESS`.

- [ ] **Step 3: Commit**

```bash
git add aas.server/aas.server.spring/src/test/java/org/eclipse/slm/aas/server/spring/BasyxComparisonTest.java
git commit -m "test(spring): Compare shells and concept descriptions with BaSyx and record the deviations"
```

### Task 10: Spec notes

Records the phase 3 decisions in the server design (§3.1 provider sketch, §3.3 "Phase 3 decisions", §3.5 builder and URL builders, §5 phase table: XML/AASX serialization moved to phase 4).

**Files:**
- Modify: `docs/superpowers/specs/2026-12-04-aas-server-redesign-design.md`

- [ ] **Step 1: Make the changes**

Apply the patches with `git apply` (or make the same edits by hand) and create the new files exactly as shown.

`docs/superpowers/specs/2026-12-04-aas-server-redesign-design.md` (patch):

````diff
diff --git a/docs/superpowers/specs/2026-12-04-aas-server-redesign-design.md b/docs/superpowers/specs/2026-12-04-aas-server-redesign-design.md
index a103574..db795fd 100644
--- a/docs/superpowers/specs/2026-12-04-aas-server-redesign-design.md
+++ b/docs/superpowers/specs/2026-12-04-aas-server-redesign-design.md
@@ -128,7 +128,8 @@ final class RequestContext { ApiVersion apiVersion(); URI externalBaseUrl();
 interface ShellProvider {
     boolean handles(String shellId);
     Optional<AssetAdministrationShell> getShell(String shellId, RequestContext ctx);
-    Page<AssetAdministrationShell> listShells(ShellFilter filter, PageRequest page, RequestContext ctx);
+    /** Listable sources override this (phase 3: a default, like listSubmodels); otherwise shells are reachable by id. */
+    default Page<AssetAdministrationShell> listShells(ShellFilter filter, PageRequest page, RequestContext ctx) { return Page.empty(); }
     /** Filters the provider applies itself; the SDK applies the others to its results. Same on the other providers. */
     default Set<FilterParameter> supportedFilters() { return Set.of(); }
 }
@@ -150,7 +151,7 @@ interface SubmodelProvider {
 interface ConceptDescriptionProvider {
     boolean handles(String cdId);
     Optional<ConceptDescription> getConceptDescription(String cdId, RequestContext ctx);
-    Page<ConceptDescription> listConceptDescriptions(ConceptDescriptionFilter filter, PageRequest page, RequestContext ctx);
+    default Page<ConceptDescription> listConceptDescriptions(ConceptDescriptionFilter filter, PageRequest page, RequestContext ctx) { return Page.empty(); }
 }
 ```
 
@@ -230,6 +231,17 @@ Phase 2 decisions:
 - **Trailing slash.** A trailing slash on an API path is not claimed; the request falls through to Spring (404 by default).
 - **V3.2 change tracking.** `createdFrom`/`updatedFrom` on `/submodels` and `/submodels/$recent-changes` answer 501 on V3.2 endpoints (older versions ignore unknown parameters). SSP-002 is still announced, because the profile tables follow the IDTA YAML (see the client spec: the GitHub YAML, not SwaggerHub, is the source for the Submodel Repository and Submodel Service profiles).
 
+Phase 3 decisions:
+- **Submodel references of a shell** are merged: the shell's own `submodels`, in their order, then a `ModelReference` (one `Submodel` key) for every id a submodel provider contributes through `submodelIdsOf`, in provider registration order, without duplicates (by the value of a first `Submodel` key). The merged list is what `GET /shells/{id}`, every shell in `GET /shells` and `/serialization`, and `/submodel-refs` return, and what the superpath check uses (stopping at the first match). A failing `submodelIdsOf` follows the `ListErrorPolicy`.
+- **Superpaths** `/shells/{aasId}/submodels/{smId}/…` and `/aas/submodels/{smId}/…`: invalid modifiers are 400 first; then a missing shell or a submodel the shell does not reference is 404; then the submodel reads of phase 2 answer. `date` (V3.2 history) is not defined there and is ignored; `$signed` and `$history` exist only at the top level. The nested modifier differences of the YAML (e.g. `level` on submodel `$reference` in the AAS Service, `extent` on `$path` lists in the AAS Repository) are accepted as their union.
+- **AAS Service form.** `aasServiceForm(boolean)` became `aasService(String shellId)` and `aasService(Function<RequestContext, String>)`: a flag cannot say which shell `/aas` is, SLM's resource types use a fixed id (as `AbstractAasService(aasId)` did), and the function can derive it from base-path variables. The shell comes from the shell providers (`build()` fails without one); `null` or blank is 404. The form is additive: the same endpoint may also serve `/shells` and `/submodels`.
+- **Claims.** `shells`, `aas` and `concept-descriptions` are claimed only if the endpoint serves them (shell providers, AAS Service form, concept description providers), so applications keep those paths otherwise. Overlap detection (`RouteParser.isApiRoot`) knows all API roots regardless.
+- **Shell and concept description resources** accept no `level`/`extent` (400). `GET …/asset-information/thumbnail` is 404 without `defaultThumbnail` and 501 with one until the thumbnail provider of phase 4.
+- **Filters.** `assetIds` is repeatable, each value the Base64URL of one `SpecificAssetId` (a JSON array is accepted too); the name `globalAssetId` matches `assetInformation.globalAssetId`; all given asset ids must match. `isCaseOf` and `dataSpecificationRef` are the Base64URL of a `Reference` and match by type and keys. An undecodable value is 400. V3.2 `createdFrom`/`updatedFrom` on `/shells` and `/concept-descriptions`, `$recent-changes`, `$signed`, `$history` and `/query/*` answer 501.
+- **Paging.** `/shells` and `/concept-descriptions` use the composite cursor of `/submodels` (§3.2); `/submodel-refs` pages the merged list in its order with an offset cursor.
+- **`/description`** announces AAS Repository SSP-002 (shell providers), AAS Service SSP-002 (AAS Service form) and Submodel Repository SSP-002 (submodel providers). The Concept Description Repository has no read profile (only Full SSP-001, Query, Signature), so nothing is announced for it; clients that detect profiles fall back (with `DetectionFallback.FAIL` they refuse) and should be given the API version.
+- **`/serialization`** stays JSON only (XML and AASX answer 501; they need AAS4J's XML serializer and an AASX packager with attachments, which belong to phase 4). Without `aasIds` and `submodelIds` it returns every listable shell and submodel; otherwise exactly the requested ones (unknown is 404). `includeConceptDescriptions` (default `true`) adds every listable concept description. BaSyx m15 answers 400 without ids and never includes concept descriptions.
+
 ### 3.4 Serialisation (AAS4J)
 
 Requirement: every AAS model object is serialised with AAS4J, otherwise the output does not conform to the specification.
@@ -248,7 +260,7 @@ AasEndpoint.builder("/services/offerings/{offeringId}/versions")
         .shells(offeringVersionShells)
         .submodels(softwareNameplate, requirements, remote)
         .conceptDescriptions(cds)
-        .aasServiceForm(false)              // true: single-shell form /aas, /aas/submodels/… (resource types)
+        .aasService("urn:slm:resource-types")  // optional: single-shell form /aas, /aas/submodels/… (resource types)
         .listErrors(ListErrorPolicy.FAIL)   // or SKIP_AND_LOG
         .externalBaseUrl(URI.create("https://slm.example.com/service-management"))   // optional
         .build();
@@ -256,7 +268,7 @@ AasEndpoint.builder("/services/offerings/{offeringId}/versions")
 
 - **Path variables in the base path** are allowed. Their values reach providers through `RequestContext.pathVariables()`.
 - **URL building:**
-  - The endpoint builds URLs with `shellUrl(baseUrl, pathVariables, shellId)`, `submodelUrl(...)` and `superpathSubmodelUrl(...)`.
+  - The endpoint builds URLs with `shellUrl(baseUrl, pathVariables, shellId)`, `submodelUrl(...)`, `superpathSubmodelUrl(...)`, `aasServiceUrl(...)`, `aasServiceSubmodelUrl(...)` and `conceptDescriptionUrl(...)` (each also with a `RequestContext`); a URL of an API the endpoint does not serve throws `IllegalStateException`.
   - Ids are encoded in Base64URL.
   - A missing path variable throws `IllegalArgumentException`, so no URL with a placeholder can leak out.
 - **External base URL:** from the request, honouring `X-Forwarded-*` through Spring's `ForwardedHeaderFilter`, or set per endpoint.
@@ -350,8 +362,8 @@ Every phase is planned, implemented with reviews, merged into `main` with `--no-
 |---|---|
 | 1 | Extract `aas.core` from `aas.clients.core`, switch the clients over, replace `aas.clients.bom` with `aas.bom`. No behaviour change; all client tests stay green. Update `docs/clients/*` (imports, BOM) in the same merge, because SLM is migrating against the snapshot. **Done** (§2.1). |
 | 2 | `aas.server.core` + `aas.server.spring` (foundation): providers, `TypedSubmodelProvider`, `AasEndpoint`, read access to the Submodel Repository (elements, `$value`, `$metadata`, `$reference`, `$path`, `level`/`extent`, paging), errors, `/description`, base-path variables, AAS4J mapper, `RequestContext`, URL building. `/serialization` was pulled forward as JSON of submodels (part of SSP-002, which `/description` announces). **Done** (`docs/superpowers/plans/2026-12-04-server-phase2-core-submodels.md`). |
-| 3 | Shells and concept descriptions, read access: AAS Repository with superpaths, `submodelIdsOf`, `TypedShellProvider`, AAS Service form, Concept Description Repository, `/serialization` with shells, concept descriptions, XML and AASX. `RouteParser.isApiRoot`/`rootSince` must learn `shells`, `aas` and `concept-descriptions`, so that the overlap detection of `AasEndpoint` covers e.g. `/api` vs `/api/shells`. |
-| 4 | Optional capabilities: writing, operations (sync and SDK-provided async), attachments, thumbnails. |
+| 3 | Shells and concept descriptions, read access: AAS Repository with superpaths, `submodelIdsOf`, `TypedShellProvider`, AAS Service form, Concept Description Repository, `/serialization` with shells and concept descriptions (JSON; XML and AASX moved to phase 4). `RouteParser.isApiRoot` knows `shells`, `aas` and `concept-descriptions`, so that the overlap detection of `AasEndpoint` covers e.g. `/api` vs `/api/shells`. Decisions in §3.3. |
+| 4 | Optional capabilities: writing, operations (sync and SDK-provided async), attachments, thumbnails, `/serialization` as XML and AASX. |
 | 5 | `aas.server.remote`: `RemoteSubmodelProvider`, `RegistrySynchronizer`. |
 | 6 | OpenAPI groups. Move `SubmodelUtils` to `aas.model`, delete `aas.repositories` and the `aas.model` types only it used. Docs: `docs/server/README.md`, `docs/server/MIGRATION.md` (with the SLM mapping of §3.9 and the URL changes), `docs/server/MIGRATION-AGENT.md`, root README. |
 
````

- [ ] **Step 2: Run the tests**

```bash
git diff --stat HEAD
```

Expected: only the spec file changed.

- [ ] **Step 3: Commit**

```bash
git add docs/superpowers/specs/2026-12-04-aas-server-redesign-design.md
git commit -m "docs(server): Record the phase 3 decisions in the server design"
```

### Task 11: Final verification

- [ ] **Step 1: Full build**

```bash
mvn -B clean verify -Dgpg.skip=true > /tmp/aas-build.log 2>&1; echo exit=$?
grep -E 'Tests run: [0-9]+, Failures: [0-9]+, Errors: [0-9]+, Skipped: [0-9]+$' /tmp/aas-build.log \
    | awk -F'[:,]' '{t+=$2; f+=$4; e+=$6; s+=$8} END {print "run", t, "failures", f, "errors", e, "skipped", s}'
grep -E 'BUILD|Passed|Reactor Summary' /tmp/aas-build.log
```

Expected (dry run): `exit=0`, `run 1263 failures 0 errors 0 skipped 1`, BOM consumer check `Passed: 1`, `BUILD SUCCESS` (dry run: 4:03 min). Per module: `aas.core` 360, `aas.clients.shell-repository` 31, `aas.server.core` 178, `aas.server.spring` 119; every other module as in the baseline.

- [ ] **Step 2: Check the commits**

```bash
git log --format='%H %s%n%b' main..HEAD | grep -iE 'co-authored|claude|generated with' && echo 'ATTRIBUTION FOUND' || echo 'clean'
git status --short
```

Expected: `clean`; `git status` shows at most the untracked `.claude/` and `docs/superpowers/plans/2026-09-17-aas-operation-invoke.md`.

## Risks and open questions

1. **No Concept Description profile is announced** (Decision 9). Clients that detect profiles fall back, and fall back to V3.2 unless they configure the version. Alternative: announce CD SSP-001 (Full) and answer writes with 501, as BaSyx announces SSP-001; that contradicts "announce only what is served". Decide before SLM uses the CD repository with `detectProfile`.
2. **`/serialization` XML and AASX** were listed for phase 3 in the spec; this plan moves them to phase 4 (Decision 10). The clients' `generateSerialization` with `SerializationFormat.XML`/`AASX` gets 501 until then.
3. **AAS Service form id per request** (Decision 2) replaces `aasServiceForm(boolean)` of the spec; the spec is updated in Task 10. SLM's resource-types endpoint needs a fixed shell id from a shell provider.
4. **Thumbnail** answers 501 while SSP-002 is announced (Decision 6), like the File attachment of phase 2; clients that download thumbnails get `NotImplementedException` until phase 4.
5. **Cross-list cursors** are only rejected through the provider fingerprint: a cursor of `/shells` replayed on `/submodels` passes if both lists have providers of the same class at that index (e.g. one class implementing both SPIs). The result is a wrong page, never data of another tenant; **Resolved after the dry run:** the cursor now carries a list marker (format `3:<list>:...`, `CompositeCursor.SUBMODELS`/`SHELLS`/`CONCEPT_DESCRIPTIONS`), at the cost of invalidating phase 2 cursors.
