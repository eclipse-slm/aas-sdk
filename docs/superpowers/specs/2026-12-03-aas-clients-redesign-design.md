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
aas.clients.shell-service         → core, submodel-service
aas.clients.shell-repository      → core, shell-service
aas.clients.shell-registry        → core
aas.clients.discovery             → core
aas.clients.aasx-file             → core
aas.clients.concept-description-repository → core
```

A BOM module (`aas.clients.bom`) is created in phase 7, once all clients exist. It must not inherit the root POM, because otherwise importing it would also import the Spring Boot BOM. Because it does not inherit the root POM, it must pin the Feign artifacts (`feign-core`, `feign-jackson`, `feign-form`, `feign-hc5`) to `${feign.version}` itself; otherwise consumers that import the Spring Cloud BOM get Spring Cloud's older Feign.

- Packages: `org.eclipse.slm.aas.clients.<service>` (for example `org.eclipse.slm.aas.clients.submodelrepository`); shared code in `org.eclipse.slm.aas.clients.core`.
- The new client modules reuse the FQCNs of the old `aas.clients` module, for example `org.eclipse.slm.aas.clients.submodelregistry.SubmodelRegistryClientFactory` and `…SubmodelRegistryClient` exist in both. The old `aas.clients` module and the new client modules therefore must not be on the same classpath: whichever class loads first wins, and the other module breaks at runtime. Consumers migrate completely, in one step, from `aas.clients` to the new modules.
- Deliberate exception to this rule: the new discovery client is `org.eclipse.slm.aas.clients.discovery.AasDiscoveryClient` (old: `…discovery.DiscoveryClient`) with the Spring factory `AasDiscoveryClientFactory`. The old class name clashes with Spring Cloud's `org.springframework.cloud.client.discovery.DiscoveryClient`, which the factory uses, so the new module does not reuse it. Consumers must rename the class when they migrate. The shell registry keeps the old names `AasRegistryClient` and `AasRegistryClientFactory`.
- Feign versions are pinned in the root `<dependencyManagement>` (`feign-core`, `feign-jackson`, `feign-slf4j`, `feign-hc5`, `feign-form` at `${feign.version}`), because the imported `spring-cloud-dependencies` manages an older Feign that would otherwise win in downstream modules. Modules declare Feign dependencies without a version.
- The old `aas.clients` module is removed together with all `basyx.*-client*` dependencies.
- DTOs in `aas.model` that only the clients use (result types, filters, client exceptions) move into the respective client module. Types still needed by `aas.repositories` stay in `aas.model`.
- Dependencies of `core`: `feign-core`, `feign-jackson`, `feign-hc5` (Apache HttpClient 5, 5.4 or later, since phase 4, because Feign's default client rejects PATCH), `feign-form` (multipart, since phase 4), aas4j `dataformat-json`, `spring-context`, `spring-cloud-commons`, `slf4j-api`. **Not** `spring-cloud-starter-openfeign`, no BaSyx. `spring-security-oauth2-resource-server` and `spring-security-oauth2-jose` are optional dependencies (only for `JwtAuthenticationTokenAuthRequestInterceptor`); the `Jwt` class lives in jose, which resource-server declares only as optional.
- Repository and shell clients reuse service clients: the superpaths `/submodels/{id}/…` (Submodel Repository), `/aas/submodels/{id}/…` (AAS Service) and `/shells/{id}/submodels/{id}/…` (AAS Repository) *are* the Submodel Service API, and `/shells/{id}/…` is the AAS Service API. `SubmodelServiceClient.boundTo(rootConfig, submodelPath, activeProfiles)` and `AasServiceClient.boundTo(rootConfig, shellPath, activeProfiles)` create clients bound to such a path without sending a request; `AasServiceClient.submodel(id)` returns a bound `SubmodelServiceClient`. Therefore `shell-service` depends on `submodel-service` (decided in phase 4; see 3.11).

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

- `Modifiers` (record in `core.modifier`) holds `Level` (`DEEP`, `CORE`) and `Extent` (`WITH_BLOB_VALUE`, `WITHOUT_BLOB_VALUE`); a `null` component is not sent, so the server applies the spec defaults (`deep`, `withoutBlobValue`). `Modifiers.defaults()` sends nothing. Overloads that take `Modifiers` exist where the spec allows a choice: normal GETs, `$value` GETs and `$path` GETs (level only). Modifiers that have only one allowed value (`$reference`: `core`; `PUT`: `deep`; `PATCH`: `core`) are never sent, and `$metadata` takes none. The check against an endpoint is the internal helper `core.http.ModifierChecks`, not a method of the public record.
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

ValueOnly ("Format Value") is defined in IDTA-01002 Part 2 clause 11.4 for V3.0 and in IDTA-01001 Part 1 ("Format Value (Value-Only Serialization) in JSON") from V3.1 on. The JSON alone is ambiguous (for example `{"min":1,"max":2}` may be a `Range` or a collection of two properties). Core therefore provides two ways to handle it, in package `org.eclipse.slm.aas.clients.core.valueonly` (aas4j 2.0.2 has no ValueOnly support, so it is implemented in core):

1. **Generic (default):** `ValueOnly` is an immutable wrapper around a root `ValueNode` with `parse(String)`, `toJson()`, `root()`, and `get(String)`/`find(String)` by idShort path (`"a.b[0].c"`, `"[1]"` for a root list; purely structural navigation). `ValueNode` is a sealed tree of records: `ObjectValue` (keeps member order, equality ignores it), `ListValue`, `ScalarValue` (`TextValue`, `NumberValue` with an exact `BigDecimal`, `BooleanValue`) and `NullValue`, with `get(String)`, `get(int)`, `find`, `has` (a single member key, not an idShort path; `find` is empty for non-objects), `size`, `isObject()` …, `asText()`, `asInt()`, `asLong()`, `asBigInteger()`, `asDecimal()`, `asDouble()` (also `INF`, `+INF`, `-INF`, `NaN` texts) and `asBoolean()`. The numeric and boolean accessors also parse text, because BaSyx sends every property value as a string. A package-private Jackson streaming codec keeps numbers exact and rejects duplicate keys. `ValueNode` and `ValueOnly` depend neither on Feign nor on aas4j. This always works.
2. **Typed:** `ValueOnlyMapper` (immutable; `create()` for the latest version, `forVersion(ApiVersion)`, `withPropertyValuesAsStrings(boolean)`, `withLegacyAnnotationKey(boolean)`):
   - `toValueOnly(Submodel)` gives the object keyed by idShort, `toValueOnly(SubmodelElement)` the **bare** value of one element (`5000`, not `{"idShort": 5000}`; spec and BaSyx agree), `toValueOnly(List<? extends SubmodelElement>)` one object keyed by idShort (operation arguments).
   - `applyValues(Submodel | T extends SubmodelElement | List<? extends SubmodelElement>, ValueOnly)` merges the values onto a **deep copy** of a reference model and never modifies the reference. The reference must have the full element structure: a normal GET or a template. `$metadata` is not enough for submodels, collections, lists, entities and annotated relationships, because format "Metadata" leaves out their children.
   - Errors: `ValueOnlyMappingException` with `getIdShortPath()` (e.g. `Coll.L[1]`; empty for the root) for unknown idShorts, unknown members of composite values, keys of Operations/Capabilities, JSON types that do not fit, invalid `xs:` values, invalid Base64 or references, and lists longer than the reference. Members missing from the payload keep their reference value; JSON `null` clears a value. Reference asset ids keep their `semanticId`, `supplementalSemanticIds` and `externalSubjectId` metadata. References in a payload are validated strictly: only `type`, `keys` and `referredSemanticId` are allowed, `keys` must not be empty and enum values must be valid. Null texts in a MultiLanguageProperty are rejected.

Rules (details and sources in the phase 3 plan):

- Property and Range values get the JSON type of their `valueType`: numeric `xs:` types → number, `xs:boolean` → boolean (`1`/`0` converted), everything else → string. `INF`/`NaN` cannot be written. JSON numbers are read back as exact integer digits (integer types), plain decimals (`xs:decimal`) or `BigDecimal.toString()` (`xs:double`/`xs:float`); JSON strings are accepted for every type but validated for numeric and boolean types. Numbers are bounded (`abs(scale) <= 1000`); larger scales are written in exponent form. Derived integer types (`xs:byte`, `xs:short`, `xs:int`, `xs:unsignedByte`, `xs:positiveInteger`, …) are range-checked. For integer types, JSON numbers are accepted if integral (`5000.0` is read as `5000`, `5000.5` is rejected); text must use the `xs:` lexical form (`"5000.0"` is not a valid `xs:int`). Writing stays canonical.
- Inside objects, elements without a value, Operations and Capabilities are left out; collections and lists are always written (`{}`/`[]`). Inside lists every item is written (`null` for a Property without value) so that indices stay stable (V3.2 rule, applied to all versions). A list of Operations is left out.
- MultiLanguageProperty: `[{"de":"…"},{"en":"…"}]` (reading also accepts one object with several languages). File/Blob: `{"contentType","value"}`, Blob value Base64 (line breaks of wrapped Base64 are removed before strict decoding; other whitespace is rejected), missing parts left out. References in format "Normal". Entity `globalAssetId` is a string; `specificAssetIds` are written as `{"<name>":"<value>"}` plus `externalSubjectId` when set and read in that form or in format "Normal". This is a deliberate decision: it follows the OpenAPI schemas (`SpecificAssetIdValue`) and BaSyx, not the Part 1 text, which describes format "Normal" (BaSyx misreads that form on PATCH).
- **Versions:** V3.0 writes Entity `statements` and AnnotatedRelationshipElement `annotations` as lists of one-member objects; V3.1 and later as one object. Reading accepts both on every version, plus the legacy key `annotation`. The mapper gets the version as a parameter because the client knows its active `ApiVersion`; the payload cannot tell.
- `withPropertyValuesAsStrings(true)` writes `"5000"` instead of `5000`, for servers that reject typed values (BaSyx milestone-15).
- `withLegacyAnnotationKey(true)` writes AnnotatedRelationshipElement annotations under the pre-V3.0.2 key `annotation` instead of `annotations`, in the shape of the API version, for servers that need it (BaSyx milestone-15). Off by default; reading accepts both keys either way.
- Jackson and Feign: `AasJson.create()` registers a module (`ValueOnlyJackson.module()`, package-private implementation on the same streaming codec) that (de)serializes `ValueOnly` and every `ValueNode` type exactly, also as fields of DTOs such as `OperationRequestValueOnly` (3.8); numbers stay `BigDecimal`, also when Jackson buffers tokens. JSON `null` gives `ValueOnly(NullValue)`, a missing property `null`. `AasDecoder` and `AasJsonEncoder` therefore need no special case: a `ValueOnly` response with an empty body (204) is `null`, a JSON `null` body is `ValueOnly(NullValue)`, and `ValueOnly` bodies are written exactly as `toJson()` (see 3.9).

Covered element types: Property, MultiLanguageProperty, Range, File, Blob, ReferenceElement, RelationshipElement, AnnotatedRelationshipElement, Entity, SubmodelElementCollection, SubmodelElementList, BasicEventElement. Operation and Capability have no values in the ValueOnly format.

**BaSyx milestone-15 deviations (relevant for phase 4 tests):** `GET /submodels/{id}/$value` answers 500 if the submodel contains an Operation or Capability; Property values are always strings and `null` is sent for missing values; Blob values are raw text, not Base64 (the mapper rejects them, so `applyValues` fails for a whole BaSyx m15 submodel that contains a Blob; phase 4 integration tests therefore use submodels without Blobs for `$value` round trips, or test Blob separately against WireMock); `referredSemanticId` is dropped; ARE uses the key `annotation` and Entity `statements` the V3.0 list form. `PATCH …/$value` accepts only string property values and only the key `annotation`, needs all children of collections, entities and annotated relationships (and partially applies failed requests), cannot patch lists (501/500), misreads Normal-form specific asset ids, and `PATCH /submodels/{id}/$value` expects normal SubmodelElements and replaces all elements. Phase 4 patches BaSyx per element with `ValueOnlyMapper.forVersion(V3_0).withPropertyValuesAsStrings(true).withLegacyAnnotationKey(true)`.

**Phase 4 prerequisite (HTTP client for PATCH):** Feign's default client (`HttpURLConnection`, also used by `InsecureClient`) rejects `PATCH` ("Invalid HTTP method: PATCH"). Before adding `patch…` methods, phase 4 switches the core Feign factory to **`feign-hc5`** (`ApacheHttp5Client`, Apache HttpClient 5). `InsecureClient` (trust-all SSL) is rebuilt on HttpClient 5: an `SSLContext` with a trust-all `X509TrustManager` and `NoopHostnameVerifier`. Connect and read timeouts keep coming from `AasClientConfig`. `feign-hc5` is a new core dependency from phase 4 on (see section 2).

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

- `invokeOperation(idShortPath, OperationRequest)` → `OperationResult`: synchronous, with the aas4j types (`AasJson` writes `clientTimeoutDuration` as `xs:duration`, e.g. `"PT10S"`). `invokeOperationValueOnly(idShortPath, OperationRequestValueOnly)` → `OperationResultValueOnly` (core records in `core.operation`; `inputArguments`/`inoutputArguments`/`outputArguments` are `ValueOnly` objects keyed by idShort, see `ValueOnlyMapper.toValueOnly(List)`; `executionState` uses the core `ExecutionState`, unknown values → `UNKNOWN`).
- `invokeOperationAsync(…)` / `invokeOperationAsyncValueOnly(…)` return an `AsyncHandle` (see 3.7b); V3.1.2+ servers require `clientTimeoutDuration` there. A 2xx other than 202, or a 202 without `Location`, is an `IllegalStateException`. Status and results need the operation's path as well as the handle: `getOperationStatus(idShortPath, handle)` (`AsyncStatus`, redirects not followed), `getOperationResult(idShortPath, handle)`, `getOperationResultValueOnly(idShortPath, handle)`, and `awaitOperationResult[ValueOnly](idShortPath, handle, timeout, pollInterval)`, which delegate to `AsyncResponses.await`. Paths: `…/invoke`, `…/invoke/$value`, `…/invoke-async`, `…/invoke-async/$value`, `…/operation-status/{handleId}`, `…/operation-results/{handleId}[/$value]` (`invoke`, not `$invoke`; the AAS Service spec's spelling `invoke-asnyc` is a typo and is not used).
- `Attachment` (`core.attachment`, immutable) holds the content as `byte[]`, the content type (default `application/octet-stream`) and an optional file name. It is used for `…/attachment` of File elements, the shell thumbnail and `/serialization` results. Uploads are `multipart/form-data` with the parts `fileName` (required; the client throws `IllegalArgumentException` without it; non-ASCII names are sent as UTF-8) and `file` (`feign-form`, `AttachmentCodec.multipartEncoder()`); downloads take the file name from `Content-Disposition` (`filename*` wins over `filename`) and sanitize it: only the part after the last `/` or `\` is kept, control characters are removed, and an empty name, `.` or `..` gives no file name. Content is buffered (downloads are read once, without a second copy): Feign buffers request bodies anyway, and streamed downloads would need `doNotCloseAfterDecode` and caller-side closing. Streaming of large AASX packages is left to phase 6.
- `generateSerialization(aasIds, submodelIds, includeConceptDescriptions, SerializationFormat)` calls `GET /serialization` at the service root (`core.serialization.SerializationApi`); ids are Base64URL-encoded by the client and repeated per id, and an empty list sends no parameter; `SerializationFormat` selects `Accept` (`AASX` is `application/asset-administration-shell-package+xml` before V3.2 and `application/aas+zip` from V3.2).
- **idShort paths are validated** before any request: idShorts matching `[A-Za-z][A-Za-z0-9_-]*` separated by `.`, each optionally followed by list indices `[n]` (non-negative integers). The idShort rule follows the metamodel (AASd-002 in V3.0 and V3.1 allows letters, digits, `_` and `-`, starting with a letter; the server checks the finer points such as a trailing hyphen). Anything else (`/`, `%`, `?`, `#`, whitespace, non-ASCII) is an `IllegalArgumentException`, because Feign would otherwise turn `"Temp/attachment"` or `"a%2Fb"` into a request to another endpoint. The `{idShortPath}` request lines also set `decodeSlash = false`.
- A 404 on any operation that addresses one element by `idShortPath` is a `SubmodelElementNotFoundException` (subclass of `NotFoundException`, with `getIdShortPath()`); this includes a server that lacks the route (e.g. invoke-async). Exception: a 404 from `getOperationStatus`/`getOperationResult[ValueOnly]` (and therefore `await…`) is a plain `NotFoundException`, because an unknown or expired handle cannot be told apart from a missing element there. A 404 on the submodel itself is a plain `NotFoundException`.

