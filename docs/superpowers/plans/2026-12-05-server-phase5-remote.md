# Server Redesign Phase 5: Remote Submodels and Registry Synchronization — Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

This plan has one file: the context, the decisions, Tasks 1 – 10 and the open questions. Every task names all files it touches; new files are shown complete, changed files as a `git` patch (apply with `git apply`, or make the same edits by hand: the patches are exact). Code blocks use four backticks, so that the Markdown of the spec patch can contain three.

**Goal:** Add the module `aas.server.remote` of the server design (§3.8): `RemoteSubmodelProvider` serves submodels that live on other servers through the SDK clients (found through the AAS and Submodel Registries, read with the caller's or fixed credentials, operations passed on), and `RegistrySynchronizer` registers an endpoint's shells and submodels as descriptors in the registries, with a Spring lifecycle (startup, retries, optional periodic synchronization and unregistration on shutdown). The external base URL behind a path-rewriting proxy (`X-Forwarded-Prefix`) is verified for the Spring adapter.

**Architecture:** A new module below `aas.server` that depends on `aas.server.core` and three client modules; nothing in `aas.server.core` changes. `RemoteSubmodelProvider` implements the provider SPIs of phases 2 – 4 (`SubmodelProvider`, `OperationProvider`, `AttachmentProvider`) on top of `SubmodelEndpoints.forDescriptor`, with a descriptor cache (`internal.TtlCache`) and an error mapping (`internal.RemoteErrors`). `RegistrySynchronizer` builds descriptors (`internal.Descriptors`) from an `AasEndpoint`'s providers and URLs and upserts them through `AasRegistryClient`/`SubmodelRegistryClient`, keeping the submodel descriptors other servers added. `spring.RegistrySynchronizationAutoConfiguration` runs the application's `RegistrySynchronizer` beans; `spring-boot-autoconfigure` is optional. The Spring adapter `aas.server.spring` gets only a test and a javadoc change.

**Tech Stack:** as in phases 2 – 4: Java 21, Maven, aas4j 2.0.2, SLF4J; the SDK clients (Feign 13, HttpClient 5); Spring Boot 4.2 (optional, auto-configuration); JUnit 5, AssertJ, Awaitility (from `spring-boot-starter-test`), WireMock 3.13 (`wiremock-standalone`), Testcontainers with BaSyx `2.0.0-milestone-15` (`aas.test`).

**Spec:** `docs/superpowers/specs/2026-12-04-aas-server-redesign-design.md` (§2 module structure, §3.1 providers and capabilities, §3.5 endpoint and URLs, §3.6 errors, §3.8 remote and registry, §4 testing, §5 phase 5). Background: `docs/superpowers/specs/2026-12-03-aas-clients-redesign-design.md` (registry clients, `SubmodelEndpoints`). Previous phase: `docs/superpowers/plans/2026-12-04-server-phase4-capabilities.md` and `…-part-b.md`.

---

## Context for the engineer

### Repository and conventions

- Repo root: `/home/operation/Development/aas-sdk`; root `pom.xml` (groupId `org.eclipse.slm`, version `1.1.0-SNAPSHOT`). The server modules are `aas.server/aas.server.core` (plain Java, no Spring), `aas.server/aas.server.spring` (adapter) and, new, `aas.server/aas.server.remote`. Java packages of the new module: `org.eclipse.slm.aas.server.remote` (public API: `RemoteSubmodelProvider`, `RegistrySynchronizer`, `SyncResult`, `RemoteAccessException`), `org.eclipse.slm.aas.server.remote.spring` (public: auto-configuration, lifecycle, properties) and `org.eclipse.slm.aas.server.remote.internal` (not API; its `package-info` says so).
- Work on the branch `feature/server-phase5` that contains this plan (create it from `main` if it does not exist: `git switch -c feature/server-phase5`). Stay on it.
- **Commit messages must not contain any AI or co-author attribution** (no `Co-Authored-By`, no `Claude-Session`, no "Generated with", no session links). This applies to every commit of this plan, whatever a tool suggests, and must be repeated to any subagent that commits.
- The working tree may contain untracked files that are not part of this work: `.claude/` and `docs/superpowers/plans/2026-09-17-aas-operation-invoke.md`. Never commit them, and do not touch `.claude/worktrees/`. Stage with explicit paths (the commit steps list them); never `git add -A` or `git add .`.
- **Maven.** Every run needs `-Dgpg.skip=true`. Use `verify`, never `install`. `~/.m2` may contain stale `org.eclipse.slm:*:1.1.0-SNAPSHOT` jars: never build a module with `-pl` unless `-am` is given as well. The task commands use `-pl … -am` and restrict the tests with `-Dtest=…` (upstream modules compile but run no tests; the reported `Tests run` total is that of the named module). Task 7 and the full build (Task 10, about 6 min) need Docker.
- Commit style: `feat(remote): …`, `test(remote): …`, `test(spring): …`, `docs(server): …`.
- Code style as in phases 2 – 4: 4 spaces, lines ≤ 120 characters, `var` where the type is obvious, javadoc on every public type. Public value types are final classes, not records (`SyncResult`); internal types may be records.

### Verified facts (checked 2026-12-05)

**Baseline** (`main` = `f19a11b`, `mvn -B -Dgpg.skip=true clean verify`): BUILD SUCCESS, Tests run 1430, skipped 1 (surefire reports). Every module except `aas.server.spring` (one new test, Task 8) and the new `aas.server.remote` is untouched by this plan.

**Dry run of this plan.** Every file of Tasks 1 – 9 was written exactly as shown here into a throwaway worktree of `f19a11b` (branch `dry/server-phase5`), one commit per task, and each task's command was run on that task's state with the expected result given in the task (the failing runs of the "see them fail" steps included). The final tree was built with `mvn -B -Dgpg.skip=true clean verify`: BUILD SUCCESS, 1463 tests, skipped 1, BOM consumer check passed (Task 10). The plan was then checked mechanically: applying every new-file block and patch of Tasks 1 – 9, in order, onto `f19a11b` gives a tree identical to the dry-run branch.

**SDK clients** (unchanged by this plan):

- `SubmodelEndpoints.forDescriptor(SubmodelDescriptor, AasClientConfig template)` returns an unrestricted `SubmodelServiceClient` bound to the first `SUBMODEL-*` endpoint of the descriptor (forms `{root}/submodel`, `{root}/submodels/{id}`, `{root}/aas/submodels/{id}`, `{root}/shells/{id}/submodels/{id}`); the API version comes from the interface (`SUBMODEL-3.1` → V3.1), else from the template, else the latest. It creates three Feign proxies over the shared HttpClient 5 pool: cheap enough per request. It throws `IllegalArgumentException` for an unusable `href`.
- `SubmodelServiceClient` validates idShort paths strictly (`[A-Za-z][A-Za-z0-9_-]*` segments with `[n]`) and throws `IllegalArgumentException` before sending otherwise; HTTP errors are `AasClientException` subclasses with `getStatus()` and `getMessages()` (`BadRequest` 400, `Unauthorized` 401, `Forbidden` 403, `NotFound` 404, `Conflict` 409, `NotImplemented` 501, `ServerError` 5xx, else the base class); transport errors are `feign.RetryableException`.
- `AasRegistryClient`: `streamAllSubmodelDescriptors(aasId)` (404 of the shell → `ShellDescriptorNotFoundException`, a `NotFoundException`), `findShellDescriptor`, `postShellDescriptor` (409 → `ConflictException`), `putShellDescriptor` (replaces the nested submodel descriptors too: "a descriptor without them removes them"), `deleteShellDescriptor`, `postSubmodelDescriptor(aasId, …)`. `SubmodelRegistryClient`: `findSubmodelDescriptor`, `upsertSubmodelDescriptor` (POST, PUT on 409), `deleteSubmodelDescriptor`. A client built without `detectProfile()`/`profile(…)` is unrestricted (`ProfileSelection.None`).
- The client factories (`AasRegistryClientFactory`, `SubmodelRegistryClientFactory`) are `@Component`s with the properties `aas.aas-registry.url` / `aas.submodel-registry.url`; applications build their registry clients there.

**AAS4J 2.0.2:** descriptors are model types (`DefaultAssetAdministrationShellDescriptor`, `DefaultSubmodelDescriptor`, `DefaultEndpoint` with `_interface(…)`, `DefaultProtocolInformation` with `href`, `endpointProtocol`, `endpointProtocolVersion(List)`); `AasJson.mapper()` reads them through the abstract type resolver.

**Spring Boot 4.2** (probed in the dry run): `server.forward-headers-strategy` is deprecated in favour of `server.request.header.forwarded.strategy`; the `ForwardedHeaderFilter` applies `X-Forwarded-Prefix` only if `server.request.header.forwarded.use-prefix=true` (default `false`, new property). With both, `RequestContext.externalBaseUrl()` is `https://gw.example.com/gateway/sm` for `X-Forwarded-Proto: https`, `X-Forwarded-Host: gw.example.com`, `X-Forwarded-Prefix: /gateway/sm` (Task 8). This is why phase 2 saw no prefix. `@ConditionalOnBooleanProperty` exists; `ImportCandidates.load(AutoConfiguration.class, …)` lists the auto-configurations of the class path.

**BaSyx `2.0.0-milestone-15`** (Task 7): the AAS Registry and the Submodel Registry accept descriptors with the interfaces `AAS-3.0`/`SUBMODEL-3.0`, `endpointProtocol` `HTTPS` and `endpointProtocolVersion` `["1.1"]`; a `PUT` of a shell descriptor replaces its nested submodel descriptors with those of the body; `POST …/submodel-descriptors` adds one to an existing shell descriptor; the aas-environment serves `…/submodel-elements/Nameplate.Serial` and `$value` of an uploaded submodel. Operations are not tested against BaSyx (it invokes only through a configured delegation); WireMock covers them.

### Decisions

1. **Module.** `aas.server/aas.server.remote` (artifact `aas.server.remote`, managed in `aas.bom`): `aas.server.core`, `aas.clients.submodel-service`, `aas.clients.shell-registry`, `aas.clients.submodel-registry`, `slf4j-api`; `spring-boot-autoconfigure` optional. The clients bring Feign, HttpClient 5 and `spring-context` (as for every client user); `aas.server.core` stays free of them.
2. **`RemoteSubmodelProvider` and the SPIs.** `implements OperationProvider, AttachmentProvider` (both extend `SubmodelProvider`); built with `RemoteSubmodelProvider.builder()`, which needs an AAS Registry or a Submodel Registry.
   - `handles(id)`: a predicate, default every id. The provider is registered **after** the local providers and serves what they do not claim (routing takes the first provider that handles an id).
   - `getSubmodel`: reads the whole submodel with `extent=withBlobValue`; the SDK applies `level`, `extent` and the representations. `getSubmodelElement`: reads the element directly (`…/submodel-elements/{path}`, `extent=withBlobValue`); an idShort path the client refuses is looked up in the whole submodel.
   - `listSubmodels`: not overridden. Remote submodels are not in `GET /submodels` and not in `/serialization` without ids (they belong to their own repository; a registry merged into a list cannot be paged consistently). They appear as submodel references of their shells. Element lists of a remote submodel are paged by the SDK (no cursor pass-through).
   - `invokeOperation`: synchronous `invokeOperation` on the remote server. `invoke-async` is the SDK's own async execution around it (phase 4), with the request's bearer token; the remote server's async API is not used.
   - `getAttachment`: the remote attachment of a File; `putAttachment`/`deleteAttachment` throw `NotImplementedException` (501).
   - No `WritableSubmodelProvider`: remote submodels are read-only here (501). The endpoint serves the operation and attachment routes because of the remote provider; `/description` announces SSP-001 only if another provider is writable (phase 4 "any provider" rule).
3. **Which submodels.** `submodelIdsOf(shellId)`: the ids of the shell's submodel descriptors in the AAS Registry (`streamAllSubmodelDescriptors`), only for shells a `shells` predicate accepts (default all), filtered by `handles`; a shell without descriptor has none. On access, the descriptor of a submodel comes from the Submodel Registry if set (cached, including "not found"), else from the descriptors last read from the AAS Registry ("learnt", at most 10 000; replaced when a shell's descriptors are reloaded). Without a Submodel Registry, `/submodels/{smId}` of a remote submodel therefore works only after a shell that references it was read by this instance; superpaths always work (the SDK reads the shell's references first). A descriptor is used only if it has an `href`, no `href` lies below `RequestContext.externalBaseUrl()` + `/` (`excludeSelf`, default on: the server never calls itself, and what the synchronizer registered for this application is not served twice), and the `exclude` predicate does not name it.
4. **Authentication.** `auth(AuthRequestInterceptor)` if set; else the caller's `RequestContext.bearerToken()` (`BearerTokenAuthRequestInterceptor`); else the `auth` of the optional `clientConfig(AasClientConfig)` template (which also sets timeouts, SSL validation and the API version for endpoints without interface); else none. The registries use the credentials their clients were built with. Descriptors are cached for all callers (they reveal ids and URLs; the remote server decides about access).
5. **Errors.** A remote 404 is "not found" (`Optional.empty()`, the SDK answers 404; for operations a `NotFoundException`). 400, 401, 403, 409 and 501 become the `AasServerException` of the same status with the remote message texts, not the URL (`The server of submodel 'X' answered 403: No access`). Other statuses (405, 413, 5xx) and transport errors become `RemoteAccessException` (500 with correlation id; the log names the URL). `AasServerException` has no 502/504, and adding them is not worth a core change. A failing AAS Registry does not fail the shell: `submodelIdsOf` returns the last known ids (or none) and logs a warning; a failing Submodel Registry falls back to the learnt descriptor, else 500. A descriptor without usable `href` is a 500.
6. **Caching.** Descriptors only, for `cacheTtl` (default 10 s; `Duration.ZERO` switches it off; at most 10 000 entries per cache, then the expired ones and if needed all are dropped), with a `clock` for tests. Submodels and elements are not cached: the remote server owns them, and a shared cache would serve values to callers the remote server would refuse.
7. **Descriptors** (`internal.Descriptors`). Shell: id, idShort, description, displayName, administration, asset kind, `globalAssetId`, asset type, `specificAssetIds`; endpoints `…/shells/{id}` (if the endpoint serves the AAS Repository) and `…/aas` (if the shell is the AAS Service shell for the path variables), interface `AAS-<major>.<minor>` of the endpoint's API version. Submodel: id, idShort, semanticId, supplementalSemanticIds, description, displayName, administration; endpoints `…/submodels/{id}` first (no superpath check, cheapest for clients) and the superpath (`…/shells/{aasId}/submodels/{id}`, or `…/aas/submodels/{id}` without AAS Repository), interface `SUBMODEL-<major>.<minor>`. `protocolInformation`: `href`, `endpointProtocol` = URL scheme upper case (`HTTP`, `HTTPS`), `endpointProtocolVersion` `["1.1"]`. URLs come from `AasEndpoint` (`shellUrl`, `aasServiceUrl`, `submodelUrl`, …) with the synchronizer's external base URL.
8. **Which submodels a shell descriptor gets.** The merged references (the shell's own `Submodel` references, then `submodelIdsOf` of every non-remote submodel provider, without duplicates) whose responsible provider (the first that handles the id) is not a `RemoteSubmodelProvider` and finds the submodel. References nobody handles and submodels that do not exist are left out.
9. **Upsert keeps foreign submodel descriptors.** `register` reads the shell's descriptor: absent → `POST` (on a 409 race, read again and continue as for an existing one); present → `PUT` with the endpoint's submodel descriptors plus every existing one that does not point below the endpoint's service URL (`serviceUrl(externalBaseUrl, pathVariables) + "/"`); ours that are no longer referenced are dropped. Not atomic (a descriptor added in between is lost until its owner registers again). `unregister` deletes the shell descriptor, foreign submodel descriptors included. With a Submodel Registry, the submodel descriptors are upserted there too; those registered before for the shell that are gone, and all of them on `unregister`, are deleted (404 ignored).
10. **Synchronizer API and triggers.** `register(shellId[, pathVariables])` → `false` if no provider has the shell (then what this instance registered for it is unregistered); `unregister(shellId[, pathVariables])`; `registerAll([pathVariables])` (every shell of `listShells` of all shell providers, all pages, plus the AAS Service shell); `synchronize()` (`registerAll()` if the base path has no variables, then every other shell registered before, again); `unregisterAll()`; `registeredShellIds()`. No automatic registration on SDK writes: the application calls `register`/`unregister` when its entities change. External base URL: `Builder.externalBaseUrl`, else the endpoint's; one is required (there is no request). Providers are called with a context without principal, with the endpoint's API version, the external base URL, the path variables and the token of an optional `bearerToken(Supplier<String>)`. Failures: `register`/`unregister` throw (registry failures as `RemoteAccessException`, provider failures as they are); `registerAll`/`synchronize`/`unregisterAll` log and count them in `SyncResult(succeeded, failed)`.
11. **Spring.** The application defines `RegistrySynchronizer` beans (one per endpoint it registers). `RegistrySynchronizationAutoConfiguration` (condition: such beans exist and `aas.server.registry.enabled` is not `false`) creates `RegistrySynchronizationLifecycle`, a `SmartLifecycle` in the default phase (starts after the web server, stops before it): `synchronize()` of all synchronizers on a daemon thread `aas-registry-sync` at startup; if anything failed, again after `retry-delay` (default 30 s), doubled up to `max-retry-delay` (10 min), until one run is complete; then every `sync-interval` if set (default none); on stop the thread ends and, with `unregister-on-shutdown` (default `false`), `unregisterAll()`. Properties `aas.server.registry.{enabled,retry-delay,max-retry-delay,sync-interval,unregister-on-shutdown}`.
12. **External base URL of requests.** The SDK reads no forwarded header itself (trusting them is the application's choice). Behind a proxy: `server.request.header.forwarded.strategy=framework` and, for `X-Forwarded-Prefix`, `server.request.header.forwarded.use-prefix=true`; or `AasEndpoint.Builder.externalBaseUrl`. The registry descriptors use the synchronizer's external base URL; `RemoteSubmodelProvider`'s self-exclusion uses the request's, so both must agree (they do when the proxy headers or the configured URL are right).

---

## File structure

```
pom.xml                                                  (unchanged; wiremock.version is managed there)
aas.server/pom.xml                                       (+ module aas.server.remote: Task 1)
aas.bom/pom.xml, src/it/spring-cloud-consumer/{pom.xml,verify.groovy}   (+ aas.server.remote: Task 1)
aas.server/aas.server.remote/
├── pom.xml                                                                                        (Task 1)
├── src/main/java/org/eclipse/slm/aas/server/remote/
│   ├── RemoteAccessException (Task 2), RemoteSubmodelProvider (Tasks 3, 4),
│   │   RegistrySynchronizer, SyncResult (Task 5)
│   ├── internal/  package-info, TtlCache (Task 1), RemoteErrors (Task 2), Descriptors (Task 5)
│   └── spring/    RegistrySynchronizationAutoConfiguration, RegistrySynchronizationLifecycle,
│                  RegistrySynchronizationProperties (Task 6)
├── src/main/resources/META-INF/spring/org.springframework.boot.autoconfigure.AutoConfiguration.imports (Task 6)
└── src/test/java/org/eclipse/slm/aas/server/remote/
    ├── MutableClock (Task 1), RemoteFixtures (Task 3), LocalProviders (Task 5), TestEndpoints (Task 6)
    ├── internal/  TtlCacheTest (Task 1), RemoteErrorsTest (Task 2)
    ├── RemoteSubmodelProviderTest (Task 3), RemoteEndpointTest (Task 4), RegistrySynchronizerTest (Task 5),
    │   BasyxRegistryIntegrationTest (Task 7)
    └── spring/    RegistrySynchronizationAutoConfigurationTest (Task 6)
aas.server/aas.server.spring/
├── src/main/…/SpringAasRequests (javadoc of baseUrl)                                              (Task 8)
└── src/test/…/ForwardedHeadersHttpTest                                                            (Task 8)
docs/superpowers/specs/2026-12-04-aas-server-redesign-design.md                                   (Task 9)
```

Test counts after each task (the task command's `Tests run` total for the module it runs, and the whole reactor):

| After task | New tests | Command total | Reactor total (skipped 1) |
|---|---|---|---|
| 1 | `TtlCacheTest` 3 | 3 (`aas.server.remote`) | 1433 |
| 2 | `RemoteErrorsTest` 12 (2 parameterized) | 15 | 1445 |
| 3 | `RemoteSubmodelProviderTest` 4 | 19 | 1449 |
| 4 | `RemoteEndpointTest` 3 | 22 | 1452 |
| 5 | `RegistrySynchronizerTest` 5 | 27 | 1457 |
| 6 | `RegistrySynchronizationAutoConfigurationTest` 3 | 30 | 1460 |
| 7 | `BasyxRegistryIntegrationTest` 2 | 32 | 1462 |
| 8 | `ForwardedHeadersHttpTest` 1 | 1 (that test only) | 1463 |
| 9 | – (docs) | – | 1463 |

## Tasks

### Task 1: Module `aas.server.remote`, BOM and the descriptor cache

Adds the module (parent `aas.server.parent`; dependencies `aas.server.core`, the clients `submodel-service`, `shell-registry`, `submodel-registry`; optional `spring-boot-autoconfigure`; test: WireMock, `aas.test`, Testcontainers), registers it in the aggregator, manages it in `aas.bom` and adds it to the BOM consumer check (16 SDK artifacts). The internal `TtlCache` holds the registry descriptors of Tasks 3 and 4: fresh for a fixed time, the last value kept for the fallback when a registry fails, bounded in size. `MutableClock` is the test clock of the module.

**Files:**
- Modify: `aas.bom/pom.xml`
- Modify: `aas.bom/src/it/spring-cloud-consumer/pom.xml`
- Modify: `aas.bom/src/it/spring-cloud-consumer/verify.groovy`
- Create: `aas.server/aas.server.remote/pom.xml`
- Create: `aas.server/aas.server.remote/src/main/java/org/eclipse/slm/aas/server/remote/internal/TtlCache.java`
- Create: `aas.server/aas.server.remote/src/main/java/org/eclipse/slm/aas/server/remote/internal/package-info.java`
- Modify: `aas.server/pom.xml`
- Create (test): `aas.server/aas.server.remote/src/test/java/org/eclipse/slm/aas/server/remote/MutableClock.java`
- Create (test): `aas.server/aas.server.remote/src/test/java/org/eclipse/slm/aas/server/remote/internal/TtlCacheTest.java`

- [ ] **Step 1: Set up the module**

Apply the patches with `git apply` (or make the same edits by hand: they are exact) and create the new files exactly as shown.

`aas.bom/pom.xml` (patch):

````diff
diff --git a/aas.bom/pom.xml b/aas.bom/pom.xml
index fe1ec26..768fb1c 100644
--- a/aas.bom/pom.xml
+++ b/aas.bom/pom.xml
@@ -15,7 +15,7 @@
     <packaging>pom</packaging>
 
     <name>Eclipse SLM AAS SDK - BOM</name>
-    <description>Bill of materials for the AAS SDK modules (core, clients, model, repositories), including the Feign, HttpClient 5 and AAS4J versions they need.</description>
+    <description>Bill of materials for the AAS SDK modules (core, clients, server, model, repositories), including the Feign, HttpClient 5 and AAS4J versions they need.</description>
     <url>https://github.com/eclipse-slm/aas-sdk</url>
 
     <licenses>
@@ -139,6 +139,11 @@
                 <artifactId>aas.server.spring</artifactId>
                 <version>${project.version}</version>
             </dependency>
+            <dependency>
+                <groupId>org.eclipse.slm</groupId>
+                <artifactId>aas.server.remote</artifactId>
+                <version>${project.version}</version>
+            </dependency>
             <!-- Feign: spring-cloud-dependencies manages an older Feign (feign-bom) -->
             <dependency>
                 <groupId>io.github.openfeign</groupId>
````

`aas.bom/src/it/spring-cloud-consumer/pom.xml` (patch):

````diff
diff --git a/aas.bom/src/it/spring-cloud-consumer/pom.xml b/aas.bom/src/it/spring-cloud-consumer/pom.xml
index 3e0bff5..d1bcc41 100644
--- a/aas.bom/src/it/spring-cloud-consumer/pom.xml
+++ b/aas.bom/src/it/spring-cloud-consumer/pom.xml
@@ -98,6 +98,10 @@
             <groupId>org.eclipse.slm</groupId>
             <artifactId>aas.server.spring</artifactId>
         </dependency>
+        <dependency>
+            <groupId>org.eclipse.slm</groupId>
+            <artifactId>aas.server.remote</artifactId>
+        </dependency>
         <dependency>
             <groupId>io.github.openfeign</groupId>
             <artifactId>feign-core</artifactId>
````

`aas.bom/src/it/spring-cloud-consumer/verify.groovy` (patch):

````diff
diff --git a/aas.bom/src/it/spring-cloud-consumer/verify.groovy b/aas.bom/src/it/spring-cloud-consumer/verify.groovy
index 0aca9e8..3284723 100644
--- a/aas.bom/src/it/spring-cloud-consumer/verify.groovy
+++ b/aas.bom/src/it/spring-cloud-consumer/verify.groovy
@@ -8,11 +8,12 @@ def expect = { artifact, expected ->
     assert versions[artifact] == expected : "${artifact}: expected ${expected}, got ${versions[artifact]}"
 }
 // All SDK artifacts the BOM manages: aas.core, the ten aas.clients.* modules, aas.model, aas.repositories and the
-// two aas.server.* modules
-def sdkArtifacts = ['aas.core', 'aas.model', 'aas.repositories', 'aas.server.core', 'aas.server.spring'] + [
+// three aas.server.* modules
+def sdkArtifacts = ['aas.core', 'aas.model', 'aas.repositories', 'aas.server.core', 'aas.server.spring',
+        'aas.server.remote'] + [
         'core', 'submodel-registry', 'shell-registry', 'discovery', 'submodel-service', 'shell-service',
         'submodel-repository', 'shell-repository', 'aasx-file', 'concept-description-repository'].collect { 'aas.clients.' + it }
-assert sdkArtifacts.size() == 15
+assert sdkArtifacts.size() == 16
 sdkArtifacts.each { expect(it, bomVersion) }
 ['feign-core', 'feign-jackson', 'feign-slf4j', 'feign-hc5', 'feign-form'].each { expect(it, feignVersion) }
 expect('aas4j-dataformat-json', aas4jVersion)
````

`aas.server/aas.server.remote/pom.xml` (new, complete content):

````xml
<?xml version="1.0" encoding="UTF-8"?>
<project xmlns="http://maven.apache.org/POM/4.0.0"
         xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance"
         xsi:schemaLocation="http://maven.apache.org/POM/4.0.0 http://maven.apache.org/xsd/maven-4.0.0.xsd">
    <modelVersion>4.0.0</modelVersion>

    <parent>
        <groupId>org.eclipse.slm</groupId>
        <artifactId>aas.server.parent</artifactId>
        <version>1.1.0-SNAPSHOT</version>
        <relativePath>../pom.xml</relativePath>
    </parent>

    <artifactId>aas.server.remote</artifactId>
    <packaging>jar</packaging>

    <name>Eclipse SLM AAS SDK Server - Remote</name>
    <description>Remote submodels and registry synchronization for the AAS server: RemoteSubmodelProvider serves
        submodels of other servers through the SDK clients, RegistrySynchronizer registers an endpoint's shells and
        submodels as descriptors in AAS and Submodel registries.</description>

    <dependencies>
        <dependency>
            <groupId>org.eclipse.slm</groupId>
            <artifactId>aas.server.core</artifactId>
            <version>${project.version}</version>
        </dependency>
        <dependency>
            <groupId>org.eclipse.slm</groupId>
            <artifactId>aas.clients.submodel-service</artifactId>
            <version>${project.version}</version>
        </dependency>
        <dependency>
            <groupId>org.eclipse.slm</groupId>
            <artifactId>aas.clients.shell-registry</artifactId>
            <version>${project.version}</version>
        </dependency>
        <dependency>
            <groupId>org.eclipse.slm</groupId>
            <artifactId>aas.clients.submodel-registry</artifactId>
            <version>${project.version}</version>
        </dependency>
        <dependency>
            <groupId>org.slf4j</groupId>
            <artifactId>slf4j-api</artifactId>
        </dependency>
        <!-- Only for the auto-configuration of the registry synchronization; guarded by @ConditionalOnClass -->
        <dependency>
            <groupId>org.springframework.boot</groupId>
            <artifactId>spring-boot-autoconfigure</artifactId>
            <optional>true</optional>
        </dependency>

        <!-- Testing -->
        <dependency>
            <groupId>org.wiremock</groupId>
            <artifactId>wiremock-standalone</artifactId>
            <version>${wiremock.version}</version>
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
````

`aas.server/pom.xml` (patch):

````diff
diff --git a/aas.server/pom.xml b/aas.server/pom.xml
index cc1209c..ef3d4c6 100644
--- a/aas.server/pom.xml
+++ b/aas.server/pom.xml
@@ -32,6 +32,7 @@
     <modules>
         <module>aas.server.core</module>
         <module>aas.server.spring</module>
+        <module>aas.server.remote</module>
     </modules>
 
     <!--
````

- [ ] **Step 2: Write the failing tests**

Apply the patches with `git apply` (or make the same edits by hand: they are exact) and create the new files exactly as shown.

`aas.server/aas.server.remote/src/test/java/org/eclipse/slm/aas/server/remote/MutableClock.java` (new, complete content):

````java
package org.eclipse.slm.aas.server.remote;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;

/** A clock that tests move forward; starts at 2026-12-05T10:00:00Z. */
public final class MutableClock extends Clock {

    private volatile Instant now = Instant.parse("2026-12-05T10:00:00Z");

    public void advance(Duration duration) {
        now = now.plus(duration);
    }

    @Override
    public ZoneId getZone() {
        return ZoneOffset.UTC;
    }

    @Override
    public Clock withZone(ZoneId zone) {
        return this;
    }

    @Override
    public Instant instant() {
        return now;
    }
}
````

`aas.server/aas.server.remote/src/test/java/org/eclipse/slm/aas/server/remote/internal/TtlCacheTest.java` (new, complete content):

````java
package org.eclipse.slm.aas.server.remote.internal;

import org.eclipse.slm.aas.server.remote.MutableClock;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class TtlCacheTest {

    private final MutableClock clock = new MutableClock();
    private final AtomicInteger loads = new AtomicInteger();

    private String load() {
        return "v" + loads.incrementAndGet();
    }

    @Test
    void servesFreshEntriesAndReloadsExpiredOnes() {
        var cache = new TtlCache<String, String>(Duration.ofSeconds(10), clock, 100);
        assertThat(cache.get("a", this::load)).isEqualTo("v1");
        clock.advance(Duration.ofSeconds(9));
        assertThat(cache.get("a", this::load)).isEqualTo("v1");
        clock.advance(Duration.ofSeconds(1));
        assertThat(cache.get("a", this::load)).isEqualTo("v2");
        cache.invalidate("a");
        assertThat(cache.get("a", this::load)).isEqualTo("v3");
    }

    @Test
    void keepsTheStaleValueWhenLoadingFails() {
        var cache = new TtlCache<String, String>(Duration.ofSeconds(10), clock, 100);
        cache.get("a", this::load);
        clock.advance(Duration.ofMinutes(1));
        assertThatThrownBy(() -> cache.get("a", () -> {
            throw new IllegalStateException("registry down");
        })).hasMessage("registry down");
        assertThat(cache.stale("a")).contains("v1");
        assertThat(cache.stale("b")).isEmpty();
    }

    @Test
    void zeroTtlDisablesCachingAndTheSizeIsBounded() {
        var none = new TtlCache<String, String>(Duration.ZERO, clock, 100);
        none.get("a", this::load);
        assertThat(none.get("a", this::load)).isEqualTo("v2");
        assertThat(none.size()).isZero();

        var bounded = new TtlCache<Integer, String>(Duration.ofSeconds(10), clock, 2);
        bounded.put(1, "one");
        clock.advance(Duration.ofSeconds(11));
        bounded.put(2, "two");
        bounded.put(3, "three");
        assertThat(bounded.size()).isEqualTo(2);
        assertThat(bounded.stale(1)).isEmpty();
        bounded.put(4, "four");
        assertThat(bounded.size()).isZero();
    }
}
````

- [ ] **Step 3: Run the tests to see them fail**

```bash
mvn -B verify -Dgpg.skip=true -pl aas.server/aas.server.remote -am \
    -Dtest='org.eclipse.slm.aas.server.remote.**' -Dsurefire.failIfNoSpecifiedTests=false \
    2>&1 | grep -E 'Tests run: [0-9]+, Failures: [0-9]+, Errors: [0-9]+, Skipped: [0-9]+$|BUILD|ERROR.*\.java'
```

Expected: `BUILD FAILURE`, a compilation error in `TtlCacheTest` (`cannot find symbol … class TtlCache`).

- [ ] **Step 4: Implement**

Apply the patches with `git apply` (or make the same edits by hand: they are exact) and create the new files exactly as shown.

`aas.server/aas.server.remote/src/main/java/org/eclipse/slm/aas/server/remote/internal/TtlCache.java` (new, complete content):

````java
package org.eclipse.slm.aas.server.remote.internal;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

/**
 * A small thread-safe cache whose entries are fresh for a fixed time. Expired entries stay until they are replaced or
 * evicted, so that a caller can fall back to the last known value when loading fails ({@link #stale}). With more
 * than {@code maxEntries} entries the expired ones are removed, and if that is not enough, all of them.
 *
 * <p>Internal: not API.
 */
public final class TtlCache<K, V> {

    private record Entry<V>(V value, Instant expiresAt) {
    }

    private final Duration ttl;
    private final Clock clock;
    private final int maxEntries;
    private final ConcurrentHashMap<K, Entry<V>> entries = new ConcurrentHashMap<>();

    /**
     * @param ttl        how long an entry is fresh; {@link Duration#ZERO} disables caching (every get loads)
     * @param clock      the time source
     * @param maxEntries the size above which entries are evicted
     */
    public TtlCache(Duration ttl, Clock clock, int maxEntries) {
        this.ttl = Objects.requireNonNull(ttl, "ttl");
        this.clock = Objects.requireNonNull(clock, "clock");
        if (ttl.isNegative()) {
            throw new IllegalArgumentException("ttl must not be negative: " + ttl);
        }
        if (maxEntries < 1) {
            throw new IllegalArgumentException("maxEntries must be positive: " + maxEntries);
        }
        this.maxEntries = maxEntries;
    }

    /**
     * The fresh value of {@code key}, or the value {@code loader} returns now (which is then cached). An exception
     * of the loader is passed on and leaves the cache unchanged.
     */
    public V get(K key, Supplier<V> loader) {
        var entry = entries.get(key);
        if (entry != null && clock.instant().isBefore(entry.expiresAt())) {
            return entry.value();
        }
        var value = loader.get();
        put(key, value);
        return value;
    }

    /** Caches {@code value} for {@code key} as fresh. */
    public void put(K key, V value) {
        if (ttl.isZero()) {
            return;
        }
        entries.put(key, new Entry<>(Objects.requireNonNull(value, "value"), clock.instant().plus(ttl)));
        if (entries.size() > maxEntries) {
            var now = clock.instant();
            entries.values().removeIf(e -> !now.isBefore(e.expiresAt()));
            if (entries.size() > maxEntries) {
                entries.clear();
            }
        }
    }

    /** The last cached value of {@code key}, fresh or expired. */
    public Optional<V> stale(K key) {
        return Optional.ofNullable(entries.get(key)).map(Entry::value);
    }

    /** Removes {@code key}. */
    public void invalidate(K key) {
        entries.remove(key);
    }

    /** The number of entries, fresh or expired. */
    public int size() {
        return entries.size();
    }
}
````

`aas.server/aas.server.remote/src/main/java/org/eclipse/slm/aas/server/remote/internal/package-info.java` (new, complete content):

````java
/**
 * Internal helpers of {@code aas.server.remote}. Not API: every type here may change without notice.
 */
package org.eclipse.slm.aas.server.remote.internal;
````

- [ ] **Step 5: Run the tests**

```bash
mvn -B verify -Dgpg.skip=true -pl aas.server/aas.server.remote -am \
    -Dtest='org.eclipse.slm.aas.server.remote.**' -Dsurefire.failIfNoSpecifiedTests=false \
    2>&1 | grep -E 'Tests run: [0-9]+, Failures: [0-9]+, Errors: [0-9]+, Skipped: [0-9]+$|BUILD|ERROR.*\.java'
```

Expected: `Tests run: 3, Failures: 0, Errors: 0, Skipped: 0`, then `BUILD SUCCESS`. (The BOM consumer check runs in Task 10's full build.)

- [ ] **Step 6: Commit**

Line-length check first (prints nothing):

```bash
git add -N aas.server && git diff HEAD -U0 -- '*.java' | grep '^+' | awk 'length > 121'
```

```bash
git add aas.bom/pom.xml \
        aas.bom/src/it/spring-cloud-consumer/pom.xml \
        aas.bom/src/it/spring-cloud-consumer/verify.groovy \
        aas.server/aas.server.remote/pom.xml \
        aas.server/aas.server.remote/src/main/java/org/eclipse/slm/aas/server/remote/internal/TtlCache.java \
        aas.server/aas.server.remote/src/main/java/org/eclipse/slm/aas/server/remote/internal/package-info.java \
        aas.server/aas.server.remote/src/test/java/org/eclipse/slm/aas/server/remote/MutableClock.java \
        aas.server/aas.server.remote/src/test/java/org/eclipse/slm/aas/server/remote/internal/TtlCacheTest.java \
        aas.server/pom.xml
git commit -m "feat(remote): Add the aas.server.remote module with a TTL cache and manage it in the BOM"
```

### Task 2: Error mapping of remote failures

`RemoteErrors.map` turns a client failure into what the server answers (Decision 5): remote 400, 401, 403, 404, 409, 501 into the `AasServerException` of the same status with the remote message texts and without the remote URL; other statuses and transport errors into the new public `RemoteAccessException` (a 500 with correlation id, whose logged message names the URL). `isNotFound` tells the providers' "empty" case apart.

**Files:**
- Create: `aas.server/aas.server.remote/src/main/java/org/eclipse/slm/aas/server/remote/RemoteAccessException.java`
- Create: `aas.server/aas.server.remote/src/main/java/org/eclipse/slm/aas/server/remote/internal/RemoteErrors.java`
- Create (test): `aas.server/aas.server.remote/src/test/java/org/eclipse/slm/aas/server/remote/internal/RemoteErrorsTest.java`

- [ ] **Step 1: Write the failing tests**

Apply the patches with `git apply` (or make the same edits by hand: they are exact) and create the new files exactly as shown.

`aas.server/aas.server.remote/src/test/java/org/eclipse/slm/aas/server/remote/internal/RemoteErrorsTest.java` (new, complete content):

````java
package org.eclipse.slm.aas.server.remote.internal;

import org.eclipse.slm.aas.clients.core.error.AasClientException;
import org.eclipse.slm.aas.core.error.Message;
import org.eclipse.slm.aas.server.core.error.AasServerException;
import org.eclipse.slm.aas.server.remote.RemoteAccessException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class RemoteErrorsTest {

    private static AasClientException remote(int status) {
        var message = new Message(null, null, null, "Denied by policy", null);
        return new AasClientException(status, "GET", "http://remote.internal/submodels/eA", List.of(message), "");
    }

    @ParameterizedTest
    @ValueSource(ints = {400, 401, 403, 404, 409, 501})
    void passesOnTheStatusesTheServerKnowsWithoutTheRemoteUrl(int status) {
        var mapped = RemoteErrors.map("submodel 'urn:x'", remote(status));
        assertThat(mapped).isInstanceOf(AasServerException.class);
        assertThat(((AasServerException) mapped).status()).isEqualTo(status);
        assertThat(mapped.getMessage()).isEqualTo("The server of submodel 'urn:x' answered " + status
                + ": Denied by policy").doesNotContain("remote.internal");
    }

    @ParameterizedTest
    @ValueSource(ints = {405, 413, 500, 502, 503})
    void turnsOtherStatusesIntoRemoteAccessFailures(int status) {
        var mapped = RemoteErrors.map("submodel 'urn:x'", remote(status));
        assertThat(mapped).isInstanceOf(RemoteAccessException.class).hasMessageContaining("remote.internal")
                .cause().isInstanceOf(AasClientException.class);
    }

    @Test
    void turnsTransportErrorsIntoRemoteAccessFailures() {
        var mapped = RemoteErrors.map("the AAS registry", new IllegalStateException("Connection refused"));
        assertThat(mapped).isInstanceOf(RemoteAccessException.class)
                .hasMessage("Access to the AAS registry failed: java.lang.IllegalStateException: Connection refused");
        assertThat(RemoteErrors.isNotFound(remote(404))).isTrue();
        assertThat(RemoteErrors.isNotFound(remote(403))).isFalse();
        assertThat(RemoteErrors.isNotFound(new IllegalStateException())).isFalse();
    }
}
````

- [ ] **Step 2: Run the tests to see them fail**

```bash
mvn -B verify -Dgpg.skip=true -pl aas.server/aas.server.remote -am \
    -Dtest='org.eclipse.slm.aas.server.remote.**' -Dsurefire.failIfNoSpecifiedTests=false \
    2>&1 | grep -E 'Tests run: [0-9]+, Failures: [0-9]+, Errors: [0-9]+, Skipped: [0-9]+$|BUILD|ERROR.*\.java'
```

Expected: `BUILD FAILURE`, compilation errors in `RemoteErrorsTest` (`RemoteErrors`, `RemoteAccessException`).

- [ ] **Step 3: Implement**

Apply the patches with `git apply` (or make the same edits by hand: they are exact) and create the new files exactly as shown.

`aas.server/aas.server.remote/src/main/java/org/eclipse/slm/aas/server/remote/RemoteAccessException.java` (new, complete content):

````java
package org.eclipse.slm.aas.server.remote;

/**
 * A remote submodel server or a registry could not be used: it was unreachable, timed out or answered with a status
 * that the SDK does not pass on to its own caller (5xx, 405, 413, ...). The SDK answers it like any unexpected
 * exception: 500 with a correlation id, and the message (which names the remote URL) is logged, not sent.
 */
public class RemoteAccessException extends RuntimeException {

    public RemoteAccessException(String message, Throwable cause) {
        super(message, cause);
    }
}
````

`aas.server/aas.server.remote/src/main/java/org/eclipse/slm/aas/server/remote/internal/RemoteErrors.java` (new, complete content):

````java
package org.eclipse.slm.aas.server.remote.internal;

import org.eclipse.slm.aas.clients.core.error.AasClientException;
import org.eclipse.slm.aas.core.error.Message;
import org.eclipse.slm.aas.server.core.error.BadRequestException;
import org.eclipse.slm.aas.server.core.error.ConflictException;
import org.eclipse.slm.aas.server.core.error.ForbiddenException;
import org.eclipse.slm.aas.server.core.error.NotFoundException;
import org.eclipse.slm.aas.server.core.error.NotImplementedException;
import org.eclipse.slm.aas.server.core.error.UnauthorizedException;
import org.eclipse.slm.aas.server.remote.RemoteAccessException;

import java.util.Objects;
import java.util.stream.Collectors;

/**
 * Maps failures of the SDK clients to the exceptions the server answers with. A remote 400, 401, 403, 404, 409 and
 * 501 become the server exception of the same status, with the remote message texts but without the remote URL;
 * anything else (other statuses, transport errors such as {@code feign.RetryableException}) becomes a
 * {@link RemoteAccessException} (500, logged with the URL).
 *
 * <p>Internal: not API.
 */
public final class RemoteErrors {

    private RemoteErrors() {
    }

    /**
     * @param what    what was accessed, for the messages, e.g. {@code submodel 'urn:x'}
     * @param failure the exception of the client
     * @return the exception to throw
     */
    public static RuntimeException map(String what, RuntimeException failure) {
        Objects.requireNonNull(failure, "failure");
        if (!(failure instanceof AasClientException remote)) {
            return new RemoteAccessException("Access to " + what + " failed: " + failure, failure);
        }
        var message = "The server of " + what + " answered " + remote.getStatus() + texts(remote);
        return switch (remote.getStatus()) {
            case 400 -> new BadRequestException(message, remote);
            case 401 -> new UnauthorizedException(message, remote);
            case 403 -> new ForbiddenException(message, remote);
            case 404 -> new NotFoundException(message, remote);
            case 409 -> new ConflictException(message, remote);
            case 501 -> new NotImplementedException(message, remote);
            default -> new RemoteAccessException("Access to " + what + " failed: " + remote.getMessage(), remote);
        };
    }

    /** Whether {@code failure} is a 404 of the remote server. */
    public static boolean isNotFound(RuntimeException failure) {
        return failure instanceof AasClientException remote && remote.getStatus() == 404;
    }

    private static String texts(AasClientException remote) {
        var texts = remote.getMessages().stream().map(Message::text).filter(Objects::nonNull)
                .collect(Collectors.joining("; "));
        return texts.isEmpty() ? "" : ": " + texts;
    }
}
````

- [ ] **Step 4: Run the tests**

```bash
mvn -B verify -Dgpg.skip=true -pl aas.server/aas.server.remote -am \
    -Dtest='org.eclipse.slm.aas.server.remote.**' -Dsurefire.failIfNoSpecifiedTests=false \
    2>&1 | grep -E 'Tests run: [0-9]+, Failures: [0-9]+, Errors: [0-9]+, Skipped: [0-9]+$|BUILD|ERROR.*\.java'
```

Expected: `Tests run: 15, Failures: 0, Errors: 0, Skipped: 0`, then `BUILD SUCCESS`.

- [ ] **Step 5: Commit**

Line-length check first (prints nothing):

```bash
git add -N aas.server && git diff HEAD -U0 -- '*.java' | grep '^+' | awk 'length > 121'
```

```bash
git add aas.server/aas.server.remote/src/main/java/org/eclipse/slm/aas/server/remote/RemoteAccessException.java \
        aas.server/aas.server.remote/src/main/java/org/eclipse/slm/aas/server/remote/internal/RemoteErrors.java \
        aas.server/aas.server.remote/src/test/java/org/eclipse/slm/aas/server/remote/internal/RemoteErrorsTest.java
git commit -m "feat(remote): Map remote client failures to server exceptions"
```

### Task 3: `RemoteSubmodelProvider`: reads

The provider of Decisions 1 – 4 and 6 as a plain `SubmodelProvider` (operations and attachments follow in Task 4): `submodelIdsOf` from the AAS Registry (cached, own descriptors and excluded ones left out, last known ids when the registry fails), the descriptor of a submodel from the Submodel Registry or as learnt from the AAS Registry, `getSubmodel` (`extent=withBlobValue`) and `getSubmodelElement` (direct; fallback to the whole submodel for idShort paths the client refuses) through `SubmodelEndpoints.forDescriptor` with the caller's bearer token or fixed credentials. The test runs against WireMock: AAS Registry below `/registry`, Submodel Registry below `/sm-registry`, remote server below `/remote`. `RemoteFixtures` builds the submodel (`Nameplate.Serial`, operation `Echo`), descriptors and their JSON.

**Files:**
- Create: `aas.server/aas.server.remote/src/main/java/org/eclipse/slm/aas/server/remote/RemoteSubmodelProvider.java`
- Create (test): `aas.server/aas.server.remote/src/test/java/org/eclipse/slm/aas/server/remote/RemoteFixtures.java`
- Create (test): `aas.server/aas.server.remote/src/test/java/org/eclipse/slm/aas/server/remote/RemoteSubmodelProviderTest.java`

- [ ] **Step 1: Write the failing tests**

Apply the patches with `git apply` (or make the same edits by hand: they are exact) and create the new files exactly as shown.

`aas.server/aas.server.remote/src/test/java/org/eclipse/slm/aas/server/remote/RemoteFixtures.java` (new, complete content):

````java
package org.eclipse.slm.aas.server.remote;

import com.fasterxml.jackson.core.JsonProcessingException;
import org.eclipse.digitaltwin.aas4j.v3.model.DataTypeDefXsd;
import org.eclipse.digitaltwin.aas4j.v3.model.KeyTypes;
import org.eclipse.digitaltwin.aas4j.v3.model.ReferenceTypes;
import org.eclipse.digitaltwin.aas4j.v3.model.Submodel;
import org.eclipse.digitaltwin.aas4j.v3.model.SubmodelDescriptor;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultEndpoint;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultKey;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultOperation;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultOperationVariable;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultProperty;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultProtocolInformation;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultReference;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultSubmodel;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultSubmodelDescriptor;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultSubmodelElementCollection;
import org.eclipse.slm.aas.core.json.AasJson;

import java.util.List;

/** Submodels, descriptors and their JSON for the tests of this module. */
public final class RemoteFixtures {

    private RemoteFixtures() {
    }

    /** A submodel with {@code Nameplate.Serial} and an operation {@code Echo} (input and output {@code text}). */
    public static Submodel submodel(String id) {
        return new DefaultSubmodel.Builder().id(id).idShort("Remote")
                .semanticId(new DefaultReference.Builder().type(ReferenceTypes.EXTERNAL_REFERENCE)
                        .keys(List.of(new DefaultKey.Builder().type(KeyTypes.GLOBAL_REFERENCE)
                                .value("urn:test:semantic:remote").build())).build())
                .submodelElements(List.of(
                        new DefaultSubmodelElementCollection.Builder().idShort("Nameplate")
                                .value(List.of(property("Serial", "SN-1"))).build(),
                        new DefaultOperation.Builder().idShort("Echo")
                                .inputVariables(List.of(new DefaultOperationVariable.Builder()
                                        .value(property("text", null)).build()))
                                .outputVariables(List.of(new DefaultOperationVariable.Builder()
                                        .value(property("text", null)).build()))
                                .build()))
                .build();
    }

    public static DefaultProperty property(String idShort, String value) {
        return new DefaultProperty.Builder().idShort(idShort).valueType(DataTypeDefXsd.STRING).value(value).build();
    }

    /** A submodel descriptor with one {@code SUBMODEL-3.0} endpoint. */
    public static SubmodelDescriptor descriptor(String id, String href) {
        return new DefaultSubmodelDescriptor.Builder().id(id).idShort("Remote")
                .endpoints(List.of(new DefaultEndpoint.Builder()._interface("SUBMODEL-3.0")
                        .protocolInformation(new DefaultProtocolInformation.Builder().href(href)
                                .endpointProtocol("HTTP").build())
                        .build()))
                .build();
    }

    /** The JSON of an AAS model object or descriptor, written with the SDK's AAS4J mapper. */
    public static String json(Object value) {
        try {
            return AasJson.mapper().writeValueAsString(value);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }

    /** A page envelope without cursor. */
    public static String page(Object... results) {
        var entries = new StringBuilder();
        for (var result : results) {
            entries.append(entries.isEmpty() ? "" : ",").append(json(result));
        }
        return "{\"paging_metadata\":{},\"result\":[" + entries + "]}";
    }
}
````

`aas.server/aas.server.remote/src/test/java/org/eclipse/slm/aas/server/remote/RemoteSubmodelProviderTest.java` (new, complete content):

````java
package org.eclipse.slm.aas.server.remote;

import com.github.tomakehurst.wiremock.WireMockServer;
import org.eclipse.digitaltwin.aas4j.v3.model.Property;
import org.eclipse.slm.aas.clients.core.auth.BearerTokenAuthRequestInterceptor;
import org.eclipse.slm.aas.clients.shellregistry.AasRegistryClient;
import org.eclipse.slm.aas.clients.submodelregistry.SubmodelRegistryClient;
import org.eclipse.slm.aas.core.id.IdEncoder;
import org.eclipse.slm.aas.core.version.ApiVersion;
import org.eclipse.slm.aas.server.core.error.ForbiddenException;
import org.eclipse.slm.aas.server.core.provider.IdShortPath;
import org.eclipse.slm.aas.server.core.provider.RequestContext;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.net.URI;
import java.time.Duration;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.options;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.eclipse.slm.aas.server.remote.RemoteFixtures.descriptor;
import static org.eclipse.slm.aas.server.remote.RemoteFixtures.json;
import static org.eclipse.slm.aas.server.remote.RemoteFixtures.page;
import static org.eclipse.slm.aas.server.remote.RemoteFixtures.submodel;

/**
 * {@link RemoteSubmodelProvider} against WireMock: an AAS Registry below {@code /registry}, a Submodel Registry below
 * {@code /sm-registry} and the remote server below {@code /remote}.
 */
class RemoteSubmodelProviderTest {

    private static final String SHELL = "urn:test:shell:1";
    private static final String REMOTE = "urn:test:sm:remote";
    private static final String SELF = "urn:test:sm:self";
    private static final String OTHER = "urn:test:sm:other";
    private static final URI APP = URI.create("http://app.example/api");

    static WireMockServer wireMock;

    private final MutableClock clock = new MutableClock();

    @BeforeAll
    static void start() {
        wireMock = new WireMockServer(options().dynamicPort());
        wireMock.start();
    }

    @AfterAll
    static void stop() {
        wireMock.stop();
    }

    @BeforeEach
    void reset() {
        wireMock.resetAll();
    }

    private static String remoteHref(String id) {
        return wireMock.baseUrl() + "/remote/submodels/" + IdEncoder.encode(id);
    }

    private static RequestContext ctx(String bearerToken) {
        return RequestContext.builder().apiVersion(ApiVersion.V3_0).externalBaseUrl(APP).bearerToken(bearerToken)
                .build();
    }

    private RemoteSubmodelProvider.Builder provider() {
        return RemoteSubmodelProvider.builder()
                .aasRegistry(AasRegistryClient.builder(wireMock.baseUrl() + "/registry").build()).clock(clock);
    }

    private static void stubShell(String shellId, String body) {
        wireMock.stubFor(get(urlPathEqualTo("/registry/shell-descriptors/" + IdEncoder.encode(shellId)
                + "/submodel-descriptors")).willReturn(okJson(body)));
    }

    private static void stubRemoteSubmodel(String id) {
        wireMock.stubFor(get(urlPathEqualTo("/remote/submodels/" + IdEncoder.encode(id)))
                .willReturn(okJson(json(submodel(id)))));
    }

    @Test
    void contributesTheShellsDescriptorsWithoutThoseOfThisApplicationAndCachesThem() {
        stubShell(SHELL, page(descriptor(REMOTE, remoteHref(REMOTE)),
                descriptor(SELF, APP + "/shells/eA/submodels/" + IdEncoder.encode(SELF)),
                descriptor(OTHER, "http://other.example/submodels/eA")));
        wireMock.stubFor(get(urlPathEqualTo("/registry/shell-descriptors/" + IdEncoder.encode("urn:unknown")
                + "/submodel-descriptors")).willReturn(aResponse().withStatus(404)));
        var remote = provider().exclude(d -> d.getId().equals(OTHER)).build();

        assertThat(remote.submodelIdsOf(SHELL, ctx(null))).containsExactly(REMOTE);
        assertThat(remote.submodelIdsOf(SHELL, ctx(null))).containsExactly(REMOTE);
        wireMock.verify(1, getRequestedFor(urlPathEqualTo("/registry/shell-descriptors/" + IdEncoder.encode(SHELL)
                + "/submodel-descriptors")));
        clock.advance(RemoteSubmodelProvider.DEFAULT_CACHE_TTL);
        remote.submodelIdsOf(SHELL, ctx(null));
        wireMock.verify(2, getRequestedFor(urlPathEqualTo("/registry/shell-descriptors/" + IdEncoder.encode(SHELL)
                + "/submodel-descriptors")));

        assertThat(remote.submodelIdsOf("urn:unknown", ctx(null))).isEmpty();
        assertThat(provider().shells(id -> false).build().submodelIdsOf(SHELL, ctx(null))).isEmpty();
        assertThat(provider().excludeSelf(false).build().submodelIdsOf(SHELL, ctx(null)))
                .containsExactly(REMOTE, SELF, OTHER);
        assertThat(remote.getSubmodel(SELF, ctx(null))).isEmpty();
    }

    @Test
    void readsSubmodelsAndElementsWithTheCallersToken() {
        stubShell(SHELL, page(descriptor(REMOTE, remoteHref(REMOTE))));
        stubRemoteSubmodel(REMOTE);
        wireMock.stubFor(get(urlPathEqualTo("/remote/submodels/" + IdEncoder.encode(REMOTE)
                + "/submodel-elements/Nameplate.Serial")).willReturn(okJson(json(RemoteFixtures.property("Serial",
                "SN-1")))));
        wireMock.stubFor(get(urlPathEqualTo("/remote/submodels/" + IdEncoder.encode(REMOTE)
                + "/submodel-elements/Missing")).willReturn(aResponse().withStatus(404)));
        var remote = provider().build();

        assertThat(remote.getSubmodel(REMOTE, ctx("caller-token"))).isEmpty();
        remote.submodelIdsOf(SHELL, ctx(null));
        assertThat(remote.getSubmodel(REMOTE, ctx("caller-token"))).hasValueSatisfying(s ->
                assertThat(s.getSubmodelElements()).hasSize(2));
        wireMock.verify(getRequestedFor(urlPathEqualTo("/remote/submodels/" + IdEncoder.encode(REMOTE)))
                .withHeader("Authorization", equalTo("Bearer caller-token"))
                .withQueryParam("extent", equalTo("withBlobValue")));

        assertThat(remote.getSubmodelElement(REMOTE, IdShortPath.parse("Nameplate.Serial"), ctx(null)))
                .hasValueSatisfying(e -> assertThat(((Property) e).getValue()).isEqualTo("SN-1"));
        wireMock.verify(getRequestedFor(urlPathEqualTo("/remote/submodels/" + IdEncoder.encode(REMOTE)
                + "/submodel-elements/Nameplate.Serial")).withoutHeader("Authorization"));
        assertThat(remote.getSubmodelElement(REMOTE, IdShortPath.parse("Missing"), ctx(null))).isEmpty();
        assertThat(remote.getSubmodelElement(REMOTE, IdShortPath.parse("Name With Space"), ctx(null))).isEmpty();
        assertThat(remote.listSubmodels(null, null, ctx(null)).items()).isEmpty();
    }

    @Test
    void findsSubmodelsInTheSubmodelRegistryWithFixedCredentials() {
        wireMock.stubFor(get(urlPathEqualTo("/sm-registry/submodel-descriptors/" + IdEncoder.encode(REMOTE)))
                .willReturn(okJson(json(descriptor(REMOTE, remoteHref(REMOTE))))));
        wireMock.stubFor(get(urlPathEqualTo("/sm-registry/submodel-descriptors/" + IdEncoder.encode(OTHER)))
                .willReturn(aResponse().withStatus(404)));
        stubRemoteSubmodel(REMOTE);
        var remote = RemoteSubmodelProvider.builder()
                .submodelRegistry(SubmodelRegistryClient.builder(wireMock.baseUrl() + "/sm-registry").build())
                .auth(new BearerTokenAuthRequestInterceptor("service-token")).clock(clock).build();

        assertThat(remote.getSubmodel(REMOTE, ctx("caller-token"))).isPresent();
        wireMock.verify(getRequestedFor(urlPathEqualTo("/remote/submodels/" + IdEncoder.encode(REMOTE)))
                .withHeader("Authorization", equalTo("Bearer service-token")));
        assertThat(remote.getSubmodel(OTHER, ctx(null))).isEmpty();
        assertThat(remote.submodelIdsOf(SHELL, ctx(null))).isEmpty();
        assertThatThrownBy(() -> RemoteSubmodelProvider.builder().build()).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void mapsRemoteErrorsAndKeepsTheLastKnownIdsWhenTheRegistryFails() {
        stubShell(SHELL, page(descriptor(REMOTE, remoteHref(REMOTE))));
        var remote = provider().cacheTtl(Duration.ofSeconds(5)).build();
        assertThat(remote.submodelIdsOf(SHELL, ctx(null))).containsExactly(REMOTE);

        wireMock.stubFor(get(urlPathEqualTo("/remote/submodels/" + IdEncoder.encode(REMOTE))).willReturn(
                aResponse().withStatus(403).withHeader("Content-Type", "application/json")
                        .withBody("{\"messages\":[{\"messageType\":\"Error\",\"text\":\"No access\"}]}")));
        assertThatThrownBy(() -> remote.getSubmodel(REMOTE, ctx(null))).isInstanceOf(ForbiddenException.class)
                .hasMessage("The server of submodel '" + REMOTE + "' answered 403: No access");
        wireMock.stubFor(get(urlPathEqualTo("/remote/submodels/" + IdEncoder.encode(REMOTE)))
                .willReturn(aResponse().withStatus(502)));
        assertThatThrownBy(() -> remote.getSubmodel(REMOTE, ctx(null))).isInstanceOf(RemoteAccessException.class)
                .hasMessageContaining("/remote/submodels/");

        clock.advance(Duration.ofSeconds(5));
        wireMock.stubFor(get(urlPathEqualTo("/registry/shell-descriptors/" + IdEncoder.encode(SHELL)
                + "/submodel-descriptors")).willReturn(aResponse().withStatus(503)));
        assertThat(remote.submodelIdsOf(SHELL, ctx(null))).containsExactly(REMOTE);
    }
}
````

- [ ] **Step 2: Run the tests to see them fail**

```bash
mvn -B verify -Dgpg.skip=true -pl aas.server/aas.server.remote -am \
    -Dtest='org.eclipse.slm.aas.server.remote.**' -Dsurefire.failIfNoSpecifiedTests=false \
    2>&1 | grep -E 'Tests run: [0-9]+, Failures: [0-9]+, Errors: [0-9]+, Skipped: [0-9]+$|BUILD|ERROR.*\.java'
```

Expected: `BUILD FAILURE`, compilation errors in `RemoteSubmodelProviderTest` (`RemoteSubmodelProvider`).

- [ ] **Step 3: Implement**

Apply the patches with `git apply` (or make the same edits by hand: they are exact) and create the new files exactly as shown.

`aas.server/aas.server.remote/src/main/java/org/eclipse/slm/aas/server/remote/RemoteSubmodelProvider.java` (new, complete content):

````java
package org.eclipse.slm.aas.server.remote;

import org.eclipse.digitaltwin.aas4j.v3.model.Endpoint;
import org.eclipse.digitaltwin.aas4j.v3.model.Submodel;
import org.eclipse.digitaltwin.aas4j.v3.model.SubmodelDescriptor;
import org.eclipse.digitaltwin.aas4j.v3.model.SubmodelElement;
import org.eclipse.slm.aas.clients.core.auth.AuthRequestInterceptor;
import org.eclipse.slm.aas.clients.core.auth.BearerTokenAuthRequestInterceptor;
import org.eclipse.slm.aas.clients.core.http.AasClientConfig;
import org.eclipse.slm.aas.clients.shellregistry.AasRegistryClient;
import org.eclipse.slm.aas.clients.submodelregistry.SubmodelRegistryClient;
import org.eclipse.slm.aas.clients.submodelservice.SubmodelEndpoints;
import org.eclipse.slm.aas.clients.submodelservice.SubmodelServiceClient;
import org.eclipse.slm.aas.core.modifier.Modifiers;
import org.eclipse.slm.aas.server.core.provider.IdShortPath;
import org.eclipse.slm.aas.server.core.provider.RequestContext;
import org.eclipse.slm.aas.server.core.provider.SubmodelProvider;
import org.eclipse.slm.aas.server.remote.internal.RemoteErrors;
import org.eclipse.slm.aas.server.remote.internal.TtlCache;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Predicate;

/**
 * Serves submodels that live on other servers as if they were local: through the superpaths of the shells that
 * reference them ({@code /shells/{aasId}/submodels/{smId}/…}, {@code /aas/submodels/{smId}/…}), on direct access
 * ({@code /submodels/{smId}/…}) with all representations. Register it <b>after</b> the local providers:
 * by default it {@link #handles handles} every id, so it serves what no local provider claims.
 *
 * <pre>{@code
 * var remote = RemoteSubmodelProvider.builder()
 *         .aasRegistry(AasRegistryClient.builder("http://registry:8080").build())
 *         .submodelRegistry(SubmodelRegistryClient.builder("http://sm-registry:8080").build())   // optional
 *         .build();
 * AasEndpoint.builder("/resources").shells(resourceShells).submodels(deviceInfo, remote).build();
 * }</pre>
 *
 * <p><b>Which submodels.</b> {@link #submodelIdsOf} contributes the submodel descriptors that the AAS Registry holds
 * for the shell (so the shell lists them as submodel references). A submodel is found on access through the Submodel
 * Registry, if one is set, or else through the descriptors last read from the AAS Registry for its shell: without a
 * Submodel Registry, {@code /submodels/{smId}} of a remote submodel works only after one of its shells was read by
 * this instance (superpaths always work, since they read the shell first). Descriptors whose endpoint points at this
 * application (an {@code href} below {@link RequestContext#externalBaseUrl()}, i.e. what the
 * {@code RegistrySynchronizer} registers for it) are left out, so that the server never calls itself; further
 * descriptors can be left out with {@link Builder#exclude}. Remote submodels are not listed in
 * {@code GET /submodels} (they belong to their own repository) and not in {@code /serialization} without ids.
 *
 * <p><b>Access</b> uses {@link SubmodelEndpoints#forDescriptor(SubmodelDescriptor, AasClientConfig)}: the first
 * {@code SUBMODEL-*} endpoint of the descriptor, in any of the forms the client supports. Submodels are read whole
 * ({@code extent=withBlobValue}) and the SDK applies {@code level}, {@code extent} and the representations itself;
 * elements are read directly ({@code …/submodel-elements/{path}}). Nothing is cached but the descriptors.
 *
 * <p><b>Authentication.</b> By default the caller's {@link RequestContext#bearerToken() bearer token} is forwarded
 * to the remote server (no token: no authentication). {@link Builder#auth} sets fixed credentials instead, for
 * example a service account. The registries are called with the credentials of the given registry clients.
 * Descriptors are cached for all callers; they reveal ids and URLs only, the remote server decides about access.
 *
 * <p><b>Errors.</b> A remote 404 is a 404 (the submodel or element does not exist); 400, 401, 403, 409 and 501 are
 * answered with the same status and the remote message texts; other statuses and transport errors become a 500
 * ({@link RemoteAccessException}, logged with the remote URL). A failing AAS Registry does not fail the shell:
 * {@link #submodelIdsOf} then contributes the last known ids (or none) and logs a warning.
 *
 * <p><b>Capabilities.</b> Writes of submodels and elements are not offered (501).
 */
public final class RemoteSubmodelProvider implements SubmodelProvider {

    /** The default of {@link Builder#cacheTtl}: 10 seconds. */
    public static final Duration DEFAULT_CACHE_TTL = Duration.ofSeconds(10);

    private static final Logger LOG = LoggerFactory.getLogger(RemoteSubmodelProvider.class);
    private static final int MAX_CACHE_ENTRIES = 10_000;
    private static final Modifiers WHOLE = Modifiers.of(Modifiers.Extent.WITH_BLOB_VALUE);

    private final AasRegistryClient aasRegistry;
    private final SubmodelRegistryClient submodelRegistry;
    private final Predicate<String> handles;
    private final Predicate<String> shells;
    private final Predicate<SubmodelDescriptor> exclude;
    private final boolean excludeSelf;
    private final AuthRequestInterceptor auth;
    private final AasClientConfig clientConfig;
    private final TtlCache<String, List<SubmodelDescriptor>> shellDescriptors;
    private final TtlCache<String, Optional<SubmodelDescriptor>> registryDescriptors;
    private final ConcurrentHashMap<String, SubmodelDescriptor> learnt = new ConcurrentHashMap<>();

    private RemoteSubmodelProvider(Builder builder) {
        this.aasRegistry = builder.aasRegistry;
        this.submodelRegistry = builder.submodelRegistry;
        this.handles = builder.handles;
        this.shells = builder.shells;
        this.exclude = builder.exclude;
        this.excludeSelf = builder.excludeSelf;
        this.auth = builder.auth;
        this.clientConfig = builder.clientConfig;
        this.shellDescriptors = new TtlCache<>(builder.cacheTtl, builder.clock, MAX_CACHE_ENTRIES);
        this.registryDescriptors = new TtlCache<>(builder.cacheTtl, builder.clock, MAX_CACHE_ENTRIES);
    }

    public static Builder builder() {
        return new Builder();
    }

    /** Whether the provider serves the id: the {@link Builder#handles} predicate, by default every id. */
    @Override
    public boolean handles(String submodelId) {
        return handles.test(submodelId);
    }

    /**
     * The ids of the submodel descriptors that the AAS Registry holds for the shell, without those that point at
     * this application or are {@link Builder#exclude excluded}; cached for {@link Builder#cacheTtl}. A shell without
     * descriptor, or one the {@link Builder#shells} predicate refuses, has none. If the registry fails, the last
     * known ids (or none) are returned and a warning is logged.
     */
    @Override
    public List<String> submodelIdsOf(String shellId, RequestContext ctx) {
        if (aasRegistry == null || !shells.test(shellId)) {
            return List.of();
        }
        List<SubmodelDescriptor> descriptors;
        try {
            descriptors = shellDescriptors.get(shellId, () -> loadShellDescriptors(shellId));
        } catch (RuntimeException e) {
            descriptors = shellDescriptors.stale(shellId).orElse(List.of());
            LOG.warn("The AAS Registry failed for the submodel descriptors of shell '{}'; using the {} last known: {}",
                    shellId, descriptors.size(), e.toString());
        }
        return descriptors.stream().filter(d -> usable(d, ctx)).map(SubmodelDescriptor::getId)
                .filter(handles).distinct().toList();
    }

    private List<SubmodelDescriptor> loadShellDescriptors(String shellId) {
        List<SubmodelDescriptor> descriptors;
        try {
            descriptors = aasRegistry.streamAllSubmodelDescriptors(shellId)
                    .filter(d -> d != null && d.getId() != null).toList();
        } catch (RuntimeException e) {
            if (RemoteErrors.isNotFound(e)) {
                return List.of();
            }
            throw e;
        }
        if (learnt.size() + descriptors.size() > MAX_CACHE_ENTRIES) {
            learnt.clear();
        }
        descriptors.forEach(d -> learnt.put(d.getId(), d));
        return descriptors;
    }

    @Override
    public Optional<Submodel> getSubmodel(String submodelId, RequestContext ctx) {
        var descriptor = descriptor(submodelId, ctx);
        if (descriptor.isEmpty()) {
            return Optional.empty();
        }
        try {
            return Optional.of(client(descriptor.get(), ctx).getSubmodel(WHOLE));
        } catch (RuntimeException e) {
            if (RemoteErrors.isNotFound(e)) {
                return Optional.empty();
            }
            throw RemoteErrors.map(what(submodelId), e);
        }
    }

    /**
     * Reads the element directly from the remote server. An idShort path that the client refuses (it allows only
     * idShorts of the specification's form) is looked up in the whole submodel instead.
     */
    @Override
    public Optional<SubmodelElement> getSubmodelElement(String submodelId, IdShortPath path, RequestContext ctx) {
        var descriptor = descriptor(submodelId, ctx);
        if (descriptor.isEmpty()) {
            return Optional.empty();
        }
        var client = client(descriptor.get(), ctx);
        try {
            return Optional.of(client.getSubmodelElement(path.toString(), WHOLE));
        } catch (IllegalArgumentException e) {
            return getSubmodel(submodelId, ctx).flatMap(path::find);
        } catch (RuntimeException e) {
            if (RemoteErrors.isNotFound(e)) {
                return Optional.empty();
            }
            throw RemoteErrors.map(what(submodelId), e);
        }
    }

    /** The usable descriptor of the submodel: from the Submodel Registry, else as last read from the AAS Registry. */
    private Optional<SubmodelDescriptor> descriptor(String submodelId, RequestContext ctx) {
        Optional<SubmodelDescriptor> found = Optional.empty();
        if (submodelRegistry != null) {
            try {
                found = registryDescriptors.get(submodelId, () -> findInSubmodelRegistry(submodelId));
            } catch (RuntimeException e) {
                if (!learnt.containsKey(submodelId)) {
                    throw RemoteErrors.map("the Submodel Registry", e);
                }
                LOG.warn("The Submodel Registry failed for submodel '{}'; using its descriptor from the AAS"
                        + " Registry: {}", submodelId, e.toString());
            }
        }
        if (found.isEmpty()) {
            found = Optional.ofNullable(learnt.get(submodelId));
        }
        return found.filter(d -> usable(d, ctx));
    }

    private Optional<SubmodelDescriptor> findInSubmodelRegistry(String submodelId) {
        try {
            return submodelRegistry.findSubmodelDescriptor(submodelId);
        } catch (RuntimeException e) {
            if (RemoteErrors.isNotFound(e)) {
                return Optional.empty();
            }
            throw e;
        }
    }

    /** A descriptor with an {@code href} that neither points at this application nor is excluded. */
    private boolean usable(SubmodelDescriptor descriptor, RequestContext ctx) {
        var hrefs = hrefs(descriptor);
        if (hrefs.isEmpty()) {
            return false;
        }
        if (excludeSelf) {
            var self = ctx.externalBaseUrl().toString().replaceAll("/+$", "") + "/";
            if (hrefs.stream().anyMatch(href -> href.startsWith(self))) {
                return false;
            }
        }
        return !exclude.test(descriptor);
    }

    private static List<String> hrefs(SubmodelDescriptor descriptor) {
        var endpoints = descriptor.getEndpoints() == null ? List.<Endpoint>of() : descriptor.getEndpoints();
        return endpoints.stream().filter(Objects::nonNull).map(Endpoint::getProtocolInformation)
                .filter(Objects::nonNull).map(p -> p.getHref()).filter(h -> h != null && !h.isBlank()).toList();
    }

    private SubmodelServiceClient client(SubmodelDescriptor descriptor, RequestContext ctx) {
        var credentials = auth != null ? auth
                : ctx.bearerToken().<AuthRequestInterceptor>map(BearerTokenAuthRequestInterceptor::new)
                .orElse(clientConfig == null ? null : clientConfig.auth());
        var config = clientConfig == null
                ? new AasClientConfig("http://remote", credentials, false, null, null, null, null)
                : new AasClientConfig(clientConfig.baseUrl(), credentials,
                clientConfig.disableSslCertificateValidation(), clientConfig.connectTimeout(),
                clientConfig.readTimeout(), clientConfig.apiVersion(), null);
        try {
            return SubmodelEndpoints.forDescriptor(descriptor, config);
        } catch (IllegalArgumentException e) {
            throw new RemoteAccessException("The descriptor of " + what(descriptor.getId())
                    + " has no usable submodel endpoint: " + e.getMessage(), e);
        }
    }

    private static String what(String submodelId) {
        return "submodel '" + submodelId + "'";
    }

    @Override
    public String toString() {
        return "RemoteSubmodelProvider[aasRegistry=" + (aasRegistry == null ? "none" : aasRegistry.baseUrl())
                + ", submodelRegistry=" + (submodelRegistry == null ? "none" : submodelRegistry.baseUrl()) + "]";
    }

    /** Builder of {@link RemoteSubmodelProvider}; at least one registry is required. */
    public static final class Builder {

        private AasRegistryClient aasRegistry;
        private SubmodelRegistryClient submodelRegistry;
        private Predicate<String> handles = id -> true;
        private Predicate<String> shells = id -> true;
        private Predicate<SubmodelDescriptor> exclude = d -> false;
        private boolean excludeSelf = true;
        private AuthRequestInterceptor auth;
        private AasClientConfig clientConfig;
        private Duration cacheTtl = DEFAULT_CACHE_TTL;
        private Clock clock = Clock.systemUTC();

        private Builder() {
        }

        /** The AAS Registry whose submodel descriptors of a shell the provider contributes and serves. */
        public Builder aasRegistry(AasRegistryClient aasRegistry) {
            this.aasRegistry = Objects.requireNonNull(aasRegistry, "aasRegistry");
            return this;
        }

        /** Optional: the Submodel Registry, to find a submodel by id on direct access. */
        public Builder submodelRegistry(SubmodelRegistryClient submodelRegistry) {
            this.submodelRegistry = Objects.requireNonNull(submodelRegistry, "submodelRegistry");
            return this;
        }

        /**
         * The submodel ids the provider is responsible for; default all. Must be cheap and must not throw (see
         * {@code SubmodelProvider.handles}); for example {@code id -> !id.startsWith("urn:slm:")}.
         */
        public Builder handles(Predicate<String> handles) {
            this.handles = Objects.requireNonNull(handles, "handles");
            return this;
        }

        /**
         * The shells whose submodel descriptors are looked up in the AAS Registry; default all. Restricting them
         * saves registry calls, since {@code submodelIdsOf} is called for every shell the endpoint serves.
         */
        public Builder shells(Predicate<String> shells) {
            this.shells = Objects.requireNonNull(shells, "shells");
            return this;
        }

        /** Descriptors to leave out in addition to those pointing at this application. */
        public Builder exclude(Predicate<SubmodelDescriptor> exclude) {
            this.exclude = Objects.requireNonNull(exclude, "exclude");
            return this;
        }

        /**
         * Whether descriptors with an {@code href} below the request's external base URL are left out; default
         * {@code true}. Switch it off only if this application really serves remote submodels below its own URL
         * (e.g. a gateway that routes another service below the same host and path).
         */
        public Builder excludeSelf(boolean excludeSelf) {
            this.excludeSelf = excludeSelf;
            return this;
        }

        /** Fixed credentials for the remote servers instead of the caller's bearer token. */
        public Builder auth(AuthRequestInterceptor auth) {
            this.auth = Objects.requireNonNull(auth, "auth");
            return this;
        }

        /**
         * Timeouts, SSL validation and the API version to assume when an endpoint names none, for the clients of
         * the remote servers; its base URL and profile selection are not used. Its {@code auth} is used for
         * requests without bearer token when {@link #auth} is not set.
         */
        public Builder clientConfig(AasClientConfig clientConfig) {
            this.clientConfig = Objects.requireNonNull(clientConfig, "clientConfig");
            return this;
        }

        /** How long descriptors are cached; default {@link #DEFAULT_CACHE_TTL}; {@link Duration#ZERO}: not cached. */
        public Builder cacheTtl(Duration cacheTtl) {
            Objects.requireNonNull(cacheTtl, "cacheTtl");
            if (cacheTtl.isNegative()) {
                throw new IllegalArgumentException("cacheTtl must not be negative: " + cacheTtl);
            }
            this.cacheTtl = cacheTtl;
            return this;
        }

        /** The clock of the cache; for tests. */
        public Builder clock(Clock clock) {
            this.clock = Objects.requireNonNull(clock, "clock");
            return this;
        }

        /**
         * @throws IllegalStateException if neither an AAS Registry nor a Submodel Registry is set
         */
        public RemoteSubmodelProvider build() {
            if (aasRegistry == null && submodelRegistry == null) {
                throw new IllegalStateException(
                        "A RemoteSubmodelProvider needs an AAS Registry or a Submodel Registry");
            }
            return new RemoteSubmodelProvider(this);
        }
    }
}
````

- [ ] **Step 4: Run the tests**

```bash
mvn -B verify -Dgpg.skip=true -pl aas.server/aas.server.remote -am \
    -Dtest='org.eclipse.slm.aas.server.remote.**' -Dsurefire.failIfNoSpecifiedTests=false \
    2>&1 | grep -E 'Tests run: [0-9]+, Failures: [0-9]+, Errors: [0-9]+, Skipped: [0-9]+$|BUILD|ERROR.*\.java'
```

Expected: `Tests run: 19, Failures: 0, Errors: 0, Skipped: 0`, then `BUILD SUCCESS` (WireMock logs the stubbed 404/503 answers).

- [ ] **Step 5: Commit**

Line-length check first (prints nothing):

```bash
git add -N aas.server && git diff HEAD -U0 -- '*.java' | grep '^+' | awk 'length > 121'
```

```bash
git add aas.server/aas.server.remote/src/main/java/org/eclipse/slm/aas/server/remote/RemoteSubmodelProvider.java \
        aas.server/aas.server.remote/src/test/java/org/eclipse/slm/aas/server/remote/RemoteFixtures.java \
        aas.server/aas.server.remote/src/test/java/org/eclipse/slm/aas/server/remote/RemoteSubmodelProviderTest.java
git commit -m "feat(remote): Serve submodels of other servers through the registries with RemoteSubmodelProvider"
```

### Task 4: `RemoteSubmodelProvider`: operations and attachments

The provider becomes an `OperationProvider` (synchronous `invoke` on the remote server; the SDK's `invoke-async` runs it on its executor with the request's bearer token) and an `AttachmentProvider` (File attachments are read; `PUT` and `DELETE` answer 501). `RemoteEndpointTest` drives an `AasEndpointHandler` of an endpoint `/api` with a local shell and the remote provider, against WireMock: submodel references, superpath `$value`, `level=core`, the 404 of a direct access before the shell was read (no Submodel Registry), 501 for writes, sync and async operations with the forwarded token, attachments.

**Files:**
- Modify: `aas.server/aas.server.remote/src/main/java/org/eclipse/slm/aas/server/remote/RemoteSubmodelProvider.java`
- Create (test): `aas.server/aas.server.remote/src/test/java/org/eclipse/slm/aas/server/remote/RemoteEndpointTest.java`

- [ ] **Step 1: Write the failing tests**

Apply the patches with `git apply` (or make the same edits by hand: they are exact) and create the new files exactly as shown.

`aas.server/aas.server.remote/src/test/java/org/eclipse/slm/aas/server/remote/RemoteEndpointTest.java` (new, complete content):

````java
package org.eclipse.slm.aas.server.remote;

import com.github.tomakehurst.wiremock.WireMockServer;
import org.eclipse.digitaltwin.aas4j.v3.model.AssetAdministrationShell;
import org.eclipse.digitaltwin.aas4j.v3.model.AssetKind;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultAssetAdministrationShell;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultAssetInformation;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultFile;
import org.eclipse.slm.aas.clients.shellregistry.AasRegistryClient;
import org.eclipse.slm.aas.core.id.IdEncoder;
import org.eclipse.slm.aas.core.version.ApiVersion;
import org.eclipse.slm.aas.server.core.endpoint.AasEndpoint;
import org.eclipse.slm.aas.server.core.handler.AasEndpointHandler;
import org.eclipse.slm.aas.server.core.http.AasRequest;
import org.eclipse.slm.aas.server.core.http.AasResponse;
import org.eclipse.slm.aas.server.core.provider.RequestContext;
import org.eclipse.slm.aas.server.core.provider.ShellProvider;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.Optional;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.options;
import static org.assertj.core.api.Assertions.assertThat;
import static org.eclipse.slm.aas.server.remote.RemoteFixtures.descriptor;
import static org.eclipse.slm.aas.server.remote.RemoteFixtures.json;
import static org.eclipse.slm.aas.server.remote.RemoteFixtures.page;
import static org.eclipse.slm.aas.server.remote.RemoteFixtures.submodel;

/**
 * An endpoint with a local shell and a {@link RemoteSubmodelProvider} over HTTP-like requests to its
 * {@link AasEndpointHandler}; the registry and the remote server are WireMock stubs.
 */
class RemoteEndpointTest {

    private static final String SHELL = "urn:test:shell:local";
    private static final String REMOTE = "urn:test:sm:remote";
    private static final String OPERATION_RESULT = "{\"executionState\":\"Completed\",\"success\":true,"
            + "\"outputArguments\":[{\"value\":{\"modelType\":\"Property\",\"idShort\":\"text\","
            + "\"valueType\":\"xs:string\",\"value\":\"hello\"}}]}";
    private static final String OPERATION_REQUEST = "{\"inputArguments\":[{\"value\":{\"modelType\":\"Property\","
            + "\"idShort\":\"text\",\"valueType\":\"xs:string\",\"value\":\"hello\"}}],"
            + "\"clientTimeoutDuration\":\"PT10S\"}";

    static WireMockServer wireMock;

    private AasEndpointHandler handler;

    /** One shell, {@link #SHELL}, without own submodel references. */
    static final class LocalShells implements ShellProvider {
        @Override
        public boolean handles(String shellId) {
            return SHELL.equals(shellId);
        }

        @Override
        public Optional<AssetAdministrationShell> getShell(String shellId, RequestContext ctx) {
            return Optional.of(new DefaultAssetAdministrationShell.Builder().id(SHELL).idShort("Local")
                    .assetInformation(new DefaultAssetInformation.Builder().assetKind(AssetKind.INSTANCE)
                            .globalAssetId("urn:test:asset:local").build())
                    .build());
        }
    }

    @BeforeAll
    static void start() {
        wireMock = new WireMockServer(options().dynamicPort());
        wireMock.start();
    }

    @AfterAll
    static void stop() {
        wireMock.stop();
    }

    @BeforeEach
    void setUp() {
        wireMock.resetAll();
        var remoteBase = "/remote/submodels/" + IdEncoder.encode(REMOTE);
        wireMock.stubFor(get(urlPathEqualTo("/registry/shell-descriptors/" + IdEncoder.encode(SHELL)
                + "/submodel-descriptors")).willReturn(okJson(page(descriptor(REMOTE,
                wireMock.baseUrl() + remoteBase)))));
        wireMock.stubFor(get(urlPathEqualTo(remoteBase)).willReturn(okJson(json(submodel(REMOTE)))));
        wireMock.stubFor(get(urlPathEqualTo(remoteBase + "/submodel-elements/Nameplate.Serial"))
                .willReturn(okJson(json(RemoteFixtures.property("Serial", "SN-1")))));
        wireMock.stubFor(get(urlPathEqualTo(remoteBase + "/submodel-elements/Echo"))
                .willReturn(okJson(json(submodel(REMOTE).getSubmodelElements().get(1)))));
        wireMock.stubFor(post(urlPathEqualTo(remoteBase + "/submodel-elements/Echo/invoke"))
                .willReturn(okJson(OPERATION_RESULT)));
        wireMock.stubFor(get(urlPathEqualTo(remoteBase + "/submodel-elements/Manual"))
                .willReturn(okJson(json(new DefaultFile.Builder().idShort("Manual").contentType("application/pdf")
                        .value("/aasx/manual.pdf").build()))));
        wireMock.stubFor(get(urlPathEqualTo(remoteBase + "/submodel-elements/Manual/attachment"))
                .willReturn(aResponse().withStatus(200).withHeader("Content-Type", "application/pdf")
                        .withBody("%PDF-remote")));
        var remote = RemoteSubmodelProvider.builder()
                .aasRegistry(AasRegistryClient.builder(wireMock.baseUrl() + "/registry").build()).build();
        handler = AasEndpointHandler.of(AasEndpoint.builder("/api").apiVersion(ApiVersion.V3_0)
                .shells(new LocalShells()).submodels(remote).build());
    }

    @AfterEach
    void close() {
        handler.close();
    }

    private AasResponse send(String method, String path, String body) {
        var builder = AasRequest.builder().method(method).rawPath(path.contains("?") ? path.substring(0,
                path.indexOf('?')) : path).rawQuery(path.contains("?") ? path.substring(path.indexOf('?') + 1) : null)
                .baseUrl(URI.create("http://app.example")).bearerToken("caller-token");
        if (body != null) {
            var bytes = body.getBytes(StandardCharsets.UTF_8);
            builder.header("Content-Type", "application/json").body(() -> new ByteArrayInputStream(bytes));
        }
        return handler.handle(builder.build());
    }

    private static String text(AasResponse response) {
        return new String(response.bodyBytes(), StandardCharsets.UTF_8);
    }

    private static String superpath() {
        return "/api/shells/" + IdEncoder.encode(SHELL) + "/submodels/" + IdEncoder.encode(REMOTE);
    }

    @Test
    void servesTheRemoteSubmodelThroughTheShellAndDirectlyOnceTheShellWasRead() {
        // without a Submodel Registry the provider learns the descriptor from the shell's descriptors
        assertThat(send("GET", "/api/submodels/" + IdEncoder.encode(REMOTE), null).status()).isEqualTo(404);
        var refs = send("GET", "/api/shells/" + IdEncoder.encode(SHELL) + "/submodel-refs", null);
        assertThat(refs.status()).isEqualTo(200);
        assertThat(text(refs)).contains(REMOTE);

        var value = send("GET", superpath() + "/submodel-elements/Nameplate.Serial/$value", null);
        assertThat(value.status()).isEqualTo(200);
        assertThat(text(value)).isEqualTo("\"SN-1\"");

        var core = send("GET", "/api/submodels/" + IdEncoder.encode(REMOTE) + "?level=core", null);
        assertThat(core.status()).isEqualTo(200);
        assertThat(text(core)).contains("\"idShort\":\"Nameplate\"").doesNotContain("SN-1");

        assertThat(send("GET", "/api/submodels/" + IdEncoder.encode("urn:unknown"), null).status()).isEqualTo(404);
        assertThat(send("PUT", "/api/submodels/" + IdEncoder.encode(REMOTE), json(submodel(REMOTE))).status())
                .isEqualTo(501);
        assertThat(send("GET", "/api/submodels", null).status()).isEqualTo(200);
    }

    @Test
    void passesOperationsOnWithTheCallersTokenAlsoAsynchronously() throws Exception {
        var echo = superpath() + "/submodel-elements/Echo";
        var sync = send("POST", echo + "/invoke", OPERATION_REQUEST);
        assertThat(sync.status()).isEqualTo(200);
        assertThat(text(sync)).contains("\"value\":\"hello\"");

        var started = send("POST", echo + "/invoke-async", OPERATION_REQUEST);
        assertThat(started.status()).isEqualTo(202);
        var status = started.header("Location").orElseThrow();
        var statusPath = status.substring(status.indexOf("/api/"));
        AasResponse polled = send("GET", statusPath, null);
        for (int i = 0; i < 100 && polled.status() == 200; i++) {
            Thread.sleep(50);
            polled = send("GET", statusPath, null);
        }
        assertThat(polled.status()).isEqualTo(302);
        var result = polled.header("Location").orElseThrow();
        var finished = send("GET", result.substring(result.indexOf("/api/")), null);
        assertThat(text(finished)).contains("\"executionState\":\"Completed\"").contains("\"value\":\"hello\"");
        wireMock.verify(2, postRequestedFor(urlPathEqualTo("/remote/submodels/" + IdEncoder.encode(REMOTE)
                + "/submodel-elements/Echo/invoke")).withHeader("Authorization", equalTo("Bearer caller-token")));
    }

    @Test
    void readsAttachmentsAndRefusesToWriteThem() {
        var manual = superpath() + "/submodel-elements/Manual/attachment";
        var attachment = send("GET", manual, null);
        assertThat(attachment.status()).isEqualTo(200);
        assertThat(attachment.header("Content-Type")).contains("application/pdf");
        assertThat(text(attachment)).isEqualTo("%PDF-remote");
        assertThat(send("DELETE", manual, null).status()).isEqualTo(501);
    }
}
````

- [ ] **Step 2: Run the tests to see them fail**

```bash
mvn -B verify -Dgpg.skip=true -pl aas.server/aas.server.remote -am \
    -Dtest='org.eclipse.slm.aas.server.remote.**' -Dsurefire.failIfNoSpecifiedTests=false \
    2>&1 | grep -E 'Tests run: [0-9]+, Failures: [0-9]+, Errors: [0-9]+, Skipped: [0-9]+$|BUILD|ERROR.*\.java'
```

Expected: `BUILD FAILURE` with 2 failures in `RemoteEndpointTest`: `passesOperationsOnWithTheCallersTokenAlsoAsynchronously` and `readsAttachmentsAndRefusesToWriteThem` (`expected: 200 but was: 501`: without the capabilities the routes answer 501).

- [ ] **Step 3: Implement**

Apply the patches with `git apply` (or make the same edits by hand: they are exact) and create the new files exactly as shown.

`aas.server/aas.server.remote/src/main/java/org/eclipse/slm/aas/server/remote/RemoteSubmodelProvider.java` (patch):

````diff
diff --git a/aas.server/aas.server.remote/src/main/java/org/eclipse/slm/aas/server/remote/RemoteSubmodelProvider.java b/aas.server/aas.server.remote/src/main/java/org/eclipse/slm/aas/server/remote/RemoteSubmodelProvider.java
index a6f7831..83c9e4d 100644
--- a/aas.server/aas.server.remote/src/main/java/org/eclipse/slm/aas/server/remote/RemoteSubmodelProvider.java
+++ b/aas.server/aas.server.remote/src/main/java/org/eclipse/slm/aas/server/remote/RemoteSubmodelProvider.java
@@ -1,6 +1,10 @@
 package org.eclipse.slm.aas.server.remote;
 
 import org.eclipse.digitaltwin.aas4j.v3.model.Endpoint;
+import org.eclipse.digitaltwin.aas4j.v3.model.File;
+import org.eclipse.digitaltwin.aas4j.v3.model.Operation;
+import org.eclipse.digitaltwin.aas4j.v3.model.OperationRequest;
+import org.eclipse.digitaltwin.aas4j.v3.model.OperationResult;
 import org.eclipse.digitaltwin.aas4j.v3.model.Submodel;
 import org.eclipse.digitaltwin.aas4j.v3.model.SubmodelDescriptor;
 import org.eclipse.digitaltwin.aas4j.v3.model.SubmodelElement;
@@ -11,10 +15,15 @@ import org.eclipse.slm.aas.clients.shellregistry.AasRegistryClient;
 import org.eclipse.slm.aas.clients.submodelregistry.SubmodelRegistryClient;
 import org.eclipse.slm.aas.clients.submodelservice.SubmodelEndpoints;
 import org.eclipse.slm.aas.clients.submodelservice.SubmodelServiceClient;
+import org.eclipse.slm.aas.core.attachment.Attachment;
 import org.eclipse.slm.aas.core.modifier.Modifiers;
+import org.eclipse.slm.aas.server.core.error.BadRequestException;
+import org.eclipse.slm.aas.server.core.error.NotFoundException;
+import org.eclipse.slm.aas.server.core.error.NotImplementedException;
+import org.eclipse.slm.aas.server.core.provider.AttachmentProvider;
 import org.eclipse.slm.aas.server.core.provider.IdShortPath;
+import org.eclipse.slm.aas.server.core.provider.OperationProvider;
 import org.eclipse.slm.aas.server.core.provider.RequestContext;
-import org.eclipse.slm.aas.server.core.provider.SubmodelProvider;
 import org.eclipse.slm.aas.server.remote.internal.RemoteErrors;
 import org.eclipse.slm.aas.server.remote.internal.TtlCache;
 import org.slf4j.Logger;
@@ -31,7 +40,8 @@ import java.util.function.Predicate;
 /**
  * Serves submodels that live on other servers as if they were local: through the superpaths of the shells that
  * reference them ({@code /shells/{aasId}/submodels/{smId}/…}, {@code /aas/submodels/{smId}/…}), on direct access
- * ({@code /submodels/{smId}/…}) with all representations. Register it <b>after</b> the local providers:
+ * ({@code /submodels/{smId}/…}) with all representations, and for operations ({@code invoke}, and
+ * {@code invoke-async} through the SDK's own asynchronous execution). Register it <b>after</b> the local providers:
  * by default it {@link #handles handles} every id, so it serves what no local provider claims.
  *
  * <pre>{@code
@@ -67,9 +77,13 @@ import java.util.function.Predicate;
  * ({@link RemoteAccessException}, logged with the remote URL). A failing AAS Registry does not fail the shell:
  * {@link #submodelIdsOf} then contributes the last known ids (or none) and logs a warning.
  *
- * <p><b>Capabilities.</b> Writes of submodels and elements are not offered (501).
+ * <p><b>Capabilities.</b> Operations are passed on ({@link OperationProvider}); File attachments can be read
+ * ({@link AttachmentProvider}), their upload and deletion answer 501. Writes of submodels and elements are not
+ * offered (501). The provider implements {@code OperationProvider} and {@code AttachmentProvider}, so an endpoint
+ * with it serves the operation and attachment routes; {@code /description} announces the Full profile only if
+ * another provider of the endpoint is writable.
  */
-public final class RemoteSubmodelProvider implements SubmodelProvider {
+public final class RemoteSubmodelProvider implements OperationProvider, AttachmentProvider {
 
     /** The default of {@link Builder#cacheTtl}: 10 seconds. */
     public static final Duration DEFAULT_CACHE_TTL = Duration.ofSeconds(10);
@@ -193,6 +207,58 @@ public final class RemoteSubmodelProvider implements SubmodelProvider {
         }
     }
 
+    /** Invokes the operation on the remote server, synchronously (also for the SDK's {@code invoke-async}). */
+    @Override
+    public OperationResult invokeOperation(String submodelId, IdShortPath path, Operation operation,
+                                           OperationRequest request, RequestContext ctx) {
+        var client = client(requireDescriptor(submodelId, ctx), ctx);
+        try {
+            return client.invokeOperation(path.toString(), request);
+        } catch (IllegalArgumentException e) {
+            throw new BadRequestException("The idShort path '" + path + "' cannot be sent to the server of "
+                    + what(submodelId), e);
+        } catch (RuntimeException e) {
+            throw RemoteErrors.map(what(submodelId), e);
+        }
+    }
+
+    @Override
+    public Optional<Attachment> getAttachment(String submodelId, IdShortPath path, File file, RequestContext ctx) {
+        var client = client(requireDescriptor(submodelId, ctx), ctx);
+        try {
+            return Optional.of(client.getAttachment(path.toString()));
+        } catch (IllegalArgumentException e) {
+            return Optional.empty();
+        } catch (RuntimeException e) {
+            if (RemoteErrors.isNotFound(e)) {
+                return Optional.empty();
+            }
+            throw RemoteErrors.map(what(submodelId), e);
+        }
+    }
+
+    /** Not offered: answered with 501. */
+    @Override
+    public void putAttachment(String submodelId, IdShortPath path, File file, Attachment attachment,
+                              RequestContext ctx) {
+        throw readOnly(submodelId);
+    }
+
+    /** Not offered: answered with 501. */
+    @Override
+    public boolean deleteAttachment(String submodelId, IdShortPath path, File file, RequestContext ctx) {
+        throw readOnly(submodelId);
+    }
+
+    private static NotImplementedException readOnly(String submodelId) {
+        return new NotImplementedException("The remote " + what(submodelId) + " is read-only here");
+    }
+
+    private SubmodelDescriptor requireDescriptor(String submodelId, RequestContext ctx) {
+        return descriptor(submodelId, ctx).orElseThrow(() ->
+                new NotFoundException("Submodel '" + submodelId + "' not found"));
+    }
+
     /** The usable descriptor of the submodel: from the Submodel Registry, else as last read from the AAS Registry. */
     private Optional<SubmodelDescriptor> descriptor(String submodelId, RequestContext ctx) {
         Optional<SubmodelDescriptor> found = Optional.empty();
````

- [ ] **Step 4: Run the tests**

```bash
mvn -B verify -Dgpg.skip=true -pl aas.server/aas.server.remote -am \
    -Dtest='org.eclipse.slm.aas.server.remote.**' -Dsurefire.failIfNoSpecifiedTests=false \
    2>&1 | grep -E 'Tests run: [0-9]+, Failures: [0-9]+, Errors: [0-9]+, Skipped: [0-9]+$|BUILD|ERROR.*\.java'
```

Expected: `Tests run: 22, Failures: 0, Errors: 0, Skipped: 0`, then `BUILD SUCCESS`.

- [ ] **Step 5: Commit**

Line-length check first (prints nothing):

```bash
git add -N aas.server && git diff HEAD -U0 -- '*.java' | grep '^+' | awk 'length > 121'
```

```bash
git add aas.server/aas.server.remote/src/main/java/org/eclipse/slm/aas/server/remote/RemoteSubmodelProvider.java \
        aas.server/aas.server.remote/src/test/java/org/eclipse/slm/aas/server/remote/RemoteEndpointTest.java
git commit -m "feat(remote): Pass operations on to the remote server and read its File attachments"
```

### Task 5: `RegistrySynchronizer`

Decisions 7 – 10: `register`/`unregister` (with path variables), `registerAll`, `synchronize`, `unregisterAll`, `SyncResult`; the internal `Descriptors` builds shell and submodel descriptors with the endpoint's URLs and interface names; updates keep the submodel descriptors of other servers. The test uses WireMock registries and `LocalProviders` (two listable shells; `SHELL_A` with an own reference, a contributed submodel and a reference that only the remote provider handles) on an endpoint `/api/{tenant}` (V3.1) with the AAS Service form, external base URL `https://app.example/base`.

**Files:**
- Create: `aas.server/aas.server.remote/src/main/java/org/eclipse/slm/aas/server/remote/RegistrySynchronizer.java`
- Create: `aas.server/aas.server.remote/src/main/java/org/eclipse/slm/aas/server/remote/SyncResult.java`
- Create: `aas.server/aas.server.remote/src/main/java/org/eclipse/slm/aas/server/remote/internal/Descriptors.java`
- Create (test): `aas.server/aas.server.remote/src/test/java/org/eclipse/slm/aas/server/remote/LocalProviders.java`
- Create (test): `aas.server/aas.server.remote/src/test/java/org/eclipse/slm/aas/server/remote/RegistrySynchronizerTest.java`

- [ ] **Step 1: Write the failing tests**

Apply the patches with `git apply` (or make the same edits by hand: they are exact) and create the new files exactly as shown.

`aas.server/aas.server.remote/src/test/java/org/eclipse/slm/aas/server/remote/LocalProviders.java` (new, complete content):

````java
package org.eclipse.slm.aas.server.remote;

import org.eclipse.digitaltwin.aas4j.v3.model.AssetAdministrationShell;
import org.eclipse.digitaltwin.aas4j.v3.model.AssetKind;
import org.eclipse.digitaltwin.aas4j.v3.model.KeyTypes;
import org.eclipse.digitaltwin.aas4j.v3.model.ReferenceTypes;
import org.eclipse.digitaltwin.aas4j.v3.model.Submodel;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultAssetAdministrationShell;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultAssetInformation;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultKey;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultReference;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultSubmodel;
import org.eclipse.slm.aas.core.paging.Page;
import org.eclipse.slm.aas.core.paging.PageRequest;
import org.eclipse.slm.aas.server.core.provider.RequestContext;
import org.eclipse.slm.aas.server.core.provider.ShellFilter;
import org.eclipse.slm.aas.server.core.provider.ShellProvider;
import org.eclipse.slm.aas.server.core.provider.SubmodelProvider;

import java.util.List;
import java.util.Optional;

/**
 * Local providers for the synchronizer tests: shells {@link #SHELL_A} (own reference to {@link #OWN} and to
 * {@link #REMOTE_REF}, which only a remote provider handles) and {@link #SHELL_B}; submodels {@link #OWN} and
 * {@link #CONTRIBUTED} (contributed to {@link #SHELL_A} while {@link Submodels#contribute} is set).
 */
final class LocalProviders {

    static final String SHELL_A = "urn:test:shell:a";
    static final String SHELL_B = "urn:test:shell:b";
    static final String OWN = "urn:test:sm:own";
    static final String CONTRIBUTED = "urn:test:sm:contributed";
    static final String REMOTE_REF = "urn:remote:sm:1";

    private LocalProviders() {
    }

    static DefaultReference submodelReference(String id) {
        return new DefaultReference.Builder().type(ReferenceTypes.MODEL_REFERENCE)
                .keys(List.of(new DefaultKey.Builder().type(KeyTypes.SUBMODEL).value(id).build())).build();
    }

    /** Lists {@link #SHELL_A} and {@link #SHELL_B}; handles every {@code urn:test:shell:} id. */
    static final class Shells implements ShellProvider {

        @Override
        public boolean handles(String shellId) {
            return shellId.startsWith("urn:test:shell:");
        }

        @Override
        public Optional<AssetAdministrationShell> getShell(String shellId, RequestContext ctx) {
            if (SHELL_A.equals(shellId)) {
                return Optional.of(shell(SHELL_A, List.of(submodelReference(OWN), submodelReference(REMOTE_REF))));
            }
            return SHELL_B.equals(shellId) ? Optional.of(shell(SHELL_B, List.of())) : Optional.empty();
        }

        @Override
        public Page<AssetAdministrationShell> listShells(ShellFilter filter, PageRequest page, RequestContext ctx) {
            return Page.last(List.of(getShell(SHELL_A, ctx).orElseThrow(), getShell(SHELL_B, ctx).orElseThrow()));
        }

        private static AssetAdministrationShell shell(String id, List<org.eclipse.digitaltwin.aas4j.v3.model.Reference>
                submodels) {
            return new DefaultAssetAdministrationShell.Builder().id(id).idShort("Shell")
                    .assetInformation(new DefaultAssetInformation.Builder().assetKind(AssetKind.INSTANCE)
                            .globalAssetId(id + ":asset").build())
                    .submodels(submodels).build();
        }
    }

    /** {@link #OWN} and {@link #CONTRIBUTED}; handles every {@code urn:test:sm:} id. */
    static final class Submodels implements SubmodelProvider {

        volatile boolean contribute = true;

        @Override
        public boolean handles(String submodelId) {
            return submodelId.startsWith("urn:test:sm:");
        }

        @Override
        public Optional<Submodel> getSubmodel(String submodelId, RequestContext ctx) {
            if (!OWN.equals(submodelId) && !(CONTRIBUTED.equals(submodelId) && contribute)) {
                return Optional.empty();
            }
            return Optional.of(new DefaultSubmodel.Builder().id(submodelId).idShort("Local")
                    .semanticId(new DefaultReference.Builder().type(ReferenceTypes.EXTERNAL_REFERENCE)
                            .keys(List.of(new DefaultKey.Builder().type(KeyTypes.GLOBAL_REFERENCE)
                                    .value("urn:test:semantic:" + submodelId).build())).build())
                    .build());
        }

        @Override
        public List<String> submodelIdsOf(String shellId, RequestContext ctx) {
            return SHELL_A.equals(shellId) && contribute ? List.of(CONTRIBUTED) : List.of();
        }
    }
}
````

`aas.server/aas.server.remote/src/test/java/org/eclipse/slm/aas/server/remote/RegistrySynchronizerTest.java` (new, complete content):

````java
package org.eclipse.slm.aas.server.remote;

import com.github.tomakehurst.wiremock.WireMockServer;
import org.eclipse.digitaltwin.aas4j.v3.model.AssetAdministrationShellDescriptor;
import org.eclipse.digitaltwin.aas4j.v3.model.Endpoint;
import org.eclipse.digitaltwin.aas4j.v3.model.SubmodelDescriptor;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultAssetAdministrationShellDescriptor;
import org.eclipse.slm.aas.clients.shellregistry.AasRegistryClient;
import org.eclipse.slm.aas.clients.submodelregistry.SubmodelRegistryClient;
import org.eclipse.slm.aas.core.id.IdEncoder;
import org.eclipse.slm.aas.core.json.AasJson;
import org.eclipse.slm.aas.core.version.ApiVersion;
import org.eclipse.slm.aas.server.core.endpoint.AasEndpoint;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.net.URI;
import java.util.List;
import java.util.Map;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.delete;
import static com.github.tomakehurst.wiremock.client.WireMock.deleteRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.put;
import static com.github.tomakehurst.wiremock.client.WireMock.putRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.options;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.eclipse.slm.aas.server.remote.LocalProviders.CONTRIBUTED;
import static org.eclipse.slm.aas.server.remote.LocalProviders.OWN;
import static org.eclipse.slm.aas.server.remote.LocalProviders.SHELL_A;
import static org.eclipse.slm.aas.server.remote.LocalProviders.SHELL_B;
import static org.eclipse.slm.aas.server.remote.RemoteFixtures.descriptor;
import static org.eclipse.slm.aas.server.remote.RemoteFixtures.json;

/**
 * {@link RegistrySynchronizer} against WireMock registries ({@code /registry}, {@code /sm-registry}): an endpoint
 * {@code /api/{tenant}} (V3.1) with {@link LocalProviders}, a {@link RemoteSubmodelProvider} and the AAS Service form
 * for {@link LocalProviders#SHELL_A}, external base URL {@code https://app.example/base}.
 */
class RegistrySynchronizerTest {

    private static final URI BASE = URI.create("https://app.example/base");
    private static final Map<String, String> TENANT = Map.of("tenant", "t1");
    private static final String API = BASE + "/api/t1";

    static WireMockServer wireMock;

    private final LocalProviders.Submodels submodels = new LocalProviders.Submodels();

    @BeforeAll
    static void start() {
        wireMock = new WireMockServer(options().dynamicPort());
        wireMock.start();
    }

    @AfterAll
    static void stop() {
        wireMock.stop();
    }

    @BeforeEach
    void reset() {
        wireMock.resetAll();
        wireMock.stubFor(get(urlPathEqualTo(shellDescriptorPath(SHELL_A))).willReturn(aResponse().withStatus(404)));
        wireMock.stubFor(get(urlPathEqualTo(shellDescriptorPath(SHELL_B))).willReturn(aResponse().withStatus(404)));
        wireMock.stubFor(post(urlPathEqualTo("/registry/shell-descriptors")).willReturn(aResponse().withStatus(201)
                .withHeader("Content-Type", "application/json").withBody("{}")));
        wireMock.stubFor(put(urlPathEqualTo(shellDescriptorPath(SHELL_A))).willReturn(aResponse().withStatus(204)));
        wireMock.stubFor(delete(urlPathEqualTo(shellDescriptorPath(SHELL_A))).willReturn(aResponse().withStatus(204)));
        wireMock.stubFor(post(urlPathEqualTo("/sm-registry/submodel-descriptors")).willReturn(aResponse()
                .withStatus(201).withHeader("Content-Type", "application/json").withBody("{}")));
        wireMock.stubFor(delete(urlPathEqualTo(submodelDescriptorPath(OWN))).willReturn(aResponse().withStatus(204)));
        wireMock.stubFor(delete(urlPathEqualTo(submodelDescriptorPath(CONTRIBUTED)))
                .willReturn(aResponse().withStatus(404)));
    }

    private static String shellDescriptorPath(String shellId) {
        return "/registry/shell-descriptors/" + IdEncoder.encode(shellId);
    }

    private static String submodelDescriptorPath(String submodelId) {
        return "/sm-registry/submodel-descriptors/" + IdEncoder.encode(submodelId);
    }

    private AasEndpoint endpoint() {
        var remote = RemoteSubmodelProvider.builder()
                .aasRegistry(AasRegistryClient.builder(wireMock.baseUrl() + "/registry").build()).build();
        return AasEndpoint.builder("/api/{tenant}").apiVersion(ApiVersion.V3_1).shells(new LocalProviders.Shells())
                .submodels(submodels, remote).aasService(SHELL_A).build();
    }

    private RegistrySynchronizer.Builder synchronizer() {
        return RegistrySynchronizer.builder(endpoint()).externalBaseUrl(BASE)
                .aasRegistry(AasRegistryClient.builder(wireMock.baseUrl() + "/registry").build());
    }

    private static AssetAdministrationShellDescriptor sent(String body) throws Exception {
        return AasJson.mapper().readValue(body, AssetAdministrationShellDescriptor.class);
    }

    private static List<String> hrefs(List<Endpoint> endpoints) {
        return endpoints.stream().map(e -> e.get_interface() + " " + e.getProtocolInformation().getHref()).toList();
    }

    @Test
    void registersTheShellWithItsLocalSubmodels() throws Exception {
        assertThat(synchronizer().build().register(SHELL_A, TENANT)).isTrue();

        var posted = wireMock.findAll(postRequestedFor(urlPathEqualTo("/registry/shell-descriptors")));
        assertThat(posted).hasSize(1);
        var descriptor = sent(posted.get(0).getBodyAsString());
        assertThat(descriptor.getId()).isEqualTo(SHELL_A);
        assertThat(descriptor.getGlobalAssetId()).isEqualTo(SHELL_A + ":asset");
        assertThat(hrefs(descriptor.getEndpoints())).containsExactly(
                "AAS-3.1 " + API + "/shells/" + IdEncoder.encode(SHELL_A), "AAS-3.1 " + API + "/aas");
        assertThat(descriptor.getEndpoints().get(0).getProtocolInformation().getEndpointProtocol())
                .isEqualTo("HTTPS");
        assertThat(descriptor.getEndpoints().get(0).getProtocolInformation().getEndpointProtocolVersion())
                .containsExactly("1.1");
        assertThat(descriptor.getSubmodelDescriptors()).extracting(SubmodelDescriptor::getId)
                .containsExactly(OWN, CONTRIBUTED);
        var own = descriptor.getSubmodelDescriptors().get(0);
        assertThat(hrefs(own.getEndpoints())).containsExactly("SUBMODEL-3.1 " + API + "/submodels/"
                + IdEncoder.encode(OWN), "SUBMODEL-3.1 " + API + "/shells/" + IdEncoder.encode(SHELL_A)
                + "/submodels/" + IdEncoder.encode(OWN));
        assertThat(own.getSemanticId().getKeys().get(0).getValue()).isEqualTo("urn:test:semantic:" + OWN);

        assertThat(synchronizer().build().register("urn:test:shell:missing", TENANT)).isFalse();
        assertThatThrownBy(() -> synchronizer().build().register(SHELL_A))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void keepsTheSubmodelDescriptorsOfOtherServersOnUpdate() throws Exception {
        var existing = new DefaultAssetAdministrationShellDescriptor.Builder().id(SHELL_A).submodelDescriptors(List.of(
                descriptor("urn:remote:foreign", "http://other.example/submodels/eA"),
                descriptor("urn:test:sm:stale", API + "/submodels/c3RhbGU"))).build();
        wireMock.stubFor(get(urlPathEqualTo(shellDescriptorPath(SHELL_A))).willReturn(okJson(json(existing))));

        synchronizer().build().register(SHELL_A, TENANT);

        var put = wireMock.findAll(putRequestedFor(urlPathEqualTo(shellDescriptorPath(SHELL_A))));
        assertThat(put).hasSize(1);
        assertThat(sent(put.get(0).getBodyAsString()).getSubmodelDescriptors()).extracting(SubmodelDescriptor::getId)
                .containsExactly(OWN, CONTRIBUTED, "urn:remote:foreign");
    }

    @Test
    void registersAllListedShellsCountsFailuresAndUnregistersThem() {
        wireMock.stubFor(get(urlPathEqualTo(shellDescriptorPath(SHELL_B))).willReturn(aResponse().withStatus(500)));
        var sync = synchronizer().build();

        assertThat(sync.registerAll(TENANT)).isEqualTo(new SyncResult(1, 1));
        assertThat(sync.registeredShellIds()).containsExactly(SHELL_A);
        assertThat(sync.synchronize()).isEqualTo(new SyncResult(1, 0));
        assertThat(sync.unregisterAll()).isEqualTo(new SyncResult(1, 0));
        wireMock.verify(deleteRequestedFor(urlPathEqualTo(shellDescriptorPath(SHELL_A))));
        assertThat(sync.registeredShellIds()).isEmpty();
    }

    @Test
    void registersTheSubmodelsInTheSubmodelRegistryAndRemovesThoseThatAreGone() {
        var sync = synchronizer()
                .submodelRegistry(SubmodelRegistryClient.builder(wireMock.baseUrl() + "/sm-registry").build()).build();
        sync.register(SHELL_A, TENANT);
        wireMock.verify(2, postRequestedFor(urlPathEqualTo("/sm-registry/submodel-descriptors")));

        submodels.contribute = false;
        sync.register(SHELL_A, TENANT);
        wireMock.verify(deleteRequestedFor(urlPathEqualTo(submodelDescriptorPath(CONTRIBUTED))));

        sync.unregister(SHELL_A, TENANT);
        wireMock.verify(deleteRequestedFor(urlPathEqualTo(submodelDescriptorPath(OWN))));
        wireMock.stubFor(delete(urlPathEqualTo(shellDescriptorPath(SHELL_A))).willReturn(aResponse().withStatus(500)));
        assertThatThrownBy(() -> sync.unregister(SHELL_A, TENANT)).isInstanceOf(RemoteAccessException.class)
                .hasMessageStartingWith("Could not unregister shell '" + SHELL_A + "' from the AAS Registry");
    }

    @Test
    void needsARegistryAndAnExternalBaseUrl() {
        assertThatThrownBy(() -> RegistrySynchronizer.builder(endpoint()).externalBaseUrl(BASE).build())
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("AAS Registry");
        assertThatThrownBy(() -> RegistrySynchronizer.builder(endpoint())
                .aasRegistry(AasRegistryClient.builder(wireMock.baseUrl()).build()).build())
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("external base URL");
        assertThatThrownBy(() -> synchronizer().externalBaseUrl(URI.create("/relative")))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
````

- [ ] **Step 2: Run the tests to see them fail**

```bash
mvn -B verify -Dgpg.skip=true -pl aas.server/aas.server.remote -am \
    -Dtest='org.eclipse.slm.aas.server.remote.**' -Dsurefire.failIfNoSpecifiedTests=false \
    2>&1 | grep -E 'Tests run: [0-9]+, Failures: [0-9]+, Errors: [0-9]+, Skipped: [0-9]+$|BUILD|ERROR.*\.java'
```

Expected: `BUILD FAILURE`, compilation errors in `RegistrySynchronizerTest` (`RegistrySynchronizer`, `SyncResult`).

- [ ] **Step 3: Implement**

Apply the patches with `git apply` (or make the same edits by hand: they are exact) and create the new files exactly as shown.

`aas.server/aas.server.remote/src/main/java/org/eclipse/slm/aas/server/remote/RegistrySynchronizer.java` (new, complete content):

````java
package org.eclipse.slm.aas.server.remote;

import org.eclipse.digitaltwin.aas4j.v3.model.AssetAdministrationShell;
import org.eclipse.digitaltwin.aas4j.v3.model.AssetAdministrationShellDescriptor;
import org.eclipse.digitaltwin.aas4j.v3.model.Key;
import org.eclipse.digitaltwin.aas4j.v3.model.KeyTypes;
import org.eclipse.digitaltwin.aas4j.v3.model.Reference;
import org.eclipse.digitaltwin.aas4j.v3.model.SubmodelDescriptor;
import org.eclipse.slm.aas.clients.core.error.ConflictException;
import org.eclipse.slm.aas.clients.shellregistry.AasRegistryClient;
import org.eclipse.slm.aas.clients.submodelregistry.SubmodelRegistryClient;
import org.eclipse.slm.aas.core.paging.PageRequest;
import org.eclipse.slm.aas.server.core.endpoint.AasEndpoint;
import org.eclipse.slm.aas.server.core.provider.RequestContext;
import org.eclipse.slm.aas.server.core.provider.ShellFilter;
import org.eclipse.slm.aas.server.core.provider.ShellProvider;
import org.eclipse.slm.aas.server.core.provider.SubmodelProvider;
import org.eclipse.slm.aas.server.remote.internal.Descriptors;
import org.eclipse.slm.aas.server.remote.internal.RemoteErrors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.net.URI;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

/**
 * Registers the shells of an {@link AasEndpoint} with their submodels as descriptors in an AAS Registry (and, if
 * set, the submodels in a Submodel Registry), so that other servers and clients find them.
 *
 * <pre>{@code
 * var sync = RegistrySynchronizer.builder(resourcesEndpoint)
 *         .aasRegistry(AasRegistryClient.builder("http://registry:8080").build())
 *         .externalBaseUrl(URI.create("https://slm.example.com/resource-management"))
 *         .build();
 * sync.registerAll();                            // listable shells, e.g. at startup
 * sync.register("Resource_" + id);               // after creating a resource
 * sync.unregister("Resource_" + id);             // after deleting it
 * }</pre>
 *
 * <p><b>Descriptors.</b> A shell descriptor has the shell's id, idShort, description, display name, administration
 * and asset information, and an endpoint per form in which the endpoint serves it: {@code …/shells/{id}} (AAS
 * Repository) and {@code …/aas} (AAS Service form), each with the interface {@code AAS-<version>} of the endpoint's
 * API version. Its submodel descriptors are those of the submodels the shell references (its own references and
 * those the submodel providers contribute through {@code submodelIdsOf}) that a local provider of the endpoint serves;
 * submodels of a {@link RemoteSubmodelProvider} and references no provider handles are left out, as are submodels
 * the provider does not find. A submodel descriptor has id, idShort, semanticId, supplemental semanticIds,
 * description, display name and administration, and the endpoints {@code …/submodels/{id}} and the superpath
 * ({@code …/shells/{aasId}/submodels/{id}}, or {@code …/aas/submodels/{id}}), interface {@code SUBMODEL-<version>}.
 * The URLs are built with the external base URL ({@link Builder#externalBaseUrl}, else the endpoint's own).
 *
 * <p><b>Submodel descriptors of others are kept.</b> Other servers may add submodel descriptors to the shell's
 * descriptor (that is what {@link RemoteSubmodelProvider} reads). An update therefore reads the registered
 * descriptor and keeps every submodel descriptor that does not point below this endpoint's URL; those that do and
 * that the shell no longer has are removed. Read and write are not atomic: a descriptor another server adds in
 * between is lost until it registers again. {@link #unregister} deletes the whole shell descriptor, theirs included.
 *
 * <p><b>Providers</b> are called like on a request without caller: the {@link RequestContext} has the endpoint's API
 * version, the external base URL and the given path variables, no principal, and the bearer token of
 * {@link Builder#bearerToken} if set (for providers that call other services).
 *
 * <p><b>Failures.</b> {@link #register} and {@link #unregister} throw: a registry failure as
 * {@link RemoteAccessException}, a provider failure as it is. {@link #registerAll}, {@link #synchronize} and
 * {@link #unregisterAll} log each failing shell and count it in the {@link SyncResult}; nothing is retried here (the
 * Spring auto-configuration retries). Thread-safe.
 */
public final class RegistrySynchronizer {

    private static final Logger LOG = LoggerFactory.getLogger(RegistrySynchronizer.class);

    private record Registration(String shellId, Map<String, String> pathVariables) {
    }

    private final AasEndpoint endpoint;
    private final AasRegistryClient aasRegistry;
    private final SubmodelRegistryClient submodelRegistry;
    private final URI externalBaseUrl;
    private final Supplier<String> bearerToken;
    private final ConcurrentHashMap<Registration, Set<String>> registered = new ConcurrentHashMap<>();

    private RegistrySynchronizer(Builder builder) {
        this.endpoint = builder.endpoint;
        this.aasRegistry = builder.aasRegistry;
        this.submodelRegistry = builder.submodelRegistry;
        this.externalBaseUrl = builder.externalBaseUrl;
        this.bearerToken = builder.bearerToken;
    }

    /** Starts a synchronizer for the endpoint. */
    public static Builder builder(AasEndpoint endpoint) {
        return new Builder(Objects.requireNonNull(endpoint, "endpoint"));
    }

    /** The endpoint whose shells are registered. */
    public AasEndpoint endpoint() {
        return endpoint;
    }

    /** The application root used in the descriptors' URLs. */
    public URI externalBaseUrl() {
        return externalBaseUrl;
    }

    /** {@link #register(String, Map)} for an endpoint without base path variables. */
    public boolean register(String shellId) {
        return register(shellId, Map.of());
    }

    /**
     * Creates or updates the descriptor of the shell (and of its submodels in the Submodel Registry, if set).
     *
     * @param pathVariables the values of the base path's variables under which the shell is served
     * @return {@code false} if no provider has the shell; a descriptor this synchronizer registered for it before is
     *         then removed
     * @throws IllegalArgumentException if a path variable is missing
     * @throws RemoteAccessException    if a registry fails
     */
    public boolean register(String shellId, Map<String, String> pathVariables) {
        Objects.requireNonNull(shellId, "shellId");
        var key = new Registration(shellId, Map.copyOf(pathVariables));
        var ctx = context(key.pathVariables());
        var shell = shellProvider(shellId).flatMap(p -> p.getShell(shellId, ctx));
        if (shell.isEmpty()) {
            if (registered.containsKey(key)) {
                unregister(shellId, key.pathVariables());
            }
            return false;
        }
        var submodels = submodelDescriptors(shell.get(), ctx);
        var descriptor = Descriptors.shell(endpoint, shell.get(), submodels, ctx);
        var ownPrefix = endpoint.serviceUrl(externalBaseUrl, key.pathVariables()) + "/";
        registry("register shell '" + shellId + "' in the AAS Registry", () -> upsert(descriptor, ownPrefix));
        var ids = new LinkedHashSet<String>();
        submodels.forEach(s -> ids.add(s.getId()));
        if (submodelRegistry != null) {
            for (var submodel : submodels) {
                registry("register submodel '" + submodel.getId() + "' in the Submodel Registry",
                        () -> submodelRegistry.upsertSubmodelDescriptor(submodel));
            }
            var previous = registered.getOrDefault(key, Set.of());
            previous.stream().filter(id -> !ids.contains(id)).forEach(this::deleteSubmodelDescriptor);
        }
        registered.put(key, Set.copyOf(ids));
        LOG.debug("Registered shell '{}' with {} submodel descriptors", shellId, ids.size());
        return true;
    }

    /** {@link #unregister(String, Map)} for an endpoint without base path variables. */
    public void unregister(String shellId) {
        unregister(shellId, Map.of());
    }

    /**
     * Deletes the shell's descriptor (with all its submodel descriptors, also those of other servers) and the
     * submodel descriptors this synchronizer registered for it in the Submodel Registry. Descriptors that do not
     * exist are ignored.
     *
     * @throws RemoteAccessException if a registry fails
     */
    public void unregister(String shellId, Map<String, String> pathVariables) {
        Objects.requireNonNull(shellId, "shellId");
        var key = new Registration(shellId, Map.copyOf(pathVariables));
        registry("unregister shell '" + shellId + "' from the AAS Registry", () -> {
            try {
                aasRegistry.deleteShellDescriptor(shellId);
            } catch (RuntimeException e) {
                if (!RemoteErrors.isNotFound(e)) {
                    throw e;
                }
            }
            return null;
        });
        var ids = registered.remove(key);
        if (ids != null && submodelRegistry != null) {
            ids.forEach(this::deleteSubmodelDescriptor);
        }
    }

    /** {@link #registerAll(Map)} for an endpoint without base path variables. */
    public SyncResult registerAll() {
        return registerAll(Map.of());
    }

    /**
     * Registers every shell the endpoint lists ({@code ShellProvider.listShells} of all its shell providers, all
     * pages) and its AAS Service shell, for these path variables. Failures are logged and counted.
     */
    public SyncResult registerAll(Map<String, String> pathVariables) {
        return registerAll(Map.copyOf(pathVariables), new HashSet<>());
    }

    private SyncResult registerAll(Map<String, String> pathVariables, Set<Registration> done) {
        var ctx = context(pathVariables);
        var ids = new LinkedHashSet<String>();
        var failed = 0;
        if (endpoint.servesShellRepository()) {
            for (var provider : endpoint.shellProviders()) {
                try {
                    ids.addAll(listAll(provider, ctx));
                } catch (RuntimeException e) {
                    failed++;
                    LOG.warn("Listing the shells of {} for the registry failed", provider, e);
                }
            }
        }
        try {
            endpoint.aasServiceShellId(ctx).ifPresent(ids::add);
        } catch (RuntimeException e) {
            failed++;
            LOG.warn("The AAS Service shell id of {} failed for {}", endpoint, pathVariables, e);
        }
        var succeeded = 0;
        for (var id : ids) {
            done.add(new Registration(id, pathVariables));
            try {
                if (register(id, pathVariables)) {
                    succeeded++;
                }
            } catch (RuntimeException e) {
                failed++;
                LOG.warn("Registering shell '{}' failed", id, e);
            }
        }
        return new SyncResult(succeeded, failed);
    }

    /**
     * Registers everything again: {@link #registerAll()} if the base path has no variables, then every other shell
     * registered before through {@link #register(String, Map)} (to repair a registry that lost its data, and to
     * remove the descriptors of shells that no longer exist). Failures are logged and counted.
     */
    public SyncResult synchronize() {
        var done = new HashSet<Registration>();
        var result = endpoint.basePath().variableNames().isEmpty() ? registerAll(Map.of(), done)
                : new SyncResult(0, 0);
        var succeeded = 0;
        var failed = 0;
        for (var registration : new ArrayList<>(registered.keySet())) {
            if (!done.add(registration)) {
                continue;
            }
            try {
                if (register(registration.shellId(), registration.pathVariables())) {
                    succeeded++;
                }
            } catch (RuntimeException e) {
                failed++;
                LOG.warn("Registering shell '{}' again failed", registration.shellId(), e);
            }
        }
        return result.plus(new SyncResult(succeeded, failed));
    }

    /** Unregisters every shell this synchronizer registered, e.g. on shutdown. Failures are logged and counted. */
    public SyncResult unregisterAll() {
        var succeeded = 0;
        var failed = 0;
        for (var registration : new ArrayList<>(registered.keySet())) {
            try {
                unregister(registration.shellId(), registration.pathVariables());
                succeeded++;
            } catch (RuntimeException e) {
                failed++;
                LOG.warn("Unregistering shell '{}' failed", registration.shellId(), e);
            }
        }
        return new SyncResult(succeeded, failed);
    }

    /** The ids of the shells currently registered by this synchronizer. */
    public Set<String> registeredShellIds() {
        var ids = new LinkedHashSet<String>();
        registered.keySet().forEach(r -> ids.add(r.shellId()));
        return Set.copyOf(ids);
    }

    private RequestContext context(Map<String, String> pathVariables) {
        return RequestContext.builder().apiVersion(endpoint.apiVersion()).externalBaseUrl(externalBaseUrl)
                .pathVariables(pathVariables).bearerToken(bearerToken == null ? null : bearerToken.get()).build();
    }

    private Optional<ShellProvider> shellProvider(String shellId) {
        return endpoint.shellProviders().stream().filter(p -> p.handles(shellId)).findFirst();
    }

    private static List<String> listAll(ShellProvider provider, RequestContext ctx) {
        var ids = new ArrayList<String>();
        var request = PageRequest.unpaged();
        var cursors = new HashSet<String>();
        while (true) {
            var page = provider.listShells(ShellFilter.none(), request, ctx);
            page.items().stream().map(AssetAdministrationShell::getId).filter(Objects::nonNull).forEach(ids::add);
            var next = page.nextCursor();
            if (next.isEmpty()) {
                return ids;
            }
            if (!cursors.add(next.get())) {
                throw new IllegalStateException(provider + " returned the cursor '" + next.get() + "' twice");
            }
            request = request.withCursor(next.get());
        }
    }

    /** The descriptors of the submodels the shell references and a local provider serves. */
    private List<SubmodelDescriptor> submodelDescriptors(AssetAdministrationShell shell, RequestContext ctx) {
        var ids = new LinkedHashSet<String>();
        if (shell.getSubmodels() != null) {
            shell.getSubmodels().stream().map(RegistrySynchronizer::submodelId).flatMap(Optional::stream)
                    .forEach(ids::add);
        }
        for (var provider : endpoint.submodelProviders()) {
            if (!(provider instanceof RemoteSubmodelProvider)) {
                ids.addAll(provider.submodelIdsOf(shell.getId(), ctx));
            }
        }
        var descriptors = new ArrayList<SubmodelDescriptor>();
        for (var id : ids) {
            local(id).flatMap(p -> p.getSubmodel(id, ctx))
                    .ifPresent(s -> descriptors.add(Descriptors.submodel(endpoint, s, shell.getId(), ctx)));
        }
        return descriptors;
    }

    /** The provider that serves the id, unless it is a remote one. */
    private Optional<SubmodelProvider> local(String submodelId) {
        return endpoint.submodelProviders().stream().filter(p -> p.handles(submodelId)).findFirst()
                .filter(p -> !(p instanceof RemoteSubmodelProvider));
    }

    private static Optional<String> submodelId(Reference reference) {
        if (reference == null || reference.getKeys() == null) {
            return Optional.empty();
        }
        return reference.getKeys().stream().filter(k -> k != null && k.getType() == KeyTypes.SUBMODEL)
                .map(Key::getValue).filter(Objects::nonNull).findFirst();
    }

    /** Creates the descriptor, or replaces it keeping the submodel descriptors that do not point below us. */
    private Void upsert(AssetAdministrationShellDescriptor descriptor, String ownPrefix) {
        var existing = aasRegistry.findShellDescriptor(descriptor.getId());
        if (existing.isEmpty()) {
            try {
                aasRegistry.postShellDescriptor(descriptor);
                return null;
            } catch (ConflictException e) {
                existing = aasRegistry.findShellDescriptor(descriptor.getId());
            }
        }
        var ours = new HashSet<String>();
        descriptor.getSubmodelDescriptors().forEach(s -> ours.add(s.getId()));
        var merged = new ArrayList<>(descriptor.getSubmodelDescriptors());
        existing.map(AssetAdministrationShellDescriptor::getSubmodelDescriptors).orElse(List.of()).stream()
                .filter(s -> s != null && !ours.contains(s.getId()) && !Descriptors.pointsAt(s, ownPrefix))
                .forEach(merged::add);
        descriptor.setSubmodelDescriptors(merged);
        aasRegistry.putShellDescriptor(descriptor);
        return null;
    }

    private void deleteSubmodelDescriptor(String submodelId) {
        registry("unregister submodel '" + submodelId + "' from the Submodel Registry", () -> {
            try {
                submodelRegistry.deleteSubmodelDescriptor(submodelId);
            } catch (RuntimeException e) {
                if (!RemoteErrors.isNotFound(e)) {
                    throw e;
                }
            }
            return null;
        });
    }

    private static <T> T registry(String what, Supplier<T> call) {
        try {
            return call.get();
        } catch (RuntimeException e) {
            throw new RemoteAccessException("Could not " + what + ": " + e.getMessage(), e);
        }
    }

    @Override
    public String toString() {
        return "RegistrySynchronizer[" + endpoint + ", externalBaseUrl=" + externalBaseUrl + "]";
    }

    /** Builder of {@link RegistrySynchronizer}; the AAS Registry and an external base URL are required. */
    public static final class Builder {

        private final AasEndpoint endpoint;
        private AasRegistryClient aasRegistry;
        private SubmodelRegistryClient submodelRegistry;
        private URI externalBaseUrl;
        private Supplier<String> bearerToken;

        private Builder(AasEndpoint endpoint) {
            this.endpoint = endpoint;
            this.externalBaseUrl = endpoint.externalBaseUrl().orElse(null);
        }

        /** The AAS Registry for the shell descriptors (with their submodel descriptors). */
        public Builder aasRegistry(AasRegistryClient aasRegistry) {
            this.aasRegistry = Objects.requireNonNull(aasRegistry, "aasRegistry");
            return this;
        }

        /** Optional: a Submodel Registry that gets the submodel descriptors too. */
        public Builder submodelRegistry(SubmodelRegistryClient submodelRegistry) {
            this.submodelRegistry = Objects.requireNonNull(submodelRegistry, "submodelRegistry");
            return this;
        }

        /**
         * The application root as clients see it, e.g. {@code https://slm.example.com/resource-management}; default
         * the endpoint's {@code externalBaseUrl}. There is no request to derive it from, so one of the two is
         * required.
         */
        public Builder externalBaseUrl(URI externalBaseUrl) {
            Objects.requireNonNull(externalBaseUrl, "externalBaseUrl");
            if (!externalBaseUrl.isAbsolute() || externalBaseUrl.getRawQuery() != null
                    || externalBaseUrl.getRawFragment() != null) {
                throw new IllegalArgumentException("externalBaseUrl must be absolute, without query and fragment: "
                        + externalBaseUrl);
            }
            this.externalBaseUrl = externalBaseUrl;
            return this;
        }

        /** A bearer token for the providers' {@link RequestContext}, fetched for every registration. */
        public Builder bearerToken(Supplier<String> bearerToken) {
            this.bearerToken = Objects.requireNonNull(bearerToken, "bearerToken");
            return this;
        }

        /**
         * @throws IllegalStateException if the AAS Registry or the external base URL is missing
         */
        public RegistrySynchronizer build() {
            if (aasRegistry == null) {
                throw new IllegalStateException("A RegistrySynchronizer needs an AAS Registry");
            }
            if (externalBaseUrl == null) {
                throw new IllegalStateException("A RegistrySynchronizer needs an external base URL: set it on the "
                        + "synchronizer or on the endpoint " + endpoint);
            }
            return new RegistrySynchronizer(this);
        }
    }
}
````

`aas.server/aas.server.remote/src/main/java/org/eclipse/slm/aas/server/remote/SyncResult.java` (new, complete content):

````java
package org.eclipse.slm.aas.server.remote;

/**
 * The outcome of a synchronization with the registries: how many shells were registered (or unregistered) and how
 * many failed (each failure is logged). Immutable.
 */
public final class SyncResult {

    private final int succeeded;
    private final int failed;

    public SyncResult(int succeeded, int failed) {
        if (succeeded < 0 || failed < 0) {
            throw new IllegalArgumentException("Counts must not be negative: " + succeeded + ", " + failed);
        }
        this.succeeded = succeeded;
        this.failed = failed;
    }

    /** The shells registered or unregistered. */
    public int succeeded() {
        return succeeded;
    }

    /** The shells whose registration or unregistration failed. */
    public int failed() {
        return failed;
    }

    /** Whether nothing failed. */
    public boolean isComplete() {
        return failed == 0;
    }

    /** The sum of this and {@code other}. */
    public SyncResult plus(SyncResult other) {
        return new SyncResult(succeeded + other.succeeded, failed + other.failed);
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof SyncResult other && succeeded == other.succeeded && failed == other.failed;
    }

    @Override
    public int hashCode() {
        return 31 * succeeded + failed;
    }

    @Override
    public String toString() {
        return "SyncResult[succeeded=" + succeeded + ", failed=" + failed + "]";
    }
}
````

`aas.server/aas.server.remote/src/main/java/org/eclipse/slm/aas/server/remote/internal/Descriptors.java` (new, complete content):

````java
package org.eclipse.slm.aas.server.remote.internal;

import org.eclipse.digitaltwin.aas4j.v3.model.AssetAdministrationShell;
import org.eclipse.digitaltwin.aas4j.v3.model.AssetAdministrationShellDescriptor;
import org.eclipse.digitaltwin.aas4j.v3.model.Endpoint;
import org.eclipse.digitaltwin.aas4j.v3.model.Submodel;
import org.eclipse.digitaltwin.aas4j.v3.model.SubmodelDescriptor;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultAssetAdministrationShellDescriptor;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultEndpoint;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultProtocolInformation;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultSubmodelDescriptor;
import org.eclipse.slm.aas.core.version.ApiVersion;
import org.eclipse.slm.aas.server.core.endpoint.AasEndpoint;
import org.eclipse.slm.aas.server.core.provider.RequestContext;

import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

/**
 * Builds the registry descriptors of an endpoint's shells and submodels: the ids and the descriptive attributes of
 * the model objects, and endpoints with the URLs of {@link AasEndpoint} and an interface of the endpoint's API
 * version ({@code AAS-3.0}, {@code SUBMODEL-3.2}, ...).
 *
 * <p>Internal: not API.
 */
public final class Descriptors {

    private Descriptors() {
    }

    /**
     * The descriptor of a shell, with the given submodel descriptors. Endpoints: the AAS Repository URL of the shell
     * ({@code …/shells/{id}}) if the endpoint serves the AAS Repository, and the AAS Service URL ({@code …/aas}) if
     * the shell is the endpoint's AAS Service shell for the context's path variables.
     */
    public static AssetAdministrationShellDescriptor shell(AasEndpoint endpoint, AssetAdministrationShell shell,
                                                           List<SubmodelDescriptor> submodels, RequestContext ctx) {
        var endpoints = new ArrayList<Endpoint>();
        var aas = interfaceName("AAS", endpoint.apiVersion());
        if (endpoint.servesShellRepository()) {
            endpoints.add(endpoint(aas, endpoint.shellUrl(ctx, shell.getId())));
        }
        if (isAasServiceShell(endpoint, shell.getId(), ctx)) {
            endpoints.add(endpoint(aas, endpoint.aasServiceUrl(ctx)));
        }
        var builder = new DefaultAssetAdministrationShellDescriptor.Builder().id(shell.getId())
                .idShort(shell.getIdShort()).description(shell.getDescription()).displayName(shell.getDisplayName())
                .administration(shell.getAdministration()).endpoints(endpoints)
                .submodelDescriptors(new ArrayList<>(submodels));
        var asset = shell.getAssetInformation();
        if (asset != null) {
            builder.assetKind(asset.getAssetKind()).globalAssetId(asset.getGlobalAssetId())
                    .assetType(asset.getAssetType()).specificAssetIds(asset.getSpecificAssetIds());
        }
        return builder.build();
    }

    /**
     * The descriptor of a submodel. Endpoints: its Submodel Repository URL ({@code …/submodels/{id}}) and, if
     * {@code shellId} is given, the superpath below the shell ({@code …/shells/{aasId}/submodels/{id}}, or
     * {@code …/aas/submodels/{id}} for the AAS Service shell of an endpoint without AAS Repository).
     */
    public static SubmodelDescriptor submodel(AasEndpoint endpoint, Submodel submodel, String shellId,
                                              RequestContext ctx) {
        var name = interfaceName("SUBMODEL", endpoint.apiVersion());
        var endpoints = new ArrayList<Endpoint>();
        endpoints.add(endpoint(name, endpoint.submodelUrl(ctx, submodel.getId())));
        if (shellId != null) {
            if (endpoint.servesShellRepository()) {
                endpoints.add(endpoint(name, endpoint.superpathSubmodelUrl(ctx, shellId, submodel.getId())));
            } else if (isAasServiceShell(endpoint, shellId, ctx)) {
                endpoints.add(endpoint(name, endpoint.aasServiceSubmodelUrl(ctx, submodel.getId())));
            }
        }
        return new DefaultSubmodelDescriptor.Builder().id(submodel.getId()).idShort(submodel.getIdShort())
                .description(submodel.getDescription()).displayName(submodel.getDisplayName())
                .administration(submodel.getAdministration()).semanticId(submodel.getSemanticId())
                .supplementalSemanticIds(submodel.getSupplementalSemanticIds()).endpoints(endpoints).build();
    }

    /** {@code AAS-3.0}, {@code SUBMODEL-3.2}: the interface names of the specification for the API version. */
    public static String interfaceName(String api, ApiVersion version) {
        return api + "-" + version.major() + "." + version.minor();
    }

    /** Whether any endpoint of the descriptor has an {@code href} starting with {@code prefix}. */
    public static boolean pointsAt(SubmodelDescriptor descriptor, String prefix) {
        return descriptor.getEndpoints() != null && descriptor.getEndpoints().stream()
                .filter(Objects::nonNull).map(Endpoint::getProtocolInformation).filter(Objects::nonNull)
                .anyMatch(p -> p.getHref() != null && p.getHref().startsWith(prefix));
    }

    private static boolean isAasServiceShell(AasEndpoint endpoint, String shellId, RequestContext ctx) {
        return endpoint.aasServiceShellId(ctx).filter(shellId::equals).isPresent();
    }

    private static Endpoint endpoint(String interfaceName, String href) {
        var scheme = URI.create(href).getScheme().toUpperCase(Locale.ROOT);
        return new DefaultEndpoint.Builder()._interface(interfaceName)
                .protocolInformation(new DefaultProtocolInformation.Builder().href(href).endpointProtocol(scheme)
                        .endpointProtocolVersion(List.of("1.1")).build())
                .build();
    }
}
````

- [ ] **Step 4: Run the tests**

```bash
mvn -B verify -Dgpg.skip=true -pl aas.server/aas.server.remote -am \
    -Dtest='org.eclipse.slm.aas.server.remote.**' -Dsurefire.failIfNoSpecifiedTests=false \
    2>&1 | grep -E 'Tests run: [0-9]+, Failures: [0-9]+, Errors: [0-9]+, Skipped: [0-9]+$|BUILD|ERROR.*\.java'
```

Expected: `Tests run: 27, Failures: 0, Errors: 0, Skipped: 0`, then `BUILD SUCCESS` (the logged `WARN … Registering shell 'urn:test:shell:b' failed` with a stack trace is expected).

- [ ] **Step 5: Commit**

Line-length check first (prints nothing):

```bash
git add -N aas.server && git diff HEAD -U0 -- '*.java' | grep '^+' | awk 'length > 121'
```

```bash
git add aas.server/aas.server.remote/src/main/java/org/eclipse/slm/aas/server/remote/RegistrySynchronizer.java \
        aas.server/aas.server.remote/src/main/java/org/eclipse/slm/aas/server/remote/SyncResult.java \
        aas.server/aas.server.remote/src/main/java/org/eclipse/slm/aas/server/remote/internal/Descriptors.java \
        aas.server/aas.server.remote/src/test/java/org/eclipse/slm/aas/server/remote/LocalProviders.java \
        aas.server/aas.server.remote/src/test/java/org/eclipse/slm/aas/server/remote/RegistrySynchronizerTest.java
git commit -m "feat(remote): Register an endpoint's shells and submodels in the registries with RegistrySynchronizer"
```

### Task 6: Spring lifecycle of the synchronizers

Decision 11: `RegistrySynchronizationAutoConfiguration` (listed in `AutoConfiguration.imports`, active with `RegistrySynchronizer` beans unless `aas.server.registry.enabled=false`) runs them with `RegistrySynchronizationLifecycle`: synchronize at startup on a daemon thread, retry with doubling delay until complete, optional periodic synchronization, optional unregistration on shutdown. `RegistrySynchronizationProperties` binds `aas.server.registry.*`. The test uses `ApplicationContextRunner`, a WireMock registry that fails once (scenario) and `TestEndpoints.local()`.

**Files:**
- Create: `aas.server/aas.server.remote/src/main/java/org/eclipse/slm/aas/server/remote/spring/RegistrySynchronizationAutoConfiguration.java`
- Create: `aas.server/aas.server.remote/src/main/java/org/eclipse/slm/aas/server/remote/spring/RegistrySynchronizationLifecycle.java`
- Create: `aas.server/aas.server.remote/src/main/java/org/eclipse/slm/aas/server/remote/spring/RegistrySynchronizationProperties.java`
- Create: `aas.server/aas.server.remote/src/main/resources/META-INF/spring/org.springframework.boot.autoconfigure.AutoConfiguration.imports`
- Create (test): `aas.server/aas.server.remote/src/test/java/org/eclipse/slm/aas/server/remote/TestEndpoints.java`
- Create (test): `aas.server/aas.server.remote/src/test/java/org/eclipse/slm/aas/server/remote/spring/RegistrySynchronizationAutoConfigurationTest.java`

- [ ] **Step 1: Write the failing tests**

Apply the patches with `git apply` (or make the same edits by hand: they are exact) and create the new files exactly as shown.

`aas.server/aas.server.remote/src/test/java/org/eclipse/slm/aas/server/remote/TestEndpoints.java` (new, complete content):

````java
package org.eclipse.slm.aas.server.remote;

import org.eclipse.slm.aas.core.version.ApiVersion;
import org.eclipse.slm.aas.server.core.endpoint.AasEndpoint;

/** Endpoints over {@link LocalProviders} for tests outside this package. */
public final class TestEndpoints {

    public static final String SHELL_A = LocalProviders.SHELL_A;
    public static final String SHELL_B = LocalProviders.SHELL_B;

    private TestEndpoints() {
    }

    /** {@code /api} (V3.0) with the local shells and submodels, no remote provider. */
    public static AasEndpoint local() {
        return AasEndpoint.builder("/api").apiVersion(ApiVersion.V3_0).shells(new LocalProviders.Shells())
                .submodels(new LocalProviders.Submodels()).build();
    }
}
````

`aas.server/aas.server.remote/src/test/java/org/eclipse/slm/aas/server/remote/spring/RegistrySynchronizationAutoConfigurationTest.java` (new, complete content):

````java
package org.eclipse.slm.aas.server.remote.spring;

import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.stubbing.Scenario;
import org.eclipse.slm.aas.clients.shellregistry.AasRegistryClient;
import org.eclipse.slm.aas.core.id.IdEncoder;
import org.eclipse.slm.aas.server.core.endpoint.AasEndpoint;
import org.eclipse.slm.aas.server.remote.RegistrySynchronizer;
import org.eclipse.slm.aas.server.remote.TestEndpoints;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.context.annotation.ImportCandidates;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.net.URI;
import java.time.Duration;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.delete;
import static com.github.tomakehurst.wiremock.client.WireMock.deleteRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.options;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

/**
 * {@link RegistrySynchronizationAutoConfiguration} with a {@link RegistrySynchronizer} bean over
 * {@link TestEndpoints#local()} and a WireMock AAS Registry.
 */
class RegistrySynchronizationAutoConfigurationTest {

    static WireMockServer wireMock;

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(RegistrySynchronizationAutoConfiguration.class))
            .withPropertyValues("aas.server.registry.retry-delay=100ms");

    @Configuration(proxyBeanMethods = false)
    static class Synchronizers {
        @Bean
        AasEndpoint endpoint() {
            return TestEndpoints.local();
        }

        @Bean
        RegistrySynchronizer synchronizer(AasEndpoint endpoint) {
            return RegistrySynchronizer.builder(endpoint).externalBaseUrl(URI.create("https://app.example"))
                    .aasRegistry(AasRegistryClient.builder(wireMock.baseUrl()).build()).build();
        }
    }

    @BeforeAll
    static void start() {
        wireMock = new WireMockServer(options().dynamicPort());
        wireMock.start();
    }

    @AfterAll
    static void stop() {
        wireMock.stop();
    }

    @BeforeEach
    void reset() {
        wireMock.resetAll();
        wireMock.stubFor(get(urlPathEqualTo(path(TestEndpoints.SHELL_B))).willReturn(aResponse().withStatus(404)));
        wireMock.stubFor(post(urlPathEqualTo("/shell-descriptors")).willReturn(aResponse().withStatus(201)
                .withHeader("Content-Type", "application/json").withBody("{}")));
        wireMock.stubFor(delete(urlPathEqualTo(path(TestEndpoints.SHELL_A))).willReturn(aResponse().withStatus(204)));
        wireMock.stubFor(delete(urlPathEqualTo(path(TestEndpoints.SHELL_B))).willReturn(aResponse().withStatus(204)));
    }

    private static String path(String shellId) {
        return "/shell-descriptors/" + IdEncoder.encode(shellId);
    }

    @Test
    void registersAtStartupRetriesFailuresAndUnregistersOnShutdown() {
        wireMock.stubFor(get(urlPathEqualTo(path(TestEndpoints.SHELL_A))).inScenario("flaky")
                .whenScenarioStateIs(Scenario.STARTED).willReturn(aResponse().withStatus(503))
                .willSetStateTo("up"));
        wireMock.stubFor(get(urlPathEqualTo(path(TestEndpoints.SHELL_A))).inScenario("flaky")
                .whenScenarioStateIs("up").willReturn(aResponse().withStatus(404)));
        runner.withUserConfiguration(Synchronizers.class)
                .withPropertyValues("aas.server.registry.unregister-on-shutdown=true")
                .run(context -> {
                    assertThat(context).hasSingleBean(RegistrySynchronizationLifecycle.class);
                    // first run: SHELL_A fails (503), SHELL_B is registered; the retry registers both
                    await().atMost(Duration.ofSeconds(10)).untilAsserted(() ->
                            wireMock.verify(3, postRequestedFor(urlPathEqualTo("/shell-descriptors"))));
                    assertThat(context.getBean(RegistrySynchronizer.class).registeredShellIds())
                            .containsExactlyInAnyOrder(TestEndpoints.SHELL_A, TestEndpoints.SHELL_B);
                });
        wireMock.verify(deleteRequestedFor(urlPathEqualTo(path(TestEndpoints.SHELL_A))));
        wireMock.verify(deleteRequestedFor(urlPathEqualTo(path(TestEndpoints.SHELL_B))));
    }

    @Test
    void keepsTheDescriptorsOnShutdownByDefaultAndCanBeSwitchedOff() {
        wireMock.stubFor(get(urlPathEqualTo(path(TestEndpoints.SHELL_A))).willReturn(aResponse().withStatus(404)));
        runner.withUserConfiguration(Synchronizers.class).run(context -> await().atMost(Duration.ofSeconds(10))
                .untilAsserted(() -> wireMock.verify(2, postRequestedFor(urlPathEqualTo("/shell-descriptors")))));
        wireMock.verify(0, deleteRequestedFor(urlPathEqualTo(path(TestEndpoints.SHELL_A))));

        runner.withUserConfiguration(Synchronizers.class).withPropertyValues("aas.server.registry.enabled=false")
                .run(context -> assertThat(context).doesNotHaveBean(RegistrySynchronizationLifecycle.class));
        runner.run(context -> assertThat(context).doesNotHaveBean(RegistrySynchronizationLifecycle.class));
    }

    @Test
    void isListedAsAutoConfiguration() {
        assertThat(ImportCandidates.load(AutoConfiguration.class, getClass().getClassLoader()).getCandidates())
                .contains(RegistrySynchronizationAutoConfiguration.class.getName());
    }
}
````

- [ ] **Step 2: Run the tests to see them fail**

```bash
mvn -B verify -Dgpg.skip=true -pl aas.server/aas.server.remote -am \
    -Dtest='org.eclipse.slm.aas.server.remote.**' -Dsurefire.failIfNoSpecifiedTests=false \
    2>&1 | grep -E 'Tests run: [0-9]+, Failures: [0-9]+, Errors: [0-9]+, Skipped: [0-9]+$|BUILD|ERROR.*\.java'
```

Expected: `BUILD FAILURE`, compilation errors in `RegistrySynchronizationAutoConfigurationTest` (`RegistrySynchronizationAutoConfiguration`, `RegistrySynchronizationLifecycle`).

- [ ] **Step 3: Implement**

Apply the patches with `git apply` (or make the same edits by hand: they are exact) and create the new files exactly as shown.

`aas.server/aas.server.remote/src/main/java/org/eclipse/slm/aas/server/remote/spring/RegistrySynchronizationAutoConfiguration.java` (new, complete content):

````java
package org.eclipse.slm.aas.server.remote.spring;

import org.eclipse.slm.aas.server.remote.RegistrySynchronizer;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;

/**
 * Runs every {@link RegistrySynchronizer} bean of the application with a {@link RegistrySynchronizationLifecycle}
 * (properties {@code aas.server.registry.*}, see {@link RegistrySynchronizationProperties}): register at startup,
 * retry until complete, optionally resynchronize periodically and unregister on shutdown. The application defines
 * the synchronizers itself, one per endpoint whose shells it registers:
 *
 * <pre>{@code
 * @Bean
 * RegistrySynchronizer resourcesRegistration(AasEndpoint resourcesEndpoint, AasRegistryClientFactory registries) {
 *     return RegistrySynchronizer.builder(resourcesEndpoint).aasRegistry(registries.getClient())
 *             .externalBaseUrl(URI.create("https://slm.example.com/resource-management")).build();
 * }
 * }</pre>
 *
 * Off with {@code aas.server.registry.enabled=false}; replaced by a bean of type
 * {@link RegistrySynchronizationLifecycle}.
 */
@AutoConfiguration
@ConditionalOnBean(RegistrySynchronizer.class)
@ConditionalOnBooleanProperty(name = "aas.server.registry.enabled", matchIfMissing = true)
@EnableConfigurationProperties(RegistrySynchronizationProperties.class)
public class RegistrySynchronizationAutoConfiguration {

    @Bean
    @ConditionalOnMissingBean
    public RegistrySynchronizationLifecycle registrySynchronizationLifecycle(
            ObjectProvider<RegistrySynchronizer> synchronizers, RegistrySynchronizationProperties properties) {
        return new RegistrySynchronizationLifecycle(synchronizers.orderedStream().toList(), properties);
    }
}
````

`aas.server/aas.server.remote/src/main/java/org/eclipse/slm/aas/server/remote/spring/RegistrySynchronizationLifecycle.java` (new, complete content):

````java
package org.eclipse.slm.aas.server.remote.spring;

import org.eclipse.slm.aas.server.remote.RegistrySynchronizer;
import org.eclipse.slm.aas.server.remote.SyncResult;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.SmartLifecycle;

import java.time.Duration;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * Runs registry synchronizers with the application: when the context starts (after the web server), every
 * synchronizer {@linkplain RegistrySynchronizer#synchronize() synchronizes} on a daemon thread
 * ({@code aas-registry-sync}); if a shell fails, all are synchronized again after
 * {@link RegistrySynchronizationProperties#getRetryDelay() retryDelay}, doubled up to {@code maxRetryDelay} until
 * one run is complete; then every {@code syncInterval}, if set. When the context stops, the thread is stopped and,
 * with {@code unregisterOnShutdown}, every synchronizer {@linkplain RegistrySynchronizer#unregisterAll()
 * unregisters} its shells (before the web server stops).
 */
public final class RegistrySynchronizationLifecycle implements SmartLifecycle {

    private static final Logger LOG = LoggerFactory.getLogger(RegistrySynchronizationLifecycle.class);

    private final List<RegistrySynchronizer> synchronizers;
    private final RegistrySynchronizationProperties properties;
    private ScheduledExecutorService executor;
    private Duration nextRetry;

    public RegistrySynchronizationLifecycle(List<RegistrySynchronizer> synchronizers,
                                            RegistrySynchronizationProperties properties) {
        this.synchronizers = List.copyOf(synchronizers);
        this.properties = Objects.requireNonNull(properties, "properties");
    }

    @Override
    public synchronized void start() {
        if (executor != null) {
            return;
        }
        executor = Executors.newSingleThreadScheduledExecutor(runnable -> {
            var thread = new Thread(runnable, "aas-registry-sync");
            thread.setDaemon(true);
            return thread;
        });
        nextRetry = properties.getRetryDelay();
        executor.execute(this::synchronizeAll);
    }

    private void synchronizeAll() {
        var result = new SyncResult(0, 0);
        for (var synchronizer : synchronizers) {
            try {
                result = result.plus(synchronizer.synchronize());
            } catch (RuntimeException e) {
                result = result.plus(new SyncResult(0, 1));
                LOG.warn("Synchronizing {} failed", synchronizer, e);
            }
        }
        if (!result.isComplete()) {
            LOG.warn("Registry synchronization incomplete ({}); retrying in {}", result, nextRetry);
            schedule(nextRetry);
            var doubled = nextRetry.multipliedBy(2);
            nextRetry = doubled.compareTo(properties.getMaxRetryDelay()) > 0 ? properties.getMaxRetryDelay() : doubled;
            return;
        }
        LOG.info("Registry synchronization complete ({})", result);
        nextRetry = properties.getRetryDelay();
        if (properties.getSyncInterval() != null) {
            schedule(properties.getSyncInterval());
        }
    }

    private synchronized void schedule(Duration delay) {
        if (executor != null && !executor.isShutdown()) {
            executor.schedule(this::synchronizeAll, delay.toMillis(), TimeUnit.MILLISECONDS);
        }
    }

    @Override
    public void stop() {
        ScheduledExecutorService running;
        synchronized (this) {
            running = executor;
            executor = null;
        }
        if (running == null) {
            return;
        }
        running.shutdownNow();
        try {
            if (!running.awaitTermination(10, TimeUnit.SECONDS)) {
                LOG.warn("The registry synchronization did not stop within 10 s");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        if (properties.isUnregisterOnShutdown()) {
            for (var synchronizer : synchronizers) {
                var result = synchronizer.unregisterAll();
                LOG.info("Unregistered the shells of {} ({})", synchronizer, result);
            }
        }
    }

    @Override
    public synchronized boolean isRunning() {
        return executor != null;
    }
}
````

`aas.server/aas.server.remote/src/main/java/org/eclipse/slm/aas/server/remote/spring/RegistrySynchronizationProperties.java` (new, complete content):

````java
package org.eclipse.slm.aas.server.remote.spring;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

/**
 * Settings of the registry synchronization ({@code aas.server.registry.*}) that
 * {@link RegistrySynchronizationAutoConfiguration} runs for every {@code RegistrySynchronizer} bean.
 */
@ConfigurationProperties("aas.server.registry")
public class RegistrySynchronizationProperties {

    /** Whether the synchronizer beans are run at all. */
    private boolean enabled = true;

    /** The delay before the first retry of a synchronization that failed for some shell; doubled on each retry. */
    private Duration retryDelay = Duration.ofSeconds(30);

    /** The longest delay between retries. */
    private Duration maxRetryDelay = Duration.ofMinutes(10);

    /**
     * The interval of the periodic synchronization after the first complete one, which repairs registries that lost
     * their data (e.g. in-memory registries after a restart); none (the default): no periodic synchronization.
     */
    private Duration syncInterval;

    /** Whether the registered shells are unregistered when the application stops. */
    private boolean unregisterOnShutdown;

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public Duration getRetryDelay() {
        return retryDelay;
    }

    public void setRetryDelay(Duration retryDelay) {
        this.retryDelay = retryDelay;
    }

    public Duration getMaxRetryDelay() {
        return maxRetryDelay;
    }

    public void setMaxRetryDelay(Duration maxRetryDelay) {
        this.maxRetryDelay = maxRetryDelay;
    }

    public Duration getSyncInterval() {
        return syncInterval;
    }

    public void setSyncInterval(Duration syncInterval) {
        this.syncInterval = syncInterval;
    }

    public boolean isUnregisterOnShutdown() {
        return unregisterOnShutdown;
    }

    public void setUnregisterOnShutdown(boolean unregisterOnShutdown) {
        this.unregisterOnShutdown = unregisterOnShutdown;
    }
}
````

`aas.server/aas.server.remote/src/main/resources/META-INF/spring/org.springframework.boot.autoconfigure.AutoConfiguration.imports` (new, complete content):

````text
org.eclipse.slm.aas.server.remote.spring.RegistrySynchronizationAutoConfiguration
````

- [ ] **Step 4: Run the tests**

```bash
mvn -B verify -Dgpg.skip=true -pl aas.server/aas.server.remote -am \
    -Dtest='org.eclipse.slm.aas.server.remote.**' -Dsurefire.failIfNoSpecifiedTests=false \
    2>&1 | grep -E 'Tests run: [0-9]+, Failures: [0-9]+, Errors: [0-9]+, Skipped: [0-9]+$|BUILD|ERROR.*\.java'
```

Expected: `Tests run: 30, Failures: 0, Errors: 0, Skipped: 0`, then `BUILD SUCCESS`.

- [ ] **Step 5: Commit**

Line-length check first (prints nothing):

```bash
git add -N aas.server && git diff HEAD -U0 -- '*.java' | grep '^+' | awk 'length > 121'
```

```bash
git add aas.server/aas.server.remote/src/main/java/org/eclipse/slm/aas/server/remote/spring/RegistrySynchronizationAutoConfiguration.java \
        aas.server/aas.server.remote/src/main/java/org/eclipse/slm/aas/server/remote/spring/RegistrySynchronizationLifecycle.java \
        aas.server/aas.server.remote/src/main/java/org/eclipse/slm/aas/server/remote/spring/RegistrySynchronizationProperties.java \
        aas.server/aas.server.remote/src/main/resources/META-INF/spring/org.springframework.boot.autoconfigure.AutoConfiguration.imports \
        aas.server/aas.server.remote/src/test/java/org/eclipse/slm/aas/server/remote/TestEndpoints.java \
        aas.server/aas.server.remote/src/test/java/org/eclipse/slm/aas/server/remote/spring/RegistrySynchronizationAutoConfigurationTest.java
git commit -m "feat(remote): Run registry synchronizers with the Spring application context"
```

### Task 7: Integration test against the BaSyx registries

Checks the decisions against BaSyx `2.0.0-milestone-15` (Testcontainers; needs Docker): the AAS and Submodel Registry accept the synchronizer's descriptors (interfaces `AAS-3.0`/`SUBMODEL-3.0`, `endpointProtocolVersion`), a submodel descriptor that another server adds to the shell survives the next `register`, the remote provider serves a submodel of the BaSyx aas-environment through the superpath (found through the AAS Registry) and directly (found through the Submodel Registry), and `unregister` removes both registries' entries. No production code changes.

**Files:**
- Create (test): `aas.server/aas.server.remote/src/test/java/org/eclipse/slm/aas/server/remote/BasyxRegistryIntegrationTest.java`

- [ ] **Step 1: Make the changes**

Apply the patches with `git apply` (or make the same edits by hand: they are exact) and create the new files exactly as shown.

`aas.server/aas.server.remote/src/test/java/org/eclipse/slm/aas/server/remote/BasyxRegistryIntegrationTest.java` (new, complete content):

````java
package org.eclipse.slm.aas.server.remote;

import org.eclipse.digitaltwin.aas4j.v3.model.Endpoint;
import org.eclipse.digitaltwin.aas4j.v3.model.SubmodelDescriptor;
import org.eclipse.slm.aas.clients.shellregistry.AasRegistryClient;
import org.eclipse.slm.aas.clients.submodelregistry.SubmodelRegistryClient;
import org.eclipse.slm.aas.core.id.IdEncoder;
import org.eclipse.slm.aas.core.version.ApiVersion;
import org.eclipse.slm.aas.server.core.endpoint.AasEndpoint;
import org.eclipse.slm.aas.server.core.handler.AasEndpointHandler;
import org.eclipse.slm.aas.server.core.http.AasRequest;
import org.eclipse.slm.aas.testcontainers.AasEnvironmentTestContainer;
import org.eclipse.slm.aas.testcontainers.AasRegistryTestContainer;
import org.eclipse.slm.aas.testcontainers.SubmodelRegistryTestContainer;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;
import static org.eclipse.slm.aas.server.remote.LocalProviders.CONTRIBUTED;
import static org.eclipse.slm.aas.server.remote.LocalProviders.OWN;
import static org.eclipse.slm.aas.server.remote.LocalProviders.SHELL_A;
import static org.eclipse.slm.aas.server.remote.RemoteFixtures.descriptor;
import static org.eclipse.slm.aas.server.remote.RemoteFixtures.json;
import static org.eclipse.slm.aas.server.remote.RemoteFixtures.submodel;

/**
 * The synchronizer and the remote provider against BaSyx (see {@code BasyxImages}): an AAS Registry, a Submodel
 * Registry and an aas-environment that holds the remote submodel {@link #REMOTE}. The local endpoint {@code /api}
 * (V3.0) serves {@link LocalProviders} and a {@link RemoteSubmodelProvider} over the BaSyx registries.
 */
@Testcontainers
class BasyxRegistryIntegrationTest {

    private static final String REMOTE = "urn:basyx:sm:remote";
    private static final URI APP = URI.create("https://app.example");

    @Container
    static final AasRegistryTestContainer AAS_REGISTRY = AasRegistryTestContainer.builder().build();

    @Container
    static final SubmodelRegistryTestContainer SUBMODEL_REGISTRY = SubmodelRegistryTestContainer.builder().build();

    @Container
    static final AasEnvironmentTestContainer ENVIRONMENT = AasEnvironmentTestContainer.builder().build();

    private final AasRegistryClient aasRegistry = AasRegistryClient.builder(AAS_REGISTRY.getExternalUrl()).build();
    private final SubmodelRegistryClient submodelRegistry =
            SubmodelRegistryClient.builder(SUBMODEL_REGISTRY.getExternalUrl()).build();

    @BeforeAll
    static void uploadTheRemoteSubmodel() throws Exception {
        var response = HttpClient.newHttpClient().send(HttpRequest.newBuilder(
                        URI.create(ENVIRONMENT.getExternalUrl() + "/submodels"))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(json(submodel(REMOTE)))).build(),
                HttpResponse.BodyHandlers.ofString());
        assertThat(response.statusCode()).isEqualTo(201);
    }

    private static String remoteHref() {
        return ENVIRONMENT.getExternalUrl() + "/submodels/" + IdEncoder.encode(REMOTE);
    }

    private static AasEndpoint endpoint(RemoteSubmodelProvider remote) {
        return AasEndpoint.builder("/api").apiVersion(ApiVersion.V3_0).shells(new LocalProviders.Shells())
                .submodels(new LocalProviders.Submodels(), remote).build();
    }

    private static String get(AasEndpointHandler handler, String path) {
        var q = path.indexOf('?');
        var response = handler.handle(AasRequest.builder().method("GET").rawPath(q < 0 ? path : path.substring(0, q))
                .rawQuery(q < 0 ? null : path.substring(q + 1)).baseUrl(APP).build());
        assertThat(response.status()).as(path).isEqualTo(200);
        return new String(response.bodyBytes(), StandardCharsets.UTF_8);
    }

    private static String href(SubmodelDescriptor descriptor) {
        return descriptor.getEndpoints().stream().map(Endpoint::getProtocolInformation).findFirst().orElseThrow()
                .getHref();
    }

    @Test
    void registersTheShellKeepsTheSubmodelsOfOthersAndServesThem() {
        var remote = RemoteSubmodelProvider.builder().aasRegistry(aasRegistry).build();
        var endpoint = endpoint(remote);
        var sync = RegistrySynchronizer.builder(endpoint).aasRegistry(aasRegistry).submodelRegistry(submodelRegistry)
                .externalBaseUrl(APP).build();

        assertThat(sync.register(SHELL_A)).isTrue();
        var registered = aasRegistry.getShellDescriptor(SHELL_A);
        assertThat(registered.getEndpoints()).singleElement().satisfies(e -> {
            assertThat(e.get_interface()).isEqualTo("AAS-3.0");
            assertThat(e.getProtocolInformation().getHref())
                    .isEqualTo(APP + "/api/shells/" + IdEncoder.encode(SHELL_A));
        });
        assertThat(registered.getSubmodelDescriptors()).extracting(SubmodelDescriptor::getId)
                .containsExactly(OWN, CONTRIBUTED);
        assertThat(href(submodelRegistry.getSubmodelDescriptor(OWN)))
                .isEqualTo(APP + "/api/submodels/" + IdEncoder.encode(OWN));

        // another server adds its submodel to the shell; registering again keeps it
        aasRegistry.postSubmodelDescriptor(SHELL_A, descriptor(REMOTE, remoteHref()));
        sync.register(SHELL_A);
        assertThat(aasRegistry.getShellDescriptor(SHELL_A).getSubmodelDescriptors())
                .extracting(SubmodelDescriptor::getId).containsExactlyInAnyOrder(OWN, CONTRIBUTED, REMOTE);

        try (var handler = AasEndpointHandler.of(endpoint)) {
            assertThat(get(handler, "/api/shells/" + IdEncoder.encode(SHELL_A) + "/submodel-refs"))
                    .contains(OWN, CONTRIBUTED, REMOTE);
            assertThat(get(handler, "/api/shells/" + IdEncoder.encode(SHELL_A) + "/submodels/"
                    + IdEncoder.encode(REMOTE) + "/submodel-elements/Nameplate.Serial/$value")).isEqualTo("\"SN-1\"");
        }

        sync.unregister(SHELL_A);
        assertThat(aasRegistry.findShellDescriptor(SHELL_A)).isEmpty();
        assertThat(submodelRegistry.findSubmodelDescriptor(OWN)).isEmpty();
    }

    @Test
    void findsRemoteSubmodelsInTheSubmodelRegistry() {
        submodelRegistry.upsertSubmodelDescriptor(descriptor(REMOTE, remoteHref()));
        var remote = RemoteSubmodelProvider.builder().submodelRegistry(submodelRegistry).build();
        try (var handler = AasEndpointHandler.of(endpoint(remote))) {
            assertThat(get(handler, "/api/submodels/" + IdEncoder.encode(REMOTE) + "?level=core"))
                    .contains("\"idShort\":\"Nameplate\"").doesNotContain("SN-1");
            assertThat(get(handler, "/api/submodels/" + IdEncoder.encode(REMOTE) + "/$value"))
                    .contains("\"Serial\":\"SN-1\"");
        }
    }
}
````

- [ ] **Step 2: Run**

```bash
mvn -B verify -Dgpg.skip=true -pl aas.server/aas.server.remote -am \
    -Dtest='org.eclipse.slm.aas.server.remote.**' -Dsurefire.failIfNoSpecifiedTests=false \
    2>&1 | grep -E 'Tests run: [0-9]+, Failures: [0-9]+, Errors: [0-9]+, Skipped: [0-9]+$|BUILD|ERROR.*\.java'
```

Expected: `Tests run: 32, Failures: 0, Errors: 0, Skipped: 0`, then `BUILD SUCCESS` (about 40 s for the three containers; Testcontainers logs `Target port … is not exposed` warnings while waiting, as in the other BaSyx tests).

- [ ] **Step 3: Commit**

Line-length check first (prints nothing):

```bash
git add -N aas.server && git diff HEAD -U0 -- '*.java' | grep '^+' | awk 'length > 121'
```

```bash
git add aas.server/aas.server.remote/src/test/java/org/eclipse/slm/aas/server/remote/BasyxRegistryIntegrationTest.java
git commit -m "test(remote): Register and serve remote submodels against the BaSyx registries and environment"
```

### Task 8: `X-Forwarded-Prefix` in the Spring adapter

Decision 12: no behaviour change in the adapter. With Spring Boot 4.2, `X-Forwarded-Prefix` is applied only with `server.request.header.forwarded.use-prefix=true` next to `server.request.header.forwarded.strategy=framework` (the phase 2 probe used the old property without `use-prefix`). The test pins this behaviour; the javadoc of `SpringAasRequests.baseUrl` names the properties. The test passes at once: it documents framework behaviour.

**Files:**
- Modify: `aas.server/aas.server.spring/src/main/java/org/eclipse/slm/aas/server/spring/SpringAasRequests.java`
- Create (test): `aas.server/aas.server.spring/src/test/java/org/eclipse/slm/aas/server/spring/ForwardedHeadersHttpTest.java`

- [ ] **Step 1: Make the changes**

Apply the patches with `git apply` (or make the same edits by hand: they are exact) and create the new files exactly as shown.

`aas.server/aas.server.spring/src/test/java/org/eclipse/slm/aas/server/spring/ForwardedHeadersHttpTest.java` (new, complete content):

````java
package org.eclipse.slm.aas.server.spring;

import org.eclipse.slm.aas.core.id.IdEncoder;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The external base URL behind a path-rewriting proxy: with Spring Boot's {@code framework} strategy and
 * {@code use-prefix}, {@code X-Forwarded-Proto/Host/Prefix} reach {@code RequestContext.externalBaseUrl()}, seen here
 * in the {@code Location} of a created submodel.
 */
@SpringBootTest(classes = TestApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"server.request.header.forwarded.strategy=framework",
                "server.request.header.forwarded.use-prefix=true"})
class ForwardedHeadersHttpTest {

    @LocalServerPort
    int port;

    private HttpResponse<String> create(String id, boolean forwarded) throws Exception {
        var builder = HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/w32/submodels"))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString("{\"modelType\":\"Submodel\",\"id\":\"" + id + "\"}"));
        if (forwarded) {
            builder.header("X-Forwarded-Proto", "https").header("X-Forwarded-Host", "gw.example.com")
                    .header("X-Forwarded-Prefix", "/gateway/sm");
        }
        return HttpClient.newHttpClient().send(builder.build(), HttpResponse.BodyHandlers.ofString());
    }

    @Test
    void buildsUrlsWithTheForwardedSchemeHostAndPrefix() throws Exception {
        var forwarded = create("urn:test:forwarded:1", true);
        assertThat(forwarded.statusCode()).isEqualTo(201);
        assertThat(forwarded.headers().firstValue("Location")).contains(
                "https://gw.example.com/gateway/sm/w32/submodels/" + IdEncoder.encode("urn:test:forwarded:1"));

        var direct = create("urn:test:forwarded:2", false);
        assertThat(direct.headers().firstValue("Location")).contains("http://localhost:" + port + "/w32/submodels/"
                + IdEncoder.encode("urn:test:forwarded:2"));
    }
}
````

`aas.server/aas.server.spring/src/main/java/org/eclipse/slm/aas/server/spring/SpringAasRequests.java` (patch):

````diff
diff --git a/aas.server/aas.server.spring/src/main/java/org/eclipse/slm/aas/server/spring/SpringAasRequests.java b/aas.server/aas.server.spring/src/main/java/org/eclipse/slm/aas/server/spring/SpringAasRequests.java
index cf9bad3..85aa0ca 100644
--- a/aas.server/aas.server.spring/src/main/java/org/eclipse/slm/aas/server/spring/SpringAasRequests.java
+++ b/aas.server/aas.server.spring/src/main/java/org/eclipse/slm/aas/server/spring/SpringAasRequests.java
@@ -135,8 +135,11 @@ final class SpringAasRequests {
     }
 
     /**
-     * {@code scheme://host[:port]/contextPath} as the client sees it. Behind a proxy this is only right with
-     * {@code server.forward-headers-strategy}; set {@code AasEndpoint.Builder.externalBaseUrl} otherwise.
+     * {@code scheme://host[:port]/contextPath} as the client sees it. Behind a proxy this is only right with Spring
+     * Boot's {@code server.request.header.forwarded.strategy=framework} (formerly
+     * {@code server.forward-headers-strategy}), which applies {@code X-Forwarded-Proto/Host/Port}, and
+     * {@code server.request.header.forwarded.use-prefix=true}, which makes {@code X-Forwarded-Prefix} the context
+     * path; set {@code AasEndpoint.Builder.externalBaseUrl} otherwise.
      */
     static URI baseUrl(HttpServletRequest servlet) {
         var scheme = servlet.getScheme();
````

- [ ] **Step 2: Run**

```bash
mvn -B verify -Dgpg.skip=true -pl aas.server/aas.server.spring -am \
    -Dtest='org.eclipse.slm.aas.server.spring.ForwardedHeadersHttpTest' -Dsurefire.failIfNoSpecifiedTests=false \
    2>&1 | grep -E 'Tests run: [0-9]+, Failures: [0-9]+, Errors: [0-9]+, Skipped: [0-9]+$|BUILD'
```

Expected: `Tests run: 1, Failures: 0, Errors: 0, Skipped: 0`, then `BUILD SUCCESS`.

- [ ] **Step 3: Commit**

Line-length check first (prints nothing):

```bash
git add -N aas.server && git diff HEAD -U0 -- '*.java' | grep '^+' | awk 'length > 121'
```

```bash
git add aas.server/aas.server.spring/src/main/java/org/eclipse/slm/aas/server/spring/SpringAasRequests.java \
        aas.server/aas.server.spring/src/test/java/org/eclipse/slm/aas/server/spring/ForwardedHeadersHttpTest.java
git commit -m "test(spring): Verify that X-Forwarded-Prefix reaches the external base URL with use-prefix"
```

### Task 9: Spec notes

Records the phase 5 decisions in the server design: status line, §3.5 (`X-Forwarded-Prefix`, the synchronizer's external base URL), §3.8 ("Phase 5 decisions") and the phase table in §5.

**Files:**
- Modify: `docs/superpowers/specs/2026-12-04-aas-server-redesign-design.md`

- [ ] **Step 1: Make the changes**

Apply the patches with `git apply` (or make the same edits by hand: they are exact) and create the new files exactly as shown.

`docs/superpowers/specs/2026-12-04-aas-server-redesign-design.md` (patch):

````diff
diff --git a/docs/superpowers/specs/2026-12-04-aas-server-redesign-design.md b/docs/superpowers/specs/2026-12-04-aas-server-redesign-design.md
index bf10471..c509285 100644
--- a/docs/superpowers/specs/2026-12-04-aas-server-redesign-design.md
+++ b/docs/superpowers/specs/2026-12-04-aas-server-redesign-design.md
@@ -1,7 +1,7 @@
 # AAS Server Redesign — Design
 
 **Date:** 2026-12-04
-**Status:** Approved design; phases 1 and 2 implemented (phase 1: `aas.core`, `aas.bom`, final list in §2.1; phase 2: `aas.server.core`, `aas.server.spring` with the Submodel Repository read profile, notes in §3.2, §3.5 – §3.7 and §5)
+**Status:** Approved design; phases 1 – 5 implemented (phase 1: `aas.core`, `aas.bom`, final list in §2.1; phases 2 – 4: `aas.server.core`, `aas.server.spring`, notes in §3.2 – §3.7 and §5; phase 5: `aas.server.remote`, decisions in §3.5 and §3.8)
 
 ## 1. Goal
 
@@ -292,6 +292,7 @@ AasEndpoint.builder("/services/offerings/{offeringId}/versions")
   - A missing path variable throws `IllegalArgumentException`, so no URL with a placeholder can leak out.
 - **External base URL:** from the request, honouring `X-Forwarded-*` through Spring's `ForwardedHeaderFilter`, or set per endpoint.
   Phase 2: the adapter uses scheme, host, port (default ports omitted) and context path of the servlet request. With `server.forward-headers-strategy=framework`, `X-Forwarded-Proto/Host/Port` are applied; `X-Forwarded-Prefix` was not, so deployments behind a path-rewriting proxy set `externalBaseUrl`.
+  Phase 5: Spring Boot 4.2 applies `X-Forwarded-Prefix` only with `server.request.header.forwarded.use-prefix=true` (default `false`), next to `server.request.header.forwarded.strategy=framework` (the new name of `server.forward-headers-strategy`, deprecated since 4.2); the prefix then becomes the context path and reaches `RequestContext.externalBaseUrl()` (`ForwardedHeadersHttpTest`). The SDK reads no forwarded header itself: trusting them is the application's decision (the framework strategy should only be enabled behind a proxy that sets or strips them). Registry descriptors are built without a request, so the `RegistrySynchronizer` takes its own `externalBaseUrl`, else the endpoint's; one of them is required.
 
 ### 3.6 Errors
 
@@ -337,6 +338,20 @@ AasEndpoint.builder("/services/offerings/{offeringId}/versions")
 
 Concept descriptions have no registry and are not affected.
 
+Phase 5 decisions:
+- **Module.** `aas.server.remote` depends on `aas.server.core` and the clients `submodel-service`, `shell-registry` and `submodel-registry`; `spring-boot-autoconfigure` is optional (auto-configuration of the synchronizer lifecycle). It is managed in `aas.bom`.
+- **`RemoteSubmodelProvider` SPIs.** It implements `SubmodelProvider`, `OperationProvider` and `AttachmentProvider` (built with `RemoteSubmodelProvider.builder()`; at least one registry). Reads: `getSubmodel` reads the whole submodel (`extent=withBlobValue`) and the SDK applies `level`, `extent` and the representations; `getSubmodelElement` reads the element directly (an idShort path the client refuses, such as `Name With Space`, is looked up in the whole submodel). Operations are invoked synchronously on the remote server; `invoke-async` is the SDK's own asynchronous execution around that call (the bearer token of the `invoke-async` request is used). File attachments can be read; their `PUT` and `DELETE` answer 501. Submodel and element writes are not offered (501): remote submodels are read-only here. An endpoint with the provider therefore serves the operation and attachment routes; `/description` announces SSP-001 only if another provider of the endpoint is writable (phase 4 rule).
+- **Which submodels.** `handles(id)` is a predicate, default every id, so the provider is registered after the local providers and serves what they do not claim. `submodelIdsOf(shellId)` contributes the ids of the shell's submodel descriptors in the AAS Registry (only for shells a `shells` predicate accepts, default all; a shell without descriptor has none). On access a submodel is found through the Submodel Registry if one is set, else through the descriptors last read from the AAS Registry for its shell: without a Submodel Registry, `/submodels/{smId}` of a remote submodel works only after a shell referencing it was read by this instance (superpaths always work, because they read the shell's references first). Descriptors without `href`, descriptors whose `href` lies below `RequestContext.externalBaseUrl()` (`excludeSelf`, default on: the server never calls itself, and what the synchronizer registers is never served twice) and those an `exclude` predicate names are left out. The first `SUBMODEL-*` endpoint of a descriptor is used.
+- **Lists and paging.** Remote submodels are not listed in `GET /submodels` and not in `/serialization` without ids: they belong to their own repository, and merging a registry into a repository list cannot be paged consistently. They appear as submodel references of their shells. Element lists of a remote submodel are paged by the SDK over the submodel it read (no cursor pass-through).
+- **Errors.** A remote 404 is 404 (`Optional.empty()`); remote 400, 401, 403, 409 and 501 are answered with the same status and the remote message texts (not the remote URL); other statuses (405, 413, 5xx) and transport errors become `RemoteAccessException`, a 500 with correlation id whose log names the remote URL. `AasServerException` knows no 502/504, and adding them was not worth a core change. A failing AAS Registry does not fail the shell: `submodelIdsOf` returns the last known ids (or none) and logs a warning; a failing Submodel Registry falls back to the descriptor from the AAS Registry, else 500.
+- **Authentication.** `auth(AuthRequestInterceptor)` wins; else the caller's bearer token; else the `auth` of an optional `clientConfig(AasClientConfig)` template (which also sets timeouts and SSL validation); else none. The registries are called with the credentials of the given registry clients. A remote 401 or 403 is passed on whichever credentials were used.
+- **Caching.** Only descriptors, for `cacheTtl` (default 10 s, `Duration.ZERO` switches it off; at most 10 000 entries). Submodels and elements are not cached: a remote server is the owner of its data and a cache would serve stale values to callers whose access the remote server would refuse.
+- **`RegistrySynchronizer` descriptors.** Shell descriptor: id, idShort, description, displayName, administration, asset kind, `globalAssetId`, asset type and `specificAssetIds`; endpoints `…/shells/{id}` (if the AAS Repository is served) and `…/aas` (if the shell is the AAS Service shell for the path variables), interface `AAS-<major>.<minor>` of the endpoint's version, `endpointProtocol` the URL scheme in upper case (`HTTP`, `HTTPS`), `endpointProtocolVersion` `1.1`. Its submodel descriptors are those of the merged references (own and `submodelIdsOf` of every non-remote provider) whose responsible provider is local and finds the submodel: id, idShort, semanticId, supplementalSemanticIds, description, displayName, administration; endpoints `…/submodels/{id}` and the superpath (`…/shells/{aasId}/submodels/{id}`, or `…/aas/submodels/{id}` without AAS Repository), interface `SUBMODEL-<major>.<minor>`. BaSyx m15 registries accept these descriptors.
+- **Updates keep foreign submodel descriptors.** Registering reads the shell's descriptor: if absent it is created (`POST`), otherwise replaced (`PUT`) with the endpoint's submodel descriptors plus every existing one whose endpoints do not point below the endpoint's service URL (those that do and are no longer referenced are removed). The read-then-write is not atomic. `unregister` deletes the whole shell descriptor, foreign submodel descriptors included. With a Submodel Registry the submodel descriptors are upserted there too, and those registered before for the shell that are gone are deleted.
+- **Triggers.** No automatic registration on writes: the application calls `register(shellId[, pathVariables])` after creating or changing an entity and `unregister` after deleting it (a `register` of a shell no provider finds removes what this synchronizer registered for it and returns `false`). `registerAll([pathVariables])` registers every listable shell and the AAS Service shell. `synchronize()` runs `registerAll()` (base paths without variables) and registers every other shell registered before again; `unregisterAll()` unregisters what this instance registered. Providers are called with a context without principal, the synchronizer's external base URL and path variables, and an optional bearer token supplier (`bearerToken(Supplier<String>)`) for providers that call other services.
+- **Failures.** `register` and `unregister` throw (`RemoteAccessException` for registry failures, provider exceptions as they are); `registerAll`, `synchronize` and `unregisterAll` log and count failures in a `SyncResult` and never throw.
+- **Spring.** The application defines `RegistrySynchronizer` beans (one per endpoint it registers; the registry clients come from the client factories). `RegistrySynchronizationAutoConfiguration` runs them with `RegistrySynchronizationLifecycle` (a `SmartLifecycle` in the default phase, so after the web server starts and before it stops): `synchronize()` on a daemon thread at startup; if anything failed, again after `aas.server.registry.retry-delay` (default 30 s), doubled up to `max-retry-delay` (10 min), until one run is complete; then every `sync-interval` if set (default none); on shutdown `unregisterAll()` if `unregister-on-shutdown` (default `false`: descriptors outlive restarts and rolling updates). `aas.server.registry.enabled=false` switches it off. A registry that loses its data (BaSyx in-memory registries on restart) is repaired only by `sync-interval`.
+
 ### 3.9 Moved and removed types
 
 | Today (`aas.repositories`) | New |
@@ -383,7 +398,7 @@ Every phase is planned, implemented with reviews, merged into `main` with `--no-
 | 2 | `aas.server.core` + `aas.server.spring` (foundation): providers, `TypedSubmodelProvider`, `AasEndpoint`, read access to the Submodel Repository (elements, `$value`, `$metadata`, `$reference`, `$path`, `level`/`extent`, paging), errors, `/description`, base-path variables, AAS4J mapper, `RequestContext`, URL building. `/serialization` was pulled forward as JSON of submodels (part of SSP-002, which `/description` announces). **Done** (`docs/superpowers/plans/2026-12-04-server-phase2-core-submodels.md`). |
 | 3 | Shells and concept descriptions, read access: AAS Repository with superpaths, `submodelIdsOf`, `TypedShellProvider`, AAS Service form, Concept Description Repository, `/serialization` with shells and concept descriptions (JSON; XML and AASX moved to phase 4). `RouteParser.isApiRoot` knows `shells`, `aas` and `concept-descriptions`, so that the overlap detection of `AasEndpoint` covers e.g. `/api` vs `/api/shells`. Decisions in §3.3. |
 | 4 | Optional capabilities: writing, operations (sync and SDK-provided async), attachments, thumbnails, `/serialization` as XML and AASX, SSP-001 in `/description`. Decisions in §3.3. |
-| 5 | `aas.server.remote`: `RemoteSubmodelProvider`, `RegistrySynchronizer`. |
+| 5 | `aas.server.remote`: `RemoteSubmodelProvider`, `RegistrySynchronizer`, the Spring lifecycle of the synchronizers; `X-Forwarded-Prefix` verified. Decisions in §3.5 and §3.8. |
 | 6 | OpenAPI groups. Move `SubmodelUtils` to `aas.model`, delete `aas.repositories` and the `aas.model` types only it used. Docs: `docs/server/README.md`, `docs/server/MIGRATION.md` (with the SLM mapping of §3.9 and the URL changes), `docs/server/MIGRATION-AGENT.md`, root README. |
 
 **URL changes for SLM:**
````

- [ ] **Step 2: Run**

```bash
git diff --stat HEAD
```

Expected: only the spec file changed.

- [ ] **Step 3: Commit**

Line-length check first (prints nothing):

```bash
git add -N aas.server && git diff HEAD -U0 -- '*.java' | grep '^+' | awk 'length > 121'
```

```bash
git add docs/superpowers/specs/2026-12-04-aas-server-redesign-design.md
git commit -m "docs(server): Record the phase 5 decisions on remote submodels, registry synchronization and X-Forwarded-Prefix"
```


### Task 10: Final verification

- [ ] **Step 1: Full build**

```bash
mvn -B -Dgpg.skip=true clean verify > /tmp/aas-build.log 2>&1; echo exit=$?
for a in tests failures errors skipped; do
    echo "$a $(find . -path '*/target/surefire-reports/TEST-*.xml' -not -path './.claude/*' \
        -exec grep -ho '<testsuite [^>]*' {} + | grep -o " $a=\"[0-9]*\"" | grep -o '[0-9]*' \
        | awk '{s += $1} END {print s + 0}')"
done
grep -E 'BUILD|Passed|Reactor Summary' /tmp/aas-build.log
```

Expected (dry run): `exit=0`, `tests 1463`, `failures 0`, `errors 0`, `skipped 1`, BOM consumer check `Passed: 1` (it now asserts 16 SDK artifacts, `aas.server.remote` included), `BUILD SUCCESS` (dry run: 5:04 min). Per module: `aas.server.remote` 32, `aas.server.spring` 182 (baseline 181); every other module as in the baseline.

- [ ] **Step 2: Check the commits**

```bash
git log --format='%H %s%n%b' main..HEAD | grep -iE 'co-authored|claude|generated with' && echo 'ATTRIBUTION FOUND' || echo 'clean'
git status --short
```

Expected: `clean`; `git status` shows at most the untracked `.claude/` and `docs/superpowers/plans/2026-09-17-aas-operation-invoke.md`.

## Risks and open questions

Product decisions (the plan implements the stated default; each is a small change if decided otherwise):

1. **Remote submodels in `GET /submodels`.** The spec says the provider serves remote submodels "in lists"; the plan reads that as the submodel references of their shells (and superpaths, direct access, `/serialization` with ids) and does **not** list them in `GET /submodels` or in `/serialization` without ids (Decision 2): they belong to their own repository, and the only source for such a list would be a whole registry. If SLM's UI needs them in `/submodels`, a `listable(true)` option could list the descriptors of the shells this endpoint knows.
2. **Remote writes.** Remote submodels are read-only (501 for writes and attachment uploads); operations are passed on. Pass-through writes would be a `WritableSubmodelProvider` variant (and would make endpoints announce SSP-001 more often).
3. **Unregister on shutdown** is off by default (Decision 11): descriptors survive restarts and rolling updates, but point at a server that is down until it returns. SLM may want `unregister-on-shutdown=true` for short-lived instances.
4. **Registration triggers.** The application calls `register`/`unregister` when its entities change (plus startup and the optional `sync-interval`); the SDK does not register on its own `POST`/`PUT`/`DELETE` of shells. Automatic registration from `WritableShellProvider` writes would need a hook in `aas.server.core`.
5. **Synchronizers per endpoint are application beans.** The auto-configuration runs the `RegistrySynchronizer` beans the application defines; it does not create one per `AasEndpoint` from properties (an `external-base-url` and the registry URLs would suffice for endpoints without base path variables). Decide whether SLM wants that convenience.

Technical risks (decided, documented):

6. **Direct access without Submodel Registry** works only after a shell that references the remote submodel was read by this instance (Decision 3); superpaths always work. Deployments that need `/submodels/{id}` for remote submodels configure the Submodel Registry.
7. **Upsert is read-then-write** (Decision 9): a submodel descriptor another server adds between our `GET` and `PUT` is lost until it registers again. The registry API has no conditional update.
8. **`submodelIdsOf` cost.** One AAS Registry call per shell per `cacheTtl` (10 s) for every shell the endpoint lists; restrict it with `shells(predicate)` for endpoints with many shells.
9. **Remote 5xx and timeouts are 500** (not 502/504), because `AasServerException` allows only the statuses of the specification's YAMLs plus 413 (Decision 5).
10. **401/403 of the remote server** are passed on whichever credentials were used; with a service account (`auth(…)`), a 401 means misconfiguration, not a caller problem.
11. **Self-exclusion** compares `href`s with the request's external base URL (Decision 12): if the synchronizer's configured URL and the URL the proxy headers give differ, the provider may call its own server for descriptors it registered itself. Keep both the same.
