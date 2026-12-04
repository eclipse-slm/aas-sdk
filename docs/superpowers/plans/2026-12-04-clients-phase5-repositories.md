# Clients Redesign Phase 5: Submodel Repository and AAS Repository Clients — Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Add the client modules `aas.clients.submodel-repository` (Submodel Repository API, SSP-001 Full to SSP-007 History, V3.0 – V3.2) and `aas.clients.shell-repository` (AAS Repository API, SSP-001 Full to SSP-006 History), which reuse the phase 4 service clients for everything below `/submodels/{id}` and `/shells/{id}` (`repo.submodel(id)`, `repo.shell(id)`, `repo.shell(id).submodel(id)`); replace the old `SubmodelOperationInvoker`/`From…Descriptor` helpers with `SubmodelEndpoints` and `AasEndpoints`; then record the phase 5 facts and decisions in the spec.

**Architecture:** A repository client is an `AbstractAasClient` for the repository's own endpoints (list with filter and paging, the `$metadata`/`$value`/`$reference`/`$path` lists, POST, DELETE, query, recent changes, `$signed`, `$history`, `/serialization`). Everything below one submodel or shell is the Submodel Service or AAS Service API, served by a client bound with `SubmodelServiceClient.boundTo` / `AasServiceClient.boundTo` (phase 4). Each repository profile maps to the profile that applies below its superpath: Full and Read map to the service profile of the same level and version; profiles whose superpath operations form no service profile (Template, Read Template, Identifiable, Query, Signature, History) map to new *superpath profiles* (`SubmodelSuperpathProfile`, `AasSuperpathProfile`) that carry exactly those operations and name the repository profile in errors.

**Tech Stack:** Java 21, Maven, OpenFeign 13.19 with `feign-hc5`, aas4j 2.0.2, Spring 7 (`spring-context`, `spring-cloud-commons` `DiscoveryClient`), JUnit 5/6, AssertJ, Mockito, WireMock 3.13.2, Testcontainers 1.21.4 with `eclipsebasyx/aas-environment:2.0.0-milestone-15`.

**Spec:** `docs/superpowers/specs/2026-12-03-aas-clients-redesign-design.md` (§2, §3.1 – §3.11, §4, §5). **Prerequisite:** phases 1 – 4 are merged into this branch (`aas.clients.core`, `aas.clients.submodel-service`, `aas.clients.shell-service` exist).

---

## Context for the engineer

### Repository and conventions

- Repo root: `/home/operation/Development/aas-sdk`. Multi-module Maven build; parent `pom.xml` (groupId `org.eclipse.slm`, artifactId `aas`, version `1.1.0-SNAPSHOT`). This plan adds two small types each to `aas.clients.submodel-service` and `aas.clients.shell-service`, creates `aas.clients.submodel-repository` and `aas.clients.shell-repository`, registers both in the root `pom.xml`, and updates the spec. Do not touch the old `aas.clients` module.
- Work on the branch `feature/clients-phase5-repositories`. Stay on it.
- **Commit messages must not contain any AI or co-author attribution** (no `Co-Authored-By`, no "Generated with", no session links). This applies to every commit of this plan, whatever a tool suggests.
- The working tree contains untracked files that are not part of this work: `.claude/` and `docs/superpowers/plans/2026-09-17-aas-operation-invoke.md`. Never commit them. Always `git add` explicit paths, never `git add -A` or `git add .`.
- The new modules follow `aas.clients.shell-registry` and `aas.clients.shell-service`: same POM layout, `AbstractAasClient`/`AbstractAasClientBuilder`, profile enums implementing `ServiceProfile`, operation enums implementing `ServiceOperation`, `require(operation)` as the first HTTP-relevant statement of every method (after argument validation), a `@Component` factory using `ServiceUrlResolver`, and the test split `*ProfileTest` / `*ClientRequestTest` / `*ClientQueryTest` / `*ClientProfileTest` / `*ClientFactoryTest` / `*ClientFactorySpringTest` / `*ClientIntegrationTest`.
- **FQCN rule (spec §2):** the old `aas.clients` module has `org.eclipse.slm.aas.clients.submodelrepository.SubmodelRepositoryClient` + `SubmodelRepositoryClientFactory` (property `aas.submodel-repository.url`, discovery id `submodel-repository`) and `org.eclipse.slm.aas.clients.shellrepository.AasRepositoryClient` + `AasRepositoryClientFactory` (property `aas.aas-repository.url`, discovery id `aas-repository`). The new modules reuse exactly these names, properties and ids. The old helpers `SubmodelSanitizer` and `SubmodelRepositoryQueryApiClient` are not ported (the sanitizer is a phase 7 migration note; the query API is part of the new client).
- Javadoc style: short sentences, `{@code …}`; the superpath profiles carry the "<b>Internal:</b> used by client implementations; not part of the public API and may change without notice." line.
- Test runs: `-Dsurefire.failIfNoSpecifiedTests=false` lets `-Dtest=…` filter across the `-am` reactor; `-Dgpg.skip=true` is needed for every build. These commands do not install anything into `~/.m2`. Integration tests (`*IntegrationTest`) need Docker.

### SwaggerHub specs (checked 2026-12-04: every version and profile entry of `Plattform_i40/SubmodelRepositoryServiceSpecification` (47 entries) and `Plattform_i40/AssetAdministrationShellRepositoryServiceSpecification` (28 entries))

Profiles (profile URI `https://admin-shell.io/aas/API/3/<minor>/<SpecificationName>/SSP-00n`):

| Specification | V3.0.x | V3.1.x | V3.2.0 |
|---|---|---|---|
| Submodel Repository | SSP-001 Full, 002 Read, 003 Template, 004 Read Template | + 005 Query | + 006 Signature, 007 History |
| AAS Repository | SSP-001 Full, 002 Read | + 003 Query | + 004 Signature, 005 Identifiable, 006 History |

SwaggerHub operation counts per profile (including `GET /description`; `GenerateSerializationByIds` counted once):

| Profile | V3.0 | V3.1 | V3.2 |
|---|---|---|---|
| SM repo Full | 45 | 45 | 46 (+ `$recent-changes`) |
| SM repo Read | 23 | 23 | 23 |
| SM repo Template | 29 | 29 | 29 |
| SM repo Read Template | 15 | 15 | 15 |
| SM repo Query | — | 2 | 2 |
| SM repo Signature | — | — | 5 |
| SM repo History | — | — | 2 |
| AAS repo Full | 54 | 54 | 55 (+ `$recent-changes`) |
| AAS repo Read | 25 | 25 | 25 |
| AAS repo Query | — | 2 | 2 |
| AAS repo Signature | — | — | 2 |
| AAS repo Identifiable | — | — | 18 |
| AAS repo History | — | — | 2 |

Submodel Repository: own operations (`L` = `level`, `E` = `extent`, `P` = `limit`/`cursor`, `S` = `semanticId`/`idShort`):

| Operation (enum `SubmodelRepositoryOperation`) | HTTP | Query | Profiles |
|---|---|---|---|
| `GET_ALL_SUBMODELS` | `GET /submodels` | S, P, L, E | Full, Read, Template, Read Template |
| `GET_ALL_SUBMODELS_METADATA` | `GET /submodels/$metadata` | S, P | Full, Read, Template, Read Template |
| `GET_ALL_SUBMODELS_VALUE_ONLY` | `GET /submodels/$value` | S, P, L, E | Full, Read |
| `GET_ALL_SUBMODELS_REFERENCE` | `GET /submodels/$reference` | S, P | Full, Read |
| `GET_ALL_SUBMODELS_PATH` | `GET /submodels/$path` | S, P, L | Full, Read |
| `POST_SUBMODEL` | `POST /submodels` | — | Full, Template |
| `DELETE_SUBMODEL_BY_ID` | `DELETE /submodels/{id}` | — | Full, Template |
| `GENERATE_SERIALIZATION_BY_IDS` | `GET /serialization` | ids | Full, Read, Template, Read Template |
| `QUERY_SUBMODELS` (V3.1) | `POST /query/submodels` | P | Query |
| `GET_ALL_SUBMODEL_RECENT_CHANGES` (V3.2) | `GET /submodels/$recent-changes` | `semanticId`, `createdFrom`, `updatedFrom`, P | Full |
| `GET`/`PUT`/`PATCH`/`DELETE_SUBMODEL_BY_ID_SIGNED` (V3.2) | `/submodels/{id}/$signed` (GET: `text/plain` JWS) | — | Signature |
| `GET_SUBMODEL_BY_ID_AND_DATE` (V3.2) | `GET /submodels/{id}/$history` | `date` (required), L, E | History |

Below `/submodels/{id}` is the Submodel Service API (the 36 operations of Submodel Service SSP-001 except `/description` and `/serialization`, phase 4). Full and Read contain exactly the Submodel Service SSP-001 / SSP-002 sets there. Template = 22 Submodel Service operations + `/serialization`: no `$value`/`$reference`/`$path` of the whole submodel, no element `$value`/`$reference`/`$path`, no invocation, no async; element writes and attachments are included. Read Template = the GETs of Template (10) + `/serialization`. Query, Signature and History offer nothing below `/submodels/{id}`.

