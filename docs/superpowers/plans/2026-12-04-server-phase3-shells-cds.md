# Server Redesign Phase 3: Shells and Concept Descriptions (read) — Implementation Plan, Part A

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

This plan has two files. **Part A** (this file) has the context, the decisions, the route table, the cursor semantics and Tasks 1 – 7 (`aas.core` profile fix and `aas.server.core`). **Part B** (`2026-12-04-server-phase3-shells-cds-part-b.md`) has Tasks 8 – 11 (`aas.server.spring` fixtures and contract tests, BaSyx comparison, spec notes, final verification). Execute Part A first. Every task names all files it touches; new files are shown complete, changed files as a `git` patch (apply with `git apply`, or make the same edits by hand: the patches are exact).

**Goal:** Extend the server of phase 2 with read access to shells and concept descriptions: the AAS Repository read profile (SSP-002) with `$reference`, asset information, thumbnail, submodel references and the superpaths `/shells/{aasId}/submodels/{smId}/…`; the AAS Service form `/aas` (SSP-002); the Concept Description Repository reads; `/serialization` with shells and concept descriptions; for API versions V3.0, V3.1 and V3.2. Writes stay 501 until phase 4.

**Architecture:** Three new provider SPIs in `org.eclipse.slm.aas.server.core.provider` (`ShellProvider`, `TypedShellProvider<K>`, `ConceptDescriptionProvider`, with the final-class filters `ShellFilter` and `ConceptDescriptionFilter`). `AasEndpoint` registers them and the AAS Service form and builds their URLs. The internal router learns the new API roots, claims each only if the endpoint serves it, and the handler dispatches to new internal reads (`ShellReads`, `ConceptDescriptionReads`) that reuse the phase 2 machinery: a generic `MergedLister` (extracted from `SubmodelLister`) for all three lists, the composite cursor, the offset cursor, the error mapping and the submodel reads for the superpaths. A shell's submodel references are always the merge of its own references and the ids that submodel providers contribute through `submodelIdsOf` (`SubmodelReferences`).

**Tech Stack:** as in phase 2: Java 21, Maven, aas4j 2.0.2 (through `aas.core`), Jackson 2, SLF4J; Spring Framework 7.1 / Spring Boot 4.2 for the adapter tests; JUnit 5, AssertJ, Testcontainers with BaSyx `2.0.0-milestone-15` (`aas.test`).

**Spec:** `docs/superpowers/specs/2026-12-04-aas-server-redesign-design.md` (§3.1 providers, §3.2 routing, §3.3 request handling, §3.5 endpoint and URLs, §5 phase 3). Background: `docs/superpowers/specs/2026-12-03-aas-clients-redesign-design.md` (§3.14 profiles). Previous phase: `docs/superpowers/plans/2026-12-04-server-phase2-core-submodels.md` and `…-part-b.md`.

---

## Context for the engineer

### Repository and conventions

- Repo root: `/home/operation/Development/aas-sdk`; root `pom.xml` (groupId `org.eclipse.slm`, version `1.1.0-SNAPSHOT`). The server modules are `aas.server/aas.server.core` (plain Java, no Spring) and `aas.server/aas.server.spring` (adapter). Java packages: `org.eclipse.slm.aas.server.core.{provider,endpoint,error,http,handler}` are the public SPI and API; `org.eclipse.slm.aas.server.core.internal.*` is internal (every type there says so in its javadoc).
- Work on the branch `feature/server-phase3` that contains this plan (create it from `main` if it does not exist: `git switch -c feature/server-phase3`). Stay on it.
- **Commit messages must not contain any AI or co-author attribution** (no `Co-Authored-By`, no `Claude-Session`, no "Generated with", no session links). This applies to every commit of this plan, whatever a tool suggests, and must be repeated to any subagent that commits.
- The working tree may contain untracked files that are not part of this work: `.claude/` and `docs/superpowers/plans/2026-09-17-aas-operation-invoke.md`. Never commit them. Stage with explicit paths (the commit steps list them); never `git add -A` or `git add .`.
- **Maven.** Every run needs `-Dgpg.skip=true`. Use `verify`, never `install`. `~/.m2` may contain stale `org.eclipse.slm:*:1.1.0-SNAPSHOT` jars: never build a module with `-pl` unless `-am` is given as well. The task commands use `-pl … -am` and restrict the tests with `-Dtest=…` (upstream modules compile but run no tests; the reported `Tests run` total is that of the named module). Task 11 runs the full build (about 4:30 min, needs Docker).
- Commit style: `fix(core): …`, `feat(server): …`, `test(spring): …`, `docs(server): …`.
- Code style as in phase 2: 4 spaces, lines ≤ 120 characters, `var` where the type is obvious, javadoc on every public type of the SPI. Public value types of the SPI are **final classes with builders and `with…` copies, not records** (they must be able to grow without breaking callers); internal types may be records.

### Verified facts (checked 2026-12-04)

**Baseline** (`main` = `bc914f2`, `mvn -B clean verify -Dgpg.skip=true`): BUILD SUCCESS in 4:00 min, Tests run 1183, skipped 1. Per module: `aas.core` 359, `aas.clients.core` 171, `aas.test` 1 (skipped), `aas.clients.discovery` 38, `…shell-registry` 79, `…submodel-registry` 47, `…submodel-service` 76, `…shell-service` 34, `…submodel-repository` 39, `…shell-repository` 30, `…aasx-file` 40, `…concept-description-repository` 37, `aas.model` 1, `aas.repositories` 12, `aas.server.core` 140, `aas.server.spring` 79; BOM consumer check Passed 1.

**Dry run of this plan.** Every file of Tasks 1 – 10 was written exactly as shown here into a throwaway worktree of `bc914f2` (branch `dry/server-phase3`), one commit per task, and each task's command was run on that task's state with the expected result given in the task. The final tree was built with `mvn -B clean verify -Dgpg.skip=true`: BUILD SUCCESS, 1263 tests, skipped 1 (Task 11). The plan files were then checked mechanically: applying every new-file block and patch of Tasks 1 – 10, in order, onto `bc914f2` gives a tree identical to the dry-run branch.

**The reference specifications** are the IDTA OpenAPI files on GitHub (`github.com/admin-shell-io/aas-specs-api`: branch `main` = V3.2, branch `IDTA-01002-3-1-4_final` = V3.1; V3.0 from the V3.0.x SwaggerHub files the clients already use). Facts this plan relies on:

- **AAS Repository SSP-002 (Read)**, V3.0/V3.1/V3.2: `GET /shells` (`assetIds`, `idShort`, `limit`, `cursor`), `GET /shells/$reference`, `GET /shells/{aasId}`, `GET /shells/{aasId}/$reference`, `GET …/asset-information`, `GET …/asset-information/thumbnail`, `GET …/submodel-refs` (`limit`, `cursor`), every GET below `…/submodels/{smId}` (including `attachment`), `GET /serialization`, `GET /description`. **V3.2 Read additionally has `GET /shells/$recent-changes`** and the parameters `createdFrom`/`updatedFrom` on `/shells`, `/shells/$reference` and `$recent-changes`. The `aas.core` table `AasRepositoryProfile.SSP_002_V3_2` lacked `$recent-changes`; Task 1 fixes it. The AAS Service and Concept Description tables of `aas.core` match the YAML.
- **Methods of the full profiles** (for 405 vs 501): `/shells` GET, POST; `/shells/{id}` GET, PUT, DELETE; `/aas` GET, PUT (no DELETE); `asset-information` GET, PUT; `thumbnail` GET, PUT, DELETE; `submodel-refs` GET, POST; `submodel-refs/{smId}` DELETE; below `…/submodels/{smId}` the same methods as the standalone Submodel Service, but no nested `$signed`/`$history`. V3.2 only: `GET /shells/{id}/$signed` (SSP-004), `GET /shells/{id}/$history` (SSP-006). V3.1+: `POST /query/shells` (SSP-003).
- **Nested modifiers differ between the two YAMLs**: AAS Repository — submodel `$reference` without `level`, elements `$value` with `level` only, elements `$path` with `level` and `extent`, element `$reference` with `level`; AAS Service — submodel `$reference` with `level`, element `$value` with `level` only, element `$reference` without modifiers. The server accepts the union on superpaths (see Decisions).
- **Concept Description Repository**: SSP-001 Full (`GET`/`POST /concept-descriptions` with `idShort`, `isCaseOf`, `dataSpecificationRef`, V3.2 also `createdFrom`/`updatedFrom`; `GET`/`PUT`/`DELETE /concept-descriptions/{cdId}`; `/serialization`; V3.2 `$recent-changes`), SSP-002 Query, SSP-003 Signature (`GET …/{cdId}/$signed`). **There is no read profile.**
- **Query parameter encodings**: `assetIds` is repeated, each value the Base64URL of one `SpecificAssetId` JSON object (since V3.0.1; the original V3.0 SwaggerHub example showed a raw JSON array). `isCaseOf` and `dataSpecificationRef` are the Base64URL of a `Reference` JSON. The SDK clients send exactly that (`IdEncoder.encodeSpecificAssetId`, `IdEncoder.encodeReference`).

**SDK clients** (used by the contract tests):

- `AasRepositoryClient.shell(id)` returns an `AasServiceClient` bound to `/shells/{id}` with the repository profile's `shellProfile()`; `AasServiceClient.submodel(id)` returns a bound `SubmodelServiceClient`. `AasServiceClient.builder(url)` targets `{url}/aas`.
- `ProfileResolver.detect` falls back when the description lists no profile the client knows: `DetectionFallback.ALLOW_ALL_WITH_WARNING` → unrestricted **with the latest API version unless `apiVersion(...)` is configured**; `DetectionFallback.FAIL` → `ProfileDetectionException`.

**BaSyx `2.0.0-milestone-15` aas-environment** (probed with a throwaway container and in Task 9):

- `/description` reports the V3.0 AAS Repository SSP-001/002, Submodel Repository SSP-001…004 and `ConceptDescriptionServiceSpecification/SSP-001`.
- Comparable (200, same JSON after the normalisation of `BasyxComparisonTest`): `GET /shells/{id}`, `…/asset-information`, `…/submodel-refs`, `/shells?idShort=`, `/shells?assetIds=` (Base64URL object; `globalAssetId` works), the concept description by id, `/concept-descriptions` with `idShort`, `isCaseOf`, `dataSpecificationRef`, `limit`. `level=core` on a shell is ignored. BaSyx cursors are the Base64URL of the last id; BaSyx returns a cursor with every full page, even the last.
- Not comparable: `/shells/{id}/$reference` 404 (Spring default body); `/shells/$reference` and `/shells/$recent-changes` 400; thumbnail 404 even with a `defaultThumbnail` (FileDoesNotExist); superpaths 404; `DELETE /shells` 405.
- `/serialization` needs an explicit `Accept: application/json` (otherwise 400/500); without ids it is 400; with `aasIds` only it returns those shells and no submodels; it never includes concept descriptions, even with `includeConceptDescriptions=true`; an unknown `aasId` is 404.

### Decisions

1. **Provider SPI** (`org.eclipse.slm.aas.server.core.provider`):
   - `ShellProvider`: `boolean handles(String shellId)`; `Optional<AssetAdministrationShell> getShell(String shellId, RequestContext ctx)`; `default Page<AssetAdministrationShell> listShells(ShellFilter filter, PageRequest page, RequestContext ctx)` (empty; the spec sketch had it abstract — a default like `listSubmodels`, because a shell source need not be listable); `default Set<FilterParameter> supportedFilters()` (empty).
   - `TypedShellProvider<K>`: like `TypedSubmodelProvider` — constructor with the id prefix; `shellId(K)`, `Optional<K> key(String)`, `handles` (prefix plus parsable key), final `getShell` → `generate(K key, RequestContext ctx)`; abstract `parseKey(String)`, `formatKey(K)`, `generate`.
   - `ConceptDescriptionProvider`: `handles`, `getConceptDescription(String, RequestContext)`, `default listConceptDescriptions(ConceptDescriptionFilter, PageRequest, RequestContext)` (empty), `default supportedFilters()`.
   - `FilterParameter` gains `ASSET_IDS`, `IS_CASE_OF`, `DATA_SPECIFICATION_REF`.
   - `ShellFilter` (final class, builder, `with…`): `List<SpecificAssetId> assetIds()` (the aas4j type, no own record), `String idShort()`, `isEmpty()`, `matches(shell)`. The name `globalAssetId` (`ShellFilter.GLOBAL_ASSET_ID`) matches `assetInformation.globalAssetId`; any other name matches a `specificAssetIds` entry with the same name and value; all given asset ids and the idShort must match (AND).
   - `ConceptDescriptionFilter` (final class, builder, `with…`): `idShort`, `Reference isCaseOf`, `Reference dataSpecificationRef`, `matches(cd)`: idShort equal; some `isCaseOf` entry is the same reference; some `embeddedDataSpecifications[].dataSpecification` is the same reference. `sameReference(a, b)`: same type and the same keys (type and value, in order); `referredSemanticId` is ignored.
2. **AAS Service form.** The spec's `aasServiceForm(boolean)` becomes `AasEndpoint.Builder.aasService(String shellId)` and `aasService(Function<RequestContext, String> shellId)`. A flag cannot say which shell `/aas` serves; SLM's resource-types endpoint uses a fixed id (as the old `AbstractAasService(aasId)` did); the function derives it from base-path variables (e.g. one shell per tenant). The shell comes from the shell providers: `build()` fails without a shell provider; a blank fixed id is an `IllegalArgumentException`; a function result that is `null` or blank is a 404 for that request. The form is additive: the same endpoint may also serve `/shells`, `/submodels` and `/concept-descriptions`.
3. **Claims.** `AasEndpointHandler.matches` claims `shells` only with shell providers, `aas` only with the AAS Service form, `concept-descriptions` only with concept description providers, `submodels` only with submodel providers, and `query/<x>` only if `<x>` is served; `description` and `serialization` always. Unclaimed paths fall through to the application (the Spring test app keeps an application controller at `/multi/shells`). Overlap detection (`AasEndpoint.conflictsWith` → `BasePath.conflictsWith(…, RouteParser::isApiRoot)`) is static and knows all roots, so `/api` and `/api/shells` conflict even if `/api` serves no shells.
4. **Submodel references of a shell** (`SubmodelReferences`): the shell's own `submodels` in their order, then for every submodel provider in registration order a `ModelReference` with one `Submodel` key per id from `submodelIdsOf(shellId, ctx)`; duplicates (by the value of a first key of type `Submodel`) are dropped, blank ids ignored. Used for `GET /shells/{id}`, every shell of `GET /shells` and `/serialization`, `/submodel-refs`, and the superpath check (`contains`, which stops at the first match and asks no further provider). A throwing `submodelIdsOf` fails the request (`ListErrorPolicy.FAIL`) or is skipped with a warning (`SKIP_AND_LOG`).
5. **Superpaths** (`/shells/{aasId}/submodels/{smId}/…`, `/aas/submodels/{smId}/…`): modifiers are validated first (400), then the shell must exist (404 `Asset Administration Shell '<id>' not found`) and reference the submodel (404 `Submodel '<smId>' is not referenced by Asset Administration Shell '<id>'`), then the phase 2 `SubmodelReads` answer with the submodel provider. `date` (V3.2 submodel history) is not defined there and ignored; `$signed`/`$history` are top-level only (nested they are 404). Modifiers: the union of both YAMLs (submodel and element `$reference` accept `level=core`, element-list `$path` accepts `extent`).
6. **Shell resources** accept no `level`/`extent` (400, as `$metadata` in phase 2); concept description resources accept no modifiers. `GET …/asset-information/thumbnail`: 404 without `defaultThumbnail`, otherwise 501 until the thumbnail provider of phase 4 (the `path` may point anywhere). SSP-002 is still announced (documented like the File attachment of phase 2).
7. **V3.2 extras**: `createdFrom`/`updatedFrom` on `/shells`, `/shells/$reference` and `/concept-descriptions` answer 501 (older versions ignore unknown parameters); `$recent-changes`, `$signed`, `$history` and `POST /query/*` answer 501 where the version defines them and 404 where it does not.
8. **Filter decoding** (`QueryFilters`): `assetIds` values are Base64URL (strict, `IdEncoder.decodeStrict`) of one `SpecificAssetId` JSON object or of a JSON array of them, read with the AAS4J mapper; name and value are required; anything else is 400. `isCaseOf`/`dataSpecificationRef`: Base64URL of a `Reference` with type and at least one key, else 400. The SDK applies every filter a provider does not declare in `supportedFilters()`.
9. **`/description`** (`ServedProfiles`): AAS Repository SSP-002 (shell providers), AAS Service SSP-002 (AAS Service form), Submodel Repository SSP-002 (submodel providers), in that order. Nothing for concept descriptions: there is no read profile and Full (SSP-001) needs the writes of phase 4. A Concept Description Repository client with `detectProfile` therefore first fell back (unrestricted with a warning, latest version unless given `apiVersion(...)`, or refusal with `DetectionFallback.FAIL`). **Changed after the dry run:** `ProfileResolver` now takes the API version from the profiles of other services when none of the client's own is announced and they agree on one version, and the client is unrestricted for it. See open questions.
10. **`/serialization`** stays JSON only (XML and AASX 501: they need the AAS4J XML serializer and an AASX packager with attachments, moved to phase 4 in the spec). Without `aasIds` and `submodelIds`: every listable shell and submodel (all pages of all providers). Otherwise exactly the requested ones; an unknown id is 404; a shell does not pull in its submodels. `includeConceptDescriptions` (default `true`; only `true`/`false`, else 400) adds every listable concept description. Shells carry their merged references. Deviations from BaSyx (400 without ids, never concept descriptions) are documented and asserted in `BasyxComparisonTest`.
11. **Lists.** `MergedLister<P, T>` is the phase 2 `SubmodelLister` algorithm made generic (`kind`, providers, error policy, id and idShort accessors); `SubmodelLister`, `ShellLister` and `ConceptDescriptionLister` are thin wrappers that pass the provider call and the SDK filter. `CompositeCursor.fingerprint(Object provider)` replaces `fingerprint(SubmodelProvider)`. `ShellResolver`/`ConceptDescriptionResolver`: first provider whose `handles` is true, as `SubmodelResolver`.
12. **URL builders** on `AasEndpoint` (each with `(URI baseUrl, Map<String, String> pathVariables, …)` and `(RequestContext ctx, …)`): `shellUrl(shellId)`, `superpathSubmodelUrl(shellId, submodelId)`, `aasServiceUrl()`, `aasServiceSubmodelUrl(submodelId)`, `conceptDescriptionUrl(cdId)`, and the existing `submodelUrl(submodelId)`. Ids are Base64URL-encoded; a URL of an API the endpoint does not serve throws `IllegalStateException`; a missing path variable `IllegalArgumentException` (as in phase 2).
13. **Spring test application.** The V3.0 (`/v30/{tenant}`, AAS Service form per tenant: `tenant-1` only), V3.1 and V3.2 endpoints get the shell, submodel and concept description fixtures and the AAS Service form; `/multi` stays submodels-only and keeps the application controller at `/multi/shells` (moved from `/v32/shells`, which the V3.2 endpoint now claims).

### Status codes

As in phase 2 (400 malformed id/filter/modifier/cursor, 404 unknown resource or route of a later version, 405 + `Allow` (with `HEAD`) for methods the specification does not define, 501 for defined but unserved methods, 500 with correlation id). New:

| Situation | Status |
|---|---|
| Unknown shell (`/shells/{id}…`, superpath, `/serialization?aasIds=`) | 404 `Asset Administration Shell '<id>' not found` |
| AAS Service form whose shell id function returns `null`/blank | 404 |
| Superpath to a submodel the shell does not reference | 404 |
| Shell without `assetInformation` on `…/asset-information` | 404 |
| Thumbnail: none / present | 404 / 501 |
| Undecodable `assetIds`, `isCaseOf`, `dataSpecificationRef`; `level`/`extent` on shell or concept description resources | 400 |
| V3.2 `createdFrom`/`updatedFrom` on `/shells`, `/shells/$reference`, `/concept-descriptions` | 501 |
| `DELETE /aas` | 405, `Allow: GET, HEAD, PUT` |
| `DELETE /shells` | 405, `Allow: GET, HEAD, POST` |

### Routes of phase 3

Paths are relative to the endpoint's base path. `{aasId}`, `{smId}`, `{cdId}` are Base64URL-encoded ids. Every GET route also answers HEAD. "–" in Modifiers means `level`/`extent` are rejected with 400. Versions: all of V3.0, V3.1, V3.2 unless stated.

**AAS Repository** (served with at least one shell provider):

| Method | Path | Query | Modifiers | Success | Body / note |
|---|---|---|---|---|---|
| GET | `/shells` | `assetIds`*, `idShort`, `limit`, `cursor` (V3.2 `createdFrom`/`updatedFrom` → 501) | – | 200 | `PagedResult<AssetAdministrationShell>`, merged submodel refs |
| POST | `/shells` | | | 501 | |
| GET | `/shells/$reference` | as `/shells` | – | 200 | `PagedResult<Reference>` (`ModelReference`, one `AssetAdministrationShell` key) |
| GET | `/shells/$recent-changes` | V3.2 only (404 before) | | 501 | |
| GET | `/shells/{aasId}` | | – | 200 | `AssetAdministrationShell`, merged submodel refs |
| PUT, DELETE | `/shells/{aasId}` | | | 501 | |
| GET | `/shells/{aasId}/$reference` | | – | 200 | `Reference` |
| GET | `/shells/{aasId}/$signed`, `/$history` | V3.2 only | | 501 | |
| GET | `/shells/{aasId}/asset-information` | | – | 200 | `AssetInformation` |
| PUT | `/shells/{aasId}/asset-information` | | | 501 | |
| GET | `/shells/{aasId}/asset-information/thumbnail` | | – | 404 / 501 | none / present (phase 4) |
| PUT, DELETE | `/shells/{aasId}/asset-information/thumbnail` | | | 501 | |
| GET | `/shells/{aasId}/submodel-refs` | `limit`, `cursor` | – | 200 | `PagedResult<Reference>` (merged, model order) |
| POST | `/shells/{aasId}/submodel-refs` | | | 501 | |
| DELETE | `/shells/{aasId}/submodel-refs/{smId}` | | | 501 | GET → 405 `Allow: DELETE` |
| GET | `/shells/{aasId}/submodels/{smId}[/…]` | every phase 2 submodel GET (`$metadata`, `$value`, `$reference`, `$path`, `submodel-elements[/…]`, `attachment`) | union of both YAMLs | 200 | after the superpath check (Decision 5); `date` ignored |
| writes | `/shells/{aasId}/submodels/{smId}[/…]` | as the Submodel Service | | 501 | no nested `$signed`/`$history` (404) |
| POST | `/query/shells` | V3.1+ | | 501 | |

**AAS Service form** (served with `aasService(…)`): the same as `/shells/{aasId}` with `/aas` as prefix, except: `/aas` methods GET, PUT (`DELETE /aas` → 405), no `$signed`/`$history`.

| Method | Path | Success | Body |
|---|---|---|---|
| GET | `/aas`, `/aas/$reference` | 200 | the configured shell (merged refs), its `Reference` |
| GET | `/aas/asset-information`, `/aas/asset-information/thumbnail` | 200 / 404 / 501 | as above |
| GET | `/aas/submodel-refs` | 200 | `PagedResult<Reference>` |
| GET | `/aas/submodels/{smId}[/…]` | 200 | after the superpath check |
| PUT | `/aas` | 501 | |

**Concept Description Repository** (served with at least one concept description provider):

| Method | Path | Query | Modifiers | Success | Body |
|---|---|---|---|---|---|
| GET | `/concept-descriptions` | `idShort`, `isCaseOf`, `dataSpecificationRef`, `limit`, `cursor` (V3.2 `createdFrom`/`updatedFrom` → 501) | – | 200 | `PagedResult<ConceptDescription>` |
| POST | `/concept-descriptions` | | | 501 | |
| GET | `/concept-descriptions/$recent-changes` | V3.2 only | | 501 | |
| GET | `/concept-descriptions/{cdId}` | | – | 200 | `ConceptDescription` |
| PUT, DELETE | `/concept-descriptions/{cdId}` | | | 501 | |
| GET | `/concept-descriptions/{cdId}/$signed` | V3.2 only | | 501 | |
| POST | `/query/concept-descriptions` | V3.1+ | | 501 | |

**Service** (always): `GET /description` → `{"profiles":[…]}` (Decision 9); `GET /serialization` (`aasIds`*, `submodelIds`*, `includeConceptDescriptions`) → `Environment` JSON (Decision 10).

\* repeated parameter, Base64URL values.

### Cursor semantics

- `/shells`, `/shells/$reference`, `/concept-descriptions` (and, unchanged, `/submodels`): the composite cursor of phase 2, Base64URL (no padding) of `2:<providerIndex>:<fingerprint>:<B|N|S>:<inner>`; `fingerprint` = 8 hex characters of the SHA-256 of the provider's class name (`END` behind the last provider). `B` starts provider `index`, `N` passes `inner` to the provider as its native cursor, `S` continues after id `inner` in the SDK's id order. A provider that returns a cursor pages natively and must not return more than the requested limit; a provider without cursor is sorted by id and sliced by the SDK. A page may end at a provider boundary and be shorter than the limit; a full page whose provider is exhausted still carries a cursor to the next provider. A cursor whose index or fingerprint does not fit the list, or that a provider rejects, is 400 (also under `SKIP_AND_LOG`). (Added after the dry run: the format is `3:<list>:<providerIndex>:...` with a list marker, so a cursor of another list is always 400.)
- `/shells/{aasId}/submodel-refs` and `/aas/submodel-refs`: the merged references in their order, with an offset cursor: Base64URL of `r:<offset>` (`OffsetCursor.encodeReferences`); an offset beyond the list or a cursor with another prefix (e.g. the `e:` cursor of element lists) is 400. A cursor is returned only if more references follow.
- `$reference` lists use the cursor of the list they derive from.

---

## File structure

```
aas.core/src/main/java/org/eclipse/slm/aas/core/profile/{AasRepositoryOperation,AasRepositoryProfile}.java   (Task 1)
aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/
├── provider/   FilterParameter (+3), ShellFilter, ShellProvider, TypedShellProvider,
│               ConceptDescriptionFilter, ConceptDescriptionProvider                                 (Task 2)
├── endpoint/   AasEndpoint (+shells, conceptDescriptions, aasService, URL builders)                (Task 3)
├── internal/routing/  RouteKind, Route (+Scope), RouteParser, ModifierRules, OffsetCursor          (Task 4)
│                      CompositeCursor, MergedLister, SubmodelLister, ShellLister,
│                      ConceptDescriptionLister, ShellResolver, ConceptDescriptionResolver,
│                      SubmodelReferences                                                           (Task 5)
├── internal/model/    References (+ofShell, submodelIdOf)                                         (Task 5)
├── internal/description/ ServedProfiles                                                            (Task 6)
├── internal/json/     AasServerJson (+read, readList)                                              (Task 7)
├── internal/handler/  QueryFilters, ShellReads, ConceptDescriptionReads, SubmodelReads, ServiceReads (Task 7)
└── handler/    AasEndpointHandler                                                                  (Tasks 4, 7)
aas.server/aas.server.core/src/test/java/org/eclipse/slm/aas/server/core/
├── testing/    TestShells (Task 2), TestProviders (+FixedShells, FixedConceptDescriptions Task 3, +Contributing Task 5)
└── …           tests per package (Tasks 2 – 7)
aas.server/aas.server.spring/pom.xml + src/test/…  (Part B: Tasks 8, 9)
docs/superpowers/specs/2026-12-03-aas-clients-redesign-design.md   (Task 1)
docs/superpowers/specs/2026-12-04-aas-server-redesign-design.md    (Part B: Task 10)
```

No new module, no BOM change (the server modules are already in `aas.bom`).

