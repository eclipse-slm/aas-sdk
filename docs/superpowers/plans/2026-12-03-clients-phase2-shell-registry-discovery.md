# Clients Redesign Phase 2: Shell Registry and Discovery Clients — Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Build the client modules `aas.clients.shell-registry` (Asset Administration Shell Registry Service, including the nested submodel descriptors, bulk, query and the V3.2 `$recent-changes` endpoint) and `aas.clients.discovery` (Discovery Service) on top of `aas.clients.core`, covering every endpoint of every profile from V3.0 to V3.2.

**Architecture:** Both clients copy the structure of the phase 1 reference client `aas.clients.submodel-registry`. Each one has a client class that extends `AbstractAasClient`, a `Builder` that extends `AbstractAasClientBuilder`, package-private Feign interfaces (one for the synchronous JSON endpoints and, for the registry, one for bulk endpoints with redirects disabled), an operation enum, a profile enum, resource-specific NotFound exceptions and a thin Spring `@Component` factory. Every public method checks its arguments for null, then calls `require(operation)`, and only then sends a request. Core gets two small backward-compatible additions that both clients need: `AasErrorDecoder` also parses the bare message arrays that BaSyx discovery sends, and `IdEncoder` encodes `SpecificAssetId`s for the `assetIds` query parameter.

**Tech Stack:** Java 21, Maven, OpenFeign 13.19 (`feign-core`, `feign-jackson`), aas4j 2.0.2 (`aas4j-dataformat-json`), Spring Boot 4.2.0 BOM and Spring Cloud 2026.0.0 (only `spring-context` and `spring-cloud-commons` are used), JUnit 5, AssertJ, Mockito, WireMock 3.13.2, Testcontainers 1.21.4, BaSyx `aas-registry-log-mem` and `aas-discovery` at `2.0.0-milestone-15`.

**Spec:** `docs/superpowers/specs/2026-12-03-aas-clients-redesign-design.md`

---

## Context for the engineer

### Repository and conventions

- Repo root: `/home/operation/Development/aas-sdk`. Multi-module Maven build; parent `pom.xml` (groupId `org.eclipse.slm`, artifactId `aas`, version `1.1.0-SNAPSHOT`). Modules: `aas.clients` (old clients, removed in phase 7; **do not touch**), `aas.clients.core`, `aas.clients.submodel-registry`, `aas.model`, `aas.repositories`, `aas.test`.
- Work on the branch `feature/clients-phase2`. It is already checked out; stay on it.
- **Commit messages must not contain any AI or co-author attribution** (no `Co-Authored-By`, no "Generated with", no session links). This applies to every commit of this plan, whatever a tool suggests.
- The working tree contains untracked files that are not part of this work: `.claude/` and `docs/superpowers/plans/2026-09-17-aas-operation-invoke.md`. Never commit them. Always `git add` explicit paths, never `git add -A` or `git add .`.
- The root POM puts JUnit 5, AssertJ and `spring-boot-starter-test` (which includes Mockito) on every module's test classpath. Do not declare them.
- **The reference implementation is `aas.clients.submodel-registry`.** When this plan does not say something explicitly, do what that module does. The phase 1 plan is outdated in places (`Bulk*` was renamed to `Async*`, `FeignOptions` was added); the code is the truth.
- AAS identifiers in URL paths are Base64URL-encoded (RFC 4648 §5, without padding) with `IdEncoder.encode`. Callers always pass raw ids.
- Standard AAS error bodies look like `{"messages":[{"code":"404","messageType":"Exception","text":"...","timestamp":"..."}]}`.

### Rules learned in the phase 1 reviews (all of them apply to every public client method)

1. `Objects.requireNonNull(arg, "argName")` for every argument **first**, then `require(OPERATION)` (one call per operation the method may use), and only then any request. Tests check that the null checks and profile checks send no request.
2. `findX(...)` returns `Optional.empty()` only for 404 (it catches the resource-specific NotFound exception of `getX`). Every other error is thrown.
3. `upsertX(...)` = POST; on `ConflictException`, call the client's own `putX(...)` method (so its NotFound translation applies) and return the given object.
4. Every public method has Javadoc that names the profiles and the minimum version it requires ("Requires SSP-001 (V3.0+)") and lists `@throws` for the resource-specific NotFound exception, `OperationNotSupportedByProfileException` and `AasClientException`.
5. Bulk status and result paths use `@RequestLine(value = "...", decodeSlash = false)` so encoded slashes in handle ids survive.
6. The bulk Feign target is created with `FeignOptions.defaults().withFollowRedirects(false)` (302 means "finished").
7. Return types carry their full generics (`Page<AssetAdministrationShellDescriptor>`, `Optional<List<SpecificAssetId>>`, never raw types).
8. Lazy streams over all pages are named `streamAllX()` and `streamAllX(int pageSize)` and call `require` eagerly before returning the stream.
9. New public infrastructure classes that only clients use carry the Javadoc line `<b>Internal:</b> used by client implementations; not part of the public API and may change without notice.` This phase adds no such class; the two core changes extend existing classes.

### Naming decisions for this phase

- New classes reuse the packages of the old module: `org.eclipse.slm.aas.clients.shellregistry` and `org.eclipse.slm.aas.clients.discovery`.
- Shell registry: the old FQCNs are reused: `AasRegistryClient` and `AasRegistryClientFactory`. Property `aas.aas-registry.url`, discovery service id `aas-registry` (both taken from the old `AasRegistryClientFactory`).
- Discovery: the old client is `org.eclipse.slm.aas.clients.discovery.DiscoveryClient` and has no Spring factory. The new client is called **`AasDiscoveryClient`** with the factory `AasDiscoveryClientFactory`, because the factory has to use Spring Cloud's `org.springframework.cloud.client.discovery.DiscoveryClient`, and two types called `DiscoveryClient` in one class would be confusing for users. New property `aas.aas-discovery.url`, discovery service id `aas-discovery` (the BaSyx network alias in `AasDiscoveryTestContainer`). Task 15 records this in the spec.
- 404 on the nested submodel-descriptor endpoints cannot tell "shell missing" from "submodel descriptor missing" apart. List and POST under a shell map 404 to `ShellDescriptorNotFoundException`; GET, PUT and DELETE of a single nested descriptor map it to `ShellSubmodelDescriptorNotFoundException`, which carries both ids. That name avoids a clash with `org.eclipse.slm.aas.clients.submodelregistry.SubmodelDescriptorNotFoundException` for consumers that use both registries.
- The Discovery Service has no PUT. `AasDiscoveryClient.replaceAssetLinks` = POST; on 409, DELETE (ignoring 404) and POST again. It is not atomic; the Javadoc says so. It is not called `upsert` because no PUT is involved.

### Feign and aas4j facts verified for this plan (Feign 13.19, aas4j 2.0.2)

- A literal `$` in a `@RequestLine` path is sent unencoded: `GET /shell-descriptors/$recent-changes`.
- A `List<String>` `@Param` expands to repeated parameters: `?assetIds=a&assetIds=b`.
- A `null` parameter is omitted. **An empty list renders a dangling `?assetIds`**, so the clients pass `null` instead of an empty list.
- Query values are percent-encoded: `2026-12-03T10:15:30Z` → `2026-12-03T10%3A15%3A30Z`, `a+b/c=` → `a%2Bb/c%3D`.
- `AasJson.mapper().convertValue(AssetKind.NOT_APPLICABLE, String.class)` → `"NotApplicable"` (also `Instance`, `Type`): the spec spelling of the `assetKind` parameter.
- `AasJson.mapper().writeValueAsString(specificAssetId)` → `{"name":"serial","value":"sn-1"}` (null and empty members are omitted); with an external subject id: `{"externalSubjectId":{"keys":[{"type":"GlobalReference","value":"urn:ext"}],"type":"ExternalReference"},"name":"serial","value":"sn-1"}`.
- A Java record with `@JsonProperty` components (for example `AssetLink`) serializes with the AAS mapper as `{"name":"serial","value":"sn-1"}`.
- The AAS mapper reads `[{"code":404,...}]` into `Message` records; the numeric `code` becomes the string `"404"`.

### BaSyx facts (checked with curl against the milestone-15 images on 2026-12-03)

**`eclipsebasyx/aas-registry-log-mem:2.0.0-milestone-15`** (`AasRegistryTestContainer`, internal port 8082):

- `GET /description` → `{"profiles":["https://admin-shell.io/aas/API/3/0/AssetAdministrationShellRegistryServiceSpecification/SSP-001","https://basyx.org/aas/API/3/0/BaSyxServiceSpecification/SSP-001"]}`
- `GET /shell-descriptors?limit=2` → `{"paging_metadata":{"cursor":"dXJuOng6YWFzOjM="},"result":[...]}`. The cursor is the standard Base64 (with padding) of the id of the first item of the next page. On the last page, `paging_metadata` is `{}`. Items are sorted by id.
- `assetKind=Instance|Type|NotApplicable` filters. `assetType` **must be Base64URL-encoded**: a raw `assetType=urn:type:B` answers 500 "Illegal base64 character 3a"; `assetType=dXJuOnR5cGU6Qg` works. (The old client sent it raw.)
- With a filter, BaSyx returns a cursor (the id of the next unfiltered item) even when all matches fit on the page, and the final page is empty with `{}`. Streaming terminates and yields no duplicates.
- POST of an existing id → 409 with `{"messages":[{"code":"409","messageType":"Exception","text":"409 CONFLICT \"AasDescriptor 'urn:x:aas:1' already exists.\"",...}]}`.
- GET, PUT or DELETE of an unknown id → 404 with a `Result` body. A successful PUT → 204. PUT of an unknown id → 404 (V3.0 semantics).
- A PUT whose body id differs from the path id answers 204 and **renames** the descriptor. The client always derives the path id from the body, so this cannot happen through it.
- A PUT of a shell descriptor replaces its nested `submodelDescriptors`: a body without them deletes them.
- Nested submodel descriptors:
  - `GET /shell-descriptors/{aas}/submodel-descriptors` → `{"paging_metadata":{},"result":[...]}`; `?limit=2` gives a cursor like `dXJuOng6c206Mg==`. Unknown shell → 404 "AasDescriptor '…' not found.".
  - `POST …/submodel-descriptors` → 201 with the descriptor. Unknown shell → 404. Duplicate → 409 "The submodel element 'urn:x:sm:1' of 'urn:x:aas:N1' already exists.".
  - `GET …/submodel-descriptors/{sm}` → 200; unknown submodel → 404 "Submodel 'urn:x:sm:nope' not found for descriptor 'urn:x:aas:N1'.".
  - `PUT …/submodel-descriptors/{sm}` → 204; unknown submodel → 404.
  - `DELETE …/submodel-descriptors/{sm}` → 204; again → 404.
  - Nested descriptors appear in the shell descriptor's `submodelDescriptors`, and `submodelDescriptors` posted with the shell appear in the nested list.
- Not implemented (answer 500, so test them only against WireMock): `POST /query/shell-descriptors` ("No static resource query/shell-descriptors"), `/bulk/shell-descriptors` and `/bulk/status/…` ("No static resource …"), and `GET /shell-descriptors/$recent-changes` (500 "Illegal base64 character 24": BaSyx treats `$recent-changes` as an id).
- `limit=0` → 500 (the client never sends it: `PageRequest` rejects `limit < 1`).

**`eclipsebasyx/aas-discovery:2.0.0-milestone-15`** (`AasDiscoveryTestContainer`, internal port 8084, `BASYX_BACKEND=InMemory`):

- `GET /description` → `{"profiles":["https://admin-shell.io/aas/API/3/0/DiscoveryServiceSpecification/SSP-001","https://basyx.org/aas/API/3/0/BaSyxServiceSpecification/SSP-001"]}`
- **Error bodies are a bare JSON array of messages, not a `Result`:** `[{"code":404,"messageType":"Error","correlationId":"AssetLinkDoesNotExistException-404","text":"Asset link for shell Id urn:x:aas:1 does not exist","timestamp":"..."}]` (`code` is a number). Today `AasErrorDecoder` drops these messages; Task 1 fixes that.
- `GET /lookup/shells/{aas}`: unknown → 404 (array body); found → 200 `[{"name":"serial","value":"sn-1"},{"name":"globalAssetId","value":"urn:asset:1"}]`. An `externalSubjectId` round trips, but BaSyx returns its `type` as `null`.
- `POST /lookup/shells/{aas}` → 201 with the posted list. A second POST for the same shell → 409 "Asset link corresponding to shell with id … already exists" (V3.0 semantics; the V3.1.3 spec says "creates or replaces"). `POST []` → 201 `[]`. BaSyx does not validate the body (`{}` → 201 `[{}]`).
- `DELETE /lookup/shells/{aas}` → 204; again → 404. PUT is not supported (405).
- `GET /lookup/shells?assetIds=<Base64URL of the JSON SpecificAssetId>`:
  - Padded and unpadded Base64URL both work. Raw JSON → 400. Base64 of something that is not JSON → 500.
  - Repeated `assetIds` parameters are combined with **OR** by BaSyx (`serial=sn-2` OR `vendor=other` returns the shell with `sn-2`). Integration tests therefore use single-id lookups only; the contract test checks the request shape.
  - `{"name":"globalAssetId","value":...}` matches a link of that name. Matching ignores `externalSubjectId`.
  - Without `assetIds` → 200 `{"paging_metadata":{},"result":[]}`.
- Paging: `?limit=2` → `{"paging_metadata":{"cursor":"urn:x:aas:5"},"result":["urn:x:aas:4","urn:x:aas:5"]}`. **The cursor is the raw (not encoded) id of the last returned item**, and the next page starts after it. A full last page is followed by one empty page with `{}`.
- `POST /lookup/shellsByAssetLink` → 404 (the V3.1 endpoint is not implemented). Test it only against WireMock.
- `limit=0` → 500.

### SwaggerHub: Asset Administration Shell Registry Service (`Plattform_i40/AssetAdministrationShellRegistryServiceSpecification`)

Entries: V3.0_SSP-001/002, V3.0.1–V3.0.4 SSP-001/002, V3.1.0–V3.1.3 SSP-001..005, V3.2.0 SSP-001..005. Content verified per entry. Tables are built from the latest correct patch of each minor version.

**Mislabeled entries:** `V3.1.3_SSP-003` and `V3.2.0_SSP-003` contain the **Read profile** (title "Registry Service Specification", description "The Read Profile …", only the five GET endpoints), not the bulk profile. The bulk reference is `V3.1.2_SSP-003` (identical in V3.1.0–V3.1.2). It is an OpenAPI 3.1 document: `?resolved=true` fails with 422 "Resolution of OAS 3.1 spec disabled", so fetch it without that parameter. For V3.2 bulk, no correct entry exists; it is assumed equal to V3.1.2. (Cosmetic: the SSP-002 entries from V3.0.2 on are titled "Registry Service Specification"; their content is correct.)

| Profile | V3.0 | V3.1 | V3.2 | Operations |
|---|---|---|---|---|
| SSP-001 Full | ✓ | ✓ | ✓ | GET/POST `/shell-descriptors`; GET/PUT/DELETE `/shell-descriptors/{aasIdentifier}`; GET/POST `/shell-descriptors/{aasIdentifier}/submodel-descriptors`; GET/PUT/DELETE `/shell-descriptors/{aasIdentifier}/submodel-descriptors/{submodelIdentifier}`; **V3.2 only:** GET `/shell-descriptors/$recent-changes` |
| SSP-002 Read | ✓ | ✓ | ✓ | GET `/shell-descriptors`, GET `/shell-descriptors/{aasIdentifier}`, GET `…/submodel-descriptors`, GET `…/submodel-descriptors/{submodelIdentifier}` |
| SSP-003 Bulk | – | ✓ | ✓ (= V3.1.2) | POST/PUT/DELETE `/bulk/shell-descriptors` (202 + `Location`), GET `/bulk/status/{handleId}` (200 running / 302 done), GET `/bulk/result/{handleId}` (204 ok / 400 rolled back) |
| SSP-004 Query | – | ✓ | ✓ | POST `/query/shell-descriptors?limit&cursor` |
| SSP-005 Minimal Read | – | ✓ | ✓ | GET `/shell-descriptors`, GET `/shell-descriptors/{aasIdentifier}` |

Every profile also has GET `/description`.

| Endpoint | Query parameters / body | Success | Error codes in the spec |
|---|---|---|---|
| GET `/shell-descriptors` | `limit`, `cursor`, `assetKind` (`Instance`/`Type`/`NotApplicable`), `assetType` (UTF8-BASE64-URL-encoded) | 200 `{paging_metadata, result}` | 400, 403, 500 |
| POST `/shell-descriptors` | descriptor | 201 + descriptor | 400, 403, 409, 500 |
| GET `/shell-descriptors/{aasIdentifier}` | – | 200 | 400, 403, 404, 500 |
| PUT `/shell-descriptors/{aasIdentifier}` | descriptor | V3.0: 204 (404 if unknown); V3.1+: 201 (created) or 204 | 400, 403, 500 (+404 in V3.0) |
| DELETE `/shell-descriptors/{aasIdentifier}` | – | 204 | 400, 404, 500 |
| GET `…/{aasIdentifier}/submodel-descriptors` | `limit`, `cursor` | 200 `{paging_metadata, result}` | 400, 403, 404, 500 |
| POST `…/{aasIdentifier}/submodel-descriptors` | submodel descriptor | 201 + descriptor | 400, 403, 404, 409, 500 |
| GET `…/submodel-descriptors/{submodelIdentifier}` | – | 200 | 400, 403, 404, 500 |
| PUT `…/submodel-descriptors/{submodelIdentifier}` | submodel descriptor | V3.0: 204; V3.1.0: 201/204 (no 404); V3.1.1+: 201/204 | V3.0 and V3.1.1+: 400, 403, 404, 500 |
| DELETE `…/submodel-descriptors/{submodelIdentifier}` | – | 204 | 400, 404, 500 |
| GET `/shell-descriptors/$recent-changes` (V3.2, SSP-001 only) | `assetKind`, `assetType` (Base64URL), `assetIds` (array, form/explode: repeated params, each the Base64URL of a JSON `SpecificAssetId`), `createdFrom`, `updatedFrom` (ISO 8601 date-time), `limit`, `cursor` | 200 `{paging_metadata, result}` | 400, 403, 500 |
| POST `/query/shell-descriptors` | `limit`, `cursor`; body `{"$select"?: "id", "$condition": …}` | 200 `{paging_metadata{cursor, resultType: "AssetAdministrationShellDescriptor"}, result: [descriptor or id string]}` | 400, 401, 403, 500 |
| POST/PUT `/bulk/shell-descriptors` | array (minItems 1) of descriptors | 202 | 400, 401, 403, 500 |
| DELETE `/bulk/shell-descriptors` | array of raw id strings | 202 | 400, 401, 404, 500 |
| GET `/bulk/status/{handleId}` | – | 200 `BaseOperationResult` (+ `Retry-After`) or 302 | 401, 403, 404, 500 |
| GET `/bulk/result/{handleId}` | – | 204 | 400, 401, 403, 404, 500 |

Changes between versions: V3.0 → V3.1 adds SSP-003, SSP-004 and SSP-005, and PUT may create (201). V3.1 → V3.2 adds only `$recent-changes`, and only to SSP-001 (not to SSP-002 or SSP-005 on SwaggerHub). The Read profile is identical in all versions.

### SwaggerHub: Discovery Service (`Plattform_i40/DiscoveryServiceSpecification`)

Entries: V3.0_SSP-001, V3.0.1–V3.0.4 SSP-001, V3.1.0–V3.1.3 SSP-001/002, V3.2.0 SSP-001/002.

**Mislabeled entry:** `V3.2.0_SSP-001` contains the **Concept Description Repository Service Signature profile** (only GET `/concept-descriptions/{cdIdentifier}/$signed` and `/description`). The reference for Discovery SSP-001 in V3.2 is `V3.1.3_SSP-001`. (`V3.2.0_SSP-002` is correct and equals V3.1.x SSP-002.)

| Profile | V3.0 | V3.1 | V3.2 | Operations |
|---|---|---|---|---|
| SSP-001 Full | ✓ | ✓ | ✓ (= V3.1.3) | GET `/lookup/shells` (deprecated since V3.1); GET/POST/DELETE `/lookup/shells/{aasIdentifier}`; **V3.1+:** POST `/lookup/shellsByAssetLink` |
| SSP-002 Read | – | ✓ | ✓ | POST `/lookup/shellsByAssetLink`, GET `/lookup/shells/{aasIdentifier}` |

Every profile also has GET `/description`.

| Endpoint | Query parameters / body | Success | Error codes in the spec |
|---|---|---|---|
| GET `/lookup/shells` | `assetIds` (array, `style=form, explode=true`: repeated `assetIds=` parameters; each value is the Base64URL (no padding) of a JSON `SpecificAssetId` `{"name","value","externalSubjectId"?}`, see the spec example `?assetIds=eyAibmFtZSI6…&assetIds=eyAibmFtZSI6…`), `limit`, `cursor` | 200 `{paging_metadata, result: [aas id]}` | none listed |
| POST `/lookup/shellsByAssetLink` (V3.1+) | `limit`, `cursor`; body array of `AssetLink` `{"name","value"}` (both required since V3.1.3; `name: "globalAssetId"` searches the global asset id, Constraint AASd-116) | 200 `{paging_metadata, result: [aas id]}` | 400 |
| GET `/lookup/shells/{aasIdentifier}` | – | 200 array of `SpecificAssetId` (since V3.1 the global asset id is returned as `name: "globalAssetId"`) | 404 |
| POST `/lookup/shells/{aasIdentifier}` | array of `SpecificAssetId` | 201 + array | V3.0–V3.1.2: 400, 404, 409; V3.1.3: 400 ("Creates or replaces all asset links") |
| DELETE `/lookup/shells/{aasIdentifier}` | – | 204 | 404 |

Changes between versions: V3.1 adds the Read profile SSP-002 and POST `/lookup/shellsByAssetLink`, and deprecates GET `/lookup/shells` (still part of SSP-001). V3.1.3 changes POST `/lookup/shells/{aasIdentifier}` to "creates or replaces" and drops 404/409 from it. V3.2 SSP-002 equals V3.1.

The client does not switch between GET `/lookup/shells` and POST `/lookup/shellsByAssetLink` on its own: they take different inputs (`SpecificAssetId` vs `AssetLink`), and BaSyx milestone-15 only implements the GET.

## File structure

```
pom.xml                                                     (modify: add the two modules)

aas.clients.core/src/main/java/org/eclipse/slm/aas/clients/core/
    error/AasErrorDecoder.java          (modify: also parse bare message arrays)
    http/IdEncoder.java                 (modify: add encodeSpecificAssetId)
aas.clients.core/src/test/java/org/eclipse/slm/aas/clients/core/
    error/AasErrorDecoderTest.java      (modify)
    http/IdEncoderTest.java             (modify)

aas.clients.shell-registry/pom.xml
aas.clients.shell-registry/src/main/java/org/eclipse/slm/aas/clients/shellregistry/
    AasRegistryOperation.java                   operations + per-profile operation sets
    AasRegistryProfile.java                     catalog of SSP-001..005 for V3.0..V3.2
    ShellDescriptorFilter.java                  assetKind/assetType filter of GET /shell-descriptors
    RecentChangesFilter.java                    filter of GET /shell-descriptors/$recent-changes (V3.2)
    AasRegistryApi.java                         Feign interface (shells, nested submodels, recent changes, query)
    AasRegistryBulkApi.java                     Feign interface (bulk, raw Response, no redirects)
    ShellDescriptorNotFoundException.java       404 for a shell descriptor
    ShellSubmodelDescriptorNotFoundException.java  404 for a nested submodel descriptor
    AasRegistryClient.java                      public client + Builder
    AasRegistryClientFactory.java               Spring @Component
aas.clients.shell-registry/src/test/java/org/eclipse/slm/aas/clients/shellregistry/
    Descriptors.java                            test fixtures
    AasRegistryProfileTest.java                 catalog
    AasRegistryClientRequestTest.java           WireMock: shell descriptor requests
    AasRegistryClientSubmodelDescriptorTest.java  WireMock: nested submodel descriptor requests
    AasRegistryClientProfileTest.java           WireMock: profile enforcement and detection
    AasRegistryClientQueryAndBulkTest.java      WireMock: query, bulk, recent changes
    AasRegistryClientFactoryTest.java           factory with URL and discovery
    AasRegistryClientFactorySpringTest.java     factory wired by plain spring-context
    AasRegistryClientIntegrationTest.java       Testcontainers: BaSyx aas-registry-log-mem

aas.clients.discovery/pom.xml
aas.clients.discovery/src/main/java/org/eclipse/slm/aas/clients/discovery/
    AasDiscoveryOperation.java                  operations + per-profile operation sets
    AasDiscoveryProfile.java                    catalog of SSP-001/002 for V3.0..V3.2
    AssetLink.java                              name/value pair of POST /lookup/shellsByAssetLink
    AasDiscoveryApi.java                        Feign interface
    AssetLinksNotFoundException.java            404 for the asset links of a shell
    AasDiscoveryClient.java                     public client + Builder
    AasDiscoveryClientFactory.java              Spring @Component
aas.clients.discovery/src/test/java/org/eclipse/slm/aas/clients/discovery/
    AssetIds.java                               test fixtures
    AasDiscoveryProfileTest.java                catalog
    AasDiscoveryClientRequestTest.java          WireMock: requests and error mapping
    AasDiscoveryClientProfileTest.java          WireMock: profile enforcement and detection
    AasDiscoveryClientFactoryTest.java
    AasDiscoveryClientFactorySpringTest.java
    AasDiscoveryClientIntegrationTest.java      Testcontainers: BaSyx aas-discovery

docs/superpowers/specs/2026-12-03-aas-clients-redesign-design.md   (modify in Task 15)
```

The Discovery Service has no query or bulk endpoints, so the discovery module has no query/bulk test class.

### How to run tests

Every "Run" step below uses this pattern (no `-q`, so the test counts are visible):

```bash
mvn -pl <module> -am test -Dtest=<TestClass> -Dsurefire.failIfNoSpecifiedTests=false -Dgpg.skip=true 2>&1 | grep -E 'Tests run:|FAIL|ERROR|BUILD' | tail -15
```

"Expected: N tests pass" means the last `Tests run:` line of that class reports `Tests run: N, Failures: 0, Errors: 0, Skipped: 0` and the output ends with `BUILD SUCCESS`.

---

### Task 1: Core — parse bare message arrays in error bodies

BaSyx discovery answers errors with `[{"code":404,...}]` instead of `{"messages":[...]}`. Without this change, `AssetLinksNotFoundException.getMessages()` would be empty against BaSyx.

**Files:**
- Modify: `aas.clients.core/src/main/java/org/eclipse/slm/aas/clients/core/error/AasErrorDecoder.java` (method `parseMessages` and its Javadoc)
- Test: `aas.clients.core/src/test/java/org/eclipse/slm/aas/clients/core/error/AasErrorDecoderTest.java`

- [ ] **Step 1: Write the failing tests**

Add these three test methods to `AasErrorDecoderTest` (after `toleratesUnparseableJson`). The class already imports `Test`, `assertThat` and `response`; `Message` and `NotFoundException` are in the same package.

```java
    @Test
    void parsesBareMessageArrayOfBasyxDiscovery() {
        var body = """
                [{"code":404,"messageType":"Error","correlationId":"AssetLinkDoesNotExistException-404",
                "text":"Asset link for shell Id urn:x:1 does not exist","timestamp":"2026-12-03T22:24:14.853Z"}]
                """;

        var exception = (AasClientException) decoder.decode("Api#call()", response(404, body));

        assertThat(exception).isExactlyInstanceOf(NotFoundException.class);
        assertThat(exception.getMessages()).singleElement().satisfies(m -> {
            assertThat(m.code()).isEqualTo("404");
            assertThat(m.messageType()).isEqualTo("Error");
            assertThat(m.correlationId()).isEqualTo("AssetLinkDoesNotExistException-404");
            assertThat(m.text()).isEqualTo("Asset link for shell Id urn:x:1 does not exist");
        });
        assertThat(exception.getMessage()).contains("Asset link for shell Id urn:x:1 does not exist");
    }

    @Test
    void skipsNullEntriesOfBareMessageArray() {
        assertThat(decoder.parseMessages("[null,{\"text\":\"t\"}]")).extracting(Message::text).containsExactly("t");
    }

    @Test
    void ignoresJsonThatIsNeitherResultNorMessageArray() {
        assertThat(decoder.parseMessages("\"just a string\"")).isEmpty();
        assertThat(decoder.parseMessages("null")).isEmpty();
        assertThat(decoder.parseMessages("[1,2]")).isEmpty();
        assertThat(decoder.parseMessages("[]")).isEmpty();
    }
```

- [ ] **Step 2: Run the tests to verify they fail**

Run: `mvn -pl aas.clients.core -am test -Dtest=AasErrorDecoderTest -Dsurefire.failIfNoSpecifiedTests=false -Dgpg.skip=true 2>&1 | grep -E 'Tests run:|FAIL|ERROR|BUILD' | tail -15`
Expected: FAIL; `parsesBareMessageArrayOfBasyxDiscovery` and `skipsNullEntriesOfBareMessageArray` fail because `getMessages()` / `parseMessages` return an empty list.

- [ ] **Step 3: Implement**

In `AasErrorDecoder.java`, add `import java.util.ArrayList;` next to the other `java.util` import, and replace the method `parseMessages` (including its Javadoc) with:

```java
    /**
     * Parses the messages of an error body. Accepts an AAS {@code Result} ({@code {"messages":[...]}}) and a bare
     * JSON array of messages, which BaSyx discovery (milestone-15) sends instead of a Result. Returns an empty
     * list if the body is missing or neither of the two; {@code null} array entries are skipped.
     *
     * <p><b>Internal:</b> used by client implementations; not part of the public API and may change without notice.
     */
    public List<Message> parseMessages(String body) {
        if (body == null || body.isBlank()) {
            return List.of();
        }
        try {
            var node = mapper.readTree(body);
            if (node == null) {
                return List.of();
            }
            if (node.isArray()) {
                var messages = new ArrayList<Message>();
                for (var element : node) {
                    if (element != null && !element.isNull()) {
                        messages.add(mapper.treeToValue(element, Message.class));
                    }
                }
                return List.copyOf(messages);
            }
            var result = mapper.treeToValue(node, Result.class);
            return result == null ? List.of() : result.messages();
        } catch (IOException | RuntimeException e) {
            return List.of();
        }
    }
```

- [ ] **Step 4: Run the tests to verify they pass**

Run: `mvn -pl aas.clients.core -am test -Dtest=AasErrorDecoderTest -Dsurefire.failIfNoSpecifiedTests=false -Dgpg.skip=true 2>&1 | grep -E 'Tests run:|FAIL|ERROR|BUILD' | tail -15`
Expected: all tests of `AasErrorDecoderTest` pass (the existing ones, including `toleratesUnparseableJson` and `fallsBackToBodyWhenMessageTextsAreNull`, plus the 3 new ones).

- [ ] **Step 5: Run the whole core test suite**

Run: `mvn -pl aas.clients.core test -Dgpg.skip=true 2>&1 | grep -E 'Tests run:|FAIL|ERROR|BUILD' | tail -5`
Expected: `Failures: 0, Errors: 0` and `BUILD SUCCESS` (`AsyncResponsesTest` uses `parseMessages` for bulk results and must still pass).

- [ ] **Step 6: Commit**

```bash
git add aas.clients.core/src/main/java/org/eclipse/slm/aas/clients/core/error/AasErrorDecoder.java \
        aas.clients.core/src/test/java/org/eclipse/slm/aas/clients/core/error/AasErrorDecoderTest.java
git commit -m "feat(clients-core): Parse bare message arrays in error bodies"
```

---

### Task 2: Core — encode specific asset ids for `assetIds` query parameters

GET `/lookup/shells` (Discovery) and GET `/shell-descriptors/$recent-changes` (AAS Registry V3.2) both take `assetIds`, each the Base64URL of a JSON `SpecificAssetId`. The encoding lives in core because both clients need it.

