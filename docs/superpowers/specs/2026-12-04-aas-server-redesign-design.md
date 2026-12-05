# AAS Server Redesign — Design

**Date:** 2026-12-04
**Status:** Approved design; phases 1 – 6 implemented (phase 1: `aas.core`, `aas.bom`, final list in §2.1; phases 2 – 4: `aas.server.core`, `aas.server.spring`, notes in §3.2 – §3.7 and §5; phase 5: `aas.server.remote`, decisions in §3.5 and §3.8; phase 6: OpenAPI groups, removal of `aas.repositories`, decisions in §3.7 and §3.9)

## 1. Goal

The module `aas.repositories` is replaced by new server modules, `aas.server.*`.
With them, an application publishes its own domain data as Asset Administration Shells, Submodels and Concept Descriptions over the AAS Part 2 HTTP API, conformant to the specification.
This kind of AAS is called a "virtual AAS": it is generated from the application's entities on request.

The main consumer is Eclipse SLM:
- `resource_management` publishes resources, resource types and device info;
- `service_management` publishes service offering versions with software nameplates and requirements.

### Findings that motivate the redesign

- **BaSyx in the server API.** The server API depends on BaSyx:
  - `AbstractSubmodelService` implements BaSyx's `SubmodelService`.
  - The signatures use BaSyx pagination, exceptions and `SubmodelElementValue`.
- **Endpoints that do not follow the specification:**
  - every path has a `{aasId}` prefix;
  - the AAS service form uses `/submodels/aas/{id}`;
  - `SubmodelValueOnly` has its own value-only format;
  - `level` and `extent` are accepted but ignored.
- **Stubs.** Many methods only throw `MethodNotImplementedException`.
- **Pagination bug.** `getAllSubmodels` pages twice, so entries go missing from page 2 onwards.
- **Fragile routing.** Submodel ids are routed by their prefix before the first `-`. Ids whose remainder contains `-` break.
- **Global Jackson override.** `AasHttpConfiguration` replaces the application-wide `Jackson2ObjectMapperBuilder`.
- **Workarounds in SLM:**
  - endpoint URLs for registry descriptors are built by reflection over `@RequestMapping`, which already produced two bugs: an unreplaced `{serviceOfferingId}` and Base64 instead of Base64URL;
  - an OpenAPI customizer adds missing path parameters;
  - factories fetch a service-account token, because the caller's identity is not available;
  - remote submodels are merged into lists only, so direct access to one returns 404;
  - one failing source fails the whole list.

### Scope

| Service | Served |
|---|---|
| Asset Administration Shell Repository, including the superpaths `/shells/{aasId}/submodels/{smId}/…` | yes |
| Asset Administration Shell Service (`/aas`, `/aas/submodels/{smId}/…`), for single-shell endpoints | yes, optional per endpoint |
| `/serialization` (JSON environment; AASX and XML when `aas4j-dataformat-aasx`/`-xml` are present) | yes, part of the read profiles |
| Submodel Repository | yes |
| Concept Description Repository | yes |
| `/description` | yes |
| Registry, discovery, AASX file server | no (out of scope) |

**Purpose:** reading is complete and conformant to the specification.
Writing, operations and attachments are optional capabilities that a provider implements when it needs them.
Without them, the endpoint answers 501.

**API versions:** V3.0, V3.1 and V3.2, configured per endpoint. The default is V3.2.

**Release:** everything ships in 1.1.0, together with the client redesign; 1.1.0 is not released before this work is done.
The extraction of `aas.core` changes client imports while SLM migrates against `1.1.0-SNAPSHOT`.
Therefore phase 1 runs first, and `docs/clients/MIGRATION.md` and `MIGRATION-AGENT.md` are updated in the same merge.

### Non-goals

- Backwards compatibility with `aas.repositories`. SLM migrates in one step.
- Non-standard endpoints. In particular there is no "all submodels of a shell as ValueOnly" endpoint, which the old `{aasId}/submodels/$value` offered. A UI gets the submodel references and then requests `$value` per submodel.
- WebFlux. Only Spring MVC gets an adapter; the core does not depend on Spring.
- A storage layer or a generic AAS server competing with BaSyx.

## 2. Module structure

```
aas.core/                      shared specification layer, no HTTP stack
aas.clients/                   unchanged layout; aas.clients.core depends on aas.core
aas.server/                    parent POM aas.server.parent (aggregator and parent)
├── aas.server.core            plain Java core: providers, endpoint, request handling, URL building
│                              public: provider, endpoint, error, http, handler.AasEndpointHandler (AasEndpointHandler.of);
│                              everything below `internal` (routing, model, description, json, handler, error) is not API
├── aas.server.spring          Spring MVC adapter, auto-configuration, OpenAPI groups
└── aas.server.remote          RemoteSubmodelProvider, RegistrySynchronizer (uses the clients)
aas.model/                     + SubmodelUtils (moved from aas.repositories)
aas.bom/                       one BOM for core, clients, server and model (replaces aas.clients.bom)
```

`aas.repositories` is deleted in the last phase.

### 2.1 `aas.core`

`aas.core` holds what clients and server both need.
It is extracted from `aas.clients.core` into the new package `org.eclipse.slm.aas.core.*` and does not depend on Feign or HttpClient.
Phase 1 fixed the list (`docs/superpowers/plans/2026-12-04-server-phase1-aas-core.md`).
A class from `org.eclipse.slm.aas.clients.core.<pkg>` keeps its sub-package (`org.eclipse.slm.aas.core.<pkg>`), except `AasJson`, `IdEncoder` and `ModifierChecks`, which leave `http` for `json`, `id` and `modifier` (`aas.core` has no HTTP); the profile and operation enums of the services move from their client packages to `org.eclipse.slm.aas.core.profile`.
Everything that touches Feign, HttpClient or the client builders stays in `aas.clients.core`.
`aas.core` declares one dependency, `aas4j-dataformat-json` (which brings the aas4j model and Jackson).

