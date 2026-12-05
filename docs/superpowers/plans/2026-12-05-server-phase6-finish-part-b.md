# Server Redesign Phase 6: OpenAPI, Cleanup and Documentation — Implementation Plan, Part B

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

Continuation of `2026-12-05-server-phase6-finish.md` (read its context, conventions and decisions first). Tasks 6 – 9 add documentation only; Task 10 is the final build. New files are shown complete, changed files as `git` patches; code blocks use four backticks because the Markdown contains three.

## Tasks (continued)

### Task 6: Server guide `docs/server/README.md`

**Files:**
- Create: `docs/server/README.md`

The usage guide of spec §5 phase 6: modules, providers, endpoints, capabilities, async, errors, the Spring properties (`aas.server.openapi.enabled` and `aas.server.registry.*`), OpenAPI, the trust model of remote submodels, registry synchronization, forwarded headers and limits. Every name in it was checked against the code of phases 2 – 6 (builder methods, defaults, property names).

- [ ] **Step 1: Write `docs/server/README.md`**

Create `docs/server/README.md`:

````markdown
# AAS Server

The server modules publish an application's own data as Asset Administration Shells, Submodels and Concept
Descriptions over the AAS HTTP API (IDTA-01002 Part 2, V3.0, V3.1 and V3.2).
The shells and submodels are "virtual": providers generate them from the application's entities on request, and the
SDK does the HTTP part (routing, ids, modifiers, paging, ValueOnly, errors, `/description`, `/serialization`).