**Files:**
- Modify: `aas.clients.core/src/main/java/org/eclipse/slm/aas/clients/core/http/IdEncoder.java`
- Test: `aas.clients.core/src/test/java/org/eclipse/slm/aas/clients/core/http/IdEncoderTest.java`

- [ ] **Step 1: Write the failing tests**

Add these imports to `IdEncoderTest`:

```java
import org.eclipse.digitaltwin.aas4j.v3.model.KeyTypes;
import org.eclipse.digitaltwin.aas4j.v3.model.ReferenceTypes;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultKey;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultReference;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultSpecificAssetId;

import java.util.Base64;
```

and these test methods:

```java
    @Test
    void encodesSpecificAssetIdAsBase64UrlJson() {
        var assetId = new DefaultSpecificAssetId.Builder().name("serial").value("sn-1").build();

        // Base64URL of {"name":"serial","value":"sn-1"} without padding
        assertThat(IdEncoder.encodeSpecificAssetId(assetId)).isEqualTo("eyJuYW1lIjoic2VyaWFsIiwidmFsdWUiOiJzbi0xIn0");
    }

    @Test
    void encodesExternalSubjectIdOfSpecificAssetId() throws Exception {
        var assetId = new DefaultSpecificAssetId.Builder()
                .name("serial")
                .value("sn-1")
                .externalSubjectId(new DefaultReference.Builder()
                        .type(ReferenceTypes.EXTERNAL_REFERENCE)
                        .keys(new DefaultKey.Builder().type(KeyTypes.GLOBAL_REFERENCE).value("urn:ext").build())
                        .build())
                .build();

        var encoded = IdEncoder.encodeSpecificAssetId(assetId);

        assertThat(encoded).doesNotContain("=", "+", "/");
        var json = AasJson.mapper().readTree(Base64.getUrlDecoder().decode(encoded));
        assertThat(json.get("name").asText()).isEqualTo("serial");
        assertThat(json.get("value").asText()).isEqualTo("sn-1");
        assertThat(json.at("/externalSubjectId/type").asText()).isEqualTo("ExternalReference");
        assertThat(json.at("/externalSubjectId/keys/0/value").asText()).isEqualTo("urn:ext");
    }

    @Test
    void rejectsSpecificAssetIdWithoutNameOrValue() {
        assertThatThrownBy(() -> IdEncoder.encodeSpecificAssetId(null))
                .isInstanceOf(NullPointerException.class).hasMessage("specificAssetId");
        assertThatThrownBy(() -> IdEncoder.encodeSpecificAssetId(new DefaultSpecificAssetId.Builder().value("v").build()))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("name");
        assertThatThrownBy(() -> IdEncoder.encodeSpecificAssetId(
                new DefaultSpecificAssetId.Builder().name("n").value(" ").build()))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("value");
    }
```

(`AasJson` is in the same package as `IdEncoderTest`.)

- [ ] **Step 2: Run the tests to verify they fail**

Run: `mvn -pl aas.clients.core -am test -Dtest=IdEncoderTest -Dsurefire.failIfNoSpecifiedTests=false -Dgpg.skip=true 2>&1 | grep -E 'Tests run:|FAIL|ERROR|BUILD' | tail -15`
Expected: compilation failure, "cannot find symbol: method encodeSpecificAssetId".

- [ ] **Step 3: Implement**

Replace `IdEncoder.java` with:

```java
package org.eclipse.slm.aas.clients.core.http;

import com.fasterxml.jackson.core.JsonProcessingException;
import org.eclipse.digitaltwin.aas4j.v3.model.SpecificAssetId;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Objects;

/**
 * UTF8-BASE64-URL encoding (RFC 4648 §5, no padding) of identifiers used in AAS API paths, and of the
 * specific asset ids used in {@code assetIds} query parameters.
 */
public final class IdEncoder {

    private IdEncoder() {
    }

    public static String encode(String identifier) {
        Objects.requireNonNull(identifier, "identifier");
        if (identifier.isBlank()) {
            throw new IllegalArgumentException("AAS identifiers must not be empty");
        }
        return Base64.getUrlEncoder().withoutPadding()
                .encodeToString(identifier.getBytes(StandardCharsets.UTF_8));
    }

    public static String decode(String encoded) {
        Objects.requireNonNull(encoded, "encoded");
        try {
            return new String(Base64.getUrlDecoder().decode(encoded), StandardCharsets.UTF_8);
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("Not a valid Base64URL identifier: '" + encoded + "'", e);
        }
    }

    /**
     * Encodes a specific asset id for an {@code assetIds} query parameter: UTF8-BASE64-URL (no padding) of its AAS
     * JSON serialization, e.g. {@code {"name":"serial","value":"sn-1"}}. Used by GET {@code /lookup/shells}
     * (Discovery) and GET {@code /shell-descriptors/$recent-changes} (AAS Registry V3.2).
     *
     * @param specificAssetId the specific asset id; name and value are required
     * @return the encoded value of one {@code assetIds} parameter
     * @throws IllegalArgumentException if name or value is missing or blank
     */
    public static String encodeSpecificAssetId(SpecificAssetId specificAssetId) {
        Objects.requireNonNull(specificAssetId, "specificAssetId");
        if (specificAssetId.getName() == null || specificAssetId.getName().isBlank()) {
            throw new IllegalArgumentException("A specific asset id needs a name");
        }
        if (specificAssetId.getValue() == null || specificAssetId.getValue().isBlank()) {
            throw new IllegalArgumentException("A specific asset id needs a value");
        }
        byte[] json;
        try {
            json = AasJson.mapper().writeValueAsBytes(specificAssetId);
        } catch (JsonProcessingException e) {
            throw new IllegalArgumentException("Cannot serialize specific asset id: " + e.getOriginalMessage(), e);
        }
        return Base64.getUrlEncoder().withoutPadding().encodeToString(json);
    }
}
```

- [ ] **Step 4: Run the tests to verify they pass**

Run: `mvn -pl aas.clients.core -am test -Dtest=IdEncoderTest -Dsurefire.failIfNoSpecifiedTests=false -Dgpg.skip=true 2>&1 | grep -E 'Tests run:|FAIL|ERROR|BUILD' | tail -15`
Expected: 10 tests pass (7 existing, 3 new).

- [ ] **Step 5: Install core for the client modules**

The client modules below are built with `-am`, so this is not strictly needed, but it makes IDE builds see the new methods.

Run: `mvn -pl aas.clients.core install -DskipTests -Dgpg.skip=true 2>&1 | grep -E 'BUILD' | tail -1`
Expected: `BUILD SUCCESS`

- [ ] **Step 6: Commit**

```bash
git add aas.clients.core/src/main/java/org/eclipse/slm/aas/clients/core/http/IdEncoder.java \
        aas.clients.core/src/test/java/org/eclipse/slm/aas/clients/core/http/IdEncoderTest.java
git commit -m "feat(clients-core): Encode specific asset ids for assetIds query parameters"
```

---

### Task 3: Shell registry module and operation/profile catalog

**Files:**
- Modify: `pom.xml` (`<modules>`)
- Create: `aas.clients.shell-registry/pom.xml`
- Create: `aas.clients.shell-registry/src/main/java/org/eclipse/slm/aas/clients/shellregistry/AasRegistryOperation.java`
- Create: `aas.clients.shell-registry/src/main/java/org/eclipse/slm/aas/clients/shellregistry/AasRegistryProfile.java`
- Test: `aas.clients.shell-registry/src/test/java/org/eclipse/slm/aas/clients/shellregistry/AasRegistryProfileTest.java`

- [ ] **Step 1: Register the module**

In `pom.xml`, replace the `<modules>` block with:

```xml
    <modules>
        <module>aas.clients</module>
        <module>aas.clients.core</module>
        <module>aas.clients.shell-registry</module>
        <module>aas.clients.submodel-registry</module>
        <module>aas.model</module>
        <module>aas.repositories</module>
        <module>aas.test</module>
    </modules>
```

- [ ] **Step 2: Create `aas.clients.shell-registry/pom.xml`**

```xml
<?xml version="1.0" encoding="UTF-8"?>
<project xmlns="http://maven.apache.org/POM/4.0.0"
         xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance"
         xsi:schemaLocation="http://maven.apache.org/POM/4.0.0 http://maven.apache.org/xsd/maven-4.0.0.xsd">
    <modelVersion>4.0.0</modelVersion>

    <parent>
        <groupId>org.eclipse.slm</groupId>
        <artifactId>aas</artifactId>
        <version>1.1.0-SNAPSHOT</version>
    </parent>

    <artifactId>aas.clients.shell-registry</artifactId>
    <packaging>jar</packaging>

    <name>Eclipse SLM AAS SDK Clients - Shell Registry</name>
    <description>Client for the AAS Asset Administration Shell Registry Service API (V3.0 - V3.2).</description>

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

- [ ] **Step 3: Write the failing test**

`AasRegistryProfileTest.java`:

```java
package org.eclipse.slm.aas.clients.shellregistry;

import org.eclipse.slm.aas.clients.core.profile.ProfileUri;
import org.eclipse.slm.aas.clients.core.version.ApiVersion;
import org.junit.jupiter.api.Test;

import java.util.Arrays;

import static org.assertj.core.api.Assertions.assertThat;
import static org.eclipse.slm.aas.clients.shellregistry.AasRegistryOperation.*;

class AasRegistryProfileTest {

    private static final String PREFIX = "https://admin-shell.io/aas/API/";
    private static final String SPEC = "/AssetAdministrationShellRegistryServiceSpecification/";

    @Test
    void catalogCoversAllVersions() {
        assertThat(Arrays.stream(AasRegistryProfile.values()).map(AasRegistryProfile::uri)).containsExactly(
                PREFIX + "3/0" + SPEC + "SSP-001",
                PREFIX + "3/0" + SPEC + "SSP-002",
                PREFIX + "3/1" + SPEC + "SSP-001",
                PREFIX + "3/1" + SPEC + "SSP-002",
                PREFIX + "3/1" + SPEC + "SSP-003",
                PREFIX + "3/1" + SPEC + "SSP-004",
                PREFIX + "3/1" + SPEC + "SSP-005",
                PREFIX + "3/2" + SPEC + "SSP-001",
                PREFIX + "3/2" + SPEC + "SSP-002",
                PREFIX + "3/2" + SPEC + "SSP-003",
                PREFIX + "3/2" + SPEC + "SSP-004",
                PREFIX + "3/2" + SPEC + "SSP-005");
    }

    @Test
    void fullProfileContainsShellAndNestedSubmodelCrud() {
        assertThat(AasRegistryProfile.SSP_001_V3_0.operations()).containsExactlyInAnyOrder(
                GET_ALL_SHELL_DESCRIPTORS, POST_SHELL_DESCRIPTOR, GET_SHELL_DESCRIPTOR_BY_ID,
                PUT_SHELL_DESCRIPTOR_BY_ID, DELETE_SHELL_DESCRIPTOR_BY_ID,
                GET_ALL_SUBMODEL_DESCRIPTORS, POST_SUBMODEL_DESCRIPTOR, GET_SUBMODEL_DESCRIPTOR_BY_ID,
                PUT_SUBMODEL_DESCRIPTOR_BY_ID, DELETE_SUBMODEL_DESCRIPTOR_BY_ID);
        assertThat(AasRegistryProfile.SSP_001_V3_1.operations()).isEqualTo(AasRegistryProfile.SSP_001_V3_0.operations());
    }

    @Test
    void fullProfileV32AddsRecentChanges() {
        assertThat(AasRegistryProfile.SSP_001_V3_2.operations())
                .containsAll(AasRegistryProfile.SSP_001_V3_1.operations())
                .contains(GET_RECENTLY_CHANGED_SHELL_DESCRIPTORS)
                .hasSize(AasRegistryProfile.SSP_001_V3_1.operations().size() + 1);
    }

    @Test
    void readProfilesAreReadOnly() {
        assertThat(AasRegistryProfile.SSP_002_V3_1.operations()).containsExactlyInAnyOrder(
                GET_ALL_SHELL_DESCRIPTORS, GET_SHELL_DESCRIPTOR_BY_ID,
                GET_ALL_SUBMODEL_DESCRIPTORS, GET_SUBMODEL_DESCRIPTOR_BY_ID);
        assertThat(AasRegistryProfile.SSP_005_V3_2.operations())
                .containsExactlyInAnyOrder(GET_ALL_SHELL_DESCRIPTORS, GET_SHELL_DESCRIPTOR_BY_ID);
        assertThat(AasRegistryProfile.SSP_002_V3_2.operations()).doesNotContain(GET_RECENTLY_CHANGED_SHELL_DESCRIPTORS);
    }

    @Test
    void bulkAndQueryProfiles() {
        assertThat(AasRegistryProfile.SSP_003_V3_1.operations()).containsExactlyInAnyOrder(
                POST_BULK_SHELL_DESCRIPTORS, PUT_BULK_SHELL_DESCRIPTORS, DELETE_BULK_SHELL_DESCRIPTORS,
                GET_BULK_ASYNC_STATUS, GET_BULK_ASYNC_RESULT);
        assertThat(AasRegistryProfile.SSP_004_V3_2.operations()).containsExactly(QUERY_SHELL_DESCRIPTORS);
    }

    @Test
    void minimumVersions() {
        assertThat(GET_ALL_SHELL_DESCRIPTORS.since()).isEqualTo(ApiVersion.V3_0);
        assertThat(PUT_SUBMODEL_DESCRIPTOR_BY_ID.since()).isEqualTo(ApiVersion.V3_0);
        assertThat(QUERY_SHELL_DESCRIPTORS.since()).isEqualTo(ApiVersion.V3_1);
        assertThat(POST_BULK_SHELL_DESCRIPTORS.since()).isEqualTo(ApiVersion.V3_1);
        assertThat(GET_RECENTLY_CHANGED_SHELL_DESCRIPTORS.since()).isEqualTo(ApiVersion.V3_2);
    }

    @Test
    void matchesParsedUri() {
        var uri = ProfileUri.parse(PREFIX + "3/0" + SPEC + "SSP-001").orElseThrow();

        assertThat(Arrays.stream(AasRegistryProfile.values()).filter(p -> p.matches(uri)))
                .containsExactly(AasRegistryProfile.SSP_001_V3_0);
    }
}
```

- [ ] **Step 4: Run the test to verify it fails**

Run: `mvn -pl aas.clients.shell-registry -am test -Dtest=AasRegistryProfileTest -Dsurefire.failIfNoSpecifiedTests=false -Dgpg.skip=true 2>&1 | grep -E 'Tests run:|FAIL|ERROR|BUILD' | tail -15`
Expected: compilation failure, "cannot find symbol: class AasRegistryProfile".

- [ ] **Step 5: Implement the catalog**

`AasRegistryOperation.java`:

```java
package org.eclipse.slm.aas.clients.shellregistry;

import org.eclipse.slm.aas.clients.core.profile.ServiceOperation;
import org.eclipse.slm.aas.clients.core.version.ApiVersion;

import java.util.Collections;
import java.util.EnumSet;
import java.util.Set;

/** All operations of the Asset Administration Shell Registry Service Specification. */
public enum AasRegistryOperation implements ServiceOperation {

    GET_ALL_SHELL_DESCRIPTORS(ApiVersion.V3_0),
    POST_SHELL_DESCRIPTOR(ApiVersion.V3_0),
    GET_SHELL_DESCRIPTOR_BY_ID(ApiVersion.V3_0),
    PUT_SHELL_DESCRIPTOR_BY_ID(ApiVersion.V3_0),
    DELETE_SHELL_DESCRIPTOR_BY_ID(ApiVersion.V3_0),
    /** GET /shell-descriptors/{aasIdentifier}/submodel-descriptors */
    GET_ALL_SUBMODEL_DESCRIPTORS(ApiVersion.V3_0),
    /** POST /shell-descriptors/{aasIdentifier}/submodel-descriptors */
    POST_SUBMODEL_DESCRIPTOR(ApiVersion.V3_0),
    GET_SUBMODEL_DESCRIPTOR_BY_ID(ApiVersion.V3_0),
    PUT_SUBMODEL_DESCRIPTOR_BY_ID(ApiVersion.V3_0),
    DELETE_SUBMODEL_DESCRIPTOR_BY_ID(ApiVersion.V3_0),
    /** GET /shell-descriptors/$recent-changes */
    GET_RECENTLY_CHANGED_SHELL_DESCRIPTORS(ApiVersion.V3_2),
    POST_BULK_SHELL_DESCRIPTORS(ApiVersion.V3_1),
    PUT_BULK_SHELL_DESCRIPTORS(ApiVersion.V3_1),
    DELETE_BULK_SHELL_DESCRIPTORS(ApiVersion.V3_1),
    GET_BULK_ASYNC_STATUS(ApiVersion.V3_1),
    GET_BULK_ASYNC_RESULT(ApiVersion.V3_1),
    QUERY_SHELL_DESCRIPTORS(ApiVersion.V3_1);

    /** SSP-001 in V3.0 and V3.1. */
    static final Set<AasRegistryOperation> FULL = Collections.unmodifiableSet(EnumSet.of(
            GET_ALL_SHELL_DESCRIPTORS, POST_SHELL_DESCRIPTOR, GET_SHELL_DESCRIPTOR_BY_ID,
            PUT_SHELL_DESCRIPTOR_BY_ID, DELETE_SHELL_DESCRIPTOR_BY_ID,
            GET_ALL_SUBMODEL_DESCRIPTORS, POST_SUBMODEL_DESCRIPTOR, GET_SUBMODEL_DESCRIPTOR_BY_ID,
            PUT_SUBMODEL_DESCRIPTOR_BY_ID, DELETE_SUBMODEL_DESCRIPTOR_BY_ID));

    /** SSP-001 in V3.2: adds GET /shell-descriptors/$recent-changes. */
    static final Set<AasRegistryOperation> FULL_V3_2 = Collections.unmodifiableSet(EnumSet.of(
            GET_ALL_SHELL_DESCRIPTORS, POST_SHELL_DESCRIPTOR, GET_SHELL_DESCRIPTOR_BY_ID,
            PUT_SHELL_DESCRIPTOR_BY_ID, DELETE_SHELL_DESCRIPTOR_BY_ID,
            GET_ALL_SUBMODEL_DESCRIPTORS, POST_SUBMODEL_DESCRIPTOR, GET_SUBMODEL_DESCRIPTOR_BY_ID,
            PUT_SUBMODEL_DESCRIPTOR_BY_ID, DELETE_SUBMODEL_DESCRIPTOR_BY_ID,
            GET_RECENTLY_CHANGED_SHELL_DESCRIPTORS));

    static final Set<AasRegistryOperation> READ = Collections.unmodifiableSet(EnumSet.of(
            GET_ALL_SHELL_DESCRIPTORS, GET_SHELL_DESCRIPTOR_BY_ID,
            GET_ALL_SUBMODEL_DESCRIPTORS, GET_SUBMODEL_DESCRIPTOR_BY_ID));

    static final Set<AasRegistryOperation> BULK = Collections.unmodifiableSet(EnumSet.of(
            POST_BULK_SHELL_DESCRIPTORS, PUT_BULK_SHELL_DESCRIPTORS, DELETE_BULK_SHELL_DESCRIPTORS,
            GET_BULK_ASYNC_STATUS, GET_BULK_ASYNC_RESULT));

    static final Set<AasRegistryOperation> QUERY = Collections.unmodifiableSet(EnumSet.of(
            QUERY_SHELL_DESCRIPTORS));

    static final Set<AasRegistryOperation> MINIMAL_READ = Collections.unmodifiableSet(EnumSet.of(
            GET_ALL_SHELL_DESCRIPTORS, GET_SHELL_DESCRIPTOR_BY_ID));

    private final ApiVersion since;

    AasRegistryOperation(ApiVersion since) {
        this.since = since;
    }

    @Override
    public ApiVersion since() {
        return since;
    }
}
```

`AasRegistryProfile.java`:

```java
package org.eclipse.slm.aas.clients.shellregistry;

import org.eclipse.slm.aas.clients.core.profile.ServiceProfile;
import org.eclipse.slm.aas.clients.core.version.ApiVersion;

import java.util.Set;

/**
 * Profiles of the Asset Administration Shell Registry Service Specification
 * (SwaggerHub {@code Plattform_i40/AssetAdministrationShellRegistryServiceSpecification}).
 *
 * <p>SSP-001 Full, SSP-002 Read, SSP-003 Bulk (V3.1+), SSP-004 Query (V3.1+), SSP-005 Minimal Read (V3.1+).
 */
public enum AasRegistryProfile implements ServiceProfile {

    /** Full profile, V3.0. */
    SSP_001_V3_0(ApiVersion.V3_0, "SSP-001", AasRegistryOperation.FULL),
    /** Read profile, V3.0. */
    SSP_002_V3_0(ApiVersion.V3_0, "SSP-002", AasRegistryOperation.READ),
    SSP_001_V3_1(ApiVersion.V3_1, "SSP-001", AasRegistryOperation.FULL),
    SSP_002_V3_1(ApiVersion.V3_1, "SSP-002", AasRegistryOperation.READ),
    /** Bulk profile, V3.1. */
    SSP_003_V3_1(ApiVersion.V3_1, "SSP-003", AasRegistryOperation.BULK),
    /** Query profile, V3.1. */
    SSP_004_V3_1(ApiVersion.V3_1, "SSP-004", AasRegistryOperation.QUERY),
    /** Minimal read profile, V3.1. */
    SSP_005_V3_1(ApiVersion.V3_1, "SSP-005", AasRegistryOperation.MINIMAL_READ),
    /** Full profile, V3.2; adds GET /shell-descriptors/$recent-changes. */
    SSP_001_V3_2(ApiVersion.V3_2, "SSP-001", AasRegistryOperation.FULL_V3_2),
    SSP_002_V3_2(ApiVersion.V3_2, "SSP-002", AasRegistryOperation.READ),
    SSP_003_V3_2(ApiVersion.V3_2, "SSP-003", AasRegistryOperation.BULK),
    SSP_004_V3_2(ApiVersion.V3_2, "SSP-004", AasRegistryOperation.QUERY),
    SSP_005_V3_2(ApiVersion.V3_2, "SSP-005", AasRegistryOperation.MINIMAL_READ);

    public static final String SPECIFICATION_NAME = "AssetAdministrationShellRegistryServiceSpecification";

    private final ApiVersion version;
    private final String profileId;
    private final Set<AasRegistryOperation> operations;

    AasRegistryProfile(ApiVersion version, String profileId, Set<AasRegistryOperation> operations) {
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
    public Set<AasRegistryOperation> operations() {
        return operations;
    }
}
```

- [ ] **Step 6: Run the test to verify it passes**

Run: `mvn -pl aas.clients.shell-registry -am test -Dtest=AasRegistryProfileTest -Dsurefire.failIfNoSpecifiedTests=false -Dgpg.skip=true 2>&1 | grep -E 'Tests run:|FAIL|ERROR|BUILD' | tail -15`
Expected: 7 tests pass.

- [ ] **Step 7: Commit**

```bash
git add pom.xml aas.clients.shell-registry/pom.xml aas.clients.shell-registry/src
git commit -m "feat(shell-registry-client): Add module with operation and profile catalog for V3.0-V3.2"
```

---

### Task 4: `AasRegistryClient` — shell descriptors, nested submodel descriptors, recent changes, query and bulk

The client is written in full in this task, as in phase 1. This task tests the shell descriptor endpoints; Tasks 5–7 add the tests for the nested submodel descriptors, profile enforcement, and query/bulk/recent changes.

**Files:**
- Create: `aas.clients.shell-registry/src/main/java/org/eclipse/slm/aas/clients/shellregistry/ShellDescriptorFilter.java`
- Create: `aas.clients.shell-registry/src/main/java/org/eclipse/slm/aas/clients/shellregistry/RecentChangesFilter.java`
- Create: `aas.clients.shell-registry/src/main/java/org/eclipse/slm/aas/clients/shellregistry/AasRegistryApi.java`
- Create: `aas.clients.shell-registry/src/main/java/org/eclipse/slm/aas/clients/shellregistry/AasRegistryBulkApi.java`
- Create: `aas.clients.shell-registry/src/main/java/org/eclipse/slm/aas/clients/shellregistry/ShellDescriptorNotFoundException.java`
- Create: `aas.clients.shell-registry/src/main/java/org/eclipse/slm/aas/clients/shellregistry/ShellSubmodelDescriptorNotFoundException.java`
- Create: `aas.clients.shell-registry/src/main/java/org/eclipse/slm/aas/clients/shellregistry/AasRegistryClient.java`
- Test: `aas.clients.shell-registry/src/test/java/org/eclipse/slm/aas/clients/shellregistry/Descriptors.java`
- Test: `aas.clients.shell-registry/src/test/java/org/eclipse/slm/aas/clients/shellregistry/AasRegistryClientRequestTest.java`

- [ ] **Step 1: Write the test fixtures**

`Descriptors.java`:

```java
package org.eclipse.slm.aas.clients.shellregistry;

import org.eclipse.digitaltwin.aas4j.v3.model.AssetAdministrationShellDescriptor;
import org.eclipse.digitaltwin.aas4j.v3.model.AssetKind;
import org.eclipse.digitaltwin.aas4j.v3.model.Endpoint;
import org.eclipse.digitaltwin.aas4j.v3.model.SubmodelDescriptor;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultAssetAdministrationShellDescriptor;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultEndpoint;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultProtocolInformation;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultSubmodelDescriptor;

final class Descriptors {

    private Descriptors() {
    }

    static AssetAdministrationShellDescriptor shell(String id, String idShort) {
        return shell(id, idShort, AssetKind.INSTANCE, null);
    }

    static AssetAdministrationShellDescriptor shell(String id, String idShort, AssetKind assetKind, String assetType) {
        return new DefaultAssetAdministrationShellDescriptor.Builder()
                .id(id)
                .idShort(idShort)
                .assetKind(assetKind)
                .assetType(assetType)
                .globalAssetId("urn:asset:" + idShort)
                .endpoints(endpoint("AAS-3.0", "http://localhost/shells/" + idShort))
                .build();
    }

    static SubmodelDescriptor submodel(String id, String idShort) {
        return new DefaultSubmodelDescriptor.Builder()
                .id(id)
                .idShort(idShort)
                .endpoints(endpoint("SUBMODEL-3.0", "http://localhost/submodels/" + idShort))
                .build();
    }

    static String shellJson(String id, String idShort) {
        return """
                {"id":"%s","idShort":"%s","assetKind":"Instance","endpoints":[{"interface":"AAS-3.0",
                "protocolInformation":{"href":"http://localhost/shells/%s"}}]}""".formatted(id, idShort, idShort);
    }

    static String submodelJson(String id, String idShort) {
        return """
                {"id":"%s","idShort":"%s","endpoints":[{"interface":"SUBMODEL-3.0",
                "protocolInformation":{"href":"http://localhost/submodels/%s"}}]}""".formatted(id, idShort, idShort);
    }

    private static Endpoint endpoint(String interfaceName, String href) {
        return new DefaultEndpoint.Builder()
                ._interface(interfaceName)
                .protocolInformation(new DefaultProtocolInformation.Builder()
                        .endpointProtocol("http")
                        .href(href)
                        .build())
                .build();
    }
}
```

- [ ] **Step 2: Write the failing request test for the shell descriptor endpoints**

`AasRegistryClientRequestTest.java`:

```java
package org.eclipse.slm.aas.clients.shellregistry;

import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import org.eclipse.digitaltwin.aas4j.v3.model.AssetAdministrationShellDescriptor;
import org.eclipse.digitaltwin.aas4j.v3.model.AssetKind;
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
import static org.eclipse.slm.aas.clients.shellregistry.Descriptors.shell;
import static org.eclipse.slm.aas.clients.shellregistry.Descriptors.shellJson;

class AasRegistryClientRequestTest {

    @RegisterExtension
    static WireMockExtension wm = WireMockExtension.newInstance().options(wireMockConfig().dynamicPort()).build();

    // Base64URL("urn:x:aas:1") without padding
    private static final String ENCODED_ID = "dXJuOng6YWFzOjE";
    // Base64URL("urn:type:B") without padding
    private static final String ENCODED_ASSET_TYPE = "dXJuOnR5cGU6Qg";

    private AasRegistryClient client;

    @BeforeEach
    void setUp() {
        client = AasRegistryClient.builder(wm.baseUrl())
                .auth(new BearerTokenAuthRequestInterceptor("t0k"))
                .build();
    }

    @Test
    void getByIdEncodesIdentifierAndSendsAuth() {
        wm.stubFor(get("/shell-descriptors/" + ENCODED_ID).willReturn(okJson(shellJson("urn:x:aas:1", "a1"))));

        var descriptor = client.getShellDescriptor("urn:x:aas:1");

        assertThat(descriptor.getId()).isEqualTo("urn:x:aas:1");
        assertThat(descriptor.getAssetKind()).isEqualTo(AssetKind.INSTANCE);
        assertThat(descriptor.getEndpoints()).singleElement()
                .satisfies(e -> assertThat(e.getProtocolInformation().getHref()).isEqualTo("http://localhost/shells/a1"));
        wm.verify(getRequestedFor(urlEqualTo("/shell-descriptors/" + ENCODED_ID))
                .withHeader("Authorization", equalTo("Bearer t0k")));
    }

    @Test
    void getByIdTranslatesNotFound() {
        wm.stubFor(get("/shell-descriptors/" + ENCODED_ID).willReturn(aResponse().withStatus(404)
                .withHeader("Content-Type", "application/json")
                .withBody("{\"messages\":[{\"code\":\"404\",\"text\":\"AasDescriptor 'urn:x:aas:1' not found.\"}]}")));

        assertThatThrownBy(() -> client.getShellDescriptor("urn:x:aas:1"))
                .isInstanceOfSatisfying(ShellDescriptorNotFoundException.class, e -> {
                    assertThat(e.getAasId()).isEqualTo("urn:x:aas:1");
                    assertThat(e.getStatus()).isEqualTo(404);
                    assertThat(e.getMessages()).extracting("text")
                            .containsExactly("AasDescriptor 'urn:x:aas:1' not found.");
                });
        assertThat(client.findShellDescriptor("urn:x:aas:1")).isEmpty();
    }

    @Test
    void findReturnsDescriptor() {
        wm.stubFor(get("/shell-descriptors/" + ENCODED_ID).willReturn(okJson(shellJson("urn:x:aas:1", "a1"))));

        assertThat(client.findShellDescriptor("urn:x:aas:1"))
                .map(AssetAdministrationShellDescriptor::getIdShort).contains("a1");
    }

    @Test
    void findPropagatesServerError() {
        wm.stubFor(get("/shell-descriptors/" + ENCODED_ID).willReturn(serverError()));

        assertThatThrownBy(() -> client.findShellDescriptor("urn:x:aas:1")).isInstanceOf(ServerErrorException.class);
    }

    @Test
    void getAllOmitsUnsetParameters() {
        wm.stubFor(get(urlPathEqualTo("/shell-descriptors"))
                .willReturn(okJson("{\"paging_metadata\":{},\"result\":[" + shellJson("urn:x:aas:1", "a1") + "]}")));

        var page = client.getAllShellDescriptors(PageRequest.unpaged());

        assertThat(page.items()).extracting(AssetAdministrationShellDescriptor::getId).containsExactly("urn:x:aas:1");
        assertThat(page.nextCursor()).isEmpty();
        wm.verify(getRequestedFor(urlEqualTo("/shell-descriptors")));
    }

    @Test
    void getAllSendsPagingAndEncodedFilters() {
        wm.stubFor(get(urlPathEqualTo("/shell-descriptors"))
                .willReturn(okJson("{\"paging_metadata\":{\"cursor\":\"next==\"},\"result\":[]}")));

        var filter = ShellDescriptorFilter.none().withAssetKind(AssetKind.NOT_APPLICABLE).withAssetType("urn:type:B");
        var page = client.getAllShellDescriptors(filter, new PageRequest(2, "abc=="));

        assertThat(page.nextCursor()).contains("next==");
        wm.verify(getRequestedFor(urlPathEqualTo("/shell-descriptors"))
                .withQueryParam("limit", equalTo("2"))
                .withQueryParam("cursor", equalTo("abc=="))
                .withQueryParam("assetKind", equalTo("NotApplicable"))
                .withQueryParam("assetType", equalTo(ENCODED_ASSET_TYPE)));
    }

