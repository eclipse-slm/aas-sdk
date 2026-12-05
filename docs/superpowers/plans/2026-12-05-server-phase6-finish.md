# Server Redesign Phase 6: OpenAPI, Cleanup and Documentation — Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

This plan has two files: this one (context, decisions, Tasks 1 – 5: the code) and `2026-12-05-server-phase6-finish-part-b.md` (Tasks 6 – 10: documentation, final build, open questions). Every task names all files it touches; new files are shown complete, changed files as a `git` patch (apply with `git apply`, or make the same edits by hand: the patches are exact), deletions as `git rm` commands. Code blocks use four backticks, so that Markdown inside can contain three.

**Goal:** Finish the server redesign (spec §5, phase 6): springdoc documents every `AasEndpoint` in its own OpenAPI group with exactly the operations it serves, `SubmodelUtils` moves to `aas.model`, the module `aas.repositories` and the `aas.model` types only it used are deleted, and the server gets its documentation (guide, migration guide, agent instructions, root README).

**Architecture:** The core gets a public, router-derived catalog of served operations (`ServedOperations`, using the same `RouteParser`/`Route.disposition` as request handling); `aas.server.spring` maps it onto swagger models (`openapi.AasOpenApi`, `AasSchemas`) and registers one `GroupedOpenApi` per endpoint bean (`AasOpenApiAutoConfiguration`), with springdoc as an optional dependency. The cleanup deletes a whole module and six classes and touches only build files elsewhere. The documentation is new Markdown under `docs/server/` plus small edits of existing docs.

**Tech Stack:** Java 21, Maven, aas4j 2.0.2; Spring Boot 4.2 / Spring Framework 7; springdoc-openapi 3.2.1 (swagger-core 3.0.0), new; JUnit 5, AssertJ, Spring Boot test (`WebApplicationContextRunner`, `@SpringBootTest`).

**Spec:** `docs/superpowers/specs/2026-12-04-aas-server-redesign-design.md` (§2 module structure, §3.7 Spring adapter / OpenAPI, §3.9 moved and removed types, §5 phase 6 and the SLM URL changes). Previous phase: `docs/superpowers/plans/2026-12-05-server-phase5-remote.md`.

---

## Context for the engineer

### Repository and conventions

- Repo root: `/home/operation/Development/aas-sdk`; root `pom.xml` (groupId `org.eclipse.slm`, version `1.1.0-SNAPSHOT`). Server modules: `aas.server/aas.server.core` (plain Java), `aas.server/aas.server.spring` (Spring MVC adapter), `aas.server/aas.server.remote`. Other modules: `aas.core`, `aas.clients/*`, `aas.model`, `aas.test`, `aas.bom` (no parent; its invoker test `aas.bom/src/it/spring-cloud-consumer` checks the BOM from a consumer's point of view), and, until Task 2, `aas.repositories`.
- Work on the branch `feature/server-phase6` that contains this plan (create it from `main` if it does not exist: `git switch -c feature/server-phase6`). Stay on it.
- **Commit messages must not contain any AI or co-author attribution** (no `Co-Authored-By`, no `Claude-Session`, no "Generated with", no session links). This applies to every commit of this plan, whatever a tool suggests, and must be repeated to any subagent that commits.
- The working tree may contain untracked files that are not part of this work: `.claude/` and `docs/superpowers/plans/2026-09-17-aas-operation-invoke.md`. Never commit them, and do not touch `.claude/worktrees/`. Stage with explicit paths (the commit steps list them); never `git add -A` or `git add .`.
- **Maven.** Every run needs `-Dgpg.skip=true`. Use `verify`, never `install`. `~/.m2` may contain stale `org.eclipse.slm:*:1.1.0-SNAPSHOT` jars (including an old `aas.repositories`): never build a module with `-pl` unless `-am` is given as well. The task commands use `-pl … -am` and restrict the tests with `-Dtest=…` (upstream modules compile but run no tests). With `-q`, Maven prints nothing on success; the test counts are in `<module>/target/surefire-reports/*.txt`. The full build (Task 10, about 5 min) needs Docker.
- Commit style: `feat(model): …`, `refactor(repositories): …`, `feat(server): …`, `feat(spring): …`, `docs(server): …`, `docs: …`.
- Code style as in phases 2 – 5: 4 spaces, lines ≤ 120 characters, `var` where the type is obvious, javadoc on every public type. Public value types are final classes, not records; nested enums are fine.

### Verified facts (checked 2026-12-05)

**Baseline** (`main` = `893730b`, `mvn -B -Dgpg.skip=true clean verify`): BUILD SUCCESS, 1528 tests, 0 failures, 0 errors, 1 skipped (counted from the surefire and failsafe XML reports of all modules).

**Dry run of this plan.** Every file of Tasks 1 – 9 was written exactly as shown here into a throwaway worktree of `893730b` (branch `dry/server-phase6`), one commit per task, and each task's commands were run on that task's state with the results given in the task (the failing runs of the "see it fail" steps included). The final tree was built with `mvn -B -Dgpg.skip=true clean verify` (Task 10). The plan was then checked mechanically: applying every `git rm`, new-file block and patch of Tasks 1 – 9, in order, onto `893730b` gives a tree identical to the dry-run branch.

**`aas.repositories` and `aas.model`** (`grep` over all modules, `.claude/` and `target/` excluded):

- Nothing outside `aas.repositories` imports `org.eclipse.slm.aas.repositories`: `aas.test`, the clients, the server modules and `.github/workflows` (`build.yml`, `publish-snapshot.yml` build the reactor and name no module) are free of it. It is referenced by the root POM (module, `basyx.version`, `swagger.version`, `swagger-annotations` management), `aas.bom/pom.xml`, and the BOM consumer test (`pom.xml`, `verify.groovy`).
- `aas.repositories` uses from `aas.model`: `submodelrepository.exceptions.SubmodelNotFoundException`, `submodelregistry.respones.GetSubmodelDescriptorsResult`, `submodelrepository.responses.SubmodelQueryResult`; these three use `shared.GenericPagedResult`, `shared.PagedResult`, `shared.PagedResultPagingMetadata`, which nothing else uses.
- Other `aas.model` types: `IDTASubmodelTemplates` (constants, used by Eclipse SLM), `shellrepository.exceptions.ShellNotFoundException` (`@ResponseStatus(NOT_FOUND)`, used by Eclipse SLM), `submodelregistry.exceptions.SubmodelDescriptorNotFoundException` (used by nobody, also not by `aas.repositories`).
- `aas.repositories` has 12 tests in four classes; they are its own and are deleted with it.

**Eclipse SLM** (`/home/operation/Development/slm`, read for the migration guide): uses `SubmodelServiceFactory`, `SubmodelRepositoryFactory`, `AbstractSubmodelService`, `AbstractSubmodelRepository` (`addSubmodelServiceFactory("DeviceInfo", …)`, a hand-written merge of remote submodels through the registries), `MultiSubmodelRepositoryHTTPApiController` (`@RequestMapping("/resources/{aasId}/aas")`, `/services/offerings/{serviceOfferingId}/versions/{aasId}/aas`), `AasServiceHTTPApiController` (`/resources/types`, shell id `ResourceTypes`), `AasFactory`, `PathInspector` (in `ResourceTypesAasRegistrar`), `SubmodelUtils`, `SubmodelValueOnly`, `GetSubmodelsValueOnlyResult`, `ShellNotFoundException`; and has its own controller at `/resources/{resourceId}/submodels`.

**springdoc 3.2.1** (in `~/.m2`, for Spring Boot 4.2; swagger-core/-models 3.0.0):

- `springdoc-openapi-starter-common` contains the models (`io.swagger.v3.oas.models.*`), `org.springdoc.core.models.GroupedOpenApi` (`builder().group().displayName().pathsToMatch().addOpenApiMethodFilter().addOpenApiCustomizer().build()`; `build()` requires at least one paths/packages matcher or customizer) and `org.springdoc.core.customizers.OpenApiCustomizer` (`customise(OpenAPI)`); `springdoc-openapi-starter-webmvc-api` adds the MVC endpoints (`/v3/api-docs`, `/v3/api-docs/{group}`, `/v3/api-docs/swagger-config`).
- `org.springdoc.webmvc.core.configuration.MultipleOpenApiSupportConfiguration` (an auto-configuration) creates the group endpoints only under `MultipleOpenApiGroupsCondition`: a `GroupedOpenApi` bean (`@ConditionalOnBean`, evaluated while the configuration is read), or `springdoc.group-configs[0].group`. A bean registered later does not count.
- The models serialize as OpenAPI 3.1 by default (`"openapi": "3.1.0"`); a `Schema` needs `types(Set)` for 3.1 and `type(String)` for 3.0, so the mapping sets both. Default document `/v3/api-docs` of the test application: exactly its three `@GetMapping` controllers; `aasRouterFunction` does not appear (springdoc documents router functions only with `@RouterOperation`).

**Core routing (internal, phases 2 – 5):** `RouteParser.shape(List<String> segments)` returns the `Route` of a path below the base path (or empty); A `Route` is a record of `kind()` (`RouteKind`), `representation()`, `scope()` (`REPOSITORY`, `SHELL` for `/shells/{aasId}/…`, `AAS` for `/aas/…`), the ids and the idShort path; `methods()` lists the methods the specification defines for it and `disposition(String method, Capabilities)` says whether the endpoint serves one (`SERVE`) or answers 501 (`NOT_IMPLEMENTED`); `isList()` marks lists. `Capabilities.of(endpoint)` tells which optional capabilities any provider of the endpoint has. `ModifierRules.parse` validated `level`/`extent` per route and method with a private `check`; Task 3 extracts that table as `allowed(route, method)`. Status rules of phase 4: `POST` 201; `PUT` 204, or 201 from V3.1 if the provider created the resource (not for the shell and the submodels of `/aas`); `invoke-async` 202; `operation-status` 200 or 302.

### Decisions

1. **Move, then delete.** `SubmodelUtils` is copied to `org.eclipse.slm.aas.model` (Task 1) before `aas.repositories` is deleted (Task 2), so each commit builds. Same public members; the class becomes `final` with a private constructor. No deprecated copy stays behind: the module is removed in the same release (1.1.0), and the migration guide names the new import.
2. **Deleted `aas.model` types:** exactly those only `aas.repositories` used, transitively (facts above): `shared.*` (3), `GetSubmodelDescriptorsResult`, `submodelrepository.exceptions.SubmodelNotFoundException`, `submodelrepository.responses.SubmodelQueryResult`. `aas.model` then needs neither `spring-context`, `jakarta.validation-api` nor `swagger-annotations`; `spring-web` stays for `ShellNotFoundException`'s `@ResponseStatus`. The root POM drops `basyx.version`, `swagger.version` and the `swagger-annotations` management (used by `aas.repositories` and `aas.model` only); the BOM consumer check asserts that `aas.repositories` is no longer managed (on the managed artifacts of the effective POM, not on the consumer's own dependencies).
3. **A catalog of served operations in the core** (`org.eclipse.slm.aas.server.core.endpoint.ServedOperations` / `ServedOperation`, public API: "what does this endpoint serve", useful beyond springdoc). It is derived from the router, not written down a second time: templates per API (`/description`, `/serialization`, `/shells…`, `/aas…`, `/submodels…`, `/concept-descriptions…`, the representations and element sub-resources), each shaped by `RouteParser` with placeholder segments, and the methods kept whose disposition is `SERVE`. Thumbnail `GET` (served as 404/501 without a `ThumbnailProvider`) is listed only with one. Query parameters: the list filters of the route, then `limit`/`cursor` for lists, then `level`/`extent` from `ModifierRules.allowed`; `/serialization` has `aasIds`, `submodelIds`, `includeConceptDescriptions`. Payloads name the specification's schemas (`Payload` enum). Statuses: 400, 401, 403, 500 always; 404 if the path names a resource, starts with `/aas` or is `/serialization`; 409 for creating `POST`s and `DELETE …/submodel-refs/{id}`; 413 with a request body; 503 for `invoke-async`; 201/204 for `PUT` as in phase 4. Media types: JSON; octet-stream for attachment and thumbnail downloads; `/serialization` adds XML and AASX if their AAS4J modules are on the class path.
4. **OpenAPI mapping** (`AasOpenApi`, public): `group(endpoint)` is a `GroupedOpenApi` named `aas` plus the base path's segments without braces, joined by `-` (`/resources/{resourceId}` → `aas-resources-resourceId`, `/` → `aas`), display name `AAS <base path> (<version>)`; `pathsToMatch(<base>/**)` plus a method filter that matches nothing keep every controller out, and the customizer replaces the paths with the endpoint's operations and sets `Info` (title with the base path, version `3.2` etc.). `customizer(endpoint)` adds an endpoint to any document without removing anything. Base-path variables are required string path parameters (first, in template order); ids are `format: byte` strings described as Base64URL; repeatable query parameters are arrays with `explode: true`; `limit` has `minimum: 1`; `level`, `extent` are enums. Uploads are `multipart/form-data` with `file` (binary) and, before V3.2, `fileName`. `201`, `202`, `302` have a `Location` header, `503` `Retry-After`; error statuses refer to `Result`. Operation ids: lower-case method plus the path's words (`getResourcesResourceIdAasSubmodelsSubmodelIdentifierValue`), unique per method and path. Tags: the API names of the specification (`Submodel Repository API`, …).
5. **Schemas:** complete for what the SDK itself writes (paging envelopes `Get…Result` with `paging_metadata` and `result`, `PagingMetadata`, `Result`, `Message`, `BaseOperationResult`, `ServiceDescription`); the metamodel types (`AssetAdministrationShell`, `Submodel`, `SubmodelElement`, `SubmodelValue`, `OperationRequest`, `Environment`, …) are named object schemas whose description and `externalDocs` point to the specification, not copies of the IDTA JSON schema (several thousand lines per version that would have to track AAS4J). The names are those of the specification's OpenAPI files, so full schemas can replace the placeholders later without changing a reference (open question 3).
6. **Registration** (`AasOpenApiAutoConfiguration`): servlet web application, `GroupedOpenApi` on the class path, `aas.server.openapi.enabled` (default `true`); `@AutoConfiguration(after = AasServerAutoConfiguration, beforeName = "org.springdoc.webmvc.core.configuration.MultipleOpenApiSupportConfiguration")`. An `ImportBeanDefinitionRegistrar` registers, for every `AasEndpoint` bean definition (`getBeanNamesForType(AasEndpoint.class, true, false)`, no instantiation), a bean definition `aasOpenApiGroup.<endpoint bean name>` whose instance supplier builds the group from the endpoint bean. Only bean definitions are visible at that time, so endpoint beans must come from the application's configuration or an auto-configuration ordered before this one (documented). Existing groups and the default document stay as they are; the AAS paths are not added to the default document (open question 4).
7. **Documentation:** `docs/server/README.md` (guide), `docs/server/MIGRATION.md` (spec §3.9 mapping, corrected for `aasService(...)`; SLM example; the URL changes of spec §5, completed with the service offerings path), `docs/server/MIGRATION-AGENT.md` (agent procedure, like the client one), updates of `docs/clients/MIGRATION.md`, `docs/clients/MIGRATION-AGENT.md`, `docs/clients/README.md` and the root README, and the spec's status and decision notes.

## File structure

```
aas.model/src/main/java/org/eclipse/slm/aas/model/SubmodelUtils.java                (new, Task 1)
aas.model/src/test/java/org/eclipse/slm/aas/model/SubmodelUtilsTest.java            (new, Task 1)
aas.model/src/main/java/org/eclipse/slm/aas/model/{shared,submodelrepository,
    submodelregistry/respones}/…                                                    (deleted, Task 2)
aas.model/pom.xml, pom.xml, aas.bom/pom.xml, aas.bom/src/it/spring-cloud-consumer/{pom.xml,verify.groovy},
README.md, docs/clients/README.md                                                   (Task 2)
aas.repositories/                                                                   (deleted, Task 2)
aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/
    endpoint/ServedOperation.java, endpoint/ServedOperations.java                    (new, Task 3)
    internal/routing/RouteParser.java, internal/routing/ModifierRules.java,
    handler/AasEndpointHandler.java                                                  (refactored, Task 3)
aas.server/aas.server.core/src/test/java/…/endpoint/ServedOperationsTest.java       (new, Task 3)
aas.server/aas.server.spring/pom.xml, pom.xml                                       (springdoc, Task 4)
aas.server/aas.server.spring/src/main/java/org/eclipse/slm/aas/server/spring/openapi/
    AasSchemas.java, AasOpenApi.java                                                 (new, Task 4)
    AasOpenApiAutoConfiguration.java                                                 (new, Task 5)
aas.server/aas.server.spring/src/main/resources/META-INF/spring/
    org.springframework.boot.autoconfigure.AutoConfiguration.imports                 (Task 5)
aas.server/aas.server.spring/src/test/java/org/eclipse/slm/aas/server/spring/openapi/
    AasOpenApiTest.java (Task 4), AasOpenApiAutoConfigurationTest.java, OpenApiHttpTest.java (Task 5)
docs/server/README.md (Task 6), docs/server/MIGRATION.md (Task 7), docs/server/MIGRATION-AGENT.md (Task 8)
docs/clients/MIGRATION.md, docs/clients/MIGRATION-AGENT.md (Task 8)
README.md, docs/superpowers/specs/2026-12-04-aas-server-redesign-design.md (Task 9)
```

## Tasks

### Task 1: Move `SubmodelUtils` to `aas.model`

**Files:**
- Create: `aas.model/src/main/java/org/eclipse/slm/aas/model/SubmodelUtils.java`
- Test: `aas.model/src/test/java/org/eclipse/slm/aas/model/SubmodelUtilsTest.java`

`aas.repositories` still exists after this task (Task 2 deletes it); its own `SubmodelUtils` stays until then, so both compile side by side for one commit. The new class has the same public members; it becomes `final` with a private constructor (it only has static members).

- [ ] **Step 1: Write the failing test**

Create `aas.model/src/test/java/org/eclipse/slm/aas/model/SubmodelUtilsTest.java`:

````java
package org.eclipse.slm.aas.model;