AAS Repository: own operations `GET_ALL_ASSET_ADMINISTRATION_SHELLS` (`GET /shells`, `assetIds` (repeated, Base64URL of the `SpecificAssetId` JSON), `idShort`, P), `GET_ALL_ASSET_ADMINISTRATION_SHELLS_REFERENCE` (`GET /shells/$reference`, same parameters), `POST_ASSET_ADMINISTRATION_SHELL`, `DELETE_ASSET_ADMINISTRATION_SHELL_BY_ID`, `GENERATE_SERIALIZATION_BY_IDS`; V3.1: `QUERY_ASSET_ADMINISTRATION_SHELLS` (`POST /query/shells`); V3.2: `GET_ALL_ASSET_ADMINISTRATION_SHELLS_RECENT_CHANGES` (`assetIds`, `createdFrom`, `updatedFrom`, P), `GET_ASSET_ADMINISTRATION_SHELL_BY_ID_SIGNED` (GET only), `GET_ASSET_ADMINISTRATION_SHELL_VERSION_BY_ID_AND_DATE` (`date`). Below `/shells/{id}` is the AAS Service API including `/shells/{id}/submodels/{id}/…` (the nested Submodel Service API, same 37 paths as the AAS Service's `/aas/submodels/{id}`). Full/Read = AAS Service SSP-001/SSP-002 there. Identifiable (V3.2, 18 operations) = `/description`, `DELETE /shells/{id}`, 11 AAS Service operations (GET/PUT shell, GET/PUT asset information, GET/PUT/DELETE thumbnail, GET/POST/DELETE submodel-refs, `DELETE /shells/{id}/submodels/{id}`; no `$reference`, no `/serialization`) and 5 nested Submodel Service operations (GET/PUT submodel, GET/PUT/DELETE attachment).

Other findings:
- **No bulk endpoints** in either repository spec (unlike the registries); the clients have no bulk methods.
- **Defects:** SM repo `V3.1.2_SSP-002` is mislabeled (contains the Full paths); SM repo `V3.0.2_*` entries do not resolve (HTTP 422, missing `GetSubmodelElementsMetadataResult`), `V3.2.0_SSP-001` neither (dangling `RecentChangeType`); the V3.2 example profile lists omit the new 3.2 profiles; `/description`'s operationId is `GetDescription` in V3.0 and `GetSelfDescription` from V3.1.
- `PUT /submodels/{id}` / `PUT /shells/{id}`: V3.0 answers 204 or 404; from V3.1 the spec allows 201 (create) or 204.
- `semanticId` on `GET /submodels` is described as "value of semantic id reference (BASE64-URL)" (ambiguous; BaSyx matches the Base64URL of the key value — the client sends exactly that).
- V3.2 adds an optional `Date` header/parameter to GET submodel and `$value`; not modelled.
- `$signed` writes in the SM repo reuse operationIds of the normal writes on SwaggerHub; the client names them `…_SIGNED`.

### BaSyx milestone-15 (`aas-environment`, probed 2026-12-04)

| Topic | Finding |
|---|---|
| `/description` | AAS repo SSP-001/002 (V3.0), SM repo SSP-001 … 004 (V3.0), the ConceptDescription repo profile, a `basyx.org` profile |
| `GET /submodels` | `semanticId` = Base64URL of the key value string (matches any key); the Reference-JSON form returns `[]`; `idShort`, `level`, `extent` ignored; `limit=-1` → 500 |
| `GET /shells` | `assetIds` = Base64URL of the `SpecificAssetId` JSON, several are combined with **AND**; `globalAssetId` given as a specific asset id named `globalAssetId`; JSON array or `externalSubjectId` → 500; `idShort` works |
| paging | cursor = Base64URL of the last id (exclusive); a full last page still returns a cursor (one extra empty request when streaming) |
| list representations | `/submodels/$metadata`, `$value`, `$reference`, `$path`, `$recent-changes` and `/shells/$reference` are parsed as ids → 400/404 |
| writes | POST → 201 without `Location`, duplicate → 409 (BaSyx message array); PUT with id mismatch → 400, PUT of a missing submodel/shell → **404** (no create); PATCH anything → 405; DELETE → 204, then 404 |
| below `/submodels/{id}` | as in phase 4: `$metadata`/`$value` work, `$reference`/`$path` → 404, submodel `PATCH $value` replaces all elements, attachments PUT 204/DELETE 200, invoke without delegation → 405 |
| below `/shells/{id}` | GET/PUT shell (204), asset information, thumbnail (DELETE 200), `submodel-refs` (duplicate → 409 with empty body; deleting a submodel leaves a dangling reference); `$reference` → 404; nested `/shells/{id}/submodels/{id}/**` → **404 everywhere** |
| not implemented | query, bulk, `$signed`, `$history` → 404 |
| `/serialization` | JSON, XML (3.1 namespace) and `application/asset-administration-shell-package+xml` work; no `Accept` → 400; `application/aasx+xml` → 406 |
| errors | BaSyx message array, Spring default map, or empty body |

The standalone `submodel-repository` and `aas-repository` images behave the same; the integration tests use `AasEnvironmentTestContainer` (already in `aas.test`).

### Decisions

- **Profile mapping.** `SubmodelRepositoryProfile.submodelProfile()` / `AasRepositoryProfile.shellProfile()` return what applies below the superpath. Full → service SSP-001 and Read → service SSP-002 of the same version: their superpath operation sets are identical to those service profiles (verified by the operation-count tests), and reusing the service profile keeps `bound.activeProfiles()` meaningful. Template, Read Template and Identifiable map to a superpath profile with exactly their operations; Query, Signature and History to a superpath profile with an **empty** set, so the bound client rejects every operation (an empty `ActiveProfiles` list would mean "unrestricted", so it cannot be used). A superpath profile delegates version, specification name, profile id and URI to its owner, so `OperationNotSupportedByProfileException` names the repository profile the server reported (e.g. `…/SubmodelRepositoryServiceSpecification/SSP-003`). Several active repository profiles map to the distinct union of their superpath profiles; unrestricted stays unrestricted.
- **`boundTo` accepts superpath profiles.** `SubmodelServiceClient.boundTo` accepts `SubmodelServiceProfile` and `SubmodelSuperpathProfile`; `AasServiceClient.boundTo` accepts `AasServiceProfile` and `AasSuperpathProfile`, whose `submodelProfile()` (a `SubmodelServiceProfile` or `SubmodelSuperpathProfile`) the bound shell passes on to `submodel(id)`. Anything else → `IllegalArgumentException`.
- **Shortcuts on the repository clients.** `getSubmodel`/`findSubmodel`/`putSubmodel` and `getShell`/`findShell`/`putShell` go through the bound client and map a 404 to `SubmodelNotFoundException`/`ShellNotFoundException` (subclasses of `NotFoundException` with the id; like phase 4's `SubmodelElementNotFoundException`). Every other operation below one submodel/shell is used through `submodel(id)`/`shell(id)`; 404s there stay `NotFoundException` (they may mean "element missing").
- **Upsert.** `upsertSubmodel`/`upsertShell` POST and fall back to PUT on 409, because V3.0 servers (and BaSyx) do not create on PUT; both operations are checked before the first request. This replaces the old `createOrUpdate…` methods.
- **Old `SubmodelOperationInvoker` and `From…Descriptor`.** Replaced by `SubmodelEndpoints.forDescriptor(SubmodelDescriptor, auth)` / `forUrl(url, apiVersion, auth)` in `aas.clients.submodel-service` and `AasEndpoints.forDescriptor(AssetAdministrationShellDescriptor, auth)` / `forUrl(…)` in `aas.clients.shell-service`. They split an endpoint `href` into root and superpath (`{root}/submodel`, `{root}/submodels/{b64}`, `{root}/aas/submodels/{b64}`, `{root}/shells/{b64}/submodels/{b64}`; `{root}/aas`, `{root}/shells/{b64}`) and return an unrestricted bound client; the API version comes from the endpoint `interface` (`SUBMODEL-3.1`, `AAS-3.0`, also with infixes like `SUBMODEL-REPOSITORY-3.0`), otherwise the latest. They live in the service modules (not in the repository modules, as the spec guessed), because they need only the service client and the descriptor type, and a consumer that invokes operations by descriptor then needs no repository module. The old class is removed with `aas.clients` in phase 7; the call becomes `SubmodelEndpoints.forDescriptor(d, auth).invokeOperation(path, request)`.
- **Signed writes.** `putSignedSubmodel`/`patchSignedSubmodel`/`deleteSignedSubmodel` are offered as in the spec (SM repo Signature profile); the client does not sign or verify — `getSigned…` returns the JWS string.
- **`$history` date** is required (`Instant`, sent as ISO 8601 UTC).
- **Recent changes** entries are records with the spec fields; `type`, `createdAt`, `updatedAt` stay strings, because the spec's `RecentChangeType` schema is missing.
- **Streams.** `streamAllSubmodels`/`streamAllShells` (4 overloads each) and `streamAllRecentlyChanged…(filter, pageSize)`; the other list representations offer page methods only (rule of spec 3.11).
- **Not modelled:** the nested-superpath modifier differences (open question kept from phase 4), the V3.2 `Date` parameter, Template/Read-Template differences of the `$metadata` list.

## File structure

```
pom.xml                                                                       (modify: two <module> entries)
aas.clients.submodel-service/src/main/java/org/eclipse/slm/aas/clients/submodelservice/
    SubmodelServiceClient.java          (modify: boundTo accepts superpath profiles)
    SubmodelSuperpathProfile.java       superpath operations of another service's profile
    SubmodelEndpoints.java              bound client from a descriptor or URL (replaces SubmodelOperationInvoker)
aas.clients.submodel-service/src/test/java/org/eclipse/slm/aas/clients/submodelservice/
    SubmodelSuperpathProfileTest.java, SubmodelEndpointsTest.java
aas.clients.shell-service/src/main/java/org/eclipse/slm/aas/clients/shellservice/
    AasServiceClient.java               (modify: boundTo/submodel accept superpath profiles)
    AasSuperpathProfile.java            superpath operations + nested submodel profile
    AasEndpoints.java                   bound client from a descriptor or URL (replaces FromShellDescriptor)
aas.clients.shell-service/src/test/java/org/eclipse/slm/aas/clients/shellservice/
    AasSuperpathProfileTest.java, AasEndpointsTest.java
aas.clients.submodel-repository/pom.xml
aas.clients.submodel-repository/src/main/java/org/eclipse/slm/aas/clients/submodelrepository/
    SubmodelRepositoryOperation.java    own operations + per-profile sets + superpath sets
    SubmodelRepositoryProfile.java      SSP-001 … 007 x V3.0/V3.1/V3.2, submodelProfile()
    SubmodelRepositoryApi.java          Feign binding of the own endpoints
    SubmodelsValueResultDto.java        $value list (array or object result)
    SubmodelRecentChange.java           $recent-changes entry
    SubmodelFilter.java, SubmodelRecentChangesFilter.java
    SubmodelNotFoundException.java
    SubmodelRepositoryClient.java       the client (+ Builder)
    SubmodelRepositoryClientFactory.java  Spring factory (aas.submodel-repository.url / submodel-repository)
aas.clients.submodel-repository/src/test/java/org/eclipse/slm/aas/clients/submodelrepository/
    Submodels.java, SubmodelRepositoryProfileTest.java, SubmodelRepositoryClientRequestTest.java,
    SubmodelRepositoryClientQueryTest.java, SubmodelRepositoryClientProfileTest.java,
    SubmodelRepositoryClientFactoryTest.java, SubmodelRepositoryClientFactorySpringTest.java,
    SubmodelRepositoryClientIntegrationTest.java
aas.clients.shell-repository/pom.xml
aas.clients.shell-repository/src/main/java/org/eclipse/slm/aas/clients/shellrepository/
    AasRepositoryOperation.java, AasRepositoryProfile.java, AasRepositoryApi.java,
    ShellFilter.java, ShellRecentChangesFilter.java, ShellRecentChange.java, ShellNotFoundException.java,
    AasRepositoryClient.java, AasRepositoryClientFactory.java
aas.clients.shell-repository/src/test/java/org/eclipse/slm/aas/clients/shellrepository/
    Shells.java, AasRepositoryProfileTest.java, AasRepositoryClientRequestTest.java,
    AasRepositoryClientQueryTest.java, AasRepositoryClientProfileTest.java,
    AasRepositoryClientFactoryTest.java, AasRepositoryClientFactorySpringTest.java,
    AasRepositoryClientIntegrationTest.java
docs/superpowers/specs/2026-12-03-aas-clients-redesign-design.md                                (modify)
```

Test counts after the plan: `aas.clients.submodel-service` 68 → 75, `aas.clients.shell-service` 27 → 31, `aas.clients.submodel-repository` 37, `aas.clients.shell-repository` 30.

---

### Task 1: `SubmodelSuperpathProfile` and the profile check of `SubmodelServiceClient.boundTo`

**Files:**
- Create: `aas.clients.submodel-service/src/main/java/org/eclipse/slm/aas/clients/submodelservice/SubmodelSuperpathProfile.java`
- Modify: `aas.clients.submodel-service/src/main/java/org/eclipse/slm/aas/clients/submodelservice/SubmodelServiceClient.java` (method `boundTo`)
- Test: `aas.clients.submodel-service/src/test/java/org/eclipse/slm/aas/clients/submodelservice/SubmodelSuperpathProfileTest.java`

- [ ] **Step 1: Write the failing test**

`aas.clients.submodel-service/src/test/java/org/eclipse/slm/aas/clients/submodelservice/SubmodelSuperpathProfileTest.java`:

```java
package org.eclipse.slm.aas.clients.submodelservice;

import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import org.eclipse.slm.aas.clients.core.http.AasClientConfig;
import org.eclipse.slm.aas.clients.core.profile.ActiveProfiles;
import org.eclipse.slm.aas.clients.core.profile.OperationNotSupportedByProfileException;
import org.eclipse.slm.aas.clients.core.profile.ServiceOperation;
import org.eclipse.slm.aas.clients.core.profile.ServiceProfile;
import org.eclipse.slm.aas.clients.core.valueonly.ValueOnly;
import org.eclipse.slm.aas.clients.core.version.ApiVersion;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import java.util.List;
import java.util.Set;

import static com.github.tomakehurst.wiremock.client.WireMock.*;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SubmodelSuperpathProfileTest {

    @RegisterExtension
    static WireMockExtension wm = WireMockExtension.newInstance().options(wireMockConfig().dynamicPort()).build();

    /** Stands in for a profile of another service, e.g. a Submodel Repository profile. */
    enum OwnerProfile implements ServiceProfile {
        TEMPLATE;

        @Override
        public ApiVersion version() {
            return ApiVersion.V3_1;
        }

        @Override
        public String specificationName() {
            return "SubmodelRepositoryServiceSpecification";
        }

        @Override
        public String profileId() {
            return "SSP-003";
        }

        @Override
        public Set<? extends ServiceOperation> operations() {
            return Set.of();
        }
    }

    @Test
    void superpathProfileRestrictsBoundClientAndNamesItsOwner() {
        var config = new AasClientConfig(wm.baseUrl(), null, false, null, null, null, null);
        var profile = new SubmodelSuperpathProfile(OwnerProfile.TEMPLATE,
                Set.of(SubmodelServiceOperation.GET_SUBMODEL, SubmodelServiceOperation.PUT_SUBMODEL));
        var bound = SubmodelServiceClient.boundTo(config, "/submodels/eA",
                ActiveProfiles.of(ApiVersion.V3_1, List.of(profile)));

        assertThat(profile.uri())
                .isEqualTo("https://admin-shell.io/aas/API/3/1/SubmodelRepositoryServiceSpecification/SSP-003");
        assertThat(bound.supports(SubmodelServiceOperation.PUT_SUBMODEL)).isTrue();
        assertThat(bound.supports(SubmodelServiceOperation.GET_SUBMODEL_VALUE)).isFalse();
        assertThatThrownBy(() -> bound.patchSubmodelValue(ValueOnly.parse("{}")))
                .isInstanceOf(OperationNotSupportedByProfileException.class)
                .hasMessageContaining("SubmodelRepositoryServiceSpecification/SSP-003");
        wm.verify(0, anyRequestedFor(anyUrl()));
    }

    @Test
    void emptySuperpathProfileRejectsEverything() {
        var config = new AasClientConfig(wm.baseUrl(), null, false, null, null, null, null);
        var bound = SubmodelServiceClient.boundTo(config, "/submodels/eA", ActiveProfiles.of(ApiVersion.V3_1,
                List.of(new SubmodelSuperpathProfile(OwnerProfile.TEMPLATE, Set.of()))));

        assertThatThrownBy(bound::getSubmodel).isInstanceOf(OperationNotSupportedByProfileException.class);
        assertThat(java.util.Arrays.stream(SubmodelServiceOperation.values()).noneMatch(bound::supports)).isTrue();
        wm.verify(0, anyRequestedFor(anyUrl()));
    }

    @Test
    void boundToRejectsProfilesOfOtherServices() {
        var config = new AasClientConfig(wm.baseUrl(), null, false, null, null, null, null);

        assertThatThrownBy(() -> SubmodelServiceClient.boundTo(config, "/submodels/x",
                ActiveProfiles.of(ApiVersion.V3_1, List.of(OwnerProfile.TEMPLATE))))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("SubmodelSuperpathProfile");
        wm.verify(0, anyRequestedFor(anyUrl()));
    }
}
```

- [ ] **Step 2: Run the test to verify it fails**

Run: `mvn -pl aas.clients.submodel-service -am test -Dtest='SubmodelSuperpathProfileTest' -Dsurefire.failIfNoSpecifiedTests=false -Dgpg.skip=true 2>&1 | grep -E 'Tests run:|FAIL|ERROR|BUILD' | tail -15`
Expected: `COMPILATION ERROR` — `cannot find symbol … class SubmodelSuperpathProfile`.

- [ ] **Step 3: Create the superpath profile**

`aas.clients.submodel-service/src/main/java/org/eclipse/slm/aas/clients/submodelservice/SubmodelSuperpathProfile.java`:

```java
package org.eclipse.slm.aas.clients.submodelservice;

import org.eclipse.slm.aas.clients.core.profile.ServiceProfile;
import org.eclipse.slm.aas.clients.core.version.ApiVersion;

import java.util.Objects;
import java.util.Set;

/**
 * The Submodel Service operations that a profile of another service offers below its submodel superpath, when they
 * do not form a whole Submodel Service profile: e.g. the Template profile of the Submodel Repository (no
 * {@code $value} of whole submodels, no invocation) or its Query profile (none at all). Version, specification name,
 * profile id and URI are those of {@code owner}, so profile errors name the profile the server actually reports.
 *
 * <p><b>Internal:</b> used by client implementations; not part of the public API and may change without notice.
 *
 * @param owner      the profile of the service that exposes the superpath, e.g. a Submodel Repository profile
 * @param operations the Submodel Service operations available below the superpath; may be empty
 */
public record SubmodelSuperpathProfile(ServiceProfile owner, Set<SubmodelServiceOperation> operations)
        implements ServiceProfile {

    public SubmodelSuperpathProfile {
        Objects.requireNonNull(owner, "owner");
        operations = Set.copyOf(Objects.requireNonNull(operations, "operations"));
    }

    @Override
    public ApiVersion version() {
        return owner.version();
    }

    @Override
    public String specificationName() {
        return owner.specificationName();
    }

    @Override
    public String profileId() {
        return owner.profileId();
    }
}
```

- [ ] **Step 4: Check the profile types in `boundTo`**

In `SubmodelServiceClient.java`, replace the end of the `boundTo` Javadoc and the method body. Replace:

```java
     * @param activeProfiles the Submodel Service profiles the client checks its operations against
     * @return the bound client
     */
    public static SubmodelServiceClient boundTo(AasClientConfig rootConfig, String submodelPath,
                                                ActiveProfiles activeProfiles) {
        return new SubmodelServiceClient(Objects.requireNonNull(rootConfig, "rootConfig"), submodelPath,
                activeProfiles);
    }
```

with:

```java
     * @param activeProfiles the profiles the client checks its operations against: {@link SubmodelServiceProfile}s,
     *                       or {@link SubmodelSuperpathProfile}s for superpaths that offer another set of operations
     * @return the bound client
     * @throws IllegalArgumentException if a profile is neither a {@link SubmodelServiceProfile} nor a
     *                                  {@link SubmodelSuperpathProfile}, or the path is invalid
     */
    public static SubmodelServiceClient boundTo(AasClientConfig rootConfig, String submodelPath,
                                                ActiveProfiles activeProfiles) {
        Objects.requireNonNull(rootConfig, "rootConfig");
        for (var profile : Objects.requireNonNull(activeProfiles, "activeProfiles").profiles()) {
            if (!(profile instanceof SubmodelServiceProfile) && !(profile instanceof SubmodelSuperpathProfile)) {
                throw new IllegalArgumentException("A Submodel Service client needs SubmodelServiceProfile or"
                        + " SubmodelSuperpathProfile profiles, got " + profile);
            }
        }
        return new SubmodelServiceClient(rootConfig, submodelPath, activeProfiles);
    }
```

- [ ] **Step 5: Run the module's tests**

Run: `mvn -pl aas.clients.submodel-service -am test -Dtest='Submodel*Test,!*IntegrationTest' -Dsurefire.failIfNoSpecifiedTests=false -Dgpg.skip=true 2>&1 | grep -E 'Tests run:|FAIL|ERROR|BUILD' | tail -15`
Expected: `SubmodelSuperpathProfileTest` 3 tests pass, all other unit tests still pass; `BUILD SUCCESS`.

- [ ] **Step 6: Commit**

```bash
git add aas.clients.submodel-service/src/main/java/org/eclipse/slm/aas/clients/submodelservice/SubmodelSuperpathProfile.java \
        aas.clients.submodel-service/src/main/java/org/eclipse/slm/aas/clients/submodelservice/SubmodelServiceClient.java \
        aas.clients.submodel-service/src/test/java/org/eclipse/slm/aas/clients/submodelservice/SubmodelSuperpathProfileTest.java
git commit -m "feat(clients-submodel-service): Add superpath profiles for bound clients"
```

---

### Task 2: `SubmodelEndpoints` (replaces the old `SubmodelOperationInvoker`)

**Files:**
- Create: `aas.clients.submodel-service/src/main/java/org/eclipse/slm/aas/clients/submodelservice/SubmodelEndpoints.java`
- Test: `aas.clients.submodel-service/src/test/java/org/eclipse/slm/aas/clients/submodelservice/SubmodelEndpointsTest.java`

The old `SubmodelOperationInvoker.invokeOperation(SubmodelDescriptor, JwtAuthenticationToken, idShortPath, OperationVariable[])` decided between a Submodel Service (`href` ends with `/submodel`) and a Submodel Repository (`href` = `{repo}/submodels/{b64}`). With bound clients that distinction disappears: every submodel endpoint is a root plus a Submodel Service superpath.

- [ ] **Step 1: Write the failing test**

`aas.clients.submodel-service/src/test/java/org/eclipse/slm/aas/clients/submodelservice/SubmodelEndpointsTest.java`:

```java
package org.eclipse.slm.aas.clients.submodelservice;

import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import org.eclipse.digitaltwin.aas4j.v3.model.SubmodelDescriptor;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultEndpoint;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultProtocolInformation;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultSubmodelDescriptor;
import org.eclipse.slm.aas.clients.core.auth.BearerTokenAuthRequestInterceptor;
import org.eclipse.slm.aas.clients.core.version.ApiVersion;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import java.util.List;

import static com.github.tomakehurst.wiremock.client.WireMock.*;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SubmodelEndpointsTest {

    @RegisterExtension
    static WireMockExtension wm = WireMockExtension.newInstance().options(wireMockConfig().dynamicPort()).build();

    @Test
    void bindsEveryEndpointFormBelowItsRoot() {
        assertThat(SubmodelEndpoints.forUrl("http://h:1/api/submodel", ApiVersion.V3_0, null).submodelUrl())
                .isEqualTo("http://h:1/api/submodel");
        assertThat(SubmodelEndpoints.forUrl("http://h:1/api/submodels/YQ/", ApiVersion.V3_0, null).submodelUrl())
                .isEqualTo("http://h:1/api/submodels/YQ");
        assertThat(SubmodelEndpoints.forUrl("http://h:1/aas/submodels/YQ", ApiVersion.V3_0, null).baseUrl())
                .isEqualTo("http://h:1");
        var nested = SubmodelEndpoints.forUrl("http://h:1/x/shells/QQ/submodels/YQ", ApiVersion.V3_1, null);
        assertThat(nested.baseUrl()).isEqualTo("http://h:1/x");
        assertThat(nested.submodelUrl()).isEqualTo("http://h:1/x/shells/QQ/submodels/YQ");
        assertThat(nested.activeProfiles().isUnrestricted()).isTrue();
        assertThat(nested.apiVersion()).isEqualTo(ApiVersion.V3_1);
    }

    @Test
    void rejectsUrlsThatAreNotASubmodel() {
        for (var url : List.of("http://h/shells/QQ", "http://h/submodels", "http://h/submodels/YQ/submodel-elements/P",
                "http://h/submodels/YQ?level=core", "/submodel")) {
            assertThatThrownBy(() -> SubmodelEndpoints.forUrl(url, ApiVersion.V3_0, null))
                    .as(url).isInstanceOf(IllegalArgumentException.class);
        }
    }

    @Test
    void descriptorPrefersSubmodelInterfaceAndTakesItsVersion() {
        wm.stubFor(get("/repo/submodels/YQ").willReturn(okJson(
                "{\"modelType\":\"Submodel\",\"id\":\"a\",\"idShort\":\"A\"}")));
        var descriptor = descriptor(
                endpoint("AAS-3.0", "http://other/shells/QQ"),
                endpoint("SUBMODEL-3.0", wm.baseUrl() + "/repo/submodels/YQ"));

        var client = SubmodelEndpoints.forDescriptor(descriptor, new BearerTokenAuthRequestInterceptor("t0k"));

        assertThat(client.getSubmodel().getId()).isEqualTo("a");
        assertThat(client.apiVersion()).isEqualTo(ApiVersion.V3_0);
        wm.verify(getRequestedFor(urlEqualTo("/repo/submodels/YQ")).withHeader("Authorization", equalTo("Bearer t0k")));
    }

    @Test
    void descriptorFallsBackToFirstEndpointAndLatestVersion() {
        var client = SubmodelEndpoints.forDescriptor(descriptor(
                endpoint(null, " "), endpoint("CUSTOM", "http://h/submodel")), null);

        assertThat(client.submodelUrl()).isEqualTo("http://h/submodel");
        assertThat(client.apiVersion()).isEqualTo(ApiVersion.latest());
        assertThat(SubmodelEndpoints.apiVersion("submodel-repository-3.1")).isEqualTo(ApiVersion.V3_1);
        assertThat(SubmodelEndpoints.apiVersion("SUBMODEL-9.9")).isEqualTo(ApiVersion.latest());
        assertThatThrownBy(() -> SubmodelEndpoints.forDescriptor(descriptor(), null))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("urn:x:sm:1");
    }

    private static SubmodelDescriptor descriptor(org.eclipse.digitaltwin.aas4j.v3.model.Endpoint... endpoints) {
        return new DefaultSubmodelDescriptor.Builder().id("urn:x:sm:1").endpoints(List.of(endpoints)).build();
    }

    private static org.eclipse.digitaltwin.aas4j.v3.model.Endpoint endpoint(String iface, String href) {
        return new DefaultEndpoint.Builder()._interface(iface)
                .protocolInformation(new DefaultProtocolInformation.Builder().href(href).build())
                .build();
    }
}
```

- [ ] **Step 2: Run the test to verify it fails**

Run: `mvn -pl aas.clients.submodel-service -am test -Dtest='SubmodelEndpointsTest' -Dsurefire.failIfNoSpecifiedTests=false -Dgpg.skip=true 2>&1 | grep -E 'Tests run:|FAIL|ERROR|BUILD' | tail -15`
Expected: `COMPILATION ERROR` — `cannot find symbol … SubmodelEndpoints`.

- [ ] **Step 3: Implement**

`aas.clients.submodel-service/src/main/java/org/eclipse/slm/aas/clients/submodelservice/SubmodelEndpoints.java`:

```java
package org.eclipse.slm.aas.clients.submodelservice;

import org.eclipse.digitaltwin.aas4j.v3.model.Endpoint;
import org.eclipse.digitaltwin.aas4j.v3.model.SubmodelDescriptor;
import org.eclipse.slm.aas.clients.core.auth.AuthRequestInterceptor;
import org.eclipse.slm.aas.clients.core.http.AasClientConfig;
import org.eclipse.slm.aas.clients.core.profile.ActiveProfiles;
import org.eclipse.slm.aas.clients.core.version.ApiVersion;

import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * Creates a {@link SubmodelServiceClient} for the submodel endpoint in a submodel descriptor, whatever kind of
 * server hosts the submodel. This replaces the old {@code SubmodelOperationInvoker}, which dispatched between a
 * standalone Submodel Service and a Submodel Repository: every supported endpoint form is the Submodel Service API,
 * so one bound client covers all of them.
 *
 * <p>Supported endpoint URLs ({@code root} may contain a path prefix):
 * <ul>
 *   <li>{@code {root}/submodel} — standalone Submodel Service</li>
 *   <li>{@code {root}/submodels/{b64}} — Submodel Repository</li>
 *   <li>{@code {root}/aas/submodels/{b64}} — AAS Service</li>
 *   <li>{@code {root}/shells/{b64}/submodels/{b64}} — AAS Repository</li>
 * </ul>
 * {@code /description} and {@code /serialization} of the returned client go to {@code root}. The client is
 * unrestricted (no profile check, no request on creation); its API version comes from the endpoint's
 * {@code interface} (e.g. {@code SUBMODEL-3.1} → V3.1) or the latest version.
 *
 * <pre>{@code
 * var result = SubmodelEndpoints.forDescriptor(descriptor, auth).invokeOperation("Start", request);
 * }</pre>
 */
public final class SubmodelEndpoints {

    private static final Pattern SUBMODEL_URL = Pattern.compile(
            "^(.+?)(/shells/[^/?#]+/submodels/[^/?#]+|/aas/submodels/[^/?#]+|/submodels/[^/?#]+|/submodel)$");
    private static final Pattern INTERFACE_VERSION = Pattern.compile("^SUBMODEL(?:-[A-Z]+)*-(\\d+)\\.(\\d+)$");

    private SubmodelEndpoints() {
    }

    /**
     * Client for the submodel of {@code descriptor}. Uses the first endpoint whose {@code interface} starts with
     * {@code SUBMODEL}, otherwise the first endpoint with an {@code href}.
     *
     * @param descriptor the submodel descriptor, e.g. from a registry
     * @param auth       authentication for the submodel's server, or {@code null}
     * @return an unrestricted client bound to the submodel
     * @throws IllegalArgumentException if the descriptor has no endpoint with an {@code href}, or the {@code href}
     *                                  is not one of the supported forms
     */
    public static SubmodelServiceClient forDescriptor(SubmodelDescriptor descriptor, AuthRequestInterceptor auth) {
        Objects.requireNonNull(descriptor, "descriptor");
        var endpoints = descriptor.getEndpoints() == null ? List.<Endpoint>of() : descriptor.getEndpoints();
        var endpoint = endpoints.stream()
                .filter(SubmodelEndpoints::hasHref)
                .filter(e -> e.get_interface() != null
                        && e.get_interface().toUpperCase(Locale.ROOT).startsWith("SUBMODEL"))
                .findFirst()
                .or(() -> endpoints.stream().filter(SubmodelEndpoints::hasHref).findFirst())
                .orElseThrow(() -> new IllegalArgumentException(
                        "Submodel descriptor " + descriptor.getId() + " has no endpoint with an href"));
        return forUrl(endpoint.getProtocolInformation().getHref(), apiVersion(endpoint.get_interface()), auth);
    }

    /**
     * Client for the submodel at {@code submodelUrl}.
     *
     * @param submodelUrl the URL of the submodel itself, in one of the supported forms
     * @param apiVersion  the API version of the server
     * @param auth        authentication for the submodel's server, or {@code null}
     * @return an unrestricted client bound to the submodel
     * @throws IllegalArgumentException if the URL is not one of the supported forms
     */
    public static SubmodelServiceClient forUrl(String submodelUrl, ApiVersion apiVersion, AuthRequestInterceptor auth) {
        Objects.requireNonNull(submodelUrl, "submodelUrl");
        Objects.requireNonNull(apiVersion, "apiVersion");
        var url = submodelUrl.trim().replaceAll("/+$", "");
        var matcher = SUBMODEL_URL.matcher(url);
        if (url.contains("?") || url.contains("#") || !matcher.matches()) {
            throw new IllegalArgumentException("Not a submodel URL: '" + submodelUrl + "'; expected {root}/submodel,"
                    + " {root}/submodels/{id}, {root}/aas/submodels/{id} or {root}/shells/{id}/submodels/{id}");
        }
        var rootConfig = new AasClientConfig(matcher.group(1), auth, false, null, null, apiVersion, null);
        return SubmodelServiceClient.boundTo(rootConfig, matcher.group(2), ActiveProfiles.unrestricted(apiVersion));
    }

    private static boolean hasHref(Endpoint endpoint) {
        return endpoint != null && endpoint.getProtocolInformation() != null
                && endpoint.getProtocolInformation().getHref() != null
                && !endpoint.getProtocolInformation().getHref().isBlank();
    }

    /** {@code SUBMODEL-3.1} → V3.1; anything else → the latest version. */
    static ApiVersion apiVersion(String endpointInterface) {
        if (endpointInterface == null) {
            return ApiVersion.latest();
        }
        var matcher = INTERFACE_VERSION.matcher(endpointInterface.trim().toUpperCase(Locale.ROOT));
        if (!matcher.matches()) {
            return ApiVersion.latest();
        }
        return ApiVersion.of(Integer.parseInt(matcher.group(1)), Integer.parseInt(matcher.group(2)))
                .orElse(ApiVersion.latest());
    }
}
```

- [ ] **Step 4: Run the test to verify it passes**

Run: `mvn -pl aas.clients.submodel-service -am test -Dtest='SubmodelEndpointsTest' -Dsurefire.failIfNoSpecifiedTests=false -Dgpg.skip=true 2>&1 | grep -E 'Tests run:|FAIL|ERROR|BUILD' | tail -15`
Expected: 4 tests pass; `BUILD SUCCESS`.

- [ ] **Step 5: Commit**

```bash
git add aas.clients.submodel-service/src/main/java/org/eclipse/slm/aas/clients/submodelservice/SubmodelEndpoints.java \
        aas.clients.submodel-service/src/test/java/org/eclipse/slm/aas/clients/submodelservice/SubmodelEndpointsTest.java
git commit -m "feat(clients-submodel-service): Bind clients to submodel descriptors and URLs"
```

---

### Task 3: `AasSuperpathProfile` and superpath profiles in `AasServiceClient`

**Files:**
- Create: `aas.clients.shell-service/src/main/java/org/eclipse/slm/aas/clients/shellservice/AasSuperpathProfile.java`
- Modify: `aas.clients.shell-service/src/main/java/org/eclipse/slm/aas/clients/shellservice/AasServiceClient.java` (`boundTo`, `submodel`, `submodelProfiles`)
- Test: `aas.clients.shell-service/src/test/java/org/eclipse/slm/aas/clients/shellservice/AasSuperpathProfileTest.java`

- [ ] **Step 1: Write the failing test**

`aas.clients.shell-service/src/test/java/org/eclipse/slm/aas/clients/shellservice/AasSuperpathProfileTest.java`:

```java
package org.eclipse.slm.aas.clients.shellservice;

import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import org.eclipse.slm.aas.clients.core.http.AasClientConfig;
import org.eclipse.slm.aas.clients.core.profile.ActiveProfiles;
import org.eclipse.slm.aas.clients.core.profile.OperationNotSupportedByProfileException;
import org.eclipse.slm.aas.clients.core.profile.ServiceOperation;
import org.eclipse.slm.aas.clients.core.profile.ServiceProfile;
import org.eclipse.slm.aas.clients.core.version.ApiVersion;
import org.eclipse.slm.aas.clients.submodelservice.SubmodelServiceOperation;
import org.eclipse.slm.aas.clients.submodelservice.SubmodelServiceProfile;
import org.eclipse.slm.aas.clients.submodelservice.SubmodelSuperpathProfile;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import java.util.List;
import java.util.Set;

import static com.github.tomakehurst.wiremock.client.WireMock.*;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.eclipse.slm.aas.clients.shellservice.Shells.*;

class AasSuperpathProfileTest {

    @RegisterExtension
    static WireMockExtension wm = WireMockExtension.newInstance().options(wireMockConfig().dynamicPort()).build();

    /** Stands in for a profile of another service, e.g. the AAS Repository Identifiable profile. */
    enum OwnerProfile implements ServiceProfile {
        IDENTIFIABLE;

        @Override
        public ApiVersion version() {
            return ApiVersion.V3_2;
        }

        @Override
        public String specificationName() {
            return "AssetAdministrationShellRepositoryServiceSpecification";
        }

        @Override
        public String profileId() {
            return "SSP-005";
        }

        @Override
        public Set<? extends ServiceOperation> operations() {
            return Set.of();
        }
    }

    @Test
    void superpathProfileRestrictsShellAndPassesItsSubmodelProfileOn() {
        var config = new AasClientConfig(wm.baseUrl(), null, false, null, null, null, null);
        var submodelProfile = new SubmodelSuperpathProfile(OwnerProfile.IDENTIFIABLE,
                Set.of(SubmodelServiceOperation.GET_SUBMODEL));
        var profile = new AasSuperpathProfile(OwnerProfile.IDENTIFIABLE,
                Set.of(AasServiceOperation.GET_ASSET_ADMINISTRATION_SHELL), submodelProfile);
        var shell = AasServiceClient.boundTo(config, "/shells/QQ", ActiveProfiles.of(ApiVersion.V3_2, List.of(profile)));
        var submodel = shell.submodel(SUBMODEL_ID);

        assertThat(shell.supports(AasServiceOperation.GET_ASSET_ADMINISTRATION_SHELL)).isTrue();
        assertThatThrownBy(shell::getAssetAdministrationShellReference)
                .isInstanceOf(OperationNotSupportedByProfileException.class)
                .hasMessageContaining("AssetAdministrationShellRepositoryServiceSpecification/SSP-005");
        assertThat(submodel.activeProfiles().profiles()).containsExactly(submodelProfile);
        assertThat(submodel.supports(SubmodelServiceOperation.GET_SUBMODEL)).isTrue();
        assertThatThrownBy(submodel::getSubmodelValue).isInstanceOf(OperationNotSupportedByProfileException.class);
        wm.verify(0, anyRequestedFor(anyUrl()));
    }

    @Test
    void submodelProfileMustBeASubmodelProfile() {
        assertThatThrownBy(() -> new AasSuperpathProfile(OwnerProfile.IDENTIFIABLE, Set.of(),
                AasServiceProfile.SSP_001_V3_2)).isInstanceOf(IllegalArgumentException.class);
        assertThat(new AasSuperpathProfile(OwnerProfile.IDENTIFIABLE, Set.of(), SubmodelServiceProfile.SSP_002_V3_2)
                .submodelProfile()).isEqualTo(SubmodelServiceProfile.SSP_002_V3_2);
    }
}
```

- [ ] **Step 2: Run the test to verify it fails**

Run: `mvn -pl aas.clients.shell-service -am test -Dtest='AasSuperpathProfileTest' -Dsurefire.failIfNoSpecifiedTests=false -Dgpg.skip=true 2>&1 | grep -E 'Tests run:|FAIL|ERROR|BUILD' | tail -15`
Expected: `COMPILATION ERROR` — `cannot find symbol … class AasSuperpathProfile`.

- [ ] **Step 3: Create the superpath profile**

`aas.clients.shell-service/src/main/java/org/eclipse/slm/aas/clients/shellservice/AasSuperpathProfile.java`:

```java
package org.eclipse.slm.aas.clients.shellservice;

import org.eclipse.slm.aas.clients.core.profile.ServiceProfile;
import org.eclipse.slm.aas.clients.core.version.ApiVersion;
import org.eclipse.slm.aas.clients.submodelservice.SubmodelServiceProfile;
import org.eclipse.slm.aas.clients.submodelservice.SubmodelSuperpathProfile;

import java.util.Objects;
import java.util.Set;

/**
 * The AAS Service operations that a profile of another service offers below its shell superpath, when they do not
 * form a whole AAS Service profile: e.g. the Identifiable profile of the AAS Repository (V3.2) or its Query profile
 * (none at all). Version, specification name, profile id and URI are those of {@code owner}.
 *
 * <p><b>Internal:</b> used by client implementations; not part of the public API and may change without notice.
 *
 * @param owner           the profile of the service that exposes the superpath, e.g. an AAS Repository profile
 * @param operations      the AAS Service operations available below the superpath; may be empty
 * @param submodelProfile the profile for the submodels below the shell ({@code {shell}/submodels/{id}}): a
 *                        {@link SubmodelServiceProfile} or a {@link SubmodelSuperpathProfile}
 */
public record AasSuperpathProfile(ServiceProfile owner, Set<AasServiceOperation> operations,
                                  ServiceProfile submodelProfile) implements ServiceProfile {

    public AasSuperpathProfile {
        Objects.requireNonNull(owner, "owner");
        operations = Set.copyOf(Objects.requireNonNull(operations, "operations"));
        Objects.requireNonNull(submodelProfile, "submodelProfile");
        if (!(submodelProfile instanceof SubmodelServiceProfile)
                && !(submodelProfile instanceof SubmodelSuperpathProfile)) {
            throw new IllegalArgumentException(
                    "submodelProfile must be a SubmodelServiceProfile or SubmodelSuperpathProfile: " + submodelProfile);
        }
    }

    @Override
    public ApiVersion version() {
        return owner.version();
    }

    @Override
    public String specificationName() {
        return owner.specificationName();
    }

    @Override
    public String profileId() {
        return owner.profileId();
    }
}
```

- [ ] **Step 4: Accept superpath profiles in `AasServiceClient`**

In `AasServiceClient.java`, in the Javadoc of `boundTo`, replace:

```java
     * @param activeProfiles the AAS Service profiles the client checks its operations against
     * @return the bound client
     * @throws IllegalArgumentException if a profile is not an {@link AasServiceProfile}
```

with:

```java
     * @param activeProfiles the profiles the client checks its operations against: {@link AasServiceProfile}s, or
     *                       {@link AasSuperpathProfile}s for superpaths that offer another set of operations
     * @return the bound client
     * @throws IllegalArgumentException if a profile is neither an {@link AasServiceProfile} nor an
     *                                  {@link AasSuperpathProfile}
```

In the body of `boundTo`, replace:

```java
            if (!(profile instanceof AasServiceProfile)) {
                throw new IllegalArgumentException("An AAS Service client needs AasServiceProfile profiles, got "
                        + profile);
            }
```

with:

```java
            if (!(profile instanceof AasServiceProfile) && !(profile instanceof AasSuperpathProfile)) {
                throw new IllegalArgumentException("An AAS Service client needs AasServiceProfile or"
                        + " AasSuperpathProfile profiles, got " + profile);
            }
```

In the Javadoc of `submodel(String)`, replace:

```java
     * active AAS Service profile ({@link AasServiceProfile#submodelProfile()}); an unrestricted client returns an
     * unrestricted one.
```

with:

```java
     * active AAS Service profile ({@link AasServiceProfile#submodelProfile()} or
     * {@link AasSuperpathProfile#submodelProfile()}); an unrestricted client returns an unrestricted one.
```

In `submodelProfiles()`, replace:

```java
                .map(p -> ((AasServiceProfile) p).submodelProfile())
                .toList());
```

with:

```java
                .map(p -> p instanceof AasServiceProfile service ? service.submodelProfile()
                        : ((AasSuperpathProfile) p).submodelProfile())
                .distinct()
                .toList());
```

- [ ] **Step 5: Run the module's tests**

Run: `mvn -pl aas.clients.shell-service -am test -Dtest='Aas*Test,!*IntegrationTest' -Dsurefire.failIfNoSpecifiedTests=false -Dgpg.skip=true 2>&1 | grep -E 'Tests run:|FAIL|ERROR|BUILD' | tail -15`
Expected: `AasSuperpathProfileTest` 2 tests pass, all other unit tests still pass; `BUILD SUCCESS`.

- [ ] **Step 6: Commit**

```bash
git add aas.clients.shell-service/src/main/java/org/eclipse/slm/aas/clients/shellservice/AasSuperpathProfile.java \
        aas.clients.shell-service/src/main/java/org/eclipse/slm/aas/clients/shellservice/AasServiceClient.java \
        aas.clients.shell-service/src/test/java/org/eclipse/slm/aas/clients/shellservice/AasSuperpathProfileTest.java
git commit -m "feat(clients-shell-service): Add superpath profiles for bound shell clients"
```

---

### Task 4: `AasEndpoints` (replaces `AasRepositoryClientFactory.FromShellDescriptor`)

**Files:**
- Create: `aas.clients.shell-service/src/main/java/org/eclipse/slm/aas/clients/shellservice/AasEndpoints.java`
- Test: `aas.clients.shell-service/src/test/java/org/eclipse/slm/aas/clients/shellservice/AasEndpointsTest.java`

- [ ] **Step 1: Write the failing test**

`aas.clients.shell-service/src/test/java/org/eclipse/slm/aas/clients/shellservice/AasEndpointsTest.java`:

```java
package org.eclipse.slm.aas.clients.shellservice;

import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import org.eclipse.digitaltwin.aas4j.v3.model.AssetAdministrationShellDescriptor;
import org.eclipse.digitaltwin.aas4j.v3.model.Endpoint;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultAssetAdministrationShellDescriptor;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultEndpoint;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultProtocolInformation;
import org.eclipse.slm.aas.clients.core.auth.BearerTokenAuthRequestInterceptor;
import org.eclipse.slm.aas.clients.core.version.ApiVersion;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import java.util.List;

import static com.github.tomakehurst.wiremock.client.WireMock.*;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.eclipse.slm.aas.clients.shellservice.Shells.*;

class AasEndpointsTest {

    @RegisterExtension
    static WireMockExtension wm = WireMockExtension.newInstance().options(wireMockConfig().dynamicPort()).build();

    @Test
    void bindsServiceAndRepositoryShells() {
        assertThat(AasEndpoints.forUrl("http://h/api/aas/", ApiVersion.V3_0, null).shellUrl())
                .isEqualTo("http://h/api/aas");
        var inRepository = AasEndpoints.forUrl("http://h/api/shells/QQ", ApiVersion.V3_1, null);
        assertThat(inRepository.baseUrl()).isEqualTo("http://h/api");
        assertThat(inRepository.shellUrl()).isEqualTo("http://h/api/shells/QQ");
        assertThat(inRepository.submodel(SUBMODEL_ID).submodelUrl())
                .isEqualTo("http://h/api/shells/QQ/submodels/" + SUBMODEL_ID_B64);
        assertThat(inRepository.activeProfiles().isUnrestricted()).isTrue();
        for (var url : List.of("http://h/shells", "http://h/shells/QQ/submodels/YQ", "http://h/aas?x=1", "/aas")) {
            assertThatThrownBy(() -> AasEndpoints.forUrl(url, ApiVersion.V3_0, null))
                    .as(url).isInstanceOf(IllegalArgumentException.class);
        }
    }

    @Test
    void descriptorPrefersAasInterfaceAndTakesItsVersion() {
        wm.stubFor(get("/repo/shells/QQ").willReturn(okJson(shellJson(SHELL_ID, "shell"))));
        var descriptor = descriptor(
                endpoint("SUBMODEL-3.1", "http://other/submodels/YQ"),
                endpoint("AAS-3.0", wm.baseUrl() + "/repo/shells/QQ"));

        var client = AasEndpoints.forDescriptor(descriptor, new BearerTokenAuthRequestInterceptor("t0k"));

        assertThat(client.getAssetAdministrationShell().getId()).isEqualTo(SHELL_ID);
        assertThat(client.apiVersion()).isEqualTo(ApiVersion.V3_0);
        assertThat(AasEndpoints.apiVersion("AAS-REPOSITORY-3.1")).isEqualTo(ApiVersion.V3_1);
        assertThat(AasEndpoints.apiVersion(null)).isEqualTo(ApiVersion.latest());
        assertThatThrownBy(() -> AasEndpoints.forDescriptor(descriptor(), null))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining(SHELL_ID);
        wm.verify(getRequestedFor(urlEqualTo("/repo/shells/QQ")).withHeader("Authorization", equalTo("Bearer t0k")));
    }

    private static AssetAdministrationShellDescriptor descriptor(Endpoint... endpoints) {
        return new DefaultAssetAdministrationShellDescriptor.Builder().id(SHELL_ID).endpoints(List.of(endpoints))
                .build();
    }

    private static Endpoint endpoint(String iface, String href) {
        return new DefaultEndpoint.Builder()._interface(iface)
                .protocolInformation(new DefaultProtocolInformation.Builder().href(href).build())
                .build();
    }
}
```

- [ ] **Step 2: Run the test to verify it fails**

Run: `mvn -pl aas.clients.shell-service -am test -Dtest='AasEndpointsTest' -Dsurefire.failIfNoSpecifiedTests=false -Dgpg.skip=true 2>&1 | grep -E 'Tests run:|FAIL|ERROR|BUILD' | tail -15`
Expected: `COMPILATION ERROR` — `cannot find symbol … AasEndpoints`.

- [ ] **Step 3: Implement**

`aas.clients.shell-service/src/main/java/org/eclipse/slm/aas/clients/shellservice/AasEndpoints.java`:

```java
package org.eclipse.slm.aas.clients.shellservice;

import org.eclipse.digitaltwin.aas4j.v3.model.AssetAdministrationShellDescriptor;
import org.eclipse.digitaltwin.aas4j.v3.model.Endpoint;
import org.eclipse.slm.aas.clients.core.auth.AuthRequestInterceptor;
import org.eclipse.slm.aas.clients.core.http.AasClientConfig;
import org.eclipse.slm.aas.clients.core.profile.ActiveProfiles;
import org.eclipse.slm.aas.clients.core.version.ApiVersion;

import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * Creates an {@link AasServiceClient} for the shell endpoint in a shell descriptor, whether the shell is hosted by a
 * standalone AAS Service ({@code {root}/aas}) or an AAS Repository ({@code {root}/shells/{b64}}). This replaces the
 * old {@code AasRepositoryClientFactory.FromShellDescriptor}. {@code /description} and {@code /serialization} of the
 * returned client go to {@code root}. The client is unrestricted (no profile check, no request on creation); its
 * API version comes from the endpoint's {@code interface} (e.g. {@code AAS-3.0} → V3.0) or the latest version.
 *
 * <pre>{@code
 * var info = AasEndpoints.forDescriptor(descriptor, auth).getAssetInformation();
 * }</pre>
 */
public final class AasEndpoints {

    private static final Pattern SHELL_URL = Pattern.compile("^(.+?)(/shells/[^/?#]+|/aas)$");
    private static final Pattern INTERFACE_VERSION = Pattern.compile("^AAS(?:-[A-Z]+)*-(\\d+)\\.(\\d+)$");

    private AasEndpoints() {
    }

    /**
     * Client for the shell of {@code descriptor}. Uses the first endpoint whose {@code interface} starts with
     * {@code AAS}, otherwise the first endpoint with an {@code href}.
     *
     * @param descriptor the shell descriptor, e.g. from a registry
     * @param auth       authentication for the shell's server, or {@code null}
     * @return an unrestricted client bound to the shell
     * @throws IllegalArgumentException if the descriptor has no endpoint with an {@code href}, or the {@code href}
     *                                  is not one of the supported forms
     */
    public static AasServiceClient forDescriptor(AssetAdministrationShellDescriptor descriptor,
                                                 AuthRequestInterceptor auth) {
        Objects.requireNonNull(descriptor, "descriptor");
        var endpoints = descriptor.getEndpoints() == null ? List.<Endpoint>of() : descriptor.getEndpoints();
        var endpoint = endpoints.stream()
                .filter(AasEndpoints::hasHref)
                .filter(e -> e.get_interface() != null && e.get_interface().toUpperCase(Locale.ROOT).startsWith("AAS"))
                .findFirst()
                .or(() -> endpoints.stream().filter(AasEndpoints::hasHref).findFirst())
                .orElseThrow(() -> new IllegalArgumentException(
                        "Shell descriptor " + descriptor.getId() + " has no endpoint with an href"));
        return forUrl(endpoint.getProtocolInformation().getHref(), apiVersion(endpoint.get_interface()), auth);
    }

    /**
     * Client for the shell at {@code shellUrl}.
     *
     * @param shellUrl   the URL of the shell itself: {@code {root}/aas} or {@code {root}/shells/{b64}}
     * @param apiVersion the API version of the server
     * @param auth       authentication for the shell's server, or {@code null}
     * @return an unrestricted client bound to the shell
     * @throws IllegalArgumentException if the URL is not one of the supported forms
     */
    public static AasServiceClient forUrl(String shellUrl, ApiVersion apiVersion, AuthRequestInterceptor auth) {
        Objects.requireNonNull(shellUrl, "shellUrl");
        Objects.requireNonNull(apiVersion, "apiVersion");
        var url = shellUrl.trim().replaceAll("/+$", "");
        var matcher = SHELL_URL.matcher(url);
        if (url.contains("?") || url.contains("#") || !matcher.matches()) {
            throw new IllegalArgumentException("Not a shell URL: '" + shellUrl
                    + "'; expected {root}/aas or {root}/shells/{id}");
        }
        var rootConfig = new AasClientConfig(matcher.group(1), auth, false, null, null, apiVersion, null);
        return AasServiceClient.boundTo(rootConfig, matcher.group(2), ActiveProfiles.unrestricted(apiVersion));
    }

    private static boolean hasHref(Endpoint endpoint) {
        return endpoint != null && endpoint.getProtocolInformation() != null
                && endpoint.getProtocolInformation().getHref() != null
                && !endpoint.getProtocolInformation().getHref().isBlank();
    }

    /** {@code AAS-3.0} → V3.0; anything else → the latest version. */
    static ApiVersion apiVersion(String endpointInterface) {
        if (endpointInterface == null) {
            return ApiVersion.latest();
        }
        var matcher = INTERFACE_VERSION.matcher(endpointInterface.trim().toUpperCase(Locale.ROOT));
        if (!matcher.matches()) {
            return ApiVersion.latest();
        }
        return ApiVersion.of(Integer.parseInt(matcher.group(1)), Integer.parseInt(matcher.group(2)))
                .orElse(ApiVersion.latest());
    }
}
```

- [ ] **Step 4: Run the module's tests**

Run: `mvn -pl aas.clients.shell-service -am test -Dsurefire.failIfNoSpecifiedTests=false -Dgpg.skip=true 2>&1 | grep -E 'Tests run:|FAIL|ERROR|BUILD' | tail -15`
Expected: `aas.clients.shell-service` 31 tests pass (27 before this plan + 2 + 2), including the integration test (needs Docker); `BUILD SUCCESS`.

- [ ] **Step 5: Commit**

```bash
git add aas.clients.shell-service/src/main/java/org/eclipse/slm/aas/clients/shellservice/AasEndpoints.java \
        aas.clients.shell-service/src/test/java/org/eclipse/slm/aas/clients/shellservice/AasEndpointsTest.java
git commit -m "feat(clients-shell-service): Bind clients to shell descriptors and URLs"
```

---

### Task 5: Module `aas.clients.submodel-repository`, operations and profiles

**Files:**
- Modify: `pom.xml`
- Create: `aas.clients.submodel-repository/pom.xml`
- Create: `aas.clients.submodel-repository/src/main/java/org/eclipse/slm/aas/clients/submodelrepository/SubmodelRepositoryOperation.java`
- Create: `aas.clients.submodel-repository/src/main/java/org/eclipse/slm/aas/clients/submodelrepository/SubmodelRepositoryProfile.java`
- Test: `aas.clients.submodel-repository/src/test/java/org/eclipse/slm/aas/clients/submodelrepository/SubmodelRepositoryProfileTest.java`

- [ ] **Step 1: Create the module**

In the root `pom.xml`, in `<modules>`, directly after `<module>aas.clients.submodel-registry</module>`, add:

```xml
        <module>aas.clients.submodel-repository</module>
```

Create `aas.clients.submodel-repository/pom.xml`:

`aas.clients.submodel-repository/pom.xml`:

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

    <artifactId>aas.clients.submodel-repository</artifactId>
    <packaging>jar</packaging>

    <name>Eclipse SLM AAS SDK Clients - Submodel Repository</name>
    <description>Client for the AAS Submodel Repository Service API (V3.0 - V3.2).</description>

    <dependencies>
        <dependency>
            <groupId>org.eclipse.slm</groupId>
            <artifactId>aas.clients.core</artifactId>
            <version>${project.version}</version>
        </dependency>
        <!-- The /submodels/{id} superpath is the Submodel Service API -->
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

The SwaggerHub counts in `operationCountsMatchSwaggerHub` are the union of the repository's own and the superpath operation names (`GENERATE_SERIALIZATION_BY_IDS` is in both) plus `GET /description`.

`aas.clients.submodel-repository/src/test/java/org/eclipse/slm/aas/clients/submodelrepository/SubmodelRepositoryProfileTest.java`:

```java
package org.eclipse.slm.aas.clients.submodelrepository;

import org.eclipse.slm.aas.clients.core.version.ApiVersion;
import org.eclipse.slm.aas.clients.submodelservice.SubmodelServiceOperation;
import org.eclipse.slm.aas.clients.submodelservice.SubmodelServiceProfile;
import org.eclipse.slm.aas.clients.submodelservice.SubmodelSuperpathProfile;
import org.junit.jupiter.api.Test;

import java.util.Arrays;

import static org.assertj.core.api.Assertions.assertThat;
import static org.eclipse.slm.aas.clients.submodelrepository.SubmodelRepositoryProfile.*;

class SubmodelRepositoryProfileTest {

    @Test
    void catalogHasEveryProfileOfEveryVersion() {
        assertThat(Arrays.stream(values()).filter(p -> p.version() == ApiVersion.V3_0)).hasSize(4);
        assertThat(Arrays.stream(values()).filter(p -> p.version() == ApiVersion.V3_1)).hasSize(5);
        assertThat(Arrays.stream(values()).filter(p -> p.version() == ApiVersion.V3_2)).hasSize(7);
        assertThat(SSP_005_V3_1.uri())
                .isEqualTo("https://admin-shell.io/aas/API/3/1/SubmodelRepositoryServiceSpecification/SSP-005");
        assertThat(of(ApiVersion.V3_2, "SSP-007")).contains(SSP_007_V3_2);
        assertThat(of(ApiVersion.V3_0, "SSP-005")).isEmpty();
    }

    @Test
    void fullAndReadMapToTheSubmodelServiceProfileOfTheSameVersion() {
        assertThat(SSP_001_V3_0.submodelProfile()).isEqualTo(SubmodelServiceProfile.SSP_001_V3_0);
        assertThat(SSP_002_V3_1.submodelProfile()).isEqualTo(SubmodelServiceProfile.SSP_002_V3_1);
        assertThat(SSP_001_V3_2.submodelProfile()).isEqualTo(SubmodelServiceProfile.SSP_001_V3_2);
        assertThat(SSP_002_V3_2.submodelProfile()).isEqualTo(SubmodelServiceProfile.SSP_002_V3_2);
    }

    @Test
    void templateProfilesOfferExactlyTheirSuperpathOperations() {
        var template = (SubmodelSuperpathProfile) SSP_003_V3_1.submodelProfile();
        var readTemplate = (SubmodelSuperpathProfile) SSP_004_V3_0.submodelProfile();

        assertThat(template.owner()).isEqualTo(SSP_003_V3_1);
        assertThat(template.uri()).isEqualTo(SSP_003_V3_1.uri());
        assertThat(template.operations()).hasSize(23)
                .contains(SubmodelServiceOperation.PUT_SUBMODEL, SubmodelServiceOperation.PUT_FILE_BY_PATH)
                .doesNotContain(SubmodelServiceOperation.GET_SUBMODEL_VALUE, SubmodelServiceOperation.INVOKE_OPERATION,
                        SubmodelServiceOperation.GET_ALL_SUBMODEL_ELEMENTS_VALUE);
        assertThat(readTemplate.operations()).hasSize(11)
                .allMatch(op -> op.name().startsWith("GET") || op.name().startsWith("GENERATE"));
    }

    @Test
    void querySignatureAndHistoryOfferNothingBelowTheSubmodel() {
        for (var profile : new SubmodelRepositoryProfile[] {SSP_005_V3_1, SSP_005_V3_2, SSP_006_V3_2, SSP_007_V3_2}) {
            assertThat(((SubmodelSuperpathProfile) profile.submodelProfile()).operations()).as(profile.name())
                    .isEmpty();
        }
        assertThat(SSP_005_V3_2.operations()).containsExactly(SubmodelRepositoryOperation.QUERY_SUBMODELS);
        assertThat(SSP_006_V3_2.operations()).hasSize(4);
        assertThat(SSP_007_V3_2.operations()).containsExactly(SubmodelRepositoryOperation.GET_SUBMODEL_BY_ID_AND_DATE);
    }

    @Test
    void operationCountsMatchSwaggerHub() {
        // SwaggerHub operation counts of the latest patch of each version, including GET /description
        assertThat(swaggerHubCount(SSP_001_V3_0)).isEqualTo(45);
        assertThat(swaggerHubCount(SSP_001_V3_1)).isEqualTo(45);
        assertThat(swaggerHubCount(SSP_001_V3_2)).isEqualTo(46);
        assertThat(swaggerHubCount(SSP_002_V3_2)).isEqualTo(23);
        assertThat(swaggerHubCount(SSP_003_V3_2)).isEqualTo(29);
        assertThat(swaggerHubCount(SSP_004_V3_2)).isEqualTo(15);
        assertThat(swaggerHubCount(SSP_005_V3_2)).isEqualTo(2);
        assertThat(swaggerHubCount(SSP_006_V3_2)).isEqualTo(5);
        assertThat(swaggerHubCount(SSP_007_V3_2)).isEqualTo(2);
        assertThat(SubmodelRepositoryOperation.GET_ALL_SUBMODEL_RECENT_CHANGES.since()).isEqualTo(ApiVersion.V3_2);
        assertThat(SubmodelRepositoryOperation.QUERY_SUBMODELS.since()).isEqualTo(ApiVersion.V3_1);
    }

    /** Repository and superpath operations ({@code GenerateSerializationByIds} is in both) plus GET /description. */
    private static int swaggerHubCount(SubmodelRepositoryProfile profile) {
        var names = new java.util.HashSet<String>();
        profile.operations().forEach(op -> names.add(op.name()));
        profile.submodelProfile().operations().forEach(op -> names.add(op.name()));
        return names.size() + 1;
    }
}
```

- [ ] **Step 3: Run the test to verify it fails**

Run: `mvn -pl aas.clients.submodel-repository -am test -Dtest='SubmodelRepositoryProfileTest' -Dsurefire.failIfNoSpecifiedTests=false -Dgpg.skip=true 2>&1 | grep -E 'Tests run:|FAIL|ERROR|BUILD' | tail -15`
Expected: `COMPILATION ERROR` — `cannot find symbol … SubmodelRepositoryProfile`.

- [ ] **Step 4: Implement the operations**

`aas.clients.submodel-repository/src/main/java/org/eclipse/slm/aas/clients/submodelrepository/SubmodelRepositoryOperation.java`:

```java
package org.eclipse.slm.aas.clients.submodelrepository;

import org.eclipse.slm.aas.clients.core.profile.ServiceOperation;
import org.eclipse.slm.aas.clients.core.version.ApiVersion;
import org.eclipse.slm.aas.clients.submodelservice.SubmodelServiceOperation;

import java.util.Collections;
import java.util.EnumSet;
import java.util.Set;

import static org.eclipse.slm.aas.clients.submodelservice.SubmodelServiceOperation.*;

/**
 * Operations of the Submodel Repository Service Specification that are not Submodel Service operations (named after
 * the spec's operationIds). The operations below {@code /submodels/{submodelIdentifier}} that the Submodel Service
 * also has are checked by the {@code SubmodelServiceClient} returned from
 * {@link SubmodelRepositoryClient#submodel(String)}. {@code GET /description} is always allowed and therefore not
 * listed.
 */
public enum SubmodelRepositoryOperation implements ServiceOperation {

    GET_ALL_SUBMODELS(ApiVersion.V3_0),
    GET_ALL_SUBMODELS_METADATA(ApiVersion.V3_0),
    GET_ALL_SUBMODELS_VALUE_ONLY(ApiVersion.V3_0),
    GET_ALL_SUBMODELS_REFERENCE(ApiVersion.V3_0),
    GET_ALL_SUBMODELS_PATH(ApiVersion.V3_0),
    POST_SUBMODEL(ApiVersion.V3_0),
    DELETE_SUBMODEL_BY_ID(ApiVersion.V3_0),
    GENERATE_SERIALIZATION_BY_IDS(ApiVersion.V3_0),
    /** POST /query/submodels (Query profile). */
    QUERY_SUBMODELS(ApiVersion.V3_1),
    /** GET /submodels/$recent-changes (Full profile, V3.2). */
    GET_ALL_SUBMODEL_RECENT_CHANGES(ApiVersion.V3_2),
    /** GET /submodels/{id}/$signed (Signature profile). */
    GET_SUBMODEL_BY_ID_SIGNED(ApiVersion.V3_2),
    /** PUT /submodels/{id}/$signed (Signature profile). */
    PUT_SUBMODEL_BY_ID_SIGNED(ApiVersion.V3_2),
    /** PATCH /submodels/{id}/$signed (Signature profile). */
    PATCH_SUBMODEL_BY_ID_SIGNED(ApiVersion.V3_2),
    /** DELETE /submodels/{id}/$signed (Signature profile). */
    DELETE_SUBMODEL_BY_ID_SIGNED(ApiVersion.V3_2),
    /** GET /submodels/{id}/$history (History profile). */
    GET_SUBMODEL_BY_ID_AND_DATE(ApiVersion.V3_2);

    /** SSP-001 Full, V3.0 and V3.1. */
    static final Set<SubmodelRepositoryOperation> FULL = Collections.unmodifiableSet(EnumSet.of(
            GET_ALL_SUBMODELS, GET_ALL_SUBMODELS_METADATA, GET_ALL_SUBMODELS_VALUE_ONLY, GET_ALL_SUBMODELS_REFERENCE,
            GET_ALL_SUBMODELS_PATH, POST_SUBMODEL, DELETE_SUBMODEL_BY_ID, GENERATE_SERIALIZATION_BY_IDS));

    /** SSP-001 Full, V3.2: adds GET /submodels/$recent-changes. */
    static final Set<SubmodelRepositoryOperation> FULL_V3_2 = Collections.unmodifiableSet(EnumSet.of(
            GET_ALL_SUBMODELS, GET_ALL_SUBMODELS_METADATA, GET_ALL_SUBMODELS_VALUE_ONLY, GET_ALL_SUBMODELS_REFERENCE,
            GET_ALL_SUBMODELS_PATH, POST_SUBMODEL, DELETE_SUBMODEL_BY_ID, GENERATE_SERIALIZATION_BY_IDS,
            GET_ALL_SUBMODEL_RECENT_CHANGES));

    /** SSP-002 Read. */
    static final Set<SubmodelRepositoryOperation> READ = Collections.unmodifiableSet(EnumSet.of(
            GET_ALL_SUBMODELS, GET_ALL_SUBMODELS_METADATA, GET_ALL_SUBMODELS_VALUE_ONLY, GET_ALL_SUBMODELS_REFERENCE,
            GET_ALL_SUBMODELS_PATH, GENERATE_SERIALIZATION_BY_IDS));

    /** SSP-003 Template: no {@code $reference} and {@code $path} of all submodels. */
    static final Set<SubmodelRepositoryOperation> TEMPLATE = Collections.unmodifiableSet(EnumSet.of(
            GET_ALL_SUBMODELS, GET_ALL_SUBMODELS_METADATA, GET_ALL_SUBMODELS_VALUE_ONLY, POST_SUBMODEL,
            DELETE_SUBMODEL_BY_ID, GENERATE_SERIALIZATION_BY_IDS));

    /** SSP-004 Read Template. */
    static final Set<SubmodelRepositoryOperation> READ_TEMPLATE = Collections.unmodifiableSet(EnumSet.of(
            GET_ALL_SUBMODELS, GET_ALL_SUBMODELS_METADATA, GET_ALL_SUBMODELS_VALUE_ONLY,
            GENERATE_SERIALIZATION_BY_IDS));

    /** SSP-005 Query (V3.1+). */
    static final Set<SubmodelRepositoryOperation> QUERY = Collections.unmodifiableSet(EnumSet.of(QUERY_SUBMODELS));

    /** SSP-006 Signature (V3.2). */
    static final Set<SubmodelRepositoryOperation> SIGNATURE = Collections.unmodifiableSet(EnumSet.of(
            GET_SUBMODEL_BY_ID_SIGNED, PUT_SUBMODEL_BY_ID_SIGNED, PATCH_SUBMODEL_BY_ID_SIGNED,
            DELETE_SUBMODEL_BY_ID_SIGNED));

    /** SSP-007 History (V3.2). */
    static final Set<SubmodelRepositoryOperation> HISTORY = Collections.unmodifiableSet(EnumSet.of(
            GET_SUBMODEL_BY_ID_AND_DATE));

    /**
     * Submodel Service operations below {@code /submodels/{id}} in the Template profile (SSP-003): everything except
     * {@code $value}, {@code $reference} and {@code $path} of the whole submodel, the {@code $value},
     * {@code $reference} and {@code $path} lists of all elements, and operation invocation.
     */
    static final Set<SubmodelServiceOperation> TEMPLATE_SUBMODEL = Collections.unmodifiableSet(EnumSet.of(
            GET_SUBMODEL, PUT_SUBMODEL, PATCH_SUBMODEL, GET_SUBMODEL_METADATA, PATCH_SUBMODEL_METADATA,
            GET_ALL_SUBMODEL_ELEMENTS, POST_SUBMODEL_ELEMENT, GET_ALL_SUBMODEL_ELEMENTS_METADATA,
            GET_SUBMODEL_ELEMENT_BY_PATH, POST_SUBMODEL_ELEMENT_BY_PATH, PUT_SUBMODEL_ELEMENT_BY_PATH,
            PATCH_SUBMODEL_ELEMENT_BY_PATH, DELETE_SUBMODEL_ELEMENT_BY_PATH,
            GET_SUBMODEL_ELEMENT_BY_PATH_METADATA, PATCH_SUBMODEL_ELEMENT_BY_PATH_METADATA,
            GET_SUBMODEL_ELEMENT_BY_PATH_VALUE, PATCH_SUBMODEL_ELEMENT_BY_PATH_VALUE,
            GET_SUBMODEL_ELEMENT_BY_PATH_REFERENCE, GET_SUBMODEL_ELEMENT_BY_PATH_PATH,
            GET_FILE_BY_PATH, PUT_FILE_BY_PATH, DELETE_FILE_BY_PATH,
            SubmodelServiceOperation.GENERATE_SERIALIZATION_BY_IDS));

    /** Submodel Service operations below {@code /submodels/{id}} in the Read Template profile (SSP-004). */
    static final Set<SubmodelServiceOperation> READ_TEMPLATE_SUBMODEL = Collections.unmodifiableSet(EnumSet.of(
            GET_SUBMODEL, GET_SUBMODEL_METADATA, GET_ALL_SUBMODEL_ELEMENTS, GET_ALL_SUBMODEL_ELEMENTS_METADATA,
            GET_SUBMODEL_ELEMENT_BY_PATH, GET_SUBMODEL_ELEMENT_BY_PATH_METADATA, GET_SUBMODEL_ELEMENT_BY_PATH_VALUE,
            GET_SUBMODEL_ELEMENT_BY_PATH_REFERENCE, GET_SUBMODEL_ELEMENT_BY_PATH_PATH, GET_FILE_BY_PATH,
            SubmodelServiceOperation.GENERATE_SERIALIZATION_BY_IDS));

    private final ApiVersion since;

    SubmodelRepositoryOperation(ApiVersion since) {
        this.since = since;
    }

    @Override
    public ApiVersion since() {
        return since;
    }
}
```

- [ ] **Step 5: Implement the profiles**

`aas.clients.submodel-repository/src/main/java/org/eclipse/slm/aas/clients/submodelrepository/SubmodelRepositoryProfile.java`:

```java
package org.eclipse.slm.aas.clients.submodelrepository;

import org.eclipse.slm.aas.clients.core.profile.ServiceProfile;
import org.eclipse.slm.aas.clients.core.version.ApiVersion;
import org.eclipse.slm.aas.clients.submodelservice.SubmodelServiceOperation;
import org.eclipse.slm.aas.clients.submodelservice.SubmodelServiceProfile;
import org.eclipse.slm.aas.clients.submodelservice.SubmodelSuperpathProfile;

import java.util.Optional;
import java.util.Set;

/**
 * Profiles of the Submodel Repository Service Specification (SwaggerHub
 * {@code Plattform_i40/SubmodelRepositoryServiceSpecification}): SSP-001 Full, SSP-002 Read, SSP-003 Template,
 * SSP-004 Read Template (V3.0+), SSP-005 Query (V3.1+), SSP-006 Signature and SSP-007 History (V3.2).
 *
 * <p>{@link #operations()} are the repository's own operations; {@link #submodelProfile()} is what the profile
 * offers below {@code /submodels/{id}}, the Submodel Service API.
 */
public enum SubmodelRepositoryProfile implements ServiceProfile {

    /** Full profile, V3.0. */
    SSP_001_V3_0(ApiVersion.V3_0, "SSP-001", SubmodelRepositoryOperation.FULL, SubmodelServiceProfile.SSP_001_V3_0),
    /** Read profile, V3.0. */
    SSP_002_V3_0(ApiVersion.V3_0, "SSP-002", SubmodelRepositoryOperation.READ, SubmodelServiceProfile.SSP_002_V3_0),
    /** Template profile, V3.0. */
    SSP_003_V3_0(ApiVersion.V3_0, "SSP-003", SubmodelRepositoryOperation.TEMPLATE,
            SubmodelRepositoryOperation.TEMPLATE_SUBMODEL),
    /** Read Template profile, V3.0. */
    SSP_004_V3_0(ApiVersion.V3_0, "SSP-004", SubmodelRepositoryOperation.READ_TEMPLATE,
            SubmodelRepositoryOperation.READ_TEMPLATE_SUBMODEL),
    SSP_001_V3_1(ApiVersion.V3_1, "SSP-001", SubmodelRepositoryOperation.FULL, SubmodelServiceProfile.SSP_001_V3_1),
    SSP_002_V3_1(ApiVersion.V3_1, "SSP-002", SubmodelRepositoryOperation.READ, SubmodelServiceProfile.SSP_002_V3_1),
    SSP_003_V3_1(ApiVersion.V3_1, "SSP-003", SubmodelRepositoryOperation.TEMPLATE,
            SubmodelRepositoryOperation.TEMPLATE_SUBMODEL),
    SSP_004_V3_1(ApiVersion.V3_1, "SSP-004", SubmodelRepositoryOperation.READ_TEMPLATE,
            SubmodelRepositoryOperation.READ_TEMPLATE_SUBMODEL),
    /** Query profile, V3.1. */
    SSP_005_V3_1(ApiVersion.V3_1, "SSP-005", SubmodelRepositoryOperation.QUERY, Set.of()),
    /** Full profile, V3.2; adds GET /submodels/$recent-changes. */
    SSP_001_V3_2(ApiVersion.V3_2, "SSP-001", SubmodelRepositoryOperation.FULL_V3_2,
            SubmodelServiceProfile.SSP_001_V3_2),
    SSP_002_V3_2(ApiVersion.V3_2, "SSP-002", SubmodelRepositoryOperation.READ, SubmodelServiceProfile.SSP_002_V3_2),
    SSP_003_V3_2(ApiVersion.V3_2, "SSP-003", SubmodelRepositoryOperation.TEMPLATE,
            SubmodelRepositoryOperation.TEMPLATE_SUBMODEL),
    SSP_004_V3_2(ApiVersion.V3_2, "SSP-004", SubmodelRepositoryOperation.READ_TEMPLATE,
            SubmodelRepositoryOperation.READ_TEMPLATE_SUBMODEL),
    SSP_005_V3_2(ApiVersion.V3_2, "SSP-005", SubmodelRepositoryOperation.QUERY, Set.of()),
    /** Signature profile, V3.2. */
    SSP_006_V3_2(ApiVersion.V3_2, "SSP-006", SubmodelRepositoryOperation.SIGNATURE, Set.of()),
    /** History profile, V3.2. */
    SSP_007_V3_2(ApiVersion.V3_2, "SSP-007", SubmodelRepositoryOperation.HISTORY, Set.of());

    public static final String SPECIFICATION_NAME = "SubmodelRepositoryServiceSpecification";

    private final ApiVersion version;
    private final String profileId;
    private final Set<SubmodelRepositoryOperation> operations;
    private final ServiceProfile submodelProfile;

    /** A profile whose {@code /submodels/{id}} superpath is exactly a Submodel Service profile. */
    SubmodelRepositoryProfile(ApiVersion version, String profileId, Set<SubmodelRepositoryOperation> operations,
                              SubmodelServiceProfile submodelProfile) {
        this.version = version;
        this.profileId = profileId;
        this.operations = operations;
        this.submodelProfile = submodelProfile;
    }

    /** A profile whose {@code /submodels/{id}} superpath offers another set of Submodel Service operations. */
    SubmodelRepositoryProfile(ApiVersion version, String profileId, Set<SubmodelRepositoryOperation> operations,
                              Set<SubmodelServiceOperation> submodelOperations) {
        this.version = version;
        this.profileId = profileId;
        this.operations = operations;
        this.submodelProfile = new SubmodelSuperpathProfile(this, submodelOperations);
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
    public Set<SubmodelRepositoryOperation> operations() {
        return operations;
    }

    /**
     * The profile that applies below {@code /submodels/{id}}: the Submodel Service profile of the same version for
     * Full (SSP-001 → SSP-001) and Read (SSP-002 → SSP-002), whose operation sets are identical there; otherwise a
     * {@link SubmodelSuperpathProfile} with exactly the Submodel Service operations of this profile (Template and
     * Read Template), or none (Query, Signature, History).
     */
    public ServiceProfile submodelProfile() {
        return submodelProfile;
    }

    /** The profile with this version and id, e.g. {@code (V3_1, "SSP-002")}. */
    public static Optional<SubmodelRepositoryProfile> of(ApiVersion version, String profileId) {
        for (var profile : values()) {
            if (profile.version == version && profile.profileId.equals(profileId)) {
                return Optional.of(profile);
            }
        }
        return Optional.empty();
    }
}
```

- [ ] **Step 6: Run the test to verify it passes**

Run: `mvn -pl aas.clients.submodel-repository -am test -Dtest='SubmodelRepositoryProfileTest' -Dsurefire.failIfNoSpecifiedTests=false -Dgpg.skip=true 2>&1 | grep -E 'Tests run:|FAIL|ERROR|BUILD' | tail -15`
Expected: 5 tests pass; `BUILD SUCCESS`.

- [ ] **Step 7: Commit**

```bash
git add pom.xml aas.clients.submodel-repository/pom.xml \
        aas.clients.submodel-repository/src/main/java/org/eclipse/slm/aas/clients/submodelrepository/SubmodelRepositoryOperation.java \
        aas.clients.submodel-repository/src/main/java/org/eclipse/slm/aas/clients/submodelrepository/SubmodelRepositoryProfile.java \
        aas.clients.submodel-repository/src/test/java/org/eclipse/slm/aas/clients/submodelrepository/SubmodelRepositoryProfileTest.java
git commit -m "feat(clients-submodel-repository): Add module with operations and profiles"
```

---

### Task 6: Feign binding, result types, filters and `SubmodelNotFoundException`

**Files:**
- Create: `aas.clients.submodel-repository/src/main/java/org/eclipse/slm/aas/clients/submodelrepository/SubmodelRepositoryApi.java`
- Create: `aas.clients.submodel-repository/src/main/java/org/eclipse/slm/aas/clients/submodelrepository/SubmodelsValueResultDto.java`
- Create: `aas.clients.submodel-repository/src/main/java/org/eclipse/slm/aas/clients/submodelrepository/SubmodelRecentChange.java`
- Create: `aas.clients.submodel-repository/src/main/java/org/eclipse/slm/aas/clients/submodelrepository/SubmodelFilter.java`
- Create: `aas.clients.submodel-repository/src/main/java/org/eclipse/slm/aas/clients/submodelrepository/SubmodelRecentChangesFilter.java`
- Create: `aas.clients.submodel-repository/src/main/java/org/eclipse/slm/aas/clients/submodelrepository/SubmodelNotFoundException.java`

These types have no behaviour of their own beyond what the client tests in Tasks 7 – 9 exercise (request shapes, filter validation, the two `$value` result forms).

- [ ] **Step 1: Create the Feign interface**

`aas.clients.submodel-repository/src/main/java/org/eclipse/slm/aas/clients/submodelrepository/SubmodelRepositoryApi.java`:

```java
package org.eclipse.slm.aas.clients.submodelrepository;

import feign.Headers;
import feign.Param;
import feign.RequestLine;
import org.eclipse.digitaltwin.aas4j.v3.model.Reference;
import org.eclipse.digitaltwin.aas4j.v3.model.Submodel;
import org.eclipse.slm.aas.clients.core.paging.PagedResultDto;
import org.eclipse.slm.aas.clients.core.query.AasQuery;
import org.eclipse.slm.aas.clients.core.query.QueryResultDto;

/**
 * Raw HTTP binding of the repository's own endpoints (everything below {@code /submodels/{id}} that is Submodel
 * Service API is served by the bound {@code SubmodelServiceClient}). Identifiers and {@code semanticId} are already
 * Base64URL-encoded; unset query parameters ({@code null}) are not sent. Use {@link SubmodelRepositoryClient}.
 */
interface SubmodelRepositoryApi {

    // --- All submodels ----------------------------------------------------------------------------

    @RequestLine("GET /submodels?semanticId={semanticId}&idShort={idShort}&limit={limit}&cursor={cursor}"
            + "&level={level}&extent={extent}")
    PagedResultDto<Submodel> getAllSubmodels(@Param("semanticId") String semanticId,
                                             @Param("idShort") String idShort,
                                             @Param("limit") Integer limit,
                                             @Param("cursor") String cursor,
                                             @Param("level") String level,
                                             @Param("extent") String extent);

    @RequestLine("GET /submodels/$metadata?semanticId={semanticId}&idShort={idShort}&limit={limit}&cursor={cursor}")
    PagedResultDto<Submodel> getAllSubmodelsMetadata(@Param("semanticId") String semanticId,
                                                     @Param("idShort") String idShort,
                                                     @Param("limit") Integer limit,
                                                     @Param("cursor") String cursor);

    @RequestLine("GET /submodels/$value?semanticId={semanticId}&idShort={idShort}&limit={limit}&cursor={cursor}"
            + "&level={level}&extent={extent}")
    SubmodelsValueResultDto getAllSubmodelsValueOnly(@Param("semanticId") String semanticId,
                                                     @Param("idShort") String idShort,
                                                     @Param("limit") Integer limit,
                                                     @Param("cursor") String cursor,
                                                     @Param("level") String level,
                                                     @Param("extent") String extent);

    @RequestLine("GET /submodels/$reference?semanticId={semanticId}&idShort={idShort}&limit={limit}&cursor={cursor}")
    PagedResultDto<Reference> getAllSubmodelsReference(@Param("semanticId") String semanticId,
                                                       @Param("idShort") String idShort,
                                                       @Param("limit") Integer limit,
                                                       @Param("cursor") String cursor);

    @RequestLine("GET /submodels/$path?semanticId={semanticId}&idShort={idShort}&limit={limit}&cursor={cursor}"
            + "&level={level}")
    PagedResultDto<String> getAllSubmodelsPath(@Param("semanticId") String semanticId,
                                               @Param("idShort") String idShort,
                                               @Param("limit") Integer limit,
                                               @Param("cursor") String cursor,
                                               @Param("level") String level);

    @RequestLine("POST /submodels")
    @Headers("Content-Type: application/json")
    Submodel postSubmodel(Submodel submodel);

    @RequestLine("DELETE /submodels/{submodelIdentifier}")
    void deleteSubmodelById(@Param("submodelIdentifier") String submodelIdentifier);

    // --- Recent changes (V3.2) and query (V3.1+) ----------------------------------------------------

    @RequestLine("GET /submodels/$recent-changes?semanticId={semanticId}&createdFrom={createdFrom}"
            + "&updatedFrom={updatedFrom}&limit={limit}&cursor={cursor}")
    PagedResultDto<SubmodelRecentChange> getAllSubmodelRecentChanges(@Param("semanticId") String semanticId,
                                                                     @Param("createdFrom") String createdFrom,
                                                                     @Param("updatedFrom") String updatedFrom,
                                                                     @Param("limit") Integer limit,
                                                                     @Param("cursor") String cursor);

    @RequestLine("POST /query/submodels?limit={limit}&cursor={cursor}")
    @Headers("Content-Type: application/json")
    QueryResultDto querySubmodels(@Param("limit") Integer limit, @Param("cursor") String cursor, AasQuery query);

    // --- Signature and history (V3.2) ---------------------------------------------------------------

    @RequestLine("GET /submodels/{submodelIdentifier}/$signed")
    @Headers("Accept: text/plain")
    String getSubmodelByIdSigned(@Param("submodelIdentifier") String submodelIdentifier);

    @RequestLine("PUT /submodels/{submodelIdentifier}/$signed")
    @Headers("Content-Type: application/json")
    void putSubmodelByIdSigned(@Param("submodelIdentifier") String submodelIdentifier, Submodel submodel);

    @RequestLine("PATCH /submodels/{submodelIdentifier}/$signed")
    @Headers("Content-Type: application/json")
    void patchSubmodelByIdSigned(@Param("submodelIdentifier") String submodelIdentifier, Submodel submodel);

    @RequestLine("DELETE /submodels/{submodelIdentifier}/$signed")
    void deleteSubmodelByIdSigned(@Param("submodelIdentifier") String submodelIdentifier);

    @RequestLine("GET /submodels/{submodelIdentifier}/$history?date={date}&level={level}&extent={extent}")
    Submodel getSubmodelByIdAndDate(@Param("submodelIdentifier") String submodelIdentifier,
                                    @Param("date") String date,
                                    @Param("level") String level,
                                    @Param("extent") String extent);
}
```

- [ ] **Step 2: Create the result types**

`aas.clients.submodel-repository/src/main/java/org/eclipse/slm/aas/clients/submodelrepository/SubmodelsValueResultDto.java`:

```java
package org.eclipse.slm.aas.clients.submodelrepository;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import org.eclipse.slm.aas.clients.core.paging.Page;
import org.eclipse.slm.aas.clients.core.paging.PagingMetadata;
import org.eclipse.slm.aas.clients.core.valueonly.ValueNode;
import org.eclipse.slm.aas.clients.core.valueonly.ValueOnly;

import java.util.List;
import java.util.Optional;

/**
 * Wire format of {@code GetSubmodelsValueResult}. Servers send {@code result} as a list of submodel values; the
 * schema declares a single {@code SubmodelValue} (a spec error), so an object is read as a page with one item.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
record SubmodelsValueResultDto(@JsonProperty("paging_metadata") PagingMetadata pagingMetadata,
                               @JsonProperty("result") ValueOnly result) {

    Page<ValueOnly> toPage() {
        var cursor = Optional.ofNullable(pagingMetadata).map(PagingMetadata::cursor).filter(c -> !c.isBlank());
        List<ValueOnly> items;
        if (result == null || result.root().isNull()) {
            items = List.of();
        } else if (result.root() instanceof ValueNode.ListValue list) {
            items = list.items().stream().map(ValueOnly::of).toList();
        } else {
            items = List.of(result);
        }
        return new Page<>(items, cursor);
    }
}
```

`aas.clients.submodel-repository/src/main/java/org/eclipse/slm/aas/clients/submodelrepository/SubmodelRecentChange.java`:

```java
package org.eclipse.slm.aas.clients.submodelrepository;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import org.eclipse.digitaltwin.aas4j.v3.model.Reference;

import java.util.List;

/**
 * One entry of {@code GET /submodels/$recent-changes} (V3.2).
 *
 * @param type                    the kind of change as sent by the server (the spec's {@code RecentChangeType}
 *                                schema is missing on SwaggerHub, so its values are not checked)
 * @param id                      identifier of the submodel
 * @param semanticId              semantic id of the submodel, or {@code null}
 * @param supplementalSemanticIds supplemental semantic ids; empty if none
 * @param createdAt               creation time as sent by the server (ISO 8601), or {@code null}
 * @param updatedAt               time of the last change as sent by the server (ISO 8601), or {@code null}
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record SubmodelRecentChange(@JsonProperty("type") String type,
                                   @JsonProperty("id") String id,
                                   @JsonProperty("semanticId") Reference semanticId,
                                   @JsonProperty("supplementalSemanticIds") List<Reference> supplementalSemanticIds,
                                   @JsonProperty("createdAt") String createdAt,
                                   @JsonProperty("updatedAt") String updatedAt) {

    public SubmodelRecentChange {
        supplementalSemanticIds = supplementalSemanticIds == null ? List.of() : List.copyOf(supplementalSemanticIds);
    }
}
```

- [ ] **Step 3: Create the filters and the exception**

`aas.clients.submodel-repository/src/main/java/org/eclipse/slm/aas/clients/submodelrepository/SubmodelFilter.java`:

```java
package org.eclipse.slm.aas.clients.submodelrepository;

/**
 * Filter of {@code GET /submodels} and its {@code $metadata}, {@code $value}, {@code $reference} and {@code $path}
 * variants. {@code null} components are not sent.
 *
 * <pre>{@code
 * var filter = SubmodelFilter.none().withSemanticId("https://admin-shell.io/idta/nameplate/3/0/Nameplate");
 * }</pre>
 *
 * @param semanticId only submodels with this semantic id, given as the raw key value (e.g. an IRI); the client
 *                   Base64URL-encodes it. Servers compare it with the keys of the submodel's {@code semanticId}
 *                   (BaSyx milestone-15 matches any key). {@code null} for all
 * @param idShort    only submodels with this idShort, or {@code null} for all (BaSyx milestone-15 ignores it)
 */
public record SubmodelFilter(String semanticId, String idShort) {

    public SubmodelFilter {
        if (semanticId != null && semanticId.isBlank()) {
            throw new IllegalArgumentException("semanticId must not be blank");
        }
        if (idShort != null && idShort.isBlank()) {
            throw new IllegalArgumentException("idShort must not be blank");
        }
    }

    /** No filter: all submodels. */
    public static SubmodelFilter none() {
        return new SubmodelFilter(null, null);
    }

    /** Returns a copy with the given (raw) semantic id. */
    public SubmodelFilter withSemanticId(String semanticId) {
        return new SubmodelFilter(semanticId, idShort);
    }

    /** Returns a copy with the given idShort. */
    public SubmodelFilter withIdShort(String idShort) {
        return new SubmodelFilter(semanticId, idShort);
    }
}
```

`aas.clients.submodel-repository/src/main/java/org/eclipse/slm/aas/clients/submodelrepository/SubmodelRecentChangesFilter.java`:

```java
package org.eclipse.slm.aas.clients.submodelrepository;

import java.time.Instant;

/**
 * Filter of {@code GET /submodels/$recent-changes} (V3.2). {@code null} components are not sent.
 *
 * @param semanticId  only submodels with this semantic id (raw key value; the client Base64URL-encodes it), or
 *                    {@code null}
 * @param createdFrom only submodels created at or after this instant, or {@code null}
 * @param updatedFrom only submodels updated at or after this instant, or {@code null}
 */
public record SubmodelRecentChangesFilter(String semanticId, Instant createdFrom, Instant updatedFrom) {

    public SubmodelRecentChangesFilter {
        if (semanticId != null && semanticId.isBlank()) {
            throw new IllegalArgumentException("semanticId must not be blank");
        }
    }

    /** No filter: all recently changed submodels. */
    public static SubmodelRecentChangesFilter none() {
        return new SubmodelRecentChangesFilter(null, null, null);
    }

    /** Returns a copy with the given (raw) semantic id. */
    public SubmodelRecentChangesFilter withSemanticId(String semanticId) {
        return new SubmodelRecentChangesFilter(semanticId, createdFrom, updatedFrom);
    }

    /** Returns a copy with the given created-from bound. */
    public SubmodelRecentChangesFilter withCreatedFrom(Instant createdFrom) {
        return new SubmodelRecentChangesFilter(semanticId, createdFrom, updatedFrom);
    }

    /** Returns a copy with the given updated-from bound. */
    public SubmodelRecentChangesFilter withUpdatedFrom(Instant updatedFrom) {
        return new SubmodelRecentChangesFilter(semanticId, createdFrom, updatedFrom);
    }
}
```

`aas.clients.submodel-repository/src/main/java/org/eclipse/slm/aas/clients/submodelrepository/SubmodelNotFoundException.java`:

```java
package org.eclipse.slm.aas.clients.submodelrepository;

import org.eclipse.slm.aas.clients.core.error.NotFoundException;

/**
 * Thrown when the repository answers 404 for an operation addressing one submodel by id (get, put, delete, or the
 * PUT fallback of upsert). Carries the requested submodel id. Operations of the bound client returned by
 * {@link SubmodelRepositoryClient#submodel(String)} throw the Submodel Service exceptions instead.
 */
public class SubmodelNotFoundException extends NotFoundException {

    private final String submodelId;

    /**
     * @param submodelId the (raw, not encoded) id of the submodel that was not found
     * @param source     the underlying 404 error; its status, messages and cause are preserved
     */
    public SubmodelNotFoundException(String submodelId, NotFoundException source) {
        super("Submodel '" + submodelId + "' not found", source);
        this.submodelId = submodelId;
    }

    /** @return the raw (not encoded) id of the submodel that was not found */
    public String getSubmodelId() {
        return submodelId;
    }
}
```

- [ ] **Step 4: Compile**

Run: `mvn -pl aas.clients.submodel-repository -am test-compile -Dgpg.skip=true -q 2>&1 | tail -20`
Expected: no output (success).

- [ ] **Step 5: Commit**

```bash
git add aas.clients.submodel-repository/src/main/java/org/eclipse/slm/aas/clients/submodelrepository/SubmodelRepositoryApi.java \
        aas.clients.submodel-repository/src/main/java/org/eclipse/slm/aas/clients/submodelrepository/SubmodelsValueResultDto.java \
        aas.clients.submodel-repository/src/main/java/org/eclipse/slm/aas/clients/submodelrepository/SubmodelRecentChange.java \
        aas.clients.submodel-repository/src/main/java/org/eclipse/slm/aas/clients/submodelrepository/SubmodelFilter.java \
        aas.clients.submodel-repository/src/main/java/org/eclipse/slm/aas/clients/submodelrepository/SubmodelRecentChangesFilter.java \
        aas.clients.submodel-repository/src/main/java/org/eclipse/slm/aas/clients/submodelrepository/SubmodelNotFoundException.java
git commit -m "feat(clients-submodel-repository): Add Feign binding, result types and filters"
```

---

### Task 7: `SubmodelRepositoryClient`

**Files:**
- Create: `aas.clients.submodel-repository/src/test/java/org/eclipse/slm/aas/clients/submodelrepository/Submodels.java`
- Create: `aas.clients.submodel-repository/src/main/java/org/eclipse/slm/aas/clients/submodelrepository/SubmodelRepositoryClient.java`
- Test: `aas.clients.submodel-repository/src/test/java/org/eclipse/slm/aas/clients/submodelrepository/SubmodelRepositoryClientRequestTest.java`

Base64URL values used by the tests: `urn:x:sm:1` → `dXJuOng6c206MQ`, `urn:x:sm:2` → `dXJuOng6c206Mg`, `urn:x:sem:1` → `dXJuOng6c2VtOjE`.

- [ ] **Step 1: Write the fixtures and the failing test**

`aas.clients.submodel-repository/src/test/java/org/eclipse/slm/aas/clients/submodelrepository/Submodels.java`:

```java
package org.eclipse.slm.aas.clients.submodelrepository;

import org.eclipse.digitaltwin.aas4j.v3.model.DataTypeDefXsd;
import org.eclipse.digitaltwin.aas4j.v3.model.Submodel;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultProperty;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultSubmodel;

/** Test fixtures: aas4j objects and the JSON a server sends for them. */
final class Submodels {

    static final String SUBMODEL_ID = "urn:x:sm:1";
    /** Base64URL of {@link #SUBMODEL_ID}, without padding. */
    static final String SUBMODEL_ID_B64 = "dXJuOng6c206MQ";
    static final String SEMANTIC_ID = "urn:x:sem:1";
    /** Base64URL of {@link #SEMANTIC_ID}, without padding. */
    static final String SEMANTIC_ID_B64 = "dXJuOng6c2VtOjE";

    private Submodels() {
    }

    static Submodel submodel(String id, String idShort) {
        return new DefaultSubmodel.Builder().id(id).idShort(idShort)
                .submodelElements(new DefaultProperty.Builder().idShort("Temp").valueType(DataTypeDefXsd.INT)
                        .value("21").build())
                .build();
    }

    static String submodelJson(String id, String idShort) {
        return """
                {"modelType":"Submodel","id":"%s","idShort":"%s","submodelElements":[
                 {"modelType":"Property","idShort":"Temp","valueType":"xs:int","value":"21"}]}"""
                .formatted(id, idShort);
    }

    static String page(String cursor, String... items) {
        var metadata = cursor == null ? "{}" : "{\"cursor\":\"" + cursor + "\"}";
        return "{\"paging_metadata\":" + metadata + ",\"result\":[" + String.join(",", items) + "]}";
    }
}
```

`aas.clients.submodel-repository/src/test/java/org/eclipse/slm/aas/clients/submodelrepository/SubmodelRepositoryClientRequestTest.java`:

```java
package org.eclipse.slm.aas.clients.submodelrepository;

import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import org.eclipse.digitaltwin.aas4j.v3.model.Submodel;
import org.eclipse.slm.aas.clients.core.auth.BearerTokenAuthRequestInterceptor;
import org.eclipse.slm.aas.clients.core.error.ConflictException;
import org.eclipse.slm.aas.clients.core.error.NotFoundException;
import org.eclipse.slm.aas.clients.core.modifier.Modifiers;
import org.eclipse.slm.aas.clients.core.modifier.Modifiers.Extent;
import org.eclipse.slm.aas.clients.core.modifier.Modifiers.Level;
import org.eclipse.slm.aas.clients.core.paging.PageRequest;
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
import static org.eclipse.slm.aas.clients.submodelrepository.Submodels.*;

class SubmodelRepositoryClientRequestTest {

    @RegisterExtension
    static WireMockExtension wm = WireMockExtension.newInstance().options(wireMockConfig().dynamicPort()).build();

    private static final String NOT_FOUND = "[{\"code\":404,\"messageType\":\"Error\",\"text\":\"not found\"}]";

    private SubmodelRepositoryClient client;

    @BeforeEach
    void setUp() {
        client = SubmodelRepositoryClient.builder(wm.baseUrl()).auth(new BearerTokenAuthRequestInterceptor("t0k"))
                .build();
    }

    // --- Listing ----------------------------------------------------------------------------------

    @Test
    void getAllSubmodelsSendsFilterPagingAndModifiers() {
        wm.stubFor(get(urlPathEqualTo("/submodels")).willReturn(okJson(page("c2", submodelJson(SUBMODEL_ID, "a")))));

        var page = client.getAllSubmodels(SubmodelFilter.none().withSemanticId(SEMANTIC_ID).withIdShort("a"),
                new PageRequest(5, "c1"), Modifiers.of(Level.CORE).withExtent(Extent.WITH_BLOB_VALUE));

        assertThat(page.items()).extracting(Submodel::getId).containsExactly(SUBMODEL_ID);
        assertThat(page.nextCursor()).contains("c2");
        wm.verify(getRequestedFor(urlEqualTo("/submodels?semanticId=" + SEMANTIC_ID_B64
                + "&idShort=a&limit=5&cursor=c1&level=core&extent=withBlobValue"))
                .withHeader("Authorization", equalTo("Bearer t0k")));
    }

    @Test
    void unsetFilterAndModifiersAreNotSent() {
        wm.stubFor(get(urlPathEqualTo("/submodels")).willReturn(okJson(page(null))));

        assertThat(client.getAllSubmodels(PageRequest.unpaged()).items()).isEmpty();
        wm.verify(getRequestedFor(urlEqualTo("/submodels")));
    }

    @Test
    void streamAllSubmodelsFollowsCursorWithFilter() {
        wm.stubFor(get(urlPathEqualTo("/submodels")).withQueryParam("cursor", absent())
                .willReturn(okJson(page("c1", submodelJson(SUBMODEL_ID, "a")))));
        wm.stubFor(get(urlPathEqualTo("/submodels")).withQueryParam("cursor", equalTo("c1"))
                .willReturn(okJson(page(null, submodelJson("urn:x:sm:2", "b")))));

        assertThat(client.streamAllSubmodels(SubmodelFilter.none().withSemanticId(SEMANTIC_ID), 1)
                .map(Submodel::getId)).containsExactly(SUBMODEL_ID, "urn:x:sm:2");
        wm.verify(2, getRequestedFor(urlPathEqualTo("/submodels"))
                .withQueryParam("semanticId", equalTo(SEMANTIC_ID_B64))
                .withQueryParam("limit", equalTo("1")));
    }

    @Test
    void representationPages() {
        wm.stubFor(get(urlPathEqualTo("/submodels/$metadata")).willReturn(okJson(page(null,
                "{\"modelType\":\"Submodel\",\"id\":\"urn:x:sm:1\",\"idShort\":\"a\"}"))));
        wm.stubFor(get(urlPathEqualTo("/submodels/$value")).willReturn(okJson(page("v1",
                "{\"Temp\":21}", "{\"Temp\":22}"))));
        wm.stubFor(get(urlPathEqualTo("/submodels/$reference")).willReturn(okJson(page(null,
                "{\"type\":\"ModelReference\",\"keys\":[{\"type\":\"Submodel\",\"value\":\"urn:x:sm:1\"}]}"))));
        wm.stubFor(get(urlPathEqualTo("/submodels/$path")).willReturn(okJson(page(null, "\"Temp\"", "\"Coll.P\""))));
        var filter = SubmodelFilter.none().withIdShort("a");

        var metadata = client.getAllSubmodelsMetadata(filter, PageRequest.of(2));
        var values = client.getAllSubmodelsValue(filter, PageRequest.unpaged(), Modifiers.of(Level.CORE));
        var references = client.getAllSubmodelsReference(filter, PageRequest.unpaged());
        var paths = client.getAllSubmodelsPath(filter, PageRequest.unpaged(), Modifiers.of(Level.DEEP));

        assertThat(metadata.items()).extracting(Submodel::getId).containsExactly(SUBMODEL_ID);
        assertThat(values.items()).extracting(v -> v.get("Temp").asInt()).containsExactly(21, 22);
        assertThat(values.nextCursor()).contains("v1");
        assertThat(references.items().get(0).getKeys().get(0).getValue()).isEqualTo(SUBMODEL_ID);
        assertThat(paths.items()).containsExactly("Temp", "Coll.P");
        wm.verify(getRequestedFor(urlEqualTo("/submodels/$metadata?idShort=a&limit=2")));
        wm.verify(getRequestedFor(urlEqualTo("/submodels/$value?idShort=a&level=core")));
        wm.verify(getRequestedFor(urlEqualTo("/submodels/$reference?idShort=a")));
        wm.verify(getRequestedFor(urlEqualTo("/submodels/$path?idShort=a&level=deep")));
    }

    @Test
    void valuePageAcceptsTheSingleObjectOfTheSchema() {
        wm.stubFor(get(urlPathEqualTo("/submodels/$value"))
                .willReturn(okJson("{\"paging_metadata\":{},\"result\":{\"Temp\":21}}")));

        var values = client.getAllSubmodelsValue(SubmodelFilter.none(), PageRequest.unpaged());

        assertThat(values.items()).singleElement().satisfies(v -> assertThat(v.get("Temp").asInt()).isEqualTo(21));
    }

    @Test
    void modifiersAndArgumentsAreCheckedBeforeAnyRequest() {
        assertThatThrownBy(() -> client.getAllSubmodelsPath(SubmodelFilter.none(), PageRequest.unpaged(),
                Modifiers.of(Extent.WITH_BLOB_VALUE))).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("extent");
        assertThatThrownBy(() -> client.getAllSubmodels(null, PageRequest.unpaged()))
                .isInstanceOf(NullPointerException.class).hasMessage("filter");
        assertThatThrownBy(() -> SubmodelFilter.none().withSemanticId(" "))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> client.submodel(" ")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> client.deleteSubmodel(null)).isInstanceOf(NullPointerException.class);
        wm.verify(0, anyRequestedFor(anyUrl()));
    }

    // --- One submodel -----------------------------------------------------------------------------

    @Test
    void postGetPutAndDeleteSubmodel() {
        wm.stubFor(post("/submodels").willReturn(aResponse().withStatus(201)
                .withHeader("Content-Type", "application/json").withBody(submodelJson(SUBMODEL_ID, "a"))));
        wm.stubFor(get(urlPathEqualTo("/submodels/" + SUBMODEL_ID_B64)).willReturn(okJson(
                submodelJson(SUBMODEL_ID, "a"))));
        wm.stubFor(put("/submodels/" + SUBMODEL_ID_B64).willReturn(noContent()));
        wm.stubFor(delete("/submodels/" + SUBMODEL_ID_B64).willReturn(noContent()));

        assertThat(client.postSubmodel(submodel(SUBMODEL_ID, "a")).getIdShort()).isEqualTo("a");
        assertThat(client.getSubmodel(SUBMODEL_ID, Modifiers.of(Level.CORE)).getId()).isEqualTo(SUBMODEL_ID);
        client.putSubmodel(submodel(SUBMODEL_ID, "renamed"));
        client.deleteSubmodel(SUBMODEL_ID);

        wm.verify(postRequestedFor(urlEqualTo("/submodels"))
                .withHeader("Content-Type", containing("application/json"))
                .withRequestBody(matchingJsonPath("$.id", equalTo(SUBMODEL_ID))));
        wm.verify(getRequestedFor(urlEqualTo("/submodels/" + SUBMODEL_ID_B64 + "?level=core")));
        wm.verify(putRequestedFor(urlEqualTo("/submodels/" + SUBMODEL_ID_B64))
                .withRequestBody(matchingJsonPath("$.idShort", equalTo("renamed"))));
        wm.verify(deleteRequestedFor(urlEqualTo("/submodels/" + SUBMODEL_ID_B64)));
    }

    @Test
    void notFoundOnOneSubmodelIsSubmodelNotFound() {
        wm.stubFor(any(urlPathMatching("/submodels/" + SUBMODEL_ID_B64 + ".*"))
                .willReturn(aResponse().withStatus(404).withHeader("Content-Type", "application/json")
                        .withBody(NOT_FOUND)));

        assertThatThrownBy(() -> client.getSubmodel(SUBMODEL_ID))
                .isInstanceOfSatisfying(SubmodelNotFoundException.class,
                        e -> assertThat(e.getSubmodelId()).isEqualTo(SUBMODEL_ID));
        assertThat(client.findSubmodel(SUBMODEL_ID)).isEmpty();
        assertThatThrownBy(() -> client.putSubmodel(submodel(SUBMODEL_ID, "a")))
                .isInstanceOf(SubmodelNotFoundException.class);
        assertThatThrownBy(() -> client.deleteSubmodel(SUBMODEL_ID)).isInstanceOf(SubmodelNotFoundException.class);
        // the bound client keeps the Submodel Service mapping
        assertThatThrownBy(() -> client.submodel(SUBMODEL_ID).getSubmodelElement("Temp"))
                .isInstanceOf(SubmodelElementNotFoundException.class);
        assertThatThrownBy(() -> client.submodel(SUBMODEL_ID).getSubmodel())
                .isInstanceOf(NotFoundException.class).isNotInstanceOf(SubmodelNotFoundException.class);
    }

    @Test
    void upsertPostsAndFallsBackToPutOnConflict() {
        wm.stubFor(post("/submodels").willReturn(aResponse().withStatus(409)
                .withHeader("Content-Type", "application/json")
                .withBody("[{\"code\":409,\"messageType\":\"Error\",\"text\":\"duplicate\"}]")));
        wm.stubFor(put("/submodels/" + SUBMODEL_ID_B64).willReturn(noContent()));
        var submodel = submodel(SUBMODEL_ID, "a");

        assertThat(client.upsertSubmodel(submodel)).isSameAs(submodel);
        assertThatThrownBy(() -> client.postSubmodel(submodel)).isInstanceOf(ConflictException.class);
        wm.verify(putRequestedFor(urlEqualTo("/submodels/" + SUBMODEL_ID_B64)));
    }

    @Test
    void boundSubmodelClientUsesTheSuperpath() {
        var prefixed = SubmodelRepositoryClient.builder(wm.baseUrl() + "/api").apiVersion(ApiVersion.V3_1).build();
        wm.stubFor(get(urlPathEqualTo("/api/submodels/" + SUBMODEL_ID_B64 + "/submodel-elements/Temp/$value"))
                .willReturn(okJson("\"21\"")));
        wm.stubFor(patch(urlEqualTo("/api/submodels/" + SUBMODEL_ID_B64 + "/$value")).willReturn(noContent()));

        var bound = prefixed.submodel(SUBMODEL_ID);
        var value = bound.getSubmodelElementValue("Temp");
        bound.patchSubmodelValue(ValueOnly.parse("{\"Temp\":22}"));

        assertThat(value.root().asInt()).isEqualTo(21);
        assertThat(bound.submodelUrl()).isEqualTo(wm.baseUrl() + "/api/submodels/" + SUBMODEL_ID_B64);
        assertThat(bound.apiVersion()).isEqualTo(ApiVersion.V3_1);
        assertThat(bound.activeProfiles().isUnrestricted()).isTrue();
        wm.verify(patchRequestedFor(urlEqualTo("/api/submodels/" + SUBMODEL_ID_B64 + "/$value"))
                .withRequestBody(equalToJson("{\"Temp\":22}")));
    }

    @Test
    void serializationGoesToTheRepositoryRoot() {
        wm.stubFor(get(urlPathEqualTo("/serialization")).willReturn(aResponse().withStatus(200)
                .withHeader("Content-Type", "application/json").withBody("{}")));

        var json = client.generateSerialization(List.of(), List.of(SUBMODEL_ID, "urn:x:sm:2"), false,
                SerializationFormat.JSON);

        assertThat(json.content()).asString(StandardCharsets.UTF_8).isEqualTo("{}");
        wm.verify(getRequestedFor(urlEqualTo("/serialization?submodelIds=" + SUBMODEL_ID_B64
                + "&submodelIds=dXJuOng6c206Mg&includeConceptDescriptions=false"))
                .withHeader("Accept", equalTo("application/json")));
    }
}
```

- [ ] **Step 2: Run the test to verify it fails**

Run: `mvn -pl aas.clients.submodel-repository -am test -Dtest='SubmodelRepositoryClientRequestTest' -Dsurefire.failIfNoSpecifiedTests=false -Dgpg.skip=true 2>&1 | grep -E 'Tests run:|FAIL|ERROR|BUILD' | tail -15`
Expected: `COMPILATION ERROR` — `cannot find symbol … SubmodelRepositoryClient`.

- [ ] **Step 3: Implement the client**

The client contains all repository operations, including query, recent changes, signature and history; Tasks 8 and 9 pin those and the profile behaviour with further tests.

`aas.clients.submodel-repository/src/main/java/org/eclipse/slm/aas/clients/submodelrepository/SubmodelRepositoryClient.java`:

```java
package org.eclipse.slm.aas.clients.submodelrepository;

import org.eclipse.digitaltwin.aas4j.v3.model.Reference;
import org.eclipse.digitaltwin.aas4j.v3.model.Submodel;
import org.eclipse.slm.aas.clients.core.attachment.Attachment;
import org.eclipse.slm.aas.clients.core.client.AbstractAasClient;
import org.eclipse.slm.aas.clients.core.client.AbstractAasClientBuilder;
import org.eclipse.slm.aas.clients.core.error.AasClientException;
import org.eclipse.slm.aas.clients.core.error.ConflictException;
import org.eclipse.slm.aas.clients.core.error.NotFoundException;
import org.eclipse.slm.aas.clients.core.http.AasClientConfig;
import org.eclipse.slm.aas.clients.core.http.AasFeignClientFactory;
import org.eclipse.slm.aas.clients.core.http.IdEncoder;
import org.eclipse.slm.aas.clients.core.http.ModifierChecks;
import org.eclipse.slm.aas.clients.core.modifier.Modifiers;
import org.eclipse.slm.aas.clients.core.modifier.Modifiers.Level;
import org.eclipse.slm.aas.clients.core.paging.Page;
import org.eclipse.slm.aas.clients.core.paging.PageRequest;
import org.eclipse.slm.aas.clients.core.paging.Pages;
import org.eclipse.slm.aas.clients.core.profile.ActiveProfiles;
import org.eclipse.slm.aas.clients.core.profile.OperationNotSupportedByProfileException;
import org.eclipse.slm.aas.clients.core.query.AasQuery;
import org.eclipse.slm.aas.clients.core.query.QueryPage;
import org.eclipse.slm.aas.clients.core.serialization.SerializationApi;
import org.eclipse.slm.aas.clients.core.serialization.SerializationFormat;
import org.eclipse.slm.aas.clients.core.valueonly.ValueOnly;
import org.eclipse.slm.aas.clients.submodelservice.SubmodelServiceClient;
import org.eclipse.slm.aas.clients.submodelservice.SubmodelServiceOperation;

import java.time.Instant;
import java.util.EnumSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;
import java.util.stream.Stream;

import static org.eclipse.slm.aas.clients.submodelrepository.SubmodelRepositoryOperation.*;

/**
 * Client for the AAS Submodel Repository Service API (V3.0 - V3.2, profiles SSP-001 Full to SSP-007 History).
 *
 * <p>The repository's own operations (listing, creating and deleting submodels, query, recent changes, signed and
 * historic submodels, serialization) are methods of this client. Everything below {@code /submodels/{id}} is the
 * Submodel Service API: {@link #submodel(String)} returns a {@link SubmodelServiceClient} bound to that path, which
 * checks its operations against {@link SubmodelRepositoryProfile#submodelProfile()} of the active profiles. The
 * shortcuts {@link #getSubmodel(String)}, {@link #findSubmodel(String)}, {@link #putSubmodel(Submodel)} and
 * {@link #upsertSubmodel(Submodel)} use that bound client and map a 404 to {@link SubmodelNotFoundException}.
 *
 * <p>Every operation first checks that the active profile supports it and throws
 * {@link OperationNotSupportedByProfileException} without sending a request otherwise. Identifiers passed to this
 * client are raw; Base64URL encoding is done internally. HTTP errors are mapped to subclasses of
 * {@link AasClientException}. Instances are thread-safe.
 *
 * <pre>{@code
 * var repository = SubmodelRepositoryClient.builder("http://localhost:8081").detectProfile().build();
 * repository.postSubmodel(submodel);
 * ValueOnly temperature = repository.submodel(submodel.getId()).getSubmodelElementValue("Temperature");
 * }</pre>
 */
public class SubmodelRepositoryClient extends AbstractAasClient {

    private static final Set<Level> ALL_LEVELS = EnumSet.allOf(Level.class);

    private final SubmodelRepositoryApi api;
    private final SerializationApi serializationApi;

    SubmodelRepositoryClient(AasClientConfig config) {
        super(config, List.of(SubmodelRepositoryProfile.values()));
        this.api = AasFeignClientFactory.create(SubmodelRepositoryApi.class, config);
        this.serializationApi = AasFeignClientFactory.create(SerializationApi.class, config);
    }

    /**
     * Starts building a client.
     *
     * @param baseUrl base URL of the repository, including an optional path prefix such as
     *                {@code http://host:8081/api/v3.0}; the submodels are at {@code {baseUrl}/submodels}
     * @return a new builder
     */
    public static Builder builder(String baseUrl) {
        return new Builder(baseUrl);
    }

    // --- One submodel: the Submodel Service API -------------------------------------------------

    /**
     * Returns a client for the Submodel Service API of one submodel, at
     * {@code {baseUrl}/submodels/{Base64URL(submodelId)}}. No request is sent. The returned client shares this
     * client's configuration and checks its operations against the {@link SubmodelRepositoryProfile#submodelProfile()}
     * of the active profiles; an unrestricted client returns an unrestricted one.
     *
     * @param submodelId identifier of the submodel (not encoded)
     * @return the bound Submodel Service client
     */
    public SubmodelServiceClient submodel(String submodelId) {
        var encoded = IdEncoder.encode(checkId(submodelId));
        return SubmodelServiceClient.boundTo(config(), "/submodels/" + encoded, submodelProfiles());
    }

    private ActiveProfiles submodelProfiles() {
        var active = activeProfiles();
        if (active.isUnrestricted()) {
            return ActiveProfiles.unrestricted(active.apiVersion());
        }
        return ActiveProfiles.of(active.apiVersion(), active.profiles().stream()
                .map(p -> ((SubmodelRepositoryProfile) p).submodelProfile())
                .distinct()
                .toList());
    }

    /**
     * Returns a submodel ({@code GET /submodels/{id}}) through {@link #submodel(String)}. Requires a profile with
     * {@code GetSubmodelById}: SSP-001 to SSP-004.
     *
     * @param submodelId identifier of the submodel (not encoded)
     * @return the submodel
     * @throws SubmodelNotFoundException               if the repository has no submodel with this id
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on other HTTP or transport errors
     */
    public Submodel getSubmodel(String submodelId) {
        return getSubmodel(submodelId, Modifiers.defaults());
    }

    /**
     * Like {@link #getSubmodel(String)}, with {@code level} and {@code extent}.
     *
     * @param submodelId identifier of the submodel (not encoded)
     * @param modifiers  level and extent; both are allowed
     * @return the submodel
     * @throws SubmodelNotFoundException               if the repository has no submodel with this id
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on other HTTP or transport errors
     */
    public Submodel getSubmodel(String submodelId, Modifiers modifiers) {
        var bound = submodel(submodelId);
        return onSubmodel(submodelId, () -> bound.getSubmodel(modifiers));
    }

    /**
     * Like {@link #getSubmodel(String)}, but returns empty on 404. Other errors are thrown.
     *
     * @param submodelId identifier of the submodel (not encoded)
     * @return the submodel, or empty if the repository answered 404
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on HTTP errors other than 404, or transport errors
     */
    public Optional<Submodel> findSubmodel(String submodelId) {
        try {
            return Optional.of(getSubmodel(submodelId));
        } catch (SubmodelNotFoundException e) {
            return Optional.empty();
        }
    }

    /**
     * Replaces the submodel with the id of {@code submodel} ({@code PUT /submodels/{id}}) through
     * {@link #submodel(String)}. V3.1+ servers may create it if missing; V3.0 servers (and BaSyx milestone-15)
     * answer 404. Requires SSP-001 or SSP-003.
     *
     * @param submodel the new submodel; its id selects the submodel to replace
     * @throws SubmodelNotFoundException               on 404
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on other HTTP or transport errors
     */
    public void putSubmodel(Submodel submodel) {
        var id = checkId(Objects.requireNonNull(submodel, "submodel").getId());
        var bound = submodel(id);
        onSubmodel(id, () -> {
            bound.putSubmodel(submodel);
            return null;
        });
    }

    /**
     * Creates the submodel with POST, or replaces it with PUT if it already exists (409). Works with V3.0 servers.
     * Requires SSP-001 or SSP-003; both operations are checked before the first request.
     *
     * <p>After a successful POST the result is the server's representation; after the PUT fallback it is the given
     * {@code submodel} itself, because PUT answers 204 without a body.
     *
     * @param submodel the submodel to create or replace
     * @return the server's representation (POST path) or {@code submodel} (PUT path)
     * @throws SubmodelNotFoundException               if the PUT fallback answers 404, e.g. after a concurrent delete
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on other HTTP or transport errors
     */
    public Submodel upsertSubmodel(Submodel submodel) {
        var id = checkId(Objects.requireNonNull(submodel, "submodel").getId());
        require(POST_SUBMODEL);
        submodel(id).activeProfiles().require(SubmodelServiceOperation.PUT_SUBMODEL);
        try {
            return api.postSubmodel(submodel);
        } catch (ConflictException e) {
            putSubmodel(submodel);
            return submodel;
        }
    }

    // --- Repository: write ------------------------------------------------------------------------

    /**
     * Creates a submodel. Requires SSP-001 or SSP-003.
     *
     * @param submodel the submodel to create
     * @return the submodel as represented by the server
     * @throws ConflictException                       if a submodel with this id already exists
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on other HTTP or transport errors
     */
    public Submodel postSubmodel(Submodel submodel) {
        Objects.requireNonNull(submodel, "submodel");
        require(POST_SUBMODEL);
        return api.postSubmodel(submodel);
    }

    /**
     * Deletes a submodel. Shells that reference it keep their reference (the AAS Repository is a separate service).
     * Requires SSP-001 or SSP-003.
     *
     * @param submodelId identifier of the submodel (not encoded)
     * @throws SubmodelNotFoundException               on 404
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on other HTTP or transport errors
     */
    public void deleteSubmodel(String submodelId) {
        var encoded = IdEncoder.encode(checkId(submodelId));
        require(DELETE_SUBMODEL_BY_ID);
        onSubmodel(submodelId, () -> {
            api.deleteSubmodelById(encoded);
            return null;
        });
    }

    // --- Repository: read -------------------------------------------------------------------------

    /**
     * Returns one page of submodels without filter. Requires SSP-001 to SSP-004.
     *
     * @param pageRequest page size and cursor; use {@link PageRequest#unpaged()} for server defaults
     * @return the page, including the cursor of the next page if there is one
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on HTTP or transport errors
     */
    public Page<Submodel> getAllSubmodels(PageRequest pageRequest) {
        return getAllSubmodels(SubmodelFilter.none(), pageRequest, Modifiers.defaults());
    }

    /**
     * Returns one page of the submodels that match {@code filter}. Requires SSP-001 to SSP-004.
     *
     * @param filter      semantic id and idShort; {@link SubmodelFilter#none()} for all
     * @param pageRequest page size and cursor; use {@link PageRequest#unpaged()} for server defaults
     * @return the page, including the cursor of the next page if there is one
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on HTTP or transport errors
     */
    public Page<Submodel> getAllSubmodels(SubmodelFilter filter, PageRequest pageRequest) {
        return getAllSubmodels(filter, pageRequest, Modifiers.defaults());
    }

    /**
     * Like {@link #getAllSubmodels(SubmodelFilter, PageRequest)}, with {@code level} and {@code extent}.
     *
     * @param filter      semantic id and idShort; {@link SubmodelFilter#none()} for all
     * @param pageRequest page size and cursor; use {@link PageRequest#unpaged()} for server defaults
     * @param modifiers   level and extent; both are allowed
     * @return the page, including the cursor of the next page if there is one
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on HTTP or transport errors
     */
    public Page<Submodel> getAllSubmodels(SubmodelFilter filter, PageRequest pageRequest, Modifiers modifiers) {
        Objects.requireNonNull(filter, "filter");
        Objects.requireNonNull(pageRequest, "pageRequest");
        ModifierChecks.check(modifiers, "GET /submodels", ALL_LEVELS, true);
        require(GET_ALL_SUBMODELS);
        return api.getAllSubmodels(semanticIdParam(filter.semanticId()), filter.idShort(), pageRequest.limit(),
                pageRequest.cursor(), modifiers.levelParameter(), modifiers.extentParameter()).toPage();
    }

    /**
     * Lazily streams all submodels using the server's default page size. Requires SSP-001 to SSP-004.
     *
     * @return the stream of all submodels
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      (from the terminal operation) on HTTP or transport errors
     */
    public Stream<Submodel> streamAllSubmodels() {
        return streamAllSubmodels(SubmodelFilter.none());
    }

    /**
     * Lazily streams all submodels, fetching {@code pageSize} per request. Requires SSP-001 to SSP-004.
     *
     * @param pageSize number of submodels requested per page
     * @return the stream of all submodels
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      (from the terminal operation) on HTTP or transport errors
     */
    public Stream<Submodel> streamAllSubmodels(int pageSize) {
        return streamAllSubmodels(SubmodelFilter.none(), pageSize);
    }

    /**
     * Lazily streams all submodels that match {@code filter}, using the server's default page size. Requires
     * SSP-001 to SSP-004.
     *
     * @param filter semantic id and idShort
     * @return the stream of matching submodels
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      (from the terminal operation) on HTTP or transport errors
     */
    public Stream<Submodel> streamAllSubmodels(SubmodelFilter filter) {
        Objects.requireNonNull(filter, "filter");
        require(GET_ALL_SUBMODELS);
        return Pages.streamAll(PageRequest.unpaged(), page -> getAllSubmodels(filter, page));
    }

    /**
     * Lazily streams all submodels that match {@code filter}, fetching {@code pageSize} per request. Requires
     * SSP-001 to SSP-004.
     *
     * @param filter   semantic id and idShort
     * @param pageSize number of submodels requested per page
     * @return the stream of matching submodels
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      (from the terminal operation) on HTTP or transport errors
     */
    public Stream<Submodel> streamAllSubmodels(SubmodelFilter filter, int pageSize) {
        Objects.requireNonNull(filter, "filter");
        require(GET_ALL_SUBMODELS);
        return Pages.streamAll(PageRequest.of(pageSize), page -> getAllSubmodels(filter, page));
    }

    /**
     * Returns one page of submodels in format "Metadata" (without elements). Requires SSP-001 to SSP-004.
     *
     * @param filter      semantic id and idShort; {@link SubmodelFilter#none()} for all
     * @param pageRequest page size and cursor; use {@link PageRequest#unpaged()} for server defaults
     * @return the page, including the cursor of the next page if there is one
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on HTTP or transport errors
     */
    public Page<Submodel> getAllSubmodelsMetadata(SubmodelFilter filter, PageRequest pageRequest) {
        Objects.requireNonNull(filter, "filter");
        Objects.requireNonNull(pageRequest, "pageRequest");
        require(GET_ALL_SUBMODELS_METADATA);
        return api.getAllSubmodelsMetadata(semanticIdParam(filter.semanticId()), filter.idShort(),
                pageRequest.limit(), pageRequest.cursor()).toPage();
    }

    /**
     * Returns one page of submodel values (format "ValueOnly", one object per submodel keyed by idShort). Requires
     * SSP-001 to SSP-004.
     *
     * @param filter      semantic id and idShort; {@link SubmodelFilter#none()} for all
     * @param pageRequest page size and cursor; use {@link PageRequest#unpaged()} for server defaults
     * @return the page, including the cursor of the next page if there is one
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on HTTP or transport errors
     */
    public Page<ValueOnly> getAllSubmodelsValue(SubmodelFilter filter, PageRequest pageRequest) {
        return getAllSubmodelsValue(filter, pageRequest, Modifiers.defaults());
    }

    /**
     * Like {@link #getAllSubmodelsValue(SubmodelFilter, PageRequest)}, with {@code level} and {@code extent}.
     *
     * @param filter      semantic id and idShort; {@link SubmodelFilter#none()} for all
     * @param pageRequest page size and cursor; use {@link PageRequest#unpaged()} for server defaults
     * @param modifiers   level and extent; both are allowed
     * @return the page, including the cursor of the next page if there is one
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on HTTP or transport errors
     */
    public Page<ValueOnly> getAllSubmodelsValue(SubmodelFilter filter, PageRequest pageRequest, Modifiers modifiers) {
        Objects.requireNonNull(filter, "filter");
        Objects.requireNonNull(pageRequest, "pageRequest");
        ModifierChecks.check(modifiers, "GET /submodels/$value", ALL_LEVELS, true);
        require(GET_ALL_SUBMODELS_VALUE_ONLY);
        return api.getAllSubmodelsValueOnly(semanticIdParam(filter.semanticId()), filter.idShort(),
                pageRequest.limit(), pageRequest.cursor(), modifiers.levelParameter(), modifiers.extentParameter())
                .toPage();
    }

    /**
     * Returns one page of model references to submodels. Requires SSP-001 or SSP-002.
     *
     * @param filter      semantic id and idShort; {@link SubmodelFilter#none()} for all
     * @param pageRequest page size and cursor; use {@link PageRequest#unpaged()} for server defaults
     * @return the page, including the cursor of the next page if there is one
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on HTTP or transport errors
     */
    public Page<Reference> getAllSubmodelsReference(SubmodelFilter filter, PageRequest pageRequest) {
        Objects.requireNonNull(filter, "filter");
        Objects.requireNonNull(pageRequest, "pageRequest");
        require(GET_ALL_SUBMODELS_REFERENCE);
        return api.getAllSubmodelsReference(semanticIdParam(filter.semanticId()), filter.idShort(),
                pageRequest.limit(), pageRequest.cursor()).toPage();
    }

    /**
     * Returns one page of the idShort paths of the elements of all submodels. Requires SSP-001 or SSP-002.
     *
     * @param filter      semantic id and idShort; {@link SubmodelFilter#none()} for all
     * @param pageRequest page size and cursor; use {@link PageRequest#unpaged()} for server defaults
     * @return the page, including the cursor of the next page if there is one
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on HTTP or transport errors
     */
    public Page<String> getAllSubmodelsPath(SubmodelFilter filter, PageRequest pageRequest) {
        return getAllSubmodelsPath(filter, pageRequest, Modifiers.defaults());
    }

    /**
     * Like {@link #getAllSubmodelsPath(SubmodelFilter, PageRequest)}, with {@code level}.
     *
     * @param filter      semantic id and idShort; {@link SubmodelFilter#none()} for all
     * @param pageRequest page size and cursor; use {@link PageRequest#unpaged()} for server defaults
     * @param modifiers   level only; {@code extent} is rejected
     * @return the page, including the cursor of the next page if there is one
     * @throws IllegalArgumentException                if {@code extent} is set
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on HTTP or transport errors
     */
    public Page<String> getAllSubmodelsPath(SubmodelFilter filter, PageRequest pageRequest, Modifiers modifiers) {
        Objects.requireNonNull(filter, "filter");
        Objects.requireNonNull(pageRequest, "pageRequest");
        ModifierChecks.check(modifiers, "GET /submodels/$path", ALL_LEVELS, false);
        require(GET_ALL_SUBMODELS_PATH);
        return api.getAllSubmodelsPath(semanticIdParam(filter.semanticId()), filter.idShort(), pageRequest.limit(),
                pageRequest.cursor(), modifiers.levelParameter()).toPage();
    }

    // --- Recent changes (SSP-001, V3.2) -----------------------------------------------------------

    /**
     * Returns one page of recently changed submodels ({@code GET /submodels/$recent-changes}). Requires SSP-001,
     * V3.2+.
     *
     * @param filter      semantic id and time bounds; {@link SubmodelRecentChangesFilter#none()} for all
     * @param pageRequest page size and cursor; use {@link PageRequest#unpaged()} for server defaults
     * @return the page, including the cursor of the next page if there is one
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on HTTP or transport errors
     */
    public Page<SubmodelRecentChange> getRecentlyChangedSubmodels(SubmodelRecentChangesFilter filter,
                                                                  PageRequest pageRequest) {
        Objects.requireNonNull(filter, "filter");
        Objects.requireNonNull(pageRequest, "pageRequest");
        require(GET_ALL_SUBMODEL_RECENT_CHANGES);
        return api.getAllSubmodelRecentChanges(semanticIdParam(filter.semanticId()),
                instantParam(filter.createdFrom()), instantParam(filter.updatedFrom()),
                pageRequest.limit(), pageRequest.cursor()).toPage();
    }

    /**
     * Lazily streams all recently changed submodels that match {@code filter}, fetching {@code pageSize} per
     * request. Requires SSP-001, V3.2+.
     *
     * @param filter   semantic id and time bounds
     * @param pageSize number of entries requested per page
     * @return the stream of changes
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      (from the terminal operation) on HTTP or transport errors
     */
    public Stream<SubmodelRecentChange> streamAllRecentlyChangedSubmodels(SubmodelRecentChangesFilter filter,
                                                                          int pageSize) {
        Objects.requireNonNull(filter, "filter");
        require(GET_ALL_SUBMODEL_RECENT_CHANGES);
        return Pages.streamAll(PageRequest.of(pageSize), page -> getRecentlyChangedSubmodels(filter, page));
    }

    // --- Query (SSP-005, V3.1+) -------------------------------------------------------------------

    /**
     * Queries submodels with an AAS query. Requires SSP-005, V3.1+.
     *
     * @param query       the query to run
     * @param pageRequest page size and cursor; use {@link PageRequest#unpaged()} for server defaults
     * @return one page of results, which may contain submodels or only identifiers ({@code $select: "id"})
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on HTTP or transport errors
     */
    public QueryPage<Submodel> querySubmodels(AasQuery query, PageRequest pageRequest) {
        Objects.requireNonNull(query, "query");
        Objects.requireNonNull(pageRequest, "pageRequest");
        require(QUERY_SUBMODELS);
        return api.querySubmodels(pageRequest.limit(), pageRequest.cursor(), query).toQueryPage(Submodel.class);
    }

    // --- Signature (SSP-006, V3.2) ----------------------------------------------------------------

    /**
     * Returns the submodel as a signed JSON Web Signature in compact serialization
     * ({@code GET /submodels/{id}/$signed}). The client does not verify the signature. Requires SSP-006, V3.2+.
     *
     * @param submodelId identifier of the submodel (not encoded)
     * @return the JWS as sent by the server
     * @throws SubmodelNotFoundException               on 404
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on other HTTP or transport errors
     */
    public String getSignedSubmodel(String submodelId) {
        var encoded = IdEncoder.encode(checkId(submodelId));
        require(GET_SUBMODEL_BY_ID_SIGNED);
        return onSubmodel(submodelId, () -> api.getSubmodelByIdSigned(encoded));
    }

    /**
     * Replaces a submodel through the Signature profile ({@code PUT /submodels/{id}/$signed}; the body is a plain
     * JSON submodel). Requires SSP-006, V3.2+.
     *
     * @param submodel the new submodel; its id selects the submodel to replace
     * @throws SubmodelNotFoundException               on 404
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on other HTTP or transport errors
     */
    public void putSignedSubmodel(Submodel submodel) {
        var id = checkId(Objects.requireNonNull(submodel, "submodel").getId());
        require(PUT_SUBMODEL_BY_ID_SIGNED);
        onSubmodel(id, () -> {
            api.putSubmodelByIdSigned(IdEncoder.encode(id), submodel);
            return null;
        });
    }

    /**
     * Updates a submodel through the Signature profile ({@code PATCH /submodels/{id}/$signed}). Requires SSP-006,
     * V3.2+.
     *
     * @param submodel the changes; its id selects the submodel to update
     * @throws SubmodelNotFoundException               on 404
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on other HTTP or transport errors
     */
    public void patchSignedSubmodel(Submodel submodel) {
        var id = checkId(Objects.requireNonNull(submodel, "submodel").getId());
        require(PATCH_SUBMODEL_BY_ID_SIGNED);
        onSubmodel(id, () -> {
            api.patchSubmodelByIdSigned(IdEncoder.encode(id), submodel);
            return null;
        });
    }

    /**
     * Deletes a submodel through the Signature profile ({@code DELETE /submodels/{id}/$signed}). Requires SSP-006,
     * V3.2+.
     *
     * @param submodelId identifier of the submodel (not encoded)
     * @throws SubmodelNotFoundException               on 404
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on other HTTP or transport errors
     */
    public void deleteSignedSubmodel(String submodelId) {
        var encoded = IdEncoder.encode(checkId(submodelId));
        require(DELETE_SUBMODEL_BY_ID_SIGNED);
        onSubmodel(submodelId, () -> {
            api.deleteSubmodelByIdSigned(encoded);
            return null;
        });
    }

    // --- History (SSP-007, V3.2) ------------------------------------------------------------------

    /**
     * Returns the submodel as it was at {@code date} ({@code GET /submodels/{id}/$history}). Requires SSP-007, V3.2+.
     *
     * @param submodelId identifier of the submodel (not encoded)
     * @param date       the point in time
     * @return the submodel at that time
     * @throws SubmodelNotFoundException               on 404
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on other HTTP or transport errors
     */
    public Submodel getSubmodelAtDate(String submodelId, Instant date) {
        return getSubmodelAtDate(submodelId, date, Modifiers.defaults());
    }

    /**
     * Like {@link #getSubmodelAtDate(String, Instant)}, with {@code level} and {@code extent}.
     *
     * @param submodelId identifier of the submodel (not encoded)
     * @param date       the point in time
     * @param modifiers  level and extent; both are allowed
     * @return the submodel at that time
     * @throws SubmodelNotFoundException               on 404
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on other HTTP or transport errors
     */
    public Submodel getSubmodelAtDate(String submodelId, Instant date, Modifiers modifiers) {
        var encoded = IdEncoder.encode(checkId(submodelId));
        Objects.requireNonNull(date, "date");
        ModifierChecks.check(modifiers, "GET /submodels/{id}/$history", ALL_LEVELS, true);
        require(GET_SUBMODEL_BY_ID_AND_DATE);
        return onSubmodel(submodelId, () -> api.getSubmodelByIdAndDate(encoded, date.toString(),
                modifiers.levelParameter(), modifiers.extentParameter()));
    }

    // --- Serialization ----------------------------------------------------------------------------

    /**
     * Generates a serialization ({@code GET /serialization}) of the given shells and submodels. Requires SSP-001 to
     * SSP-004.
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

    // --- Helpers ----------------------------------------------------------------------------------

    private static List<String> encodeAll(List<String> ids) {
        return ids.isEmpty() ? null : ids.stream().map(IdEncoder::encode).toList();
    }

    private static String semanticIdParam(String semanticId) {
        return semanticId == null ? null : IdEncoder.encode(semanticId);
    }

    private static String instantParam(Instant instant) {
        return instant == null ? null : instant.toString();
    }

    private static String checkId(String id) {
        Objects.requireNonNull(id, "submodelId");
        if (id.isBlank()) {
            throw new IllegalArgumentException("submodelId must not be blank");
        }
        return id;
    }

    private static <T> T onSubmodel(String submodelId, Supplier<T> call) {
        try {
            return call.get();
        } catch (SubmodelNotFoundException e) {
            throw e;
        } catch (NotFoundException e) {
            throw new SubmodelNotFoundException(submodelId, e);
        }
    }

    // --- Builder ----------------------------------------------------------------------------------

    /**
     * Builder for {@link SubmodelRepositoryClient}. Configure the profile, API version, authentication and HTTP
     * options through the inherited methods, then call {@link #build()}.
     */
    public static final class Builder
            extends AbstractAasClientBuilder<SubmodelRepositoryProfile, Builder, SubmodelRepositoryClient> {

        private Builder(String baseUrl) {
            super(baseUrl);
        }

        @Override
        protected Builder self() {
            return this;
        }

        /** Creates the client; with {@code detectProfile()} configured, this queries {@code /description}. */
        @Override
        public SubmodelRepositoryClient build() {
            return new SubmodelRepositoryClient(config());
        }
    }
}
```

- [ ] **Step 4: Run the test to verify it passes**

Run: `mvn -pl aas.clients.submodel-repository -am test -Dtest='SubmodelRepositoryClientRequestTest' -Dsurefire.failIfNoSpecifiedTests=false -Dgpg.skip=true 2>&1 | grep -E 'Tests run:|FAIL|ERROR|BUILD' | tail -15`
Expected: 11 tests pass; `BUILD SUCCESS`.

- [ ] **Step 5: Commit**

```bash
git add aas.clients.submodel-repository/src/main/java/org/eclipse/slm/aas/clients/submodelrepository/SubmodelRepositoryClient.java \
        aas.clients.submodel-repository/src/test/java/org/eclipse/slm/aas/clients/submodelrepository/Submodels.java \
        aas.clients.submodel-repository/src/test/java/org/eclipse/slm/aas/clients/submodelrepository/SubmodelRepositoryClientRequestTest.java
git commit -m "feat(clients-submodel-repository): Add SubmodelRepositoryClient with bound submodel clients"
```

---

### Task 8: Query, recent changes, signature and history of submodels

**Files:**
- Test: `aas.clients.submodel-repository/src/test/java/org/eclipse/slm/aas/clients/submodelrepository/SubmodelRepositoryClientQueryTest.java`

BaSyx milestone-15 implements none of these endpoints, so WireMock pins the request shapes: the query body and paging, the encoded `semanticId` and the ISO 8601 instants (`:` percent-encoded), the `text/plain` JWS, the required `date` of `$history`.

- [ ] **Step 1: Write the test**

`aas.clients.submodel-repository/src/test/java/org/eclipse/slm/aas/clients/submodelrepository/SubmodelRepositoryClientQueryTest.java`:

```java
package org.eclipse.slm.aas.clients.submodelrepository;

import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import org.eclipse.digitaltwin.aas4j.v3.model.Submodel;
import org.eclipse.slm.aas.clients.core.modifier.Modifiers;
import org.eclipse.slm.aas.clients.core.modifier.Modifiers.Level;
import org.eclipse.slm.aas.clients.core.paging.PageRequest;
import org.eclipse.slm.aas.clients.core.query.AasQuery;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import java.time.Instant;

import static com.github.tomakehurst.wiremock.client.WireMock.*;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.eclipse.slm.aas.clients.submodelrepository.Submodels.*;

/** Query (V3.1), recent changes, signature and history (V3.2): WireMock only, BaSyx milestone-15 lacks them. */
class SubmodelRepositoryClientQueryTest {

    @RegisterExtension
    static WireMockExtension wm = WireMockExtension.newInstance().options(wireMockConfig().dynamicPort()).build();

    private static final String QUERY_JSON =
            "{\"$condition\":{\"$eq\":[{\"$field\":\"$sm#idShort\"},{\"$strVal\":\"a\"}]}}";
    private static final String RECENT_PATH = "/submodels/$recent-changes";

    private SubmodelRepositoryClient client;

    @BeforeEach
    void setUp() {
        client = SubmodelRepositoryClient.builder(wm.baseUrl()).build();
    }

    @Test
    void queryPostsQueryAndPagingAndDecodesBothResultForms() {
        wm.stubFor(post(urlPathEqualTo("/query/submodels")).willReturn(okJson("""
                {"paging_metadata":{"cursor":"n1","resultType":"Submodel"},"result":[%s,"urn:x:sm:2"]}"""
                .formatted(submodelJson(SUBMODEL_ID, "a")))));

        var page = client.querySubmodels(AasQuery.parse(QUERY_JSON), PageRequest.of(10));

        assertThat(page.items()).extracting(Submodel::getId).containsExactly(SUBMODEL_ID);
        assertThat(page.identifiers()).containsExactly("urn:x:sm:2");
        assertThat(page.nextCursor()).contains("n1");
        wm.verify(postRequestedFor(urlEqualTo("/query/submodels?limit=10"))
                .withHeader("Content-Type", containing("application/json"))
                .withRequestBody(equalToJson(QUERY_JSON)));
    }

    @Test
    void recentChangesSendAllFilterParametersAndDecodeEntries() {
        wm.stubFor(get(urlPathEqualTo(RECENT_PATH)).willReturn(okJson(page("n1", """
                {"type":"Updated","id":"urn:x:sm:1","createdAt":"2026-12-01T00:00:00Z",
                 "updatedAt":"2026-12-02T10:15:30Z",
                 "semanticId":{"type":"ExternalReference","keys":[{"type":"GlobalReference","value":"urn:x:sem:1"}]}}
                """))));
        var filter = SubmodelRecentChangesFilter.none().withSemanticId(SEMANTIC_ID)
                .withCreatedFrom(Instant.parse("2026-12-01T00:00:00Z"))
                .withUpdatedFrom(Instant.parse("2026-12-02T10:15:30Z"));

        var page = client.getRecentlyChangedSubmodels(filter, new PageRequest(5, "c0"));

        var change = page.items().get(0);
        assertThat(change.id()).isEqualTo(SUBMODEL_ID);
        assertThat(change.type()).isEqualTo("Updated");
        assertThat(change.semanticId().getKeys().get(0).getValue()).isEqualTo(SEMANTIC_ID);
        assertThat(change.supplementalSemanticIds()).isEmpty();
        assertThat(Instant.parse(change.updatedAt())).isEqualTo(Instant.parse("2026-12-02T10:15:30Z"));
        assertThat(page.nextCursor()).contains("n1");
        wm.verify(getRequestedFor(urlEqualTo(RECENT_PATH + "?semanticId=" + SEMANTIC_ID_B64
                + "&createdFrom=2026-12-01T00%3A00%3A00Z&updatedFrom=2026-12-02T10%3A15%3A30Z&limit=5&cursor=c0")));
    }

    @Test
    void streamAllRecentChangesFollowsCursor() {
        wm.stubFor(get(urlPathEqualTo(RECENT_PATH)).withQueryParam("cursor", absent())
                .willReturn(okJson(page("c1", "{\"type\":\"Created\",\"id\":\"urn:x:sm:1\"}"))));
        wm.stubFor(get(urlPathEqualTo(RECENT_PATH)).withQueryParam("cursor", equalTo("c1"))
                .willReturn(okJson(page(null, "{\"type\":\"Deleted\",\"id\":\"urn:x:sm:2\"}"))));

        assertThat(client.streamAllRecentlyChangedSubmodels(SubmodelRecentChangesFilter.none(), 1)
                .map(SubmodelRecentChange::id)).containsExactly(SUBMODEL_ID, "urn:x:sm:2");
    }

    @Test
    void signedSubmodelEndpoints() {
        var path = "/submodels/" + SUBMODEL_ID_B64 + "/$signed";
        wm.stubFor(get(path).willReturn(aResponse().withStatus(200).withHeader("Content-Type", "text/plain")
                .withBody("eyJhbGciOiJFUzI1NiJ9.eyJpZCI6InVybjp4In0.c2ln")));
        wm.stubFor(put(path).willReturn(noContent()));
        wm.stubFor(patch(urlEqualTo(path)).willReturn(noContent()));
        wm.stubFor(delete(path).willReturn(noContent()));

        assertThat(client.getSignedSubmodel(SUBMODEL_ID)).isEqualTo("eyJhbGciOiJFUzI1NiJ9.eyJpZCI6InVybjp4In0.c2ln");
        client.putSignedSubmodel(submodel(SUBMODEL_ID, "a"));
        client.patchSignedSubmodel(submodel(SUBMODEL_ID, "b"));
        client.deleteSignedSubmodel(SUBMODEL_ID);

        wm.verify(getRequestedFor(urlEqualTo(path)).withHeader("Accept", equalTo("text/plain")));
        wm.verify(putRequestedFor(urlEqualTo(path)).withRequestBody(matchingJsonPath("$.idShort", equalTo("a"))));
        wm.verify(patchRequestedFor(urlEqualTo(path)).withRequestBody(matchingJsonPath("$.idShort", equalTo("b"))));
        wm.verify(deleteRequestedFor(urlEqualTo(path)));
    }

    @Test
    void historySendsDateAndModifiersAndMapsNotFound() {
        var path = "/submodels/" + SUBMODEL_ID_B64 + "/$history";
        wm.stubFor(get(urlPathEqualTo(path)).willReturn(okJson(submodelJson(SUBMODEL_ID, "old"))));
        wm.stubFor(get(urlPathEqualTo("/submodels/dXJuOng6c206Mg/$history")).willReturn(aResponse().withStatus(404)));

        var old = client.getSubmodelAtDate(SUBMODEL_ID, Instant.parse("2026-01-01T00:00:00Z"), Modifiers.of(Level.CORE));

        assertThat(old.getIdShort()).isEqualTo("old");
        wm.verify(getRequestedFor(urlEqualTo(path + "?date=2026-01-01T00%3A00%3A00Z&level=core")));
        assertThatThrownBy(() -> client.getSubmodelAtDate("urn:x:sm:2", Instant.EPOCH))
                .isInstanceOf(SubmodelNotFoundException.class);
        assertThatThrownBy(() -> client.getSubmodelAtDate(SUBMODEL_ID, null)).isInstanceOf(NullPointerException.class);
    }
}
```

- [ ] **Step 2: Run the test**

Run: `mvn -pl aas.clients.submodel-repository -am test -Dtest='SubmodelRepositoryClientQueryTest' -Dsurefire.failIfNoSpecifiedTests=false -Dgpg.skip=true 2>&1 | grep -E 'Tests run:|FAIL|ERROR|BUILD' | tail -15`
Expected: 5 tests pass; `BUILD SUCCESS`.

- [ ] **Step 3: Commit**

```bash
git add aas.clients.submodel-repository/src/test/java/org/eclipse/slm/aas/clients/submodelrepository/SubmodelRepositoryClientQueryTest.java
git commit -m "test(clients-submodel-repository): Pin query, recent changes, signature and history requests"
```

---

### Task 9: Submodel repository profile enforcement and detection

**Files:**
- Test: `aas.clients.submodel-repository/src/test/java/org/eclipse/slm/aas/clients/submodelrepository/SubmodelRepositoryClientProfileTest.java`

- [ ] **Step 1: Write the test**

The detection test uses the `/description` answer of BaSyx milestone-15's `aas-environment`. With SSP-001 … 004 active, the bound client gets Submodel Service SSP-001, SSP-002 and the two Template superpath profiles; the union allows invocation (from SSP-001).

`aas.clients.submodel-repository/src/test/java/org/eclipse/slm/aas/clients/submodelrepository/SubmodelRepositoryClientProfileTest.java`:

```java
package org.eclipse.slm.aas.clients.submodelrepository;

import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import org.eclipse.slm.aas.clients.core.paging.PageRequest;
import org.eclipse.slm.aas.clients.core.profile.OperationNotSupportedByProfileException;
import org.eclipse.slm.aas.clients.core.query.AasQuery;
import org.eclipse.slm.aas.clients.core.valueonly.ValueOnly;
import org.eclipse.slm.aas.clients.core.version.ApiVersion;
import org.eclipse.slm.aas.clients.submodelservice.SubmodelServiceOperation;
import org.eclipse.slm.aas.clients.submodelservice.SubmodelServiceProfile;
import org.eclipse.slm.aas.clients.submodelservice.SubmodelSuperpathProfile;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import java.time.Instant;

import static com.github.tomakehurst.wiremock.client.WireMock.*;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.eclipse.slm.aas.clients.submodelrepository.Submodels.*;

class SubmodelRepositoryClientProfileTest {

    @RegisterExtension
    static WireMockExtension wm = WireMockExtension.newInstance().options(wireMockConfig().dynamicPort()).build();

    @Test
    void readProfileRejectsWritesOnRepositoryAndBoundSubmodels() {
        var client = SubmodelRepositoryClient.builder(wm.baseUrl())
                .profile(SubmodelRepositoryProfile.SSP_002_V3_1).build();
        var bound = client.submodel(SUBMODEL_ID);

        assertThatThrownBy(() -> client.postSubmodel(submodel(SUBMODEL_ID, "a")))
                .isInstanceOf(OperationNotSupportedByProfileException.class);
        assertThatThrownBy(() -> client.deleteSubmodel(SUBMODEL_ID))
                .isInstanceOf(OperationNotSupportedByProfileException.class);
        assertThatThrownBy(() -> client.putSubmodel(submodel(SUBMODEL_ID, "a")))
                .isInstanceOf(OperationNotSupportedByProfileException.class);
        assertThatThrownBy(() -> client.upsertSubmodel(submodel(SUBMODEL_ID, "a")))
                .isInstanceOf(OperationNotSupportedByProfileException.class);
        assertThatThrownBy(() -> client.querySubmodels(AasQuery.parse("{\"$condition\":true}"), PageRequest.unpaged()))
                .isInstanceOf(OperationNotSupportedByProfileException.class);
        assertThatThrownBy(() -> bound.patchSubmodelValue(ValueOnly.parse("{}")))
                .isInstanceOf(OperationNotSupportedByProfileException.class);
        assertThat(bound.activeProfiles().profiles()).containsExactly(SubmodelServiceProfile.SSP_002_V3_1);
        assertThat(bound.supports(SubmodelServiceOperation.GET_SUBMODEL_ELEMENT_BY_PATH_VALUE)).isTrue();
        wm.verify(0, anyRequestedFor(anyUrl()));
    }

    @Test
    void templateProfileAllowsElementWritesButNoValuesOfWholeSubmodelsOrInvocation() {
        var client = SubmodelRepositoryClient.builder(wm.baseUrl())
                .profile(SubmodelRepositoryProfile.SSP_003_V3_0).build();
        var bound = client.submodel(SUBMODEL_ID);

        assertThat(bound.supports(SubmodelServiceOperation.PUT_SUBMODEL_ELEMENT_BY_PATH)).isTrue();
        assertThat(bound.supports(SubmodelServiceOperation.INVOKE_OPERATION)).isFalse();
        assertThatThrownBy(bound::getSubmodelValue).isInstanceOf(OperationNotSupportedByProfileException.class)
                .hasMessageContaining("SubmodelRepositoryServiceSpecification/SSP-003");
        assertThatThrownBy(() -> client.getAllSubmodelsReference(SubmodelFilter.none(), PageRequest.unpaged()))
                .isInstanceOf(OperationNotSupportedByProfileException.class);
        assertThat(client.supports(SubmodelRepositoryOperation.POST_SUBMODEL)).isTrue();
        wm.verify(0, anyRequestedFor(anyUrl()));
    }

    @Test
    void queryOnlyProfileOffersNothingBelowTheSubmodel() {
        var client = SubmodelRepositoryClient.builder(wm.baseUrl())
                .profile(SubmodelRepositoryProfile.SSP_005_V3_2).build();

        assertThatThrownBy(() -> client.getSubmodel(SUBMODEL_ID))
                .isInstanceOf(OperationNotSupportedByProfileException.class);
        assertThatThrownBy(() -> client.getAllSubmodels(PageRequest.unpaged()))
                .isInstanceOf(OperationNotSupportedByProfileException.class);
        assertThatThrownBy(() -> client.getSignedSubmodel(SUBMODEL_ID))
                .isInstanceOf(OperationNotSupportedByProfileException.class);
        wm.verify(0, anyRequestedFor(anyUrl()));
    }

    @Test
    void versionGatesRecentChangesAndSignature() {
        var v31 = SubmodelRepositoryClient.builder(wm.baseUrl()).apiVersion(ApiVersion.V3_1).build();

        assertThatThrownBy(() -> v31.getRecentlyChangedSubmodels(SubmodelRecentChangesFilter.none(),
                PageRequest.unpaged())).isInstanceOf(OperationNotSupportedByProfileException.class)
                .hasMessageContaining("requires V3.2");
        assertThatThrownBy(() -> v31.getSubmodelAtDate(SUBMODEL_ID, Instant.EPOCH))
                .isInstanceOf(OperationNotSupportedByProfileException.class);
        assertThat(v31.supports(SubmodelRepositoryOperation.QUERY_SUBMODELS)).isTrue();
        wm.verify(0, anyRequestedFor(anyUrl()));
    }

    @Test
    void detectsBasyxProfilesAndCombinesThemForBoundClients() {
        // what BaSyx milestone-15 (aas-environment) reports
        wm.stubFor(get("/description").willReturn(okJson("""
                {"profiles":[
                 "https://admin-shell.io/aas/API/3/0/AssetAdministrationShellRepositoryServiceSpecification/SSP-001",
                 "https://admin-shell.io/aas/API/3/0/SubmodelRepositoryServiceSpecification/SSP-001",
                 "https://admin-shell.io/aas/API/3/0/SubmodelRepositoryServiceSpecification/SSP-002",
                 "https://admin-shell.io/aas/API/3/0/SubmodelRepositoryServiceSpecification/SSP-003",
                 "https://admin-shell.io/aas/API/3/0/SubmodelRepositoryServiceSpecification/SSP-004",
                 "https://basyx.org/aas/API/3/0/BaSyxServiceSpecification/SSP-001"]}""")));

        var client = SubmodelRepositoryClient.builder(wm.baseUrl()).detectProfile().build();
        var bound = client.submodel(SUBMODEL_ID);

        assertThat(client.apiVersion()).isEqualTo(ApiVersion.V3_0);
        assertThat(client.activeProfiles().profiles()).containsExactly(SubmodelRepositoryProfile.SSP_001_V3_0,
                SubmodelRepositoryProfile.SSP_002_V3_0, SubmodelRepositoryProfile.SSP_003_V3_0,
                SubmodelRepositoryProfile.SSP_004_V3_0);
        assertThat(bound.activeProfiles().profiles()).hasSize(4)
                .startsWith(SubmodelServiceProfile.SSP_001_V3_0, SubmodelServiceProfile.SSP_002_V3_0)
                .last().isInstanceOf(SubmodelSuperpathProfile.class);
        assertThat(bound.supports(SubmodelServiceOperation.INVOKE_OPERATION)).isTrue();
        wm.verify(1, getRequestedFor(urlEqualTo("/description")));
    }
}
```

- [ ] **Step 2: Run the test**

Run: `mvn -pl aas.clients.submodel-repository -am test -Dtest='SubmodelRepositoryClientProfileTest' -Dsurefire.failIfNoSpecifiedTests=false -Dgpg.skip=true 2>&1 | grep -E 'Tests run:|FAIL|ERROR|BUILD' | tail -15`
Expected: 5 tests pass; `BUILD SUCCESS`.

- [ ] **Step 3: Commit**

```bash
git add aas.clients.submodel-repository/src/test/java/org/eclipse/slm/aas/clients/submodelrepository/SubmodelRepositoryClientProfileTest.java
git commit -m "test(clients-submodel-repository): Pin profile enforcement and detection"
```

---

### Task 10: Spring factory `SubmodelRepositoryClientFactory`

**Files:**
- Create: `aas.clients.submodel-repository/src/main/java/org/eclipse/slm/aas/clients/submodelrepository/SubmodelRepositoryClientFactory.java`
- Test: `aas.clients.submodel-repository/src/test/java/org/eclipse/slm/aas/clients/submodelrepository/SubmodelRepositoryClientFactoryTest.java`
- Test: `aas.clients.submodel-repository/src/test/java/org/eclipse/slm/aas/clients/submodelrepository/SubmodelRepositoryClientFactorySpringTest.java`

- [ ] **Step 1: Write the failing tests**

`aas.clients.submodel-repository/src/test/java/org/eclipse/slm/aas/clients/submodelrepository/SubmodelRepositoryClientFactoryTest.java`:

```java
package org.eclipse.slm.aas.clients.submodelrepository;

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

class SubmodelRepositoryClientFactoryTest {

    @Test
    void usesConfiguredUrlWithoutDiscovery() {
        var factory = new SubmodelRepositoryClientFactory("http://configured:8081", (DiscoveryClient) null);

        var client = factory.getClient();

        assertThat(client.baseUrl()).isEqualTo("http://configured:8081");
        assertThat(client.config().auth()).isNull();
    }

    @Test
    void usesDiscoveredInstanceWithPathAndAuth() {
        var discovery = mock(DiscoveryClient.class);
        when(discovery.getInstances(SubmodelRepositoryClientFactory.DISCOVERY_SERVICE_ID)).thenReturn(List.<ServiceInstance>of(
                new DefaultServiceInstance("i1", "submodel-repository", "repo", 8081, false, Map.of("path", "api/v3.0"))));
        var auth = new BearerTokenAuthRequestInterceptor("x");

        var client = new SubmodelRepositoryClientFactory("http://configured", discovery).getClient(auth);

        assertThat(SubmodelRepositoryClientFactory.DISCOVERY_SERVICE_ID).isEqualTo("submodel-repository");
        assertThat(client.baseUrl()).isEqualTo("http://repo:8081/api/v3.0");
        assertThat(client.config().auth()).isSameAs(auth);
    }

    @Test
    void builderAllowsFurtherConfiguration() {
        var client = new SubmodelRepositoryClientFactory("http://configured", (DiscoveryClient) null)
                .clientBuilder()
                .profile(SubmodelRepositoryProfile.SSP_002_V3_0)
                .build();

        assertThat(client.activeProfiles().profiles()).containsExactly(SubmodelRepositoryProfile.SSP_002_V3_0);
    }
}
```

`aas.clients.submodel-repository/src/test/java/org/eclipse/slm/aas/clients/submodelrepository/SubmodelRepositoryClientFactorySpringTest.java`:

```java
package org.eclipse.slm.aas.clients.submodelrepository;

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
class SubmodelRepositoryClientFactorySpringTest {

    @Test
    void factoryBeanUsesConfiguredUrlWithoutDiscoveryClientBean() {
        try (var context = new AnnotationConfigApplicationContext()) {
            context.getEnvironment().getPropertySources().addFirst(new MapPropertySource("test",
                    Map.of("aas.submodel-repository.url", "http://configured-repo:8081/api/v3.0")));
            context.register(SubmodelRepositoryClientFactory.class);
            context.refresh();

            assertThat(context.getBeanProvider(DiscoveryClient.class).getIfAvailable()).isNull();
            var client = context.getBean(SubmodelRepositoryClientFactory.class).getClient();

            assertThat(client.baseUrl()).isEqualTo("http://configured-repo:8081/api/v3.0");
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
                return SubmodelRepositoryClientFactory.DISCOVERY_SERVICE_ID.equals(serviceId)
                        ? List.of(new DefaultServiceInstance("i1", serviceId, "repo.example", 1234, false,
                                Map.of("path", "/api")))
                        : List.of();
            }

            @Override
            public List<String> getServices() {
                return List.of(SubmodelRepositoryClientFactory.DISCOVERY_SERVICE_ID);
            }
        };
        try (var context = new AnnotationConfigApplicationContext()) {
            context.registerBean(DiscoveryClient.class, () -> stub);
            context.register(SubmodelRepositoryClientFactory.class);
            context.refresh();

            var client = context.getBean(SubmodelRepositoryClientFactory.class).getClient();

            assertThat(client.baseUrl()).isEqualTo("http://repo.example:1234/api");
        }
    }
}
```

- [ ] **Step 2: Run the tests to verify they fail**

Run: `mvn -pl aas.clients.submodel-repository -am test -Dtest='SubmodelRepositoryClientFactory*' -Dsurefire.failIfNoSpecifiedTests=false -Dgpg.skip=true 2>&1 | grep -E 'Tests run:|FAIL|ERROR|BUILD' | tail -15`
Expected: `COMPILATION ERROR` — `cannot find symbol … SubmodelRepositoryClientFactory`.

- [ ] **Step 3: Implement the factory**

`aas.clients.submodel-repository/src/main/java/org/eclipse/slm/aas/clients/submodelrepository/SubmodelRepositoryClientFactory.java`:

```java
package org.eclipse.slm.aas.clients.submodelrepository;

import org.eclipse.slm.aas.clients.core.auth.AuthRequestInterceptor;
import org.eclipse.slm.aas.clients.core.spring.ServiceUrlResolver;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.cloud.client.discovery.DiscoveryClient;
import org.springframework.stereotype.Component;

/**
 * Spring entry point. The URL comes from the discovery service {@code submodel-repository}
 * (optional metadata {@code path}) or the property {@code aas.submodel-repository.url}.
 */
@Component
public class SubmodelRepositoryClientFactory {

    public static final String DISCOVERY_SERVICE_ID = "submodel-repository";

    private final String configuredUrl;
    private final DiscoveryClient discoveryClient;

    @Autowired
    public SubmodelRepositoryClientFactory(@Value("${aas.submodel-repository.url:}") String configuredUrl,
                                           ObjectProvider<DiscoveryClient> discoveryClient) {
        this(configuredUrl, discoveryClient.getIfAvailable());
    }

    public SubmodelRepositoryClientFactory(String configuredUrl, DiscoveryClient discoveryClient) {
        this.configuredUrl = configuredUrl;
        this.discoveryClient = discoveryClient;
    }

    public SubmodelRepositoryClient getClient() {
        return clientBuilder().build();
    }

    public SubmodelRepositoryClient getClient(AuthRequestInterceptor auth) {
        return clientBuilder().auth(auth).build();
    }

    /** Builder with the resolved URL, for profile, timeout or version settings. */
    public SubmodelRepositoryClient.Builder clientBuilder() {
        return SubmodelRepositoryClient.builder(
                ServiceUrlResolver.resolve(configuredUrl, discoveryClient, DISCOVERY_SERVICE_ID));
    }
}
```

- [ ] **Step 4: Run the tests to verify they pass**

Run: `mvn -pl aas.clients.submodel-repository -am test -Dtest='SubmodelRepositoryClientFactory*' -Dsurefire.failIfNoSpecifiedTests=false -Dgpg.skip=true 2>&1 | grep -E 'Tests run:|FAIL|ERROR|BUILD' | tail -15`
Expected: 3 + 2 tests pass; `BUILD SUCCESS`.

- [ ] **Step 5: Commit**

```bash
git add aas.clients.submodel-repository/src/main/java/org/eclipse/slm/aas/clients/submodelrepository/SubmodelRepositoryClientFactory.java \
        aas.clients.submodel-repository/src/test/java/org/eclipse/slm/aas/clients/submodelrepository/SubmodelRepositoryClientFactoryTest.java \
        aas.clients.submodel-repository/src/test/java/org/eclipse/slm/aas/clients/submodelrepository/SubmodelRepositoryClientFactorySpringTest.java
git commit -m "feat(clients-submodel-repository): Add Spring factory"
```

---

### Task 11: Submodel repository integration test against the BaSyx AAS environment

**Files:**
- Test: `aas.clients.submodel-repository/src/test/java/org/eclipse/slm/aas/clients/submodelrepository/SubmodelRepositoryClientIntegrationTest.java`

Every test uses ids with a random prefix, so the tests stay independent within one container. Expectations that depend on BaSyx behaviour (no create on PUT, `$metadata` list → 400, nested 404/405) are commented in the test.

- [ ] **Step 1: Write the test**

`aas.clients.submodel-repository/src/test/java/org/eclipse/slm/aas/clients/submodelrepository/SubmodelRepositoryClientIntegrationTest.java`:

```java
package org.eclipse.slm.aas.clients.submodelrepository;

import org.eclipse.digitaltwin.aas4j.v3.model.KeyTypes;
import org.eclipse.digitaltwin.aas4j.v3.model.ReferenceTypes;
import org.eclipse.digitaltwin.aas4j.v3.model.Submodel;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultKey;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultReference;
import org.eclipse.slm.aas.clients.core.error.AasClientException;
import org.eclipse.slm.aas.clients.core.error.BadRequestException;
import org.eclipse.slm.aas.clients.core.error.ConflictException;
import org.eclipse.slm.aas.clients.core.error.NotFoundException;
import org.eclipse.slm.aas.clients.core.paging.PageRequest;
import org.eclipse.slm.aas.clients.core.profile.DetectionFallback;
import org.eclipse.slm.aas.clients.core.query.AasQuery;
import org.eclipse.slm.aas.clients.core.serialization.SerializationFormat;
import org.eclipse.slm.aas.clients.core.valueonly.ValueOnly;
import org.eclipse.slm.aas.clients.core.version.ApiVersion;
import org.eclipse.slm.aas.clients.submodelservice.SubmodelElementNotFoundException;
import org.eclipse.slm.aas.clients.submodelservice.SubmodelServiceOperation;
import org.eclipse.slm.aas.testcontainers.AasEnvironmentTestContainer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Submodel Repository API of the BaSyx AAS environment (milestone-15), including the Submodel Service API below
 * {@code /submodels/{id}} through {@link SubmodelRepositoryClient#submodel(String)}. Query, recent changes, signature,
 * history and the {@code $metadata}/{@code $value}/{@code $reference}/{@code $path} lists of all submodels are not
 * implemented by milestone-15 and are covered by the WireMock tests.
 */
@Testcontainers
class SubmodelRepositoryClientIntegrationTest {

    @Container
    static final AasEnvironmentTestContainer ENVIRONMENT = AasEnvironmentTestContainer.builder().build();

    private String prefix;
    private SubmodelRepositoryClient client;

    @BeforeEach
    void setUp() {
        prefix = "urn:it:" + UUID.randomUUID() + ":";
        client = SubmodelRepositoryClient.builder(ENVIRONMENT.getExternalUrl())
                .detectProfile(DetectionFallback.FAIL)
                .build();
    }

    private Submodel submodel(String name, String semanticId) {
        var submodel = Submodels.submodel(prefix + name, name);
        submodel.setSemanticId(new DefaultReference.Builder().type(ReferenceTypes.EXTERNAL_REFERENCE)
                .keys(new DefaultKey.Builder().type(KeyTypes.GLOBAL_REFERENCE).value(semanticId).build())
                .build());
        return submodel;
    }

    @Test
    void detectsTheRepositoryProfilesOfMilestone15() {
        assertThat(client.apiVersion()).isEqualTo(ApiVersion.V3_0);
        assertThat(client.activeProfiles().profiles()).containsExactly(SubmodelRepositoryProfile.SSP_001_V3_0,
                SubmodelRepositoryProfile.SSP_002_V3_0, SubmodelRepositoryProfile.SSP_003_V3_0,
                SubmodelRepositoryProfile.SSP_004_V3_0);
    }

    @Test
    void createsReadsReplacesAndDeletesSubmodels() {
        var created = client.postSubmodel(submodel("A", prefix + "sem"));
        assertThatThrownBy(() -> client.postSubmodel(submodel("A", prefix + "sem")))
                .isInstanceOf(ConflictException.class);

        var renamed = submodel("A", prefix + "sem");
        renamed.setIdShort("Renamed");
        client.putSubmodel(renamed);
        client.upsertSubmodel(renamed);
        // milestone-15 does not create on PUT
        assertThatThrownBy(() -> client.putSubmodel(submodel("Missing", prefix + "sem")))
                .isInstanceOfSatisfying(SubmodelNotFoundException.class,
                        e -> assertThat(e.getSubmodelId()).isEqualTo(prefix + "Missing"));

        assertThat(created.getId()).isEqualTo(prefix + "A");
        assertThat(client.getSubmodel(prefix + "A").getIdShort()).isEqualTo("Renamed");
        client.deleteSubmodel(prefix + "A");
        assertThat(client.findSubmodel(prefix + "A")).isEmpty();
        assertThatThrownBy(() -> client.deleteSubmodel(prefix + "A")).isInstanceOf(SubmodelNotFoundException.class);
    }

    @Test
    void filtersBySemanticIdAndPagesWithCursor() {
        var semanticId = prefix + "sem";
        client.postSubmodel(submodel("A", semanticId));
        client.postSubmodel(submodel("B", semanticId));
        client.postSubmodel(submodel("C", prefix + "other"));
        var filter = SubmodelFilter.none().withSemanticId(semanticId);

        var first = client.getAllSubmodels(filter, PageRequest.of(1));

        assertThat(first.items()).hasSize(1);
        assertThat(first.nextCursor()).isPresent();
        assertThat(client.streamAllSubmodels(filter, 1).map(Submodel::getId))
                .containsExactly(prefix + "A", prefix + "B");
        assertThat(client.streamAllSubmodels().map(Submodel::getId)).contains(prefix + "A", prefix + "C");
    }

    @Test
    void boundClientWorksBelowTheSubmodel() {
        client.postSubmodel(submodel("A", prefix + "sem"));
        var bound = client.submodel(prefix + "A");

        bound.patchSubmodelElementValue("Temp", ValueOnly.parse("\"42\""));

        assertThat(bound.getSubmodelElementValue("Temp").root().asInt()).isEqualTo(42);
        assertThat(bound.getSubmodelValue().get("Temp").asInt()).isEqualTo(42);
        assertThat(bound.getSubmodelMetadata().getSubmodelElements()).isEmpty();
        assertThatThrownBy(() -> bound.getSubmodelElement("Missing"))
                .isInstanceOf(SubmodelElementNotFoundException.class);
        assertThat(bound.supports(SubmodelServiceOperation.INVOKE_OPERATION)).isTrue();
    }

    @Test
    void serializesSubmodelsAtTheRepositoryRoot() {
        client.postSubmodel(submodel("A", prefix + "sem"));

        var json = client.generateSerialization(List.of(), List.of(prefix + "A"), false, SerializationFormat.JSON);

        assertThat(json.contentType()).startsWith("application/json");
        assertThat(new String(json.content(), StandardCharsets.UTF_8)).contains(prefix + "A");
    }

    @Test
    void endpointsMilestone15DoesNotImplement() {
        // the $metadata segment is parsed as a Base64 id
        assertThatThrownBy(() -> client.getAllSubmodelsMetadata(SubmodelFilter.none(), PageRequest.unpaged()))
                .isInstanceOf(BadRequestException.class);
        var v31 = SubmodelRepositoryClient.builder(ENVIRONMENT.getExternalUrl()).apiVersion(ApiVersion.V3_1).build();
        assertThatThrownBy(() -> v31.querySubmodels(AasQuery.parse("{\"$condition\":{\"$boolean\":true}}"),
                PageRequest.unpaged())).isInstanceOf(NotFoundException.class);
        client.postSubmodel(submodel("A", prefix + "sem"));
        assertThatThrownBy(() -> client.submodel(prefix + "A").getSubmodelReference())
                .isInstanceOf(NotFoundException.class);
        assertThatThrownBy(() -> client.submodel(prefix + "A").patchSubmodel(submodel("A", prefix + "sem")))
                .isInstanceOfSatisfying(AasClientException.class, e -> assertThat(e.getStatus()).isEqualTo(405));
    }
}
```

- [ ] **Step 2: Run the test (needs Docker)**

Run: `mvn -pl aas.clients.submodel-repository -am test -Dtest='SubmodelRepositoryClientIntegrationTest' -Dsurefire.failIfNoSpecifiedTests=false -Dgpg.skip=true 2>&1 | grep -E 'Tests run:|FAIL|ERROR|BUILD' | tail -15`
Expected: 6 tests pass; `BUILD SUCCESS`. (A Testcontainers warning `Target port … is not exposed` from the wait strategy is harmless; the other integration tests show it too.)

- [ ] **Step 3: Run the whole module**

Run: `mvn -pl aas.clients.submodel-repository -am test -Dtest='SubmodelRepository*' -Dsurefire.failIfNoSpecifiedTests=false -Dgpg.skip=true 2>&1 | grep -E 'Tests run:|FAIL|ERROR|BUILD' | tail -15`
Expected: 37 tests (5 + 11 + 5 + 5 + 3 + 2 + 6) pass; `BUILD SUCCESS`.

- [ ] **Step 4: Commit**

```bash
git add aas.clients.submodel-repository/src/test/java/org/eclipse/slm/aas/clients/submodelrepository/SubmodelRepositoryClientIntegrationTest.java
git commit -m "test(clients-submodel-repository): Add integration test against BaSyx AAS environment"
```

---


### Task 12: Module `aas.clients.shell-repository`, operations and profiles

**Files:**
- Modify: `pom.xml`
- Create: `aas.clients.shell-repository/pom.xml`
- Create: `aas.clients.shell-repository/src/main/java/org/eclipse/slm/aas/clients/shellrepository/AasRepositoryOperation.java`
- Create: `aas.clients.shell-repository/src/main/java/org/eclipse/slm/aas/clients/shellrepository/AasRepositoryProfile.java`
- Test: `aas.clients.shell-repository/src/test/java/org/eclipse/slm/aas/clients/shellrepository/AasRepositoryProfileTest.java`

- [ ] **Step 1: Create the module**

In the root `pom.xml`, in `<modules>`, directly after `<module>aas.clients.shell-registry</module>`, add:

```xml
        <module>aas.clients.shell-repository</module>
```

Create `aas.clients.shell-repository/pom.xml` (it depends on `aas.clients.shell-service`, which brings `aas.clients.submodel-service`):

`aas.clients.shell-repository/pom.xml`:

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

    <artifactId>aas.clients.shell-repository</artifactId>
    <packaging>jar</packaging>

    <name>Eclipse SLM AAS SDK Clients - Asset Administration Shell Repository</name>
    <description>Client for the Asset Administration Shell Repository Service API (V3.0 - V3.2).</description>

    <dependencies>
        <dependency>
            <groupId>org.eclipse.slm</groupId>
            <artifactId>aas.clients.core</artifactId>
            <version>${project.version}</version>
        </dependency>
        <!-- The /shells/{id} superpath is the AAS Service API (and brings the Submodel Service client) -->
        <dependency>
            <groupId>org.eclipse.slm</groupId>
            <artifactId>aas.clients.shell-service</artifactId>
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

`aas.clients.shell-repository/src/test/java/org/eclipse/slm/aas/clients/shellrepository/AasRepositoryProfileTest.java`:

```java
package org.eclipse.slm.aas.clients.shellrepository;

import org.eclipse.slm.aas.clients.core.version.ApiVersion;
import org.eclipse.slm.aas.clients.shellservice.AasServiceOperation;
import org.eclipse.slm.aas.clients.shellservice.AasServiceProfile;
import org.eclipse.slm.aas.clients.shellservice.AasSuperpathProfile;
import org.eclipse.slm.aas.clients.submodelservice.SubmodelServiceOperation;
import org.eclipse.slm.aas.clients.submodelservice.SubmodelSuperpathProfile;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.HashSet;

import static org.assertj.core.api.Assertions.assertThat;
import static org.eclipse.slm.aas.clients.shellrepository.AasRepositoryProfile.*;

class AasRepositoryProfileTest {

    @Test
    void catalogHasEveryProfileOfEveryVersion() {
        assertThat(Arrays.stream(values()).filter(p -> p.version() == ApiVersion.V3_0)).hasSize(2);
        assertThat(Arrays.stream(values()).filter(p -> p.version() == ApiVersion.V3_1)).hasSize(3);
        assertThat(Arrays.stream(values()).filter(p -> p.version() == ApiVersion.V3_2)).hasSize(6);
        assertThat(SSP_005_V3_2.uri()).isEqualTo(
                "https://admin-shell.io/aas/API/3/2/AssetAdministrationShellRepositoryServiceSpecification/SSP-005");
        assertThat(of(ApiVersion.V3_1, "SSP-003")).contains(SSP_003_V3_1);
        assertThat(of(ApiVersion.V3_0, "SSP-003")).isEmpty();
    }

    @Test
    void fullAndReadMapToTheAasServiceProfileOfTheSameVersion() {
        assertThat(SSP_001_V3_0.shellProfile()).isEqualTo(AasServiceProfile.SSP_001_V3_0);
        assertThat(SSP_002_V3_1.shellProfile()).isEqualTo(AasServiceProfile.SSP_002_V3_1);
        assertThat(SSP_001_V3_2.shellProfile()).isEqualTo(AasServiceProfile.SSP_001_V3_2);
    }

    @Test
    void identifiableOffersExactlyItsShellAndSubmodelOperations() {
        var shell = (AasSuperpathProfile) SSP_005_V3_2.shellProfile();
        var submodel = (SubmodelSuperpathProfile) shell.submodelProfile();

        assertThat(shell.owner()).isEqualTo(SSP_005_V3_2);
        assertThat(shell.operations()).hasSize(11).doesNotContain(
                AasServiceOperation.GET_ASSET_ADMINISTRATION_SHELL_REFERENCE,
                AasServiceOperation.GENERATE_SERIALIZATION_BY_IDS);
        assertThat(submodel.operations()).containsExactlyInAnyOrder(SubmodelServiceOperation.GET_SUBMODEL,
                SubmodelServiceOperation.PUT_SUBMODEL, SubmodelServiceOperation.GET_FILE_BY_PATH,
                SubmodelServiceOperation.PUT_FILE_BY_PATH, SubmodelServiceOperation.DELETE_FILE_BY_PATH);
        for (var profile : new AasRepositoryProfile[] {SSP_003_V3_1, SSP_004_V3_2, SSP_006_V3_2}) {
            var empty = (AasSuperpathProfile) profile.shellProfile();
            assertThat(empty.operations()).as(profile.name()).isEmpty();
            assertThat(empty.submodelProfile().operations()).as(profile.name()).isEmpty();
        }
    }

    @Test
    void operationCountsMatchSwaggerHub() {
        // SwaggerHub operation counts of the latest patch of each version, including GET /description
        assertThat(swaggerHubCount(SSP_001_V3_0)).isEqualTo(54);
        assertThat(swaggerHubCount(SSP_001_V3_1)).isEqualTo(54);
        assertThat(swaggerHubCount(SSP_001_V3_2)).isEqualTo(55);
        assertThat(swaggerHubCount(SSP_002_V3_2)).isEqualTo(25);
        assertThat(swaggerHubCount(SSP_003_V3_2)).isEqualTo(2);
        assertThat(swaggerHubCount(SSP_004_V3_2)).isEqualTo(2);
        assertThat(swaggerHubCount(SSP_005_V3_2)).isEqualTo(18);
        assertThat(swaggerHubCount(SSP_006_V3_2)).isEqualTo(2);
    }

    /** Repository, shell and submodel operations ({@code GenerateSerializationByIds} in each) plus GET /description. */
    private static int swaggerHubCount(AasRepositoryProfile profile) {
        var names = new HashSet<String>();
        profile.operations().forEach(op -> names.add(op.name()));
        var shell = profile.shellProfile();
        shell.operations().forEach(op -> names.add(op.name()));
        var submodel = shell instanceof AasServiceProfile service ? service.submodelProfile()
                : ((AasSuperpathProfile) shell).submodelProfile();
        submodel.operations().forEach(op -> names.add(op.name()));
        return names.size() + 1;
    }
}
```

- [ ] **Step 3: Run the test to verify it fails**

Run: `mvn -pl aas.clients.shell-repository -am test -Dtest='AasRepositoryProfileTest' -Dsurefire.failIfNoSpecifiedTests=false -Dgpg.skip=true 2>&1 | grep -E 'Tests run:|FAIL|ERROR|BUILD' | tail -15`
Expected: `COMPILATION ERROR` — `cannot find symbol … AasRepositoryProfile`.

- [ ] **Step 4: Implement the operations**

`aas.clients.shell-repository/src/main/java/org/eclipse/slm/aas/clients/shellrepository/AasRepositoryOperation.java`:

```java
package org.eclipse.slm.aas.clients.shellrepository;

import org.eclipse.slm.aas.clients.core.profile.ServiceOperation;
import org.eclipse.slm.aas.clients.core.version.ApiVersion;
import org.eclipse.slm.aas.clients.shellservice.AasServiceOperation;
import org.eclipse.slm.aas.clients.submodelservice.SubmodelServiceOperation;

import java.util.Collections;
import java.util.EnumSet;
import java.util.Set;

/**
 * Operations of the Asset Administration Shell Repository Service Specification that are not AAS Service or
 * Submodel Service operations (named after the spec's operationIds). The operations below
 * {@code /shells/{aasIdentifier}} are checked by the {@code AasServiceClient} returned from
 * {@link AasRepositoryClient#shell(String)}, those below {@code /shells/{aasIdentifier}/submodels/{submodelIdentifier}}
 * by its nested {@code SubmodelServiceClient}. {@code GET /description} is always allowed and therefore not listed.
 */
public enum AasRepositoryOperation implements ServiceOperation {

    GET_ALL_ASSET_ADMINISTRATION_SHELLS(ApiVersion.V3_0),
    GET_ALL_ASSET_ADMINISTRATION_SHELLS_REFERENCE(ApiVersion.V3_0),
    POST_ASSET_ADMINISTRATION_SHELL(ApiVersion.V3_0),
    DELETE_ASSET_ADMINISTRATION_SHELL_BY_ID(ApiVersion.V3_0),
    GENERATE_SERIALIZATION_BY_IDS(ApiVersion.V3_0),
    /** POST /query/shells (Query profile). */
    QUERY_ASSET_ADMINISTRATION_SHELLS(ApiVersion.V3_1),
    /** GET /shells/$recent-changes (Full profile, V3.2). */
    GET_ALL_ASSET_ADMINISTRATION_SHELLS_RECENT_CHANGES(ApiVersion.V3_2),
    /** GET /shells/{id}/$signed (Signature profile). */
    GET_ASSET_ADMINISTRATION_SHELL_BY_ID_SIGNED(ApiVersion.V3_2),
    /** GET /shells/{id}/$history (History profile). */
    GET_ASSET_ADMINISTRATION_SHELL_VERSION_BY_ID_AND_DATE(ApiVersion.V3_2);

    /** SSP-001 Full, V3.0 and V3.1. */
    static final Set<AasRepositoryOperation> FULL = Collections.unmodifiableSet(EnumSet.of(
            GET_ALL_ASSET_ADMINISTRATION_SHELLS, GET_ALL_ASSET_ADMINISTRATION_SHELLS_REFERENCE,
            POST_ASSET_ADMINISTRATION_SHELL, DELETE_ASSET_ADMINISTRATION_SHELL_BY_ID, GENERATE_SERIALIZATION_BY_IDS));

    /** SSP-001 Full, V3.2: adds GET /shells/$recent-changes. */
    static final Set<AasRepositoryOperation> FULL_V3_2 = Collections.unmodifiableSet(EnumSet.of(
            GET_ALL_ASSET_ADMINISTRATION_SHELLS, GET_ALL_ASSET_ADMINISTRATION_SHELLS_REFERENCE,
            POST_ASSET_ADMINISTRATION_SHELL, DELETE_ASSET_ADMINISTRATION_SHELL_BY_ID, GENERATE_SERIALIZATION_BY_IDS,
            GET_ALL_ASSET_ADMINISTRATION_SHELLS_RECENT_CHANGES));

    /** SSP-002 Read. */
    static final Set<AasRepositoryOperation> READ = Collections.unmodifiableSet(EnumSet.of(
            GET_ALL_ASSET_ADMINISTRATION_SHELLS, GET_ALL_ASSET_ADMINISTRATION_SHELLS_REFERENCE,
            GENERATE_SERIALIZATION_BY_IDS));

    /** SSP-003 Query (V3.1+). */
    static final Set<AasRepositoryOperation> QUERY = Collections.unmodifiableSet(EnumSet.of(
            QUERY_ASSET_ADMINISTRATION_SHELLS));

    /** SSP-004 Signature (V3.2). */
    static final Set<AasRepositoryOperation> SIGNATURE = Collections.unmodifiableSet(EnumSet.of(
            GET_ASSET_ADMINISTRATION_SHELL_BY_ID_SIGNED));

    /** SSP-005 Identifiable (V3.2): of the repository's own operations only DELETE /shells/{id}. */
    static final Set<AasRepositoryOperation> IDENTIFIABLE = Collections.unmodifiableSet(EnumSet.of(
            DELETE_ASSET_ADMINISTRATION_SHELL_BY_ID));

    /** SSP-006 History (V3.2). */
    static final Set<AasRepositoryOperation> HISTORY = Collections.unmodifiableSet(EnumSet.of(
            GET_ASSET_ADMINISTRATION_SHELL_VERSION_BY_ID_AND_DATE));

    /** AAS Service operations below {@code /shells/{id}} in the Identifiable profile: no {@code $reference}. */
    static final Set<AasServiceOperation> IDENTIFIABLE_SHELL = Collections.unmodifiableSet(EnumSet.of(
            AasServiceOperation.GET_ASSET_ADMINISTRATION_SHELL, AasServiceOperation.PUT_ASSET_ADMINISTRATION_SHELL,
            AasServiceOperation.GET_ASSET_INFORMATION, AasServiceOperation.PUT_ASSET_INFORMATION,
            AasServiceOperation.GET_THUMBNAIL, AasServiceOperation.PUT_THUMBNAIL, AasServiceOperation.DELETE_THUMBNAIL,
            AasServiceOperation.GET_ALL_SUBMODEL_REFERENCES, AasServiceOperation.POST_SUBMODEL_REFERENCE,
            AasServiceOperation.DELETE_SUBMODEL_REFERENCE, AasServiceOperation.DELETE_SUBMODEL_BY_ID));

    /** Submodel Service operations below {@code /shells/{id}/submodels/{id}} in the Identifiable profile. */
    static final Set<SubmodelServiceOperation> IDENTIFIABLE_SUBMODEL = Collections.unmodifiableSet(EnumSet.of(
            SubmodelServiceOperation.GET_SUBMODEL, SubmodelServiceOperation.PUT_SUBMODEL,
            SubmodelServiceOperation.GET_FILE_BY_PATH, SubmodelServiceOperation.PUT_FILE_BY_PATH,
            SubmodelServiceOperation.DELETE_FILE_BY_PATH));

    private final ApiVersion since;

    AasRepositoryOperation(ApiVersion since) {
        this.since = since;
    }

    @Override
    public ApiVersion since() {
        return since;
    }
}
```

- [ ] **Step 5: Implement the profiles**

`aas.clients.shell-repository/src/main/java/org/eclipse/slm/aas/clients/shellrepository/AasRepositoryProfile.java`:

```java
package org.eclipse.slm.aas.clients.shellrepository;

import org.eclipse.slm.aas.clients.core.profile.ServiceProfile;
import org.eclipse.slm.aas.clients.core.version.ApiVersion;
import org.eclipse.slm.aas.clients.shellservice.AasServiceOperation;
import org.eclipse.slm.aas.clients.shellservice.AasServiceProfile;
import org.eclipse.slm.aas.clients.shellservice.AasSuperpathProfile;
import org.eclipse.slm.aas.clients.submodelservice.SubmodelServiceOperation;
import org.eclipse.slm.aas.clients.submodelservice.SubmodelSuperpathProfile;

import java.util.Optional;
import java.util.Set;

/**
 * Profiles of the Asset Administration Shell Repository Service Specification (SwaggerHub
 * {@code Plattform_i40/AssetAdministrationShellRepositoryServiceSpecification}): SSP-001 Full, SSP-002 Read (V3.0+),
 * SSP-003 Query (V3.1+), SSP-004 Signature, SSP-005 Identifiable and SSP-006 History (V3.2).
 *
 * <p>{@link #operations()} are the repository's own operations; {@link #shellProfile()} is what the profile offers
 * below {@code /shells/{id}}, the AAS Service API (including its submodels).
 */
public enum AasRepositoryProfile implements ServiceProfile {

    /** Full profile, V3.0. */
    SSP_001_V3_0(ApiVersion.V3_0, "SSP-001", AasRepositoryOperation.FULL, AasServiceProfile.SSP_001_V3_0),
    /** Read profile, V3.0. */
    SSP_002_V3_0(ApiVersion.V3_0, "SSP-002", AasRepositoryOperation.READ, AasServiceProfile.SSP_002_V3_0),
    SSP_001_V3_1(ApiVersion.V3_1, "SSP-001", AasRepositoryOperation.FULL, AasServiceProfile.SSP_001_V3_1),
    SSP_002_V3_1(ApiVersion.V3_1, "SSP-002", AasRepositoryOperation.READ, AasServiceProfile.SSP_002_V3_1),
    /** Query profile, V3.1. */
    SSP_003_V3_1(ApiVersion.V3_1, "SSP-003", AasRepositoryOperation.QUERY, Set.of(), Set.of()),
    /** Full profile, V3.2; adds GET /shells/$recent-changes. */
    SSP_001_V3_2(ApiVersion.V3_2, "SSP-001", AasRepositoryOperation.FULL_V3_2, AasServiceProfile.SSP_001_V3_2),
    SSP_002_V3_2(ApiVersion.V3_2, "SSP-002", AasRepositoryOperation.READ, AasServiceProfile.SSP_002_V3_2),
    SSP_003_V3_2(ApiVersion.V3_2, "SSP-003", AasRepositoryOperation.QUERY, Set.of(), Set.of()),
    /** Signature profile, V3.2. */
    SSP_004_V3_2(ApiVersion.V3_2, "SSP-004", AasRepositoryOperation.SIGNATURE, Set.of(), Set.of()),
    /** Identifiable profile, V3.2. */
    SSP_005_V3_2(ApiVersion.V3_2, "SSP-005", AasRepositoryOperation.IDENTIFIABLE,
            AasRepositoryOperation.IDENTIFIABLE_SHELL, AasRepositoryOperation.IDENTIFIABLE_SUBMODEL),
    /** History profile, V3.2. */
    SSP_006_V3_2(ApiVersion.V3_2, "SSP-006", AasRepositoryOperation.HISTORY, Set.of(), Set.of());

    public static final String SPECIFICATION_NAME = "AssetAdministrationShellRepositoryServiceSpecification";

    private final ApiVersion version;
    private final String profileId;
    private final Set<AasRepositoryOperation> operations;
    private final ServiceProfile shellProfile;

    /** A profile whose {@code /shells/{id}} superpath is exactly an AAS Service profile. */
    AasRepositoryProfile(ApiVersion version, String profileId, Set<AasRepositoryOperation> operations,
                         AasServiceProfile shellProfile) {
        this.version = version;
        this.profileId = profileId;
        this.operations = operations;
        this.shellProfile = shellProfile;
    }

    /** A profile whose {@code /shells/{id}} superpath offers another set of operations. */
    AasRepositoryProfile(ApiVersion version, String profileId, Set<AasRepositoryOperation> operations,
                         Set<AasServiceOperation> shellOperations, Set<SubmodelServiceOperation> submodelOperations) {
        this.version = version;
        this.profileId = profileId;
        this.operations = operations;
        this.shellProfile = new AasSuperpathProfile(this, shellOperations,
                new SubmodelSuperpathProfile(this, submodelOperations));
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
    public Set<AasRepositoryOperation> operations() {
        return operations;
    }

    /**
     * The profile that applies below {@code /shells/{id}}: the AAS Service profile of the same version for Full
     * (SSP-001 → SSP-001) and Read (SSP-002 → SSP-002), whose operation sets (including the nested submodels) are
     * identical there; otherwise an {@link AasSuperpathProfile} with exactly the operations of this profile
     * (Identifiable), or none (Query, Signature, History).
     */
    public ServiceProfile shellProfile() {
        return shellProfile;
    }

    /** The profile with this version and id, e.g. {@code (V3_1, "SSP-002")}. */
    public static Optional<AasRepositoryProfile> of(ApiVersion version, String profileId) {
        for (var profile : values()) {
            if (profile.version == version && profile.profileId.equals(profileId)) {
                return Optional.of(profile);
            }
        }
        return Optional.empty();
    }
}
```

- [ ] **Step 6: Run the test to verify it passes**

Run: `mvn -pl aas.clients.shell-repository -am test -Dtest='AasRepositoryProfileTest' -Dsurefire.failIfNoSpecifiedTests=false -Dgpg.skip=true 2>&1 | grep -E 'Tests run:|FAIL|ERROR|BUILD' | tail -15`
Expected: 4 tests pass; `BUILD SUCCESS`.

- [ ] **Step 7: Commit**

```bash
git add pom.xml aas.clients.shell-repository/pom.xml \
        aas.clients.shell-repository/src/main/java/org/eclipse/slm/aas/clients/shellrepository/AasRepositoryOperation.java \
        aas.clients.shell-repository/src/main/java/org/eclipse/slm/aas/clients/shellrepository/AasRepositoryProfile.java \
        aas.clients.shell-repository/src/test/java/org/eclipse/slm/aas/clients/shellrepository/AasRepositoryProfileTest.java
git commit -m "feat(clients-shell-repository): Add module with operations and profiles"
```

---

### Task 13: Feign binding, result type, filters and `ShellNotFoundException`

**Files:**
- Create: `aas.clients.shell-repository/src/main/java/org/eclipse/slm/aas/clients/shellrepository/AasRepositoryApi.java`
- Create: `aas.clients.shell-repository/src/main/java/org/eclipse/slm/aas/clients/shellrepository/ShellRecentChange.java`
- Create: `aas.clients.shell-repository/src/main/java/org/eclipse/slm/aas/clients/shellrepository/ShellFilter.java`
- Create: `aas.clients.shell-repository/src/main/java/org/eclipse/slm/aas/clients/shellrepository/ShellRecentChangesFilter.java`
- Create: `aas.clients.shell-repository/src/main/java/org/eclipse/slm/aas/clients/shellrepository/ShellNotFoundException.java`

`assetIds` is a `List<String>` parameter: Feign expands it into repeated `assetIds=…` parameters; the client passes `null` for an empty list so that nothing is sent.

- [ ] **Step 1: Create the Feign interface**

`aas.clients.shell-repository/src/main/java/org/eclipse/slm/aas/clients/shellrepository/AasRepositoryApi.java`:

```java
package org.eclipse.slm.aas.clients.shellrepository;

import feign.Headers;
import feign.Param;
import feign.RequestLine;
import org.eclipse.digitaltwin.aas4j.v3.model.AssetAdministrationShell;
import org.eclipse.digitaltwin.aas4j.v3.model.Reference;
import org.eclipse.slm.aas.clients.core.paging.PagedResultDto;
import org.eclipse.slm.aas.clients.core.query.AasQuery;
import org.eclipse.slm.aas.clients.core.query.QueryResultDto;

import java.util.List;

/**
 * Raw HTTP binding of the repository's own endpoints (everything below {@code /shells/{id}} that is AAS Service API
 * is served by the bound {@code AasServiceClient}). Identifiers and {@code assetIds} are already Base64URL-encoded;
 * unset query parameters ({@code null}) are not sent. Use {@link AasRepositoryClient}.
 */
interface AasRepositoryApi {

    @RequestLine("GET /shells?assetIds={assetIds}&idShort={idShort}&limit={limit}&cursor={cursor}")
    PagedResultDto<AssetAdministrationShell> getAllAssetAdministrationShells(@Param("assetIds") List<String> assetIds,
                                                                             @Param("idShort") String idShort,
                                                                             @Param("limit") Integer limit,
                                                                             @Param("cursor") String cursor);

    @RequestLine("GET /shells/$reference?assetIds={assetIds}&idShort={idShort}&limit={limit}&cursor={cursor}")
    PagedResultDto<Reference> getAllAssetAdministrationShellsReference(@Param("assetIds") List<String> assetIds,
                                                                       @Param("idShort") String idShort,
                                                                       @Param("limit") Integer limit,
                                                                       @Param("cursor") String cursor);

    @RequestLine("POST /shells")
    @Headers("Content-Type: application/json")
    AssetAdministrationShell postAssetAdministrationShell(AssetAdministrationShell shell);

    @RequestLine("DELETE /shells/{aasIdentifier}")
    void deleteAssetAdministrationShellById(@Param("aasIdentifier") String aasIdentifier);

    @RequestLine("GET /shells/$recent-changes?assetIds={assetIds}&createdFrom={createdFrom}"
            + "&updatedFrom={updatedFrom}&limit={limit}&cursor={cursor}")
    PagedResultDto<ShellRecentChange> getAllAssetAdministrationShellsRecentChanges(
            @Param("assetIds") List<String> assetIds,
            @Param("createdFrom") String createdFrom,
            @Param("updatedFrom") String updatedFrom,
            @Param("limit") Integer limit,
            @Param("cursor") String cursor);

    @RequestLine("POST /query/shells?limit={limit}&cursor={cursor}")
    @Headers("Content-Type: application/json")
    QueryResultDto queryAssetAdministrationShells(@Param("limit") Integer limit, @Param("cursor") String cursor,
                                                  AasQuery query);

    @RequestLine("GET /shells/{aasIdentifier}/$signed")
    @Headers("Accept: text/plain")
    String getAssetAdministrationShellByIdSigned(@Param("aasIdentifier") String aasIdentifier);

    @RequestLine("GET /shells/{aasIdentifier}/$history?date={date}")
    AssetAdministrationShell getAssetAdministrationShellVersionByIdAndDate(
            @Param("aasIdentifier") String aasIdentifier, @Param("date") String date);
}
```

- [ ] **Step 2: Create the result type, the filters and the exception**

`aas.clients.shell-repository/src/main/java/org/eclipse/slm/aas/clients/shellrepository/ShellRecentChange.java`:

```java
package org.eclipse.slm.aas.clients.shellrepository;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import org.eclipse.digitaltwin.aas4j.v3.model.SpecificAssetId;

import java.util.List;

/**
 * One entry of {@code GET /shells/$recent-changes} (V3.2).
 *
 * @param type             the kind of change as sent by the server (the spec's {@code RecentChangeType} schema is
 *                         missing on SwaggerHub, so its values are not checked)
 * @param id               identifier of the shell
 * @param globalAssetId    global asset id of the shell, or {@code null}
 * @param specificAssetIds specific asset ids of the shell; empty if none
 * @param createdAt        creation time as sent by the server (ISO 8601), or {@code null}
 * @param updatedAt        time of the last change as sent by the server (ISO 8601), or {@code null}
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record ShellRecentChange(@JsonProperty("type") String type,
                                @JsonProperty("id") String id,
                                @JsonProperty("globalAssetId") String globalAssetId,
                                @JsonProperty("specificAssetIds") List<SpecificAssetId> specificAssetIds,
                                @JsonProperty("createdAt") String createdAt,
                                @JsonProperty("updatedAt") String updatedAt) {

    public ShellRecentChange {
        specificAssetIds = specificAssetIds == null ? List.of() : List.copyOf(specificAssetIds);
    }
}
```

`aas.clients.shell-repository/src/main/java/org/eclipse/slm/aas/clients/shellrepository/ShellFilter.java`:

```java
package org.eclipse.slm.aas.clients.shellrepository;

import org.eclipse.digitaltwin.aas4j.v3.model.SpecificAssetId;
import org.eclipse.slm.aas.clients.core.http.IdEncoder;

import java.util.List;

/**
 * Filter of {@code GET /shells} and {@code GET /shells/$reference}. {@code null} components and an empty
 * {@code assetIds} list are not sent. Asset ids are validated and encoded when the filter is created.
 *
 * <pre>{@code
 * var filter = ShellFilter.none().withAssetIds(List.of(
 *         new DefaultSpecificAssetId.Builder().name("globalAssetId").value("urn:example:asset:1").build()));
 * }</pre>
 *
 * @param assetIds only shells with all of these asset ids; a global asset id is given as a specific asset id named
 *                 {@code globalAssetId}. Each is sent as one {@code assetIds} parameter, the Base64URL of its JSON.
 *                 Empty for no restriction
 * @param idShort  only shells with this idShort, or {@code null} for all
 * @throws IllegalArgumentException if {@code idShort} is blank, or an asset id has a blank name or value
 */
public record ShellFilter(List<SpecificAssetId> assetIds, String idShort) {

    public ShellFilter {
        assetIds = assetIds == null ? List.of() : List.copyOf(assetIds);
        assetIds.forEach(IdEncoder::encodeSpecificAssetId);
        if (idShort != null && idShort.isBlank()) {
            throw new IllegalArgumentException("idShort must not be blank");
        }
    }

    /** No filter: all shells. */
    public static ShellFilter none() {
        return new ShellFilter(List.of(), null);
    }

    /** Returns a copy with the given asset ids (empty for no restriction). */
    public ShellFilter withAssetIds(List<SpecificAssetId> assetIds) {
        return new ShellFilter(assetIds, idShort);
    }

    /** Returns a copy with the given idShort. */
    public ShellFilter withIdShort(String idShort) {
        return new ShellFilter(assetIds, idShort);
    }
}
```

`aas.clients.shell-repository/src/main/java/org/eclipse/slm/aas/clients/shellrepository/ShellRecentChangesFilter.java`:

```java
package org.eclipse.slm.aas.clients.shellrepository;

import org.eclipse.digitaltwin.aas4j.v3.model.SpecificAssetId;
import org.eclipse.slm.aas.clients.core.http.IdEncoder;

import java.time.Instant;
import java.util.List;

/**
 * Filter of {@code GET /shells/$recent-changes} (V3.2). {@code null} components and an empty {@code assetIds} list
 * are not sent. Asset ids are validated and encoded when the filter is created.
 *
 * @param assetIds    only shells with these asset ids (see {@link ShellFilter#assetIds()}); empty for all
 * @param createdFrom only shells created at or after this instant, or {@code null}
 * @param updatedFrom only shells updated at or after this instant, or {@code null}
 * @throws IllegalArgumentException if an asset id has a blank name or value
 */
public record ShellRecentChangesFilter(List<SpecificAssetId> assetIds, Instant createdFrom, Instant updatedFrom) {

    public ShellRecentChangesFilter {
        assetIds = assetIds == null ? List.of() : List.copyOf(assetIds);
        assetIds.forEach(IdEncoder::encodeSpecificAssetId);
    }

    /** No filter: all recently changed shells. */
    public static ShellRecentChangesFilter none() {
        return new ShellRecentChangesFilter(List.of(), null, null);
    }

    /** Returns a copy with the given asset ids (empty for no restriction). */
    public ShellRecentChangesFilter withAssetIds(List<SpecificAssetId> assetIds) {
        return new ShellRecentChangesFilter(assetIds, createdFrom, updatedFrom);
    }

    /** Returns a copy with the given created-from bound. */
    public ShellRecentChangesFilter withCreatedFrom(Instant createdFrom) {
        return new ShellRecentChangesFilter(assetIds, createdFrom, updatedFrom);
    }

    /** Returns a copy with the given updated-from bound. */
    public ShellRecentChangesFilter withUpdatedFrom(Instant updatedFrom) {
        return new ShellRecentChangesFilter(assetIds, createdFrom, updatedFrom);
    }
}
```

`aas.clients.shell-repository/src/main/java/org/eclipse/slm/aas/clients/shellrepository/ShellNotFoundException.java`:

```java
package org.eclipse.slm.aas.clients.shellrepository;

import org.eclipse.slm.aas.clients.core.error.NotFoundException;

/**
 * Thrown when the repository answers 404 for an operation addressing one shell by id (get, put, delete, or the PUT
 * fallback of upsert). Carries the requested shell id. Operations of the bound client returned by
 * {@link AasRepositoryClient#shell(String)} throw the AAS Service exceptions instead.
 */
public class ShellNotFoundException extends NotFoundException {

    private final String aasId;

    /**
     * @param aasId  the (raw, not encoded) id of the shell that was not found
     * @param source the underlying 404 error; its status, messages and cause are preserved
     */
    public ShellNotFoundException(String aasId, NotFoundException source) {
        super("Asset Administration Shell '" + aasId + "' not found", source);
        this.aasId = aasId;
    }

    /** @return the raw (not encoded) id of the shell that was not found */
    public String getAasId() {
        return aasId;
    }
}
```

- [ ] **Step 3: Compile**

Run: `mvn -pl aas.clients.shell-repository -am test-compile -Dgpg.skip=true -q 2>&1 | tail -20`
Expected: no output (success).

- [ ] **Step 4: Commit**

```bash
git add aas.clients.shell-repository/src/main/java/org/eclipse/slm/aas/clients/shellrepository/AasRepositoryApi.java \
        aas.clients.shell-repository/src/main/java/org/eclipse/slm/aas/clients/shellrepository/ShellRecentChange.java \
        aas.clients.shell-repository/src/main/java/org/eclipse/slm/aas/clients/shellrepository/ShellFilter.java \
        aas.clients.shell-repository/src/main/java/org/eclipse/slm/aas/clients/shellrepository/ShellRecentChangesFilter.java \
        aas.clients.shell-repository/src/main/java/org/eclipse/slm/aas/clients/shellrepository/ShellNotFoundException.java
git commit -m "feat(clients-shell-repository): Add Feign binding, result type and filters"
```

---

### Task 14: `AasRepositoryClient`

**Files:**
- Create: `aas.clients.shell-repository/src/test/java/org/eclipse/slm/aas/clients/shellrepository/Shells.java`
- Create: `aas.clients.shell-repository/src/main/java/org/eclipse/slm/aas/clients/shellrepository/AasRepositoryClient.java`
- Test: `aas.clients.shell-repository/src/test/java/org/eclipse/slm/aas/clients/shellrepository/AasRepositoryClientRequestTest.java`

Base64URL values used by the tests: `urn:x:aas:1` → `dXJuOng6YWFzOjE`, `urn:x:aas:2` → `dXJuOng6YWFzOjI`, `urn:x:sm:1` → `dXJuOng6c206MQ`, `{"name":"serial","value":"sn-1"}` → `eyJuYW1lIjoic2VyaWFsIiwidmFsdWUiOiJzbi0xIn0`, `{"name":"globalAssetId","value":"urn:x:asset:1"}` → `eyJuYW1lIjoiZ2xvYmFsQXNzZXRJZCIsInZhbHVlIjoidXJuOng6YXNzZXQ6MSJ9` (as written by `IdEncoder.encodeSpecificAssetId`).

- [ ] **Step 1: Write the fixtures and the failing test**

`aas.clients.shell-repository/src/test/java/org/eclipse/slm/aas/clients/shellrepository/Shells.java`:

```java
package org.eclipse.slm.aas.clients.shellrepository;

import org.eclipse.digitaltwin.aas4j.v3.model.AssetAdministrationShell;
import org.eclipse.digitaltwin.aas4j.v3.model.AssetKind;
import org.eclipse.digitaltwin.aas4j.v3.model.SpecificAssetId;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultAssetAdministrationShell;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultAssetInformation;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultSpecificAssetId;

/** Test fixtures: aas4j objects and the JSON a server sends for them. */
final class Shells {

    static final String SHELL_ID = "urn:x:aas:1";
    /** Base64URL of {@link #SHELL_ID}, without padding. */
    static final String SHELL_ID_B64 = "dXJuOng6YWFzOjE";
    static final String SUBMODEL_ID = "urn:x:sm:1";
    /** Base64URL of {@link #SUBMODEL_ID}, without padding. */
    static final String SUBMODEL_ID_B64 = "dXJuOng6c206MQ";
    /** Base64URL of {@code {"name":"serial","value":"sn-1"}}. */
    static final String SERIAL_B64 = "eyJuYW1lIjoic2VyaWFsIiwidmFsdWUiOiJzbi0xIn0";
    /** Base64URL of {@code {"name":"globalAssetId","value":"urn:x:asset:1"}}. */
    static final String GLOBAL_B64 = "eyJuYW1lIjoiZ2xvYmFsQXNzZXRJZCIsInZhbHVlIjoidXJuOng6YXNzZXQ6MSJ9";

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
                 "assetInformation":{"assetKind":"Instance","globalAssetId":"urn:x:asset:1"}}""".formatted(id, idShort);
    }

    static SpecificAssetId assetId(String name, String value) {
        return new DefaultSpecificAssetId.Builder().name(name).value(value).build();
    }

    static String page(String cursor, String... items) {
        var metadata = cursor == null ? "{}" : "{\"cursor\":\"" + cursor + "\"}";
        return "{\"paging_metadata\":" + metadata + ",\"result\":[" + String.join(",", items) + "]}";
    }
}
```

`aas.clients.shell-repository/src/test/java/org/eclipse/slm/aas/clients/shellrepository/AasRepositoryClientRequestTest.java`:

```java
package org.eclipse.slm.aas.clients.shellrepository;

import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import org.eclipse.digitaltwin.aas4j.v3.model.AssetAdministrationShell;
import org.eclipse.slm.aas.clients.core.auth.BearerTokenAuthRequestInterceptor;
import org.eclipse.slm.aas.clients.core.error.ConflictException;
import org.eclipse.slm.aas.clients.core.error.NotFoundException;
import org.eclipse.slm.aas.clients.core.paging.PageRequest;
import org.eclipse.slm.aas.clients.core.serialization.SerializationFormat;
import org.eclipse.slm.aas.clients.core.valueonly.ValueOnly;
import org.eclipse.slm.aas.clients.core.version.ApiVersion;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import java.nio.charset.StandardCharsets;
import java.util.List;

import static com.github.tomakehurst.wiremock.client.WireMock.*;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.eclipse.slm.aas.clients.shellrepository.Shells.*;

class AasRepositoryClientRequestTest {

    @RegisterExtension
    static WireMockExtension wm = WireMockExtension.newInstance().options(wireMockConfig().dynamicPort()).build();

    private AasRepositoryClient client;

    @BeforeEach
    void setUp() {
        client = AasRepositoryClient.builder(wm.baseUrl()).auth(new BearerTokenAuthRequestInterceptor("t0k")).build();
    }

    @Test
    void getAllShellsSendsRepeatedAssetIdsIdShortAndPaging() {
        wm.stubFor(get(urlPathEqualTo("/shells")).willReturn(okJson(page("c2", shellJson(SHELL_ID, "a")))));
        var filter = ShellFilter.none().withIdShort("a")
                .withAssetIds(List.of(assetId("serial", "sn-1"), assetId("globalAssetId", "urn:x:asset:1")));

        var page = client.getAllShells(filter, new PageRequest(5, "c1"));

        assertThat(page.items()).extracting(AssetAdministrationShell::getId).containsExactly(SHELL_ID);
        assertThat(page.nextCursor()).contains("c2");
        wm.verify(getRequestedFor(urlEqualTo("/shells?assetIds=" + SERIAL_B64 + "&assetIds=" + GLOBAL_B64
                + "&idShort=a&limit=5&cursor=c1")).withHeader("Authorization", equalTo("Bearer t0k")));
    }

    @Test
    void unsetFilterIsNotSentAndStreamFollowsCursor() {
        wm.stubFor(get(urlPathEqualTo("/shells")).withQueryParam("cursor", absent())
                .willReturn(okJson(page("c1", shellJson(SHELL_ID, "a")))));
        wm.stubFor(get(urlPathEqualTo("/shells")).withQueryParam("cursor", equalTo("c1"))
                .willReturn(okJson(page(null, shellJson("urn:x:aas:2", "b")))));

        assertThat(client.streamAllShells().map(AssetAdministrationShell::getId))
                .containsExactly(SHELL_ID, "urn:x:aas:2");
        wm.verify(getRequestedFor(urlEqualTo("/shells")));
        wm.verify(getRequestedFor(urlEqualTo("/shells?cursor=c1")));
    }

    @Test
    void referencePage() {
        wm.stubFor(get(urlPathEqualTo("/shells/$reference")).willReturn(okJson(page(null,
                "{\"type\":\"ModelReference\",\"keys\":[{\"type\":\"AssetAdministrationShell\",\"value\":\"urn:x:aas:1\"}]}"))));

        var references = client.getAllShellsReference(ShellFilter.none().withIdShort("a"), PageRequest.of(3));

        assertThat(references.items().get(0).getKeys().get(0).getValue()).isEqualTo(SHELL_ID);
        wm.verify(getRequestedFor(urlEqualTo("/shells/$reference?idShort=a&limit=3")));
    }

    @Test
    void postGetPutAndDeleteShell() {
        wm.stubFor(post("/shells").willReturn(aResponse().withStatus(201)
                .withHeader("Content-Type", "application/json").withBody(shellJson(SHELL_ID, "a"))));
        wm.stubFor(get("/shells/" + SHELL_ID_B64).willReturn(okJson(shellJson(SHELL_ID, "a"))));
        wm.stubFor(put("/shells/" + SHELL_ID_B64).willReturn(noContent()));
        wm.stubFor(delete("/shells/" + SHELL_ID_B64).willReturn(noContent()));

        assertThat(client.postShell(shell(SHELL_ID, "a")).getIdShort()).isEqualTo("a");
        assertThat(client.getShell(SHELL_ID).getId()).isEqualTo(SHELL_ID);
        client.putShell(shell(SHELL_ID, "renamed"));
        client.deleteShell(SHELL_ID);

        wm.verify(postRequestedFor(urlEqualTo("/shells")).withHeader("Content-Type", containing("application/json"))
                .withRequestBody(matchingJsonPath("$.id", equalTo(SHELL_ID))));
        wm.verify(putRequestedFor(urlEqualTo("/shells/" + SHELL_ID_B64))
                .withRequestBody(matchingJsonPath("$.idShort", equalTo("renamed"))));
        wm.verify(deleteRequestedFor(urlEqualTo("/shells/" + SHELL_ID_B64)));
    }

    @Test
    void notFoundOnOneShellIsShellNotFound() {
        wm.stubFor(any(urlPathMatching("/shells/" + SHELL_ID_B64 + ".*")).willReturn(aResponse().withStatus(404)));

        assertThatThrownBy(() -> client.getShell(SHELL_ID)).isInstanceOfSatisfying(ShellNotFoundException.class,
                e -> assertThat(e.getAasId()).isEqualTo(SHELL_ID));
        assertThat(client.findShell(SHELL_ID)).isEmpty();
        assertThatThrownBy(() -> client.putShell(shell(SHELL_ID, "a"))).isInstanceOf(ShellNotFoundException.class);
        assertThatThrownBy(() -> client.deleteShell(SHELL_ID)).isInstanceOf(ShellNotFoundException.class);
        assertThatThrownBy(() -> client.shell(SHELL_ID).getAssetInformation())
                .isInstanceOf(NotFoundException.class).isNotInstanceOf(ShellNotFoundException.class);
    }

    @Test
    void upsertPostsAndFallsBackToPutOnConflict() {
        wm.stubFor(post("/shells").willReturn(aResponse().withStatus(409)));
        wm.stubFor(put("/shells/" + SHELL_ID_B64).willReturn(noContent()));
        var shell = shell(SHELL_ID, "a");

        assertThat(client.upsertShell(shell)).isSameAs(shell);
        assertThatThrownBy(() -> client.postShell(shell)).isInstanceOf(ConflictException.class);
        wm.verify(putRequestedFor(urlEqualTo("/shells/" + SHELL_ID_B64)));
    }

    @Test
    void boundShellAndNestedSubmodelUseTheSuperpaths() {
        var prefixed = AasRepositoryClient.builder(wm.baseUrl() + "/api").apiVersion(ApiVersion.V3_1).build();
        var nested = "/api/shells/" + SHELL_ID_B64 + "/submodels/" + SUBMODEL_ID_B64;
        wm.stubFor(get("/api/shells/" + SHELL_ID_B64 + "/asset-information")
                .willReturn(okJson("{\"assetKind\":\"Instance\",\"globalAssetId\":\"urn:x:asset:1\"}")));
        wm.stubFor(get(urlPathEqualTo(nested + "/submodel-elements/Temp/$value")).willReturn(okJson("\"21\"")));
        wm.stubFor(patch(urlEqualTo(nested + "/$value")).willReturn(noContent()));

        var shell = prefixed.shell(SHELL_ID);
        var submodel = shell.submodel(SUBMODEL_ID);

        assertThat(shell.getAssetInformation().getGlobalAssetId()).isEqualTo("urn:x:asset:1");
        assertThat(submodel.getSubmodelElementValue("Temp").root().asInt()).isEqualTo(21);
        submodel.patchSubmodelValue(ValueOnly.parse("{\"Temp\":22}"));
        assertThat(shell.shellUrl()).isEqualTo(wm.baseUrl() + "/api/shells/" + SHELL_ID_B64);
        assertThat(submodel.submodelUrl()).isEqualTo(wm.baseUrl() + nested);
        assertThat(submodel.apiVersion()).isEqualTo(ApiVersion.V3_1);
        wm.verify(patchRequestedFor(urlEqualTo(nested + "/$value")).withRequestBody(equalToJson("{\"Temp\":22}")));
    }

    @Test
    void argumentsAreCheckedBeforeAnyRequest() {
        assertThatThrownBy(() -> client.getAllShells(null, PageRequest.unpaged()))
                .isInstanceOf(NullPointerException.class).hasMessage("filter");
        assertThatThrownBy(() -> ShellFilter.none().withAssetIds(List.of(assetId("serial", " "))))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> ShellFilter.none().withIdShort("")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> client.shell(" ")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> client.putShell(shell(null, "a"))).isInstanceOf(NullPointerException.class);
        wm.verify(0, anyRequestedFor(anyUrl()));
    }

    @Test
    void serializationGoesToTheRepositoryRoot() {
        wm.stubFor(get(urlPathEqualTo("/serialization")).willReturn(aResponse().withStatus(200)
                .withHeader("Content-Type", "application/xml").withBody("<environment/>")));

        var xml = client.generateSerialization(List.of(SHELL_ID), List.of(SUBMODEL_ID), true, SerializationFormat.XML);

        assertThat(xml.content()).asString(StandardCharsets.UTF_8).isEqualTo("<environment/>");
        wm.verify(getRequestedFor(urlEqualTo("/serialization?aasIds=" + SHELL_ID_B64 + "&submodelIds="
                + SUBMODEL_ID_B64 + "&includeConceptDescriptions=true")).withHeader("Accept", equalTo("application/xml")));
    }
}
```

- [ ] **Step 2: Run the test to verify it fails**

Run: `mvn -pl aas.clients.shell-repository -am test -Dtest='AasRepositoryClientRequestTest' -Dsurefire.failIfNoSpecifiedTests=false -Dgpg.skip=true 2>&1 | grep -E 'Tests run:|FAIL|ERROR|BUILD' | tail -15`
Expected: `COMPILATION ERROR` — `cannot find symbol … AasRepositoryClient`.

- [ ] **Step 3: Implement the client**

`aas.clients.shell-repository/src/main/java/org/eclipse/slm/aas/clients/shellrepository/AasRepositoryClient.java`:

```java
package org.eclipse.slm.aas.clients.shellrepository;

import org.eclipse.digitaltwin.aas4j.v3.model.AssetAdministrationShell;
import org.eclipse.digitaltwin.aas4j.v3.model.Reference;
import org.eclipse.digitaltwin.aas4j.v3.model.SpecificAssetId;
import org.eclipse.slm.aas.clients.core.attachment.Attachment;
import org.eclipse.slm.aas.clients.core.client.AbstractAasClient;
import org.eclipse.slm.aas.clients.core.client.AbstractAasClientBuilder;
import org.eclipse.slm.aas.clients.core.error.AasClientException;
import org.eclipse.slm.aas.clients.core.error.ConflictException;
import org.eclipse.slm.aas.clients.core.error.NotFoundException;
import org.eclipse.slm.aas.clients.core.http.AasClientConfig;
import org.eclipse.slm.aas.clients.core.http.AasFeignClientFactory;
import org.eclipse.slm.aas.clients.core.http.IdEncoder;
import org.eclipse.slm.aas.clients.core.paging.Page;
import org.eclipse.slm.aas.clients.core.paging.PageRequest;
import org.eclipse.slm.aas.clients.core.paging.Pages;
import org.eclipse.slm.aas.clients.core.profile.ActiveProfiles;
import org.eclipse.slm.aas.clients.core.profile.OperationNotSupportedByProfileException;
import org.eclipse.slm.aas.clients.core.query.AasQuery;
import org.eclipse.slm.aas.clients.core.query.QueryPage;
import org.eclipse.slm.aas.clients.core.serialization.SerializationApi;
import org.eclipse.slm.aas.clients.core.serialization.SerializationFormat;
import org.eclipse.slm.aas.clients.shellservice.AasServiceClient;
import org.eclipse.slm.aas.clients.shellservice.AasServiceOperation;

import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Supplier;
import java.util.stream.Stream;

import static org.eclipse.slm.aas.clients.shellrepository.AasRepositoryOperation.*;

/**
 * Client for the Asset Administration Shell Repository Service API (V3.0 - V3.2, profiles SSP-001 Full to SSP-006
 * History).
 *
 * <p>The repository's own operations (listing, creating and deleting shells, query, recent changes, signed and
 * historic shells, serialization) are methods of this client. Everything below {@code /shells/{id}} is the AAS
 * Service API: {@link #shell(String)} returns an {@link AasServiceClient} bound to that path, whose
 * {@link AasServiceClient#submodel(String)} reaches {@code /shells/{id}/submodels/{id}}. The bound clients check
 * their operations against {@link AasRepositoryProfile#shellProfile()} of the active profiles. The shortcuts
 * {@link #getShell(String)}, {@link #findShell(String)}, {@link #putShell(AssetAdministrationShell)} and
 * {@link #upsertShell(AssetAdministrationShell)} use the bound client and map a 404 to
 * {@link ShellNotFoundException}.
 *
 * <p>Every operation first checks that the active profile supports it and throws
 * {@link OperationNotSupportedByProfileException} without sending a request otherwise. Identifiers passed to this
 * client are raw; Base64URL encoding is done internally. HTTP errors are mapped to subclasses of
 * {@link AasClientException}. Instances are thread-safe.
 *
 * <pre>{@code
 * var repository = AasRepositoryClient.builder("http://localhost:8081").detectProfile().build();
 * repository.postShell(shell);
 * repository.shell(shell.getId()).postSubmodelReference(submodelReference);
 * }</pre>
 */
public class AasRepositoryClient extends AbstractAasClient {

    private final AasRepositoryApi api;
    private final SerializationApi serializationApi;

    AasRepositoryClient(AasClientConfig config) {
        super(config, List.of(AasRepositoryProfile.values()));
        this.api = AasFeignClientFactory.create(AasRepositoryApi.class, config);
        this.serializationApi = AasFeignClientFactory.create(SerializationApi.class, config);
    }

    /**
     * Starts building a client.
     *
     * @param baseUrl base URL of the repository, including an optional path prefix such as
     *                {@code http://host:8081/api/v3.0}; the shells are at {@code {baseUrl}/shells}
     * @return a new builder
     */
    public static Builder builder(String baseUrl) {
        return new Builder(baseUrl);
    }

    // --- One shell: the AAS Service API ---------------------------------------------------------

    /**
     * Returns a client for the AAS Service API of one shell, at {@code {baseUrl}/shells/{Base64URL(aasId)}}. No
     * request is sent. The returned client shares this client's configuration and checks its operations against the
     * {@link AasRepositoryProfile#shellProfile()} of the active profiles; an unrestricted client returns an
     * unrestricted one. Its {@link AasServiceClient#submodel(String)} reaches the submodels of the shell.
     *
     * @param aasId identifier of the shell (not encoded)
     * @return the bound AAS Service client
     */
    public AasServiceClient shell(String aasId) {
        var encoded = IdEncoder.encode(checkId(aasId));
        return AasServiceClient.boundTo(config(), "/shells/" + encoded, shellProfiles());
    }

    private ActiveProfiles shellProfiles() {
        var active = activeProfiles();
        if (active.isUnrestricted()) {
            return ActiveProfiles.unrestricted(active.apiVersion());
        }
        return ActiveProfiles.of(active.apiVersion(), active.profiles().stream()
                .map(p -> ((AasRepositoryProfile) p).shellProfile())
                .distinct()
                .toList());
    }

    /**
     * Returns a shell ({@code GET /shells/{id}}) through {@link #shell(String)}. Requires SSP-001, SSP-002 or SSP-005.
     *
     * @param aasId identifier of the shell (not encoded)
     * @return the shell
     * @throws ShellNotFoundException                  if the repository has no shell with this id
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on other HTTP or transport errors
     */
    public AssetAdministrationShell getShell(String aasId) {
        var bound = shell(aasId);
        return onShell(aasId, bound::getAssetAdministrationShell);
    }

    /**
     * Like {@link #getShell(String)}, but returns empty on 404. Other errors are thrown.
     *
     * @param aasId identifier of the shell (not encoded)
     * @return the shell, or empty if the repository answered 404
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on HTTP errors other than 404, or transport errors
     */
    public Optional<AssetAdministrationShell> findShell(String aasId) {
        try {
            return Optional.of(getShell(aasId));
        } catch (ShellNotFoundException e) {
            return Optional.empty();
        }
    }

    /**
     * Replaces the shell with the id of {@code shell} ({@code PUT /shells/{id}}) through {@link #shell(String)}.
     * V3.1+ servers may create it if missing; V3.0 servers (and BaSyx milestone-15) answer 404. Requires SSP-001 or
     * SSP-005.
     *
     * @param shell the new shell; its id selects the shell to replace
     * @throws ShellNotFoundException                  on 404
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on other HTTP or transport errors
     */
    public void putShell(AssetAdministrationShell shell) {
        var id = checkId(Objects.requireNonNull(shell, "shell").getId());
        var bound = shell(id);
        onShell(id, () -> {
            bound.putAssetAdministrationShell(shell);
            return null;
        });
    }

    /**
     * Creates the shell with POST, or replaces it with PUT if it already exists (409). Works with V3.0 servers.
     * Requires SSP-001; both operations are checked before the first request.
     *
     * <p>After a successful POST the result is the server's representation; after the PUT fallback it is the given
     * {@code shell} itself, because PUT answers 204 without a body.
     *
     * @param shell the shell to create or replace
     * @return the server's representation (POST path) or {@code shell} (PUT path)
     * @throws ShellNotFoundException                  if the PUT fallback answers 404, e.g. after a concurrent delete
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on other HTTP or transport errors
     */
    public AssetAdministrationShell upsertShell(AssetAdministrationShell shell) {
        var id = checkId(Objects.requireNonNull(shell, "shell").getId());
        require(POST_ASSET_ADMINISTRATION_SHELL);
        shell(id).activeProfiles().require(AasServiceOperation.PUT_ASSET_ADMINISTRATION_SHELL);
        try {
            return api.postAssetAdministrationShell(shell);
        } catch (ConflictException e) {
            putShell(shell);
            return shell;
        }
    }

    // --- Repository: write ------------------------------------------------------------------------

    /**
     * Creates a shell. Requires SSP-001.
     *
     * @param shell the shell to create
     * @return the shell as represented by the server
     * @throws ConflictException                       if a shell with this id already exists
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on other HTTP or transport errors
     */
    public AssetAdministrationShell postShell(AssetAdministrationShell shell) {
        Objects.requireNonNull(shell, "shell");
        require(POST_ASSET_ADMINISTRATION_SHELL);
        return api.postAssetAdministrationShell(shell);
    }

    /**
     * Deletes a shell. The submodels it references are not deleted (they live in the Submodel Repository). Requires
     * SSP-001 or SSP-005.
     *
     * @param aasId identifier of the shell (not encoded)
     * @throws ShellNotFoundException                  on 404
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on other HTTP or transport errors
     */
    public void deleteShell(String aasId) {
        var encoded = IdEncoder.encode(checkId(aasId));
        require(DELETE_ASSET_ADMINISTRATION_SHELL_BY_ID);
        onShell(aasId, () -> {
            api.deleteAssetAdministrationShellById(encoded);
            return null;
        });
    }

    // --- Repository: read -------------------------------------------------------------------------

    /**
     * Returns one page of shells without filter. Requires SSP-001 or SSP-002.
     *
     * @param pageRequest page size and cursor; use {@link PageRequest#unpaged()} for server defaults
     * @return the page, including the cursor of the next page if there is one
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on HTTP or transport errors
     */
    public Page<AssetAdministrationShell> getAllShells(PageRequest pageRequest) {
        return getAllShells(ShellFilter.none(), pageRequest);
    }

    /**
     * Returns one page of the shells that match {@code filter}. Requires SSP-001 or SSP-002.
     *
     * @param filter      asset ids and idShort; {@link ShellFilter#none()} for all
     * @param pageRequest page size and cursor; use {@link PageRequest#unpaged()} for server defaults
     * @return the page, including the cursor of the next page if there is one
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on HTTP or transport errors
     */
    public Page<AssetAdministrationShell> getAllShells(ShellFilter filter, PageRequest pageRequest) {
        Objects.requireNonNull(filter, "filter");
        Objects.requireNonNull(pageRequest, "pageRequest");
        require(GET_ALL_ASSET_ADMINISTRATION_SHELLS);
        return api.getAllAssetAdministrationShells(assetIdsParam(filter.assetIds()), filter.idShort(),
                pageRequest.limit(), pageRequest.cursor()).toPage();
    }

    /**
     * Lazily streams all shells using the server's default page size. Requires SSP-001 or SSP-002.
     *
     * @return the stream of all shells
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      (from the terminal operation) on HTTP or transport errors
     */
    public Stream<AssetAdministrationShell> streamAllShells() {
        return streamAllShells(ShellFilter.none());
    }

    /**
     * Lazily streams all shells, fetching {@code pageSize} per request. Requires SSP-001 or SSP-002.
     *
     * @param pageSize number of shells requested per page
     * @return the stream of all shells
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      (from the terminal operation) on HTTP or transport errors
     */
    public Stream<AssetAdministrationShell> streamAllShells(int pageSize) {
        return streamAllShells(ShellFilter.none(), pageSize);
    }

    /**
     * Lazily streams all shells that match {@code filter}, using the server's default page size. Requires SSP-001
     * or SSP-002.
     *
     * @param filter asset ids and idShort
     * @return the stream of matching shells
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      (from the terminal operation) on HTTP or transport errors
     */
    public Stream<AssetAdministrationShell> streamAllShells(ShellFilter filter) {
        Objects.requireNonNull(filter, "filter");
        require(GET_ALL_ASSET_ADMINISTRATION_SHELLS);
        return Pages.streamAll(PageRequest.unpaged(), page -> getAllShells(filter, page));
    }

    /**
     * Lazily streams all shells that match {@code filter}, fetching {@code pageSize} per request. Requires SSP-001
     * or SSP-002.
     *
     * @param filter   asset ids and idShort
     * @param pageSize number of shells requested per page
     * @return the stream of matching shells
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      (from the terminal operation) on HTTP or transport errors
     */
    public Stream<AssetAdministrationShell> streamAllShells(ShellFilter filter, int pageSize) {
        Objects.requireNonNull(filter, "filter");
        require(GET_ALL_ASSET_ADMINISTRATION_SHELLS);
        return Pages.streamAll(PageRequest.of(pageSize), page -> getAllShells(filter, page));
    }

    /**
     * Returns one page of model references to shells. Requires SSP-001 or SSP-002.
     *
     * @param filter      asset ids and idShort; {@link ShellFilter#none()} for all
     * @param pageRequest page size and cursor; use {@link PageRequest#unpaged()} for server defaults
     * @return the page, including the cursor of the next page if there is one
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on HTTP or transport errors
     */
    public Page<Reference> getAllShellsReference(ShellFilter filter, PageRequest pageRequest) {
        Objects.requireNonNull(filter, "filter");
        Objects.requireNonNull(pageRequest, "pageRequest");
        require(GET_ALL_ASSET_ADMINISTRATION_SHELLS_REFERENCE);
        return api.getAllAssetAdministrationShellsReference(assetIdsParam(filter.assetIds()), filter.idShort(),
                pageRequest.limit(), pageRequest.cursor()).toPage();
    }

    // --- Recent changes (SSP-001, V3.2) -----------------------------------------------------------

    /**
     * Returns one page of recently changed shells ({@code GET /shells/$recent-changes}). Requires SSP-001, V3.2+.
     *
     * @param filter      asset ids and time bounds; {@link ShellRecentChangesFilter#none()} for all
     * @param pageRequest page size and cursor; use {@link PageRequest#unpaged()} for server defaults
     * @return the page, including the cursor of the next page if there is one
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on HTTP or transport errors
     */
    public Page<ShellRecentChange> getRecentlyChangedShells(ShellRecentChangesFilter filter, PageRequest pageRequest) {
        Objects.requireNonNull(filter, "filter");
        Objects.requireNonNull(pageRequest, "pageRequest");
        require(GET_ALL_ASSET_ADMINISTRATION_SHELLS_RECENT_CHANGES);
        return api.getAllAssetAdministrationShellsRecentChanges(assetIdsParam(filter.assetIds()),
                instantParam(filter.createdFrom()), instantParam(filter.updatedFrom()),
                pageRequest.limit(), pageRequest.cursor()).toPage();
    }

    /**
     * Lazily streams all recently changed shells that match {@code filter}, fetching {@code pageSize} per request.
     * Requires SSP-001, V3.2+.
     *
     * @param filter   asset ids and time bounds
     * @param pageSize number of entries requested per page
     * @return the stream of changes
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      (from the terminal operation) on HTTP or transport errors
     */
    public Stream<ShellRecentChange> streamAllRecentlyChangedShells(ShellRecentChangesFilter filter, int pageSize) {
        Objects.requireNonNull(filter, "filter");
        require(GET_ALL_ASSET_ADMINISTRATION_SHELLS_RECENT_CHANGES);
        return Pages.streamAll(PageRequest.of(pageSize), page -> getRecentlyChangedShells(filter, page));
    }

    // --- Query (SSP-003, V3.1+) -------------------------------------------------------------------

    /**
     * Queries shells with an AAS query. Requires SSP-003, V3.1+.
     *
     * @param query       the query to run
     * @param pageRequest page size and cursor; use {@link PageRequest#unpaged()} for server defaults
     * @return one page of results, which may contain shells or only identifiers ({@code $select: "id"})
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on HTTP or transport errors
     */
    public QueryPage<AssetAdministrationShell> queryShells(AasQuery query, PageRequest pageRequest) {
        Objects.requireNonNull(query, "query");
        Objects.requireNonNull(pageRequest, "pageRequest");
        require(QUERY_ASSET_ADMINISTRATION_SHELLS);
        return api.queryAssetAdministrationShells(pageRequest.limit(), pageRequest.cursor(), query)
                .toQueryPage(AssetAdministrationShell.class);
    }

    // --- Signature (SSP-004) and history (SSP-006), V3.2 ----------------------------------------------

    /**
     * Returns the shell as a signed JSON Web Signature in compact serialization ({@code GET /shells/{id}/$signed}).
     * The client does not verify the signature. Requires SSP-004, V3.2+.
     *
     * @param aasId identifier of the shell (not encoded)
     * @return the JWS as sent by the server
     * @throws ShellNotFoundException                  on 404
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on other HTTP or transport errors
     */
    public String getSignedShell(String aasId) {
        var encoded = IdEncoder.encode(checkId(aasId));
        require(GET_ASSET_ADMINISTRATION_SHELL_BY_ID_SIGNED);
        return onShell(aasId, () -> api.getAssetAdministrationShellByIdSigned(encoded));
    }

    /**
     * Returns the shell as it was at {@code date} ({@code GET /shells/{id}/$history}). Requires SSP-006, V3.2+.
     *
     * @param aasId identifier of the shell (not encoded)
     * @param date  the point in time
     * @return the shell at that time
     * @throws ShellNotFoundException                  on 404
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on other HTTP or transport errors
     */
    public AssetAdministrationShell getShellAtDate(String aasId, Instant date) {
        var encoded = IdEncoder.encode(checkId(aasId));
        Objects.requireNonNull(date, "date");
        require(GET_ASSET_ADMINISTRATION_SHELL_VERSION_BY_ID_AND_DATE);
        return onShell(aasId, () -> api.getAssetAdministrationShellVersionByIdAndDate(encoded, date.toString()));
    }

    // --- Serialization ----------------------------------------------------------------------------

    /**
     * Generates a serialization ({@code GET /serialization}) of the given shells and submodels. Requires SSP-001 or
     * SSP-002.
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

    // --- Helpers ----------------------------------------------------------------------------------

    private static List<String> encodeAll(List<String> ids) {
        return ids.isEmpty() ? null : ids.stream().map(IdEncoder::encode).toList();
    }

    /** {@code null} for an empty list: Feign would otherwise send a dangling {@code assetIds} parameter. */
    private static List<String> assetIdsParam(List<SpecificAssetId> assetIds) {
        return assetIds.isEmpty() ? null : assetIds.stream().map(IdEncoder::encodeSpecificAssetId).toList();
    }

    private static String instantParam(Instant instant) {
        return instant == null ? null : instant.toString();
    }

    private static String checkId(String id) {
        Objects.requireNonNull(id, "aasId");
        if (id.isBlank()) {
            throw new IllegalArgumentException("aasId must not be blank");
        }
        return id;
    }

    private static <T> T onShell(String aasId, Supplier<T> call) {
        try {
            return call.get();
        } catch (ShellNotFoundException e) {
            throw e;
        } catch (NotFoundException e) {
            throw new ShellNotFoundException(aasId, e);
        }
    }

    // --- Builder ----------------------------------------------------------------------------------

    /**
     * Builder for {@link AasRepositoryClient}. Configure the profile, API version, authentication and HTTP options
     * through the inherited methods, then call {@link #build()}.
     */
    public static final class Builder
            extends AbstractAasClientBuilder<AasRepositoryProfile, Builder, AasRepositoryClient> {

        private Builder(String baseUrl) {
            super(baseUrl);
        }

        @Override
        protected Builder self() {
            return this;
        }

        /** Creates the client; with {@code detectProfile()} configured, this queries {@code /description}. */
        @Override
        public AasRepositoryClient build() {
            return new AasRepositoryClient(config());
        }
    }
}
```

- [ ] **Step 4: Run the test to verify it passes**

Run: `mvn -pl aas.clients.shell-repository -am test -Dtest='AasRepositoryClientRequestTest' -Dsurefire.failIfNoSpecifiedTests=false -Dgpg.skip=true 2>&1 | grep -E 'Tests run:|FAIL|ERROR|BUILD' | tail -15`
Expected: 9 tests pass; `BUILD SUCCESS`.

- [ ] **Step 5: Commit**

```bash
git add aas.clients.shell-repository/src/main/java/org/eclipse/slm/aas/clients/shellrepository/AasRepositoryClient.java \
        aas.clients.shell-repository/src/test/java/org/eclipse/slm/aas/clients/shellrepository/Shells.java \
        aas.clients.shell-repository/src/test/java/org/eclipse/slm/aas/clients/shellrepository/AasRepositoryClientRequestTest.java
git commit -m "feat(clients-shell-repository): Add AasRepositoryClient with bound shell clients"
```

---

### Task 15: Query, recent changes, signature and history of shells

**Files:**
- Test: `aas.clients.shell-repository/src/test/java/org/eclipse/slm/aas/clients/shellrepository/AasRepositoryClientQueryTest.java`

- [ ] **Step 1: Write the test**

`aas.clients.shell-repository/src/test/java/org/eclipse/slm/aas/clients/shellrepository/AasRepositoryClientQueryTest.java`:

```java
package org.eclipse.slm.aas.clients.shellrepository;

import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import org.eclipse.digitaltwin.aas4j.v3.model.AssetAdministrationShell;
import org.eclipse.slm.aas.clients.core.paging.PageRequest;
import org.eclipse.slm.aas.clients.core.query.AasQuery;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import java.time.Instant;
import java.util.List;

import static com.github.tomakehurst.wiremock.client.WireMock.*;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.eclipse.slm.aas.clients.shellrepository.Shells.*;

/** Query (V3.1), recent changes, signature and history (V3.2): WireMock only, BaSyx milestone-15 lacks them. */
class AasRepositoryClientQueryTest {

    @RegisterExtension
    static WireMockExtension wm = WireMockExtension.newInstance().options(wireMockConfig().dynamicPort()).build();

    private static final String QUERY_JSON =
            "{\"$condition\":{\"$eq\":[{\"$field\":\"$aas#idShort\"},{\"$strVal\":\"a\"}]}}";
    private static final String RECENT_PATH = "/shells/$recent-changes";

    private AasRepositoryClient client;

    @BeforeEach
    void setUp() {
        client = AasRepositoryClient.builder(wm.baseUrl()).build();
    }

    @Test
    void queryPostsQueryAndPagingAndDecodesBothResultForms() {
        wm.stubFor(post(urlPathEqualTo("/query/shells")).willReturn(okJson("""
                {"paging_metadata":{"cursor":"n1","resultType":"AssetAdministrationShell"},"result":[%s,"urn:x:aas:2"]}"""
                .formatted(shellJson(SHELL_ID, "a")))));

        var page = client.queryShells(AasQuery.parse(QUERY_JSON), new PageRequest(10, "c0"));

        assertThat(page.items()).extracting(AssetAdministrationShell::getId).containsExactly(SHELL_ID);
        assertThat(page.identifiers()).containsExactly("urn:x:aas:2");
        assertThat(page.nextCursor()).contains("n1");
        wm.verify(postRequestedFor(urlEqualTo("/query/shells?limit=10&cursor=c0"))
                .withRequestBody(equalToJson(QUERY_JSON)));
    }

    @Test
    void recentChangesSendAllFilterParametersAndDecodeEntries() {
        wm.stubFor(get(urlPathEqualTo(RECENT_PATH)).willReturn(okJson(page("n1", """
                {"type":"Created","id":"urn:x:aas:1","globalAssetId":"urn:x:asset:1",
                 "specificAssetIds":[{"name":"serial","value":"sn-1"}],"createdAt":"2026-12-01T00:00:00Z"}"""))));
        var filter = ShellRecentChangesFilter.none()
                .withAssetIds(List.of(assetId("serial", "sn-1"), assetId("globalAssetId", "urn:x:asset:1")))
                .withCreatedFrom(Instant.parse("2026-12-01T00:00:00Z"))
                .withUpdatedFrom(Instant.parse("2026-12-02T10:15:30Z"));

        var page = client.getRecentlyChangedShells(filter, PageRequest.of(5));

        var change = page.items().get(0);
        assertThat(change.id()).isEqualTo(SHELL_ID);
        assertThat(change.globalAssetId()).isEqualTo("urn:x:asset:1");
        assertThat(change.specificAssetIds()).singleElement()
                .satisfies(id -> assertThat(id.getValue()).isEqualTo("sn-1"));
        assertThat(change.updatedAt()).isNull();
        wm.verify(getRequestedFor(urlEqualTo(RECENT_PATH + "?assetIds=" + SERIAL_B64 + "&assetIds=" + GLOBAL_B64
                + "&createdFrom=2026-12-01T00%3A00%3A00Z&updatedFrom=2026-12-02T10%3A15%3A30Z&limit=5")));
    }

    @Test
    void streamAllRecentChangesFollowsCursor() {
        wm.stubFor(get(urlPathEqualTo(RECENT_PATH)).withQueryParam("cursor", absent())
                .willReturn(okJson(page("c1", "{\"type\":\"Created\",\"id\":\"urn:x:aas:1\"}"))));
        wm.stubFor(get(urlPathEqualTo(RECENT_PATH)).withQueryParam("cursor", equalTo("c1"))
                .willReturn(okJson(page(null, "{\"type\":\"Deleted\",\"id\":\"urn:x:aas:2\"}"))));

        assertThat(client.streamAllRecentlyChangedShells(ShellRecentChangesFilter.none(), 1)
                .map(ShellRecentChange::id)).containsExactly(SHELL_ID, "urn:x:aas:2");
    }

    @Test
    void signedAndHistoricShells() {
        wm.stubFor(get("/shells/" + SHELL_ID_B64 + "/$signed").willReturn(aResponse().withStatus(200)
                .withHeader("Content-Type", "text/plain").withBody("eyJhbGciOiJFUzI1NiJ9.e30.c2ln")));
        wm.stubFor(get(urlPathEqualTo("/shells/" + SHELL_ID_B64 + "/$history"))
                .willReturn(okJson(shellJson(SHELL_ID, "old"))));
        wm.stubFor(get(urlPathEqualTo("/shells/dXJuOng6YWFzOjI/$signed")).willReturn(aResponse().withStatus(404)));

        assertThat(client.getSignedShell(SHELL_ID)).isEqualTo("eyJhbGciOiJFUzI1NiJ9.e30.c2ln");
        assertThat(client.getShellAtDate(SHELL_ID, Instant.parse("2026-01-01T00:00:00Z")).getIdShort())
                .isEqualTo("old");
        assertThatThrownBy(() -> client.getSignedShell("urn:x:aas:2")).isInstanceOf(ShellNotFoundException.class);
        wm.verify(getRequestedFor(urlEqualTo("/shells/" + SHELL_ID_B64 + "/$signed"))
                .withHeader("Accept", equalTo("text/plain")));
        wm.verify(getRequestedFor(urlEqualTo("/shells/" + SHELL_ID_B64 + "/$history?date=2026-01-01T00%3A00%3A00Z")));
    }
}
```

- [ ] **Step 2: Run the test**

Run: `mvn -pl aas.clients.shell-repository -am test -Dtest='AasRepositoryClientQueryTest' -Dsurefire.failIfNoSpecifiedTests=false -Dgpg.skip=true 2>&1 | grep -E 'Tests run:|FAIL|ERROR|BUILD' | tail -15`
Expected: 4 tests pass; `BUILD SUCCESS`.

- [ ] **Step 3: Commit**

```bash
git add aas.clients.shell-repository/src/test/java/org/eclipse/slm/aas/clients/shellrepository/AasRepositoryClientQueryTest.java
git commit -m "test(clients-shell-repository): Pin query, recent changes, signature and history requests"
```

---

### Task 16: Shell repository profile enforcement and detection

**Files:**
- Test: `aas.clients.shell-repository/src/test/java/org/eclipse/slm/aas/clients/shellrepository/AasRepositoryClientProfileTest.java`

- [ ] **Step 1: Write the test**

Profiles are checked on all three levels: the repository, the bound shell (`shell(id)`) and the nested submodel (`shell(id).submodel(id)`).

`aas.clients.shell-repository/src/test/java/org/eclipse/slm/aas/clients/shellrepository/AasRepositoryClientProfileTest.java`:

```java
package org.eclipse.slm.aas.clients.shellrepository;

import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import org.eclipse.slm.aas.clients.core.attachment.Attachment;
import org.eclipse.slm.aas.clients.core.paging.PageRequest;
import org.eclipse.slm.aas.clients.core.profile.OperationNotSupportedByProfileException;
import org.eclipse.slm.aas.clients.core.valueonly.ValueOnly;
import org.eclipse.slm.aas.clients.core.version.ApiVersion;
import org.eclipse.slm.aas.clients.shellservice.AasServiceOperation;
import org.eclipse.slm.aas.clients.shellservice.AasServiceProfile;
import org.eclipse.slm.aas.clients.submodelservice.SubmodelServiceOperation;
import org.eclipse.slm.aas.clients.submodelservice.SubmodelServiceProfile;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import java.time.Instant;

import static com.github.tomakehurst.wiremock.client.WireMock.*;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.eclipse.slm.aas.clients.shellrepository.Shells.*;

class AasRepositoryClientProfileTest {

    @RegisterExtension
    static WireMockExtension wm = WireMockExtension.newInstance().options(wireMockConfig().dynamicPort()).build();

    @Test
    void readProfileRejectsWritesOnAllThreeLevels() {
        var client = AasRepositoryClient.builder(wm.baseUrl()).profile(AasRepositoryProfile.SSP_002_V3_1).build();
        var shell = client.shell(SHELL_ID);
        var submodel = shell.submodel(SUBMODEL_ID);

        assertThatThrownBy(() -> client.postShell(shell(SHELL_ID, "a")))
                .isInstanceOf(OperationNotSupportedByProfileException.class);
        assertThatThrownBy(() -> client.deleteShell(SHELL_ID))
                .isInstanceOf(OperationNotSupportedByProfileException.class);
        assertThatThrownBy(() -> client.upsertShell(shell(SHELL_ID, "a")))
                .isInstanceOf(OperationNotSupportedByProfileException.class);
        assertThatThrownBy(() -> shell.putThumbnail(Attachment.of(new byte[0], null, "a.png")))
                .isInstanceOf(OperationNotSupportedByProfileException.class);
        assertThatThrownBy(() -> submodel.patchSubmodelValue(ValueOnly.parse("{}")))
                .isInstanceOf(OperationNotSupportedByProfileException.class);
        assertThat(shell.activeProfiles().profiles()).containsExactly(AasServiceProfile.SSP_002_V3_1);
        assertThat(submodel.activeProfiles().profiles()).containsExactly(SubmodelServiceProfile.SSP_002_V3_1);
        wm.verify(0, anyRequestedFor(anyUrl()));
    }

    @Test
    void identifiableProfileAllowsShellAndAttachmentWritesOnly() {
        var client = AasRepositoryClient.builder(wm.baseUrl()).profile(AasRepositoryProfile.SSP_005_V3_2).build();
        var shell = client.shell(SHELL_ID);
        var submodel = shell.submodel(SUBMODEL_ID);

        assertThat(client.supports(AasRepositoryOperation.DELETE_ASSET_ADMINISTRATION_SHELL_BY_ID)).isTrue();
        assertThatThrownBy(() -> client.getAllShells(PageRequest.unpaged()))
                .isInstanceOf(OperationNotSupportedByProfileException.class);
        assertThat(shell.supports(AasServiceOperation.PUT_ASSET_ADMINISTRATION_SHELL)).isTrue();
        assertThatThrownBy(shell::getAssetAdministrationShellReference)
                .isInstanceOf(OperationNotSupportedByProfileException.class)
                .hasMessageContaining("AssetAdministrationShellRepositoryServiceSpecification/SSP-005");
        assertThat(submodel.supports(SubmodelServiceOperation.PUT_FILE_BY_PATH)).isTrue();
        assertThatThrownBy(() -> submodel.getSubmodelElement("Temp"))
                .isInstanceOf(OperationNotSupportedByProfileException.class);
        wm.verify(0, anyRequestedFor(anyUrl()));
    }

    @Test
    void versionGatesQueryRecentChangesAndHistory() {
        var v30 = AasRepositoryClient.builder(wm.baseUrl()).apiVersion(ApiVersion.V3_0).build();

        assertThatThrownBy(() -> v30.queryShells(
                org.eclipse.slm.aas.clients.core.query.AasQuery.parse("{\"$condition\":true}"), PageRequest.unpaged()))
                .isInstanceOf(OperationNotSupportedByProfileException.class).hasMessageContaining("requires V3.1");
        assertThatThrownBy(() -> v30.getRecentlyChangedShells(ShellRecentChangesFilter.none(), PageRequest.unpaged()))
                .isInstanceOf(OperationNotSupportedByProfileException.class);
        assertThatThrownBy(() -> v30.getShellAtDate(SHELL_ID, Instant.EPOCH))
                .isInstanceOf(OperationNotSupportedByProfileException.class);
        wm.verify(0, anyRequestedFor(anyUrl()));
    }

    @Test
    void detectsBasyxProfilesAndPassesThemToBoundClients() {
        wm.stubFor(get("/description").willReturn(okJson("""
                {"profiles":[
                 "https://admin-shell.io/aas/API/3/0/AssetAdministrationShellRepositoryServiceSpecification/SSP-001",
                 "https://admin-shell.io/aas/API/3/0/AssetAdministrationShellRepositoryServiceSpecification/SSP-002",
                 "https://admin-shell.io/aas/API/3/0/SubmodelRepositoryServiceSpecification/SSP-001",
                 "https://basyx.org/aas/API/3/0/BaSyxServiceSpecification/SSP-001"]}""")));

        var client = AasRepositoryClient.builder(wm.baseUrl()).detectProfile().build();

        assertThat(client.apiVersion()).isEqualTo(ApiVersion.V3_0);
        assertThat(client.activeProfiles().profiles()).containsExactly(AasRepositoryProfile.SSP_001_V3_0,
                AasRepositoryProfile.SSP_002_V3_0);
        assertThat(client.shell(SHELL_ID).activeProfiles().profiles())
                .containsExactly(AasServiceProfile.SSP_001_V3_0, AasServiceProfile.SSP_002_V3_0);
        assertThat(client.shell(SHELL_ID).submodel(SUBMODEL_ID).activeProfiles().profiles())
                .containsExactly(SubmodelServiceProfile.SSP_001_V3_0, SubmodelServiceProfile.SSP_002_V3_0);
        wm.verify(1, getRequestedFor(urlEqualTo("/description")));
    }
}
```

- [ ] **Step 2: Run the test**

Run: `mvn -pl aas.clients.shell-repository -am test -Dtest='AasRepositoryClientProfileTest' -Dsurefire.failIfNoSpecifiedTests=false -Dgpg.skip=true 2>&1 | grep -E 'Tests run:|FAIL|ERROR|BUILD' | tail -15`
Expected: 4 tests pass; `BUILD SUCCESS`.

- [ ] **Step 3: Commit**

```bash
git add aas.clients.shell-repository/src/test/java/org/eclipse/slm/aas/clients/shellrepository/AasRepositoryClientProfileTest.java
git commit -m "test(clients-shell-repository): Pin profile enforcement and detection"
```

---

### Task 17: Spring factory `AasRepositoryClientFactory`

**Files:**
- Create: `aas.clients.shell-repository/src/main/java/org/eclipse/slm/aas/clients/shellrepository/AasRepositoryClientFactory.java`
- Test: `aas.clients.shell-repository/src/test/java/org/eclipse/slm/aas/clients/shellrepository/AasRepositoryClientFactoryTest.java`
- Test: `aas.clients.shell-repository/src/test/java/org/eclipse/slm/aas/clients/shellrepository/AasRepositoryClientFactorySpringTest.java`

- [ ] **Step 1: Write the failing tests**

`aas.clients.shell-repository/src/test/java/org/eclipse/slm/aas/clients/shellrepository/AasRepositoryClientFactoryTest.java`:

```java
package org.eclipse.slm.aas.clients.shellrepository;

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

class AasRepositoryClientFactoryTest {

    @Test
    void usesConfiguredUrlWithoutDiscovery() {
        var factory = new AasRepositoryClientFactory("http://configured:8081", (DiscoveryClient) null);

        var client = factory.getClient();

        assertThat(client.baseUrl()).isEqualTo("http://configured:8081");
        assertThat(client.config().auth()).isNull();
    }

    @Test
    void usesDiscoveredInstanceWithPathAndAuth() {
        var discovery = mock(DiscoveryClient.class);
        when(discovery.getInstances(AasRepositoryClientFactory.DISCOVERY_SERVICE_ID)).thenReturn(List.<ServiceInstance>of(
                new DefaultServiceInstance("i1", "aas-repository", "repo", 8081, false, Map.of("path", "api/v3.0"))));
        var auth = new BearerTokenAuthRequestInterceptor("x");

        var client = new AasRepositoryClientFactory("http://configured", discovery).getClient(auth);

        assertThat(AasRepositoryClientFactory.DISCOVERY_SERVICE_ID).isEqualTo("aas-repository");
        assertThat(client.baseUrl()).isEqualTo("http://repo:8081/api/v3.0");
        assertThat(client.config().auth()).isSameAs(auth);
    }

    @Test
    void builderAllowsFurtherConfiguration() {
        var client = new AasRepositoryClientFactory("http://configured", (DiscoveryClient) null)
                .clientBuilder()
                .profile(AasRepositoryProfile.SSP_002_V3_0)
                .build();

        assertThat(client.activeProfiles().profiles()).containsExactly(AasRepositoryProfile.SSP_002_V3_0);
    }
}
```

`aas.clients.shell-repository/src/test/java/org/eclipse/slm/aas/clients/shellrepository/AasRepositoryClientFactorySpringTest.java`:

```java
package org.eclipse.slm.aas.clients.shellrepository;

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
class AasRepositoryClientFactorySpringTest {

    @Test
    void factoryBeanUsesConfiguredUrlWithoutDiscoveryClientBean() {
        try (var context = new AnnotationConfigApplicationContext()) {
            context.getEnvironment().getPropertySources().addFirst(new MapPropertySource("test",
                    Map.of("aas.aas-repository.url", "http://configured-repo:8081/api/v3.0")));
            context.register(AasRepositoryClientFactory.class);
            context.refresh();

            assertThat(context.getBeanProvider(DiscoveryClient.class).getIfAvailable()).isNull();
            var client = context.getBean(AasRepositoryClientFactory.class).getClient();

            assertThat(client.baseUrl()).isEqualTo("http://configured-repo:8081/api/v3.0");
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
                return AasRepositoryClientFactory.DISCOVERY_SERVICE_ID.equals(serviceId)
                        ? List.of(new DefaultServiceInstance("i1", serviceId, "repo.example", 1234, false,
                                Map.of("path", "/api")))
                        : List.of();
            }

            @Override
            public List<String> getServices() {
                return List.of(AasRepositoryClientFactory.DISCOVERY_SERVICE_ID);
            }
        };
        try (var context = new AnnotationConfigApplicationContext()) {
            context.registerBean(DiscoveryClient.class, () -> stub);
            context.register(AasRepositoryClientFactory.class);
            context.refresh();

            var client = context.getBean(AasRepositoryClientFactory.class).getClient();

            assertThat(client.baseUrl()).isEqualTo("http://repo.example:1234/api");
        }
    }
}
```

- [ ] **Step 2: Run the tests to verify they fail**

Run: `mvn -pl aas.clients.shell-repository -am test -Dtest='AasRepositoryClientFactory*' -Dsurefire.failIfNoSpecifiedTests=false -Dgpg.skip=true 2>&1 | grep -E 'Tests run:|FAIL|ERROR|BUILD' | tail -15`
Expected: `COMPILATION ERROR` — `cannot find symbol … AasRepositoryClientFactory`.

- [ ] **Step 3: Implement the factory**

`aas.clients.shell-repository/src/main/java/org/eclipse/slm/aas/clients/shellrepository/AasRepositoryClientFactory.java`:

```java
package org.eclipse.slm.aas.clients.shellrepository;

import org.eclipse.slm.aas.clients.core.auth.AuthRequestInterceptor;
import org.eclipse.slm.aas.clients.core.spring.ServiceUrlResolver;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.cloud.client.discovery.DiscoveryClient;
import org.springframework.stereotype.Component;

/**
 * Spring entry point. The URL comes from the discovery service {@code aas-repository}
 * (optional metadata {@code path}) or the property {@code aas.aas-repository.url}.
 */
@Component
public class AasRepositoryClientFactory {

    public static final String DISCOVERY_SERVICE_ID = "aas-repository";

    private final String configuredUrl;
    private final DiscoveryClient discoveryClient;

    @Autowired
    public AasRepositoryClientFactory(@Value("${aas.aas-repository.url:}") String configuredUrl,
                                    ObjectProvider<DiscoveryClient> discoveryClient) {
        this(configuredUrl, discoveryClient.getIfAvailable());
    }

    public AasRepositoryClientFactory(String configuredUrl, DiscoveryClient discoveryClient) {
        this.configuredUrl = configuredUrl;
        this.discoveryClient = discoveryClient;
    }

    public AasRepositoryClient getClient() {
        return clientBuilder().build();
    }

    public AasRepositoryClient getClient(AuthRequestInterceptor auth) {
        return clientBuilder().auth(auth).build();
    }

    /** Builder with the resolved URL, for profile, timeout or version settings. */
    public AasRepositoryClient.Builder clientBuilder() {
        return AasRepositoryClient.builder(
                ServiceUrlResolver.resolve(configuredUrl, discoveryClient, DISCOVERY_SERVICE_ID));
    }
}
```

- [ ] **Step 4: Run the tests to verify they pass**

Run: `mvn -pl aas.clients.shell-repository -am test -Dtest='AasRepositoryClientFactory*' -Dsurefire.failIfNoSpecifiedTests=false -Dgpg.skip=true 2>&1 | grep -E 'Tests run:|FAIL|ERROR|BUILD' | tail -15`
Expected: 3 + 2 tests pass; `BUILD SUCCESS`.

- [ ] **Step 5: Commit**

```bash
git add aas.clients.shell-repository/src/main/java/org/eclipse/slm/aas/clients/shellrepository/AasRepositoryClientFactory.java \
        aas.clients.shell-repository/src/test/java/org/eclipse/slm/aas/clients/shellrepository/AasRepositoryClientFactoryTest.java \
        aas.clients.shell-repository/src/test/java/org/eclipse/slm/aas/clients/shellrepository/AasRepositoryClientFactorySpringTest.java
git commit -m "feat(clients-shell-repository): Add Spring factory"
```

---

### Task 18: Shell repository integration test against the BaSyx AAS environment

**Files:**
- Test: `aas.clients.shell-repository/src/test/java/org/eclipse/slm/aas/clients/shellrepository/AasRepositoryClientIntegrationTest.java`

BaSyx answers 404 for everything below `/shells/{id}/submodels/{id}`, so the nested Submodel Service client is covered by `AasRepositoryClientRequestTest` (WireMock) only; the integration test asserts the 404 so that a future BaSyx version that implements it is noticed.

- [ ] **Step 1: Write the test**

`aas.clients.shell-repository/src/test/java/org/eclipse/slm/aas/clients/shellrepository/AasRepositoryClientIntegrationTest.java`:

```java
package org.eclipse.slm.aas.clients.shellrepository;

import org.eclipse.digitaltwin.aas4j.v3.model.AssetAdministrationShell;
import org.eclipse.digitaltwin.aas4j.v3.model.KeyTypes;
import org.eclipse.digitaltwin.aas4j.v3.model.ReferenceTypes;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultKey;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultReference;
import org.eclipse.slm.aas.clients.core.error.ConflictException;
import org.eclipse.slm.aas.clients.core.error.NotFoundException;
import org.eclipse.slm.aas.clients.core.paging.PageRequest;
import org.eclipse.slm.aas.clients.core.profile.DetectionFallback;
import org.eclipse.slm.aas.clients.core.version.ApiVersion;
import org.eclipse.slm.aas.testcontainers.AasEnvironmentTestContainer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.eclipse.slm.aas.clients.shellrepository.Shells.assetId;

/**
 * AAS Repository API of the BaSyx AAS environment (milestone-15), including the AAS Service API below
 * {@code /shells/{id}} through {@link AasRepositoryClient#shell(String)}. Milestone-15 answers 404 for the nested
 * {@code /shells/{id}/submodels/{id}} superpath, so the nested Submodel Service client is covered by the WireMock tests.
 */
@Testcontainers
class AasRepositoryClientIntegrationTest {

    @Container
    static final AasEnvironmentTestContainer ENVIRONMENT = AasEnvironmentTestContainer.builder().build();

    private String prefix;
    private AasRepositoryClient client;

    @BeforeEach
    void setUp() {
        prefix = "urn:it:" + UUID.randomUUID() + ":";
        client = AasRepositoryClient.builder(ENVIRONMENT.getExternalUrl())
                .detectProfile(DetectionFallback.FAIL)
                .build();
    }

    private AssetAdministrationShell shell(String name) {
        var shell = Shells.shell(prefix + name, name);
        shell.getAssetInformation().setGlobalAssetId(prefix + "asset-" + name);
        shell.getAssetInformation().setSpecificAssetIds(List.of(assetId("serial", prefix + "sn")));
        return shell;
    }

    @Test
    void detectsTheRepositoryProfilesOfMilestone15() {
        assertThat(client.apiVersion()).isEqualTo(ApiVersion.V3_0);
        assertThat(client.activeProfiles().profiles()).containsExactly(AasRepositoryProfile.SSP_001_V3_0,
                AasRepositoryProfile.SSP_002_V3_0);
    }

    @Test
    void createsReadsReplacesAndDeletesShells() {
        client.postShell(shell("A"));
        assertThatThrownBy(() -> client.postShell(shell("A"))).isInstanceOf(ConflictException.class);

        var renamed = shell("A");
        renamed.setIdShort("Renamed");
        client.putShell(renamed);
        client.upsertShell(renamed);
        assertThatThrownBy(() -> client.putShell(shell("Missing")))
                .isInstanceOfSatisfying(ShellNotFoundException.class,
                        e -> assertThat(e.getAasId()).isEqualTo(prefix + "Missing"));

        assertThat(client.getShell(prefix + "A").getIdShort()).isEqualTo("Renamed");
        client.deleteShell(prefix + "A");
        assertThat(client.findShell(prefix + "A")).isEmpty();
        assertThatThrownBy(() -> client.deleteShell(prefix + "A")).isInstanceOf(ShellNotFoundException.class);
    }

    @Test
    void filtersByAssetIdsAndIdShortAndPagesWithCursor() {
        client.postShell(shell("A"));
        client.postShell(shell("B"));
        var bySerial = ShellFilter.none().withAssetIds(List.of(assetId("serial", prefix + "sn")));
        var bySerialAndGlobal = bySerial.withAssetIds(List.of(assetId("serial", prefix + "sn"),
                assetId("globalAssetId", prefix + "asset-B")));

        var first = client.getAllShells(bySerial, PageRequest.of(1));

        assertThat(first.items()).hasSize(1);
        assertThat(first.nextCursor()).isPresent();
        assertThat(client.streamAllShells(bySerial, 1).map(AssetAdministrationShell::getId))
                .containsExactly(prefix + "A", prefix + "B");
        // milestone-15 combines several asset ids with AND
        assertThat(client.streamAllShells(bySerialAndGlobal).map(AssetAdministrationShell::getId))
                .containsExactly(prefix + "B");
        assertThat(client.streamAllShells(ShellFilter.none().withIdShort("A")).map(AssetAdministrationShell::getId))
                .contains(prefix + "A").doesNotContain(prefix + "B");
    }

    @Test
    void boundClientWorksBelowTheShell() {
        client.postShell(shell("A"));
        var bound = client.shell(prefix + "A");
        var submodelRef = new DefaultReference.Builder().type(ReferenceTypes.MODEL_REFERENCE)
                .keys(new DefaultKey.Builder().type(KeyTypes.SUBMODEL).value(prefix + "sm").build()).build();

        bound.postSubmodelReference(submodelRef);

        assertThat(bound.getAssetInformation().getGlobalAssetId()).isEqualTo(prefix + "asset-A");
        assertThat(bound.streamAllSubmodelReferences().map(r -> r.getKeys().get(0).getValue()))
                .containsExactly(prefix + "sm");
        assertThatThrownBy(() -> bound.postSubmodelReference(submodelRef)).isInstanceOf(ConflictException.class);
        bound.deleteSubmodelReference(prefix + "sm");
        assertThat(bound.streamAllSubmodelReferences()).isEmpty();
        // milestone-15 has no /shells/{id}/submodels/{id} superpath
        assertThatThrownBy(() -> bound.submodel(prefix + "sm").getSubmodel()).isInstanceOf(NotFoundException.class);
    }
}
```

- [ ] **Step 2: Run the test (needs Docker)**

Run: `mvn -pl aas.clients.shell-repository -am test -Dtest='AasRepositoryClientIntegrationTest' -Dsurefire.failIfNoSpecifiedTests=false -Dgpg.skip=true 2>&1 | grep -E 'Tests run:|FAIL|ERROR|BUILD' | tail -15`
Expected: 4 tests pass; `BUILD SUCCESS`.

- [ ] **Step 3: Run the whole module**

Run: `mvn -pl aas.clients.shell-repository -am test -Dtest='AasRepository*' -Dsurefire.failIfNoSpecifiedTests=false -Dgpg.skip=true 2>&1 | grep -E 'Tests run:|FAIL|ERROR|BUILD' | tail -15`
Expected: 30 tests (4 + 9 + 4 + 4 + 3 + 2 + 4) pass; `BUILD SUCCESS`.

- [ ] **Step 4: Commit**

```bash
git add aas.clients.shell-repository/src/test/java/org/eclipse/slm/aas/clients/shellrepository/AasRepositoryClientIntegrationTest.java
git commit -m "test(clients-shell-repository): Add integration test against BaSyx AAS environment"
```

---


### Task 19: Update the spec and run the full build

**Files:**
- Modify: `docs/superpowers/specs/2026-12-03-aas-clients-redesign-design.md`

- [ ] **Step 1: Module structure (section 2)**

At the end of the bullet that starts with `- Repository and shell clients reuse service clients:`, after `… (decided in phase 4; see 3.11).`, append:

```markdown
 Phase 5 adds `SubmodelRepositoryClient.submodel(id)` and `AasRepositoryClient.shell(id)` on top of this, and superpath profiles for repository profiles whose superpath is not a whole service profile (see 3.12).
```

In the paragraph that starts with `**Internal classes.**`, replace `` `SerializationApi`, and the `boundTo` methods of the service clients. `` with `` `SerializationApi`, the superpath profiles `SubmodelSuperpathProfile` and `AasSuperpathProfile`, and the `boundTo` methods of the service clients. ``.

- [ ] **Step 2: Service client specifics (section 3.11)**

In the bullet `- **Bound clients.**`, replace the last sentence `` `AasServiceClient.boundTo` rejects profiles that are not `AasServiceProfile`s (`IllegalArgumentException`). `` with:

```markdown
Since phase 5 both `boundTo` methods accept the service's own profiles and the superpath profiles of 3.12, and reject anything else (`IllegalArgumentException`).
```

In the bullet `- **Migration (phases 5 and 7).**`, replace `its replacement is decided in phase 5 and the old class is removed in phase 7.` with `it is replaced by `SubmodelEndpoints` (see 3.12) and removed in phase 7.`

Replace the whole bullet that starts with `- **Open questions (for phase 5 and later).**` with:

```markdown
- **Open questions (for phase 6 and later).** Whether bound clients should model the nested-superpath modifier differences (element `PUT` without `level`, element `PATCH` with `deep|core`, element `$value` GET without `extent`): today a bound client under `/aas/submodels/{id}` or `/shells/{id}/submodels/{id}` applies the standalone Submodel Service rules, so it may send a modifier that the nested superpath does not define, or reject one it would accept. Whether AASX downloads need streaming (phase 6). The replacement of `SubmodelOperationInvoker` was decided in phase 5 (see 3.12).
```

- [ ] **Step 3: New section 3.12**

Insert the following directly before the heading `## 4. Testing`:

```markdown
### 3.12 Repository client specifics (phase 5)

- **Modules and names.** `aas.clients.submodel-repository` (→ core, submodel-service) with `org.eclipse.slm.aas.clients.submodelrepository.SubmodelRepositoryClient` and `SubmodelRepositoryClientFactory` (`aas.submodel-repository.url`, discovery id `submodel-repository`); `aas.clients.shell-repository` (→ core, shell-service) with `org.eclipse.slm.aas.clients.shellrepository.AasRepositoryClient` and `AasRepositoryClientFactory` (`aas.aas-repository.url`, `aas-repository`). All four FQCNs, properties and ids are those of the old `aas.clients` module (see §2).
- **Own operations vs. superpath.** The repository clients implement only the repository's own endpoints: `GET /submodels` (`SubmodelFilter`: `semanticId`, `idShort`; paging; `level`/`extent`), the `$metadata`/`$value`/`$reference`/`$path` lists, `POST`, `DELETE /submodels/{id}`, `POST /query/submodels` (V3.1+), `GET /submodels/$recent-changes` (V3.2, `SubmodelRecentChangesFilter`: `semanticId`, `createdFrom`, `updatedFrom`), `GET`/`PUT`/`PATCH`/`DELETE /submodels/{id}/$signed` (V3.2, JWS as `text/plain`, not signed or verified by the client), `GET /submodels/{id}/$history?date=` (V3.2), `/serialization`; and `GET /shells` (`ShellFilter`: repeated `assetIds` (Base64URL of the `SpecificAssetId` JSON; a global asset id is a specific asset id named `globalAssetId`), `idShort`), `/shells/$reference`, `POST`, `DELETE /shells/{id}`, `POST /query/shells`, `GET /shells/$recent-changes` (`ShellRecentChangesFilter`: `assetIds`, `createdFrom`, `updatedFrom`), `GET /shells/{id}/$signed`, `GET /shells/{id}/$history`, `/serialization`. Everything below `/submodels/{id}` and `/shells/{id}` is reached through `submodel(id)` (bound `SubmodelServiceClient`) and `shell(id)` (bound `AasServiceClient`, whose `submodel(id)` reaches `/shells/{id}/submodels/{id}`). Neither spec has bulk endpoints. Recent-change entries are records (`SubmodelRecentChange`, `ShellRecentChange`) whose `type`/`createdAt`/`updatedAt` stay strings, because the spec's `RecentChangeType` schema is missing.
- **Shortcuts and errors.** `getSubmodel`/`findSubmodel`/`putSubmodel`/`deleteSubmodel` and the same for shells map a 404 to `SubmodelNotFoundException`/`ShellNotFoundException` (subclasses of `NotFoundException` with the id); 404s inside a bound client stay `NotFoundException`. `upsertSubmodel`/`upsertShell` POST and fall back to PUT on 409, because V3.0 servers and BaSyx do not create on PUT; both operations are checked before the first request.
- **Profile mapping (decision).** `SubmodelRepositoryProfile.submodelProfile()` and `AasRepositoryProfile.shellProfile()` give the profile that applies below the superpath. Full → service SSP-001, Read → service SSP-002 of the same version (identical operation sets there). Profiles whose superpath operations form no service profile map to a *superpath profile* (`SubmodelSuperpathProfile(owner, operations)`, `AasSuperpathProfile(owner, operations, submodelProfile)`) with exactly those operations: SM Template (22 Submodel Service operations + `/serialization`: no `$value`/`$reference`/`$path`, no invocation), SM Read Template (its 10 GETs + `/serialization`), AAS Identifiable (11 AAS Service operations; nested: GET/PUT submodel and the attachment operations). Query, Signature and History map to superpath profiles with an empty set, so their bound clients reject everything. Superpath profiles take version, specification name, profile id and URI from the owner, so errors name the repository profile. Several active repository profiles map to the distinct union of their superpath profiles; unrestricted stays unrestricted.
- **Profile catalogue.** Submodel Repository: SSP-001 Full, 002 Read, 003 Template, 004 Read Template (V3.0+), 005 Query (V3.1+), 006 Signature, 007 History (V3.2); Full adds `$recent-changes` in V3.2. AAS Repository: SSP-001 Full, 002 Read (V3.0+), 003 Query (V3.1+), 004 Signature (GET `$signed` only), 005 Identifiable, 006 History (V3.2); Full adds `$recent-changes` in V3.2. SwaggerHub operation counts (incl. `/description`): SM Full 45/45/46, Read 23, Template 29, Read Template 15, Query 2, Signature 5, History 2; AAS Full 54/54/55, Read 25, Query 2, Signature 2, Identifiable 18, History 2 (pinned by the `*ProfileTest`s).
- **Endpoints helpers (decision, replaces `SubmodelOperationInvoker` and `From…Descriptor`).** `SubmodelEndpoints.forDescriptor(SubmodelDescriptor, auth)` / `forUrl(url, apiVersion, auth)` (module `submodel-service`) and `AasEndpoints.forDescriptor(AssetAdministrationShellDescriptor, auth)` / `forUrl(…)` (module `shell-service`) split an endpoint `href` into root and superpath (`/submodel`, `/submodels/{b64}`, `/aas/submodels/{b64}`, `/shells/{b64}/submodels/{b64}`; `/aas`, `/shells/{b64}`) and return an unrestricted bound client. The descriptor variant prefers endpoints whose `interface` starts with `SUBMODEL`/`AAS` and takes the API version from it (`SUBMODEL-3.1`, `SUBMODEL-REPOSITORY-3.0`, …), otherwise the latest version. They live in the service modules because they need nothing from the repository modules.
- **SwaggerHub defects.** SM repo `V3.1.2_SSP-002` is mislabeled (contains the Full paths); SM repo `V3.0.2_*` and `V3.2.0_SSP-001` do not resolve (HTTP 422); the V3.2 example profile lists omit the 3.2 profiles; `semanticId` is described as "value of semantic id reference (BASE64-URL)" (the client sends the Base64URL of the key value, as BaSyx expects); V3.2 adds an optional `Date` parameter to GET submodel and `$value` (not modelled); PUT may answer 201 from V3.1.
- **BaSyx milestone-15 (`aas-environment`).** `/description` lists AAS repo SSP-001/002 and SM repo SSP-001 … 004 (V3.0). `GET /submodels` ignores `idShort`, `level` and `extent`; `semanticId` matches the Base64URL of any key value. `GET /shells` combines several `assetIds` with AND; `idShort` works. Cursor = Base64URL of the last id; a full last page still returns a cursor. The list representations (`$metadata`, `$value`, `$reference`, `$path`, `$recent-changes` of `/submodels`, `/shells/$reference`) are parsed as ids (400/404). POST → 201 without `Location`, duplicate → 409; PUT of a missing submodel/shell → 404; PATCH → 405; query, `$signed`, `$history` → 404; the nested `/shells/{id}/submodels/{id}` superpath → 404 (nested access is WireMock-only). `/serialization` needs an `Accept` header and serves AASX as `application/asset-administration-shell-package+xml`.
```

- [ ] **Step 4: Testing (section 4)**

Replace the table row

```markdown
| submodel-repository, shell-repository | `aas-environment` |
```

with

```markdown
| submodel-repository, shell-repository | `aas-environment` (bound submodel and shell clients included; query, recent changes, `$signed`, `$history`, the list representations and the nested `/shells/{id}/submodels/{id}` superpath are WireMock-only, BaSyx answers 400/404) |
```

- [ ] **Step 5: Phases (section 5)**

Replace the phase 5 item

```markdown
5. **Repository clients:** `submodel-repository`, `shell-repository` (reusing the service clients).
```

with

```markdown
5. **Repository clients:** `submodel-repository`, `shell-repository` (reusing the service clients through `submodel(id)`/`shell(id)`); superpath profiles in the service modules; `SubmodelEndpoints`/`AasEndpoints` replace `SubmodelOperationInvoker` and the `From…Descriptor` factories (see 3.12).
```

At the end of the phase 7 item, after `… because the old name clashes with Spring Cloud's `DiscoveryClient`.`, append:

```markdown
 They must also map the old repository APIs: `SubmodelOperationInvoker.invokeOperation(descriptor, jwt, path, vars)` → `SubmodelEndpoints.forDescriptor(descriptor, auth).invokeOperation(path, request)`; `SubmodelRepositoryClientFactory.FromSubmodelDescriptor` → `SubmodelEndpoints.forDescriptor`; `AasRepositoryClientFactory.FromShellDescriptor` → `AasEndpoints.forDescriptor`; `getAllSubmodels()` → `streamAllSubmodels().toList()`; `getSubmodel(id)` (Optional) → `findSubmodel(id)`; `getSubmodelOrThrow` → `getSubmodel`; `getSubmodelValueOnly` → `submodel(id).getSubmodelValue()`; `createOrUpdateSubmodel` → `upsertSubmodel`; `getSubmodelElement`/`createSubmodelElement`/`updateSubmodelElement`/`createOrUpdateSubmodelElement`/`invokeOperation(smId, …)` → the methods of `submodel(smId)`; `querySubmodel(limit, cursor, Map)` → `querySubmodels(AasQuery, PageRequest)`; `createOrUpdateAas` → `upsertShell`; `getAas` → `findShell`; `addSubmodelReferenceToAas`/`removeSubmodelReferenceFromAas` → `shell(aasId).postSubmodelReference(reference)`/`deleteSubmodelReference(smId)`; `deleteAAS` → `deleteShell`. The old static `SubmodelSanitizer` is not ported.
```

- [ ] **Step 6: Run the whole build**

Run: `mvn clean verify -Dgpg.skip=true 2>&1 | grep -E 'Tests run: [0-9]+, Fail[^-]*$|Reactor Summary|SUCCESS|FAILURE|BUILD' | grep -v ' in ' | tail -30`
Expected: every module `SUCCESS` and `BUILD SUCCESS`. Test totals per module (unit + integration tests): `aas.clients.core` 465, `aas.clients.discovery` 44, `aas.clients.shell-registry` 86, `aas.clients.submodel-registry` 53, `aas.clients.submodel-service` 75, `aas.clients.shell-service` 31, `aas.clients.submodel-repository` 37, `aas.clients.shell-repository` 30 (old `aas.clients` 52, `aas.repositories` 12, `aas.test` 1 skipped, unchanged). Needs Docker; takes several minutes.

- [ ] **Step 7: Check that no attribution slipped into commits and nothing unrelated was committed**

Run: `git log main..HEAD --format=%B | grep -ci -E 'co-authored-by|generated with|claude'`
Expected: `0`

Run: `git status --short`
Expected: only `?? .claude/` and `?? docs/superpowers/plans/2026-09-17-aas-operation-invoke.md` (plus the spec, until the next step commits it).

- [ ] **Step 8: Commit**

```bash
git add docs/superpowers/specs/2026-12-03-aas-clients-redesign-design.md
git commit -m "docs: Record phase 5 repository client decisions in clients design spec"
```