    @Test
    void getAllEncodesSpecialCharactersInCursor() {
        wm.stubFor(get(urlPathEqualTo("/shell-descriptors"))
                .willReturn(okJson("{\"paging_metadata\":{},\"result\":[]}")));

        client.getAllShellDescriptors(new PageRequest(2, "a+b/c=="));

        wm.verify(getRequestedFor(urlPathEqualTo("/shell-descriptors"))
                .withQueryParam("cursor", equalTo("a+b/c==")));
        var rawUrl = wm.getAllServeEvents().get(0).getRequest().getUrl();
        assertThat(rawUrl).contains("cursor=a%2Bb/c%3D%3D");
    }

    @Test
    void streamAllFollowsCursor() {
        wm.stubFor(get(urlPathEqualTo("/shell-descriptors")).withQueryParam("cursor", absent())
                .willReturn(okJson("{\"paging_metadata\":{\"cursor\":\"c1\"},\"result\":["
                        + shellJson("urn:x:aas:1", "a1") + "]}")));
        wm.stubFor(get(urlPathEqualTo("/shell-descriptors")).withQueryParam("cursor", equalTo("c1"))
                .willReturn(okJson("{\"paging_metadata\":{},\"result\":[" + shellJson("urn:x:aas:2", "a2") + "]}")));

        var stream = client.streamAllShellDescriptors(1).map(AssetAdministrationShellDescriptor::getId);
        wm.verify(0, getRequestedFor(urlPathEqualTo("/shell-descriptors")));

        assertThat(stream).containsExactly("urn:x:aas:1", "urn:x:aas:2");
        wm.verify(2, getRequestedFor(urlPathEqualTo("/shell-descriptors")));
        wm.verify(getRequestedFor(urlPathEqualTo("/shell-descriptors")).withQueryParam("limit", equalTo("1"))
                .withQueryParam("cursor", equalTo("c1")));
    }

    @Test
    void streamAllWithFilterSendsFilterOnEveryPage() {
        wm.stubFor(get(urlPathEqualTo("/shell-descriptors")).withQueryParam("cursor", absent())
                .willReturn(okJson("{\"paging_metadata\":{\"cursor\":\"c1\"},\"result\":["
                        + shellJson("urn:x:aas:1", "a1") + "]}")));
        wm.stubFor(get(urlPathEqualTo("/shell-descriptors")).withQueryParam("cursor", equalTo("c1"))
                .willReturn(okJson("{\"paging_metadata\":{},\"result\":[" + shellJson("urn:x:aas:2", "a2") + "]}")));

        var ids = client.streamAllShellDescriptors(ShellDescriptorFilter.none().withAssetKind(AssetKind.TYPE), 1)
                .map(AssetAdministrationShellDescriptor::getId)
                .toList();

        assertThat(ids).containsExactly("urn:x:aas:1", "urn:x:aas:2");
        wm.verify(2, getRequestedFor(urlPathEqualTo("/shell-descriptors"))
                .withQueryParam("assetKind", equalTo("Type"))
                .withQueryParam("limit", equalTo("1")));
    }

    @Test
    void postSendsDescriptorJson() {
        wm.stubFor(post("/shell-descriptors").willReturn(aResponse().withStatus(201)
                .withHeader("Content-Type", "application/json").withBody(shellJson("urn:x:aas:1", "a1"))));

        var created = client.postShellDescriptor(shell("urn:x:aas:1", "a1"));

        assertThat(created.getId()).isEqualTo("urn:x:aas:1");
        wm.verify(postRequestedFor(urlEqualTo("/shell-descriptors"))
                .withHeader("Content-Type", containing("application/json"))
                .withRequestBody(matchingJsonPath("$.id", equalTo("urn:x:aas:1")))
                .withRequestBody(matchingJsonPath("$.assetKind", equalTo("Instance")))
                .withRequestBody(matchingJsonPath("$.endpoints[0].protocolInformation.href",
                        equalTo("http://localhost/shells/a1"))));
    }

    @Test
    void postConflictIsThrown() {
        wm.stubFor(post("/shell-descriptors").willReturn(aResponse().withStatus(409)));

        assertThatThrownBy(() -> client.postShellDescriptor(shell("urn:x:aas:1", "a1")))
                .isInstanceOf(ConflictException.class);
    }

    @Test
    void putUsesEncodedIdOfDescriptor() {
        wm.stubFor(put("/shell-descriptors/" + ENCODED_ID).willReturn(noContent()));

        client.putShellDescriptor(shell("urn:x:aas:1", "updated"));

        wm.verify(putRequestedFor(urlEqualTo("/shell-descriptors/" + ENCODED_ID))
                .withHeader("Content-Type", containing("application/json"))
                .withRequestBody(matchingJsonPath("$.idShort", equalTo("updated"))));
    }

    @Test
    void putAcceptsCreatedWithBody() {
        wm.stubFor(put("/shell-descriptors/" + ENCODED_ID).willReturn(aResponse().withStatus(201)
                .withHeader("Content-Type", "application/json").withBody(shellJson("urn:x:aas:1", "a1"))));

        client.putShellDescriptor(shell("urn:x:aas:1", "a1"));

        wm.verify(putRequestedFor(urlEqualTo("/shell-descriptors/" + ENCODED_ID)));
    }

    @Test
    void putTranslatesNotFound() {
        wm.stubFor(put("/shell-descriptors/" + ENCODED_ID).willReturn(notFound()));

        assertThatThrownBy(() -> client.putShellDescriptor(shell("urn:x:aas:1", "a1")))
                .isInstanceOfSatisfying(ShellDescriptorNotFoundException.class,
                        e -> assertThat(e.getAasId()).isEqualTo("urn:x:aas:1"));
    }

    @Test
    void upsertPostsThenPutsOnConflict() {
        wm.stubFor(post("/shell-descriptors").willReturn(aResponse().withStatus(409)));
        wm.stubFor(put("/shell-descriptors/" + ENCODED_ID).willReturn(noContent()));

        var result = client.upsertShellDescriptor(shell("urn:x:aas:1", "a1"));

        assertThat(result.getId()).isEqualTo("urn:x:aas:1");
        wm.verify(postRequestedFor(urlEqualTo("/shell-descriptors")));
        wm.verify(putRequestedFor(urlEqualTo("/shell-descriptors/" + ENCODED_ID))
                .withRequestBody(matchingJsonPath("$.id", equalTo("urn:x:aas:1")))
                .withRequestBody(matchingJsonPath("$.idShort", equalTo("a1"))));
    }

    @Test
    void upsertReturnsServerRepresentationAfterPost() {
        wm.stubFor(post("/shell-descriptors").willReturn(aResponse().withStatus(201)
                .withHeader("Content-Type", "application/json").withBody(shellJson("urn:x:aas:1", "fromServer"))));

        var result = client.upsertShellDescriptor(shell("urn:x:aas:1", "a1"));

        assertThat(result.getIdShort()).isEqualTo("fromServer");
        wm.verify(0, putRequestedFor(anyUrl()));
    }

    @Test
    void upsertTranslatesNotFoundOfPutAfterConflict() {
        wm.stubFor(post("/shell-descriptors").willReturn(aResponse().withStatus(409)));
        wm.stubFor(put("/shell-descriptors/" + ENCODED_ID).willReturn(notFound()));

        assertThatThrownBy(() -> client.upsertShellDescriptor(shell("urn:x:aas:1", "a1")))
                .isInstanceOfSatisfying(ShellDescriptorNotFoundException.class,
                        e -> assertThat(e.getAasId()).isEqualTo("urn:x:aas:1"));
    }

    @Test
    void deleteUsesEncodedIdAndTranslatesNotFound() {
        wm.stubFor(delete("/shell-descriptors/" + ENCODED_ID).willReturn(noContent()));
        client.deleteShellDescriptor("urn:x:aas:1");
        wm.verify(deleteRequestedFor(urlEqualTo("/shell-descriptors/" + ENCODED_ID)));

        wm.stubFor(delete("/shell-descriptors/" + ENCODED_ID).willReturn(notFound()));
        assertThatThrownBy(() -> client.deleteShellDescriptor("urn:x:aas:1"))
                .isInstanceOf(ShellDescriptorNotFoundException.class);
    }

    @Test
    void otherErrorsKeepTheirType() {
        wm.stubFor(get(urlPathEqualTo("/shell-descriptors")).willReturn(aResponse().withStatus(400)));
        assertThatThrownBy(() -> client.getAllShellDescriptors(PageRequest.unpaged()))
                .isInstanceOf(BadRequestException.class);

        wm.stubFor(get(urlPathEqualTo("/shell-descriptors")).willReturn(aResponse().withStatus(401)));
        assertThatThrownBy(() -> client.getAllShellDescriptors(PageRequest.unpaged()))
                .isInstanceOf(UnauthorizedException.class);

        wm.stubFor(get(urlPathEqualTo("/shell-descriptors")).willReturn(serverError()));
        assertThatThrownBy(() -> client.getAllShellDescriptors(PageRequest.unpaged()))
                .isInstanceOf(ServerErrorException.class);
    }

    @Test
    void nullArgumentsAreRejectedBeforeAnyRequest() {
        assertThatThrownBy(() -> client.getAllShellDescriptors(null))
                .isInstanceOf(NullPointerException.class).hasMessage("pageRequest");
        assertThatThrownBy(() -> client.getAllShellDescriptors(null, PageRequest.unpaged()))
                .isInstanceOf(NullPointerException.class).hasMessage("filter");
        assertThatThrownBy(() -> client.streamAllShellDescriptors((ShellDescriptorFilter) null))
                .isInstanceOf(NullPointerException.class).hasMessage("filter");
        assertThatThrownBy(() -> client.streamAllShellDescriptors(null, 10))
                .isInstanceOf(NullPointerException.class).hasMessage("filter");
        assertThatThrownBy(() -> client.getShellDescriptor(null))
                .isInstanceOf(NullPointerException.class).hasMessage("aasId");
        assertThatThrownBy(() -> client.findShellDescriptor(null))
                .isInstanceOf(NullPointerException.class).hasMessage("aasId");
        assertThatThrownBy(() -> client.postShellDescriptor(null))
                .isInstanceOf(NullPointerException.class).hasMessage("descriptor");
        assertThatThrownBy(() -> client.putShellDescriptor(null))
                .isInstanceOf(NullPointerException.class).hasMessage("descriptor");
        assertThatThrownBy(() -> client.upsertShellDescriptor(null))
                .isInstanceOf(NullPointerException.class).hasMessage("descriptor");
        assertThatThrownBy(() -> client.deleteShellDescriptor(null))
                .isInstanceOf(NullPointerException.class).hasMessage("aasId");
        wm.verify(0, anyRequestedFor(anyUrl()));
    }

    @Test
    void blankFilterValuesAndIdsAreRejected() {
        assertThatThrownBy(() -> ShellDescriptorFilter.none().withAssetType(" "))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("assetType");
        assertThatThrownBy(() -> client.getShellDescriptor(" "))
                .isInstanceOf(IllegalArgumentException.class);
        wm.verify(0, anyRequestedFor(anyUrl()));
    }

    @Test
    void baseUrlWithPathPrefixIsKept() {
        wm.stubFor(get("/api/v3.0/shell-descriptors/" + ENCODED_ID).willReturn(okJson(shellJson("urn:x:aas:1", "a1"))));

        var prefixed = AasRegistryClient.builder(wm.baseUrl() + "/api/v3.0/").build();

        assertThat(prefixed.getShellDescriptor("urn:x:aas:1").getId()).isEqualTo("urn:x:aas:1");
    }
}
```

- [ ] **Step 3: Run the test to verify it fails**

Run: `mvn -pl aas.clients.shell-registry -am test -Dtest=AasRegistryClientRequestTest -Dsurefire.failIfNoSpecifiedTests=false -Dgpg.skip=true 2>&1 | grep -E 'Tests run:|FAIL|ERROR|BUILD' | tail -15`
Expected: compilation failure, "cannot find symbol: class AasRegistryClient".

- [ ] **Step 4: Create the filters**

`ShellDescriptorFilter.java`:

```java
package org.eclipse.slm.aas.clients.shellregistry;

import org.eclipse.digitaltwin.aas4j.v3.model.AssetKind;

/**
 * Filter of GET {@code /shell-descriptors}. {@code null} components are not sent. {@code assetType} is the raw
 * asset type; the client Base64URL-encodes it as the specification requires.
 *
 * <pre>{@code
 * var filter = ShellDescriptorFilter.none().withAssetKind(AssetKind.TYPE).withAssetType("urn:type:pump");
 * }</pre>
 *
 * @param assetKind only descriptors of this asset kind, or {@code null} for all
 * @param assetType only descriptors of this (raw, not encoded) asset type, or {@code null} for all
 */
public record ShellDescriptorFilter(AssetKind assetKind, String assetType) {

    public ShellDescriptorFilter {
        if (assetType != null && assetType.isBlank()) {
            throw new IllegalArgumentException("assetType must not be blank");
        }
    }

    /** No filter: all descriptors. */
    public static ShellDescriptorFilter none() {
        return new ShellDescriptorFilter(null, null);
    }

    public ShellDescriptorFilter withAssetKind(AssetKind assetKind) {
        return new ShellDescriptorFilter(assetKind, assetType);
    }

    public ShellDescriptorFilter withAssetType(String assetType) {
        return new ShellDescriptorFilter(assetKind, assetType);
    }
}
```

`RecentChangesFilter.java`:

```java
package org.eclipse.slm.aas.clients.shellregistry;

import org.eclipse.digitaltwin.aas4j.v3.model.AssetKind;
import org.eclipse.digitaltwin.aas4j.v3.model.SpecificAssetId;

import java.time.Instant;
import java.util.List;

/**
 * Filter of GET {@code /shell-descriptors/$recent-changes} (V3.2). {@code null} components and an empty
 * {@code assetIds} list are not sent. {@code assetType} is raw; the client Base64URL-encodes it and every asset id.
 *
 * @param assetKind   only descriptors of this asset kind, or {@code null}
 * @param assetType   only descriptors of this (raw) asset type, or {@code null}
 * @param assetIds    only descriptors with these specific asset ids; empty for no restriction
 * @param createdFrom only descriptors created at or after this instant, or {@code null}
 * @param updatedFrom only descriptors updated at or after this instant, or {@code null}
 */
public record RecentChangesFilter(AssetKind assetKind, String assetType, List<SpecificAssetId> assetIds,
                                  Instant createdFrom, Instant updatedFrom) {

    public RecentChangesFilter {
        if (assetType != null && assetType.isBlank()) {
            throw new IllegalArgumentException("assetType must not be blank");
        }
        assetIds = assetIds == null ? List.of() : List.copyOf(assetIds);
    }

    /** No filter: all recently changed descriptors. */
    public static RecentChangesFilter none() {
        return new RecentChangesFilter(null, null, List.of(), null, null);
    }

    public RecentChangesFilter withAssetKind(AssetKind assetKind) {
        return new RecentChangesFilter(assetKind, assetType, assetIds, createdFrom, updatedFrom);
    }

    public RecentChangesFilter withAssetType(String assetType) {
        return new RecentChangesFilter(assetKind, assetType, assetIds, createdFrom, updatedFrom);
    }

    public RecentChangesFilter withAssetIds(List<SpecificAssetId> assetIds) {
        return new RecentChangesFilter(assetKind, assetType, assetIds, createdFrom, updatedFrom);
    }

    public RecentChangesFilter withCreatedFrom(Instant createdFrom) {
        return new RecentChangesFilter(assetKind, assetType, assetIds, createdFrom, updatedFrom);
    }

    public RecentChangesFilter withUpdatedFrom(Instant updatedFrom) {
        return new RecentChangesFilter(assetKind, assetType, assetIds, createdFrom, updatedFrom);
    }
}
```

- [ ] **Step 5: Create the Feign interfaces**

`AasRegistryApi.java`:

```java
package org.eclipse.slm.aas.clients.shellregistry;

import feign.Headers;
import feign.Param;
import feign.RequestLine;
import org.eclipse.digitaltwin.aas4j.v3.model.AssetAdministrationShellDescriptor;
import org.eclipse.digitaltwin.aas4j.v3.model.SubmodelDescriptor;
import org.eclipse.slm.aas.clients.core.paging.PagedResultDto;
import org.eclipse.slm.aas.clients.core.query.AasQuery;
import org.eclipse.slm.aas.clients.core.query.QueryResultDto;

import java.util.List;

/**
 * Raw HTTP binding; identifiers, {@code assetType} and {@code assetIds} are already Base64URL-encoded and
 * {@code assetKind} is in spec spelling. Use {@link AasRegistryClient}.
 */
interface AasRegistryApi {

    // --- Shell descriptors ------------------------------------------------------------------------

    @RequestLine("GET /shell-descriptors?limit={limit}&cursor={cursor}&assetKind={assetKind}&assetType={assetType}")
    PagedResultDto<AssetAdministrationShellDescriptor> getAllShellDescriptors(@Param("limit") Integer limit,
                                                                             @Param("cursor") String cursor,
                                                                             @Param("assetKind") String assetKind,
                                                                             @Param("assetType") String assetType);

    @RequestLine("POST /shell-descriptors")
    @Headers("Content-Type: application/json")
    AssetAdministrationShellDescriptor postShellDescriptor(AssetAdministrationShellDescriptor descriptor);

    @RequestLine("GET /shell-descriptors/{aasIdentifier}")
    AssetAdministrationShellDescriptor getShellDescriptorById(@Param("aasIdentifier") String aasIdentifier);

    @RequestLine("PUT /shell-descriptors/{aasIdentifier}")
    @Headers("Content-Type: application/json")
    void putShellDescriptorById(@Param("aasIdentifier") String aasIdentifier,
                                AssetAdministrationShellDescriptor descriptor);

    @RequestLine("DELETE /shell-descriptors/{aasIdentifier}")
    void deleteShellDescriptorById(@Param("aasIdentifier") String aasIdentifier);

    // --- Submodel descriptors through the shell superpath ----------------------------------------

    @RequestLine("GET /shell-descriptors/{aasIdentifier}/submodel-descriptors?limit={limit}&cursor={cursor}")
    PagedResultDto<SubmodelDescriptor> getAllSubmodelDescriptors(@Param("aasIdentifier") String aasIdentifier,
                                                                @Param("limit") Integer limit,
                                                                @Param("cursor") String cursor);

    @RequestLine("POST /shell-descriptors/{aasIdentifier}/submodel-descriptors")
    @Headers("Content-Type: application/json")
    SubmodelDescriptor postSubmodelDescriptor(@Param("aasIdentifier") String aasIdentifier,
                                              SubmodelDescriptor descriptor);

    @RequestLine("GET /shell-descriptors/{aasIdentifier}/submodel-descriptors/{submodelIdentifier}")
    SubmodelDescriptor getSubmodelDescriptorById(@Param("aasIdentifier") String aasIdentifier,
                                                 @Param("submodelIdentifier") String submodelIdentifier);

    @RequestLine("PUT /shell-descriptors/{aasIdentifier}/submodel-descriptors/{submodelIdentifier}")
    @Headers("Content-Type: application/json")
    void putSubmodelDescriptorById(@Param("aasIdentifier") String aasIdentifier,
                                   @Param("submodelIdentifier") String submodelIdentifier,
                                   SubmodelDescriptor descriptor);

    @RequestLine("DELETE /shell-descriptors/{aasIdentifier}/submodel-descriptors/{submodelIdentifier}")
    void deleteSubmodelDescriptorById(@Param("aasIdentifier") String aasIdentifier,
                                      @Param("submodelIdentifier") String submodelIdentifier);

    // --- Recent changes (V3.2) and query (V3.1+) ---------------------------------------------------

    @RequestLine("GET /shell-descriptors/$recent-changes?assetKind={assetKind}&assetType={assetType}"
            + "&assetIds={assetIds}&createdFrom={createdFrom}&updatedFrom={updatedFrom}&limit={limit}&cursor={cursor}")
    PagedResultDto<AssetAdministrationShellDescriptor> getRecentlyChangedShellDescriptors(
            @Param("assetKind") String assetKind,
            @Param("assetType") String assetType,
            @Param("assetIds") List<String> assetIds,
            @Param("createdFrom") String createdFrom,
            @Param("updatedFrom") String updatedFrom,
            @Param("limit") Integer limit,
            @Param("cursor") String cursor);

    @RequestLine("POST /query/shell-descriptors?limit={limit}&cursor={cursor}")
    @Headers("Content-Type: application/json")
    QueryResultDto queryShellDescriptors(@Param("limit") Integer limit,
                                         @Param("cursor") String cursor,
                                         AasQuery query);
}
```

`AasRegistryBulkApi.java`:

```java
package org.eclipse.slm.aas.clients.shellregistry;

import feign.Headers;
import feign.Param;
import feign.RequestLine;
import feign.Response;
import org.eclipse.digitaltwin.aas4j.v3.model.AssetAdministrationShellDescriptor;

import java.util.List;

/** Bulk endpoints; raw responses because status codes and Location headers carry the protocol. */
interface AasRegistryBulkApi {

    @RequestLine("POST /bulk/shell-descriptors")
    @Headers("Content-Type: application/json")
    Response postBulkShellDescriptors(List<AssetAdministrationShellDescriptor> descriptors);

    @RequestLine("PUT /bulk/shell-descriptors")
    @Headers("Content-Type: application/json")
    Response putBulkShellDescriptors(List<AssetAdministrationShellDescriptor> descriptors);

    @RequestLine("DELETE /bulk/shell-descriptors")
    @Headers("Content-Type: application/json")
    Response deleteBulkShellDescriptors(List<String> aasIdentifiers);

    @RequestLine(value = "GET /bulk/status/{handleId}", decodeSlash = false)
    Response getBulkAsyncStatus(@Param("handleId") String handleId);

    @RequestLine(value = "GET /bulk/result/{handleId}", decodeSlash = false)
    Response getBulkAsyncResult(@Param("handleId") String handleId);
}
```

- [ ] **Step 6: Create the exceptions**

`ShellDescriptorNotFoundException.java`:

```java
package org.eclipse.slm.aas.clients.shellregistry;

import org.eclipse.slm.aas.clients.core.error.NotFoundException;

/**
 * Thrown when the registry answers 404 for an operation addressing a shell descriptor (get, put, delete, the PUT
 * fallback of upsert), or for listing or creating submodel descriptors under a shell that does not exist.
 * Carries the requested shell id.
 */
public class ShellDescriptorNotFoundException extends NotFoundException {

    private final String aasId;

    /**
     * @param aasId  the (raw, not encoded) id of the shell whose descriptor was not found
     * @param source the underlying 404 error; its status, messages and cause are preserved
     */
    public ShellDescriptorNotFoundException(String aasId, NotFoundException source) {
        super("Shell descriptor '" + aasId + "' not found", source);
        this.aasId = aasId;
    }

    /** @return the raw (not encoded) id of the shell whose descriptor was not found */
    public String getAasId() {
        return aasId;
    }
}
```

`ShellSubmodelDescriptorNotFoundException.java`:

```java
package org.eclipse.slm.aas.clients.shellregistry;

import org.eclipse.slm.aas.clients.core.error.NotFoundException;

/**
 * Thrown when the registry answers 404 for an operation addressing one submodel descriptor of a shell
 * (get, put, delete, the PUT fallback of upsert). The HTTP API does not say whether the shell descriptor or the
 * submodel descriptor is missing; {@link #getMessages()} usually tells. Carries both requested ids.
 */
public class ShellSubmodelDescriptorNotFoundException extends NotFoundException {

    private final String aasId;
    private final String submodelId;

    /**
     * @param aasId      the (raw, not encoded) id of the shell
     * @param submodelId the (raw, not encoded) id of the submodel whose descriptor was not found
     * @param source     the underlying 404 error; its status, messages and cause are preserved
     */
    public ShellSubmodelDescriptorNotFoundException(String aasId, String submodelId, NotFoundException source) {
        super("Submodel descriptor '" + submodelId + "' of shell descriptor '" + aasId + "' not found", source);
        this.aasId = aasId;
        this.submodelId = submodelId;
    }

    /** @return the raw (not encoded) id of the shell */
    public String getAasId() {
        return aasId;
    }

    /** @return the raw (not encoded) id of the submodel whose descriptor was not found */
    public String getSubmodelId() {
        return submodelId;
    }
}
```

- [ ] **Step 7: Create the client**

`AasRegistryClient.java`:

```java
package org.eclipse.slm.aas.clients.shellregistry;

import org.eclipse.digitaltwin.aas4j.v3.model.AssetAdministrationShellDescriptor;
import org.eclipse.digitaltwin.aas4j.v3.model.AssetKind;
import org.eclipse.digitaltwin.aas4j.v3.model.SpecificAssetId;
import org.eclipse.digitaltwin.aas4j.v3.model.SubmodelDescriptor;
import org.eclipse.slm.aas.clients.core.async.AsyncHandle;
import org.eclipse.slm.aas.clients.core.async.AsyncResponses;
import org.eclipse.slm.aas.clients.core.async.AsyncStatus;
import org.eclipse.slm.aas.clients.core.async.AsyncTimeoutException;
import org.eclipse.slm.aas.clients.core.async.BulkResult;
import org.eclipse.slm.aas.clients.core.client.AbstractAasClient;
import org.eclipse.slm.aas.clients.core.client.AbstractAasClientBuilder;
import org.eclipse.slm.aas.clients.core.error.AasClientException;
import org.eclipse.slm.aas.clients.core.error.ConflictException;
import org.eclipse.slm.aas.clients.core.error.NotFoundException;
import org.eclipse.slm.aas.clients.core.http.AasClientConfig;
import org.eclipse.slm.aas.clients.core.http.AasFeignClientFactory;
import org.eclipse.slm.aas.clients.core.http.AasJson;
import org.eclipse.slm.aas.clients.core.http.FeignOptions;
import org.eclipse.slm.aas.clients.core.http.IdEncoder;
import org.eclipse.slm.aas.clients.core.paging.Page;
import org.eclipse.slm.aas.clients.core.paging.PageRequest;
import org.eclipse.slm.aas.clients.core.paging.Pages;
import org.eclipse.slm.aas.clients.core.profile.OperationNotSupportedByProfileException;
import org.eclipse.slm.aas.clients.core.query.AasQuery;
import org.eclipse.slm.aas.clients.core.query.QueryPage;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Stream;

import static org.eclipse.slm.aas.clients.shellregistry.AasRegistryOperation.*;

/**
 * Client for the AAS Asset Administration Shell Registry Service API (V3.0 - V3.2, profiles SSP-001 to SSP-005),
 * including the submodel descriptors nested under {@code /shell-descriptors/{aasIdentifier}}.
 *
 * <p>Instances are created with {@link #builder(String)}. Every operation first checks that the active
 * profile supports it and throws {@link OperationNotSupportedByProfileException} without sending a
 * request otherwise. Identifiers passed to this client are raw; Base64URL encoding is done internally.
 * HTTP errors are mapped to subclasses of {@link AasClientException}. Instances are thread-safe.
 *
 * <pre>{@code
 * var client = AasRegistryClient.builder("http://localhost:8082")
 *         .detectProfile()
 *         .build();
 * }</pre>
 */
public class AasRegistryClient extends AbstractAasClient {

    private final AasRegistryApi api;
    private final AasRegistryBulkApi bulkApi;

    AasRegistryClient(AasClientConfig config) {
        super(config, List.of(AasRegistryProfile.values()));
        this.api = AasFeignClientFactory.create(AasRegistryApi.class, config);
        // 302 from the bulk status endpoint means "finished", so redirects must not be followed
        this.bulkApi = AasFeignClientFactory.create(AasRegistryBulkApi.class, config,
                FeignOptions.defaults().withFollowRedirects(false));
    }

    /**
     * Starts building a client.
     *
     * @param baseUrl base URL of the registry, including an optional path prefix such as
     *                {@code http://host:8082/api/v3.0}
     * @return a new builder
     */
    public static Builder builder(String baseUrl) {
        return new Builder(baseUrl);
    }

    // --- Shell descriptors: read ------------------------------------------------------------------

    /**
     * Returns one page of shell descriptors without filter. Requires SSP-001, SSP-002 or SSP-005 (V3.0+;
     * SSP-005 from V3.1).
     *
     * @param pageRequest page size and cursor; use {@link PageRequest#unpaged()} for server defaults
     * @return the page, including the cursor of the next page if there is one
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on HTTP or transport errors
     */
    public Page<AssetAdministrationShellDescriptor> getAllShellDescriptors(PageRequest pageRequest) {
        return getAllShellDescriptors(ShellDescriptorFilter.none(), pageRequest);
    }

    /**
     * Returns one page of shell descriptors that match {@code filter}. Requires SSP-001, SSP-002 or SSP-005
     * (V3.0+; SSP-005 from V3.1).
     *
     * @param filter      asset kind and asset type to filter by; {@link ShellDescriptorFilter#none()} for all
     * @param pageRequest page size and cursor; use {@link PageRequest#unpaged()} for server defaults
     * @return the page, including the cursor of the next page if there is one
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on HTTP or transport errors
     */
    public Page<AssetAdministrationShellDescriptor> getAllShellDescriptors(ShellDescriptorFilter filter,
                                                                           PageRequest pageRequest) {
        Objects.requireNonNull(filter, "filter");
        Objects.requireNonNull(pageRequest, "pageRequest");
        require(GET_ALL_SHELL_DESCRIPTORS);
        return api.getAllShellDescriptors(pageRequest.limit(), pageRequest.cursor(),
                assetKindParam(filter.assetKind()), assetTypeParam(filter.assetType())).toPage();
    }

    /**
     * Lazily streams all shell descriptors using the server's default page size. Pages are fetched while the
     * stream is consumed. Requires SSP-001, SSP-002 or SSP-005.
     *
     * @return the stream of all descriptors
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      (from the terminal operation) on HTTP or transport errors
     */
    public Stream<AssetAdministrationShellDescriptor> streamAllShellDescriptors() {
        require(GET_ALL_SHELL_DESCRIPTORS);
        return Pages.streamAll(PageRequest.unpaged(), this::getAllShellDescriptors);
    }

    /**
     * Lazily streams all shell descriptors, fetching {@code pageSize} per request. Requires SSP-001, SSP-002 or
     * SSP-005.
     *
     * @param pageSize number of descriptors requested per page
     * @return the stream of all descriptors
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      (from the terminal operation) on HTTP or transport errors
     */
    public Stream<AssetAdministrationShellDescriptor> streamAllShellDescriptors(int pageSize) {
        require(GET_ALL_SHELL_DESCRIPTORS);
        return Pages.streamAll(PageRequest.of(pageSize), this::getAllShellDescriptors);
    }

    /**
     * Lazily streams all shell descriptors that match {@code filter}, using the server's default page size.
     * Requires SSP-001, SSP-002 or SSP-005.
     *
     * @param filter asset kind and asset type to filter by
     * @return the stream of matching descriptors
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      (from the terminal operation) on HTTP or transport errors
     */
    public Stream<AssetAdministrationShellDescriptor> streamAllShellDescriptors(ShellDescriptorFilter filter) {
        Objects.requireNonNull(filter, "filter");
        require(GET_ALL_SHELL_DESCRIPTORS);
        return Pages.streamAll(PageRequest.unpaged(), page -> getAllShellDescriptors(filter, page));
    }

    /**
     * Lazily streams all shell descriptors that match {@code filter}, fetching {@code pageSize} per request.
     * Requires SSP-001, SSP-002 or SSP-005.
     *
     * @param filter   asset kind and asset type to filter by
     * @param pageSize number of descriptors requested per page
     * @return the stream of matching descriptors
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      (from the terminal operation) on HTTP or transport errors
     */
    public Stream<AssetAdministrationShellDescriptor> streamAllShellDescriptors(ShellDescriptorFilter filter,
                                                                               int pageSize) {
        Objects.requireNonNull(filter, "filter");
        require(GET_ALL_SHELL_DESCRIPTORS);
        return Pages.streamAll(PageRequest.of(pageSize), page -> getAllShellDescriptors(filter, page));
    }