Test counts after each task (the task command's `Tests run` total for the module it runs, and the whole reactor):

| After task | New or changed tests | Command total | Reactor total (skipped 1) |
|---|---|---|---|
| 1 | `AasRepositoryProfileTest` +1 (and a changed count), `AasRepositoryClientProfileTest` +1 | 5 + 5 (two modules) | 1185 |
| 2 | `ShellFilterTest` 2, `ConceptDescriptionFilterTest` 2, `TypedShellProviderTest` 3 | 147 | 1192 |
| 3 | `AasEndpointTest` +3 | 150 | 1195 |
| 4 | `RouteParserTest` +4, `ModifierRulesTest` +2 (other tests adapted) | 156 | 1201 |
| 5 | `ReferencesAndPathsTest` +1, `SubmodelReferencesTest` 3, `ShellAndConceptDescriptionListerTest` 4 | 164 | 1209 |
| 6 | `ServedProfilesTest` +1 (×3 versions) | 167 | 1212 |
| 7 | `ShellAndConceptDescriptionHandlerTest` 11 | 178 | 1223 |
| 8 | `AasRepositoryContractTest` 18, `AasServiceContractTest` 7, `ConceptDescriptionRepositoryContractTest` 9 (`HttpBehaviourTest` adapted) | 113 (`aas.server.spring`) | 1257 |
| 9 | `BasyxComparisonTest` +6 | 119 | 1263 |
| 10 | – (docs) | – | 1263 |

## Tasks

### Task 1: AAS Repository V3.2 read profile in `aas.core`

The V3.2 Read profile of the AAS Repository contains `GET /shells/$recent-changes` in the IDTA YAML; the `aas.core` table lacked it. The server announces this profile in Task 6, so the table must be right first. The client spec's count note is corrected in the same commit.

**Files:**
- Modify: `aas.clients/aas.clients.shell-repository/src/test/java/org/eclipse/slm/aas/clients/shellrepository/AasRepositoryClientProfileTest.java`
- Modify: `aas.core/src/main/java/org/eclipse/slm/aas/core/profile/AasRepositoryOperation.java`
- Modify: `aas.core/src/main/java/org/eclipse/slm/aas/core/profile/AasRepositoryProfile.java`
- Modify: `aas.core/src/test/java/org/eclipse/slm/aas/core/profile/AasRepositoryProfileTest.java`
- Modify: `docs/superpowers/specs/2026-12-03-aas-clients-redesign-design.md`

- [ ] **Step 1: Write the failing tests**

Apply the patches with `git apply` (or make the same edits by hand) and create the new files exactly as shown.

`aas.clients/aas.clients.shell-repository/src/test/java/org/eclipse/slm/aas/clients/shellrepository/AasRepositoryClientProfileTest.java` (patch):

```diff
diff --git a/aas.clients/aas.clients.shell-repository/src/test/java/org/eclipse/slm/aas/clients/shellrepository/AasRepositoryClientProfileTest.java b/aas.clients/aas.clients.shell-repository/src/test/java/org/eclipse/slm/aas/clients/shellrepository/AasRepositoryClientProfileTest.java
index 5cd5dc1..3ab5378 100644
--- a/aas.clients/aas.clients.shell-repository/src/test/java/org/eclipse/slm/aas/clients/shellrepository/AasRepositoryClientProfileTest.java
+++ b/aas.clients/aas.clients.shell-repository/src/test/java/org/eclipse/slm/aas/clients/shellrepository/AasRepositoryClientProfileTest.java
@@ -49,6 +49,16 @@ class AasRepositoryClientProfileTest {
         wm.verify(0, anyRequestedFor(anyUrl()));
     }
 
+    @Test
+    void readProfileOfV32OffersRecentChangesButNotThatOfV31() {
+        var v32 = AasRepositoryClient.builder(wm.baseUrl()).profile(AasRepositoryProfile.SSP_002_V3_2).build();
+        var v31 = AasRepositoryClient.builder(wm.baseUrl()).profile(AasRepositoryProfile.SSP_002_V3_1).build();
+
+        assertThat(v32.supports(AasRepositoryOperation.GET_ALL_ASSET_ADMINISTRATION_SHELLS_RECENT_CHANGES)).isTrue();
+        assertThat(v31.supports(AasRepositoryOperation.GET_ALL_ASSET_ADMINISTRATION_SHELLS_RECENT_CHANGES)).isFalse();
+        wm.verify(0, anyRequestedFor(anyUrl()));
+    }
+
     @Test
     void identifiableProfileAllowsShellAndAttachmentWritesOnly() {
         var client = AasRepositoryClient.builder(wm.baseUrl()).profile(AasRepositoryProfile.SSP_005_V3_2).build();
```

`aas.core/src/test/java/org/eclipse/slm/aas/core/profile/AasRepositoryProfileTest.java` (patch):

```diff
diff --git a/aas.core/src/test/java/org/eclipse/slm/aas/core/profile/AasRepositoryProfileTest.java b/aas.core/src/test/java/org/eclipse/slm/aas/core/profile/AasRepositoryProfileTest.java
index 6e27674..0412596 100644
--- a/aas.core/src/test/java/org/eclipse/slm/aas/core/profile/AasRepositoryProfileTest.java
+++ b/aas.core/src/test/java/org/eclipse/slm/aas/core/profile/AasRepositoryProfileTest.java
@@ -48,6 +48,15 @@ class AasRepositoryProfileTest {
         }
     }
 
+    @Test
+    void readOfV32ContainsRecentChangesAsInTheIdtaYaml() {
+        assertThat(SSP_002_V3_2.operations())
+                .contains(AasRepositoryOperation.GET_ALL_ASSET_ADMINISTRATION_SHELLS_RECENT_CHANGES);
+        assertThat(SSP_002_V3_1.operations())
+                .doesNotContain(AasRepositoryOperation.GET_ALL_ASSET_ADMINISTRATION_SHELLS_RECENT_CHANGES);
+        assertThat(SSP_002_V3_2.operations()).containsAll(SSP_002_V3_1.operations());
+    }
+
     @Test
     void operationCountsMatchSwaggerHub() {
         // SwaggerHub operation counts of the latest patch of each version, including GET /description
@@ -56,7 +65,8 @@ class AasRepositoryProfileTest {
         assertThat(swaggerHubCount(SSP_001_V3_2)).isEqualTo(55);
         assertThat(swaggerHubCount(SSP_002_V3_0)).isEqualTo(25);
         assertThat(swaggerHubCount(SSP_002_V3_1)).isEqualTo(25);
-        assertThat(swaggerHubCount(SSP_002_V3_2)).isEqualTo(25);
+        // V3.2 Read follows the IDTA YAML on GitHub, which adds GET /shells/$recent-changes
+        assertThat(swaggerHubCount(SSP_002_V3_2)).isEqualTo(26);
         assertThat(swaggerHubCount(SSP_003_V3_1)).isEqualTo(2);
         assertThat(swaggerHubCount(SSP_003_V3_2)).isEqualTo(2);
         assertThat(swaggerHubCount(SSP_004_V3_2)).isEqualTo(2);
```

- [ ] **Step 2: Run them and see them fail**

```bash
mvn -B verify -Dgpg.skip=true -pl aas.clients/aas.clients.shell-repository -am \
    -Dtest='AasRepositoryProfileTest,AasRepositoryClientProfileTest' -Dsurefire.failIfNoSpecifiedTests=false \
    2>&1 | grep -E 'Tests run: [0-9]+, Failures: [0-9]+, Errors: [0-9]+, Skipped: [0-9]+$|BUILD'
```

Expected: `readOfV32ContainsRecentChangesAsInTheIdtaYaml`, `operationCountsMatchSwaggerHub` (26 expected, 25 found) and `readProfileOfV32OffersRecentChangesButNotThatOfV31` fail; `BUILD FAILURE`.

- [ ] **Step 3: Implement**

`aas.core/src/main/java/org/eclipse/slm/aas/core/profile/AasRepositoryOperation.java` (patch):

```diff
diff --git a/aas.core/src/main/java/org/eclipse/slm/aas/core/profile/AasRepositoryOperation.java b/aas.core/src/main/java/org/eclipse/slm/aas/core/profile/AasRepositoryOperation.java
index f2e674d..a549c7a 100644
--- a/aas.core/src/main/java/org/eclipse/slm/aas/core/profile/AasRepositoryOperation.java
+++ b/aas.core/src/main/java/org/eclipse/slm/aas/core/profile/AasRepositoryOperation.java
@@ -12,6 +12,10 @@ import java.util.Set;
  * {@code /shells/{aasIdentifier}} are AAS Service operations (see {@link AasServiceOperation}), those below
  * {@code /shells/{aasIdentifier}/submodels/{submodelIdentifier}} are Submodel Service operations
  * (see {@link SubmodelServiceOperation}). {@code GET /description} is always allowed and therefore not listed.
+ *
+ * <p>The V3.1 and V3.2 tables follow the published OpenAPI files of {@code github.com/admin-shell-io/aas-specs-api}
+ * ({@code V3.1_SSP-00x.yaml} on branch {@code IDTA-01002-3-1-4_final}, {@code V3.2_SSP-00x.yaml} on {@code main}),
+ * not SwaggerHub: in V3.2 {@code $recent-changes} is also part of the Read profile.
  */
 public enum AasRepositoryOperation implements ServiceOperation {
 
@@ -22,7 +26,7 @@ public enum AasRepositoryOperation implements ServiceOperation {
     GENERATE_SERIALIZATION_BY_IDS(ApiVersion.V3_0),
     /** POST /query/shells (Query profile). */
     QUERY_ASSET_ADMINISTRATION_SHELLS(ApiVersion.V3_1),
-    /** GET /shells/$recent-changes (Full profile, V3.2). */
+    /** GET /shells/$recent-changes (Full and Read profiles, V3.2). */
     GET_ALL_ASSET_ADMINISTRATION_SHELLS_RECENT_CHANGES(ApiVersion.V3_2),
     /** GET /shells/{id}/$signed (Signature profile). */
     GET_ASSET_ADMINISTRATION_SHELL_BY_ID_SIGNED(ApiVersion.V3_2),
@@ -37,11 +41,14 @@ public enum AasRepositoryOperation implements ServiceOperation {
     /** SSP-001 Full, V3.2: adds GET /shells/$recent-changes. */
     static final Set<AasRepositoryOperation> FULL_V3_2 = with(FULL, GET_ALL_ASSET_ADMINISTRATION_SHELLS_RECENT_CHANGES);
 
-    /** SSP-002 Read. */
+    /** SSP-002 Read, V3.0 and V3.1. */
     static final Set<AasRepositoryOperation> READ = Collections.unmodifiableSet(EnumSet.of(
             GET_ALL_ASSET_ADMINISTRATION_SHELLS, GET_ALL_ASSET_ADMINISTRATION_SHELLS_REFERENCE,
             GENERATE_SERIALIZATION_BY_IDS));
 
+    /** SSP-002 Read, V3.2: adds GET /shells/$recent-changes. */
+    static final Set<AasRepositoryOperation> READ_V3_2 = with(READ, GET_ALL_ASSET_ADMINISTRATION_SHELLS_RECENT_CHANGES);
+
     /** SSP-003 Query (V3.1+). */
     static final Set<AasRepositoryOperation> QUERY = Collections.unmodifiableSet(EnumSet.of(
             QUERY_ASSET_ADMINISTRATION_SHELLS));
```

`aas.core/src/main/java/org/eclipse/slm/aas/core/profile/AasRepositoryProfile.java` (patch):

```diff
diff --git a/aas.core/src/main/java/org/eclipse/slm/aas/core/profile/AasRepositoryProfile.java b/aas.core/src/main/java/org/eclipse/slm/aas/core/profile/AasRepositoryProfile.java
index 69d7c60..3c3214c 100644
--- a/aas.core/src/main/java/org/eclipse/slm/aas/core/profile/AasRepositoryProfile.java
+++ b/aas.core/src/main/java/org/eclipse/slm/aas/core/profile/AasRepositoryProfile.java
@@ -25,7 +25,8 @@ public enum AasRepositoryProfile implements ServiceProfile {
     SSP_003_V3_1(ApiVersion.V3_1, "SSP-003", AasRepositoryOperation.QUERY, Set.of(), Set.of()),
     /** Full profile, V3.2; adds GET /shells/$recent-changes. */
     SSP_001_V3_2(ApiVersion.V3_2, "SSP-001", AasRepositoryOperation.FULL_V3_2, AasServiceProfile.SSP_001_V3_2),
-    SSP_002_V3_2(ApiVersion.V3_2, "SSP-002", AasRepositoryOperation.READ, AasServiceProfile.SSP_002_V3_2),
+    /** Read profile, V3.2; adds GET /shells/$recent-changes (IDTA YAML on GitHub). */
+    SSP_002_V3_2(ApiVersion.V3_2, "SSP-002", AasRepositoryOperation.READ_V3_2, AasServiceProfile.SSP_002_V3_2),
     SSP_003_V3_2(ApiVersion.V3_2, "SSP-003", AasRepositoryOperation.QUERY, Set.of(), Set.of()),
     /** Signature profile, V3.2. */
     SSP_004_V3_2(ApiVersion.V3_2, "SSP-004", AasRepositoryOperation.SIGNATURE, Set.of(), Set.of()),
```

`docs/superpowers/specs/2026-12-03-aas-clients-redesign-design.md` (patch):

```diff
diff --git a/docs/superpowers/specs/2026-12-03-aas-clients-redesign-design.md b/docs/superpowers/specs/2026-12-03-aas-clients-redesign-design.md
index ffa2c32..1ee42eb 100644
--- a/docs/superpowers/specs/2026-12-03-aas-clients-redesign-design.md
+++ b/docs/superpowers/specs/2026-12-03-aas-clients-redesign-design.md
@@ -276,7 +276,7 @@ The default decoder (`AasDecoder`) hands `byte[]`, `String` and `InputStream` re
 - **Shortcuts and 404 policy (decision).** `SubmodelNotFoundException`/`ShellNotFoundException` (subclasses of `NotFoundException` with the id) are thrown by exactly these methods, where a 404 can only mean "no such submodel/shell": `getSubmodel` (both overloads), `putSubmodel`, `deleteSubmodel` and the PUT fallback of `upsertSubmodel`; `getShell`, `putShell`, `deleteShell` and the PUT fallback of `upsertShell`. `findSubmodel`/`findShell` return empty instead. The `$signed` methods (`getSignedSubmodel`, `getSignedShell`) and the `$history` methods (`getSubmodelAtDate`, `getShellAtDate`) throw a plain `NotFoundException`, because there a 404 may also mean "endpoint not supported" (BaSyx milestone-15 answers 404 to all of them) or "no version at that date"; their Javadoc says so. 404s inside a bound client stay the service clients' exceptions (they may mean "element missing"). `upsertSubmodel`/`upsertShell` POST and fall back to PUT on 409, because V3.0 servers and BaSyx do not create on PUT; both operations are checked before the first request; after a successful POST the result is the server's representation, after the PUT fallback the given object.
 - **Profile mapping (decision).** `SubmodelRepositoryProfile.submodelProfile()` and `AasRepositoryProfile.shellProfile()` give the profile that applies below the superpath. Full → service SSP-001, Read → service SSP-002 of the same version (identical operation sets there). Profiles whose superpath operations form no service profile map to a *superpath profile* (`SubmodelSuperpathProfile(owner, operations)`, `AasSuperpathProfile(owner, operations, submodelProfile)`) with exactly those operations: SM Template (22 Submodel Service operations + `/serialization`), SM Read Template (the 10 GETs of Template + `/serialization`), AAS Identifiable (11 AAS Service operations; nested: GET/PUT submodel and the attachment operations). Query, Signature and History map to superpath profiles with an empty set, so their bound clients reject everything. Superpath profiles take version, specification name, profile id and URI from the owner, so errors name the repository profile. Several active repository profiles map to the distinct union of their superpath profiles; unrestricted stays unrestricted.
 - **Template and Read Template (SSP-003/004), corrected facts.** On the repository level both contain `GET /submodels`, `GET /submodels/$metadata` **and `GET /submodels/$value`**, but not the `$reference` and `$path` lists; Template adds `POST /submodels` and `DELETE /submodels/{id}`; both contain `/serialization`. Below `/submodels/{id}` Template excludes only the `$value`/`$reference`/`$path` representations of the whole submodel, the `$value`/`$reference`/`$path` lists of all elements, operation invocation and the async operations. Element `$value` (GET and PATCH), element `$reference` and element `$path` **are** in Template, as are element writes, `$metadata` and attachments; Read Template has the GETs among them. (The phase 5 plan's context table listed `GET /submodels/$value` as Full/Read only and said Template had no element `$value`/`$reference`/`$path`; the code and this section are correct.)
-- **Profile catalogue.** Submodel Repository: SSP-001 Full, 002 Read, 003 Template, 004 Read Template (V3.0+), 005 Query (V3.1+), 006 Signature, 007 History (V3.2); Full adds `$recent-changes` in V3.2. AAS Repository: SSP-001 Full, 002 Read (V3.0+), 003 Query (V3.1+), 004 Signature (GET `$signed` only), 005 Identifiable, 006 History (V3.2); Full adds `$recent-changes` in V3.2. SwaggerHub operation counts (incl. `/description`): SM Full 45/45/46, Read 23, Template 29, Read Template 15, Query 2, Signature 5, History 2 (V3.2 Read, Template, Read Template and Signature were corrected to 24, 30, 16 and 2 from the GitHub files, see the data errors above); AAS Full 54/54/55, Read 25, Query 2, Signature 2, Identifiable 18, History 2 (pinned by the `*ProfileTest`s).
+- **Profile catalogue.** Submodel Repository: SSP-001 Full, 002 Read, 003 Template, 004 Read Template (V3.0+), 005 Query (V3.1+), 006 Signature, 007 History (V3.2); Full adds `$recent-changes` in V3.2. AAS Repository: SSP-001 Full, 002 Read (V3.0+), 003 Query (V3.1+), 004 Signature (GET `$signed` only), 005 Identifiable, 006 History (V3.2); Full and Read add `$recent-changes` in V3.2. SwaggerHub operation counts (incl. `/description`): SM Full 45/45/46, Read 23, Template 29, Read Template 15, Query 2, Signature 5, History 2 (V3.2 Read, Template, Read Template and Signature were corrected to 24, 30, 16 and 2 from the GitHub files, see the data errors above); AAS Full 54/54/55, Read 25, Query 2, Signature 2, Identifiable 18, History 2 (pinned by the `*ProfileTest`s; V3.2 Read was corrected to 26 from the GitHub file, which adds `GET /shells/$recent-changes`, as for the Submodel Repository).
 - **Endpoints helpers (decision, replaces `SubmodelOperationInvoker` and `From…Descriptor`).** `SubmodelEndpoints.forDescriptor(SubmodelDescriptor, auth)` / `forUrl(url, apiVersion, auth)` (module `submodel-service`) and `AasEndpoints.forDescriptor(AssetAdministrationShellDescriptor, auth)` / `forUrl(…)` (module `shell-service`) split an endpoint `href` into root and superpath (`/submodel`, `/submodels/{b64}`, `/aas/submodels/{b64}`, `/shells/{b64}/submodels/{b64}`; `/aas`, `/shells/{b64}`) and return an unrestricted bound client. They live in the service modules because they need nothing from the repository modules; the repository factories' Javadoc points to them.
   - *Parsing.* The `href` is parsed with `java.net.URI`: it must have scheme `http` or `https` (case-insensitive, normalized to lower case), a host that is a valid RFC 1123 host name (names with underscores such as `my_svc` are rejected with an `IllegalArgumentException` saying so: `java.net.URI` reports no host for them and HttpClient 5 cannot send requests to them, so accepting them would only move the failure from bind time to call time) and no query or fragment. The superpath pattern is applied to the end of the raw path only (percent-encoding kept), never to scheme or authority, so `http://submodel` and `http://aas` are rejected instead of splitting the host. Everything before the superpath is the root's path prefix, whatever it contains: `http://h/submodels/YQ/submodel` is deliberately a standalone Submodel Service at root `http://h/submodels/YQ`, not submodel `YQ` of a repository (and `http://h/shells/QQ/aas` an AAS Service at `http://h/shells/QQ`).
   - *Endpoint selection and version.* The descriptor variant prefers the first endpoint whose `interface` matches `^SUBMODEL(-REPOSITORY)?-\d` / `^AAS(-REPOSITORY)?-\d` (case-insensitive), so registry and discovery interfaces (`SUBMODEL-REGISTRY-3.0`, `AAS-DISCOVERY-3.0`) are not preferred; otherwise it takes the first endpoint with an `href`. The API version comes from the interface, `<major>.<minor>` with an optional patch component (`SUBMODEL-3.0.1` → V3.0, `AAS-REPOSITORY-3.2.0` → V3.2); an unknown or missing version gives the latest version.
```

- [ ] **Step 4: Run the tests**

```bash
mvn -B verify -Dgpg.skip=true -pl aas.clients/aas.clients.shell-repository -am \
    -Dtest='AasRepositoryProfileTest,AasRepositoryClientProfileTest' -Dsurefire.failIfNoSpecifiedTests=false \
    2>&1 | grep -E 'Tests run: [0-9]+, Failures: [0-9]+, Errors: [0-9]+, Skipped: [0-9]+$|BUILD'
```

Expected: two lines `Tests run: 5, Failures: 0, Errors: 0, Skipped: 0` (the module totals of `aas.core` and `aas.clients.shell-repository`, one class each), then `BUILD SUCCESS`.

- [ ] **Step 5: Commit**

```bash
git add aas.clients/aas.clients.shell-repository/src/test/java/org/eclipse/slm/aas/clients/shellrepository/AasRepositoryClientProfileTest.java \
        aas.core/src/main/java/org/eclipse/slm/aas/core/profile/AasRepositoryOperation.java \
        aas.core/src/main/java/org/eclipse/slm/aas/core/profile/AasRepositoryProfile.java \
        aas.core/src/test/java/org/eclipse/slm/aas/core/profile/AasRepositoryProfileTest.java \
        docs/superpowers/specs/2026-12-03-aas-clients-redesign-design.md
git commit -m "fix(core): Add GET /shells/$recent-changes to the V3.2 AAS Repository read profile"
```

### Task 2: Shell and concept description provider SPI with filters

The public SPI of Decision 1. `TestShells` is the shared test fixture of the core tests from here on. `FilterParameter` only gains constants.

**Files:**
- Create: `aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/provider/ConceptDescriptionFilter.java`
- Create: `aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/provider/ConceptDescriptionProvider.java`
- Modify: `aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/provider/FilterParameter.java`
- Create: `aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/provider/ShellFilter.java`
- Create: `aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/provider/ShellProvider.java`
- Create: `aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/provider/TypedShellProvider.java`
- Create: `aas.server/aas.server.core/src/test/java/org/eclipse/slm/aas/server/core/provider/ConceptDescriptionFilterTest.java`
- Create: `aas.server/aas.server.core/src/test/java/org/eclipse/slm/aas/server/core/provider/ShellFilterTest.java`
- Create: `aas.server/aas.server.core/src/test/java/org/eclipse/slm/aas/server/core/provider/TypedShellProviderTest.java`
- Create: `aas.server/aas.server.core/src/test/java/org/eclipse/slm/aas/server/core/testing/TestShells.java`

- [ ] **Step 1: Write the failing tests**

Apply the patches with `git apply` (or make the same edits by hand) and create the new files exactly as shown.

`aas.server/aas.server.core/src/test/java/org/eclipse/slm/aas/server/core/provider/ConceptDescriptionFilterTest.java` (new, complete content):

```java
package org.eclipse.slm.aas.server.core.provider;

import org.eclipse.slm.aas.server.core.testing.TestShells;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class ConceptDescriptionFilterTest {

    private final org.eclipse.digitaltwin.aas4j.v3.model.ConceptDescription temperature =
            TestShells.conceptDescription("urn:cd:temp", "Temperature", "0173-1#02-AAA123#001");
    private final org.eclipse.digitaltwin.aas4j.v3.model.ConceptDescription plain =
            TestShells.conceptDescription("urn:cd:plain", "Plain", null);

    @Test
    void matchesIdShortIsCaseOfAndDataSpecificationByTypeAndKeys() {
        var isCaseOf = TestShells.globalReference("0173-1#02-AAA123#001");
        var iec = TestShells.globalReference(TestShells.IEC61360);

        assertThat(ConceptDescriptionFilter.none().matches(plain)).isTrue();
        assertThat(ConceptDescriptionFilter.builder().idShort("Temperature").isCaseOf(isCaseOf)
                .dataSpecificationRef(iec).build().matches(temperature)).isTrue();
        assertThat(ConceptDescriptionFilter.none().withIsCaseOf(isCaseOf).matches(plain)).isFalse();
        assertThat(ConceptDescriptionFilter.none().withDataSpecificationRef(iec).matches(plain)).isFalse();
        assertThat(ConceptDescriptionFilter.none().withIsCaseOf(TestShells.globalReference("other"))
                .matches(temperature)).isFalse();
        var modelReference = TestShells.submodelReference("0173-1#02-AAA123#001");
        assertThat(ConceptDescriptionFilter.none().withIsCaseOf(modelReference).matches(temperature)).isFalse();
    }

    @Test
    void buildsAndCopiesWithValueSemantics() {
        var filter = ConceptDescriptionFilter.builder().idShort("T")
                .isCaseOf(TestShells.globalReference("x")).build();

        assertThat(filter).isEqualTo(ConceptDescriptionFilter.none().withIdShort("T")
                        .withIsCaseOf(TestShells.globalReference("x")))
                .hasSameHashCodeAs(ConceptDescriptionFilter.none().withIdShort("T")
                        .withIsCaseOf(TestShells.globalReference("x")));
        assertThat(filter.toString()).contains("isCaseOf=[x]");
        assertThat(ConceptDescriptionFilter.builder().build().isEmpty()).isTrue();
        assertThat(filter.isEmpty()).isFalse();
    }
}
```

`aas.server/aas.server.core/src/test/java/org/eclipse/slm/aas/server/core/provider/ShellFilterTest.java` (new, complete content):

```java
package org.eclipse.slm.aas.server.core.provider;

import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultSpecificAssetId;
import org.eclipse.slm.aas.server.core.testing.TestShells;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class ShellFilterTest {

    private final org.eclipse.digitaltwin.aas4j.v3.model.AssetAdministrationShell shell =
            TestShells.shell("urn:aas:1", "Robot");

    private static org.eclipse.digitaltwin.aas4j.v3.model.SpecificAssetId assetId(String name, String value) {
        return new DefaultSpecificAssetId.Builder().name(name).value(value).build();
    }

    @Test
    void matchesGlobalAndSpecificAssetIdsAllOfThemAndTheIdShort() {
        assertThat(ShellFilter.none().matches(shell)).isTrue();
        assertThat(ShellFilter.builder().assetIds(List.of(assetId("globalAssetId", "urn:asset:Robot"))).build()
                .matches(shell)).isTrue();
        assertThat(ShellFilter.builder().assetIds(List.of(assetId("serial", "Robot-sn"),
                assetId("globalAssetId", "urn:asset:Robot"))).idShort("Robot").build().matches(shell)).isTrue();
        assertThat(ShellFilter.builder().assetIds(List.of(assetId("serial", "Robot-sn"), assetId("serial", "other")))
                .build().matches(shell)).isFalse();
        assertThat(ShellFilter.builder().assetIds(List.of(assetId("globalAssetId", "Robot-sn"))).build()
                .matches(shell)).isFalse();
        assertThat(ShellFilter.none().withIdShort("Other").matches(shell)).isFalse();
    }

    @Test
    void buildsAndCopiesWithValueSemanticsOnNameAndValue() {
        var filter = ShellFilter.builder().assetIds(List.of(assetId("serial", "1"))).idShort("Robot").build();

        assertThat(filter).isEqualTo(ShellFilter.none().withIdShort("Robot").withAssetIds(List.of(assetId("serial", "1"))))
                .hasSameHashCodeAs(ShellFilter.none().withIdShort("Robot").withAssetIds(List.of(assetId("serial", "1"))));
        assertThat(filter.toString()).contains("serial=1").contains("Robot");
        assertThat(ShellFilter.builder().build()).isEqualTo(ShellFilter.none());
        assertThat(ShellFilter.none().isEmpty()).isTrue();
        assertThat(filter.isEmpty()).isFalse();
    }
}
```

`aas.server/aas.server.core/src/test/java/org/eclipse/slm/aas/server/core/provider/TypedShellProviderTest.java` (new, complete content):

```java
package org.eclipse.slm.aas.server.core.provider;

import org.eclipse.digitaltwin.aas4j.v3.model.AssetAdministrationShell;
import org.eclipse.slm.aas.core.version.ApiVersion;
import org.eclipse.slm.aas.server.core.testing.TestShells;
import org.junit.jupiter.api.Test;

import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class TypedShellProviderTest {

    static final UUID KNOWN = UUID.fromString("0f8fad5b-d9cb-469f-a165-70867728950e");

    static class ResourceShellProvider extends TypedShellProvider<UUID> {

        ResourceShellProvider() {
            super("Resource_");
        }

        @Override
        protected Optional<UUID> parseKey(String rest) {
            try {
                return Optional.of(UUID.fromString(rest));
            } catch (IllegalArgumentException e) {
                return Optional.empty();
            }
        }

        @Override
        protected String formatKey(UUID key) {
            return key.toString();
        }

        @Override
        protected Optional<AssetAdministrationShell> generate(UUID key, RequestContext ctx) {
            return key.equals(KNOWN) ? Optional.of(TestShells.shell(shellId(key), "Resource")) : Optional.empty();
        }
    }

    private final ResourceShellProvider provider = new ResourceShellProvider();
    private final RequestContext ctx = RequestContext.of(ApiVersion.V3_2);

    @Test
    void buildsAndParsesShellIds() {
        var id = provider.shellId(KNOWN);

        assertThat(id).isEqualTo("Resource_0f8fad5b-d9cb-469f-a165-70867728950e");
        assertThat(provider.idPrefix()).isEqualTo("Resource_");
        assertThat(provider.key(id)).contains(KNOWN);
        assertThat(provider.handles(id)).isTrue();
        assertThat(provider.getShell(id, ctx)).hasValueSatisfying(s -> assertThat(s.getId()).isEqualTo(id));
    }

    @Test
    void otherPrefixesInvalidKeysAndUnknownEntitiesAreNotServed() {
        assertThat(provider.handles("Device_" + KNOWN)).isFalse();
        assertThat(provider.handles("Resource_not-a-uuid")).isFalse();
        assertThat(provider.getShell("Resource_not-a-uuid", ctx)).isEmpty();
        assertThat(provider.getShell(provider.shellId(UUID.randomUUID()), ctx)).isEmpty();
        assertThat(provider.listShells(ShellFilter.none(), org.eclipse.slm.aas.core.paging.PageRequest.unpaged(), ctx)
                .items()).isEmpty();
        assertThat(provider.supportedFilters()).isEmpty();
    }

    @Test
    void rejectsBlankPrefix() {
        assertThatThrownBy(() -> new TypedShellProvider<String>("") {
            @Override
            protected Optional<String> parseKey(String rest) {
                return Optional.of(rest);
            }

            @Override
            protected String formatKey(String key) {
                return key;
            }

            @Override
            protected Optional<AssetAdministrationShell> generate(String key, RequestContext ctx) {
                return Optional.empty();
            }
        }).isInstanceOf(IllegalArgumentException.class);
    }
}
```

`aas.server/aas.server.core/src/test/java/org/eclipse/slm/aas/server/core/testing/TestShells.java` (new, complete content):

```java
package org.eclipse.slm.aas.server.core.testing;

import org.eclipse.digitaltwin.aas4j.v3.model.AssetAdministrationShell;
import org.eclipse.digitaltwin.aas4j.v3.model.AssetKind;
import org.eclipse.digitaltwin.aas4j.v3.model.ConceptDescription;
import org.eclipse.digitaltwin.aas4j.v3.model.KeyTypes;
import org.eclipse.digitaltwin.aas4j.v3.model.Reference;
import org.eclipse.digitaltwin.aas4j.v3.model.ReferenceTypes;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultAssetAdministrationShell;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultAssetInformation;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultConceptDescription;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultDataSpecificationIec61360;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultEmbeddedDataSpecification;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultKey;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultLangStringPreferredNameTypeIec61360;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultReference;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultResource;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultSpecificAssetId;

import java.util.Arrays;

/** Shells and concept descriptions for the core tests. */
public final class TestShells {

    /** The data specification of IEC 61360 content. */
    public static final String IEC61360 = "https://admin-shell.io/DataSpecificationTemplates/DataSpecificationIec61360/3";

    private TestShells() {
    }

    /**
     * A shell with a global asset id, the specific asset id {@code serial=<idShort>-sn} and model references to the
     * given submodels.
     */
    public static AssetAdministrationShell shell(String id, String idShort, String... submodelIds) {
        return new DefaultAssetAdministrationShell.Builder()
                .id(id)
                .idShort(idShort)
                .assetInformation(new DefaultAssetInformation.Builder()
                        .assetKind(AssetKind.INSTANCE)
                        .globalAssetId("urn:asset:" + idShort)
                        .specificAssetIds(new DefaultSpecificAssetId.Builder().name("serial").value(idShort + "-sn")
                                .build())
                        .build())
                .submodels(Arrays.stream(submodelIds).map(TestShells::submodelReference).toList())
                .build();
    }

    /** {@link #shell} with a default thumbnail. */
    public static AssetAdministrationShell shellWithThumbnail(String id, String idShort) {
        var shell = shell(id, idShort);
        shell.getAssetInformation().setDefaultThumbnail(new DefaultResource.Builder().path("thumbnail.png")
                .contentType("image/png").build());
        return shell;
    }

    /** A model reference to a submodel. */
    public static Reference submodelReference(String submodelId) {
        return new DefaultReference.Builder().type(ReferenceTypes.MODEL_REFERENCE)
                .keys(new DefaultKey.Builder().type(KeyTypes.SUBMODEL).value(submodelId).build()).build();
    }

    /** An external reference with one global key. */
    public static Reference globalReference(String value) {
        return new DefaultReference.Builder().type(ReferenceTypes.EXTERNAL_REFERENCE)
                .keys(new DefaultKey.Builder().type(KeyTypes.GLOBAL_REFERENCE).value(value).build()).build();
    }

    /**
     * A concept description; with {@code isCaseOf} (an external reference) and IEC 61360 content if
     * {@code isCaseOf} is not {@code null}.
     */
    public static ConceptDescription conceptDescription(String id, String idShort, String isCaseOf) {
        var builder = new DefaultConceptDescription.Builder().id(id).idShort(idShort);
        if (isCaseOf != null) {
            builder.isCaseOf(globalReference(isCaseOf))
                    .embeddedDataSpecifications(new DefaultEmbeddedDataSpecification.Builder()
                            .dataSpecification(globalReference(IEC61360))
                            .dataSpecificationContent(new DefaultDataSpecificationIec61360.Builder()
                                    .preferredName(new DefaultLangStringPreferredNameTypeIec61360.Builder()
                                            .language("en").text(idShort).build())
                                    .build())
                            .build());
        }
        return builder.build();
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

`aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/provider/ConceptDescriptionFilter.java` (new, complete content):

```java
package org.eclipse.slm.aas.server.core.provider;

import org.eclipse.digitaltwin.aas4j.v3.model.ConceptDescription;
import org.eclipse.digitaltwin.aas4j.v3.model.Key;
import org.eclipse.digitaltwin.aas4j.v3.model.Reference;

import java.util.List;
import java.util.Objects;

/**
 * The filter query parameters of {@code GET /concept-descriptions}, already decoded. Immutable. A final class with
 * accessors rather than a record, so that further filters can be added without breaking providers.
 *
 * <p>On the wire {@code isCaseOf} and {@code dataSpecificationRef} are the Base64URL (UTF-8) of a {@code Reference} in
 * AAS JSON, e.g. {@code {"type":"ExternalReference","keys":[{"type":"GlobalReference","value":"0173-1#02-AAA123#001"}]}}.
 * References are compared by their type and their keys (type and value, in order); {@code referredSemanticId} is
 * ignored.
 */
public final class ConceptDescriptionFilter {

    private static final ConceptDescriptionFilter NONE = new ConceptDescriptionFilter(null, null, null);

    private final String idShort;
    private final Reference isCaseOf;
    private final Reference dataSpecificationRef;

    private ConceptDescriptionFilter(String idShort, Reference isCaseOf, Reference dataSpecificationRef) {
        this.idShort = idShort;
        this.isCaseOf = isCaseOf;
        this.dataSpecificationRef = dataSpecificationRef;
    }

    /** No filter. */
    public static ConceptDescriptionFilter none() {
        return NONE;
    }

    public static Builder builder() {
        return new Builder();
    }

    /** The concept description's idShort, or {@code null} for no filter. */
    public String idShort() {
        return idShort;
    }

    /** A reference the concept description must have in {@code isCaseOf}, or {@code null}. Do not modify it. */
    public Reference isCaseOf() {
        return isCaseOf;
    }

    /**
     * A reference that must be the {@code dataSpecification} of one of the concept description's
     * {@code embeddedDataSpecifications}, or {@code null}. Do not modify it.
     */
    public Reference dataSpecificationRef() {
        return dataSpecificationRef;
    }

    /** A copy with this idShort ({@code null}: no filter). */
    public ConceptDescriptionFilter withIdShort(String idShort) {
        return new ConceptDescriptionFilter(idShort, isCaseOf, dataSpecificationRef);
    }

    /** A copy with this isCaseOf reference ({@code null}: no filter). */
    public ConceptDescriptionFilter withIsCaseOf(Reference isCaseOf) {
        return new ConceptDescriptionFilter(idShort, isCaseOf, dataSpecificationRef);
    }

    /** A copy with this data specification reference ({@code null}: no filter). */
    public ConceptDescriptionFilter withDataSpecificationRef(Reference dataSpecificationRef) {
        return new ConceptDescriptionFilter(idShort, isCaseOf, dataSpecificationRef);
    }

    /** Whether no filter is set. */
    public boolean isEmpty() {
        return idShort == null && isCaseOf == null && dataSpecificationRef == null;
    }

    /** Whether a concept description passes all set filters. */
    public boolean matches(ConceptDescription conceptDescription) {
        Objects.requireNonNull(conceptDescription, "conceptDescription");
        if (idShort != null && !idShort.equals(conceptDescription.getIdShort())) {
            return false;
        }
        if (isCaseOf != null && (conceptDescription.getIsCaseOf() == null
                || conceptDescription.getIsCaseOf().stream().noneMatch(r -> sameReference(r, isCaseOf)))) {
            return false;
        }
        return dataSpecificationRef == null || (conceptDescription.getEmbeddedDataSpecifications() != null
                && conceptDescription.getEmbeddedDataSpecifications().stream()
                .filter(Objects::nonNull)
                .anyMatch(e -> sameReference(e.getDataSpecification(), dataSpecificationRef)));
    }

    /** Same type and the same keys (type and value) in the same order. */
    static boolean sameReference(Reference a, Reference b) {
        if (a == null || b == null || a.getType() != b.getType()) {
            return false;
        }
        return keys(a).equals(keys(b));
    }

    private static List<String> keys(Reference reference) {
        if (reference.getKeys() == null) {
            return List.of();
        }
        return reference.getKeys().stream().map(ConceptDescriptionFilter::key).toList();
    }

    private static String key(Key key) {
        return key == null ? "null" : key.getType() + "\u0000" + key.getValue();
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof ConceptDescriptionFilter other && Objects.equals(idShort, other.idShort)
                && equalReferences(isCaseOf, other.isCaseOf)
                && equalReferences(dataSpecificationRef, other.dataSpecificationRef);
    }

    private static boolean equalReferences(Reference a, Reference b) {
        return a == null ? b == null : sameReference(a, b);
    }

    @Override
    public int hashCode() {
        return Objects.hash(idShort, isCaseOf == null ? null : keys(isCaseOf),
                dataSpecificationRef == null ? null : keys(dataSpecificationRef));
    }

    @Override
    public String toString() {
        return "ConceptDescriptionFilter[idShort=" + idShort + ", isCaseOf=" + describe(isCaseOf)
                + ", dataSpecificationRef=" + describe(dataSpecificationRef) + "]";
    }

    /** The key values, e.g. {@code [0173-1#02-AAA123#001]}. */
    private static String describe(Reference reference) {
        return reference == null || reference.getKeys() == null ? null
                : reference.getKeys().stream().map(k -> k == null ? null : k.getValue()).toList().toString();
    }

    /** Builder of {@link ConceptDescriptionFilter}. */
    public static final class Builder {

        private String idShort;
        private Reference isCaseOf;
        private Reference dataSpecificationRef;

        private Builder() {
        }

        public Builder idShort(String idShort) {
            this.idShort = idShort;
            return this;
        }

        public Builder isCaseOf(Reference isCaseOf) {
            this.isCaseOf = isCaseOf;
            return this;
        }

        public Builder dataSpecificationRef(Reference dataSpecificationRef) {
            this.dataSpecificationRef = dataSpecificationRef;
            return this;
        }

        public ConceptDescriptionFilter build() {
            return new ConceptDescriptionFilter(idShort, isCaseOf, dataSpecificationRef);
        }
    }
}
```

`aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/provider/ConceptDescriptionProvider.java` (new, complete content):

```java
package org.eclipse.slm.aas.server.core.provider;

import org.eclipse.digitaltwin.aas4j.v3.model.ConceptDescription;
import org.eclipse.slm.aas.core.paging.Page;
import org.eclipse.slm.aas.core.paging.PageRequest;

import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * Supplies concept descriptions, for example those of the semantic ids an application's submodels use. Registered
 * on an {@code AasEndpoint}; the first provider whose {@link #handles(String)} returns {@code true} answers a request
 * for an id. The same rules as for {@link SubmodelProvider} apply: thread-safe, never modified by the SDK, not found
 * is {@code Optional.empty()}, domain errors are {@code AasServerException}s, cursors are bound to the class name.
 */
public interface ConceptDescriptionProvider {

    /** Whether this provider is responsible for the id. Must be cheap and must not throw. */
    boolean handles(String conceptDescriptionId);

    /** The concept description, or empty if it does not exist (404). Only called if {@link #handles} is true. */
    Optional<ConceptDescription> getConceptDescription(String conceptDescriptionId, RequestContext ctx);

    /**
     * The concept descriptions this provider lists in {@code GET /concept-descriptions} and in {@code /serialization};
     * paging, cursors and filters as for
     * {@link SubmodelProvider#listSubmodels(SubmodelFilter, PageRequest, RequestContext)}. Default: none.
     */
    default Page<ConceptDescription> listConceptDescriptions(ConceptDescriptionFilter filter, PageRequest page,
                                                             RequestContext ctx) {
        return new Page<>(List.of(), Optional.empty());
    }

    /**
     * The filters {@link #listConceptDescriptions} applies itself ({@link FilterParameter#ID_SHORT},
     * {@link FilterParameter#IS_CASE_OF}, {@link FilterParameter#DATA_SPECIFICATION_REF}); the SDK applies the
     * others. Default: none.
     */
    default Set<FilterParameter> supportedFilters() {
        return Set.of();
    }
}
```

`aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/provider/FilterParameter.java` (patch):

```diff
diff --git a/aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/provider/FilterParameter.java b/aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/provider/FilterParameter.java
index 6cde674..38a6015 100644
--- a/aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/provider/FilterParameter.java
+++ b/aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/provider/FilterParameter.java
@@ -2,12 +2,19 @@ package org.eclipse.slm.aas.server.core.provider;
 
 /**
  * Query parameters of the list endpoints that a provider may apply itself (see
- * {@link SubmodelProvider#supportedFilters()}). The SDK applies every filter a provider does not declare to that
- * provider's results.
+ * {@link SubmodelProvider#supportedFilters()}, {@link ShellProvider#supportedFilters()} and
+ * {@link ConceptDescriptionProvider#supportedFilters()}). The SDK applies every filter a provider does not declare to
+ * that provider's results.
  */
 public enum FilterParameter {
     /** {@code semanticId} of {@code GET /submodels}. */
     SEMANTIC_ID,
-    /** {@code idShort} of {@code GET /submodels} (and, from phase 3, of {@code GET /shells}). */
-    ID_SHORT
+    /** {@code idShort} of {@code GET /submodels}, {@code GET /shells} and {@code GET /concept-descriptions}. */
+    ID_SHORT,
+    /** {@code assetIds} of {@code GET /shells}. */
+    ASSET_IDS,
+    /** {@code isCaseOf} of {@code GET /concept-descriptions}. */
+    IS_CASE_OF,
+    /** {@code dataSpecificationRef} of {@code GET /concept-descriptions}. */
+    DATA_SPECIFICATION_REF
 }
```

`aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/provider/ShellFilter.java` (new, complete content):

```java
package org.eclipse.slm.aas.server.core.provider;

import org.eclipse.digitaltwin.aas4j.v3.model.AssetAdministrationShell;
import org.eclipse.digitaltwin.aas4j.v3.model.SpecificAssetId;

import java.util.List;
import java.util.Objects;

/**
 * The filter query parameters of {@code GET /shells} and {@code GET /shells/$reference}, already decoded. Immutable.
 * A final class with accessors rather than a record, so that further filters can be added without breaking
 * providers.
 *
 * <p>On the wire every {@code assetIds} value is the Base64URL (UTF-8, padding optional) of one
 * {@code SpecificAssetId} in AAS JSON, e.g. {@code {"name":"serialNumber","value":"4711"}} (V3.0.1 and later; the SDK
 * also accepts the Base64URL of a JSON array of them). A global asset id is the specific asset id named
 * {@value #GLOBAL_ASSET_ID}.
 */
public final class ShellFilter {

    /** The name under which a filter asset id matches the shell's {@code assetInformation.globalAssetId}. */
    public static final String GLOBAL_ASSET_ID = "globalAssetId";

    private static final ShellFilter NONE = new ShellFilter(List.of(), null);

    private final List<SpecificAssetId> assetIds;
    private final String idShort;

    private ShellFilter(List<SpecificAssetId> assetIds, String idShort) {
        this.assetIds = List.copyOf(assetIds);
        this.idShort = idShort;
    }

    /** No filter. */
    public static ShellFilter none() {
        return NONE;
    }

    public static Builder builder() {
        return new Builder();
    }

    /**
     * The requested asset ids (all must match); empty for no filter. Only their {@code name} and {@code value} are
     * compared. Do not modify them.
     */
    public List<SpecificAssetId> assetIds() {
        return assetIds;
    }

    /** The shell's idShort, or {@code null} for no filter. */
    public String idShort() {
        return idShort;
    }

    /** A copy with these asset ids (empty: no filter). */
    public ShellFilter withAssetIds(List<SpecificAssetId> assetIds) {
        return new ShellFilter(Objects.requireNonNull(assetIds, "assetIds"), idShort);
    }

    /** A copy with this idShort ({@code null}: no filter). */
    public ShellFilter withIdShort(String idShort) {
        return new ShellFilter(assetIds, idShort);
    }

    /** Whether no filter is set. */
    public boolean isEmpty() {
        return assetIds.isEmpty() && idShort == null;
    }

    /**
     * Whether a shell passes all set filters: every asset id matches, either as {@value #GLOBAL_ASSET_ID} the
     * shell's global asset id, or a specific asset id of the shell with the same name and value; {@code idShort}
     * must be equal.
     */
    public boolean matches(AssetAdministrationShell shell) {
        Objects.requireNonNull(shell, "shell");
        if (idShort != null && !idShort.equals(shell.getIdShort())) {
            return false;
        }
        var info = shell.getAssetInformation();
        for (var assetId : assetIds) {
            if (info == null) {
                return false;
            }
            var name = assetId.getName();
            var value = assetId.getValue();
            var global = GLOBAL_ASSET_ID.equals(name) && value != null && value.equals(info.getGlobalAssetId());
            var specific = info.getSpecificAssetIds() != null && info.getSpecificAssetIds().stream()
                    .filter(Objects::nonNull)
                    .anyMatch(s -> Objects.equals(name, s.getName()) && Objects.equals(value, s.getValue()));
            if (!global && !specific) {
                return false;
            }
        }
        return true;
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof ShellFilter other && names(assetIds).equals(names(other.assetIds))
                && Objects.equals(idShort, other.idShort);
    }

    @Override
    public int hashCode() {
        return Objects.hash(names(assetIds), idShort);
    }

    @Override
    public String toString() {
        return "ShellFilter[assetIds=" + names(assetIds) + ", idShort=" + idShort + "]";
    }

    /** {@code name=value} of each asset id, the part the filter compares. */
    private static List<String> names(List<SpecificAssetId> assetIds) {
        return assetIds.stream().map(a -> a.getName() + "=" + a.getValue()).toList();
    }

    /** Builder of {@link ShellFilter}. */
    public static final class Builder {

        private List<SpecificAssetId> assetIds = List.of();
        private String idShort;

        private Builder() {
        }

        public Builder assetIds(List<SpecificAssetId> assetIds) {
            this.assetIds = Objects.requireNonNull(assetIds, "assetIds");
            return this;
        }

        public Builder idShort(String idShort) {
            this.idShort = idShort;
            return this;
        }

        public ShellFilter build() {
            return new ShellFilter(assetIds, idShort);
        }
    }
}
```

`aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/provider/ShellProvider.java` (new, complete content):

```java
package org.eclipse.slm.aas.server.core.provider;

import org.eclipse.digitaltwin.aas4j.v3.model.AssetAdministrationShell;
import org.eclipse.slm.aas.core.paging.Page;
import org.eclipse.slm.aas.core.paging.PageRequest;

import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * Supplies the Asset Administration Shells of one kind of entity, for example "the shell of any resource": the
 * provider derives the entity from the requested id and generates the shell. Registered on an {@code AasEndpoint};
 * the first provider whose {@link #handles(String)} returns {@code true} answers a request for an id.
 *
 * <p>The submodel references of a shell are those of {@link #getShell} plus the ids that the endpoint's submodel
 * providers contribute through {@link SubmodelProvider#submodelIdsOf(String, RequestContext)}; a shell provider
 * therefore only lists the references it knows itself.
 *
 * <p>Implementations must be thread-safe. They return AAS4J model objects and may cache them: the SDK never
 * modifies what a provider returns. Not found is {@code Optional.empty()}; domain errors are
 * {@code AasServerException}s (for example {@code ForbiddenException}); any other exception becomes a 500.
 * Cursors of {@link #listShells list requests} are bound to the provider's class name, as for
 * {@link SubmodelProvider}.
 *
 * <p>For the common case "id prefix + entity key" extend {@link TypedShellProvider}.
 */
public interface ShellProvider {

    /**
     * Whether this provider is responsible for the shell id. Must be cheap and must not throw: the SDK asks the
     * providers in registration order and the first one that answers {@code true} serves the request.
     */
    boolean handles(String shellId);

    /**
     * The shell with this id, or empty if it does not exist (answered with 404). Only called if
     * {@link #handles(String)} returned {@code true}.
     */
    Optional<AssetAdministrationShell> getShell(String shellId, RequestContext ctx);

    /**
     * The shells this provider lists in {@code GET /shells}. Listable sources override this; otherwise the shells
     * are reachable by id only. Paging, cursors and filters work exactly as for
     * {@link SubmodelProvider#listSubmodels(SubmodelFilter, PageRequest, RequestContext)}: without native paging return
     * everything without a cursor (the SDK sorts by id and pages); with native paging return at most
     * {@code page.limit()} shells and your own cursor. Shells without id are left out of lists (and logged).
     */
    default Page<AssetAdministrationShell> listShells(ShellFilter filter, PageRequest page, RequestContext ctx) {
        return new Page<>(List.of(), Optional.empty());
    }

    /**
     * The filters {@link #listShells} applies itself ({@link FilterParameter#ASSET_IDS},
     * {@link FilterParameter#ID_SHORT}); the SDK applies the others. Default: none.
     */
    default Set<FilterParameter> supportedFilters() {
        return Set.of();
    }
}
```

`aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/provider/TypedShellProvider.java` (new, complete content):

```java
package org.eclipse.slm.aas.server.core.provider;

import org.eclipse.digitaltwin.aas4j.v3.model.AssetAdministrationShell;

import java.util.Objects;
import java.util.Optional;

/**
 * Base class for the common case "shell of an entity type with an id prefix and an entity key": the shell id is
 * {@code prefix + formatKey(key)}, e.g. {@code Resource_<uuid>}. The prefix is matched exactly and the rest is parsed
 * as a whole, so the key itself may contain the separator.
 *
 * <pre>{@code
 * class ResourceShellProvider extends TypedShellProvider<UUID> {
 *     ResourceShellProvider() { super("Resource_"); }
 *     protected Optional<UUID> parseKey(String rest) { ... }          // invalid -> not this provider's id
 *     protected String formatKey(UUID key) { return key.toString(); }
 *     protected Optional<AssetAdministrationShell> generate(UUID key, RequestContext ctx) { ... }
 * }
 * provider.shellId(resourceId);   // "Resource_<uuid>"
 * }</pre>
 *
 * @param <K> the entity key type
 */
public abstract class TypedShellProvider<K> implements ShellProvider {

    private final String idPrefix;

    /**
     * @param idPrefix the prefix of every shell id of this type, e.g. {@code Resource_}; not blank
     */
    protected TypedShellProvider(String idPrefix) {
        Objects.requireNonNull(idPrefix, "idPrefix");
        if (idPrefix.isBlank()) {
            throw new IllegalArgumentException("idPrefix must not be blank");
        }
        this.idPrefix = idPrefix;
    }

    public final String idPrefix() {
        return idPrefix;
    }

    /** The shell id of an entity: {@code idPrefix + formatKey(key)}. */
    public final String shellId(K key) {
        return idPrefix + formatKey(Objects.requireNonNull(key, "key"));
    }

    /** The entity key of a shell id, or empty if the id does not belong to this type. */
    public final Optional<K> key(String shellId) {
        if (shellId == null || !shellId.startsWith(idPrefix)) {
            return Optional.empty();
        }
        return parseKey(shellId.substring(idPrefix.length()));
    }

    /** {@code true} if the id has this provider's prefix and a parsable key. */
    @Override
    public boolean handles(String shellId) {
        return key(shellId).isPresent();
    }

    @Override
    public final Optional<AssetAdministrationShell> getShell(String shellId, RequestContext ctx) {
        return key(shellId).flatMap(key -> generate(key, ctx));
    }

    /** Parses the part of the id after the prefix; empty if it is not a valid key (never throws). */
    protected abstract Optional<K> parseKey(String rest);

    /** Formats a key so that {@link #parseKey(String)} gives it back. */
    protected abstract String formatKey(K key);

    /** Generates the shell of an entity, or empty if the entity does not exist. */
    protected abstract Optional<AssetAdministrationShell> generate(K key, RequestContext ctx);
}
```

- [ ] **Step 4: Run the tests**

```bash
mvn -B verify -Dgpg.skip=true -pl aas.server/aas.server.core -am \
    -Dtest='org.eclipse.slm.aas.server.**' -Dsurefire.failIfNoSpecifiedTests=false \
    2>&1 | grep -E 'Tests run: [0-9]+, Failures: [0-9]+, Errors: [0-9]+, Skipped: [0-9]+$|BUILD'
```

Expected: the last `Tests run` line is `Tests run: 147, Failures: 0, Errors: 0, Skipped: 0`, then `BUILD SUCCESS`.

- [ ] **Step 5: Commit**

```bash
git add aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/provider/ConceptDescriptionFilter.java \
        aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/provider/ConceptDescriptionProvider.java \
        aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/provider/FilterParameter.java \
        aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/provider/ShellFilter.java \
        aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/provider/ShellProvider.java \
        aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/provider/TypedShellProvider.java \
        aas.server/aas.server.core/src/test/java/org/eclipse/slm/aas/server/core/provider/ConceptDescriptionFilterTest.java \
        aas.server/aas.server.core/src/test/java/org/eclipse/slm/aas/server/core/provider/ShellFilterTest.java \
        aas.server/aas.server.core/src/test/java/org/eclipse/slm/aas/server/core/provider/TypedShellProviderTest.java \
        aas.server/aas.server.core/src/test/java/org/eclipse/slm/aas/server/core/testing/TestShells.java
git commit -m "feat(server): Add the shell and concept description provider SPI with filters"
```

### Task 3: Endpoint registration, AAS Service form and URL builders

`AasEndpoint` gets the shell and concept description providers, the AAS Service form (Decision 2) and the URL builders (Decision 12). The handler does not route the new APIs yet (Task 4), so an endpoint with only shell providers builds but serves nothing new. `TestProviders` gains `FixedShells` and `FixedConceptDescriptions`.

**Files:**
- Modify: `aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/endpoint/AasEndpoint.java`
- Modify: `aas.server/aas.server.core/src/test/java/org/eclipse/slm/aas/server/core/endpoint/AasEndpointTest.java`
- Modify: `aas.server/aas.server.core/src/test/java/org/eclipse/slm/aas/server/core/testing/TestProviders.java`

- [ ] **Step 1: Write the failing tests**

Apply the patches with `git apply` (or make the same edits by hand) and create the new files exactly as shown.

`aas.server/aas.server.core/src/test/java/org/eclipse/slm/aas/server/core/endpoint/AasEndpointTest.java` (patch):

```diff
diff --git a/aas.server/aas.server.core/src/test/java/org/eclipse/slm/aas/server/core/endpoint/AasEndpointTest.java b/aas.server/aas.server.core/src/test/java/org/eclipse/slm/aas/server/core/endpoint/AasEndpointTest.java
index 0e37ca4..4505427 100644
--- a/aas.server/aas.server.core/src/test/java/org/eclipse/slm/aas/server/core/endpoint/AasEndpointTest.java
+++ b/aas.server/aas.server.core/src/test/java/org/eclipse/slm/aas/server/core/endpoint/AasEndpointTest.java
@@ -24,6 +24,9 @@ class AasEndpointTest {
         assertThat(endpoint.listErrorPolicy()).isEqualTo(ListErrorPolicy.FAIL);
         assertThat(endpoint.externalBaseUrl()).isEmpty();
         assertThat(endpoint.submodelProviders()).containsExactly(provider);
+        assertThat(endpoint.shellProviders()).isEmpty();
+        assertThat(endpoint.conceptDescriptionProviders()).isEmpty();
+        assertThat(endpoint.hasAasService()).isFalse();
     }
 
     @Test
@@ -43,9 +46,68 @@ class AasEndpointTest {
                 .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("offeringId");
     }
 
+    @Test
+    void buildsShellSuperpathConceptDescriptionAndAasServiceUrls() {
+        var shells = new TestProviders.FixedShells();
+        var cds = new TestProviders.FixedConceptDescriptions();
+        var endpoint = AasEndpoint.builder("/t/{tenant}").shells(shells).submodels(provider).conceptDescriptions(cds)
+                .aasService("urn:aas:1").build();
+        var base = URI.create("http://h");
+        var vars = Map.of("tenant", "a b");
+
+        assertThat(endpoint.shellUrl(base, vars, "urn:aas:1")).isEqualTo("http://h/t/a%20b/shells/dXJuOmFhczox");
+        assertThat(endpoint.superpathSubmodelUrl(base, vars, "urn:aas:1", "a"))
+                .isEqualTo("http://h/t/a%20b/shells/dXJuOmFhczox/submodels/YQ");
+        assertThat(endpoint.conceptDescriptionUrl(base, vars, "a")).isEqualTo("http://h/t/a%20b/concept-descriptions/YQ");
+        assertThat(endpoint.aasServiceUrl(base, vars)).isEqualTo("http://h/t/a%20b/aas");
+        assertThat(endpoint.aasServiceSubmodelUrl(base, vars, "a")).isEqualTo("http://h/t/a%20b/aas/submodels/YQ");
+        var ctx = RequestContext.builder().apiVersion(ApiVersion.V3_2).externalBaseUrl(base)
+                .pathVariables(Map.of("tenant", "x")).build();
+        assertThat(endpoint.shellUrl(ctx, "a")).isEqualTo("http://h/t/x/shells/YQ");
+        assertThat(endpoint.superpathSubmodelUrl(ctx, "a", "b")).isEqualTo("http://h/t/x/shells/YQ/submodels/Yg");
+        assertThat(endpoint.conceptDescriptionUrl(ctx, "a")).isEqualTo("http://h/t/x/concept-descriptions/YQ");
+        assertThat(endpoint.aasServiceUrl(ctx)).isEqualTo("http://h/t/x/aas");
+        assertThat(endpoint.aasServiceSubmodelUrl(ctx, "b")).isEqualTo("http://h/t/x/aas/submodels/Yg");
+        assertThat(endpoint.aasServiceShellId(ctx)).contains("urn:aas:1");
+    }
+
+    @Test
+    void urlsOfApisTheEndpointDoesNotServeAreRefused() {
+        var submodelsOnly = AasEndpoint.builder("/api").submodels(provider).build();
+        var shellsOnly = AasEndpoint.builder("/api").shells(new TestProviders.FixedShells()).build();
+        var base = URI.create("http://h");
+
+        assertThatThrownBy(() -> submodelsOnly.shellUrl(base, Map.of(), "a")).isInstanceOf(IllegalStateException.class)
+                .hasMessageContaining("/shells");
+        assertThatThrownBy(() -> submodelsOnly.aasServiceUrl(base, Map.of())).isInstanceOf(IllegalStateException.class);
+        assertThatThrownBy(() -> submodelsOnly.conceptDescriptionUrl(base, Map.of(), "a"))
+                .isInstanceOf(IllegalStateException.class);
+        assertThatThrownBy(() -> shellsOnly.submodelUrl(base, Map.of(), "a")).isInstanceOf(IllegalStateException.class);
+        assertThat(submodelsOnly.hasAasService()).isFalse();
+        assertThat(submodelsOnly.aasServiceShellId(RequestContext.of(ApiVersion.V3_2))).isEmpty();
+    }
+
+    @Test
+    void theAasServiceFormNeedsAShellProviderAndMayDependOnTheRequest() {
+        assertThatThrownBy(() -> AasEndpoint.builder("/api").submodels(provider).aasService("urn:aas:1").build())
+                .isInstanceOf(IllegalStateException.class).hasMessageContaining("shell provider");
+        assertThatThrownBy(() -> AasEndpoint.builder("/api").aasService(" ")).isInstanceOf(IllegalArgumentException.class);
+        var perResource = AasEndpoint.builder("/resources/{id}").shells(new TestProviders.FixedShells())
+                .aasService(ctx -> ctx.pathVariables().get("id").equals("none") ? null : "Resource_"
+                        + ctx.pathVariables().get("id")).build();
+        var ctx = RequestContext.builder().apiVersion(ApiVersion.V3_2).pathVariables(Map.of("id", "7")).build();
+        var none = RequestContext.builder().apiVersion(ApiVersion.V3_2).pathVariables(Map.of("id", "none")).build();
+
+        assertThat(perResource.aasServiceShellId(ctx)).contains("Resource_7");
+        assertThat(perResource.aasServiceShellId(none)).isEmpty();
+        assertThat(perResource.toString()).contains("shellProviders=1").contains("aasService");
+    }
+
     @Test
     void rejectsEndpointsWithoutProvidersAndRelativeExternalUrls() {
         assertThatThrownBy(() -> AasEndpoint.builder("/api").build()).isInstanceOf(IllegalStateException.class);
+        assertThat(AasEndpoint.builder("/api").conceptDescriptions(new TestProviders.FixedConceptDescriptions()).build()
+                .conceptDescriptionProviders()).hasSize(1);
         assertThatThrownBy(() -> AasEndpoint.builder("/api").externalBaseUrl(URI.create("/relative")))
                 .isInstanceOf(IllegalArgumentException.class);
     }
```

`aas.server/aas.server.core/src/test/java/org/eclipse/slm/aas/server/core/testing/TestProviders.java` (patch):

```diff
diff --git a/aas.server/aas.server.core/src/test/java/org/eclipse/slm/aas/server/core/testing/TestProviders.java b/aas.server/aas.server.core/src/test/java/org/eclipse/slm/aas/server/core/testing/TestProviders.java
index 4045d8c..5843caf 100644
--- a/aas.server/aas.server.core/src/test/java/org/eclipse/slm/aas/server/core/testing/TestProviders.java
+++ b/aas.server/aas.server.core/src/test/java/org/eclipse/slm/aas/server/core/testing/TestProviders.java
@@ -1,10 +1,16 @@
 package org.eclipse.slm.aas.server.core.testing;
 
+import org.eclipse.digitaltwin.aas4j.v3.model.AssetAdministrationShell;
+import org.eclipse.digitaltwin.aas4j.v3.model.ConceptDescription;
 import org.eclipse.digitaltwin.aas4j.v3.model.Submodel;
 import org.eclipse.slm.aas.core.paging.Page;
 import org.eclipse.slm.aas.core.paging.PageRequest;
+import org.eclipse.slm.aas.server.core.provider.ConceptDescriptionFilter;
+import org.eclipse.slm.aas.server.core.provider.ConceptDescriptionProvider;
 import org.eclipse.slm.aas.server.core.provider.FilterParameter;
 import org.eclipse.slm.aas.server.core.provider.RequestContext;
+import org.eclipse.slm.aas.server.core.provider.ShellFilter;
+import org.eclipse.slm.aas.server.core.provider.ShellProvider;
 import org.eclipse.slm.aas.server.core.provider.SubmodelFilter;
 import org.eclipse.slm.aas.server.core.provider.SubmodelProvider;
 
@@ -16,7 +22,7 @@ import java.util.Optional;
 import java.util.Set;
 import java.util.concurrent.CopyOnWriteArrayList;
 
-/** Submodel providers for the core tests. */
+/** Shell, submodel and concept description providers for the core tests. */
 public final class TestProviders {
 
     private TestProviders() {
@@ -144,4 +150,62 @@ public final class TestProviders {
             throw failure;
         }
     }
+
+    /** Serves fixed shells by id and lists all of them without paging, in insertion order; records the contexts. */
+    public static class FixedShells implements ShellProvider {
+
+        private final Map<String, AssetAdministrationShell> shells = new LinkedHashMap<>();
+        public final List<RequestContext> contexts = new CopyOnWriteArrayList<>();
+
+        public FixedShells(AssetAdministrationShell... shells) {
+            for (var shell : shells) {
+                this.shells.put(shell.getId(), shell);
+            }
+        }
+
+        @Override
+        public boolean handles(String shellId) {
+            return shells.containsKey(shellId);
+        }
+
+        @Override
+        public Optional<AssetAdministrationShell> getShell(String shellId, RequestContext ctx) {
+            contexts.add(ctx);
+            return Optional.ofNullable(shells.get(shellId));
+        }
+
+        @Override
+        public Page<AssetAdministrationShell> listShells(ShellFilter filter, PageRequest page, RequestContext ctx) {
+            contexts.add(ctx);
+            return new Page<>(List.copyOf(shells.values()), Optional.empty());
+        }
+    }
+
+    /** Serves fixed concept descriptions by id and lists all of them without paging, in insertion order. */
+    public static class FixedConceptDescriptions implements ConceptDescriptionProvider {
+
+        private final Map<String, ConceptDescription> conceptDescriptions = new LinkedHashMap<>();
+
+        public FixedConceptDescriptions(ConceptDescription... conceptDescriptions) {
+            for (var conceptDescription : conceptDescriptions) {
+                this.conceptDescriptions.put(conceptDescription.getId(), conceptDescription);
+            }
+        }
+
+        @Override
+        public boolean handles(String conceptDescriptionId) {
+            return conceptDescriptions.containsKey(conceptDescriptionId);
+        }
+
+        @Override
+        public Optional<ConceptDescription> getConceptDescription(String conceptDescriptionId, RequestContext ctx) {
+            return Optional.ofNullable(conceptDescriptions.get(conceptDescriptionId));
+        }
+
+        @Override
+        public Page<ConceptDescription> listConceptDescriptions(ConceptDescriptionFilter filter, PageRequest page,
+                                                                RequestContext ctx) {
+            return new Page<>(List.copyOf(conceptDescriptions.values()), Optional.empty());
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

`aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/endpoint/AasEndpoint.java` (patch):

```diff
diff --git a/aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/endpoint/AasEndpoint.java b/aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/endpoint/AasEndpoint.java
index a97dfa0..177cd94 100644
--- a/aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/endpoint/AasEndpoint.java
+++ b/aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/endpoint/AasEndpoint.java
@@ -3,7 +3,9 @@ package org.eclipse.slm.aas.server.core.endpoint;
 import org.eclipse.slm.aas.core.id.IdEncoder;
 import org.eclipse.slm.aas.core.version.ApiVersion;
 import org.eclipse.slm.aas.server.core.internal.routing.RouteParser;
+import org.eclipse.slm.aas.server.core.provider.ConceptDescriptionProvider;
 import org.eclipse.slm.aas.server.core.provider.RequestContext;
+import org.eclipse.slm.aas.server.core.provider.ShellProvider;
 import org.eclipse.slm.aas.server.core.provider.SubmodelProvider;
 
 import java.net.URI;
@@ -12,6 +14,7 @@ import java.util.List;
 import java.util.Map;
 import java.util.Objects;
 import java.util.Optional;
+import java.util.function.Function;
 
 /**
  * One AAS API endpoint of an application: a base path (which may contain variables), an API version and the
@@ -21,27 +24,44 @@ import java.util.Optional;
  * <pre>{@code
  * AasEndpoint.builder("/services/offerings/{offeringId}/versions")
  *         .apiVersion(ApiVersion.V3_0)
+ *         .shells(offeringVersionShells)
  *         .submodels(softwareNameplate, requirements)
+ *         .conceptDescriptions(cds)
  *         .listErrors(ListErrorPolicy.SKIP_AND_LOG)
  *         .externalBaseUrl(URI.create("https://slm.example.com/service-management"))   // optional
  *         .build();
+ *
+ * AasEndpoint.builder("/resources/types")       // a single-shell endpoint: /resources/types/aas, /aas/submodels/…
+ *         .shells(resourceTypesShell)
+ *         .submodels(resourceTypeSubmodels)
+ *         .aasService(ResourceTypesShellProvider.SHELL_ID)
+ *         .build();
  * }</pre>
  *
- * <p>Phase 2 serves the Submodel Repository read profile ({@code /submodels/…}), {@code /description} and
- * {@code /serialization}; shells and concept descriptions follow in phase 3.
+ * <p>The endpoint serves the read profiles of what it has: with submodel providers the Submodel Repository
+ * ({@code /submodels/…}), with shell providers the AAS Repository ({@code /shells/…}, including the superpaths
+ * {@code /shells/{aasId}/submodels/{smId}/…}), with {@link Builder#aasService(String) aasService} the AAS Service
+ * of one shell ({@code /aas/…}), with concept description providers the Concept Description Repository
+ * ({@code /concept-descriptions/…}); always {@code /description} and {@code /serialization}.
  */
 public final class AasEndpoint {
 
     private final BasePath basePath;
     private final ApiVersion apiVersion;
+    private final List<ShellProvider> shellProviders;
     private final List<SubmodelProvider> submodelProviders;
+    private final List<ConceptDescriptionProvider> conceptDescriptionProviders;
+    private final Function<RequestContext, String> aasServiceShellId;
     private final ListErrorPolicy listErrorPolicy;
     private final URI externalBaseUrl;
 
     private AasEndpoint(Builder builder) {
         this.basePath = builder.basePath;
         this.apiVersion = builder.apiVersion;
+        this.shellProviders = List.copyOf(builder.shellProviders);
         this.submodelProviders = List.copyOf(builder.submodelProviders);
+        this.conceptDescriptionProviders = List.copyOf(builder.conceptDescriptionProviders);
+        this.aasServiceShellId = builder.aasServiceShellId;
         this.listErrorPolicy = builder.listErrorPolicy;
         this.externalBaseUrl = builder.externalBaseUrl;
     }
@@ -65,11 +85,37 @@ public final class AasEndpoint {
         return apiVersion;
     }
 
+    /** The shell providers in registration order (the first that handles an id wins). */
+    public List<ShellProvider> shellProviders() {
+        return shellProviders;
+    }
+
     /** The submodel providers in registration order (the first that handles an id wins). */
     public List<SubmodelProvider> submodelProviders() {
         return submodelProviders;
     }
 
+    /** The concept description providers in registration order (the first that handles an id wins). */
+    public List<ConceptDescriptionProvider> conceptDescriptionProviders() {
+        return conceptDescriptionProviders;
+    }
+
+    /** Whether the endpoint serves the AAS Service form {@code /aas/…} (see {@link Builder#aasService(String)}). */
+    public boolean hasAasService() {
+        return aasServiceShellId != null;
+    }
+
+    /**
+     * The id of the shell that {@code /aas/…} serves for this request, or empty if the endpoint has no AAS Service
+     * form or the configured function returned {@code null} or a blank id.
+     */
+    public Optional<String> aasServiceShellId(RequestContext ctx) {
+        if (aasServiceShellId == null) {
+            return Optional.empty();
+        }
+        return Optional.ofNullable(aasServiceShellId.apply(ctx)).filter(id -> !id.isBlank());
+    }
+
     public ListErrorPolicy listErrorPolicy() {
         return listErrorPolicy;
     }
@@ -100,8 +146,10 @@ public final class AasEndpoint {
      * for submodel descriptors and links.
      *
      * @throws IllegalArgumentException if a path variable is missing or the id is blank
+     * @throws IllegalStateException    if the endpoint has no submodel providers
      */
     public String submodelUrl(URI baseUrl, Map<String, String> pathVariables, String submodelId) {
+        require(!submodelProviders.isEmpty(), "submodel providers", "/submodels");
         return serviceUrl(baseUrl, pathVariables) + "/submodels/" + IdEncoder.encode(submodelId);
     }
 
@@ -110,6 +158,94 @@ public final class AasEndpoint {
         return submodelUrl(ctx.externalBaseUrl(), ctx.pathVariables(), submodelId);
     }
 
+    /**
+     * The URL of a shell in this endpoint's AAS Repository: {@code serviceUrl + /shells/<Base64URL(id)>}; the
+     * endpoint of an AAS descriptor.
+     *
+     * @throws IllegalArgumentException if a path variable is missing or the id is blank
+     * @throws IllegalStateException    if the endpoint has no shell providers
+     */
+    public String shellUrl(URI baseUrl, Map<String, String> pathVariables, String shellId) {
+        require(!shellProviders.isEmpty(), "shell providers", "/shells");
+        return serviceUrl(baseUrl, pathVariables) + "/shells/" + IdEncoder.encode(shellId);
+    }
+
+    /** {@link #shellUrl(URI, Map, String)} with the base URL and path variables of the current request. */
+    public String shellUrl(RequestContext ctx, String shellId) {
+        return shellUrl(ctx.externalBaseUrl(), ctx.pathVariables(), shellId);
+    }
+
+    /**
+     * The URL of a submodel below its shell: {@code serviceUrl + /shells/<Base64URL(shellId)>/submodels/
+     * <Base64URL(submodelId)>}; the endpoint of a submodel descriptor inside an AAS descriptor.
+     *
+     * @throws IllegalArgumentException if a path variable is missing or an id is blank
+     * @throws IllegalStateException    if the endpoint has no shell providers
+     */
+    public String superpathSubmodelUrl(URI baseUrl, Map<String, String> pathVariables, String shellId,
+                                       String submodelId) {
+        return shellUrl(baseUrl, pathVariables, shellId) + "/submodels/" + IdEncoder.encode(submodelId);
+    }
+
+    /** {@link #superpathSubmodelUrl(URI, Map, String, String)} with the base URL and path variables of the request. */
+    public String superpathSubmodelUrl(RequestContext ctx, String shellId, String submodelId) {
+        return superpathSubmodelUrl(ctx.externalBaseUrl(), ctx.pathVariables(), shellId, submodelId);
+    }
+
+    /**
+     * The URL of the AAS Service form of this endpoint: {@code serviceUrl + /aas}.
+     *
+     * @throws IllegalArgumentException if a path variable is missing
+     * @throws IllegalStateException    if the endpoint has no AAS Service form
+     */
+    public String aasServiceUrl(URI baseUrl, Map<String, String> pathVariables) {
+        require(hasAasService(), "an AAS Service form", "/aas");
+        return serviceUrl(baseUrl, pathVariables) + "/aas";
+    }
+
+    /** {@link #aasServiceUrl(URI, Map)} with the base URL and path variables of the current request. */
+    public String aasServiceUrl(RequestContext ctx) {
+        return aasServiceUrl(ctx.externalBaseUrl(), ctx.pathVariables());
+    }
+
+    /**
+     * The URL of a submodel in the AAS Service form: {@code serviceUrl + /aas/submodels/<Base64URL(id)>}.
+     *
+     * @throws IllegalArgumentException if a path variable is missing or the id is blank
+     * @throws IllegalStateException    if the endpoint has no AAS Service form
+     */
+    public String aasServiceSubmodelUrl(URI baseUrl, Map<String, String> pathVariables, String submodelId) {
+        return aasServiceUrl(baseUrl, pathVariables) + "/submodels/" + IdEncoder.encode(submodelId);
+    }
+
+    /** {@link #aasServiceSubmodelUrl(URI, Map, String)} with the base URL and path variables of the request. */
+    public String aasServiceSubmodelUrl(RequestContext ctx, String submodelId) {
+        return aasServiceSubmodelUrl(ctx.externalBaseUrl(), ctx.pathVariables(), submodelId);
+    }
+
+    /**
+     * The URL of a concept description: {@code serviceUrl + /concept-descriptions/<Base64URL(id)>}.
+     *
+     * @throws IllegalArgumentException if a path variable is missing or the id is blank
+     * @throws IllegalStateException    if the endpoint has no concept description providers
+     */
+    public String conceptDescriptionUrl(URI baseUrl, Map<String, String> pathVariables, String conceptDescriptionId) {
+        require(!conceptDescriptionProviders.isEmpty(), "concept description providers", "/concept-descriptions");
+        return serviceUrl(baseUrl, pathVariables) + "/concept-descriptions/" + IdEncoder.encode(conceptDescriptionId);
+    }
+
+    /** {@link #conceptDescriptionUrl(URI, Map, String)} with the base URL and path variables of the request. */
+    public String conceptDescriptionUrl(RequestContext ctx, String conceptDescriptionId) {
+        return conceptDescriptionUrl(ctx.externalBaseUrl(), ctx.pathVariables(), conceptDescriptionId);
+    }
+
+    private void require(boolean served, String what, String path) {
+        if (!served) {
+            throw new IllegalStateException("The endpoint '" + basePath + "' has no " + what + ", so it does not serve "
+                    + path);
+        }
+    }
+
     /**
      * Whether a request could belong to this endpoint and to {@code other}, see
      * {@link BasePath#conflictsWith(BasePath, java.util.function.Predicate)}. Adapters refuse to serve such endpoints
@@ -122,7 +258,9 @@ public final class AasEndpoint {
     @Override
     public String toString() {
         return "AasEndpoint{" + (basePath.toString().isEmpty() ? "/" : basePath) + ", " + apiVersion
-                + ", submodelProviders=" + submodelProviders.size() + "}";
+                + ", shellProviders=" + shellProviders.size() + ", submodelProviders=" + submodelProviders.size()
+                + ", conceptDescriptionProviders=" + conceptDescriptionProviders.size()
+                + (hasAasService() ? ", aasService" : "") + "}";
     }
 
     /** Builder of {@link AasEndpoint}. */
@@ -130,7 +268,10 @@ public final class AasEndpoint {
 
         private final BasePath basePath;
         private ApiVersion apiVersion = ApiVersion.latest();
+        private final List<ShellProvider> shellProviders = new ArrayList<>();
         private final List<SubmodelProvider> submodelProviders = new ArrayList<>();
+        private final List<ConceptDescriptionProvider> conceptDescriptionProviders = new ArrayList<>();
+        private Function<RequestContext, String> aasServiceShellId;
         private ListErrorPolicy listErrorPolicy = ListErrorPolicy.FAIL;
         private URI externalBaseUrl;
 
@@ -144,6 +285,17 @@ public final class AasEndpoint {
             return this;
         }
 
+        /** Adds shell providers; the order is the routing order. */
+        public Builder shells(ShellProvider... providers) {
+            return shells(List.of(providers));
+        }
+
+        /** Adds shell providers; the order is the routing order. */
+        public Builder shells(List<? extends ShellProvider> providers) {
+            providers.forEach(p -> shellProviders.add(Objects.requireNonNull(p, "provider")));
+            return this;
+        }
+
         /** Adds submodel providers; the order is the routing order. */
         public Builder submodels(SubmodelProvider... providers) {
             return submodels(List.of(providers));
@@ -155,6 +307,43 @@ public final class AasEndpoint {
             return this;
         }
 
+        /** Adds concept description providers; the order is the routing order. */
+        public Builder conceptDescriptions(ConceptDescriptionProvider... providers) {
+            return conceptDescriptions(List.of(providers));
+        }
+
+        /** Adds concept description providers; the order is the routing order. */
+        public Builder conceptDescriptions(List<? extends ConceptDescriptionProvider> providers) {
+            providers.forEach(p -> conceptDescriptionProviders.add(Objects.requireNonNull(p, "provider")));
+            return this;
+        }
+
+        /**
+         * Serves the AAS Service form {@code {base}/aas}, {@code /aas/asset-information}, {@code /aas/submodel-refs},
+         * {@code /aas/submodels/{smId}/…} for the shell with this id, which the shell providers resolve like any
+         * other id. Replaces the {@code aasServiceForm(boolean)} of the design draft: a boolean cannot say which
+         * shell a single-shell endpoint serves.
+         *
+         * @param shellId the id of the shell, e.g. the fixed id of SLM's resource types shell
+         */
+        public Builder aasService(String shellId) {
+            Objects.requireNonNull(shellId, "shellId");
+            if (shellId.isBlank()) {
+                throw new IllegalArgumentException("shellId must not be blank");
+            }
+            return aasService(ctx -> shellId);
+        }
+
+        /**
+         * Serves the AAS Service form for a shell that depends on the request, typically on a base path variable:
+         * {@code builder("/resources/{resourceId}").aasService(ctx -> "Resource_" +
+         * ctx.pathVariables().get("resourceId"))}. A {@code null} or blank result is answered with 404.
+         */
+        public Builder aasService(Function<RequestContext, String> shellId) {
+            this.aasServiceShellId = Objects.requireNonNull(shellId, "shellId");
+            return this;
+        }
+
         /** What list endpoints do when a provider fails; default {@link ListErrorPolicy#FAIL}. */
         public Builder listErrors(ListErrorPolicy policy) {
             this.listErrorPolicy = Objects.requireNonNull(policy, "policy");
@@ -177,12 +366,16 @@ public final class AasEndpoint {
         }
 
         /**
-         * @throws IllegalStateException if no provider is registered
+         * @throws IllegalStateException if no provider is registered, or the AAS Service form is configured without
+         *                               shell providers
          */
         public AasEndpoint build() {
-            if (submodelProviders.isEmpty()) {
+            if (shellProviders.isEmpty() && submodelProviders.isEmpty() && conceptDescriptionProviders.isEmpty()) {
                 throw new IllegalStateException("An AasEndpoint needs at least one provider: " + basePath);
             }
+            if (aasServiceShellId != null && shellProviders.isEmpty()) {
+                throw new IllegalStateException("The AAS Service form of " + basePath + " needs a shell provider");
+            }
             return new AasEndpoint(this);
         }
     }
```

- [ ] **Step 4: Run the tests**

```bash
mvn -B verify -Dgpg.skip=true -pl aas.server/aas.server.core -am \
    -Dtest='org.eclipse.slm.aas.server.**' -Dsurefire.failIfNoSpecifiedTests=false \
    2>&1 | grep -E 'Tests run: [0-9]+, Failures: [0-9]+, Errors: [0-9]+, Skipped: [0-9]+$|BUILD'
```

Expected: the last `Tests run` line is `Tests run: 150, Failures: 0, Errors: 0, Skipped: 0`, then `BUILD SUCCESS`.

- [ ] **Step 5: Commit**

```bash
git add aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/endpoint/AasEndpoint.java \
        aas.server/aas.server.core/src/test/java/org/eclipse/slm/aas/server/core/endpoint/AasEndpointTest.java \
        aas.server/aas.server.core/src/test/java/org/eclipse/slm/aas/server/core/testing/TestProviders.java
git commit -m "feat(server): Register shells, concept descriptions and the AAS Service form on endpoints and build their URLs"
```

### Task 4: Routes of the AAS Repository, the AAS Service form and the Concept Description Repository

The route model learns the new kinds and a `Route.Scope` (`REPOSITORY` for `/submodels/…`, `SHELL` for `/shells/{aasId}/…`, `AAS` for `/aas/…`); `RouteParser` parses the new paths and claims only the served APIs (Decision 3); `ModifierRules` accepts the superpath union (Decision 5); `OffsetCursor` gets the `r:` references cursor. The handler builds its parser from the served APIs and, **temporarily**, answers every new GET route with 501 (`… is not implemented by this server yet`) until Task 7 wires the reads; 405/501 for other methods already work.

**Files:**
- Modify: `aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/handler/AasEndpointHandler.java`
- Modify: `aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/routing/ModifierRules.java`
- Modify: `aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/routing/OffsetCursor.java`
- Modify: `aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/routing/Route.java`
- Modify: `aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/routing/RouteKind.java`
- Modify: `aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/routing/RouteParser.java`
- Modify: `aas.server/aas.server.core/src/test/java/org/eclipse/slm/aas/server/core/endpoint/AasEndpointTest.java`
- Modify: `aas.server/aas.server.core/src/test/java/org/eclipse/slm/aas/server/core/handler/AasEndpointHandlerTest.java`
- Modify: `aas.server/aas.server.core/src/test/java/org/eclipse/slm/aas/server/core/internal/routing/CompositeCursorTest.java`
- Modify: `aas.server/aas.server.core/src/test/java/org/eclipse/slm/aas/server/core/internal/routing/ModifierRulesTest.java`
- Modify: `aas.server/aas.server.core/src/test/java/org/eclipse/slm/aas/server/core/internal/routing/RouteParserTest.java`

- [ ] **Step 1: Write the failing tests**

Apply the patches with `git apply` (or make the same edits by hand) and create the new files exactly as shown.

`aas.server/aas.server.core/src/test/java/org/eclipse/slm/aas/server/core/endpoint/AasEndpointTest.java` (patch):

```diff
diff --git a/aas.server/aas.server.core/src/test/java/org/eclipse/slm/aas/server/core/endpoint/AasEndpointTest.java b/aas.server/aas.server.core/src/test/java/org/eclipse/slm/aas/server/core/endpoint/AasEndpointTest.java
index 4505427..34f7795 100644
--- a/aas.server/aas.server.core/src/test/java/org/eclipse/slm/aas/server/core/endpoint/AasEndpointTest.java
+++ b/aas.server/aas.server.core/src/test/java/org/eclipse/slm/aas/server/core/endpoint/AasEndpointTest.java
@@ -134,5 +134,9 @@ class AasEndpointTest {
         assertThat(at("/resources/{id}").conflictsWith(at("/resources/types"))).isTrue();
         assertThat(at("/a/{x}/b").conflictsWith(at("/a/{y}/c"))).isFalse();
         assertThat(at("/v1").conflictsWith(at("/v2"))).isFalse();
+        // shells, aas and concept-descriptions are API roots too, whatever the endpoints serve
+        assertThat(at("/api").conflictsWith(at("/api/shells"))).isTrue();
+        assertThat(at("/api").conflictsWith(at("/api/aas"))).isTrue();
+        assertThat(at("/api/concept-descriptions").conflictsWith(at("/api"))).isTrue();
     }
 }
```

`aas.server/aas.server.core/src/test/java/org/eclipse/slm/aas/server/core/handler/AasEndpointHandlerTest.java` (patch):

```diff
diff --git a/aas.server/aas.server.core/src/test/java/org/eclipse/slm/aas/server/core/handler/AasEndpointHandlerTest.java b/aas.server/aas.server.core/src/test/java/org/eclipse/slm/aas/server/core/handler/AasEndpointHandlerTest.java
index 06f0986..2c938b8 100644
--- a/aas.server/aas.server.core/src/test/java/org/eclipse/slm/aas/server/core/handler/AasEndpointHandlerTest.java
+++ b/aas.server/aas.server.core/src/test/java/org/eclipse/slm/aas/server/core/handler/AasEndpointHandlerTest.java
@@ -59,7 +59,10 @@ class AasEndpointHandlerTest {
         assertThat(handler.matches("/api/t1/submodels/" + NAMEPLATE + "/submodel-elements/A%5B0%5D")).isTrue();
         assertThat(handler.matches("/api/t1/description")).isTrue();
         assertThat(handler.matches("/api/t1/serialization")).isTrue();
+        // an endpoint without shell providers, AAS Service form or concept description providers leaves these paths
         assertThat(handler.matches("/api/t1/shells")).isFalse();
+        assertThat(handler.matches("/api/t1/aas")).isFalse();
+        assertThat(handler.matches("/api/t1/concept-descriptions")).isFalse();
         assertThat(handler.matches("/api/t1/health")).isFalse();
         assertThat(handler.matches("/api/t1")).isFalse();
         assertThat(handler.matches("/other/submodels")).isFalse();
```

`aas.server/aas.server.core/src/test/java/org/eclipse/slm/aas/server/core/internal/routing/CompositeCursorTest.java` (patch):

```diff
diff --git a/aas.server/aas.server.core/src/test/java/org/eclipse/slm/aas/server/core/internal/routing/CompositeCursorTest.java b/aas.server/aas.server.core/src/test/java/org/eclipse/slm/aas/server/core/internal/routing/CompositeCursorTest.java
index 049718b..487ed74 100644
--- a/aas.server/aas.server.core/src/test/java/org/eclipse/slm/aas/server/core/internal/routing/CompositeCursorTest.java
+++ b/aas.server/aas.server.core/src/test/java/org/eclipse/slm/aas/server/core/internal/routing/CompositeCursorTest.java
@@ -17,6 +17,7 @@ class CompositeCursorTest {
             assertThat(CompositeCursor.decode(cursor.encode())).isEqualTo(cursor);
         }
         assertThat(OffsetCursor.decode(OffsetCursor.encode(17))).isEqualTo(17);
+        assertThat(OffsetCursor.decodeReferences(OffsetCursor.encodeReferences(3))).isEqualTo(3);
     }
 
     @Test
@@ -27,6 +28,11 @@ class CompositeCursorTest {
                     .isInstanceOf(BadRequestException.class);
         }
         assertThatThrownBy(() -> OffsetCursor.decode("MTowOkI6")).isInstanceOf(BadRequestException.class);
+        // the cursors of element lists and of submodel reference lists are not interchangeable
+        assertThatThrownBy(() -> OffsetCursor.decodeReferences(OffsetCursor.encode(1)))
+                .isInstanceOf(BadRequestException.class);
+        assertThatThrownBy(() -> OffsetCursor.decode(OffsetCursor.encodeReferences(1)))
+                .isInstanceOf(BadRequestException.class);
     }
 
     @Test
```

`aas.server/aas.server.core/src/test/java/org/eclipse/slm/aas/server/core/internal/routing/ModifierRulesTest.java` (patch):

```diff
diff --git a/aas.server/aas.server.core/src/test/java/org/eclipse/slm/aas/server/core/internal/routing/ModifierRulesTest.java b/aas.server/aas.server.core/src/test/java/org/eclipse/slm/aas/server/core/internal/routing/ModifierRulesTest.java
index f7cc5db..d022f51 100644
--- a/aas.server/aas.server.core/src/test/java/org/eclipse/slm/aas/server/core/internal/routing/ModifierRulesTest.java
+++ b/aas.server/aas.server.core/src/test/java/org/eclipse/slm/aas/server/core/internal/routing/ModifierRulesTest.java
@@ -69,4 +69,42 @@ class ModifierRulesTest {
         assertThatThrownBy(() -> ModifierRules.parse(normal, Map.of("level", List.of("deep", "core")), "GET"))
                 .isInstanceOf(BadRequestException.class).hasMessageContaining("repeated");
     }
+
+    private static Route nested(RouteKind kind, Representation representation, Route.Scope scope) {
+        return new Route(kind, representation, scope, scope == Route.Scope.SHELL ? "urn:aas" : null, "urn:x", null,
+                null);
+    }
+
+    @Test
+    void superpathsAcceptTheUnionOfTheRepositoryAndTheNestedYamlModifiers() {
+        for (var scope : List.of(Route.Scope.SHELL, Route.Scope.AAS)) {
+            assertThat(parse(nested(RouteKind.SUBMODEL, Representation.REFERENCE, scope), "core", null).level())
+                    .isEqualTo(Level.CORE);
+            assertThat(parse(nested(RouteKind.ELEMENT, Representation.REFERENCE, scope), "core", null).level())
+                    .isEqualTo(Level.CORE);
+            assertThat(parse(nested(RouteKind.ELEMENTS, Representation.PATH, scope), "core", "withBlobValue")
+                    .extent()).isEqualTo(Extent.WITH_BLOB_VALUE);
+            assertThat(parse(nested(RouteKind.ELEMENT, Representation.VALUE, scope), "core", "withBlobValue")
+                    .level()).isEqualTo(Level.CORE);
+            assertThatThrownBy(() -> parse(nested(RouteKind.SUBMODEL, Representation.REFERENCE, scope), "deep", null))
+                    .isInstanceOf(BadRequestException.class);
+            assertThatThrownBy(() -> parse(nested(RouteKind.SUBMODEL, Representation.METADATA, scope), "core", null))
+                    .isInstanceOf(BadRequestException.class);
+        }
+        assertThatThrownBy(() -> parse(route(RouteKind.ELEMENTS, Representation.PATH), null, "withBlobValue"))
+                .isInstanceOf(BadRequestException.class);
+    }
+
+    @Test
+    void shellAndConceptDescriptionResourcesAcceptNoModifiers() {
+        for (var kind : List.of(RouteKind.SHELLS, RouteKind.SHELL, RouteKind.ASSET_INFORMATION,
+                RouteKind.SUBMODEL_REFS, RouteKind.CONCEPT_DESCRIPTIONS, RouteKind.CONCEPT_DESCRIPTION)) {
+            var route = new Route(kind, Representation.NORMAL, Route.Scope.SHELL, "urn:aas", null, null, null);
+            assertThat(parse(route, null, null)).as(kind.name()).isEqualTo(Modifiers.defaults());
+            assertThatThrownBy(() -> parse(route, "core", null)).as(kind.name())
+                    .isInstanceOf(BadRequestException.class);
+            assertThatThrownBy(() -> parse(route, null, "withBlobValue")).as(kind.name())
+                    .isInstanceOf(BadRequestException.class);
+        }
+    }
 }
```

`aas.server/aas.server.core/src/test/java/org/eclipse/slm/aas/server/core/internal/routing/RouteParserTest.java` (patch):

```diff
diff --git a/aas.server/aas.server.core/src/test/java/org/eclipse/slm/aas/server/core/internal/routing/RouteParserTest.java b/aas.server/aas.server.core/src/test/java/org/eclipse/slm/aas/server/core/internal/routing/RouteParserTest.java
index 15b3644..26d662f 100644
--- a/aas.server/aas.server.core/src/test/java/org/eclipse/slm/aas/server/core/internal/routing/RouteParserTest.java
+++ b/aas.server/aas.server.core/src/test/java/org/eclipse/slm/aas/server/core/internal/routing/RouteParserTest.java
@@ -65,7 +65,10 @@ class RouteParserTest {
 
     @Test
     void unknownPathsHaveNoRoute() {
-        for (var unknown : List.of("shells", "submodels/" + ID + "/other", "submodels/$value/x",
+        for (var unknown : List.of("shells/$value", "shells/" + ID + "/$metadata", "shells/" + ID + "/submodels",
+                "shells/" + ID + "/submodels/$value", "shells/" + ID + "/submodels/" + ID + "/$signed",
+                "aas/$signed", "concept-descriptions/$reference", "concept-descriptions/" + ID + "/x",
+                "submodels/" + ID + "/other", "submodels/$value/x",
                 "submodels/" + ID + "/submodel-elements/A/$value/x", "description/x")) {
             assertThat(v32.parse(path(unknown))).as(unknown).isEmpty();
         }
@@ -117,4 +120,91 @@ class RouteParserTest {
                 .isEqualTo(Route.Disposition.NOT_IMPLEMENTED);
         assertThat(parse(v30, "submodels/" + ID + "/$value").methods()).containsExactly("GET", "HEAD", "PATCH");
     }
+
+    private static final String AAS_ID = "dXJuOmFhcw"; // urn:aas
+
+    @Test
+    void parsesTheShellRoutesAndTheirSuperpaths() {
+        assertThat(parse(v30, "shells")).isEqualTo(new Route(RouteKind.SHELLS, Representation.NORMAL, null, null));
+        assertThat(parse(v30, "shells/$reference").representation()).isEqualTo(Representation.REFERENCE);
+        assertThat(parse(v30, "shells/" + AAS_ID)).isEqualTo(new Route(RouteKind.SHELL, Representation.NORMAL,
+                Route.Scope.SHELL, "urn:aas", null, null, null));
+        assertThat(parse(v30, "shells/" + AAS_ID + "/$reference").representation()).isEqualTo(Representation.REFERENCE);
+        assertThat(parse(v30, "shells/" + AAS_ID + "/asset-information").kind()).isEqualTo(RouteKind.ASSET_INFORMATION);
+        assertThat(parse(v30, "shells/" + AAS_ID + "/asset-information/thumbnail").kind())
+                .isEqualTo(RouteKind.THUMBNAIL);
+        assertThat(parse(v30, "shells/" + AAS_ID + "/submodel-refs").kind()).isEqualTo(RouteKind.SUBMODEL_REFS);
+        assertThat(parse(v30, "shells/" + AAS_ID + "/submodel-refs/" + ID)).isEqualTo(new Route(RouteKind.SUBMODEL_REF,
+                Representation.NORMAL, Route.Scope.SHELL, "urn:aas", "urn:x", null, null));
+        var element = parse(v30, "shells/" + AAS_ID + "/submodels/" + ID + "/submodel-elements/A.B[2]/$value");
+        assertThat(element).isEqualTo(new Route(RouteKind.ELEMENT, Representation.VALUE, Route.Scope.SHELL,
+                "urn:aas", "urn:x", element.idShortPath(), null));
+        assertThat(element.describe("GET")).isEqualTo(
+                "GET /shells/{aasId}/submodels/{id}/submodel-elements/{idShortPath}/$value");
+        assertThat(parse(v30, "shells/" + AAS_ID + "/submodels/" + ID + "/submodel-elements/$path").kind())
+                .isEqualTo(RouteKind.ELEMENTS);
+        assertThat(parse(v32, "shells/$recent-changes").kind()).isEqualTo(RouteKind.SHELLS_RECENT_CHANGES);
+        assertThat(parse(v32, "shells/" + AAS_ID + "/$signed").kind()).isEqualTo(RouteKind.SHELL_SIGNED);
+        assertThat(parse(v32, "shells/" + AAS_ID + "/$history").kind()).isEqualTo(RouteKind.SHELL_HISTORY);
+        assertThat(parse(v32, "query/shells").kind()).isEqualTo(RouteKind.QUERY_SHELLS);
+        assertThat(v30.parse(path("shells/$recent-changes"))).isEmpty();
+    }
+
+    @Test
+    void parsesTheAasServiceFormAndTheConceptDescriptions() {
+        assertThat(parse(v30, "aas")).isEqualTo(new Route(RouteKind.SHELL, Representation.NORMAL, Route.Scope.AAS,
+                null, null, null, null));
+        assertThat(parse(v30, "aas").describe("PUT")).isEqualTo("PUT /aas");
+        assertThat(parse(v30, "aas/submodel-refs").describe("GET")).isEqualTo("GET /aas/submodel-refs");
+        var submodel = parse(v30, "aas/submodels/" + ID + "/$metadata");
+        assertThat(submodel).isEqualTo(new Route(RouteKind.SUBMODEL, Representation.METADATA, Route.Scope.AAS, null,
+                "urn:x", null, null));
+        assertThat(parse(v30, "concept-descriptions").kind()).isEqualTo(RouteKind.CONCEPT_DESCRIPTIONS);
+        assertThat(parse(v30, "concept-descriptions/" + ID)).isEqualTo(new Route(RouteKind.CONCEPT_DESCRIPTION,
+                Representation.NORMAL, Route.Scope.REPOSITORY, null, null, null, "urn:x"));
+        assertThat(parse(v32, "concept-descriptions/" + ID + "/$signed").kind())
+                .isEqualTo(RouteKind.CONCEPT_DESCRIPTION_SIGNED);
+        assertThat(parse(v32, "concept-descriptions/$recent-changes").kind())
+                .isEqualTo(RouteKind.CONCEPT_DESCRIPTIONS_RECENT_CHANGES);
+        assertThat(parse(v32, "query/concept-descriptions").kind()).isEqualTo(RouteKind.QUERY_CONCEPT_DESCRIPTIONS);
+    }
+
+    @Test
+    void shellMethodsFollowTheSpecificationAndAasHasNoDelete() {
+        assertThat(parse(v30, "shells").methods()).containsExactly("GET", "HEAD", "POST");
+        assertThat(parse(v30, "shells/" + AAS_ID).methods()).containsExactly("GET", "HEAD", "PUT", "DELETE");
+        assertThat(parse(v30, "aas").methods()).containsExactly("GET", "HEAD", "PUT");
+        assertThat(parse(v30, "aas").disposition("DELETE")).isEqualTo(Route.Disposition.NOT_ALLOWED);
+        assertThat(parse(v30, "shells/" + AAS_ID + "/submodel-refs").disposition("POST"))
+                .isEqualTo(Route.Disposition.NOT_IMPLEMENTED);
+        assertThat(parse(v30, "shells/" + AAS_ID + "/submodel-refs/" + ID).methods()).containsExactly("DELETE");
+        assertThat(parse(v30, "shells/" + AAS_ID + "/asset-information/thumbnail").disposition("GET"))
+                .isEqualTo(Route.Disposition.SERVE);
+        assertThat(parse(v30, "shells/" + AAS_ID + "/submodels/" + ID).disposition("DELETE"))
+                .isEqualTo(Route.Disposition.NOT_IMPLEMENTED);
+        assertThat(parse(v30, "concept-descriptions/" + ID).methods()).containsExactly("GET", "HEAD", "PUT", "DELETE");
+        assertThat(parse(v30, "shells/" + AAS_ID + "/submodel-refs").isList()).isTrue();
+        assertThat(parse(v30, "concept-descriptions").isList()).isTrue();
+    }
+
+    @Test
+    void aParserKnowsOnlyTheApisOfItsEndpoint() {
+        var submodelsOnly = new RouteParser(ApiVersion.V3_2, java.util.Set.of(RouteParser.SUBMODELS));
+
+        assertThat(submodelsOnly.claims("submodels")).isTrue();
+        assertThat(submodelsOnly.claims("description")).isTrue();
+        assertThat(submodelsOnly.claims("query")).isTrue();
+        assertThat(submodelsOnly.claims("shells")).isFalse();
+        assertThat(submodelsOnly.claims("aas")).isFalse();
+        assertThat(submodelsOnly.claims("concept-descriptions")).isFalse();
+        assertThat(submodelsOnly.parse(path("shells"))).isEmpty();
+        assertThat(submodelsOnly.parse(path("query/shells"))).isEmpty();
+        assertThat(submodelsOnly.parse(path("query/submodels"))).isPresent();
+        assertThat(RouteParser.isApiRoot("shells")).isTrue();
+        assertThat(RouteParser.isApiRoot("aas")).isTrue();
+        assertThat(RouteParser.isApiRoot("concept-descriptions")).isTrue();
+        assertThat(RouteParser.isApiRoot("types")).isFalse();
+        assertThatThrownBy(() -> new RouteParser(ApiVersion.V3_2, java.util.Set.of("packages")))
+                .isInstanceOf(IllegalArgumentException.class);
+    }
 }
```

- [ ] **Step 2: Run them and see them fail**

```bash
mvn -B verify -Dgpg.skip=true -pl aas.server/aas.server.core -am \
    -Dtest='org.eclipse.slm.aas.server.**' -Dsurefire.failIfNoSpecifiedTests=false \
    2>&1 | grep -E 'Tests run: [0-9]+, Failures: [0-9]+, Errors: [0-9]+, Skipped: [0-9]+$|BUILD'
```

Expected: a compilation error (`cannot find symbol` for the types and methods this task adds), `BUILD FAILURE`. (The adapted assertions of `RouteParserTest`, `AasEndpointTest` and `AasEndpointHandlerTest` fail too.)

- [ ] **Step 3: Implement**

`aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/handler/AasEndpointHandler.java` (patch):

```diff
diff --git a/aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/handler/AasEndpointHandler.java b/aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/handler/AasEndpointHandler.java
index 2d2bfc5..ec6b896 100644
--- a/aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/handler/AasEndpointHandler.java
+++ b/aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/handler/AasEndpointHandler.java
@@ -13,11 +13,14 @@ import org.eclipse.slm.aas.server.core.internal.handler.QueryParameters;
 import org.eclipse.slm.aas.server.core.internal.handler.ServiceReads;
 import org.eclipse.slm.aas.server.core.internal.handler.SubmodelReads;
 import org.eclipse.slm.aas.server.core.provider.RequestContext;
+import org.eclipse.slm.aas.server.core.internal.routing.Route;
 import org.eclipse.slm.aas.server.core.internal.routing.RouteParser;
 import org.eclipse.slm.aas.server.core.internal.routing.SubmodelLister;
 import org.eclipse.slm.aas.server.core.internal.routing.SubmodelResolver;
 
+import java.util.HashSet;
 import java.util.Objects;
+import java.util.Set;
 
 /**
  * Serves one {@link AasEndpoint} for any adapter: {@link #matches(String)} tells the adapter which requests belong
@@ -41,13 +44,31 @@ public final class AasEndpointHandler {
     AasEndpointHandler(AasEndpoint endpoint, ErrorResponses errors) {
         this.endpoint = Objects.requireNonNull(endpoint, "endpoint");
         this.errors = Objects.requireNonNull(errors, "errors");
-        this.parser = new RouteParser(endpoint.apiVersion());
+        this.parser = new RouteParser(endpoint.apiVersion(), apis(endpoint));
         var resolver = new SubmodelResolver(endpoint.submodelProviders());
         var lister = new SubmodelLister(endpoint.submodelProviders(), endpoint.listErrorPolicy());
         this.submodelReads = new SubmodelReads(endpoint.apiVersion(), resolver, lister);
         this.serviceReads = new ServiceReads(endpoint, resolver, lister);
     }
 
+    /** The APIs of the endpoint: those it has providers (or the AAS Service form) for. */
+    private static Set<String> apis(AasEndpoint endpoint) {
+        var apis = new HashSet<String>();
+        if (!endpoint.shellProviders().isEmpty()) {
+            apis.add(RouteParser.SHELLS);
+        }
+        if (endpoint.hasAasService()) {
+            apis.add(RouteParser.AAS);
+        }
+        if (!endpoint.submodelProviders().isEmpty()) {
+            apis.add(RouteParser.SUBMODELS);
+        }
+        if (!endpoint.conceptDescriptionProviders().isEmpty()) {
+            apis.add(RouteParser.CONCEPT_DESCRIPTIONS);
+        }
+        return apis;
+    }
+
     /** The endpoint this handler serves. */
     public AasEndpoint endpoint() {
         return endpoint;
@@ -55,9 +76,10 @@ public final class AasEndpointHandler {
 
     /**
      * Whether a request path belongs to this endpoint: it starts with the base path, followed by one of the API
-     * roots that exist in the endpoint's API version ({@code submodels}, {@code description},
-     * {@code serialization}, and from V3.1 {@code query}). Other paths, including other paths below the base path
-     * and paths with a trailing slash, are left to the application.
+     * roots the endpoint serves in its API version: {@code description}, {@code serialization}, from V3.1
+     * {@code query}, and {@code shells}, {@code aas}, {@code submodels} and {@code concept-descriptions} if it has
+     * shell providers, the AAS Service form, submodel providers or concept description providers. Other paths,
+     * including other paths below the base path and paths with a trailing slash, are left to the application.
      *
      * @param rawPath the percent-encoded path within the application
      */
@@ -103,7 +125,13 @@ public final class AasEndpointHandler {
             return switch (route.kind()) {
                 case DESCRIPTION -> serviceReads.description();
                 case SERIALIZATION -> serviceReads.serialization(query, request.header("Accept"), ctx);
-                default -> submodelReads.read(route, query, ctx);
+                default -> {
+                    if (!route.kind().isSubmodelResource() || route.scope() != Route.Scope.REPOSITORY) {
+                        throw new NotImplementedException(route.describe(request.method())
+                                + " is not implemented by this server yet");
+                    }
+                    yield submodelReads.read(route, query, ctx);
+                }
             };
         } catch (AasServerException e) {
             return errors.of(e);
```

`aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/routing/ModifierRules.java` (patch):

```diff
diff --git a/aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/routing/ModifierRules.java b/aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/routing/ModifierRules.java
index 95fe6e3..a9da482 100644
--- a/aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/routing/ModifierRules.java
+++ b/aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/routing/ModifierRules.java
@@ -25,7 +25,18 @@ import java.util.Set;
  *   <tr><td>{@code $path}</td><td>level deep|core</td><td>level deep|core</td></tr>
  * </table>
  *
- * <p>{@code …/attachment} accepts none. Any other modifier, or an unknown value, is answered with 400.
+ * <p>{@code …/attachment} accepts none, and neither do the resources of shells ({@code /shells},
+ * {@code /shells/{aasId}}, {@code asset-information}, {@code submodel-refs}, their {@code $reference}) and of concept
+ * descriptions, whose operations define no {@code level} or {@code extent}. Any other modifier, or an unknown value,
+ * is answered with 400.
+ *
+ * <p>Below {@code /shells/{aasId}/submodels/{id}} and {@code /aas/submodels/{id}} the IDTA YAML files (V3.1, V3.2)
+ * differ slightly from the Submodel Repository: {@code level} on the {@code $reference} of a submodel (AAS Service)
+ * and of an element (AAS Repository), {@code extent} on {@code /submodel-elements/$path} (AAS Repository), and no
+ * {@code extent} on the element list's {@code $value} (AAS Repository) or the element's {@code $value} (AAS
+ * Service). The superpaths accept the union of these and the table above, because the SDK clients (bound
+ * {@code SubmodelServiceClient}s) send the Submodel Service modifiers there; the extra modifiers change nothing
+ * ({@code $reference} is always core, {@code $path} has no Blob values).
  *
  * <p><b>Internal:</b> used by the server core; not part of the public API and may change without notice.
  */
@@ -48,14 +59,16 @@ public final class ModifierRules {
         var extent = single(query, "extent");
         var modifiers = new Modifiers(level == null ? null : level(level), extent == null ? null : extent(extent));
         var list = route.isList();
-        var noModifiers = route.kind() == RouteKind.ATTACHMENT;
+        var nested = route.scope() != Route.Scope.REPOSITORY;
+        var noModifiers = route.kind() == RouteKind.ATTACHMENT || !route.kind().isSubmodelResource();
         var levels = noModifiers ? NONE : switch (route.representation()) {
             case NORMAL, VALUE, PATH -> ALL;
             case METADATA -> NONE;
-            case REFERENCE -> list ? CORE : NONE;
+            case REFERENCE -> list || nested ? CORE : NONE;
         };
         var extentAllowed = !noModifiers && (route.representation() == Representation.NORMAL
-                || route.representation() == Representation.VALUE);
+                || route.representation() == Representation.VALUE
+                || (nested && route.kind() == RouteKind.ELEMENTS && route.representation() == Representation.PATH));
         try {
             return ModifierChecks.check(modifiers, route.describe(method), levels, extentAllowed);
         } catch (IllegalArgumentException e) {
```

`aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/routing/OffsetCursor.java` (patch):

```diff
diff --git a/aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/routing/OffsetCursor.java b/aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/routing/OffsetCursor.java
index df84f12..c28809c 100644
--- a/aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/routing/OffsetCursor.java
+++ b/aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/routing/OffsetCursor.java
@@ -8,6 +8,8 @@ import java.util.Base64;
 /**
  * The opaque cursor of {@code GET /submodels/{id}/submodel-elements} and its representations: the position of the
  * next top-level element, as Base64URL (no padding) of {@code e:<offset>}. The elements are paged in model order.
+ * {@code GET …/submodel-refs} pages the same way over the merged submodel references of a shell, with the prefix
+ * {@code r:} ({@link #encodeReferences(int)}), so that the cursor of one list is not accepted by the other.
  *
  * <p><b>Internal:</b> used by the server core; not part of the public API and may change without notice.
  */
@@ -16,17 +18,38 @@ public final class OffsetCursor {
     private OffsetCursor() {
     }
 
+    /** The cursor of an element list. */
     public static String encode(int offset) {
-        return Base64.getUrlEncoder().withoutPadding().encodeToString(("e:" + offset).getBytes(StandardCharsets.UTF_8));
+        return encode("e:", offset);
     }
 
     /**
      * @throws BadRequestException if the cursor was not produced by {@link #encode(int)}
      */
     public static int decode(String cursor) {
+        return decode("e:", cursor);
+    }
+
+    /** The cursor of a list of submodel references. */
+    public static String encodeReferences(int offset) {
+        return encode("r:", offset);
+    }
+
+    /**
+     * @throws BadRequestException if the cursor was not produced by {@link #encodeReferences(int)}
+     */
+    public static int decodeReferences(String cursor) {
+        return decode("r:", cursor);
+    }
+
+    private static String encode(String prefix, int offset) {
+        return Base64.getUrlEncoder().withoutPadding().encodeToString((prefix + offset).getBytes(StandardCharsets.UTF_8));
+    }
+
+    private static int decode(String prefix, String cursor) {
         try {
             var plain = new String(Base64.getUrlDecoder().decode(cursor), StandardCharsets.UTF_8);
-            if (!plain.startsWith("e:")) {
+            if (!plain.startsWith(prefix)) {
                 throw new IllegalArgumentException("unexpected format");
             }
             var offset = Integer.parseInt(plain.substring(2));
```

`aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/routing/Route.java` (patch):

```diff
diff --git a/aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/routing/Route.java b/aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/routing/Route.java
index fbbd27b..7936784 100644
--- a/aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/routing/Route.java
+++ b/aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/routing/Route.java
@@ -9,12 +9,37 @@ import java.util.Objects;
 /**
  * A parsed request path below an endpoint's base path.
  *
- * @param kind           the resource
- * @param representation the representation modifier ({@code $value}, …); {@link Representation#NORMAL} if none
- * @param submodelId     the decoded submodel id, or {@code null}
- * @param idShortPath    the element path, or {@code null}
+ * <p><b>Internal:</b> used by the server core; not part of the public API and may change without notice.
+ *
+ * @param kind                 the resource
+ * @param representation       the representation modifier ({@code $value}, …); {@link Representation#NORMAL} if none
+ * @param scope                where the resource sits: at the top level, below {@code /shells/{aasId}} or below
+ *                             {@code /aas}
+ * @param shellId              the decoded shell id of {@link Scope#SHELL} routes, otherwise {@code null}
+ * @param submodelId           the decoded submodel id, or {@code null}
+ * @param idShortPath          the element path, or {@code null}
+ * @param conceptDescriptionId the decoded concept description id, or {@code null}
  */
-public record Route(RouteKind kind, Representation representation, String submodelId, IdShortPath idShortPath) {
+public record Route(RouteKind kind, Representation representation, Scope scope, String shellId, String submodelId,
+                    IdShortPath idShortPath, String conceptDescriptionId) {
+
+    /** Where a resource sits in the path. */
+    public enum Scope {
+        /** At the top level: {@code /shells}, {@code /submodels/{id}/…}, {@code /concept-descriptions/…}. */
+        REPOSITORY("", "/shells/{aasId}"),
+        /** Below {@code /shells/{aasId}}: the shell's resources and the superpath {@code …/submodels/{id}/…}. */
+        SHELL("/shells/{aasId}", "/shells/{aasId}"),
+        /** Below {@code /aas}, the AAS Service form of a single-shell endpoint. */
+        AAS("/aas", "/aas");
+
+        private final String prefix;
+        private final String shell;
+
+        Scope(String prefix, String shell) {
+            this.prefix = prefix;
+            this.shell = shell;
+        }
+    }
 
     /** How the server answers a method on a route. */
     public enum Disposition {
@@ -29,17 +54,23 @@ public record Route(RouteKind kind, Representation representation, String submod
     public Route {
         Objects.requireNonNull(kind, "kind");
         Objects.requireNonNull(representation, "representation");
+        Objects.requireNonNull(scope, "scope");
+    }
+
+    /** A top-level ({@link Scope#REPOSITORY}) route of the Submodel Repository, as in phase 2. */
+    public Route(RouteKind kind, Representation representation, String submodelId, IdShortPath idShortPath) {
+        this(kind, representation, Scope.REPOSITORY, null, submodelId, idShortPath, null);
     }
 
     /**
      * The HTTP methods the specification defines for this path, with {@code HEAD} after every {@code GET} (the
      * server answers HEAD wherever it answers GET). Representations other than NORMAL have GET, and PATCH for
-     * {@code $metadata} and {@code $value} of submodels and elements.
+     * {@code $metadata} and {@code $value} of submodels and elements. {@code /aas} has no DELETE.
      */
     public List<String> methods() {
         List<String> defined;
         if (representation == Representation.NORMAL) {
-            defined = kind.methods();
+            defined = kind == RouteKind.SHELL && scope == Scope.AAS ? List.of("GET", "PUT") : kind.methods();
         } else {
             var patchable = (kind == RouteKind.SUBMODEL || kind == RouteKind.ELEMENT)
                     && (representation == Representation.METADATA || representation == Representation.VALUE);
@@ -66,26 +97,46 @@ public record Route(RouteKind kind, Representation representation, String submod
 
     /** Whether the route is a paged list ({@code limit} and {@code cursor} apply). */
     public boolean isList() {
-        return kind == RouteKind.SUBMODELS || kind == RouteKind.ELEMENTS;
+        return switch (kind) {
+            case SHELLS, SUBMODEL_REFS, SUBMODELS, ELEMENTS, CONCEPT_DESCRIPTIONS -> true;
+            default -> false;
+        };
     }
 
-    /** E.g. {@code GET /submodels/{id}/$value}, for error messages. */
+    /** E.g. {@code GET /shells/{aasId}/submodels/{id}/$value}, for error messages. */
     public String describe(String method) {
+        var submodel = scope.prefix + "/submodels/{id}";
+        var element = submodel + "/submodel-elements/{idShortPath}";
         var path = switch (kind) {
             case DESCRIPTION -> "/description";
             case SERIALIZATION -> "/serialization";
+            case QUERY_SHELLS -> "/query/shells";
             case QUERY_SUBMODELS -> "/query/submodels";
+            case QUERY_CONCEPT_DESCRIPTIONS -> "/query/concept-descriptions";
+            case SHELLS -> "/shells";
+            case SHELLS_RECENT_CHANGES -> "/shells/$recent-changes";
+            case SHELL -> scope.shell;
+            case SHELL_SIGNED -> scope.shell + "/$signed";
+            case SHELL_HISTORY -> scope.shell + "/$history";
+            case ASSET_INFORMATION -> scope.shell + "/asset-information";
+            case THUMBNAIL -> scope.shell + "/asset-information/thumbnail";
+            case SUBMODEL_REFS -> scope.shell + "/submodel-refs";
+            case SUBMODEL_REF -> scope.shell + "/submodel-refs/{submodelId}";
             case SUBMODELS -> "/submodels";
             case SUBMODELS_RECENT_CHANGES -> "/submodels/$recent-changes";
-            case SUBMODEL -> "/submodels/{id}";
-            case SUBMODEL_SIGNED -> "/submodels/{id}/$signed";
-            case SUBMODEL_HISTORY -> "/submodels/{id}/$history";
-            case ELEMENTS -> "/submodels/{id}/submodel-elements";
-            case ELEMENT -> "/submodels/{id}/submodel-elements/{idShortPath}";
-            case ATTACHMENT -> "/submodels/{id}/submodel-elements/{idShortPath}/attachment";
-            case INVOKE -> "/submodels/{id}/submodel-elements/{idShortPath}/invoke";
-            case OPERATION_STATUS -> "/submodels/{id}/submodel-elements/{idShortPath}/operation-status/{handleId}";
-            case OPERATION_RESULT -> "/submodels/{id}/submodel-elements/{idShortPath}/operation-results/{handleId}";
+            case SUBMODEL -> submodel;
+            case SUBMODEL_SIGNED -> submodel + "/$signed";
+            case SUBMODEL_HISTORY -> submodel + "/$history";
+            case ELEMENTS -> submodel + "/submodel-elements";
+            case ELEMENT -> element;
+            case ATTACHMENT -> element + "/attachment";
+            case INVOKE -> element + "/invoke";
+            case OPERATION_STATUS -> element + "/operation-status/{handleId}";
+            case OPERATION_RESULT -> element + "/operation-results/{handleId}";
+            case CONCEPT_DESCRIPTIONS -> "/concept-descriptions";
+            case CONCEPT_DESCRIPTIONS_RECENT_CHANGES -> "/concept-descriptions/$recent-changes";
+            case CONCEPT_DESCRIPTION -> "/concept-descriptions/{cdId}";
+            case CONCEPT_DESCRIPTION_SIGNED -> "/concept-descriptions/{cdId}/$signed";
         };
         return method + " " + path + (representation == Representation.NORMAL ? "" : "/" + representation.segment());
     }
```

`aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/routing/RouteKind.java` (patch):

```diff
diff --git a/aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/routing/RouteKind.java b/aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/routing/RouteKind.java
index 4c5e938..8cc240e 100644
--- a/aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/routing/RouteKind.java
+++ b/aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/routing/RouteKind.java
@@ -5,30 +5,56 @@ import org.eclipse.slm.aas.core.version.ApiVersion;
 import java.util.List;
 
 /**
- * The resources of the Submodel Repository API (plus {@code /description} and {@code /serialization}), with the
- * HTTP methods the specification defines for them and the first API version that has them. Phase 2 serves the GETs
- * of the read profile; the other methods answer 501 until phase 4 adds the capabilities.
+ * The resources of the AAS Repository, AAS Service, Submodel Repository and Concept Description Repository APIs
+ * (plus {@code /description} and {@code /serialization}), with the HTTP methods the specification defines for them
+ * and the first API version that has them. The server serves the GETs of the read profiles; the other methods answer
+ * 501 until phase 4 adds the capabilities. The submodel resources exist below {@code /submodels/{id}}, below the
+ * superpath {@code /shells/{aasId}/submodels/{id}} and below {@code /aas/submodels/{id}} (see {@link Route.Scope}).
+ *
+ * <p><b>Internal:</b> used by the server core; not part of the public API and may change without notice.
  */
 public enum RouteKind {
     /** {@code /description} */
     DESCRIPTION(ApiVersion.V3_0, List.of("GET"), List.of("GET")),
     /** {@code /serialization} */
     SERIALIZATION(ApiVersion.V3_0, List.of("GET"), List.of("GET")),
+    /** {@code /query/shells} (Query profile) */
+    QUERY_SHELLS(ApiVersion.V3_1, List.of("POST"), List.of()),
     /** {@code /query/submodels} (Query profile) */
     QUERY_SUBMODELS(ApiVersion.V3_1, List.of("POST"), List.of()),
+    /** {@code /query/concept-descriptions} (Query profile) */
+    QUERY_CONCEPT_DESCRIPTIONS(ApiVersion.V3_1, List.of("POST"), List.of()),
+    /** {@code /shells} and {@code /shells/$reference} */
+    SHELLS(ApiVersion.V3_0, List.of("GET", "POST"), List.of("GET")),
+    /** {@code /shells/$recent-changes} */
+    SHELLS_RECENT_CHANGES(ApiVersion.V3_2, List.of("GET"), List.of()),
+    /** {@code /shells/{aasId}}, {@code /aas} and their {@code $reference}; {@code /aas} has no DELETE (V3.0.1+) */
+    SHELL(ApiVersion.V3_0, List.of("GET", "PUT", "DELETE"), List.of("GET")),
+    /** {@code /shells/{aasId}/$signed} */
+    SHELL_SIGNED(ApiVersion.V3_2, List.of("GET"), List.of()),
+    /** {@code /shells/{aasId}/$history} */
+    SHELL_HISTORY(ApiVersion.V3_2, List.of("GET"), List.of()),
+    /** {@code …/asset-information} */
+    ASSET_INFORMATION(ApiVersion.V3_0, List.of("GET", "PUT"), List.of("GET")),
+    /** {@code …/asset-information/thumbnail}; GET answers 404 without and 501 with a default thumbnail (phase 4) */
+    THUMBNAIL(ApiVersion.V3_0, List.of("GET", "PUT", "DELETE"), List.of("GET")),
+    /** {@code …/submodel-refs} */
+    SUBMODEL_REFS(ApiVersion.V3_0, List.of("GET", "POST"), List.of("GET")),
+    /** {@code …/submodel-refs/{submodelId}} */
+    SUBMODEL_REF(ApiVersion.V3_0, List.of("DELETE"), List.of()),
     /** {@code /submodels} and its representations */
     SUBMODELS(ApiVersion.V3_0, List.of("GET", "POST"), List.of("GET")),
     /** {@code /submodels/$recent-changes} */
     SUBMODELS_RECENT_CHANGES(ApiVersion.V3_2, List.of("GET"), List.of()),
-    /** {@code /submodels/{id}} and its representations */
+    /** {@code …/submodels/{id}} and its representations */
     SUBMODEL(ApiVersion.V3_0, List.of("GET", "PUT", "PATCH", "DELETE"), List.of("GET")),
     /** {@code /submodels/{id}/$signed} */
     SUBMODEL_SIGNED(ApiVersion.V3_2, List.of("GET"), List.of()),
     /** {@code /submodels/{id}/$history} */
     SUBMODEL_HISTORY(ApiVersion.V3_2, List.of("GET"), List.of()),
-    /** {@code /submodels/{id}/submodel-elements} and its representations */
+    /** {@code …/submodels/{id}/submodel-elements} and its representations */
     ELEMENTS(ApiVersion.V3_0, List.of("GET", "POST"), List.of("GET")),
-    /** {@code /submodels/{id}/submodel-elements/{idShortPath}} and its representations */
+    /** {@code …/submodels/{id}/submodel-elements/{idShortPath}} and its representations */
     ELEMENT(ApiVersion.V3_0, List.of("GET", "PUT", "POST", "PATCH", "DELETE"), List.of("GET")),
     /** {@code …/{idShortPath}/attachment}; GET serves the content of Blob elements (File elements follow in phase 4) */
     ATTACHMENT(ApiVersion.V3_0, List.of("GET", "PUT", "DELETE"), List.of("GET")),
@@ -37,7 +63,15 @@ public enum RouteKind {
     /** {@code …/{idShortPath}/operation-status/{handleId}} */
     OPERATION_STATUS(ApiVersion.V3_0, List.of("GET"), List.of()),
     /** {@code …/{idShortPath}/operation-results/{handleId}} and {@code …/$value} */
-    OPERATION_RESULT(ApiVersion.V3_0, List.of("GET"), List.of());
+    OPERATION_RESULT(ApiVersion.V3_0, List.of("GET"), List.of()),
+    /** {@code /concept-descriptions} */
+    CONCEPT_DESCRIPTIONS(ApiVersion.V3_0, List.of("GET", "POST"), List.of("GET")),
+    /** {@code /concept-descriptions/$recent-changes} */
+    CONCEPT_DESCRIPTIONS_RECENT_CHANGES(ApiVersion.V3_2, List.of("GET"), List.of()),
+    /** {@code /concept-descriptions/{cdId}} */
+    CONCEPT_DESCRIPTION(ApiVersion.V3_0, List.of("GET", "PUT", "DELETE"), List.of("GET")),
+    /** {@code /concept-descriptions/{cdId}/$signed} */
+    CONCEPT_DESCRIPTION_SIGNED(ApiVersion.V3_2, List.of("GET"), List.of());
 
     private final ApiVersion since;
     private final List<String> methods;
@@ -59,8 +93,16 @@ public enum RouteKind {
         return methods;
     }
 
-    /** The methods this server implements (phase 2: the GETs of the read profile and of Blob attachments). */
+    /** The methods this server implements (the GETs of the read profiles and of Blob attachments). */
     public List<String> served() {
         return served;
     }
+
+    /** Whether the resource belongs to a submodel ({@code …/submodels/{id}…} or the submodel list). */
+    public boolean isSubmodelResource() {
+        return switch (this) {
+            case SUBMODELS, SUBMODEL, ELEMENTS, ELEMENT, ATTACHMENT, INVOKE, OPERATION_STATUS, OPERATION_RESULT -> true;
+            default -> false;
+        };
+    }
 }
```

`aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/routing/RouteParser.java` (patch):

```diff
diff --git a/aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/routing/RouteParser.java b/aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/routing/RouteParser.java
index 59a11f0..fe62c03 100644
--- a/aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/routing/RouteParser.java
+++ b/aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/routing/RouteParser.java
@@ -7,38 +7,75 @@ import org.eclipse.slm.aas.server.core.provider.IdShortPath;
 
 import java.util.List;
 import java.util.Optional;
+import java.util.Set;
 
 /**
  * Parses the decoded path segments below an endpoint's base path into a {@link Route}. Ids are Base64URL-decoded
  * and idShort paths validated here, so that malformed ones are answered with 400 before any provider is asked.
  *
+ * <p>A parser knows which of the APIs {@link #SHELLS}, {@link #AAS}, {@link #SUBMODELS} and
+ * {@link #CONCEPT_DESCRIPTIONS} its endpoint serves; the paths of the others are unknown to it (and their
+ * {@code /query/…} routes too), so that an adapter leaves them to the application.
+ *
  * <p><b>Internal:</b> used by the server core; not part of the public API and may change without notice.
  */
 public final class RouteParser {
 
+    /** The AAS Repository: {@code /shells/…}. */
+    public static final String SHELLS = "shells";
+    /** The AAS Service form of a single-shell endpoint: {@code /aas/…}. */
+    public static final String AAS = "aas";
+    /** The Submodel Repository: {@code /submodels/…}. */
+    public static final String SUBMODELS = "submodels";
+    /** The Concept Description Repository: {@code /concept-descriptions/…}. */
+    public static final String CONCEPT_DESCRIPTIONS = "concept-descriptions";
+
+    private static final Set<String> ALL = Set.of(SHELLS, AAS, SUBMODELS, CONCEPT_DESCRIPTIONS);
+
     private final ApiVersion apiVersion;
+    private final Set<String> apis;
 
+    /** A parser for every API, as for an endpoint that serves all of them. */
     public RouteParser(ApiVersion apiVersion) {
+        this(apiVersion, ALL);
+    }
+
+    /**
+     * @param apiVersion the endpoint's API version
+     * @param apis       the APIs the endpoint serves, a subset of {@link #SHELLS}, {@link #AAS}, {@link #SUBMODELS},
+     *                   {@link #CONCEPT_DESCRIPTIONS}
+     */
+    public RouteParser(ApiVersion apiVersion, Set<String> apis) {
         this.apiVersion = apiVersion;
+        if (!ALL.containsAll(apis)) {
+            throw new IllegalArgumentException("Unknown API in " + apis);
+        }
+        this.apis = Set.copyOf(apis);
     }
 
-    /** Whether the segment is the first segment of an AAS API of any version served by this phase. */
+    /**
+     * Whether the segment is the first segment of an AAS API of any version: {@code shells}, {@code aas},
+     * {@code submodels}, {@code concept-descriptions}, {@code description}, {@code serialization}, {@code query}.
+     * Used for the overlap detection of endpoints, independently of what an endpoint serves.
+     */
     public static boolean isApiRoot(String firstSegment) {
         return rootSince(firstSegment) != null;
     }
 
     /**
-     * Whether the first segment below the base path belongs to an API root that exists in this parser's version:
-     * {@code query} exists from V3.1, so a V3.0 endpoint does not claim {@code {base}/query/**}.
+     * Whether the first segment below the base path belongs to an API root that this parser serves in its version:
+     * {@code description} and {@code serialization} always, {@code query} from V3.1, the others if they are among the
+     * parser's APIs.
      */
     public boolean claims(String firstSegment) {
         var since = rootSince(firstSegment);
-        return since != null && apiVersion.isAtLeast(since);
+        return since != null && apiVersion.isAtLeast(since)
+                && (!ALL.contains(firstSegment) || apis.contains(firstSegment));
     }
 
     private static ApiVersion rootSince(String firstSegment) {
         return switch (firstSegment) {
-            case "submodels", "description", "serialization" -> ApiVersion.V3_0;
+            case SHELLS, AAS, SUBMODELS, CONCEPT_DESCRIPTIONS, "description", "serialization" -> ApiVersion.V3_0;
             case "query" -> ApiVersion.V3_1;
             default -> null;
         };
@@ -64,92 +101,198 @@ public final class RouteParser {
     }
 
     private Optional<Route> parse(List<String> s, boolean decode) {
-        if (s.isEmpty()) {
+        if (s.isEmpty() || !claims(s.getFirst())) {
             return Optional.empty();
         }
         var route = switch (s.getFirst()) {
-            case "description" -> s.size() == 1 ? route(RouteKind.DESCRIPTION, null) : null;
-            case "serialization" -> s.size() == 1 ? route(RouteKind.SERIALIZATION, null) : null;
-            case "query" -> s.size() == 2 && s.get(1).equals("submodels") ? route(RouteKind.QUERY_SUBMODELS, null) : null;
-            case "submodels" -> submodels(s, decode);
+            case "description" -> s.size() == 1 ? route(RouteKind.DESCRIPTION) : null;
+            case "serialization" -> s.size() == 1 ? route(RouteKind.SERIALIZATION) : null;
+            case "query" -> s.size() == 2 ? query(s.get(1)) : null;
+            case SHELLS -> shells(s, decode);
+            case AAS -> shell(Route.Scope.AAS, null, s.subList(1, s.size()), decode);
+            case SUBMODELS -> submodels(s, decode);
+            case CONCEPT_DESCRIPTIONS -> conceptDescriptions(s, decode);
             default -> null;
         };
         return Optional.ofNullable(route).filter(r -> apiVersion.isAtLeast(r.kind().since()));
     }
 
+    private Route query(String api) {
+        if (!apis.contains(api)) {
+            return null;
+        }
+        return switch (api) {
+            case SHELLS -> route(RouteKind.QUERY_SHELLS);
+            case SUBMODELS -> route(RouteKind.QUERY_SUBMODELS);
+            case CONCEPT_DESCRIPTIONS -> route(RouteKind.QUERY_CONCEPT_DESCRIPTIONS);
+            default -> null;
+        };
+    }
+
+    private Route shells(List<String> s, boolean decode) {
+        if (s.size() == 1) {
+            return route(RouteKind.SHELLS);
+        }
+        var second = s.get(1);
+        if (s.size() == 2 && second.equals("$recent-changes")) {
+            return route(RouteKind.SHELLS_RECENT_CHANGES);
+        }
+        if (Representation.ofSegment(second).isPresent()) {
+            return s.size() == 2 && second.equals(Representation.REFERENCE.segment())
+                    ? new Route(RouteKind.SHELLS, Representation.REFERENCE, null, null) : null;
+        }
+        var shellId = decode ? decodeId(second) : null;
+        return shell(Route.Scope.SHELL, shellId, s.subList(2, s.size()), decode);
+    }
+
+    /** The resources of one shell; {@code rest} is the path after {@code /shells/{aasId}} or {@code /aas}. */
+    private Route shell(Route.Scope scope, String shellId, List<String> rest, boolean decode) {
+        if (rest.isEmpty()) {
+            return shellRoute(RouteKind.SHELL, Representation.NORMAL, scope, shellId, null);
+        }
+        var first = rest.getFirst();
+        if (rest.size() == 1) {
+            return switch (first) {
+                case "$reference" -> shellRoute(RouteKind.SHELL, Representation.REFERENCE, scope, shellId, null);
+                case "$signed" -> scope == Route.Scope.SHELL
+                        ? shellRoute(RouteKind.SHELL_SIGNED, Representation.NORMAL, scope, shellId, null) : null;
+                case "$history" -> scope == Route.Scope.SHELL
+                        ? shellRoute(RouteKind.SHELL_HISTORY, Representation.NORMAL, scope, shellId, null) : null;
+                case "asset-information" ->
+                        shellRoute(RouteKind.ASSET_INFORMATION, Representation.NORMAL, scope, shellId, null);
+                case "submodel-refs" ->
+                        shellRoute(RouteKind.SUBMODEL_REFS, Representation.NORMAL, scope, shellId, null);
+                default -> null;
+            };
+        }
+        if (rest.size() == 2 && first.equals("asset-information") && rest.get(1).equals("thumbnail")) {
+            return shellRoute(RouteKind.THUMBNAIL, Representation.NORMAL, scope, shellId, null);
+        }
+        if (rest.size() == 2 && first.equals("submodel-refs")) {
+            return shellRoute(RouteKind.SUBMODEL_REF, Representation.NORMAL, scope, shellId,
+                    decode ? decodeId(rest.get(1)) : null);
+        }
+        if (first.equals("submodels") && Representation.ofSegment(rest.get(1)).isEmpty()
+                && !rest.get(1).equals("$recent-changes")) {
+            return submodel(scope, shellId, rest.get(1), rest.subList(2, rest.size()), decode);
+        }
+        return null;
+    }
+
+    private static Route shellRoute(RouteKind kind, Representation representation, Route.Scope scope, String shellId,
+                                    String submodelId) {
+        return new Route(kind, representation, scope, shellId, submodelId, null, null);
+    }
+
     private Route submodels(List<String> s, boolean decode) {
         if (s.size() == 1) {
-            return route(RouteKind.SUBMODELS, null);
+            return route(RouteKind.SUBMODELS);
         }
         var second = s.get(1);
         if (s.size() == 2 && second.equals("$recent-changes")) {
-            return route(RouteKind.SUBMODELS_RECENT_CHANGES, null);
+            return route(RouteKind.SUBMODELS_RECENT_CHANGES);
         }
         var listRepresentation = Representation.ofSegment(second);
         if (listRepresentation.isPresent()) {
             return s.size() == 2 ? new Route(RouteKind.SUBMODELS, listRepresentation.get(), null, null) : null;
         }
-        var id = decode ? decodeId(second) : null;
-        if (s.size() == 2) {
-            return route(RouteKind.SUBMODEL, id);
+        return submodel(Route.Scope.REPOSITORY, null, second, s.subList(2, s.size()), decode);
+    }
+
+    /**
+     * One submodel and its elements; {@code rest} is the path after {@code …/submodels/{id}}. {@code $signed} and
+     * {@code $history} exist at the top level only.
+     */
+    private Route submodel(Route.Scope scope, String shellId, String idSegment, List<String> rest, boolean decode) {
+        var id = decode ? decodeId(idSegment) : null;
+        if (rest.isEmpty()) {
+            return new Route(RouteKind.SUBMODEL, Representation.NORMAL, scope, shellId, id, null, null);
         }
-        var third = s.get(2);
-        if (s.size() == 3) {
-            if (third.equals("$signed")) {
-                return route(RouteKind.SUBMODEL_SIGNED, id);
+        var first = rest.getFirst();
+        if (rest.size() == 1) {
+            if (scope == Route.Scope.REPOSITORY && first.equals("$signed")) {
+                return new Route(RouteKind.SUBMODEL_SIGNED, Representation.NORMAL, scope, shellId, id, null, null);
             }
-            if (third.equals("$history")) {
-                return route(RouteKind.SUBMODEL_HISTORY, id);
+            if (scope == Route.Scope.REPOSITORY && first.equals("$history")) {
+                return new Route(RouteKind.SUBMODEL_HISTORY, Representation.NORMAL, scope, shellId, id, null, null);
             }
-            if (third.equals("submodel-elements")) {
-                return route(RouteKind.ELEMENTS, id);
+            if (first.equals("submodel-elements")) {
+                return new Route(RouteKind.ELEMENTS, Representation.NORMAL, scope, shellId, id, null, null);
             }
-            return Representation.ofSegment(third).map(r -> new Route(RouteKind.SUBMODEL, r, id, null)).orElse(null);
+            return Representation.ofSegment(first)
+                    .map(r -> new Route(RouteKind.SUBMODEL, r, scope, shellId, id, null, null)).orElse(null);
         }
-        if (!third.equals("submodel-elements")) {
+        if (!first.equals("submodel-elements")) {
             return null;
         }
-        return elements(id, s.subList(3, s.size()), decode);
+        return elements(scope, shellId, id, rest.subList(1, rest.size()), decode);
     }
 
-    private Route elements(String id, List<String> s, boolean decode) {
+    private Route elements(Route.Scope scope, String shellId, String id, List<String> s, boolean decode) {
         var first = s.getFirst();
         var listRepresentation = Representation.ofSegment(first);
         if (listRepresentation.isPresent()) {
-            return s.size() == 1 ? new Route(RouteKind.ELEMENTS, listRepresentation.get(), id, null) : null;
+            return s.size() == 1
+                    ? new Route(RouteKind.ELEMENTS, listRepresentation.get(), scope, shellId, id, null, null) : null;
         }
         var path = decode ? parsePath(first) : null;
         if (s.size() == 1) {
-            return new Route(RouteKind.ELEMENT, Representation.NORMAL, id, path);
+            return element(RouteKind.ELEMENT, Representation.NORMAL, scope, shellId, id, path);
         }
         var rest = s.subList(1, s.size());
         var next = rest.getFirst();
         if (rest.size() == 1) {
             if (next.equals("attachment")) {
-                return new Route(RouteKind.ATTACHMENT, Representation.NORMAL, id, path);
+                return element(RouteKind.ATTACHMENT, Representation.NORMAL, scope, shellId, id, path);
             }
             if (next.equals("invoke") || next.equals("invoke-async")) {
-                return new Route(RouteKind.INVOKE, Representation.NORMAL, id, path);
+                return element(RouteKind.INVOKE, Representation.NORMAL, scope, shellId, id, path);
             }
-            return Representation.ofSegment(next).map(r -> new Route(RouteKind.ELEMENT, r, id, path)).orElse(null);
+            return Representation.ofSegment(next)
+                    .map(r -> element(RouteKind.ELEMENT, r, scope, shellId, id, path)).orElse(null);
         }
         if (rest.size() == 2 && (next.equals("invoke") || next.equals("invoke-async"))
                 && rest.get(1).equals("$value")) {
-            return new Route(RouteKind.INVOKE, Representation.VALUE, id, path);
+            return element(RouteKind.INVOKE, Representation.VALUE, scope, shellId, id, path);
         }
         if (rest.size() == 2 && next.equals("operation-status")) {
-            return new Route(RouteKind.OPERATION_STATUS, Representation.NORMAL, id, path);
+            return element(RouteKind.OPERATION_STATUS, Representation.NORMAL, scope, shellId, id, path);
         }
         if (next.equals("operation-results") && (rest.size() == 2
                 || (rest.size() == 3 && rest.get(2).equals("$value")))) {
-            return new Route(RouteKind.OPERATION_RESULT,
-                    rest.size() == 3 ? Representation.VALUE : Representation.NORMAL, id, path);
+            return element(RouteKind.OPERATION_RESULT,
+                    rest.size() == 3 ? Representation.VALUE : Representation.NORMAL, scope, shellId, id, path);
         }
         return null;
     }
 
-    private static Route route(RouteKind kind, String id) {
-        return new Route(kind, Representation.NORMAL, id, null);
+    private static Route element(RouteKind kind, Representation representation, Route.Scope scope, String shellId,
+                                 String id, IdShortPath path) {
+        return new Route(kind, representation, scope, shellId, id, path, null);
+    }
+
+    private Route conceptDescriptions(List<String> s, boolean decode) {
+        if (s.size() == 1) {
+            return route(RouteKind.CONCEPT_DESCRIPTIONS);
+        }
+        var second = s.get(1);
+        if (s.size() == 2 && second.equals("$recent-changes")) {
+            return route(RouteKind.CONCEPT_DESCRIPTIONS_RECENT_CHANGES);
+        }
+        if (Representation.ofSegment(second).isPresent() || s.size() > 3) {
+            return null;
+        }
+        var id = decode ? decodeId(second) : null;
+        if (s.size() == 2) {
+            return new Route(RouteKind.CONCEPT_DESCRIPTION, Representation.NORMAL, Route.Scope.REPOSITORY, null, null,
+                    null, id);
+        }
+        return s.get(2).equals("$signed") ? new Route(RouteKind.CONCEPT_DESCRIPTION_SIGNED, Representation.NORMAL,
+                Route.Scope.REPOSITORY, null, null, null, id) : null;
+    }
+
+    private static Route route(RouteKind kind) {
+        return new Route(kind, Representation.NORMAL, null, null);
     }
 
     private static String decodeId(String segment) {
```

- [ ] **Step 4: Run the tests**

```bash
mvn -B verify -Dgpg.skip=true -pl aas.server/aas.server.core -am \
    -Dtest='org.eclipse.slm.aas.server.**' -Dsurefire.failIfNoSpecifiedTests=false \
    2>&1 | grep -E 'Tests run: [0-9]+, Failures: [0-9]+, Errors: [0-9]+, Skipped: [0-9]+$|BUILD'
```

Expected: the last `Tests run` line is `Tests run: 156, Failures: 0, Errors: 0, Skipped: 0`, then `BUILD SUCCESS`.

- [ ] **Step 5: Commit**

```bash
git add aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/handler/AasEndpointHandler.java \
        aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/routing/ModifierRules.java \
        aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/routing/OffsetCursor.java \
        aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/routing/Route.java \
        aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/routing/RouteKind.java \
        aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/routing/RouteParser.java \
        aas.server/aas.server.core/src/test/java/org/eclipse/slm/aas/server/core/endpoint/AasEndpointTest.java \
        aas.server/aas.server.core/src/test/java/org/eclipse/slm/aas/server/core/handler/AasEndpointHandlerTest.java \
        aas.server/aas.server.core/src/test/java/org/eclipse/slm/aas/server/core/internal/routing/CompositeCursorTest.java \
        aas.server/aas.server.core/src/test/java/org/eclipse/slm/aas/server/core/internal/routing/ModifierRulesTest.java \
        aas.server/aas.server.core/src/test/java/org/eclipse/slm/aas/server/core/internal/routing/RouteParserTest.java
git commit -m "feat(server): Route the AAS Repository, AAS Service and Concept Description Repository paths"
```

### Task 5: Merged lists, resolvers and the submodel references of a shell

Decision 11 and Decision 4. `MergedLister` is the phase 2 algorithm of `SubmodelLister` unchanged, parameterised over provider and item type; `SubmodelLister` keeps its constructor and `list` signature, so `SubmodelListerTest` and `MultiProviderPagingTest` stay green unchanged. `TestProviders.Contributing` is a submodel provider that contributes ids through `submodelIdsOf`.

**Files:**
- Modify: `aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/model/References.java`
- Modify: `aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/routing/CompositeCursor.java`
- Create: `aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/routing/ConceptDescriptionLister.java`
- Create: `aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/routing/ConceptDescriptionResolver.java`
- Create: `aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/routing/MergedLister.java`
- Create: `aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/routing/ShellLister.java`
- Create: `aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/routing/ShellResolver.java`
- Modify: `aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/routing/SubmodelLister.java`
- Create: `aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/routing/SubmodelReferences.java`
- Modify: `aas.server/aas.server.core/src/test/java/org/eclipse/slm/aas/server/core/internal/model/ReferencesAndPathsTest.java`
- Create: `aas.server/aas.server.core/src/test/java/org/eclipse/slm/aas/server/core/internal/routing/ShellAndConceptDescriptionListerTest.java`
- Create: `aas.server/aas.server.core/src/test/java/org/eclipse/slm/aas/server/core/internal/routing/SubmodelReferencesTest.java`
- Modify: `aas.server/aas.server.core/src/test/java/org/eclipse/slm/aas/server/core/testing/TestProviders.java`

- [ ] **Step 1: Write the failing tests**

Apply the patches with `git apply` (or make the same edits by hand) and create the new files exactly as shown.

`aas.server/aas.server.core/src/test/java/org/eclipse/slm/aas/server/core/internal/model/ReferencesAndPathsTest.java` (patch):

```diff
diff --git a/aas.server/aas.server.core/src/test/java/org/eclipse/slm/aas/server/core/internal/model/ReferencesAndPathsTest.java b/aas.server/aas.server.core/src/test/java/org/eclipse/slm/aas/server/core/internal/model/ReferencesAndPathsTest.java
index 65a59ad..f634247 100644
--- a/aas.server/aas.server.core/src/test/java/org/eclipse/slm/aas/server/core/internal/model/ReferencesAndPathsTest.java
+++ b/aas.server/aas.server.core/src/test/java/org/eclipse/slm/aas/server/core/internal/model/ReferencesAndPathsTest.java
@@ -24,6 +24,17 @@ class ReferencesAndPathsTest {
                 .containsExactly(tuple(KeyTypes.SUBMODEL, "urn:x"));
     }
 
+    @Test
+    void shellReferenceAndTheSubmodelIdOfAReference() {
+        assertThat(References.ofShell("urn:aas").getKeys()).extracting(Key::getType, Key::getValue)
+                .containsExactly(tuple(KeyTypes.ASSET_ADMINISTRATION_SHELL, "urn:aas"));
+        assertThat(References.submodelIdOf(References.ofSubmodel("urn:x"))).contains("urn:x");
+        assertThat(References.submodelIdOf(References.ofShell("urn:aas"))).isEmpty();
+        assertThat(References.submodelIdOf(new org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultReference()))
+                .isEmpty();
+        assertThat(References.submodelIdOf(null)).isEmpty();
+    }
+
     @Test
     void elementReferenceFollowsThePathWithTypedKeysAndIndices() {
         var nested = IdShortPath.parse("Nameplate.Address.City");
```

`aas.server/aas.server.core/src/test/java/org/eclipse/slm/aas/server/core/internal/routing/ShellAndConceptDescriptionListerTest.java` (new, complete content):

```java
package org.eclipse.slm.aas.server.core.internal.routing;

import org.eclipse.digitaltwin.aas4j.v3.model.AssetAdministrationShell;
import org.eclipse.digitaltwin.aas4j.v3.model.ConceptDescription;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultSpecificAssetId;
import org.eclipse.slm.aas.core.paging.Page;
import org.eclipse.slm.aas.core.paging.PageRequest;
import org.eclipse.slm.aas.core.version.ApiVersion;
import org.eclipse.slm.aas.server.core.endpoint.ListErrorPolicy;
import org.eclipse.slm.aas.server.core.error.BadRequestException;
import org.eclipse.slm.aas.server.core.provider.ConceptDescriptionFilter;
import org.eclipse.slm.aas.server.core.provider.FilterParameter;
import org.eclipse.slm.aas.server.core.provider.RequestContext;
import org.eclipse.slm.aas.server.core.provider.ShellFilter;
import org.eclipse.slm.aas.server.core.testing.TestProviders;
import org.eclipse.slm.aas.server.core.testing.TestShells;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ShellAndConceptDescriptionListerTest {

    private final RequestContext ctx = RequestContext.of(ApiVersion.V3_2);

    private static List<String> shellIds(Page<AssetAdministrationShell> page) {
        return page.items().stream().map(AssetAdministrationShell::getId).toList();
    }

    @Test
    void shellsArePagedAcrossProvidersSortedByIdWithAnOpaqueCursor() {
        var first = new TestProviders.FixedShells(TestShells.shell("urn:aas:b", "B"), TestShells.shell("urn:aas:a", "A"));
        var second = new TestProviders.FixedShells(TestShells.shell("urn:aas:c", "C"));
        var lister = new ShellLister(List.of(first, second), ListErrorPolicy.FAIL);

        var page1 = lister.list(ShellFilter.none(), PageRequest.of(2), ctx);
        var page2 = lister.list(ShellFilter.none(), new PageRequest(2, page1.nextCursor().orElseThrow()), ctx);

        assertThat(shellIds(page1)).containsExactly("urn:aas:a", "urn:aas:b");
        assertThat(shellIds(page2)).containsExactly("urn:aas:c");
        assertThat(page2.nextCursor()).isEmpty();
        assertThat(shellIds(lister.list(ShellFilter.none(), PageRequest.unpaged(), ctx)))
                .containsExactly("urn:aas:a", "urn:aas:b", "urn:aas:c");
        var foreign = new SubmodelLister(List.of(new TestProviders.Fixed()), ListErrorPolicy.FAIL);
        assertThatThrownBy(() -> foreign.list(org.eclipse.slm.aas.server.core.provider.SubmodelFilter.none(),
                new PageRequest(2, page1.nextCursor().orElseThrow()), ctx)).isInstanceOf(BadRequestException.class);
    }

    @Test
    void theSdkAppliesTheShellFiltersAProviderDoesNotDeclare() {
        var all = new TestProviders.FixedShells(TestShells.shell("urn:aas:a", "A"), TestShells.shell("urn:aas:b", "B"));
        var claimsAssetIds = new TestProviders.FixedShells(TestShells.shell("urn:aas:c", "C")) {
            @Override
            public Set<FilterParameter> supportedFilters() {
                return Set.of(FilterParameter.ASSET_IDS);
            }
        };
        var lister = new ShellLister(List.of(all, claimsAssetIds), ListErrorPolicy.FAIL);
        var serialOfB = new DefaultSpecificAssetId.Builder().name("serial").value("B-sn").build();

        assertThat(shellIds(lister.list(ShellFilter.none().withAssetIds(List.of(serialOfB)), PageRequest.unpaged(),
                ctx))).containsExactly("urn:aas:b", "urn:aas:c");
        assertThat(shellIds(lister.list(ShellFilter.none().withIdShort("C"), PageRequest.unpaged(), ctx)))
                .containsExactly("urn:aas:c");
    }

    @Test
    void conceptDescriptionsAreFilteredAndPagedLikeTheOtherLists() {
        var provider = new TestProviders.FixedConceptDescriptions(
                TestShells.conceptDescription("urn:cd:2", "Pressure", "0173-1#02-BBB#001"),
                TestShells.conceptDescription("urn:cd:1", "Temperature", "0173-1#02-AAA#001"),
                TestShells.conceptDescription("urn:cd:3", "Plain", null));
        var lister = new ConceptDescriptionLister(List.of(provider), ListErrorPolicy.FAIL);

        var page = lister.list(ConceptDescriptionFilter.none(), PageRequest.of(2), ctx);
        assertThat(page.items()).extracting(ConceptDescription::getId).containsExactly("urn:cd:1", "urn:cd:2");
        assertThat(lister.list(ConceptDescriptionFilter.none(), new PageRequest(2, page.nextCursor().orElseThrow()),
                ctx).items()).extracting(ConceptDescription::getId).containsExactly("urn:cd:3");
        assertThat(lister.list(ConceptDescriptionFilter.none().withIsCaseOf(TestShells.globalReference(
                "0173-1#02-AAA#001")), PageRequest.unpaged(), ctx).items())
                .extracting(ConceptDescription::getId).containsExactly("urn:cd:1");
        assertThat(lister.list(ConceptDescriptionFilter.none().withDataSpecificationRef(TestShells.globalReference(
                TestShells.IEC61360)), PageRequest.unpaged(), ctx).items()).hasSize(2);
    }

    @Test
    void failingShellProvidersFailTheListOrAreSkipped() {
        var failing = new TestProviders.FixedShells() {
            @Override
            public Page<AssetAdministrationShell> listShells(ShellFilter filter, PageRequest page, RequestContext ctx) {
                throw new IllegalStateException("down");
            }
        };
        var working = new TestProviders.FixedShells(TestShells.shell("urn:aas:a", "A"));

        assertThatThrownBy(() -> new ShellLister(List.of(failing, working), ListErrorPolicy.FAIL)
                .list(ShellFilter.none(), PageRequest.unpaged(), ctx)).hasMessage("down");
        assertThat(shellIds(new ShellLister(List.of(failing, working), ListErrorPolicy.SKIP_AND_LOG)
                .list(ShellFilter.none(), PageRequest.unpaged(), ctx))).containsExactly("urn:aas:a");
    }
}
```

`aas.server/aas.server.core/src/test/java/org/eclipse/slm/aas/server/core/internal/routing/SubmodelReferencesTest.java` (new, complete content):

```java
package org.eclipse.slm.aas.server.core.internal.routing;

import org.eclipse.digitaltwin.aas4j.v3.model.Reference;
import org.eclipse.slm.aas.core.version.ApiVersion;
import org.eclipse.slm.aas.server.core.endpoint.ListErrorPolicy;
import org.eclipse.slm.aas.server.core.internal.model.References;
import org.eclipse.slm.aas.server.core.provider.RequestContext;
import org.eclipse.slm.aas.server.core.provider.SubmodelProvider;
import org.eclipse.slm.aas.server.core.testing.TestProviders;
import org.eclipse.slm.aas.server.core.testing.TestShells;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SubmodelReferencesTest {

    private final RequestContext ctx = RequestContext.of(ApiVersion.V3_2);
    private final org.eclipse.digitaltwin.aas4j.v3.model.AssetAdministrationShell shell =
            TestShells.shell("urn:aas:1", "Robot", "urn:sm:own", "urn:sm:shared");

    private static List<String> ids(List<Reference> references) {
        return references.stream().map(r -> References.submodelIdOf(r).orElse("?")).toList();
    }

    @Test
    void mergesTheShellsReferencesWithTheContributedIdsInRegistrationOrderWithoutDuplicates() {
        var first = new TestProviders.Contributing(Map.of("urn:aas:1", List.of("urn:sm:a", "urn:sm:shared", "")));
        var second = new TestProviders.Contributing(Map.of("urn:aas:1", List.of("urn:sm:b", "urn:sm:a")));
        var references = new SubmodelReferences(List.of(first, second), ListErrorPolicy.FAIL);

        var merged = references.of(shell, ctx);

        assertThat(ids(merged)).containsExactly("urn:sm:own", "urn:sm:shared", "urn:sm:a", "urn:sm:b");
        assertThat(merged.get(0)).isSameAs(shell.getSubmodels().get(0));
        assertThat(merged.get(2)).isEqualTo(References.ofSubmodel("urn:sm:a"));
        assertThat(ids(references.of(TestShells.shell("urn:aas:2", "Other"), ctx))).isEmpty();
    }

    @Test
    void containsStopsAtTheFirstMatch() {
        var first = new TestProviders.Contributing(Map.of("urn:aas:1", List.of("urn:sm:a")));
        var second = new TestProviders.Contributing(Map.of("urn:aas:1", List.of("urn:sm:b")));
        var references = new SubmodelReferences(List.of(first, second), ListErrorPolicy.FAIL);

        assertThat(references.contains(shell, "urn:sm:own", ctx)).isTrue();
        assertThat(first.askedFor).isEmpty();
        assertThat(references.contains(shell, "urn:sm:a", ctx)).isTrue();
        assertThat(second.askedFor).isEmpty();
        assertThat(references.contains(shell, "urn:sm:b", ctx)).isTrue();
        assertThat(references.contains(shell, "urn:sm:missing", ctx)).isFalse();
    }

    @Test
    void failingContributorsFailTheRequestOrAreSkipped() {
        var failing = new TestProviders.Contributing(Map.of()) {
            @Override
            public List<String> submodelIdsOf(String shellId, RequestContext ctx) {
                throw new IllegalStateException("registry down");
            }
        };
        var working = new TestProviders.Contributing(Map.of("urn:aas:1", List.of("urn:sm:a")));
        List<SubmodelProvider> providers = List.of(failing, working);

        assertThatThrownBy(() -> new SubmodelReferences(providers, ListErrorPolicy.FAIL).of(shell, ctx))
                .hasMessage("registry down");
        assertThat(ids(new SubmodelReferences(providers, ListErrorPolicy.SKIP_AND_LOG).of(shell, ctx)))
                .containsExactly("urn:sm:own", "urn:sm:shared", "urn:sm:a");
        assertThat(new SubmodelReferences(providers, ListErrorPolicy.SKIP_AND_LOG).contains(shell, "urn:sm:a", ctx))
                .isTrue();
    }
}
```

`aas.server/aas.server.core/src/test/java/org/eclipse/slm/aas/server/core/testing/TestProviders.java` (patch):

```diff
diff --git a/aas.server/aas.server.core/src/test/java/org/eclipse/slm/aas/server/core/testing/TestProviders.java b/aas.server/aas.server.core/src/test/java/org/eclipse/slm/aas/server/core/testing/TestProviders.java
index 5843caf..18662f6 100644
--- a/aas.server/aas.server.core/src/test/java/org/eclipse/slm/aas/server/core/testing/TestProviders.java
+++ b/aas.server/aas.server.core/src/test/java/org/eclipse/slm/aas/server/core/testing/TestProviders.java
@@ -208,4 +208,25 @@ public final class TestProviders {
             return new Page<>(List.copyOf(conceptDescriptions.values()), Optional.empty());
         }
     }
+
+    /**
+     * Serves fixed submodels like {@link Fixed} and contributes submodel ids to shells through
+     * {@code submodelIdsOf}; records the shells it was asked for.
+     */
+    public static class Contributing extends Fixed {
+
+        private final Map<String, List<String>> idsByShell;
+        public final List<String> askedFor = new CopyOnWriteArrayList<>();
+
+        public Contributing(Map<String, List<String>> idsByShell, Submodel... submodels) {
+            super(submodels);
+            this.idsByShell = Map.copyOf(idsByShell);
+        }
+
+        @Override
+        public List<String> submodelIdsOf(String shellId, RequestContext ctx) {
+            askedFor.add(shellId);
+            return idsByShell.getOrDefault(shellId, List.of());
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

`aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/model/References.java` (patch):

```diff
diff --git a/aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/model/References.java b/aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/model/References.java
index e6b5192..b344994 100644
--- a/aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/model/References.java
+++ b/aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/model/References.java
@@ -25,11 +25,12 @@ import org.eclipse.slm.aas.server.core.provider.IdShortPath;
 
 import java.util.ArrayList;
 import java.util.List;
+import java.util.Optional;
 
 /**
  * The {@code $reference} representation: a {@code ModelReference} whose first key is the submodel and whose further
  * keys follow the idShort path, typed by the element (e.g. {@code SubmodelElementCollection}, {@code Property});
- * list items are keyed by their index.
+ * list items are keyed by their index. A shell's reference has one {@code AssetAdministrationShell} key.
  *
  * <p><b>Internal:</b> used by the server core; not part of the public API and may change without notice.
  */
@@ -38,6 +39,27 @@ public final class References {
     private References() {
     }
 
+    /** The reference of a shell: one key {@code AssetAdministrationShell} with its id. */
+    public static Reference ofShell(String shellId) {
+        return new DefaultReference.Builder()
+                .type(ReferenceTypes.MODEL_REFERENCE)
+                .keys(key(KeyTypes.ASSET_ADMINISTRATION_SHELL, shellId))
+                .build();
+    }
+
+    /**
+     * The submodel id a submodel reference of a shell points to: the value of its first key if that key is of type
+     * {@code Submodel}; empty for any other reference.
+     */
+    public static Optional<String> submodelIdOf(Reference reference) {
+        if (reference == null || reference.getKeys() == null || reference.getKeys().isEmpty()) {
+            return Optional.empty();
+        }
+        var first = reference.getKeys().getFirst();
+        return first != null && first.getType() == KeyTypes.SUBMODEL ? Optional.ofNullable(first.getValue())
+                : Optional.empty();
+    }
+
     /** The reference of a submodel: one key {@code Submodel} with its id. */
     public static Reference ofSubmodel(String submodelId) {
         return new DefaultReference.Builder()
```

`aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/routing/CompositeCursor.java` (patch):

```diff
diff --git a/aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/routing/CompositeCursor.java b/aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/routing/CompositeCursor.java
index 5e921bc..5e177e8 100644
--- a/aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/routing/CompositeCursor.java
+++ b/aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/routing/CompositeCursor.java
@@ -2,8 +2,6 @@ package org.eclipse.slm.aas.server.core.internal.routing;
 
 import org.eclipse.slm.aas.server.core.error.BadRequestException;
 
-import org.eclipse.slm.aas.server.core.provider.SubmodelProvider;
-
 import java.nio.charset.StandardCharsets;
 import java.security.MessageDigest;
 import java.security.NoSuchAlgorithmException;
@@ -13,9 +11,9 @@ import java.util.Objects;
 import java.util.regex.Pattern;
 
 /**
- * The opaque cursor of the merged {@code GET /submodels} list: the index of the provider to continue with, a short
- * fingerprint of that provider and how to continue there. On the wire it is the Base64URL (no padding) of
- * {@code 2:<index>:<fingerprint>:<kind>:<inner>}.
+ * The opaque cursor of the merged lists ({@code GET /shells}, {@code /submodels}, {@code /concept-descriptions}):
+ * the index of the provider to continue with, a short fingerprint of that provider and how to continue there. On the
+ * wire it is the Base64URL (no padding) of {@code 2:<index>:<fingerprint>:<kind>:<inner>}.
  *
  * <p>The fingerprint (8 hex characters of the SHA-256 of the provider's class name, {@link #END_FINGERPRINT} for the
  * position behind the last provider) makes a cursor from another provider list, for example from before a
@@ -24,10 +22,10 @@ import java.util.regex.Pattern;
  * <p><b>Internal:</b> used by the server core; not part of the public API and may change without notice.
  *
  * @param providerIndex index of the provider in registration order
- * @param fingerprint   {@link #fingerprint(SubmodelProvider)} of that provider
+ * @param fingerprint   {@link #fingerprint(Object)} of that provider
  * @param kind          {@link Kind#START}: start that provider from its beginning; {@link Kind#NATIVE}: pass
  *                      {@code inner} back as the provider's own cursor; {@link Kind#SDK}: the provider does not page,
- *                      continue after the submodel id {@code inner} in id order
+ *                      continue after the id {@code inner} in id order
  * @param inner         the provider cursor or last id; {@code null} for {@code START}
  */
 public record CompositeCursor(int providerIndex, String fingerprint, Kind kind, String inner) {
@@ -76,7 +74,7 @@ public record CompositeCursor(int providerIndex, String fingerprint, Kind kind,
     }
 
     /** 8 hex characters of the SHA-256 of the provider's class name. */
-    public static String fingerprint(SubmodelProvider provider) {
+    public static String fingerprint(Object provider) {
         try {
             var hash = MessageDigest.getInstance("SHA-256")
                     .digest(provider.getClass().getName().getBytes(StandardCharsets.UTF_8));
```

`aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/routing/ConceptDescriptionLister.java` (new, complete content):

```java
package org.eclipse.slm.aas.server.core.internal.routing;

import org.eclipse.digitaltwin.aas4j.v3.model.ConceptDescription;
import org.eclipse.slm.aas.core.paging.Page;
import org.eclipse.slm.aas.core.paging.PageRequest;
import org.eclipse.slm.aas.server.core.endpoint.ListErrorPolicy;
import org.eclipse.slm.aas.server.core.error.BadRequestException;
import org.eclipse.slm.aas.server.core.provider.ConceptDescriptionFilter;
import org.eclipse.slm.aas.server.core.provider.ConceptDescriptionProvider;
import org.eclipse.slm.aas.server.core.provider.FilterParameter;
import org.eclipse.slm.aas.server.core.provider.RequestContext;

import java.util.List;
import java.util.function.Predicate;

/**
 * Builds one page of {@code GET /concept-descriptions} from all concept description providers, see
 * {@link MergedLister}. Filters a provider does not declare in {@link ConceptDescriptionProvider#supportedFilters()}
 * are applied here.
 *
 * <p><b>Internal:</b> used by the server core; not part of the public API and may change without notice.
 */
public final class ConceptDescriptionLister {

    private final MergedLister<ConceptDescriptionProvider, ConceptDescription> lister;

    public ConceptDescriptionLister(List<ConceptDescriptionProvider> providers, ListErrorPolicy errorPolicy) {
        this.lister = new MergedLister<>("concept description", providers, errorPolicy, ConceptDescription::getId,
                ConceptDescription::getIdShort);
    }

    /**
     * @throws BadRequestException if the cursor is invalid or does not belong to this list of providers, or a
     *                             provider rejects its inner cursor
     */
    public Page<ConceptDescription> list(ConceptDescriptionFilter filter, PageRequest request, RequestContext ctx) {
        return lister.list(request, (provider, page) -> provider.listConceptDescriptions(filter, page, ctx),
                provider -> sdkFilter(provider, filter));
    }

    private static Predicate<ConceptDescription> sdkFilter(ConceptDescriptionProvider provider,
                                                           ConceptDescriptionFilter filter) {
        if (filter.isEmpty()) {
            return c -> true;
        }
        var supported = provider.supportedFilters();
        var remaining = filter.withIdShort(supported.contains(FilterParameter.ID_SHORT) ? null : filter.idShort())
                .withIsCaseOf(supported.contains(FilterParameter.IS_CASE_OF) ? null : filter.isCaseOf())
                .withDataSpecificationRef(supported.contains(FilterParameter.DATA_SPECIFICATION_REF) ? null
                        : filter.dataSpecificationRef());
        return remaining::matches;
    }
}
```

`aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/routing/ConceptDescriptionResolver.java` (new, complete content):

```java
package org.eclipse.slm.aas.server.core.internal.routing;

import org.eclipse.digitaltwin.aas4j.v3.model.ConceptDescription;
import org.eclipse.slm.aas.server.core.provider.ConceptDescriptionProvider;
import org.eclipse.slm.aas.server.core.provider.RequestContext;

import java.util.List;
import java.util.Optional;

/**
 * Routes one concept description id to its provider: the first provider, in registration order, whose
 * {@link ConceptDescriptionProvider#handles(String)} returns {@code true}.
 *
 * <p><b>Internal:</b> used by the server core; not part of the public API and may change without notice.
 */
public final class ConceptDescriptionResolver {

    private final List<ConceptDescriptionProvider> providers;

    public ConceptDescriptionResolver(List<ConceptDescriptionProvider> providers) {
        this.providers = List.copyOf(providers);
    }

    /** The concept description, or empty if no provider handles the id or it does not have it. */
    public Optional<ConceptDescription> conceptDescription(String conceptDescriptionId, RequestContext ctx) {
        return providers.stream().filter(p -> p.handles(conceptDescriptionId)).findFirst()
                .flatMap(p -> p.getConceptDescription(conceptDescriptionId, ctx));
    }
}
```

`aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/routing/MergedLister.java` (new, complete content):

```java
package org.eclipse.slm.aas.server.core.internal.routing;

import org.eclipse.slm.aas.core.paging.Page;
import org.eclipse.slm.aas.core.paging.PageRequest;
import org.eclipse.slm.aas.server.core.endpoint.ListErrorPolicy;
import org.eclipse.slm.aas.server.core.error.BadRequestException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;
import java.util.function.Predicate;

/**
 * Builds one page of a merged list ({@code GET /shells}, {@code /submodels} or {@code /concept-descriptions}) from all
 * providers of one kind, in registration order, with an opaque {@link CompositeCursor}.
 *
 * <ul>
 *   <li>A provider that returns a cursor pages natively: its page is taken as is (filtered, never sliced) and its
 *   cursor is passed back to it for the next page. It must not return more than the requested limit.</li>
 *   <li>A provider that returns no cursor is complete: its items are sorted by id and the SDK pages them, the
 *   cursor remembering the last id. On the next request the provider is asked again and the SDK continues after
 *   that id.</li>
 *   <li>A page may end at a provider boundary and be shorter than the limit; a full page whose last provider is
 *   exhausted still carries a cursor to the next provider (which may lead to an empty last page).</li>
 *   <li>Items without id are left out (with a warning): they cannot be addressed and would break the id order.</li>
 *   <li>Every cursor carries the fingerprint of its provider, see {@link CompositeCursor}; a cursor that does not
 *   fit the provider list, or that a provider rejects (a {@code BadRequestException} or an
 *   {@code IllegalArgumentException} while parsing its inner cursor), is a 400, also under
 *   {@link ListErrorPolicy#SKIP_AND_LOG}.</li>
 *   <li>Filters a provider does not apply itself are applied here (the {@code sdkFilter} of {@link #list}).</li>
 *   <li>A failing provider fails the list ({@link ListErrorPolicy#FAIL}) or is left out with a warning
 *   ({@link ListErrorPolicy#SKIP_AND_LOG}).</li>
 * </ul>
 *
 * <p><b>Internal:</b> used by the server core; not part of the public API and may change without notice.
 *
 * @param <P> the provider type
 * @param <T> the item type
 */
public final class MergedLister<P, T> {

    private static final Logger LOG = LoggerFactory.getLogger(MergedLister.class);

    /** Asks one provider for one page. */
    @FunctionalInterface
    public interface Source<P, T> {
        Page<T> list(P provider, PageRequest request);
    }

    private final String kind;
    private final List<P> providers;
    private final ListErrorPolicy errorPolicy;
    private final Function<T, String> idOf;
    private final Function<T, String> idShortOf;

    /**
     * @param kind        the item kind for messages, e.g. {@code "submodel"}
     * @param providers   the providers in registration order
     * @param errorPolicy what a failing provider does to the list
     * @param idOf        the id of an item ({@code null} if it has none)
     * @param idShortOf   the idShort of an item, for the warning about items without id
     */
    public MergedLister(String kind, List<P> providers, ListErrorPolicy errorPolicy, Function<T, String> idOf,
                        Function<T, String> idShortOf) {
        this.kind = Objects.requireNonNull(kind, "kind");
        this.providers = List.copyOf(providers);
        this.errorPolicy = Objects.requireNonNull(errorPolicy, "errorPolicy");
        this.idOf = Objects.requireNonNull(idOf, "idOf");
        this.idShortOf = Objects.requireNonNull(idShortOf, "idShortOf");
    }

    /**
     * @param request   {@code limit} ({@code null}: everything) and the composite cursor of a previous page
     * @param source    asks a provider for a page (the request carries the provider's native cursor, if any)
     * @param sdkFilter the filter the SDK applies to a provider's items (the filters the provider does not apply)
     * @throws BadRequestException if the cursor is invalid or does not belong to this list of providers, or a
     *                             provider rejects its inner cursor
     */
    public Page<T> list(PageRequest request, Source<P, T> source, Function<P, Predicate<T>> sdkFilter) {
        var limit = request.limit();
        var position = request.cursor() == null ? start(0) : checked(CompositeCursor.decode(request.cursor()),
                request.cursor());
        var collected = new ArrayList<T>();
        var index = position.providerIndex();
        var state = position;
        var byId = Comparator.comparing(idOf);
        while (index < providers.size()) {
            if (limit != null && collected.size() >= limit) {
                return new Page<>(collected, Optional.of(state.encode()));
            }
            var remaining = limit == null ? null : limit - collected.size();
            var provider = providers.get(index);
            var nativeCursor = state.kind() == CompositeCursor.Kind.NATIVE ? state.inner() : null;
            var providerRequest = new PageRequest(remaining, nativeCursor);
            Page<T> page;
            try {
                page = Objects.requireNonNull(source.list(provider, providerRequest), "the provider returned null");
            } catch (RuntimeException e) {
                if (nativeCursor != null && e instanceof BadRequestException) {
                    throw e;
                }
                if (nativeCursor != null && e instanceof IllegalArgumentException) {
                    throw new BadRequestException("Invalid cursor '" + request.cursor() + "'", e);
                }
                if (errorPolicy == ListErrorPolicy.FAIL) {
                    throw e;
                }
                LOG.warn("{} provider {} failed while listing; leaving it out (SKIP_AND_LOG)", capitalized(),
                        provider.getClass().getName(), e);
                index++;
                state = start(index);
                continue;
            }
            var filter = sdkFilter.apply(provider);
            var items = page.items().stream().filter(item -> hasId(item, provider)).filter(filter).toList();
            if (page.nextCursor().isPresent()) {
                if (remaining != null && page.items().size() > remaining) {
                    throw new IllegalStateException(capitalized() + " provider " + provider.getClass().getName()
                            + " returned " + page.items().size() + " items and a cursor for limit " + remaining);
                }
                collected.addAll(items);
                return new Page<>(collected, Optional.of(new CompositeCursor(index,
                        CompositeCursor.fingerprint(provider), CompositeCursor.Kind.NATIVE, page.nextCursor().get())
                        .encode()));
            }
            if (state.kind() == CompositeCursor.Kind.NATIVE) {
                collected.addAll(items);
            } else {
                var after = state.kind() == CompositeCursor.Kind.SDK ? state.inner() : null;
                var sorted = items.stream().sorted(byId)
                        .filter(item -> after == null || idOf.apply(item).compareTo(after) > 0)
                        .toList();
                if (remaining != null && sorted.size() > remaining) {
                    var taken = sorted.subList(0, remaining);
                    collected.addAll(taken);
                    return new Page<>(collected, Optional.of(new CompositeCursor(index,
                            CompositeCursor.fingerprint(provider), CompositeCursor.Kind.SDK,
                            idOf.apply(taken.getLast())).encode()));
                }
                collected.addAll(sorted);
            }
            index++;
            state = start(index);
        }
        return new Page<>(collected, Optional.empty());
    }

    /** The start of provider {@code index}, or of the end behind the last provider. */
    private CompositeCursor start(int index) {
        return CompositeCursor.start(index, index < providers.size() ? CompositeCursor.fingerprint(providers.get(index))
                : CompositeCursor.END_FINGERPRINT);
    }

    private CompositeCursor checked(CompositeCursor cursor, String raw) {
        var expected = start(cursor.providerIndex() > providers.size() ? providers.size() : cursor.providerIndex())
                .fingerprint();
        if (cursor.providerIndex() > providers.size() || !cursor.fingerprint().equals(expected)
                || (cursor.providerIndex() == providers.size() && cursor.kind() != CompositeCursor.Kind.START)) {
            throw new BadRequestException("Invalid cursor '" + raw + "'");
        }
        return cursor;
    }

    private boolean hasId(T item, P provider) {
        if (item == null) {
            return false;
        }
        if (idOf.apply(item) == null) {
            LOG.warn("{} provider {} returned a {} without id (idShort '{}'); leaving it out", capitalized(),
                    provider.getClass().getName(), kind, idShortOf.apply(item));
            return false;
        }
        return true;
    }

    private String capitalized() {
        return Character.toUpperCase(kind.charAt(0)) + kind.substring(1);
    }
}
```

`aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/routing/ShellLister.java` (new, complete content):

```java
package org.eclipse.slm.aas.server.core.internal.routing;

import org.eclipse.digitaltwin.aas4j.v3.model.AssetAdministrationShell;
import org.eclipse.slm.aas.core.paging.Page;
import org.eclipse.slm.aas.core.paging.PageRequest;
import org.eclipse.slm.aas.server.core.endpoint.ListErrorPolicy;
import org.eclipse.slm.aas.server.core.error.BadRequestException;
import org.eclipse.slm.aas.server.core.provider.FilterParameter;
import org.eclipse.slm.aas.server.core.provider.RequestContext;
import org.eclipse.slm.aas.server.core.provider.ShellFilter;
import org.eclipse.slm.aas.server.core.provider.ShellProvider;

import java.util.List;
import java.util.function.Predicate;

/**
 * Builds one page of {@code GET /shells} from all shell providers, see {@link MergedLister}. Filters a provider does
 * not declare in {@link ShellProvider#supportedFilters()} are applied here.
 *
 * <p><b>Internal:</b> used by the server core; not part of the public API and may change without notice.
 */
public final class ShellLister {

    private final MergedLister<ShellProvider, AssetAdministrationShell> lister;

    public ShellLister(List<ShellProvider> providers, ListErrorPolicy errorPolicy) {
        this.lister = new MergedLister<>("shell", providers, errorPolicy, AssetAdministrationShell::getId,
                AssetAdministrationShell::getIdShort);
    }

    /**
     * @throws BadRequestException if the cursor is invalid or does not belong to this list of providers, or a
     *                             provider rejects its inner cursor
     */
    public Page<AssetAdministrationShell> list(ShellFilter filter, PageRequest request, RequestContext ctx) {
        return lister.list(request, (provider, page) -> provider.listShells(filter, page, ctx),
                provider -> sdkFilter(provider, filter));
    }

    private static Predicate<AssetAdministrationShell> sdkFilter(ShellProvider provider, ShellFilter filter) {
        if (filter.isEmpty()) {
            return s -> true;
        }
        var supported = provider.supportedFilters();
        var remaining = filter.withAssetIds(supported.contains(FilterParameter.ASSET_IDS) ? List.of() : filter.assetIds())
                .withIdShort(supported.contains(FilterParameter.ID_SHORT) ? null : filter.idShort());
        return remaining::matches;
    }
}
```

`aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/routing/ShellResolver.java` (new, complete content):

```java
package org.eclipse.slm.aas.server.core.internal.routing;

import org.eclipse.digitaltwin.aas4j.v3.model.AssetAdministrationShell;
import org.eclipse.slm.aas.server.core.provider.RequestContext;
import org.eclipse.slm.aas.server.core.provider.ShellProvider;

import java.util.List;
import java.util.Optional;

/**
 * Routes one shell id to its provider: the first provider, in registration order, whose
 * {@link ShellProvider#handles(String)} returns {@code true}.
 *
 * <p><b>Internal:</b> used by the server core; not part of the public API and may change without notice.
 */
public final class ShellResolver {

    private final List<ShellProvider> providers;

    public ShellResolver(List<ShellProvider> providers) {
        this.providers = List.copyOf(providers);
    }

    /** The shell as its provider returns it, or empty if no provider handles the id or it does not have it. */
    public Optional<AssetAdministrationShell> shell(String shellId, RequestContext ctx) {
        return providers.stream().filter(p -> p.handles(shellId)).findFirst().flatMap(p -> p.getShell(shellId, ctx));
    }
}
```

`aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/routing/SubmodelLister.java` (patch):

```diff
diff --git a/aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/routing/SubmodelLister.java b/aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/routing/SubmodelLister.java
index fdcac15..3f273c2 100644
--- a/aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/routing/SubmodelLister.java
+++ b/aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/routing/SubmodelLister.java
@@ -9,51 +9,22 @@ import org.eclipse.slm.aas.server.core.provider.FilterParameter;
 import org.eclipse.slm.aas.server.core.provider.RequestContext;
 import org.eclipse.slm.aas.server.core.provider.SubmodelFilter;
 import org.eclipse.slm.aas.server.core.provider.SubmodelProvider;
-import org.slf4j.Logger;
-import org.slf4j.LoggerFactory;
 
-import java.util.ArrayList;
-import java.util.Comparator;
 import java.util.List;
-import java.util.Objects;
-import java.util.Optional;
+import java.util.function.Predicate;
 
 /**
- * Builds one page of {@code GET /submodels} from all submodel providers, in registration order, with an opaque
- * {@link CompositeCursor}.
- *
- * <ul>
- *   <li>A provider that returns a cursor pages natively: its page is taken as is (filtered, never sliced) and its
- *   cursor is passed back to it for the next page. It must not return more than the requested limit.</li>
- *   <li>A provider that returns no cursor is complete: its submodels are sorted by id and the SDK pages them, the
- *   cursor remembering the last id. On the next request the provider is asked again and the SDK continues after
- *   that id.</li>
- *   <li>A page may end at a provider boundary and be shorter than the limit; a full page whose last provider is
- *   exhausted still carries a cursor to the next provider (which may lead to an empty last page).</li>
- *   <li>Submodels without id are left out (with a warning): they cannot be addressed and would break the id
- *   order.</li>
- *   <li>Every cursor carries the fingerprint of its provider, see {@link CompositeCursor}; a cursor that does not
- *   fit the provider list, or that a provider rejects (a {@code BadRequestException} or an
- *   {@code IllegalArgumentException} while parsing its inner cursor), is a 400, also under
- *   {@link ListErrorPolicy#SKIP_AND_LOG}.</li>
- *   <li>Filters a provider does not declare in {@link SubmodelProvider#supportedFilters()} are applied here.</li>
- *   <li>A failing provider fails the list ({@link ListErrorPolicy#FAIL}) or is left out with a warning
- *   ({@link ListErrorPolicy#SKIP_AND_LOG}).</li>
- * </ul>
+ * Builds one page of {@code GET /submodels} from all submodel providers, see {@link MergedLister}. Filters a
+ * provider does not declare in {@link SubmodelProvider#supportedFilters()} are applied here.
  *
  * <p><b>Internal:</b> used by the server core; not part of the public API and may change without notice.
  */
 public final class SubmodelLister {
 
-    private static final Logger LOG = LoggerFactory.getLogger(SubmodelLister.class);
-    private static final Comparator<Submodel> BY_ID = Comparator.comparing(Submodel::getId);
-
-    private final List<SubmodelProvider> providers;
-    private final ListErrorPolicy errorPolicy;
+    private final MergedLister<SubmodelProvider, Submodel> lister;
 
     public SubmodelLister(List<SubmodelProvider> providers, ListErrorPolicy errorPolicy) {
-        this.providers = List.copyOf(providers);
-        this.errorPolicy = Objects.requireNonNull(errorPolicy, "errorPolicy");
+        this.lister = new MergedLister<>("submodel", providers, errorPolicy, Submodel::getId, Submodel::getIdShort);
     }
 
     /**
@@ -64,112 +35,18 @@ public final class SubmodelLister {
      *                             provider rejects its inner cursor
      */
     public Page<Submodel> list(SubmodelFilter filter, PageRequest request, RequestContext ctx) {
-        var limit = request.limit();
-        var position = request.cursor() == null ? start(0) : checked(CompositeCursor.decode(request.cursor()),
-                request.cursor());
-        var collected = new ArrayList<Submodel>();
-        var index = position.providerIndex();
-        var state = position;
-        while (index < providers.size()) {
-            if (limit != null && collected.size() >= limit) {
-                return new Page<>(collected, Optional.of(state.encode()));
-            }
-            var remaining = limit == null ? null : limit - collected.size();
-            var provider = providers.get(index);
-            var nativeCursor = state.kind() == CompositeCursor.Kind.NATIVE ? state.inner() : null;
-            var providerRequest = new PageRequest(remaining, nativeCursor);
-            Page<Submodel> page;
-            try {
-                page = Objects.requireNonNull(provider.listSubmodels(filter, providerRequest, ctx),
-                        "listSubmodels returned null");
-            } catch (RuntimeException e) {
-                if (nativeCursor != null && e instanceof BadRequestException) {
-                    throw e;
-                }
-                if (nativeCursor != null && e instanceof IllegalArgumentException) {
-                    throw new BadRequestException("Invalid cursor '" + request.cursor() + "'", e);
-                }
-                if (errorPolicy == ListErrorPolicy.FAIL) {
-                    throw e;
-                }
-                LOG.warn("Submodel provider {} failed while listing submodels; leaving it out (SKIP_AND_LOG)",
-                        provider.getClass().getName(), e);
-                index++;
-                state = start(index);
-                continue;
-            }
-            var items = page.items().stream().filter(s -> hasId(s, provider)).filter(sdkFilter(provider, filter))
-                    .toList();
-            if (page.nextCursor().isPresent()) {
-                if (remaining != null && page.items().size() > remaining) {
-                    throw new IllegalStateException("Submodel provider " + provider.getClass().getName()
-                            + " returned " + page.items().size() + " submodels and a cursor for limit " + remaining);
-                }
-                collected.addAll(items);
-                return new Page<>(collected, Optional.of(new CompositeCursor(index,
-                        CompositeCursor.fingerprint(provider), CompositeCursor.Kind.NATIVE, page.nextCursor().get())
-                        .encode()));
-            }
-            if (state.kind() == CompositeCursor.Kind.NATIVE) {
-                collected.addAll(items);
-            } else {
-                var after = state.kind() == CompositeCursor.Kind.SDK ? state.inner() : null;
-                var sorted = items.stream().sorted(BY_ID)
-                        .filter(s -> after == null || s.getId().compareTo(after) > 0)
-                        .toList();
-                if (remaining != null && sorted.size() > remaining) {
-                    var taken = sorted.subList(0, remaining);
-                    collected.addAll(taken);
-                    return new Page<>(collected, Optional.of(new CompositeCursor(index,
-                            CompositeCursor.fingerprint(provider), CompositeCursor.Kind.SDK,
-                            taken.getLast().getId()).encode()));
-                }
-                collected.addAll(sorted);
-            }
-            index++;
-            state = start(index);
-        }
-        return new Page<>(collected, Optional.empty());
-    }
-
-    /** The start of provider {@code index}, or of the end behind the last provider. */
-    private CompositeCursor start(int index) {
-        return CompositeCursor.start(index, index < providers.size() ? CompositeCursor.fingerprint(providers.get(index))
-                : CompositeCursor.END_FINGERPRINT);
-    }
-
-    private CompositeCursor checked(CompositeCursor cursor, String raw) {
-        var expected = start(cursor.providerIndex() > providers.size() ? providers.size() : cursor.providerIndex())
-                .fingerprint();
-        if (cursor.providerIndex() > providers.size() || !cursor.fingerprint().equals(expected)
-                || (cursor.providerIndex() == providers.size() && cursor.kind() != CompositeCursor.Kind.START)) {
-            throw new BadRequestException("Invalid cursor '" + raw + "'");
-        }
-        return cursor;
-    }
-
-    private static boolean hasId(Submodel submodel, SubmodelProvider provider) {
-        if (submodel == null) {
-            return false;
-        }
-        if (submodel.getId() == null) {
-            LOG.warn("Submodel provider {} returned a submodel without id (idShort '{}'); leaving it out",
-                    provider.getClass().getName(), submodel.getIdShort());
-            return false;
-        }
-        return true;
+        return lister.list(request, (provider, page) -> provider.listSubmodels(filter, page, ctx),
+                provider -> sdkFilter(provider, filter));
     }
 
-    private static java.util.function.Predicate<Submodel> sdkFilter(SubmodelProvider provider, SubmodelFilter filter) {
+    private static Predicate<Submodel> sdkFilter(SubmodelProvider provider, SubmodelFilter filter) {
         if (filter.isEmpty()) {
             return s -> true;
         }
         var supported = provider.supportedFilters();
-        var semanticId = !supported.contains(FilterParameter.SEMANTIC_ID);
-        var idShort = !supported.contains(FilterParameter.ID_SHORT);
         // the filters the provider applies itself are dropped, the SDK applies the others
-        var remaining = filter.withSemanticId(semanticId ? filter.semanticId() : null)
-                .withIdShort(idShort ? filter.idShort() : null);
+        var remaining = filter.withSemanticId(supported.contains(FilterParameter.SEMANTIC_ID) ? null : filter.semanticId())
+                .withIdShort(supported.contains(FilterParameter.ID_SHORT) ? null : filter.idShort());
         return remaining::matches;
     }
 }
```

`aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/routing/SubmodelReferences.java` (new, complete content):

```java
package org.eclipse.slm.aas.server.core.internal.routing;

import org.eclipse.digitaltwin.aas4j.v3.model.AssetAdministrationShell;
import org.eclipse.digitaltwin.aas4j.v3.model.Reference;
import org.eclipse.slm.aas.server.core.endpoint.ListErrorPolicy;
import org.eclipse.slm.aas.server.core.internal.model.References;
import org.eclipse.slm.aas.server.core.provider.RequestContext;
import org.eclipse.slm.aas.server.core.provider.SubmodelProvider;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * The submodel references of a shell: the references the shell provider returned in
 * {@code AssetAdministrationShell.submodels}, in their order, followed by a {@code ModelReference} with one
 * {@code Submodel} key for every id that a submodel provider contributes through
 * {@link SubmodelProvider#submodelIdsOf(String, RequestContext)}, in provider registration order. An id that is
 * already referenced (first key {@code Submodel} with that value) is not added again. Used for
 * {@code GET /shells/{id}}, {@code /submodel-refs} and the superpath check.
 *
 * <p>A provider whose {@code submodelIdsOf} throws fails the request ({@link ListErrorPolicy#FAIL}) or is left out
 * with a warning ({@link ListErrorPolicy#SKIP_AND_LOG}), as in lists. Blank and {@code null} ids are ignored.
 *
 * <p><b>Internal:</b> used by the server core; not part of the public API and may change without notice.
 */
public final class SubmodelReferences {

    private static final Logger LOG = LoggerFactory.getLogger(SubmodelReferences.class);

    private final List<SubmodelProvider> providers;
    private final ListErrorPolicy errorPolicy;

    public SubmodelReferences(List<SubmodelProvider> providers, ListErrorPolicy errorPolicy) {
        this.providers = List.copyOf(providers);
        this.errorPolicy = Objects.requireNonNull(errorPolicy, "errorPolicy");
    }

    /** All submodel references of the shell, merged and without duplicates. */
    public List<Reference> of(AssetAdministrationShell shell, RequestContext ctx) {
        var references = new ArrayList<Reference>();
        var ids = new LinkedHashSet<String>();
        if (shell.getSubmodels() != null) {
            for (var reference : shell.getSubmodels()) {
                if (reference == null) {
                    continue;
                }
                var id = References.submodelIdOf(reference);
                if (id.isEmpty() || ids.add(id.get())) {
                    references.add(reference);
                }
            }
        }
        for (var provider : providers) {
            for (var id : contributed(provider, shell.getId(), ctx)) {
                if (ids.add(id)) {
                    references.add(References.ofSubmodel(id));
                }
            }
        }
        return references;
    }

    /**
     * Whether the shell references the submodel, either itself or through a submodel provider. Stops at the first
     * match, so providers after it are not asked.
     */
    public boolean contains(AssetAdministrationShell shell, String submodelId, RequestContext ctx) {
        if (shell.getSubmodels() != null && shell.getSubmodels().stream()
                .anyMatch(r -> References.submodelIdOf(r).filter(submodelId::equals).isPresent())) {
            return true;
        }
        for (var provider : providers) {
            if (contributed(provider, shell.getId(), ctx).contains(submodelId)) {
                return true;
            }
        }
        return false;
    }

    private Set<String> contributed(SubmodelProvider provider, String shellId, RequestContext ctx) {
        List<String> ids;
        try {
            ids = provider.submodelIdsOf(shellId, ctx);
        } catch (RuntimeException e) {
            if (errorPolicy == ListErrorPolicy.FAIL) {
                throw e;
            }
            LOG.warn("Submodel provider {} failed in submodelIdsOf('{}'); leaving it out (SKIP_AND_LOG)",
                    provider.getClass().getName(), shellId, e);
            return Set.of();
        }
        var result = new LinkedHashSet<String>();
        if (ids != null) {
            ids.stream().filter(id -> id != null && !id.isBlank()).forEach(result::add);
        }
        return result;
    }
}
```

- [ ] **Step 4: Run the tests**

```bash
mvn -B verify -Dgpg.skip=true -pl aas.server/aas.server.core -am \
    -Dtest='org.eclipse.slm.aas.server.**' -Dsurefire.failIfNoSpecifiedTests=false \
    2>&1 | grep -E 'Tests run: [0-9]+, Failures: [0-9]+, Errors: [0-9]+, Skipped: [0-9]+$|BUILD'
```

Expected: the last `Tests run` line is `Tests run: 164, Failures: 0, Errors: 0, Skipped: 0`, then `BUILD SUCCESS`.

- [ ] **Step 5: Commit**

```bash
git add aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/model/References.java \
        aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/routing/CompositeCursor.java \
        aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/routing/ConceptDescriptionLister.java \
        aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/routing/ConceptDescriptionResolver.java \
        aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/routing/MergedLister.java \
        aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/routing/ShellLister.java \
        aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/routing/ShellResolver.java \
        aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/routing/SubmodelLister.java \
        aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/routing/SubmodelReferences.java \
        aas.server/aas.server.core/src/test/java/org/eclipse/slm/aas/server/core/internal/model/ReferencesAndPathsTest.java \
        aas.server/aas.server.core/src/test/java/org/eclipse/slm/aas/server/core/internal/routing/ShellAndConceptDescriptionListerTest.java \
        aas.server/aas.server.core/src/test/java/org/eclipse/slm/aas/server/core/internal/routing/SubmodelReferencesTest.java \
        aas.server/aas.server.core/src/test/java/org/eclipse/slm/aas/server/core/testing/TestProviders.java
git commit -m "feat(server): Merge shell and concept description lists and the submodel references of shells"
```

### Task 6: Served profiles

Decision 9.

**Files:**
- Modify: `aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/description/ServedProfiles.java`
- Modify: `aas.server/aas.server.core/src/test/java/org/eclipse/slm/aas/server/core/internal/description/ServedProfilesTest.java`

- [ ] **Step 1: Write the failing tests**

Apply the patches with `git apply` (or make the same edits by hand) and create the new files exactly as shown.

`aas.server/aas.server.core/src/test/java/org/eclipse/slm/aas/server/core/internal/description/ServedProfilesTest.java` (patch):

```diff
diff --git a/aas.server/aas.server.core/src/test/java/org/eclipse/slm/aas/server/core/internal/description/ServedProfilesTest.java b/aas.server/aas.server.core/src/test/java/org/eclipse/slm/aas/server/core/internal/description/ServedProfilesTest.java
index af0966e..fde8d2f 100644
--- a/aas.server/aas.server.core/src/test/java/org/eclipse/slm/aas/server/core/internal/description/ServedProfilesTest.java
+++ b/aas.server/aas.server.core/src/test/java/org/eclipse/slm/aas/server/core/internal/description/ServedProfilesTest.java
@@ -1,5 +1,7 @@
 package org.eclipse.slm.aas.server.core.internal.description;
 
+import org.eclipse.slm.aas.core.profile.AasRepositoryProfile;
+import org.eclipse.slm.aas.core.profile.AasServiceProfile;
 import org.eclipse.slm.aas.core.profile.SubmodelRepositoryProfile;
 import org.eclipse.slm.aas.core.version.ApiVersion;
 import org.eclipse.slm.aas.server.core.endpoint.AasEndpoint;
@@ -21,4 +23,21 @@ class ServedProfilesTest {
         assertThat(ServedProfiles.uris(endpoint)).containsExactly("https://admin-shell.io/aas/API/"
                 + version.major() + "/" + version.minor() + "/SubmodelRepositoryServiceSpecification/SSP-002");
     }
+
+    @ParameterizedTest
+    @EnumSource(ApiVersion.class)
+    void shellsAndTheAasServiceFormAnnounceTheirReadProfilesAndConceptDescriptionsNone(ApiVersion version) {
+        var endpoint = AasEndpoint.builder("/api").apiVersion(version).shells(new TestProviders.FixedShells())
+                .submodels(new TestProviders.Fixed()).conceptDescriptions(new TestProviders.FixedConceptDescriptions())
+                .aasService("urn:aas:1").build();
+        var conceptDescriptionsOnly = AasEndpoint.builder("/api").apiVersion(version)
+                .conceptDescriptions(new TestProviders.FixedConceptDescriptions()).build();
+
+        assertThat(ServedProfiles.of(endpoint)).containsExactly(AasRepositoryProfile.of(version, "SSP-002").orElseThrow(),
+                AasServiceProfile.of(version, "SSP-002").orElseThrow(),
+                SubmodelRepositoryProfile.of(version, "SSP-002").orElseThrow());
+        assertThat(ServedProfiles.uris(endpoint).getFirst()).isEqualTo("https://admin-shell.io/aas/API/"
+                + version.major() + "/" + version.minor() + "/AssetAdministrationShellRepositoryServiceSpecification/SSP-002");
+        assertThat(ServedProfiles.of(conceptDescriptionsOnly)).isEmpty();
+    }
 }
```

- [ ] **Step 2: Run them and see them fail**

```bash
mvn -B verify -Dgpg.skip=true -pl aas.server/aas.server.core -am \
    -Dtest='org.eclipse.slm.aas.server.**' -Dsurefire.failIfNoSpecifiedTests=false \
    2>&1 | grep -E 'Tests run: [0-9]+, Failures: [0-9]+, Errors: [0-9]+, Skipped: [0-9]+$|BUILD'
```

Expected: the new test fails (only the Submodel Repository profile is announced), `BUILD FAILURE`.

- [ ] **Step 3: Implement**

`aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/description/ServedProfiles.java` (patch):

```diff
diff --git a/aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/description/ServedProfiles.java b/aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/description/ServedProfiles.java
index 4446247..74c10f3 100644
--- a/aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/description/ServedProfiles.java
+++ b/aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/description/ServedProfiles.java
@@ -1,5 +1,7 @@
 package org.eclipse.slm.aas.server.core.internal.description;
 
+import org.eclipse.slm.aas.core.profile.AasRepositoryProfile;
+import org.eclipse.slm.aas.core.profile.AasServiceProfile;
 import org.eclipse.slm.aas.core.profile.ServiceProfile;
 import org.eclipse.slm.aas.core.profile.SubmodelRepositoryProfile;
 import org.eclipse.slm.aas.server.core.endpoint.AasEndpoint;
@@ -8,17 +10,26 @@ import java.util.ArrayList;
 import java.util.List;
 
 /**
- * The profiles an endpoint announces in {@code GET /description}: exactly those whose operations it serves.
+ * The profiles an endpoint announces in {@code GET /description}: the read profiles of the APIs it serves, of its
+ * API version.
  *
- * <p>Phase 2: an endpoint with submodel providers serves every operation of the Submodel Repository read profile
- * ({@code SubmodelRepositoryServiceSpecification/SSP-002}) of its API version, so it announces that one profile. The
- * Read Template profile (SSP-004) is a subset but describes a repository of submodel templates, so it is not
- * announced; Full (SSP-001) needs the write capabilities of phase 4.
+ * <ul>
+ *   <li>Shell providers: AAS Repository Read ({@code AssetAdministrationShellRepositoryServiceSpecification/SSP-002}),
+ *   which includes the superpaths {@code /shells/{aasId}/submodels/{smId}/…}.</li>
+ *   <li>The AAS Service form: AAS Service Read ({@code AssetAdministrationShellServiceSpecification/SSP-002}).</li>
+ *   <li>Submodel providers: Submodel Repository Read ({@code SubmodelRepositoryServiceSpecification/SSP-002}). The
+ *   Read Template profile (SSP-004) is a subset but describes a repository of submodel templates, so it is not
+ *   announced.</li>
+ *   <li>Concept description providers: nothing. The Concept Description Repository has no read profile, only Full
+ *   (SSP-001, with POST, PUT and DELETE), Query and Signature; Full needs the write capability of phase 4. A client
+ *   that detects profiles therefore falls back to its detection fallback for this service.</li>
+ * </ul>
  *
- * <p>V3.2 deviation: the V3.2 Read profile (per the IDTA YAML on GitHub) also lists
- * {@code GET /submodels/$recent-changes} and the parameters {@code createdFrom}, {@code updatedFrom} and
- * {@code date}. A virtual repository has no change history, so these answer 501; the profile is announced anyway,
- * because everything else of it is served and clients detect it by its URI.
+ * <p>Announced although not every operation is served: in V3.2 the read profiles of both repositories contain
+ * {@code GET /shells/$recent-changes} and {@code GET /submodels/$recent-changes} and the parameters
+ * {@code createdFrom}/{@code updatedFrom} (IDTA YAML on GitHub); a virtual repository has no change history, so they
+ * answer 501. The thumbnail of a shell and the attachment of a {@code File} element answer 501 until the providers
+ * of phase 4. Everything else of the profiles is served, and clients detect the profiles by their URIs.
  *
  * <p><b>Internal:</b> used by the server core; not part of the public API and may change without notice.
  */
@@ -27,14 +38,18 @@ public final class ServedProfiles {
     private ServedProfiles() {
     }
 
-    /**
-     * The profiles the endpoint serves completely: with submodel providers, the Submodel Repository read profile
-     * (SSP-002) of its API version.
-     */
+    /** The profiles the endpoint serves, in the order AAS Repository, AAS Service, Submodel Repository. */
     public static List<ServiceProfile> of(AasEndpoint endpoint) {
+        var version = endpoint.apiVersion();
         var profiles = new ArrayList<ServiceProfile>();
+        if (!endpoint.shellProviders().isEmpty()) {
+            profiles.add(AasRepositoryProfile.of(version, "SSP-002").orElseThrow());
+        }
+        if (endpoint.hasAasService()) {
+            profiles.add(AasServiceProfile.of(version, "SSP-002").orElseThrow());
+        }
         if (!endpoint.submodelProviders().isEmpty()) {
-            profiles.add(SubmodelRepositoryProfile.of(endpoint.apiVersion(), "SSP-002").orElseThrow());
+            profiles.add(SubmodelRepositoryProfile.of(version, "SSP-002").orElseThrow());
         }
         return List.copyOf(profiles);
     }
```

- [ ] **Step 4: Run the tests**

```bash
mvn -B verify -Dgpg.skip=true -pl aas.server/aas.server.core -am \
    -Dtest='org.eclipse.slm.aas.server.**' -Dsurefire.failIfNoSpecifiedTests=false \
    2>&1 | grep -E 'Tests run: [0-9]+, Failures: [0-9]+, Errors: [0-9]+, Skipped: [0-9]+$|BUILD'
```

Expected: the last `Tests run` line is `Tests run: 167, Failures: 0, Errors: 0, Skipped: 0`, then `BUILD SUCCESS`.

- [ ] **Step 5: Commit**

```bash
git add aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/description/ServedProfiles.java \
        aas.server/aas.server.core/src/test/java/org/eclipse/slm/aas/server/core/internal/description/ServedProfilesTest.java
git commit -m "feat(server): Announce the AAS Repository and AAS Service read profiles"
```

### Task 7: Shell, AAS Service and concept description reads; superpaths; serialization

Replaces the temporary guard of Task 4 with the reads: `ShellReads` (lists, shell, `$reference`, asset information, thumbnail, `submodel-refs`, superpath check, AAS Service shell id), `ConceptDescriptionReads`, `QueryFilters` (Decision 8, and the V3.2 change-tracking check now shared with `/submodels`), `ServiceReads` with shells and concept descriptions (Decision 10). `SubmodelReads` applies the V3.2 `date` check only at the top level. `AasServerJson` can read AAS JSON (for the filter parameters). `ShellAndConceptDescriptionHandlerTest` drives the handler end to end without Spring.

**Files:**
- Modify: `aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/handler/AasEndpointHandler.java`
- Create: `aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/handler/ConceptDescriptionReads.java`
- Create: `aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/handler/QueryFilters.java`
- Modify: `aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/handler/ServiceReads.java`
- Create: `aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/handler/ShellReads.java`
- Modify: `aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/handler/SubmodelReads.java`
- Modify: `aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/json/AasServerJson.java`
- Create: `aas.server/aas.server.core/src/test/java/org/eclipse/slm/aas/server/core/handler/ShellAndConceptDescriptionHandlerTest.java`

- [ ] **Step 1: Write the failing tests**

Apply the patches with `git apply` (or make the same edits by hand) and create the new files exactly as shown.

`aas.server/aas.server.core/src/test/java/org/eclipse/slm/aas/server/core/handler/ShellAndConceptDescriptionHandlerTest.java` (new, complete content):

```java
package org.eclipse.slm.aas.server.core.handler;

import com.fasterxml.jackson.databind.JsonNode;
import org.eclipse.digitaltwin.aas4j.v3.model.AssetAdministrationShell;
import org.eclipse.digitaltwin.aas4j.v3.model.Environment;
import org.eclipse.digitaltwin.aas4j.v3.model.SpecificAssetId;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultSpecificAssetId;
import org.eclipse.slm.aas.core.id.IdEncoder;
import org.eclipse.slm.aas.core.json.AasJson;
import org.eclipse.slm.aas.core.version.ApiVersion;
import org.eclipse.slm.aas.server.core.endpoint.AasEndpoint;
import org.eclipse.slm.aas.server.core.http.AasRequest;
import org.eclipse.slm.aas.server.core.http.AasResponse;
import org.eclipse.slm.aas.server.core.internal.error.ErrorResponses;
import org.eclipse.slm.aas.server.core.testing.TestProviders;
import org.eclipse.slm.aas.server.core.testing.TestShells;
import org.eclipse.slm.aas.server.core.testing.TestSubmodels;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class ShellAndConceptDescriptionHandlerTest {

    private static final String ROBOT_ID = "urn:test:aas:robot";
    private static final String ROBOT = IdEncoder.encode(ROBOT_ID);
    private static final String NAMEPLATE = IdEncoder.encode("urn:test:sm:nameplate");
    private static final String OTHER = IdEncoder.encode("urn:test:sm:other");
    private static final String TEMPERATURE_CD = IdEncoder.encode("urn:test:cd:temperature");

    private final TestProviders.FixedShells shells = new TestProviders.FixedShells(
            TestShells.shell(ROBOT_ID, "Robot", "urn:test:sm:nameplate"),
            TestShells.shellWithThumbnail("urn:test:aas:camera", "Camera"));
    // contributes the second submodel to the robot through submodelIdsOf
    private final TestProviders.Contributing submodels = new TestProviders.Contributing(
            Map.of(ROBOT_ID, List.of("urn:test:sm:other", "urn:test:sm:nameplate")),
            TestSubmodels.nameplate(), TestSubmodels.plain("urn:test:sm:other", "Other", "urn:test:sem:other"),
            TestSubmodels.plain("urn:test:sm:foreign", "Foreign", "urn:test:sem:foreign"));
    private final TestProviders.FixedConceptDescriptions conceptDescriptions =
            new TestProviders.FixedConceptDescriptions(
                    TestShells.conceptDescription("urn:test:cd:temperature", "Temperature", "0173-1#02-AAA#001"),
                    TestShells.conceptDescription("urn:test:cd:plain", "Plain", null));
    private final AasEndpointHandler handler = handler(ApiVersion.V3_2);

    private AasEndpointHandler handler(ApiVersion version) {
        var endpoint = AasEndpoint.builder("/api/{tenant}").apiVersion(version).shells(shells).submodels(submodels)
                .conceptDescriptions(conceptDescriptions).aasService(ROBOT_ID).build();
        return new AasEndpointHandler(endpoint, new ErrorResponses(Clock.systemUTC(), () -> "corr-42"));
    }

    private AasResponse get(String pathAndQuery) {
        return handler.handle(AasRequest.of("GET", "/api/t1" + pathAndQuery));
    }

    private static JsonNode json(AasResponse response) {
        try {
            return AasJson.mapper().readTree(response.bodyBytes());
        } catch (java.io.IOException e) {
            throw new AssertionError(e);
        }
    }

    private static List<String> ids(JsonNode page) {
        var ids = new java.util.ArrayList<String>();
        page.get("result").forEach(item -> ids.add(item.get("id").asText()));
        return ids;
    }

    private static List<String> referencedIds(JsonNode references) {
        var ids = new java.util.ArrayList<String>();
        references.forEach(reference -> ids.add(reference.get("keys").get(0).get("value").asText()));
        return ids;
    }

    private static String base64(Object model) {
        try {
            return IdEncoder.encode(AasJson.mapper().writeValueAsString(model));
        } catch (java.io.IOException e) {
            throw new AssertionError(e);
        }
    }

    @Test
    void claimsTheShellAasAndConceptDescriptionRootsWhenServed() {
        assertThat(handler.matches("/api/t1/shells")).isTrue();
        assertThat(handler.matches("/api/t1/shells/" + ROBOT + "/submodels/" + NAMEPLATE + "/$value")).isTrue();
        assertThat(handler.matches("/api/t1/aas")).isTrue();
        assertThat(handler.matches("/api/t1/aas/submodel-refs")).isTrue();
        assertThat(handler.matches("/api/t1/concept-descriptions")).isTrue();
        assertThat(handler.matches("/api/t1/concept-descriptions/" + TEMPERATURE_CD)).isTrue();
    }

    @Test
    void servesAShellWithItsMergedSubmodelReferencesAndItsReference() throws Exception {
        var shell = AasJson.mapper().readValue(get("/shells/" + ROBOT).bodyBytes(), AssetAdministrationShell.class);
        assertThat(shell.getIdShort()).isEqualTo("Robot");
        assertThat(shell.getSubmodels()).hasSize(2);
        assertThat(shell.getSubmodels().get(1).getKeys().getFirst().getValue()).isEqualTo("urn:test:sm:other");

        var reference = json(get("/shells/" + ROBOT + "/$reference"));
        assertThat(reference.get("type").asText()).isEqualTo("ModelReference");
        assertThat(reference.get("keys").get(0).get("type").asText()).isEqualTo("AssetAdministrationShell");
        assertThat(reference.get("keys").get(0).get("value").asText()).isEqualTo(ROBOT_ID);

        var missing = get("/shells/" + IdEncoder.encode("urn:missing"));
        assertThat(missing.status()).isEqualTo(404);
        assertThat(json(missing).get("messages").get(0).get("text").asText())
                .isEqualTo("Asset Administration Shell 'urn:missing' not found");
    }

    @Test
    void listsShellsWithFiltersPagingAndReferences() {
        assertThat(ids(json(get("/shells")))).containsExactly("urn:test:aas:camera", ROBOT_ID);
        assertThat(ids(json(get("/shells?idShort=Robot")))).containsExactly(ROBOT_ID);
        SpecificAssetId serial = new DefaultSpecificAssetId.Builder().name("serial").value("Camera-sn").build();
        SpecificAssetId global = new DefaultSpecificAssetId.Builder().name("globalAssetId").value("urn:asset:Robot")
                .build();
        assertThat(ids(json(get("/shells?assetIds=" + base64(serial))))).containsExactly("urn:test:aas:camera");
        assertThat(ids(json(get("/shells?assetIds=" + base64(global))))).containsExactly(ROBOT_ID);
        assertThat(ids(json(get("/shells?assetIds=" + base64(List.of(serial, global)))))).isEmpty();
        assertThat(get("/shells?assetIds=" + IdEncoder.encode("{\"name\":\"serial\"}")).status()).isEqualTo(400);
        assertThat(get("/shells?assetIds=not*base64").status()).isEqualTo(400);

        var first = json(get("/shells?limit=1"));
        assertThat(ids(first)).containsExactly("urn:test:aas:camera");
        var cursor = first.get("paging_metadata").get("cursor").asText();
        assertThat(ids(json(get("/shells?limit=1&cursor=" + cursor)))).containsExactly(ROBOT_ID);
        // every listed shell carries its merged submodel references
        assertThat(json(get("/shells?idShort=Robot")).get("result").get(0).get("submodels")).hasSize(2);

        var references = json(get("/shells/$reference"));
        assertThat(referencedIds(references.get("result"))).containsExactly("urn:test:aas:camera", ROBOT_ID);
    }

    @Test
    void servesAssetInformationThumbnailAndPagedSubmodelReferences() {
        var info = json(get("/shells/" + ROBOT + "/asset-information"));
        assertThat(info.get("globalAssetId").asText()).isEqualTo("urn:asset:Robot");
        assertThat(get("/shells/" + ROBOT + "/asset-information/thumbnail").status()).isEqualTo(404);
        assertThat(get("/shells/" + IdEncoder.encode("urn:test:aas:camera") + "/asset-information/thumbnail")
                .status()).isEqualTo(501);

        var all = json(get("/shells/" + ROBOT + "/submodel-refs"));
        assertThat(referencedIds(all.get("result"))).containsExactly("urn:test:sm:nameplate", "urn:test:sm:other");
        var first = json(get("/shells/" + ROBOT + "/submodel-refs?limit=1"));
        assertThat(referencedIds(first.get("result"))).containsExactly("urn:test:sm:nameplate");
        var cursor = first.get("paging_metadata").get("cursor").asText();
        var second = json(get("/shells/" + ROBOT + "/submodel-refs?limit=1&cursor=" + cursor));
        assertThat(referencedIds(second.get("result"))).containsExactly("urn:test:sm:other");
        assertThat(second.has("paging_metadata") && second.get("paging_metadata").has("cursor")).isFalse();
        assertThat(get("/shells/" + ROBOT + "/submodel-refs?cursor=" + IdEncoder.encode("r:9")).status())
                .isEqualTo(400);
        assertThat(get("/shells/" + ROBOT + "/submodel-refs?cursor=" + IdEncoder.encode("e:1")).status())
                .isEqualTo(400);
    }

    @Test
    void superpathsServeReferencedSubmodelsOnly() {
        var nested = get("/shells/" + ROBOT + "/submodels/" + NAMEPLATE);
        assertThat(nested.status()).isEqualTo(200);
        assertThat(json(nested).get("idShort").asText()).isEqualTo("Nameplate");
        // contributed through submodelIdsOf
        assertThat(get("/shells/" + ROBOT + "/submodels/" + OTHER + "/$metadata").status()).isEqualTo(200);
        assertThat(get("/shells/" + ROBOT + "/submodels/" + NAMEPLATE + "/submodel-elements/Temperature/$value")
                .status()).isEqualTo(200);
        assertThat(get("/shells/" + ROBOT + "/submodels/" + IdEncoder.encode("urn:test:sm:foreign")).status())
                .isEqualTo(404);
        assertThat(get("/shells/" + IdEncoder.encode("urn:missing") + "/submodels/" + NAMEPLATE).status())
                .isEqualTo(404);
        // modifiers are checked before the shell, and date is no superpath parameter
        assertThat(get("/shells/" + IdEncoder.encode("urn:missing") + "/submodels/" + NAMEPLATE + "?level=bad")
                .status()).isEqualTo(400);
        assertThat(get("/shells/" + ROBOT + "/submodels/" + NAMEPLATE + "?date=2026-01-01T00:00:00Z").status())
                .isEqualTo(200);
        assertThat(get("/shells/" + ROBOT + "/submodels/" + NAMEPLATE + "/$reference").status()).isEqualTo(200);
    }

    @Test
    void theAasServiceFormServesTheConfiguredShell() {
        assertThat(json(get("/aas")).get("id").asText()).isEqualTo(ROBOT_ID);
        assertThat(json(get("/aas/$reference")).get("keys").get(0).get("value").asText()).isEqualTo(ROBOT_ID);
        assertThat(referencedIds(json(get("/aas/submodel-refs")).get("result")))
                .containsExactly("urn:test:sm:nameplate", "urn:test:sm:other");
        assertThat(get("/aas/submodels/" + OTHER).status()).isEqualTo(200);
        assertThat(get("/aas/submodels/" + IdEncoder.encode("urn:test:sm:foreign")).status()).isEqualTo(404);
        var put = handler.handle(AasRequest.of("PUT", "/api/t1/aas"));
        assertThat(put.status()).isEqualTo(501);
        var delete = handler.handle(AasRequest.of("DELETE", "/api/t1/aas"));
        assertThat(delete.status()).isEqualTo(405);
        assertThat(delete.header("Allow")).contains("GET, HEAD, PUT");
    }

    @Test
    void anAasServiceShellIdThatResolvesToNothingIsNotFound() {
        var endpoint = AasEndpoint.builder("/api/{tenant}").shells(shells)
                .aasService(ctx -> ctx.pathVariable("tenant").equals("t1") ? ROBOT_ID : null).build();
        var perTenant = new AasEndpointHandler(endpoint, new ErrorResponses(Clock.systemUTC(), () -> "c"));

        assertThat(perTenant.handle(AasRequest.of("GET", "/api/t1/aas")).status()).isEqualTo(200);
        assertThat(perTenant.handle(AasRequest.of("GET", "/api/t2/aas")).status()).isEqualTo(404);
    }

    @Test
    void shellRoutesRejectModifiersAndAnswer501Or405ForEverythingElse() {
        assertThat(get("/shells/" + ROBOT + "?level=core").status()).isEqualTo(400);
        assertThat(get("/shells?extent=withBlobValue").status()).isEqualTo(400);
        assertThat(get("/shells?createdFrom=2026-01-01T00:00:00Z").status()).isEqualTo(501);
        assertThat(handler(ApiVersion.V3_1).handle(AasRequest.of("GET", "/api/t1/shells?createdFrom=x")).status())
                .isEqualTo(200);
        assertThat(get("/shells/$recent-changes").status()).isEqualTo(501);
        assertThat(get("/shells/" + ROBOT + "/$signed").status()).isEqualTo(501);
        assertThat(handler(ApiVersion.V3_1).handle(AasRequest.of("GET", "/api/t1/shells/$recent-changes")).status())
                .isEqualTo(404);
        assertThat(handler.handle(AasRequest.of("POST", "/api/t1/shells")).status()).isEqualTo(501);
        assertThat(handler.handle(AasRequest.of("DELETE", "/api/t1/shells/" + ROBOT)).status()).isEqualTo(501);
        assertThat(handler.handle(AasRequest.of("DELETE", "/api/t1/shells/" + ROBOT + "/submodel-refs/" + NAMEPLATE))
                .status()).isEqualTo(501);
        var notAllowed = handler.handle(AasRequest.of("DELETE", "/api/t1/shells"));
        assertThat(notAllowed.status()).isEqualTo(405);
        assertThat(notAllowed.header("Allow")).contains("GET, HEAD, POST");
        assertThat(handler.handle(AasRequest.of("HEAD", "/api/t1/shells/" + ROBOT)).status()).isEqualTo(200);
    }

    @Test
    void servesAndFiltersConceptDescriptions() {
        assertThat(json(get("/concept-descriptions/" + TEMPERATURE_CD)).get("idShort").asText())
                .isEqualTo("Temperature");
        assertThat(get("/concept-descriptions/" + IdEncoder.encode("urn:missing")).status()).isEqualTo(404);
        assertThat(ids(json(get("/concept-descriptions")))).containsExactly("urn:test:cd:plain",
                "urn:test:cd:temperature");
        assertThat(ids(json(get("/concept-descriptions?idShort=Plain")))).containsExactly("urn:test:cd:plain");
        assertThat(ids(json(get("/concept-descriptions?isCaseOf="
                + base64(TestShells.globalReference("0173-1#02-AAA#001")))))).containsExactly("urn:test:cd:temperature");
        assertThat(ids(json(get("/concept-descriptions?dataSpecificationRef="
                + base64(TestShells.globalReference(TestShells.IEC61360)))))).containsExactly("urn:test:cd:temperature");
        assertThat(get("/concept-descriptions?isCaseOf=" + IdEncoder.encode("{}")).status()).isEqualTo(400);
        assertThat(get("/concept-descriptions?level=core").status()).isEqualTo(400);
        assertThat(get("/concept-descriptions?updatedFrom=2026-01-01T00:00:00Z").status()).isEqualTo(501);
        var first = json(get("/concept-descriptions?limit=1"));
        var cursor = first.get("paging_metadata").get("cursor").asText();
        assertThat(ids(json(get("/concept-descriptions?limit=1&cursor=" + cursor))))
                .containsExactly("urn:test:cd:temperature");
        assertThat(get("/concept-descriptions/$recent-changes").status()).isEqualTo(501);
        assertThat(handler.handle(AasRequest.of("PUT", "/api/t1/concept-descriptions/" + TEMPERATURE_CD)).status())
                .isEqualTo(501);
    }

    @Test
    void descriptionAnnouncesShellAndServiceProfiles() {
        assertThat(json(get("/description")).get("profiles")).extracting(JsonNode::asText).containsExactly(
                "https://admin-shell.io/aas/API/3/2/AssetAdministrationShellRepositoryServiceSpecification/SSP-002",
                "https://admin-shell.io/aas/API/3/2/AssetAdministrationShellServiceSpecification/SSP-002",
                "https://admin-shell.io/aas/API/3/2/SubmodelRepositoryServiceSpecification/SSP-002");
    }

    @Test
    void serializationIncludesShellsAndConceptDescriptions() throws Exception {
        var everything = AasJson.mapper().readValue(get("/serialization").bodyBytes(), Environment.class);
        assertThat(everything.getAssetAdministrationShells()).extracting(AssetAdministrationShell::getId)
                .containsExactly("urn:test:aas:camera", ROBOT_ID);
        assertThat(everything.getAssetAdministrationShells().get(1).getSubmodels()).hasSize(2);
        assertThat(everything.getSubmodels()).hasSize(3);
        assertThat(everything.getConceptDescriptions()).hasSize(2);

        var robotOnly = AasJson.mapper().readValue(get("/serialization?aasIds=" + ROBOT
                + "&includeConceptDescriptions=false").bodyBytes(), Environment.class);
        assertThat(robotOnly.getAssetAdministrationShells()).extracting(AssetAdministrationShell::getId)
                .containsExactly(ROBOT_ID);
        assertThat(robotOnly.getSubmodels()).isEmpty();
        assertThat(robotOnly.getConceptDescriptions()).isEmpty();

        var both = AasJson.mapper().readValue(get("/serialization?aasIds=" + ROBOT + "&submodelIds=" + OTHER)
                .bodyBytes(), Environment.class);
        assertThat(both.getSubmodels()).extracting(s -> s.getId()).containsExactly("urn:test:sm:other");
        assertThat(both.getConceptDescriptions()).hasSize(2);
        assertThat(get("/serialization?aasIds=" + IdEncoder.encode("urn:missing")).status()).isEqualTo(404);
    }
}
```

- [ ] **Step 2: Run them and see them fail**

```bash
mvn -B verify -Dgpg.skip=true -pl aas.server/aas.server.core -am \
    -Dtest='org.eclipse.slm.aas.server.**' -Dsurefire.failIfNoSpecifiedTests=false \
    2>&1 | grep -E 'Tests run: [0-9]+, Failures: [0-9]+, Errors: [0-9]+, Skipped: [0-9]+$|BUILD'
```

Expected: the new `ShellAndConceptDescriptionHandlerTest` compiles (it uses only the public handler and endpoint API) and fails: the new GET routes answer 501 from the temporary guard of Task 4; `BUILD FAILURE`.

- [ ] **Step 3: Implement**

`aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/handler/AasEndpointHandler.java` (patch):

```diff
diff --git a/aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/handler/AasEndpointHandler.java b/aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/handler/AasEndpointHandler.java
index ec6b896..564ebe2 100644
--- a/aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/handler/AasEndpointHandler.java
+++ b/aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/handler/AasEndpointHandler.java
@@ -8,14 +8,22 @@ import org.eclipse.slm.aas.server.core.error.NotImplementedException;
 import org.eclipse.slm.aas.server.core.http.AasRequest;
 import org.eclipse.slm.aas.server.core.http.AasResponse;
 import org.eclipse.slm.aas.server.core.internal.error.ErrorResponses;
+import org.eclipse.slm.aas.server.core.internal.handler.ConceptDescriptionReads;
 import org.eclipse.slm.aas.server.core.internal.handler.PathSegments;
 import org.eclipse.slm.aas.server.core.internal.handler.QueryParameters;
 import org.eclipse.slm.aas.server.core.internal.handler.ServiceReads;
+import org.eclipse.slm.aas.server.core.internal.handler.ShellReads;
 import org.eclipse.slm.aas.server.core.internal.handler.SubmodelReads;
 import org.eclipse.slm.aas.server.core.provider.RequestContext;
+import org.eclipse.slm.aas.server.core.internal.routing.ConceptDescriptionLister;
+import org.eclipse.slm.aas.server.core.internal.routing.ConceptDescriptionResolver;
+import org.eclipse.slm.aas.server.core.internal.routing.ModifierRules;
 import org.eclipse.slm.aas.server.core.internal.routing.Route;
 import org.eclipse.slm.aas.server.core.internal.routing.RouteParser;
+import org.eclipse.slm.aas.server.core.internal.routing.ShellLister;
+import org.eclipse.slm.aas.server.core.internal.routing.ShellResolver;
 import org.eclipse.slm.aas.server.core.internal.routing.SubmodelLister;
+import org.eclipse.slm.aas.server.core.internal.routing.SubmodelReferences;
 import org.eclipse.slm.aas.server.core.internal.routing.SubmodelResolver;
 
 import java.util.HashSet;
@@ -32,6 +40,8 @@ public final class AasEndpointHandler {
     private final AasEndpoint endpoint;
     private final RouteParser parser;
     private final SubmodelReads submodelReads;
+    private final ShellReads shellReads;
+    private final ConceptDescriptionReads conceptDescriptionReads;
     private final ServiceReads serviceReads;
     private final ErrorResponses errors;
 
@@ -45,10 +55,18 @@ public final class AasEndpointHandler {
         this.endpoint = Objects.requireNonNull(endpoint, "endpoint");
         this.errors = Objects.requireNonNull(errors, "errors");
         this.parser = new RouteParser(endpoint.apiVersion(), apis(endpoint));
+        var policy = endpoint.listErrorPolicy();
         var resolver = new SubmodelResolver(endpoint.submodelProviders());
-        var lister = new SubmodelLister(endpoint.submodelProviders(), endpoint.listErrorPolicy());
+        var lister = new SubmodelLister(endpoint.submodelProviders(), policy);
+        var shellLister = new ShellLister(endpoint.shellProviders(), policy);
+        var conceptDescriptionLister = new ConceptDescriptionLister(endpoint.conceptDescriptionProviders(), policy);
         this.submodelReads = new SubmodelReads(endpoint.apiVersion(), resolver, lister);
-        this.serviceReads = new ServiceReads(endpoint, resolver, lister);
+        this.shellReads = new ShellReads(endpoint, new ShellResolver(endpoint.shellProviders()), shellLister,
+                new SubmodelReferences(endpoint.submodelProviders(), policy));
+        this.conceptDescriptionReads = new ConceptDescriptionReads(endpoint.apiVersion(),
+                new ConceptDescriptionResolver(endpoint.conceptDescriptionProviders()), conceptDescriptionLister);
+        this.serviceReads = new ServiceReads(endpoint, shellReads, shellLister, resolver, lister,
+                conceptDescriptionLister);
     }
 
     /** The APIs of the endpoint: those it has providers (or the AAS Service form) for. */
@@ -125,10 +143,14 @@ public final class AasEndpointHandler {
             return switch (route.kind()) {
                 case DESCRIPTION -> serviceReads.description();
                 case SERIALIZATION -> serviceReads.serialization(query, request.header("Accept"), ctx);
+                case SHELLS, SHELL, ASSET_INFORMATION, THUMBNAIL, SUBMODEL_REFS -> shellReads.read(route, query, ctx);
+                case CONCEPT_DESCRIPTIONS, CONCEPT_DESCRIPTION -> conceptDescriptionReads.read(route, query, ctx);
                 default -> {
-                    if (!route.kind().isSubmodelResource() || route.scope() != Route.Scope.REPOSITORY) {
-                        throw new NotImplementedException(route.describe(request.method())
-                                + " is not implemented by this server yet");
+                    if (route.scope() != Route.Scope.REPOSITORY) {
+                        // superpath: invalid modifiers are 400 before the shell is asked, then 404 unless the shell
+                        // exists and references the submodel
+                        ModifierRules.parse(route, query, "GET");
+                        shellReads.requireReference(route, ctx);
                     }
                     yield submodelReads.read(route, query, ctx);
                 }
```

`aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/handler/ConceptDescriptionReads.java` (new, complete content):

```java
package org.eclipse.slm.aas.server.core.internal.handler;

import org.eclipse.digitaltwin.aas4j.v3.model.ConceptDescription;
import org.eclipse.slm.aas.core.version.ApiVersion;
import org.eclipse.slm.aas.server.core.error.NotFoundException;
import org.eclipse.slm.aas.server.core.http.AasResponse;
import org.eclipse.slm.aas.server.core.internal.json.AasServerJson;
import org.eclipse.slm.aas.server.core.internal.routing.ConceptDescriptionLister;
import org.eclipse.slm.aas.server.core.internal.routing.ConceptDescriptionResolver;
import org.eclipse.slm.aas.server.core.internal.routing.ModifierRules;
import org.eclipse.slm.aas.server.core.internal.routing.Route;
import org.eclipse.slm.aas.server.core.provider.RequestContext;

import java.util.List;
import java.util.Map;

/**
 * The GETs of the Concept Description Repository: {@code /concept-descriptions} ({@code idShort}, {@code isCaseOf},
 * {@code dataSpecificationRef}, paging; V3.2 {@code createdFrom}/{@code updatedFrom} answer 501) and
 * {@code /concept-descriptions/{cdId}}.
 *
 * <p><b>Internal:</b> used by the server core; not part of the public API and may change without notice.
 */
public final class ConceptDescriptionReads {

    private final ApiVersion apiVersion;
    private final ConceptDescriptionResolver resolver;
    private final ConceptDescriptionLister lister;
    private final AasServerJson json = AasServerJson.shared();

    public ConceptDescriptionReads(ApiVersion apiVersion, ConceptDescriptionResolver resolver,
                                   ConceptDescriptionLister lister) {
        this.apiVersion = apiVersion;
        this.resolver = resolver;
        this.lister = lister;
    }

    public AasResponse read(Route route, Map<String, List<String>> query, RequestContext ctx) {
        ModifierRules.parse(route, query, "GET");
        return switch (route.kind()) {
            case CONCEPT_DESCRIPTIONS -> {
                QueryFilters.rejectChangeTracking(apiVersion, query);
                var page = lister.list(QueryFilters.conceptDescriptionFilter(query), SubmodelReads.pageRequest(query),
                        ctx);
                yield AasResponse.json(200, json.writePage(page.items(), page.nextCursor(), ConceptDescription.class));
            }
            case CONCEPT_DESCRIPTION -> {
                var id = route.conceptDescriptionId();
                var conceptDescription = resolver.conceptDescription(id, ctx).orElseThrow(() ->
                        new NotFoundException("Concept description '" + id + "' not found"));
                yield AasResponse.json(200, json.write(conceptDescription, ConceptDescription.class));
            }
            default -> throw new IllegalStateException("Not a concept description read route: " + route);
        };
    }
}
```

`aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/handler/QueryFilters.java` (new, complete content):

```java
package org.eclipse.slm.aas.server.core.internal.handler;

import org.eclipse.digitaltwin.aas4j.v3.model.Reference;
import org.eclipse.digitaltwin.aas4j.v3.model.SpecificAssetId;
import org.eclipse.slm.aas.core.id.IdEncoder;
import org.eclipse.slm.aas.core.version.ApiVersion;
import org.eclipse.slm.aas.server.core.error.BadRequestException;
import org.eclipse.slm.aas.server.core.error.NotImplementedException;
import org.eclipse.slm.aas.server.core.internal.json.AasServerJson;
import org.eclipse.slm.aas.server.core.provider.ConceptDescriptionFilter;
import org.eclipse.slm.aas.server.core.provider.ShellFilter;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Decodes the filter parameters of {@code GET /shells} and {@code GET /concept-descriptions}: {@code assetIds} (each
 * the Base64URL of a {@code SpecificAssetId}, or of a JSON array of them), {@code isCaseOf} and
 * {@code dataSpecificationRef} (the Base64URL of a {@code Reference}), all in AAS JSON. A value that does not decode is
 * a 400.
 *
 * <p><b>Internal:</b> used by the server core; not part of the public API and may change without notice.
 */
final class QueryFilters {

    private static final AasServerJson JSON = AasServerJson.shared();

    private QueryFilters() {
    }

    static ShellFilter shellFilter(Map<String, List<String>> query) {
        var assetIds = new ArrayList<SpecificAssetId>();
        for (var value : query.getOrDefault("assetIds", List.of())) {
            assetIds.addAll(assetIds(value));
        }
        return ShellFilter.builder().assetIds(assetIds).idShort(SubmodelReads.single(query, "idShort")).build();
    }

    static ConceptDescriptionFilter conceptDescriptionFilter(Map<String, List<String>> query) {
        return ConceptDescriptionFilter.builder()
                .idShort(SubmodelReads.single(query, "idShort"))
                .isCaseOf(reference(query, "isCaseOf"))
                .dataSpecificationRef(reference(query, "dataSpecificationRef"))
                .build();
    }

    /**
     * V3.2 defines {@code createdFrom} and {@code updatedFrom} (change tracking) on the lists; a virtual repository
     * has no change history, so they answer 501 instead of an unfiltered list. Older versions ignore them.
     */
    static void rejectChangeTracking(ApiVersion version, Map<String, List<String>> query) {
        if (!version.isAtLeast(ApiVersion.V3_2)) {
            return;
        }
        for (var parameter : List.of("createdFrom", "updatedFrom")) {
            if (query.containsKey(parameter)) {
                throw new NotImplementedException("The '" + parameter + "' parameter (change tracking) is not"
                        + " implemented by this server");
            }
        }
    }

    private static List<SpecificAssetId> assetIds(String value) {
        var json = decode("assetIds", value);
        List<SpecificAssetId> decoded;
        try {
            decoded = json.stripLeading().startsWith("[") ? JSON.readList(json, SpecificAssetId.class)
                    : List.of(JSON.read(json, SpecificAssetId.class));
        } catch (IllegalArgumentException e) {
            throw new BadRequestException("Invalid assetIds value '" + value
                    + "': not the Base64URL of a SpecificAssetId in AAS JSON", e);
        }
        for (var assetId : decoded) {
            if (assetId == null || isBlank(assetId.getName()) || isBlank(assetId.getValue())) {
                throw new BadRequestException("Invalid assetIds value '" + value + "': name and value are required");
            }
        }
        return decoded;
    }

    private static Reference reference(Map<String, List<String>> query, String name) {
        var value = SubmodelReads.single(query, name);
        if (value == null) {
            return null;
        }
        Reference reference;
        try {
            reference = JSON.read(decode(name, value), Reference.class);
        } catch (IllegalArgumentException e) {
            throw new BadRequestException("Invalid " + name + " '" + value
                    + "': not the Base64URL of a Reference in AAS JSON", e);
        }
        if (reference == null || reference.getType() == null || reference.getKeys() == null
                || reference.getKeys().isEmpty()) {
            throw new BadRequestException("Invalid " + name + " '" + value + "': a reference needs a type and keys");
        }
        return reference;
    }

    private static String decode(String name, String value) {
        try {
            return IdEncoder.decodeStrict(value);
        } catch (IllegalArgumentException e) {
            throw new BadRequestException("Invalid " + name + " value '" + value
                    + "': not Base64URL-encoded UTF-8 text", e);
        }
    }

    private static boolean isBlank(String text) {
        return text == null || text.isBlank();
    }
}
```

`aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/handler/ServiceReads.java` (patch):

```diff
diff --git a/aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/handler/ServiceReads.java b/aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/handler/ServiceReads.java
index 7f0d7f8..42f5fd4 100644
--- a/aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/handler/ServiceReads.java
+++ b/aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/handler/ServiceReads.java
@@ -1,10 +1,13 @@
 package org.eclipse.slm.aas.server.core.internal.handler;
 
+import org.eclipse.digitaltwin.aas4j.v3.model.AssetAdministrationShell;
+import org.eclipse.digitaltwin.aas4j.v3.model.ConceptDescription;
 import org.eclipse.digitaltwin.aas4j.v3.model.Environment;
 import org.eclipse.digitaltwin.aas4j.v3.model.Submodel;
 import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultEnvironment;
 import org.eclipse.slm.aas.core.description.ServiceDescription;
 import org.eclipse.slm.aas.core.id.IdEncoder;
+import org.eclipse.slm.aas.core.paging.Page;
 import org.eclipse.slm.aas.core.paging.PageRequest;
 import org.eclipse.slm.aas.server.core.internal.description.ServedProfiles;
 import org.eclipse.slm.aas.server.core.endpoint.AasEndpoint;
@@ -13,7 +16,11 @@ import org.eclipse.slm.aas.server.core.error.NotFoundException;
 import org.eclipse.slm.aas.server.core.error.NotImplementedException;
 import org.eclipse.slm.aas.server.core.http.AasResponse;
 import org.eclipse.slm.aas.server.core.internal.json.AasServerJson;
+import org.eclipse.slm.aas.server.core.internal.routing.ConceptDescriptionLister;
+import org.eclipse.slm.aas.server.core.internal.routing.ShellLister;
+import org.eclipse.slm.aas.server.core.provider.ConceptDescriptionFilter;
 import org.eclipse.slm.aas.server.core.provider.RequestContext;
+import org.eclipse.slm.aas.server.core.provider.ShellFilter;
 import org.eclipse.slm.aas.server.core.provider.SubmodelFilter;
 import org.eclipse.slm.aas.server.core.internal.routing.SubmodelLister;
 import org.eclipse.slm.aas.server.core.internal.routing.SubmodelResolver;
@@ -23,19 +30,27 @@ import java.util.HashSet;
 import java.util.List;
 import java.util.Locale;
 import java.util.Map;
+import java.util.function.Function;
 
 /** {@code GET /description} and {@code GET /serialization}. */
 public final class ServiceReads {
 
     private final AasEndpoint endpoint;
+    private final ShellReads shells;
+    private final ShellLister shellLister;
     private final SubmodelResolver resolver;
     private final SubmodelLister lister;
+    private final ConceptDescriptionLister conceptDescriptionLister;
     private final AasServerJson json = AasServerJson.shared();
 
-    public ServiceReads(AasEndpoint endpoint, SubmodelResolver resolver, SubmodelLister lister) {
+    public ServiceReads(AasEndpoint endpoint, ShellReads shells, ShellLister shellLister, SubmodelResolver resolver,
+                        SubmodelLister lister, ConceptDescriptionLister conceptDescriptionLister) {
         this.endpoint = endpoint;
+        this.shells = shells;
+        this.shellLister = shellLister;
         this.resolver = resolver;
         this.lister = lister;
+        this.conceptDescriptionLister = conceptDescriptionLister;
     }
 
     public AasResponse description() {
@@ -44,9 +59,18 @@ public final class ServiceReads {
     }
 
     /**
-     * The JSON environment of the requested submodels. Phase 2 serves {@code application/json} only (XML and AASX
-     * answer 501) and has no shells and concept descriptions: any {@code aasIds} is not found, and
-     * {@code includeConceptDescriptions} adds nothing. Without ids, all listable submodels are included (all pages of all providers).
+     * The JSON environment of the requested shells and submodels ({@code application/json} only; XML and AASX answer
+     * 501).
+     *
+     * <ul>
+     *   <li>Without {@code aasIds} and {@code submodelIds}: every listable shell and submodel (all pages of all
+     *   providers).</li>
+     *   <li>Otherwise exactly the requested shells and submodels; an unknown id is a 404. A shell does not bring its
+     *   submodels along: they are included if their ids are requested too.</li>
+     *   <li>{@code includeConceptDescriptions} (default {@code true}): every listable concept description.</li>
+     * </ul>
+     *
+     * Shells carry their merged submodel references, as in {@code GET /shells/{id}}.
      */
     public AasResponse serialization(Map<String, List<String>> query, List<String> accept, RequestContext ctx) {
         if (!acceptsJson(accept)) {
@@ -58,41 +82,50 @@ public final class ServiceReads {
             throw new BadRequestException("includeConceptDescriptions must be true or false");
         }
         var aasIds = decodeAll(query.getOrDefault("aasIds", List.of()), "aasIds");
-        if (!aasIds.isEmpty()) {
-            throw new NotFoundException("Asset Administration Shell '" + aasIds.getFirst() + "' not found");
-        }
         var submodelIds = decodeAll(query.getOrDefault("submodelIds", List.of()), "submodelIds");
+        var everything = aasIds.isEmpty() && submodelIds.isEmpty();
+        var environmentShells = new ArrayList<AssetAdministrationShell>();
         var submodels = new ArrayList<Submodel>();
-        if (submodelIds.isEmpty()) {
-            submodels.addAll(allSubmodels(ctx));
+        if (everything) {
+            all(request -> shellLister.list(ShellFilter.none(), request, ctx), "shell").forEach(shell ->
+                    environmentShells.add(shells.view(shell, ctx)));
+            submodels.addAll(all(request -> lister.list(SubmodelFilter.none(), request, ctx), "submodel"));
         } else {
+            for (var id : aasIds) {
+                environmentShells.add(shells.view(shells.shell(id, ctx), ctx));
+            }
             for (var id : submodelIds) {
                 submodels.add(resolver.submodel(id, ctx)
                         .orElseThrow(() -> new NotFoundException("Submodel '" + id + "' not found")));
             }
         }
-        Environment environment = new DefaultEnvironment.Builder().submodels(submodels).build();
+        var conceptDescriptions = include.getFirst().equals("true")
+                ? all(request -> conceptDescriptionLister.list(ConceptDescriptionFilter.none(), request, ctx),
+                        "concept description")
+                : List.<ConceptDescription>of();
+        Environment environment = new DefaultEnvironment.Builder().assetAdministrationShells(environmentShells)
+                .submodels(submodels).conceptDescriptions(conceptDescriptions).build();
         return AasResponse.json(200, json.write(environment, Environment.class));
     }
 
     /**
-     * Every listable submodel of every provider. A provider may page even if no limit is given, so this follows the
-     * cursors until there is none; a cursor that comes back means a provider that never ends.
+     * Every listable item of every provider of one kind. A provider may page even if no limit is given, so this
+     * follows the cursors until there is none; a cursor that comes back means a provider that never ends.
      */
-    private List<Submodel> allSubmodels(RequestContext ctx) {
-        var all = new ArrayList<Submodel>();
+    private static <T> List<T> all(Function<PageRequest, Page<T>> list, String kind) {
+        var all = new ArrayList<T>();
         var seen = new HashSet<String>();
         var request = PageRequest.unpaged();
         while (true) {
-            var page = lister.list(SubmodelFilter.none(), request, ctx);
+            var page = list.apply(request);
             all.addAll(page.items());
             if (page.nextCursor().isEmpty()) {
                 return all;
             }
             var cursor = page.nextCursor().get();
             if (!seen.add(cursor)) {
-                throw new IllegalStateException("A submodel provider returned the cursor '" + cursor
-                        + "' twice while listing all submodels");
+                throw new IllegalStateException("A " + kind + " provider returned the cursor '" + cursor
+                        + "' twice while listing everything");
             }
             request = new PageRequest(null, cursor);
         }
```

`aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/handler/ShellReads.java` (new, complete content):

```java
package org.eclipse.slm.aas.server.core.internal.handler;

import org.eclipse.digitaltwin.aas4j.v3.model.AssetAdministrationShell;
import org.eclipse.digitaltwin.aas4j.v3.model.AssetInformation;
import org.eclipse.digitaltwin.aas4j.v3.model.Reference;
import org.eclipse.slm.aas.server.core.endpoint.AasEndpoint;
import org.eclipse.slm.aas.server.core.error.BadRequestException;
import org.eclipse.slm.aas.server.core.error.NotFoundException;
import org.eclipse.slm.aas.server.core.error.NotImplementedException;
import org.eclipse.slm.aas.server.core.http.AasResponse;
import org.eclipse.slm.aas.server.core.internal.json.AasServerJson;
import org.eclipse.slm.aas.server.core.internal.model.References;
import org.eclipse.slm.aas.server.core.internal.routing.ModifierRules;
import org.eclipse.slm.aas.server.core.internal.routing.OffsetCursor;
import org.eclipse.slm.aas.server.core.internal.routing.Representation;
import org.eclipse.slm.aas.server.core.internal.routing.Route;
import org.eclipse.slm.aas.server.core.internal.routing.RouteKind;
import org.eclipse.slm.aas.server.core.internal.routing.ShellLister;
import org.eclipse.slm.aas.server.core.internal.routing.ShellResolver;
import org.eclipse.slm.aas.server.core.internal.routing.SubmodelReferences;
import org.eclipse.slm.aas.server.core.provider.RequestContext;

import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * The GETs of the AAS Repository and AAS Service read profiles on shells: {@code /shells} (and {@code $reference}),
 * {@code /shells/{aasId}} or {@code /aas} (and {@code $reference}), {@code asset-information}, its {@code thumbnail}
 * and {@code submodel-refs}; and the check that guards the superpaths {@code /shells/{aasId}/submodels/{smId}/…} and
 * {@code /aas/submodels/{smId}/…}.
 *
 * <p>Every shell the server writes carries the merged submodel references ({@link SubmodelReferences}), in lists too.
 * The shell id of {@code /aas} comes from {@link AasEndpoint#aasServiceShellId(RequestContext)}.
 *
 * <p><b>Internal:</b> used by the server core; not part of the public API and may change without notice.
 */
public final class ShellReads {

    private final AasEndpoint endpoint;
    private final ShellResolver resolver;
    private final ShellLister lister;
    private final SubmodelReferences references;
    private final AasServerJson json = AasServerJson.shared();

    public ShellReads(AasEndpoint endpoint, ShellResolver resolver, ShellLister lister, SubmodelReferences references) {
        this.endpoint = endpoint;
        this.resolver = resolver;
        this.lister = lister;
        this.references = references;
    }

    public AasResponse read(Route route, Map<String, List<String>> query, RequestContext ctx) {
        ModifierRules.parse(route, query, "GET");
        if (route.kind() == RouteKind.SHELLS) {
            QueryFilters.rejectChangeTracking(endpoint.apiVersion(), query);
            return shells(route.representation(), query, ctx);
        }
        var shellId = shellId(route, ctx);
        var shell = resolver.shell(shellId, ctx).orElseThrow(() -> shellNotFound(shellId));
        return switch (route.kind()) {
            case SHELL -> route.representation() == Representation.REFERENCE
                    ? AasResponse.json(200, json.write(References.ofShell(shellId), Reference.class))
                    : AasResponse.json(200, json.write(view(shell, ctx), AssetAdministrationShell.class));
            case ASSET_INFORMATION -> AasResponse.json(200, json.write(assetInformation(shell), AssetInformation.class));
            case THUMBNAIL -> thumbnail(shell);
            case SUBMODEL_REFS -> submodelReferences(shell, query, ctx);
            default -> throw new IllegalStateException("Not a shell read route: " + route);
        };
    }

    /**
     * For a superpath route ({@code /shells/{aasId}/submodels/{smId}/…} or {@code /aas/submodels/{smId}/…}): 404
     * unless the shell exists and references the submodel, itself or through a submodel provider.
     */
    public void requireReference(Route route, RequestContext ctx) {
        var shellId = shellId(route, ctx);
        var shell = resolver.shell(shellId, ctx).orElseThrow(() -> shellNotFound(shellId));
        if (!references.contains(shell, route.submodelId(), ctx)) {
            throw new NotFoundException("Submodel '" + route.submodelId()
                    + "' is not referenced by Asset Administration Shell '" + shellId + "'");
        }
    }

    /** A copy of the shell with the merged submodel references; for {@code /serialization} too. */
    public AssetAdministrationShell view(AssetAdministrationShell shell, RequestContext ctx) {
        var copy = json.copy(shell, AssetAdministrationShell.class);
        copy.setSubmodels(references.of(shell, ctx));
        return copy;
    }

    /** The shell, or 404; for {@code /serialization}. */
    public AssetAdministrationShell shell(String shellId, RequestContext ctx) {
        return resolver.shell(shellId, ctx).orElseThrow(() -> shellNotFound(shellId));
    }

    private String shellId(Route route, RequestContext ctx) {
        if (route.scope() == Route.Scope.AAS) {
            return endpoint.aasServiceShellId(ctx).orElseThrow(() ->
                    new NotFoundException("This endpoint serves no Asset Administration Shell for this request"));
        }
        return route.shellId();
    }

    private AasResponse shells(Representation representation, Map<String, List<String>> query, RequestContext ctx) {
        var page = lister.list(QueryFilters.shellFilter(query), SubmodelReads.pageRequest(query), ctx);
        byte[] body = representation == Representation.REFERENCE
                ? json.writePage(page.items().stream().map(s -> References.ofShell(s.getId())).toList(),
                        page.nextCursor(), Reference.class)
                : json.writePage(page.items().stream().map(s -> view(s, ctx)).toList(), page.nextCursor(),
                        AssetAdministrationShell.class);
        return AasResponse.json(200, body);
    }

    private static AssetInformation assetInformation(AssetAdministrationShell shell) {
        if (shell.getAssetInformation() == null) {
            throw new NotFoundException("Asset Administration Shell '" + shell.getId() + "' has no asset information");
        }
        return shell.getAssetInformation();
    }

    /**
     * {@code GET …/asset-information/thumbnail}: 404 if the shell has no default thumbnail; otherwise 501, because
     * serving its content needs the thumbnail provider of phase 4 (the {@code path} may point anywhere).
     */
    private static AasResponse thumbnail(AssetAdministrationShell shell) {
        var info = shell.getAssetInformation();
        if (info == null || info.getDefaultThumbnail() == null) {
            throw new NotFoundException("Asset Administration Shell '" + shell.getId() + "' has no thumbnail");
        }
        throw new NotImplementedException("Downloading the thumbnail of Asset Administration Shell '" + shell.getId()
                + "' needs a thumbnail provider, which this server does not offer yet");
    }

    /** The merged references, paged in their order with an offset cursor ({@link OffsetCursor#encodeReferences}). */
    private AasResponse submodelReferences(AssetAdministrationShell shell, Map<String, List<String>> query,
                                           RequestContext ctx) {
        var all = references.of(shell, ctx);
        var request = SubmodelReads.pageRequest(query);
        var start = request.cursor() == null ? 0 : OffsetCursor.decodeReferences(request.cursor());
        if (start > all.size()) {
            throw new BadRequestException("Invalid cursor '" + request.cursor() + "'");
        }
        var end = request.limit() == null ? all.size() : (int) Math.min(all.size(), (long) start + request.limit());
        Optional<String> next = end < all.size() ? Optional.of(OffsetCursor.encodeReferences(end)) : Optional.empty();
        return AasResponse.json(200, json.writePage(all.subList(start, end), next, Reference.class));
    }

    private static NotFoundException shellNotFound(String id) {
        return new NotFoundException("Asset Administration Shell '" + id + "' not found");
    }
}
```

`aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/handler/SubmodelReads.java` (patch):

```diff
diff --git a/aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/handler/SubmodelReads.java b/aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/handler/SubmodelReads.java
index 13acc74..475d5fb 100644
--- a/aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/handler/SubmodelReads.java
+++ b/aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/handler/SubmodelReads.java
@@ -47,6 +47,9 @@ import java.util.Optional;
  * {@code date} (submodel history) on {@code GET /submodels/{id}} and {@code $value}, {@code createdFrom} and
  * {@code updatedFrom} on {@code GET /submodels} and its {@code $metadata}, {@code $value}, {@code $reference} and
  * {@code $path} variants. On V3.0 and V3.1 these are not defined and, like every other unknown parameter, ignored.
+ *
+ * <p>The same reads serve the superpaths {@code /shells/{aasId}/submodels/{smId}/…} and {@code /aas/submodels/{smId}/…}
+ * (the caller checks the shell first, see {@code ShellReads.requireReference}); there {@code date} is not defined.
  */
 public final class SubmodelReads {
 
@@ -65,19 +68,15 @@ public final class SubmodelReads {
 
     public AasResponse read(Route route, Map<String, List<String>> query, RequestContext ctx) {
         var modifiers = ModifierRules.parse(route, query, "GET");
-        if (apiVersion.isAtLeast(ApiVersion.V3_2) && route.kind() == RouteKind.SUBMODEL
+        var topLevel = route.scope() == Route.Scope.REPOSITORY;
+        if (apiVersion.isAtLeast(ApiVersion.V3_2) && topLevel && route.kind() == RouteKind.SUBMODEL
                 && (route.representation() == Representation.NORMAL || route.representation() == Representation.VALUE)
                 && query.containsKey("date")) {
             throw new NotImplementedException("The 'date' parameter (submodel history) is not implemented by this"
                     + " server");
         }
-        if (apiVersion.isAtLeast(ApiVersion.V3_2) && route.kind() == RouteKind.SUBMODELS) {
-            for (var parameter : List.of("createdFrom", "updatedFrom")) {
-                if (query.containsKey(parameter)) {
-                    throw new NotImplementedException("The '" + parameter + "' parameter (change tracking) is not"
-                            + " implemented by this server");
-                }
-            }
+        if (route.kind() == RouteKind.SUBMODELS) {
+            QueryFilters.rejectChangeTracking(apiVersion, query);
         }
         return switch (route.kind()) {
             case SUBMODELS -> submodels(route.representation(), modifiers, query, ctx);
@@ -266,7 +265,7 @@ public final class SubmodelReads {
         return new PageRequest(parsed, single(query, "cursor"));
     }
 
-    private static String single(Map<String, List<String>> query, String name) {
+    static String single(Map<String, List<String>> query, String name) {
         var values = query.getOrDefault(name, List.of());
         if (values.size() > 1) {
             throw new BadRequestException("Query parameter '" + name + "' must not be repeated");
```

`aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/json/AasServerJson.java` (patch):

```diff
diff --git a/aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/json/AasServerJson.java b/aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/json/AasServerJson.java
index d130679..01d12f6 100644
--- a/aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/json/AasServerJson.java
+++ b/aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/json/AasServerJson.java
@@ -80,6 +80,33 @@ public final class AasServerJson {
         return value.toJson().getBytes(java.nio.charset.StandardCharsets.UTF_8);
     }
 
+    /**
+     * Reads AAS JSON, e.g. a {@code SpecificAssetId} or {@code Reference} from a query parameter.
+     *
+     * @throws IllegalArgumentException if the text is not valid JSON of that type
+     */
+    public <T> T read(String json, Class<T> type) {
+        try {
+            return mapper.readerFor(type).readValue(json);
+        } catch (IOException e) {
+            throw new IllegalArgumentException("Not a valid " + type.getSimpleName() + " in AAS JSON", e);
+        }
+    }
+
+    /**
+     * Reads a JSON array of AAS objects.
+     *
+     * @throws IllegalArgumentException if the text is not a valid JSON array of that type
+     */
+    public <T> List<T> readList(String json, Class<T> itemType) {
+        try {
+            return mapper.readerFor(mapper.getTypeFactory().constructCollectionType(List.class, itemType))
+                    .readValue(json);
+        } catch (IOException e) {
+            throw new IllegalArgumentException("Not a valid list of " + itemType.getSimpleName() + " in AAS JSON", e);
+        }
+    }
+
     /** A deep copy of an AAS model object, so that the server never modifies what a provider returned. */
     public <T> T copy(T value, Class<T> declaredType) {
         try {
```

- [ ] **Step 4: Run the tests**

```bash
mvn -B verify -Dgpg.skip=true -pl aas.server/aas.server.core -am \
    -Dtest='org.eclipse.slm.aas.server.**' -Dsurefire.failIfNoSpecifiedTests=false \
    2>&1 | grep -E 'Tests run: [0-9]+, Failures: [0-9]+, Errors: [0-9]+, Skipped: [0-9]+$|BUILD'
```

Expected: the last `Tests run` line is `Tests run: 178, Failures: 0, Errors: 0, Skipped: 0`, then `BUILD SUCCESS`.

- [ ] **Step 5: Commit**

```bash
git add aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/handler/AasEndpointHandler.java \
        aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/handler/ConceptDescriptionReads.java \
        aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/handler/QueryFilters.java \
        aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/handler/ServiceReads.java \
        aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/handler/ShellReads.java \
        aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/handler/SubmodelReads.java \
        aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/internal/json/AasServerJson.java \
        aas.server/aas.server.core/src/test/java/org/eclipse/slm/aas/server/core/handler/ShellAndConceptDescriptionHandlerTest.java
git commit -m "feat(server): Serve the shell, AAS Service and concept description reads, superpaths and serialization"
```
