# Eclipse SLM - AAS SDK

Java SDK for working with Asset Administration Shell (AAS).

## Modules

- `aas.core` – Specification layer shared by the clients and the server: API versions, profiles, ValueOnly, AAS JSON, paging, modifiers, results; no HTTP stack.
- `aas.model` – Helpers for building AAS models (`SubmodelUtils`).
- `aas.submodel-templates` – IDTA submodel templates, one package per template with a spec class, a builder and a reader:
  `aid` (Asset Interfaces Description, IDTA 02017: `AidSubmodelBuilder`, `AidReader`), and `IDTASubmodelTemplates`
  (semantic ids of further templates).
- `aas.clients/` – Clients for the AAS HTTP APIs (IDTA-01002 Part 2), one module per service, with the parent POM `aas.clients.parent`:
  - `aas.clients.core` – shared client configuration, exceptions, HTTP transport and authentication, on top of `aas.core`;
  - `aas.clients.submodel-service`, `aas.clients.shell-service`;
  - `aas.clients.submodel-repository`, `aas.clients.shell-repository`;
  - `aas.clients.submodel-registry`, `aas.clients.shell-registry`, `aas.clients.discovery`;
  - `aas.clients.aasx-file`, `aas.clients.concept-description-repository`.
- `aas.server/` – Server modules that publish an application's data over the AAS HTTP API, with the parent POM `aas.server.parent`:
  - `aas.server.core` – providers, endpoints and request handling, without a web framework;
  - `aas.server.spring` – Spring MVC adapter, auto-configuration, OpenAPI groups (springdoc);
  - `aas.server.remote` – submodels of other servers through the registries, and registry synchronization.
- `aas.test` – Testcontainers for Eclipse BaSyx, used by the tests.
- `aas.bom` – BOM for `aas.core`, the clients, the server modules, `aas.model` and `aas.submodel-templates`, and the Feign, HttpClient 5 and AAS4J versions they need.

## Clients

Import the BOM (before `spring-cloud-dependencies`) and add the clients you need:

```xml
<dependencyManagement>
    <dependencies>
        <dependency>
            <groupId>org.eclipse.slm</groupId>
            <artifactId>aas.bom</artifactId>
            <version>2.1.0</version>
            <type>pom</type>
            <scope>import</scope>
        </dependency>
    </dependencies>
</dependencyManagement>

<dependencies>
    <dependency>
        <groupId>org.eclipse.slm</groupId>
        <artifactId>aas.clients.submodel-repository</artifactId>
    </dependency>
</dependencies>
```

```java
var repository = SubmodelRepositoryClient.builder("http://localhost:8081")
        .auth(new BearerTokenAuthRequestInterceptor(token))
        .build();
Submodel submodel = repository.getSubmodel("https://example.com/ids/sm/4711");
```

- [Clients guide](docs/clients/README.md): modules, Spring factories and properties, profiles, API versions, ValueOnly, attachments, asynchronous requests, BaSyx notes.
- [Migration from `aas.clients`](docs/clients/MIGRATION.md): the old `aas.clients` module was removed in 1.1.0.

## Server

Add `aas.server.spring` (with the BOM as above), implement a provider per kind of submodel and define an endpoint bean:

```java
@Component
class DeviceInfoProvider extends TypedSubmodelProvider<UUID> {
    DeviceInfoProvider() { super("DeviceInfo-"); }
    protected Optional<UUID> parseKey(String rest) { … }
    protected String formatKey(UUID key) { return key.toString(); }
    protected Optional<Submodel> generate(UUID resourceId, RequestContext ctx) { … }
}

@Bean
AasEndpoint resources(ResourceShellProvider shells, DeviceInfoProvider deviceInfo) {
    return AasEndpoint.builder("/resources").shells(shells).submodels(deviceInfo).build();
}
```

The endpoint serves `/resources/shells`, `/resources/submodels` (elements, `$value`, `$metadata`, `$path`, paging, …), `/resources/description` and `/resources/serialization`.

- [Server guide](docs/server/README.md): providers, endpoints, capabilities, async operations, Spring properties, OpenAPI, remote submodels, registry synchronization, forwarded headers and limits.
- [Migration from `aas.repositories`](docs/server/MIGRATION.md): the old module was removed in 1.1.0; [agent instructions](docs/server/MIGRATION-AGENT.md) for automated migrations.

## Upgrading from 2.0 to 2.1

2.1 moves the submodel templates out of `aas.model` into the new module `aas.submodel-templates`. Add the dependency
(version from the BOM) and change the imports; class names and behaviour are unchanged:

| 2.0 (`aas.model`) | 2.1 (`aas.submodel-templates`) |
|---|---|
| `org.eclipse.slm.aas.model.aid.*` (`AidSubmodelBuilder`, `AidReader`, `AidInterfaceSpec`, `AidInterface`, `AidDataPoint`, `AidProtocol`, `AidSecurityScheme`, `AidSemantics`) | `org.eclipse.slm.aas.submodeltemplates.aid.*` |
| `org.eclipse.slm.aas.model.IDTASubmodelTemplates` | `org.eclipse.slm.aas.submodeltemplates.IDTASubmodelTemplates` |

`aas.submodel-templates` depends on `aas.model`, so `SubmodelUtils` stays available. New in 2.1: the AID protocol
`tcp` and data points per interface (`AidDataPoint`).

## Upgrading from 1.x to 2.0

2.0 moves to [AAS4J 3](https://github.com/eclipse-aas4j/aas4j/releases/tag/3.0.0), which is built on Jackson 3.
The AAS model types (`org.eclipse.digitaltwin.aas4j.v3.model`) and the HTTP behaviour are unchanged; the JSON the SDK
writes keeps its property order. What changes for code that uses the SDK's Jackson types:

- Jackson 3 instead of Jackson 2: `com.fasterxml.jackson.core` and `.databind` become `tools.jackson.core` and
  `.databind` (the annotations stay `com.fasterxml.jackson.annotation`). Jackson exceptions are unchecked
  (`JacksonException` instead of `JsonProcessingException`/`IOException`).
- `AasJson.mapper()` and `AasJson.create()` return a `tools.jackson.databind.json.JsonMapper`. Jackson 3 mappers are
  immutable: derive a customised one with `AasJson.mapper().rebuild()...build()` instead of `copy()` and setters.
  In Spring MVC use `JacksonJsonHttpMessageConverter` instead of `MappingJackson2HttpMessageConverter`.
- `ValueOnlyJackson.module()` returns a `tools.jackson.databind.JacksonModule`.
- The BOM manages `feign-jackson3` instead of `feign-jackson`; `AasDecoder` takes a `JsonMapper`.
- A response body the clients cannot parse surfaces as Feign's `DecodeException` (still a `FeignException`).
- AAS4J itself comes in version 3.0.1; drop your own AAS4J version pin or raise it to 3.x, so that only one AAS4J
  version is on the classpath.

## Build

```bash
mvn clean verify -Dgpg.skip=true
```

Integration tests (`*IntegrationTest`) start Eclipse BaSyx containers and need Docker.

### Releasing

`aas.bom` has no parent, so its version is hardcoded in `aas.bom/pom.xml`.
Set the version of all modules, including the BOM, for example to 1.2.0:

```bash
mvn versions:set -DnewVersion=1.2.0 -DprocessAllModules=true
```

Then check that `aas.bom/pom.xml` has the new version too.

## License

This project is licensed under the MIT License. See [`LICENSE`](LICENSE) for details.