| Topic | Classes in `aas.core` (`org.eclipse.slm.aas.core.*`) |
|---|---|
| ValueOnly | `valueonly.*` (`IdShortPath`, `ValueJson`, `ValueNode`, `ValueOnly`, `ValueOnlyApplier`, `ValueOnlyJackson`, `ValueOnlyJsonModule`, `ValueOnlyMapper`, `ValueOnlyMappingException`, `ValueOnlySerializer`, `XsdValues`) |
| AAS JSON | `json.AasJson` (AAS4J `JsonMapperFactory` with `SimpleAbstractTypeResolverFactory`) |
| Identifiers | `id.IdEncoder` |
| Modifiers | `modifier.Modifiers`, `modifier.ModifierChecks` (the whole class: it holds only the validation rules) |
| Versions | `version.ApiVersion` |
| Profiles | `profile.ProfileUri`, `ServiceProfile`, `ServiceOperation`, and the profile and operation enums of all nine services (`SubmodelService…`, `AasService…`, `SubmodelRepository…`, `AasRepository…`, `ConceptDescriptionRepository…`, `SubmodelRegistry…`, `AasRegistry…`, `AasDiscovery…`, `AasxFile…` `Profile`/`Operation`), with `SubmodelSuperpathProfile` and `AasSuperpathProfile` |
| Paging | `paging.Page`, `PageRequest`, `PagingMetadata`, `PagedResultDto`, `Pages`; since phase 2 `PagedValueResultDto` (writer of the `$value` list envelope, used by the server) |
| Results | `error.Result`, `error.Message` (the specification's error body) |
| Operations | `operation.OperationRequestValueOnly`, `OperationResultValueOnly`, `async.ExecutionState`, `async.BaseOperationResult` |
| Attachments | `attachment.Attachment`, `AttachmentInfo` |
| Query | `query.AasQuery`, `QueryPage`, `QueryResultDto` |
| Description | `description.ServiceDescription` (body of `GET /description`) |
| Serialization | `serialization.SerializationFormat` (formats and AASX media type per API version) |

Client-side and therefore not moved: `async.AsyncResponses`, `AsyncHandle`, `AsyncStatus`, `AsyncTimeoutException`, `BulkResult`; `profile.ActiveProfiles`, `ProfileSelection`, `DetectionFallback`, `ProfileResolver`, `ProfileDetectionException`, `OperationNotSupportedByProfileException`; `description.DescriptionApi`, `DescriptionClient`; `serialization.SerializationApi`; the Feign and HttpClient classes of `http`; `auth`, `client`, `spring`.

The client exceptions (`AasClientException` and its subclasses) stay client-side.
The server has its own exceptions (§3.6).

## 3. Core concepts

### 3.1 Providers

Applications plug their data in through small provider interfaces.
They contain no BaSyx types; the model types are AAS4J.
**One provider serves one submodel type** (for example "DeviceInfo of any resource"), not one submodel instance: it derives the entity from the requested id and generates the submodel.

```java
// Phase 2: a final class with a builder (RequestContext.builder(), of(ApiVersion)), so that fields can be added later;
// SubmodelFilter, AasRequest and AasResponse follow the same pattern. The bearer token is hidden from toString().
final class RequestContext { ApiVersion apiVersion(); URI externalBaseUrl();
                             Map<String, String> pathVariables();
                             Optional<Principal> principal(); Optional<String> bearerToken();
                             // Phase 5: the endpoint's expanded base path, externalBaseUrl + servicePath, and the
                             // request headers (case-insensitive; values never printed), filled by AasEndpointHandler
                             String servicePath(); String serviceUrl(); Map<String, List<String>> headers();
                             List<String> header(String name); }

interface ShellProvider {
    boolean handles(String shellId);
    Optional<AssetAdministrationShell> getShell(String shellId, RequestContext ctx);
    /** Listable sources override this (phase 3: a default, like listSubmodels); otherwise shells are reachable by id. */
    default Page<AssetAdministrationShell> listShells(ShellFilter filter, PageRequest page, RequestContext ctx) { return Page.empty(); }
    /** Filters the provider applies itself; the SDK applies the others to its results. Same on the other providers. */
    default Set<FilterParameter> supportedFilters() { return Set.of(); }
}

interface SubmodelProvider {
    boolean handles(String submodelId);
    Optional<Submodel> getSubmodel(String submodelId, RequestContext ctx);

    /** Submodel ids this provider contributes to a shell; the SDK adds them as submodel references. */
    default List<String> submodelIdsOf(String shellId, RequestContext ctx) { return List.of(); }

    /** Listable sources override this; otherwise the submodels are reachable by id or through their shell. */
    default Page<Submodel> listSubmodels(SubmodelFilter filter, PageRequest page, RequestContext ctx) { return Page.empty(); }

    /** Optional optimisation; by default the SDK derives the element from getSubmodel. */
    default Optional<SubmodelElement> getSubmodelElement(String submodelId, IdShortPath path, RequestContext ctx) { … }
}

interface ConceptDescriptionProvider {
    boolean handles(String cdId);
    Optional<ConceptDescription> getConceptDescription(String cdId, RequestContext ctx);
    default Page<ConceptDescription> listConceptDescriptions(ConceptDescriptionFilter filter, PageRequest page, RequestContext ctx) { return Page.empty(); }
}
```

The filters follow the specification's query parameters:
- `ShellFilter`: `assetIds`, `idShort`;
- `SubmodelFilter`: `semanticId`, `idShort`;
- `ConceptDescriptionFilter`: `idShort`, `isCaseOf`, `dataSpecificationRef`.

A provider that ignores a filter must say so: `supportedFilters()`, so that the SDK can filter its results itself.

**`TypedSubmodelProvider<K>`** is the base class for the common case "submodel type with an id prefix and an entity key".
It replaces the prefix convention with an explicit id scheme, so the key itself may contain `-`.

```java
class DeviceInfoProvider extends TypedSubmodelProvider<UUID> {
    DeviceInfoProvider() { super("DeviceInfo-"); }
    protected Optional<UUID> parseKey(String rest) { … }                      // invalid → treated as not found
    protected String formatKey(UUID key) { return key.toString(); }
    protected Optional<Submodel> generate(UUID key, RequestContext ctx) { … }
}
provider.submodelId(resourceId);   // "DeviceInfo-<uuid>"
```

A matching `TypedShellProvider<K>` exists for shells (`Resource_<uuid>`).

**Optional capabilities**, as extra interfaces:

| Interface | Endpoints |
|---|---|
| `WritableShellProvider` | POST, PUT and DELETE of shells; `asset-information` PUT; submodel references POST and DELETE |
| `ThumbnailProvider` | thumbnail GET, PUT, DELETE |
| `WritableSubmodelProvider` | POST, PUT, PATCH and DELETE of submodels and elements, including `$metadata`/`$value` PATCH (the specification has no `$value` PUT); Blob attachments |
| `OperationProvider` | synchronous `invoke`. The SDK offers `async` itself: it runs the synchronous call on an executor and keeps handle and status in an `AsyncExecutionStore` (default in memory) with a configurable TTL. |
| `AttachmentProvider` | `/attachment` GET, PUT, DELETE of File elements |
| `WritableConceptDescriptionProvider` | POST, PUT, DELETE of concept descriptions |

Without the capability, the endpoint answers 501 with a `Result` body.
`/description` announces exactly the profiles that the registered providers cover.

### 3.2 Routing and composition

- An `AasEndpoint` holds any number of providers per kind (shells, submodels, concept descriptions).
- The first provider whose `handles(id)` returns `true` is responsible, in registration order.
- **Submodel references of a shell** are the references from `getShell`, plus the ids from `submodelIdsOf` of every submodel provider, without duplicates. They are used for
  - `GET /shells/{id}`,
  - `/submodel-refs`,
  - the superpath check.
- **Superpaths.** For `/shells/{aasId}/submodels/{smId}/…` the shell must exist and reference `smId`; otherwise the answer is 404, as the specification requires. The submodel is then resolved through the submodel providers.
- **Lists** merge all providers. The cursor is opaque: Base64URL of "provider index + inner cursor".
  Phase 3: `3:<list>:<index>:<fingerprint>:<B|N|S>:<inner>` (`<list>` is `submodels`, `shells` or `concept-descriptions`, so a cursor of one list is a 400 on another even when the same provider class sits at the same position; phase 2 cursors, format `2:`, are invalid; B: start the provider, N: its native cursor, S: SDK paging after the last id). The fingerprint is 8 hex digits of the SHA-256 of the provider's class name, so a cursor of another provider list answers 400; so does an `IllegalArgumentException` or `BadRequestException` that a provider throws for a native cursor. Submodels without id are skipped with a warning. Element lists page over the top-level elements with `e:<offset>`, the submodel references of a shell with `r:<offset>`. Without `limit` the whole list is returned; `/serialization` follows the cursors until the end (a repeated cursor is a provider bug and fails with 500).
- **Inner cursors.**
  - A provider without native paging returns all entries; the SDK pages them itself, sorted by id.
  - A provider with native paging gets the `PageRequest` and returns its own cursor.
  - The SDK never pages a page a second time, which avoids the old pagination bug.

### 3.3 Request handling

Example: `GET /resources/shells/{aasId}/submodels/{smId}/submodel-elements/{path}/$value?level=core`.

1. The adapter builds the `RequestContext` and hands the request to the core.
2. The core checks the method first (405/501 before any id is parsed), then decodes the ids from Base64URL (strict UTF-8; invalid text is 400). Malformed idShort paths and invalid modifiers are answered with 400.
   Phase 2: idShort paths are read leniently (a key is any text without `.`, `[`, `]`, so `3abc` and `Name With Space` work and `$path` lists them); writes will use `IdShortPath.parseStrict` (spec regex). idShorts that cannot be addressed are left out of `$path` (every listed path is readable): those that are empty or contain `.`, `[`, `]`, `/` or `\`, and top-level idShorts that equal a representation segment (`$value`, `$metadata`, `$reference`, `$path`, …), because the router reads such a segment as the representation.
3. The shell is looked up; without the reference the answer is 404.
4. The `SubmodelProvider` for `smId` returns the element, either itself or derived from the whole submodel.
5. The core applies `level` and `extent` and serialises the response (§3.4).

Modifiers and endpoints follow the client spec (`2026-12-03-aas-clients-redesign-design.md`, §3.6–3.8):
- `$value`, `$metadata`, `$reference` and `$path`;
- `level` (deep or core) and `extent` (`withBlobValue` or `withoutBlobValue`);
- the combinations of modifiers that each version allows;
- `/attachment` with `Content-Disposition`.

Phase 2 decisions:
- **`level=core`** means "the addressed resource and its direct children". The submodel and its element list are the same content, so core gives the top-level elements without their own children in every representation (normal, `$value`, `$path`); an element gives itself and its direct children.
- **Blob attachment.** `GET …/attachment` serves `Blob.value` with the Blob's content type (`application/octet-stream` if none) and a `Content-Disposition`; a Blob without value is 404, a File stays 501 until the attachment provider of phase 4, any other element 405. The specification names only File; serving Blobs is an addition that avoids a base64 round trip.
- **HEAD** is answered like GET without a body and appears in `Allow`.
- **Trailing slash.** A trailing slash on an API path is not claimed; the request falls through to Spring (404 by default).
- **V3.2 change tracking.** `createdFrom`/`updatedFrom` on `/submodels` and `/submodels/$recent-changes` answer 501 on V3.2 endpoints (older versions ignore unknown parameters). SSP-002 is still announced, because the profile tables follow the IDTA YAML (see the client spec: the GitHub YAML, not SwaggerHub, is the source for the Submodel Repository and Submodel Service profiles).

Phase 3 decisions:
- **Submodel references of a shell** are merged: the shell's own `submodels`, in their order, then a `ModelReference` (one `Submodel` key) for every id a submodel provider contributes through `submodelIdsOf`, in provider registration order, without duplicates (by the value of a first `Submodel` key). The merged list is what `GET /shells/{id}`, every shell in `GET /shells` and `/serialization`, and `/submodel-refs` return, and what the superpath check uses (stopping at the first match). A failing `submodelIdsOf` always fails single-resource reads (`GET /shells/{id}`, `/aas`, `/submodel-refs`, the superpath check, `/serialization` with `aasIds`) with a 500, or with the status of an `AasServerException`, whatever the `ListErrorPolicy`: a silently incomplete reference list or a 404 for a submodel that exists would be wrong. The policy applies only to list endpoints (`/shells`, `/shells/$reference`, `/serialization` without ids), where `SKIP_AND_LOG` leaves the failing provider's references out. `submodelIdsOf` is called for every shell of every list page and on every superpath request with any shell id of the endpoint, so providers keep it fast and return an empty list at once for shells they do not know (documented on `SubmodelProvider` and `ShellProvider`).
- **Superpaths** `/shells/{aasId}/submodels/{smId}/…` and `/aas/submodels/{smId}/…`: invalid modifiers are 400 first; then a missing shell or a submodel the shell does not reference is 404; then the submodel reads of phase 2 answer. `date` (V3.2 history) is not defined there and is ignored; `$signed` and `$history` exist only at the top level. The nested modifier differences of the YAML (e.g. `level` on submodel `$reference` in the AAS Service, `extent` on `$path` lists in the AAS Repository) are accepted as their union.
- **AAS Service form.** `aasServiceForm(boolean)` became `aasService(String shellId)` and `aasService(Function<RequestContext, String>)`: a flag cannot say which shell `/aas` is, SLM's resource types use a fixed id (as `AbstractAasService(aasId)` did), and the function can derive it from base-path variables. The shell comes from the shell providers (`build()` fails without one); `null` or blank is 404. The form is additive: the same endpoint may also serve `/shells` and `/submodels`.
- **AAS Service without the AAS Repository.** `shellRepository(false)` (default `true`) makes an endpoint serve `/aas` only: `/shells` (with its superpaths, `$reference` and lists) is not claimed, so the application keeps the path; AAS Repository SSP-002 is not announced; `shellUrl` and `superpathSubmodelUrl` throw `IllegalStateException`. The shell providers still resolve the shell of the AAS Service form, so `build()` requires `aasService(...)` with it. `/serialization` (§3.5) does not leak the other shells either: it contains only the AAS Service shell of the request, and an `aasIds` value other than its id is a 404 like an unknown id; submodels (all listable ones, as before) and concept descriptions are unaffected. Submodel providers are unaffected: `/submodels` stays served if any are registered (and `/aas/submodels/{smId}/…` checks the shell's references as before). `/resources/{resourceId}` with `.shells(...).shellRepository(false).aasService(ctx -> "Resource_" + ctx.pathVariable("resourceId"))` thus serves `/resources/A/aas` and announces AAS Service SSP-002 (plus Submodel Repository SSP-002 with submodel providers). `aasServiceUrl` throws `IllegalStateException` if the function yields `null` or a blank id; an exception thrown by the function is a 500 `Result` unless it is an `AasServerException`, which keeps its status.
- **Claims.** `shells`, `aas` and `concept-descriptions` are claimed only if the endpoint serves them (shell providers without `shellRepository(false)`, AAS Service form, concept description providers), so applications keep those paths otherwise. Overlap detection (`RouteParser.isApiRoot`) knows all API roots regardless.
- **Shell and concept description resources** accept no `level`/`extent` (400). `GET …/asset-information/thumbnail` is 404 without `defaultThumbnail` and 501 with one until the thumbnail provider of phase 4.
- **Filters.** `assetIds` is repeatable, each value the Base64URL of one `SpecificAssetId` (a JSON array is accepted too); the name `globalAssetId` matches `assetInformation.globalAssetId`; all given asset ids must match. `isCaseOf` and `dataSpecificationRef` are the Base64URL of a `Reference` and match by type and keys. An undecodable value is 400, including a JSON `null`, `[]`, an empty value and text that is no JSON. V3.2 `createdFrom`/`updatedFrom` on `/shells` and `/concept-descriptions`, `$recent-changes`, `$signed`, `$history` and `/query/*` answer 501.
- **Paging.** `/shells` and `/concept-descriptions` use the composite cursor of `/submodels` (§3.2); `/submodel-refs` pages the merged list in its order with an offset cursor.
- **`/description`** announces AAS Repository SSP-002 (shell providers), AAS Service SSP-002 (AAS Service form) and Submodel Repository SSP-002 (submodel providers). The Concept Description Repository has no read profile (only Full SSP-001, Query, Signature), so nothing is announced for it. The Concept Description Repository client (and only it) that detects profiles takes the API version from the profiles announced for the other services (they agree on the endpoint's version) and is unrestricted for it, also with `DetectionFallback.FAIL`. An endpoint that serves only concept descriptions announces no profile at all, so that client needs an explicit `apiVersion` there (or the server announces other profiles).
- **`/serialization`** stays JSON only (XML and AASX answer 501; they need AAS4J's XML serializer and an AASX packager with attachments, which belong to phase 4). Without `aasIds` and `submodelIds` it returns every listable shell and submodel; otherwise exactly the requested ones, each once however often its id is repeated (unknown is 404, a deliberate deviation: the YAML lists 200, 400, 401, 403 and 500 only, but a silently missing shell or submodel would be worse). `includeConceptDescriptions` (default `true`) adds every listable concept description. With `shellRepository(false)` the only shell is the AAS Service shell of the request (§3.3). BaSyx m15 answers 400 without ids and never includes concept descriptions.

Phase 4 decisions:
- **Capabilities per endpoint and per resource.** A method beyond the read profiles is served (and appears in `Allow`) if at least one provider of the kind has the capability; whether the provider of the addressed resource has it is checked per request: no provider for the id is 404 (400 for `POST`, whose id comes from the body), a provider without the capability 501. Read-only endpoints answer 501 for every write, as before.
- **Status codes.** `POST` 201 with `Location` and body, 409 if the id or idShort exists, 400 without `id`. `PUT` 204; if the provider returns `PutResult.CREATED`, 201 with `Location` (the request URL) and body only where the YAML of the version defines 201. The per-service SSP YAMLs (Submodel Repository, AAS Repository, AAS Service, ...) are authoritative for status codes; the Entire-API-Collection differs in places and is not followed (V3.1 Entire lists 204 only for `PUT /shells/{aasId}/submodels/{id}`, where the AAS Repository SSP-001 of V3.1 and V3.2 lists 201 and 204; V3.1 and V3.2 Entire list 201 and 204 for `PUT /aas`, where the AAS Service SSP-001 lists 204 only). So 201 from V3.1 for `PUT /submodels/{id}`, `/shells/{aasId}/submodels/{id}`, `/shells/{aasId}` and every element `PUT`; never on V3.0, and never for `PUT /aas/submodels/{id}` and `PUT /aas` (204 only in the AAS Service SSPs of every version), which then answer 204. Earlier decision (superseded): 201 from V3.1 for every `PUT`. `PATCH` 204. `DELETE` 204, 404 if the provider found nothing. Attachment and thumbnail `PUT` 204, `DELETE` 200 (the YAML). An id or idShort in the body that differs from the path is 400; so is `"id": null` in a `PATCH` of a submodel (the merge would remove the id; an absent id keeps it), as `"idShort": null` of an element already was.
- **idShort** of written elements (and of shells and concept descriptions, if set) must match `[A-Za-z][A-Za-z0-9_-]*` (400); items of a `SubmodelElementList` may have none. BaSyx m15 does not check this.
- **PATCH** merges the top-level JSON attributes of the body into the current resource (a different `modelType` is 400). The merge uses the raw JSON tree of the body (read with the server's own mapper); AAS4J reads the body only to validate it, because its objects carry defaults the client did not send (`kind: Instance`, `orderRelevant: false`, a `null` `valueType` of a `Range`) that would overwrite the current values. There is no PATCH of shells or concept descriptions; `$metadata` PATCH keeps the value attributes; `$value` PATCH applies the ValueOnly through the shared codec (a value that does not fit is 400; Operation and Capability 400). There is no PATCH on `SubmodelElementList` items beyond this and no `$value` PUT.
- **POST of an element** is checked on a copy of the submodel first (404 parent, 409 duplicate, 400 parent that takes no children), then `createSubmodelElement` is called; `Location` uses the returned path (list items `Readings%5B2%5D`).
- **Attachments.** File: `AttachmentProvider` (else 501). Blob: the SDK sets or clears `value` and `contentType` and writes the element through `WritableSubmodelProvider`. Other elements 405. Request bodies are `multipart/form-data` with part `file` and, for V3.0/V3.1, part `fileName` (V3.2: the part's file name); the Spring adapter passes the parts it already parsed (`getParts()`, read lazily: only uploads read them), otherwise the core parses the body (RFC 7578). The file name is client input and sanitized like the client-side `Attachment` sanitizes downloads: only the part after the last `/` or `\` is kept, control characters are removed, and `.`, `..` or an empty name leave the name absent (a `fileName` part that sanitizes to nothing falls back to the file part's name); the SPI javadoc says so.
- **Request body limit.** `AasEndpoint.Builder.maxRequestBodySize` (default 16 MiB) bounds every body the core reads, since bodies are held in memory: a larger `Content-Length` is refused before reading, a longer stream as soon as the limit is passed, adapter-parsed form parts by their summed size. The answer is 413 Payload Too Large in the AAS error format (`PayloadTooLargeException`; 413 is not in the YAMLs but is the HTTP status for it). The Spring adapter maps the multipart size failures of Spring and the container to 413 and other `getParts()` failures to 400; Spring Boot's own multipart limits (`spring.servlet.multipart.max-file-size` 1 MB, `max-request-size` 10 MB by default) apply first and must be raised for larger uploads. With Spring's eager multipart resolution a size failure happens before routing and is answered by Spring MVC itself (413 without an AAS `Result`); for AAS-format 413s set `spring.servlet.multipart.resolve-lazily=true`. Only Spring's `MaxUploadSizeExceededException` and Tomcat's size exceptions (`FileSizeLimitExceededException`, `SizeLimitExceededException`, matched by name) are recognised as 413; on other containers (Jetty, Undertow) a size failure with lazy resolution may be answered 400.
- **Thumbnails.** `GET` with a `ThumbnailProvider` serves its content (404 if none); without one, 404 without `defaultThumbnail`, else 501.
- **Submodel references.** `POST …/submodel-refs` 409 if the merged list already contains the submodel, 400 for a reference without `Submodel` key; `Location` is the superpath (or `/aas/submodels/{id}`). `DELETE` removes only the shell's own reference; a reference contributed through `submodelIdsOf` is 409. `DELETE /shells/{aasId}/submodels/{smId}` (and `/aas/…`) requires the reference (404), deletes the submodel, then the shell's own reference (both providers writable, else 501); not atomic: if removing the reference fails, the submodel stays deleted, a warning with both ids is logged and the failure answered. `PUT` of a shell drops the body's references to submodels that a submodel provider contributes through `submodelIdsOf`, unless the stored shell has them itself (clients send back the merged references of a `GET`).
- **Operations.** `invoke` calls `OperationProvider.invoke`; a `null` result is `success: true`, a missing or non-final `executionState` becomes `Completed`. `$value` requests are parsed as a JSON tree (Jackson has no `java.time.Duration` here) and their arguments applied to copies of the operation's variables; `clientTimeoutDuration` is an xs:duration (400 if invalid); the SDK enforces it for async calls only, synchronous calls pass it to the provider in the request. Not an Operation 405.
- **Async** (`AsyncOperations` on the endpoint builder: executor, default timeout 1 h, maximum timeout 24 h, result TTL 10 min, at most 1000 executions, clock, store). A `clientTimeoutDuration` over `maxTimeout` is 400 (it bounds how long a call holds a thread and a store place; `defaultTimeout` must not exceed it). Timeouts run on one daemon timer thread per `AasEndpointHandler` (created with the first call, remove-on-cancel); the scheduled task is kept per execution in the JVM, not in the store, and cancelled only once the final state of the call has been written: if the store fails to write it, the timeout stays and ends the execution as `Timeout`; if the store fails to write the `Timeout`, the timer retries with an exponential backoff (1 s, 2 s, …, five retries), then leaves the execution to the store. The `AsyncExecutionStore` javadoc asks stores to treat unfinished executions well past `timeoutAt` (plus a grace period) as expired, so that their capacity slot is freed. `AasEndpointHandler.close()` stops the timer (then `invoke-async` is 503); the Spring adapter's router function is `AutoCloseable` and closed with the context. Calls run without the request thread's bound context (`SecurityContextHolder`, MDC) and with the request's bearer token, which may expire (javadoc of `OperationProvider` and `AsyncOperations`). `invoke-async[/$value]` 202 with `Location: …/operation-status/{handleId}` (a random UUID, bound to the endpoint (its base path with the variables' values, so a store shared by endpoints never answers a handle through another one), submodel, path and principal name; anything else is 404). `Location`s are built by cutting segments off the request path, never by searching `/submodel-elements` (which may be an idShort). `operation-status` 200 with a `BaseOperationResult` while `Initiated`/`Running`, then 302 to `operation-results/{handleId}[/$value]` (as the call was started). Timeout: `Timeout` and the call is interrupted. A thrown `AasServerException` gives `Failed` with its message, another exception `Failed` with a correlation id (logged). Full store 503 with `Retry-After: 60`, and so is every `RejectedExecutionException` of the executor (saturated, e.g. a bounded pool with `AbortPolicy`, or shut down). Executions live in an `AsyncExecutionStore` (public SPI in `…server.core.endpoint`, set with `AsyncOperations.Builder.store`): `add(execution, maxExecutions)` (false: full, 503), `find(handleId)` (not expired), `update(execution)` (compare-and-set: only while the stored one has not finished, so the first final state wins over the timeout), `remove(handleId)`; implementations are thread-safe. `AsyncExecution` is an immutable final class with builder (handle, endpoint, submodel id, idShort path, principal name, `$value` flag, state, result, `createdAt`, `timeoutAt`, `finishedAt`, `expiresAt`); the SDK computes expiry (`finishedAt` + TTL) and checks the owner binding itself. Default: a new `InMemoryAsyncExecutionStore` per endpoint (lost on restart, not shared between instances). A shared store lets every instance answer status and result requests, but the call still runs (and times out) in the JVM that accepted it; executions of a JVM that stopped are not taken over. V3.0 and V3.1 endpoints also serve `POST /aas/submodels/{id}/submodel-elements/{idShortPath}/invoke-asnyc` as an alias of `invoke-async`: the V3.0 (tag v3.0.4) and V3.1 (IDTA-01002-3-1-4) AAS Service YAMLs have this typo there, and only there (their `$value` variant `…/invoke-async/$value`, the AAS Repository superpath and the Submodel Repository/Service paths are spelled correctly); V3.2 has no such path. Earlier decisions (superseded): the typo was not served, then served on V3.1 only.
- **`/serialization`** negotiates `Accept` by quality values: JSON (`application/json`, `*/*`, none), XML (`application/xml`, `text/xml`), AASX (`application/asset-administration-shell-package+xml`, `application/aas+zip`); each format takes the quality of its most specific matching range, `q=0` refuses it (also against a wildcard), the highest quality wins and on a tie the format named first (then JSON, XML, AASX); formats whose AAS4J module is missing are dropped before the ranking (so `application/xml, application/json;q=0.5` without `aas4j-dataformat-xml` is JSON), and only if no acceptable format is available is the answer 501. Earlier decision (superseded): the first range naming a format decided, quality values were ignored; XML and AASX need `aas4j-dataformat-xml` / `-aasx` on the class path (optional dependencies of `aas.server.core`), otherwise 501. AASX packs File contents (`AttachmentProvider`) and thumbnails (`ThumbnailProvider`) whose path is absolute (`/…`); AAS4J cannot pack relative paths and skips them with a warning. AAS4J also skips files without a content type: the package's copy of the environment gets the attachment's content type where the File or thumbnail has none (the provider's objects stay unchanged). A provider exception for a single attachment or thumbnail is logged as a warning and that file left out, so one unavailable file does not fail the whole export. `aas4j-dataformat-aasx` (poi-ooxml 5.5) needs commons-compress 1.28; dependency trees that bring an older one (e.g. Testcontainers 1.24) fail at run time with `NoSuchMethodError`, so applications pin it.
- **`/description`** announces SSP-001 instead of SSP-002 as soon as the providers of the service together have every capability of its Full profile, i.e. each capability is implemented by at least one provider: Submodel Repository `WritableSubmodelProvider`, `OperationProvider` and `AttachmentProvider`; AAS Repository and AAS Service `WritableShellProvider` and `ThumbnailProvider` among the shell providers and the submodel side full as above (or without submodel providers); Concept Description Repository SSP-001 when at least one of its providers is writable (nothing otherwise). This follows the routing rule (a method is served if one provider has the capability): a mixed endpoint with a writable provider beside read-only ones announces SSP-001, a client that detects profiles allows the writes, and the read-only providers answer them with 501, which the specification allows. Earlier decision (superseded): SSP-001 only if every provider had every capability, so mixed endpoints stayed SSP-002 and such clients refused writes the endpoint served.
- **SPI defaults and internal helpers.** The default methods of `WritableShellProvider` use only public API and a package-private helper of the `provider` package. The element defaults of `WritableSubmodelProvider` delegate to `internal.model.SubmodelEdits` on purpose: the SDK's dry run before `createSubmodelElement` uses the same code, so defaults and checks cannot drift apart; both sides document the coupling.
- **BaSyx comparison** (`BasyxWriteComparisonTest`): the same write sequence answers the same statuses except PUT of a missing submodel (BaSyx 404, SDK what the provider did), `PATCH /submodels/{id}/$value` (BaSyx 400), the idShort checks (BaSyx accepts) and the attachment of a Property (BaSyx 412, SDK 405).

### 3.4 Serialisation (AAS4J)

Requirement: every AAS model object is serialised with AAS4J, otherwise the output does not conform to the specification.

- **Responses.** Shells, submodels, elements, references, concept descriptions, `AssetInformation`, `$metadata`, `OperationResult` and descriptors are written with the AAS4J mapper from `aas.core` (`AasJson`: `JsonMapperFactory` with `SimpleAbstractTypeResolverFactory`). Clients and server use the same mapper.
- **Requests.** Bodies of POST, PUT and PATCH are read with the same mapper. A parse error is answered with 400 and a `Result`.
- **Envelopes.** The paging envelope (`paging_metadata`, `result`) and the `Result` error body are not part of AAS4J. The SDK writes only the envelope; its entries are written by AAS4J.
- **ValueOnly and `$path`** come from the shared codec in `aas.core`, which is version-aware. References inside are written by AAS4J.
- **Isolation.** The server uses this fixed mapper only. Spring's global `ObjectMapper` and application settings such as `NON_NULL`, date formats or naming strategies do not affect it. The SDK does not touch the application's mapper; `AasHttpConfiguration` is removed.

### 3.5 Endpoint and URLs

```java
AasEndpoint.builder("/services/offerings/{offeringId}/versions")
        .apiVersion(ApiVersion.V3_0)
        .shells(offeringVersionShells)
        .submodels(softwareNameplate, requirements, remote)
        .conceptDescriptions(cds)
        .aasService("urn:slm:resource-types")  // optional: single-shell form /aas, /aas/submodels/… (resource types)
        .listErrors(ListErrorPolicy.FAIL)   // or SKIP_AND_LOG
        .externalBaseUrl(URI.create("https://slm.example.com/service-management"))   // optional
        .build();
```

- **`shellRepository(false)`** (default `true`) serves an AAS Service form without the AAS Repository, see §3.3. Overlap detection treats a variable as matching any literal, so `/resources/{id}` and `/resources/types` overlap (the adapter refuses to serve both); SLM chooses distinct shapes, e.g. `/resources/types` next to `/resources/items/{id}`.
- **Path variables in the base path** are allowed. Their values reach providers through `RequestContext.pathVariables()`.
- **URL building:**
  - The endpoint builds URLs with `shellUrl(baseUrl, pathVariables, shellId)`, `submodelUrl(...)`, `superpathSubmodelUrl(...)`, `aasServiceUrl(...)`, `aasServiceSubmodelUrl(...)` and `conceptDescriptionUrl(...)` (each also with a `RequestContext`); a URL of an API the endpoint does not serve throws `IllegalStateException`.
  - Ids are encoded in Base64URL.
  - A missing path variable throws `IllegalArgumentException`, so no URL with a placeholder can leak out.
- **External base URL:** from the request, honouring `X-Forwarded-*` through Spring's `ForwardedHeaderFilter`, or set per endpoint.
  Phase 2: the adapter uses scheme, host, port (default ports omitted) and context path of the servlet request. With `server.forward-headers-strategy=framework`, `X-Forwarded-Proto/Host/Port` are applied; `X-Forwarded-Prefix` was not, so deployments behind a path-rewriting proxy set `externalBaseUrl`.
  Phase 5: Spring Boot 4.2 applies `X-Forwarded-Prefix` only with `server.request.header.forwarded.use-prefix=true` (default `false`), next to `server.request.header.forwarded.strategy=framework` (the new name of `server.forward-headers-strategy`, deprecated since 4.2); the prefix then becomes the context path and reaches `RequestContext.externalBaseUrl()` (`ForwardedHeadersHttpTest`). The SDK reads no forwarded header itself: trusting them is the application's decision (the framework strategy should only be enabled behind a proxy that sets or strips them). Registry descriptors are built without a request, so the `RegistrySynchronizer` takes its own `externalBaseUrl`, else the endpoint's; one of them is required.

### 3.6 Errors

- **Not found.** Providers return `Optional.empty()`, and the core answers 404.
- **Domain errors.** Providers throw `AasServerException` subclasses: `BadRequestException`, `UnauthorizedException`, `ForbiddenException`, `ConflictException`, `NotFoundException`, `NotImplementedException`. The constructor validates the status (400, 401, 403, 404, 405, 409, 413, 501, 502), so a subclass cannot produce an invalid HTTP status. Phase 4 adds `PayloadTooLargeException` (413) for bodies over `maxRequestBodySize`; phase 5 `BadGatewayException` (502) for providers whose upstream server fails in a way they cannot pass on (refused service credentials, oversized bodies). 503 (full async store, executor refusing the call, closed handler) is answered by the core only, with `Retry-After`.
- **Everything else** (any `Exception`, checked ones included) becomes 500 with a `Result` that carries a correlation id and no internals. The exception is logged with that id.
- **Errors in lists**, per endpoint:
  - `FAIL` (default): the whole list fails.
  - `SKIP_AND_LOG`: the failing provider is left out and a warning is logged. This matches what SLM gets today by filtering `null`.
- **Error body.** Every error answer is the specification's `Result` with `messages` (`messageType`, `text`, `code`, `correlationId`, `timestamp`).
- **Methods.** A method the specification defines for a path but the server does not serve answers 501; any other method 405 with `Allow` (`MethodNotAllowedException`; GET routes list HEAD). Routes of a later API version are unknown (404) on older endpoints. The Spring adapter never claims `OPTIONS` requests, so CORS pre-flight handling stays with Spring MVC and the application's CORS configuration.

### 3.7 Spring adapter (`aas.server.spring`)

- **Routes.** Every `AasEndpoint` bean becomes routes through a dedicated `RouterFunction`/`HandlerMapping`. No controller subclasses, no `@RequestMapping` copies.
- **RequestContext.**
  - `principal` comes from the `SecurityContext`, and `bearerToken` from `JwtAuthenticationToken`; Spring Security is optional.
    Phase 2: `principal` is `ServerRequest.principal()`; `bearerToken` is read from any `AbstractOAuth2TokenAuthenticationToken` (JWT and opaque tokens) when `spring-security-oauth2-resource-server` is present, else from an `Authorization: Bearer` header (scheme case-insensitive); the authenticated token wins.
  - Securing the endpoints stays with the application's security configuration.
- **Auto-configuration** is active when the module is on the classpath. A component scan of `org.eclipse.slm.aas` is no longer needed.
  Phase 2: `AasServerAutoConfiguration` registers one `RouterFunction` bean `aasRouterFunction` for all `AasEndpoint` beans of a servlet web application. Router functions take precedence over controllers, so a route matches only the API roots (`submodels`, `description`, `serialization`, `query`) below an endpoint's base path. Responses are written by the core with its own mapper, bypassing Spring's message converters.
  Endpoints that could receive the same request fail at startup (`IllegalStateException` naming both base paths): identical base paths, or one a prefix of the other on segment boundaries where the longer path continues with an API root or a variable. A pure prefix such as `/resources` and `/resources/types` is allowed, since the API roots decide. Claims are version-aware (`query` is claimed from V3.1 only). A request the adapter cannot read (`IllegalArgumentException` from building it) is answered with a 400 `Result`, any other failure with 500.
- **OpenAPI.** If springdoc is present, there is one group per endpoint with the paths, parameters and schemas actually served:
  - endpoints of missing capabilities are left out;
  - base-path variables are documented as path parameters.
  Phase 6 decisions:
  - **Catalog in the core.** `ServedOperations.of(endpoint)` (public, `org.eclipse.slm.aas.server.core.endpoint`) lists every served operation (`ServedOperation`: method, path template below the base path, API, path and query parameters, request and response payload, response media types, statuses). It enumerates the path templates and asks the router (`RouteParser.of(endpoint)`, the same `Route.disposition` as request handling) which methods it serves, and takes the allowed `level`/`extent` from `ModifierRules.allowed`, so documentation and routing cannot drift apart; a test sends every listed operation through `AasEndpointHandler` and expects neither 405 nor 501. Thumbnail `GET` is listed only with a `ThumbnailProvider`. Statuses: 400, 401, 403, 500 always; 404 for addressed resources, `/aas` and `/serialization`; 409 for creating `POST`s and `DELETE` of a submodel reference; 413 with a body; 503 for `invoke-async`; 201/204 for `PUT` as in §3.3.
  - **springdoc** 3.2.1 (Spring Boot 4) is an optional dependency of `aas.server.spring` (`springdoc-openapi-starter-common`). `AasOpenApi` maps the catalog onto swagger models: `group(endpoint)` is a `GroupedOpenApi` named `aas` plus the base path segments without braces (`aas-resources-resourceId`), whose customizer replaces springdoc's paths with the endpoint's (a method filter that matches nothing keeps the application's controllers out); `customizer(endpoint)` adds an endpoint to any document. Base-path variables are required string path parameters, ids `format: byte` with a Base64URL description, repeatable query parameters arrays with `explode`. Operation ids are method plus path words (`getResourcesSubmodelsSubmodelIdentifierValue`), tags the API names of the specification.
  - **Schemas.** The paging envelopes (`GetSubmodelsResult`, …), `Result`, `Message`, `PagingMetadata`, `BaseOperationResult` and `ServiceDescription` are described completely; the metamodel types (`Submodel`, `SubmodelElement`, `SubmodelValue`, …) are named object schemas whose description and `externalDocs` point to the specification, instead of a copy of the IDTA JSON schema (thousands of lines per version, to be kept in sync with AAS4J). Names follow the specification's OpenAPI files, so a later full schema can replace them without changing references.
  - **Registration.** `AasOpenApiAutoConfiguration` (servlet web application, springdoc's `GroupedOpenApi` on the class path, `aas.server.openapi.enabled`, default `true`; ordered before springdoc's `MultipleOpenApiSupportConfiguration`) registers the groups through an `ImportBeanDefinitionRegistrar` as bean definitions `aasOpenApiGroup.<endpoint bean name>`, with instance suppliers that build the group from the endpoint bean. springdoc decides while reading the configuration whether there are groups (`@ConditionalOnBean(GroupedOpenApi)`), so groups created later (e.g. by a `BeanFactoryPostProcessor` or at runtime) would leave `/v3/api-docs/{group}` unserved when the application defines none. Consequence: endpoint beans must be defined by the application's configuration or an auto-configuration ordered before this one. The default document `/v3/api-docs` and the application's own groups are unchanged; the AAS paths are not added to the default document (springdoc does not see router-function routes without annotations).

### 3.8 Remote and registry (`aas.server.remote`)

**`RemoteSubmodelProvider`** serves submodels of other servers as if they were local: in lists and on direct access to the submodel, its elements, `$value` and operations.

- **Which submodels.** `submodelIdsOf(shellId)` takes the submodel descriptors of the shell from the AAS registry (`AasRegistryClient`). A configurable filter leaves out descriptors whose endpoints point at this server, so that it does not include itself.
- **Access** goes through `SubmodelEndpoints.forDescriptor(...)`, only to allowed hosts (see the phase 5 decisions on trust).
- **Authentication.** By default the caller's `bearerToken` is forwarded, to trusted hosts only. Alternatively fixed credentials can be set, for example for a service account.
- **Caching.** Descriptors are cached for a short, configurable time.

**`RegistrySynchronizer`** builds shell and submodel descriptors from an `AasEndpoint` and its providers and upserts them through the registry clients.

- **Contents of a descriptor:**
  - the URLs from §3.5;
  - an interface name matching the API version (`AAS-3.1`, `SUBMODEL-3.2`, …);
  - the ids, idShort, semanticId and asset information from the providers.
- **API:** `register(shellId[, pathVariables])`, `unregister(shellId)`, and optionally `registerAll()` at startup for listable providers.

Concept descriptions have no registry and are not affected.

Phase 5 decisions:
- **Module.** `aas.server.remote` depends on `aas.server.core` and the clients `submodel-service`, `shell-registry` and `submodel-registry`; `spring-boot-autoconfigure` is optional (auto-configuration of the synchronizer lifecycle). It is managed in `aas.bom`.
- **`RemoteSubmodelProvider` SPIs.** It implements `SubmodelProvider`, `OperationProvider` and `AttachmentProvider` (built with `RemoteSubmodelProvider.builder()`; at least one registry). Reads: `getSubmodel` reads the whole submodel (`extent=withBlobValue`) and the SDK applies `level`, `extent` and the representations; `getSubmodelElement` reads the element directly (an idShort path the client refuses, such as `Name With Space`, is looked up in the whole submodel). Operations are invoked synchronously on the remote server; `invoke-async` is the SDK's own asynchronous execution around that synchronous remote call (the bearer token of the `invoke-async` request is used), so it is bound by the client's read timeout (default 60 s) like `invoke`. An idShort path the client refuses is a 400 for operations and attachments (no fallback possible); element reads look it up in the whole submodel. File attachments can be read; their `PUT` and `DELETE` answer 501. Submodel and element writes are not offered (501): remote submodels are read-only here. An endpoint with the provider therefore serves the operation and attachment routes; `/description` announces SSP-001 only if another provider of the endpoint is writable (phase 4 rule).
- **Which submodels.** `handles(id)` is a predicate, default every id, so the provider is registered after the local providers and serves what they do not claim. `submodelIdsOf(shellId)` contributes the ids of the shell's submodel descriptors in the AAS Registry (only for shells a `shells` predicate accepts, default all; a shell without descriptor has none). On access a submodel is found through the Submodel Registry if one is set, else through the descriptors last read from the AAS Registry for its shell: without a Submodel Registry, `/submodels/{smId}` of a remote submodel works only after a shell referencing it was read by this instance (superpaths always work, because they read the shell's references first). Descriptors without `href`, descriptors with an `href` in one of the endpoint's own URL forms (`excludeSelf`, default on: what the synchronizer registers is never served twice; see Loops), descriptors without allowed host (see Trust) and those an `exclude` predicate names are left out. The first allowed `SUBMODEL-*` endpoint of a descriptor is used (else the first allowed one).
- **Trust (review fix).** Registry descriptors are written by others, so their hosts are not trusted by default: forwarding the caller's token to any `href` would leak credentials and allow SSRF. `build()` fails unless `trustedHosts(String...)` (`host`, `host:port`, `*.domain[:port]` for subdomains; lower case, trailing dot and default ports normalised; a pattern without port matches every port), `allowHref(Predicate<URI>)` or `allowAnyHost()` is set. Descriptors whose endpoints are all not allowed are skipped: not listed, not fetched, logged at WARN once per host and at DEBUG afterwards. Credentials (the caller's token and fixed credentials alike) are sent only to trusted hosts and only over `https`; `allowInsecureHttp()` permits plain `http` to trusted hosts, `forwardCredentialsToAnyHost()` sends them to every allowed host. Hosts admitted only by `allowHref` or `allowAnyHost` are called without credentials. Re-review fix: redirects are not followed, since a followed redirect would reach a host the allow-list never checked (Apache HttpClient keeps `Authorization` from other hosts, but a call without credentials was followed anywhere). The provider uses the new `SubmodelEndpoints.forDescriptor(descriptor, template, maxResponseSize, followRedirects)` (and `SubmodelServiceClient.boundTo(…, maxResponseSize, followRedirects)`) with `false`; the clients' `AasErrorDecoder` maps an unfollowed 3xx to the new `RedirectException` (an `AasClientException` with `getLocation()`), which the provider answers with 502; the message does not name the target, `Location` is logged at DEBUG only.
- **Loops and self-detection (review fix).** Every remote call carries `X-AAS-Remote-Hop: 1` (`RemoteSubmodelProvider.HOP_HEADER`); a request that carries it is not resolved remotely (`submodelIdsOf` contributes nothing, submodels are not found), so two servers listing each other's submodels cannot call each other in a loop; remote resolution is one hop deep. The protection requires every intermediary between the servers (reverse proxy, API gateway, ingress, service mesh) to pass the header on; one that strips unknown `X-` headers disables it (documented). For this, `RequestContext` exposes the request headers (filled by `AasEndpointHandler` from `AasRequest.headers()`, so every adapter gets it); re-review fix: `Cookie` and `Proxy-Authorization` are never put into a context (`Authorization` stays, like `bearerToken()`), and `AasChangeEvent.context()` is documented as never to be logged as it is. Self-detection matches only the endpoint's own URL forms `<service>/submodels/…`, `<service>/shells/…`, `<service>/aas[/…]`, where `<service>` is `RequestContext.serviceUrl()` (external base URL plus the expanded base path, new `servicePath()`) or a `selfUrls(URI...)` root plus the same service path (other names of the application, e.g. the synchronizer's `externalBaseUrl()` or an internal service name); URLs are compared normalised (scheme and host case, default port, trailing slashes). An endpoint at the host root therefore no longer claims other services on the same host.
- **Response size (review fix).** `maxSubmodelSize` (submodels, elements, operation results) and `maxAttachmentSize`, both default 16 MiB like `AasEndpoint`'s request body limit, bound what is read from a remote server: `SubmodelEndpoints.forDescriptor(descriptor, template, maxResponseSize)` (new in the clients) refuses a body by `Content-Length` before reading and otherwise as soon as more bytes arrive (`SizeLimitingDecoder`, `ResponseTooLargeException`); the provider answers 502 and logs the detail. Error bodies are buffered by Feign up to 8 KiB only.
- **Lists and paging.** Remote submodels are not listed in `GET /submodels` and not in `/serialization` without ids: they belong to their own repository, and merging a registry into a repository list cannot be paged consistently. They appear as submodel references of their shells. Element lists of a remote submodel are paged by the SDK over the submodel it read (no cursor pass-through).
- **Errors.** A remote 404 is 404 (`Optional.empty()`); remote 400, 403, 409 and 501 are answered with the same status and the remote message texts (not the remote URL). A remote 401 (review fix) depends on the credentials meant for the call: the caller's token (forwarded, or withheld from an untrusted host) gives 403, since the caller is authenticated here and the remote server refuses the token; fixed credentials (`serviceAuth`, `anonymousAuth`) give 502 `BadGatewayException` (a configuration problem of this server, logged); no credentials leave it 401, as the caller may authenticate. Re-review fix: when credentials applied (the caller's token or fixed ones) but were withheld because the host is not trusted with them or the call is plain http (`Credentials.WITHHELD`), a remote 401 is 502 with the message that this server does not send credentials to that server (logged): the caller cannot cure it by authenticating, so neither 401 nor 403 fits. A remote redirect is 502 (see Trust). Oversized bodies are 502. Other statuses (405, 413, 5xx) and transport errors stay `RemoteAccessException`, a 500 with correlation id whose log names the remote URL. A failing AAS Registry does not fail the shell: `submodelIdsOf` returns the last known ids (or none) and logs a warning; a failing Submodel Registry falls back to the descriptor learnt from the AAS Registry (also when its own descriptor is unusable), else 500. Both failures are remembered for `failureBackoff` (default 5 s, review fix), so a shell list waits for at most one registry timeout instead of one per shell; re-review fix: the back-off also applies with `cacheTtl(Duration.ZERO)` (entries put with their own TTL are kept by a cache whose TTL is 0).
- **Authentication (review fix).** Default: the caller's bearer token is forwarded (to trusted hosts over https), callers without token are passed on without credentials. `serviceAuth(AuthRequestInterceptor)`: fixed credentials for all calls, the caller's token is never forwarded. `anonymousAuth(AuthRequestInterceptor)`: fixed credentials only for callers without token, documented as granting every anonymous caller the rights of these credentials (an explicit opt-in to what used to be the implicit "confused deputy" fallback of `clientConfig.auth`). The two exclude each other. `clientConfig(AasClientConfig)` sets timeouts, SSL validation and the fallback API version only; a config with `auth` is rejected. The registries are called with the credentials of the given registry clients.
- **Caching.** Only descriptors, for `cacheTtl` (default 10 s, `Duration.ZERO` switches it off). Caches evict least recently used entries (10 000 per cache); misses of the Submodel Registry live in a separate cache of 1 000, so lookups of random ids cannot displace found descriptors. Descriptors learnt from the AAS Registry expire after 10 minutes. Submodels and elements are not cached: a remote server is the owner of its data and a cache would serve stale values to callers whose access the remote server would refuse.
- **`RegistrySynchronizer` descriptors.** Shell descriptor: id, idShort, description, displayName, administration, asset kind, `globalAssetId`, asset type and `specificAssetIds`; endpoints `…/shells/{id}` (if the AAS Repository is served) and `…/aas` (if the shell is the AAS Service shell for the path variables), interface `AAS-<major>.<minor>` of the endpoint's version (re-review fix: Part 2 prescribes `AAS-<version>`/`SUBMODEL-<version>` per release, 3.1 → `AAS-3.1`, 3.2 → `AAS-3.2`; the `AAS-3.0` in the examples of later releases' OpenAPI files is a non-normative leftover, and BaSyx accepts any name. The default stays; `interfaceNames(aas, submodel)` overrides it per synchronizer, e.g. `interfaceNames("AAS-3.0", "SUBMODEL-3.0")` as an opt-in for Tractus-X / Catena-X style consumers that look for the 3.0 names; names must be non-blank and at most 128 characters), `endpointProtocol` the URL scheme in upper case (`HTTP`, `HTTPS`), `endpointProtocolVersion` `1.1`. Its submodel descriptors are those of the merged references (own and `submodelIdsOf` of every non-remote provider) whose responsible provider is local and finds the submodel: id, idShort, semanticId, supplementalSemanticIds, description, displayName, administration; endpoints `…/submodels/{id}` and the superpath (`…/shells/{aasId}/submodels/{id}`, or `…/aas/submodels/{id}` without AAS Repository), interface `SUBMODEL-<major>.<minor>`. URLs over 2048 characters (the schema's `href` limit) are left out with a warning; a descriptor left without endpoint is not registered (never an empty `endpoints` list). BaSyx m15 registries accept these descriptors.
- **Updates keep foreign submodel descriptors (review fix: no lost updates).** Registering reads the shell's descriptor: if absent it is created (`POST`, with the submodel descriptors). Otherwise the shell descriptor is replaced (`PUT`, carrying the submodel descriptors the registry has) only if its own attributes changed (compared as JSON without nulls and empty lists), and the endpoint's submodel descriptors are managed one by one through the sub-resources `…/shell-descriptors/{id}/submodel-descriptors` (`POST`, `PUT` on 409, only if changed; `DELETE` for existing ones in the endpoint's own URL forms that the shell no longer has). Foreign submodel descriptors are thus never rewritten; only the rare `PUT` after an attribute change can lose one added in the same instant. Re-review fixes: the comparison covers only what the synchronizer sets (id, idShort, description, displayName, administration, asset kind and type, `globalAssetId`, `specificAssetIds`, and its own endpoints with interface, href, protocol and versions), so what a registry or another server adds (extensions, further endpoints, endpoint security attributes) causes no `PUT`, and a `PUT` keeps those additions. Of the submodel descriptors the shell no longer has, only those whose endpoints are *all* in the own URL forms are deleted; one that also has endpoints of others is replaced without ours (endpoints without `href` count for neither), so another server's endpoints are never lost. BaSyx m15 supports the sub-resources (integration test). Calls for the same shell are serialized inside the instance by striped locks (change thread, lifecycle thread, direct calls). Re-review fix: a second set of striped locks per submodel guards its Submodel Registry descriptor — an upsert, and the check that no other registration of the instance still has it together with the deletion — and the submodels of a registration are recorded before its registry calls, so a shell dropping a submodel cannot delete the descriptor another shell is registering at the same moment. The lock order is always shell → submodel (a submodel lock never takes a shell lock), so there is no deadlock. "Own" means the URL forms `<service>/submodels/…`, `<service>/shells/…`, `<service>/aas[/…]` (normalised), not everything below the service URL, so an endpoint at the host root does not claim other services of the host. `unregister` deletes the whole shell descriptor, foreign submodel descriptors included. With a Submodel Registry the submodel descriptors are upserted there too, and those registered before for the shell that are gone (and no other registration of the synchronizer has) are deleted.
- **Submodels of foreign shells (review fix).** `registerSubmodel(aasId, submodelId[, pathVariables])` adds the descriptor of a local submodel (endpoint `…/submodels/{id}`) below a shell descriptor another server registers, through the sub-resource, and to the Submodel Registry; a missing shell descriptor is a `RemoteAccessException` (retried by the lifecycle). `unregisterSubmodel` removes both. `registerSubmodels([pathVariables])` registers every listable local submodel in the Submodel Registry alone (for endpoints without own shells) and removes those of an earlier run that are no longer listed. All are remembered and repeated by `synchronize()`; `unregisterAll()` removes them too. Re-review fixes: `registerSubmodel` remembers the submodel *before* its registry calls, so a failed registration is retried by `synchronize()`; after `registerSubmodels`, the change listener keeps its set up to date (a local submodel created or changed through the endpoint with the same path variables is registered in the Submodel Registry, a deleted one unregistered).
- **Stale descriptors (review fix).** `removeStaleDescriptors(true)` (default off: it reads the whole registries on every synchronization, and shells the providers show only to some callers would be removed) makes `synchronize()` delete, for base paths without variables, descriptors whose endpoints are all exactly this endpoint's URLs for their own id but whose shell or submodel the providers (called without caller) no longer find, e.g. after deletions while the application was down. Descriptors with any other endpoint are never touched.
- **Triggers.** Writes through the SDK's own endpoints update the registry by themselves (next bullets). Changes that bypass the endpoints (an application writing to its own store) need the application: it calls `register(shellId[, pathVariables])` after creating or changing an entity and `unregister` after deleting it (a `register` of a shell no provider finds removes what this synchronizer registered for it and returns `false`), or relies on the periodic synchronization. `registerAll([pathVariables])` registers every listable shell and the AAS Service shell. `synchronize()` runs `registerAll()` (base paths without variables) and registers every other shell registered before again; `unregisterAll()` unregisters what this instance registered. Providers are called with a context without principal, the synchronizer's external base URL and path variables, and an optional bearer token supplier (`bearerToken(Supplier<String>)`) for providers that call other services.
- **Change notifications (core).** `aas.server.core` has a framework-neutral SPI `AasChangeListener` (`void onChange(AasChangeEvent)`, functional interface) in `org.eclipse.slm.aas.server.core.endpoint`. `AasChangeEvent` is a final class with a builder (like `RequestContext`, so it can grow): `type()`, `endpoint()`, `context()` (the request's `RequestContext`: path variables, external base URL, caller), `shellId()` and `submodelId()` as `Optional`. Types: `SHELL_CREATED` (`POST /shells`, a `PUT` that created), `SHELL_UPDATED` (`PUT /shells/{id}`, `PUT /aas`, `PUT …/asset-information`), `SHELL_DELETED`; `SUBMODEL_CREATED` (`POST /submodels`, a `PUT` that created), `SUBMODEL_UPDATED` (`PUT`, `PATCH` incl. `$metadata`/`$value`), `SUBMODEL_DELETED` — below a shell (`/shells/{aasId}/submodels/{smId}`, `/aas/submodels/{smId}`) with the shell id too; `SUBMODEL_REFERENCE_ADDED`/`_REMOVED` (`…/submodel-refs`, and the superpath `DELETE` that removes the shell's own reference). Element, attachment, thumbnail, concept description writes and operations are not reported (nothing a registry describes); listeners ignore types they do not know. Listeners are registered on `AasEndpoint.Builder.changeListeners(...)` (several allowed) or, for listeners that need the built endpoint (a synchronizer is built from it), on the handler: `AasEndpointHandler.of(endpoint, listeners)`. The handler records the events after the provider calls succeeded and calls the listeners only for a 2xx answer, synchronously on the request thread before returning, in registration order; a write that fails causes no event even if a provider changed something before the failure (healed by the periodic synchronization). A listener exception is logged and changes neither the response nor the other listeners' calls. Listeners must be fast; slow work belongs on their own executor.
- **Registry updates on change.** `RegistrySynchronizer.changeListener()` acts on the events of its own endpoint (identity of `event.endpoint()`, so one listener may be given to every handler) and queues the work: a shell event or a reference change re-registers the shell; only `SHELL_DELETED` unregisters (if the providers no longer find it; re-review fix: a shell this instance never registered only if the registry's descriptor has endpoints that are all exactly this endpoint's URLs for it, so a descriptor of another server with the same id is left alone). Review fix: after any other event a shell the providers (called without caller) do not find is left as it is, since it may be visible only to some callers; the explicit `register` and the full `synchronize()` keep removing what this synchronizer registered for a shell they no longer find (documented). A `SUBMODEL_DELETED` also removes the endpoint's own URL forms from the Submodel Registry descriptor, even if this instance did not register it (e.g. after a restart): re-review fix, the descriptor is deleted only if all its endpoints are ours, otherwise replaced without ours; and updates the submodel's registrations below foreign shells; a submodel event re-registers the shell it was written below and every shell this synchronizer registered with that submodel, which upserts or deletes its descriptor in the Submodel Registry; a submodel created through `/submodels` also re-registers every registered shell (same path variables) that references it by then (own references or `submodelIdsOf`; one provider read per registered shell). Only submodels of local providers count (a `RemoteSubmodelProvider`'s are skipped), and the foreign submodel descriptors of a shell are kept as for every `register`. Threading: the registry calls run on one daemon thread owned by the synchronizer (`aas-registry-change`, started on the first change, ended after a minute idle) with a bounded queue (`maxPendingChanges`, default 10 000); a change already queued for the same shell or submodel (and path variables) is coalesced, and the work reads the providers when it runs, so the latest state is registered. A full queue or a failing registry call is logged and left to the next `synchronize()`; the write itself never waits for or fails on the registry. `Builder.changeExecutor(Executor)` replaces the thread (tests use a direct executor; the synchronizer neither bounds nor shuts a given executor down). `RegistrySynchronizer` is `AutoCloseable`: `close()` stops the thread (waiting up to 5 s), drops queued changes and ignores later ones; `register`/`synchronize` keep working. Re-review fix: a change task that still runs after `close()` (past the 5 s, or on a given executor) checks the closed flag before every registry write and stops; since it holds the shell's lock and records its registration first, the lifecycle's `unregisterAll()` after `close()` waits for its one write in progress and then removes it.
- **Failures.** `register` and `unregister` throw (`RemoteAccessException` for registry failures, provider exceptions as they are); `registerAll`, `synchronize` and `unregisterAll` log and count failures in a `SyncResult` and never throw. Review fix: a registry's permanent 4xx rejection (any 4xx except 401, 403, 404, 408, 409, 423, 425, 429) is counted as `rejected()`, not `failed()`; `isComplete()` ignores rejections, so the lifecycle logs them and ends the retries instead of re-sending the same descriptor forever.
- **Spring.** The application defines `RegistrySynchronizer` beans (one per endpoint it registers; the registry clients come from the client factories). `RegistrySynchronizationAutoConfiguration` runs them with `RegistrySynchronizationLifecycle` (a `SmartLifecycle` in the default phase, so after the web server starts and before it stops): `synchronize()` on a daemon thread at startup; if anything failed, again after `aas.server.registry.retry-delay` (default 30 s), doubled up to `max-retry-delay` (10 min), until one run is complete; then every `sync-interval` if set (default none); on shutdown `unregisterAll()` if `unregister-on-shutdown` (default `false`: descriptors outlive restarts and rolling updates). `aas.server.registry.enabled=false` switches it off. A registry that loses its data (BaSyx in-memory registries on restart) is repaired only by `sync-interval`. The auto-configuration also defines the `AasChangeListener` bean `registrySynchronizationChangeListener` (`RegistrySynchronizationChangeListener`, passing every event to the change listener of every `RegistrySynchronizer` bean), unless `aas.server.registry.sync-on-change=false` (default `true`) or a bean of that name exists. `AasServerAutoConfiguration` of `aas.server.spring` gives every `AasChangeListener` bean to the handlers of all endpoints it serves (`AasRouterFunctions.of(endpoints, listeners)`), so writes through an auto-configured endpoint update its synchronizer's registry without further wiring; an application with its own `aasRouterFunction` passes the listeners itself. When the lifecycle stops it closes the synchronizers before `unregisterAll()`, so no change re-registers a shell after it was unregistered; Spring also closes them as beans (inferred `close`). Review fixes: the properties are validated when the lifecycle is created (`retry-delay` > 0, `max-retry-delay` ≥ `retry-delay`, `sync-interval` unset or > 0); every run and every scheduling checks a run generation, so nothing is scheduled after `stop()`; `stop()` waits up to 10 s for a running synchronization (which also checks the generation between synchronizers) before `unregisterAll()`, and skips the unregistration with a warning if the run does not end; any `Throwable` of a run is logged and the run retried; `start()` after `stop()` reopens the synchronizers (`RegistrySynchronizer.reopen()`) and starts anew. Re-review fixes: the retry delay is `volatile` and doubled under the lifecycle's monitor; `stop()` is documented to block the stopping thread for up to 10 s (running synchronization) plus up to 5 s per synchronizer (`close()`) plus the registry calls of `unregisterAll()` (bounded by the registry clients' read timeout); `spring.lifecycle.timeout-per-shutdown-phase` does not cut a synchronous `stop()` short, so the platform's shutdown grace period must allow for it. The auto-configuration is ordered after `AasServerAutoConfiguration`; its `@ConditionalOnBean(RegistrySynchronizer.class)` sees the application's bean definitions, a synchronizer from another auto-configuration must be ordered before it. `RemoteSubmodelProvider.Builder.clock` is package-private (tests only).

### 3.9 Moved and removed types

| Today (`aas.repositories`) | New |
|---|---|
| `SubmodelServiceFactory` + `AbstractSubmodelService` | `TypedSubmodelProvider` / `SubmodelProvider` |
| `SubmodelRepositoryFactory` + `AbstractSubmodelRepository` | `AasEndpoint` with several submodel providers |
| `AasFactory` + `AbstractAasService` | `ShellProvider` + `AasEndpoint.Builder.aasService(String | Function<RequestContext, String>)`, with `shellRepository(false)` for the AAS Service alone (phase 3) |
| `AasRepository`, `AbstractAasRepository` | `ShellProvider` (+ `WritableShellProvider`) |
| `*HTTPApi`, `*HTTPApiController` | removed; routes come from the adapter |
| `PathInspector` | `AasEndpoint.shellUrl/submodelUrl` |
| `SubmodelValueOnly`, `GetSubmodelsValueOnlyResult` | removed (ValueOnly from `aas.core`; no collective endpoint) |
| `exceptions.*` | `AasServerException` and subclasses |
| `SubmodelUtils` | `aas.model` (`org.eclipse.slm.aas.model.SubmodelUtils`) |
| `AasHttpConfiguration`, `String2Base64UrlEncodedIdentifier`, `SubmodelRepositoryRestControllerExceptionHandler` | removed |

The `aas.model` types that only `aas.repositories` uses are deleted in the last phase.

Phase 6: deleted `aas.repositories` and, of `aas.model`, the types it alone used: `shared.GenericPagedResult`, `shared.PagedResult`, `shared.PagedResultPagingMetadata` (used only by the next three), `submodelregistry.respones.GetSubmodelDescriptorsResult`, `submodelrepository.exceptions.SubmodelNotFoundException` and `submodelrepository.responses.SubmodelQueryResult`. Kept: `IDTASubmodelTemplates` and `SubmodelUtils` (moved, same members, now a final class). Also deleted afterwards: `shellrepository.exceptions.ShellNotFoundException` (only used by the external app Eclipse SLM) and `submodelregistry.exceptions.SubmodelDescriptorNotFoundException` (used by nobody); both were Spring `@ResponseStatus` exceptions. Eclipse SLM uses `org.eclipse.slm.aas.server.core.error.NotFoundException` (`aas.server.core`) or defines its own exception. `aas.model` no longer depends on `spring-context`, `spring-web`, `jakarta.validation-api` and `swagger-annotations`, and depends on `aas4j-model` only instead of `aas4j-dataformat-aasx` (apps declare the AASX dependency themselves); the root POM drops `basyx.version`, `swagger.version` and the `swagger-annotations` management. The BOM no longer manages `aas.repositories`; its consumer test asserts that. Migration: `docs/server/MIGRATION.md` and `docs/server/MIGRATION-AGENT.md`.

## 4. Testing

- **Core unit tests** run without Spring. They cover:
  - routing, id decoding and idShort path validation;
  - `level`/`extent`, the composite cursor;
  - element and ValueOnly derivation, merging of `submodelIdsOf`;
  - the superpath check, error mapping, list error policies;
  - the profiles in `/description`, URL building.
- **Contract tests over HTTP.**
  - A test app (`@SpringBootTest`, random port) mounts endpoints with test providers.
  - The new clients exercise every served endpoint in V3.0, V3.1 and V3.2, with `detectProfile()`.
  - Every response is read back with AAS4J.
- **BaSyx comparison.**
  - The same shells, submodels and concept descriptions are loaded into BaSyx milestone-15 (Testcontainers) and into the SDK server.
  - Normalised JSON responses are compared: full, `$value`, `$metadata`, `$path`, `level=core`.
  - Deviations that the specification allows are documented.
- **Remote and registry** are tested against a BaSyx registry and repository in Testcontainers. Forwarding of the caller's token is checked with WireMock.
- **Optional capabilities** are covered by contract tests with test providers implementing them, and by 501 tests without them.

## 5. Implementation phases

Every phase is planned, implemented with reviews, merged into `main` with `--no-ff` and pushed, as for the clients.

| Phase | Content |
|---|---|
| 1 | Extract `aas.core` from `aas.clients.core`, switch the clients over, replace `aas.clients.bom` with `aas.bom`. No behaviour change; all client tests stay green. Update `docs/clients/*` (imports, BOM) in the same merge, because SLM is migrating against the snapshot. **Done** (§2.1). |
| 2 | `aas.server.core` + `aas.server.spring` (foundation): providers, `TypedSubmodelProvider`, `AasEndpoint`, read access to the Submodel Repository (elements, `$value`, `$metadata`, `$reference`, `$path`, `level`/`extent`, paging), errors, `/description`, base-path variables, AAS4J mapper, `RequestContext`, URL building. `/serialization` was pulled forward as JSON of submodels (part of SSP-002, which `/description` announces). **Done** (`docs/superpowers/plans/2026-12-04-server-phase2-core-submodels.md`). |
| 3 | Shells and concept descriptions, read access: AAS Repository with superpaths, `submodelIdsOf`, `TypedShellProvider`, AAS Service form, Concept Description Repository, `/serialization` with shells and concept descriptions (JSON; XML and AASX moved to phase 4). `RouteParser.isApiRoot` knows `shells`, `aas` and `concept-descriptions`, so that the overlap detection of `AasEndpoint` covers e.g. `/api` vs `/api/shells`. Decisions in §3.3. |
| 4 | Optional capabilities: writing, operations (sync and SDK-provided async), attachments, thumbnails, `/serialization` as XML and AASX, SSP-001 in `/description`. Decisions in §3.3. |
| 5 | `aas.server.remote`: `RemoteSubmodelProvider`, `RegistrySynchronizer`, the Spring lifecycle of the synchronizers, registry updates after writes through the endpoints (core SPI `AasChangeListener`); `X-Forwarded-Prefix` verified. Decisions in §3.5 and §3.8. |
| 6 | OpenAPI groups. Move `SubmodelUtils` to `aas.model`, delete `aas.repositories` and the `aas.model` types only it used. Docs: `docs/server/README.md`, `docs/server/MIGRATION.md` (with the SLM mapping of §3.9 and the URL changes), `docs/server/MIGRATION-AGENT.md`, root README. **Done** (`docs/superpowers/plans/2026-12-05-server-phase6-finish.md`); decisions in §3.7 and §3.9. |

**URL changes for SLM:**

| Old | New |
|---|---|
| `/resources/{aasId}/aas/submodels/{smId}` | `/resources/shells/{aasId}/submodels/{smId}` (superpath), or `/resources/submodels/{smId}` |
| `/resources/types/aas`, `/resources/types/submodels/aas/{smId}` | `/resources/types/aas`, `/resources/types/aas/submodels/{smId}` (AAS Service form) |

The `RegistrySynchronizer` re-registers the descriptors.

## 6. Conventions

As for the clients:
- Java 21, AAS4J 2.0.2;
- tests with JUnit 5, AssertJ and Testcontainers (BaSyx milestone-15);
- commit messages in the existing style, without any tool attribution.
