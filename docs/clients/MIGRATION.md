# Migrating from `aas.clients` to the new client modules

Version 1.1.0 of the AAS SDK removes the module `aas.clients`.
It is replaced by ten modules `aas.clients.*` and the module `aas.core`, which holds the specification types that the clients share with the AAS server (see [README.md](README.md)).
The new clients have a different API: builders instead of constructors, exceptions instead of `null` or empty results, paging, profiles and API versions.
There is no compatibility layer; migrate each consumer in one step.

For coding agents that perform the migration, [MIGRATION-AGENT.md](MIGRATION-AGENT.md) gives a step-by-step procedure.

## 1. Never mix old and new

The new modules reuse the fully qualified class names of the old module, for example `org.eclipse.slm.aas.clients.submodelrepository.SubmodelRepositoryClient`.
If `aas.clients` 1.0.x and a new module are both on the classpath, whichever class loads first wins and the other module breaks at runtime.
Remove `aas.clients` completely, also from transitive dependencies (`mvn dependency:tree -Dincludes=org.eclipse.slm:aas.clients`).

Do not just raise the version of an `aas.clients` dependency.
The Maven Central snapshot repository still holds an old build of the removed module as `aas.clients:1.1.0-SNAPSHOT`.
That version resolves, but it brings the old classes back.

The new modules are released as 1.1.0 on Maven Central; no additional repository is needed.

## 2. Dependencies

Replace

```xml
<dependency>
    <groupId>org.eclipse.slm</groupId>
    <artifactId>aas.clients</artifactId>
    <version>1.0.0-SNAPSHOT</version>
</dependency>
```

with the BOM and the modules you use:

```xml
<dependencyManagement>
    <dependencies>
        <dependency>
            <groupId>org.eclipse.slm</groupId>
            <artifactId>aas.bom</artifactId>
            <version>1.1.0</version>
            <type>pom</type>
            <scope>import</scope>
        </dependency>
        <!-- spring-cloud-dependencies and other BOMs after it -->
    </dependencies>
</dependencyManagement>

<dependencies>
    <dependency>
        <groupId>org.eclipse.slm</groupId>
        <artifactId>aas.clients.submodel-repository</artifactId>
    </dependency>
    <dependency>
        <groupId>org.eclipse.slm</groupId>
        <artifactId>aas.clients.shell-registry</artifactId>
    </dependency>
</dependencies>
```

| Old client | New module |
|---|---|
| `submodelregistry.SubmodelRegistryClient` | `aas.clients.submodel-registry` |
| `shellregistry.AasRegistryClient` | `aas.clients.shell-registry` |
| `discovery.DiscoveryClient` | `aas.clients.discovery` |
| `submodelservice.SubmodelServiceClient`, `SubmodelOperationInvoker` | `aas.clients.submodel-service` |
| `submodelrepository.SubmodelRepositoryClient` | `aas.clients.submodel-repository` |
| `shellrepository.AasRepositoryClient` | `aas.clients.shell-repository` |
| `conceptdescriptionrepository.ConceptDescriptionRepositoryClient` | `aas.clients.concept-description-repository` |
| `auth.*` | `aas.clients.core` (comes with every module) |
| `IDTASubmodelTemplates` | `aas.model` (`aas.submodel-templates` since 2.1.0) |

Every client module brings `aas.core` (API versions, profiles, ValueOnly, paging, ...); it comes transitively with every client module. Declare it (version from the BOM) if your code uses its types directly.

**Import the BOM before `spring-cloud-dependencies`.** Otherwise Spring Cloud's Feign 13.17 wins over the 13.19 the clients need.

**AAS4J 2.0.2.** The clients are built against AAS4J 2.0.2. If your POM manages AAS4J itself (Eclipse SLM manages 1.0.2), raise it to 2.0.2; your own `<dependencyManagement>` wins over the BOM.

**Transitive dependencies you lose.** `aas.clients` pulled in a lot that the new modules do not.
Declare what your code uses directly:

| Was transitive through `aas.clients` | Typical use | Now |
|---|---|---|
| `org.eclipse.slm:aas.repositories` | server-side controllers, `org.eclipse.slm.aas.repositories.*` | removed in 1.1.0; migrate to `aas.server.*` ([server migration](../server/MIGRATION.md)) |
| `org.eclipse.slm:aas.model` | `aas.model` exceptions and results, `IDTASubmodelTemplates` | declare it (for `IDTASubmodelTemplates` since 2.1.0: `aas.submodel-templates`) |
| BaSyx `basyx.core`, `basyx.http`, `basyx.submodelservice-core` | `Base64UrlEncodedIdentifier`, `ElementDoesNotExistException`, pagination | declare them if still needed; the server modules do not use BaSyx |
| BaSyx client libraries (`basyx.*-client*`) | `ConnectedSubmodelRepository`, `SubmodelValueOnly`, ... | gone; use the new clients |
| `spring-cloud-starter-openfeign` | your own `@FeignClient`s | declare it |
| `spring-webflux` | `WebClient` | declare it |
| `aas4j-dataformat-aasx` | AASX (de)serialization | declare it |
| `spring-security-oauth2-resource-server`, `-jose` | `JwtAuthenticationToken` | declare them (optional dependencies of core) |

