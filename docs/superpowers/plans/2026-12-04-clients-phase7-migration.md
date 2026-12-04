# Clients Redesign Phase 7: Migration, BOM and Documentation — Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Finish the clients redesign: remove the old `aas.clients` module and every BaSyx client dependency, remove the `aas.model` types that only the old clients used, add the BOM `aas.clients.bom` (with a consumer check against the Spring BOMs), and document the new clients (guide, migration guide, root README); then record the final decisions in the spec.

**Architecture:** No client code changes. The old module has no consumer inside this repository (verified below), so it can be deleted in one commit without breaking the build; the commits before it move the one helper that external consumers still need (`IDTASubmodelTemplates`) into `aas.model`. The BOM is a stand-alone POM (no `<parent>`, so importing it does not import the Spring Boot BOM) that manages the ten client modules, Feign, HttpClient 5 and aas4j; a `maven-invoker-plugin` project in `aas.clients.bom/src/it/` imports the BOM together with the Spring Boot and Spring Cloud BOMs and asserts the versions it gets. The documentation lives in `docs/clients/` and is linked from the root README.

**Tech Stack:** Java 21, Maven (3.8.7 locally, 3.9 on GitHub Actions), Spring Boot 4.2.0 BOM, Spring Cloud 2026.0.0, OpenFeign 13.19 with `feign-hc5` (Apache HttpClient 5.6.5) and `feign-form`, aas4j 2.0.2, maven-invoker-plugin 3.9.1 with Groovy post-build scripts, maven-help-plugin 3.5.1.

**Spec:** `docs/superpowers/specs/2026-12-03-aas-clients-redesign-design.md` (§1, §2, §3.1 – §3.13, §5 phase 7, §6). **Prerequisite:** phases 1 – 6 are merged (all ten client modules exist).

---

## Context for the engineer

### Repository and conventions

- Repo root: `/home/operation/Development/aas-sdk`. Multi-module Maven build; parent `pom.xml` (groupId `org.eclipse.slm`, artifactId `aas`, version `1.1.0-SNAPSHOT`). Modules today: `aas.clients` (old, removed by this plan), `aas.clients.core`, `aas.clients.submodel-registry`, `aas.clients.shell-registry`, `aas.clients.discovery`, `aas.clients.submodel-service`, `aas.clients.shell-service`, `aas.clients.submodel-repository`, `aas.clients.shell-repository`, `aas.clients.aasx-file`, `aas.clients.concept-description-repository`, `aas.model`, `aas.repositories`, `aas.test`.
- Work on the branch `feature/clients-phase7-migration`. Stay on it.
- **Commit messages must not contain any AI or co-author attribution** (no `Co-Authored-By`, no "Generated with", no session links). This applies to every commit of this plan, whatever a tool suggests.
- The working tree contains untracked files that are not part of this work: `.claude/` and `docs/superpowers/plans/2026-09-17-aas-operation-invoke.md`. Never commit them. Always `git add` explicit paths, never `git add -A` or `git add .`. Deletions are staged with `git rm`.
- Builds: `-Dgpg.skip=true` is needed for every build. None of the commands of this plan install anything into `~/.m2` (`mvn install` is not needed: the BOM check installs only into `aas.clients.bom/target/it-repo`). Integration tests (`*IntegrationTest`) need Docker. The first run of the BOM check downloads maven-invoker-plugin's Groovy dependencies and maven-help-plugin, so it needs network once.
- Documentation style (README, MIGRATION): short sentences, one idea per sentence, code in backticks, tables for mappings. Class names in prose are simple names once the package is clear.

### Verified facts (checked 2026-12-04 in a throwaway worktree of `6dce341`)

**Consumers of the old module inside this repository: none.** `grep -rn "org.eclipse.slm.aas.clients" --include=*.java --include=pom.xml` outside `aas.clients*/` finds nothing in `aas.model`, `aas.repositories`, `aas.test`, the root `pom.xml`, `README.md` or `.github/`. The dependency points the other way: `aas.clients/pom.xml` depends on `aas.repositories`, `aas.model` and (test) `aas.test`. The new client modules depend on none of `aas.clients`, `aas.model`, `aas.repositories` (only on `aas.test`, test scope). Deleting `aas.clients` and its `<module>` entry compiles and tests green.

**`.github/workflows`:** `build.yml` runs `mvn --batch-mode verify "-Dgpg.skip=true"` on the root; `publish-snapshot.yml` runs `mvn --batch-mode deploy -DskipTests …`. Neither names a module, so neither needs a change. Both will build and (for snapshots) deploy the new `aas.clients.bom`, and both run its invoker check (about 5 s; `-DskipTests` does not skip it, which is intended: a broken BOM must not be published).

**External consumers (local checkouts, read-only):** Eclipse SLM (`~/Development/slm`, checked out on `feature/docs-landing-page`, `aas.sdk.version` `1.0.0-SNAPSHOT`, `aas.aas4j.version` `1.0.2`), `aas-tool-server` and `aas-ai-assistant` use these old types (import counts, summed over the three; `.claude/` and `worktrees/` directories ignored):