import org.eclipse.digitaltwin.aas4j.v3.model.DataTypeDefXsd;
import org.eclipse.digitaltwin.aas4j.v3.model.KeyTypes;
import org.eclipse.digitaltwin.aas4j.v3.model.QualifierKind;
import org.eclipse.digitaltwin.aas4j.v3.model.ReferenceTypes;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class SubmodelUtilsTest {

    @Test
    void generatesAnExternalSemanticIdWithOneGlobalReferenceKey() {
        var semanticId = SubmodelUtils.generateSemanticId("https://admin-shell.io/idta/SoftwareNameplate/1/0");

        assertThat(semanticId.getType()).isEqualTo(ReferenceTypes.EXTERNAL_REFERENCE);
        assertThat(semanticId.getKeys()).singleElement().satisfies(key -> {
            assertThat(key.getType()).isEqualTo(KeyTypes.GLOBAL_REFERENCE);
            assertThat(key.getValue()).isEqualTo("https://admin-shell.io/idta/SoftwareNameplate/1/0");
        });
    }

    @Test
    void generatesLangStringsAndAMutableEnglishDescription() {
        var langString = SubmodelUtils.generateLangString("de", "Typenschild");
        assertThat(langString.getLanguage()).isEqualTo("de");
        assertThat(langString.getText()).isEqualTo("Typenschild");

        var description = SubmodelUtils.generateEnglishDescription("Nameplate");
        assertThat(description).singleElement().satisfies(text -> {
            assertThat(text.getLanguage()).isEqualTo("en");
            assertThat(text.getText()).isEqualTo("Nameplate");
        });
        description.add(SubmodelUtils.generateLangString("de", "Typenschild"));
        assertThat(description).hasSize(2);
    }

    @Test
    void keepsTheMultiplicityQualifiersAndCategories() {
        assertThat(SubmodelUtils.QUALIFIER_ZERO_TO_ONE.getKind()).isEqualTo(QualifierKind.CONCEPT_QUALIFIER);
        assertThat(SubmodelUtils.QUALIFIER_ZERO_TO_ONE.getType()).isEqualTo("Multiplicity");
        assertThat(SubmodelUtils.QUALIFIER_ZERO_TO_ONE.getValueType()).isEqualTo(DataTypeDefXsd.STRING);
        assertThat(SubmodelUtils.QUALIFIER_ZERO_TO_ONE.getValue()).isEqualTo("ZeroToOne");
        assertThat(SubmodelUtils.QUALIFIER_ONE.getValue()).isEqualTo("One");
        assertThat(SubmodelUtils.CATEGORY_CONSTANT).isEqualTo("CONSTANT");
        assertThat(SubmodelUtils.CATEGORY_PARAMETER).isEqualTo("PARAMETER");
    }
}
````

- [ ] **Step 2: Run it and see it fail**

````bash
mvn -B -q -Dgpg.skip=true -pl aas.model -am verify -Dtest=SubmodelUtilsTest -Dsurefire.failIfNoSpecifiedTests=false
````

Expected: `COMPILATION ERROR` … `cannot find symbol` … `class SubmodelUtils` in `SubmodelUtilsTest.java`.

- [ ] **Step 3: Write the class**

Create `aas.model/src/main/java/org/eclipse/slm/aas/model/SubmodelUtils.java`:

````java
package org.eclipse.slm.aas.model;

import org.eclipse.digitaltwin.aas4j.v3.model.DataTypeDefXsd;
import org.eclipse.digitaltwin.aas4j.v3.model.KeyTypes;
import org.eclipse.digitaltwin.aas4j.v3.model.LangStringTextType;
import org.eclipse.digitaltwin.aas4j.v3.model.Qualifier;
import org.eclipse.digitaltwin.aas4j.v3.model.QualifierKind;
import org.eclipse.digitaltwin.aas4j.v3.model.Reference;
import org.eclipse.digitaltwin.aas4j.v3.model.ReferenceTypes;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultKey;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultLangStringTextType;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultQualifier;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultReference;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Helpers to build submodels with AAS4J: semantic ids, language strings, multiplicity qualifiers and categories.
 *
 * <p>Moved here from {@code org.eclipse.slm.aas.repositories.submodels.SubmodelUtils} of the removed
 * {@code aas.repositories} module; the members are unchanged. The qualifiers are shared AAS4J objects: copy them
 * before changing them.
 */
public final class SubmodelUtils {

    /** The multiplicity qualifier {@code ZeroToOne} of the IDTA submodel templates. */
    public final static Qualifier QUALIFIER_ZERO_TO_ONE = new DefaultQualifier.Builder()
            .kind(QualifierKind.CONCEPT_QUALIFIER)
            .type("Multiplicity")
            .valueType(DataTypeDefXsd.STRING)
            .value("ZeroToOne")
            .build();

    /** The multiplicity qualifier {@code One} of the IDTA submodel templates. */
    public final static Qualifier QUALIFIER_ONE = new DefaultQualifier.Builder()
            .kind(QualifierKind.CONCEPT_QUALIFIER)
            .type("Multiplicity")
            .valueType(DataTypeDefXsd.STRING)
            .value("One")
            .build();

    public final static String CATEGORY_CONSTANT = "CONSTANT";
    public final static String CATEGORY_PARAMETER = "PARAMETER";

    private SubmodelUtils() {
    }

    /** An external reference with one {@code GlobalReference} key of the value. */
    public static Reference generateSemanticId(String value) {
        return new DefaultReference.Builder()
                .type(ReferenceTypes.EXTERNAL_REFERENCE)
                .keys(new DefaultKey.Builder()
                        .type(KeyTypes.GLOBAL_REFERENCE)
                        .value(value)
                        .build())
                .build();
    }

    public static LangStringTextType generateLangString(String language, String text) {
        return new DefaultLangStringTextType.Builder().language(language).text(text).build();
    }

    /** A mutable list with one English language string. */
    public static List<LangStringTextType> generateEnglishDescription(String text) {
        return new ArrayList<>(Collections.singletonList(SubmodelUtils.generateLangString("en", text)));
    }
}
````

- [ ] **Step 4: Run the test**

````bash
mvn -B -q -Dgpg.skip=true -pl aas.model -am verify -Dtest=SubmodelUtilsTest -Dsurefire.failIfNoSpecifiedTests=false
````

Expected: `Tests run: 3, Failures: 0, Errors: 0, Skipped: 0` in `aas.model/target/surefire-reports/org.eclipse.slm.aas.model.SubmodelUtilsTest.txt` (with `-q` Maven prints nothing on success).

- [ ] **Step 5: Commit**

````bash
git add aas.model/src/main/java/org/eclipse/slm/aas/model/SubmodelUtils.java \
    aas.model/src/test/java/org/eclipse/slm/aas/model/SubmodelUtilsTest.java
git commit -m "feat(model): Move SubmodelUtils from aas.repositories to aas.model"
````


### Task 2: Remove `aas.repositories` and the `aas.model` types only it used

**Files:**
- Delete: `aas.repositories/` (the whole module: 33 main and 4 test classes, `pom.xml`)
- Delete: `aas.model/src/main/java/org/eclipse/slm/aas/model/shared/GenericPagedResult.java`
- Delete: `aas.model/src/main/java/org/eclipse/slm/aas/model/shared/PagedResult.java`
- Delete: `aas.model/src/main/java/org/eclipse/slm/aas/model/shared/PagedResultPagingMetadata.java`
- Delete: `aas.model/src/main/java/org/eclipse/slm/aas/model/submodelregistry/respones/GetSubmodelDescriptorsResult.java`
- Delete: `aas.model/src/main/java/org/eclipse/slm/aas/model/submodelrepository/exceptions/SubmodelNotFoundException.java`
- Delete: `aas.model/src/main/java/org/eclipse/slm/aas/model/submodelrepository/responses/SubmodelQueryResult.java`
- Modify: `README.md`
- Modify: `aas.bom/pom.xml`
- Modify: `aas.bom/src/it/spring-cloud-consumer/pom.xml`
- Modify: `aas.bom/src/it/spring-cloud-consumer/verify.groovy`
- Modify: `aas.model/pom.xml`
- Modify: `docs/clients/README.md`
- Modify: `pom.xml`

No new code, so no failing test first: the check is that the reactor and the BOM consumer build without the module, and that nothing references it any more. The 12 tests of `aas.repositories` (`AasServiceHTTPApiControllerInvokeOperationTests` 3, `MultiSubmodelRepositoryHTTPApiControllerInvokeOperationTests` 4, `AbstractSubmodelRepositoryInvokeOperationTests` 4, `AbstractSubmodelServiceInvokeOperationTests` 1) go with it; nothing else tested the deleted types.

Why exactly these `aas.model` types (Decision 2): `aas.repositories` imported `SubmodelNotFoundException`, `GetSubmodelDescriptorsResult` and `SubmodelQueryResult`; the three `shared.*` types are used only by those. `IDTASubmodelTemplates` and `SubmodelUtils` are API; `ShellNotFoundException` is used by Eclipse SLM; `SubmodelDescriptorNotFoundException` was never used by `aas.repositories`, so it is out of scope (open question 1).

- [ ] **Step 1: Confirm that nothing outside the module uses it**

````bash
grep -rln --include=*.java --include=pom.xml --include=*.groovy --include=*.yml -E 'aas\.repositories|org\.eclipse\.slm\.aas\.model\.(shared|submodelrepository|submodelregistry\.respones)' . | grep -v -E '^\./(aas\.repositories|\.claude)/' | grep -v '/target/'
````

Expected: only the files this task changes — `pom.xml`, `aas.bom/pom.xml`, `aas.bom/src/it/spring-cloud-consumer/pom.xml`, `aas.bom/src/it/spring-cloud-consumer/verify.groovy` and the six `aas.model` classes listed above (which only refer to each other). `.github/workflows` builds the reactor and names no module; `aas.test` does not use it.

- [ ] **Step 2: Delete the module and the types**

````bash
git rm -r -q aas.repositories
git rm -q aas.model/src/main/java/org/eclipse/slm/aas/model/shared/GenericPagedResult.java
git rm -q aas.model/src/main/java/org/eclipse/slm/aas/model/shared/PagedResult.java
git rm -q aas.model/src/main/java/org/eclipse/slm/aas/model/shared/PagedResultPagingMetadata.java
git rm -q aas.model/src/main/java/org/eclipse/slm/aas/model/submodelregistry/respones/GetSubmodelDescriptorsResult.java
git rm -q aas.model/src/main/java/org/eclipse/slm/aas/model/submodelrepository/exceptions/SubmodelNotFoundException.java
git rm -q aas.model/src/main/java/org/eclipse/slm/aas/model/submodelrepository/responses/SubmodelQueryResult.java
````

- [ ] **Step 3: Update the POMs, the BOM consumer check and the module lists**

The root POM loses the module and the properties only it used (`basyx.version`, `swagger.version`, the `swagger-annotations` management); `aas.model` loses `spring-context`, `jakarta.validation-api` and `swagger-annotations` (only the deleted types used them; `spring-web` stays for `@ResponseStatus` of `ShellNotFoundException`). The BOM consumer check now asserts on the *managed* artifacts of the effective POM that `aas.repositories` is gone.

Apply this patch to `README.md`, `aas.bom/pom.xml`, `aas.bom/src/it/spring-cloud-consumer/pom.xml`, `aas.bom/src/it/spring-cloud-consumer/verify.groovy`, `aas.model/pom.xml`, `docs/clients/README.md`, `pom.xml` (`git apply`):

````diff
diff --git a/README.md b/README.md
index 5f3c20359ca4f6cf1a4b93d92b87df85d2764eca..ca98cc19a25c5ca2a26f1d6305a35c189d106fd4 100644
--- a/README.md
+++ b/README.md
@@ -5,8 +5,7 @@ Java SDK for working with Asset Administration Shell (AAS).
 ## Modules
 
 - `aas.core` – Specification layer shared by the clients and the server: API versions, profiles, ValueOnly, AAS JSON, paging, modifiers, results; no HTTP stack.
-- `aas.model` – Shared model classes for working with AAS.
-- `aas.repositories` – Reusable components to implement AAS repositories.
+- `aas.model` – Helpers and constants for building AAS models (`SubmodelUtils`, `IDTASubmodelTemplates`).
 - `aas.clients/` – Clients for the AAS HTTP APIs (IDTA-01002 Part 2), one module per service, with the parent POM `aas.clients.parent`:
   - `aas.clients.core` – shared client configuration, exceptions, HTTP transport and authentication, on top of `aas.core`;
   - `aas.clients.submodel-service`, `aas.clients.shell-service`;
@@ -14,7 +13,7 @@ Java SDK for working with Asset Administration Shell (AAS).
   - `aas.clients.submodel-registry`, `aas.clients.shell-registry`, `aas.clients.discovery`;
   - `aas.clients.aasx-file`, `aas.clients.concept-description-repository`.
 - `aas.test` – Testcontainers for Eclipse BaSyx, used by the tests.
-- `aas.bom` – BOM for `aas.core`, the clients, `aas.model` and `aas.repositories`, and the Feign, HttpClient 5 and AAS4J versions they need.
+- `aas.bom` – BOM for `aas.core`, the clients, the server modules and `aas.model`, and the Feign, HttpClient 5 and AAS4J versions they need.
 
 ## Clients
 
diff --git a/aas.bom/pom.xml b/aas.bom/pom.xml
index 768fb1c31dcd0202d7a0425224c8176a7db1915c..5ae760fa6f1620cb8e892a63e470a69869478b8f 100644
--- a/aas.bom/pom.xml
+++ b/aas.bom/pom.xml
@@ -15,7 +15,7 @@
     <packaging>pom</packaging>
 
     <name>Eclipse SLM AAS SDK - BOM</name>
-    <description>Bill of materials for the AAS SDK modules (core, clients, server, model, repositories), including the Feign, HttpClient 5 and AAS4J versions they need.</description>
+    <description>Bill of materials for the AAS SDK modules (core, clients, server, model), including the Feign, HttpClient 5 and AAS4J versions they need.</description>
     <url>https://github.com/eclipse-slm/aas-sdk</url>
 
     <licenses>
@@ -117,17 +117,12 @@
                 <artifactId>aas.clients.concept-description-repository</artifactId>
                 <version>${project.version}</version>
             </dependency>
-            <!-- AAS SDK: model and (until the server modules replace it) repositories -->
+            <!-- AAS SDK: model -->
             <dependency>
                 <groupId>org.eclipse.slm</groupId>
                 <artifactId>aas.model</artifactId>
                 <version>${project.version}</version>
             </dependency>
-            <dependency>
-                <groupId>org.eclipse.slm</groupId>
-                <artifactId>aas.repositories</artifactId>
-                <version>${project.version}</version>
-            </dependency>
             <!-- AAS SDK: server -->
             <dependency>
                 <groupId>org.eclipse.slm</groupId>
diff --git a/aas.bom/src/it/spring-cloud-consumer/pom.xml b/aas.bom/src/it/spring-cloud-consumer/pom.xml
index d1bcc41d005e6450845fa2128e129e02a87fc587..962cc61ea2981aa171d9ee0e1583d98e93027ac8 100644
--- a/aas.bom/src/it/spring-cloud-consumer/pom.xml
+++ b/aas.bom/src/it/spring-cloud-consumer/pom.xml
@@ -86,10 +86,6 @@
             <groupId>org.eclipse.slm</groupId>
             <artifactId>aas.model</artifactId>
         </dependency>
-        <dependency>
-            <groupId>org.eclipse.slm</groupId>
-            <artifactId>aas.repositories</artifactId>
-        </dependency>
         <dependency>
             <groupId>org.eclipse.slm</groupId>
             <artifactId>aas.server.core</artifactId>
diff --git a/aas.bom/src/it/spring-cloud-consumer/verify.groovy b/aas.bom/src/it/spring-cloud-consumer/verify.groovy
index 3284723f33ec7134e19cd681aa02ec2ae8b07464..c1a778852600020a5f3cc51e21dd279d6910efa1 100644
--- a/aas.bom/src/it/spring-cloud-consumer/verify.groovy
+++ b/aas.bom/src/it/spring-cloud-consumer/verify.groovy
@@ -7,14 +7,16 @@ println "Managed versions: ${versions}"
 def expect = { artifact, expected ->
     assert versions[artifact] == expected : "${artifact}: expected ${expected}, got ${versions[artifact]}"
 }
