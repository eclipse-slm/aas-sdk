# Clients Redesign Phase 6: AASX File Server and Concept Description Repository Clients — Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Add the client modules `aas.clients.concept-description-repository` (Concept Description Repository API, SSP-001 Full to SSP-003 Signature, V3.0 – V3.2) and `aas.clients.aasx-file` (AASX File Server API, SSP-001 Full and SSP-002 Async upload), including streamed AASX downloads that never hold a package in memory; then record the phase 6 facts and decisions in the spec.

**Architecture:** Both clients are `AbstractAasClient`s with an operation enum, a profile catalogue, a package-private Feign binding and a `@Component` factory, like the phase 5 repository clients. Core gets three small additions: `IdEncoder.encodeReference` (the `isCaseOf`/`dataSpecificationRef` filters are the Base64URL of a reference's JSON), the `X-FileName` download header, and `Downloads` + `AttachmentInfo`, which copy an undecoded `feign.Response` to an `OutputStream` or file after mapping error statuses, and always close it so the pooled connection is released.

**Tech Stack:** Java 21, Maven, OpenFeign 13.19 with `feign-hc5` and `feign-form`, aas4j 2.0.2 (`ConceptDescription`, `PackageDescription`), Spring 7 (`spring-context`, `spring-cloud-commons` `DiscoveryClient`), JUnit 5/6, AssertJ, Mockito, WireMock 3.13.2, Testcontainers 1.21.4 with `eclipsebasyx/aas-environment` and `eclipsebasyx/aasxfileserver` `2.0.0-milestone-15`.

**Spec:** `docs/superpowers/specs/2026-12-03-aas-clients-redesign-design.md` (§2, §3.1 – §3.12, §4, §5). **Prerequisite:** phases 1 – 5 are merged into this branch (`aas.clients.core` and the repository clients exist).

---

## Context for the engineer

### Repository and conventions

- Repo root: `/home/operation/Development/aas-sdk`. Multi-module Maven build; parent `pom.xml` (groupId `org.eclipse.slm`, artifactId `aas`, version `1.1.0-SNAPSHOT`). This plan adds a few types to `aas.clients.core` and one test container to `aas.test`, creates `aas.clients.concept-description-repository` and `aas.clients.aasx-file`, registers both in the root `pom.xml`, and updates the spec. Do not touch the old `aas.clients` module.
- Work on the branch `feature/clients-phase6-aasx-cd`. Stay on it.
- **Commit messages must not contain any AI or co-author attribution** (no `Co-Authored-By`, no "Generated with", no session links). This applies to every commit of this plan, whatever a tool suggests.
- The working tree contains untracked files that are not part of this work: `.claude/` and `docs/superpowers/plans/2026-09-17-aas-operation-invoke.md`. Never commit them. Always `git add` explicit paths, never `git add -A` or `git add .`.
- The new modules follow `aas.clients.submodel-repository`: same POM layout (without the service-module dependency), `AbstractAasClient`/`AbstractAasClientBuilder`, profile enums implementing `ServiceProfile`, operation enums implementing `ServiceOperation`, `require(operation)` as the first HTTP-relevant statement of every method (after argument validation), a `@Component` factory using `ServiceUrlResolver`, and the test split `*ProfileTest` / `*ClientRequestTest` / `*ClientQueryTest` / `*ClientProfileTest` / `*ClientFactoryTest` / `*ClientFactorySpringTest` / `*ClientIntegrationTest`.
- **FQCN rule (spec §2):** the old `aas.clients` module has `org.eclipse.slm.aas.clients.conceptdescriptionrepository.ConceptDescriptionRepositoryClient`, a WebClient-based `@Component` built from the property `aas.concept-descriptions-repository.url` (plural "descriptions"), with `createOrUpdateConceptDescription` and `Optional getConceptDescription`; it has no factory and no discovery id. The new module reuses the FQCN and the property, and adds `ConceptDescriptionRepositoryClientFactory` with the discovery id `concept-description-repository`. The old module has no AASX client; the new names are `org.eclipse.slm.aas.clients.aasxfile.AasxFileClient`/`AasxFileClientFactory`, property `aas.aasx-file.url`, discovery id `aasx-file`.
- Javadoc style: short sentences, `{@code …}`; infrastructure that is public only for client modules (here `Downloads`) carries the line "<b>Internal:</b> used by client implementations; not part of the public API and may change without notice."
- Test runs: `-Dsurefire.failIfNoSpecifiedTests=false` lets `-Dtest=…` filter across the `-am` reactor; `-Dgpg.skip=true` is needed for every build. These commands do not install anything into `~/.m2`. Integration tests (`*IntegrationTest`) need Docker.
- Tasks that only add tests for behaviour an earlier task implemented ("Pin …") pass at once; if one fails, the earlier task's code is wrong — fix it there, not in the test.

### SwaggerHub specs (checked 2026-12-04: every version and profile entry of `Plattform_i40/AasxFileServerServiceSpecification` (11 entries) and `Plattform_i40/ConceptDescriptionRepositoryServiceSpecification` (16 entries))

Profiles (profile URI `https://admin-shell.io/aas/API/3/<minor>/<SpecificationName>/SSP-00n`) and operation counts (including `GET /description`):

| Specification | V3.0.x | V3.1.x | V3.2.0 |
|---|---|---|---|
| AASX File Server | SSP-001 Full (6) | SSP-001 Full (6) | SSP-001 Full (6), SSP-002 Async upload (4) |
| CD Repository | SSP-001 Full (7) | SSP-001 Full (7), SSP-002 Query (2) | SSP-001 Full (8), SSP-002 Query (2), SSP-003 Signature (2) |

AASX File Server operations:

| Operation (operationId) | Path | Notes |
|---|---|---|
| `GetAllAASXPackageIds` | `GET /packages?aasId&limit&cursor` | `aasId` Base64URL; paged `PackageDescription{packageId, aasIds}` |
| `PostAASXPackage` | `POST /packages` | `multipart/form-data`: `aasIds` (array), `file` (encoding `application/asset-administration-shell-package`), `fileName`; 201 `PackageDescription` (+ `Location` from V3.0.4) |
| `GetAASXByPackageId` | `GET /packages/{packageId}` | 200 `application/asset-administration-shell-package` with header `X-FileName` |
| `PutAASXByPackageId` | `PUT /packages/{packageId}` | multipart as POST; V3.0: 204/404; V3.1+: 201 `PackageDescription` or 204 |
| `DeleteAASXByPackageId` | `DELETE /packages/{packageId}` | 204/404 |
| `GetDescription`/`GetSelfDescription` | `GET /description` | V3.0 `GetDescription`, V3.1+ `GetSelfDescription` |
| `PostAsyncAASXPackage` (SSP-002) | `POST /packages-async` | 202 + `Location` |
| `GetAASXAsyncStatus` (SSP-002) | `GET /packages-async/status/{handleId}` | 200 `BaseOperationResult` while running, 302 when done |
| `GetAASXAsyncResult` (SSP-002) | `GET /packages-async/results/{handleId}` | 200 `BaseOperationResult` |

There is no `/serialization` in the AASX spec.

CD Repository operations: `GET /concept-descriptions?idShort&isCaseOf&dataSpecificationRef&limit&cursor` (`isCaseOf`/`dataSpecificationRef` described as "UTF8-BASE64-URL-encoded" references), `POST` (201/409), `GET`/`PUT`/`DELETE /concept-descriptions/{cdIdentifier}` (PUT V3.0: 204/404; V3.1+: 201/204), `GET /serialization`, `GET /description`; V3.1+ Query `POST /query/concept-descriptions?limit&cursor`; V3.2 Full adds `GET /concept-descriptions/$recent-changes?createdFrom&updatedFrom&limit&cursor`; V3.2 Signature `GET /concept-descriptions/{cdIdentifier}/$signed` (`text/plain` JWS). No PATCH, no `$history`, no bulk.

SwaggerHub defects:
- `ConceptDescriptionRepositoryServiceSpecification/V3.1.3_SSP-001` is mislabeled: it contains the AAS Service Read profile.
- `DiscoveryServiceSpecification/V3.2.0_SSP-001` contains the CD Signature profile (`/$signed` + `/description`), not a discovery profile.
- CD V3.2 `$recent-changes`: the 200 schema is a single `ConceptDescription`; no recent-change schema exists in the Part 2 domain model. The client models entries as `ConceptDescriptionRecentChange(type, id, createdAt, updatedAt)` with unknown members ignored, like the phase 5 recent changes.
- AASX V3.2 example profile list names `https://admin-shell.io/aas/API/3/1/AasxFileServerServiceSpecification/SSP-002`, which does not exist. The V3.0 profile list is a closed enum of old profile names.
- CD V3.2 `/serialization` serves AASX as `application/aas+zip` (as in the other V3.2 specs; `SerializationFormat` handles it).

### BaSyx milestone-15 (probed 2026-12-04, containers removed afterwards)

Concept Description Repository (`eclipsebasyx/conceptdescription-repository` and `aas-environment` behave the same; the integration test uses `AasEnvironmentTestContainer`):

| Request | Result |
|---|---|
| `GET /description` | `https://admin-shell.io/aas/API/3/0/ConceptDescriptionServiceSpecification/SSP-001` (**wrong specification name**; the environment also lists the AAS and SM repository profiles) |
| `POST` | 201; duplicate → 409 with message array; missing id → 400 |
| `GET /concept-descriptions` paging | cursor = Base64URL of the last id; a full last page still returns a cursor; `limit=0`/`-1` → 500; garbage cursor → 200 empty |
| `idShort` filter | works |
| `isCaseOf`/`dataSpecificationRef` | must be the Base64URL of the reference JSON (member order irrelevant); Base64URL of the key value → 400; raw value → 400 |
| two filter criteria at once | 400 ("wrong number of arguments") |
| `GET` missing id | 404; padded Base64 id → 400 |
| `PUT` | same id → 204; missing id → 404 (no create); id mismatch → 400 |
| `PATCH` | 405 |
| `DELETE` | 204, then 404 |
| query, `$signed`, `$history` | 404 |
| `$recent-changes` | 400 (parsed as an id) |
| `/serialization` | standalone image 404; environment: 400 without `aasIds`, with `aasIds` JSON 200 but `conceptDescriptions` empty → WireMock-only |

AASX File Server (`eclipsebasyx/aasxfileserver:2.0.0-milestone-15`, port 8081, `BASYX_BACKEND=InMemory`; verified by probing and by decompiling its controller):

| Request | Result |
|---|---|
| `GET /description` | `…/3/0/AasxFileServerServiceSpecification/SSP-001` + a basyx.org profile |
| `POST /packages` | multipart `aasIds` (repeated or comma-separated) and `fileName` **must be Base64URL-encoded** (raw → 400); `file` required; missing `aasIds` or `fileName` → 400; any content accepted; 201 `{"aasIds":[decoded],"packageId":"<raw id>"}`, no `Location` |
| `GET /packages/{b64(packageId)}` | 200, `Content-Type: application/asset-administration-shell-package`, fixed `Content-Disposition: attachment; filename=test.aasx`, no `X-FileName`, `Transfer-Encoding: chunked`; bytes identical to the upload; the raw id in the path → 404 |
| `PUT` | encoded fields → 204; missing package → 404; raw fields → 400 |
| `GET /packages?aasId=<b64>` | works; raw value → 400; cursor = Base64URL of the last package id; `limit=0` → 500 |
| `DELETE` | 204, then 404 |
| `/packages-async` | 404; PATCH → 405; JSON POST → 415 |
| `aas-environment` `/packages` | 404 (the environment has no AASX file server) |

### Feign and HttpClient facts behind the streaming design

- A Feign method whose return type is `feign.Response` bypasses the decoder **and** the error decoder; Feign does not close that response. Feign 13.19 buffers bodies with a known length of up to 8192 bytes and streams longer or unknown-length (chunked) bodies.
- feign-hc5's `Body.close()` calls `EntityUtils.consume` and then closes the HttpClient response: the rest of the body is drained and the connection returns to the pool. Unclosed responses keep their connection; the shared pool allows 50 per route and waits at most 30 s for a free one, so a leak shows up as `ConnectionRequestTimeoutException` after 50 leaked downloads.
- `DownloadsTest` builds its own pool with one connection per route and a 500 ms lease timeout (`HttpClients.create(tls, maxPerRoute, timeout)`, package-private) so that a single leaked response fails the next request. Removing the `try (response)` in `Downloads` makes `failingTargetStreamReleasesTheConnection` fail with `ConnectionRequestTimeoutException` (checked during planning).

### Decisions

- **Streaming (AASX).** Keep `getPackage(id)` → `Attachment` (buffered, convenient for small packages, consistent with the other downloads). Add `downloadPackage(id, OutputStream)` and `downloadPackage(id, Path)` → `AttachmentInfo` (content type, file name, size). Their Feign method returns `feign.Response`; core `Downloads.writeTo` checks the status first (non-2xx → `AasErrorDecoder` → the usual exceptions, before anything is written), copies the body with `InputStream.transferTo`, flushes, and closes the response in every case. The `Path` variant opens the target only after a 2xx status (an error leaves an existing file untouched) and deletes a partly written file. Rejected: an `InputStream`-returning method (every caller must close it, or the pool runs dry; a leak is silent until the 51st call) and `Feign.Builder.doNotCloseAfterDecode()` (applies to the whole target, so error and `void` responses would leak as well). Uploads stay buffered: Feign request bodies are `byte[]`, so streaming would not save memory.
- **Reuse of `Attachment` and multipart.** Uploads take an `Attachment` (file name required, as for File elements) and use `AttachmentCodec.multipartEncoder()`; `AttachmentCodec.requireFileName` provides the check. The file part's content type is the attachment's, except that the generic `application/octet-stream` default becomes `application/asset-administration-shell-package` (the spec's part encoding). An empty `aasIds` list sends no `aasIds` part.
- **`X-FileName`.** The spec's download header wins over `Content-Disposition` for all downloads (`AttachmentCodec.downloadFileName`), sanitized the same way. BaSyx only sends `Content-Disposition: … filename=test.aasx`.
- **Base64URL form fields (BaSyx).** Builder option `base64UrlEncodedFormFields()` sends `aasIds` and `fileName` Base64URL-encoded (BaSyx milestone-15 rejects plain values with 400); the default follows the spec (plain strings), because the spec defines them as plain `string` fields. The file part's own `filename` stays plain. The factory Javadoc points to the option.
- **Package ids.** `PackageDescription.packageId` is a raw id; the client Base64URL-encodes it in the path (BaSyx confirms). `PackageDescription` is aas4j's type (no own DTO).
- **AASX 404 policy.** `PackageNotFoundException` (subclass of `NotFoundException`, with `getPackageId()`) from `getPackage`, both `downloadPackage` methods, `putPackage` and `deletePackage`; `findPackage` → empty; async status and result → plain `NotFoundException` (unknown or expired handle).
- **Async upload.** `postPackageAsync` → `AsyncHandle` via `AsyncResponses.toHandle`; status via a separate Feign target with redirects disabled (`AsyncResponses.toStatus`); result decoded as `BaseOperationResult`; `awaitPackageUpload` uses `AsyncResponses.await`. The spec's result does not contain the package id; the Javadoc says to look it up with `getAllPackages(aasId, …)`.
- **CD conventions (as phase 5).** `getConceptDescription` (throws `ConceptDescriptionNotFoundException`), `findConceptDescription` (empty on 404), `postConceptDescription`, `putConceptDescription`, `upsertConceptDescription` (POST, PUT on 409; both operations checked first; returns the server's representation after POST, the given object after PUT), `deleteConceptDescription`, `getAllConceptDescriptions(PageRequest)` / `(ConceptDescriptionFilter, PageRequest)`, 4 `streamAllConceptDescriptions` overloads, `getRecentlyChangedConceptDescriptions(filter, PageRequest)` + `streamAllRecentlyChangedConceptDescriptions(filter, pageSize)`, `queryConceptDescriptions(AasQuery, PageRequest)` → `QueryPage<ConceptDescription>`, `getSignedConceptDescription` (plain `NotFoundException`: 404 may mean "endpoint not supported"), `generateSerialization`.
- **BaSyx specification name.** `ConceptDescriptionRepositoryProfile.matches(ProfileUri)` accepts `ConceptDescriptionRepositoryServiceSpecification` and `ConceptDescriptionServiceSpecification` with the same version and profile id, so `detectProfile()` works against BaSyx. `uri()` stays the spec name.
- **Filter validation.** `ConceptDescriptionFilter` rejects a blank `idShort` and references without type or keys at construction (via `IdEncoder.encodeReference`). Its Javadoc notes that BaSyx milestone-15 accepts only one criterion per request; the client does not enforce that (the spec allows combinations).
- **Factory keys.** CD: `aas.concept-descriptions-repository.url` (old key kept, per the FQCN rule) and discovery id `concept-description-repository`. AASX: `aas.aasx-file.url` / `aasx-file`.
- **Integration tests.** CD against `AasEnvironmentTestContainer`; AASX against a new `AasxFileServerTestContainer` in `aas.test` (same shape as `AasDiscoveryTestContainer`). Query, recent changes, `$signed`, `/serialization` (CD) and `/packages-async` (AASX) are WireMock-only; the integration tests pin BaSyx's answers to them.

## File structure

```
pom.xml                                                                     (modify: two <module> entries)
aas.clients.core/src/main/java/org/eclipse/slm/aas/clients/core/
    http/IdEncoder.java              (modify: encodeReference)
    http/AttachmentCodec.java        (modify: X-FileName, downloadFileName, header package-private)
    http/Downloads.java              streams a feign.Response to a stream or file, maps errors, always closes
    http/AasDecoder.java             (modify: Javadoc)
    attachment/AttachmentInfo.java   content type, file name and size of a streamed download
    attachment/Attachment.java       (modify: Javadoc)
aas.clients.core/src/test/java/org/eclipse/slm/aas/clients/core/http/
    IdEncoderTest.java, AttachmentCodecTest.java (modify), DownloadsTest.java
aas.test/src/main/java/org/eclipse/slm/aas/testcontainers/
    AasxFileServerTestContainer.java BaSyx aasxfileserver image, port 8081
aas.clients.concept-description-repository/pom.xml
aas.clients.concept-description-repository/src/main/java/org/eclipse/slm/aas/clients/conceptdescriptionrepository/
    ConceptDescriptionRepositoryOperation.java   operations + per-profile sets
    ConceptDescriptionRepositoryProfile.java     SSP-001 … 003 x V3.0/V3.1/V3.2, BaSyx name alias
    ConceptDescriptionRepositoryApi.java         Feign binding
    ConceptDescriptionFilter.java, ConceptDescriptionRecentChangesFilter.java, ConceptDescriptionRecentChange.java
    ConceptDescriptionNotFoundException.java
    ConceptDescriptionRepositoryClient.java      the client (+ Builder)
    ConceptDescriptionRepositoryClientFactory.java  Spring factory (aas.concept-descriptions-repository.url)
aas.clients.concept-description-repository/src/test/java/org/eclipse/slm/aas/clients/conceptdescriptionrepository/
    ConceptDescriptions.java, ConceptDescriptionRepositoryProfileTest.java,
    ConceptDescriptionRepositoryClientRequestTest.java, ConceptDescriptionRepositoryClientQueryTest.java,
    ConceptDescriptionRepositoryClientProfileTest.java, ConceptDescriptionRepositoryClientFactoryTest.java,
    ConceptDescriptionRepositoryClientFactorySpringTest.java, ConceptDescriptionRepositoryClientIntegrationTest.java
aas.clients.aasx-file/pom.xml
aas.clients.aasx-file/src/main/java/org/eclipse/slm/aas/clients/aasxfile/
    AasxFileOperation.java, AasxFileProfile.java   SSP-001 (V3.0 – V3.2), SSP-002 Async (V3.2)
    AasxFileApi.java                 Feign binding (multipart encoder; buffered and streamed download)
    AasxFileAsyncApi.java            async status/result (redirects disabled)
    PackageNotFoundException.java
    AasxFileClient.java              the client (+ Builder with base64UrlEncodedFormFields())
    AasxFileClientFactory.java       Spring factory (aas.aasx-file.url / aasx-file)
aas.clients.aasx-file/src/test/java/org/eclipse/slm/aas/clients/aasxfile/
    Packages.java, AasxFileProfileTest.java, AasxFileClientRequestTest.java, AasxFileClientDownloadTest.java,
    AasxFileClientAsyncTest.java, AasxFileClientProfileTest.java, AasxFileClientFactoryTest.java,
    AasxFileClientFactorySpringTest.java, AasxFileClientIntegrationTest.java
docs/superpowers/specs/2026-12-03-aas-clients-redesign-design.md          (modify)
```

Test counts after the plan: `aas.clients.core` 465 → 473 (`IdEncoderTest` +2, `AttachmentCodecTest` +1, `DownloadsTest` 5), `aas.clients.concept-description-repository` 38, `aas.clients.aasx-file` 41.

---

### Task 1: `IdEncoder.encodeReference`

**Files:**
- Modify: `aas.clients.core/src/main/java/org/eclipse/slm/aas/clients/core/http/IdEncoder.java`
- Test: `aas.clients.core/src/test/java/org/eclipse/slm/aas/clients/core/http/IdEncoderTest.java`

The CD filters `isCaseOf` and `dataSpecificationRef` are references; servers (BaSyx included) expect the Base64URL of the reference's AAS JSON, just like `assetIds` take the Base64URL of a `SpecificAssetId`'s JSON.

- [ ] **Step 1: Write the failing tests**

Append to `aas.clients.core/src/test/java/org/eclipse/slm/aas/clients/core/http/IdEncoderTest.java`, before the closing `}` of the class (all imports are already there):

```java
    @Test
    void encodesReferenceAsBase64UrlJson() throws Exception {
        var reference = new DefaultReference.Builder()
                .type(ReferenceTypes.EXTERNAL_REFERENCE)
                .keys(new DefaultKey.Builder().type(KeyTypes.GLOBAL_REFERENCE).value("0173-1#02-AAA123#001").build())
                .build();

        var encoded = IdEncoder.encodeReference(reference);

        assertThat(encoded).doesNotContain("=", "+", "/");
        var json = AasJson.mapper().readTree(Base64.getUrlDecoder().decode(encoded));
        assertThat(json.get("type").asText()).isEqualTo("ExternalReference");
        assertThat(json.at("/keys/0/type").asText()).isEqualTo("GlobalReference");
        assertThat(json.at("/keys/0/value").asText()).isEqualTo("0173-1#02-AAA123#001");
    }

    @Test
    void rejectsReferenceWithoutTypeOrKeys() {
        assertThatThrownBy(() -> IdEncoder.encodeReference(null))
                .isInstanceOf(NullPointerException.class).hasMessage("reference");
        assertThatThrownBy(() -> IdEncoder.encodeReference(new DefaultReference.Builder().type(null)
                .keys(new DefaultKey.Builder().type(KeyTypes.GLOBAL_REFERENCE).value("x").build()).build()))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("type");
        assertThatThrownBy(() -> IdEncoder.encodeReference(
                new DefaultReference.Builder().type(ReferenceTypes.EXTERNAL_REFERENCE).build()))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("key");
    }
```

- [ ] **Step 2: Run the tests to verify they fail**

Run: `mvn -pl aas.clients.core -am test -Dtest='IdEncoderTest' -Dsurefire.failIfNoSpecifiedTests=false -Dgpg.skip=true 2>&1 | grep -E 'Tests run:|FAIL|ERROR|BUILD' | tail -15`
Expected: `COMPILATION ERROR` — `cannot find symbol … method encodeReference`.

- [ ] **Step 3: Implement `encodeReference`**

In `aas.clients.core/src/main/java/org/eclipse/slm/aas/clients/core/http/IdEncoder.java`, replace

```java
import org.eclipse.digitaltwin.aas4j.v3.model.SpecificAssetId;
```

with

```java
import org.eclipse.digitaltwin.aas4j.v3.model.Reference;
import org.eclipse.digitaltwin.aas4j.v3.model.SpecificAssetId;
```

and the class Javadoc sentence

```java
 * UTF8-BASE64-URL encoding (RFC 4648 §5, no padding) of identifiers used in AAS API paths, and of the
 * specific asset ids used in {@code assetIds} query parameters.
```

with

```java
 * UTF8-BASE64-URL encoding (RFC 4648 §5, no padding) of identifiers used in AAS API paths, of the
 * specific asset ids used in {@code assetIds} query parameters and of the references used in query parameters such
 * as {@code isCaseOf}.
```

Add this method at the end of the class, after `encodeSpecificAssetId`:

```java
    /**
     * Encodes a reference for a query parameter such as {@code isCaseOf} or {@code dataSpecificationRef}
     * (GET {@code /concept-descriptions}): UTF8-BASE64-URL (no padding) of its AAS JSON serialization, e.g.
     * {@code {"type":"ExternalReference","keys":[{"type":"GlobalReference","value":"0173-1#02-AAA123#001"}]}}.
     *
     * @param reference the reference; type and at least one key are required
     * @return the encoded parameter value
     * @throws IllegalArgumentException if the type or the keys are missing
     */
    public static String encodeReference(Reference reference) {
        Objects.requireNonNull(reference, "reference");
        if (reference.getType() == null) {
            throw new IllegalArgumentException("A reference needs a type");
        }
        if (reference.getKeys() == null || reference.getKeys().isEmpty()) {
            throw new IllegalArgumentException("A reference needs at least one key");
        }
        byte[] json;
        try {
            json = AasJson.mapper().writeValueAsBytes(reference);
        } catch (JsonProcessingException e) {
            throw new IllegalArgumentException("Cannot serialize reference: " + e.getOriginalMessage(), e);
        }
        return Base64.getUrlEncoder().withoutPadding().encodeToString(json);
    }
```

- [ ] **Step 4: Run the tests to verify they pass**

Run: `mvn -pl aas.clients.core -am test -Dtest='IdEncoderTest' -Dsurefire.failIfNoSpecifiedTests=false -Dgpg.skip=true 2>&1 | grep -E 'Tests run:|FAIL|ERROR|BUILD' | tail -15`
Expected: 12 tests pass; `BUILD SUCCESS`.

- [ ] **Step 5: Commit**

```bash
git add aas.clients.core/src/main/java/org/eclipse/slm/aas/clients/core/http/IdEncoder.java \
        aas.clients.core/src/test/java/org/eclipse/slm/aas/clients/core/http/IdEncoderTest.java
git commit -m "feat(clients-core): Encode references for query parameters"
```

---

### Task 2: Download file name from `X-FileName`

**Files:**
- Modify: `aas.clients.core/src/main/java/org/eclipse/slm/aas/clients/core/http/AttachmentCodec.java`
- Test: `aas.clients.core/src/test/java/org/eclipse/slm/aas/clients/core/http/AttachmentCodecTest.java`

The AASX spec names a downloaded package in the `X-FileName` header. It wins over `Content-Disposition` and is sanitized the same way. `downloadFileName` and `header` become package-private helpers, because `Downloads` (Task 3) needs them.

- [ ] **Step 1: Write the failing test**

In `aas.clients.core/src/test/java/org/eclipse/slm/aas/clients/core/http/AttachmentCodecTest.java`, add after the test `downloadsBodyWithContentTypeAndFileName`:

```java
    @Test
    void downloadPrefersTheXFileNameHeaderOfTheAasxFileServer() {
        wm.stubFor(get("/files/Pkg/attachment").willReturn(aResponse().withStatus(200)
                .withHeader("X-FileName", "../packages/motor.aasx")
                .withHeader("Content-Disposition", "attachment; filename=test.aasx")
                .withBody(new byte[] {1})));

        assertThat(api().get("Pkg").fileName()).contains("motor.aasx");
    }
```

- [ ] **Step 2: Run the test to verify it fails**

Run: `mvn -pl aas.clients.core -am test -Dtest='AttachmentCodecTest' -Dsurefire.failIfNoSpecifiedTests=false -Dgpg.skip=true 2>&1 | grep -E 'Tests run:|FAIL|ERROR|BUILD' | tail -15`
Expected: 1 failure in `downloadPrefersTheXFileNameHeaderOfTheAasxFileServer` (the file name is `test.aasx` from `Content-Disposition`, not `motor.aasx`).

- [ ] **Step 3: Implement**

In `aas.clients.core/src/main/java/org/eclipse/slm/aas/clients/core/http/AttachmentCodec.java`, add after the `FILENAME` pattern constant:

```java
    /** Header with the file name of an AASX package download (AASX File Server API). */
    static final String X_FILE_NAME = "X-FileName";
```

In `aas.clients.core/src/main/java/org/eclipse/slm/aas/clients/core/http/AttachmentCodec.java`, replace

```java
     * header and the file name from {@code Content-Disposition} ({@code filename*} preferred over
     * {@code filename}; sanitized, see {@link #fileName(String)}). The body is buffered completely in memory.
     */
    public static Attachment fromResponse(Response response) throws IOException {
        var contentType = header(response, "Content-Type");
        var fileName = fileName(header(response, "Content-Disposition"));
```

with

```java
     * header and the file name (see {@link #downloadFileName(Response)}). The body is buffered completely in
     * memory.
     */
    public static Attachment fromResponse(Response response) throws IOException {
        var contentType = header(response, "Content-Type");
        var fileName = downloadFileName(response);
```

Add this method directly after `fromResponse`:

```java
    /**
     * The sanitized file name of a download response, or {@code null}: the {@code X-FileName} header, which the
     * AASX File Server API defines for {@code GET /packages/{packageId}}, wins over the file name of
     * {@code Content-Disposition} ({@code filename*} preferred over {@code filename}). See
     * {@link #fileName(String)} for the sanitizing.
     */
    static String downloadFileName(Response response) {
        var explicit = sanitize(header(response, X_FILE_NAME));
        return explicit != null ? explicit : fileName(header(response, "Content-Disposition"));
    }
```

In `aas.clients.core/src/main/java/org/eclipse/slm/aas/clients/core/http/AttachmentCodec.java`, make `header` package-private: replace

```java
    private static String header(Response response, String name) {
```

with

```java
    static String header(Response response, String name) {
```

- [ ] **Step 4: Run the tests to verify they pass**

Run: `mvn -pl aas.clients.core -am test -Dtest='AttachmentCodecTest' -Dsurefire.failIfNoSpecifiedTests=false -Dgpg.skip=true 2>&1 | grep -E 'Tests run:|FAIL|ERROR|BUILD' | tail -15`
Expected: 11 tests pass; `BUILD SUCCESS`.

- [ ] **Step 5: Commit**

```bash
git add aas.clients.core/src/main/java/org/eclipse/slm/aas/clients/core/http/AttachmentCodec.java \
        aas.clients.core/src/test/java/org/eclipse/slm/aas/clients/core/http/AttachmentCodecTest.java
git commit -m "feat(clients-core): Take download file names from X-FileName"
```

---

### Task 3: Streamed downloads: `AttachmentInfo` and `Downloads`

**Files:**
- Create: `aas.clients.core/src/main/java/org/eclipse/slm/aas/clients/core/attachment/AttachmentInfo.java`
- Create: `aas.clients.core/src/main/java/org/eclipse/slm/aas/clients/core/http/Downloads.java`
- Modify: `aas.clients.core/src/main/java/org/eclipse/slm/aas/clients/core/http/AasDecoder.java`
- Modify: `aas.clients.core/src/main/java/org/eclipse/slm/aas/clients/core/attachment/Attachment.java`
- Test: `aas.clients.core/src/test/java/org/eclipse/slm/aas/clients/core/http/DownloadsTest.java`

A Feign method returning `feign.Response` gets the response undecoded and unclosed, error statuses included. `Downloads.writeTo` turns such a response into a download: status check and error mapping first, then the copy, and the response is closed in every case so that the pooled connection is released. The test uses a pool with one connection per route and a 500 ms lease timeout, so a single leaked response fails the following request.

- [ ] **Step 1: Write the failing test**

Create `aas.clients.core/src/test/java/org/eclipse/slm/aas/clients/core/http/DownloadsTest.java`:

```java
package org.eclipse.slm.aas.clients.core.http;

import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import feign.Client;
import feign.Request;
import feign.Response;
import org.apache.hc.core5.util.Timeout;
import org.eclipse.slm.aas.clients.core.attachment.AttachmentInfo;
import org.eclipse.slm.aas.clients.core.error.NotFoundException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Random;
import java.util.concurrent.TimeUnit;

import static com.github.tomakehurst.wiremock.client.WireMock.*;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Streams responses through a pool with a single connection per host: if a download did not return its connection,
 * the next request would fail with a connection request timeout after 500 ms.
 */
class DownloadsTest {

    @RegisterExtension
    static WireMockExtension wm = WireMockExtension.newInstance().options(wireMockConfig().dynamicPort()).build();

    private static final byte[] LARGE = new byte[256 * 1024];

    static {
        new Random(42).nextBytes(LARGE);
    }

    private final Client client = HttpClients.create(null, 1, Timeout.ofMilliseconds(500));

    private Response send(String path) throws IOException {
        var request = Request.create(Request.HttpMethod.GET, wm.baseUrl() + path, Map.of(), null,
                StandardCharsets.UTF_8, null);
        return client.execute(request, new Request.Options(1, TimeUnit.SECONDS, 10, TimeUnit.SECONDS, true));
    }

    @Test
    void streamsLargeBodiesAndReleasesTheConnection() throws Exception {
        wm.stubFor(get(urlEqualTo("/pkg")).willReturn(aResponse().withStatus(200)
                .withHeader("Content-Type", "application/asset-administration-shell-package")
                .withHeader("Content-Disposition", "attachment; filename=\"motor.aasx\"")
                .withBody(LARGE).withChunkedDribbleDelay(4, 20)));

        for (var i = 0; i < 3; i++) {
            var out = new ByteArrayOutputStream();

            var info = Downloads.writeTo("Api#get", send("/pkg"), out);

            assertThat(out.toByteArray()).isEqualTo(LARGE);
            assertThat(info).isEqualTo(new AttachmentInfo("application/asset-administration-shell-package",
                    "motor.aasx", LARGE.length));
        }
    }

    @Test
    void mapsErrorsBeforeWritingAndReleasesTheConnection() throws Exception {
        wm.stubFor(get(urlEqualTo("/missing")).willReturn(aResponse().withStatus(404)
                .withHeader("Content-Type", "application/json")
                .withBody("[{\"code\":404,\"messageType\":\"Error\",\"text\":\"no such package\"}]")));
        var out = new ByteArrayOutputStream();

        for (var i = 0; i < 3; i++) {
            assertThatThrownBy(() -> Downloads.writeTo("Api#get", send("/missing"), out))
                    .isInstanceOfSatisfying(NotFoundException.class,
                            e -> assertThat(e.getMessages()).singleElement()
                                    .satisfies(m -> assertThat(m.text()).isEqualTo("no such package")));
        }
        assertThat(out.size()).isZero();
    }

    @Test
    void failingTargetStreamReleasesTheConnection() throws Exception {
        wm.stubFor(get(urlEqualTo("/pkg")).willReturn(aResponse().withStatus(200).withBody(LARGE)));
        var failing = new OutputStream() {
            @Override
            public void write(int b) throws IOException {
                throw new IOException("disk full");
            }

            @Override
            public void write(byte[] b, int off, int len) throws IOException {
                throw new IOException("disk full");
            }
        };

        assertThatThrownBy(() -> Downloads.writeTo("Api#get", send("/pkg"), failing))
                .isInstanceOf(UncheckedIOException.class).hasMessageContaining("disk full");
        assertThat(Downloads.writeTo("Api#get", send("/pkg"), new ByteArrayOutputStream()).size())
                .isEqualTo(LARGE.length);
    }

    @Test
    void writesFilesAndLeavesThemUntouchedOnErrors(@TempDir Path dir) throws Exception {
        wm.stubFor(get(urlEqualTo("/pkg")).willReturn(aResponse().withStatus(200)
                .withHeader("X-FileName", "motor.aasx").withBody(LARGE)));
        wm.stubFor(get(urlEqualTo("/missing")).willReturn(aResponse().withStatus(404)));
        var target = dir.resolve("download.aasx");
        Files.writeString(target, "old");

        assertThatThrownBy(() -> Downloads.writeTo("Api#get", send("/missing"), target))
                .isInstanceOf(NotFoundException.class);
        assertThat(Files.readString(target)).isEqualTo("old");

        var info = Downloads.writeTo("Api#get", send("/pkg"), target);

        assertThat(Files.readAllBytes(target)).isEqualTo(LARGE);
        assertThat(info.fileName()).contains("motor.aasx");
        assertThat(info.contentType()).isEqualTo("application/octet-stream");
    }

    @Test
    void deletesThePartialFileWhenTheTransferFails(@TempDir Path dir) throws Exception {
        wm.stubFor(get(urlEqualTo("/pkg")).willReturn(aResponse().withStatus(200).withBody(LARGE)));
        var target = dir.resolve("missing-dir").resolve("download.aasx");

        assertThatThrownBy(() -> Downloads.writeTo("Api#get", send("/pkg"), target))
                .isInstanceOf(UncheckedIOException.class);
        assertThat(target).doesNotExist();
        assertThat(Downloads.writeTo("Api#get", send("/pkg"), dir.resolve("ok.aasx")).size())
                .isEqualTo(LARGE.length);
    }

}
```

- [ ] **Step 2: Run the test to verify it fails**

Run: `mvn -pl aas.clients.core -am test -Dtest='DownloadsTest' -Dsurefire.failIfNoSpecifiedTests=false -Dgpg.skip=true 2>&1 | grep -E 'Tests run:|FAIL|ERROR|BUILD' | tail -15`
Expected: `COMPILATION ERROR` — `cannot find symbol … class AttachmentInfo` / `variable Downloads`.

- [ ] **Step 3: Create `AttachmentInfo`**

Create `aas.clients.core/src/main/java/org/eclipse/slm/aas/clients/core/attachment/AttachmentInfo.java`:

```java
package org.eclipse.slm.aas.clients.core.attachment;

import java.util.Objects;
import java.util.Optional;

/**
 * Content type, file name and size of a download that was streamed to an {@code OutputStream} or a file instead of
 * being buffered in an {@link Attachment}. Immutable.
 */
public final class AttachmentInfo {

    private final String contentType;
    private final String fileName;
    private final long size;

    /**
     * @param contentType MIME type; {@code null} or blank gives {@value Attachment#DEFAULT_CONTENT_TYPE}
     * @param fileName    file name, or {@code null}
     * @param size        number of bytes transferred
     */
    public AttachmentInfo(String contentType, String fileName, long size) {
        if (size < 0) {
            throw new IllegalArgumentException("size must not be negative, was " + size);
        }
        this.contentType = contentType == null || contentType.isBlank()
                ? Attachment.DEFAULT_CONTENT_TYPE : contentType.trim();
        this.fileName = fileName == null || fileName.isBlank() ? null : fileName;
        this.size = size;
    }

    public String contentType() {
        return contentType;
    }

    public Optional<String> fileName() {
        return Optional.ofNullable(fileName);
    }

    /** Number of bytes transferred. */
    public long size() {
        return size;
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof AttachmentInfo that
                && size == that.size
                && contentType.equals(that.contentType)
                && Objects.equals(fileName, that.fileName);
    }

    @Override
    public int hashCode() {
        return Objects.hash(contentType, fileName, size);
    }

    @Override
    public String toString() {
        return "AttachmentInfo{" + contentType + ", " + size + " bytes"
                + (fileName == null ? "" : ", fileName=" + fileName) + "}";
    }
}
```

- [ ] **Step 4: Create `Downloads`**

Create `aas.clients.core/src/main/java/org/eclipse/slm/aas/clients/core/http/Downloads.java`:

```java
package org.eclipse.slm.aas.clients.core.http;

import feign.Response;
import org.eclipse.slm.aas.clients.core.attachment.AttachmentInfo;
import org.eclipse.slm.aas.clients.core.error.AasErrorDecoder;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Objects;

/**
 * Streams download bodies without buffering them in memory (large AASX packages). The Feign method returns
 * {@link Response}: Feign then hands over the open response without decoding it, also for error statuses, and
 * does not close it. Larger bodies and bodies without {@code Content-Length} are not buffered by Feign (bodies of
 * known length up to 8 KiB are). Every method here closes the response, which returns the pooled HttpClient 5
 * connection: after the whole body was read, or after reading the rest of the body if the copy stopped early (an
 * error of the target stream), so a failed copy of a large download still reads it to the end.
 *
 * <p><b>Internal:</b> used by client implementations; not part of the public API and may change without notice.
 */
public final class Downloads {

    private static final AasErrorDecoder ERROR_DECODER = new AasErrorDecoder(AasJson.mapper());

    private Downloads() {
    }

    /**
     * Copies the body of a 2xx response to {@code out}, which is flushed but not closed, and closes the response.
     * Any other status is mapped like every AAS error (e.g. {@code NotFoundException}) before a byte is written.
     *
     * @param methodKey name of the API method, used in error messages
     * @param response  the raw response of a Feign method that returns {@link Response}
     * @param out       the target stream
     * @return content type, file name (see {@link AttachmentCodec#fromResponse}) and number of bytes copied
     * @throws UncheckedIOException if the body cannot be read or {@code out} cannot be written
     */
    public static AttachmentInfo writeTo(String methodKey, Response response, OutputStream out) {
        Objects.requireNonNull(out, "out");
        try (response) {
            requireSuccess(methodKey, response);
            var size = copy(response, out);
            out.flush();
            return info(response, size);
        } catch (IOException e) {
            throw new UncheckedIOException("Download failed: " + e.getMessage(), e);
        }
    }

    /**
     * Copies the body of a 2xx response to the file {@code target} (created, or replaced if it exists) and closes
     * the response. The file is only opened after a 2xx status; any other status is mapped like every AAS error
     * and leaves an existing file untouched. If the copy fails, the partly written file is deleted.
     *
     * @param methodKey name of the API method, used in error messages
     * @param response  the raw response of a Feign method that returns {@link Response}
     * @param target    the file to write; its directory must exist
     * @return content type, file name and number of bytes written
     * @throws UncheckedIOException if the body cannot be read or the file cannot be written
     */
    public static AttachmentInfo writeTo(String methodKey, Response response, Path target) {
        Objects.requireNonNull(target, "target");
        try (response) {
            requireSuccess(methodKey, response);
            long size;
            try (var out = Files.newOutputStream(target)) {
                size = copy(response, out);
            } catch (IOException | RuntimeException e) {
                deleteQuietly(target, e);
                throw e;
            }
            return info(response, size);
        } catch (IOException e) {
            throw new UncheckedIOException("Download to " + target + " failed: " + e.getMessage(), e);
        }
    }

    private static void requireSuccess(String methodKey, Response response) {
        var status = response.status();
        if (status < 200 || status >= 300) {
            throw (RuntimeException) ERROR_DECODER.decode(methodKey, response);
        }
    }

    private static long copy(Response response, OutputStream out) throws IOException {
        if (response.body() == null) {
            return 0;
        }
        try (InputStream in = response.body().asInputStream()) {
            return in.transferTo(out);
        }
    }

    private static AttachmentInfo info(Response response, long size) {
        return new AttachmentInfo(AttachmentCodec.header(response, "Content-Type"),
                AttachmentCodec.downloadFileName(response), size);
    }

    private static void deleteQuietly(Path target, Exception failure) {
        try {
            Files.deleteIfExists(target);
        } catch (IOException e) {
            failure.addSuppressed(e);
        }
    }
}
```

- [ ] **Step 5: Point the decoder Javadoc to the streaming path**

In `aas.clients.core/src/main/java/org/eclipse/slm/aas/clients/core/http/AasDecoder.java`, replace

```java
 * response after decoding. Endpoints that must stream large payloads need their own decoder (see
 * {@link FeignOptions}).
```

with

```java
 * response after decoding. Endpoints that must stream large payloads (AASX packages) declare {@code feign.Response}
 * as return type, which Feign hands over undecoded and open, and copy it with {@link Downloads}.
```

- [ ] **Step 6: Mention streaming and `X-FileName` in the `Attachment` Javadoc**

In the class Javadoc of `aas.clients.core/src/main/java/org/eclipse/slm/aas/clients/core/attachment/Attachment.java`, replace

```java
 * completely in memory as well, so their size is limited by the heap. Feign buffers every request body anyway,
 * so streaming would not save memory for uploads.
 *
 * <p>The file name of a downloaded attachment comes from the server's {@code Content-Disposition} header and is
 * sanitized: only the part after the last {@code /} or {@code \} is kept and control characters are removed.
```

with

```java
 * completely in memory as well, so their size is limited by the heap; the AASX File Server client can also stream
 * packages to a stream or file (see {@link AttachmentInfo}). Feign buffers every request body anyway, so streaming
 * would not save memory for uploads.
 *
 * <p>The file name of a downloaded attachment comes from the server's {@code X-FileName} header (AASX packages) or
 * {@code Content-Disposition} header and is sanitized: only the part after the last {@code /} or {@code \} is
 * kept and control characters are removed.
```

- [ ] **Step 7: Run the tests to verify they pass**

Run: `mvn -pl aas.clients.core -am test -Dtest='DownloadsTest' -Dsurefire.failIfNoSpecifiedTests=false -Dgpg.skip=true 2>&1 | grep -E 'Tests run:|FAIL|ERROR|BUILD' | tail -15`
Expected: 5 tests pass; `BUILD SUCCESS`.

- [ ] **Step 8: Check that the leak test can fail**

Temporarily replace the first `try (response) {` in `Downloads` (in `writeTo(String, Response, OutputStream)`) by `{` and run `DownloadsTest` again. Expected: `failingTargetStreamReleasesTheConnection` fails with `ConnectionRequestTimeoutException`. Restore the line and rerun: 5 tests pass.

- [ ] **Step 9: Run the whole core module**

Run: `mvn -pl aas.clients.core -am test -Dsurefire.failIfNoSpecifiedTests=false -Dgpg.skip=true 2>&1 | grep -E 'Tests run:|FAIL|ERROR|BUILD' | tail -15`
Expected: `aas.clients.core` 473 tests pass (465 before this plan + 2 + 1 + 5); `BUILD SUCCESS`.

- [ ] **Step 10: Commit**

```bash
git add aas.clients.core/src/main/java/org/eclipse/slm/aas/clients/core/attachment/AttachmentInfo.java \
        aas.clients.core/src/main/java/org/eclipse/slm/aas/clients/core/http/Downloads.java \
        aas.clients.core/src/main/java/org/eclipse/slm/aas/clients/core/http/AasDecoder.java \
        aas.clients.core/src/main/java/org/eclipse/slm/aas/clients/core/attachment/Attachment.java \
        aas.clients.core/src/test/java/org/eclipse/slm/aas/clients/core/http/DownloadsTest.java
git commit -m "feat(clients-core): Stream downloads to streams and files"
```

---

### Task 4: Module `aas.clients.concept-description-repository`, operations and profiles

**Files:**
- Modify: `pom.xml`
- Create: `aas.clients.concept-description-repository/pom.xml`
- Create: `aas.clients.concept-description-repository/src/main/java/org/eclipse/slm/aas/clients/conceptdescriptionrepository/ConceptDescriptionRepositoryOperation.java`
- Create: `aas.clients.concept-description-repository/src/main/java/org/eclipse/slm/aas/clients/conceptdescriptionrepository/ConceptDescriptionRepositoryProfile.java`
- Test: `aas.clients.concept-description-repository/src/test/java/org/eclipse/slm/aas/clients/conceptdescriptionrepository/ConceptDescriptionRepositoryProfileTest.java`

- [ ] **Step 1: Register the module and create its POM**

In the root `pom.xml`, replace

```xml
        <module>aas.clients</module>
        <module>aas.clients.core</module>
```

with

```xml
        <module>aas.clients</module>
        <module>aas.clients.concept-description-repository</module>
        <module>aas.clients.core</module>
```

Create `aas.clients.concept-description-repository/pom.xml`:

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

    <artifactId>aas.clients.concept-description-repository</artifactId>
    <packaging>jar</packaging>

    <name>Eclipse SLM AAS SDK Clients - Concept Description Repository</name>
    <description>Client for the AAS Concept Description Repository Service API (V3.0 - V3.2).</description>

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

Create `aas.clients.concept-description-repository/src/test/java/org/eclipse/slm/aas/clients/conceptdescriptionrepository/ConceptDescriptionRepositoryProfileTest.java`:

```java
package org.eclipse.slm.aas.clients.conceptdescriptionrepository;

import org.eclipse.slm.aas.clients.core.profile.ProfileUri;
import org.eclipse.slm.aas.clients.core.version.ApiVersion;
import org.junit.jupiter.api.Test;

import java.util.Arrays;

import static org.assertj.core.api.Assertions.assertThat;
import static org.eclipse.slm.aas.clients.conceptdescriptionrepository.ConceptDescriptionRepositoryOperation.*;
import static org.eclipse.slm.aas.clients.conceptdescriptionrepository.ConceptDescriptionRepositoryProfile.*;

class ConceptDescriptionRepositoryProfileTest {

    @Test
    void catalogHasEveryProfileOfEveryVersion() {
        assertThat(Arrays.stream(ConceptDescriptionRepositoryProfile.values()).filter(p -> p.version() == ApiVersion.V3_0)).hasSize(1);
        assertThat(Arrays.stream(ConceptDescriptionRepositoryProfile.values()).filter(p -> p.version() == ApiVersion.V3_1)).hasSize(2);
        assertThat(Arrays.stream(ConceptDescriptionRepositoryProfile.values()).filter(p -> p.version() == ApiVersion.V3_2)).hasSize(3);
        assertThat(SSP_002_V3_1.uri()).isEqualTo(
                "https://admin-shell.io/aas/API/3/1/ConceptDescriptionRepositoryServiceSpecification/SSP-002");
        assertThat(of(ApiVersion.V3_2, "SSP-003")).contains(SSP_003_V3_2);
        assertThat(of(ApiVersion.V3_0, "SSP-002")).isEmpty();
    }

    @Test
    void operationCountsMatchSwaggerHub() {
        // SwaggerHub operation counts of the latest patch of each version, including GET /description
        assertThat(SSP_001_V3_0.operations()).hasSize(7 - 1);
        assertThat(SSP_001_V3_1.operations()).hasSize(7 - 1);
        assertThat(SSP_001_V3_2.operations()).hasSize(8 - 1).contains(GET_ALL_CONCEPT_DESCRIPTION_RECENT_CHANGES);
        assertThat(SSP_002_V3_2.operations()).containsExactly(QUERY_CONCEPT_DESCRIPTIONS);
        assertThat(SSP_003_V3_2.operations()).containsExactly(GET_CONCEPT_DESCRIPTION_BY_ID_SIGNED);
        assertThat(QUERY_CONCEPT_DESCRIPTIONS.since()).isEqualTo(ApiVersion.V3_1);
        assertThat(GET_ALL_CONCEPT_DESCRIPTION_RECENT_CHANGES.since()).isEqualTo(ApiVersion.V3_2);
    }

    @Test
    void matchesTheSpecificationNameAndTheBasyxAlias() {
        var spec = ProfileUri.parse(
                "https://admin-shell.io/aas/API/3/0/ConceptDescriptionRepositoryServiceSpecification/SSP-001")
                .orElseThrow();
        var basyx = ProfileUri.parse(
                "https://admin-shell.io/aas/API/3/0/ConceptDescriptionServiceSpecification/SSP-001").orElseThrow();
        var otherService = ProfileUri.parse(
                "https://admin-shell.io/aas/API/3/0/SubmodelRepositoryServiceSpecification/SSP-001").orElseThrow();

        assertThat(SSP_001_V3_0.matches(spec)).isTrue();
        assertThat(SSP_001_V3_0.matches(basyx)).isTrue();
        assertThat(SSP_001_V3_1.matches(basyx)).isFalse();
        assertThat(SSP_001_V3_0.matches(otherService)).isFalse();
    }
}
```

- [ ] **Step 3: Run the test to verify it fails**

Run: `mvn -pl aas.clients.concept-description-repository -am test -Dtest='ConceptDescriptionRepositoryProfileTest' -Dsurefire.failIfNoSpecifiedTests=false -Dgpg.skip=true 2>&1 | grep -E 'Tests run:|FAIL|ERROR|BUILD' | tail -15`
Expected: `COMPILATION ERROR` — `cannot find symbol … ConceptDescriptionRepositoryProfile`.

- [ ] **Step 4: Create the operations**

Create `aas.clients.concept-description-repository/src/main/java/org/eclipse/slm/aas/clients/conceptdescriptionrepository/ConceptDescriptionRepositoryOperation.java`:

```java
package org.eclipse.slm.aas.clients.conceptdescriptionrepository;

import org.eclipse.slm.aas.clients.core.profile.ServiceOperation;
import org.eclipse.slm.aas.clients.core.version.ApiVersion;

import java.util.Collections;
import java.util.EnumSet;
import java.util.Set;

/**
 * Operations of the Concept Description Repository Service Specification (named after the spec's operationIds).
 * {@code GET /description} is always allowed and therefore not listed.
 */
public enum ConceptDescriptionRepositoryOperation implements ServiceOperation {

    GET_ALL_CONCEPT_DESCRIPTIONS(ApiVersion.V3_0),
    POST_CONCEPT_DESCRIPTION(ApiVersion.V3_0),
    GET_CONCEPT_DESCRIPTION_BY_ID(ApiVersion.V3_0),
    PUT_CONCEPT_DESCRIPTION_BY_ID(ApiVersion.V3_0),
    DELETE_CONCEPT_DESCRIPTION_BY_ID(ApiVersion.V3_0),
    GENERATE_SERIALIZATION_BY_IDS(ApiVersion.V3_0),
    /** POST /query/concept-descriptions (Query profile). */
    QUERY_CONCEPT_DESCRIPTIONS(ApiVersion.V3_1),
    /** GET /concept-descriptions/$recent-changes (Full profile, V3.2). */
    GET_ALL_CONCEPT_DESCRIPTION_RECENT_CHANGES(ApiVersion.V3_2),
    /** GET /concept-descriptions/{id}/$signed (Signature profile). */
    GET_CONCEPT_DESCRIPTION_BY_ID_SIGNED(ApiVersion.V3_2);

    /** SSP-001 Full, V3.0 and V3.1. */
    static final Set<ConceptDescriptionRepositoryOperation> FULL = Collections.unmodifiableSet(EnumSet.of(
            GET_ALL_CONCEPT_DESCRIPTIONS, POST_CONCEPT_DESCRIPTION, GET_CONCEPT_DESCRIPTION_BY_ID,
            PUT_CONCEPT_DESCRIPTION_BY_ID, DELETE_CONCEPT_DESCRIPTION_BY_ID, GENERATE_SERIALIZATION_BY_IDS));

    /** SSP-001 Full, V3.2: adds GET /concept-descriptions/$recent-changes. */
    static final Set<ConceptDescriptionRepositoryOperation> FULL_V3_2;

    static {
        var full = EnumSet.copyOf(FULL);
        full.add(GET_ALL_CONCEPT_DESCRIPTION_RECENT_CHANGES);
        FULL_V3_2 = Collections.unmodifiableSet(full);
    }

    /** SSP-002 Query (V3.1+). */
    static final Set<ConceptDescriptionRepositoryOperation> QUERY = Collections.unmodifiableSet(
            EnumSet.of(QUERY_CONCEPT_DESCRIPTIONS));

    /** SSP-003 Signature (V3.2). */
    static final Set<ConceptDescriptionRepositoryOperation> SIGNATURE = Collections.unmodifiableSet(
            EnumSet.of(GET_CONCEPT_DESCRIPTION_BY_ID_SIGNED));

    private final ApiVersion since;

    ConceptDescriptionRepositoryOperation(ApiVersion since) {
        this.since = since;
    }

    @Override
    public ApiVersion since() {
        return since;
    }
}
```

- [ ] **Step 5: Create the profiles**

Create `aas.clients.concept-description-repository/src/main/java/org/eclipse/slm/aas/clients/conceptdescriptionrepository/ConceptDescriptionRepositoryProfile.java`:

```java
package org.eclipse.slm.aas.clients.conceptdescriptionrepository;

import org.eclipse.slm.aas.clients.core.profile.ProfileUri;
import org.eclipse.slm.aas.clients.core.profile.ServiceProfile;
import org.eclipse.slm.aas.clients.core.version.ApiVersion;

import java.util.Optional;
import java.util.Set;

/**
 * Profiles of the Concept Description Repository Service Specification (SwaggerHub
 * {@code Plattform_i40/ConceptDescriptionRepositoryServiceSpecification}): SSP-001 Full (V3.0+), SSP-002 Query
 * (V3.1+) and SSP-003 Signature (V3.2).
 *
 * <p>Profile detection also accepts the specification name {@value #BASYX_SPECIFICATION_NAME}, under which BaSyx
 * (milestone-15) reports this service, e.g.
 * {@code https://admin-shell.io/aas/API/3/0/ConceptDescriptionServiceSpecification/SSP-001}.
 */
public enum ConceptDescriptionRepositoryProfile implements ServiceProfile {

    /** Full profile, V3.0. */
    SSP_001_V3_0(ApiVersion.V3_0, "SSP-001", ConceptDescriptionRepositoryOperation.FULL),
    /** Full profile, V3.1. */
    SSP_001_V3_1(ApiVersion.V3_1, "SSP-001", ConceptDescriptionRepositoryOperation.FULL),
    /** Query profile, V3.1. */
    SSP_002_V3_1(ApiVersion.V3_1, "SSP-002", ConceptDescriptionRepositoryOperation.QUERY),
    /** Full profile, V3.2; adds GET /concept-descriptions/$recent-changes. */
    SSP_001_V3_2(ApiVersion.V3_2, "SSP-001", ConceptDescriptionRepositoryOperation.FULL_V3_2),
    /** Query profile, V3.2. */
    SSP_002_V3_2(ApiVersion.V3_2, "SSP-002", ConceptDescriptionRepositoryOperation.QUERY),
    /** Signature profile, V3.2. */
    SSP_003_V3_2(ApiVersion.V3_2, "SSP-003", ConceptDescriptionRepositoryOperation.SIGNATURE);

    public static final String SPECIFICATION_NAME = "ConceptDescriptionRepositoryServiceSpecification";

    /** The (wrong) specification name in the profile URIs of BaSyx milestone-15; accepted by profile detection. */
    public static final String BASYX_SPECIFICATION_NAME = "ConceptDescriptionServiceSpecification";

    private final ApiVersion version;
    private final String profileId;
    private final Set<ConceptDescriptionRepositoryOperation> operations;

    ConceptDescriptionRepositoryProfile(ApiVersion version, String profileId,
                                        Set<ConceptDescriptionRepositoryOperation> operations) {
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
    public Set<ConceptDescriptionRepositoryOperation> operations() {
        return operations;
    }

    /** Matches the URI of this profile, also under the specification name {@value #BASYX_SPECIFICATION_NAME}. */
    @Override
    public boolean matches(ProfileUri profileUri) {
        return version == profileUri.version()
                && profileId.equals(profileUri.profileId())
                && (SPECIFICATION_NAME.equals(profileUri.specificationName())
                        || BASYX_SPECIFICATION_NAME.equals(profileUri.specificationName()));
    }

    /** The profile with this version and id, e.g. {@code (V3_1, "SSP-002")}. */
    public static Optional<ConceptDescriptionRepositoryProfile> of(ApiVersion version, String profileId) {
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

Run: `mvn -pl aas.clients.concept-description-repository -am test -Dtest='ConceptDescriptionRepositoryProfileTest' -Dsurefire.failIfNoSpecifiedTests=false -Dgpg.skip=true 2>&1 | grep -E 'Tests run:|FAIL|ERROR|BUILD' | tail -15`
Expected: 3 tests pass; `BUILD SUCCESS`.

- [ ] **Step 7: Commit**

```bash
git add pom.xml \
        aas.clients.concept-description-repository/pom.xml \
        aas.clients.concept-description-repository/src/main/java/org/eclipse/slm/aas/clients/conceptdescriptionrepository/ConceptDescriptionRepositoryOperation.java \
        aas.clients.concept-description-repository/src/main/java/org/eclipse/slm/aas/clients/conceptdescriptionrepository/ConceptDescriptionRepositoryProfile.java \
        aas.clients.concept-description-repository/src/test/java/org/eclipse/slm/aas/clients/conceptdescriptionrepository/ConceptDescriptionRepositoryProfileTest.java
git commit -m "feat(clients-cd-repository): Add module with operations and profiles"
```

---

### Task 5: Feign binding, filters, recent change and `ConceptDescriptionNotFoundException`

**Files:**
- Create: `aas.clients.concept-description-repository/src/main/java/org/eclipse/slm/aas/clients/conceptdescriptionrepository/ConceptDescriptionRepositoryApi.java`
- Create: `aas.clients.concept-description-repository/src/main/java/org/eclipse/slm/aas/clients/conceptdescriptionrepository/ConceptDescriptionFilter.java`
- Create: `aas.clients.concept-description-repository/src/main/java/org/eclipse/slm/aas/clients/conceptdescriptionrepository/ConceptDescriptionRecentChangesFilter.java`
- Create: `aas.clients.concept-description-repository/src/main/java/org/eclipse/slm/aas/clients/conceptdescriptionrepository/ConceptDescriptionRecentChange.java`
- Create: `aas.clients.concept-description-repository/src/main/java/org/eclipse/slm/aas/clients/conceptdescriptionrepository/ConceptDescriptionNotFoundException.java`

These types have no behaviour of their own beyond validation; they are tested through the client in Tasks 6 and 7.

- [ ] **Step 1: Create `ConceptDescriptionRepositoryApi`**

Create `aas.clients.concept-description-repository/src/main/java/org/eclipse/slm/aas/clients/conceptdescriptionrepository/ConceptDescriptionRepositoryApi.java`:

```java
package org.eclipse.slm.aas.clients.conceptdescriptionrepository;

import feign.Headers;
import feign.Param;
import feign.RequestLine;
import org.eclipse.digitaltwin.aas4j.v3.model.ConceptDescription;
import org.eclipse.slm.aas.clients.core.paging.PagedResultDto;
import org.eclipse.slm.aas.clients.core.query.AasQuery;
import org.eclipse.slm.aas.clients.core.query.QueryResultDto;

/**
 * Raw HTTP binding of the Concept Description Repository API. Identifiers and references are already
 * Base64URL-encoded; unset query parameters ({@code null}) are not sent. Use
 * {@link ConceptDescriptionRepositoryClient}.
 */
interface ConceptDescriptionRepositoryApi {

    @RequestLine("GET /concept-descriptions?idShort={idShort}&isCaseOf={isCaseOf}"
            + "&dataSpecificationRef={dataSpecificationRef}&limit={limit}&cursor={cursor}")
    PagedResultDto<ConceptDescription> getAllConceptDescriptions(@Param("idShort") String idShort,
                                                                 @Param("isCaseOf") String isCaseOf,
                                                                 @Param("dataSpecificationRef")
                                                                 String dataSpecificationRef,
                                                                 @Param("limit") Integer limit,
                                                                 @Param("cursor") String cursor);

    @RequestLine("POST /concept-descriptions")
    @Headers("Content-Type: application/json")
    ConceptDescription postConceptDescription(ConceptDescription conceptDescription);

    @RequestLine("GET /concept-descriptions/{cdIdentifier}")
    ConceptDescription getConceptDescriptionById(@Param("cdIdentifier") String cdIdentifier);

    @RequestLine("PUT /concept-descriptions/{cdIdentifier}")
    @Headers("Content-Type: application/json")
    void putConceptDescriptionById(@Param("cdIdentifier") String cdIdentifier, ConceptDescription conceptDescription);

    @RequestLine("DELETE /concept-descriptions/{cdIdentifier}")
    void deleteConceptDescriptionById(@Param("cdIdentifier") String cdIdentifier);

    // --- Recent changes (V3.2), query (V3.1+) and signature (V3.2) ----------------------------------

    @RequestLine("GET /concept-descriptions/$recent-changes?createdFrom={createdFrom}&updatedFrom={updatedFrom}"
            + "&limit={limit}&cursor={cursor}")
    PagedResultDto<ConceptDescriptionRecentChange> getAllConceptDescriptionRecentChanges(
            @Param("createdFrom") String createdFrom,
            @Param("updatedFrom") String updatedFrom,
            @Param("limit") Integer limit,
            @Param("cursor") String cursor);

    @RequestLine("POST /query/concept-descriptions?limit={limit}&cursor={cursor}")
    @Headers("Content-Type: application/json")
    QueryResultDto queryConceptDescriptions(@Param("limit") Integer limit, @Param("cursor") String cursor,
                                            AasQuery query);

    @RequestLine("GET /concept-descriptions/{cdIdentifier}/$signed")
    @Headers("Accept: text/plain")
    String getConceptDescriptionByIdSigned(@Param("cdIdentifier") String cdIdentifier);
}
```

- [ ] **Step 2: Create `ConceptDescriptionFilter`**

Create `aas.clients.concept-description-repository/src/main/java/org/eclipse/slm/aas/clients/conceptdescriptionrepository/ConceptDescriptionFilter.java`:

```java
package org.eclipse.slm.aas.clients.conceptdescriptionrepository;

import org.eclipse.digitaltwin.aas4j.v3.model.Reference;
import org.eclipse.slm.aas.clients.core.http.IdEncoder;

/**
 * Filter of {@code GET /concept-descriptions}. {@code null} components are not sent. References are sent as the
 * Base64URL of their JSON serialization, the form the spec ("UTF8-BASE64-URL-encoded") and BaSyx expect; they are
 * validated (type and at least one key) when the filter is created.
 *
 * <pre>{@code
 * var filter = ConceptDescriptionFilter.none().withIsCaseOf(eclassReference);
 * }</pre>
 *
 * <p>BaSyx milestone-15 accepts only one of the three criteria per request and answers 400 to a combination.
 *
 * @param idShort              only concept descriptions with this idShort, or {@code null} for all
 * @param isCaseOf             only concept descriptions with this reference in {@code isCaseOf}, or {@code null}
 * @param dataSpecificationRef only concept descriptions with an embedded data specification with this reference
 *                             (e.g. IEC 61360), or {@code null}
 */
public record ConceptDescriptionFilter(String idShort, Reference isCaseOf, Reference dataSpecificationRef) {

    public ConceptDescriptionFilter {
        if (idShort != null && idShort.isBlank()) {
            throw new IllegalArgumentException("idShort must not be blank");
        }
        if (isCaseOf != null) {
            IdEncoder.encodeReference(isCaseOf);
        }
        if (dataSpecificationRef != null) {
            IdEncoder.encodeReference(dataSpecificationRef);
        }
    }

    /** No filter: all concept descriptions. */
    public static ConceptDescriptionFilter none() {
        return new ConceptDescriptionFilter(null, null, null);
    }

    /** Returns a copy with the given idShort. */
    public ConceptDescriptionFilter withIdShort(String idShort) {
        return new ConceptDescriptionFilter(idShort, isCaseOf, dataSpecificationRef);
    }

    /** Returns a copy with the given {@code isCaseOf} reference. */
    public ConceptDescriptionFilter withIsCaseOf(Reference isCaseOf) {
        return new ConceptDescriptionFilter(idShort, isCaseOf, dataSpecificationRef);
    }

    /** Returns a copy with the given data specification reference. */
    public ConceptDescriptionFilter withDataSpecificationRef(Reference dataSpecificationRef) {
        return new ConceptDescriptionFilter(idShort, isCaseOf, dataSpecificationRef);
    }
}
```

- [ ] **Step 3: Create `ConceptDescriptionRecentChangesFilter`**

Create `aas.clients.concept-description-repository/src/main/java/org/eclipse/slm/aas/clients/conceptdescriptionrepository/ConceptDescriptionRecentChangesFilter.java`:

```java
package org.eclipse.slm.aas.clients.conceptdescriptionrepository;

import java.time.Instant;

/**
 * Filter of {@code GET /concept-descriptions/$recent-changes} (V3.2). {@code null} components are not sent.
 *
 * @param createdFrom only concept descriptions created at or after this instant, or {@code null}
 * @param updatedFrom only concept descriptions updated at or after this instant, or {@code null}
 */
public record ConceptDescriptionRecentChangesFilter(Instant createdFrom, Instant updatedFrom) {

    /** No filter: all recently changed concept descriptions. */
    public static ConceptDescriptionRecentChangesFilter none() {
        return new ConceptDescriptionRecentChangesFilter(null, null);
    }

    /** Returns a copy with the given created-from bound. */
    public ConceptDescriptionRecentChangesFilter withCreatedFrom(Instant createdFrom) {
        return new ConceptDescriptionRecentChangesFilter(createdFrom, updatedFrom);
    }

    /** Returns a copy with the given updated-from bound. */
    public ConceptDescriptionRecentChangesFilter withUpdatedFrom(Instant updatedFrom) {
        return new ConceptDescriptionRecentChangesFilter(createdFrom, updatedFrom);
    }
}
```

- [ ] **Step 4: Create `ConceptDescriptionRecentChange`**

Create `aas.clients.concept-description-repository/src/main/java/org/eclipse/slm/aas/clients/conceptdescriptionrepository/ConceptDescriptionRecentChange.java`:

```java
package org.eclipse.slm.aas.clients.conceptdescriptionrepository;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * One entry of {@code GET /concept-descriptions/$recent-changes} (V3.2). The spec declares the response as a
 * single {@code ConceptDescription} (a SwaggerHub defect: the other repositories answer a paged list of
 * {@code RecentChange} entries); the client reads the paged form of the other repositories, with the
 * {@code RecentChange} fields and the identifier. Unknown members are ignored, so full concept descriptions in the
 * list are read as well.
 *
 * @param type      the kind of change as sent by the server (the spec's {@code RecentChangeType} schema is missing
 *                  on SwaggerHub, so its values are not checked), or {@code null}
 * @param id        identifier of the concept description
 * @param createdAt creation time as sent by the server (ISO 8601), or {@code null}
 * @param updatedAt time of the last change as sent by the server (ISO 8601), or {@code null}
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record ConceptDescriptionRecentChange(@JsonProperty("type") String type,
                                             @JsonProperty("id") String id,
                                             @JsonProperty("createdAt") String createdAt,
                                             @JsonProperty("updatedAt") String updatedAt) {
}
```

- [ ] **Step 5: Create `ConceptDescriptionNotFoundException`**

Create `aas.clients.concept-description-repository/src/main/java/org/eclipse/slm/aas/clients/conceptdescriptionrepository/ConceptDescriptionNotFoundException.java`:

```java
package org.eclipse.slm.aas.clients.conceptdescriptionrepository;

import org.eclipse.slm.aas.clients.core.error.NotFoundException;

/**
 * Thrown when the repository answers 404 to a request that addresses one concept description by id. Carries the
 * requested id. Exactly these methods of {@link ConceptDescriptionRepositoryClient} throw it:
 * <ul>
 *   <li>{@link ConceptDescriptionRepositoryClient#getConceptDescription(String)}</li>
 *   <li>{@link ConceptDescriptionRepositoryClient#putConceptDescription(
 *       org.eclipse.digitaltwin.aas4j.v3.model.ConceptDescription)}</li>
 *   <li>{@link ConceptDescriptionRepositoryClient#deleteConceptDescription(String)}</li>
 *   <li>{@link ConceptDescriptionRepositoryClient#upsertConceptDescription(
 *       org.eclipse.digitaltwin.aas4j.v3.model.ConceptDescription)} (PUT fallback)</li>
 * </ul>
 * {@link ConceptDescriptionRepositoryClient#findConceptDescription(String)} turns it into an empty result.
 * {@link ConceptDescriptionRepositoryClient#getSignedConceptDescription(String)} throws a plain
 * {@link NotFoundException}, because there a 404 may also mean "endpoint not supported".
 */
public class ConceptDescriptionNotFoundException extends NotFoundException {

    private final String conceptDescriptionId;

    /**
     * @param conceptDescriptionId the (raw, not encoded) id of the concept description that was not found
     * @param source               the underlying 404 error; its status, messages and cause are preserved
     */
    public ConceptDescriptionNotFoundException(String conceptDescriptionId, NotFoundException source) {
        super("Concept description '" + conceptDescriptionId + "' not found", source);
        this.conceptDescriptionId = conceptDescriptionId;
    }

    /** @return the raw (not encoded) id of the concept description that was not found */
    public String getConceptDescriptionId() {
        return conceptDescriptionId;
    }
}
```

- [ ] **Step 6: Compile**

Run: `mvn -pl aas.clients.concept-description-repository -am test-compile -Dgpg.skip=true -q 2>&1 | tail -20`
Expected: no output (success).

- [ ] **Step 7: Commit**

```bash
git add aas.clients.concept-description-repository/src/main/java/org/eclipse/slm/aas/clients/conceptdescriptionrepository/ConceptDescriptionRepositoryApi.java \
        aas.clients.concept-description-repository/src/main/java/org/eclipse/slm/aas/clients/conceptdescriptionrepository/ConceptDescriptionFilter.java \
        aas.clients.concept-description-repository/src/main/java/org/eclipse/slm/aas/clients/conceptdescriptionrepository/ConceptDescriptionRecentChangesFilter.java \
        aas.clients.concept-description-repository/src/main/java/org/eclipse/slm/aas/clients/conceptdescriptionrepository/ConceptDescriptionRecentChange.java \
        aas.clients.concept-description-repository/src/main/java/org/eclipse/slm/aas/clients/conceptdescriptionrepository/ConceptDescriptionNotFoundException.java
git commit -m "feat(clients-cd-repository): Add Feign binding, filters and result types"
```

---

### Task 6: `ConceptDescriptionRepositoryClient`

**Files:**
- Create: `aas.clients.concept-description-repository/src/main/java/org/eclipse/slm/aas/clients/conceptdescriptionrepository/ConceptDescriptionRepositoryClient.java`
- Create: `aas.clients.concept-description-repository/src/test/java/org/eclipse/slm/aas/clients/conceptdescriptionrepository/ConceptDescriptions.java`
- Test: `aas.clients.concept-description-repository/src/test/java/org/eclipse/slm/aas/clients/conceptdescriptionrepository/ConceptDescriptionRepositoryClientRequestTest.java`

The client implements every endpoint, including query, recent changes and `$signed`, which Task 7 pins. Fixture values: `urn:x:cd:1` → `dXJuOng6Y2Q6MQ`, `urn:x:cd:2` → `dXJuOng6Y2Q6Mg`. The reference filter test compares JSON trees, because aas4j writes `keys` before `type` (BaSyx accepts any member order).

- [ ] **Step 1: Create the test fixtures**

Create `aas.clients.concept-description-repository/src/test/java/org/eclipse/slm/aas/clients/conceptdescriptionrepository/ConceptDescriptions.java`:

```java
package org.eclipse.slm.aas.clients.conceptdescriptionrepository;

import org.eclipse.digitaltwin.aas4j.v3.model.ConceptDescription;
import org.eclipse.digitaltwin.aas4j.v3.model.KeyTypes;
import org.eclipse.digitaltwin.aas4j.v3.model.Reference;
import org.eclipse.digitaltwin.aas4j.v3.model.ReferenceTypes;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultConceptDescription;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultKey;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultReference;

/** Test fixtures: aas4j objects and the JSON a server sends for them. */
final class ConceptDescriptions {

    static final String CD_ID = "urn:x:cd:1";
    /** Base64URL of {@link #CD_ID}, without padding. */
    static final String CD_ID_B64 = "dXJuOng6Y2Q6MQ";
    static final String CD_ID_2 = "urn:x:cd:2";
    /** Base64URL of {@link #CD_ID_2}, without padding. */
    static final String CD_ID_2_B64 = "dXJuOng6Y2Q6Mg";
    static final String ECLASS_IRDI = "0173-1#02-AAA123#001";
    static final String IEC61360 = "https://admin-shell.io/DataSpecificationTemplates/DataSpecificationIEC61360/3/0";

    private ConceptDescriptions() {
    }

    static Reference globalReference(String value) {
        return new DefaultReference.Builder().type(ReferenceTypes.EXTERNAL_REFERENCE)
                .keys(new DefaultKey.Builder().type(KeyTypes.GLOBAL_REFERENCE).value(value).build())
                .build();
    }

    static ConceptDescription conceptDescription(String id, String idShort) {
        return new DefaultConceptDescription.Builder().id(id).idShort(idShort)
                .isCaseOf(globalReference(ECLASS_IRDI))
                .build();
    }

    static String conceptDescriptionJson(String id, String idShort) {
        return """
                {"modelType":"ConceptDescription","id":"%s","idShort":"%s","isCaseOf":[
                 {"type":"ExternalReference","keys":[{"type":"GlobalReference","value":"%s"}]}]}"""
                .formatted(id, idShort, ECLASS_IRDI);
    }

    static String page(String cursor, String... items) {
        var metadata = cursor == null ? "{}" : "{\"cursor\":\"" + cursor + "\"}";
        return "{\"paging_metadata\":" + metadata + ",\"result\":[" + String.join(",", items) + "]}";
    }
}
```

- [ ] **Step 2: Write the failing test**

Create `aas.clients.concept-description-repository/src/test/java/org/eclipse/slm/aas/clients/conceptdescriptionrepository/ConceptDescriptionRepositoryClientRequestTest.java`:

```java
package org.eclipse.slm.aas.clients.conceptdescriptionrepository;

import com.github.tomakehurst.wiremock.client.ResponseDefinitionBuilder;
import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import org.eclipse.digitaltwin.aas4j.v3.model.ConceptDescription;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultReference;
import org.eclipse.slm.aas.clients.core.auth.BearerTokenAuthRequestInterceptor;
import org.eclipse.slm.aas.clients.core.error.ConflictException;
import org.eclipse.slm.aas.clients.core.error.ServerErrorException;
import org.eclipse.slm.aas.clients.core.http.AasJson;
import org.eclipse.slm.aas.clients.core.http.IdEncoder;
import org.eclipse.slm.aas.clients.core.paging.PageRequest;
import org.eclipse.slm.aas.clients.core.serialization.SerializationFormat;
import org.eclipse.slm.aas.clients.core.version.ApiVersion;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import java.util.ArrayList;
import java.util.Base64;
import java.util.Collections;
import java.util.List;

import static com.github.tomakehurst.wiremock.client.WireMock.*;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.eclipse.slm.aas.clients.conceptdescriptionrepository.ConceptDescriptions.*;

class ConceptDescriptionRepositoryClientRequestTest {

    @RegisterExtension
    static WireMockExtension wm = WireMockExtension.newInstance().options(wireMockConfig().dynamicPort()).build();

    private static final String NOT_FOUND = "[{\"code\":404,\"messageType\":\"Error\",\"text\":\"not found\"}]";

    private ConceptDescriptionRepositoryClient client;

    @BeforeEach
    void setUp() {
        client = ConceptDescriptionRepositoryClient.builder(wm.baseUrl())
                .auth(new BearerTokenAuthRequestInterceptor("t0k")).build();
    }

    // --- Listing ----------------------------------------------------------------------------------

    @Test
    void getAllConceptDescriptionsSendsFilterAndPaging() {
        wm.stubFor(get(urlPathEqualTo("/concept-descriptions"))
                .willReturn(okJson(page("c2", conceptDescriptionJson(CD_ID, "Temperature")))));
        var filter = ConceptDescriptionFilter.none().withIdShort("Temperature")
                .withIsCaseOf(globalReference(ECLASS_IRDI)).withDataSpecificationRef(globalReference(IEC61360));

        var page = client.getAllConceptDescriptions(filter, new PageRequest(5, "c1"));

        assertThat(page.items()).extracting(ConceptDescription::getId).containsExactly(CD_ID);
        assertThat(page.nextCursor()).contains("c2");
        wm.verify(getRequestedFor(urlEqualTo("/concept-descriptions?idShort=Temperature"
                + "&isCaseOf=" + IdEncoder.encodeReference(globalReference(ECLASS_IRDI))
                + "&dataSpecificationRef=" + IdEncoder.encodeReference(globalReference(IEC61360))
                + "&limit=5&cursor=c1"))
                .withHeader("Authorization", equalTo("Bearer t0k")));
    }

    @Test
    void referenceFiltersAreTheBase64UrlOfTheReferenceJson() throws Exception {
        wm.stubFor(get(urlPathEqualTo("/concept-descriptions")).willReturn(okJson(page(null))));

        client.getAllConceptDescriptions(ConceptDescriptionFilter.none().withIsCaseOf(globalReference(ECLASS_IRDI)),
                PageRequest.unpaged());

        var sent = wm.findAll(getRequestedFor(urlPathEqualTo("/concept-descriptions"))).get(0)
                .queryParameter("isCaseOf").firstValue();
        assertThat(sent).doesNotContain("=", "+", "/");
        // BaSyx milestone-15 accepts any member order
        assertThat(AasJson.mapper().readTree(Base64.getUrlDecoder().decode(sent))).isEqualTo(AasJson.mapper().readTree(
                "{\"type\":\"ExternalReference\",\"keys\":[{\"type\":\"GlobalReference\",\"value\":\"" + ECLASS_IRDI
                        + "\"}]}"));
    }

    @Test
    void unsetFilterIsNotSent() {
        wm.stubFor(get(urlPathEqualTo("/concept-descriptions")).willReturn(okJson(page(null))));

        assertThat(client.getAllConceptDescriptions(PageRequest.unpaged()).items()).isEmpty();
        wm.verify(getRequestedFor(urlEqualTo("/concept-descriptions")));
    }

    @Test
    void streamAllConceptDescriptionsFollowsCursorWithFilter() {
        wm.stubFor(get(urlPathEqualTo("/concept-descriptions")).withQueryParam("cursor", absent())
                .willReturn(okJson(page("c1", conceptDescriptionJson(CD_ID, "a")))));
        wm.stubFor(get(urlPathEqualTo("/concept-descriptions")).withQueryParam("cursor", equalTo("c1"))
                .willReturn(okJson(page(null, conceptDescriptionJson(CD_ID_2, "b")))));

        assertThat(client.streamAllConceptDescriptions(ConceptDescriptionFilter.none().withIdShort("x"), 1)
                .map(ConceptDescription::getId)).containsExactly(CD_ID, CD_ID_2);
        wm.verify(2, getRequestedFor(urlPathEqualTo("/concept-descriptions"))
                .withQueryParam("idShort", equalTo("x"))
                .withQueryParam("limit", equalTo("1")));
    }

    @Test
    void argumentsAreCheckedBeforeAnyRequest() {
        assertThatThrownBy(() -> client.getAllConceptDescriptions(null, PageRequest.unpaged()))
                .isInstanceOf(NullPointerException.class).hasMessage("filter");
        assertThatThrownBy(() -> ConceptDescriptionFilter.none().withIdShort(" "))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> ConceptDescriptionFilter.none().withIsCaseOf(new DefaultReference()))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> client.getConceptDescription(" ")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> client.deleteConceptDescription(null)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> client.postConceptDescription(null)).isInstanceOf(NullPointerException.class);
        wm.verify(0, anyRequestedFor(anyUrl()));
    }

    // --- One concept description ------------------------------------------------------------------

    @Test
    void postGetPutAndDeleteConceptDescription() {
        wm.stubFor(post("/concept-descriptions").willReturn(aResponse().withStatus(201)
                .withHeader("Content-Type", "application/json").withBody(conceptDescriptionJson(CD_ID, "a"))));
        wm.stubFor(get("/concept-descriptions/" + CD_ID_B64).willReturn(okJson(conceptDescriptionJson(CD_ID, "a"))));
        wm.stubFor(put("/concept-descriptions/" + CD_ID_B64).willReturn(noContent()));
        wm.stubFor(delete("/concept-descriptions/" + CD_ID_B64).willReturn(noContent()));

        assertThat(client.postConceptDescription(conceptDescription(CD_ID, "a")).getIdShort()).isEqualTo("a");
        var read = client.getConceptDescription(CD_ID);
        client.putConceptDescription(conceptDescription(CD_ID, "renamed"));
        client.deleteConceptDescription(CD_ID);

        assertThat(read.getIsCaseOf().get(0).getKeys().get(0).getValue()).isEqualTo(ECLASS_IRDI);
        wm.verify(postRequestedFor(urlEqualTo("/concept-descriptions"))
                .withHeader("Content-Type", containing("application/json"))
                .withRequestBody(matchingJsonPath("$.id", equalTo(CD_ID)))
                .withRequestBody(matchingJsonPath("$.modelType", equalTo("ConceptDescription"))));
        wm.verify(getRequestedFor(urlEqualTo("/concept-descriptions/" + CD_ID_B64)));
        wm.verify(putRequestedFor(urlEqualTo("/concept-descriptions/" + CD_ID_B64))
                .withRequestBody(matchingJsonPath("$.idShort", equalTo("renamed"))));
        wm.verify(deleteRequestedFor(urlEqualTo("/concept-descriptions/" + CD_ID_B64)));
    }

    @Test
    void notFoundOnOneConceptDescriptionIsConceptDescriptionNotFound() {
        wm.stubFor(any(urlPathEqualTo("/concept-descriptions/" + CD_ID_B64))
                .willReturn(aResponse().withStatus(404).withHeader("Content-Type", "application/json")
                        .withBody(NOT_FOUND)));

        assertThatThrownBy(() -> client.getConceptDescription(CD_ID))
                .isInstanceOfSatisfying(ConceptDescriptionNotFoundException.class, e -> {
                    assertThat(e.getConceptDescriptionId()).isEqualTo(CD_ID);
                    assertThat(e.getStatus()).isEqualTo(404);
                    assertThat(e.getMessages()).singleElement().satisfies(m -> assertThat(m.text()).isEqualTo("not found"));
                });
        assertThat(client.findConceptDescription(CD_ID)).isEmpty();
        assertThatThrownBy(() -> client.putConceptDescription(conceptDescription(CD_ID, "a")))
                .isInstanceOf(ConceptDescriptionNotFoundException.class);
        assertThatThrownBy(() -> client.deleteConceptDescription(CD_ID))
                .isInstanceOf(ConceptDescriptionNotFoundException.class);
    }

    @Test
    void findThrowsErrorsOtherThanNotFound() {
        wm.stubFor(get("/concept-descriptions/" + CD_ID_B64).willReturn(aResponse().withStatus(500)));

        assertThatThrownBy(() -> client.findConceptDescription(CD_ID))
                .isInstanceOf(ServerErrorException.class);
    }

    @Test
    void upsertPostsOnceAndFallsBackToPutOnConflict() {
        wm.stubFor(post("/concept-descriptions").willReturn(conflict()));
        wm.stubFor(put("/concept-descriptions/" + CD_ID_B64).willReturn(noContent()));
        var conceptDescription = conceptDescription(CD_ID, "a");

        assertThat(client.upsertConceptDescription(conceptDescription)).isSameAs(conceptDescription);

        assertThat(requestsInOrder()).containsExactly("POST /concept-descriptions",
                "PUT /concept-descriptions/" + CD_ID_B64);
        wm.verify(1, putRequestedFor(urlEqualTo("/concept-descriptions/" + CD_ID_B64))
                .withRequestBody(matchingJsonPath("$.id", equalTo(CD_ID))));
    }

    @Test
    void upsertReturnsTheServerRepresentationWhenPostCreates() {
        wm.stubFor(post("/concept-descriptions").willReturn(aResponse().withStatus(201)
                .withHeader("Content-Type", "application/json")
                .withBody(conceptDescriptionJson(CD_ID, "fromServer"))));

        assertThat(client.upsertConceptDescription(conceptDescription(CD_ID, "a")).getIdShort())
                .isEqualTo("fromServer");
        wm.verify(0, putRequestedFor(anyUrl()));
    }

    @Test
    void postOfAnExistingConceptDescriptionIsConflict() {
        wm.stubFor(post("/concept-descriptions").willReturn(conflict()));

        assertThatThrownBy(() -> client.postConceptDescription(conceptDescription(CD_ID, "a")))
                .isInstanceOf(ConflictException.class);
        wm.verify(0, putRequestedFor(anyUrl()));
    }

    @Test
    void pathPrefixOfTheBaseUrlIsKept() {
        var prefixed = ConceptDescriptionRepositoryClient.builder(wm.baseUrl() + "/api/v3.0")
                .apiVersion(ApiVersion.V3_0).build();
        wm.stubFor(get("/api/v3.0/concept-descriptions/" + CD_ID_B64)
                .willReturn(okJson(conceptDescriptionJson(CD_ID, "a"))));

        assertThat(prefixed.getConceptDescription(CD_ID).getId()).isEqualTo(CD_ID);
    }

    @Test
    void serializationGoesToTheRepositoryRoot() {
        wm.stubFor(get(urlPathEqualTo("/serialization")).willReturn(aResponse().withStatus(200)
                .withHeader("Content-Type", "application/aas+zip").withBody(new byte[] {80, 75})));

        var aasx = client.generateSerialization(List.of("urn:x:aas:1"), List.of(), true, SerializationFormat.AASX);

        assertThat(aasx.content()).containsExactly(80, 75);
        wm.verify(getRequestedFor(urlEqualTo("/serialization?aasIds=" + IdEncoder.encode("urn:x:aas:1")
                + "&includeConceptDescriptions=true"))
                .withHeader("Accept", equalTo("application/aas+zip")));
    }

    private static ResponseDefinitionBuilder conflict() {
        return aResponse().withStatus(409).withHeader("Content-Type", "application/json")
                .withBody("[{\"code\":409,\"messageType\":\"Error\",\"text\":\"duplicate\"}]");
    }

    /** Method and URL of every request, oldest first. */
    private static List<String> requestsInOrder() {
        var events = new ArrayList<>(wm.getAllServeEvents());
        Collections.reverse(events); // WireMock lists the newest first
        return events.stream().map(e -> e.getRequest().getMethod() + " " + e.getRequest().getUrl()).toList();
    }
}
```

- [ ] **Step 3: Run the test to verify it fails**

Run: `mvn -pl aas.clients.concept-description-repository -am test -Dtest='ConceptDescriptionRepositoryClientRequestTest' -Dsurefire.failIfNoSpecifiedTests=false -Dgpg.skip=true 2>&1 | grep -E 'Tests run:|FAIL|ERROR|BUILD' | tail -15`
Expected: `COMPILATION ERROR` — `cannot find symbol … ConceptDescriptionRepositoryClient`.

- [ ] **Step 4: Create the client**

Create `aas.clients.concept-description-repository/src/main/java/org/eclipse/slm/aas/clients/conceptdescriptionrepository/ConceptDescriptionRepositoryClient.java`:

```java
package org.eclipse.slm.aas.clients.conceptdescriptionrepository;

import org.eclipse.digitaltwin.aas4j.v3.model.ConceptDescription;
import org.eclipse.digitaltwin.aas4j.v3.model.Reference;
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
import org.eclipse.slm.aas.clients.core.profile.OperationNotSupportedByProfileException;
import org.eclipse.slm.aas.clients.core.query.AasQuery;
import org.eclipse.slm.aas.clients.core.query.QueryPage;
import org.eclipse.slm.aas.clients.core.serialization.SerializationApi;
import org.eclipse.slm.aas.clients.core.serialization.SerializationFormat;

import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Supplier;
import java.util.stream.Stream;

import static org.eclipse.slm.aas.clients.conceptdescriptionrepository.ConceptDescriptionRepositoryOperation.*;

/**
 * Client for the AAS Concept Description Repository Service API (V3.0 - V3.2, profiles SSP-001 Full, SSP-002
 * Query and SSP-003 Signature).
 *
 * <p>Every operation first checks that the active profile supports it and throws
 * {@link OperationNotSupportedByProfileException} without sending a request otherwise. Identifiers passed to this
 * client are raw; Base64URL encoding is done internally. HTTP errors are mapped to subclasses of
 * {@link AasClientException}; a 404 for one concept description is a {@link ConceptDescriptionNotFoundException}.
 * Instances are thread-safe.
 *
 * <pre>{@code
 * var repository = ConceptDescriptionRepositoryClient.builder("http://localhost:8081").detectProfile().build();
 * repository.upsertConceptDescription(conceptDescription);
 * Optional<ConceptDescription> cd = repository.findConceptDescription("0173-1#02-AAA123#001");
 * }</pre>
 */
public class ConceptDescriptionRepositoryClient extends AbstractAasClient {

    private final ConceptDescriptionRepositoryApi api;
    private final SerializationApi serializationApi;

    ConceptDescriptionRepositoryClient(AasClientConfig config) {
        super(config, List.of(ConceptDescriptionRepositoryProfile.values()));
        this.api = AasFeignClientFactory.create(ConceptDescriptionRepositoryApi.class, config);
        this.serializationApi = AasFeignClientFactory.create(SerializationApi.class, config);
    }

    /**
     * Starts building a client.
     *
     * @param baseUrl base URL of the repository, including an optional path prefix such as
     *                {@code http://host:8081/api/v3.0}; the concept descriptions are at
     *                {@code {baseUrl}/concept-descriptions}
     * @return a new builder
     */
    public static Builder builder(String baseUrl) {
        return new Builder(baseUrl);
    }

    // --- One concept description ------------------------------------------------------------------

    /**
     * Returns a concept description. Requires SSP-001.
     *
     * @param conceptDescriptionId identifier of the concept description (not encoded)
     * @return the concept description
     * @throws ConceptDescriptionNotFoundException     if the repository has no concept description with this id
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on other HTTP or transport errors
     */
    public ConceptDescription getConceptDescription(String conceptDescriptionId) {
        var encoded = IdEncoder.encode(checkId(conceptDescriptionId));
        require(GET_CONCEPT_DESCRIPTION_BY_ID);
        return onConceptDescription(conceptDescriptionId, () -> api.getConceptDescriptionById(encoded));
    }

    /**
     * Like {@link #getConceptDescription(String)}, but returns empty on 404. Other errors are thrown.
     *
     * @param conceptDescriptionId identifier of the concept description (not encoded)
     * @return the concept description, or empty if the repository answered 404
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on HTTP errors other than 404, or transport errors
     */
    public Optional<ConceptDescription> findConceptDescription(String conceptDescriptionId) {
        try {
            return Optional.of(getConceptDescription(conceptDescriptionId));
        } catch (ConceptDescriptionNotFoundException e) {
            return Optional.empty();
        }
    }

    /**
     * Creates a concept description. Requires SSP-001.
     *
     * @param conceptDescription the concept description to create
     * @return the concept description as represented by the server
     * @throws ConflictException                       if a concept description with this id already exists
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on other HTTP or transport errors
     */
    public ConceptDescription postConceptDescription(ConceptDescription conceptDescription) {
        Objects.requireNonNull(conceptDescription, "conceptDescription");
        require(POST_CONCEPT_DESCRIPTION);
        return api.postConceptDescription(conceptDescription);
    }

    /**
     * Replaces the concept description with the id of {@code conceptDescription}. V3.1+ servers may create it if
     * missing; V3.0 servers (and BaSyx milestone-15) answer 404. Requires SSP-001.
     *
     * @param conceptDescription the new concept description; its id selects the one to replace
     * @throws ConceptDescriptionNotFoundException     on 404
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on other HTTP or transport errors
     */
    public void putConceptDescription(ConceptDescription conceptDescription) {
        var id = checkId(Objects.requireNonNull(conceptDescription, "conceptDescription").getId());
        require(PUT_CONCEPT_DESCRIPTION_BY_ID);
        onConceptDescription(id, () -> {
            api.putConceptDescriptionById(IdEncoder.encode(id), conceptDescription);
            return null;
        });
    }

    /**
     * Creates the concept description with POST, or replaces it with PUT if it already exists (409). Works with
     * V3.0 servers. Requires SSP-001; both operations are checked before the first request.
     *
     * <p>After a successful POST the result is the server's representation; after the PUT fallback it is the given
     * {@code conceptDescription} itself, because PUT answers 204 without a body.
     *
     * @param conceptDescription the concept description to create or replace
     * @return the server's representation (POST path) or {@code conceptDescription} (PUT path)
     * @throws ConceptDescriptionNotFoundException     if the PUT fallback answers 404, e.g. after a concurrent delete
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on other HTTP or transport errors
     */
    public ConceptDescription upsertConceptDescription(ConceptDescription conceptDescription) {
        checkId(Objects.requireNonNull(conceptDescription, "conceptDescription").getId());
        require(POST_CONCEPT_DESCRIPTION);
        require(PUT_CONCEPT_DESCRIPTION_BY_ID);
        try {
            return api.postConceptDescription(conceptDescription);
        } catch (ConflictException e) {
            putConceptDescription(conceptDescription);
            return conceptDescription;
        }
    }

    /**
     * Deletes a concept description. Requires SSP-001.
     *
     * @param conceptDescriptionId identifier of the concept description (not encoded)
     * @throws ConceptDescriptionNotFoundException     on 404
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on other HTTP or transport errors
     */
    public void deleteConceptDescription(String conceptDescriptionId) {
        var encoded = IdEncoder.encode(checkId(conceptDescriptionId));
        require(DELETE_CONCEPT_DESCRIPTION_BY_ID);
        onConceptDescription(conceptDescriptionId, () -> {
            api.deleteConceptDescriptionById(encoded);
            return null;
        });
    }

    // --- All concept descriptions -----------------------------------------------------------------

    /**
     * Returns one page of concept descriptions without filter. Requires SSP-001.
     *
     * @param pageRequest page size and cursor; use {@link PageRequest#unpaged()} for server defaults
     * @return the page, including the cursor of the next page if there is one
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on HTTP or transport errors
     */
    public Page<ConceptDescription> getAllConceptDescriptions(PageRequest pageRequest) {
        return getAllConceptDescriptions(ConceptDescriptionFilter.none(), pageRequest);
    }

    /**
     * Returns one page of the concept descriptions that match {@code filter}. Requires SSP-001.
     *
     * @param filter      idShort, {@code isCaseOf} and data specification; {@link ConceptDescriptionFilter#none()}
     *                    for all
     * @param pageRequest page size and cursor; use {@link PageRequest#unpaged()} for server defaults
     * @return the page, including the cursor of the next page if there is one
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on HTTP or transport errors
     */
    public Page<ConceptDescription> getAllConceptDescriptions(ConceptDescriptionFilter filter,
                                                              PageRequest pageRequest) {
        Objects.requireNonNull(filter, "filter");
        Objects.requireNonNull(pageRequest, "pageRequest");
        require(GET_ALL_CONCEPT_DESCRIPTIONS);
        return api.getAllConceptDescriptions(filter.idShort(), referenceParam(filter.isCaseOf()),
                referenceParam(filter.dataSpecificationRef()), pageRequest.limit(), pageRequest.cursor()).toPage();
    }

    /**
     * Lazily streams all concept descriptions using the server's default page size. Requires SSP-001.
     *
     * @return the stream of all concept descriptions
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      (from the terminal operation) on HTTP or transport errors
     */
    public Stream<ConceptDescription> streamAllConceptDescriptions() {
        return streamAllConceptDescriptions(ConceptDescriptionFilter.none());
    }

    /**
     * Lazily streams all concept descriptions, fetching {@code pageSize} per request. Requires SSP-001.
     *
     * @param pageSize number of concept descriptions requested per page
     * @return the stream of all concept descriptions
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      (from the terminal operation) on HTTP or transport errors
     */
    public Stream<ConceptDescription> streamAllConceptDescriptions(int pageSize) {
        return streamAllConceptDescriptions(ConceptDescriptionFilter.none(), pageSize);
    }

    /**
     * Lazily streams all concept descriptions that match {@code filter}, using the server's default page size.
     * Requires SSP-001.
     *
     * @param filter idShort, {@code isCaseOf} and data specification
     * @return the stream of matching concept descriptions
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      (from the terminal operation) on HTTP or transport errors
     */
    public Stream<ConceptDescription> streamAllConceptDescriptions(ConceptDescriptionFilter filter) {
        Objects.requireNonNull(filter, "filter");
        require(GET_ALL_CONCEPT_DESCRIPTIONS);
        return Pages.streamAll(PageRequest.unpaged(), page -> getAllConceptDescriptions(filter, page));
    }

    /**
     * Lazily streams all concept descriptions that match {@code filter}, fetching {@code pageSize} per request.
     * Requires SSP-001.
     *
     * @param filter   idShort, {@code isCaseOf} and data specification
     * @param pageSize number of concept descriptions requested per page
     * @return the stream of matching concept descriptions
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      (from the terminal operation) on HTTP or transport errors
     */
    public Stream<ConceptDescription> streamAllConceptDescriptions(ConceptDescriptionFilter filter, int pageSize) {
        Objects.requireNonNull(filter, "filter");
        require(GET_ALL_CONCEPT_DESCRIPTIONS);
        return Pages.streamAll(PageRequest.of(pageSize), page -> getAllConceptDescriptions(filter, page));
    }

    // --- Recent changes (SSP-001, V3.2) -----------------------------------------------------------

    /**
     * Returns one page of recently changed concept descriptions ({@code GET /concept-descriptions/$recent-changes}).
     * Requires SSP-001, V3.2+.
     *
     * @param filter      time bounds; {@link ConceptDescriptionRecentChangesFilter#none()} for all
     * @param pageRequest page size and cursor; use {@link PageRequest#unpaged()} for server defaults
     * @return the page, including the cursor of the next page if there is one
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on HTTP or transport errors
     */
    public Page<ConceptDescriptionRecentChange> getRecentlyChangedConceptDescriptions(
            ConceptDescriptionRecentChangesFilter filter, PageRequest pageRequest) {
        Objects.requireNonNull(filter, "filter");
        Objects.requireNonNull(pageRequest, "pageRequest");
        require(GET_ALL_CONCEPT_DESCRIPTION_RECENT_CHANGES);
        return api.getAllConceptDescriptionRecentChanges(instantParam(filter.createdFrom()),
                instantParam(filter.updatedFrom()), pageRequest.limit(), pageRequest.cursor()).toPage();
    }

    /**
     * Lazily streams all recently changed concept descriptions that match {@code filter}, fetching {@code pageSize}
     * per request. Requires SSP-001, V3.2+.
     *
     * @param filter   time bounds
     * @param pageSize number of entries requested per page
     * @return the stream of changes
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      (from the terminal operation) on HTTP or transport errors
     */
    public Stream<ConceptDescriptionRecentChange> streamAllRecentlyChangedConceptDescriptions(
            ConceptDescriptionRecentChangesFilter filter, int pageSize) {
        Objects.requireNonNull(filter, "filter");
        require(GET_ALL_CONCEPT_DESCRIPTION_RECENT_CHANGES);
        return Pages.streamAll(PageRequest.of(pageSize), page -> getRecentlyChangedConceptDescriptions(filter, page));
    }

    // --- Query (SSP-002, V3.1+) -------------------------------------------------------------------

    /**
     * Queries concept descriptions with an AAS query. Requires SSP-002, V3.1+.
     *
     * @param query       the query to run
     * @param pageRequest page size and cursor; use {@link PageRequest#unpaged()} for server defaults
     * @return one page of results, which may contain concept descriptions or only identifiers
     *         ({@code $select: "id"})
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on HTTP or transport errors
     */
    public QueryPage<ConceptDescription> queryConceptDescriptions(AasQuery query, PageRequest pageRequest) {
        Objects.requireNonNull(query, "query");
        Objects.requireNonNull(pageRequest, "pageRequest");
        require(QUERY_CONCEPT_DESCRIPTIONS);
        return api.queryConceptDescriptions(pageRequest.limit(), pageRequest.cursor(), query)
                .toQueryPage(ConceptDescription.class);
    }

    // --- Signature (SSP-003, V3.2) ----------------------------------------------------------------

    /**
     * Returns the concept description as a signed JSON Web Signature in compact serialization
     * ({@code GET /concept-descriptions/{id}/$signed}). The client does not verify the signature. Requires SSP-003,
     * V3.2+.
     *
     * <p>A 404 is thrown as a plain {@link NotFoundException}, not as {@link ConceptDescriptionNotFoundException}:
     * it may mean that the concept description does not exist, but also that the server does not implement this
     * endpoint (BaSyx milestone-15 answers 404 for every {@code $signed} request).
     *
     * @param conceptDescriptionId identifier of the concept description (not encoded)
     * @return the JWS as sent by the server
     * @throws NotFoundException                       on 404 (see above)
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on other HTTP or transport errors
     */
    public String getSignedConceptDescription(String conceptDescriptionId) {
        var encoded = IdEncoder.encode(checkId(conceptDescriptionId));
        require(GET_CONCEPT_DESCRIPTION_BY_ID_SIGNED);
        return api.getConceptDescriptionByIdSigned(encoded);
    }

    // --- Serialization ----------------------------------------------------------------------------

    /**
     * Generates a serialization ({@code GET /serialization}) of the given shells and submodels. Requires SSP-001.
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

    private static String referenceParam(Reference reference) {
        return reference == null ? null : IdEncoder.encodeReference(reference);
    }

    private static String instantParam(Instant instant) {
        return instant == null ? null : instant.toString();
    }

    private static String checkId(String id) {
        Objects.requireNonNull(id, "conceptDescriptionId");
        if (id.isBlank()) {
            throw new IllegalArgumentException("conceptDescriptionId must not be blank");
        }
        return id;
    }

    private static <T> T onConceptDescription(String conceptDescriptionId, Supplier<T> call) {
        try {
            return call.get();
        } catch (ConceptDescriptionNotFoundException e) {
            throw e;
        } catch (NotFoundException e) {
            throw new ConceptDescriptionNotFoundException(conceptDescriptionId, e);
        }
    }

    // --- Builder ----------------------------------------------------------------------------------

    /**
     * Builder for {@link ConceptDescriptionRepositoryClient}. Configure the profile, API version, authentication and
     * HTTP options through the inherited methods, then call {@link #build()}.
     */
    public static final class Builder extends AbstractAasClientBuilder<ConceptDescriptionRepositoryProfile, Builder,
            ConceptDescriptionRepositoryClient> {

        private Builder(String baseUrl) {
            super(baseUrl);
        }

        @Override
        protected Builder self() {
            return this;
        }

        /** Creates the client; with {@code detectProfile()} configured, this queries {@code /description}. */
        @Override
        public ConceptDescriptionRepositoryClient build() {
            return new ConceptDescriptionRepositoryClient(config());
        }
    }
}
```

- [ ] **Step 5: Run the test to verify it passes**

Run: `mvn -pl aas.clients.concept-description-repository -am test -Dtest='ConceptDescriptionRepositoryClientRequestTest' -Dsurefire.failIfNoSpecifiedTests=false -Dgpg.skip=true 2>&1 | grep -E 'Tests run:|FAIL|ERROR|BUILD' | tail -15`
Expected: 13 tests pass; `BUILD SUCCESS`.

- [ ] **Step 6: Commit**

```bash
git add aas.clients.concept-description-repository/src/main/java/org/eclipse/slm/aas/clients/conceptdescriptionrepository/ConceptDescriptionRepositoryClient.java \
        aas.clients.concept-description-repository/src/test/java/org/eclipse/slm/aas/clients/conceptdescriptionrepository/ConceptDescriptions.java \
        aas.clients.concept-description-repository/src/test/java/org/eclipse/slm/aas/clients/conceptdescriptionrepository/ConceptDescriptionRepositoryClientRequestTest.java
git commit -m "feat(clients-cd-repository): Add ConceptDescriptionRepositoryClient"
```

---

### Task 7: Pin query, recent changes and signature requests

**Files:**
- Test: `aas.clients.concept-description-repository/src/test/java/org/eclipse/slm/aas/clients/conceptdescriptionrepository/ConceptDescriptionRepositoryClientQueryTest.java`

- [ ] **Step 1: Write the test**

Create `aas.clients.concept-description-repository/src/test/java/org/eclipse/slm/aas/clients/conceptdescriptionrepository/ConceptDescriptionRepositoryClientQueryTest.java`:

```java
package org.eclipse.slm.aas.clients.conceptdescriptionrepository;

import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import org.eclipse.digitaltwin.aas4j.v3.model.ConceptDescription;
import org.eclipse.slm.aas.clients.core.error.NotFoundException;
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
import static org.eclipse.slm.aas.clients.conceptdescriptionrepository.ConceptDescriptions.*;

/** Query (V3.1), recent changes and signature (V3.2): WireMock only, BaSyx milestone-15 lacks them. */
class ConceptDescriptionRepositoryClientQueryTest {

    @RegisterExtension
    static WireMockExtension wm = WireMockExtension.newInstance().options(wireMockConfig().dynamicPort()).build();

    private static final String QUERY_JSON =
            "{\"$condition\":{\"$eq\":[{\"$field\":\"$cd#idShort\"},{\"$strVal\":\"Temperature\"}]}}";
    private static final String RECENT_PATH = "/concept-descriptions/$recent-changes";

    private ConceptDescriptionRepositoryClient client;

    @BeforeEach
    void setUp() {
        client = ConceptDescriptionRepositoryClient.builder(wm.baseUrl()).build();
    }

    @Test
    void queryPostsQueryAndPagingAndDecodesBothResultForms() {
        wm.stubFor(post(urlPathEqualTo("/query/concept-descriptions")).willReturn(okJson("""
                {"paging_metadata":{"cursor":"n1","resultType":"ConceptDescription"},"result":[%s,"urn:x:cd:2"]}"""
                .formatted(conceptDescriptionJson(CD_ID, "Temperature")))));

        var page = client.queryConceptDescriptions(AasQuery.parse(QUERY_JSON), PageRequest.of(10));

        assertThat(page.items()).extracting(ConceptDescription::getId).containsExactly(CD_ID);
        assertThat(page.identifiers()).containsExactly(CD_ID_2);
        assertThat(page.nextCursor()).contains("n1");
        wm.verify(postRequestedFor(urlEqualTo("/query/concept-descriptions?limit=10"))
                .withHeader("Content-Type", containing("application/json"))
                .withRequestBody(equalToJson(QUERY_JSON)));
    }

    @Test
    void recentChangesSendTimeBoundsAndDecodeEntries() {
        wm.stubFor(get(urlPathEqualTo(RECENT_PATH)).willReturn(okJson(page("n1", """
                {"type":"Updated","id":"urn:x:cd:1","createdAt":"2026-12-01T00:00:00Z",
                 "updatedAt":"2026-12-02T10:15:30Z"}"""))));
        var filter = ConceptDescriptionRecentChangesFilter.none()
                .withCreatedFrom(Instant.parse("2026-12-01T00:00:00Z"))
                .withUpdatedFrom(Instant.parse("2026-12-02T10:15:30Z"));

        var page = client.getRecentlyChangedConceptDescriptions(filter, new PageRequest(5, "c0"));

        var change = page.items().get(0);
        assertThat(change.id()).isEqualTo(CD_ID);
        assertThat(change.type()).isEqualTo("Updated");
        assertThat(Instant.parse(change.updatedAt())).isEqualTo(Instant.parse("2026-12-02T10:15:30Z"));
        assertThat(page.nextCursor()).contains("n1");
        wm.verify(getRequestedFor(urlEqualTo(RECENT_PATH
                + "?createdFrom=2026-12-01T00%3A00%3A00Z&updatedFrom=2026-12-02T10%3A15%3A30Z&limit=5&cursor=c0")));
    }

    @Test
    void recentChangesAlsoReadFullConceptDescriptionsAsEntries() {
        // the V3.2 spec declares the response as a ConceptDescription; entries with all its members are accepted
        wm.stubFor(get(urlPathEqualTo(RECENT_PATH)).willReturn(okJson(page(null,
                conceptDescriptionJson(CD_ID, "Temperature")))));

        var page = client.getRecentlyChangedConceptDescriptions(ConceptDescriptionRecentChangesFilter.none(),
                PageRequest.unpaged());

        assertThat(page.items()).singleElement().satisfies(change -> {
            assertThat(change.id()).isEqualTo(CD_ID);
            assertThat(change.type()).isNull();
        });
        wm.verify(getRequestedFor(urlEqualTo(RECENT_PATH)));
    }

    @Test
    void streamAllRecentChangesFollowsCursor() {
        wm.stubFor(get(urlPathEqualTo(RECENT_PATH)).withQueryParam("cursor", absent())
                .willReturn(okJson(page("c1", "{\"type\":\"Created\",\"id\":\"urn:x:cd:1\"}"))));
        wm.stubFor(get(urlPathEqualTo(RECENT_PATH)).withQueryParam("cursor", equalTo("c1"))
                .willReturn(okJson(page(null, "{\"type\":\"Deleted\",\"id\":\"urn:x:cd:2\"}"))));

        assertThat(client.streamAllRecentlyChangedConceptDescriptions(ConceptDescriptionRecentChangesFilter.none(), 1)
                .map(ConceptDescriptionRecentChange::id)).containsExactly(CD_ID, CD_ID_2);
    }

    @Test
    void signedConceptDescriptionIsTheJwsText() {
        var path = "/concept-descriptions/" + CD_ID_B64 + "/$signed";
        wm.stubFor(get(path).willReturn(aResponse().withStatus(200).withHeader("Content-Type", "text/plain")
                .withBody("eyJhbGciOiJFUzI1NiJ9.eyJpZCI6InVybjp4In0.c2ln")));

        assertThat(client.getSignedConceptDescription(CD_ID))
                .isEqualTo("eyJhbGciOiJFUzI1NiJ9.eyJpZCI6InVybjp4In0.c2ln");
        wm.verify(getRequestedFor(urlEqualTo(path)).withHeader("Accept", equalTo("text/plain")));
    }

    @Test
    void notFoundOnTheSignedEndpointStaysPlainNotFound() {
        // 404 may mean "endpoint not supported" (e.g. BaSyx milestone-15), not necessarily "no such concept"
        wm.stubFor(get(urlPathMatching("/concept-descriptions/.*/\\$signed")).willReturn(aResponse().withStatus(404)));

        assertThatThrownBy(() -> client.getSignedConceptDescription(CD_ID))
                .isInstanceOf(NotFoundException.class).isNotInstanceOf(ConceptDescriptionNotFoundException.class);
    }
}
```

- [ ] **Step 2: Run the test**

Run: `mvn -pl aas.clients.concept-description-repository -am test -Dtest='ConceptDescriptionRepositoryClientQueryTest' -Dsurefire.failIfNoSpecifiedTests=false -Dgpg.skip=true 2>&1 | grep -E 'Tests run:|FAIL|ERROR|BUILD' | tail -15`
Expected: 6 tests pass; `BUILD SUCCESS`.

- [ ] **Step 3: Commit**

```bash
git add aas.clients.concept-description-repository/src/test/java/org/eclipse/slm/aas/clients/conceptdescriptionrepository/ConceptDescriptionRepositoryClientQueryTest.java
git commit -m "test(clients-cd-repository): Pin query, recent changes and signature requests"
```

---

### Task 8: Pin profile enforcement and detection (including the BaSyx name)

**Files:**
- Test: `aas.clients.concept-description-repository/src/test/java/org/eclipse/slm/aas/clients/conceptdescriptionrepository/ConceptDescriptionRepositoryClientProfileTest.java`

- [ ] **Step 1: Write the test**

Create `aas.clients.concept-description-repository/src/test/java/org/eclipse/slm/aas/clients/conceptdescriptionrepository/ConceptDescriptionRepositoryClientProfileTest.java`:

```java
package org.eclipse.slm.aas.clients.conceptdescriptionrepository;

import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import org.eclipse.slm.aas.clients.core.paging.PageRequest;
import org.eclipse.slm.aas.clients.core.profile.DetectionFallback;
import org.eclipse.slm.aas.clients.core.profile.OperationNotSupportedByProfileException;
import org.eclipse.slm.aas.clients.core.profile.ProfileDetectionException;
import org.eclipse.slm.aas.clients.core.query.AasQuery;
import org.eclipse.slm.aas.clients.core.version.ApiVersion;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import static com.github.tomakehurst.wiremock.client.WireMock.*;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.eclipse.slm.aas.clients.conceptdescriptionrepository.ConceptDescriptions.*;

class ConceptDescriptionRepositoryClientProfileTest {

    @RegisterExtension
    static WireMockExtension wm = WireMockExtension.newInstance().options(wireMockConfig().dynamicPort()).build();

    @Test
    void queryProfileRejectsEverythingElseBeforeSending() {
        var client = ConceptDescriptionRepositoryClient.builder(wm.baseUrl())
                .profile(ConceptDescriptionRepositoryProfile.SSP_002_V3_1).build();

        assertThatThrownBy(() -> client.getConceptDescription(CD_ID))
                .isInstanceOf(OperationNotSupportedByProfileException.class)
                .hasMessageContaining("ConceptDescriptionRepositoryServiceSpecification/SSP-002");
        assertThatThrownBy(() -> client.findConceptDescription(CD_ID))
                .isInstanceOf(OperationNotSupportedByProfileException.class);
        assertThatThrownBy(() -> client.upsertConceptDescription(conceptDescription(CD_ID, "a")))
                .isInstanceOf(OperationNotSupportedByProfileException.class);
        assertThatThrownBy(() -> client.streamAllConceptDescriptions())
                .isInstanceOf(OperationNotSupportedByProfileException.class);
        assertThat(client.supports(ConceptDescriptionRepositoryOperation.QUERY_CONCEPT_DESCRIPTIONS)).isTrue();
        wm.verify(0, anyRequestedFor(anyUrl()));
    }

    @Test
    void fullProfileOfV31HasNoQueryAndNoSignature() {
        var client = ConceptDescriptionRepositoryClient.builder(wm.baseUrl())
                .profile(ConceptDescriptionRepositoryProfile.SSP_001_V3_1).build();

        assertThatThrownBy(() -> client.queryConceptDescriptions(AasQuery.parse("{\"$condition\":true}"),
                PageRequest.unpaged())).isInstanceOf(OperationNotSupportedByProfileException.class);
        assertThatThrownBy(() -> client.getSignedConceptDescription(CD_ID))
                .isInstanceOf(OperationNotSupportedByProfileException.class);
        assertThatThrownBy(() -> client.getRecentlyChangedConceptDescriptions(
                ConceptDescriptionRecentChangesFilter.none(), PageRequest.unpaged()))
                .isInstanceOf(OperationNotSupportedByProfileException.class);
        wm.verify(0, anyRequestedFor(anyUrl()));
    }

    @Test
    void versionGatesRecentChangesSignatureAndQuery() {
        var v30 = ConceptDescriptionRepositoryClient.builder(wm.baseUrl()).apiVersion(ApiVersion.V3_0).build();

        assertThatThrownBy(() -> v30.queryConceptDescriptions(AasQuery.parse("{\"$condition\":true}"),
                PageRequest.unpaged())).isInstanceOf(OperationNotSupportedByProfileException.class)
                .hasMessageContaining("requires V3.1");
        assertThatThrownBy(() -> v30.getSignedConceptDescription(CD_ID))
                .isInstanceOf(OperationNotSupportedByProfileException.class).hasMessageContaining("requires V3.2");
        assertThat(v30.supports(ConceptDescriptionRepositoryOperation.POST_CONCEPT_DESCRIPTION)).isTrue();
        wm.verify(0, anyRequestedFor(anyUrl()));
    }

    @Test
    void detectsTheBasyxSpecificationName() {
        // what BaSyx milestone-15 (conceptdescription-repository and aas-environment) reports
        wm.stubFor(get("/description").willReturn(okJson("""
                {"profiles":[
                 "https://admin-shell.io/aas/API/3/0/SubmodelRepositoryServiceSpecification/SSP-001",
                 "https://admin-shell.io/aas/API/3/0/ConceptDescriptionServiceSpecification/SSP-001",
                 "https://basyx.org/aas/API/3/0/BaSyxServiceSpecification/SSP-001"]}""")));

        var client = ConceptDescriptionRepositoryClient.builder(wm.baseUrl())
                .detectProfile(DetectionFallback.FAIL).build();

        assertThat(client.apiVersion()).isEqualTo(ApiVersion.V3_0);
        assertThat(client.activeProfiles().profiles()).containsExactly(ConceptDescriptionRepositoryProfile.SSP_001_V3_0);
        wm.verify(1, getRequestedFor(urlEqualTo("/description")));
    }

    @Test
    void detectsTheSpecificationProfilesOfTheHighestVersion() {
        wm.stubFor(get("/description").willReturn(okJson("""
                {"profiles":[
                 "https://admin-shell.io/aas/API/3/1/ConceptDescriptionRepositoryServiceSpecification/SSP-001",
                 "https://admin-shell.io/aas/API/3/2/ConceptDescriptionRepositoryServiceSpecification/SSP-001",
                 "https://admin-shell.io/aas/API/3/2/ConceptDescriptionRepositoryServiceSpecification/SSP-002",
                 "https://admin-shell.io/aas/API/3/2/ConceptDescriptionRepositoryServiceSpecification/SSP-003"]}""")));

        var client = ConceptDescriptionRepositoryClient.builder(wm.baseUrl()).detectProfile().build();

        assertThat(client.apiVersion()).isEqualTo(ApiVersion.V3_2);
        assertThat(client.activeProfiles().profiles()).containsExactly(ConceptDescriptionRepositoryProfile.SSP_001_V3_2,
                ConceptDescriptionRepositoryProfile.SSP_002_V3_2, ConceptDescriptionRepositoryProfile.SSP_003_V3_2);
        assertThat(client.supports(ConceptDescriptionRepositoryOperation.GET_CONCEPT_DESCRIPTION_BY_ID_SIGNED)).isTrue();
    }

    @Test
    void detectionFailsWhenNoConceptDescriptionProfileIsReported() {
        wm.stubFor(get("/description").willReturn(okJson("""
                {"profiles":["https://admin-shell.io/aas/API/3/0/SubmodelRepositoryServiceSpecification/SSP-001"]}""")));

        assertThatThrownBy(() -> ConceptDescriptionRepositoryClient.builder(wm.baseUrl())
                .detectProfile(DetectionFallback.FAIL).build()).isInstanceOf(ProfileDetectionException.class);
        assertThat(ConceptDescriptionRepositoryClient.builder(wm.baseUrl()).detectProfile().build()
                .activeProfiles().isUnrestricted()).isTrue();
    }
}
```

- [ ] **Step 2: Run the test**

Run: `mvn -pl aas.clients.concept-description-repository -am test -Dtest='ConceptDescriptionRepositoryClientProfileTest' -Dsurefire.failIfNoSpecifiedTests=false -Dgpg.skip=true 2>&1 | grep -E 'Tests run:|FAIL|ERROR|BUILD' | tail -15`
Expected: 6 tests pass; `BUILD SUCCESS`.

- [ ] **Step 3: Commit**

```bash
git add aas.clients.concept-description-repository/src/test/java/org/eclipse/slm/aas/clients/conceptdescriptionrepository/ConceptDescriptionRepositoryClientProfileTest.java
git commit -m "test(clients-cd-repository): Pin profile enforcement and detection"
```

---

### Task 9: Spring factory `ConceptDescriptionRepositoryClientFactory`

**Files:**
- Create: `aas.clients.concept-description-repository/src/main/java/org/eclipse/slm/aas/clients/conceptdescriptionrepository/ConceptDescriptionRepositoryClientFactory.java`
- Test: `aas.clients.concept-description-repository/src/test/java/org/eclipse/slm/aas/clients/conceptdescriptionrepository/ConceptDescriptionRepositoryClientFactoryTest.java`
- Test: `aas.clients.concept-description-repository/src/test/java/org/eclipse/slm/aas/clients/conceptdescriptionrepository/ConceptDescriptionRepositoryClientFactorySpringTest.java`

- [ ] **Step 1: Write the failing tests**

Create `aas.clients.concept-description-repository/src/test/java/org/eclipse/slm/aas/clients/conceptdescriptionrepository/ConceptDescriptionRepositoryClientFactoryTest.java`:

```java
package org.eclipse.slm.aas.clients.conceptdescriptionrepository;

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

class ConceptDescriptionRepositoryClientFactoryTest {

    @Test
    void usesConfiguredUrlWithoutDiscovery() {
        var factory = new ConceptDescriptionRepositoryClientFactory("http://configured:8081", (DiscoveryClient) null);

        var client = factory.getClient();

        assertThat(client.baseUrl()).isEqualTo("http://configured:8081");
        assertThat(client.config().auth()).isNull();
    }

    @Test
    void usesDiscoveredInstanceWithPathAndAuth() {
        var discovery = mock(DiscoveryClient.class);
        when(discovery.getInstances(ConceptDescriptionRepositoryClientFactory.DISCOVERY_SERVICE_ID))
                .thenReturn(List.<ServiceInstance>of(new DefaultServiceInstance("i1", "concept-description-repository",
                        "cds", 8081, false, Map.of("path", "api/v3.0"))));
        var auth = new BearerTokenAuthRequestInterceptor("x");

        var client = new ConceptDescriptionRepositoryClientFactory("http://configured", discovery).getClient(auth);

        assertThat(ConceptDescriptionRepositoryClientFactory.DISCOVERY_SERVICE_ID)
                .isEqualTo("concept-description-repository");
        assertThat(client.baseUrl()).isEqualTo("http://cds:8081/api/v3.0");
        assertThat(client.config().auth()).isSameAs(auth);
    }

    @Test
    void builderAllowsFurtherConfiguration() {
        var client = new ConceptDescriptionRepositoryClientFactory("http://configured", (DiscoveryClient) null)
                .clientBuilder()
                .profile(ConceptDescriptionRepositoryProfile.SSP_002_V3_2)
                .build();

        assertThat(client.activeProfiles().profiles()).containsExactly(ConceptDescriptionRepositoryProfile.SSP_002_V3_2);
    }
}
```

Create `aas.clients.concept-description-repository/src/test/java/org/eclipse/slm/aas/clients/conceptdescriptionrepository/ConceptDescriptionRepositoryClientFactorySpringTest.java`:

```java
package org.eclipse.slm.aas.clients.conceptdescriptionrepository;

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
class ConceptDescriptionRepositoryClientFactorySpringTest {

    @Test
    void factoryBeanUsesTheUrlPropertyOfTheOldClient() {
        try (var context = new AnnotationConfigApplicationContext()) {
            context.getEnvironment().getPropertySources().addFirst(new MapPropertySource("test",
                    Map.of("aas.concept-descriptions-repository.url", "http://configured-cds:8081/api/v3.0")));
            context.register(ConceptDescriptionRepositoryClientFactory.class);
            context.refresh();

            assertThat(context.getBeanProvider(DiscoveryClient.class).getIfAvailable()).isNull();
            var client = context.getBean(ConceptDescriptionRepositoryClientFactory.class).getClient();

            assertThat(client.baseUrl()).isEqualTo("http://configured-cds:8081/api/v3.0");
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
                return ConceptDescriptionRepositoryClientFactory.DISCOVERY_SERVICE_ID.equals(serviceId)
                        ? List.of(new DefaultServiceInstance("i1", serviceId, "cds.example", 1234, false,
                                Map.of("path", "/api")))
                        : List.of();
            }

            @Override
            public List<String> getServices() {
                return List.of(ConceptDescriptionRepositoryClientFactory.DISCOVERY_SERVICE_ID);
            }
        };
        try (var context = new AnnotationConfigApplicationContext()) {
            context.registerBean(DiscoveryClient.class, () -> stub);
            context.register(ConceptDescriptionRepositoryClientFactory.class);
            context.refresh();

            var client = context.getBean(ConceptDescriptionRepositoryClientFactory.class).getClient();

            assertThat(client.baseUrl()).isEqualTo("http://cds.example:1234/api");
        }
    }
}
```

- [ ] **Step 2: Run the tests to verify they fail**

Run: `mvn -pl aas.clients.concept-description-repository -am test -Dtest='ConceptDescriptionRepositoryClientFactory*' -Dsurefire.failIfNoSpecifiedTests=false -Dgpg.skip=true 2>&1 | grep -E 'Tests run:|FAIL|ERROR|BUILD' | tail -15`
Expected: `COMPILATION ERROR` — `cannot find symbol … ConceptDescriptionRepositoryClientFactory`.

- [ ] **Step 3: Create the factory**

Create `aas.clients.concept-description-repository/src/main/java/org/eclipse/slm/aas/clients/conceptdescriptionrepository/ConceptDescriptionRepositoryClientFactory.java`:

```java
package org.eclipse.slm.aas.clients.conceptdescriptionrepository;

