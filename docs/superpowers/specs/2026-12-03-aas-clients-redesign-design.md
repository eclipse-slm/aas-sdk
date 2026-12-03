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
aas.clients.bom                   (BOM for consumers)
```

- Packages: `org.eclipse.slm.aas.clients.<service>` (for example `org.eclipse.slm.aas.clients.submodelrepository`); shared code in `org.eclipse.slm.aas.clients.core`.
- The old `aas.clients` module is removed together with all `basyx.*-client*` dependencies.
- DTOs in `aas.model` that only the clients use (result types, filters, client exceptions) move into the respective client module. Types still needed by `aas.repositories` stay in `aas.model`.
- Dependencies of `core`: `feign-core`, `feign-jackson`, `feign-form`, aas4j `dataformat-json`, `spring-context`, `spring-cloud-commons`, `slf4j-api`. **Not** `spring-cloud-starter-openfeign`, no BaSyx.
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

The builder works without Spring. Each module also provides a thin Spring `@Component` `…ClientFactory` that resolves the URL from a property (`aas.<service>.url`) or via Spring Cloud `DiscoveryClient`, as the existing factories do.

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
- Fallback when `/description` is missing, fails, or reports no known profile: configurable `DetectionFallback.ALLOW_ALL_WITH_WARNING` (default) or `FAIL`.
- Every public method first checks its operation against the active profiles and throws `OperationNotSupportedByProfileException` **before** sending a request.
- `client.supports(ServiceOperation)` and `client.activeProfiles()` expose the state.
- `DescriptionClient` (core) implements `GET /description` and the URI parsing; it is reused by all clients.

### 3.4 Errors

- An `ErrorDecoder` maps HTTP status codes to an exception hierarchy. The base class `AasClientException` carries the status, and the `Result` / `Message` list from the response body when present:
  - `BadRequestException` (400), `UnauthorizedException` (401), `ForbiddenException` (403), `NotFoundException` (404), `ConflictException` (409), `NotImplementedException` (501), `ServerErrorException` (other 5xx), plus the generic `AasClientException`.
  - Resource-specific subclasses where useful (for example `SubmodelNotFoundException extends NotFoundException`).
- `OperationNotSupportedByProfileException` (client-side, no request made).
- `getX(…)` returns the resource or throws. `findX(…)` (single-resource GETs only) returns `Optional<X>`; `Optional.empty()` only for 404. All other errors are thrown and never silently swallowed.
- `upsertX(…)` convenience methods: POST, and on 409, PUT.
- Callers always pass raw identifiers; the client Base64URL-encodes them.

### 3.5 Paging

```java
Page<Submodel> page = client.getAllSubmodels(SubmodelFilter.bySemanticId(ref), PageRequest.of(100));
page.items(); page.nextCursor();                    // Optional<String>
client.getAllSubmodels(filter).streamAll();         // lazy stream over all pages
```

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

### 3.8 Operations and attachments

- `invokeOperation(idShortPath, InvokeRequest)`: synchronous.
- `invokeOperationAsync(…)` returns an `OperationHandle`. It works together with `getOperationStatus(handle)`, `getOperationResult(handle)`, and `awaitResult(handle, timeout)`, which polls the status at an interval until the result is available.
- ValueOnly variants: `…/$invoke/$value`, `…/operation-results/{handleId}/$value`.
- `Attachment` (InputStream or `byte[]`, content type, file name) is used for `$attachment` upload and download and for AASX packages. Uploads use multipart (`feign-form`).

### 3.9 Shared utilities in core

Feign factory (encoder and decoder based on the aas4j JSON serializer, error decoder, auth interceptor, optional trust-all SSL), Base64URL ID encoding, paging, modifiers, ValueOnly, profile and version infrastructure, `DescriptionClient`, exception hierarchy, `Attachment`.

## 4. Testing

Three levels per client:

1. **Integration tests against BaSyx with Testcontainers** (`aas.test` containers, reused):

| Client | BaSyx container |
|---|---|
| submodel-registry | `submodel-registry-log-mem` |
| shell-registry | `aas-registry-log-mem` |
| discovery | `aas-discovery` |
| submodel-repository, shell-repository | `aas-environment` |
| submodel-service, shell-service | `aas-environment` via the `/submodels/{id}` and `/shells/{id}` superpaths; additionally a dedicated `submodel-service` image if BaSyx provides one (verify in phase 1) |
| concept-description-repository | `aas-environment` (contains the CD repository) |
| aasx-file | `aas-environment` if it exposes the AASX File Server API (verify in phase 1); otherwise WireMock only |

   - Container images are pinned to `2.0.0-milestone-15` (matching `basyx.version`) instead of `2.0.0-SNAPSHOT`.
   - Containers start once per test class (static `@Container`). Tests use unique IDs so that they stay independent.
   - One test per client checks `detectProfile()` against the real `/description` endpoint.
2. **Contract tests with WireMock** (no Docker): request shape (path, Base64URL IDs, query parameters, headers, multipart), V3.1- and V3.2-only endpoints that BaSyx does not support, profile enforcement (exception thrown before the request is sent), the detection fallback, and the mapping of error status codes to exceptions.
3. **Unit tests**: ValueOnly serializer and mapper (round trips for all element types), profile URI parsing, profile catalog, paging.

## 5. Implementation phases

Each phase gets its own implementation plan, branch and PR.

1. **Core and pilot client.** New module layout and BOM; `core` (config, builder base, `ApiVersion`, `ServiceProfile`, `DescriptionClient`, error decoder and exceptions, paging, Feign factory, modifiers); `submodel-registry` client complete, with tests at all three levels. Also check which BaSyx images exist for Submodel Service and AASX File Server, and pin the container image tags.
2. **Registries and discovery:** `shell-registry`, `discovery`.
3. **ValueOnly** in core: serializer, `ValueNode` tree, mapper.
4. **Service clients:** `submodel-service`, `shell-service` (modifiers, `$attachment`, operation invocation).
5. **Repository clients:** `submodel-repository`, `shell-repository` (reusing the service clients).
6. **AASX File Server and Concept Description Repository:** `aasx-file`, `concept-description-repository`.
7. **Cleanup:** remove the old `aas.clients` module and the BaSyx client dependencies; remove the client-only DTOs from `aas.model`; update the README and write migration notes for dependent repositories.

## 6. Conventions

- Commit messages and PR descriptions contain no AI or co-author attribution.