`aas.repositories` is removed in 1.1.0 (see the [server migration](../server/MIGRATION.md)).
It brought BaSyx, `spring-boot-starter-web`, `swagger-annotations` and `jakarta.validation-api`; declare them if your application relied on getting them through `aas.repositories`.

## 3. Renamed and moved types

| Old | New |
|---|---|
| `org.eclipse.slm.aas.clients.auth.*` (six classes) | `org.eclipse.slm.aas.clients.core.auth.*`, same names and constructors |
| `org.eclipse.slm.aas.clients.IDTASubmodelTemplates` | `org.eclipse.slm.aas.model.IDTASubmodelTemplates` (module `aas.model`); since 2.1.0 `org.eclipse.slm.aas.submodeltemplates.IDTASubmodelTemplates` (module `aas.submodel-templates`) |
| `org.eclipse.slm.aas.clients.discovery.DiscoveryClient` | `org.eclipse.slm.aas.clients.discovery.AasDiscoveryClient` |
| `org.eclipse.slm.aas.clients.base.FeignResponseException` | `org.eclipse.slm.aas.clients.core.error.AasClientException` and subclasses |
| `org.eclipse.slm.aas.model.discovery.AssetLink` | `org.eclipse.slm.aas.clients.discovery.AssetLink` (record: `AssetLink.of(name, value)`) |
| `org.eclipse.slm.aas.model.shellregistry.exceptions.ShellDescriptorNotFoundException` | `org.eclipse.slm.aas.clients.shellregistry.ShellDescriptorNotFoundException` |
| `org.eclipse.slm.aas.model.shellregistry.exceptions.SubmodelDescriptorNotFoundException` | `org.eclipse.slm.aas.clients.shellregistry.ShellSubmodelDescriptorNotFoundException` |
| `org.eclipse.slm.aas.model.shellregistry.requests.GetAllShellDescriptorsFilter` | `org.eclipse.slm.aas.clients.shellregistry.ShellDescriptorFilter` (asset kind, asset type) plus `PageRequest` (limit, cursor) |
| `org.eclipse.slm.aas.model.shellregistry.respones.GetAssetAdministrationShellDescriptorsResult` | `Page<AssetAdministrationShellDescriptor>` |
| `org.eclipse.slm.aas.model.shellregistry.respones.GetSubmodelDescriptorsResult` | `Page<SubmodelDescriptor>` |
| `org.eclipse.slm.aas.model.shellrepository.exceptions.SubmodelRuntimeException` | `AasClientException` |
| `org.eclipse.slm.aas.model.discovery.respones.GetAasIdsByAssetLinkResults` | `Page<String>` |
| `org.eclipse.slm.aas.model.discovery.expcetions.DiscoveryClientRuntimeException` | `AasClientException` |
| `org.eclipse.slm.aas.repositories.exceptions.SubmodelNotFoundException` (thrown by the old `getSubmodelOrThrow`) | `org.eclipse.slm.aas.clients.submodelrepository.SubmodelNotFoundException` |

