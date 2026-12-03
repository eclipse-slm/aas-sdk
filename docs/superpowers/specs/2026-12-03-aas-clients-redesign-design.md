# AAS Clients Redesign — Design

**Date:** 2026-12-03
**Status:** Approved (brainstorming), pending implementation plans per phase

## 1. Goal

Replace the current `aas.clients` module — a mix of hand-written OpenFeign clients and Eclipse BaSyx client wrappers — with a set of self-implemented, modular clients for the AAS Part 2 HTTP APIs. No dependency on BaSyx client libraries remains.

One client (and one Maven module) per service:

| Service | Spec (reference version) |
|---|---|
| Submodel Service | `SubmodelServiceSpecification` V3.1.3_SSP-001 |
| Submodel Repository Service | `SubmodelRepositoryServiceSpecification` V3.1.3_SSP-001 |
| Submodel Registry Service | `SubmodelRegistryServiceSpecification` V3.1.3_SSP-001 |
| Discovery Service | `DiscoveryServiceSpecification` V3.1.3_SSP-001 |
| Asset Administration Shell Service | `AssetAdministrationShellServiceSpecification` V3.1.3_SSP-001 |
| Asset Administration Shell Repository Service | `AssetAdministrationShellRepositoryServiceSpecification` V3.1.3_SSP-001 |
| Asset Administration Shell Registry Service | `AssetAdministrationShellRegistryServiceSpecification` V3.1.3_SSP-001 |
| AASX File Server Service | `AasxFileServerServiceSpecification` V3.1.3_SSP-001 |
| Concept Description Repository Service | `ConceptDescriptionRepositoryServiceSpecification` V3.1.2_SSP-001 (full) and V3.1.3_SSP-002 (query) |

Specs: `https://app.swaggerhub.com/apis/Plattform_i40/<SpecName>/<Version>_<Profile>`. SwaggerHub publishes all profiles of each service for V3.0.x, V3.1.x and V3.2.0. The profile tables (section 3.3) are built from the latest patch version of each minor version.

**SwaggerHub data error:** `ConceptDescriptionRepositoryServiceSpecification/V3.1.3_SSP-001` actually contains the *Asset Administration Shell Service* read profile. For the Concept Description Repository SSP-001 in V3.1, V3.1.2_SSP-001 is used as the reference instead. It has the same endpoints as V3.1.1 and V3.0.4.

**Further SwaggerHub data errors (found in phase 2):**

- `AssetAdministrationShellRegistryServiceSpecification/V3.1.3_SSP-003` and `/V3.2.0_SSP-003` contain the Read profile (SSP-002), not the Bulk profile. The bulk reference is V3.1.2_SSP-003 (an OpenAPI 3.1 document; SwaggerHub refuses `?resolved=true` for it, so fetch it unresolved). V3.2 bulk is taken to equal it.
- `DiscoveryServiceSpecification/V3.2.0_SSP-001` contains the Concept Description Repository Signature profile (`GET /concept-descriptions/{cdIdentifier}/$signed`). Discovery V3.2 SSP-001 is taken to equal V3.1.3_SSP-001.

### Requirements

- Every endpoint and every serialization modifier of every profile of each service is implemented (full coverage, including `$value`, `$metadata`, `$reference`, `$path`, `$attachment`, sync/async operation invocation).
- All API versions from V3.0 onwards are supported (currently V3.0, V3.1 and V3.2; extensible).
- Service profiles are handled: selected manually, detected automatically via `GET /description`, or not restricted at all.
- Spring is a mandatory dependency, but limited to what is strictly needed.
- Tests run against BaSyx components via Testcontainers.

### Non-goals

- Backwards compatibility with the existing `aas.clients` API. Dependent repositories migrate to the new structure in one step.
- Server-side code (`aas.repositories`) is out of scope, apart from keeping the `aas.model` types it still uses.
- Reactive or async (`CompletableFuture`) client APIs. Clients are synchronous.

## 2. Module structure

```
aas.clients.core                  (shared)
aas.clients.submodel-service      → core
aas.clients.submodel-repository   → core, submodel-service
aas.clients.submodel-registry     → core
aas.clients.shell-service         → core
aas.clients.shell-repository      → core, shell-service
aas.clients.shell-registry        → core
aas.clients.discovery             → core
aas.clients.aasx-file             → core
aas.clients.concept-description-repository → core
```

