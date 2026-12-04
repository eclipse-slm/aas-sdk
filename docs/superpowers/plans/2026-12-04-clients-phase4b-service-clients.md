# Clients Redesign Phase 4b: Submodel Service and AAS Service Clients — Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Add the client modules `aas.clients.submodel-service` (Submodel Service API, profiles SSP-001 Full, SSP-002 Read, SSP-003 Value, V3.0 – V3.2: every endpoint including `$metadata`, `$value`, `$reference`, `$path`, attachments, sync/async and ValueOnly operation invocation, `/serialization`) and `aas.clients.shell-service` (AAS Service API, SSP-001 Full, SSP-002 Read: shell, asset information, thumbnail, submodel references, and the nested submodels through the Submodel Service client), each with WireMock contract tests, BaSyx milestone-15 integration tests and a Spring factory; then record the phase 4 facts and decisions in the spec.

**Architecture:** A `SubmodelServiceClient` is bound to one submodel: a Feign target at `{root}{submodelPath}` (`/submodel` for a standalone service, `/submodels/{b64}` in a repository, `/aas/submodels/{b64}` or `/shells/{b64}/submodels/{b64}` below a shell), plus root targets for `/description` and `/serialization`. `builder(serviceUrl)` creates the standalone form and resolves profiles like every other client; `boundTo(rootConfig, submodelPath, activeProfiles)` creates the bound form without any request. `AasServiceClient` works the same way (`/aas` or `/shells/{b64}`) and returns bound `SubmodelServiceClient`s from `submodel(id)`, mapping its active AAS Service profile to the matching Submodel Service profile. Phase 5 repository clients reuse both `boundTo` methods.

**Tech Stack:** Java 21, Maven, OpenFeign 13.19 with `feign-hc5` and `feign-form` (phase 4a), aas4j 2.0.2, Spring 7 (`spring-context`, `spring-cloud-commons` `DiscoveryClient`), JUnit 5/6, AssertJ, Mockito, WireMock 3.13.2, Testcontainers 1.21.4 with `eclipsebasyx/submodel-service` and `eclipsebasyx/aas-environment` `2.0.0-milestone-15`.

**Spec:** `docs/superpowers/specs/2026-12-03-aas-clients-redesign-design.md` (§2, §3.1 – §3.9, §4, §5). **Prerequisite:** phase 4a (`docs/superpowers/plans/2026-12-04-clients-phase4a-core.md`) is complete on this branch: `Modifiers`, `Attachment`/`AttachmentCodec`, `OperationRequestValueOnly`/`OperationResultValueOnly`, `AasClientConfig.withBaseUrl`, `SerializationApi`/`SerializationFormat` and the HttpClient 5 transport exist in `aas.clients.core`.

---

## Context for the engineer

### Repository and conventions

- Repo root: `/home/operation/Development/aas-sdk`. Multi-module Maven build; parent `pom.xml` (groupId `org.eclipse.slm`, artifactId `aas`, version `1.1.0-SNAPSHOT`). This plan creates `aas.clients.submodel-service` and `aas.clients.shell-service`, adds one container class to `aas.test` and one builder option to `AasEnvironmentTestContainer`, registers both modules in the root `pom.xml`, and updates the spec. Do not touch the old `aas.clients` module.
- Work on the branch `feature/clients-phase4-services` (phase 4a is already committed there). Stay on it.
- **Commit messages must not contain any AI or co-author attribution** (no `Co-Authored-By`, no "Generated with", no session links). This applies to every commit of this plan, whatever a tool suggests.
- The working tree contains untracked files that are not part of this work: `.claude/` and `docs/superpowers/plans/2026-09-17-aas-operation-invoke.md`. Never commit them. Always `git add` explicit paths, never `git add -A` or `git add .`.
- The new modules follow `aas.clients.submodel-registry` (phase 1) and `aas.clients.shell-registry` (phase 2): same POM layout, `AbstractAasClient`/`AbstractAasClientBuilder`, profile enums implementing `ServiceProfile`, operation enums implementing `ServiceOperation`, `require(operation)` as the first HTTP-relevant statement of every method (after argument validation), a `@Component` factory using `ServiceUrlResolver`, and the test split `*ProfileTest` / `*ClientRequestTest` / `*ClientProfileTest` / `*ClientFactoryTest` / `*ClientFactorySpringTest` / `*ClientIntegrationTest`.
- FQCN rule (spec §2): the new modules reuse the FQCNs of the old `aas.clients` module where a class exists there. The old module has `org.eclipse.slm.aas.clients.submodelservice.SubmodelServiceClient` (a wrapper around BaSyx `ConnectedSubmodelService`, no factory) and no shell service client; the new names are therefore `org.eclipse.slm.aas.clients.submodelservice.SubmodelServiceClient` (+ `SubmodelServiceClientFactory`) and `org.eclipse.slm.aas.clients.shellservice.AasServiceClient` (+ `AasServiceClientFactory`). The old `SubmodelOperationInvoker` (dispatches between service and repository clients) is not ported here; see open questions at the end of the spec section added in Task 13.
- Javadoc style: short sentences, `{@code …}`; `boundTo` methods carry the "<b>Internal:</b> used by client implementations; not part of the public API and may change without notice." line because only repository and shell clients should call them.
- Test runs: `-Dsurefire.failIfNoSpecifiedTests=false` lets `-Dtest=…` filter across the `-am` reactor; `-Dgpg.skip=true` is needed for every build. Integration tests (`*IntegrationTest`) need Docker and run in the normal surefire execution.

### SwaggerHub specs (checked 2026-12-04: every version of `Plattform_i40/SubmodelServiceSpecification` and `Plattform_i40/AssetAdministrationShellServiceSpecification`, every profile entry)