### 3.9 Shared utilities in core

Feign factory (encoder and decoder based on the aas4j JSON serializer, error decoder, auth interceptor, Apache HttpClient 5 transport with optional trust-all SSL), Base64URL ID encoding (including `SpecificAssetId`s for `assetIds` query parameters: Base64URL of their JSON), paging, modifiers, ValueOnly (phase 3), profile and version infrastructure, `DescriptionClient`, exception hierarchy, `Attachment`, operation DTOs, `SerializationApi`/`SerializationFormat`, `AasClientConfig.withBaseUrl` for bound clients.

**Feign factory options.** `AasFeignClientFactory.create(apiType, config)` uses `FeignOptions.defaults()`; `create(apiType, config, options)` takes a `FeignOptions` record `(boolean followRedirects, Encoder encoder, Decoder decoder)` with `defaults()` and `withFollowRedirects` / `withEncoder` / `withDecoder`. Examples: async status APIs use `withFollowRedirects(false)`; multipart uploads (phase 4) use `withEncoder(...)`. Error decoder, retry policy (never retry), timeouts, TLS and auth are deliberately not part of the options; they always come from `AasClientConfig`. A record was chosen over a `Consumer<Feign.Builder>` customizer because it exposes only the knobs clients need and cannot accidentally replace the error decoder or retryer.