    /**
     * Returns the descriptor of a shell. Requires SSP-001, SSP-002 or SSP-005.
     *
     * @param aasId raw (not encoded) id of the shell
     * @return the descriptor
     * @throws ShellDescriptorNotFoundException        if the registry has no descriptor with this id
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on other HTTP or transport errors
     */
    public AssetAdministrationShellDescriptor getShellDescriptor(String aasId) {
        Objects.requireNonNull(aasId, "aasId");
        require(GET_SHELL_DESCRIPTOR_BY_ID);
        try {
            return api.getShellDescriptorById(IdEncoder.encode(aasId));
        } catch (NotFoundException e) {
            throw new ShellDescriptorNotFoundException(aasId, e);
        }
    }

    /**
     * Like {@link #getShellDescriptor(String)}, but returns empty on 404. Other errors are thrown. Note that a
     * 404 caused by a misconfigured base URL also yields empty. Requires SSP-001, SSP-002 or SSP-005.
     *
     * @param aasId raw (not encoded) id of the shell
     * @return the descriptor, or empty if the registry answered 404
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on HTTP errors other than 404, or transport errors
     */
    public Optional<AssetAdministrationShellDescriptor> findShellDescriptor(String aasId) {
        Objects.requireNonNull(aasId, "aasId");
        try {
            return Optional.of(getShellDescriptor(aasId));
        } catch (ShellDescriptorNotFoundException e) {
            return Optional.empty();
        }
    }

    // --- Shell descriptors: write -----------------------------------------------------------------

    /**
     * Creates a shell descriptor. Requires SSP-001 (V3.0+).
     *
     * @param descriptor the descriptor to create
     * @return the descriptor as represented by the server
     * @throws ConflictException                       if a descriptor with this id already exists
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on other HTTP or transport errors
     */
    public AssetAdministrationShellDescriptor postShellDescriptor(AssetAdministrationShellDescriptor descriptor) {
        Objects.requireNonNull(descriptor, "descriptor");
        require(POST_SHELL_DESCRIPTOR);
        return api.postShellDescriptor(descriptor);
    }

    /**
     * Replaces the shell descriptor with the id of {@code descriptor}, including its nested submodel descriptors
     * (a descriptor without them removes them). V3.1+ servers create it if missing; V3.0 servers answer 404.
     * Requires SSP-001 (V3.0+).
     *
     * @param descriptor the new descriptor; its id selects the descriptor to replace
     * @throws ShellDescriptorNotFoundException        on 404
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on other HTTP or transport errors
     */
    public void putShellDescriptor(AssetAdministrationShellDescriptor descriptor) {
        Objects.requireNonNull(descriptor, "descriptor");
        require(PUT_SHELL_DESCRIPTOR_BY_ID);
        try {
            api.putShellDescriptorById(IdEncoder.encode(descriptor.getId()), descriptor);
        } catch (NotFoundException e) {
            throw new ShellDescriptorNotFoundException(descriptor.getId(), e);
        }
    }

    /**
     * Creates the shell descriptor with POST, or replaces it with PUT if it already exists (409). Works with
     * V3.0 servers. Requires SSP-001 (V3.0+).
     *
     * <p>The two paths return different things: after a successful POST the result is the server's
     * representation of the descriptor; after the PUT fallback it is the given {@code descriptor} itself,
     * because PUT answers 204 without a body.
     *
     * @param descriptor the descriptor to create or replace
     * @return the server's representation (POST path) or {@code descriptor} (PUT path)
     * @throws ShellDescriptorNotFoundException        if the PUT fallback answers 404, e.g. because the
     *                                                 descriptor was deleted concurrently
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on other HTTP or transport errors
     */
    public AssetAdministrationShellDescriptor upsertShellDescriptor(AssetAdministrationShellDescriptor descriptor) {
        Objects.requireNonNull(descriptor, "descriptor");
        require(POST_SHELL_DESCRIPTOR);
        require(PUT_SHELL_DESCRIPTOR_BY_ID);
        try {
            return api.postShellDescriptor(descriptor);
        } catch (ConflictException e) {
            putShellDescriptor(descriptor);
            return descriptor;
        }
    }

    /**
     * Deletes a shell descriptor together with its nested submodel descriptors. Requires SSP-001 (V3.0+).
     *
     * @param aasId raw (not encoded) id of the shell
     * @throws ShellDescriptorNotFoundException        on 404
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on other HTTP or transport errors
     */
    public void deleteShellDescriptor(String aasId) {
        Objects.requireNonNull(aasId, "aasId");
        require(DELETE_SHELL_DESCRIPTOR_BY_ID);
        try {
            api.deleteShellDescriptorById(IdEncoder.encode(aasId));
        } catch (NotFoundException e) {
            throw new ShellDescriptorNotFoundException(aasId, e);
        }
    }

    // --- Submodel descriptors of a shell: read ----------------------------------------------------

    /**
     * Returns one page of the submodel descriptors of a shell. Requires SSP-001 or SSP-002 (V3.0+).
     *
     * @param aasId       raw (not encoded) id of the shell
     * @param pageRequest page size and cursor; use {@link PageRequest#unpaged()} for server defaults
     * @return the page, including the cursor of the next page if there is one
     * @throws ShellDescriptorNotFoundException        if the registry has no descriptor for this shell
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on other HTTP or transport errors
     */
    public Page<SubmodelDescriptor> getAllSubmodelDescriptors(String aasId, PageRequest pageRequest) {
        Objects.requireNonNull(aasId, "aasId");
        Objects.requireNonNull(pageRequest, "pageRequest");
        require(GET_ALL_SUBMODEL_DESCRIPTORS);
        try {
            return api.getAllSubmodelDescriptors(IdEncoder.encode(aasId), pageRequest.limit(), pageRequest.cursor())
                    .toPage();
        } catch (NotFoundException e) {
            throw new ShellDescriptorNotFoundException(aasId, e);
        }
    }

    /**
     * Lazily streams all submodel descriptors of a shell using the server's default page size. Requires SSP-001
     * or SSP-002 (V3.0+).
     *
     * @param aasId raw (not encoded) id of the shell
     * @return the stream of the shell's submodel descriptors
     * @throws ShellDescriptorNotFoundException        (from the terminal operation) if the shell has no descriptor
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      (from the terminal operation) on HTTP or transport errors
     */
    public Stream<SubmodelDescriptor> streamAllSubmodelDescriptors(String aasId) {
        Objects.requireNonNull(aasId, "aasId");
        require(GET_ALL_SUBMODEL_DESCRIPTORS);
        return Pages.streamAll(PageRequest.unpaged(), page -> getAllSubmodelDescriptors(aasId, page));
    }

    /**
     * Lazily streams all submodel descriptors of a shell, fetching {@code pageSize} per request. Requires SSP-001
     * or SSP-002 (V3.0+).
     *
     * @param aasId    raw (not encoded) id of the shell
     * @param pageSize number of descriptors requested per page
     * @return the stream of the shell's submodel descriptors
     * @throws ShellDescriptorNotFoundException        (from the terminal operation) if the shell has no descriptor
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      (from the terminal operation) on HTTP or transport errors
     */
    public Stream<SubmodelDescriptor> streamAllSubmodelDescriptors(String aasId, int pageSize) {
        Objects.requireNonNull(aasId, "aasId");
        require(GET_ALL_SUBMODEL_DESCRIPTORS);
        return Pages.streamAll(PageRequest.of(pageSize), page -> getAllSubmodelDescriptors(aasId, page));
    }

    /**
     * Returns one submodel descriptor of a shell. Requires SSP-001 or SSP-002 (V3.0+).
     *
     * @param aasId      raw (not encoded) id of the shell
     * @param submodelId raw (not encoded) id of the submodel
     * @return the descriptor
     * @throws ShellSubmodelDescriptorNotFoundException if the shell or its submodel descriptor does not exist
     * @throws OperationNotSupportedByProfileException  if the active profile does not support this operation
     * @throws AasClientException                       on other HTTP or transport errors
     */
    public SubmodelDescriptor getSubmodelDescriptor(String aasId, String submodelId) {
        Objects.requireNonNull(aasId, "aasId");
        Objects.requireNonNull(submodelId, "submodelId");
        require(GET_SUBMODEL_DESCRIPTOR_BY_ID);
        try {
            return api.getSubmodelDescriptorById(IdEncoder.encode(aasId), IdEncoder.encode(submodelId));
        } catch (NotFoundException e) {
            throw new ShellSubmodelDescriptorNotFoundException(aasId, submodelId, e);
        }
    }

    /**
     * Like {@link #getSubmodelDescriptor(String, String)}, but returns empty on 404. Other errors are thrown.
     * Requires SSP-001 or SSP-002 (V3.0+).
     *
     * @param aasId      raw (not encoded) id of the shell
     * @param submodelId raw (not encoded) id of the submodel
     * @return the descriptor, or empty if the registry answered 404
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on HTTP errors other than 404, or transport errors
     */
    public Optional<SubmodelDescriptor> findSubmodelDescriptor(String aasId, String submodelId) {
        Objects.requireNonNull(aasId, "aasId");
        Objects.requireNonNull(submodelId, "submodelId");
        try {
            return Optional.of(getSubmodelDescriptor(aasId, submodelId));
        } catch (ShellSubmodelDescriptorNotFoundException e) {
            return Optional.empty();
        }
    }

    // --- Submodel descriptors of a shell: write ---------------------------------------------------

    /**
     * Adds a submodel descriptor to a shell descriptor. Requires SSP-001 (V3.0+).
     *
     * @param aasId      raw (not encoded) id of the shell
     * @param descriptor the submodel descriptor to create
     * @return the descriptor as represented by the server
     * @throws ShellDescriptorNotFoundException        if the registry has no descriptor for this shell
     * @throws ConflictException                       if the shell already has a submodel descriptor with this id
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on other HTTP or transport errors
     */
    public SubmodelDescriptor postSubmodelDescriptor(String aasId, SubmodelDescriptor descriptor) {
        Objects.requireNonNull(aasId, "aasId");
        Objects.requireNonNull(descriptor, "descriptor");
        require(POST_SUBMODEL_DESCRIPTOR);
        try {
            return api.postSubmodelDescriptor(IdEncoder.encode(aasId), descriptor);
        } catch (NotFoundException e) {
            throw new ShellDescriptorNotFoundException(aasId, e);
        }
    }

    /**
     * Replaces the submodel descriptor with the id of {@code descriptor} in a shell descriptor. V3.1+ servers
     * create it if missing; V3.0 servers answer 404. Requires SSP-001 (V3.0+).
     *
     * @param aasId      raw (not encoded) id of the shell
     * @param descriptor the new submodel descriptor; its id selects the descriptor to replace
     * @throws ShellSubmodelDescriptorNotFoundException on 404 (shell or submodel descriptor missing)
     * @throws OperationNotSupportedByProfileException  if the active profile does not support this operation
     * @throws AasClientException                       on other HTTP or transport errors
     */
    public void putSubmodelDescriptor(String aasId, SubmodelDescriptor descriptor) {
        Objects.requireNonNull(aasId, "aasId");
        Objects.requireNonNull(descriptor, "descriptor");
        require(PUT_SUBMODEL_DESCRIPTOR_BY_ID);
        try {
            api.putSubmodelDescriptorById(IdEncoder.encode(aasId), IdEncoder.encode(descriptor.getId()), descriptor);
        } catch (NotFoundException e) {
            throw new ShellSubmodelDescriptorNotFoundException(aasId, descriptor.getId(), e);
        }
    }

    /**
     * Adds the submodel descriptor to the shell with POST, or replaces it with PUT if it already exists (409).
     * Works with V3.0 servers. Requires SSP-001 (V3.0+).
     *
     * <p>After a successful POST the result is the server's representation; after the PUT fallback it is the
     * given {@code descriptor} itself, because PUT answers 204 without a body.
     *
     * @param aasId      raw (not encoded) id of the shell
     * @param descriptor the submodel descriptor to create or replace
     * @return the server's representation (POST path) or {@code descriptor} (PUT path)
     * @throws ShellDescriptorNotFoundException         if the shell has no descriptor (POST answered 404)
     * @throws ShellSubmodelDescriptorNotFoundException if the PUT fallback answers 404, e.g. after a concurrent delete
     * @throws OperationNotSupportedByProfileException  if the active profile does not support this operation
     * @throws AasClientException                       on other HTTP or transport errors
     */
    public SubmodelDescriptor upsertSubmodelDescriptor(String aasId, SubmodelDescriptor descriptor) {
        Objects.requireNonNull(aasId, "aasId");
        Objects.requireNonNull(descriptor, "descriptor");
        require(POST_SUBMODEL_DESCRIPTOR);
        require(PUT_SUBMODEL_DESCRIPTOR_BY_ID);
        try {
            return postSubmodelDescriptor(aasId, descriptor);
        } catch (ConflictException e) {
            putSubmodelDescriptor(aasId, descriptor);
            return descriptor;
        }
    }

    /**
     * Removes a submodel descriptor from a shell descriptor. Requires SSP-001 (V3.0+).
     *
     * @param aasId      raw (not encoded) id of the shell
     * @param submodelId raw (not encoded) id of the submodel
     * @throws ShellSubmodelDescriptorNotFoundException on 404 (shell or submodel descriptor missing)
     * @throws OperationNotSupportedByProfileException  if the active profile does not support this operation
     * @throws AasClientException                       on other HTTP or transport errors
     */
    public void deleteSubmodelDescriptor(String aasId, String submodelId) {
        Objects.requireNonNull(aasId, "aasId");
        Objects.requireNonNull(submodelId, "submodelId");
        require(DELETE_SUBMODEL_DESCRIPTOR_BY_ID);
        try {
            api.deleteSubmodelDescriptorById(IdEncoder.encode(aasId), IdEncoder.encode(submodelId));
        } catch (NotFoundException e) {
            throw new ShellSubmodelDescriptorNotFoundException(aasId, submodelId, e);
        }
    }

    // --- Recent changes (SSP-001, V3.2) -----------------------------------------------------------

    /**
     * Returns one page of the shell descriptors changed recently ({@code GET /shell-descriptors/$recent-changes}).
     * Requires SSP-001, V3.2+.
     *
     * @param filter      asset kind, asset type, asset ids and time bounds; {@link RecentChangesFilter#none()} for all
     * @param pageRequest page size and cursor; use {@link PageRequest#unpaged()} for server defaults
     * @return the page, including the cursor of the next page if there is one
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on HTTP or transport errors
     */
    public Page<AssetAdministrationShellDescriptor> getRecentlyChangedShellDescriptors(RecentChangesFilter filter,
                                                                                       PageRequest pageRequest) {
        Objects.requireNonNull(filter, "filter");
        Objects.requireNonNull(pageRequest, "pageRequest");
        require(GET_RECENTLY_CHANGED_SHELL_DESCRIPTORS);
        return api.getRecentlyChangedShellDescriptors(assetKindParam(filter.assetKind()),
                assetTypeParam(filter.assetType()), assetIdsParam(filter.assetIds()),
                instantParam(filter.createdFrom()), instantParam(filter.updatedFrom()),
                pageRequest.limit(), pageRequest.cursor()).toPage();
    }

    /**
     * Lazily streams all recently changed shell descriptors that match {@code filter}, using the server's default
     * page size. Requires SSP-001, V3.2+.
     *
     * @param filter asset kind, asset type, asset ids and time bounds
     * @return the stream of matching descriptors
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      (from the terminal operation) on HTTP or transport errors
     */
    public Stream<AssetAdministrationShellDescriptor> streamAllRecentlyChangedShellDescriptors(
            RecentChangesFilter filter) {
        Objects.requireNonNull(filter, "filter");
        require(GET_RECENTLY_CHANGED_SHELL_DESCRIPTORS);
        return Pages.streamAll(PageRequest.unpaged(), page -> getRecentlyChangedShellDescriptors(filter, page));
    }

    /**
     * Lazily streams all recently changed shell descriptors that match {@code filter}, fetching {@code pageSize}
     * per request. Requires SSP-001, V3.2+.
     *
     * @param filter   asset kind, asset type, asset ids and time bounds
     * @param pageSize number of descriptors requested per page
     * @return the stream of matching descriptors
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      (from the terminal operation) on HTTP or transport errors
     */
    public Stream<AssetAdministrationShellDescriptor> streamAllRecentlyChangedShellDescriptors(
            RecentChangesFilter filter, int pageSize) {
        Objects.requireNonNull(filter, "filter");
        require(GET_RECENTLY_CHANGED_SHELL_DESCRIPTORS);
        return Pages.streamAll(PageRequest.of(pageSize), page -> getRecentlyChangedShellDescriptors(filter, page));
    }

    // --- Query (SSP-004, V3.1+) -------------------------------------------------------------------

    /**
     * Queries shell descriptors with an AAS query. Requires SSP-004, V3.1+.
     *
     * @param query       the query to run
     * @param pageRequest page size and cursor; use {@link PageRequest#unpaged()} for server defaults
     * @return one page of results, which may contain descriptors or only identifiers
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on HTTP or transport errors
     */
    public QueryPage<AssetAdministrationShellDescriptor> queryShellDescriptors(AasQuery query, PageRequest pageRequest) {
        Objects.requireNonNull(query, "query");
        Objects.requireNonNull(pageRequest, "pageRequest");
        require(QUERY_SHELL_DESCRIPTORS);
        return api.queryShellDescriptors(pageRequest.limit(), pageRequest.cursor(), query)
                .toQueryPage(AssetAdministrationShellDescriptor.class);
    }

    // --- Bulk (SSP-003, V3.1+) --------------------------------------------------------------------

    /**
     * Starts creating several shell descriptors asynchronously. Returns after the server's 202 response, before
     * the work is done; track it with {@link #getBulkStatus} or {@link #awaitBulkResult}. Requires SSP-003, V3.1+.
     *
     * @param descriptors the descriptors to create
     * @return the handle of the asynchronous operation
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on HTTP errors or if the response carries no handle
     */
    public AsyncHandle postShellDescriptorsBulk(List<AssetAdministrationShellDescriptor> descriptors) {
        Objects.requireNonNull(descriptors, "descriptors");
        require(POST_BULK_SHELL_DESCRIPTORS);
        return AsyncResponses.toHandle("AasRegistry#postBulk", bulkApi.postBulkShellDescriptors(descriptors));
    }

    /**
     * Starts replacing (or creating) several shell descriptors asynchronously. Returns after the server's 202
     * response; track it with {@link #getBulkStatus} or {@link #awaitBulkResult}. Requires SSP-003, V3.1+.
     *
     * @param descriptors the descriptors to put
     * @return the handle of the asynchronous operation
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on HTTP errors or if the response carries no handle
     */
    public AsyncHandle putShellDescriptorsBulk(List<AssetAdministrationShellDescriptor> descriptors) {
        Objects.requireNonNull(descriptors, "descriptors");
        require(PUT_BULK_SHELL_DESCRIPTORS);
        return AsyncResponses.toHandle("AasRegistry#putBulk", bulkApi.putBulkShellDescriptors(descriptors));
    }

    /**
     * Starts deleting several shell descriptors asynchronously. Returns after the server's 202 response; track it
     * with {@link #getBulkStatus} or {@link #awaitBulkResult}. Requires SSP-003, V3.1+.
     *
     * @param aasIds raw (not encoded) identifiers of the shells
     * @return the handle of the asynchronous operation
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on HTTP errors or if the response carries no handle
     */
    public AsyncHandle deleteShellDescriptorsBulk(List<String> aasIds) {
        Objects.requireNonNull(aasIds, "aasIds");
        require(DELETE_BULK_SHELL_DESCRIPTORS);
        return AsyncResponses.toHandle("AasRegistry#deleteBulk", bulkApi.deleteBulkShellDescriptors(aasIds));
    }

    /**
     * Returns the status of an asynchronous bulk operation. Requires SSP-003, V3.1+.
     *
     * @param handle the handle returned by a bulk method
     * @return the current status (running or finished)
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on HTTP or transport errors
     */
    public AsyncStatus getBulkStatus(AsyncHandle handle) {
        Objects.requireNonNull(handle, "handle");
        require(GET_BULK_ASYNC_STATUS);
        return AsyncResponses.toStatus("AasRegistry#bulkStatus", bulkApi.getBulkAsyncStatus(handle.handleId()));
    }

    /**
     * Returns the result of a finished asynchronous bulk operation. Requires SSP-003, V3.1+.
     *
     * @param handle the handle returned by a bulk method
     * @return the result; a failed bulk operation is reported in the result, not thrown
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on HTTP or transport errors
     */
    public BulkResult getBulkResult(AsyncHandle handle) {
        Objects.requireNonNull(handle, "handle");
        require(GET_BULK_ASYNC_RESULT);
        return AsyncResponses.toBulkResult("AasRegistry#bulkResult", bulkApi.getBulkAsyncResult(handle.handleId()));
    }

    /**
     * Polls the status until the bulk operation has finished, then returns the result. Requires SSP-003, V3.1+;
     * the profile is checked before the first request.
     *
     * @param handle       the handle returned by a bulk method
     * @param timeout      maximum time to wait for the operation to finish
     * @param pollInterval time between status requests
     * @return the result of the finished operation
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on HTTP or transport errors
     * @throws AsyncTimeoutException                   if the operation has not finished within {@code timeout}
     */
    public BulkResult awaitBulkResult(AsyncHandle handle, Duration timeout, Duration pollInterval) {
        Objects.requireNonNull(handle, "handle");
        Objects.requireNonNull(timeout, "timeout");
        Objects.requireNonNull(pollInterval, "pollInterval");
        require(GET_BULK_ASYNC_STATUS);
        require(GET_BULK_ASYNC_RESULT);
        return AsyncResponses.await(() -> getBulkStatus(handle), () -> getBulkResult(handle), timeout, pollInterval);
    }

    // --- Parameter encoding -----------------------------------------------------------------------

    /** Spec spelling of the asset kind ({@code Instance}, {@code Type}, {@code NotApplicable}). */
    private static String assetKindParam(AssetKind assetKind) {
        return assetKind == null ? null : AasJson.mapper().convertValue(assetKind, String.class);
    }

    private static String assetTypeParam(String assetType) {
        return assetType == null ? null : IdEncoder.encode(assetType);
    }

    /** {@code null} for an empty list: Feign would otherwise send a dangling {@code assetIds} parameter. */
    private static List<String> assetIdsParam(List<SpecificAssetId> assetIds) {
        return assetIds.isEmpty() ? null : assetIds.stream().map(IdEncoder::encodeSpecificAssetId).toList();
    }

    private static String instantParam(Instant instant) {
        return instant == null ? null : instant.toString();
    }

    // --- Builder ----------------------------------------------------------------------------------

    /**
     * Builder for {@link AasRegistryClient}. Configure the profile, API version, authentication and HTTP
     * options through the inherited methods, then call {@link #build()}.
     */
    public static final class Builder
            extends AbstractAasClientBuilder<AasRegistryProfile, Builder, AasRegistryClient> {

        private Builder(String baseUrl) {
            super(baseUrl);
        }

        @Override
        protected Builder self() {
            return this;
        }

        /** Creates the client; with {@code detectProfile()} configured, this queries {@code /description}. */
        @Override
        public AasRegistryClient build() {
            return new AasRegistryClient(config());
        }
    }
}
```

- [ ] **Step 8: Run the test to verify it passes**

Run: `mvn -pl aas.clients.shell-registry -am test -Dtest=AasRegistryClientRequestTest -Dsurefire.failIfNoSpecifiedTests=false -Dgpg.skip=true 2>&1 | grep -E 'Tests run:|FAIL|ERROR|BUILD' | tail -15`
Expected: 22 tests pass.

- [ ] **Step 9: Commit**

```bash
git add aas.clients.shell-registry/src
git commit -m "feat(shell-registry-client): Add AAS Registry client with shell and submodel descriptors, query and bulk"
```

---

### Task 5: Nested submodel descriptor contract tests

**Files:**
- Test: `aas.clients.shell-registry/src/test/java/org/eclipse/slm/aas/clients/shellregistry/AasRegistryClientSubmodelDescriptorTest.java`

- [ ] **Step 1: Write the tests**

```java
package org.eclipse.slm.aas.clients.shellregistry;

import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import org.eclipse.digitaltwin.aas4j.v3.model.SubmodelDescriptor;
import org.eclipse.slm.aas.clients.core.error.ConflictException;
import org.eclipse.slm.aas.clients.core.error.ServerErrorException;
import org.eclipse.slm.aas.clients.core.paging.PageRequest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import static com.github.tomakehurst.wiremock.client.WireMock.*;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.eclipse.slm.aas.clients.shellregistry.Descriptors.submodel;
import static org.eclipse.slm.aas.clients.shellregistry.Descriptors.submodelJson;

class AasRegistryClientSubmodelDescriptorTest {

    @RegisterExtension
    static WireMockExtension wm = WireMockExtension.newInstance().options(wireMockConfig().dynamicPort()).build();

    // Base64URL("urn:x:aas:1") and Base64URL("urn:x:sm:1") without padding
    private static final String AAS = "dXJuOng6YWFzOjE";
    private static final String SM = "dXJuOng6c206MQ";
    private static final String LIST_PATH = "/shell-descriptors/" + AAS + "/submodel-descriptors";
    private static final String ITEM_PATH = LIST_PATH + "/" + SM;

    private AasRegistryClient client;

    @BeforeEach
    void setUp() {
        client = AasRegistryClient.builder(wm.baseUrl()).build();
    }

    @Test
    void getAllEncodesShellIdAndSendsPaging() {
        wm.stubFor(get(urlPathEqualTo(LIST_PATH)).willReturn(okJson(
                "{\"paging_metadata\":{\"cursor\":\"next==\"},\"result\":[" + submodelJson("urn:x:sm:1", "s1") + "]}")));

        var page = client.getAllSubmodelDescriptors("urn:x:aas:1", new PageRequest(2, "abc=="));

        assertThat(page.items()).extracting(SubmodelDescriptor::getId).containsExactly("urn:x:sm:1");
        assertThat(page.nextCursor()).contains("next==");
        wm.verify(getRequestedFor(urlPathEqualTo(LIST_PATH))
                .withQueryParam("limit", equalTo("2"))
                .withQueryParam("cursor", equalTo("abc==")));
    }

    @Test
    void getAllOfUnknownShellIsShellNotFound() {
        wm.stubFor(get(urlPathEqualTo(LIST_PATH)).willReturn(aResponse().withStatus(404)
                .withHeader("Content-Type", "application/json")
                .withBody("{\"messages\":[{\"code\":\"404\",\"text\":\"AasDescriptor 'urn:x:aas:1' not found.\"}]}")));

        assertThatThrownBy(() -> client.getAllSubmodelDescriptors("urn:x:aas:1", PageRequest.unpaged()))
                .isInstanceOfSatisfying(ShellDescriptorNotFoundException.class, e -> {
                    assertThat(e.getAasId()).isEqualTo("urn:x:aas:1");
                    assertThat(e.getMessages()).extracting("text")
                            .containsExactly("AasDescriptor 'urn:x:aas:1' not found.");
                });
    }

    @Test
    void streamAllFollowsCursor() {
        wm.stubFor(get(urlPathEqualTo(LIST_PATH)).withQueryParam("cursor", absent())
                .willReturn(okJson("{\"paging_metadata\":{\"cursor\":\"c1\"},\"result\":["
                        + submodelJson("urn:x:sm:1", "s1") + "]}")));
        wm.stubFor(get(urlPathEqualTo(LIST_PATH)).withQueryParam("cursor", equalTo("c1"))
                .willReturn(okJson("{\"paging_metadata\":{},\"result\":[" + submodelJson("urn:x:sm:2", "s2") + "]}")));

        var stream = client.streamAllSubmodelDescriptors("urn:x:aas:1", 1).map(SubmodelDescriptor::getId);
        wm.verify(0, getRequestedFor(urlPathEqualTo(LIST_PATH)));

        assertThat(stream).containsExactly("urn:x:sm:1", "urn:x:sm:2");
        wm.verify(2, getRequestedFor(urlPathEqualTo(LIST_PATH)).withQueryParam("limit", equalTo("1")));
    }

    @Test
    void streamAllWithServerDefaultPageSizeSendsNoLimit() {
        wm.stubFor(get(urlPathEqualTo(LIST_PATH))
                .willReturn(okJson("{\"paging_metadata\":{},\"result\":[" + submodelJson("urn:x:sm:1", "s1") + "]}")));

        assertThat(client.streamAllSubmodelDescriptors("urn:x:aas:1").map(SubmodelDescriptor::getId))
                .containsExactly("urn:x:sm:1");
        wm.verify(getRequestedFor(urlEqualTo(LIST_PATH)));
    }

    @Test
    void getByIdEncodesBothIdentifiers() {
        wm.stubFor(get(ITEM_PATH).willReturn(okJson(submodelJson("urn:x:sm:1", "s1"))));

        assertThat(client.getSubmodelDescriptor("urn:x:aas:1", "urn:x:sm:1").getIdShort()).isEqualTo("s1");
        assertThat(client.findSubmodelDescriptor("urn:x:aas:1", "urn:x:sm:1"))
                .map(SubmodelDescriptor::getId).contains("urn:x:sm:1");
        wm.verify(2, getRequestedFor(urlEqualTo(ITEM_PATH)));
    }

    @Test
    void getByIdTranslatesNotFoundAndFindReturnsEmpty() {
        wm.stubFor(get(ITEM_PATH).willReturn(aResponse().withStatus(404)
                .withHeader("Content-Type", "application/json")
                .withBody("{\"messages\":[{\"code\":\"404\","
                        + "\"text\":\"Submodel 'urn:x:sm:1' not found for descriptor 'urn:x:aas:1'.\"}]}")));

        assertThatThrownBy(() -> client.getSubmodelDescriptor("urn:x:aas:1", "urn:x:sm:1"))
                .isInstanceOfSatisfying(ShellSubmodelDescriptorNotFoundException.class, e -> {
                    assertThat(e.getAasId()).isEqualTo("urn:x:aas:1");
                    assertThat(e.getSubmodelId()).isEqualTo("urn:x:sm:1");
                    assertThat(e.getStatus()).isEqualTo(404);
                    assertThat(e.getMessages()).extracting("text")
                            .containsExactly("Submodel 'urn:x:sm:1' not found for descriptor 'urn:x:aas:1'.");
                });
        assertThat(client.findSubmodelDescriptor("urn:x:aas:1", "urn:x:sm:1")).isEmpty();
    }

    @Test
    void findPropagatesServerError() {
        wm.stubFor(get(ITEM_PATH).willReturn(serverError()));

        assertThatThrownBy(() -> client.findSubmodelDescriptor("urn:x:aas:1", "urn:x:sm:1"))
                .isInstanceOf(ServerErrorException.class);
    }

    @Test
    void postSendsDescriptorToShell() {
        wm.stubFor(post(LIST_PATH).willReturn(aResponse().withStatus(201)
                .withHeader("Content-Type", "application/json").withBody(submodelJson("urn:x:sm:1", "s1"))));

        var created = client.postSubmodelDescriptor("urn:x:aas:1", submodel("urn:x:sm:1", "s1"));

        assertThat(created.getId()).isEqualTo("urn:x:sm:1");
        wm.verify(postRequestedFor(urlEqualTo(LIST_PATH))
                .withHeader("Content-Type", containing("application/json"))
                .withRequestBody(matchingJsonPath("$.id", equalTo("urn:x:sm:1")))
                .withRequestBody(matchingJsonPath("$.endpoints[0].protocolInformation.href",
                        equalTo("http://localhost/submodels/s1"))));
    }

