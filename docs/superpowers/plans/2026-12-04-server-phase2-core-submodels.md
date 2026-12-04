# Server Redesign Phase 2: Server Core and Submodel Repository (read) — Implementation Plan, Part A

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

This plan has two files. **Part A** (this file) has the context, the decisions, the route table and Tasks 1 – 9 (`aas.core` envelope and the plain-Java `aas.server.core`). **Part B** (`2026-12-04-server-phase2-core-submodels-part-b.md`) has Tasks 10 – 14 (`aas.server.spring`, contract and BaSyx tests, BOM, spec and final verification). Execute Part A first. Every task names all files it touches and shows their complete content.

**Goal:** Add the server foundation: the modules `aas.server.core` (plain Java, no Spring) and `aas.server.spring` (Spring Web MVC adapter with auto-configuration) under a new aggregator `aas.server`. An application registers `AasEndpoint` beans with `SubmodelProvider`s and gets a Submodel Repository that serves the read profile SSP-002 of AAS Part 2 V3.0, V3.1 or V3.2: all GET routes with `$metadata`, `$value`, `$reference`, `$path`, `level`/`extent`, paging, `/description` and a JSON `/serialization`, specification error bodies, base-path variables, caller propagation and URL building. Writes, operations and attachments answer 501 until phase 4.

**Architecture:** The core owns all HTTP semantics. An adapter hands it a framework-neutral `AasRequest` (method, raw path, raw query, headers, base URL, principal, bearer token, body supplier) and writes back the `AasResponse` (status, headers, body writer). The core decodes path segments and query, parses the route, validates modifiers, resolves the provider, derives views (`level`, `extent`, `$metadata`, references, paths, ValueOnly) on copies, serialises with its own AAS4J mapper and maps every exception to a `Result`. `aas.server.spring` contributes one `RouterFunction` bean that matches only the API roots below each endpoint's base path and streams the core's response.

**Tech Stack:** Java 21, Maven, aas4j 2.0.2 (`aas4j-dataformat-json`, through `aas.core`), Jackson 2 (version from the Spring Boot 4.2.0 BOM), SLF4J; Spring Framework 7.1.0 / Spring Boot 4.2.0 / Spring Security 7.2.0 (Tomcat 11.0.27) for the adapter; JUnit 5, AssertJ, Testcontainers 1.21.4 with BaSyx `2.0.0-milestone-15` (`aas.test`) for the tests.

**Spec:** `docs/superpowers/specs/2026-12-04-aas-server-redesign-design.md` (§2, §3.1 – §3.7, §4, §5 phase 2). Background: `docs/superpowers/specs/2026-12-03-aas-clients-redesign-design.md` (§3.6 – §3.8 modifiers, the BaSyx m15 deviations, §3.14 profiles). Previous phase: `docs/superpowers/plans/2026-12-04-server-phase1-aas-core.md`.

---

## Context for the engineer

### Repository and conventions

- Repo root: `/home/operation/Development/aas-sdk`. Multi-module Maven build; root `pom.xml` (groupId `org.eclipse.slm`, artifactId `aas`, version `1.1.0-SNAPSHOT`). Modules today: `aas.core`, `aas.clients` (parent `aas.clients.parent`), `aas.model`, `aas.repositories`, `aas.test`, `aas.bom`. Java packages of this phase: `org.eclipse.slm.aas.server.core.*` and `org.eclipse.slm.aas.server.spring`.
- Work on a new branch `feature/server-phase2-core-submodels`, created from the branch that contains this plan (`git switch -c feature/server-phase2-core-submodels`). Stay on it.
- **Commit messages must not contain any AI or co-author attribution** (no `Co-Authored-By`, no `Claude-Session`, no "Generated with", no session links). This applies to every commit of this plan, whatever a tool suggests, and must be repeated to any subagent that commits.
- The working tree may contain untracked files that are not part of this work: `.claude/` and `docs/superpowers/plans/2026-09-17-aas-operation-invoke.md`. Never commit them. Stage with explicit paths; never `git add -A` or `git add .`.
- **Maven.** Every run needs `-Dgpg.skip=true`. Do not run `mvn install`. `~/.m2` contains stale `org.eclipse.slm:aas.clients.*:1.1.0-SNAPSHOT` jars: never build a module with `-pl` unless `-am` is given as well, so that every upstream module (including the test-scoped clients of `aas.server.spring`) comes from the reactor. The task commands below use `-pl … -am` and restrict the tests to the server packages with `-Dtest=…` (the upstream modules compile but run no tests); Task 14 runs the full build. A full `mvn clean verify -Dgpg.skip=true` takes about 4 minutes and needs Docker.
- Commit style: `feat(core): …`, `feat(server): …`, `test(server): …`, `build(bom): …`, `docs: …`.
- Code style as in `aas.core` and the clients: 4 spaces, lines ≤ 120 characters, `var` where the type is obvious, records for value types, javadoc on every public type of the SPI (`provider`, `endpoint`, `error`, `http`, `handler.AasEndpointHandler`, the Spring classes). Types that are public only because another package of the core needs them say so in their javadoc ("**Internal:** used by the server core; not part of the public API").

### Verified facts (checked 2026-12-04)

**Baseline** (`main` = `a64c89b`, `mvn clean verify -Dgpg.skip=true`): BUILD SUCCESS, Tests run 958, skipped 1. Per module: `aas.core` 354, `aas.clients.core` 171, `aas.clients.aasx-file` 40, `aas.clients.concept-description-repository` 37, `aas.clients.discovery` 38, `aas.clients.shell-registry` 79, `aas.clients.submodel-registry` 47, `aas.clients.submodel-service` 76, `aas.clients.shell-service` 34, `aas.clients.submodel-repository` 38, `aas.clients.shell-repository` 30, `aas.model` 1, `aas.repositories` 12, `aas.test` 1 (skipped); BOM consumer check: Passed 1.

**Dry run of this plan.** Every file of Tasks 1 – 13 was written exactly as shown here into a throwaway worktree of `a64c89b` and built: `mvn clean verify -Dgpg.skip=true` gave BUILD SUCCESS, Tests run 1108, skipped 1 (`aas.core` 357, `aas.server.core` 100, `aas.server.spring` 47, all other modules as in the baseline), BOM consumer check Passed 1, in 3:59 min. On the final tree, the test commands of Task 2, Step 8 (100 tests) and Task 10, Step 6 (47 tests, 22 s with a cached BaSyx image), whose form every other task reuses, and both commands of Task 13 (fails without, passes with the BOM entries) were run as written. The intermediate states between tasks were not built one by one; the package dependency order of the tasks was checked import by import (`http`, `json`, `error` → `provider` → `endpoint` → `model` → `routing` → `description` → `handler`).

**The reference specifications** (SwaggerHub `Plattform_i40` `SubmodelRepositoryServiceSpecification` V3.0.4, V3.1.3 and V3.2.0, profile SSP-002; the V3.2.0 SSP-001 variant answers 422 on SwaggerHub, SSP-002 was used):

- SSP-002 has the same 22 GET operations in all three versions, plus `GET /description` and `GET /serialization` (`GenerateSerializationByIds`). `SubmodelRepositoryProfile.of(version, "SSP-002")` in `aas.core` lists exactly these operations (with the `/attachment` GET of the submodel service, see risks).
- Allowed modifiers, identical in all versions:

  | Representation | `level` | `extent` |
  |---|---|---|
  | normal, `$value` | `deep`, `core` | `withBlobValue`, `withoutBlobValue` |
  | `$metadata` | – | – |
  | `$reference` of a list (`/submodels/$reference`, `/submodel-elements/$reference`) | `core` only | – |
  | `$reference` of one submodel or element | – | – |
  | `$path` | `deep`, `core` | – |

  `ModifierChecks.check(modifiers, endpoint, allowedLevels, extentAllowed)` in `aas.core` implements this check; `ModifierRules` (Task 5) feeds it per route.
- Paging: `limit` is an integer ≥ 1, `cursor` an opaque string; both optional. The response is `{"paging_metadata": {"cursor"?}, "result": [...]}`.
- `$value` of the element list is `GetSubmodelElementsValueResult` whose `result` is an **object** (idShort → value). `$value` of the submodel list is `GetSubmodelsValueResult`, whose schema says `result` is a single `SubmodelValue` object; that is a specification defect. The server sends an **array** of submodel values; the SDK client reads both shapes.
- `$path` of a list is a `PagedResult` of strings; `$path` of one submodel or element is a plain JSON array of strings.
- The `$metadata` exclusion table (which attributes a metadata view omits) is the same in all versions; `Views` (Task 4) implements it.
- V3.2 marks the query parameter `date` (submodel history) as *required* on `GET /submodels/{id}` and `GET /submodels/{id}/$value`; it is a defect (the 3.0/3.1 operations have no such parameter and clients do not send it).
- `/serialization` media types: V3.0/V3.1 `application/asset-administration-shell-package+xml`, `application/json`, `application/xml`; V3.2 `application/aas+zip`, `application/json`, `application/xml`.
- `GET …/attachment` answers `application/octet-stream` with `Content-Disposition`.

**Spring Framework 7.1.0 / Boot 4.2.0 / Security 7.2.0** (probed with throwaway Boot apps, Tomcat 11.0.27):

- A `RouterFunction` bean wins over `@RequestMapping` controllers: `RouterFunctionMapping` has a higher precedence than `RequestMappingHandlerMapping`. The predicate therefore must match only the endpoint's own paths, otherwise it swallows application controllers below the same prefix.
- `ServerRequest.requestPath().pathWithinApplication().value()` is the raw (percent-encoded) path without context path, with `//` kept. `PathContainer.PathSegment.value()` is raw, `valueToMatch()` decoded and without `;` parameters.
- Tomcat rejects a raw `[` or `]` in the request line with 400 (HTML body); the SDK client sends `%5B`/`%5D`. Tomcat rejects `%2F` and `%5C` with 400 (HTML). `%24value` arrives as raw `%24value` and decodes to `$value`. Segments such as `Prop.` or `a.json` are not truncated (no suffix pattern matching). Query parameters arrive undecoded in `getQueryString()`.
- With Spring Security on the classpath, `StrictHttpFirewall` rejects `%2E`, `%25`, `;`, `//` and `..` with 400 before any handler runs.
- `ServerRequest.principal()` returns the authenticated `Authentication` (empty for the anonymous token). In the handler thread `SecurityContextHolder` holds the `JwtAuthenticationToken`. `JwtAuthenticationToken` extends `AbstractOAuth2TokenAuthenticationToken<Jwt>`, which also covers opaque-token `BearerTokenAuthentication`; `getToken().getTokenValue()` is the raw token.
- With `server.forward-headers-strategy=framework`, `X-Forwarded-Proto/Host/Port` are applied to `getScheme()/getServerName()/getServerPort()` (`https://slm.example.com:443/ctx`); `X-Forwarded-Prefix` was **not** reflected in `getContextPath()` in this setup. `getServerPort()` is explicit (80/443), so the base URL must omit default ports itself.
- Signatures: `ServerResponse.HeadersBuilder.build(WriteFunction)` with `ModelAndView write(HttpServletRequest, HttpServletResponse) throws Exception`; `RouterFunctions.route(RequestPredicate, HandlerFunction<T>)`; `RouterFunction.and(RouterFunction<T>)`.
- Class locations in Boot 4.2: `org.springframework.boot.autoconfigure.AutoConfiguration`, `…autoconfigure.condition.ConditionalOnWebApplication/ConditionalOnClass/ConditionalOnBean/ConditionalOnMissingBean`; `org.springframework.boot.webmvc.autoconfigure.WebMvcAutoConfiguration`; test: `org.springframework.boot.test.context.runner.WebApplicationContextRunner`, `org.springframework.boot.test.web.server.LocalServerPort`, `org.springframework.boot.test.context.SpringBootTest`. The starter for MVC is `spring-boot-starter-webmvc`.

**AAS4J 2.0.2** (`AasJson.create()`):

- The mapper writes with `NON_NULL`/`NON_EMPTY` semantics: null attributes and empty collections are omitted.
- `writeValueAsString(List<Submodel>)` and a `PagedResultDto<T>` written through its erased type lose `modelType` on the items. `writerFor(Submodel.class)` or a constructed parametric type (`PagedResultDto<SubmodelElement>`) keeps it. `AasServerJson` (Task 2) therefore always writes with the declared type.

**BaSyx `2.0.0-milestone-15` aas-environment** (probed with the fixture of Task 11):

- Implemented alike: submodel normal and `$metadata`, submodel and element `$value` (BaSyx writes every property value as a JSON string and adds `"specificAssetIds": []` to Entity values), element normal, element list (sorted by idShort; cursor = Base64URL of the last idShort), `/submodels?limit=1` (cursor = Base64URL of the id), `Readings%5B1%5D`.
- Not comparable: `level=core` is ignored; `$reference`, `$path` and element `$metadata` answer 404; `/submodel-elements/$value|$metadata|$path` answer 404 (the segment is parsed as an idShort); a missing element answers 404 with a bare message array instead of a `Result`; the invalid id `%%%` gets Tomcat's 400.
- `/description` lists SSP-001 … SSP-004 of the V3.0 submodel repository, among others.

### Decisions