The default decoder (`AasDecoder`) hands `byte[]`, `String` and `InputStream` return types to Feign's `Decoder.Default`, parses a `ValueOnly` return type with `ValueOnly.parse` (an empty body gives `null`), and hands everything else to Jackson with the AAS mapper. `AasJsonEncoder` writes `ValueOnly` bodies with `ValueOnly.toJson()`, so numbers stay exact. An `Attachment` return type gets the body with its `Content-Type` and the file name from `Content-Disposition`. `InputStream` and `Attachment` results are buffered in memory, because Feign closes the response after decoding; endpoints that must stream large payloads (AASX) need their own decoder plus Feign's `doNotCloseAfterDecode`, to be added in phase 6 if needed.

**HTTP transport.** All Feign targets use `feign-hc5` (`ApacheHttp5Client`) with two shared, pooled HttpClient 5 instances (package-private `HttpClients`): a standard one (`useSystemProperties()`) and a trust-all one for `disableSslCertificateValidation` (trust-all `X509ExtendedTrustManager`, `NoopHostnameVerifier`, `HostnameVerificationPolicy.CLIENT`). Connect and read timeouts and `followRedirects` are applied per request from `Request.Options`; cookies and content compression are disabled. HttpClient 5 re-encodes query values, so `/` in a query value is sent as `%2F` (equivalent).

