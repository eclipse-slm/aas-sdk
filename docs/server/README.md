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
dependencies of `aas.server.core`, so declare them yourself; `aas.bom` manages their versions); without them only JSON
is offered.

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
        return shellId.startsWith("Resource_")                                // unknown or malformed: none
                ? parseKey(shellId.substring("Resource_".length())).map(this::submodelId).stream().toList()
                : List.of();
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
returns an AAS4J `OperationResult` (never `null`). `$value` requests are converted by the SDK.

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
| `aas.server.registry.unregister-on-shutdown` | `false` | Deletes the registered shell descriptors when the application stops, including the submodel descriptors other servers added to them. |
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
with an operation provider, `/shells` only without `shellRepository(false)`, the submodel superpaths only with a
submodel provider, and so on. Base-path variables are path
parameters; ids are Base64URL strings; query parameters, request bodies, status codes and media types follow the
version of the endpoint. The paging envelopes, `Result`, `Message`, `BaseOperationResult` and `ServiceDescription` are
described in full; the metamodel types (`Submodel`, `SubmodelElement`, …) are named schemas that refer to the
specification instead of repeating its JSON schema.

The groups are bean definitions `aasOpenApiGroup.<endpoint bean name>`, registered while the configuration is read,
so endpoint beans must be defined in the application's configuration (or an auto-configuration that runs before
`AasOpenApiAutoConfiguration`). The application's own groups and the default document `/v3/api-docs` are not changed.
To add an endpoint to a document of your own, use `AasOpenApi.customizer(endpoint)`; `AasOpenApi.group(endpoint)`
builds the group as above; components that a document already has keep their definition, so a document mixing
endpoints of different API versions keeps the schema descriptions of the first one. Two endpoints whose base paths
give the same group name (`/a-b` and `/a/b`, `/x` and `/{x}`) fail the startup with an `IllegalStateException`
naming both. `aas.server.openapi.enabled=false` switches the groups off.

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

**Shells kept in a repository.** Some setups register submodels only in the Submodel Registry and reference them from
the shell in an AAS Repository, so the shell descriptor has no submodel descriptors. With
`shellRepository(AasRepositoryClient)` the provider also contributes the submodels that the shell in the repository
references and the Submodel Registry describes (the same filters apply: not this application, allowed host, not
excluded). It needs `submodelRegistry(...)`, since a reference carries no endpoint. The references are cached like
the descriptors; a cursor the server repeats ends the paging (BaSyx ignores the cursor of `submodel-refs`).

**Trust.** Descriptors are written by others, so their `href`s are not trusted by default; `build()` requires one of:

- `trustedHosts(...)`: `host`, `host:port` or `*.domain[:port]`. The caller's bearer token (or the fixed
  credentials) is sent to these hosts, over `https` only unless `allowInsecureHttp()`.
- `trustedHref(Predicate<URI>)`: URLs trusted like those of trusted hosts, for trust that a host list cannot
  express, e.g. the devices an application knows. It is called for every remote call, so keep it fast.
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
- `register` and `synchronize` keep foreign submodel descriptors and other servers' endpoints in a descriptor;
  `unregister`, `unregisterAll` and `aas.server.registry.unregister-on-shutdown=true` delete the whole shell
  descriptor, the submodel descriptors of other servers included. `removeStaleDescriptors(true)` deletes descriptors
  whose endpoints are all exactly this endpoint's URLs and whose shell or submodel no longer exists.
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
