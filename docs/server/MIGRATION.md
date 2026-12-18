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
4. `aas.model` no longer depends on `spring-context`, `spring-web`, `jakarta.validation-api` and `swagger-annotations` (see §7).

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
| `AbstractAasService.postSubmodelReferenceAas`, `deleteSubmodelReferenceByIdAas` | `WritableShellProvider.addSubmodelReference`, `deleteSubmodelReference` (defaults that read the shell and write it back with `putShell`) |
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
| `submodels.SubmodelUtils` | `org.eclipse.slm.aas.model.SubmodelUtils` (module `aas.model`, same static members; the class is now final with a private constructor, so it can no longer be subclassed or instantiated) |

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
| `/resources/types/submodels/aas/$value` (old `AasServiceHTTPApi`) | removed (no collective ValueOnly endpoint in the specification); `GET /resources/types/submodels/$value` pages the ValueOnly of all local submodels, `…/types/aas/submodels/{smId}/$value` reads one |
| `<base>/{aasId}/submodel[/…]` (old Submodel Service form, `MultiSubmodelServiceHTTPApi`) | `<base>/shells/{aasId}/submodels/{smId}[/…]` (superpath), or `<base>/submodels/{smId}[/…]` |
| `/services/offerings/{serviceOfferingId}/versions/{aasId}/aas/submodels/{smId}` | `/services/offerings/{serviceOfferingId}/versions/shells/{aasId}/submodels/{smId}`, or `…/versions/submodels/{smId}` (endpoint `/services/offerings/{serviceOfferingId}/versions`) |

All ids in paths are Base64URL-encoded (UTF-8), as before.
Descriptors in the registries carry the old URLs until they are cleaned up. The `RegistrySynchronizer` re-registers
the shells at startup: submodel descriptors with the same id are replaced (and then carry the new URLs), but the
endpoints of the old URL form in a shell descriptor are foreign to it and are kept by its `PUT` next to the new ones.
`removeStaleDescriptors(true)` does not help either: it only deletes descriptors whose endpoints are all exactly in
the synchronizer's own URL forms and whose shell or submodel is no longer found. Clean the old descriptors up once by
hand, or call `unregister(id)` and then `register(id)` for each shell; note that `unregister` deletes the whole shell
descriptor, including the submodel descriptors other servers added to it (they reappear only when those servers
register again).
Clients that built the old URLs (the SLM UI, other services) must use the new ones; clients that follow descriptors do
so automatically.

## 6. Behaviour changes

- **API version.** The old controllers followed BaSyx milestone-15 (V3.0). A new endpoint speaks V3.2 by default; set
  `apiVersion(ApiVersion.V3_0)` to keep V3.0 paths and status codes (e.g. `PUT` 204 only), or move clients to V3.2.
- **Status codes and errors** follow the specification: an unknown id is 404 with a `Result` body, unsupported
  methods 501 (defined) or 405 (not defined), invalid ids, modifiers or idShort paths 400. The old controllers
  answered some of these with 500 or an empty 200.
- **Paging.** Cursors are opaque and only valid for the list that issued them; without `limit` usually the whole
  list is returned, but providers with native paging may return a page and a cursor. The old double paging (a page of a page) is gone.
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
  import. It is now final with a private constructor: use its static methods only (no subclasses, no instances).
- Deleted, because only `aas.repositories` used them: `shared.GenericPagedResult`, `shared.PagedResult`,
  `shared.PagedResultPagingMetadata`, `submodelregistry.respones.GetSubmodelDescriptorsResult`,
  `submodelrepository.exceptions.SubmodelNotFoundException`, `submodelrepository.responses.SubmodelQueryResult`.
  Paging is `Page`/`PageRequest` from `aas.core`; not-found is `Optional.empty()` or `NotFoundException`.
- Also deleted: `shellrepository.exceptions.ShellNotFoundException` and
  `submodelregistry.exceptions.SubmodelDescriptorNotFoundException`. They were Spring `@ResponseStatus` exceptions.
  Use `org.eclipse.slm.aas.server.core.error.NotFoundException` (`aas.server.core`, answered as 404 by the server)
  or define an exception of your own.
- Kept: `IDTASubmodelTemplates`, `SubmodelUtils`. (`IDTASubmodelTemplates` moved to `aas.submodel-templates` in 2.1.0.)
- Dependencies: `aas.model` now depends on `aas4j-model` only; it has no Spring dependency. If you relied on `spring-web` arriving
  through `aas.model`, declare it. `aas.model` no longer brings `aas4j-dataformat-aasx`; declare it yourself if you need it.