- **Pool and lease timeout.** Each pool allows 50 connections per host and 200 in total. Waiting for a free connection is limited to 30 s (`RequestConfig.connectionRequestTimeout` as the client's default config; feign-hc5 copies that config per request and overrides only the connect and response timeouts and redirects). It is a constant, not `AasClientConfig.connectTimeout`, because the pool is shared by clients with different configurations and `ApacheHttp5Client` is final. TLS handshakes are limited to 30 s (`TlsConfig.handshakeTimeout`).
- **Retry policy.** Feign's retryer is `NEVER_RETRY`. HttpClient retries an idempotent request (GET, HEAD, PUT, DELETE, OPTIONS, TRACE) exactly once, immediately, after an I/O error such as a connection reset or `NoHttpResponseException` on a stale keep-alive connection (HttpClient's non-retriable errors still apply: timeouts, unknown host, refused connection, TLS errors). POST and PATCH are never retried, and no request is retried because of a response (503 and `Retry-After` are returned to the caller).
- **Behaviour changes compared to `HttpURLConnection`:** cross-host redirects of requests with `Authorization` or `Cookie` are not followed (the 3xx is returned); `http` → `https` redirects are followed; POST becomes GET on 301/302, while 307/308 keep the method; `/` becomes `%2F` in query values; httpclient5 5.4 or later is required.