import org.eclipse.slm.aas.clients.core.auth.AuthRequestInterceptor;
import org.eclipse.slm.aas.clients.core.spring.ServiceUrlResolver;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.cloud.client.discovery.DiscoveryClient;
import org.springframework.stereotype.Component;

/**
 * Spring entry point. The URL comes from the discovery service {@code concept-description-repository}
 * (optional metadata {@code path}) or the property {@code aas.concept-descriptions-repository.url}, the key of the
 * old {@code aas.clients} module (note the plural "descriptions").
 *
 * <p>The old {@code aas.clients} module had no factory: its {@code ConceptDescriptionRepositoryClient} was itself
 * the Spring component. The new client is created by this factory instead.
 */
@Component
public class ConceptDescriptionRepositoryClientFactory {

    public static final String DISCOVERY_SERVICE_ID = "concept-description-repository";

    private final String configuredUrl;
    private final DiscoveryClient discoveryClient;

    @Autowired
    public ConceptDescriptionRepositoryClientFactory(
            @Value("${aas.concept-descriptions-repository.url:}") String configuredUrl,
            ObjectProvider<DiscoveryClient> discoveryClient) {
        this(configuredUrl, discoveryClient.getIfAvailable());
    }

    public ConceptDescriptionRepositoryClientFactory(String configuredUrl, DiscoveryClient discoveryClient) {
        this.configuredUrl = configuredUrl;
        this.discoveryClient = discoveryClient;
    }