| Old type | Uses |
|---|---|
| `submodelrepository.SubmodelRepositoryClient` / `…Factory` | 16 / 9 |
| `submodelregistry.SubmodelRegistryClient` / `…Factory` | 12 / 16 |
| `shellregistry.AasRegistryClient` / `…Factory` | 13 / 8 |
| `shellrepository.AasRepositoryClient` / `…Factory` | 14 / 14 |
| `base.FeignResponseException` | 8 (catch blocks; SLM also has its own `org.eclipse.slm.common.restclient.feign.FeignResponseException`) |
| `submodelservice.SubmodelServiceClient` | 2 |
| `utils.SubmodelUtils` / `utils.ShellUtils` | 2 / 1 |
| `IDTASubmodelTemplates` | 3 SLM classes, through `import org.eclipse.slm.aas.clients.*;` (nameplate semantic ids) |
| `conceptdescriptionrepository.ConceptDescriptionRepositoryClient` | 1 |
| `auth.JwtAuthenticationTokenAuthRequestInterceptor` | 1 |
| `aas.model`: `shellrepository.exceptions.ShellNotFoundException` | 6 (thrown and caught by SLM's own server code) |
| `aas.model`: `shellregistry.requests.GetAllShellDescriptorsFilter`, `shellregistry.respones.GetAssetAdministrationShellDescriptorsResult`, `shellregistry.respones.GetSubmodelDescriptorsResult` | 4 / 4 / 2 (arguments and results of old `AasRegistryClient` calls) |
| `aas.model`: `shellrepository.exceptions.SubmodelRuntimeException` | 1 (catch around an old `SubmodelRepositoryClient` call) |

No external code imports a BaSyx client class (`org.eclipse.digitaltwin.basyx.*client*`). SLM does import BaSyx `basyx.http`, `basyx.core` and `basyx.submodelservice` classes (`Base64UrlEncodedIdentifier`, `ElementDoesNotExistException`, `PaginationInfo`, `SubmodelService`, ...), among others in `resource_management.common`, which gets them only through `aas.clients` → `aas.repositories` (see below).

**Inventory of the old module** (`aas.clients/src/main/java`, package prefix `org.eclipse.slm.aas.clients.`):

| Old class | Role | New equivalent | Decision |
|---|---|---|---|
| `IDTASubmodelTemplates` | three IDTA semantic-id constants | none | **Move** unchanged to `aas.model` as `org.eclipse.slm.aas.model.IDTASubmodelTemplates` (Task 1). SLM uses it in four classes; semantic ids are model knowledge, not client code. |
| `auth.AuthRequestInterceptor`, `auth.ApiKeyAuthRequestInterceptor`, `auth.BasicAuthRequestInterceptor`, `auth.BearerTokenAuthRequestInterceptor`, `auth.JwtAuthenticationTokenAuthRequestInterceptor`, `auth.OAuth2AuthRequestInterceptor` | `Authorization` header interceptors | `org.eclipse.slm.aas.clients.core.auth.*`, same simple names and constructors (phase 1; OAuth2 hardened: timeouts, form-encoded credentials) | Drop. Migration: change the package. |
| `base.CustomAasJsonSerializer` | compact aas4j JSON writer | `core.http.AasJson` / `AasJsonEncoder` (internal) | Drop. |
| `base.FeignClientFactory` | Feign target factory (`HttpURLConnection`) | `core.http.AasFeignClientFactory` (internal, HttpClient 5) | Drop. |
| `base.FeignResponseException` | exception for every HTTP error | `core.error.AasClientException` and subclasses (`NotFoundException`, `ConflictException`, …) | Drop. Migration maps the getters. |
| `base.ResponseErrorDecoder` | error decoder | `core.error.AasErrorDecoder` (internal) | Drop. |
| `conceptdescriptionrepository.ConceptDescriptionRepositoryClient` | WebClient-based `@Component` | same FQCN in `aas.clients.concept-description-repository`, plus `ConceptDescriptionRepositoryClientFactory` | Replaced (phase 6). |
| `discovery.DiscoveryApiClient`, `discovery.DiscoveryClient` | discovery lookups | `discovery.AasDiscoveryClient`, `AasDiscoveryClientFactory` (renamed, spec §2) | Replaced (phase 2). |
| `shellregistry.AasRegistryApiClient`, `AasRegistryClient`, `AasRegistryClientFactory` | AAS registry | same FQCNs for client and factory in `aas.clients.shell-registry` | Replaced (phase 2). |
| `shellrepository.AasRepositoryClient`, `AasRepositoryClientFactory` | AAS repository (BaSyx `ConnectedAasRepository`) | same FQCNs in `aas.clients.shell-repository` | Replaced (phase 5). |
| `submodelregistry.SubmodelRegistryApiClient`, `SubmodelRegistryClient`, `SubmodelRegistryClientFactory` | submodel registry | same FQCNs in `aas.clients.submodel-registry` | Replaced (phase 1). |
| `submodelrepository.SubmodelRepositoryClient`, `SubmodelRepositoryClientFactory`, `SubmodelRepositoryQueryApiClient` | submodel repository (BaSyx `ConnectedSubmodelRepository` + WebClient + Feign query) | same FQCNs in `aas.clients.submodel-repository`; query → `querySubmodels` | Replaced (phase 5). |
| `submodelrepository.SubmodelSanitizer` | rewrote idShorts and truncated values before every upload | none | **Drop** (spec §5: not ported). It silently changed user data; the new clients send the model as given and the server validates it. |
| `submodelservice.SubmodelOperationInvoker` | invoke an operation from a descriptor | `SubmodelEndpoints.forDescriptor(descriptor, auth).invokeOperation(path, request)` | Drop (spec 3.11/3.12). |
| `submodelservice.SubmodelServiceClient` | submodel service (BaSyx `ConnectedSubmodelService`) | same FQCN in `aas.clients.submodel-service` | Replaced (phase 4). |
| `utils.ClientUtils` | BaSyx `ApiClient` factory, trust-all `java.net.http` builder | `core.http.HttpClients` / `InsecureClient` (internal) | Drop. |
| `utils.ShellUtils.createShellDescriptorForShell(aas, scheme, href)` | build an AAS descriptor from a shell | none | **Drop**; MIGRATION.md contains the 20-line replacement. Porting it is an open question for the user (it is registration convenience, not an API client). |
| `utils.SubmodelUtils.createSubmodelDescriptorForSubmodel(sm, scheme, href)`, `findSubmodelElement(elements, path)` | build a submodel descriptor; walk elements locally | none (server-side lookup: `submodel(id).findSubmodelElement(path)`) | **Drop**; MIGRATION.md contains the replacement. Same open question. |

Old tests (`aas.clients/src/test`, 12 classes, 52 tests in the phase 6 build) and where their behaviour is covered now: `ClientTimeoutTests` → `AasFeignClientFactoryTest.appliesReadTimeoutWithoutRetrying`, `AasClientConfigTest`; `ClientUtilsTlsTests`, `ConceptDescriptionRepositoryClientTlsTests` (and `self-signed-test.p12`) → `HttpClientsTest` (`rejectsSelfSignedCertificateByDefault`, `insecureClientAcceptsSelfSignedCertificateAndAnyHostName`); `ReadClientRequestTests`, `AasRegistryApiClientTests`, `SubmodelRegistryApiClientTests`, `ConceptDescriptionRepositoryClientGetTests` → the `*ClientRequestTest`s of the new modules; `AasRepositoryClientFactoryFromShellDescriptorTests` → `AasEndpointsTest`; `SubmodelOperationInvokerTests`, `SubmodelServiceClientInvokeOperationTests`, `SubmodelRepositoryClientInvokeOperationTests` → `SubmodelEndpointsTest`, `SubmodelServiceClientOperationTest`; `SubmodelSanitizerTests` → dropped with the class. **Nothing is ported.**

**`aas.model` inventory** (`org.eclipse.slm.aas.model.` …):

| Type | Used by (this repo) | Used externally | Decision |
|---|---|---|---|
| `shared.PagedResult`, `shared.PagedResultPagingMetadata`, `shared.GenericPagedResult` | base classes of the result types below; old `DiscoveryApiClient` | — | **Keep** (needed by the kept results). |
| `submodelrepository.responses.SubmodelQueryResult` | `aas.repositories` `SubmodelRepositoryQueryApi`; old client | — | **Keep**. |
| `submodelregistry.respones.GetSubmodelDescriptorsResult` | `aas.repositories` `SubmodelRegistryHTTPApi` | — | **Keep**. |
| `submodelrepository.exceptions.SubmodelNotFoundException` | `aas.repositories` `SubmodelRepositoryRestControllerExceptionHandler` | — | **Keep**. |
| `shellrepository.exceptions.ShellNotFoundException` | nobody | SLM server code (6 uses) | **Keep** (a `@ResponseStatus(404)` server exception, not a client DTO). |
| `submodelregistry.exceptions.SubmodelDescriptorNotFoundException` | nobody | nobody | **Keep** (a `@ResponseStatus(404)` server-side companion of `SubmodelRegistryHTTPApi`, never used by the old clients; not in scope). Recorded as an open question. |
| `discovery.AssetLink` | old `DiscoveryClient` only | — | **Remove** (new: `org.eclipse.slm.aas.clients.discovery.AssetLink` record). |
| `discovery.expcetions.DiscoveryClientRuntimeException` | old `DiscoveryClient` only | — | **Remove**. |
| `discovery.respones.GetAasIdsByAssetLinkResults` | old `DiscoveryApiClient` only | — | **Remove**. |
| `shellregistry.exceptions.ShellDescriptorNotFoundException` | old `AasRegistryClient` only | — | **Remove** (new: `org.eclipse.slm.aas.clients.shellregistry.ShellDescriptorNotFoundException`). |
| `shellregistry.exceptions.SubmodelDescriptorNotFoundException` | old `AasRegistryClient` only | — | **Remove** (new: `…shellregistry.ShellSubmodelDescriptorNotFoundException`). |
| `shellregistry.requests.GetAllShellDescriptorsFilter` | old `AasRegistryClient` only | SLM, as an old-client argument | **Remove** (new: `ShellDescriptorFilter` + `PageRequest`). |
| `shellregistry.respones.GetAssetAdministrationShellDescriptorsResult` | old `AasRegistryClient` only | SLM, as an old-client result | **Remove** (new: `Page<AssetAdministrationShellDescriptor>`). |
| `shellregistry.respones.GetSubmodelDescriptorsResult` | old registry clients only | SLM, as an old-client result | **Remove** (new: `Page<SubmodelDescriptor>`). |
| `shellrepository.exceptions.SubmodelRuntimeException` | old `SubmodelRepositoryClient` only (thrown) | SLM, in a `catch` around an old-client call | **Remove** (new: `AasClientException`). |

The removed types exist only as arguments, results or exceptions of old-client methods; external code that uses them must change those calls anyway. Deleting them leaves `aas.model` with the packages `shared`, `shellrepository`, `submodelregistry`, `submodelrepository` and the moved `IDTASubmodelTemplates`. `aas.model` compiles, and `aas.repositories` compiles and passes its 12 tests after the removal.

**`aas.repositories`** declares `org.eclipse.digitaltwin.basyx:basyx.submodelrepository-client` (compile) but imports nothing from a BaSyx client package (it uses `basyx.core`, `basyx.http`, `basyx.submodelservice-core` classes, which come from `basyx.submodelrepository-core`/`-http`). Removing the dependency compiles and its 12 tests pass. `mvn dependency:tree` of `aas.repositories` before and after (diffed): the removal drops these compile-scope transitive dependencies, and nothing else changes:

| Dropped from `aas.repositories` (compile scope) | Note |
|---|---|
| `basyx.submodelrepository-client`, `basyx.submodelservice-client`, `basyx.client`, `basyx.authorization` | BaSyx client side; no external code imports them |
| `spring-boot-starter-security`, `spring-boot-starter-oauth2-resource-server`, `spring-security-{config,core,crypto,web,oauth2-core,oauth2-jose,oauth2-resource-server}`, `spring-boot-security*` | `aas.repositories` uses no Spring Security class |
| `spring-boot-actuator`, `spring-boot-actuator-autoconfigure`, `spring-boot-health` | unused |
| `spring-boot-starter-validation`, `spring-boot-validation` | `jakarta.validation-api` and `hibernate-validator` stay (through BaSyx `http`) |
| `jackson-datatype-jsr310`, `jackson-databind-nullable`, `org.json:json`, `reflections`, `javassist` | unused |
| `httpclient` 4.5, `httpcore` 4.4, `httpmime`, `nimbus-jose-jwt`, `oauth2-oidc-sdk`, `content-type`, `lang-tag`, `jcip-annotations`, `jsr305` | unused |

Applications that got one of these only through `aas.repositories` must declare it; MIGRATION.md says so, and it is an open question for the user.

**What the old module brought to its consumers.** `aas.clients` depended on `aas.repositories`, `aas.model`, `spring-webflux`, `spring-cloud-starter-openfeign`, `aas4j-dataformat-aasx` and five BaSyx client artifacts. The new modules bring none of them (core: `feign-core`, `feign-jackson`, `feign-hc5`, `feign-form`, `aas4j-dataformat-json`, `spring-context`, `spring-cloud-commons`, `slf4j-api`, optional Spring Security). In Eclipse SLM, `resource_management.common`, `resource_management.features.metrics`, `resource_management.features.device-integration.firmware-update` and `information_service.service.app` declare `aas.clients` but not `aas.repositories`; SLM code in `resource_management.common` imports BaSyx `basyx.http`/`basyx.core`/`basyx.submodelservice` classes (for example `Base64UrlEncodedIdentifier`, `ElementDoesNotExistException`). Those modules must declare `aas.repositories` (or the BaSyx artifacts) themselves after the migration; MIGRATION.md has a table for this.

**Root `pom.xml`:** `mapstruct.version` is used only by `aas.clients` and is removed with it. `basyx.version` stays (`aas.repositories`). `${junit-jupiter.version}` and `${jacoco.version}` in `<dependencyManagement>` are undefined, but harmless (unused, not imported); they predate the redesign and are left alone.

**Publishing:** every jar module except `aas.test` binds `maven-source-plugin` (`jar-no-fork`) and `maven-javadoc-plugin` (`jar`, `doclint` none); the root binds `central-publishing-maven-plugin` 0.10.0 (`extensions`) and `maven-gpg-plugin` (`sign`, skipped with `-Dgpg.skip=true`). Maven Central rejects jar artifacts without sources and javadoc jars, so `aas.test`, which is deployed with the reactor, could be snapshot-published but not released. Task 5 adds both plugins to it (javadoc builds with `doclint` none; checked).

**BOM facts:**

- `spring-cloud-dependencies:2026.0.0` imports `spring-cloud-openfeign-dependencies:5.1.0`, which imports `feign-bom:13.17` (manages every Feign artifact at 13.17).
- When two imported BOMs manage the same artifact, **the first import wins**. Checked with the consumer project of Task 6: `aas.clients.bom` before `spring-cloud-dependencies` → Feign 13.19; `aas.clients.bom` after it → Feign 13.17 (`feign-core`, `-jackson`, `-slf4j`, `-hc5`, `-form`). The README therefore says to import the BOM first. A consumer that uses `spring-boot-starter-parent` as parent is unaffected for Feign (Spring Boot does not manage Feign).
- Spring Boot 4.2.0 manages `httpclient5` 5.6.5 and `httpcore5`/`httpcore5-h2` 5.4.4; `feign-parent:13.19` uses `httpclient5` 5.6.5. The core resolves exactly these versions today (`mvn -pl aas.clients.core dependency:tree`).
- Maven 3.8/3.9 cannot import a BOM from the same reactor (import POMs must come from a repository), so a module of this build cannot check the BOM. The check is a `maven-invoker-plugin` project: `invoker:install` puts the BOM into `aas.clients.bom/target/it-repo`, the project resolves everything else from the caller's local repository through `src/it/settings.xml` (`@localRepositoryUrl@`), and runs `maven-help-plugin:effective-pom`; `verify.groovy` reads the managed versions from `effective-pom.xml`. `effective-pom` builds the model only, so the client jars need not be installed. The check runs in `mvn verify` of the root (and of the BOM alone) in about 5 s.

**Test counts.** Before this plan (phase 6 build): `aas.clients.core` 482, `aas.clients.aasx-file` 42, `aas.clients.concept-description-repository` 40, `aas.clients.discovery` 44, `aas.clients.shell-registry` 86, `aas.clients.submodel-registry` 53, `aas.clients.submodel-service` 82, `aas.clients.shell-service` 38, `aas.clients.submodel-repository` 43, `aas.clients.shell-repository` 34, old `aas.clients` 52, `aas.repositories` 12, `aas.test` 1 (skipped), `aas.model` none. After this plan (full `mvn clean verify -Dgpg.skip=true` of a throwaway worktree with all changes of this plan, 2026-12-04): `aas.clients.core` 482, `aas.clients.aasx-file` 42, `aas.clients.concept-description-repository` 40, `aas.clients.discovery` 44, `aas.clients.shell-registry` 86, `aas.clients.submodel-registry` 53, `aas.clients.submodel-service` 82, `aas.clients.shell-service` 38, `aas.clients.submodel-repository` 43, `aas.clients.shell-repository` 34 (all unchanged), `aas.model` 1 (new), `aas.repositories` 12, `aas.test` 1 (skipped), `aas.clients.bom` invoker check 1 passed; old `aas.clients` (52) is gone.

**Documentation snippets.** The Java code in `docs/clients/README.md` and `docs/clients/MIGRATION.md` was compiled against the client modules (`javac` with their `target/classes` and compile classpath, plus `spring-security-oauth2-resource-server` for `JwtAuthenticationToken`) while this plan was written. The ValueOnly path example and the query JSON were also run (`ValueOnly.parse(...).get("TechnicalData.MaxTemperature").asInt()`, `AasQuery.parse(...)`).

### Decisions

- **Order of the commits.** Consumers first, then removals: move `IDTASubmodelTemplates` into `aas.model` (additive; the only old class that external code needs and that has no new counterpart) → delete `aas.clients` → drop the unused BaSyx client dependency of `aas.repositories` → delete the client-only `aas.model` types (only the deleted module used them) → publishing fix for `aas.test` → BOM → docs → spec. Nothing in the repository uses the old module, so the build stays green after every commit; each task ends with a build of the affected modules.
- **Removal is the default** (the user wants the old module replaced; spec §1 non-goal: no backwards compatibility). Nothing is kept deprecated. 1.1.0 is the breaking release; SLM is on 1.0.0-SNAPSHOT and migrates in one step with MIGRATION.md. The conservative alternatives are listed as open questions instead of being decided silently.
- **Old classes without a new counterpart.** `IDTASubmodelTemplates` moves to `aas.model` (external use, belongs to the model). `SubmodelSanitizer` is dropped (spec §5). `SubmodelUtils`/`ShellUtils` are dropped; MIGRATION.md shows equivalent code (open question: port them as descriptor helpers?). `FeignClientFactory`, `CustomAasJsonSerializer`, `ResponseErrorDecoder`, `ClientUtils` are internals that core replaced. All old tests are dropped: the behaviour they pinned is covered by the new modules' tests (table above).
- **`aas.model`:** remove exactly the nine types that exist only for old-client signatures; keep everything `aas.repositories` uses, the server-side `ShellNotFoundException` (SLM throws it) and the unused server-side `submodelregistry.exceptions.SubmodelDescriptorNotFoundException` (not client-only; open question).
- **BOM content.** The ten client modules at `${project.version}`; Feign `feign-core`, `feign-jackson`, `feign-slf4j`, `feign-hc5`, `feign-form` at 13.19 (spec §2); `httpclient5` 5.6.5 and `httpcore5`, `httpcore5-h2` 5.4.4 (spec 3.9 requires 5.4+; managing httpcore5 too keeps client and core in step); aas4j `aas4j-model`, `aas4j-dataformat-core`, `aas4j-dataformat-json` at 2.0.2. aas4j is **pinned, not imported**: aas4j publishes no BOM, and a consumer that also uses `aas.repositories` gets older aas4j versions transitively through BaSyx; managing them keeps the clients' model types consistent. (SLM manages aas4j itself, at 1.0.2; its own `<dependencyManagement>` entry wins over any import, so SLM must raise it to 2.0.2 — see MIGRATION.md and the open questions.) Jackson, Spring and SLF4J are not managed: the consumer's Spring Boot BOM owns them.
- **BOM without parent.** As the spec requires. Consequences: it repeats the publishing metadata (name, description, url, licenses, developers, scm) and the `central-publishing-maven-plugin` and `maven-gpg-plugin` configuration of the root, and its version and the Feign/aas4j versions are literals that must change together with the root. The BOM's comments say so, and Task 6, Step 8 checks with `grep` that the versions match the root.
- **BOM check in the build, not a manual step.** A regression (someone removes a Feign pin, or Spring Cloud starts managing an artifact the BOM forgot) fails `mvn verify` locally and in CI. Task 6 writes the check first and shows that it fails while the Feign pins are missing.
- **Documentation location.** Root `README.md` stays the landing page: module overview, a short quick start, links. The full clients guide is `docs/clients/README.md` and the migration guide `docs/clients/MIGRATION.md`. Reasons: the guide covers ten modules, so it belongs to none of them; the old `aas.clients` directory disappears; `docs/` is where the project keeps its documents (today the design spec and the plans) and is versioned with the code; GitHub renders `docs/clients/README.md` when the folder is opened. A section in the root README would make the landing page several hundred lines long.
- **CI:** no workflow change (see facts). The BOM is deployed by `publish-snapshot.yml` like every other module.
- **Spring wiring** stays as it is: the factories are `@Component`s, found by component scanning of `org.eclipse.slm.aas.clients` (as the old ones). No auto-configuration is added in this phase (not in the spec); the README shows `@ComponentScan` and `@Import`.

## File structure

```
pom.xml                                                    (modify: remove <module>aas.clients</module> and
                                                             mapstruct.version; add <module>aas.clients.bom</module>)
aas.clients/                                               (delete: whole module, 31 main classes, 12 test classes,
                                                             1 test resource)
aas.model/src/main/java/org/eclipse/slm/aas/model/
    IDTASubmodelTemplates.java                             (create: moved from the old module)
    discovery/AssetLink.java                               (delete)
    discovery/expcetions/DiscoveryClientRuntimeException.java   (delete)
    discovery/respones/GetAasIdsByAssetLinkResults.java    (delete)
    shellregistry/exceptions/ShellDescriptorNotFoundException.java      (delete)
    shellregistry/exceptions/SubmodelDescriptorNotFoundException.java   (delete)
    shellregistry/requests/GetAllShellDescriptorsFilter.java            (delete)
    shellregistry/respones/GetAssetAdministrationShellDescriptorsResult.java   (delete)
    shellregistry/respones/GetSubmodelDescriptorsResult.java            (delete)
    shellrepository/exceptions/SubmodelRuntimeException.java           (delete)
aas.model/src/test/java/org/eclipse/slm/aas/model/
    IDTASubmodelTemplatesTest.java                         (create: pins the moved constants)
aas.repositories/pom.xml                                   (modify: remove basyx.submodelrepository-client)
aas.test/pom.xml                                           (modify: source and javadoc jars)
aas.clients.bom/pom.xml                                    (create: the BOM, no parent)
aas.clients.bom/src/it/settings.xml                        (create: resolve from the caller's local repository)
aas.clients.bom/src/it/spring-cloud-consumer/pom.xml       (create: consumer importing BOM + Spring BOMs)
aas.clients.bom/src/it/spring-cloud-consumer/invoker.properties   (create: goal help:effective-pom)
aas.clients.bom/src/it/spring-cloud-consumer/verify.groovy (create: asserts the managed versions)
docs/clients/README.md                                     (create: the clients guide)
docs/clients/MIGRATION.md                                  (create: migration from aas.clients)
README.md                                                  (modify: module overview, quick start, links)
docs/superpowers/specs/2026-12-03-aas-clients-redesign-design.md   (modify: phase 7 done, final decisions)
```

---

## Tasks

### Task 1: Move `IDTASubmodelTemplates` into `aas.model`

**Files:**
- Create: `aas.model/src/main/java/org/eclipse/slm/aas/model/IDTASubmodelTemplates.java`
- Test: `aas.model/src/test/java/org/eclipse/slm/aas/model/IDTASubmodelTemplatesTest.java`

The old class (`aas.clients/src/main/java/org/eclipse/slm/aas/clients/IDTASubmodelTemplates.java`) stays until Task 2 deletes the module; the two classes live in different packages, so they do not clash.

- [ ] **Step 1: Write the failing test**

`aas.model` has no tests yet; the root POM already provides JUnit 5 and AssertJ in test scope.

```java
package org.eclipse.slm.aas.model;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class IDTASubmodelTemplatesTest {

    @Test
    void keepsTheSemanticIdsOfTheRemovedClientsModule() {
        assertThat(IDTASubmodelTemplates.NAMEPLATE_V2_SUBMODEL_SEMANTIC_ID)
                .isEqualTo("https://admin-shell.io/zvei/nameplate/2/0/Nameplate");
        assertThat(IDTASubmodelTemplates.NAMEPLATE_V3_SUBMODEL_SEMANTIC_ID)
                .isEqualTo("https://admin-shell.io/idta/nameplate/3/0/Nameplate");
        assertThat(IDTASubmodelTemplates.SOFTWARE_NAMEPLATE_SUBMODEL_SEMANTIC_ID)
                .isEqualTo("https://admin-shell.io/idta/SoftwareNameplate/1/0");
    }
}
```

- [ ] **Step 2: Run the test to verify it fails**

Run: `mvn -pl aas.model test -Dgpg.skip=true 2>&1 | grep -E 'Tests run:|ERROR|BUILD' | tail -10`
Expected: `COMPILATION ERROR` — `cannot find symbol … IDTASubmodelTemplates`.

- [ ] **Step 3: Create the class**

The content is the old class with the new package and a Javadoc. Keep it a plain public class with public constants (not `final`, no private constructor), so that it stays a drop-in replacement: consumers only change the import.

```java
package org.eclipse.slm.aas.model;

/**
 * Semantic ids of IDTA submodel templates used by Eclipse SLM.
 *
 * <p>Moved here unchanged from {@code org.eclipse.slm.aas.clients.IDTASubmodelTemplates} of the removed
 * {@code aas.clients} module.
 */
public class IDTASubmodelTemplates {

    public final static String NAMEPLATE_V2_SUBMODEL_SEMANTIC_ID = "https://admin-shell.io/zvei/nameplate/2/0/Nameplate";
    public final static String NAMEPLATE_V3_SUBMODEL_SEMANTIC_ID = "https://admin-shell.io/idta/nameplate/3/0/Nameplate";

    public final static String SOFTWARE_NAMEPLATE_SUBMODEL_SEMANTIC_ID = "https://admin-shell.io/idta/SoftwareNameplate/1/0";

}
```

- [ ] **Step 4: Run the test to verify it passes**

Run: `mvn -pl aas.model test -Dgpg.skip=true 2>&1 | grep -E 'Tests run:|ERROR|BUILD' | tail -10`
Expected: `Tests run: 1, Failures: 0, Errors: 0, Skipped: 0`; `BUILD SUCCESS`.

- [ ] **Step 5: Commit**

```bash
git add aas.model/src/main/java/org/eclipse/slm/aas/model/IDTASubmodelTemplates.java \
        aas.model/src/test/java/org/eclipse/slm/aas/model/IDTASubmodelTemplatesTest.java
git commit -m "feat(model): Move IDTASubmodelTemplates from the old clients module into aas.model"
```

---

### Task 2: Remove the old `aas.clients` module

**Files:**
- Delete: `aas.clients/` (the whole directory: `pom.xml`, 31 classes under `src/main/java`, 12 test classes under `src/test/java`, `src/test/resources/self-signed-test.p12`)
- Modify: `pom.xml` (module list, properties)

- [ ] **Step 1: Confirm again that nothing uses the old module**

Run: `grep -rln "org.eclipse.slm.aas.clients\.\(auth\|base\|utils\|IDTASubmodelTemplates\)\|<artifactId>aas.clients</artifactId>" --include=*.java --include=pom.xml . | grep -vE '^(\./)?(aas\.clients|\.claude)/'`
Expected: no output. (The packages `auth`, `base`, `utils` and the class `IDTASubmodelTemplates` exist only in the old module; the other old packages are shared with the new modules by design.)

Run: `grep -rn "aas.clients" .github/`
Expected: no output.

- [ ] **Step 2: Delete the module**

```bash
git rm -r -q aas.clients
rm -rf aas.clients
```

(`rm -rf` removes an ignored `target/` directory that `git rm` leaves behind.)

- [ ] **Step 3: Remove the module entry and the property only it used**

In `pom.xml`, delete the line

```xml
        <module>aas.clients</module>
```

and the line

```xml
        <mapstruct.version>1.6.3</mapstruct.version>
```

The `<modules>` block is then:

```xml
    <modules>
        <module>aas.clients.aasx-file</module>
        <module>aas.clients.concept-description-repository</module>
        <module>aas.clients.core</module>
        <module>aas.clients.discovery</module>
        <module>aas.clients.shell-registry</module>
        <module>aas.clients.shell-repository</module>
        <module>aas.clients.shell-service</module>
        <module>aas.clients.submodel-registry</module>
        <module>aas.clients.submodel-repository</module>
        <module>aas.clients.submodel-service</module>
        <module>aas.model</module>
        <module>aas.repositories</module>
        <module>aas.test</module>
    </modules>
```

- [ ] **Step 4: Check that the remaining reactor compiles**

Run: `mvn -o test-compile -Dgpg.skip=true 2>&1 | grep -E 'Reactor Summary|ERROR|BUILD' | tail -10`
Expected: `BUILD SUCCESS` (drop `-o` if a dependency is missing locally).

Run: `grep -n "mapstruct\|<module>aas.clients</module>" pom.xml`
Expected: no output.

- [ ] **Step 5: Commit**

```bash
git add pom.xml
git commit -m "refactor(clients): Remove the old aas.clients module and its BaSyx client dependencies"
```

(`git rm` already staged the deletions; `git status --short` must show nothing staged or modified except what this commit contains, plus the two untracked items listed in the conventions.)

---

### Task 3: Drop the unused BaSyx client dependency of `aas.repositories`

**Files:**
- Modify: `aas.repositories/pom.xml`

- [ ] **Step 1: Confirm that no BaSyx client class is used**

Run: `grep -rhn "import org.eclipse.digitaltwin.basyx" aas.repositories/src | grep -i client`
Expected: no output.

- [ ] **Step 2: Remove the dependency**

In `aas.repositories/pom.xml`, delete this block (directly after the `basyx.submodelrepository-http` dependency):

```xml
        <dependency>
            <groupId>org.eclipse.digitaltwin.basyx</groupId>
            <artifactId>basyx.submodelrepository-client</artifactId>
            <version>${basyx.version}</version>
            <scope>compile</scope>
        </dependency>
```

- [ ] **Step 3: Run the module's tests**

Run: `mvn -pl aas.model,aas.repositories test -Dgpg.skip=true 2>&1 | grep -E 'Tests run:|ERROR|BUILD' | tail -10`
Expected: `aas.model` 1 test, `aas.repositories` 12 tests (`Tests run: 12, Failures: 0, Errors: 0, Skipped: 0`); `BUILD SUCCESS`.

- [ ] **Step 4: Check that no BaSyx client artifact is left in the build**

Run: `mvn -o -pl aas.model,aas.repositories dependency:tree -Dgpg.skip=true 2>&1 | grep -E 'basyx\.([a-z]+-)?client' ; echo "exit=$?"`
Expected: `exit=1` (no match; `basyx.client` and `basyx.authorization` were only transitive through the removed artifact). The new client modules have no BaSyx dependency at all (`grep -l basyx aas.clients.*/pom.xml` prints nothing).

Run: `mvn -o -pl aas.model,aas.repositories dependency:tree -Dgpg.skip=true 2>&1 | grep -cE 'spring-security-core|spring-boot-actuator:|jackson-datatype-jsr310'`
Expected: `0`. These are among the transitive dependencies that the removal drops (full list in the context section); MIGRATION.md (Task 8) tells consumers of `aas.repositories` to declare them if they relied on them.

- [ ] **Step 5: Commit**

```bash
git add aas.repositories/pom.xml
git commit -m "build(repositories): Drop the unused BaSyx submodel repository client dependency"
```

---

### Task 4: Remove the client-only types from `aas.model`

**Files:**
- Delete (all under `aas.model/src/main/java/org/eclipse/slm/aas/model/`):
  - `discovery/AssetLink.java`
  - `discovery/expcetions/DiscoveryClientRuntimeException.java`
  - `discovery/respones/GetAasIdsByAssetLinkResults.java`
  - `shellregistry/exceptions/ShellDescriptorNotFoundException.java`
  - `shellregistry/exceptions/SubmodelDescriptorNotFoundException.java`
  - `shellregistry/requests/GetAllShellDescriptorsFilter.java`
  - `shellregistry/respones/GetAssetAdministrationShellDescriptorsResult.java`
  - `shellregistry/respones/GetSubmodelDescriptorsResult.java`
  - `shellrepository/exceptions/SubmodelRuntimeException.java`

Kept (do not touch): `shared/*`, `shellrepository/exceptions/ShellNotFoundException.java`, `submodelregistry/exceptions/SubmodelDescriptorNotFoundException.java`, `submodelregistry/respones/GetSubmodelDescriptorsResult.java`, `submodelrepository/exceptions/SubmodelNotFoundException.java`, `submodelrepository/responses/SubmodelQueryResult.java`, `IDTASubmodelTemplates.java`.

- [ ] **Step 1: Confirm that nothing in the repository uses the nine types**

Run:

```bash
for t in discovery.AssetLink discovery.expcetions.DiscoveryClientRuntimeException \
         discovery.respones.GetAasIdsByAssetLinkResults shellregistry.exceptions.ShellDescriptorNotFoundException \
         shellregistry.exceptions.SubmodelDescriptorNotFoundException shellregistry.requests.GetAllShellDescriptorsFilter \
         shellregistry.respones.GetAssetAdministrationShellDescriptorsResult shellregistry.respones.GetSubmodelDescriptorsResult \
         shellrepository.exceptions.SubmodelRuntimeException; do
  grep -rln "org.eclipse.slm.aas.model.$t\b" --include=*.java . | grep -vE '^(\./)?\.claude/' | grep -v "/$(basename ${t//./\/}).java$"
done
```

Expected: no output.

- [ ] **Step 2: Delete the types**

```bash
M=aas.model/src/main/java/org/eclipse/slm/aas/model
git rm -q $M/discovery/AssetLink.java \
          $M/discovery/expcetions/DiscoveryClientRuntimeException.java \
          $M/discovery/respones/GetAasIdsByAssetLinkResults.java \
          $M/shellregistry/exceptions/ShellDescriptorNotFoundException.java \
          $M/shellregistry/exceptions/SubmodelDescriptorNotFoundException.java \
          $M/shellregistry/requests/GetAllShellDescriptorsFilter.java \
          $M/shellregistry/respones/GetAssetAdministrationShellDescriptorsResult.java \
          $M/shellregistry/respones/GetSubmodelDescriptorsResult.java \
          $M/shellrepository/exceptions/SubmodelRuntimeException.java
```

- [ ] **Step 3: Check what is left**

Run: `find aas.model/src -name '*.java' | sort`
Expected exactly:

```
aas.model/src/main/java/org/eclipse/slm/aas/model/IDTASubmodelTemplates.java
aas.model/src/main/java/org/eclipse/slm/aas/model/shared/GenericPagedResult.java
aas.model/src/main/java/org/eclipse/slm/aas/model/shared/PagedResult.java
aas.model/src/main/java/org/eclipse/slm/aas/model/shared/PagedResultPagingMetadata.java
aas.model/src/main/java/org/eclipse/slm/aas/model/shellrepository/exceptions/ShellNotFoundException.java
aas.model/src/main/java/org/eclipse/slm/aas/model/submodelregistry/exceptions/SubmodelDescriptorNotFoundException.java
aas.model/src/main/java/org/eclipse/slm/aas/model/submodelregistry/respones/GetSubmodelDescriptorsResult.java
aas.model/src/main/java/org/eclipse/slm/aas/model/submodelrepository/exceptions/SubmodelNotFoundException.java
aas.model/src/main/java/org/eclipse/slm/aas/model/submodelrepository/responses/SubmodelQueryResult.java
aas.model/src/test/java/org/eclipse/slm/aas/model/IDTASubmodelTemplatesTest.java
```

- [ ] **Step 4: Build `aas.model` and its consumer**

Run: `mvn -pl aas.model,aas.repositories test -Dgpg.skip=true 2>&1 | grep -E 'Tests run:|ERROR|BUILD' | tail -10`
Expected: `aas.model` 1 test, `aas.repositories` 12 tests pass; `BUILD SUCCESS`.

- [ ] **Step 5: Commit**

```bash
git commit -m "refactor(model): Remove the types that only the old clients used"
```

(The deletions are already staged by `git rm`; check with `git status --short` that nothing else is staged.)

---

### Task 5: Source and javadoc jars for `aas.test`

**Files:**
- Modify: `aas.test/pom.xml`

`aas.test` is deployed with the reactor but has no source and javadoc jars, which Maven Central requires for a release. The other jar modules already have both.

- [ ] **Step 1: Show the gap**

Run: `mvn -o -pl aas.test package -DskipTests -Dgpg.skip=true -q && ls aas.test/target/*.jar`
Expected: only `aas.test/target/aas.test-1.1.0-SNAPSHOT.jar`.

- [ ] **Step 2: Add the plugins**

In `aas.test/pom.xml`, replace the end of the file

```xml
    </dependencies>
</project>
```

with

```xml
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

- [ ] **Step 3: Build the jars**

Run: `mvn -o -pl aas.test package -DskipTests -Dgpg.skip=true -q && ls aas.test/target/*.jar`
Expected: `aas.test-1.1.0-SNAPSHOT.jar`, `aas.test-1.1.0-SNAPSHOT-javadoc.jar`, `aas.test-1.1.0-SNAPSHOT-sources.jar`.

- [ ] **Step 4: Commit**

```bash
git add aas.test/pom.xml
git commit -m "build(test): Attach source and javadoc jars to aas.test for Maven Central"
```

---

### Task 6: BOM module `aas.clients.bom` with a consumer check

**Files:**
- Create: `aas.clients.bom/pom.xml`
- Create: `aas.clients.bom/src/it/settings.xml`
- Create: `aas.clients.bom/src/it/spring-cloud-consumer/pom.xml`
- Create: `aas.clients.bom/src/it/spring-cloud-consumer/invoker.properties`
- Create: `aas.clients.bom/src/it/spring-cloud-consumer/verify.groovy`
- Modify: `pom.xml` (module list)

The check is written first, against a BOM that does not yet pin Feign, to show that it catches Spring Cloud's Feign downgrade.

- [ ] **Step 1: Settings for the consumer project**

`aas.clients.bom/src/it/settings.xml` — maven-invoker-plugin replaces `@localRepositoryUrl@` with the `file:` URL of the caller's local repository, so the consumer resolves the Spring BOMs and plugins from there (and from Maven Central when they are missing) while the BOM itself comes from `target/it-repo`:

```xml
<?xml version="1.0" encoding="UTF-8"?>
<!-- Lets the consumer projects resolve everything else (Spring BOMs, plugins) from the caller's local repository. -->
<settings>
    <profiles>
        <profile>
            <id>it-repo</id>
            <activation>
                <activeByDefault>true</activeByDefault>
            </activation>
            <repositories>
                <repository>
                    <id>local.central</id>
                    <url>@localRepositoryUrl@</url>
                    <releases>
                        <enabled>true</enabled>
                    </releases>
                    <snapshots>
                        <enabled>true</enabled>
                    </snapshots>
                </repository>
            </repositories>
            <pluginRepositories>
                <pluginRepository>
                    <id>local.central</id>
                    <url>@localRepositoryUrl@</url>
                    <releases>
                        <enabled>true</enabled>
                    </releases>
                    <snapshots>
                        <enabled>true</enabled>
                    </snapshots>
                </pluginRepository>
            </pluginRepositories>
        </profile>
    </profiles>
</settings>
```

- [ ] **Step 2: The consumer project**

`aas.clients.bom/src/it/spring-cloud-consumer/pom.xml` — a consumer exactly as the README describes it: the BOM first, then the Spring Boot and Spring Cloud BOMs (the versions of the root POM). The dependencies have no versions; `help:effective-pom` shows the versions dependency management gives them, without resolving any jar. `@project.version@` is filtered by the invoker plugin.

```xml
<?xml version="1.0" encoding="UTF-8"?>
<project xmlns="http://maven.apache.org/POM/4.0.0"
         xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance"
         xsi:schemaLocation="http://maven.apache.org/POM/4.0.0 http://maven.apache.org/xsd/maven-4.0.0.xsd">
    <modelVersion>4.0.0</modelVersion>

    <!-- A consumer as the README describes it: aas.clients.bom first, then the Spring Boot and Spring Cloud BOMs. -->
    <groupId>org.eclipse.slm.it</groupId>
    <artifactId>spring-cloud-consumer</artifactId>
    <version>1</version>
    <packaging>pom</packaging>

    <dependencyManagement>
        <dependencies>
            <dependency>
                <groupId>org.eclipse.slm</groupId>
                <artifactId>aas.clients.bom</artifactId>
                <version>@project.version@</version>
                <type>pom</type>
                <scope>import</scope>
            </dependency>
            <dependency>
                <groupId>org.springframework.boot</groupId>
                <artifactId>spring-boot-dependencies</artifactId>
                <version>4.2.0</version>
                <type>pom</type>
                <scope>import</scope>
            </dependency>
            <dependency>
                <groupId>org.springframework.cloud</groupId>
                <artifactId>spring-cloud-dependencies</artifactId>
                <version>2026.0.0</version>
                <type>pom</type>
                <scope>import</scope>
            </dependency>
        </dependencies>
    </dependencyManagement>

    <!-- Declared without versions; help:effective-pom shows the versions dependency management gives them. -->
    <dependencies>
        <dependency>
            <groupId>org.eclipse.slm</groupId>
            <artifactId>aas.clients.submodel-repository</artifactId>
        </dependency>
        <dependency>
            <groupId>org.eclipse.slm</groupId>
            <artifactId>aas.clients.concept-description-repository</artifactId>
        </dependency>
        <dependency>
            <groupId>io.github.openfeign</groupId>
            <artifactId>feign-core</artifactId>
        </dependency>
        <dependency>
            <groupId>io.github.openfeign</groupId>
            <artifactId>feign-jackson</artifactId>
        </dependency>
        <dependency>
            <groupId>io.github.openfeign</groupId>
            <artifactId>feign-slf4j</artifactId>
        </dependency>
        <dependency>
            <groupId>io.github.openfeign</groupId>
            <artifactId>feign-hc5</artifactId>
        </dependency>
        <dependency>
            <groupId>io.github.openfeign</groupId>
            <artifactId>feign-form</artifactId>
        </dependency>
        <dependency>
            <groupId>org.apache.httpcomponents.client5</groupId>
            <artifactId>httpclient5</artifactId>
        </dependency>
        <dependency>
            <groupId>org.eclipse.digitaltwin.aas4j</groupId>
            <artifactId>aas4j-dataformat-json</artifactId>
        </dependency>
    </dependencies>
</project>
```

`aas.clients.bom/src/it/spring-cloud-consumer/invoker.properties`:

```properties
invoker.goals = org.apache.maven.plugins:maven-help-plugin:3.5.1:effective-pom -Doutput=effective-pom.xml
```

`aas.clients.bom/src/it/spring-cloud-consumer/verify.groovy` (`basedir`, `bomVersion`, `feignVersion` and `aas4jVersion` are script variables set by the plugin configuration of Step 3):

```groovy
// Asserts the versions that a consumer importing aas.clients.bom before the Spring BOMs gets.
def pom = new groovy.xml.XmlSlurper().parse(new File(basedir, 'effective-pom.xml'))
def versions = [:]
pom.dependencies.dependency.each { versions[it.artifactId.text()] = it.version.text() }
println "Managed versions: ${versions}"

def expect = { artifact, expected ->
    assert versions[artifact] == expected : "${artifact}: expected ${expected}, got ${versions[artifact]}"
}
expect('aas.clients.submodel-repository', bomVersion)
expect('aas.clients.concept-description-repository', bomVersion)
['feign-core', 'feign-jackson', 'feign-slf4j', 'feign-hc5', 'feign-form'].each { expect(it, feignVersion) }
expect('aas4j-dataformat-json', aas4jVersion)

def (major, minor) = versions['httpclient5'].tokenize('.').take(2)*.toInteger()
assert major == 5 && minor >= 4 : "httpclient5 must be 5.4 or later, got ${versions['httpclient5']}"
return true
```

- [ ] **Step 3: The BOM, first without the Feign pins**

Create `aas.clients.bom/pom.xml` with the content of Step 5 **minus** the five `io.github.openfeign` `<dependency>` entries and their comment line (`<!-- Feign: spring-cloud-dependencies manages an older Feign (feign-bom) -->`). Everything else, including the `feign.version` property and the `feignVersion` script variable, is already there.

Add the module to `pom.xml`, after `aas.clients.aasx-file` (alphabetical order):

```xml
        <module>aas.clients.aasx-file</module>
        <module>aas.clients.bom</module>
        <module>aas.clients.concept-description-repository</module>
```

- [ ] **Step 4: Run the check to verify it fails**

Run: `mvn -pl aas.clients.bom verify -Dgpg.skip=true 2>&1 | grep -E 'Managed versions|expected|Passed:|BUILD' | tail -6`
Expected: `BUILD FAILURE`; `aas.clients.bom/target/it/spring-cloud-consumer/build.log` contains `feign-core: expected 13.19, got 13.17` and the line `Managed versions: [… feign-core:13.17, feign-jackson:13.17, feign-slf4j:13.17, feign-hc5:13.17, feign-form:13.17, httpclient5:5.6.5, aas4j-dataformat-json:2.0.2]` — Spring Cloud's `feign-bom` wins for every Feign artifact the BOM does not manage. (The first run downloads maven-invoker-plugin's Groovy dependencies and maven-help-plugin.)

Run: `grep -E 'expected|Managed versions' aas.clients.bom/target/it/spring-cloud-consumer/build.log`
Expected: the two lines quoted above.

- [ ] **Step 5: The complete BOM**

Replace `aas.clients.bom/pom.xml` with:

```xml
<?xml version="1.0" encoding="UTF-8"?>
<project xmlns="http://maven.apache.org/POM/4.0.0"
         xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance"
         xsi:schemaLocation="http://maven.apache.org/POM/4.0.0 http://maven.apache.org/xsd/maven-4.0.0.xsd">
    <modelVersion>4.0.0</modelVersion>

    <!--
        Deliberately no <parent>: importing a BOM also imports the dependency management of its parent, and the
        root POM imports the Spring Boot and Spring Cloud BOMs. Keep the version in step with the root pom.xml.
    -->
    <groupId>org.eclipse.slm</groupId>
    <artifactId>aas.clients.bom</artifactId>
    <version>1.1.0-SNAPSHOT</version>
    <packaging>pom</packaging>

    <name>Eclipse SLM AAS SDK Clients - BOM</name>
    <description>Bill of materials for the AAS SDK client modules, including the Feign and HttpClient 5 versions they need.</description>
    <url>https://github.com/eclipse-slm/aas-sdk</url>

    <licenses>
        <license>
            <name>MIT License</name>
            <url>https://opensource.org/licenses/MIT</url>
            <distribution>repo</distribution>
        </license>
    </licenses>

    <developers>
        <developer>
            <id>eclipse-slm</id>
            <name>Eclipse SLM Contributors</name>
            <organization>Eclipse SLM</organization>
            <organizationUrl>https://github.com/eclipse-slm</organizationUrl>
        </developer>
    </developers>

    <scm>
        <connection>scm:git:https://github.com/eclipse-slm/aas-sdk.git</connection>
        <developerConnection>scm:git:ssh://git@github.com/eclipse-slm/aas-sdk.git</developerConnection>
        <url>https://github.com/eclipse-slm/aas-sdk</url>
        <tag>HEAD</tag>
    </scm>

    <properties>
        <project.build.sourceEncoding>UTF-8</project.build.sourceEncoding>
        <!-- Keep in step with feign.version and aas.aas4j.version of the root pom.xml -->
        <feign.version>13.19</feign.version>
        <!-- HttpClient 5.4 or later is required (spec 3.9); same versions as feign-parent 13.19 and Spring Boot 4.2.0 -->
        <httpclient5.version>5.6.5</httpclient5.version>
        <httpcore5.version>5.4.4</httpcore5.version>
        <aas.aas4j.version>2.0.2</aas.aas4j.version>

        <maven.plugin.central-publishing>0.10.0</maven.plugin.central-publishing>
        <maven.plugin.gpg>3.2.8</maven.plugin.gpg>
        <maven.plugin.invoker>3.9.1</maven.plugin.invoker>
        <gpg.skip>false</gpg.skip>
        <invoker.skip>false</invoker.skip>
    </properties>

    <dependencyManagement>
        <dependencies>
            <!-- AAS SDK clients -->
            <dependency>
                <groupId>org.eclipse.slm</groupId>
                <artifactId>aas.clients.core</artifactId>
                <version>${project.version}</version>
            </dependency>
            <dependency>
                <groupId>org.eclipse.slm</groupId>
                <artifactId>aas.clients.submodel-registry</artifactId>
                <version>${project.version}</version>
            </dependency>
            <dependency>
                <groupId>org.eclipse.slm</groupId>
                <artifactId>aas.clients.shell-registry</artifactId>
                <version>${project.version}</version>
            </dependency>
            <dependency>
                <groupId>org.eclipse.slm</groupId>
                <artifactId>aas.clients.discovery</artifactId>
                <version>${project.version}</version>
            </dependency>
            <dependency>
                <groupId>org.eclipse.slm</groupId>
                <artifactId>aas.clients.submodel-service</artifactId>
                <version>${project.version}</version>
            </dependency>
            <dependency>
                <groupId>org.eclipse.slm</groupId>
                <artifactId>aas.clients.shell-service</artifactId>
                <version>${project.version}</version>
            </dependency>
            <dependency>
                <groupId>org.eclipse.slm</groupId>
                <artifactId>aas.clients.submodel-repository</artifactId>
                <version>${project.version}</version>
            </dependency>
            <dependency>
                <groupId>org.eclipse.slm</groupId>
                <artifactId>aas.clients.shell-repository</artifactId>
                <version>${project.version}</version>
            </dependency>
            <dependency>
                <groupId>org.eclipse.slm</groupId>
                <artifactId>aas.clients.aasx-file</artifactId>
                <version>${project.version}</version>
            </dependency>
            <dependency>
                <groupId>org.eclipse.slm</groupId>
                <artifactId>aas.clients.concept-description-repository</artifactId>
                <version>${project.version}</version>
            </dependency>
            <!-- Feign: spring-cloud-dependencies manages an older Feign (feign-bom) -->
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
            <dependency>
                <groupId>io.github.openfeign</groupId>
                <artifactId>feign-slf4j</artifactId>
                <version>${feign.version}</version>
            </dependency>
            <dependency>
                <groupId>io.github.openfeign</groupId>
                <artifactId>feign-hc5</artifactId>
                <version>${feign.version}</version>
            </dependency>
            <dependency>
                <groupId>io.github.openfeign</groupId>
                <artifactId>feign-form</artifactId>
                <version>${feign.version}</version>
            </dependency>
            <!-- Apache HttpClient 5 (transport of feign-hc5) -->
            <dependency>
                <groupId>org.apache.httpcomponents.client5</groupId>
                <artifactId>httpclient5</artifactId>
                <version>${httpclient5.version}</version>
            </dependency>
            <dependency>
                <groupId>org.apache.httpcomponents.core5</groupId>
                <artifactId>httpcore5</artifactId>
                <version>${httpcore5.version}</version>
            </dependency>
            <dependency>
                <groupId>org.apache.httpcomponents.core5</groupId>
                <artifactId>httpcore5-h2</artifactId>
                <version>${httpcore5.version}</version>
            </dependency>
            <!-- aas4j: the clients' model types -->
            <dependency>
                <groupId>org.eclipse.digitaltwin.aas4j</groupId>
                <artifactId>aas4j-model</artifactId>
                <version>${aas.aas4j.version}</version>
            </dependency>
            <dependency>
                <groupId>org.eclipse.digitaltwin.aas4j</groupId>
                <artifactId>aas4j-dataformat-core</artifactId>
                <version>${aas.aas4j.version}</version>
            </dependency>
            <dependency>
                <groupId>org.eclipse.digitaltwin.aas4j</groupId>
                <artifactId>aas4j-dataformat-json</artifactId>
                <version>${aas.aas4j.version}</version>
            </dependency>
        </dependencies>
    </dependencyManagement>

    <build>
        <plugins>
            <plugin>
                <groupId>org.sonatype.central</groupId>
                <artifactId>central-publishing-maven-plugin</artifactId>
                <version>${maven.plugin.central-publishing}</version>
                <extensions>true</extensions>
                <configuration>
                    <deploymentName>Eclipse SLM - aas-sdk - ${project.version}</deploymentName>
                    <publishingServerId>central</publishingServerId>
                    <autoPublish>true</autoPublish>
                    <waitUntil>published</waitUntil>
                    <centralSnapshotsUrl>https://central.sonatype.com/repository/maven-snapshots/</centralSnapshotsUrl>
                </configuration>
            </plugin>
            <plugin>
                <groupId>org.apache.maven.plugins</groupId>
                <artifactId>maven-gpg-plugin</artifactId>
                <version>${maven.plugin.gpg}</version>
                <configuration>
                    <skip>${gpg.skip}</skip>
                </configuration>
                <executions>
                    <execution>
                        <id>sign-artifacts</id>
                        <phase>verify</phase>
                        <goals>
                            <goal>sign</goal>
                        </goals>
                    </execution>
                </executions>
            </plugin>
            <!--
                Consumer check: src/it/*/ are projects that import this BOM together with the Spring BOMs;
                verify.groovy asserts the versions they get. Skip with -Dinvoker.skip=true.
            -->
            <plugin>
                <groupId>org.apache.maven.plugins</groupId>
                <artifactId>maven-invoker-plugin</artifactId>
                <version>${maven.plugin.invoker}</version>
                <configuration>
                    <skipInvocation>${invoker.skip}</skipInvocation>
                    <cloneProjectsTo>${project.build.directory}/it</cloneProjectsTo>
                    <localRepositoryPath>${project.build.directory}/it-repo</localRepositoryPath>
                    <settingsFile>src/it/settings.xml</settingsFile>
                    <postBuildHookScript>verify</postBuildHookScript>
                    <scriptVariables>
                        <bomVersion>${project.version}</bomVersion>
                        <feignVersion>${feign.version}</feignVersion>
                        <aas4jVersion>${aas.aas4j.version}</aas4jVersion>
                    </scriptVariables>
                </configuration>
                <executions>
                    <execution>
                        <id>bom-consumer-check</id>
                        <goals>
                            <goal>install</goal>
                            <goal>run</goal>
                            <goal>verify</goal>
                        </goals>
                    </execution>
                </executions>
            </plugin>
        </plugins>
    </build>
</project>
```

- [ ] **Step 6: Run the check to verify it passes**

Run: `mvn -pl aas.clients.bom verify -Dgpg.skip=true 2>&1 | grep -E 'Passed:|BUILD' | tail -4`
Expected: `Passed: 1, Failed: 0, Errors: 0, Skipped: 0`; `BUILD SUCCESS`.

Run: `grep 'Managed versions' aas.clients.bom/target/it/spring-cloud-consumer/build.log`
Expected: `Managed versions: [aas.clients.submodel-repository:1.1.0-SNAPSHOT, aas.clients.concept-description-repository:1.1.0-SNAPSHOT, feign-core:13.19, feign-jackson:13.19, feign-slf4j:13.19, feign-hc5:13.19, feign-form:13.19, httpclient5:5.6.5, aas4j-dataformat-json:2.0.2]`

Run: `ls ~/.m2/repository/org/eclipse/slm/aas.clients.bom 2>/dev/null; echo "exit=$?"`
Expected: `exit=2` (nothing was installed into the real local repository; the BOM went to `aas.clients.bom/target/it-repo` only). If an earlier, unrelated `mvn install` put it there, the check is meaningless; skip it.

- [ ] **Step 7: Show that the import order matters (documented in the README)**

Temporarily move the `aas.clients.bom` `<dependency>` block in `aas.clients.bom/src/it/spring-cloud-consumer/pom.xml` below the `spring-cloud-dependencies` block, then run:

Run: `mvn -o -pl aas.clients.bom verify -Dgpg.skip=true -q 2>&1 | tail -2; grep 'Managed versions' aas.clients.bom/target/it/spring-cloud-consumer/build.log`
Expected: `BUILD FAILURE` and `feign-core:13.17, …` in the managed versions.

Restore the file: `git checkout -- aas.clients.bom/src/it/spring-cloud-consumer/pom.xml` does not work yet (the file is untracked), so move the block back by hand, and run Step 6 again.
Expected: `Passed: 1`; `BUILD SUCCESS`.

- [ ] **Step 8: Check that the BOM versions match the root POM**

Run:

```bash
for p in feign.version aas.aas4j.version maven.plugin.central-publishing maven.plugin.gpg; do
  root=$(grep -m1 "<$p>" pom.xml | sed -E 's/.*>(.*)<.*/\1/'); bom=$(grep -m1 "<$p>" aas.clients.bom/pom.xml | sed -E 's/.*>(.*)<.*/\1/')
  echo "$p root=$root bom=$bom $([ "$root" = "$bom" ] && echo OK || echo MISMATCH)"
done
echo "version root=$(grep -m1 '<version>' pom.xml | sed -E 's/.*>(.*)<.*/\1/') bom=$(grep -m1 '<version>' aas.clients.bom/pom.xml | sed -E 's/.*>(.*)<.*/\1/')"
```

Expected: four lines ending in `OK`, and `version root=1.1.0-SNAPSHOT bom=1.1.0-SNAPSHOT`.

- [ ] **Step 9: Commit**

```bash
git add pom.xml aas.clients.bom/pom.xml aas.clients.bom/src/it/settings.xml \
        aas.clients.bom/src/it/spring-cloud-consumer/pom.xml \
        aas.clients.bom/src/it/spring-cloud-consumer/invoker.properties \
        aas.clients.bom/src/it/spring-cloud-consumer/verify.groovy
git commit -m "build(clients-bom): Add aas.clients.bom with Feign, HttpClient 5 and aas4j pins and a consumer check"
```

---

### Task 7: Clients guide `docs/clients/README.md`

**Files:**
- Create: `docs/clients/README.md`

The guide is the user documentation of the ten modules. Every fact in it comes from the code and the spec (§3.1 – §3.13). The Java snippets were compiled against the modules while this plan was written (`javac` with the modules' `target/classes` and their compile classpath); keep them compilable when you change them.

- [ ] **Step 1: Write the guide**

Create `docs/clients/README.md` with exactly this content:

````markdown
# AAS SDK Clients

Java clients for the HTTP APIs of the Asset Administration Shell (IDTA-01002 Part 2).
One Maven module per service, all built on `aas.clients.core`.
Spring is used for the optional factories only; every client also works without it.

Coming from the old `aas.clients` module? Read [MIGRATION.md](MIGRATION.md).

## Modules

| Module | Client | Spring factory | Property | Discovery service id |
|---|---|---|---|---|
| `aas.clients.core` | shared configuration, errors, paging, ValueOnly, auth | – | – | – |
| `aas.clients.submodel-service` | `submodelservice.SubmodelServiceClient` | `SubmodelServiceClientFactory` | `aas.submodel-service.url` | `submodel-service` |
| `aas.clients.shell-service` | `shellservice.AasServiceClient` | `AasServiceClientFactory` | `aas.aas-service.url` | `aas-service` |
| `aas.clients.submodel-repository` | `submodelrepository.SubmodelRepositoryClient` | `SubmodelRepositoryClientFactory` | `aas.submodel-repository.url` | `submodel-repository` |
| `aas.clients.shell-repository` | `shellrepository.AasRepositoryClient` | `AasRepositoryClientFactory` | `aas.aas-repository.url` | `aas-repository` |
| `aas.clients.submodel-registry` | `submodelregistry.SubmodelRegistryClient` | `SubmodelRegistryClientFactory` | `aas.submodel-registry.url` | `submodel-registry` |
| `aas.clients.shell-registry` | `shellregistry.AasRegistryClient` | `AasRegistryClientFactory` | `aas.aas-registry.url` | `aas-registry` |
| `aas.clients.discovery` | `discovery.AasDiscoveryClient` | `AasDiscoveryClientFactory` | `aas.discovery.url` | `discovery` |
| `aas.clients.aasx-file` | `aasxfile.AasxFileClient` | `AasxFileClientFactory` | `aas.aasx-file.url` | `aasx-file` |
| `aas.clients.concept-description-repository` | `conceptdescriptionrepository.ConceptDescriptionRepositoryClient` | `ConceptDescriptionRepositoryClientFactory` | `aas.concept-descriptions-repository.url` | `concept-description-repository` |

All packages start with `org.eclipse.slm.aas.clients.`.
The repository modules depend on the service modules: `submodel-repository` on `submodel-service`, `shell-repository` on `shell-service`, and `shell-service` on `submodel-service`.
The other modules depend on `core` only.

Model types are those of [Eclipse AAS4J](https://github.com/eclipse-aas4j/aas4j) 2.0.2 (`org.eclipse.digitaltwin.aas4j.v3.model`).
There is no dependency on BaSyx client libraries.

## Dependencies

Import the BOM `aas.clients.bom` and declare the client modules without versions:

```xml
<dependencyManagement>
    <dependencies>
        <!-- First: the BOM must come before spring-cloud-dependencies -->
        <dependency>
            <groupId>org.eclipse.slm</groupId>
            <artifactId>aas.clients.bom</artifactId>
            <version>1.1.0-SNAPSHOT</version>
            <type>pom</type>
            <scope>import</scope>
        </dependency>
        <dependency>
            <groupId>org.springframework.cloud</groupId>
            <artifactId>spring-cloud-dependencies</artifactId>
            <version>2026.0.0</version>
            <type>pom</type>
            <scope>import</scope>
        </dependency>
    </dependencies>
</dependencyManagement>

<dependencies>
    <dependency>
        <groupId>org.eclipse.slm</groupId>
        <artifactId>aas.clients.submodel-repository</artifactId>
    </dependency>
</dependencies>
```

The BOM manages:

- the ten client modules;
- Feign 13.19 (`feign-core`, `feign-jackson`, `feign-slf4j`, `feign-hc5`, `feign-form`);
- Apache HttpClient 5 (`httpclient5` 5.6.5, `httpcore5` and `httpcore5-h2` 5.4.4); the clients need 5.4 or later;
- AAS4J 2.0.2 (`aas4j-model`, `aas4j-dataformat-core`, `aas4j-dataformat-json`).

It does not manage Spring, Jackson or SLF4J; your Spring Boot BOM does.
The BOM has no parent, so importing it imports nothing else.

**Import order.** When two imported BOMs manage the same artifact, Maven takes the first one.
`spring-cloud-dependencies` manages Feign 13.17 through `feign-bom`.
Import `aas.clients.bom` before it, otherwise you get Feign 13.17.
Versions in your own `<dependencyManagement>` always win over imported BOMs; if you manage Feign or AAS4J yourself, use the versions above.
The build of this repository checks the order with a consumer project (`aas.clients.bom/src/it/`).

**Optional dependencies.** `JwtAuthenticationTokenAuthRequestInterceptor` needs `spring-security-oauth2-resource-server` and `spring-security-oauth2-jose` on the classpath.
The factories need `spring-context`; the discovery lookup needs `spring-cloud-commons`.
Both come with `aas.clients.core`.

## Quick start: plain Java

Every client has a builder.
The base URL is the root of the API, including a path prefix such as `/api/v3.0` if the server has one.
Identifiers are always passed raw; the client Base64URL-encodes them.

```java
import org.eclipse.digitaltwin.aas4j.v3.model.Submodel;
import org.eclipse.slm.aas.clients.core.auth.BearerTokenAuthRequestInterceptor;
import org.eclipse.slm.aas.clients.submodelrepository.SubmodelRepositoryClient;

import java.time.Duration;

var repository = SubmodelRepositoryClient.builder("http://localhost:8081")
        .auth(new BearerTokenAuthRequestInterceptor(token))
        .readTimeout(Duration.ofSeconds(30))
        .build();

Submodel submodel = repository.getSubmodel("https://example.com/ids/sm/4711");
repository.streamAllSubmodels()
        .forEach(sm -> System.out.println(sm.getIdShort()));
```

The other clients work the same way:

```java
var registry = AasRegistryClient.builder("http://localhost:8082").build();
var descriptor = registry.getShellDescriptor("https://example.com/ids/aas/1");

var discovery = AasDiscoveryClient.builder("http://localhost:8084").build();
List<String> shellIds = discovery
        .streamAllShellIdsByAssetIds(List.of(new DefaultSpecificAssetId.Builder()
                .name("globalAssetId").value("https://example.com/ids/asset/1").build()))
        .toList();
```

Builder options, shared by all clients:

| Option | Default | Meaning |
|---|---|---|
| `auth(AuthRequestInterceptor)` | none | sets the `Authorization` header of every request |
| `connectTimeout(Duration)` | 10 s | TCP connect timeout |
| `readTimeout(Duration)` | 60 s | socket read timeout |
| `disableSslCertificateValidation()` | off | accepts every certificate and host name; development only |
| `apiVersion(ApiVersion)` | derived from the profiles, else `V3_2` | see [API versions](#api-versions) |
| `profile(...)`, `detectProfile()`, `detectProfile(DetectionFallback)`, `allowAllOperations()` | `allowAllOperations()` | see [Profiles](#profiles) |

`AasxFileClient.Builder` adds `base64UrlEncodedFormFields()` (see [BaSyx milestone-15](#basyx-milestone-15)).

`build()` sends no request, unless `detectProfile()` is set; then it calls `GET /description` once.
Clients are immutable and thread-safe.
They share two pooled HttpClient 5 instances, so creating many clients is cheap.

### Authentication

The interceptors live in `org.eclipse.slm.aas.clients.core.auth`:

| Class | Header |
|---|---|
| `BearerTokenAuthRequestInterceptor(token)` | `Bearer <token>` |
| `BasicAuthRequestInterceptor(user, password)` | `Basic <base64>` |
| `ApiKeyAuthRequestInterceptor(key)` | `<key>` |
| `JwtAuthenticationTokenAuthRequestInterceptor(jwtAuthenticationToken)` | `Bearer <token value>` of a Spring Security `JwtAuthenticationToken` |
| `OAuth2AuthRequestInterceptor(tokenUrl, clientId, clientSecret)` | `Bearer <token>` from the client credentials grant; fetched on first use, renewed when expired |

Write your own by extending `AuthRequestInterceptor` and implementing `getAuthorizationHeaderValue()`.

## Quick start: Spring

Each module has a `@Component` factory in the client's package.
Let Spring scan the package `org.eclipse.slm.aas.clients`, or import the factories you need:

```java
@SpringBootApplication
@ComponentScan(basePackages = {"com.example.myapp", "org.eclipse.slm.aas.clients"})
public class MyApplication {
}
```

```java
@Configuration
@Import({SubmodelRepositoryClientFactory.class, AasRegistryClientFactory.class})
class AasClientsConfiguration {
}
```

Configure the URLs (see the table in [Modules](#modules)):

```yaml
aas:
  submodel-repository:
    url: http://localhost:8081
  aas-registry:
    url: http://localhost:8082
```

Inject the factory and ask it for a client:

```java
@Service
class NameplateService {

    private final SubmodelRepositoryClientFactory factory;

    NameplateService(SubmodelRepositoryClientFactory factory) {
        this.factory = factory;
    }

    Submodel nameplate(String submodelId, JwtAuthenticationToken token) {
        var client = factory.getClient(new JwtAuthenticationTokenAuthRequestInterceptor(token));
        return client.getSubmodel(submodelId);
    }
}
```

Factory methods:

- `getClient()`: a client without authentication.
- `getClient(AuthRequestInterceptor)`: a client with authentication.
- `clientBuilder()`: the builder with the resolved URL, for profiles, timeouts or the API version.

**URL resolution.** The factory resolves the URL on every `getClient()` call:

1. If a Spring Cloud `DiscoveryClient` bean exists, it asks for the service id of the table above and takes the first instance (no load balancing). The URL is the instance URI plus its metadata entry `path`, if present (a missing leading `/` is added).
2. Otherwise, or if discovery finds no instance, it uses the property.
3. If the discovery client throws, the property is used when it is set; otherwise the exception propagates.
4. Without a discovery instance and without the property, `getClient()` throws `IllegalStateException`.

The properties are optional: a missing property fails only when a client is requested.

## API versions

`ApiVersion` has the constants `V3_0`, `V3_1` and `V3_2`.
Each client has one API for all versions; the version decides the wire format and which operations exist.

- `apiVersion(V3_1)` fixes the version.
- Without it, the version comes from the profiles (explicit or detected).
- Without both, the client uses the latest version, `V3_2`.

An operation that does not exist in the active version (for example `$recent-changes` before V3.2) throws `OperationNotSupportedByProfileException` before any request.
`client.apiVersion()` returns the active version.

The version matters for ValueOnly payloads (V3.0 writes some structures differently), for the AASX media type of `/serialization` and for the operations available.
If you talk to an older server, set its version, or use `detectProfile()`.

## Profiles

Every service defines profiles (service specification profiles, SSP), for example "Full" and "Read".
Each module has a profile enum (`SubmodelRepositoryProfile.SSP_002_V3_1`, `AasRegistryProfile.SSP_001_V3_0`, ...) and an operation enum (`SubmodelRepositoryOperation.POST_SUBMODEL`, ...).

| Selection | Builder call | Behaviour |
|---|---|---|
| none (default) | `allowAllOperations()` | every operation is sent; the server decides |
| explicit | `profile(SubmodelRepositoryProfile.SSP_002_V3_1)` | only the operations of the given profiles; all profiles must have the same version |
| detect | `detectProfile()` | `GET /description` on `build()`; the operations of all reported profiles of the highest known version |

With a restriction, every method checks its operation first and throws `OperationNotSupportedByProfileException` without sending a request.
`client.supports(operation)` and `client.activeProfiles()` show the state.

Detection falls back when `/description` fails, is missing or reports no known profile.
The default fallback `DetectionFallback.ALLOW_ALL_WITH_WARNING` logs a warning and allows everything; `detectProfile(DetectionFallback.FAIL)` throws `ProfileDetectionException` instead.

## Errors

HTTP errors become exceptions of `org.eclipse.slm.aas.clients.core.error`:

| Status | Exception |
|---|---|
| 400 | `BadRequestException` |
| 401 | `UnauthorizedException` |
| 403 | `ForbiddenException` |
| 404 | `NotFoundException`, or a resource-specific subclass |
| 409 | `ConflictException` |
| 501 | `NotImplementedException` |
| other 5xx | `ServerErrorException` |
| others | `AasClientException` |

All extend `AasClientException` (a `RuntimeException`) with `getStatus()`, `getHttpMethod()`, `getRequestUrl()`, `getMessages()` (the `Result` messages of the body) and `getResponseBody()`.
Transport errors (connection refused, timeout) are Feign's `RetryableException`.

Resource-specific 404 exceptions carry the id:
`SubmodelNotFoundException`, `ShellNotFoundException`, `SubmodelDescriptorNotFoundException`, `ShellDescriptorNotFoundException`, `ShellSubmodelDescriptorNotFoundException`, `AssetLinksNotFoundException`, `SubmodelElementNotFoundException` (with the idShort path), `ConceptDescriptionNotFoundException`, `PackageNotFoundException`.

Method naming:

- `getX(id)` returns the resource or throws.
- `findX(id)` returns `Optional.empty()` on 404 and throws for every other error.
- `upsertX(x)` sends POST and, on 409, PUT. It works with servers that do not create on PUT.
- `postX`, `putX`, `deleteX` map one-to-one to the API.

Nothing is logged and swallowed: a method either returns its result or throws.

## Paging and streams

List endpoints return a `Page<T>` with `items()` and `nextCursor()`.
`PageRequest.of(100)` sets the page size, `withCursor(cursor)` the cursor, `PageRequest.unpaged()` leaves both to the server.

```java
Page<SubmodelDescriptor> page = registry.getAllSubmodelDescriptors(PageRequest.of(100));
while (page.hasNext()) {
    page = registry.getAllSubmodelDescriptors(PageRequest.of(100).withCursor(page.nextCursor().orElseThrow()));
}

List<SubmodelDescriptor> all = registry.streamAllSubmodelDescriptors().toList();
```

`streamAllX()` fetches the pages lazily while the stream is consumed.
A server that repeats a cursor ends the stream with `IllegalStateException`.

## Repositories, services and nested access

A repository client implements the repository's own endpoints (list, create, delete, query, ...).
Everything below one submodel or shell is the Submodel Service or AAS Service API, reached through a bound client:

```java
SubmodelServiceClient submodel = repository.submodel("https://example.com/ids/sm/4711");
SubmodelElement serial = submodel.getSubmodelElement("SerialNumber");
submodel.putSubmodelElement("SerialNumber", serial);

AasServiceClient shell = shellRepository.shell("https://example.com/ids/aas/1");
shell.postSubmodelReference(reference);
SubmodelServiceClient nested = shell.submodel("https://example.com/ids/sm/4711");
```

Bound clients send no request on creation and share the configuration of their parent.

**From a descriptor.** `SubmodelEndpoints` and `AasEndpoints` create a bound client from a registry descriptor or an endpoint URL.
They accept the four submodel endpoint forms (`.../submodel`, `.../submodels/{id}`, `.../aas/submodels/{id}`, `.../shells/{id}/submodels/{id}`) and the two shell forms (`.../aas`, `.../shells/{id}`):

```java
SubmodelDescriptor descriptor = submodelRegistry.getSubmodelDescriptor(submodelId);
SubmodelServiceClient client = SubmodelEndpoints.forDescriptor(descriptor, auth);
```

The client sends `auth` to the host of the descriptor.
Use descriptors from registries you trust only.

## Representations and modifiers

Each representation has its own method:

| Method | Endpoint | Result |
|---|---|---|
| `getSubmodel()` | `/submodel` | `Submodel` |
| `getSubmodelMetadata()` | `/$metadata` | `Submodel` without elements |
| `getSubmodelValue()` | `/$value` | `ValueOnly` |
| `getSubmodelReference()` | `/$reference` | `Reference` |
| `getSubmodelPath()` | `/$path` | `List<String>` |

The same exists for elements (`getSubmodelElement...(idShortPath)`) and for `patch...`.
Overloads with `Modifiers` set `level` and `extent`, for example `Modifiers.of(Modifiers.Level.CORE)`.
A modifier that the specification does not allow for an endpoint throws `IllegalArgumentException` before the request.

idShort paths look like `Coll.List[0].Prop`.
They are validated before the request; `/`, `%`, `?`, `#`, whitespace and non-ASCII characters are rejected.

## ValueOnly

ValueOnly (the "Value" format of IDTA-01001/01002) is handled in core, because AAS4J has no support for it.

**Generic:** `ValueOnly` wraps a JSON tree of `ValueNode`s and navigates by idShort path.

```java
ValueOnly value = submodel.getSubmodelValue();
String serialNumber = value.get("SerialNumber").asText();
int maxTemperature = value.get("TechnicalData.MaxTemperature").asInt();
```

Numbers stay exact (`BigDecimal`).
The numeric and boolean accessors also parse text, because some servers send every value as a string.

**Typed:** `ValueOnlyMapper` converts between AAS4J elements and ValueOnly.

```java
ValueOnlyMapper mapper = submodel.valueOnlyMapper();   // for the client's API version
Submodel reference = submodel.getSubmodel();            // the full element structure
Submodel current = mapper.applyValues(reference, submodel.getSubmodelValue());

var maxTemperature = (Property) submodel.getSubmodelElement("TechnicalData.MaxTemperature");
maxTemperature.setValue("90");
submodel.patchSubmodelElementValue("TechnicalData.MaxTemperature", mapper.toValueOnly(maxTemperature));
```

`applyValues` needs a reference with the full element structure (a normal GET or a template) and returns a deep copy; it never changes the reference.
Errors are `ValueOnlyMappingException` with the idShort path of the problem.
The JSON alone is ambiguous (`{"min":1,"max":2}` may be a `Range` or a collection), which is why the mapper needs the reference model.

## Operations

```java
OperationResult result = submodel.invokeOperation("Start", new DefaultOperationRequest.Builder()
        .inputArguments(List.of(new DefaultOperationVariable.Builder().value(speed).build()))
        .clientTimeoutDuration(DatatypeFactory.newInstance().newDuration("PT30S"))
        .build());
List<OperationVariable> output = result.getOutputArguments();

OperationResultValueOnly valueResult = submodel.invokeOperationValueOnly("Start",
        OperationRequestValueOnly.of(ValueOnly.parse("{\"Speed\": 1200}"), Duration.ofSeconds(30)));
```

A failed execution is reported in the result (`executionState`, `success`), not thrown.

## Asynchronous requests

Bulk requests of the registries, asynchronous operation invocation and asynchronous AASX uploads return an `AsyncHandle`.
Poll the status, or wait for the result:

```java
AsyncHandle handle = submodel.invokeOperationAsync("Calibrate", request);
OperationResult result = submodel.awaitOperationResult("Calibrate", handle,
        Duration.ofMinutes(2), Duration.ofSeconds(1));

AsyncHandle bulk = registry.postSubmodelDescriptorsBulk(descriptors);
BulkResult bulkResult = registry.awaitBulkResult(bulk, Duration.ofMinutes(1), Duration.ofMillis(500));
```

`getOperationStatus` / `getBulkStatus` / `getPackageUploadStatus` return `AsyncStatus.Running` or `AsyncStatus.Finished`.
`await...` throws `AsyncTimeoutException` when the timeout passes.
A rolled-back bulk request is reported in `BulkResult.success()`, not thrown.
From V3.1.2 on, servers require `clientTimeoutDuration` for asynchronous invocation.

## Attachments, downloads and streaming

`Attachment` holds content, content type and an optional file name.
It is used for File element attachments, shell thumbnails, `/serialization` and AASX packages.

```java
submodel.putAttachment("Documents.Manual", Attachment.of(pdfBytes, "application/pdf", "manual.pdf"));
Attachment manual = submodel.getAttachment("Documents.Manual");

Attachment aasx = repository.generateSerialization(List.of(), List.of(submodelId), false, SerializationFormat.AASX);
```

Uploads need a file name (`IllegalArgumentException` without one).
Download file names come from `X-FileName` or `Content-Disposition` and are sanitized (no directories, no control characters).

`Attachment` keeps the content in memory.
For large AASX packages use the streaming downloads of `AasxFileClient`:

```java
AttachmentInfo info = aasxFiles.downloadPackage(packageId, Path.of("/tmp/package.aasx"));
AttachmentInfo info2 = aasxFiles.downloadPackage(packageId, outputStream);
```

They copy the body without buffering and always release the connection.
The `Path` variant writes a temporary file next to the target and moves it into place only when the download is complete, so a failed download leaves an existing file untouched.
Uploads stay in memory, because Feign buffers request bodies.

## Query

V3.1 servers support the AAS Query Language on `POST /query/...`.
`AasQuery` wraps the JSON; results are `QueryPage<T>` with `items()` or, for `$select: "id"`, `identifiers()`.

```java
QueryPage<Submodel> result = repository.querySubmodels(
        AasQuery.parse("{\"$condition\": {\"$eq\": [{\"$field\": \"$sm#idShort\"}, {\"$strVal\": \"Nameplate\"}]}}"),
        PageRequest.of(50));
```

## HTTP transport

All clients use Apache HttpClient 5 through `feign-hc5`.

- **Retries.** Feign never retries. HttpClient retries an idempotent request (GET, HEAD, PUT, DELETE) once after an I/O error such as a stale keep-alive connection. POST and PATCH are never retried; no request is retried because of a response such as 503.
- **Redirects.** Followed, except cross-host redirects of requests with `Authorization`; `http` to `https` is followed; POST becomes GET on 301/302, 307/308 keep the method.
- **Encoding.** `/` in query values is sent as `%2F`.
- **Pool.** 50 connections per host, 200 in total; waiting for a connection and TLS handshakes are limited to 30 s.
- **Proxies and TLS.** System properties (`https.proxyHost`, `javax.net.ssl.trustStore`, ...) apply.

**Known limitation: host names must be valid RFC 1123 names.**
HttpClient 5 cannot send requests to host names with underscores (`my_service`).
A base URL with such a host fails on the first request (`NullPointerException: Host name`); `SubmodelEndpoints` and `AasEndpoints` reject such endpoint URLs immediately with `IllegalArgumentException`.
In Docker Compose, use service names or network aliases with hyphens.

## BaSyx milestone-15

The clients follow the specification.
Eclipse BaSyx `2.0.0-milestone-15` deviates in places; these opt-ins make the clients work with it:

| Situation | Opt-in |
|---|---|
| AASX File Server rejects plain form fields | `AasxFileClient.builder(url).base64UrlEncodedFormFields()`, or the property `aas.aasx-file.base64-url-encoded-form-fields=true` |
| `PATCH .../$value` accepts only string property values | `ValueOnlyMapper.forVersion(ApiVersion.V3_0).withPropertyValuesAsStrings(true)` |
| `PATCH .../$value` expects the old annotation key `annotation` | `.withLegacyAnnotationKey(true)` on the mapper |
| servers report V3.0 profiles | `apiVersion(ApiVersion.V3_0)` or `detectProfile()` |

Known deviations (no opt-in; the client cannot work around them):

- `/description` of the standalone submodel service is empty; `detectProfile()` falls back.
- `GET /submodels/{id}/$value` answers 500 for submodels with an Operation or Capability; Blob values are not Base64.
- `PATCH` of submodels and elements, `$reference`, `$path`, element `$metadata`, `invoke/$value` and asynchronous invocation answer 404 or 405.
- Operation invocation works only with the qualifier `invocationDelegation` and an allow-listed target host.
- `GET /submodels` ignores `idShort`, `level` and `extent`; `GET /shells` combines several asset ids with AND.
- Query, `$signed`, `$history` and `$recent-changes` are missing (404 or 400).
- The nested superpath `/shells/{id}/submodels/{id}` answers 404.
- Discovery implements only `GET /lookup/shells` (not `POST /lookup/shellsByAssetLink`).
- The concept description repository reports `ConceptDescriptionServiceSpecification` as its profile name (the client accepts it) and allows one filter criterion per request.

Details per service are in the design specification, `docs/superpowers/specs/2026-12-03-aas-clients-redesign-design.md`, sections 3.7 and 3.10 to 3.13.
````

- [ ] **Step 2: Check the internal links**

Run:

```bash
python3 - <<'EOF'
import os, re
for f in ['docs/clients/README.md']:
    s = re.sub(r'```.*?```', '', open(f).read(), flags=re.S)
    heads = {re.sub(r'[^a-z0-9 -]', '', h.lower()).replace(' ', '-') for h in re.findall(r'^#+ (.*)$', s, re.M)}
    bad = [a for a in re.findall(r'\]\(#([^)]+)\)', s) if a not in heads]
    missing = [l for l in re.findall(r'\]\(([^)#:]+)\)', s) if not os.path.exists(os.path.join(os.path.dirname(f), l))]
    print(f, bad, missing)
EOF
```

Expected: `docs/clients/README.md [] ['MIGRATION.md']` (`MIGRATION.md` is created in Task 8; no anchor is broken).

- [ ] **Step 3: Commit**

```bash
git add docs/clients/README.md
git commit -m "docs(clients): Add the clients guide"
```

---

### Task 8: Migration guide `docs/clients/MIGRATION.md`

**Files:**
- Create: `docs/clients/MIGRATION.md`

Sources: spec §2 (FQCN reuse, discovery rename), §3.1 (factories, properties), §3.4 (errors), §3.9 (transport behaviour), §3.12 – §3.13 and §5 phase 7 (method mappings), and the inventory tables of this plan. The registry and discovery mappings were derived from the old classes (`aas.clients/src/main/java/.../shellregistry/AasRegistryClient.java`, `submodelregistry/SubmodelRegistryClient.java`, `discovery/DiscoveryClient.java` at `6dce341`). The Java snippets were compiled like those of Task 7.

- [ ] **Step 1: Write the migration guide**

Create `docs/clients/MIGRATION.md` with exactly this content:

````markdown
# Migrating from `aas.clients` to the new client modules

Version 1.1.0 of the AAS SDK removes the module `aas.clients`.
It is replaced by ten modules `aas.clients.*` (see [README.md](README.md)).
The new clients have a different API: builders instead of constructors, exceptions instead of `null` or empty results, paging, profiles and API versions.
There is no compatibility layer; migrate each consumer in one step.

## 1. Never mix old and new

The new modules reuse the fully qualified class names of the old module, for example `org.eclipse.slm.aas.clients.submodelrepository.SubmodelRepositoryClient`.
If `aas.clients` 1.0.x and a new module are both on the classpath, whichever class loads first wins and the other module breaks at runtime.
Remove `aas.clients` completely, also from transitive dependencies (`mvn dependency:tree -Dincludes=org.eclipse.slm:aas.clients`).

## 2. Dependencies

Replace

```xml
<dependency>
    <groupId>org.eclipse.slm</groupId>
    <artifactId>aas.clients</artifactId>
    <version>1.0.0-SNAPSHOT</version>
</dependency>
```

with the BOM and the modules you use:

```xml
<dependencyManagement>
    <dependencies>
        <dependency>
            <groupId>org.eclipse.slm</groupId>
            <artifactId>aas.clients.bom</artifactId>
            <version>1.1.0-SNAPSHOT</version>
            <type>pom</type>
            <scope>import</scope>
        </dependency>
        <!-- spring-cloud-dependencies and other BOMs after it -->
    </dependencies>
</dependencyManagement>

<dependencies>
    <dependency>
        <groupId>org.eclipse.slm</groupId>
        <artifactId>aas.clients.submodel-repository</artifactId>
    </dependency>
    <dependency>
        <groupId>org.eclipse.slm</groupId>
        <artifactId>aas.clients.shell-registry</artifactId>
    </dependency>
</dependencies>
```

| Old client | New module |
|---|---|
| `submodelregistry.SubmodelRegistryClient` | `aas.clients.submodel-registry` |
| `shellregistry.AasRegistryClient` | `aas.clients.shell-registry` |
| `discovery.DiscoveryClient` | `aas.clients.discovery` |
| `submodelservice.SubmodelServiceClient`, `SubmodelOperationInvoker` | `aas.clients.submodel-service` |
| `submodelrepository.SubmodelRepositoryClient` | `aas.clients.submodel-repository` |
| `shellrepository.AasRepositoryClient` | `aas.clients.shell-repository` |
| `conceptdescriptionrepository.ConceptDescriptionRepositoryClient` | `aas.clients.concept-description-repository` |
| `auth.*` | `aas.clients.core` (comes with every module) |
| `IDTASubmodelTemplates` | `aas.model` |

**Import the BOM before `spring-cloud-dependencies`.** Otherwise Spring Cloud's Feign 13.17 wins over the 13.19 the clients need.

**AAS4J 2.0.2.** The clients are built against AAS4J 2.0.2. If your POM manages AAS4J itself (Eclipse SLM manages 1.0.2), raise it to 2.0.2; your own `<dependencyManagement>` wins over the BOM.

**Transitive dependencies you lose.** `aas.clients` pulled in a lot that the new modules do not.
Declare what your code uses directly:

| Was transitive through `aas.clients` | Typical use | Now |
|---|---|---|
| `org.eclipse.slm:aas.repositories` | server-side controllers, `org.eclipse.slm.aas.repositories.*` | declare it |
| `org.eclipse.slm:aas.model` | `aas.model` exceptions and results, `IDTASubmodelTemplates` | declare it |
| BaSyx `basyx.core`, `basyx.http`, `basyx.submodelservice-core` | `Base64UrlEncodedIdentifier`, `ElementDoesNotExistException`, pagination | through `aas.repositories`, or declare them |
| BaSyx client libraries (`basyx.*-client*`) | `ConnectedSubmodelRepository`, `SubmodelValueOnly`, ... | gone; use the new clients |
| `spring-cloud-starter-openfeign` | your own `@FeignClient`s | declare it |
| `spring-webflux` | `WebClient` | declare it |
| `aas4j-dataformat-aasx` | AASX (de)serialization | declare it |
| `spring-security-oauth2-resource-server`, `-jose` | `JwtAuthenticationToken` | declare them (optional dependencies of core) |

`aas.repositories` 1.1.0 itself no longer depends on `basyx.submodelrepository-client`.
That removes, among others, Spring Security, the OAuth2 resource server starter, Spring Boot Actuator, `spring-boot-starter-validation`, `jackson-datatype-jsr310` and Apache HttpClient 4 from its transitive dependencies.
Declare them if your application relied on getting them through `aas.repositories`.

## 3. Renamed and moved types

| Old | New |
|---|---|
| `org.eclipse.slm.aas.clients.auth.*` (six classes) | `org.eclipse.slm.aas.clients.core.auth.*`, same names and constructors |
| `org.eclipse.slm.aas.clients.IDTASubmodelTemplates` | `org.eclipse.slm.aas.model.IDTASubmodelTemplates` (module `aas.model`) |
| `org.eclipse.slm.aas.clients.discovery.DiscoveryClient` | `org.eclipse.slm.aas.clients.discovery.AasDiscoveryClient` |
| `org.eclipse.slm.aas.clients.base.FeignResponseException` | `org.eclipse.slm.aas.clients.core.error.AasClientException` and subclasses |
| `org.eclipse.slm.aas.model.discovery.AssetLink` | `org.eclipse.slm.aas.clients.discovery.AssetLink` (record: `AssetLink.of(name, value)`) |
| `org.eclipse.slm.aas.model.shellregistry.exceptions.ShellDescriptorNotFoundException` | `org.eclipse.slm.aas.clients.shellregistry.ShellDescriptorNotFoundException` |
| `org.eclipse.slm.aas.model.shellregistry.exceptions.SubmodelDescriptorNotFoundException` | `org.eclipse.slm.aas.clients.shellregistry.ShellSubmodelDescriptorNotFoundException` |
| `org.eclipse.slm.aas.model.shellregistry.requests.GetAllShellDescriptorsFilter` | `ShellDescriptorFilter` (asset kind, asset type) plus `PageRequest` (limit, cursor) |
| `org.eclipse.slm.aas.model.shellregistry.respones.GetAssetAdministrationShellDescriptorsResult` | `Page<AssetAdministrationShellDescriptor>` |
| `org.eclipse.slm.aas.model.shellregistry.respones.GetSubmodelDescriptorsResult` | `Page<SubmodelDescriptor>` |
| `org.eclipse.slm.aas.model.shellrepository.exceptions.SubmodelRuntimeException` | `AasClientException` |
| `org.eclipse.slm.aas.model.discovery.respones.GetAasIdsByAssetLinkResults` | `Page<String>` |
| `org.eclipse.slm.aas.model.discovery.expcetions.DiscoveryClientRuntimeException` | `AasClientException` |
| `org.eclipse.slm.aas.repositories.exceptions.SubmodelNotFoundException` (thrown by the old `getSubmodelOrThrow`) | `org.eclipse.slm.aas.clients.submodelrepository.SubmodelNotFoundException` |

The `aas.model` types in the rows above are deleted in 1.1.0.
`aas.model` keeps `shared.*`, `shellrepository.exceptions.ShellNotFoundException`, `submodelregistry.*`, `submodelrepository.*` and `IDTASubmodelTemplates`.

Watch the simple names: `SubmodelNotFoundException`, `ShellNotFoundException` and `SubmodelDescriptorNotFoundException` exist both in `aas.model`/`aas.repositories` (server side) and in the client modules.
A `catch` around a client call must import the client's class.

`FeignResponseException` getters:

| `FeignResponseException` | `AasClientException` |
|---|---|
| `getStatusCode()` | `getStatus()` |
| `getBody()` | `getResponseBody()` |
| `getRequestUrl()` | `getRequestUrl()` |
| `getRequestHttpMethod()` | `getHttpMethod()` |
| `getRequestHeaders()` | – |
| – | `getMessages()` (parsed `Result` messages) |

Instead of checking the status code, catch the subclass: `NotFoundException` (404), `ConflictException` (409), `BadRequestException` (400), and so on.

## 4. Construction

The public constructors are gone.
Use the builder, or the Spring factory.

```java
// old
var client = new SubmodelRepositoryClient(url, auth, true, Duration.ofSeconds(5), Duration.ofSeconds(30));

// new
var client = SubmodelRepositoryClient.builder(url)
        .auth(auth)
        .disableSslCertificateValidation()
        .connectTimeout(Duration.ofSeconds(5))
        .readTimeout(Duration.ofSeconds(30))
        .build();
```

**API version.** Without `apiVersion(...)` or profiles, a new client speaks V3.2, the latest version.
The old clients spoke V3.0.
For V3.0 servers such as BaSyx milestone-15, call `.apiVersion(ApiVersion.V3_0)` or `.detectProfile()`.
The version matters for ValueOnly payloads, AASX media types and V3.1/V3.2-only operations.

### Spring factories

| Old | New |
|---|---|
| `submodelRegistryClientFactory.getClient()` | unchanged |
| `aasRegistryClientFactory.getClient()` | unchanged |
| `submodelRepositoryClientFactory.getClient()` | unchanged |
| `aasRepositoryClientFactory.getClient()` | unchanged |
| `aasRepositoryClientFactory.getClient(JwtAuthenticationToken token)` | `getClient(new JwtAuthenticationTokenAuthRequestInterceptor(token))` |
| `@Autowired ConceptDescriptionRepositoryClient` (the old client was a `@Component`) | `conceptDescriptionRepositoryClientFactory.getClient()` |
| `new DiscoveryClient(url, auth)` | `aasDiscoveryClientFactory.getClient(auth)`, or `AasDiscoveryClient.builder(url).auth(auth).build()` |
| `SubmodelRepositoryClientFactory.FromSubmodelDescriptor(descriptor[, jwt])` | `SubmodelEndpoints.forDescriptor(descriptor, auth)` (a client bound to the submodel; see below) |
| `AasRepositoryClientFactory.FromShellDescriptor(descriptor[, jwt])` | `AasEndpoints.forDescriptor(descriptor, auth)` (a client bound to the shell) |
| `SubmodelServiceClient.FromSubmodelDescriptor(descriptor, jwt)` | `SubmodelEndpoints.forDescriptor(descriptor, auth)` |

All factories also offer `getClient(AuthRequestInterceptor)` and `clientBuilder()`.

`SubmodelEndpoints.forDescriptor` and `AasEndpoints.forDescriptor` return clients bound to one submodel or shell, not repository clients:
`FromSubmodelDescriptor(d, jwt).getSubmodel(d.getId())` becomes `SubmodelEndpoints.forDescriptor(d, auth).getSubmodel()`.
For "no authentication", pass `(AuthRequestInterceptor) null` (a bare `null` is ambiguous).

### Property keys and discovery ids

| Client | Property | Discovery service id | Change |
|---|---|---|---|
| Submodel registry | `aas.submodel-registry.url` | `submodel-registry` | none |
| AAS registry | `aas.aas-registry.url` | `aas-registry` | none |
| Submodel repository | `aas.submodel-repository.url` | `submodel-repository` | none |
| AAS repository | `aas.aas-repository.url` | `aas-repository` | none |
| Concept description repository | `aas.concept-descriptions-repository.url` | `concept-description-repository` | discovery id new |
| Discovery | `aas.discovery.url` | `discovery` | new (old client had no factory) |
| Submodel service | `aas.submodel-service.url` | `submodel-service` | new |
| AAS service | `aas.aas-service.url` | `aas-service` | new |
| AASX file server | `aas.aasx-file.url`, `aas.aasx-file.base64-url-encoded-form-fields` | `aasx-file` | new |

Differences in URL resolution:

- The property is optional. The old factories failed at startup without it; the new ones fail in `getClient()` (`IllegalStateException`) when neither the property nor a discovery instance gives a URL.
- A discovered instance's URL is its `getUri()` (scheme from the instance, for example `https`), not `http://host:port`.
- The metadata `path` gets a leading `/` if it has none.
- A failing discovery client falls back to the property instead of failing.

## 5. Method mappings

Identifiers are passed raw in old and new clients.

### Submodel registry (`SubmodelRegistryClient`)

| Old | New |
|---|---|
| `getAllSubmodelDescriptors()` (list; empty on every error) | `streamAllSubmodelDescriptors().toList()`, or `getAllSubmodelDescriptors(PageRequest)` for one page |
| `getSubmodelDescriptor(id)` (`Optional`; empty on every error) | `findSubmodelDescriptor(id)` (empty on 404 only), or `getSubmodelDescriptor(id)` (throws `SubmodelDescriptorNotFoundException`) |
| `findSubmodelDescriptorsWithSemanticIds(semanticIds)` | `streamAllSubmodelDescriptors().filter(...)`; the registry API has no semantic id filter |
| `createOrUpdateSubmodelDescriptor(descriptor)` | `upsertSubmodelDescriptor(descriptor)` |
| `registerSubmodel(url, id, idShort, semanticId)` | build a `DefaultSubmodelDescriptor` (see below) and call `upsertSubmodelDescriptor` |
| `unregisterSubmodel(id)` | `deleteSubmodelDescriptor(id)` (throws `SubmodelDescriptorNotFoundException` on 404) |

```java
var descriptor = new DefaultSubmodelDescriptor.Builder()
        .id(submodelId)
        .idShort(idShort)
        .semanticId(new DefaultReference.Builder()
                .type(ReferenceTypes.EXTERNAL_REFERENCE)
                .keys(new DefaultKey.Builder().type(KeyTypes.SUBMODEL).value(semanticId).build())
                .build())
        .endpoints(new DefaultEndpoint.Builder()
                ._interface("SUBMODEL-3.0")
                .protocolInformation(new DefaultProtocolInformation.Builder()
                        .endpointProtocol("http")
                        .href(submodelUrl)
                        .build())
                .build())
        .build();
registry.upsertSubmodelDescriptor(descriptor);
```

### AAS registry (`AasRegistryClient`)

| Old | New |
|---|---|
| `getAllShellDescriptors(GetAllShellDescriptorsFilter)` | `getAllShellDescriptors(new ShellDescriptorFilter(assetKind, assetType), PageRequest.of(limit).withCursor(cursor))`, or `streamAllShellDescriptors(filter)` |
| `getAasDescriptor(aasId)` (`Optional`; empty on every error) | `findShellDescriptor(aasId)` (empty on 404 only) |
| `getAasDescriptorOrThrow(aasId)` | `getShellDescriptor(aasId)` |
| `createOrUpdateShellDescriptor(descriptor)` | `upsertShellDescriptor(descriptor)` |
| `deleteShellDescriptor(aasId)` | unchanged (throws the new `ShellDescriptorNotFoundException`) |
| `addSubmodelDescriptorToAas(aasId, descriptor)`, `createOrUpdateSubmodelDescriptor(aasId, descriptor)` | `upsertSubmodelDescriptor(aasId, descriptor)` |
| `getAllSubmodelDescriptors(aasId)` (`GetSubmodelDescriptorsResult`) | `streamAllSubmodelDescriptors(aasId).toList()`, or `getAllSubmodelDescriptors(aasId, PageRequest)` |
| `getSubmodelDescriptor(aasId, smId)` (`Optional`; empty on every error) | `findSubmodelDescriptor(aasId, smId)` |
| `getSubmodelDescriptorOrThrow(aasId, smId)` | `getSubmodelDescriptor(aasId, smId)` (throws `ShellSubmodelDescriptorNotFoundException`) |
| `deleteSubmodelDescriptor(aasId, smId)` | unchanged (throws `ShellSubmodelDescriptorNotFoundException` instead of `ShellDescriptorNotFoundException("aasId:smId")`) |

The old client sent `assetType` raw; the new one Base64URL-encodes it, as the specification requires.
The old PUT fallback of `addSubmodelDescriptorToAas` sent unencoded ids; `upsertSubmodelDescriptor` encodes them.

### Discovery (`DiscoveryClient` → `AasDiscoveryClient`)

| Old | New |
|---|---|
| `new DiscoveryClient(url, auth)` | `AasDiscoveryClient.builder(url).auth(auth).build()` or `AasDiscoveryClientFactory` |
| `getAllAssetAdministrationShellIdsByAssetId(assetId)` (`String[]`; sent the non-standard `?assetId=`) | `streamAllShellIdsByAssetIds(List.of(globalAssetId)).toList()` with a `SpecificAssetId` named `globalAssetId` (see below) |
| `getAllAssetAdministrationShellIdsByAssetLink(AssetLink)` (`String[]`) | `streamAllShellIdsByAssetIds(List.of(specificAssetId)).toList()` (GET, all versions); or `streamAllShellIdsByAssetLinks(List.of(AssetLink.of(name, value))).toList()` (POST, V3.1+; not implemented by BaSyx milestone-15) |

```java
SpecificAssetId globalAssetId = new DefaultSpecificAssetId.Builder()
        .name("globalAssetId")
        .value(assetId)
        .build();
List<String> shellIds = discovery.streamAllShellIdsByAssetIds(List.of(globalAssetId)).toList();
```

New in the discovery client: `getAssetLinks`, `findAssetLinks`, `postAssetLinks`, `deleteAssetLinks`.

### Submodel repository (`SubmodelRepositoryClient`)

| Old | New |
|---|---|
| `getAllSubmodels()` | `streamAllSubmodels().toList()` |
| `getSubmodel(id)` (`Optional`; empty on every error) | `findSubmodel(id)` (empty on 404 only), or `getSubmodel(id)` (throws `SubmodelNotFoundException`) |
| `getSubmodelOrThrow(id)` | `getSubmodel(id)` |
| `getSubmodelValueOnly(id)` (BaSyx `SubmodelValueOnly`; `null` on errors) | `submodel(id).getSubmodelValue()` (`ValueOnly`) |
| `createOrUpdateSubmodel(submodel)` (sanitized idShorts, logged errors) | `upsertSubmodel(submodel)` (sends the submodel as given, throws) |
| `deleteSubmodel(id)` (logged errors) | `deleteSubmodel(id)` (throws `SubmodelNotFoundException` on 404) |
| `getSubmodelElement(smId, path)` (`null` on errors) | `submodel(smId).getSubmodelElement(path)`, or `findSubmodelElement(path)` |
| `createSubmodelElement(smId, element)` | `submodel(smId).postSubmodelElement(element)` |
| `updateSubmodelElement(smId, path, element)` | `submodel(smId).putSubmodelElement(path, element)` |
| `createOrUpdateSubmodelElement(smId, path, element)` | `putSubmodelElement(path, element)`; on `SubmodelElementNotFoundException`, `postSubmodelElement(parentPath, element)` (or `postSubmodelElement(element)` at top level) |
| `invokeOperation(smId, path, OperationVariable[])` | `submodel(smId).invokeOperation(path, OperationRequest)` (see [Operations](#operations)) |
| `querySubmodel(int limit, String cursor, Map query)` (`SubmodelQueryResult`; `null` on errors) | `querySubmodels(AasQuery.parse(json), PageRequest.of(limit).withCursor(cursor))` (`QueryPage<Submodel>`) |
| `getSubmodelRepositoryUrl()` | `baseUrl()` |

### Submodel service (`SubmodelServiceClient`)

The old constructor took the URL including `/submodel`; the new builder takes the URL **without** it and appends `/submodel`.

| Old | New |
|---|---|
| `new SubmodelServiceClient("http://host/submodel", auth)` | `SubmodelServiceClient.builder("http://host").auth(auth).build()`, or `SubmodelEndpoints.forUrl("http://host/submodel", ApiVersion.V3_0, auth)` |
| `getSubmodel()` (`Optional`; empty on every error) | `getSubmodel()` (throws) |
| `getSubmodelElements()` | `getSubmodel().getSubmodelElements()`, or `streamAllSubmodelElements().toList()` |
| `getSubmodelValues()` (map of top-level Property values) | `getSubmodelValue()` (`ValueOnly` of all elements) |
| `invokeOperation(path, OperationVariable[])` | `invokeOperation(path, OperationRequest)` |
| `SubmodelOperationInvoker.invokeOperation(descriptor, jwt, path, vars)` | `SubmodelEndpoints.forDescriptor(descriptor, new JwtAuthenticationTokenAuthRequestInterceptor(jwt)).invokeOperation(path, request)` |

#### Operations

```java
// old
OperationVariable[] output = client.invokeOperation("Start", new OperationVariable[] {variable});

// new
OperationResult result = client.invokeOperation("Start", new DefaultOperationRequest.Builder()
        .inputArguments(List.of(variable))
        .clientTimeoutDuration(DatatypeFactory.newInstance().newDuration("PT60S"))
        .build());
List<OperationVariable> output = result.getOutputArguments();
```

The old call threw BaSyx's `ElementDoesNotExistException` for a missing operation; the new one throws `SubmodelElementNotFoundException`.
A failed execution is reported in `result.getExecutionState()` and `result.getSuccess()`, not thrown.

### AAS repository (`AasRepositoryClient`)

| Old | New |
|---|---|
| `getAas(aasId)` (`Optional`; empty on every error) | `findShell(aasId)` (empty on 404 only), or `getShell(aasId)` (throws `ShellNotFoundException`) |
| `createOrUpdateAas(aas)` (logged errors) | `upsertShell(aas)` (throws) |
| `deleteAAS(aasId)` | `deleteShell(aasId)` |
| `addSubmodelReferenceToAas(aasId, submodel)`, `addSubmodelReferenceToAas(aasId, smId)` | `shell(aasId).postSubmodelReference(reference)` with a model reference (see below); a duplicate is now a `ConflictException` and a missing shell a `NotFoundException`, both thrown |
| `removeSubmodelReferenceFromAas(aasId, smId)` | `shell(aasId).deleteSubmodelReference(smId)` |

```java
Reference reference = new DefaultReference.Builder()
        .type(ReferenceTypes.MODEL_REFERENCE)
        .keys(new DefaultKey.Builder().type(KeyTypes.SUBMODEL).value(submodelId).build())
        .build();
try {
    repository.shell(aasId).postSubmodelReference(reference);
} catch (ConflictException alreadyThere) {
    // the old client ignored duplicates silently
}
```

### Concept description repository (`ConceptDescriptionRepositoryClient`)

| Old | New |
|---|---|
| inject the client (`@Component`, property `aas.concept-descriptions-repository.url`) | inject `ConceptDescriptionRepositoryClientFactory` (same property) and call `getClient()` |
| `createOrUpdateConceptDescription(cd)` (logged errors) | `upsertConceptDescription(cd)` (throws) |
| `getConceptDescription(id)` (`Optional`; empty on every error) | `findConceptDescription(id)` (empty on 404 only), or `getConceptDescription(id)` (throws `ConceptDescriptionNotFoundException`) |

### Bound service clients

`SubmodelServiceClient.boundTo(rootConfig, path, profiles)` is internal; prefer `SubmodelEndpoints`.
If you call it, pass a `SubmodelServiceProfile`, a `SubmodelSuperpathProfile` or `ActiveProfiles.unrestricted(version)`; other profiles are rejected with `IllegalArgumentException`.

## 6. Behaviour changes

- **Errors are thrown.** No method logs and swallows an error or returns `null`. `find...` returns `Optional.empty()` for 404 only; every other error is thrown. Review every place that relied on an empty `Optional` or `null` for "server unreachable".
- **Exceptions.** One hierarchy (`AasClientException`) replaces `FeignResponseException`, BaSyx's `ElementDoesNotExistException`/`CollidingIdentifierException`/`ApiException` and `SubmodelRuntimeException`. Transport errors are Feign's `RetryableException`.
- **No sanitizing.** `createOrUpdateSubmodel` rewrote idShorts and truncated values with `SubmodelSanitizer`. `upsertSubmodel` sends the submodel unchanged; invalid input is rejected by the server (`BadRequestException`).
- **Profiles.** A client restricted by `profile(...)` or `detectProfile()` throws `OperationNotSupportedByProfileException` before sending a request for an operation outside its profiles. The default is unrestricted, like the old clients.
- **API version.** The default is V3.2 (see [Construction](#4-construction)).
- **HTTP client.** Apache HttpClient 5 replaces `HttpURLConnection`, the BaSyx `java.net.http` clients and WebClient:
  - cross-host redirects of requests with `Authorization` are not followed (the 3xx is returned); `http` to `https` redirects are followed; POST becomes GET on 301/302, 307/308 keep the method;
  - idempotent requests (GET, PUT, DELETE) are retried once after an I/O error such as a stale connection; POST and PATCH never; no retry because of a response;
  - `/` in query values is sent as `%2F`;
  - host names must be valid RFC 1123 names: hosts with underscores (`my_service`) do not work any more. Rename Docker Compose services or add a network alias with a hyphen.
  - default timeouts: connect 10 s, read 60 s.
- **Encoding.** All identifiers in paths and query parameters are Base64URL-encoded without padding, including `assetType` in the AAS registry filter.
- **idShort paths** are validated before the request; `/`, `%`, `?`, `#` and whitespace are rejected with `IllegalArgumentException`.
- **Paging.** `getAll...(PageRequest)` returns one page; `streamAll...()` returns everything, page by page. The old `getAllSubmodels()` returned only the server's first page, and `getAllSubmodelDescriptors()` asked for `Integer.MAX_VALUE` items in one page.
- **TLS.** `disableSslCertificateValidation()` also disables host name verification. The OAuth2 token request always validates certificates.

## 7. Removed without replacement

| Old class | Why | What to do |
|---|---|---|
| `base.FeignClientFactory`, `base.ResponseErrorDecoder`, `base.CustomAasJsonSerializer`, `utils.ClientUtils` | internals | use the clients; for your own Feign clients configure Feign yourself |
| `submodelrepository.SubmodelRepositoryQueryApiClient`, `*ApiClient` interfaces | internals | use the client methods |
| `submodelrepository.SubmodelSanitizer` | changed user data silently | validate or fix idShorts in your code before upload |
| `submodelservice.SubmodelOperationInvoker` | replaced | `SubmodelEndpoints.forDescriptor(descriptor, auth).invokeOperation(path, request)` |
| `utils.ShellUtils.createShellDescriptorForShell(aas, scheme, href)` | registration helper, not a client | build the descriptor yourself (below) |
| `utils.SubmodelUtils.createSubmodelDescriptorForSubmodel(sm, scheme, href)` | registration helper, not a client | build the descriptor yourself (below) |
| `utils.SubmodelUtils.findSubmodelElement(elements, path)` | local helper | `submodel(id).findSubmodelElement(path)` on the server, or walk the elements yourself (below) |

Shell descriptor for a shell:

```java
static AssetAdministrationShellDescriptor shellDescriptor(AssetAdministrationShell aas, String scheme, String href) {
    var builder = new DefaultAssetAdministrationShellDescriptor.Builder()
            .id(aas.getId())
            .idShort(aas.getIdShort())
            .description(aas.getDescription())
            .displayName(aas.getDisplayName())
            .extensions(aas.getExtensions())
            .administration(aas.getAdministration())
            .endpoints(new DefaultEndpoint.Builder()
                    ._interface("AAS-3.0")
                    .protocolInformation(new DefaultProtocolInformation.Builder()
                            .endpointProtocol(scheme)
                            .href(href)
                            .build())
                    .build());
    var assetInformation = aas.getAssetInformation();
    if (assetInformation != null) {
        builder.globalAssetId(assetInformation.getGlobalAssetId())
                .assetKind(assetInformation.getAssetKind())
                .assetType(assetInformation.getAssetType())
                .specificAssetIds(assetInformation.getSpecificAssetIds());
    }
    return builder.build();
}
```

Submodel descriptor for a submodel:

```java
static SubmodelDescriptor submodelDescriptor(Submodel submodel, String scheme, String href) {
    return new DefaultSubmodelDescriptor.Builder()
            .id(submodel.getId())
            .idShort(submodel.getIdShort())
            .semanticId(submodel.getSemanticId())
            .supplementalSemanticIds(submodel.getSupplementalSemanticIds())
            .description(submodel.getDescription())
            .displayName(submodel.getDisplayName())
            .extensions(submodel.getExtensions())
            .administration(submodel.getAdministration())
            .endpoints(new DefaultEndpoint.Builder()
                    ._interface("SUBMODEL-3.0")
                    .protocolInformation(new DefaultProtocolInformation.Builder()
                            .endpointProtocol(scheme)
                            .href(href)
                            .build())
                    .build())
            .build();
}
```

Local element lookup by an idShort path of collections (`Coll.Prop`), as the old helper did:

```java
static Optional<SubmodelElement> findSubmodelElement(List<SubmodelElement> elements, String idShortPath) {
    var segments = idShortPath.split("\\.", 2);
    var element = elements.stream().filter(e -> segments[0].equals(e.getIdShort())).findFirst();
    if (element.isEmpty() || segments.length == 1) {
        return element;
    }
    return element.get() instanceof SubmodelElementCollection collection
            ? findSubmodelElement(collection.getValue(), segments[1])
            : Optional.empty();
}
```

(The old helper returned a non-collection element even when the path went deeper; this version returns empty.)

## 8. Checklist

1. Remove `aas.clients`; import `aas.clients.bom` before `spring-cloud-dependencies`; add the modules you use.
2. Add the dependencies you got transitively (section 2); raise AAS4J to 2.0.2.
3. Fix imports: `auth` → `core.auth`, `IDTASubmodelTemplates` → `aas.model`, `DiscoveryClient` → `AasDiscoveryClient`, deleted `aas.model` types (section 3).
4. Replace constructors by builders or factories (section 4); set `apiVersion(ApiVersion.V3_0)` for V3.0 servers.
5. Rename methods (section 5).
6. Replace `catch (FeignResponseException e)` and status checks by the exception subclasses; remove `null` checks that relied on swallowed errors.
7. Check host names for underscores.
8. Run your integration tests against the real servers.
````

- [ ] **Step 2: Check the internal links of both documents**

Run:

```bash
python3 - <<'EOF'
import os, re
for f in ['docs/clients/README.md', 'docs/clients/MIGRATION.md']:
    s = re.sub(r'```.*?```', '', open(f).read(), flags=re.S)
    heads = {re.sub(r'[^a-z0-9 -]', '', h.lower()).replace(' ', '-') for h in re.findall(r'^#+ (.*)$', s, re.M)}
    bad = [a for a in re.findall(r'\]\(#([^)]+)\)', s) if a not in heads]
    missing = [l for l in re.findall(r'\]\(([^)#:]+)\)', s) if not os.path.exists(os.path.join(os.path.dirname(f), l))]
    print(f, bad, missing)
EOF
```

Expected:

```
docs/clients/README.md [] []
docs/clients/MIGRATION.md [] []
```

- [ ] **Step 3: Commit**

```bash
git add docs/clients/MIGRATION.md
git commit -m "docs(clients): Add the migration guide from the old aas.clients module"
```

---

### Task 9: Root `README.md`

**Files:**
- Modify: `README.md` (replace the whole file)

The root README stays the landing page: module list, the shortest possible quick start, links to the two guides, the build command.

- [ ] **Step 1: Replace the README**

Replace the content of `README.md` with:

````markdown
# Eclipse SLM - AAS SDK

Java SDK for working with Asset Administration Shell (AAS).

## Modules

- `aas.model` – Shared model classes for working with AAS.
- `aas.repositories` – Reusable components to implement AAS repositories.
- `aas.clients.*` – Clients for the AAS HTTP APIs (IDTA-01002 Part 2), one module per service:
  - `aas.clients.core` – shared configuration, errors, paging, ValueOnly and authentication;
  - `aas.clients.submodel-service`, `aas.clients.shell-service`;
  - `aas.clients.submodel-repository`, `aas.clients.shell-repository`;
  - `aas.clients.submodel-registry`, `aas.clients.shell-registry`, `aas.clients.discovery`;
  - `aas.clients.aasx-file`, `aas.clients.concept-description-repository`.
- `aas.clients.bom` – BOM for the client modules and the Feign, HttpClient 5 and AAS4J versions they need.
- `aas.test` – Testcontainers for Eclipse BaSyx, used by the tests.

## Clients

Import the BOM (before `spring-cloud-dependencies`) and add the clients you need:

```xml
<dependencyManagement>
    <dependencies>
        <dependency>
            <groupId>org.eclipse.slm</groupId>
            <artifactId>aas.clients.bom</artifactId>
            <version>1.1.0-SNAPSHOT</version>
            <type>pom</type>
            <scope>import</scope>
        </dependency>
    </dependencies>
</dependencyManagement>

<dependencies>
    <dependency>
        <groupId>org.eclipse.slm</groupId>
        <artifactId>aas.clients.submodel-repository</artifactId>
    </dependency>
</dependencies>
```

```java
var repository = SubmodelRepositoryClient.builder("http://localhost:8081")
        .auth(new BearerTokenAuthRequestInterceptor(token))
        .build();
Submodel submodel = repository.getSubmodel("https://example.com/ids/sm/4711");
```

- [Clients guide](docs/clients/README.md): modules, Spring factories and properties, profiles, API versions, ValueOnly, attachments, asynchronous requests, BaSyx notes.
- [Migration from `aas.clients`](docs/clients/MIGRATION.md): the old `aas.clients` module was removed in 1.1.0.

## Build

```bash
mvn clean verify -Dgpg.skip=true
```

Integration tests (`*IntegrationTest`) start Eclipse BaSyx containers and need Docker.

## License

This project is licensed under the MIT License. See [`LICENSE`](LICENSE) for details.
````

- [ ] **Step 2: Check the links**

Run:

```bash
python3 - <<'EOF'
import os, re
s = re.sub(r'```.*?```', '', open('README.md').read(), flags=re.S)
print([l for l in re.findall(r'\]\(([^)#:]+)\)', s) if not os.path.exists(l)])
EOF
```

Expected: `[]`

Run: `grep -n "aas.clients\` – Clients" README.md`
Expected: no output (the line for the old module is gone).

- [ ] **Step 3: Commit**

```bash
git add README.md
git commit -m "docs: Describe the new client modules and link the clients guides in the README"
```

---

### Task 10: Update the spec and run the full build

**Files:**
- Modify: `docs/superpowers/specs/2026-12-03-aas-clients-redesign-design.md`

- [ ] **Step 1: Status line**

Replace

```markdown
**Status:** Approved (brainstorming), pending implementation plans per phase
```

with

```markdown
**Status:** Implemented (phases 1 – 7, see §5); final decisions of phase 7 in 3.14
```

- [ ] **Step 2: BOM paragraph (section 2)**

Replace the paragraph

```markdown
A BOM module (`aas.clients.bom`) is created in phase 7, once all clients exist. It must not inherit the root POM, because otherwise importing it would also import the Spring Boot BOM. Because it does not inherit the root POM, it must pin the Feign artifacts (`feign-core`, `feign-jackson`, `feign-form`, `feign-hc5`) to `${feign.version}` itself; otherwise consumers that import the Spring Cloud BOM get Spring Cloud's older Feign.
```

with

```markdown
A BOM module (`aas.clients.bom`) was created in phase 7, once all clients existed. It does not inherit the root POM, because otherwise importing it would also import the Spring Boot BOM. Because it does not inherit the root POM, it pins the Feign artifacts (`feign-core`, `feign-jackson`, `feign-slf4j`, `feign-hc5`, `feign-form`) to `${feign.version}` itself; otherwise consumers that import the Spring Cloud BOM get Spring Cloud's older Feign. It also pins HttpClient 5 and aas4j (see 3.14). Consumers must import it before `spring-cloud-dependencies`, because the first imported BOM wins.
```

- [ ] **Step 3: Removal bullet (section 2)**

Replace

```markdown
- The old `aas.clients` module is removed together with all `basyx.*-client*` dependencies.
```

with

```markdown
- The old `aas.clients` module was removed in phase 7 together with all `basyx.*-client*` dependencies, including the unused `basyx.submodelrepository-client` of `aas.repositories`.
```

- [ ] **Step 4: DTO bullet (section 2)**

Replace

```markdown
- DTOs in `aas.model` that only the clients use (result types, filters, client exceptions) move into the respective client module. Types still needed by `aas.repositories` stay in `aas.model`.
```

with

```markdown
- DTOs in `aas.model` that only the old clients used (result types, filters, client exceptions) were deleted in phase 7; the client modules have their own equivalents (see 3.14). Types still needed by `aas.repositories`, and the server-side exceptions, stay in `aas.model`.
```

- [ ] **Step 5: Phase 7 item (section 5)**

At the start of the phase 7 item, replace

```markdown
7. **Cleanup:** remove the old `aas.clients` module
```

with

```markdown
7. **Cleanup (done, see 3.14):** remove the old `aas.clients` module
```

(The rest of the item, including the migration notes, stays: it is the source of `docs/clients/MIGRATION.md`.)

- [ ] **Step 6: New section 3.14**

Insert the following section directly before the heading `## 4. Testing` (after the last bullet of 3.13, `` - **BaSyx milestone-15.** CD repository … ``), followed by an empty line:

```markdown
### 3.14 Migration, BOM and documentation (phase 7)

- **Removal.** Nothing in this repository used the old `aas.clients` module (it depended on `aas.repositories`, `aas.model` and `aas.test`, not the other way round), so it was deleted in one commit, with the root property `mapstruct.version` that only it used. `aas.repositories` declared `basyx.submodelrepository-client` without using a class of it; the dependency was dropped. This also removes, from the transitive dependencies of `aas.repositories`, Spring Security and the OAuth2 resource server starter, Spring Boot Actuator, `spring-boot-starter-validation`, `jackson-datatype-jsr310`, Apache HttpClient 4, `basyx.authorization` and `basyx.client`; the migration guide lists them.
- **Old classes without a new counterpart.** `IDTASubmodelTemplates` moved unchanged to `aas.model` (`org.eclipse.slm.aas.model.IDTASubmodelTemplates`), because Eclipse SLM uses it and semantic ids are model knowledge. The auth interceptors live on in `core.auth` with the same names and constructors (phase 1). Dropped: `SubmodelSanitizer` (it changed user data silently), `SubmodelOperationInvoker` (replaced by `SubmodelEndpoints`), the internals `FeignClientFactory`, `ResponseErrorDecoder`, `CustomAasJsonSerializer`, `ClientUtils` and the `*ApiClient` interfaces (replaced by core), and the helpers `ShellUtils.createShellDescriptorForShell`, `SubmodelUtils.createSubmodelDescriptorForSubmodel` and `SubmodelUtils.findSubmodelElement`, whose replacement code is in the migration guide. The old tests were dropped; their behaviour is covered by the new modules' tests.
- **`aas.model`.** Deleted: `discovery.AssetLink`, `discovery.expcetions.DiscoveryClientRuntimeException`, `discovery.respones.GetAasIdsByAssetLinkResults`, `shellregistry.exceptions.ShellDescriptorNotFoundException`, `shellregistry.exceptions.SubmodelDescriptorNotFoundException`, `shellregistry.requests.GetAllShellDescriptorsFilter`, `shellregistry.respones.GetAssetAdministrationShellDescriptorsResult`, `shellregistry.respones.GetSubmodelDescriptorsResult` and `shellrepository.exceptions.SubmodelRuntimeException`: they existed only as arguments, results or exceptions of old-client methods. Kept: `shared.*`, `submodelregistry.respones.GetSubmodelDescriptorsResult`, `submodelrepository.responses.SubmodelQueryResult` and `submodelrepository.exceptions.SubmodelNotFoundException` (used by `aas.repositories`), the server-side `@ResponseStatus(404)` exceptions `shellrepository.exceptions.ShellNotFoundException` (thrown by Eclipse SLM) and `submodelregistry.exceptions.SubmodelDescriptorNotFoundException`, and `IDTASubmodelTemplates`. Nothing is kept deprecated: 1.1.0 is the breaking release.
- **BOM content.** The ten client modules at `${project.version}`; Feign 13.19 (`feign-core`, `feign-jackson`, `feign-slf4j`, `feign-hc5`, `feign-form`); `httpclient5` 5.6.5 and `httpcore5`/`httpcore5-h2` 5.4.4 (the versions of `feign-parent` 13.19 and Spring Boot 4.2.0; 5.4+ is required, see 3.9); aas4j 2.0.2 (`aas4j-model`, `aas4j-dataformat-core`, `aas4j-dataformat-json`), pinned because aas4j publishes no BOM and BaSyx brings older versions transitively. Spring, Jackson and SLF4J are left to the consumer's Spring Boot BOM. The BOM has no parent, so it repeats the publishing metadata and the `central-publishing-maven-plugin`/`maven-gpg-plugin` configuration of the root; its version and the Feign and aas4j versions must be kept in step with the root POM.
- **Consumer check.** Maven cannot import a BOM from the same reactor, so the check is a `maven-invoker-plugin` project (`aas.clients.bom/src/it/spring-cloud-consumer`): it imports the BOM, `spring-boot-dependencies` 4.2.0 and `spring-cloud-dependencies` 2026.0.0, runs `help:effective-pom`, and `verify.groovy` asserts the managed versions (client modules, Feign 13.19, httpclient5 5.4+, aas4j). It runs in every `mvn verify` and installs the BOM only into `target/it-repo`. Imported after `spring-cloud-dependencies`, the BOM loses: every Feign artifact resolves to 13.17 (`feign-bom` of Spring Cloud OpenFeign 5.1.0).
- **Documentation.** `docs/clients/README.md` (modules, quick start in plain Java and Spring, profiles, API versions, errors, paging, ValueOnly, operations, async, attachments and streaming, transport, BaSyx milestone-15 opt-ins and deviations, the RFC 1123 host limitation) and `docs/clients/MIGRATION.md` (FQCN reuse, dependencies, renamed and deleted types, construction, properties, method mappings per client, behaviour changes, removed classes). The root `README.md` lists the modules and links both.
- **Publishing.** `aas.test` is deployed with the reactor but had no source and javadoc jars, which Maven Central requires; it got both. The CI workflows run `mvn verify` / `mvn deploy` on the root and name no module, so they needed no change; they build and deploy the BOM and run its consumer check.
- **Open questions.** (1) Port `ShellUtils`/`SubmodelUtils` descriptor helpers to the registry modules? (2) Delete the unused server-side `submodelregistry.exceptions.SubmodelDescriptorNotFoundException` from `aas.model`? (3) Spring Boot auto-configuration for the factories instead of component scanning? (4) Eclipse SLM manages aas4j 1.0.2 and must raise it to 2.0.2 when it migrates.
```

- [ ] **Step 7: Check that every replacement happened once**

Run: `grep -c "phase 7" docs/superpowers/specs/2026-12-03-aas-clients-redesign-design.md; grep -n "^### 3.14\|^\*\*Status:\*\*\|^7\. \*\*Cleanup (done" docs/superpowers/specs/2026-12-03-aas-clients-redesign-design.md`
Expected: the count is `6`; three lines: `**Status:** Implemented (phases 1 – 7, …`, `### 3.14 Migration, BOM and documentation (phase 7)`, `7. **Cleanup (done, see 3.14):** …`.

- [ ] **Step 8: Run the whole build**

Run: `mvn clean verify -Dgpg.skip=true 2>&1 | grep -E 'Tests run: [0-9]+, Fail[^-]*$|Passed:|Reactor Summary|SUCCESS|FAILURE|BUILD' | grep -v ' in ' | tail -40`
Expected: every module `SUCCESS` and `BUILD SUCCESS`. The reactor has 15 projects: the root, ten client modules, `aas.clients.bom`, `aas.model`, `aas.repositories` and `aas.test` (`aas.clients` is gone). Test totals per module (unit + integration tests): `aas.clients.core` 482, `aas.clients.aasx-file` 42, `aas.clients.concept-description-repository` 40, `aas.clients.discovery` 44, `aas.clients.shell-registry` 86, `aas.clients.submodel-registry` 53, `aas.clients.submodel-service` 82, `aas.clients.shell-service` 38, `aas.clients.submodel-repository` 43, `aas.clients.shell-repository` 34 (all unchanged), `aas.model` 1 (new), `aas.repositories` 12, `aas.test` 1 (skipped), `aas.clients.bom` invoker check 1 passed; old `aas.clients` (52) is gone. The BOM's invoker check prints `Passed: 1, Failed: 0, Errors: 0, Skipped: 0`. Needs Docker; takes several minutes.

- [ ] **Step 9: Check the publishing artifacts**

Maven Central needs a sources and a javadoc jar next to every jar, and a POM for the BOM. `verify` builds them (only the signature is skipped).

Run:

```bash
for m in aas.clients.* aas.model aas.repositories aas.test; do
  [ "$m" = aas.clients.bom ] && continue
  n=$(ls $m/target/$m-1.1.0-SNAPSHOT.jar $m/target/$m-1.1.0-SNAPSHOT-sources.jar $m/target/$m-1.1.0-SNAPSHOT-javadoc.jar 2>/dev/null | wc -l)
  echo "$m $n"
done
ls aas.clients.bom/target/it-repo/org/eclipse/slm/aas.clients.bom/1.1.0-SNAPSHOT/*.pom
```

Expected: every line ends in `3` (13 lines), and one `aas.clients.bom-1.1.0-SNAPSHOT.pom`.

- [ ] **Step 10: Check that nothing refers to the old module any more**

Run: `grep -rn "<module>aas.clients</module>\|<artifactId>aas.clients</artifactId>\|basyx\.[a-z]*-client\|org\.eclipse\.slm\.aas\.clients\.\(auth\|base\|utils\)\." --include=pom.xml --include=*.java --include=*.yml . | grep -vE '^(\./)?\.claude/'`
Expected: no output.

- [ ] **Step 11: Check that no attribution slipped into commits and nothing unrelated was committed**

Run: `git log main..HEAD --format=%B | grep -ci -E 'co-authored-by|generated with|claude'`
Expected: `0`

Run: `git status --short`
Expected: only `?? .claude/` and `?? docs/superpowers/plans/2026-09-17-aas-operation-invoke.md` (plus the spec, until the next step commits it).

- [ ] **Step 12: Commit**

```bash
git add docs/superpowers/specs/2026-12-03-aas-clients-redesign-design.md
git commit -m "docs: Record phase 7 migration, BOM and documentation decisions in clients design spec"
```