    @Test
    void postToUnknownShellIsShellNotFound() {
        wm.stubFor(post(LIST_PATH).willReturn(notFound()));

        assertThatThrownBy(() -> client.postSubmodelDescriptor("urn:x:aas:1", submodel("urn:x:sm:1", "s1")))
                .isInstanceOfSatisfying(ShellDescriptorNotFoundException.class,
                        e -> assertThat(e.getAasId()).isEqualTo("urn:x:aas:1"));
    }

    @Test
    void postConflictIsThrown() {
        wm.stubFor(post(LIST_PATH).willReturn(aResponse().withStatus(409)));

        assertThatThrownBy(() -> client.postSubmodelDescriptor("urn:x:aas:1", submodel("urn:x:sm:1", "s1")))
                .isInstanceOf(ConflictException.class);
    }

    @Test
    void putUsesEncodedIdsAndTranslatesNotFound() {
        wm.stubFor(put(ITEM_PATH).willReturn(noContent()));

        client.putSubmodelDescriptor("urn:x:aas:1", submodel("urn:x:sm:1", "updated"));

        wm.verify(putRequestedFor(urlEqualTo(ITEM_PATH))
                .withHeader("Content-Type", containing("application/json"))
                .withRequestBody(matchingJsonPath("$.idShort", equalTo("updated"))));

        wm.stubFor(put(ITEM_PATH).willReturn(notFound()));
        assertThatThrownBy(() -> client.putSubmodelDescriptor("urn:x:aas:1", submodel("urn:x:sm:1", "updated")))
                .isInstanceOfSatisfying(ShellSubmodelDescriptorNotFoundException.class, e -> {
                    assertThat(e.getAasId()).isEqualTo("urn:x:aas:1");
                    assertThat(e.getSubmodelId()).isEqualTo("urn:x:sm:1");
                });
    }

    @Test
    void upsertPostsThenPutsOnConflict() {
        wm.stubFor(post(LIST_PATH).willReturn(aResponse().withStatus(409)));
        wm.stubFor(put(ITEM_PATH).willReturn(noContent()));

        var result = client.upsertSubmodelDescriptor("urn:x:aas:1", submodel("urn:x:sm:1", "s1"));

        assertThat(result.getId()).isEqualTo("urn:x:sm:1");
        wm.verify(postRequestedFor(urlEqualTo(LIST_PATH)));
        wm.verify(putRequestedFor(urlEqualTo(ITEM_PATH)).withRequestBody(matchingJsonPath("$.idShort", equalTo("s1"))));
    }

    @Test
    void upsertTranslatesNotFoundOfPutAfterConflict() {
        wm.stubFor(post(LIST_PATH).willReturn(aResponse().withStatus(409)));
        wm.stubFor(put(ITEM_PATH).willReturn(notFound()));

        assertThatThrownBy(() -> client.upsertSubmodelDescriptor("urn:x:aas:1", submodel("urn:x:sm:1", "s1")))
                .isInstanceOf(ShellSubmodelDescriptorNotFoundException.class);
    }

    @Test
    void upsertOfUnknownShellIsShellNotFoundWithoutPut() {
        wm.stubFor(post(LIST_PATH).willReturn(notFound()));

        assertThatThrownBy(() -> client.upsertSubmodelDescriptor("urn:x:aas:1", submodel("urn:x:sm:1", "s1")))
                .isInstanceOf(ShellDescriptorNotFoundException.class);
        wm.verify(0, putRequestedFor(anyUrl()));
    }

    @Test
    void deleteUsesEncodedIdsAndTranslatesNotFound() {
        wm.stubFor(delete(ITEM_PATH).willReturn(noContent()));
        client.deleteSubmodelDescriptor("urn:x:aas:1", "urn:x:sm:1");
        wm.verify(deleteRequestedFor(urlEqualTo(ITEM_PATH)));

        wm.stubFor(delete(ITEM_PATH).willReturn(notFound()));
        assertThatThrownBy(() -> client.deleteSubmodelDescriptor("urn:x:aas:1", "urn:x:sm:1"))
                .isInstanceOf(ShellSubmodelDescriptorNotFoundException.class);
    }

    @Test
    void nullArgumentsAreRejectedBeforeAnyRequest() {
        var descriptor = submodel("urn:x:sm:1", "s1");
        assertThatThrownBy(() -> client.getAllSubmodelDescriptors(null, PageRequest.unpaged()))
                .isInstanceOf(NullPointerException.class).hasMessage("aasId");
        assertThatThrownBy(() -> client.getAllSubmodelDescriptors("urn:x:aas:1", null))
                .isInstanceOf(NullPointerException.class).hasMessage("pageRequest");
        assertThatThrownBy(() -> client.streamAllSubmodelDescriptors(null))
                .isInstanceOf(NullPointerException.class).hasMessage("aasId");
        assertThatThrownBy(() -> client.streamAllSubmodelDescriptors(null, 10))
                .isInstanceOf(NullPointerException.class).hasMessage("aasId");
        assertThatThrownBy(() -> client.getSubmodelDescriptor(null, "urn:x:sm:1"))
                .isInstanceOf(NullPointerException.class).hasMessage("aasId");
        assertThatThrownBy(() -> client.getSubmodelDescriptor("urn:x:aas:1", null))
                .isInstanceOf(NullPointerException.class).hasMessage("submodelId");
        assertThatThrownBy(() -> client.findSubmodelDescriptor("urn:x:aas:1", null))
                .isInstanceOf(NullPointerException.class).hasMessage("submodelId");
        assertThatThrownBy(() -> client.postSubmodelDescriptor(null, descriptor))
                .isInstanceOf(NullPointerException.class).hasMessage("aasId");
        assertThatThrownBy(() -> client.postSubmodelDescriptor("urn:x:aas:1", null))
                .isInstanceOf(NullPointerException.class).hasMessage("descriptor");
        assertThatThrownBy(() -> client.putSubmodelDescriptor("urn:x:aas:1", null))
                .isInstanceOf(NullPointerException.class).hasMessage("descriptor");
        assertThatThrownBy(() -> client.upsertSubmodelDescriptor(null, descriptor))
                .isInstanceOf(NullPointerException.class).hasMessage("aasId");
        assertThatThrownBy(() -> client.deleteSubmodelDescriptor("urn:x:aas:1", null))
                .isInstanceOf(NullPointerException.class).hasMessage("submodelId");
        wm.verify(0, anyRequestedFor(anyUrl()));
    }
}
```

- [ ] **Step 2: Run the tests**

Run: `mvn -pl aas.clients.shell-registry -am test -Dtest=AasRegistryClientSubmodelDescriptorTest -Dsurefire.failIfNoSpecifiedTests=false -Dgpg.skip=true 2>&1 | grep -E 'Tests run:|FAIL|ERROR|BUILD' | tail -15`
Expected: 16 tests pass. These tests pass right away because Task 4 wrote the whole client; a failure means the client deviates from this plan, so fix the client, not the test.

- [ ] **Step 3: Commit**

```bash
git add aas.clients.shell-registry/src/test
git commit -m "test(shell-registry-client): Cover nested submodel descriptor endpoints"
```

---

### Task 6: Profile enforcement and detection tests

**Files:**
- Test: `aas.clients.shell-registry/src/test/java/org/eclipse/slm/aas/clients/shellregistry/AasRegistryClientProfileTest.java`

- [ ] **Step 1: Write the tests**

```java
package org.eclipse.slm.aas.clients.shellregistry;

import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import org.eclipse.slm.aas.clients.core.async.AsyncHandle;
import org.eclipse.slm.aas.clients.core.paging.PageRequest;
import org.eclipse.slm.aas.clients.core.profile.OperationNotSupportedByProfileException;
import org.eclipse.slm.aas.clients.core.query.AasQuery;
import org.eclipse.slm.aas.clients.core.version.ApiVersion;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import java.time.Duration;
import java.util.List;

import static com.github.tomakehurst.wiremock.client.WireMock.*;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.eclipse.slm.aas.clients.shellregistry.Descriptors.shell;
import static org.eclipse.slm.aas.clients.shellregistry.Descriptors.submodel;

class AasRegistryClientProfileTest {

    @RegisterExtension
    static WireMockExtension wm = WireMockExtension.newInstance().options(wireMockConfig().dynamicPort()).build();

    private static final AasQuery QUERY = AasQuery.parse("{\"$condition\":{\"$eq\":[{\"$strVal\":\"a\"},{\"$strVal\":\"a\"}]}}");

    @Test
    void readProfileRejectsWritesWithoutSendingRequests() {
        var client = AasRegistryClient.builder(wm.baseUrl()).profile(AasRegistryProfile.SSP_002_V3_1).build();
        var shell = shell("urn:x:aas:1", "a1");
        var submodel = submodel("urn:x:sm:1", "s1");

        assertThatThrownBy(() -> client.postShellDescriptor(shell)).isInstanceOf(OperationNotSupportedByProfileException.class);
        assertThatThrownBy(() -> client.putShellDescriptor(shell)).isInstanceOf(OperationNotSupportedByProfileException.class);
        assertThatThrownBy(() -> client.upsertShellDescriptor(shell)).isInstanceOf(OperationNotSupportedByProfileException.class);
        assertThatThrownBy(() -> client.deleteShellDescriptor("urn:x:aas:1"))
                .isInstanceOf(OperationNotSupportedByProfileException.class);
        assertThatThrownBy(() -> client.postSubmodelDescriptor("urn:x:aas:1", submodel))
                .isInstanceOf(OperationNotSupportedByProfileException.class);
        assertThatThrownBy(() -> client.putSubmodelDescriptor("urn:x:aas:1", submodel))
                .isInstanceOf(OperationNotSupportedByProfileException.class);
        assertThatThrownBy(() -> client.upsertSubmodelDescriptor("urn:x:aas:1", submodel))
                .isInstanceOf(OperationNotSupportedByProfileException.class);
        assertThatThrownBy(() -> client.deleteSubmodelDescriptor("urn:x:aas:1", "urn:x:sm:1"))
                .isInstanceOf(OperationNotSupportedByProfileException.class);
        assertThat(client.supports(AasRegistryOperation.GET_SHELL_DESCRIPTOR_BY_ID)).isTrue();
        assertThat(client.supports(AasRegistryOperation.GET_SUBMODEL_DESCRIPTOR_BY_ID)).isTrue();
        wm.verify(0, anyRequestedFor(anyUrl()));
    }

    @Test
    void minimalReadProfileRejectsNestedReadsWithoutSendingRequests() {
        var client = AasRegistryClient.builder(wm.baseUrl()).profile(AasRegistryProfile.SSP_005_V3_1).build();

        assertThatThrownBy(() -> client.getAllSubmodelDescriptors("urn:x:aas:1", PageRequest.unpaged()))
                .isInstanceOf(OperationNotSupportedByProfileException.class);
        assertThatThrownBy(() -> client.streamAllSubmodelDescriptors("urn:x:aas:1"))
                .isInstanceOf(OperationNotSupportedByProfileException.class);
        assertThatThrownBy(() -> client.getSubmodelDescriptor("urn:x:aas:1", "urn:x:sm:1"))
                .isInstanceOf(OperationNotSupportedByProfileException.class);
        assertThatThrownBy(() -> client.findSubmodelDescriptor("urn:x:aas:1", "urn:x:sm:1"))
                .isInstanceOf(OperationNotSupportedByProfileException.class);
        assertThat(client.supports(AasRegistryOperation.GET_ALL_SHELL_DESCRIPTORS)).isTrue();
        assertThat(client.supports(AasRegistryOperation.GET_SHELL_DESCRIPTOR_BY_ID)).isTrue();
        wm.verify(0, anyRequestedFor(anyUrl()));
    }

    @Test
    void readProfileRejectsBulkQueryAndRecentChangesWithoutSendingRequests() {
        var client = AasRegistryClient.builder(wm.baseUrl()).profile(AasRegistryProfile.SSP_002_V3_2).build();
        var handle = new AsyncHandle("aDE");
        var shells = List.of(shell("urn:x:aas:1", "a1"));

        assertThatThrownBy(() -> client.postShellDescriptorsBulk(shells))
                .isInstanceOf(OperationNotSupportedByProfileException.class);
        assertThatThrownBy(() -> client.putShellDescriptorsBulk(shells))
                .isInstanceOf(OperationNotSupportedByProfileException.class);
        assertThatThrownBy(() -> client.deleteShellDescriptorsBulk(List.of("urn:x:aas:1")))
                .isInstanceOf(OperationNotSupportedByProfileException.class);
        assertThatThrownBy(() -> client.getBulkStatus(handle)).isInstanceOf(OperationNotSupportedByProfileException.class);
        assertThatThrownBy(() -> client.getBulkResult(handle)).isInstanceOf(OperationNotSupportedByProfileException.class);
        assertThatThrownBy(() -> client.awaitBulkResult(handle, Duration.ofSeconds(1), Duration.ofMillis(10)))
                .isInstanceOf(OperationNotSupportedByProfileException.class);
        assertThatThrownBy(() -> client.queryShellDescriptors(QUERY, PageRequest.unpaged()))
                .isInstanceOf(OperationNotSupportedByProfileException.class);
        assertThatThrownBy(() -> client.getRecentlyChangedShellDescriptors(RecentChangesFilter.none(), PageRequest.unpaged()))
                .isInstanceOf(OperationNotSupportedByProfileException.class);
        assertThatThrownBy(() -> client.streamAllRecentlyChangedShellDescriptors(RecentChangesFilter.none()))
                .isInstanceOf(OperationNotSupportedByProfileException.class);
        wm.verify(0, anyRequestedFor(anyUrl()));
    }

    @Test
    void fullV32ProfileSupportsRecentChanges() {
        var client = AasRegistryClient.builder(wm.baseUrl()).profile(AasRegistryProfile.SSP_001_V3_2).build();

        assertThat(client.supports(AasRegistryOperation.GET_RECENTLY_CHANGED_SHELL_DESCRIPTORS)).isTrue();
        assertThat(client.supports(AasRegistryOperation.QUERY_SHELL_DESCRIPTORS)).isFalse();
    }

    @Test
    void v30RejectsQueryBulkAndRecentChangesEvenWithoutProfiles() {
        var client = AasRegistryClient.builder(wm.baseUrl()).apiVersion(ApiVersion.V3_0).build();

        assertThatThrownBy(() -> client.queryShellDescriptors(QUERY, PageRequest.unpaged()))
                .isInstanceOf(OperationNotSupportedByProfileException.class)
                .hasMessageContaining("requires V3.1");
        assertThatThrownBy(() -> client.deleteShellDescriptorsBulk(List.of("urn:x:aas:1")))
                .isInstanceOf(OperationNotSupportedByProfileException.class);
        assertThatThrownBy(() -> client.getRecentlyChangedShellDescriptors(RecentChangesFilter.none(), PageRequest.unpaged()))
                .isInstanceOf(OperationNotSupportedByProfileException.class)
                .hasMessageContaining("requires V3.2");
        wm.verify(0, anyRequestedFor(anyUrl()));
    }

    @Test
    void v31RejectsRecentChangesEvenWithoutProfiles() {
        var client = AasRegistryClient.builder(wm.baseUrl()).apiVersion(ApiVersion.V3_1).build();

        assertThatThrownBy(() -> client.streamAllRecentlyChangedShellDescriptors(RecentChangesFilter.none(), 10))
                .isInstanceOf(OperationNotSupportedByProfileException.class)
                .hasMessageContaining("requires V3.2");
        assertThat(client.supports(AasRegistryOperation.QUERY_SHELL_DESCRIPTORS)).isTrue();
        wm.verify(0, anyRequestedFor(anyUrl()));
    }

    @Test
    void detectsBasyxStyleDescription() {
        wm.stubFor(get("/description").willReturn(okJson("""
                {"profiles":["https://admin-shell.io/aas/API/3/0/AssetAdministrationShellRegistryServiceSpecification/SSP-001",
                "https://basyx.org/aas/API/3/0/BaSyxServiceSpecification/SSP-001"]}""")));

        var client = AasRegistryClient.builder(wm.baseUrl()).detectProfile().build();

        assertThat(client.activeProfiles().profiles()).containsExactly(AasRegistryProfile.SSP_001_V3_0);
        assertThat(client.apiVersion()).isEqualTo(ApiVersion.V3_0);
        assertThat(client.supports(AasRegistryOperation.POST_SUBMODEL_DESCRIPTOR)).isTrue();
        assertThat(client.supports(AasRegistryOperation.QUERY_SHELL_DESCRIPTORS)).isFalse();
    }

    @Test
    void detectsCombinedV32Profiles() {
        wm.stubFor(get("/description").willReturn(okJson("""
                {"profiles":["https://admin-shell.io/aas/API/3/2/AssetAdministrationShellRegistryServiceSpecification/SSP-002",
                "https://admin-shell.io/aas/API/3/2/AssetAdministrationShellRegistryServiceSpecification/SSP-004"]}""")));

        var client = AasRegistryClient.builder(wm.baseUrl()).detectProfile().build();

        assertThat(client.apiVersion()).isEqualTo(ApiVersion.V3_2);
        assertThat(client.activeProfiles().profiles())
                .containsExactlyInAnyOrder(AasRegistryProfile.SSP_002_V3_2, AasRegistryProfile.SSP_004_V3_2);
        assertThat(client.supports(AasRegistryOperation.QUERY_SHELL_DESCRIPTORS)).isTrue();
        assertThat(client.supports(AasRegistryOperation.GET_ALL_SUBMODEL_DESCRIPTORS)).isTrue();
        assertThat(client.supports(AasRegistryOperation.GET_RECENTLY_CHANGED_SHELL_DESCRIPTORS)).isFalse();
        assertThat(client.supports(AasRegistryOperation.POST_SHELL_DESCRIPTOR)).isFalse();
    }

    @Test
    void missingDescriptionFallsBackToAllowAll() {
        wm.stubFor(get("/description").willReturn(notFound()));

        var client = AasRegistryClient.builder(wm.baseUrl()).detectProfile().build();

        assertThat(client.activeProfiles().isUnrestricted()).isTrue();
        assertThat(client.supports(AasRegistryOperation.POST_SHELL_DESCRIPTOR)).isTrue();
    }
}
```

- [ ] **Step 2: Run the tests**

Run: `mvn -pl aas.clients.shell-registry -am test -Dtest=AasRegistryClientProfileTest -Dsurefire.failIfNoSpecifiedTests=false -Dgpg.skip=true 2>&1 | grep -E 'Tests run:|FAIL|ERROR|BUILD' | tail -15`
Expected: 9 tests pass. A failure means the client deviates from Task 4 (for example a `require` after the request, or a missing `require` in a `streamAll…` method); fix the client.

- [ ] **Step 3: Commit**

```bash
git add aas.clients.shell-registry/src/test
git commit -m "test(shell-registry-client): Cover profile enforcement and detection"
```

---

### Task 7: Query, bulk and recent-changes contract tests

BaSyx milestone-15 answers 500 for all three, so they are tested only against WireMock.

**Files:**
- Test: `aas.clients.shell-registry/src/test/java/org/eclipse/slm/aas/clients/shellregistry/AasRegistryClientQueryAndBulkTest.java`

- [ ] **Step 1: Write the tests**

```java
package org.eclipse.slm.aas.clients.shellregistry;

import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import org.eclipse.digitaltwin.aas4j.v3.model.AssetAdministrationShellDescriptor;
import org.eclipse.digitaltwin.aas4j.v3.model.AssetKind;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultSpecificAssetId;
import org.eclipse.slm.aas.clients.core.async.AsyncHandle;
import org.eclipse.slm.aas.clients.core.async.AsyncStatus;
import org.eclipse.slm.aas.clients.core.async.ExecutionState;
import org.eclipse.slm.aas.clients.core.paging.PageRequest;
import org.eclipse.slm.aas.clients.core.profile.OperationNotSupportedByProfileException;
import org.eclipse.slm.aas.clients.core.query.AasQuery;
import org.eclipse.slm.aas.clients.core.version.ApiVersion;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

import static com.github.tomakehurst.wiremock.client.WireMock.*;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static com.github.tomakehurst.wiremock.stubbing.Scenario.STARTED;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.eclipse.slm.aas.clients.shellregistry.Descriptors.shell;
import static org.eclipse.slm.aas.clients.shellregistry.Descriptors.shellJson;

class AasRegistryClientQueryAndBulkTest {

    @RegisterExtension
    static WireMockExtension wm = WireMockExtension.newInstance().options(wireMockConfig().dynamicPort()).build();

    private static final String QUERY_JSON =
            "{\"$condition\":{\"$eq\":[{\"$field\":\"$aasdesc#idShort\"},{\"$strVal\":\"a1\"}]}}";
    private static final String RECENT_PATH = "/shell-descriptors/$recent-changes";
    // Base64URL("urn:type:B")
    private static final String ENCODED_ASSET_TYPE = "dXJuOnR5cGU6Qg";
    // Base64URL({"name":"serial","value":"sn-1"}) and Base64URL({"name":"globalAssetId","value":"urn:asset:1"})
    private static final String ENCODED_SERIAL = "eyJuYW1lIjoic2VyaWFsIiwidmFsdWUiOiJzbi0xIn0";
    private static final String ENCODED_GLOBAL = "eyJuYW1lIjoiZ2xvYmFsQXNzZXRJZCIsInZhbHVlIjoidXJuOmFzc2V0OjEifQ";

    private AasRegistryClient client;

    @BeforeEach
    void setUp() {
        client = AasRegistryClient.builder(wm.baseUrl()).build();
    }

    // --- Query ------------------------------------------------------------------------------------

    @Test
    void queryPostsQueryAndPagingAndDecodesBothResultForms() {
        wm.stubFor(post(urlPathEqualTo("/query/shell-descriptors")).willReturn(okJson("""
                {"paging_metadata":{"cursor":"n1","resultType":"AssetAdministrationShellDescriptor"},
                 "result":[%s,"urn:x:aas:2"]}""".formatted(shellJson("urn:x:aas:1", "a1")))));

        var page = client.queryShellDescriptors(AasQuery.parse(QUERY_JSON), PageRequest.of(10));

        assertThat(page.items()).extracting(AssetAdministrationShellDescriptor::getId).containsExactly("urn:x:aas:1");
        assertThat(page.identifiers()).containsExactly("urn:x:aas:2");
        assertThat(page.nextCursor()).contains("n1");
        wm.verify(postRequestedFor(urlPathEqualTo("/query/shell-descriptors"))
                .withQueryParam("limit", equalTo("10"))
                .withQueryParam("cursor", absent())
                .withRequestBody(equalToJson(QUERY_JSON)));
    }

    // --- Recent changes ---------------------------------------------------------------------------

    @Test
    void recentChangesSendsAllFilterParameters() {
        wm.stubFor(get(urlPathEqualTo(RECENT_PATH)).willReturn(okJson(
                "{\"paging_metadata\":{\"cursor\":\"n1\"},\"result\":[" + shellJson("urn:x:aas:1", "a1") + "]}")));
        var filter = RecentChangesFilter.none()
                .withAssetKind(AssetKind.TYPE)
                .withAssetType("urn:type:B")
                .withAssetIds(List.of(
                        new DefaultSpecificAssetId.Builder().name("serial").value("sn-1").build(),
                        new DefaultSpecificAssetId.Builder().name("globalAssetId").value("urn:asset:1").build()))
                .withCreatedFrom(Instant.parse("2026-12-01T00:00:00Z"))
                .withUpdatedFrom(Instant.parse("2026-12-02T10:15:30Z"));

        var page = client.getRecentlyChangedShellDescriptors(filter, new PageRequest(5, "c0"));

        assertThat(page.items()).extracting(AssetAdministrationShellDescriptor::getId).containsExactly("urn:x:aas:1");
        assertThat(page.nextCursor()).contains("n1");
        wm.verify(getRequestedFor(urlPathEqualTo(RECENT_PATH))
                .withQueryParam("assetKind", equalTo("Type"))
                .withQueryParam("assetType", equalTo(ENCODED_ASSET_TYPE))
                .withQueryParam("assetIds", havingExactly(ENCODED_SERIAL, ENCODED_GLOBAL))
                .withQueryParam("createdFrom", equalTo("2026-12-01T00:00:00Z"))
                .withQueryParam("updatedFrom", equalTo("2026-12-02T10:15:30Z"))
                .withQueryParam("limit", equalTo("5"))
                .withQueryParam("cursor", equalTo("c0")));
    }

    @Test
    void recentChangesOmitsUnsetParameters() {
        wm.stubFor(get(urlPathEqualTo(RECENT_PATH)).willReturn(okJson("{\"paging_metadata\":{},\"result\":[]}")));

        assertThat(client.getRecentlyChangedShellDescriptors(RecentChangesFilter.none(), PageRequest.unpaged()).items())
                .isEmpty();
        wm.verify(getRequestedFor(urlEqualTo(RECENT_PATH)));
    }

    @Test
    void streamAllRecentChangesFollowsCursor() {
        wm.stubFor(get(urlPathEqualTo(RECENT_PATH)).withQueryParam("cursor", absent())
                .willReturn(okJson("{\"paging_metadata\":{\"cursor\":\"c1\"},\"result\":["
                        + shellJson("urn:x:aas:1", "a1") + "]}")));
        wm.stubFor(get(urlPathEqualTo(RECENT_PATH)).withQueryParam("cursor", equalTo("c1"))
                .willReturn(okJson("{\"paging_metadata\":{},\"result\":[" + shellJson("urn:x:aas:2", "a2") + "]}")));

        var filter = RecentChangesFilter.none().withUpdatedFrom(Instant.parse("2026-12-02T00:00:00Z"));

        assertThat(client.streamAllRecentlyChangedShellDescriptors(filter, 1).map(AssetAdministrationShellDescriptor::getId))
                .containsExactly("urn:x:aas:1", "urn:x:aas:2");
        wm.verify(2, getRequestedFor(urlPathEqualTo(RECENT_PATH))
                .withQueryParam("updatedFrom", equalTo("2026-12-02T00:00:00Z")));
    }

    @Test
    void recentChangesArgumentsAreCheckedBeforeAnyRequest() {
        assertThatThrownBy(() -> client.getRecentlyChangedShellDescriptors(null, PageRequest.unpaged()))
                .isInstanceOf(NullPointerException.class).hasMessage("filter");
        assertThatThrownBy(() -> client.getRecentlyChangedShellDescriptors(RecentChangesFilter.none(), null))
                .isInstanceOf(NullPointerException.class).hasMessage("pageRequest");
        assertThatThrownBy(() -> client.streamAllRecentlyChangedShellDescriptors(null))
                .isInstanceOf(NullPointerException.class).hasMessage("filter");
        assertThatThrownBy(() -> RecentChangesFilter.none().withAssetType(""))
                .isInstanceOf(IllegalArgumentException.class);
        var withoutValue = RecentChangesFilter.none()
                .withAssetIds(List.of(new DefaultSpecificAssetId.Builder().name("serial").build()));
        assertThatThrownBy(() -> client.getRecentlyChangedShellDescriptors(withoutValue, PageRequest.unpaged()))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("value");
        wm.verify(0, anyRequestedFor(anyUrl()));
    }

    // --- Bulk -------------------------------------------------------------------------------------

    @Test
    void bulkPostReturnsHandleFromLocation() {
        wm.stubFor(post("/bulk/shell-descriptors").willReturn(aResponse().withStatus(202)
                .withHeader("Location", wm.baseUrl() + "/bulk/status/aDE")));

        var handle = client.postShellDescriptorsBulk(List.of(shell("urn:x:aas:1", "a"), shell("urn:x:aas:2", "b")));

        assertThat(handle).isEqualTo(new AsyncHandle("aDE"));
        wm.verify(postRequestedFor(urlEqualTo("/bulk/shell-descriptors"))
                .withRequestBody(matchingJsonPath("$[1].id", equalTo("urn:x:aas:2"))));
    }

    @Test
    void bulkPutAndDeleteSendBodies() {
        wm.stubFor(put("/bulk/shell-descriptors").willReturn(aResponse().withStatus(202)
                .withHeader("Location", "/bulk/status/aDI")));
        wm.stubFor(delete("/bulk/shell-descriptors").willReturn(aResponse().withStatus(202)
                .withHeader("Location", "/bulk/status/aDM")));

        assertThat(client.putShellDescriptorsBulk(List.of(shell("urn:x:aas:1", "a"))).handleId()).isEqualTo("aDI");
        assertThat(client.deleteShellDescriptorsBulk(List.of("urn:x:aas:1", "urn:x:aas:2")).handleId()).isEqualTo("aDM");

        wm.verify(putRequestedFor(urlEqualTo("/bulk/shell-descriptors"))
                .withRequestBody(matchingJsonPath("$[0].id", equalTo("urn:x:aas:1"))));
        wm.verify(deleteRequestedFor(urlEqualTo("/bulk/shell-descriptors"))
                .withRequestBody(equalToJson("[\"urn:x:aas:1\",\"urn:x:aas:2\"]")));
    }

    @Test
    void statusDoesNotFollowRedirect() {
        wm.stubFor(get("/bulk/status/aDE").willReturn(aResponse().withStatus(302)
                .withHeader("Location", "/bulk/result/aDE")));

        assertThat(client.getBulkStatus(new AsyncHandle("aDE"))).isInstanceOf(AsyncStatus.Finished.class);
        wm.verify(0, getRequestedFor(urlEqualTo("/bulk/result/aDE")));
    }

    @Test
    void handleIdWithEncodedSlashIsKept() {
        wm.stubFor(get(urlEqualTo("/bulk/status/a%2Fb")).willReturn(okJson("{\"executionState\":\"Running\"}")));
        wm.stubFor(get(urlEqualTo("/bulk/result/a%2Fb")).willReturn(noContent()));

        assertThat(client.getBulkStatus(new AsyncHandle("a%2Fb"))).isInstanceOf(AsyncStatus.Running.class);
        assertThat(client.getBulkResult(new AsyncHandle("a%2Fb")).success()).isTrue();
    }

    @Test
    void statusRunning() {
        wm.stubFor(get("/bulk/status/aDE").willReturn(okJson("{\"executionState\":\"Running\",\"success\":false}")));

        assertThat(client.getBulkStatus(new AsyncHandle("aDE"))).isInstanceOfSatisfying(AsyncStatus.Running.class,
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
                .withBody("{\"messages\":[{\"messageType\":\"Error\",\"text\":\"urn:x:aas:2 invalid\"}]}")));

        var result = client.awaitBulkResult(new AsyncHandle("aDE"), Duration.ofSeconds(5), Duration.ofMillis(10));

        assertThat(result.success()).isFalse();
        assertThat(result.messages()).extracting("text").containsExactly("urn:x:aas:2 invalid");
        wm.verify(2, getRequestedFor(urlEqualTo("/bulk/status/aDE")));
    }

    @Test
    void successfulResult() {
        wm.stubFor(get("/bulk/result/aDE").willReturn(noContent()));

        assertThat(client.getBulkResult(new AsyncHandle("aDE")).success()).isTrue();
    }

    @Test
    void awaitFailsFastWithoutRequestsWhenVersionLacksBulk() {
        var v30 = AasRegistryClient.builder(wm.baseUrl()).apiVersion(ApiVersion.V3_0).build();

        assertThatThrownBy(() -> v30.awaitBulkResult(new AsyncHandle("aDE"), Duration.ofSeconds(1), Duration.ofMillis(10)))
                .isInstanceOf(OperationNotSupportedByProfileException.class);
        wm.verify(0, anyRequestedFor(anyUrl()));
    }