    public ConceptDescriptionRepositoryClient getClient() {
        return clientBuilder().build();
    }

    public ConceptDescriptionRepositoryClient getClient(AuthRequestInterceptor auth) {
        return clientBuilder().auth(auth).build();
    }

    /** Builder with the resolved URL, for profile, timeout or version settings. */
    public ConceptDescriptionRepositoryClient.Builder clientBuilder() {
        return ConceptDescriptionRepositoryClient.builder(
                ServiceUrlResolver.resolve(configuredUrl, discoveryClient, DISCOVERY_SERVICE_ID));
    }
}
```

- [ ] **Step 4: Run the tests to verify they pass**

Run: `mvn -pl aas.clients.concept-description-repository -am test -Dtest='ConceptDescriptionRepositoryClientFactory*' -Dsurefire.failIfNoSpecifiedTests=false -Dgpg.skip=true 2>&1 | grep -E 'Tests run:|FAIL|ERROR|BUILD' | tail -15`
Expected: 5 tests pass (3 + 2); `BUILD SUCCESS`.

- [ ] **Step 5: Commit**

```bash
git add aas.clients.concept-description-repository/src/main/java/org/eclipse/slm/aas/clients/conceptdescriptionrepository/ConceptDescriptionRepositoryClientFactory.java \
        aas.clients.concept-description-repository/src/test/java/org/eclipse/slm/aas/clients/conceptdescriptionrepository/ConceptDescriptionRepositoryClientFactoryTest.java \
        aas.clients.concept-description-repository/src/test/java/org/eclipse/slm/aas/clients/conceptdescriptionrepository/ConceptDescriptionRepositoryClientFactorySpringTest.java