A BOM module (`aas.clients.bom`) is created in phase 7, once all clients exist. It must not inherit the root POM, because otherwise importing it would also import the Spring Boot BOM. Because it does not inherit the root POM, it must pin the Feign artifacts (`feign-core`, `feign-jackson`, and `feign-form` once added) to `${feign.version}` itself; otherwise consumers that import the Spring Cloud BOM get Spring Cloud's older Feign.

- Packages: `org.eclipse.slm.aas.clients.<service>` (for example `org.eclipse.slm.aas.clients.submodelrepository`); shared code in `org.eclipse.slm.aas.clients.core`.
- The new client modules reuse the FQCNs of the old `aas.clients` module, for example `org.eclipse.slm.aas.clients.submodelregistry.SubmodelRegistryClientFactory` and `…SubmodelRegistryClient` exist in both. The old `aas.clients` module and the new client modules therefore must not be on the same classpath: whichever class loads first wins, and the other module breaks at runtime. Consumers migrate completely, in one step, from `aas.clients` to the new modules.
- Deliberate exception to this rule: the new discovery client is `org.eclipse.slm.aas.clients.discovery.AasDiscoveryClient` (old: `…discovery.DiscoveryClient`) with the Spring factory `AasDiscoveryClientFactory`. The old class name clashes with Spring Cloud's `org.springframework.cloud.client.discovery.DiscoveryClient`, which the factory uses, so the new module does not reuse it. Consumers must rename the class when they migrate. The shell registry keeps the old names `AasRegistryClient` and `AasRegistryClientFactory`.
- Feign versions are pinned in the root `<dependencyManagement>` (`feign-core`, `feign-jackson`, `feign-slf4j` at `${feign.version}`), because the imported `spring-cloud-dependencies` manages an older Feign that would otherwise win in downstream modules. Modules declare Feign dependencies without a version.
- The old `aas.clients` module is removed together with all `basyx.*-client*` dependencies.
- DTOs in `aas.model` that only the clients use (result types, filters, client exceptions) move into the respective client module. Types still needed by `aas.repositories` stay in `aas.model`.
- Dependencies of `core`: `feign-core`, `feign-jackson`, aas4j `dataformat-json`, `spring-context`, `spring-cloud-commons`, `slf4j-api`. **Not** `spring-cloud-starter-openfeign`, no BaSyx. `feign-form` is added in phase 4 together with the first multipart endpoint. `spring-security-oauth2-resource-server` and `spring-security-oauth2-jose` are optional dependencies (only for `JwtAuthenticationTokenAuthRequestInterceptor`); the `Jwt` class lives in jose, which resource-server declares only as optional.
- Repository clients reuse service clients: the repository superpath `/submodels/{id}/…` *is* the Submodel Service API, so `SubmodelRepositoryClient.submodel(id)` returns a `SubmodelServiceClient` bound to that submodel (the same applies to shells).

## 3. Core concepts

### 3.1 Configuration and construction

`AasClientConfig` (immutable) holds the base URL, `AuthRequestInterceptor` (the existing auth classes move to core), SSL validation toggle, connect/read timeouts, `ApiVersion`, and `ProfileSelection`.

Each client has a builder:

```java
var client = SubmodelRepositoryClient.builder("http://host/api/v3.0")
        .auth(new BearerTokenAuthRequestInterceptor(token))
        .detectProfile()                                   // or .profile(SubmodelRepositoryProfile.SSP_002_V3_1)
        .build();                                          // detect: one /description call happens here
```

The builder works without Spring. Each module also provides a thin Spring `@Component` `…ClientFactory` that resolves the URL from a property (`aas.<service>.url`) or via Spring Cloud `DiscoveryClient`, as the existing factories do. Discovery details:

- The `path` metadata of the discovered instance is normalised (a leading slash is added; null or blank is ignored).
- The first instance is used, with no load balancing.
- If the discovery client throws, the configured URL is used when one is set.

Properties and Spring Cloud service ids: `aas.submodel-registry.url` / `submodel-registry`; `aas.aas-registry.url` / `aas-registry` (taken from the old factory); `aas.discovery.url` / `discovery` (new; the old discovery client had no factory).

HTTP hardening in core:

- The OAuth2 token fetch has connect/read timeouts (default 10 s / 30 s).
- Client credentials are form-encoded per RFC 6749 §2.3.1.
- The token request is not affected by `disableSslCertificateValidation`.
- Error bodies are read with the response charset and capped at 1 MiB.
- Blank AAS identifiers are rejected (`IllegalArgumentException`).

### 3.2 API versions

- `enum ApiVersion { V3_0, V3_1, V3_2 }`. New versions are added as enum constants.
- Selection: explicit (`.apiVersion(V3_1)`), detected (from the profile URIs of `/description`), or the default: the latest version.
- One public client API per service, independent of the version, using aas4j model types.
- Internally, one version adapter per service: a Feign interface shared by all versions, plus an extending Feign interface for endpoints that differ or exist only in a later version. Calling an endpoint that the active version lacks throws `OperationNotSupportedByProfileException`.

### 3.3 Profiles (approach A: runtime capability check)

- `interface ServiceProfile { ApiVersion version(); String profileId(); Set<? extends ServiceOperation> operations(); String uri(); }`.
- Each client module provides an enum of its profiles per version (for example `SubmodelRepositoryProfile.SSP_001_V3_0`, `SSP_002_V3_1`, …) and an enum of its operations (for example `SubmodelRepositoryOperation.POST_SUBMODEL`). The profile → operations mapping is a static table in code, taken from the specs.
- `ProfileSelection`:
  - `explicit(profile…)`: the given profiles apply.
  - `detect()`: `GET /description` on `build()`. Profile URIs (for example `https://admin-shell.io/aas/API/3/0/SubmodelRepositoryServiceSpecification/SSP-001`) are parsed into version and profile id. Unknown profile URIs are ignored and logged.
  - `none()` (default): every operation is allowed; the server decides.
- If a server reports multiple profiles, the union of their operations applies.
- Profile/version consistency:
  - Explicit profiles must belong to the client's catalog, otherwise `IllegalArgumentException`. They must all have the same API version, and that version must equal a configured `apiVersion`, if there is one. Without a configured version, the profiles' version becomes the active version.
  - Detect: the URIs reported by `/description` are matched against the catalog. URIs that match nothing are logged at DEBUG and ignored. Only matched profiles of the configured version are kept or, without a configured version, those of the highest matched version. If nothing remains, or `/description` fails or returns nothing, the `DetectionFallback` applies.
  - `ProfileUri` parsing never throws on garbage input; scheme and host are case-insensitive.
- Fallback when `/description` is missing, fails, or reports no known profile: configurable `DetectionFallback.ALLOW_ALL_WITH_WARNING` (default) or `FAIL`.
- Every public method first checks its operation against the active profiles and throws `OperationNotSupportedByProfileException` **before** sending a request.
- `client.supports(ServiceOperation)` and `client.activeProfiles()` expose the state.
- Pre-resolved profiles: `AbstractAasClient` also has a constructor `(AasClientConfig, ActiveProfiles)` that skips resolution and sends no request; `profileSelection` and `apiVersion` of the config are then ignored. It is used when one client creates another and already knows the profiles, for example a repository client handing the service client of `/submodels/{id}` the profiles it resolved itself.
- `DescriptionClient` (core) implements `GET /description` and the URI parsing; it is reused by all clients.

### 3.4 Errors

- An `ErrorDecoder` maps HTTP status codes to an exception hierarchy. The base class `AasClientException` carries the status, and the `Result` / `Message` list from the response body when present:
  - `BadRequestException` (400), `UnauthorizedException` (401), `ForbiddenException` (403), `NotFoundException` (404), `ConflictException` (409), `NotImplementedException` (501), `ServerErrorException` (other 5xx), plus the generic `AasClientException`.
  - Resource-specific subclasses where useful (for example `SubmodelNotFoundException extends NotFoundException`).
