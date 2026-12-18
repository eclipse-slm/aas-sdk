# AAS SDK Clients

Java clients for the HTTP APIs of the Asset Administration Shell (IDTA-01002 Part 2).
One Maven module per service, all built on `aas.clients.core`, which in turn builds on `aas.core`: the specification types that the clients share with the AAS server of this SDK.
Spring is used for the optional factories only; every client also works without it.

Coming from the old `aas.clients` module? Read [MIGRATION.md](MIGRATION.md).

## Modules

| Module | Client | Spring factory | Property | Discovery service id |
|---|---|---|---|---|
| `aas.core` | specification types: API versions, profiles, ValueOnly, paging, modifiers, `Result` messages, operation, attachment and query types | – | – | – |
| `aas.clients.core` | shared client configuration, exceptions, auth, HTTP transport; brings `aas.core` | – | – | – |
| `aas.clients.submodel-service` | `submodelservice.SubmodelServiceClient` | `SubmodelServiceClientFactory` | `aas.submodel-service.url` | `submodel-service` |
| `aas.clients.shell-service` | `shellservice.AasServiceClient` | `AasServiceClientFactory` | `aas.aas-service.url` | `aas-service` |
| `aas.clients.submodel-repository` | `submodelrepository.SubmodelRepositoryClient` | `SubmodelRepositoryClientFactory` | `aas.submodel-repository.url` | `submodel-repository` |
| `aas.clients.shell-repository` | `shellrepository.AasRepositoryClient` | `AasRepositoryClientFactory` | `aas.aas-repository.url` | `aas-repository` |
| `aas.clients.submodel-registry` | `submodelregistry.SubmodelRegistryClient` | `SubmodelRegistryClientFactory` | `aas.submodel-registry.url` | `submodel-registry` |
| `aas.clients.shell-registry` | `shellregistry.AasRegistryClient` | `AasRegistryClientFactory` | `aas.aas-registry.url` | `aas-registry` |
| `aas.clients.discovery` | `discovery.AasDiscoveryClient` | `AasDiscoveryClientFactory` | `aas.discovery.url` | `discovery` |
| `aas.clients.aasx-file` | `aasxfile.AasxFileClient` | `AasxFileClientFactory` | `aas.aasx-file.url` | `aasx-file` |
| `aas.clients.concept-description-repository` | `conceptdescriptionrepository.ConceptDescriptionRepositoryClient` | `ConceptDescriptionRepositoryClientFactory` | `aas.concept-descriptions-repository.url` | `concept-description-repository` |

