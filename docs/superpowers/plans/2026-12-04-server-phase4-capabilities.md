# Server Redesign Phase 4: Capabilities (writes, operations, attachments, thumbnails, XML/AASX) — Implementation Plan, Part A

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

This plan has two files. **Part A** (this file) has the context, the decisions, the status codes, the route table, the async design and Tasks 1 – 11 (`aas.server.core`). **Part B** (`2026-12-04-server-phase4-capabilities-part-b.md`) has Tasks 12 – 18 (`aas.server.spring`: multipart, writable test endpoints, contract tests with the SDK clients, BaSyx comparison, spec notes, final verification). Execute Part A first. Every task names all files it touches; new files are shown complete, changed files as a `git` patch (apply with `git apply`, or make the same edits by hand: the patches are exact).

**Goal:** Add the optional capabilities of the server design (§3.1): writes of submodels, elements, shells, asset information, submodel references and concept descriptions; File attachments and Blob uploads; thumbnails; synchronous operation calls and SDK-provided asynchronous calls (`invoke-async`, `operation-status`, `operation-results`); `/serialization` as XML and AASX; and the announcement of the Full profiles (SSP-001) in `/description` — for API versions V3.0, V3.1 and V3.2. Endpoints whose providers implement no capability behave exactly as after phase 3 (501 for every write).

**Architecture:** Seven new SPI types in `org.eclipse.slm.aas.server.core.provider` (`WritableSubmodelProvider`, `OperationProvider`, `AttachmentProvider`, `WritableShellProvider`, `ThumbnailProvider`, `WritableConceptDescriptionProvider`, `PutResult`) that providers implement in addition to the read SPIs of phases 2 and 3. Element-level writes have default implementations on top of `putSubmodel` (through the internal `SubmodelEdits`), so a provider that can store a whole submodel gets every element write. The internal router decides per endpoint which methods are served (`Capabilities`: a method is served if any provider of the kind has the capability) and the handler dispatches writes to new internal handlers (`SubmodelWrites`, `AttachmentWrites`, `ShellWrites`, `ConceptDescriptionWrites`, `Operations` with `OperationCalls` and the in-memory `AsyncExecutions`), which check per request that the provider of the addressed resource has the capability (501 otherwise). Request bodies (JSON, ValueOnly, `multipart/form-data`) are read by `RequestBodies`; the Spring adapter hands already parsed multipart parts to the core (`AasRequest.formParts()`). XML and AASX come from the optional AAS4J modules `aas4j-dataformat-xml` / `-aasx`, loaded by class name. `ServedProfiles` announces SSP-001 when every provider of a service has every capability of its Full profile.

**Tech Stack:** as in phases 2 and 3: Java 21, Maven, aas4j 2.0.2 (through `aas.core`; new optional `aas4j-dataformat-xml` and `aas4j-dataformat-aasx`), Jackson 2, SLF4J; Spring Framework 7.1 / Spring Boot 4.2 for the adapter; JUnit 5, AssertJ, Testcontainers with BaSyx `2.0.0-milestone-15` (`aas.test`).

**Spec:** `docs/superpowers/specs/2026-12-04-aas-server-redesign-design.md` (§3.1 providers and capabilities, §3.3 request handling, §3.4 serialisation, §3.5 endpoint, §4 testing, §5 phase 4). Background: `docs/superpowers/specs/2026-12-03-aas-clients-redesign-design.md` (§3.14 profiles, async handles). Previous phase: `docs/superpowers/plans/2026-12-04-server-phase3-shells-cds.md` and `…-part-b.md`.

---

## Context for the engineer

### Repository and conventions

- Repo root: `/home/operation/Development/aas-sdk`; root `pom.xml` (groupId `org.eclipse.slm`, version `1.1.0-SNAPSHOT`). The server modules are `aas.server/aas.server.core` (plain Java, no Spring) and `aas.server/aas.server.spring` (adapter). Java packages: `org.eclipse.slm.aas.server.core.{provider,endpoint,error,http,handler}` are the public SPI and API; `org.eclipse.slm.aas.server.core.internal.*` is internal (every type there says so in its javadoc).
- Work on the branch `feature/server-phase4` that contains this plan (create it from `main` if it does not exist: `git switch -c feature/server-phase4`). Stay on it.
- **Commit messages must not contain any AI or co-author attribution** (no `Co-Authored-By`, no `Claude-Session`, no "Generated with", no session links). This applies to every commit of this plan, whatever a tool suggests, and must be repeated to any subagent that commits.
- The working tree may contain untracked files that are not part of this work: `.claude/` and `docs/superpowers/plans/2026-09-17-aas-operation-invoke.md`. Never commit them. Stage with explicit paths (the commit steps list them); never `git add -A` or `git add .`.
- **Maven.** Every run needs `-Dgpg.skip=true`. Use `verify`, never `install`. `~/.m2` may contain stale `org.eclipse.slm:*:1.1.0-SNAPSHOT` jars: never build a module with `-pl` unless `-am` is given as well. The task commands use `-pl … -am` and restrict the tests with `-Dtest=…` (upstream modules compile but run no tests; the reported `Tests run` total is that of the named module). Task 18 runs the full build (about 5 min, needs Docker).
- Commit style: `feat(server): …`, `feat(spring): …`, `test(spring): …`, `docs(server): …`.
- Code style as in phases 2 and 3: 4 spaces, lines ≤ 120 characters, `var` where the type is obvious, javadoc on every public type. Public value types of the SPI are **final classes with builders, not records** (`FormPart`, `AsyncOperations`); internal types may be records.
- Line-length check before each commit: `git add -N aas.server && git diff HEAD -U0 | grep '^+' | awk 'length > 121'` prints nothing.

### Verified facts (checked 2026-12-04)

**Baseline** (`main` = `f71cb76`, `mvn -B clean verify -Dgpg.skip=true`): BUILD SUCCESS, Tests run 1300, skipped 1. `aas.server.core` 194, `aas.server.spring` 130; every other module is untouched by this plan.

**Dry run of this plan.** Every file of Tasks 1 – 17 was written exactly as shown here into a throwaway worktree of `f71cb76` (branch `dry/server-phase4`), one commit per task, and each task's command was run on that task's state with the expected result given in the task. The final tree was built with `mvn -B clean verify -Dgpg.skip=true`: BUILD SUCCESS, 1386 tests, skipped 1 (Task 18). The plan files were then checked mechanically: applying every new-file block and patch of Tasks 1 – 17, in order, onto `f71cb76` gives a tree identical to the dry-run branch.

**Specification** (IDTA OpenAPI files on GitHub, `github.com/admin-shell-io/aas-specs-api`: branch `main` = V3.2, `IDTA-01002-3-1-4_final` = V3.1; V3.0 from the V3.0.x SwaggerHub files):

- **Full profiles (SSP-001)** of the Submodel Repository, AAS Repository and AAS Service contain every write, `invoke`, `invoke/$value`, `invoke-async`, `invoke-async/$value`, `operation-status/{handleId}`, `operation-results/{handleId}` and `operation-results/{handleId}/$value`, the attachment and thumbnail GET/PUT/DELETE, and `/serialization`. The Concept Description Repository has only SSP-001 (Full), no read profile.
- **There is no `PUT …/$value`** (neither submodel nor element) in any version; `$value` and `$metadata` exist for `PATCH` only. There is no `PATCH` of `SubmodelElementList` items beyond the element `PATCH`.
- **PUT status codes**: V3.0 204 (and 404); V3.1 and V3.2 201 (created, with body) or 204. `POST` 201 + `Location`, 409 for an existing id/idShort. Attachment and thumbnail `PUT` 204, `DELETE` 200. `invoke-async` 202 + `Location` (V3.0 shows no header in the YAML; the clients take the handle from `Location` in every version). `operation-status` 200 (`BaseOperationResult`) while running, 302 + `Location` to the result when finished.
- **Multipart bodies** of attachment and thumbnail `PUT`: `multipart/form-data` with the parts `fileName` (text) and `file` (V3.0, V3.1); V3.2 has only `file`, the file name is the part's `filename`.
- **V3.1** names the async invocation `invoke-asnyc` (typo in the YAML); the clients use `invoke-async` in every version. The server serves only `invoke-async`.
- **`OperationRequestValueOnly.clientTimeoutDuration`** is an xs:duration (`PT10S`); V3.1+ mark it required.

**SDK clients** (used by the contract tests; unchanged by this plan):

- `SubmodelServiceClient` (`SubmodelRepositoryClient.submodel(id)`, `AasServiceClient.submodel(id)`): `invokeOperation[ValueOnly]`, `invokeOperationAsync[ValueOnly]` → `AsyncHandle` (last segment of `Location`), `getOperationStatus` → `AsyncStatus.Running(BaseOperationResult)` / `Finished` (302/303), `getOperationResult[ValueOnly]`, `awaitOperationResult[ValueOnly](path, handle, timeout, pollInterval)`; every write method; `putFile`/`getFile`/`deleteFile` for attachments. All writes and operations require SSP-001 when the profile is detected.
- `AasRepositoryClient`: `postShell`, `putShell`, `upsertShell` (201/204), `deleteShell`, `generateSerialization(…, SerializationFormat)`; `AasServiceClient`: `putAssetAdministrationShell`, `putAssetInformation`, `getThumbnail`/`findThumbnail`/`putThumbnail`/`deleteThumbnail`, `postSubmodelReference`, `deleteSubmodelReference`, `deleteSubmodel`; `ConceptDescriptionRepositoryClient`: `post…`, `put…`, `upsert…`, `delete…`.

**AAS4J 2.0.2** (checked in the dry run):

- `MessageType` (not `MessageTypeEnum`): `UNDEFINED`, `INFO`, `WARNING`, `ERROR`, `EXCEPTION`. Builders such as `DefaultOperation.Builder.inputVariables` take a `List`, no varargs.
- `OperationRequestValueOnly` of `aas.core` holds a `java.time.Duration`; the AAS4J mapper has no `jsr310` module, so the server reads `$value` operation requests as a JSON tree (Task 8).
- `aas4j-dataformat-aasx` packs only files whose path is absolute (`/aasx/…`): a relative `path` is skipped with a warning by its `PackagingURIHelper`. It needs `commons-compress` 1.28 (through `poi-ooxml` 5.5.1); Testcontainers brings 1.24 into the Spring test class path, which fails with `NoSuchMethodError` — the Spring module pins `commons-compress` 1.28.0 in test scope (Task 13).
- XML output uses the prefix `aas:` (`<aas:environment …>`).

**Spring 7.1:** a `multipart/form-data` request is consumed by the servlet container's multipart support when the application reads `getParts()`; `getInputStream()` may be empty afterwards. The adapter therefore reads the parts itself and hands them to the core (Task 12); if the container cannot parse them (no multipart config) it hands the raw body.

**BaSyx `2.0.0-milestone-15` aas-environment** (V3.0, Task 16): answers the same write statuses as the SDK except: `PUT` of a missing submodel 404 (the SDK passes on what the provider did, the in-memory provider creates → 204); `PATCH /submodels/{id}/$value` 400 (even with the complete ValueOnly); no idShort check (`POST` with idShort `9lives` 201, `PUT` with another idShort than the path 204); `PUT …/attachment` of a Property 412 (the SDK 405). Operations are not compared (BaSyx invokes only through a configured delegation).

### Decisions

1. **Capability SPI** (`org.eclipse.slm.aas.server.core.provider`; a provider implements the read SPI and any of these):
   - `WritableSubmodelProvider extends SubmodelProvider`: abstract `PutResult putSubmodel(String submodelId, Submodel submodel, RequestContext ctx)`, `boolean deleteSubmodel(String, RequestContext)`; defaults (on top of `getSubmodel` + `putSubmodel`, through `SubmodelEdits`) `Submodel createSubmodel(Submodel, ctx)`, `IdShortPath createSubmodelElement(String submodelId, IdShortPath parent, SubmodelElement element, ctx)` (returns the path of the new element, for list items with the index), `PutResult putSubmodelElement(String, IdShortPath, SubmodelElement, ctx)`, `boolean deleteSubmodelElement(String, IdShortPath, ctx)`. Providers override them for efficient storage.
   - `OperationProvider extends SubmodelProvider`: `OperationResult invokeOperation(String submodelId, IdShortPath path, Operation operation, OperationRequest request, RequestContext ctx)` — synchronous; the SDK provides async itself (Decision 9).
   - `AttachmentProvider extends SubmodelProvider`: `Optional<Attachment> getAttachment(submodelId, path, File file, ctx)`, `void putAttachment(submodelId, path, File file, Attachment attachment, ctx)` (the provider also updates the File's `value`/`contentType` if it stores them), `boolean deleteAttachment(submodelId, path, File file, ctx)`. Only for `File` elements; Blob content lives in the model (Decision 6).
   - `WritableShellProvider extends ShellProvider`: abstract `putShell`, `deleteShell`; defaults `createShell`, `putAssetInformation`, `addSubmodelReference`, `deleteSubmodelReference` (on top of `getShell` + `putShell`).
   - `ThumbnailProvider extends ShellProvider`: `getThumbnail`, `putThumbnail`, `deleteThumbnail`.
   - `WritableConceptDescriptionProvider extends ConceptDescriptionProvider`: abstract `putConceptDescription`, `deleteConceptDescription`; default `createConceptDescription`.
   - `PutResult { CREATED, REPLACED }`.
2. **Served methods** (`Capabilities`, `Route.disposition(method, capabilities)`): a method that the specification defines and the read profiles do not serve is served for an endpoint if at least one provider of the kind has the capability (table in the `Capabilities` javadoc); otherwise 501 as before. Per request the handler checks the provider of the addressed resource: no provider for the id is 404 (400 for `POST`, where the id comes from the body), a provider without the capability 501. Superpath writes (`/shells/{aasId}/submodels/{smId}/…`, `/aas/submodels/{smId}/…`) first require the reference (404).
3. **Status codes** (table below). `PUT` returns what the provider says: `CREATED` → 201 with `Location` (the request URL) and body on V3.1/V3.2, 204 on V3.0 (its YAML has no 201); `REPLACED` → 204.
4. **Strict idShort** (`IdShortRules`): the idShort of every written element (recursively), and of shells and concept descriptions if set, must match `[A-Za-z][A-Za-z0-9_-]*` (400); items of a `SubmodelElementList` may have none. Path and body must agree (id and idShort, 400).
5. **PATCH** (`Patches`): the normal form merges the top-level JSON attributes of the body into the current resource (a different `modelType` is 400); `$metadata` merges and then restores the value attributes of the model type; `$value` applies the ValueOnly through `ValueOnlyMapper.applyValues` (`ValueOnlyMappingException` 400; Operation and Capability 400).
6. **Attachments.** `File`: through `AttachmentProvider` (501 without); `GET` 404 if the provider has no content; the fallback file name is the last segment of the File's `value`. `Blob`: the SDK sets (`PUT`) or clears (`DELETE`) `value` and `contentType` on a copy and writes it with `putSubmodelElement` (`WritableSubmodelProvider`, 501 without). Any other element 405. `PUT` 204, `DELETE` 200.
7. **Request bodies** (`RequestBodies`): JSON read with the AAS4J mapper (400 with the parser message; empty body 400). Multipart: `AasRequest.formParts()` if the adapter parsed the parts, otherwise `MultipartForm` parses the raw body (RFC 7578; `filename*` wins over `filename`). The file name comes from the part `fileName` (V3.0/V3.1), else from the `file` part's file name (V3.2); a missing `file` part is 400. No size limit in the SDK (the container's limits apply).
8. **Shell writes.** `POST …/submodel-refs` 409 if the merged list (own and contributed) already contains the submodel, 400 without a `Submodel` key; `Location` is the superpath submodel URL (`/aas/submodels/{id}` in the AAS Service form). `DELETE …/submodel-refs/{id}` removes the shell's own reference; a contributed one (`submodelIdsOf`) is 409, none 404. `DELETE /shells/{aasId}/submodels/{smId}`: reference required (404), the submodel provider must be writable, and the shell provider too if the reference is the shell's own (501); the submodel is deleted, then the own reference. Thumbnail `GET`: with a `ThumbnailProvider` its content (404 if none); without one 404 if the shell has no `defaultThumbnail`, else 501 (as in phase 3).
9. **Operations.** Sync: `OperationCalls.target` (404 submodel/element, 405 not an `Operation`, 501 no `OperationProvider`), read the request (full: AAS4J; `$value`: JSON tree, arguments applied to copies of the operation's variables, `clientTimeoutDuration` as xs:duration, 400 if invalid), normalize the result (`null` → `success: true`; missing or non-final state → `Completed`) and write it as `OperationResult` or `OperationResultValueOnly` (messages with `messageType` `Error` etc., `NON_NULL`). Exceptions of the provider are answered like any other (an `AasServerException` with its status, else 500). Async: Decision 10.
10. **Async operations** (public `endpoint/AsyncOperations`, set with `AasEndpoint.Builder.asyncOperations(…)`; internal `AsyncExecutions`):
    - Settings: `executor` (default a virtual thread per call), `defaultTimeout` 1 h (for requests without `clientTimeoutDuration`), `resultTtl` 10 min (after finishing), `maxOperations` 1000 (running plus not expired; more is 503), `clock`.
    - `POST …/invoke-async[/$value]`: 202 + `Location: …/operation-status/{handleId}`; the handle is a random UUID bound to submodel id, idShort path and the principal's name (`null` without principal); a request for another operation or by another principal is 404, as an unknown or expired handle.
    - States: `Initiated` until the executor starts the call, `Running`, then the normalized result's state; a thrown `AasServerException` → `Failed` with its message; another `RuntimeException` → `Failed` with a correlation id (logged with the stack trace); an `Error` → `Failed`, then rethrown on the executor thread; timeout → `Timeout` and the call is interrupted (`FutureTask.cancel(true)`), its late result ignored.
    - `GET …/operation-status/{h}`: 200 with a `BaseOperationResult` (`executionState`) while not finished; 302 with `Location: …/operation-results/{h}` (`/$value` if started with `$value`) and no body when finished. `GET …/operation-results/{h}[/$value]`: 200 with the result in the requested form; while running, the current state with `success: false`.
    - Expiry is checked on every access (no background thread). Executions are in memory per endpoint and JVM.
11. **`/serialization`** (`ServiceReads.format`): the first `Accept` media range the server knows wins: `*/*`, `application/*`, `application/json` or none → JSON; `application/xml`, `text/xml` → XML; `application/asset-administration-shell-package+xml`, `application/aas+zip` → AASX (`Content-Type` `SerializationFormat.AASX.mediaType(version)`, `Content-Disposition: attachment; filename="environment.aasx"`); nothing known → 501 (as before for XML/AASX). XML and AASX need `aas4j-dataformat-xml` / `-aasx` (optional dependencies of `aas.server.core`, loaded by class name in `EnvironmentWriters`; 501 if absent). AASX contains the File contents of `AttachmentProvider`s and the thumbnails of `ThumbnailProvider`s of the serialized shells and submodels, for absolute paths only (AAS4J cannot pack relative ones).
12. **`/description`** (`ServedProfiles`, "every provider" rule): Submodel Repository SSP-001 if every submodel provider is `WritableSubmodelProvider`, `OperationProvider` and `AttachmentProvider`, else SSP-002; AAS Repository and AAS Service SSP-001 if every shell provider is `WritableShellProvider` and `ThumbnailProvider` and the submodel providers qualify as above (or there are none), else SSP-002; Concept Description Repository SSP-001 if there are concept description providers and all are `WritableConceptDescriptionProvider`, else nothing. A mixed endpoint serves the writes of its writable providers but announces only the read profile, so detecting clients refuse writes there (open question 2).
13. **Spring adapter.** `SpringAasRequests` passes `servlet.getParts()` as `FormPart`s for `multipart/form-data` (null on `IOException`, `ServletException` or `IllegalStateException`; the core then parses the body). The test application gets three writable endpoints `/w30/{tenant}`, `/w31`, `/w32` with in-memory providers (`MemorySubmodelProvider` with every submodel capability, `MemoryShellProvider` with shell and thumbnail capabilities, `MemoryConceptDescriptionProvider`), the AAS Service form and `AsyncOperations` with a 30 s default timeout; the read-only endpoints `/v30`, `/v31`, `/v32` are unchanged and keep answering 501.

### Status codes

As in phases 2 and 3 (400 malformed, 404 unknown, 405 + `Allow` for methods the specification does not define, 501 for defined but unserved methods, 500 with correlation id). New:

| Situation | Status |
|---|---|
| `POST /submodels`, `/shells`, `/concept-descriptions`, `…/submodel-elements[/{path}]` | 201 + `Location` + body |
| `POST` of an existing id / idShort; `POST …/submodel-refs` of a referenced submodel | 409 |
| `POST` without `id`; no provider handles the id of the body | 400 |
| `PUT` of a resource (provider `REPLACED`; or `CREATED` on V3.0) | 204 |
| `PUT` with provider result `CREATED` on V3.1/V3.2 | 201 + `Location` (request URL) + body |
| `PUT` body id / idShort differs from the path; idShort not `[A-Za-z][A-Za-z0-9_-]*` | 400 |
| `PATCH` (normal, `$metadata`, `$value`) | 204; other `modelType` or unfit ValueOnly 400 |
| `DELETE` of a resource | 204; 404 if the provider found nothing |
| Attachment / thumbnail `PUT` | 204 |
| Attachment / thumbnail `DELETE` | 200 |
| Attachment of an element that is no File or Blob | 405 |
| `DELETE …/submodel-refs/{id}` of a contributed reference | 409 |
| Provider of the resource lacks the capability | 501 |
| `invoke` / `invoke/$value` | 200 + `OperationResult` / `OperationResultValueOnly` |
| `invoke` on an element that is no `Operation` | 405 |
| `invoke-async[/$value]` | 202 + `Location: …/operation-status/{handleId}` |
| `invoke-async` with `maxOperations` executions kept | 503 |
| `operation-status/{h}` running / finished | 200 `BaseOperationResult` / 302 + `Location` to the result |
| unknown, expired or foreign handle | 404 |
| `clientTimeoutDuration` not an xs:duration or not positive | 400 |
| `/serialization` with an unknown `Accept`, or XML/AASX without the AAS4J module | 501 |

### Routes of phase 4

Paths are relative to the endpoint's base path; every submodel route also exists below `/shells/{aasId}/submodels/{smId}` and `/aas/submodels/{smId}` (after the reference check). "Capability" is what a provider needs for the route; without it on every provider of the kind the route answers 501 (as in phase 3).

| Method | Path | Capability | Success | Notes |
|---|---|---|---|---|
| POST | `/submodels` | `WritableSubmodelProvider` | 201 | `createSubmodel` |
| PUT | `/submodels/{smId}` | `WritableSubmodelProvider` | 204 / 201 | `putSubmodel` |
| PATCH | `/submodels/{smId}`, `…/$metadata`, `…/$value` | `WritableSubmodelProvider` | 204 | Decision 5 |
| DELETE | `/submodels/{smId}` | `WritableSubmodelProvider` | 204 | |
| POST | `/submodels/{smId}/submodel-elements`, `…/submodel-elements/{path}` | `WritableSubmodelProvider` | 201 | `createSubmodelElement`; `Location` with the returned path |
| PUT | `…/submodel-elements/{path}` | `WritableSubmodelProvider` | 204 / 201 | `putSubmodelElement` |
| PATCH | `…/submodel-elements/{path}`, `…/$metadata`, `…/$value` | `WritableSubmodelProvider` | 204 | |
| DELETE | `…/submodel-elements/{path}` | `WritableSubmodelProvider` | 204 | |
| GET, PUT, DELETE | `…/submodel-elements/{path}/attachment` | File: `AttachmentProvider`; Blob: `WritableSubmodelProvider` (GET of Blobs always) | 200 / 204 / 200 | Decision 6 |
| POST | `…/{path}/invoke`, `…/invoke/$value` | `OperationProvider` | 200 | |
| POST | `…/{path}/invoke-async`, `…/invoke-async/$value` | `OperationProvider` | 202 | |
| GET | `…/{path}/operation-status/{handleId}` | `OperationProvider` | 200 / 302 | |
| GET | `…/{path}/operation-results/{handleId}`, `…/$value` | `OperationProvider` | 200 | |
| POST | `/shells` | `WritableShellProvider` | 201 | |
| PUT, DELETE | `/shells/{aasId}`; PUT `/aas` | `WritableShellProvider` | 204 / 201; 204 | |
| PUT | `…/asset-information` | `WritableShellProvider` | 204 | |
| PUT, DELETE | `…/asset-information/thumbnail` (GET: Decision 8) | `ThumbnailProvider` | 204 / 200 | |
| POST | `…/submodel-refs` | `WritableShellProvider` | 201 | Decision 8 |
| DELETE | `…/submodel-refs/{smId}` | `WritableShellProvider` | 204 | |
| DELETE | `/shells/{aasId}/submodels/{smId}`, `/aas/submodels/{smId}` | `WritableSubmodelProvider` (+ `WritableShellProvider` for an own reference) | 204 | deletes the submodel and the own reference |
| POST | `/concept-descriptions` | `WritableConceptDescriptionProvider` | 201 | |
| PUT, DELETE | `/concept-descriptions/{cdId}` | `WritableConceptDescriptionProvider` | 204 / 201; 204 | |
| GET | `/serialization` | – (XML/AASX: AAS4J modules) | 200 | Decision 11 |

---

## File structure

```
aas.server/aas.server.core/pom.xml                      (+ optional aas4j-dataformat-xml, -aasx: Task 10)
pom.xml                                                 (dependencyManagement aas4j-dataformat-xml: Task 10)
aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/
├── provider/   PutResult, WritableSubmodelProvider, OperationProvider, AttachmentProvider,
│               WritableShellProvider, ThumbnailProvider, WritableConceptDescriptionProvider          (Task 1)
├── http/       FormPart, AasRequest (+formParts)                                                     (Task 3)
├── endpoint/   AsyncOperations, AasEndpoint (+asyncOperations)                                       (Task 9)
├── internal/model/    SubmodelEdits, ElementTree (+childrenList) (Task 1); Patches, IdShortRules (Task 4)
├── internal/routing/  Capabilities, Route, RouteKind (+INVOKE_ASYNC), RouteParser, ModifierRules (Task 2);
│                      ShellResolver, ConceptDescriptionResolver (+providerFor) (Tasks 6, 7)
├── internal/json/     AasServerJson (+read(byte[]), tree, fromTree)                                  (Tasks 3, 4)
├── internal/handler/  MultipartForm, RequestBodies (Task 3); Locations, SubmodelWrites (Task 4);
│                      AttachmentResponses, AttachmentWrites, SubmodelReads (Task 5);
│                      ShellWrites, ShellReads (Task 6); ConceptDescriptionWrites (Task 7);
│                      OperationCalls, Operations (Task 8); AsyncExecutions (Task 9); ServiceReads (Task 10)
├── internal/serialization/ EnvironmentWriter, EnvironmentWriters, XmlEnvironmentWriter,
│                      AasxEnvironmentWriter                                                          (Task 10)
├── internal/error/    ErrorResponses (+unavailable)                                                  (Task 9)
├── internal/description/ ServedProfiles                                                              (Task 11)
└── handler/    AasEndpointHandler (write dispatch)                                                   (Tasks 2 – 9)
aas.server/aas.server.core/src/test/java/org/eclipse/slm/aas/server/core/
├── testing/    MemoryProviders (Tasks 4 – 8), TestSubmodels (+operations, Task 8)
└── …           tests per package (Tasks 1 – 11)
aas.server/aas.server.spring/
├── pom.xml     (test: aas4j-dataformat-xml, -aasx, commons-compress 1.28.0: Task 13)
├── src/main/…/SpringAasRequests (+formParts)                                                         (Task 12)
└── src/test/…  Memory*Provider, TestApplication (/w30, /w31, /w32), contract tests                   (Tasks 12 – 16)
docs/superpowers/specs/2026-12-04-aas-server-redesign-design.md                                     (Task 17)
```

No new module, no BOM change (the server modules are already in `aas.bom`; the AAS4J format modules are optional and managed in the root `pom.xml`).

Test counts after each task (the task command's `Tests run` total for the module it runs, and the whole reactor):

| After task | New or changed tests | Command total | Reactor total (skipped 1) |
|---|---|---|---|
| 1 | `SubmodelEditsTest` 3, `WritableProviderDefaultsTest` 2 | 199 | 1305 |
| 2 | `RouteParserTest` +1, `ModifierRulesTest` +1 (others adapted) | 201 | 1307 |
| 3 | `RequestBodiesTest` 3 | 204 | 1310 |
| 4 | `SubmodelWritesHandlerTest` 8 | 212 | 1318 |
| 5 | `AttachmentHandlerTest` 3 (`AasEndpointHandlerTest` adapted) | 215 | 1321 |
| 6 | `ShellWritesHandlerTest` 4 | 219 | 1325 |
| 7 | `ConceptDescriptionWritesHandlerTest` 1 | 220 | 1326 |
| 8 | `OperationHandlerTest` 3 | 223 | 1329 |
| 9 | `AsyncOperationHandlerTest` 4 | 227 | 1333 |
| 10 | `SerializationFormatsTest` 3, `EnvironmentWritersTest` 1 (`AasEndpointHandlerTest` adapted) | 231 | 1337 |
| 11 | `ServedProfilesTest` +1 (×3 versions) | 234 | 1340 |
| 12 | `SpringAasRequestsTest` +1, `WritableEndpointHttpTest` 2 | 133 (`aas.server.spring`) | 1343 |
| 13 | `WritableSubmodelContractTest` 5 × 3 versions | 148 | 1358 |
| 14 | `OperationContractTest` 3 × 3 versions | 157 | 1367 |
| 15 | `WritableShellContractTest` 6 × 3 versions (`WritableEndpointHttpTest` changed) | 175 | 1385 |
| 16 | `BasyxWriteComparisonTest` 1 | 176 | 1386 |
| 17 | – (docs) | – | 1386 |

## Tasks

### Task 1: Capability interfaces and submodel edits

The public SPI of Decision 1 and the internal `SubmodelEdits` that the element-write defaults of `WritableSubmodelProvider` use: insert below a submodel, collection, list or entity (404 parent, 409 duplicate idShort, 400 parent without children or element without idShort outside a list), replace and remove by path; all on a deep copy. `ElementTree.childrenList` returns the mutable child list of a container. Nothing is routed yet.

**Files:**
- Modify: `aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/model/ElementTree.java`
- Create: `aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/model/SubmodelEdits.java`
- Create: `aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/provider/AttachmentProvider.java`
- Create: `aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/provider/OperationProvider.java`
- Create: `aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/provider/PutResult.java`
- Create: `aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/provider/ThumbnailProvider.java`
- Create: `aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/provider/WritableConceptDescriptionProvider.java`
- Create: `aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/provider/WritableShellProvider.java`
- Create: `aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/provider/WritableSubmodelProvider.java`
- Create: `aas.server/aas.server.core/src/test/java/org/eclipse/slm/aas/server/core/internal/model/SubmodelEditsTest.java`
- Create: `aas.server/aas.server.core/src/test/java/org/eclipse/slm/aas/server/core/provider/WritableProviderDefaultsTest.java`

- [ ] **Step 1: Write the failing tests**

Apply the patches with `git apply` (or make the same edits by hand) and create the new files exactly as shown.

`aas.server/aas.server.core/src/test/java/org/eclipse/slm/aas/server/core/internal/model/SubmodelEditsTest.java` (new, complete content):

```java
package org.eclipse.slm.aas.server.core.internal.model;

import org.eclipse.digitaltwin.aas4j.v3.model.DataTypeDefXsd;
import org.eclipse.digitaltwin.aas4j.v3.model.Entity;
import org.eclipse.digitaltwin.aas4j.v3.model.SubmodelElementCollection;
import org.eclipse.digitaltwin.aas4j.v3.model.SubmodelElementList;
import org.eclipse.slm.aas.server.core.error.BadRequestException;
import org.eclipse.slm.aas.server.core.error.ConflictException;
import org.eclipse.slm.aas.server.core.error.NotFoundException;
import org.eclipse.slm.aas.server.core.provider.IdShortPath;
import org.eclipse.slm.aas.server.core.provider.PutResult;
import org.eclipse.slm.aas.server.core.testing.TestSubmodels;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SubmodelEditsTest {

    private final org.eclipse.digitaltwin.aas4j.v3.model.Submodel nameplate = TestSubmodels.nameplate();

    @Test
    void insertsIntoTheSubmodelCollectionsEntitiesAndListsOfACopy() {
        var top = SubmodelEdits.insert(nameplate, null, TestSubmodels.property("Pressure", DataTypeDefXsd.INT, "3"));
        assertThat(top.path()).hasToString("Pressure");
        assertThat(IdShortPath.parse("Pressure").find(top.submodel())).isPresent();
        assertThat(IdShortPath.parse("Pressure").find(nameplate)).isEmpty();

        var nested = SubmodelEdits.insert(nameplate, IdShortPath.parse("Nameplate.Address"),
                TestSubmodels.property("Zip", DataTypeDefXsd.STRING, "10115"));
        assertThat(nested.path()).hasToString("Nameplate.Address.Zip");
        assertThat(((SubmodelElementCollection) IdShortPath.parse("Nameplate.Address").find(nested.submodel())
                .orElseThrow()).getValue()).hasSize(2);

        var statement = SubmodelEdits.insert(nameplate, IdShortPath.parse("Device"),
                TestSubmodels.property("Mode", DataTypeDefXsd.STRING, "auto"));
        assertThat(((Entity) IdShortPath.parse("Device").find(statement.submodel()).orElseThrow()).getStatements())
                .hasSize(2);

        var item = SubmodelEdits.insert(nameplate, IdShortPath.parse("Readings"),
                TestSubmodels.property(null, DataTypeDefXsd.INT, "3"));
        assertThat(item.path()).hasToString("Readings[2]");
        assertThat(((SubmodelElementList) IdShortPath.parse("Readings").find(item.submodel()).orElseThrow())
                .getValue()).hasSize(3);
    }

    @Test
    void refusesDuplicatesMissingParentsAndNonContainers() {
        assertThatThrownBy(() -> SubmodelEdits.insert(nameplate, null,
                TestSubmodels.property("Temperature", DataTypeDefXsd.INT, "1")))
                .isInstanceOf(ConflictException.class).hasMessageContaining("Temperature");
        assertThatThrownBy(() -> SubmodelEdits.insert(nameplate, IdShortPath.parse("Missing"),
                TestSubmodels.property("A", DataTypeDefXsd.INT, "1"))).isInstanceOf(NotFoundException.class);
        assertThatThrownBy(() -> SubmodelEdits.insert(nameplate, IdShortPath.parse("Temperature"),
                TestSubmodels.property("A", DataTypeDefXsd.INT, "1"))).isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> SubmodelEdits.insert(nameplate, null,
                TestSubmodels.property(null, DataTypeDefXsd.INT, "1"))).isInstanceOf(BadRequestException.class);
    }

    @Test
    void replacesOrAddsAndRemoves() {
        var replaced = SubmodelEdits.replace(nameplate, IdShortPath.parse("Nameplate.Serial"),
                TestSubmodels.property("Serial", DataTypeDefXsd.STRING, "SN-2"));
        assertThat(replaced.result()).isEqualTo(PutResult.REPLACED);
        assertThat(IdShortPath.parse("Nameplate.Serial").find(replaced.submodel()).orElseThrow())
                .extracting("value").isEqualTo("SN-2");

        var added = SubmodelEdits.replace(nameplate, IdShortPath.parse("Nameplate.Batch"),
                TestSubmodels.property("Batch", DataTypeDefXsd.STRING, "B-1"));
        assertThat(added.result()).isEqualTo(PutResult.CREATED);

        var item = SubmodelEdits.replace(nameplate, IdShortPath.parse("Readings[0]"),
                TestSubmodels.property(null, DataTypeDefXsd.INT, "7"));
        assertThat(IdShortPath.parse("Readings[0]").find(item.submodel()).orElseThrow()).extracting("value")
                .isEqualTo("7");
        assertThatThrownBy(() -> SubmodelEdits.replace(nameplate, IdShortPath.parse("Readings[5]"),
                TestSubmodels.property(null, DataTypeDefXsd.INT, "7"))).isInstanceOf(NotFoundException.class);
        assertThatThrownBy(() -> SubmodelEdits.replace(nameplate, IdShortPath.parse("Missing.A"),
                TestSubmodels.property("A", DataTypeDefXsd.INT, "7"))).isInstanceOf(NotFoundException.class);

        assertThat(SubmodelEdits.remove(nameplate, IdShortPath.parse("Nameplate.Address.City")).orElseThrow())
                .satisfies(s -> assertThat(IdShortPath.parse("Nameplate.Address.City").find(s)).isEmpty());
        assertThat(SubmodelEdits.remove(nameplate, IdShortPath.parse("Readings[1]")).orElseThrow())
                .satisfies(s -> assertThat(IdShortPath.parse("Readings[1]").find(s)).isEmpty());
        assertThat(SubmodelEdits.remove(nameplate, IdShortPath.parse("Missing"))).isEmpty();
        assertThat(SubmodelEdits.remove(nameplate, IdShortPath.parse("Readings[9]"))).isEmpty();
        assertThat(IdShortPath.parse("Nameplate.Address.City").find(nameplate)).isPresent();
    }
}
```

`aas.server/aas.server.core/src/test/java/org/eclipse/slm/aas/server/core/provider/WritableProviderDefaultsTest.java` (new, complete content):

```java
package org.eclipse.slm.aas.server.core.provider;

import org.eclipse.digitaltwin.aas4j.v3.model.AssetAdministrationShell;
import org.eclipse.digitaltwin.aas4j.v3.model.AssetKind;
import org.eclipse.digitaltwin.aas4j.v3.model.DataTypeDefXsd;
import org.eclipse.digitaltwin.aas4j.v3.model.Submodel;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultAssetInformation;
import org.eclipse.slm.aas.server.core.testing.TestShells;
import org.eclipse.slm.aas.server.core.testing.TestSubmodels;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

import static org.assertj.core.api.Assertions.assertThat;

/** The read-modify-write defaults of {@link WritableSubmodelProvider} and {@link WritableShellProvider}. */
class WritableProviderDefaultsTest {

    private static final RequestContext CTX = RequestContext.of(org.eclipse.slm.aas.core.version.ApiVersion.V3_2);

    /** Implements only the abstract methods. */
    static final class Submodels implements WritableSubmodelProvider {

        final Map<String, Submodel> store = new ConcurrentHashMap<>();
        int puts;

        @Override
        public boolean handles(String submodelId) {
            return true;
        }

        @Override
        public Optional<Submodel> getSubmodel(String submodelId, RequestContext ctx) {
            return Optional.ofNullable(store.get(submodelId));
        }

        @Override
        public PutResult putSubmodel(String submodelId, Submodel submodel, RequestContext ctx) {
            puts++;
            return store.put(submodelId, submodel) == null ? PutResult.CREATED : PutResult.REPLACED;
        }

        @Override
        public boolean deleteSubmodel(String submodelId, RequestContext ctx) {
            return store.remove(submodelId) != null;
        }
    }

    static final class Shells implements WritableShellProvider {

        final Map<String, AssetAdministrationShell> store = new ConcurrentHashMap<>();

        @Override
        public boolean handles(String shellId) {
            return true;
        }

        @Override
        public Optional<AssetAdministrationShell> getShell(String shellId, RequestContext ctx) {
            return Optional.ofNullable(store.get(shellId));
        }

        @Override
        public PutResult putShell(String shellId, AssetAdministrationShell shell, RequestContext ctx) {
            return store.put(shellId, shell) == null ? PutResult.CREATED : PutResult.REPLACED;
        }

        @Override
        public boolean deleteShell(String shellId, RequestContext ctx) {
            return store.remove(shellId) != null;
        }
    }

    @Test
    void elementWritesReadModifyAndPutTheSubmodel() {
        var provider = new Submodels();
        var created = provider.createSubmodel(TestSubmodels.nameplate(), CTX);
        assertThat(created.getId()).isEqualTo("urn:test:sm:nameplate");
        var id = created.getId();

        assertThat(provider.createSubmodelElement(id, IdShortPath.parse("Nameplate"),
                TestSubmodels.property("Batch", DataTypeDefXsd.STRING, "B"), CTX)).hasToString("Nameplate.Batch");
        assertThat(provider.putSubmodelElement(id, IdShortPath.parse("Temperature"),
                TestSubmodels.property("Temperature", DataTypeDefXsd.DOUBLE, "30"), CTX)).isEqualTo(PutResult.REPLACED);
        assertThat(provider.deleteSubmodelElement(id, IdShortPath.parse("Limits"), CTX)).isTrue();
        assertThat(provider.deleteSubmodelElement(id, IdShortPath.parse("Limits"), CTX)).isFalse();
        assertThat(provider.deleteSubmodelElement("urn:missing", IdShortPath.parse("Limits"), CTX)).isFalse();

        var stored = provider.store.get(id);
        assertThat(IdShortPath.parse("Nameplate.Batch").find(stored)).isPresent();
        assertThat(IdShortPath.parse("Temperature").find(stored).orElseThrow()).extracting("value").isEqualTo("30");
        assertThat(IdShortPath.parse("Limits").find(stored)).isEmpty();
        assertThat(provider.puts).isEqualTo(4);
    }

    @Test
    void shellDefaultsChangeAssetInformationAndOwnReferences() {
        var provider = new Shells();
        provider.createShell(TestShells.shell("urn:aas:1", "One", "urn:sm:a"), CTX);

        provider.putAssetInformation("urn:aas:1", new DefaultAssetInformation.Builder().assetKind(AssetKind.TYPE)
                .globalAssetId("urn:asset:2").build(), CTX);
        provider.addSubmodelReference("urn:aas:1", TestShells.submodelReference("urn:sm:b"), CTX);
        assertThat(provider.deleteSubmodelReference("urn:aas:1", "urn:sm:a", CTX)).isTrue();
        assertThat(provider.deleteSubmodelReference("urn:aas:1", "urn:sm:a", CTX)).isFalse();

        var shell = provider.store.get("urn:aas:1");
        assertThat(shell.getAssetInformation().getGlobalAssetId()).isEqualTo("urn:asset:2");
        assertThat(shell.getSubmodels()).containsExactly(TestShells.submodelReference("urn:sm:b"));
    }
}
```

- [ ] **Step 2: Run them and see them fail**

```bash
mvn -B verify -Dgpg.skip=true -pl aas.server/aas.server.core -am \
    -Dtest='org.eclipse.slm.aas.server.**' -Dsurefire.failIfNoSpecifiedTests=false \
    2>&1 | grep -E 'Tests run: [0-9]+, Failures: [0-9]+, Errors: [0-9]+, Skipped: [0-9]+$|BUILD'
```

Expected: a compilation error (`cannot find symbol` for the types and methods this task adds), `BUILD FAILURE`.

- [ ] **Step 3: Implement**

`aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/model/ElementTree.java` (patch):

```diff
diff --git a/aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/model/ElementTree.java b/aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/model/ElementTree.java
index 9a58987..ffe400f 100644
--- a/aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/model/ElementTree.java
+++ b/aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/model/ElementTree.java
@@ -39,6 +39,21 @@ public final class ElementTree {
                 : children.stream().filter(Objects::nonNull).<SubmodelElement>map(c -> c).toList();
     }
 
+    /**
+     * The child list of a container itself (not a copy), for edits on a copy: the {@code value} of collections and
+     * lists, the {@code statements} of entities, the {@code annotations} of annotated relationships; {@code null}
+     * for other elements or if the list is not set.
+     */
+    public static List<? extends SubmodelElement> childrenList(SubmodelElement element) {
+        return switch (element) {
+            case SubmodelElementCollection collection -> collection.getValue();
+            case SubmodelElementList list -> list.getValue();
+            case Entity entity -> entity.getStatements();
+            case AnnotatedRelationshipElement relationship -> relationship.getAnnotations();
+            default -> null;
+        };
+    }
+
     /** Removes all children of an element (in place; call it on a copy). */
     public static void removeChildren(SubmodelElement element) {
         switch (element) {
```

`aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/model/SubmodelEdits.java` (new, complete content):

```java
package org.eclipse.slm.aas.server.core.internal.model;

import org.eclipse.digitaltwin.aas4j.v3.model.AnnotatedRelationshipElement;
import org.eclipse.digitaltwin.aas4j.v3.model.DataElement;
import org.eclipse.digitaltwin.aas4j.v3.model.Entity;
import org.eclipse.digitaltwin.aas4j.v3.model.Submodel;
import org.eclipse.digitaltwin.aas4j.v3.model.SubmodelElement;
import org.eclipse.digitaltwin.aas4j.v3.model.SubmodelElementCollection;
import org.eclipse.digitaltwin.aas4j.v3.model.SubmodelElementList;
import org.eclipse.slm.aas.server.core.error.BadRequestException;
import org.eclipse.slm.aas.server.core.error.ConflictException;
import org.eclipse.slm.aas.server.core.error.NotFoundException;
import org.eclipse.slm.aas.server.core.internal.json.AasServerJson;
import org.eclipse.slm.aas.server.core.provider.IdShortPath;
import org.eclipse.slm.aas.server.core.provider.PutResult;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Element edits on a deep copy of a submodel, for the default element writes of {@code WritableSubmodelProvider}
 * and for the checks of the SDK. The argument is never modified. Containers are collections ({@code value}), lists
 * ({@code value}, addressed by index), entities ({@code statements}) and annotated relationships
 * ({@code annotations}, data elements only).
 *
 * <p><b>Internal:</b> used by the server core; not part of the public API and may change without notice.
 */
public final class SubmodelEdits {

    /** A changed copy and the path of the added element. */
    public record Inserted(Submodel submodel, IdShortPath path) {
    }

    /** A changed copy and whether the element was added or replaced. */
    public record Replaced(Submodel submodel, PutResult result) {
    }

    private SubmodelEdits() {
    }

    /**
     * Adds {@code element} to the submodel ({@code parent == null}) or to the container at {@code parent}.
     *
     * @throws NotFoundException   if the parent does not exist
     * @throws BadRequestException if the parent cannot contain elements, or the element has no idShort outside of a
     *                             list
     * @throws ConflictException   if the container already has an element with this idShort
     */
    public static Inserted insert(Submodel submodel, IdShortPath parent, SubmodelElement element) {
        Objects.requireNonNull(element, "element");
        var copy = AasServerJson.shared().copy(submodel, Submodel.class);
        var newElement = AasServerJson.shared().copy(element, SubmodelElement.class);
        if (parent == null) {
            if (copy.getSubmodelElements() == null) {
                copy.setSubmodelElements(new ArrayList<>());
            }
            requireUniqueIdShort(copy.getSubmodelElements(), newElement, "submodel '" + copy.getId() + "'");
            copy.getSubmodelElements().add(newElement);
            return new Inserted(copy, new IdShortPath(List.of(new IdShortPath.Key(newElement.getIdShort()))));
        }
        var container = parent.find(copy).orElseThrow(() -> new NotFoundException("Submodel element '" + parent
                + "' not found in submodel '" + copy.getId() + "'"));
        if (container instanceof SubmodelElementList list) {
            if (list.getValue() == null) {
                list.setValue(new ArrayList<>());
            }
            list.getValue().add(newElement);
            return new Inserted(copy, parent.item(list.getValue().size() - 1));
        }
        var children = keyedChildren(container, newElement, parent);
        requireUniqueIdShort(children, newElement, "'" + parent + "'");
        children.add(newElement);
        return new Inserted(copy, parent.child(newElement.getIdShort()));
    }

    /**
     * Replaces the element at {@code path}, or adds it if its parent exists and it does not (keyed paths only).
     *
     * @throws NotFoundException   if the parent does not exist or a list index is out of range
     * @throws BadRequestException if the parent cannot contain elements
     */
    public static Replaced replace(Submodel submodel, IdShortPath path, SubmodelElement element) {
        Objects.requireNonNull(element, "element");
        var copy = AasServerJson.shared().copy(submodel, Submodel.class);
        var newElement = AasServerJson.shared().copy(element, SubmodelElement.class);
        var segments = path.segments();
        var last = segments.getLast();
        List<SubmodelElement> siblings;
        if (segments.size() == 1) {
            if (copy.getSubmodelElements() == null) {
                copy.setSubmodelElements(new ArrayList<>());
            }
            siblings = copy.getSubmodelElements();
        } else {
            var parentPath = new IdShortPath(segments.subList(0, segments.size() - 1));
            var parent = parentPath.find(copy).orElseThrow(() -> new NotFoundException("Submodel element '"
                    + parentPath + "' not found in submodel '" + copy.getId() + "'"));
            if (last instanceof IdShortPath.Index index) {
                if (!(parent instanceof SubmodelElementList list) || list.getValue() == null
                        || index.index() >= list.getValue().size()) {
                    throw new NotFoundException("Submodel element '" + path + "' not found in submodel '"
                            + copy.getId() + "'");
                }
                list.getValue().set(index.index(), newElement);
                return new Replaced(copy, PutResult.REPLACED);
            }
            siblings = keyedChildren(parent, newElement, parentPath);
        }
        var idShort = ((IdShortPath.Key) last).idShort();
        for (var i = 0; i < siblings.size(); i++) {
            if (siblings.get(i) != null && idShort.equals(siblings.get(i).getIdShort())) {
                siblings.set(i, newElement);
                return new Replaced(copy, PutResult.REPLACED);
            }
        }
        siblings.add(newElement);
        return new Replaced(copy, PutResult.CREATED);
    }

    /** A copy without the element at {@code path}, or empty if it does not exist. */
    public static Optional<Submodel> remove(Submodel submodel, IdShortPath path) {
        var copy = AasServerJson.shared().copy(submodel, Submodel.class);
        var segments = path.segments();
        List<? extends SubmodelElement> siblings;
        if (segments.size() == 1) {
            siblings = copy.getSubmodelElements();
        } else {
            var parent = new IdShortPath(segments.subList(0, segments.size() - 1)).find(copy);
            if (parent.isEmpty()) {
                return Optional.empty();
            }
            siblings = segments.getLast() instanceof IdShortPath.Index
                    ? (parent.get() instanceof SubmodelElementList list ? list.getValue() : null)
                    : ElementTree.childrenList(parent.get());
        }
        if (siblings == null) {
            return Optional.empty();
        }
        switch (segments.getLast()) {
            case IdShortPath.Index index -> {
                if (index.index() >= siblings.size()) {
                    return Optional.empty();
                }
                siblings.remove(index.index());
                return Optional.of(copy);
            }
            case IdShortPath.Key key -> {
                return siblings.removeIf(e -> e != null && key.idShort().equals(e.getIdShort()))
                        ? Optional.of(copy) : Optional.empty();
            }
        }
    }

    /** The idShort-addressed child list of a container, created if missing. */
    @SuppressWarnings("unchecked")
    private static List<SubmodelElement> keyedChildren(SubmodelElement container, SubmodelElement child,
                                                       IdShortPath parentPath) {
        switch (container) {
            case SubmodelElementCollection collection -> {
                if (collection.getValue() == null) {
                    collection.setValue(new ArrayList<>());
                }
                return collection.getValue();
            }
            case Entity entity -> {
                if (entity.getStatements() == null) {
                    entity.setStatements(new ArrayList<>());
                }
                return entity.getStatements();
            }
            case AnnotatedRelationshipElement relationship -> {
                if (!(child instanceof DataElement)) {
                    throw new BadRequestException("Annotations of '" + parentPath + "' must be data elements");
                }
                if (relationship.getAnnotations() == null) {
                    relationship.setAnnotations(new ArrayList<>());
                }
                return (List<SubmodelElement>) (List<?>) relationship.getAnnotations();
            }
            default -> throw new BadRequestException("Submodel element '" + parentPath
                    + "' cannot contain elements");
        }
    }

    private static void requireUniqueIdShort(List<? extends SubmodelElement> siblings, SubmodelElement element,
                                             String container) {
        if (element.getIdShort() == null || element.getIdShort().isBlank()) {
            throw new BadRequestException("The submodel element needs an idShort");
        }
        for (var sibling : siblings) {
            if (sibling != null && element.getIdShort().equals(sibling.getIdShort())) {
                throw new ConflictException("A submodel element with idShort '" + element.getIdShort()
                        + "' already exists in " + container);
            }
        }
    }
}
```

`aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/provider/AttachmentProvider.java` (new, complete content):

```java
package org.eclipse.slm.aas.server.core.provider;

import org.eclipse.digitaltwin.aas4j.v3.model.File;
import org.eclipse.slm.aas.core.attachment.Attachment;

import java.util.Optional;

/**
 * The attachment capability of a {@link SubmodelProvider} for {@code File} elements: {@code GET}, {@code PUT}
 * ({@code multipart/form-data}) and {@code DELETE} of {@code …/submodel-elements/{idShortPath}/attachment}. A
 * {@code File} element holds only a path or URI; the provider knows where the content is. Without the capability,
 * these requests answer 501 for {@code File} elements of the provider's submodels.
 *
 * <p>{@code Blob} elements carry their content themselves: their attachment is read by every provider (phase 2)
 * and written through {@link WritableSubmodelProvider} (the SDK sets {@code value} and {@code contentType} of the
 * Blob and puts the element), not through this interface.
 *
 * <p>The SDK has checked that the element exists (404) and is a {@code File} (405) before it calls a method. Files
 * of this provider are also packed into {@code /serialization} AASX packages (see {@link #getAttachment}).
 */
public interface AttachmentProvider extends SubmodelProvider {

    /**
     * The content of the File element, or empty if it has none (answered with 404). Also called for every
     * {@code File} with a relative path value (e.g. {@code /aasx/files/manual.pdf}) when an AASX package is
     * generated; the content is stored under that path in the package.
     *
     * @param file the element as {@link #getSubmodelElement} returned it
     */
    Optional<Attachment> getAttachment(String submodelId, IdShortPath path, File file, RequestContext ctx);

    /**
     * Stores the content of the File element. The provider sets the element's {@code value} (the path under which
     * it serves the content) and {@code contentType} as it sees fit. {@code attachment.fileName()} is the name the
     * client sent (form field {@code fileName}, or the file part's {@code filename}).
     */
    void putAttachment(String submodelId, IdShortPath path, File file, Attachment attachment, RequestContext ctx);

    /**
     * Removes the content of the File element (and typically clears its {@code value}).
     *
     * @return {@code false} if there was no content (answered with 404)
     */
    boolean deleteAttachment(String submodelId, IdShortPath path, File file, RequestContext ctx);
}
```

`aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/provider/OperationProvider.java` (new, complete content):

```java
package org.eclipse.slm.aas.server.core.provider;

import org.eclipse.digitaltwin.aas4j.v3.model.Operation;
import org.eclipse.digitaltwin.aas4j.v3.model.OperationRequest;
import org.eclipse.digitaltwin.aas4j.v3.model.OperationResult;

/**
 * The operation capability of a {@link SubmodelProvider}: {@code POST …/invoke} and {@code …/invoke/$value}, and the
 * asynchronous variants {@code …/invoke-async[/$value]} with {@code …/operation-status/{handleId}} and
 * {@code …/operation-results/{handleId}[/$value]}, which the SDK provides itself by running
 * {@link #invokeOperation} on an executor (see {@code AasEndpoint.Builder.asyncOperations}). Without it, these
 * requests answer 501 for the provider's submodels.
 *
 * <p>Before the call the SDK has checked that the element exists (404) and is an {@code Operation} (405), and has
 * read the request: for {@code $value} it turns the ValueOnly arguments into {@code OperationVariable}s with the
 * operation's own variables as the template, so the provider always gets the full form.
 */
public interface OperationProvider extends SubmodelProvider {

    /**
     * Runs the operation synchronously. For a synchronous request it runs on the request thread; the
     * {@code clientTimeoutDuration} of the request is the client's wish and not enforced by the SDK there. For an
     * asynchronous request it runs on the SDK's executor and is interrupted when the timeout (the request's
     * {@code clientTimeoutDuration} or the configured default) expires; the operation then ends in
     * {@code Timeout}.
     *
     * <p>The result's {@code outputArguments} and {@code inoutputArguments} are written as they are (for
     * {@code $value} as ValueOnly). Its {@code executionState} is used if it is final ({@code Completed},
     * {@code Failed}, {@code Canceled}, {@code Timeout}); anything else (including none) becomes {@code Completed}.
     * An {@code AasServerException} is answered with its status for a synchronous call and turns an asynchronous one
     * into {@code Failed} with its message; any other exception into a 500 (synchronous) or {@code Failed} with a
     * correlation id (asynchronous).
     *
     * @param submodelId the submodel id
     * @param path       the idShort path of the operation
     * @param operation  the operation element as {@link #getSubmodelElement} returned it
     * @param request    the input and in-output arguments and the client's timeout
     * @return the result, never {@code null}
     */
    OperationResult invokeOperation(String submodelId, IdShortPath path, Operation operation,
                                    OperationRequest request, RequestContext ctx);
}
```

`aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/provider/PutResult.java` (new, complete content):

```java
package org.eclipse.slm.aas.server.core.provider;

/**
 * What a {@code PUT} did: created the resource or replaced an existing one. The SDK answers {@link #CREATED} with
 * {@code 201 Created}, a {@code Location} header and the written resource (V3.1 and later; V3.0 defines no 201 for
 * {@code PUT}, so a V3.0 endpoint answers 204), and {@link #REPLACED} with {@code 204 No Content}. A provider that
 * does not create resources on {@code PUT} throws {@code NotFoundException} for an unknown id instead.
 */
public enum PutResult {
    /** The resource did not exist and was created. */
    CREATED,
    /** An existing resource was replaced. */
    REPLACED
}
```

`aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/provider/ThumbnailProvider.java` (new, complete content):

```java
package org.eclipse.slm.aas.server.core.provider;

import org.eclipse.slm.aas.core.attachment.Attachment;

import java.util.Optional;

/**
 * The thumbnail capability of a {@link ShellProvider}: {@code GET}, {@code PUT} ({@code multipart/form-data}) and
 * {@code DELETE} of {@code /shells/{aasId}/asset-information/thumbnail} and {@code /aas/asset-information/thumbnail}.
 * Without it, {@code GET} answers 404 for a shell without {@code defaultThumbnail} and 501 for one with it, and
 * {@code PUT}/{@code DELETE} answer 501. The SDK has checked that the shell exists (404) before a method is called.
 * Thumbnails are also packed into {@code /serialization} AASX packages, under the {@code defaultThumbnail} path.
 */
public interface ThumbnailProvider extends ShellProvider {

    /** The thumbnail of the shell, or empty if it has none (404). */
    Optional<Attachment> getThumbnail(String shellId, RequestContext ctx);

    /**
     * Stores the thumbnail. The provider updates the shell's {@code assetInformation.defaultThumbnail} as it sees
     * fit. {@code thumbnail.fileName()} is the name the client sent.
     */
    void putThumbnail(String shellId, Attachment thumbnail, RequestContext ctx);

    /**
     * Removes the thumbnail.
     *
     * @return {@code false} if the shell had none (answered with 404)
     */
    boolean deleteThumbnail(String shellId, RequestContext ctx);
}
```

`aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/provider/WritableConceptDescriptionProvider.java` (new, complete content):

```java
package org.eclipse.slm.aas.server.core.provider;

import org.eclipse.digitaltwin.aas4j.v3.model.ConceptDescription;
import org.eclipse.slm.aas.server.core.error.NotFoundException;

/**
 * The write capability of a {@link ConceptDescriptionProvider}: {@code POST /concept-descriptions}, {@code PUT} and
 * {@code DELETE /concept-descriptions/{cdId}}. Without it these requests answer 501 for the provider's concept
 * descriptions. With it on every concept description provider of an endpoint, {@code /description} announces the
 * Concept Description Repository Full profile (SSP-001). The SDK has checked ids (400) and duplicates (409) before a
 * method is called.
 */
public interface WritableConceptDescriptionProvider extends ConceptDescriptionProvider {

    /**
     * {@code PUT /concept-descriptions/{cdId}}.
     *
     * @return {@link PutResult#CREATED} if it did not exist, otherwise {@link PutResult#REPLACED}
     * @throws NotFoundException if it does not exist and the provider does not create on {@code PUT}
     */
    PutResult putConceptDescription(String conceptDescriptionId, ConceptDescription conceptDescription,
                                    RequestContext ctx);

    /**
     * {@code DELETE /concept-descriptions/{cdId}}.
     *
     * @return {@code false} if it did not exist (answered with 404)
     */
    boolean deleteConceptDescription(String conceptDescriptionId, RequestContext ctx);

    /**
     * {@code POST /concept-descriptions}; the SDK has checked that the id is new. Default:
     * {@link #putConceptDescription}.
     *
     * @return the concept description as stored
     */
    default ConceptDescription createConceptDescription(ConceptDescription conceptDescription, RequestContext ctx) {
        putConceptDescription(conceptDescription.getId(), conceptDescription, ctx);
        return conceptDescription;
    }
}
```

`aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/provider/WritableShellProvider.java` (new, complete content):

```java
package org.eclipse.slm.aas.server.core.provider;

import org.eclipse.digitaltwin.aas4j.v3.model.AssetAdministrationShell;
import org.eclipse.digitaltwin.aas4j.v3.model.AssetInformation;
import org.eclipse.digitaltwin.aas4j.v3.model.Reference;
import org.eclipse.slm.aas.server.core.error.NotFoundException;
import org.eclipse.slm.aas.server.core.internal.json.AasServerJson;
import org.eclipse.slm.aas.server.core.internal.model.References;

import java.util.ArrayList;
import java.util.Objects;

/**
 * The write capability of a {@link ShellProvider}: {@code POST /shells}, {@code PUT} and {@code DELETE} of
 * {@code /shells/{aasId}}, {@code PUT /aas}, {@code PUT …/asset-information}, {@code POST …/submodel-refs} and
 * {@code DELETE …/submodel-refs/{submodelId}}. Without it these requests answer 501 for the provider's shells.
 *
 * <p><b>Submodel references.</b> The SDK writes the shell's <em>own</em> references only. References that submodel
 * providers contribute through {@code submodelIdsOf} are not part of the shell: they are not passed to
 * {@link #putShell} (the SDK removes them from a {@code PUT} body if the shell does not have them itself), and
 * {@code DELETE …/submodel-refs/{id}} of a contributed reference answers 409 (remove it at its submodel provider).
 *
 * <p>As for {@link WritableSubmodelProvider}, only {@link #putShell} and {@link #deleteShell} are abstract; the
 * other methods read the shell, change a copy and put it back, which is not atomic. The SDK has checked ids (400),
 * duplicates (409) and existence (404) before a method is called, and never modifies the objects it passes.
 */
public interface WritableShellProvider extends ShellProvider {

    /**
     * {@code PUT /shells/{aasId}} and {@code PUT /aas}: stores the shell under its id.
     *
     * @return {@link PutResult#CREATED} if the shell did not exist, otherwise {@link PutResult#REPLACED}
     * @throws NotFoundException if the shell does not exist and the provider does not create shells on {@code PUT}
     */
    PutResult putShell(String shellId, AssetAdministrationShell shell, RequestContext ctx);

    /**
     * {@code DELETE /shells/{aasId}}.
     *
     * @return {@code false} if the shell did not exist (answered with 404)
     */
    boolean deleteShell(String shellId, RequestContext ctx);

    /**
     * {@code POST /shells}: stores a new shell; the SDK has checked that no shell with this id exists. Default:
     * {@link #putShell}.
     *
     * @return the shell as stored
     */
    default AssetAdministrationShell createShell(AssetAdministrationShell shell, RequestContext ctx) {
        putShell(shell.getId(), shell, ctx);
        return shell;
    }

    /** {@code PUT …/asset-information}. Default: read the shell, replace its asset information, {@link #putShell}. */
    default void putAssetInformation(String shellId, AssetInformation assetInformation, RequestContext ctx) {
        var shell = copyOf(shellId, ctx);
        shell.setAssetInformation(assetInformation);
        putShell(shellId, shell, ctx);
    }

    /**
     * {@code POST …/submodel-refs}: adds a reference to the shell's own references. The SDK has checked that the
     * merged references do not contain the submodel yet (409). Default: read, append, {@link #putShell}.
     */
    default void addSubmodelReference(String shellId, Reference reference, RequestContext ctx) {
        var shell = copyOf(shellId, ctx);
        var references = shell.getSubmodels() == null ? new ArrayList<Reference>()
                : new ArrayList<>(shell.getSubmodels());
        references.add(reference);
        shell.setSubmodels(references);
        putShell(shellId, shell, ctx);
    }

    /**
     * {@code DELETE …/submodel-refs/{submodelId}}: removes the reference to the submodel from the shell's own
     * references. Default: read, remove, {@link #putShell}.
     *
     * @return {@code false} if the shell has no own reference to the submodel (answered with 404)
     */
    default boolean deleteSubmodelReference(String shellId, String submodelId, RequestContext ctx) {
        var shell = copyOf(shellId, ctx);
        if (shell.getSubmodels() == null) {
            return false;
        }
        var references = new ArrayList<>(shell.getSubmodels());
        if (!references.removeIf(r -> Objects.equals(References.submodelIdOf(r).orElse(null), submodelId))) {
            return false;
        }
        shell.setSubmodels(references);
        putShell(shellId, shell, ctx);
        return true;
    }

    private AssetAdministrationShell copyOf(String shellId, RequestContext ctx) {
        var shell = getShell(shellId, ctx).orElseThrow(() ->
                new NotFoundException("Asset Administration Shell '" + shellId + "' not found"));
        return AasServerJson.shared().copy(shell, AssetAdministrationShell.class);
    }
}
```

`aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/provider/WritableSubmodelProvider.java` (new, complete content):

```java
package org.eclipse.slm.aas.server.core.provider;

import org.eclipse.digitaltwin.aas4j.v3.model.Submodel;
import org.eclipse.digitaltwin.aas4j.v3.model.SubmodelElement;
import org.eclipse.slm.aas.server.core.error.NotFoundException;
import org.eclipse.slm.aas.server.core.internal.model.SubmodelEdits;

/**
 * The write capability of a {@link SubmodelProvider}: {@code POST /submodels}, {@code PUT}, {@code PATCH} and
 * {@code DELETE} of submodels and elements, including {@code PATCH …/$metadata} and {@code PATCH …/$value}, element
 * {@code POST} below a path, and {@code PUT}/{@code DELETE …/attachment} of {@code Blob} elements. Without it, these
 * requests answer 501 for the provider's submodels. The SDK detects the capability per provider
 * ({@code instanceof}), so an endpoint may mix writable and read-only providers.
 *
 * <p><b>Granularity.</b> Only {@link #putSubmodel} and {@link #deleteSubmodel} are abstract. Every other write has a
 * default that reads the submodel with {@link #getSubmodel}, changes a copy and writes it back with
 * {@link #putSubmodel}; {@code PATCH} requests are turned into a {@code PUT} of the patched submodel or element by
 * the SDK. The defaults are <b>not atomic</b>: two concurrent writes to the same submodel can lose one of them. A
 * provider with concurrent writers overrides the element methods (or makes {@link #putSubmodel} check a version) and
 * writes to its store directly.
 *
 * <p><b>Checks done by the SDK</b> before a method is called: the ids of the path and of the body agree (400), the
 * idShort path of the request and every idShort of the written elements follow the specification's rule
 * {@code [A-Za-z][A-Za-z0-9_-]*} (400), a {@code POST} of an existing id or idShort is refused (409), the parent of a
 * new element exists (404). {@code level} on writes is accepted and has no effect; {@code extent} is refused (400).
 * The SDK never modifies the objects it passes; the provider may keep them.
 */
public interface WritableSubmodelProvider extends SubmodelProvider {

    /**
     * {@code PUT /submodels/{id}} (also of the superpaths) and the target of the default element writes: stores the
     * submodel under its id, replacing an existing one.
     *
     * @return {@link PutResult#CREATED} if the submodel did not exist, otherwise {@link PutResult#REPLACED}
     * @throws NotFoundException if the submodel does not exist and the provider does not create submodels on
     *                           {@code PUT}
     */
    PutResult putSubmodel(String submodelId, Submodel submodel, RequestContext ctx);

    /**
     * {@code DELETE /submodels/{id}}.
     *
     * @return {@code false} if the submodel did not exist (answered with 404)
     */
    boolean deleteSubmodel(String submodelId, RequestContext ctx);

    /**
     * {@code POST /submodels}: stores a new submodel. The SDK has checked that no submodel with this id exists.
     * Default: {@link #putSubmodel}.
     *
     * @return the submodel as stored; answered with 201 and a {@code Location} header
     */
    default Submodel createSubmodel(Submodel submodel, RequestContext ctx) {
        putSubmodel(submodel.getId(), submodel, ctx);
        return submodel;
    }

    /**
     * {@code POST …/submodel-elements} ({@code parent == null}) and {@code POST …/submodel-elements/{idShortPath}}:
     * adds an element to the submodel or to the collection, list, entity or annotated relationship at
     * {@code parent}. Items of a list are appended. Default: read, add to a copy, {@link #putSubmodel}.
     *
     * @param parent the container, or {@code null} for a top-level element
     * @return the path of the new element (for a list item its index), for the {@code Location} header
     */
    default IdShortPath createSubmodelElement(String submodelId, IdShortPath parent, SubmodelElement element,
                                              RequestContext ctx) {
        var submodel = getSubmodel(submodelId, ctx).orElseThrow(() ->
                new NotFoundException("Submodel '" + submodelId + "' not found"));
        var edit = SubmodelEdits.insert(submodel, parent, element);
        putSubmodel(submodelId, edit.submodel(), ctx);
        return edit.path();
    }

    /**
     * {@code PUT …/submodel-elements/{idShortPath}}, and the target of element {@code PATCH} requests: replaces the
     * element, or adds it if its parent exists and it does not (keyed paths only; a list index must exist). Default:
     * read, replace in a copy, {@link #putSubmodel}.
     *
     * @return {@link PutResult#CREATED} if the element was added, otherwise {@link PutResult#REPLACED}
     */
    default PutResult putSubmodelElement(String submodelId, IdShortPath path, SubmodelElement element,
                                         RequestContext ctx) {
        var submodel = getSubmodel(submodelId, ctx).orElseThrow(() ->
                new NotFoundException("Submodel '" + submodelId + "' not found"));
        var edit = SubmodelEdits.replace(submodel, path, element);
        putSubmodel(submodelId, edit.submodel(), ctx);
        return edit.result();
    }

    /**
     * {@code DELETE …/submodel-elements/{idShortPath}}. Default: read, remove from a copy, {@link #putSubmodel}.
     *
     * @return {@code false} if the submodel or the element does not exist (answered with 404)
     */
    default boolean deleteSubmodelElement(String submodelId, IdShortPath path, RequestContext ctx) {
        var submodel = getSubmodel(submodelId, ctx);
        if (submodel.isEmpty()) {
            return false;
        }
        var edited = SubmodelEdits.remove(submodel.get(), path);
        if (edited.isEmpty()) {
            return false;
        }
        putSubmodel(submodelId, edited.get(), ctx);
        return true;
    }
}
```

- [ ] **Step 4: Run the tests**

```bash
mvn -B verify -Dgpg.skip=true -pl aas.server/aas.server.core -am \
    -Dtest='org.eclipse.slm.aas.server.**' -Dsurefire.failIfNoSpecifiedTests=false \
    2>&1 | grep -E 'Tests run: [0-9]+, Failures: [0-9]+, Errors: [0-9]+, Skipped: [0-9]+$|BUILD'
```

Expected: the last `Tests run` line is `Tests run: 199, Failures: 0, Errors: 0, Skipped: 0`, then `BUILD SUCCESS`.

- [ ] **Step 5: Commit**

```bash
git add aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/model/ElementTree.java \
        aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/model/SubmodelEdits.java \
        aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/provider/AttachmentProvider.java \
        aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/provider/OperationProvider.java \
        aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/provider/PutResult.java \
        aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/provider/ThumbnailProvider.java \
        aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/provider/WritableConceptDescriptionProvider.java \
        aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/provider/WritableShellProvider.java \
        aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/provider/WritableSubmodelProvider.java \
        aas.server/aas.server.core/src/test/java/org/eclipse/slm/aas/server/core/internal/model/SubmodelEditsTest.java \
        aas.server/aas.server.core/src/test/java/org/eclipse/slm/aas/server/core/provider/WritableProviderDefaultsTest.java
git commit -m "feat(server): Add the capability interfaces for writes, operations, attachments and thumbnails"
```

### Task 2: Served methods from the capabilities of the providers

Decision 2. `RouteKind` gets `INVOKE_ASYNC` (split from `INVOKE`), `Route` a `handleId` and `disposition(method, capabilities)`, `RouteParser` parses `invoke-async[/$value]` and the handle ids, `ModifierRules` validates the modifiers of the write routes (`$metadata`/`$value` PATCH, no `level`/`extent` on writes). `Capabilities.of(endpoint)` is computed once per handler. The handler serves nothing new yet: a route that a capability would serve answers 501 from a temporary `write` stub until Task 4.

**Files:**
- Modify: `aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/handler/AasEndpointHandler.java`
- Create: `aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/routing/Capabilities.java`
- Modify: `aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/routing/ModifierRules.java`
- Modify: `aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/routing/Route.java`
- Modify: `aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/routing/RouteKind.java`
- Modify: `aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/routing/RouteParser.java`
- Modify: `aas.server/aas.server.core/src/test/java/org/eclipse/slm/aas/server/core/internal/routing/ModifierRulesTest.java`
- Modify: `aas.server/aas.server.core/src/test/java/org/eclipse/slm/aas/server/core/internal/routing/RouteParserTest.java`

- [ ] **Step 1: Write the failing tests**

Apply the patches with `git apply` (or make the same edits by hand) and create the new files exactly as shown.

`aas.server/aas.server.core/src/test/java/org/eclipse/slm/aas/server/core/internal/routing/ModifierRulesTest.java` (patch):

```diff
diff --git a/aas.server/aas.server.core/src/test/java/org/eclipse/slm/aas/server/core/internal/routing/ModifierRulesTest.java b/aas.server/aas.server.core/src/test/java/org/eclipse/slm/aas/server/core/internal/routing/ModifierRulesTest.java
index d022f51..9517675 100644
--- a/aas.server/aas.server.core/src/test/java/org/eclipse/slm/aas/server/core/internal/routing/ModifierRulesTest.java
+++ b/aas.server/aas.server.core/src/test/java/org/eclipse/slm/aas/server/core/internal/routing/ModifierRulesTest.java
@@ -107,4 +107,27 @@ class ModifierRulesTest {
                     .isInstanceOf(BadRequestException.class);
         }
     }
+
+    @Test
+    void writesAcceptLevelOnPutAndPatchOfSubmodelsAndElementsOnly() {
+        var query = Map.of("level", List.of("core"));
+        for (var kind : List.of(RouteKind.SUBMODEL, RouteKind.ELEMENT)) {
+            for (var method : List.of("PUT", "PATCH")) {
+                assertThat(ModifierRules.parse(route(kind, Representation.NORMAL), query, method).level())
+                        .isEqualTo(Level.CORE);
+            }
+            assertThat(ModifierRules.parse(route(kind, Representation.VALUE), query, "PATCH").level())
+                    .isEqualTo(Level.CORE);
+            assertThatThrownBy(() -> ModifierRules.parse(route(kind, Representation.NORMAL), query, "DELETE"))
+                    .isInstanceOf(BadRequestException.class);
+            assertThatThrownBy(() -> ModifierRules.parse(route(kind, Representation.NORMAL),
+                    Map.of("extent", List.of("withBlobValue")), "PUT")).isInstanceOf(BadRequestException.class);
+        }
+        assertThatThrownBy(() -> ModifierRules.parse(route(RouteKind.ELEMENTS, Representation.NORMAL), query, "POST"))
+                .isInstanceOf(BadRequestException.class);
+        assertThatThrownBy(() -> ModifierRules.parse(route(RouteKind.INVOKE, Representation.NORMAL), query, "POST"))
+                .isInstanceOf(BadRequestException.class);
+        assertThatThrownBy(() -> ModifierRules.parse(route(RouteKind.OPERATION_STATUS, Representation.NORMAL), query,
+                "GET")).isInstanceOf(BadRequestException.class);
+    }
 }
```

`aas.server/aas.server.core/src/test/java/org/eclipse/slm/aas/server/core/internal/routing/RouteParserTest.java` (patch):

```diff
diff --git a/aas.server/aas.server.core/src/test/java/org/eclipse/slm/aas/server/core/internal/routing/RouteParserTest.java b/aas.server/aas.server.core/src/test/java/org/eclipse/slm/aas/server/core/internal/routing/RouteParserTest.java
index 26d662f..95bcc02 100644
--- a/aas.server/aas.server.core/src/test/java/org/eclipse/slm/aas/server/core/internal/routing/RouteParserTest.java
+++ b/aas.server/aas.server.core/src/test/java/org/eclipse/slm/aas/server/core/internal/routing/RouteParserTest.java
@@ -48,9 +48,12 @@ class RouteParserTest {
         var base = "submodels/" + ID + "/submodel-elements/Op";
         assertThat(parse(v30, base + "/attachment").kind()).isEqualTo(RouteKind.ATTACHMENT);
         assertThat(parse(v30, base + "/invoke").kind()).isEqualTo(RouteKind.INVOKE);
-        assertThat(parse(v30, base + "/invoke-async/$value").kind()).isEqualTo(RouteKind.INVOKE);
+        assertThat(parse(v30, base + "/invoke-async/$value").kind()).isEqualTo(RouteKind.INVOKE_ASYNC);
+        assertThat(parse(v30, base + "/invoke-async/$value").representation()).isEqualTo(Representation.VALUE);
         assertThat(parse(v30, base + "/operation-status/h1").kind()).isEqualTo(RouteKind.OPERATION_STATUS);
+        assertThat(parse(v30, base + "/operation-status/h1").handleId()).isEqualTo("h1");
         assertThat(parse(v30, base + "/operation-results/h1/$value").kind()).isEqualTo(RouteKind.OPERATION_RESULT);
+        assertThat(parse(v30, base + "/operation-results/h1/$value").handleId()).isEqualTo("h1");
         assertThat(parse(v32, "submodels/$recent-changes").kind()).isEqualTo(RouteKind.SUBMODELS_RECENT_CHANGES);
         assertThat(parse(v32, "submodels/" + ID + "/$signed").kind()).isEqualTo(RouteKind.SUBMODEL_SIGNED);
         assertThat(parse(v32, "query/submodels").kind()).isEqualTo(RouteKind.QUERY_SUBMODELS);
@@ -97,6 +100,31 @@ class RouteParserTest {
         assertThat(attachment.disposition("PATCH")).isEqualTo(Route.Disposition.NOT_ALLOWED);
     }
 
+    @Test
+    void capabilitiesServeTheirMethodsAndLeaveTheOthersNotImplemented() {
+        var writable = new Capabilities(false, false, true, false, false, false);
+        assertThat(parse(v30, "submodels").disposition("POST", writable)).isEqualTo(Route.Disposition.SERVE);
+        assertThat(parse(v30, "submodels/" + ID + "/$value").disposition("PATCH", writable))
+                .isEqualTo(Route.Disposition.SERVE);
+        assertThat(parse(v30, "submodels/" + ID + "/$value").disposition("PUT", writable))
+                .isEqualTo(Route.Disposition.NOT_ALLOWED);
+        var attachment = parse(v30, "submodels/" + ID + "/submodel-elements/F/attachment");
+        assertThat(attachment.disposition("PUT", writable)).isEqualTo(Route.Disposition.SERVE);
+        var invoke = parse(v30, "submodels/" + ID + "/submodel-elements/F/invoke-async");
+        assertThat(invoke.disposition("POST", writable)).isEqualTo(Route.Disposition.NOT_IMPLEMENTED);
+        var operations = new Capabilities(false, false, false, false, true, false);
+        assertThat(invoke.disposition("POST", operations)).isEqualTo(Route.Disposition.SERVE);
+        assertThat(parse(v30, "submodels/" + ID + "/submodel-elements/F/operation-status/h").disposition("HEAD",
+                operations)).isEqualTo(Route.Disposition.SERVE);
+        var shells = new Capabilities(true, false, false, false, false, false);
+        assertThat(parse(v30, "aas").disposition("PUT", shells)).isEqualTo(Route.Disposition.SERVE);
+        assertThat(parse(v30, "aas").disposition("DELETE", shells)).isEqualTo(Route.Disposition.NOT_ALLOWED);
+        assertThat(parse(v30, "aas/asset-information/thumbnail").disposition("PUT", shells))
+                .isEqualTo(Route.Disposition.NOT_IMPLEMENTED);
+        assertThat(parse(v32, "shells/$recent-changes").disposition("GET", shells))
+                .isEqualTo(Route.Disposition.NOT_IMPLEMENTED);
+    }
+
     @Test
     void shapeDoesNotDecodeIdsOrPaths() {
         var element = v30.shape(path("submodels/!!!/submodel-elements/a[0")).orElseThrow();
```

- [ ] **Step 2: Run them and see them fail**

```bash
mvn -B verify -Dgpg.skip=true -pl aas.server/aas.server.core -am \
    -Dtest='org.eclipse.slm.aas.server.**' -Dsurefire.failIfNoSpecifiedTests=false \
    2>&1 | grep -E 'Tests run: [0-9]+, Failures: [0-9]+, Errors: [0-9]+, Skipped: [0-9]+$|BUILD'
```

Expected: a compilation error (`cannot find symbol` for the types and methods this task adds), `BUILD FAILURE`.

- [ ] **Step 3: Implement**

`aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/handler/AasEndpointHandler.java` (patch):

```diff
diff --git a/aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/handler/AasEndpointHandler.java b/aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/handler/AasEndpointHandler.java
index 7b2b6f5..ccd5bd2 100644
--- a/aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/handler/AasEndpointHandler.java
+++ b/aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/handler/AasEndpointHandler.java
@@ -15,6 +15,7 @@ import org.eclipse.slm.aas.server.core.internal.handler.ServiceReads;
 import org.eclipse.slm.aas.server.core.internal.handler.ShellReads;
 import org.eclipse.slm.aas.server.core.internal.handler.SubmodelReads;
 import org.eclipse.slm.aas.server.core.provider.RequestContext;
+import org.eclipse.slm.aas.server.core.internal.routing.Capabilities;
 import org.eclipse.slm.aas.server.core.internal.routing.ConceptDescriptionLister;
 import org.eclipse.slm.aas.server.core.internal.routing.ConceptDescriptionResolver;
 import org.eclipse.slm.aas.server.core.internal.routing.ModifierRules;
@@ -39,6 +40,7 @@ public final class AasEndpointHandler {
 
     private final AasEndpoint endpoint;
     private final RouteParser parser;
+    private final Capabilities capabilities;
     private final SubmodelReads submodelReads;
     private final ShellReads shellReads;
     private final ConceptDescriptionReads conceptDescriptionReads;
@@ -55,6 +57,7 @@ public final class AasEndpointHandler {
         this.endpoint = Objects.requireNonNull(endpoint, "endpoint");
         this.errors = Objects.requireNonNull(errors, "errors");
         this.parser = new RouteParser(endpoint.apiVersion(), apis(endpoint));
+        this.capabilities = Capabilities.of(endpoint);
         var policy = endpoint.listErrorPolicy();
         var resolver = new SubmodelResolver(endpoint.submodelProviders());
         var lister = new SubmodelLister(endpoint.submodelProviders(), policy);
@@ -128,7 +131,7 @@ public final class AasEndpointHandler {
             // the method is checked on the shape of the path, before ids and idShort paths are decoded, so that a
             // method the server does not serve is answered 405/501 even if the ids in the path are malformed
             var shape = parser.shape(below).orElseThrow(() -> notFound);
-            switch (shape.disposition(request.method())) {
+            switch (shape.disposition(request.method(), capabilities)) {
                 case NOT_ALLOWED -> throw new MethodNotAllowedException(request.method(), shape.methods());
                 case NOT_IMPLEMENTED -> throw new NotImplementedException(shape.describe(request.method())
                         + " is not implemented by this server");
@@ -141,6 +144,10 @@ public final class AasEndpointHandler {
                     .externalBaseUrl(endpoint.externalBaseUrl().orElse(request.baseUrl()))
                     .pathVariables(match.variables()).principal(request.principal().orElse(null))
                     .bearerToken(request.bearerToken().orElse(null)).build();
+            var method = request.method();
+            if (!method.equals("GET") && !method.equals("HEAD")) {
+                return write(route, method, query, request, ctx);
+            }
             return switch (route.kind()) {
                 case DESCRIPTION -> serviceReads.description();
                 case SERIALIZATION -> serviceReads.serialization(query, request.header("Accept"), ctx);
@@ -164,6 +171,12 @@ public final class AasEndpointHandler {
         }
     }
 
+    /** {@code POST}, {@code PUT}, {@code PATCH} and {@code DELETE} of the optional capabilities. */
+    private AasResponse write(Route route, String method, java.util.Map<String, java.util.List<String>> query,
+                              AasRequest request, RequestContext ctx) {
+        throw new NotImplementedException(route.describe(method) + " is not implemented by this server");
+    }
+
     /**
      * The answer for a failure outside of {@link #handle(AasRequest)}, e.g. an adapter that cannot build the
      * {@link AasRequest}: the status and message of an {@link AasServerException}, otherwise a 500 with a
```

`aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/routing/Capabilities.java` (new, complete content):

```java
package org.eclipse.slm.aas.server.core.internal.routing;

import org.eclipse.slm.aas.server.core.endpoint.AasEndpoint;
import org.eclipse.slm.aas.server.core.provider.AttachmentProvider;
import org.eclipse.slm.aas.server.core.provider.OperationProvider;
import org.eclipse.slm.aas.server.core.provider.ThumbnailProvider;
import org.eclipse.slm.aas.server.core.provider.WritableConceptDescriptionProvider;
import org.eclipse.slm.aas.server.core.provider.WritableShellProvider;
import org.eclipse.slm.aas.server.core.provider.WritableSubmodelProvider;

import java.util.List;

/**
 * Which optional capabilities at least one provider of an endpoint has, and therefore which methods the endpoint
 * serves beyond the GETs of the read profiles. A method is served for the endpoint if any provider of the kind has
 * the capability; whether the provider of the addressed resource has it is checked per request (501 otherwise).
 *
 * <table>
 *   <caption>Methods per capability</caption>
 *   <tr><th>Capability</th><th>Methods</th></tr>
 *   <tr><td>{@code WritableShellProvider}</td><td>{@code POST /shells}; {@code PUT}, {@code DELETE /shells/{id}};
 *   {@code PUT /aas}; {@code PUT …/asset-information}; {@code POST …/submodel-refs};
 *   {@code DELETE …/submodel-refs/{id}}</td></tr>
 *   <tr><td>{@code ThumbnailProvider}</td><td>{@code PUT}, {@code DELETE …/asset-information/thumbnail}</td></tr>
 *   <tr><td>{@code WritableSubmodelProvider}</td><td>{@code POST /submodels}; {@code PUT}, {@code PATCH},
 *   {@code DELETE} of submodels and elements (also {@code $metadata}, {@code $value} PATCH); {@code POST} of
 *   elements; {@code PUT}, {@code DELETE …/attachment} (Blob)</td></tr>
 *   <tr><td>{@code AttachmentProvider}</td><td>{@code PUT}, {@code DELETE …/attachment} (File)</td></tr>
 *   <tr><td>{@code OperationProvider}</td><td>{@code POST …/invoke[/$value]}, {@code …/invoke-async[/$value]};
 *   {@code GET …/operation-status/{handleId}}, {@code …/operation-results/{handleId}[/$value]}</td></tr>
 *   <tr><td>{@code WritableConceptDescriptionProvider}</td><td>{@code POST /concept-descriptions};
 *   {@code PUT}, {@code DELETE /concept-descriptions/{id}}</td></tr>
 * </table>
 *
 * <p><b>Internal:</b> used by the server core; not part of the public API and may change without notice.
 *
 * @param writableShells              a shell provider is a {@code WritableShellProvider}
 * @param thumbnails                  a shell provider is a {@code ThumbnailProvider}
 * @param writableSubmodels           a submodel provider is a {@code WritableSubmodelProvider}
 * @param attachments                 a submodel provider is an {@code AttachmentProvider}
 * @param operations                  a submodel provider is an {@code OperationProvider}
 * @param writableConceptDescriptions a concept description provider is a {@code WritableConceptDescriptionProvider}
 */
public record Capabilities(boolean writableShells, boolean thumbnails, boolean writableSubmodels, boolean attachments,
                           boolean operations, boolean writableConceptDescriptions) {

    /** No optional capability: the read profiles only. */
    public static final Capabilities NONE = new Capabilities(false, false, false, false, false, false);

    /** The capabilities that at least one provider of the endpoint has. */
    public static Capabilities of(AasEndpoint endpoint) {
        return new Capabilities(
                any(endpoint.shellProviders(), WritableShellProvider.class),
                any(endpoint.shellProviders(), ThumbnailProvider.class),
                any(endpoint.submodelProviders(), WritableSubmodelProvider.class),
                any(endpoint.submodelProviders(), AttachmentProvider.class),
                any(endpoint.submodelProviders(), OperationProvider.class),
                any(endpoint.conceptDescriptionProviders(), WritableConceptDescriptionProvider.class));
    }

    private static boolean any(List<?> providers, Class<?> capability) {
        return providers.stream().anyMatch(capability::isInstance);
    }

    /** Whether the endpoint serves {@code method} ({@code GET} for {@code HEAD}) on the route through a capability. */
    public boolean serves(Route route, String method) {
        return switch (route.kind()) {
            case SHELLS, SUBMODEL_REFS -> method.equals("POST") && writableShells;
            case SHELL -> (method.equals("PUT") || method.equals("DELETE")) && writableShells;
            case ASSET_INFORMATION -> method.equals("PUT") && writableShells;
            case SUBMODEL_REF -> method.equals("DELETE") && writableShells;
            case THUMBNAIL -> (method.equals("PUT") || method.equals("DELETE")) && thumbnails;
            case SUBMODELS, ELEMENTS -> method.equals("POST") && writableSubmodels;
            case SUBMODEL, ELEMENT -> !method.equals("GET") && writableSubmodels;
            case ATTACHMENT -> (method.equals("PUT") || method.equals("DELETE")) && (attachments || writableSubmodels);
            case INVOKE, INVOKE_ASYNC, OPERATION_STATUS, OPERATION_RESULT -> operations;
            case CONCEPT_DESCRIPTIONS -> method.equals("POST") && writableConceptDescriptions;
            case CONCEPT_DESCRIPTION -> (method.equals("PUT") || method.equals("DELETE")) && writableConceptDescriptions;
            default -> false;
        };
    }
}
```

`aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/routing/ModifierRules.java` (patch):

```diff
diff --git a/aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/routing/ModifierRules.java b/aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/routing/ModifierRules.java
index a9da482..11d5379 100644
--- a/aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/routing/ModifierRules.java
+++ b/aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/routing/ModifierRules.java
@@ -25,7 +25,13 @@ import java.util.Set;
  *   <tr><td>{@code $path}</td><td>level deep|core</td><td>level deep|core</td></tr>
  * </table>
  *
- * <p>{@code …/attachment} accepts none, and neither do the resources of shells ({@code /shells},
+ * <p><b>Writes</b> ({@code PUT}, {@code POST}, {@code PATCH}, {@code DELETE}): {@code level} (deep|core) is accepted on
+ * {@code PUT} and {@code PATCH} of submodels and elements (including {@code $metadata} and {@code $value}), as the
+ * union of the Submodel Service and Submodel Repository YAMLs, and has no effect; {@code extent} is never accepted;
+ * other writes accept no modifier. The same holds in V3.0, V3.1 and V3.2.
+ *
+ * <p>{@code …/attachment}, {@code invoke}, {@code invoke-async}, {@code operation-status} and
+ * {@code operation-results} accept none, and neither do the resources of shells ({@code /shells},
  * {@code /shells/{aasId}}, {@code asset-information}, {@code submodel-refs}, their {@code $reference}) and of concept
  * descriptions, whose operations define no {@code level} or {@code extent}. Any other modifier, or an unknown value,
  * is answered with 400.
@@ -60,7 +66,15 @@ public final class ModifierRules {
         var modifiers = new Modifiers(level == null ? null : level(level), extent == null ? null : extent(extent));
         var list = route.isList();
         var nested = route.scope() != Route.Scope.REPOSITORY;
-        var noModifiers = route.kind() == RouteKind.ATTACHMENT || !route.kind().isSubmodelResource();
+        var noModifiers = switch (route.kind()) {
+            case ATTACHMENT, INVOKE, INVOKE_ASYNC, OPERATION_STATUS, OPERATION_RESULT -> true;
+            default -> !route.kind().isSubmodelResource();
+        };
+        if (!method.equals("GET") && !method.equals("HEAD")) {
+            var levelAllowed = (method.equals("PUT") || method.equals("PATCH"))
+                    && (route.kind() == RouteKind.SUBMODEL || route.kind() == RouteKind.ELEMENT);
+            return check(modifiers, route, method, levelAllowed ? ALL : NONE, false);
+        }
         var levels = noModifiers ? NONE : switch (route.representation()) {
             case NORMAL, VALUE, PATH -> ALL;
             case METADATA -> NONE;
@@ -69,6 +83,11 @@ public final class ModifierRules {
         var extentAllowed = !noModifiers && (route.representation() == Representation.NORMAL
                 || route.representation() == Representation.VALUE
                 || (nested && route.kind() == RouteKind.ELEMENTS && route.representation() == Representation.PATH));
+        return check(modifiers, route, method, levels, extentAllowed);
+    }
+
+    private static Modifiers check(Modifiers modifiers, Route route, String method, Set<Level> levels,
+                                   boolean extentAllowed) {
         try {
             return ModifierChecks.check(modifiers, route.describe(method), levels, extentAllowed);
         } catch (IllegalArgumentException e) {
```

`aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/routing/Route.java` (patch):

```diff
diff --git a/aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/routing/Route.java b/aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/routing/Route.java
index 7936784..ffeff36 100644
--- a/aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/routing/Route.java
+++ b/aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/routing/Route.java
@@ -19,9 +19,11 @@ import java.util.Objects;
  * @param submodelId           the decoded submodel id, or {@code null}
  * @param idShortPath          the element path, or {@code null}
  * @param conceptDescriptionId the decoded concept description id, or {@code null}
+ * @param handleId             the handle of {@code operation-status/{handleId}} and {@code operation-results/{handleId}}
+ *                             (the raw path segment), or {@code null}
  */
 public record Route(RouteKind kind, Representation representation, Scope scope, String shellId, String submodelId,
-                    IdShortPath idShortPath, String conceptDescriptionId) {
+                    IdShortPath idShortPath, String conceptDescriptionId, String handleId) {
 
     /** Where a resource sits in the path. */
     public enum Scope {
@@ -57,6 +59,12 @@ public record Route(RouteKind kind, Representation representation, Scope scope,
         Objects.requireNonNull(scope, "scope");
     }
 
+    /** A route without handle id. */
+    public Route(RouteKind kind, Representation representation, Scope scope, String shellId, String submodelId,
+                 IdShortPath idShortPath, String conceptDescriptionId) {
+        this(kind, representation, scope, shellId, submodelId, idShortPath, conceptDescriptionId, null);
+    }
+
     /** A top-level ({@link Scope#REPOSITORY}) route of the Submodel Repository, as in phase 2. */
     public Route(RouteKind kind, Representation representation, String submodelId, IdShortPath idShortPath) {
         this(kind, representation, Scope.REPOSITORY, null, submodelId, idShortPath, null);
@@ -86,13 +94,24 @@ public record Route(RouteKind kind, Representation representation, Scope scope,
         return List.copyOf(result);
     }
 
-    /** How the server answers {@code method} on this route; {@code HEAD} like {@code GET}. */
+    /** How an endpoint without optional capabilities answers {@code method} on this route; {@code HEAD} like GET. */
     public Disposition disposition(String method) {
+        return disposition(method, Capabilities.NONE);
+    }
+
+    /**
+     * How an endpoint with these capabilities answers {@code method} on this route: 405 if the specification does
+     * not define the method for the path, served if every endpoint serves it ({@link RouteKind#served()}) or a
+     * provider of the endpoint has the capability for it, otherwise 501. Whether the provider of the addressed
+     * resource has the capability is checked later, per request.
+     */
+    public Disposition disposition(String method, Capabilities capabilities) {
         if (!methods().contains(method)) {
             return Disposition.NOT_ALLOWED;
         }
         var effective = method.equals("HEAD") ? "GET" : method;
-        return kind.served().contains(effective) ? Disposition.SERVE : Disposition.NOT_IMPLEMENTED;
+        return kind.served().contains(effective) || capabilities.serves(this, effective) ? Disposition.SERVE
+                : Disposition.NOT_IMPLEMENTED;
     }
 
     /** Whether the route is a paged list ({@code limit} and {@code cursor} apply). */
@@ -131,6 +150,7 @@ public record Route(RouteKind kind, Representation representation, Scope scope,
             case ELEMENT -> element;
             case ATTACHMENT -> element + "/attachment";
             case INVOKE -> element + "/invoke";
+            case INVOKE_ASYNC -> element + "/invoke-async";
             case OPERATION_STATUS -> element + "/operation-status/{handleId}";
             case OPERATION_RESULT -> element + "/operation-results/{handleId}";
             case CONCEPT_DESCRIPTIONS -> "/concept-descriptions";
```

`aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/routing/RouteKind.java` (patch):

```diff
diff --git a/aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/routing/RouteKind.java b/aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/routing/RouteKind.java
index 8cc240e..abeebc4 100644
--- a/aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/routing/RouteKind.java
+++ b/aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/routing/RouteKind.java
@@ -7,9 +7,10 @@ import java.util.List;
 /**
  * The resources of the AAS Repository, AAS Service, Submodel Repository and Concept Description Repository APIs
  * (plus {@code /description} and {@code /serialization}), with the HTTP methods the specification defines for them
- * and the first API version that has them. The server serves the GETs of the read profiles; the other methods answer
- * 501 until phase 4 adds the capabilities. The submodel resources exist below {@code /submodels/{id}}, below the
- * superpath {@code /shells/{aasId}/submodels/{id}} and below {@code /aas/submodels/{id}} (see {@link Route.Scope}).
+ * and the first API version that has them. Every endpoint serves the GETs of the read profiles ({@link #served()});
+ * the other methods are served when a provider of the endpoint has the capability for them ({@link Capabilities}),
+ * otherwise they answer 501. The submodel resources exist below {@code /submodels/{id}}, below the superpath
+ * {@code /shells/{aasId}/submodels/{id}} and below {@code /aas/submodels/{id}} (see {@link Route.Scope}).
  *
  * <p><b>Internal:</b> used by the server core; not part of the public API and may change without notice.
  */
@@ -58,8 +59,10 @@ public enum RouteKind {
     ELEMENT(ApiVersion.V3_0, List.of("GET", "PUT", "POST", "PATCH", "DELETE"), List.of("GET")),
     /** {@code …/{idShortPath}/attachment}; GET serves the content of Blob elements (File elements follow in phase 4) */
     ATTACHMENT(ApiVersion.V3_0, List.of("GET", "PUT", "DELETE"), List.of("GET")),
-    /** {@code …/{idShortPath}/invoke}, {@code invoke/$value}, {@code invoke-async}, {@code invoke-async/$value} */
+    /** {@code …/{idShortPath}/invoke} and {@code invoke/$value} */
     INVOKE(ApiVersion.V3_0, List.of("POST"), List.of()),
+    /** {@code …/{idShortPath}/invoke-async} and {@code invoke-async/$value} */
+    INVOKE_ASYNC(ApiVersion.V3_0, List.of("POST"), List.of()),
     /** {@code …/{idShortPath}/operation-status/{handleId}} */
     OPERATION_STATUS(ApiVersion.V3_0, List.of("GET"), List.of()),
     /** {@code …/{idShortPath}/operation-results/{handleId}} and {@code …/$value} */
@@ -93,7 +96,10 @@ public enum RouteKind {
         return methods;
     }
 
-    /** The methods this server implements (the GETs of the read profiles and of Blob attachments). */
+    /**
+     * The methods every endpoint serves, whatever its providers can do: the GETs of the read profiles (and of Blob
+     * attachments). {@link Capabilities#serves(Route, String)} adds the methods of the optional capabilities.
+     */
     public List<String> served() {
         return served;
     }
@@ -101,7 +107,8 @@ public enum RouteKind {
     /** Whether the resource belongs to a submodel ({@code …/submodels/{id}…} or the submodel list). */
     public boolean isSubmodelResource() {
         return switch (this) {
-            case SUBMODELS, SUBMODEL, ELEMENTS, ELEMENT, ATTACHMENT, INVOKE, OPERATION_STATUS, OPERATION_RESULT -> true;
+            case SUBMODELS, SUBMODEL, ELEMENTS, ELEMENT, ATTACHMENT, INVOKE, INVOKE_ASYNC, OPERATION_STATUS,
+                 OPERATION_RESULT -> true;
             default -> false;
         };
     }
```

`aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/routing/RouteParser.java` (patch):

```diff
diff --git a/aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/routing/RouteParser.java b/aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/routing/RouteParser.java
index fe62c03..82821cd 100644
--- a/aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/routing/RouteParser.java
+++ b/aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/routing/RouteParser.java
@@ -246,26 +246,32 @@ public final class RouteParser {
                 return element(RouteKind.ATTACHMENT, Representation.NORMAL, scope, shellId, id, path);
             }
             if (next.equals("invoke") || next.equals("invoke-async")) {
-                return element(RouteKind.INVOKE, Representation.NORMAL, scope, shellId, id, path);
+                return element(invokeKind(next), Representation.NORMAL, scope, shellId, id, path);
             }
             return Representation.ofSegment(next)
                     .map(r -> element(RouteKind.ELEMENT, r, scope, shellId, id, path)).orElse(null);
         }
         if (rest.size() == 2 && (next.equals("invoke") || next.equals("invoke-async"))
                 && rest.get(1).equals("$value")) {
-            return element(RouteKind.INVOKE, Representation.VALUE, scope, shellId, id, path);
+            return element(invokeKind(next), Representation.VALUE, scope, shellId, id, path);
         }
         if (rest.size() == 2 && next.equals("operation-status")) {
-            return element(RouteKind.OPERATION_STATUS, Representation.NORMAL, scope, shellId, id, path);
+            return new Route(RouteKind.OPERATION_STATUS, Representation.NORMAL, scope, shellId, id, path, null,
+                    rest.get(1));
         }
         if (next.equals("operation-results") && (rest.size() == 2
                 || (rest.size() == 3 && rest.get(2).equals("$value")))) {
-            return element(RouteKind.OPERATION_RESULT,
-                    rest.size() == 3 ? Representation.VALUE : Representation.NORMAL, scope, shellId, id, path);
+            return new Route(RouteKind.OPERATION_RESULT,
+                    rest.size() == 3 ? Representation.VALUE : Representation.NORMAL, scope, shellId, id, path, null,
+                    rest.get(1));
         }
         return null;
     }
 
+    private static RouteKind invokeKind(String segment) {
+        return segment.equals("invoke") ? RouteKind.INVOKE : RouteKind.INVOKE_ASYNC;
+    }
+
     private static Route element(RouteKind kind, Representation representation, Route.Scope scope, String shellId,
                                  String id, IdShortPath path) {
         return new Route(kind, representation, scope, shellId, id, path, null);
```

- [ ] **Step 4: Run the tests**

```bash
mvn -B verify -Dgpg.skip=true -pl aas.server/aas.server.core -am \
    -Dtest='org.eclipse.slm.aas.server.**' -Dsurefire.failIfNoSpecifiedTests=false \
    2>&1 | grep -E 'Tests run: [0-9]+, Failures: [0-9]+, Errors: [0-9]+, Skipped: [0-9]+$|BUILD'
```

Expected: the last `Tests run` line is `Tests run: 201, Failures: 0, Errors: 0, Skipped: 0`, then `BUILD SUCCESS`.

- [ ] **Step 5: Commit**

```bash
git add aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/handler/AasEndpointHandler.java \
        aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/routing/Capabilities.java \
        aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/routing/ModifierRules.java \
        aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/routing/Route.java \
        aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/routing/RouteKind.java \
        aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/routing/RouteParser.java \
        aas.server/aas.server.core/src/test/java/org/eclipse/slm/aas/server/core/internal/routing/ModifierRulesTest.java \
        aas.server/aas.server.core/src/test/java/org/eclipse/slm/aas/server/core/internal/routing/RouteParserTest.java
git commit -m "feat(server): Decide served methods per endpoint from the capabilities of its providers"
```

### Task 3: Request bodies: JSON, ValueOnly and multipart

Decision 7. `FormPart` is a public value type of the HTTP API (adapters hand parsed parts through `AasRequest.Builder.formParts`); `MultipartForm` parses `multipart/form-data` bodies when the adapter did not; `RequestBodies` reads JSON with the AAS4J mapper (`AasServerJson.read(byte[], Class)`), ValueOnly and attachments.

**Files:**
- Modify: `aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/http/AasRequest.java`
- Create: `aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/http/FormPart.java`
- Create: `aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/handler/MultipartForm.java`
- Create: `aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/handler/RequestBodies.java`
- Modify: `aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/json/AasServerJson.java`
- Create: `aas.server/aas.server.core/src/test/java/org/eclipse/slm/aas/server/core/internal/handler/RequestBodiesTest.java`

- [ ] **Step 1: Write the failing tests**

Apply the patches with `git apply` (or make the same edits by hand) and create the new files exactly as shown.

`aas.server/aas.server.core/src/test/java/org/eclipse/slm/aas/server/core/internal/handler/RequestBodiesTest.java` (new, complete content):

```java
package org.eclipse.slm.aas.server.core.internal.handler;

import org.eclipse.digitaltwin.aas4j.v3.model.Submodel;
import org.eclipse.slm.aas.server.core.error.BadRequestException;
import org.eclipse.slm.aas.server.core.http.AasRequest;
import org.eclipse.slm.aas.server.core.http.FormPart;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class RequestBodiesTest {

    private static AasRequest request(String contentType, String body) {
        var bytes = body.getBytes(StandardCharsets.UTF_8);
        var builder = AasRequest.builder().method("PUT").rawPath("/x").body(() -> new ByteArrayInputStream(bytes));
        return contentType == null ? builder.build() : builder.header("Content-Type", contentType).build();
    }

    @Test
    void readsAasJsonAndRejectsEmptyOrInvalidBodies() {
        var submodel = RequestBodies.json(request(null, "{\"modelType\":\"Submodel\",\"id\":\"urn:x\"}"),
                Submodel.class, "Submodel");
        assertThat(submodel.getId()).isEqualTo("urn:x");
        assertThatThrownBy(() -> RequestBodies.json(request(null, " "), Submodel.class, "Submodel"))
                .isInstanceOf(BadRequestException.class).hasMessageContaining("must contain a Submodel");
        assertThatThrownBy(() -> RequestBodies.json(request(null, "{\"id\":"), Submodel.class, "Submodel"))
                .isInstanceOf(BadRequestException.class).hasMessageContaining("not a valid Submodel");
        assertThatThrownBy(() -> RequestBodies.json(request(null, "null"), Submodel.class, "Submodel"))
                .isInstanceOf(BadRequestException.class);
        assertThat(RequestBodies.valueOnly(request(null, "{\"a\":5}")).toJson()).isEqualTo("{\"a\":5}");
        assertThatThrownBy(() -> RequestBodies.valueOnly(request(null, "{")))
                .isInstanceOf(BadRequestException.class);
    }

    @Test
    void parsesMultipartUploadsOfV30AndV32() {
        var v30 = "--b1\r\nContent-Disposition: form-data; name=\"fileName\"\r\n\r\nmanual.pdf\r\n"
                + "--b1\r\nContent-Disposition: form-data; name=\"file\"; filename=\"x.bin\"\r\n"
                + "Content-Type: application/pdf\r\n\r\n%PDF\r\n--b1--\r\n";
        var attachment = RequestBodies.file(request("multipart/form-data; boundary=b1", v30));
        assertThat(attachment.fileName()).contains("manual.pdf");
        assertThat(attachment.contentType()).isEqualTo("application/pdf");
        assertThat(new String(attachment.content(), StandardCharsets.UTF_8)).isEqualTo("%PDF");

        var v32 = "--q\r\nContent-Disposition: form-data; name=\"file\"; filename=\"a.png\"; "
                + "filename*=UTF-8''%C3%A4.png\r\n\r\n\r\n--q--";
        var named = RequestBodies.file(request("multipart/form-data; boundary=\"q\"", v32));
        assertThat(named.fileName()).contains("ä.png");
        assertThat(named.contentType()).isEqualTo("application/octet-stream");
        assertThat(named.size()).isZero();
    }

    @Test
    void prefersPartsParsedByTheAdapterAndRejectsMalformedForms() {
        var parsed = AasRequest.builder().method("PUT").rawPath("/x")
                .formParts(List.of(FormPart.of("file", "t.png", "image/png", new byte[] {1, 2}))).build();
        assertThat(RequestBodies.file(parsed).fileName()).contains("t.png");

        assertThatThrownBy(() -> RequestBodies.file(request("application/json", "{}")))
                .isInstanceOf(BadRequestException.class).hasMessageContaining("multipart/form-data");
        assertThatThrownBy(() -> RequestBodies.file(request("multipart/form-data", "x")))
                .isInstanceOf(BadRequestException.class).hasMessageContaining("boundary");
        assertThatThrownBy(() -> RequestBodies.file(request("multipart/form-data; boundary=b",
                "--b\r\nContent-Disposition: form-data; name=\"other\"\r\n\r\nx\r\n--b--")))
                .isInstanceOf(BadRequestException.class).hasMessageContaining("'file'");
        assertThatThrownBy(() -> RequestBodies.file(request("multipart/form-data; boundary=b", "--b\r\nx")))
                .isInstanceOf(BadRequestException.class).hasMessageContaining("Malformed");
    }
}
```

- [ ] **Step 2: Run them and see them fail**

```bash
mvn -B verify -Dgpg.skip=true -pl aas.server/aas.server.core -am \
    -Dtest='org.eclipse.slm.aas.server.**' -Dsurefire.failIfNoSpecifiedTests=false \
    2>&1 | grep -E 'Tests run: [0-9]+, Failures: [0-9]+, Errors: [0-9]+, Skipped: [0-9]+$|BUILD'
```

Expected: a compilation error (`cannot find symbol` for the types and methods this task adds), `BUILD FAILURE`.

- [ ] **Step 3: Implement**

`aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/http/AasRequest.java` (patch):

```diff
diff --git a/aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/http/AasRequest.java b/aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/http/AasRequest.java
index 3446414..3a817d8 100644
--- a/aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/http/AasRequest.java
+++ b/aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/http/AasRequest.java
@@ -32,6 +32,8 @@ import java.util.TreeMap;
  *   <li>{@link #principal()}: the authenticated caller, if any</li>
  *   <li>{@link #bearerToken()}: the caller's bearer token, if the adapter knows it</li>
  *   <li>{@link #body()}: opens the request body; read at most once (unused by the read endpoints)</li>
+ *   <li>{@link #formParts()}: the parts of a {@code multipart/form-data} body if the adapter's framework has
+ *   already parsed it (and thereby consumed the body); empty otherwise, and the core parses {@link #body()}</li>
  * </ul>
  */
 public final class AasRequest {
@@ -55,6 +57,7 @@ public final class AasRequest {
     private final Optional<Principal> principal;
     private final Optional<String> bearerToken;
     private final Body body;
+    private final Optional<List<FormPart>> formParts;
 
     private AasRequest(Builder builder) {
         this.method = Objects.requireNonNull(builder.method, "method").toUpperCase(Locale.ROOT);
@@ -70,6 +73,7 @@ public final class AasRequest {
         this.principal = Optional.ofNullable(builder.principal);
         this.bearerToken = Optional.ofNullable(builder.bearerToken);
         this.body = builder.body == null ? Body.EMPTY : builder.body;
+        this.formParts = Optional.ofNullable(builder.formParts).map(List::copyOf);
     }
 
     public static Builder builder() {
@@ -121,6 +125,11 @@ public final class AasRequest {
         return body;
     }
 
+    /** The parsed parts of a {@code multipart/form-data} body, if the adapter supplied them. */
+    public Optional<List<FormPart>> formParts() {
+        return formParts;
+    }
+
     /** All values of a header; empty if absent. */
     public List<String> header(String name) {
         return headers.getOrDefault(name, List.of());
@@ -142,7 +151,8 @@ public final class AasRequest {
     /** A builder initialised with this request. */
     public Builder toBuilder() {
         var builder = new Builder().method(method).rawPath(rawPath).rawQuery(rawQuery).baseUrl(baseUrl)
-                .principal(principal.orElse(null)).bearerToken(bearerToken.orElse(null)).body(body);
+                .principal(principal.orElse(null)).bearerToken(bearerToken.orElse(null)).body(body)
+                .formParts(formParts.orElse(null));
         headers.forEach((name, values) -> values.forEach(value -> builder.header(name, value)));
         return builder;
     }
@@ -152,12 +162,13 @@ public final class AasRequest {
         return o instanceof AasRequest other && method.equals(other.method) && rawPath.equals(other.rawPath)
                 && Objects.equals(rawQuery, other.rawQuery) && headers.equals(other.headers)
                 && baseUrl.equals(other.baseUrl) && principal.equals(other.principal)
-                && bearerToken.equals(other.bearerToken) && body.equals(other.body);
+                && bearerToken.equals(other.bearerToken) && body.equals(other.body)
+                && formParts.equals(other.formParts);
     }
 
     @Override
     public int hashCode() {
-        return Objects.hash(method, rawPath, rawQuery, headers, baseUrl, principal, bearerToken, body);
+        return Objects.hash(method, rawPath, rawQuery, headers, baseUrl, principal, bearerToken, body, formParts);
     }
 
     @Override
@@ -179,6 +190,7 @@ public final class AasRequest {
         private Principal principal;
         private String bearerToken;
         private Body body;
+        private List<FormPart> formParts;
 
         private Builder() {
         }
@@ -236,6 +248,15 @@ public final class AasRequest {
             return this;
         }
 
+        /**
+         * The parts of a {@code multipart/form-data} body that the adapter's framework has already parsed;
+         * {@code null} (default) lets the core parse {@link #body(Body)}.
+         */
+        public Builder formParts(List<FormPart> formParts) {
+            this.formParts = formParts;
+            return this;
+        }
+
         /**
          * @throws NullPointerException     if method or path is missing
          * @throws IllegalArgumentException if the path does not start with {@code /}
```

`aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/http/FormPart.java` (new, complete content):

```java
package org.eclipse.slm.aas.server.core.http;

import java.util.Arrays;
import java.util.Objects;
import java.util.Optional;

/**
 * One part of a {@code multipart/form-data} request body, e.g. the {@code file} and {@code fileName} parts of an
 * attachment or thumbnail upload. An adapter whose framework has already parsed the form (Spring MVC does so for
 * every multipart request) hands the parts over with {@link AasRequest.Builder#formParts(java.util.List)}; otherwise
 * the core parses the raw body. Immutable.
 */
public final class FormPart {

    private final String name;
    private final String fileName;
    private final String contentType;
    private final byte[] content;

    private FormPart(String name, String fileName, String contentType, byte[] content) {
        this.name = Objects.requireNonNull(name, "name");
        this.fileName = fileName == null || fileName.isBlank() ? null : fileName;
        this.contentType = contentType == null || contentType.isBlank() ? null : contentType.trim();
        this.content = Objects.requireNonNull(content, "content").clone();
    }

    /**
     * @param name        the form field name, e.g. {@code file}
     * @param fileName    the {@code filename} of the part's {@code Content-Disposition}, or {@code null}
     * @param contentType the part's {@code Content-Type}, or {@code null}
     * @param content     the bytes; copied
     */
    public static FormPart of(String name, String fileName, String contentType, byte[] content) {
        return new FormPart(name, fileName, contentType, content);
    }

    public String name() {
        return name;
    }

    public Optional<String> fileName() {
        return Optional.ofNullable(fileName);
    }

    public Optional<String> contentType() {
        return Optional.ofNullable(contentType);
    }

    /** A copy of the content. */
    public byte[] content() {
        return content.clone();
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof FormPart other && name.equals(other.name) && Objects.equals(fileName, other.fileName)
                && Objects.equals(contentType, other.contentType) && Arrays.equals(content, other.content);
    }

    @Override
    public int hashCode() {
        return Objects.hash(name, fileName, contentType, Arrays.hashCode(content));
    }

    @Override
    public String toString() {
        return "FormPart[name=" + name + ", fileName=" + fileName + ", contentType=" + contentType + ", "
                + content.length + " bytes]";
    }
}
```

`aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/handler/MultipartForm.java` (new, complete content):

```java
package org.eclipse.slm.aas.server.core.internal.handler;

import org.eclipse.slm.aas.server.core.error.BadRequestException;
import org.eclipse.slm.aas.server.core.http.FormPart;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * A small {@code multipart/form-data} parser (RFC 7578) for adapters that hand the raw body to the core: the
 * boundary comes from the {@code Content-Type}, each part's name, file name ({@code filename*=UTF-8''…} wins over
 * {@code filename}) and content type from its headers. The whole body is in memory, as for every upload of the SDK.
 *
 * <p><b>Internal:</b> used by the server core; not part of the public API and may change without notice.
 */
public final class MultipartForm {

    private MultipartForm() {
    }

    /**
     * @param contentType the request's {@code Content-Type}, e.g. {@code multipart/form-data; boundary=abc}
     * @throws BadRequestException if it is not {@code multipart/form-data} with a boundary, or the body is malformed
     */
    public static List<FormPart> parse(String contentType, byte[] body) {
        var boundary = boundary(contentType);
        var delimiter = ("--" + boundary).getBytes(StandardCharsets.ISO_8859_1);
        var parts = new ArrayList<FormPart>();
        var position = indexOf(body, delimiter, 0);
        if (position < 0) {
            throw malformed("no part");
        }
        while (true) {
            position += delimiter.length;
            if (startsWith(body, position, "--")) {
                return parts;
            }
            if (!startsWith(body, position, "\r\n")) {
                throw malformed("a boundary must be followed by CRLF");
            }
            position += 2;
            var headersEnd = indexOf(body, "\r\n\r\n".getBytes(StandardCharsets.ISO_8859_1), position);
            if (headersEnd < 0) {
                throw malformed("part without header end");
            }
            var headers = new String(body, position, headersEnd - position, StandardCharsets.UTF_8);
            var contentStart = headersEnd + 4;
            var next = indexOf(body, ("\r\n--" + boundary).getBytes(StandardCharsets.ISO_8859_1), contentStart);
            if (next < 0) {
                throw malformed("part without closing boundary");
            }
            var content = java.util.Arrays.copyOfRange(body, contentStart, next);
            parts.add(part(headers, content));
            position = next + 2;
        }
    }

    private static FormPart part(String headers, byte[] content) {
        String name = null;
        String fileName = null;
        String fileNameStar = null;
        String partType = null;
        for (var line : headers.split("\r\n")) {
            var colon = line.indexOf(':');
            if (colon < 0) {
                continue;
            }
            var header = line.substring(0, colon).trim().toLowerCase(Locale.ROOT);
            var value = line.substring(colon + 1).trim();
            if (header.equals("content-type")) {
                partType = value;
            } else if (header.equals("content-disposition")) {
                for (var parameter : value.split(";")) {
                    var eq = parameter.indexOf('=');
                    if (eq < 0) {
                        continue;
                    }
                    var key = parameter.substring(0, eq).trim().toLowerCase(Locale.ROOT);
                    var raw = unquote(parameter.substring(eq + 1).trim());
                    switch (key) {
                        case "name" -> name = raw;
                        case "filename" -> fileName = raw;
                        case "filename*" -> fileNameStar = decodeExtended(raw);
                        default -> {
                        }
                    }
                }
            }
        }
        if (name == null) {
            throw malformed("a part without name");
        }
        return FormPart.of(name, fileNameStar != null ? fileNameStar : fileName, partType, content);
    }

    private static String boundary(String contentType) {
        if (contentType == null || !contentType.toLowerCase(Locale.ROOT).startsWith("multipart/form-data")) {
            throw new BadRequestException("The request body must be multipart/form-data, not "
                    + (contentType == null ? "missing" : "'" + contentType + "'"));
        }
        for (var parameter : contentType.split(";")) {
            var eq = parameter.indexOf('=');
            if (eq > 0 && parameter.substring(0, eq).trim().equalsIgnoreCase("boundary")) {
                var boundary = unquote(parameter.substring(eq + 1).trim());
                if (!boundary.isEmpty()) {
                    return boundary;
                }
            }
        }
        throw new BadRequestException("The multipart/form-data Content-Type has no boundary");
    }

    private static String unquote(String value) {
        return value.length() >= 2 && value.startsWith("\"") && value.endsWith("\"")
                ? value.substring(1, value.length() - 1) : value;
    }

    private static String decodeExtended(String value) {
        var quote = value.indexOf("''");
        if (quote < 0 || !value.substring(0, quote).equalsIgnoreCase("UTF-8")) {
            return null;
        }
        try {
            return URLDecoder.decode(value.substring(quote + 2).replace("+", "%2B"), StandardCharsets.UTF_8);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private static boolean startsWith(byte[] body, int position, String text) {
        var bytes = text.getBytes(StandardCharsets.ISO_8859_1);
        if (position + bytes.length > body.length) {
            return false;
        }
        for (var i = 0; i < bytes.length; i++) {
            if (body[position + i] != bytes[i]) {
                return false;
            }
        }
        return true;
    }

    private static int indexOf(byte[] body, byte[] pattern, int from) {
        outer:
        for (var i = from; i <= body.length - pattern.length; i++) {
            for (var j = 0; j < pattern.length; j++) {
                if (body[i + j] != pattern[j]) {
                    continue outer;
                }
            }
            return i;
        }
        return -1;
    }

    private static BadRequestException malformed(String reason) {
        return new BadRequestException("Malformed multipart/form-data body: " + reason);
    }
}
```

`aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/handler/RequestBodies.java` (new, complete content):

```java
package org.eclipse.slm.aas.server.core.internal.handler;

import org.eclipse.slm.aas.core.attachment.Attachment;
import org.eclipse.slm.aas.core.valueonly.ValueOnly;
import org.eclipse.slm.aas.server.core.error.BadRequestException;
import org.eclipse.slm.aas.server.core.http.AasRequest;
import org.eclipse.slm.aas.server.core.http.FormPart;
import org.eclipse.slm.aas.server.core.internal.json.AasServerJson;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;

/**
 * Reads request bodies: AAS JSON with the server's AAS4J mapper, ValueOnly JSON with the shared codec, and the
 * {@code multipart/form-data} of attachment and thumbnail uploads. A missing or unreadable body is a 400. The
 * {@code Content-Type} of JSON bodies is not checked, so clients that send none still work.
 *
 * <p><b>Internal:</b> used by the server core; not part of the public API and may change without notice.
 */
public final class RequestBodies {

    private RequestBodies() {
    }

    /** The whole body; 400 if it cannot be read. */
    public static byte[] bytes(AasRequest request) {
        try (var in = request.body().open()) {
            return in.readAllBytes();
        } catch (IOException e) {
            throw new BadRequestException("The request body could not be read", e);
        }
    }

    /**
     * An AAS model object, e.g. {@code json(request, Submodel.class, "Submodel")}.
     *
     * @throws BadRequestException if the body is empty or not valid AAS JSON of that type
     */
    public static <T> T json(AasRequest request, Class<T> type, String what) {
        var bytes = bytes(request);
        if (isBlank(bytes)) {
            throw new BadRequestException("The request body must contain a " + what);
        }
        try {
            var value = AasServerJson.shared().read(bytes, type);
            if (value == null) {
                throw new BadRequestException("The request body must contain a " + what + ", not null");
            }
            return value;
        } catch (IllegalArgumentException e) {
            throw new BadRequestException("The request body is not a valid " + what + ": " + e.getMessage(), e);
        }
    }

    /** A ValueOnly document; 400 if empty or not valid JSON. */
    public static ValueOnly valueOnly(AasRequest request) {
        var bytes = bytes(request);
        if (isBlank(bytes)) {
            throw new BadRequestException("The request body must contain a ValueOnly value");
        }
        try {
            return ValueOnly.parse(new String(bytes, StandardCharsets.UTF_8));
        } catch (IllegalArgumentException e) {
            throw new BadRequestException("The request body is not valid ValueOnly JSON: " + e.getMessage(), e);
        }
    }

    /**
     * The uploaded file of {@code PUT …/attachment} and {@code PUT …/thumbnail}: the part {@code file} (required),
     * named by the part {@code fileName} (V3.0, V3.1) or, without it, by the file part's {@code filename} (V3.2);
     * its content type is the file part's, {@code application/octet-stream} if none.
     *
     * @throws BadRequestException if the body is no {@code multipart/form-data} or has no {@code file} part
     */
    public static Attachment file(AasRequest request) {
        List<FormPart> parts = request.formParts().orElseGet(() ->
                MultipartForm.parse(request.header("Content-Type").stream().findFirst().orElse(null), bytes(request)));
        var file = parts.stream().filter(p -> p.name().equals("file")).findFirst()
                .orElseThrow(() -> new BadRequestException("The multipart/form-data body has no 'file' part"));
        var fileName = parts.stream().filter(p -> p.name().equals("fileName")).findFirst()
                .map(p -> new String(p.content(), StandardCharsets.UTF_8).strip())
                .filter(name -> !name.isEmpty())
                .or(file::fileName).orElse(null);
        return Attachment.of(file.content(), file.contentType().orElse(null), fileName);
    }

    private static boolean isBlank(byte[] bytes) {
        for (var b : bytes) {
            if (b != ' ' && b != '\n' && b != '\r' && b != '\t') {
                return false;
            }
        }
        return true;
    }
}
```

`aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/json/AasServerJson.java` (patch):

```diff
diff --git a/aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/json/AasServerJson.java b/aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/json/AasServerJson.java
index 01d12f6..625428b 100644
--- a/aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/json/AasServerJson.java
+++ b/aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/json/AasServerJson.java
@@ -93,6 +93,21 @@ public final class AasServerJson {
         }
     }
 
+    /**
+     * Reads AAS JSON from a request body.
+     *
+     * @throws IllegalArgumentException if the bytes are not valid JSON of that type
+     */
+    public <T> T read(byte[] json, Class<T> type) {
+        try {
+            return mapper.readerFor(type).readValue(json);
+        } catch (IOException e) {
+            throw new IllegalArgumentException("Not a valid " + type.getSimpleName() + " in AAS JSON: "
+                    + (e instanceof com.fasterxml.jackson.core.JsonProcessingException j ? j.getOriginalMessage()
+                    : e.getMessage()), e);
+        }
+    }
+
     /**
      * Reads a JSON array of AAS objects.
      *
```

- [ ] **Step 4: Run the tests**

```bash
mvn -B verify -Dgpg.skip=true -pl aas.server/aas.server.core -am \
    -Dtest='org.eclipse.slm.aas.server.**' -Dsurefire.failIfNoSpecifiedTests=false \
    2>&1 | grep -E 'Tests run: [0-9]+, Failures: [0-9]+, Errors: [0-9]+, Skipped: [0-9]+$|BUILD'
```

Expected: the last `Tests run` line is `Tests run: 204, Failures: 0, Errors: 0, Skipped: 0`, then `BUILD SUCCESS`.

- [ ] **Step 5: Commit**

```bash
git add aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/http/AasRequest.java \
        aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/http/FormPart.java \
        aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/handler/MultipartForm.java \
        aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/handler/RequestBodies.java \
        aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/json/AasServerJson.java \
        aas.server/aas.server.core/src/test/java/org/eclipse/slm/aas/server/core/internal/handler/RequestBodiesTest.java
git commit -m "feat(server): Read JSON, ValueOnly and multipart request bodies"
```

### Task 4: Submodel and element writes

Decisions 3 – 5 for `/submodels` and the elements. `SubmodelWrites` handles `POST`/`PUT`/`PATCH`/`DELETE` of submodels and elements (including `$metadata` and `$value` PATCH), `Locations` builds the `Location` headers, `Patches` merges JSON attributes, `IdShortRules` checks idShorts. The handler's `write` dispatches the submodel routes (with the superpath reference check). `MemoryProviders` is the in-memory test provider set of the core tests from here on.

**Files:**
- Modify: `aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/handler/AasEndpointHandler.java`
- Create: `aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/handler/Locations.java`
- Create: `aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/handler/SubmodelWrites.java`
- Modify: `aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/json/AasServerJson.java`
- Create: `aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/model/IdShortRules.java`
- Create: `aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/model/Patches.java`
- Create: `aas.server/aas.server.core/src/test/java/org/eclipse/slm/aas/server/core/handler/SubmodelWritesHandlerTest.java`
- Create: `aas.server/aas.server.core/src/test/java/org/eclipse/slm/aas/server/core/testing/MemoryProviders.java`

- [ ] **Step 1: Write the failing tests**

Apply the patches with `git apply` (or make the same edits by hand) and create the new files exactly as shown.

`aas.server/aas.server.core/src/test/java/org/eclipse/slm/aas/server/core/handler/SubmodelWritesHandlerTest.java` (new, complete content):

```java
package org.eclipse.slm.aas.server.core.handler;

import com.fasterxml.jackson.databind.JsonNode;
import org.eclipse.digitaltwin.aas4j.v3.model.DataTypeDefXsd;
import org.eclipse.digitaltwin.aas4j.v3.model.Property;
import org.eclipse.digitaltwin.aas4j.v3.model.Submodel;
import org.eclipse.digitaltwin.aas4j.v3.model.SubmodelElement;
import org.eclipse.slm.aas.core.id.IdEncoder;
import org.eclipse.slm.aas.core.json.AasJson;
import org.eclipse.slm.aas.core.version.ApiVersion;
import org.eclipse.slm.aas.server.core.endpoint.AasEndpoint;
import org.eclipse.slm.aas.server.core.http.AasRequest;
import org.eclipse.slm.aas.server.core.http.AasResponse;
import org.eclipse.slm.aas.server.core.internal.error.ErrorResponses;
import org.eclipse.slm.aas.server.core.provider.IdShortPath;
import org.eclipse.slm.aas.server.core.testing.MemoryProviders;
import org.eclipse.slm.aas.server.core.testing.TestProviders;
import org.eclipse.slm.aas.server.core.testing.TestShells;
import org.eclipse.slm.aas.server.core.testing.TestSubmodels;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.time.Clock;

import static org.assertj.core.api.Assertions.assertThat;

class SubmodelWritesHandlerTest {

    private static final String NAMEPLATE_ID = "urn:test:sm:nameplate";
    private static final String NAMEPLATE = IdEncoder.encode(NAMEPLATE_ID);
    private static final String READ_ONLY = IdEncoder.encode("urn:ro:sm:1");

    private final MemoryProviders.Submodels writable = new MemoryProviders.Submodels("urn:test:",
            TestSubmodels.nameplate());
    private final TestProviders.Fixed readOnly = new TestProviders.Fixed(
            TestSubmodels.plain("urn:ro:sm:1", "ReadOnly", "urn:sem:ro"));
    private final TestProviders.FixedShells shells = new TestProviders.FixedShells(
            TestShells.shell("urn:test:aas:1", "Robot", NAMEPLATE_ID));

    private AasEndpointHandler handler(ApiVersion version) {
        var endpoint = AasEndpoint.builder("/api/{tenant}").apiVersion(version).submodels(writable, readOnly)
                .shells(shells).build();
        return new AasEndpointHandler(endpoint, new ErrorResponses(Clock.systemUTC(), () -> "corr"));
    }

    private AasResponse send(String method, String pathAndQuery, String body) {
        return send(handler(ApiVersion.V3_2), method, pathAndQuery, body);
    }

    private static AasResponse send(AasEndpointHandler handler, String method, String pathAndQuery, String body) {
        var bytes = body == null ? new byte[0] : body.getBytes(StandardCharsets.UTF_8);
        var q = pathAndQuery.indexOf('?');
        return handler.handle(AasRequest.builder().method(method).baseUrl(java.net.URI.create("http://h"))
                .rawPath("/api/t1" + (q < 0 ? pathAndQuery : pathAndQuery.substring(0, q)))
                .rawQuery(q < 0 ? null : pathAndQuery.substring(q + 1))
                .body(() -> new ByteArrayInputStream(bytes)).build());
    }

    private static String json(Object model, Class<?> type) {
        try {
            return AasJson.mapper().writerFor(type).writeValueAsString(model);
        } catch (Exception e) {
            throw new AssertionError(e);
        }
    }

    private static JsonNode body(AasResponse response) {
        try {
            return AasJson.mapper().readTree(response.bodyBytes());
        } catch (Exception e) {
            throw new AssertionError(e);
        }
    }

    private Submodel stored() {
        return writable.store.get(NAMEPLATE_ID);
    }

    @Test
    void postsSubmodelsAndRefusesDuplicatesForeignIdsAndReadOnlyProviders() {
        var created = send("POST", "/submodels", json(TestSubmodels.plain("urn:test:sm:new", "New", "urn:sem:new"),
                Submodel.class));
        assertThat(created.status()).isEqualTo(201);
        assertThat(created.header("Location")).contains("http://h/api/t1/submodels/"
                + IdEncoder.encode("urn:test:sm:new"));
        assertThat(body(created).get("idShort").asText()).isEqualTo("New");
        assertThat(writable.store).containsKey("urn:test:sm:new");

        assertThat(send("POST", "/submodels", json(TestSubmodels.nameplate(), Submodel.class)).status())
                .isEqualTo(409);
        assertThat(send("POST", "/submodels", json(TestSubmodels.plain("urn:other:1", "O", null), Submodel.class))
                .status()).isEqualTo(400);
        assertThat(send("POST", "/submodels", json(TestSubmodels.plain("urn:ro:sm:1", "R", null), Submodel.class))
                .status()).isEqualTo(501);
        assertThat(send("POST", "/submodels", "{").status()).isEqualTo(400);
        assertThat(send("POST", "/submodels", json(TestSubmodels.plain("urn:test:sm:bad", "3bad", null),
                Submodel.class)).status()).isEqualTo(400);
    }

    @Test
    void putsSubmodelsWith204Or201AndChecksTheId() {
        var changed = TestSubmodels.nameplate();
        changed.setIdShort("Changed");
        assertThat(send("PUT", "/submodels/" + NAMEPLATE, json(changed, Submodel.class)).status()).isEqualTo(204);
        assertThat(stored().getIdShort()).isEqualTo("Changed");

        var other = TestSubmodels.plain("urn:test:sm:other", "Other", null);
        assertThat(send("PUT", "/submodels/" + NAMEPLATE, json(other, Submodel.class)).status()).isEqualTo(400);
        var created = send("PUT", "/submodels/" + IdEncoder.encode("urn:test:sm:other"), json(other, Submodel.class));
        assertThat(created.status()).isEqualTo(201);
        assertThat(created.header("Location")).contains("http://h/api/t1/submodels/"
                + IdEncoder.encode("urn:test:sm:other"));
        var v30 = send(handler(ApiVersion.V3_0), "PUT", "/submodels/" + IdEncoder.encode("urn:test:sm:v30"),
                json(TestSubmodels.plain("urn:test:sm:v30", "V30", null), Submodel.class));
        assertThat(v30.status()).isEqualTo(204);

        assertThat(send("PUT", "/submodels/" + READ_ONLY, json(TestSubmodels.plain("urn:ro:sm:1", "R", null),
                Submodel.class)).status()).isEqualTo(501);
        assertThat(send("PUT", "/submodels/" + IdEncoder.encode("urn:nobody"), "{}").status()).isEqualTo(404);
        assertThat(send("PUT", "/submodels/" + NAMEPLATE + "?extent=withBlobValue", json(changed, Submodel.class))
                .status()).isEqualTo(400);
        assertThat(send("PUT", "/submodels/" + NAMEPLATE + "?level=core", json(changed, Submodel.class)).status())
                .isEqualTo(204);
    }

    @Test
    void patchesSubmodelsMetadataAndValues() {
        assertThat(send("PATCH", "/submodels/" + NAMEPLATE, "{\"modelType\":\"Submodel\",\"idShort\":\"Patched\"}")
                .status()).isEqualTo(204);
        assertThat(stored().getIdShort()).isEqualTo("Patched");
        assertThat(stored().getSubmodelElements()).hasSize(8);

        assertThat(send("PATCH", "/submodels/" + NAMEPLATE + "/$metadata",
                "{\"modelType\":\"Submodel\",\"id\":\"" + NAMEPLATE_ID + "\",\"idShort\":\"Meta\"}").status())
                .isEqualTo(204);
        assertThat(stored().getIdShort()).isEqualTo("Meta");
        assertThat(stored().getSemanticId()).isNull();
        assertThat(stored().getSubmodelElements()).hasSize(8);

        assertThat(send("PATCH", "/submodels/" + NAMEPLATE + "/$value", "{\"Temperature\":30.5}").status())
                .isEqualTo(204);
        assertThat(((Property) IdShortPath.parse("Temperature").find(stored()).orElseThrow()).getValue())
                .isEqualTo("30.5");
        assertThat(send("PATCH", "/submodels/" + NAMEPLATE + "/$value", "{\"Unknown\":1}").status()).isEqualTo(400);
    }

    @Test
    void deletesSubmodels() {
        assertThat(send("DELETE", "/submodels/" + NAMEPLATE, null).status()).isEqualTo(204);
        assertThat(send("DELETE", "/submodels/" + NAMEPLATE, null).status()).isEqualTo(404);
        assertThat(send("DELETE", "/submodels/" + READ_ONLY, null).status()).isEqualTo(501);
    }

    @Test
    void postsElementsWithLocationsAndChecks() {
        var top = send("POST", "/submodels/" + NAMEPLATE + "/submodel-elements",
                json(TestSubmodels.property("Pressure", DataTypeDefXsd.INT, "3"), SubmodelElement.class));
        assertThat(top.status()).isEqualTo(201);
        assertThat(top.header("Location")).contains("http://h/api/t1/submodels/" + NAMEPLATE
                + "/submodel-elements/Pressure");
        var item = send("POST", "/submodels/" + NAMEPLATE + "/submodel-elements/Readings",
                json(TestSubmodels.property(null, DataTypeDefXsd.INT, "3"), SubmodelElement.class));
        assertThat(item.status()).isEqualTo(201);
        assertThat(item.header("Location")).hasValueSatisfying(l -> assertThat(l).endsWith("/Readings%5B2%5D"));
        assertThat(send("POST", "/submodels/" + NAMEPLATE + "/submodel-elements/Nameplate",
                json(TestSubmodels.property("Serial", DataTypeDefXsd.STRING, "x"), SubmodelElement.class)).status())
                .isEqualTo(409);
        assertThat(send("POST", "/submodels/" + NAMEPLATE + "/submodel-elements/Missing",
                json(TestSubmodels.property("A", DataTypeDefXsd.STRING, "x"), SubmodelElement.class)).status())
                .isEqualTo(404);
        assertThat(send("POST", "/submodels/" + NAMEPLATE + "/submodel-elements",
                json(TestSubmodels.property("3abc", DataTypeDefXsd.STRING, "x"), SubmodelElement.class)).status())
                .isEqualTo(400);
        assertThat(send("POST", "/submodels/" + NAMEPLATE + "/submodel-elements/Name%20With%20Space",
                json(TestSubmodels.property("A", DataTypeDefXsd.STRING, "x"), SubmodelElement.class)).status())
                .isEqualTo(400);
        assertThat(IdShortPath.parse("Pressure").find(stored())).isPresent();
        assertThat(IdShortPath.parse("Readings[2]").find(stored())).isPresent();
    }

    @Test
    void putsPatchesAndDeletesElements() {
        var path = "/submodels/" + NAMEPLATE + "/submodel-elements/Nameplate.Serial";
        assertThat(send("PUT", path, json(TestSubmodels.property("Serial", DataTypeDefXsd.STRING, "SN-9"),
                SubmodelElement.class)).status()).isEqualTo(204);
        assertThat(send("PUT", path, json(TestSubmodels.property("Other", DataTypeDefXsd.STRING, "SN-9"),
                SubmodelElement.class)).status()).isEqualTo(400);
        var created = send("PUT", "/submodels/" + NAMEPLATE + "/submodel-elements/Nameplate.Batch",
                json(TestSubmodels.property("Batch", DataTypeDefXsd.STRING, "B"), SubmodelElement.class));
        assertThat(created.status()).isEqualTo(201);
        assertThat(send("PUT", "/submodels/" + NAMEPLATE + "/submodel-elements/Missing.Batch",
                json(TestSubmodels.property("Batch", DataTypeDefXsd.STRING, "B"), SubmodelElement.class)).status())
                .isEqualTo(404);

        assertThat(send("PATCH", path + "/$value", "\"SN-10\"").status()).isEqualTo(204);
        assertThat(send("PATCH", path + "/$metadata", "{\"modelType\":\"Property\",\"idShort\":\"Serial\","
                + "\"valueType\":\"xs:string\",\"category\":\"PARAMETER\"}").status()).isEqualTo(204);
        assertThat(send("PATCH", path, "{\"modelType\":\"Property\",\"description\":[{\"language\":\"en\","
                + "\"text\":\"Serial number\"}]}").status()).isEqualTo(204);
        assertThat(send("PATCH", path, "{\"modelType\":\"Range\"}").status()).isEqualTo(400);
        var serial = (Property) IdShortPath.parse("Nameplate.Serial").find(stored()).orElseThrow();
        assertThat(serial.getValue()).isEqualTo("SN-10");
        assertThat(serial.getCategory()).isEqualTo("PARAMETER");
        assertThat(serial.getDescription()).hasSize(1);
        assertThat(send("PATCH", "/submodels/" + NAMEPLATE + "/submodel-elements/Reset/$value", "{}").status())
                .isEqualTo(400);
        assertThat(send("PATCH", "/submodels/" + NAMEPLATE + "/submodel-elements/Missing/$value", "1").status())
                .isEqualTo(404);

        assertThat(send("DELETE", path, null).status()).isEqualTo(204);
        assertThat(send("DELETE", path, null).status()).isEqualTo(404);
        assertThat(IdShortPath.parse("Nameplate.Serial").find(stored())).isEmpty();
    }

    @Test
    void superpathWritesCheckTheShellFirst() {
        var superpath = "/shells/" + IdEncoder.encode("urn:test:aas:1") + "/submodels/" + NAMEPLATE
                + "/submodel-elements/Temperature";
        assertThat(send("PUT", superpath, json(TestSubmodels.property("Temperature", DataTypeDefXsd.DOUBLE, "1.0"),
                SubmodelElement.class)).status()).isEqualTo(204);
        assertThat(((Property) IdShortPath.parse("Temperature").find(stored()).orElseThrow()).getValue())
                .isEqualTo("1.0");
        assertThat(send("DELETE", "/shells/" + IdEncoder.encode("urn:test:aas:1") + "/submodels/" + READ_ONLY
                + "/submodel-elements/A", null).status()).isEqualTo(404);
        assertThat(send("PATCH", superpath + "?extent=withBlobValue", "1").status()).isEqualTo(400);
    }

    @Test
    void endpointsWithoutWritableProvidersAnswer501BeforeParsingIds() {
        var endpoint = AasEndpoint.builder("/api/{tenant}").submodels(readOnly).build();
        var handler = new AasEndpointHandler(endpoint, new ErrorResponses(Clock.systemUTC(), () -> "corr"));
        assertThat(send(handler, "PUT", "/submodels/!!!", "{}").status()).isEqualTo(501);
        assertThat(send(handler, "POST", "/submodels", "{}").status()).isEqualTo(501);
    }
}
```

`aas.server/aas.server.core/src/test/java/org/eclipse/slm/aas/server/core/testing/MemoryProviders.java` (new, complete content):

```java
package org.eclipse.slm.aas.server.core.testing;

import org.eclipse.digitaltwin.aas4j.v3.model.Submodel;
import org.eclipse.slm.aas.core.paging.Page;
import org.eclipse.slm.aas.core.paging.PageRequest;
import org.eclipse.slm.aas.server.core.provider.PutResult;
import org.eclipse.slm.aas.server.core.provider.RequestContext;
import org.eclipse.slm.aas.server.core.provider.SubmodelFilter;
import org.eclipse.slm.aas.server.core.provider.WritableSubmodelProvider;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentSkipListMap;

/** Writable in-memory providers for the core tests of the optional capabilities. */
public final class MemoryProviders {

    private MemoryProviders() {
    }

    /**
     * A writable submodel provider for the ids that start with {@code prefix}; implements only the abstract write
     * methods, so element writes use the read-modify-write defaults.
     */
    public static class Submodels implements WritableSubmodelProvider {

        private final String prefix;
        public final Map<String, Submodel> store = new ConcurrentSkipListMap<>();

        public Submodels(String prefix, Submodel... submodels) {
            this.prefix = prefix;
            for (var submodel : submodels) {
                store.put(submodel.getId(), submodel);
            }
        }

        @Override
        public boolean handles(String submodelId) {
            return submodelId.startsWith(prefix);
        }

        @Override
        public Optional<Submodel> getSubmodel(String submodelId, RequestContext ctx) {
            return Optional.ofNullable(store.get(submodelId));
        }

        @Override
        public Page<Submodel> listSubmodels(SubmodelFilter filter, PageRequest page, RequestContext ctx) {
            return new Page<>(List.copyOf(store.values()), Optional.empty());
        }

        @Override
        public PutResult putSubmodel(String submodelId, Submodel submodel, RequestContext ctx) {
            return store.put(submodelId, submodel) == null ? PutResult.CREATED : PutResult.REPLACED;
        }

        @Override
        public boolean deleteSubmodel(String submodelId, RequestContext ctx) {
            return store.remove(submodelId) != null;
        }
    }
}
```

- [ ] **Step 2: Run them and see them fail**

```bash
mvn -B verify -Dgpg.skip=true -pl aas.server/aas.server.core -am \
    -Dtest='org.eclipse.slm.aas.server.**' -Dsurefire.failIfNoSpecifiedTests=false \
    2>&1 | grep -E 'Tests run: [0-9]+, Failures: [0-9]+, Errors: [0-9]+, Skipped: [0-9]+$|BUILD'
```

Expected: a compilation error (`cannot find symbol` for the types and methods this task adds), `BUILD FAILURE`.

- [ ] **Step 3: Implement**

`aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/handler/AasEndpointHandler.java` (patch):

```diff
diff --git a/aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/handler/AasEndpointHandler.java b/aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/handler/AasEndpointHandler.java
index ccd5bd2..b36383c 100644
--- a/aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/handler/AasEndpointHandler.java
+++ b/aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/handler/AasEndpointHandler.java
@@ -14,6 +14,7 @@ import org.eclipse.slm.aas.server.core.internal.handler.QueryParameters;
 import org.eclipse.slm.aas.server.core.internal.handler.ServiceReads;
 import org.eclipse.slm.aas.server.core.internal.handler.ShellReads;
 import org.eclipse.slm.aas.server.core.internal.handler.SubmodelReads;
+import org.eclipse.slm.aas.server.core.internal.handler.SubmodelWrites;
 import org.eclipse.slm.aas.server.core.provider.RequestContext;
 import org.eclipse.slm.aas.server.core.internal.routing.Capabilities;
 import org.eclipse.slm.aas.server.core.internal.routing.ConceptDescriptionLister;
@@ -42,6 +43,7 @@ public final class AasEndpointHandler {
     private final RouteParser parser;
     private final Capabilities capabilities;
     private final SubmodelReads submodelReads;
+    private final SubmodelWrites submodelWrites;
     private final ShellReads shellReads;
     private final ConceptDescriptionReads conceptDescriptionReads;
     private final ServiceReads serviceReads;
@@ -64,6 +66,7 @@ public final class AasEndpointHandler {
         var shellLister = new ShellLister(endpoint.shellProviders(), policy);
         var conceptDescriptionLister = new ConceptDescriptionLister(endpoint.conceptDescriptionProviders(), policy);
         this.submodelReads = new SubmodelReads(endpoint.apiVersion(), resolver, lister);
+        this.submodelWrites = new SubmodelWrites(endpoint, resolver);
         this.shellReads = new ShellReads(endpoint, new ShellResolver(endpoint.shellProviders()), shellLister,
                 new SubmodelReferences(endpoint.submodelProviders(), policy));
         this.conceptDescriptionReads = new ConceptDescriptionReads(endpoint.apiVersion(),
@@ -171,10 +174,23 @@ public final class AasEndpointHandler {
         }
     }
 
-    /** {@code POST}, {@code PUT}, {@code PATCH} and {@code DELETE} of the optional capabilities. */
+    /**
+     * {@code POST}, {@code PUT}, {@code PATCH} and {@code DELETE} of the optional capabilities. Invalid modifiers are
+     * 400 first; below the superpaths the shell must exist and reference the submodel (404), as for reads.
+     */
     private AasResponse write(Route route, String method, java.util.Map<String, java.util.List<String>> query,
                               AasRequest request, RequestContext ctx) {
-        throw new NotImplementedException(route.describe(method) + " is not implemented by this server");
+        ModifierRules.parse(route, query, method);
+        return switch (route.kind()) {
+            case SUBMODELS, SUBMODEL, ELEMENTS, ELEMENT -> {
+                if (route.scope() != Route.Scope.REPOSITORY) {
+                    shellReads.requireReference(route, ctx);
+                }
+                yield submodelWrites.write(route, method, request, ctx);
+            }
+            default -> throw new NotImplementedException(route.describe(method) + " is not implemented by this"
+                    + " server");
+        };
     }
 
     /**
```

`aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/handler/Locations.java` (new, complete content):

```java
package org.eclipse.slm.aas.server.core.internal.handler;

import org.eclipse.slm.aas.server.core.provider.IdShortPath;
import org.eclipse.slm.aas.server.core.provider.RequestContext;

import java.nio.charset.StandardCharsets;

/**
 * The URLs of {@code Location} headers, built from the external base URL of the request and its raw path, so that
 * they keep the scope of the request (top level, {@code /shells/{aasId}/…} or {@code /aas/…}) and the base-path
 * variables.
 *
 * <p><b>Internal:</b> used by the server core; not part of the public API and may change without notice.
 */
public final class Locations {

    private static final String ELEMENTS = "/submodel-elements";

    private Locations() {
    }

    /** The URL of the request itself, e.g. for a {@code PUT} that created the resource. */
    public static String requestUrl(RequestContext ctx, String rawPath) {
        var base = ctx.externalBaseUrl().toString();
        while (base.endsWith("/")) {
            base = base.substring(0, base.length() - 1);
        }
        return base + rawPath;
    }

    /**
     * The URL of the element at {@code path}, for a {@code POST …/submodel-elements[/{idShortPath}]} request: the
     * request's path up to {@code /submodel-elements}, followed by the encoded path.
     */
    public static String elementUrl(RequestContext ctx, String rawPath, IdShortPath path) {
        var end = rawPath.lastIndexOf(ELEMENTS);
        return requestUrl(ctx, rawPath.substring(0, end + ELEMENTS.length())) + "/" + encode(path.toString());
    }

    /** {@code invoke-async[/$value]} → {@code operation-status/{handleId}}. */
    public static String operationStatusUrl(RequestContext ctx, String rawPath, String handleId) {
        return operationUrl(ctx, rawPath, "/operation-status/" + handleId);
    }

    /** {@code operation-status/{handleId}} → {@code operation-results/{handleId}[/$value]}. */
    public static String operationResultUrl(RequestContext ctx, String rawPath, String handleId, boolean value) {
        return operationUrl(ctx, rawPath, "/operation-results/" + handleId + (value ? "/$value" : ""));
    }

    private static String operationUrl(RequestContext ctx, String rawPath, String suffix) {
        var elements = rawPath.lastIndexOf(ELEMENTS);
        var elementEnd = rawPath.indexOf('/', elements + ELEMENTS.length() + 1);
        return requestUrl(ctx, rawPath.substring(0, elementEnd)) + suffix;
    }

    /** Percent-encodes everything but unreserved characters (RFC 3986), e.g. {@code Readings[2]} → {@code Readings%5B2%5D}. */
    static String encode(String segment) {
        var builder = new StringBuilder();
        for (var b : segment.getBytes(StandardCharsets.UTF_8)) {
            var c = (char) (b & 0xFF);
            if ((c >= 'A' && c <= 'Z') || (c >= 'a' && c <= 'z') || (c >= '0' && c <= '9') || c == '-' || c == '.'
                    || c == '_' || c == '~') {
                builder.append(c);
            } else {
                builder.append('%').append(String.format("%02X", b & 0xFF));
            }
        }
        return builder.toString();
    }
}
```

`aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/handler/SubmodelWrites.java` (new, complete content):

```java
package org.eclipse.slm.aas.server.core.internal.handler;

import org.eclipse.digitaltwin.aas4j.v3.model.Capability;
import org.eclipse.digitaltwin.aas4j.v3.model.Operation;
import org.eclipse.digitaltwin.aas4j.v3.model.Submodel;
import org.eclipse.digitaltwin.aas4j.v3.model.SubmodelElement;
import org.eclipse.digitaltwin.aas4j.v3.model.SubmodelElementList;
import org.eclipse.slm.aas.core.valueonly.ValueOnlyMapper;
import org.eclipse.slm.aas.core.valueonly.ValueOnlyMappingException;
import org.eclipse.slm.aas.core.version.ApiVersion;
import org.eclipse.slm.aas.server.core.endpoint.AasEndpoint;
import org.eclipse.slm.aas.server.core.error.BadRequestException;
import org.eclipse.slm.aas.server.core.error.ConflictException;
import org.eclipse.slm.aas.server.core.error.NotFoundException;
import org.eclipse.slm.aas.server.core.error.NotImplementedException;
import org.eclipse.slm.aas.server.core.http.AasRequest;
import org.eclipse.slm.aas.server.core.http.AasResponse;
import org.eclipse.slm.aas.server.core.internal.json.AasServerJson;
import org.eclipse.slm.aas.server.core.internal.model.IdShortRules;
import org.eclipse.slm.aas.server.core.internal.model.Patches;
import org.eclipse.slm.aas.server.core.internal.model.SubmodelEdits;
import org.eclipse.slm.aas.server.core.internal.routing.Route;
import org.eclipse.slm.aas.server.core.internal.routing.SubmodelResolver;
import org.eclipse.slm.aas.server.core.provider.IdShortPath;
import org.eclipse.slm.aas.server.core.provider.PutResult;
import org.eclipse.slm.aas.server.core.provider.RequestContext;
import org.eclipse.slm.aas.server.core.provider.WritableSubmodelProvider;

/**
 * The writes of the Submodel Repository and Submodel Service full profiles, through {@link WritableSubmodelProvider}:
 * {@code POST /submodels}; {@code PUT}, {@code PATCH} (also {@code $metadata}, {@code $value}) and {@code DELETE} of
 * submodels and elements; {@code POST} of elements. The same requests below the superpaths arrive here after the
 * superpath check.
 *
 * <p>Order of checks: the idShort path of the request follows the strict rule (400); a provider handles the
 * submodel id (404, or 400 for {@code POST /submodels}); it is writable (501); the body is readable (400); ids and
 * idShorts of path and body agree (400); the new id or idShort is free (409); the parent exists (404).
 *
 * <p>Answers: {@code POST} 201 with {@code Location} and the created resource; {@code PUT} 204, or 201 with
 * {@code Location} and the body if the provider created the resource (V3.1 and later; 204 on V3.0, which defines no
 * 201 there); {@code PATCH} and {@code DELETE} 204.
 *
 * <p><b>Internal:</b> used by the server core; not part of the public API and may change without notice.
 */
public final class SubmodelWrites {

    private final AasEndpoint endpoint;
    private final SubmodelResolver resolver;
    private final ValueOnlyMapper valueOnly;
    private final AasServerJson json = AasServerJson.shared();

    public SubmodelWrites(AasEndpoint endpoint, SubmodelResolver resolver) {
        this.endpoint = endpoint;
        this.resolver = resolver;
        this.valueOnly = ValueOnlyMapper.forVersion(endpoint.apiVersion());
    }

    public AasResponse write(Route route, String method, AasRequest request, RequestContext ctx) {
        return switch (route.kind()) {
            case SUBMODELS -> createSubmodel(request, ctx);
            case SUBMODEL -> switch (method) {
                case "PUT" -> putSubmodel(route, request, ctx);
                case "PATCH" -> patchSubmodel(route, request, ctx);
                case "DELETE" -> deleteSubmodel(route, ctx);
                default -> throw unexpected(route, method);
            };
            case ELEMENTS -> createElement(route, null, request, ctx);
            case ELEMENT -> {
                var path = IdShortRules.strictPath(route.idShortPath());
                yield switch (method) {
                    case "POST" -> createElement(route, path, request, ctx);
                    case "PUT" -> putElement(route, path, request, ctx);
                    case "PATCH" -> patchElement(route, path, request, ctx);
                    case "DELETE" -> deleteElement(route, path, ctx);
                    default -> throw unexpected(route, method);
                };
            }
            default -> throw unexpected(route, method);
        };
    }

    /**
     * The writable provider of a submodel id: 404 if no provider handles it, 501 if its provider cannot write.
     */
    public WritableSubmodelProvider writable(String submodelId) {
        var provider = resolver.providerFor(submodelId).orElseThrow(() -> submodelNotFound(submodelId));
        if (!(provider instanceof WritableSubmodelProvider writable)) {
            throw new NotImplementedException("Submodel '" + submodelId + "' is read-only: its provider does not"
                    + " implement WritableSubmodelProvider");
        }
        return writable;
    }

    private AasResponse createSubmodel(AasRequest request, RequestContext ctx) {
        var submodel = RequestBodies.json(request, Submodel.class, "Submodel");
        var id = requireId(submodel.getId());
        var provider = resolver.providerFor(id).orElseThrow(() -> new BadRequestException(
                "No submodel provider of this endpoint handles the id '" + id + "'"));
        if (!(provider instanceof WritableSubmodelProvider writable)) {
            throw new NotImplementedException("Submodels with the id '" + id + "' are read-only: their provider"
                    + " does not implement WritableSubmodelProvider");
        }
        IdShortRules.requireStrict(submodel);
        if (writable.getSubmodel(id, ctx).isPresent()) {
            throw new ConflictException("Submodel '" + id + "' already exists");
        }
        var created = writable.createSubmodel(submodel, ctx);
        return AasResponse.builder(201).header(AasResponse.CONTENT_TYPE, AasResponse.APPLICATION_JSON)
                .header("Location", endpoint.submodelUrl(ctx, id))
                .body(json.write(created == null ? submodel : created, Submodel.class)).build();
    }

    private AasResponse putSubmodel(Route route, AasRequest request, RequestContext ctx) {
        var id = route.submodelId();
        var provider = writable(id);
        var submodel = RequestBodies.json(request, Submodel.class, "Submodel");
        requireSameId(id, submodel.getId());
        IdShortRules.requireStrict(submodel);
        return put(provider.putSubmodel(id, submodel, ctx), json.write(submodel, Submodel.class), request, ctx);
    }

    private AasResponse patchSubmodel(Route route, AasRequest request, RequestContext ctx) {
        var id = route.submodelId();
        var provider = writable(id);
        var current = provider.getSubmodel(id, ctx).orElseThrow(() -> submodelNotFound(id));
        Submodel patched = switch (route.representation()) {
            case NORMAL -> {
                var patch = RequestBodies.json(request, Submodel.class, "Submodel");
                if (patch.getId() != null) {
                    requireSameId(id, patch.getId());
                }
                yield Patches.merge(current, patch);
            }
            case METADATA -> {
                var metadata = RequestBodies.json(request, Submodel.class, "Submodel metadata");
                if (metadata.getId() != null) {
                    requireSameId(id, metadata.getId());
                }
                var result = Patches.withMetadata(current, metadata);
                result.setId(id);
                yield result;
            }
            case VALUE -> {
                var values = RequestBodies.valueOnly(request);
                try {
                    yield valueOnly.applyValues(current, values);
                } catch (ValueOnlyMappingException e) {
                    throw new BadRequestException("The ValueOnly body does not fit submodel '" + id + "': "
                            + e.getMessage(), e);
                }
            }
            default -> throw unexpected(route, "PATCH");
        };
        IdShortRules.requireStrict(patched);
        provider.putSubmodel(id, patched, ctx);
        return AasResponse.builder(204).build();
    }

    private AasResponse deleteSubmodel(Route route, RequestContext ctx) {
        var id = route.submodelId();
        if (!writable(id).deleteSubmodel(id, ctx)) {
            throw submodelNotFound(id);
        }
        return AasResponse.builder(204).build();
    }

    private AasResponse createElement(Route route, IdShortPath parent, AasRequest request, RequestContext ctx) {
        var id = route.submodelId();
        var provider = writable(id);
        var element = RequestBodies.json(request, SubmodelElement.class, "SubmodelElement");
        var submodel = provider.getSubmodel(id, ctx).orElseThrow(() -> submodelNotFound(id));
        var listItem = parent != null && parent.find(submodel).orElse(null) instanceof SubmodelElementList;
        IdShortRules.requireStrict(element, listItem);
        // a dry run on the current submodel: 404 for a missing parent, 409 for a taken idShort, 400 for a parent
        // that cannot contain elements, whatever the provider's own implementation checks
        SubmodelEdits.insert(submodel, parent, element);
        var path = provider.createSubmodelElement(id, parent, element, ctx);
        return AasResponse.builder(201).header(AasResponse.CONTENT_TYPE, AasResponse.APPLICATION_JSON)
                .header("Location", Locations.elementUrl(ctx, request.rawPath(), path))
                .body(json.write(element, SubmodelElement.class)).build();
    }

    private AasResponse putElement(Route route, IdShortPath path, AasRequest request, RequestContext ctx) {
        var id = route.submodelId();
        var provider = writable(id);
        var element = RequestBodies.json(request, SubmodelElement.class, "SubmodelElement");
        var listItem = path.segments().getLast() instanceof IdShortPath.Index;
        if (!listItem) {
            requireSameIdShort(path, element.getIdShort());
        }
        IdShortRules.requireStrict(element, listItem);
        requireParent(id, path, ctx);
        return put(provider.putSubmodelElement(id, path, element, ctx), json.write(element, SubmodelElement.class),
                request, ctx);
    }

    private AasResponse patchElement(Route route, IdShortPath path, AasRequest request, RequestContext ctx) {
        var id = route.submodelId();
        var provider = writable(id);
        var current = provider.getSubmodelElement(id, path, ctx).orElseThrow(() -> elementNotFound(id, path));
        var listItem = path.segments().getLast() instanceof IdShortPath.Index;
        SubmodelElement patched = switch (route.representation()) {
            case NORMAL -> Patches.merge(current, RequestBodies.json(request, SubmodelElement.class,
                    "SubmodelElement"));
            case METADATA -> Patches.withMetadata(current, RequestBodies.json(request, SubmodelElement.class,
                    "SubmodelElement metadata"));
            case VALUE -> {
                if (current instanceof Operation || current instanceof Capability) {
                    throw new BadRequestException("Submodel element '" + path + "' is an "
                            + (current instanceof Operation ? "Operation" : "Capability")
                            + " and has no ValueOnly representation");
                }
                var values = RequestBodies.valueOnly(request);
                try {
                    yield valueOnly.applyValues(current, values);
                } catch (ValueOnlyMappingException e) {
                    throw new BadRequestException("The ValueOnly body does not fit submodel element '" + path
                            + "': " + e.getMessage(), e);
                }
            }
            default -> throw unexpected(route, "PATCH");
        };
        if (!listItem) {
            requireSameIdShort(path, patched.getIdShort());
        }
        IdShortRules.requireStrict(patched, listItem);
        provider.putSubmodelElement(id, path, patched, ctx);
        return AasResponse.builder(204).build();
    }

    private AasResponse deleteElement(Route route, IdShortPath path, RequestContext ctx) {
        var id = route.submodelId();
        if (!writable(id).deleteSubmodelElement(id, path, ctx)) {
            throw elementNotFound(id, path);
        }
        return AasResponse.builder(204).build();
    }

    /** 204, or 201 with {@code Location} and the written body if the provider created the resource (V3.1+). */
    private AasResponse put(PutResult result, byte[] body, AasRequest request, RequestContext ctx) {
        if (result == PutResult.CREATED && endpoint.apiVersion().isAtLeast(ApiVersion.V3_1)) {
            return AasResponse.builder(201).header(AasResponse.CONTENT_TYPE, AasResponse.APPLICATION_JSON)
                    .header("Location", Locations.requestUrl(ctx, request.rawPath())).body(body).build();
        }
        return AasResponse.builder(204).build();
    }

    private void requireParent(String id, IdShortPath path, RequestContext ctx) {
        var segments = path.segments();
        if (segments.size() == 1) {
            resolver.submodel(id, ctx).orElseThrow(() -> submodelNotFound(id));
            return;
        }
        var parent = new IdShortPath(segments.subList(0, segments.size() - 1));
        resolver.element(id, parent, ctx).orElseThrow(() -> elementNotFound(id, parent));
    }

    static String requireId(String id) {
        if (id == null || id.isBlank()) {
            throw new BadRequestException("The body has no id");
        }
        return id;
    }

    static void requireSameId(String pathId, String bodyId) {
        if (!pathId.equals(requireId(bodyId))) {
            throw new BadRequestException("The id of the body ('" + bodyId + "') differs from the id of the path ('"
                    + pathId + "')");
        }
    }

    private static void requireSameIdShort(IdShortPath path, String idShort) {
        var expected = ((IdShortPath.Key) path.segments().getLast()).idShort();
        if (!expected.equals(idShort)) {
            throw new BadRequestException("The idShort of the body ('" + idShort + "') differs from the last idShort"
                    + " of the path ('" + expected + "')");
        }
    }

    private static IllegalStateException unexpected(Route route, String method) {
        return new IllegalStateException("Not a submodel write: " + route.describe(method));
    }

    static NotFoundException submodelNotFound(String id) {
        return new NotFoundException("Submodel '" + id + "' not found");
    }

    static NotFoundException elementNotFound(String id, IdShortPath path) {
        return new NotFoundException("Submodel element '" + path + "' not found in submodel '" + id + "'");
    }
}
```

`aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/json/AasServerJson.java` (patch):

```diff
diff --git a/aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/json/AasServerJson.java b/aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/json/AasServerJson.java
index 625428b..5b4c389 100644
--- a/aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/json/AasServerJson.java
+++ b/aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/json/AasServerJson.java
@@ -122,6 +122,29 @@ public final class AasServerJson {
         }
     }
 
+    /** The JSON tree of an AAS model object written as its declared type (with {@code modelType}). */
+    public <T> com.fasterxml.jackson.databind.node.ObjectNode tree(T value, Class<? super T> declaredType) {
+        try {
+            return (com.fasterxml.jackson.databind.node.ObjectNode) mapper.readTree(
+                    mapper.writerFor(declaredType).writeValueAsBytes(value));
+        } catch (IOException e) {
+            throw new UncheckedIOException("Cannot convert " + declaredType.getSimpleName(), e);
+        }
+    }
+
+    /**
+     * Reads an AAS model object from a JSON tree.
+     *
+     * @throws IllegalArgumentException if the tree is not valid JSON of that type
+     */
+    public <T> T fromTree(com.fasterxml.jackson.databind.JsonNode tree, Class<T> type) {
+        try {
+            return mapper.readerFor(type).readValue(tree);
+        } catch (IOException e) {
+            throw new IllegalArgumentException("Not a valid " + type.getSimpleName() + " in AAS JSON", e);
+        }
+    }
+
     /** A deep copy of an AAS model object, so that the server never modifies what a provider returned. */
     public <T> T copy(T value, Class<T> declaredType) {
         try {
```

`aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/model/IdShortRules.java` (new, complete content):

```java
package org.eclipse.slm.aas.server.core.internal.model;

import org.eclipse.digitaltwin.aas4j.v3.model.Submodel;
import org.eclipse.digitaltwin.aas4j.v3.model.SubmodelElement;
import org.eclipse.slm.aas.server.core.error.BadRequestException;
import org.eclipse.slm.aas.server.core.provider.IdShortPath;

/**
 * The strict idShort rule of the specification ({@code [A-Za-z][A-Za-z0-9_-]*}) for everything a client writes:
 * reads accept any idShort a provider publishes (see {@link IdShortPath#parse(String)}), writes do not let new ones
 * in. Items of a {@code SubmodelElementList} may have no idShort (AASd-120); if they have one, it must follow the rule
 * as well.
 *
 * <p><b>Internal:</b> used by the server core; not part of the public API and may change without notice.
 */
public final class IdShortRules {

    private IdShortRules() {
    }

    /** The idShort path of a write request; 400 if it does not follow the rule. */
    public static IdShortPath strictPath(IdShortPath path) {
        try {
            return IdShortPath.parseStrict(path.toString());
        } catch (IllegalArgumentException e) {
            throw new BadRequestException(e.getMessage(), e);
        }
    }

    /** Every idShort of the submodel and its elements; 400 at the first that does not follow the rule. */
    public static void requireStrict(Submodel submodel) {
        if (submodel.getIdShort() != null) {
            check(submodel.getIdShort());
        }
        if (submodel.getSubmodelElements() != null) {
            submodel.getSubmodelElements().forEach(e -> requireStrict(e, false));
        }
    }

    /**
     * Every idShort of the element and its descendants.
     *
     * @param listItem whether the element is an item of a list (its idShort may be absent)
     */
    public static void requireStrict(SubmodelElement element, boolean listItem) {
        if (element == null) {
            return;
        }
        if (element.getIdShort() != null || !listItem) {
            check(element.getIdShort());
        }
        var list = ElementTree.isList(element);
        ElementTree.children(element).forEach(child -> requireStrict(child, list));
    }

    private static void check(String idShort) {
        if (!IdShortPath.isStrictIdShort(idShort)) {
            throw new BadRequestException("Invalid idShort '" + idShort + "': expected [A-Za-z][A-Za-z0-9_-]*");
        }
    }
}
```

`aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/model/Patches.java` (new, complete content):

```java
package org.eclipse.slm.aas.server.core.internal.model;

import com.fasterxml.jackson.databind.node.ObjectNode;
import org.eclipse.digitaltwin.aas4j.v3.model.Submodel;
import org.eclipse.digitaltwin.aas4j.v3.model.SubmodelElement;
import org.eclipse.slm.aas.server.core.error.BadRequestException;
import org.eclipse.slm.aas.server.core.internal.json.AasServerJson;

import java.util.Map;
import java.util.Set;

/**
 * The {@code PATCH} semantics of the server, computed on the AAS JSON of the current resource; the result is then
 * written with a {@code PUT} of the provider.
 *
 * <ul>
 *   <li>{@code PATCH} of a submodel or element: every attribute present in the body replaces the current one;
 *   attributes absent from the body are kept (lists such as {@code submodelElements} or {@code value} are replaced
 *   as a whole). The {@code modelType} must not change.</li>
 *   <li>{@code PATCH …/$metadata}: the body is the metadata representation; it replaces all metadata attributes,
 *   while the value attributes (those {@link Views#metadata} leaves out, e.g. {@code submodelElements},
 *   {@code value}, {@code statements}) are kept from the current resource.</li>
 *   <li>{@code PATCH …/$value} is done with the ValueOnly codec of {@code aas.core}, not here.</li>
 * </ul>
 *
 * <p><b>Internal:</b> used by the server core; not part of the public API and may change without notice.
 */
public final class Patches {

    /** The attributes of the value representation per {@code modelType}, as {@link Views#metadata} removes them. */
    private static final Map<String, Set<String>> VALUE_ATTRIBUTES = Map.ofEntries(
            Map.entry("Submodel", Set.of("submodelElements")),
            Map.entry("Property", Set.of("value", "valueId")),
            Map.entry("MultiLanguageProperty", Set.of("value", "valueId")),
            Map.entry("Range", Set.of("min", "max")),
            Map.entry("File", Set.of("value", "contentType")),
            Map.entry("Blob", Set.of("value", "contentType")),
            Map.entry("ReferenceElement", Set.of("value")),
            Map.entry("RelationshipElement", Set.of("first", "second")),
            Map.entry("AnnotatedRelationshipElement", Set.of("first", "second", "annotations")),
            Map.entry("Entity", Set.of("statements", "entityType", "globalAssetId", "specificAssetIds")),
            Map.entry("SubmodelElementCollection", Set.of("value")),
            Map.entry("SubmodelElementList", Set.of("value")),
            Map.entry("BasicEventElement", Set.of("observed")),
            Map.entry("Operation", Set.of("inputVariables", "outputVariables", "inoutputVariables")));

    private Patches() {
    }

    /** {@code PATCH} of a submodel: the body's attributes over the current ones. */
    public static Submodel merge(Submodel current, Submodel patch) {
        return merge(current, patch, Submodel.class);
    }

    /** {@code PATCH} of an element: the body's attributes over the current ones; 400 if the type differs. */
    public static SubmodelElement merge(SubmodelElement current, SubmodelElement patch) {
        return merge(current, patch, SubmodelElement.class);
    }

    /** {@code PATCH …/$metadata} of a submodel: the body with the current {@code submodelElements}. */
    public static Submodel withMetadata(Submodel current, Submodel metadata) {
        return withMetadata(current, metadata, Submodel.class);
    }

    /** {@code PATCH …/$metadata} of an element: the body with the current value attributes; 400 if the type differs. */
    public static SubmodelElement withMetadata(SubmodelElement current, SubmodelElement metadata) {
        return withMetadata(current, metadata, SubmodelElement.class);
    }

    private static <T> T merge(T current, T patch, Class<T> type) {
        var json = AasServerJson.shared();
        var result = json.tree(current, type);
        var changes = json.tree(patch, type);
        requireSameType(result, changes);
        changes.properties().forEach(entry -> result.set(entry.getKey(), entry.getValue()));
        return json.fromTree(result, type);
    }

    private static <T> T withMetadata(T current, T metadata, Class<T> type) {
        var json = AasServerJson.shared();
        var source = json.tree(current, type);
        var result = json.tree(metadata, type);
        requireSameType(source, result);
        for (var attribute : VALUE_ATTRIBUTES.getOrDefault(modelType(source), Set.of())) {
            result.remove(attribute);
            if (source.has(attribute)) {
                result.set(attribute, source.get(attribute));
            }
        }
        return json.fromTree(result, type);
    }

    private static void requireSameType(ObjectNode current, ObjectNode body) {
        if (!modelType(current).equals(modelType(body))) {
            throw new BadRequestException("The body is a " + modelType(body) + ", but the resource is a "
                    + modelType(current));
        }
    }

    private static String modelType(ObjectNode node) {
        return node.path("modelType").asText("");
    }
}
```

- [ ] **Step 4: Run the tests**

```bash
mvn -B verify -Dgpg.skip=true -pl aas.server/aas.server.core -am \
    -Dtest='org.eclipse.slm.aas.server.**' -Dsurefire.failIfNoSpecifiedTests=false \
    2>&1 | grep -E 'Tests run: [0-9]+, Failures: [0-9]+, Errors: [0-9]+, Skipped: [0-9]+$|BUILD'
```

Expected: the last `Tests run` line is `Tests run: 212, Failures: 0, Errors: 0, Skipped: 0`, then `BUILD SUCCESS`.

- [ ] **Step 5: Commit**

```bash
git add aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/handler/AasEndpointHandler.java \
        aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/handler/Locations.java \
        aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/handler/SubmodelWrites.java \
        aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/json/AasServerJson.java \
        aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/model/IdShortRules.java \
        aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/model/Patches.java \
        aas.server/aas.server.core/src/test/java/org/eclipse/slm/aas/server/core/handler/SubmodelWritesHandlerTest.java \
        aas.server/aas.server.core/src/test/java/org/eclipse/slm/aas/server/core/testing/MemoryProviders.java
git commit -m "feat(server): Serve submodel and element writes through WritableSubmodelProvider"
```

### Task 5: Attachments

Decision 6. `AttachmentWrites` serves `PUT`/`DELETE …/attachment`; `SubmodelReads` serves File attachments through `AttachmentProvider` (501 without, as before for every File) and keeps Blobs; `AttachmentResponses` builds the responses of both. `AasEndpointHandlerTest` now expects the 501 message to name `AttachmentProvider`.

**Files:**
- Modify: `aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/handler/AasEndpointHandler.java`
- Create: `aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/handler/AttachmentResponses.java`
- Create: `aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/handler/AttachmentWrites.java`
- Modify: `aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/handler/SubmodelReads.java`
- Modify: `aas.server/aas.server.core/src/test/java/org/eclipse/slm/aas/server/core/handler/AasEndpointHandlerTest.java`
- Create: `aas.server/aas.server.core/src/test/java/org/eclipse/slm/aas/server/core/handler/AttachmentHandlerTest.java`
- Modify: `aas.server/aas.server.core/src/test/java/org/eclipse/slm/aas/server/core/testing/MemoryProviders.java`

- [ ] **Step 1: Write the failing tests**

Apply the patches with `git apply` (or make the same edits by hand) and create the new files exactly as shown.

`aas.server/aas.server.core/src/test/java/org/eclipse/slm/aas/server/core/handler/AasEndpointHandlerTest.java` (patch):

```diff
diff --git a/aas.server/aas.server.core/src/test/java/org/eclipse/slm/aas/server/core/handler/AasEndpointHandlerTest.java b/aas.server/aas.server.core/src/test/java/org/eclipse/slm/aas/server/core/handler/AasEndpointHandlerTest.java
index 2c938b8..fa92b1e 100644
--- a/aas.server/aas.server.core/src/test/java/org/eclipse/slm/aas/server/core/handler/AasEndpointHandlerTest.java
+++ b/aas.server/aas.server.core/src/test/java/org/eclipse/slm/aas/server/core/handler/AasEndpointHandlerTest.java
@@ -233,7 +233,7 @@ class AasEndpointHandlerTest {
         assertThat(attachments.handle(AasRequest.of("GET", base + "Missing/attachment")).status()).isEqualTo(404);
         var file = attachments.handle(AasRequest.of("GET", base + "Manual/attachment"));
         assertThat(file.status()).isEqualTo(501);
-        assertThat(text(file)).contains("File").contains("attachment provider");
+        assertThat(text(file)).contains("File").contains("AttachmentProvider");
         var property = attachments.handle(AasRequest.of("GET", base + "Temperature/attachment"));
         assertThat(property.status()).isEqualTo(405);
         assertThat(text(property)).contains("neither a File nor a Blob");
```

`aas.server/aas.server.core/src/test/java/org/eclipse/slm/aas/server/core/handler/AttachmentHandlerTest.java` (new, complete content):

```java
package org.eclipse.slm.aas.server.core.handler;

import org.eclipse.digitaltwin.aas4j.v3.model.Blob;
import org.eclipse.slm.aas.core.id.IdEncoder;
import org.eclipse.slm.aas.server.core.endpoint.AasEndpoint;
import org.eclipse.slm.aas.server.core.http.AasRequest;
import org.eclipse.slm.aas.server.core.http.AasResponse;
import org.eclipse.slm.aas.server.core.http.FormPart;
import org.eclipse.slm.aas.server.core.internal.error.ErrorResponses;
import org.eclipse.slm.aas.server.core.provider.IdShortPath;
import org.eclipse.slm.aas.server.core.provider.SubmodelProvider;
import org.eclipse.slm.aas.server.core.testing.MemoryProviders;
import org.eclipse.slm.aas.server.core.testing.TestProviders;
import org.eclipse.slm.aas.server.core.testing.TestSubmodels;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class AttachmentHandlerTest {

    private static final String BASE = "/api/t1/submodels/" + IdEncoder.encode("urn:test:sm:attachments")
            + "/submodel-elements/";

    private static AasEndpointHandler handler(SubmodelProvider provider) {
        var endpoint = AasEndpoint.builder("/api/{tenant}").submodels(provider).build();
        return new AasEndpointHandler(endpoint, new ErrorResponses(Clock.systemUTC(), () -> "corr"));
    }

    private static AasResponse upload(AasEndpointHandler handler, String path, String content) {
        return handler.handle(AasRequest.builder().method("PUT").rawPath(BASE + path)
                .formParts(List.of(FormPart.of("fileName", null, null, "doc.pdf".getBytes(StandardCharsets.UTF_8)),
                        FormPart.of("file", "x.bin", "application/pdf", content.getBytes(StandardCharsets.UTF_8))))
                .build());
    }

    @Test
    void filesGoToTheAttachmentProvider() {
        var provider = new MemoryProviders.Attachments("urn:test:", TestSubmodels.attachments());
        var handler = handler(provider);
        assertThat(handler.handle(AasRequest.of("GET", BASE + "Manual/attachment")).status()).isEqualTo(404);
        assertThat(upload(handler, "Manual/attachment", "%PDF").status()).isEqualTo(204);
        assertThat(provider.files.get("urn:test:sm:attachments/Manual").fileName()).contains("doc.pdf");

        var download = handler.handle(AasRequest.of("GET", BASE + "Manual/attachment"));
        assertThat(download.status()).isEqualTo(200);
        assertThat(download.header(AasResponse.CONTENT_TYPE)).contains("application/pdf");
        assertThat(download.header("Content-Disposition")).hasValueSatisfying(v -> assertThat(v)
                .contains("filename=\"doc.pdf\""));
        assertThat(new String(download.bodyBytes(), StandardCharsets.UTF_8)).isEqualTo("%PDF");

        assertThat(handler.handle(AasRequest.of("DELETE", BASE + "Manual/attachment")).status()).isEqualTo(200);
        assertThat(handler.handle(AasRequest.of("DELETE", BASE + "Manual/attachment")).status()).isEqualTo(404);
        assertThat(upload(handler, "Temperature/attachment", "x").status()).isEqualTo(405);
        assertThat(upload(handler, "Missing/attachment", "x").status()).isEqualTo(404);
        assertThat(handler.handle(AasRequest.builder().method("PUT").rawPath(BASE + "Manual/attachment")
                .header("Content-Type", "application/json").build()).status()).isEqualTo(400);
    }

    @Test
    void blobsAreWrittenThroughTheWritableSubmodelProvider() {
        var provider = new MemoryProviders.Submodels("urn:test:", TestSubmodels.attachments());
        var handler = handler(provider);
        assertThat(upload(handler, "Empty/attachment", "new").status()).isEqualTo(204);
        var blob = (Blob) IdShortPath.parse("Empty").find(provider.store.get("urn:test:sm:attachments")).orElseThrow();
        assertThat(new String(blob.getValue(), StandardCharsets.UTF_8)).isEqualTo("new");
        assertThat(blob.getContentType()).isEqualTo("application/pdf");
        assertThat(handler.handle(AasRequest.of("DELETE", BASE + "Image/attachment")).status()).isEqualTo(200);
        assertThat(handler.handle(AasRequest.of("GET", BASE + "Image/attachment")).status()).isEqualTo(404);
        assertThat(handler.handle(AasRequest.of("DELETE", BASE + "Image/attachment")).status()).isEqualTo(404);
        // the provider is writable but no AttachmentProvider: Files are 501
        assertThat(upload(handler, "Manual/attachment", "x").status()).isEqualTo(501);
        assertThat(handler.handle(AasRequest.of("GET", BASE + "Manual/attachment")).status()).isEqualTo(501);
    }

    @Test
    void readOnlyProvidersAnswer501ForAttachmentWrites() {
        var handler = handler(new TestProviders.Fixed(TestSubmodels.attachments()));
        assertThat(upload(handler, "Image/attachment", "x").status()).isEqualTo(501);
        assertThat(handler.handle(AasRequest.of("DELETE", BASE + "Image/attachment")).status()).isEqualTo(501);
    }
}
```

`aas.server/aas.server.core/src/test/java/org/eclipse/slm/aas/server/core/testing/MemoryProviders.java` (patch):

```diff
diff --git a/aas.server/aas.server.core/src/test/java/org/eclipse/slm/aas/server/core/testing/MemoryProviders.java b/aas.server/aas.server.core/src/test/java/org/eclipse/slm/aas/server/core/testing/MemoryProviders.java
index dbe936e..46c9ccf 100644
--- a/aas.server/aas.server.core/src/test/java/org/eclipse/slm/aas/server/core/testing/MemoryProviders.java
+++ b/aas.server/aas.server.core/src/test/java/org/eclipse/slm/aas/server/core/testing/MemoryProviders.java
@@ -1,8 +1,12 @@
 package org.eclipse.slm.aas.server.core.testing;
 
+import org.eclipse.digitaltwin.aas4j.v3.model.File;
 import org.eclipse.digitaltwin.aas4j.v3.model.Submodel;
+import org.eclipse.slm.aas.core.attachment.Attachment;
 import org.eclipse.slm.aas.core.paging.Page;
 import org.eclipse.slm.aas.core.paging.PageRequest;
+import org.eclipse.slm.aas.server.core.provider.AttachmentProvider;
+import org.eclipse.slm.aas.server.core.provider.IdShortPath;
 import org.eclipse.slm.aas.server.core.provider.PutResult;
 import org.eclipse.slm.aas.server.core.provider.RequestContext;
 import org.eclipse.slm.aas.server.core.provider.SubmodelFilter;
@@ -60,4 +64,31 @@ public final class MemoryProviders {
             return store.remove(submodelId) != null;
         }
     }
+
+    /** {@link Submodels} with File contents in memory, keyed by {@code submodelId + "/" + path}. */
+    public static class Attachments extends Submodels implements AttachmentProvider {
+
+        public final Map<String, Attachment> files = new ConcurrentSkipListMap<>();
+
+        public Attachments(String prefix, Submodel... submodels) {
+            super(prefix, submodels);
+        }
+
+        @Override
+        public Optional<Attachment> getAttachment(String submodelId, IdShortPath path, File file,
+                                                  RequestContext ctx) {
+            return Optional.ofNullable(files.get(submodelId + "/" + path));
+        }
+
+        @Override
+        public void putAttachment(String submodelId, IdShortPath path, File file, Attachment attachment,
+                                  RequestContext ctx) {
+            files.put(submodelId + "/" + path, attachment);
+        }
+
+        @Override
+        public boolean deleteAttachment(String submodelId, IdShortPath path, File file, RequestContext ctx) {
+            return files.remove(submodelId + "/" + path) != null;
+        }
+    }
 }
```

- [ ] **Step 2: Run them and see them fail**

```bash
mvn -B verify -Dgpg.skip=true -pl aas.server/aas.server.core -am \
    -Dtest='org.eclipse.slm.aas.server.**' -Dsurefire.failIfNoSpecifiedTests=false \
    2>&1 | grep -E 'Tests run: [0-9]+, Failures: [0-9]+, Errors: [0-9]+, Skipped: [0-9]+$|BUILD'
```

Expected: a compilation error (`cannot find symbol` for the types and methods this task adds), `BUILD FAILURE`.

- [ ] **Step 3: Implement**

`aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/handler/AasEndpointHandler.java` (patch):

```diff
diff --git a/aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/handler/AasEndpointHandler.java b/aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/handler/AasEndpointHandler.java
index b36383c..6cd7435 100644
--- a/aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/handler/AasEndpointHandler.java
+++ b/aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/handler/AasEndpointHandler.java
@@ -13,6 +13,7 @@ import org.eclipse.slm.aas.server.core.internal.handler.PathSegments;
 import org.eclipse.slm.aas.server.core.internal.handler.QueryParameters;
 import org.eclipse.slm.aas.server.core.internal.handler.ServiceReads;
 import org.eclipse.slm.aas.server.core.internal.handler.ShellReads;
+import org.eclipse.slm.aas.server.core.internal.handler.AttachmentWrites;
 import org.eclipse.slm.aas.server.core.internal.handler.SubmodelReads;
 import org.eclipse.slm.aas.server.core.internal.handler.SubmodelWrites;
 import org.eclipse.slm.aas.server.core.provider.RequestContext;
@@ -44,6 +45,7 @@ public final class AasEndpointHandler {
     private final Capabilities capabilities;
     private final SubmodelReads submodelReads;
     private final SubmodelWrites submodelWrites;
+    private final AttachmentWrites attachmentWrites;
     private final ShellReads shellReads;
     private final ConceptDescriptionReads conceptDescriptionReads;
     private final ServiceReads serviceReads;
@@ -67,6 +69,7 @@ public final class AasEndpointHandler {
         var conceptDescriptionLister = new ConceptDescriptionLister(endpoint.conceptDescriptionProviders(), policy);
         this.submodelReads = new SubmodelReads(endpoint.apiVersion(), resolver, lister);
         this.submodelWrites = new SubmodelWrites(endpoint, resolver);
+        this.attachmentWrites = new AttachmentWrites(resolver, submodelWrites);
         this.shellReads = new ShellReads(endpoint, new ShellResolver(endpoint.shellProviders()), shellLister,
                 new SubmodelReferences(endpoint.submodelProviders(), policy));
         this.conceptDescriptionReads = new ConceptDescriptionReads(endpoint.apiVersion(),
@@ -188,6 +191,12 @@ public final class AasEndpointHandler {
                 }
                 yield submodelWrites.write(route, method, request, ctx);
             }
+            case ATTACHMENT -> {
+                if (route.scope() != Route.Scope.REPOSITORY) {
+                    shellReads.requireReference(route, ctx);
+                }
+                yield attachmentWrites.write(route, method, request, ctx);
+            }
             default -> throw new NotImplementedException(route.describe(method) + " is not implemented by this"
                     + " server");
         };
```

`aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/handler/AttachmentResponses.java` (new, complete content):

```java
package org.eclipse.slm.aas.server.core.internal.handler;

import org.eclipse.slm.aas.core.attachment.Attachment;
import org.eclipse.slm.aas.server.core.http.AasResponse;

import java.nio.charset.StandardCharsets;

/**
 * The 200 answer of a download ({@code …/attachment}, {@code …/thumbnail}, an AASX package): the content with its
 * content type ({@code application/octet-stream} if none) and a {@code Content-Disposition: attachment} with an ASCII
 * {@code filename} and the UTF-8 {@code filename*}.
 *
 * <p><b>Internal:</b> used by the server core; not part of the public API and may change without notice.
 */
public final class AttachmentResponses {

    private AttachmentResponses() {
    }

    /** An attachment; its file name, or {@code fallbackName} if it has none. */
    public static AasResponse of(Attachment attachment, String fallbackName) {
        return of(attachment.content(), attachment.contentType(), attachment.fileName().orElse(fallbackName));
    }

    /**
     * @param fileName the file name of the {@code Content-Disposition}; {@code attachment} if blank
     */
    public static AasResponse of(byte[] content, String contentType, String fileName) {
        var name = fileName == null || fileName.isBlank() ? "attachment" : fileName;
        return AasResponse.builder(200)
                .header(AasResponse.CONTENT_TYPE, contentType == null || contentType.isBlank()
                        ? Attachment.DEFAULT_CONTENT_TYPE : contentType)
                .header("Content-Disposition", "attachment; filename=\"" + asciiFallback(name)
                        + "\"; filename*=UTF-8''" + Locations.encode(name))
                .body(content).build();
    }

    private static String asciiFallback(String name) {
        return name.replaceAll("[^A-Za-z0-9._-]", "_");
    }

    /** The answer of a successful attachment or thumbnail {@code DELETE}: 200 without body, as all versions allow. */
    public static AasResponse deleted() {
        return AasResponse.builder(200).build();
    }

    static byte[] utf8(String text) {
        return text.getBytes(StandardCharsets.UTF_8);
    }
}
```

`aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/handler/AttachmentWrites.java` (new, complete content):

```java
package org.eclipse.slm.aas.server.core.internal.handler;

import org.eclipse.digitaltwin.aas4j.v3.model.Blob;
import org.eclipse.digitaltwin.aas4j.v3.model.File;
import org.eclipse.digitaltwin.aas4j.v3.model.SubmodelElement;
import org.eclipse.slm.aas.core.attachment.Attachment;
import org.eclipse.slm.aas.server.core.error.MethodNotAllowedException;
import org.eclipse.slm.aas.server.core.error.NotFoundException;
import org.eclipse.slm.aas.server.core.error.NotImplementedException;
import org.eclipse.slm.aas.server.core.http.AasRequest;
import org.eclipse.slm.aas.server.core.http.AasResponse;
import org.eclipse.slm.aas.server.core.internal.json.AasServerJson;
import org.eclipse.slm.aas.server.core.internal.model.IdShortRules;
import org.eclipse.slm.aas.server.core.internal.routing.Route;
import org.eclipse.slm.aas.server.core.internal.routing.SubmodelResolver;
import org.eclipse.slm.aas.server.core.provider.AttachmentProvider;
import org.eclipse.slm.aas.server.core.provider.IdShortPath;
import org.eclipse.slm.aas.server.core.provider.RequestContext;

import java.util.List;

/**
 * {@code PUT} ({@code multipart/form-data}) and {@code DELETE} of {@code …/submodel-elements/{idShortPath}/attachment}.
 * A {@code File} goes to the {@link AttachmentProvider} of its submodel; a {@code Blob} carries its content itself,
 * so the SDK sets (or clears) its {@code value} and {@code contentType} and writes the element with
 * {@link org.eclipse.slm.aas.server.core.provider.WritableSubmodelProvider#putSubmodelElement}. Any other element is
 * 405. Answers: {@code PUT} 204, {@code DELETE} 200 (the status all versions define for {@code DeleteFileByPath}).
 *
 * <p><b>Internal:</b> used by the server core; not part of the public API and may change without notice.
 */
public final class AttachmentWrites {

    private final SubmodelResolver resolver;
    private final SubmodelWrites submodelWrites;

    public AttachmentWrites(SubmodelResolver resolver, SubmodelWrites submodelWrites) {
        this.resolver = resolver;
        this.submodelWrites = submodelWrites;
    }

    public AasResponse write(Route route, String method, AasRequest request, RequestContext ctx) {
        var id = route.submodelId();
        var path = IdShortRules.strictPath(route.idShortPath());
        var provider = resolver.providerFor(id).orElseThrow(() -> SubmodelWrites.submodelNotFound(id));
        var element = provider.getSubmodelElement(id, path, ctx)
                .orElseThrow(() -> SubmodelWrites.elementNotFound(id, path));
        var put = method.equals("PUT");
        switch (element) {
            case Blob blob -> {
                var writable = submodelWrites.writable(id);
                var copy = (Blob) AasServerJson.shared().copy(blob, SubmodelElement.class);
                if (put) {
                    var attachment = RequestBodies.file(request);
                    copy.setValue(attachment.content());
                    copy.setContentType(attachment.contentType());
                } else {
                    if (blob.getValue() == null || blob.getValue().length == 0) {
                        throw new NotFoundException("Blob '" + path + "' of submodel '" + id + "' has no content");
                    }
                    copy.setValue(null);
                }
                writable.putSubmodelElement(id, path, copy, ctx);
            }
            case File file -> {
                if (!(provider instanceof AttachmentProvider attachments)) {
                    throw new NotImplementedException("The provider of submodel '" + id + "' does not implement"
                            + " AttachmentProvider: the content of the File element '" + path + "' is read-only");
                }
                if (put) {
                    Attachment attachment = RequestBodies.file(request);
                    attachments.putAttachment(id, path, file, attachment, ctx);
                } else if (!attachments.deleteAttachment(id, path, file, ctx)) {
                    throw new NotFoundException("File '" + path + "' of submodel '" + id + "' has no content");
                }
            }
            default -> throw notFileOrBlob(path);
        }
        return put ? AasResponse.builder(204).build() : AttachmentResponses.deleted();
    }

    private static MethodNotAllowedException notFileOrBlob(IdShortPath path) {
        return MethodNotAllowedException.withMessage("Submodel element '" + path + "' is neither a File nor a Blob:"
                + " only those have an attachment", List.of());
    }
}
```

`aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/handler/SubmodelReads.java` (patch):

```diff
diff --git a/aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/handler/SubmodelReads.java b/aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/handler/SubmodelReads.java
index 475d5fb..81f7835 100644
--- a/aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/handler/SubmodelReads.java
+++ b/aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/handler/SubmodelReads.java
@@ -23,6 +23,7 @@ import org.eclipse.slm.aas.server.core.internal.json.AasServerJson;
 import org.eclipse.slm.aas.server.core.internal.model.IdShortPaths;
 import org.eclipse.slm.aas.server.core.internal.model.References;
 import org.eclipse.slm.aas.server.core.internal.model.Views;
+import org.eclipse.slm.aas.server.core.provider.AttachmentProvider;
 import org.eclipse.slm.aas.server.core.provider.IdShortPath;
 import org.eclipse.slm.aas.server.core.provider.RequestContext;
 import org.eclipse.slm.aas.server.core.provider.SubmodelFilter;
@@ -194,42 +195,34 @@ public final class SubmodelReads {
                 if (blob.getValue() == null || blob.getValue().length == 0) {
                     throw new NotFoundException("Blob '" + path + "' of submodel '" + id + "' has no content");
                 }
-                var fileName = fileNameOf(blob.getIdShort());
-                return AasResponse.builder(200)
-                        .header(AasResponse.CONTENT_TYPE, blob.getContentType() == null || blob.getContentType().isBlank()
-                                ? "application/octet-stream" : blob.getContentType())
-                        .header("Content-Disposition", "attachment; filename=\"" + asciiFallback(fileName)
-                                + "\"; filename*=UTF-8''" + percentEncode(fileName))
-                        .body(blob.getValue()).build();
+                return AttachmentResponses.of(blob.getValue(), blob.getContentType(), blob.getIdShort());
+            }
+            case File file -> {
+                if (!(resolver.providerFor(id).orElseThrow(() -> submodelNotFound(id))
+                        instanceof AttachmentProvider attachments)) {
+                    throw new NotImplementedException("The provider of submodel '" + id + "' does not implement"
+                            + " AttachmentProvider: the content of the File element '" + path + "' is not served");
+                }
+                var attachment = attachments.getAttachment(id, path, file, ctx).orElseThrow(() ->
+                        new NotFoundException("File '" + path + "' of submodel '" + id + "' has no content"));
+                return AttachmentResponses.of(attachment, fileNameOf(file));
             }
-            case File file -> throw new NotImplementedException("Downloading the attachment of the File element '"
-                    + path + "' needs an attachment provider, which this server does not offer yet");
             default -> throw MethodNotAllowedException.withMessage("Submodel element '" + path
                     + "' is neither a File nor a Blob: an attachment can only be downloaded from those",
                     List.of());
         }
     }
 
-    private static String fileNameOf(String idShort) {
-        return idShort == null || idShort.isBlank() ? "attachment" : idShort;
-    }
-
-    private static String asciiFallback(String name) {
-        return name.replaceAll("[^A-Za-z0-9._-]", "_");
-    }
-
-    private static String percentEncode(String name) {
-        var builder = new StringBuilder();
-        for (var b : name.getBytes(java.nio.charset.StandardCharsets.UTF_8)) {
-            var c = (char) (b & 0xFF);
-            if ((c >= 'A' && c <= 'Z') || (c >= 'a' && c <= 'z') || (c >= '0' && c <= '9') || c == '-' || c == '.'
-                    || c == '_' || c == '~') {
-                builder.append(c);
-            } else {
-                builder.append('%').append(String.format("%02X", b & 0xFF));
+    /** The last segment of the File's path or URI, else its idShort. */
+    static String fileNameOf(File file) {
+        var value = file.getValue();
+        if (value != null && !value.isBlank()) {
+            var name = value.substring(value.lastIndexOf('/') + 1);
+            if (!name.isBlank()) {
+                return name;
             }
         }
-        return builder.toString();
+        return file.getIdShort();
     }
 
     private static IdShortPath topLevel(SubmodelElement element) {
```

- [ ] **Step 4: Run the tests**

```bash
mvn -B verify -Dgpg.skip=true -pl aas.server/aas.server.core -am \
    -Dtest='org.eclipse.slm.aas.server.**' -Dsurefire.failIfNoSpecifiedTests=false \
    2>&1 | grep -E 'Tests run: [0-9]+, Failures: [0-9]+, Errors: [0-9]+, Skipped: [0-9]+$|BUILD'
```

Expected: the last `Tests run` line is `Tests run: 215, Failures: 0, Errors: 0, Skipped: 0`, then `BUILD SUCCESS`.

- [ ] **Step 5: Commit**

```bash
git add aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/handler/AasEndpointHandler.java \
        aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/handler/AttachmentResponses.java \
        aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/handler/AttachmentWrites.java \
        aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/handler/SubmodelReads.java \
        aas.server/aas.server.core/src/test/java/org/eclipse/slm/aas/server/core/handler/AasEndpointHandlerTest.java \
        aas.server/aas.server.core/src/test/java/org/eclipse/slm/aas/server/core/handler/AttachmentHandlerTest.java \
        aas.server/aas.server.core/src/test/java/org/eclipse/slm/aas/server/core/testing/MemoryProviders.java
git commit -m "feat(server): Serve File attachments through AttachmentProvider and Blob uploads through the writable provider"
```

### Task 6: Shell writes, thumbnails and submodel references

Decision 8. `ShellWrites` handles `POST /shells`, `PUT`/`DELETE /shells/{id}`, `PUT /aas`, asset information, thumbnails, `submodel-refs` and the superpath `DELETE` of a submodel. `ShellReads` serves thumbnails through `ThumbnailProvider` and exposes `shellId`, `references` and `shellNotFound` to the writes; `ShellResolver.providerFor` finds the provider of an id.

**Files:**
- Modify: `aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/handler/AasEndpointHandler.java`
- Modify: `aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/handler/ShellReads.java`
- Create: `aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/handler/ShellWrites.java`
- Modify: `aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/routing/ShellResolver.java`
- Create: `aas.server/aas.server.core/src/test/java/org/eclipse/slm/aas/server/core/handler/ShellWritesHandlerTest.java`
- Modify: `aas.server/aas.server.core/src/test/java/org/eclipse/slm/aas/server/core/testing/MemoryProviders.java`

- [ ] **Step 1: Write the failing tests**

Apply the patches with `git apply` (or make the same edits by hand) and create the new files exactly as shown.

`aas.server/aas.server.core/src/test/java/org/eclipse/slm/aas/server/core/handler/ShellWritesHandlerTest.java` (new, complete content):

```java
package org.eclipse.slm.aas.server.core.handler;

import org.eclipse.digitaltwin.aas4j.v3.model.AssetAdministrationShell;
import org.eclipse.digitaltwin.aas4j.v3.model.AssetInformation;
import org.eclipse.digitaltwin.aas4j.v3.model.Reference;
import org.eclipse.slm.aas.core.id.IdEncoder;
import org.eclipse.slm.aas.core.json.AasJson;
import org.eclipse.slm.aas.core.version.ApiVersion;
import org.eclipse.slm.aas.server.core.endpoint.AasEndpoint;
import org.eclipse.slm.aas.server.core.http.AasRequest;
import org.eclipse.slm.aas.server.core.http.AasResponse;
import org.eclipse.slm.aas.server.core.http.FormPart;
import org.eclipse.slm.aas.server.core.internal.error.ErrorResponses;
import org.eclipse.slm.aas.server.core.internal.model.References;
import org.eclipse.slm.aas.server.core.testing.MemoryProviders;
import org.eclipse.slm.aas.server.core.testing.TestProviders;
import org.eclipse.slm.aas.server.core.testing.TestShells;
import org.eclipse.slm.aas.server.core.testing.TestSubmodels;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class ShellWritesHandlerTest {

    private static final String ROBOT_ID = "urn:test:aas:1";
    private static final String ROBOT = "/shells/" + IdEncoder.encode(ROBOT_ID);
    private static final String NAMEPLATE_ID = "urn:test:sm:nameplate";

    private final MemoryProviders.Shells shells = new MemoryProviders.Shells("urn:test:aas:",
            TestShells.shell(ROBOT_ID, "Robot", NAMEPLATE_ID));
    private final MemoryProviders.Submodels submodels = new MemoryProviders.Submodels("urn:test:sm:",
            TestSubmodels.nameplate());
    private final TestProviders.Contributing contributing = new TestProviders.Contributing(
            Map.of(ROBOT_ID, List.of("urn:c:sm:1")), TestSubmodels.plain("urn:c:sm:1", "Contributed", null));
    private final TestProviders.FixedShells readOnlyShells = new TestProviders.FixedShells(
            TestShells.shellWithThumbnail("urn:ro:aas:1", "ReadOnly"));

    private AasEndpointHandler handler(ApiVersion version) {
        var endpoint = AasEndpoint.builder("/api").apiVersion(version).shells(shells, readOnlyShells)
                .submodels(submodels, contributing).aasService(ctx -> ROBOT_ID).build();
        return new AasEndpointHandler(endpoint, new ErrorResponses(Clock.systemUTC(), () -> "corr"));
    }

    private AasResponse send(String method, String path, String body) {
        return send(handler(ApiVersion.V3_2), method, path, body);
    }

    private static AasResponse send(AasEndpointHandler handler, String method, String path, String body) {
        var bytes = body == null ? new byte[0] : body.getBytes(StandardCharsets.UTF_8);
        return handler.handle(AasRequest.builder().method(method).baseUrl(URI.create("http://h"))
                .rawPath("/api" + path).body(() -> new ByteArrayInputStream(bytes)).build());
    }

    private static String json(Object model, Class<?> type) {
        try {
            return AasJson.mapper().writerFor(type).writeValueAsString(model);
        } catch (Exception e) {
            throw new AssertionError(e);
        }
    }

    @Test
    void postsPutsAndDeletesShells() {
        var created = send("POST", "/shells", json(TestShells.shell("urn:test:aas:2", "Second"),
                AssetAdministrationShell.class));
        assertThat(created.status()).isEqualTo(201);
        assertThat(created.header("Location")).contains("http://h/api/shells/" + IdEncoder.encode("urn:test:aas:2"));
        assertThat(send("POST", "/shells", json(TestShells.shell(ROBOT_ID, "Robot"), AssetAdministrationShell.class))
                .status()).isEqualTo(409);
        assertThat(send("POST", "/shells", json(TestShells.shell("urn:x:1", "X"), AssetAdministrationShell.class))
                .status()).isEqualTo(400);
        assertThat(send("POST", "/shells", json(TestShells.shell("urn:ro:aas:1", "R"), AssetAdministrationShell.class))
                .status()).isEqualTo(501);

        var renamed = TestShells.shell(ROBOT_ID, "Renamed", NAMEPLATE_ID);
        assertThat(send("PUT", ROBOT, json(renamed, AssetAdministrationShell.class)).status()).isEqualTo(204);
        assertThat(shells.store.get(ROBOT_ID).getIdShort()).isEqualTo("Renamed");
        assertThat(send("PUT", ROBOT, json(TestShells.shell("urn:test:aas:2", "X"), AssetAdministrationShell.class))
                .status()).isEqualTo(400);
        assertThat(send("PUT", "/aas", json(TestShells.shell(ROBOT_ID, "Service", NAMEPLATE_ID),
                AssetAdministrationShell.class)).status()).isEqualTo(204);
        assertThat(shells.store.get(ROBOT_ID).getIdShort()).isEqualTo("Service");
        var put3 = send("PUT", "/shells/" + IdEncoder.encode("urn:test:aas:3"),
                json(TestShells.shell("urn:test:aas:3", "Third"), AssetAdministrationShell.class));
        assertThat(put3.status()).isEqualTo(201);
        assertThat(send(handler(ApiVersion.V3_0), "PUT", "/shells/" + IdEncoder.encode("urn:test:aas:4"),
                json(TestShells.shell("urn:test:aas:4", "Fourth"), AssetAdministrationShell.class)).status())
                .isEqualTo(204);

        assertThat(send("DELETE", "/shells/" + IdEncoder.encode("urn:test:aas:2"), null).status()).isEqualTo(204);
        assertThat(send("DELETE", "/shells/" + IdEncoder.encode("urn:test:aas:2"), null).status()).isEqualTo(404);
        assertThat(send("DELETE", "/shells/" + IdEncoder.encode("urn:ro:aas:1"), null).status()).isEqualTo(501);
        assertThat(send("DELETE", "/aas", null).status()).isEqualTo(405);
    }

    @Test
    void putsAssetInformationAndThumbnails() {
        var info = TestShells.shell(ROBOT_ID, "Robot").getAssetInformation();
        info.setGlobalAssetId("urn:asset:changed");
        assertThat(send("PUT", ROBOT + "/asset-information", json(info, AssetInformation.class)).status())
                .isEqualTo(204);
        assertThat(shells.store.get(ROBOT_ID).getAssetInformation().getGlobalAssetId())
                .isEqualTo("urn:asset:changed");

        var handler = handler(ApiVersion.V3_2);
        assertThat(send(handler, "GET", "/aas/asset-information/thumbnail", null).status()).isEqualTo(404);
        var upload = handler.handle(AasRequest.builder().method("PUT").rawPath("/api/aas/asset-information/thumbnail")
                .formParts(List.of(FormPart.of("file", "robot.png", "image/png", new byte[] {1, 2, 3}))).build());
        assertThat(upload.status()).isEqualTo(204);
        var download = send(handler, "GET", ROBOT + "/asset-information/thumbnail", null);
        assertThat(download.status()).isEqualTo(200);
        assertThat(download.header(AasResponse.CONTENT_TYPE)).contains("image/png");
        assertThat(download.bodyBytes()).containsExactly(1, 2, 3);
        assertThat(send(handler, "DELETE", ROBOT + "/asset-information/thumbnail", null).status()).isEqualTo(200);
        assertThat(send(handler, "DELETE", ROBOT + "/asset-information/thumbnail", null).status()).isEqualTo(404);

        var readOnly = "/shells/" + IdEncoder.encode("urn:ro:aas:1") + "/asset-information/thumbnail";
        assertThat(send(handler, "GET", readOnly, null).status()).isEqualTo(501);
        assertThat(send(handler, "DELETE", readOnly, null).status()).isEqualTo(501);
    }

    @Test
    void addsAndDeletesOwnSubmodelReferencesOnly() {
        var reference = json(References.ofSubmodel("urn:test:sm:other"), Reference.class);
        var added = send("POST", ROBOT + "/submodel-refs", reference);
        assertThat(added.status()).isEqualTo(201);
        assertThat(added.header("Location")).contains("http://h/api" + ROBOT + "/submodels/"
                + IdEncoder.encode("urn:test:sm:other"));
        assertThat(send("POST", ROBOT + "/submodel-refs", reference).status()).isEqualTo(409);
        assertThat(send("POST", "/aas/submodel-refs", json(References.ofSubmodel("urn:c:sm:1"), Reference.class))
                .status()).isEqualTo(409);
        assertThat(send("POST", ROBOT + "/submodel-refs", json(References.ofShell("urn:x"), Reference.class))
                .status()).isEqualTo(400);

        var other = "/submodel-refs/" + IdEncoder.encode("urn:test:sm:other");
        assertThat(send("DELETE", ROBOT + other, null).status()).isEqualTo(204);
        assertThat(send("DELETE", ROBOT + other, null).status()).isEqualTo(404);
        assertThat(send("DELETE", "/aas/submodel-refs/" + IdEncoder.encode("urn:c:sm:1"), null).status())
                .isEqualTo(409);
    }

    @Test
    void deletingASubmodelBelowTheShellDeletesItsOwnReferenceToo() {
        assertThat(send("DELETE", ROBOT + "/submodels/" + IdEncoder.encode("urn:test:sm:missing"), null).status())
                .isEqualTo(404);
        assertThat(send("DELETE", "/aas/submodels/" + IdEncoder.encode("urn:c:sm:1"), null).status())
                .isEqualTo(501);
        assertThat(send("DELETE", ROBOT + "/submodels/" + IdEncoder.encode(NAMEPLATE_ID), null).status())
                .isEqualTo(204);
        assertThat(submodels.store).doesNotContainKey(NAMEPLATE_ID);
        assertThat(shells.store.get(ROBOT_ID).getSubmodels()).isEmpty();
    }
}
```

`aas.server/aas.server.core/src/test/java/org/eclipse/slm/aas/server/core/testing/MemoryProviders.java` (patch):

```diff
diff --git a/aas.server/aas.server.core/src/test/java/org/eclipse/slm/aas/server/core/testing/MemoryProviders.java b/aas.server/aas.server.core/src/test/java/org/eclipse/slm/aas/server/core/testing/MemoryProviders.java
index 46c9ccf..925f583 100644
--- a/aas.server/aas.server.core/src/test/java/org/eclipse/slm/aas/server/core/testing/MemoryProviders.java
+++ b/aas.server/aas.server.core/src/test/java/org/eclipse/slm/aas/server/core/testing/MemoryProviders.java
@@ -1,5 +1,6 @@
 package org.eclipse.slm.aas.server.core.testing;
 
+import org.eclipse.digitaltwin.aas4j.v3.model.AssetAdministrationShell;
 import org.eclipse.digitaltwin.aas4j.v3.model.File;
 import org.eclipse.digitaltwin.aas4j.v3.model.Submodel;
 import org.eclipse.slm.aas.core.attachment.Attachment;
@@ -9,6 +10,9 @@ import org.eclipse.slm.aas.server.core.provider.AttachmentProvider;
 import org.eclipse.slm.aas.server.core.provider.IdShortPath;
 import org.eclipse.slm.aas.server.core.provider.PutResult;
 import org.eclipse.slm.aas.server.core.provider.RequestContext;
+import org.eclipse.slm.aas.server.core.provider.ShellFilter;
+import org.eclipse.slm.aas.server.core.provider.ThumbnailProvider;
+import org.eclipse.slm.aas.server.core.provider.WritableShellProvider;
 import org.eclipse.slm.aas.server.core.provider.SubmodelFilter;
 import org.eclipse.slm.aas.server.core.provider.WritableSubmodelProvider;
 
@@ -91,4 +95,59 @@ public final class MemoryProviders {
             return files.remove(submodelId + "/" + path) != null;
         }
     }
+
+    /** A writable shell provider with thumbnails for the ids that start with {@code prefix}. */
+    public static class Shells implements WritableShellProvider, ThumbnailProvider {
+
+        private final String prefix;
+        public final Map<String, AssetAdministrationShell> store = new ConcurrentSkipListMap<>();
+        public final Map<String, Attachment> thumbnails = new ConcurrentSkipListMap<>();
+
+        public Shells(String prefix, AssetAdministrationShell... shells) {
+            this.prefix = prefix;
+            for (var shell : shells) {
+                store.put(shell.getId(), shell);
+            }
+        }
+
+        @Override
+        public boolean handles(String shellId) {
+            return shellId.startsWith(prefix);
+        }
+
+        @Override
+        public Optional<AssetAdministrationShell> getShell(String shellId, RequestContext ctx) {
+            return Optional.ofNullable(store.get(shellId));
+        }
+
+        @Override
+        public Page<AssetAdministrationShell> listShells(ShellFilter filter, PageRequest page, RequestContext ctx) {
+            return new Page<>(List.copyOf(store.values()), Optional.empty());
+        }
+
+        @Override
+        public PutResult putShell(String shellId, AssetAdministrationShell shell, RequestContext ctx) {
+            return store.put(shellId, shell) == null ? PutResult.CREATED : PutResult.REPLACED;
+        }
+
+        @Override
+        public boolean deleteShell(String shellId, RequestContext ctx) {
+            return store.remove(shellId) != null;
+        }
+
+        @Override
+        public Optional<Attachment> getThumbnail(String shellId, RequestContext ctx) {
+            return Optional.ofNullable(thumbnails.get(shellId));
+        }
+
+        @Override
+        public void putThumbnail(String shellId, Attachment thumbnail, RequestContext ctx) {
+            thumbnails.put(shellId, thumbnail);
+        }
+
+        @Override
+        public boolean deleteThumbnail(String shellId, RequestContext ctx) {
+            return thumbnails.remove(shellId) != null;
+        }
+    }
 }
```

- [ ] **Step 2: Run them and see them fail**

```bash
mvn -B verify -Dgpg.skip=true -pl aas.server/aas.server.core -am \
    -Dtest='org.eclipse.slm.aas.server.**' -Dsurefire.failIfNoSpecifiedTests=false \
    2>&1 | grep -E 'Tests run: [0-9]+, Failures: [0-9]+, Errors: [0-9]+, Skipped: [0-9]+$|BUILD'
```

Expected: a compilation error (`cannot find symbol` for the types and methods this task adds), `BUILD FAILURE`.

- [ ] **Step 3: Implement**

`aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/handler/AasEndpointHandler.java` (patch):

```diff
diff --git a/aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/handler/AasEndpointHandler.java b/aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/handler/AasEndpointHandler.java
index 6cd7435..ffb7276 100644
--- a/aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/handler/AasEndpointHandler.java
+++ b/aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/handler/AasEndpointHandler.java
@@ -14,6 +14,7 @@ import org.eclipse.slm.aas.server.core.internal.handler.QueryParameters;
 import org.eclipse.slm.aas.server.core.internal.handler.ServiceReads;
 import org.eclipse.slm.aas.server.core.internal.handler.ShellReads;
 import org.eclipse.slm.aas.server.core.internal.handler.AttachmentWrites;
+import org.eclipse.slm.aas.server.core.internal.handler.ShellWrites;
 import org.eclipse.slm.aas.server.core.internal.handler.SubmodelReads;
 import org.eclipse.slm.aas.server.core.internal.handler.SubmodelWrites;
 import org.eclipse.slm.aas.server.core.provider.RequestContext;
@@ -24,6 +25,7 @@ import org.eclipse.slm.aas.server.core.internal.routing.ModifierRules;
 import org.eclipse.slm.aas.server.core.internal.routing.Route;
 import org.eclipse.slm.aas.server.core.internal.routing.RouteParser;
 import org.eclipse.slm.aas.server.core.internal.routing.ShellLister;
+import org.eclipse.slm.aas.server.core.internal.routing.RouteKind;
 import org.eclipse.slm.aas.server.core.internal.routing.ShellResolver;
 import org.eclipse.slm.aas.server.core.internal.routing.SubmodelLister;
 import org.eclipse.slm.aas.server.core.internal.routing.SubmodelReferences;
@@ -46,6 +48,7 @@ public final class AasEndpointHandler {
     private final SubmodelReads submodelReads;
     private final SubmodelWrites submodelWrites;
     private final AttachmentWrites attachmentWrites;
+    private final ShellWrites shellWrites;
     private final ShellReads shellReads;
     private final ConceptDescriptionReads conceptDescriptionReads;
     private final ServiceReads serviceReads;
@@ -70,8 +73,10 @@ public final class AasEndpointHandler {
         this.submodelReads = new SubmodelReads(endpoint.apiVersion(), resolver, lister);
         this.submodelWrites = new SubmodelWrites(endpoint, resolver);
         this.attachmentWrites = new AttachmentWrites(resolver, submodelWrites);
-        this.shellReads = new ShellReads(endpoint, new ShellResolver(endpoint.shellProviders()), shellLister,
+        var shellResolver = new ShellResolver(endpoint.shellProviders());
+        this.shellReads = new ShellReads(endpoint, shellResolver, shellLister,
                 new SubmodelReferences(endpoint.submodelProviders(), policy));
+        this.shellWrites = new ShellWrites(endpoint, shellResolver, shellReads, submodelWrites);
         this.conceptDescriptionReads = new ConceptDescriptionReads(endpoint.apiVersion(),
                 new ConceptDescriptionResolver(endpoint.conceptDescriptionProviders()), conceptDescriptionLister);
         this.serviceReads = new ServiceReads(endpoint, shellReads, shellLister, resolver, lister,
@@ -184,7 +189,13 @@ public final class AasEndpointHandler {
     private AasResponse write(Route route, String method, java.util.Map<String, java.util.List<String>> query,
                               AasRequest request, RequestContext ctx) {
         ModifierRules.parse(route, query, method);
+        if (route.kind() == RouteKind.SUBMODEL && method.equals("DELETE")
+                && route.scope() != Route.Scope.REPOSITORY) {
+            return shellWrites.write(route, method, request, ctx);
+        }
         return switch (route.kind()) {
+            case SHELLS, SHELL, ASSET_INFORMATION, THUMBNAIL, SUBMODEL_REFS, SUBMODEL_REF ->
+                    shellWrites.write(route, method, request, ctx);
             case SUBMODELS, SUBMODEL, ELEMENTS, ELEMENT -> {
                 if (route.scope() != Route.Scope.REPOSITORY) {
                     shellReads.requireReference(route, ctx);
```

`aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/handler/ShellReads.java` (patch):

```diff
diff --git a/aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/handler/ShellReads.java b/aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/handler/ShellReads.java
index a8403e3..1cdacda 100644
--- a/aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/handler/ShellReads.java
+++ b/aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/handler/ShellReads.java
@@ -19,6 +19,7 @@ import org.eclipse.slm.aas.server.core.internal.routing.ShellLister;
 import org.eclipse.slm.aas.server.core.internal.routing.ShellResolver;
 import org.eclipse.slm.aas.server.core.internal.routing.SubmodelReferences;
 import org.eclipse.slm.aas.server.core.provider.RequestContext;
+import org.eclipse.slm.aas.server.core.provider.ThumbnailProvider;
 
 import java.util.List;
 import java.util.Map;
@@ -63,7 +64,7 @@ public final class ShellReads {
                     ? AasResponse.json(200, json.write(References.ofShell(shell.getId()), Reference.class))
                     : AasResponse.json(200, json.write(view(shell, ctx), AssetAdministrationShell.class));
             case ASSET_INFORMATION -> AasResponse.json(200, json.write(assetInformation(shell), AssetInformation.class));
-            case THUMBNAIL -> thumbnail(shell);
+            case THUMBNAIL -> thumbnail(shell, ctx);
             case SUBMODEL_REFS -> submodelReferences(shell, query, ctx);
             default -> throw new IllegalStateException("Not a shell read route: " + route);
         };
@@ -104,7 +105,8 @@ public final class ShellReads {
         return resolver.shell(shellId, ctx).orElseThrow(() -> shellNotFound(shellId));
     }
 
-    private String shellId(Route route, RequestContext ctx) {
+    /** The shell id of a shell route: the path's, or for {@code /aas/…} the configured one (404 if none). */
+    public String shellId(Route route, RequestContext ctx) {
         if (route.scope() == Route.Scope.AAS) {
             return endpoint.aasServiceShellId(ctx).orElseThrow(() ->
                     new NotFoundException("This endpoint serves no Asset Administration Shell for this request"));
@@ -130,16 +132,27 @@ public final class ShellReads {
     }
 
     /**
-     * {@code GET …/asset-information/thumbnail}: 404 if the shell has no default thumbnail; otherwise 501, because
-     * serving its content needs the thumbnail provider of phase 4 (the {@code path} may point anywhere).
+     * {@code GET …/asset-information/thumbnail}: the content from the {@link ThumbnailProvider} of the shell (404 if
+     * it has none). Without the capability 404 if the shell has no default thumbnail, otherwise 501: its
+     * {@code path} may point anywhere.
      */
-    private static AasResponse thumbnail(AssetAdministrationShell shell) {
+    private AasResponse thumbnail(AssetAdministrationShell shell, RequestContext ctx) {
         var info = shell.getAssetInformation();
-        if (info == null || info.getDefaultThumbnail() == null) {
-            throw new NotFoundException("Asset Administration Shell '" + shell.getId() + "' has no thumbnail");
+        var path = info == null || info.getDefaultThumbnail() == null ? null : info.getDefaultThumbnail().getPath();
+        if (resolver.providerFor(shell.getId()).orElse(null) instanceof ThumbnailProvider thumbnails) {
+            var thumbnail = thumbnails.getThumbnail(shell.getId(), ctx).orElseThrow(() -> noThumbnail(shell));
+            var fallback = path == null || path.isBlank() ? "thumbnail" : path.substring(path.lastIndexOf('/') + 1);
+            return AttachmentResponses.of(thumbnail, fallback);
         }
-        throw new NotImplementedException("Downloading the thumbnail of Asset Administration Shell '" + shell.getId()
-                + "' needs a thumbnail provider, which this server does not offer yet");
+        if (path == null) {
+            throw noThumbnail(shell);
+        }
+        throw new NotImplementedException("The provider of Asset Administration Shell '" + shell.getId()
+                + "' does not implement ThumbnailProvider: its thumbnail is not served");
+    }
+
+    private static NotFoundException noThumbnail(AssetAdministrationShell shell) {
+        return new NotFoundException("Asset Administration Shell '" + shell.getId() + "' has no thumbnail");
     }
 
     /** The merged references, paged in their order with an offset cursor ({@link OffsetCursor#encodeReferences}). */
@@ -156,7 +169,12 @@ public final class ShellReads {
         return AasResponse.json(200, json.writePage(all.subList(start, end), next, Reference.class));
     }
 
-    private static NotFoundException shellNotFound(String id) {
+    /** The merged submodel references of the shell (see {@link SubmodelReferences#of}). */
+    public List<Reference> references(AssetAdministrationShell shell, RequestContext ctx) {
+        return references.of(shell, ctx);
+    }
+
+    static NotFoundException shellNotFound(String id) {
         return new NotFoundException("Asset Administration Shell '" + id + "' not found");
     }
 }
```

`aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/handler/ShellWrites.java` (new, complete content):

```java
package org.eclipse.slm.aas.server.core.internal.handler;

import org.eclipse.digitaltwin.aas4j.v3.model.AssetAdministrationShell;
import org.eclipse.digitaltwin.aas4j.v3.model.AssetInformation;
import org.eclipse.digitaltwin.aas4j.v3.model.Reference;
import org.eclipse.slm.aas.core.version.ApiVersion;
import org.eclipse.slm.aas.server.core.endpoint.AasEndpoint;
import org.eclipse.slm.aas.server.core.error.BadRequestException;
import org.eclipse.slm.aas.server.core.error.ConflictException;
import org.eclipse.slm.aas.server.core.error.NotFoundException;
import org.eclipse.slm.aas.server.core.error.NotImplementedException;
import org.eclipse.slm.aas.server.core.http.AasRequest;
import org.eclipse.slm.aas.server.core.http.AasResponse;
import org.eclipse.slm.aas.server.core.internal.json.AasServerJson;
import org.eclipse.slm.aas.server.core.internal.model.References;
import org.eclipse.slm.aas.server.core.internal.routing.Route;
import org.eclipse.slm.aas.server.core.internal.routing.ShellResolver;
import org.eclipse.slm.aas.server.core.provider.IdShortPath;
import org.eclipse.slm.aas.server.core.provider.PutResult;
import org.eclipse.slm.aas.server.core.provider.RequestContext;
import org.eclipse.slm.aas.server.core.provider.ThumbnailProvider;
import org.eclipse.slm.aas.server.core.provider.WritableShellProvider;

/**
 * The writes of the AAS Repository and AAS Service full profiles: {@code POST /shells}; {@code PUT},
 * {@code DELETE /shells/{aasId}} and {@code PUT /aas}; {@code PUT …/asset-information}; {@code PUT},
 * {@code DELETE …/asset-information/thumbnail}; {@code POST …/submodel-refs}; {@code DELETE …/submodel-refs/{id}};
 * and {@code DELETE} of a submodel below a shell ({@code /shells/{aasId}/submodels/{smId}},
 * {@code /aas/submodels/{smId}}), which deletes the submodel and the shell's own reference to it.
 *
 * <p>The SDK writes only the references the shell provider stores itself: a reference contributed by a submodel
 * provider ({@code submodelIdsOf}) cannot be deleted through the shell (409).
 *
 * <p><b>Internal:</b> used by the server core; not part of the public API and may change without notice.
 */
public final class ShellWrites {

    private final AasEndpoint endpoint;
    private final ShellResolver resolver;
    private final ShellReads shellReads;
    private final SubmodelWrites submodelWrites;
    private final AasServerJson json = AasServerJson.shared();

    public ShellWrites(AasEndpoint endpoint, ShellResolver resolver, ShellReads shellReads,
                       SubmodelWrites submodelWrites) {
        this.endpoint = endpoint;
        this.resolver = resolver;
        this.shellReads = shellReads;
        this.submodelWrites = submodelWrites;
    }

    public AasResponse write(Route route, String method, AasRequest request, RequestContext ctx) {
        return switch (route.kind()) {
            case SHELLS -> createShell(request, ctx);
            case SHELL -> method.equals("PUT") ? putShell(route, request, ctx) : deleteShell(route, ctx);
            case ASSET_INFORMATION -> putAssetInformation(route, request, ctx);
            case THUMBNAIL -> method.equals("PUT") ? putThumbnail(route, request, ctx) : deleteThumbnail(route, ctx);
            case SUBMODEL_REFS -> addReference(route, request, ctx);
            case SUBMODEL_REF -> deleteReference(route, ctx);
            case SUBMODEL -> deleteSubmodel(route, ctx);
            default -> throw new IllegalStateException("Not a shell write: " + route.describe(method));
        };
    }

    private AasResponse createShell(AasRequest request, RequestContext ctx) {
        var shell = RequestBodies.json(request, AssetAdministrationShell.class, "AssetAdministrationShell");
        var id = SubmodelWrites.requireId(shell.getId());
        var provider = resolver.providerFor(id).orElseThrow(() -> new BadRequestException(
                "No shell provider of this endpoint handles the id '" + id + "'"));
        var writable = writable(provider, id);
        requireStrictIdShort(shell);
        if (writable.getShell(id, ctx).isPresent()) {
            throw new ConflictException("Asset Administration Shell '" + id + "' already exists");
        }
        var created = writable.createShell(shell, ctx);
        return AasResponse.builder(201).header(AasResponse.CONTENT_TYPE, AasResponse.APPLICATION_JSON)
                .header("Location", endpoint.shellUrl(ctx, id))
                .body(json.write(created == null ? shell : created, AssetAdministrationShell.class)).build();
    }

    private AasResponse putShell(Route route, AasRequest request, RequestContext ctx) {
        var id = shellReads.shellId(route, ctx);
        var writable = writable(id);
        var shell = RequestBodies.json(request, AssetAdministrationShell.class, "AssetAdministrationShell");
        SubmodelWrites.requireSameId(id, shell.getId());
        requireStrictIdShort(shell);
        var result = writable.putShell(id, shell, ctx);
        if (result == PutResult.CREATED && endpoint.apiVersion().isAtLeast(ApiVersion.V3_1)) {
            return AasResponse.builder(201).header(AasResponse.CONTENT_TYPE, AasResponse.APPLICATION_JSON)
                    .header("Location", Locations.requestUrl(ctx, request.rawPath()))
                    .body(json.write(shell, AssetAdministrationShell.class)).build();
        }
        return AasResponse.builder(204).build();
    }

    private AasResponse deleteShell(Route route, RequestContext ctx) {
        var id = route.shellId();
        if (!writable(id).deleteShell(id, ctx)) {
            throw ShellReads.shellNotFound(id);
        }
        return AasResponse.builder(204).build();
    }

    private AasResponse putAssetInformation(Route route, AasRequest request, RequestContext ctx) {
        var id = shellReads.shellId(route, ctx);
        var writable = writable(id);
        shellReads.shell(id, ctx);
        var assetInformation = RequestBodies.json(request, AssetInformation.class, "AssetInformation");
        writable.putAssetInformation(id, assetInformation, ctx);
        return AasResponse.builder(204).build();
    }

    private AasResponse putThumbnail(Route route, AasRequest request, RequestContext ctx) {
        var id = shellReads.shellId(route, ctx);
        var thumbnails = thumbnails(id);
        shellReads.shell(id, ctx);
        thumbnails.putThumbnail(id, RequestBodies.file(request), ctx);
        return AasResponse.builder(204).build();
    }

    private AasResponse deleteThumbnail(Route route, RequestContext ctx) {
        var id = shellReads.shellId(route, ctx);
        var thumbnails = thumbnails(id);
        shellReads.shell(id, ctx);
        if (!thumbnails.deleteThumbnail(id, ctx)) {
            throw new NotFoundException("Asset Administration Shell '" + id + "' has no thumbnail");
        }
        return AttachmentResponses.deleted();
    }

    private AasResponse addReference(Route route, AasRequest request, RequestContext ctx) {
        var id = shellReads.shellId(route, ctx);
        var writable = writable(id);
        var shell = shellReads.shell(id, ctx);
        var reference = RequestBodies.json(request, Reference.class, "Reference");
        var submodelId = References.submodelIdOf(reference).orElseThrow(() -> new BadRequestException(
                "The reference must be a ModelReference whose first key is a Submodel"));
        if (shellReads.references(shell, ctx).stream()
                .anyMatch(r -> References.submodelIdOf(r).filter(submodelId::equals).isPresent())) {
            throw new ConflictException("Asset Administration Shell '" + id + "' already references submodel '"
                    + submodelId + "'");
        }
        writable.addSubmodelReference(id, reference, ctx);
        var location = route.scope() == Route.Scope.AAS ? endpoint.aasServiceSubmodelUrl(ctx, submodelId)
                : endpoint.superpathSubmodelUrl(ctx, id, submodelId);
        return AasResponse.builder(201).header(AasResponse.CONTENT_TYPE, AasResponse.APPLICATION_JSON)
                .header("Location", location).body(json.write(reference, Reference.class)).build();
    }

    private AasResponse deleteReference(Route route, RequestContext ctx) {
        var id = shellReads.shellId(route, ctx);
        var writable = writable(id);
        var shell = shellReads.shell(id, ctx);
        var submodelId = route.submodelId();
        if (!writable.deleteSubmodelReference(id, submodelId, ctx)) {
            throw notOwnReference(shell, submodelId, ctx);
        }
        return AasResponse.builder(204).build();
    }

    /**
     * {@code DELETE /shells/{aasId}/submodels/{smId}} and {@code /aas/submodels/{smId}}: the shell must reference the
     * submodel (404); its own reference is removed after the submodel is deleted, so both providers must be
     * writable (501). A reference contributed by a submodel provider disappears with the submodel.
     */
    private AasResponse deleteSubmodel(Route route, RequestContext ctx) {
        shellReads.requireReference(route, ctx);
        var id = shellReads.shellId(route, ctx);
        var submodelId = route.submodelId();
        var shell = shellReads.shell(id, ctx);
        var ownReference = shell.getSubmodels() != null && shell.getSubmodels().stream()
                .anyMatch(r -> References.submodelIdOf(r).filter(submodelId::equals).isPresent());
        var shellProvider = ownReference ? writable(id) : null;
        var submodelProvider = submodelWrites.writable(submodelId);
        if (!submodelProvider.deleteSubmodel(submodelId, ctx)) {
            throw SubmodelWrites.submodelNotFound(submodelId);
        }
        if (shellProvider != null) {
            shellProvider.deleteSubmodelReference(id, submodelId, ctx);
        }
        return AasResponse.builder(204).build();
    }

    private RuntimeException notOwnReference(AssetAdministrationShell shell, String submodelId, RequestContext ctx) {
        if (shellReads.references(shell, ctx).stream()
                .anyMatch(r -> References.submodelIdOf(r).filter(submodelId::equals).isPresent())) {
            return new ConflictException("The reference of Asset Administration Shell '" + shell.getId()
                    + "' to submodel '" + submodelId + "' comes from a submodel provider and cannot be deleted"
                    + " through the shell");
        }
        return new NotFoundException("Asset Administration Shell '" + shell.getId()
                + "' does not reference submodel '" + submodelId + "'");
    }

    private WritableShellProvider writable(String shellId) {
        var provider = resolver.providerFor(shellId).orElseThrow(() -> ShellReads.shellNotFound(shellId));
        return writable(provider, shellId);
    }

    private static WritableShellProvider writable(Object provider, String shellId) {
        if (!(provider instanceof WritableShellProvider writable)) {
            throw new NotImplementedException("Asset Administration Shell '" + shellId + "' is read-only: its"
                    + " provider does not implement WritableShellProvider");
        }
        return writable;
    }

    private ThumbnailProvider thumbnails(String shellId) {
        var provider = resolver.providerFor(shellId).orElseThrow(() -> ShellReads.shellNotFound(shellId));
        if (!(provider instanceof ThumbnailProvider thumbnails)) {
            throw new NotImplementedException("The provider of Asset Administration Shell '" + shellId
                    + "' does not implement ThumbnailProvider");
        }
        return thumbnails;
    }

    private static void requireStrictIdShort(AssetAdministrationShell shell) {
        if (shell.getIdShort() != null && !IdShortPath.isStrictIdShort(shell.getIdShort())) {
            throw new BadRequestException("Invalid idShort '" + shell.getIdShort()
                    + "': expected [A-Za-z][A-Za-z0-9_-]*");
        }
    }
}
```

`aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/routing/ShellResolver.java` (patch):

```diff
diff --git a/aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/routing/ShellResolver.java b/aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/routing/ShellResolver.java
index 40040b7..f9d3fb4 100644
--- a/aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/routing/ShellResolver.java
+++ b/aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/routing/ShellResolver.java
@@ -21,8 +21,13 @@ public final class ShellResolver {
         this.providers = List.copyOf(providers);
     }
 
+    /** The provider of a shell id: the first that handles it. */
+    public Optional<ShellProvider> providerFor(String shellId) {
+        return providers.stream().filter(p -> p.handles(shellId)).findFirst();
+    }
+
     /** The shell as its provider returns it, or empty if no provider handles the id or it does not have it. */
     public Optional<AssetAdministrationShell> shell(String shellId, RequestContext ctx) {
-        return providers.stream().filter(p -> p.handles(shellId)).findFirst().flatMap(p -> p.getShell(shellId, ctx));
+        return providerFor(shellId).flatMap(p -> p.getShell(shellId, ctx));
     }
 }
```

- [ ] **Step 4: Run the tests**

```bash
mvn -B verify -Dgpg.skip=true -pl aas.server/aas.server.core -am \
    -Dtest='org.eclipse.slm.aas.server.**' -Dsurefire.failIfNoSpecifiedTests=false \
    2>&1 | grep -E 'Tests run: [0-9]+, Failures: [0-9]+, Errors: [0-9]+, Skipped: [0-9]+$|BUILD'
```

Expected: the last `Tests run` line is `Tests run: 219, Failures: 0, Errors: 0, Skipped: 0`, then `BUILD SUCCESS`.

- [ ] **Step 5: Commit**

```bash
git add aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/handler/AasEndpointHandler.java \
        aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/handler/ShellReads.java \
        aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/handler/ShellWrites.java \
        aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/routing/ShellResolver.java \
        aas.server/aas.server.core/src/test/java/org/eclipse/slm/aas/server/core/handler/ShellWritesHandlerTest.java \
        aas.server/aas.server.core/src/test/java/org/eclipse/slm/aas/server/core/testing/MemoryProviders.java
git commit -m "feat(server): Serve shell, asset information, thumbnail and submodel reference writes"
```

### Task 7: Concept description writes

`ConceptDescriptionWrites` handles `POST /concept-descriptions` and `PUT`/`DELETE /concept-descriptions/{id}` with the same status rules as the shells.

**Files:**
- Modify: `aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/handler/AasEndpointHandler.java`
- Create: `aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/handler/ConceptDescriptionWrites.java`
- Modify: `aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/routing/ConceptDescriptionResolver.java`
- Create: `aas.server/aas.server.core/src/test/java/org/eclipse/slm/aas/server/core/handler/ConceptDescriptionWritesHandlerTest.java`
- Modify: `aas.server/aas.server.core/src/test/java/org/eclipse/slm/aas/server/core/testing/MemoryProviders.java`

- [ ] **Step 1: Write the failing tests**

Apply the patches with `git apply` (or make the same edits by hand) and create the new files exactly as shown.

`aas.server/aas.server.core/src/test/java/org/eclipse/slm/aas/server/core/handler/ConceptDescriptionWritesHandlerTest.java` (new, complete content):

```java
package org.eclipse.slm.aas.server.core.handler;

import org.eclipse.digitaltwin.aas4j.v3.model.ConceptDescription;
import org.eclipse.slm.aas.core.id.IdEncoder;
import org.eclipse.slm.aas.core.json.AasJson;
import org.eclipse.slm.aas.server.core.endpoint.AasEndpoint;
import org.eclipse.slm.aas.server.core.http.AasRequest;
import org.eclipse.slm.aas.server.core.http.AasResponse;
import org.eclipse.slm.aas.server.core.internal.error.ErrorResponses;
import org.eclipse.slm.aas.server.core.testing.MemoryProviders;
import org.eclipse.slm.aas.server.core.testing.TestProviders;
import org.eclipse.slm.aas.server.core.testing.TestShells;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Clock;

import static org.assertj.core.api.Assertions.assertThat;

class ConceptDescriptionWritesHandlerTest {

    private final MemoryProviders.ConceptDescriptions writable = new MemoryProviders.ConceptDescriptions("urn:test:",
            TestShells.conceptDescription("urn:test:cd:1", "Temperature", null));
    private final AasEndpointHandler handler = new AasEndpointHandler(AasEndpoint.builder("/api")
            .conceptDescriptions(writable, new TestProviders.FixedConceptDescriptions(
                    TestShells.conceptDescription("urn:ro:cd:1", "ReadOnly", null))).build(),
            new ErrorResponses(Clock.systemUTC(), () -> "corr"));

    private AasResponse send(String method, String path, ConceptDescription body) {
        byte[] bytes;
        try {
            bytes = body == null ? new byte[0] : AasJson.mapper().writerFor(ConceptDescription.class)
                    .writeValueAsBytes(body);
        } catch (Exception e) {
            throw new AssertionError(e);
        }
        return handler.handle(AasRequest.builder().method(method).baseUrl(URI.create("http://h"))
                .rawPath("/api/concept-descriptions" + path).body(() -> new ByteArrayInputStream(bytes)).build());
    }

    private static String id(String id) {
        return "/" + IdEncoder.encode(id);
    }

    @Test
    void postsPutsAndDeletesConceptDescriptions() {
        var created = send("POST", "", TestShells.conceptDescription("urn:test:cd:2", "Pressure", null));
        assertThat(created.status()).isEqualTo(201);
        assertThat(created.header("Location")).contains("http://h/api/concept-descriptions" + id("urn:test:cd:2"));
        assertThat(new String(created.bodyBytes(), StandardCharsets.UTF_8)).contains("\"idShort\":\"Pressure\"");
        assertThat(send("POST", "", TestShells.conceptDescription("urn:test:cd:1", "T", null)).status())
                .isEqualTo(409);
        assertThat(send("POST", "", TestShells.conceptDescription("urn:x:cd", "X", null)).status()).isEqualTo(400);
        assertThat(send("POST", "", TestShells.conceptDescription("urn:test:cd:3", "3x", null)).status())
                .isEqualTo(400);

        assertThat(send("PUT", id("urn:test:cd:1"), TestShells.conceptDescription("urn:test:cd:1", "Renamed", null))
                .status()).isEqualTo(204);
        assertThat(writable.store.get("urn:test:cd:1").getIdShort()).isEqualTo("Renamed");
        assertThat(send("PUT", id("urn:test:cd:1"), TestShells.conceptDescription("urn:test:cd:2", "X", null))
                .status()).isEqualTo(400);
        assertThat(send("PUT", id("urn:test:cd:4"), TestShells.conceptDescription("urn:test:cd:4", "New", null))
                .status()).isEqualTo(201);
        assertThat(send("PUT", id("urn:ro:cd:1"), TestShells.conceptDescription("urn:ro:cd:1", "R", null))
                .status()).isEqualTo(501);

        assertThat(send("DELETE", id("urn:test:cd:2"), null).status()).isEqualTo(204);
        assertThat(send("DELETE", id("urn:test:cd:2"), null).status()).isEqualTo(404);
        assertThat(send("DELETE", id("urn:ro:cd:1"), null).status()).isEqualTo(501);
        assertThat(send("DELETE", id("urn:nobody"), null).status()).isEqualTo(404);
    }
}
```

`aas.server/aas.server.core/src/test/java/org/eclipse/slm/aas/server/core/testing/MemoryProviders.java` (patch):

```diff
diff --git a/aas.server/aas.server.core/src/test/java/org/eclipse/slm/aas/server/core/testing/MemoryProviders.java b/aas.server/aas.server.core/src/test/java/org/eclipse/slm/aas/server/core/testing/MemoryProviders.java
index 925f583..ea4f77e 100644
--- a/aas.server/aas.server.core/src/test/java/org/eclipse/slm/aas/server/core/testing/MemoryProviders.java
+++ b/aas.server/aas.server.core/src/test/java/org/eclipse/slm/aas/server/core/testing/MemoryProviders.java
@@ -1,17 +1,20 @@
 package org.eclipse.slm.aas.server.core.testing;
 
 import org.eclipse.digitaltwin.aas4j.v3.model.AssetAdministrationShell;
+import org.eclipse.digitaltwin.aas4j.v3.model.ConceptDescription;
 import org.eclipse.digitaltwin.aas4j.v3.model.File;
 import org.eclipse.digitaltwin.aas4j.v3.model.Submodel;
 import org.eclipse.slm.aas.core.attachment.Attachment;
 import org.eclipse.slm.aas.core.paging.Page;
 import org.eclipse.slm.aas.core.paging.PageRequest;
 import org.eclipse.slm.aas.server.core.provider.AttachmentProvider;
+import org.eclipse.slm.aas.server.core.provider.ConceptDescriptionFilter;
 import org.eclipse.slm.aas.server.core.provider.IdShortPath;
 import org.eclipse.slm.aas.server.core.provider.PutResult;
 import org.eclipse.slm.aas.server.core.provider.RequestContext;
 import org.eclipse.slm.aas.server.core.provider.ShellFilter;
 import org.eclipse.slm.aas.server.core.provider.ThumbnailProvider;
+import org.eclipse.slm.aas.server.core.provider.WritableConceptDescriptionProvider;
 import org.eclipse.slm.aas.server.core.provider.WritableShellProvider;
 import org.eclipse.slm.aas.server.core.provider.SubmodelFilter;
 import org.eclipse.slm.aas.server.core.provider.WritableSubmodelProvider;
@@ -150,4 +153,46 @@ public final class MemoryProviders {
             return thumbnails.remove(shellId) != null;
         }
     }
+
+    /** A writable concept description provider for the ids that start with {@code prefix}. */
+    public static class ConceptDescriptions implements WritableConceptDescriptionProvider {
+
+        private final String prefix;
+        public final Map<String, ConceptDescription> store = new ConcurrentSkipListMap<>();
+
+        public ConceptDescriptions(String prefix, ConceptDescription... conceptDescriptions) {
+            this.prefix = prefix;
+            for (var conceptDescription : conceptDescriptions) {
+                store.put(conceptDescription.getId(), conceptDescription);
+            }
+        }
+
+        @Override
+        public boolean handles(String conceptDescriptionId) {
+            return conceptDescriptionId.startsWith(prefix);
+        }
+
+        @Override
+        public Optional<ConceptDescription> getConceptDescription(String conceptDescriptionId, RequestContext ctx) {
+            return Optional.ofNullable(store.get(conceptDescriptionId));
+        }
+
+        @Override
+        public Page<ConceptDescription> listConceptDescriptions(ConceptDescriptionFilter filter, PageRequest page,
+                                                                RequestContext ctx) {
+            return new Page<>(List.copyOf(store.values()), Optional.empty());
+        }
+
+        @Override
+        public PutResult putConceptDescription(String conceptDescriptionId, ConceptDescription conceptDescription,
+                                               RequestContext ctx) {
+            return store.put(conceptDescriptionId, conceptDescription) == null ? PutResult.CREATED
+                    : PutResult.REPLACED;
+        }
+
+        @Override
+        public boolean deleteConceptDescription(String conceptDescriptionId, RequestContext ctx) {
+            return store.remove(conceptDescriptionId) != null;
+        }
+    }
 }
```

- [ ] **Step 2: Run them and see them fail**

```bash
mvn -B verify -Dgpg.skip=true -pl aas.server/aas.server.core -am \
    -Dtest='org.eclipse.slm.aas.server.**' -Dsurefire.failIfNoSpecifiedTests=false \
    2>&1 | grep -E 'Tests run: [0-9]+, Failures: [0-9]+, Errors: [0-9]+, Skipped: [0-9]+$|BUILD'
```

Expected: a compilation error (`cannot find symbol` for the types and methods this task adds), `BUILD FAILURE`.

- [ ] **Step 3: Implement**

`aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/handler/AasEndpointHandler.java` (patch):

```diff
diff --git a/aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/handler/AasEndpointHandler.java b/aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/handler/AasEndpointHandler.java
index ffb7276..bcd5867 100644
--- a/aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/handler/AasEndpointHandler.java
+++ b/aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/handler/AasEndpointHandler.java
@@ -14,6 +14,7 @@ import org.eclipse.slm.aas.server.core.internal.handler.QueryParameters;
 import org.eclipse.slm.aas.server.core.internal.handler.ServiceReads;
 import org.eclipse.slm.aas.server.core.internal.handler.ShellReads;
 import org.eclipse.slm.aas.server.core.internal.handler.AttachmentWrites;
+import org.eclipse.slm.aas.server.core.internal.handler.ConceptDescriptionWrites;
 import org.eclipse.slm.aas.server.core.internal.handler.ShellWrites;
 import org.eclipse.slm.aas.server.core.internal.handler.SubmodelReads;
 import org.eclipse.slm.aas.server.core.internal.handler.SubmodelWrites;
@@ -51,6 +52,7 @@ public final class AasEndpointHandler {
     private final ShellWrites shellWrites;
     private final ShellReads shellReads;
     private final ConceptDescriptionReads conceptDescriptionReads;
+    private final ConceptDescriptionWrites conceptDescriptionWrites;
     private final ServiceReads serviceReads;
     private final ErrorResponses errors;
 
@@ -77,8 +79,10 @@ public final class AasEndpointHandler {
         this.shellReads = new ShellReads(endpoint, shellResolver, shellLister,
                 new SubmodelReferences(endpoint.submodelProviders(), policy));
         this.shellWrites = new ShellWrites(endpoint, shellResolver, shellReads, submodelWrites);
-        this.conceptDescriptionReads = new ConceptDescriptionReads(endpoint.apiVersion(),
-                new ConceptDescriptionResolver(endpoint.conceptDescriptionProviders()), conceptDescriptionLister);
+        var conceptDescriptionResolver = new ConceptDescriptionResolver(endpoint.conceptDescriptionProviders());
+        this.conceptDescriptionReads = new ConceptDescriptionReads(endpoint.apiVersion(), conceptDescriptionResolver,
+                conceptDescriptionLister);
+        this.conceptDescriptionWrites = new ConceptDescriptionWrites(endpoint, conceptDescriptionResolver);
         this.serviceReads = new ServiceReads(endpoint, shellReads, shellLister, resolver, lister,
                 conceptDescriptionLister);
     }
@@ -196,6 +200,8 @@ public final class AasEndpointHandler {
         return switch (route.kind()) {
             case SHELLS, SHELL, ASSET_INFORMATION, THUMBNAIL, SUBMODEL_REFS, SUBMODEL_REF ->
                     shellWrites.write(route, method, request, ctx);
+            case CONCEPT_DESCRIPTIONS, CONCEPT_DESCRIPTION -> conceptDescriptionWrites.write(route, method, request,
+                    ctx);
             case SUBMODELS, SUBMODEL, ELEMENTS, ELEMENT -> {
                 if (route.scope() != Route.Scope.REPOSITORY) {
                     shellReads.requireReference(route, ctx);
```

`aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/handler/ConceptDescriptionWrites.java` (new, complete content):

```java
package org.eclipse.slm.aas.server.core.internal.handler;

import org.eclipse.digitaltwin.aas4j.v3.model.ConceptDescription;
import org.eclipse.slm.aas.core.version.ApiVersion;
import org.eclipse.slm.aas.server.core.endpoint.AasEndpoint;
import org.eclipse.slm.aas.server.core.error.BadRequestException;
import org.eclipse.slm.aas.server.core.error.ConflictException;
import org.eclipse.slm.aas.server.core.error.NotFoundException;
import org.eclipse.slm.aas.server.core.error.NotImplementedException;
import org.eclipse.slm.aas.server.core.http.AasRequest;
import org.eclipse.slm.aas.server.core.http.AasResponse;
import org.eclipse.slm.aas.server.core.internal.json.AasServerJson;
import org.eclipse.slm.aas.server.core.internal.routing.ConceptDescriptionResolver;
import org.eclipse.slm.aas.server.core.internal.routing.Route;
import org.eclipse.slm.aas.server.core.internal.routing.RouteKind;
import org.eclipse.slm.aas.server.core.provider.ConceptDescriptionProvider;
import org.eclipse.slm.aas.server.core.provider.IdShortPath;
import org.eclipse.slm.aas.server.core.provider.PutResult;
import org.eclipse.slm.aas.server.core.provider.RequestContext;
import org.eclipse.slm.aas.server.core.provider.WritableConceptDescriptionProvider;

/**
 * The writes of the Concept Description Repository full profile through
 * {@link WritableConceptDescriptionProvider}: {@code POST /concept-descriptions} (201, 409 for an existing id, 400
 * for an id no provider handles), {@code PUT /concept-descriptions/{id}} (204, or 201 if created on V3.1+; 400 if
 * the ids differ) and {@code DELETE} (204). A read-only provider answers 501.
 *
 * <p><b>Internal:</b> used by the server core; not part of the public API and may change without notice.
 */
public final class ConceptDescriptionWrites {

    private final AasEndpoint endpoint;
    private final ConceptDescriptionResolver resolver;
    private final AasServerJson json = AasServerJson.shared();

    public ConceptDescriptionWrites(AasEndpoint endpoint, ConceptDescriptionResolver resolver) {
        this.endpoint = endpoint;
        this.resolver = resolver;
    }

    public AasResponse write(Route route, String method, AasRequest request, RequestContext ctx) {
        if (route.kind() == RouteKind.CONCEPT_DESCRIPTIONS) {
            return create(request, ctx);
        }
        var id = route.conceptDescriptionId();
        var writable = writable(resolver.providerFor(id).orElseThrow(() -> notFound(id)), id);
        if (method.equals("DELETE")) {
            if (!writable.deleteConceptDescription(id, ctx)) {
                throw notFound(id);
            }
            return AasResponse.builder(204).build();
        }
        var conceptDescription = read(request);
        SubmodelWrites.requireSameId(id, conceptDescription.getId());
        var result = writable.putConceptDescription(id, conceptDescription, ctx);
        if (result == PutResult.CREATED && endpoint.apiVersion().isAtLeast(ApiVersion.V3_1)) {
            return AasResponse.builder(201).header(AasResponse.CONTENT_TYPE, AasResponse.APPLICATION_JSON)
                    .header("Location", Locations.requestUrl(ctx, request.rawPath()))
                    .body(json.write(conceptDescription, ConceptDescription.class)).build();
        }
        return AasResponse.builder(204).build();
    }

    private AasResponse create(AasRequest request, RequestContext ctx) {
        var conceptDescription = read(request);
        var id = SubmodelWrites.requireId(conceptDescription.getId());
        var writable = writable(resolver.providerFor(id).orElseThrow(() -> new BadRequestException(
                "No concept description provider of this endpoint handles the id '" + id + "'")), id);
        if (writable.getConceptDescription(id, ctx).isPresent()) {
            throw new ConflictException("Concept description '" + id + "' already exists");
        }
        var created = writable.createConceptDescription(conceptDescription, ctx);
        return AasResponse.builder(201).header(AasResponse.CONTENT_TYPE, AasResponse.APPLICATION_JSON)
                .header("Location", endpoint.conceptDescriptionUrl(ctx, id))
                .body(json.write(created == null ? conceptDescription : created, ConceptDescription.class)).build();
    }

    private static ConceptDescription read(AasRequest request) {
        var conceptDescription = RequestBodies.json(request, ConceptDescription.class, "ConceptDescription");
        if (conceptDescription.getIdShort() != null && !IdShortPath.isStrictIdShort(conceptDescription.getIdShort())) {
            throw new BadRequestException("Invalid idShort '" + conceptDescription.getIdShort()
                    + "': expected [A-Za-z][A-Za-z0-9_-]*");
        }
        return conceptDescription;
    }

    private static WritableConceptDescriptionProvider writable(ConceptDescriptionProvider provider, String id) {
        if (!(provider instanceof WritableConceptDescriptionProvider writable)) {
            throw new NotImplementedException("Concept description '" + id + "' is read-only: its provider does not"
                    + " implement WritableConceptDescriptionProvider");
        }
        return writable;
    }

    private static NotFoundException notFound(String id) {
        return new NotFoundException("Concept description '" + id + "' not found");
    }
}
```

`aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/routing/ConceptDescriptionResolver.java` (patch):

```diff
diff --git a/aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/routing/ConceptDescriptionResolver.java b/aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/routing/ConceptDescriptionResolver.java
index 6c5680a..fd0a59b 100644
--- a/aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/routing/ConceptDescriptionResolver.java
+++ b/aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/routing/ConceptDescriptionResolver.java
@@ -21,9 +21,13 @@ public final class ConceptDescriptionResolver {
         this.providers = List.copyOf(providers);
     }
 
+    /** The provider of a concept description id: the first that handles it. */
+    public Optional<ConceptDescriptionProvider> providerFor(String conceptDescriptionId) {
+        return providers.stream().filter(p -> p.handles(conceptDescriptionId)).findFirst();
+    }
+
     /** The concept description, or empty if no provider handles the id or it does not have it. */
     public Optional<ConceptDescription> conceptDescription(String conceptDescriptionId, RequestContext ctx) {
-        return providers.stream().filter(p -> p.handles(conceptDescriptionId)).findFirst()
-                .flatMap(p -> p.getConceptDescription(conceptDescriptionId, ctx));
+        return providerFor(conceptDescriptionId).flatMap(p -> p.getConceptDescription(conceptDescriptionId, ctx));
     }
 }
```

- [ ] **Step 4: Run the tests**

```bash
mvn -B verify -Dgpg.skip=true -pl aas.server/aas.server.core -am \
    -Dtest='org.eclipse.slm.aas.server.**' -Dsurefire.failIfNoSpecifiedTests=false \
    2>&1 | grep -E 'Tests run: [0-9]+, Failures: [0-9]+, Errors: [0-9]+, Skipped: [0-9]+$|BUILD'
```

Expected: the last `Tests run` line is `Tests run: 220, Failures: 0, Errors: 0, Skipped: 0`, then `BUILD SUCCESS`.

- [ ] **Step 5: Commit**

```bash
git add aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/handler/AasEndpointHandler.java \
        aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/handler/ConceptDescriptionWrites.java \
        aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/routing/ConceptDescriptionResolver.java \
        aas.server/aas.server.core/src/test/java/org/eclipse/slm/aas/server/core/handler/ConceptDescriptionWritesHandlerTest.java \
        aas.server/aas.server.core/src/test/java/org/eclipse/slm/aas/server/core/testing/MemoryProviders.java
git commit -m "feat(server): Serve concept description writes through WritableConceptDescriptionProvider"
```

### Task 8: Synchronous operations

Decision 9. `OperationCalls` holds what sync and async share (target, request, normalization, writing); `Operations.invoke` answers `invoke` and `invoke/$value`. `Route.methods()` returned only GET for the `VALUE` representation, which made `invoke/$value` a 405; it now uses the kind's methods for `INVOKE` and `INVOKE_ASYNC`. `TestSubmodels.operations()` has an `Add` operation (int `a`, `b` → `sum`), one below a collection (`Calc.Add`) and a Property; `MemoryProviders.Full` adds an `OperationProvider` with a pluggable invoker.

**Files:**
- Modify: `aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/handler/AasEndpointHandler.java`
- Create: `aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/handler/OperationCalls.java`
- Create: `aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/handler/Operations.java`
- Modify: `aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/routing/Route.java`
- Create: `aas.server/aas.server.core/src/test/java/org/eclipse/slm/aas/server/core/handler/OperationHandlerTest.java`
- Modify: `aas.server/aas.server.core/src/test/java/org/eclipse/slm/aas/server/core/testing/MemoryProviders.java`
- Modify: `aas.server/aas.server.core/src/test/java/org/eclipse/slm/aas/server/core/testing/TestSubmodels.java`

- [ ] **Step 1: Write the failing tests**

Apply the patches with `git apply` (or make the same edits by hand) and create the new files exactly as shown.

`aas.server/aas.server.core/src/test/java/org/eclipse/slm/aas/server/core/handler/OperationHandlerTest.java` (new, complete content):

```java
package org.eclipse.slm.aas.server.core.handler;

import com.fasterxml.jackson.databind.JsonNode;
import org.eclipse.digitaltwin.aas4j.v3.model.ExecutionState;
import org.eclipse.digitaltwin.aas4j.v3.model.Operation;
import org.eclipse.digitaltwin.aas4j.v3.model.OperationRequest;
import org.eclipse.digitaltwin.aas4j.v3.model.OperationResult;
import org.eclipse.digitaltwin.aas4j.v3.model.Property;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultOperationResult;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultOperationVariable;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultProperty;
import org.eclipse.slm.aas.core.id.IdEncoder;
import org.eclipse.slm.aas.core.json.AasJson;
import org.eclipse.slm.aas.server.core.endpoint.AasEndpoint;
import org.eclipse.slm.aas.server.core.error.ConflictException;
import org.eclipse.slm.aas.server.core.http.AasRequest;
import org.eclipse.slm.aas.server.core.http.AasResponse;
import org.eclipse.slm.aas.server.core.internal.error.ErrorResponses;
import org.eclipse.slm.aas.server.core.testing.MemoryProviders;
import org.eclipse.slm.aas.server.core.testing.TestProviders;
import org.eclipse.slm.aas.server.core.testing.TestShells;
import org.eclipse.slm.aas.server.core.testing.TestSubmodels;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

class OperationHandlerTest {

    static final String OPERATIONS = "/submodels/" + IdEncoder.encode("urn:test:sm:operations")
            + "/submodel-elements/";

    final AtomicReference<OperationRequest> lastRequest = new AtomicReference<>();

    /** Adds the inputs a and b; "fail" in the idShort of the submodel is not needed: b = 0 → 409. */
    OperationResult add(Operation operation, OperationRequest request) {
        lastRequest.set(request);
        var a = intValue(request, 0);
        var b = intValue(request, 1);
        if (b == 0) {
            throw new ConflictException("b must not be 0");
        }
        var sum = new DefaultProperty.Builder().idShort("sum").valueType(
                org.eclipse.digitaltwin.aas4j.v3.model.DataTypeDefXsd.INT).value(String.valueOf(a + b)).build();
        return new DefaultOperationResult.Builder().success(true).executionState(ExecutionState.RUNNING)
                .outputArguments(new DefaultOperationVariable.Builder().value(sum).build()).build();
    }

    private static int intValue(OperationRequest request, int index) {
        return Integer.parseInt(((Property) request.getInputArguments().get(index).getValue()).getValue());
    }

    AasEndpointHandler handler() {
        var endpoint = AasEndpoint.builder("/api")
                .shells(new TestProviders.FixedShells(TestShells.shell("urn:test:aas:1", "Robot",
                        "urn:test:sm:operations")))
                .submodels(new MemoryProviders.Full("urn:test:", this::add, TestSubmodels.operations()),
                        new TestProviders.Fixed(TestSubmodels.plain("urn:ro:sm:1", "ReadOnly", null)))
                .build();
        return new AasEndpointHandler(endpoint, new ErrorResponses(Clock.systemUTC(), () -> "corr"));
    }

    static AasResponse post(AasEndpointHandler handler, String path, String body) {
        var bytes = body.getBytes(StandardCharsets.UTF_8);
        return handler.handle(AasRequest.builder().method("POST").baseUrl(URI.create("http://h"))
                .rawPath("/api" + path).body(() -> new ByteArrayInputStream(bytes)).build());
    }

    static JsonNode json(AasResponse response) {
        try {
            return AasJson.mapper().readTree(response.bodyBytes());
        } catch (Exception e) {
            throw new AssertionError(e);
        }
    }

    static String fullRequest(int a, int b) {
        return "{\"inputArguments\":[" + variable("a", a) + "," + variable("b", b) + "],"
                + "\"clientTimeoutDuration\":\"PT10S\"}";
    }

    private static String variable(String idShort, int value) {
        return "{\"value\":{\"modelType\":\"Property\",\"idShort\":\"" + idShort + "\",\"valueType\":\"xs:int\","
                + "\"value\":\"" + value + "\"}}";
    }

    @Test
    void invokesSynchronouslyInBothForms() {
        var handler = handler();
        var full = post(handler, OPERATIONS + "Add/invoke", fullRequest(2, 3));
        assertThat(full.status()).isEqualTo(200);
        assertThat(json(full).get("executionState").asText()).isEqualTo("Completed");
        assertThat(json(full).get("outputArguments").get(0).get("value").get("value").asText()).isEqualTo("5");
        assertThat(lastRequest.get().getClientTimeoutDuration().getSeconds()).isEqualTo(10);

        var value = post(handler, OPERATIONS + "Calc.Add/invoke/$value",
                "{\"inputArguments\":{\"a\":4,\"b\":5},\"clientTimeoutDuration\":\"PT1M\"}");
        assertThat(value.status()).isEqualTo(200);
        var body = json(value);
        assertThat(body.get("executionState").asText()).isEqualTo("Completed");
        assertThat(body.get("success").asBoolean()).isTrue();
        assertThat(body.get("outputArguments").get("sum").asInt()).isEqualTo(9);
        assertThat(body.has("inoutputArguments")).isFalse();
    }

    @Test
    void answersErrorsOfTheCallAndOfTheProvider() {
        var handler = handler();
        assertThat(post(handler, OPERATIONS + "Add/invoke", fullRequest(1, 0)).status()).isEqualTo(409);
        assertThat(post(handler, OPERATIONS + "Temperature/invoke", fullRequest(1, 2)).status()).isEqualTo(405);
        assertThat(post(handler, OPERATIONS + "Missing/invoke", fullRequest(1, 2)).status()).isEqualTo(404);
        assertThat(post(handler, OPERATIONS + "Add/invoke/$value", "{\"inputArguments\":{\"c\":1}}").status())
                .isEqualTo(400);
        assertThat(post(handler, OPERATIONS + "Add/invoke", "{").status()).isEqualTo(400);
        assertThat(post(handler, "/submodels/" + IdEncoder.encode("urn:ro:sm:1") + "/submodel-elements/A/invoke",
                fullRequest(1, 2)).status()).isEqualTo(404);
        assertThat(post(handler, "/shells/" + IdEncoder.encode("urn:test:aas:1") + "/submodels/"
                + IdEncoder.encode("urn:test:sm:operations") + "/submodel-elements/Add/invoke", fullRequest(1, 1))
                .status()).isEqualTo(200);
        assertThat(post(handler, "/shells/" + IdEncoder.encode("urn:test:aas:1") + "/submodels/"
                + IdEncoder.encode("urn:ro:sm:1") + "/submodel-elements/Add/invoke", fullRequest(1, 1)).status())
                .isEqualTo(404);
    }

    @Test
    void readOnlyEndpointsAnswer501() {
        var endpoint = AasEndpoint.builder("/api").submodels(new TestProviders.Fixed(TestSubmodels.operations()))
                .build();
        var handler = new AasEndpointHandler(endpoint, new ErrorResponses(Clock.systemUTC(), () -> "corr"));
        assertThat(post(handler, OPERATIONS + "Add/invoke", fullRequest(1, 2)).status()).isEqualTo(501);
        assertThat(List.of(post(handler, OPERATIONS + "Add/invoke-async", fullRequest(1, 2)).status()))
                .containsExactly(501);
    }
}
```

`aas.server/aas.server.core/src/test/java/org/eclipse/slm/aas/server/core/testing/MemoryProviders.java` (patch):

```diff
diff --git a/aas.server/aas.server.core/src/test/java/org/eclipse/slm/aas/server/core/testing/MemoryProviders.java b/aas.server/aas.server.core/src/test/java/org/eclipse/slm/aas/server/core/testing/MemoryProviders.java
index ea4f77e..23c3dc5 100644
--- a/aas.server/aas.server.core/src/test/java/org/eclipse/slm/aas/server/core/testing/MemoryProviders.java
+++ b/aas.server/aas.server.core/src/test/java/org/eclipse/slm/aas/server/core/testing/MemoryProviders.java
@@ -3,6 +3,9 @@ package org.eclipse.slm.aas.server.core.testing;
 import org.eclipse.digitaltwin.aas4j.v3.model.AssetAdministrationShell;
 import org.eclipse.digitaltwin.aas4j.v3.model.ConceptDescription;
 import org.eclipse.digitaltwin.aas4j.v3.model.File;
+import org.eclipse.digitaltwin.aas4j.v3.model.Operation;
+import org.eclipse.digitaltwin.aas4j.v3.model.OperationRequest;
+import org.eclipse.digitaltwin.aas4j.v3.model.OperationResult;
 import org.eclipse.digitaltwin.aas4j.v3.model.Submodel;
 import org.eclipse.slm.aas.core.attachment.Attachment;
 import org.eclipse.slm.aas.core.paging.Page;
@@ -10,6 +13,7 @@ import org.eclipse.slm.aas.core.paging.PageRequest;
 import org.eclipse.slm.aas.server.core.provider.AttachmentProvider;
 import org.eclipse.slm.aas.server.core.provider.ConceptDescriptionFilter;
 import org.eclipse.slm.aas.server.core.provider.IdShortPath;
+import org.eclipse.slm.aas.server.core.provider.OperationProvider;
 import org.eclipse.slm.aas.server.core.provider.PutResult;
 import org.eclipse.slm.aas.server.core.provider.RequestContext;
 import org.eclipse.slm.aas.server.core.provider.ShellFilter;
@@ -23,6 +27,7 @@ import java.util.List;
 import java.util.Map;
 import java.util.Optional;
 import java.util.concurrent.ConcurrentSkipListMap;
+import java.util.function.BiFunction;
 
 /** Writable in-memory providers for the core tests of the optional capabilities. */
 public final class MemoryProviders {
@@ -195,4 +200,22 @@ public final class MemoryProviders {
             return store.remove(conceptDescriptionId) != null;
         }
     }
+
+    /** {@link Attachments} whose operations run {@code invoker} (operation, request) → result. */
+    public static class Full extends Attachments implements OperationProvider {
+
+        private final BiFunction<Operation, OperationRequest, OperationResult> invoker;
+
+        public Full(String prefix, BiFunction<Operation, OperationRequest, OperationResult> invoker,
+                    Submodel... submodels) {
+            super(prefix, submodels);
+            this.invoker = invoker;
+        }
+
+        @Override
+        public OperationResult invokeOperation(String submodelId, IdShortPath path, Operation operation,
+                                               OperationRequest request, RequestContext ctx) {
+            return invoker.apply(operation, request);
+        }
+    }
 }
```

`aas.server/aas.server.core/src/test/java/org/eclipse/slm/aas/server/core/testing/TestSubmodels.java` (patch):

```diff
diff --git a/aas.server/aas.server.core/src/test/java/org/eclipse/slm/aas/server/core/testing/TestSubmodels.java b/aas.server/aas.server.core/src/test/java/org/eclipse/slm/aas/server/core/testing/TestSubmodels.java
index b885e18..6cb2845 100644
--- a/aas.server/aas.server.core/src/test/java/org/eclipse/slm/aas/server/core/testing/TestSubmodels.java
+++ b/aas.server/aas.server.core/src/test/java/org/eclipse/slm/aas/server/core/testing/TestSubmodels.java
@@ -121,6 +121,31 @@ public final class TestSubmodels {
                 .build();
     }
 
+    /**
+     * {@code urn:test:sm:operations}: {@code Add} (Operation with the int inputs {@code a}, {@code b} and the
+     * output {@code sum}), {@code Calc.Add} (the same inside a collection) and {@code Temperature} (Property).
+     */
+    public static Submodel operations() {
+        return new DefaultSubmodel.Builder().id("urn:test:sm:operations").idShort("Operations")
+                .submodelElements(add())
+                .submodelElements(new org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultSubmodelElementCollection
+                        .Builder().idShort("Calc").value(add()).build())
+                .submodelElements(property("Temperature", DataTypeDefXsd.DOUBLE, "21.5"))
+                .build();
+    }
+
+    private static DefaultOperation add() {
+        return new DefaultOperation.Builder().idShort("Add")
+                .inputVariables(java.util.List.of(variable("a"), variable("b")))
+                .outputVariables(variable("sum"))
+                .build();
+    }
+
+    private static org.eclipse.digitaltwin.aas4j.v3.model.OperationVariable variable(String idShort) {
+        return new org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultOperationVariable.Builder()
+                .value(property(idShort, DataTypeDefXsd.INT, null)).build();
+    }
+
     public static DefaultProperty property(String idShort, DataTypeDefXsd type, String value) {
         return new DefaultProperty.Builder().idShort(idShort).valueType(type).value(value).build();
     }
```

- [ ] **Step 2: Run them and see them fail**

```bash
mvn -B verify -Dgpg.skip=true -pl aas.server/aas.server.core -am \
    -Dtest='org.eclipse.slm.aas.server.**' -Dsurefire.failIfNoSpecifiedTests=false \
    2>&1 | grep -E 'Tests run: [0-9]+, Failures: [0-9]+, Errors: [0-9]+, Skipped: [0-9]+$|BUILD'
```

Expected: a compilation error (`cannot find symbol` for the types and methods this task adds), `BUILD FAILURE`.

- [ ] **Step 3: Implement**

`aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/handler/AasEndpointHandler.java` (patch):

```diff
diff --git a/aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/handler/AasEndpointHandler.java b/aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/handler/AasEndpointHandler.java
index bcd5867..14f149c 100644
--- a/aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/handler/AasEndpointHandler.java
+++ b/aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/handler/AasEndpointHandler.java
@@ -1,5 +1,6 @@
 package org.eclipse.slm.aas.server.core.handler;
 
+import org.eclipse.slm.aas.core.valueonly.ValueOnlyMapper;
 import org.eclipse.slm.aas.server.core.endpoint.AasEndpoint;
 import org.eclipse.slm.aas.server.core.error.AasServerException;
 import org.eclipse.slm.aas.server.core.error.MethodNotAllowedException;
@@ -15,6 +16,8 @@ import org.eclipse.slm.aas.server.core.internal.handler.ServiceReads;
 import org.eclipse.slm.aas.server.core.internal.handler.ShellReads;
 import org.eclipse.slm.aas.server.core.internal.handler.AttachmentWrites;
 import org.eclipse.slm.aas.server.core.internal.handler.ConceptDescriptionWrites;
+import org.eclipse.slm.aas.server.core.internal.handler.OperationCalls;
+import org.eclipse.slm.aas.server.core.internal.handler.Operations;
 import org.eclipse.slm.aas.server.core.internal.handler.ShellWrites;
 import org.eclipse.slm.aas.server.core.internal.handler.SubmodelReads;
 import org.eclipse.slm.aas.server.core.internal.handler.SubmodelWrites;
@@ -50,6 +53,7 @@ public final class AasEndpointHandler {
     private final SubmodelWrites submodelWrites;
     private final AttachmentWrites attachmentWrites;
     private final ShellWrites shellWrites;
+    private final Operations operations;
     private final ShellReads shellReads;
     private final ConceptDescriptionReads conceptDescriptionReads;
     private final ConceptDescriptionWrites conceptDescriptionWrites;
@@ -75,6 +79,8 @@ public final class AasEndpointHandler {
         this.submodelReads = new SubmodelReads(endpoint.apiVersion(), resolver, lister);
         this.submodelWrites = new SubmodelWrites(endpoint, resolver);
         this.attachmentWrites = new AttachmentWrites(resolver, submodelWrites);
+        this.operations = new Operations(new OperationCalls(resolver,
+                ValueOnlyMapper.forVersion(endpoint.apiVersion())));
         var shellResolver = new ShellResolver(endpoint.shellProviders());
         this.shellReads = new ShellReads(endpoint, shellResolver, shellLister,
                 new SubmodelReferences(endpoint.submodelProviders(), policy));
@@ -214,6 +220,12 @@ public final class AasEndpointHandler {
                 }
                 yield attachmentWrites.write(route, method, request, ctx);
             }
+            case INVOKE -> {
+                if (route.scope() != Route.Scope.REPOSITORY) {
+                    shellReads.requireReference(route, ctx);
+                }
+                yield operations.invoke(route, request, ctx);
+            }
             default -> throw new NotImplementedException(route.describe(method) + " is not implemented by this"
                     + " server");
         };
```

`aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/handler/OperationCalls.java` (new, complete content):

```java
package org.eclipse.slm.aas.server.core.internal.handler;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.json.JsonMapper;
import org.eclipse.digitaltwin.aas4j.v3.model.MessageType;
import org.eclipse.digitaltwin.aas4j.v3.model.Operation;
import org.eclipse.digitaltwin.aas4j.v3.model.OperationRequest;
import org.eclipse.digitaltwin.aas4j.v3.model.OperationResult;
import org.eclipse.digitaltwin.aas4j.v3.model.OperationVariable;
import org.eclipse.digitaltwin.aas4j.v3.model.SubmodelElement;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultOperationRequest;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultOperationResult;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultOperationVariable;
import org.eclipse.slm.aas.core.async.ExecutionState;
import org.eclipse.slm.aas.core.error.Message;
import org.eclipse.slm.aas.core.json.AasJson;
import org.eclipse.slm.aas.core.operation.OperationResultValueOnly;
import org.eclipse.slm.aas.core.valueonly.ValueOnly;
import org.eclipse.slm.aas.core.valueonly.ValueOnlyMapper;
import org.eclipse.slm.aas.core.valueonly.ValueOnlyMappingException;
import org.eclipse.slm.aas.server.core.error.BadRequestException;
import org.eclipse.slm.aas.server.core.error.MethodNotAllowedException;
import org.eclipse.slm.aas.server.core.error.NotImplementedException;
import org.eclipse.slm.aas.server.core.http.AasRequest;
import org.eclipse.slm.aas.server.core.internal.json.AasServerJson;
import org.eclipse.slm.aas.server.core.internal.routing.Representation;
import org.eclipse.slm.aas.server.core.internal.routing.Route;
import org.eclipse.slm.aas.server.core.internal.routing.SubmodelResolver;
import org.eclipse.slm.aas.server.core.provider.IdShortPath;
import org.eclipse.slm.aas.server.core.provider.OperationProvider;
import org.eclipse.slm.aas.server.core.provider.RequestContext;

import javax.xml.datatype.DatatypeConfigurationException;
import javax.xml.datatype.DatatypeFactory;
import java.io.IOException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.GregorianCalendar;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;

/**
 * The parts of an operation call that the synchronous and the asynchronous invocation share: finding the
 * operation (404 for a missing submodel or element, 405 for an element that is no {@code Operation}, 501 for a
 * provider without {@link OperationProvider}), reading the request (the full {@code OperationRequest}, or for
 * {@code $value} the {@code OperationRequestValueOnly}, whose arguments are applied to the operation's own variables),
 * normalizing the result (a missing or non-final {@code executionState} becomes {@code Completed}) and writing it in
 * either form.
 *
 * <p><b>Internal:</b> used by the server core; not part of the public API and may change without notice.
 */
public final class OperationCalls {

    /** The operation a request addresses. */
    public record Target(OperationProvider provider, String submodelId, IdShortPath path, Operation operation) {
    }

    private static final JsonMapper VALUE_ONLY_JSON = AasJson.create();

    static {
        VALUE_ONLY_JSON.setSerializationInclusion(JsonInclude.Include.NON_NULL);
    }

    private final SubmodelResolver resolver;
    private final ValueOnlyMapper valueOnly;
    private final AasServerJson json = AasServerJson.shared();

    public OperationCalls(SubmodelResolver resolver, ValueOnlyMapper valueOnly) {
        this.resolver = resolver;
        this.valueOnly = valueOnly;
    }

    /** The provider and the operation of an {@code invoke}, {@code operation-status} or {@code operation-results}. */
    public Target target(Route route, RequestContext ctx) {
        var id = route.submodelId();
        var path = route.idShortPath();
        var provider = resolver.providerFor(id).orElseThrow(() -> SubmodelWrites.submodelNotFound(id));
        var element = provider.getSubmodelElement(id, path, ctx)
                .orElseThrow(() -> SubmodelWrites.elementNotFound(id, path));
        if (!(element instanceof Operation operation)) {
            throw MethodNotAllowedException.withMessage("Submodel element '" + path + "' is not an Operation",
                    List.of());
        }
        if (!(provider instanceof OperationProvider operations)) {
            throw new NotImplementedException("The provider of submodel '" + id + "' does not implement"
                    + " OperationProvider: its operations cannot be invoked");
        }
        return new Target(operations, id, path, operation);
    }

    /** The request body as a full {@code OperationRequest}; for {@code $value} built from the operation's variables. */
    public OperationRequest read(Route route, AasRequest request, Operation operation) {
        if (route.representation() != Representation.VALUE) {
            return RequestBodies.json(request, OperationRequest.class, "OperationRequest");
        }
        var bytes = RequestBodies.bytes(request);
        JsonNode body;
        try {
            body = AasJson.mapper().readTree(bytes);
        } catch (IOException e) {
            throw new BadRequestException("The request body is not valid JSON: " + e.getMessage(), e);
        }
        if (body == null || !body.isObject()) {
            throw new BadRequestException("The request body must contain an OperationRequestValueOnly object");
        }
        return new DefaultOperationRequest.Builder()
                .inputArguments(variables(operation.getInputVariables(), body.get("inputArguments"),
                        "inputArguments"))
                .inoutputArguments(variables(operation.getInoutputVariables(), body.get("inoutputArguments"),
                        "inoutputArguments"))
                .clientTimeoutDuration(xmlDuration(body.get("clientTimeoutDuration")))
                .build();
    }

    /** The result with a final execution state: a missing or non-final state becomes {@code Completed}. */
    public static OperationResult normalize(OperationResult result) {
        var normalized = result == null ? new DefaultOperationResult.Builder().success(true).build() : result;
        if (normalized.getExecutionState() == null || !isFinal(normalized.getExecutionState())) {
            normalized.setExecutionState(org.eclipse.digitaltwin.aas4j.v3.model.ExecutionState.COMPLETED);
        }
        return normalized;
    }

    /** The JSON of the result, as {@code OperationResult} or, for {@code $value}, {@code OperationResultValueOnly}. */
    public byte[] write(OperationResult result, boolean value) {
        if (!value) {
            return json.write(result, OperationResult.class);
        }
        var valueOnlyResult = new OperationResultValueOnly(messages(result.getMessages()),
                state(result.getExecutionState()), result.getSuccess(),
                values(result.getOutputArguments()), values(result.getInoutputArguments()));
        try {
            return VALUE_ONLY_JSON.writeValueAsBytes(valueOnlyResult);
        } catch (IOException e) {
            throw new IllegalStateException("Cannot write the OperationResultValueOnly", e);
        }
    }

    /** {@code clientTimeoutDuration} of the request as a {@link Duration}, or {@code null}. */
    public static Duration timeoutOf(OperationRequest request) {
        var timeout = request.getClientTimeoutDuration();
        if (timeout == null) {
            return null;
        }
        var start = new GregorianCalendar(TimeZone.getTimeZone("UTC"), Locale.ROOT);
        start.setTimeInMillis(0);
        var millis = timeout.getTimeInMillis(start);
        if (millis <= 0) {
            throw new BadRequestException("clientTimeoutDuration must be positive, was " + timeout);
        }
        return Duration.ofMillis(millis);
    }

    static boolean isFinal(org.eclipse.digitaltwin.aas4j.v3.model.ExecutionState state) {
        return switch (state) {
            case COMPLETED, FAILED, CANCELED, TIMEOUT -> true;
            default -> false;
        };
    }

    /** The aas4j state as the state of {@code aas.core}; never {@code UNKNOWN}, since every aas4j state has a twin. */
    static ExecutionState state(org.eclipse.digitaltwin.aas4j.v3.model.ExecutionState state) {
        return state == null ? ExecutionState.COMPLETED : ExecutionState.valueOf(state.name());
    }

    private List<OperationVariable> variables(List<OperationVariable> template, JsonNode node, String what) {
        if (node == null || node.isNull()) {
            return List.of();
        }
        ValueOnly values;
        try {
            values = ValueOnly.parse(node.toString());
        } catch (IllegalArgumentException e) {
            throw new BadRequestException("The " + what + " are no valid ValueOnly JSON: " + e.getMessage(), e);
        }
        var elements = new ArrayList<SubmodelElement>();
        if (template != null) {
            template.stream().map(OperationVariable::getValue).filter(java.util.Objects::nonNull)
                    .map(v -> json.copy(v, SubmodelElement.class)).forEach(elements::add);
        }
        List<SubmodelElement> applied;
        try {
            applied = valueOnly.applyValues(elements, values);
        } catch (ValueOnlyMappingException | IllegalArgumentException e) {
            throw new BadRequestException("The " + what + " do not fit the variables of the operation: "
                    + e.getMessage(), e);
        }
        return applied.stream().<OperationVariable>map(e -> new DefaultOperationVariable.Builder().value(e).build())
                .toList();
    }

    private ValueOnly values(List<OperationVariable> variables) {
        if (variables == null || variables.isEmpty()) {
            return null;
        }
        return valueOnly.toValueOnly(variables.stream().map(OperationVariable::getValue)
                .filter(java.util.Objects::nonNull).toList());
    }

    private static List<Message> messages(List<org.eclipse.digitaltwin.aas4j.v3.model.Message> messages) {
        if (messages == null) {
            return List.of();
        }
        return messages.stream().map(m -> new Message(m.getCode(), m.getCorrelationId(), messageType(m
                .getMessageType()), m.getText(), m.getTimestamp())).toList();
    }

    private static String messageType(MessageType type) {
        if (type == null) {
            return null;
        }
        var name = type.name().toLowerCase(Locale.ROOT);
        return Character.toUpperCase(name.charAt(0)) + name.substring(1);
    }

    /** {@code clientTimeoutDuration} as xs:duration (e.g. {@code PT10S}); 400 if it is no duration. */
    private static javax.xml.datatype.Duration xmlDuration(JsonNode node) {
        if (node == null || node.isNull()) {
            return null;
        }
        try {
            return DatatypeFactory.newInstance().newDuration(node.asText());
        } catch (IllegalArgumentException | UnsupportedOperationException e) {
            throw new BadRequestException("clientTimeoutDuration is no xs:duration: '" + node.asText() + "'", e);
        } catch (DatatypeConfigurationException e) {
            throw new IllegalStateException("No XML datatype factory", e);
        }
    }
}
```

`aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/handler/Operations.java` (new, complete content):

```java
package org.eclipse.slm.aas.server.core.internal.handler;

import org.eclipse.slm.aas.server.core.http.AasRequest;
import org.eclipse.slm.aas.server.core.http.AasResponse;
import org.eclipse.slm.aas.server.core.internal.routing.Representation;
import org.eclipse.slm.aas.server.core.internal.routing.Route;
import org.eclipse.slm.aas.server.core.provider.RequestContext;

/**
 * {@code POST …/invoke} and {@code …/invoke/$value}: runs {@code OperationProvider.invokeOperation} on the request
 * thread and answers 200 with the normalized result. An exception of the provider is answered like any other (an
 * {@code AasServerException} with its status, anything else with 500).
 *
 * <p><b>Internal:</b> used by the server core; not part of the public API and may change without notice.
 */
public final class Operations {

    private final OperationCalls calls;

    public Operations(OperationCalls calls) {
        this.calls = calls;
    }

    public AasResponse invoke(Route route, AasRequest request, RequestContext ctx) {
        var target = calls.target(route, ctx);
        var operationRequest = calls.read(route, request, target.operation());
        var result = OperationCalls.normalize(target.provider().invokeOperation(target.submodelId(), target.path(),
                target.operation(), operationRequest, ctx));
        return AasResponse.json(200, calls.write(result, route.representation() == Representation.VALUE));
    }
}
```

`aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/routing/Route.java` (patch):

```diff
diff --git a/aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/routing/Route.java b/aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/routing/Route.java
index ffeff36..54eb0a4 100644
--- a/aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/routing/Route.java
+++ b/aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/routing/Route.java
@@ -73,11 +73,12 @@ public record Route(RouteKind kind, Representation representation, Scope scope,
     /**
      * The HTTP methods the specification defines for this path, with {@code HEAD} after every {@code GET} (the
      * server answers HEAD wherever it answers GET). Representations other than NORMAL have GET, and PATCH for
-     * {@code $metadata} and {@code $value} of submodels and elements. {@code /aas} has no DELETE.
+     * {@code $metadata} and {@code $value} of submodels and elements; {@code invoke[-async]/$value} has POST.
+     * {@code /aas} has no DELETE.
      */
     public List<String> methods() {
         List<String> defined;
-        if (representation == Representation.NORMAL) {
+        if (representation == Representation.NORMAL || kind == RouteKind.INVOKE || kind == RouteKind.INVOKE_ASYNC) {
             defined = kind == RouteKind.SHELL && scope == Scope.AAS ? List.of("GET", "PUT") : kind.methods();
         } else {
             var patchable = (kind == RouteKind.SUBMODEL || kind == RouteKind.ELEMENT)
```

- [ ] **Step 4: Run the tests**

```bash
mvn -B verify -Dgpg.skip=true -pl aas.server/aas.server.core -am \
    -Dtest='org.eclipse.slm.aas.server.**' -Dsurefire.failIfNoSpecifiedTests=false \
    2>&1 | grep -E 'Tests run: [0-9]+, Failures: [0-9]+, Errors: [0-9]+, Skipped: [0-9]+$|BUILD'
```

Expected: the last `Tests run` line is `Tests run: 223, Failures: 0, Errors: 0, Skipped: 0`, then `BUILD SUCCESS`.

- [ ] **Step 5: Commit**

```bash
git add aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/handler/AasEndpointHandler.java \
        aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/handler/OperationCalls.java \
        aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/handler/Operations.java \
        aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/routing/Route.java \
        aas.server/aas.server.core/src/test/java/org/eclipse/slm/aas/server/core/handler/OperationHandlerTest.java \
        aas.server/aas.server.core/src/test/java/org/eclipse/slm/aas/server/core/testing/MemoryProviders.java \
        aas.server/aas.server.core/src/test/java/org/eclipse/slm/aas/server/core/testing/TestSubmodels.java
git commit -m "feat(server): Invoke operations synchronously through OperationProvider"
```

### Task 9: Asynchronous operations

Decision 10. `AsyncOperations` is the public setting on the endpoint builder; `AsyncExecutions` keeps the executions of one endpoint; `Operations` gets `invokeAsync`, `status` and `result`; `ErrorResponses.unavailable` answers the full store with 503. `AsyncOperationHandlerTest` uses a mutable clock for the TTL, a latch to hold a call in `Running` (`a = -1`) and a sleeping call for the timeout (`a = -2`).

**Files:**
- Modify: `aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/endpoint/AasEndpoint.java`
- Create: `aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/endpoint/AsyncOperations.java`
- Modify: `aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/handler/AasEndpointHandler.java`
- Modify: `aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/error/ErrorResponses.java`
- Create: `aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/handler/AsyncExecutions.java`
- Modify: `aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/handler/OperationCalls.java`
- Modify: `aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/handler/Operations.java`
- Create: `aas.server/aas.server.core/src/test/java/org/eclipse/slm/aas/server/core/handler/AsyncOperationHandlerTest.java`

- [ ] **Step 1: Write the failing tests**

Apply the patches with `git apply` (or make the same edits by hand) and create the new files exactly as shown.

`aas.server/aas.server.core/src/test/java/org/eclipse/slm/aas/server/core/handler/AsyncOperationHandlerTest.java` (new, complete content):

```java
package org.eclipse.slm.aas.server.core.handler;

import org.eclipse.digitaltwin.aas4j.v3.model.Operation;
import org.eclipse.digitaltwin.aas4j.v3.model.OperationRequest;
import org.eclipse.digitaltwin.aas4j.v3.model.OperationResult;
import org.eclipse.digitaltwin.aas4j.v3.model.Property;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultOperationResult;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultOperationVariable;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultProperty;
import org.eclipse.slm.aas.server.core.endpoint.AasEndpoint;
import org.eclipse.slm.aas.server.core.endpoint.AsyncOperations;
import org.eclipse.slm.aas.server.core.error.ConflictException;
import org.eclipse.slm.aas.server.core.http.AasRequest;
import org.eclipse.slm.aas.server.core.http.AasResponse;
import org.eclipse.slm.aas.server.core.internal.error.ErrorResponses;
import org.eclipse.slm.aas.server.core.testing.MemoryProviders;
import org.eclipse.slm.aas.server.core.testing.TestSubmodels;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.Principal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.eclipse.slm.aas.server.core.handler.OperationHandlerTest.OPERATIONS;
import static org.eclipse.slm.aas.server.core.handler.OperationHandlerTest.fullRequest;
import static org.eclipse.slm.aas.server.core.handler.OperationHandlerTest.json;

class AsyncOperationHandlerTest {

    /** A clock the test moves forward. */
    static final class MutableClock extends Clock {
        volatile Instant now = Instant.parse("2026-12-04T10:00:00Z");

        @Override
        public ZoneOffset getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(java.time.ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }
    }

    private final CountDownLatch release = new CountDownLatch(1);
    private final MutableClock clock = new MutableClock();

    /** a + b; b = 0 → 409; a = -1 waits for {@link #release}, a = -2 for a minute (both interruptibly). */
    private OperationResult add(Operation operation, OperationRequest request) {
        var a = Integer.parseInt(((Property) request.getInputArguments().get(0).getValue()).getValue());
        var b = Integer.parseInt(((Property) request.getInputArguments().get(1).getValue()).getValue());
        if (b == 0) {
            throw new ConflictException("b must not be 0");
        }
        if (a < 0) {
            try {
                if (a == -2) {
                    Thread.sleep(60_000);
                }
                release.await();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException("interrupted", e);
            }
        }
        var sum = new DefaultProperty.Builder().idShort("sum").value(String.valueOf(a + b)).build();
        return new DefaultOperationResult.Builder().success(true)
                .outputArguments(new DefaultOperationVariable.Builder().value(sum).build()).build();
    }

    private AasEndpointHandler handler(AsyncOperations settings) {
        var endpoint = AasEndpoint.builder("/api")
                .submodels(new MemoryProviders.Full("urn:test:", this::add, TestSubmodels.operations()))
                .asyncOperations(settings).build();
        return new AasEndpointHandler(endpoint, new ErrorResponses(Clock.systemUTC(), () -> "corr"));
    }

    private AasEndpointHandler handler() {
        return handler(AsyncOperations.builder().clock(clock).build());
    }

    private static AasResponse send(AasEndpointHandler handler, String method, String path, String body,
                                    Principal principal) {
        var bytes = body == null ? new byte[0] : body.getBytes(StandardCharsets.UTF_8);
        return handler.handle(AasRequest.builder().method(method).baseUrl(URI.create("http://h"))
                .rawPath(path.startsWith("http://h") ? path.substring("http://h".length()) : path)
                .principal(principal).body(() -> new ByteArrayInputStream(bytes)).build());
    }

    private static String location(AasResponse response) {
        return response.header("Location").orElseThrow();
    }

    /** Polls the status until it redirects; returns the redirect. */
    private static AasResponse awaitFinished(AasEndpointHandler handler, String statusUrl, Principal principal)
            throws InterruptedException {
        var deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        while (System.nanoTime() < deadline) {
            var status = send(handler, "GET", statusUrl, null, principal);
            if (status.status() == 302) {
                return status;
            }
            assertThat(status.status()).isEqualTo(200);
            Thread.sleep(10);
        }
        throw new AssertionError("The operation did not finish");
    }

    @Test
    void runsAsynchronouslyAndRedirectsToTheResult() throws Exception {
        var handler = handler();
        var started = send(handler, "POST", "/api" + OPERATIONS + "Add/invoke-async", fullRequest(2, 3), null);
        assertThat(started.status()).isEqualTo(202);
        assertThat(location(started)).matches("http://h/api/submodels/[^/]+/submodel-elements/Add/operation-status/"
                + "[0-9a-f-]{36}");
        var finished = awaitFinished(handler, location(started), null);
        assertThat(finished.bodyBytes()).isEmpty();
        assertThat(location(finished)).isEqualTo(location(started).replace("operation-status", "operation-results"));
        var result = json(send(handler, "GET", location(finished), null, null));
        assertThat(result.get("executionState").asText()).isEqualTo("Completed");
        assertThat(result.get("outputArguments").get(0).get("value").get("value").asText()).isEqualTo("5");

        var value = send(handler, "POST", "/api" + OPERATIONS + "Calc.Add/invoke-async/$value",
                "{\"inputArguments\":{\"a\":1,\"b\":1}}", null);
        assertThat(value.status()).isEqualTo(202);
        var redirect = awaitFinished(handler, location(value), null);
        assertThat(location(redirect)).endsWith("/$value");
        var valueResult = json(send(handler, "GET", location(redirect), null, null));
        assertThat(valueResult.get("outputArguments").get("sum").asText()).isEqualTo("2");
        assertThat(valueResult.get("executionState").asText()).isEqualTo("Completed");
    }

    @Test
    void reportsRunningFailedAndTimedOutExecutions() throws Exception {
        var handler = handler();
        var running = send(handler, "POST", "/api" + OPERATIONS + "Add/invoke-async", fullRequest(-1, 3), null);
        var status = send(handler, "GET", location(running), null, null);
        assertThat(status.status()).isEqualTo(200);
        assertThat(json(status).get("executionState").asText()).isIn("Initiated", "Running");
        var early = json(send(handler, "GET", location(running).replace("operation-status", "operation-results"),
                null, null));
        assertThat(early.get("success").asBoolean()).isFalse();
        release.countDown();
        awaitFinished(handler, location(running), null);

        var failed = send(handler, "POST", "/api" + OPERATIONS + "Add/invoke-async", fullRequest(1, 0), null);
        var failedResult = json(send(handler, "GET", location(awaitFinished(handler, location(failed), null)), null,
                null));
        assertThat(failedResult.get("executionState").asText()).isEqualTo("Failed");
        assertThat(failedResult.get("messages").get(0).get("text").asText()).isEqualTo("b must not be 0");

        var blocking = handler(AsyncOperations.builder().clock(clock).defaultTimeout(Duration.ofMillis(100)).build());
        var timedOut = send(blocking, "POST", "/api" + OPERATIONS + "Add/invoke-async/$value",
                "{\"inputArguments\":{\"a\":-2,\"b\":1}}", null);
        var timeoutResult = json(send(blocking, "GET", location(awaitFinished(blocking, location(timedOut), null)),
                null, null));
        assertThat(timeoutResult.get("executionState").asText()).isEqualTo("Timeout");
        assertThat(timeoutResult.get("success").asBoolean()).isFalse();
    }

    @Test
    void handlesAreBoundToOperationAndPrincipalAndExpire() throws Exception {
        var handler = handler();
        Principal alice = () -> "alice";
        var started = send(handler, "POST", "/api" + OPERATIONS + "Add/invoke-async", fullRequest(1, 2), alice);
        var redirect = awaitFinished(handler, location(started), alice);
        assertThat(send(handler, "GET", location(started), null, () -> "bob").status()).isEqualTo(404);
        assertThat(send(handler, "GET", location(started), null, null).status()).isEqualTo(404);
        assertThat(send(handler, "GET", location(started).replace("/Add/", "/Calc.Add/"), null, alice).status())
                .isEqualTo(404);
        assertThat(send(handler, "GET", "/api" + OPERATIONS + "Add/operation-status/unknown", null, alice).status())
                .isEqualTo(404);
        assertThat(send(handler, "GET", "/api" + OPERATIONS + "Temperature/operation-status/x", null, alice)
                .status()).isEqualTo(405);

        clock.now = clock.now.plus(Duration.ofMinutes(10)).plusSeconds(1);
        assertThat(send(handler, "GET", location(redirect), null, alice).status()).isEqualTo(404);
        assertThat(send(handler, "GET", location(started), null, alice).status()).isEqualTo(404);
    }

    @Test
    void refusesNewExecutionsWhenTheStoreIsFull() throws Exception {
        var handler = handler(AsyncOperations.builder().clock(clock).maxOperations(1).build());
        var first = send(handler, "POST", "/api" + OPERATIONS + "Add/invoke-async", fullRequest(-1, 1), null);
        assertThat(first.status()).isEqualTo(202);
        var second = send(handler, "POST", "/api" + OPERATIONS + "Add/invoke-async", fullRequest(1, 1), null);
        assertThat(second.status()).isEqualTo(503);
        assertThat(new String(second.bodyBytes(), StandardCharsets.UTF_8)).contains("asynchronous");
        release.countDown();
        awaitFinished(handler, location(first), null);
        clock.now = clock.now.plus(Duration.ofMinutes(11));
        assertThat(send(handler, "POST", "/api" + OPERATIONS + "Add/invoke-async", fullRequest(1, 1), null).status())
                .isEqualTo(202);
    }
}
```

- [ ] **Step 2: Run them and see them fail**

```bash
mvn -B verify -Dgpg.skip=true -pl aas.server/aas.server.core -am \
    -Dtest='org.eclipse.slm.aas.server.**' -Dsurefire.failIfNoSpecifiedTests=false \
    2>&1 | grep -E 'Tests run: [0-9]+, Failures: [0-9]+, Errors: [0-9]+, Skipped: [0-9]+$|BUILD'
```

Expected: a compilation error (`cannot find symbol` for the types and methods this task adds), `BUILD FAILURE`.

- [ ] **Step 3: Implement**

`aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/endpoint/AasEndpoint.java` (patch):

```diff
diff --git a/aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/endpoint/AasEndpoint.java b/aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/endpoint/AasEndpoint.java
index 841176a..8014dc3 100644
--- a/aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/endpoint/AasEndpoint.java
+++ b/aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/endpoint/AasEndpoint.java
@@ -67,6 +67,7 @@ public final class AasEndpoint {
     private final boolean shellRepository;
     private final ListErrorPolicy listErrorPolicy;
     private final URI externalBaseUrl;
+    private final AsyncOperations asyncOperations;
 
     private AasEndpoint(Builder builder) {
         this.basePath = builder.basePath;
@@ -78,6 +79,7 @@ public final class AasEndpoint {
         this.shellRepository = builder.shellRepository;
         this.listErrorPolicy = builder.listErrorPolicy;
         this.externalBaseUrl = builder.externalBaseUrl;
+        this.asyncOperations = builder.asyncOperations != null ? builder.asyncOperations : AsyncOperations.defaults();
     }
 
     /**
@@ -148,6 +150,11 @@ public final class AasEndpoint {
         return Optional.ofNullable(externalBaseUrl);
     }
 
+    /** How asynchronous operation calls run (see {@link Builder#asyncOperations}). */
+    public AsyncOperations asyncOperations() {
+        return asyncOperations;
+    }
+
     /**
      * The URL of the endpoint itself, e.g. {@code https://host/app/services/offerings/42/versions}.
      *
@@ -314,6 +321,7 @@ public final class AasEndpoint {
         private boolean shellRepository = true;
         private ListErrorPolicy listErrorPolicy = ListErrorPolicy.FAIL;
         private URI externalBaseUrl;
+        private AsyncOperations asyncOperations;
 
         private Builder(BasePath basePath) {
             this.basePath = basePath;
@@ -425,6 +433,15 @@ public final class AasEndpoint {
             return this;
         }
 
+        /**
+         * How asynchronous operation calls of {@code OperationProvider}s run: executor, default timeout, result TTL
+         * and the maximum number of executions; default {@link AsyncOperations#defaults()}.
+         */
+        public Builder asyncOperations(AsyncOperations asyncOperations) {
+            this.asyncOperations = Objects.requireNonNull(asyncOperations, "asyncOperations");
+            return this;
+        }
+
         /**
          * @throws IllegalStateException if no provider is registered, the AAS Service form is configured without
          *                               shell providers, or {@code shellRepository(false)} is set without an AAS
```

`aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/endpoint/AsyncOperations.java` (new, complete content):

```java
package org.eclipse.slm.aas.server.core.endpoint;

import java.time.Clock;
import java.time.Duration;
import java.util.Objects;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;

/**
 * How an endpoint runs asynchronous operation calls ({@code POST …/invoke-async[/$value]}): the SDK runs
 * {@code OperationProvider.invokeOperation} on {@link #executor()}, answers 202 with a {@code Location} to
 * {@code …/operation-status/{handleId}} and keeps the execution in memory until {@link #resultTtl()} after it
 * finished. Executions are local to the JVM: behind a load balancer the status requests must reach the same
 * instance.
 *
 * <ul>
 *   <li>{@link #executor()}: runs the calls; default a new virtual thread per call.</li>
 *   <li>{@link #defaultTimeout()}: for requests without {@code clientTimeoutDuration} (V3.1 and later require it;
 *   the SDK accepts its absence in every version); default 1 hour. When the timeout expires the call is
 *   interrupted and ends in {@code Timeout}.</li>
 *   <li>{@link #resultTtl()}: how long a finished execution can be queried; afterwards status and result answer
 *   404; default 10 minutes.</li>
 *   <li>{@link #maxOperations()}: how many executions (running or finished and not yet expired) the endpoint keeps;
 *   another {@code invoke-async} then answers 503; default 1000.</li>
 *   <li>{@link #clock()}: the clock of the expiry; for tests.</li>
 * </ul>
 */
public final class AsyncOperations {

    private final Executor executor;
    private final Duration defaultTimeout;
    private final Duration resultTtl;
    private final int maxOperations;
    private final Clock clock;

    private AsyncOperations(Builder builder) {
        this.executor = builder.executor != null ? builder.executor : Executors.newVirtualThreadPerTaskExecutor();
        this.defaultTimeout = builder.defaultTimeout;
        this.resultTtl = builder.resultTtl;
        this.maxOperations = builder.maxOperations;
        this.clock = builder.clock;
    }

    /** The defaults: virtual threads, 1 hour timeout, 10 minutes result TTL, 1000 executions. */
    public static AsyncOperations defaults() {
        return builder().build();
    }

    public static Builder builder() {
        return new Builder();
    }

    public Executor executor() {
        return executor;
    }

    public Duration defaultTimeout() {
        return defaultTimeout;
    }

    public Duration resultTtl() {
        return resultTtl;
    }

    public int maxOperations() {
        return maxOperations;
    }

    public Clock clock() {
        return clock;
    }

    @Override
    public String toString() {
        return "AsyncOperations{defaultTimeout=" + defaultTimeout + ", resultTtl=" + resultTtl + ", maxOperations="
                + maxOperations + "}";
    }

    /** Builder of {@link AsyncOperations}. */
    public static final class Builder {

        private Executor executor;
        private Duration defaultTimeout = Duration.ofHours(1);
        private Duration resultTtl = Duration.ofMinutes(10);
        private int maxOperations = 1000;
        private Clock clock = Clock.systemUTC();

        private Builder() {
        }

        /** The executor of the calls; it must run each task on its own thread (no caller-runs policy). */
        public Builder executor(Executor executor) {
            this.executor = Objects.requireNonNull(executor, "executor");
            return this;
        }

        public Builder defaultTimeout(Duration defaultTimeout) {
            this.defaultTimeout = positive(defaultTimeout, "defaultTimeout");
            return this;
        }

        public Builder resultTtl(Duration resultTtl) {
            this.resultTtl = positive(resultTtl, "resultTtl");
            return this;
        }

        public Builder maxOperations(int maxOperations) {
            if (maxOperations < 1) {
                throw new IllegalArgumentException("maxOperations must be at least 1, was " + maxOperations);
            }
            this.maxOperations = maxOperations;
            return this;
        }

        public Builder clock(Clock clock) {
            this.clock = Objects.requireNonNull(clock, "clock");
            return this;
        }

        public AsyncOperations build() {
            return new AsyncOperations(this);
        }

        private static Duration positive(Duration duration, String name) {
            Objects.requireNonNull(duration, name);
            if (duration.isNegative() || duration.isZero()) {
                throw new IllegalArgumentException(name + " must be positive, was " + duration);
            }
            return duration;
        }
    }
}
```

`aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/handler/AasEndpointHandler.java` (patch):

```diff
diff --git a/aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/handler/AasEndpointHandler.java b/aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/handler/AasEndpointHandler.java
index 14f149c..a334943 100644
--- a/aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/handler/AasEndpointHandler.java
+++ b/aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/handler/AasEndpointHandler.java
@@ -14,6 +14,7 @@ import org.eclipse.slm.aas.server.core.internal.handler.PathSegments;
 import org.eclipse.slm.aas.server.core.internal.handler.QueryParameters;
 import org.eclipse.slm.aas.server.core.internal.handler.ServiceReads;
 import org.eclipse.slm.aas.server.core.internal.handler.ShellReads;
+import org.eclipse.slm.aas.server.core.internal.handler.AsyncExecutions;
 import org.eclipse.slm.aas.server.core.internal.handler.AttachmentWrites;
 import org.eclipse.slm.aas.server.core.internal.handler.ConceptDescriptionWrites;
 import org.eclipse.slm.aas.server.core.internal.handler.OperationCalls;
@@ -38,6 +39,7 @@ import org.eclipse.slm.aas.server.core.internal.routing.SubmodelResolver;
 import java.util.HashSet;
 import java.util.Objects;
 import java.util.Set;
+import java.util.UUID;
 
 /**
  * Serves one {@link AasEndpoint} for any adapter: {@link #matches(String)} tells the adapter which requests belong
@@ -79,8 +81,9 @@ public final class AasEndpointHandler {
         this.submodelReads = new SubmodelReads(endpoint.apiVersion(), resolver, lister);
         this.submodelWrites = new SubmodelWrites(endpoint, resolver);
         this.attachmentWrites = new AttachmentWrites(resolver, submodelWrites);
-        this.operations = new Operations(new OperationCalls(resolver,
-                ValueOnlyMapper.forVersion(endpoint.apiVersion())));
+        var operationCalls = new OperationCalls(resolver, ValueOnlyMapper.forVersion(endpoint.apiVersion()));
+        this.operations = new Operations(operationCalls,
+                new AsyncExecutions(endpoint.asyncOperations(), () -> UUID.randomUUID().toString()));
         var shellResolver = new ShellResolver(endpoint.shellProviders());
         this.shellReads = new ShellReads(endpoint, shellResolver, shellLister,
                 new SubmodelReferences(endpoint.submodelProviders(), policy));
@@ -174,6 +177,14 @@ public final class AasEndpointHandler {
                 case SERIALIZATION -> serviceReads.serialization(query, request.header("Accept"), ctx);
                 case SHELLS, SHELL, ASSET_INFORMATION, THUMBNAIL, SUBMODEL_REFS -> shellReads.read(route, query, ctx);
                 case CONCEPT_DESCRIPTIONS, CONCEPT_DESCRIPTION -> conceptDescriptionReads.read(route, query, ctx);
+                case OPERATION_STATUS, OPERATION_RESULT -> {
+                    ModifierRules.parse(route, query, "GET");
+                    if (route.scope() != Route.Scope.REPOSITORY) {
+                        shellReads.requireReference(route, ctx);
+                    }
+                    yield route.kind() == RouteKind.OPERATION_STATUS ? operations.status(route, request, ctx)
+                            : operations.result(route, ctx);
+                }
                 default -> {
                     if (route.scope() != Route.Scope.REPOSITORY) {
                         // superpath: invalid modifiers are 400 before the shell is asked, then 404 unless the shell
@@ -186,6 +197,8 @@ public final class AasEndpointHandler {
             };
         } catch (AasServerException e) {
             return errors.of(e);
+        } catch (AsyncExecutions.CapacityExceededException e) {
+            return errors.unavailable(e.getMessage());
         } catch (Exception e) {
             // checked exceptions of providers too; Errors (OutOfMemoryError, ...) are left alone
             return errors.internalError(e);
@@ -226,6 +239,12 @@ public final class AasEndpointHandler {
                 }
                 yield operations.invoke(route, request, ctx);
             }
+            case INVOKE_ASYNC -> {
+                if (route.scope() != Route.Scope.REPOSITORY) {
+                    shellReads.requireReference(route, ctx);
+                }
+                yield operations.invokeAsync(route, request, ctx);
+            }
             default -> throw new NotImplementedException(route.describe(method) + " is not implemented by this"
                     + " server");
         };
```

`aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/error/ErrorResponses.java` (patch):

```diff
diff --git a/aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/error/ErrorResponses.java b/aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/error/ErrorResponses.java
index 2eb41ac..5c6f785 100644
--- a/aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/error/ErrorResponses.java
+++ b/aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/error/ErrorResponses.java
@@ -53,6 +53,14 @@ public final class ErrorResponses {
         return response;
     }
 
+    /**
+     * 503 Service Unavailable, e.g. when an endpoint keeps as many asynchronous executions as it may; outside the
+     * statuses of {@code AasServerException}, because a provider has no reason to answer it.
+     */
+    public AasResponse unavailable(String text) {
+        return response(503, "Error", text, null);
+    }
+
     /**
      * The answer for an unexpected exception: 500, {@code messageType} {@code Exception}, a text without internals
      * and a new correlation id, which is also logged with the exception.
```

`aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/handler/AsyncExecutions.java` (new, complete content):

```java
package org.eclipse.slm.aas.server.core.internal.handler;

import org.eclipse.digitaltwin.aas4j.v3.model.ExecutionState;
import org.eclipse.digitaltwin.aas4j.v3.model.MessageType;
import org.eclipse.digitaltwin.aas4j.v3.model.OperationResult;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultMessage;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultOperationResult;
import org.eclipse.slm.aas.server.core.endpoint.AsyncOperations;
import org.eclipse.slm.aas.server.core.error.AasServerException;
import org.eclipse.slm.aas.server.core.provider.IdShortPath;
import org.eclipse.slm.aas.server.core.provider.RequestContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.security.Principal;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

/**
 * The asynchronous executions of one endpoint, in memory. Each execution has a random UUID as handle id, is bound to
 * the submodel id and idShort path of its operation and to the name of the caller's principal (a status or result
 * request for another operation or by another principal is 404, like an unknown handle), and remembers whether it
 * was started with {@code $value} (its status then redirects to {@code operation-results/{id}/$value}).
 *
 * <p>States: {@code Initiated} until the executor starts the call, {@code Running} while it runs, then the state of
 * the normalized result, {@code Failed} if the call threw, or {@code Timeout} if the timeout expired first (the call
 * is then interrupted and its late result ignored). {@code Unknown} is never written. Finished executions are
 * removed {@link AsyncOperations#resultTtl()} after they finished, on the next access of the store.
 *
 * <p><b>Internal:</b> used by the server core; not part of the public API and may change without notice.
 */
public final class AsyncExecutions {

    private static final Logger LOG = LoggerFactory.getLogger(AsyncExecutions.class);

    /** One execution. */
    public static final class Execution {

        private final String handleId;
        private final String submodelId;
        private final IdShortPath path;
        private final String principal;
        private final boolean value;
        private volatile ExecutionState state = ExecutionState.INITIATED;
        private volatile OperationResult result;
        private volatile Instant finishedAt;

        private Execution(String handleId, String submodelId, IdShortPath path, String principal, boolean value) {
            this.handleId = handleId;
            this.submodelId = submodelId;
            this.path = path;
            this.principal = principal;
            this.value = value;
        }

        public String handleId() {
            return handleId;
        }

        /** Whether the call was started with {@code invoke-async/$value}. */
        public boolean value() {
            return value;
        }

        public ExecutionState state() {
            return state;
        }

        public boolean isFinished() {
            return finishedAt != null;
        }

        /** The final result, or while the call runs a result with the current state and {@code success: false}. */
        public OperationResult result() {
            var finished = result;
            return finished != null ? finished
                    : new DefaultOperationResult.Builder().executionState(state).success(false).build();
        }

        private synchronized void running() {
            if (finishedAt == null) {
                state = ExecutionState.RUNNING;
            }
        }

        private synchronized boolean finish(OperationResult finalResult, Instant now) {
            if (finishedAt != null) {
                return false;
            }
            result = finalResult;
            state = finalResult.getExecutionState();
            finishedAt = now;
            return true;
        }
    }

    private final AsyncOperations settings;
    private final Supplier<String> correlationIds;
    private final Map<String, Execution> executions = new ConcurrentHashMap<>();

    public AsyncExecutions(AsyncOperations settings, Supplier<String> correlationIds) {
        this.settings = settings;
        this.correlationIds = correlationIds;
    }

    /** Thrown by {@link #start} when the endpoint keeps {@link AsyncOperations#maxOperations()} executions. */
    public static final class CapacityExceededException extends RuntimeException {
        CapacityExceededException(int max) {
            super("This endpoint already keeps " + max + " asynchronous operation executions; try again later");
        }
    }

    /**
     * Starts {@code call} on the executor and returns the new execution.
     *
     * @param timeout the timeout of the call, or {@code null} for the configured default
     * @throws CapacityExceededException if the store is full
     */
    public Execution start(String submodelId, IdShortPath path, boolean value, Duration timeout, RequestContext ctx,
                           Supplier<OperationResult> call) {
        evictExpired();
        if (executions.size() >= settings.maxOperations()) {
            throw new CapacityExceededException(settings.maxOperations());
        }
        var execution = new Execution(UUID.randomUUID().toString(), submodelId, path, principalOf(ctx), value);
        executions.put(execution.handleId, execution);
        var task = new FutureTask<Void>(() -> run(execution, call), null);
        var effective = timeout != null ? timeout : settings.defaultTimeout();
        CompletableFuture.delayedExecutor(effective.toMillis(), TimeUnit.MILLISECONDS).execute(() -> {
            if (execution.finish(failed(ExecutionState.TIMEOUT, "The operation did not finish within " + effective,
                    null), now())) {
                task.cancel(true);
            }
        });
        try {
            settings.executor().execute(task);
        } catch (RuntimeException e) {
            executions.remove(execution.handleId);
            throw e;
        }
        return execution;
    }

    /**
     * The execution of the handle, if it exists, has not expired and belongs to this operation and caller.
     */
    public Optional<Execution> find(String handleId, String submodelId, IdShortPath path, RequestContext ctx) {
        evictExpired();
        return Optional.ofNullable(executions.get(handleId))
                .filter(e -> e.submodelId.equals(submodelId) && e.path.equals(path)
                        && Objects.equals(e.principal, principalOf(ctx)));
    }

    /** The number of executions kept (running or not yet expired). */
    public int size() {
        evictExpired();
        return executions.size();
    }

    private void run(Execution execution, Supplier<OperationResult> call) {
        execution.running();
        OperationResult result = null;
        try {
            result = OperationCalls.normalize(call.get());
        } catch (AasServerException e) {
            result = failed(ExecutionState.FAILED, e.getMessage(), null);
        } catch (RuntimeException e) {
            if (!execution.isFinished()) { // otherwise interrupted after the timeout
                var correlationId = correlationIds.get();
                LOG.error("Asynchronous operation call {} failed, correlation id {}", execution.handleId,
                        correlationId, e);
                result = failed(ExecutionState.FAILED, "Internal server error (correlation id " + correlationId
                        + ")", correlationId);
            }
        } finally {
            // an Error passes, but the execution still ends
            execution.finish(result != null ? result
                    : failed(ExecutionState.FAILED, "Internal server error", null), now());
        }
    }

    private OperationResult failed(ExecutionState state, String text, String correlationId) {
        return new DefaultOperationResult.Builder().executionState(state).success(false)
                .messages(List.of(new DefaultMessage.Builder().messageType(state == ExecutionState.TIMEOUT
                                ? MessageType.ERROR : MessageType.EXCEPTION)
                        .text(text).correlationId(correlationId).timestamp(now().toString()).build()))
                .build();
    }

    private void evictExpired() {
        var oldest = now().minus(settings.resultTtl());
        executions.values().removeIf(e -> e.finishedAt != null && e.finishedAt.isBefore(oldest));
    }

    private Instant now() {
        return settings.clock().instant();
    }

    private static String principalOf(RequestContext ctx) {
        return ctx.principal().map(Principal::getName).orElse(null);
    }
}
```

`aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/handler/OperationCalls.java` (patch):

```diff
diff --git a/aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/handler/OperationCalls.java b/aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/handler/OperationCalls.java
index 9491287..0e6414c 100644
--- a/aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/handler/OperationCalls.java
+++ b/aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/handler/OperationCalls.java
@@ -12,6 +12,7 @@ import org.eclipse.digitaltwin.aas4j.v3.model.SubmodelElement;
 import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultOperationRequest;
 import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultOperationResult;
 import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultOperationVariable;
+import org.eclipse.slm.aas.core.async.BaseOperationResult;
 import org.eclipse.slm.aas.core.async.ExecutionState;
 import org.eclipse.slm.aas.core.error.Message;
 import org.eclipse.slm.aas.core.json.AasJson;
@@ -138,6 +139,15 @@ public final class OperationCalls {
         }
     }
 
+    /** The JSON of a {@code BaseOperationResult} with the state of a running execution. */
+    public static byte[] writeStatus(org.eclipse.digitaltwin.aas4j.v3.model.ExecutionState state) {
+        try {
+            return VALUE_ONLY_JSON.writeValueAsBytes(new BaseOperationResult(List.of(), state(state), null));
+        } catch (IOException e) {
+            throw new IllegalStateException("Cannot write the BaseOperationResult", e);
+        }
+    }
+
     /** {@code clientTimeoutDuration} of the request as a {@link Duration}, or {@code null}. */
     public static Duration timeoutOf(OperationRequest request) {
         var timeout = request.getClientTimeoutDuration();
```

`aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/handler/Operations.java` (patch):

```diff
diff --git a/aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/handler/Operations.java b/aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/handler/Operations.java
index 7066c88..527a90e 100644
--- a/aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/handler/Operations.java
+++ b/aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/handler/Operations.java
@@ -1,5 +1,6 @@
 package org.eclipse.slm.aas.server.core.internal.handler;
 
+import org.eclipse.slm.aas.server.core.error.NotFoundException;
 import org.eclipse.slm.aas.server.core.http.AasRequest;
 import org.eclipse.slm.aas.server.core.http.AasResponse;
 import org.eclipse.slm.aas.server.core.internal.routing.Representation;
@@ -7,18 +8,29 @@ import org.eclipse.slm.aas.server.core.internal.routing.Route;
 import org.eclipse.slm.aas.server.core.provider.RequestContext;
 
 /**
- * {@code POST …/invoke} and {@code …/invoke/$value}: runs {@code OperationProvider.invokeOperation} on the request
- * thread and answers 200 with the normalized result. An exception of the provider is answered like any other (an
- * {@code AasServerException} with its status, anything else with 500).
+ * The operation calls of the Submodel Service: {@code POST …/invoke[/$value]} runs
+ * {@code OperationProvider.invokeOperation} on the request thread and answers 200 with the normalized result (an
+ * exception of the provider is answered like any other); {@code POST …/invoke-async[/$value]} starts it on the
+ * executor of {@link AsyncExecutions} and answers 202 with the {@code Location} of
+ * {@code …/operation-status/{handleId}} (503 if the store is full).
+ *
+ * <p>{@code GET …/operation-status/{handleId}} answers 200 with a {@code BaseOperationResult}
+ * ({@code Initiated} or {@code Running}) while the call runs, and 302 with the {@code Location} of
+ * {@code …/operation-results/{handleId}} ({@code /$value} if started with {@code $value}) and no body once it has
+ * finished, in every version. {@code GET …/operation-results/{handleId}[/$value]} answers 200 with the result in
+ * the requested form, while running with the current state and {@code success: false}. An unknown, expired or
+ * foreign handle is 404.
  *
  * <p><b>Internal:</b> used by the server core; not part of the public API and may change without notice.
  */
 public final class Operations {
 
     private final OperationCalls calls;
+    private final AsyncExecutions executions;
 
-    public Operations(OperationCalls calls) {
+    public Operations(OperationCalls calls, AsyncExecutions executions) {
         this.calls = calls;
+        this.executions = executions;
     }
 
     public AasResponse invoke(Route route, AasRequest request, RequestContext ctx) {
@@ -28,4 +40,38 @@ public final class Operations {
                 target.operation(), operationRequest, ctx));
         return AasResponse.json(200, calls.write(result, route.representation() == Representation.VALUE));
     }
+
+    public AasResponse invokeAsync(Route route, AasRequest request, RequestContext ctx) {
+        var target = calls.target(route, ctx);
+        var operationRequest = calls.read(route, request, target.operation());
+        var timeout = OperationCalls.timeoutOf(operationRequest);
+        var execution = executions.start(target.submodelId(), target.path(),
+                route.representation() == Representation.VALUE, timeout, ctx,
+                () -> target.provider().invokeOperation(target.submodelId(), target.path(), target.operation(),
+                        operationRequest, ctx));
+        return AasResponse.builder(202)
+                .header("Location", Locations.operationStatusUrl(ctx, request.rawPath(), execution.handleId()))
+                .build();
+    }
+
+    public AasResponse status(Route route, AasRequest request, RequestContext ctx) {
+        var execution = execution(route, ctx);
+        if (!execution.isFinished()) {
+            return AasResponse.json(200, OperationCalls.writeStatus(execution.state()));
+        }
+        return AasResponse.builder(302).header("Location", Locations.operationResultUrl(ctx, request.rawPath(),
+                execution.handleId(), execution.value())).build();
+    }
+
+    public AasResponse result(Route route, RequestContext ctx) {
+        var execution = execution(route, ctx);
+        return AasResponse.json(200, calls.write(execution.result(), route.representation() == Representation.VALUE));
+    }
+
+    private AsyncExecutions.Execution execution(Route route, RequestContext ctx) {
+        var target = calls.target(route, ctx);
+        return executions.find(route.handleId(), target.submodelId(), target.path(), ctx)
+                .orElseThrow(() -> new NotFoundException("No asynchronous execution '" + route.handleId()
+                        + "' of operation '" + target.path() + "' in submodel '" + target.submodelId() + "'"));
+    }
 }
```

- [ ] **Step 4: Run the tests**

```bash
mvn -B verify -Dgpg.skip=true -pl aas.server/aas.server.core -am \
    -Dtest='org.eclipse.slm.aas.server.**' -Dsurefire.failIfNoSpecifiedTests=false \
    2>&1 | grep -E 'Tests run: [0-9]+, Failures: [0-9]+, Errors: [0-9]+, Skipped: [0-9]+$|BUILD'
```

Expected: the last `Tests run` line is `Tests run: 227, Failures: 0, Errors: 0, Skipped: 0`, then `BUILD SUCCESS`.

- [ ] **Step 5: Commit**

```bash
git add aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/endpoint/AasEndpoint.java \
        aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/endpoint/AsyncOperations.java \
        aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/handler/AasEndpointHandler.java \
        aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/error/ErrorResponses.java \
        aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/handler/AsyncExecutions.java \
        aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/handler/OperationCalls.java \
        aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/handler/Operations.java \
        aas.server/aas.server.core/src/test/java/org/eclipse/slm/aas/server/core/handler/AsyncOperationHandlerTest.java
git commit -m "feat(server): Run asynchronous operation calls with status, results, timeouts and an in-memory store"
```

### Task 10: XML and AASX serialization

Decision 11. The AAS4J format modules become optional dependencies of `aas.server.core` (managed in the root `pom.xml`); `EnvironmentWriters` loads `XmlEnvironmentWriter`/`AasxEnvironmentWriter` by class name, so a server without the modules answers 501. `ServiceReads` negotiates the format and collects the files for AASX (absolute paths only). `AasEndpointHandlerTest` used `application/xml` to provoke 501; it now uses `text/plain`.

**Files:**
- Modify: `aas.server/aas.server.core/pom.xml`
- Modify: `aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/handler/ServiceReads.java`
- Modify: `aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/handler/ShellReads.java`
- Create: `aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/serialization/AasxEnvironmentWriter.java`
- Create: `aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/serialization/EnvironmentWriter.java`
- Create: `aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/serialization/EnvironmentWriters.java`
- Create: `aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/serialization/XmlEnvironmentWriter.java`
- Modify: `aas.server/aas.server.core/src/test/java/org/eclipse/slm/aas/server/core/handler/AasEndpointHandlerTest.java`
- Create: `aas.server/aas.server.core/src/test/java/org/eclipse/slm/aas/server/core/handler/SerializationFormatsTest.java`
- Create: `aas.server/aas.server.core/src/test/java/org/eclipse/slm/aas/server/core/internal/serialization/EnvironmentWritersTest.java`
- Modify: `pom.xml`

- [ ] **Step 1: Write the failing tests**

Apply the patches with `git apply` (or make the same edits by hand) and create the new files exactly as shown.

`aas.server/aas.server.core/src/test/java/org/eclipse/slm/aas/server/core/handler/AasEndpointHandlerTest.java` (patch):

```diff
diff --git a/aas.server/aas.server.core/src/test/java/org/eclipse/slm/aas/server/core/handler/AasEndpointHandlerTest.java b/aas.server/aas.server.core/src/test/java/org/eclipse/slm/aas/server/core/handler/AasEndpointHandlerTest.java
index fa92b1e..28b0460 100644
--- a/aas.server/aas.server.core/src/test/java/org/eclipse/slm/aas/server/core/handler/AasEndpointHandlerTest.java
+++ b/aas.server/aas.server.core/src/test/java/org/eclipse/slm/aas/server/core/handler/AasEndpointHandlerTest.java
@@ -494,7 +494,7 @@ class AasEndpointHandlerTest {
                 .hasSize(2);
         assertThat(get("/serialization?aasIds=" + IdEncoder.encode("urn:shell")).status()).isEqualTo(404);
         assertThat(handler.handle(AasRequest.of("GET", "/api/t1/serialization")
-                .withHeader("Accept", "application/asset-administration-shell-package+xml")).status()).isEqualTo(501);
+                .withHeader("Accept", "text/plain")).status()).isEqualTo(501);
         assertThat(handler.handle(AasRequest.of("GET", "/api/t1/serialization")
                 .withHeader("Accept", "application/json, text/plain")).status()).isEqualTo(200);
         assertThat(get("/serialization?includeConceptDescriptions=yes").status()).isEqualTo(400);
```

`aas.server/aas.server.core/src/test/java/org/eclipse/slm/aas/server/core/handler/SerializationFormatsTest.java` (new, complete content):

```java
package org.eclipse.slm.aas.server.core.handler;

import org.eclipse.slm.aas.core.attachment.Attachment;
import org.eclipse.slm.aas.core.id.IdEncoder;
import org.eclipse.slm.aas.core.version.ApiVersion;
import org.eclipse.slm.aas.server.core.endpoint.AasEndpoint;
import org.eclipse.slm.aas.server.core.http.AasRequest;
import org.eclipse.slm.aas.server.core.http.AasResponse;
import org.eclipse.slm.aas.server.core.provider.IdShortPath;
import org.eclipse.slm.aas.server.core.testing.MemoryProviders;
import org.eclipse.slm.aas.server.core.testing.TestShells;
import org.eclipse.slm.aas.server.core.testing.TestSubmodels;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.zip.ZipInputStream;

import static org.assertj.core.api.Assertions.assertThat;

class SerializationFormatsTest {

    private static final String ROBOT_ID = "urn:test:aas:1";

    private static AasEndpointHandler handler(ApiVersion version) {
        var shell = TestShells.shellWithThumbnail(ROBOT_ID, "Robot");
        shell.getAssetInformation().getDefaultThumbnail().setPath("/aasx/thumbnail.png");
        var shells = new MemoryProviders.Shells("urn:test:aas:", shell);
        shells.thumbnails.put(ROBOT_ID, Attachment.of(new byte[] {7, 7}, "image/png", "robot.png"));
        var submodels = new MemoryProviders.Attachments("urn:test:sm:", TestSubmodels.attachments());
        submodels.files.put("urn:test:sm:attachments/" + IdShortPath.parse("Manual"),
                Attachment.of("%PDF".getBytes(StandardCharsets.UTF_8), "application/pdf", "manual.pdf"));
        return AasEndpointHandler.of(AasEndpoint.builder("/api").apiVersion(version).shells(shells)
                .submodels(submodels).build());
    }

    private static AasResponse serialization(AasEndpointHandler handler, String accept) {
        return handler.handle(AasRequest.of("GET", "/api/serialization?aasIds=" + IdEncoder.encode(ROBOT_ID)
                + "&submodelIds=" + IdEncoder.encode("urn:test:sm:attachments")).withHeader("Accept", accept));
    }

    private static Map<String, byte[]> entries(byte[] zip) throws IOException {
        var entries = new HashMap<String, byte[]>();
        try (var in = new ZipInputStream(new ByteArrayInputStream(zip))) {
            for (var entry = in.getNextEntry(); entry != null; entry = in.getNextEntry()) {
                entries.put(entry.getName(), in.readAllBytes());
            }
        }
        return entries;
    }

    @Test
    void writesTheEnvironmentAsXml() {
        var response = serialization(handler(ApiVersion.V3_2), "application/xml");
        assertThat(response.status()).isEqualTo(200);
        assertThat(response.header(AasResponse.CONTENT_TYPE)).contains("application/xml");
        var xml = new String(response.bodyBytes(), StandardCharsets.UTF_8);
        assertThat(xml).contains("<aas:environment").contains("<aas:idShort>Robot</aas:idShort>")
                .contains("urn:test:sm:attachments");
    }

    @Test
    void packsTheEnvironmentWithFilesAndThumbnailsAsAasx() throws IOException {
        var v32 = serialization(handler(ApiVersion.V3_2), "application/aas+zip");
        assertThat(v32.status()).isEqualTo(200);
        assertThat(v32.header(AasResponse.CONTENT_TYPE)).contains("application/aas+zip");
        assertThat(v32.header("Content-Disposition")).hasValueSatisfying(v -> assertThat(v)
                .contains("environment.aasx"));
        var entries = entries(v32.bodyBytes());
        assertThat(entries).hasEntrySatisfying("docs/manual.pdf", content -> assertThat(content)
                .isEqualTo("%PDF".getBytes(StandardCharsets.UTF_8)));
        assertThat(entries).hasEntrySatisfying("aasx/thumbnail.png", content -> assertThat(content)
                .containsExactly(7, 7));
        assertThat(entries.keySet()).anyMatch(name -> name.endsWith(".xml") && name.startsWith("aasx/"));

        var v30 = serialization(handler(ApiVersion.V3_0), "application/asset-administration-shell-package+xml");
        assertThat(v30.status()).isEqualTo(200);
        assertThat(v30.header(AasResponse.CONTENT_TYPE))
                .contains("application/asset-administration-shell-package+xml");
    }

    @Test
    void negotiatesByTheFirstKnownMediaRange() {
        var handler = handler(ApiVersion.V3_2);
        assertThat(serialization(handler, "text/plain, application/xml;q=0.5, application/json").header(
                AasResponse.CONTENT_TYPE)).contains("application/xml");
        assertThat(serialization(handler, "*/*").header(AasResponse.CONTENT_TYPE)).contains("application/json");
        assertThat(serialization(handler, "text/plain").status()).isEqualTo(501);
    }
}
```

`aas.server/aas.server.core/src/test/java/org/eclipse/slm/aas/server/core/internal/serialization/EnvironmentWritersTest.java` (new, complete content):

```java
package org.eclipse.slm.aas.server.core.internal.serialization;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class EnvironmentWritersTest {

    @Test
    void loadsWritersOnlyIfTheirModuleIsPresent() {
        assertThat(EnvironmentWriters.xml()).containsInstanceOf(XmlEnvironmentWriter.class);
        assertThat(EnvironmentWriters.aasx()).containsInstanceOf(AasxEnvironmentWriter.class);
        assertThat(EnvironmentWriters.load("org.example.Missing", XmlEnvironmentWriter.class.getName())).isEmpty();
    }
}
```

- [ ] **Step 2: Run them and see them fail**

```bash
mvn -B verify -Dgpg.skip=true -pl aas.server/aas.server.core -am \
    -Dtest='org.eclipse.slm.aas.server.**' -Dsurefire.failIfNoSpecifiedTests=false \
    2>&1 | grep -E 'Tests run: [0-9]+, Failures: [0-9]+, Errors: [0-9]+, Skipped: [0-9]+$|BUILD'
```

Expected: a compilation error (`cannot find symbol` for the types and methods this task adds), `BUILD FAILURE`.

- [ ] **Step 3: Implement**

`aas.server/aas.server.core/pom.xml` (patch):

```diff
diff --git a/aas.server/aas.server.core/pom.xml b/aas.server/aas.server.core/pom.xml
index ad46cf0..d0acb9c 100644
--- a/aas.server/aas.server.core/pom.xml
+++ b/aas.server/aas.server.core/pom.xml
@@ -28,6 +28,18 @@
             <groupId>org.slf4j</groupId>
             <artifactId>slf4j-api</artifactId>
         </dependency>
+        <!-- GET /serialization as application/xml and as AASX package; optional: without them these formats answer
+             501. An application that wants them adds the two artifacts itself. -->
+        <dependency>
+            <groupId>org.eclipse.digitaltwin.aas4j</groupId>
+            <artifactId>aas4j-dataformat-xml</artifactId>
+            <optional>true</optional>
+        </dependency>
+        <dependency>
+            <groupId>org.eclipse.digitaltwin.aas4j</groupId>
+            <artifactId>aas4j-dataformat-aasx</artifactId>
+            <optional>true</optional>
+        </dependency>
     </dependencies>
 
     <build>
```

`aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/handler/ServiceReads.java` (patch):

```diff
diff --git a/aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/handler/ServiceReads.java b/aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/handler/ServiceReads.java
index 533bad7..2368f65 100644
--- a/aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/handler/ServiceReads.java
+++ b/aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/handler/ServiceReads.java
@@ -3,12 +3,15 @@ package org.eclipse.slm.aas.server.core.internal.handler;
 import org.eclipse.digitaltwin.aas4j.v3.model.AssetAdministrationShell;
 import org.eclipse.digitaltwin.aas4j.v3.model.ConceptDescription;
 import org.eclipse.digitaltwin.aas4j.v3.model.Environment;
+import org.eclipse.digitaltwin.aas4j.v3.model.File;
 import org.eclipse.digitaltwin.aas4j.v3.model.Submodel;
+import org.eclipse.digitaltwin.aas4j.v3.model.SubmodelElement;
 import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultEnvironment;
 import org.eclipse.slm.aas.core.description.ServiceDescription;
 import org.eclipse.slm.aas.core.id.IdEncoder;
 import org.eclipse.slm.aas.core.paging.Page;
 import org.eclipse.slm.aas.core.paging.PageRequest;
+import org.eclipse.slm.aas.core.serialization.SerializationFormat;
 import org.eclipse.slm.aas.server.core.internal.description.ServedProfiles;
 import org.eclipse.slm.aas.server.core.endpoint.AasEndpoint;
 import org.eclipse.slm.aas.server.core.error.BadRequestException;
@@ -16,6 +19,12 @@ import org.eclipse.slm.aas.server.core.error.NotFoundException;
 import org.eclipse.slm.aas.server.core.error.NotImplementedException;
 import org.eclipse.slm.aas.server.core.http.AasResponse;
 import org.eclipse.slm.aas.server.core.internal.json.AasServerJson;
+import org.eclipse.slm.aas.server.core.internal.model.ElementTree;
+import org.eclipse.slm.aas.server.core.internal.serialization.EnvironmentWriter;
+import org.eclipse.slm.aas.server.core.internal.serialization.EnvironmentWriters;
+import org.eclipse.slm.aas.server.core.provider.AttachmentProvider;
+import org.eclipse.slm.aas.server.core.provider.IdShortPath;
+import org.eclipse.slm.aas.server.core.provider.ThumbnailProvider;
 import org.eclipse.slm.aas.server.core.internal.routing.ConceptDescriptionLister;
 import org.eclipse.slm.aas.server.core.internal.routing.ShellLister;
 import org.eclipse.slm.aas.server.core.provider.ConceptDescriptionFilter;
@@ -27,6 +36,7 @@ import org.eclipse.slm.aas.server.core.internal.routing.SubmodelResolver;
 
 import java.util.ArrayList;
 import java.util.HashSet;
+import java.util.LinkedHashMap;
 import java.util.LinkedHashSet;
 import java.util.List;
 import java.util.Locale;
@@ -59,9 +69,21 @@ public final class ServiceReads {
         return AasResponse.json(200, json.write(description, ServiceDescription.class));
     }
 
+    /** The formats of {@code GET /serialization}. */
+    enum Format { JSON, XML, AASX }
+
     /**
-     * The JSON environment of the requested shells and submodels ({@code application/json} only; XML and AASX answer
-     * 501).
+     * The environment of the requested shells and submodels as JSON, XML ({@code application/xml}, with
+     * {@code aas4j-dataformat-xml}) or AASX package ({@code application/asset-administration-shell-package+xml} or
+     * {@code application/aas+zip}, with {@code aas4j-dataformat-aasx}; answered with the media type of the
+     * endpoint's version). The first media range of {@code Accept} that names a format decides (quality values are
+     * not weighed; {@code *}{@code /*} and none mean JSON); no known format, or a format whose module is missing, is
+     * 501.
+     *
+     * <p>An AASX package contains, besides the environment, the content of every {@code File} element with an
+     * absolute path value (e.g. {@code /aasx/files/manual.pdf}) whose provider is an {@code AttachmentProvider},
+     * and the default thumbnail (with such a path) of every shell whose provider is a {@code ThumbnailProvider},
+     * each under its path.
      *
      * <ul>
      *   <li>Without {@code aasIds} and {@code submodelIds}: every listable shell and submodel (all pages of all
@@ -80,10 +102,15 @@ public final class ServiceReads {
      * {@code submodelIdsOf} fails requests for given ids and follows the list error policy for everything.
      */
     public AasResponse serialization(Map<String, List<String>> query, List<String> accept, RequestContext ctx) {
-        if (!acceptsJson(accept)) {
-            throw new NotImplementedException("Serialization formats other than application/json are not"
-                    + " implemented by this server; requested: " + String.join(", ", accept));
-        }
+        var format = format(accept).orElseThrow(() -> new NotImplementedException("This server serializes as"
+                + " application/json, application/xml and AASX only; requested: " + String.join(", ", accept)));
+        var writer = switch (format) {
+            case JSON -> null;
+            case XML -> EnvironmentWriters.xml().orElseThrow(() -> new NotImplementedException(
+                    "Serialization as application/xml needs aas4j-dataformat-xml on the class path of the server"));
+            case AASX -> EnvironmentWriters.aasx().orElseThrow(() -> new NotImplementedException(
+                    "Serialization as AASX package needs aas4j-dataformat-aasx on the class path of the server"));
+        };
         var include = query.getOrDefault("includeConceptDescriptions", List.of("true"));
         if (include.size() != 1 || !(include.getFirst().equals("true") || include.getFirst().equals("false"))) {
             throw new BadRequestException("includeConceptDescriptions must be true or false");
@@ -127,7 +154,73 @@ public final class ServiceReads {
                 : List.<ConceptDescription>of();
         Environment environment = new DefaultEnvironment.Builder().assetAdministrationShells(environmentShells)
                 .submodels(submodels).conceptDescriptions(conceptDescriptions).build();
-        return AasResponse.json(200, json.write(environment, Environment.class));
+        return switch (format) {
+            case JSON -> AasResponse.json(200, json.write(environment, Environment.class));
+            case XML -> AasResponse.builder(200).header(AasResponse.CONTENT_TYPE, "application/xml")
+                    .body(writer.write(environment, List.of())).build();
+            case AASX -> AttachmentResponses.of(writer.write(environment, packagedFiles(environment, ctx)),
+                    SerializationFormat.AASX.mediaType(endpoint.apiVersion()), "environment.aasx");
+        };
+    }
+
+    /** The files of an AASX package: File contents of attachment providers and thumbnails of thumbnail providers. */
+    private List<EnvironmentWriter.PackagedFile> packagedFiles(Environment environment, RequestContext ctx) {
+        var files = new LinkedHashMap<String, EnvironmentWriter.PackagedFile>();
+        for (var shell : environment.getAssetAdministrationShells()) {
+            var thumbnail = shell.getAssetInformation() == null ? null
+                    : shell.getAssetInformation().getDefaultThumbnail();
+            if (thumbnail != null && isPackagePath(thumbnail.getPath())
+                    && shells.providerFor(shell.getId()).orElse(null) instanceof ThumbnailProvider thumbnails) {
+                thumbnails.getThumbnail(shell.getId(), ctx).ifPresent(content -> files.putIfAbsent(
+                        thumbnail.getPath(), new EnvironmentWriter.PackagedFile(thumbnail.getPath(),
+                                content.content())));
+            }
+        }
+        for (var submodel : environment.getSubmodels()) {
+            if (resolver.providerFor(submodel.getId()).orElse(null) instanceof AttachmentProvider attachments
+                    && submodel.getSubmodelElements() != null) {
+                for (var element : submodel.getSubmodelElements()) {
+                    if (element != null && element.getIdShort() != null) {
+                        collectFiles(submodel.getId(), topLevel(element), element, attachments, files, ctx);
+                    }
+                }
+            }
+        }
+        return List.copyOf(files.values());
+    }
+
+    private static IdShortPath topLevel(SubmodelElement element) {
+        return new IdShortPath(List.of(new IdShortPath.Key(element.getIdShort())));
+    }
+
+    private static void collectFiles(String submodelId, IdShortPath path, SubmodelElement element,
+                                     AttachmentProvider attachments,
+                                     Map<String, EnvironmentWriter.PackagedFile> files, RequestContext ctx) {
+        if (element instanceof File file && isPackagePath(file.getValue())) {
+            attachments.getAttachment(submodelId, path, file, ctx).ifPresent(content -> files.putIfAbsent(
+                    file.getValue(), new EnvironmentWriter.PackagedFile(file.getValue(), content.content())));
+        }
+        var children = ElementTree.children(element);
+        var list = ElementTree.isList(element);
+        for (var i = 0; i < children.size(); i++) {
+            var child = children.get(i);
+            if (child == null) {
+                continue;
+            }
+            if (list) {
+                collectFiles(submodelId, path.item(i), child, attachments, files, ctx);
+            } else if (child.getIdShort() != null) {
+                collectFiles(submodelId, path.child(child.getIdShort()), child, attachments, files, ctx);
+            }
+        }
+    }
+
+    /**
+     * A path inside a package: absolute, as AASX part names are ({@code /aasx/files/manual.pdf}); AAS4J cannot pack
+     * relative paths, and URIs ({@code https://…}) point outside the package.
+     */
+    private static boolean isPackagePath(String path) {
+        return path != null && path.startsWith("/") && !path.startsWith("//");
     }
 
     /**
@@ -153,20 +246,30 @@ public final class ServiceReads {
         }
     }
 
-    private static boolean acceptsJson(List<String> accept) {
+    /** The format of the first media range of {@code Accept} that names one; JSON without {@code Accept}. */
+    static java.util.Optional<Format> format(List<String> accept) {
         if (accept.isEmpty()) {
-            return true;
+            return java.util.Optional.of(Format.JSON);
         }
         for (var header : accept) {
             for (var range : header.split(",")) {
                 var type = range.split(";")[0].trim().toLowerCase(Locale.ROOT);
-                if (type.equals("application/json") || type.equals("*/*") || type.equals("application/*")
-                        || type.isEmpty()) {
-                    return true;
+                switch (type) {
+                    case "", "*/*", "application/*", "application/json" -> {
+                        return java.util.Optional.of(Format.JSON);
+                    }
+                    case "application/xml", "text/xml" -> {
+                        return java.util.Optional.of(Format.XML);
+                    }
+                    case "application/asset-administration-shell-package+xml", "application/aas+zip" -> {
+                        return java.util.Optional.of(Format.AASX);
+                    }
+                    default -> {
+                    }
                 }
             }
         }
-        return false;
+        return java.util.Optional.empty();
     }
 
     private static List<String> decodeAll(List<String> encoded, String name) {
```

`aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/handler/ShellReads.java` (patch):

```diff
diff --git a/aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/handler/ShellReads.java b/aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/handler/ShellReads.java
index 1cdacda..6967c2c 100644
--- a/aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/handler/ShellReads.java
+++ b/aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/handler/ShellReads.java
@@ -19,6 +19,7 @@ import org.eclipse.slm.aas.server.core.internal.routing.ShellLister;
 import org.eclipse.slm.aas.server.core.internal.routing.ShellResolver;
 import org.eclipse.slm.aas.server.core.internal.routing.SubmodelReferences;
 import org.eclipse.slm.aas.server.core.provider.RequestContext;
+import org.eclipse.slm.aas.server.core.provider.ShellProvider;
 import org.eclipse.slm.aas.server.core.provider.ThumbnailProvider;
 
 import java.util.List;
@@ -169,6 +170,11 @@ public final class ShellReads {
         return AasResponse.json(200, json.writePage(all.subList(start, end), next, Reference.class));
     }
 
+    /** The provider of a shell id, if any handles it. */
+    public Optional<ShellProvider> providerFor(String shellId) {
+        return resolver.providerFor(shellId);
+    }
+
     /** The merged submodel references of the shell (see {@link SubmodelReferences#of}). */
     public List<Reference> references(AssetAdministrationShell shell, RequestContext ctx) {
         return references.of(shell, ctx);
```

`aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/serialization/AasxEnvironmentWriter.java` (new, complete content):

```java
package org.eclipse.slm.aas.server.core.internal.serialization;

import org.eclipse.digitaltwin.aas4j.v3.dataformat.aasx.AASXSerializer;
import org.eclipse.digitaltwin.aas4j.v3.dataformat.aasx.InMemoryFile;
import org.eclipse.digitaltwin.aas4j.v3.dataformat.core.SerializationException;
import org.eclipse.digitaltwin.aas4j.v3.model.Environment;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.List;

/**
 * The AASX package of an environment with AAS4J's {@link AASXSerializer}: the environment as XML plus the given
 * files under their paths (AAS4J also marks the default thumbnail of the first shell). Loaded by
 * {@link EnvironmentWriters} only if {@code aas4j-dataformat-aasx} is on the class path.
 *
 * <p><b>Internal:</b> used by the server core; not part of the public API and may change without notice.
 */
public final class AasxEnvironmentWriter implements EnvironmentWriter {

    @Override
    public byte[] write(Environment environment, List<PackagedFile> files) {
        var out = new ByteArrayOutputStream();
        try {
            new AASXSerializer().write(environment,
                    files.stream().map(f -> new InMemoryFile(f.content(), f.path())).toList(), out);
        } catch (SerializationException | IOException e) {
            throw new IllegalStateException("Cannot write the environment as AASX package", e);
        }
        return out.toByteArray();
    }
}
```

`aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/serialization/EnvironmentWriter.java` (new, complete content):

```java
package org.eclipse.slm.aas.server.core.internal.serialization;

import org.eclipse.digitaltwin.aas4j.v3.model.Environment;

import java.util.List;

/**
 * Writes an environment in a format whose AAS4J module is optional ({@code aas4j-dataformat-xml},
 * {@code aas4j-dataformat-aasx}); obtained from {@link EnvironmentWriters}, which only loads an implementation if
 * its module is on the class path.
 *
 * <p><b>Internal:</b> used by the server core; not part of the public API and may change without notice.
 */
public interface EnvironmentWriter {

    /** A file of an AASX package: its path inside the package (the value of a File or a thumbnail) and content. */
    record PackagedFile(String path, byte[] content) {
    }

    /**
     * @param files the files to pack; ignored by formats without files
     */
    byte[] write(Environment environment, List<PackagedFile> files);
}
```

`aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/serialization/EnvironmentWriters.java` (new, complete content):

```java
package org.eclipse.slm.aas.server.core.internal.serialization;

import java.util.Optional;

/**
 * The writers of the optional formats of {@code GET /serialization}, if their AAS4J modules are on the class path.
 * The implementations are loaded by name, so that the server core runs without the modules.
 *
 * <p><b>Internal:</b> used by the server core; not part of the public API and may change without notice.
 */
public final class EnvironmentWriters {

    private static final Optional<EnvironmentWriter> XML = load(
            "org.eclipse.digitaltwin.aas4j.v3.dataformat.xml.XmlSerializer",
            "org.eclipse.slm.aas.server.core.internal.serialization.XmlEnvironmentWriter");
    private static final Optional<EnvironmentWriter> AASX = load(
            "org.eclipse.digitaltwin.aas4j.v3.dataformat.aasx.AASXSerializer",
            "org.eclipse.slm.aas.server.core.internal.serialization.AasxEnvironmentWriter");

    private EnvironmentWriters() {
    }

    /** The XML writer, or empty without {@code aas4j-dataformat-xml}. */
    public static Optional<EnvironmentWriter> xml() {
        return XML;
    }

    /** The AASX writer, or empty without {@code aas4j-dataformat-aasx}. */
    public static Optional<EnvironmentWriter> aasx() {
        return AASX;
    }

    /** The writer {@code writerClass} if {@code requiredClass} can be loaded, otherwise empty. */
    static Optional<EnvironmentWriter> load(String requiredClass, String writerClass) {
        var loader = EnvironmentWriters.class.getClassLoader();
        try {
            Class.forName(requiredClass, false, loader);
            return Optional.of((EnvironmentWriter) Class.forName(writerClass, true, loader)
                    .getDeclaredConstructor().newInstance());
        } catch (ClassNotFoundException | LinkageError e) {
            return Optional.empty();
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("Cannot create " + writerClass, e);
        }
    }
}
```

`aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/serialization/XmlEnvironmentWriter.java` (new, complete content):

```java
package org.eclipse.slm.aas.server.core.internal.serialization;

import org.eclipse.digitaltwin.aas4j.v3.dataformat.core.SerializationException;
import org.eclipse.digitaltwin.aas4j.v3.dataformat.xml.XmlSerializer;
import org.eclipse.digitaltwin.aas4j.v3.model.Environment;

import java.nio.charset.StandardCharsets;
import java.util.List;

/**
 * The XML environment ({@code application/xml}) with AAS4J's {@link XmlSerializer}. Loaded by
 * {@link EnvironmentWriters} only if {@code aas4j-dataformat-xml} is on the class path.
 *
 * <p><b>Internal:</b> used by the server core; not part of the public API and may change without notice.
 */
public final class XmlEnvironmentWriter implements EnvironmentWriter {

    private final XmlSerializer serializer = new XmlSerializer();

    @Override
    public byte[] write(Environment environment, List<PackagedFile> files) {
        try {
            return serializer.write(environment).getBytes(StandardCharsets.UTF_8);
        } catch (SerializationException e) {
            throw new IllegalStateException("Cannot write the environment as XML", e);
        }
    }
}
```

`pom.xml` (patch):

```diff
diff --git a/pom.xml b/pom.xml
index 09fd812..a888031 100644
--- a/pom.xml
+++ b/pom.xml
@@ -141,6 +141,11 @@
                 <artifactId>aas4j-dataformat-aasx</artifactId>
                 <version>${aas.aas4j.version}</version>
             </dependency>
+            <dependency>
+                <groupId>org.eclipse.digitaltwin.aas4j</groupId>
+                <artifactId>aas4j-dataformat-xml</artifactId>
+                <version>${aas.aas4j.version}</version>
+            </dependency>
             <dependency>
                 <groupId>org.eclipse.digitaltwin.aas4j</groupId>
                 <artifactId>aas4j-model</artifactId>
```

- [ ] **Step 4: Run the tests**

```bash
mvn -B verify -Dgpg.skip=true -pl aas.server/aas.server.core -am \
    -Dtest='org.eclipse.slm.aas.server.**' -Dsurefire.failIfNoSpecifiedTests=false \
    2>&1 | grep -E 'Tests run: [0-9]+, Failures: [0-9]+, Errors: [0-9]+, Skipped: [0-9]+$|BUILD'
```

Expected: the last `Tests run` line is `Tests run: 231, Failures: 0, Errors: 0, Skipped: 0`, then `BUILD SUCCESS`.

- [ ] **Step 5: Commit**

```bash
git add aas.server/aas.server.core/pom.xml \
        aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/handler/ServiceReads.java \
        aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/handler/ShellReads.java \
        aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/serialization/AasxEnvironmentWriter.java \
        aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/serialization/EnvironmentWriter.java \
        aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/serialization/EnvironmentWriters.java \
        aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/serialization/XmlEnvironmentWriter.java \
        aas.server/aas.server.core/src/test/java/org/eclipse/slm/aas/server/core/handler/AasEndpointHandlerTest.java \
        aas.server/aas.server.core/src/test/java/org/eclipse/slm/aas/server/core/handler/SerializationFormatsTest.java \
        aas.server/aas.server.core/src/test/java/org/eclipse/slm/aas/server/core/internal/serialization/EnvironmentWritersTest.java \
        pom.xml
git commit -m "feat(server): Serialize as XML and AASX package with optional AAS4J modules"
```

### Task 11: Full profiles in /description

Decision 12.

**Files:**
- Modify: `aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/description/ServedProfiles.java`
- Modify: `aas.server/aas.server.core/src/test/java/org/eclipse/slm/aas/server/core/internal/description/ServedProfilesTest.java`

- [ ] **Step 1: Write the failing tests**

Apply the patches with `git apply` (or make the same edits by hand) and create the new files exactly as shown.

`aas.server/aas.server.core/src/test/java/org/eclipse/slm/aas/server/core/internal/description/ServedProfilesTest.java` (patch):

```diff
diff --git a/aas.server/aas.server.core/src/test/java/org/eclipse/slm/aas/server/core/internal/description/ServedProfilesTest.java b/aas.server/aas.server.core/src/test/java/org/eclipse/slm/aas/server/core/internal/description/ServedProfilesTest.java
index 1480f90..7e0fff5 100644
--- a/aas.server/aas.server.core/src/test/java/org/eclipse/slm/aas/server/core/internal/description/ServedProfilesTest.java
+++ b/aas.server/aas.server.core/src/test/java/org/eclipse/slm/aas/server/core/internal/description/ServedProfilesTest.java
@@ -2,9 +2,11 @@ package org.eclipse.slm.aas.server.core.internal.description;
 
 import org.eclipse.slm.aas.core.profile.AasRepositoryProfile;
 import org.eclipse.slm.aas.core.profile.AasServiceProfile;
+import org.eclipse.slm.aas.core.profile.ConceptDescriptionRepositoryProfile;
 import org.eclipse.slm.aas.core.profile.SubmodelRepositoryProfile;
 import org.eclipse.slm.aas.core.version.ApiVersion;
 import org.eclipse.slm.aas.server.core.endpoint.AasEndpoint;
+import org.eclipse.slm.aas.server.core.testing.MemoryProviders;
 import org.eclipse.slm.aas.server.core.testing.TestProviders;
 import org.junit.jupiter.api.Test;
 import org.junit.jupiter.params.ParameterizedTest;
@@ -51,4 +53,37 @@ class ServedProfilesTest {
                 AasServiceProfile.of(ApiVersion.V3_2, "SSP-002").orElseThrow(),
                 SubmodelRepositoryProfile.of(ApiVersion.V3_2, "SSP-002").orElseThrow());
     }
+
+    @ParameterizedTest
+    @EnumSource(ApiVersion.class)
+    void fullProfilesAreAnnouncedOnlyIfEveryProviderHasEveryCapability(ApiVersion version) {
+        var full = new MemoryProviders.Full("urn:test:", (operation, request) -> null);
+        var shells = new MemoryProviders.Shells("urn:test:aas:");
+        var conceptDescriptions = new MemoryProviders.ConceptDescriptions("urn:test:cd:");
+        var endpoint = AasEndpoint.builder("/api").apiVersion(version).shells(shells).submodels(full)
+                .conceptDescriptions(conceptDescriptions).aasService("urn:test:aas:1").build();
+
+        assertThat(ServedProfiles.of(endpoint)).containsExactly(
+                AasRepositoryProfile.of(version, "SSP-001").orElseThrow(),
+                AasServiceProfile.of(version, "SSP-001").orElseThrow(),
+                SubmodelRepositoryProfile.of(version, "SSP-001").orElseThrow(),
+                ConceptDescriptionRepositoryProfile.of(version, "SSP-001").orElseThrow());
+
+        var withoutOperations = AasEndpoint.builder("/api").apiVersion(version).shells(shells)
+                .submodels(new MemoryProviders.Attachments("urn:test:")).build();
+        assertThat(ServedProfiles.of(withoutOperations)).containsExactly(
+                AasRepositoryProfile.of(version, "SSP-002").orElseThrow(),
+                SubmodelRepositoryProfile.of(version, "SSP-002").orElseThrow());
+
+        var mixed = AasEndpoint.builder("/api").apiVersion(version).shells(shells, new TestProviders.FixedShells())
+                .submodels(full, new TestProviders.Fixed())
+                .conceptDescriptions(conceptDescriptions, new TestProviders.FixedConceptDescriptions()).build();
+        assertThat(ServedProfiles.of(mixed)).containsExactly(
+                AasRepositoryProfile.of(version, "SSP-002").orElseThrow(),
+                SubmodelRepositoryProfile.of(version, "SSP-002").orElseThrow());
+
+        var shellsOnly = AasEndpoint.builder("/api").apiVersion(version).shells(shells).build();
+        assertThat(ServedProfiles.of(shellsOnly)).containsExactly(
+                AasRepositoryProfile.of(version, "SSP-001").orElseThrow());
+    }
 }
```

- [ ] **Step 2: Run them and see them fail**

```bash
mvn -B verify -Dgpg.skip=true -pl aas.server/aas.server.core -am \
    -Dtest='org.eclipse.slm.aas.server.**' -Dsurefire.failIfNoSpecifiedTests=false \
    2>&1 | grep -E 'Tests run: [0-9]+, Failures: [0-9]+, Errors: [0-9]+, Skipped: [0-9]+$|BUILD'
```

Expected: the new parameterized test fails (only SSP-002 is announced), `BUILD FAILURE`.

- [ ] **Step 3: Implement**

`aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/description/ServedProfiles.java` (patch):

```diff
diff --git a/aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/description/ServedProfiles.java b/aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/description/ServedProfiles.java
index bd4fdde..abcdd3f 100644
--- a/aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/description/ServedProfiles.java
+++ b/aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/description/ServedProfiles.java
@@ -2,34 +2,43 @@ package org.eclipse.slm.aas.server.core.internal.description;
 
 import org.eclipse.slm.aas.core.profile.AasRepositoryProfile;
 import org.eclipse.slm.aas.core.profile.AasServiceProfile;
+import org.eclipse.slm.aas.core.profile.ConceptDescriptionRepositoryProfile;
 import org.eclipse.slm.aas.core.profile.ServiceProfile;
 import org.eclipse.slm.aas.core.profile.SubmodelRepositoryProfile;
 import org.eclipse.slm.aas.server.core.endpoint.AasEndpoint;
+import org.eclipse.slm.aas.server.core.provider.AttachmentProvider;
+import org.eclipse.slm.aas.server.core.provider.OperationProvider;
+import org.eclipse.slm.aas.server.core.provider.ThumbnailProvider;
+import org.eclipse.slm.aas.server.core.provider.WritableConceptDescriptionProvider;
+import org.eclipse.slm.aas.server.core.provider.WritableShellProvider;
+import org.eclipse.slm.aas.server.core.provider.WritableSubmodelProvider;
 
 import java.util.ArrayList;
 import java.util.List;
 
 /**
- * The profiles an endpoint announces in {@code GET /description}: the read profiles of the APIs it serves, of its
- * API version.
+ * The profiles an endpoint announces in {@code GET /description}, of its API version. An API is announced with its
+ * Full profile (SSP-001) only if <b>every</b> provider behind it has all the capabilities the profile needs;
+ * otherwise with its Read profile (SSP-002), because a client that detects profiles must not expect writes that
+ * answer 501 for some ids.
  *
  * <ul>
- *   <li>Shell providers (unless {@code shellRepository(false)}): AAS Repository Read ({@code AssetAdministrationShellRepositoryServiceSpecification/SSP-002}),
- *   which includes the superpaths {@code /shells/{aasId}/submodels/{smId}/…}.</li>
- *   <li>The AAS Service form: AAS Service Read ({@code AssetAdministrationShellServiceSpecification/SSP-002}).</li>
- *   <li>Submodel providers: Submodel Repository Read ({@code SubmodelRepositoryServiceSpecification/SSP-002}). The
- *   Read Template profile (SSP-004) is a subset but describes a repository of submodel templates, so it is not
+ *   <li>Submodel Repository (submodel providers): Full if every submodel provider is a
+ *   {@code WritableSubmodelProvider}, {@code OperationProvider} and {@code AttachmentProvider}; otherwise Read.
+ *   The Read Template profile (SSP-004) is a subset but describes a repository of submodel templates, so it is not
  *   announced.</li>
- *   <li>Concept description providers: nothing. The Concept Description Repository has no read profile, only Full
- *   (SSP-001, with POST, PUT and DELETE), Query and Signature; Full needs the write capability of phase 4. A client
- *   that detects profiles therefore takes the API version from the other announced profiles and is unrestricted.</li>
+ *   <li>AAS Repository (shell providers, unless {@code shellRepository(false)}) and AAS Service (its form
+ *   {@code /aas}): Full if every shell provider is a {@code WritableShellProvider} and {@code ThumbnailProvider}
+ *   and the submodel side is Full too (or has no providers), since both profiles contain the superpaths;
+ *   otherwise Read.</li>
+ *   <li>Concept Description Repository (concept description providers): Full if every provider is a
+ *   {@code WritableConceptDescriptionProvider}; otherwise nothing, since the API has no read profile. A client that
+ *   detects profiles then takes the API version from the other announced profiles and is unrestricted.</li>
  * </ul>
  *
- * <p>Announced although not every operation is served: in V3.2 the read profiles of both repositories contain
- * {@code GET /shells/$recent-changes} and {@code GET /submodels/$recent-changes} and the parameters
- * {@code createdFrom}/{@code updatedFrom} (IDTA YAML on GitHub); a virtual repository has no change history, so they
- * answer 501. The thumbnail of a shell and the attachment of a {@code File} element answer 501 until the providers
- * of phase 4. Everything else of the profiles is served, and clients detect the profiles by their URIs.
+ * <p>Announced although not every operation is served: in V3.2 the profiles of the repositories contain
+ * {@code GET …/$recent-changes} and the parameters {@code createdFrom}/{@code updatedFrom}; a virtual repository has
+ * no change history, so they answer 501. Everything else of the announced profiles is served.
  *
  * <p><b>Internal:</b> used by the server core; not part of the public API and may change without notice.
  */
@@ -38,18 +47,30 @@ public final class ServedProfiles {
     private ServedProfiles() {
     }
 
-    /** The profiles the endpoint serves, in the order AAS Repository, AAS Service, Submodel Repository. */
+    /**
+     * The profiles the endpoint serves, in the order AAS Repository, AAS Service, Submodel Repository, Concept
+     * Description Repository.
+     */
     public static List<ServiceProfile> of(AasEndpoint endpoint) {
         var version = endpoint.apiVersion();
+        var submodelsFull = all(endpoint.submodelProviders(), WritableSubmodelProvider.class, OperationProvider.class,
+                AttachmentProvider.class);
+        var shellsFull = all(endpoint.shellProviders(), WritableShellProvider.class, ThumbnailProvider.class)
+                && (endpoint.submodelProviders().isEmpty() || submodelsFull);
+        var shellProfile = shellsFull ? "SSP-001" : "SSP-002";
         var profiles = new ArrayList<ServiceProfile>();
         if (endpoint.servesShellRepository()) {
-            profiles.add(AasRepositoryProfile.of(version, "SSP-002").orElseThrow());
+            profiles.add(AasRepositoryProfile.of(version, shellProfile).orElseThrow());
         }
         if (endpoint.hasAasService()) {
-            profiles.add(AasServiceProfile.of(version, "SSP-002").orElseThrow());
+            profiles.add(AasServiceProfile.of(version, shellProfile).orElseThrow());
         }
         if (!endpoint.submodelProviders().isEmpty()) {
-            profiles.add(SubmodelRepositoryProfile.of(version, "SSP-002").orElseThrow());
+            profiles.add(SubmodelRepositoryProfile.of(version, submodelsFull ? "SSP-001" : "SSP-002").orElseThrow());
+        }
+        if (!endpoint.conceptDescriptionProviders().isEmpty()
+                && all(endpoint.conceptDescriptionProviders(), WritableConceptDescriptionProvider.class)) {
+            profiles.add(ConceptDescriptionRepositoryProfile.of(version, "SSP-001").orElseThrow());
         }
         return List.copyOf(profiles);
     }
@@ -58,4 +79,19 @@ public final class ServedProfiles {
     public static List<String> uris(AasEndpoint endpoint) {
         return of(endpoint).stream().map(ServiceProfile::uri).toList();
     }
+
+    /** Whether there are providers and every one is an instance of every capability. */
+    private static boolean all(List<?> providers, Class<?>... capabilities) {
+        if (providers.isEmpty()) {
+            return false;
+        }
+        for (var provider : providers) {
+            for (var capability : capabilities) {
+                if (!capability.isInstance(provider)) {
+                    return false;
+                }
+            }
+        }
+        return true;
+    }
 }
```

- [ ] **Step 4: Run the tests**

```bash
mvn -B verify -Dgpg.skip=true -pl aas.server/aas.server.core -am \
    -Dtest='org.eclipse.slm.aas.server.**' -Dsurefire.failIfNoSpecifiedTests=false \
    2>&1 | grep -E 'Tests run: [0-9]+, Failures: [0-9]+, Errors: [0-9]+, Skipped: [0-9]+$|BUILD'
```

Expected: the last `Tests run` line is `Tests run: 234, Failures: 0, Errors: 0, Skipped: 0`, then `BUILD SUCCESS`.

- [ ] **Step 5: Commit**

```bash
git add aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/description/ServedProfiles.java \
        aas.server/aas.server.core/src/test/java/org/eclipse/slm/aas/server/core/internal/description/ServedProfilesTest.java
git commit -m "feat(server): Announce the Full profiles when every provider of an API has its capabilities"
```