1. **Request abstraction** (`org.eclipse.slm.aas.server.core.http`). `AasRequest(String method, String rawPath, String rawQuery, Map<String, List<String>> headers, URI baseUrl, Optional<Principal> principal, Optional<String> bearerToken, Body body)` and `AasResponse(int status, Map<String, List<String>> headers, Body body)`. The adapter passes the path and query **raw**; the core decodes segments (`PathSegments`, strict: `//`, trailing `/`, `.`/`..`, malformed escapes and invalid UTF-8 match no route), parses the query (`QueryParameters`, form decoding), decodes ids (`IdEncoder`) and idShort paths. Every adapter therefore behaves identically and the core is fully testable without a servlet container. The response body is a writer (`Body.writeTo(OutputStream)`), so phase 4 attachments can stream.
2. **Entry point.** `AasEndpointHandler(AasEndpoint)` with `boolean matches(String rawPath)` and `AasResponse handle(AasRequest)` (never throws). `matches` is true only for the base path followed by an API root this server knows (`submodels`, `description`, `serialization`, `query`), so that `GET /api/health` or `/api/shells` below the same base path stay with the application.
3. **Spring registration.** `AasServerAutoConfiguration` (`@AutoConfiguration`, servlet web applications, `RouterFunction` on the classpath) defines one bean `aasRouterFunction` when at least one `AasEndpoint` bean exists (`@ConditionalOnBean`), combining one route per endpoint in bean order (`ObjectProvider.orderedStream()`); an application bean of the same name replaces it. The predicate is `handler.matches(rawPath)`; the response is written with `ServerResponse.status(..).headers(..).build(WriteFunction)`, so Spring's message converters and the application's `ObjectMapper` are never involved. `principal` comes from `ServerRequest.principal()` (the `SecurityContext` through the servlet API, Spring Security optional); `bearerToken` from `AbstractOAuth2TokenAuthenticationToken` (JWT and opaque tokens), behind a `ClassUtils.isPresent` guard and a nested holder class, so `spring-security-oauth2-resource-server` stays optional. The base URL is `scheme://host[:port]/contextPath` with default ports omitted; `AasEndpoint.Builder.externalBaseUrl(URI)` overrides it.
4. **Cursors.** `/submodels` uses `CompositeCursor`: Base64URL (no padding) of `1:<providerIndex>:<B|N|S>:<inner>` (`B` start provider, `N` provider's native cursor, `S` SDK paging after the last id). A provider that returns a cursor pages natively and is never sliced again; one that returns none is complete and is sorted by id and paged by the SDK (spec §3.2). Element lists (`/submodel-elements`) page over the submodel's top-level elements with `OffsetCursor` = Base64URL of `e:<offset>`. Foreign or tampered cursors answer 400. **No default limit**: without `limit` the whole list is returned, as BaSyx does and as the clients' `streamAll` expects.
5. **Profile announcement.** `/description` announces exactly `https://admin-shell.io/aas/API/3/<minor>/SubmodelRepositoryServiceSpecification/SSP-002` of the endpoint's version when it has submodel providers (`ServedProfiles`). Not SSP-001 (writes missing), not SSP-004 (query missing). The client's `detectProfile()` then allows exactly the read operations.
6. **`/serialization` moves forward from phase 3** (JSON only), because it is part of SSP-002 and the clients' `generateSerialization` checks it: `submodelIds` are resolved through the providers (unknown → 404), no ids means all listable submodels, any `aasIds` → 404 (no shells before phase 3), `includeConceptDescriptions` is validated and adds nothing; an `Accept` without `application/json`, `*/*` or `application/*` (XML, AASX) → 501. Phase 3 adds shells, concept descriptions, XML and AASX.
7. **Status codes.**

   | Situation | Status | Body |
   |---|---|---|
   | Malformed Base64URL id, invalid idShort path, invalid/repeated/forbidden modifier, `limit` < 1 or not a number, foreign cursor, malformed query escape, `$value` of an `Operation`/`Capability` | 400 | `Result` |
   | Unknown path below an API root, route of a later API version, unknown submodel, element or path | 404 | `Result` |
   | Method the specification does not define for the path | 405 + `Allow` | `Result` |
   | Method the specification defines but phase 2 does not serve (writes, `invoke*`, `operation-*`, `attachment`, `$signed`, `$history`, `$recent-changes`, `/query/submodels`), V3.2 `date` parameter, non-JSON `/serialization` | 501 | `Result` |
   | Provider throws an `AasServerException` | its status (400/403/404/409/501) | `Result` with the exception message |
   | Any other exception (including a `ValueOnlyMappingException`) | 500 | `Result` with `messageType` `Exception`, text `Internal server error (correlation id <id>)` and `correlationId`; logged at ERROR with the id |

   Every `Message` has `code` = status, `messageType` `Error` (or `Exception` for 500) and an ISO-8601 `timestamp`.
8. **Views never touch provider objects.** `level`, `extent`, `$metadata` work on a deep copy (`AasServerJson.copy`, a round trip through the mapper), so providers may cache and share their model objects. `level=core` keeps the requested object and its direct children, and drops the children of those (collection/list values, entity statements, annotations); operation variables are kept. Without `extent=withBlobValue` every `Blob.value` is removed (also inside operation variables), which is also the default of the specification.
9. **`$path` lists.** `/submodels/$path` pages over submodels and returns the flattened idShort paths of the submodels on the page; `/submodel-elements/$path` pages over the top-level elements and returns the paths of each element's subtree. `$path` of a single submodel lists every element path (or only the top level with `level=core`); of an element, the element's own path first.
10. **Element access.** `$reference` of an element resolves the whole submodel (the reference needs the key type of every element on the path); every other element read uses `SubmodelProvider.getSubmodelElement`, whose default derives it from `getSubmodel`.
11. **V3.2 `date`.** `GET /submodels/{id}` and `…/$value` with `date` answer 501 on V3.2 endpoints (history is not implemented); on V3.0/V3.1 the parameter is unknown and ignored.
12. **Phase 1 review notes.** (a) `aas.core` gets the writer-side `$value` list envelope `paging.PagedValueResultDto(PagingMetadata, ValueOnly)` (Task 1); the client keeps its package-private readers. (b) The server serialises with its own mapper instance `AasServerJson` (an `AasJson.create()` copy), never with `AasJson.mapper()`, so a client-side change to the shared mapper cannot alter server output. (c) `ActiveProfiles.supports()` is **not** lifted to `aas.core`: the server only needs the list of profiles it announces (`ServedProfiles`), not a check of operations against detected profiles. (d) Phase 2 has no asynchronous operations; the rule "the server never writes `ExecutionState.UNKNOWN`" is carried to phase 4.
13. **Module dependencies.** `aas.server.core`: `aas.core`, `slf4j-api`; the enforcer bans Spring, `jakarta.servlet`, Feign and HttpClient 5 in compile/runtime scope. `aas.server.spring`: `aas.server.core`, `spring-webmvc`, `spring-boot-autoconfigure`; `jakarta.servlet-api` provided; `spring-security-oauth2-resource-server` optional. Tests: `spring-boot-starter-webmvc`, `-security`, `-oauth2-resource-server`, `aas.clients.submodel-repository`, `aas.test`, Testcontainers. Both modules are managed by `aas.bom`.

### Routes of phase 2

Paths are relative to the endpoint's base path; `{id}` is the Base64URL-encoded submodel id, `{path}` an idShort path (`A.B[2].C`, `[`/`]` percent-encoded on the wire). Status codes besides the listed success: 400, 404, 500 as in Decision 7. "Modifiers" are the allowed `level`/`extent` values; `limit` and `cursor` apply to every list.

| Method | Path | Query | Modifiers | Success | Body |
|---|---|---|---|---|---|
| GET | `/description` | – | – | 200 | `ServiceDescription` `{"profiles":[…SSP-002]}` |
| GET | `/serialization` | `aasIds`*, `submodelIds`*, `includeConceptDescriptions` | – | 200 `application/json` | AAS4J `Environment` with the submodels; 501 for XML/AASX `Accept` |
| GET | `/submodels` | `semanticId` (Base64URL), `idShort`, `limit`, `cursor` | level, extent | 200 | `PagedResult<Submodel>` |
| GET | `/submodels/$metadata` | same | – | 200 | `PagedResult<Submodel>` (metadata views) |
| GET | `/submodels/$value` | same | level, extent | 200 | `{"paging_metadata", "result": [SubmodelValue…]}` |
| GET | `/submodels/$reference` | same | level=core | 200 | `PagedResult<Reference>` (`ModelReference`, one `Submodel` key) |
| GET | `/submodels/$path` | same | level | 200 | `PagedResult<String>` |
| GET | `/submodels/{id}` | (V3.2 `date` → 501) | level, extent | 200 | `Submodel` |
| GET | `/submodels/{id}/$metadata` | – | – | 200 | `Submodel` without elements |
| GET | `/submodels/{id}/$value` | (V3.2 `date` → 501) | level, extent | 200 | `SubmodelValue` object |
| GET | `/submodels/{id}/$reference` | – | – | 200 | `Reference` |
| GET | `/submodels/{id}/$path` | – | level | 200 | `["A", "A.B", …]` |
| GET | `/submodels/{id}/submodel-elements` | `limit`, `cursor` | level, extent | 200 | `PagedResult<SubmodelElement>` |
| GET | `/submodels/{id}/submodel-elements/$metadata` | `limit`, `cursor` | – | 200 | `PagedResult<SubmodelElement>` |
| GET | `/submodels/{id}/submodel-elements/$value` | `limit`, `cursor` | level, extent | 200 | `{"paging_metadata", "result": {idShort: value…}}` |
| GET | `/submodels/{id}/submodel-elements/$reference` | `limit`, `cursor` | level=core | 200 | `PagedResult<Reference>` |
| GET | `/submodels/{id}/submodel-elements/$path` | `limit`, `cursor` | level | 200 | `PagedResult<String>` |
| GET | `/submodels/{id}/submodel-elements/{path}` | – | level, extent | 200 | `SubmodelElement` |
| GET | `/submodels/{id}/submodel-elements/{path}/$metadata` | – | – | 200 | `SubmodelElement` |
| GET | `/submodels/{id}/submodel-elements/{path}/$value` | – | level, extent | 200 | element value; 400 for `Operation`/`Capability` |
| GET | `/submodels/{id}/submodel-elements/{path}/$reference` | – | – | 200 | `Reference` (typed keys, list items by index) |
| GET | `/submodels/{id}/submodel-elements/{path}/$path` | – | level | 200 | `["path", "path.child", …]` |

\* repeated parameter, Base64URL-encoded values.

Recognised but answered with **501**: `POST /submodels`; `PUT|PATCH|DELETE /submodels/{id}`; `PATCH /submodels/{id}/$metadata|$value`; `POST /submodels/{id}/submodel-elements`; `PUT|POST|PATCH|DELETE …/submodel-elements/{path}`; `PATCH …/{path}/$metadata|$value`; `GET|PUT|DELETE …/{path}/attachment`; `POST …/{path}/invoke`, `invoke/$value`, `invoke-async`, `invoke-async/$value`; `GET …/{path}/operation-status/{handleId}`, `operation-results/{handleId}[/$value]`; V3.1+: `POST /query/submodels`; V3.2: `GET /submodels/$recent-changes`, `GET|PUT|PATCH|DELETE /submodels/{id}/$signed`, `GET /submodels/{id}/$history`. On older versions the later routes are 404. Every other method on a known path is 405 with `Allow`.

---

## File structure

```
pom.xml                                           + <module>aas.server</module>
aas.core/src/main/java/org/eclipse/slm/aas/core/paging/PagedValueResultDto.java        (Task 1)
aas.server/pom.xml                                aas.server.parent (aggregator, source + javadoc jars)
aas.server/aas.server.core/pom.xml                aas.core, slf4j-api; enforcer: no Spring/servlet/Feign/HttpClient
aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/
├── http/        AasRequest, AasResponse                                               (Task 2)
├── json/        AasServerJson                                                         (Task 2)
├── error/       AasServerException, BadRequest-, Forbidden-, NotFound-, Conflict-,
│                NotImplemented-, MethodNotAllowedException, ErrorResponses            (Task 2)
├── provider/    RequestContext, FilterParameter, SubmodelFilter, IdShortPath,
│                SubmodelProvider, TypedSubmodelProvider                               (Task 3)
├── endpoint/    ListErrorPolicy, BasePath, AasEndpoint                                (Task 4)
├── model/       ElementTree, Views, References, IdShortPaths                          (Task 5)
├── routing/     Representation, RouteKind, Route, RouteParser, ModifierRules          (Task 6)
│                CompositeCursor, OffsetCursor, SubmodelResolver, SubmodelLister       (Task 7)
├── description/ ServedProfiles                                                        (Task 8)
└── handler/     PathSegments, QueryParameters, SubmodelReads, ServiceReads,
                 AasEndpointHandler                                                    (Task 9)
aas.server/aas.server.core/src/test/java/org/eclipse/slm/aas/server/core/
├── testing/     TestSubmodels (Task 3), TestProviders (Task 4)
└── <package>/   one test class per production package (Tasks 2 – 9)
aas.server/aas.server.spring/                     (Part B: Tasks 10 – 12)
aas.bom/pom.xml, aas.bom/src/it/spring-cloud-consumer/{pom.xml,verify.groovy}         (Part B: Task 13)
docs/superpowers/specs/2026-12-04-aas-server-redesign-design.md                       (Part B: Task 14)
```

Test totals after each task (whole reactor; per task the command runs only that task's module tests):

| After task | New tests | Total (skipped 1) |
|---|---|---|
| 1 | `PagedValueResultDtoTest` 3 | 961 |
| 2 | `ErrorResponsesTest` 3, `AasServerJsonTest` 3 | 967 |
| 3 | `IdShortPathTest` 18, `SubmodelFilterTest` 2, `TypedSubmodelProviderTest` 3 | 990 |
| 4 | `BasePathTest` 12, `AasEndpointTest` 3 | 1005 |
| 5 | `ViewsTest` 5, `ReferencesAndPathsTest` 4 | 1014 |
| 6 | `RouteParserTest` 6, `ModifierRulesTest` 4 | 1024 |
| 7 | `CompositeCursorTest` 2, `SubmodelListerTest` 7 | 1033 |
| 8 | `ServedProfilesTest` 3 | 1036 |
| 9 | `RequestParsingTest` 11, `AasEndpointHandlerTest` 14 | 1061 |
| 10 | `SpringAasRequestsTest` 1, `AasServerAutoConfigurationTest` 4 | 1066 |
| 11 | `SubmodelRepositoryContractTest` 18, `HttpBehaviourTest` 6 | 1090 |
| 12 | `BasyxComparisonTest` 18 | 1108 |

Final: `aas.core` 357, `aas.server.core` 100, `aas.server.spring` 47, everything else unchanged; total 1108, skipped 1.

## Tasks

### Task 1: `$value` list envelope in `aas.core`

Review note (a) of phase 1: the server needs a writer for `{"paging_metadata": …, "result": <ValueOnly>}`. The clients' readers (`SubmodelsValueResultDto`, `SubmodelElementsValueResultDto`) stay package-private in the client modules.

**Files:**
- Create: `aas.core/src/main/java/org/eclipse/slm/aas/core/paging/PagedValueResultDto.java`
- Test: `aas.core/src/test/java/org/eclipse/slm/aas/core/paging/PagedValueResultDtoTest.java`

- [ ] **Step 1: Write the failing test**

```java
package org.eclipse.slm.aas.core.paging;

import org.eclipse.slm.aas.core.json.AasJson;
import org.eclipse.slm.aas.core.valueonly.ValueOnly;
import org.junit.jupiter.api.Test;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

class PagedValueResultDtoTest {

    @Test
    void writesTheObjectEnvelopeWithCursor() throws Exception {
        var dto = PagedValueResultDto.of(ValueOnly.parse("{\"Temp\":21.50,\"On\":true}"), Optional.of("abc"));

        assertThat(AasJson.mapper().writeValueAsString(dto))
                .isEqualTo("{\"paging_metadata\":{\"cursor\":\"abc\"},\"result\":{\"Temp\":21.50,\"On\":true}}");
    }

    @Test
    void writesEmptyPagingMetadataWithoutCursor() throws Exception {
        var dto = PagedValueResultDto.of(ValueOnly.parse("[{\"a\":1},{\"b\":2}]"), Optional.empty());

        assertThat(AasJson.mapper().writeValueAsString(dto))
                .isEqualTo("{\"paging_metadata\":{},\"result\":[{\"a\":1},{\"b\":2}]}");
    }

    @Test
    void readsWhatItWrites() throws Exception {
        var json = "{\"paging_metadata\":{\"cursor\":\"x\"},\"result\":{\"Coll\":{\"Inner\":\"v\"}}}";

        var dto = AasJson.mapper().readValue(json, PagedValueResultDto.class);

        assertThat(dto.pagingMetadata().cursor()).isEqualTo("x");
        assertThat(dto.result()).isEqualTo(ValueOnly.parse("{\"Coll\":{\"Inner\":\"v\"}}"));
    }
}
```

- [ ] **Step 2: Run it and see it fail**

```bash
mvn -B verify -Dgpg.skip=true -pl aas.core -Dtest=PagedValueResultDtoTest 2>&1 | grep -E 'ERROR.*PagedValueResultDto|BUILD'
```

Expected: `cannot find symbol … class PagedValueResultDto`, `BUILD FAILURE`. (`aas.core` has no upstream SDK module, so `-pl aas.core` alone is safe.)

- [ ] **Step 3: Implement**

```java
package org.eclipse.slm.aas.core.paging;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import org.eclipse.slm.aas.core.valueonly.ValueOnly;

import java.util.Objects;
import java.util.Optional;

/**
 * Wire format of the paged ValueOnly results {@code GetSubmodelElementsValueResult} ({@code result}: one object keyed
 * by the idShorts of the elements on the page, from V3.0.4 on) and {@code GetSubmodelsValueResult} ({@code result}:
 * a list of submodel values). Unlike {@link PagedResultDto}, {@code result} is not a list of model objects but one
 * ValueOnly tree, written exactly by the ValueOnly Jackson module of {@code AasJson}.
 *
 * <p><b>Internal:</b> used by the AAS SDK clients and server; not part of the public API and may change without notice.
 *
 * @param pagingMetadata the paging metadata; never {@code null} ({@code {}} without a cursor, as the schema requires
 *                       {@code paging_metadata})
 * @param result         the values of the page
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record PagedValueResultDto(@JsonProperty("paging_metadata") PagingMetadata pagingMetadata,
                                  @JsonProperty("result") ValueOnly result) {

    public PagedValueResultDto {
        pagingMetadata = pagingMetadata == null ? new PagingMetadata(null, null) : pagingMetadata;
        Objects.requireNonNull(result, "result");
    }

    /**
     * @param result     the values of the page
     * @param nextCursor the cursor of the next page, if there is one
     * @return the envelope
     */
    public static PagedValueResultDto of(ValueOnly result, Optional<String> nextCursor) {
        return new PagedValueResultDto(new PagingMetadata(nextCursor.orElse(null), null), result);
    }
}
```

- [ ] **Step 4: Run the module tests**

```bash
mvn -B verify -Dgpg.skip=true -pl aas.core 2>&1 | grep -E 'Tests run: [0-9]+, Failures: [0-9]+, Errors: [0-9]+, Skipped: [0-9]+$|BUILD'
```

Expected: `Tests run: 357, Failures: 0, Errors: 0, Skipped: 0`, `BUILD SUCCESS`.

- [ ] **Step 5: Commit**

```bash
git add aas.core/src/main/java/org/eclipse/slm/aas/core/paging/PagedValueResultDto.java \
        aas.core/src/test/java/org/eclipse/slm/aas/core/paging/PagedValueResultDtoTest.java
git commit -m "feat(core): Add PagedValueResultDto, the writer-side \$value list envelope"
```

### Task 2: Modules `aas.server` and `aas.server.core`; HTTP model, mapper and errors

**Files:**
- Modify: `pom.xml` (root)
- Create: `aas.server/pom.xml`, `aas.server/aas.server.core/pom.xml`
- Create in `aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/`: `http/AasRequest.java`, `http/AasResponse.java`, `json/AasServerJson.java`, `error/AasServerException.java`, `error/BadRequestException.java`, `error/ForbiddenException.java`, `error/NotFoundException.java`, `error/ConflictException.java`, `error/NotImplementedException.java`, `error/MethodNotAllowedException.java`, `error/ErrorResponses.java`
- Test: `…/src/test/java/org/eclipse/slm/aas/server/core/error/ErrorResponsesTest.java`, `…/json/AasServerJsonTest.java`

- [ ] **Step 1: Register the aggregator in the root `pom.xml`**

In the `<modules>` list, insert `<module>aas.server</module>` after `<module>aas.test</module>` (before `aas.bom`):

```xml
        <module>aas.test</module>
        <module>aas.server</module>
        <module>aas.bom</module>
```

- [ ] **Step 2: Create the POMs**

`aas.server/pom.xml` (Task 10 adds `aas.server.spring` to `<modules>`):

```xml
<?xml version="1.0" encoding="UTF-8"?>
<project xmlns="http://maven.apache.org/POM/4.0.0"
         xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance"
         xsi:schemaLocation="http://maven.apache.org/POM/4.0.0 http://maven.apache.org/xsd/maven-4.0.0.xsd">
    <modelVersion>4.0.0</modelVersion>

    <parent>
        <groupId>org.eclipse.slm</groupId>
        <artifactId>aas</artifactId>
        <version>1.1.0-SNAPSHOT</version>
        <relativePath>../pom.xml</relativePath>
    </parent>

    <artifactId>aas.server.parent</artifactId>
    <packaging>pom</packaging>

    <name>Eclipse SLM - AAS SDK - Server (parent)</name>
    <description>Aggregator and parent POM of the AAS Part 2 HTTP API server modules.</description>
    <!--
        url and scm repeat the root values, so that the server modules inherit the same paths as the other modules
        (root path + artifactId) instead of root path + aas.server.parent + artifactId.
    -->
    <url>https://github.com/eclipse-slm/aas-sdk</url>

    <scm>
        <connection>scm:git:https://github.com/eclipse-slm/aas-sdk.git</connection>
        <developerConnection>scm:git:ssh://git@github.com/eclipse-slm/aas-sdk.git</developerConnection>
        <url>https://github.com/eclipse-slm/aas-sdk</url>
        <tag>HEAD</tag>
    </scm>

    <modules>
        <module>aas.server.core</module>
    </modules>

    <!--
        Every server jar ships a sources and a javadoc jar (required by Maven Central). Both plugins skip
        pom-packaged projects, so this POM attaches nothing.
    -->
    <build>
        <plugins>
            <plugin>
                <groupId>org.apache.maven.plugins</groupId>
                <artifactId>maven-source-plugin</artifactId>
                <version>${maven.plugin.source}</version>
                <executions>
                    <execution>
                        <id>attach-sources</id>
                        <goals>
                            <goal>jar-no-fork</goal>
                        </goals>
                    </execution>
                </executions>
            </plugin>
            <plugin>
                <groupId>org.apache.maven.plugins</groupId>
                <artifactId>maven-javadoc-plugin</artifactId>
                <version>${maven.plugin.javadoc}</version>
                <configuration>
                    <doclint>none</doclint>
                    <source>${maven.compiler.source}</source>
                </configuration>
                <executions>
                    <execution>
                        <id>attach-javadocs</id>
                        <goals>
                            <goal>jar</goal>
                        </goals>
                    </execution>
                </executions>
            </plugin>
        </plugins>
    </build>
</project>
```

`aas.server/aas.server.core/pom.xml`:

```xml
<?xml version="1.0" encoding="UTF-8"?>
<project xmlns="http://maven.apache.org/POM/4.0.0"
         xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance"
         xsi:schemaLocation="http://maven.apache.org/POM/4.0.0 http://maven.apache.org/xsd/maven-4.0.0.xsd">
    <modelVersion>4.0.0</modelVersion>

    <parent>
        <groupId>org.eclipse.slm</groupId>
        <artifactId>aas.server.parent</artifactId>
        <version>1.1.0-SNAPSHOT</version>
        <relativePath>../pom.xml</relativePath>
    </parent>

    <artifactId>aas.server.core</artifactId>
    <packaging>jar</packaging>

    <name>Eclipse SLM AAS SDK Server - Core</name>
    <description>Framework-neutral core of the AAS server: provider SPI, endpoints, routing, request handling, serialisation, errors and URL building. No Spring, no servlet API.</description>

    <dependencies>
        <dependency>
            <groupId>org.eclipse.slm</groupId>
            <artifactId>aas.core</artifactId>
            <version>${project.version}</version>
        </dependency>
        <!-- Logging of list errors (SKIP_AND_LOG) and of 500s with their correlation id; version from the Spring Boot BOM -->
        <dependency>
            <groupId>org.slf4j</groupId>
            <artifactId>slf4j-api</artifactId>
        </dependency>
    </dependencies>

    <build>
        <plugins>
            <!-- aas.server.core must stay free of Spring, the servlet API and the client HTTP stack (test scope may use them) -->
            <plugin>
                <groupId>org.apache.maven.plugins</groupId>
                <artifactId>maven-enforcer-plugin</artifactId>
                <version>${maven.plugin.enforcer}</version>
                <executions>
                    <execution>
                        <id>ban-spring-and-servlet</id>
                        <phase>validate</phase>
                        <goals>
                            <goal>enforce</goal>
                        </goals>
                        <configuration>
                            <rules>
                                <bannedDependencies>
                                    <searchTransitive>true</searchTransitive>
                                    <excludes>
                                        <exclude>org.springframework:*:*:*:compile</exclude>
                                        <exclude>org.springframework:*:*:*:runtime</exclude>
                                        <exclude>org.springframework.*:*:*:*:compile</exclude>
                                        <exclude>org.springframework.*:*:*:*:runtime</exclude>
                                        <exclude>jakarta.servlet:*:*:*:compile</exclude>
                                        <exclude>jakarta.servlet:*:*:*:runtime</exclude>
                                        <exclude>io.github.openfeign:*:*:*:compile</exclude>
                                        <exclude>io.github.openfeign:*:*:*:runtime</exclude>
                                        <exclude>org.apache.httpcomponents.client5:*:*:*:compile</exclude>
                                        <exclude>org.apache.httpcomponents.client5:*:*:*:runtime</exclude>
                                    </excludes>
                                    <message>aas.server.core must not depend on Spring, the servlet API, Feign or Apache HttpClient (compile/runtime scope).</message>
                                </bannedDependencies>
                            </rules>
                        </configuration>
                    </execution>
                </executions>
            </plugin>
        </plugins>
    </build>
</project>
```

- [ ] **Step 3: Write the failing tests**

```java
package org.eclipse.slm.aas.server.core.error;

import org.eclipse.slm.aas.core.error.Result;
import org.eclipse.slm.aas.core.json.AasJson;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class ErrorResponsesTest {

    private final ErrorResponses errors = new ErrorResponses(
            Clock.fixed(Instant.parse("2026-12-04T10:15:30Z"), ZoneOffset.UTC), () -> "corr-1");

    @Test
    void domainErrorKeepsStatusAndMessage() throws Exception {
        var response = errors.of(new NotFoundException("Submodel 'urn:x' not found"));

        assertThat(response.status()).isEqualTo(404);
        assertThat(response.header("Content-Type")).contains("application/json");
        var result = AasJson.mapper().readValue(response.bodyBytes(), Result.class);
        assertThat(result.messages()).singleElement().satisfies(m -> {
            assertThat(m.code()).isEqualTo("404");
            assertThat(m.messageType()).isEqualTo("Error");
            assertThat(m.text()).isEqualTo("Submodel 'urn:x' not found");
            assertThat(m.correlationId()).isNull();
            assertThat(m.timestamp()).isEqualTo("2026-12-04T10:15:30Z");
        });
    }

    @Test
    void methodNotAllowedCarriesAllowHeader() {
        var response = errors.of(new MethodNotAllowedException("DELETE", List.of("GET", "POST")));

        assertThat(response.status()).isEqualTo(405);
        assertThat(response.header("Allow")).contains("GET, POST");
    }

    @Test
    void unexpectedErrorHidesInternalsAndCarriesCorrelationId() throws Exception {
        var response = errors.internalError(new IllegalStateException("database password is hunter2"));

        assertThat(response.status()).isEqualTo(500);
        var body = new String(response.bodyBytes(), java.nio.charset.StandardCharsets.UTF_8);
        assertThat(body).doesNotContain("hunter2").doesNotContain("IllegalStateException");
        var message = AasJson.mapper().readValue(body, Result.class).messages().getFirst();
        assertThat(message.messageType()).isEqualTo("Exception");
        assertThat(message.correlationId()).isEqualTo("corr-1");
        assertThat(message.text()).contains("corr-1");
    }
}
```

```java
package org.eclipse.slm.aas.server.core.json;

import org.eclipse.digitaltwin.aas4j.v3.model.DataTypeDefXsd;
import org.eclipse.digitaltwin.aas4j.v3.model.Submodel;
import org.eclipse.digitaltwin.aas4j.v3.model.SubmodelElement;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultProperty;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultSubmodel;
import org.eclipse.slm.aas.core.valueonly.ValueOnly;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

class AasServerJsonTest {

    private final AasServerJson json = AasServerJson.shared();
    private final SubmodelElement property = new DefaultProperty.Builder().idShort("P").valueType(DataTypeDefXsd.INT)
            .value("1").build();

    private static String text(byte[] bytes) {
        return new String(bytes, StandardCharsets.UTF_8);
    }

    @Test
    void listsAndPagesKeepModelType() {
        assertThat(text(json.writeList(List.of(property), SubmodelElement.class)))
                .isEqualTo("[{\"modelType\":\"Property\",\"value\":\"1\",\"valueType\":\"xs:int\",\"idShort\":\"P\"}]");
        assertThat(text(json.writePage(List.of(property), Optional.of("c1"), SubmodelElement.class)))
                .startsWith("{\"paging_metadata\":{\"cursor\":\"c1\"},\"result\":[{\"modelType\":\"Property\"");
        assertThat(text(json.writePage(List.of("A", "B"), Optional.empty(), String.class)))
                .isEqualTo("{\"paging_metadata\":{},\"result\":[\"A\",\"B\"]}");
    }

    @Test
    void valuePagesWrapTheValueOnlyResult() {
        var value = ValueOnly.parse("{\"P\":1}");

        assertThat(text(json.writeValuePage(value, Optional.empty())))
                .isEqualTo("{\"paging_metadata\":{},\"result\":{\"P\":1}}");
        assertThat(text(json.writeValue(value))).isEqualTo("{\"P\":1}");
    }

    @Test
    void copyIsDeep() {
        Submodel submodel = new DefaultSubmodel.Builder().id("urn:x").submodelElements(property).build();

        var copy = json.copy(submodel, Submodel.class);
        copy.getSubmodelElements().clear();

        assertThat(copy).isNotSameAs(submodel);
        assertThat(submodel.getSubmodelElements()).hasSize(1);
    }
}
```

- [ ] **Step 4: Run them and see them fail**

```bash
mvn -B verify -Dgpg.skip=true -pl aas.server/aas.server.core -am -Dtest='org.eclipse.slm.aas.server.**' -Dsurefire.failIfNoSpecifiedTests=false 2>&1 | grep -E 'ERROR.*cannot find symbol|BUILD' | head -5
```

Expected: `cannot find symbol` errors for `ErrorResponses` / `AasServerJson`, `BUILD FAILURE`.

- [ ] **Step 5: Implement the HTTP model**

```java
package org.eclipse.slm.aas.server.core.http;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.security.Principal;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.TreeMap;

/**
 * A framework-neutral HTTP request, as an adapter (e.g. {@code aas.server.spring}) hands it to
 * {@code AasEndpointHandler}. The core parses path, query and ids itself, so that every adapter behaves the same.
 *
 * @param method      the HTTP method in upper case, e.g. {@code GET}
 * @param rawPath     the path within the application, still percent-encoded, starting with {@code /}, without
 *                    context path and query, e.g. {@code /api/submodels/dXJuOng/submodel-elements/A%5B0%5D}
 * @param rawQuery    the query string, still percent-encoded and without {@code ?}; {@code null} or empty if none
 * @param headers     request headers; names are matched case-insensitively
 * @param baseUrl     the URL of the application root as the client sees it ({@code scheme://host[:port][/context]}),
 *                    used for {@code RequestContext.externalBaseUrl()} unless the endpoint sets its own
 * @param principal   the authenticated caller, if any
 * @param bearerToken the caller's bearer token, if the adapter knows it
 * @param body        opens the request body; read at most once (unused by the read endpoints)
 */
public record AasRequest(String method, String rawPath, String rawQuery, Map<String, List<String>> headers,
                         URI baseUrl, Optional<Principal> principal, Optional<String> bearerToken, Body body) {

    /** Opens the request body. */
    @FunctionalInterface
    public interface Body {

        Body EMPTY = InputStream::nullInputStream;

        InputStream open() throws IOException;
    }

    public AasRequest {
        method = Objects.requireNonNull(method, "method").toUpperCase(Locale.ROOT);
        Objects.requireNonNull(rawPath, "rawPath");
        if (!rawPath.startsWith("/")) {
            throw new IllegalArgumentException("rawPath must start with '/': " + rawPath);
        }
        var copy = new TreeMap<String, List<String>>(String.CASE_INSENSITIVE_ORDER);
        if (headers != null) {
            headers.forEach((name, values) -> copy.put(name, List.copyOf(values)));
        }
        headers = java.util.Collections.unmodifiableMap(copy);
        Objects.requireNonNull(baseUrl, "baseUrl");
        principal = principal == null ? Optional.empty() : principal;
        bearerToken = bearerToken == null ? Optional.empty() : bearerToken;
        body = body == null ? Body.EMPTY : body;
    }

    /**
     * A request without headers, caller and body, with base URL {@code http://localhost}; for tests and simple
     * adapters.
     *
     * @param method    the HTTP method
     * @param pathAndQuery raw path with optional raw query, e.g. {@code /submodels?limit=2}
     */
    public static AasRequest of(String method, String pathAndQuery) {
        var q = pathAndQuery.indexOf('?');
        var path = q < 0 ? pathAndQuery : pathAndQuery.substring(0, q);
        var query = q < 0 ? null : pathAndQuery.substring(q + 1);
        return new AasRequest(method, path, query, Map.of(), URI.create("http://localhost"), Optional.empty(),
                Optional.empty(), Body.EMPTY);
    }

    /** All values of a header; empty if absent. */
    public List<String> header(String name) {
        return headers.getOrDefault(name, List.of());
    }

    public AasRequest withHeader(String name, String value) {
        var copy = new TreeMap<String, List<String>>(String.CASE_INSENSITIVE_ORDER);
        copy.putAll(headers);
        var values = new ArrayList<>(copy.getOrDefault(name, List.of()));
        values.add(value);
        copy.put(name, values);
        return new AasRequest(method, rawPath, rawQuery, copy, baseUrl, principal, bearerToken, body);
    }

    public AasRequest withBaseUrl(URI baseUrl) {
        return new AasRequest(method, rawPath, rawQuery, headers, baseUrl, principal, bearerToken, body);
    }

    public AasRequest withCaller(Principal principal, String bearerToken) {
        return new AasRequest(method, rawPath, rawQuery, headers, baseUrl, Optional.ofNullable(principal),
                Optional.ofNullable(bearerToken), body);
    }
}
```

```java
package org.eclipse.slm.aas.server.core.http;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * A framework-neutral HTTP response produced by {@code AasEndpointHandler}; the adapter copies status, headers and
 * body to its own response type.
 *
 * @param status  the HTTP status
 * @param headers response headers (e.g. {@code Content-Type}), in insertion order
 * @param body    writes the body; {@link Body#EMPTY} for none
 */
public record AasResponse(int status, Map<String, List<String>> headers, Body body) {

    public static final String CONTENT_TYPE = "Content-Type";
    public static final String APPLICATION_JSON = "application/json";

    /** Writes the response body. Called at most once, after status and headers are sent. */
    @FunctionalInterface
    public interface Body {

        Body EMPTY = out -> {
        };

        void writeTo(OutputStream out) throws IOException;
    }

    public AasResponse {
        var copy = new LinkedHashMap<String, List<String>>();
        if (headers != null) {
            headers.forEach((name, values) -> copy.put(name, List.copyOf(values)));
        }
        headers = Collections.unmodifiableMap(copy);
        body = body == null ? Body.EMPTY : body;
    }

    /** A JSON response ({@code Content-Type: application/json}) with the given bytes. */
    public static AasResponse json(int status, byte[] json) {
        Objects.requireNonNull(json, "json");
        return new AasResponse(status, Map.of(CONTENT_TYPE, List.of(APPLICATION_JSON)), out -> out.write(json));
    }

    /** The first value of a header (case-insensitive name). */
    public Optional<String> header(String name) {
        return headers.entrySet().stream()
                .filter(e -> e.getKey().equalsIgnoreCase(name))
                .flatMap(e -> e.getValue().stream())
                .findFirst();
    }

    public AasResponse withHeader(String name, String value) {
        var copy = new LinkedHashMap<>(headers);
        copy.put(name, List.of(value));
        return new AasResponse(status, copy, body);
    }

    /** Writes the body into a byte array; for tests and adapters that need the whole body. */
    public byte[] bodyBytes() {
        var out = new ByteArrayOutputStream();
        try {
            body.writeTo(out);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return out.toByteArray();
    }
}
```

- [ ] **Step 6: Implement the mapper**

```java
package org.eclipse.slm.aas.server.core.json;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.json.JsonMapper;
import org.eclipse.slm.aas.core.json.AasJson;
import org.eclipse.slm.aas.core.paging.PagedResultDto;
import org.eclipse.slm.aas.core.paging.PagedValueResultDto;
import org.eclipse.slm.aas.core.paging.PagingMetadata;
import org.eclipse.slm.aas.core.valueonly.ValueOnly;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.List;
import java.util.Optional;

/**
 * The server's JSON writer: its own instance of the AAS4J mapper of {@link AasJson} (never the application's
 * {@code ObjectMapper}, and never the shared {@code AasJson.mapper()}, which callers could reconfigure).
 *
 * <p>Model objects are always written through a writer for their <em>declared</em> AAS type
 * ({@code writerFor(Submodel.class)}, {@code PagedResultDto<SubmodelElement>}): AAS4J adds {@code modelType} only
 * for the declared interface type, so a plain {@code List<Submodel>} or {@code PagedResultDto<T>} with an erased
 * {@code T} would lose it.
 *
 * <p><b>Internal:</b> used by the server core; not part of the public API and may change without notice.
 */
public final class AasServerJson {

    private static final AasServerJson SHARED = new AasServerJson();

    private final JsonMapper mapper = AasJson.create();

    private AasServerJson() {
    }

    public static AasServerJson shared() {
        return SHARED;
    }

    /** Writes {@code value} as its declared type, e.g. {@code write(submodel, Submodel.class)}. */
    public <T> byte[] write(T value, Class<? super T> declaredType) {
        try {
            return mapper.writerFor(declaredType).writeValueAsBytes(value);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Cannot serialise " + declaredType.getSimpleName() + ": "
                    + e.getOriginalMessage(), e);
        }
    }

    /** Writes a list whose items are written as {@code itemType}, e.g. the {@code $path} list of strings. */
    public <T> byte[] writeList(List<T> items, Class<T> itemType) {
        try {
            return mapper.writerFor(mapper.getTypeFactory().constructCollectionType(List.class, itemType))
                    .writeValueAsBytes(items);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Cannot serialise list of " + itemType.getSimpleName() + ": "
                    + e.getOriginalMessage(), e);
        }
    }

    /** Writes the paging envelope {@code {"paging_metadata":{…},"result":[…]}} with items of type {@code itemType}. */
    public <T> byte[] writePage(List<T> items, Optional<String> nextCursor, Class<T> itemType) {
        var dto = new PagedResultDto<>(new PagingMetadata(nextCursor.orElse(null), null), items);
        try {
            return mapper.writerFor(mapper.getTypeFactory().constructParametricType(PagedResultDto.class, itemType))
                    .writeValueAsBytes(dto);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Cannot serialise page of " + itemType.getSimpleName() + ": "
                    + e.getOriginalMessage(), e);
        }
    }

    /** Writes the ValueOnly paging envelope {@code {"paging_metadata":{…},"result":<value>}}. */
    public byte[] writeValuePage(ValueOnly result, Optional<String> nextCursor) {
        return write(PagedValueResultDto.of(result, nextCursor), PagedValueResultDto.class);
    }

    /** Writes a ValueOnly tree exactly as {@link ValueOnly#toJson()}. */
    public byte[] writeValue(ValueOnly value) {
        return value.toJson().getBytes(java.nio.charset.StandardCharsets.UTF_8);
    }

    /** A deep copy of an AAS model object, so that the server never modifies what a provider returned. */
    public <T> T copy(T value, Class<T> declaredType) {
        try {
            return mapper.readerFor(declaredType).readValue(mapper.writerFor(declaredType).writeValueAsBytes(value));
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot copy " + declaredType.getSimpleName(), e);
        }
    }
}
```

- [ ] **Step 7: Implement the exceptions and the error mapping**

```java
package org.eclipse.slm.aas.server.core.error;

/**
 * Base class of the domain errors that providers throw to answer a request with a specific HTTP status. The server
 * answers with that status and a specification {@code Result} whose message text is {@link #getMessage()}, so the
 * message must not contain internals. Every other exception from a provider becomes a 500 with a correlation id.
 */
public abstract class AasServerException extends RuntimeException {

    protected AasServerException(String message) {
        super(message);
    }

    protected AasServerException(String message, Throwable cause) {
        super(message, cause);
    }

    /** The HTTP status of the answer, e.g. 404. */
    public abstract int status();
}
```

```java
package org.eclipse.slm.aas.server.core.error;

/** The request is invalid, e.g. a malformed identifier, idShort path or modifier. Answered with 400. */
public class BadRequestException extends AasServerException {

    public BadRequestException(String message) {
        super(message);
    }

    public BadRequestException(String message, Throwable cause) {
        super(message, cause);
    }

    @Override
    public int status() {
        return 400;
    }
}
```

`ForbiddenException` (403), `NotFoundException` (404), `ConflictException` (409) and `NotImplementedException` (501) are identical except for name, status and the first javadoc sentence:

```java
package org.eclipse.slm.aas.server.core.error;

/** The caller may not access the resource. Answered with 403. */
public class ForbiddenException extends AasServerException {

    public ForbiddenException(String message) {
        super(message);
    }

    public ForbiddenException(String message, Throwable cause) {
        super(message, cause);
    }

    @Override
    public int status() {
        return 403;
    }
}
```

```java
package org.eclipse.slm.aas.server.core.error;

/** The resource does not exist. Answered with 404. */
public class NotFoundException extends AasServerException {

    public NotFoundException(String message) {
        super(message);
    }

    public NotFoundException(String message, Throwable cause) {
        super(message, cause);
    }

    @Override
    public int status() {
        return 404;
    }
}
```

```java
package org.eclipse.slm.aas.server.core.error;

/** The request conflicts with the current state, e.g. a duplicate identifier. Answered with 409. */
public class ConflictException extends AasServerException {

    public ConflictException(String message) {
        super(message);
    }

    public ConflictException(String message, Throwable cause) {
        super(message, cause);
    }

    @Override
    public int status() {
        return 409;
    }
}
```

```java
package org.eclipse.slm.aas.server.core.error;

/** The endpoint exists in the specification but this server does not implement it. Answered with 501. */
public class NotImplementedException extends AasServerException {

    public NotImplementedException(String message) {
        super(message);
    }

    public NotImplementedException(String message, Throwable cause) {
        super(message, cause);
    }

    @Override
    public int status() {
        return 501;
    }
}
```

```java
package org.eclipse.slm.aas.server.core.error;

import java.util.List;

/**
 * The path exists but not for this HTTP method. Answered with 405 and an {@code Allow} header.
 *
 * <p><b>Internal:</b> thrown by the request handling of the SDK, not by providers.
 */
public final class MethodNotAllowedException extends AasServerException {

    private final List<String> allowedMethods;

    public MethodNotAllowedException(String method, List<String> allowedMethods) {
        super("Method " + method + " is not allowed here; allowed: " + String.join(", ", allowedMethods));
        this.allowedMethods = List.copyOf(allowedMethods);
    }

    public List<String> allowedMethods() {
        return allowedMethods;
    }

    @Override
    public int status() {
        return 405;
    }
}
```

```java
package org.eclipse.slm.aas.server.core.error;

import org.eclipse.slm.aas.core.error.Message;
import org.eclipse.slm.aas.core.error.Result;
import org.eclipse.slm.aas.server.core.http.AasResponse;
import org.eclipse.slm.aas.server.core.json.AasServerJson;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Clock;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * Turns errors into the specification's error body: a {@code Result} with one {@code Message}
 * ({@code messageType}, {@code text}, {@code code} = the HTTP status, {@code correlationId}, {@code timestamp}).
 *
 * <p>{@link AasServerException}s keep their status and message. Any other exception becomes a 500 whose text
 * carries only a fresh correlation id; the exception itself is logged at ERROR with the same id.
 *
 * <p><b>Internal:</b> used by the server core; not part of the public API and may change without notice.
 */
public final class ErrorResponses {

    private static final Logger LOG = LoggerFactory.getLogger(ErrorResponses.class);

    private final Clock clock;
    private final Supplier<String> correlationIds;

    public ErrorResponses() {
        this(Clock.systemUTC(), () -> UUID.randomUUID().toString());
    }

    public ErrorResponses(Clock clock, Supplier<String> correlationIds) {
        this.clock = Objects.requireNonNull(clock, "clock");
        this.correlationIds = Objects.requireNonNull(correlationIds, "correlationIds");
    }

    /** The answer for a domain error: its status and message, {@code messageType} {@code Error}. */
    public AasResponse of(AasServerException e) {
        var response = response(e.status(), "Error", e.getMessage(), null);
        if (e instanceof MethodNotAllowedException notAllowed) {
            response = response.withHeader("Allow", String.join(", ", notAllowed.allowedMethods()));
        }
        return response;
    }

    /**
     * The answer for an unexpected exception: 500, {@code messageType} {@code Exception}, a text without internals
     * and a new correlation id, which is also logged with the exception.
     */
    public AasResponse internalError(Throwable e) {
        var correlationId = correlationIds.get();
        LOG.error("Internal server error, correlation id {}", correlationId, e);
        return response(500, "Exception", "Internal server error (correlation id " + correlationId + ")",
                correlationId);
    }

    private AasResponse response(int status, String messageType, String text, String correlationId) {
        var message = new Message(String.valueOf(status), correlationId, messageType, text,
                clock.instant().toString());
        return AasResponse.json(status, AasServerJson.shared().write(new Result(List.of(message)), Result.class));
    }
}
```

- [ ] **Step 8: Run the tests**

```bash
mvn -B verify -Dgpg.skip=true -pl aas.server/aas.server.core -am -Dtest='org.eclipse.slm.aas.server.**' -Dsurefire.failIfNoSpecifiedTests=false 2>&1 | grep -E 'Tests run: [0-9]+, Failures: [0-9]+, Errors: [0-9]+, Skipped: [0-9]+$|BUILD|enforcer'
```

Expected: `Tests run: 6, Failures: 0, Errors: 0, Skipped: 0` (the line of `aas.server.core`; upstream modules print `Tests run: 0` or nothing), `BUILD SUCCESS`. The enforcer rule `ban-spring-and-servlet` passes (`aas.core` brings only aas4j, Jackson and SLF4J).

- [ ] **Step 9: Commit**

```bash
git add pom.xml aas.server/pom.xml aas.server/aas.server.core/pom.xml \
        aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/http \
        aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/json \
        aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/error \
        aas.server/aas.server.core/src/test/java/org/eclipse/slm/aas/server/core/error \
        aas.server/aas.server.core/src/test/java/org/eclipse/slm/aas/server/core/json
git commit -m "feat(server): Add aas.server.core with the HTTP model, the server mapper and error responses"
```

### Task 3: Provider SPI

**Files:**
- Create in `…/server/core/provider/`: `RequestContext.java`, `FilterParameter.java`, `SubmodelFilter.java`, `IdShortPath.java`, `SubmodelProvider.java`, `TypedSubmodelProvider.java`
- Test: `…/server/core/testing/TestSubmodels.java`, `…/provider/IdShortPathTest.java`, `SubmodelFilterTest.java`, `TypedSubmodelProviderTest.java`

- [ ] **Step 1: Write the test fixture and the failing tests**

```java
package org.eclipse.slm.aas.server.core.testing;

import org.eclipse.digitaltwin.aas4j.v3.model.DataTypeDefXsd;
import org.eclipse.digitaltwin.aas4j.v3.model.EntityType;
import org.eclipse.digitaltwin.aas4j.v3.model.KeyTypes;
import org.eclipse.digitaltwin.aas4j.v3.model.ReferenceTypes;
import org.eclipse.digitaltwin.aas4j.v3.model.Submodel;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultBlob;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultEntity;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultKey;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultLangStringTextType;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultMultiLanguageProperty;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultOperation;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultOperationVariable;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultProperty;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultRange;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultReference;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultSubmodel;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultSubmodelElementCollection;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultSubmodelElementList;
import org.eclipse.digitaltwin.aas4j.v3.model.AasSubmodelElements;

import java.nio.charset.StandardCharsets;

/** Submodels for the core tests. */
public final class TestSubmodels {

    private TestSubmodels() {
    }

    /** A submodel with id {@code id}, idShort {@code idShort}, a semanticId key {@code semanticId} and no elements. */
    public static Submodel plain(String id, String idShort, String semanticId) {
        var builder = new DefaultSubmodel.Builder().id(id).idShort(idShort);
        if (semanticId != null) {
            builder.semanticId(new DefaultReference.Builder().type(ReferenceTypes.EXTERNAL_REFERENCE)
                    .keys(new DefaultKey.Builder().type(KeyTypes.GLOBAL_REFERENCE).value(semanticId).build())
                    .build());
        }
        return builder.build();
    }

    /**
     * {@code urn:test:sm:nameplate} with: {@code Temperature} (xs:double 21.5), {@code Name} (MLP en/de),
     * {@code Limits} (Range 0..100), {@code Nameplate} (collection: {@code Serial}, {@code Address} (collection:
     * {@code City})), {@code Readings} (list of xs:int 1, 2), {@code Device} (entity with statement {@code Status}),
     * {@code Image} (Blob "png"), {@code Reset} (operation with an input variable {@code Force}).
     */
    public static Submodel nameplate() {
        return new DefaultSubmodel.Builder()
                .id("urn:test:sm:nameplate")
                .idShort("Nameplate")
                .semanticId(new DefaultReference.Builder().type(ReferenceTypes.EXTERNAL_REFERENCE)
                        .keys(new DefaultKey.Builder().type(KeyTypes.GLOBAL_REFERENCE).value("urn:test:sem:nameplate")
                                .build())
                        .build())
                .submodelElements(property("Temperature", DataTypeDefXsd.DOUBLE, "21.5"))
                .submodelElements(new DefaultMultiLanguageProperty.Builder().idShort("Name")
                        .value(new DefaultLangStringTextType.Builder().language("en").text("Pump").build())
                        .value(new DefaultLangStringTextType.Builder().language("de").text("Pumpe").build())
                        .build())
                .submodelElements(new DefaultRange.Builder().idShort("Limits").valueType(DataTypeDefXsd.INT)
                        .min("0").max("100").build())
                .submodelElements(new DefaultSubmodelElementCollection.Builder().idShort("Nameplate")
                        .value(property("Serial", DataTypeDefXsd.STRING, "SN-1"))
                        .value(new DefaultSubmodelElementCollection.Builder().idShort("Address")
                                .value(property("City", DataTypeDefXsd.STRING, "Berlin"))
                                .build())
                        .build())
                .submodelElements(new DefaultSubmodelElementList.Builder().idShort("Readings")
                        .typeValueListElement(AasSubmodelElements.PROPERTY).valueTypeListElement(DataTypeDefXsd.INT)
                        .value(property(null, DataTypeDefXsd.INT, "1"))
                        .value(property(null, DataTypeDefXsd.INT, "2"))
                        .build())
                .submodelElements(new DefaultEntity.Builder().idShort("Device").entityType(EntityType.SELF_MANAGED_ENTITY)
                        .globalAssetId("urn:test:asset:1")
                        .statements(property("Status", DataTypeDefXsd.STRING, "ok"))
                        .build())
                .submodelElements(new DefaultBlob.Builder().idShort("Image").contentType("image/png")
                        .value("png".getBytes(StandardCharsets.UTF_8)).build())
                .submodelElements(new DefaultOperation.Builder().idShort("Reset")
                        .inputVariables(new DefaultOperationVariable.Builder()
                                .value(property("Force", DataTypeDefXsd.BOOLEAN, "false")).build())
                        .build())
                .build();
    }

    public static DefaultProperty property(String idShort, DataTypeDefXsd type, String value) {
        return new DefaultProperty.Builder().idShort(idShort).valueType(type).value(value).build();
    }
}
```

```java
package org.eclipse.slm.aas.server.core.provider;

import org.eclipse.slm.aas.server.core.testing.TestSubmodels;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class IdShortPathTest {

    @Test
    void parsesKeysAndIndices() {
        var path = IdShortPath.parse("Coll.List[0][12].Inner_1-x");

        assertThat(path.segments()).containsExactly(new IdShortPath.Key("Coll"), new IdShortPath.Key("List"),
                new IdShortPath.Index(0), new IdShortPath.Index(12), new IdShortPath.Key("Inner_1-x"));
        assertThat(path).hasToString("Coll.List[0][12].Inner_1-x");
        assertThat(path.child("A").item(3)).hasToString("Coll.List[0][12].Inner_1-x.A[3]");
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "[0]", "a.", ".a", "a..b", "1a", "a b", "a/b", "a%2Fb", "a[01]", "a[-1]", "a[x]",
            "a]", "$value", "a[0]b"})
    void rejectsInvalidPaths(String path) {
        assertThatThrownBy(() -> IdShortPath.parse(path)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void resolvesCollectionsListsAndEntityStatements() {
        var submodel = TestSubmodels.nameplate();

        assertThat(IdShortPath.parse("Nameplate.Address.City").resolve(submodel)).hasValueSatisfying(chain ->
                assertThat(chain).extracting(e -> e.getIdShort()).containsExactly("Nameplate", "Address", "City"));
        assertThat(IdShortPath.parse("Readings[1]").find(submodel)).hasValueSatisfying(e ->
                assertThat(((org.eclipse.digitaltwin.aas4j.v3.model.Property) e).getValue()).isEqualTo("2"));
        assertThat(IdShortPath.parse("Device.Status").find(submodel)).isPresent();
    }

    @Test
    void missingElementsAndWrongStructureAreEmpty() {
        var submodel = TestSubmodels.nameplate();

        for (var path : List.of("Missing", "Nameplate.Missing", "Readings[2]", "Nameplate[0]", "Readings.Serial",
                "Temperature.Inner")) {
            assertThat(IdShortPath.parse(path).resolve(submodel)).as(path).isEmpty();
        }
    }
}
```

```java
package org.eclipse.slm.aas.server.core.provider;

import org.eclipse.slm.aas.server.core.testing.TestSubmodels;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class SubmodelFilterTest {

    private final org.eclipse.digitaltwin.aas4j.v3.model.Submodel submodel =
            TestSubmodels.plain("urn:x", "Nameplate", "urn:sem:np");

    @Test
    void matchesSemanticIdKeyValueAndIdShort() {
        assertThat(SubmodelFilter.none().matches(submodel, true, true)).isTrue();
        assertThat(new SubmodelFilter("urn:sem:np", "Nameplate").matches(submodel, true, true)).isTrue();
        assertThat(new SubmodelFilter("urn:sem:other", null).matches(submodel, true, true)).isFalse();
        assertThat(new SubmodelFilter(null, "Other").matches(submodel, true, true)).isFalse();
        assertThat(new SubmodelFilter("urn:sem:np", null).matches(TestSubmodels.plain("urn:y", "Y", null), true, true))
                .isFalse();
    }

    @Test
    void appliesOnlyTheSelectedFilters() {
        var filter = new SubmodelFilter("urn:sem:other", "Other");

        assertThat(filter.matches(submodel, false, false)).isTrue();
        assertThat(filter.matches(submodel, true, false)).isFalse();
        assertThat(filter.matches(submodel, false, true)).isFalse();
    }
}
```

```java
package org.eclipse.slm.aas.server.core.provider;

import org.eclipse.digitaltwin.aas4j.v3.model.Submodel;
import org.eclipse.slm.aas.core.version.ApiVersion;
import org.eclipse.slm.aas.server.core.testing.TestSubmodels;
import org.junit.jupiter.api.Test;

import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class TypedSubmodelProviderTest {

    static final UUID KNOWN = UUID.fromString("0f8fad5b-d9cb-469f-a165-70867728950e");

    static class DeviceInfoProvider extends TypedSubmodelProvider<UUID> {

        DeviceInfoProvider() {
            super("DeviceInfo-");
        }

        @Override
        protected Optional<UUID> parseKey(String rest) {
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
        protected Optional<Submodel> generate(UUID key, RequestContext ctx) {
            return key.equals(KNOWN) ? Optional.of(TestSubmodels.plain(submodelId(key), "DeviceInfo", null))
                    : Optional.empty();
        }
    }

    private final DeviceInfoProvider provider = new DeviceInfoProvider();
    private final RequestContext ctx = RequestContext.of(ApiVersion.V3_2);

    @Test
    void buildsAndParsesIdsWhoseKeyContainsDashes() {
        var id = provider.submodelId(KNOWN);

        assertThat(id).isEqualTo("DeviceInfo-0f8fad5b-d9cb-469f-a165-70867728950e");
        assertThat(provider.key(id)).contains(KNOWN);
        assertThat(provider.handles(id)).isTrue();
        assertThat(provider.getSubmodel(id, ctx)).hasValueSatisfying(s -> assertThat(s.getId()).isEqualTo(id));
    }

    @Test
    void otherPrefixesAndInvalidKeysAreNotHandled() {
        assertThat(provider.handles("Nameplate-" + KNOWN)).isFalse();
        assertThat(provider.handles("DeviceInfo-not-a-uuid")).isFalse();
        assertThat(provider.getSubmodel("DeviceInfo-not-a-uuid", ctx)).isEmpty();
        assertThat(provider.getSubmodel(provider.submodelId(UUID.randomUUID()), ctx)).isEmpty();
    }

    @Test
    void rejectsBlankPrefix() {
        assertThatThrownBy(() -> new TypedSubmodelProvider<String>(" ") {
            @Override
            protected Optional<String> parseKey(String rest) {
                return Optional.of(rest);
            }

            @Override
            protected String formatKey(String key) {
                return key;
            }

            @Override
            protected Optional<Submodel> generate(String key, RequestContext ctx) {
                return Optional.empty();
            }
        }).isInstanceOf(IllegalArgumentException.class);
    }
}
```

- [ ] **Step 2: Run them and see them fail**

Command of Task 2, Step 4. Expected: `cannot find symbol` for `IdShortPath`, `SubmodelFilter`, `TypedSubmodelProvider`, `RequestContext`; `BUILD FAILURE`.

- [ ] **Step 3: Implement**

```java
package org.eclipse.slm.aas.server.core.provider;

import org.eclipse.slm.aas.core.version.ApiVersion;

import java.net.URI;
import java.security.Principal;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * What a provider knows about the request it serves.
 *
 * @param apiVersion      the API version of the endpoint
 * @param externalBaseUrl the URL of the application root as the client sees it (the endpoint's
 *                        {@code externalBaseUrl} if set, otherwise derived from the request), without the endpoint's
 *                        base path; pass it to {@code AasEndpoint.submodelUrl(...)} to build links
 * @param pathVariables   the values of the base path's variables, decoded, e.g. {@code offeringId -> 42}
 * @param principal       the authenticated caller, if any
 * @param bearerToken     the caller's bearer token, if the adapter knows it (Spring: from the
 *                        {@code JwtAuthenticationToken}); forward it to call other services on the caller's behalf
 */
public record RequestContext(ApiVersion apiVersion, URI externalBaseUrl, Map<String, String> pathVariables,
                             Optional<Principal> principal, Optional<String> bearerToken) {

    public RequestContext {
        Objects.requireNonNull(apiVersion, "apiVersion");
        Objects.requireNonNull(externalBaseUrl, "externalBaseUrl");
        pathVariables = pathVariables == null ? Map.of() : Map.copyOf(pathVariables);
        principal = principal == null ? Optional.empty() : principal;
        bearerToken = bearerToken == null ? Optional.empty() : bearerToken;
    }

    /** A context without caller and path variables, base URL {@code http://localhost}; for tests. */
    public static RequestContext of(ApiVersion apiVersion) {
        return new RequestContext(apiVersion, URI.create("http://localhost"), Map.of(), Optional.empty(),
                Optional.empty());
    }

    /**
     * The value of a base path variable.
     *
     * @throws IllegalArgumentException if the endpoint's base path has no such variable
     */
    public String pathVariable(String name) {
        var value = pathVariables.get(name);
        if (value == null) {
            throw new IllegalArgumentException("No path variable '" + name + "'; known: " + pathVariables.keySet());
        }
        return value;
    }
}
```

```java
package org.eclipse.slm.aas.server.core.provider;

/**
 * Query parameters of the list endpoints that a provider may apply itself (see
 * {@link SubmodelProvider#supportedFilters()}). The SDK applies every filter a provider does not declare to that
 * provider's results.
 */
public enum FilterParameter {
    /** {@code semanticId} of {@code GET /submodels}. */
    SEMANTIC_ID,
    /** {@code idShort} of {@code GET /submodels} (and, from phase 3, of {@code GET /shells}). */
    ID_SHORT
}
```

```java
package org.eclipse.slm.aas.server.core.provider;

import org.eclipse.digitaltwin.aas4j.v3.model.Key;
import org.eclipse.digitaltwin.aas4j.v3.model.Submodel;

import java.util.Objects;

/**
 * The filter query parameters of {@code GET /submodels} and its representations, already decoded.
 *
 * @param semanticId the value of a key of the submodel's {@code semanticId} (the query parameter carries its
 *                   Base64URL, as the clients and BaSyx send it), or {@code null} for no filter
 * @param idShort    the submodel's idShort, or {@code null} for no filter
 */
public record SubmodelFilter(String semanticId, String idShort) {

    private static final SubmodelFilter NONE = new SubmodelFilter(null, null);

    public static SubmodelFilter none() {
        return NONE;
    }

    /** Whether no filter is set. */
    public boolean isEmpty() {
        return semanticId == null && idShort == null;
    }

    /**
     * Whether a submodel passes the filters selected by {@code apply}: {@code semanticId} matches if any key of
     * the submodel's semanticId has this value; {@code idShort} must be equal.
     */
    public boolean matches(Submodel submodel, boolean applySemanticId, boolean applyIdShort) {
        Objects.requireNonNull(submodel, "submodel");
        if (applySemanticId && semanticId != null) {
            var reference = submodel.getSemanticId();
            if (reference == null || reference.getKeys() == null
                    || reference.getKeys().stream().map(Key::getValue).noneMatch(semanticId::equals)) {
                return false;
            }
        }
        return !applyIdShort || idShort == null || idShort.equals(submodel.getIdShort());
    }
}
```

```java
package org.eclipse.slm.aas.server.core.provider;

import org.eclipse.digitaltwin.aas4j.v3.model.AnnotatedRelationshipElement;
import org.eclipse.digitaltwin.aas4j.v3.model.Entity;
import org.eclipse.digitaltwin.aas4j.v3.model.Submodel;
import org.eclipse.digitaltwin.aas4j.v3.model.SubmodelElement;
import org.eclipse.digitaltwin.aas4j.v3.model.SubmodelElementCollection;
import org.eclipse.digitaltwin.aas4j.v3.model.SubmodelElementList;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * A validated idShort path such as {@code Nameplate.Address.City} or {@code Readings[1]}: idShorts
 * ({@code [A-Za-z][A-Za-z0-9_-]*}) separated by {@code .}, each optionally followed by list indices {@code [n]}.
 * The first segment is always an idShort (an element of the submodel). The same rule as the SDK clients.
 *
 * @param segments the segments, at least one
 */
public record IdShortPath(List<Segment> segments) {

    private static final Pattern PATH = Pattern.compile(
            "[A-Za-z][A-Za-z0-9_-]*(?:\\[(?:0|[1-9][0-9]{0,8})])*(?:\\.[A-Za-z][A-Za-z0-9_-]*(?:\\[(?:0|[1-9][0-9]{0,8})])*)*");
    private static final Pattern SEGMENT = Pattern.compile("([A-Za-z][A-Za-z0-9_-]*)|\\[([0-9]+)]");

    /** A path segment. */
    public sealed interface Segment permits Key, Index {
    }

    /** An idShort. */
    public record Key(String idShort) implements Segment {
        public Key {
            Objects.requireNonNull(idShort, "idShort");
        }
    }

    /** A list index. */
    public record Index(int index) implements Segment {
        public Index {
            if (index < 0) {
                throw new IllegalArgumentException("index must not be negative");
            }
        }
    }

    public IdShortPath {
        segments = List.copyOf(segments);
        if (segments.isEmpty() || !(segments.getFirst() instanceof Key)) {
            throw new IllegalArgumentException("An idShort path starts with an idShort");
        }
    }

    /**
     * Parses a path.
     *
     * @throws IllegalArgumentException if the path does not follow the rule above
     */
    public static IdShortPath parse(String path) {
        Objects.requireNonNull(path, "path");
        if (!PATH.matcher(path).matches()) {
            throw new IllegalArgumentException("Invalid idShort path '" + path
                    + "': expected idShorts ([A-Za-z][A-Za-z0-9_-]*) separated by '.', each optionally followed by"
                    + " list indices such as [0]");
        }
        var segments = new ArrayList<Segment>();
        var matcher = SEGMENT.matcher(path);
        while (matcher.find()) {
            segments.add(matcher.group(1) != null ? new Key(matcher.group(1))
                    : new Index(Integer.parseInt(matcher.group(2))));
        }
        return new IdShortPath(segments);
    }

    /** The path of a direct child: {@code this.idShort}. */
    public IdShortPath child(String idShort) {
        var copy = new ArrayList<>(segments);
        copy.add(new Key(idShort));
        return new IdShortPath(copy);
    }

    /** The path of a list item: {@code this[index]}. */
    public IdShortPath item(int index) {
        var copy = new ArrayList<>(segments);
        copy.add(new Index(index));
        return new IdShortPath(copy);
    }

    /**
     * Resolves the path in a submodel: the elements from the top-level element down to the addressed one.
     * Keys address the children of submodels, collections, entities ({@code statements}) and annotated
     * relationships ({@code annotations}); indices address the items of lists.
     *
     * @return the chain of elements, or empty if an element on the way does not exist
     */
    public Optional<List<SubmodelElement>> resolve(Submodel submodel) {
        Objects.requireNonNull(submodel, "submodel");
        var chain = new ArrayList<SubmodelElement>();
        SubmodelElement current = null;
        for (var segment : segments) {
            Optional<SubmodelElement> next = switch (segment) {
                case Key key -> byIdShort(current == null ? submodel.getSubmodelElements() : keyedChildren(current),
                        key.idShort());
                case Index index -> current instanceof SubmodelElementList list && list.getValue() != null
                        && index.index() < list.getValue().size()
                        ? Optional.ofNullable(list.getValue().get(index.index())) : Optional.empty();
            };
            if (next.isEmpty()) {
                return Optional.empty();
            }
            current = next.get();
            chain.add(current);
        }
        return Optional.of(List.copyOf(chain));
    }

    /** The addressed element of a submodel, if it exists. */
    public Optional<SubmodelElement> find(Submodel submodel) {
        return resolve(submodel).map(List::getLast);
    }

    private static Collection<? extends SubmodelElement> keyedChildren(SubmodelElement element) {
        return switch (element) {
            case SubmodelElementCollection collection -> collection.getValue();
            case Entity entity -> entity.getStatements();
            case AnnotatedRelationshipElement relationship -> relationship.getAnnotations();
            default -> null;
        };
    }

    private static Optional<SubmodelElement> byIdShort(Collection<? extends SubmodelElement> elements, String idShort) {
        if (elements == null) {
            return Optional.empty();
        }
        return elements.stream().filter(e -> e != null && idShort.equals(e.getIdShort()))
                .<SubmodelElement>map(e -> e).findFirst();
    }

    @Override
    public String toString() {
        var builder = new StringBuilder();
        for (var segment : segments) {
            switch (segment) {
                case Key key -> builder.append(builder.isEmpty() ? "" : ".").append(key.idShort());
                case Index index -> builder.append('[').append(index.index()).append(']');
            }
        }
        return builder.toString();
    }
}
```

```java
package org.eclipse.slm.aas.server.core.provider;

import org.eclipse.digitaltwin.aas4j.v3.model.Submodel;
import org.eclipse.digitaltwin.aas4j.v3.model.SubmodelElement;
import org.eclipse.slm.aas.core.paging.Page;
import org.eclipse.slm.aas.core.paging.PageRequest;

import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * Supplies the submodels of one submodel type, for example "DeviceInfo of any resource": the provider derives the
 * entity from the requested id and generates the submodel. Registered on an {@code AasEndpoint}; the first provider
 * whose {@link #handles(String)} returns {@code true} answers a request for an id.
 *
 * <p>Implementations must be thread-safe. They return AAS4J model objects and may cache them: the SDK never
 * modifies what a provider returns. Not found is {@code Optional.empty()}; domain errors are
 * {@code AasServerException}s (for example {@code ForbiddenException}); any other exception becomes a 500.
 *
 * <p>For the common case "id prefix + entity key" extend {@link TypedSubmodelProvider}.
 */
public interface SubmodelProvider {

    /**
     * Whether this provider is responsible for the submodel id. Must be cheap and must not throw: the SDK asks the
     * providers in registration order and the first one that answers {@code true} serves the request.
     */
    boolean handles(String submodelId);

    /**
     * The submodel with this id, or empty if it does not exist (answered with 404). Only called if
     * {@link #handles(String)} returned {@code true}.
     */
    Optional<Submodel> getSubmodel(String submodelId, RequestContext ctx);

    /**
     * Submodel ids this provider contributes to a shell; the SDK adds them as submodel references (used from
     * phase 3 on, for {@code GET /shells/{id}}, {@code /submodel-refs} and the superpath check).
     */
    default List<String> submodelIdsOf(String shellId, RequestContext ctx) {
        return List.of();
    }

    /**
     * The submodels this provider lists in {@code GET /submodels}. Listable sources override this; otherwise the
     * submodels are reachable by id (and, from phase 3, through their shell).
     *
     * <p><b>Paging.</b> A provider without native paging ignores {@code page} and returns all its submodels without a
     * cursor; the SDK then sorts them by id and pages them itself. A provider with native paging returns at most
     * {@code page.limit()} submodels and the cursor of its next page; the SDK passes that cursor back unchanged and
     * never pages such a page again. {@code page.limit()} is {@code null} when the client asked for everything.
     *
     * <p><b>Filters.</b> {@code filter} carries all filters of the request; the SDK applies those that are not in
     * {@link #supportedFilters()} to the returned submodels.
     */
    default Page<Submodel> listSubmodels(SubmodelFilter filter, PageRequest page, RequestContext ctx) {
        return new Page<>(List.of(), Optional.empty());
    }

    /**
     * The element at {@code path}, or empty if the submodel or the element does not exist. Optional optimisation:
     * by default the SDK derives the element from {@link #getSubmodel(String, RequestContext)}.
     */
    default Optional<SubmodelElement> getSubmodelElement(String submodelId, IdShortPath path, RequestContext ctx) {
        return getSubmodel(submodelId, ctx).flatMap(path::find);
    }

    /** The filters {@link #listSubmodels} applies itself; the SDK applies the others. Default: none. */
    default Set<FilterParameter> supportedFilters() {
        return Set.of();
    }
}
```

```java
package org.eclipse.slm.aas.server.core.provider;

import org.eclipse.digitaltwin.aas4j.v3.model.Submodel;

import java.util.Objects;
import java.util.Optional;

/**
 * Base class for the common case "submodel type with an id prefix and an entity key": the submodel id is
 * {@code prefix + formatKey(key)}, e.g. {@code DeviceInfo-<uuid>}. The prefix is matched exactly and the rest is
 * parsed as a whole, so the key itself may contain {@code -}.
 *
 * <pre>{@code
 * class DeviceInfoProvider extends TypedSubmodelProvider<UUID> {
 *     DeviceInfoProvider() { super("DeviceInfo-"); }
 *     protected Optional<UUID> parseKey(String rest) { ... }          // invalid -> not this provider's id
 *     protected String formatKey(UUID key) { return key.toString(); }
 *     protected Optional<Submodel> generate(UUID key, RequestContext ctx) { ... }
 * }
 * provider.submodelId(resourceId);   // "DeviceInfo-<uuid>"
 * }</pre>
 *
 * @param <K> the entity key type
 */
public abstract class TypedSubmodelProvider<K> implements SubmodelProvider {

    private final String idPrefix;

    /**
     * @param idPrefix the prefix of every submodel id of this type, e.g. {@code DeviceInfo-}; not blank
     */
    protected TypedSubmodelProvider(String idPrefix) {
        Objects.requireNonNull(idPrefix, "idPrefix");
        if (idPrefix.isBlank()) {
            throw new IllegalArgumentException("idPrefix must not be blank");
        }
        this.idPrefix = idPrefix;
    }

    public final String idPrefix() {
        return idPrefix;
    }

    /** The submodel id of an entity: {@code idPrefix + formatKey(key)}. */
    public final String submodelId(K key) {
        return idPrefix + formatKey(Objects.requireNonNull(key, "key"));
    }

    /** The entity key of a submodel id, or empty if the id does not belong to this type. */
    public final Optional<K> key(String submodelId) {
        if (submodelId == null || !submodelId.startsWith(idPrefix)) {
            return Optional.empty();
        }
        return parseKey(submodelId.substring(idPrefix.length()));
    }

    /** {@code true} if the id has this provider's prefix and a parsable key. */
    @Override
    public boolean handles(String submodelId) {
        return key(submodelId).isPresent();
    }

    @Override
    public final Optional<Submodel> getSubmodel(String submodelId, RequestContext ctx) {
        return key(submodelId).flatMap(key -> generate(key, ctx));
    }

    /** Parses the part of the id after the prefix; empty if it is not a valid key (never throws). */
    protected abstract Optional<K> parseKey(String rest);

    /** Formats a key so that {@link #parseKey(String)} gives it back. */
    protected abstract String formatKey(K key);

    /** Generates the submodel of an entity, or empty if the entity does not exist. */
    protected abstract Optional<Submodel> generate(K key, RequestContext ctx);
}
```

- [ ] **Step 4: Run the tests**

Command of Task 2, Step 8. Expected: `Tests run: 29, Failures: 0, Errors: 0, Skipped: 0`, `BUILD SUCCESS`.

- [ ] **Step 5: Commit**

```bash
git add aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/provider \
        aas.server/aas.server.core/src/test/java/org/eclipse/slm/aas/server/core/provider \
        aas.server/aas.server.core/src/test/java/org/eclipse/slm/aas/server/core/testing/TestSubmodels.java
git commit -m "feat(server): Add the submodel provider SPI and TypedSubmodelProvider"
```

### Task 4: Endpoint, base path and URL building

**Files:**
- Create in `…/server/core/endpoint/`: `ListErrorPolicy.java`, `BasePath.java`, `AasEndpoint.java`
- Test: `…/server/core/testing/TestProviders.java`, `…/endpoint/BasePathTest.java`, `AasEndpointTest.java`

- [ ] **Step 1: Write the test providers and the failing tests**

`TestProviders` is used from here on (Tasks 4, 7, 8, 9):

```java
package org.eclipse.slm.aas.server.core.testing;

import org.eclipse.digitaltwin.aas4j.v3.model.Submodel;
import org.eclipse.slm.aas.core.paging.Page;
import org.eclipse.slm.aas.core.paging.PageRequest;
import org.eclipse.slm.aas.server.core.provider.FilterParameter;
import org.eclipse.slm.aas.server.core.provider.RequestContext;
import org.eclipse.slm.aas.server.core.provider.SubmodelFilter;
import org.eclipse.slm.aas.server.core.provider.SubmodelProvider;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;

/** Submodel providers for the core tests. */
public final class TestProviders {

    private TestProviders() {
    }

    /**
     * Serves fixed submodels by id; lists all of them without paging (in insertion order, not sorted) and
     * records every list request and context.
     */
    public static class Fixed implements SubmodelProvider {

        private final Map<String, Submodel> submodels = new LinkedHashMap<>();
        private final Set<FilterParameter> supported;
        public final List<PageRequest> listRequests = new CopyOnWriteArrayList<>();
        public final List<RequestContext> contexts = new CopyOnWriteArrayList<>();

        public Fixed(Submodel... submodels) {
            this(Set.of(), submodels);
        }

        public Fixed(Set<FilterParameter> supported, Submodel... submodels) {
            this.supported = supported;
            for (var submodel : submodels) {
                this.submodels.put(submodel.getId(), submodel);
            }
        }

        @Override
        public boolean handles(String submodelId) {
            return submodels.containsKey(submodelId);
        }

        @Override
        public Optional<Submodel> getSubmodel(String submodelId, RequestContext ctx) {
            contexts.add(ctx);
            return Optional.ofNullable(submodels.get(submodelId));
        }

        @Override
        public Page<Submodel> listSubmodels(SubmodelFilter filter, PageRequest page, RequestContext ctx) {
            listRequests.add(page);
            contexts.add(ctx);
            var result = new ArrayList<Submodel>();
            for (var submodel : submodels.values()) {
                if (!supported.contains(FilterParameter.ID_SHORT) || filter.idShort() == null
                        || filter.idShort().equals(submodel.getIdShort())) {
                    result.add(submodel);
                }
            }
            return new Page<>(result, Optional.empty());
        }

        @Override
        public Set<FilterParameter> supportedFilters() {
            return supported;
        }
    }

    /** Pages natively over the given submodels: the cursor is the index of the next submodel as text. */
    public static class Paging implements SubmodelProvider {

        private final List<Submodel> submodels;
        public final List<PageRequest> listRequests = new CopyOnWriteArrayList<>();

        public Paging(Submodel... submodels) {
            this.submodels = List.of(submodels);
        }

        @Override
        public boolean handles(String submodelId) {
            return submodels.stream().anyMatch(s -> s.getId().equals(submodelId));
        }

        @Override
        public Optional<Submodel> getSubmodel(String submodelId, RequestContext ctx) {
            return submodels.stream().filter(s -> s.getId().equals(submodelId)).findFirst();
        }

        @Override
        public Page<Submodel> listSubmodels(SubmodelFilter filter, PageRequest page, RequestContext ctx) {
            listRequests.add(page);
            var start = page.cursor() == null ? 0 : Integer.parseInt(page.cursor());
            var end = page.limit() == null ? submodels.size() : Math.min(submodels.size(), start + page.limit());
            return new Page<>(submodels.subList(start, end),
                    end < submodels.size() ? Optional.of(String.valueOf(end)) : Optional.empty());
        }
    }

    /** Handles every id and fails on every call with the given exception. */
    public static class Failing implements SubmodelProvider {

        private final RuntimeException failure;

        public Failing(RuntimeException failure) {
            this.failure = failure;
        }

        @Override
        public boolean handles(String submodelId) {
            return submodelId.startsWith("urn:test:failing:");
        }

        @Override
        public Optional<Submodel> getSubmodel(String submodelId, RequestContext ctx) {
            throw failure;
        }

        @Override
        public Page<Submodel> listSubmodels(SubmodelFilter filter, PageRequest page, RequestContext ctx) {
            throw failure;
        }
    }
}
```

```java
package org.eclipse.slm.aas.server.core.endpoint;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class BasePathTest {

    @Test
    void matchesLiteralsAndVariables() {
        var basePath = BasePath.parse("/services/offerings/{offeringId}/versions");

        assertThat(basePath.variableNames()).containsExactly("offeringId");
        assertThat(basePath.match(List.of("services", "offerings", "42", "versions", "submodels")))
                .hasValueSatisfying(m -> {
                    assertThat(m.variables()).containsExactly(Map.entry("offeringId", "42"));
                    assertThat(m.consumed()).isEqualTo(4);
                });
        assertThat(basePath.match(List.of("services", "offerings", "42"))).isEmpty();
        assertThat(basePath.match(List.of("services", "other", "42", "versions"))).isEmpty();
    }

    @Test
    void rootMatchesEverything() {
        assertThat(BasePath.parse("/").match(List.of("submodels"))).hasValueSatisfying(m ->
                assertThat(m.consumed()).isZero());
        assertThat(BasePath.parse("").expand(Map.of())).isEmpty();
    }

    @Test
    void expandsWithPercentEncodedValues() {
        var basePath = BasePath.parse("/t/{tenant}/x");

        assertThat(basePath.expand(Map.of("tenant", "a b/ä"))).isEqualTo("/t/a%20b%2F%C3%A4/x");
    }

    @Test
    void missingVariableIsRejectedSoNoPlaceholderLeaks() {
        var basePath = BasePath.parse("/services/offerings/{offeringId}/versions");

        assertThatThrownBy(() -> basePath.expand(Map.of()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("offeringId");
        assertThatThrownBy(() -> basePath.expand(Map.of("offeringId", " ")))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {"api", "/api/", "/a//b", "/a/{x}{y}", "/a/x{y}", "/{x}/{x}", "/a b", "/{1x}"})
    void rejectsInvalidTemplates(String template) {
        assertThatThrownBy(() -> BasePath.parse(template)).isInstanceOf(IllegalArgumentException.class);
    }
}
```

```java
package org.eclipse.slm.aas.server.core.endpoint;

import org.eclipse.slm.aas.core.version.ApiVersion;
import org.eclipse.slm.aas.server.core.provider.RequestContext;
import org.eclipse.slm.aas.server.core.testing.TestProviders;
import org.junit.jupiter.api.Test;

import java.net.URI;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AasEndpointTest {

    private final TestProviders.Fixed provider = new TestProviders.Fixed();

    @Test
    void defaults() {
        var endpoint = AasEndpoint.builder("/api").submodels(provider).build();

        assertThat(endpoint.apiVersion()).isEqualTo(ApiVersion.V3_2);
        assertThat(endpoint.listErrorPolicy()).isEqualTo(ListErrorPolicy.FAIL);
        assertThat(endpoint.externalBaseUrl()).isEmpty();
        assertThat(endpoint.submodelProviders()).containsExactly(provider);
    }

    @Test
    void buildsSubmodelUrlsWithBase64UrlIdsAndPathVariables() {
        var endpoint = AasEndpoint.builder("/services/offerings/{offeringId}/versions").submodels(provider).build();
        var base = URI.create("https://slm.example.com/service-management/");

        assertThat(endpoint.serviceUrl(base, Map.of("offeringId", "42")))
                .isEqualTo("https://slm.example.com/service-management/services/offerings/42/versions");
        assertThat(endpoint.submodelUrl(base, Map.of("offeringId", "42"), "urn:x:sm?1"))
                .isEqualTo("https://slm.example.com/service-management/services/offerings/42/versions/submodels/"
                        + "dXJuOng6c20_MQ");
        var ctx = new RequestContext(ApiVersion.V3_0, URI.create("http://h:8080"), Map.of("offeringId", "7"),
                Optional.empty(), Optional.empty());
        assertThat(endpoint.submodelUrl(ctx, "a")).isEqualTo("http://h:8080/services/offerings/7/versions/submodels/YQ");
        assertThatThrownBy(() -> endpoint.submodelUrl(base, Map.of(), "a"))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("offeringId");
    }

    @Test
    void rejectsEndpointsWithoutProvidersAndRelativeExternalUrls() {
        assertThatThrownBy(() -> AasEndpoint.builder("/api").build()).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> AasEndpoint.builder("/api").externalBaseUrl(URI.create("/relative")))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
```

- [ ] **Step 2: Run them and see them fail**

Command of Task 2, Step 4. Expected: `cannot find symbol` for `BasePath`, `AasEndpoint`, `ListErrorPolicy`; `BUILD FAILURE`.

- [ ] **Step 3: Implement**

```java
package org.eclipse.slm.aas.server.core.endpoint;

/** What a list endpoint does when one of several providers fails. */
public enum ListErrorPolicy {
    /** The whole list fails with the provider's error (default). */
    FAIL,
    /** The failing provider is left out of the list and a warning is logged. */
    SKIP_AND_LOG
}
```

```java
package org.eclipse.slm.aas.server.core.endpoint;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * The base path of an endpoint, e.g. {@code /services/offerings/{offeringId}/versions}: literal segments and
 * variables that each take one whole segment. {@code ""} and {@code "/"} are the application root.
 *
 * <p><b>Internal:</b> used by {@link AasEndpoint} and the request handling; not part of the public API.
 */
public final class BasePath {

    private static final Pattern VARIABLE = Pattern.compile("\\{([A-Za-z][A-Za-z0-9_]*)}");
    private static final Pattern LITERAL = Pattern.compile("[A-Za-z0-9._~!$&'()*+,;=:@-]+");

    /** One segment: a literal or a variable name. */
    private record Segment(String literal, String variable) {
    }

    /**
     * The variables of a matched path and the number of path segments the base path consumed.
     *
     * @param variables decoded variable values in template order
     * @param consumed  number of request path segments that belong to the base path
     */
    public record Match(Map<String, String> variables, int consumed) {
    }

    private final String template;
    private final List<Segment> segments;

    private BasePath(String template, List<Segment> segments) {
        this.template = template;
        this.segments = segments;
    }

    /**
     * @throws IllegalArgumentException if the template does not start with {@code /}, ends with {@code /}, has an
     *                                  empty segment, a segment that mixes text and a variable, or a variable twice
     */
    public static BasePath parse(String template) {
        Objects.requireNonNull(template, "template");
        var normalized = template.equals("/") ? "" : template;
        if (!normalized.isEmpty() && (!normalized.startsWith("/") || normalized.endsWith("/"))) {
            throw new IllegalArgumentException("A base path starts with '/' and does not end with '/': '"
                    + template + "'");
        }
        var segments = new ArrayList<Segment>();
        var names = new ArrayList<String>();
        if (!normalized.isEmpty()) {
            for (var part : normalized.substring(1).split("/", -1)) {
                var variable = VARIABLE.matcher(part);
                if (variable.matches()) {
                    if (names.contains(variable.group(1))) {
                        throw new IllegalArgumentException("Duplicate path variable '" + variable.group(1)
                                + "' in base path '" + template + "'");
                    }
                    names.add(variable.group(1));
                    segments.add(new Segment(null, variable.group(1)));
                } else if (LITERAL.matcher(part).matches()) {
                    segments.add(new Segment(part, null));
                } else {
                    throw new IllegalArgumentException("Invalid segment '" + part + "' in base path '" + template
                            + "': use literal text or one whole {variable}");
                }
            }
        }
        return new BasePath(normalized, List.copyOf(segments));
    }

    /** The variable names in template order. */
    public List<String> variableNames() {
        return segments.stream().filter(s -> s.variable() != null).map(Segment::variable).toList();
    }

    /** Number of segments, i.e. of request path segments a match consumes. */
    public int size() {
        return segments.size();
    }

    /**
     * Matches the start of a request path.
     *
     * @param decodedSegments the decoded segments of the request path
     * @return the variables, if the path starts with this base path
     */
    public Optional<Match> match(List<String> decodedSegments) {
        if (decodedSegments.size() < segments.size()) {
            return Optional.empty();
        }
        var variables = new LinkedHashMap<String, String>();
        for (var i = 0; i < segments.size(); i++) {
            var segment = segments.get(i);
            var actual = decodedSegments.get(i);
            if (segment.literal() != null) {
                if (!segment.literal().equals(actual)) {
                    return Optional.empty();
                }
            } else {
                if (actual.isEmpty()) {
                    return Optional.empty();
                }
                variables.put(segment.variable(), actual);
            }
        }
        return Optional.of(new Match(variables, segments.size()));
    }

    /**
     * The base path with all variables replaced by their percent-encoded values.
     *
     * @throws IllegalArgumentException if a variable has no value or a blank one, so that no URL with a
     *                                  placeholder can be built
     */
    public String expand(Map<String, String> values) {
        Objects.requireNonNull(values, "values");
        var builder = new StringBuilder();
        for (var segment : segments) {
            builder.append('/');
            if (segment.literal() != null) {
                builder.append(segment.literal());
            } else {
                var value = values.get(segment.variable());
                if (value == null || value.isBlank()) {
                    throw new IllegalArgumentException("Missing value for path variable '" + segment.variable()
                            + "' of base path '" + template + "'");
                }
                builder.append(encodeSegment(value));
            }
        }
        return builder.toString();
    }

    /** Percent-encodes everything except the RFC 3986 unreserved characters. */
    static String encodeSegment(String value) {
        var builder = new StringBuilder();
        for (var b : value.getBytes(StandardCharsets.UTF_8)) {
            var c = (char) (b & 0xFF);
            if ((c >= 'A' && c <= 'Z') || (c >= 'a' && c <= 'z') || (c >= '0' && c <= '9')
                    || c == '-' || c == '.' || c == '_' || c == '~') {
                builder.append(c);
            } else {
                builder.append('%').append(String.format("%02X", b & 0xFF));
            }
        }
        return builder.toString();
    }

    @Override
    public String toString() {
        return template;
    }
}
```

```java
package org.eclipse.slm.aas.server.core.endpoint;

import org.eclipse.slm.aas.core.id.IdEncoder;
import org.eclipse.slm.aas.core.version.ApiVersion;
import org.eclipse.slm.aas.server.core.provider.RequestContext;
import org.eclipse.slm.aas.server.core.provider.SubmodelProvider;

import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * One AAS API endpoint of an application: a base path (which may contain variables), an API version and the
 * providers it serves. Immutable and thread-safe; an adapter such as {@code aas.server.spring} turns every
 * {@code AasEndpoint} bean into routes.
 *
 * <pre>{@code
 * AasEndpoint.builder("/services/offerings/{offeringId}/versions")
 *         .apiVersion(ApiVersion.V3_0)
 *         .submodels(softwareNameplate, requirements)
 *         .listErrors(ListErrorPolicy.SKIP_AND_LOG)
 *         .externalBaseUrl(URI.create("https://slm.example.com/service-management"))   // optional
 *         .build();
 * }</pre>
 *
 * <p>Phase 2 serves the Submodel Repository read profile ({@code /submodels/…}), {@code /description} and
 * {@code /serialization}; shells and concept descriptions follow in phase 3.
 */
public final class AasEndpoint {

    private final BasePath basePath;
    private final ApiVersion apiVersion;
    private final List<SubmodelProvider> submodelProviders;
    private final ListErrorPolicy listErrorPolicy;
    private final URI externalBaseUrl;

    private AasEndpoint(Builder builder) {
        this.basePath = builder.basePath;
        this.apiVersion = builder.apiVersion;
        this.submodelProviders = List.copyOf(builder.submodelProviders);
        this.listErrorPolicy = builder.listErrorPolicy;
        this.externalBaseUrl = builder.externalBaseUrl;
    }

    /**
     * Starts an endpoint.
     *
     * @param basePath the path below the application root, e.g. {@code /resources} or
     *                 {@code /services/offerings/{offeringId}/versions}; {@code ""} or {@code "/"} for the root
     * @throws IllegalArgumentException if the base path is invalid (see {@link BasePath#parse(String)})
     */
    public static Builder builder(String basePath) {
        return new Builder(BasePath.parse(basePath));
    }

    public BasePath basePath() {
        return basePath;
    }

    public ApiVersion apiVersion() {
        return apiVersion;
    }

    /** The submodel providers in registration order (the first that handles an id wins). */
    public List<SubmodelProvider> submodelProviders() {
        return submodelProviders;
    }

    public ListErrorPolicy listErrorPolicy() {
        return listErrorPolicy;
    }

    /** The configured external base URL; if empty, the adapter derives it from each request. */
    public Optional<URI> externalBaseUrl() {
        return Optional.ofNullable(externalBaseUrl);
    }

    /**
     * The URL of the endpoint itself, e.g. {@code https://host/app/services/offerings/42/versions}.
     *
     * @param baseUrl       the application root as the client sees it (e.g. {@link RequestContext#externalBaseUrl()})
     * @param pathVariables values of all base path variables
     * @throws IllegalArgumentException if a path variable is missing
     */
    public String serviceUrl(URI baseUrl, Map<String, String> pathVariables) {
        Objects.requireNonNull(baseUrl, "baseUrl");
        var root = baseUrl.toString();
        while (root.endsWith("/")) {
            root = root.substring(0, root.length() - 1);
        }
        return root + basePath.expand(pathVariables);
    }

    /**
     * The URL of a submodel in this endpoint's Submodel Repository: {@code serviceUrl + /submodels/<Base64URL(id)>};
     * for submodel descriptors and links.
     *
     * @throws IllegalArgumentException if a path variable is missing or the id is blank
     */
    public String submodelUrl(URI baseUrl, Map<String, String> pathVariables, String submodelId) {
        return serviceUrl(baseUrl, pathVariables) + "/submodels/" + IdEncoder.encode(submodelId);
    }

    /** {@link #submodelUrl(URI, Map, String)} with the base URL and path variables of the current request. */
    public String submodelUrl(RequestContext ctx, String submodelId) {
        return submodelUrl(ctx.externalBaseUrl(), ctx.pathVariables(), submodelId);
    }

    @Override
    public String toString() {
        return "AasEndpoint{" + (basePath.toString().isEmpty() ? "/" : basePath) + ", " + apiVersion
                + ", submodelProviders=" + submodelProviders.size() + "}";
    }

    /** Builder of {@link AasEndpoint}. */
    public static final class Builder {

        private final BasePath basePath;
        private ApiVersion apiVersion = ApiVersion.latest();
        private final List<SubmodelProvider> submodelProviders = new ArrayList<>();
        private ListErrorPolicy listErrorPolicy = ListErrorPolicy.FAIL;
        private URI externalBaseUrl;

        private Builder(BasePath basePath) {
            this.basePath = basePath;
        }

        /** The API version this endpoint serves; default {@link ApiVersion#latest()} (V3.2). */
        public Builder apiVersion(ApiVersion apiVersion) {
            this.apiVersion = Objects.requireNonNull(apiVersion, "apiVersion");
            return this;
        }

        /** Adds submodel providers; the order is the routing order. */
        public Builder submodels(SubmodelProvider... providers) {
            return submodels(List.of(providers));
        }

        /** Adds submodel providers; the order is the routing order. */
        public Builder submodels(List<? extends SubmodelProvider> providers) {
            providers.forEach(p -> submodelProviders.add(Objects.requireNonNull(p, "provider")));
            return this;
        }

        /** What list endpoints do when a provider fails; default {@link ListErrorPolicy#FAIL}. */
        public Builder listErrors(ListErrorPolicy policy) {
            this.listErrorPolicy = Objects.requireNonNull(policy, "policy");
            return this;
        }

        /**
         * The application root as clients see it, e.g. {@code https://slm.example.com/service-management}; used
         * instead of the request URL for {@link RequestContext#externalBaseUrl()}. Must be absolute.
         */
        public Builder externalBaseUrl(URI externalBaseUrl) {
            Objects.requireNonNull(externalBaseUrl, "externalBaseUrl");
            if (!externalBaseUrl.isAbsolute() || externalBaseUrl.getRawQuery() != null
                    || externalBaseUrl.getRawFragment() != null) {
                throw new IllegalArgumentException("externalBaseUrl must be absolute, without query and fragment: "
                        + externalBaseUrl);
            }
            this.externalBaseUrl = externalBaseUrl;
            return this;
        }

        /**
         * @throws IllegalStateException if no provider is registered
         */
        public AasEndpoint build() {
            if (submodelProviders.isEmpty()) {
                throw new IllegalStateException("An AasEndpoint needs at least one provider: " + basePath);
            }
            return new AasEndpoint(this);
        }
    }
}
```

- [ ] **Step 4: Run the tests**

Command of Task 2, Step 8. Expected: `Tests run: 44, Failures: 0, Errors: 0, Skipped: 0`, `BUILD SUCCESS`.

- [ ] **Step 5: Commit**

```bash
git add aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/endpoint \
        aas.server/aas.server.core/src/test/java/org/eclipse/slm/aas/server/core/endpoint \
        aas.server/aas.server.core/src/test/java/org/eclipse/slm/aas/server/core/testing/TestProviders.java
git commit -m "feat(server): Add AasEndpoint with base-path variables and URL building"
```

### Task 5: Views, references and idShort paths

**Files:**
- Create in `…/server/core/model/`: `ElementTree.java`, `Views.java`, `References.java`, `IdShortPaths.java`
- Test: `…/model/ViewsTest.java`, `ReferencesAndPathsTest.java`

- [ ] **Step 1: Write the failing tests**

```java
package org.eclipse.slm.aas.server.core.model;

import org.eclipse.digitaltwin.aas4j.v3.model.Blob;
import org.eclipse.digitaltwin.aas4j.v3.model.Entity;
import org.eclipse.digitaltwin.aas4j.v3.model.Operation;
import org.eclipse.digitaltwin.aas4j.v3.model.Property;
import org.eclipse.digitaltwin.aas4j.v3.model.Range;
import org.eclipse.digitaltwin.aas4j.v3.model.SubmodelElement;
import org.eclipse.digitaltwin.aas4j.v3.model.SubmodelElementCollection;
import org.eclipse.digitaltwin.aas4j.v3.model.SubmodelElementList;
import org.eclipse.slm.aas.core.modifier.Modifiers.Extent;
import org.eclipse.slm.aas.core.modifier.Modifiers.Level;
import org.eclipse.slm.aas.server.core.provider.IdShortPath;
import org.eclipse.slm.aas.server.core.testing.TestSubmodels;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class ViewsTest {

    private final org.eclipse.digitaltwin.aas4j.v3.model.Submodel submodel = TestSubmodels.nameplate();

    private SubmodelElement element(org.eclipse.digitaltwin.aas4j.v3.model.Submodel s, String path) {
        return IdShortPath.parse(path).find(s).orElseThrow();
    }

    @Test
    void deepKeepsEverythingAndNeverModifiesTheOriginal() {
        var copy = Views.withModifiers(submodel, null, Extent.WITH_BLOB_VALUE);

        assertThat(copy).isEqualTo(submodel).isNotSameAs(submodel);
    }

    @Test
    void coreOnASubmodelDropsTheChildrenOfTopLevelElements() {
        var core = Views.withModifiers(submodel, Level.CORE, Extent.WITH_BLOB_VALUE);

        assertThat(core.getSubmodelElements()).hasSize(submodel.getSubmodelElements().size());
        assertThat(((SubmodelElementCollection) element(core, "Nameplate")).getValue()).isEmpty();
        assertThat(((SubmodelElementList) element(core, "Readings")).getValue()).isEmpty();
        assertThat(((Entity) element(core, "Device")).getStatements()).isEmpty();
        assertThat(((SubmodelElementCollection) element(submodel, "Nameplate")).getValue()).hasSize(2);
    }

    @Test
    void coreOnAnElementKeepsItsDirectChildrenOnly() {
        var core = (SubmodelElementCollection) Views.withModifiers(element(submodel, "Nameplate"), Level.CORE, null);

        assertThat(core.getValue()).extracting(SubmodelElement::getIdShort).containsExactly("Serial", "Address");
        assertThat(((SubmodelElementCollection) core.getValue().get(1)).getValue()).isEmpty();
    }

    @Test
    void withoutBlobValueIsTheDefaultAndReachesOperationVariables() {
        var withoutBlob = Views.withModifiers(submodel, null, null);
        var withBlob = Views.withModifiers(submodel, null, Extent.WITH_BLOB_VALUE);

        assertThat(((Blob) element(withoutBlob, "Image")).getValue()).isNull();
        assertThat(((Blob) element(withoutBlob, "Image")).getContentType()).isEqualTo("image/png");
        assertThat(((Blob) element(withBlob, "Image")).getValue()).isNotNull();
    }

    @Test
    void metadataLeavesOutTheValueAttributes() {
        assertThat(Views.metadata(submodel).getSubmodelElements()).isEmpty();
        assertThat(Views.metadata(submodel).getSemanticId()).isEqualTo(submodel.getSemanticId());

        var property = (Property) Views.metadata(element(submodel, "Temperature"));
        assertThat(property.getValue()).isNull();
        assertThat(property.getValueType()).isEqualTo(((Property) element(submodel, "Temperature")).getValueType());
        var range = (Range) Views.metadata(element(submodel, "Limits"));
        assertThat(range.getMin()).isNull();
        assertThat(range.getMax()).isNull();
        var entity = (Entity) Views.metadata(element(submodel, "Device"));
        assertThat(entity.getStatements()).isEmpty();
        assertThat(entity.getEntityType()).isNull();
        assertThat(entity.getGlobalAssetId()).isNull();
        var blob = (Blob) Views.metadata(element(submodel, "Image"));
        assertThat(blob.getValue()).isNull();
        assertThat(blob.getContentType()).isNull();
        assertThat(((Operation) Views.metadata(element(submodel, "Reset"))).getInputVariables()).isEmpty();
        assertThat(((SubmodelElementList) Views.metadata(element(submodel, "Readings"))).getValue()).isEmpty();
    }
}
```

```java
package org.eclipse.slm.aas.server.core.model;

import org.eclipse.digitaltwin.aas4j.v3.model.Key;
import org.eclipse.digitaltwin.aas4j.v3.model.KeyTypes;
import org.eclipse.digitaltwin.aas4j.v3.model.ReferenceTypes;
import org.eclipse.slm.aas.core.modifier.Modifiers.Level;
import org.eclipse.slm.aas.server.core.provider.IdShortPath;
import org.eclipse.slm.aas.server.core.testing.TestSubmodels;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

class ReferencesAndPathsTest {

    private final org.eclipse.digitaltwin.aas4j.v3.model.Submodel submodel = TestSubmodels.nameplate();

    @Test
    void submodelReferenceIsAModelReferenceWithOneKey() {
        var reference = References.ofSubmodel("urn:x");

        assertThat(reference.getType()).isEqualTo(ReferenceTypes.MODEL_REFERENCE);
        assertThat(reference.getKeys()).extracting(Key::getType, Key::getValue)
                .containsExactly(tuple(KeyTypes.SUBMODEL, "urn:x"));
    }

    @Test
    void elementReferenceFollowsThePathWithTypedKeysAndIndices() {
        var nested = IdShortPath.parse("Nameplate.Address.City");
        var item = IdShortPath.parse("Readings[1]");

        assertThat(References.ofElement(submodel.getId(), nested, nested.resolve(submodel).orElseThrow()).getKeys())
                .extracting(Key::getType, Key::getValue)
                .containsExactly(tuple(KeyTypes.SUBMODEL, "urn:test:sm:nameplate"),
                        tuple(KeyTypes.SUBMODEL_ELEMENT_COLLECTION, "Nameplate"),
                        tuple(KeyTypes.SUBMODEL_ELEMENT_COLLECTION, "Address"), tuple(KeyTypes.PROPERTY, "City"));
        assertThat(References.ofElement(submodel.getId(), item, item.resolve(submodel).orElseThrow()).getKeys())
                .extracting(Key::getType, Key::getValue)
                .containsExactly(tuple(KeyTypes.SUBMODEL, "urn:test:sm:nameplate"),
                        tuple(KeyTypes.SUBMODEL_ELEMENT_LIST, "Readings"), tuple(KeyTypes.PROPERTY, "1"));
    }

    @Test
    void submodelPathsListEveryElementDeepOrTheTopLevelForCore() {
        assertThat(IdShortPaths.of(submodel, null)).containsExactly("Temperature", "Name", "Limits", "Nameplate",
                "Nameplate.Serial", "Nameplate.Address", "Nameplate.Address.City", "Readings", "Readings[0]",
                "Readings[1]", "Device", "Device.Status", "Image", "Reset");
        assertThat(IdShortPaths.of(submodel, Level.CORE)).containsExactly("Temperature", "Name", "Limits",
                "Nameplate", "Readings", "Device", "Image", "Reset");
    }

    @Test
    void elementPathsStartWithTheElementItself() {
        var path = IdShortPath.parse("Nameplate");
        var element = path.find(submodel).orElseThrow();

        assertThat(IdShortPaths.of(element, path, Level.DEEP)).containsExactly("Nameplate", "Nameplate.Serial",
                "Nameplate.Address", "Nameplate.Address.City");
        assertThat(IdShortPaths.of(element, path, Level.CORE)).containsExactly("Nameplate", "Nameplate.Serial",
                "Nameplate.Address");
    }
}
```

- [ ] **Step 2: Run them and see them fail**

Command of Task 2, Step 4. Expected: `cannot find symbol` for `Views`, `References`, `IdShortPaths`; `BUILD FAILURE`.

- [ ] **Step 3: Implement**

```java
package org.eclipse.slm.aas.server.core.model;

import org.eclipse.digitaltwin.aas4j.v3.model.AnnotatedRelationshipElement;
import org.eclipse.digitaltwin.aas4j.v3.model.Entity;
import org.eclipse.digitaltwin.aas4j.v3.model.Operation;
import org.eclipse.digitaltwin.aas4j.v3.model.OperationVariable;
import org.eclipse.digitaltwin.aas4j.v3.model.SubmodelElement;
import org.eclipse.digitaltwin.aas4j.v3.model.SubmodelElementCollection;
import org.eclipse.digitaltwin.aas4j.v3.model.SubmodelElementList;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * The child structure of submodel elements: the children of collections ({@code value}), lists ({@code value}),
 * entities ({@code statements}) and annotated relationships ({@code annotations}). Operation variables are not
 * children in this sense (they are the operation's signature), but {@link #variableValues(SubmodelElement)} reaches
 * them for the {@code extent} modifier.
 *
 * <p><b>Internal:</b> used by the server core; not part of the public API and may change without notice.
 */
public final class ElementTree {

    private ElementTree() {
    }

    /** The children of an element, in model order; empty for elements without children. */
    public static List<SubmodelElement> children(SubmodelElement element) {
        Objects.requireNonNull(element, "element");
        var children = switch (element) {
            case SubmodelElementCollection collection -> collection.getValue();
            case SubmodelElementList list -> list.getValue();
            case Entity entity -> entity.getStatements();
            case AnnotatedRelationshipElement relationship -> relationship.getAnnotations();
            default -> null;
        };
        return children == null ? List.of()
                : children.stream().filter(Objects::nonNull).<SubmodelElement>map(c -> c).toList();
    }

    /** Removes all children of an element (in place; call it on a copy). */
    public static void removeChildren(SubmodelElement element) {
        switch (element) {
            case SubmodelElementCollection collection -> collection.setValue(new ArrayList<>());
            case SubmodelElementList list -> list.setValue(new ArrayList<>());
            case Entity entity -> entity.setStatements(new ArrayList<>());
            case AnnotatedRelationshipElement relationship -> relationship.setAnnotations(new ArrayList<>());
            default -> {
            }
        }
    }

    /** Whether the element is a list, whose children are addressed by index instead of idShort. */
    public static boolean isList(SubmodelElement element) {
        return element instanceof SubmodelElementList;
    }

    /** The values of an operation's input, output and in-output variables; empty for other elements. */
    public static List<SubmodelElement> variableValues(SubmodelElement element) {
        if (!(element instanceof Operation operation)) {
            return List.of();
        }
        var values = new ArrayList<SubmodelElement>();
        for (var variables : List.of(nonNull(operation.getInputVariables()), nonNull(operation.getOutputVariables()),
                nonNull(operation.getInoutputVariables()))) {
            variables.stream().map(OperationVariable::getValue).filter(Objects::nonNull).forEach(values::add);
        }
        return values;
    }

    private static List<OperationVariable> nonNull(List<OperationVariable> variables) {
        return variables == null ? List.of() : variables;
    }
}
```

```java
package org.eclipse.slm.aas.server.core.model;

import org.eclipse.digitaltwin.aas4j.v3.model.AnnotatedRelationshipElement;
import org.eclipse.digitaltwin.aas4j.v3.model.BasicEventElement;
import org.eclipse.digitaltwin.aas4j.v3.model.Blob;
import org.eclipse.digitaltwin.aas4j.v3.model.Entity;
import org.eclipse.digitaltwin.aas4j.v3.model.File;
import org.eclipse.digitaltwin.aas4j.v3.model.MultiLanguageProperty;
import org.eclipse.digitaltwin.aas4j.v3.model.Operation;
import org.eclipse.digitaltwin.aas4j.v3.model.Property;
import org.eclipse.digitaltwin.aas4j.v3.model.Range;
import org.eclipse.digitaltwin.aas4j.v3.model.ReferenceElement;
import org.eclipse.digitaltwin.aas4j.v3.model.RelationshipElement;
import org.eclipse.digitaltwin.aas4j.v3.model.Submodel;
import org.eclipse.digitaltwin.aas4j.v3.model.SubmodelElement;
import org.eclipse.digitaltwin.aas4j.v3.model.SubmodelElementCollection;
import org.eclipse.digitaltwin.aas4j.v3.model.SubmodelElementList;
import org.eclipse.slm.aas.core.modifier.Modifiers.Extent;
import org.eclipse.slm.aas.core.modifier.Modifiers.Level;
import org.eclipse.slm.aas.server.core.json.AasServerJson;

import java.util.ArrayList;

/**
 * The representations of submodels and elements that the server derives from what a provider returned. Every
 * method works on a deep copy and never modifies its argument.
 *
 * <ul>
 *   <li>{@code level=core}: the object and its direct children; the children of those children (collection and list
 *   items, entity statements, relationship annotations) are left out. {@code deep} (default) keeps everything.</li>
 *   <li>{@code extent=withoutBlobValue} (default): the {@code value} of every Blob is left out, also inside operation
 *   variables; {@code withBlobValue} keeps it.</li>
 *   <li>{@code $metadata}: the attributes the specification's {@code …Metadata} schemas leave out are removed
 *   (identical in V3.0.4, V3.1.3 and V3.2.0): Submodel {@code submodelElements}; Property and MultiLanguageProperty
 *   {@code value}, {@code valueId}; Range {@code min}, {@code max}; File and Blob {@code value},
 *   {@code contentType}; ReferenceElement {@code value}; RelationshipElement {@code first}, {@code second};
 *   AnnotatedRelationshipElement also {@code annotations}; Entity {@code statements}, {@code entityType},
 *   {@code globalAssetId}, {@code specificAssetIds}; collection and list {@code value}; BasicEventElement
 *   {@code observed}; Operation its variables; Capability nothing.</li>
 * </ul>
 *
 * <p><b>Internal:</b> used by the server core; not part of the public API and may change without notice.
 */
public final class Views {

    private Views() {
    }

    /** A copy of the submodel with {@code level} and {@code extent} applied ({@code null}: the defaults). */
    public static Submodel withModifiers(Submodel submodel, Level level, Extent extent) {
        var copy = AasServerJson.shared().copy(submodel, Submodel.class);
        var elements = copy.getSubmodelElements() == null ? java.util.List.<SubmodelElement>of()
                : copy.getSubmodelElements();
        if (level == Level.CORE) {
            elements.forEach(ElementTree::removeChildren);
        }
        if (extent != Extent.WITH_BLOB_VALUE) {
            elements.forEach(Views::removeBlobValues);
        }
        return copy;
    }

    /** A copy of the element with {@code level} and {@code extent} applied ({@code null}: the defaults). */
    public static SubmodelElement withModifiers(SubmodelElement element, Level level, Extent extent) {
        var copy = AasServerJson.shared().copy(element, SubmodelElement.class);
        if (level == Level.CORE) {
            ElementTree.children(copy).forEach(ElementTree::removeChildren);
        }
        if (extent != Extent.WITH_BLOB_VALUE) {
            removeBlobValues(copy);
        }
        return copy;
    }

    /** The {@code $metadata} representation of a submodel: a copy without its elements. */
    public static Submodel metadata(Submodel submodel) {
        var copy = AasServerJson.shared().copy(submodel, Submodel.class);
        copy.setSubmodelElements(new ArrayList<>());
        return copy;
    }

    /** The {@code $metadata} representation of an element (see the class description). */
    public static SubmodelElement metadata(SubmodelElement element) {
        var copy = AasServerJson.shared().copy(element, SubmodelElement.class);
        switch (copy) {
            case Property p -> {
                p.setValue(null);
                p.setValueId(null);
            }
            case MultiLanguageProperty p -> {
                p.setValue(new ArrayList<>());
                p.setValueId(null);
            }
            case Range r -> {
                r.setMin(null);
                r.setMax(null);
            }
            case File f -> {
                f.setValue(null);
                f.setContentType(null);
            }
            case Blob b -> {
                b.setValue(null);
                b.setContentType(null);
            }
            case ReferenceElement r -> r.setValue(null);
            case AnnotatedRelationshipElement r -> {
                r.setFirst(null);
                r.setSecond(null);
                r.setAnnotations(new ArrayList<>());
            }
            case RelationshipElement r -> {
                r.setFirst(null);
                r.setSecond(null);
            }
            case Entity e -> {
                e.setStatements(new ArrayList<>());
                e.setEntityType(null);
                e.setGlobalAssetId(null);
                e.setSpecificAssetIds(new ArrayList<>());
            }
            case SubmodelElementCollection c -> c.setValue(new ArrayList<>());
            case SubmodelElementList l -> l.setValue(new ArrayList<>());
            case BasicEventElement b -> b.setObserved(null);
            case Operation o -> {
                o.setInputVariables(new ArrayList<>());
                o.setOutputVariables(new ArrayList<>());
                o.setInoutputVariables(new ArrayList<>());
            }
            default -> {
            }
        }
        return copy;
    }

    private static void removeBlobValues(SubmodelElement element) {
        if (element instanceof Blob blob) {
            blob.setValue(null);
        }
        ElementTree.children(element).forEach(Views::removeBlobValues);
        ElementTree.variableValues(element).forEach(Views::removeBlobValues);
    }
}
```

```java
package org.eclipse.slm.aas.server.core.model;

import org.eclipse.digitaltwin.aas4j.v3.model.AnnotatedRelationshipElement;
import org.eclipse.digitaltwin.aas4j.v3.model.BasicEventElement;
import org.eclipse.digitaltwin.aas4j.v3.model.Blob;
import org.eclipse.digitaltwin.aas4j.v3.model.Capability;
import org.eclipse.digitaltwin.aas4j.v3.model.Entity;
import org.eclipse.digitaltwin.aas4j.v3.model.File;
import org.eclipse.digitaltwin.aas4j.v3.model.Key;
import org.eclipse.digitaltwin.aas4j.v3.model.KeyTypes;
import org.eclipse.digitaltwin.aas4j.v3.model.MultiLanguageProperty;
import org.eclipse.digitaltwin.aas4j.v3.model.Operation;
import org.eclipse.digitaltwin.aas4j.v3.model.Property;
import org.eclipse.digitaltwin.aas4j.v3.model.Range;
import org.eclipse.digitaltwin.aas4j.v3.model.Reference;
import org.eclipse.digitaltwin.aas4j.v3.model.ReferenceElement;
import org.eclipse.digitaltwin.aas4j.v3.model.ReferenceTypes;
import org.eclipse.digitaltwin.aas4j.v3.model.RelationshipElement;
import org.eclipse.digitaltwin.aas4j.v3.model.SubmodelElement;
import org.eclipse.digitaltwin.aas4j.v3.model.SubmodelElementCollection;
import org.eclipse.digitaltwin.aas4j.v3.model.SubmodelElementList;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultKey;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultReference;
import org.eclipse.slm.aas.server.core.provider.IdShortPath;

import java.util.ArrayList;
import java.util.List;

/**
 * The {@code $reference} representation: a {@code ModelReference} whose first key is the submodel and whose further
 * keys follow the idShort path, typed by the element (e.g. {@code SubmodelElementCollection}, {@code Property});
 * list items are keyed by their index.
 *
 * <p><b>Internal:</b> used by the server core; not part of the public API and may change without notice.
 */
public final class References {

    private References() {
    }

    /** The reference of a submodel: one key {@code Submodel} with its id. */
    public static Reference ofSubmodel(String submodelId) {
        return new DefaultReference.Builder()
                .type(ReferenceTypes.MODEL_REFERENCE)
                .keys(key(KeyTypes.SUBMODEL, submodelId))
                .build();
    }

    /**
     * The reference of an element.
     *
     * @param submodelId the submodel id
     * @param path       the element's idShort path
     * @param chain      the elements along the path, as {@link IdShortPath#resolve} returns them
     */
    public static Reference ofElement(String submodelId, IdShortPath path, List<SubmodelElement> chain) {
        if (chain.size() != path.segments().size()) {
            throw new IllegalArgumentException("chain and path differ in length");
        }
        var keys = new ArrayList<Key>();
        keys.add(key(KeyTypes.SUBMODEL, submodelId));
        for (var i = 0; i < chain.size(); i++) {
            var value = switch (path.segments().get(i)) {
                case IdShortPath.Key k -> k.idShort();
                case IdShortPath.Index index -> String.valueOf(index.index());
            };
            keys.add(key(keyType(chain.get(i)), value));
        }
        return new DefaultReference.Builder().type(ReferenceTypes.MODEL_REFERENCE).keys(keys).build();
    }

    static KeyTypes keyType(SubmodelElement element) {
        return switch (element) {
            case AnnotatedRelationshipElement e -> KeyTypes.ANNOTATED_RELATIONSHIP_ELEMENT;
            case RelationshipElement e -> KeyTypes.RELATIONSHIP_ELEMENT;
            case BasicEventElement e -> KeyTypes.BASIC_EVENT_ELEMENT;
            case Blob e -> KeyTypes.BLOB;
            case Capability e -> KeyTypes.CAPABILITY;
            case Entity e -> KeyTypes.ENTITY;
            case File e -> KeyTypes.FILE;
            case MultiLanguageProperty e -> KeyTypes.MULTI_LANGUAGE_PROPERTY;
            case Operation e -> KeyTypes.OPERATION;
            case Property e -> KeyTypes.PROPERTY;
            case Range e -> KeyTypes.RANGE;
            case ReferenceElement e -> KeyTypes.REFERENCE_ELEMENT;
            case SubmodelElementCollection e -> KeyTypes.SUBMODEL_ELEMENT_COLLECTION;
            case SubmodelElementList e -> KeyTypes.SUBMODEL_ELEMENT_LIST;
            default -> KeyTypes.SUBMODEL_ELEMENT;
        };
    }

    private static Key key(KeyTypes type, String value) {
        return new DefaultKey.Builder().type(type).value(value).build();
    }
}
```

```java
package org.eclipse.slm.aas.server.core.model;

import org.eclipse.digitaltwin.aas4j.v3.model.Submodel;
import org.eclipse.digitaltwin.aas4j.v3.model.SubmodelElement;
import org.eclipse.slm.aas.core.modifier.Modifiers.Level;
import org.eclipse.slm.aas.server.core.provider.IdShortPath;

import java.util.ArrayList;
import java.util.List;

/**
 * The {@code $path} representation: the idShort paths of a submodel's or an element's tree, in model order (an
 * element before its children). {@code level=deep} (default) lists all descendants, {@code core} only the direct
 * children. Children without idShort outside of lists are skipped; list items use their index.
 *
 * <p><b>Internal:</b> used by the server core; not part of the public API and may change without notice.
 */
public final class IdShortPaths {

    private IdShortPaths() {
    }

    /** The paths of all elements of a submodel ({@code core}: only the top-level elements). */
    public static List<String> of(Submodel submodel, Level level) {
        var paths = new ArrayList<String>();
        var elements = submodel.getSubmodelElements() == null ? List.<SubmodelElement>of()
                : submodel.getSubmodelElements();
        for (var element : elements) {
            if (element != null && element.getIdShort() != null) {
                var path = new IdShortPath(List.of(new IdShortPath.Key(element.getIdShort())));
                paths.add(path.toString());
                if (level != Level.CORE) {
                    addDescendants(element, path, true, paths);
                }
            }
        }
        return paths;
    }

    /** The path of an element followed by those of its children ({@code core}) or all descendants. */
    public static List<String> of(SubmodelElement element, IdShortPath path, Level level) {
        var paths = new ArrayList<String>();
        paths.add(path.toString());
        addDescendants(element, path, level != Level.CORE, paths);
        return paths;
    }

    private static void addDescendants(SubmodelElement element, IdShortPath path, boolean deep, List<String> paths) {
        var children = ElementTree.children(element);
        for (var i = 0; i < children.size(); i++) {
            var child = children.get(i);
            IdShortPath childPath;
            if (ElementTree.isList(element)) {
                childPath = path.item(i);
            } else if (child.getIdShort() != null) {
                childPath = path.child(child.getIdShort());
            } else {
                continue;
            }
            paths.add(childPath.toString());
            if (deep) {
                addDescendants(child, childPath, true, paths);
            }
        }
    }
}
```

- [ ] **Step 4: Run the tests**

Command of Task 2, Step 8. Expected: `Tests run: 53, Failures: 0, Errors: 0, Skipped: 0`, `BUILD SUCCESS`.

- [ ] **Step 5: Commit**

```bash
git add aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/model \
        aas.server/aas.server.core/src/test/java/org/eclipse/slm/aas/server/core/model
git commit -m "feat(server): Derive level, extent, metadata, reference and path views"
```

### Task 6: Routes and modifier rules

**Files:**
- Create in `…/server/core/routing/`: `Representation.java`, `RouteKind.java`, `Route.java`, `RouteParser.java`, `ModifierRules.java`
- Test: `…/routing/RouteParserTest.java`, `ModifierRulesTest.java`

- [ ] **Step 1: Write the failing tests**

```java
package org.eclipse.slm.aas.server.core.routing;

import org.eclipse.slm.aas.core.version.ApiVersion;
import org.eclipse.slm.aas.server.core.error.BadRequestException;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class RouteParserTest {

    private static final String ID = "dXJuOng"; // urn:x

    private final RouteParser v30 = new RouteParser(ApiVersion.V3_0);
    private final RouteParser v32 = new RouteParser(ApiVersion.V3_2);

    private static List<String> path(String path) {
        return Arrays.asList(path.split("/"));
    }

    private Route parse(RouteParser parser, String path) {
        return parser.parse(path(path)).orElseThrow(() -> new AssertionError("no route for " + path));
    }

    @Test
    void parsesTheRepositoryAndServiceRoutes() {
        assertThat(parse(v30, "description").kind()).isEqualTo(RouteKind.DESCRIPTION);
        assertThat(parse(v30, "serialization").kind()).isEqualTo(RouteKind.SERIALIZATION);
        assertThat(parse(v30, "submodels")).isEqualTo(new Route(RouteKind.SUBMODELS, Representation.NORMAL, null, null));
        assertThat(parse(v30, "submodels/$path").representation()).isEqualTo(Representation.PATH);
        assertThat(parse(v30, "submodels/" + ID)).isEqualTo(new Route(RouteKind.SUBMODEL, Representation.NORMAL,
                "urn:x", null));
        assertThat(parse(v30, "submodels/" + ID + "/$metadata").representation()).isEqualTo(Representation.METADATA);
        assertThat(parse(v30, "submodels/" + ID + "/submodel-elements").kind()).isEqualTo(RouteKind.ELEMENTS);
        assertThat(parse(v30, "submodels/" + ID + "/submodel-elements/$reference"))
                .isEqualTo(new Route(RouteKind.ELEMENTS, Representation.REFERENCE, "urn:x", null));
        var element = parse(v30, "submodels/" + ID + "/submodel-elements/A.B[2]/$value");
        assertThat(element.kind()).isEqualTo(RouteKind.ELEMENT);
        assertThat(element.idShortPath()).hasToString("A.B[2]");
        assertThat(element.representation()).isEqualTo(Representation.VALUE);
    }

    @Test
    void parsesTheRoutesOfLaterPhases() {
        var base = "submodels/" + ID + "/submodel-elements/Op";
        assertThat(parse(v30, base + "/attachment").kind()).isEqualTo(RouteKind.ATTACHMENT);
        assertThat(parse(v30, base + "/invoke").kind()).isEqualTo(RouteKind.INVOKE);
        assertThat(parse(v30, base + "/invoke-async/$value").kind()).isEqualTo(RouteKind.INVOKE);
        assertThat(parse(v30, base + "/operation-status/h1").kind()).isEqualTo(RouteKind.OPERATION_STATUS);
        assertThat(parse(v30, base + "/operation-results/h1/$value").kind()).isEqualTo(RouteKind.OPERATION_RESULT);
        assertThat(parse(v32, "submodels/$recent-changes").kind()).isEqualTo(RouteKind.SUBMODELS_RECENT_CHANGES);
        assertThat(parse(v32, "submodels/" + ID + "/$signed").kind()).isEqualTo(RouteKind.SUBMODEL_SIGNED);
        assertThat(parse(v32, "query/submodels").kind()).isEqualTo(RouteKind.QUERY_SUBMODELS);
    }

    @Test
    void routesOfLaterVersionsAreUnknownOnOlderEndpoints() {
        assertThat(v30.parse(path("query/submodels"))).isEmpty();
        assertThat(v30.parse(path("submodels/" + ID + "/$history"))).isEmpty();
        assertThat(new RouteParser(ApiVersion.V3_1).parse(path("query/submodels"))).isPresent();
    }

    @Test
    void unknownPathsHaveNoRoute() {
        for (var unknown : List.of("shells", "submodels/" + ID + "/other", "submodels/$value/x",
                "submodels/" + ID + "/submodel-elements/A/$value/x", "description/x")) {
            assertThat(v32.parse(path(unknown))).as(unknown).isEmpty();
        }
    }

    @Test
    void malformedIdsAndPathsAreBadRequests() {
        assertThatThrownBy(() -> v30.parse(path("submodels/not+base64"))).isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> v30.parse(path("submodels/" + ID + "/submodel-elements/a b")))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("Invalid idShort path");
    }

    @Test
    void dispositionsFollowTheSpecificationMethods() {
        var submodels = parse(v30, "submodels");
        assertThat(submodels.disposition("GET")).isEqualTo(Route.Disposition.SERVE);
        assertThat(submodels.disposition("POST")).isEqualTo(Route.Disposition.NOT_IMPLEMENTED);
        assertThat(submodels.disposition("DELETE")).isEqualTo(Route.Disposition.NOT_ALLOWED);
        var value = parse(v30, "submodels/" + ID + "/$value");
        assertThat(value.disposition("PATCH")).isEqualTo(Route.Disposition.NOT_IMPLEMENTED);
        assertThat(value.disposition("PUT")).isEqualTo(Route.Disposition.NOT_ALLOWED);
        assertThat(parse(v30, "submodels/" + ID + "/submodel-elements/F/attachment").disposition("GET"))
                .isEqualTo(Route.Disposition.NOT_IMPLEMENTED);
    }
}
```

```java
package org.eclipse.slm.aas.server.core.routing;

import org.eclipse.slm.aas.core.modifier.Modifiers;
import org.eclipse.slm.aas.core.modifier.Modifiers.Extent;
import org.eclipse.slm.aas.core.modifier.Modifiers.Level;
import org.eclipse.slm.aas.server.core.error.BadRequestException;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ModifierRulesTest {

    private static Route route(RouteKind kind, Representation representation) {
        return new Route(kind, representation, kind == RouteKind.SUBMODELS ? null : "urn:x", null);
    }

    private static Modifiers parse(Route route, String level, String extent) {
        var query = new java.util.HashMap<String, List<String>>();
        if (level != null) {
            query.put("level", List.of(level));
        }
        if (extent != null) {
            query.put("extent", List.of(extent));
        }
        return ModifierRules.parse(route, query, "GET");
    }

    @Test
    void normalAndValueAcceptLevelAndExtent() {
        for (var kind : List.of(RouteKind.SUBMODELS, RouteKind.SUBMODEL, RouteKind.ELEMENTS, RouteKind.ELEMENT)) {
            for (var representation : List.of(Representation.NORMAL, Representation.VALUE)) {
                assertThat(parse(route(kind, representation), "core", "withBlobValue"))
                        .isEqualTo(new Modifiers(Level.CORE, Extent.WITH_BLOB_VALUE));
            }
        }
        assertThat(parse(route(RouteKind.SUBMODEL, Representation.NORMAL), null, null)).isEqualTo(Modifiers.defaults());
    }

    @Test
    void metadataAcceptsNothingAndPathOnlyLevel() {
        assertThatThrownBy(() -> parse(route(RouteKind.SUBMODEL, Representation.METADATA), "core", null))
                .isInstanceOf(BadRequestException.class).hasMessageContaining("does not accept level=core");
        assertThatThrownBy(() -> parse(route(RouteKind.ELEMENTS, Representation.METADATA), null, "withBlobValue"))
                .isInstanceOf(BadRequestException.class);
        assertThat(parse(route(RouteKind.ELEMENT, Representation.PATH), "core", null).level()).isEqualTo(Level.CORE);
        assertThatThrownBy(() -> parse(route(RouteKind.SUBMODEL, Representation.PATH), null, "withBlobValue"))
                .isInstanceOf(BadRequestException.class).hasMessageContaining("extent");
    }

    @Test
    void referenceListsAcceptOnlyCoreAndSingleReferencesNothing() {
        assertThat(parse(route(RouteKind.SUBMODELS, Representation.REFERENCE), "core", null).level())
                .isEqualTo(Level.CORE);
        assertThatThrownBy(() -> parse(route(RouteKind.ELEMENTS, Representation.REFERENCE), "deep", null))
                .isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> parse(route(RouteKind.SUBMODEL, Representation.REFERENCE), "core", null))
                .isInstanceOf(BadRequestException.class);
    }

    @Test
    void unknownAndRepeatedValuesAreBadRequests() {
        var normal = route(RouteKind.SUBMODEL, Representation.NORMAL);
        assertThatThrownBy(() -> parse(normal, "Deep", null)).isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> parse(normal, null, "all")).isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> ModifierRules.parse(normal, Map.of("level", List.of("deep", "core")), "GET"))
                .isInstanceOf(BadRequestException.class).hasMessageContaining("repeated");
    }
}
```

- [ ] **Step 2: Run them and see them fail**

Command of Task 2, Step 4. Expected: `cannot find symbol` for `RouteParser`, `Route`, `RouteKind`, `Representation`, `ModifierRules`; `BUILD FAILURE`.

- [ ] **Step 3: Implement**

```java
package org.eclipse.slm.aas.server.core.routing;

import java.util.Optional;

/**
 * The representation modifiers of the AAS API path: the resource itself, {@code $metadata}, {@code $value},
 * {@code $reference} or {@code $path}.
 */
public enum Representation {
    NORMAL(null),
    METADATA("$metadata"),
    VALUE("$value"),
    REFERENCE("$reference"),
    PATH("$path");

    private final String segment;

    Representation(String segment) {
        this.segment = segment;
    }

    /** The path segment, e.g. {@code $value}; {@code null} for {@link #NORMAL}. */
    public String segment() {
        return segment;
    }

    /** The representation of a path segment such as {@code $value}; empty for anything else. */
    public static Optional<Representation> ofSegment(String segment) {
        for (var representation : values()) {
            if (representation.segment != null && representation.segment.equals(segment)) {
                return Optional.of(representation);
            }
        }
        return Optional.empty();
    }
}
```

```java
package org.eclipse.slm.aas.server.core.routing;

import org.eclipse.slm.aas.core.version.ApiVersion;

import java.util.List;

/**
 * The resources of the Submodel Repository API (plus {@code /description} and {@code /serialization}), with the
 * HTTP methods the specification defines for them and the first API version that has them. Phase 2 serves the GETs
 * of the read profile; the other methods answer 501 until phase 4 adds the capabilities.
 */
public enum RouteKind {
    /** {@code /description} */
    DESCRIPTION(ApiVersion.V3_0, List.of("GET"), List.of("GET")),
    /** {@code /serialization} */
    SERIALIZATION(ApiVersion.V3_0, List.of("GET"), List.of("GET")),
    /** {@code /query/submodels} (Query profile) */
    QUERY_SUBMODELS(ApiVersion.V3_1, List.of("POST"), List.of()),
    /** {@code /submodels} and its representations */
    SUBMODELS(ApiVersion.V3_0, List.of("GET", "POST"), List.of("GET")),
    /** {@code /submodels/$recent-changes} */
    SUBMODELS_RECENT_CHANGES(ApiVersion.V3_2, List.of("GET"), List.of()),
    /** {@code /submodels/{id}} and its representations */
    SUBMODEL(ApiVersion.V3_0, List.of("GET", "PUT", "PATCH", "DELETE"), List.of("GET")),
    /** {@code /submodels/{id}/$signed} */
    SUBMODEL_SIGNED(ApiVersion.V3_2, List.of("GET", "PUT", "PATCH", "DELETE"), List.of()),
    /** {@code /submodels/{id}/$history} */
    SUBMODEL_HISTORY(ApiVersion.V3_2, List.of("GET"), List.of()),
    /** {@code /submodels/{id}/submodel-elements} and its representations */
    ELEMENTS(ApiVersion.V3_0, List.of("GET", "POST"), List.of("GET")),
    /** {@code /submodels/{id}/submodel-elements/{idShortPath}} and its representations */
    ELEMENT(ApiVersion.V3_0, List.of("GET", "PUT", "POST", "PATCH", "DELETE"), List.of("GET")),
    /** {@code …/{idShortPath}/attachment} */
    ATTACHMENT(ApiVersion.V3_0, List.of("GET", "PUT", "DELETE"), List.of()),
    /** {@code …/{idShortPath}/invoke}, {@code invoke/$value}, {@code invoke-async}, {@code invoke-async/$value} */
    INVOKE(ApiVersion.V3_0, List.of("POST"), List.of()),
    /** {@code …/{idShortPath}/operation-status/{handleId}} */
    OPERATION_STATUS(ApiVersion.V3_0, List.of("GET"), List.of()),
    /** {@code …/{idShortPath}/operation-results/{handleId}} and {@code …/$value} */
    OPERATION_RESULT(ApiVersion.V3_0, List.of("GET"), List.of());

    private final ApiVersion since;
    private final List<String> methods;
    private final List<String> served;

    RouteKind(ApiVersion since, List<String> methods, List<String> served) {
        this.since = since;
        this.methods = methods;
        this.served = served;
    }

    /** The first API version that has this resource; on older endpoints its path is unknown (404). */
    public ApiVersion since() {
        return since;
    }

    /** The HTTP methods the specification defines for the resource itself (its NORMAL representation). */
    public List<String> methods() {
        return methods;
    }

    /** The methods this server implements (phase 2: the GETs of the read profile). */
    public List<String> served() {
        return served;
    }
}
```

```java
package org.eclipse.slm.aas.server.core.routing;

import org.eclipse.slm.aas.server.core.provider.IdShortPath;

import java.util.List;
import java.util.Objects;

/**
 * A parsed request path below an endpoint's base path.
 *
 * @param kind           the resource
 * @param representation the representation modifier ({@code $value}, …); {@link Representation#NORMAL} if none
 * @param submodelId     the decoded submodel id, or {@code null}
 * @param idShortPath    the element path, or {@code null}
 */
public record Route(RouteKind kind, Representation representation, String submodelId, IdShortPath idShortPath) {

    /** How the server answers a method on a route. */
    public enum Disposition {
        /** Served. */
        SERVE,
        /** Defined by the specification, not implemented by this server: 501. */
        NOT_IMPLEMENTED,
        /** Not defined for this path: 405. */
        NOT_ALLOWED
    }

    public Route {
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(representation, "representation");
    }

    /**
     * The HTTP methods the specification defines for this path. Representations other than NORMAL have GET, and
     * PATCH for {@code $metadata} and {@code $value} of submodels and elements.
     */
    public List<String> methods() {
        if (representation == Representation.NORMAL) {
            return kind.methods();
        }
        var patchable = (kind == RouteKind.SUBMODEL || kind == RouteKind.ELEMENT)
                && (representation == Representation.METADATA || representation == Representation.VALUE);
        return patchable ? List.of("GET", "PATCH") : List.of("GET");
    }

    /** How the server answers {@code method} on this route. */
    public Disposition disposition(String method) {
        if (!methods().contains(method)) {
            return Disposition.NOT_ALLOWED;
        }
        return kind.served().contains(method) ? Disposition.SERVE : Disposition.NOT_IMPLEMENTED;
    }

    /** Whether the route is a paged list ({@code limit} and {@code cursor} apply). */
    public boolean isList() {
        return kind == RouteKind.SUBMODELS || kind == RouteKind.ELEMENTS;
    }

    /** E.g. {@code GET /submodels/{id}/$value}, for error messages. */
    public String describe(String method) {
        var path = switch (kind) {
            case DESCRIPTION -> "/description";
            case SERIALIZATION -> "/serialization";
            case QUERY_SUBMODELS -> "/query/submodels";
            case SUBMODELS -> "/submodels";
            case SUBMODELS_RECENT_CHANGES -> "/submodels/$recent-changes";
            case SUBMODEL -> "/submodels/{id}";
            case SUBMODEL_SIGNED -> "/submodels/{id}/$signed";
            case SUBMODEL_HISTORY -> "/submodels/{id}/$history";
            case ELEMENTS -> "/submodels/{id}/submodel-elements";
            case ELEMENT -> "/submodels/{id}/submodel-elements/{idShortPath}";
            case ATTACHMENT -> "/submodels/{id}/submodel-elements/{idShortPath}/attachment";
            case INVOKE -> "/submodels/{id}/submodel-elements/{idShortPath}/invoke";
            case OPERATION_STATUS -> "/submodels/{id}/submodel-elements/{idShortPath}/operation-status/{handleId}";
            case OPERATION_RESULT -> "/submodels/{id}/submodel-elements/{idShortPath}/operation-results/{handleId}";
        };
        return method + " " + path + (representation == Representation.NORMAL ? "" : "/" + representation.segment());
    }
}
```

```java
package org.eclipse.slm.aas.server.core.routing;

import org.eclipse.slm.aas.core.id.IdEncoder;
import org.eclipse.slm.aas.core.version.ApiVersion;
import org.eclipse.slm.aas.server.core.error.BadRequestException;
import org.eclipse.slm.aas.server.core.provider.IdShortPath;

import java.util.List;
import java.util.Optional;

/**
 * Parses the decoded path segments below an endpoint's base path into a {@link Route}. Ids are Base64URL-decoded
 * and idShort paths validated here, so that malformed ones are answered with 400 before any provider is asked.
 *
 * <p><b>Internal:</b> used by the server core; not part of the public API and may change without notice.
 */
public final class RouteParser {

    private final ApiVersion apiVersion;

    public RouteParser(ApiVersion apiVersion) {
        this.apiVersion = apiVersion;
    }

    /** Whether the first segment below the base path belongs to an AAS API served by this phase. */
    public static boolean isApiRoot(String firstSegment) {
        return switch (firstSegment) {
            case "submodels", "description", "serialization", "query" -> true;
            default -> false;
        };
    }

    /**
     * @param s the decoded segments below the base path
     * @return the route, or empty if the path is not part of the API (404)
     * @throws BadRequestException if an id is not valid Base64URL or an idShort path is invalid
     */
    public Optional<Route> parse(List<String> s) {
        if (s.isEmpty()) {
            return Optional.empty();
        }
        var route = switch (s.getFirst()) {
            case "description" -> s.size() == 1 ? route(RouteKind.DESCRIPTION, null) : null;
            case "serialization" -> s.size() == 1 ? route(RouteKind.SERIALIZATION, null) : null;
            case "query" -> s.size() == 2 && s.get(1).equals("submodels") ? route(RouteKind.QUERY_SUBMODELS, null) : null;
            case "submodels" -> submodels(s);
            default -> null;
        };
        return Optional.ofNullable(route).filter(r -> apiVersion.isAtLeast(r.kind().since()));
    }

    private Route submodels(List<String> s) {
        if (s.size() == 1) {
            return route(RouteKind.SUBMODELS, null);
        }
        var second = s.get(1);
        if (s.size() == 2 && second.equals("$recent-changes")) {
            return route(RouteKind.SUBMODELS_RECENT_CHANGES, null);
        }
        var listRepresentation = Representation.ofSegment(second);
        if (listRepresentation.isPresent()) {
            return s.size() == 2 ? new Route(RouteKind.SUBMODELS, listRepresentation.get(), null, null) : null;
        }
        var id = decodeId(second);
        if (s.size() == 2) {
            return route(RouteKind.SUBMODEL, id);
        }
        var third = s.get(2);
        if (s.size() == 3) {
            if (third.equals("$signed")) {
                return route(RouteKind.SUBMODEL_SIGNED, id);
            }
            if (third.equals("$history")) {
                return route(RouteKind.SUBMODEL_HISTORY, id);
            }
            if (third.equals("submodel-elements")) {
                return route(RouteKind.ELEMENTS, id);
            }
            return Representation.ofSegment(third).map(r -> new Route(RouteKind.SUBMODEL, r, id, null)).orElse(null);
        }
        if (!third.equals("submodel-elements")) {
            return null;
        }
        return elements(id, s.subList(3, s.size()));
    }

    private Route elements(String id, List<String> s) {
        var first = s.getFirst();
        var listRepresentation = Representation.ofSegment(first);
        if (listRepresentation.isPresent()) {
            return s.size() == 1 ? new Route(RouteKind.ELEMENTS, listRepresentation.get(), id, null) : null;
        }
        var path = parsePath(first);
        if (s.size() == 1) {
            return new Route(RouteKind.ELEMENT, Representation.NORMAL, id, path);
        }
        var rest = s.subList(1, s.size());
        var next = rest.getFirst();
        if (rest.size() == 1) {
            if (next.equals("attachment")) {
                return new Route(RouteKind.ATTACHMENT, Representation.NORMAL, id, path);
            }
            if (next.equals("invoke") || next.equals("invoke-async")) {
                return new Route(RouteKind.INVOKE, Representation.NORMAL, id, path);
            }
            return Representation.ofSegment(next).map(r -> new Route(RouteKind.ELEMENT, r, id, path)).orElse(null);
        }
        if (rest.size() == 2 && (next.equals("invoke") || next.equals("invoke-async"))
                && rest.get(1).equals("$value")) {
            return new Route(RouteKind.INVOKE, Representation.VALUE, id, path);
        }
        if (rest.size() == 2 && next.equals("operation-status")) {
            return new Route(RouteKind.OPERATION_STATUS, Representation.NORMAL, id, path);
        }
        if (next.equals("operation-results") && (rest.size() == 2
                || (rest.size() == 3 && rest.get(2).equals("$value")))) {
            return new Route(RouteKind.OPERATION_RESULT,
                    rest.size() == 3 ? Representation.VALUE : Representation.NORMAL, id, path);
        }
        return null;
    }

    private static Route route(RouteKind kind, String id) {
        return new Route(kind, Representation.NORMAL, id, null);
    }

    private static String decodeId(String segment) {
        String id;
        try {
            id = IdEncoder.decode(segment);
        } catch (IllegalArgumentException e) {
            throw new BadRequestException("Invalid identifier '" + segment + "': not Base64URL-encoded", e);
        }
        if (id.isBlank()) {
            throw new BadRequestException("Invalid identifier '" + segment + "': empty after decoding");
        }
        return id;
    }

    private static IdShortPath parsePath(String segment) {
        try {
            return IdShortPath.parse(segment);
        } catch (IllegalArgumentException e) {
            throw new BadRequestException(e.getMessage(), e);
        }
    }
}
```

```java
package org.eclipse.slm.aas.server.core.routing;

import org.eclipse.slm.aas.core.modifier.ModifierChecks;
import org.eclipse.slm.aas.core.modifier.Modifiers;
import org.eclipse.slm.aas.core.modifier.Modifiers.Extent;
import org.eclipse.slm.aas.core.modifier.Modifiers.Level;
import org.eclipse.slm.aas.server.core.error.BadRequestException;

import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The {@code level} and {@code extent} query parameters each read route accepts, from the Submodel Repository
 * read profile (SSP-002) of V3.0.4, V3.1.3 and V3.2.0, which agree:
 *
 * <table>
 *   <caption>Allowed modifiers</caption>
 *   <tr><th>Representation</th><th>{@code /submodels}, {@code …/submodel-elements} (lists)</th>
 *       <th>{@code /submodels/{id}}, {@code …/{idShortPath}}</th></tr>
 *   <tr><td>normal, {@code $value}</td><td>level deep|core, extent</td><td>level deep|core, extent</td></tr>
 *   <tr><td>{@code $metadata}</td><td>none</td><td>none</td></tr>
 *   <tr><td>{@code $reference}</td><td>level core</td><td>none</td></tr>
 *   <tr><td>{@code $path}</td><td>level deep|core</td><td>level deep|core</td></tr>
 * </table>
 *
 * <p>Any other modifier, or an unknown value, is answered with 400.
 *
 * <p><b>Internal:</b> used by the server core; not part of the public API and may change without notice.
 */
public final class ModifierRules {

    private static final Set<Level> ALL = EnumSet.allOf(Level.class);
    private static final Set<Level> CORE = EnumSet.of(Level.CORE);
    private static final Set<Level> NONE = EnumSet.noneOf(Level.class);

    private ModifierRules() {
    }

    /**
     * Reads {@code level} and {@code extent} from the query and checks them against the route.
     *
     * @throws BadRequestException for an unknown value, a repeated parameter or a modifier the route does not accept
     */
    public static Modifiers parse(Route route, Map<String, List<String>> query, String method) {
        var level = single(query, "level");
        var extent = single(query, "extent");
        var modifiers = new Modifiers(level == null ? null : level(level), extent == null ? null : extent(extent));
        var list = route.isList();
        var levels = switch (route.representation()) {
            case NORMAL, VALUE, PATH -> ALL;
            case METADATA -> NONE;
            case REFERENCE -> list ? CORE : NONE;
        };
        var extentAllowed = route.representation() == Representation.NORMAL
                || route.representation() == Representation.VALUE;
        try {
            return ModifierChecks.check(modifiers, route.describe(method), levels, extentAllowed);
        } catch (IllegalArgumentException e) {
            throw new BadRequestException(e.getMessage(), e);
        }
    }

    private static String single(Map<String, List<String>> query, String name) {
        var values = query.getOrDefault(name, List.of());
        if (values.size() > 1) {
            throw new BadRequestException("Query parameter '" + name + "' must not be repeated");
        }
        return values.isEmpty() ? null : values.getFirst();
    }

    private static Level level(String value) {
        for (var level : Level.values()) {
            if (level.value().equals(value)) {
                return level;
            }
        }
        throw new BadRequestException("Invalid level '" + value + "'; allowed: deep, core");
    }

    private static Extent extent(String value) {
        for (var extent : Extent.values()) {
            if (extent.value().equals(value)) {
                return extent;
            }
        }
        throw new BadRequestException("Invalid extent '" + value + "'; allowed: withBlobValue, withoutBlobValue");
    }
}
```

- [ ] **Step 4: Run the tests**

Command of Task 2, Step 8. Expected: `Tests run: 63, Failures: 0, Errors: 0, Skipped: 0`, `BUILD SUCCESS`.

- [ ] **Step 5: Commit**

```bash
git add aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/routing \
        aas.server/aas.server.core/src/test/java/org/eclipse/slm/aas/server/core/routing
git commit -m "feat(server): Parse Submodel Repository routes and validate modifiers per route"
```

### Task 7: Provider resolution, merged lists and cursors

**Files:**
- Create in `…/server/core/routing/`: `CompositeCursor.java`, `OffsetCursor.java`, `SubmodelResolver.java`, `SubmodelLister.java`
- Test: `…/routing/CompositeCursorTest.java`, `SubmodelListerTest.java`

- [ ] **Step 1: Write the failing tests**

```java
package org.eclipse.slm.aas.server.core.routing;

import org.eclipse.slm.aas.server.core.error.BadRequestException;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CompositeCursorTest {

    @Test
    void roundTripsAllKindsIncludingInnerCursorsWithColons() {
        for (var cursor : new CompositeCursor[]{CompositeCursor.start(2),
                new CompositeCursor(0, CompositeCursor.Kind.NATIVE, "a:b:c"),
                new CompositeCursor(1, CompositeCursor.Kind.SDK, "urn:x:sm:9")}) {
            assertThat(cursor.encode()).matches("[A-Za-z0-9_-]+");
            assertThat(CompositeCursor.decode(cursor.encode())).isEqualTo(cursor);
        }
        assertThat(OffsetCursor.decode(OffsetCursor.encode(17))).isEqualTo(17);
    }

    @Test
    void foreignCursorsAreBadRequests() {
        for (var invalid : new String[]{"!!", "eDox", "MTpYOlM6", "MjowOkI6"}) {
            assertThatThrownBy(() -> CompositeCursor.decode(invalid)).as(invalid)
                    .isInstanceOf(BadRequestException.class);
        }
        assertThatThrownBy(() -> OffsetCursor.decode("MTowOkI6")).isInstanceOf(BadRequestException.class);
    }
}
```

```java
package org.eclipse.slm.aas.server.core.routing;

import org.eclipse.digitaltwin.aas4j.v3.model.Submodel;
import org.eclipse.slm.aas.core.paging.Page;
import org.eclipse.slm.aas.core.paging.PageRequest;
import org.eclipse.slm.aas.core.version.ApiVersion;
import org.eclipse.slm.aas.server.core.endpoint.ListErrorPolicy;
import org.eclipse.slm.aas.server.core.error.BadRequestException;
import org.eclipse.slm.aas.server.core.error.ForbiddenException;
import org.eclipse.slm.aas.server.core.provider.FilterParameter;
import org.eclipse.slm.aas.server.core.provider.RequestContext;
import org.eclipse.slm.aas.server.core.provider.SubmodelFilter;
import org.eclipse.slm.aas.server.core.provider.SubmodelProvider;
import org.eclipse.slm.aas.server.core.testing.TestProviders;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.eclipse.slm.aas.server.core.testing.TestSubmodels.plain;

class SubmodelListerTest {

    private final RequestContext ctx = RequestContext.of(ApiVersion.V3_2);

    private static List<String> ids(Page<Submodel> page) {
        return page.items().stream().map(Submodel::getId).toList();
    }

    /** Follows the cursors with the given limit and returns the ids page by page. */
    private static List<List<String>> allPages(SubmodelLister lister, SubmodelFilter filter, Integer limit,
                                               RequestContext ctx) {
        var pages = new ArrayList<List<String>>();
        String cursor = null;
        do {
            var page = lister.list(filter, new PageRequest(limit, cursor), ctx);
            pages.add(ids(page));
            cursor = page.nextCursor().orElse(null);
        } while (cursor != null && pages.size() < 20);
        return pages;
    }

    @Test
    void withoutLimitAllProvidersAreMergedInOrderAndNonPagingProvidersSortedById() {
        var first = new TestProviders.Fixed(plain("urn:b", "B", null), plain("urn:a", "A", null));
        var second = new TestProviders.Fixed(plain("urn:c", "C", null));
        var lister = new SubmodelLister(List.of(first, second), ListErrorPolicy.FAIL);

        var page = lister.list(SubmodelFilter.none(), PageRequest.unpaged(), ctx);

        assertThat(ids(page)).containsExactly("urn:a", "urn:b", "urn:c");
        assertThat(page.nextCursor()).isEmpty();
        assertThat(first.listRequests).containsExactly(PageRequest.unpaged());
    }

    @Test
    void sdkPagesProvidersWithoutNativePagingAcrossProviderBoundaries() {
        var first = new TestProviders.Fixed(plain("urn:c", "C", null), plain("urn:a", "A", null),
                plain("urn:b", "B", null));
        var second = new TestProviders.Fixed(plain("urn:d", "D", null), plain("urn:e", "E", null));
        var lister = new SubmodelLister(List.of(first, second), ListErrorPolicy.FAIL);

        assertThat(allPages(lister, SubmodelFilter.none(), 2, ctx)).containsExactly(
                List.of("urn:a", "urn:b"), List.of("urn:c", "urn:d"), List.of("urn:e"));
    }

    @Test
    void nativePagesArePassedThroughAndNeverPagedAgain() {
        var paging = new TestProviders.Paging(plain("urn:p1", "P1", null), plain("urn:p2", "P2", null),
                plain("urn:p3", "P3", null));
        var fixed = new TestProviders.Fixed(plain("urn:z", "Z", null));
        var lister = new SubmodelLister(List.of(paging, fixed), ListErrorPolicy.FAIL);

        assertThat(allPages(lister, SubmodelFilter.none(), 2, ctx)).containsExactly(
                List.of("urn:p1", "urn:p2"), List.of("urn:p3", "urn:z"));
        assertThat(paging.listRequests).containsExactly(new PageRequest(2, null), new PageRequest(2, "2"));
        assertThat(fixed.listRequests).containsExactly(new PageRequest(1, null));
    }

    @Test
    void aProviderThatIgnoresTheLimitWhileReturningACursorIsAnError() {
        SubmodelProvider broken = new TestProviders.Paging(plain("urn:p1", "P1", null)) {
            @Override
            public Page<Submodel> listSubmodels(SubmodelFilter filter, PageRequest page, RequestContext ctx) {
                return new Page<>(List.of(plain("urn:1", "1", null), plain("urn:2", "2", null)),
                        java.util.Optional.of("next"));
            }
        };
        var lister = new SubmodelLister(List.of(broken), ListErrorPolicy.FAIL);

        assertThatThrownBy(() -> lister.list(SubmodelFilter.none(), PageRequest.of(1), ctx))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("limit 1");
    }

    @Test
    void sdkAppliesOnlyTheFiltersAProviderDoesNotSupport() {
        var supportsIdShort = new TestProviders.Fixed(Set.of(FilterParameter.ID_SHORT),
                plain("urn:a", "Same", "urn:sem:1"), plain("urn:b", "Other", "urn:sem:1"));
        var supportsNothing = new TestProviders.Fixed(plain("urn:c", "Same", "urn:sem:1"),
                plain("urn:d", "Same", "urn:sem:2"));
        var lister = new SubmodelLister(List.of(supportsIdShort, supportsNothing), ListErrorPolicy.FAIL);

        var page = lister.list(new SubmodelFilter("urn:sem:1", "Same"), PageRequest.unpaged(), ctx);

        assertThat(ids(page)).containsExactly("urn:a", "urn:c");
    }

    @Test
    void failingProviderFailsTheListOrIsSkipped() {
        var failure = new ForbiddenException("no access");
        var ok = new TestProviders.Fixed(plain("urn:a", "A", null));
        var providers = List.<SubmodelProvider>of(new TestProviders.Failing(failure), ok);

        assertThatThrownBy(() -> new SubmodelLister(providers, ListErrorPolicy.FAIL)
                .list(SubmodelFilter.none(), PageRequest.unpaged(), ctx)).isSameAs(failure);
        assertThat(ids(new SubmodelLister(providers, ListErrorPolicy.SKIP_AND_LOG)
                .list(SubmodelFilter.none(), PageRequest.unpaged(), ctx))).containsExactly("urn:a");
    }

    @Test
    void invalidCursorIsABadRequest() {
        var lister = new SubmodelLister(List.of(new TestProviders.Fixed()), ListErrorPolicy.FAIL);

        assertThatThrownBy(() -> lister.list(SubmodelFilter.none(), new PageRequest(1, "garbage!"), ctx))
                .isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> lister.list(SubmodelFilter.none(),
                new PageRequest(1, CompositeCursor.start(5).encode()), ctx)).isInstanceOf(BadRequestException.class);
    }
}
```

- [ ] **Step 2: Run them and see them fail**

Command of Task 2, Step 4. Expected: `cannot find symbol` for `CompositeCursor`, `OffsetCursor`, `SubmodelLister`; `BUILD FAILURE`.

- [ ] **Step 3: Implement**

```java
package org.eclipse.slm.aas.server.core.routing;

import org.eclipse.slm.aas.server.core.error.BadRequestException;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Objects;

/**
 * The opaque cursor of the merged {@code GET /submodels} list: the index of the provider to continue with and how
 * to continue there. On the wire it is the Base64URL (no padding) of {@code 1:<index>:<kind>:<inner>}.
 *
 * <p><b>Internal:</b> used by the server core; not part of the public API and may change without notice.
 *
 * @param providerIndex index of the provider in registration order
 * @param kind          {@link Kind#START}: start that provider from its beginning; {@link Kind#NATIVE}: pass
 *                      {@code inner} back as the provider's own cursor; {@link Kind#SDK}: the provider does not page,
 *                      continue after the submodel id {@code inner} in id order
 * @param inner         the provider cursor or last id; {@code null} for {@code START}
 */
public record CompositeCursor(int providerIndex, Kind kind, String inner) {

    private static final String VERSION = "1";

    /** How to continue at the provider. */
    public enum Kind {
        START('B'), NATIVE('N'), SDK('S');

        private final char code;

        Kind(char code) {
            this.code = code;
        }

        static Kind of(char code) {
            for (var kind : values()) {
                if (kind.code == code) {
                    return kind;
                }
            }
            throw new IllegalArgumentException("unknown kind " + code);
        }
    }

    public CompositeCursor {
        Objects.requireNonNull(kind, "kind");
        if (providerIndex < 0) {
            throw new IllegalArgumentException("providerIndex must not be negative");
        }
        if ((kind == Kind.START) != (inner == null)) {
            throw new IllegalArgumentException("START has no inner cursor, NATIVE and SDK need one");
        }
    }

    public static CompositeCursor start(int providerIndex) {
        return new CompositeCursor(providerIndex, Kind.START, null);
    }

    public String encode() {
        var plain = VERSION + ":" + providerIndex + ":" + kind.code + ":" + (inner == null ? "" : inner);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(plain.getBytes(StandardCharsets.UTF_8));
    }

    /**
     * @throws BadRequestException if the cursor was not produced by {@link #encode()}
     */
    public static CompositeCursor decode(String cursor) {
        try {
            var plain = new String(Base64.getUrlDecoder().decode(cursor), StandardCharsets.UTF_8);
            var parts = plain.split(":", 4);
            if (parts.length != 4 || !parts[0].equals(VERSION) || parts[2].length() != 1) {
                throw new IllegalArgumentException("unexpected format");
            }
            var kind = Kind.of(parts[2].charAt(0));
            return new CompositeCursor(Integer.parseInt(parts[1]), kind, kind == Kind.START ? null : parts[3]);
        } catch (IllegalArgumentException e) {
            throw new BadRequestException("Invalid cursor '" + cursor + "'", e);
        }
    }
}
```

```java
package org.eclipse.slm.aas.server.core.routing;

import org.eclipse.slm.aas.server.core.error.BadRequestException;

import java.nio.charset.StandardCharsets;
import java.util.Base64;

/**
 * The opaque cursor of {@code GET /submodels/{id}/submodel-elements} and its representations: the position of the
 * next top-level element, as Base64URL (no padding) of {@code e:<offset>}. The elements are paged in model order.
 *
 * <p><b>Internal:</b> used by the server core; not part of the public API and may change without notice.
 */
public final class OffsetCursor {

    private OffsetCursor() {
    }

    public static String encode(int offset) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(("e:" + offset).getBytes(StandardCharsets.UTF_8));
    }

    /**
     * @throws BadRequestException if the cursor was not produced by {@link #encode(int)}
     */
    public static int decode(String cursor) {
        try {
            var plain = new String(Base64.getUrlDecoder().decode(cursor), StandardCharsets.UTF_8);
            if (!plain.startsWith("e:")) {
                throw new IllegalArgumentException("unexpected format");
            }
            var offset = Integer.parseInt(plain.substring(2));
            if (offset < 0) {
                throw new IllegalArgumentException("negative offset");
            }
            return offset;
        } catch (IllegalArgumentException e) {
            throw new BadRequestException("Invalid cursor '" + cursor + "'", e);
        }
    }
}
```

```java
package org.eclipse.slm.aas.server.core.routing;

import org.eclipse.digitaltwin.aas4j.v3.model.Submodel;
import org.eclipse.digitaltwin.aas4j.v3.model.SubmodelElement;
import org.eclipse.slm.aas.server.core.provider.IdShortPath;
import org.eclipse.slm.aas.server.core.provider.RequestContext;
import org.eclipse.slm.aas.server.core.provider.SubmodelProvider;

import java.util.List;
import java.util.Optional;

/**
 * Routes one submodel id to its provider: the first provider, in registration order, whose
 * {@link SubmodelProvider#handles(String)} returns {@code true}.
 *
 * <p><b>Internal:</b> used by the server core; not part of the public API and may change without notice.
 */
public final class SubmodelResolver {

    private final List<SubmodelProvider> providers;

    public SubmodelResolver(List<SubmodelProvider> providers) {
        this.providers = List.copyOf(providers);
    }

    /** The responsible provider, if any. */
    public Optional<SubmodelProvider> providerFor(String submodelId) {
        return providers.stream().filter(p -> p.handles(submodelId)).findFirst();
    }

    /** The submodel, or empty if no provider handles the id or the provider does not have it. */
    public Optional<Submodel> submodel(String submodelId, RequestContext ctx) {
        return providerFor(submodelId).flatMap(p -> p.getSubmodel(submodelId, ctx));
    }

    /** The element, through {@link SubmodelProvider#getSubmodelElement}, or empty. */
    public Optional<SubmodelElement> element(String submodelId, IdShortPath path, RequestContext ctx) {
        return providerFor(submodelId).flatMap(p -> p.getSubmodelElement(submodelId, path, ctx));
    }
}
```

```java
package org.eclipse.slm.aas.server.core.routing;

import org.eclipse.digitaltwin.aas4j.v3.model.Submodel;
import org.eclipse.slm.aas.core.paging.Page;
import org.eclipse.slm.aas.core.paging.PageRequest;
import org.eclipse.slm.aas.server.core.endpoint.ListErrorPolicy;
import org.eclipse.slm.aas.server.core.error.BadRequestException;
import org.eclipse.slm.aas.server.core.provider.FilterParameter;
import org.eclipse.slm.aas.server.core.provider.RequestContext;
import org.eclipse.slm.aas.server.core.provider.SubmodelFilter;
import org.eclipse.slm.aas.server.core.provider.SubmodelProvider;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Builds one page of {@code GET /submodels} from all submodel providers, in registration order, with an opaque
 * {@link CompositeCursor}.
 *
 * <ul>
 *   <li>A provider that returns a cursor pages natively: its page is taken as is (filtered, never sliced) and its
 *   cursor is passed back to it for the next page. It must not return more than the requested limit.</li>
 *   <li>A provider that returns no cursor is complete: its submodels are sorted by id and the SDK pages them, the
 *   cursor remembering the last id. On the next request the provider is asked again and the SDK continues after
 *   that id.</li>
 *   <li>A page may end at a provider boundary and be shorter than the limit; a full page whose last provider is
 *   exhausted still carries a cursor to the next provider (which may lead to an empty last page).</li>
 *   <li>Filters a provider does not declare in {@link SubmodelProvider#supportedFilters()} are applied here.</li>
 *   <li>A failing provider fails the list ({@link ListErrorPolicy#FAIL}) or is left out with a warning
 *   ({@link ListErrorPolicy#SKIP_AND_LOG}).</li>
 * </ul>
 *
 * <p><b>Internal:</b> used by the server core; not part of the public API and may change without notice.
 */
public final class SubmodelLister {

    private static final Logger LOG = LoggerFactory.getLogger(SubmodelLister.class);
    private static final Comparator<Submodel> BY_ID =
            Comparator.comparing(Submodel::getId, Comparator.nullsFirst(Comparator.naturalOrder()));

    private final List<SubmodelProvider> providers;
    private final ListErrorPolicy errorPolicy;

    public SubmodelLister(List<SubmodelProvider> providers, ListErrorPolicy errorPolicy) {
        this.providers = List.copyOf(providers);
        this.errorPolicy = Objects.requireNonNull(errorPolicy, "errorPolicy");
    }

    /**
     * @param filter  the filters of the request
     * @param request {@code limit} ({@code null}: everything) and the composite cursor of a previous page
     * @param ctx     the request context
     * @throws BadRequestException if the cursor is invalid
     */
    public Page<Submodel> list(SubmodelFilter filter, PageRequest request, RequestContext ctx) {
        var limit = request.limit();
        var position = request.cursor() == null ? CompositeCursor.start(0) : CompositeCursor.decode(request.cursor());
        if (position.providerIndex() > providers.size()) {
            throw new BadRequestException("Invalid cursor '" + request.cursor() + "'");
        }
        var collected = new ArrayList<Submodel>();
        var index = position.providerIndex();
        var state = position;
        while (index < providers.size()) {
            if (limit != null && collected.size() >= limit) {
                return new Page<>(collected, Optional.of(state.encode()));
            }
            var remaining = limit == null ? null : limit - collected.size();
            var provider = providers.get(index);
            var providerRequest = new PageRequest(remaining, state.kind() == CompositeCursor.Kind.NATIVE
                    ? state.inner() : null);
            Page<Submodel> page;
            try {
                page = Objects.requireNonNull(provider.listSubmodels(filter, providerRequest, ctx),
                        "listSubmodels returned null");
            } catch (RuntimeException e) {
                if (errorPolicy == ListErrorPolicy.FAIL) {
                    throw e;
                }
                LOG.warn("Submodel provider {} failed while listing submodels; leaving it out (SKIP_AND_LOG)",
                        provider.getClass().getName(), e);
                index++;
                state = CompositeCursor.start(index);
                continue;
            }
            var items = page.items().stream().filter(Objects::nonNull).filter(sdkFilter(provider, filter)).toList();
            if (page.nextCursor().isPresent()) {
                if (remaining != null && page.items().size() > remaining) {
                    throw new IllegalStateException("Submodel provider " + provider.getClass().getName()
                            + " returned " + page.items().size() + " submodels and a cursor for limit " + remaining);
                }
                collected.addAll(items);
                return new Page<>(collected, Optional.of(
                        new CompositeCursor(index, CompositeCursor.Kind.NATIVE, page.nextCursor().get()).encode()));
            }
            if (state.kind() == CompositeCursor.Kind.NATIVE) {
                collected.addAll(items);
            } else {
                var after = state.kind() == CompositeCursor.Kind.SDK ? state.inner() : null;
                var sorted = items.stream().sorted(BY_ID)
                        .filter(s -> after == null || (s.getId() != null && s.getId().compareTo(after) > 0))
                        .toList();
                if (remaining != null && sorted.size() > remaining) {
                    var taken = sorted.subList(0, remaining);
                    collected.addAll(taken);
                    return new Page<>(collected, Optional.of(new CompositeCursor(index, CompositeCursor.Kind.SDK,
                            taken.getLast().getId()).encode()));
                }
                collected.addAll(sorted);
            }
            index++;
            state = CompositeCursor.start(index);
        }
        return new Page<>(collected, Optional.empty());
    }

    private static java.util.function.Predicate<Submodel> sdkFilter(SubmodelProvider provider, SubmodelFilter filter) {
        if (filter.isEmpty()) {
            return s -> true;
        }
        var supported = provider.supportedFilters();
        var semanticId = !supported.contains(FilterParameter.SEMANTIC_ID);
        var idShort = !supported.contains(FilterParameter.ID_SHORT);
        return s -> filter.matches(s, semanticId, idShort);
    }
}
```

- [ ] **Step 4: Run the tests**

Command of Task 2, Step 8. Expected: `Tests run: 72, Failures: 0, Errors: 0, Skipped: 0`, `BUILD SUCCESS`. The log shows one `WARN … SubmodelLister` line from the `SKIP_AND_LOG` case.

- [ ] **Step 5: Commit**

```bash
git add aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/routing \
        aas.server/aas.server.core/src/test/java/org/eclipse/slm/aas/server/core/routing
git commit -m "feat(server): Merge submodel lists of all providers with a composite cursor"
```

### Task 8: Served profiles

**Files:**
- Create: `…/server/core/description/ServedProfiles.java`
- Test: `…/description/ServedProfilesTest.java`

- [ ] **Step 1: Write the failing test**

```java
package org.eclipse.slm.aas.server.core.description;

import org.eclipse.slm.aas.core.profile.SubmodelRepositoryProfile;
import org.eclipse.slm.aas.core.version.ApiVersion;
import org.eclipse.slm.aas.server.core.endpoint.AasEndpoint;
import org.eclipse.slm.aas.server.core.testing.TestProviders;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import static org.assertj.core.api.Assertions.assertThat;

class ServedProfilesTest {

    @ParameterizedTest
    @EnumSource(ApiVersion.class)
    void submodelProvidersAnnounceTheSubmodelRepositoryReadProfileOfTheVersion(ApiVersion version) {
        var endpoint = AasEndpoint.builder("/api").apiVersion(version).submodels(new TestProviders.Fixed()).build();

        assertThat(ServedProfiles.of(endpoint))
                .containsExactly(SubmodelRepositoryProfile.of(version, "SSP-002").orElseThrow());
        assertThat(ServedProfiles.uris(endpoint)).containsExactly("https://admin-shell.io/aas/API/"
                + version.major() + "/" + version.minor() + "/SubmodelRepositoryServiceSpecification/SSP-002");
    }
}
```

- [ ] **Step 2: Run it and see it fail**

Command of Task 2, Step 4. Expected: `cannot find symbol … ServedProfiles`; `BUILD FAILURE`.

- [ ] **Step 3: Implement**

```java
package org.eclipse.slm.aas.server.core.description;

import org.eclipse.slm.aas.core.profile.ServiceProfile;
import org.eclipse.slm.aas.core.profile.SubmodelRepositoryProfile;
import org.eclipse.slm.aas.server.core.endpoint.AasEndpoint;

import java.util.ArrayList;
import java.util.List;

/**
 * The profiles an endpoint announces in {@code GET /description}: exactly those whose operations it serves.
 *
 * <p>Phase 2: an endpoint with submodel providers serves every operation of the Submodel Repository read profile
 * ({@code SubmodelRepositoryServiceSpecification/SSP-002}) of its API version, so it announces that one profile. The
 * Read Template profile (SSP-004) is a subset but describes a repository of submodel templates, so it is not
 * announced; Full (SSP-001) needs the write capabilities of phase 4.
 *
 * <p><b>Internal:</b> used by the server core; not part of the public API and may change without notice.
 */
public final class ServedProfiles {

    private ServedProfiles() {
    }

    /**
     * The profiles the endpoint serves completely: with submodel providers, the Submodel Repository read profile
     * (SSP-002) of its API version.
     */
    public static List<ServiceProfile> of(AasEndpoint endpoint) {
        var profiles = new ArrayList<ServiceProfile>();
        if (!endpoint.submodelProviders().isEmpty()) {
            profiles.add(SubmodelRepositoryProfile.of(endpoint.apiVersion(), "SSP-002").orElseThrow());
        }
        return List.copyOf(profiles);
    }

    /** The profile URIs, e.g. {@code https://admin-shell.io/aas/API/3/2/SubmodelRepositoryServiceSpecification/SSP-002}. */
    public static List<String> uris(AasEndpoint endpoint) {
        return of(endpoint).stream().map(ServiceProfile::uri).toList();
    }
}
```

- [ ] **Step 4: Run the tests**

Command of Task 2, Step 8. Expected: `Tests run: 75, Failures: 0, Errors: 0, Skipped: 0`, `BUILD SUCCESS`.

- [ ] **Step 5: Commit**

```bash
git add aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/description \
        aas.server/aas.server.core/src/test/java/org/eclipse/slm/aas/server/core/description
git commit -m "feat(server): Announce the Submodel Repository read profile of the endpoint version"
```

### Task 9: Request handling

**Files:**
- Create in `…/server/core/handler/`: `PathSegments.java`, `QueryParameters.java`, `SubmodelReads.java`, `ServiceReads.java`, `AasEndpointHandler.java`
- Test: `…/handler/RequestParsingTest.java`, `AasEndpointHandlerTest.java`

- [ ] **Step 1: Write the failing tests**

```java
package org.eclipse.slm.aas.server.core.handler;

import org.eclipse.slm.aas.server.core.error.BadRequestException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class RequestParsingTest {

    @Test
    void pathSegmentsArePercentDecodedOneByOne() {
        assertThat(PathSegments.decode("/api/submodels/abc/submodel-elements/A%5B0%5D/%24value"))
                .contains(List.of("api", "submodels", "abc", "submodel-elements", "A[0]", "$value"));
        assertThat(PathSegments.decode("/a+b/%C3%BC/x%2Fy")).contains(List.of("a+b", "ü", "x/y"));
        assertThat(PathSegments.decode("/")).contains(List.of());
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "api", "/a//b", "/a/", "/a/./b", "/a/../b", "/a%2", "/a%zz", "/a%C3"})
    void malformedPathsHaveNoSegments(String rawPath) {
        assertThat(PathSegments.decode(rawPath)).isEmpty();
    }

    @Test
    void queryParametersAreFormDecodedAndRepeatable() {
        assertThat(QueryParameters.parse("level=core&submodelIds=a&submodelIds=b%3D&flag&x=a+b"))
                .isEqualTo(Map.of("level", List.of("core"), "submodelIds", List.of("a", "b="), "flag", List.of(""),
                        "x", List.of("a b")));
        assertThat(QueryParameters.parse(null)).isEmpty();
        assertThatThrownBy(() -> QueryParameters.parse("a=%zz")).isInstanceOf(BadRequestException.class);
    }
}
```

```java
package org.eclipse.slm.aas.server.core.handler;

import com.fasterxml.jackson.databind.JsonNode;
import org.eclipse.digitaltwin.aas4j.v3.model.Environment;
import org.eclipse.digitaltwin.aas4j.v3.model.Submodel;
import org.eclipse.digitaltwin.aas4j.v3.model.SubmodelElement;
import org.eclipse.slm.aas.core.id.IdEncoder;
import org.eclipse.slm.aas.core.json.AasJson;
import org.eclipse.slm.aas.core.version.ApiVersion;
import org.eclipse.slm.aas.server.core.endpoint.AasEndpoint;
import org.eclipse.slm.aas.server.core.error.ErrorResponses;
import org.eclipse.slm.aas.server.core.http.AasRequest;
import org.eclipse.slm.aas.server.core.http.AasResponse;
import org.eclipse.slm.aas.server.core.testing.TestProviders;
import org.eclipse.slm.aas.server.core.testing.TestSubmodels;
import org.junit.jupiter.api.Test;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.Principal;
import java.time.Clock;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class AasEndpointHandlerTest {

    private static final String NAMEPLATE = IdEncoder.encode("urn:test:sm:nameplate");

    private final TestProviders.Fixed provider = new TestProviders.Fixed(TestSubmodels.nameplate(),
            TestSubmodels.plain("urn:test:sm:other", "Other", "urn:test:sem:other"));
    private final AasEndpointHandler handler = handler(ApiVersion.V3_2, provider);

    private static AasEndpointHandler handler(ApiVersion version, org.eclipse.slm.aas.server.core.provider.SubmodelProvider... providers) {
        var endpoint = AasEndpoint.builder("/api/{tenant}").apiVersion(version).submodels(providers).build();
        return new AasEndpointHandler(endpoint, new ErrorResponses(Clock.systemUTC(), () -> "corr-42"));
    }

    private AasResponse get(String pathAndQuery) {
        return handler.handle(AasRequest.of("GET", "/api/t1" + pathAndQuery));
    }

    private static JsonNode json(AasResponse response) {
        try {
            return AasJson.mapper().readTree(response.bodyBytes());
        } catch (java.io.IOException e) {
            throw new AssertionError(e);
        }
    }

    private static String text(AasResponse response) {
        return new String(response.bodyBytes(), StandardCharsets.UTF_8);
    }

    @Test
    void matchesOnlyTheApiRootsBelowTheBasePath() {
        assertThat(handler.matches("/api/t1/submodels")).isTrue();
        assertThat(handler.matches("/api/t1/submodels/" + NAMEPLATE + "/submodel-elements/A%5B0%5D")).isTrue();
        assertThat(handler.matches("/api/t1/description")).isTrue();
        assertThat(handler.matches("/api/t1/serialization")).isTrue();
        assertThat(handler.matches("/api/t1/shells")).isFalse();
        assertThat(handler.matches("/api/t1/health")).isFalse();
        assertThat(handler.matches("/api/t1")).isFalse();
        assertThat(handler.matches("/other/submodels")).isFalse();
        assertThat(handler.matches("/api/t1//submodels")).isFalse();
    }

    @Test
    void descriptionAnnouncesTheReadProfile() {
        var response = get("/description");

        assertThat(response.status()).isEqualTo(200);
        assertThat(response.header("Content-Type")).contains("application/json");
        assertThat(text(response)).isEqualTo("{\"profiles\":"
                + "[\"https://admin-shell.io/aas/API/3/2/SubmodelRepositoryServiceSpecification/SSP-002\"]}");
    }

    @Test
    void servesTheSubmodelInAllRepresentations() throws Exception {
        var full = AasJson.mapper().readValue(get("/submodels/" + NAMEPLATE + "?extent=withBlobValue").bodyBytes(),
                Submodel.class);
        assertThat(full).isEqualTo(TestSubmodels.nameplate());

        assertThat(json(get("/submodels/" + NAMEPLATE)).get("modelType").asText()).isEqualTo("Submodel");
        assertThat(json(get("/submodels/" + NAMEPLATE + "/$metadata")).has("submodelElements")).isFalse();
        var value = json(get("/submodels/" + NAMEPLATE + "/$value"));
        assertThat(value.get("Temperature").decimalValue()).isEqualByComparingTo("21.5");
        assertThat(value.get("Nameplate").get("Address").get("City").asText()).isEqualTo("Berlin");
        assertThat(value.has("Reset")).isFalse();
        assertThat(value.get("Image").has("value")).isFalse();
        assertThat(text(get("/submodels/" + NAMEPLATE + "/$reference")))
                .isEqualTo("{\"type\":\"ModelReference\",\"keys\":[{\"type\":\"Submodel\","
                        + "\"value\":\"urn:test:sm:nameplate\"}]}");
        assertThat(text(get("/submodels/" + NAMEPLATE + "/$path?level=core")))
                .isEqualTo("[\"Temperature\",\"Name\",\"Limits\",\"Nameplate\",\"Readings\",\"Device\",\"Image\","
                        + "\"Reset\"]");
        var core = json(get("/submodels/" + NAMEPLATE + "?level=core"));
        assertThat(core.get("submodelElements").get(3).has("value")).isFalse();
    }

    @Test
    void listsSubmodelsWithFiltersAndPaging() {
        var first = json(get("/submodels?limit=1"));
        assertThat(first.get("result")).hasSize(1);
        assertThat(first.get("result").get(0).get("modelType").asText()).isEqualTo("Submodel");
        var cursor = first.get("paging_metadata").get("cursor").asText();
        var second = json(get("/submodels?limit=1&cursor=" + cursor));
        assertThat(second.get("result").get(0).get("id").asText()).isEqualTo("urn:test:sm:other");
        assertThat(second.get("paging_metadata").has("cursor")).isFalse();

        var filtered = json(get("/submodels/$reference?semanticId=" + IdEncoder.encode("urn:test:sem:other")));
        assertThat(filtered.get("result")).hasSize(1);
        assertThat(filtered.get("result").get(0).get("keys").get(0).get("value").asText())
                .isEqualTo("urn:test:sm:other");
        assertThat(json(get("/submodels/$metadata?idShort=Nameplate")).get("result").get(0).has("submodelElements"))
                .isFalse();
        assertThat(json(get("/submodels/$value")).get("result").isArray()).isTrue();
        assertThat(json(get("/submodels/$path?idShort=Nameplate&level=core")).get("result")).hasSize(8);
    }

    @Test
    void listsElementsWithOffsetPagingInAllRepresentations() {
        var base = "/submodels/" + NAMEPLATE + "/submodel-elements";
        var first = json(get(base + "?limit=3"));
        assertThat(first.get("result")).extracting(n -> n.get("idShort").asText())
                .containsExactly("Temperature", "Name", "Limits");
        assertThat(first.get("result").get(0).get("modelType").asText()).isEqualTo("Property");
        var next = json(get(base + "?limit=3&cursor=" + first.get("paging_metadata").get("cursor").asText()));
        assertThat(next.get("result")).extracting(n -> n.get("idShort").asText())
                .containsExactly("Nameplate", "Readings", "Device");

        var values = json(get(base + "/$value?limit=2"));
        assertThat(values.get("result").get("Name").isArray()).isTrue();
        assertThat(values.get("paging_metadata").get("cursor").asText()).isNotBlank();
        assertThat(json(get(base + "/$metadata")).get("result").get(0).has("value")).isFalse();
        assertThat(json(get(base + "/$reference?limit=1")).get("result").get(0).get("keys")).hasSize(2);
        assertThat(json(get(base + "/$path?limit=4&level=core")).get("result")).extracting(JsonNode::asText)
                .containsExactly("Temperature", "Name", "Limits", "Nameplate", "Nameplate.Serial",
                        "Nameplate.Address");
    }

    @Test
    void servesElementsByPathInAllRepresentations() throws Exception {
        var base = "/submodels/" + NAMEPLATE + "/submodel-elements/";
        var city = AasJson.mapper().readValue(get(base + "Nameplate.Address.City").bodyBytes(), SubmodelElement.class);
        assertThat(city.getIdShort()).isEqualTo("City");
        assertThat(text(get(base + "Readings%5B1%5D/$value"))).isEqualTo("2");
        assertThat(text(get(base + "Nameplate/$value"))).isEqualTo("{\"Serial\":\"SN-1\",\"Address\":{\"City\":\"Berlin\"}}");
        assertThat(json(get(base + "Temperature/$metadata")).has("value")).isFalse();
        assertThat(json(get(base + "Readings%5B1%5D/$reference")).get("keys")).hasSize(3);
        assertThat(text(get(base + "Nameplate/$path?level=core")))
                .isEqualTo("[\"Nameplate\",\"Nameplate.Serial\",\"Nameplate.Address\"]");
        assertThat(json(get(base + "Nameplate?level=core")).get("value").get(1).has("value")).isFalse();
    }

    @Test
    void answersErrorsWithResultBodies() {
        assertThat(get("/submodels/" + IdEncoder.encode("urn:missing")).status()).isEqualTo(404);
        assertThat(get("/submodels/" + NAMEPLATE + "/submodel-elements/Missing").status()).isEqualTo(404);
        assertThat(get("/submodels/not+base64").status()).isEqualTo(400);
        assertThat(get("/submodels/" + NAMEPLATE + "/submodel-elements/a%20b").status()).isEqualTo(400);
        assertThat(get("/submodels/" + NAMEPLATE + "/$metadata?level=core").status()).isEqualTo(400);
        assertThat(get("/submodels/" + NAMEPLATE + "/$reference?level=core").status()).isEqualTo(400);
        assertThat(get("/submodels?limit=0").status()).isEqualTo(400);
        assertThat(get("/submodels?cursor=nonsense").status()).isEqualTo(400);
        assertThat(get("/submodels/" + NAMEPLATE + "/submodel-elements/Reset/$value").status()).isEqualTo(400);
        assertThat(get("/submodels/" + NAMEPLATE + "/other").status()).isEqualTo(404);
        var notFound = json(get("/submodels/" + IdEncoder.encode("urn:missing")));
        assertThat(notFound.get("messages").get(0).get("text").asText()).isEqualTo("Submodel 'urn:missing' not found");
        assertThat(notFound.get("messages").get(0).get("code").asText()).isEqualTo("404");
    }

    @Test
    void writesInvocationAndAttachmentsAreNotImplementedAndOtherMethodsNotAllowed() {
        var element = "/api/t1/submodels/" + NAMEPLATE + "/submodel-elements/Reset";
        assertThat(handler.handle(AasRequest.of("POST", "/api/t1/submodels")).status()).isEqualTo(501);
        assertThat(handler.handle(AasRequest.of("PUT", "/api/t1/submodels/" + NAMEPLATE)).status()).isEqualTo(501);
        assertThat(handler.handle(AasRequest.of("PATCH", element + "/$value")).status()).isEqualTo(501);
        assertThat(handler.handle(AasRequest.of("POST", element + "/invoke")).status()).isEqualTo(501);
        assertThat(handler.handle(AasRequest.of("GET", element + "/attachment")).status()).isEqualTo(501);
        assertThat(get("/submodels/" + IdEncoder.encode("urn:x") + "/$history").status()).isEqualTo(501);
        assertThat(get("/submodels/" + NAMEPLATE + "?date=2026-01-01T00:00:00Z").status()).isEqualTo(501);
        var notAllowed = handler.handle(AasRequest.of("DELETE", "/api/t1/submodels"));
        assertThat(notAllowed.status()).isEqualTo(405);
        assertThat(notAllowed.header("Allow")).contains("GET, POST");
        assertThat(json(handler.handle(AasRequest.of("POST", "/api/t1/submodels"))).get("messages").get(0)
                .get("text").asText()).isEqualTo("POST /submodels is not implemented by this server");
    }

    @Test
    void laterVersionRoutesAreUnknownOnV30() {
        var v30 = handler(ApiVersion.V3_0, provider);

        assertThat(v30.handle(AasRequest.of("GET", "/api/t1/submodels/" + NAMEPLATE + "/$history")).status())
                .isEqualTo(404);
        assertThat(v30.handle(AasRequest.of("GET", "/api/t1/submodels/" + NAMEPLATE + "?date=x")).status())
                .isEqualTo(200);
    }

    @Test
    void providerFailuresBecome500WithCorrelationId() {
        var failing = handler(ApiVersion.V3_2, new TestProviders.Failing(new IllegalStateException("secret")));

        var response = failing.handle(AasRequest.of("GET", "/api/t1/submodels/" + IdEncoder.encode("urn:test:failing:1")));

        assertThat(response.status()).isEqualTo(500);
        assertThat(json(response).get("messages").get(0).get("correlationId").asText()).isEqualTo("corr-42");
        assertThat(text(response)).doesNotContain("secret");
    }

    @Test
    void providersGetPathVariablesCallerAndExternalBaseUrl() {
        Principal alice = () -> "alice";
        var request = AasRequest.of("GET", "/api/t%C3%BC1/submodels/" + NAMEPLATE)
                .withBaseUrl(URI.create("https://example.com/app"))
                .withCaller(alice, "token-1");

        assertThat(handler.handle(request).status()).isEqualTo(200);

        var ctx = provider.contexts.getLast();
        assertThat(ctx.apiVersion()).isEqualTo(ApiVersion.V3_2);
        assertThat(ctx.pathVariables()).isEqualTo(Map.of("tenant", "tü1"));
        assertThat(ctx.principal()).contains(alice);
        assertThat(ctx.bearerToken()).contains("token-1");
        assertThat(ctx.externalBaseUrl()).isEqualTo(URI.create("https://example.com/app"));
    }

    @Test
    void configuredExternalBaseUrlWinsOverTheRequest() {
        var endpoint = AasEndpoint.builder("/api/{tenant}").submodels(provider)
                .externalBaseUrl(URI.create("https://public.example.com/slm")).build();

        new AasEndpointHandler(endpoint).handle(AasRequest.of("GET", "/api/t1/submodels/" + NAMEPLATE)
                .withBaseUrl(URI.create("http://internal:8080")));

        assertThat(provider.contexts.getLast().externalBaseUrl()).isEqualTo(URI.create("https://public.example.com/slm"));
    }

    @Test
    void serializationReturnsTheJsonEnvironmentOfTheRequestedSubmodels() throws Exception {
        var response = get("/serialization?submodelIds=" + NAMEPLATE + "&includeConceptDescriptions=false");

        assertThat(response.status()).isEqualTo(200);
        var environment = AasJson.mapper().readValue(response.bodyBytes(), Environment.class);
        assertThat(environment.getSubmodels()).extracting(Submodel::getId).containsExactly("urn:test:sm:nameplate");
        assertThat(AasJson.mapper().readValue(get("/serialization").bodyBytes(), Environment.class).getSubmodels())
                .hasSize(2);
        assertThat(get("/serialization?aasIds=" + IdEncoder.encode("urn:shell")).status()).isEqualTo(404);
        assertThat(handler.handle(AasRequest.of("GET", "/api/t1/serialization")
                .withHeader("Accept", "application/asset-administration-shell-package+xml")).status()).isEqualTo(501);
        assertThat(handler.handle(AasRequest.of("GET", "/api/t1/serialization")
                .withHeader("Accept", "application/json, text/plain")).status()).isEqualTo(200);
        assertThat(get("/serialization?includeConceptDescriptions=yes").status()).isEqualTo(400);
    }

    @Test
    void responsesNeverExposeProviderObjectsForModification() {
        get("/submodels/" + NAMEPLATE + "?level=core");
        get("/submodels/" + NAMEPLATE + "/$metadata");

        assertThat(provider.getSubmodel("urn:test:sm:nameplate", null).orElseThrow())
                .isEqualTo(TestSubmodels.nameplate());
    }
}
```

- [ ] **Step 2: Run them and see them fail**

Command of Task 2, Step 4. Expected: `cannot find symbol` for `PathSegments`, `QueryParameters`, `AasEndpointHandler`; `BUILD FAILURE`.

- [ ] **Step 3: Implement path and query parsing**

```java
package org.eclipse.slm.aas.server.core.handler;

import java.io.ByteArrayOutputStream;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Splits a raw request path into percent-decoded segments. {@code +} stays {@code +} (path semantics). Paths with
 * empty segments ({@code //}, a trailing {@code /}), {@code .} or {@code ..} segments, malformed escapes or invalid
 * UTF-8 have no segments: they match no route.
 */
final class PathSegments {

    private PathSegments() {
    }

    static Optional<List<String>> decode(String rawPath) {
        if (rawPath == null || !rawPath.startsWith("/")) {
            return Optional.empty();
        }
        if (rawPath.equals("/")) {
            return Optional.of(List.of());
        }
        var segments = new ArrayList<String>();
        for (var raw : rawPath.substring(1).split("/", -1)) {
            var decoded = percentDecode(raw);
            if (decoded.isEmpty() || decoded.get().isEmpty() || decoded.get().equals(".")
                    || decoded.get().equals("..")) {
                return Optional.empty();
            }
            segments.add(decoded.get());
        }
        return Optional.of(List.copyOf(segments));
    }

    static Optional<String> percentDecode(String raw) {
        if (raw.indexOf('%') < 0) {
            return Optional.of(raw);
        }
        var bytes = new ByteArrayOutputStream();
        for (var i = 0; i < raw.length(); i++) {
            var c = raw.charAt(i);
            if (c == '%') {
                if (i + 2 >= raw.length()) {
                    return Optional.empty();
                }
                var hi = Character.digit(raw.charAt(i + 1), 16);
                var lo = Character.digit(raw.charAt(i + 2), 16);
                if (hi < 0 || lo < 0) {
                    return Optional.empty();
                }
                bytes.write(hi * 16 + lo);
                i += 2;
            } else {
                bytes.writeBytes(String.valueOf(c).getBytes(StandardCharsets.UTF_8));
            }
        }
        try {
            return Optional.of(StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(bytes.toByteArray())).toString());
        } catch (CharacterCodingException e) {
            return Optional.empty();
        }
    }
}
```

```java
package org.eclipse.slm.aas.server.core.handler;

import org.eclipse.slm.aas.server.core.error.BadRequestException;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Parses a raw query string ({@code application/x-www-form-urlencoded} rules) into decoded, repeated values. */
final class QueryParameters {

    private QueryParameters() {
    }

    /**
     * @throws BadRequestException for malformed percent escapes
     */
    static Map<String, List<String>> parse(String rawQuery) {
        var result = new LinkedHashMap<String, List<String>>();
        if (rawQuery == null || rawQuery.isEmpty()) {
            return result;
        }
        for (var pair : rawQuery.split("&")) {
            if (pair.isEmpty()) {
                continue;
            }
            var eq = pair.indexOf('=');
            var name = decode(eq < 0 ? pair : pair.substring(0, eq));
            var value = eq < 0 ? "" : decode(pair.substring(eq + 1));
            result.computeIfAbsent(name, n -> new ArrayList<>()).add(value);
        }
        result.replaceAll((name, values) -> Collections.unmodifiableList(values));
        return Collections.unmodifiableMap(result);
    }

    private static String decode(String raw) {
        try {
            return URLDecoder.decode(raw, StandardCharsets.UTF_8);
        } catch (IllegalArgumentException e) {
            throw new BadRequestException("Malformed query string near '" + raw + "'", e);
        }
    }
}
```

- [ ] **Step 4: Implement the read routes**

```java
package org.eclipse.slm.aas.server.core.handler;

import org.eclipse.digitaltwin.aas4j.v3.model.Capability;
import org.eclipse.digitaltwin.aas4j.v3.model.Operation;
import org.eclipse.digitaltwin.aas4j.v3.model.Reference;
import org.eclipse.digitaltwin.aas4j.v3.model.Submodel;
import org.eclipse.digitaltwin.aas4j.v3.model.SubmodelElement;
import org.eclipse.slm.aas.core.id.IdEncoder;
import org.eclipse.slm.aas.core.modifier.Modifiers;
import org.eclipse.slm.aas.core.paging.PageRequest;
import org.eclipse.slm.aas.core.valueonly.ValueNode;
import org.eclipse.slm.aas.core.valueonly.ValueOnly;
import org.eclipse.slm.aas.core.valueonly.ValueOnlyMapper;
import org.eclipse.slm.aas.core.version.ApiVersion;
import org.eclipse.slm.aas.server.core.error.BadRequestException;
import org.eclipse.slm.aas.server.core.error.NotFoundException;
import org.eclipse.slm.aas.server.core.error.NotImplementedException;
import org.eclipse.slm.aas.server.core.http.AasResponse;
import org.eclipse.slm.aas.server.core.json.AasServerJson;
import org.eclipse.slm.aas.server.core.model.IdShortPaths;
import org.eclipse.slm.aas.server.core.model.References;
import org.eclipse.slm.aas.server.core.model.Views;
import org.eclipse.slm.aas.server.core.provider.IdShortPath;
import org.eclipse.slm.aas.server.core.provider.RequestContext;
import org.eclipse.slm.aas.server.core.provider.SubmodelFilter;
import org.eclipse.slm.aas.server.core.routing.ModifierRules;
import org.eclipse.slm.aas.server.core.routing.OffsetCursor;
import org.eclipse.slm.aas.server.core.routing.Representation;
import org.eclipse.slm.aas.server.core.routing.Route;
import org.eclipse.slm.aas.server.core.routing.RouteKind;
import org.eclipse.slm.aas.server.core.routing.SubmodelLister;
import org.eclipse.slm.aas.server.core.routing.SubmodelResolver;

import java.util.List;
import java.util.Map;
import java.util.Optional;

/** The GETs of the Submodel Repository read profile. */
final class SubmodelReads {

    private final ApiVersion apiVersion;
    private final SubmodelResolver resolver;
    private final SubmodelLister lister;
    private final ValueOnlyMapper valueOnly;
    private final AasServerJson json = AasServerJson.shared();

    SubmodelReads(ApiVersion apiVersion, SubmodelResolver resolver, SubmodelLister lister) {
        this.apiVersion = apiVersion;
        this.resolver = resolver;
        this.lister = lister;
        this.valueOnly = ValueOnlyMapper.forVersion(apiVersion);
    }

    AasResponse read(Route route, Map<String, List<String>> query, RequestContext ctx) {
        var modifiers = ModifierRules.parse(route, query, "GET");
        if (apiVersion.isAtLeast(ApiVersion.V3_2) && route.kind() == RouteKind.SUBMODEL
                && (route.representation() == Representation.NORMAL || route.representation() == Representation.VALUE)
                && query.containsKey("date")) {
            throw new NotImplementedException("The 'date' parameter (submodel history) is not implemented by this"
                    + " server");
        }
        return switch (route.kind()) {
            case SUBMODELS -> submodels(route.representation(), modifiers, query, ctx);
            case SUBMODEL -> submodel(route.submodelId(), route.representation(), modifiers, ctx);
            case ELEMENTS -> elements(route.submodelId(), route.representation(), modifiers, query, ctx);
            case ELEMENT -> element(route.submodelId(), route.idShortPath(), route.representation(), modifiers, ctx);
            default -> throw new IllegalStateException("Not a submodel read route: " + route);
        };
    }

    private AasResponse submodels(Representation representation, Modifiers modifiers,
                                  Map<String, List<String>> query, RequestContext ctx) {
        var page = lister.list(filter(query), pageRequest(query), ctx);
        var items = page.items();
        var level = modifiers.level();
        var extent = modifiers.extent();
        byte[] body = switch (representation) {
            case NORMAL -> json.writePage(items.stream().map(s -> Views.withModifiers(s, level, extent)).toList(),
                    page.nextCursor(), Submodel.class);
            case METADATA -> json.writePage(items.stream().map(Views::metadata).toList(), page.nextCursor(),
                    Submodel.class);
            case VALUE -> json.writeValuePage(ValueOnly.of(new ValueNode.ListValue(items.stream()
                            .map(s -> valueOnly.toValueOnly(Views.withModifiers(s, level, extent)).root())
                            .toList())), page.nextCursor());
            case REFERENCE -> json.writePage(items.stream().map(s -> References.ofSubmodel(s.getId())).toList(),
                    page.nextCursor(), Reference.class);
            case PATH -> json.writePage(items.stream().flatMap(s -> IdShortPaths.of(s, level).stream()).toList(),
                    page.nextCursor(), String.class);
        };
        return AasResponse.json(200, body);
    }

    private AasResponse submodel(String id, Representation representation, Modifiers modifiers,
                                 RequestContext ctx) {
        var submodel = resolver.submodel(id, ctx).orElseThrow(() -> submodelNotFound(id));
        var level = modifiers.level();
        byte[] body = switch (representation) {
            case NORMAL -> json.write(Views.withModifiers(submodel, level, modifiers.extent()), Submodel.class);
            case METADATA -> json.write(Views.metadata(submodel), Submodel.class);
            case VALUE -> json.writeValue(valueOnly.toValueOnly(Views.withModifiers(submodel, level,
                    modifiers.extent())));
            case REFERENCE -> json.write(References.ofSubmodel(id), Reference.class);
            case PATH -> json.writeList(IdShortPaths.of(submodel, level), String.class);
        };
        return AasResponse.json(200, body);
    }

    private AasResponse elements(String id, Representation representation, Modifiers modifiers,
                                 Map<String, List<String>> query, RequestContext ctx) {
        var submodel = resolver.submodel(id, ctx).orElseThrow(() -> submodelNotFound(id));
        var all = submodel.getSubmodelElements() == null ? List.<SubmodelElement>of()
                : submodel.getSubmodelElements().stream().filter(java.util.Objects::nonNull).toList();
        var request = pageRequest(query);
        var start = request.cursor() == null ? 0 : OffsetCursor.decode(request.cursor());
        if (start > all.size()) {
            throw new BadRequestException("Invalid cursor '" + request.cursor() + "'");
        }
        var end = request.limit() == null ? all.size() : (int) Math.min(all.size(), (long) start + request.limit());
        var slice = all.subList(start, end);
        Optional<String> next = end < all.size() ? Optional.of(OffsetCursor.encode(end)) : Optional.empty();
        var level = modifiers.level();
        var extent = modifiers.extent();
        byte[] body = switch (representation) {
            case NORMAL -> json.writePage(slice.stream().map(e -> Views.withModifiers(e, level, extent)).toList(),
                    next, SubmodelElement.class);
            case METADATA -> json.writePage(slice.stream().map(Views::metadata).toList(), next,
                    SubmodelElement.class);
            case VALUE -> json.writeValuePage(valueOnly.toValueOnly(slice.stream()
                    .map(e -> Views.withModifiers(e, level, extent)).toList()), next);
            case REFERENCE -> json.writePage(slice.stream().filter(e -> e.getIdShort() != null)
                    .map(e -> References.ofElement(id, topLevel(e), List.of(e))).toList(), next, Reference.class);
            case PATH -> json.writePage(slice.stream().filter(e -> e.getIdShort() != null)
                    .flatMap(e -> IdShortPaths.of(e, topLevel(e), level).stream()).toList(), next, String.class);
        };
        return AasResponse.json(200, body);
    }

    private AasResponse element(String id, IdShortPath path, Representation representation, Modifiers modifiers,
                                RequestContext ctx) {
        if (representation == Representation.REFERENCE) {
            var submodel = resolver.submodel(id, ctx).orElseThrow(() -> submodelNotFound(id));
            var chain = path.resolve(submodel).orElseThrow(() -> elementNotFound(id, path));
            return AasResponse.json(200, json.write(References.ofElement(id, path, chain), Reference.class));
        }
        var element = resolver.element(id, path, ctx).orElseThrow(() -> elementNotFound(id, path));
        var level = modifiers.level();
        byte[] body = switch (representation) {
            case NORMAL -> json.write(Views.withModifiers(element, level, modifiers.extent()), SubmodelElement.class);
            case METADATA -> json.write(Views.metadata(element), SubmodelElement.class);
            case VALUE -> {
                if (element instanceof Operation || element instanceof Capability) {
                    throw new BadRequestException("Submodel element '" + path + "' is an "
                            + (element instanceof Operation ? "Operation" : "Capability")
                            + " and has no ValueOnly representation");
                }
                yield json.writeValue(valueOnly.toValueOnly(Views.withModifiers(element, level, modifiers.extent())));
            }
            case PATH -> json.writeList(IdShortPaths.of(element, path, level), String.class);
            case REFERENCE -> throw new IllegalStateException("handled above");
        };
        return AasResponse.json(200, body);
    }

    private static IdShortPath topLevel(SubmodelElement element) {
        return new IdShortPath(List.of(new IdShortPath.Key(element.getIdShort())));
    }

    static SubmodelFilter filter(Map<String, List<String>> query) {
        var semanticId = single(query, "semanticId");
        String decodedSemanticId = null;
        if (semanticId != null) {
            try {
                decodedSemanticId = IdEncoder.decode(semanticId);
            } catch (IllegalArgumentException e) {
                throw new BadRequestException("Invalid semanticId '" + semanticId + "': not Base64URL-encoded", e);
            }
        }
        return new SubmodelFilter(decodedSemanticId, single(query, "idShort"));
    }

    static PageRequest pageRequest(Map<String, List<String>> query) {
        var limit = single(query, "limit");
        Integer parsed = null;
        if (limit != null) {
            try {
                parsed = Integer.valueOf(limit);
            } catch (NumberFormatException e) {
                throw new BadRequestException("Invalid limit '" + limit + "': not a number", e);
            }
            if (parsed < 1) {
                throw new BadRequestException("Invalid limit '" + limit + "': must be at least 1");
            }
        }
        return new PageRequest(parsed, single(query, "cursor"));
    }

    private static String single(Map<String, List<String>> query, String name) {
        var values = query.getOrDefault(name, List.of());
        if (values.size() > 1) {
            throw new BadRequestException("Query parameter '" + name + "' must not be repeated");
        }
        return values.isEmpty() ? null : values.getFirst();
    }

    private static NotFoundException submodelNotFound(String id) {
        return new NotFoundException("Submodel '" + id + "' not found");
    }

    private static NotFoundException elementNotFound(String id, IdShortPath path) {
        return new NotFoundException("Submodel element '" + path + "' not found in submodel '" + id + "'");
    }
}
```

```java
package org.eclipse.slm.aas.server.core.handler;

import org.eclipse.digitaltwin.aas4j.v3.model.Environment;
import org.eclipse.digitaltwin.aas4j.v3.model.Submodel;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultEnvironment;
import org.eclipse.slm.aas.core.description.ServiceDescription;
import org.eclipse.slm.aas.core.id.IdEncoder;
import org.eclipse.slm.aas.core.paging.PageRequest;
import org.eclipse.slm.aas.server.core.description.ServedProfiles;
import org.eclipse.slm.aas.server.core.endpoint.AasEndpoint;
import org.eclipse.slm.aas.server.core.error.BadRequestException;
import org.eclipse.slm.aas.server.core.error.NotFoundException;
import org.eclipse.slm.aas.server.core.error.NotImplementedException;
import org.eclipse.slm.aas.server.core.http.AasResponse;
import org.eclipse.slm.aas.server.core.json.AasServerJson;
import org.eclipse.slm.aas.server.core.provider.RequestContext;
import org.eclipse.slm.aas.server.core.provider.SubmodelFilter;
import org.eclipse.slm.aas.server.core.routing.SubmodelLister;
import org.eclipse.slm.aas.server.core.routing.SubmodelResolver;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** {@code GET /description} and {@code GET /serialization}. */
final class ServiceReads {

    private final AasEndpoint endpoint;
    private final SubmodelResolver resolver;
    private final SubmodelLister lister;
    private final AasServerJson json = AasServerJson.shared();

    ServiceReads(AasEndpoint endpoint, SubmodelResolver resolver, SubmodelLister lister) {
        this.endpoint = endpoint;
        this.resolver = resolver;
        this.lister = lister;
    }

    AasResponse description() {
        var description = new ServiceDescription(ServedProfiles.uris(endpoint));
        return AasResponse.json(200, json.write(description, ServiceDescription.class));
    }

    /**
     * The JSON environment of the requested submodels. Phase 2 serves {@code application/json} only (XML and AASX
     * answer 501) and has no shells and concept descriptions: any {@code aasIds} is not found, and
     * {@code includeConceptDescriptions} adds nothing. Without ids, all listable submodels are included.
     */
    AasResponse serialization(Map<String, List<String>> query, List<String> accept, RequestContext ctx) {
        if (!acceptsJson(accept)) {
            throw new NotImplementedException("Serialization formats other than application/json are not"
                    + " implemented by this server; requested: " + String.join(", ", accept));
        }
        var include = query.getOrDefault("includeConceptDescriptions", List.of("true"));
        if (include.size() != 1 || !(include.getFirst().equals("true") || include.getFirst().equals("false"))) {
            throw new BadRequestException("includeConceptDescriptions must be true or false");
        }
        var aasIds = decodeAll(query.getOrDefault("aasIds", List.of()), "aasIds");
        if (!aasIds.isEmpty()) {
            throw new NotFoundException("Asset Administration Shell '" + aasIds.getFirst() + "' not found");
        }
        var submodelIds = decodeAll(query.getOrDefault("submodelIds", List.of()), "submodelIds");
        var submodels = new ArrayList<Submodel>();
        if (submodelIds.isEmpty()) {
            submodels.addAll(lister.list(SubmodelFilter.none(), PageRequest.unpaged(), ctx).items());
        } else {
            for (var id : submodelIds) {
                submodels.add(resolver.submodel(id, ctx)
                        .orElseThrow(() -> new NotFoundException("Submodel '" + id + "' not found")));
            }
        }
        Environment environment = new DefaultEnvironment.Builder().submodels(submodels).build();
        return AasResponse.json(200, json.write(environment, Environment.class));
    }

    private static boolean acceptsJson(List<String> accept) {
        if (accept.isEmpty()) {
            return true;
        }
        for (var header : accept) {
            for (var range : header.split(",")) {
                var type = range.split(";")[0].trim().toLowerCase(Locale.ROOT);
                if (type.equals("application/json") || type.equals("*/*") || type.equals("application/*")
                        || type.isEmpty()) {
                    return true;
                }
            }
        }
        return false;
    }

    private static List<String> decodeAll(List<String> encoded, String name) {
        var decoded = new ArrayList<String>();
        for (var value : encoded) {
            try {
                decoded.add(IdEncoder.decode(value));
            } catch (IllegalArgumentException e) {
                throw new BadRequestException("Invalid " + name + " value '" + value + "': not Base64URL-encoded", e);
            }
        }
        return decoded;
    }
}
```

- [ ] **Step 5: Implement the handler**

```java
package org.eclipse.slm.aas.server.core.handler;

import org.eclipse.slm.aas.server.core.endpoint.AasEndpoint;
import org.eclipse.slm.aas.server.core.error.AasServerException;
import org.eclipse.slm.aas.server.core.error.ErrorResponses;
import org.eclipse.slm.aas.server.core.error.MethodNotAllowedException;
import org.eclipse.slm.aas.server.core.error.NotFoundException;
import org.eclipse.slm.aas.server.core.error.NotImplementedException;
import org.eclipse.slm.aas.server.core.http.AasRequest;
import org.eclipse.slm.aas.server.core.http.AasResponse;
import org.eclipse.slm.aas.server.core.provider.RequestContext;
import org.eclipse.slm.aas.server.core.routing.RouteParser;
import org.eclipse.slm.aas.server.core.routing.SubmodelLister;
import org.eclipse.slm.aas.server.core.routing.SubmodelResolver;

import java.util.Objects;

/**
 * Serves one {@link AasEndpoint} for any adapter: {@link #matches(String)} tells the adapter which requests belong
 * to the endpoint, {@link #handle(AasRequest)} answers them. Never throws: every error becomes a response with a
 * specification {@code Result} body (400, 404, 405, 501, or 500 with a correlation id). Thread-safe.
 */
public final class AasEndpointHandler {

    private final AasEndpoint endpoint;
    private final RouteParser parser;
    private final SubmodelReads submodelReads;
    private final ServiceReads serviceReads;
    private final ErrorResponses errors;

    /** A handler with the system clock and random correlation ids for 500 responses. */
    public AasEndpointHandler(AasEndpoint endpoint) {
        this(endpoint, new ErrorResponses());
    }

    /** For tests: with a fixed clock and correlation ids. */
    public AasEndpointHandler(AasEndpoint endpoint, ErrorResponses errors) {
        this.endpoint = Objects.requireNonNull(endpoint, "endpoint");
        this.errors = Objects.requireNonNull(errors, "errors");
        this.parser = new RouteParser(endpoint.apiVersion());
        var resolver = new SubmodelResolver(endpoint.submodelProviders());
        var lister = new SubmodelLister(endpoint.submodelProviders(), endpoint.listErrorPolicy());
        this.submodelReads = new SubmodelReads(endpoint.apiVersion(), resolver, lister);
        this.serviceReads = new ServiceReads(endpoint, resolver, lister);
    }

    /** The endpoint this handler serves. */
    public AasEndpoint endpoint() {
        return endpoint;
    }

    /**
     * Whether a request path belongs to this endpoint: it starts with the base path, followed by one of the API
     * roots this endpoint serves ({@code submodels}, {@code description}, {@code serialization}, {@code query}).
     * Other paths, including other paths below the base path, are left to the application.
     *
     * @param rawPath the percent-encoded path within the application
     */
    public boolean matches(String rawPath) {
        var segments = PathSegments.decode(rawPath);
        if (segments.isEmpty()) {
            return false;
        }
        var match = endpoint.basePath().match(segments.get());
        return match.isPresent() && segments.get().size() > match.get().consumed()
                && RouteParser.isApiRoot(segments.get().get(match.get().consumed()));
    }

    /** Answers a request; never throws. */
    public AasResponse handle(AasRequest request) {
        try {
            var notFound = new NotFoundException("No AAS API resource at '" + request.rawPath() + "'");
            var segments = PathSegments.decode(request.rawPath()).orElseThrow(() -> notFound);
            var match = endpoint.basePath().match(segments).orElseThrow(() -> notFound);
            var route = parser.parse(segments.subList(match.consumed(), segments.size()))
                    .orElseThrow(() -> notFound);
            switch (route.disposition(request.method())) {
                case NOT_ALLOWED -> throw new MethodNotAllowedException(request.method(), route.methods());
                case NOT_IMPLEMENTED -> throw new NotImplementedException(route.describe(request.method())
                        + " is not implemented by this server");
                case SERVE -> {
                }
            }
            var query = QueryParameters.parse(request.rawQuery());
            var ctx = new RequestContext(endpoint.apiVersion(), endpoint.externalBaseUrl().orElse(request.baseUrl()),
                    match.variables(), request.principal(), request.bearerToken());
            return switch (route.kind()) {
                case DESCRIPTION -> serviceReads.description();
                case SERIALIZATION -> serviceReads.serialization(query, request.header("Accept"), ctx);
                default -> submodelReads.read(route, query, ctx);
            };
        } catch (AasServerException e) {
            return errors.of(e);
        } catch (RuntimeException e) {
            return errors.internalError(e);
        }
    }
}
```

- [ ] **Step 6: Run the tests**

Command of Task 2, Step 8. Expected: `Tests run: 100, Failures: 0, Errors: 0, Skipped: 0`, `BUILD SUCCESS`. Two `ERROR … ErrorResponses -- Internal server error, correlation id …` log lines are expected (the 500 tests).

- [ ] **Step 7: Commit**

```bash
git add aas.server/aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/handler \
        aas.server/aas.server.core/src/test/java/org/eclipse/slm/aas/server/core/handler
git commit -m "feat(server): Serve the Submodel Repository read routes, /description and JSON /serialization"
```

Part A is complete; continue with Part B, Task 10.