- `OperationNotSupportedByProfileException` (client-side, no request made).
- `getX(…)` returns the resource or throws. `findX(…)` (single-resource GETs only) returns `Optional<X>`; `Optional.empty()` only for 404. All other errors are thrown and never silently swallowed.
- `upsertX(…)` convenience methods: POST, and on 409, PUT. The PUT path returns the given object, because PUT answers 204. A 404 on that PUT (a concurrent delete) surfaces as the resource-specific NotFound exception.
- Callers always pass raw identifiers; the client Base64URL-encodes them.
- Error bodies are parsed as a `Result` or as a bare JSON array of messages; BaSyx discovery (milestone-15) sends the latter.
- Shell registry: a 404 when listing or creating submodel descriptors under a shell maps to `ShellDescriptorNotFoundException`; a 404 for one nested submodel descriptor maps to `ShellSubmodelDescriptorNotFoundException`, which carries both ids (the API does not say which of the two is missing). `putShellDescriptor` and `upsertShellDescriptor` reject a descriptor without an id before any request.
- The Discovery Service has no PUT, and `AasDiscoveryClient` has no replace operation: V3.0 to V3.1.2 servers answer a second POST with 409, V3.1.3+ servers replace. Callers that need to replace asset links on any version call `deleteAssetLinks` and then `postAssetLinks` themselves (not atomic).

### 3.5 Paging

```java
Page<SubmodelDescriptor> page = client.getAllSubmodelDescriptors(PageRequest.of(100));
page.items(); page.nextCursor();                     // Optional<String>
client.streamAllSubmodelDescriptors(100);            // lazy stream over all pages
```

Each client offers `streamAllX()` and `streamAllX(int pageSize)`. Streaming fails with `IllegalStateException` if the server repeats a cursor.

`Page<T>` and `PageRequest` live in core and map the spec's `paging_metadata.cursor` and the `limit` / `cursor` query parameters.

### 3.6 Serialization modifiers

- `Modifiers` (immutable) holds `Level` (`CORE`, `DEEP`) and `Extent` (`WITH_BLOB_VALUE`, `WITHOUT_BLOB_VALUE`). Defaults follow the spec: `DEEP`, `WITHOUT_BLOB_VALUE`. Every get method has an overload that takes `Modifiers`.
- Modifiers that the spec does not allow for an endpoint cause an `IllegalArgumentException` before the request is sent.
- Each representation has its own method instead of a flag:

| Method | Endpoint | Return type |
|---|---|---|
| `getSubmodel(…)` | normal | aas4j `Submodel` |
| `getSubmodelMetadata(…)` | `/$metadata` | aas4j `Submodel` (no elements) |
| `getSubmodelValue(…)` | `/$value` | `ValueOnly` |
| `getSubmodelReference(…)` | `/$reference` | aas4j `Reference` |
| `getSubmodelPath(…)` | `/$path` | `List<String>` |

  The same applies to SubmodelElements (by `idShortPath`), and to `patch…`, `patch…Value` and `patch…Metadata`.

### 3.7 ValueOnly

The ValueOnly JSON alone is ambiguous (for example `{"min":1,"max":2}` may be a `Range` or a collection of two properties). Core therefore provides two ways to handle it:

1. **Generic (default):** `ValueOnly` wraps a `ValueNode` tree (object / list / scalar) with convenient accessors (`node.get("a").get("b").asText()`). This always works.
2. **Typed:** `ValueOnlyMapper` merges ValueOnly with a reference submodel or element (obtained via `$metadata` or from a template) into aas4j SubmodelElements with their values set. In reverse, it serializes aas4j elements to ValueOnly JSON (used for `PATCH …/$value`).

Covered element types: Property, MultiLanguageProperty, Range, File, Blob, ReferenceElement, RelationshipElement, AnnotatedRelationshipElement, Entity, SubmodelElementCollection, SubmodelElementList, BasicEventElement. Operation and Capability have no values in the ValueOnly format.

### 3.7a Query

`AasQuery` wraps the raw JSON of an AAS Query Language query (`{"$condition": …}`); a typed query builder is out of scope. Query results are returned as `QueryPage<T>` with `items()` (full objects) and `identifiers()` (when `$select: "id"` is used).

### 3.7b Asynchronous requests (bulk operations and operation invocation)

Bulk requests and asynchronous operation invocation share one protocol: the request is answered with 202 Accepted and a `Location` header; a status endpoint answers 200 with a `BaseOperationResult` while running and 302 when done; a result endpoint delivers the outcome. Core `async/` therefore has generic types:

- `AsyncHandle` (handle id from `Location`), `AsyncStatus` (`Running(BaseOperationResult)` / `Finished`), `AsyncTimeoutException`, `ExecutionState`.
- `AsyncResponses`: `toHandle` (202 + `Location`; any other 2xx is a protocol violation and throws `IllegalStateException("expected 202 Accepted, got <status>")`; error statuses go through the error decoder), `toStatus`, and a generic `<R> R await(Supplier<AsyncStatus> status, Supplier<R> result, Duration timeout, Duration pollInterval)`.
- Bulk-specific: `BulkResult` and `AsyncResponses.toBulkResult` (200/204 → success, 400 → rolled back, reported in the result instead of thrown). Operation invocation (phase 4) adds its own result mapping and reuses everything else.
- Client methods for bulk endpoints keep "Bulk" in their names (`getBulkStatus`, `awaitBulkResult`) but use the generic types.

Details:

- The status endpoint is called with redirects disabled. A 204 there means redirects were wrongly followed (`IllegalStateException`).
- A 200 status whose `executionState` is final also ends `await`.
- Unknown `executionState` values map to `UNKNOWN`.
- Handle ids are taken from the last path segment of `Location`; encoded slashes are preserved.

### 3.8 Operations and attachments

- `invokeOperation(idShortPath, InvokeRequest)`: synchronous.
- `invokeOperationAsync(…)` returns an `AsyncHandle` (see 3.7b). It works together with `getOperationStatus(handle)` (returns `AsyncStatus`), `getOperationResult(handle)`, and `awaitOperationResult(handle, timeout, pollInterval)`, which delegates to `AsyncResponses.await`.
- ValueOnly variants: `…/$invoke/$value`, `…/operation-results/{handleId}/$value`.
- `Attachment` (InputStream or `byte[]`, content type, file name) is used for `$attachment` upload and download and for AASX packages. Uploads use multipart (`feign-form`).

### 3.9 Shared utilities in core

Feign factory (encoder and decoder based on the aas4j JSON serializer, error decoder, auth interceptor, optional trust-all SSL), Base64URL ID encoding (including `SpecificAssetId`s for `assetIds` query parameters: Base64URL of their JSON), paging, modifiers (phase 4), ValueOnly (phase 3), profile and version infrastructure, `DescriptionClient`, exception hierarchy, `Attachment` (phase 4).

**Feign factory options.** `AasFeignClientFactory.create(apiType, config)` uses `FeignOptions.defaults()`; `create(apiType, config, options)` takes a `FeignOptions` record `(boolean followRedirects, Encoder encoder, Decoder decoder)` with `defaults()` and `withFollowRedirects` / `withEncoder` / `withDecoder`. Examples: async status APIs use `withFollowRedirects(false)`; multipart uploads (phase 4) use `withEncoder(...)`. Error decoder, retry policy (never retry), timeouts, TLS and auth are deliberately not part of the options; they always come from `AasClientConfig`. A record was chosen over a `Consumer<Feign.Builder>` customizer because it exposes only the knobs clients need and cannot accidentally replace the error decoder or retryer.

The default decoder (`AasDecoder`) hands `byte[]`, `String` and `InputStream` return types to Feign's `Decoder.Default` and everything else to Jackson with the AAS mapper. `InputStream` results are buffered in memory, because Feign closes the response after decoding; endpoints that must stream large payloads (AASX, attachments) need their own decoder plus Feign's `doNotCloseAfterDecode`, to be added in phase 4/6 if needed.

**Internal classes.** Some classes are public only because client modules in other packages use them: `ProfileResolver`, `AasFeignClientFactory`, `FeignOptions`, `AasDecoder`, `AsyncResponses`, `PagedResultDto`, `QueryResultDto`, `DescriptionApi`, the `AasErrorDecoder` helpers, `ServiceUrlResolver`, `AasJson`. Their Javadoc carries the line "<b>Internal:</b> used by client implementations; not part of the public API and may change without notice." Packages are not moved; new infrastructure of this kind gets the same line.

### 3.10 Registry and discovery specifics (phase 2)