    @Test
    void bulkAndQueryArgumentsAreCheckedBeforeAnyRequest() {
        assertThatThrownBy(() -> client.queryShellDescriptors(null, PageRequest.unpaged()))
                .isInstanceOf(NullPointerException.class).hasMessage("query");
        assertThatThrownBy(() -> client.postShellDescriptorsBulk(null))
                .isInstanceOf(NullPointerException.class).hasMessage("descriptors");
        assertThatThrownBy(() -> client.deleteShellDescriptorsBulk(null))
                .isInstanceOf(NullPointerException.class).hasMessage("aasIds");
        assertThatThrownBy(() -> client.awaitBulkResult(new AsyncHandle("aDE"), null, Duration.ofMillis(10)))
                .isInstanceOf(NullPointerException.class).hasMessage("timeout");
        wm.verify(0, anyRequestedFor(anyUrl()));
    }
}
```

- [ ] **Step 2: Run the tests**

Run: `mvn -pl aas.clients.shell-registry -am test -Dtest=AasRegistryClientQueryAndBulkTest -Dsurefire.failIfNoSpecifiedTests=false -Dgpg.skip=true 2>&1 | grep -E 'Tests run:|FAIL|ERROR|BUILD' | tail -15`
Expected: 14 tests pass.
If `recentChangesSendsAllFilterParameters` fails with a URL that contains `%24recent-changes`, Feign encoded the `$`; check the `@RequestLine` for typos (the literal must be `$recent-changes`, outside any `{…}`). If it fails on `assetIds` with a single comma-joined value, the parameter is not declared as `List<String>`.

- [ ] **Step 3: Commit**

```bash
git add aas.clients.shell-registry/src/test
git commit -m "test(shell-registry-client): Cover query, bulk and recent-changes endpoints"
```

---

### Task 8: Spring factory for the shell registry client

**Files:**
- Create: `aas.clients.shell-registry/src/main/java/org/eclipse/slm/aas/clients/shellregistry/AasRegistryClientFactory.java`
- Test: `aas.clients.shell-registry/src/test/java/org/eclipse/slm/aas/clients/shellregistry/AasRegistryClientFactoryTest.java`
- Test: `aas.clients.shell-registry/src/test/java/org/eclipse/slm/aas/clients/shellregistry/AasRegistryClientFactorySpringTest.java`

- [ ] **Step 1: Write the failing tests**

`AasRegistryClientFactoryTest.java`:

```java
package org.eclipse.slm.aas.clients.shellregistry;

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

class AasRegistryClientFactoryTest {

    @Test
    void usesConfiguredUrlWithoutDiscovery() {
        var factory = new AasRegistryClientFactory("http://configured:8082", (DiscoveryClient) null);

        var client = factory.getClient();

        assertThat(client.baseUrl()).isEqualTo("http://configured:8082");
        assertThat(client.config().auth()).isNull();
    }

    @Test
    void usesDiscoveredInstanceWithPathAndAuth() {
        var discovery = mock(DiscoveryClient.class);
        when(discovery.getInstances(AasRegistryClientFactory.DISCOVERY_SERVICE_ID)).thenReturn(List.<ServiceInstance>of(
                new DefaultServiceInstance("i1", "aas-registry", "reg", 8082, false, Map.of("path", "api/v3.0"))));
        var auth = new BearerTokenAuthRequestInterceptor("x");

        var client = new AasRegistryClientFactory("http://configured", discovery).getClient(auth);

        assertThat(AasRegistryClientFactory.DISCOVERY_SERVICE_ID).isEqualTo("aas-registry");
        assertThat(client.baseUrl()).isEqualTo("http://reg:8082/api/v3.0");
        assertThat(client.config().auth()).isSameAs(auth);
    }

    @Test
    void builderAllowsFurtherConfiguration() {
        var client = new AasRegistryClientFactory("http://configured", (DiscoveryClient) null)
                .clientBuilder()
                .profile(AasRegistryProfile.SSP_002_V3_0)
                .build();

        assertThat(client.activeProfiles().profiles()).containsExactly(AasRegistryProfile.SSP_002_V3_0);
    }
}
```

`AasRegistryClientFactorySpringTest.java`:

```java
package org.eclipse.slm.aas.clients.shellregistry;

import org.junit.jupiter.api.Test;
import org.springframework.cloud.client.discovery.DiscoveryClient;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.core.env.MapPropertySource;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** Wires the factory with plain spring-context (no Boot, no Spring Cloud discovery). */
class AasRegistryClientFactorySpringTest {

    @Test
    void factoryBeanUsesConfiguredUrlWithoutDiscoveryClientBean() {
        try (var context = new AnnotationConfigApplicationContext()) {
            context.getEnvironment().getPropertySources().addFirst(new MapPropertySource("test",
                    Map.of("aas.aas-registry.url", "http://configured-registry:8082/api/v3.0")));
            context.register(AasRegistryClientFactory.class);
            context.refresh();

            assertThat(context.getBeanProvider(DiscoveryClient.class).getIfAvailable()).isNull();
            var client = context.getBean(AasRegistryClientFactory.class).getClient();

            assertThat(client.baseUrl()).isEqualTo("http://configured-registry:8082/api/v3.0");
        }
    }
}
```

- [ ] **Step 2: Run the tests to verify they fail**

Run: `mvn -pl aas.clients.shell-registry -am test -Dtest='AasRegistryClientFactory*Test' -Dsurefire.failIfNoSpecifiedTests=false -Dgpg.skip=true 2>&1 | grep -E 'Tests run:|FAIL|ERROR|BUILD' | tail -15`
Expected: compilation failure, "cannot find symbol: class AasRegistryClientFactory".

- [ ] **Step 3: Implement**

`AasRegistryClientFactory.java`:

```java
package org.eclipse.slm.aas.clients.shellregistry;

import org.eclipse.slm.aas.clients.core.auth.AuthRequestInterceptor;
import org.eclipse.slm.aas.clients.core.spring.ServiceUrlResolver;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.cloud.client.discovery.DiscoveryClient;
import org.springframework.stereotype.Component;

/**
 * Spring entry point. The URL comes from the discovery service {@code aas-registry}
 * (optional metadata {@code path}) or the property {@code aas.aas-registry.url}.
 */
@Component
public class AasRegistryClientFactory {

    public static final String DISCOVERY_SERVICE_ID = "aas-registry";

    private final String configuredUrl;
    private final DiscoveryClient discoveryClient;

    @Autowired
    public AasRegistryClientFactory(@Value("${aas.aas-registry.url:}") String configuredUrl,
                                    ObjectProvider<DiscoveryClient> discoveryClient) {
        this(configuredUrl, discoveryClient.getIfAvailable());
    }

    public AasRegistryClientFactory(String configuredUrl, DiscoveryClient discoveryClient) {
        this.configuredUrl = configuredUrl;
        this.discoveryClient = discoveryClient;
    }

    public AasRegistryClient getClient() {
        return clientBuilder().build();
    }

    public AasRegistryClient getClient(AuthRequestInterceptor auth) {
        return clientBuilder().auth(auth).build();
    }

    /** Builder with the resolved URL, for profile, timeout or version settings. */
    public AasRegistryClient.Builder clientBuilder() {
        return AasRegistryClient.builder(
                ServiceUrlResolver.resolve(configuredUrl, discoveryClient, DISCOVERY_SERVICE_ID));
    }
}
```

- [ ] **Step 4: Run the tests to verify they pass**

Run: `mvn -pl aas.clients.shell-registry -am test -Dtest='AasRegistryClientFactory*Test' -Dsurefire.failIfNoSpecifiedTests=false -Dgpg.skip=true 2>&1 | grep -E 'Tests run:|FAIL|ERROR|BUILD' | tail -15`
Expected: 4 tests pass (3 + 1).

- [ ] **Step 5: Commit**

```bash
git add aas.clients.shell-registry/src
git commit -m "feat(shell-registry-client): Add Spring client factory"
```

---

### Task 9: Shell registry integration tests against BaSyx (Testcontainers)

Needs a running Docker daemon. Query, bulk and recent changes are only checked for local rejection, because BaSyx answers 500 for them.

**Files:**
- Test: `aas.clients.shell-registry/src/test/java/org/eclipse/slm/aas/clients/shellregistry/AasRegistryClientIntegrationTest.java`

- [ ] **Step 1: Write the tests**

```java
package org.eclipse.slm.aas.clients.shellregistry;

import org.eclipse.digitaltwin.aas4j.v3.model.AssetAdministrationShellDescriptor;
import org.eclipse.digitaltwin.aas4j.v3.model.AssetKind;
import org.eclipse.digitaltwin.aas4j.v3.model.SubmodelDescriptor;
import org.eclipse.slm.aas.clients.core.error.ConflictException;
import org.eclipse.slm.aas.clients.core.paging.PageRequest;
import org.eclipse.slm.aas.clients.core.profile.DetectionFallback;
import org.eclipse.slm.aas.clients.core.profile.OperationNotSupportedByProfileException;
import org.eclipse.slm.aas.clients.core.query.AasQuery;
import org.eclipse.slm.aas.clients.core.version.ApiVersion;
import org.eclipse.slm.aas.testcontainers.AasRegistryTestContainer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.eclipse.slm.aas.clients.shellregistry.Descriptors.shell;
import static org.eclipse.slm.aas.clients.shellregistry.Descriptors.submodel;

@Testcontainers
class AasRegistryClientIntegrationTest {

    @Container
    static final AasRegistryTestContainer REGISTRY = AasRegistryTestContainer.builder().build();

    private AasRegistryClient client;

    @BeforeEach
    void setUp() {
        client = AasRegistryClient.builder(REGISTRY.getExternalUrl())
                .detectProfile(DetectionFallback.FAIL)
                .build();
    }

    private static String uniqueId(String kind) {
        return "https://example.com/ids/" + kind + "/" + UUID.randomUUID() + "?x=ä";
    }

    @Test
    void detectsBasyxProfile() {
        assertThat(client.activeProfiles().profiles()).containsExactly(AasRegistryProfile.SSP_001_V3_0);
        assertThat(client.apiVersion()).isEqualTo(ApiVersion.V3_0);
    }

    @Test
    void createGetFindDelete() {
        var id = uniqueId("aas");

        client.postShellDescriptor(shell(id, "a1"));

        assertThat(client.getShellDescriptor(id).getIdShort()).isEqualTo("a1");
        assertThat(client.findShellDescriptor(id)).isPresent();

        client.deleteShellDescriptor(id);

        assertThat(client.findShellDescriptor(id)).isEmpty();
        assertThatThrownBy(() -> client.getShellDescriptor(id)).isInstanceOf(ShellDescriptorNotFoundException.class);
        assertThatThrownBy(() -> client.deleteShellDescriptor(id))
                .isInstanceOfSatisfying(ShellDescriptorNotFoundException.class,
                        e -> assertThat(e.getMessages()).isNotEmpty());
    }

    @Test
    void duplicatePostConflicts() {
        var id = uniqueId("aas");
        client.postShellDescriptor(shell(id, "a1"));

        assertThatThrownBy(() -> client.postShellDescriptor(shell(id, "a1")))
                .isInstanceOf(ConflictException.class)
                .satisfies(e -> assertThat(((ConflictException) e).getMessages()).isNotEmpty());
    }

    @Test
    void putUpdatesAndUpsertWorksForBothCases() {
        var id = uniqueId("aas");
        client.postShellDescriptor(shell(id, "a1"));

        client.putShellDescriptor(shell(id, "updated"));
        assertThat(client.getShellDescriptor(id).getIdShort()).isEqualTo("updated");

        client.upsertShellDescriptor(shell(id, "upserted"));
        assertThat(client.getShellDescriptor(id).getIdShort()).isEqualTo("upserted");

        var newId = uniqueId("aas");
        client.upsertShellDescriptor(shell(newId, "fresh"));
        assertThat(client.getShellDescriptor(newId).getIdShort()).isEqualTo("fresh");
    }

    @Test
    void putOfUnknownIdIsNotFoundOnV30() {
        assertThatThrownBy(() -> client.putShellDescriptor(shell(uniqueId("aas"), "x")))
                .isInstanceOf(ShellDescriptorNotFoundException.class);
    }

    @Test
    void pagingWithRealCursors() {
        var ids = Stream.generate(() -> uniqueId("aas")).limit(3).toList();
        ids.forEach(id -> client.postShellDescriptor(shell(id, "p")));

        var firstPage = client.getAllShellDescriptors(PageRequest.of(1));
        assertThat(firstPage.items()).hasSize(1);
        assertThat(firstPage.nextCursor()).isPresent();

        assertThat(client.streamAllShellDescriptors(1).map(AssetAdministrationShellDescriptor::getId))
                .containsAll(ids)
                .doesNotHaveDuplicates();
        assertThat(client.streamAllShellDescriptors().map(AssetAdministrationShellDescriptor::getId)).containsAll(ids);
    }

    @Test
    void filtersByAssetKindAndBase64EncodedAssetType() {
        var assetType = "urn:type:" + UUID.randomUUID();
        var instanceId = uniqueId("aas");
        var typeId = uniqueId("aas");
        client.postShellDescriptor(shell(instanceId, "i", AssetKind.INSTANCE, assetType));
        client.postShellDescriptor(shell(typeId, "t", AssetKind.TYPE, assetType));

        var byType = client.streamAllShellDescriptors(ShellDescriptorFilter.none().withAssetType(assetType))
                .map(AssetAdministrationShellDescriptor::getId).toList();
        var byTypeAndKind = client.streamAllShellDescriptors(
                        ShellDescriptorFilter.none().withAssetType(assetType).withAssetKind(AssetKind.TYPE), 1)
                .map(AssetAdministrationShellDescriptor::getId).toList();

        assertThat(byType).containsExactlyInAnyOrder(instanceId, typeId);
        assertThat(byTypeAndKind).containsExactly(typeId);
    }

    @Test
    void nestedSubmodelDescriptorLifecycle() {
        var aasId = uniqueId("aas");
        client.postShellDescriptor(shell(aasId, "n1"));
        var smIds = Stream.generate(() -> uniqueId("sm")).limit(3).toList();
        smIds.forEach(smId -> client.postSubmodelDescriptor(aasId, submodel(smId, "s")));

        var firstPage = client.getAllSubmodelDescriptors(aasId, PageRequest.of(2));
        assertThat(firstPage.items()).hasSize(2);
        assertThat(firstPage.nextCursor()).isPresent();
        assertThat(client.streamAllSubmodelDescriptors(aasId, 1).map(SubmodelDescriptor::getId))
                .containsExactlyInAnyOrderElementsOf(smIds);

        client.putSubmodelDescriptor(aasId, submodel(smIds.get(0), "updated"));
        assertThat(client.getSubmodelDescriptor(aasId, smIds.get(0)).getIdShort()).isEqualTo("updated");
        assertThat(client.getShellDescriptor(aasId).getSubmodelDescriptors())
                .extracting(SubmodelDescriptor::getId).containsExactlyInAnyOrderElementsOf(smIds);

        client.deleteSubmodelDescriptor(aasId, smIds.get(2));
        assertThat(client.findSubmodelDescriptor(aasId, smIds.get(2))).isEmpty();
        assertThatThrownBy(() -> client.deleteSubmodelDescriptor(aasId, smIds.get(2)))
                .isInstanceOfSatisfying(ShellSubmodelDescriptorNotFoundException.class, e -> {
                    assertThat(e.getAasId()).isEqualTo(aasId);
                    assertThat(e.getSubmodelId()).isEqualTo(smIds.get(2));
                });
    }

    @Test
    void nestedConflictsUpsertAndNotFound() {
        var aasId = uniqueId("aas");
        client.postShellDescriptor(shell(aasId, "n2"));
        var smId = uniqueId("sm");
        client.postSubmodelDescriptor(aasId, submodel(smId, "s1"));

        assertThatThrownBy(() -> client.postSubmodelDescriptor(aasId, submodel(smId, "s1")))
                .isInstanceOf(ConflictException.class);

        client.upsertSubmodelDescriptor(aasId, submodel(smId, "upserted"));
        assertThat(client.getSubmodelDescriptor(aasId, smId).getIdShort()).isEqualTo("upserted");
        var newSmId = uniqueId("sm");
        client.upsertSubmodelDescriptor(aasId, submodel(newSmId, "fresh"));
        assertThat(client.getSubmodelDescriptor(aasId, newSmId).getIdShort()).isEqualTo("fresh");

        assertThatThrownBy(() -> client.putSubmodelDescriptor(aasId, submodel(uniqueId("sm"), "x")))
                .isInstanceOf(ShellSubmodelDescriptorNotFoundException.class);
        var unknownShell = uniqueId("aas");
        assertThatThrownBy(() -> client.getAllSubmodelDescriptors(unknownShell, PageRequest.unpaged()))
                .isInstanceOf(ShellDescriptorNotFoundException.class);
        assertThatThrownBy(() -> client.postSubmodelDescriptor(unknownShell, submodel(uniqueId("sm"), "x")))
                .isInstanceOf(ShellDescriptorNotFoundException.class);
    }

    @Test
    void queryBulkAndRecentChangesAreRejectedLocallyForV30Server() {
        var query = AasQuery.parse("{\"$condition\":{\"$eq\":[{\"$strVal\":\"a\"},{\"$strVal\":\"a\"}]}}");

        assertThatThrownBy(() -> client.queryShellDescriptors(query, PageRequest.unpaged()))
                .isInstanceOf(OperationNotSupportedByProfileException.class);
        assertThatThrownBy(() -> client.deleteShellDescriptorsBulk(List.of(uniqueId("aas"))))
                .isInstanceOf(OperationNotSupportedByProfileException.class);
        assertThatThrownBy(() -> client.getRecentlyChangedShellDescriptors(RecentChangesFilter.none(), PageRequest.unpaged()))
                .isInstanceOf(OperationNotSupportedByProfileException.class);
    }
}
```

- [ ] **Step 2: Run the tests**

Run: `mvn -pl aas.clients.shell-registry -am test -Dtest=AasRegistryClientIntegrationTest -Dsurefire.failIfNoSpecifiedTests=false -Dgpg.skip=true 2>&1 | grep -E 'Tests run:|FAIL|ERROR|BUILD' | tail -15`
Expected: 10 tests pass.
If `filtersByAssetKindAndBase64EncodedAssetType` fails with a `ServerErrorException` "Illegal base64 character", the client sends `assetType` unencoded; fix `assetTypeParam`. If a paging test fails on the second page, compare the cursor with a manual probe (fix the client, not the test):

```bash
docker run -d --rm --name aasreg-probe -p 18082:8082 -e SERVER_PORT=8082 eclipsebasyx/aas-registry-log-mem:2.0.0-milestone-15
# wait until curl -s localhost:18082/actuator/health answers {"status":"UP"}
curl -s -X POST localhost:18082/shell-descriptors -H 'Content-Type: application/json' -d '{"id":"urn:x:1"}'
curl -s -X POST localhost:18082/shell-descriptors -H 'Content-Type: application/json' -d '{"id":"urn:x:2"}'
curl -s 'localhost:18082/shell-descriptors?limit=1'
docker stop aasreg-probe
```

- [ ] **Step 3: Run the whole module**

Run: `mvn -pl aas.clients.shell-registry -am verify -Dgpg.skip=true 2>&1 | grep -E 'Tests run:|FAIL|ERROR|BUILD' | tail -5`
Expected: `Tests run: 82, Failures: 0, Errors: 0, Skipped: 0` for the module (7 + 22 + 16 + 9 + 14 + 4 + 10) and `BUILD SUCCESS`.

- [ ] **Step 4: Commit**

```bash
git add aas.clients.shell-registry/src/test
git commit -m "test(shell-registry-client): Add integration tests against BaSyx AAS registry"
```

---

### Task 10: Discovery module and operation/profile catalog

**Files:**
- Modify: `pom.xml` (`<modules>`)
- Create: `aas.clients.discovery/pom.xml`
- Create: `aas.clients.discovery/src/main/java/org/eclipse/slm/aas/clients/discovery/AasDiscoveryOperation.java`
- Create: `aas.clients.discovery/src/main/java/org/eclipse/slm/aas/clients/discovery/AasDiscoveryProfile.java`
- Test: `aas.clients.discovery/src/test/java/org/eclipse/slm/aas/clients/discovery/AasDiscoveryProfileTest.java`

- [ ] **Step 1: Register the module**

In `pom.xml`, replace the `<modules>` block with:

```xml
    <modules>
        <module>aas.clients</module>
        <module>aas.clients.core</module>
        <module>aas.clients.discovery</module>
        <module>aas.clients.shell-registry</module>
        <module>aas.clients.submodel-registry</module>
        <module>aas.model</module>
        <module>aas.repositories</module>
        <module>aas.test</module>
    </modules>
```

- [ ] **Step 2: Create `aas.clients.discovery/pom.xml`**

```xml
<?xml version="1.0" encoding="UTF-8"?>
<project xmlns="http://maven.apache.org/POM/4.0.0"
         xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance"
         xsi:schemaLocation="http://maven.apache.org/POM/4.0.0 http://maven.apache.org/xsd/maven-4.0.0.xsd">
    <modelVersion>4.0.0</modelVersion>

    <parent>
        <groupId>org.eclipse.slm</groupId>
        <artifactId>aas</artifactId>
        <version>1.1.0-SNAPSHOT</version>
    </parent>

    <artifactId>aas.clients.discovery</artifactId>
    <packaging>jar</packaging>

    <name>Eclipse SLM AAS SDK Clients - Discovery</name>
    <description>Client for the AAS Discovery Service API (V3.0 - V3.2).</description>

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

- [ ] **Step 3: Write the failing test**

`AasDiscoveryProfileTest.java`:

```java
package org.eclipse.slm.aas.clients.discovery;

import org.eclipse.slm.aas.clients.core.profile.ProfileUri;
import org.eclipse.slm.aas.clients.core.version.ApiVersion;
import org.junit.jupiter.api.Test;

import java.util.Arrays;

import static org.assertj.core.api.Assertions.assertThat;
import static org.eclipse.slm.aas.clients.discovery.AasDiscoveryOperation.*;

class AasDiscoveryProfileTest {

    @Test
    void catalogCoversAllVersions() {
        assertThat(Arrays.stream(AasDiscoveryProfile.values()).map(AasDiscoveryProfile::uri)).containsExactly(
                "https://admin-shell.io/aas/API/3/0/DiscoveryServiceSpecification/SSP-001",
                "https://admin-shell.io/aas/API/3/1/DiscoveryServiceSpecification/SSP-001",
                "https://admin-shell.io/aas/API/3/1/DiscoveryServiceSpecification/SSP-002",
                "https://admin-shell.io/aas/API/3/2/DiscoveryServiceSpecification/SSP-001",
                "https://admin-shell.io/aas/API/3/2/DiscoveryServiceSpecification/SSP-002");
    }

    @Test
    void fullProfileV30HasNoSearch() {
        assertThat(AasDiscoveryProfile.SSP_001_V3_0.operations()).containsExactlyInAnyOrder(
                GET_ALL_SHELL_IDS_BY_ASSET_LINK, GET_ALL_ASSET_LINKS_BY_ID, POST_ALL_ASSET_LINKS_BY_ID,
                DELETE_ALL_ASSET_LINKS_BY_ID);
    }

    @Test
    void fullProfileFromV31AddsSearch() {
        assertThat(AasDiscoveryProfile.SSP_001_V3_1.operations()).containsExactlyInAnyOrder(
                GET_ALL_SHELL_IDS_BY_ASSET_LINK, SEARCH_ALL_SHELL_IDS_BY_ASSET_LINK, GET_ALL_ASSET_LINKS_BY_ID,
                POST_ALL_ASSET_LINKS_BY_ID, DELETE_ALL_ASSET_LINKS_BY_ID);
        assertThat(AasDiscoveryProfile.SSP_001_V3_2.operations()).isEqualTo(AasDiscoveryProfile.SSP_001_V3_1.operations());
    }

    @Test
    void readProfileSearchesAndReadsLinks() {
        assertThat(AasDiscoveryProfile.SSP_002_V3_1.operations())
                .containsExactlyInAnyOrder(SEARCH_ALL_SHELL_IDS_BY_ASSET_LINK, GET_ALL_ASSET_LINKS_BY_ID);
        assertThat(AasDiscoveryProfile.SSP_002_V3_2.operations()).isEqualTo(AasDiscoveryProfile.SSP_002_V3_1.operations());
    }

    @Test
    void searchNeedsV31() {
        assertThat(SEARCH_ALL_SHELL_IDS_BY_ASSET_LINK.since()).isEqualTo(ApiVersion.V3_1);
        assertThat(GET_ALL_SHELL_IDS_BY_ASSET_LINK.since()).isEqualTo(ApiVersion.V3_0);
        assertThat(POST_ALL_ASSET_LINKS_BY_ID.since()).isEqualTo(ApiVersion.V3_0);
    }

    @Test
    void matchesParsedUri() {
        var uri = ProfileUri.parse("https://admin-shell.io/aas/API/3/0/DiscoveryServiceSpecification/SSP-001")
                .orElseThrow();

        assertThat(Arrays.stream(AasDiscoveryProfile.values()).filter(p -> p.matches(uri)))
                .containsExactly(AasDiscoveryProfile.SSP_001_V3_0);
    }
}
```

- [ ] **Step 4: Run the test to verify it fails**

Run: `mvn -pl aas.clients.discovery -am test -Dtest=AasDiscoveryProfileTest -Dsurefire.failIfNoSpecifiedTests=false -Dgpg.skip=true 2>&1 | grep -E 'Tests run:|FAIL|ERROR|BUILD' | tail -15`
Expected: compilation failure, "cannot find symbol: class AasDiscoveryProfile".

- [ ] **Step 5: Implement the catalog**

`AasDiscoveryOperation.java`:

```java
package org.eclipse.slm.aas.clients.discovery;

import org.eclipse.slm.aas.clients.core.profile.ServiceOperation;
import org.eclipse.slm.aas.clients.core.version.ApiVersion;

import java.util.Collections;
import java.util.EnumSet;
import java.util.Set;

/** All operations of the Discovery Service Specification. */
public enum AasDiscoveryOperation implements ServiceOperation {

    /** GET /lookup/shells?assetIds=... (deprecated since V3.1, still part of SSP-001). */
    GET_ALL_SHELL_IDS_BY_ASSET_LINK(ApiVersion.V3_0),
    /** POST /lookup/shellsByAssetLink. */
    SEARCH_ALL_SHELL_IDS_BY_ASSET_LINK(ApiVersion.V3_1),
    /** GET /lookup/shells/{aasIdentifier}. */
    GET_ALL_ASSET_LINKS_BY_ID(ApiVersion.V3_0),
    /** POST /lookup/shells/{aasIdentifier}. */
    POST_ALL_ASSET_LINKS_BY_ID(ApiVersion.V3_0),
    /** DELETE /lookup/shells/{aasIdentifier}. */
    DELETE_ALL_ASSET_LINKS_BY_ID(ApiVersion.V3_0);

    /** SSP-001 in V3.0. */
    static final Set<AasDiscoveryOperation> FULL_V3_0 = Collections.unmodifiableSet(EnumSet.of(
            GET_ALL_SHELL_IDS_BY_ASSET_LINK, GET_ALL_ASSET_LINKS_BY_ID, POST_ALL_ASSET_LINKS_BY_ID,
            DELETE_ALL_ASSET_LINKS_BY_ID));

    /** SSP-001 from V3.1: adds POST /lookup/shellsByAssetLink. */
    static final Set<AasDiscoveryOperation> FULL = Collections.unmodifiableSet(EnumSet.of(
            GET_ALL_SHELL_IDS_BY_ASSET_LINK, SEARCH_ALL_SHELL_IDS_BY_ASSET_LINK, GET_ALL_ASSET_LINKS_BY_ID,
            POST_ALL_ASSET_LINKS_BY_ID, DELETE_ALL_ASSET_LINKS_BY_ID));

    /** SSP-002 (V3.1+). */
    static final Set<AasDiscoveryOperation> READ = Collections.unmodifiableSet(EnumSet.of(
            SEARCH_ALL_SHELL_IDS_BY_ASSET_LINK, GET_ALL_ASSET_LINKS_BY_ID));

    private final ApiVersion since;

    AasDiscoveryOperation(ApiVersion since) {
        this.since = since;
    }

    @Override
    public ApiVersion since() {
        return since;
    }
}
```

`AasDiscoveryProfile.java`:

```java
package org.eclipse.slm.aas.clients.discovery;

import org.eclipse.slm.aas.clients.core.profile.ServiceProfile;
import org.eclipse.slm.aas.clients.core.version.ApiVersion;

import java.util.Set;

/**
 * Profiles of the Discovery Service Specification (SwaggerHub {@code Plattform_i40/DiscoveryServiceSpecification}).
 *
 * <p>SSP-001 Full, SSP-002 Read (V3.1+). The V3.2 SSP-001 entry on SwaggerHub is mislabeled; V3.2 SSP-001 is
 * taken to equal V3.1.3 SSP-001.
 */
public enum AasDiscoveryProfile implements ServiceProfile {

    /** Full profile, V3.0. */
    SSP_001_V3_0(ApiVersion.V3_0, "SSP-001", AasDiscoveryOperation.FULL_V3_0),
    /** Full profile, V3.1; adds POST /lookup/shellsByAssetLink. */
    SSP_001_V3_1(ApiVersion.V3_1, "SSP-001", AasDiscoveryOperation.FULL),
    /** Read profile, V3.1. */
    SSP_002_V3_1(ApiVersion.V3_1, "SSP-002", AasDiscoveryOperation.READ),
    SSP_001_V3_2(ApiVersion.V3_2, "SSP-001", AasDiscoveryOperation.FULL),
    SSP_002_V3_2(ApiVersion.V3_2, "SSP-002", AasDiscoveryOperation.READ);

    public static final String SPECIFICATION_NAME = "DiscoveryServiceSpecification";

    private final ApiVersion version;
    private final String profileId;
    private final Set<AasDiscoveryOperation> operations;

    AasDiscoveryProfile(ApiVersion version, String profileId, Set<AasDiscoveryOperation> operations) {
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
    public Set<AasDiscoveryOperation> operations() {
        return operations;
    }
}
```

- [ ] **Step 6: Run the test to verify it passes**

Run: `mvn -pl aas.clients.discovery -am test -Dtest=AasDiscoveryProfileTest -Dsurefire.failIfNoSpecifiedTests=false -Dgpg.skip=true 2>&1 | grep -E 'Tests run:|FAIL|ERROR|BUILD' | tail -15`
Expected: 6 tests pass.

- [ ] **Step 7: Commit**

```bash
git add pom.xml aas.clients.discovery/pom.xml aas.clients.discovery/src
git commit -m "feat(discovery-client): Add module with operation and profile catalog for V3.0-V3.2"
```

---

### Task 11: `AasDiscoveryClient` — lookups, asset links and search

**Files:**
- Create: `aas.clients.discovery/src/main/java/org/eclipse/slm/aas/clients/discovery/AssetLink.java`
- Create: `aas.clients.discovery/src/main/java/org/eclipse/slm/aas/clients/discovery/AasDiscoveryApi.java`
- Create: `aas.clients.discovery/src/main/java/org/eclipse/slm/aas/clients/discovery/AssetLinksNotFoundException.java`
- Create: `aas.clients.discovery/src/main/java/org/eclipse/slm/aas/clients/discovery/AasDiscoveryClient.java`
- Test: `aas.clients.discovery/src/test/java/org/eclipse/slm/aas/clients/discovery/AssetIds.java`
- Test: `aas.clients.discovery/src/test/java/org/eclipse/slm/aas/clients/discovery/AasDiscoveryClientRequestTest.java`

- [ ] **Step 1: Write the test fixtures**

`AssetIds.java`:

```java
package org.eclipse.slm.aas.clients.discovery;

import org.eclipse.digitaltwin.aas4j.v3.model.KeyTypes;
import org.eclipse.digitaltwin.aas4j.v3.model.ReferenceTypes;
import org.eclipse.digitaltwin.aas4j.v3.model.SpecificAssetId;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultKey;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultReference;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultSpecificAssetId;

final class AssetIds {

    private AssetIds() {
    }

    static SpecificAssetId assetId(String name, String value) {
        return new DefaultSpecificAssetId.Builder().name(name).value(value).build();
    }

    static SpecificAssetId serial(String value) {
        return assetId("serial", value);
    }

    static SpecificAssetId globalAssetId(String value) {
        return assetId("globalAssetId", value);
    }

    static SpecificAssetId withExternalSubject(String name, String value, String subject) {
        return new DefaultSpecificAssetId.Builder()
                .name(name)
                .value(value)
                .externalSubjectId(new DefaultReference.Builder()
                        .type(ReferenceTypes.EXTERNAL_REFERENCE)
                        .keys(new DefaultKey.Builder().type(KeyTypes.GLOBAL_REFERENCE).value(subject).build())
                        .build())
                .build();
    }
}
```