git commit -m "feat(clients-cd-repository): Add Spring factory"
```

---

### Task 10: Concept description integration test against the BaSyx AAS environment

**Files:**
- Test: `aas.clients.concept-description-repository/src/test/java/org/eclipse/slm/aas/clients/conceptdescriptionrepository/ConceptDescriptionRepositoryClientIntegrationTest.java`

Needs Docker; the image `eclipsebasyx/aas-environment:2.0.0-milestone-15` is pulled on first use. Each test uses ids with a random prefix, so the tests share one container.

- [ ] **Step 1: Write the test**

Create `aas.clients.concept-description-repository/src/test/java/org/eclipse/slm/aas/clients/conceptdescriptionrepository/ConceptDescriptionRepositoryClientIntegrationTest.java`:

```java
package org.eclipse.slm.aas.clients.conceptdescriptionrepository;

import org.eclipse.digitaltwin.aas4j.v3.model.ConceptDescription;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultDataSpecificationIec61360;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultEmbeddedDataSpecification;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultLangStringPreferredNameTypeIec61360;
import org.eclipse.slm.aas.clients.core.error.AasClientException;
import org.eclipse.slm.aas.clients.core.error.BadRequestException;
import org.eclipse.slm.aas.clients.core.error.ConflictException;
import org.eclipse.slm.aas.clients.core.error.NotFoundException;
import org.eclipse.slm.aas.clients.core.paging.PageRequest;
import org.eclipse.slm.aas.clients.core.profile.DetectionFallback;
import org.eclipse.slm.aas.clients.core.query.AasQuery;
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
import static org.eclipse.slm.aas.clients.conceptdescriptionrepository.ConceptDescriptions.IEC61360;
import static org.eclipse.slm.aas.clients.conceptdescriptionrepository.ConceptDescriptions.globalReference;