The client packages start with `org.eclipse.slm.aas.clients.`; the shared types are in `org.eclipse.slm.aas.core.` (see [Packages of the shared types](#packages-of-the-shared-types)).
The repository modules depend on the service modules: `submodel-repository` on `submodel-service`, `shell-repository` on `shell-service`, and `shell-service` on `submodel-service`.
The other modules depend on `core` only.

Model types are those of [Eclipse AAS4J](https://github.com/eclipse-aas4j/aas4j) 3.0.1 (`org.eclipse.digitaltwin.aas4j.v3.model`).
There is no dependency on BaSyx client libraries.

### Packages of the shared types

`aas.core` holds the types that the clients and the AAS server share.
It comes transitively with every client module; declare it (version from the BOM) if your code uses its types directly.

| Package (`org.eclipse.slm.aas.core.`) | Types |
|---|---|
| `version` | `ApiVersion` |
| `profile` | `ServiceProfile`, `ServiceOperation`, `ProfileUri`, the profile and operation enums of every service (`SubmodelRepositoryProfile`, `SubmodelRepositoryOperation`, `AasRegistryProfile`, ...), `SubmodelSuperpathProfile`, `AasSuperpathProfile` |
| `valueonly` | `ValueOnly`, `ValueNode`, `ValueOnlyMapper`, `IdShortPath`, `ValueOnlyMappingException`, ... |
| `paging` | `Page`, `PageRequest`, `Pages` |
| `modifier` | `Modifiers` (with `Level` and `Extent`), `ModifierChecks` (internal) |
| `json` | `AasJson` (the AAS4J-configured Jackson mapper for AAS model JSON) |
| `id` | `IdEncoder` (internal; UTF8-BASE64-URL encoding of identifiers) |
| `query` | `AasQuery`, `QueryPage` |
| `operation` | `OperationRequestValueOnly`, `OperationResultValueOnly` |
| `async` | `ExecutionState`, `BaseOperationResult` |
| `attachment` | `Attachment`, `AttachmentInfo` |
| `error` | `Result`, `Message` (the error body of the API) |
| `description` | `ServiceDescription` |
| `serialization` | `SerializationFormat` |

The client-side types stay in `org.eclipse.slm.aas.clients.core.`: the exceptions (`error.AasClientException` and its subclasses), `profile.ActiveProfiles`, `ProfileSelection`, `DetectionFallback`, `ProfileDetectionException` and `OperationNotSupportedByProfileException`, `async.AsyncHandle`, `AsyncStatus`, `BulkResult` and `AsyncTimeoutException`, and the packages `auth`, `client`, `http` and `spring`.

## Dependencies

Import the BOM `aas.bom` and declare the client modules without versions:

```xml
<dependencyManagement>
    <dependencies>
        <!-- First: the BOM must come before spring-cloud-dependencies -->
        <dependency>
            <groupId>org.eclipse.slm</groupId>
            <artifactId>aas.bom</artifactId>
            <version>1.1.0</version>
            <type>pom</type>
            <scope>import</scope>
        </dependency>
        <dependency>
            <groupId>org.springframework.cloud</groupId>
            <artifactId>spring-cloud-dependencies</artifactId>
            <version>2026.0.0</version>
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

The BOM manages:

- `aas.core`, the ten client modules, the three server modules (`aas.server.core`, `aas.server.spring`, `aas.server.remote`), `aas.model` and `aas.submodel-templates`;
- Feign 13.19 (`feign-core`, `feign-jackson3`, `feign-slf4j`, `feign-hc5`, `feign-form`);
- Apache HttpClient 5 (`httpclient5` 5.6.5, `httpcore5` and `httpcore5-h2` 5.4.4); the clients need 5.4 or later;
- AAS4J 3.0.1 (`aas4j-model`, `aas4j-dataformat-core`, `aas4j-dataformat-json`).

It does not manage Spring, Jackson or SLF4J; your Spring Boot BOM does. The SDK uses Jackson 3 (`tools.jackson`), the default of Spring Boot 4.
The BOM has no parent, so importing it imports nothing else.

**Import order.** When two imported BOMs manage the same artifact, Maven takes the first one.
`spring-cloud-dependencies` manages Feign 13.17 through `feign-bom`.
Import `aas.bom` before it, otherwise you get Feign 13.17.
Versions in your own `<dependencyManagement>` always win over imported BOMs; if you manage Feign or AAS4J yourself, use the versions above.
The build of this repository checks the order with a consumer project (`aas.bom/src/it/`).

**Optional dependencies.** `JwtAuthenticationTokenAuthRequestInterceptor` needs `spring-security-oauth2-resource-server` and `spring-security-oauth2-jose` on the classpath.
The factories need `spring-context`; the discovery lookup needs `spring-cloud-commons`.
Both come with `aas.clients.core`.

## Quick start: plain Java

Every client has a builder.
The base URL is the root of the API, including a path prefix such as `/api/v3.0` if the server has one.
Identifiers are always passed raw; the client Base64URL-encodes them.

```java
import org.eclipse.digitaltwin.aas4j.v3.model.Submodel;
import org.eclipse.slm.aas.clients.core.auth.BearerTokenAuthRequestInterceptor;
import org.eclipse.slm.aas.clients.submodelrepository.SubmodelRepositoryClient;

import java.time.Duration;

var repository = SubmodelRepositoryClient.builder("http://localhost:8081")
        .auth(new BearerTokenAuthRequestInterceptor(token))
        .readTimeout(Duration.ofSeconds(30))
        .build();

Submodel submodel = repository.getSubmodel("https://example.com/ids/sm/4711");
repository.streamAllSubmodels()
        .forEach(sm -> System.out.println(sm.getIdShort()));
```

The other clients work the same way:

```java
var registry = AasRegistryClient.builder("http://localhost:8082").build();
var descriptor = registry.getShellDescriptor("https://example.com/ids/aas/1");

var discovery = AasDiscoveryClient.builder("http://localhost:8084").build();
List<String> shellIds = discovery
        .streamAllShellIdsByAssetIds(List.of(new DefaultSpecificAssetId.Builder()
                .name("globalAssetId").value("https://example.com/ids/asset/1").build()))
        .toList();
```

Builder options, shared by all clients:

| Option | Default | Meaning |
|---|---|---|
| `auth(AuthRequestInterceptor)` | none | sets the `Authorization` header of every request |
| `connectTimeout(Duration)` | 10 s | TCP connect timeout |
| `readTimeout(Duration)` | 60 s | socket read timeout |
| `disableSslCertificateValidation()` | off | accepts every certificate and host name; development only |
| `apiVersion(ApiVersion)` | derived from the profiles, else `V3_2` | see [API versions](#api-versions) |
| `profile(...)`, `detectProfile()`, `detectProfile(DetectionFallback)`, `allowAllOperations()` | `allowAllOperations()` | see [Profiles](#profiles) |

`AasxFileClient.Builder` adds `base64UrlEncodedFormFields()` (see [BaSyx milestone-15](#basyx-milestone-15)).

`build()` sends no request, unless `detectProfile()` is set; then it calls `GET /description` once.
Clients are immutable and thread-safe.
They share two pooled HttpClient 5 instances, so creating many clients is cheap.

### Authentication

The interceptors live in `org.eclipse.slm.aas.clients.core.auth`:

| Class | Header |
|---|---|
| `BearerTokenAuthRequestInterceptor(token)` | `Bearer <token>` |
| `BasicAuthRequestInterceptor(user, password)` | `Basic <base64>` |
| `ApiKeyAuthRequestInterceptor(key)` | `<key>` |
| `JwtAuthenticationTokenAuthRequestInterceptor(jwtAuthenticationToken)` | `Bearer <token value>` of a Spring Security `JwtAuthenticationToken` |
| `OAuth2AuthRequestInterceptor(tokenUrl, clientId, clientSecret)` | `Bearer <token>` from the client credentials grant; fetched on first use, renewed when expired |

Write your own by extending `AuthRequestInterceptor` and implementing `getAuthorizationHeaderValue()`.

## Quick start: Spring

Each module has a `@Component` factory in the client's package.
Let Spring scan the package `org.eclipse.slm.aas.clients`, or import the factories you need:

```java
@SpringBootApplication
@ComponentScan(basePackages = {"com.example.myapp", "org.eclipse.slm.aas.clients"})
public class MyApplication {
}
```

```java
@Configuration
@Import({SubmodelRepositoryClientFactory.class, AasRegistryClientFactory.class})
class AasClientsConfiguration {
}
```

Configure the URLs (see the table in [Modules](#modules)):

```yaml
aas:
  submodel-repository:
    url: http://localhost:8081
  aas-registry:
    url: http://localhost:8082
```

Inject the factory and ask it for a client:

```java
@Service
class NameplateService {

    private final SubmodelRepositoryClientFactory factory;

    NameplateService(SubmodelRepositoryClientFactory factory) {
        this.factory = factory;
    }

    Submodel nameplate(String submodelId, JwtAuthenticationToken token) {
        var client = factory.getClient(new JwtAuthenticationTokenAuthRequestInterceptor(token));
        return client.getSubmodel(submodelId);
    }
}
```

Factory methods:

- `getClient()`: a client without authentication.
- `getClient(AuthRequestInterceptor)`: a client with authentication.
- `clientBuilder()`: the builder with the resolved URL, for profiles, timeouts or the API version.

**URL resolution.** The factory resolves the URL on every `getClient()` call:

1. If a Spring Cloud `DiscoveryClient` bean exists, it asks for the service id of the table above and takes the first instance (no load balancing). The URL is the instance URI plus its metadata entry `path`, if present (a missing leading `/` is added).
2. Otherwise, or if discovery finds no instance, it uses the property.
3. If the discovery client throws, the property is used when it is set; otherwise the exception propagates.
4. Without a discovery instance and without the property, `getClient()` throws `IllegalStateException`.

The properties are optional: a missing property fails only when a client is requested.

## API versions

`ApiVersion` has the constants `V3_0`, `V3_1` and `V3_2`.
Each client has one API for all versions; the version decides the wire format and which operations exist.

- `apiVersion(V3_1)` fixes the version.
- Without it, the version comes from the profiles (explicit or detected).
- Without both, the client uses the latest version, `V3_2`.

An operation that does not exist in the active version (for example `$recent-changes` before V3.2) throws `OperationNotSupportedByProfileException` before any request.
`client.apiVersion()` returns the active version.

The version matters for ValueOnly payloads (V3.0 writes some structures differently), for the AASX media type of `/serialization` and for the operations available.
If you talk to an older server, set its version, or use `detectProfile()`.

## Profiles

Every service defines profiles (service specification profiles, SSP), for example "Full" and "Read".
Each service has a profile enum (`SubmodelRepositoryProfile.SSP_002_V3_1`, `AasRegistryProfile.SSP_001_V3_0`, ...) and an operation enum (`SubmodelRepositoryOperation.POST_SUBMODEL`, ...), all in `org.eclipse.slm.aas.core.profile`.

| Selection | Builder call | Behaviour |
|---|---|---|
| none (default) | `allowAllOperations()` | every operation is sent; the server decides |
| explicit | `profile(SubmodelRepositoryProfile.SSP_002_V3_1)` | only the operations of the given profiles; all profiles must have the same version |
| detect | `detectProfile()` | `GET /description` on `build()`; the operations of all reported profiles of the highest known version |

With a restriction, every method checks its operation first and throws `OperationNotSupportedByProfileException` without sending a request.
`client.supports(operation)` and `client.activeProfiles()` show the state.

The Concept Description Repository client is the one exception: the IDTA defines no read profile for that service, so a server that serves only concept descriptions announces no profile at all (and an explicit `apiVersion` is needed there, or the server announces other profiles).
If `/description` lists no Concept Description Repository profile but profiles of other services, and all of those profiles have the same API version, that client's detection takes that version and leaves the client unrestricted for it, without a warning and also with `DetectionFallback.FAIL`.
A configured `apiVersion` must then equal that version.
If the other profiles disagree on the version, detection behaves as below.
All other clients never take a version from other services' profiles: if their own service is not announced, the fallback applies (`FAIL` throws).

Detection falls back when `/description` fails, is missing or reports no known profile (for the Concept Description Repository client: and no single API version can be taken from profiles of other services).
The default fallback `DetectionFallback.ALLOW_ALL_WITH_WARNING` logs a warning and allows everything; `detectProfile(DetectionFallback.FAIL)` throws `ProfileDetectionException` instead.

## Errors

HTTP errors become exceptions of `org.eclipse.slm.aas.clients.core.error`:

| Status | Exception |
|---|---|
| 400 | `BadRequestException` |
| 401 | `UnauthorizedException` |
| 403 | `ForbiddenException` |
| 404 | `NotFoundException`, or a resource-specific subclass |
| 409 | `ConflictException` |
| 501 | `NotImplementedException` |
| other 5xx | `ServerErrorException` |
| others | `AasClientException` |

All extend `AasClientException` (a `RuntimeException`) with `getStatus()`, `getHttpMethod()`, `getRequestUrl()`, `getMessages()` (the `Result` messages of the body) and `getResponseBody()`.
Transport errors (connection refused, timeout) are Feign's `RetryableException`.

Resource-specific 404 exceptions carry the id:
`SubmodelNotFoundException`, `ShellNotFoundException`, `SubmodelDescriptorNotFoundException`, `ShellDescriptorNotFoundException`, `ShellSubmodelDescriptorNotFoundException`, `AssetLinksNotFoundException`, `SubmodelElementNotFoundException` (with the idShort path), `ConceptDescriptionNotFoundException`, `PackageNotFoundException`.

Method naming:

- `getX(id)` returns the resource or throws.
- `findX(id)` returns `Optional.empty()` on 404 and throws for every other error.
- `upsertX(x)` sends POST and, on 409, PUT. It works with servers that do not create on PUT.
- `postX`, `putX`, `deleteX` map one-to-one to the API.

Nothing is logged and swallowed: a method either returns its result or throws.

## Paging and streams

List endpoints return a `Page<T>` with `items()` and `nextCursor()`.
`PageRequest.of(100)` sets the page size, `withCursor(cursor)` the cursor, `PageRequest.unpaged()` leaves both to the server.

```java
Page<SubmodelDescriptor> page = registry.getAllSubmodelDescriptors(PageRequest.of(100));
while (page.hasNext()) {
    page = registry.getAllSubmodelDescriptors(PageRequest.of(100).withCursor(page.nextCursor().orElseThrow()));
}

List<SubmodelDescriptor> all = registry.streamAllSubmodelDescriptors().toList();
```

`streamAllX()` fetches the pages lazily while the stream is consumed.
A server that repeats a cursor ends the stream with `IllegalStateException`.

## Repositories, services and nested access

A repository client implements the repository's own endpoints (list, create, delete, query, ...).
Everything below one submodel or shell is the Submodel Service or AAS Service API, reached through a bound client:

```java
SubmodelServiceClient submodel = repository.submodel("https://example.com/ids/sm/4711");
SubmodelElement serial = submodel.getSubmodelElement("SerialNumber");
submodel.putSubmodelElement("SerialNumber", serial);

AasServiceClient shell = shellRepository.shell("https://example.com/ids/aas/1");
shell.postSubmodelReference(reference);
SubmodelServiceClient nested = shell.submodel("https://example.com/ids/sm/4711");
```

Bound clients send no request on creation and share the configuration of their parent.

**From a descriptor.** `SubmodelEndpoints` and `AasEndpoints` create a bound client from a registry descriptor or an endpoint URL.
They accept the four submodel endpoint forms (`.../submodel`, `.../submodels/{id}`, `.../aas/submodels/{id}`, `.../shells/{id}/submodels/{id}`) and the two shell forms (`.../aas`, `.../shells/{id}`):

```java
SubmodelDescriptor descriptor = submodelRegistry.getSubmodelDescriptor(submodelId);
SubmodelServiceClient client = SubmodelEndpoints.forDescriptor(descriptor, auth);
```

The client sends `auth` to the host of the descriptor.
Use descriptors from registries you trust only.

## Representations and modifiers

Each representation has its own method:

| Method | Endpoint | Result |
|---|---|---|
| `getSubmodel()` | `/submodel` | `Submodel` |
| `getSubmodelMetadata()` | `/$metadata` | `Submodel` without elements |
| `getSubmodelValue()` | `/$value` | `ValueOnly` |
| `getSubmodelReference()` | `/$reference` | `Reference` |
| `getSubmodelPath()` | `/$path` | `List<String>` |

The same exists for elements (`getSubmodelElement...(idShortPath)`) and for `patch...`.
Overloads with `Modifiers` set `level` and `extent`, for example `Modifiers.of(Modifiers.Level.CORE)`.
A modifier that the specification does not allow for an endpoint throws `IllegalArgumentException` before the request.

idShort paths look like `Coll.List[0].Prop`.
They are validated before the request; `/`, `%`, `?`, `#`, whitespace and non-ASCII characters are rejected.

## ValueOnly

ValueOnly (the "Value" format of IDTA-01001/01002) is handled in `aas.core`, because AAS4J has no support for it.

**Generic:** `ValueOnly` wraps a JSON tree of `ValueNode`s and navigates by idShort path.

```java
ValueOnly value = submodel.getSubmodelValue();
String serialNumber = value.get("SerialNumber").asText();
int maxTemperature = value.get("TechnicalData.MaxTemperature").asInt();
```

Numbers stay exact (`BigDecimal`).
The numeric and boolean accessors also parse text, because some servers send every value as a string.

**Typed:** `ValueOnlyMapper` converts between AAS4J elements and ValueOnly.

```java
ValueOnlyMapper mapper = submodel.valueOnlyMapper();   // for the client's API version
Submodel reference = submodel.getSubmodel();            // the full element structure
Submodel current = mapper.applyValues(reference, submodel.getSubmodelValue());

var maxTemperature = (Property) submodel.getSubmodelElement("TechnicalData.MaxTemperature");
maxTemperature.setValue("90");
submodel.patchSubmodelElementValue("TechnicalData.MaxTemperature", mapper.toValueOnly(maxTemperature));
```

`applyValues` needs a reference with the full element structure (a normal GET or a template) and returns a deep copy; it never changes the reference.
Errors are `ValueOnlyMappingException` with the idShort path of the problem.
The JSON alone is ambiguous (`{"min":1,"max":2}` may be a `Range` or a collection), which is why the mapper needs the reference model.

## Operations

```java
OperationResult result = submodel.invokeOperation("Start", new DefaultOperationRequest.Builder()
        .inputArguments(List.of(new DefaultOperationVariable.Builder().value(speed).build()))
        .clientTimeoutDuration(DatatypeFactory.newInstance().newDuration("PT30S"))
        .build());
List<OperationVariable> output = result.getOutputArguments();

OperationResultValueOnly valueResult = submodel.invokeOperationValueOnly("Start",
        OperationRequestValueOnly.of(ValueOnly.parse("{\"Speed\": 1200}"), Duration.ofSeconds(30)));
```

A failed execution is reported in the result (`executionState`, `success`), not thrown.

## Asynchronous requests

Bulk requests of the registries, asynchronous operation invocation and asynchronous AASX uploads return an `AsyncHandle`.
Poll the status, or wait for the result:

```java
AsyncHandle handle = submodel.invokeOperationAsync("Calibrate", request);
OperationResult result = submodel.awaitOperationResult("Calibrate", handle,
        Duration.ofMinutes(2), Duration.ofSeconds(1));

AsyncHandle bulk = registry.postSubmodelDescriptorsBulk(descriptors);
BulkResult bulkResult = registry.awaitBulkResult(bulk, Duration.ofMinutes(1), Duration.ofMillis(500));
```

`getOperationStatus` / `getBulkStatus` / `getPackageUploadStatus` return `AsyncStatus.Running` or `AsyncStatus.Finished`.
`await...` throws `AsyncTimeoutException` when the timeout passes.
A rolled-back bulk request is reported in `BulkResult.success()`, not thrown.
From V3.1.2 on, servers require `clientTimeoutDuration` for asynchronous invocation.

## Attachments, downloads and streaming

`Attachment` holds content, content type and an optional file name.
It is used for File element attachments, shell thumbnails, `/serialization` and AASX packages.

```java
submodel.putAttachment("Documents.Manual", Attachment.of(pdfBytes, "application/pdf", "manual.pdf"));
Attachment manual = submodel.getAttachment("Documents.Manual");

Attachment aasx = repository.generateSerialization(List.of(), List.of(submodelId), false, SerializationFormat.AASX);
```

Uploads need a file name (`IllegalArgumentException` without one).
Download file names come from `X-FileName` or `Content-Disposition` and are sanitized (no directories, no control characters).

`Attachment` keeps the content in memory.
For large AASX packages use the streaming downloads of `AasxFileClient`:

```java
AttachmentInfo info = aasxFiles.downloadPackage(packageId, Path.of("/tmp/package.aasx"));
AttachmentInfo info2 = aasxFiles.downloadPackage(packageId, outputStream);
```

They copy the body without buffering and always release the connection.
The `Path` variant writes a temporary file next to the target and moves it into place only when the download is complete, so a failed download leaves an existing file untouched.
Uploads stay in memory, because Feign buffers request bodies.

## Query

V3.1 servers support the AAS Query Language on `POST /query/...`.
`AasQuery` wraps the JSON; results are `QueryPage<T>` with `items()` or, for `$select: "id"`, `identifiers()`.

```java
QueryPage<Submodel> result = repository.querySubmodels(
        AasQuery.parse("{\"$condition\": {\"$eq\": [{\"$field\": \"$sm#idShort\"}, {\"$strVal\": \"Nameplate\"}]}}"),
        PageRequest.of(50));
```

## HTTP transport

All clients use Apache HttpClient 5 through `feign-hc5`.

- **Retries.** Feign never retries. HttpClient retries an idempotent request (GET, HEAD, PUT, DELETE) once after an I/O error such as a stale keep-alive connection. POST and PATCH are never retried; no request is retried because of a response such as 503.
- **Redirects.** Followed, except cross-host redirects of requests with `Authorization`; `http` to `https` is followed; POST becomes GET on 301/302, 307/308 keep the method.
- **Encoding.** `/` in query values is sent as `%2F`.
- **Pool.** 50 connections per host, 200 in total; waiting for a connection and TLS handshakes are limited to 30 s.
- **Proxies and TLS.** System properties (`https.proxyHost`, `javax.net.ssl.trustStore`, ...) apply.

**Known limitation: host names must be valid RFC 1123 names.**
HttpClient 5 cannot send requests to host names with underscores (`my_service`).
A base URL with such a host fails on the first request (`NullPointerException: Host name`); `SubmodelEndpoints` and `AasEndpoints` reject such endpoint URLs immediately with `IllegalArgumentException`.
In Docker Compose, use service names or network aliases with hyphens.

## BaSyx milestone-15

The clients follow the specification.
Eclipse BaSyx `2.0.0-milestone-15` deviates in places; these opt-ins make the clients work with it:

| Situation | Opt-in |
|---|---|
| AASX File Server rejects plain form fields | `AasxFileClient.builder(url).base64UrlEncodedFormFields()`, or the property `aas.aasx-file.base64-url-encoded-form-fields=true` |
| `PATCH .../$value` accepts only string property values | `ValueOnlyMapper.forVersion(ApiVersion.V3_0).withPropertyValuesAsStrings(true)` |
| `PATCH .../$value` expects the old annotation key `annotation` | `.withLegacyAnnotationKey(true)` on the mapper |
| servers report V3.0 profiles | `apiVersion(ApiVersion.V3_0)` or `detectProfile()` |

Known deviations (no opt-in; the client cannot work around them):

- `/description` of the standalone submodel service is empty; `detectProfile()` falls back.
- `GET /submodels/{id}/$value` answers 500 for submodels with an Operation or Capability; Blob values are not Base64.
- `PATCH` of submodels and elements, `$reference`, `$path`, element `$metadata`, `invoke/$value` and asynchronous invocation answer 404 or 405.
- Operation invocation works only with the qualifier `invocationDelegation` and an allow-listed target host.
- `GET /submodels` ignores `idShort`, `level` and `extent`; `GET /shells` combines several asset ids with AND.
- Query, `$signed`, `$history` and `$recent-changes` are missing (404 or 400).
- The nested superpath `/shells/{id}/submodels/{id}` answers 404.
- Discovery implements only `GET /lookup/shells` (not `POST /lookup/shellsByAssetLink`).
- The concept description repository reports `ConceptDescriptionServiceSpecification` as its profile name (the client accepts it) and allows one filter criterion per request.

Details per service are in the design specification, `docs/superpowers/specs/2026-12-03-aas-clients-redesign-design.md`, sections 3.7 and 3.10 to 3.13.