**Internal classes.** Some classes are public only because client modules in other packages use them: `ProfileResolver`, `AasFeignClientFactory`, `FeignOptions`, `AasDecoder`, `AasJsonEncoder`, `AsyncResponses`, `PagedResultDto`, `QueryResultDto`, `DescriptionApi`, the `AasErrorDecoder` helpers, `ServiceUrlResolver`, `AasJson`, `ValueOnlyJackson`, `AttachmentCodec`, `ModifierChecks`, `SerializationApi`, and the `boundTo` methods of the service clients. Their Javadoc carries the line "<b>Internal:</b> used by client implementations; not part of the public API and may change without notice." Packages are not moved; new infrastructure of this kind gets the same line.

### 3.10 Registry and discovery specifics (phase 2)

- `GET /shell-descriptors` filters: `assetKind` is sent in spec spelling (`Instance`, `Type`, `NotApplicable`); `assetType` is Base64URL-encoded (BaSyx answers 500 to a raw value; the old client sent it raw).
- `GET /shell-descriptors/$recent-changes` exists only in V3.2 and only in SSP-001 (`RecentChangesFilter`: asset kind, asset type, asset ids, `createdFrom`, `updatedFrom`). `RecentChangesFilter` validates and encodes its asset ids at construction, so invalid input fails immediately.
- `assetIds` query parameters are repeated (`assetIds=a&assetIds=b`), each the Base64URL (no padding) of the JSON `SpecificAssetId`. Empty lists are not sent.
- Discovery lookups: `getAllShellIdsByAssetIds` (GET `/lookup/shells`, all versions, deprecated since V3.1) and `searchShellIdsByAssetLinks` (POST `/lookup/shellsByAssetLink`, V3.1+). The client does not switch between them. BaSyx milestone-15 implements only the GET and combines several asset ids with OR.
- The discovery stream methods encode their asset ids, or snapshot their asset links, eagerly at call time, so invalid input fails immediately and every page uses the same filter.
- Cursors are opaque: BaSyx registries return the Base64 of the next id, BaSyx discovery the raw last id.
- Tested only against WireMock, because BaSyx milestone-15 answers 500/404: registry query, bulk and `$recent-changes`; discovery `shellsByAssetLink`.