/**
 * Concept Description Repository API of the BaSyx AAS environment (milestone-15), which reports it as
 * {@code ConceptDescriptionServiceSpecification/SSP-001}. Query, recent changes and signature are not implemented by
 * milestone-15 and are covered by the WireMock tests; {@code /serialization} of the environment needs shells and is
 * covered by the WireMock tests as well.
 */
@Testcontainers
class ConceptDescriptionRepositoryClientIntegrationTest {

    @Container
    static final AasEnvironmentTestContainer ENVIRONMENT = AasEnvironmentTestContainer.builder().build();

    private String prefix;
    private ConceptDescriptionRepositoryClient client;

    @BeforeEach
    void setUp() {
        prefix = "urn:it:" + UUID.randomUUID() + ":";
        client = ConceptDescriptionRepositoryClient.builder(ENVIRONMENT.getExternalUrl())
                .detectProfile(DetectionFallback.FAIL)
                .build();
    }

    /** A concept description with a unique {@code isCaseOf} and an IEC 61360 data specification. */
    private ConceptDescription conceptDescription(String name) {
        var cd = ConceptDescriptions.conceptDescription(prefix + name, name);
        cd.setIsCaseOf(List.of(globalReference(prefix + "case:" + name)));
        cd.setEmbeddedDataSpecifications(List.of(new DefaultEmbeddedDataSpecification.Builder()
                .dataSpecification(globalReference(IEC61360))
                .dataSpecificationContent(new DefaultDataSpecificationIec61360.Builder()
                        .preferredName(new DefaultLangStringPreferredNameTypeIec61360.Builder()
                                .language("en").text(name).build())
                        .build())
                .build()));
        return cd;
    }

    @Test
    void detectsTheRepositoryProfileUnderTheBasyxName() {
        assertThat(client.apiVersion()).isEqualTo(ApiVersion.V3_0);
        assertThat(client.activeProfiles().profiles()).containsExactly(ConceptDescriptionRepositoryProfile.SSP_001_V3_0);
    }

    @Test
    void createsReadsReplacesAndDeletesConceptDescriptions() {
        var created = client.postConceptDescription(conceptDescription("A"));
        assertThatThrownBy(() -> client.postConceptDescription(conceptDescription("A")))
                .isInstanceOf(ConflictException.class);

        var renamed = conceptDescription("A");
        renamed.setIdShort("Renamed");
        client.putConceptDescription(renamed);
        client.upsertConceptDescription(renamed);
        // milestone-15 does not create on PUT
        assertThatThrownBy(() -> client.putConceptDescription(conceptDescription("Missing")))
                .isInstanceOfSatisfying(ConceptDescriptionNotFoundException.class,
                        e -> assertThat(e.getConceptDescriptionId()).isEqualTo(prefix + "Missing"));

        assertThat(created.getId()).isEqualTo(prefix + "A");
        assertThat(client.getConceptDescription(prefix + "A").getIdShort()).isEqualTo("Renamed");
        client.deleteConceptDescription(prefix + "A");
        assertThat(client.findConceptDescription(prefix + "A")).isEmpty();
        assertThatThrownBy(() -> client.deleteConceptDescription(prefix + "A"))
                .isInstanceOf(ConceptDescriptionNotFoundException.class);
    }

    @Test
    void filtersByIdShortIsCaseOfAndDataSpecification() {
        client.postConceptDescription(conceptDescription("A"));
        client.postConceptDescription(conceptDescription("B"));

        var byCase = client.getAllConceptDescriptions(
                ConceptDescriptionFilter.none().withIsCaseOf(globalReference(prefix + "case:B")), PageRequest.unpaged());
        var byIdShort = client.streamAllConceptDescriptions(ConceptDescriptionFilter.none().withIdShort("A"))
                .map(ConceptDescription::getId);
        var byDataSpecification = client.streamAllConceptDescriptions(
                ConceptDescriptionFilter.none().withDataSpecificationRef(globalReference(IEC61360)))
                .map(ConceptDescription::getId);

        assertThat(byCase.items()).extracting(ConceptDescription::getId).containsExactly(prefix + "B");
        assertThat(byIdShort).contains(prefix + "A").doesNotContain(prefix + "B");
        assertThat(byDataSpecification).contains(prefix + "A", prefix + "B");
    }

    @Test
    void pagesWithCursor() {
        client.postConceptDescription(conceptDescription("A"));
        client.postConceptDescription(conceptDescription("B"));

        var first = client.getAllConceptDescriptions(PageRequest.of(1));

        assertThat(first.items()).hasSize(1);
        assertThat(first.nextCursor()).isPresent();
        assertThat(client.streamAllConceptDescriptions(1).map(ConceptDescription::getId))
                .contains(prefix + "A", prefix + "B");
    }

    @Test
    void behaviourMilestone15DeviatesIn() {
        // more than one filter criterion per request
        assertThatThrownBy(() -> client.getAllConceptDescriptions(ConceptDescriptionFilter.none().withIdShort("A")
                .withIsCaseOf(globalReference(prefix + "case:A")), PageRequest.unpaged()))
                .isInstanceOf(BadRequestException.class);
        var v32 = ConceptDescriptionRepositoryClient.builder(ENVIRONMENT.getExternalUrl())
                .apiVersion(ApiVersion.V3_2).build();
        assertThatThrownBy(() -> v32.queryConceptDescriptions(AasQuery.parse("{\"$condition\":{\"$boolean\":true}}"),
                PageRequest.unpaged())).isInstanceOf(NotFoundException.class);
        client.postConceptDescription(conceptDescription("A"));
        assertThatThrownBy(() -> v32.getSignedConceptDescription(prefix + "A")).isInstanceOf(NotFoundException.class);
        // the $recent-changes segment is parsed as a Base64 id
        assertThatThrownBy(() -> v32.getRecentlyChangedConceptDescriptions(
                ConceptDescriptionRecentChangesFilter.none(), PageRequest.unpaged()))
                .isInstanceOfSatisfying(AasClientException.class, e -> assertThat(e.getStatus()).isEqualTo(400));
    }
}
```

- [ ] **Step 2: Run the test**

Run: `mvn -pl aas.clients.concept-description-repository -am test -Dtest='ConceptDescriptionRepositoryClientIntegrationTest' -Dsurefire.failIfNoSpecifiedTests=false -Dgpg.skip=true 2>&1 | grep -E 'Tests run:|FAIL|ERROR|BUILD' | tail -15`
Expected: 5 tests pass; `BUILD SUCCESS`.

- [ ] **Step 3: Run the whole module**

Run: `mvn -pl aas.clients.concept-description-repository -am test -Dsurefire.failIfNoSpecifiedTests=false -Dgpg.skip=true 2>&1 | grep -E 'Tests run:|FAIL|ERROR|BUILD' | tail -15`
Expected: `aas.clients.concept-description-repository` 38 tests pass (3 + 13 + 6 + 6 + 3 + 2 + 5); `BUILD SUCCESS`.

- [ ] **Step 4: Commit**

```bash
git add aas.clients.concept-description-repository/src/test/java/org/eclipse/slm/aas/clients/conceptdescriptionrepository/ConceptDescriptionRepositoryClientIntegrationTest.java
git commit -m "test(clients-cd-repository): Add integration test against BaSyx"
```

---

### Task 11: Module `aas.clients.aasx-file`, operations and profiles

**Files:**
- Modify: `pom.xml`
- Create: `aas.clients.aasx-file/pom.xml`
- Create: `aas.clients.aasx-file/src/main/java/org/eclipse/slm/aas/clients/aasxfile/AasxFileOperation.java`
- Create: `aas.clients.aasx-file/src/main/java/org/eclipse/slm/aas/clients/aasxfile/AasxFileProfile.java`
- Test: `aas.clients.aasx-file/src/test/java/org/eclipse/slm/aas/clients/aasxfile/AasxFileProfileTest.java`

- [ ] **Step 1: Register the module and create its POM**

In the root `pom.xml`, replace

```xml
        <module>aas.clients</module>
        <module>aas.clients.concept-description-repository</module>
```

with

```xml
        <module>aas.clients</module>
        <module>aas.clients.aasx-file</module>
        <module>aas.clients.concept-description-repository</module>
```

Create `aas.clients.aasx-file/pom.xml`:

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

    <artifactId>aas.clients.aasx-file</artifactId>
    <packaging>jar</packaging>

    <name>Eclipse SLM AAS SDK Clients - AASX File Server</name>
    <description>Client for the AAS AASX File Server Service API (V3.0 - V3.2).</description>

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

Create `aas.clients.aasx-file/src/test/java/org/eclipse/slm/aas/clients/aasxfile/AasxFileProfileTest.java`:

```java
package org.eclipse.slm.aas.clients.aasxfile;

import org.eclipse.slm.aas.clients.core.version.ApiVersion;
import org.junit.jupiter.api.Test;

import java.util.Arrays;

import static org.assertj.core.api.Assertions.assertThat;
import static org.eclipse.slm.aas.clients.aasxfile.AasxFileOperation.*;
import static org.eclipse.slm.aas.clients.aasxfile.AasxFileProfile.*;

class AasxFileProfileTest {

    @Test
    void catalogHasEveryProfileOfEveryVersion() {
        assertThat(Arrays.stream(AasxFileProfile.values()).filter(p -> p.version() == ApiVersion.V3_0)).hasSize(1);
        assertThat(Arrays.stream(AasxFileProfile.values()).filter(p -> p.version() == ApiVersion.V3_1)).hasSize(1);
        assertThat(Arrays.stream(AasxFileProfile.values()).filter(p -> p.version() == ApiVersion.V3_2)).hasSize(2);
        assertThat(SSP_002_V3_2.uri())
                .isEqualTo("https://admin-shell.io/aas/API/3/2/AasxFileServerServiceSpecification/SSP-002");
        assertThat(of(ApiVersion.V3_1, "SSP-001")).contains(SSP_001_V3_1);
        assertThat(of(ApiVersion.V3_1, "SSP-002")).isEmpty();
    }

    @Test
    void operationCountsMatchSwaggerHub() {
        // SwaggerHub operation counts of the latest patch of each version, including GET /description
        assertThat(SSP_001_V3_0.operations()).hasSize(6 - 1);
        assertThat(SSP_001_V3_1.operations()).hasSize(6 - 1);
        assertThat(SSP_001_V3_2.operations()).hasSize(6 - 1);
        assertThat(SSP_002_V3_2.operations()).hasSize(4 - 1)
                .containsExactly(POST_ASYNC_AASX_PACKAGE, GET_AASX_ASYNC_STATUS, GET_AASX_ASYNC_RESULT);
        assertThat(POST_ASYNC_AASX_PACKAGE.since()).isEqualTo(ApiVersion.V3_2);
        assertThat(GET_AASX_BY_PACKAGE_ID.since()).isEqualTo(ApiVersion.V3_0);
    }
}
```

- [ ] **Step 3: Run the test to verify it fails**

Run: `mvn -pl aas.clients.aasx-file -am test -Dtest='AasxFileProfileTest' -Dsurefire.failIfNoSpecifiedTests=false -Dgpg.skip=true 2>&1 | grep -E 'Tests run:|FAIL|ERROR|BUILD' | tail -15`
Expected: `COMPILATION ERROR` — `cannot find symbol … AasxFileProfile`.

- [ ] **Step 4: Create the operations**

Create `aas.clients.aasx-file/src/main/java/org/eclipse/slm/aas/clients/aasxfile/AasxFileOperation.java`:

```java
package org.eclipse.slm.aas.clients.aasxfile;

import org.eclipse.slm.aas.clients.core.profile.ServiceOperation;
import org.eclipse.slm.aas.clients.core.version.ApiVersion;

import java.util.Collections;
import java.util.EnumSet;
import java.util.Set;

/**
 * Operations of the AASX File Server Service Specification (named after the spec's operationIds).
 * {@code GET /description} is always allowed and therefore not listed.
 */
public enum AasxFileOperation implements ServiceOperation {

    GET_ALL_AASX_PACKAGE_IDS(ApiVersion.V3_0),
    POST_AASX_PACKAGE(ApiVersion.V3_0),
    GET_AASX_BY_PACKAGE_ID(ApiVersion.V3_0),
    PUT_AASX_BY_PACKAGE_ID(ApiVersion.V3_0),
    DELETE_AASX_BY_PACKAGE_ID(ApiVersion.V3_0),
    /** POST /packages-async (Async profile, V3.2). */
    POST_ASYNC_AASX_PACKAGE(ApiVersion.V3_2),
    /** GET /packages-async/status/{handleId} (Async profile, V3.2). */
    GET_AASX_ASYNC_STATUS(ApiVersion.V3_2),
    /** GET /packages-async/results/{handleId} (Async profile, V3.2). */
    GET_AASX_ASYNC_RESULT(ApiVersion.V3_2);

    /** SSP-001 Full, V3.0 - V3.2. */
    static final Set<AasxFileOperation> FULL = Collections.unmodifiableSet(EnumSet.of(
            GET_ALL_AASX_PACKAGE_IDS, POST_AASX_PACKAGE, GET_AASX_BY_PACKAGE_ID, PUT_AASX_BY_PACKAGE_ID,
            DELETE_AASX_BY_PACKAGE_ID));

    /** SSP-002 Async upload (V3.2). */
    static final Set<AasxFileOperation> ASYNC = Collections.unmodifiableSet(EnumSet.of(
            POST_ASYNC_AASX_PACKAGE, GET_AASX_ASYNC_STATUS, GET_AASX_ASYNC_RESULT));

    private final ApiVersion since;

    AasxFileOperation(ApiVersion since) {
        this.since = since;
    }

    @Override
    public ApiVersion since() {
        return since;
    }
}
```

- [ ] **Step 5: Create the profiles**

Create `aas.clients.aasx-file/src/main/java/org/eclipse/slm/aas/clients/aasxfile/AasxFileProfile.java`:

```java
package org.eclipse.slm.aas.clients.aasxfile;

import org.eclipse.slm.aas.clients.core.profile.ServiceProfile;
import org.eclipse.slm.aas.clients.core.version.ApiVersion;

import java.util.Optional;
import java.util.Set;

/**
 * Profiles of the AASX File Server Service Specification (SwaggerHub
 * {@code Plattform_i40/AasxFileServerServiceSpecification}): SSP-001 Full (V3.0+) and SSP-002 Async upload (V3.2).
 * The V3.2 example profile list also names {@code 3/1/.../SSP-002}, but SwaggerHub has no such entry; it is not in
 * the catalog.
 */
public enum AasxFileProfile implements ServiceProfile {

    /** Full profile, V3.0. */
    SSP_001_V3_0(ApiVersion.V3_0, "SSP-001", AasxFileOperation.FULL),
    /** Full profile, V3.1. */
    SSP_001_V3_1(ApiVersion.V3_1, "SSP-001", AasxFileOperation.FULL),
    /** Full profile, V3.2. */
    SSP_001_V3_2(ApiVersion.V3_2, "SSP-001", AasxFileOperation.FULL),
    /** Async upload profile, V3.2: only {@code /packages-async}. */
    SSP_002_V3_2(ApiVersion.V3_2, "SSP-002", AasxFileOperation.ASYNC);

    public static final String SPECIFICATION_NAME = "AasxFileServerServiceSpecification";

    private final ApiVersion version;
    private final String profileId;
    private final Set<AasxFileOperation> operations;