- Versions: V3.0, V3.0.1, V3.0.2, V3.0.3, V3.0.4 (profile URIs `…/API/3/0/…`), V3.1.0 – V3.1.3 (`…/3/1/…`), V3.2.0 (`…/3/2/…`). Each version has one SwaggerHub entry per profile (`V3.x_SSP-00n`). **No entry of these two services is mislabeled** (each entry's paths match its profile name), unlike some registry entries found in phase 2. Defects found: the description text of Submodel Service `V3.0_SSP-002` says "Full profile" although the paths are the Read profile; `V3.0.2_SSP-001` and `V3.0.2_SSP-002` of the Submodel Service cannot be resolved (HTTP 422, broken `$ref`), V3.0.1 and V3.0.3 are used instead; the AAS Service spells the async path `invoke-asnyc` in **every** version (Submodel Service: `invoke-async`) — the client uses `invoke-async`, which is what the Submodel Service spec and servers use.
- `/description` profile lists: V3.0 is a closed enum with the old-style names; from V3.0.2 on the list is open. The profile URIs are `https://admin-shell.io/aas/API/3/<minor>/SubmodelServiceSpecification/SSP-00n` and `…/AssetAdministrationShellServiceSpecification/SSP-00n`; `ProfileUri.parse` (phase 1) parses them; profile strings in other forms are ignored by detection.
- The operation sets of each profile are identical in V3.0 – V3.2 (V3.1 and V3.2 add no endpoint to these services; there is no `$signed` yet). Only schemas changed: `GetSubmodelElementsValueResult.result` is an **array** up to V3.0.3 and an **object** from V3.0.4 (the client reads both, `SubmodelElementsValuePage`); `OperationRequestAsync.clientTimeoutDuration` is required from V3.1.2.
- `/description` and `/serialization` are at the **service root**; the submodel is at `/submodel`, the shell at `/aas`.

Submodel Service operations (38 in SSP-001 incl. `GET /description`; all relative to `/submodel`; `L` = `level`, `E` = `extent`, `P` = paging `limit`/`cursor`):

| Operation (enum) | HTTP | Query | SSP-002 Read | SSP-003 Value |
|---|---|---|---|---|
| `GET_SUBMODEL` | `GET /submodel` | L, E | x | x |
| `PUT_SUBMODEL` | `PUT /submodel` | (L=deep) | | |
| `PATCH_SUBMODEL` | `PATCH /submodel` | (L=core) | | |
| `GET_SUBMODEL_METADATA` / `PATCH_…` | `GET`/`PATCH /submodel/$metadata` | — | GET | |
| `GET_SUBMODEL_VALUE` / `PATCH_…` | `GET`/`PATCH /submodel/$value` | L, E | GET | GET |
| `GET_SUBMODEL_REFERENCE` | `GET /submodel/$reference` | (L=core) | x | |
| `GET_SUBMODEL_PATH` | `GET /submodel/$path` | L | x | |
| `GET_ALL_SUBMODEL_ELEMENTS` | `GET /submodel/submodel-elements` | P, L, E | x | |
| `POST_SUBMODEL_ELEMENT` | `POST /submodel/submodel-elements` | — | | |
| `GET_ALL_SUBMODEL_ELEMENTS_METADATA` | `GET …/submodel-elements/$metadata` | P | x | |
| `GET_ALL_SUBMODEL_ELEMENTS_VALUE` | `GET …/submodel-elements/$value` | P, L, E | x | |
| `GET_ALL_SUBMODEL_ELEMENTS_REFERENCE` | `GET …/submodel-elements/$reference` | P (L=core) | x | |
| `GET_ALL_SUBMODEL_ELEMENTS_PATH` | `GET …/submodel-elements/$path` | P, L | x | |
| `GET`/`PUT`/`POST`/`PATCH`/`DELETE_SUBMODEL_ELEMENT_BY_PATH` | `…/submodel-elements/{idShortPath}` | GET: L, E | GET | |
| `GET`/`PATCH_SUBMODEL_ELEMENT_BY_PATH_METADATA` | `…/{idShortPath}/$metadata` | — | GET | |
| `GET`/`PATCH_SUBMODEL_ELEMENT_BY_PATH_VALUE` | `…/{idShortPath}/$value` | GET: L, E | GET | |
| `GET_SUBMODEL_ELEMENT_BY_PATH_REFERENCE` | `…/{idShortPath}/$reference` | (L=core) | x | |
| `GET_SUBMODEL_ELEMENT_BY_PATH_PATH` | `…/{idShortPath}/$path` | L | x | |
| `GET`/`PUT`/`DELETE_FILE_BY_PATH` | `…/{idShortPath}/attachment` | — | GET | |
| `INVOKE_OPERATION` / `_VALUE_ONLY` | `POST …/{idShortPath}/invoke[/$value]` | — | | x |
| `INVOKE_OPERATION_ASYNC` / `_VALUE_ONLY` | `POST …/{idShortPath}/invoke-async[/$value]` | — | | |
| `GET_OPERATION_ASYNC_STATUS` | `GET …/{idShortPath}/operation-status/{handleId}` | — | | |
| `GET_OPERATION_ASYNC_RESULT` / `_VALUE_ONLY` | `GET …/{idShortPath}/operation-results/{handleId}[/$value]` | — | | |
| `GENERATE_SERIALIZATION_BY_IDS` | `GET /serialization` (root) | `aasIds`, `submodelIds`, `includeConceptDescriptions` | x | |

SSP-002 Read = every GET except the async status/result endpoints (17 operations + `/description` = 18 SwaggerHub operations). SSP-003 Value = `GET /submodel`, `GET /submodel/$value`, `POST …/invoke`, `POST …/invoke/$value` (4 + `/description` = 5). Modifiers in parentheses are allowed by the spec but carry no choice (only one value) and are never sent; the client offers `Modifiers` overloads only for normal GETs, `$value` GETs and `$path` GETs, and rejects `extent` on `$path` (Task 3 tests). Status codes: PUT element 204 (201 allowed from V3.1), DELETE attachment 200, invoke-async 202 + `Location`, operation-status 200 (`BaseOperationResult`) or 302 to the result.

AAS Service operations (relative to `/aas`; 50 in SSP-001 V3.0.1+ = `/description` + the 13 below + the 36 Submodel Service operations under `/aas/submodels/{submodelIdentifier}` (all of its 38 except `/description` and `/serialization`); V3.0 had a 51st, `DELETE /aas`, removed in V3.0.1):

| Operation (enum) | HTTP | SSP-002 Read |
|---|---|---|
| `GET_ASSET_ADMINISTRATION_SHELL` / `PUT_…` | `GET`/`PUT /aas` | GET |
| `GET_ASSET_ADMINISTRATION_SHELL_REFERENCE` | `GET /aas/$reference` | x |
| `GET_ASSET_INFORMATION` / `PUT_…` | `GET`/`PUT /aas/asset-information` | GET |
| `GET_THUMBNAIL` / `PUT_…` / `DELETE_…` | `/aas/asset-information/thumbnail` (PUT multipart `fileName`+`file`) | GET |
| `GET_ALL_SUBMODEL_REFERENCES` / `POST_SUBMODEL_REFERENCE` | `GET` (P) / `POST /aas/submodel-refs` | GET |
| `DELETE_SUBMODEL_REFERENCE` | `DELETE /aas/submodel-refs/{submodelIdentifier}` | |
| `DELETE_SUBMODEL_BY_ID` | `DELETE /aas/submodels/{submodelIdentifier}` | |
| `GENERATE_SERIALIZATION_BY_IDS` | `GET /serialization` (root) | x |
| *(Submodel Service API)* | `/aas/submodels/{submodelIdentifier}/…` | Read profile of the Submodel Service |

SSP-002 Read: 23 operations = `/description` + the 6 marked above + the 16 Submodel Service read operations below `/aas/submodels/{id}` (SSP-002 of the Submodel Service minus `/description` and `/serialization`). Deviations of the nested superpath from the standalone Submodel Service (all versions): element `PUT` has no `level`, element `PATCH` allows `level=deep|core`, element `$value` GET has no `extent`; and `DELETE /aas/submodels/{id}` exists only there (`DELETE_SUBMODEL_BY_ID`).

### Design decision: how the shell client exposes the nested submodel API

The 36 operations under `/aas/submodels/{submodelIdentifier}` are, apart from three modifier details, exactly the Submodel Service API. Options considered:

1. **Duplicate them on `AasServiceClient`** (`getSubmodelElement(submodelId, idShortPath)` …): 36 extra methods with an extra id parameter, a second copy of every request test, and the same again in the phase 5 shell repository. Rejected.
2. **Share one generic Feign interface with a path prefix parameter**: Feign request lines cannot take a variable number of path segments without encoding `/`, and the javadoc/profile checks would still be duplicated. Rejected.
3. **Chosen: return a bound `SubmodelServiceClient`.** `AasServiceClient.submodel(submodelId)` returns `SubmodelServiceClient.boundTo(config(), shellPath + "/submodels/" + Base64URL(submodelId), mappedProfiles)`. No request is sent; the bound client shares auth, TLS, timeouts and API version, keeps `/description` and `/serialization` at the root, and checks its operations against the Submodel Service profile that belongs to the active AAS Service profile (`AasServiceProfile.submodelProfile()`: SSP-001 → Submodel SSP-001, SSP-002 → Submodel SSP-002, same version; an unrestricted shell client gives an unrestricted submodel client). The same `boundTo` is what the phase 5 repository clients use for `/submodels/{id}` and `/shells/{id}` (spec §2: "repository clients reuse service clients").

Consequences: `aas.clients.shell-service` depends on `aas.clients.submodel-service` (spec §2 said "→ core" only; Task 13 corrects it). The three modifier differences of the nested superpath are not modelled: the bound client may send `extent` on an element `$value` GET, which the shell spec does not list (servers ignore unknown query parameters; recorded as an open question). `DELETE_SUBMODEL_BY_ID` stays on `AasServiceClient.deleteSubmodel(id)`.

### BaSyx milestone-15 facts (probed with docker and curl on 2026-12-04; containers removed afterwards)

Standalone `eclipsebasyx/submodel-service:2.0.0-milestone-15` (port 8081): needs `BASYX_SUBMODELSERVICE_SUBMODEL_FILE=<path>` with **one Submodel** in JSON (not an environment); the container copies it in (Task 7). `GET /description` → `{"profiles":[]}` (so `detectProfile()` falls back to unrestricted/latest; `DetectionFallback.FAIL` throws). Implemented: `GET /submodel`, `$value`, `$metadata`, `submodel-elements` (+ paging), element CRUD, element `$value` GET/PATCH, attachments (no `Content-Disposition` on download). **Not** implemented: `PUT`/`PATCH`/`DELETE /submodel` → 405; `$reference` and `$path` → 404; invoke → 404.

`eclipsebasyx/aas-environment:2.0.0-milestone-15`, Submodel Service API under `/submodels/{b64}`:

| Area | Behaviour |
|---|---|
| `/description` | lists only Submodel/AAS **Repository** profiles (V3.0) — a bound client therefore gets its profiles from the caller |
| modifiers | `level` and `extent` are ignored everywhere |
| `$value` | Operations are left out (200); `GET …/Op/$value` → 500; a Range with `xs:double` → 400 |
| `$reference`, `$path`, element `$metadata`, element `$reference` | 404 (Spring error body); `…/E/$metadata` is treated as an idShort |
| paging | elements sorted alphabetically by idShort; cursor = Base64URL of the last idShort; `limit=0` → everything |
| writes | `PUT /submodels/{id}` 204; `PATCH` submodel or element → 405; POST element → 201 without `Location`, duplicate → 409; POST into a Property → 201 but ignored; PUT on `List[0]` reorders the list; `[`/`]` must be percent-encoded |
| `PATCH …/$value` | element: only JSON strings for Property values (numbers → 500); collection with a missing child → 500 after partially applying; list → 501. Submodel `$value` with a ValueOnly object → 400 (BaSyx expects a list of normal elements and **replaces all elements** — never call it against BaSyx) |
| attachments | `PUT` multipart (`file` + required `fileName`) → 204 and overwrites the File's `contentType`; `GET` sends `Content-Type` and `Content-Disposition: attachment; filename="…"`; `DELETE` → 200, then `GET` → 404; non-File element → 412 |
| invoke | without delegation → 405 (`NotInvokableException`). With qualifier `{"type":"invocationDelegation","value":"<url>"}` BaSyx POSTs the input + inoutput `OperationVariable`s as **one flat JSON array** to `<url>` and expects an array of output variables back; the delegation target host must be allowlisted with `BASYX_SUBMODELREPOSITORY_FEATURE_OPERATION_DELEGATION_SECURITY_ALLOWLIST_HOSTS=<host>` (private/loopback hosts are blocked otherwise → 424). Result: `{"success":true,"inoutputArguments":[…],"outputArguments":[…]}` — no `executionState`, no `messages`; `clientTimeoutDuration` is ignored |
| not implemented | `invoke/$value`, `invoke-async`, `operation-status`, `operation-results` → 404 |
| errors | body is a BaSyx message array `[{"code":…,"messageType":"Error","text":…}]`, the Spring default error object, or empty |

AAS Service API under `/shells/{b64}` (no standalone image exists): `GET` works, `PUT` → 204, `PATCH` → 405, `$reference` → 404; `asset-information` GET/PUT (204); thumbnail PUT multipart → 204, GET without `Content-Disposition`, DELETE → 200, missing → 404; `submodel-refs` sorted, cursor paging works (a full last page still returns a cursor), POST → 201, duplicate → 409 with an **empty** body, DELETE → 204. The nested superpath `/shells/{b64}/submodels/{b64}/…` answers **404 for everything**, so nested access is covered by WireMock tests only.

Integration tests reach a WireMock delegate on the host from inside the container through `org.testcontainers.Testcontainers.exposeHostPorts(port)` and the host name `host.testcontainers.internal`, which must be allowlisted (Task 7 adds `withOperationDelegationAllowedHosts` to `AasEnvironmentTestContainer`). `exposeHostPorts` must be called **before** the container starts.

### Other decisions

- **Element 404s:** every method that addresses one element (`…/{idShortPath}/…`) maps `NotFoundException` to `SubmodelElementNotFoundException` (a subclass, with `getIdShortPath()`), so callers can tell "element missing" from "submodel missing" by type. `findSubmodelElement` returns `Optional.empty()` on 404.
- **Operation status/results take `(idShortPath, AsyncHandle)`**: the handle alone is not enough, because the URL contains the operation's path. Handle ids are sent as received (`encoded = true`, `decodeSlash = false`), status uses a Feign target with `followRedirects(false)` (302 = finished, spec §3.7b), and `await…` delegates to `AsyncResponses.await`.
- **Typed vs. ValueOnly invocation:** `invokeOperation(path, OperationRequest)` → aas4j `OperationResult`; `invokeOperationValueOnly(path, OperationRequestValueOnly)` → `OperationResultValueOnly`; the same pair for async results.
- **Buffering:** attachments, thumbnails and serializations are `Attachment`s held in memory (phase 4a decision; streaming in phase 6).
- **Serialization ids** are given unencoded and Base64URL-encoded by the client; empty lists are not sent; `SerializationFormat.AASX` selects the AASX media type of the active API version.
- **BaSyx-specific workarounds stay out of the clients.** Tests that patch values against BaSyx use `ValueOnlyMapper.forVersion(V3_0).withPropertyValuesAsStrings(true)` (phase 3).

## File structure

```
pom.xml                                                         (modify: two <module> entries)
aas.clients.submodel-service/pom.xml
aas.clients.submodel-service/src/main/java/org/eclipse/slm/aas/clients/submodelservice/
    SubmodelServiceOperation.java          37 operations + FULL/READ/VALUE sets
    SubmodelServiceProfile.java            SSP-001/002/003 x V3.0/V3.1/V3.2
    SubmodelServiceApi.java                Feign binding relative to the submodel URL
    SubmodelServiceAsyncApi.java           invoke-async and operation-status (Response, no redirects)
    SubmodelElementsValueResultDto.java    paged $value list (array or object result)
    SubmodelElementsValuePage.java         public page of element values
    SubmodelElementNotFoundException.java  404 on an element path
    SubmodelServiceClient.java             the client (+ Builder)
    SubmodelServiceClientFactory.java      Spring factory (aas.submodel-service.url / submodel-service)
aas.clients.submodel-service/src/test/java/org/eclipse/slm/aas/clients/submodelservice/
    Submodels.java, SubmodelServiceProfileTest.java, SubmodelServiceClientRequestTest.java,
    SubmodelServiceClientOperationTest.java, SubmodelServiceClientProfileTest.java,
    SubmodelServiceClientFactoryTest.java, SubmodelServiceClientFactorySpringTest.java,
    SubmodelServiceClientIntegrationTest.java, SubmodelServiceClientBoundIntegrationTest.java
aas.clients.submodel-service/src/test/resources/it-submodel.json
aas.test/src/main/java/org/eclipse/slm/aas/testcontainers/SubmodelServiceTestContainer.java
aas.test/src/main/java/org/eclipse/slm/aas/testcontainers/AasEnvironmentTestContainer.java   (modify: delegation allowlist)
aas.clients.shell-service/pom.xml
aas.clients.shell-service/src/main/java/org/eclipse/slm/aas/clients/shellservice/
    AasServiceOperation.java, AasServiceProfile.java, AasServiceApi.java,
    AasServiceClient.java, AasServiceClientFactory.java
aas.clients.shell-service/src/test/java/org/eclipse/slm/aas/clients/shellservice/
    Shells.java, AasServiceProfileTest.java, AasServiceClientRequestTest.java, AasServiceClientProfileTest.java,
    AasServiceClientFactoryTest.java, AasServiceClientFactorySpringTest.java, AasServiceClientIntegrationTest.java
docs/superpowers/specs/2026-12-03-aas-clients-redesign-design.md                              (modify)
```

---

### Task 1: Module `aas.clients.submodel-service`, operations and profiles

**Files:**
- Modify: `pom.xml`
- Create: `aas.clients.submodel-service/pom.xml`
- Create: `aas.clients.submodel-service/src/main/java/org/eclipse/slm/aas/clients/submodelservice/SubmodelServiceOperation.java`
- Create: `aas.clients.submodel-service/src/main/java/org/eclipse/slm/aas/clients/submodelservice/SubmodelServiceProfile.java`
- Test: `aas.clients.submodel-service/src/test/java/org/eclipse/slm/aas/clients/submodelservice/SubmodelServiceProfileTest.java`

- [ ] **Step 1: Create the module**

In the root `pom.xml`, in `<modules>`, directly after `<module>aas.clients.submodel-registry</module>`, add:

```xml
        <module>aas.clients.submodel-service</module>
```

Create `aas.clients.submodel-service/pom.xml`:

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
    </parent>

    <artifactId>aas.clients.submodel-service</artifactId>
    <packaging>jar</packaging>

    <name>Eclipse SLM AAS SDK Clients - Submodel Service</name>
    <description>Client for the AAS Submodel Service API (V3.0 - V3.2).</description>

    <dependencies>
        <dependency>
            <groupId>org.eclipse.slm</groupId>
            <artifactId>aas.clients.core</artifactId>
            <version>${project.version}</version>
        </dependency>
        <!-- Testing -->
        <dependency>
            <groupId>org.eclipse.slm</groupId>
            <artifactId>aas.test</artifactId>
            <version>${project.version}</version>
            <scope>test</scope>
        </dependency>
        <dependency>
            <groupId>org.testcontainers</groupId>
            <artifactId>junit-jupiter</artifactId>
            <scope>test</scope>
        </dependency>
        <dependency>
            <groupId>org.wiremock</groupId>
            <artifactId>wiremock-standalone</artifactId>
            <version>${wiremock.version}</version>
            <scope>test</scope>
        </dependency>
    </dependencies>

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

- [ ] **Step 2: Write the failing test**

Create `aas.clients.submodel-service/src/test/java/org/eclipse/slm/aas/clients/submodelservice/SubmodelServiceProfileTest.java`:

```java
package org.eclipse.slm.aas.clients.submodelservice;

import org.eclipse.slm.aas.clients.core.profile.ProfileUri;
import org.eclipse.slm.aas.clients.core.version.ApiVersion;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.EnumSet;

import static org.assertj.core.api.Assertions.assertThat;
import static org.eclipse.slm.aas.clients.submodelservice.SubmodelServiceOperation.*;

class SubmodelServiceProfileTest {

    @Test
    void catalogCoversAllVersionsAndProfiles() {
        assertThat(Arrays.stream(SubmodelServiceProfile.values()).map(SubmodelServiceProfile::uri)).containsExactly(
                "https://admin-shell.io/aas/API/3/0/SubmodelServiceSpecification/SSP-001",
                "https://admin-shell.io/aas/API/3/0/SubmodelServiceSpecification/SSP-002",
                "https://admin-shell.io/aas/API/3/0/SubmodelServiceSpecification/SSP-003",
                "https://admin-shell.io/aas/API/3/1/SubmodelServiceSpecification/SSP-001",
                "https://admin-shell.io/aas/API/3/1/SubmodelServiceSpecification/SSP-002",
                "https://admin-shell.io/aas/API/3/1/SubmodelServiceSpecification/SSP-003",
                "https://admin-shell.io/aas/API/3/2/SubmodelServiceSpecification/SSP-001",
                "https://admin-shell.io/aas/API/3/2/SubmodelServiceSpecification/SSP-002",
                "https://admin-shell.io/aas/API/3/2/SubmodelServiceSpecification/SSP-003");
    }

    @Test
    void fullProfileHasAll37Operations() {
        assertThat(SubmodelServiceProfile.SSP_001_V3_2.operations()).hasSize(37)
                .containsExactlyInAnyOrderElementsOf(EnumSet.allOf(SubmodelServiceOperation.class));
    }

    @Test
    void readProfileHasEveryGetExceptAsyncStatusAndResults() {
        assertThat(SubmodelServiceProfile.SSP_002_V3_0.operations()).hasSize(17)
                .contains(GET_SUBMODEL, GET_SUBMODEL_PATH, GET_ALL_SUBMODEL_ELEMENTS_VALUE, GET_FILE_BY_PATH,
                        GET_SUBMODEL_ELEMENT_BY_PATH_REFERENCE, GENERATE_SERIALIZATION_BY_IDS)
                .doesNotContain(GET_OPERATION_ASYNC_STATUS, GET_OPERATION_ASYNC_RESULT, INVOKE_OPERATION,
                        PUT_SUBMODEL, PATCH_SUBMODEL_ELEMENT_BY_PATH_VALUE, PUT_FILE_BY_PATH);
    }

    @Test
    void valueProfileReadsValuesAndInvokesSynchronously() {
        assertThat(SubmodelServiceProfile.SSP_003_V3_1.operations()).containsExactlyInAnyOrder(
                GET_SUBMODEL, GET_SUBMODEL_VALUE, INVOKE_OPERATION, INVOKE_OPERATION_VALUE_ONLY);
    }

    @Test
    void everyOperationExistsSinceV30() {
        assertThat(EnumSet.allOf(SubmodelServiceOperation.class))
                .allSatisfy(op -> assertThat(op.since()).isEqualTo(ApiVersion.V3_0));
    }

    @Test
    void matchesParsedUriAndLooksUpByVersionAndId() {
        var uri = ProfileUri.parse("https://admin-shell.io/aas/API/3/1/SubmodelServiceSpecification/SSP-003")
                .orElseThrow();

        assertThat(Arrays.stream(SubmodelServiceProfile.values()).filter(p -> p.matches(uri)))
                .containsExactly(SubmodelServiceProfile.SSP_003_V3_1);
        assertThat(SubmodelServiceProfile.of(ApiVersion.V3_2, "SSP-002")).contains(SubmodelServiceProfile.SSP_002_V3_2);
        assertThat(SubmodelServiceProfile.of(ApiVersion.V3_2, "SSP-009")).isEmpty();
    }
}
```

- [ ] **Step 3: Run the test to verify it fails**

Run: `mvn -pl aas.clients.submodel-service -am test -Dtest='SubmodelServiceProfileTest' -Dsurefire.failIfNoSpecifiedTests=false -Dgpg.skip=true 2>&1 | grep -E 'Tests run:|FAIL|ERROR|BUILD' | tail -15`
Expected: `COMPILATION ERROR` — `cannot find symbol … class SubmodelServiceProfile`.

- [ ] **Step 4: Implement the catalog**

Create `aas.clients.submodel-service/src/main/java/org/eclipse/slm/aas/clients/submodelservice/SubmodelServiceOperation.java`:

```java
package org.eclipse.slm.aas.clients.submodelservice;

import org.eclipse.slm.aas.clients.core.profile.ServiceOperation;

import java.util.Collections;
import java.util.EnumSet;
import java.util.Set;

/**
 * All operations of the Submodel Service Specification (named after the spec's operationIds). Every operation
 * exists since V3.0; {@code GET /description} is always allowed and therefore not listed.
 */
public enum SubmodelServiceOperation implements ServiceOperation {

    GET_SUBMODEL,
    PUT_SUBMODEL,
    PATCH_SUBMODEL,
    GET_SUBMODEL_METADATA,
    PATCH_SUBMODEL_METADATA,
    GET_SUBMODEL_VALUE,
    PATCH_SUBMODEL_VALUE,
    GET_SUBMODEL_REFERENCE,
    GET_SUBMODEL_PATH,
    GET_ALL_SUBMODEL_ELEMENTS,
    POST_SUBMODEL_ELEMENT,
    GET_ALL_SUBMODEL_ELEMENTS_METADATA,
    GET_ALL_SUBMODEL_ELEMENTS_VALUE,
    GET_ALL_SUBMODEL_ELEMENTS_REFERENCE,
    GET_ALL_SUBMODEL_ELEMENTS_PATH,
    GET_SUBMODEL_ELEMENT_BY_PATH,
    PUT_SUBMODEL_ELEMENT_BY_PATH,
    POST_SUBMODEL_ELEMENT_BY_PATH,
    PATCH_SUBMODEL_ELEMENT_BY_PATH,
    DELETE_SUBMODEL_ELEMENT_BY_PATH,
    GET_SUBMODEL_ELEMENT_BY_PATH_METADATA,
    PATCH_SUBMODEL_ELEMENT_BY_PATH_METADATA,
    GET_SUBMODEL_ELEMENT_BY_PATH_VALUE,
    PATCH_SUBMODEL_ELEMENT_BY_PATH_VALUE,
    GET_SUBMODEL_ELEMENT_BY_PATH_REFERENCE,
    GET_SUBMODEL_ELEMENT_BY_PATH_PATH,
    GET_FILE_BY_PATH,
    PUT_FILE_BY_PATH,
    DELETE_FILE_BY_PATH,
    INVOKE_OPERATION,
    INVOKE_OPERATION_VALUE_ONLY,
    INVOKE_OPERATION_ASYNC,
    INVOKE_OPERATION_ASYNC_VALUE_ONLY,
    GET_OPERATION_ASYNC_STATUS,
    GET_OPERATION_ASYNC_RESULT,
    GET_OPERATION_ASYNC_RESULT_VALUE_ONLY,
    GENERATE_SERIALIZATION_BY_IDS;

    /** SSP-001 (Full): every operation. */
    static final Set<SubmodelServiceOperation> FULL =
            Collections.unmodifiableSet(EnumSet.allOf(SubmodelServiceOperation.class));

    /** SSP-002 (Read): every GET except operation status and results. */
    static final Set<SubmodelServiceOperation> READ = Collections.unmodifiableSet(EnumSet.of(
            GET_SUBMODEL, GET_SUBMODEL_METADATA, GET_SUBMODEL_VALUE, GET_SUBMODEL_REFERENCE, GET_SUBMODEL_PATH,
            GET_ALL_SUBMODEL_ELEMENTS, GET_ALL_SUBMODEL_ELEMENTS_METADATA, GET_ALL_SUBMODEL_ELEMENTS_VALUE,
            GET_ALL_SUBMODEL_ELEMENTS_REFERENCE, GET_ALL_SUBMODEL_ELEMENTS_PATH,
            GET_SUBMODEL_ELEMENT_BY_PATH, GET_SUBMODEL_ELEMENT_BY_PATH_METADATA, GET_SUBMODEL_ELEMENT_BY_PATH_VALUE,
            GET_SUBMODEL_ELEMENT_BY_PATH_REFERENCE, GET_SUBMODEL_ELEMENT_BY_PATH_PATH,
            GET_FILE_BY_PATH, GENERATE_SERIALIZATION_BY_IDS));

    /** SSP-003 (Value): the submodel, its value and synchronous invocation. */
    static final Set<SubmodelServiceOperation> VALUE = Collections.unmodifiableSet(EnumSet.of(
            GET_SUBMODEL, GET_SUBMODEL_VALUE, INVOKE_OPERATION, INVOKE_OPERATION_VALUE_ONLY));
}
```

Create `aas.clients.submodel-service/src/main/java/org/eclipse/slm/aas/clients/submodelservice/SubmodelServiceProfile.java`:

```java
package org.eclipse.slm.aas.clients.submodelservice;

import org.eclipse.slm.aas.clients.core.profile.ServiceProfile;
import org.eclipse.slm.aas.clients.core.version.ApiVersion;

import java.util.Optional;
import java.util.Set;

/**
 * Profiles of the Submodel Service Specification (SwaggerHub {@code Plattform_i40/SubmodelServiceSpecification}).
 * The operation sets are the same in V3.0, V3.1 and V3.2.
 */
public enum SubmodelServiceProfile implements ServiceProfile {

    /** Full profile, V3.0. */
    SSP_001_V3_0(ApiVersion.V3_0, "SSP-001", SubmodelServiceOperation.FULL),
    /** Read profile, V3.0. */
    SSP_002_V3_0(ApiVersion.V3_0, "SSP-002", SubmodelServiceOperation.READ),
    /** Value profile, V3.0. */
    SSP_003_V3_0(ApiVersion.V3_0, "SSP-003", SubmodelServiceOperation.VALUE),
    SSP_001_V3_1(ApiVersion.V3_1, "SSP-001", SubmodelServiceOperation.FULL),
    SSP_002_V3_1(ApiVersion.V3_1, "SSP-002", SubmodelServiceOperation.READ),
    SSP_003_V3_1(ApiVersion.V3_1, "SSP-003", SubmodelServiceOperation.VALUE),
    SSP_001_V3_2(ApiVersion.V3_2, "SSP-001", SubmodelServiceOperation.FULL),
    SSP_002_V3_2(ApiVersion.V3_2, "SSP-002", SubmodelServiceOperation.READ),
    SSP_003_V3_2(ApiVersion.V3_2, "SSP-003", SubmodelServiceOperation.VALUE);

    public static final String SPECIFICATION_NAME = "SubmodelServiceSpecification";

    private final ApiVersion version;
    private final String profileId;
    private final Set<SubmodelServiceOperation> operations;

    SubmodelServiceProfile(ApiVersion version, String profileId, Set<SubmodelServiceOperation> operations) {
        this.version = version;
        this.profileId = profileId;
        this.operations = operations;
    }

    @Override
    public ApiVersion version() {
        return version;
    }

    @Override
    public String specificationName() {
        return SPECIFICATION_NAME;
    }

    @Override
    public String profileId() {
        return profileId;
    }

    @Override
    public Set<SubmodelServiceOperation> operations() {
        return operations;
    }

    /** The profile with this version and id, e.g. {@code (V3_1, "SSP-002")}. */
    public static Optional<SubmodelServiceProfile> of(ApiVersion version, String profileId) {
        for (var profile : values()) {
            if (profile.version == version && profile.profileId.equals(profileId)) {
                return Optional.of(profile);
            }
        }
        return Optional.empty();
    }
}
```

- [ ] **Step 5: Run the test to verify it passes**

Run: `mvn -pl aas.clients.submodel-service -am test -Dtest='SubmodelServiceProfileTest' -Dsurefire.failIfNoSpecifiedTests=false -Dgpg.skip=true 2>&1 | grep -E 'Tests run:|FAIL|ERROR|BUILD' | tail -15`
Expected: 6 tests pass; `BUILD SUCCESS`.

- [ ] **Step 6: Commit**

```bash
git add pom.xml aas.clients.submodel-service/pom.xml \
        aas.clients.submodel-service/src/main/java/org/eclipse/slm/aas/clients/submodelservice/SubmodelServiceOperation.java \
        aas.clients.submodel-service/src/main/java/org/eclipse/slm/aas/clients/submodelservice/SubmodelServiceProfile.java \
        aas.clients.submodel-service/src/test/java/org/eclipse/slm/aas/clients/submodelservice/SubmodelServiceProfileTest.java
git commit -m "feat(clients-submodel-service): Add module with operation and profile catalog"
```

---

### Task 2: Feign bindings and result types of the Submodel Service

**Files:**
- Create: `aas.clients.submodel-service/src/main/java/org/eclipse/slm/aas/clients/submodelservice/SubmodelServiceApi.java`
- Create: `aas.clients.submodel-service/src/main/java/org/eclipse/slm/aas/clients/submodelservice/SubmodelServiceAsyncApi.java`
- Create: `aas.clients.submodel-service/src/main/java/org/eclipse/slm/aas/clients/submodelservice/SubmodelElementsValueResultDto.java`
- Create: `aas.clients.submodel-service/src/main/java/org/eclipse/slm/aas/clients/submodelservice/SubmodelElementsValuePage.java`
- Create: `aas.clients.submodel-service/src/main/java/org/eclipse/slm/aas/clients/submodelservice/SubmodelElementNotFoundException.java`

These are package-private Feign interfaces and small value types without behaviour of their own; their request shape is tested through the client in Tasks 3 and 4 (same as the registry `…Api` interfaces in phases 1 and 2). Note the request lines `"GET ?level=…"`, `"PUT"` and `"PATCH"` without a path: the Feign target URL already ends with the submodel path, and Task 3's tests verify that these hit exactly `{root}/submodel`.

- [ ] **Step 1: Create the Feign interfaces**

`SubmodelServiceApi.java`:

```java
package org.eclipse.slm.aas.clients.submodelservice;

import feign.Headers;
import feign.Param;
import feign.RequestLine;
import feign.form.FormData;
import org.eclipse.digitaltwin.aas4j.v3.model.OperationRequest;
import org.eclipse.digitaltwin.aas4j.v3.model.OperationResult;
import org.eclipse.digitaltwin.aas4j.v3.model.Reference;
import org.eclipse.digitaltwin.aas4j.v3.model.Submodel;
import org.eclipse.digitaltwin.aas4j.v3.model.SubmodelElement;
import org.eclipse.slm.aas.clients.core.attachment.Attachment;
import org.eclipse.slm.aas.clients.core.operation.OperationRequestValueOnly;
import org.eclipse.slm.aas.clients.core.operation.OperationResultValueOnly;
import org.eclipse.slm.aas.clients.core.paging.PagedResultDto;
import org.eclipse.slm.aas.clients.core.valueonly.ValueOnly;

import java.util.List;

/**
 * Raw HTTP binding of the Submodel Service API, relative to the URL of the submodel itself
 * ({@code {service}/submodel}, {@code {repository}/submodels/{id}} or {@code {shell}/submodels/{id}}). The
 * idShort paths are encoded by Feign ({@code [} and {@code ]} become {@code %5B}/{@code %5D}). Unset query
 * parameters ({@code null}) are not sent. Use {@link SubmodelServiceClient}.
 */
interface SubmodelServiceApi {

    // --- Submodel ---------------------------------------------------------------------------------

    @RequestLine("GET ?level={level}&extent={extent}")
    Submodel getSubmodel(@Param("level") String level, @Param("extent") String extent);

    @RequestLine("PUT")
    void putSubmodel(Submodel submodel);

    @RequestLine("PATCH")
    void patchSubmodel(Submodel submodel);

    @RequestLine("GET /$metadata")
    Submodel getSubmodelMetadata();

    @RequestLine("PATCH /$metadata")
    void patchSubmodelMetadata(Submodel metadata);

    @RequestLine("GET /$value?level={level}&extent={extent}")
    ValueOnly getSubmodelValue(@Param("level") String level, @Param("extent") String extent);

    @RequestLine("PATCH /$value")
    void patchSubmodelValue(ValueOnly value);

    @RequestLine("GET /$reference")
    Reference getSubmodelReference();

    @RequestLine("GET /$path?level={level}")
    List<String> getSubmodelPath(@Param("level") String level);

    // --- All submodel elements --------------------------------------------------------------------

    @RequestLine("GET /submodel-elements?limit={limit}&cursor={cursor}&level={level}&extent={extent}")
    PagedResultDto<SubmodelElement> getAllSubmodelElements(@Param("limit") Integer limit,
                                                           @Param("cursor") String cursor,
                                                           @Param("level") String level,
                                                           @Param("extent") String extent);

    @RequestLine("POST /submodel-elements")
    SubmodelElement postSubmodelElement(SubmodelElement element);

    @RequestLine("GET /submodel-elements/$metadata?limit={limit}&cursor={cursor}")
    PagedResultDto<SubmodelElement> getAllSubmodelElementsMetadata(@Param("limit") Integer limit,
                                                                   @Param("cursor") String cursor);

    @RequestLine("GET /submodel-elements/$value?limit={limit}&cursor={cursor}&level={level}&extent={extent}")
    SubmodelElementsValueResultDto getAllSubmodelElementsValue(@Param("limit") Integer limit,
                                                               @Param("cursor") String cursor,
                                                               @Param("level") String level,
                                                               @Param("extent") String extent);

    @RequestLine("GET /submodel-elements/$reference?limit={limit}&cursor={cursor}")
    PagedResultDto<Reference> getAllSubmodelElementsReference(@Param("limit") Integer limit,
                                                              @Param("cursor") String cursor);

    @RequestLine("GET /submodel-elements/$path?limit={limit}&cursor={cursor}&level={level}")
    PagedResultDto<String> getAllSubmodelElementsPath(@Param("limit") Integer limit,
                                                      @Param("cursor") String cursor,
                                                      @Param("level") String level);

    // --- One submodel element ---------------------------------------------------------------------

    @RequestLine("GET /submodel-elements/{idShortPath}?level={level}&extent={extent}")
    SubmodelElement getSubmodelElement(@Param("idShortPath") String idShortPath,
                                       @Param("level") String level,
                                       @Param("extent") String extent);

    @RequestLine("PUT /submodel-elements/{idShortPath}")
    void putSubmodelElement(@Param("idShortPath") String idShortPath, SubmodelElement element);

    @RequestLine("POST /submodel-elements/{idShortPath}")
    SubmodelElement postSubmodelElement(@Param("idShortPath") String idShortPath, SubmodelElement element);

    @RequestLine("PATCH /submodel-elements/{idShortPath}")
    void patchSubmodelElement(@Param("idShortPath") String idShortPath, SubmodelElement element);

    @RequestLine("DELETE /submodel-elements/{idShortPath}")
    void deleteSubmodelElement(@Param("idShortPath") String idShortPath);

    @RequestLine("GET /submodel-elements/{idShortPath}/$metadata")
    SubmodelElement getSubmodelElementMetadata(@Param("idShortPath") String idShortPath);

    @RequestLine("PATCH /submodel-elements/{idShortPath}/$metadata")
    void patchSubmodelElementMetadata(@Param("idShortPath") String idShortPath, SubmodelElement metadata);

    @RequestLine("GET /submodel-elements/{idShortPath}/$value?level={level}&extent={extent}")
    ValueOnly getSubmodelElementValue(@Param("idShortPath") String idShortPath,
                                      @Param("level") String level,
                                      @Param("extent") String extent);

    @RequestLine("PATCH /submodel-elements/{idShortPath}/$value")
    void patchSubmodelElementValue(@Param("idShortPath") String idShortPath, ValueOnly value);

    @RequestLine("GET /submodel-elements/{idShortPath}/$reference")
    Reference getSubmodelElementReference(@Param("idShortPath") String idShortPath);

    @RequestLine("GET /submodel-elements/{idShortPath}/$path?level={level}")
    List<String> getSubmodelElementPath(@Param("idShortPath") String idShortPath, @Param("level") String level);

    // --- Attachments ------------------------------------------------------------------------------

    @RequestLine("GET /submodel-elements/{idShortPath}/attachment")
    @Headers("Accept: */*")
    Attachment getFile(@Param("idShortPath") String idShortPath);

    @RequestLine("PUT /submodel-elements/{idShortPath}/attachment")
    @Headers("Content-Type: multipart/form-data")
    void putFile(@Param("idShortPath") String idShortPath,
                 @Param("fileName") String fileName,
                 @Param("file") FormData file);

    @RequestLine("DELETE /submodel-elements/{idShortPath}/attachment")
    void deleteFile(@Param("idShortPath") String idShortPath);

    // --- Operations (synchronous and results) -----------------------------------------------------

    @RequestLine("POST /submodel-elements/{idShortPath}/invoke")
    OperationResult invokeOperation(@Param("idShortPath") String idShortPath, OperationRequest request);

    @RequestLine("POST /submodel-elements/{idShortPath}/invoke/$value")
    OperationResultValueOnly invokeOperationValueOnly(@Param("idShortPath") String idShortPath,
                                                      OperationRequestValueOnly request);

    @RequestLine(value = "GET /submodel-elements/{idShortPath}/operation-results/{handleId}", decodeSlash = false)
    OperationResult getOperationResult(@Param("idShortPath") String idShortPath,
                                       @Param(value = "handleId", encoded = true) String handleId);

    @RequestLine(value = "GET /submodel-elements/{idShortPath}/operation-results/{handleId}/$value",
            decodeSlash = false)
    OperationResultValueOnly getOperationResultValueOnly(@Param("idShortPath") String idShortPath,
                                                         @Param(value = "handleId", encoded = true) String handleId);
}
```

`SubmodelServiceAsyncApi.java`:

```java
package org.eclipse.slm.aas.clients.submodelservice;

import feign.Param;
import feign.RequestLine;
import feign.Response;
import org.eclipse.digitaltwin.aas4j.v3.model.OperationRequest;
import org.eclipse.slm.aas.clients.core.operation.OperationRequestValueOnly;

/**
 * Asynchronous invocation; raw responses because status codes and {@code Location} headers carry the protocol.
 * Created with redirects disabled, because 302 from the status endpoint means "finished".
 */
interface SubmodelServiceAsyncApi {

    @RequestLine("POST /submodel-elements/{idShortPath}/invoke-async")
    Response invokeOperationAsync(@Param("idShortPath") String idShortPath, OperationRequest request);

    @RequestLine("POST /submodel-elements/{idShortPath}/invoke-async/$value")
    Response invokeOperationAsyncValueOnly(@Param("idShortPath") String idShortPath,
                                           OperationRequestValueOnly request);

    @RequestLine(value = "GET /submodel-elements/{idShortPath}/operation-status/{handleId}", decodeSlash = false)
    Response getOperationStatus(@Param("idShortPath") String idShortPath,
                                @Param(value = "handleId", encoded = true) String handleId);
}
```

- [ ] **Step 2: Create the result types**

`SubmodelElementsValueResultDto.java`:

```java
package org.eclipse.slm.aas.clients.submodelservice;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import org.eclipse.slm.aas.clients.core.paging.PagingMetadata;
import org.eclipse.slm.aas.clients.core.valueonly.ValueOnly;

import java.util.Optional;

/** Wire format of {@code GetSubmodelElementsValueResult}. */
@JsonIgnoreProperties(ignoreUnknown = true)
record SubmodelElementsValueResultDto(@JsonProperty("paging_metadata") PagingMetadata pagingMetadata,
                                      @JsonProperty("result") ValueOnly result) {

    SubmodelElementsValuePage toPage() {
        var cursor = Optional.ofNullable(pagingMetadata).map(PagingMetadata::cursor).filter(c -> !c.isBlank());
        return new SubmodelElementsValuePage(result, cursor);
    }
}
```

`SubmodelElementsValuePage.java`:

```java
package org.eclipse.slm.aas.clients.submodelservice;

import org.eclipse.slm.aas.clients.core.valueonly.ValueNode;
import org.eclipse.slm.aas.clients.core.valueonly.ValueOnly;

import java.util.Optional;

/**
 * One page of {@code GET …/submodel-elements/$value}. From V3.0.4 on, {@code values} is one ValueOnly object keyed
 * by the idShorts of the elements on this page (e.g. {@code {"Temp": 21.5, "Coll": {...}}}); servers that follow
 * V3.0 to V3.0.3 send a list of the bare values instead.
 *
 * @param values     the values of this page; an empty object if the server sent none
 * @param nextCursor cursor of the next page, if there is one
 */
public record SubmodelElementsValuePage(ValueOnly values, Optional<String> nextCursor) {

    public SubmodelElementsValuePage {
        values = values == null ? ValueOnly.of(ValueNode.object(java.util.Map.of())) : values;
        nextCursor = nextCursor == null ? Optional.empty() : nextCursor;
    }

    public boolean hasNext() {
        return nextCursor.isPresent();
    }
}
```

`SubmodelElementNotFoundException.java`:

```java
package org.eclipse.slm.aas.clients.submodelservice;

import org.eclipse.slm.aas.clients.core.error.NotFoundException;

/**
 * Thrown when the service answers 404 for an operation that addresses one submodel element by its idShort path
 * (get, put, patch, delete, its representations, attachment and invocation). Inside a repository or a shell, the
 * 404 may also mean that the submodel itself does not exist; the API does not say which.
 */
public class SubmodelElementNotFoundException extends NotFoundException {

    private final String idShortPath;

    /**
     * @param idShortPath the idShort path of the element, e.g. {@code Coll.List[0]}
     * @param source      the underlying 404 error; its status, messages and cause are preserved
     */
    public SubmodelElementNotFoundException(String idShortPath, NotFoundException source) {
        super("Submodel element '" + idShortPath + "' not found", source);
        this.idShortPath = idShortPath;
    }

    /** @return the idShort path of the element that was not found */
    public String getIdShortPath() {
        return idShortPath;
    }
}
```

- [ ] **Step 3: Compile**

Run: `mvn -q -pl aas.clients.submodel-service -am compile -Dgpg.skip=true 2>&1 | grep -E 'ERROR' | head`
Expected: no output.

- [ ] **Step 4: Commit**

```bash
git add aas.clients.submodel-service/src/main/java/org/eclipse/slm/aas/clients/submodelservice/SubmodelServiceApi.java \
        aas.clients.submodel-service/src/main/java/org/eclipse/slm/aas/clients/submodelservice/SubmodelServiceAsyncApi.java \
        aas.clients.submodel-service/src/main/java/org/eclipse/slm/aas/clients/submodelservice/SubmodelElementsValueResultDto.java \
        aas.clients.submodel-service/src/main/java/org/eclipse/slm/aas/clients/submodelservice/SubmodelElementsValuePage.java \
        aas.clients.submodel-service/src/main/java/org/eclipse/slm/aas/clients/submodelservice/SubmodelElementNotFoundException.java
git commit -m "feat(clients-submodel-service): Add Feign bindings and result types"
```

---

### Task 3: `SubmodelServiceClient` — submodel and submodel elements

**Files:**
- Create: `aas.clients.submodel-service/src/main/java/org/eclipse/slm/aas/clients/submodelservice/SubmodelServiceClient.java`
- Test: `aas.clients.submodel-service/src/test/java/org/eclipse/slm/aas/clients/submodelservice/Submodels.java`
- Test: `aas.clients.submodel-service/src/test/java/org/eclipse/slm/aas/clients/submodelservice/SubmodelServiceClientRequestTest.java`

- [ ] **Step 1: Write the fixtures and the failing test**

`Submodels.java`:

```java
package org.eclipse.slm.aas.clients.submodelservice;

import org.eclipse.digitaltwin.aas4j.v3.model.DataTypeDefXsd;
import org.eclipse.digitaltwin.aas4j.v3.model.Property;
import org.eclipse.digitaltwin.aas4j.v3.model.Submodel;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultProperty;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultSubmodel;

/** Test fixtures: aas4j objects and the JSON a server sends for them. */
final class Submodels {

    static final String SUBMODEL_ID = "urn:x:sm:1";

    private Submodels() {
    }

    static Property property(String idShort, String value) {
        return new DefaultProperty.Builder().idShort(idShort).valueType(DataTypeDefXsd.INT).value(value).build();
    }

    static Submodel submodel(String id, String idShort) {
        return new DefaultSubmodel.Builder().id(id).idShort(idShort)
                .submodelElements(property("Temp", "21"))
                .build();
    }

    static String submodelJson(String id, String idShort) {
        return """
                {"modelType":"Submodel","id":"%s","idShort":"%s","submodelElements":[%s]}"""
                .formatted(id, idShort, propertyJson("Temp", "21"));
    }

    static String propertyJson(String idShort, String value) {
        return """
                {"modelType":"Property","idShort":"%s","valueType":"xs:int","value":"%s"}""".formatted(idShort, value);
    }

    static String referenceJson(String... keyValues) {
        var keys = new StringBuilder();
        var types = new String[] {"Submodel", "Property", "Property", "Property"};
        for (int i = 0; i < keyValues.length; i++) {
            if (i > 0) {
                keys.append(',');
            }
            keys.append("{\"type\":\"").append(types[Math.min(i, types.length - 1)])
                    .append("\",\"value\":\"").append(keyValues[i]).append("\"}");
        }
        return "{\"type\":\"ModelReference\",\"keys\":[" + keys + "]}";
    }
}
```

`SubmodelServiceClientRequestTest.java`:

```java
package org.eclipse.slm.aas.clients.submodelservice;

import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import org.eclipse.digitaltwin.aas4j.v3.model.Property;
import org.eclipse.digitaltwin.aas4j.v3.model.SubmodelElement;
import org.eclipse.slm.aas.clients.core.auth.BearerTokenAuthRequestInterceptor;
import org.eclipse.slm.aas.clients.core.error.ConflictException;
import org.eclipse.slm.aas.clients.core.error.ServerErrorException;
import org.eclipse.slm.aas.clients.core.http.AasClientConfig;
import org.eclipse.slm.aas.clients.core.modifier.Modifiers;
import org.eclipse.slm.aas.clients.core.modifier.Modifiers.Extent;
import org.eclipse.slm.aas.clients.core.modifier.Modifiers.Level;
import org.eclipse.slm.aas.clients.core.paging.PageRequest;
import org.eclipse.slm.aas.clients.core.profile.ActiveProfiles;
import org.eclipse.slm.aas.clients.core.valueonly.ValueOnly;
import org.eclipse.slm.aas.clients.core.version.ApiVersion;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import static com.github.tomakehurst.wiremock.client.WireMock.*;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.eclipse.slm.aas.clients.submodelservice.Submodels.*;

class SubmodelServiceClientRequestTest {

    @RegisterExtension
    static WireMockExtension wm = WireMockExtension.newInstance().options(wireMockConfig().dynamicPort()).build();

    private SubmodelServiceClient client;

    @BeforeEach
    void setUp() {
        client = SubmodelServiceClient.builder(wm.baseUrl())
                .auth(new BearerTokenAuthRequestInterceptor("t0k"))
                .build();
    }

    // --- Submodel ---------------------------------------------------------------------------------

    @Test
    void getSubmodelSendsNoModifiersByDefault() {
        wm.stubFor(get(urlPathEqualTo("/submodel")).willReturn(okJson(submodelJson(SUBMODEL_ID, "sm"))));

        var submodel = client.getSubmodel();

        assertThat(submodel.getId()).isEqualTo(SUBMODEL_ID);
        assertThat(submodel.getSubmodelElements()).singleElement()
                .satisfies(e -> assertThat(((Property) e).getValue()).isEqualTo("21"));
        wm.verify(getRequestedFor(urlEqualTo("/submodel"))
                .withHeader("Authorization", equalTo("Bearer t0k"))
                .withHeader("Accept", equalTo("application/json")));
    }

    @Test
    void getSubmodelSendsModifiers() {
        wm.stubFor(get(urlPathEqualTo("/submodel")).willReturn(okJson(submodelJson(SUBMODEL_ID, "sm"))));

        client.getSubmodel(Modifiers.of(Level.CORE).withExtent(Extent.WITH_BLOB_VALUE));

        wm.verify(getRequestedFor(urlEqualTo("/submodel?level=core&extent=withBlobValue")));
    }

    @Test
    void putAndPatchSubmodel() {
        wm.stubFor(put("/submodel").willReturn(noContent()));
        wm.stubFor(patch(urlEqualTo("/submodel")).willReturn(noContent()));

        client.putSubmodel(submodel(SUBMODEL_ID, "sm"));
        client.patchSubmodel(submodel(SUBMODEL_ID, "patched"));

        wm.verify(putRequestedFor(urlEqualTo("/submodel"))
                .withHeader("Content-Type", containing("application/json"))
                .withRequestBody(matchingJsonPath("$.id", equalTo(SUBMODEL_ID)))
                .withRequestBody(matchingJsonPath("$.submodelElements[0].idShort", equalTo("Temp"))));
        wm.verify(patchRequestedFor(urlEqualTo("/submodel"))
                .withRequestBody(matchingJsonPath("$.idShort", equalTo("patched"))));
    }

    @Test
    void metadataRepresentation() {
        wm.stubFor(get("/submodel/$metadata").willReturn(okJson("""
                {"modelType":"Submodel","id":"urn:x:sm:1","idShort":"sm","kind":"Instance"}""")));
        wm.stubFor(patch(urlEqualTo("/submodel/$metadata")).willReturn(noContent()));

        var metadata = client.getSubmodelMetadata();
        client.patchSubmodelMetadata(metadata);

        assertThat(metadata.getIdShort()).isEqualTo("sm");
        assertThat(metadata.getSubmodelElements()).isEmpty();
        wm.verify(patchRequestedFor(urlEqualTo("/submodel/$metadata"))
                .withRequestBody(matchingJsonPath("$.id", equalTo(SUBMODEL_ID))));
    }

    @Test
    void valueRepresentationKeepsNumbersExact() {
        wm.stubFor(get(urlPathEqualTo("/submodel/$value"))
                .willReturn(okJson("{\"Temp\":21.50,\"Coll\":{\"Inner\":\"x\"}}")));
        wm.stubFor(patch(urlEqualTo("/submodel/$value")).willReturn(noContent()));

        var value = client.getSubmodelValue(Modifiers.of(Level.CORE));
        client.patchSubmodelValue(ValueOnly.parse("{\"Temp\":22.00}"));

        assertThat(value.get("Temp").asDecimal()).isEqualByComparingTo("21.5");
        assertThat(value.get("Coll.Inner").asText()).isEqualTo("x");
        wm.verify(getRequestedFor(urlEqualTo("/submodel/$value?level=core")));
        wm.verify(patchRequestedFor(urlEqualTo("/submodel/$value")).withRequestBody(equalTo("{\"Temp\":22.00}")));
    }

    @Test
    void referenceAndPathRepresentations() {
        wm.stubFor(get("/submodel/$reference").willReturn(okJson(referenceJson(SUBMODEL_ID))));
        wm.stubFor(get(urlPathEqualTo("/submodel/$path")).willReturn(okJson("[\"Temp\",\"Coll\",\"Coll.Inner\"]")));

        var reference = client.getSubmodelReference();
        var paths = client.getSubmodelPath(Modifiers.of(Level.DEEP));

        assertThat(reference.getKeys()).singleElement().satisfies(k -> assertThat(k.getValue()).isEqualTo(SUBMODEL_ID));
        assertThat(paths).containsExactly("Temp", "Coll", "Coll.Inner");
        wm.verify(getRequestedFor(urlEqualTo("/submodel/$path?level=deep")));
    }

    @Test
    void rejectsModifiersTheEndpointDoesNotAllowBeforeSending() {
        assertThatThrownBy(() -> client.getSubmodelPath(Modifiers.of(Extent.WITH_BLOB_VALUE)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("extent");
        assertThatThrownBy(() -> client.getAllSubmodelElementsPath(PageRequest.unpaged(),
                Modifiers.of(Extent.WITHOUT_BLOB_VALUE))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> client.getSubmodelElementPath("Coll", Modifiers.of(Extent.WITH_BLOB_VALUE)))
                .isInstanceOf(IllegalArgumentException.class);
        wm.verify(0, anyRequestedFor(anyUrl()));
    }

    // --- All submodel elements --------------------------------------------------------------------

    @Test
    void getAllSubmodelElementsPagesWithCursorAndModifiers() {
        wm.stubFor(get(urlPathEqualTo("/submodel/submodel-elements")).willReturn(okJson(
                "{\"paging_metadata\":{\"cursor\":\"VGVtcA\"},\"result\":[" + propertyJson("Temp", "21") + "]}")));

        var page = client.getAllSubmodelElements(new PageRequest(1, "QQ"), Modifiers.of(Extent.WITH_BLOB_VALUE));

        assertThat(page.items()).extracting(SubmodelElement::getIdShort).containsExactly("Temp");
        assertThat(page.nextCursor()).contains("VGVtcA");
        wm.verify(getRequestedFor(urlEqualTo("/submodel/submodel-elements?limit=1&cursor=QQ&extent=withBlobValue")));
    }

    @Test
    void streamAllFollowsCursors() {
        wm.stubFor(get(urlPathEqualTo("/submodel/submodel-elements")).withQueryParam("cursor", absent())
                .willReturn(okJson("{\"paging_metadata\":{\"cursor\":\"c1\"},\"result\":["
                        + propertyJson("A", "1") + "]}")));
        wm.stubFor(get(urlPathEqualTo("/submodel/submodel-elements")).withQueryParam("cursor", equalTo("c1"))
                .willReturn(okJson("{\"paging_metadata\":{},\"result\":[" + propertyJson("B", "2") + "]}")));

        assertThat(client.streamAllSubmodelElements(1).map(SubmodelElement::getIdShort)).containsExactly("A", "B");
        assertThat(client.streamAllSubmodelElements().map(SubmodelElement::getIdShort)).containsExactly("A", "B");
        wm.verify(getRequestedFor(urlEqualTo("/submodel/submodel-elements?limit=1&cursor=c1")));
    }

    @Test
    void elementListRepresentations() {
        wm.stubFor(get(urlPathEqualTo("/submodel/submodel-elements/$metadata")).willReturn(okJson(
                "{\"paging_metadata\":{},\"result\":[{\"modelType\":\"Property\",\"idShort\":\"Temp\",\"valueType\":\"xs:int\"}]}")));
        wm.stubFor(get(urlPathEqualTo("/submodel/submodel-elements/$value")).willReturn(okJson(
                "{\"paging_metadata\":{\"cursor\":\"x\"},\"result\":{\"Temp\":21}}")));
        wm.stubFor(get(urlPathEqualTo("/submodel/submodel-elements/$reference")).willReturn(okJson(
                "{\"paging_metadata\":{},\"result\":[" + referenceJson(SUBMODEL_ID, "Temp") + "]}")));
        wm.stubFor(get(urlPathEqualTo("/submodel/submodel-elements/$path")).willReturn(okJson(
                "{\"paging_metadata\":{},\"result\":[\"Temp\",\"Coll.Inner\"]}")));

        var metadata = client.getAllSubmodelElementsMetadata(PageRequest.of(5));
        var values = client.getAllSubmodelElementsValue(PageRequest.of(5), Modifiers.of(Level.CORE));
        var references = client.getAllSubmodelElementsReference(PageRequest.unpaged());
        var paths = client.getAllSubmodelElementsPath(PageRequest.unpaged(), Modifiers.of(Level.CORE));

        assertThat(metadata.items()).singleElement().satisfies(e -> assertThat(((Property) e).getValue()).isNull());
        assertThat(values.values().get("Temp").asInt()).isEqualTo(21);
        assertThat(values.nextCursor()).contains("x");
        assertThat(references.items()).singleElement().satisfies(r -> assertThat(r.getKeys()).hasSize(2));
        assertThat(paths.items()).containsExactly("Temp", "Coll.Inner");
        wm.verify(getRequestedFor(urlEqualTo("/submodel/submodel-elements/$metadata?limit=5")));
        wm.verify(getRequestedFor(urlEqualTo("/submodel/submodel-elements/$value?limit=5&level=core")));
        wm.verify(getRequestedFor(urlEqualTo("/submodel/submodel-elements/$reference")));
        wm.verify(getRequestedFor(urlEqualTo("/submodel/submodel-elements/$path?level=core")));
    }

    @Test
    void elementValueListOfOldServersIsAList() {
        wm.stubFor(get(urlPathEqualTo("/submodel/submodel-elements/$value"))
                .willReturn(okJson("{\"paging_metadata\":{},\"result\":[21,\"x\"]}")));

        var values = client.getAllSubmodelElementsValue(PageRequest.unpaged());

        assertThat(values.values().get("[1]").asText()).isEqualTo("x");
        assertThat(values.hasNext()).isFalse();
    }

    @Test
    void postTopLevelElementAndConflict() {
        wm.stubFor(post("/submodel/submodel-elements").willReturn(aResponse().withStatus(201)
                .withHeader("Content-Type", "application/json").withBody(propertyJson("New", "1"))));

        var created = client.postSubmodelElement(property("New", "1"));

        assertThat(created.getIdShort()).isEqualTo("New");
        wm.verify(postRequestedFor(urlEqualTo("/submodel/submodel-elements"))
                .withRequestBody(matchingJsonPath("$.modelType", equalTo("Property"))));

        wm.stubFor(post("/submodel/submodel-elements").willReturn(aResponse().withStatus(409)));
        assertThatThrownBy(() -> client.postSubmodelElement(property("New", "1")))
                .isInstanceOf(ConflictException.class);
    }

    // --- One submodel element ---------------------------------------------------------------------

    @Test
    void getElementEncodesBracketsOfIdShortPath() {
        wm.stubFor(get(urlPathEqualTo("/submodel/submodel-elements/Coll.List%5B0%5D"))
                .willReturn(okJson(propertyJson("Item", "7"))));

        var element = client.getSubmodelElement("Coll.List[0]", Modifiers.of(Level.DEEP));

        assertThat(((Property) element).getValue()).isEqualTo("7");
        wm.verify(getRequestedFor(urlEqualTo("/submodel/submodel-elements/Coll.List%5B0%5D?level=deep")));
    }

    @Test
    void elementNotFoundCarriesPathAndFindIsEmpty() {
        wm.stubFor(get(urlPathEqualTo("/submodel/submodel-elements/Nope")).willReturn(aResponse().withStatus(404)
                .withHeader("Content-Type", "application/json")
                .withBody("[{\"code\":404,\"messageType\":\"Error\",\"text\":\"Element with Id Nope does not exist\"}]")));

        assertThatThrownBy(() -> client.getSubmodelElement("Nope"))
                .isInstanceOfSatisfying(SubmodelElementNotFoundException.class, e -> {
                    assertThat(e.getIdShortPath()).isEqualTo("Nope");
                    assertThat(e.getStatus()).isEqualTo(404);
                    assertThat(e.getMessages()).extracting("text").containsExactly("Element with Id Nope does not exist");
                });
        assertThat(client.findSubmodelElement("Nope")).isEmpty();
    }

    @Test
    void writeElementByPath() {
        wm.stubFor(post("/submodel/submodel-elements/Coll").willReturn(aResponse().withStatus(201)
                .withHeader("Content-Type", "application/json").withBody(propertyJson("Child", "1"))));
        wm.stubFor(put("/submodel/submodel-elements/Coll.Child").willReturn(noContent()));
        wm.stubFor(patch(urlEqualTo("/submodel/submodel-elements/Coll.Child")).willReturn(noContent()));
        wm.stubFor(delete("/submodel/submodel-elements/Coll.Child").willReturn(noContent()));

        assertThat(client.postSubmodelElement("Coll", property("Child", "1")).getIdShort()).isEqualTo("Child");
        client.putSubmodelElement("Coll.Child", property("Child", "2"));
        client.patchSubmodelElement("Coll.Child", property("Child", "3"));
        client.deleteSubmodelElement("Coll.Child");

        wm.verify(postRequestedFor(urlEqualTo("/submodel/submodel-elements/Coll")));
        wm.verify(putRequestedFor(urlEqualTo("/submodel/submodel-elements/Coll.Child"))
                .withRequestBody(matchingJsonPath("$.value", equalTo("2"))));
        wm.verify(patchRequestedFor(urlEqualTo("/submodel/submodel-elements/Coll.Child"))
                .withRequestBody(matchingJsonPath("$.value", equalTo("3"))));
        wm.verify(deleteRequestedFor(urlEqualTo("/submodel/submodel-elements/Coll.Child")));
    }

    @Test
    void writeErrorsOnElementsAreMapped() {
        wm.stubFor(put("/submodel/submodel-elements/Gone").willReturn(notFound()));
        wm.stubFor(delete("/submodel/submodel-elements/Gone").willReturn(notFound()));
        wm.stubFor(patch(urlEqualTo("/submodel/submodel-elements/Bad/$value")).willReturn(serverError()));

        assertThatThrownBy(() -> client.putSubmodelElement("Gone", property("Gone", "1")))
                .isInstanceOf(SubmodelElementNotFoundException.class);
        assertThatThrownBy(() -> client.deleteSubmodelElement("Gone"))
                .isInstanceOf(SubmodelElementNotFoundException.class);
        assertThatThrownBy(() -> client.patchSubmodelElementValue("Bad", ValueOnly.parse("1")))
                .isInstanceOf(ServerErrorException.class);
    }

    @Test
    void elementRepresentations() {
        wm.stubFor(get("/submodel/submodel-elements/Temp/$metadata").willReturn(okJson(
                "{\"modelType\":\"Property\",\"idShort\":\"Temp\",\"valueType\":\"xs:int\"}")));
        wm.stubFor(patch(urlEqualTo("/submodel/submodel-elements/Temp/$metadata")).willReturn(noContent()));
        wm.stubFor(get(urlPathEqualTo("/submodel/submodel-elements/Temp/$value")).willReturn(okJson("21")));
        wm.stubFor(patch(urlEqualTo("/submodel/submodel-elements/Temp/$value")).willReturn(noContent()));
        wm.stubFor(get("/submodel/submodel-elements/Temp/$reference")
                .willReturn(okJson(referenceJson(SUBMODEL_ID, "Temp"))));
        wm.stubFor(get(urlPathEqualTo("/submodel/submodel-elements/Coll/$path"))
                .willReturn(okJson("[\"Coll\",\"Coll.Inner\"]")));

        assertThat(client.getSubmodelElementMetadata("Temp").getIdShort()).isEqualTo("Temp");
        client.patchSubmodelElementMetadata("Temp", property("Temp", null));
        assertThat(client.getSubmodelElementValue("Temp", Modifiers.of(Extent.WITH_BLOB_VALUE)).root().asInt()).isEqualTo(21);
        client.patchSubmodelElementValue("Temp", ValueOnly.parse("22"));
        assertThat(client.getSubmodelElementReference("Temp").getKeys()).hasSize(2);
        assertThat(client.getSubmodelElementPath("Coll")).containsExactly("Coll", "Coll.Inner");

        wm.verify(getRequestedFor(urlEqualTo("/submodel/submodel-elements/Temp/$value?extent=withBlobValue")));
        wm.verify(patchRequestedFor(urlEqualTo("/submodel/submodel-elements/Temp/$value")).withRequestBody(equalTo("22")));
        wm.verify(patchRequestedFor(urlEqualTo("/submodel/submodel-elements/Temp/$metadata"))
                .withRequestBody(matchingJsonPath("$.idShort", equalTo("Temp"))));
        wm.verify(getRequestedFor(urlEqualTo("/submodel/submodel-elements/Coll/$path")));
    }

    @Test
    void rejectsBlankIdShortPathBeforeSending() {
        assertThatThrownBy(() -> client.getSubmodelElement(" ")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> client.deleteSubmodelElement(null)).isInstanceOf(NullPointerException.class);
        wm.verify(0, anyRequestedFor(anyUrl()));
    }

    // --- Bound clients ----------------------------------------------------------------------------

    @Test
    void boundClientUsesSuperpathAndRootDescription() {
        var config = new AasClientConfig(wm.baseUrl() + "/api", null, false, null, null, null, null);
        var bound = SubmodelServiceClient.boundTo(config, "/submodels/dXJuOng6c206MQ",
                ActiveProfiles.unrestricted(ApiVersion.V3_0));
        wm.stubFor(get(urlPathEqualTo("/api/submodels/dXJuOng6c206MQ/submodel-elements/Temp/$value"))
                .willReturn(okJson("\"21\"")));
        wm.stubFor(get("/api/description").willReturn(okJson("{\"profiles\":[]}")));

        assertThat(bound.getSubmodelElementValue("Temp").root().asInt()).isEqualTo(21);
        assertThat(bound.getDescription().profiles()).isEmpty();
        assertThat(bound.submodelUrl()).isEqualTo(wm.baseUrl() + "/api/submodels/dXJuOng6c206MQ");
        assertThat(bound.apiVersion()).isEqualTo(ApiVersion.V3_0);
        assertThat(bound.valueOnlyMapper().apiVersion()).isEqualTo(ApiVersion.V3_0);
        assertThat(client.submodelUrl()).isEqualTo(wm.baseUrl() + "/submodel");
    }

    @Test
    void boundToValidatesItsPath() {
        var config = new AasClientConfig(wm.baseUrl(), null, false, null, null, null, null);
        var profiles = ActiveProfiles.unrestricted(ApiVersion.V3_1);

        assertThatThrownBy(() -> SubmodelServiceClient.boundTo(config, "submodels/x", profiles))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> SubmodelServiceClient.boundTo(config, "/submodels/x/", profiles))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> SubmodelServiceClient.boundTo(config, "/submodels/x", null))
                .isInstanceOf(NullPointerException.class);
        wm.verify(0, anyRequestedFor(anyUrl()));
    }
}
```

- [ ] **Step 2: Run the test to verify it fails**

Run: `mvn -pl aas.clients.submodel-service -am test -Dtest='SubmodelServiceClientRequestTest' -Dsurefire.failIfNoSpecifiedTests=false -Dgpg.skip=true 2>&1 | grep -E 'Tests run:|FAIL|ERROR|BUILD' | tail -15`
Expected: `COMPILATION ERROR` — `cannot find symbol … class SubmodelServiceClient`.

- [ ] **Step 3: Implement the client**

Create `aas.clients.submodel-service/src/main/java/org/eclipse/slm/aas/clients/submodelservice/SubmodelServiceClient.java`. The imports already include the types of Task 4 (attachments, operations, serialization); they are unused until then, which compiles without errors.

```java
package org.eclipse.slm.aas.clients.submodelservice;

import org.eclipse.digitaltwin.aas4j.v3.model.OperationRequest;
import org.eclipse.digitaltwin.aas4j.v3.model.OperationResult;
import org.eclipse.digitaltwin.aas4j.v3.model.Reference;
import org.eclipse.digitaltwin.aas4j.v3.model.Submodel;
import org.eclipse.digitaltwin.aas4j.v3.model.SubmodelElement;
import org.eclipse.slm.aas.clients.core.async.AsyncHandle;
import org.eclipse.slm.aas.clients.core.async.AsyncResponses;
import org.eclipse.slm.aas.clients.core.async.AsyncStatus;
import org.eclipse.slm.aas.clients.core.async.AsyncTimeoutException;
import org.eclipse.slm.aas.clients.core.attachment.Attachment;
import org.eclipse.slm.aas.clients.core.client.AbstractAasClient;
import org.eclipse.slm.aas.clients.core.client.AbstractAasClientBuilder;
import org.eclipse.slm.aas.clients.core.error.AasClientException;
import org.eclipse.slm.aas.clients.core.error.NotFoundException;
import org.eclipse.slm.aas.clients.core.http.AasClientConfig;
import org.eclipse.slm.aas.clients.core.http.AasFeignClientFactory;
import org.eclipse.slm.aas.clients.core.http.AttachmentCodec;
import org.eclipse.slm.aas.clients.core.http.FeignOptions;
import org.eclipse.slm.aas.clients.core.http.IdEncoder;
import org.eclipse.slm.aas.clients.core.modifier.Modifiers;
import org.eclipse.slm.aas.clients.core.modifier.Modifiers.Level;
import org.eclipse.slm.aas.clients.core.operation.OperationRequestValueOnly;
import org.eclipse.slm.aas.clients.core.operation.OperationResultValueOnly;
import org.eclipse.slm.aas.clients.core.paging.Page;
import org.eclipse.slm.aas.clients.core.paging.PageRequest;
import org.eclipse.slm.aas.clients.core.paging.Pages;
import org.eclipse.slm.aas.clients.core.profile.ActiveProfiles;
import org.eclipse.slm.aas.clients.core.profile.OperationNotSupportedByProfileException;
import org.eclipse.slm.aas.clients.core.serialization.SerializationApi;
import org.eclipse.slm.aas.clients.core.serialization.SerializationFormat;
import org.eclipse.slm.aas.clients.core.valueonly.ValueOnly;
import org.eclipse.slm.aas.clients.core.valueonly.ValueOnlyMapper;

import java.time.Duration;
import java.util.EnumSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;
import java.util.stream.Stream;

import static org.eclipse.slm.aas.clients.submodelservice.SubmodelServiceOperation.*;

/**
 * Client for the AAS Submodel Service API (V3.0 - V3.2, profiles SSP-001 Full, SSP-002 Read, SSP-003 Value).
 *
 * <p>A client is bound to one submodel. {@link #builder(String)} creates one for a standalone Submodel Service,
 * whose submodel lives at {@code {serviceUrl}/submodel}. Repository and shell clients create clients bound to
 * {@code /submodels/{id}} of their own URL with {@link #boundTo(AasClientConfig, String, ActiveProfiles)}.
 * {@code GET /description} and {@code GET /serialization} always go to the service root.
 *
 * <p>Every operation first checks that the active profile supports it and throws
 * {@link OperationNotSupportedByProfileException} without sending a request otherwise. Modifiers that the spec does
 * not allow for an endpoint cause an {@link IllegalArgumentException} before any request. idShort paths are passed
 * as they are ({@code Coll.List[0].Prop}); URL encoding is done internally. HTTP errors are mapped to subclasses of
 * {@link AasClientException}; a 404 for an operation on one element is a {@link SubmodelElementNotFoundException}.
 * Instances are thread-safe.
 *
 * <pre>{@code
 * var client = SubmodelServiceClient.builder("http://localhost:8081").detectProfile().build();
 * Submodel submodel = client.getSubmodel();
 * ValueOnly temperature = client.getSubmodelElementValue("Sensors.Temperature");
 * }</pre>
 */
public class SubmodelServiceClient extends AbstractAasClient {

    /** Path of the submodel in a standalone Submodel Service. */
    public static final String STANDALONE_SUBMODEL_PATH = "/submodel";

    private static final Set<Level> ALL_LEVELS = EnumSet.allOf(Level.class);

    private final String submodelPath;
    private final SubmodelServiceApi api;
    private final SubmodelServiceAsyncApi asyncApi;
    private final SerializationApi serializationApi;

    SubmodelServiceClient(AasClientConfig config) {
        super(config, List.of(SubmodelServiceProfile.values()));
        this.submodelPath = STANDALONE_SUBMODEL_PATH;
        this.api = createApi(config, submodelPath);
        this.asyncApi = createAsyncApi(config, submodelPath);
        this.serializationApi = AasFeignClientFactory.create(SerializationApi.class, config);
    }

    private SubmodelServiceClient(AasClientConfig config, String submodelPath, ActiveProfiles activeProfiles) {
        super(config, activeProfiles);
        this.submodelPath = validatePath(submodelPath);
        this.api = createApi(config, this.submodelPath);
        this.asyncApi = createAsyncApi(config, this.submodelPath);
        this.serializationApi = AasFeignClientFactory.create(SerializationApi.class, config);
    }

    private static SubmodelServiceApi createApi(AasClientConfig config, String submodelPath) {
        return AasFeignClientFactory.create(SubmodelServiceApi.class, config.withBaseUrl(config.baseUrl() + submodelPath),
                FeignOptions.defaults().withEncoder(AttachmentCodec.multipartEncoder()));
    }

    private static SubmodelServiceAsyncApi createAsyncApi(AasClientConfig config, String submodelPath) {
        // 302 from the status endpoint means "finished", so redirects must not be followed
        return AasFeignClientFactory.create(SubmodelServiceAsyncApi.class,
                config.withBaseUrl(config.baseUrl() + submodelPath),
                FeignOptions.defaults().withFollowRedirects(false));
    }

    private static String validatePath(String submodelPath) {
        Objects.requireNonNull(submodelPath, "submodelPath");
        if (!submodelPath.startsWith("/") || submodelPath.endsWith("/") || submodelPath.contains("?")) {
            throw new IllegalArgumentException("submodelPath must start with '/', not end with '/' and have no query: "
                    + submodelPath);
        }
        return submodelPath;
    }

    /**
     * Starts building a client for a standalone Submodel Service.
     *
     * @param serviceUrl root URL of the service, including an optional path prefix such as
     *                   {@code http://host:8081/api/v3.0}; the submodel is at {@code {serviceUrl}/submodel}
     * @return a new builder
     */
    public static Builder builder(String serviceUrl) {
        return new Builder(serviceUrl);
    }

    /**
     * Creates a client for the Submodel Service API that a repository or shell exposes under a superpath, e.g.
     * {@code /submodels/{id}} of a Submodel Repository or {@code /aas/submodels/{id}} of an AAS Service. No request
     * is sent: the profiles are given, not resolved.
     *
     * <p><b>Internal:</b> used by client implementations; not part of the public API and may change without notice.
     *
     * @param rootConfig     configuration whose base URL is the root of the service that exposes the superpath
     *                       (where {@code /description} and {@code /serialization} are)
     * @param submodelPath   path of the submodel below the root, with Base64URL-encoded identifiers, e.g.
     *                       {@code /submodels/dXJuOng}
     * @param activeProfiles the Submodel Service profiles the client checks its operations against
     * @return the bound client
     */
    public static SubmodelServiceClient boundTo(AasClientConfig rootConfig, String submodelPath,
                                                ActiveProfiles activeProfiles) {
        return new SubmodelServiceClient(Objects.requireNonNull(rootConfig, "rootConfig"), submodelPath,
                activeProfiles);
    }

    /** URL of the submodel this client is bound to, e.g. {@code http://host/submodel}. */
    public String submodelUrl() {
        return baseUrl() + submodelPath;
    }

    /**
     * A {@link ValueOnlyMapper} for the active API version, to convert between aas4j elements and the ValueOnly
     * payloads of this client.
     */
    public ValueOnlyMapper valueOnlyMapper() {
        return ValueOnlyMapper.forVersion(apiVersion());
    }

    // --- Submodel ---------------------------------------------------------------------------------

    /**
     * Returns the submodel. Requires SSP-001, SSP-002 or SSP-003.
     *
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on HTTP or transport errors
     */
    public Submodel getSubmodel() {
        return getSubmodel(Modifiers.defaults());
    }

    /**
     * Returns the submodel with the given {@code level} and {@code extent}. Requires SSP-001, SSP-002 or SSP-003.
     *
     * @param modifiers level and extent; both are allowed
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on HTTP or transport errors
     */
    public Submodel getSubmodel(Modifiers modifiers) {
        Objects.requireNonNull(modifiers, "modifiers").check("GET /submodel", ALL_LEVELS, true);
        require(GET_SUBMODEL);
        return api.getSubmodel(modifiers.levelParameter(), modifiers.extentParameter());
    }

    /**
     * Replaces the submodel. Requires SSP-001.
     *
     * @param submodel the new submodel
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on HTTP or transport errors
     */
    public void putSubmodel(Submodel submodel) {
        Objects.requireNonNull(submodel, "submodel");
        require(PUT_SUBMODEL);
        api.putSubmodel(submodel);
    }

    /**
     * Updates the submodel with the attributes and elements given in {@code submodel}. Requires SSP-001.
     *
     * @param submodel the attributes and elements to change
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on HTTP or transport errors
     */
    public void patchSubmodel(Submodel submodel) {
        Objects.requireNonNull(submodel, "submodel");
        require(PATCH_SUBMODEL);
        api.patchSubmodel(submodel);
    }

    /**
     * Returns the submodel in format "Metadata": its attributes without {@code submodelElements}. Requires SSP-001
     * or SSP-002. The endpoint takes no modifiers.
     *
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on HTTP or transport errors
     */
    public Submodel getSubmodelMetadata() {
        require(GET_SUBMODEL_METADATA);
        return api.getSubmodelMetadata();
    }

    /**
     * Updates the attributes of the submodel (format "Metadata", without elements). Requires SSP-001.
     *
     * @param metadata the attributes to change
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on HTTP or transport errors
     */
    public void patchSubmodelMetadata(Submodel metadata) {
        Objects.requireNonNull(metadata, "metadata");
        require(PATCH_SUBMODEL_METADATA);
        api.patchSubmodelMetadata(metadata);
    }

    /**
     * Returns the values of the submodel (format "Value", an object keyed by idShort). Requires SSP-001, SSP-002
     * or SSP-003.
     *
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on HTTP or transport errors
     */
    public ValueOnly getSubmodelValue() {
        return getSubmodelValue(Modifiers.defaults());
    }

    /**
     * Returns the values of the submodel with the given modifiers. Requires SSP-001, SSP-002 or SSP-003.
     *
     * @param modifiers level and extent; both are allowed
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on HTTP or transport errors
     */
    public ValueOnly getSubmodelValue(Modifiers modifiers) {
        Objects.requireNonNull(modifiers, "modifiers").check("GET /submodel/$value", ALL_LEVELS, true);
        require(GET_SUBMODEL_VALUE);
        return api.getSubmodelValue(modifiers.levelParameter(), modifiers.extentParameter());
    }

    /**
     * Updates the values of the submodel. Requires SSP-001. Build the payload with {@link #valueOnlyMapper()}.
     *
     * @param value the values to change, an object keyed by idShort
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on HTTP or transport errors
     */
    public void patchSubmodelValue(ValueOnly value) {
        Objects.requireNonNull(value, "value");
        require(PATCH_SUBMODEL_VALUE);
        api.patchSubmodelValue(value);
    }

    /**
     * Returns the model reference of the submodel. Requires SSP-001 or SSP-002.
     *
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on HTTP or transport errors
     */
    public Reference getSubmodelReference() {
        require(GET_SUBMODEL_REFERENCE);
        return api.getSubmodelReference();
    }

    /**
     * Returns the idShort paths of all elements of the submodel. Requires SSP-001 or SSP-002.
     *
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on HTTP or transport errors
     */
    public List<String> getSubmodelPath() {
        return getSubmodelPath(Modifiers.defaults());
    }

    /**
     * Returns the idShort paths of the elements of the submodel; {@code level=core} lists only the top level.
     * Requires SSP-001 or SSP-002.
     *
     * @param modifiers only {@code level} is allowed
     * @throws IllegalArgumentException                if {@code extent} is set
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on HTTP or transport errors
     */
    public List<String> getSubmodelPath(Modifiers modifiers) {
        Objects.requireNonNull(modifiers, "modifiers").check("GET /submodel/$path", ALL_LEVELS, false);
        require(GET_SUBMODEL_PATH);
        return api.getSubmodelPath(modifiers.levelParameter());
    }

    // --- All submodel elements --------------------------------------------------------------------

    /**
     * Returns one page of the top-level submodel elements. Requires SSP-001 or SSP-002.
     *
     * @param pageRequest page size and cursor; use {@link PageRequest#unpaged()} for server defaults
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on HTTP or transport errors
     */
    public Page<SubmodelElement> getAllSubmodelElements(PageRequest pageRequest) {
        return getAllSubmodelElements(pageRequest, Modifiers.defaults());
    }

    /**
     * Returns one page of the top-level submodel elements with the given modifiers. Requires SSP-001 or SSP-002.
     *
     * @param pageRequest page size and cursor
     * @param modifiers   level and extent; both are allowed
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on HTTP or transport errors
     */
    public Page<SubmodelElement> getAllSubmodelElements(PageRequest pageRequest, Modifiers modifiers) {
        Objects.requireNonNull(pageRequest, "pageRequest");
        Objects.requireNonNull(modifiers, "modifiers").check("GET /submodel/submodel-elements", ALL_LEVELS, true);
        require(GET_ALL_SUBMODEL_ELEMENTS);
        return api.getAllSubmodelElements(pageRequest.limit(), pageRequest.cursor(),
                modifiers.levelParameter(), modifiers.extentParameter()).toPage();
    }

    /**
     * Lazily streams all top-level submodel elements using the server's default page size. Requires SSP-001 or
     * SSP-002.
     *
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      (from the terminal operation) on HTTP or transport errors
     */
    public Stream<SubmodelElement> streamAllSubmodelElements() {
        require(GET_ALL_SUBMODEL_ELEMENTS);
        return Pages.streamAll(PageRequest.unpaged(), this::getAllSubmodelElements);
    }

    /**
     * Lazily streams all top-level submodel elements, fetching {@code pageSize} per request. Requires SSP-001 or
     * SSP-002.
     *
     * @param pageSize number of elements requested per page
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      (from the terminal operation) on HTTP or transport errors
     */
    public Stream<SubmodelElement> streamAllSubmodelElements(int pageSize) {
        var first = PageRequest.of(pageSize);
        require(GET_ALL_SUBMODEL_ELEMENTS);
        return Pages.streamAll(first, this::getAllSubmodelElements);
    }

    /**
     * Returns one page of the top-level submodel elements in format "Metadata". Requires SSP-001 or SSP-002. The
     * endpoint takes no modifiers.
     *
     * @param pageRequest page size and cursor
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on HTTP or transport errors
     */
    public Page<SubmodelElement> getAllSubmodelElementsMetadata(PageRequest pageRequest) {
        Objects.requireNonNull(pageRequest, "pageRequest");
        require(GET_ALL_SUBMODEL_ELEMENTS_METADATA);
        return api.getAllSubmodelElementsMetadata(pageRequest.limit(), pageRequest.cursor()).toPage();
    }

    /**
     * Returns the values of one page of top-level submodel elements. Requires SSP-001 or SSP-002.
     *
     * @param pageRequest page size and cursor
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on HTTP or transport errors
     */
    public SubmodelElementsValuePage getAllSubmodelElementsValue(PageRequest pageRequest) {
        return getAllSubmodelElementsValue(pageRequest, Modifiers.defaults());
    }

    /**
     * Returns the values of one page of top-level submodel elements with the given modifiers. Requires SSP-001 or
     * SSP-002.
     *
     * @param pageRequest page size and cursor
     * @param modifiers   level and extent; both are allowed
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on HTTP or transport errors
     */
    public SubmodelElementsValuePage getAllSubmodelElementsValue(PageRequest pageRequest, Modifiers modifiers) {
        Objects.requireNonNull(pageRequest, "pageRequest");
        Objects.requireNonNull(modifiers, "modifiers")
                .check("GET /submodel/submodel-elements/$value", ALL_LEVELS, true);
        require(GET_ALL_SUBMODEL_ELEMENTS_VALUE);
        return api.getAllSubmodelElementsValue(pageRequest.limit(), pageRequest.cursor(),
                modifiers.levelParameter(), modifiers.extentParameter()).toPage();
    }

    /**
     * Returns the model references of one page of top-level submodel elements. Requires SSP-001 or SSP-002.
     *
     * @param pageRequest page size and cursor
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on HTTP or transport errors
     */
    public Page<Reference> getAllSubmodelElementsReference(PageRequest pageRequest) {
        Objects.requireNonNull(pageRequest, "pageRequest");
        require(GET_ALL_SUBMODEL_ELEMENTS_REFERENCE);
        return api.getAllSubmodelElementsReference(pageRequest.limit(), pageRequest.cursor()).toPage();
    }

    /**
     * Returns one page of the idShort paths of the submodel elements. Requires SSP-001 or SSP-002.
     *
     * @param pageRequest page size and cursor
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on HTTP or transport errors
     */
    public Page<String> getAllSubmodelElementsPath(PageRequest pageRequest) {
        return getAllSubmodelElementsPath(pageRequest, Modifiers.defaults());
    }

    /**
     * Returns one page of the idShort paths of the submodel elements with the given level. Requires SSP-001 or
     * SSP-002.
     *
     * @param pageRequest page size and cursor
     * @param modifiers   only {@code level} is allowed
     * @throws IllegalArgumentException                if {@code extent} is set
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on HTTP or transport errors
     */
    public Page<String> getAllSubmodelElementsPath(PageRequest pageRequest, Modifiers modifiers) {
        Objects.requireNonNull(pageRequest, "pageRequest");
        Objects.requireNonNull(modifiers, "modifiers")
                .check("GET /submodel/submodel-elements/$path", ALL_LEVELS, false);
        require(GET_ALL_SUBMODEL_ELEMENTS_PATH);
        return api.getAllSubmodelElementsPath(pageRequest.limit(), pageRequest.cursor(),
                modifiers.levelParameter()).toPage();
    }

    /**
     * Adds a top-level submodel element. Requires SSP-001.
     *
     * @param element the element to add
     * @return the element as represented by the server
     * @throws org.eclipse.slm.aas.clients.core.error.ConflictException if an element with this idShort exists
     * @throws OperationNotSupportedByProfileException                  if the active profile does not support this
     *                                                                  operation
     * @throws AasClientException                                       on other HTTP or transport errors
     */
    public SubmodelElement postSubmodelElement(SubmodelElement element) {
        Objects.requireNonNull(element, "element");
        require(POST_SUBMODEL_ELEMENT);
        return api.postSubmodelElement(element);
    }

    // --- One submodel element ---------------------------------------------------------------------

    /**
     * Returns the submodel element at {@code idShortPath}. Requires SSP-001 or SSP-002.
     *
     * @param idShortPath e.g. {@code Coll.List[0].Prop}
     * @throws SubmodelElementNotFoundException        on 404
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on other HTTP or transport errors
     */
    public SubmodelElement getSubmodelElement(String idShortPath) {
        return getSubmodelElement(idShortPath, Modifiers.defaults());
    }

    /**
     * Returns the submodel element at {@code idShortPath} with the given modifiers. Requires SSP-001 or SSP-002.
     *
     * @param idShortPath e.g. {@code Coll.List[0].Prop}
     * @param modifiers   level and extent; both are allowed
     * @throws SubmodelElementNotFoundException        on 404
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on other HTTP or transport errors
     */
    public SubmodelElement getSubmodelElement(String idShortPath, Modifiers modifiers) {
        var path = checkPath(idShortPath);
        Objects.requireNonNull(modifiers, "modifiers")
                .check("GET /submodel/submodel-elements/{idShortPath}", ALL_LEVELS, true);
        require(GET_SUBMODEL_ELEMENT_BY_PATH);
        return onElement(path, () -> api.getSubmodelElement(path, modifiers.levelParameter(),
                modifiers.extentParameter()));
    }

    /**
     * Like {@link #getSubmodelElement(String)}, but returns empty on 404. Other errors are thrown. Requires
     * SSP-001 or SSP-002.
     *
     * @param idShortPath e.g. {@code Coll.List[0].Prop}
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on HTTP errors other than 404, or transport errors
     */
    public Optional<SubmodelElement> findSubmodelElement(String idShortPath) {
        try {
            return Optional.of(getSubmodelElement(idShortPath));
        } catch (SubmodelElementNotFoundException e) {
            return Optional.empty();
        }
    }

    /**
     * Adds {@code element} as a child of the collection, list or entity at {@code parentPath}. Requires SSP-001.
     *
     * @param parentPath idShort path of the parent
     * @param element    the element to add
     * @return the element as represented by the server
     * @throws SubmodelElementNotFoundException                         if the parent does not exist
     * @throws org.eclipse.slm.aas.clients.core.error.ConflictException if an element with this idShort exists
     * @throws OperationNotSupportedByProfileException                  if the active profile does not support this
     *                                                                  operation
     * @throws AasClientException                                       on other HTTP or transport errors
     */
    public SubmodelElement postSubmodelElement(String parentPath, SubmodelElement element) {
        var path = checkPath(parentPath);
        Objects.requireNonNull(element, "element");
        require(POST_SUBMODEL_ELEMENT_BY_PATH);
        return onElement(path, () -> api.postSubmodelElement(path, element));
    }

    /**
     * Replaces the submodel element at {@code idShortPath}. V3.1+ servers may create it (201). Requires SSP-001.
     *
     * @param idShortPath e.g. {@code Coll.Prop}
     * @param element     the new element
     * @throws SubmodelElementNotFoundException        on 404
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on other HTTP or transport errors
     */
    public void putSubmodelElement(String idShortPath, SubmodelElement element) {
        var path = checkPath(idShortPath);
        Objects.requireNonNull(element, "element");
        require(PUT_SUBMODEL_ELEMENT_BY_PATH);
        onElement(path, () -> api.putSubmodelElement(path, element));
    }

    /**
     * Updates the submodel element at {@code idShortPath} with the attributes given in {@code element}. Requires
     * SSP-001.
     *
     * @param idShortPath e.g. {@code Coll.Prop}
     * @param element     the attributes to change
     * @throws SubmodelElementNotFoundException        on 404
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on other HTTP or transport errors
     */
    public void patchSubmodelElement(String idShortPath, SubmodelElement element) {
        var path = checkPath(idShortPath);
        Objects.requireNonNull(element, "element");
        require(PATCH_SUBMODEL_ELEMENT_BY_PATH);
        onElement(path, () -> api.patchSubmodelElement(path, element));
    }

    /**
     * Deletes the submodel element at {@code idShortPath}. Requires SSP-001.
     *
     * @param idShortPath e.g. {@code Coll.Prop}
     * @throws SubmodelElementNotFoundException        on 404
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on other HTTP or transport errors
     */
    public void deleteSubmodelElement(String idShortPath) {
        var path = checkPath(idShortPath);
        require(DELETE_SUBMODEL_ELEMENT_BY_PATH);
        onElement(path, () -> api.deleteSubmodelElement(path));
    }

    /**
     * Returns the submodel element at {@code idShortPath} in format "Metadata" (without value and children).
     * Requires SSP-001 or SSP-002. The endpoint takes no modifiers.
     *
     * @param idShortPath e.g. {@code Coll.Prop}
     * @throws SubmodelElementNotFoundException        on 404
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on other HTTP or transport errors
     */
    public SubmodelElement getSubmodelElementMetadata(String idShortPath) {
        var path = checkPath(idShortPath);
        require(GET_SUBMODEL_ELEMENT_BY_PATH_METADATA);
        return onElement(path, () -> api.getSubmodelElementMetadata(path));
    }

    /**
     * Updates the attributes of the submodel element at {@code idShortPath} (format "Metadata"). Requires SSP-001.
     *
     * @param idShortPath e.g. {@code Coll.Prop}
     * @param metadata    the attributes to change
     * @throws SubmodelElementNotFoundException        on 404
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on other HTTP or transport errors
     */
    public void patchSubmodelElementMetadata(String idShortPath, SubmodelElement metadata) {
        var path = checkPath(idShortPath);
        Objects.requireNonNull(metadata, "metadata");
        require(PATCH_SUBMODEL_ELEMENT_BY_PATH_METADATA);
        onElement(path, () -> api.patchSubmodelElementMetadata(path, metadata));
    }

    /**
     * Returns the bare value of the submodel element at {@code idShortPath} (e.g. {@code 5000} for a Property).
     * Requires SSP-001 or SSP-002.
     *
     * @param idShortPath e.g. {@code Coll.Prop}
     * @throws SubmodelElementNotFoundException        on 404
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on other HTTP or transport errors
     */
    public ValueOnly getSubmodelElementValue(String idShortPath) {
        return getSubmodelElementValue(idShortPath, Modifiers.defaults());
    }

    /**
     * Returns the bare value of the submodel element at {@code idShortPath} with the given modifiers. Requires
     * SSP-001 or SSP-002.
     *
     * @param idShortPath e.g. {@code Coll}
     * @param modifiers   level and extent; both are allowed
     * @throws SubmodelElementNotFoundException        on 404
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on other HTTP or transport errors
     */
    public ValueOnly getSubmodelElementValue(String idShortPath, Modifiers modifiers) {
        var path = checkPath(idShortPath);
        Objects.requireNonNull(modifiers, "modifiers")
                .check("GET /submodel/submodel-elements/{idShortPath}/$value", ALL_LEVELS, true);
        require(GET_SUBMODEL_ELEMENT_BY_PATH_VALUE);
        return onElement(path, () -> api.getSubmodelElementValue(path, modifiers.levelParameter(),
                modifiers.extentParameter()));
    }

    /**
     * Updates the value of the submodel element at {@code idShortPath}. Requires SSP-001. Build the payload with
     * {@link #valueOnlyMapper()}.
     *
     * @param idShortPath e.g. {@code Coll.Prop}
     * @param value       the bare value, e.g. {@code ValueOnly.parse("5000")}
     * @throws SubmodelElementNotFoundException        on 404
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on other HTTP or transport errors
     */
    public void patchSubmodelElementValue(String idShortPath, ValueOnly value) {
        var path = checkPath(idShortPath);
        Objects.requireNonNull(value, "value");
        require(PATCH_SUBMODEL_ELEMENT_BY_PATH_VALUE);
        onElement(path, () -> api.patchSubmodelElementValue(path, value));
    }

    /**
     * Returns the model reference of the submodel element at {@code idShortPath}. Requires SSP-001 or SSP-002.
     *
     * @param idShortPath e.g. {@code Coll.Prop}
     * @throws SubmodelElementNotFoundException        on 404
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on other HTTP or transport errors
     */
    public Reference getSubmodelElementReference(String idShortPath) {
        var path = checkPath(idShortPath);
        require(GET_SUBMODEL_ELEMENT_BY_PATH_REFERENCE);
        return onElement(path, () -> api.getSubmodelElementReference(path));
    }

    /**
     * Returns the idShort paths of the element at {@code idShortPath} and its children. Requires SSP-001 or
     * SSP-002.
     *
     * @param idShortPath e.g. {@code Coll}
     * @throws SubmodelElementNotFoundException        on 404
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on other HTTP or transport errors
     */
    public List<String> getSubmodelElementPath(String idShortPath) {
        return getSubmodelElementPath(idShortPath, Modifiers.defaults());
    }

    /**
     * Returns the idShort paths of the element at {@code idShortPath} and its children with the given level.
     * Requires SSP-001 or SSP-002.
     *
     * @param idShortPath e.g. {@code Coll}
     * @param modifiers   only {@code level} is allowed
     * @throws IllegalArgumentException                if {@code extent} is set
     * @throws SubmodelElementNotFoundException        on 404
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on other HTTP or transport errors
     */
    public List<String> getSubmodelElementPath(String idShortPath, Modifiers modifiers) {
        var path = checkPath(idShortPath);
        Objects.requireNonNull(modifiers, "modifiers")
                .check("GET /submodel/submodel-elements/{idShortPath}/$path", ALL_LEVELS, false);
        require(GET_SUBMODEL_ELEMENT_BY_PATH_PATH);
        return onElement(path, () -> api.getSubmodelElementPath(path, modifiers.levelParameter()));
    }

    // --- Helpers ----------------------------------------------------------------------------------

    private static String checkPath(String idShortPath) {
        Objects.requireNonNull(idShortPath, "idShortPath");
        if (idShortPath.isBlank()) {
            throw new IllegalArgumentException("idShortPath must not be blank");
        }
        return idShortPath;
    }

    private static <T> T onElement(String idShortPath, Supplier<T> call) {
        try {
            return call.get();
        } catch (SubmodelElementNotFoundException e) {
            throw e;
        } catch (NotFoundException e) {
            throw new SubmodelElementNotFoundException(idShortPath, e);
        }
    }

    private static void onElement(String idShortPath, Runnable call) {
        onElement(idShortPath, () -> {
            call.run();
            return null;
        });
    }

    // --- Builder ----------------------------------------------------------------------------------

    /**
     * Builder for {@link SubmodelServiceClient}. Configure the profile, API version, authentication and HTTP
     * options through the inherited methods, then call {@link #build()}.
     */
    public static final class Builder
            extends AbstractAasClientBuilder<SubmodelServiceProfile, Builder, SubmodelServiceClient> {

        private Builder(String serviceUrl) {
            super(serviceUrl);
        }

        @Override
        protected Builder self() {
            return this;
        }

        /** Creates the client; with {@code detectProfile()} configured, this queries {@code /description}. */
        @Override
        public SubmodelServiceClient build() {
            return new SubmodelServiceClient(config());
        }
    }
}
```

- [ ] **Step 4: Run the tests to verify they pass**

Run: `mvn -pl aas.clients.submodel-service -am test -Dtest='SubmodelServiceClientRequestTest,SubmodelServiceProfileTest' -Dsurefire.failIfNoSpecifiedTests=false -Dgpg.skip=true 2>&1 | grep -E 'Tests run:|FAIL|ERROR|BUILD' | tail -15`
Expected: `SubmodelServiceClientRequestTest` 20, `SubmodelServiceProfileTest` 6 pass; `BUILD SUCCESS`.

- [ ] **Step 5: Commit**

```bash
git add aas.clients.submodel-service/src/main/java/org/eclipse/slm/aas/clients/submodelservice/SubmodelServiceClient.java \
        aas.clients.submodel-service/src/test/java/org/eclipse/slm/aas/clients/submodelservice/Submodels.java \
        aas.clients.submodel-service/src/test/java/org/eclipse/slm/aas/clients/submodelservice/SubmodelServiceClientRequestTest.java
git commit -m "feat(clients-submodel-service): Add client for submodel and submodel elements"
```

---

### Task 4: Attachments, operation invocation and serialization

**Files:**
- Modify: `aas.clients.submodel-service/src/main/java/org/eclipse/slm/aas/clients/submodelservice/SubmodelServiceClient.java`
- Test: `aas.clients.submodel-service/src/test/java/org/eclipse/slm/aas/clients/submodelservice/SubmodelServiceClientOperationTest.java`

- [ ] **Step 1: Write the failing test**

```java
package org.eclipse.slm.aas.clients.submodelservice;

import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import org.eclipse.digitaltwin.aas4j.v3.model.ExecutionState;
import org.eclipse.digitaltwin.aas4j.v3.model.OperationRequest;
import org.eclipse.digitaltwin.aas4j.v3.model.Property;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultOperationRequest;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultOperationVariable;
import org.eclipse.slm.aas.clients.core.async.AsyncHandle;
import org.eclipse.slm.aas.clients.core.async.AsyncStatus;
import org.eclipse.slm.aas.clients.core.async.AsyncTimeoutException;
import org.eclipse.slm.aas.clients.core.attachment.Attachment;
import org.eclipse.slm.aas.clients.core.error.AasClientException;
import org.eclipse.slm.aas.clients.core.operation.OperationRequestValueOnly;
import org.eclipse.slm.aas.clients.core.serialization.SerializationFormat;
import org.eclipse.slm.aas.clients.core.valueonly.ValueOnly;
import org.eclipse.slm.aas.clients.core.version.ApiVersion;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import javax.xml.datatype.DatatypeFactory;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;

import static com.github.tomakehurst.wiremock.client.WireMock.*;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static com.github.tomakehurst.wiremock.stubbing.Scenario.STARTED;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.eclipse.slm.aas.clients.submodelservice.Submodels.property;
import static org.eclipse.slm.aas.clients.submodelservice.Submodels.propertyJson;

/** Attachments, operation invocation (sync, async, ValueOnly) and serialization. */
class SubmodelServiceClientOperationTest {

    @RegisterExtension
    static WireMockExtension wm = WireMockExtension.newInstance().options(wireMockConfig().dynamicPort()).build();

    private static final String OP = "/submodel/submodel-elements/Ops.Add";

    private SubmodelServiceClient client;

    @BeforeEach
    void setUp() {
        client = SubmodelServiceClient.builder(wm.baseUrl()).build();
    }

    private static OperationRequest request() throws Exception {
        return new DefaultOperationRequest.Builder()
                .inputArguments(new DefaultOperationVariable.Builder().value(property("a", "5")).build())
                .clientTimeoutDuration(DatatypeFactory.newInstance().newDuration("PT10S"))
                .build();
    }

    // --- Attachments ------------------------------------------------------------------------------

    @Test
    void uploadsAttachmentAsMultipart() {
        wm.stubFor(put("/submodel/submodel-elements/Docs.Manual/attachment").willReturn(noContent()));
        var pdf = Attachment.of("%PDF".getBytes(StandardCharsets.US_ASCII), "application/pdf", "manual.pdf");

        client.putAttachment("Docs.Manual", pdf);

        wm.verify(putRequestedFor(urlEqualTo("/submodel/submodel-elements/Docs.Manual/attachment"))
                .withHeader("Content-Type", containing("multipart/form-data"))
                .withRequestBodyPart(aMultipart().withName("fileName").withBody(equalTo("manual.pdf")).build())
                .withRequestBodyPart(aMultipart().withName("file")
                        .withHeader("Content-Type", equalTo("application/pdf"))
                        .withBody(binaryEqualTo("%PDF".getBytes(StandardCharsets.US_ASCII))).build()));
    }

    @Test
    void uploadWithoutFileNameIsRejectedBeforeSending() {
        assertThatThrownBy(() -> client.putAttachment("Docs.Manual", Attachment.of(new byte[] {1}, null, null)))
                .isInstanceOf(IllegalArgumentException.class);
        wm.verify(0, anyRequestedFor(anyUrl()));
    }

    @Test
    void downloadsAndDeletesAttachment() {
        wm.stubFor(get("/submodel/submodel-elements/Docs.Manual/attachment").willReturn(aResponse().withStatus(200)
                .withHeader("Content-Type", "application/pdf")
                .withHeader("Content-Disposition", "attachment; filename=\"manual.pdf\"")
                .withBody("%PDF")));
        // BaSyx answers DELETE with 200 and an empty body
        wm.stubFor(delete("/submodel/submodel-elements/Docs.Manual/attachment").willReturn(ok()));

        var attachment = client.getAttachment("Docs.Manual");
        client.deleteAttachment("Docs.Manual");

        assertThat(attachment.content()).asString(StandardCharsets.US_ASCII).isEqualTo("%PDF");
        assertThat(attachment.contentType()).isEqualTo("application/pdf");
        assertThat(attachment.fileName()).contains("manual.pdf");
        wm.verify(getRequestedFor(urlEqualTo("/submodel/submodel-elements/Docs.Manual/attachment"))
                .withHeader("Accept", equalTo("*/*")));
        wm.verify(deleteRequestedFor(urlEqualTo("/submodel/submodel-elements/Docs.Manual/attachment")));
    }

    @Test
    void missingAttachmentIsElementNotFound() {
        wm.stubFor(get("/submodel/submodel-elements/Docs.Manual/attachment").willReturn(notFound()));
        // BaSyx answers 412 for elements that are not Files
        wm.stubFor(get("/submodel/submodel-elements/Blob/attachment").willReturn(aResponse().withStatus(412)));

        assertThatThrownBy(() -> client.getAttachment("Docs.Manual"))
                .isInstanceOf(SubmodelElementNotFoundException.class);
        assertThatThrownBy(() -> client.getAttachment("Blob"))
                .isInstanceOfSatisfying(AasClientException.class, e -> assertThat(e.getStatus()).isEqualTo(412));
    }

    // --- Synchronous invocation -------------------------------------------------------------------

    @Test
    void invokesSynchronously() throws Exception {
        wm.stubFor(post(OP + "/invoke").willReturn(okJson("""
                {"executionState":"Completed","success":true,"outputArguments":[{"value":%s}]}"""
                .formatted(propertyJson("sum", "42")))));

        var result = client.invokeOperation("Ops.Add", request());

        assertThat(result.getExecutionState()).isEqualTo(ExecutionState.COMPLETED);
        assertThat(result.getSuccess()).isTrue();
        assertThat(((Property) result.getOutputArguments().get(0).getValue()).getValue()).isEqualTo("42");
        wm.verify(postRequestedFor(urlEqualTo(OP + "/invoke"))
                .withRequestBody(matchingJsonPath("$.inputArguments[0].value.idShort", equalTo("a")))
                .withRequestBody(matchingJsonPath("$.clientTimeoutDuration", equalTo("PT10S"))));
    }

    @Test
    void invokesSynchronouslyWithValueOnly() {
        wm.stubFor(post(OP + "/invoke/$value").willReturn(okJson(
                "{\"executionState\":\"Completed\",\"success\":true,\"outputArguments\":{\"sum\":42}}")));

        var result = client.invokeOperationValueOnly("Ops.Add",
                OperationRequestValueOnly.of(ValueOnly.parse("{\"a\":5,\"b\":37}"), Duration.ofSeconds(10)));

        assertThat(result.isSuccess()).isTrue();
        assertThat(result.outputArguments().get("sum").asInt()).isEqualTo(42);
        wm.verify(postRequestedFor(urlEqualTo(OP + "/invoke/$value")).withRequestBody(
                equalTo("{\"inputArguments\":{\"a\":5,\"b\":37},\"clientTimeoutDuration\":\"PT10S\"}")));
    }

    @Test
    void invokeOnMissingOperationIsElementNotFound() throws Exception {
        wm.stubFor(post(OP + "/invoke").willReturn(notFound()));
        // BaSyx answers 405 for an Operation without invocation delegation
        wm.stubFor(post("/submodel/submodel-elements/Prop/invoke").willReturn(aResponse().withStatus(405)));

        assertThatThrownBy(() -> client.invokeOperation("Ops.Add", request()))
                .isInstanceOfSatisfying(SubmodelElementNotFoundException.class,
                        e -> assertThat(e.getIdShortPath()).isEqualTo("Ops.Add"));
        assertThatThrownBy(() -> client.invokeOperation("Prop", request()))
                .isInstanceOfSatisfying(AasClientException.class, e -> assertThat(e.getStatus()).isEqualTo(405));
    }

    // --- Asynchronous invocation ------------------------------------------------------------------

    @Test
    void invokeAsyncReturnsHandleFromLocation() throws Exception {
        wm.stubFor(post(OP + "/invoke-async").willReturn(aResponse().withStatus(202)
                .withHeader("Location", OP + "/operation-status/aDE")));
        wm.stubFor(post(OP + "/invoke-async/$value").willReturn(aResponse().withStatus(202)
                .withHeader("Location", wm.baseUrl() + OP + "/operation-status/aDI")));

        assertThat(client.invokeOperationAsync("Ops.Add", request())).isEqualTo(new AsyncHandle("aDE"));
        assertThat(client.invokeOperationAsyncValueOnly("Ops.Add",
                OperationRequestValueOnly.of(ValueOnly.parse("{\"a\":5}"), Duration.ofSeconds(5))))
                .isEqualTo(new AsyncHandle("aDI"));
        wm.verify(postRequestedFor(urlEqualTo(OP + "/invoke-async"))
                .withRequestBody(matchingJsonPath("$.clientTimeoutDuration", equalTo("PT10S"))));
    }

    @Test
    void invokeAsyncWithoutAcceptedIsAProtocolError() throws Exception {
        wm.stubFor(post(OP + "/invoke-async").willReturn(okJson("{}")));

        assertThatThrownBy(() -> client.invokeOperationAsync("Ops.Add", request()))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("expected 202 Accepted, got 200");
    }

    @Test
    void statusIsRunningOrFinishedWithoutFollowingTheRedirect() {
        wm.stubFor(get(OP + "/operation-status/aDE").willReturn(okJson(
                "{\"executionState\":\"Running\",\"success\":false}")));
        wm.stubFor(get(OP + "/operation-status/aDI").willReturn(aResponse().withStatus(302)
                .withHeader("Location", OP + "/operation-results/aDI")));

        var running = client.getOperationStatus("Ops.Add", new AsyncHandle("aDE"));
        var finished = client.getOperationStatus("Ops.Add", new AsyncHandle("aDI"));

        assertThat(running).isInstanceOfSatisfying(AsyncStatus.Running.class, r -> assertThat(r.result()
                .executionState()).isEqualTo(org.eclipse.slm.aas.clients.core.async.ExecutionState.RUNNING));
        assertThat(finished).isInstanceOf(AsyncStatus.Finished.class);
        wm.verify(0, getRequestedFor(urlEqualTo(OP + "/operation-results/aDI")));
    }

    @Test
    void awaitPollsUntilFinishedThenFetchesResult() {
        wm.stubFor(get(OP + "/operation-status/aDE").inScenario("op").whenScenarioStateIs(STARTED)
                .willReturn(okJson("{\"executionState\":\"Running\"}")).willSetStateTo("done"));
        wm.stubFor(get(OP + "/operation-status/aDE").inScenario("op").whenScenarioStateIs("done")
                .willReturn(aResponse().withStatus(302).withHeader("Location", OP + "/operation-results/aDE")));
        wm.stubFor(get(OP + "/operation-results/aDE").willReturn(okJson("""
                {"executionState":"Completed","success":true,"outputArguments":[{"value":%s}]}"""
                .formatted(propertyJson("sum", "42")))));
        wm.stubFor(get(OP + "/operation-results/aDE/$value").willReturn(okJson(
                "{\"executionState\":\"Completed\",\"success\":true,\"outputArguments\":{\"sum\":42}}")));

        var result = client.awaitOperationResult("Ops.Add", new AsyncHandle("aDE"),
                Duration.ofSeconds(5), Duration.ofMillis(10));
        var valueOnly = client.awaitOperationResultValueOnly("Ops.Add", new AsyncHandle("aDE"),
                Duration.ofSeconds(5), Duration.ofMillis(10));

        assertThat(result.getSuccess()).isTrue();
        assertThat(valueOnly.outputArguments().get("sum").asInt()).isEqualTo(42);
        wm.verify(3, getRequestedFor(urlEqualTo(OP + "/operation-status/aDE")));
    }

    @Test
    void awaitTimesOutWhileRunning() {
        wm.stubFor(get(OP + "/operation-status/aDE").willReturn(okJson("{\"executionState\":\"Running\"}")));

        assertThatThrownBy(() -> client.awaitOperationResult("Ops.Add", new AsyncHandle("aDE"),
                Duration.ofMillis(50), Duration.ofMillis(10)))
                .isInstanceOf(AsyncTimeoutException.class)
                .hasMessageContaining("Running");
    }

    @Test
    void handleIdIsSentAsReceived() {
        wm.stubFor(get(OP + "/operation-results/a%2Fb").willReturn(okJson("{\"success\":true}")));

        assertThat(client.getOperationResult("Ops.Add", new AsyncHandle("a%2Fb")).getSuccess()).isTrue();
    }

    // --- Serialization ----------------------------------------------------------------------------

    @Test
    void serializationEncodesIdsAndSelectsFormatByVersion() {
        wm.stubFor(get(urlPathEqualTo("/serialization")).willReturn(aResponse().withStatus(200)
                .withHeader("Content-Type", "application/aas+zip").withBody(new byte[] {80, 75})));
        var v32 = SubmodelServiceClient.builder(wm.baseUrl()).apiVersion(ApiVersion.V3_2).build();
        var v30 = SubmodelServiceClient.builder(wm.baseUrl()).apiVersion(ApiVersion.V3_0).build();

        var aasx = v32.generateSerialization(List.of("urn:x:aas:1"), List.of("urn:x:sm:1", "urn:x:sm:2"), false,
                SerializationFormat.AASX);
        v30.generateSerialization(List.of(), List.of("urn:x:sm:1"), true, SerializationFormat.AASX);

        assertThat(aasx.content()).containsExactly(80, 75);
        assertThat(aasx.contentType()).isEqualTo("application/aas+zip");
        wm.verify(getRequestedFor(urlEqualTo("/serialization?aasIds=dXJuOng6YWFzOjE"
                + "&submodelIds=dXJuOng6c206MQ&submodelIds=dXJuOng6c206Mg&includeConceptDescriptions=false"))
                .withHeader("Accept", equalTo("application/aas+zip")));
        wm.verify(getRequestedFor(urlEqualTo("/serialization?submodelIds=dXJuOng6c206MQ&includeConceptDescriptions=true"))
                .withHeader("Accept", equalTo("application/asset-administration-shell-package+xml")));
    }
}
```

- [ ] **Step 2: Run the test to verify it fails**

Run: `mvn -pl aas.clients.submodel-service -am test -Dtest='SubmodelServiceClientOperationTest' -Dsurefire.failIfNoSpecifiedTests=false -Dgpg.skip=true 2>&1 | grep -E 'symbol:|BUILD' | sort | uniq | head`
Expected: `BUILD FAILURE` with `symbol: method getAttachment(java.lang.String)`, `method getOperationStatus(…)`, `method generateSerialization(…)` and the other new methods.

- [ ] **Step 3: Add the three sections to the client**

In `SubmodelServiceClient.java`, insert the following block directly before the line `    // --- Helpers ----------------------------------------------------------------------------------` (keep that line and everything after it):

```java
    // --- Attachments ------------------------------------------------------------------------------

    /**
     * Downloads the file of the File element at {@code idShortPath}. The content is held in memory. Requires
     * SSP-001 or SSP-002.
     *
     * @param idShortPath idShort path of a File element
     * @return the content with the server's {@code Content-Type} and the file name from
     *         {@code Content-Disposition}, if sent
     * @throws SubmodelElementNotFoundException        on 404 (also when the element has no file)
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on other HTTP or transport errors (405 or, with BaSyx, 412
     *                                                 if the element is not a File)
     */
    public Attachment getAttachment(String idShortPath) {
        var path = checkPath(idShortPath);
        require(GET_FILE_BY_PATH);
        return onElement(path, () -> api.getFile(path));
    }

    /**
     * Uploads the file of the File element at {@code idShortPath} as {@code multipart/form-data} (fields
     * {@code fileName} and {@code file}). Requires SSP-001.
     *
     * @param idShortPath idShort path of a File element
     * @param attachment  content, content type and file name; the file name is required
     * @throws IllegalArgumentException                if the attachment has no file name
     * @throws SubmodelElementNotFoundException        on 404
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on other HTTP or transport errors
     */
    public void putAttachment(String idShortPath, Attachment attachment) {
        var path = checkPath(idShortPath);
        var file = AttachmentCodec.toFormData(Objects.requireNonNull(attachment, "attachment"));
        require(PUT_FILE_BY_PATH);
        onElement(path, () -> api.putFile(path, file.getFileName(), file));
    }

    /**
     * Deletes the file of the File element at {@code idShortPath}. Requires SSP-001.
     *
     * @param idShortPath idShort path of a File element
     * @throws SubmodelElementNotFoundException        on 404
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on other HTTP or transport errors
     */
    public void deleteAttachment(String idShortPath) {
        var path = checkPath(idShortPath);
        require(DELETE_FILE_BY_PATH);
        onElement(path, () -> api.deleteFile(path));
    }

    // --- Operations -------------------------------------------------------------------------------

    /**
     * Invokes the Operation at {@code idShortPath} synchronously. Requires SSP-001 or SSP-003.
     *
     * @param idShortPath idShort path of an Operation
     * @param request     input and in-output variables (aas4j {@code DefaultOperationRequest.Builder})
     * @return the result; a failed execution is reported in the result, not thrown
     * @throws SubmodelElementNotFoundException        on 404
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on other HTTP or transport errors
     */
    public OperationResult invokeOperation(String idShortPath, OperationRequest request) {
        var path = checkPath(idShortPath);
        Objects.requireNonNull(request, "request");
        require(INVOKE_OPERATION);
        return onElement(path, () -> api.invokeOperation(path, request));
    }

    /**
     * Invokes the Operation at {@code idShortPath} synchronously with ValueOnly arguments. Requires SSP-001 or
     * SSP-003.
     *
     * @param idShortPath idShort path of an Operation
     * @param request     argument values keyed by idShort
     * @throws SubmodelElementNotFoundException        on 404
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on other HTTP or transport errors
     */
    public OperationResultValueOnly invokeOperationValueOnly(String idShortPath, OperationRequestValueOnly request) {
        var path = checkPath(idShortPath);
        Objects.requireNonNull(request, "request");
        require(INVOKE_OPERATION_VALUE_ONLY);
        return onElement(path, () -> api.invokeOperationValueOnly(path, request));
    }

    /**
     * Starts the Operation at {@code idShortPath} asynchronously. Returns after the server's 202 response; track
     * the execution with {@link #getOperationStatus} or {@link #awaitOperationResult}. V3.1.2+ servers require
     * {@code clientTimeoutDuration}. Requires SSP-001.
     *
     * @param idShortPath idShort path of an Operation
     * @param request     input and in-output variables
     * @return the handle of the execution
     * @throws SubmodelElementNotFoundException        on 404
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on other HTTP errors or if the response carries no handle
     */
    public AsyncHandle invokeOperationAsync(String idShortPath, OperationRequest request) {
        var path = checkPath(idShortPath);
        Objects.requireNonNull(request, "request");
        require(INVOKE_OPERATION_ASYNC);
        return onElement(path, () -> AsyncResponses.toHandle("SubmodelService#invokeAsync",
                asyncApi.invokeOperationAsync(path, request)));
    }

    /**
     * Starts the Operation at {@code idShortPath} asynchronously with ValueOnly arguments. Requires SSP-001.
     *
     * @param idShortPath idShort path of an Operation
     * @param request     argument values keyed by idShort
     * @return the handle of the execution
     * @throws SubmodelElementNotFoundException        on 404
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on other HTTP errors or if the response carries no handle
     */
    public AsyncHandle invokeOperationAsyncValueOnly(String idShortPath, OperationRequestValueOnly request) {
        var path = checkPath(idShortPath);
        Objects.requireNonNull(request, "request");
        require(INVOKE_OPERATION_ASYNC_VALUE_ONLY);
        return onElement(path, () -> AsyncResponses.toHandle("SubmodelService#invokeAsyncValueOnly",
                asyncApi.invokeOperationAsyncValueOnly(path, request)));
    }

    /**
     * Returns the status of an asynchronous execution: running (with its {@code BaseOperationResult}) or finished.
     * Requires SSP-001.
     *
     * @param idShortPath idShort path of the Operation
     * @param handle      the handle returned by {@link #invokeOperationAsync}
     * @throws SubmodelElementNotFoundException        on 404
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on other HTTP or transport errors
     */
    public AsyncStatus getOperationStatus(String idShortPath, AsyncHandle handle) {
        var path = checkPath(idShortPath);
        Objects.requireNonNull(handle, "handle");
        require(GET_OPERATION_ASYNC_STATUS);
        return onElement(path, () -> AsyncResponses.toStatus("SubmodelService#operationStatus",
                asyncApi.getOperationStatus(path, handle.handleId())));
    }

    /**
     * Returns the result of a finished asynchronous execution. Requires SSP-001.
     *
     * @param idShortPath idShort path of the Operation
     * @param handle      the handle returned by {@link #invokeOperationAsync}
     * @throws SubmodelElementNotFoundException        on 404
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on other HTTP or transport errors
     */
    public OperationResult getOperationResult(String idShortPath, AsyncHandle handle) {
        var path = checkPath(idShortPath);
        Objects.requireNonNull(handle, "handle");
        require(GET_OPERATION_ASYNC_RESULT);
        return onElement(path, () -> api.getOperationResult(path, handle.handleId()));
    }

    /**
     * Returns the result of a finished asynchronous execution with ValueOnly arguments. Requires SSP-001.
     *
     * @param idShortPath idShort path of the Operation
     * @param handle      the handle returned by {@link #invokeOperationAsyncValueOnly}
     * @throws SubmodelElementNotFoundException        on 404
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on other HTTP or transport errors
     */
    public OperationResultValueOnly getOperationResultValueOnly(String idShortPath, AsyncHandle handle) {
        var path = checkPath(idShortPath);
        Objects.requireNonNull(handle, "handle");
        require(GET_OPERATION_ASYNC_RESULT_VALUE_ONLY);
        return onElement(path, () -> api.getOperationResultValueOnly(path, handle.handleId()));
    }

    /**
     * Polls the status until the execution has finished (302, or a final {@code executionState}), then returns
     * the result. Requires SSP-001; the profile is checked before the first request.
     *
     * @param idShortPath  idShort path of the Operation
     * @param handle       the handle returned by {@link #invokeOperationAsync}
     * @param timeout      maximum time to wait
     * @param pollInterval time between status requests
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AsyncTimeoutException                   if the execution has not finished within {@code timeout}
     * @throws AasClientException                      on HTTP or transport errors
     */
    public OperationResult awaitOperationResult(String idShortPath, AsyncHandle handle, Duration timeout,
                                                Duration pollInterval) {
        checkPath(idShortPath);
        Objects.requireNonNull(handle, "handle");
        require(GET_OPERATION_ASYNC_STATUS);
        require(GET_OPERATION_ASYNC_RESULT);
        return AsyncResponses.await(() -> getOperationStatus(idShortPath, handle),
                () -> getOperationResult(idShortPath, handle), timeout, pollInterval);
    }

    /**
     * Like {@link #awaitOperationResult}, but fetches the ValueOnly result. Requires SSP-001.
     *
     * @param idShortPath  idShort path of the Operation
     * @param handle       the handle returned by {@link #invokeOperationAsyncValueOnly}
     * @param timeout      maximum time to wait
     * @param pollInterval time between status requests
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AsyncTimeoutException                   if the execution has not finished within {@code timeout}
     * @throws AasClientException                      on HTTP or transport errors
     */
    public OperationResultValueOnly awaitOperationResultValueOnly(String idShortPath, AsyncHandle handle,
                                                                  Duration timeout, Duration pollInterval) {
        checkPath(idShortPath);
        Objects.requireNonNull(handle, "handle");
        require(GET_OPERATION_ASYNC_STATUS);
        require(GET_OPERATION_ASYNC_RESULT_VALUE_ONLY);
        return AsyncResponses.await(() -> getOperationStatus(idShortPath, handle),
                () -> getOperationResultValueOnly(idShortPath, handle), timeout, pollInterval);
    }

    // --- Serialization ----------------------------------------------------------------------------

    /**
     * {@code GET /serialization} at the service root: an environment with the given shells and submodels, as
     * JSON, XML or AASX. Requires SSP-001 or SSP-002.
     *
     * @param aasIds                     raw identifiers of shells; empty for none
     * @param submodelIds                raw identifiers of submodels; empty for none
     * @param includeConceptDescriptions whether concept descriptions are included
     * @param format                     the format; selects the {@code Accept} header for the active API version
     * @return the serialization with the server's content type
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on HTTP or transport errors
     */
    public Attachment generateSerialization(List<String> aasIds, List<String> submodelIds,
                                            boolean includeConceptDescriptions, SerializationFormat format) {
        var encodedAasIds = encodeAll(Objects.requireNonNull(aasIds, "aasIds"));
        var encodedSubmodelIds = encodeAll(Objects.requireNonNull(submodelIds, "submodelIds"));
        Objects.requireNonNull(format, "format");
        require(GENERATE_SERIALIZATION_BY_IDS);
        return serializationApi.generateSerialization(encodedAasIds, encodedSubmodelIds, includeConceptDescriptions,
                format.mediaType(apiVersion()));
    }

    private static List<String> encodeAll(List<String> ids) {
        return ids.isEmpty() ? null : ids.stream().map(IdEncoder::encode).toList();
    }
```

- [ ] **Step 4: Run the tests to verify they pass**

Run: `mvn -pl aas.clients.submodel-service -am test -Dtest='SubmodelServiceClient*Test,SubmodelServiceProfileTest,!*IntegrationTest' -Dsurefire.failIfNoSpecifiedTests=false -Dgpg.skip=true 2>&1 | grep -E 'Tests run:|FAIL|ERROR|BUILD' | tail -15`
Expected: `SubmodelServiceClientOperationTest` 14, `SubmodelServiceClientRequestTest` 20, `SubmodelServiceProfileTest` 6 pass (40); `BUILD SUCCESS`.

- [ ] **Step 5: Commit**

```bash
git add aas.clients.submodel-service/src/main/java/org/eclipse/slm/aas/clients/submodelservice/SubmodelServiceClient.java \
        aas.clients.submodel-service/src/test/java/org/eclipse/slm/aas/clients/submodelservice/SubmodelServiceClientOperationTest.java
git commit -m "feat(clients-submodel-service): Add attachments, operation invocation and serialization"
```

---

### Task 5: Profile enforcement and detection

**Files:**
- Test: `aas.clients.submodel-service/src/test/java/org/eclipse/slm/aas/clients/submodelservice/SubmodelServiceClientProfileTest.java`

Enforcement is already built into every method (`require(...)` in Tasks 3 and 4); this task pins it per profile, for bound clients, for detection of combined V3.1 profiles, for BaSyx's empty profile list and for version mismatches. If a test fails, the missing or wrong `require(...)` is in the method named by the failure.

- [ ] **Step 1: Write the test**

```java
package org.eclipse.slm.aas.clients.submodelservice;

import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultOperationRequest;
import org.eclipse.slm.aas.clients.core.async.AsyncHandle;
import org.eclipse.slm.aas.clients.core.attachment.Attachment;
import org.eclipse.slm.aas.clients.core.http.AasClientConfig;
import org.eclipse.slm.aas.clients.core.paging.PageRequest;
import org.eclipse.slm.aas.clients.core.profile.ActiveProfiles;
import org.eclipse.slm.aas.clients.core.profile.DetectionFallback;
import org.eclipse.slm.aas.clients.core.profile.OperationNotSupportedByProfileException;
import org.eclipse.slm.aas.clients.core.profile.ProfileDetectionException;
import org.eclipse.slm.aas.clients.core.serialization.SerializationFormat;
import org.eclipse.slm.aas.clients.core.valueonly.ValueOnly;
import org.eclipse.slm.aas.clients.core.version.ApiVersion;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import java.time.Duration;
import java.util.List;

import static com.github.tomakehurst.wiremock.client.WireMock.*;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.eclipse.slm.aas.clients.submodelservice.Submodels.property;
import static org.eclipse.slm.aas.clients.submodelservice.Submodels.submodel;

class SubmodelServiceClientProfileTest {

    @RegisterExtension
    static WireMockExtension wm = WireMockExtension.newInstance().options(wireMockConfig().dynamicPort()).build();

    @Test
    void readProfileRejectsWritesAndInvocationWithoutSendingRequests() {
        var client = SubmodelServiceClient.builder(wm.baseUrl()).profile(SubmodelServiceProfile.SSP_002_V3_1).build();
        var handle = new AsyncHandle("aDE");

        assertThatThrownBy(() -> client.putSubmodel(submodel("urn:x", "s")))
                .isInstanceOf(OperationNotSupportedByProfileException.class);
        assertThatThrownBy(() -> client.patchSubmodelValue(ValueOnly.parse("{}")))
                .isInstanceOf(OperationNotSupportedByProfileException.class);
        assertThatThrownBy(() -> client.postSubmodelElement(property("P", "1")))
                .isInstanceOf(OperationNotSupportedByProfileException.class);
        assertThatThrownBy(() -> client.deleteSubmodelElement("P"))
                .isInstanceOf(OperationNotSupportedByProfileException.class);
        assertThatThrownBy(() -> client.putAttachment("F", Attachment.of(new byte[0], null, "f.txt")))
                .isInstanceOf(OperationNotSupportedByProfileException.class);
        assertThatThrownBy(() -> client.invokeOperation("Op", new DefaultOperationRequest.Builder().build()))
                .isInstanceOf(OperationNotSupportedByProfileException.class);
        assertThatThrownBy(() -> client.getOperationStatus("Op", handle))
                .isInstanceOf(OperationNotSupportedByProfileException.class);
        assertThatThrownBy(() -> client.awaitOperationResult("Op", handle, Duration.ofSeconds(1), Duration.ofMillis(10)))
                .isInstanceOf(OperationNotSupportedByProfileException.class);
        assertThat(client.supports(SubmodelServiceOperation.GET_SUBMODEL_ELEMENT_BY_PATH_VALUE)).isTrue();
        wm.verify(0, anyRequestedFor(anyUrl()));
    }

    @Test
    void valueProfileAllowsValuesAndSynchronousInvocationOnly() {
        var client = SubmodelServiceClient.builder(wm.baseUrl()).profile(SubmodelServiceProfile.SSP_003_V3_2).build();

        assertThatThrownBy(() -> client.getSubmodelElement("P"))
                .isInstanceOf(OperationNotSupportedByProfileException.class);
        assertThatThrownBy(() -> client.getAllSubmodelElements(PageRequest.unpaged()))
                .isInstanceOf(OperationNotSupportedByProfileException.class);
        assertThatThrownBy(() -> client.invokeOperationAsync("Op", new DefaultOperationRequest.Builder().build()))
                .isInstanceOf(OperationNotSupportedByProfileException.class);
        assertThatThrownBy(() -> client.generateSerialization(List.of(), List.of(), true, SerializationFormat.JSON))
                .isInstanceOf(OperationNotSupportedByProfileException.class);
        assertThat(client.supports(SubmodelServiceOperation.GET_SUBMODEL_VALUE)).isTrue();
        assertThat(client.supports(SubmodelServiceOperation.INVOKE_OPERATION_VALUE_ONLY)).isTrue();
        wm.verify(0, anyRequestedFor(anyUrl()));
    }

    @Test
    void boundClientChecksTheGivenProfiles() {
        var config = new AasClientConfig(wm.baseUrl(), null, false, null, null, null, null);
        var bound = SubmodelServiceClient.boundTo(config, "/submodels/eA",
                ActiveProfiles.of(ApiVersion.V3_0, List.of(SubmodelServiceProfile.SSP_002_V3_0)));

        assertThatThrownBy(() -> bound.patchSubmodelElementValue("P", ValueOnly.parse("1")))
                .isInstanceOf(OperationNotSupportedByProfileException.class);
        assertThat(bound.activeProfiles().profiles()).containsExactly(SubmodelServiceProfile.SSP_002_V3_0);
        wm.verify(0, anyRequestedFor(anyUrl()));
    }

    @Test
    void detectsCombinedProfilesOfV31() {
        wm.stubFor(get("/description").willReturn(okJson("""
                {"profiles":["https://admin-shell.io/aas/API/3/1/SubmodelServiceSpecification/SSP-002",
                "https://admin-shell.io/aas/API/3/1/SubmodelServiceSpecification/SSP-003"]}""")));

        var client = SubmodelServiceClient.builder(wm.baseUrl()).detectProfile().build();

        assertThat(client.apiVersion()).isEqualTo(ApiVersion.V3_1);
        assertThat(client.activeProfiles().profiles())
                .containsExactly(SubmodelServiceProfile.SSP_002_V3_1, SubmodelServiceProfile.SSP_003_V3_1);
        assertThat(client.supports(SubmodelServiceOperation.INVOKE_OPERATION)).isTrue();
        assertThat(client.supports(SubmodelServiceOperation.PUT_SUBMODEL)).isFalse();
    }

    @Test
    void basyxEmptyProfileListFallsBack() {
        // BaSyx submodel-service milestone-15 reports {"profiles":[]}
        wm.stubFor(get("/description").willReturn(okJson("{\"profiles\":[]}")));

        var client = SubmodelServiceClient.builder(wm.baseUrl()).detectProfile().build();

        assertThat(client.activeProfiles().isUnrestricted()).isTrue();
        assertThatThrownBy(() -> SubmodelServiceClient.builder(wm.baseUrl())
                .detectProfile(DetectionFallback.FAIL).build())
                .isInstanceOf(ProfileDetectionException.class);
    }

    @Test
    void explicitProfilesMustMatchTheConfiguredVersion() {
        assertThatThrownBy(() -> SubmodelServiceClient.builder(wm.baseUrl())
                .apiVersion(ApiVersion.V3_0)
                .profile(SubmodelServiceProfile.SSP_001_V3_2)
                .build())
                .isInstanceOf(IllegalArgumentException.class);
    }
}
```

- [ ] **Step 2: Run the test**

Run: `mvn -pl aas.clients.submodel-service -am test -Dtest='SubmodelServiceClientProfileTest' -Dsurefire.failIfNoSpecifiedTests=false -Dgpg.skip=true 2>&1 | grep -E 'Tests run:|FAIL|ERROR|BUILD' | tail -15`
Expected: 6 tests pass; `BUILD SUCCESS`.

- [ ] **Step 3: Commit**

```bash
git add aas.clients.submodel-service/src/test/java/org/eclipse/slm/aas/clients/submodelservice/SubmodelServiceClientProfileTest.java
git commit -m "test(clients-submodel-service): Pin profile enforcement and detection"
```

---

### Task 6: Spring factory `SubmodelServiceClientFactory`

**Files:**
- Create: `aas.clients.submodel-service/src/main/java/org/eclipse/slm/aas/clients/submodelservice/SubmodelServiceClientFactory.java`
- Test: `aas.clients.submodel-service/src/test/java/org/eclipse/slm/aas/clients/submodelservice/SubmodelServiceClientFactoryTest.java`
- Test: `aas.clients.submodel-service/src/test/java/org/eclipse/slm/aas/clients/submodelservice/SubmodelServiceClientFactorySpringTest.java`

- [ ] **Step 1: Write the failing tests**

`SubmodelServiceClientFactoryTest.java`:

```java
package org.eclipse.slm.aas.clients.submodelservice;

import org.eclipse.slm.aas.clients.core.auth.BearerTokenAuthRequestInterceptor;
import org.junit.jupiter.api.Test;
import org.springframework.cloud.client.DefaultServiceInstance;
import org.springframework.cloud.client.ServiceInstance;
import org.springframework.cloud.client.discovery.DiscoveryClient;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class SubmodelServiceClientFactoryTest {

    @Test
    void usesConfiguredUrlWithoutDiscovery() {
        var factory = new SubmodelServiceClientFactory("http://configured:8081", (DiscoveryClient) null);

        var client = factory.getClient();

        assertThat(client.baseUrl()).isEqualTo("http://configured:8081");
        assertThat(client.submodelUrl()).isEqualTo("http://configured:8081/submodel");
        assertThat(client.config().auth()).isNull();
    }

    @Test
    void usesDiscoveredInstanceAndAuth() {
        var discovery = mock(DiscoveryClient.class);
        when(discovery.getInstances(SubmodelServiceClientFactory.DISCOVERY_SERVICE_ID)).thenReturn(List.<ServiceInstance>of(
                new DefaultServiceInstance("i1", "submodel-service", "sm", 8081, false, Map.of("path", "api"))));
        var auth = new BearerTokenAuthRequestInterceptor("x");

        var client = new SubmodelServiceClientFactory("http://configured", discovery).getClient(auth);

        assertThat(client.baseUrl()).isEqualTo("http://sm:8081/api");
        assertThat(client.config().auth()).isSameAs(auth);
    }

    @Test
    void builderAllowsFurtherConfiguration() {
        var client = new SubmodelServiceClientFactory("http://configured", (DiscoveryClient) null)
                .clientBuilder()
                .profile(SubmodelServiceProfile.SSP_003_V3_0)
                .build();

        assertThat(client.activeProfiles().profiles()).containsExactly(SubmodelServiceProfile.SSP_003_V3_0);
    }
}
```

`SubmodelServiceClientFactorySpringTest.java`:

```java
package org.eclipse.slm.aas.clients.submodelservice;

import org.junit.jupiter.api.Test;
import org.springframework.cloud.client.DefaultServiceInstance;
import org.springframework.cloud.client.ServiceInstance;
import org.springframework.cloud.client.discovery.DiscoveryClient;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.core.env.MapPropertySource;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** Wires the factory with plain spring-context (no Boot, no Spring Cloud discovery). */
class SubmodelServiceClientFactorySpringTest {

    @Test
    void factoryBeanUsesConfiguredUrlWithoutDiscoveryClientBean() {
        try (var context = new AnnotationConfigApplicationContext()) {
            context.getEnvironment().getPropertySources().addFirst(new MapPropertySource("test",
                    Map.of("aas.submodel-service.url", "http://configured-sm:8081/api/v3.0")));
            context.register(SubmodelServiceClientFactory.class);
            context.refresh();

            assertThat(context.getBeanProvider(DiscoveryClient.class).getIfAvailable()).isNull();
            var client = context.getBean(SubmodelServiceClientFactory.class).getClient();

            assertThat(client.baseUrl()).isEqualTo("http://configured-sm:8081/api/v3.0");
        }
    }

    @Test
    void factoryBeanResolvesUrlFromDiscoveryClientBean() {
        DiscoveryClient stub = new DiscoveryClient() {
            @Override
            public String description() {
                return "stub";
            }

            @Override
            public List<ServiceInstance> getInstances(String serviceId) {
                return SubmodelServiceClientFactory.DISCOVERY_SERVICE_ID.equals(serviceId)
                        ? List.of(new DefaultServiceInstance("i1", serviceId, "sm.example", 1234, false,
                                Map.of("path", "/api")))
                        : List.of();
            }

            @Override
            public List<String> getServices() {
                return List.of(SubmodelServiceClientFactory.DISCOVERY_SERVICE_ID);
            }
        };
        try (var context = new AnnotationConfigApplicationContext()) {
            context.registerBean(DiscoveryClient.class, () -> stub);
            context.register(SubmodelServiceClientFactory.class);
            context.refresh();

            var client = context.getBean(SubmodelServiceClientFactory.class).getClient();

            assertThat(client.baseUrl()).isEqualTo("http://sm.example:1234/api");
        }
    }
}
```

- [ ] **Step 2: Run the tests to verify they fail**

Run: `mvn -pl aas.clients.submodel-service -am test -Dtest='SubmodelServiceClientFactory*' -Dsurefire.failIfNoSpecifiedTests=false -Dgpg.skip=true 2>&1 | grep -E 'Tests run:|FAIL|ERROR|BUILD' | tail -15`
Expected: `COMPILATION ERROR` — `cannot find symbol … class SubmodelServiceClientFactory`.

- [ ] **Step 3: Implement the factory**

```java
package org.eclipse.slm.aas.clients.submodelservice;

import org.eclipse.slm.aas.clients.core.auth.AuthRequestInterceptor;
import org.eclipse.slm.aas.clients.core.spring.ServiceUrlResolver;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.cloud.client.discovery.DiscoveryClient;
import org.springframework.stereotype.Component;

/**
 * Spring entry point for one standalone Submodel Service. The URL comes from the discovery service
 * {@code submodel-service} (optional metadata {@code path}) or the property {@code aas.submodel-service.url}.
 * For submodels whose URL is only known at runtime (e.g. from a submodel descriptor), use
 * {@link SubmodelServiceClient#builder(String)} directly.
 */
@Component
public class SubmodelServiceClientFactory {

    public static final String DISCOVERY_SERVICE_ID = "submodel-service";

    private final String configuredUrl;
    private final DiscoveryClient discoveryClient;

    @Autowired
    public SubmodelServiceClientFactory(@Value("${aas.submodel-service.url:}") String configuredUrl,
                                        ObjectProvider<DiscoveryClient> discoveryClient) {
        this(configuredUrl, discoveryClient.getIfAvailable());
    }

    public SubmodelServiceClientFactory(String configuredUrl, DiscoveryClient discoveryClient) {
        this.configuredUrl = configuredUrl;
        this.discoveryClient = discoveryClient;
    }

    public SubmodelServiceClient getClient() {
        return clientBuilder().build();
    }

    public SubmodelServiceClient getClient(AuthRequestInterceptor auth) {
        return clientBuilder().auth(auth).build();
    }

    /** Builder with the resolved URL, for profile, timeout or version settings. */
    public SubmodelServiceClient.Builder clientBuilder() {
        return SubmodelServiceClient.builder(
                ServiceUrlResolver.resolve(configuredUrl, discoveryClient, DISCOVERY_SERVICE_ID));
    }
}
```

- [ ] **Step 4: Run the tests to verify they pass**

Run: `mvn -pl aas.clients.submodel-service -am test -Dtest='SubmodelServiceClientFactory*' -Dsurefire.failIfNoSpecifiedTests=false -Dgpg.skip=true 2>&1 | grep -E 'Tests run:|FAIL|ERROR|BUILD' | tail -15`
Expected: `SubmodelServiceClientFactoryTest` 3, `SubmodelServiceClientFactorySpringTest` 2 pass; `BUILD SUCCESS`.

- [ ] **Step 5: Commit**

```bash
git add aas.clients.submodel-service/src/main/java/org/eclipse/slm/aas/clients/submodelservice/SubmodelServiceClientFactory.java \
        aas.clients.submodel-service/src/test/java/org/eclipse/slm/aas/clients/submodelservice/SubmodelServiceClientFactoryTest.java \
        aas.clients.submodel-service/src/test/java/org/eclipse/slm/aas/clients/submodelservice/SubmodelServiceClientFactorySpringTest.java
git commit -m "feat(clients-submodel-service): Add Spring client factory"
```

---

### Task 7: Integration test against the standalone BaSyx Submodel Service

**Files:**
- Create: `aas.test/src/main/java/org/eclipse/slm/aas/testcontainers/SubmodelServiceTestContainer.java`
- Create: `aas.clients.submodel-service/src/test/resources/it-submodel.json`
- Test: `aas.clients.submodel-service/src/test/java/org/eclipse/slm/aas/clients/submodelservice/SubmodelServiceClientIntegrationTest.java`

- [ ] **Step 1: Add the container**

`SubmodelServiceTestContainer` follows the other `aas.test` containers (`BasyxImages.image(...)`, `ExternalUrlSupport` for host and port) and copies the submodel JSON into the container:

```java
package org.eclipse.slm.aas.testcontainers;

import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.images.builder.Transferable;
import org.testcontainers.utility.DockerImageName;

import java.util.Objects;

/**
 * Standalone BaSyx Submodel Service: serves exactly one submodel at {@code /submodel}, loaded from a JSON file
 * (a single Submodel in format "Normal", not an environment) when the container starts. Milestone-15 does not
 * implement PUT/PATCH/DELETE of the whole submodel, {@code $metadata} writes, {@code $reference}, {@code $path}
 * or operation invocation (without custom operation classes).
 */
public class SubmodelServiceTestContainer extends GenericContainer<SubmodelServiceTestContainer> {

    public static final String SERVICE_ALIAS = "sm-service";
    public static final int INTERNAL_PORT = 8081;
    public static final String IMAGE_NAME = BasyxImages.image("submodel-service");
    static final String SUBMODEL_FILE = "/application/submodel.json";

    private final String externalUrlHost;
    private final int externalUrlPort;

    private SubmodelServiceTestContainer(Builder builder) {
        super(DockerImageName.parse(IMAGE_NAME));

        this.externalUrlHost = builder.externalUrlHost;
        this.externalUrlPort = builder.externalUrlPort;

        withNetworkAliases(SERVICE_ALIAS);
        addFixedExposedPort(externalUrlPort, INTERNAL_PORT);
        withCopyToContainer(Transferable.of(builder.submodelJson), SUBMODEL_FILE);
        withEnv("SERVER_PORT", String.valueOf(INTERNAL_PORT));
        withEnv("BASYX_SUBMODELSERVICE_SUBMODEL_FILE", SUBMODEL_FILE);
        withEnv("BASYX_CORS_ALLOWED_ORIGINS", "*");
        withEnv("BASYX_CORS_ALLOWED_METHODS", "GET,POST,PATCH,DELETE,PUT,OPTIONS,HEAD");
        withEnv("MANAGEMENT_ENDPOINTS_WEB_EXPOSURE_INCLUDE", "health,info");
        withEnv("MANAGEMENT_INFO_GIT_ENABLED", "false");
        waitingFor(Wait.forHttp("/actuator/health").forStatusCode(200));
    }

    /** Root URL of the service; the submodel is at {@code {url}/submodel}. */
    public String getExternalUrl() {
        return ExternalUrlSupport.buildUrl(externalUrlHost, externalUrlPort);
    }

    /**
     * @param submodelJson the submodel the service serves, as JSON in format "Normal"
     */
    public static Builder builder(String submodelJson) {
        return new Builder(submodelJson);
    }

    public static final class Builder {

        private final String submodelJson;
        private String externalUrlHost = "localhost";
        private int externalUrlPort = ExternalUrlSupport.reserveFreePort();

        private Builder(String submodelJson) {
            this.submodelJson = Objects.requireNonNull(submodelJson, "submodelJson");
        }

        public Builder withExternalUrlHost(String externalUrlHost) {
            this.externalUrlHost = ExternalUrlSupport.normalizeHost(externalUrlHost);
            return this;
        }

        public Builder withExternalUrlPort(int externalUrlPort) {
            ExternalUrlSupport.validatePort(externalUrlPort);
            this.externalUrlPort = externalUrlPort;
            return this;
        }

        public SubmodelServiceTestContainer build() {
            return new SubmodelServiceTestContainer(this);
        }
    }
}
```

- [ ] **Step 2: Add the submodel and write the test**

`aas.clients.submodel-service/src/test/resources/it-submodel.json`:

```json
{
  "modelType": "Submodel",
  "id": "urn:it:sm:service",
  "idShort": "ServiceSM",
  "submodelElements": [
    {"modelType": "Property", "idShort": "Temp", "valueType": "xs:int", "value": "21"},
    {"modelType": "MultiLanguageProperty", "idShort": "Name", "value": [{"language": "en", "text": "Pump"}]},
    {"modelType": "SubmodelElementCollection", "idShort": "Coll", "value": [
      {"modelType": "Property", "idShort": "Inner", "valueType": "xs:string", "value": "x"}
    ]},
    {"modelType": "SubmodelElementList", "idShort": "List", "typeValueListElement": "Property",
     "valueTypeListElement": "xs:int", "value": [
      {"modelType": "Property", "valueType": "xs:int", "value": "1"},
      {"modelType": "Property", "valueType": "xs:int", "value": "2"}
    ]},
    {"modelType": "File", "idShort": "Doc", "contentType": "text/plain", "value": "/aasx/doc.txt"}
  ]
}
```

`SubmodelServiceClientIntegrationTest.java`:

```java
package org.eclipse.slm.aas.clients.submodelservice;

import org.eclipse.digitaltwin.aas4j.v3.model.MultiLanguageProperty;
import org.eclipse.digitaltwin.aas4j.v3.model.Property;
import org.eclipse.digitaltwin.aas4j.v3.model.SubmodelElement;
import org.eclipse.slm.aas.clients.core.attachment.Attachment;
import org.eclipse.slm.aas.clients.core.error.AasClientException;
import org.eclipse.slm.aas.clients.core.error.ConflictException;
import org.eclipse.slm.aas.clients.core.error.NotFoundException;
import org.eclipse.slm.aas.clients.core.paging.PageRequest;
import org.eclipse.slm.aas.clients.core.profile.DetectionFallback;
import org.eclipse.slm.aas.clients.core.profile.ProfileDetectionException;
import org.eclipse.slm.aas.clients.core.valueonly.ValueOnlyMapper;
import org.eclipse.slm.aas.clients.core.version.ApiVersion;
import org.eclipse.slm.aas.testcontainers.SubmodelServiceTestContainer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.eclipse.slm.aas.clients.submodelservice.Submodels.property;

/** Standalone BaSyx Submodel Service (milestone-15) serving {@code it-submodel.json} at {@code /submodel}. */
@Testcontainers
class SubmodelServiceClientIntegrationTest {

    @Container
    static final SubmodelServiceTestContainer SERVICE = SubmodelServiceTestContainer.builder(resource("/it-submodel.json"))
            .build();

    private SubmodelServiceClient client;

    @BeforeEach
    void setUp() {
        client = SubmodelServiceClient.builder(SERVICE.getExternalUrl()).build();
    }

    static String resource(String name) {
        try (var in = SubmodelServiceClientIntegrationTest.class.getResourceAsStream(name)) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static String uniqueIdShort() {
        return "P" + UUID.randomUUID().toString().replace("-", "");
    }

    @Test
    void basyxReportsNoProfileSoDetectionFallsBack() {
        var detected = SubmodelServiceClient.builder(SERVICE.getExternalUrl()).detectProfile().build();

        assertThat(detected.activeProfiles().isUnrestricted()).isTrue();
        assertThat(detected.apiVersion()).isEqualTo(ApiVersion.latest());
        assertThatThrownBy(() -> SubmodelServiceClient.builder(SERVICE.getExternalUrl())
                .detectProfile(DetectionFallback.FAIL).build())
                .isInstanceOf(ProfileDetectionException.class);
    }

    @Test
    void readsSubmodelElementsAndValues() {
        var submodel = client.getSubmodel();
        var value = client.getSubmodelValue();

        assertThat(submodel.getId()).isEqualTo("urn:it:sm:service");
        assertThat(value.get("Temp").asInt()).isEqualTo(21);
        assertThat(value.get("Coll.Inner").asText()).isEqualTo("x");
        assertThat(((Property) client.getSubmodelElement("List[1]")).getValue()).isEqualTo("2");
        assertThat(client.getSubmodelElementValue("List[0]").root().asInt()).isEqualTo(1);
        assertThat(((MultiLanguageProperty) client.getSubmodelElement("Name")).getValue())
                .singleElement().satisfies(l -> assertThat(l.getText()).isEqualTo("Pump"));
    }

    @Test
    void createReplacePatchAndDeleteElements() {
        var idShort = uniqueIdShort();
        // BaSyx milestone-15 accepts only string property values on PATCH .../$value
        var mapper = ValueOnlyMapper.forVersion(ApiVersion.V3_0).withPropertyValuesAsStrings(true);

        client.postSubmodelElement(property(idShort, "1"));
        assertThatThrownBy(() -> client.postSubmodelElement(property(idShort, "1")))
                .isInstanceOf(ConflictException.class);
        client.putSubmodelElement(idShort, property(idShort, "2"));
        assertThat(((Property) client.getSubmodelElement(idShort)).getValue()).isEqualTo("2");

        client.patchSubmodelElementValue(idShort, mapper.toValueOnly(property(idShort, "6000")));
        assertThat(client.getSubmodelElementValue(idShort).root().asInt()).isEqualTo(6000);

        client.postSubmodelElement("Coll", property(idShort, "3"));
        assertThat(client.findSubmodelElement("Coll." + idShort)).isPresent();
        client.deleteSubmodelElement("Coll." + idShort);

        client.deleteSubmodelElement(idShort);
        assertThat(client.findSubmodelElement(idShort)).isEmpty();
        assertThatThrownBy(() -> client.deleteSubmodelElement(idShort))
                .isInstanceOfSatisfying(SubmodelElementNotFoundException.class,
                        e -> assertThat(e.getIdShortPath()).isEqualTo(idShort));
    }

    @Test
    void pagingWithRealCursors() {
        var firstPage = client.getAllSubmodelElements(PageRequest.of(1));

        assertThat(firstPage.items()).hasSize(1);
        assertThat(firstPage.nextCursor()).isPresent();
        assertThat(client.streamAllSubmodelElements(2).map(SubmodelElement::getIdShort))
                .contains("Temp", "Name", "Coll", "List", "Doc")
                .doesNotHaveDuplicates();
    }

    @Test
    void attachmentRoundTrip() {
        var text = Attachment.of("hello".getBytes(StandardCharsets.UTF_8), "text/plain", "hello.txt");

        client.putAttachment("Doc", text);
        var downloaded = client.getAttachment("Doc");
        client.deleteAttachment("Doc");

        assertThat(downloaded.content()).isEqualTo(text.content());
        assertThat(downloaded.contentType()).startsWith("text/plain");
        // the standalone service sends no Content-Disposition (aas-environment does)
        assertThat(downloaded.fileName()).isEmpty();
        assertThatThrownBy(() -> client.getAttachment("Doc")).isInstanceOf(SubmodelElementNotFoundException.class);
    }

    @Test
    void endpointsMilestone15DoesNotImplement() {
        assertThatThrownBy(() -> client.getSubmodelReference()).isInstanceOf(NotFoundException.class);
        assertThatThrownBy(() -> client.getSubmodelPath()).isInstanceOf(NotFoundException.class);
        assertThatThrownBy(() -> client.putSubmodel(client.getSubmodel()))
                .isInstanceOfSatisfying(AasClientException.class, e -> assertThat(e.getStatus()).isEqualTo(405));
    }
}
```

- [ ] **Step 3: Run the test**

Run: `mvn -pl aas.clients.submodel-service -am test -Dtest='SubmodelServiceClientIntegrationTest' -Dsurefire.failIfNoSpecifiedTests=false -Dgpg.skip=true 2>&1 | grep -E 'Tests run:|FAIL|ERROR|BUILD' | tail -15`
Expected: 6 tests pass; `BUILD SUCCESS` (needs Docker; pulls `eclipsebasyx/submodel-service:2.0.0-milestone-15` on first run). If `endpointsMilestone15DoesNotImplement` fails because a newer image implements `$reference`, `$path` or `PUT /submodel`, the image tag was changed: keep `BasyxImages.VERSION` at milestone-15.

- [ ] **Step 4: Commit**

```bash
git add aas.test/src/main/java/org/eclipse/slm/aas/testcontainers/SubmodelServiceTestContainer.java \
        aas.clients.submodel-service/src/test/resources/it-submodel.json \
        aas.clients.submodel-service/src/test/java/org/eclipse/slm/aas/clients/submodelservice/SubmodelServiceClientIntegrationTest.java
git commit -m "test(clients-submodel-service): Add integration test against BaSyx submodel service"
```

---

### Task 8: Integration test of a bound client against the BaSyx AAS environment

**Files:**
- Modify: `aas.test/src/main/java/org/eclipse/slm/aas/testcontainers/AasEnvironmentTestContainer.java`
- Test: `aas.clients.submodel-service/src/test/java/org/eclipse/slm/aas/clients/submodelservice/SubmodelServiceClientBoundIntegrationTest.java`

This covers `boundTo` against a real superpath (`/submodels/{b64}`) and the only real operation invocation available in milestone-15 (delegation to a WireMock server on the host).

- [ ] **Step 1: Add the delegation allowlist option**

Replace the whole content of `aas.test/src/main/java/org/eclipse/slm/aas/testcontainers/AasEnvironmentTestContainer.java` with:

```java
package org.eclipse.slm.aas.testcontainers;

import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.utility.DockerImageName;

import java.util.ArrayList;
import java.util.List;

public class AasEnvironmentTestContainer extends GenericContainer<AasEnvironmentTestContainer> {

    public static final String SERVICE_ALIAS = "aas-env";
    public static final int INTERNAL_PORT = 8081;
    public static final String IMAGE_NAME = BasyxImages.image("aas-environment");

    private final String externalUrlHost;
    private final int externalUrlPort;

    private AasEnvironmentTestContainer(Builder builder) {
        super(DockerImageName.parse(IMAGE_NAME));

        this.externalUrlHost = builder.externalUrlHost;
        this.externalUrlPort = builder.externalUrlPort;

        withNetworkAliases(SERVICE_ALIAS);
        addFixedExposedPort(externalUrlPort, INTERNAL_PORT);
        withEnv("SERVER_PORT", String.valueOf(INTERNAL_PORT));
        withEnv("BASYX_AASREPOSITORY_FEATURE_MQTT_ENABLED", "false");
        withEnv("BASYX_SUBMODELREPOSITORY_FEATURE_MQTT_ENABLED", "false");
        withEnv("BASYX_CORS_ALLOWED_ORIGINS", "*");
        withEnv("BASYX_CORS_ALLOWED_METHODS", "GET,POST,PATCH,DELETE,PUT,OPTIONS,HEAD");
        withEnv("MANAGEMENT_ENDPOINTS_WEB_EXPOSURE_INCLUDE", "health,info");
        withEnv("MANAGEMENT_INFO_GIT_ENABLED", "false");

        if (builder.aasRegistry != null) {
            withEnv("BASYX_AASREPOSITORY_FEATURE_REGISTRYINTEGRATION", "http://" + AasRegistryTestContainer.SERVICE_ALIAS + ":" + AasRegistryTestContainer.INTERNAL_PORT);
        }

        if (builder.aasDiscovery != null) {
            withEnv("BASYX_AASREPOSITORY_FEATURE_DISCOVERYINTEGRATION", "http://" + AasDiscoveryTestContainer.SERVICE_ALIAS + ":" + AasDiscoveryTestContainer.INTERNAL_PORT);
        }

        if (builder.submodelRegistry != null) {
            withEnv("BASYX_SUBMODELREPOSITORY_FEATURE_REGISTRYINTEGRATION", "http://" + SubmodelRegistryTestContainer.SERVICE_ALIAS + ":" + SubmodelRegistryTestContainer.INTERNAL_PORT);
        }

        if (!builder.operationDelegationAllowedHosts.isEmpty()) {
            withEnv("BASYX_SUBMODELREPOSITORY_FEATURE_OPERATION_DELEGATION_SECURITY_ALLOWLIST_HOSTS",
                    String.join(",", builder.operationDelegationAllowedHosts));
        }

        withEnv("BASYX_EXTERNALURL", getExternalUrl());
        withEnv("BASYX_BACKEND", "InMemory");
        waitingFor(Wait.forHttp("/actuator/health").forStatusCode(200));
    }

    public String getExternalUrl() {
        return ExternalUrlSupport.buildUrl(externalUrlHost, externalUrlPort);
    }

    public static Builder builder() {
        return new Builder();
    }

    public static final class Builder {

        private AasRegistryTestContainer aasRegistry;
        private AasDiscoveryTestContainer aasDiscovery;
        private SubmodelRegistryTestContainer submodelRegistry;
        private String externalUrlHost = "localhost";
        private int externalUrlPort = ExternalUrlSupport.reserveFreePort();
        private final List<String> operationDelegationAllowedHosts = new ArrayList<>();

        private Builder() {
            // Builder factory
        }

        public Builder withAasRegistry(AasRegistryTestContainer aasRegistry) {
            this.aasRegistry = aasRegistry;
            return this;
        }

        public Builder withAasDiscovery(AasDiscoveryTestContainer aasDiscovery) {
            this.aasDiscovery = aasDiscovery;
            return this;
        }

        public Builder withSubmodelRegistry(SubmodelRegistryTestContainer submodelRegistry) {
            this.submodelRegistry = submodelRegistry;
            return this;
        }

        public Builder withExternalUrlHost(String externalUrlHost) {
            this.externalUrlHost = ExternalUrlSupport.normalizeHost(externalUrlHost);
            return this;
        }

        public Builder withExternalUrlPort(int externalUrlPort) {
            ExternalUrlSupport.validatePort(externalUrlPort);
            this.externalUrlPort = externalUrlPort;
            return this;
        }

        /**
         * Allows operation invocation delegation (qualifier {@code invocationDelegation}) to these host names.
         * BaSyx blocks private, loopback and link-local targets by default, which includes every host a test
         * can reach, e.g. {@code host.testcontainers.internal}.
         */
        public Builder withOperationDelegationAllowedHosts(String... hosts) {
            this.operationDelegationAllowedHosts.addAll(List.of(hosts));
            return this;
        }

        public AasEnvironmentTestContainer build() {
            return new AasEnvironmentTestContainer(this);
        }
    }
}
```

- [ ] **Step 2: Write the test**

```java
package org.eclipse.slm.aas.clients.submodelservice;

import com.github.tomakehurst.wiremock.WireMockServer;
import org.eclipse.digitaltwin.aas4j.v3.model.Property;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultOperationRequest;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultOperationVariable;
import org.eclipse.slm.aas.clients.core.attachment.Attachment;
import org.eclipse.slm.aas.clients.core.error.AasClientException;
import org.eclipse.slm.aas.clients.core.error.NotFoundException;
import org.eclipse.slm.aas.clients.core.http.AasClientConfig;
import org.eclipse.slm.aas.clients.core.http.IdEncoder;
import org.eclipse.slm.aas.clients.core.profile.ActiveProfiles;
import org.eclipse.slm.aas.clients.core.version.ApiVersion;
import org.eclipse.slm.aas.testcontainers.AasEnvironmentTestContainer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.UUID;

import static com.github.tomakehurst.wiremock.client.WireMock.*;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.eclipse.slm.aas.clients.submodelservice.Submodels.property;

/**
 * Submodel Service API under the {@code /submodels/{id}} superpath of the BaSyx AAS environment (milestone-15),
 * with a client created by {@link SubmodelServiceClient#boundTo}. Operations are delegated by BaSyx to a WireMock
 * server on the host (qualifier {@code invocationDelegation}).
 */
@Testcontainers
class SubmodelServiceClientBoundIntegrationTest {

    // started before the container, because its port must be exposed to containers before they start
    static final WireMockServer DELEGATE = startDelegate();

    @Container
    static final AasEnvironmentTestContainer ENVIRONMENT = AasEnvironmentTestContainer.builder()
            .withOperationDelegationAllowedHosts("host.testcontainers.internal")
            .build();

    private static WireMockServer startDelegate() {
        var server = new WireMockServer(wireMockConfig().dynamicPort());
        server.start();
        org.testcontainers.Testcontainers.exposeHostPorts(server.port());
        return server;
    }

    @AfterAll
    static void stopDelegate() {
        DELEGATE.stop();
    }

    private String submodelId;
    private SubmodelServiceClient client;

    @BeforeEach
    void createSubmodel() throws Exception {
        submodelId = "urn:it:sm:" + UUID.randomUUID();
        var delegateUrl = "http://host.testcontainers.internal:" + DELEGATE.port() + "/add";
        postJson("/submodels", """
                {"modelType":"Submodel","id":"%s","idShort":"BoundSM","submodelElements":[
                 {"modelType":"Property","idShort":"Temp","valueType":"xs:int","value":"21"},
                 {"modelType":"File","idShort":"Doc","contentType":"text/plain"},
                 {"modelType":"Operation","idShort":"Add","qualifiers":[{"type":"invocationDelegation",
                  "valueType":"xs:string","value":"%s"}],
                  "inputVariables":[{"value":{"modelType":"Property","idShort":"a","valueType":"xs:int"}}],
                  "outputVariables":[{"value":{"modelType":"Property","idShort":"sum","valueType":"xs:int"}}]},
                 {"modelType":"Operation","idShort":"Local"}]}""".formatted(submodelId, delegateUrl));
        client = SubmodelServiceClient.boundTo(
                new AasClientConfig(ENVIRONMENT.getExternalUrl(), null, false, null, null, null, null),
                "/submodels/" + IdEncoder.encode(submodelId), ActiveProfiles.unrestricted(ApiVersion.V3_0));
    }

    private static void postJson(String path, String json) throws IOException, InterruptedException {
        var response = HttpClient.newHttpClient().send(HttpRequest.newBuilder(
                        URI.create(ENVIRONMENT.getExternalUrl() + path))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(json)).build(), HttpResponse.BodyHandlers.ofString());
        assertThat(response.statusCode()).as(response.body()).isEqualTo(201);
    }

    @Test
    void replacesSubmodelAndReadsRepresentations() {
        var submodel = client.getSubmodel();
        submodel.setIdShort("Renamed");

        client.putSubmodel(submodel);

        assertThat(client.getSubmodel().getIdShort()).isEqualTo("Renamed");
        assertThat(client.getSubmodelMetadata().getSubmodelElements()).isEmpty();
        assertThat(client.getSubmodelMetadata().getIdShort()).isEqualTo("Renamed");
        // BaSyx leaves Operations out of $value
        assertThat(client.getSubmodelValue().get("Temp").asInt()).isEqualTo(21);
        assertThat(client.getSubmodelValue().find("Add")).isEmpty();
    }

    @Test
    void attachmentCarriesFileNameAndDeleteAnswers200() {
        client.putAttachment("Doc", Attachment.of("hi".getBytes(StandardCharsets.UTF_8), "text/plain", "hi.txt"));

        var downloaded = client.getAttachment("Doc");
        client.deleteAttachment("Doc");

        assertThat(downloaded.fileName()).contains("hi.txt");
        assertThat(downloaded.content()).asString(StandardCharsets.UTF_8).isEqualTo("hi");
        assertThatThrownBy(() -> client.getAttachment("Doc")).isInstanceOf(SubmodelElementNotFoundException.class);
    }

    @Test
    void invokesDelegatedOperationSynchronously() {
        DELEGATE.stubFor(post("/add").willReturn(okJson("""
                [{"value":{"modelType":"Property","idShort":"sum","valueType":"xs:int","value":"42"}}]""")));

        var result = client.invokeOperation("Add", new DefaultOperationRequest.Builder()
                .inputArguments(new DefaultOperationVariable.Builder().value(property("a", "40")).build())
                .build());

        assertThat(result.getSuccess()).isTrue();
        // BaSyx milestone-15 sends neither executionState nor messages
        assertThat(result.getExecutionState()).isNull();
        assertThat(((Property) result.getOutputArguments().get(0).getValue()).getValue()).isEqualTo("42");
        // BaSyx posts the input (and in-output) variables as one flat array to the delegate
        DELEGATE.verify(postRequestedFor(urlEqualTo("/add"))
                .withRequestBody(matchingJsonPath("$[0].value.idShort", equalTo("a")))
                .withRequestBody(matchingJsonPath("$[0].value.value", equalTo("40"))));
    }

    @Test
    void operationWithoutDelegationAndAsyncInvocationAreNotSupported() {
        var request = new DefaultOperationRequest.Builder().build();

        assertThatThrownBy(() -> client.invokeOperation("Local", request))
                .isInstanceOfSatisfying(AasClientException.class, e -> assertThat(e.getStatus()).isEqualTo(405));
        // milestone-15 has no invoke-async route
        assertThatThrownBy(() -> client.invokeOperationAsync("Add", request)).isInstanceOf(NotFoundException.class);
    }
}
```

- [ ] **Step 3: Run the test**

Run: `mvn -pl aas.clients.submodel-service -am test -Dtest='SubmodelServiceClientBoundIntegrationTest' -Dsurefire.failIfNoSpecifiedTests=false -Dgpg.skip=true 2>&1 | grep -E 'Tests run:|FAIL|ERROR|BUILD' | tail -15`
Expected: 4 tests pass; `BUILD SUCCESS` (needs Docker; the first run also pulls `testcontainers/sshd`, which `exposeHostPorts` uses). If `invokesDelegatedOperationSynchronously` fails with status 424, the allowlist variable did not reach the container; with 405, the qualifier was not stored (check the JSON in `createSubmodel`).

- [ ] **Step 4: Run all tests of the module**

Run: `mvn -pl aas.clients.submodel-service -am test -Dtest='Submodel*Test' -Dsurefire.failIfNoSpecifiedTests=false -Dgpg.skip=true 2>&1 | grep -E 'Tests run: [0-9]+, Fail[^-]*$|BUILD' | tail -3`
Expected: `Tests run: 61, Failures: 0, Errors: 0, Skipped: 0`; `BUILD SUCCESS`.

- [ ] **Step 5: Commit**

```bash
git add aas.test/src/main/java/org/eclipse/slm/aas/testcontainers/AasEnvironmentTestContainer.java \
        aas.clients.submodel-service/src/test/java/org/eclipse/slm/aas/clients/submodelservice/SubmodelServiceClientBoundIntegrationTest.java
git commit -m "test(clients-submodel-service): Add integration test of a bound client with operation delegation"
```

---

### Task 9: Module `aas.clients.shell-service`, operations and profiles

**Files:**
- Modify: `pom.xml`
- Create: `aas.clients.shell-service/pom.xml`
- Create: `aas.clients.shell-service/src/main/java/org/eclipse/slm/aas/clients/shellservice/AasServiceOperation.java`
- Create: `aas.clients.shell-service/src/main/java/org/eclipse/slm/aas/clients/shellservice/AasServiceProfile.java`
- Test: `aas.clients.shell-service/src/test/java/org/eclipse/slm/aas/clients/shellservice/AasServiceProfileTest.java`

- [ ] **Step 1: Create the module**

In the root `pom.xml`, in `<modules>`, directly after `<module>aas.clients.shell-registry</module>`, add:

```xml
        <module>aas.clients.shell-service</module>
```

Maven orders the reactor by dependencies, so the module may be listed before `aas.clients.submodel-service`. Create `aas.clients.shell-service/pom.xml`:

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
    </parent>

    <artifactId>aas.clients.shell-service</artifactId>
    <packaging>jar</packaging>

    <name>Eclipse SLM AAS SDK Clients - Asset Administration Shell Service</name>
    <description>Client for the Asset Administration Shell Service API (V3.0 - V3.2).</description>

    <dependencies>
        <dependency>
            <groupId>org.eclipse.slm</groupId>
            <artifactId>aas.clients.core</artifactId>
            <version>${project.version}</version>
        </dependency>
        <!-- The /aas/submodels/{id} superpath is the Submodel Service API -->
        <dependency>
            <groupId>org.eclipse.slm</groupId>
            <artifactId>aas.clients.submodel-service</artifactId>
            <version>${project.version}</version>
        </dependency>
        <!-- Testing -->
        <dependency>
            <groupId>org.eclipse.slm</groupId>
            <artifactId>aas.test</artifactId>
            <version>${project.version}</version>
            <scope>test</scope>
        </dependency>
        <dependency>
            <groupId>org.testcontainers</groupId>
            <artifactId>junit-jupiter</artifactId>
            <scope>test</scope>
        </dependency>
        <dependency>
            <groupId>org.wiremock</groupId>
            <artifactId>wiremock-standalone</artifactId>
            <version>${wiremock.version}</version>
            <scope>test</scope>
        </dependency>
    </dependencies>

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

- [ ] **Step 2: Write the failing test**

```java
package org.eclipse.slm.aas.clients.shellservice;

import org.eclipse.slm.aas.clients.core.profile.ProfileUri;
import org.eclipse.slm.aas.clients.core.version.ApiVersion;
import org.eclipse.slm.aas.clients.submodelservice.SubmodelServiceProfile;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.EnumSet;

import static org.assertj.core.api.Assertions.assertThat;
import static org.eclipse.slm.aas.clients.shellservice.AasServiceOperation.*;

class AasServiceProfileTest {

    @Test
    void catalogCoversAllVersionsAndProfiles() {
        assertThat(Arrays.stream(AasServiceProfile.values()).map(AasServiceProfile::uri)).containsExactly(
                "https://admin-shell.io/aas/API/3/0/AssetAdministrationShellServiceSpecification/SSP-001",
                "https://admin-shell.io/aas/API/3/0/AssetAdministrationShellServiceSpecification/SSP-002",
                "https://admin-shell.io/aas/API/3/1/AssetAdministrationShellServiceSpecification/SSP-001",
                "https://admin-shell.io/aas/API/3/1/AssetAdministrationShellServiceSpecification/SSP-002",
                "https://admin-shell.io/aas/API/3/2/AssetAdministrationShellServiceSpecification/SSP-001",
                "https://admin-shell.io/aas/API/3/2/AssetAdministrationShellServiceSpecification/SSP-002");
    }

    @Test
    void fullProfileHasAllOperationsAndReadProfileOnlyGets() {
        assertThat(AasServiceProfile.SSP_001_V3_1.operations())
                .containsExactlyInAnyOrderElementsOf(EnumSet.allOf(AasServiceOperation.class));
        assertThat(AasServiceProfile.SSP_002_V3_0.operations()).containsExactlyInAnyOrder(
                GET_ASSET_ADMINISTRATION_SHELL, GET_ASSET_ADMINISTRATION_SHELL_REFERENCE, GET_ASSET_INFORMATION,
                GET_THUMBNAIL, GET_ALL_SUBMODEL_REFERENCES, GENERATE_SERIALIZATION_BY_IDS);
    }

    @Test
    void mapsToSubmodelServiceProfileOfSameVersion() {
        assertThat(Arrays.stream(AasServiceProfile.values()).map(AasServiceProfile::submodelProfile)).containsExactly(
                SubmodelServiceProfile.SSP_001_V3_0, SubmodelServiceProfile.SSP_002_V3_0,
                SubmodelServiceProfile.SSP_001_V3_1, SubmodelServiceProfile.SSP_002_V3_1,
                SubmodelServiceProfile.SSP_001_V3_2, SubmodelServiceProfile.SSP_002_V3_2);
        assertThat(AasServiceProfile.values())
                .allSatisfy(p -> assertThat(p.submodelProfile().version()).isEqualTo(p.version()));
    }

    @Test
    void matchesParsedUriAndLooksUpByVersionAndId() {
        var uri = ProfileUri.parse(
                "https://admin-shell.io/aas/API/3/2/AssetAdministrationShellServiceSpecification/SSP-002").orElseThrow();

        assertThat(Arrays.stream(AasServiceProfile.values()).filter(p -> p.matches(uri)))
                .containsExactly(AasServiceProfile.SSP_002_V3_2);
        assertThat(AasServiceProfile.of(ApiVersion.V3_1, "SSP-001")).contains(AasServiceProfile.SSP_001_V3_1);
        assertThat(AasServiceProfile.of(ApiVersion.V3_1, "SSP-003")).isEmpty();
    }
}
```

- [ ] **Step 3: Run the test to verify it fails**

Run: `mvn -pl aas.clients.shell-service -am test -Dtest='AasServiceProfileTest' -Dsurefire.failIfNoSpecifiedTests=false -Dgpg.skip=true 2>&1 | grep -E 'Tests run:|FAIL|ERROR|BUILD' | tail -15`
Expected: `COMPILATION ERROR` — `cannot find symbol … class AasServiceProfile`.

- [ ] **Step 4: Implement the catalog**

`AasServiceOperation.java`:

```java
package org.eclipse.slm.aas.clients.shellservice;

import org.eclipse.slm.aas.clients.core.profile.ServiceOperation;

import java.util.Collections;
import java.util.EnumSet;
import java.util.Set;

/**
 * Operations of the Asset Administration Shell Service Specification on the shell itself (named after the spec's
 * operationIds). The operations under {@code /aas/submodels/{submodelIdentifier}} are Submodel Service operations
 * and are checked by the {@code SubmodelServiceClient} returned from {@link AasServiceClient#submodel(String)};
 * only {@code DeleteSubmodelById} has no Submodel Service counterpart and is listed here. Every operation exists
 * since V3.0; {@code GET /description} is always allowed and therefore not listed.
 */
public enum AasServiceOperation implements ServiceOperation {

    GET_ASSET_ADMINISTRATION_SHELL,
    PUT_ASSET_ADMINISTRATION_SHELL,
    GET_ASSET_ADMINISTRATION_SHELL_REFERENCE,
    GET_ASSET_INFORMATION,
    PUT_ASSET_INFORMATION,
    GET_THUMBNAIL,
    PUT_THUMBNAIL,
    DELETE_THUMBNAIL,
    GET_ALL_SUBMODEL_REFERENCES,
    POST_SUBMODEL_REFERENCE,
    DELETE_SUBMODEL_REFERENCE,
    DELETE_SUBMODEL_BY_ID,
    GENERATE_SERIALIZATION_BY_IDS;

    /** SSP-001 (Full profile): every operation. */
    static final Set<AasServiceOperation> FULL = Collections.unmodifiableSet(EnumSet.allOf(AasServiceOperation.class));

    /** SSP-002 (Read profile): every GET. */
    static final Set<AasServiceOperation> READ = Collections.unmodifiableSet(EnumSet.of(
            GET_ASSET_ADMINISTRATION_SHELL,
            GET_ASSET_ADMINISTRATION_SHELL_REFERENCE,
            GET_ASSET_INFORMATION,
            GET_THUMBNAIL,
            GET_ALL_SUBMODEL_REFERENCES,
            GENERATE_SERIALIZATION_BY_IDS));
}
```

`AasServiceProfile.java`:

```java
package org.eclipse.slm.aas.clients.shellservice;

import org.eclipse.slm.aas.clients.core.profile.ServiceProfile;
import org.eclipse.slm.aas.clients.core.version.ApiVersion;
import org.eclipse.slm.aas.clients.submodelservice.SubmodelServiceProfile;

import java.util.Optional;
import java.util.Set;

/**
 * Profiles of the Asset Administration Shell Service Specification (SwaggerHub
 * {@code Plattform_i40/AssetAdministrationShellServiceSpecification}). The operation sets are the same in V3.0,
 * V3.1 and V3.2. Each profile includes the Submodel Service API under {@code /aas/submodels/{id}} with the
 * corresponding Submodel Service profile ({@link #submodelProfile()}).
 */
public enum AasServiceProfile implements ServiceProfile {

    /** Full profile, V3.0. */
    SSP_001_V3_0(ApiVersion.V3_0, "SSP-001", AasServiceOperation.FULL, SubmodelServiceProfile.SSP_001_V3_0),
    /** Read profile, V3.0. */
    SSP_002_V3_0(ApiVersion.V3_0, "SSP-002", AasServiceOperation.READ, SubmodelServiceProfile.SSP_002_V3_0),
    SSP_001_V3_1(ApiVersion.V3_1, "SSP-001", AasServiceOperation.FULL, SubmodelServiceProfile.SSP_001_V3_1),
    SSP_002_V3_1(ApiVersion.V3_1, "SSP-002", AasServiceOperation.READ, SubmodelServiceProfile.SSP_002_V3_1),
    SSP_001_V3_2(ApiVersion.V3_2, "SSP-001", AasServiceOperation.FULL, SubmodelServiceProfile.SSP_001_V3_2),
    SSP_002_V3_2(ApiVersion.V3_2, "SSP-002", AasServiceOperation.READ, SubmodelServiceProfile.SSP_002_V3_2);

    public static final String SPECIFICATION_NAME = "AssetAdministrationShellServiceSpecification";

    private final ApiVersion version;
    private final String profileId;
    private final Set<AasServiceOperation> operations;
    private final SubmodelServiceProfile submodelProfile;

    AasServiceProfile(ApiVersion version, String profileId, Set<AasServiceOperation> operations,
                      SubmodelServiceProfile submodelProfile) {
        this.version = version;
        this.profileId = profileId;
        this.operations = operations;
        this.submodelProfile = submodelProfile;
    }

    @Override
    public ApiVersion version() {
        return version;
    }

    @Override
    public String specificationName() {
        return SPECIFICATION_NAME;
    }

    @Override
    public String profileId() {
        return profileId;
    }

    @Override
    public Set<AasServiceOperation> operations() {
        return operations;
    }

    /**
     * The Submodel Service profile that applies to {@code /aas/submodels/{id}}: SSP-001 (Full) for SSP-001 and
     * SSP-002 (Read) for SSP-002, in the same version.
     */
    public SubmodelServiceProfile submodelProfile() {
        return submodelProfile;
    }

    /** The profile with this version and id, e.g. {@code (V3_1, "SSP-002")}. */
    public static Optional<AasServiceProfile> of(ApiVersion version, String profileId) {
        for (var profile : values()) {
            if (profile.version == version && profile.profileId.equals(profileId)) {
                return Optional.of(profile);
            }
        }
        return Optional.empty();
    }
}
```

- [ ] **Step 5: Run the test to verify it passes**

Run: `mvn -pl aas.clients.shell-service -am test -Dtest='AasServiceProfileTest' -Dsurefire.failIfNoSpecifiedTests=false -Dgpg.skip=true 2>&1 | grep -E 'Tests run:|FAIL|ERROR|BUILD' | tail -15`
Expected: 4 tests pass; `BUILD SUCCESS`.

- [ ] **Step 6: Commit**

```bash
git add pom.xml aas.clients.shell-service/pom.xml \
        aas.clients.shell-service/src/main/java/org/eclipse/slm/aas/clients/shellservice/AasServiceOperation.java \
        aas.clients.shell-service/src/main/java/org/eclipse/slm/aas/clients/shellservice/AasServiceProfile.java \
        aas.clients.shell-service/src/test/java/org/eclipse/slm/aas/clients/shellservice/AasServiceProfileTest.java
git commit -m "feat(clients-shell-service): Add module with operation and profile catalog"
```

---

### Task 10: `AasServiceClient` with nested submodel clients

**Files:**
- Create: `aas.clients.shell-service/src/main/java/org/eclipse/slm/aas/clients/shellservice/AasServiceApi.java`
- Create: `aas.clients.shell-service/src/main/java/org/eclipse/slm/aas/clients/shellservice/AasServiceClient.java`
- Test: `aas.clients.shell-service/src/test/java/org/eclipse/slm/aas/clients/shellservice/Shells.java`
- Test: `aas.clients.shell-service/src/test/java/org/eclipse/slm/aas/clients/shellservice/AasServiceClientRequestTest.java`

- [ ] **Step 1: Write the fixtures and the failing test**

`Shells.java`:

```java
package org.eclipse.slm.aas.clients.shellservice;

import org.eclipse.digitaltwin.aas4j.v3.model.AssetAdministrationShell;
import org.eclipse.digitaltwin.aas4j.v3.model.AssetKind;
import org.eclipse.digitaltwin.aas4j.v3.model.KeyTypes;
import org.eclipse.digitaltwin.aas4j.v3.model.Reference;
import org.eclipse.digitaltwin.aas4j.v3.model.ReferenceTypes;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultAssetAdministrationShell;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultAssetInformation;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultKey;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultReference;

/** Test fixtures: aas4j objects and the JSON a server sends for them. */
final class Shells {

    static final String SHELL_ID = "urn:x:aas:1";
    static final String SUBMODEL_ID = "urn:x:sm:1";
    /** Base64URL of {@link #SUBMODEL_ID}, without padding. */
    static final String SUBMODEL_ID_B64 = "dXJuOng6c206MQ";

    private Shells() {
    }

    static AssetAdministrationShell shell(String id, String idShort) {
        return new DefaultAssetAdministrationShell.Builder().id(id).idShort(idShort)
                .assetInformation(new DefaultAssetInformation.Builder().assetKind(AssetKind.INSTANCE)
                        .globalAssetId("urn:x:asset:1").build())
                .build();
    }

    static String shellJson(String id, String idShort) {
        return """
                {"modelType":"AssetAdministrationShell","id":"%s","idShort":"%s",
                 "assetInformation":{"assetKind":"Instance","globalAssetId":"urn:x:asset:1"},
                 "submodels":[%s]}""".formatted(id, idShort, submodelReferenceJson(SUBMODEL_ID));
    }

    static Reference submodelReference(String submodelId) {
        return new DefaultReference.Builder().type(ReferenceTypes.MODEL_REFERENCE)
                .keys(new DefaultKey.Builder().type(KeyTypes.SUBMODEL).value(submodelId).build())
                .build();
    }

    static String submodelReferenceJson(String submodelId) {
        return """
                {"type":"ModelReference","keys":[{"type":"Submodel","value":"%s"}]}""".formatted(submodelId);
    }
}
```

`AasServiceClientRequestTest.java`:

```java
package org.eclipse.slm.aas.clients.shellservice;

import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import org.eclipse.digitaltwin.aas4j.v3.model.AssetKind;
import org.eclipse.digitaltwin.aas4j.v3.model.Property;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultAssetInformation;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultProperty;
import org.eclipse.slm.aas.clients.core.attachment.Attachment;
import org.eclipse.slm.aas.clients.core.auth.BearerTokenAuthRequestInterceptor;
import org.eclipse.slm.aas.clients.core.error.ConflictException;
import org.eclipse.slm.aas.clients.core.error.NotFoundException;
import org.eclipse.slm.aas.clients.core.http.AasClientConfig;
import org.eclipse.slm.aas.clients.core.paging.PageRequest;
import org.eclipse.slm.aas.clients.core.profile.ActiveProfiles;
import org.eclipse.slm.aas.clients.core.serialization.SerializationFormat;
import org.eclipse.slm.aas.clients.core.valueonly.ValueOnly;
import org.eclipse.slm.aas.clients.core.version.ApiVersion;
import org.eclipse.slm.aas.clients.submodelservice.SubmodelElementNotFoundException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import java.nio.charset.StandardCharsets;
import java.util.List;

import static com.github.tomakehurst.wiremock.client.WireMock.*;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.eclipse.slm.aas.clients.shellservice.Shells.*;

class AasServiceClientRequestTest {

    @RegisterExtension
    static WireMockExtension wm = WireMockExtension.newInstance().options(wireMockConfig().dynamicPort()).build();

    private AasServiceClient client;

    @BeforeEach
    void setUp() {
        client = AasServiceClient.builder(wm.baseUrl()).auth(new BearerTokenAuthRequestInterceptor("t0k")).build();
    }

    @Test
    void getsAndReplacesShell() {
        wm.stubFor(get("/aas").willReturn(okJson(shellJson(SHELL_ID, "shell"))));
        wm.stubFor(put("/aas").willReturn(noContent()));

        var shell = client.getAssetAdministrationShell();
        client.putAssetAdministrationShell(shell(SHELL_ID, "renamed"));

        assertThat(shell.getId()).isEqualTo(SHELL_ID);
        assertThat(shell.getSubmodels()).singleElement()
                .satisfies(r -> assertThat(r.getKeys().get(0).getValue()).isEqualTo(SUBMODEL_ID));
        wm.verify(getRequestedFor(urlEqualTo("/aas")).withHeader("Authorization", equalTo("Bearer t0k")));
        wm.verify(putRequestedFor(urlEqualTo("/aas"))
                .withRequestBody(matchingJsonPath("$.idShort", equalTo("renamed")))
                .withRequestBody(matchingJsonPath("$.assetInformation.assetKind", equalTo("Instance"))));
    }

    @Test
    void shellReference() {
        wm.stubFor(get("/aas/$reference").willReturn(okJson("""
                {"type":"ModelReference","keys":[{"type":"AssetAdministrationShell","value":"urn:x:aas:1"}]}""")));

        assertThat(client.getAssetAdministrationShellReference().getKeys().get(0).getValue()).isEqualTo(SHELL_ID);
    }

    @Test
    void assetInformation() {
        wm.stubFor(get("/aas/asset-information").willReturn(okJson(
                "{\"assetKind\":\"Type\",\"globalAssetId\":\"urn:x:asset:2\"}")));
        wm.stubFor(put("/aas/asset-information").willReturn(noContent()));

        var info = client.getAssetInformation();
        client.putAssetInformation(new DefaultAssetInformation.Builder().assetKind(AssetKind.INSTANCE)
                .globalAssetId("urn:x:asset:3").build());

        assertThat(info.getAssetKind()).isEqualTo(AssetKind.TYPE);
        wm.verify(putRequestedFor(urlEqualTo("/aas/asset-information"))
                .withRequestBody(matchingJsonPath("$.globalAssetId", equalTo("urn:x:asset:3"))));
    }

    @Test
    void thumbnailUploadDownloadAndDelete() {
        wm.stubFor(put("/aas/asset-information/thumbnail").willReturn(noContent()));
        wm.stubFor(get("/aas/asset-information/thumbnail").willReturn(aResponse().withStatus(200)
                .withHeader("Content-Type", "image/png").withBody(new byte[] {(byte) 0x89, 'P'})));
        wm.stubFor(delete("/aas/asset-information/thumbnail").willReturn(ok()));

        client.putThumbnail(Attachment.of(new byte[] {(byte) 0x89, 'P'}, "image/png", "logo.png"));
        var thumbnail = client.getThumbnail();
        client.deleteThumbnail();

        assertThat(thumbnail.content()).containsExactly(0x89, 'P');
        assertThat(thumbnail.contentType()).isEqualTo("image/png");
        assertThat(thumbnail.fileName()).isEmpty();
        wm.verify(putRequestedFor(urlEqualTo("/aas/asset-information/thumbnail"))
                .withHeader("Content-Type", containing("multipart/form-data"))
                .withRequestBodyPart(aMultipart().withName("fileName").withBody(equalTo("logo.png")).build())
                .withRequestBodyPart(aMultipart().withName("file")
                        .withHeader("Content-Type", equalTo("image/png")).build()));
        wm.verify(getRequestedFor(urlEqualTo("/aas/asset-information/thumbnail")).withHeader("Accept", equalTo("*/*")));
        wm.verify(deleteRequestedFor(urlEqualTo("/aas/asset-information/thumbnail")));
    }

    @Test
    void missingThumbnail() {
        wm.stubFor(get("/aas/asset-information/thumbnail").willReturn(notFound()));

        assertThat(client.findThumbnail()).isEmpty();
        assertThatThrownBy(() -> client.getThumbnail()).isInstanceOf(NotFoundException.class);
        assertThatThrownBy(() -> client.putThumbnail(Attachment.of(new byte[] {1}, "image/png", null)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void submodelReferencesArePagedAndStreamed() {
        wm.stubFor(get(urlPathEqualTo("/aas/submodel-refs")).withQueryParam("cursor", absent()).willReturn(okJson(
                "{\"paging_metadata\":{\"cursor\":\"c1\"},\"result\":[" + submodelReferenceJson("urn:a") + "]}")));
        wm.stubFor(get(urlPathEqualTo("/aas/submodel-refs")).withQueryParam("cursor", equalTo("c1")).willReturn(okJson(
                "{\"paging_metadata\":{},\"result\":[" + submodelReferenceJson("urn:b") + "]}")));

        var page = client.getAllSubmodelReferences(PageRequest.of(1));

        assertThat(page.items()).singleElement()
                .satisfies(r -> assertThat(r.getKeys().get(0).getValue()).isEqualTo("urn:a"));
        assertThat(page.nextCursor()).contains("c1");
        assertThat(client.streamAllSubmodelReferences(1).map(r -> r.getKeys().get(0).getValue()))
                .containsExactly("urn:a", "urn:b");
        wm.verify(getRequestedFor(urlEqualTo("/aas/submodel-refs?limit=1")));
        wm.verify(getRequestedFor(urlEqualTo("/aas/submodel-refs?limit=1&cursor=c1")));
    }

    @Test
    void addAndRemoveSubmodelReferences() {
        wm.stubFor(post("/aas/submodel-refs").willReturn(aResponse().withStatus(201)
                .withHeader("Content-Type", "application/json").withBody(submodelReferenceJson(SUBMODEL_ID))));
        wm.stubFor(delete("/aas/submodel-refs/" + SUBMODEL_ID_B64).willReturn(noContent()));
        wm.stubFor(delete("/aas/submodels/" + SUBMODEL_ID_B64).willReturn(noContent()));

        var stored = client.postSubmodelReference(submodelReference(SUBMODEL_ID));
        client.deleteSubmodelReference(SUBMODEL_ID);
        client.deleteSubmodel(SUBMODEL_ID);

        assertThat(stored.getKeys().get(0).getValue()).isEqualTo(SUBMODEL_ID);
        wm.verify(postRequestedFor(urlEqualTo("/aas/submodel-refs"))
                .withRequestBody(matchingJsonPath("$.keys[0].value", equalTo(SUBMODEL_ID))));
        wm.verify(deleteRequestedFor(urlEqualTo("/aas/submodel-refs/" + SUBMODEL_ID_B64)));
        wm.verify(deleteRequestedFor(urlEqualTo("/aas/submodels/" + SUBMODEL_ID_B64)));

        // BaSyx answers a duplicate reference with 409 and an empty body
        wm.stubFor(post("/aas/submodel-refs").willReturn(aResponse().withStatus(409)));
        assertThatThrownBy(() -> client.postSubmodelReference(submodelReference(SUBMODEL_ID)))
                .isInstanceOf(ConflictException.class);
        assertThatThrownBy(() -> client.deleteSubmodelReference(" ")).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void submodelClientIsBoundBelowTheShell() {
        wm.stubFor(get(urlPathEqualTo("/aas/submodels/" + SUBMODEL_ID_B64 + "/submodel-elements/Coll.Temp/$value"))
                .willReturn(okJson("21")));
        wm.stubFor(put("/aas/submodels/" + SUBMODEL_ID_B64 + "/submodel-elements/Coll.Temp").willReturn(noContent()));
        wm.stubFor(get(urlPathEqualTo("/aas/submodels/" + SUBMODEL_ID_B64 + "/submodel-elements/Nope"))
                .willReturn(notFound()));

        var submodel = client.submodel(SUBMODEL_ID);
        Property temp = new DefaultProperty.Builder().idShort("Temp").value("22").build();

        assertThat(submodel.submodelUrl()).isEqualTo(wm.baseUrl() + "/aas/submodels/" + SUBMODEL_ID_B64);
        assertThat(submodel.getSubmodelElementValue("Coll.Temp").root().asInt()).isEqualTo(21);
        submodel.putSubmodelElement("Coll.Temp", temp);
        assertThatThrownBy(() -> submodel.getSubmodelElement("Nope"))
                .isInstanceOf(SubmodelElementNotFoundException.class);
        assertThat(submodel.config().auth()).isSameAs(client.config().auth());
        wm.verify(putRequestedFor(urlEqualTo("/aas/submodels/" + SUBMODEL_ID_B64 + "/submodel-elements/Coll.Temp"))
                .withHeader("Authorization", equalTo("Bearer t0k")));
    }

    @Test
    void repositoryBoundShellNestsSubmodelsBelowItsPath() {
        var config = new AasClientConfig(wm.baseUrl() + "/api", null, false, null, null, null, null);
        var shell = AasServiceClient.boundTo(config, "/shells/dXJuOng6YWFzOjE", ActiveProfiles.unrestricted(ApiVersion.V3_1));
        wm.stubFor(get("/api/shells/dXJuOng6YWFzOjE").willReturn(okJson(shellJson(SHELL_ID, "shell"))));
        wm.stubFor(patch(urlEqualTo("/api/shells/dXJuOng6YWFzOjE/submodels/" + SUBMODEL_ID_B64 + "/$value"))
                .willReturn(noContent()));

        assertThat(shell.getAssetAdministrationShell().getId()).isEqualTo(SHELL_ID);
        shell.submodel(SUBMODEL_ID).patchSubmodelValue(ValueOnly.parse("{\"Temp\":1}"));

        assertThat(shell.shellUrl()).isEqualTo(wm.baseUrl() + "/api/shells/dXJuOng6YWFzOjE");
        assertThat(shell.submodel(SUBMODEL_ID).apiVersion()).isEqualTo(ApiVersion.V3_1);
        wm.verify(patchRequestedFor(urlEqualTo("/api/shells/dXJuOng6YWFzOjE/submodels/" + SUBMODEL_ID_B64 + "/$value")));
    }

    @Test
    void serializationGoesToTheServiceRoot() {
        wm.stubFor(get(urlPathEqualTo("/serialization")).willReturn(aResponse().withStatus(200)
                .withHeader("Content-Type", "application/xml").withBody("<environment/>")));

        var xml = client.generateSerialization(List.of(SHELL_ID), List.of(), true, SerializationFormat.XML);

        assertThat(xml.content()).asString(StandardCharsets.UTF_8).isEqualTo("<environment/>");
        wm.verify(getRequestedFor(urlEqualTo("/serialization?aasIds=dXJuOng6YWFzOjE&includeConceptDescriptions=true"))
                .withHeader("Accept", equalTo("application/xml")));
    }
}
```

- [ ] **Step 2: Run the test to verify it fails**

Run: `mvn -pl aas.clients.shell-service -am test -Dtest='AasServiceClientRequestTest' -Dsurefire.failIfNoSpecifiedTests=false -Dgpg.skip=true 2>&1 | grep -E 'Tests run:|FAIL|ERROR|BUILD' | tail -15`
Expected: `COMPILATION ERROR` — `cannot find symbol … class AasServiceClient`.

- [ ] **Step 3: Implement the Feign binding and the client**

`AasServiceApi.java`:

```java
package org.eclipse.slm.aas.clients.shellservice;

import feign.Headers;
import feign.Param;
import feign.RequestLine;
import feign.form.FormData;
import org.eclipse.digitaltwin.aas4j.v3.model.AssetAdministrationShell;
import org.eclipse.digitaltwin.aas4j.v3.model.AssetInformation;
import org.eclipse.digitaltwin.aas4j.v3.model.Reference;
import org.eclipse.slm.aas.clients.core.attachment.Attachment;
import org.eclipse.slm.aas.clients.core.paging.PagedResultDto;

/**
 * Raw HTTP binding of the AAS Service API, relative to the URL of the shell itself ({@code {service}/aas} or
 * {@code {repository}/shells/{id}}). Submodel identifiers are already Base64URL-encoded. Unset query parameters
 * ({@code null}) are not sent. Use {@link AasServiceClient}.
 */
interface AasServiceApi {

    @RequestLine("GET")
    AssetAdministrationShell getAssetAdministrationShell();

    @RequestLine("PUT")
    void putAssetAdministrationShell(AssetAdministrationShell shell);

    @RequestLine("GET /$reference")
    Reference getAssetAdministrationShellReference();

    @RequestLine("GET /asset-information")
    AssetInformation getAssetInformation();

    @RequestLine("PUT /asset-information")
    void putAssetInformation(AssetInformation assetInformation);

    @RequestLine("GET /asset-information/thumbnail")
    @Headers("Accept: */*")
    Attachment getThumbnail();

    @RequestLine("PUT /asset-information/thumbnail")
    @Headers("Content-Type: multipart/form-data")
    void putThumbnail(@Param("fileName") String fileName, @Param("file") FormData file);

    @RequestLine("DELETE /asset-information/thumbnail")
    void deleteThumbnail();

    @RequestLine("GET /submodel-refs?limit={limit}&cursor={cursor}")
    PagedResultDto<Reference> getAllSubmodelReferences(@Param("limit") Integer limit, @Param("cursor") String cursor);

    @RequestLine("POST /submodel-refs")
    Reference postSubmodelReference(Reference reference);

    @RequestLine("DELETE /submodel-refs/{submodelId}")
    void deleteSubmodelReference(@Param("submodelId") String encodedSubmodelId);

    @RequestLine("DELETE /submodels/{submodelId}")
    void deleteSubmodel(@Param("submodelId") String encodedSubmodelId);
}
```

`AasServiceClient.java`:

```java
package org.eclipse.slm.aas.clients.shellservice;

import org.eclipse.digitaltwin.aas4j.v3.model.AssetAdministrationShell;
import org.eclipse.digitaltwin.aas4j.v3.model.AssetInformation;
import org.eclipse.digitaltwin.aas4j.v3.model.Reference;
import org.eclipse.slm.aas.clients.core.attachment.Attachment;
import org.eclipse.slm.aas.clients.core.client.AbstractAasClient;
import org.eclipse.slm.aas.clients.core.client.AbstractAasClientBuilder;
import org.eclipse.slm.aas.clients.core.error.AasClientException;
import org.eclipse.slm.aas.clients.core.error.NotFoundException;
import org.eclipse.slm.aas.clients.core.http.AasClientConfig;
import org.eclipse.slm.aas.clients.core.http.AasFeignClientFactory;
import org.eclipse.slm.aas.clients.core.http.AttachmentCodec;
import org.eclipse.slm.aas.clients.core.http.FeignOptions;
import org.eclipse.slm.aas.clients.core.http.IdEncoder;
import org.eclipse.slm.aas.clients.core.paging.Page;
import org.eclipse.slm.aas.clients.core.paging.PageRequest;
import org.eclipse.slm.aas.clients.core.paging.Pages;
import org.eclipse.slm.aas.clients.core.profile.ActiveProfiles;
import org.eclipse.slm.aas.clients.core.profile.OperationNotSupportedByProfileException;
import org.eclipse.slm.aas.clients.core.serialization.SerializationApi;
import org.eclipse.slm.aas.clients.core.serialization.SerializationFormat;
import org.eclipse.slm.aas.clients.submodelservice.SubmodelServiceClient;

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Stream;

import static org.eclipse.slm.aas.clients.shellservice.AasServiceOperation.*;

/**
 * Client for the Asset Administration Shell Service API (V3.0 - V3.2, profiles SSP-001 Full and SSP-002 Read).
 *
 * <p>A client is bound to one shell. {@link #builder(String)} creates one for a standalone AAS Service, whose shell
 * lives at {@code {serviceUrl}/aas}. An AAS repository client creates clients bound to {@code /shells/{id}} with
 * {@link #boundTo(AasClientConfig, String, ActiveProfiles)}. The submodels of the shell are reached through
 * {@link #submodel(String)}, which returns a {@link SubmodelServiceClient} bound to
 * {@code {shell}/submodels/{id}}, so the whole Submodel Service API is available there without duplicating it.
 *
 * <p>Every operation first checks that the active profile supports it and throws
 * {@link OperationNotSupportedByProfileException} without sending a request otherwise. HTTP errors are mapped to
 * subclasses of {@link AasClientException}. Instances are thread-safe.
 *
 * <pre>{@code
 * var shell = AasServiceClient.builder("http://localhost:8081").detectProfile().build();
 * AssetInformation info = shell.getAssetInformation();
 * ValueOnly value = shell.submodel("urn:example:sm:1").getSubmodelElementValue("Temperature");
 * }</pre>
 */
public class AasServiceClient extends AbstractAasClient {

    /** Path of the shell in a standalone AAS Service. */
    public static final String STANDALONE_SHELL_PATH = "/aas";

    private final String shellPath;
    private final AasServiceApi api;
    private final SerializationApi serializationApi;

    AasServiceClient(AasClientConfig config) {
        super(config, List.of(AasServiceProfile.values()));
        this.shellPath = STANDALONE_SHELL_PATH;
        this.api = createApi(config, shellPath);
        this.serializationApi = AasFeignClientFactory.create(SerializationApi.class, config);
    }

    private AasServiceClient(AasClientConfig config, String shellPath, ActiveProfiles activeProfiles) {
        super(config, activeProfiles);
        this.shellPath = validatePath(shellPath);
        this.api = createApi(config, this.shellPath);
        this.serializationApi = AasFeignClientFactory.create(SerializationApi.class, config);
    }

    private static AasServiceApi createApi(AasClientConfig config, String shellPath) {
        return AasFeignClientFactory.create(AasServiceApi.class, config.withBaseUrl(config.baseUrl() + shellPath),
                FeignOptions.defaults().withEncoder(AttachmentCodec.multipartEncoder()));
    }

    private static String validatePath(String shellPath) {
        Objects.requireNonNull(shellPath, "shellPath");
        if (!shellPath.startsWith("/") || shellPath.endsWith("/") || shellPath.contains("?")) {
            throw new IllegalArgumentException("shellPath must start with '/', not end with '/' and have no query: "
                    + shellPath);
        }
        return shellPath;
    }

    /**
     * Starts building a client for a standalone AAS Service.
     *
     * @param serviceUrl root URL of the service, including an optional path prefix such as
     *                   {@code http://host:8081/api/v3.0}; the shell is at {@code {serviceUrl}/aas}
     * @return a new builder
     */
    public static Builder builder(String serviceUrl) {
        return new Builder(serviceUrl);
    }

    /**
     * Creates a client for the AAS Service API that a repository exposes under {@code /shells/{id}}. No request
     * is sent: the profiles are given, not resolved.
     *
     * <p><b>Internal:</b> used by client implementations; not part of the public API and may change without notice.
     *
     * @param rootConfig     configuration whose base URL is the root of the service that exposes the superpath
     * @param shellPath      path of the shell below the root, with a Base64URL-encoded identifier, e.g.
     *                       {@code /shells/dXJuOng}
     * @param activeProfiles the AAS Service profiles the client checks its operations against
     * @return the bound client
     */
    public static AasServiceClient boundTo(AasClientConfig rootConfig, String shellPath,
                                           ActiveProfiles activeProfiles) {
        return new AasServiceClient(Objects.requireNonNull(rootConfig, "rootConfig"), shellPath, activeProfiles);
    }

    /** URL of the shell this client is bound to, e.g. {@code http://host/aas}. */
    public String shellUrl() {
        return baseUrl() + shellPath;
    }

    // --- Shell ------------------------------------------------------------------------------------

    /**
     * Returns the shell. Requires SSP-001 or SSP-002.
     *
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on HTTP or transport errors
     */
    public AssetAdministrationShell getAssetAdministrationShell() {
        require(GET_ASSET_ADMINISTRATION_SHELL);
        return api.getAssetAdministrationShell();
    }

    /**
     * Replaces the shell. Requires SSP-001.
     *
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on HTTP or transport errors
     */
    public void putAssetAdministrationShell(AssetAdministrationShell shell) {
        Objects.requireNonNull(shell, "shell");
        require(PUT_ASSET_ADMINISTRATION_SHELL);
        api.putAssetAdministrationShell(shell);
    }

    /**
     * Returns a model reference to the shell. Requires SSP-001 or SSP-002.
     *
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on HTTP or transport errors
     */
    public Reference getAssetAdministrationShellReference() {
        require(GET_ASSET_ADMINISTRATION_SHELL_REFERENCE);
        return api.getAssetAdministrationShellReference();
    }

    // --- Asset information ------------------------------------------------------------------------

    /**
     * Returns the asset information. Requires SSP-001 or SSP-002.
     *
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on HTTP or transport errors
     */
    public AssetInformation getAssetInformation() {
        require(GET_ASSET_INFORMATION);
        return api.getAssetInformation();
    }

    /**
     * Replaces the asset information. Requires SSP-001.
     *
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on HTTP or transport errors
     */
    public void putAssetInformation(AssetInformation assetInformation) {
        Objects.requireNonNull(assetInformation, "assetInformation");
        require(PUT_ASSET_INFORMATION);
        api.putAssetInformation(assetInformation);
    }

    /**
     * Downloads the thumbnail. The content is held in memory. Requires SSP-001 or SSP-002.
     *
     * @throws NotFoundException                       if the shell has no thumbnail
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on other HTTP or transport errors
     */
    public Attachment getThumbnail() {
        require(GET_THUMBNAIL);
        return api.getThumbnail();
    }

    /**
     * Downloads the thumbnail, or returns an empty result if there is none (404). Requires SSP-001 or SSP-002.
     *
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on other HTTP or transport errors
     */
    public Optional<Attachment> findThumbnail() {
        try {
            return Optional.of(getThumbnail());
        } catch (NotFoundException e) {
            return Optional.empty();
        }
    }

    /**
     * Uploads the thumbnail as {@code multipart/form-data} (fields {@code fileName} and {@code file}). Requires
     * SSP-001.
     *
     * @param thumbnail content, content type and file name; the file name is required
     * @throws IllegalArgumentException                if the attachment has no file name
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on HTTP or transport errors
     */
    public void putThumbnail(Attachment thumbnail) {
        var file = AttachmentCodec.toFormData(Objects.requireNonNull(thumbnail, "thumbnail"));
        require(PUT_THUMBNAIL);
        api.putThumbnail(file.getFileName(), file);
    }

    /**
     * Deletes the thumbnail. Requires SSP-001.
     *
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on HTTP or transport errors
     */
    public void deleteThumbnail() {
        require(DELETE_THUMBNAIL);
        api.deleteThumbnail();
    }

    // --- Submodel references ----------------------------------------------------------------------

    /**
     * Returns one page of the shell's submodel references. Requires SSP-001 or SSP-002.
     *
     * @param pageRequest page size and cursor; use {@link PageRequest#unpaged()} for server defaults
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on HTTP or transport errors
     */
    public Page<Reference> getAllSubmodelReferences(PageRequest pageRequest) {
        Objects.requireNonNull(pageRequest, "pageRequest");
        require(GET_ALL_SUBMODEL_REFERENCES);
        return api.getAllSubmodelReferences(pageRequest.limit(), pageRequest.cursor()).toPage();
    }

    /**
     * Lazily streams all submodel references using the server's default page size. Requires SSP-001 or SSP-002.
     *
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     */
    public Stream<Reference> streamAllSubmodelReferences() {
        require(GET_ALL_SUBMODEL_REFERENCES);
        return Pages.streamAll(PageRequest.unpaged(), this::getAllSubmodelReferences);
    }

    /**
     * Lazily streams all submodel references, {@code pageSize} per request. Requires SSP-001 or SSP-002.
     *
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     */
    public Stream<Reference> streamAllSubmodelReferences(int pageSize) {
        var first = PageRequest.of(pageSize);
        require(GET_ALL_SUBMODEL_REFERENCES);
        return Pages.streamAll(first, this::getAllSubmodelReferences);
    }

    /**
     * Adds a submodel reference. Requires SSP-001.
     *
     * @return the reference as stored by the server
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on HTTP or transport errors ({@code ConflictException} if
     *                                                 the reference exists)
     */
    public Reference postSubmodelReference(Reference reference) {
        Objects.requireNonNull(reference, "reference");
        require(POST_SUBMODEL_REFERENCE);
        return api.postSubmodelReference(reference);
    }

    /**
     * Removes the reference to the submodel with this identifier; the submodel itself is kept. Requires SSP-001.
     *
     * @param submodelId identifier of the submodel (not encoded)
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on HTTP or transport errors
     */
    public void deleteSubmodelReference(String submodelId) {
        var encoded = IdEncoder.encode(checkId(submodelId));
        require(DELETE_SUBMODEL_REFERENCE);
        api.deleteSubmodelReference(encoded);
    }

    // --- Submodels --------------------------------------------------------------------------------

    /**
     * Returns a client for the Submodel Service API of one submodel of this shell, at
     * {@code {shell}/submodels/{Base64URL(submodelId)}}. No request is sent. The returned client shares this
     * client's configuration and checks its operations against the Submodel Service profile that belongs to the
     * active AAS Service profile ({@link AasServiceProfile#submodelProfile()}); an unrestricted client returns an
     * unrestricted one.
     *
     * @param submodelId identifier of the submodel (not encoded)
     * @return the bound Submodel Service client
     */
    public SubmodelServiceClient submodel(String submodelId) {
        var encoded = IdEncoder.encode(checkId(submodelId));
        return SubmodelServiceClient.boundTo(config(), shellPath + "/submodels/" + encoded, submodelProfiles());
    }

    private ActiveProfiles submodelProfiles() {
        var active = activeProfiles();
        if (active.isUnrestricted()) {
            return ActiveProfiles.unrestricted(active.apiVersion());
        }
        return ActiveProfiles.of(active.apiVersion(), active.profiles().stream()
                .map(p -> ((AasServiceProfile) p).submodelProfile())
                .toList());
    }

    /**
     * Deletes the submodel with this identifier and its reference from the shell. Requires SSP-001.
     *
     * @param submodelId identifier of the submodel (not encoded)
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on HTTP or transport errors
     */
    public void deleteSubmodel(String submodelId) {
        var encoded = IdEncoder.encode(checkId(submodelId));
        require(DELETE_SUBMODEL_BY_ID);
        api.deleteSubmodel(encoded);
    }

    // --- Serialization ----------------------------------------------------------------------------

    /**
     * Generates a serialization ({@code GET /serialization} at the service root) of the given shells and
     * submodels. Requires SSP-001 or SSP-002.
     *
     * @param aasIds                     shell identifiers (not encoded); may be empty
     * @param submodelIds                submodel identifiers (not encoded); may be empty
     * @param includeConceptDescriptions whether to include the concept descriptions
     * @param format                     JSON, XML or AASX; selects the {@code Accept} header for the API version
     * @return the serialization with the server's content type
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on HTTP or transport errors
     */
    public Attachment generateSerialization(List<String> aasIds, List<String> submodelIds,
                                            boolean includeConceptDescriptions, SerializationFormat format) {
        var encodedAasIds = encodeAll(Objects.requireNonNull(aasIds, "aasIds"));
        var encodedSubmodelIds = encodeAll(Objects.requireNonNull(submodelIds, "submodelIds"));
        Objects.requireNonNull(format, "format");
        require(GENERATE_SERIALIZATION_BY_IDS);
        return serializationApi.generateSerialization(encodedAasIds, encodedSubmodelIds, includeConceptDescriptions,
                format.mediaType(apiVersion()));
    }

    private static List<String> encodeAll(List<String> ids) {
        return ids.isEmpty() ? null : ids.stream().map(IdEncoder::encode).toList();
    }

    private static String checkId(String id) {
        Objects.requireNonNull(id, "submodelId");
        if (id.isBlank()) {
            throw new IllegalArgumentException("submodelId must not be blank");
        }
        return id;
    }

    // --- Builder ----------------------------------------------------------------------------------

    /**
     * Builder for {@link AasServiceClient}. Configure the profile, API version, authentication and HTTP options
     * through the inherited methods, then call {@link #build()}.
     */
    public static final class Builder extends AbstractAasClientBuilder<AasServiceProfile, Builder, AasServiceClient> {

        private Builder(String serviceUrl) {
            super(serviceUrl);
        }

        @Override
        protected Builder self() {
            return this;
        }

        /** Creates the client; with {@code detectProfile()} configured, this queries {@code /description}. */
        @Override
        public AasServiceClient build() {
            return new AasServiceClient(config());
        }
    }
}
```

- [ ] **Step 4: Run the tests to verify they pass**

Run: `mvn -pl aas.clients.shell-service -am test -Dtest='AasServiceClientRequestTest,AasServiceProfileTest' -Dsurefire.failIfNoSpecifiedTests=false -Dgpg.skip=true 2>&1 | grep -E 'Tests run:|FAIL|ERROR|BUILD' | tail -15`
Expected: `AasServiceClientRequestTest` 10, `AasServiceProfileTest` 4 pass; `BUILD SUCCESS`.

- [ ] **Step 5: Commit**

```bash
git add aas.clients.shell-service/src/main/java/org/eclipse/slm/aas/clients/shellservice/AasServiceApi.java \
        aas.clients.shell-service/src/main/java/org/eclipse/slm/aas/clients/shellservice/AasServiceClient.java \
        aas.clients.shell-service/src/test/java/org/eclipse/slm/aas/clients/shellservice/Shells.java \
        aas.clients.shell-service/src/test/java/org/eclipse/slm/aas/clients/shellservice/AasServiceClientRequestTest.java
git commit -m "feat(clients-shell-service): Add AAS service client with nested submodel clients"
```

---

### Task 11: Shell service profile enforcement and Spring factory

**Files:**
- Create: `aas.clients.shell-service/src/main/java/org/eclipse/slm/aas/clients/shellservice/AasServiceClientFactory.java`
- Test: `aas.clients.shell-service/src/test/java/org/eclipse/slm/aas/clients/shellservice/AasServiceClientProfileTest.java`
- Test: `aas.clients.shell-service/src/test/java/org/eclipse/slm/aas/clients/shellservice/AasServiceClientFactoryTest.java`
- Test: `aas.clients.shell-service/src/test/java/org/eclipse/slm/aas/clients/shellservice/AasServiceClientFactorySpringTest.java`

- [ ] **Step 1: Write the tests**

`AasServiceClientProfileTest.java` (pins enforcement on the shell and on nested submodel clients, and the profile mapping after detection):

```java
package org.eclipse.slm.aas.clients.shellservice;

import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import org.eclipse.slm.aas.clients.core.attachment.Attachment;
import org.eclipse.slm.aas.clients.core.profile.OperationNotSupportedByProfileException;
import org.eclipse.slm.aas.clients.core.valueonly.ValueOnly;
import org.eclipse.slm.aas.clients.core.version.ApiVersion;
import org.eclipse.slm.aas.clients.submodelservice.SubmodelServiceOperation;
import org.eclipse.slm.aas.clients.submodelservice.SubmodelServiceProfile;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import static com.github.tomakehurst.wiremock.client.WireMock.*;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.eclipse.slm.aas.clients.shellservice.Shells.*;

class AasServiceClientProfileTest {

    @RegisterExtension
    static WireMockExtension wm = WireMockExtension.newInstance().options(wireMockConfig().dynamicPort()).build();

    @Test
    void readProfileRejectsWritesOnShellAndNestedSubmodels() {
        var client = AasServiceClient.builder(wm.baseUrl()).profile(AasServiceProfile.SSP_002_V3_1).build();
        var submodel = client.submodel(SUBMODEL_ID);

        assertThatThrownBy(() -> client.putAssetAdministrationShell(shell(SHELL_ID, "s")))
                .isInstanceOf(OperationNotSupportedByProfileException.class);
        assertThatThrownBy(() -> client.putThumbnail(Attachment.of(new byte[0], null, "a.png")))
                .isInstanceOf(OperationNotSupportedByProfileException.class);
        assertThatThrownBy(() -> client.postSubmodelReference(submodelReference(SUBMODEL_ID)))
                .isInstanceOf(OperationNotSupportedByProfileException.class);
        assertThatThrownBy(() -> client.deleteSubmodel(SUBMODEL_ID))
                .isInstanceOf(OperationNotSupportedByProfileException.class);
        assertThatThrownBy(() -> submodel.patchSubmodelValue(ValueOnly.parse("{}")))
                .isInstanceOf(OperationNotSupportedByProfileException.class);
        assertThat(submodel.activeProfiles().profiles()).containsExactly(SubmodelServiceProfile.SSP_002_V3_1);
        assertThat(submodel.supports(SubmodelServiceOperation.GET_SUBMODEL_ELEMENT_BY_PATH_VALUE)).isTrue();
        wm.verify(0, anyRequestedFor(anyUrl()));
    }

    @Test
    void detectsProfileAndPassesItToSubmodelClients() {
        wm.stubFor(get("/description").willReturn(okJson("""
                {"profiles":["https://admin-shell.io/aas/API/3/0/AssetAdministrationShellServiceSpecification/SSP-001"]}""")));

        var client = AasServiceClient.builder(wm.baseUrl()).detectProfile().build();

        assertThat(client.apiVersion()).isEqualTo(ApiVersion.V3_0);
        assertThat(client.activeProfiles().profiles()).containsExactly(AasServiceProfile.SSP_001_V3_0);
        assertThat(client.submodel(SUBMODEL_ID).activeProfiles().profiles())
                .containsExactly(SubmodelServiceProfile.SSP_001_V3_0);
        wm.verify(1, getRequestedFor(urlEqualTo("/description")));
    }

    @Test
    void unrestrictedShellGivesUnrestrictedSubmodelClients() {
        var client = AasServiceClient.builder(wm.baseUrl()).apiVersion(ApiVersion.V3_2).build();

        var submodel = client.submodel(SUBMODEL_ID);

        assertThat(submodel.activeProfiles().isUnrestricted()).isTrue();
        assertThat(submodel.apiVersion()).isEqualTo(ApiVersion.V3_2);
    }
}
```

`AasServiceClientFactoryTest.java`:

```java
package org.eclipse.slm.aas.clients.shellservice;

import org.eclipse.slm.aas.clients.core.auth.BearerTokenAuthRequestInterceptor;
import org.junit.jupiter.api.Test;
import org.springframework.cloud.client.DefaultServiceInstance;
import org.springframework.cloud.client.ServiceInstance;
import org.springframework.cloud.client.discovery.DiscoveryClient;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class AasServiceClientFactoryTest {

    @Test
    void usesConfiguredUrlWithoutDiscovery() {
        var client = new AasServiceClientFactory("http://configured:8081", (DiscoveryClient) null).getClient();

        assertThat(client.baseUrl()).isEqualTo("http://configured:8081");
        assertThat(client.shellUrl()).isEqualTo("http://configured:8081/aas");
    }

    @Test
    void usesDiscoveredInstanceAndAuth() {
        var discovery = mock(DiscoveryClient.class);
        when(discovery.getInstances(AasServiceClientFactory.DISCOVERY_SERVICE_ID)).thenReturn(List.<ServiceInstance>of(
                new DefaultServiceInstance("i1", "aas-service", "aas", 8081, false, Map.of("path", "api"))));
        var auth = new BearerTokenAuthRequestInterceptor("x");

        var client = new AasServiceClientFactory("http://configured", discovery).getClient(auth);

        assertThat(client.baseUrl()).isEqualTo("http://aas:8081/api");
        assertThat(client.config().auth()).isSameAs(auth);
    }

    @Test
    void builderAllowsFurtherConfiguration() {
        var client = new AasServiceClientFactory("http://configured", (DiscoveryClient) null)
                .clientBuilder()
                .profile(AasServiceProfile.SSP_002_V3_2)
                .build();

        assertThat(client.activeProfiles().profiles()).containsExactly(AasServiceProfile.SSP_002_V3_2);
    }
}
```

`AasServiceClientFactorySpringTest.java`:

```java
package org.eclipse.slm.aas.clients.shellservice;

import org.junit.jupiter.api.Test;
import org.springframework.cloud.client.DefaultServiceInstance;
import org.springframework.cloud.client.ServiceInstance;
import org.springframework.cloud.client.discovery.DiscoveryClient;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.core.env.MapPropertySource;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** Wires the factory with plain spring-context (no Boot, no Spring Cloud discovery). */
class AasServiceClientFactorySpringTest {

    @Test
    void factoryBeanUsesConfiguredUrlWithoutDiscoveryClientBean() {
        try (var context = new AnnotationConfigApplicationContext()) {
            context.getEnvironment().getPropertySources().addFirst(new MapPropertySource("test",
                    Map.of("aas.aas-service.url", "http://configured-aas:8081/api/v3.0")));
            context.register(AasServiceClientFactory.class);
            context.refresh();

            var client = context.getBean(AasServiceClientFactory.class).getClient();

            assertThat(client.baseUrl()).isEqualTo("http://configured-aas:8081/api/v3.0");
        }
    }

    @Test
    void factoryBeanResolvesUrlFromDiscoveryClientBean() {
        DiscoveryClient stub = new DiscoveryClient() {
            @Override
            public String description() {
                return "stub";
            }

            @Override
            public List<ServiceInstance> getInstances(String serviceId) {
                return AasServiceClientFactory.DISCOVERY_SERVICE_ID.equals(serviceId)
                        ? List.of(new DefaultServiceInstance("i1", serviceId, "aas.example", 1234, false, Map.of()))
                        : List.of();
            }

            @Override
            public List<String> getServices() {
                return List.of(AasServiceClientFactory.DISCOVERY_SERVICE_ID);
            }
        };
        try (var context = new AnnotationConfigApplicationContext()) {
            context.registerBean(DiscoveryClient.class, () -> stub);
            context.register(AasServiceClientFactory.class);
            context.refresh();

            var client = context.getBean(AasServiceClientFactory.class).getClient();

            assertThat(client.baseUrl()).isEqualTo("http://aas.example:1234");
        }
    }
}
```

- [ ] **Step 2: Run the tests to verify they fail**

Run: `mvn -pl aas.clients.shell-service -am test -Dtest='AasServiceClientProfileTest,AasServiceClientFactory*' -Dsurefire.failIfNoSpecifiedTests=false -Dgpg.skip=true 2>&1 | grep -E 'Tests run:|FAIL|ERROR|BUILD' | tail -15`
Expected: `COMPILATION ERROR` — `cannot find symbol … class AasServiceClientFactory`.

- [ ] **Step 3: Implement the factory**

```java
package org.eclipse.slm.aas.clients.shellservice;

import org.eclipse.slm.aas.clients.core.auth.AuthRequestInterceptor;
import org.eclipse.slm.aas.clients.core.spring.ServiceUrlResolver;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.cloud.client.discovery.DiscoveryClient;
import org.springframework.stereotype.Component;

/**
 * Spring entry point for one standalone AAS Service. The URL comes from the discovery service {@code aas-service}
 * (optional metadata {@code path}) or the property {@code aas.aas-service.url}. For shells whose URL is only known
 * at runtime (e.g. from a shell descriptor), use {@link AasServiceClient#builder(String)} directly.
 */
@Component
public class AasServiceClientFactory {

    public static final String DISCOVERY_SERVICE_ID = "aas-service";

    private final String configuredUrl;
    private final DiscoveryClient discoveryClient;

    @Autowired
    public AasServiceClientFactory(@Value("${aas.aas-service.url:}") String configuredUrl,
                                   ObjectProvider<DiscoveryClient> discoveryClient) {
        this(configuredUrl, discoveryClient.getIfAvailable());
    }

    public AasServiceClientFactory(String configuredUrl, DiscoveryClient discoveryClient) {
        this.configuredUrl = configuredUrl;
        this.discoveryClient = discoveryClient;
    }

    public AasServiceClient getClient() {
        return clientBuilder().build();
    }

    public AasServiceClient getClient(AuthRequestInterceptor auth) {
        return clientBuilder().auth(auth).build();
    }

    /** Builder with the resolved URL, for profile, timeout or version settings. */
    public AasServiceClient.Builder clientBuilder() {
        return AasServiceClient.builder(ServiceUrlResolver.resolve(configuredUrl, discoveryClient, DISCOVERY_SERVICE_ID));
    }
}
```

- [ ] **Step 4: Run the tests to verify they pass**

Run: `mvn -pl aas.clients.shell-service -am test -Dtest='AasServiceClientProfileTest,AasServiceClientFactory*' -Dsurefire.failIfNoSpecifiedTests=false -Dgpg.skip=true 2>&1 | grep -E 'Tests run:|FAIL|ERROR|BUILD' | tail -15`
Expected: `AasServiceClientProfileTest` 3, `AasServiceClientFactoryTest` 3, `AasServiceClientFactorySpringTest` 2 pass; `BUILD SUCCESS`.

- [ ] **Step 5: Commit**

```bash
git add aas.clients.shell-service/src/main/java/org/eclipse/slm/aas/clients/shellservice/AasServiceClientFactory.java \
        aas.clients.shell-service/src/test/java/org/eclipse/slm/aas/clients/shellservice/AasServiceClientProfileTest.java \
        aas.clients.shell-service/src/test/java/org/eclipse/slm/aas/clients/shellservice/AasServiceClientFactoryTest.java \
        aas.clients.shell-service/src/test/java/org/eclipse/slm/aas/clients/shellservice/AasServiceClientFactorySpringTest.java
git commit -m "feat(clients-shell-service): Add Spring client factory and pin profile enforcement"
```

---

### Task 12: Shell service integration test against the BaSyx AAS environment

**Files:**
- Test: `aas.clients.shell-service/src/test/java/org/eclipse/slm/aas/clients/shellservice/AasServiceClientIntegrationTest.java`

BaSyx has no standalone AAS Service image; the test uses a client bound to `/shells/{b64}` of the AAS environment. There is no `detectProfile()` test against BaSyx here, because the environment's `/description` lists only repository profiles (the WireMock detection test of Task 11 covers detection; spec §4 is adjusted in Task 13).

- [ ] **Step 1: Write the test**

```java
package org.eclipse.slm.aas.clients.shellservice;

import org.eclipse.digitaltwin.aas4j.v3.model.AssetKind;
import org.eclipse.digitaltwin.aas4j.v3.model.Reference;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultAssetInformation;
import org.eclipse.slm.aas.clients.core.attachment.Attachment;
import org.eclipse.slm.aas.clients.core.error.ConflictException;
import org.eclipse.slm.aas.clients.core.error.NotFoundException;
import org.eclipse.slm.aas.clients.core.http.AasClientConfig;
import org.eclipse.slm.aas.clients.core.http.IdEncoder;
import org.eclipse.slm.aas.clients.core.paging.PageRequest;
import org.eclipse.slm.aas.clients.core.profile.ActiveProfiles;
import org.eclipse.slm.aas.clients.core.version.ApiVersion;
import org.eclipse.slm.aas.testcontainers.AasEnvironmentTestContainer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.eclipse.slm.aas.clients.shellservice.Shells.submodelReference;

/**
 * AAS Service API under the {@code /shells/{id}} superpath of the BaSyx AAS environment (milestone-15), with a
 * client created by {@link AasServiceClient#boundTo}. BaSyx does not ship a standalone AAS Service, and it does
 * not implement the {@code /shells/{id}/submodels/{id}} superpath (404), so nested submodel access is covered by
 * the WireMock tests only.
 */
@Testcontainers
class AasServiceClientIntegrationTest {

    @Container
    static final AasEnvironmentTestContainer ENVIRONMENT = AasEnvironmentTestContainer.builder().build();

    private String shellId;
    private AasServiceClient client;

    @BeforeEach
    void createShell() throws Exception {
        shellId = "urn:it:aas:" + UUID.randomUUID();
        var response = HttpClient.newHttpClient().send(HttpRequest.newBuilder(
                        URI.create(ENVIRONMENT.getExternalUrl() + "/shells"))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString("""
                        {"modelType":"AssetAdministrationShell","id":"%s","idShort":"ItShell",
                         "assetInformation":{"assetKind":"Instance","globalAssetId":"urn:it:asset"}}"""
                        .formatted(shellId))).build(), HttpResponse.BodyHandlers.ofString());
        assertThat(response.statusCode()).as(response.body()).isEqualTo(201);
        client = AasServiceClient.boundTo(
                new AasClientConfig(ENVIRONMENT.getExternalUrl(), null, false, null, null, null, null),
                "/shells/" + IdEncoder.encode(shellId), ActiveProfiles.unrestricted(ApiVersion.V3_0));
    }

    @Test
    void readsAndReplacesShellAndAssetInformation() {
        var shell = client.getAssetAdministrationShell();
        shell.setIdShort("Renamed");

        client.putAssetAdministrationShell(shell);
        client.putAssetInformation(new DefaultAssetInformation.Builder().assetKind(AssetKind.TYPE)
                .globalAssetId("urn:it:asset:type").build());

        assertThat(client.getAssetAdministrationShell().getIdShort()).isEqualTo("Renamed");
        assertThat(client.getAssetInformation().getAssetKind()).isEqualTo(AssetKind.TYPE);
        // milestone-15 has no $reference route
        assertThatThrownBy(() -> client.getAssetAdministrationShellReference()).isInstanceOf(NotFoundException.class);
    }

    @Test
    void thumbnailRoundTrip() {
        var png = Attachment.of(new byte[] {(byte) 0x89, 'P', 'N', 'G'}, "image/png", "logo.png");

        assertThat(client.findThumbnail()).isEmpty();
        client.putThumbnail(png);
        var downloaded = client.getThumbnail();
        client.deleteThumbnail();

        assertThat(downloaded.content()).isEqualTo(png.content());
        assertThat(downloaded.contentType()).isEqualTo("image/png");
        assertThat(client.findThumbnail()).isEmpty();
    }

    @Test
    void submodelReferences() {
        client.postSubmodelReference(submodelReference("urn:it:sm:b"));
        client.postSubmodelReference(submodelReference("urn:it:sm:a"));
        assertThatThrownBy(() -> client.postSubmodelReference(submodelReference("urn:it:sm:a")))
                .isInstanceOf(ConflictException.class);

        var firstPage = client.getAllSubmodelReferences(PageRequest.of(1));
        assertThat(firstPage.items()).hasSize(1);
        assertThat(firstPage.nextCursor()).isPresent();
        assertThat(client.streamAllSubmodelReferences(1).map(AasServiceClientIntegrationTest::firstKey))
                .containsExactlyInAnyOrder("urn:it:sm:a", "urn:it:sm:b");

        client.deleteSubmodelReference("urn:it:sm:a");
        assertThat(client.streamAllSubmodelReferences().map(AasServiceClientIntegrationTest::firstKey))
                .containsExactly("urn:it:sm:b");
    }

    private static String firstKey(Reference reference) {
        return reference.getKeys().get(0).getValue();
    }
}
```

- [ ] **Step 2: Run the test**

Run: `mvn -pl aas.clients.shell-service -am test -Dtest='AasServiceClientIntegrationTest' -Dsurefire.failIfNoSpecifiedTests=false -Dgpg.skip=true 2>&1 | grep -E 'Tests run:|FAIL|ERROR|BUILD' | tail -15`
Expected: 3 tests pass; `BUILD SUCCESS` (needs Docker).

- [ ] **Step 3: Commit**

```bash
git add aas.clients.shell-service/src/test/java/org/eclipse/slm/aas/clients/shellservice/AasServiceClientIntegrationTest.java
git commit -m "test(clients-shell-service): Add integration test against the BaSyx AAS environment"
```

---

### Task 13: Update the spec and run the full build

**Files:**
- Modify: `docs/superpowers/specs/2026-12-03-aas-clients-redesign-design.md`

- [ ] **Step 1: Module structure and dependencies (section 2)**

In the module tree, replace the line

```
aas.clients.shell-service         → core
```

with

```
aas.clients.shell-service         → core, submodel-service
```

In the BOM paragraph, replace `` (`feign-core`, `feign-jackson`, and `feign-form` and `feign-hc5` once added) `` with `` (`feign-core`, `feign-jackson`, `feign-form`, `feign-hc5`) ``.

Replace the bullet that starts with `- Feign versions are pinned in the root` with:

```markdown
- Feign versions are pinned in the root `<dependencyManagement>` (`feign-core`, `feign-jackson`, `feign-slf4j`, `feign-hc5`, `feign-form` at `${feign.version}`), because the imported `spring-cloud-dependencies` manages an older Feign that would otherwise win in downstream modules. Modules declare Feign dependencies without a version.
```

In the bullet that starts with `- Dependencies of `core`:`, replace the text from the start of the bullet up to and including `… because Feign's default client rejects PATCH (see 3.7).` (keep the following sentence about `spring-security-oauth2-…`) with:

```markdown
- Dependencies of `core`: `feign-core`, `feign-jackson`, `feign-hc5` (Apache HttpClient 5, since phase 4, because Feign's default client rejects PATCH), `feign-form` (multipart, since phase 4), aas4j `dataformat-json`, `spring-context`, `spring-cloud-commons`, `slf4j-api`. **Not** `spring-cloud-starter-openfeign`, no BaSyx.
```

Replace the last bullet of section 2 (`- Repository clients reuse service clients: …`) with:

```markdown
- Repository and shell clients reuse service clients: the superpaths `/submodels/{id}/…` (Submodel Repository), `/aas/submodels/{id}/…` (AAS Service) and `/shells/{id}/submodels/{id}/…` (AAS Repository) *are* the Submodel Service API, and `/shells/{id}/…` is the AAS Service API. `SubmodelServiceClient.boundTo(rootConfig, submodelPath, activeProfiles)` and `AasServiceClient.boundTo(rootConfig, shellPath, activeProfiles)` create clients bound to such a path without sending a request; `AasServiceClient.submodel(id)` returns a bound `SubmodelServiceClient`. Therefore `shell-service` depends on `submodel-service` (decided in phase 4; see 3.11).
```

- [ ] **Step 2: Modifiers (section 3.6)**

Replace the bullet

```markdown
- `Modifiers` (immutable) holds `Level` (`CORE`, `DEEP`) and `Extent` (`WITH_BLOB_VALUE`, `WITHOUT_BLOB_VALUE`). Defaults follow the spec: `DEEP`, `WITHOUT_BLOB_VALUE`. Every get method has an overload that takes `Modifiers`.
```

with

```markdown
- `Modifiers` (record in `core.modifier`) holds `Level` (`DEEP`, `CORE`) and `Extent` (`WITH_BLOB_VALUE`, `WITHOUT_BLOB_VALUE`); a `null` component is not sent, so the server applies the spec defaults (`deep`, `withoutBlobValue`). `Modifiers.defaults()` sends nothing. Overloads that take `Modifiers` exist where the spec allows a choice: normal GETs, `$value` GETs and `$path` GETs (level only). Modifiers that have only one allowed value (`$reference`: `core`; `PUT`: `deep`; `PATCH`: `core`) are never sent, and `$metadata` takes none.
```

- [ ] **Step 3: Operations and attachments (section 3.8)**

Replace everything from the heading `### 3.8 Operations and attachments` up to (not including) the heading `### 3.9 Shared utilities in core` with:

```markdown
### 3.8 Operations and attachments

- `invokeOperation(idShortPath, OperationRequest)` → `OperationResult`: synchronous, with the aas4j types (`AasJson` writes `clientTimeoutDuration` as `xs:duration`, e.g. `"PT10S"`). `invokeOperationValueOnly(idShortPath, OperationRequestValueOnly)` → `OperationResultValueOnly` (core records in `core.operation`; `inputArguments`/`inoutputArguments`/`outputArguments` are `ValueOnly` objects keyed by idShort, see `ValueOnlyMapper.toValueOnly(List)`; `executionState` uses the core `ExecutionState`, unknown values → `UNKNOWN`).
- `invokeOperationAsync(…)` / `invokeOperationAsyncValueOnly(…)` return an `AsyncHandle` (see 3.7b). Status and results need the operation's path as well as the handle: `getOperationStatus(idShortPath, handle)` (`AsyncStatus`, redirects not followed), `getOperationResult(idShortPath, handle)`, `getOperationResultValueOnly(idShortPath, handle)`, and `awaitOperationResult[ValueOnly](idShortPath, handle, timeout, pollInterval)`, which delegate to `AsyncResponses.await`. Paths: `…/invoke`, `…/invoke/$value`, `…/invoke-async`, `…/invoke-async/$value`, `…/operation-status/{handleId}`, `…/operation-results/{handleId}[/$value]` (`invoke`, not `$invoke`; the AAS Service spec's spelling `invoke-asnyc` is a typo and is not used).
- `Attachment` (`core.attachment`, immutable) holds the content as `byte[]`, the content type (default `application/octet-stream`) and an optional file name. It is used for `…/attachment` of File elements, the shell thumbnail and `/serialization` results. Uploads are `multipart/form-data` with the parts `fileName` (required; the client throws `IllegalArgumentException` without it) and `file` (`feign-form`, `AttachmentCodec.multipartEncoder()`); downloads take the file name from `Content-Disposition` (`filename*` wins over `filename`). Content is buffered: Feign buffers request bodies anyway, and streamed downloads would need `doNotCloseAfterDecode` and caller-side closing. Streaming of large AASX packages is left to phase 6.
- `generateSerialization(aasIds, submodelIds, includeConceptDescriptions, SerializationFormat)` calls `GET /serialization` at the service root (`core.serialization.SerializationApi`); ids are Base64URL-encoded by the client and repeated per id; `SerializationFormat` selects `Accept` (`AASX` is `application/asset-administration-shell-package+xml` before V3.2 and `application/aas+zip` from V3.2).
- A 404 on any operation that addresses one element by `idShortPath` is a `SubmodelElementNotFoundException` (subclass of `NotFoundException`, with `getIdShortPath()`).
```

- [ ] **Step 4: Shared utilities (section 3.9)**

In the first paragraph of 3.9, replace `modifiers (phase 4)` with `modifiers`, `` `Attachment` (phase 4) `` with `` `Attachment`, operation DTOs, `SerializationApi`/`SerializationFormat`, `AasClientConfig.withBaseUrl` for bound clients `` and `optional trust-all SSL` with `Apache HttpClient 5 transport with optional trust-all SSL`.

In the paragraph that starts with `The default decoder (`AasDecoder`) hands`, replace the sentence that starts with `` `InputStream` results are buffered in memory`` up to the end of the paragraph with:

```markdown
An `Attachment` return type gets the body with its `Content-Type` and the file name from `Content-Disposition`. `InputStream` and `Attachment` results are buffered in memory, because Feign closes the response after decoding; endpoints that must stream large payloads (AASX) need their own decoder plus Feign's `doNotCloseAfterDecode`, to be added in phase 6 if needed.

**HTTP transport.** All Feign targets use `feign-hc5` (`ApacheHttp5Client`) with two shared, pooled HttpClient 5 instances (package-private `HttpClients`): a standard one (`useSystemProperties()`) and a trust-all one for `disableSslCertificateValidation` (trust-all `X509ExtendedTrustManager`, `NoopHostnameVerifier`, `HostnameVerificationPolicy.CLIENT`). Timeouts and `followRedirects` are applied per request from `Request.Options`; automatic retries, cookies and content compression are disabled. HttpClient 5 re-encodes query values, so `/` in a query value is sent as `%2F` (equivalent).
```

In the paragraph that starts with `**Internal classes.**`, replace `` `ValueOnlyJackson`. `` with `` `ValueOnlyJackson`, `AttachmentCodec`, `SerializationApi`, and the `boundTo` methods of the service clients. ``.

- [ ] **Step 5: New section 3.11**

Insert the following directly before the heading `## 4. Testing`:

```markdown
### 3.11 Service client specifics (phase 4)

- **Bound clients.** `SubmodelServiceClient.builder(serviceUrl)` targets `{serviceUrl}/submodel`; `AasServiceClient.builder(serviceUrl)` targets `{serviceUrl}/aas`. `boundTo(rootConfig, path, activeProfiles)` targets `{root}{path}` (path with Base64URL ids, starting with `/`, no trailing `/`, no query) and uses the given profiles without a `/description` request; `/description` and `/serialization` always go to the root. `submodelUrl()`/`shellUrl()` return the bound URL.
- **Shell → submodel nesting (decision).** The 36 operations below `/aas/submodels/{id}` are not duplicated on `AasServiceClient`; `submodel(id)` returns a bound `SubmodelServiceClient` that shares the configuration and checks against the Submodel Service profile of the same level (`AasServiceProfile.submodelProfile()`: SSP-001 → SSP-001, SSP-002 → SSP-002, same version; unrestricted → unrestricted). Rejected alternatives: duplicating the methods with an extra id parameter (36 methods, again in phase 5), and one Feign interface with a variable prefix (Feign cannot express multi-segment path parameters). Not modelled: the nested superpath's small modifier differences (element `PUT` without `level`, element `PATCH` with `deep|core`, element `$value` GET without `extent`). `DeleteSubmodelById` (`DELETE /aas/submodels/{id}`) is `AasServiceClient.deleteSubmodel(id)`.
- **Profiles.** Submodel Service SSP-001 Full (37 operations), SSP-002 Read (17: every GET except async status/results, plus `/serialization`), SSP-003 Value (`GET /submodel`, `GET /submodel/$value`, `invoke`, `invoke/$value`); AAS Service SSP-001 Full (13 operations including `/serialization` and `DELETE /aas/submodels/{id}`), SSP-002 Read (6 GETs including `/serialization`); the same sets in V3.0, V3.1 and V3.2. `GetSubmodelElementsValueResult.result` is an array up to V3.0.3 and an object from V3.0.4; the client reads both (`SubmodelElementsValuePage`).
- **SwaggerHub (checked for every version and profile entry of both services).** No entry is mislabeled (unlike some registry entries, see 3.10). Defects: Submodel Service `V3.0_SSP-002` is described as "Full profile" but contains the Read paths; `V3.0.2_SSP-001`/`V3.0.2_SSP-002` of the Submodel Service do not resolve (HTTP 422); the AAS Service spells `invoke-asnyc` in every version; V3.0 profile lists are a closed enum of old-style names, open from V3.0.2.
- **BaSyx milestone-15.** Standalone `submodel-service` image: `/description` → `{"profiles":[]}` (detection falls back), whole-submodel `PUT`/`PATCH`/`DELETE` → 405, `$reference`/`$path`/invoke → 404, no `Content-Disposition` on attachments. `aas-environment`: `/description` lists only repository profiles; `level`/`extent` ignored; `$reference`, `$path`, element `$metadata`/`$reference`, `PATCH` of submodels/elements, `invoke/$value`, async invocation → 404/405; elements are paged alphabetically with the Base64URL of the last idShort as cursor; `PATCH …/$value` needs string property values and is not atomic; whole-submodel `PATCH $value` replaces all elements; invoke works only with the qualifier `invocationDelegation` and an allowlisted target host (`BASYX_SUBMODELREPOSITORY_FEATURE_OPERATION_DELEGATION_SECURITY_ALLOWLIST_HOSTS`), sends input + inoutput variables as one array, and answers without `executionState`; thumbnails and `submodel-refs` work under `/shells/{id}`, a duplicate reference → 409 with an empty body; the superpath `/shells/{id}/submodels/{id}` → 404 everywhere (nested access is covered by WireMock tests only).
- **Open questions (for phase 5 and later).** Where the old `SubmodelOperationInvoker` (dispatch between service and repository by descriptor) goes — probably a helper in the phase 5 repository module that takes a submodel descriptor and returns a `SubmodelServiceClient`. Whether bound clients should model the nested-superpath modifier differences. Whether AASX downloads need streaming (phase 6).
```

- [ ] **Step 6: Testing (section 4)**

Replace the two table rows

```markdown
| submodel-service | `submodel-service` image (exists for milestone-15), plus `aas-environment` via the `/submodels/{id}` superpath |
| shell-service | `aas-environment` via the `/shells/{id}` superpath (BaSyx has no standalone shell service image) |
```

with

```markdown
| submodel-service | `submodel-service` image (`SubmodelServiceTestContainer`, submodel loaded from a file), plus `aas-environment` via the `/submodels/{id}` superpath with a bound client and operation delegation to a WireMock server on the host |
| shell-service | `aas-environment` via the `/shells/{id}` superpath (BaSyx has no standalone shell service image; the nested `/shells/{id}/submodels/{id}` superpath answers 404, so nested access is WireMock-only) |
```

and replace the line

```markdown
   - One test per client checks `detectProfile()` against the real `/description` endpoint.
```

with

```markdown
   - One test per client checks `detectProfile()` against the real `/description` endpoint, where BaSyx serves the client's own profiles. Exceptions: the shell service (BaSyx has no AAS Service; the environment lists repository profiles), whose detection is tested with WireMock only.
```

- [ ] **Step 7: Phases (section 5)**

Append to the phase 4 item (after `… timeouts from `AasClientConfig`).`) the sentence:

```markdown
 Implemented in two plans: 4a (core additions) and 4b (the two client modules); `shell-service` depends on `submodel-service` (see 3.11).
```

- [ ] **Step 8: Run the whole build**

Run: `mvn clean verify -Dgpg.skip=true 2>&1 | grep -E 'Tests run: [0-9]+, Fail[^-]*$|Reactor Summary|SUCCESS|FAILURE|BUILD' | grep -v ' in ' | tail -30`
Expected: every module `SUCCESS` and `BUILD SUCCESS`. Test totals per module (unit + integration tests): `aas.clients.core` 455, `aas.clients.discovery` 44, `aas.clients.shell-registry` 86, `aas.clients.submodel-registry` 53, `aas.clients.submodel-service` 61, `aas.clients.shell-service` 25 (old `aas.clients` 52, `aas.repositories` 12, `aas.test` 1 skipped, unchanged). Needs Docker; takes several minutes.

- [ ] **Step 9: Check that no attribution slipped into commits and nothing unrelated was committed**

Run: `git log main..HEAD --format=%B | grep -ci -E 'co-authored-by|generated with|claude'`
Expected: `0`

Run: `git status --short`
Expected: only `?? .claude/` and `?? docs/superpowers/plans/2026-09-17-aas-operation-invoke.md` (plus the spec, until the next step commits it).

- [ ] **Step 10: Commit**

```bash
git add docs/superpowers/specs/2026-12-03-aas-clients-redesign-design.md
git commit -m "docs: Record phase 4 service client decisions in clients design spec"
```