### 3.11 Service client specifics (phase 4)

- **Bound clients.** `SubmodelServiceClient.builder(serviceUrl)` targets `{serviceUrl}/submodel`; `AasServiceClient.builder(serviceUrl)` targets `{serviceUrl}/aas`. `boundTo(rootConfig, path, activeProfiles)` targets `{root}{path}` (path with Base64URL ids, starting with `/`, no trailing `/`, no query) and uses the given profiles without a `/description` request; `/description` and `/serialization` always go to the root. `submodelUrl()`/`shellUrl()` return the bound URL. `AasServiceClient.boundTo` rejects profiles that are not `AasServiceProfile`s (`IllegalArgumentException`).
- **Shell → submodel nesting (decision).** The 36 operations below `/aas/submodels/{id}` are not duplicated on `AasServiceClient`; `submodel(id)` returns a bound `SubmodelServiceClient` that shares the configuration and checks against the Submodel Service profile of the same level (`AasServiceProfile.submodelProfile()`: SSP-001 → SSP-001, SSP-002 → SSP-002, same version; unrestricted → unrestricted). Rejected alternatives: duplicating the methods with an extra id parameter (36 methods, again in phase 5), and one Feign interface with a variable prefix (Feign cannot express multi-segment path parameters). Not modelled: the nested superpath's small modifier differences (element `PUT` without `level`, element `PATCH` with `deep|core`, element `$value` GET without `extent`). `DeleteSubmodelById` (`DELETE /aas/submodels/{id}`) is `AasServiceClient.deleteSubmodel(id)`. V3.0's `DELETE /aas` (removed in V3.0.1) is intentionally not supported.
- **Profiles.** Submodel Service SSP-001 Full (37 operations), SSP-002 Read (17: every GET except async status/results, plus `/serialization`), SSP-003 Value (`GET /submodel`, `GET /submodel/$value`, `invoke`, `invoke/$value`); AAS Service SSP-001 Full (13 operations including `/serialization` and `DELETE /aas/submodels/{id}`), SSP-002 Read (6 GETs including `/serialization`); the same sets in V3.0, V3.1 and V3.2. `GetSubmodelElementsValueResult.result` is an array up to V3.0.3 and an object from V3.0.4; the client reads both (`SubmodelElementsValuePage`).
- **Streams (scope decision).** `streamAllX()`/`streamAllX(int pageSize)` exist only for the main representations: `streamAllSubmodelElements` and `streamAllSubmodelReferences`. The other paged representations (`$metadata`, `$value`, `$reference`, `$path` of all elements) offer only the page methods; callers that need every page loop over the cursor. This narrows the rule of 3.5 for the service clients.
- **Review hardening.** The transport bounds connection leases (30 s) and TLS handshakes (30 s) and retries idempotent requests once on I/O errors (see 3.9); idShort paths are validated before sending and the `{idShortPath}` request lines use `decodeSlash = false` (see 3.8); server-supplied download file names are sanitized (see 3.8).
- **SwaggerHub (checked for every version and profile entry of both services).** No entry is mislabeled (unlike some registry entries, see 3.10). Defects: Submodel Service `V3.0_SSP-002` is described as "Full profile" but contains the Read paths; `V3.0.2_SSP-001`/`V3.0.2_SSP-002` of the Submodel Service do not resolve (HTTP 422); the AAS Service spells `invoke-asnyc` in every version; V3.0 profile lists are a closed enum of old-style names, open from V3.0.2.
- **BaSyx milestone-15.** Standalone `submodel-service` image: `/description` → `{"profiles":[]}` (detection falls back), whole-submodel `PUT`/`PATCH`/`DELETE` → 405, `$reference`/`$path`/invoke → 404, no `Content-Disposition` on attachments. `aas-environment`: `/description` lists only repository profiles; `level`/`extent` ignored; `$reference`, `$path`, element `$metadata`/`$reference`, `PATCH` of submodels/elements, `invoke/$value`, async invocation → 404/405; elements are paged alphabetically with the Base64URL of the last idShort as cursor; `PATCH …/$value` needs string property values and is not atomic; whole-submodel `PATCH $value` replaces all elements; invoke works only with the qualifier `invocationDelegation` and an allowlisted target host (`BASYX_SUBMODELREPOSITORY_FEATURE_OPERATION_DELEGATION_SECURITY_ALLOWLIST_HOSTS`), sends input + inoutput variables as one array, and answers without `executionState`; thumbnails and `submodel-refs` work under `/shells/{id}`, a duplicate reference → 409 with an empty body; the superpath `/shells/{id}/submodels/{id}` → 404 everywhere (nested access is covered by WireMock tests only).
- **Migration (phases 5 and 7).** The new `org.eclipse.slm.aas.clients.submodelservice.SubmodelServiceClient` has the same FQCN as the old one in `aas.clients`, with a different API; the two must never share a classpath (see §2). The old `SubmodelOperationInvoker` (same package, old module) depends on the old `SubmodelServiceClient`, so it cannot be used with the new module; its replacement is decided in phase 5 and the old class is removed in phase 7.
- **Open questions (for phase 5 and later).** Where the old `SubmodelOperationInvoker` (dispatch between service and repository by descriptor) goes — probably a helper in the phase 5 repository module that takes a submodel descriptor and returns a `SubmodelServiceClient`. Whether bound clients should model the nested-superpath modifier differences (element `PUT` without `level`, element `PATCH` with `deep|core`, element `$value` GET without `extent`): today a bound client under `/aas/submodels/{id}` or `/shells/{id}/submodels/{id}` applies the standalone Submodel Service rules, so it may send a modifier that the nested superpath does not define, or reject one it would accept. Whether AASX downloads need streaming (phase 6).