- `GET /shell-descriptors` filters: `assetKind` is sent in spec spelling (`Instance`, `Type`, `NotApplicable`); `assetType` is Base64URL-encoded (BaSyx answers 500 to a raw value; the old client sent it raw).
- `GET /shell-descriptors/$recent-changes` exists only in V3.2 and only in SSP-001 (`RecentChangesFilter`: asset kind, asset type, asset ids, `createdFrom`, `updatedFrom`). `RecentChangesFilter` validates and encodes its asset ids at construction, so invalid input fails immediately.
- `assetIds` query parameters are repeated (`assetIds=a&assetIds=b`), each the Base64URL (no padding) of the JSON `SpecificAssetId`. Empty lists are not sent.
- Discovery lookups: `getAllShellIdsByAssetIds` (GET `/lookup/shells`, all versions, deprecated since V3.1) and `searchShellIdsByAssetLinks` (POST `/lookup/shellsByAssetLink`, V3.1+). The client does not switch between them. BaSyx milestone-15 implements only the GET and combines several asset ids with OR.
- The discovery stream methods encode their asset ids, or snapshot their asset links, eagerly at call time, so invalid input fails immediately and every page uses the same filter.
- Cursors are opaque: BaSyx registries return the Base64 of the next id, BaSyx discovery the raw last id.
- Tested only against WireMock, because BaSyx milestone-15 answers 500/404: registry query, bulk and `$recent-changes`; discovery `shellsByAssetLink`.

## 4. Testing

Three levels per client:

1. **Integration tests against BaSyx with Testcontainers** (`aas.test` containers, reused):

| Client | BaSyx container |
|---|---|
| submodel-registry | `submodel-registry-log-mem` |
| shell-registry | `aas-registry-log-mem` |
| discovery | `aas-discovery` |
| submodel-repository, shell-repository | `aas-environment` |
| submodel-service | `submodel-service` image (exists for milestone-15), plus `aas-environment` via the `/submodels/{id}` superpath |
| shell-service | `aas-environment` via the `/shells/{id}` superpath (BaSyx has no standalone shell service image) |
| concept-description-repository | `aas-environment` (contains the CD repository) |
| aasx-file | `aasxfileserver` image (exists for milestone-15) |

   - Container images are pinned to `2.0.0-milestone-15` via `BasyxImages.VERSION` in `aas.test`. Testcontainers is 1.21.4 (1.20.x cannot talk to Docker 29).
   - Containers start once per test class (static `@Container`). Tests use unique IDs so that they stay independent.
   - One test per client checks `detectProfile()` against the real `/description` endpoint.
2. **Contract tests with WireMock** (no Docker): request shape (path, Base64URL IDs, query parameters, headers, multipart), V3.1- and V3.2-only endpoints that BaSyx does not support, profile enforcement (exception thrown before the request is sent), the detection fallback, and the mapping of error status codes to exceptions.
3. **Unit tests**: ValueOnly serializer and mapper (round trips for all element types), profile URI parsing, profile catalog, paging.

## 5. Implementation phases

Each phase gets its own implementation plan, branch and PR.

1. **Core and pilot client.** New module layout; `core` (config, builder base, `ApiVersion`, `ServiceProfile`, `DescriptionClient`, error decoder and exceptions, paging, query, async/bulk handling, Feign factory); `submodel-registry` client complete, with tests at all three levels.
2. **Registries and discovery:** `shell-registry`, `discovery`.
3. **ValueOnly** in core: serializer, `ValueNode` tree, mapper.
4. **Service clients:** `submodel-service`, `shell-service`; adds `Modifiers` to core (moved here from phase 1), `$attachment` and multipart (`feign-form`), `$value`/`$metadata`, and operation invocation on top of the generic async types.
5. **Repository clients:** `submodel-repository`, `shell-repository` (reusing the service clients).
6. **AASX File Server and Concept Description Repository:** `aasx-file`, `concept-description-repository`.
7. **Cleanup:** remove the old `aas.clients` module and the BaSyx client dependencies; remove the client-only DTOs from `aas.model`; create `aas.clients.bom`; update the README and write migration notes for dependent repositories. The migration notes must state that old `aas.clients` and the new modules share FQCNs (see §2), so a consumer replaces `aas.clients` completely and never uses both. The migration notes must also list the rename of the discovery client: `org.eclipse.slm.aas.clients.discovery.DiscoveryClient` becomes `AasDiscoveryClient` (with the new Spring factory `AasDiscoveryClientFactory`, property `aas.discovery.url`, service id `discovery`), because the old name clashes with Spring Cloud's `DiscoveryClient`.

## 6. Conventions

- Commit messages and PR descriptions contain no AI or co-author attribution.