- [ ] **Step 2: Write the failing request test**

`AasDiscoveryClientRequestTest.java`:

```java
package org.eclipse.slm.aas.clients.discovery;

import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import org.eclipse.digitaltwin.aas4j.v3.model.SpecificAssetId;
import org.eclipse.slm.aas.clients.core.auth.BearerTokenAuthRequestInterceptor;
import org.eclipse.slm.aas.clients.core.error.BadRequestException;
import org.eclipse.slm.aas.clients.core.error.ConflictException;
import org.eclipse.slm.aas.clients.core.error.ServerErrorException;
import org.eclipse.slm.aas.clients.core.error.UnauthorizedException;
import org.eclipse.slm.aas.clients.core.paging.PageRequest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import java.util.List;

import static com.github.tomakehurst.wiremock.client.WireMock.*;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static com.github.tomakehurst.wiremock.stubbing.Scenario.STARTED;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.eclipse.slm.aas.clients.discovery.AssetIds.globalAssetId;
import static org.eclipse.slm.aas.clients.discovery.AssetIds.serial;

class AasDiscoveryClientRequestTest {

    @RegisterExtension
    static WireMockExtension wm = WireMockExtension.newInstance().options(wireMockConfig().dynamicPort()).build();

    // Base64URL("urn:x:aas:1") without padding
    private static final String ENCODED_ID = "dXJuOng6YWFzOjE";
    private static final String LINKS_PATH = "/lookup/shells/" + ENCODED_ID;
    // Base64URL({"name":"serial","value":"sn-1"}) and Base64URL({"name":"globalAssetId","value":"urn:asset:1"})
    private static final String ENCODED_SERIAL = "eyJuYW1lIjoic2VyaWFsIiwidmFsdWUiOiJzbi0xIn0";
    private static final String ENCODED_GLOBAL = "eyJuYW1lIjoiZ2xvYmFsQXNzZXRJZCIsInZhbHVlIjoidXJuOmFzc2V0OjEifQ";
    private static final String LINKS_JSON =
            "[{\"name\":\"serial\",\"value\":\"sn-1\"},{\"name\":\"globalAssetId\",\"value\":\"urn:asset:1\"}]";
    // BaSyx discovery (milestone-15) answers errors with a bare message array instead of a Result
    private static final String BASYX_NOT_FOUND = "[{\"code\":404,\"messageType\":\"Error\","
            + "\"correlationId\":\"AssetLinkDoesNotExistException-404\","
            + "\"text\":\"Asset link for shell Id urn:x:aas:1 does not exist\"}]";

    private AasDiscoveryClient client;

    @BeforeEach
    void setUp() {
        client = AasDiscoveryClient.builder(wm.baseUrl())
                .auth(new BearerTokenAuthRequestInterceptor("t0k"))
                .build();
    }

    // --- GET /lookup/shells -----------------------------------------------------------------------

    @Test
    void lookupSendsEachAssetIdAsRepeatedBase64UrlJsonParameter() {
        wm.stubFor(get(urlPathEqualTo("/lookup/shells"))
                .willReturn(okJson("{\"paging_metadata\":{\"cursor\":\"urn:x:aas:1\"},\"result\":[\"urn:x:aas:1\"]}")));

        var page = client.getAllShellIdsByAssetIds(List.of(serial("sn-1"), globalAssetId("urn:asset:1")),
                PageRequest.of(1));

        assertThat(page.items()).containsExactly("urn:x:aas:1");
        assertThat(page.nextCursor()).contains("urn:x:aas:1");
        wm.verify(getRequestedFor(urlPathEqualTo("/lookup/shells"))
                .withQueryParam("assetIds", havingExactly(ENCODED_SERIAL, ENCODED_GLOBAL))
                .withQueryParam("limit", equalTo("1"))
                .withQueryParam("cursor", absent())
                .withHeader("Authorization", equalTo("Bearer t0k")));
    }

    @Test
    void lookupWithoutAssetIdsSendsNoAssetIdsParameter() {
        wm.stubFor(get(urlPathEqualTo("/lookup/shells")).willReturn(okJson("{\"paging_metadata\":{},\"result\":[]}")));

        assertThat(client.getAllShellIdsByAssetIds(List.of(), PageRequest.unpaged()).items()).isEmpty();
        wm.verify(getRequestedFor(urlEqualTo("/lookup/shells")));
    }

    @Test
    void lookupSendsRawIdCursorPercentEncoded() {
        wm.stubFor(get(urlPathEqualTo("/lookup/shells")).willReturn(okJson("{\"paging_metadata\":{},\"result\":[]}")));
        var cursor = "https://example.com/ids/aas/1?x=ä";

        client.getAllShellIdsByAssetIds(List.of(serial("sn-1")), new PageRequest(1, cursor));

        wm.verify(getRequestedFor(urlPathEqualTo("/lookup/shells")).withQueryParam("cursor", equalTo(cursor)));
    }

    @Test
    void streamAllLookupFollowsRawIdCursors() {
        wm.stubFor(get(urlPathEqualTo("/lookup/shells")).withQueryParam("cursor", absent())
                .willReturn(okJson("{\"paging_metadata\":{\"cursor\":\"urn:x:aas:1\"},\"result\":[\"urn:x:aas:1\"]}")));
        wm.stubFor(get(urlPathEqualTo("/lookup/shells")).withQueryParam("cursor", equalTo("urn:x:aas:1"))
                .willReturn(okJson("{\"paging_metadata\":{},\"result\":[\"urn:x:aas:2\"]}")));

        var stream = client.streamAllShellIdsByAssetIds(List.of(serial("sn-1")), 1);
        wm.verify(0, getRequestedFor(urlPathEqualTo("/lookup/shells")));

        assertThat(stream).containsExactly("urn:x:aas:1", "urn:x:aas:2");
        wm.verify(2, getRequestedFor(urlPathEqualTo("/lookup/shells"))
                .withQueryParam("assetIds", havingExactly(ENCODED_SERIAL))
                .withQueryParam("limit", equalTo("1")));
    }

    // --- POST /lookup/shellsByAssetLink -----------------------------------------------------------

    @Test
    void searchPostsAssetLinksWithPaging() {
        wm.stubFor(post(urlPathEqualTo("/lookup/shellsByAssetLink"))
                .willReturn(okJson("{\"paging_metadata\":{\"cursor\":\"n1\"},\"result\":[\"urn:x:aas:1\"]}")));

        var page = client.searchShellIdsByAssetLinks(
                List.of(AssetLink.of("serial", "sn-1"), AssetLink.globalAssetId("urn:asset:1")), PageRequest.of(10));

        assertThat(page.items()).containsExactly("urn:x:aas:1");
        assertThat(page.nextCursor()).contains("n1");
        wm.verify(postRequestedFor(urlPathEqualTo("/lookup/shellsByAssetLink"))
                .withHeader("Content-Type", containing("application/json"))
                .withQueryParam("limit", equalTo("10"))
                .withQueryParam("cursor", absent())
                .withRequestBody(equalToJson(LINKS_JSON)));
    }

    @Test
    void streamAllSearchResultsFollowCursor() {
        wm.stubFor(post(urlPathEqualTo("/lookup/shellsByAssetLink")).withQueryParam("cursor", absent())
                .willReturn(okJson("{\"paging_metadata\":{\"cursor\":\"c1\"},\"result\":[\"urn:x:aas:1\"]}")));
        wm.stubFor(post(urlPathEqualTo("/lookup/shellsByAssetLink")).withQueryParam("cursor", equalTo("c1"))
                .willReturn(okJson("{\"paging_metadata\":{},\"result\":[\"urn:x:aas:2\"]}")));

        assertThat(client.streamAllShellIdsByAssetLinks(List.of(AssetLink.of("serial", "sn-1"))))
                .containsExactly("urn:x:aas:1", "urn:x:aas:2");
        wm.verify(2, postRequestedFor(urlPathEqualTo("/lookup/shellsByAssetLink"))
                .withRequestBody(equalToJson("[{\"name\":\"serial\",\"value\":\"sn-1\"}]")));
    }

    // --- /lookup/shells/{aasIdentifier} -----------------------------------------------------------

    @Test
    void getAssetLinksEncodesIdAndDecodesSpecificAssetIds() {
        wm.stubFor(get(LINKS_PATH).willReturn(okJson(LINKS_JSON)));

        var links = client.getAssetLinks("urn:x:aas:1");

        assertThat(links).extracting(SpecificAssetId::getName).containsExactly("serial", "globalAssetId");
        assertThat(links).extracting(SpecificAssetId::getValue).containsExactly("sn-1", "urn:asset:1");
        wm.verify(getRequestedFor(urlEqualTo(LINKS_PATH)).withHeader("Authorization", equalTo("Bearer t0k")));
    }

    @Test
    void getAssetLinksTranslatesBasyxNotFound() {
        wm.stubFor(get(LINKS_PATH).willReturn(aResponse().withStatus(404)
                .withHeader("Content-Type", "application/json").withBody(BASYX_NOT_FOUND)));

        assertThatThrownBy(() -> client.getAssetLinks("urn:x:aas:1"))
                .isInstanceOfSatisfying(AssetLinksNotFoundException.class, e -> {
                    assertThat(e.getAasId()).isEqualTo("urn:x:aas:1");
                    assertThat(e.getStatus()).isEqualTo(404);
                    assertThat(e.getMessages()).extracting("text")
                            .containsExactly("Asset link for shell Id urn:x:aas:1 does not exist");
                });
        assertThat(client.findAssetLinks("urn:x:aas:1")).isEmpty();
    }

    @Test
    void findReturnsLinks() {
        wm.stubFor(get(LINKS_PATH).willReturn(okJson(LINKS_JSON)));

        assertThat(client.findAssetLinks("urn:x:aas:1")).hasValueSatisfying(links -> assertThat(links).hasSize(2));
    }

    @Test
    void findPropagatesServerError() {
        wm.stubFor(get(LINKS_PATH).willReturn(serverError()));

        assertThatThrownBy(() -> client.findAssetLinks("urn:x:aas:1")).isInstanceOf(ServerErrorException.class);
    }

    @Test
    void postSendsLinksAndReturnsCreatedLinks() {
        wm.stubFor(post(LINKS_PATH).willReturn(aResponse().withStatus(201)
                .withHeader("Content-Type", "application/json").withBody(LINKS_JSON)));

        var created = client.postAssetLinks("urn:x:aas:1", List.of(serial("sn-1"), globalAssetId("urn:asset:1")));

        assertThat(created).extracting(SpecificAssetId::getValue).containsExactly("sn-1", "urn:asset:1");
        wm.verify(postRequestedFor(urlEqualTo(LINKS_PATH))
                .withHeader("Content-Type", containing("application/json"))
                .withRequestBody(equalToJson(LINKS_JSON)));
    }

    @Test
    void postSendsExternalSubjectId() {
        wm.stubFor(post(LINKS_PATH).willReturn(aResponse().withStatus(201)
                .withHeader("Content-Type", "application/json").withBody("[]")));

        client.postAssetLinks("urn:x:aas:1", List.of(AssetIds.withExternalSubject("serial", "sn-1", "urn:ext")));

        wm.verify(postRequestedFor(urlEqualTo(LINKS_PATH))
                .withRequestBody(matchingJsonPath("$[0].externalSubjectId.type", equalTo("ExternalReference")))
                .withRequestBody(matchingJsonPath("$[0].externalSubjectId.keys[0].value", equalTo("urn:ext"))));
    }

    @Test
    void postConflictIsThrown() {
        wm.stubFor(post(LINKS_PATH).willReturn(aResponse().withStatus(409)));

        assertThatThrownBy(() -> client.postAssetLinks("urn:x:aas:1", List.of(serial("sn-1"))))
                .isInstanceOf(ConflictException.class);
    }

    @Test
    void replacePostsDeletesAndPostsAgainOnConflict() {
        wm.stubFor(post(LINKS_PATH).inScenario("replace").whenScenarioStateIs(STARTED)
                .willReturn(aResponse().withStatus(409)).willSetStateTo("conflicted"));
        wm.stubFor(post(LINKS_PATH).inScenario("replace").whenScenarioStateIs("conflicted")
                .willReturn(aResponse().withStatus(201).withHeader("Content-Type", "application/json")
                        .withBody("[{\"name\":\"serial\",\"value\":\"sn-2\"}]")));
        wm.stubFor(delete(LINKS_PATH).willReturn(noContent()));

        var result = client.replaceAssetLinks("urn:x:aas:1", List.of(serial("sn-2")));

        assertThat(result).extracting(SpecificAssetId::getValue).containsExactly("sn-2");
        wm.verify(2, postRequestedFor(urlEqualTo(LINKS_PATH))
                .withRequestBody(equalToJson("[{\"name\":\"serial\",\"value\":\"sn-2\"}]")));
        wm.verify(1, deleteRequestedFor(urlEqualTo(LINKS_PATH)));
    }

    @Test
    void replaceContinuesWhenLinksVanishedConcurrently() {
        wm.stubFor(post(LINKS_PATH).inScenario("replace").whenScenarioStateIs(STARTED)
                .willReturn(aResponse().withStatus(409)).willSetStateTo("conflicted"));
        wm.stubFor(post(LINKS_PATH).inScenario("replace").whenScenarioStateIs("conflicted")
                .willReturn(aResponse().withStatus(201).withHeader("Content-Type", "application/json").withBody("[]")));
        wm.stubFor(delete(LINKS_PATH).willReturn(aResponse().withStatus(404)
                .withHeader("Content-Type", "application/json").withBody(BASYX_NOT_FOUND)));

        assertThat(client.replaceAssetLinks("urn:x:aas:1", List.of(serial("sn-2")))).isEmpty();
        wm.verify(2, postRequestedFor(urlEqualTo(LINKS_PATH)));
    }

    @Test
    void replaceWithoutConflictOnlyPosts() {
        wm.stubFor(post(LINKS_PATH).willReturn(aResponse().withStatus(201)
                .withHeader("Content-Type", "application/json").withBody(LINKS_JSON)));

        client.replaceAssetLinks("urn:x:aas:1", List.of(serial("sn-1"), globalAssetId("urn:asset:1")));

        wm.verify(0, deleteRequestedFor(anyUrl()));
    }

    @Test
    void deleteUsesEncodedIdAndTranslatesNotFound() {
        wm.stubFor(delete(LINKS_PATH).willReturn(noContent()));
        client.deleteAssetLinks("urn:x:aas:1");
        wm.verify(deleteRequestedFor(urlEqualTo(LINKS_PATH)));

        wm.stubFor(delete(LINKS_PATH).willReturn(aResponse().withStatus(404)
                .withHeader("Content-Type", "application/json").withBody(BASYX_NOT_FOUND)));
        assertThatThrownBy(() -> client.deleteAssetLinks("urn:x:aas:1"))
                .isInstanceOfSatisfying(AssetLinksNotFoundException.class,
                        e -> assertThat(e.getAasId()).isEqualTo("urn:x:aas:1"));
    }

    // --- Errors and arguments ---------------------------------------------------------------------

    @Test
    void otherErrorsKeepTheirType() {
        var assetIds = List.of(serial("sn-1"));
        wm.stubFor(get(urlPathEqualTo("/lookup/shells")).willReturn(aResponse().withStatus(400)));
        assertThatThrownBy(() -> client.getAllShellIdsByAssetIds(assetIds, PageRequest.unpaged()))
                .isInstanceOf(BadRequestException.class);

        wm.stubFor(get(urlPathEqualTo("/lookup/shells")).willReturn(aResponse().withStatus(401)));
        assertThatThrownBy(() -> client.getAllShellIdsByAssetIds(assetIds, PageRequest.unpaged()))
                .isInstanceOf(UnauthorizedException.class);

        wm.stubFor(get(urlPathEqualTo("/lookup/shells")).willReturn(serverError()));
        assertThatThrownBy(() -> client.getAllShellIdsByAssetIds(assetIds, PageRequest.unpaged()))
                .isInstanceOf(ServerErrorException.class);
    }

    @Test
    void nullArgumentsAreRejectedBeforeAnyRequest() {
        var links = List.of(serial("sn-1"));
        assertThatThrownBy(() -> client.getAllShellIdsByAssetIds(null, PageRequest.unpaged()))
                .isInstanceOf(NullPointerException.class).hasMessage("assetIds");
        assertThatThrownBy(() -> client.getAllShellIdsByAssetIds(links, null))
                .isInstanceOf(NullPointerException.class).hasMessage("pageRequest");
        assertThatThrownBy(() -> client.streamAllShellIdsByAssetIds(null))
                .isInstanceOf(NullPointerException.class).hasMessage("assetIds");
        assertThatThrownBy(() -> client.searchShellIdsByAssetLinks(null, PageRequest.unpaged()))
                .isInstanceOf(NullPointerException.class).hasMessage("assetLinks");
        assertThatThrownBy(() -> client.streamAllShellIdsByAssetLinks(null, 10))
                .isInstanceOf(NullPointerException.class).hasMessage("assetLinks");
        assertThatThrownBy(() -> client.getAssetLinks(null))
                .isInstanceOf(NullPointerException.class).hasMessage("aasId");
        assertThatThrownBy(() -> client.findAssetLinks(null))
                .isInstanceOf(NullPointerException.class).hasMessage("aasId");
        assertThatThrownBy(() -> client.postAssetLinks("urn:x:aas:1", null))
                .isInstanceOf(NullPointerException.class).hasMessage("assetLinks");
        assertThatThrownBy(() -> client.replaceAssetLinks(null, links))
                .isInstanceOf(NullPointerException.class).hasMessage("aasId");
        assertThatThrownBy(() -> client.deleteAssetLinks(null))
                .isInstanceOf(NullPointerException.class).hasMessage("aasId");
        wm.verify(0, anyRequestedFor(anyUrl()));
    }

    @Test
    void invalidAssetIdsAndLinksAreRejectedBeforeAnyRequest() {
        assertThatThrownBy(() -> client.getAllShellIdsByAssetIds(List.of(AssetIds.assetId("serial", " ")),
                PageRequest.unpaged()))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("value");
        assertThatThrownBy(() -> AssetLink.of(" ", "v")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> AssetLink.of("n", "")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> AssetLink.of(null, "v")).isInstanceOf(NullPointerException.class).hasMessage("name");
        wm.verify(0, anyRequestedFor(anyUrl()));
    }

    @Test
    void baseUrlWithPathPrefixIsKept() {
        wm.stubFor(get("/api/v3.0" + LINKS_PATH).willReturn(okJson(LINKS_JSON)));

        var prefixed = AasDiscoveryClient.builder(wm.baseUrl() + "/api/v3.0/").build();

        assertThat(prefixed.getAssetLinks("urn:x:aas:1")).hasSize(2);
    }
}
```

- [ ] **Step 3: Run the test to verify it fails**

Run: `mvn -pl aas.clients.discovery -am test -Dtest=AasDiscoveryClientRequestTest -Dsurefire.failIfNoSpecifiedTests=false -Dgpg.skip=true 2>&1 | grep -E 'Tests run:|FAIL|ERROR|BUILD' | tail -15`
Expected: compilation failure, "cannot find symbol: class AasDiscoveryClient".

- [ ] **Step 4: Create `AssetLink`, the Feign interface and the exception**

`AssetLink.java`:

```java
package org.eclipse.slm.aas.clients.discovery;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.Objects;

/**
 * Name/value pair to search shells with POST {@code /lookup/shellsByAssetLink} (V3.1+). Use
 * {@link #globalAssetId(String)} to search for the global asset id (Constraint AASd-116).
 *
 * @param name  name of the specific asset id, or {@value #GLOBAL_ASSET_ID}
 * @param value value of the specific asset id
 */
public record AssetLink(@JsonProperty("name") String name, @JsonProperty("value") String value) {

    /** Name under which the global asset id is searched. */
    public static final String GLOBAL_ASSET_ID = "globalAssetId";

    public AssetLink {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(value, "value");
        if (name.isBlank()) {
            throw new IllegalArgumentException("name must not be blank");
        }
        if (value.isBlank()) {
            throw new IllegalArgumentException("value must not be blank");
        }
    }

    public static AssetLink of(String name, String value) {
        return new AssetLink(name, value);
    }

    /** Link that matches shells whose global asset id is {@code value}. */
    public static AssetLink globalAssetId(String value) {
        return new AssetLink(GLOBAL_ASSET_ID, value);
    }
}
```

`AasDiscoveryApi.java`:

```java
package org.eclipse.slm.aas.clients.discovery;

import feign.Headers;
import feign.Param;
import feign.RequestLine;
import org.eclipse.digitaltwin.aas4j.v3.model.SpecificAssetId;
import org.eclipse.slm.aas.clients.core.paging.PagedResultDto;

import java.util.List;

/**
 * Raw HTTP binding; identifiers and {@code assetIds} are already Base64URL-encoded. {@code assetIds} must be
 * {@code null} rather than empty. Use {@link AasDiscoveryClient}.
 */
interface AasDiscoveryApi {

    @RequestLine("GET /lookup/shells?assetIds={assetIds}&limit={limit}&cursor={cursor}")
    PagedResultDto<String> getAllShellIdsByAssetLink(@Param("assetIds") List<String> assetIds,
                                                    @Param("limit") Integer limit,
                                                    @Param("cursor") String cursor);

    @RequestLine("POST /lookup/shellsByAssetLink?limit={limit}&cursor={cursor}")
    @Headers("Content-Type: application/json")
    PagedResultDto<String> searchAllShellIdsByAssetLink(@Param("limit") Integer limit,
                                                       @Param("cursor") String cursor,
                                                       List<AssetLink> assetLinks);

    @RequestLine("GET /lookup/shells/{aasIdentifier}")
    List<SpecificAssetId> getAllAssetLinksById(@Param("aasIdentifier") String aasIdentifier);

    @RequestLine("POST /lookup/shells/{aasIdentifier}")
    @Headers("Content-Type: application/json")
    List<SpecificAssetId> postAllAssetLinksById(@Param("aasIdentifier") String aasIdentifier,
                                                List<SpecificAssetId> assetLinks);

    @RequestLine("DELETE /lookup/shells/{aasIdentifier}")
    void deleteAllAssetLinksById(@Param("aasIdentifier") String aasIdentifier);
}
```

`AssetLinksNotFoundException.java`:

```java
package org.eclipse.slm.aas.clients.discovery;

import org.eclipse.slm.aas.clients.core.error.NotFoundException;

/**
 * Thrown when the discovery service answers 404 for the asset links of a shell (get, delete, or the delete step
 * of {@code replaceAssetLinks}). Carries the requested shell id.
 */
public class AssetLinksNotFoundException extends NotFoundException {

    private final String aasId;

    /**
     * @param aasId  the (raw, not encoded) id of the shell whose asset links were not found
     * @param source the underlying 404 error; its status, messages and cause are preserved
     */
    public AssetLinksNotFoundException(String aasId, NotFoundException source) {
        super("Asset links of shell '" + aasId + "' not found", source);
        this.aasId = aasId;
    }

    /** @return the raw (not encoded) id of the shell whose asset links were not found */
    public String getAasId() {
        return aasId;
    }
}
```

- [ ] **Step 5: Create the client**

`AasDiscoveryClient.java`:

```java
package org.eclipse.slm.aas.clients.discovery;

import org.eclipse.digitaltwin.aas4j.v3.model.SpecificAssetId;
import org.eclipse.slm.aas.clients.core.client.AbstractAasClient;
import org.eclipse.slm.aas.clients.core.client.AbstractAasClientBuilder;
import org.eclipse.slm.aas.clients.core.error.AasClientException;
import org.eclipse.slm.aas.clients.core.error.ConflictException;
import org.eclipse.slm.aas.clients.core.error.NotFoundException;
import org.eclipse.slm.aas.clients.core.http.AasClientConfig;
import org.eclipse.slm.aas.clients.core.http.AasFeignClientFactory;
import org.eclipse.slm.aas.clients.core.http.IdEncoder;
import org.eclipse.slm.aas.clients.core.paging.Page;
import org.eclipse.slm.aas.clients.core.paging.PageRequest;
import org.eclipse.slm.aas.clients.core.paging.Pages;
import org.eclipse.slm.aas.clients.core.profile.OperationNotSupportedByProfileException;

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Stream;

import static org.eclipse.slm.aas.clients.discovery.AasDiscoveryOperation.*;

/**
 * Client for the AAS Discovery Service API (V3.0 - V3.2, profiles SSP-001 and SSP-002).
 *
 * <p>The discovery service maps specific asset ids ("asset links") to shell ids. Shells are looked up with
 * {@link #getAllShellIdsByAssetIds} (GET {@code /lookup/shells}, all versions, deprecated since V3.1) or
 * {@link #searchShellIdsByAssetLinks} (POST {@code /lookup/shellsByAssetLink}, V3.1+). The asset links of one
 * shell are managed with {@link #getAssetLinks}, {@link #postAssetLinks}, {@link #replaceAssetLinks} and
 * {@link #deleteAssetLinks}.
 *
 * <p>Instances are created with {@link #builder(String)}. Every operation first checks that the active
 * profile supports it and throws {@link OperationNotSupportedByProfileException} without sending a
 * request otherwise. Identifiers passed to this client are raw; Base64URL encoding is done internally.
 * HTTP errors are mapped to subclasses of {@link AasClientException}. Instances are thread-safe.
 *
 * <pre>{@code
 * var client = AasDiscoveryClient.builder("http://localhost:8084")
 *         .detectProfile()
 *         .build();
 * }</pre>
 */
public class AasDiscoveryClient extends AbstractAasClient {

    private final AasDiscoveryApi api;

    AasDiscoveryClient(AasClientConfig config) {
        super(config, List.of(AasDiscoveryProfile.values()));
        this.api = AasFeignClientFactory.create(AasDiscoveryApi.class, config);
    }

    /**
     * Starts building a client.
     *
     * @param baseUrl base URL of the discovery service, including an optional path prefix such as
     *                {@code http://host:8084/api/v3.0}
     * @return a new builder
     */
    public static Builder builder(String baseUrl) {
        return new Builder(baseUrl);
    }

    // --- Lookup by specific asset ids (GET /lookup/shells) ---------------------------------------

    /**
     * Returns one page of the ids of shells linked to the given specific asset ids (GET {@code /lookup/shells}).
     * Each asset id is sent as the Base64URL-encoded JSON of the {@code SpecificAssetId} in its own
     * {@code assetIds} parameter; an empty list sends none. How several asset ids combine is up to the server
     * (BaSyx milestone-15 returns shells that match any of them). Deprecated by the specification since V3.1 in
     * favour of {@link #searchShellIdsByAssetLinks}, but still part of SSP-001. Requires SSP-001 (V3.0+).
     *
     * @param assetIds    the specific asset ids to look up; name and value are required
     * @param pageRequest page size and cursor; use {@link PageRequest#unpaged()} for server defaults
     * @return the page of shell ids, including the cursor of the next page if there is one
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on HTTP or transport errors
     */
    public Page<String> getAllShellIdsByAssetIds(List<SpecificAssetId> assetIds, PageRequest pageRequest) {
        Objects.requireNonNull(assetIds, "assetIds");
        Objects.requireNonNull(pageRequest, "pageRequest");
        require(GET_ALL_SHELL_IDS_BY_ASSET_LINK);
        // Feign renders an empty list as a dangling "?assetIds", so send null instead
        var encoded = assetIds.isEmpty() ? null : assetIds.stream().map(IdEncoder::encodeSpecificAssetId).toList();
        return api.getAllShellIdsByAssetLink(encoded, pageRequest.limit(), pageRequest.cursor()).toPage();
    }

    /**
     * Lazily streams the ids of all shells linked to the given specific asset ids, using the server's default
     * page size. Requires SSP-001 (V3.0+).
     *
     * @param assetIds the specific asset ids to look up
     * @return the stream of shell ids
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      (from the terminal operation) on HTTP or transport errors
     */
    public Stream<String> streamAllShellIdsByAssetIds(List<SpecificAssetId> assetIds) {
        Objects.requireNonNull(assetIds, "assetIds");
        require(GET_ALL_SHELL_IDS_BY_ASSET_LINK);
        return Pages.streamAll(PageRequest.unpaged(), page -> getAllShellIdsByAssetIds(assetIds, page));
    }

    /**
     * Lazily streams the ids of all shells linked to the given specific asset ids, fetching {@code pageSize} per
     * request. Requires SSP-001 (V3.0+).
     *
     * @param assetIds the specific asset ids to look up
     * @param pageSize number of ids requested per page
     * @return the stream of shell ids
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      (from the terminal operation) on HTTP or transport errors
     */
    public Stream<String> streamAllShellIdsByAssetIds(List<SpecificAssetId> assetIds, int pageSize) {
        Objects.requireNonNull(assetIds, "assetIds");
        require(GET_ALL_SHELL_IDS_BY_ASSET_LINK);
        return Pages.streamAll(PageRequest.of(pageSize), page -> getAllShellIdsByAssetIds(assetIds, page));
    }

    // --- Search by asset links (POST /lookup/shellsByAssetLink, V3.1+) ---------------------------

    /**
     * Returns one page of the ids of shells linked to the given asset links (POST
     * {@code /lookup/shellsByAssetLink}). Requires SSP-001 or SSP-002, V3.1+.
     *
     * @param assetLinks  the name/value pairs to search for; {@link AssetLink#globalAssetId(String)} searches the
     *                    global asset id
     * @param pageRequest page size and cursor; use {@link PageRequest#unpaged()} for server defaults
     * @return the page of shell ids, including the cursor of the next page if there is one
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on HTTP or transport errors
     */
    public Page<String> searchShellIdsByAssetLinks(List<AssetLink> assetLinks, PageRequest pageRequest) {
        Objects.requireNonNull(assetLinks, "assetLinks");
        Objects.requireNonNull(pageRequest, "pageRequest");
        require(SEARCH_ALL_SHELL_IDS_BY_ASSET_LINK);
        return api.searchAllShellIdsByAssetLink(pageRequest.limit(), pageRequest.cursor(), List.copyOf(assetLinks))
                .toPage();
    }

    /**
     * Lazily streams the ids of all shells linked to the given asset links, using the server's default page
     * size. Requires SSP-001 or SSP-002, V3.1+.
     *
     * @param assetLinks the name/value pairs to search for
     * @return the stream of shell ids
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      (from the terminal operation) on HTTP or transport errors
     */
    public Stream<String> streamAllShellIdsByAssetLinks(List<AssetLink> assetLinks) {
        Objects.requireNonNull(assetLinks, "assetLinks");
        require(SEARCH_ALL_SHELL_IDS_BY_ASSET_LINK);
        return Pages.streamAll(PageRequest.unpaged(), page -> searchShellIdsByAssetLinks(assetLinks, page));
    }

    /**
     * Lazily streams the ids of all shells linked to the given asset links, fetching {@code pageSize} per request.
     * Requires SSP-001 or SSP-002, V3.1+.
     *
     * @param assetLinks the name/value pairs to search for
     * @param pageSize   number of ids requested per page
     * @return the stream of shell ids
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      (from the terminal operation) on HTTP or transport errors
     */
    public Stream<String> streamAllShellIdsByAssetLinks(List<AssetLink> assetLinks, int pageSize) {
        Objects.requireNonNull(assetLinks, "assetLinks");
        require(SEARCH_ALL_SHELL_IDS_BY_ASSET_LINK);
        return Pages.streamAll(PageRequest.of(pageSize), page -> searchShellIdsByAssetLinks(assetLinks, page));
    }

    // --- Asset links of one shell (/lookup/shells/{aasIdentifier}) --------------------------------

    /**
     * Returns the specific asset ids linked to a shell. Since V3.1 the global asset id is included with the name
     * {@code globalAssetId}. Requires SSP-001 (V3.0+) or SSP-002 (V3.1+).
     *
     * @param aasId raw (not encoded) id of the shell
     * @return the asset links of the shell
     * @throws AssetLinksNotFoundException             if the service has no asset links for this shell
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on other HTTP or transport errors
     */
    public List<SpecificAssetId> getAssetLinks(String aasId) {
        Objects.requireNonNull(aasId, "aasId");
        require(GET_ALL_ASSET_LINKS_BY_ID);
        try {
            return api.getAllAssetLinksById(IdEncoder.encode(aasId));
        } catch (NotFoundException e) {
            throw new AssetLinksNotFoundException(aasId, e);
        }
    }

    /**
     * Like {@link #getAssetLinks(String)}, but returns empty on 404. Other errors are thrown. Requires SSP-001
     * (V3.0+) or SSP-002 (V3.1+).
     *
     * @param aasId raw (not encoded) id of the shell
     * @return the asset links, or empty if the service answered 404
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on HTTP errors other than 404, or transport errors
     */
    public Optional<List<SpecificAssetId>> findAssetLinks(String aasId) {
        Objects.requireNonNull(aasId, "aasId");
        try {
            return Optional.of(getAssetLinks(aasId));
        } catch (AssetLinksNotFoundException e) {
            return Optional.empty();
        }
    }

    /**
     * Links specific asset ids to a shell. V3.0 to V3.1.2 servers (and BaSyx milestone-15) answer 409 if the shell
     * already has asset links; V3.1.3+ servers replace them. Use {@link #replaceAssetLinks} to replace on any
     * version. Requires SSP-001 (V3.0+).
     *
     * @param aasId      raw (not encoded) id of the shell
     * @param assetLinks the specific asset ids to link
     * @return the asset links as stored by the server
     * @throws ConflictException                       if the shell already has asset links (V3.0 semantics)
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on other HTTP or transport errors
     */
    public List<SpecificAssetId> postAssetLinks(String aasId, List<SpecificAssetId> assetLinks) {
        Objects.requireNonNull(aasId, "aasId");
        Objects.requireNonNull(assetLinks, "assetLinks");
        require(POST_ALL_ASSET_LINKS_BY_ID);
        return api.postAllAssetLinksById(IdEncoder.encode(aasId), List.copyOf(assetLinks));
    }

    /**
     * Replaces the asset links of a shell: POST, and on 409 DELETE followed by a second POST. A 404 of the DELETE
     * (links removed concurrently) is ignored. <b>Not atomic:</b> between DELETE and the second POST the shell
     * has no asset links, and a concurrent writer can make the second POST fail with 409. Requires SSP-001 (V3.0+).
     *
     * @param aasId      raw (not encoded) id of the shell
     * @param assetLinks the specific asset ids the shell shall be linked to
     * @return the asset links as stored by the server
     * @throws ConflictException                       if the second POST still conflicts
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on other HTTP or transport errors
     */
    public List<SpecificAssetId> replaceAssetLinks(String aasId, List<SpecificAssetId> assetLinks) {
        Objects.requireNonNull(aasId, "aasId");
        Objects.requireNonNull(assetLinks, "assetLinks");
        require(POST_ALL_ASSET_LINKS_BY_ID);
        require(DELETE_ALL_ASSET_LINKS_BY_ID);
        try {
            return postAssetLinks(aasId, assetLinks);
        } catch (ConflictException e) {
            try {
                deleteAssetLinks(aasId);
            } catch (AssetLinksNotFoundException ignored) {
                // removed concurrently; the second POST creates them
            }
            return postAssetLinks(aasId, assetLinks);
        }
    }

    /**
     * Removes all asset links of a shell. Requires SSP-001 (V3.0+).
     *
     * @param aasId raw (not encoded) id of the shell
     * @throws AssetLinksNotFoundException             if the service has no asset links for this shell
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on other HTTP or transport errors
     */
    public void deleteAssetLinks(String aasId) {
        Objects.requireNonNull(aasId, "aasId");
        require(DELETE_ALL_ASSET_LINKS_BY_ID);
        try {
            api.deleteAllAssetLinksById(IdEncoder.encode(aasId));
        } catch (NotFoundException e) {
            throw new AssetLinksNotFoundException(aasId, e);
        }
    }

    // --- Builder ----------------------------------------------------------------------------------

    /**
     * Builder for {@link AasDiscoveryClient}. Configure the profile, API version, authentication and HTTP
     * options through the inherited methods, then call {@link #build()}.
     */
    public static final class Builder
            extends AbstractAasClientBuilder<AasDiscoveryProfile, Builder, AasDiscoveryClient> {

        private Builder(String baseUrl) {
            super(baseUrl);
        }

        @Override
        protected Builder self() {
            return this;
        }

        /** Creates the client; with {@code detectProfile()} configured, this queries {@code /description}. */
        @Override
        public AasDiscoveryClient build() {
            return new AasDiscoveryClient(config());
        }
    }
}
```