## 4. Testing

Three levels per client:

1. **Integration tests against BaSyx with Testcontainers** (`aas.test` containers, reused):

| Client | BaSyx container |
|---|---|
| submodel-registry | `submodel-registry-log-mem` |
| shell-registry | `aas-registry-log-mem` |
| discovery | `aas-discovery` |
| submodel-repository, shell-repository | `aas-environment` |
| submodel-service | `submodel-service` image (`SubmodelServiceTestContainer`, submodel loaded from a file), plus `aas-environment` via the `/submodels/{id}` superpath with a bound client and operation delegation to a WireMock server on the host |
| shell-service | `aas-environment` via the `/shells/{id}` superpath (BaSyx has no standalone shell service image; the nested `/shells/{id}/submodels/{id}` superpath answers 404, so nested access is WireMock-only) |
| concept-description-repository | `aas-environment` (contains the CD repository) |
| aasx-file | `aasxfileserver` image (exists for milestone-15) |

   - Container images are pinned to `2.0.0-milestone-15` via `BasyxImages.VERSION` in `aas.test`. Testcontainers is 1.21.4 (1.20.x cannot talk to Docker 29).
   - Containers start once per test class (static `@Container`). Tests use unique IDs so that they stay independent.
   - One test per client checks `detectProfile()` against the real `/description` endpoint, where BaSyx serves the client's own profiles. Exceptions: the shell service (BaSyx has no AAS Service; the environment lists repository profiles), whose detection is tested with WireMock only.