    AasxFileProfile(ApiVersion version, String profileId, Set<AasxFileOperation> operations) {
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
    public Set<AasxFileOperation> operations() {
        return operations;
    }

    /** The profile with this version and id, e.g. {@code (V3_2, "SSP-002")}. */
    public static Optional<AasxFileProfile> of(ApiVersion version, String profileId) {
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

Run: `mvn -pl aas.clients.aasx-file -am test -Dtest='AasxFileProfileTest' -Dsurefire.failIfNoSpecifiedTests=false -Dgpg.skip=true 2>&1 | grep -E 'Tests run:|FAIL|ERROR|BUILD' | tail -15`
Expected: 2 tests pass; `BUILD SUCCESS`.

- [ ] **Step 7: Commit**

```bash
git add pom.xml \
        aas.clients.aasx-file/pom.xml \
        aas.clients.aasx-file/src/main/java/org/eclipse/slm/aas/clients/aasxfile/AasxFileOperation.java \
        aas.clients.aasx-file/src/main/java/org/eclipse/slm/aas/clients/aasxfile/AasxFileProfile.java \
        aas.clients.aasx-file/src/test/java/org/eclipse/slm/aas/clients/aasxfile/AasxFileProfileTest.java
git commit -m "feat(clients-aasx-file): Add module with operations and profiles"
```

---

### Task 12: Feign bindings and `PackageNotFoundException`

**Files:**
- Create: `aas.clients.aasx-file/src/main/java/org/eclipse/slm/aas/clients/aasxfile/AasxFileApi.java`
- Create: `aas.clients.aasx-file/src/main/java/org/eclipse/slm/aas/clients/aasxfile/AasxFileAsyncApi.java`
- Create: `aas.clients.aasx-file/src/main/java/org/eclipse/slm/aas/clients/aasxfile/PackageNotFoundException.java`

`AasxFileApi` is created with the multipart encoder. It declares the download twice: `Attachment` (buffered) and `feign.Response` (streamed, handed to `Downloads`). `null` query parameters and form fields are not sent. The status endpoint lives in `AasxFileAsyncApi`, a second target with redirects disabled, because 302 means "finished".

- [ ] **Step 1: Create `AasxFileApi`**

Create `aas.clients.aasx-file/src/main/java/org/eclipse/slm/aas/clients/aasxfile/AasxFileApi.java`:

```java
package org.eclipse.slm.aas.clients.aasxfile;

import feign.Headers;
import feign.Param;
import feign.RequestLine;
import feign.Response;
import feign.form.FormData;
import org.eclipse.digitaltwin.aas4j.v3.model.PackageDescription;
import org.eclipse.slm.aas.clients.core.attachment.Attachment;
import org.eclipse.slm.aas.clients.core.paging.PagedResultDto;

import java.util.List;

/**
 * Raw HTTP binding of {@code /packages} and {@code /packages-async}, created with the multipart encoder. Package ids
 * and the {@code aasId} filter are already Base64URL-encoded; unset parameters ({@code null}) are not sent, a
 * {@code null} form field is left out. Use {@link AasxFileClient}.
 */
interface AasxFileApi {

    @RequestLine("GET /packages?aasId={aasId}&limit={limit}&cursor={cursor}")
    PagedResultDto<PackageDescription> getAllAasxPackageIds(@Param("aasId") String aasId,
                                                            @Param("limit") Integer limit,
                                                            @Param("cursor") String cursor);

    @RequestLine("POST /packages")
    @Headers("Content-Type: multipart/form-data")
    PackageDescription postAasxPackage(@Param("aasIds") List<String> aasIds,
                                       @Param("file") FormData file,
                                       @Param("fileName") String fileName);

    /** Buffered download: the whole package in memory. */
    @RequestLine("GET /packages/{packageId}")
    @Headers("Accept: */*")
    Attachment getAasxByPackageId(@Param("packageId") String packageId);

    /** Streamed download: Feign hands over the open response (any status); see {@code Downloads}. */
    @RequestLine("GET /packages/{packageId}")
    @Headers("Accept: */*")
    Response getAasxByPackageIdStreamed(@Param("packageId") String packageId);

    @RequestLine("PUT /packages/{packageId}")
    @Headers("Content-Type: multipart/form-data")
    void putAasxByPackageId(@Param("packageId") String packageId,
                            @Param("aasIds") List<String> aasIds,
                            @Param("file") FormData file,
                            @Param("fileName") String fileName);

    @RequestLine("DELETE /packages/{packageId}")
    void deleteAasxByPackageId(@Param("packageId") String packageId);

    /** Raw response, because the status code and the {@code Location} header carry the protocol. */
    @RequestLine("POST /packages-async")
    @Headers("Content-Type: multipart/form-data")
    Response postAsyncAasxPackage(@Param("aasIds") List<String> aasIds,
                                  @Param("file") FormData file,
                                  @Param("fileName") String fileName);
}
```

- [ ] **Step 2: Create `AasxFileAsyncApi`**

Create `aas.clients.aasx-file/src/main/java/org/eclipse/slm/aas/clients/aasxfile/AasxFileAsyncApi.java`:

```java
package org.eclipse.slm.aas.clients.aasxfile;

import feign.Param;
import feign.RequestLine;
import feign.Response;
import org.eclipse.slm.aas.clients.core.async.BaseOperationResult;

/**
 * Status and result of asynchronous uploads (V3.2, SSP-002). Created with redirects disabled, because the status
 * endpoint answers 302 when the upload has finished.
 */
interface AasxFileAsyncApi {

    @RequestLine(value = "GET /packages-async/status/{handleId}", decodeSlash = false)
    Response getAasxAsyncStatus(@Param("handleId") String handleId);

    @RequestLine(value = "GET /packages-async/results/{handleId}", decodeSlash = false)
    BaseOperationResult getAasxAsyncResult(@Param("handleId") String handleId);
}
```

- [ ] **Step 3: Create `PackageNotFoundException`**

Create `aas.clients.aasx-file/src/main/java/org/eclipse/slm/aas/clients/aasxfile/PackageNotFoundException.java`:

```java
package org.eclipse.slm.aas.clients.aasxfile;

import org.eclipse.slm.aas.clients.core.error.NotFoundException;

/**
 * Thrown when the file server answers 404 to a request that addresses one package by id. Carries the requested
 * package id. Exactly these methods of {@link AasxFileClient} throw it: {@code getPackage}, both
 * {@code downloadPackage} methods, {@code putPackage} and {@code deletePackage}. {@code findPackage} turns it into an
 * empty result. The status and result requests of asynchronous uploads throw a plain {@link NotFoundException},
 * because there a 404 means an unknown or expired handle.
 */
public class PackageNotFoundException extends NotFoundException {

    private final String packageId;

    /**
     * @param packageId the (raw, not encoded) id of the package that was not found
     * @param source    the underlying 404 error; its status, messages and cause are preserved
     */
    public PackageNotFoundException(String packageId, NotFoundException source) {
        super("AASX package '" + packageId + "' not found", source);
        this.packageId = packageId;
    }

    /** @return the raw (not encoded) id of the package that was not found */
    public String getPackageId() {
        return packageId;
    }
}
```

- [ ] **Step 4: Compile**

Run: `mvn -pl aas.clients.aasx-file -am test-compile -Dgpg.skip=true -q 2>&1 | tail -20`
Expected: no output (success).

- [ ] **Step 5: Commit**

```bash
git add aas.clients.aasx-file/src/main/java/org/eclipse/slm/aas/clients/aasxfile/AasxFileApi.java \
        aas.clients.aasx-file/src/main/java/org/eclipse/slm/aas/clients/aasxfile/AasxFileAsyncApi.java \
        aas.clients.aasx-file/src/main/java/org/eclipse/slm/aas/clients/aasxfile/PackageNotFoundException.java
git commit -m "feat(clients-aasx-file): Add Feign bindings and PackageNotFoundException"
```

---

### Task 13: `AasxFileClient`

**Files:**
- Create: `aas.clients.aasx-file/src/main/java/org/eclipse/slm/aas/clients/aasxfile/AasxFileClient.java`
- Create: `aas.clients.aasx-file/src/test/java/org/eclipse/slm/aas/clients/aasxfile/Packages.java`
- Test: `aas.clients.aasx-file/src/test/java/org/eclipse/slm/aas/clients/aasxfile/AasxFileClientRequestTest.java`

The client implements every endpoint, including the streamed download and the async upload, which Tasks 14 and 15 pin. Fixture values: `pkg-1` → `cGtnLTE`, `urn:x:aas:1` → `dXJuOng6YWFzOjE`, `urn:x:aas:2` → `dXJuOng6YWFzOjI`, `motor.aasx` → `bW90b3IuYWFzeA`.

- [ ] **Step 1: Create the test fixtures**

Create `aas.clients.aasx-file/src/test/java/org/eclipse/slm/aas/clients/aasxfile/Packages.java`:

```java
package org.eclipse.slm.aas.clients.aasxfile;

import org.eclipse.slm.aas.clients.core.attachment.Attachment;

import java.nio.charset.StandardCharsets;
import java.util.Random;

/** Test fixtures: package ids, package bytes and the JSON a server sends for package descriptions. */
final class Packages {

    static final String PACKAGE_ID = "pkg-1";
    /** Base64URL of {@link #PACKAGE_ID}, without padding. */
    static final String PACKAGE_ID_B64 = "cGtnLTE";
    static final String AAS_ID = "urn:x:aas:1";
    /** Base64URL of {@link #AAS_ID}, without padding. */
    static final String AAS_ID_B64 = "dXJuOng6YWFzOjE";
    static final String AAS_ID_2 = "urn:x:aas:2";
    /** Base64URL of {@link #AAS_ID_2}, without padding. */
    static final String AAS_ID_2_B64 = "dXJuOng6YWFzOjI";
    /** The first bytes of every AASX (ZIP) package. */
    static final byte[] ZIP_BYTES = {'P', 'K', 3, 4, 20, 0};

    private Packages() {
    }

    static Attachment aasx(String fileName) {
        return Attachment.of(ZIP_BYTES, null, fileName);
    }

    /** Pseudo-random bytes, larger than every buffer on the way (Feign buffers bodies up to 8 KiB). */
    static byte[] largePackage() {
        var bytes = new byte[512 * 1024];
        new Random(7).nextBytes(bytes);
        return bytes;
    }

    static String description(String packageId, String... aasIds) {
        var ids = new StringBuilder();
        for (var aasId : aasIds) {
            ids.append(ids.isEmpty() ? "" : ",").append('"').append(aasId).append('"');
        }
        return "{\"packageId\":\"" + packageId + "\",\"aasIds\":[" + ids + "]}";
    }

    static String page(String cursor, String... items) {
        var metadata = cursor == null ? "{}" : "{\"cursor\":\"" + cursor + "\"}";
        return "{\"paging_metadata\":" + metadata + ",\"result\":[" + String.join(",", items) + "]}";
    }

    static String utf8(byte[] bytes) {
        return new String(bytes, StandardCharsets.UTF_8);
    }
}
```

- [ ] **Step 2: Write the failing test**

Create `aas.clients.aasx-file/src/test/java/org/eclipse/slm/aas/clients/aasxfile/AasxFileClientRequestTest.java`:

```java
package org.eclipse.slm.aas.clients.aasxfile;

import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import org.eclipse.digitaltwin.aas4j.v3.model.PackageDescription;
import org.eclipse.slm.aas.clients.core.attachment.Attachment;
import org.eclipse.slm.aas.clients.core.auth.BearerTokenAuthRequestInterceptor;
import org.eclipse.slm.aas.clients.core.error.BadRequestException;
import org.eclipse.slm.aas.clients.core.error.ServerErrorException;
import org.eclipse.slm.aas.clients.core.paging.PageRequest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import java.util.List;

import static com.github.tomakehurst.wiremock.client.WireMock.*;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.eclipse.slm.aas.clients.aasxfile.Packages.*;

class AasxFileClientRequestTest {

    @RegisterExtension
    static WireMockExtension wm = WireMockExtension.newInstance().options(wireMockConfig().dynamicPort()).build();

    private static final String NOT_FOUND = "[{\"code\":404,\"messageType\":\"Error\",\"text\":\"not found\"}]";

    private AasxFileClient client;

    @BeforeEach
    void setUp() {
        client = AasxFileClient.builder(wm.baseUrl()).auth(new BearerTokenAuthRequestInterceptor("t0k")).build();
    }

    // --- Package descriptions ---------------------------------------------------------------------

    @Test
    void getAllPackagesSendsEncodedAasIdAndPaging() {
        wm.stubFor(get(urlPathEqualTo("/packages"))
                .willReturn(okJson(page("c2", description(PACKAGE_ID, AAS_ID, AAS_ID_2)))));

        var page = client.getAllPackages(AAS_ID, new PageRequest(5, "c1"));

        assertThat(page.items()).singleElement().satisfies(d -> {
            assertThat(d.getPackageId()).isEqualTo(PACKAGE_ID);
            assertThat(d.getAasIds()).containsExactly(AAS_ID, AAS_ID_2);
        });
        assertThat(page.nextCursor()).contains("c2");
        wm.verify(getRequestedFor(urlEqualTo("/packages?aasId=" + AAS_ID_B64 + "&limit=5&cursor=c1"))
                .withHeader("Authorization", equalTo("Bearer t0k")));
    }

    @Test
    void getAllPackagesWithoutFilterSendsNoParameters() {
        wm.stubFor(get(urlPathEqualTo("/packages")).willReturn(okJson(page(null))));

        assertThat(client.getAllPackages(PageRequest.unpaged()).items()).isEmpty();
        wm.verify(getRequestedFor(urlEqualTo("/packages")));
    }

    @Test
    void streamAllPackagesFollowsCursor() {
        wm.stubFor(get(urlPathEqualTo("/packages")).withQueryParam("cursor", absent())
                .willReturn(okJson(page("c1", description(PACKAGE_ID, AAS_ID)))));
        wm.stubFor(get(urlPathEqualTo("/packages")).withQueryParam("cursor", equalTo("c1"))
                .willReturn(okJson(page(null, description("pkg-2", AAS_ID)))));

        assertThat(client.streamAllPackages(AAS_ID, 1).map(PackageDescription::getPackageId))
                .containsExactly(PACKAGE_ID, "pkg-2");
        wm.verify(2, getRequestedFor(urlPathEqualTo("/packages"))
                .withQueryParam("aasId", equalTo(AAS_ID_B64))
                .withQueryParam("limit", equalTo("1")));
    }

    // --- Upload -----------------------------------------------------------------------------------

    @Test
    void postPackageSendsTheMultipartFieldsOfTheSpec() {
        wm.stubFor(post("/packages").willReturn(aResponse().withStatus(201)
                .withHeader("Content-Type", "application/json")
                .withHeader("Location", "/packages/" + PACKAGE_ID_B64)
                .withBody(description(PACKAGE_ID, AAS_ID, AAS_ID_2))));

        var created = client.postPackage(aasx("motor.aasx"), List.of(AAS_ID, AAS_ID_2));

        assertThat(created.getPackageId()).isEqualTo(PACKAGE_ID);
        assertThat(created.getAasIds()).containsExactly(AAS_ID, AAS_ID_2);
        var request = wm.findAll(postRequestedFor(urlEqualTo("/packages"))).get(0);
        assertThat(request.getHeader("Content-Type")).startsWith("multipart/form-data");
        assertThat(request.getParts()).extracting(p -> p.getName() + "=" + (p.getName().equals("file")
                        ? p.getHeader("Content-Type").firstValue() : p.getBody().asString()))
                .containsExactlyInAnyOrder("aasIds=" + AAS_ID, "aasIds=" + AAS_ID_2,
                        "fileName=motor.aasx", "file=" + AasxFileClient.AASX_MEDIA_TYPE);
        wm.verify(postRequestedFor(urlEqualTo("/packages"))
                .withRequestBodyPart(aMultipart().withName("file")
                        .withHeader("Content-Disposition", containing("filename=\"motor.aasx\""))
                        .withBody(binaryEqualTo(ZIP_BYTES)).build()));
    }

    @Test
    void uploadKeepsAnExplicitContentTypeAndLeavesOutAnEmptyAasIdList() {
        wm.stubFor(post("/packages").willReturn(aResponse().withStatus(201)
                .withHeader("Content-Type", "application/json").withBody(description(PACKAGE_ID))));

        client.postPackage(Attachment.of(ZIP_BYTES, "application/aas+zip", "motor.aasx"), List.of());

        var parts = wm.findAll(postRequestedFor(urlEqualTo("/packages"))).get(0).getParts();
        assertThat(parts).extracting(p -> p.getName()).containsExactlyInAnyOrder("file", "fileName");
        assertThat(parts).filteredOn(p -> p.getName().equals("file")).singleElement()
                .satisfies(p -> assertThat(p.getHeader("Content-Type").firstValue()).isEqualTo("application/aas+zip"));
    }

    @Test
    void base64UrlEncodedFormFieldsForBasyx() {
        var basyx = AasxFileClient.builder(wm.baseUrl()).base64UrlEncodedFormFields().build();
        wm.stubFor(post("/packages").willReturn(aResponse().withStatus(201)
                .withHeader("Content-Type", "application/json").withBody(description(PACKAGE_ID, AAS_ID))));

        basyx.postPackage(aasx("motor.aasx"), List.of(AAS_ID));

        assertThat(basyx.base64UrlEncodedFormFields()).isTrue();
        assertThat(client.base64UrlEncodedFormFields()).isFalse();
        wm.verify(postRequestedFor(urlEqualTo("/packages"))
                .withRequestBodyPart(aMultipart().withName("aasIds").withBody(equalTo(AAS_ID_B64)).build())
                .withRequestBodyPart(aMultipart().withName("fileName").withBody(equalTo("bW90b3IuYWFzeA")).build())
                // the file part keeps its plain file name
                .withRequestBodyPart(aMultipart().withName("file")
                        .withHeader("Content-Disposition", containing("filename=\"motor.aasx\"")).build()));
    }

    @Test
    void putAndDeletePackage() {
        wm.stubFor(put("/packages/" + PACKAGE_ID_B64).willReturn(noContent()));
        wm.stubFor(delete("/packages/" + PACKAGE_ID_B64).willReturn(noContent()));

        client.putPackage(PACKAGE_ID, aasx("v2.aasx"), List.of(AAS_ID));
        client.deletePackage(PACKAGE_ID);

        wm.verify(putRequestedFor(urlEqualTo("/packages/" + PACKAGE_ID_B64))
                .withHeader("Content-Type", containing("multipart/form-data"))
                .withRequestBodyPart(aMultipart().withName("aasIds").withBody(equalTo(AAS_ID)).build())
                .withRequestBodyPart(aMultipart().withName("fileName").withBody(equalTo("v2.aasx")).build())
                .withRequestBodyPart(aMultipart().withName("file").withBody(binaryEqualTo(ZIP_BYTES)).build()));
        wm.verify(deleteRequestedFor(urlEqualTo("/packages/" + PACKAGE_ID_B64)));
    }

    @Test
    void putAcceptsTheCreatedAnswerOfV31() {
        wm.stubFor(put("/packages/" + PACKAGE_ID_B64).willReturn(aResponse().withStatus(201)
                .withHeader("Content-Type", "application/json").withBody(description(PACKAGE_ID, AAS_ID))));

        client.putPackage(PACKAGE_ID, aasx("v2.aasx"), List.of(AAS_ID));

        wm.verify(1, putRequestedFor(urlEqualTo("/packages/" + PACKAGE_ID_B64)));
    }

    @Test
    void uploadErrorsAreMapped() {
        wm.stubFor(post("/packages").willReturn(aResponse().withStatus(400)
                .withHeader("Content-Type", "application/json")
                .withBody("[{\"code\":400,\"messageType\":\"Error\",\"text\":\"bad aasIds\"}]")));

        assertThatThrownBy(() -> client.postPackage(aasx("motor.aasx"), List.of(AAS_ID)))
                .isInstanceOfSatisfying(BadRequestException.class,
                        e -> assertThat(e.getMessages().get(0).text()).isEqualTo("bad aasIds"));
    }

    @Test
    void argumentsAreCheckedBeforeAnyRequest() {
        assertThatThrownBy(() -> client.postPackage(Attachment.of(ZIP_BYTES, null, null), List.of()))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("file name");
        assertThatThrownBy(() -> client.postPackage(aasx("a.aasx"), List.of(" ")))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("aasIds");
        assertThatThrownBy(() -> client.postPackage(null, List.of())).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> client.putPackage(" ", aasx("a.aasx"), List.of()))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> client.getAllPackages(" ", PageRequest.unpaged()))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> client.deletePackage(null)).isInstanceOf(NullPointerException.class);
        wm.verify(0, anyRequestedFor(anyUrl()));
    }

    // --- Buffered download and 404 ----------------------------------------------------------------

    @Test
    void getPackageReturnsContentTypeAndTheFileNameOfTheSpecHeader() {
        wm.stubFor(get("/packages/" + PACKAGE_ID_B64).willReturn(aResponse().withStatus(200)
                .withHeader("Content-Type", AasxFileClient.AASX_MEDIA_TYPE)
                .withHeader("X-FileName", "motor.aasx")
                .withHeader("Content-Disposition", "attachment; filename=test.aasx")
                .withBody(ZIP_BYTES)));

        var aasx = client.getPackage(PACKAGE_ID);

        assertThat(aasx.content()).isEqualTo(ZIP_BYTES);
        assertThat(aasx.contentType()).isEqualTo(AasxFileClient.AASX_MEDIA_TYPE);
        assertThat(aasx.fileName()).contains("motor.aasx");
        wm.verify(getRequestedFor(urlEqualTo("/packages/" + PACKAGE_ID_B64)).withHeader("Accept", equalTo("*/*")));
    }

    @Test
    void notFoundOnOnePackageIsPackageNotFound() {
        wm.stubFor(any(urlPathEqualTo("/packages/" + PACKAGE_ID_B64)).willReturn(aResponse().withStatus(404)
                .withHeader("Content-Type", "application/json").withBody(NOT_FOUND)));

        assertThatThrownBy(() -> client.getPackage(PACKAGE_ID))
                .isInstanceOfSatisfying(PackageNotFoundException.class, e -> {
                    assertThat(e.getPackageId()).isEqualTo(PACKAGE_ID);
                    assertThat(e.getMessages().get(0).text()).isEqualTo("not found");
                });
        assertThat(client.findPackage(PACKAGE_ID)).isEmpty();
        assertThatThrownBy(() -> client.putPackage(PACKAGE_ID, aasx("a.aasx"), List.of()))
                .isInstanceOf(PackageNotFoundException.class);
        assertThatThrownBy(() -> client.deletePackage(PACKAGE_ID)).isInstanceOf(PackageNotFoundException.class);
    }

    @Test
    void findThrowsErrorsOtherThanNotFound() {
        wm.stubFor(get("/packages/" + PACKAGE_ID_B64).willReturn(aResponse().withStatus(500)));

        assertThatThrownBy(() -> client.findPackage(PACKAGE_ID)).isInstanceOf(ServerErrorException.class);
    }
}
```

- [ ] **Step 3: Run the test to verify it fails**

Run: `mvn -pl aas.clients.aasx-file -am test -Dtest='AasxFileClientRequestTest' -Dsurefire.failIfNoSpecifiedTests=false -Dgpg.skip=true 2>&1 | grep -E 'Tests run:|FAIL|ERROR|BUILD' | tail -15`
Expected: `COMPILATION ERROR` — `cannot find symbol … AasxFileClient`.

- [ ] **Step 4: Create the client**

Create `aas.clients.aasx-file/src/main/java/org/eclipse/slm/aas/clients/aasxfile/AasxFileClient.java`:

```java
package org.eclipse.slm.aas.clients.aasxfile;

import feign.form.FormData;
import org.eclipse.digitaltwin.aas4j.v3.model.PackageDescription;
import org.eclipse.slm.aas.clients.core.async.AsyncHandle;
import org.eclipse.slm.aas.clients.core.async.AsyncResponses;
import org.eclipse.slm.aas.clients.core.async.AsyncStatus;
import org.eclipse.slm.aas.clients.core.async.AsyncTimeoutException;
import org.eclipse.slm.aas.clients.core.async.BaseOperationResult;
import org.eclipse.slm.aas.clients.core.attachment.Attachment;
import org.eclipse.slm.aas.clients.core.attachment.AttachmentInfo;
import org.eclipse.slm.aas.clients.core.client.AbstractAasClient;
import org.eclipse.slm.aas.clients.core.client.AbstractAasClientBuilder;
import org.eclipse.slm.aas.clients.core.error.AasClientException;
import org.eclipse.slm.aas.clients.core.error.NotFoundException;
import org.eclipse.slm.aas.clients.core.http.AasClientConfig;
import org.eclipse.slm.aas.clients.core.http.AasFeignClientFactory;
import org.eclipse.slm.aas.clients.core.http.AttachmentCodec;
import org.eclipse.slm.aas.clients.core.http.Downloads;
import org.eclipse.slm.aas.clients.core.http.FeignOptions;
import org.eclipse.slm.aas.clients.core.http.IdEncoder;
import org.eclipse.slm.aas.clients.core.paging.Page;
import org.eclipse.slm.aas.clients.core.paging.PageRequest;
import org.eclipse.slm.aas.clients.core.paging.Pages;
import org.eclipse.slm.aas.clients.core.profile.OperationNotSupportedByProfileException;

import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Supplier;
import java.util.stream.Stream;

import static org.eclipse.slm.aas.clients.aasxfile.AasxFileOperation.*;

/**
 * Client for the AAS AASX File Server Service API (V3.0 - V3.2, profiles SSP-001 Full and SSP-002 Async upload).
 *
 * <p>Packages are uploaded as {@code multipart/form-data} with the fields {@code aasIds} (repeated), {@code file} and
 * {@code fileName}; the content is an {@link Attachment}, which needs a file name. Downloads either return the whole
 * package as an {@link Attachment} ({@link #getPackage(String)}, held in memory) or stream it to an
 * {@link OutputStream} or a file ({@link #downloadPackage(String, OutputStream)},
 * {@link #downloadPackage(String, Path)}) without holding it in memory; use the streaming methods for large
 * packages. Uploads are always held in memory, because Feign buffers every request body.
 *
 * <p>Every operation first checks that the active profile supports it and throws
 * {@link OperationNotSupportedByProfileException} without sending a request otherwise. Identifiers passed to this
 * client are raw; Base64URL encoding is done internally. HTTP errors are mapped to subclasses of
 * {@link AasClientException}; a 404 for one package is a {@link PackageNotFoundException}. Instances are
 * thread-safe.
 *
 * <pre>{@code
 * var files = AasxFileClient.builder("http://localhost:8081").detectProfile().build();
 * var description = files.postPackage(Attachment.of(bytes, null, "motor.aasx"), List.of(shellId));
 * files.downloadPackage(description.getPackageId(), Path.of("motor.aasx"));
 * }</pre>
 */
public class AasxFileClient extends AbstractAasClient {

    /** Content type of the {@code file} part that the spec defines for AASX packages. */
    public static final String AASX_MEDIA_TYPE = "application/asset-administration-shell-package";

    private final AasxFileApi api;
    private final AasxFileAsyncApi asyncApi;
    private final boolean base64UrlEncodedFormFields;

    AasxFileClient(AasClientConfig config, boolean base64UrlEncodedFormFields) {
        super(config, List.of(AasxFileProfile.values()));
        this.api = AasFeignClientFactory.create(AasxFileApi.class, config,
                FeignOptions.defaults().withEncoder(AttachmentCodec.multipartEncoder()));
        // 302 from the status endpoint means "finished", so redirects must not be followed
        this.asyncApi = AasFeignClientFactory.create(AasxFileAsyncApi.class, config,
                FeignOptions.defaults().withFollowRedirects(false));
        this.base64UrlEncodedFormFields = base64UrlEncodedFormFields;
    }

    /**
     * Starts building a client.
     *
     * @param baseUrl base URL of the file server, including an optional path prefix such as
     *                {@code http://host:8081/api/v3.0}; the packages are at {@code {baseUrl}/packages}
     * @return a new builder
     */
    public static Builder builder(String baseUrl) {
        return new Builder(baseUrl);
    }

    /** Whether the {@code aasIds} and {@code fileName} form fields are sent Base64URL-encoded (BaSyx). */
    public boolean base64UrlEncodedFormFields() {
        return base64UrlEncodedFormFields;
    }

    // --- Package descriptions ---------------------------------------------------------------------

    /**
     * Returns one page of package descriptions. Requires SSP-001.
     *
     * @param pageRequest page size and cursor; use {@link PageRequest#unpaged()} for server defaults
     * @return the page, including the cursor of the next page if there is one
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on HTTP or transport errors
     */
    public Page<PackageDescription> getAllPackages(PageRequest pageRequest) {
        Objects.requireNonNull(pageRequest, "pageRequest");
        require(GET_ALL_AASX_PACKAGE_IDS);
        return api.getAllAasxPackageIds(null, pageRequest.limit(), pageRequest.cursor()).toPage();
    }

    /**
     * Returns one page of the descriptions of the packages that contain the shell {@code aasId}. Requires SSP-001.
     *
     * @param aasId       identifier of the shell (not encoded)
     * @param pageRequest page size and cursor; use {@link PageRequest#unpaged()} for server defaults
     * @return the page, including the cursor of the next page if there is one
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on HTTP or transport errors
     */
    public Page<PackageDescription> getAllPackages(String aasId, PageRequest pageRequest) {
        var encoded = IdEncoder.encode(checkId(aasId, "aasId"));
        Objects.requireNonNull(pageRequest, "pageRequest");
        require(GET_ALL_AASX_PACKAGE_IDS);
        return api.getAllAasxPackageIds(encoded, pageRequest.limit(), pageRequest.cursor()).toPage();
    }

    /**
     * Lazily streams all package descriptions using the server's default page size. Requires SSP-001.
     *
     * @return the stream of all package descriptions
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      (from the terminal operation) on HTTP or transport errors
     */
    public Stream<PackageDescription> streamAllPackages() {
        require(GET_ALL_AASX_PACKAGE_IDS);
        return Pages.streamAll(PageRequest.unpaged(), this::getAllPackages);
    }

    /**
     * Lazily streams all package descriptions, fetching {@code pageSize} per request. Requires SSP-001.
     *
     * @param pageSize number of descriptions requested per page
     * @return the stream of all package descriptions
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      (from the terminal operation) on HTTP or transport errors
     */
    public Stream<PackageDescription> streamAllPackages(int pageSize) {
        require(GET_ALL_AASX_PACKAGE_IDS);
        return Pages.streamAll(PageRequest.of(pageSize), this::getAllPackages);
    }

    /**
     * Lazily streams the descriptions of all packages that contain the shell {@code aasId}, using the server's
     * default page size. Requires SSP-001.
     *
     * @param aasId identifier of the shell (not encoded)
     * @return the stream of matching package descriptions
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      (from the terminal operation) on HTTP or transport errors
     */
    public Stream<PackageDescription> streamAllPackages(String aasId) {
        checkId(aasId, "aasId");
        require(GET_ALL_AASX_PACKAGE_IDS);
        return Pages.streamAll(PageRequest.unpaged(), page -> getAllPackages(aasId, page));
    }

    /**
     * Lazily streams the descriptions of all packages that contain the shell {@code aasId}, fetching
     * {@code pageSize} per request. Requires SSP-001.
     *
     * @param aasId    identifier of the shell (not encoded)
     * @param pageSize number of descriptions requested per page
     * @return the stream of matching package descriptions
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      (from the terminal operation) on HTTP or transport errors
     */
    public Stream<PackageDescription> streamAllPackages(String aasId, int pageSize) {
        checkId(aasId, "aasId");
        require(GET_ALL_AASX_PACKAGE_IDS);
        return Pages.streamAll(PageRequest.of(pageSize), page -> getAllPackages(aasId, page));
    }

    // --- Upload -----------------------------------------------------------------------------------

    /**
     * Uploads a new package ({@code POST /packages}). The server assigns the package id. Requires SSP-001.
     *
     * <p>The {@code file} part gets the content type of {@code file}; the generic
     * {@value Attachment#DEFAULT_CONTENT_TYPE} is replaced by {@value #AASX_MEDIA_TYPE}, the type the spec defines.
     *
     * @param file   the package; content, content type and file name (required)
     * @param aasIds identifiers (not encoded) of the shells in the package; may be empty (then the field is not
     *               sent; BaSyx milestone-15 answers 400)
     * @return the description of the new package, with its id
     * @throws IllegalArgumentException                if {@code file} has no file name or an id is blank
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on HTTP or transport errors
     */
    public PackageDescription postPackage(Attachment file, List<String> aasIds) {
        var upload = upload(file, aasIds);
        require(POST_AASX_PACKAGE);
        return api.postAasxPackage(upload.aasIds(), upload.file(), upload.fileName());
    }

    /**
     * Replaces a package ({@code PUT /packages/{packageId}}). V3.1+ servers may create it if missing; V3.0 servers
     * (and BaSyx milestone-15) answer 404. Requires SSP-001.
     *
     * @param packageId identifier of the package (not encoded)
     * @param file      the new package; content, content type and file name (required)
     * @param aasIds    identifiers (not encoded) of the shells in the package; may be empty
     * @throws IllegalArgumentException                if {@code file} has no file name or an id is blank
     * @throws PackageNotFoundException                on 404
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on other HTTP or transport errors
     */
    public void putPackage(String packageId, Attachment file, List<String> aasIds) {
        var encoded = IdEncoder.encode(checkId(packageId, "packageId"));
        var upload = upload(file, aasIds);
        require(PUT_AASX_BY_PACKAGE_ID);
        onPackage(packageId, () -> {
            api.putAasxByPackageId(encoded, upload.aasIds(), upload.file(), upload.fileName());
            return null;
        });
    }

    /**
     * Deletes a package. Requires SSP-001.
     *
     * @param packageId identifier of the package (not encoded)
     * @throws PackageNotFoundException                on 404
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on other HTTP or transport errors
     */
    public void deletePackage(String packageId) {
        var encoded = IdEncoder.encode(checkId(packageId, "packageId"));
        require(DELETE_AASX_BY_PACKAGE_ID);
        onPackage(packageId, () -> {
            api.deleteAasxByPackageId(encoded);
            return null;
        });
    }

    // --- Download ---------------------------------------------------------------------------------

    /**
     * Downloads a package into memory. The file name comes from the {@code X-FileName} header of the spec, else from
     * {@code Content-Disposition} (BaSyx milestone-15 always sends {@code test.aasx}). Use
     * {@link #downloadPackage(String, OutputStream)} or {@link #downloadPackage(String, Path)} for packages that
     * should not be held in memory. Requires SSP-001.
     *
     * @param packageId identifier of the package (not encoded)
     * @return the package with its content type and file name
     * @throws PackageNotFoundException                on 404
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on other HTTP or transport errors
     */
    public Attachment getPackage(String packageId) {
        var encoded = IdEncoder.encode(checkId(packageId, "packageId"));
        require(GET_AASX_BY_PACKAGE_ID);
        return onPackage(packageId, () -> api.getAasxByPackageId(encoded));
    }

    /**
     * Like {@link #getPackage(String)}, but returns empty on 404. Other errors are thrown.
     *
     * @param packageId identifier of the package (not encoded)
     * @return the package, or empty if the server answered 404
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on HTTP errors other than 404, or transport errors
     */
    public Optional<Attachment> findPackage(String packageId) {
        try {
            return Optional.of(getPackage(packageId));
        } catch (PackageNotFoundException e) {
            return Optional.empty();
        }
    }

    /**
     * Streams a package to {@code out} without holding it in memory. {@code out} is flushed but not closed. Errors
     * (e.g. 404) are thrown before anything is written. If the transfer fails half way, {@code out} has received
     * part of the package. The HTTP connection is always released; after a failed write the rest of the package
     * is still read (and discarded) first. Requires SSP-001.
     *
     * @param packageId identifier of the package (not encoded)
     * @param out       the target stream
     * @return content type, file name (as for {@link #getPackage(String)}) and size
     * @throws PackageNotFoundException                on 404
     * @throws UncheckedIOException                    if the package cannot be read or {@code out} cannot be written
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on other HTTP or transport errors
     */
    public AttachmentInfo downloadPackage(String packageId, OutputStream out) {
        var encoded = IdEncoder.encode(checkId(packageId, "packageId"));
        Objects.requireNonNull(out, "out");
        require(GET_AASX_BY_PACKAGE_ID);
        return onPackage(packageId, () -> Downloads.writeTo("AasxFileApi#getAasxByPackageId",
                api.getAasxByPackageIdStreamed(encoded), out));
    }

    /**
     * Streams a package into the file {@code target} (created, or replaced if it exists) without holding it in
     * memory. The file is only opened after a successful response, so an error (e.g. 404) leaves an existing file
     * untouched; a transfer that fails half way deletes the partly written file. Requires SSP-001.
     *
     * @param packageId identifier of the package (not encoded)
     * @param target    the file to write; its directory must exist
     * @return content type, file name (as for {@link #getPackage(String)}) and size
     * @throws PackageNotFoundException                on 404
     * @throws UncheckedIOException                    if the package cannot be read or the file cannot be written
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on other HTTP or transport errors
     */
    public AttachmentInfo downloadPackage(String packageId, Path target) {
        var encoded = IdEncoder.encode(checkId(packageId, "packageId"));
        Objects.requireNonNull(target, "target");
        require(GET_AASX_BY_PACKAGE_ID);
        return onPackage(packageId, () -> Downloads.writeTo("AasxFileApi#getAasxByPackageId",
                api.getAasxByPackageIdStreamed(encoded), target));
    }

    // --- Asynchronous upload (SSP-002, V3.2) ------------------------------------------------------

    /**
     * Starts an asynchronous upload ({@code POST /packages-async}), answered with 202 and a {@code Location} header.
     * Requires SSP-002, V3.2+.
     *
     * @param file   the package; content, content type and file name (required)
     * @param aasIds identifiers (not encoded) of the shells in the package; may be empty
     * @return the handle for {@link #getPackageUploadStatus}, {@link #getPackageUploadResult} and
     *         {@link #awaitPackageUpload}
     * @throws IllegalArgumentException                if {@code file} has no file name or an id is blank
     * @throws IllegalStateException                   if the server answers another 2xx than 202, or no
     *                                                 {@code Location}
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on HTTP or transport errors
     */
    public AsyncHandle postPackageAsync(Attachment file, List<String> aasIds) {
        var upload = upload(file, aasIds);
        require(POST_ASYNC_AASX_PACKAGE);
        return AsyncResponses.toHandle("AasxFileApi#postAsyncAasxPackage",
                api.postAsyncAasxPackage(upload.aasIds(), upload.file(), upload.fileName()));
    }

    /**
     * Returns the status of an asynchronous upload (redirects are not followed: 302 means finished). Requires
     * SSP-002, V3.2+.
     *
     * @param handle the handle returned by {@link #postPackageAsync}
     * @return running (with the server's intermediate result) or finished
     * @throws NotFoundException                       if the handle is unknown or expired
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on other HTTP or transport errors
     */
    public AsyncStatus getPackageUploadStatus(AsyncHandle handle) {
        Objects.requireNonNull(handle, "handle");
        require(GET_AASX_ASYNC_STATUS);
        return AsyncResponses.toStatus("AasxFileAsyncApi#getAasxAsyncStatus",
                asyncApi.getAasxAsyncStatus(handle.handleId()));
    }

    /**
     * Returns the result of a finished asynchronous upload. The spec's result is a {@link BaseOperationResult}
     * ({@code success}, {@code executionState}, messages); it does not contain the package id, which callers find
     * with {@link #getAllPackages(String, PageRequest)}. Requires SSP-002, V3.2+.
     *
     * @param handle the handle returned by {@link #postPackageAsync}
     * @return the result
     * @throws NotFoundException                       if the handle is unknown or expired
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on other HTTP or transport errors
     */
    public BaseOperationResult getPackageUploadResult(AsyncHandle handle) {
        Objects.requireNonNull(handle, "handle");
        require(GET_AASX_ASYNC_RESULT);
        return asyncApi.getAasxAsyncResult(handle.handleId());
    }

    /**
     * Polls the status until the upload has finished, then returns its result. Requires SSP-002, V3.2+; the profile
     * is checked before the first request.
     *
     * @param handle       the handle returned by {@link #postPackageAsync}
     * @param timeout      maximum time to wait
     * @param pollInterval time between status requests
     * @return the result of the finished upload
     * @throws AsyncTimeoutException                   if the upload has not finished within {@code timeout}
     * @throws OperationNotSupportedByProfileException if the active profile does not support this operation
     * @throws AasClientException                      on HTTP or transport errors
     */
    public BaseOperationResult awaitPackageUpload(AsyncHandle handle, Duration timeout, Duration pollInterval) {
        Objects.requireNonNull(handle, "handle");
        Objects.requireNonNull(timeout, "timeout");
        Objects.requireNonNull(pollInterval, "pollInterval");
        require(GET_AASX_ASYNC_STATUS);
        require(GET_AASX_ASYNC_RESULT);
        return AsyncResponses.await(() -> getPackageUploadStatus(handle), () -> getPackageUploadResult(handle),
                timeout, pollInterval);
    }

    // --- Helpers ----------------------------------------------------------------------------------

    /** The form fields of an upload. */
    private record Upload(List<String> aasIds, FormData file, String fileName) {
    }

    private Upload upload(Attachment file, List<String> aasIds) {
        Objects.requireNonNull(file, "file");
        Objects.requireNonNull(aasIds, "aasIds");
        var fileName = AttachmentCodec.requireFileName(file);
        aasIds.forEach(id -> checkId(id, "aasIds"));
        var contentType = Attachment.DEFAULT_CONTENT_TYPE.equals(file.contentType())
                ? AASX_MEDIA_TYPE : file.contentType();
        var part = new FormData(contentType, fileName, file.content());
        if (base64UrlEncodedFormFields) {
            return new Upload(aasIds.isEmpty() ? null : aasIds.stream().map(IdEncoder::encode).toList(), part,
                    IdEncoder.encode(fileName));
        }
        return new Upload(aasIds.isEmpty() ? null : List.copyOf(aasIds), part, fileName);
    }

    private static String checkId(String id, String name) {
        Objects.requireNonNull(id, name);
        if (id.isBlank()) {
            throw new IllegalArgumentException(name + " must not be blank");
        }
        return id;
    }

    private static <T> T onPackage(String packageId, Supplier<T> call) {
        try {
            return call.get();
        } catch (PackageNotFoundException e) {
            throw e;
        } catch (NotFoundException e) {
            throw new PackageNotFoundException(packageId, e);
        }
    }

    // --- Builder ----------------------------------------------------------------------------------

    /**
     * Builder for {@link AasxFileClient}. Configure the profile, API version, authentication and HTTP options
     * through the inherited methods, then call {@link #build()}.
     */
    public static final class Builder extends AbstractAasClientBuilder<AasxFileProfile, Builder, AasxFileClient> {

        private boolean base64UrlEncodedFormFields;

        private Builder(String baseUrl) {
            super(baseUrl);
        }

        @Override
        protected Builder self() {
            return this;
        }

        /**
         * Sends the {@code aasIds} and {@code fileName} form fields of uploads Base64URL-encoded. The spec defines
         * them as plain strings (the default); BaSyx milestone-15 decodes them and answers 400 to plain values.
         *
         * @return this builder
         */
        public Builder base64UrlEncodedFormFields() {
            this.base64UrlEncodedFormFields = true;
            return this;
        }

        /** Creates the client; with {@code detectProfile()} configured, this queries {@code /description}. */
        @Override
        public AasxFileClient build() {
            return new AasxFileClient(config(), base64UrlEncodedFormFields);
        }
    }
}
```

- [ ] **Step 5: Run the test to verify it passes**

Run: `mvn -pl aas.clients.aasx-file -am test -Dtest='AasxFileClientRequestTest' -Dsurefire.failIfNoSpecifiedTests=false -Dgpg.skip=true 2>&1 | grep -E 'Tests run:|FAIL|ERROR|BUILD' | tail -15`
Expected: 13 tests pass; `BUILD SUCCESS`.

- [ ] **Step 6: Commit**

```bash
git add aas.clients.aasx-file/src/main/java/org/eclipse/slm/aas/clients/aasxfile/AasxFileClient.java \
        aas.clients.aasx-file/src/test/java/org/eclipse/slm/aas/clients/aasxfile/Packages.java \
        aas.clients.aasx-file/src/test/java/org/eclipse/slm/aas/clients/aasxfile/AasxFileClientRequestTest.java
git commit -m "feat(clients-aasx-file): Add AasxFileClient"
```

---

### Task 14: Pin streamed downloads

**Files:**
- Test: `aas.clients.aasx-file/src/test/java/org/eclipse/slm/aas/clients/aasxfile/AasxFileClientDownloadTest.java`

A 512 KiB package (larger than every buffer on the way) is served chunked and slowly; 60 failed downloads (more than the 50 connections per route of the shared pool) followed by a successful one show that failures release their connection.

- [ ] **Step 1: Write the test**

Create `aas.clients.aasx-file/src/test/java/org/eclipse/slm/aas/clients/aasxfile/AasxFileClientDownloadTest.java`:

```java
package org.eclipse.slm.aas.clients.aasxfile;

import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import org.eclipse.slm.aas.clients.core.error.ServerErrorException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static com.github.tomakehurst.wiremock.client.WireMock.*;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.eclipse.slm.aas.clients.aasxfile.Packages.*;

/** Streaming downloads: the package is copied to the target, never held in memory, and the connection is freed. */
class AasxFileClientDownloadTest {

    @RegisterExtension
    static WireMockExtension wm = WireMockExtension.newInstance().options(wireMockConfig().dynamicPort()).build();

    private static final byte[] LARGE = largePackage();
    private static final String PATH = "/packages/" + PACKAGE_ID_B64;

    private AasxFileClient client;

    @BeforeEach
    void setUp() {
        client = AasxFileClient.builder(wm.baseUrl()).build();
    }

    private static void stubLargePackage() {
        wm.stubFor(get(PATH).willReturn(aResponse().withStatus(200)
                .withHeader("Content-Type", AasxFileClient.AASX_MEDIA_TYPE)
                .withHeader("X-FileName", "motor.aasx")
                .withBody(LARGE)
                .withChunkedDribbleDelay(16, 50)));
    }

    @Test
    void downloadsLargePackagesToAStream() {
        stubLargePackage();
        var out = new ByteArrayOutputStream();

        var info = client.downloadPackage(PACKAGE_ID, out);

        assertThat(out.toByteArray()).isEqualTo(LARGE);
        assertThat(info.size()).isEqualTo(LARGE.length);
        assertThat(info.contentType()).isEqualTo(AasxFileClient.AASX_MEDIA_TYPE);
        assertThat(info.fileName()).contains("motor.aasx");
        wm.verify(getRequestedFor(urlEqualTo(PATH)).withHeader("Accept", equalTo("*/*")));
    }

    @Test
    void downloadsToAFileAndTakesTheFileNameFromContentDisposition(@TempDir Path dir) throws IOException {
        // BaSyx milestone-15 sends no X-FileName, only a fixed Content-Disposition
        wm.stubFor(get(PATH).willReturn(aResponse().withStatus(200)
                .withHeader("Content-Type", AasxFileClient.AASX_MEDIA_TYPE)
                .withHeader("Content-Disposition", "attachment; filename=test.aasx")
                .withBody(LARGE)));
        var target = dir.resolve("download.aasx");

        var info = client.downloadPackage(PACKAGE_ID, target);

        assertThat(Files.readAllBytes(target)).isEqualTo(LARGE);
        assertThat(info.fileName()).contains("test.aasx");
    }

    @Test
    void notFoundIsThrownBeforeAnythingIsWritten(@TempDir Path dir) throws IOException {
        wm.stubFor(get(PATH).willReturn(aResponse().withStatus(404)
                .withHeader("Content-Type", "application/json")
                .withBody("[{\"code\":404,\"messageType\":\"Error\",\"text\":\"no package\"}]")));
        var out = new ByteArrayOutputStream();
        var existing = Files.writeString(dir.resolve("keep.aasx"), "old");

        assertThatThrownBy(() -> client.downloadPackage(PACKAGE_ID, out))
                .isInstanceOfSatisfying(PackageNotFoundException.class, e -> {
                    assertThat(e.getPackageId()).isEqualTo(PACKAGE_ID);
                    assertThat(e.getMessages().get(0).text()).isEqualTo("no package");
                });
        assertThatThrownBy(() -> client.downloadPackage(PACKAGE_ID, existing))
                .isInstanceOf(PackageNotFoundException.class);

        assertThat(out.size()).isZero();
        assertThat(Files.readString(existing)).isEqualTo("old");
    }

    @Test
    void otherErrorsAreMappedToo() {
        wm.stubFor(get(PATH).willReturn(aResponse().withStatus(500)));

        assertThatThrownBy(() -> client.downloadPackage(PACKAGE_ID, new ByteArrayOutputStream()))
                .isInstanceOf(ServerErrorException.class);
    }

    @Test
    void aFailingTargetDoesNotLeakTheConnection() {
        stubLargePackage();
        OutputStream full = new OutputStream() {
            @Override
            public void write(int b) throws IOException {
                throw new IOException("disk full");
            }

            @Override
            public void write(byte[] b, int off, int len) throws IOException {
                throw new IOException("disk full");
            }
        };

        // more failures than the pool has connections per route (50): a leak would block the last downloads
        for (int i = 0; i < 60; i++) {
            assertThatThrownBy(() -> client.downloadPackage(PACKAGE_ID, full))
                    .isInstanceOf(UncheckedIOException.class).hasMessageContaining("disk full");
        }
        var out = new ByteArrayOutputStream();
        client.downloadPackage(PACKAGE_ID, out);
        assertThat(out.toByteArray()).isEqualTo(LARGE);
    }

    @Test
    void argumentsAreCheckedBeforeAnyRequest() {
        assertThatThrownBy(() -> client.downloadPackage(PACKAGE_ID, (OutputStream) null))
                .isInstanceOf(NullPointerException.class).hasMessage("out");
        assertThatThrownBy(() -> client.downloadPackage(PACKAGE_ID, (Path) null))
                .isInstanceOf(NullPointerException.class).hasMessage("target");
        assertThatThrownBy(() -> client.downloadPackage(" ", new ByteArrayOutputStream()))
                .isInstanceOf(IllegalArgumentException.class);
        wm.verify(0, anyRequestedFor(anyUrl()));
    }
}
```

- [ ] **Step 2: Run the test**

Run: `mvn -pl aas.clients.aasx-file -am test -Dtest='AasxFileClientDownloadTest' -Dsurefire.failIfNoSpecifiedTests=false -Dgpg.skip=true 2>&1 | grep -E 'Tests run:|FAIL|ERROR|BUILD' | tail -15`
Expected: 6 tests pass; `BUILD SUCCESS` (about 5 s).

- [ ] **Step 3: Commit**

```bash
git add aas.clients.aasx-file/src/test/java/org/eclipse/slm/aas/clients/aasxfile/AasxFileClientDownloadTest.java
git commit -m "test(clients-aasx-file): Pin streamed package downloads"
```

---

### Task 15: Pin the asynchronous upload

**Files:**
- Test: `aas.clients.aasx-file/src/test/java/org/eclipse/slm/aas/clients/aasxfile/AasxFileClientAsyncTest.java`

- [ ] **Step 1: Write the test**

Create `aas.clients.aasx-file/src/test/java/org/eclipse/slm/aas/clients/aasxfile/AasxFileClientAsyncTest.java`:

```java
package org.eclipse.slm.aas.clients.aasxfile;

import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import com.github.tomakehurst.wiremock.stubbing.Scenario;
import org.eclipse.slm.aas.clients.core.async.AsyncHandle;
import org.eclipse.slm.aas.clients.core.async.AsyncStatus;
import org.eclipse.slm.aas.clients.core.async.AsyncTimeoutException;
import org.eclipse.slm.aas.clients.core.error.NotFoundException;
import org.eclipse.slm.aas.clients.core.version.ApiVersion;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import java.time.Duration;
import java.util.List;

import static com.github.tomakehurst.wiremock.client.WireMock.*;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.eclipse.slm.aas.clients.aasxfile.Packages.*;

/** Asynchronous upload (V3.2, SSP-002): WireMock only, BaSyx milestone-15 lacks {@code /packages-async}. */
class AasxFileClientAsyncTest {

    @RegisterExtension
    static WireMockExtension wm = WireMockExtension.newInstance().options(wireMockConfig().dynamicPort()).build();

    private static final String RESULT = """
            {"executionState":"Completed","success":true,"messages":[]}""";

    private AasxFileClient client;

    @BeforeEach
    void setUp() {
        client = AasxFileClient.builder(wm.baseUrl()).profile(AasxFileProfile.SSP_002_V3_2).build();
    }

    @Test
    void postPackageAsyncSendsTheUploadAndReturnsTheHandleOfTheLocation() {
        wm.stubFor(post("/packages-async").willReturn(aResponse().withStatus(202)
                .withHeader("Location", wm.baseUrl() + "/packages-async/status/h-1")));

        var handle = client.postPackageAsync(aasx("motor.aasx"), List.of(AAS_ID));

        assertThat(handle.handleId()).isEqualTo("h-1");
        wm.verify(postRequestedFor(urlEqualTo("/packages-async"))
                .withHeader("Content-Type", containing("multipart/form-data"))
                .withRequestBodyPart(aMultipart().withName("aasIds").withBody(equalTo(AAS_ID)).build())
                .withRequestBodyPart(aMultipart().withName("fileName").withBody(equalTo("motor.aasx")).build())
                .withRequestBodyPart(aMultipart().withName("file").withBody(binaryEqualTo(ZIP_BYTES)).build()));
    }

    @Test
    void postPackageAsyncRejectsAnswersWithoutTheAsyncProtocol() {
        wm.stubFor(post("/packages-async").willReturn(aResponse().withStatus(201)));

        assertThatThrownBy(() -> client.postPackageAsync(aasx("motor.aasx"), List.of()))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("202");
    }

    @Test
    void statusIsRunningUntilTheServerRedirects() {
        wm.stubFor(get("/packages-async/status/h-1").inScenario("upload").whenScenarioStateIs(Scenario.STARTED)
                .willReturn(okJson("{\"executionState\":\"Running\"}")).willSetStateTo("done"));
        wm.stubFor(get("/packages-async/status/h-1").inScenario("upload").whenScenarioStateIs("done")
                .willReturn(aResponse().withStatus(302).withHeader("Location", "/packages-async/results/h-1")));

        assertThat(client.getPackageUploadStatus(new AsyncHandle("h-1"))).isInstanceOf(AsyncStatus.Running.class);
        assertThat(client.getPackageUploadStatus(new AsyncHandle("h-1"))).isInstanceOf(AsyncStatus.Finished.class);
        // redirects are not followed
        wm.verify(0, getRequestedFor(urlEqualTo("/packages-async/results/h-1")));
    }

    @Test
    void awaitPollsUntilFinishedAndReturnsTheResult() {
        wm.stubFor(get("/packages-async/status/h-1").inScenario("await").whenScenarioStateIs(Scenario.STARTED)
                .willReturn(okJson("{\"executionState\":\"Running\"}")).willSetStateTo("done"));
        wm.stubFor(get("/packages-async/status/h-1").inScenario("await").whenScenarioStateIs("done")
                .willReturn(aResponse().withStatus(302)));
        wm.stubFor(get("/packages-async/results/h-1").willReturn(okJson(RESULT)));

        var result = client.awaitPackageUpload(new AsyncHandle("h-1"), Duration.ofSeconds(5), Duration.ofMillis(10));

        assertThat(result.success()).isTrue();
        wm.verify(2, getRequestedFor(urlEqualTo("/packages-async/status/h-1")));
        wm.verify(1, getRequestedFor(urlEqualTo("/packages-async/results/h-1")));
    }

    @Test
    void awaitTimesOutWhileTheUploadRuns() {
        wm.stubFor(get("/packages-async/status/h-1").willReturn(okJson("{\"executionState\":\"Running\"}")));

        assertThatThrownBy(() -> client.awaitPackageUpload(new AsyncHandle("h-1"), Duration.ofMillis(100),
                Duration.ofMillis(20))).isInstanceOf(AsyncTimeoutException.class);
        wm.verify(0, getRequestedFor(urlPathMatching("/packages-async/results/.*")));
    }

    @Test
    void unknownHandleIsPlainNotFound() {
        wm.stubFor(get(urlPathMatching("/packages-async/.*")).willReturn(aResponse().withStatus(404)));

        assertThatThrownBy(() -> client.getPackageUploadStatus(new AsyncHandle("gone")))
                .isInstanceOf(NotFoundException.class).isNotInstanceOf(PackageNotFoundException.class);
        assertThatThrownBy(() -> client.getPackageUploadResult(new AsyncHandle("gone")))
                .isInstanceOf(NotFoundException.class).isNotInstanceOf(PackageNotFoundException.class);
    }

    @Test
    void asyncUploadNeedsV32() {
        var v31 = AasxFileClient.builder(wm.baseUrl()).apiVersion(ApiVersion.V3_1).build();

        assertThatThrownBy(() -> v31.postPackageAsync(aasx("motor.aasx"), List.of()))
                .hasMessageContaining("requires V3.2");
        wm.verify(0, anyRequestedFor(anyUrl()));
    }
}
```

- [ ] **Step 2: Run the test**

Run: `mvn -pl aas.clients.aasx-file -am test -Dtest='AasxFileClientAsyncTest' -Dsurefire.failIfNoSpecifiedTests=false -Dgpg.skip=true 2>&1 | grep -E 'Tests run:|FAIL|ERROR|BUILD' | tail -15`
Expected: 7 tests pass; `BUILD SUCCESS`.

- [ ] **Step 3: Commit**

```bash
git add aas.clients.aasx-file/src/test/java/org/eclipse/slm/aas/clients/aasxfile/AasxFileClientAsyncTest.java
git commit -m "test(clients-aasx-file): Pin asynchronous package uploads"
```

---

### Task 16: Pin profile enforcement and detection

**Files:**
- Test: `aas.clients.aasx-file/src/test/java/org/eclipse/slm/aas/clients/aasxfile/AasxFileClientProfileTest.java`

- [ ] **Step 1: Write the test**

Create `aas.clients.aasx-file/src/test/java/org/eclipse/slm/aas/clients/aasxfile/AasxFileClientProfileTest.java`:

```java
package org.eclipse.slm.aas.clients.aasxfile;

import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import org.eclipse.slm.aas.clients.core.async.AsyncHandle;
import org.eclipse.slm.aas.clients.core.paging.PageRequest;
import org.eclipse.slm.aas.clients.core.profile.DetectionFallback;
import org.eclipse.slm.aas.clients.core.profile.OperationNotSupportedByProfileException;
import org.eclipse.slm.aas.clients.core.version.ApiVersion;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import java.io.ByteArrayOutputStream;
import java.time.Duration;
import java.util.List;

import static com.github.tomakehurst.wiremock.client.WireMock.*;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.eclipse.slm.aas.clients.aasxfile.Packages.*;

class AasxFileClientProfileTest {

    @RegisterExtension
    static WireMockExtension wm = WireMockExtension.newInstance().options(wireMockConfig().dynamicPort()).build();

    @Test
    void asyncProfileRejectsTheSynchronousOperationsBeforeSending() {
        var client = AasxFileClient.builder(wm.baseUrl()).profile(AasxFileProfile.SSP_002_V3_2).build();

        assertThatThrownBy(() -> client.getPackage(PACKAGE_ID))
                .isInstanceOf(OperationNotSupportedByProfileException.class)
                .hasMessageContaining("AasxFileServerServiceSpecification/SSP-002");
        assertThatThrownBy(() -> client.downloadPackage(PACKAGE_ID, new ByteArrayOutputStream()))
                .isInstanceOf(OperationNotSupportedByProfileException.class);
        assertThatThrownBy(() -> client.postPackage(aasx("a.aasx"), List.of()))
                .isInstanceOf(OperationNotSupportedByProfileException.class);
        assertThatThrownBy(() -> client.streamAllPackages())
                .isInstanceOf(OperationNotSupportedByProfileException.class);
        wm.verify(0, anyRequestedFor(anyUrl()));
    }

    @Test
    void fullProfileRejectsAsyncUploadBeforeSending() {
        var client = AasxFileClient.builder(wm.baseUrl()).profile(AasxFileProfile.SSP_001_V3_2).build();

        assertThatThrownBy(() -> client.postPackageAsync(aasx("a.aasx"), List.of()))
                .isInstanceOf(OperationNotSupportedByProfileException.class);
        assertThatThrownBy(() -> client.awaitPackageUpload(new AsyncHandle("h"), Duration.ofSeconds(1),
                Duration.ofMillis(10))).isInstanceOf(OperationNotSupportedByProfileException.class);
        assertThat(client.supports(AasxFileOperation.GET_ALL_AASX_PACKAGE_IDS)).isTrue();
        wm.verify(0, anyRequestedFor(anyUrl()));
    }

    @Test
    void detectsWhatBasyxReports() {
        // what BaSyx aasxfileserver milestone-15 reports
        wm.stubFor(get("/description").willReturn(okJson("""
                {"profiles":[
                 "https://admin-shell.io/aas/API/3/0/AasxFileServerServiceSpecification/SSP-001",
                 "https://basyx.org/aas/API/3/0/BaSyxServiceSpecification/SSP-001"]}""")));
        wm.stubFor(get(urlPathEqualTo("/packages")).willReturn(okJson(page(null))));

        var client = AasxFileClient.builder(wm.baseUrl()).detectProfile(DetectionFallback.FAIL).build();

        assertThat(client.apiVersion()).isEqualTo(ApiVersion.V3_0);
        assertThat(client.activeProfiles().profiles()).containsExactly(AasxFileProfile.SSP_001_V3_0);
        assertThat(client.getAllPackages(PageRequest.unpaged()).items()).isEmpty();
        assertThatThrownBy(() -> client.postPackageAsync(aasx("a.aasx"), List.of()))
                .isInstanceOf(OperationNotSupportedByProfileException.class);
    }

    @Test
    void detectsBothProfilesOfV32() {
        wm.stubFor(get("/description").willReturn(okJson("""
                {"profiles":[
                 "https://admin-shell.io/aas/API/3/2/AasxFileServerServiceSpecification/SSP-001",
                 "https://admin-shell.io/aas/API/3/2/AasxFileServerServiceSpecification/SSP-002"]}""")));

        var client = AasxFileClient.builder(wm.baseUrl()).detectProfile().build();

        assertThat(client.apiVersion()).isEqualTo(ApiVersion.V3_2);
        assertThat(client.supports(AasxFileOperation.POST_ASYNC_AASX_PACKAGE)).isTrue();
        assertThat(client.supports(AasxFileOperation.POST_AASX_PACKAGE)).isTrue();
    }
}
```

- [ ] **Step 2: Run the test**

Run: `mvn -pl aas.clients.aasx-file -am test -Dtest='AasxFileClientProfileTest' -Dsurefire.failIfNoSpecifiedTests=false -Dgpg.skip=true 2>&1 | grep -E 'Tests run:|FAIL|ERROR|BUILD' | tail -15`
Expected: 4 tests pass; `BUILD SUCCESS`.

- [ ] **Step 3: Commit**

```bash
git add aas.clients.aasx-file/src/test/java/org/eclipse/slm/aas/clients/aasxfile/AasxFileClientProfileTest.java
git commit -m "test(clients-aasx-file): Pin profile enforcement and detection"
```

---

### Task 17: Spring factory `AasxFileClientFactory`

**Files:**
- Create: `aas.clients.aasx-file/src/main/java/org/eclipse/slm/aas/clients/aasxfile/AasxFileClientFactory.java`
- Test: `aas.clients.aasx-file/src/test/java/org/eclipse/slm/aas/clients/aasxfile/AasxFileClientFactoryTest.java`
- Test: `aas.clients.aasx-file/src/test/java/org/eclipse/slm/aas/clients/aasxfile/AasxFileClientFactorySpringTest.java`

- [ ] **Step 1: Write the failing tests**

Create `aas.clients.aasx-file/src/test/java/org/eclipse/slm/aas/clients/aasxfile/AasxFileClientFactoryTest.java`:

```java
package org.eclipse.slm.aas.clients.aasxfile;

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

class AasxFileClientFactoryTest {

    @Test
    void usesConfiguredUrlWithoutDiscovery() {
        var factory = new AasxFileClientFactory("http://configured:8081", (DiscoveryClient) null);

        var client = factory.getClient();

        assertThat(client.baseUrl()).isEqualTo("http://configured:8081");
        assertThat(client.config().auth()).isNull();
    }

    @Test
    void usesDiscoveredInstanceWithPathAndAuth() {
        var discovery = mock(DiscoveryClient.class);
        when(discovery.getInstances(AasxFileClientFactory.DISCOVERY_SERVICE_ID))
                .thenReturn(List.<ServiceInstance>of(new DefaultServiceInstance("i1", "aasx-file",
                        "aasx", 8081, false, Map.of("path", "api/v3.0"))));
        var auth = new BearerTokenAuthRequestInterceptor("x");

        var client = new AasxFileClientFactory("http://configured", discovery).getClient(auth);

        assertThat(AasxFileClientFactory.DISCOVERY_SERVICE_ID)
                .isEqualTo("aasx-file");
        assertThat(client.baseUrl()).isEqualTo("http://aasx:8081/api/v3.0");
        assertThat(client.config().auth()).isSameAs(auth);
    }

    @Test
    void builderAllowsFurtherConfiguration() {
        var client = new AasxFileClientFactory("http://configured", (DiscoveryClient) null)
                .clientBuilder()
                .profile(AasxFileProfile.SSP_002_V3_2)
                .build();

        assertThat(client.activeProfiles().profiles()).containsExactly(AasxFileProfile.SSP_002_V3_2);
    }
}
```

Create `aas.clients.aasx-file/src/test/java/org/eclipse/slm/aas/clients/aasxfile/AasxFileClientFactorySpringTest.java`:

```java
package org.eclipse.slm.aas.clients.aasxfile;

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
class AasxFileClientFactorySpringTest {

    @Test
    void factoryBeanUsesTheUrlProperty() {
        try (var context = new AnnotationConfigApplicationContext()) {
            context.getEnvironment().getPropertySources().addFirst(new MapPropertySource("test",
                    Map.of("aas.aasx-file.url", "http://configured-aasx:8081/api/v3.0")));
            context.register(AasxFileClientFactory.class);
            context.refresh();

            assertThat(context.getBeanProvider(DiscoveryClient.class).getIfAvailable()).isNull();
            var client = context.getBean(AasxFileClientFactory.class).getClient();

            assertThat(client.baseUrl()).isEqualTo("http://configured-aasx:8081/api/v3.0");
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
                return AasxFileClientFactory.DISCOVERY_SERVICE_ID.equals(serviceId)
                        ? List.of(new DefaultServiceInstance("i1", serviceId, "aasx.example", 1234, false,
                                Map.of("path", "/api")))
                        : List.of();
            }

            @Override
            public List<String> getServices() {
                return List.of(AasxFileClientFactory.DISCOVERY_SERVICE_ID);
            }
        };
        try (var context = new AnnotationConfigApplicationContext()) {
            context.registerBean(DiscoveryClient.class, () -> stub);
            context.register(AasxFileClientFactory.class);
            context.refresh();

            var client = context.getBean(AasxFileClientFactory.class).getClient();

            assertThat(client.baseUrl()).isEqualTo("http://aasx.example:1234/api");
        }
    }
}
```

- [ ] **Step 2: Run the tests to verify they fail**

Run: `mvn -pl aas.clients.aasx-file -am test -Dtest='AasxFileClientFactory*' -Dsurefire.failIfNoSpecifiedTests=false -Dgpg.skip=true 2>&1 | grep -E 'Tests run:|FAIL|ERROR|BUILD' | tail -15`
Expected: `COMPILATION ERROR` — `cannot find symbol … AasxFileClientFactory`.

- [ ] **Step 3: Create the factory**

Create `aas.clients.aasx-file/src/main/java/org/eclipse/slm/aas/clients/aasxfile/AasxFileClientFactory.java`:

```java
package org.eclipse.slm.aas.clients.aasxfile;

import org.eclipse.slm.aas.clients.core.auth.AuthRequestInterceptor;
import org.eclipse.slm.aas.clients.core.spring.ServiceUrlResolver;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.cloud.client.discovery.DiscoveryClient;
import org.springframework.stereotype.Component;

/**
 * Spring entry point. The URL comes from the discovery service {@code aasx-file} (optional metadata {@code path}) or
 * the property {@code aas.aasx-file.url}. The old {@code aas.clients} module had no AASX File Server client.
 *
 * <p>For BaSyx milestone-15 configure {@code clientBuilder().base64UrlEncodedFormFields()}.
 */
@Component
public class AasxFileClientFactory {

    public static final String DISCOVERY_SERVICE_ID = "aasx-file";

    private final String configuredUrl;
    private final DiscoveryClient discoveryClient;

    @Autowired
    public AasxFileClientFactory(@Value("${aas.aasx-file.url:}") String configuredUrl,
                                 ObjectProvider<DiscoveryClient> discoveryClient) {
        this(configuredUrl, discoveryClient.getIfAvailable());
    }

    public AasxFileClientFactory(String configuredUrl, DiscoveryClient discoveryClient) {
        this.configuredUrl = configuredUrl;
        this.discoveryClient = discoveryClient;
    }

    public AasxFileClient getClient() {
        return clientBuilder().build();
    }

    public AasxFileClient getClient(AuthRequestInterceptor auth) {
        return clientBuilder().auth(auth).build();
    }

    /** Builder with the resolved URL, for profile, timeout, version or form field settings. */
    public AasxFileClient.Builder clientBuilder() {
        return AasxFileClient.builder(ServiceUrlResolver.resolve(configuredUrl, discoveryClient, DISCOVERY_SERVICE_ID));
    }
}
```

- [ ] **Step 4: Run the tests to verify they pass**

Run: `mvn -pl aas.clients.aasx-file -am test -Dtest='AasxFileClientFactory*' -Dsurefire.failIfNoSpecifiedTests=false -Dgpg.skip=true 2>&1 | grep -E 'Tests run:|FAIL|ERROR|BUILD' | tail -15`
Expected: 5 tests pass (3 + 2); `BUILD SUCCESS`.

- [ ] **Step 5: Commit**

```bash
git add aas.clients.aasx-file/src/main/java/org/eclipse/slm/aas/clients/aasxfile/AasxFileClientFactory.java \
        aas.clients.aasx-file/src/test/java/org/eclipse/slm/aas/clients/aasxfile/AasxFileClientFactoryTest.java \
        aas.clients.aasx-file/src/test/java/org/eclipse/slm/aas/clients/aasxfile/AasxFileClientFactorySpringTest.java
git commit -m "feat(clients-aasx-file): Add Spring factory"
```

---

### Task 18: AASX File Server test container and integration test

**Files:**
- Create: `aas.test/src/main/java/org/eclipse/slm/aas/testcontainers/AasxFileServerTestContainer.java`
- Test: `aas.clients.aasx-file/src/test/java/org/eclipse/slm/aas/clients/aasxfile/AasxFileClientIntegrationTest.java`

Needs Docker; the image `eclipsebasyx/aasxfileserver:2.0.0-milestone-15` is pulled on first use. The container follows `AasDiscoveryTestContainer` (fixed external port, in-memory backend, health check on `/actuator/health`). A Testcontainers warning "Unexpected error occurred - will proceed to try to wait anyway" during start-up is normal.

- [ ] **Step 1: Create the container**

Create `aas.test/src/main/java/org/eclipse/slm/aas/testcontainers/AasxFileServerTestContainer.java`:

```java
package org.eclipse.slm.aas.testcontainers;

import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.utility.DockerImageName;

/**
 * BaSyx AASX File Server (in-memory backend). Its milestone-15 image expects the {@code aasIds} and
 * {@code fileName} form fields Base64URL-encoded.
 */
public class AasxFileServerTestContainer extends GenericContainer<AasxFileServerTestContainer> {

    public static final String SERVICE_ALIAS = "aasx-file-server";
    public static final int INTERNAL_PORT = 8081;
    public static final String IMAGE_NAME = BasyxImages.image("aasxfileserver");

    private final String externalUrlHost;
    private final int externalUrlPort;

    public AasxFileServerTestContainer() {
        this(builder());
    }

    private AasxFileServerTestContainer(Builder builder) {
        super(DockerImageName.parse(IMAGE_NAME));

        this.externalUrlHost = builder.externalUrlHost;
        this.externalUrlPort = builder.externalUrlPort;

        withNetworkAliases(SERVICE_ALIAS);
        addFixedExposedPort(externalUrlPort, INTERNAL_PORT);
        withEnv("SERVER_PORT", String.valueOf(INTERNAL_PORT));
        withEnv("BASYX_BACKEND", "InMemory");
        withEnv("BASYX_CORS_ALLOWED_ORIGINS", "*");
        withEnv("BASYX_CORS_ALLOWED_METHODS", "GET,POST,PATCH,DELETE,PUT,OPTIONS,HEAD");
        withEnv("MANAGEMENT_ENDPOINTS_WEB_EXPOSURE_INCLUDE", "health,info");
        withEnv("MANAGEMENT_INFO_GIT_ENABLED", "false");
        waitingFor(Wait.forHttp("/actuator/health").forStatusCode(200));
    }

    public String getExternalUrl() {
        return ExternalUrlSupport.buildUrl(externalUrlHost, externalUrlPort);
    }

    public static Builder builder() {
        return new Builder();
    }

    public static final class Builder {
        private String externalUrlHost = "localhost";
        private int externalUrlPort = ExternalUrlSupport.reserveFreePort();

        private Builder() {
            // Builder factory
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

        public AasxFileServerTestContainer build() {
            return new AasxFileServerTestContainer(this);
        }
    }
}
```

- [ ] **Step 2: Write the test**

Create `aas.clients.aasx-file/src/test/java/org/eclipse/slm/aas/clients/aasxfile/AasxFileClientIntegrationTest.java`:

```java
package org.eclipse.slm.aas.clients.aasxfile;

import org.eclipse.digitaltwin.aas4j.v3.model.PackageDescription;
import org.eclipse.slm.aas.clients.core.attachment.Attachment;
import org.eclipse.slm.aas.clients.core.error.BadRequestException;
import org.eclipse.slm.aas.clients.core.error.NotFoundException;
import org.eclipse.slm.aas.clients.core.paging.PageRequest;
import org.eclipse.slm.aas.clients.core.profile.DetectionFallback;
import org.eclipse.slm.aas.clients.core.version.ApiVersion;
import org.eclipse.slm.aas.testcontainers.AasxFileServerTestContainer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.eclipse.slm.aas.clients.aasxfile.Packages.largePackage;

/**
 * BaSyx AASX File Server milestone-15. It needs Base64URL-encoded {@code aasIds} and {@code fileName} form fields,
 * has no {@code /packages-async} and always names downloads {@code test.aasx}.
 */
@Testcontainers
class AasxFileClientIntegrationTest {

    @Container
    static final AasxFileServerTestContainer SERVER = AasxFileServerTestContainer.builder().build();

    private static final byte[] PACKAGE = largePackage();

    private String shellId;
    private AasxFileClient client;

    @BeforeEach
    void setUp() {
        shellId = "urn:it:" + UUID.randomUUID() + ":aas";
        client = AasxFileClient.builder(SERVER.getExternalUrl())
                .detectProfile(DetectionFallback.FAIL)
                .base64UrlEncodedFormFields()
                .build();
    }

    @Test
    void detectsTheFullProfile() {
        assertThat(client.apiVersion()).isEqualTo(ApiVersion.V3_0);
        assertThat(client.activeProfiles().profiles()).containsExactly(AasxFileProfile.SSP_001_V3_0);
    }

    @Test
    void uploadsListsDownloadsReplacesAndDeletesPackages(@TempDir Path dir) throws IOException {
        var created = client.postPackage(Attachment.of(PACKAGE, null, "motor.aasx"), List.of(shellId));

        var packageId = created.getPackageId();
        assertThat(created.getAasIds()).containsExactly(shellId);
        assertThat(client.getAllPackages(shellId, PageRequest.unpaged()).items())
                .extracting(PackageDescription::getPackageId).containsExactly(packageId);

        var buffered = client.getPackage(packageId);
        assertThat(buffered.content()).isEqualTo(PACKAGE);
        assertThat(buffered.contentType()).isEqualTo(AasxFileClient.AASX_MEDIA_TYPE);
        assertThat(buffered.fileName()).contains("test.aasx"); // fixed by milestone-15

        var out = new ByteArrayOutputStream();
        assertThat(client.downloadPackage(packageId, out).size()).isEqualTo(PACKAGE.length);
        assertThat(out.toByteArray()).isEqualTo(PACKAGE);
        var target = dir.resolve("motor.aasx");
        client.downloadPackage(packageId, target);
        assertThat(Files.readAllBytes(target)).isEqualTo(PACKAGE);

        client.putPackage(packageId, Attachment.of(new byte[] {'P', 'K', 5, 6}, null, "v2.aasx"), List.of(shellId));
        assertThat(client.getPackage(packageId).content()).containsExactly('P', 'K', 5, 6);

        client.deletePackage(packageId);
        assertThat(client.findPackage(packageId)).isEmpty();
        assertThatThrownBy(() -> client.downloadPackage(packageId, target))
                .isInstanceOf(PackageNotFoundException.class);
        assertThat(Files.readAllBytes(target)).isEqualTo(PACKAGE); // untouched by the failed download
        assertThatThrownBy(() -> client.deletePackage(packageId)).isInstanceOf(PackageNotFoundException.class);
    }

    @Test
    void pagesWithCursor() {
        client.postPackage(Attachment.of(new byte[] {'P', 'K'}, null, "a.aasx"), List.of(shellId));
        client.postPackage(Attachment.of(new byte[] {'P', 'K'}, null, "b.aasx"), List.of(shellId));

        var first = client.getAllPackages(shellId, PageRequest.of(1));

        assertThat(first.items()).hasSize(1);
        assertThat(first.nextCursor()).isPresent();
        assertThat(client.streamAllPackages(shellId, 1)).hasSize(2);
    }

    @Test
    void behaviourMilestone15DeviatesIn() {
        var plain = AasxFileClient.builder(SERVER.getExternalUrl()).build();
        // plain form fields, as the spec defines them, are rejected
        assertThatThrownBy(() -> plain.postPackage(Attachment.of(new byte[] {'P', 'K'}, null, "a.aasx"),
                List.of(shellId))).isInstanceOf(BadRequestException.class);
        // PUT does not create
        assertThatThrownBy(() -> client.putPackage("missing", Attachment.of(new byte[] {'P', 'K'}, null, "a.aasx"),
                List.of(shellId))).isInstanceOf(PackageNotFoundException.class);
        // no asynchronous upload
        var v32 = AasxFileClient.builder(SERVER.getExternalUrl()).apiVersion(ApiVersion.V3_2)
                .base64UrlEncodedFormFields().build();
        assertThatThrownBy(() -> v32.postPackageAsync(Attachment.of(new byte[] {'P', 'K'}, null, "a.aasx"),
                List.of(shellId))).isInstanceOf(NotFoundException.class);
    }
}
```

- [ ] **Step 3: Run the test**

Run: `mvn -pl aas.clients.aasx-file -am test -Dtest='AasxFileClientIntegrationTest' -Dsurefire.failIfNoSpecifiedTests=false -Dgpg.skip=true 2>&1 | grep -E 'Tests run:|FAIL|ERROR|BUILD' | tail -15`
Expected: 4 tests pass; `BUILD SUCCESS`.

- [ ] **Step 4: Run the whole module**

Run: `mvn -pl aas.clients.aasx-file -am test -Dsurefire.failIfNoSpecifiedTests=false -Dgpg.skip=true 2>&1 | grep -E 'Tests run:|FAIL|ERROR|BUILD' | tail -15`
Expected: `aas.clients.aasx-file` 41 tests pass (2 + 13 + 6 + 7 + 4 + 3 + 2 + 4); `BUILD SUCCESS`.

- [ ] **Step 5: Commit**

```bash
git add aas.test/src/main/java/org/eclipse/slm/aas/testcontainers/AasxFileServerTestContainer.java \
        aas.clients.aasx-file/src/test/java/org/eclipse/slm/aas/clients/aasxfile/AasxFileClientIntegrationTest.java
git commit -m "test(clients-aasx-file): Add AASX file server container and integration test"
```

---

### Task 19: Update the spec and run the full build

**Files:**
- Modify: `docs/superpowers/specs/2026-12-03-aas-clients-redesign-design.md`

- [ ] **Step 1: Attachments (section 3.8)**

In the bullet that starts with `` - `Attachment` (`core.attachment`, immutable) ``, replace

```markdown
Content is buffered (downloads are read once, without a second copy): Feign buffers request bodies anyway, and streamed downloads would need `doNotCloseAfterDecode` and caller-side closing. Streaming of large AASX packages is left to phase 6.
```

with

```markdown
Content is buffered (downloads are read once, without a second copy): Feign buffers request bodies anyway. Since phase 6 a download takes its file name from the `X-FileName` header if present (AASX File Server API), otherwise from `Content-Disposition`; large AASX packages can be streamed instead of buffered (see 3.13).
```

- [ ] **Step 2: Shared utilities (section 3.9), first paragraph**

In the first paragraph of 3.9, replace

```markdown
Base64URL ID encoding (including `SpecificAssetId`s for `assetIds` query parameters: Base64URL of their JSON),
```

with

```markdown
Base64URL ID encoding (including `SpecificAssetId`s for `assetIds` query parameters and `Reference`s for `isCaseOf`/`dataSpecificationRef`: Base64URL of their JSON),
```

- [ ] **Step 3: Shared utilities (section 3.9), attachments**

In the same paragraph, replace

```markdown
exception hierarchy, `Attachment`, operation DTOs,
```

with

```markdown
exception hierarchy, `Attachment`, `AttachmentInfo` and `Downloads` (streamed downloads, phase 6), operation DTOs,
```

- [ ] **Step 4: Decoder paragraph (section 3.9)**

In the paragraph that starts with ``The default decoder (`AasDecoder`)``, replace

```markdown
endpoints that must stream large payloads (AASX) need their own decoder plus Feign's `doNotCloseAfterDecode`, to be added in phase 6 if needed.
```

with

```markdown
endpoints that must stream large payloads (AASX) declare `feign.Response` as return type, which Feign hands over undecoded and open, and copy it with `Downloads` (see 3.13).
```

- [ ] **Step 5: Internal classes (section 3.9)**

In the paragraph that starts with `**Internal classes.**`, replace

```markdown
`AasJson`, `ValueOnlyJackson`, `AttachmentCodec`,
```

with

```markdown
`AasJson`, `ValueOnlyJackson`, `AttachmentCodec`, `Downloads`,
```

- [ ] **Step 6: New section 3.13**

Insert the following section directly before the heading `## 4. Testing` (after the last bullet of 3.12, `` - **BaSyx milestone-15 (`aas-environment`).** … ``):

```markdown
### 3.13 AASX File Server and Concept Description Repository specifics (phase 6)

- **Modules and names.** `aas.clients.concept-description-repository` (→ core) with `org.eclipse.slm.aas.clients.conceptdescriptionrepository.ConceptDescriptionRepositoryClient` (the FQCN of the old `aas.clients` client, see §2) and `ConceptDescriptionRepositoryClientFactory` (property `aas.concept-descriptions-repository.url`, the old client's key with the plural "descriptions"; discovery id `concept-description-repository`, new, because the old client had no factory); `aas.clients.aasx-file` (→ core) with `org.eclipse.slm.aas.clients.aasxfile.AasxFileClient` and `AasxFileClientFactory` (`aas.aasx-file.url`, `aasx-file`; the old module had no AASX client).
- **Concept descriptions.** `GET /concept-descriptions` (`ConceptDescriptionFilter`: `idShort`, `isCaseOf`, `dataSpecificationRef`; the two references are sent as the Base64URL of their AAS JSON, `IdEncoder.encodeReference`), `POST`, `GET`/`PUT`/`DELETE /concept-descriptions/{id}`, `POST /query/concept-descriptions` (V3.1+), `GET /concept-descriptions/$recent-changes` (V3.2, `ConceptDescriptionRecentChangesFilter`: `createdFrom`, `updatedFrom`; entries are `ConceptDescriptionRecentChange` records with string `type`/`createdAt`/`updatedAt`, because the V3.2 spec declares the response as a single `ConceptDescription` and defines no recent-change schema), `GET /concept-descriptions/{id}/$signed` (V3.2, JWS as `text/plain`) and `/serialization`. No PATCH, no `$history`. Same conventions as 3.12: `getConceptDescription`/`findConceptDescription`, `upsertConceptDescription` (POST, PUT on 409), `streamAllConceptDescriptions` (4 overloads), `ConceptDescriptionNotFoundException` from `getConceptDescription`, `putConceptDescription`, `deleteConceptDescription` and the PUT fallback of upsert; `getSignedConceptDescription` throws a plain `NotFoundException`.
- **Concept description profiles.** SSP-001 Full (V3.0+; adds `$recent-changes` in V3.2), SSP-002 Query (V3.1+), SSP-003 Signature (V3.2). SwaggerHub operation counts incl. `/description`: Full 7/7/8, Query 2, Signature 2. BaSyx reports `ConceptDescriptionServiceSpecification/SSP-001` instead of `ConceptDescriptionRepositoryServiceSpecification/SSP-001`; `ConceptDescriptionRepositoryProfile.matches` accepts both names (same version and profile id).
- **AASX packages.** `GET /packages` (optional `aasId` filter, Base64URL; paging) → `PackageDescription` (aas4j), `POST /packages` → `PackageDescription`, `GET`/`PUT`/`DELETE /packages/{packageId}` (the path carries the Base64URL of the raw package id from the description), and the V3.2 Async profile: `POST /packages-async` (202 + `Location` → `AsyncHandle`), `GET /packages-async/status/{handleId}` (redirects not followed), `GET /packages-async/results/{handleId}` (`BaseOperationResult`), `awaitPackageUpload`. Profiles: SSP-001 Full (V3.0+, 6 operations incl. `/description`), SSP-002 Async upload (V3.2, 4). No `/serialization`. `PackageNotFoundException` from `getPackage`, both `downloadPackage` methods, `putPackage` and `deletePackage`; `findPackage` returns empty; the async status and result throw a plain `NotFoundException`.
- **Uploads.** `multipart/form-data` with `aasIds` (one part per id, left out when the list is empty), `file` and `fileName`, sent from an `Attachment` (file name required); the generic `application/octet-stream` of an `Attachment` is sent as `application/asset-administration-shell-package` (the spec's encoding of the file part), any other content type as is. Uploads stay in memory, because Feign buffers request bodies. The builder option `base64UrlEncodedFormFields()` sends `aasIds` and `fileName` Base64URL-encoded, as BaSyx milestone-15 requires (plain values → 400); the default follows the spec (plain strings).
- **Downloads and streaming (decision).** `getPackage(id)` returns an `Attachment` (in memory). `downloadPackage(id, OutputStream)` and `downloadPackage(id, Path)` stream the package and return an `AttachmentInfo` (content type, file name, size): the Feign method returns `feign.Response`, which Feign hands over undecoded and unclosed, and core's `Downloads.writeTo` checks the status (non-2xx → the usual exceptions via `AasErrorDecoder`, before anything is written), copies the body and always closes the response, which returns the pooled connection (feign-hc5 drains the rest of the body on close). The `Path` variant opens the file only after a 2xx status, so an error leaves an existing file untouched, and deletes a partly written file. Rejected: returning an `InputStream` (every caller would have to close it, or the pool of 50 connections per route runs dry) and Feign's `doNotCloseAfterDecode` (it applies to the whole Feign target, so error and `void` responses would leak too). The file name comes from `X-FileName` (spec), otherwise from `Content-Disposition`.
- **SwaggerHub facts.** AASX: all 11 entries (V3.0, V3.0.1 – V3.0.4, V3.1.0 – V3.1.3 SSP-001, V3.2.0 SSP-001 and SSP-002) resolve and are labelled correctly; the V3.2 example profile list names a `3/1/…/SSP-002` that does not exist; PUT answers 204/404 in V3.0 and 201/204 from V3.1; `Location` on POST from V3.0.4. CD repository: 16 entries; `V3.1.3_SSP-001` is mislabeled (contains the AAS Service Read profile), and `DiscoveryServiceSpecification/V3.2.0_SSP-001` contains the CD Signature profile; PUT answers 201/204 from V3.1; `/serialization` serves AASX as `application/aas+zip` in V3.2.
- **BaSyx milestone-15.** CD repository (`conceptdescription-repository` image and `aas-environment` behave the same): POST 201, duplicate 409, PUT of a missing id 404 (no create), PATCH 405; paging cursor = Base64URL of the last id, a full last page still returns a cursor, `limit=0` → 500; `isCaseOf`/`dataSpecificationRef` must be the Base64URL of the reference JSON (member order irrelevant; the Base64URL of a key value → 400); only one filter criterion per request (two → 400); query, `$signed` → 404, `$recent-changes` → 400 (parsed as an id); `/serialization` without `aasIds` → 400 and with them returns no concept descriptions (WireMock-only). AASX File Server (`aasxfileserver` image, port 8081): reports `AasxFileServerServiceSpecification/SSP-001` (V3.0); `aasIds` and `fileName` form fields must be Base64URL-encoded; POST 201 without `Location`; download headers `Content-Type: application/asset-administration-shell-package` and a fixed `Content-Disposition: attachment; filename=test.aasx`, no `X-FileName`, chunked; PUT of a missing package 404; `aasId` filter needs Base64URL; cursor = Base64URL of the last package id; `/packages-async` → 404; `aas-environment` has no `/packages`.
```

- [ ] **Step 7: Testing table (section 4)**

In the container table, replace the two rows

```markdown
| concept-description-repository | `aas-environment` (contains the CD repository) |
| aasx-file | `aasxfileserver` image (exists for milestone-15) |
```

with

```markdown
| concept-description-repository | `aas-environment` (contains the CD repository; query, recent changes, `$signed` and `/serialization` are WireMock-only — pinned by an integration test) |
| aasx-file | `aasxfileserver` image (`AasxFileServerTestContainer`, new in phase 6; form fields Base64URL-encoded; `/packages-async` is WireMock-only) |
```

- [ ] **Step 8: Phase 6 item (section 5)**

Replace the phase 6 item

```markdown
6. **AASX File Server and Concept Description Repository:** `aasx-file`, `concept-description-repository`.
```

with

```markdown
6. **AASX File Server and Concept Description Repository:** `aasx-file`, `concept-description-repository`; streamed AASX downloads (`Downloads`, `AttachmentInfo`) and `IdEncoder.encodeReference` in core (see 3.13).
```

- [ ] **Step 9: Phase 7 migration notes (section 5)**

In the phase 7 item, after the bullet that starts with `   - Shell repository:`, insert a bullet: replace

```markdown
   - `SubmodelServiceClient.boundTo` now rejects
```

with

```markdown
   - Concept description repository: the old `ConceptDescriptionRepositoryClient` was itself a Spring `@Component` built from `aas.concept-descriptions-repository.url`; inject `ConceptDescriptionRepositoryClientFactory` (same property) and call `getClient()`. `createOrUpdateConceptDescription` (which logged and swallowed errors) → `upsertConceptDescription`, which throws; `getConceptDescription(id)` (returned an empty `Optional` on every error) → `findConceptDescription(id)` (empty on 404 only) or the new `getConceptDescription(id)`, which throws `ConceptDescriptionNotFoundException`.
   - `SubmodelServiceClient.boundTo` now rejects
```

- [ ] **Step 10: Run the whole build**

Run: `mvn clean verify -Dgpg.skip=true 2>&1 | grep -E 'Tests run: [0-9]+, Fail[^-]*$|Reactor Summary|SUCCESS|FAILURE|BUILD' | grep -v ' in ' | tail -30`
Expected: every module `SUCCESS` and `BUILD SUCCESS`. Test totals per module (unit + integration tests): `aas.clients.core` 473, `aas.clients.aasx-file` 41, `aas.clients.concept-description-repository` 38, `aas.clients.discovery` 44, `aas.clients.shell-registry` 86, `aas.clients.submodel-registry` 53, `aas.clients.submodel-service` 82, `aas.clients.shell-service` 38, `aas.clients.submodel-repository` 43, `aas.clients.shell-repository` 34 (old `aas.clients` 52, `aas.repositories` 12, `aas.test` 1 skipped, unchanged). Needs Docker; takes several minutes.

- [ ] **Step 11: Check that no attribution slipped into commits and nothing unrelated was committed**

Run: `git log main..HEAD --format=%B | grep -ci -E 'co-authored-by|generated with|claude'`
Expected: `0`

Run: `git status --short`
Expected: only `?? .claude/` and `?? docs/superpowers/plans/2026-09-17-aas-operation-invoke.md` (plus the spec, until the next step commits it).

- [ ] **Step 12: Commit**

```bash
git add docs/superpowers/specs/2026-12-03-aas-clients-redesign-design.md
git commit -m "docs: Record phase 6 AASX file and concept description decisions in clients design spec"
```