- [ ] **Step 6: Run the test to verify it passes**

Run: `mvn -pl aas.clients.discovery -am test -Dtest=AasDiscoveryClientRequestTest -Dsurefire.failIfNoSpecifiedTests=false -Dgpg.skip=true 2>&1 | grep -E 'Tests run:|FAIL|ERROR|BUILD' | tail -15`
Expected: 21 tests pass.
If `getAssetLinksTranslatesBasyxNotFound` fails because `getMessages()` is empty, Task 1 is missing from the build: run with `-am` (as above) or install core again.

- [ ] **Step 7: Commit**

```bash
git add aas.clients.discovery/src
git commit -m "feat(discovery-client): Add Discovery client with lookups, asset links and search"
```

---

### Task 12: Discovery profile enforcement and detection tests

**Files:**
- Test: `aas.clients.discovery/src/test/java/org/eclipse/slm/aas/clients/discovery/AasDiscoveryClientProfileTest.java`

- [ ] **Step 1: Write the tests**

```java
package org.eclipse.slm.aas.clients.discovery;

import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import org.eclipse.slm.aas.clients.core.paging.PageRequest;
import org.eclipse.slm.aas.clients.core.profile.OperationNotSupportedByProfileException;
import org.eclipse.slm.aas.clients.core.version.ApiVersion;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import java.util.List;

import static com.github.tomakehurst.wiremock.client.WireMock.*;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.eclipse.slm.aas.clients.discovery.AssetIds.serial;

class AasDiscoveryClientProfileTest {

    @RegisterExtension
    static WireMockExtension wm = WireMockExtension.newInstance().options(wireMockConfig().dynamicPort()).build();

    @Test
    void readProfileRejectsWritesAndDeprecatedLookupWithoutSendingRequests() {
        var client = AasDiscoveryClient.builder(wm.baseUrl()).profile(AasDiscoveryProfile.SSP_002_V3_1).build();
        var links = List.of(serial("sn-1"));

        assertThatThrownBy(() -> client.getAllShellIdsByAssetIds(links, PageRequest.unpaged()))
                .isInstanceOf(OperationNotSupportedByProfileException.class);
        assertThatThrownBy(() -> client.streamAllShellIdsByAssetIds(links))
                .isInstanceOf(OperationNotSupportedByProfileException.class);
        assertThatThrownBy(() -> client.postAssetLinks("urn:x:aas:1", links))
                .isInstanceOf(OperationNotSupportedByProfileException.class);
        assertThatThrownBy(() -> client.replaceAssetLinks("urn:x:aas:1", links))
                .isInstanceOf(OperationNotSupportedByProfileException.class);
        assertThatThrownBy(() -> client.deleteAssetLinks("urn:x:aas:1"))
                .isInstanceOf(OperationNotSupportedByProfileException.class);
        assertThat(client.supports(AasDiscoveryOperation.SEARCH_ALL_SHELL_IDS_BY_ASSET_LINK)).isTrue();
        assertThat(client.supports(AasDiscoveryOperation.GET_ALL_ASSET_LINKS_BY_ID)).isTrue();
        wm.verify(0, anyRequestedFor(anyUrl()));
    }

    @Test
    void v30RejectsSearchEvenWithoutProfiles() {
        var client = AasDiscoveryClient.builder(wm.baseUrl()).apiVersion(ApiVersion.V3_0).build();
        var links = List.of(AssetLink.of("serial", "sn-1"));

        assertThatThrownBy(() -> client.searchShellIdsByAssetLinks(links, PageRequest.unpaged()))
                .isInstanceOf(OperationNotSupportedByProfileException.class)
                .hasMessageContaining("requires V3.1");
        assertThatThrownBy(() -> client.streamAllShellIdsByAssetLinks(links, 10))
                .isInstanceOf(OperationNotSupportedByProfileException.class);
        assertThat(client.supports(AasDiscoveryOperation.GET_ALL_SHELL_IDS_BY_ASSET_LINK)).isTrue();
        wm.verify(0, anyRequestedFor(anyUrl()));
    }

    @Test
    void detectsBasyxStyleDescription() {
        wm.stubFor(get("/description").willReturn(okJson("""
                {"profiles":["https://admin-shell.io/aas/API/3/0/DiscoveryServiceSpecification/SSP-001",
                "https://basyx.org/aas/API/3/0/BaSyxServiceSpecification/SSP-001"]}""")));

        var client = AasDiscoveryClient.builder(wm.baseUrl()).detectProfile().build();

        assertThat(client.activeProfiles().profiles()).containsExactly(AasDiscoveryProfile.SSP_001_V3_0);
        assertThat(client.apiVersion()).isEqualTo(ApiVersion.V3_0);
        assertThat(client.supports(AasDiscoveryOperation.POST_ALL_ASSET_LINKS_BY_ID)).isTrue();
        assertThat(client.supports(AasDiscoveryOperation.SEARCH_ALL_SHELL_IDS_BY_ASSET_LINK)).isFalse();
    }

    @Test
    void detectsV31ReadProfile() {
        wm.stubFor(get("/description").willReturn(okJson("""
                {"profiles":["https://admin-shell.io/aas/API/3/1/DiscoveryServiceSpecification/SSP-002"]}""")));

        var client = AasDiscoveryClient.builder(wm.baseUrl()).detectProfile().build();

        assertThat(client.activeProfiles().profiles()).containsExactly(AasDiscoveryProfile.SSP_002_V3_1);
        assertThat(client.supports(AasDiscoveryOperation.SEARCH_ALL_SHELL_IDS_BY_ASSET_LINK)).isTrue();
        assertThat(client.supports(AasDiscoveryOperation.GET_ALL_SHELL_IDS_BY_ASSET_LINK)).isFalse();
    }

    @Test
    void missingDescriptionFallsBackToAllowAll() {
        wm.stubFor(get("/description").willReturn(notFound()));

        var client = AasDiscoveryClient.builder(wm.baseUrl()).detectProfile().build();

        assertThat(client.activeProfiles().isUnrestricted()).isTrue();
        assertThat(client.supports(AasDiscoveryOperation.DELETE_ALL_ASSET_LINKS_BY_ID)).isTrue();
    }
}
```

- [ ] **Step 2: Run the tests**

Run: `mvn -pl aas.clients.discovery -am test -Dtest=AasDiscoveryClientProfileTest -Dsurefire.failIfNoSpecifiedTests=false -Dgpg.skip=true 2>&1 | grep -E 'Tests run:|FAIL|ERROR|BUILD' | tail -15`
Expected: 5 tests pass.

- [ ] **Step 3: Commit**

```bash
git add aas.clients.discovery/src/test
git commit -m "test(discovery-client): Cover profile enforcement and detection"
```

---

### Task 13: Spring factory for the discovery client

**Files:**
- Create: `aas.clients.discovery/src/main/java/org/eclipse/slm/aas/clients/discovery/AasDiscoveryClientFactory.java`
- Test: `aas.clients.discovery/src/test/java/org/eclipse/slm/aas/clients/discovery/AasDiscoveryClientFactoryTest.java`
- Test: `aas.clients.discovery/src/test/java/org/eclipse/slm/aas/clients/discovery/AasDiscoveryClientFactorySpringTest.java`

- [ ] **Step 1: Write the failing tests**

`AasDiscoveryClientFactoryTest.java`:

```java
package org.eclipse.slm.aas.clients.discovery;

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

class AasDiscoveryClientFactoryTest {

    @Test
    void usesConfiguredUrlWithoutDiscovery() {
        var factory = new AasDiscoveryClientFactory("http://configured:8084", (DiscoveryClient) null);

        var client = factory.getClient();

        assertThat(client.baseUrl()).isEqualTo("http://configured:8084");
        assertThat(client.config().auth()).isNull();
    }

    @Test
    void usesDiscoveredInstanceWithPathAndAuth() {
        var discovery = mock(DiscoveryClient.class);
        when(discovery.getInstances(AasDiscoveryClientFactory.DISCOVERY_SERVICE_ID)).thenReturn(List.<ServiceInstance>of(
                new DefaultServiceInstance("i1", "aas-discovery", "disc", 8084, false, Map.of("path", "/api/v3.0"))));
        var auth = new BearerTokenAuthRequestInterceptor("x");

        var client = new AasDiscoveryClientFactory("http://configured", discovery).getClient(auth);

        assertThat(AasDiscoveryClientFactory.DISCOVERY_SERVICE_ID).isEqualTo("aas-discovery");
        assertThat(client.baseUrl()).isEqualTo("http://disc:8084/api/v3.0");
        assertThat(client.config().auth()).isSameAs(auth);
    }

    @Test
    void builderAllowsFurtherConfiguration() {
        var client = new AasDiscoveryClientFactory("http://configured", (DiscoveryClient) null)
                .clientBuilder()
                .profile(AasDiscoveryProfile.SSP_002_V3_1)
                .build();

        assertThat(client.activeProfiles().profiles()).containsExactly(AasDiscoveryProfile.SSP_002_V3_1);
    }
}
```

`AasDiscoveryClientFactorySpringTest.java`:

```java
package org.eclipse.slm.aas.clients.discovery;

import org.junit.jupiter.api.Test;
import org.springframework.cloud.client.discovery.DiscoveryClient;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.core.env.MapPropertySource;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** Wires the factory with plain spring-context (no Boot, no Spring Cloud discovery). */
class AasDiscoveryClientFactorySpringTest {

    @Test
    void factoryBeanUsesConfiguredUrlWithoutDiscoveryClientBean() {
        try (var context = new AnnotationConfigApplicationContext()) {
            context.getEnvironment().getPropertySources().addFirst(new MapPropertySource("test",
                    Map.of("aas.aas-discovery.url", "http://configured-discovery:8084/api/v3.0")));
            context.register(AasDiscoveryClientFactory.class);
            context.refresh();

            assertThat(context.getBeanProvider(DiscoveryClient.class).getIfAvailable()).isNull();
            var client = context.getBean(AasDiscoveryClientFactory.class).getClient();

            assertThat(client.baseUrl()).isEqualTo("http://configured-discovery:8084/api/v3.0");
        }
    }
}
```

- [ ] **Step 2: Run the tests to verify they fail**

Run: `mvn -pl aas.clients.discovery -am test -Dtest='AasDiscoveryClientFactory*Test' -Dsurefire.failIfNoSpecifiedTests=false -Dgpg.skip=true 2>&1 | grep -E 'Tests run:|FAIL|ERROR|BUILD' | tail -15`
Expected: compilation failure, "cannot find symbol: class AasDiscoveryClientFactory".

- [ ] **Step 3: Implement**

`AasDiscoveryClientFactory.java` (`DiscoveryClient` here is Spring Cloud's service discovery, not this module's client):

```java
package org.eclipse.slm.aas.clients.discovery;

import org.eclipse.slm.aas.clients.core.auth.AuthRequestInterceptor;
import org.eclipse.slm.aas.clients.core.spring.ServiceUrlResolver;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.cloud.client.discovery.DiscoveryClient;
import org.springframework.stereotype.Component;

/**
 * Spring entry point. The URL comes from the Spring Cloud discovery service id {@code aas-discovery}
 * (optional metadata {@code path}) or the property {@code aas.aas-discovery.url}.
 */
@Component
public class AasDiscoveryClientFactory {

    public static final String DISCOVERY_SERVICE_ID = "aas-discovery";

    private final String configuredUrl;
    private final DiscoveryClient discoveryClient;

    @Autowired
    public AasDiscoveryClientFactory(@Value("${aas.aas-discovery.url:}") String configuredUrl,
                                     ObjectProvider<DiscoveryClient> discoveryClient) {
        this(configuredUrl, discoveryClient.getIfAvailable());
    }

    public AasDiscoveryClientFactory(String configuredUrl, DiscoveryClient discoveryClient) {
        this.configuredUrl = configuredUrl;
        this.discoveryClient = discoveryClient;
    }

    public AasDiscoveryClient getClient() {
        return clientBuilder().build();
    }

    public AasDiscoveryClient getClient(AuthRequestInterceptor auth) {
        return clientBuilder().auth(auth).build();
    }

    /** Builder with the resolved URL, for profile, timeout or version settings. */
    public AasDiscoveryClient.Builder clientBuilder() {
        return AasDiscoveryClient.builder(
                ServiceUrlResolver.resolve(configuredUrl, discoveryClient, DISCOVERY_SERVICE_ID));
    }
}
```

- [ ] **Step 4: Run the tests to verify they pass**

Run: `mvn -pl aas.clients.discovery -am test -Dtest='AasDiscoveryClientFactory*Test' -Dsurefire.failIfNoSpecifiedTests=false -Dgpg.skip=true 2>&1 | grep -E 'Tests run:|FAIL|ERROR|BUILD' | tail -15`
Expected: 4 tests pass (3 + 1).

- [ ] **Step 5: Commit**

```bash
git add aas.clients.discovery/src
git commit -m "feat(discovery-client): Add Spring client factory"
```

---

### Task 14: Discovery integration tests against BaSyx (Testcontainers)

Needs a running Docker daemon. POST `/lookup/shellsByAssetLink` is only checked for local rejection, because BaSyx milestone-15 does not implement it. Lookups use one asset id at a time, because BaSyx combines several with OR.

**Files:**
- Test: `aas.clients.discovery/src/test/java/org/eclipse/slm/aas/clients/discovery/AasDiscoveryClientIntegrationTest.java`

- [ ] **Step 1: Write the tests**

```java
package org.eclipse.slm.aas.clients.discovery;

import org.eclipse.digitaltwin.aas4j.v3.model.SpecificAssetId;
import org.eclipse.slm.aas.clients.core.error.ConflictException;
import org.eclipse.slm.aas.clients.core.paging.PageRequest;
import org.eclipse.slm.aas.clients.core.profile.DetectionFallback;
import org.eclipse.slm.aas.clients.core.profile.OperationNotSupportedByProfileException;
import org.eclipse.slm.aas.clients.core.version.ApiVersion;
import org.eclipse.slm.aas.testcontainers.AasDiscoveryTestContainer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.eclipse.slm.aas.clients.discovery.AssetIds.assetId;
import static org.eclipse.slm.aas.clients.discovery.AssetIds.globalAssetId;
import static org.eclipse.slm.aas.clients.discovery.AssetIds.serial;

@Testcontainers
class AasDiscoveryClientIntegrationTest {

    @Container
    static final AasDiscoveryTestContainer DISCOVERY = AasDiscoveryTestContainer.builder().build();

    private AasDiscoveryClient client;

    @BeforeEach
    void setUp() {
        client = AasDiscoveryClient.builder(DISCOVERY.getExternalUrl())
                .detectProfile(DetectionFallback.FAIL)
                .build();
    }

    private static String uniqueAasId() {
        return "https://example.com/ids/aas/" + UUID.randomUUID() + "?x=ä";
    }

    private static String uniqueValue() {
        return UUID.randomUUID().toString();
    }

    @Test
    void detectsBasyxProfile() {
        assertThat(client.activeProfiles().profiles()).containsExactly(AasDiscoveryProfile.SSP_001_V3_0);
        assertThat(client.apiVersion()).isEqualTo(ApiVersion.V3_0);
    }

    @Test
    void postGetFindDelete() {
        var aasId = uniqueAasId();
        var value = uniqueValue();

        var created = client.postAssetLinks(aasId, List.of(serial(value), globalAssetId("urn:asset:" + value)));

        assertThat(created).extracting(SpecificAssetId::getName).containsExactly("serial", "globalAssetId");
        assertThat(client.getAssetLinks(aasId)).extracting(SpecificAssetId::getValue)
                .containsExactly(value, "urn:asset:" + value);
        assertThat(client.findAssetLinks(aasId)).isPresent();

        client.deleteAssetLinks(aasId);

        assertThat(client.findAssetLinks(aasId)).isEmpty();
        assertThatThrownBy(() -> client.getAssetLinks(aasId))
                .isInstanceOfSatisfying(AssetLinksNotFoundException.class, e -> {
                    assertThat(e.getAasId()).isEqualTo(aasId);
                    // BaSyx sends a bare message array; core parses it (Task 1)
                    assertThat(e.getMessages()).isNotEmpty();
                });
        assertThatThrownBy(() -> client.deleteAssetLinks(aasId)).isInstanceOf(AssetLinksNotFoundException.class);
    }

    @Test
    void duplicatePostConflictsAndReplaceWorks() {
        var aasId = uniqueAasId();
        client.postAssetLinks(aasId, List.of(serial(uniqueValue())));

        assertThatThrownBy(() -> client.postAssetLinks(aasId, List.of(serial(uniqueValue()))))
                .isInstanceOf(ConflictException.class);

        var replacement = uniqueValue();
        client.replaceAssetLinks(aasId, List.of(serial(replacement)));

        assertThat(client.getAssetLinks(aasId)).extracting(SpecificAssetId::getValue).containsExactly(replacement);

        var freshId = uniqueAasId();
        client.replaceAssetLinks(freshId, List.of(serial(replacement)));
        assertThat(client.getAssetLinks(freshId)).hasSize(1);
    }

    @Test
    void lookupByAssetIdAndGlobalAssetId() {
        var first = uniqueAasId();
        var second = uniqueAasId();
        var firstSerial = uniqueValue();
        var globalId = "urn:asset:" + uniqueValue();
        client.postAssetLinks(first, List.of(serial(firstSerial), globalAssetId(globalId)));
        client.postAssetLinks(second, List.of(serial(uniqueValue())));

        assertThat(client.getAllShellIdsByAssetIds(List.of(serial(firstSerial)), PageRequest.unpaged()).items())
                .containsExactly(first);
        assertThat(client.getAllShellIdsByAssetIds(List.of(globalAssetId(globalId)), PageRequest.unpaged()).items())
                .containsExactly(first);
        assertThat(client.getAllShellIdsByAssetIds(List.of(serial(uniqueValue())), PageRequest.unpaged()).items())
                .isEmpty();
    }

    @Test
    void lookupPagingWithRawIdCursors() {
        var line = uniqueValue();
        var ids = Stream.generate(AasDiscoveryClientIntegrationTest::uniqueAasId).limit(3).toList();
        ids.forEach(id -> client.postAssetLinks(id, List.of(assetId("line", line))));
        var lineId = List.of(assetId("line", line));

        var firstPage = client.getAllShellIdsByAssetIds(lineId, PageRequest.of(1));
        assertThat(firstPage.items()).hasSize(1);
        assertThat(firstPage.nextCursor()).isPresent();

        // BaSyx cursors are raw ids such as "https://example.com/ids/aas/…?x=ä"
        assertThat(client.streamAllShellIdsByAssetIds(lineId, 1)).containsExactlyInAnyOrderElementsOf(ids);
        assertThat(client.streamAllShellIdsByAssetIds(lineId, 3)).containsExactlyInAnyOrderElementsOf(ids);
        assertThat(client.streamAllShellIdsByAssetIds(lineId)).containsExactlyInAnyOrderElementsOf(ids);
    }

    @Test
    void externalSubjectIdRoundTrips() {
        var aasId = uniqueAasId();
        var value = uniqueValue();
        var withSubject = AssetIds.withExternalSubject("serial", value, "urn:ext:" + value);

        client.postAssetLinks(aasId, List.of(withSubject));

        assertThat(client.getAssetLinks(aasId)).singleElement().satisfies(link -> {
            assertThat(link.getValue()).isEqualTo(value);
            // BaSyx milestone-15 drops the reference type; only the keys survive
            assertThat(link.getExternalSubjectId().getKeys()).singleElement()
                    .satisfies(key -> assertThat(key.getValue()).isEqualTo("urn:ext:" + value));
        });
        assertThat(client.getAllShellIdsByAssetIds(List.of(withSubject), PageRequest.unpaged()).items())
                .containsExactly(aasId);
    }

    @Test
    void searchIsRejectedLocallyForV30Server() {
        assertThatThrownBy(() -> client.searchShellIdsByAssetLinks(
                List.of(AssetLink.of("serial", uniqueValue())), PageRequest.unpaged()))
                .isInstanceOf(OperationNotSupportedByProfileException.class);
    }
}
```

- [ ] **Step 2: Run the tests**

Run: `mvn -pl aas.clients.discovery -am test -Dtest=AasDiscoveryClientIntegrationTest -Dsurefire.failIfNoSpecifiedTests=false -Dgpg.skip=true 2>&1 | grep -E 'Tests run:|FAIL|ERROR|BUILD' | tail -15`
Expected: 7 tests pass.
If `lookupPagingWithRawIdCursors` returns duplicates or stops early, check how the raw-id cursor arrives. Probe by hand (fix the client, not the test):

```bash
docker run -d --rm --name disc-probe -p 18084:8084 -e SERVER_PORT=8084 -e BASYX_BACKEND=InMemory eclipsebasyx/aas-discovery:2.0.0-milestone-15
# wait until curl -s localhost:18084/actuator/health answers {"status":"UP"}
b64(){ printf '%s' "$1" | base64 -w0 | tr '+/' '-_' | tr -d '='; }
for i in 1 2 3; do curl -s -X POST "localhost:18084/lookup/shells/$(b64 urn:x:aas:$i)" -H 'Content-Type: application/json' -d '[{"name":"line","value":"L1"}]'; done
curl -s "localhost:18084/lookup/shells?limit=1&assetIds=$(b64 '{"name":"line","value":"L1"}')"
curl -s -G localhost:18084/lookup/shells --data-urlencode limit=1 --data-urlencode cursor=urn:x:aas:1 --data-urlencode "assetIds=$(b64 '{"name":"line","value":"L1"}')"
docker stop disc-probe
```

- [ ] **Step 3: Run the whole module**

Run: `mvn -pl aas.clients.discovery -am verify -Dgpg.skip=true 2>&1 | grep -E 'Tests run:|FAIL|ERROR|BUILD' | tail -5`
Expected: `Tests run: 43, Failures: 0, Errors: 0, Skipped: 0` for the module (6 + 21 + 5 + 4 + 7) and `BUILD SUCCESS`.

- [ ] **Step 4: Commit**

```bash
git add aas.clients.discovery/src/test
git commit -m "test(discovery-client): Add integration tests against BaSyx discovery"
```

---

### Task 15: Update the spec and run the full build

**Files:**
- Modify: `docs/superpowers/specs/2026-12-03-aas-clients-redesign-design.md`

- [ ] **Step 1: Record the SwaggerHub data errors (section 1)**

After the paragraph that starts with `**SwaggerHub data error:**`, insert:

```markdown
**Further SwaggerHub data errors (found in phase 2):**

- `AssetAdministrationShellRegistryServiceSpecification/V3.1.3_SSP-003` and `/V3.2.0_SSP-003` contain the Read profile (SSP-002), not the Bulk profile. The bulk reference is V3.1.2_SSP-003 (an OpenAPI 3.1 document; SwaggerHub refuses `?resolved=true` for it, so fetch it unresolved). V3.2 bulk is taken to equal it.
- `DiscoveryServiceSpecification/V3.2.0_SSP-001` contains the Concept Description Repository Signature profile (`GET /concept-descriptions/{cdIdentifier}/$signed`). Discovery V3.2 SSP-001 is taken to equal V3.1.3_SSP-001.
```

- [ ] **Step 2: Record the naming exception (section 2)**

After the bullet that starts with `- The new client modules reuse the FQCNs of the old `, insert this bullet:

```markdown
- Exception: the new discovery client is `org.eclipse.slm.aas.clients.discovery.AasDiscoveryClient` (old: `…discovery.DiscoveryClient`), because its Spring factory `AasDiscoveryClientFactory` works with Spring Cloud's `DiscoveryClient`. The shell registry keeps the old names `AasRegistryClient` and `AasRegistryClientFactory`.
```

- [ ] **Step 3: Record the property keys (section 3.1)**

After the bullet `- If the discovery client throws, the configured URL is used when one is set.`, insert:

```markdown

Properties and Spring Cloud service ids: `aas.submodel-registry.url` / `submodel-registry`; `aas.aas-registry.url` / `aas-registry` (taken from the old factory); `aas.aas-discovery.url` / `aas-discovery` (new; the old discovery client had no factory).
```

- [ ] **Step 4: Record the error handling decisions (section 3.4)**

After the bullet `- Callers always pass raw identifiers; the client Base64URL-encodes them.`, insert:

```markdown
- Error bodies are parsed as a `Result` or as a bare JSON array of messages; BaSyx discovery (milestone-15) sends the latter.
- Shell registry: a 404 when listing or creating submodel descriptors under a shell maps to `ShellDescriptorNotFoundException`; a 404 for one nested submodel descriptor maps to `ShellSubmodelDescriptorNotFoundException`, which carries both ids (the API does not say which of the two is missing).
- The Discovery Service has no PUT. `AasDiscoveryClient.replaceAssetLinks` POSTs and, on 409, DELETEs (ignoring 404) and POSTs again. It is not atomic.
```

- [ ] **Step 5: Record the shared encoding (section 3.9)**

In the paragraph that starts with `Feign factory (encoder and decoder based on the aas4j JSON serializer`, replace `Base64URL ID encoding, paging,` with:

```markdown
Base64URL ID encoding (including `SpecificAssetId`s for `assetIds` query parameters: Base64URL of their JSON), paging,
```

- [ ] **Step 6: Add section 3.10**

Insert directly before the heading `## 4. Testing`:

```markdown
### 3.10 Registry and discovery specifics (phase 2)

- `GET /shell-descriptors` filters: `assetKind` is sent in spec spelling (`Instance`, `Type`, `NotApplicable`); `assetType` is Base64URL-encoded (BaSyx answers 500 to a raw value; the old client sent it raw).
- `GET /shell-descriptors/$recent-changes` exists only in V3.2 and only in SSP-001 (`RecentChangesFilter`: asset kind, asset type, asset ids, `createdFrom`, `updatedFrom`).
- `assetIds` query parameters are repeated (`assetIds=a&assetIds=b`), each the Base64URL (no padding) of the JSON `SpecificAssetId`. Empty lists are not sent.
- Discovery lookups: `getAllShellIdsByAssetIds` (GET `/lookup/shells`, all versions, deprecated since V3.1) and `searchShellIdsByAssetLinks` (POST `/lookup/shellsByAssetLink`, V3.1+). The client does not switch between them. BaSyx milestone-15 implements only the GET and combines several asset ids with OR.
- Cursors are opaque: BaSyx registries return the Base64 of the next id, BaSyx discovery the raw last id.
- Tested only against WireMock, because BaSyx milestone-15 answers 500/404: registry query, bulk and `$recent-changes`; discovery `shellsByAssetLink`.
```

- [ ] **Step 7: Run the whole build**

Run: `mvn clean verify -Dgpg.skip=true 2>&1 | grep -E 'Tests run:.*Fail|Reactor Summary|SUCCESS|FAILURE|BUILD' | tail -25`
Expected: the reactor summary lists `SUCCESS` for every module, including `Eclipse SLM AAS SDK Clients - Shell Registry` and `Eclipse SLM AAS SDK Clients - Discovery`, the old `aas.clients` and `aas.repositories`, and ends with `BUILD SUCCESS`. This needs Docker and takes several minutes.

- [ ] **Step 8: Check that no attribution slipped into commits and nothing unrelated was committed**

Run: `git log main..HEAD --format=%B | grep -ci -E 'co-authored-by|generated with|claude'`
Expected: `0`

Run: `git status --short`
Expected: only `?? .claude/` and `?? docs/superpowers/plans/2026-09-17-aas-operation-invoke.md` (plus the spec, until the next step commits it).

- [ ] **Step 9: Commit**

```bash
git add docs/superpowers/specs/2026-12-03-aas-clients-redesign-design.md
git commit -m "docs: Record phase 2 decisions in clients design spec"
```