-// All SDK artifacts the BOM manages: aas.core, the ten aas.clients.* modules, aas.model, aas.repositories and the
-// three aas.server.* modules
-def sdkArtifacts = ['aas.core', 'aas.model', 'aas.repositories', 'aas.server.core', 'aas.server.spring',
-        'aas.server.remote'] + [
+// All SDK artifacts the BOM manages: aas.core, the ten aas.clients.* modules, aas.model and the three aas.server.*
+// modules (aas.repositories was removed in 1.1.0 and must not be managed any more)
+def sdkArtifacts = ['aas.core', 'aas.model', 'aas.server.core', 'aas.server.spring', 'aas.server.remote'] + [
         'core', 'submodel-registry', 'shell-registry', 'discovery', 'submodel-service', 'shell-service',
         'submodel-repository', 'shell-repository', 'aasx-file', 'concept-description-repository'].collect { 'aas.clients.' + it }
-assert sdkArtifacts.size() == 16
+assert sdkArtifacts.size() == 15
 sdkArtifacts.each { expect(it, bomVersion) }
+def managed = pom.dependencyManagement.dependencies.dependency.collect { it.artifactId.text() }
+assert managed.contains('aas.server.core') : 'the effective POM lists no managed SDK artifacts'
+assert !managed.contains('aas.repositories') : 'aas.repositories is still managed'
 ['feign-core', 'feign-jackson', 'feign-slf4j', 'feign-hc5', 'feign-form'].each { expect(it, feignVersion) }
 expect('aas4j-dataformat-json', aas4jVersion)
 expect('httpclient5', httpclient5Version)
diff --git a/aas.model/pom.xml b/aas.model/pom.xml
index ef48e564e7f9be2658f2fafea99fc515e5192a5a..12aeaf083a7b04a7131f453f61ae67ea99302c0d 100644
--- a/aas.model/pom.xml
+++ b/aas.model/pom.xml
@@ -14,28 +14,14 @@
     <packaging>jar</packaging>
 
     <name>Eclipse SLM AAS SDK Model</name>
-    <description>Shared model classes for Asset Administration Shell.</description>
+    <description>Helpers and constants for building Asset Administration Shell models: SubmodelUtils, IDTASubmodelTemplates.</description>
 
     <dependencies>
-        <!-- Spring !-->
+        <!-- Spring: @ResponseStatus of the remaining exceptions !-->
         <dependency>
             <groupId>org.springframework</groupId>
             <artifactId>spring-web</artifactId>
         </dependency>
-        <dependency>
-            <groupId>org.springframework</groupId>
-            <artifactId>spring-context</artifactId>
-        </dependency>
-        <!-- Jakarta !-->
-        <dependency>
-            <groupId>jakarta.validation</groupId>
-            <artifactId>jakarta.validation-api</artifactId>
-        </dependency>
-        <!-- OpenAPI !-->
-        <dependency>
-            <groupId>io.swagger.core.v3</groupId>
-            <artifactId>swagger-annotations</artifactId>
-        </dependency>
         <!-- AAS !-->
         <dependency>
             <groupId>org.eclipse.digitaltwin.aas4j</groupId>
diff --git a/docs/clients/README.md b/docs/clients/README.md
index 3922c892e8873264113a792682b24e837a1f8d19..676485b47382b3df5535a75c9d0d7b4287537f6c 100644
--- a/docs/clients/README.md
+++ b/docs/clients/README.md
@@ -88,7 +88,7 @@ Import the BOM `aas.bom` and declare the client modules without versions:
 
 The BOM manages:
 
-- `aas.core`, the ten client modules, `aas.model` and `aas.repositories`;
+- `aas.core`, the ten client modules, the three server modules (`aas.server.core`, `aas.server.spring`, `aas.server.remote`) and `aas.model`;
 - Feign 13.19 (`feign-core`, `feign-jackson`, `feign-slf4j`, `feign-hc5`, `feign-form`);
 - Apache HttpClient 5 (`httpclient5` 5.6.5, `httpcore5` and `httpcore5-h2` 5.4.4); the clients need 5.4 or later;
 - AAS4J 2.0.2 (`aas4j-model`, `aas4j-dataformat-core`, `aas4j-dataformat-json`).
diff --git a/pom.xml b/pom.xml
index a888031a4663821e6bc599af8fa8d22c82840168..c6b00a90237a1555abc241196e3c5d30bcc65f73 100644
--- a/pom.xml
+++ b/pom.xml
@@ -56,7 +56,6 @@
         <module>aas.core</module>
         <module>aas.clients</module>
         <module>aas.model</module>
-        <module>aas.repositories</module>
         <module>aas.test</module>
         <module>aas.server</module>
         <module>aas.bom</module>
@@ -77,10 +76,8 @@
 
         <spring.boot.version>4.2.0</spring.boot.version>
         <spring-cloud.version>2026.0.0</spring-cloud.version>
-        <basyx.version>2.0.0-milestone-15</basyx.version>
         <aas.aas4j.version>2.0.2</aas.aas4j.version>
         <feign.version>13.19</feign.version>
-        <swagger.version>2.2.22</swagger.version>
         <testcontainers.version>1.21.4</testcontainers.version>
         <assertj.version>3.27.7</assertj.version>
         <wiremock.version>3.13.2</wiremock.version>
@@ -129,12 +126,6 @@
                 <artifactId>feign-form</artifactId>
                 <version>${feign.version}</version>
             </dependency>
-            <!-- OpenAPI !-->
-            <dependency>
-                <groupId>io.swagger.core.v3</groupId>
-                <artifactId>swagger-annotations</artifactId>
-                <version>${swagger.version}</version>
-            </dependency>
             <!-- AAS !-->
             <dependency>
                 <groupId>org.eclipse.digitaltwin.aas4j</groupId>
````

- [ ] **Step 4: Build the changed modules and the BOM consumer**

````bash
mvn -B -q -Dgpg.skip=true -pl aas.model,aas.bom -am verify
test ! -e aas.repositories && echo gone
````

Expected: no output from Maven (success; the invoker test `spring-cloud-consumer` of `aas.bom` runs and passes), then `gone`. `aas.model` has 4 tests (1 before plus 3 of Task 1).

- [ ] **Step 5: Commit**

`git rm` has staged the deletions already.

````bash
git add pom.xml \
    aas.model/pom.xml \
    aas.bom/pom.xml \
    aas.bom/src/it/spring-cloud-consumer/pom.xml \
    aas.bom/src/it/spring-cloud-consumer/verify.groovy \
    README.md \
    docs/clients/README.md
git commit -m "refactor(repositories): Remove aas.repositories and the aas.model types only it used"
````


### Task 3: List the operations an endpoint serves (`ServedOperations`)

**Files:**
- Create: `aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/endpoint/ServedOperation.java`
- Create: `aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/endpoint/ServedOperations.java`
- Modify: `aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/routing/RouteParser.java`
- Modify: `aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/routing/ModifierRules.java`
- Modify: `aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/handler/AasEndpointHandler.java`
- Test: `aas.server/aas.server.core/src/test/java/org/eclipse/slm/aas/server/core/endpoint/ServedOperationsTest.java`

The OpenAPI documents (Tasks 4 – 5) must show exactly what the router serves (spec §3.7). Instead of a second description of the routes, the core gets a public catalog computed from the router itself (Decision 3): `ServedOperations.of(endpoint)` enumerates the path templates of every API, asks `RouteParser.shape(...)` for the route of each and keeps the methods whose `Route.disposition(method, capabilities)` is `SERVE` — the same check request handling makes. `level`/`extent` come from `ModifierRules.allowed(route, method)`, newly extracted from `ModifierRules.parse`. `RouteParser.of(endpoint)` moves the construction of the parser (with the APIs the endpoint serves) out of `AasEndpointHandler`, so both use the same one. The last test sends every listed operation through `AasEndpointHandler` and expects neither 405 nor 501: catalog and router cannot drift apart.

- [ ] **Step 1: Write the failing test**

Create `aas.server/aas.server.core/src/test/java/org/eclipse/slm/aas/server/core/endpoint/ServedOperationsTest.java`:

````java
package org.eclipse.slm.aas.server.core.endpoint;

import org.eclipse.slm.aas.core.id.IdEncoder;
import org.eclipse.slm.aas.core.version.ApiVersion;
import org.eclipse.slm.aas.server.core.endpoint.ServedOperation.Api;
import org.eclipse.slm.aas.server.core.endpoint.ServedOperation.Parameter;
import org.eclipse.slm.aas.server.core.endpoint.ServedOperation.Payload;
import org.eclipse.slm.aas.server.core.handler.AasEndpointHandler;
import org.eclipse.slm.aas.server.core.http.AasRequest;
import org.eclipse.slm.aas.server.core.testing.MemoryProviders;
import org.eclipse.slm.aas.server.core.testing.TestProviders;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class ServedOperationsTest {

    private static final String SUBMODEL = "/submodels/{submodelIdentifier}";
    private static final String ELEMENT = SUBMODEL + "/submodel-elements/{idShortPath}";

    private static List<String> names(AasEndpoint endpoint) {
        return ServedOperations.of(endpoint).stream().map(ServedOperation::toString).toList();
    }

    private static ServedOperation find(AasEndpoint endpoint, String method, String path) {
        return ServedOperations.of(endpoint).stream()
                .filter(o -> o.method().equals(method) && o.path().equals(path)).findFirst()
                .orElseThrow(() -> new AssertionError(method + " " + path + " not served: " + names(endpoint)));
    }

    private static AasEndpoint full(ApiVersion version) {
        return AasEndpoint.builder("/api/{tenant}").apiVersion(version)
                .shells(new MemoryProviders.Shells("urn:aas:"))
                .submodels(new MemoryProviders.Full("urn:sm:", (operation, request) -> null))
                .conceptDescriptions(new MemoryProviders.ConceptDescriptions("urn:cd:"))
                .aasService("urn:aas:1").build();
    }

    @Test
    void aReadOnlySubmodelEndpointServesTheReadsOfTheSubmodelRepositoryOnly() {
        var endpoint = AasEndpoint.builder("/api").submodels(new TestProviders.Fixed()).build();

        assertThat(names(endpoint)).contains("GET /description", "GET /serialization", "GET /submodels",
                "GET /submodels/$metadata", "GET /submodels/$value", "GET /submodels/$reference", "GET /submodels/$path",
                "GET " + SUBMODEL, "GET " + SUBMODEL + "/$value", "GET " + SUBMODEL + "/submodel-elements",
                "GET " + ELEMENT, "GET " + ELEMENT + "/$path", "GET " + ELEMENT + "/attachment");
        assertThat(ServedOperations.of(endpoint)).allSatisfy(operation -> {
            assertThat(operation.method()).isEqualTo("GET");
            assertThat(operation.path()).doesNotStartWith("/shells").doesNotStartWith("/aas")
                    .doesNotStartWith("/concept-descriptions").doesNotContain("invoke").doesNotContain("operation-")
                    .doesNotContain("$signed").doesNotContain("$history").doesNotContain("$recent-changes");
        });
        assertThat(ServedOperations.of(endpoint)).extracting(ServedOperation::toString).doesNotHaveDuplicates();
    }

    @Test
    void listsHaveTheirFiltersPagingAndTheModifiersOfTheRepresentation() {
        var endpoint = AasEndpoint.builder("/api").submodels(new TestProviders.Fixed()).build();

        var list = find(endpoint, "GET", "/submodels");
        assertThat(list.api()).isEqualTo(Api.SUBMODEL_REPOSITORY);
        assertThat(list.pathParameters()).isEmpty();
        assertThat(list.queryParameters()).containsExactly(Parameter.SEMANTIC_ID, Parameter.ID_SHORT, Parameter.LIMIT,
                Parameter.CURSOR, Parameter.LEVEL, Parameter.EXTENT);
        assertThat(list.responseBody()).contains(Payload.SUBMODEL_PAGE);
        assertThat(list.responseMediaTypes()).containsExactly("application/json");
        assertThat(list.statuses()).containsExactly(200, 400, 401, 403, 500);

        assertThat(find(endpoint, "GET", "/submodels/$reference").queryParameters()).containsExactly(
                Parameter.SEMANTIC_ID, Parameter.ID_SHORT, Parameter.LIMIT, Parameter.CURSOR, Parameter.LEVEL_CORE);
        var metadata = find(endpoint, "GET", SUBMODEL + "/$metadata");
        assertThat(metadata.queryParameters()).isEmpty();
        assertThat(metadata.pathParameters()).containsExactly("submodelIdentifier");
        assertThat(metadata.responseBody()).contains(Payload.SUBMODEL_METADATA);
        assertThat(metadata.statuses()).containsExactly(200, 400, 401, 403, 404, 500);
        var value = find(endpoint, "GET", ELEMENT + "/$value");
        assertThat(value.pathParameters()).containsExactly("submodelIdentifier", "idShortPath");
        assertThat(value.queryParameters()).containsExactly(Parameter.LEVEL, Parameter.EXTENT);
        assertThat(value.responseBody()).contains(Payload.SUBMODEL_ELEMENT_VALUE);
        assertThat(find(endpoint, "GET", ELEMENT + "/attachment").responseMediaTypes())
                .containsExactly("application/octet-stream");
    }

    @Test
    void theCapabilitiesOfTheProvidersAddTheirWritesOperationsAndAttachments() {
        var endpoint = full(ApiVersion.V3_2);

        assertThat(names(endpoint)).contains("POST /shells", "PUT /shells/{aasIdentifier}",
                "DELETE /shells/{aasIdentifier}", "PUT /shells/{aasIdentifier}/asset-information",
                "GET /shells/{aasIdentifier}/asset-information/thumbnail",
                "PUT /shells/{aasIdentifier}/asset-information/thumbnail",
                "POST /shells/{aasIdentifier}/submodel-refs",
                "DELETE /shells/{aasIdentifier}/submodel-refs/{submodelIdentifier}",
                "DELETE /shells/{aasIdentifier}/submodels/{submodelIdentifier}", "PUT /aas", "POST /submodels",
                "PUT " + SUBMODEL, "PATCH " + SUBMODEL, "PATCH " + SUBMODEL + "/$metadata", "PATCH " + SUBMODEL + "/$value",
                "DELETE " + SUBMODEL, "POST " + SUBMODEL + "/submodel-elements", "POST " + ELEMENT, "PUT " + ELEMENT,
                "PUT " + ELEMENT + "/attachment", "DELETE " + ELEMENT + "/attachment", "POST " + ELEMENT + "/invoke",
                "POST " + ELEMENT + "/invoke/$value", "POST " + ELEMENT + "/invoke-async",
                "GET " + ELEMENT + "/operation-status/{handleId}", "GET " + ELEMENT + "/operation-results/{handleId}/$value",
                "POST /concept-descriptions", "PUT /concept-descriptions/{cdIdentifier}",
                "DELETE /concept-descriptions/{cdIdentifier}");
        assertThat(names(endpoint)).doesNotContain("DELETE /aas", "PATCH /shells/{aasIdentifier}",
                "PUT " + SUBMODEL + "/$value");

        var post = find(endpoint, "POST", "/submodels");
        assertThat(post.requestBody()).contains(Payload.SUBMODEL);
        assertThat(post.responseBody()).contains(Payload.SUBMODEL);
        assertThat(post.statuses()).containsExactly(201, 400, 401, 403, 409, 413, 500);
        assertThat(find(endpoint, "PATCH", ELEMENT + "/$value").requestBody())
                .contains(Payload.SUBMODEL_ELEMENT_VALUE);
        var invoke = find(endpoint, "POST", ELEMENT + "/invoke/$value");
        assertThat(invoke.requestBody()).contains(Payload.OPERATION_REQUEST_VALUE_ONLY);
        assertThat(invoke.responseBody()).contains(Payload.OPERATION_RESULT_VALUE_ONLY);
        var async = find(endpoint, "POST", ELEMENT + "/invoke-async");
        assertThat(async.responseBody()).isEmpty();
        assertThat(async.statuses()).containsExactly(202, 400, 401, 403, 404, 413, 500, 503);
        var status = find(endpoint, "GET", ELEMENT + "/operation-status/{handleId}");
        assertThat(status.pathParameters()).containsExactly("submodelIdentifier", "idShortPath", "handleId");
        assertThat(status.responseBody()).contains(Payload.BASE_OPERATION_RESULT);
        assertThat(status.statuses()).contains(200, 302);
        var upload = find(endpoint, "PUT", ELEMENT + "/attachment");
        assertThat(upload.requestBody()).contains(Payload.FILE_UPLOAD);
        assertThat(upload.statuses()).contains(204);
        assertThat(find(endpoint, "DELETE", ELEMENT + "/attachment").statuses()).contains(200).doesNotContain(204);
        assertThat(find(endpoint, "DELETE", "/shells/{aasIdentifier}/submodel-refs/{submodelIdentifier}").statuses())
                .contains(204, 409);
    }

    @Test
    void putAnswers201FromV31ExceptBelowTheAasServiceForm() {
        var v30 = full(ApiVersion.V3_0);
        var v31 = full(ApiVersion.V3_1);

        assertThat(find(v30, "PUT", SUBMODEL).statuses()).contains(204).doesNotContain(201);
        assertThat(find(v30, "PUT", SUBMODEL).responseBody()).isEmpty();
        assertThat(find(v31, "PUT", SUBMODEL).statuses()).contains(201, 204);
        assertThat(find(v31, "PUT", SUBMODEL).responseBody()).contains(Payload.SUBMODEL);
        assertThat(find(v31, "PUT", "/shells/{aasIdentifier}").statuses()).contains(201, 204);
        assertThat(find(v31, "PUT", "/aas").statuses()).contains(204).doesNotContain(201);
        assertThat(find(v31, "PUT", "/aas/submodels/{submodelIdentifier}").statuses()).doesNotContain(201);
        assertThat(find(v31, "PUT", "/aas/submodels/{submodelIdentifier}/submodel-elements/{idShortPath}").statuses())
                .contains(201, 204);
        assertThat(find(v31, "PUT", "/concept-descriptions/{cdIdentifier}").statuses()).contains(201, 204);
    }

    @Test
    void theAasServiceFormWithoutRepositoryServesAasPathsOnly() {
        var endpoint = AasEndpoint.builder("/resources/{resourceId}").shells(new TestProviders.FixedShells())
                .shellRepository(false).aasService(ctx -> "Resource_" + ctx.pathVariable("resourceId"))
                .submodels(new TestProviders.Fixed()).build();

        assertThat(names(endpoint)).contains("GET /aas", "GET /aas/$reference", "GET /aas/asset-information",
                "GET /aas/submodel-refs", "GET /aas/submodels/{submodelIdentifier}/$value",
                "GET /aas/submodels/{submodelIdentifier}/submodel-elements/{idShortPath}");
        assertThat(names(endpoint)).noneMatch(name -> name.contains("/shells"))
                .doesNotContain("GET /aas/asset-information/thumbnail");
        assertThat(find(endpoint, "GET", "/aas").api()).isEqualTo(Api.AAS_SERVICE);
        assertThat(find(endpoint, "GET", "/aas").statuses()).contains(404);
        assertThat(find(endpoint, "GET", "/aas/submodels/{submodelIdentifier}/$reference").queryParameters())
                .containsExactly(Parameter.LEVEL_CORE);
    }

    @Test
    void shellsAndConceptDescriptionsHaveTheirFilters() {
        var endpoint = AasEndpoint.builder("/api").shells(new TestProviders.FixedShells())
                .conceptDescriptions(new TestProviders.FixedConceptDescriptions()).build();

        assertThat(find(endpoint, "GET", "/shells").queryParameters()).containsExactly(Parameter.ASSET_IDS,
                Parameter.ID_SHORT, Parameter.LIMIT, Parameter.CURSOR);
        assertThat(find(endpoint, "GET", "/shells/$reference").responseBody()).contains(Payload.REFERENCE_PAGE);
        assertThat(find(endpoint, "GET", "/shells/{aasIdentifier}/submodel-refs").queryParameters())
                .containsExactly(Parameter.LIMIT, Parameter.CURSOR);
        assertThat(find(endpoint, "GET", "/concept-descriptions").queryParameters()).containsExactly(
                Parameter.ID_SHORT, Parameter.IS_CASE_OF, Parameter.DATA_SPECIFICATION_REF, Parameter.LIMIT,
                Parameter.CURSOR);
        assertThat(find(endpoint, "GET", "/concept-descriptions/{cdIdentifier}").api())
                .isEqualTo(Api.CONCEPT_DESCRIPTION_REPOSITORY);
        assertThat(names(endpoint)).noneMatch(name -> name.contains(" /submodels"))
                .doesNotContain("GET /shells/{aasIdentifier}/asset-information/thumbnail");
        var serialization = find(endpoint, "GET", "/serialization");
        assertThat(serialization.queryParameters()).containsExactly(Parameter.AAS_IDS, Parameter.SUBMODEL_IDS,
                Parameter.INCLUDE_CONCEPT_DESCRIPTIONS);
        assertThat(serialization.statuses()).contains(404);
    }

    @ParameterizedTest
    @EnumSource(ApiVersion.class)
    void serializationNamesTheFormatsOfTheClassPathInTheMediaTypesOfTheVersion(ApiVersion version) {
        var endpoint = AasEndpoint.builder("/api").apiVersion(version).submodels(new TestProviders.Fixed()).build();

        assertThat(find(endpoint, "GET", "/serialization").responseMediaTypes()).containsExactly("application/json",
                "application/xml", version.isAtLeast(ApiVersion.V3_2) ? "application/aas+zip"
                        : "application/asset-administration-shell-package+xml");
    }

    @Test
    void theHandlerAnswersEveryServedOperationWithoutRefusingTheMethod() {
        var endpoint = full(ApiVersion.V3_2);
        var handler = AasEndpointHandler.of(endpoint);
        try {
            for (var operation : ServedOperations.of(endpoint)) {
                var path = "/api/t1" + operation.path()
                        .replace("{aasIdentifier}", IdEncoder.encode("urn:aas:1"))
                        .replace("{submodelIdentifier}", IdEncoder.encode("urn:sm:1"))
                        .replace("{cdIdentifier}", IdEncoder.encode("urn:cd:1"))
                        .replace("{idShortPath}", "P").replace("{handleId}", "h");
                var response = handler.handle(AasRequest.builder().method(operation.method()).rawPath(path).build());
                assertThat(response.status()).as(operation.toString()).isNotIn(405, 501);
            }
        } finally {
            handler.close();
        }
    }
}
````

- [ ] **Step 2: Run it and see it fail**

````bash
mvn -B -q -Dgpg.skip=true -pl aas.server/aas.server.core -am verify -Dtest=ServedOperationsTest -Dsurefire.failIfNoSpecifiedTests=false
````

Expected: `COMPILATION ERROR` … `cannot find symbol` … `ServedOperations` / `ServedOperation`.

- [ ] **Step 3: Extract `RouteParser.of` and `ModifierRules.allowed`**

Behaviour-neutral refactorings of internal classes; the request handling is unchanged.

Apply this patch to `aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/routing/RouteParser.java`, `aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/routing/ModifierRules.java`, `aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/handler/AasEndpointHandler.java` (`git apply`):

````diff
diff --git a/aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/handler/AasEndpointHandler.java b/aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/handler/AasEndpointHandler.java
index 55463010c35777b8c928fe156f6a434264a4aa32..ac28c2d32c96949786e39ff328a3b3655a1b877b 100644
--- a/aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/handler/AasEndpointHandler.java
+++ b/aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/handler/AasEndpointHandler.java
@@ -44,10 +44,8 @@ import org.slf4j.Logger;
 import org.slf4j.LoggerFactory;
 
 import java.util.ArrayList;
-import java.util.HashSet;
 import java.util.List;
 import java.util.Objects;
-import java.util.Set;
 import java.util.UUID;
 
 /**
@@ -110,7 +108,7 @@ public final class AasEndpointHandler implements AutoCloseable {
         Objects.requireNonNull(listeners, "changeListeners")
                 .forEach(l -> all.add(Objects.requireNonNull(l, "changeListener")));
         this.changeListeners = List.copyOf(all);
-        this.parser = new RouteParser(endpoint.apiVersion(), apis(endpoint));
+        this.parser = RouteParser.of(endpoint);
         this.capabilities = Capabilities.of(endpoint);
         var policy = endpoint.listErrorPolicy();
         var resolver = new SubmodelResolver(endpoint.submodelProviders());
@@ -136,24 +134,6 @@ public final class AasEndpointHandler implements AutoCloseable {
                 conceptDescriptionLister);
     }
 
-    /** The APIs of the endpoint: those it has providers (or the AAS Service form) for. */
-    private static Set<String> apis(AasEndpoint endpoint) {
-        var apis = new HashSet<String>();
-        if (endpoint.servesShellRepository()) {
-            apis.add(RouteParser.SHELLS);
-        }
-        if (endpoint.hasAasService()) {
-            apis.add(RouteParser.AAS);
-        }
-        if (!endpoint.submodelProviders().isEmpty()) {
-            apis.add(RouteParser.SUBMODELS);
-        }
-        if (!endpoint.conceptDescriptionProviders().isEmpty()) {
-            apis.add(RouteParser.CONCEPT_DESCRIPTIONS);
-        }
-        return apis;
-    }
-
     /** The endpoint this handler serves. */
     public AasEndpoint endpoint() {
         return endpoint;
diff --git a/aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/routing/ModifierRules.java b/aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/routing/ModifierRules.java
index 11d53791321c78cbbc5082096da33aee127b5052..aebd3fcfb92cb41805cdc6575c2dba8cd9615035 100644
--- a/aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/routing/ModifierRules.java
+++ b/aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/routing/ModifierRules.java
@@ -64,6 +64,29 @@ public final class ModifierRules {
         var level = single(query, "level");
         var extent = single(query, "extent");
         var modifiers = new Modifiers(level == null ? null : level(level), extent == null ? null : extent(extent));
+        var allowed = allowed(route, method);
+        try {
+            return ModifierChecks.check(modifiers, route.describe(method), allowed.levels(), allowed.extent());
+        } catch (IllegalArgumentException e) {
+            throw new BadRequestException(e.getMessage(), e);
+        }
+    }
+
+    /**
+     * The modifiers {@code method} ({@code HEAD} like {@code GET}) accepts on the route, as in the table above.
+     *
+     * @param levels the accepted {@code level} values (empty: none)
+     * @param extent whether {@code extent} is accepted
+     */
+    public record Allowed(Set<Level> levels, boolean extent) {
+
+        public Allowed {
+            levels = Set.copyOf(levels);
+        }
+    }
+
+    /** The modifiers {@code method} accepts on the route. */
+    public static Allowed allowed(Route route, String method) {
         var list = route.isList();
         var nested = route.scope() != Route.Scope.REPOSITORY;
         var noModifiers = switch (route.kind()) {
@@ -73,7 +96,7 @@ public final class ModifierRules {
         if (!method.equals("GET") && !method.equals("HEAD")) {
             var levelAllowed = (method.equals("PUT") || method.equals("PATCH"))
                     && (route.kind() == RouteKind.SUBMODEL || route.kind() == RouteKind.ELEMENT);
-            return check(modifiers, route, method, levelAllowed ? ALL : NONE, false);
+            return new Allowed(levelAllowed ? ALL : NONE, false);
         }
         var levels = noModifiers ? NONE : switch (route.representation()) {
             case NORMAL, VALUE, PATH -> ALL;
@@ -83,16 +106,7 @@ public final class ModifierRules {
         var extentAllowed = !noModifiers && (route.representation() == Representation.NORMAL
                 || route.representation() == Representation.VALUE
                 || (nested && route.kind() == RouteKind.ELEMENTS && route.representation() == Representation.PATH));
-        return check(modifiers, route, method, levels, extentAllowed);
-    }
-
-    private static Modifiers check(Modifiers modifiers, Route route, String method, Set<Level> levels,
-                                   boolean extentAllowed) {
-        try {
-            return ModifierChecks.check(modifiers, route.describe(method), levels, extentAllowed);
-        } catch (IllegalArgumentException e) {
-            throw new BadRequestException(e.getMessage(), e);
-        }
+        return new Allowed(levels, extentAllowed);
     }
 
     private static String single(Map<String, List<String>> query, String name) {
diff --git a/aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/routing/RouteParser.java b/aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/routing/RouteParser.java
index 707ca3c877f44f46a069e7b39bf1f8a094b30a8b..80eca09f4dffb16e9c1130bc61e2ef2ce0dc9460 100644
--- a/aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/routing/RouteParser.java
+++ b/aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/routing/RouteParser.java
@@ -2,9 +2,11 @@ package org.eclipse.slm.aas.server.core.internal.routing;
 
 import org.eclipse.slm.aas.core.id.IdEncoder;
 import org.eclipse.slm.aas.core.version.ApiVersion;
+import org.eclipse.slm.aas.server.core.endpoint.AasEndpoint;
 import org.eclipse.slm.aas.server.core.error.BadRequestException;
 import org.eclipse.slm.aas.server.core.provider.IdShortPath;
 
+import java.util.HashSet;
 import java.util.List;
 import java.util.Optional;
 import java.util.Set;
@@ -61,6 +63,24 @@ public final class RouteParser {
         this.apis = Set.copyOf(apis);
     }
 
+    /** The parser of an endpoint: its API version and the APIs it has providers (or the AAS Service form) for. */
+    public static RouteParser of(AasEndpoint endpoint) {
+        var apis = new HashSet<String>();
+        if (endpoint.servesShellRepository()) {
+            apis.add(SHELLS);
+        }
+        if (endpoint.hasAasService()) {
+            apis.add(AAS);
+        }
+        if (!endpoint.submodelProviders().isEmpty()) {
+            apis.add(SUBMODELS);
+        }
+        if (!endpoint.conceptDescriptionProviders().isEmpty()) {
+            apis.add(CONCEPT_DESCRIPTIONS);
+        }
+        return new RouteParser(endpoint.apiVersion(), apis);
+    }
+
     /**
      * Whether the segment is the first segment of an AAS API of any version: {@code shells}, {@code aas},
      * {@code submodels}, {@code concept-descriptions}, {@code description}, {@code serialization}, {@code query}.
````

- [ ] **Step 4: Write the catalog**

Create `aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/endpoint/ServedOperation.java`:

````java
package org.eclipse.slm.aas.server.core.endpoint;

import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * One HTTP operation (method and path) that an {@link AasEndpoint} serves, for API documentation such as the OpenAPI
 * groups of the Spring adapter. {@link ServedOperations#of(AasEndpoint)} lists them. Immutable.
 *
 * <p>The path is relative to the endpoint's base path and uses the path parameter names of the specification's
 * OpenAPI files: {@code aasIdentifier}, {@code submodelIdentifier}, {@code cdIdentifier} (Base64URL-encoded ids),
 * {@code idShortPath} and {@code handleId}, e.g.
 * {@code /shells/{aasIdentifier}/submodels/{submodelIdentifier}/submodel-elements/{idShortPath}/$value}. The variables
 * of the base path are not part of it ({@link BasePath#variableNames()}).
 */
public final class ServedOperation {

    /** The API (service specification) an operation belongs to. */
    public enum Api {
        /** {@code /description} */
        DESCRIPTION,
        /** {@code /serialization} */
        SERIALIZATION,
        /** {@code /shells/…}: Asset Administration Shell Repository, with the superpaths */
        AAS_REPOSITORY,
        /** {@code /aas/…}: Asset Administration Shell Service form of a single-shell endpoint */
        AAS_SERVICE,
        /** {@code /submodels/…}: Submodel Repository */
        SUBMODEL_REPOSITORY,
        /** {@code /concept-descriptions/…}: Concept Description Repository */
        CONCEPT_DESCRIPTION_REPOSITORY
    }

    /** A query parameter an operation accepts. */
    public enum Parameter {
        /** {@code limit}: maximum number of entries of a page, at least 1 */
        LIMIT("limit"),
        /** {@code cursor}: the opaque cursor of the next page */
        CURSOR("cursor"),
        /** {@code level}: {@code deep} or {@code core} */
        LEVEL("level"),
        /** {@code level}: {@code core} only (the {@code $reference} lists and the superpaths' {@code $reference}) */
        LEVEL_CORE("level"),
        /** {@code extent}: {@code withBlobValue} or {@code withoutBlobValue} */
        EXTENT("extent"),
        /** {@code idShort} filter */
        ID_SHORT("idShort"),
        /** {@code semanticId} filter: the Base64URL-encoded semantic id */
        SEMANTIC_ID("semanticId"),
        /** {@code assetIds} filter, repeatable: each the Base64URL-encoded JSON of a {@code SpecificAssetId} */
        ASSET_IDS("assetIds"),
        /** {@code isCaseOf} filter: the Base64URL-encoded JSON of a {@code Reference} */
        IS_CASE_OF("isCaseOf"),
        /** {@code dataSpecificationRef} filter: the Base64URL-encoded JSON of a {@code Reference} */
        DATA_SPECIFICATION_REF("dataSpecificationRef"),
        /** {@code aasIds} of {@code /serialization}, repeatable: Base64URL-encoded shell ids */
        AAS_IDS("aasIds"),
        /** {@code submodelIds} of {@code /serialization}, repeatable: Base64URL-encoded submodel ids */
        SUBMODEL_IDS("submodelIds"),
        /** {@code includeConceptDescriptions} of {@code /serialization}: {@code true} (default) or {@code false} */
        INCLUDE_CONCEPT_DESCRIPTIONS("includeConceptDescriptions");

        private final String parameterName;

        Parameter(String parameterName) {
            this.parameterName = parameterName;
        }

        /** The name in the query string, e.g. {@code semanticId}. */
        public String parameterName() {
            return parameterName;
        }

        /** Whether the parameter may be given more than once. */
        public boolean repeatable() {
            return this == ASSET_IDS || this == AAS_IDS || this == SUBMODEL_IDS;
        }
    }

    /**
     * What a request or response body contains. The {@code _PAGE} payloads are the paging envelope
     * ({@code paging_metadata}, {@code result}) around entries of the named kind.
     */
    public enum Payload {
        ASSET_ADMINISTRATION_SHELL,
        ASSET_ADMINISTRATION_SHELL_PAGE,
        ASSET_INFORMATION,
        REFERENCE,
        REFERENCE_PAGE,
        SUBMODEL,
        SUBMODEL_PAGE,
        /** A submodel without the values of its elements ({@code $metadata}) */
        SUBMODEL_METADATA,
        SUBMODEL_METADATA_PAGE,
        /** The ValueOnly serialization of a submodel ({@code $value}) */
        SUBMODEL_VALUE,
        SUBMODEL_VALUE_PAGE,
        SUBMODEL_ELEMENT,
        SUBMODEL_ELEMENT_PAGE,
        SUBMODEL_ELEMENT_METADATA,
        SUBMODEL_ELEMENT_METADATA_PAGE,
        SUBMODEL_ELEMENT_VALUE,
        SUBMODEL_ELEMENT_VALUE_PAGE,
        /** The idShort paths of a resource ({@code $path}): a JSON array of strings */
        PATH_LIST,
        /** The idShort paths of a list ({@code $path}) in the paging envelope */
        PATH_PAGE,
        CONCEPT_DESCRIPTION,
        CONCEPT_DESCRIPTION_PAGE,
        OPERATION_REQUEST,
        OPERATION_REQUEST_VALUE_ONLY,
        OPERATION_RESULT,
        OPERATION_RESULT_VALUE_ONLY,
        /** The state of an asynchronous execution ({@code operation-status}) */
        BASE_OPERATION_RESULT,
        /** The body of {@code /description} */
        SERVICE_DESCRIPTION,
        /** An environment ({@code /serialization}) */
        ENVIRONMENT,
        /** A {@code multipart/form-data} upload with the part {@code file} (and {@code fileName} before V3.2) */
        FILE_UPLOAD,
        /** The content of a file, in the file's content type */
        FILE_DOWNLOAD;

        /** Whether the payload is a page in the paging envelope. */
        public boolean isPage() {
            return name().endsWith("_PAGE");
        }
    }

    private final String method;
    private final String path;
    private final Api api;
    private final List<String> pathParameters;
    private final List<Parameter> queryParameters;
    private final Payload requestBody;
    private final Payload responseBody;
    private final List<String> responseMediaTypes;
    private final List<Integer> statuses;

    ServedOperation(String method, String path, Api api, List<String> pathParameters,
                    List<Parameter> queryParameters, Payload requestBody, Payload responseBody,
                    List<String> responseMediaTypes, List<Integer> statuses) {
        this.method = Objects.requireNonNull(method, "method");
        this.path = Objects.requireNonNull(path, "path");
        this.api = Objects.requireNonNull(api, "api");
        this.pathParameters = List.copyOf(pathParameters);
        this.queryParameters = List.copyOf(queryParameters);
        this.requestBody = requestBody;
        this.responseBody = responseBody;
        this.responseMediaTypes = List.copyOf(responseMediaTypes);
        this.statuses = List.copyOf(statuses);
    }

    /**
     * The HTTP method: {@code GET}, {@code POST}, {@code PUT}, {@code PATCH} or {@code DELETE}. Every GET also
     * answers {@code HEAD}, which is not listed separately.
     */
    public String method() {
        return method;
    }

    /** The path below the base path, e.g. {@code /submodels/{submodelIdentifier}/$value}. */
    public String path() {
        return path;
    }

    public Api api() {
        return api;
    }

    /** The names of the path parameters of {@link #path()}, in their order. */
    public List<String> pathParameters() {
        return pathParameters;
    }

    /** The query parameters the operation accepts; others are ignored or, for {@code level}/{@code extent}, 400. */
    public List<Parameter> queryParameters() {
        return queryParameters;
    }

    /** The request body, if the operation takes one. */
    public Optional<Payload> requestBody() {
        return Optional.ofNullable(requestBody);
    }

    /** The body of the successful answer with status 200 or 201, if it has one. */
    public Optional<Payload> responseBody() {
        return Optional.ofNullable(responseBody);
    }

    /**
     * The media types of {@link #responseBody()}: {@code application/json}; for {@code /serialization} also XML and
     * AASX if their AAS4J modules are on the class path; {@code application/octet-stream} for file contents, which
     * are served in the file's own content type. Empty without response body.
     */
    public List<String> responseMediaTypes() {
        return responseMediaTypes;
    }

    /**
     * The HTTP statuses of the answer, in ascending order: the successful ones (e.g. 201 and 204 for a {@code PUT}
     * that may create) and the errors the operation may answer with a {@code Result} body. 501 is not listed: an
     * operation is served because a provider has the capability; the provider of a resource without it answers 501.
     */
    public List<Integer> statuses() {
        return statuses;
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof ServedOperation other && method.equals(other.method) && path.equals(other.path)
                && api == other.api && pathParameters.equals(other.pathParameters)
                && queryParameters.equals(other.queryParameters) && Objects.equals(requestBody, other.requestBody)
                && Objects.equals(responseBody, other.responseBody)
                && responseMediaTypes.equals(other.responseMediaTypes) && statuses.equals(other.statuses);
    }

    @Override
    public int hashCode() {
        return Objects.hash(method, path, api, pathParameters, queryParameters, requestBody, responseBody,
                responseMediaTypes, statuses);
    }

    /** E.g. {@code GET /submodels/{submodelIdentifier}/$value}. */
    @Override
    public String toString() {
        return method + " " + path;
    }
}
````

Create `aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/endpoint/ServedOperations.java`:

````java
package org.eclipse.slm.aas.server.core.endpoint;

import org.eclipse.slm.aas.core.modifier.Modifiers.Level;
import org.eclipse.slm.aas.core.serialization.SerializationFormat;
import org.eclipse.slm.aas.core.version.ApiVersion;
import org.eclipse.slm.aas.server.core.endpoint.ServedOperation.Api;
import org.eclipse.slm.aas.server.core.endpoint.ServedOperation.Parameter;
import org.eclipse.slm.aas.server.core.endpoint.ServedOperation.Payload;
import org.eclipse.slm.aas.server.core.internal.routing.Capabilities;
import org.eclipse.slm.aas.server.core.internal.routing.ModifierRules;
import org.eclipse.slm.aas.server.core.internal.routing.Representation;
import org.eclipse.slm.aas.server.core.internal.routing.Route;
import org.eclipse.slm.aas.server.core.internal.routing.RouteKind;
import org.eclipse.slm.aas.server.core.internal.routing.RouteParser;
import org.eclipse.slm.aas.server.core.internal.serialization.EnvironmentWriters;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The operations an {@link AasEndpoint} serves, derived from the same routing rules that answer its requests: the
 * APIs it has providers for, its API version, and the optional capabilities of its providers (§3.1 of the design).
 * Operations the endpoint answers with 501 whatever the request ({@code $signed}, {@code $history},
 * {@code $recent-changes}, {@code /query/…}, writes without a capable provider, the thumbnail without a
 * {@code ThumbnailProvider}) are left out; so are {@code HEAD} (answered wherever {@code GET} is) and the
 * {@code invoke-asnyc} alias of the V3.0 and V3.1 AAS Service.
 */
public final class ServedOperations {

    private static final Pattern PARAMETER = Pattern.compile("\\{([A-Za-z]+)}");
    private static final List<String> METHODS = List.of("GET", "POST", "PUT", "PATCH", "DELETE");
    private static final List<String> SHELL_SUFFIXES = List.of("", "/$reference", "/asset-information",
            "/asset-information/thumbnail", "/submodel-refs", "/submodel-refs/{submodelIdentifier}");
    private static final List<String> REPRESENTATIONS = List.of("", "/$metadata", "/$value", "/$reference", "/$path");
    private static final List<String> ELEMENT_SUFFIXES = List.of("/attachment", "/invoke", "/invoke/$value",
            "/invoke-async", "/invoke-async/$value", "/operation-status/{handleId}", "/operation-results/{handleId}",
            "/operation-results/{handleId}/$value");

    private ServedOperations() {
    }

    /** The served operations, by path (in the order of the specification's APIs) and method. */
    public static List<ServedOperation> of(AasEndpoint endpoint) {
        var parser = RouteParser.of(endpoint);
        var capabilities = Capabilities.of(endpoint);
        var operations = new ArrayList<ServedOperation>();
        for (var path : paths()) {
            var route = parser.shape(segments(path)).orElse(null);
            if (route == null) {
                continue;
            }
            for (var method : METHODS) {
                if (route.disposition(method, capabilities) != Route.Disposition.SERVE
                        || (route.kind() == RouteKind.THUMBNAIL && method.equals("GET") && !capabilities.thumbnails())) {
                    continue;
                }
                operations.add(operation(endpoint.apiVersion(), path, route, method));
            }
        }
        return List.copyOf(operations);
    }

    /** Every path template of the APIs, including those of other versions and of APIs the endpoint lacks. */
    private static List<String> paths() {
        var paths = new ArrayList<String>(List.of("/description", "/serialization", "/shells", "/shells/$reference"));
        for (var shell : List.of("/shells/{aasIdentifier}", "/aas")) {
            SHELL_SUFFIXES.forEach(suffix -> paths.add(shell + suffix));
            paths.addAll(submodelPaths(shell + "/submodels/{submodelIdentifier}"));
        }
        REPRESENTATIONS.forEach(representation -> paths.add("/submodels" + representation));
        paths.addAll(submodelPaths("/submodels/{submodelIdentifier}"));
        paths.add("/concept-descriptions");
        paths.add("/concept-descriptions/{cdIdentifier}");
        return paths;
    }

    private static List<String> submodelPaths(String submodel) {
        var paths = new ArrayList<String>();
        REPRESENTATIONS.forEach(representation -> paths.add(submodel + representation));
        REPRESENTATIONS.forEach(representation -> paths.add(submodel + "/submodel-elements" + representation));
        var element = submodel + "/submodel-elements/{idShortPath}";
        REPRESENTATIONS.forEach(representation -> paths.add(element + representation));
        ELEMENT_SUFFIXES.forEach(suffix -> paths.add(element + suffix));
        return paths;
    }

    /** The segments of a template with a placeholder value for every parameter (the parser checks only shapes). */
    private static List<String> segments(String path) {
        return Arrays.stream(path.substring(1).split("/")).map(s -> PARAMETER.matcher(s).matches() ? "x" : s)
                .toList();
    }

    private static ServedOperation operation(ApiVersion version, String path, Route route, String method) {
        var pathParameters = new ArrayList<String>();
        Matcher matcher = PARAMETER.matcher(path);
        while (matcher.find()) {
            pathParameters.add(matcher.group(1));
        }
        var request = requestBody(route, method);
        var statuses = statuses(version, path, route, method, request != null, !pathParameters.isEmpty());
        var response = responseBody(route, method, request, statuses);
        var mediaTypes = response == null ? List.<String>of()
                : response == Payload.FILE_DOWNLOAD ? List.of("application/octet-stream")
                : response == Payload.ENVIRONMENT ? serializationMediaTypes(version) : List.of("application/json");
        return new ServedOperation(method, path, api(path), pathParameters, queryParameters(route, method), request,
                response, mediaTypes, statuses);
    }

    private static Api api(String path) {
        var root = path.substring(1).split("/")[0];
        return switch (root) {
            case "description" -> Api.DESCRIPTION;
            case "serialization" -> Api.SERIALIZATION;
            case "shells" -> Api.AAS_REPOSITORY;
            case "aas" -> Api.AAS_SERVICE;
            case "submodels" -> Api.SUBMODEL_REPOSITORY;
            case "concept-descriptions" -> Api.CONCEPT_DESCRIPTION_REPOSITORY;
            default -> throw new IllegalStateException("Unknown API root of " + path);
        };
    }

    private static List<Parameter> queryParameters(Route route, String method) {
        var parameters = new ArrayList<Parameter>();
        if (method.equals("GET")) {
            switch (route.kind()) {
                case SHELLS -> parameters.addAll(List.of(Parameter.ASSET_IDS, Parameter.ID_SHORT));
                case SUBMODELS -> parameters.addAll(List.of(Parameter.SEMANTIC_ID, Parameter.ID_SHORT));
                case CONCEPT_DESCRIPTIONS -> parameters.addAll(List.of(Parameter.ID_SHORT, Parameter.IS_CASE_OF,
                        Parameter.DATA_SPECIFICATION_REF));
                case SERIALIZATION -> parameters.addAll(List.of(Parameter.AAS_IDS, Parameter.SUBMODEL_IDS,
                        Parameter.INCLUDE_CONCEPT_DESCRIPTIONS));
                default -> {
                }
            }
            if (route.isList()) {
                parameters.addAll(List.of(Parameter.LIMIT, Parameter.CURSOR));
            }
        }
        var allowed = ModifierRules.allowed(route, method);
        if (allowed.levels().contains(Level.DEEP)) {
            parameters.add(Parameter.LEVEL);
        } else if (allowed.levels().contains(Level.CORE)) {
            parameters.add(Parameter.LEVEL_CORE);
        }
        if (allowed.extent()) {
            parameters.add(Parameter.EXTENT);
        }
        return parameters;
    }

    private static Payload requestBody(Route route, String method) {
        if (method.equals("GET") || method.equals("DELETE")) {
            return null;
        }
        var representation = route.representation();
        return switch (route.kind()) {
            case SHELLS, SHELL -> Payload.ASSET_ADMINISTRATION_SHELL;
            case ASSET_INFORMATION -> Payload.ASSET_INFORMATION;
            case THUMBNAIL, ATTACHMENT -> Payload.FILE_UPLOAD;
            case SUBMODEL_REFS -> Payload.REFERENCE;
            case SUBMODELS -> Payload.SUBMODEL;
            case SUBMODEL -> switch (representation) {
                case METADATA -> Payload.SUBMODEL_METADATA;
                case VALUE -> Payload.SUBMODEL_VALUE;
                default -> Payload.SUBMODEL;
            };
            case ELEMENTS -> Payload.SUBMODEL_ELEMENT;
            case ELEMENT -> switch (representation) {
                case METADATA -> Payload.SUBMODEL_ELEMENT_METADATA;
                case VALUE -> Payload.SUBMODEL_ELEMENT_VALUE;
                default -> Payload.SUBMODEL_ELEMENT;
            };
            case INVOKE, INVOKE_ASYNC -> representation == Representation.VALUE
                    ? Payload.OPERATION_REQUEST_VALUE_ONLY : Payload.OPERATION_REQUEST;
            case CONCEPT_DESCRIPTIONS, CONCEPT_DESCRIPTION -> Payload.CONCEPT_DESCRIPTION;
            default -> throw new IllegalStateException("No request body known for " + route.describe(method));
        };
    }

    private static Payload responseBody(Route route, String method, Payload request, List<Integer> statuses) {
        return switch (method) {
            case "GET" -> readPayload(route);
            case "POST" -> switch (route.kind()) {
                case INVOKE -> route.representation() == Representation.VALUE
                        ? Payload.OPERATION_RESULT_VALUE_ONLY : Payload.OPERATION_RESULT;
                case INVOKE_ASYNC -> null;
                default -> request;
            };
            case "PUT" -> statuses.contains(201) ? request : null;
            default -> null;
        };
    }

    private static Payload readPayload(Route route) {
        var representation = route.representation();
        return switch (route.kind()) {
            case DESCRIPTION -> Payload.SERVICE_DESCRIPTION;
            case SERIALIZATION -> Payload.ENVIRONMENT;
            case SHELLS -> representation == Representation.REFERENCE
                    ? Payload.REFERENCE_PAGE : Payload.ASSET_ADMINISTRATION_SHELL_PAGE;
            case SHELL -> representation == Representation.REFERENCE
                    ? Payload.REFERENCE : Payload.ASSET_ADMINISTRATION_SHELL;
            case ASSET_INFORMATION -> Payload.ASSET_INFORMATION;
            case THUMBNAIL, ATTACHMENT -> Payload.FILE_DOWNLOAD;
            case SUBMODEL_REFS -> Payload.REFERENCE_PAGE;
            case SUBMODELS -> switch (representation) {
                case NORMAL -> Payload.SUBMODEL_PAGE;
                case METADATA -> Payload.SUBMODEL_METADATA_PAGE;
                case VALUE -> Payload.SUBMODEL_VALUE_PAGE;
                case REFERENCE -> Payload.REFERENCE_PAGE;
                case PATH -> Payload.PATH_PAGE;
            };
            case SUBMODEL -> switch (representation) {
                case NORMAL -> Payload.SUBMODEL;
                case METADATA -> Payload.SUBMODEL_METADATA;
                case VALUE -> Payload.SUBMODEL_VALUE;
                case REFERENCE -> Payload.REFERENCE;
                case PATH -> Payload.PATH_LIST;
            };
            case ELEMENTS -> switch (representation) {
                case NORMAL -> Payload.SUBMODEL_ELEMENT_PAGE;
                case METADATA -> Payload.SUBMODEL_ELEMENT_METADATA_PAGE;
                case VALUE -> Payload.SUBMODEL_ELEMENT_VALUE_PAGE;
                case REFERENCE -> Payload.REFERENCE_PAGE;
                case PATH -> Payload.PATH_PAGE;
            };
            case ELEMENT -> switch (representation) {
                case NORMAL -> Payload.SUBMODEL_ELEMENT;
                case METADATA -> Payload.SUBMODEL_ELEMENT_METADATA;
                case VALUE -> Payload.SUBMODEL_ELEMENT_VALUE;
                case REFERENCE -> Payload.REFERENCE;
                case PATH -> Payload.PATH_LIST;
            };
            case OPERATION_STATUS -> Payload.BASE_OPERATION_RESULT;
            case OPERATION_RESULT -> representation == Representation.VALUE
                    ? Payload.OPERATION_RESULT_VALUE_ONLY : Payload.OPERATION_RESULT;
            case CONCEPT_DESCRIPTIONS -> Payload.CONCEPT_DESCRIPTION_PAGE;
            case CONCEPT_DESCRIPTION -> Payload.CONCEPT_DESCRIPTION;
            default -> throw new IllegalStateException("No response body known for " + route.describe("GET"));
        };
    }

    /**
     * The statuses of the handlers: 201 for a {@code POST} that creates, 201 or 204 for a {@code PUT} that may
     * create where the version's YAML defines 201 (from V3.1, not below {@code /aas} for shells and submodels), 200
     * for {@code DELETE} of attachments and thumbnails; the errors 400, 401, 403 and 500 always, 404 where the path
     * names a resource (and on {@code /serialization}, whose unknown ids are 404), 409 for creating {@code POST}s and
     * removing a contributed submodel reference, 413 with a request body, 503 for {@code invoke-async}.
     */
    private static List<Integer> statuses(ApiVersion version, String path, Route route, String method,
                                          boolean body, boolean named) {
        var statuses = new TreeSet<>(List.of(400, 401, 403, 500));
        var kind = route.kind();
        var creates = method.equals("POST") && kind != RouteKind.INVOKE && kind != RouteKind.INVOKE_ASYNC;
        switch (method) {
            case "GET" -> {
                statuses.add(200);
                if (kind == RouteKind.OPERATION_STATUS) {
                    statuses.add(302);
                }
            }
            case "POST" -> statuses.add(creates ? 201 : kind == RouteKind.INVOKE ? 200 : 202);
            case "PUT" -> {
                statuses.add(204);
                if (putMayCreate(version, route)) {
                    statuses.add(201);
                }
            }
            case "PATCH" -> statuses.add(204);
            case "DELETE" -> statuses.add(kind == RouteKind.ATTACHMENT || kind == RouteKind.THUMBNAIL ? 200 : 204);
            default -> throw new IllegalStateException("Unexpected method " + method);
        }
        if (named || path.startsWith("/aas") || kind == RouteKind.SERIALIZATION) {
            statuses.add(404);
        }
        if (creates || (method.equals("DELETE") && kind == RouteKind.SUBMODEL_REF)) {
            statuses.add(409);
        }
        if (body) {
            statuses.add(413);
        }
        if (kind == RouteKind.INVOKE_ASYNC) {
            statuses.add(503);
        }
        return List.copyOf(statuses);
    }

    private static boolean putMayCreate(ApiVersion version, Route route) {
        if (!version.isAtLeast(ApiVersion.V3_1) || route.representation() != Representation.NORMAL) {
            return false;
        }
        return switch (route.kind()) {
            case SHELL, SUBMODEL -> route.scope() != Route.Scope.AAS;
            case ELEMENT, CONCEPT_DESCRIPTION -> true;
            default -> false;
        };
    }

    private static List<String> serializationMediaTypes(ApiVersion version) {
        var types = new ArrayList<String>(List.of(SerializationFormat.JSON.mediaType(version)));
        EnvironmentWriters.xml().ifPresent(writer -> types.add(SerializationFormat.XML.mediaType(version)));
        EnvironmentWriters.aasx().ifPresent(writer -> types.add(SerializationFormat.AASX.mediaType(version)));
        return types;
    }
}
````

- [ ] **Step 5: Run the test, then the whole core module**

````bash
mvn -B -q -Dgpg.skip=true -pl aas.server/aas.server.core -am verify -Dtest=ServedOperationsTest -Dsurefire.failIfNoSpecifiedTests=false
````

Expected: `Tests run: 10, Failures: 0, Errors: 0, Skipped: 0` in `ServedOperationsTest.txt`.

````bash
mvn -B -q -Dgpg.skip=true -pl aas.server/aas.server.core -am verify
````

Expected: success; 291 tests in `aas.server/aas.server.core/target/surefire-reports` (281 before plus 10; the routing refactorings break none). The `ERROR … Internal server error, correlation id` log lines are expected output of error-mapping tests.

- [ ] **Step 6: Commit**

````bash
git add aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/routing/RouteParser.java \
    aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/routing/ModifierRules.java \
    aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/handler/AasEndpointHandler.java \
    aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/endpoint/ServedOperation.java \
    aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/endpoint/ServedOperations.java \
    aas.server/aas.server.core/src/test/java/org/eclipse/slm/aas/server/core/endpoint/ServedOperationsTest.java
git commit -m "feat(server): List the operations an endpoint serves, for API documentation"
````


### Task 4: Map the catalog onto an OpenAPI document (`AasOpenApi`)

**Files:**
- Modify: `pom.xml`
- Modify: `aas.server/aas.server.spring/pom.xml`
- Create: `aas.server/aas.server.spring/src/main/java/org/eclipse/slm/aas/server/spring/openapi/AasSchemas.java`
- Create: `aas.server/aas.server.spring/src/main/java/org/eclipse/slm/aas/server/spring/openapi/AasOpenApi.java`
- Test: `aas.server/aas.server.spring/src/test/java/org/eclipse/slm/aas/server/spring/openapi/AasOpenApiTest.java`

springdoc 3.2.1 (for Spring Boot 4.2, swagger-core 3.0.0) is managed in the root POM and an *optional* dependency of `aas.server.spring` (`springdoc-openapi-starter-common`: swagger models plus `GroupedOpenApi`); applications that use springdoc bring it anyway, others get nothing new. Tests use `springdoc-openapi-starter-webmvc-api` (Task 5 serves the documents). `AasOpenApi` turns each `ServedOperation` into a swagger `Operation` (Decision 4); `AasSchemas` holds the component schemas (Decision 5).

- [ ] **Step 1: Add springdoc to the build**

Apply this patch to `pom.xml`, `aas.server/aas.server.spring/pom.xml` (`git apply`):

````diff
diff --git a/aas.server/aas.server.spring/pom.xml b/aas.server/aas.server.spring/pom.xml
index ef6843f6b18bd713b32af0ffdf1d93da23baf18a..128296f5f9896b0222884f0c7fdb7c15898ad87e 100644
--- a/aas.server/aas.server.spring/pom.xml
+++ b/aas.server/aas.server.spring/pom.xml
@@ -35,6 +35,12 @@
             <artifactId>jakarta.servlet-api</artifactId>
             <scope>provided</scope>
         </dependency>
+        <!-- OpenAPI groups of the endpoints, if the application uses springdoc (AasOpenApiAutoConfiguration) -->
+        <dependency>
+            <groupId>org.springdoc</groupId>
+            <artifactId>springdoc-openapi-starter-common</artifactId>
+            <optional>true</optional>
+        </dependency>
         <!-- Only to read the bearer token of an OAuth2 resource server; guarded by a class-presence check -->
         <dependency>
             <groupId>org.springframework.security</groupId>
@@ -53,6 +59,11 @@
             <artifactId>spring-boot-starter-security</artifactId>
             <scope>test</scope>
         </dependency>
+        <dependency>
+            <groupId>org.springdoc</groupId>
+            <artifactId>springdoc-openapi-starter-webmvc-api</artifactId>
+            <scope>test</scope>
+        </dependency>
         <dependency>
             <groupId>org.springframework.boot</groupId>
             <artifactId>spring-boot-starter-oauth2-resource-server</artifactId>
diff --git a/pom.xml b/pom.xml
index c6b00a90237a1555abc241196e3c5d30bcc65f73..94aa3cd2f5cf5ad057ce8910c678300abfe497da 100644
--- a/pom.xml
+++ b/pom.xml
@@ -81,6 +81,7 @@
         <testcontainers.version>1.21.4</testcontainers.version>
         <assertj.version>3.27.7</assertj.version>
         <wiremock.version>3.13.2</wiremock.version>
+        <springdoc.version>3.2.1</springdoc.version>
     </properties>
 
     <dependencyManagement>
@@ -126,6 +127,17 @@
                 <artifactId>feign-form</artifactId>
                 <version>${feign.version}</version>
             </dependency>
+            <!-- OpenAPI: springdoc 3 (Spring Boot 4), optional in aas.server.spring !-->
+            <dependency>
+                <groupId>org.springdoc</groupId>
+                <artifactId>springdoc-openapi-starter-common</artifactId>
+                <version>${springdoc.version}</version>
+            </dependency>
+            <dependency>
+                <groupId>org.springdoc</groupId>
+                <artifactId>springdoc-openapi-starter-webmvc-api</artifactId>
+                <version>${springdoc.version}</version>
+            </dependency>
             <!-- AAS !-->
             <dependency>
                 <groupId>org.eclipse.digitaltwin.aas4j</groupId>
````

- [ ] **Step 2: Write the failing test**

Create `aas.server/aas.server.spring/src/test/java/org/eclipse/slm/aas/server/spring/openapi/AasOpenApiTest.java`:

````java
package org.eclipse.slm.aas.server.spring.openapi;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.Operation;
import io.swagger.v3.oas.models.PathItem;
import io.swagger.v3.oas.models.Paths;
import io.swagger.v3.oas.models.media.Schema;
import io.swagger.v3.oas.models.parameters.Parameter;
import org.eclipse.slm.aas.core.version.ApiVersion;
import org.eclipse.slm.aas.server.core.endpoint.AasEndpoint;
import org.eclipse.slm.aas.server.spring.FixtureProvider;
import org.eclipse.slm.aas.server.spring.MemoryShellProvider;
import org.eclipse.slm.aas.server.spring.MemorySubmodelProvider;
import org.eclipse.slm.aas.server.spring.ResourceShellProvider;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Objects;

import static org.assertj.core.api.Assertions.assertThat;

class AasOpenApiTest {

    private static final String ELEMENT = "/submodels/{submodelIdentifier}/submodel-elements/{idShortPath}";

    private static OpenAPI document(AasEndpoint endpoint) {
        var openApi = new OpenAPI();
        AasOpenApi.customizer(endpoint).customise(openApi);
        return openApi;
    }

    private static Operation operation(OpenAPI openApi, PathItem.HttpMethod method, String path) {
        var item = openApi.getPaths().get(path);
        assertThat(item).as(path).isNotNull();
        var operation = item.readOperationsMap().get(method);
        assertThat(operation).as(method + " " + path).isNotNull();
        return operation;
    }

    private static Schema<?> property(Schema<?> schema, String name) {
        return (Schema<?>) schema.getProperties().get(name);
    }

    private static List<String> parameterNames(Operation operation) {
        return operation.getParameters().stream().map(Parameter::getName).toList();
    }

    private static AasEndpoint writable(ApiVersion version) {
        return AasEndpoint.builder("/w").apiVersion(version).submodels(new MemorySubmodelProvider())
                .shells(new MemoryShellProvider()).build();
    }

    @Test
    void groupNamesFollowTheBasePath() {
        assertThat(AasOpenApi.groupName(AasEndpoint.builder("/resources/{resourceId}")
                .submodels(new FixtureProvider()).build())).isEqualTo("aas-resources-resourceId");
        assertThat(AasOpenApi.groupName(AasEndpoint.builder("/services/offerings/{offeringId}/versions")
                .submodels(new FixtureProvider()).build())).isEqualTo("aas-services-offerings-offeringId-versions");
        assertThat(AasOpenApi.groupName(AasEndpoint.builder("/").submodels(new FixtureProvider()).build()))
                .isEqualTo("aas");
    }

    @Test
    void documentsTheServedPathsWithTheBasePathVariablesAsPathParameters() {
        var endpoint = AasEndpoint.builder("/resources/{resourceId}").shells(new ResourceShellProvider())
                .shellRepository(false).aasService(ctx -> "Resource_" + ctx.pathVariable("resourceId"))
                .submodels(new FixtureProvider()).build();

        var openApi = document(endpoint);

        assertThat(openApi.getPaths()).containsKeys("/resources/{resourceId}/description",
                "/resources/{resourceId}/aas", "/resources/{resourceId}/aas/submodels/{submodelIdentifier}/$value",
                "/resources/{resourceId}/submodels");
        assertThat(openApi.getPaths().keySet()).noneMatch(path -> path.contains("/shells"));
        var value = operation(openApi, PathItem.HttpMethod.GET,
                "/resources/{resourceId}/aas/submodels/{submodelIdentifier}/$value");
        assertThat(parameterNames(value)).containsExactly("resourceId", "submodelIdentifier", "level", "extent");
        assertThat(value.getParameters().getFirst().getIn()).isEqualTo("path");
        assertThat(value.getParameters().getFirst().getRequired()).isTrue();
        assertThat(value.getParameters().get(1).getSchema().getFormat()).isEqualTo("byte");
        assertThat(value.getParameters().get(2).getSchema().getEnum()).containsExactly("deep", "core");
        assertThat(value.getTags()).containsExactly("Asset Administration Shell API");
        assertThat(value.getResponses().get("200").getContent().get("application/json").getSchema().get$ref())
                .isEqualTo("#/components/schemas/SubmodelValue");
        assertThat(value.getResponses().get("404").getContent().get("application/json").getSchema().get$ref())
                .isEqualTo("#/components/schemas/Result");
    }

    @Test
    void readOnlyEndpointsDocumentNoWrites() {
        var openApi = document(AasEndpoint.builder("/api").submodels(new FixtureProvider()).build());

        assertThat(openApi.getPaths().values()).allSatisfy(item ->
                assertThat(item.readOperationsMap().keySet()).containsExactly(PathItem.HttpMethod.GET));
        assertThat(openApi.getPaths()).doesNotContainKey("/api" + ELEMENT + "/invoke");
        var list = operation(openApi, PathItem.HttpMethod.GET, "/api/submodels");
        assertThat(parameterNames(list)).containsExactly("semanticId", "idShort", "limit", "cursor", "level",
                "extent");
        assertThat(list.getParameters().get(2).getSchema().getMinimum()).isEqualByComparingTo("1");
    }

    @Test
    void writesHaveTheirBodiesAndStatuses() {
        var openApi = document(writable(ApiVersion.V3_2));

        var post = operation(openApi, PathItem.HttpMethod.POST, "/w/submodels");
        assertThat(post.getRequestBody().getContent().get("application/json").getSchema().get$ref())
                .isEqualTo("#/components/schemas/Submodel");
        assertThat(post.getResponses()).containsKeys("201", "409", "413");
        assertThat(post.getResponses().get("201").getHeaders()).containsKey("Location");
        assertThat(post.getResponses().get("201").getContent().get("application/json").getSchema().get$ref())
                .isEqualTo("#/components/schemas/Submodel");
        var put = operation(openApi, PathItem.HttpMethod.PUT, "/w/submodels/{submodelIdentifier}");
        assertThat(put.getResponses()).containsKeys("201", "204");
        assertThat(put.getResponses().get("204").getContent()).isNull();
        var async = operation(openApi, PathItem.HttpMethod.POST, "/w" + ELEMENT + "/invoke-async");
        assertThat(async.getResponses().get("202").getHeaders()).containsKey("Location");
        assertThat(async.getResponses().get("503").getHeaders()).containsKey("Retry-After");
        var upload = operation(openApi, PathItem.HttpMethod.PUT, "/w" + ELEMENT + "/attachment");
        var form = upload.getRequestBody().getContent().get("multipart/form-data").getSchema();
        assertThat(form.getProperties()).containsOnlyKeys("file");
        assertThat(property(form, "file").getFormat()).isEqualTo("binary");
        var download = operation(openApi, PathItem.HttpMethod.GET, "/w" + ELEMENT + "/attachment");
        assertThat(download.getResponses().get("200").getContent()).containsOnlyKeys("application/octet-stream");
    }

    @Test
    void uploadsBeforeV32HaveTheFileNamePart() {
        var openApi = document(writable(ApiVersion.V3_0));

        var upload = operation(openApi, PathItem.HttpMethod.PUT, "/w" + ELEMENT + "/attachment");
        var form = upload.getRequestBody().getContent().get("multipart/form-data").getSchema();
        assertThat(form.getProperties()).containsOnlyKeys("file", "fileName");
        assertThat(form.getRequired()).containsExactly("file", "fileName");
        assertThat(operation(openApi, PathItem.HttpMethod.PUT, "/w/submodels/{submodelIdentifier}").getResponses())
                .doesNotContainKey("201");
    }

    @Test
    void componentsDescribeTheEnvelopesAndNameTheMetamodelTypes() {
        var openApi = document(writable(ApiVersion.V3_2));
        var schemas = openApi.getComponents().getSchemas();

        assertThat(schemas).containsKeys("Result", "Message", "PagingMetadata", "GetSubmodelsResult", "Submodel",
                "GetSubmodelElementsValueResult", "SubmodelElementValue", "GetPathItemsResult", "OperationRequest",
                "BaseOperationResult", "ServiceDescription", "Environment", "AssetAdministrationShell");
        var page = schemas.get("GetSubmodelsResult");
        assertThat(page.getProperties()).containsOnlyKeys("paging_metadata", "result");
        assertThat(property(page, "result").getItems().get$ref()).isEqualTo("#/components/schemas/Submodel");
        assertThat(property(schemas.get("GetPathItemsResult"), "result").getItems().getType())
                .isEqualTo("string");
        assertThat(schemas.get("Submodel").getType()).isEqualTo("object");
        assertThat(schemas.get("Submodel").getTypes()).containsExactly("object");
        assertThat(schemas.get("Submodel").getDescription()).contains("IDTA-01001", "V3.2");
        assertThat(schemas.get("Submodel").getExternalDocs().getUrl()).isEqualTo(AasSchemas.SPECIFICATION);
        assertThat(property(schemas.get("Result"), "messages").getItems().get$ref())
                .isEqualTo("#/components/schemas/Message");
    }

    @Test
    void serializationOffersTheFormatsOnTheClassPath() {
        var openApi = document(AasEndpoint.builder("/api").submodels(new FixtureProvider()).build());

        var serialization = operation(openApi, PathItem.HttpMethod.GET, "/api/serialization");
        assertThat(serialization.getResponses().get("200").getContent()).containsOnlyKeys("application/json",
                "application/xml", "application/aas+zip");
        assertThat(parameterNames(serialization)).containsExactly("aasIds", "submodelIds",
                "includeConceptDescriptions");
        assertThat(serialization.getParameters().getFirst().getSchema().getItems().getFormat()).isEqualTo("byte");
        assertThat(serialization.getParameters().getFirst().getExplode()).isTrue();
    }

    @Test
    void operationIdsAreUniqueAndTagsListedOnce() {
        var openApi = document(writable(ApiVersion.V3_2));
        AasOpenApi.customizer(AasEndpoint.builder("/other").submodels(new FixtureProvider()).build())
                .customise(openApi);

        var ids = openApi.getPaths().values().stream().flatMap(item -> item.readOperations().stream())
                .map(Operation::getOperationId).toList();
        assertThat(ids).doesNotHaveDuplicates().contains("getWSubmodelsSubmodelIdentifierValue",
                "getOtherSubmodelsSubmodelIdentifierValue");
        assertThat(openApi.getTags()).extracting(t -> t.getName()).doesNotHaveDuplicates()
                .contains("Submodel Repository API", "Asset Administration Shell Repository API", "Description API");
    }

    @Test
    void theCustomizerKeepsWhatTheDocumentHasAndTheGroupReplacesIt() {
        var endpoint = AasEndpoint.builder("/api").submodels(new FixtureProvider()).build();
        var openApi = new OpenAPI().paths(new Paths().addPathItem("/app", new PathItem()));
        AasOpenApi.customizer(endpoint).customise(openApi);
        assertThat(openApi.getPaths()).containsKeys("/app", "/api/submodels");

        var group = AasOpenApi.group(endpoint);
        assertThat(group.getGroup()).isEqualTo("aas-api");
        assertThat(group.getDisplayName()).isEqualTo("AAS /api (V3.2)");
        var grouped = new OpenAPI().paths(new Paths().addPathItem("/api/health", new PathItem()));
        group.getOpenApiCustomizers().forEach(customizer -> customizer.customise(grouped));
        assertThat(grouped.getPaths()).doesNotContainKey("/api/health").containsKey("/api/submodels");
        assertThat(grouped.getInfo().getTitle()).isEqualTo("Asset Administration Shell API /api");
        assertThat(grouped.getInfo().getVersion()).isEqualTo("3.2");
        assertThat(grouped.getPaths().values().stream().flatMap(item -> item.readOperations().stream())
                .map(Operation::getOperationId).filter(Objects::isNull)).isEmpty();
    }
}
````

- [ ] **Step 3: Run it and see it fail**

````bash
mvn -B -q -Dgpg.skip=true -pl aas.server/aas.server.spring -am verify -Dtest=AasOpenApiTest -Dsurefire.failIfNoSpecifiedTests=false
````

Expected: `COMPILATION ERROR` … `cannot find symbol` … `AasOpenApi` (and `AasSchemas`).

- [ ] **Step 4: Write the schemas and the mapping**

Create `aas.server/aas.server.spring/src/main/java/org/eclipse/slm/aas/server/spring/openapi/AasSchemas.java`:

````java
package org.eclipse.slm.aas.server.spring.openapi;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.ExternalDocumentation;
import io.swagger.v3.oas.models.media.Schema;
import org.eclipse.slm.aas.core.version.ApiVersion;
import org.eclipse.slm.aas.server.core.endpoint.ServedOperation.Payload;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The component schemas of the AAS OpenAPI documents. The paging envelope, {@code Result}, {@code Message},
 * {@code BaseOperationResult} and {@code ServiceDescription} are described completely; the metamodel types
 * (shells, submodels, elements, references, ...) are named objects whose description points to the specification,
 * because their JSON schema is that of IDTA-01001 (written by AAS4J) and is not repeated here. Names follow the
 * specification's OpenAPI files ({@code GetSubmodelsResult}, {@code SubmodelElementValue}, ...).
 */
final class AasSchemas {

    static final String PREFIX = "#/components/schemas/";
    static final String SPECIFICATION = "https://github.com/admin-shell-io/aas-specs-api";

    /** What each metamodel payload is, for its description. */
    private static final Map<Payload, String> METAMODEL = new LinkedHashMap<>();

    static {
        METAMODEL.put(Payload.ASSET_ADMINISTRATION_SHELL, "An AssetAdministrationShell");
        METAMODEL.put(Payload.ASSET_INFORMATION, "The AssetInformation of a shell");
        METAMODEL.put(Payload.REFERENCE, "A Reference");
        METAMODEL.put(Payload.SUBMODEL, "A Submodel");
        METAMODEL.put(Payload.SUBMODEL_METADATA, "A Submodel without the values of its elements ($metadata)");
        METAMODEL.put(Payload.SUBMODEL_VALUE, "The ValueOnly serialization of a Submodel ($value)");
        METAMODEL.put(Payload.SUBMODEL_ELEMENT, "A SubmodelElement, distinguished by its modelType");
        METAMODEL.put(Payload.SUBMODEL_ELEMENT_METADATA, "A SubmodelElement without its value ($metadata)");
        METAMODEL.put(Payload.SUBMODEL_ELEMENT_VALUE, "The ValueOnly serialization of a SubmodelElement ($value)");
        METAMODEL.put(Payload.CONCEPT_DESCRIPTION, "A ConceptDescription");
        METAMODEL.put(Payload.OPERATION_REQUEST, "The request of an operation invocation");
        METAMODEL.put(Payload.OPERATION_REQUEST_VALUE_ONLY, "The ValueOnly request of an operation invocation");
        METAMODEL.put(Payload.OPERATION_RESULT, "The result of an operation invocation");
        METAMODEL.put(Payload.OPERATION_RESULT_VALUE_ONLY, "The ValueOnly result of an operation invocation");
        METAMODEL.put(Payload.ENVIRONMENT, "An Environment of shells, submodels and concept descriptions");
    }

    private AasSchemas() {
    }

    /** A schema of one JSON type, written as {@code type} in OpenAPI 3.0 and in {@code types} for 3.1. */
    static Schema<Object> typed(String type) {
        var schema = new Schema<Object>();
        schema.type(type).types(Set.of(type));
        return schema;
    }

    static Schema<Object> ref(String name) {
        return new Schema<Object>().$ref(PREFIX + name);
    }

    static Schema<Object> array(Schema<?> items) {
        return typed("array").items(items);
    }

    static Schema<Object> binary() {
        return typed("string").format("binary");
    }

    /** The schema of a payload in a JSON body: a reference to a component, or an array of idShort paths. */
    static Schema<Object> of(Payload payload) {
        return payload == Payload.PATH_LIST ? array(typed("string")) : ref(name(payload));
    }

    /** The component name of a payload; {@code PATH_LIST}, {@code FILE_UPLOAD} and {@code FILE_DOWNLOAD} have none. */
    static String name(Payload payload) {
        return switch (payload) {
            case ASSET_ADMINISTRATION_SHELL -> "AssetAdministrationShell";
            case ASSET_ADMINISTRATION_SHELL_PAGE -> "GetAssetAdministrationShellsResult";
            case ASSET_INFORMATION -> "AssetInformation";
            case REFERENCE -> "Reference";
            case REFERENCE_PAGE -> "GetReferencesResult";
            case SUBMODEL -> "Submodel";
            case SUBMODEL_PAGE -> "GetSubmodelsResult";
            case SUBMODEL_METADATA -> "SubmodelMetadata";
            case SUBMODEL_METADATA_PAGE -> "GetSubmodelsMetadataResult";
            case SUBMODEL_VALUE -> "SubmodelValue";
            case SUBMODEL_VALUE_PAGE -> "GetSubmodelsValueResult";
            case SUBMODEL_ELEMENT -> "SubmodelElement";
            case SUBMODEL_ELEMENT_PAGE -> "GetSubmodelElementsResult";
            case SUBMODEL_ELEMENT_METADATA -> "SubmodelElementMetadata";
            case SUBMODEL_ELEMENT_METADATA_PAGE -> "GetSubmodelElementsMetadataResult";
            case SUBMODEL_ELEMENT_VALUE -> "SubmodelElementValue";
            case SUBMODEL_ELEMENT_VALUE_PAGE -> "GetSubmodelElementsValueResult";
            case PATH_PAGE -> "GetPathItemsResult";
            case CONCEPT_DESCRIPTION -> "ConceptDescription";
            case CONCEPT_DESCRIPTION_PAGE -> "GetConceptDescriptionsResult";
            case OPERATION_REQUEST -> "OperationRequest";
            case OPERATION_REQUEST_VALUE_ONLY -> "OperationRequestValueOnly";
            case OPERATION_RESULT -> "OperationResult";
            case OPERATION_RESULT_VALUE_ONLY -> "OperationResultValueOnly";
            case BASE_OPERATION_RESULT -> "BaseOperationResult";
            case SERVICE_DESCRIPTION -> "ServiceDescription";
            case ENVIRONMENT -> "Environment";
            case PATH_LIST, FILE_UPLOAD, FILE_DOWNLOAD -> throw new IllegalArgumentException(payload + " has no component");
        };
    }

    /** Adds the component of a payload and the components it refers to, unless they exist. */
    static void add(Components components, Payload payload, ApiVersion version) {
        if (payload == Payload.PATH_LIST || payload == Payload.FILE_UPLOAD || payload == Payload.FILE_DOWNLOAD) {
            return;
        }
        if (payload.isPage()) {
            var entries = entries(payload);
            var entrySchema = entries == null ? typed("string") : ref(name(entries));
            if (entries != null) {
                add(components, entries, version);
            }
            addResult(components);
            put(components, name(payload), typed("object")
                    .description("A page of a list, in the paging envelope of the specification")
                    .addProperty("paging_metadata", ref("PagingMetadata"))
                    .addProperty("result", array(entrySchema)));
            return;
        }
        switch (payload) {
            case SERVICE_DESCRIPTION -> put(components, name(payload), typed("object")
                    .description("The service description: the profiles the endpoint serves")
                    .addProperty("profiles", array(typed("string"))));
            case BASE_OPERATION_RESULT -> {
                addResult(components);
                put(components, name(payload), typed("object")
                        .description("The state of an asynchronous operation execution")
                        .addProperty("executionState", strings("Initiated", "Running", "Completed", "Canceled",
                                "Failed", "Timeout"))
                        .addProperty("success", typed("boolean"))
                        .addProperty("messages", array(ref("Message"))));
            }
            default -> put(components, name(payload), metamodel(payload, version));
        }
    }

    /** {@code Result}, {@code Message} and {@code PagingMetadata}, which every document needs. */
    static void addResult(Components components) {
        put(components, "PagingMetadata", typed("object").addProperty("cursor", typed("string")
                .description("The cursor of the next page; absent on the last page")));
        put(components, "Message", typed("object")
                .addProperty("code", typed("string"))
                .addProperty("correlationId", typed("string"))
                .addProperty("messageType", strings("Undefined", "Info", "Warning", "Error", "Exception"))
                .addProperty("text", typed("string"))
                .addProperty("timestamp", typed("string")));
        put(components, "Result", typed("object").description("The error body of every answer with status 4xx or 5xx")
                .addProperty("messages", array(ref("Message"))));
    }

    private static Payload entries(Payload page) {
        return switch (page) {
            case ASSET_ADMINISTRATION_SHELL_PAGE -> Payload.ASSET_ADMINISTRATION_SHELL;
            case REFERENCE_PAGE -> Payload.REFERENCE;
            case SUBMODEL_PAGE -> Payload.SUBMODEL;
            case SUBMODEL_METADATA_PAGE -> Payload.SUBMODEL_METADATA;
            case SUBMODEL_VALUE_PAGE -> Payload.SUBMODEL_VALUE;
            case SUBMODEL_ELEMENT_PAGE -> Payload.SUBMODEL_ELEMENT;
            case SUBMODEL_ELEMENT_METADATA_PAGE -> Payload.SUBMODEL_ELEMENT_METADATA;
            case SUBMODEL_ELEMENT_VALUE_PAGE -> Payload.SUBMODEL_ELEMENT_VALUE;
            case CONCEPT_DESCRIPTION_PAGE -> Payload.CONCEPT_DESCRIPTION;
            case PATH_PAGE -> null;
            default -> throw new IllegalArgumentException(page + " is not a page");
        };
    }

    private static Schema<Object> metamodel(Payload payload, ApiVersion version) {
        var value = payload == Payload.SUBMODEL_ELEMENT_VALUE;
        var schema = value ? new Schema<Object>() : typed("object");
        return schema.description(METAMODEL.get(payload) + " in the JSON serialization of IDTA-01001 and IDTA-01002 "
                        + version + "; its schema is defined by the specification")
                .externalDocs(new ExternalDocumentation().description("Specification of the AAS API")
                        .url(SPECIFICATION));
    }

    private static Schema<Object> strings(String... values) {
        var schema = typed("string");
        schema._enum(List.of((Object[]) values));
        return schema;
    }

    private static void put(Components components, String name, Schema<?> schema) {
        if (components.getSchemas() == null || !components.getSchemas().containsKey(name)) {
            components.addSchemas(name, schema);
        }
    }
}
````

Create `aas.server/aas.server.spring/src/main/java/org/eclipse/slm/aas/server/spring/openapi/AasOpenApi.java`:

````java
package org.eclipse.slm.aas.server.spring.openapi;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.Operation;
import io.swagger.v3.oas.models.PathItem;
import io.swagger.v3.oas.models.Paths;
import io.swagger.v3.oas.models.headers.Header;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.media.Content;
import io.swagger.v3.oas.models.media.MediaType;
import io.swagger.v3.oas.models.media.Schema;
import io.swagger.v3.oas.models.parameters.Parameter;
import io.swagger.v3.oas.models.parameters.RequestBody;
import io.swagger.v3.oas.models.responses.ApiResponse;
import io.swagger.v3.oas.models.responses.ApiResponses;
import io.swagger.v3.oas.models.tags.Tag;
import org.eclipse.slm.aas.core.version.ApiVersion;
import org.eclipse.slm.aas.server.core.endpoint.AasEndpoint;
import org.eclipse.slm.aas.server.core.endpoint.ServedOperation;
import org.eclipse.slm.aas.server.core.endpoint.ServedOperation.Api;
import org.eclipse.slm.aas.server.core.endpoint.ServedOperation.Payload;
import org.eclipse.slm.aas.server.core.endpoint.ServedOperations;
import org.springdoc.core.customizers.OpenApiCustomizer;
import org.springdoc.core.models.GroupedOpenApi;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * OpenAPI documentation of {@link AasEndpoint}s for springdoc: the paths, parameters and schemas an endpoint actually
 * serves ({@link ServedOperations}), with the variables of its base path as path parameters.
 *
 * <p>{@code AasOpenApiAutoConfiguration} registers one {@link #group(AasEndpoint) group} per endpoint bean. An
 * application that builds its springdoc documents itself adds an endpoint to any document with
 * {@link #customizer(AasEndpoint)}.
 */
public final class AasOpenApi {

    private static final Map<Integer, String> REASONS = Map.ofEntries(Map.entry(200, "OK"),
            Map.entry(201, "Created"), Map.entry(202, "Accepted"), Map.entry(204, "No Content"),
            Map.entry(302, "Found: the result is ready at Location"), Map.entry(400, "Bad Request"),
            Map.entry(401, "Unauthorized"), Map.entry(403, "Forbidden"), Map.entry(404, "Not Found"),
            Map.entry(409, "Conflict"), Map.entry(413, "Payload Too Large"), Map.entry(500, "Internal Server Error"),
            Map.entry(503, "Service Unavailable"));

    private AasOpenApi() {
    }

    /**
     * The springdoc group name of an endpoint: {@code aas} and the segments of its base path, without braces,
     * joined by {@code -}; e.g. {@code aas-resources-resourceId} for {@code /resources/{resourceId}}, {@code aas}
     * for {@code /}.
     */
    public static String groupName(AasEndpoint endpoint) {
        var segments = Arrays.stream(endpoint.basePath().toString().split("/")).filter(s -> !s.isEmpty())
                .map(s -> s.replace("{", "").replace("}", "")).toList();
        return segments.isEmpty() ? "aas" : "aas-" + String.join("-", segments);
    }

    /**
     * The springdoc group of an endpoint: exactly its served operations (no controller of the application, even
     * below the base path), its schemas, and an {@link Info} naming base path and API version.
     */
    public static GroupedOpenApi group(AasEndpoint endpoint) {
        var basePath = endpoint.basePath().toString();
        return GroupedOpenApi.builder().group(groupName(endpoint))
                .displayName("AAS " + basePath + " (" + endpoint.apiVersion() + ")")
                .pathsToMatch(prefix(endpoint) + "/**")
                .addOpenApiMethodFilter(method -> false)
                .addOpenApiCustomizer(openApi -> {
                    openApi.setPaths(new Paths());
                    openApi.info(new Info().title("Asset Administration Shell API " + basePath)
                            .version(endpoint.apiVersion().major() + "." + endpoint.apiVersion().minor())
                            .description("The AAS API (IDTA-01002 Part 2, " + endpoint.apiVersion() + ") of the "
                                    + "endpoint " + basePath + ". Only the operations its providers serve are listed;"
                                    + " a resource whose provider lacks a capability the endpoint has answers 501."));
                    describe(openApi, endpoint);
                })
                .build();
    }

    /** Adds the endpoint's operations, schemas and tags to a document; what the document has stays. */
    public static OpenApiCustomizer customizer(AasEndpoint endpoint) {
        return openApi -> describe(openApi, endpoint);
    }

    static void describe(OpenAPI openApi, AasEndpoint endpoint) {
        if (openApi.getPaths() == null) {
            openApi.setPaths(new Paths());
        }
        if (openApi.getComponents() == null) {
            openApi.setComponents(new Components());
        }
        var version = endpoint.apiVersion();
        AasSchemas.addResult(openApi.getComponents());
        var prefix = prefix(endpoint);
        for (var served : ServedOperations.of(endpoint)) {
            var path = prefix + served.path();
            var item = openApi.getPaths().computeIfAbsent(path, p -> new PathItem());
            item.operation(PathItem.HttpMethod.valueOf(served.method()), operation(endpoint, path, served));
            served.requestBody().ifPresent(p -> AasSchemas.add(openApi.getComponents(), p, version));
            served.responseBody().ifPresent(p -> AasSchemas.add(openApi.getComponents(), p, version));
            var tag = tag(served.api());
            if (openApi.getTags() == null || openApi.getTags().stream().noneMatch(t -> t.getName().equals(tag))) {
                openApi.addTagsItem(new Tag().name(tag));
            }
        }
    }

    /** The base path without a trailing slash ({@code ""} for {@code /}). */
    private static String prefix(AasEndpoint endpoint) {
        var basePath = endpoint.basePath().toString();
        return basePath.endsWith("/") ? basePath.substring(0, basePath.length() - 1) : basePath;
    }

    private static Operation operation(AasEndpoint endpoint, String path, ServedOperation served) {
        var operation = new Operation().operationId(operationId(served.method(), path))
                .tags(List.of(tag(served.api())));
        var parameters = new ArrayList<Parameter>();
        for (var variable : endpoint.basePath().variableNames()) {
            parameters.add(new Parameter().in("path").name(variable).required(true)
                    .description("Variable of the endpoint's base path " + endpoint.basePath())
                    .schema(AasSchemas.typed("string")));
        }
        for (var name : served.pathParameters()) {
            parameters.add(new Parameter().in("path").name(name).required(true).description(describePath(name))
                    .schema(name.endsWith("Identifier") ? AasSchemas.typed("string").format("byte")
                            : AasSchemas.typed("string")));
        }
        for (var parameter : served.queryParameters()) {
            parameters.add(query(parameter));
        }
        operation.parameters(parameters);
        served.requestBody().ifPresent(body -> operation.requestBody(requestBody(body, endpoint.apiVersion())));
        var responses = new ApiResponses();
        for (var status : served.statuses()) {
            responses.addApiResponse(String.valueOf(status), response(served, status));
        }
        return operation.responses(responses);
    }

    private static String describePath(String name) {
        return switch (name) {
            case "aasIdentifier" -> "The id of the Asset Administration Shell, Base64URL-encoded (UTF-8)";
            case "submodelIdentifier" -> "The id of the submodel, Base64URL-encoded (UTF-8)";
            case "cdIdentifier" -> "The id of the concept description, Base64URL-encoded (UTF-8)";
            case "idShortPath" -> "The idShort path of the element, e.g. Sensors.Temperature or Readings[2]";
            case "handleId" -> "The handle of an asynchronous operation execution";
            default -> name;
        };
    }

    private static Parameter query(ServedOperation.Parameter parameter) {
        Schema<?> schema = switch (parameter) {
            case LIMIT -> AasSchemas.typed("integer").format("int32").minimum(java.math.BigDecimal.ONE);
            case LEVEL -> strings("deep", "core");
            case LEVEL_CORE -> strings("core");
            case EXTENT -> strings("withBlobValue", "withoutBlobValue");
            case INCLUDE_CONCEPT_DESCRIPTIONS -> AasSchemas.typed("boolean");
            case SEMANTIC_ID, ASSET_IDS, IS_CASE_OF, DATA_SPECIFICATION_REF, AAS_IDS, SUBMODEL_IDS ->
                    AasSchemas.typed("string").format("byte");
            case CURSOR, ID_SHORT -> AasSchemas.typed("string");
        };
        var description = switch (parameter) {
            case LIMIT -> "The maximum number of entries of the page";
            case CURSOR -> "The cursor of the next page, from paging_metadata";
            case SEMANTIC_ID -> "Only submodels with this semantic id (Base64URL-encoded)";
            case ASSET_IDS -> "Only shells with these asset ids: each the Base64URL-encoded JSON of a SpecificAssetId";
            case IS_CASE_OF, DATA_SPECIFICATION_REF -> "The Base64URL-encoded JSON of a Reference";
            case AAS_IDS -> "Shells to serialize (Base64URL-encoded ids); none: all";
            case SUBMODEL_IDS -> "Submodels to serialize (Base64URL-encoded ids); none: all";
            case INCLUDE_CONCEPT_DESCRIPTIONS -> "Whether to add the concept descriptions (default true)";
            default -> null;
        };
        var result = new Parameter().in("query").name(parameter.parameterName()).required(false)
                .description(description);
        if (parameter.repeatable()) {
            return result.schema(AasSchemas.array(schema)).explode(true);
        }
        return result.schema(schema);
    }

    private static Schema<?> strings(String... values) {
        var schema = AasSchemas.typed("string");
        schema._enum(List.of((Object[]) values));
        return schema;
    }

    private static RequestBody requestBody(Payload payload, ApiVersion version) {
        if (payload == Payload.FILE_UPLOAD) {
            var form = AasSchemas.typed("object").addProperty("file", AasSchemas.binary());
            var required = new ArrayList<>(List.of("file"));
            if (!version.isAtLeast(ApiVersion.V3_2)) {
                form.addProperty("fileName", AasSchemas.typed("string"));
                required.add("fileName");
            }
            form.required(required);
            return new RequestBody().required(true)
                    .content(new Content().addMediaType("multipart/form-data", new MediaType().schema(form)));
        }
        return new RequestBody().required(true)
                .content(new Content().addMediaType("application/json", new MediaType().schema(AasSchemas.of(payload))));
    }

    private static ApiResponse response(ServedOperation served, int status) {
        var response = new ApiResponse().description(REASONS.getOrDefault(status, String.valueOf(status)));
        if (status == 201 || status == 202 || status == 302) {
            response.addHeaderObject("Location", new Header().schema(AasSchemas.typed("string")));
        }
        if (status == 503) {
            response.addHeaderObject("Retry-After", new Header().schema(AasSchemas.typed("integer")));
        }
        if (status >= 400) {
            return response.content(new Content().addMediaType("application/json",
                    new MediaType().schema(AasSchemas.ref("Result"))));
        }
        var body = served.responseBody().orElse(null);
        if (body == null || (status != 200 && status != 201)) {
            return response;
        }
        var content = new Content();
        for (var mediaType : served.responseMediaTypes()) {
            content.addMediaType(mediaType, new MediaType().schema(
                    mediaType.equals("application/json") ? AasSchemas.of(body) : AasSchemas.binary()));
        }
        return response.content(content);
    }

    /** E.g. {@code getResourcesResourceIdAasSubmodelsSubmodelIdentifierValue}: unique per method and path. */
    static String operationId(String method, String path) {
        var words = Arrays.stream(path.split("[^A-Za-z0-9]+")).filter(w -> !w.isEmpty())
                .map(w -> Character.toUpperCase(w.charAt(0)) + w.substring(1)).collect(Collectors.joining());
        return method.toLowerCase(Locale.ROOT) + words;
    }

    private static String tag(Api api) {
        return switch (api) {
            case DESCRIPTION -> "Description API";
            case SERIALIZATION -> "Serialization API";
            case AAS_REPOSITORY -> "Asset Administration Shell Repository API";
            case AAS_SERVICE -> "Asset Administration Shell API";
            case SUBMODEL_REPOSITORY -> "Submodel Repository API";
            case CONCEPT_DESCRIPTION_REPOSITORY -> "Concept Description Repository API";
        };
    }
}
````

- [ ] **Step 5: Run the test**

````bash
mvn -B -q -Dgpg.skip=true -pl aas.server/aas.server.spring -am verify -Dtest=AasOpenApiTest -Dsurefire.failIfNoSpecifiedTests=false
````

Expected: `Tests run: 9, Failures: 0, Errors: 0, Skipped: 0` in `AasOpenApiTest.txt`.

- [ ] **Step 6: Commit**

````bash
git add pom.xml \
    aas.server/aas.server.spring/pom.xml \
    aas.server/aas.server.spring/src/main/java/org/eclipse/slm/aas/server/spring/openapi/AasSchemas.java \
    aas.server/aas.server.spring/src/main/java/org/eclipse/slm/aas/server/spring/openapi/AasOpenApi.java \
    aas.server/aas.server.spring/src/test/java/org/eclipse/slm/aas/server/spring/openapi/AasOpenApiTest.java
git commit -m "feat(spring): Describe the served operations of an endpoint as an OpenAPI document"
````


### Task 5: One springdoc group per `AasEndpoint` bean

**Files:**
- Create: `aas.server/aas.server.spring/src/main/java/org/eclipse/slm/aas/server/spring/openapi/AasOpenApiAutoConfiguration.java`
- Modify: `aas.server/aas.server.spring/src/main/resources/META-INF/spring/org.springframework.boot.autoconfigure.AutoConfiguration.imports`
- Test: `aas.server/aas.server.spring/src/test/java/org/eclipse/slm/aas/server/spring/openapi/AasOpenApiAutoConfigurationTest.java`
- Test: `aas.server/aas.server.spring/src/test/java/org/eclipse/slm/aas/server/spring/openapi/OpenApiHttpTest.java`

springdoc serves `/v3/api-docs/{group}` only if its `MultipleOpenApiSupportConfiguration` sees a `GroupedOpenApi` bean *while the configuration is read* (`@ConditionalOnBean`). The groups are therefore registered as bean definitions by an `ImportBeanDefinitionRegistrar`, in an auto-configuration ordered before springdoc's (Decision 6). The HTTP test uses the existing `TestApplication` of the module, whose endpoints are `/v32` (read-only, all kinds), `/w30/{tenant}` (writable, V3.0), `/resources/{resourceId}` (AAS Service form without AAS Repository) and others, next to the application controllers `/v32/health`, `/multi/shells` and `/resources/{resourceId}/shells`.

- [ ] **Step 1: Write the failing tests**

Create `aas.server/aas.server.spring/src/test/java/org/eclipse/slm/aas/server/spring/openapi/AasOpenApiAutoConfigurationTest.java`:

````java
package org.eclipse.slm.aas.server.spring.openapi;

import org.eclipse.slm.aas.server.core.endpoint.AasEndpoint;
import org.eclipse.slm.aas.server.spring.FixtureProvider;
import org.junit.jupiter.api.Test;
import org.springdoc.core.models.GroupedOpenApi;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.FilteredClassLoader;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.boot.test.context.runner.WebApplicationContextRunner;

import static org.assertj.core.api.Assertions.assertThat;

class AasOpenApiAutoConfigurationTest {

    private final WebApplicationContextRunner web = new WebApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(AasOpenApiAutoConfiguration.class))
            .withBean("submodelEndpoint", AasEndpoint.class,
                    () -> AasEndpoint.builder("/api/{tenant}").submodels(new FixtureProvider()).build())
            .withBean("otherEndpoint", AasEndpoint.class,
                    () -> AasEndpoint.builder("/other").submodels(new FixtureProvider()).build());

    @Test
    void registersOneGroupPerEndpointBean() {
        web.run(context -> {
            assertThat(context.getBeansOfType(GroupedOpenApi.class)).containsOnlyKeys(
                    "aasOpenApiGroup.submodelEndpoint", "aasOpenApiGroup.otherEndpoint");
            assertThat(context.getBean("aasOpenApiGroup.submodelEndpoint", GroupedOpenApi.class).getGroup())
                    .isEqualTo("aas-api-tenant");
            assertThat(context.getBean("aasOpenApiGroup.otherEndpoint", GroupedOpenApi.class).getGroup())
                    .isEqualTo("aas-other");
        });
    }

    @Test
    void canBeSwitchedOff() {
        web.withPropertyValues("aas.server.openapi.enabled=false")
                .run(context -> assertThat(context).doesNotHaveBean(GroupedOpenApi.class));
    }

    @Test
    void backsOffWithoutSpringdoc() {
        web.withClassLoader(new FilteredClassLoader(GroupedOpenApi.class))
                .run(context -> assertThat(context).doesNotHaveBean("aasOpenApiGroup.submodelEndpoint"));
    }

    @Test
    void backsOffOutsideServletWebApplications() {
        new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(AasOpenApiAutoConfiguration.class))
                .withBean("endpoint", AasEndpoint.class,
                        () -> AasEndpoint.builder("/api").submodels(new FixtureProvider()).build())
                .run(context -> assertThat(context).doesNotHaveBean(GroupedOpenApi.class));
    }
}
````

Create `aas.server/aas.server.spring/src/test/java/org/eclipse/slm/aas/server/spring/openapi/OpenApiHttpTest.java`:

````java
package org.eclipse.slm.aas.server.spring.openapi;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.eclipse.slm.aas.server.spring.TestApplication;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The springdoc groups of the {@link TestApplication}'s endpoints over HTTP: one per endpoint, with the served paths
 * only, and the application's own documentation unchanged.
 */
@SpringBootTest(classes = TestApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class OpenApiHttpTest {

    private static final ObjectMapper JSON = new ObjectMapper();

    @LocalServerPort
    int port;

    private HttpResponse<String> get(String path) throws Exception {
        return HttpClient.newHttpClient().send(HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .GET().build(), HttpResponse.BodyHandlers.ofString());
    }

    private JsonNode document(String group) throws Exception {
        var response = get("/v3/api-docs/" + group);
        assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
        return JSON.readTree(response.body());
    }

    private static List<String> paths(JsonNode document) {
        var paths = new ArrayList<String>();
        document.get("paths").fieldNames().forEachRemaining(paths::add);
        return paths;
    }

    @Test
    void servesOneGroupPerEndpointWithItsPathsOnly() throws Exception {
        var v32 = document("aas-v32");

        assertThat(v32.get("info").get("version").asText()).isEqualTo("3.2");
        assertThat(paths(v32)).contains("/v32/description", "/v32/shells/{aasIdentifier}", "/v32/aas",
                "/v32/submodels/{submodelIdentifier}/submodel-elements/{idShortPath}/$value",
                "/v32/concept-descriptions/{cdIdentifier}");
        assertThat(paths(v32)).allMatch(path -> path.startsWith("/v32/")).doesNotContain("/v32/health");
        var getSubmodel = v32.get("paths").get("/v32/submodels/{submodelIdentifier}").get("get");
        assertThat(getSubmodel.get("responses").get("200").get("content").get("application/json").get("schema")
                .get("$ref").asText()).isEqualTo("#/components/schemas/Submodel");
        assertThat(v32.get("paths").get("/v32/submodels").has("post")).isFalse();
        assertThat(v32.get("components").get("schemas").get("GetSubmodelsResult").get("properties")
                .has("paging_metadata")).isTrue();
        assertThat(v32.get("components").get("schemas").get("Submodel").get("type").toString()).contains("object");
    }

    @Test
    void documentsBasePathVariablesAndTheCapabilitiesOfWritableEndpoints() throws Exception {
        var w30 = document("aas-w30-tenant");

        var post = w30.get("paths").get("/w30/{tenant}/submodels").get("post");
        assertThat(post).isNotNull();
        assertThat(post.get("parameters").get(0).get("name").asText()).isEqualTo("tenant");
        assertThat(post.get("parameters").get(0).get("in").asText()).isEqualTo("path");
        assertThat(post.get("responses").has("201")).isTrue();
        assertThat(paths(w30)).contains("/w30/{tenant}/submodels/{submodelIdentifier}/submodel-elements/"
                + "{idShortPath}/invoke-async");
    }

    @Test
    void anAasServiceEndpointHasNoShellRepository() throws Exception {
        var resources = document("aas-resources-resourceId");

        assertThat(paths(resources)).contains("/resources/{resourceId}/aas", "/resources/{resourceId}/submodels")
                .noneMatch(path -> path.contains("/shells"));
    }

    @Test
    void keepsTheApplicationsOwnDocumentation() throws Exception {
        var response = get("/v3/api-docs");

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(paths(JSON.readTree(response.body()))).contains("/v32/health");
    }
}
````

- [ ] **Step 2: Run them and see them fail**

````bash
mvn -B -q -Dgpg.skip=true -pl aas.server/aas.server.spring -am verify -Dtest='AasOpenApi*Test,OpenApiHttpTest' -Dsurefire.failIfNoSpecifiedTests=false
````

Expected: `COMPILATION ERROR` … `cannot find symbol` … `AasOpenApiAutoConfiguration`.

- [ ] **Step 3: Write the auto-configuration and register it**

Create `aas.server/aas.server.spring/src/main/java/org/eclipse/slm/aas/server/spring/openapi/AasOpenApiAutoConfiguration.java`:

````java
package org.eclipse.slm.aas.server.spring.openapi;

import org.eclipse.slm.aas.server.core.endpoint.AasEndpoint;
import org.eclipse.slm.aas.server.spring.AasServerAutoConfiguration;
import org.springdoc.core.models.GroupedOpenApi;
import org.springframework.beans.factory.ListableBeanFactory;
import org.springframework.beans.factory.support.BeanDefinitionBuilder;
import org.springframework.beans.factory.support.BeanDefinitionRegistry;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.ImportBeanDefinitionRegistrar;
import org.springframework.core.type.AnnotationMetadata;

/**
 * Documents every {@link AasEndpoint} bean in its own springdoc group ({@link AasOpenApi#group(AasEndpoint)}), named
 * after its base path, e.g. {@code /v3/api-docs/aas-resources-resourceId}. Active when springdoc
 * ({@code springdoc-openapi-starter-common}, e.g. through {@code springdoc-openapi-starter-webmvc-ui}) is on the class
 * path; {@code aas.server.openapi.enabled=false} switches it off.
 *
 * <p>The groups are registered as bean definitions {@code aasOpenApiGroup.<endpoint bean name>} while the
 * configuration is read, before springdoc decides whether the application has groups, so that the group endpoints
 * exist even if the application defines no group itself. Therefore the endpoint beans must be defined by the
 * application's configuration (or an auto-configuration ordered before this one). Applications that define their own
 * groups keep them; {@link AasOpenApi#customizer(AasEndpoint)} adds an endpoint to any other document.
 */
@AutoConfiguration(after = AasServerAutoConfiguration.class,
        beforeName = "org.springdoc.webmvc.core.configuration.MultipleOpenApiSupportConfiguration")
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
@ConditionalOnClass(name = "org.springdoc.core.models.GroupedOpenApi")
@ConditionalOnBooleanProperty(name = "aas.server.openapi.enabled", matchIfMissing = true)
@Import(AasOpenApiAutoConfiguration.Groups.class)
public class AasOpenApiAutoConfiguration {

    /** The prefix of the bean names of the groups; the endpoint's bean name follows. */
    public static final String GROUP_BEAN_PREFIX = "aasOpenApiGroup.";

    /** Registers one {@link GroupedOpenApi} per {@link AasEndpoint} bean definition. */
    static class Groups implements ImportBeanDefinitionRegistrar {

        @Override
        public void registerBeanDefinitions(AnnotationMetadata metadata, BeanDefinitionRegistry registry) {
            if (!(registry instanceof ListableBeanFactory beanFactory)) {
                return;
            }
            for (var endpointName : beanFactory.getBeanNamesForType(AasEndpoint.class, true, false)) {
                var groupName = GROUP_BEAN_PREFIX + endpointName;
                if (registry.containsBeanDefinition(groupName)) {
                    continue;
                }
                registry.registerBeanDefinition(groupName, BeanDefinitionBuilder.genericBeanDefinition(
                        GroupedOpenApi.class,
                        () -> AasOpenApi.group(beanFactory.getBean(endpointName, AasEndpoint.class)))
                        .getBeanDefinition());
            }
        }
    }
}
````

Apply this patch to `aas.server/aas.server.spring/src/main/resources/META-INF/spring/org.springframework.boot.autoconfigure.AutoConfiguration.imports` (`git apply`):

````diff
diff --git a/aas.server/aas.server.spring/src/main/resources/META-INF/spring/org.springframework.boot.autoconfigure.AutoConfiguration.imports b/aas.server/aas.server.spring/src/main/resources/META-INF/spring/org.springframework.boot.autoconfigure.AutoConfiguration.imports
index c1948248734294a678e77bd439569929a4a9c362..df8cb228213849486c478234b86299d80d7580dd 100644
--- a/aas.server/aas.server.spring/src/main/resources/META-INF/spring/org.springframework.boot.autoconfigure.AutoConfiguration.imports
+++ b/aas.server/aas.server.spring/src/main/resources/META-INF/spring/org.springframework.boot.autoconfigure.AutoConfiguration.imports
@@ -1 +1,2 @@
 org.eclipse.slm.aas.server.spring.AasServerAutoConfiguration
+org.eclipse.slm.aas.server.spring.openapi.AasOpenApiAutoConfiguration
````

- [ ] **Step 4: Run the tests**

````bash
mvn -B -q -Dgpg.skip=true -pl aas.server/aas.server.spring -am verify -Dtest='AasOpenApi*Test,OpenApiHttpTest' -Dsurefire.failIfNoSpecifiedTests=false
````

Expected: `Tests run: 9` (`AasOpenApiTest`), `Tests run: 4` (`AasOpenApiAutoConfigurationTest`), `Tests run: 4` (`OpenApiHttpTest`), all without failures. `OpenApiHttpTest.keepsTheApplicationsOwnDocumentation` shows that the default `/v3/api-docs` still has exactly the application's controllers (`/v32/health`, `/multi/shells`, `/resources/{resourceId}/shells`): springdoc's router-function scan does not pick up `aasRouterFunction`.

````bash
mvn -B -q -Dgpg.skip=true -pl aas.server/aas.server.spring -am verify
````

Expected: success (the whole Spring module, about 1 min).

- [ ] **Step 5: Commit**

````bash
git add aas.server/aas.server.spring/src/main/java/org/eclipse/slm/aas/server/spring/openapi/AasOpenApiAutoConfiguration.java \
    aas.server/aas.server.spring/src/main/resources/META-INF/spring/org.springframework.boot.autoconfigure.AutoConfiguration.imports \
    aas.server/aas.server.spring/src/test/java/org/eclipse/slm/aas/server/spring/openapi/AasOpenApiAutoConfigurationTest.java \
    aas.server/aas.server.spring/src/test/java/org/eclipse/slm/aas/server/spring/openapi/OpenApiHttpTest.java
git commit -m "feat(spring): Register one springdoc group per AasEndpoint bean"
````


Tasks 6 – 10 (documentation and final verification) are in `2026-12-05-server-phase6-finish-part-b.md`.