The `aas.model` types in the rows above are deleted in 1.1.0, and so are those only `aas.repositories` used (`shared.*`, `submodelregistry.respones.GetSubmodelDescriptorsResult`, `submodelrepository.*`; [server migration §7](../server/MIGRATION.md#7-aasmodel)).
`aas.model` keeps only `IDTASubmodelTemplates` and `SubmodelUtils` (moved from `aas.repositories`; `IDTASubmodelTemplates` moved on to `aas.submodel-templates` in 2.1.0); the server-side `shellrepository.exceptions.ShellNotFoundException` and `submodelregistry.exceptions.SubmodelDescriptorNotFoundException` are deleted too (use `org.eclipse.slm.aas.server.core.error.NotFoundException` on the server side; [server migration §7](../server/MIGRATION.md#7-aasmodel)). `aas.model` no longer brings `spring-web` or `aas4j-dataformat-aasx`.

Watch the simple names: `ShellNotFoundException` and `SubmodelDescriptorNotFoundException` existed server side in `aas.model`, and `SubmodelNotFoundException` in the removed `aas.repositories`; the client modules have classes with the same simple names.
A `catch` around a client call must import the client's class, and imports of the deleted server-side classes must be replaced.

`FeignResponseException` getters:

| `FeignResponseException` | `AasClientException` |
|---|---|
| `getStatusCode()` | `getStatus()` |
| `getBody()` | `getResponseBody()` |
| `getRequestUrl()` | `getRequestUrl()` |
| `getRequestHttpMethod()` | `getHttpMethod()` |
| `getRequestHeaders()` | – |
| – | `getMessages()` (parsed `Result` messages) |

Instead of checking the status code, catch the subclass: `NotFoundException` (404), `ConflictException` (409), `BadRequestException` (400), and so on.

### Types in `aas.core`

The specification types that the clients share with the AAS server live in the module `aas.core`, package `org.eclipse.slm.aas.core`.
Earlier `1.1.0-SNAPSHOT` builds had them in the client packages; simple names, methods and behaviour are unchanged.
If your code was migrated against such a snapshot, change these imports:

| Earlier 1.1.0-SNAPSHOT | Now |
|---|---|
| `org.eclipse.slm.aas.clients.core.version.ApiVersion` | `org.eclipse.slm.aas.core.version.ApiVersion` |
| `org.eclipse.slm.aas.clients.core.valueonly.*` | `org.eclipse.slm.aas.core.valueonly.*` |
| `org.eclipse.slm.aas.clients.core.paging.*` (`Page`, `PageRequest`, `Pages`, ...) | `org.eclipse.slm.aas.core.paging.*` |
| `org.eclipse.slm.aas.clients.core.modifier.Modifiers` | `org.eclipse.slm.aas.core.modifier.Modifiers` |
| `org.eclipse.slm.aas.clients.core.query.*` (`AasQuery`, `QueryPage`) | `org.eclipse.slm.aas.core.query.*` |
| `org.eclipse.slm.aas.clients.core.operation.*` | `org.eclipse.slm.aas.core.operation.*` |
| `org.eclipse.slm.aas.clients.core.attachment.*` | `org.eclipse.slm.aas.core.attachment.*` |
| `org.eclipse.slm.aas.clients.core.error.Result`, `Message` | `org.eclipse.slm.aas.core.error.Result`, `Message` |
| `org.eclipse.slm.aas.clients.core.async.ExecutionState`, `BaseOperationResult` | `org.eclipse.slm.aas.core.async.ExecutionState`, `BaseOperationResult` |
| `org.eclipse.slm.aas.clients.core.profile.ServiceProfile`, `ServiceOperation`, `ProfileUri` | `org.eclipse.slm.aas.core.profile.ServiceProfile`, `ServiceOperation`, `ProfileUri` |
| `org.eclipse.slm.aas.clients.<service>.<Name>Profile` and `<Name>Operation`, for example `submodelrepository.SubmodelRepositoryProfile`, `shellregistry.AasRegistryOperation`; `submodelservice.SubmodelSuperpathProfile`, `shellservice.AasSuperpathProfile` | `org.eclipse.slm.aas.core.profile.<same name>` |
| `org.eclipse.slm.aas.clients.core.description.ServiceDescription` | `org.eclipse.slm.aas.core.description.ServiceDescription` |
| `org.eclipse.slm.aas.clients.core.serialization.SerializationFormat` | `org.eclipse.slm.aas.core.serialization.SerializationFormat` |
| `org.eclipse.slm.aas.clients.core.http.AasJson` | `org.eclipse.slm.aas.core.json.AasJson` |
| `org.eclipse.slm.aas.clients.core.http.IdEncoder` (internal) | `org.eclipse.slm.aas.core.id.IdEncoder` |
| `org.eclipse.slm.aas.clients.core.http.ModifierChecks` (internal) | `org.eclipse.slm.aas.core.modifier.ModifierChecks` |
| BOM `org.eclipse.slm:aas.clients.bom` | BOM `org.eclipse.slm:aas.bom` |

In short: for a type from `clients.core`, drop `.clients` from the package; the profile and operation enums of the services go to `org.eclipse.slm.aas.core.profile`.
These stay where they are: the exceptions in `org.eclipse.slm.aas.clients.core.error`; `ActiveProfiles`, `ProfileSelection`, `DetectionFallback`, `ProfileDetectionException` and `OperationNotSupportedByProfileException` in `clients.core.profile`; `AsyncHandle`, `AsyncStatus`, `BulkResult` and `AsyncTimeoutException` in `clients.core.async`; the packages `auth`, `client`, `http` and `spring`.
A file with a wildcard import of a package that was split (for example `org.eclipse.slm.aas.clients.core.error.*` or `org.eclipse.slm.aas.clients.submodelrepository.*`) also needs the matching `org.eclipse.slm.aas.core.<package>.*`.
The old BOM `aas.clients.bom:1.1.0-SNAPSHOT` stays in the snapshot repository as a stale artifact; do not import it.

## 4. Construction

The public constructors are gone.
Use the builder, or the Spring factory.

```java
// old
var client = new SubmodelRepositoryClient(url, auth, true, Duration.ofSeconds(5), Duration.ofSeconds(30));

// new
var client = SubmodelRepositoryClient.builder(url)
        .auth(auth)
        .disableSslCertificateValidation()
        .connectTimeout(Duration.ofSeconds(5))
        .readTimeout(Duration.ofSeconds(30))
        .build();
```

**API version.** Without `apiVersion(...)` or profiles, a new client speaks V3.2, the latest version.
The old clients spoke V3.0.
For V3.0 servers such as BaSyx milestone-15, call `.apiVersion(ApiVersion.V3_0)` or `.detectProfile()`.
The version matters for ValueOnly payloads, AASX media types and V3.1/V3.2-only operations.

### Spring factories

| Old | New |
|---|---|
| `submodelRegistryClientFactory.getClient()` | unchanged |
| `aasRegistryClientFactory.getClient()` | unchanged |
| `submodelRepositoryClientFactory.getClient()` | unchanged |
| `aasRepositoryClientFactory.getClient()` | unchanged |
| `aasRepositoryClientFactory.getClient(JwtAuthenticationToken token)` | `getClient(new JwtAuthenticationTokenAuthRequestInterceptor(token))` |
| `@Autowired ConceptDescriptionRepositoryClient` (the old client was a `@Component`) | `conceptDescriptionRepositoryClientFactory.getClient()` |
| `new DiscoveryClient(url, auth)` | `aasDiscoveryClientFactory.getClient(auth)`, or `AasDiscoveryClient.builder(url).auth(auth).build()` |
| `SubmodelRepositoryClientFactory.FromSubmodelDescriptor(descriptor[, jwt])` | `SubmodelEndpoints.forDescriptor(descriptor, auth)` (a client bound to the submodel; see below) |
| `AasRepositoryClientFactory.FromShellDescriptor(descriptor[, jwt])` | `AasEndpoints.forDescriptor(descriptor, auth)` (a client bound to the shell) |
| `SubmodelServiceClient.FromSubmodelDescriptor(descriptor, jwt)` | `SubmodelEndpoints.forDescriptor(descriptor, auth)` |

All factories also offer `getClient(AuthRequestInterceptor)` and `clientBuilder()`.

`SubmodelEndpoints.forDescriptor` and `AasEndpoints.forDescriptor` return clients bound to one submodel or shell, not repository clients:
`FromSubmodelDescriptor(d, jwt).getSubmodel(d.getId())` becomes `SubmodelEndpoints.forDescriptor(d, auth).getSubmodel()`.
For "no authentication", pass `(AuthRequestInterceptor) null` (a bare `null` is ambiguous).

### Property keys and discovery ids

| Client | Property | Discovery service id | Change |
|---|---|---|---|
| Submodel registry | `aas.submodel-registry.url` | `submodel-registry` | none |
| AAS registry | `aas.aas-registry.url` | `aas-registry` | none |
| Submodel repository | `aas.submodel-repository.url` | `submodel-repository` | none |
| AAS repository | `aas.aas-repository.url` | `aas-repository` | none |
| Concept description repository | `aas.concept-descriptions-repository.url` | `concept-description-repository` | discovery id new |
| Discovery | `aas.discovery.url` | `discovery` | new (old client had no factory) |
| Submodel service | `aas.submodel-service.url` | `submodel-service` | new |
| AAS service | `aas.aas-service.url` | `aas-service` | new |
| AASX file server | `aas.aasx-file.url`, `aas.aasx-file.base64-url-encoded-form-fields` | `aasx-file` | new |

Differences in URL resolution:

- The property is optional. The old factories failed at startup without it; the new ones fail in `getClient()` (`IllegalStateException`) when neither the property nor a discovery instance gives a URL.
- A discovered instance's URL is its `getUri()` (scheme from the instance, for example `https`), not `http://host:port`.
- The metadata `path` gets a leading `/` if it has none.
- A failing discovery client falls back to the property if it is set; without the property the discovery exception propagates (the old factories let it propagate in both cases).

## 5. Method mappings

Identifiers are passed raw in old and new clients.

### Submodel registry (`SubmodelRegistryClient`)

| Old | New |
|---|---|
| `getAllSubmodelDescriptors()` (list; empty on every error) | `streamAllSubmodelDescriptors().toList()`, or `getAllSubmodelDescriptors(PageRequest)` for one page |
| `getSubmodelDescriptor(id)` (`Optional`; empty on every error) | `findSubmodelDescriptor(id)` (empty on 404 only), or `getSubmodelDescriptor(id)` (throws `SubmodelDescriptorNotFoundException`) |
| `findSubmodelDescriptorsWithSemanticIds(semanticIds)` | `streamAllSubmodelDescriptors().filter(...)`; the registry API has no semantic id filter |
| `createOrUpdateSubmodelDescriptor(descriptor)` | `upsertSubmodelDescriptor(descriptor)` |
| `registerSubmodel(url, id, idShort, semanticId)` | build a `DefaultSubmodelDescriptor` (see below) and call `upsertSubmodelDescriptor` |
| `unregisterSubmodel(id)` | `deleteSubmodelDescriptor(id)` (throws `SubmodelDescriptorNotFoundException` on 404) |

```java
var descriptor = new DefaultSubmodelDescriptor.Builder()
        .id(submodelId)
        .idShort(idShort)
        .semanticId(new DefaultReference.Builder()
                .type(ReferenceTypes.EXTERNAL_REFERENCE)
                .keys(new DefaultKey.Builder().type(KeyTypes.SUBMODEL).value(semanticId).build())
                .build())
        .endpoints(new DefaultEndpoint.Builder()
                ._interface("SUBMODEL-3.0")
                .protocolInformation(new DefaultProtocolInformation.Builder()
                        .endpointProtocol("http")
                        .href(submodelUrl)
                        .build())
                .build())
        .build();
registry.upsertSubmodelDescriptor(descriptor);
```

### AAS registry (`AasRegistryClient`)

| Old | New |
|---|---|
| `getAllShellDescriptors(GetAllShellDescriptorsFilter)` | `getAllShellDescriptors(new ShellDescriptorFilter(assetKind, assetType), PageRequest.of(limit).withCursor(cursor))`, or `streamAllShellDescriptors(filter)` |
| `getAasDescriptor(aasId)` (`Optional`; empty on every error) | `findShellDescriptor(aasId)` (empty on 404 only) |
| `getAasDescriptorOrThrow(aasId)` | `getShellDescriptor(aasId)` |
| `createOrUpdateShellDescriptor(descriptor)` | `upsertShellDescriptor(descriptor)` |
| `deleteShellDescriptor(aasId)` | unchanged (throws the new `ShellDescriptorNotFoundException`) |
| `addSubmodelDescriptorToAas(aasId, descriptor)`, `createOrUpdateSubmodelDescriptor(aasId, descriptor)` | `upsertSubmodelDescriptor(aasId, descriptor)` |
| `getAllSubmodelDescriptors(aasId)` (`GetSubmodelDescriptorsResult`) | `streamAllSubmodelDescriptors(aasId).toList()`, or `getAllSubmodelDescriptors(aasId, PageRequest)` |
| `getSubmodelDescriptor(aasId, smId)` (`Optional`; empty on every error) | `findSubmodelDescriptor(aasId, smId)` |
| `getSubmodelDescriptorOrThrow(aasId, smId)` | `getSubmodelDescriptor(aasId, smId)` (throws `ShellSubmodelDescriptorNotFoundException`) |
| `deleteSubmodelDescriptor(aasId, smId)` | unchanged (throws `ShellSubmodelDescriptorNotFoundException` instead of `ShellDescriptorNotFoundException("aasId:smId")`) |

The old client sent `assetType` raw; the new one Base64URL-encodes it, as the specification requires.
The old PUT fallback of `addSubmodelDescriptorToAas` sent unencoded ids; `upsertSubmodelDescriptor` encodes them.

### Discovery (`DiscoveryClient` → `AasDiscoveryClient`)

| Old | New |
|---|---|
| `new DiscoveryClient(url, auth)` | `AasDiscoveryClient.builder(url).auth(auth).build()` or `AasDiscoveryClientFactory` |
| `getAllAssetAdministrationShellIdsByAssetId(assetId)` (`String[]`; sent the non-standard `?assetId=`) | `streamAllShellIdsByAssetIds(List.of(globalAssetId)).toList()` with a `SpecificAssetId` named `globalAssetId` (see below) |
| `getAllAssetAdministrationShellIdsByAssetLink(AssetLink)` (`String[]`) | `streamAllShellIdsByAssetIds(List.of(specificAssetId)).toList()` (GET, all versions); or `streamAllShellIdsByAssetLinks(List.of(AssetLink.of(name, value))).toList()` (POST, V3.1+; not implemented by BaSyx milestone-15) |

```java
SpecificAssetId globalAssetId = new DefaultSpecificAssetId.Builder()
        .name("globalAssetId")
        .value(assetId)
        .build();
List<String> shellIds = discovery.streamAllShellIdsByAssetIds(List.of(globalAssetId)).toList();
```

New in the discovery client: `getAssetLinks`, `findAssetLinks`, `postAssetLinks`, `deleteAssetLinks`.

### Submodel repository (`SubmodelRepositoryClient`)

| Old | New |
|---|---|
| `getAllSubmodels()` | `streamAllSubmodels().toList()` |
| `getSubmodel(id)` (`Optional`; empty on every error) | `findSubmodel(id)` (empty on 404 only), or `getSubmodel(id)` (throws `SubmodelNotFoundException`) |
| `getSubmodelOrThrow(id)` | `getSubmodel(id)` |
| `getSubmodelValueOnly(id)` (BaSyx `SubmodelValueOnly`; `null` on errors) | `submodel(id).getSubmodelValue()` (`ValueOnly`) |
| `createOrUpdateSubmodel(submodel)` (sanitized idShorts, logged errors) | `upsertSubmodel(submodel)` (sends the submodel as given, throws) |
| `deleteSubmodel(id)` (logged errors) | `deleteSubmodel(id)` (throws `SubmodelNotFoundException` on 404) |
| `getSubmodelElement(smId, path)` (`null` on errors) | `submodel(smId).getSubmodelElement(path)`, or `findSubmodelElement(path)` |
| `createSubmodelElement(smId, element)` | `submodel(smId).postSubmodelElement(element)` |
| `updateSubmodelElement(smId, path, element)` | `submodel(smId).putSubmodelElement(path, element)` |
| `createOrUpdateSubmodelElement(smId, path, element)` | `putSubmodelElement(path, element)`; on `SubmodelElementNotFoundException`, `postSubmodelElement(parentPath, element)` (or `postSubmodelElement(element)` at top level) |
| `invokeOperation(smId, path, OperationVariable[])` | `submodel(smId).invokeOperation(path, OperationRequest)` (see [Operations](#operations)) |
| `querySubmodel(int limit, String cursor, Map query)` (`SubmodelQueryResult`; `null` on errors) | `querySubmodels(AasQuery.parse(json), PageRequest.of(limit).withCursor(cursor))` (`QueryPage<Submodel>`) |
| `getSubmodelRepositoryUrl()` | `baseUrl()` |

### Submodel service (`SubmodelServiceClient`)

The old constructor took the URL including `/submodel`; the new builder takes the URL **without** it and appends `/submodel`.

| Old | New |
|---|---|
| `new SubmodelServiceClient("http://host/submodel", auth)` | `SubmodelServiceClient.builder("http://host").auth(auth).build()`, or `SubmodelEndpoints.forUrl("http://host/submodel", ApiVersion.V3_0, auth)` |
| `getSubmodel()` (`Optional`; empty on every error) | `getSubmodel()` (throws) |
| `getSubmodelElements()` | `getSubmodel().getSubmodelElements()`, or `streamAllSubmodelElements().toList()` |
| `getSubmodelValues()` (map of top-level Property values) | `getSubmodelValue()` (`ValueOnly` of all elements) |
| `invokeOperation(path, OperationVariable[])` | `invokeOperation(path, OperationRequest)` |
| `SubmodelOperationInvoker.invokeOperation(descriptor, jwt, path, vars)` | `SubmodelEndpoints.forDescriptor(descriptor, new JwtAuthenticationTokenAuthRequestInterceptor(jwt)).invokeOperation(path, request)` |

#### Operations

```java
// old
OperationVariable[] output = client.invokeOperation("Start", new OperationVariable[] {variable});

// new
OperationResult result = client.invokeOperation("Start", new DefaultOperationRequest.Builder()
        .inputArguments(List.of(variable))
        .clientTimeoutDuration(DatatypeFactory.newInstance().newDuration("PT60S"))
        .build());
List<OperationVariable> output = result.getOutputArguments();
```

The old call threw BaSyx's `ElementDoesNotExistException` for a missing operation; the new one throws `SubmodelElementNotFoundException`.
A failed execution is reported in `result.getExecutionState()` and `result.getSuccess()`, not thrown.

### AAS repository (`AasRepositoryClient`)

| Old | New |
|---|---|
| `getAas(aasId)` (`Optional`; empty on every error) | `findShell(aasId)` (empty on 404 only), or `getShell(aasId)` (throws `ShellNotFoundException`) |
| `createOrUpdateAas(aas)` (logged errors) | `upsertShell(aas)` (throws) |
| `deleteAAS(aasId)` | `deleteShell(aasId)` |
| `addSubmodelReferenceToAas(aasId, submodel)`, `addSubmodelReferenceToAas(aasId, smId)` | `shell(aasId).postSubmodelReference(reference)` with a model reference (see below); a duplicate is now a `ConflictException` and a missing shell a `NotFoundException`, both thrown |
| `removeSubmodelReferenceFromAas(aasId, smId)` | `shell(aasId).deleteSubmodelReference(smId)` |

```java
Reference reference = new DefaultReference.Builder()
        .type(ReferenceTypes.MODEL_REFERENCE)
        .keys(new DefaultKey.Builder().type(KeyTypes.SUBMODEL).value(submodelId).build())
        .build();
try {
    repository.shell(aasId).postSubmodelReference(reference);
} catch (ConflictException alreadyThere) {
    // the old client ignored duplicates silently
}
```

### Concept description repository (`ConceptDescriptionRepositoryClient`)

| Old | New |
|---|---|
| inject the client (`@Component`, property `aas.concept-descriptions-repository.url`) | inject `ConceptDescriptionRepositoryClientFactory` (same property) and call `getClient()` |
| `createOrUpdateConceptDescription(cd)` (logged errors) | `upsertConceptDescription(cd)` (throws) |
| `getConceptDescription(id)` (`Optional`; empty on every error) | `findConceptDescription(id)` (empty on 404 only), or `getConceptDescription(id)` (throws `ConceptDescriptionNotFoundException`) |

### Bound service clients

`SubmodelServiceClient.boundTo(rootConfig, path, profiles)` is internal; prefer `SubmodelEndpoints`.
If you call it, pass an `ActiveProfiles` that contains only `SubmodelServiceProfile`s or `SubmodelSuperpathProfile`s, or `ActiveProfiles.unrestricted(version)`; other profiles are rejected with `IllegalArgumentException`.

## 6. Behaviour changes

- **Errors are thrown.** No method logs and swallows an error or returns `null`. `find...` returns `Optional.empty()` for 404 only; every other error is thrown. Review every place that relied on an empty `Optional` or `null` for "server unreachable".
- **Exceptions.** One hierarchy (`AasClientException`) replaces `FeignResponseException`, BaSyx's `ElementDoesNotExistException`/`CollidingIdentifierException`/`ApiException` and `SubmodelRuntimeException`. Transport errors are Feign's `RetryableException`.
- **No sanitizing.** `createOrUpdateSubmodel` rewrote idShorts and truncated values with `SubmodelSanitizer`. `upsertSubmodel` sends the submodel unchanged; invalid input is rejected by the server (`BadRequestException`).
- **Profiles.** A client restricted by `profile(...)` or `detectProfile()` throws `OperationNotSupportedByProfileException` before sending a request for an operation outside its profiles. The default is unrestricted, like the old clients.
- **API version.** The default is V3.2 (see [Construction](#4-construction)).
- **HTTP client.** Apache HttpClient 5 replaces `HttpURLConnection`, the BaSyx `java.net.http` clients and WebClient:
  - cross-host redirects of requests with `Authorization` are not followed (the 3xx is returned); `http` to `https` redirects are followed; POST becomes GET on 301/302, 307/308 keep the method;
  - idempotent requests (GET, HEAD, PUT, DELETE) are retried once after an I/O error such as a stale connection; POST and PATCH never; no retry because of a response;
  - `/` in query values is sent as `%2F`;
  - host names must be valid RFC 1123 names: hosts with underscores (`my_service`) do not work any more. Rename Docker Compose services or add a network alias with a hyphen.
  - default timeouts: connect 10 s, read 60 s.
- **Encoding.** All identifiers in paths and query parameters are Base64URL-encoded without padding, including `assetType` in the AAS registry filter.
- **idShort paths** are validated before the request; `/`, `%`, `?`, `#` and whitespace are rejected with `IllegalArgumentException`.
- **Paging.** `getAll...(PageRequest)` returns one page; `streamAll...()` returns everything, page by page. The old `getAllSubmodels()` returned only the server's first page, and `getAllSubmodelDescriptors()` asked for `Integer.MAX_VALUE` items in one page.
- **TLS.** `disableSslCertificateValidation()` also disables host name verification. The OAuth2 token request always validates certificates.

## 7. Removed without replacement

| Old class | Why | What to do |
|---|---|---|
| `base.FeignClientFactory`, `base.ResponseErrorDecoder`, `base.CustomAasJsonSerializer`, `utils.ClientUtils` | internals | use the clients; for your own Feign clients configure Feign yourself |
| `submodelrepository.SubmodelRepositoryQueryApiClient`, `*ApiClient` interfaces | internals | use the client methods |
| `submodelrepository.SubmodelSanitizer` | changed user data silently | validate or fix idShorts in your code before upload |
| `submodelservice.SubmodelOperationInvoker` | replaced | `SubmodelEndpoints.forDescriptor(descriptor, auth).invokeOperation(path, request)` |
| `utils.ShellUtils.createShellDescriptorForShell(aas, scheme, href)` | registration helper, not a client | build the descriptor yourself (below) |
| `utils.SubmodelUtils.createSubmodelDescriptorForSubmodel(sm, scheme, href)` | registration helper, not a client | build the descriptor yourself (below) |
| `utils.SubmodelUtils.findSubmodelElement(elements, path)` | local helper | `submodel(id).findSubmodelElement(path)` on the server, or walk the elements yourself (below) |

Shell descriptor for a shell:

```java
static AssetAdministrationShellDescriptor shellDescriptor(AssetAdministrationShell aas, String scheme, String href) {
    var builder = new DefaultAssetAdministrationShellDescriptor.Builder()
            .id(aas.getId())
            .idShort(aas.getIdShort())
            .description(aas.getDescription())
            .displayName(aas.getDisplayName())
            .extensions(aas.getExtensions())
            .administration(aas.getAdministration())
            .endpoints(new DefaultEndpoint.Builder()
                    ._interface("AAS-3.0")
                    .protocolInformation(new DefaultProtocolInformation.Builder()
                            .endpointProtocol(scheme)
                            .href(href)
                            .build())
                    .build());
    var assetInformation = aas.getAssetInformation();
    if (assetInformation != null) {
        builder.globalAssetId(assetInformation.getGlobalAssetId())
                .assetKind(assetInformation.getAssetKind())
                .assetType(assetInformation.getAssetType())
                .specificAssetIds(assetInformation.getSpecificAssetIds());
    }
    return builder.build();
}
```

Submodel descriptor for a submodel:

```java
static SubmodelDescriptor submodelDescriptor(Submodel submodel, String scheme, String href) {
    return new DefaultSubmodelDescriptor.Builder()
            .id(submodel.getId())
            .idShort(submodel.getIdShort())
            .semanticId(submodel.getSemanticId())
            .supplementalSemanticIds(submodel.getSupplementalSemanticIds())
            .description(submodel.getDescription())
            .displayName(submodel.getDisplayName())
            .extensions(submodel.getExtensions())
            .administration(submodel.getAdministration())
            .endpoints(new DefaultEndpoint.Builder()
                    ._interface("SUBMODEL-3.0")
                    .protocolInformation(new DefaultProtocolInformation.Builder()
                            .endpointProtocol(scheme)
                            .href(href)
                            .build())
                    .build())
            .build();
}
```

Local element lookup by an idShort path of collections (`Coll.Prop`), as the old helper did:

```java
static Optional<SubmodelElement> findSubmodelElement(List<SubmodelElement> elements, String idShortPath) {
    var segments = idShortPath.split("\\.", 2);
    var element = elements.stream().filter(e -> segments[0].equals(e.getIdShort())).findFirst();
    if (element.isEmpty() || segments.length == 1) {
        return element;
    }
    return element.get() instanceof SubmodelElementCollection collection
            ? findSubmodelElement(collection.getValue(), segments[1])
            : Optional.empty();
}
```

(The old helper returned a non-collection element even when the path went deeper; this version returns empty.)

## 8. Checklist

1. Remove `aas.clients`; import `aas.bom` before `spring-cloud-dependencies`; add the modules you use.
2. Add the dependencies you got transitively (section 2); raise AAS4J to 2.0.2.
3. Fix imports: `auth` → `core.auth`, `IDTASubmodelTemplates` → `aas.model`, `DiscoveryClient` → `AasDiscoveryClient`, deleted `aas.model` types, types of `aas.core` (section 3).
4. Replace constructors by builders or factories (section 4); set `apiVersion(ApiVersion.V3_0)` for V3.0 servers.
5. Rename methods (section 5).
6. Replace `catch (FeignResponseException e)` and status checks by the exception subclasses; catch `feign.RetryableException` for transport errors (connection refused, timeouts), which are not `AasClientException`s; remove `null` checks that relied on swallowed errors.
7. Check host names for underscores.
8. Run your integration tests against the real servers.