2. **Contract tests with WireMock** (no Docker): request shape (path, Base64URL IDs, query parameters, headers, multipart), V3.1- and V3.2-only endpoints that BaSyx does not support, profile enforcement (exception thrown before the request is sent), the detection fallback, and the mapping of error status codes to exceptions.
3. **Unit tests**: ValueOnly tree, JSON codec and idShort paths; `ValueOnlyMapper` write and apply round trips for all element types on every API version, error cases, and fixtures from the IDTA-01001/IDTA-01002 examples and from recorded BaSyx milestone-15 responses (`aas.clients.core/src/test/resources/valueonly/`); profile URI parsing, profile catalog, paging.

## 5. Implementation phases

Each phase gets its own implementation plan, branch and PR.

1. **Core and pilot client.** New module layout; `core` (config, builder base, `ApiVersion`, `ServiceProfile`, `DescriptionClient`, error decoder and exceptions, paging, query, async/bulk handling, Feign factory); `submodel-registry` client complete, with tests at all three levels.
2. **Registries and discovery:** `shell-registry`, `discovery`.
3. **ValueOnly** in core: serializer, `ValueNode` tree, mapper.
4. **Service clients:** `submodel-service`, `shell-service`; adds `Modifiers` to core (moved here from phase 1), `$attachment` and multipart (`feign-form`), `$value`/`$metadata`, and operation invocation on top of the generic async types. Switches the core Feign client to `feign-hc5` (PATCH support) and rebuilds `InsecureClient` on HttpClient 5 (trust-all `SSLContext`, `NoopHostnameVerifier`; timeouts from `AasClientConfig`). Implemented in two plans: 4a (core additions) and 4b (the two client modules); `shell-service` depends on `submodel-service` (see 3.11).
5. **Repository clients:** `submodel-repository`, `shell-repository` (reusing the service clients).
6. **AASX File Server and Concept Description Repository:** `aasx-file`, `concept-description-repository`.
7. **Cleanup:** remove the old `aas.clients` module and the BaSyx client dependencies; remove the client-only DTOs from `aas.model`; create `aas.clients.bom`; update the README and write migration notes for dependent repositories. The migration notes must state that old `aas.clients` and the new modules share FQCNs (see §2), so a consumer replaces `aas.clients` completely and never uses both. The migration notes must also list the rename of the discovery client: `org.eclipse.slm.aas.clients.discovery.DiscoveryClient` becomes `AasDiscoveryClient` (with the new Spring factory `AasDiscoveryClientFactory`, property `aas.discovery.url`, service id `discovery`), because the old name clashes with Spring Cloud's `DiscoveryClient`.

## 6. Conventions

- Commit messages and PR descriptions contain no AI or co-author attribution.