- [Modules](#modules)
- [Providers](#providers)
- [Endpoints](#endpoints)
- [Optional capabilities](#optional-capabilities)
- [Operations and async execution](#operations-and-async-execution)
- [Errors](#errors)
- [Spring Boot](#spring-boot)
- [OpenAPI](#openapi)
- [Remote submodels](#remote-submodels)
- [Registry synchronization](#registry-synchronization)
- [Base URLs, forwarded headers and limits](#base-urls-forwarded-headers-and-limits)
- [Migration from `aas.repositories`](MIGRATION.md)

## Modules

| Module | Content |
|---|---|
| `aas.server.core` | Providers, `AasEndpoint`, request handling (`AasEndpointHandler`), URL building; no web framework. Everything below `org.eclipse.slm.aas.server.core.internal` is not API. |
| `aas.server.spring` | Spring MVC adapter: serves every `AasEndpoint` bean, auto-configuration, springdoc groups. |
| `aas.server.remote` | `RemoteSubmodelProvider` (submodels of other servers, found through the registries) and `RegistrySynchronizer` (registers the endpoint's shells and submodels), with a Spring lifecycle. |

All are managed by `aas.bom`:

```xml
<dependencyManagement>
    <dependencies>
        <dependency>
            <groupId>org.eclipse.slm</groupId>
            <artifactId>aas.bom</artifactId>
            <version>1.1.0-SNAPSHOT</version>
            <type>pom</type>
            <scope>import</scope>
        </dependency>
    </dependencies>
</dependencyManagement>

<dependencies>
    <dependency>
        <groupId>org.eclipse.slm</groupId>
        <artifactId>aas.server.spring</artifactId>
    </dependency>
    <!-- only for remote submodels and registry synchronization -->
    <dependency>
        <groupId>org.eclipse.slm</groupId>
        <artifactId>aas.server.remote</artifactId>
    </dependency>
</dependencies>
```

The model types are AAS4J (`org.eclipse.digitaltwin.aas4j.v3.model`); no BaSyx type appears in the API.
`/serialization` as XML or AASX needs `aas4j-dataformat-xml` or `aas4j-dataformat-aasx` on the class path (optional
dependencies of `aas.server.core`); without them only JSON is offered.

## Providers

**One provider serves one kind of submodel** ("the DeviceInfo submodel of any resource"), not one submodel: it derives
the entity from the requested id and generates the submodel.

```java
public interface SubmodelProvider {
    boolean handles(String submodelId);
    Optional<Submodel> getSubmodel(String submodelId, RequestContext ctx);
    default List<String> submodelIdsOf(String shellId, RequestContext ctx) { return List.of(); }
    default Page<Submodel> listSubmodels(SubmodelFilter filter, PageRequest page, RequestContext ctx) { return Page.empty(); }
    default Optional<SubmodelElement> getSubmodelElement(String submodelId, IdShortPath path, RequestContext ctx) { ... }
    default Set<FilterParameter> supportedFilters() { return Set.of(); }
}
```

- `handles(id)` claims an id; the first provider of the endpoint that claims it answers (registration order).
  `Optional.empty()` from `getSubmodel` is a 404.
- `submodelIdsOf(shellId)` contributes submodels to a shell: the SDK adds them to the shell's submodel references, in
  `GET /shells/{id}`, `/submodel-refs` and the superpath check.
- `listSubmodels` makes the provider's submodels appear in `GET /submodels` and `/serialization`. A provider without
  native paging returns all of them (`Page.last(list)`) and the SDK pages; one with native paging uses the
  `PageRequest` and returns its own cursor. The SDK applies every filter the provider does not name in
  `supportedFilters()`.
- `getSubmodelElement` is an optional shortcut; by default the SDK takes the element from the submodel.
- The SDK derives everything else: elements, `$value`, `$metadata`, `$reference`, `$path`, `level`, `extent`, paging,
  `/serialization`.

`ShellProvider` (`getShell`, `listShells`) and `ConceptDescriptionProvider` (`getConceptDescription`,
`listConceptDescriptions`) follow the same pattern.

**`TypedSubmodelProvider<K>`** covers the common case "id prefix plus entity key"; `TypedShellProvider<K>` is the same
for shells:

```java
@Component
class DeviceInfoProvider extends TypedSubmodelProvider<UUID> {

    private final ResourceService resources;

    DeviceInfoProvider(ResourceService resources) {
        super("DeviceInfo-");
        this.resources = resources;
    }

    @Override
    protected Optional<UUID> parseKey(String rest) {     // an invalid key is "not this provider's id"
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
    protected Optional<Submodel> generate(UUID resourceId, RequestContext ctx) {
        return resources.find(resourceId).map(DeviceInfoSubmodel::of);
    }

    @Override
    public List<String> submodelIdsOf(String shellId, RequestContext ctx) {   // shell "Resource_<uuid>"
        return shellId.startsWith("Resource_") ? List.of(submodelId(UUID.fromString(shellId.substring(9)))) : List.of();
    }
}
```

`submodelId(key)` builds the id (`DeviceInfo-<uuid>`), `key(id)` reads it back. The key may contain `-`: only the
prefix is fixed.

**`RequestContext`** carries the API version, the external base URL, the base-path variables
(`pathVariable("resourceId")`), the principal, the bearer token (never printed), the service URL and the request
headers (without `Cookie` and `Proxy-Authorization`). Use it to authorize per caller and to build URLs.

## Endpoints

An `AasEndpoint` is one AAS server below one base path:

```java
@Bean
AasEndpoint resourcesEndpoint(ResourceShellProvider shells, DeviceInfoProvider deviceInfo,
                              SoftwareProvider software, RemoteSubmodelProvider remote) {
    return AasEndpoint.builder("/resources")
            .apiVersion(ApiVersion.V3_0)                   // default: the latest, V3.2
            .shells(shells)
            .submodels(deviceInfo, software, remote)       // remote last: it claims every id the others leave
            .listErrors(ListErrorPolicy.SKIP_AND_LOG)      // default FAIL
            .build();
}
```

| Builder method | Meaning |
|---|---|
| `shells(...)`, `submodels(...)`, `conceptDescriptions(...)` | Providers per kind, in the order they are asked. An endpoint serves `/shells`, `/submodels` and `/concept-descriptions` only if it has providers of the kind; other paths below the base path stay with the application. |
| `apiVersion(ApiVersion)` | The version of the paths, modifiers and status codes (`V3_0`, `V3_1`, `V3_2`; default the latest, `V3_2`). Routes of later versions are 404. |
| `aasService(String shellId)`, `aasService(Function<RequestContext, String>)` | Also serves the AAS Service form: `/aas`, `/aas/asset-information`, `/aas/submodel-refs`, `/aas/submodels/{smId}/…` for one shell, fixed or derived from base-path variables. `null` or blank is 404. |
| `shellRepository(false)` | Serves `/aas` only, not `/shells` (requires `aasService`). |
| `listErrors(ListErrorPolicy)` | `FAIL`: a failing provider fails the list. `SKIP_AND_LOG`: it is left out and logged. Only lists; single reads always fail. |
| `externalBaseUrl(URI)` | Base URL for `Location` headers and descriptors instead of the request's. |
| `asyncOperations(AsyncOperations)` | Executor, timeouts and store of `invoke-async`. |
| `maxRequestBodySize(long)` | Largest request body (default 16 MiB); larger is 413. |
| `changeListeners(...)` | `AasChangeListener`s told about successful writes. |

**Base-path variables** are allowed: `AasEndpoint.builder("/services/offerings/{offeringId}/versions")`. Their values
reach the providers through `RequestContext.pathVariables()`.

**URLs.** `shellUrl`, `submodelUrl`, `superpathSubmodelUrl`, `aasServiceUrl`, `aasServiceSubmodelUrl` and
`conceptDescriptionUrl` build the URLs of the endpoint's resources, with Base64URL-encoded ids, either from a
`RequestContext` or from a base URL and the path variables:

```java
String url = endpoint.submodelUrl(ctx, deviceInfo.submodelId(resourceId));
// https://slm.example.com/resources/submodels/RGV2aWNlSW5mby0...
```

A URL of an API the endpoint does not serve throws `IllegalStateException`, a missing path variable
`IllegalArgumentException`.

**Overlaps.** Endpoints that could receive the same request fail at startup: equal base paths, or one a prefix of the
other where the longer one continues with an API root (`shells`, `submodels`, `aas`, …) or a variable. A variable
matches any literal, so `/resources/{id}` and `/resources/types` overlap; use distinct shapes such as
`/resources/types` and `/resources/items/{id}`.

**Without Spring**, `AasEndpointHandler.of(endpoint)` handles an `AasRequest` and returns an `AasResponse`; an adapter
for another framework maps its request and response to these.

## Optional capabilities

A provider that implements one of these interfaces serves more methods:

| Interface | Served |
|---|---|
| `WritableShellProvider` | `POST /shells`, `PUT`/`DELETE /shells/{id}`, `PUT …/asset-information`, `POST`/`DELETE …/submodel-refs` |
| `ThumbnailProvider` | `GET`/`PUT`/`DELETE …/asset-information/thumbnail` |
| `WritableSubmodelProvider` | `POST`, `PUT`, `PATCH`, `DELETE` of submodels and elements, `$metadata`/`$value` `PATCH`, Blob attachments |
| `OperationProvider` | `invoke`; the SDK adds `invoke-async`, `operation-status` and `operation-results` |
| `AttachmentProvider` | `GET`/`PUT`/`DELETE …/attachment` of File elements |
| `WritableConceptDescriptionProvider` | `POST`, `PUT`, `DELETE` of concept descriptions |

A method is served if at least one provider of the kind has the capability; for a resource whose provider lacks it
the answer is 501. Without any provider with the capability, the method is 501 on every resource. `/description`
announces SSP-002 (read) or, when the providers together have every capability of the Full profile, SSP-001.

`putSubmodel` returns `PutResult.CREATED` or `REPLACED`; from V3.1 a created resource is answered 201 with
`Location`, otherwise 204. The element defaults of `WritableSubmodelProvider` read the submodel, edit it and write it
back with `putSubmodel`; override them where the store can do better. Request bodies are read with AAS4J and checked
(idShort pattern, ids) before a provider is called.

## Operations and async execution

`OperationProvider.invokeOperation(submodelId, path, operation, request, ctx)` runs an operation synchronously and
returns an AAS4J `OperationResult`; a `null` result counts as success. `$value` requests are converted by the SDK.

`invoke-async` runs the synchronous call on an executor and keeps handle and state in an `AsyncExecutionStore`:

```java
AasEndpoint.builder("/api")
        .submodels(operations)
        .asyncOperations(AsyncOperations.builder()
                .executor(executor)                                      // default: a virtual thread per call
                .defaultTimeout(Duration.ofMinutes(5))                   // default 1 h
                .maxTimeout(Duration.ofHours(1))                         // default 24 h; larger clientTimeoutDuration is 400
                .resultTtl(Duration.ofMinutes(10))                       // how long results stay readable
                .maxOperations(1000)                                     // more running or kept: 503 with Retry-After
                .build())
        .build();
```

The default store is in memory (`InMemoryAsyncExecutionStore`), so handles are lost on restart and not shared between
instances; behind a load balancer use sticky sessions or a shared `store(...)`.

The call runs detached from the request thread: no `SecurityContextHolder`, `RequestContextHolder`, MDC or
transaction. Providers use the `RequestContext` they are passed; its bearer token is that of the `invoke-async`
request and may expire during long calls.

## Errors

- `Optional.empty()` from a provider is 404.
- Providers throw `AasServerException` subclasses for other answers: `BadRequestException` (400),
  `UnauthorizedException` (401), `ForbiddenException` (403), `NotFoundException` (404), `ConflictException` (409),
  `PayloadTooLargeException` (413), `NotImplementedException` (501), `BadGatewayException` (502).
- Any other exception is a 500 whose `Result` carries a correlation id; the exception is logged with it, the body
  contains no internals.
- Every error body is the specification's `Result` (`messages` with `messageType`, `text`, `code`, `correlationId`,
  `timestamp`).
- A method the specification defines but the endpoint does not serve is 501, any other method 405 with `Allow`.
  `OPTIONS` is never claimed, so CORS stays with Spring MVC.

## Spring Boot

With `aas.server.spring` on the class path, every `AasEndpoint` bean of a servlet web application is served:

- `AasServerAutoConfiguration` registers one `RouterFunction` bean, `aasRouterFunction`; define a bean of that name to
  register the routes yourself (`AasRouterFunctions.of(endpoints, listeners)`).
- No component scan of `org.eclipse.slm.aas` and no controller subclasses are needed.
- Only the API roots below a base path are claimed (`shells`, `submodels`, `aas`, `concept-descriptions`,
  `description`, `serialization`, `query` from V3.1, as far as the endpoint serves them); the application's own
  controllers below the same prefix keep working.
- Responses are written with the SDK's AAS4J mapper; the application's `ObjectMapper` is neither used nor changed.
- `principal` comes from the request, `bearerToken` from an OAuth2 resource-server token (if
  `spring-security-oauth2-resource-server` is present) or the `Authorization: Bearer` header. Securing the paths is the
  application's security configuration.
- Every `AasChangeListener` bean is told about the writes of every endpoint.

Configuration properties:

| Property | Default | Meaning |
|---|---|---|
| `aas.server.openapi.enabled` | `true` | One springdoc group per endpoint (see [OpenAPI](#openapi)). |
| `aas.server.registry.enabled` | `true` | Runs the `RegistrySynchronizer` beans (`aas.server.remote`). |
| `aas.server.registry.retry-delay` | `30s` | First retry after a synchronization with failures; doubled each time. |
| `aas.server.registry.max-retry-delay` | `10m` | Longest retry delay. |
| `aas.server.registry.sync-interval` | none | Periodic full synchronization after a complete run (repairs registries that lost their data). |
| `aas.server.registry.unregister-on-shutdown` | `false` | Removes the registered descriptors when the application stops. |
| `aas.server.registry.sync-on-change` | `true` | Updates the registries after writes through the endpoints. |

Spring Boot's multipart limits (`spring.servlet.multipart.max-file-size`, 1 MB, and `max-request-size`, 10 MB, by
default) apply to uploads before the endpoint's `maxRequestBodySize`; raise them for larger attachments.

## OpenAPI

If the application uses springdoc (for example `org.springdoc:springdoc-openapi-starter-webmvc-ui` 3.x), each
`AasEndpoint` bean gets its own group, named `aas` plus its base path segments without braces:

| Base path | Group | Document |
|---|---|---|
| `/resources` | `aas-resources` | `/v3/api-docs/aas-resources` |
| `/services/offerings/{offeringId}/versions` | `aas-services-offerings-offeringId-versions` | `/v3/api-docs/aas-services-offerings-offeringId-versions` |

A group lists exactly the operations the endpoint serves: write methods only with a writable provider, `invoke` only
with an operation provider, `/shells` only without `shellRepository(false)`, and so on. Base-path variables are path
parameters; ids are Base64URL strings; query parameters, request bodies, status codes and media types follow the
version of the endpoint. The paging envelopes, `Result`, `Message`, `BaseOperationResult` and `ServiceDescription` are
described in full; the metamodel types (`Submodel`, `SubmodelElement`, …) are named schemas that refer to the
specification instead of repeating its JSON schema.

The groups are bean definitions `aasOpenApiGroup.<endpoint bean name>`, registered while the configuration is read,
so endpoint beans must be defined in the application's configuration (or an auto-configuration that runs before
`AasOpenApiAutoConfiguration`). The application's own groups and the default document `/v3/api-docs` are not changed.
To add an endpoint to a document of your own, use `AasOpenApi.customizer(endpoint)`; `AasOpenApi.group(endpoint)`
builds the group as above. `aas.server.openapi.enabled=false` switches the groups off.

## Remote submodels

`RemoteSubmodelProvider` (in `aas.server.remote`) serves submodels of other servers as if they were the endpoint's:
it contributes the submodel descriptors the AAS Registry has for a shell to the shell's references and reads them
from their server on access (submodel, elements, `$value`, operations, File attachments; remote submodels are
read-only).

```java
@Bean
RemoteSubmodelProvider remoteSubmodels(AasRegistryClient aasRegistry, SubmodelRegistryClient submodelRegistry) {
    return RemoteSubmodelProvider.builder()
            .aasRegistry(aasRegistry)
            .submodelRegistry(submodelRegistry)         // optional: direct /submodels/{id} of remote submodels
            .trustedHosts("*.slm.example.com", "basyx:8081")
            .build();
}
```

Register it after the local submodel providers: it claims every id they leave (`handles(Predicate)` narrows it).

**Trust.** Descriptors are written by others, so their `href`s are not trusted by default; `build()` requires one of:

- `trustedHosts(...)`: `host`, `host:port` or `*.domain[:port]`. The caller's bearer token (or the fixed
  credentials) is sent to these hosts, over `https` only unless `allowInsecureHttp()`.
- `allowHref(Predicate<URI>)` or `allowAnyHost()`: further hosts that are called without credentials, unless
  `forwardCredentialsToAnyHost()`.

Descriptors whose endpoints are all not allowed are skipped and logged. Redirects are not followed (502).

**Credentials.** By default the caller's token is forwarded. `serviceAuth(interceptor)` uses fixed credentials for
every call instead; `anonymousAuth(interceptor)` uses them only for callers without token, which gives every
anonymous caller the rights of these credentials.

**Loops and self.** Remote calls carry `X-AAS-Remote-Hop: 1`, and a request with it is not resolved remotely, so two
servers that list each other's submodels do not call each other in circles; proxies between them must pass the
header on. Descriptors pointing at the endpoint itself are skipped (`excludeSelf`, `selfUrls(...)` for other names
of the application).

**Limits and caching.** `maxSubmodelSize` and `maxAttachmentSize` (16 MiB each) bound what is read; larger is 502.
Descriptors are cached for `cacheTtl` (10 s); submodels are never cached. Remote submodels are not part of
`GET /submodels`.

**Errors.** Remote 404 is 404; 400, 403, 409 and 501 are passed on; a remote 401 is 403 for a forwarded token and 502
for fixed or withheld credentials; transport failures are 500 with a correlation id. A failing AAS Registry leaves the
last known references.

## Registry synchronization

`RegistrySynchronizer` builds shell and submodel descriptors from an endpoint and its providers and keeps them in the
AAS Registry and the Submodel Registry:

```java
@Bean
RegistrySynchronizer resourcesRegistration(AasEndpoint resourcesEndpoint, AasRegistryClient aasRegistry,
                                           SubmodelRegistryClient submodelRegistry) {
    return RegistrySynchronizer.builder(resourcesEndpoint)
            .aasRegistry(aasRegistry)
            .submodelRegistry(submodelRegistry)
            .externalBaseUrl(URI.create("https://slm.example.com/resource-management"))   // or the endpoint's
            .build();
}
```

- `register(shellId[, pathVariables])` creates or updates the shell's descriptor and its submodel descriptors;
  `unregister(shellId)` removes them. Call them when the application changes an entity outside the endpoint.
- `registerAll([pathVariables])` registers every listable shell; `synchronize()` does so for base paths without
  variables and repeats every earlier registration; `unregisterAll()` removes what this instance registered.
- `registerSubmodel(aasId, submodelId)` adds a local submodel below a shell another server registers;
  `registerSubmodels()` registers listable submodels in the Submodel Registry alone.
- Descriptors carry the endpoint's URLs (`…/shells/{id}`, `…/aas`, `…/submodels/{id}` and the superpaths) with the
  interface `AAS-<major>.<minor>` / `SUBMODEL-<major>.<minor>` of the endpoint's version (`interfaceNames(...)`
  overrides it).
- Foreign submodel descriptors and other servers' endpoints in a descriptor are never removed;
  `removeStaleDescriptors(true)` deletes descriptors of this endpoint whose shell or submodel no longer exists.
- `register` and `unregister` throw on failure; `registerAll`, `synchronize` and `unregisterAll` return a
  `SyncResult` and never throw.

In Spring Boot, `RegistrySynchronizationAutoConfiguration` runs every `RegistrySynchronizer` bean: `synchronize()`
after startup, retries while anything failed, optionally every `sync-interval`, and `unregisterAll()` on shutdown if
configured (properties in [Spring Boot](#spring-boot)). Writes through the endpoints update the registries by
themselves (`sync-on-change`).

## Base URLs, forwarded headers and limits

- **External base URL.** `Location` headers and URLs built from a `RequestContext` use scheme, host, port and context
  path of the request. Behind a proxy, enable Spring's forwarded-header support:

  ```properties
  server.request.header.forwarded.strategy=framework
  # only if the proxy sets X-Forwarded-Prefix
  server.request.header.forwarded.use-prefix=true
  ```

  The SDK reads no forwarded header itself; enable this only behind a proxy that sets or strips the headers.
  Otherwise set `externalBaseUrl(URI)` on the endpoint. The `RegistrySynchronizer` has no request and needs its own
  `externalBaseUrl` or the endpoint's.
- **Request bodies** are held in memory and bounded by `maxRequestBodySize` (16 MiB): 413.
- **Remote reads** are bounded by `maxSubmodelSize` and `maxAttachmentSize` of the `RemoteSubmodelProvider`.
- **Async executions** are bounded by `AsyncOperations.maxOperations` and `maxTimeout`.
````

- [ ] **Step 2: Commit**

````bash
git add docs/server/README.md
git commit -m "docs(server): Add the server guide"
````


### Task 7: Migration guide `docs/server/MIGRATION.md`

**Files:**
- Create: `docs/server/MIGRATION.md`

The mapping of spec §3.9 (corrected: `aasServiceForm(true)` became `aasService(...)` in phase 3), type by type from the old `aas.repositories` interfaces and controllers, the SLM example (`DeviceInfo`, the resources repository with its hand-written remote merge, resource types as AAS Service), the URL changes of spec §5 (completed with the service offerings path), the behaviour changes and the `aas.model` changes of Task 2.

- [ ] **Step 1: Write `docs/server/MIGRATION.md`**

Create `docs/server/MIGRATION.md`:

````markdown
# Migration from `aas.repositories` to `aas.server.*`

The module `org.eclipse.slm:aas.repositories` was removed in 1.1.0.
Its replacement is `aas.server.core` (providers, endpoints) with `aas.server.spring` (Spring MVC) and, for remote
submodels and registry descriptors, `aas.server.remote`. The [server guide](README.md) describes the new API; this
file maps the old one onto it.

There is no compatibility layer: the controllers, factories and abstract services are gone, and the BaSyx types they
used (`SubmodelService`, `Base64UrlEncodedIdentifier`, `CursorResult`, `PaginationInfo`, `ElementDoesNotExistException`,
…) are not part of the new API.

- [1. What changes conceptually](#1-what-changes-conceptually)
- [2. Build files](#2-build-files)
- [3. Type mapping](#3-type-mapping)
- [4. Example: Eclipse SLM resources](#4-example-eclipse-slm-resources)
- [5. URL changes](#5-url-changes)
- [6. Behaviour changes](#6-behaviour-changes)
- [7. `aas.model`](#7-aasmodel)

## 1. What changes conceptually

| `aas.repositories` | `aas.server.*` |
|---|---|
| An abstract controller subclass with `@RequestMapping` per API (`MultiSubmodelRepositoryHTTPApiController`, `AasServiceHTTPApiController`, …). | An `AasEndpoint` bean per base path; the Spring adapter serves every API it covers. No controllers. |
| A factory per shell: `getSubmodelRepository(aasId)`, `getSubmodelService(aasId)` create objects per request. | A provider per kind of submodel or shell, a singleton bean, asked with the requested id. |
| Routing by id prefix: `addSubmodelServiceFactory("DeviceInfo", …)` and `submodelId.split("-")[0]`. | `handles(id)`; `TypedSubmodelProvider("DeviceInfo-")` with `parseKey`/`formatKey`, so keys may contain `-`. |
| The shell id is a path segment (`/{aasId}/submodels/…`) outside the specification. | Specification paths: `/shells/{aasId}/submodels/{smId}` (superpath) or `/submodels/{smId}`; `/aas/…` for a single-shell AAS Service. |
| Every operation not overridden throws `MethodNotImplementedException`. | Read operations come from `getSubmodel`/`getShell`; writes, operations, attachments are opt-in interfaces; the rest is 501 automatically. |
| Paging, ValueOnly, `$metadata`, `level`, idShort paths implemented per service (BaSyx). | Derived by the SDK from the AAS4J model. |
| Errors through `@ResponseStatus` exceptions and `SubmodelRepositoryRestControllerExceptionHandler`. | `Optional.empty()` is 404, `AasServerException` subclasses for other statuses; the body is the specification's `Result`. |
| `AasHttpConfiguration` configured the global Jackson builder. | The SDK uses its own AAS4J mapper; the application's `ObjectMapper` is untouched. |
| URLs found by reflection (`PathInspector.getRequestPathForMethod`). | `AasEndpoint.shellUrl`, `submodelUrl`, `superpathSubmodelUrl`, `aasServiceUrl`, … |

## 2. Build files

1. Remove `org.eclipse.slm:aas.repositories`. It no longer exists in 1.1.0; an old snapshot may still resolve, so
   make sure `mvn dependency:tree -Dincludes=org.eclipse.slm:aas.repositories` prints nothing.
2. Import `org.eclipse.slm:aas.bom` (see the [clients migration](../clients/MIGRATION.md)) and add
   `org.eclipse.slm:aas.server.spring`, plus `aas.server.remote` if you serve remote submodels or register
   descriptors.
3. `aas.repositories` brought BaSyx (`basyx.submodelrepository-core` and `-http`, with `basyx.core`, `basyx.http`
   and `basyx.submodelservice-core`), `swagger-annotations`, `jakarta.validation-api` and `spring-boot-starter-web`.
   If code outside the migrated classes still uses them, declare them; usually they can go.
4. `aas.model` no longer depends on `spring-context`, `jakarta.validation-api` and `swagger-annotations` (see §7).

## 3. Type mapping

| `aas.repositories` | New |
|---|---|
| `submodels.SubmodelServiceFactory` + `AbstractSubmodelService` (one submodel per shell) | `TypedSubmodelProvider<K>` (`generate(key, ctx)`) or `SubmodelProvider` (`handles`, `getSubmodel`); `submodelIdsOf(shellId, ctx)` adds the submodel to its shell |
| `AbstractSubmodelService.getSubmodel()` | `getSubmodel(submodelId, ctx)` / `generate(key, ctx)` |
| `AbstractSubmodelService.getSubmodelElement(s)`, `getSubmodelElementValue` | derived by the SDK; override `SubmodelProvider.getSubmodelElement` only to optimize |
| `setSubmodelElementValue`, `createSubmodelElement`, `updateSubmodelElement`, `deleteSubmodelElement`, `patchSubmodelElements` | `WritableSubmodelProvider` (`putSubmodel`, `deleteSubmodel`, element defaults that can be overridden) |
| `invokeOperation(idShortPath, OperationVariable[])` | `OperationProvider.invokeOperation(submodelId, path, operation, request, ctx)`; async is provided by the SDK |
| `setFileValue`, `getFileByPath`, `deleteFileValue` | `AttachmentProvider` |
| `submodels.SubmodelRepositoryFactory` + `AbstractSubmodelRepository` / `SubmodelRepository` | `AasEndpoint.builder(basePath).submodels(provider1, provider2, …)` |
| `AbstractSubmodelRepository.getAllSubmodels` | `SubmodelProvider.listSubmodels(filter, page, ctx)` of every provider, merged by the SDK |
| merging remote submodels by hand (registry lookup, `FromSubmodelDescriptor`) | `RemoteSubmodelProvider` (`aas.server.remote`), registered after the local providers |
| `shells.AasFactory` + `AbstractAasService` | `ShellProvider` (or `TypedShellProvider<K>`) + `AasEndpoint.Builder.aasService(String | Function<RequestContext, String>)`, usually with `shellRepository(false)` |
| `shells.AasRepository`, `AbstractAasRepository` | `ShellProvider` (`getShell`, `listShells`) + `WritableShellProvider`, `ThumbnailProvider` |
| `api.shells.AasRepositoryHTTPApi(Controller)`, `AasServiceHTTPApi(Controller)` | removed; the endpoint serves `/shells` and `/aas` |
| `api.submodels.MultiSubmodelRepositoryHTTPApi(Controller)`, `MultiSubmodelServiceHTTPApi(Controller)` | removed; the endpoint serves `/submodels` and the superpaths |
| `api.submodels.SubmodelRegistryHTTPApi`, `SubmodelRepositoryQueryApi` | removed; `RegistrySynchronizer` registers descriptors in a real registry; `/query` is 501 |
| `api.submodels.SubmodelValueOnly`, `GetSubmodelsValueOnlyResult` | removed; `GET /submodels/$value` returns the specification's ValueOnly page (`aas.core` `ValueOnly` on the client side) |
| `api.shells.GetAssetAdministrationShellsResult`, `GetReferencesResult` | removed; the SDK writes the paging envelope |
| `exceptions.AasNotFoundException`, `SubmodelNotFoundException` | `Optional.empty()` (404) or `NotFoundException` |
| `exceptions.AasRepositoryNotFoundException` | `Optional.empty()`/`NotFoundException`; no provider for an id is 404 |
| `exceptions.MethodNotImplementedException` | not needed (501 when a capability is missing); `NotImplementedException` for a provider that cannot serve one resource |
| `PathInspector.getRequestPathForMethod` | `AasEndpoint.shellUrl(...)`, `submodelUrl(...)`, `aasServiceUrl(...)`, `aasServiceSubmodelUrl(...)`, `superpathSubmodelUrl(...)` |
| `api.AasHttpConfiguration` | removed; configure your own Jackson if you relied on its global settings |
| `api.String2Base64UrlEncodedIdentifier` | removed; the SDK decodes ids (`IdEncoder` in `aas.core` if you need it) |
| `submodels.SubmodelRepositoryRestControllerExceptionHandler` | removed; errors are mapped by the SDK |
| `submodels.SubmodelUtils` | `org.eclipse.slm.aas.model.SubmodelUtils` (module `aas.model`, same members) |

## 4. Example: Eclipse SLM resources

### Before

```java
@Component
public class DeviceInfoSubmodelServiceFactory implements SubmodelServiceFactory {
    public SubmodelService getSubmodelService(String aasId) {
        return new DeviceInfoSubmodelService(aasId, resourcesManager, keycloakServiceClient);
    }
}

public class ResourcesSubmodelRepository extends AbstractSubmodelRepository {
    public ResourcesSubmodelRepository(String aasId, …, DeviceInfoSubmodelServiceFactory deviceInfo) {
        super(aasId);
        addSubmodelServiceFactory("DeviceInfo", deviceInfo);
    }

    @Override
    public CursorResult<List<Submodel>> getAllSubmodels(PaginationInfo pInfo) {
        // local submodels + submodels of the shell's references, fetched through the Submodel Registry
    }
}

@RestController
@RequestMapping("/resources/{aasId}/aas")
public class ResourcesSubmodelRepositoryHTTPApiController extends MultiSubmodelRepositoryHTTPApiController { … }
```

### After

```java
@Component
class DeviceInfoProvider extends TypedSubmodelProvider<UUID> {

    DeviceInfoProvider(ResourcesManager resources, KeycloakServiceClient keycloak) {
        super("DeviceInfo-");
        …
    }

    @Override
    protected Optional<UUID> parseKey(String rest) { … }                    // invalid: not this provider's id

    @Override
    protected String formatKey(UUID resourceId) { return resourceId.toString(); }

    @Override
    protected Optional<Submodel> generate(UUID resourceId, RequestContext ctx) {
        return resources.find(resourceId, ctx.bearerToken()).map(DeviceInfoSubmodel::of);
    }

    @Override
    public List<String> submodelIdsOf(String shellId, RequestContext ctx) {
        return ResourceAas.resourceId(shellId).map(id -> List.of(submodelId(id))).orElse(List.of());
    }
}

@Configuration
class ResourcesAasConfiguration {

    @Bean
    AasEndpoint resourcesEndpoint(ResourceShellProvider shells, DeviceInfoProvider deviceInfo,
                                  RemoteSubmodelProvider remote) {
        return AasEndpoint.builder("/resources")
                .apiVersion(ApiVersion.V3_0)          // what the old controllers spoke
                .shells(shells)
                .submodels(deviceInfo, remote)
                .listErrors(ListErrorPolicy.SKIP_AND_LOG)
                .build();
    }

    @Bean
    AasEndpoint resourceTypesEndpoint(ResourceTypesShellProvider shells, ResourceTypeSubmodelProvider submodels) {
        return AasEndpoint.builder("/resources/types")
                .apiVersion(ApiVersion.V3_0)
                .shells(shells)
                .shellRepository(false)
                .aasService(ResourceTypesAas.RESOURCE_TYPE_AAS_ID)
                .submodels(submodels)
                .build();
    }

    @Bean
    RemoteSubmodelProvider remoteSubmodels(AasRegistryClientFactory aasRegistry,
                                           SubmodelRegistryClientFactory submodelRegistry) {
        return RemoteSubmodelProvider.builder()
                .aasRegistry(aasRegistry.getClient())
                .submodelRegistry(submodelRegistry.getClient())
                .trustedHosts("*.slm.example.com")
                .build();
    }
}
```

The two endpoints coexist: `/resources/types` continues with a literal (`aas`, `submodels`) the `/resources`
endpoint reads as an API root only after `/resources/`, and `/resources` has no variable. Endpoints with a variable
right after a shared prefix (`/resources/{resourceId}` next to `/resources/types`) are refused at startup.

`ResourcesSubmodelRepository.getAllSubmodels` and its remote merging disappear: `RemoteSubmodelProvider` adds the
remote submodels to the shell's references and serves them on access. `GET /resources/submodels` lists only the local
submodels (remote ones belong to their own repository).

The `ResourceTypesAasRegistrar` that used `PathInspector` either builds the URLs with
`endpoint.aasServiceUrl(baseUrl, Map.of())` and `endpoint.aasServiceSubmodelUrl(baseUrl, Map.of(), submodelId)`, or is
replaced by a `RegistrySynchronizer` bean for the endpoint (it registers the `/aas` descriptor of the AAS Service
shell and its submodels).

An application controller at `/resources/{resourceId}/submodels` (SLM's `SubmodelsRestController`) is not affected by
the `/resources` endpoint: it claims `/resources/submodels/…` and `/resources/shells/…`, not
`/resources/{id}/submodels`. An endpoint at `/resources/{resourceId}` would claim that path and shadow the controller,
because router functions take precedence over controllers.

## 5. URL changes

The old controllers put the shell id into the path in front of the API. The new endpoints use the paths of the
specification:

| Old | New |
|---|---|
| `/resources/{aasId}/aas/submodels` | `/resources/shells/{aasId}/submodel-refs` (references), or `/resources/submodels` (all local submodels) |
| `/resources/{aasId}/aas/submodels/{smId}[/…]` | `/resources/shells/{aasId}/submodels/{smId}[/…]` (superpath), or `/resources/submodels/{smId}[/…]` |
| `/resources/{aasId}/aas/submodels/$value` | removed (no collective ValueOnly endpoint in the specification); `GET /resources/submodels/$value` pages the ValueOnly of all local submodels |
| `/resources/types/aas` | `/resources/types/aas` (unchanged, AAS Service form) |
| `/resources/types/submodels/aas/{smId}` | `/resources/types/aas/submodels/{smId}` |
| `/services/offerings/{serviceOfferingId}/versions/{aasId}/aas/submodels/{smId}` | `/services/offerings/{serviceOfferingId}/versions/shells/{aasId}/submodels/{smId}`, or `…/versions/submodels/{smId}` (endpoint `/services/offerings/{serviceOfferingId}/versions`) |

All ids in paths are Base64URL-encoded (UTF-8), as before.
Descriptors in the registries carry the old URLs until they are written again: the `RegistrySynchronizer` re-registers
them at startup and replaces endpoints in its own URL forms. Descriptors written by the old code with the old URL form
are not recognized as its own; remove them once (or set `removeStaleDescriptors(true)` for one run on base paths
without variables).
Clients that built the old URLs (the SLM UI, other services) must use the new ones; clients that follow descriptors do
so automatically.

## 6. Behaviour changes

- **API version.** The old controllers followed BaSyx milestone-15 (V3.0). A new endpoint speaks V3.2 by default; set
  `apiVersion(ApiVersion.V3_0)` to keep V3.0 paths and status codes (e.g. `PUT` 204 only), or move clients to V3.2.
- **Status codes and errors** follow the specification: an unknown id is 404 with a `Result` body, unsupported
  methods 501 (defined) or 405 (not defined), invalid ids, modifiers or idShort paths 400. The old controllers
  answered some of these with 500 or an empty 200.
- **Paging.** Cursors are opaque and only valid for the list that issued them; without `limit` the whole list is
  returned. The old double paging (a page of a page) is gone.
- **`level`, `extent`, `$metadata`, `$path`, `$reference`** are supported on every submodel and element.
- **Lists of failing providers.** `ListErrorPolicy.SKIP_AND_LOG` keeps what the old code did when a factory returned
  `null`; the default `FAIL` fails the list.
- **Submodel references** of a shell are its own references plus every provider's `submodelIdsOf`; a superpath to a
  submodel the shell does not reference is 404.
- **JSON** is written by AAS4J with the SDK's own mapper; settings of the application's `ObjectMapper` (e.g.
  `NON_NULL`) no longer change AAS responses.
- **Security.** Nothing is secured by the SDK; the paths are protected by the application's security configuration
  like any other path. The provider gets the caller through `RequestContext.principal()` and `bearerToken()`.

## 7. `aas.model`

- `SubmodelUtils` moved from `org.eclipse.slm.aas.repositories.submodels` to `org.eclipse.slm.aas.model`; replace the
  import.
- Deleted, because only `aas.repositories` used them: `shared.GenericPagedResult`, `shared.PagedResult`,
  `shared.PagedResultPagingMetadata`, `submodelregistry.respones.GetSubmodelDescriptorsResult`,
  `submodelrepository.exceptions.SubmodelNotFoundException`, `submodelrepository.responses.SubmodelQueryResult`.
  Paging is `Page`/`PageRequest` from `aas.core`; not-found is `Optional.empty()` or `NotFoundException`.
- Kept: `IDTASubmodelTemplates`, `SubmodelUtils`, `shellrepository.exceptions.ShellNotFoundException`,
  `submodelregistry.exceptions.SubmodelDescriptorNotFoundException`.
- Dependencies: `aas.model` now depends on AAS4J (`aas4j-dataformat-aasx`) and `spring-web` only.
````

- [ ] **Step 2: Commit**

````bash
git add docs/server/MIGRATION.md
git commit -m "docs(server): Add the migration guide from aas.repositories"
````


### Task 8: Agent instructions and the client migration docs

**Files:**
- Create: `docs/server/MIGRATION-AGENT.md`
- Modify: `docs/clients/MIGRATION.md`
- Modify: `docs/clients/MIGRATION-AGENT.md`

`docs/server/MIGRATION-AGENT.md` is the work procedure for a coding agent migrating an application such as Eclipse SLM (inventory greps, build files, providers, endpoints, URLs, verification, when to ask), in the style of `docs/clients/MIGRATION-AGENT.md`. The client migration docs still told readers to declare `aas.repositories` and listed `aas.model` types that Task 2 deleted; they now point to the server migration.

- [ ] **Step 1: Write `docs/server/MIGRATION-AGENT.md`**

Create `docs/server/MIGRATION-AGENT.md`:

````markdown
# Agent instructions: migrate a project from `aas.repositories` to the `aas.server.*` 1.1.0 modules

Hand this file to a coding agent (for example a Claude Code session) working in a project that serves AAS APIs with
`org.eclipse.slm:aas.repositories`, such as Eclipse SLM.
It is the work procedure.
The facts are in [MIGRATION.md](MIGRATION.md) (mapping, URL and behaviour changes) and [README.md](README.md) (API of
the server modules).
Read both completely before you change code; this file refers to MIGRATION.md's sections as "MIGRATION §n".

Sources, if the files are not in your working tree:

- `https://github.com/eclipse-slm/aas-sdk/blob/main/docs/server/MIGRATION.md`
- `https://github.com/eclipse-slm/aas-sdk/blob/main/docs/server/README.md`
- The server source code: `https://github.com/eclipse-slm/aas-sdk/tree/main/aas.server`. When a mapping is unclear,
  read the provider interfaces (`aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/provider`) and
  `AasEndpoint` instead of guessing a method name.

## Ground rules

- **Migrate the clients first.** If the project still uses the old `aas.clients` module, follow
  [the client agent instructions](../clients/MIGRATION-AGENT.md) first and finish that migration. This procedure
  assumes `aas.bom` is imported.
- **Migrate one service (Maven module with AAS controllers) at a time**, but each service completely: old controllers
  and new endpoints serving the same paths at once conflict (router functions win over controllers).
- **Do not add shims** that bring back the old controllers, factories, `PathInspector` or URL forms, unless the user
  asks. Callers adapt to the specification's URLs (MIGRATION §5).
- **One provider per kind of submodel or shell**, not per shell: the old per-`aasId` factories become singleton
  providers that read the id they are asked for.
- **Keep behaviour where callers depend on it, and make it explicit**: list errors (`ListErrorPolicy`), the API version
  (`apiVersion(ApiVersion.V3_0)` keeps what the old controllers spoke), which submodels a shell references.
- **Do not change unrelated code**, versions or formatting.
- Work on a branch, commit in logical steps (see Procedure), and follow the project's commit conventions.

## Prerequisite: the SDK artifacts

As for the clients: the modules are `1.1.0-SNAPSHOT` in the Maven Central snapshot repository
(`https://central.sonatype.com/repository/maven-snapshots/`), see the client instructions, "Prerequisite".
Check that `mvn -U dependency:get -Dartifact=org.eclipse.slm:aas.server.spring:1.1.0-SNAPSHOT` succeeds.

**Stale old module.** `org.eclipse.slm:aas.repositories:1.1.0-SNAPSHOT` may still exist in the snapshot repository
as an old build. Never depend on it in any version; the checks of steps 2 and 6 must show that it is gone.

## Procedure

### 1. Inventory (no changes yet)

Run these in the project root and keep the results; they are your work list.

```bash
# modules that depend on aas.repositories, directly or transitively
mvn -q dependency:tree -Dincludes=org.eclipse.slm:aas.repositories
grep -rln --include=pom.xml '<artifactId>aas.repositories</artifactId>' .

# everything that uses aas.repositories
grep -rn --include=*.java 'org\.eclipse\.slm\.aas\.repositories\.' .

# the parts of the old API, by role
grep -rln --include=*.java -E '\b(SubmodelServiceFactory|AbstractSubmodelService)\b' .           # -> submodel providers
grep -rln --include=*.java -E '\b(SubmodelRepositoryFactory|AbstractSubmodelRepository|addSubmodelServiceFactory)\b' .   # -> endpoint composition
grep -rln --include=*.java -E '\b(AasFactory|AbstractAasService|AasRepository|AbstractAasRepository)\b' .   # -> shell providers, aasService
grep -rn  --include=*.java -E '\b\w+HTTPApiController\b|@RequestMapping\(.*(/aas|\{aasId\})' .  # -> controllers to delete, base paths
grep -rn  --include=*.java -E '\bPathInspector\b' .                                              # -> AasEndpoint URL builders
grep -rn  --include=*.java -E '\b(SubmodelValueOnly|GetSubmodelsValueOnlyResult|MethodNotImplementedException|AasNotFoundException|AasRepositoryNotFoundException)\b' .

# aas.model types that are deleted or moved (MIGRATION §7)
grep -rn --include=*.java -E 'org\.eclipse\.slm\.aas\.model\.(shared\.|submodelrepository\.|submodelregistry\.respones\.)|SubmodelUtils' .

# BaSyx types the old API used
grep -rn --include=*.java -E 'org\.eclipse\.digitaltwin\.basyx\.' .

# the old URL forms in code, configuration, UI and tests
grep -rn -E '/\{?aasId\}?/aas/submodels|/types/submodels/aas|/aas/submodels' --include=*.java --include=*.ts --include=*.js --include=*.vue --include=*.yml --include=*.yaml --include=*.properties .
```

For each service (Maven module with AAS controllers), write down:

- every controller subclass, its `@RequestMapping` base path and the old URL form (MIGRATION §5);
- every submodel kind: its factory, its `AbstractSubmodelService`, its id prefix (from `addSubmodelServiceFactory`) and
  how the entity key is read from the id;
- the shells: who creates them (`AasFactory`, repository) and their ids;
- what the repository does beyond delegating (e.g. merging remote submodels through the registry, filtering `null`);
- which operations are overridden beyond `getSubmodel()` (writes, operations, files);
- who builds URLs to these resources (`PathInspector`, registrars, UI, other services, tests).

Then decide the new base paths with MIGRATION §4 and §5 and the overlap rules of README "Endpoints". Show the user the
plan (base paths, URL changes, API version) before you start; URL changes reach other services and the UI.

### 2. Build files

For every service from step 1:

1. Remove `aas.repositories`. `mvn dependency:tree -Dincludes=org.eclipse.slm:aas.repositories` must print nothing at
   the end.
2. Add `org.eclipse.slm:aas.server.spring` (no version; `aas.bom` manages it), and `aas.server.remote` if the service
   merged remote submodels or registers descriptors.
3. Declare what the code still uses directly and came through `aas.repositories` (MIGRATION §2): BaSyx,
   `spring-boot-starter-web`, `swagger-annotations`, `jakarta.validation-api`, `spring-context`. Usually only
   `spring-boot-starter-web` (or `-webmvc`) remains.
4. If the service uses springdoc, it must be 3.x for Spring Boot 4; the AAS groups appear automatically
   (README "OpenAPI").

Compilation fails at this point; that is expected.

### 3. Providers

Work through the submodel kinds, then the shells:

1. **Submodel kind** (`XxxSubmodelServiceFactory` + `XxxSubmodelService`) → one `@Component` extending
   `TypedSubmodelProvider<K>` with the old prefix including its separator (`super("DeviceInfo-")`):
   - `parseKey(rest)`: read the entity key; an invalid key is `Optional.empty()` (not this provider's id), not an
     exception;
   - `generate(key, ctx)`: the body of the old `getSubmodel()`, with the entity found by key; return
     `Optional.empty()` where the old code threw a not-found exception or returned `null`;
   - `submodelIdsOf(shellId, ctx)`: the submodel ids of a shell (the old repository's per-`aasId` composition). Without
     it, the submodel is reachable at `/submodels/{id}` but not through its shell;
   - `listSubmodels(...)` only if the submodels should appear in `GET /submodels` (the old `getAllSubmodels`);
     return `Page.last(all)` unless the store pages natively;
   - writes, operations, files only if the old service overrode them (MIGRATION §3): implement
     `WritableSubmodelProvider`, `OperationProvider`, `AttachmentProvider`.
   - Use `RequestContext` for the caller (`principal()`, `bearerToken()`) where the old code read the
     `SecurityContextHolder` or a JWT; in `invoke-async` calls only the context is available.
2. **Shells** (`AasFactory`, `AasRepository`) → `TypedShellProvider<K>` or `ShellProvider`, with `listShells` if the
   shells were listed; `WritableShellProvider` only if the old repository wrote them.
3. **Exceptions**: `MethodNotImplementedException` disappears (missing capability is 501 by itself); not-found
   exceptions become `Optional.empty()` or `NotFoundException`; other domain errors the `AasServerException`
   subclasses (README "Errors").
4. **Remote submodels** merged by hand through the registry (`FromSubmodelDescriptor`, `SubmodelEndpoints`) →
   a `RemoteSubmodelProvider` bean (README "Remote submodels"). Ask the user for the trusted hosts; never use
   `allowAnyHost()` with forwarded credentials on your own.

Compile per provider: `mvn -q -pl <module> -am compile` fails only on the controllers now.

### 4. Endpoints and controllers

1. Delete the controller subclasses (`…HTTPApiController`), their `…Config.BASE_PATH` constants if only they used
   them, and the repository/service factories and abstract-class subclasses that are now unused.
2. Add one `AasEndpoint` bean per base path (MIGRATION §4):
   - `shells(...)`, `submodels(...)` in the order of the old prefix routing; a `RemoteSubmodelProvider` last;
   - `aasService(id)` and `shellRepository(false)` for the old `AbstractAasService` controllers (single-shell form);
   - `apiVersion(ApiVersion.V3_0)` unless the user decided to move to V3.2;
   - `listErrors(ListErrorPolicy.SKIP_AND_LOG)` where the old code dropped failing factories (`null`) from lists.
3. Replace `PathInspector` and hand-built URLs with `endpoint.submodelUrl(...)`, `shellUrl(...)`,
   `aasServiceUrl(...)`, `aasServiceSubmodelUrl(...)`, `superpathSubmodelUrl(...)`.
4. Code that registered descriptors by hand (registrars) → a `RegistrySynchronizer` bean per endpoint, plus
   `register(shellId)`/`unregister(shellId)` where the application changes entities outside the endpoint (README
   "Registry synchronization"). Keep the hand-written registrar only if the user wants to.
5. Remove a `@ComponentScan` of `org.eclipse.slm.aas.repositories` and any import of `AasHttpConfiguration`. If the
   application relied on its global Jackson settings elsewhere, tell the user.
6. Start the application (or a `@SpringBootTest`): overlapping endpoints fail at startup with both base paths named.

Commit, for example `refactor(<module>): Serve the AAS API with aas.server instead of aas.repositories`.

### 5. URLs, callers and descriptors

1. Rewrite every old URL form found in step 1 (UI, other services, tests, documentation) to the new one (MIGRATION
   §5). Prefer following registry descriptors or the endpoint's URL builders over string concatenation.
2. Registry descriptors written by the old code carry the old URLs. Tell the user; they are replaced when the
   `RegistrySynchronizer` registers the shells again, and old-form descriptors may need a one-time cleanup.
3. Security configuration: matchers for the old paths (`/resources/*/aas/**`) must cover the new ones
   (`/resources/shells/**`, `/resources/submodels/**`, `/resources/aas/**`, `/resources/description`, …).

### 6. Tests and verification

1. `mvn -q dependency:tree -Dincludes=org.eclipse.slm:aas.repositories` prints nothing, and
   `grep -rn 'org\.eclipse\.slm\.aas\.repositories\.' .` finds nothing.
2. Tests of the old services: test the providers directly (call `generate`/`getSubmodel` with a
   `RequestContext.builder()...build()`), and the HTTP side with `@SpringBootTest` against the new URLs. Do not keep
   tests of deleted controllers.
3. Check `GET <base>/description`, a shell, a superpath submodel, `$value` and a list with the new clients (V3.0 or
   the chosen version).
4. Run the full build, `mvn verify`, and the integration tests. Report failures with output; do not disable tests to
   get green.
5. Write a summary for the user:
   - the endpoints (base path, version, providers) per service;
   - the URL changes and every caller you changed;
   - the API version decision;
   - where list errors, not-found or write behaviour changed;
   - the trusted hosts and credentials of remote submodels;
   - registry descriptors that need attention;
   - anything you could not migrate.

## Mapping cheat sheet

| Old | New |
|---|---|
| `implements SubmodelServiceFactory` + `extends AbstractSubmodelService` | `extends TypedSubmodelProvider<K>` (`parseKey`, `formatKey`, `generate`, `submodelIdsOf`) |
| `getSubmodel()` | `generate(key, ctx)` / `getSubmodel(id, ctx)` returning `Optional` |
| `implements SubmodelRepositoryFactory` + `extends AbstractSubmodelRepository` + `addSubmodelServiceFactory(prefix, f)` | `AasEndpoint.builder(base).submodels(p1, p2, …)` |
| overridden `getAllSubmodels` merging registry submodels | `RemoteSubmodelProvider` |
| `implements AasFactory` + `extends AbstractAasService` | `ShellProvider`/`TypedShellProvider` + `aasService(id)` + `shellRepository(false)` |
| `AasRepository` | `ShellProvider` (+ `WritableShellProvider`, `ThumbnailProvider`) |
| `extends …HTTPApiController` with `@RequestMapping` | delete; `AasEndpoint` bean |
| `PathInspector.getRequestPathForMethod(...)` | `AasEndpoint` URL builders |
| `MethodNotImplementedException` | delete (501 automatic) |
| `AasNotFoundException`, `SubmodelNotFoundException` (`aas.repositories` or `aas.model`) | `Optional.empty()` / `NotFoundException` |
| `SubmodelValueOnly`, `GetSubmodelsValueOnlyResult` | delete; `$value` is served by the SDK |
| `org.eclipse.slm.aas.repositories.submodels.SubmodelUtils` | `org.eclipse.slm.aas.model.SubmodelUtils` |
| `org.eclipse.slm.aas.model.shared.*` paging results | `Page`/`PageRequest` (`aas.core`) |

## When to stop and ask the user

- The new base paths would change URLs used outside the repository (UI deployments, other services, external
  consumers), or two old controllers map to endpoints that overlap.
- The API version (V3.0 or V3.2) is not decided.
- Trusted hosts or credentials for remote submodels are unknown.
- An old service overrides write, operation or file methods with behaviour that MIGRATION §3 does not map.
- Code relies on the old error behaviour (e.g. a 500 or an empty 200 where the new endpoint answers 404).
- Registry descriptors in a shared registry would have to be deleted.
- `aas.server.spring:1.1.0-SNAPSHOT` cannot be resolved even with the snapshot repository declared.
````

- [ ] **Step 2: Update `docs/clients/MIGRATION.md`, `docs/clients/MIGRATION-AGENT.md`**

Apply this patch to `docs/clients/MIGRATION.md`, `docs/clients/MIGRATION-AGENT.md` (`git apply`):

````diff
diff --git a/docs/clients/MIGRATION-AGENT.md b/docs/clients/MIGRATION-AGENT.md
index 0793c55f387824a2d6aa53cce647b6e96f430763..7265f703df004e88fdb67173ce23d1b96a382cd3 100644
--- a/docs/clients/MIGRATION-AGENT.md
+++ b/docs/clients/MIGRATION-AGENT.md
@@ -109,7 +109,7 @@ For every module from step 1:
 2. Import `org.eclipse.slm:aas.bom:1.1.0-SNAPSHOT` (type `pom`, scope `import`) in `<dependencyManagement>`, **before** `spring-cloud-dependencies`. Otherwise Feign 13.17 from Spring Cloud wins over 13.19. Replace an existing import of `aas.clients.bom` by it.
 3. Add the needed `aas.clients.*` modules without versions.
 4. Declare the dependencies that used to come transitively and are used directly (MIGRATION §2). Typical ones:
-   - `aas.repositories`;
+   - `aas.repositories`: removed in 1.1.0; migrate its users with [the server agent instructions](../server/MIGRATION-AGENT.md), in a separate step after the clients;
    - `aas.model`;
    - `spring-cloud-starter-openfeign`, for your own `@FeignClient`s;
    - `spring-webflux`;
@@ -149,7 +149,7 @@ Use MIGRATION §3–§5 as the lookup tables.
       s/\borg\.eclipse\.slm\.aas\.clients\.core\.(error\.(?:Result|Message)|async\.(?:ExecutionState|BaseOperationResult)|description\.ServiceDescription|serialization\.SerializationFormat|profile\.(?:ServiceProfile|ServiceOperation|ProfileUri))\b/org.eclipse.slm.aas.core.$1/g;
       s/\borg\.eclipse\.slm\.aas\.clients\.(?:submodelservice|shellservice|submodelrepository|shellrepository|submodelregistry|shellregistry|discovery|aasxfile|conceptdescriptionrepository)\.((?:Aas|Submodel|ConceptDescription)\w*(?:Profile|Operation))\b/org.eclipse.slm.aas.core.profile.$1/g'
     ```
-- **Same simple names, different packages:** `SubmodelNotFoundException`, `ShellNotFoundException` and `SubmodelDescriptorNotFoundException` exist server side (`aas.model`, `aas.repositories`) and in the client modules. Around client calls, import the client's class. Check every existing `catch` of these names.
+- **Same simple names, different packages:** `ShellNotFoundException` and `SubmodelDescriptorNotFoundException` exist server side (`aas.model`) and in the client modules; `SubmodelNotFoundException` existed in the removed `aas.repositories` too. Around client calls, import the client's class. Check every existing `catch` of these names.
 - **Construction:** replace constructors by `XxxClient.builder(url)...build()` or the Spring factory's `getClient(...)` (MIGRATION §4).
 - **API version:** the old clients spoke API V3.0; the new default is V3.2. If the target servers are V3.0 (BaSyx milestone-15 and older Eclipse SLM deployments), add `.apiVersion(ApiVersion.V3_0)` or `.detectProfile()` everywhere a client is built, or configure it centrally. Ask the user if the server version is unknown.
 - **Descriptor-based access:**
@@ -164,7 +164,7 @@ Use MIGRATION §3–§5 as the lookup tables.
   - Replace `catch (FeignResponseException e)` and status-code checks by `NotFoundException`, `ConflictException`, `BadRequestException` and the other subclasses of `AasClientException`.
   - Use `getStatus()` and `getResponseBody()`.
   - Transport errors (connection refused, timeouts) are `feign.RetryableException`, not `AasClientException`; catch them where the old code expected "server unreachable" to be harmless.
-- **Removed helpers** (`ShellUtils`, `SubmodelUtils`, `SubmodelSanitizer`): copy the replacement code from MIGRATION §7 into the project (for example a `util` class in the module that used it). Do not re-add a sanitizer silently. If the old code relied on `createOrUpdateSubmodel` fixing idShorts, tell the user.
+- **Removed helpers** (`ShellUtils`, `SubmodelUtils` of the old clients, `SubmodelSanitizer`; not `org.eclipse.slm.aas.model.SubmodelUtils`, which stays): copy the replacement code from MIGRATION §7 into the project (for example a `util` class in the module that used it). Do not re-add a sanitizer silently. If the old code relied on `createOrUpdateSubmodel` fixing idShorts, tell the user.
 - **Duplicates on purpose:** `addSubmodelReferenceToAas` ignored duplicates, but `postSubmodelReference` throws `ConflictException`. Catch it where duplicates are expected (MIGRATION §5, AAS repository).
 
 After each client compiles, run `mvn -q -pl <module> -am compile` and commit, for example `refactor(<module>): Migrate <Client> to aas.clients.<module>`.
diff --git a/docs/clients/MIGRATION.md b/docs/clients/MIGRATION.md
index 8699406eec9f5928395072983fbc0bab5a520fb2..fe18fdd03fb6711160da3b5b5f9d2d8fbccadddc 100644
--- a/docs/clients/MIGRATION.md
+++ b/docs/clients/MIGRATION.md
@@ -83,18 +83,17 @@ Declare what your code uses directly:
 
 | Was transitive through `aas.clients` | Typical use | Now |
 |---|---|---|
-| `org.eclipse.slm:aas.repositories` | server-side controllers, `org.eclipse.slm.aas.repositories.*` | declare it |
+| `org.eclipse.slm:aas.repositories` | server-side controllers, `org.eclipse.slm.aas.repositories.*` | removed in 1.1.0; migrate to `aas.server.*` ([server migration](../server/MIGRATION.md)) |
 | `org.eclipse.slm:aas.model` | `aas.model` exceptions and results, `IDTASubmodelTemplates` | declare it |
-| BaSyx `basyx.core`, `basyx.http`, `basyx.submodelservice-core` | `Base64UrlEncodedIdentifier`, `ElementDoesNotExistException`, pagination | through `aas.repositories`, or declare them |
+| BaSyx `basyx.core`, `basyx.http`, `basyx.submodelservice-core` | `Base64UrlEncodedIdentifier`, `ElementDoesNotExistException`, pagination | declare them if still needed; the server modules do not use BaSyx |
 | BaSyx client libraries (`basyx.*-client*`) | `ConnectedSubmodelRepository`, `SubmodelValueOnly`, ... | gone; use the new clients |
 | `spring-cloud-starter-openfeign` | your own `@FeignClient`s | declare it |
 | `spring-webflux` | `WebClient` | declare it |
 | `aas4j-dataformat-aasx` | AASX (de)serialization | declare it |
 | `spring-security-oauth2-resource-server`, `-jose` | `JwtAuthenticationToken` | declare them (optional dependencies of core) |
 
-`aas.repositories` 1.1.0 itself no longer depends on `basyx.submodelrepository-client`.
-That removes, among others, Spring Security, the OAuth2 resource server starter, Spring Boot Actuator, `spring-boot-starter-validation`, `jackson-datatype-jsr310` and Apache HttpClient 4 from its transitive dependencies.
-Declare them if your application relied on getting them through `aas.repositories`.
+`aas.repositories` is removed in 1.1.0 (see the [server migration](../server/MIGRATION.md)).
+It brought BaSyx, `spring-boot-starter-web`, `swagger-annotations` and `jakarta.validation-api`; declare them if your application relied on getting them through `aas.repositories`.
 
 ## 3. Renamed and moved types
 
@@ -115,10 +114,10 @@ Declare them if your application relied on getting them through `aas.repositorie
 | `org.eclipse.slm.aas.model.discovery.expcetions.DiscoveryClientRuntimeException` | `AasClientException` |
 | `org.eclipse.slm.aas.repositories.exceptions.SubmodelNotFoundException` (thrown by the old `getSubmodelOrThrow`) | `org.eclipse.slm.aas.clients.submodelrepository.SubmodelNotFoundException` |
 
-The `aas.model` types in the rows above are deleted in 1.1.0.
-`aas.model` keeps `shared.*`, `shellrepository.exceptions.ShellNotFoundException`, `submodelregistry.*`, `submodelrepository.*` and `IDTASubmodelTemplates`.
+The `aas.model` types in the rows above are deleted in 1.1.0, and so are those only `aas.repositories` used (`shared.*`, `submodelregistry.respones.GetSubmodelDescriptorsResult`, `submodelrepository.*`; [server migration §7](../server/MIGRATION.md#7-aasmodel)).
+`aas.model` keeps `IDTASubmodelTemplates`, `SubmodelUtils` (moved from `aas.repositories`), `shellrepository.exceptions.ShellNotFoundException` and `submodelregistry.exceptions.SubmodelDescriptorNotFoundException`.
 
-Watch the simple names: `SubmodelNotFoundException`, `ShellNotFoundException` and `SubmodelDescriptorNotFoundException` exist both in `aas.model`/`aas.repositories` (server side) and in the client modules.
+Watch the simple names: `ShellNotFoundException` and `SubmodelDescriptorNotFoundException` exist both in `aas.model` (server side) and in the client modules, and so did `SubmodelNotFoundException` in the removed `aas.repositories`.
 A `catch` around a client call must import the client's class.
 
 `FeignResponseException` getters:
````

- [ ] **Step 3: Check**

````bash
# every relative Markdown link of the changed docs points to an existing file
for f in README.md docs/server/*.md docs/clients/*.md; do
  grep -oE '\]\([^)#]+' "$f" | sed 's/^](//' | grep -v '^http' | while read -r l; do
    test -e "$(dirname "$f")/$l" || echo "$f: broken link $l"; done; done
````

Expected: no output.

- [ ] **Step 4: Commit**

````bash
git add docs/server/MIGRATION-AGENT.md \
    docs/clients/MIGRATION.md \
    docs/clients/MIGRATION-AGENT.md
git commit -m "docs: Add agent instructions for the server migration and update the client migration for the removal of aas.repositories"
````


### Task 9: Root README and spec

**Files:**
- Modify: `README.md`
- Modify: `docs/superpowers/specs/2026-12-04-aas-server-redesign-design.md`

The root README gets the server modules and a short server section with links; the spec records phase 6 as done, the OpenAPI decisions (§3.7), the deleted and kept `aas.model` types (§3.9) and fixes the outdated `aasServiceForm(true)` row.

- [ ] **Step 1: Update `README.md`, `docs/superpowers/specs/2026-12-04-aas-server-redesign-design.md`**

Apply this patch to `README.md`, `docs/superpowers/specs/2026-12-04-aas-server-redesign-design.md` (`git apply`):

````diff
diff --git a/README.md b/README.md
index ca98cc19a25c5ca2a26f1d6305a35c189d106fd4..62fa23c70014f0fcbc4c9f6bb977ae202bd79283 100644
--- a/README.md
+++ b/README.md
@@ -12,6 +12,10 @@ Java SDK for working with Asset Administration Shell (AAS).
   - `aas.clients.submodel-repository`, `aas.clients.shell-repository`;
   - `aas.clients.submodel-registry`, `aas.clients.shell-registry`, `aas.clients.discovery`;
   - `aas.clients.aasx-file`, `aas.clients.concept-description-repository`.
+- `aas.server/` – Server modules that publish an application's data over the AAS HTTP API, with the parent POM `aas.server.parent`:
+  - `aas.server.core` – providers, endpoints and request handling, without a web framework;
+  - `aas.server.spring` – Spring MVC adapter, auto-configuration, OpenAPI groups (springdoc);
+  - `aas.server.remote` – submodels of other servers through the registries, and registry synchronization.
 - `aas.test` – Testcontainers for Eclipse BaSyx, used by the tests.
 - `aas.bom` – BOM for `aas.core`, the clients, the server modules and `aas.model`, and the Feign, HttpClient 5 and AAS4J versions they need.
 
@@ -50,6 +54,30 @@ Submodel submodel = repository.getSubmodel("https://example.com/ids/sm/4711");
 - [Clients guide](docs/clients/README.md): modules, Spring factories and properties, profiles, API versions, ValueOnly, attachments, asynchronous requests, BaSyx notes.
 - [Migration from `aas.clients`](docs/clients/MIGRATION.md): the old `aas.clients` module was removed in 1.1.0.
 
+## Server
+
+Add `aas.server.spring` (with the BOM as above), implement a provider per kind of submodel and define an endpoint bean:
+
+```java
+@Component
+class DeviceInfoProvider extends TypedSubmodelProvider<UUID> {
+    DeviceInfoProvider() { super("DeviceInfo-"); }
+    protected Optional<UUID> parseKey(String rest) { … }
+    protected String formatKey(UUID key) { return key.toString(); }
+    protected Optional<Submodel> generate(UUID resourceId, RequestContext ctx) { … }
+}
+
+@Bean
+AasEndpoint resources(ResourceShellProvider shells, DeviceInfoProvider deviceInfo) {
+    return AasEndpoint.builder("/resources").shells(shells).submodels(deviceInfo).build();
+}
+```
+
+The endpoint serves `/resources/shells`, `/resources/submodels` (elements, `$value`, `$metadata`, `$path`, paging, …), `/resources/description` and `/resources/serialization`.
+
+- [Server guide](docs/server/README.md): providers, endpoints, capabilities, async operations, Spring properties, OpenAPI, remote submodels, registry synchronization, forwarded headers and limits.
+- [Migration from `aas.repositories`](docs/server/MIGRATION.md): the old module was removed in 1.1.0; [agent instructions](docs/server/MIGRATION-AGENT.md) for automated migrations.
+
 ## Build
 
 ```bash
diff --git a/docs/superpowers/specs/2026-12-04-aas-server-redesign-design.md b/docs/superpowers/specs/2026-12-04-aas-server-redesign-design.md
index c426773137206e0bd864f89c005be1d1bc72e5e5..a6cffe2e2d25b73840e9af7ebdd3efa62fb0fdd4 100644
--- a/docs/superpowers/specs/2026-12-04-aas-server-redesign-design.md
+++ b/docs/superpowers/specs/2026-12-04-aas-server-redesign-design.md
@@ -1,7 +1,7 @@
 # AAS Server Redesign — Design
 
 **Date:** 2026-12-04
-**Status:** Approved design; phases 1 – 5 implemented (phase 1: `aas.core`, `aas.bom`, final list in §2.1; phases 2 – 4: `aas.server.core`, `aas.server.spring`, notes in §3.2 – §3.7 and §5; phase 5: `aas.server.remote`, decisions in §3.5 and §3.8)
+**Status:** Approved design; phases 1 – 6 implemented (phase 1: `aas.core`, `aas.bom`, final list in §2.1; phases 2 – 4: `aas.server.core`, `aas.server.spring`, notes in §3.2 – §3.7 and §5; phase 5: `aas.server.remote`, decisions in §3.5 and §3.8; phase 6: OpenAPI groups, removal of `aas.repositories`, decisions in §3.7 and §3.9)
 
 ## 1. Goal
 
@@ -322,6 +322,11 @@ AasEndpoint.builder("/services/offerings/{offeringId}/versions")
 - **OpenAPI.** If springdoc is present, there is one group per endpoint with the paths, parameters and schemas actually served:
   - endpoints of missing capabilities are left out;
   - base-path variables are documented as path parameters.
+  Phase 6 decisions:
+  - **Catalog in the core.** `ServedOperations.of(endpoint)` (public, `org.eclipse.slm.aas.server.core.endpoint`) lists every served operation (`ServedOperation`: method, path template below the base path, API, path and query parameters, request and response payload, response media types, statuses). It enumerates the path templates and asks the router (`RouteParser.of(endpoint)`, the same `Route.disposition` as request handling) which methods it serves, and takes the allowed `level`/`extent` from `ModifierRules.allowed`, so documentation and routing cannot drift apart; a test sends every listed operation through `AasEndpointHandler` and expects neither 405 nor 501. Thumbnail `GET` is listed only with a `ThumbnailProvider`. Statuses: 400, 401, 403, 500 always; 404 for addressed resources, `/aas` and `/serialization`; 409 for creating `POST`s and `DELETE` of a submodel reference; 413 with a body; 503 for `invoke-async`; 201/204 for `PUT` as in §3.3.
+  - **springdoc** 3.2.1 (Spring Boot 4) is an optional dependency of `aas.server.spring` (`springdoc-openapi-starter-common`). `AasOpenApi` maps the catalog onto swagger models: `group(endpoint)` is a `GroupedOpenApi` named `aas` plus the base path segments without braces (`aas-resources-resourceId`), whose customizer replaces springdoc's paths with the endpoint's (a method filter that matches nothing keeps the application's controllers out); `customizer(endpoint)` adds an endpoint to any document. Base-path variables are required string path parameters, ids `format: byte` with a Base64URL description, repeatable query parameters arrays with `explode`. Operation ids are method plus path words (`getResourcesSubmodelsSubmodelIdentifierValue`), tags the API names of the specification.
+  - **Schemas.** The paging envelopes (`GetSubmodelsResult`, …), `Result`, `Message`, `PagingMetadata`, `BaseOperationResult` and `ServiceDescription` are described completely; the metamodel types (`Submodel`, `SubmodelElement`, `SubmodelValue`, …) are named object schemas whose description and `externalDocs` point to the specification, instead of a copy of the IDTA JSON schema (thousands of lines per version, to be kept in sync with AAS4J). Names follow the specification's OpenAPI files, so a later full schema can replace them without changing references.
+  - **Registration.** `AasOpenApiAutoConfiguration` (servlet web application, springdoc's `GroupedOpenApi` on the class path, `aas.server.openapi.enabled`, default `true`; ordered before springdoc's `MultipleOpenApiSupportConfiguration`) registers the groups through an `ImportBeanDefinitionRegistrar` as bean definitions `aasOpenApiGroup.<endpoint bean name>`, with instance suppliers that build the group from the endpoint bean. springdoc decides while reading the configuration whether there are groups (`@ConditionalOnBean(GroupedOpenApi)`), so groups created later (e.g. by a `BeanFactoryPostProcessor` or at runtime) would leave `/v3/api-docs/{group}` unserved when the application defines none. Consequence: endpoint beans must be defined by the application's configuration or an auto-configuration ordered before this one. The default document `/v3/api-docs` and the application's own groups are unchanged; the AAS paths are not added to the default document (springdoc does not see router-function routes without annotations).
 
 ### 3.8 Remote and registry (`aas.server.remote`)
 
@@ -369,7 +374,7 @@ Phase 5 decisions:
 |---|---|
 | `SubmodelServiceFactory` + `AbstractSubmodelService` | `TypedSubmodelProvider` / `SubmodelProvider` |
 | `SubmodelRepositoryFactory` + `AbstractSubmodelRepository` | `AasEndpoint` with several submodel providers |
-| `AasFactory` + `AbstractAasService` | `ShellProvider` + `AasEndpoint.aasServiceForm(true)` |
+| `AasFactory` + `AbstractAasService` | `ShellProvider` + `AasEndpoint.Builder.aasService(String | Function<RequestContext, String>)`, with `shellRepository(false)` for the AAS Service alone (phase 3) |
 | `AasRepository`, `AbstractAasRepository` | `ShellProvider` (+ `WritableShellProvider`) |
 | `*HTTPApi`, `*HTTPApiController` | removed; routes come from the adapter |
 | `PathInspector` | `AasEndpoint.shellUrl/submodelUrl` |
@@ -380,6 +385,8 @@ Phase 5 decisions:
 
 The `aas.model` types that only `aas.repositories` uses are deleted in the last phase.
 
+Phase 6: deleted `aas.repositories` and, of `aas.model`, the types it alone used: `shared.GenericPagedResult`, `shared.PagedResult`, `shared.PagedResultPagingMetadata` (used only by the next three), `submodelregistry.respones.GetSubmodelDescriptorsResult`, `submodelrepository.exceptions.SubmodelNotFoundException` and `submodelrepository.responses.SubmodelQueryResult`. Kept: `IDTASubmodelTemplates`, `SubmodelUtils` (moved, same members, now a final class), `shellrepository.exceptions.ShellNotFoundException` (used by Eclipse SLM) and `submodelregistry.exceptions.SubmodelDescriptorNotFoundException` (used by nobody in the SDK, but not by `aas.repositories` either). `aas.model` no longer depends on `spring-context`, `jakarta.validation-api` and `swagger-annotations`; the root POM drops `basyx.version`, `swagger.version` and the `swagger-annotations` management. The BOM no longer manages `aas.repositories`; its consumer test asserts that. Migration: `docs/server/MIGRATION.md` and `docs/server/MIGRATION-AGENT.md`.
+
 ## 4. Testing
 
 - **Core unit tests** run without Spring. They cover:
@@ -410,7 +417,7 @@ Every phase is planned, implemented with reviews, merged into `main` with `--no-
 | 3 | Shells and concept descriptions, read access: AAS Repository with superpaths, `submodelIdsOf`, `TypedShellProvider`, AAS Service form, Concept Description Repository, `/serialization` with shells and concept descriptions (JSON; XML and AASX moved to phase 4). `RouteParser.isApiRoot` knows `shells`, `aas` and `concept-descriptions`, so that the overlap detection of `AasEndpoint` covers e.g. `/api` vs `/api/shells`. Decisions in §3.3. |
 | 4 | Optional capabilities: writing, operations (sync and SDK-provided async), attachments, thumbnails, `/serialization` as XML and AASX, SSP-001 in `/description`. Decisions in §3.3. |
 | 5 | `aas.server.remote`: `RemoteSubmodelProvider`, `RegistrySynchronizer`, the Spring lifecycle of the synchronizers, registry updates after writes through the endpoints (core SPI `AasChangeListener`); `X-Forwarded-Prefix` verified. Decisions in §3.5 and §3.8. |
-| 6 | OpenAPI groups. Move `SubmodelUtils` to `aas.model`, delete `aas.repositories` and the `aas.model` types only it used. Docs: `docs/server/README.md`, `docs/server/MIGRATION.md` (with the SLM mapping of §3.9 and the URL changes), `docs/server/MIGRATION-AGENT.md`, root README. |
+| 6 | OpenAPI groups. Move `SubmodelUtils` to `aas.model`, delete `aas.repositories` and the `aas.model` types only it used. Docs: `docs/server/README.md`, `docs/server/MIGRATION.md` (with the SLM mapping of §3.9 and the URL changes), `docs/server/MIGRATION-AGENT.md`, root README. **Done** (`docs/superpowers/plans/2026-12-05-server-phase6-finish.md`); decisions in §3.7 and §3.9. |
 
 **URL changes for SLM:**
 
````

- [ ] **Step 2: Check**

````bash
# every relative Markdown link of the changed docs points to an existing file
for f in README.md docs/server/*.md docs/clients/*.md; do
  grep -oE '\]\([^)#]+' "$f" | sed 's/^](//' | grep -v '^http' | while read -r l; do
    test -e "$(dirname "$f")/$l" || echo "$f: broken link $l"; done; done
````

Expected: no output.

- [ ] **Step 3: Commit**

````bash
git add README.md \
    docs/superpowers/specs/2026-12-04-aas-server-redesign-design.md
git commit -m "docs: Describe the server modules in the README and record the phase 6 decisions in the server spec"
````


### Task 10: Final verification

**Files:** none (verification only; no commit).

- [ ] **Step 1: Full build**

````bash
mvn -B -Dgpg.skip=true clean verify
````

Expected: `BUILD SUCCESS` (about 5 min, Docker needed), the `aas.bom` invoker test `spring-cloud-consumer` `Passed: 1`. Stack traces and `ERROR` log lines in the output are expected output of error-path tests (e.g. an overlap of `/api` and `/api/{tenant}` refused at startup).

- [ ] **Step 2: Count the tests from the reports**

````bash
python3 - <<'PY'
import glob, xml.etree.ElementTree as ET, collections
total = collections.Counter()
for f in glob.glob('**/target/*-reports/TEST-*.xml', recursive=True):
    root = ET.parse(f).getroot()
    for k in ('tests', 'failures', 'errors', 'skipped'):
        total[k] += int(root.get(k))
print(dict(total))
PY
````

Expected: `{'tests': 1546, 'failures': 0, 'errors': 0, 'skipped': 1}` — the baseline 1528, plus 3 (`SubmodelUtilsTest`), minus 12 (`aas.repositories`), plus 10 (`ServedOperationsTest`), 9 (`AasOpenApiTest`), 4 (`AasOpenApiAutoConfigurationTest`) and 4 (`OpenApiHttpTest`). Per module: `aas.model` 4, `aas.server.core` 291, `aas.server.spring` 200, the others unchanged.

- [ ] **Step 3: Nothing refers to the removed module**

````bash
grep -rn --include=*.java --include=pom.xml --include=*.groovy --include=*.yml 'aas\.repositories' . | grep -v -E '^\./\.claude/|/target/'
git status --short
````

Expected: no output from `grep` (the documentation mentions the old module on purpose, so Markdown is not searched), and `git status` shows only the untracked `.claude/` and `docs/superpowers/plans/2026-09-17-aas-operation-invoke.md`, if they exist.

## Risks and open questions

1. **`aas.model` leftovers.** `submodelregistry.exceptions.SubmodelDescriptorNotFoundException` is used by nobody (not by `aas.repositories` either), and `shellrepository.exceptions.ShellNotFoundException` only by Eclipse SLM; both were kept, and so `aas.model` keeps `spring-web` (for `@ResponseStatus`). Should they be deleted too (SLM would throw its own exception), leaving `aas.model` with `IDTASubmodelTemplates` and `SubmodelUtils` on AAS4J only?
2. **`aas.model` and AASX.** `aas.model` still depends on `aas4j-dataformat-aasx` (which brings the AAS4J model); `SubmodelUtils` and `IDTASubmodelTemplates` need only `aas4j-model`. Narrowing it would remove a transitive dependency SLM may rely on; left as is.
3. **Metamodel schemas are placeholders.** The OpenAPI documents describe envelopes, errors and operations fully, but `Submodel`, `SubmodelElement` etc. are named schemas pointing to the specification. Generators (TypeScript, Java clients) get untyped objects for them. Embedding the IDTA schemas per version is possible later under the same names.
4. **Default document.** The AAS paths appear only in the per-endpoint groups, not in `/v3/api-docs`. An application that wants them there can add `AasOpenApi.customizer(endpoint)` to its own `OpenApiCustomizer`; making that automatic (a property) is open.
5. **Endpoint beans from late sources.** Groups are registered from bean definitions while the configuration is read; endpoints registered later (programmatically after refresh, or by an auto-configuration ordered after `AasOpenApiAutoConfiguration`) get no group. Documented in the server guide.
6. **Stale snapshot.** `org.eclipse.slm:aas.repositories:1.1.0-SNAPSHOT` stays in the snapshot repository and in local `~/.m2` caches; the migration docs warn against depending on it.
7. **SLM URLs.** The URL changes of the migration guide (shell id no longer a path segment before `/aas`) affect SLM's UI and other services; old registry descriptors carry the old URLs until the `RegistrySynchronizer` rewrites them, and old-form descriptors are not recognized as its own.
