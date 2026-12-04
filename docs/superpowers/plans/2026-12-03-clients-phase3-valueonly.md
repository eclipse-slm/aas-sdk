# Clients Redesign Phase 3: ValueOnly Support in Core — Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Add ValueOnly support ("Format Value") to `aas.clients.core`: a generic, immutable `ValueOnly`/`ValueNode` tree with its own exact JSON codec and idShort-path access, a typed `ValueOnlyMapper` that writes aas4j submodels and elements as ValueOnly and merges ValueOnly payloads onto copies of a reference model, and Feign encoder/decoder support for `ValueOnly` bodies, so that phase 4 can declare methods such as `ValueOnly getSubmodelValue(...)`.

**Architecture:** A new package `org.eclipse.slm.aas.clients.core.valueonly`. `ValueNode` is a sealed interface (object, list, text/number/boolean scalars, null) built from records; `ValueJson` (package-private) parses and writes it with Jackson's streaming API so that numbers stay exact and duplicate keys are rejected. `ValueOnly` wraps a root node and resolves idShort paths (`IdShortPath`, package-private). `ValueOnlyMapper` is the public facade over two package-private workers: `ValueOnlySerializer` (aas4j → tree) and `ValueOnlyApplier` (tree → aas4j, always on a deep copy); `XsdValues` maps `xs:` lexical values to JSON types and back; errors are `ValueOnlyMappingException` with the idShort path. `AasDecoder` and `AasJsonEncoder` special-case `ValueOnly`. No client module changes.

**Tech Stack:** Java 21, Maven, aas4j 2.0.2 (`aas4j-dataformat-json`, model API only), Jackson 2.21 (`jackson-core` streaming API, already on the core classpath through aas4j and `feign-jackson`), OpenFeign 13.19, JUnit 5/6 with `junit-jupiter-params`, AssertJ, WireMock 3.13.2.

**Spec:** `docs/superpowers/specs/2026-12-03-aas-clients-redesign-design.md` (§3.6, §3.7, §3.8, §3.9, §4)

---

## Context for the engineer

### Repository and conventions

- Repo root: `/home/operation/Development/aas-sdk`. Multi-module Maven build; parent `pom.xml` (groupId `org.eclipse.slm`, artifactId `aas`, version `1.1.0-SNAPSHOT`). This phase touches **only** `aas.clients.core` and the spec. Do not touch the old `aas.clients` module or any client module.
- Work on the branch `feature/clients-phase3-valueonly`. It is already checked out; stay on it.
- **Commit messages must not contain any AI or co-author attribution** (no `Co-Authored-By`, no "Generated with", no session links). This applies to every commit of this plan, whatever a tool suggests.
- The working tree contains untracked files that are not part of this work: `.claude/` and `docs/superpowers/plans/2026-09-17-aas-operation-invoke.md`. Never commit them. Always `git add` explicit paths, never `git add -A` or `git add .`.
- The root POM puts JUnit 5 (Jupiter 6.1), `junit-jupiter-params`, AssertJ and Mockito on every module's test classpath. Do not declare them. `jackson-core` and `jackson-databind` 2.21 come with `aas4j-dataformat-json` and `feign-jackson`; do not add dependencies.
- `AasJson.mapper()` (core `http` package) is the shared aas4j-configured Jackson mapper. It serializes aas4j model objects in format "Normal" (`DataTypeDefXsd.INT` → `"xs:int"`, `EntityType.SELF_MANAGED_ENTITY` → `"SelfManagedEntity"`) and deserializes interfaces such as `Submodel`, `SubmodelElement` (polymorphic by `modelType`) and `Reference` into `Default…` classes. It ignores unknown properties, so `{"foo":1}` silently becomes an empty `DefaultReference`; the applier therefore checks the shape of references itself.
- Javadoc style: short sentences, `{@code …}`; public infrastructure used only by clients carries `<b>Internal:</b> used by client implementations; not part of the public API and may change without notice.` This phase adds **public API** for users (`ValueNode`, `ValueOnly`, `ValueOnlyMapper`, `ValueOnlyMappingException`), which therefore does **not** get that line; the helpers are package-private.
- Every class must be immutable where it is a value (`ValueNode`, `ValueOnly`, `ValueOnlyMapper`). `ValueNode` and `ValueOnly` must not depend on Feign or aas4j.

### Why our own implementation (aas4j reuse decision)

aas4j 2.0.2 ships **no** ValueOnly support: `aas4j-dataformat-json-2.0.2.jar` contains only `JsonSerializer`, `JsonDeserializer`, `JsonMapperFactory`, `JsonSchemaValidator`, `SimpleAbstractTypeResolverFactory` and mixins; `aas4j-dataformat-core` and `aas4j-model` have no value-only classes either (checked with `jar tf`; the same holds for aas4j 3.0.1 in the local repository). Eclipse BaSyx has a ValueOnly mapper (`org.eclipse.digitaltwin.basyx.submodelservice.value.*`), but the spec forbids BaSyx dependencies and the probe below shows it deviates from the spec in several places. We therefore implement it ourselves on top of the aas4j model API and Jackson's streaming API, and reuse `AasJson.mapper()` only for the parts that are format "Normal" by definition (References, SpecificAssetIds in Normal form, enum spelling, deep copies).

### Normative sources (checked 2026-12-03)

- **V3.0:** IDTA-01002-3-0 Part 2 (API), clause 11.4.2/11.4.3 "ValueOnly-Serialization", and the OpenAPI schemas `Plattform_i40/Part2-API-Schemas` V3.0 … V3.0.4 (SwaggerHub domain, `https://api.swaggerhub.com/domains/Plattform_i40/Part2-API-Schemas/V3.0.4`).
- **V3.1+:** the chapter moved to **Part 1** (IDTA-01001 V3.1/V3.2, "Format Value (Value-Only Serialization) in JSON", `admin-shell-io/aas-specs-metamodel` `documentation/IDTA-01001/modules/ROOT/pages/mappings/encodings/valueonly.adoc` and `valueonly-json-schema.adoc`, tags v3.1.2 and v3.2.0), plus the OpenAPI schemas `Part2-API-Schemas` V3.1.0 … V3.1.3, V3.2.0 and `aas-specs-api` tag v3.2.1 `Part2-API-Schemas/openapi.yaml`. Part 2 changelog: "Transfer of chapters on formats Metadata, Paths and Value-Only from Part 2 API to Part 1 Metamodel".
- Endpoint schemas (SwaggerHub `SubmodelServiceSpecification` V3.0.4/V3.1.3/V3.2.0 SSP-001): `GET/PATCH /submodel/$value` → `SubmodelValue` (= `ValueOnly`, an object); `GET/PATCH /submodel/submodel-elements/{idShortPath}/$value` → `SubmodelElementValue` (the **bare** value); `GET /submodel/submodel-elements/$value` → `GetSubmodelElementsValueResult` (`{paging_metadata, result: object}`, an array before V3.0.4); `POST …/{idShortPath}/invoke/$value` and `…/invoke-async/$value` take `OperationRequestValueOnly` (`{inputArguments: ValueOnly, inoutputArguments: ValueOnly, clientTimeoutDuration}`), `GET …/operation-results/{handleId}/$value` returns `OperationResultValueOnly`. Note: the path segment is `invoke`, not `$invoke`.

### Normative rules per element type (what the mapper implements)

Inside a submodel, collection, `statements` or `annotations`, an element is written as a member `"<idShort>": <value>`. A **single element** (`…/submodel-elements/{idShortPath}/$value`) is the **bare** `<value>` without its idShort: `5000`, not `{"MaxRotationSpeed": 5000}`. Both the spec text ("Property is serialized as ${Property/value}"), its examples (Part 2 annex: Property → `5000`, collection → `{"MaxRotationSpeed": 5000}`) and BaSyx agree. A submodel is the unnamed object of its elements.

| Element | ValueOnly value | V3.0 vs V3.1+ | Empty / null (our rule) |
|---|---|---|---|
| Property | JSON primitive typed by `valueType` (see next table) | same | no value → member left out; as list item or single element → `null` |
| MultiLanguageProperty | `[{"de": "Hallo"}, {"en": "Hello"}]` (Part 1, BaSyx). The V3.0.x OpenAPI describes it as `type: object` with language keys; reading accepts `{"de": "…", "en": "…"}` too | same | empty → left out; `[]` as list item / single element |
| Range | `{"min": …, "max": …}`, each typed like a Property with the Range's `valueType`; missing side left out | V3.0.3+ schema: `RangeValueType` string/number/boolean; V3.1 OpenAPI says `number` only (wrong for `xs:date` ranges; Part 1 schema keeps string/number/boolean). We follow Part 1 | both missing → left out |
| File | `{"contentType": "…", "value": "…"}` | V3.0/V3.0.1: `value` required; V3.0.2+: optional, non-empty | null/empty `value` and null `contentType` are left out; both missing → element left out |
| Blob | `{"contentType": "…", "value": "<Base64>"}` (standard Base64, value optional, e.g. with `extent=WithoutBlobValue`) | V3.0/V3.0.1: `value` required; V3.0.2+: optional | as File |
| ReferenceElement | the Reference in format "Normal": `{"type": "ModelReference", "keys": [...]}` (+ `referredSemanticId`) | V3.0 OpenAPI `ReferenceValue` = `{type, keys}`; V3.1.3+ uses the full `Reference` incl. `referredSemanticId` (changelog #521). We always write what aas4j writes | null → left out / `null` |
| RelationshipElement | `{"first": <Reference>, "second": <Reference>}` | same | missing reference left out |
| AnnotatedRelationshipElement | as Relationship plus `"annotations"` | **V3.0: `annotations` is an array of one-member objects** `[{"AppliedRule": "…"}, {"Weight": 7}]`; **V3.1+: one object** `{"AppliedRule": "…", "Weight": 7}`. (Pre-V3.0.2 key was `annotation`.) The IDTA-01001 annex example still shows the array form even in V3.2 | no annotation values → `annotations` left out; `withLegacyAnnotationKey(true)` writes the key `annotation` (same shape) |
| Entity | `{"statements": …, "entityType": "SelfManagedEntity", "globalAssetId": "<string>", "specificAssetIds": [ … ]}`, all optional | **V3.0: `statements` is an array of one-member objects; V3.1+: one object.** `globalAssetId` is a **string** in every version (some Part 1 examples still show a Reference object; the schemas say string). `entityType` required in V3.0 OpenAPI, optional later | members without value are left out |
| SpecificAssetId (in Entity) | OpenAPI (all versions): `SpecificAssetIdValue` "key-attribute as JSON-property name, value as value" → `{"serial": "sn-1"}`; Part 1 schema: `{(.*?): string}`; Part 1 *text*: format "Normal" (`{"name": …, "value": …}`) — the sources contradict each other | same | we **write** `{"<name>": "<value>"}` plus `"externalSubjectId": <Reference>` when set (exactly what BaSyx writes); we **read** both forms (deliberate decision, see design decision 10) |
| BasicEventElement | `{"observed": <Reference>}` | same | missing `observed` left out |
| SubmodelElementCollection | object keyed by idShort of its children | same | empty → `{}` (always written; Part 2 annex shows `"RotationSpeed": {}` for level=core) |
| SubmodelElementList | array of the children's values in order; children's idShorts are ignored | V3.2 adds: "all elements within a SubmodelElementList shall be displayed even if they are empty (handled as if they are mandatory)" | empty → `[]`; empty items → `null`/`[]`/`{}`, never dropped (keeps indices; we apply the V3.2 rule to all versions). A list whose items have no ValueOnly form (Operations) is left out |
| Submodel | object keyed by idShort | same | no elements → `{}` |
| Operation, Capability | no ValueOnly form; left out (V3.2 text names both). Requesting `$value` of one is a 400 per spec | same | `toValueOnly(operation)` throws `ValueOnlyMappingException` |

Data type → JSON type (IDTA-01001 "Data type to value mapping"):

| `valueType` | JSON | Examples (lexical → JSON) |
|---|---|---|
| `xs:string`, `xs:anyURI`, `xs:date`, `xs:time`, `xs:dateTime`, `xs:duration`, `xs:gYear`, `xs:gMonth`, `xs:gDay`, `xs:gYearMonth`, `xs:gMonthDay`, `xs:hexBinary`, `xs:base64Binary` (and `xs:dateTimeStamp`, `xs:yearMonthDuration`, `xs:dayTimeDuration`, `rdf:langString`, which aas4j 2.0.2 does not model) | string | `2000-01-01T14:23:00.66372+14:00` → `"2000-01-01T14:23:00.66372+14:00"`, `P30D` → `"P30D"` |
| `xs:boolean` | boolean | `true`/`1` → `true`, `false`/`0` → `false` |
| `xs:decimal`, `xs:integer`, `xs:double`, `xs:float`, `xs:byte`, `xs:short`, `xs:int`, `xs:long`, `xs:unsignedByte`, `xs:unsignedShort`, `xs:unsignedInt`, `xs:unsignedLong`, `xs:positiveInteger`, `xs:nonNegativeInteger`, `xs:negativeInteger`, `xs:nonPositiveInteger` | number | `5000` → `5000`, `100000.00` → `100000.00` (scale kept), `126789675432332938792837429837429837429` → same digits (no 2^53 rounding in our codec), `234.567e8` → `23456700000` (we write plain notation) |

Spec notes we implement: `INF`, `-INF` and `NaN` have no JSON number form (writing them throws; reading them as strings is accepted); JSON only knows `true`/`false`, so `"1"`/`"0"` are converted when writing; "Roundtrip conversion from Normal to ValueOnly format may not result in the original payload" (e.g. `234.567e8` comes back as `23456700000`).

Reading JSON numbers back into aas4j strings: integer types → exact integer digits (`5000.0` → `5000`, `1.5` → error); `xs:decimal` → plain (`100000.00`); `xs:double`/`xs:float` → `BigDecimal.toString()` (`2.5`, `1E+300`). JSON strings are accepted for **every** type (BaSyx sends all property values as strings), but are validated for numeric and boolean types (`"abc"` for `xs:int` is an error).

### Design decisions

1. **Version handling:** `ValueOnlyMapper.forVersion(ApiVersion)` (default `create()` = `ApiVersion.latest()`). The version only changes what is **written** (the `statements`/`annotations` shape). Reading accepts both shapes on every version, plus BaSyx's legacy `annotation` key. Rationale: the client already knows its active `ApiVersion` (explicit or detected via `/description`), so phase 4 creates `ValueOnlyMapper.forVersion(activeVersion)`; guessing the version from a payload is impossible (`{}` and `[]` are both valid), and a lenient reader costs nothing because the two shapes cannot be confused.
2. **Property values as strings:** `withPropertyValuesAsStrings(true)` writes `"5000"` instead of `5000`. Off by default (the spec requires typed values); needed for BaSyx milestone-15, whose `PATCH …/$value` answers 500 to typed values. Range values stay typed (BaSyx accepts both).
3. **Reference model:** `applyValues` needs the full element structure: a normal `GET` (or a template). `$metadata` is **not** enough for submodels, collections, lists, entities and annotated relationships, because format "Metadata" leaves out their children (Part 2 annex: `$metadata` of a submodel has no `submodelElements`). The javadoc says so; spec §3.7 is corrected in Task 8.
4. **Apply semantics:** always on a deep copy (via `AasJson.mapper()` `valueToTree`/`treeToValue`), never mutating the input. Members missing from the payload keep the reference value (this also matches the PATCH rule "elements of a list can be patched with fewer elements"); JSON `null` clears a value (Property → `null`, MLP → empty, Range → min/max `null`, File/Blob → value `null`, ReferenceElement → `null`, `globalAssetId`/`specificAssetIds` → cleared). Unknown idShorts, unknown members of composite values (e.g. `{"min":1,"avg":2}` for a Range), keys of Operations/Capabilities, wrong JSON types, invalid `xs:` values, invalid Base64, invalid references and **lists longer than the reference** are errors (`ValueOnlyMappingException` with `getIdShortPath()`, e.g. `Coll.L[1]`, empty for the root).
5. **Number exactness:** the codec never goes through `double`; numbers are `BigDecimal` and `NumberValue` equality ignores scale (`1.0` equals `1.00`). `ObjectValue` equality ignores member order (it is a `Map`), but member order is kept for writing.
6. **Lenient scalar accessors:** `asInt()`, `asLong()`, `asBigInteger()`, `asDecimal()`, `asDouble()` and `asBoolean()` also parse a `TextValue`, so generic users get `5000` from BaSyx's `"5000"`.
7. **Feign:** `AasDecoder` decodes a `ValueOnly` return type with `ValueOnly.parse` (empty body → `null`); `AasJsonEncoder` writes a `ValueOnly` body with `toJson()`. Nothing else changes. `ValueNode` as a return type is not supported (phase 4 returns `ValueOnly`).
8. **Element lists:** `toValueOnly(List<? extends SubmodelElement>)` and `applyValues(List<? extends SubmodelElement>, ValueOnly)` handle "several elements as one object keyed by idShort", which phase 4 needs for `inputArguments`/`outputArguments` of `…/invoke/$value` and for the `result` object of `GET …/submodel-elements/$value`.
9. **Legacy annotation key:** `withLegacyAnnotationKey(true)` (opt-in, off by default, immutable copy like `withPropertyValuesAsStrings`) writes AnnotatedRelationshipElement annotations under the pre-V3.0.2 key `annotation` instead of `annotations`. The shape still follows the API version (list of one-member objects for V3.0, one object for V3.1+). Needed for BaSyx milestone-15, whose `PATCH …/$value` answers 500 to `annotations`. Reading accepts both keys regardless of the option (unchanged).
10. **Specific asset ids (deliberate):** written in the short form `{"<name>": "<value>"}` plus `"externalSubjectId"` when set; read in that form and in format "Normal" (`{"name": …, "value": …}`). This follows the OpenAPI schemas (`SpecificAssetIdValue`, all versions), the Part 1 JSON schema and BaSyx, **not** the Part 1 text (which says format "Normal"). BaSyx misreads the Normal form on PATCH, so writing it would corrupt data there.

### BaSyx facts (`eclipsebasyx/aas-environment:2.0.0-milestone-15`, probed with curl on 2026-12-03)

Setup: `docker run -d -p 18081:8081 -e SERVER_PORT=8081 -e BASYX_AASREPOSITORY_FEATURE_MQTT_ENABLED=false -e BASYX_SUBMODELREPOSITORY_FEATURE_MQTT_ENABLED=false eclipsebasyx/aas-environment:2.0.0-milestone-15`; `POST /submodels` with the submodel of `src/test/resources/valueonly/basyx-m15-submodel.json` (plus an `Operation` `Op`, a `Capability` `Cap`, a `Capability` inside `Coll`, a list of Operations, and two Ranges `RangeMinOnly` (`xs:double`, only min) and `RangeDate` (`xs:date`)). `/description` reports only V3.0 profiles (SSP-001..004 of the Submodel Repository).

GET:

- **`GET /submodels/{id}/$value` answers 500 when the submodel contains any Operation or Capability** (also nested) — "Value mapper not found for this submodel element Op". Spec: they must be left out. A submodel with only value elements works; its response is `src/test/resources/valueonly/basyx-m15-value.json` (member order is random, BaSyx uses a hash map).
- `GET …/submodel-elements/Op/$value` and `…/Cap/$value` → 500 (spec: 400). A list of Operations → 500.
- **Every Property value is a JSON string**, whatever the `valueType`: `"PInt": "5000"`, `"PBool": "true"`, `"PDecimal": "100000.00"`, `"PInteger": "126789675432332938792837429837429837429"`, `"PBool1": "1"`, `"PDouble": "234.567e8"`. A Property without value is `null` (spec: left out). Range values are numbers: `{"min":3,"max":15}`.
- Range with `xs:double` (`"min":"1.5"`) or `xs:date` → 400 `NumberFormatException` "For input string: "1.5"" (BaSyx parses Range values as integers).
- **Blob values are returned as raw text, not Base64**: a Blob posted with `"value":"VGhpcyBpcyBteSBibG9i"` comes back as `{"contentType":"application/octet-stream","value":"This is my blob"}`. A PATCH with `"value":"SGVsbG8="` stores the bytes of the text `SGVsbG8=`, and GET returns `"SGVsbG8="` again. `?extent=WithoutBlobValue` and `?level=core` are ignored by `$value`.
- AnnotatedRelationshipElement: `"annotation": [{"AppliedRule":"TechnicalCurrentFlowDirection"},{"Weight":"7"}]` (singular key, V3.0 array form).
- Entity: `{"statements":[{"MaxRotationSpeed":"5000"},{"Name":[{"en":"Sub"}]}],"entityType":"SelfManagedEntity","globalAssetId":"urn:asset:sub:1","specificAssetIds":[{"serial":"sn-1"},{"vendor":"acme","externalSubjectId":{"type":"ExternalReference","keys":[{"type":"GlobalReference","value":"urn:vendor"}]}}]}` (V3.0 array form; `{name: value}` asset ids). An Entity without them: `{"statements":[],"entityType":"CoManagedEntity","specificAssetIds":[]}`.
- ReferenceElement: `referredSemanticId` is **dropped**.
- Empty MLP → `[]`; empty collection → `{}`; empty list → `[]`.
- Single elements are bare: `GET …/PInt/$value` → `"5000"`, `…/Coll/$value` → `{"Nested":{"Deep":"false"},"Inner":"2.5"}`, `…/Coll.Nested.Deep/$value` → `"false"`, `…/ListColls%5B1%5D/$value` → `{"System":"IEC CDD"}`, `…/ListColls%5B1%5D.System/$value` → `"IEC CDD"`.

PATCH `…/submodel-elements/{path}/$value` (204 unless noted):

- Property: only a JSON **string** works (`"6001"` → 204). `6000`, `false`, `1.25`, `42` → **500** ("The provided SubmodelElementValue JSON is not as defined in the Dot AAS Part 2"). No validation: `"abc"` for `xs:int` → 204. `null` → 400.
- MLP `[{"en":"Bye"}]`, Range `{"min":1,"max":2}` and `{"min":"4","max":"5"}`, File, Blob, ReferenceElement, RelationshipElement, BasicEventElement → 204.
- Collection: must contain **all** children (`{"Inner":"3.5","Nested":{"Deep":"true"}}` → 204); a partial body (`{"Inner":"4.5"}`) or an unknown key → 500 **after partially applying it** (not atomic).
- List: `["7","8"]` → **501**, `[9]` and `[1,2,3]` → 500; a list of collections → 500 (BaSyx parses `[{"System":"X"}]` as a MultiLanguageProperty). Single items work: `PATCH …/ListProps%5B0%5D/$value` `"7"` → 204.
- AnnotatedRelationshipElement: only the legacy form with **all** annotations works: `{"first":…,"second":…,"annotation":[{"AppliedRule":"New"},{"Weight":"8"}]}` → 204; `"annotations"` (array or object) → 500.
- Entity: only the V3.0 array form with **all** statements works: `{"statements":[{"MaxRotationSpeed":"6000"},{"Name":[{"en":"X"}]}],"entityType":"SelfManagedEntity","globalAssetId":"urn:asset:new","specificAssetIds":[{"serial":"sn-2"}]}` → 204; the object form → 500 (partially applied). A Normal-form asset id `{"name":"serial","value":"sn-3"}` is **misread** and stored as name `name` with value `serial`.
- **`PATCH /submodels/{id}/$value` is broken:** a ValueOnly object → 400 ("missing type id property 'modelType'"); BaSyx expects a JSON array of *normal* SubmodelElements and then **replaces all elements of the submodel** with them (`[{"modelType":"Property","idShort":"PInt","valueType":"xs:int","value":"7000"}]` → 204, afterwards `$value` is `{"PInt":"7000"}`).
- `GET /submodels/$value` (V3.1+ only) → 400.

Consequences for this phase: the BaSyx GET payload is a test fixture (Task 6) and must apply cleanly onto its reference model except for the Blob (raw text is not Base64 → `ValueOnlyMappingException` at `Lib`, by design: silently decoding garbage would corrupt data) and the dropped `referredSemanticId`. For PATCH against BaSyx, phase 4 must use `ValueOnlyMapper.forVersion(V3_0).withPropertyValuesAsStrings(true).withLegacyAnnotationKey(true)`, patch per element (annotated relationships, collections and entities with **all** their children), and cannot patch lists or whole submodels — phase 4 integration tests must take that into account.

### Feign fact for phase 4 (found while writing Task 7)

Feign's default client (`Client.Default`, `HttpURLConnection`; also used by `InsecureClient`) rejects PATCH: `feign.RetryableException: Invalid HTTP method: PATCH`. Phase 3 therefore tests the `ValueOnly` encoder with `POST …/invoke/$value`.

Decision for phase 4 (recorded in the spec by Task 8; **phase 3 adds no dependency and changes no client code**): before adding any `patch…` method, phase 4 switches the core Feign factory to **`feign-hc5`** (`feign.hc5.ApacheHttp5Client`, Apache HttpClient 5). `feign-hc5` becomes a new core dependency, pinned to `${feign.version}` in the root `<dependencyManagement>` like `feign-core`, `feign-jackson` and `feign-slf4j` (and in the phase 7 BOM). `InsecureClient` (trust-all SSL) is rebuilt on HttpClient 5: an `SSLContext` with a trust-all `X509TrustManager` and `NoopHostnameVerifier`. Connect and read timeouts keep coming from `AasClientConfig`.

## File structure

```
aas.clients.core/src/main/java/org/eclipse/slm/aas/clients/core/
    valueonly/ValueNode.java                  public sealed tree: ObjectValue, ListValue, ScalarValue (TextValue, NumberValue, BooleanValue), NullValue
    valueonly/ValueJson.java                  package-private exact JSON codec (Jackson streaming)
    valueonly/IdShortPath.java                package-private idShort path ("a.b[0].c") parsing and formatting
    valueonly/ValueOnly.java                  public wrapper: parse, toJson, root, get/find by idShort path
    valueonly/ValueOnlyMappingException.java  public error with getIdShortPath()
    valueonly/XsdValues.java                  package-private xs: lexical value <-> JSON type
    valueonly/ValueOnlySerializer.java        package-private aas4j -> ValueNode
    valueonly/ValueOnlyApplier.java           package-private ValueNode -> aas4j (in place, on copies)
    valueonly/ValueOnlyMapper.java            public facade: forVersion, toValueOnly, applyValues
    http/AasDecoder.java                      (modify: ValueOnly return type)
    http/AasJsonEncoder.java                  (modify: ValueOnly body)
aas.clients.core/src/test/java/org/eclipse/slm/aas/clients/core/
    valueonly/ValueNodeTest.java
    valueonly/ValueJsonTest.java
    valueonly/ValueOnlyTest.java
    valueonly/XsdValuesTest.java
    valueonly/TestElements.java               aas4j fixtures (every element type) and resource loader
    valueonly/ValueOnlyMapperWriteTest.java
    valueonly/ValueOnlyMapperApplyTest.java
    valueonly/ValueOnlyFixturesTest.java      IDTA examples and recorded BaSyx payloads
    http/ValueOnlyFeignTest.java
aas.clients.core/src/test/resources/valueonly/
    all-types-v3_1.json                       expected ValueOnly of TestElements.allTypes() for V3.1+
    all-types-v3_0.json                       the same in the V3.0 form
    idta-01001-annex-example.json             IDTA-01001 V3.2 annex "ValueOnly-Serialization Example", verbatim
    basyx-m15-submodel.json                   reference submodel posted to BaSyx (format Normal)
    basyx-m15-value.json                      BaSyx GET /submodels/{id}/$value response for it, verbatim
docs/superpowers/specs/2026-12-03-aas-clients-redesign-design.md   (modify in Task 8)
```

### How to run tests

Every "Run" step below uses this pattern (no `-q`, so the test counts are visible):

```bash
mvn -pl aas.clients.core -am test -Dtest=<TestClass> -Dsurefire.failIfNoSpecifiedTests=false -Dgpg.skip=true 2>&1 | grep -E 'Tests run:|FAIL|ERROR|BUILD' | tail -15
```

"Expected: N tests pass" means the last `Tests run:` line reports `Tests run: N, Failures: 0, Errors: 0, Skipped: 0` and the output ends with `BUILD SUCCESS`. Before this phase, `aas.clients.core` has 147 tests; after it, 305.

---

### Task 1: `ValueNode` tree and its JSON codec

**Files:**
- Create: `aas.clients.core/src/main/java/org/eclipse/slm/aas/clients/core/valueonly/ValueNode.java`
- Create: `aas.clients.core/src/main/java/org/eclipse/slm/aas/clients/core/valueonly/ValueJson.java`
- Test: `aas.clients.core/src/test/java/org/eclipse/slm/aas/clients/core/valueonly/ValueNodeTest.java`
- Test: `aas.clients.core/src/test/java/org/eclipse/slm/aas/clients/core/valueonly/ValueJsonTest.java`

- [ ] **Step 1: Write the failing tests**

`ValueNodeTest.java`:

```java
package org.eclipse.slm.aas.clients.core.valueonly;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ValueNodeTest {

    @Test
    void navigatesObjectsAndLists() {
        var node = ValueNode.parse("""
                {"a":{"b":[{"c":"x"},{"c":42}]},"flag":true,"none":null}""");

        assertThat(node.isObject()).isTrue();
        assertThat(node.get("a").get("b").get(0).get("c").asText()).isEqualTo("x");
        assertThat(node.get("a").get("b").get(1).get("c").asInt()).isEqualTo(42);
        assertThat(node.get("flag").asBoolean()).isTrue();
        assertThat(node.get("none").isNull()).isTrue();
        assertThat(node.get("none").asText()).isNull();
        assertThat(node.size()).isEqualTo(3);
        assertThat(node.get("a").get("b").size()).isEqualTo(2);
        assertThat(node.has("flag")).isTrue();
        assertThat(node.has("nope")).isFalse();
        assertThat(node.find("nope")).isEmpty();
        assertThat(node.get("flag").has("x")).isFalse();
    }

    @Test
    void missingMembersAndWrongKindsFailClearly() {
        var node = ValueNode.parse("{\"a\":[1]}");

        assertThatThrownBy(() -> node.get("b")).isInstanceOf(NoSuchElementException.class)
                .hasMessageContaining("'b'");
        assertThatThrownBy(() -> node.get("a").get(1)).isInstanceOf(NoSuchElementException.class)
                .hasMessageContaining("index 1");
        assertThatThrownBy(() -> node.get(0)).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Not a list");
        assertThatThrownBy(() -> node.get("a").get("x")).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Not an object");
        assertThatThrownBy(node::asText).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Not a scalar");
        assertThatThrownBy(() -> ValueNode.text("abc").asInt()).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Not a number");
        assertThatThrownBy(() -> ValueNode.number(new BigDecimal("1.5")).asInt())
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("Not an int");
        assertThatThrownBy(() -> ValueNode.text("yes").asBoolean()).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Not a boolean");
    }

    @Test
    void scalarAccessorsAlsoParseTextBecauseSomeServersSendStrings() {
        assertThat(ValueNode.text("5000").asInt()).isEqualTo(5000);
        assertThat(ValueNode.text(" 9007199254740993 ").asLong()).isEqualTo(9007199254740993L);
        assertThat(ValueNode.text("100000.00").asDecimal()).isEqualTo(new BigDecimal("100000.00"));
        assertThat(ValueNode.text("2.5").asDouble()).isEqualTo(2.5);
        assertThat(ValueNode.text("1").asBoolean()).isTrue();
        assertThat(ValueNode.text("0").asBoolean()).isFalse();
        assertThat(ValueNode.text("false").asBoolean()).isFalse();
        assertThat(ValueNode.parse("126789675432332938792837429837429837429").asBigInteger())
                .isEqualTo(new BigInteger("126789675432332938792837429837429837429"));
        assertThat(ValueNode.number(new BigDecimal("100000.00")).asText()).isEqualTo("100000.00");
        assertThat(ValueNode.bool(false).asText()).isEqualTo("false");
    }

    @Test
    void factoriesAndKindChecks() {
        assertThat(ValueNode.text("x").isText()).isTrue();
        assertThat(ValueNode.text("x").isScalar()).isTrue();
        assertThat(ValueNode.number(1).isNumber()).isTrue();
        assertThat(ValueNode.bool(true).isBoolean()).isTrue();
        assertThat(ValueNode.nullValue().isNull()).isTrue();
        assertThat(ValueNode.nullValue().isScalar()).isFalse();
        assertThat(ValueNode.list(List.of(ValueNode.number(1))).isList()).isTrue();
        assertThat(ValueNode.object(Map.of()).isObject()).isTrue();
    }

    @Test
    void isImmutableAndKeepsMemberOrder() {
        var source = new LinkedHashMap<String, ValueNode>();
        source.put("z", ValueNode.number(1));
        source.put("a", ValueNode.number(2));
        var object = ValueNode.object(source);
        source.put("late", ValueNode.number(3));

        assertThat(object.members()).containsOnlyKeys("z", "a");
        assertThat(object.members().keySet()).containsExactly("z", "a");
        assertThatThrownBy(() -> object.members().put("x", ValueNode.nullValue()))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> ValueNode.list(List.of()).items().add(ValueNode.nullValue()))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void rejectsJavaNullInsteadOfNullValue() {
        var members = new LinkedHashMap<String, ValueNode>();
        members.put("a", null);

        assertThatThrownBy(() -> ValueNode.object(members)).isInstanceOf(NullPointerException.class)
                .hasMessageContaining("'a'");
        assertThatThrownBy(() -> ValueNode.text(null)).isInstanceOf(NullPointerException.class);
    }

    @Test
    void equalityIsStructuralAndIgnoresNumberScaleAndMemberOrder() {
        assertThat(ValueNode.parse("{\"a\":1.0,\"b\":[true]}"))
                .isEqualTo(ValueNode.parse("{\"b\":[true],\"a\":1.00}"))
                .hasSameHashCodeAs(ValueNode.parse("{\"b\":[true],\"a\":1.00}"));
        assertThat(ValueNode.parse("1")).isNotEqualTo(ValueNode.parse("\"1\""));
        assertThat(ValueNode.parse("[1,2]")).isNotEqualTo(ValueNode.parse("[2,1]"));
    }
}
```

`ValueJsonTest.java`:

```java
package org.eclipse.slm.aas.clients.core.valueonly;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ValueJsonTest {

    @ParameterizedTest
    @ValueSource(strings = {
            "5000", "\"hello\"", "true", "null", "[]", "{}", "-1.23", "100000.00",
            "126789675432332938792837429837429837429", "[[\"A\"],[],[\"B\",\"C\"]]",
            "{\"RotationSpeed\":{\"MaxRotationSpeed\":5000}}",
            "[{\"de\":\"Das ist ein deutscher Bezeichner\"},{\"en\":\"That's an English label\"}]",
            "{\"text\":\"quote \\\" backslash \\\\ unicode \\u00e4\"}"})
    void roundTripsCompactJson(String json) {
        assertThat(ValueNode.parse(json).toJson()).isEqualTo(json.replace("\\u00e4", "ä"));
    }

    @Test
    void keepsExactNumbers() {
        var node = ValueNode.parse("{\"d\":100000.00,\"big\":126789672374892739424.543233,\"e\":234.567e8}");

        assertThat(node.get("d").asDecimal()).isEqualTo(new BigDecimal("100000.00"));
        assertThat(node.get("big").asDecimal()).isEqualTo(new BigDecimal("126789672374892739424.543233"));
        assertThat(node.get("e").asDecimal()).isEqualByComparingTo("23456700000");
        assertThat(node.toJson()).isEqualTo("{\"d\":100000.00,\"big\":126789672374892739424.543233,\"e\":23456700000}");
    }

    @Test
    void keepsMemberOrderWhenWriting() {
        assertThat(ValueNode.parse("{\"z\":1,\"a\":2}").toJson()).isEqualTo("{\"z\":1,\"a\":2}");
    }

    @Test
    void rejectsInvalidJson() {
        assertThatThrownBy(() -> ValueNode.parse("{\"a\":")).isInstanceOf(IllegalArgumentException.class)
                .hasMessageStartingWith("Invalid ValueOnly JSON");
        assertThatThrownBy(() -> ValueNode.parse("")).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("empty document");
        assertThatThrownBy(() -> ValueNode.parse("1 2")).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("trailing content");
        assertThatThrownBy(() -> ValueNode.parse(null)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void rejectsDuplicateKeys() {
        assertThatThrownBy(() -> ValueNode.parse("{\"a\":1,\"a\":2}")).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("duplicate key 'a'");
    }
}
```

- [ ] **Step 2: Run the tests to verify they fail**

Run: `mvn -pl aas.clients.core -am test -Dtest='ValueNodeTest,ValueJsonTest' -Dsurefire.failIfNoSpecifiedTests=false -Dgpg.skip=true 2>&1 | grep -E 'Tests run:|FAIL|ERROR|BUILD' | tail -15`
Expected: `BUILD FAILURE` with compilation errors "cannot find symbol … ValueNode".

- [ ] **Step 3: Implement `ValueNode`**

```java
package org.eclipse.slm.aas.clients.core.valueonly;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Optional;

/**
 * Immutable JSON-like tree of a ValueOnly payload (IDTA-01001 "Format Value"). It is either an
 * {@link ObjectValue}, a {@link ListValue}, a scalar ({@link TextValue}, {@link NumberValue},
 * {@link BooleanValue}) or {@link NullValue}.
 *
 * <p>The tree does not know the AAS model: {@code {"min":1,"max":2}} is just an object with two members,
 * whether it came from a Range or from a collection with two properties. Use {@link ValueOnlyMapper} with
 * a reference model to get typed aas4j elements.
 *
 * <p>The scalar accessors are lenient where servers differ: {@link #asInt()}, {@link #asLong()},
 * {@link #asDecimal()}, {@link #asDouble()} and {@link #asBoolean()} also parse a {@link TextValue},
 * because some servers (e.g. BaSyx 2.0.0-milestone-15) send every property value as a JSON string.
 */
public sealed interface ValueNode
        permits ValueNode.ObjectValue, ValueNode.ListValue, ValueNode.ScalarValue, ValueNode.NullValue {

    /** Parses a JSON document (any JSON value, also a bare scalar such as {@code 5000}). */
    static ValueNode parse(String json) {
        return ValueJson.parse(json);
    }

    static TextValue text(String value) {
        return new TextValue(value);
    }

    static NumberValue number(BigDecimal value) {
        return new NumberValue(value);
    }

    static NumberValue number(long value) {
        return new NumberValue(BigDecimal.valueOf(value));
    }

    static BooleanValue bool(boolean value) {
        return new BooleanValue(value);
    }

    static NullValue nullValue() {
        return NullValue.INSTANCE;
    }

    /** Object whose members keep the iteration order of {@code members}. */
    static ObjectValue object(Map<String, ? extends ValueNode> members) {
        Objects.requireNonNull(members, "members");
        return new ObjectValue(new LinkedHashMap<>(members));
    }

    static ListValue list(List<? extends ValueNode> items) {
        Objects.requireNonNull(items, "items");
        return new ListValue(List.copyOf(items));
    }

    /** Compact JSON. {@code ValueNode.parse(node.toJson())} equals {@code node}. */
    default String toJson() {
        return ValueJson.write(this);
    }

    default boolean isObject() {
        return this instanceof ObjectValue;
    }

    default boolean isList() {
        return this instanceof ListValue;
    }

    default boolean isScalar() {
        return this instanceof ScalarValue;
    }

    default boolean isText() {
        return this instanceof TextValue;
    }

    default boolean isNumber() {
        return this instanceof NumberValue;
    }

    default boolean isBoolean() {
        return this instanceof BooleanValue;
    }

    default boolean isNull() {
        return this instanceof NullValue;
    }

    /**
     * Member of an object.
     *
     * @throws IllegalStateException  if this node is not an object
     * @throws NoSuchElementException if the object has no member {@code key}
     */
    default ValueNode get(String key) {
        Objects.requireNonNull(key, "key");
        var node = find(key).orElse(null);
        if (node == null) {
            throw new NoSuchElementException("No member '" + key + "' in " + abbreviated());
        }
        return node;
    }

    /**
     * Member of an object, or empty if there is none.
     *
     * @throws IllegalStateException if this node is not an object
     */
    default Optional<ValueNode> find(String key) {
        Objects.requireNonNull(key, "key");
        if (this instanceof ObjectValue object) {
            return Optional.ofNullable(object.members().get(key));
        }
        throw new IllegalStateException("Not an object: " + abbreviated());
    }

    /** {@code true} if this is an object with a member {@code key}; {@code false} for every other node. */
    default boolean has(String key) {
        Objects.requireNonNull(key, "key");
        return this instanceof ObjectValue object && object.members().containsKey(key);
    }

    /**
     * Item of a list.
     *
     * @throws IllegalStateException  if this node is not a list
     * @throws NoSuchElementException if {@code index} is out of range
     */
    default ValueNode get(int index) {
        if (this instanceof ListValue list) {
            if (index < 0 || index >= list.items().size()) {
                throw new NoSuchElementException("No index " + index + " in list of size " + list.items().size());
            }
            return list.items().get(index);
        }
        throw new IllegalStateException("Not a list: " + abbreviated());
    }

    /** Number of members of an object or items of a list; 0 for scalars and null. */
    default int size() {
        return switch (this) {
            case ObjectValue object -> object.members().size();
            case ListValue list -> list.items().size();
            default -> 0;
        };
    }

    /**
     * Text of a scalar: the string itself, the plain number ({@code 100000.00}) or {@code true}/{@code false};
     * {@code null} for {@link NullValue}.
     *
     * @throws IllegalStateException for objects and lists
     */
    default String asText() {
        return switch (this) {
            case TextValue text -> text.value();
            case NumberValue number -> number.value().toPlainString();
            case BooleanValue bool -> Boolean.toString(bool.value());
            case NullValue ignored -> null;
            default -> throw new IllegalStateException("Not a scalar: " + abbreviated());
        };
    }

    /**
     * Exact decimal value of a number, or of a text that is a decimal number.
     *
     * @throws IllegalStateException if this node is neither
     */
    default BigDecimal asDecimal() {
        if (this instanceof NumberValue number) {
            return number.value();
        }
        if (this instanceof TextValue text) {
            try {
                return new BigDecimal(text.value().trim());
            } catch (NumberFormatException e) {
                throw new IllegalStateException("Not a number: " + abbreviated(), e);
            }
        }
        throw new IllegalStateException("Not a number: " + abbreviated());
    }

    /** @throws IllegalStateException if this node is no integral number or does not fit into an {@code int} */
    default int asInt() {
        try {
            return asDecimal().intValueExact();
        } catch (ArithmeticException e) {
            throw new IllegalStateException("Not an int: " + abbreviated(), e);
        }
    }

    /** @throws IllegalStateException if this node is no integral number or does not fit into a {@code long} */
    default long asLong() {
        try {
            return asDecimal().longValueExact();
        } catch (ArithmeticException e) {
            throw new IllegalStateException("Not a long: " + abbreviated(), e);
        }
    }

    /** @throws IllegalStateException if this node is no integral number */
    default BigInteger asBigInteger() {
        try {
            return asDecimal().toBigIntegerExact();
        } catch (ArithmeticException e) {
            throw new IllegalStateException("Not an integer: " + abbreviated(), e);
        }
    }

    /** @throws IllegalStateException if this node is not a number */
    default double asDouble() {
        return asDecimal().doubleValue();
    }

    /**
     * A boolean, or a text {@code true}/{@code false}/{@code 1}/{@code 0} (the {@code xs:boolean} lexical forms).
     *
     * @throws IllegalStateException otherwise
     */
    default boolean asBoolean() {
        if (this instanceof BooleanValue bool) {
            return bool.value();
        }
        if (this instanceof TextValue text) {
            switch (text.value().trim()) {
                case "true", "1" -> {
                    return true;
                }
                case "false", "0" -> {
                    return false;
                }
                default -> {
                }
            }
        }
        throw new IllegalStateException("Not a boolean: " + abbreviated());
    }

    private String abbreviated() {
        var json = toJson();
        return json.length() <= 80 ? json : json.substring(0, 77) + "...";
    }

    /** JSON object; member order is kept, equality ignores it. */
    record ObjectValue(Map<String, ValueNode> members) implements ValueNode {
        public ObjectValue {
            Objects.requireNonNull(members, "members");
            var copy = new LinkedHashMap<String, ValueNode>();
            members.forEach((key, value) -> copy.put(
                    Objects.requireNonNull(key, "member key"),
                    Objects.requireNonNull(value, () -> "value of member '" + key + "' (use NullValue)")));
            members = Collections.unmodifiableMap(copy);
        }

        @Override
        public String toString() {
            return toJson();
        }
    }

    /** JSON array. */
    record ListValue(List<ValueNode> items) implements ValueNode {
        public ListValue {
            items = List.copyOf(Objects.requireNonNull(items, "items"));
        }

        @Override
        public String toString() {
            return toJson();
        }
    }

    /** A JSON string, number or boolean. */
    sealed interface ScalarValue extends ValueNode permits TextValue, NumberValue, BooleanValue {
    }

    record TextValue(String value) implements ScalarValue {
        public TextValue {
            Objects.requireNonNull(value, "value");
        }

        @Override
        public String toString() {
            return toJson();
        }
    }

    /** JSON number with its exact decimal value; {@code 1.0} equals {@code 1.00}. */
    record NumberValue(BigDecimal value) implements ScalarValue {
        public NumberValue {
            Objects.requireNonNull(value, "value");
        }

        @Override
        public boolean equals(Object other) {
            return other instanceof NumberValue number && value.compareTo(number.value) == 0;
        }

        @Override
        public int hashCode() {
            return value.stripTrailingZeros().hashCode();
        }

        @Override
        public String toString() {
            return toJson();
        }
    }

    record BooleanValue(boolean value) implements ScalarValue {
        @Override
        public String toString() {
            return toJson();
        }
    }

    /** JSON {@code null}. */
    enum NullValue implements ValueNode {
        INSTANCE;

        @Override
        public String toString() {
            return "null";
        }
    }
}
```

- [ ] **Step 4: Implement `ValueJson`**

```java
package org.eclipse.slm.aas.clients.core.valueonly;

import com.fasterxml.jackson.core.JsonFactory;
import com.fasterxml.jackson.core.JsonGenerator;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.JsonToken;
import com.fasterxml.jackson.core.StreamWriteFeature;

import java.io.IOException;
import java.io.StringWriter;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;

/**
 * Streaming JSON codec for {@link ValueNode}. Numbers keep their exact decimal value ({@code 100000.00}
 * stays {@code 100000.00}, big integers stay exact), duplicate object keys are rejected, and numbers are
 * written in plain notation.
 */
final class ValueJson {

    private static final JsonFactory FACTORY = JsonFactory.builder()
            .enable(StreamWriteFeature.WRITE_BIGDECIMAL_AS_PLAIN)
            .build();

    private ValueJson() {
    }

    static ValueNode parse(String json) {
        if (json == null) {
            throw new IllegalArgumentException("Invalid ValueOnly JSON: null");
        }
        try (var parser = FACTORY.createParser(json)) {
            var first = parser.nextToken();
            if (first == null) {
                throw new IllegalArgumentException("Invalid ValueOnly JSON: empty document");
            }
            var node = read(parser, first);
            if (parser.nextToken() != null) {
                throw new IllegalArgumentException("Invalid ValueOnly JSON: trailing content after the root value");
            }
            return node;
        } catch (JsonProcessingException e) {
            throw new IllegalArgumentException("Invalid ValueOnly JSON: " + e.getOriginalMessage(), e);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static ValueNode read(JsonParser parser, JsonToken token) throws IOException {
        return switch (token) {
            case START_OBJECT -> {
                var members = new LinkedHashMap<String, ValueNode>();
                for (var next = parser.nextToken(); next != JsonToken.END_OBJECT; next = parser.nextToken()) {
                    var key = parser.currentName();
                    if (members.containsKey(key)) {
                        throw new IllegalArgumentException("Invalid ValueOnly JSON: duplicate key '" + key + "'");
                    }
                    members.put(key, read(parser, parser.nextToken()));
                }
                yield new ValueNode.ObjectValue(members);
            }
            case START_ARRAY -> {
                var items = new ArrayList<ValueNode>();
                for (var next = parser.nextToken(); next != JsonToken.END_ARRAY; next = parser.nextToken()) {
                    items.add(read(parser, next));
                }
                yield new ValueNode.ListValue(items);
            }
            case VALUE_STRING -> new ValueNode.TextValue(parser.getText());
            case VALUE_NUMBER_INT -> new ValueNode.NumberValue(new BigDecimal(parser.getBigIntegerValue()));
            case VALUE_NUMBER_FLOAT -> new ValueNode.NumberValue(parser.getDecimalValue());
            case VALUE_TRUE -> new ValueNode.BooleanValue(true);
            case VALUE_FALSE -> new ValueNode.BooleanValue(false);
            case VALUE_NULL -> ValueNode.NullValue.INSTANCE;
            default -> throw new IllegalArgumentException("Invalid ValueOnly JSON: unexpected token " + token);
        };
    }

    static String write(ValueNode node) {
        var out = new StringWriter();
        try (var generator = FACTORY.createGenerator(out)) {
            write(generator, node);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return out.toString();
    }

    private static void write(JsonGenerator generator, ValueNode node) throws IOException {
        switch (node) {
            case ValueNode.ObjectValue object -> {
                generator.writeStartObject();
                for (var member : object.members().entrySet()) {
                    generator.writeFieldName(member.getKey());
                    write(generator, member.getValue());
                }
                generator.writeEndObject();
            }
            case ValueNode.ListValue list -> {
                generator.writeStartArray();
                for (var item : list.items()) {
                    write(generator, item);
                }
                generator.writeEndArray();
            }
            case ValueNode.TextValue text -> generator.writeString(text.value());
            case ValueNode.NumberValue number -> generator.writeNumber(number.value());
            case ValueNode.BooleanValue bool -> generator.writeBoolean(bool.value());
            case ValueNode.NullValue ignored -> generator.writeNull();
        }
    }
}
```

- [ ] **Step 5: Run the tests to verify they pass**

Run: `mvn -pl aas.clients.core -am test -Dtest='ValueNodeTest,ValueJsonTest' -Dsurefire.failIfNoSpecifiedTests=false -Dgpg.skip=true 2>&1 | grep -E 'Tests run:|FAIL|ERROR|BUILD' | tail -15`
Expected: 24 tests pass (`ValueNodeTest` 7, `ValueJsonTest` 17).

- [ ] **Step 6: Commit**

```bash
git add aas.clients.core/src/main/java/org/eclipse/slm/aas/clients/core/valueonly/ValueNode.java \
        aas.clients.core/src/main/java/org/eclipse/slm/aas/clients/core/valueonly/ValueJson.java \
        aas.clients.core/src/test/java/org/eclipse/slm/aas/clients/core/valueonly/ValueNodeTest.java \
        aas.clients.core/src/test/java/org/eclipse/slm/aas/clients/core/valueonly/ValueJsonTest.java
git commit -m "feat(clients-core): Add ValueNode tree with exact JSON codec"
```

---

### Task 2: `ValueOnly` wrapper with idShort-path access

**Files:**
- Create: `aas.clients.core/src/main/java/org/eclipse/slm/aas/clients/core/valueonly/IdShortPath.java`
- Create: `aas.clients.core/src/main/java/org/eclipse/slm/aas/clients/core/valueonly/ValueOnly.java`
- Test: `aas.clients.core/src/test/java/org/eclipse/slm/aas/clients/core/valueonly/ValueOnlyTest.java`

- [ ] **Step 1: Write the failing test**

```java
package org.eclipse.slm.aas.clients.core.valueonly;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.NoSuchElementException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ValueOnlyTest {

    // IDTA-01001 V3.1 "Example Value-Only serialization for a Submodel"
    private static final String SPEC_EXAMPLE = """
            { "ProductClassifications":
               [
                {
                "ProductClassificationSystem": "ECLASS",
                "ProductClassId": "27-01-88-77",
                "ProductClassificationVersion": "9.0"
                },
                {
                "ProductClassificationSystem": "IEC CDD",
                "ProductClassId": "0112/2///61987#ABA827#003"
                }
               ],
              "MaxRotationSpeed": 5000
            }""";

    @Test
    void navigatesByIdShortPath() {
        var values = ValueOnly.parse(SPEC_EXAMPLE);

        assertThat(values.get("MaxRotationSpeed").asInt()).isEqualTo(5000);
        assertThat(values.get("ProductClassifications[1].ProductClassificationSystem").asText()).isEqualTo("IEC CDD");
        assertThat(values.get("ProductClassifications").size()).isEqualTo(2);
        assertThat(values.get("")).isSameAs(values.root());
        assertThat(values.find("ProductClassifications[1].ProductClassificationVersion")).isEmpty();
        assertThat(values.find("MaxRotationSpeed.x")).isEmpty();
        assertThat(values.find("ProductClassifications[2]")).isEmpty();
    }

    @Test
    void navigatesRootListsAndNestedLists() {
        var values = ValueOnly.parse("[[\"A\"],[],[\"B\",\"C\"]]");

        assertThat(values.get("[2][1]").asText()).isEqualTo("C");
        assertThat(values.get("[1]").size()).isZero();
    }

    @Test
    void missingPathThrowsNoSuchElement() {
        var values = ValueOnly.parse(SPEC_EXAMPLE);

        assertThatThrownBy(() -> values.get("Nope.x")).isInstanceOf(NoSuchElementException.class)
                .hasMessageContaining("'Nope.x'");
    }

    @ParameterizedTest
    @ValueSource(strings = {"a..b", "a.", ".a", "a[", "a[x]", "a[-1]", "a[0]b", "a]"})
    void rejectsMalformedPaths(String path) {
        var values = ValueOnly.parse("{}");

        assertThatThrownBy(() -> values.find(path)).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Invalid idShort path '" + path + "'");
    }

    @Test
    void wrapsScalarRootsOfSingleElements() {
        var values = ValueOnly.parse("5000");

        assertThat(values.root().asInt()).isEqualTo(5000);
        assertThat(values.toJson()).isEqualTo("5000");
    }

    @Test
    void equalityFollowsTheTree() {
        assertThat(ValueOnly.parse("{\"a\":1}")).isEqualTo(ValueOnly.of(ValueNode.parse("{ \"a\" : 1.0 }")))
                .hasSameHashCodeAs(ValueOnly.parse("{\"a\":1}"));
        assertThat(ValueOnly.parse("{\"a\":1}").toString()).isEqualTo("{\"a\":1}");
    }

    @Test
    void idShortPathFormatsKeysAndIndices() {
        assertThat(IdShortPath.root().key("a").index(0).key("b").index(1).index(2))
                .hasToString("a[0].b[1][2]");
        assertThat(IdShortPath.root().index(3).key("c")).hasToString("[3].c");
        assertThat(IdShortPath.parse("a[0].b")).isEqualTo(IdShortPath.root().key("a").index(0).key("b"));
    }
}
```

- [ ] **Step 2: Run the test to verify it fails**

Run: `mvn -pl aas.clients.core -am test -Dtest=ValueOnlyTest -Dsurefire.failIfNoSpecifiedTests=false -Dgpg.skip=true 2>&1 | grep -E 'Tests run:|FAIL|ERROR|BUILD' | tail -15`
Expected: `BUILD FAILURE` with compilation errors "cannot find symbol … ValueOnly" and "… IdShortPath".

- [ ] **Step 3: Implement `IdShortPath`**

```java
package org.eclipse.slm.aas.clients.core.valueonly;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * An idShort path such as {@code a.b[0].c}: object keys separated by dots, list indices in brackets.
 * A path may start with an index ({@code [1].c}) when the root is a list. The empty path is the root.
 */
record IdShortPath(List<Segment> segments) {

    sealed interface Segment permits Key, Index {
    }

    record Key(String name) implements Segment {
    }

    record Index(int position) implements Segment {
    }

    private static final IdShortPath ROOT = new IdShortPath(List.of());

    IdShortPath {
        segments = List.copyOf(segments);
    }

    static IdShortPath root() {
        return ROOT;
    }

    static IdShortPath parse(String path) {
        Objects.requireNonNull(path, "path");
        var segments = new ArrayList<Segment>();
        var i = 0;
        var expectKey = !path.startsWith("[");
        while (i < path.length()) {
            if (expectKey) {
                var end = i;
                while (end < path.length() && path.charAt(end) != '.' && path.charAt(end) != '[') {
                    if (path.charAt(end) == ']') {
                        throw invalid(path, "unexpected ']'");
                    }
                    end++;
                }
                if (end == i) {
                    throw invalid(path, "empty idShort");
                }
                segments.add(new Key(path.substring(i, end)));
                i = end;
                expectKey = false;
            } else if (path.charAt(i) == '[') {
                var close = path.indexOf(']', i);
                if (close < 0) {
                    throw invalid(path, "missing ']'");
                }
                var digits = path.substring(i + 1, close);
                if (digits.isEmpty() || !digits.chars().allMatch(Character::isDigit)) {
                    throw invalid(path, "index must be a non-negative number");
                }
                try {
                    segments.add(new Index(Integer.parseInt(digits)));
                } catch (NumberFormatException e) {
                    throw invalid(path, "index too large");
                }
                i = close + 1;
            } else if (path.charAt(i) == '.') {
                if (i == path.length() - 1) {
                    throw invalid(path, "empty idShort");
                }
                i++;
                expectKey = true;
            } else {
                throw invalid(path, "unexpected character '" + path.charAt(i) + "'");
            }
        }
        return new IdShortPath(segments);
    }

    private static IllegalArgumentException invalid(String path, String reason) {
        return new IllegalArgumentException("Invalid idShort path '" + path + "': " + reason);
    }

    IdShortPath key(String name) {
        var next = new ArrayList<>(segments);
        next.add(new Key(name));
        return new IdShortPath(next);
    }

    IdShortPath index(int position) {
        var next = new ArrayList<>(segments);
        next.add(new Index(position));
        return new IdShortPath(next);
    }

    @Override
    public String toString() {
        var text = new StringBuilder();
        for (var segment : segments) {
            switch (segment) {
                case Key key -> {
                    if (!text.isEmpty()) {
                        text.append('.');
                    }
                    text.append(key.name());
                }
                case Index index -> text.append('[').append(index.position()).append(']');
            }
        }
        return text.toString();
    }
}
```

- [ ] **Step 4: Implement `ValueOnly`**

```java
package org.eclipse.slm.aas.clients.core.valueonly;

import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Optional;

/**
 * A ValueOnly payload (the body of the {@code /$value} endpoints): an immutable wrapper around its root
 * {@link ValueNode}.
 *
 * <p>For a submodel the root is an object keyed by the idShorts of its elements. For a single submodel element
 * the root is the bare value of that element, e.g. {@code 5000} for a Property, without its idShort.
 *
 * <p>{@link #get(String)} navigates the JSON structure with an idShort path such as {@code "a.b[0].c"}: dots
 * select object members, brackets select list items. Navigation is purely structural, so composite values
 * are reached the same way ({@code "MyRange.min"}, {@code "MyEntity.statements.MaxRotationSpeed"}).
 */
public final class ValueOnly {

    private final ValueNode root;

    private ValueOnly(ValueNode root) {
        this.root = Objects.requireNonNull(root, "root");
    }

    public static ValueOnly of(ValueNode root) {
        return new ValueOnly(root);
    }

    /**
     * Parses a ValueOnly JSON document.
     *
     * @throws IllegalArgumentException if {@code json} is not valid JSON or has duplicate keys
     */
    public static ValueOnly parse(String json) {
        return new ValueOnly(ValueJson.parse(json));
    }

    public ValueNode root() {
        return root;
    }

    /** Compact JSON of the root. */
    public String toJson() {
        return root.toJson();
    }

    /**
     * Node at an idShort path; the empty path is the root.
     *
     * @throws IllegalArgumentException if the path is malformed
     * @throws NoSuchElementException   if the path does not exist in this payload
     */
    public ValueNode get(String idShortPath) {
        var path = IdShortPath.parse(idShortPath);
        return resolve(path).orElseThrow(() -> new NoSuchElementException(
                "No value at idShort path '" + idShortPath + "'"));
    }

    /**
     * Node at an idShort path, or empty if the path does not exist in this payload.
     *
     * @throws IllegalArgumentException if the path is malformed
     */
    public Optional<ValueNode> find(String idShortPath) {
        return resolve(IdShortPath.parse(idShortPath));
    }

    private Optional<ValueNode> resolve(IdShortPath path) {
        ValueNode current = root;
        for (var segment : path.segments()) {
            switch (segment) {
                case IdShortPath.Key key -> {
                    if (!(current instanceof ValueNode.ObjectValue object) || !object.members().containsKey(key.name())) {
                        return Optional.empty();
                    }
                    current = object.members().get(key.name());
                }
                case IdShortPath.Index index -> {
                    if (!(current instanceof ValueNode.ListValue list) || index.position() >= list.items().size()) {
                        return Optional.empty();
                    }
                    current = list.items().get(index.position());
                }
            }
        }
        return Optional.of(current);
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof ValueOnly valueOnly && root.equals(valueOnly.root);
    }

    @Override
    public int hashCode() {
        return root.hashCode();
    }

    @Override
    public String toString() {
        return toJson();
    }
}
```

- [ ] **Step 5: Run the test to verify it passes**

Run: `mvn -pl aas.clients.core -am test -Dtest=ValueOnlyTest -Dsurefire.failIfNoSpecifiedTests=false -Dgpg.skip=true 2>&1 | grep -E 'Tests run:|FAIL|ERROR|BUILD' | tail -15`
Expected: 14 tests pass (6 test methods, the malformed-path test has 8 cases).

- [ ] **Step 6: Commit**

```bash
git add aas.clients.core/src/main/java/org/eclipse/slm/aas/clients/core/valueonly/IdShortPath.java \
        aas.clients.core/src/main/java/org/eclipse/slm/aas/clients/core/valueonly/ValueOnly.java \
        aas.clients.core/src/test/java/org/eclipse/slm/aas/clients/core/valueonly/ValueOnlyTest.java
git commit -m "feat(clients-core): Add ValueOnly wrapper with idShort path access"
```

---

### Task 3: `xs:` value mapping and `ValueOnlyMappingException`

**Files:**
- Create: `aas.clients.core/src/main/java/org/eclipse/slm/aas/clients/core/valueonly/ValueOnlyMappingException.java`
- Create: `aas.clients.core/src/main/java/org/eclipse/slm/aas/clients/core/valueonly/XsdValues.java`
- Test: `aas.clients.core/src/test/java/org/eclipse/slm/aas/clients/core/valueonly/XsdValuesTest.java`

- [ ] **Step 1: Write the failing test**

```java
package org.eclipse.slm.aas.clients.core.valueonly;

import org.eclipse.digitaltwin.aas4j.v3.model.DataTypeDefXsd;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class XsdValuesTest {

    private static final IdShortPath PATH = IdShortPath.root().key("Coll").key("P");

    @ParameterizedTest(name = "{1} {0} -> {2}")
    @CsvSource(delimiter = '|', quoteCharacter = '\'', value = {
            "hello                                   | STRING               | '\"hello\"'",
            "5000                                    | INT                  | 5000",
            "9007199254740993                        | LONG                 | 9007199254740993",
            "126789675432332938792837429837429837429 | INTEGER              | 126789675432332938792837429837429837429",
            "100000.00                               | DECIMAL              | 100000.00",
            "234.567e8                               | DOUBLE               | 23456700000",
            "-0.0                                    | FLOAT                | 0.0",
            "255                                     | UNSIGNED_BYTE        | 255",
            "+7                                      | POSITIVE_INTEGER     | 7",
            "true                                    | BOOLEAN              | true",
            "1                                       | BOOLEAN              | true",
            "0                                       | BOOLEAN              | false",
            "2000-01-01T14:23:00.66372+14:00         | DATE_TIME            | '\"2000-01-01T14:23:00.66372+14:00\"'",
            "2000-01-01                              | DATE                 | '\"2000-01-01\"'",
            "P30D                                    | DURATION             | '\"P30D\"'",
            "--04                                    | GMONTH               | '\"--04\"'",
            "6b756d6f77617368657265                  | HEX_BINARY           | '\"6b756d6f77617368657265\"'",
            "SGVsbG8=                                | BASE64BINARY         | '\"SGVsbG8=\"'",
            "urn:example:1                           | ANY_URI              | '\"urn:example:1\"'"})
    void writesTheJsonTypeOfTheValueType(String lexical, DataTypeDefXsd type, String json) {
        assertThat(XsdValues.toJson(lexical, type, PATH, "Property value").toJson()).isEqualTo(json);
    }

    @Test
    void writesNullForMissingValuesAndTextWithoutValueType() {
        assertThat(XsdValues.toJson(null, DataTypeDefXsd.INT, PATH, "Property value").isNull()).isTrue();
        assertThat(XsdValues.toJson("5", null, PATH, "Property value")).isEqualTo(ValueNode.text("5"));
    }

    @ParameterizedTest(name = "{1} {0}")
    @CsvSource(delimiter = '|', quoteCharacter = '"', value = {
            "abc  | INT     | 'abc' is not a valid xs:int",
            "1.5  | INT     | '1.5' is not a valid xs:int",
            "yes  | BOOLEAN | 'yes' is not a valid xs:boolean",
            "INF  | DOUBLE  | cannot be written as a JSON number",
            "NaN  | FLOAT   | cannot be written as a JSON number",
            "1e2x | DECIMAL | is not a valid xs:decimal"})
    void rejectsValuesThatHaveNoJsonForm(String lexical, DataTypeDefXsd type, String message) {
        assertThatThrownBy(() -> XsdValues.toJson(lexical, type, PATH, "Property value"))
                .isInstanceOf(ValueOnlyMappingException.class)
                .hasMessageStartingWith("At 'Coll.P': Property value")
                .hasMessageContaining(message)
                .extracting(e -> ((ValueOnlyMappingException) e).getIdShortPath()).isEqualTo("Coll.P");
    }

    @ParameterizedTest(name = "{1} {0} -> {2}")
    @CsvSource(delimiter = '|', quoteCharacter = '\'', value = {
            "5000                                    | INT        | 5000",
            "5000.0                                  | INT        | 5000",
            "126789675432332938792837429837429837429 | INTEGER    | 126789675432332938792837429837429837429",
            "100000.00                               | DECIMAL    | 100000.00",
            "1E+300                                  | DOUBLE     | 1E+300",
            "2.5                                     | FLOAT      | 2.5",
            "true                                    | BOOLEAN    | true",
            "'\"5000\"'                              | INT        | 5000",
            "'\"INF\"'                               | DOUBLE     | INF",
            "'\"1\"'                                 | BOOLEAN    | 1",
            "'\"2000-01-01\"'                        | DATE       | 2000-01-01",
            "'\"hello\"'                             | STRING     | hello"})
    void readsTheLexicalForm(String json, DataTypeDefXsd type, String lexical) {
        assertThat(XsdValues.fromJson(ValueNode.parse(json), type, PATH, "Property value")).isEqualTo(lexical);
    }

    @Test
    void readsNullAsNoValue() {
        assertThat(XsdValues.fromJson(ValueNode.nullValue(), DataTypeDefXsd.INT, PATH, "Property value")).isNull();
    }

    @ParameterizedTest(name = "{1} {0}")
    @CsvSource(delimiter = '|', quoteCharacter = '\'', value = {
            "42           | STRING  | is a number, which does not fit valueType xs:string",
            "true         | INT     | is a boolean, which does not fit valueType xs:int",
            "1.5          | LONG    | 1.5 is not an integer, but valueType is xs:long",
            "'{\"a\":1}'  | STRING  | is an object",
            "[1]          | INT     | is a list",
            "'\"abc\"'    | INT     | is not a valid xs:int",
            "'\"maybe\"'  | BOOLEAN | is not a valid xs:boolean"})
    void rejectsJsonThatDoesNotFitTheValueType(String json, DataTypeDefXsd type, String message) {
        assertThatThrownBy(() -> XsdValues.fromJson(ValueNode.parse(json), type, PATH, "Property value"))
                .isInstanceOf(ValueOnlyMappingException.class)
                .hasMessageContaining(message);
    }

    @Test
    void namesTypesInSpecSpelling() {
        assertThat(XsdValues.name(DataTypeDefXsd.DATE_TIME)).isEqualTo("xs:dateTime");
        assertThat(XsdValues.name(DataTypeDefXsd.ANY_URI)).isEqualTo("xs:anyURI");
        assertThat(XsdValues.name(null)).isEqualTo("(none)");
    }

    @Test
    void exceptionNamesTheRoot() {
        var exception = new ValueOnlyMappingException("", "boom");

        assertThat(exception).hasMessage("At the root: boom");
        assertThat(exception.getIdShortPath()).isEmpty();
    }
}
```

- [ ] **Step 2: Run the test to verify it fails**

Run: `mvn -pl aas.clients.core -am test -Dtest=XsdValuesTest -Dsurefire.failIfNoSpecifiedTests=false -Dgpg.skip=true 2>&1 | grep -E 'Tests run:|FAIL|ERROR|BUILD' | tail -15`
Expected: `BUILD FAILURE` with compilation errors "cannot find symbol … XsdValues" and "… ValueOnlyMappingException".

- [ ] **Step 3: Implement `ValueOnlyMappingException`**

```java
package org.eclipse.slm.aas.clients.core.valueonly;

/**
 * A ValueOnly payload does not fit the reference model (unknown idShort, wrong JSON type, value not valid for
 * the element's {@code valueType}, too many list items), or an aas4j element cannot be written as ValueOnly
 * (for example an Operation, or {@code "abc"} in an {@code xs:int} Property).
 */
public class ValueOnlyMappingException extends RuntimeException {

    private final String idShortPath;

    public ValueOnlyMappingException(String idShortPath, String message) {
        this(idShortPath, message, null);
    }

    public ValueOnlyMappingException(String idShortPath, String message, Throwable cause) {
        super((idShortPath == null || idShortPath.isEmpty() ? "At the root" : "At '" + idShortPath + "'")
                + ": " + message, cause);
        this.idShortPath = idShortPath == null ? "" : idShortPath;
    }

    /**
     * idShort path of the element where the problem was found, relative to the mapped submodel or element
     * (for example {@code "Coll.Nested[1].Deep"}); empty for the root itself.
     */
    public String getIdShortPath() {
        return idShortPath;
    }
}
```

- [ ] **Step 4: Implement `XsdValues`**

```java
package org.eclipse.slm.aas.clients.core.valueonly;

import org.eclipse.digitaltwin.aas4j.v3.model.DataTypeDefXsd;
import org.eclipse.slm.aas.clients.core.http.AasJson;

import java.math.BigDecimal;
import java.util.EnumSet;
import java.util.Set;

/**
 * Converts between the lexical {@code xs:} value of a Property or Range (aas4j keeps it as a string) and its
 * ValueOnly JSON type (IDTA-01001 "Data type to value mapping"): numeric types become JSON numbers,
 * {@code xs:boolean} a JSON boolean, everything else (dates, durations, binary, URIs, strings) a JSON string.
 */
final class XsdValues {

    private static final Set<DataTypeDefXsd> INTEGERS = EnumSet.of(
            DataTypeDefXsd.INTEGER, DataTypeDefXsd.LONG, DataTypeDefXsd.INT, DataTypeDefXsd.SHORT,
            DataTypeDefXsd.BYTE, DataTypeDefXsd.UNSIGNED_LONG, DataTypeDefXsd.UNSIGNED_INT,
            DataTypeDefXsd.UNSIGNED_SHORT, DataTypeDefXsd.UNSIGNED_BYTE, DataTypeDefXsd.POSITIVE_INTEGER,
            DataTypeDefXsd.NON_NEGATIVE_INTEGER, DataTypeDefXsd.NEGATIVE_INTEGER,
            DataTypeDefXsd.NON_POSITIVE_INTEGER);

    private static final Set<DataTypeDefXsd> FLOATING = EnumSet.of(DataTypeDefXsd.DOUBLE, DataTypeDefXsd.FLOAT);

    private XsdValues() {
    }

    static boolean isNumeric(DataTypeDefXsd type) {
        return type == DataTypeDefXsd.DECIMAL || INTEGERS.contains(type) || FLOATING.contains(type);
    }

    /**
     * JSON value for a lexical value; {@code null} gives {@link ValueNode.NullValue}.
     *
     * @throws ValueOnlyMappingException if a numeric or boolean value is not valid for {@code type}
     */
    static ValueNode toJson(String lexical, DataTypeDefXsd type, IdShortPath path, String what) {
        if (lexical == null) {
            return ValueNode.nullValue();
        }
        if (type == DataTypeDefXsd.BOOLEAN) {
            return switch (lexical.trim()) {
                case "true", "1" -> ValueNode.bool(true);
                case "false", "0" -> ValueNode.bool(false);
                default -> throw new ValueOnlyMappingException(path.toString(),
                        what + " '" + lexical + "' is not a valid xs:boolean");
            };
        }
        if (isNumeric(type)) {
            return ValueNode.number(parseNumber(lexical, type, path, what));
        }
        return ValueNode.text(lexical);
    }

    /**
     * Lexical value for a JSON value; {@link ValueNode.NullValue} gives {@code null}. Numbers become their
     * decimal form ({@code 5000}, {@code 100000.00}; {@code xs:double} and {@code xs:float} may use an
     * exponent such as {@code 1E+300}); text is taken as it is after checking that it is
     * valid for numeric and boolean types (servers such as BaSyx send every value as a string).
     *
     * @throws ValueOnlyMappingException if the JSON type or the value does not fit {@code type}
     */
    static String fromJson(ValueNode node, DataTypeDefXsd type, IdShortPath path, String what) {
        return switch (node) {
            case ValueNode.NullValue ignored -> null;
            case ValueNode.TextValue text -> {
                if (type == DataTypeDefXsd.BOOLEAN) {
                    toJson(text.value(), type, path, what);
                } else if (isNumeric(type) && !isSpecialFloat(text.value(), type)) {
                    parseNumber(text.value(), type, path, what);
                }
                yield text.value();
            }
            case ValueNode.NumberValue number -> {
                if (!isNumeric(type)) {
                    throw mismatch(path, what, "a number", type);
                }
                if (INTEGERS.contains(type)) {
                    try {
                        yield number.value().toBigIntegerExact().toString();
                    } catch (ArithmeticException e) {
                        throw new ValueOnlyMappingException(path.toString(),
                                what + " " + number.value() + " is not an integer, but valueType is " + name(type));
                    }
                }
                // xs:decimal has no exponent form; xs:double/xs:float keep large exponents short (1E+300)
                yield type == DataTypeDefXsd.DECIMAL ? number.value().toPlainString() : number.value().toString();
            }
            case ValueNode.BooleanValue bool -> {
                if (type != DataTypeDefXsd.BOOLEAN) {
                    throw mismatch(path, what, "a boolean", type);
                }
                yield Boolean.toString(bool.value());
            }
            case ValueNode.ObjectValue ignored -> throw mismatch(path, what, "an object", type);
            case ValueNode.ListValue ignored -> throw mismatch(path, what, "a list", type);
        };
    }

    private static BigDecimal parseNumber(String lexical, DataTypeDefXsd type, IdShortPath path, String what) {
        if (isSpecialFloat(lexical, type)) {
            throw new ValueOnlyMappingException(path.toString(), what + " '" + lexical
                    + "' cannot be written as a JSON number (INF, -INF and NaN have no JSON form)");
        }
        BigDecimal number;
        try {
            number = new BigDecimal(lexical.trim());
        } catch (NumberFormatException e) {
            throw new ValueOnlyMappingException(path.toString(),
                    what + " '" + lexical + "' is not a valid " + name(type), e);
        }
        if (INTEGERS.contains(type)) {
            try {
                number.toBigIntegerExact();
            } catch (ArithmeticException e) {
                throw new ValueOnlyMappingException(path.toString(),
                        what + " '" + lexical + "' is not a valid " + name(type), e);
            }
        }
        return number;
    }

    private static boolean isSpecialFloat(String lexical, DataTypeDefXsd type) {
        if (!FLOATING.contains(type)) {
            return false;
        }
        var trimmed = lexical.trim();
        return trimmed.equals("INF") || trimmed.equals("-INF") || trimmed.equals("+INF") || trimmed.equals("NaN");
    }

    private static ValueOnlyMappingException mismatch(IdShortPath path, String what, String found,
                                                      DataTypeDefXsd type) {
        return new ValueOnlyMappingException(path.toString(),
                what + " is " + found + ", which does not fit valueType " + name(type));
    }

    /** Spec spelling, e.g. {@code xs:dateTime}. */
    static String name(DataTypeDefXsd type) {
        return type == null ? "(none)" : AasJson.mapper().convertValue(type, String.class);
    }
}
```

- [ ] **Step 5: Run the test to verify it passes**

Run: `mvn -pl aas.clients.core -am test -Dtest=XsdValuesTest -Dsurefire.failIfNoSpecifiedTests=false -Dgpg.skip=true 2>&1 | grep -E 'Tests run:|FAIL|ERROR|BUILD' | tail -15`
Expected: 48 tests pass (19 + 6 + 12 + 7 parameterized cases, 4 plain tests).

- [ ] **Step 6: Commit**

```bash
git add aas.clients.core/src/main/java/org/eclipse/slm/aas/clients/core/valueonly/ValueOnlyMappingException.java \
        aas.clients.core/src/main/java/org/eclipse/slm/aas/clients/core/valueonly/XsdValues.java \
        aas.clients.core/src/test/java/org/eclipse/slm/aas/clients/core/valueonly/XsdValuesTest.java
git commit -m "feat(clients-core): Map xs value types to ValueOnly JSON types"
```

---

### Task 4: `ValueOnlyMapper` — writing aas4j elements as ValueOnly

This task creates the mapper with its writing half only; Task 5 replaces the file with the complete version that adds `applyValues`.

**Files:**
- Create: `aas.clients.core/src/test/java/org/eclipse/slm/aas/clients/core/valueonly/TestElements.java`
- Create: `aas.clients.core/src/test/resources/valueonly/all-types-v3_1.json`
- Create: `aas.clients.core/src/test/resources/valueonly/all-types-v3_0.json`
- Create: `aas.clients.core/src/main/java/org/eclipse/slm/aas/clients/core/valueonly/ValueOnlySerializer.java`
- Create: `aas.clients.core/src/main/java/org/eclipse/slm/aas/clients/core/valueonly/ValueOnlyMapper.java`
- Test: `aas.clients.core/src/test/java/org/eclipse/slm/aas/clients/core/valueonly/ValueOnlyMapperWriteTest.java`

- [ ] **Step 1: Create the test fixtures**

`TestElements.java` (used by Tasks 4 to 6; `allTypes()` is the same model as the BaSyx probe, minus BaSyx-specific extras):

```java
package org.eclipse.slm.aas.clients.core.valueonly;

import org.eclipse.digitaltwin.aas4j.v3.model.AasSubmodelElements;
import org.eclipse.digitaltwin.aas4j.v3.model.DataTypeDefXsd;
import org.eclipse.digitaltwin.aas4j.v3.model.EntityType;
import org.eclipse.digitaltwin.aas4j.v3.model.KeyTypes;
import org.eclipse.digitaltwin.aas4j.v3.model.Reference;
import org.eclipse.digitaltwin.aas4j.v3.model.ReferenceTypes;
import org.eclipse.digitaltwin.aas4j.v3.model.Submodel;
import org.eclipse.digitaltwin.aas4j.v3.model.SubmodelElement;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultAnnotatedRelationshipElement;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultBasicEventElement;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultBlob;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultCapability;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultEntity;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultFile;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultKey;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultLangStringTextType;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultMultiLanguageProperty;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultOperation;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultOperationVariable;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultProperty;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultRange;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultReference;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultReferenceElement;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultRelationshipElement;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultSpecificAssetId;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultSubmodel;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultSubmodelElementCollection;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultSubmodelElementList;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.List;

/** aas4j fixtures with every submodel element type (the same model as the BaSyx probe in the plan). */
final class TestElements {

    private TestElements() {
    }

    /** Text of a test resource below {@code src/test/resources/valueonly/}. */
    static String resource(String name) {
        try (var in = TestElements.class.getResourceAsStream("/valueonly/" + name)) {
            if (in == null) {
                throw new IllegalArgumentException("Missing test resource valueonly/" + name);
            }
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    static DefaultProperty property(String idShort, DataTypeDefXsd type, String value) {
        return new DefaultProperty.Builder().idShort(idShort).valueType(type).value(value).build();
    }

    static Reference modelReference(String submodelId, String propertyIdShort) {
        return new DefaultReference.Builder()
                .type(ReferenceTypes.MODEL_REFERENCE)
                .keys(new DefaultKey.Builder().type(KeyTypes.SUBMODEL).value(submodelId).build())
                .keys(new DefaultKey.Builder().type(KeyTypes.PROPERTY).value(propertyIdShort).build())
                .build();
    }

    static Reference externalReference(String value) {
        return new DefaultReference.Builder()
                .type(ReferenceTypes.EXTERNAL_REFERENCE)
                .keys(new DefaultKey.Builder().type(KeyTypes.GLOBAL_REFERENCE).value(value).build())
                .build();
    }

    static DefaultMultiLanguageProperty mlp(String idShort, String... languageTextPairs) {
        var builder = new DefaultMultiLanguageProperty.Builder().idShort(idShort);
        for (var i = 0; i < languageTextPairs.length; i += 2) {
            builder.value(new DefaultLangStringTextType.Builder()
                    .language(languageTextPairs[i]).text(languageTextPairs[i + 1]).build());
        }
        return builder.build();
    }

    static DefaultRange range(String idShort, DataTypeDefXsd type, String min, String max) {
        return new DefaultRange.Builder().idShort(idShort).valueType(type).min(min).max(max).build();
    }

    static DefaultFile file(String idShort, String contentType, String value) {
        return new DefaultFile.Builder().idShort(idShort).contentType(contentType).value(value).build();
    }

    static DefaultBlob blob(String idShort, String contentType, String text) {
        return new DefaultBlob.Builder().idShort(idShort).contentType(contentType)
                .value(text == null ? null : text.getBytes(StandardCharsets.UTF_8)).build();
    }

    static DefaultReferenceElement referenceElement(String idShort, Reference value) {
        return new DefaultReferenceElement.Builder().idShort(idShort).value(value).build();
    }

    static DefaultRelationshipElement relationship(String idShort) {
        return new DefaultRelationshipElement.Builder().idShort(idShort)
                .first(modelReference("urn:x:sm:all", "PInt"))
                .second(modelReference("urn:x:sm:all", "PString"))
                .build();
    }

    static DefaultAnnotatedRelationshipElement annotatedRelationship(String idShort) {
        return new DefaultAnnotatedRelationshipElement.Builder().idShort(idShort)
                .first(modelReference("urn:x:sm:all", "PInt"))
                .second(modelReference("urn:x:sm:all", "PString"))
                .annotations(property("AppliedRule", DataTypeDefXsd.STRING, "TechnicalCurrentFlowDirection"))
                .annotations(property("Weight", DataTypeDefXsd.INT, "7"))
                .build();
    }

    static DefaultEntity entity(String idShort) {
        return new DefaultEntity.Builder().idShort(idShort)
                .entityType(EntityType.SELF_MANAGED_ENTITY)
                .globalAssetId("urn:asset:sub:1")
                .specificAssetIds(new DefaultSpecificAssetId.Builder().name("serial").value("sn-1").build())
                .specificAssetIds(new DefaultSpecificAssetId.Builder().name("vendor").value("acme")
                        .externalSubjectId(externalReference("urn:vendor")).build())
                .statements(property("MaxRotationSpeed", DataTypeDefXsd.INT, "5000"))
                .statements(mlp("Name", "en", "Sub"))
                .build();
    }

    static DefaultBasicEventElement basicEvent(String idShort) {
        return new DefaultBasicEventElement.Builder().idShort(idShort)
                .observed(modelReference("urn:x:sm:all", "PInt"))
                .build();
    }

    static DefaultSubmodelElementCollection collection(String idShort, SubmodelElement... children) {
        return new DefaultSubmodelElementCollection.Builder().idShort(idShort).value(List.of(children)).build();
    }

    static DefaultSubmodelElementList list(String idShort, AasSubmodelElements type, SubmodelElement... items) {
        return new DefaultSubmodelElementList.Builder().idShort(idShort).typeValueListElement(type)
                .value(List.of(items)).build();
    }

    static DefaultOperation operation(String idShort) {
        return new DefaultOperation.Builder().idShort(idShort)
                .inputVariables(new DefaultOperationVariable.Builder()
                        .value(property("in1", DataTypeDefXsd.INT, null)).build())
                .build();
    }

    static DefaultCapability capability(String idShort) {
        return new DefaultCapability.Builder().idShort(idShort).build();
    }

    /** One element of every type, nested collections and lists, plus elements without value. */
    static Submodel allTypes() {
        return new DefaultSubmodel.Builder()
                .id("urn:x:sm:all")
                .idShort("AllTypes")
                .submodelElements(List.of(
                        property("PString", DataTypeDefXsd.STRING, "hello"),
                        property("PInt", DataTypeDefXsd.INT, "5000"),
                        property("PDecimal", DataTypeDefXsd.DECIMAL, "100000.00"),
                        property("PDouble", DataTypeDefXsd.DOUBLE, "2.5"),
                        property("PBool", DataTypeDefXsd.BOOLEAN, "true"),
                        property("PDateTime", DataTypeDefXsd.DATE_TIME, "2000-01-01T14:23:00.66372+14:00"),
                        property("PNull", DataTypeDefXsd.INT, null),
                        mlp("Mlp", "de", "Hallo", "en", "Hello"),
                        mlp("MlpEmpty"),
                        range("RangeInt", DataTypeDefXsd.INT, "3", "15"),
                        range("RangeDate", DataTypeDefXsd.DATE, "2000-01-01", null),
                        file("Doc", "application/pdf", "/aasx/doc.pdf"),
                        file("DocEmpty", "application/pdf", null),
                        blob("Lib", "application/octet-stream", "This is my blob"),
                        referenceElement("Ref", externalReference("0173-1#02-BAA120#008")),
                        relationship("Rel"),
                        annotatedRelationship("ARel"),
                        entity("Ent"),
                        basicEvent("Evt"),
                        operation("Op"),
                        capability("Cap"),
                        collection("Coll",
                                property("Inner", DataTypeDefXsd.DOUBLE, "2.5"),
                                collection("Nested", property("Deep", DataTypeDefXsd.BOOLEAN, "false")),
                                capability("InnerCap")),
                        collection("CollEmpty"),
                        list("ListProps", AasSubmodelElements.PROPERTY,
                                property(null, DataTypeDefXsd.INT, "1"),
                                property(null, DataTypeDefXsd.INT, null),
                                property(null, DataTypeDefXsd.INT, "2")),
                        list("ListColls", AasSubmodelElements.SUBMODEL_ELEMENT_COLLECTION,
                                collection(null, property("System", DataTypeDefXsd.STRING, "ECLASS")),
                                collection(null, property("System", DataTypeDefXsd.STRING, "IEC CDD"))),
                        list("ListEmpty", AasSubmodelElements.PROPERTY),
                        list("ListOps", AasSubmodelElements.OPERATION, operation(null))))
                .build();
    }
}
```

`src/test/resources/valueonly/all-types-v3_1.json` (expected ValueOnly of `allTypes()` for V3.1 and V3.2):

```json
{
  "PString": "hello",
  "PInt": 5000,
  "PDecimal": 100000.00,
  "PDouble": 2.5,
  "PBool": true,
  "PDateTime": "2000-01-01T14:23:00.66372+14:00",
  "Mlp": [{"de": "Hallo"}, {"en": "Hello"}],
  "RangeInt": {"min": 3, "max": 15},
  "RangeDate": {"min": "2000-01-01"},
  "Doc": {"contentType": "application/pdf", "value": "/aasx/doc.pdf"},
  "DocEmpty": {"contentType": "application/pdf"},
  "Lib": {"contentType": "application/octet-stream", "value": "VGhpcyBpcyBteSBibG9i"},
  "Ref": {"type": "ExternalReference", "keys": [{"type": "GlobalReference", "value": "0173-1#02-BAA120#008"}]},
  "Rel": {
    "first": {"type": "ModelReference", "keys": [{"type": "Submodel", "value": "urn:x:sm:all"}, {"type": "Property", "value": "PInt"}]},
    "second": {"type": "ModelReference", "keys": [{"type": "Submodel", "value": "urn:x:sm:all"}, {"type": "Property", "value": "PString"}]}
  },
  "ARel": {
    "first": {"type": "ModelReference", "keys": [{"type": "Submodel", "value": "urn:x:sm:all"}, {"type": "Property", "value": "PInt"}]},
    "second": {"type": "ModelReference", "keys": [{"type": "Submodel", "value": "urn:x:sm:all"}, {"type": "Property", "value": "PString"}]},
    "annotations": {"AppliedRule": "TechnicalCurrentFlowDirection", "Weight": 7}
  },
  "Ent": {
    "statements": {"MaxRotationSpeed": 5000, "Name": [{"en": "Sub"}]},
    "entityType": "SelfManagedEntity",
    "globalAssetId": "urn:asset:sub:1",
    "specificAssetIds": [
      {"serial": "sn-1"},
      {"vendor": "acme", "externalSubjectId": {"type": "ExternalReference", "keys": [{"type": "GlobalReference", "value": "urn:vendor"}]}}
    ]
  },
  "Evt": {"observed": {"type": "ModelReference", "keys": [{"type": "Submodel", "value": "urn:x:sm:all"}, {"type": "Property", "value": "PInt"}]}},
  "Coll": {"Inner": 2.5, "Nested": {"Deep": false}},
  "CollEmpty": {},
  "ListProps": [1, null, 2],
  "ListColls": [{"System": "ECLASS"}, {"System": "IEC CDD"}],
  "ListEmpty": []
}
```

`src/test/resources/valueonly/all-types-v3_0.json` (the same in the V3.0 form; only `ARel.annotations` and `Ent.statements` differ):

```json
{
  "PString": "hello",
  "PInt": 5000,
  "PDecimal": 100000.00,
  "PDouble": 2.5,
  "PBool": true,
  "PDateTime": "2000-01-01T14:23:00.66372+14:00",
  "Mlp": [{"de": "Hallo"}, {"en": "Hello"}],
  "RangeInt": {"min": 3, "max": 15},
  "RangeDate": {"min": "2000-01-01"},
  "Doc": {"contentType": "application/pdf", "value": "/aasx/doc.pdf"},
  "DocEmpty": {"contentType": "application/pdf"},
  "Lib": {"contentType": "application/octet-stream", "value": "VGhpcyBpcyBteSBibG9i"},
  "Ref": {"type": "ExternalReference", "keys": [{"type": "GlobalReference", "value": "0173-1#02-BAA120#008"}]},
  "Rel": {
    "first": {"type": "ModelReference", "keys": [{"type": "Submodel", "value": "urn:x:sm:all"}, {"type": "Property", "value": "PInt"}]},
    "second": {"type": "ModelReference", "keys": [{"type": "Submodel", "value": "urn:x:sm:all"}, {"type": "Property", "value": "PString"}]}
  },
  "ARel": {
    "first": {"type": "ModelReference", "keys": [{"type": "Submodel", "value": "urn:x:sm:all"}, {"type": "Property", "value": "PInt"}]},
    "second": {"type": "ModelReference", "keys": [{"type": "Submodel", "value": "urn:x:sm:all"}, {"type": "Property", "value": "PString"}]},
    "annotations": [{"AppliedRule": "TechnicalCurrentFlowDirection"}, {"Weight": 7}]
  },
  "Ent": {
    "statements": [{"MaxRotationSpeed": 5000}, {"Name": [{"en": "Sub"}]}],
    "entityType": "SelfManagedEntity",
    "globalAssetId": "urn:asset:sub:1",
    "specificAssetIds": [
      {"serial": "sn-1"},
      {"vendor": "acme", "externalSubjectId": {"type": "ExternalReference", "keys": [{"type": "GlobalReference", "value": "urn:vendor"}]}}
    ]
  },
  "Evt": {"observed": {"type": "ModelReference", "keys": [{"type": "Submodel", "value": "urn:x:sm:all"}, {"type": "Property", "value": "PInt"}]}},
  "Coll": {"Inner": 2.5, "Nested": {"Deep": false}},
  "CollEmpty": {},
  "ListProps": [1, null, 2],
  "ListColls": [{"System": "ECLASS"}, {"System": "IEC CDD"}],
  "ListEmpty": []
}
```

- [ ] **Step 2: Write the failing test**

```java
package org.eclipse.slm.aas.clients.core.valueonly;

import org.eclipse.digitaltwin.aas4j.v3.model.AasSubmodelElements;
import org.eclipse.digitaltwin.aas4j.v3.model.DataTypeDefXsd;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultEntity;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultSubmodel;
import org.eclipse.slm.aas.clients.core.version.ApiVersion;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.eclipse.slm.aas.clients.core.valueonly.TestElements.*;

class ValueOnlyMapperWriteTest {

    private final ValueOnlyMapper mapper = ValueOnlyMapper.create();

    @Test
    void writesEveryElementTypeOfASubmodel() {
        var values = mapper.toValueOnly(allTypes());

        assertThat(values).isEqualTo(ValueOnly.parse(resource("all-types-v3_1.json")));
        assertThat(values.root().size()).isEqualTo(22);
        assertThat(values.toJson()).startsWith("{\"PString\":\"hello\",\"PInt\":5000,\"PDecimal\":100000.00,");
    }

    @Test
    void writesStatementsAndAnnotationsAsListsForV3_0() {
        var values = ValueOnlyMapper.forVersion(ApiVersion.V3_0).toValueOnly(allTypes());

        assertThat(values).isEqualTo(ValueOnly.parse(resource("all-types-v3_0.json")));
        assertThat(values.get("Ent.statements[0].MaxRotationSpeed").asInt()).isEqualTo(5000);
        assertThat(values.get("ARel.annotations[1].Weight").asInt()).isEqualTo(7);
    }

    @Test
    void writesV3_2LikeV3_1() {
        assertThat(ValueOnlyMapper.forVersion(ApiVersion.V3_2).toValueOnly(allTypes()))
                .isEqualTo(ValueOnlyMapper.forVersion(ApiVersion.V3_1).toValueOnly(allTypes()));
        assertThat(mapper.apiVersion()).isEqualTo(ApiVersion.latest());
    }

    @Test
    void leavesOutOperationsCapabilitiesAndEmptyValues() {
        var values = mapper.toValueOnly(allTypes());

        assertThat(values.root().has("Op")).isFalse();
        assertThat(values.root().has("Cap")).isFalse();
        assertThat(values.root().has("ListOps")).isFalse();
        assertThat(values.get("Coll").has("InnerCap")).isFalse();
        assertThat(values.root().has("PNull")).isFalse();
        assertThat(values.root().has("MlpEmpty")).isFalse();
        assertThat(values.get("CollEmpty").size()).isZero();
        assertThat(values.get("ListEmpty").size()).isZero();
    }

    @Test
    void keepsEveryListItemSoIndicesStayStable() {
        var values = mapper.toValueOnly(allTypes());

        assertThat(values.get("ListProps").toJson()).isEqualTo("[1,null,2]");
        assertThat(values.get("ListColls[1].System").asText()).isEqualTo("IEC CDD");
    }

    @Test
    void writesSingleElementsAsBareValues() {
        assertThat(mapper.toValueOnly(property("P", DataTypeDefXsd.INT, "5000")).toJson()).isEqualTo("5000");
        assertThat(mapper.toValueOnly(property("P", DataTypeDefXsd.INT, null)).toJson()).isEqualTo("null");
        assertThat(mapper.toValueOnly(mlp("M")).toJson()).isEqualTo("[]");
        assertThat(mapper.toValueOnly(range("R", DataTypeDefXsd.INT, "3", "15")).toJson())
                .isEqualTo("{\"min\":3,\"max\":15}");
        assertThat(mapper.toValueOnly(collection("C", property("Inner", DataTypeDefXsd.DOUBLE, "2.5"))).toJson())
                .isEqualTo("{\"Inner\":2.5}");
        assertThat(mapper.toValueOnly(list("L", AasSubmodelElements.PROPERTY,
                property(null, DataTypeDefXsd.STRING, "Martha"), property(null, DataTypeDefXsd.STRING, "Clark"))).toJson())
                .isEqualTo("[\"Martha\",\"Clark\"]");
        assertThat(mapper.toValueOnly(referenceElement("R", null)).toJson()).isEqualTo("null");
        assertThat(mapper.toValueOnly(blob("B", "application/octet-stream", null)).toJson())
                .isEqualTo("{\"contentType\":\"application/octet-stream\"}");
    }

    @Test
    void writesSeveralElementsAsOneObject() {
        var values = mapper.toValueOnly(List.of(property("arg1", DataTypeDefXsd.INT, "5000"),
                property("arg2", DataTypeDefXsd.INT, "2")));

        assertThat(values.toJson()).isEqualTo("{\"arg1\":5000,\"arg2\":2}");
    }

    @Test
    void canWritePropertyValuesAsStringsForServersThatRejectTypedValues() {
        var stringMapper = mapper.withPropertyValuesAsStrings(true);
        var values = stringMapper.toValueOnly(allTypes());

        assertThat(stringMapper.propertyValuesAsStrings()).isTrue();
        assertThat(mapper.propertyValuesAsStrings()).isFalse();
        assertThat(values.get("PInt")).isEqualTo(ValueNode.text("5000"));
        assertThat(values.get("PBool")).isEqualTo(ValueNode.text("true"));
        assertThat(values.get("ListProps").toJson()).isEqualTo("[\"1\",null,\"2\"]");
        assertThat(values.get("RangeInt").toJson()).isEqualTo("{\"min\":3,\"max\":15}");
    }

    @Test
    void writesAnnotationsUnderTheKeyAnnotationsByDefault() {
        var values = mapper.toValueOnly(annotatedRelationship("A"));

        assertThat(mapper.legacyAnnotationKey()).isFalse();
        assertThat(values.root().has("annotations")).isTrue();
        assertThat(values.root().has("annotation")).isFalse();
        assertThat(values.get("annotations.Weight").asInt()).isEqualTo(7);
    }

    @Test
    void canWriteTheLegacyAnnotationKeyForServersThatNeedIt() {
        var legacy = ValueOnlyMapper.forVersion(ApiVersion.V3_0).withLegacyAnnotationKey(true);
        var values = legacy.toValueOnly(allTypes());

        assertThat(legacy.legacyAnnotationKey()).isTrue();
        assertThat(legacy.withPropertyValuesAsStrings(true).legacyAnnotationKey()).isTrue();
        assertThat(mapper.withPropertyValuesAsStrings(true).withLegacyAnnotationKey(true).propertyValuesAsStrings())
                .isTrue();
        assertThat(values.get("ARel").has("annotations")).isFalse();
        assertThat(values.get("ARel.annotation[1].Weight").asInt()).isEqualTo(7);
        assertThat(mapper.withLegacyAnnotationKey(true).toValueOnly(annotatedRelationship("A")).toJson())
                .endsWith("\"annotation\":{\"AppliedRule\":\"TechnicalCurrentFlowDirection\",\"Weight\":7}}");
    }

    @Test
    void writesAnEmptyObjectForASubmodelWithoutElements() {
        assertThat(mapper.toValueOnly(new DefaultSubmodel.Builder().id("urn:x:empty").build()).toJson())
                .isEqualTo("{}");
    }

    @Test
    void writesOnlyTheEntityMembersThatAreSet() {
        var entity = new DefaultEntity.Builder().idShort("E")
                .entityType(org.eclipse.digitaltwin.aas4j.v3.model.EntityType.CO_MANAGED_ENTITY).build();

        assertThat(mapper.toValueOnly(entity).toJson()).isEqualTo("{\"entityType\":\"CoManagedEntity\"}");
    }

    @Test
    void rejectsElementsWithoutValueOnlyForm() {
        assertThatThrownBy(() -> mapper.toValueOnly(operation("Op")))
                .isInstanceOf(ValueOnlyMappingException.class)
                .hasMessage("At the root: a Operation has no ValueOnly form");
        assertThatThrownBy(() -> mapper.toValueOnly(list("L", AasSubmodelElements.CAPABILITY, capability(null))))
                .isInstanceOf(ValueOnlyMappingException.class)
                .hasMessageContaining("a SubmodelElementList has no ValueOnly form");
    }

    @Test
    void rejectsInvalidValuesWithTheirPath() {
        var submodel = new DefaultSubmodel.Builder().id("urn:x:bad")
                .submodelElements(collection("Coll", list("L", AasSubmodelElements.PROPERTY,
                        property(null, DataTypeDefXsd.INT, "1"), property(null, DataTypeDefXsd.INT, "abc"))))
                .build();

        assertThatThrownBy(() -> mapper.toValueOnly(submodel))
                .isInstanceOf(ValueOnlyMappingException.class)
                .hasMessage("At 'Coll.L[1]': Property value 'abc' is not a valid xs:int")
                .extracting(e -> ((ValueOnlyMappingException) e).getIdShortPath()).isEqualTo("Coll.L[1]");
        assertThat(mapper.withPropertyValuesAsStrings(true).toValueOnly(submodel).get("Coll.L[1]").asText())
                .isEqualTo("abc");
    }

    @Test
    void rejectsDuplicateAndMissingIdShorts() {
        var duplicate = new DefaultSubmodel.Builder().id("urn:x:dup")
                .submodelElements(List.of(property("P", DataTypeDefXsd.INT, "1"), property("P", DataTypeDefXsd.INT, "2")))
                .build();
        var missing = new DefaultSubmodel.Builder().id("urn:x:missing")
                .submodelElements(collection("C", property(null, DataTypeDefXsd.INT, "1")))
                .build();

        assertThatThrownBy(() -> mapper.toValueOnly(duplicate)).isInstanceOf(ValueOnlyMappingException.class)
                .hasMessage("At 'P': duplicate idShort 'P'");
        assertThatThrownBy(() -> mapper.toValueOnly(missing)).isInstanceOf(ValueOnlyMappingException.class)
                .hasMessageContaining("At 'C': a Property without idShort");
    }

    @Test
    void rejectsNullArguments() {
        assertThatThrownBy(() -> mapper.toValueOnly((DefaultSubmodel) null)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> ValueOnlyMapper.forVersion(null)).isInstanceOf(NullPointerException.class);
    }
}
```

- [ ] **Step 3: Run the test to verify it fails**

Run: `mvn -pl aas.clients.core -am test -Dtest=ValueOnlyMapperWriteTest -Dsurefire.failIfNoSpecifiedTests=false -Dgpg.skip=true 2>&1 | grep -E 'Tests run:|FAIL|ERROR|BUILD' | tail -15`
Expected: `BUILD FAILURE` with compilation errors "cannot find symbol … ValueOnlyMapper".

- [ ] **Step 4: Implement `ValueOnlySerializer`**

```java
package org.eclipse.slm.aas.clients.core.valueonly;

import com.fasterxml.jackson.core.JsonProcessingException;
import org.eclipse.digitaltwin.aas4j.v3.model.AnnotatedRelationshipElement;
import org.eclipse.digitaltwin.aas4j.v3.model.BasicEventElement;
import org.eclipse.digitaltwin.aas4j.v3.model.Blob;
import org.eclipse.digitaltwin.aas4j.v3.model.Capability;
import org.eclipse.digitaltwin.aas4j.v3.model.Entity;
import org.eclipse.digitaltwin.aas4j.v3.model.File;
import org.eclipse.digitaltwin.aas4j.v3.model.MultiLanguageProperty;
import org.eclipse.digitaltwin.aas4j.v3.model.Operation;
import org.eclipse.digitaltwin.aas4j.v3.model.Property;
import org.eclipse.digitaltwin.aas4j.v3.model.Range;
import org.eclipse.digitaltwin.aas4j.v3.model.Reference;
import org.eclipse.digitaltwin.aas4j.v3.model.ReferenceElement;
import org.eclipse.digitaltwin.aas4j.v3.model.RelationshipElement;
import org.eclipse.digitaltwin.aas4j.v3.model.SpecificAssetId;
import org.eclipse.digitaltwin.aas4j.v3.model.SubmodelElement;
import org.eclipse.digitaltwin.aas4j.v3.model.SubmodelElementCollection;
import org.eclipse.digitaltwin.aas4j.v3.model.SubmodelElementList;
import org.eclipse.slm.aas.clients.core.http.AasJson;
import org.eclipse.slm.aas.clients.core.version.ApiVersion;

import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** aas4j elements to ValueOnly trees. Stateless apart from its options; see {@link ValueOnlyMapper}. */
final class ValueOnlySerializer {

    private final ApiVersion version;
    private final boolean propertyValuesAsStrings;
    private final boolean legacyAnnotationKey;

    ValueOnlySerializer(ApiVersion version, boolean propertyValuesAsStrings, boolean legacyAnnotationKey) {
        this.version = version;
        this.propertyValuesAsStrings = propertyValuesAsStrings;
        this.legacyAnnotationKey = legacyAnnotationKey;
    }

    /** Operations, Capabilities and lists of them have no ValueOnly form. */
    static boolean hasValueOnlyForm(SubmodelElement element) {
        if (element instanceof Operation || element instanceof Capability) {
            return false;
        }
        if (element instanceof SubmodelElementList list) {
            return list.getValue() == null || list.getValue().stream().allMatch(ValueOnlySerializer::hasValueOnlyForm);
        }
        return true;
    }

    /** Elements keyed by idShort; elements without a ValueOnly form or without a value are left out. */
    ValueNode.ObjectValue elements(List<? extends SubmodelElement> elements, IdShortPath parent) {
        var members = new LinkedHashMap<String, ValueNode>();
        if (elements == null) {
            return new ValueNode.ObjectValue(members);
        }
        for (var element : elements) {
            if (element == null || !hasValueOnlyForm(element)) {
                continue;
            }
            var idShort = element.getIdShort();
            if (idShort == null || idShort.isEmpty()) {
                throw new ValueOnlyMappingException(parent.toString(), "a " + typeName(element)
                        + " without idShort cannot be written as a member of a ValueOnly object");
            }
            var path = parent.key(idShort);
            if (members.containsKey(idShort)) {
                throw new ValueOnlyMappingException(path.toString(), "duplicate idShort '" + idShort + "'");
            }
            var value = value(element, path);
            if (!isOmittedInObject(element, value)) {
                members.put(idShort, value);
            }
        }
        return new ValueNode.ObjectValue(members);
    }

    /**
     * Value of one element. Never omits anything: a Property without value gives {@code null}, an empty
     * MultiLanguageProperty {@code []}, a Range without min and max {@code {}}.
     *
     * @throws ValueOnlyMappingException for Operations, Capabilities and invalid values
     */
    ValueNode value(SubmodelElement element, IdShortPath path) {
        return switch (element) {
            case Property property -> propertyValuesAsStrings
                    ? (property.getValue() == null ? ValueNode.nullValue() : ValueNode.text(property.getValue()))
                    : XsdValues.toJson(property.getValue(), property.getValueType(), path, "Property value");
            case MultiLanguageProperty mlp -> multiLanguage(mlp, path);
            case Range range -> range(range, path);
            case File file -> contentObject(file.getContentType(),
                    file.getValue() == null || file.getValue().isEmpty() ? null : file.getValue());
            case Blob blob -> contentObject(blob.getContentType(),
                    blob.getValue() == null || blob.getValue().length == 0
                            ? null : Base64.getEncoder().encodeToString(blob.getValue()));
            case ReferenceElement reference -> reference.getValue() == null
                    ? ValueNode.nullValue() : reference(reference.getValue());
            case AnnotatedRelationshipElement annotated -> annotated(annotated, path);
            case RelationshipElement relationship -> relationship(relationship);
            case Entity entity -> entity(entity, path);
            case BasicEventElement event -> {
                var members = new LinkedHashMap<String, ValueNode>();
                if (event.getObserved() != null) {
                    members.put("observed", reference(event.getObserved()));
                }
                yield new ValueNode.ObjectValue(members);
            }
            case SubmodelElementCollection collection -> elements(collection.getValue(), path);
            case SubmodelElementList list -> list(list, path);
            case Operation ignored -> throw noValueOnlyForm(element, path);
            case Capability ignored -> throw noValueOnlyForm(element, path);
            default -> throw new ValueOnlyMappingException(path.toString(),
                    "unsupported submodel element type " + element.getClass().getName());
        };
    }

    /** Inside objects, empty values are left out; collections and lists are always written. */
    private static boolean isOmittedInObject(SubmodelElement element, ValueNode value) {
        if (element instanceof SubmodelElementCollection || element instanceof SubmodelElementList) {
            return false;
        }
        return value.isNull() || ((value.isObject() || value.isList()) && value.size() == 0);
    }

    private ValueNode list(SubmodelElementList list, IdShortPath path) {
        if (!hasValueOnlyForm(list)) {
            throw noValueOnlyForm(list, path);
        }
        var items = new ArrayList<ValueNode>();
        if (list.getValue() != null) {
            for (var i = 0; i < list.getValue().size(); i++) {
                var item = list.getValue().get(i);
                items.add(item == null ? ValueNode.nullValue() : value(item, path.index(i)));
            }
        }
        return new ValueNode.ListValue(items);
    }

    private static ValueNode multiLanguage(MultiLanguageProperty mlp, IdShortPath path) {
        var items = new ArrayList<ValueNode>();
        if (mlp.getValue() != null) {
            for (var text : mlp.getValue()) {
                if (text.getLanguage() == null || text.getText() == null) {
                    throw new ValueOnlyMappingException(path.toString(),
                            "MultiLanguageProperty text without language or text");
                }
                items.add(new ValueNode.ObjectValue(Map.of(text.getLanguage(), ValueNode.text(text.getText()))));
            }
        }
        return new ValueNode.ListValue(items);
    }

    private static ValueNode range(Range range, IdShortPath path) {
        var members = new LinkedHashMap<String, ValueNode>();
        if (range.getMin() != null) {
            members.put("min", XsdValues.toJson(range.getMin(), range.getValueType(), path, "Range min"));
        }
        if (range.getMax() != null) {
            members.put("max", XsdValues.toJson(range.getMax(), range.getValueType(), path, "Range max"));
        }
        return new ValueNode.ObjectValue(members);
    }

    private static ValueNode contentObject(String contentType, String value) {
        var members = new LinkedHashMap<String, ValueNode>();
        if (contentType != null) {
            members.put("contentType", ValueNode.text(contentType));
        }
        if (value != null) {
            members.put("value", ValueNode.text(value));
        }
        return new ValueNode.ObjectValue(members);
    }

    private static LinkedHashMap<String, ValueNode> firstAndSecond(RelationshipElement relationship) {
        var members = new LinkedHashMap<String, ValueNode>();
        if (relationship.getFirst() != null) {
            members.put("first", reference(relationship.getFirst()));
        }
        if (relationship.getSecond() != null) {
            members.put("second", reference(relationship.getSecond()));
        }
        return members;
    }

    private static ValueNode relationship(RelationshipElement relationship) {
        return new ValueNode.ObjectValue(firstAndSecond(relationship));
    }

    /** {@code annotations}, or the pre-V3.0.2 key {@code annotation} if requested; the shape follows the version. */
    private ValueNode annotated(AnnotatedRelationshipElement annotated, IdShortPath path) {
        var members = firstAndSecond(annotated);
        var annotations = elements(annotated.getAnnotations(), path);
        if (annotations.size() > 0) {
            members.put(legacyAnnotationKey ? "annotation" : "annotations", versionedObject(annotations));
        }
        return new ValueNode.ObjectValue(members);
    }

    private ValueNode entity(Entity entity, IdShortPath path) {
        var members = new LinkedHashMap<String, ValueNode>();
        var statements = elements(entity.getStatements(), path);
        if (statements.size() > 0) {
            members.put("statements", versionedObject(statements));
        }
        if (entity.getEntityType() != null) {
            members.put("entityType", ValueNode.text(AasJson.mapper().convertValue(entity.getEntityType(), String.class)));
        }
        if (entity.getGlobalAssetId() != null) {
            members.put("globalAssetId", ValueNode.text(entity.getGlobalAssetId()));
        }
        if (entity.getSpecificAssetIds() != null && !entity.getSpecificAssetIds().isEmpty()) {
            var ids = new ArrayList<ValueNode>();
            for (var id : entity.getSpecificAssetIds()) {
                ids.add(specificAssetId(id));
            }
            members.put("specificAssetIds", new ValueNode.ListValue(ids));
        }
        return new ValueNode.ObjectValue(members);
    }

    /**
     * V3.0 writes {@code statements} and {@code annotations} as a list of one-member objects
     * ({@code [{"a":1},{"b":2}]}); V3.1 and later as one object ({@code {"a":1,"b":2}}).
     */
    private ValueNode versionedObject(ValueNode.ObjectValue object) {
        if (version.isAtLeast(ApiVersion.V3_1)) {
            return object;
        }
        var items = new ArrayList<ValueNode>();
        object.members().forEach((key, value) -> items.add(new ValueNode.ObjectValue(Map.of(key, value))));
        return new ValueNode.ListValue(items);
    }

    /** {@code {"<name>": "<value>"}} plus {@code externalSubjectId} when set (the form BaSyx uses). */
    private static ValueNode specificAssetId(SpecificAssetId id) {
        var members = new LinkedHashMap<String, ValueNode>();
        members.put(id.getName(), ValueNode.text(id.getValue()));
        if (id.getExternalSubjectId() != null) {
            members.put("externalSubjectId", reference(id.getExternalSubjectId()));
        }
        return new ValueNode.ObjectValue(members);
    }

    /** A Reference in format "Normal", exactly as the aas4j JSON serializer writes it. */
    static ValueNode reference(Reference reference) {
        try {
            return ValueJson.parse(AasJson.mapper().writeValueAsString(reference));
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Cannot serialize reference: " + e.getOriginalMessage(), e);
        }
    }

    private static ValueOnlyMappingException noValueOnlyForm(SubmodelElement element, IdShortPath path) {
        return new ValueOnlyMappingException(path.toString(), "a " + typeName(element) + " has no ValueOnly form");
    }

    static String typeName(SubmodelElement element) {
        for (var type : List.of(AnnotatedRelationshipElement.class, BasicEventElement.class, Blob.class,
                Capability.class, Entity.class, File.class, MultiLanguageProperty.class, Operation.class,
                Property.class, Range.class, ReferenceElement.class, RelationshipElement.class,
                SubmodelElementCollection.class, SubmodelElementList.class)) {
            if (type.isInstance(element)) {
                return type.getSimpleName();
            }
        }
        return element.getClass().getSimpleName();
    }
}
```

- [ ] **Step 5: Implement the writing half of `ValueOnlyMapper`**

```java
package org.eclipse.slm.aas.clients.core.valueonly;

import org.eclipse.digitaltwin.aas4j.v3.model.Submodel;
import org.eclipse.digitaltwin.aas4j.v3.model.SubmodelElement;
import org.eclipse.slm.aas.clients.core.version.ApiVersion;

import java.util.List;
import java.util.Objects;

/**
 * Converts between aas4j submodels/elements and ValueOnly payloads (IDTA-01001 "Format Value").
 *
 * <p><b>Writing</b> ({@code toValueOnly}): Property and Range values get the JSON type of their
 * {@code valueType} ({@code xs:int} → number, {@code xs:boolean} → boolean, {@code xs:dateTime} → string).
 * Operations and Capabilities are left out, as are elements without a value inside objects. Inside lists
 * every item is written ({@code null} for a Property without value) so that indices stay stable.
 *
 * <p><b>Versions:</b> V3.0 writes Entity {@code statements} and AnnotatedRelationshipElement
 * {@code annotations} as lists of one-member objects, V3.1 and later as one object.
 * {@link #withLegacyAnnotationKey(boolean)} writes the key {@code annotation} instead.
 *
 * <p>Instances are immutable and thread-safe.
 */
public final class ValueOnlyMapper {

    private final ApiVersion apiVersion;
    private final boolean propertyValuesAsStrings;
    private final boolean legacyAnnotationKey;
    private final ValueOnlySerializer serializer;

    private ValueOnlyMapper(ApiVersion apiVersion, boolean propertyValuesAsStrings, boolean legacyAnnotationKey) {
        this.apiVersion = Objects.requireNonNull(apiVersion, "apiVersion");
        this.propertyValuesAsStrings = propertyValuesAsStrings;
        this.legacyAnnotationKey = legacyAnnotationKey;
        this.serializer = new ValueOnlySerializer(apiVersion, propertyValuesAsStrings, legacyAnnotationKey);
    }

    /** Mapper for {@link ApiVersion#latest()} with typed property values and the key {@code annotations}. */
    public static ValueOnlyMapper create() {
        return forVersion(ApiVersion.latest());
    }

    /**
     * Mapper that writes the ValueOnly form of {@code apiVersion}, with typed property values and the key
     * {@code annotations}.
     */
    public static ValueOnlyMapper forVersion(ApiVersion apiVersion) {
        return new ValueOnlyMapper(apiVersion, false, false);
    }

    /**
     * Copy of this mapper that writes Property values as JSON strings ({@code "5000"} instead of
     * {@code 5000}). The spec requires typed values; use this only for servers that reject them, such as
     * BaSyx 2.0.0-milestone-15, whose {@code PATCH …/$value} answers 500 to a JSON number or boolean.
     */
    public ValueOnlyMapper withPropertyValuesAsStrings(boolean propertyValuesAsStrings) {
        return new ValueOnlyMapper(apiVersion, propertyValuesAsStrings, legacyAnnotationKey);
    }

    /**
     * Copy of this mapper that writes the annotations of an AnnotatedRelationshipElement under the key
     * {@code annotation} (before V3.0.2) instead of {@code annotations}; their shape still follows the API
     * version. The spec requires {@code annotations}; use this only for servers that need the old key, such as
     * BaSyx 2.0.0-milestone-15, whose {@code PATCH …/$value} answers 500 to {@code annotations}. Reading
     * accepts both keys whatever this option says.
     */
    public ValueOnlyMapper withLegacyAnnotationKey(boolean legacyAnnotationKey) {
        return new ValueOnlyMapper(apiVersion, propertyValuesAsStrings, legacyAnnotationKey);
    }

    public ApiVersion apiVersion() {
        return apiVersion;
    }

    public boolean propertyValuesAsStrings() {
        return propertyValuesAsStrings;
    }

    public boolean legacyAnnotationKey() {
        return legacyAnnotationKey;
    }

    /**
     * ValueOnly of a submodel: an object keyed by the idShorts of its elements (body of
     * {@code GET/PATCH /submodels/{id}/$value}).
     *
     * @throws ValueOnlyMappingException if an element cannot be written (see class description)
     */
    public ValueOnly toValueOnly(Submodel submodel) {
        Objects.requireNonNull(submodel, "submodel");
        return ValueOnly.of(serializer.elements(submodel.getSubmodelElements(), IdShortPath.root()));
    }

    /**
     * ValueOnly of one element: its bare value without idShort, e.g. {@code 5000} for a Property (body of
     * {@code GET/PATCH …/submodel-elements/{idShortPath}/$value}). A Property without value gives
     * {@code null}.
     *
     * @throws ValueOnlyMappingException for Operations, Capabilities and invalid values
     */
    public ValueOnly toValueOnly(SubmodelElement element) {
        Objects.requireNonNull(element, "element");
        return ValueOnly.of(serializer.value(element, IdShortPath.root()));
    }

    /**
     * ValueOnly of several elements as one object keyed by idShort, as used for operation arguments
     * ({@code inputArguments} of {@code …/invoke/$value}).
     *
     * @throws ValueOnlyMappingException if an element cannot be written (see class description)
     */
    public ValueOnly toValueOnly(List<? extends SubmodelElement> elements) {
        Objects.requireNonNull(elements, "elements");
        return ValueOnly.of(serializer.elements(elements, IdShortPath.root()));
    }
}
```

- [ ] **Step 6: Run the test to verify it passes**

Run: `mvn -pl aas.clients.core -am test -Dtest=ValueOnlyMapperWriteTest -Dsurefire.failIfNoSpecifiedTests=false -Dgpg.skip=true 2>&1 | grep -E 'Tests run:|FAIL|ERROR|BUILD' | tail -15`
Expected: 16 tests pass.

- [ ] **Step 7: Commit**

```bash
git add aas.clients.core/src/main/java/org/eclipse/slm/aas/clients/core/valueonly/ValueOnlySerializer.java \
        aas.clients.core/src/main/java/org/eclipse/slm/aas/clients/core/valueonly/ValueOnlyMapper.java \
        aas.clients.core/src/test/java/org/eclipse/slm/aas/clients/core/valueonly/TestElements.java \
        aas.clients.core/src/test/java/org/eclipse/slm/aas/clients/core/valueonly/ValueOnlyMapperWriteTest.java \
        aas.clients.core/src/test/resources/valueonly/all-types-v3_1.json \
        aas.clients.core/src/test/resources/valueonly/all-types-v3_0.json
git commit -m "feat(clients-core): Write aas4j submodels and elements as ValueOnly"
```

---

### Task 5: `ValueOnlyMapper` — applying ValueOnly onto a copy of a reference model

**Files:**
- Create: `aas.clients.core/src/main/java/org/eclipse/slm/aas/clients/core/valueonly/ValueOnlyApplier.java`
- Modify: `aas.clients.core/src/main/java/org/eclipse/slm/aas/clients/core/valueonly/ValueOnlyMapper.java` (replace the whole file)
- Test: `aas.clients.core/src/test/java/org/eclipse/slm/aas/clients/core/valueonly/ValueOnlyMapperApplyTest.java`

- [ ] **Step 1: Write the failing test**

```java
package org.eclipse.slm.aas.clients.core.valueonly;

import org.eclipse.digitaltwin.aas4j.v3.model.AasSubmodelElements;
import org.eclipse.digitaltwin.aas4j.v3.model.AnnotatedRelationshipElement;
import org.eclipse.digitaltwin.aas4j.v3.model.Blob;
import org.eclipse.digitaltwin.aas4j.v3.model.DataTypeDefXsd;
import org.eclipse.digitaltwin.aas4j.v3.model.Entity;
import org.eclipse.digitaltwin.aas4j.v3.model.EntityType;
import org.eclipse.digitaltwin.aas4j.v3.model.MultiLanguageProperty;
import org.eclipse.digitaltwin.aas4j.v3.model.Property;
import org.eclipse.digitaltwin.aas4j.v3.model.Submodel;
import org.eclipse.digitaltwin.aas4j.v3.model.SubmodelElement;
import org.eclipse.digitaltwin.aas4j.v3.model.SubmodelElementCollection;
import org.eclipse.digitaltwin.aas4j.v3.model.SubmodelElementList;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultLangStringTextType;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultProperty;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultSpecificAssetId;
import org.eclipse.slm.aas.clients.core.version.ApiVersion;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;

import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.eclipse.slm.aas.clients.core.valueonly.TestElements.*;

class ValueOnlyMapperApplyTest {

    private final ValueOnlyMapper mapper = ValueOnlyMapper.create();

    private static SubmodelElement element(Submodel submodel, String idShort) {
        return submodel.getSubmodelElements().stream()
                .filter(e -> idShort.equals(e.getIdShort()))
                .findFirst().orElseThrow();
    }

    @ParameterizedTest
    @EnumSource(ApiVersion.class)
    void roundTripsEveryElementTypeOfASubmodel(ApiVersion version) {
        var versionMapper = ValueOnlyMapper.forVersion(version);
        var reference = allTypes();

        var result = versionMapper.applyValues(reference, versionMapper.toValueOnly(reference));

        assertThat(result).isEqualTo(allTypes()).isNotSameAs(reference);
    }

    @Test
    void roundTripsPropertyValuesWrittenAsStrings() {
        var stringMapper = mapper.withPropertyValuesAsStrings(true);

        assertThat(mapper.applyValues(allTypes(), stringMapper.toValueOnly(allTypes()))).isEqualTo(allTypes());
    }

    @Test
    void setsOnlyTheGivenValuesOnACopy() {
        var reference = allTypes();
        var values = ValueOnly.parse("""
                {"PInt": 6000, "Coll": {"Nested": {"Deep": true}}, "ListProps": [7]}""");

        var result = mapper.applyValues(reference, values);

        assertThat(((Property) element(result, "PInt")).getValue()).isEqualTo("6000");
        var coll = (SubmodelElementCollection) element(result, "Coll");
        assertThat(((Property) coll.getValue().get(0)).getValue()).isEqualTo("2.5");
        assertThat(((Property) ((SubmodelElementCollection) coll.getValue().get(1)).getValue().get(0)).getValue())
                .isEqualTo("true");
        var list = (SubmodelElementList) element(result, "ListProps");
        assertThat(list.getValue()).extracting(e -> ((Property) e).getValue()).containsExactly("7", null, "2");
        assertThat(((Property) element(result, "PString")).getValue()).isEqualTo("hello");
        assertThat(reference).isEqualTo(allTypes());
    }

    @Test
    void appliesTheBareValueOfOneElement() {
        var reference = property("P", DataTypeDefXsd.INT, "1");

        DefaultProperty result = mapper.applyValues(reference, ValueOnly.parse("5000"));

        assertThat(result.getValue()).isEqualTo("5000");
        assertThat(result.getIdShort()).isEqualTo("P");
        assertThat(reference.getValue()).isEqualTo("1");
    }

    @Test
    void appliesAnObjectKeyedByIdShortToAListOfElements() {
        var reference = List.of(property("out1", DataTypeDefXsd.INT, null), property("out2", DataTypeDefXsd.STRING, "x"));

        var result = mapper.applyValues(reference, ValueOnly.parse("{\"out1\":5002}"));

        assertThat(result).extracting(e -> ((Property) e).getValue()).containsExactly("5002", "x");
        assertThat(reference.get(0).getValue()).isNull();
    }

    @Test
    void appliesEveryCompositeValue() {
        var values = ValueOnly.parse("""
                {
                  "Mlp": [{"en": "Bye"}],
                  "RangeInt": {"min": 1, "max": 2},
                  "Doc": {"contentType": "text/plain", "value": "/x.txt"},
                  "Lib": {"contentType": "text/plain", "value": "SGVsbG8="},
                  "Ref": {"type": "ExternalReference", "keys": [{"type": "GlobalReference", "value": "urn:new"}]},
                  "Rel": {"first": {"type": "ModelReference", "keys": [{"type": "Submodel", "value": "urn:a"}]}},
                  "Evt": {"observed": {"type": "ModelReference", "keys": [{"type": "Submodel", "value": "urn:b"}]}},
                  "ListColls": [{"System": "X"}, {"System": "Y"}]
                }""");

        var result = mapper.applyValues(allTypes(), values);

        assertThat(element(result, "Mlp")).isEqualTo(mlp("Mlp", "en", "Bye"));
        assertThat(element(result, "RangeInt")).isEqualTo(range("RangeInt", DataTypeDefXsd.INT, "1", "2"));
        assertThat(element(result, "Doc")).isEqualTo(file("Doc", "text/plain", "/x.txt"));
        assertThat(element(result, "Lib")).isEqualTo(blob("Lib", "text/plain", "Hello"));
        assertThat(element(result, "Ref")).isEqualTo(referenceElement("Ref", externalReference("urn:new")));
        var rel = (org.eclipse.digitaltwin.aas4j.v3.model.RelationshipElement) element(result, "Rel");
        assertThat(rel.getFirst().getKeys()).singleElement().satisfies(k -> assertThat(k.getValue()).isEqualTo("urn:a"));
        assertThat(rel.getSecond()).isEqualTo(modelReference("urn:x:sm:all", "PString"));
        var evt = (org.eclipse.digitaltwin.aas4j.v3.model.BasicEventElement) element(result, "Evt");
        assertThat(evt.getObserved().getKeys().get(0).getValue()).isEqualTo("urn:b");
        var listColls = (SubmodelElementList) element(result, "ListColls");
        assertThat(listColls.getValue()).extracting(c -> ((Property) ((SubmodelElementCollection) c).getValue().get(0)).getValue())
                .containsExactly("X", "Y");
    }

    @Test
    void appliesAnnotationsInEveryForm() {
        var objectForm = "{\"annotations\":{\"Weight\":8}}";
        var listForm = "{\"annotations\":[{\"AppliedRule\":\"R\"},{\"Weight\":9}]}";
        var basyxForm = "{\"annotation\":[{\"Weight\":\"10\"}]}";

        assertThat(weight(mapper.applyValues(annotatedRelationship("A"), ValueOnly.parse(objectForm)))).isEqualTo("8");
        var fromList = mapper.applyValues(annotatedRelationship("A"), ValueOnly.parse(listForm));
        assertThat(weight(fromList)).isEqualTo("9");
        assertThat(((Property) fromList.getAnnotations().get(0)).getValue()).isEqualTo("R");
        assertThat(weight(mapper.applyValues(annotatedRelationship("A"), ValueOnly.parse(basyxForm)))).isEqualTo("10");
    }

    @Test
    void roundTripsTheLegacyAnnotationKey() {
        var changed = mapper.applyValues(annotatedRelationship("A"), ValueOnly.parse("{\"annotations\":{\"Weight\":8}}"));

        for (var version : ApiVersion.values()) {
            var legacy = ValueOnlyMapper.forVersion(version).withLegacyAnnotationKey(true);
            var written = legacy.toValueOnly(changed);

            assertThat(written.root().has("annotation")).as(version.toString()).isTrue();
            assertThat(legacy.applyValues(annotatedRelationship("A"), written)).as(version.toString()).isEqualTo(changed);
            assertThat(legacy.applyValues(allTypes(), legacy.toValueOnly(allTypes()))).as(version.toString())
                    .isEqualTo(allTypes());
        }
        assertThat(weight(changed)).isEqualTo("8");
    }

    private static String weight(AnnotatedRelationshipElement element) {
        return ((Property) element.getAnnotations().get(1)).getValue();
    }

    @Test
    void appliesEntityValuesInEveryForm() {
        var v31 = ValueOnly.parse("""
                {"statements": {"MaxRotationSpeed": 6000},
                 "entityType": "CoManagedEntity",
                 "globalAssetId": "urn:asset:new",
                 "specificAssetIds": [{"serial": "sn-2"}, {"name": "vendor", "value": "other"}]}""");
        var v30 = ValueOnly.parse("""
                {"statements": [{"MaxRotationSpeed": "6001"}, {"Name": [{"de": "Unter"}]}]}""");

        Entity fromV31 = mapper.applyValues(entity("E"), v31);
        Entity fromV30 = mapper.applyValues(entity("E"), v30);

        assertThat(((Property) fromV31.getStatements().get(0)).getValue()).isEqualTo("6000");
        assertThat(fromV31.getEntityType()).isEqualTo(EntityType.CO_MANAGED_ENTITY);
        assertThat(fromV31.getGlobalAssetId()).isEqualTo("urn:asset:new");
        assertThat(fromV31.getSpecificAssetIds()).containsExactly(
                new DefaultSpecificAssetId.Builder().name("serial").value("sn-2").build(),
                new DefaultSpecificAssetId.Builder().name("vendor").value("other").build());
        assertThat(((Property) fromV30.getStatements().get(0)).getValue()).isEqualTo("6001");
        assertThat(((MultiLanguageProperty) fromV30.getStatements().get(1)).getValue())
                .containsExactly(new DefaultLangStringTextType.Builder().language("de").text("Unter").build());
        assertThat(fromV30.getGlobalAssetId()).isEqualTo("urn:asset:sub:1");
    }

    @Test
    void readsAMultiLanguageObjectWithSeveralLanguages() {
        MultiLanguageProperty result = mapper.applyValues(mlp("M"), ValueOnly.parse("{\"de\":\"Hallo\",\"en\":\"Hello\"}"));

        assertThat(result).isEqualTo(mlp("M", "de", "Hallo", "en", "Hello"));
    }

    @Test
    void nullClearsValues() {
        var values = ValueOnly.parse("""
                {"PInt": null, "Mlp": null, "RangeInt": null, "Doc": null, "Lib": null, "Ref": null,
                 "Ent": {"globalAssetId": null, "specificAssetIds": null}}""");

        var result = mapper.applyValues(allTypes(), values);

        assertThat(((Property) element(result, "PInt")).getValue()).isNull();
        assertThat(((MultiLanguageProperty) element(result, "Mlp")).getValue()).isEmpty();
        assertThat(element(result, "RangeInt")).isEqualTo(range("RangeInt", DataTypeDefXsd.INT, null, null));
        assertThat(element(result, "Doc")).isEqualTo(file("Doc", "application/pdf", null));
        assertThat(((Blob) element(result, "Lib")).getValue()).isNull();
        assertThat(element(result, "Ref")).isEqualTo(referenceElement("Ref", null));
        var entity = (Entity) element(result, "Ent");
        assertThat(entity.getGlobalAssetId()).isNull();
        assertThat(entity.getSpecificAssetIds()).isEmpty();
        assertThat(entity.getStatements()).hasSize(2);
    }

    @Test
    void readsBlobValuesAsBase64() {
        Blob result = mapper.applyValues(blob("B", "application/octet-stream", null),
                ValueOnly.parse("{\"value\":\"VGhpcyBpcyBteSBibG9i\"}"));

        assertThat(new String(result.getValue(), StandardCharsets.UTF_8)).isEqualTo("This is my blob");
        assertThat(result.getContentType()).isEqualTo("application/octet-stream");
    }

    @ParameterizedTest(name = "{0}")
    @CsvSource(delimiter = '|', quoteCharacter = '`', value = {
            "`{\"Nope\":1}`                                  | Nope       | no submodel element with idShort 'Nope' in the reference",
            "`{\"Coll\":{\"Nope\":1}}`                       | Coll.Nope  | no submodel element with idShort 'Nope' in the reference",
            "`{\"Op\":{}}`                                   | Op         | a Operation has no ValueOnly form",
            "`{\"Coll\":{\"InnerCap\":{}}}`                  | Coll.InnerCap | a Capability has no ValueOnly form",
            "`{\"PInt\":\"abc\"}`                            | PInt       | Property value 'abc' is not a valid xs:int",
            "`{\"PString\":42}`                              | PString    | is a number, which does not fit valueType xs:string",
            "`{\"PBool\":{}}`                                | PBool      | is an object",
            "`{\"ListProps\":[1,2,3,4]}`                     | ListProps[3] | the reference list has only 3 element(s)",
            "`{\"ListProps\":{}}`                            | ListProps  | expected a list",
            "`{\"Coll\":[]}`                                 | Coll       | expected an object keyed by idShort",
            "`{\"RangeInt\":{\"min\":1,\"avg\":2}}`          | RangeInt   | unexpected member 'avg'",
            "`{\"Mlp\":[\"de\"]}`                            | Mlp        | expected a {\"<language>\": \"<text>\"} object",
            "`{\"Mlp\":[{\"de\":1}]}`                        | Mlp        | text of language 'de' as a string",
            "`{\"Doc\":\"/x.pdf\"}`                          | Doc        | expected an object with contentType and value",
            "`{\"Lib\":{\"value\":\"This is my blob\"}}`     | Lib        | Blob value is not valid Base64",
            "`{\"Ref\":{\"keys\":[]}}`                       | Ref        | expected the value as a Reference with type and keys",
            "`{\"Ref\":{\"type\":\"Nope\",\"keys\":[]}}`     | Ref        | the value is not a valid Reference",
            "`{\"Rel\":{\"third\":null}}`                    | Rel        | unexpected member 'third'",
            "`{\"Rel\":null}`                                | Rel        | expected an object with first and second",
            "`{\"ARel\":{\"annotations\":{},\"annotation\":{}}}` | ARel   | both 'annotations' and 'annotation' are present",
            "`{\"ARel\":{\"annotations\":[{\"Weight\":1},{\"Weight\":2}]}}` | ARel.Weight | duplicate idShort 'Weight' in annotations",
            "`{\"Ent\":{\"entityType\":\"Managed\"}}`        | Ent        | unknown entityType 'Managed'",
            "`{\"Ent\":{\"specificAssetIds\":[{\"a\":\"1\",\"b\":\"2\"}]}}` | Ent | a specific asset id needs exactly one",
            "`{\"Ent\":{\"statements\":5}}`                  | Ent        | statements as an object or a list of objects",
            "`{\"Evt\":{\"observed\":\"x\"}}`                | Evt        | expected observed as a Reference with type and keys"})
    void rejectsPayloadsThatDoNotFitTheReference(String json, String path, String message) {
        assertThatThrownBy(() -> mapper.applyValues(allTypes(), ValueOnly.parse(json)))
                .isInstanceOf(ValueOnlyMappingException.class)
                .hasMessageContaining(message)
                .extracting(e -> ((ValueOnlyMappingException) e).getIdShortPath()).isEqualTo(path);
    }

    @Test
    void rejectsANonObjectRootForSubmodels() {
        assertThatThrownBy(() -> mapper.applyValues(allTypes(), ValueOnly.parse("[1]")))
                .isInstanceOf(ValueOnlyMappingException.class)
                .hasMessage("At the root: expected an object keyed by idShort, found [1]");
    }

    @Test
    void submodelWithoutElementsAcceptsOnlyAnEmptyObject() {
        var metadataOnly = new org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultSubmodel.Builder()
                .id("urn:x:meta").build();

        assertThat(mapper.applyValues(metadataOnly, ValueOnly.parse("{}")).getId()).isEqualTo("urn:x:meta");
        assertThatThrownBy(() -> mapper.applyValues(metadataOnly, ValueOnly.parse("{\"PInt\":1}")))
                .isInstanceOf(ValueOnlyMappingException.class)
                .hasMessageContaining("no submodel element with idShort 'PInt'");
    }

    @Test
    void rejectsNullArguments() {
        assertThatThrownBy(() -> mapper.applyValues(allTypes(), null)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> mapper.applyValues((Submodel) null, ValueOnly.parse("{}")))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> mapper.applyValues(list("L", AasSubmodelElements.PROPERTY), null))
                .isInstanceOf(NullPointerException.class);
    }
}
```

- [ ] **Step 2: Run the test to verify it fails**

Run: `mvn -pl aas.clients.core -am test -Dtest=ValueOnlyMapperApplyTest -Dsurefire.failIfNoSpecifiedTests=false -Dgpg.skip=true 2>&1 | grep -E 'Tests run:|FAIL|ERROR|BUILD' | tail -15`
Expected: `BUILD FAILURE` with compilation errors "cannot find symbol … method applyValues".

- [ ] **Step 3: Implement `ValueOnlyApplier`**

```java
package org.eclipse.slm.aas.clients.core.valueonly;

import com.fasterxml.jackson.core.JsonProcessingException;
import org.eclipse.digitaltwin.aas4j.v3.model.AnnotatedRelationshipElement;
import org.eclipse.digitaltwin.aas4j.v3.model.BasicEventElement;
import org.eclipse.digitaltwin.aas4j.v3.model.Blob;
import org.eclipse.digitaltwin.aas4j.v3.model.Entity;
import org.eclipse.digitaltwin.aas4j.v3.model.EntityType;
import org.eclipse.digitaltwin.aas4j.v3.model.File;
import org.eclipse.digitaltwin.aas4j.v3.model.LangStringTextType;
import org.eclipse.digitaltwin.aas4j.v3.model.MultiLanguageProperty;
import org.eclipse.digitaltwin.aas4j.v3.model.Property;
import org.eclipse.digitaltwin.aas4j.v3.model.Range;
import org.eclipse.digitaltwin.aas4j.v3.model.Reference;
import org.eclipse.digitaltwin.aas4j.v3.model.ReferenceElement;
import org.eclipse.digitaltwin.aas4j.v3.model.RelationshipElement;
import org.eclipse.digitaltwin.aas4j.v3.model.SpecificAssetId;
import org.eclipse.digitaltwin.aas4j.v3.model.SubmodelElement;
import org.eclipse.digitaltwin.aas4j.v3.model.SubmodelElementCollection;
import org.eclipse.digitaltwin.aas4j.v3.model.SubmodelElementList;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultLangStringTextType;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultSpecificAssetId;
import org.eclipse.slm.aas.clients.core.http.AasJson;

import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Set;

/**
 * Writes the values of a ValueOnly tree into aas4j elements <b>in place</b>. {@link ValueOnlyMapper} only
 * hands it deep copies. Members missing from the tree leave the element unchanged; JSON {@code null} clears a
 * value.
 */
final class ValueOnlyApplier {

    private static final Set<String> NORMAL_SPECIFIC_ASSET_ID_KEYS =
            Set.of("name", "value", "externalSubjectId", "semanticId", "supplementalSemanticIds");

    /** Applies an object keyed by idShort to {@code elements}. */
    void elements(List<? extends SubmodelElement> elements, ValueNode node, IdShortPath path) {
        var object = object(node, path, "an object keyed by idShort");
        for (var member : object.members().entrySet()) {
            var childPath = path.key(member.getKey());
            var child = elements == null ? null : elements.stream()
                    .filter(e -> e != null && member.getKey().equals(e.getIdShort()))
                    .findFirst().orElse(null);
            if (child == null) {
                throw new ValueOnlyMappingException(childPath.toString(),
                        "no submodel element with idShort '" + member.getKey() + "' in the reference");
            }
            apply(child, member.getValue(), childPath);
        }
    }

    void apply(SubmodelElement element, ValueNode node, IdShortPath path) {
        if (!ValueOnlySerializer.hasValueOnlyForm(element)) {
            throw new ValueOnlyMappingException(path.toString(),
                    "a " + ValueOnlySerializer.typeName(element) + " has no ValueOnly form");
        }
        switch (element) {
            case Property property -> property.setValue(
                    XsdValues.fromJson(node, property.getValueType(), path, "Property value"));
            case MultiLanguageProperty mlp -> mlp.setValue(multiLanguage(node, path));
            case Range range -> range(range, node, path);
            case File file -> {
                var object = nullableObject(node, path, "an object with contentType and value");
                if (object == null) {
                    file.setValue(null);
                    return;
                }
                checkKeys(object, path, Set.of("contentType", "value"));
                if (object.has("contentType")) {
                    file.setContentType(text(object.get("contentType"), path, "contentType"));
                }
                if (object.has("value")) {
                    file.setValue(text(object.get("value"), path, "value"));
                }
            }
            case Blob blob -> {
                var object = nullableObject(node, path, "an object with contentType and value");
                if (object == null) {
                    blob.setValue(null);
                    return;
                }
                checkKeys(object, path, Set.of("contentType", "value"));
                if (object.has("contentType")) {
                    blob.setContentType(text(object.get("contentType"), path, "contentType"));
                }
                if (object.has("value")) {
                    blob.setValue(base64(object.get("value"), path));
                }
            }
            case ReferenceElement reference -> reference.setValue(
                    node.isNull() ? null : reference(node, path, "the value"));
            case AnnotatedRelationshipElement annotated -> {
                var object = object(node, path, "an object with first, second and annotations");
                checkKeys(object, path, Set.of("first", "second", "annotations", "annotation"));
                firstAndSecond(annotated, object, path);
                if (object.has("annotations") && object.has("annotation")) {
                    throw new ValueOnlyMappingException(path.toString(),
                            "both 'annotations' and 'annotation' are present");
                }
                // "annotation" is the pre-V3.0.2 key that BaSyx milestone-15 still sends
                var annotations = object.has("annotations") ? object.get("annotations")
                        : object.find("annotation").orElse(null);
                if (annotations != null) {
                    elements(annotated.getAnnotations(), mergedObject(annotations, path, "annotations"), path);
                }
            }
            case RelationshipElement relationship -> {
                var object = object(node, path, "an object with first and second");
                checkKeys(object, path, Set.of("first", "second"));
                firstAndSecond(relationship, object, path);
            }
            case Entity entity -> entity(entity, node, path);
            case BasicEventElement event -> {
                var object = object(node, path, "an object with observed");
                checkKeys(object, path, Set.of("observed"));
                if (object.has("observed")) {
                    event.setObserved(nullableReference(object.get("observed"), path, "observed"));
                }
            }
            case SubmodelElementCollection collection -> elements(collection.getValue(), node, path);
            case SubmodelElementList list -> list(list, node, path);
            default -> throw new ValueOnlyMappingException(path.toString(),
                    "unsupported submodel element type " + element.getClass().getName());
        }
    }

    private void list(SubmodelElementList list, ValueNode node, IdShortPath path) {
        if (!(node instanceof ValueNode.ListValue items)) {
            throw expected(path, "a list", node);
        }
        var existing = list.getValue() == null ? 0 : list.getValue().size();
        if (items.items().size() > existing) {
            throw new ValueOnlyMappingException(path.index(existing).toString(),
                    "the reference list has only " + existing + " element(s); ValueOnly cannot add elements");
        }
        for (var i = 0; i < items.items().size(); i++) {
            apply(list.getValue().get(i), items.items().get(i), path.index(i));
        }
    }

    private static List<LangStringTextType> multiLanguage(ValueNode node, IdShortPath path) {
        var texts = new ArrayList<LangStringTextType>();
        if (node.isNull()) {
            return texts;
        }
        // Part 1: a list of one-member objects; V3.0 OpenAPI also allows one object with all languages
        var parts = node instanceof ValueNode.ObjectValue object ? List.<ValueNode>of(object)
                : node instanceof ValueNode.ListValue list ? list.items() : null;
        if (parts == null) {
            throw expected(path, "a list of {\"<language>\": \"<text>\"} objects", node);
        }
        for (var part : parts) {
            if (!(part instanceof ValueNode.ObjectValue languages)) {
                throw expected(path, "a {\"<language>\": \"<text>\"} object", part);
            }
            for (var entry : languages.members().entrySet()) {
                texts.add(new DefaultLangStringTextType.Builder()
                        .language(entry.getKey())
                        .text(text(entry.getValue(), path, "text of language '" + entry.getKey() + "'"))
                        .build());
            }
        }
        return texts;
    }

    private static void range(Range range, ValueNode node, IdShortPath path) {
        var object = nullableObject(node, path, "an object with min and max");
        if (object == null) {
            range.setMin(null);
            range.setMax(null);
            return;
        }
        checkKeys(object, path, Set.of("min", "max"));
        if (object.has("min")) {
            range.setMin(XsdValues.fromJson(object.get("min"), range.getValueType(), path, "Range min"));
        }
        if (object.has("max")) {
            range.setMax(XsdValues.fromJson(object.get("max"), range.getValueType(), path, "Range max"));
        }
    }

    private static void firstAndSecond(RelationshipElement relationship, ValueNode.ObjectValue object,
                                       IdShortPath path) {
        if (object.has("first")) {
            relationship.setFirst(nullableReference(object.get("first"), path, "first"));
        }
        if (object.has("second")) {
            relationship.setSecond(nullableReference(object.get("second"), path, "second"));
        }
    }

    private void entity(Entity entity, ValueNode node, IdShortPath path) {
        var object = object(node, path, "an object with statements, entityType, globalAssetId and specificAssetIds");
        checkKeys(object, path, Set.of("statements", "entityType", "globalAssetId", "specificAssetIds"));
        if (object.has("statements")) {
            elements(entity.getStatements(), mergedObject(object.get("statements"), path, "statements"), path);
        }
        if (object.has("entityType")) {
            var text = text(object.get("entityType"), path, "entityType");
            entity.setEntityType(text == null ? null : entityType(text, path));
        }
        if (object.has("globalAssetId")) {
            entity.setGlobalAssetId(text(object.get("globalAssetId"), path, "globalAssetId"));
        }
        if (object.has("specificAssetIds")) {
            var ids = new ArrayList<SpecificAssetId>();
            var value = object.get("specificAssetIds");
            if (!value.isNull()) {
                if (!(value instanceof ValueNode.ListValue list)) {
                    throw expected(path, "specificAssetIds as a list", value);
                }
                for (var item : list.items()) {
                    ids.add(specificAssetId(item, path));
                }
            }
            entity.setSpecificAssetIds(ids);
        }
    }

    private static EntityType entityType(String text, IdShortPath path) {
        try {
            return AasJson.mapper().convertValue(text, EntityType.class);
        } catch (IllegalArgumentException e) {
            throw new ValueOnlyMappingException(path.toString(), "unknown entityType '" + text + "'", e);
        }
    }

    /**
     * Accepts both {@code {"name":"serial","value":"sn-1"}} (format "Normal", IDTA-01001 text) and
     * {@code {"serial":"sn-1"}} (the OpenAPI description and BaSyx), the latter optionally with
     * {@code externalSubjectId}.
     */
    private static SpecificAssetId specificAssetId(ValueNode node, IdShortPath path) {
        if (!(node instanceof ValueNode.ObjectValue object)) {
            throw expected(path, "a specific asset id object", node);
        }
        var keys = object.members().keySet();
        if (keys.contains("name") && keys.contains("value") && NORMAL_SPECIFIC_ASSET_ID_KEYS.containsAll(keys)) {
            try {
                return AasJson.mapper().readValue(object.toJson(), SpecificAssetId.class);
            } catch (JsonProcessingException e) {
                throw new ValueOnlyMappingException(path.toString(),
                        "invalid specific asset id " + object.toJson(), e);
            }
        }
        var names = keys.stream().filter(k -> !k.equals("externalSubjectId")).toList();
        if (names.size() != 1) {
            throw new ValueOnlyMappingException(path.toString(), "a specific asset id needs exactly one"
                    + " {\"<name>\": \"<value>\"} member, found " + object.toJson());
        }
        var name = names.get(0);
        var builder = new DefaultSpecificAssetId.Builder()
                .name(name)
                .value(text(object.get(name), path, "specific asset id '" + name + "'"));
        if (object.has("externalSubjectId")) {
            builder.externalSubjectId(nullableReference(object.get("externalSubjectId"), path, "externalSubjectId"));
        }
        return builder.build();
    }

    /**
     * {@code statements} and {@code annotations} are one object since V3.1 and a list of one-member objects in
     * V3.0 (and in BaSyx milestone-15); both are accepted and merged into one object.
     */
    private static ValueNode.ObjectValue mergedObject(ValueNode node, IdShortPath path, String what) {
        if (node instanceof ValueNode.ObjectValue object) {
            return object;
        }
        if (!(node instanceof ValueNode.ListValue list)) {
            throw expected(path, what + " as an object or a list of objects", node);
        }
        var merged = new LinkedHashMap<String, ValueNode>();
        for (var item : list.items()) {
            if (!(item instanceof ValueNode.ObjectValue object)) {
                throw expected(path, what + " as a list of objects", item);
            }
            for (var member : object.members().entrySet()) {
                if (merged.put(member.getKey(), member.getValue()) != null) {
                    throw new ValueOnlyMappingException(path.key(member.getKey()).toString(),
                            "duplicate idShort '" + member.getKey() + "' in " + what);
                }
            }
        }
        return new ValueNode.ObjectValue(merged);
    }

    private static Reference nullableReference(ValueNode node, IdShortPath path, String what) {
        return node.isNull() ? null : reference(node, path, what);
    }

    /** A Reference in format "Normal": an object with {@code type} and {@code keys}. */
    private static Reference reference(ValueNode node, IdShortPath path, String what) {
        if (!(node instanceof ValueNode.ObjectValue object)
                || !(object.members().get("type") instanceof ValueNode.TextValue)
                || !(object.members().get("keys") instanceof ValueNode.ListValue)) {
            throw expected(path, what + " as a Reference with type and keys", node);
        }
        try {
            return AasJson.mapper().readValue(object.toJson(), Reference.class);
        } catch (JsonProcessingException e) {
            throw new ValueOnlyMappingException(path.toString(), what + " is not a valid Reference: "
                    + e.getOriginalMessage(), e);
        }
    }

    private static byte[] base64(ValueNode node, IdShortPath path) {
        var text = text(node, path, "value");
        if (text == null) {
            return null;
        }
        try {
            return Base64.getDecoder().decode(text);
        } catch (IllegalArgumentException e) {
            throw new ValueOnlyMappingException(path.toString(), "Blob value is not valid Base64", e);
        }
    }

    private static String text(ValueNode node, IdShortPath path, String what) {
        return switch (node) {
            case ValueNode.TextValue text -> text.value();
            case ValueNode.NullValue ignored -> null;
            default -> throw expected(path, what + " as a string", node);
        };
    }

    private static ValueNode.ObjectValue object(ValueNode node, IdShortPath path, String expected) {
        if (node instanceof ValueNode.ObjectValue object) {
            return object;
        }
        throw expected(path, expected, node);
    }

    private static ValueNode.ObjectValue nullableObject(ValueNode node, IdShortPath path, String expected) {
        return node.isNull() ? null : object(node, path, expected);
    }

    private static void checkKeys(ValueNode.ObjectValue object, IdShortPath path, Set<String> allowed) {
        for (var key : object.members().keySet()) {
            if (!allowed.contains(key)) {
                throw new ValueOnlyMappingException(path.toString(), "unexpected member '" + key
                        + "' (allowed: " + allowed.stream().sorted().toList() + ")");
            }
        }
    }

    private static ValueOnlyMappingException expected(IdShortPath path, String expected, ValueNode found) {
        var json = found.toJson();
        return new ValueOnlyMappingException(path.toString(), "expected " + expected + ", found "
                + (json.length() <= 80 ? json : json.substring(0, 77) + "..."));
    }
}
```

- [ ] **Step 4: Replace `ValueOnlyMapper` with the complete version**

```java
package org.eclipse.slm.aas.clients.core.valueonly;

import com.fasterxml.jackson.core.JsonProcessingException;
import org.eclipse.digitaltwin.aas4j.v3.model.Submodel;
import org.eclipse.digitaltwin.aas4j.v3.model.SubmodelElement;
import org.eclipse.slm.aas.clients.core.http.AasJson;
import org.eclipse.slm.aas.clients.core.version.ApiVersion;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Converts between aas4j submodels/elements and ValueOnly payloads (IDTA-01001 "Format Value").
 *
 * <p><b>Writing</b> ({@code toValueOnly}): Property and Range values get the JSON type of their
 * {@code valueType} ({@code xs:int} → number, {@code xs:boolean} → boolean, {@code xs:dateTime} → string).
 * Operations and Capabilities are left out, as are elements without a value inside objects. Inside lists
 * every item is written ({@code null} for a Property without value) so that indices stay stable.
 *
 * <p><b>Reading</b> ({@code applyValues}): the ValueOnly JSON alone is ambiguous, so values are merged onto a
 * <b>copy</b> of a reference model that has the full element structure (from a normal GET or a template;
 * {@code $metadata} is not enough for submodels, collections and lists because it leaves out their
 * children). The reference is never modified. Elements missing from the payload keep their reference value;
 * JSON {@code null} clears a value. Unknown idShorts, JSON types that do not fit, invalid values and lists
 * longer than the reference throw {@link ValueOnlyMappingException} with the idShort path.
 *
 * <p><b>Versions:</b> V3.0 writes Entity {@code statements} and AnnotatedRelationshipElement
 * {@code annotations} as lists of one-member objects, V3.1 and later as one object.
 * {@link #withLegacyAnnotationKey(boolean)} writes the key {@code annotation} instead. Reading accepts both
 * forms on every version, plus BaSyx's legacy {@code annotation} key and Property values sent as strings.
 *
 * <p>Instances are immutable and thread-safe.
 */
public final class ValueOnlyMapper {

    private final ApiVersion apiVersion;
    private final boolean propertyValuesAsStrings;
    private final boolean legacyAnnotationKey;
    private final ValueOnlySerializer serializer;
    private final ValueOnlyApplier applier = new ValueOnlyApplier();

    private ValueOnlyMapper(ApiVersion apiVersion, boolean propertyValuesAsStrings, boolean legacyAnnotationKey) {
        this.apiVersion = Objects.requireNonNull(apiVersion, "apiVersion");
        this.propertyValuesAsStrings = propertyValuesAsStrings;
        this.legacyAnnotationKey = legacyAnnotationKey;
        this.serializer = new ValueOnlySerializer(apiVersion, propertyValuesAsStrings, legacyAnnotationKey);
    }

    /** Mapper for {@link ApiVersion#latest()} with typed property values and the key {@code annotations}. */
    public static ValueOnlyMapper create() {
        return forVersion(ApiVersion.latest());
    }

    /**
     * Mapper that writes the ValueOnly form of {@code apiVersion}, with typed property values and the key
     * {@code annotations}.
     */
    public static ValueOnlyMapper forVersion(ApiVersion apiVersion) {
        return new ValueOnlyMapper(apiVersion, false, false);
    }

    /**
     * Copy of this mapper that writes Property values as JSON strings ({@code "5000"} instead of
     * {@code 5000}). The spec requires typed values; use this only for servers that reject them, such as
     * BaSyx 2.0.0-milestone-15, whose {@code PATCH …/$value} answers 500 to a JSON number or boolean.
     */
    public ValueOnlyMapper withPropertyValuesAsStrings(boolean propertyValuesAsStrings) {
        return new ValueOnlyMapper(apiVersion, propertyValuesAsStrings, legacyAnnotationKey);
    }

    /**
     * Copy of this mapper that writes the annotations of an AnnotatedRelationshipElement under the key
     * {@code annotation} (before V3.0.2) instead of {@code annotations}; their shape still follows the API
     * version. The spec requires {@code annotations}; use this only for servers that need the old key, such as
     * BaSyx 2.0.0-milestone-15, whose {@code PATCH …/$value} answers 500 to {@code annotations}. Reading
     * accepts both keys whatever this option says.
     */
    public ValueOnlyMapper withLegacyAnnotationKey(boolean legacyAnnotationKey) {
        return new ValueOnlyMapper(apiVersion, propertyValuesAsStrings, legacyAnnotationKey);
    }

    public ApiVersion apiVersion() {
        return apiVersion;
    }

    public boolean propertyValuesAsStrings() {
        return propertyValuesAsStrings;
    }

    public boolean legacyAnnotationKey() {
        return legacyAnnotationKey;
    }

    /**
     * ValueOnly of a submodel: an object keyed by the idShorts of its elements (body of
     * {@code GET/PATCH /submodels/{id}/$value}).
     *
     * @throws ValueOnlyMappingException if an element cannot be written (see class description)
     */
    public ValueOnly toValueOnly(Submodel submodel) {
        Objects.requireNonNull(submodel, "submodel");
        return ValueOnly.of(serializer.elements(submodel.getSubmodelElements(), IdShortPath.root()));
    }

    /**
     * ValueOnly of one element: its bare value without idShort, e.g. {@code 5000} for a Property (body of
     * {@code GET/PATCH …/submodel-elements/{idShortPath}/$value}). A Property without value gives
     * {@code null}.
     *
     * @throws ValueOnlyMappingException for Operations, Capabilities and invalid values
     */
    public ValueOnly toValueOnly(SubmodelElement element) {
        Objects.requireNonNull(element, "element");
        return ValueOnly.of(serializer.value(element, IdShortPath.root()));
    }

    /**
     * ValueOnly of several elements as one object keyed by idShort, as used for operation arguments
     * ({@code inputArguments} of {@code …/invoke/$value}).
     *
     * @throws ValueOnlyMappingException if an element cannot be written (see class description)
     */
    public ValueOnly toValueOnly(List<? extends SubmodelElement> elements) {
        Objects.requireNonNull(elements, "elements");
        return ValueOnly.of(serializer.elements(elements, IdShortPath.root()));
    }

    /**
     * Copy of {@code reference} with the values of {@code values} (an object keyed by idShort).
     *
     * @throws ValueOnlyMappingException if the payload does not fit the reference
     */
    public Submodel applyValues(Submodel reference, ValueOnly values) {
        Objects.requireNonNull(reference, "reference");
        Objects.requireNonNull(values, "values");
        var copy = copy(reference, Submodel.class);
        if (copy.getSubmodelElements() == null) {
            copy.setSubmodelElements(new ArrayList<>());
        }
        applier.elements(copy.getSubmodelElements(), values.root(), IdShortPath.root());
        return copy;
    }

    /**
     * Copy of {@code reference} with the value of {@code values} (the bare value of this element). The copy is
     * an aas4j default implementation ({@code Default…}) of the same element type.
     *
     * @throws ValueOnlyMappingException if the payload does not fit the reference
     */
    @SuppressWarnings("unchecked")
    public <T extends SubmodelElement> T applyValues(T reference, ValueOnly values) {
        Objects.requireNonNull(reference, "reference");
        Objects.requireNonNull(values, "values");
        var copy = copy(reference, SubmodelElement.class);
        applier.apply(copy, values.root(), IdShortPath.root());
        return (T) copy;
    }

    /**
     * Copies of {@code reference} with the values of {@code values} (an object keyed by idShort), e.g. the
     * {@code outputArguments} of an operation result.
     *
     * @throws ValueOnlyMappingException if the payload does not fit the reference
     */
    public List<SubmodelElement> applyValues(List<? extends SubmodelElement> reference, ValueOnly values) {
        Objects.requireNonNull(reference, "reference");
        Objects.requireNonNull(values, "values");
        var copies = new ArrayList<SubmodelElement>();
        for (var element : reference) {
            copies.add(copy(Objects.requireNonNull(element, "reference element"), SubmodelElement.class));
        }
        applier.elements(copies, values.root(), IdShortPath.root());
        return copies;
    }

    /** Deep copy through the aas4j JSON mapping, so the result shares nothing with the source. */
    private static <T> T copy(Object source, Class<T> type) {
        var mapper = AasJson.mapper();
        try {
            return mapper.treeToValue(mapper.valueToTree(source), type);
        } catch (JsonProcessingException | IllegalArgumentException e) {
            throw new IllegalArgumentException("Cannot copy the reference model: " + e.getMessage(), e);
        }
    }
}
```

- [ ] **Step 5: Run the tests to verify they pass**

Run: `mvn -pl aas.clients.core -am test -Dtest='ValueOnlyMapperApplyTest,ValueOnlyMapperWriteTest' -Dsurefire.failIfNoSpecifiedTests=false -Dgpg.skip=true 2>&1 | grep -E 'Tests run:|FAIL|ERROR|BUILD' | tail -15`
Expected: 58 tests pass (`ValueOnlyMapperApplyTest` 42: 14 plain tests, 3 versions, 25 rejected payloads; `ValueOnlyMapperWriteTest` 16).

- [ ] **Step 6: Commit**

```bash
git add aas.clients.core/src/main/java/org/eclipse/slm/aas/clients/core/valueonly/ValueOnlyApplier.java \
        aas.clients.core/src/main/java/org/eclipse/slm/aas/clients/core/valueonly/ValueOnlyMapper.java \
        aas.clients.core/src/test/java/org/eclipse/slm/aas/clients/core/valueonly/ValueOnlyMapperApplyTest.java
git commit -m "feat(clients-core): Apply ValueOnly payloads onto copies of reference models"
```

---

### Task 6: Fixtures from the IDTA examples and from BaSyx

These are acceptance tests for Tasks 4 and 5 with payloads taken verbatim from the specification and from BaSyx milestone-15 (see "BaSyx facts"). They are expected to pass without code changes. If one fails, the mapper is wrong: fix the mapper (with a unit test in `ValueOnlyMapperWriteTest`/`ValueOnlyMapperApplyTest`), never the fixture.

**Files:**
- Create: `aas.clients.core/src/test/resources/valueonly/idta-01001-annex-example.json`
- Create: `aas.clients.core/src/test/resources/valueonly/basyx-m15-submodel.json`
- Create: `aas.clients.core/src/test/resources/valueonly/basyx-m15-value.json`
- Test: `aas.clients.core/src/test/java/org/eclipse/slm/aas/clients/core/valueonly/ValueOnlyFixturesTest.java`

- [ ] **Step 1: Add the IDTA-01001 annex example**

`src/test/resources/valueonly/idta-01001-annex-example.json` — verbatim from IDTA-01001 V3.1/V3.2 annex "ValueOnly-Serialization Example" (note the curly apostrophe in `That’s a string`, and the V3.0 array form of `annotations` that the annex still uses):

```json
{
  "MyPropertyIdShortNumber": 5000,
  "MyPropertyIdShortString": "MyTestStringValue",
  "MyPropertyIdShortBoolean": true,
  "MyMultiLanguageProperty": [
    {
      "de": "Das ist ein deutscher Bezeichner"
    },
    {
      "en": "That's an English label"
    }
  ],
  "MyRange": {
    "min": 3,
    "max": 15
  },
  "MyFile": {
    "contentType": "application/pdf",
    "value": "SafetyInstructions.pdf"
  },
  "MyBlob": {
    "contentType": "application/octet-stream",
    "value": "VGhpcyBpcyBteSBibG9i"
  },
  "MyEntity": {
    "statements": {
      "MaxRotationSpeed": 5000
    },
    "entityType": "SelfManagedEntity",
    "globalAssetId": "http://customer.com/demo/asset/1/1/MySubAsset"
  },
  "MyReference": {
    "type": "ModelReference",
    "keys": [
      {
        "type": "Submodel",
        "value": "http://customer.com/demo/aas/1/1/1234859590"
      },
      {
        "type": "Property",
        "value": "MaxRotationSpeed"
      }
    ]
  },
  "MyBasicEvent": {
    "observed": {
      "type": "ModelReference",
      "keys": [
        {
          "type": "Submodel",
          "value": "http://customer.com/demo/aas/1/1/1234859590"
        },
        {
          "type": "Property",
          "value": "CurrentValue"
        }
      ]
    }
  },
  "MyRelationship": {
    "first": {
      "type": "ModelReference",
      "keys": [
        {
          "type": "Submodel",
          "value": "http://customer.com/demo/aas/1/1/1234859590"
        },
        {
          "type": "Property",
          "value": "PlusPole"
        }
      ]
    },
    "second": {
      "type": "ModelReference",
      "keys": [
        {
          "type": "Submodel",
          "value": "http://customer.com/demo/aas/1/0/1234859123490"
        },
        {
          "type": "Property",
          "value": "MinusPole"
        }
      ]
    }
  },
  "MyAnnotatedRelationship": {
    "first": {
      "type": "ModelReference",
      "keys": [
        {
          "type": "Submodel",
          "value": "http://customer.com/demo/aas/1/1/1234859590"
        },
        {
          "type": "Property",
          "value": "PlusPole"
        }
      ]
    },
    "second": {
      "type": "ModelReference",
      "keys": [
        {
          "type": "Submodel",
          "value": "http://customer.com/demo/aas/1/0/1234859123490"
        },
        {
          "type": "Property",
          "value": "MinusPole"
        }
      ]
    },
    "annotations": [
      {
        "AppliedRule": "TechnicalCurrentFlowDirection"
      }
    ]
  },
  "MySubmodelElementIntegerPropertyList": [
    1,
    2,
    30,
    50
  ],
  "MySubmodelElementFileList": [
    {
      "contentType": "application/pdf",
      "value": "https://myDomain/MyFirstFile.pdf"
    },
    {
      "contentType": "application/pdf",
      "value": "https://myDomain/MySecondFile.pdf"
    }
  ],
  "MySubmodelElementCollection":
  {
    "myStringElement": "That’s a string",
    "myIntegerElement": 5,
    "myBooleanElement": true
  }
}
```

- [ ] **Step 2: Add the BaSyx reference submodel and its recorded `$value`**

`src/test/resources/valueonly/basyx-m15-submodel.json` (posted to BaSyx with `POST /submodels`):

```json
{
  "modelType": "Submodel",
  "id": "urn:x:sm:ok",
  "idShort": "AllTypes",
  "submodelElements": [
    {"modelType": "Property", "idShort": "PString", "valueType": "xs:string", "value": "hello"},
    {"modelType": "Property", "idShort": "PInt", "valueType": "xs:int", "value": "5000"},
    {"modelType": "Property", "idShort": "PLong", "valueType": "xs:long", "value": "9007199254740993"},
    {"modelType": "Property", "idShort": "PInteger", "valueType": "xs:integer", "value": "126789675432332938792837429837429837429"},
    {"modelType": "Property", "idShort": "PDecimal", "valueType": "xs:decimal", "value": "100000.00"},
    {"modelType": "Property", "idShort": "PDouble", "valueType": "xs:double", "value": "234.567e8"},
    {"modelType": "Property", "idShort": "PFloat", "valueType": "xs:float", "value": "1.5"},
    {"modelType": "Property", "idShort": "PBool", "valueType": "xs:boolean", "value": "true"},
    {"modelType": "Property", "idShort": "PBool1", "valueType": "xs:boolean", "value": "1"},
    {"modelType": "Property", "idShort": "PDateTime", "valueType": "xs:dateTime", "value": "2000-01-01T14:23:00.66372+14:00"},
    {"modelType": "Property", "idShort": "PDate", "valueType": "xs:date", "value": "2000-01-01"},
    {"modelType": "Property", "idShort": "PDuration", "valueType": "xs:duration", "value": "P30D"},
    {"modelType": "Property", "idShort": "PUByte", "valueType": "xs:unsignedByte", "value": "255"},
    {"modelType": "Property", "idShort": "PAnyUri", "valueType": "xs:anyURI", "value": "urn:example:1"},
    {"modelType": "Property", "idShort": "PBase64", "valueType": "xs:base64Binary", "value": "SGVsbG8="},
    {"modelType": "Property", "idShort": "PNull", "valueType": "xs:int"},
    {"modelType": "Property", "idShort": "PEmptyString", "valueType": "xs:string", "value": ""},
    {"modelType": "MultiLanguageProperty", "idShort": "Mlp", "value": [{"language": "de", "text": "Hallo"}, {"language": "en", "text": "Hello"}]},
    {"modelType": "MultiLanguageProperty", "idShort": "MlpEmpty"},
    {"modelType": "Range", "idShort": "RangeInt", "valueType": "xs:int", "min": "3", "max": "15"},
    {"modelType": "File", "idShort": "Doc", "contentType": "application/pdf", "value": "/aasx/doc.pdf"},
    {"modelType": "File", "idShort": "DocEmpty", "contentType": "application/pdf"},
    {"modelType": "Blob", "idShort": "Lib", "contentType": "application/octet-stream", "value": "VGhpcyBpcyBteSBibG9i"},
    {"modelType": "ReferenceElement", "idShort": "Ref", "value": {"type": "ExternalReference", "keys": [{"type": "GlobalReference", "value": "0173-1#02-BAA120#008"}]}},
    {"modelType": "ReferenceElement", "idShort": "RefSem", "value": {"type": "ModelReference", "referredSemanticId": {"type": "ExternalReference", "keys": [{"type": "GlobalReference", "value": "urn:sem:1"}]}, "keys": [{"type": "Submodel", "value": "urn:x:sm:all"}, {"type": "Property", "value": "PInt"}]}},
    {"modelType": "RelationshipElement", "idShort": "Rel", "first": {"type": "ModelReference", "keys": [{"type": "Submodel", "value": "urn:x:sm:all"}, {"type": "Property", "value": "PInt"}]}, "second": {"type": "ModelReference", "keys": [{"type": "Submodel", "value": "urn:x:sm:all"}, {"type": "Property", "value": "PString"}]}},
    {"modelType": "AnnotatedRelationshipElement", "idShort": "ARel", "first": {"type": "ModelReference", "keys": [{"type": "Submodel", "value": "urn:x:sm:all"}, {"type": "Property", "value": "PInt"}]}, "second": {"type": "ModelReference", "keys": [{"type": "Submodel", "value": "urn:x:sm:all"}, {"type": "Property", "value": "PString"}]}, "annotations": [{"modelType": "Property", "idShort": "AppliedRule", "valueType": "xs:string", "value": "TechnicalCurrentFlowDirection"}, {"modelType": "Property", "idShort": "Weight", "valueType": "xs:int", "value": "7"}]},
    {"modelType": "Entity", "idShort": "Ent", "entityType": "SelfManagedEntity", "globalAssetId": "urn:asset:sub:1", "specificAssetIds": [{"name": "serial", "value": "sn-1"}, {"name": "vendor", "value": "acme", "externalSubjectId": {"type": "ExternalReference", "keys": [{"type": "GlobalReference", "value": "urn:vendor"}]}}], "statements": [{"modelType": "Property", "idShort": "MaxRotationSpeed", "valueType": "xs:int", "value": "5000"}, {"modelType": "MultiLanguageProperty", "idShort": "Name", "value": [{"language": "en", "text": "Sub"}]}]},
    {"modelType": "Entity", "idShort": "EntCo", "entityType": "CoManagedEntity"},
    {"modelType": "BasicEventElement", "idShort": "Evt", "observed": {"type": "ModelReference", "keys": [{"type": "Submodel", "value": "urn:x:sm:all"}, {"type": "Property", "value": "PInt"}]}, "direction": "output", "state": "on"},
    {"modelType": "SubmodelElementCollection", "idShort": "Coll", "value": [{"modelType": "Property", "idShort": "Inner", "valueType": "xs:double", "value": "2.5"}, {"modelType": "SubmodelElementCollection", "idShort": "Nested", "value": [{"modelType": "Property", "idShort": "Deep", "valueType": "xs:boolean", "value": "false"}]}]},
    {"modelType": "SubmodelElementCollection", "idShort": "CollEmpty"},
    {"modelType": "SubmodelElementList", "idShort": "ListProps", "typeValueListElement": "Property", "valueTypeListElement": "xs:int", "value": [{"modelType": "Property", "valueType": "xs:int", "value": "1"}, {"modelType": "Property", "valueType": "xs:int", "value": "2"}]},
    {"modelType": "SubmodelElementList", "idShort": "ListColls", "typeValueListElement": "SubmodelElementCollection", "value": [{"modelType": "SubmodelElementCollection", "value": [{"modelType": "Property", "idShort": "System", "valueType": "xs:string", "value": "ECLASS"}]}, {"modelType": "SubmodelElementCollection", "value": [{"modelType": "Property", "idShort": "System", "valueType": "xs:string", "value": "IEC CDD"}]}]},
    {"modelType": "SubmodelElementList", "idShort": "ListEmpty", "typeValueListElement": "Property", "valueTypeListElement": "xs:string"}
  ]
}
```

`src/test/resources/valueonly/basyx-m15-value.json` (BaSyx's answer to `GET /submodels/dXJuOng6c206b2s/$value`, members in BaSyx's order):

```json
{
  "Evt": {"observed": {"type": "ModelReference", "keys": [{"type": "Submodel", "value": "urn:x:sm:all"}, {"type": "Property", "value": "PInt"}]}},
  "PInteger": "126789675432332938792837429837429837429",
  "RefSem": {"type": "ModelReference", "keys": [{"type": "Submodel", "value": "urn:x:sm:all"}, {"type": "Property", "value": "PInt"}]},
  "MlpEmpty": [],
  "PDuration": "P30D",
  "ARel": {"first": {"type": "ModelReference", "keys": [{"type": "Submodel", "value": "urn:x:sm:all"}, {"type": "Property", "value": "PInt"}]}, "second": {"type": "ModelReference", "keys": [{"type": "Submodel", "value": "urn:x:sm:all"}, {"type": "Property", "value": "PString"}]}, "annotation": [{"AppliedRule": "TechnicalCurrentFlowDirection"}, {"Weight": "7"}]},
  "ListColls": [{"System": "ECLASS"}, {"System": "IEC CDD"}],
  "DocEmpty": {"contentType": "application/pdf"},
  "Ent": {"statements": [{"MaxRotationSpeed": "5000"}, {"Name": [{"en": "Sub"}]}], "entityType": "SelfManagedEntity", "globalAssetId": "urn:asset:sub:1", "specificAssetIds": [{"serial": "sn-1"}, {"vendor": "acme", "externalSubjectId": {"type": "ExternalReference", "keys": [{"type": "GlobalReference", "value": "urn:vendor"}]}}]},
  "PBool1": "1",
  "PDouble": "234.567e8",
  "Mlp": [{"de": "Hallo"}, {"en": "Hello"}],
  "PDateTime": "2000-01-01T14:23:00.66372+14:00",
  "CollEmpty": {},
  "EntCo": {"statements": [], "entityType": "CoManagedEntity", "specificAssetIds": []},
  "Doc": {"contentType": "application/pdf", "value": "/aasx/doc.pdf"},
  "PDate": "2000-01-01",
  "PInt": "5000",
  "PBool": "true",
  "PBase64": "SGVsbG8=",
  "PDecimal": "100000.00",
  "Lib": {"contentType": "application/octet-stream", "value": "This is my blob"},
  "ListEmpty": [],
  "PLong": "9007199254740993",
  "Coll": {"Nested": {"Deep": "false"}, "Inner": "2.5"},
  "PString": "hello",
  "Ref": {"type": "ExternalReference", "keys": [{"type": "GlobalReference", "value": "0173-1#02-BAA120#008"}]},
  "PAnyUri": "urn:example:1",
  "ListProps": ["1", "2"],
  "Rel": {"first": {"type": "ModelReference", "keys": [{"type": "Submodel", "value": "urn:x:sm:all"}, {"type": "Property", "value": "PInt"}]}, "second": {"type": "ModelReference", "keys": [{"type": "Submodel", "value": "urn:x:sm:all"}, {"type": "Property", "value": "PString"}]}},
  "PNull": null,
  "PEmptyString": "",
  "PFloat": "1.5",
  "PUByte": "255",
  "RangeInt": {"min": 3, "max": 15}
}
```

- [ ] **Step 3: Write the fixture tests**

```java
package org.eclipse.slm.aas.clients.core.valueonly;

import org.eclipse.digitaltwin.aas4j.v3.model.AasSubmodelElements;
import org.eclipse.digitaltwin.aas4j.v3.model.AnnotatedRelationshipElement;
import org.eclipse.digitaltwin.aas4j.v3.model.Blob;
import org.eclipse.digitaltwin.aas4j.v3.model.DataTypeDefXsd;
import org.eclipse.digitaltwin.aas4j.v3.model.Entity;
import org.eclipse.digitaltwin.aas4j.v3.model.EntityType;
import org.eclipse.digitaltwin.aas4j.v3.model.File;
import org.eclipse.digitaltwin.aas4j.v3.model.Property;
import org.eclipse.digitaltwin.aas4j.v3.model.ReferenceElement;
import org.eclipse.digitaltwin.aas4j.v3.model.Submodel;
import org.eclipse.digitaltwin.aas4j.v3.model.SubmodelElement;
import org.eclipse.digitaltwin.aas4j.v3.model.SubmodelElementCollection;
import org.eclipse.digitaltwin.aas4j.v3.model.SubmodelElementList;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultAnnotatedRelationshipElement;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultBasicEventElement;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultEntity;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultRelationshipElement;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultSubmodel;
import org.eclipse.slm.aas.clients.core.http.AasJson;
import org.eclipse.slm.aas.clients.core.version.ApiVersion;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.eclipse.slm.aas.clients.core.valueonly.TestElements.*;

/**
 * Payloads taken verbatim from IDTA-01001/IDTA-01002 and from BaSyx 2.0.0-milestone-15
 * ({@code src/test/resources/valueonly/}).
 */
class ValueOnlyFixturesTest {

    private final ValueOnlyMapper mapper = ValueOnlyMapper.create();

    private static SubmodelElement element(Submodel submodel, String idShort) {
        return submodel.getSubmodelElements().stream()
                .filter(e -> idShort.equals(e.getIdShort()))
                .findFirst().orElseThrow();
    }

    /** Template (no values) for the example of IDTA-01001 V3.1/V3.2 annex "ValueOnly-Serialization Example". */
    private static Submodel annexTemplate() {
        return new DefaultSubmodel.Builder()
                .id("urn:x:sm:annex")
                .submodelElements(List.of(
                        property("MyPropertyIdShortNumber", DataTypeDefXsd.INT, null),
                        property("MyPropertyIdShortString", DataTypeDefXsd.STRING, null),
                        property("MyPropertyIdShortBoolean", DataTypeDefXsd.BOOLEAN, null),
                        mlp("MyMultiLanguageProperty"),
                        range("MyRange", DataTypeDefXsd.INT, null, null),
                        file("MyFile", null, null),
                        blob("MyBlob", null, null),
                        new DefaultEntity.Builder().idShort("MyEntity")
                                .statements(property("MaxRotationSpeed", DataTypeDefXsd.INT, null)).build(),
                        referenceElement("MyReference", null),
                        new DefaultBasicEventElement.Builder().idShort("MyBasicEvent").build(),
                        new DefaultRelationshipElement.Builder().idShort("MyRelationship").build(),
                        new DefaultAnnotatedRelationshipElement.Builder().idShort("MyAnnotatedRelationship")
                                .annotations(property("AppliedRule", DataTypeDefXsd.STRING, null)).build(),
                        list("MySubmodelElementIntegerPropertyList", AasSubmodelElements.PROPERTY,
                                property(null, DataTypeDefXsd.INT, null), property(null, DataTypeDefXsd.INT, null),
                                property(null, DataTypeDefXsd.INT, null), property(null, DataTypeDefXsd.INT, null)),
                        list("MySubmodelElementFileList", AasSubmodelElements.FILE,
                                file(null, null, null), file(null, null, null)),
                        collection("MySubmodelElementCollection",
                                property("myStringElement", DataTypeDefXsd.STRING, null),
                                property("myIntegerElement", DataTypeDefXsd.INT, null),
                                property("myBooleanElement", DataTypeDefXsd.BOOLEAN, null))))
                .build();
    }

    @Test
    void appliesTheAnnexExampleOfIdta01001() {
        var result = mapper.applyValues(annexTemplate(), ValueOnly.parse(resource("idta-01001-annex-example.json")));

        assertThat(((Property) element(result, "MyPropertyIdShortNumber")).getValue()).isEqualTo("5000");
        assertThat(((Property) element(result, "MyPropertyIdShortBoolean")).getValue()).isEqualTo("true");
        assertThat(element(result, "MyMultiLanguageProperty")).isEqualTo(mlp("MyMultiLanguageProperty",
                "de", "Das ist ein deutscher Bezeichner", "en", "That's an English label"));
        assertThat(element(result, "MyRange")).isEqualTo(range("MyRange", DataTypeDefXsd.INT, "3", "15"));
        assertThat(element(result, "MyFile")).isEqualTo(file("MyFile", "application/pdf", "SafetyInstructions.pdf"));
        assertThat(new String(((Blob) element(result, "MyBlob")).getValue(), StandardCharsets.UTF_8))
                .isEqualTo("This is my blob");
        var entity = (Entity) element(result, "MyEntity");
        assertThat(entity.getEntityType()).isEqualTo(EntityType.SELF_MANAGED_ENTITY);
        assertThat(entity.getGlobalAssetId()).isEqualTo("http://customer.com/demo/asset/1/1/MySubAsset");
        assertThat(((Property) entity.getStatements().get(0)).getValue()).isEqualTo("5000");
        assertThat(((ReferenceElement) element(result, "MyReference")).getValue())
                .isEqualTo(modelReference("http://customer.com/demo/aas/1/1/1234859590", "MaxRotationSpeed"));
        // the annex still uses the V3.0 list form for annotations
        assertThat(((Property) ((AnnotatedRelationshipElement) element(result, "MyAnnotatedRelationship"))
                .getAnnotations().get(0)).getValue()).isEqualTo("TechnicalCurrentFlowDirection");
        assertThat(((SubmodelElementList) element(result, "MySubmodelElementIntegerPropertyList")).getValue())
                .extracting(p -> ((Property) p).getValue()).containsExactly("1", "2", "30", "50");
        assertThat(((SubmodelElementList) element(result, "MySubmodelElementFileList")).getValue())
                .extracting(f -> ((File) f).getValue())
                .containsExactly("https://myDomain/MyFirstFile.pdf", "https://myDomain/MySecondFile.pdf");
        assertThat(((SubmodelElementCollection) element(result, "MySubmodelElementCollection")).getValue())
                .extracting(p -> ((Property) p).getValue()).containsExactly("That’s a string", "5", "true");
    }

    @Test
    void writesTheAnnexExampleBackInTheV3_1Form() {
        var example = ValueOnly.parse(resource("idta-01001-annex-example.json"));
        var result = mapper.applyValues(annexTemplate(), example);

        var written = mapper.toValueOnly(result);

        // identical except for annotations, which the V3.1+ schema defines as one object
        var expected = new LinkedHashMap<>(((ValueNode.ObjectValue) example.root()).members());
        var annotated = new LinkedHashMap<>(((ValueNode.ObjectValue) expected.get("MyAnnotatedRelationship")).members());
        annotated.put("annotations", ValueNode.parse("{\"AppliedRule\":\"TechnicalCurrentFlowDirection\"}"));
        expected.put("MyAnnotatedRelationship", ValueNode.object(annotated));
        assertThat(written.root()).isEqualTo(ValueNode.object(expected));
    }

    @Test
    void roundTripsTheSerializationModifierExampleOfIdta01002() {
        var template = new DefaultSubmodel.Builder().id("http://i40.customer.com/type/1/1/7A7104BDAB57E184")
                .idShort("TechnicalData")
                .submodelElements(collection("RotationSpeed", property("MaxRotationSpeed", DataTypeDefXsd.INT, "0")))
                .build();
        var submodelValue = ValueOnly.parse("{\"RotationSpeed\":{\"MaxRotationSpeed\":5000}}");

        var result = mapper.applyValues(template, submodelValue);

        assertThat(mapper.toValueOnly(result)).isEqualTo(submodelValue);
        assertThat(mapper.toValueOnly(element(result, "RotationSpeed")).toJson()).isEqualTo("{\"MaxRotationSpeed\":5000}");
        var property = ((SubmodelElementCollection) element(result, "RotationSpeed")).getValue().get(0);
        assertThat(mapper.toValueOnly(property).toJson()).isEqualTo("5000");
    }

    @Test
    void appliesTheIdta01001ExamplesOfSingleElements() {
        assertThat(mapper.applyValues(list("Authors", AasSubmodelElements.PROPERTY,
                        property(null, DataTypeDefXsd.STRING, null), property(null, DataTypeDefXsd.STRING, null),
                        property(null, DataTypeDefXsd.STRING, null)),
                ValueOnly.parse("[\"Martha\",\"Jonathan\",\"Clark\"]")).getValue())
                .extracting(p -> ((Property) p).getValue()).containsExactly("Martha", "Jonathan", "Clark");
        var listOfLists = list("ListOfLists", AasSubmodelElements.SUBMODEL_ELEMENT_LIST,
                list(null, AasSubmodelElements.PROPERTY, property(null, DataTypeDefXsd.STRING, "A")),
                list(null, AasSubmodelElements.PROPERTY),
                list(null, AasSubmodelElements.PROPERTY, property(null, DataTypeDefXsd.STRING, "B"),
                        property(null, DataTypeDefXsd.STRING, "C")));
        assertThat(mapper.toValueOnly(listOfLists).toJson()).isEqualTo("[[\"A\"],[],[\"B\",\"C\"]]");
        assertThat(mapper.toValueOnly(blob("Library", "application/octet-stream", "This is my blob")).toJson())
                .isEqualTo("{\"contentType\":\"application/octet-stream\",\"value\":\"VGhpcyBpcyBteSBibG9i\"}");
    }

    private static Submodel basyxReference() throws Exception {
        return AasJson.mapper().readValue(resource("basyx-m15-submodel.json"), Submodel.class);
    }

    @Test
    void basyxBlobValuesAreNotBase64() throws Exception {
        assertThatThrownBy(() -> mapper.applyValues(basyxReference(), ValueOnly.parse(resource("basyx-m15-value.json"))))
                .isInstanceOf(ValueOnlyMappingException.class)
                .hasMessage("At 'Lib': Blob value is not valid Base64");
    }

    @Test
    void appliesTheBasyxSubmodelValue() throws Exception {
        var basyx = (ValueNode.ObjectValue) ValueNode.parse(resource("basyx-m15-value.json"));
        var withoutBlob = new LinkedHashMap<>(basyx.members());
        withoutBlob.remove("Lib");
        var reference = basyxReference();

        var result = mapper.applyValues(reference, ValueOnly.of(ValueNode.object(withoutBlob)));

        // BaSyx drops referredSemanticId from references; everything else comes back unchanged
        var refSem = (ReferenceElement) element(result, "RefSem");
        assertThat(refSem.getValue().getReferredSemanticId()).isNull();
        assertThat(((ReferenceElement) element(reference, "RefSem")).getValue().getReferredSemanticId()).isNotNull();
        for (var expected : reference.getSubmodelElements()) {
            if (!List.of("RefSem").contains(expected.getIdShort())) {
                assertThat(element(result, expected.getIdShort())).as(expected.getIdShort()).isEqualTo(expected);
            }
        }
    }

    @Test
    void readsBasyxStringPropertyValuesAndLegacyForms() {
        var basyx = ValueOnly.parse(resource("basyx-m15-value.json"));

        assertThat(basyx.get("PInt").asInt()).isEqualTo(5000);
        assertThat(basyx.get("PBool").asBoolean()).isTrue();
        assertThat(basyx.get("ARel.annotation[1].Weight").asInt()).isEqualTo(7);
        assertThat(basyx.get("Ent.statements[0].MaxRotationSpeed").asInt()).isEqualTo(5000);
        assertThat(basyx.get("Ent.specificAssetIds[0].serial").asText()).isEqualTo("sn-1");
        assertThat(basyx.get("PNull").isNull()).isTrue();
    }

    @Test
    void writesWhatBasyxAcceptsForPatchWithStringPropertyValues() throws Exception {
        var basyxMapper = ValueOnlyMapper.forVersion(ApiVersion.V3_0).withPropertyValuesAsStrings(true);
        var reference = basyxReference();

        // BaSyx milestone-15 answers 204 to these element bodies (checked with curl)
        assertThat(basyxMapper.toValueOnly(element(reference, "PInt")).toJson()).isEqualTo("\"5000\"");
        assertThat(basyxMapper.toValueOnly(element(reference, "Coll")).toJson())
                .isEqualTo("{\"Inner\":\"2.5\",\"Nested\":{\"Deep\":\"false\"}}");
        assertThat(basyxMapper.toValueOnly(element(reference, "RangeInt")).toJson()).isEqualTo("{\"min\":3,\"max\":15}");
        var annotated = basyxMapper.withLegacyAnnotationKey(true).toValueOnly(element(reference, "ARel"));
        assertThat(annotated.get("annotation").toJson())
                .isEqualTo("[{\"AppliedRule\":\"TechnicalCurrentFlowDirection\"},{\"Weight\":\"7\"}]");
    }
}
```

- [ ] **Step 4: Run the tests**

Run: `mvn -pl aas.clients.core -am test -Dtest=ValueOnlyFixturesTest -Dsurefire.failIfNoSpecifiedTests=false -Dgpg.skip=true 2>&1 | grep -E 'Tests run:|FAIL|ERROR|BUILD' | tail -15`
Expected: 8 tests pass.

- [ ] **Step 5: Commit**

```bash
git add aas.clients.core/src/test/java/org/eclipse/slm/aas/clients/core/valueonly/ValueOnlyFixturesTest.java \
        aas.clients.core/src/test/resources/valueonly/idta-01001-annex-example.json \
        aas.clients.core/src/test/resources/valueonly/basyx-m15-submodel.json \
        aas.clients.core/src/test/resources/valueonly/basyx-m15-value.json
git commit -m "test(clients-core): Cover ValueOnly with IDTA examples and BaSyx payloads"
```

---

### Task 7: Feign encoder and decoder support for `ValueOnly`

**Files:**
- Modify: `aas.clients.core/src/main/java/org/eclipse/slm/aas/clients/core/http/AasDecoder.java`
- Modify: `aas.clients.core/src/main/java/org/eclipse/slm/aas/clients/core/http/AasJsonEncoder.java`
- Test: `aas.clients.core/src/test/java/org/eclipse/slm/aas/clients/core/http/ValueOnlyFeignTest.java`

- [ ] **Step 1: Write the failing test**

```java
package org.eclipse.slm.aas.clients.core.http;

import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import feign.Param;
import feign.RequestLine;
import org.eclipse.slm.aas.clients.core.error.BadRequestException;
import org.eclipse.slm.aas.clients.core.valueonly.ValueNode;
import org.eclipse.slm.aas.clients.core.valueonly.ValueOnly;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import java.math.BigDecimal;

import static com.github.tomakehurst.wiremock.client.WireMock.*;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** {@link AasDecoder} and {@link AasJsonEncoder} handle {@link ValueOnly} bodies (used by phase 4 clients). */
class ValueOnlyFeignTest {

    @RegisterExtension
    static WireMockExtension wm = WireMockExtension.newInstance().options(wireMockConfig().dynamicPort()).build();

    interface ValueApi {
        @RequestLine("GET /submodel/$value")
        ValueOnly getSubmodelValue();

        @RequestLine("GET /submodel/submodel-elements/{path}/$value")
        ValueOnly getElementValue(@Param("path") String idShortPath);

        // PATCH cannot be tested here: Feign's default client (HttpURLConnection) rejects that method
        @RequestLine("POST /submodel/submodel-elements/{path}/invoke/$value")
        ValueOnly invokeValueOnly(@Param("path") String idShortPath, ValueOnly request);
    }

    private ValueApi api() {
        return AasFeignClientFactory.create(ValueApi.class,
                new AasClientConfig(wm.baseUrl(), null, false, null, null, null, null));
    }

    @Test
    void decodesSubmodelValuesExactly() {
        wm.stubFor(get("/submodel/$value").willReturn(okJson("""
                {"PDecimal":100000.00,"PInteger":126789675432332938792837429837429837429,"Coll":{"Inner":"2.5"}}""")));

        var value = api().getSubmodelValue();

        assertThat(value.get("PDecimal").asDecimal()).isEqualTo(new BigDecimal("100000.00"));
        assertThat(value.get("PInteger").asText()).isEqualTo("126789675432332938792837429837429837429");
        assertThat(value.get("Coll.Inner").asDouble()).isEqualTo(2.5);
        wm.verify(getRequestedFor(urlEqualTo("/submodel/$value")).withHeader("Accept", equalTo("application/json")));
    }

    @Test
    void decodesBareElementValues() {
        wm.stubFor(get("/submodel/submodel-elements/MaxRotationSpeed/$value").willReturn(okJson("5000")));
        wm.stubFor(get("/submodel/submodel-elements/Empty/$value").willReturn(okJson("null")));

        assertThat(api().getElementValue("MaxRotationSpeed").root()).isEqualTo(ValueNode.number(5000));
        assertThat(api().getElementValue("Empty").root().isNull()).isTrue();
    }

    @Test
    void decodesAnEmptyBodyAsNull() {
        wm.stubFor(get("/submodel/$value").willReturn(aResponse().withStatus(200)));

        assertThat(api().getSubmodelValue()).isNull();
    }

    @Test
    void encodesValueOnlyBodiesExactly() {
        // request and result of the IDTA-01001 V3.2 example "Value-Only for Invoking of Operations"
        wm.stubFor(post(urlEqualTo("/submodel/submodel-elements/add/invoke/$value"))
                .willReturn(okJson("{\"outputArguments\":{\"out1\":5002}}")));

        var result = api().invokeValueOnly("add",
                ValueOnly.parse("{\"inputArguments\":{\"arg1\":5000,\"arg2\":2.50}}"));

        assertThat(result.get("outputArguments.out1").asInt()).isEqualTo(5002);
        wm.verify(postRequestedFor(urlEqualTo("/submodel/submodel-elements/add/invoke/$value"))
                .withHeader("Content-Type", containing("application/json"))
                .withRequestBody(equalTo("{\"inputArguments\":{\"arg1\":5000,\"arg2\":2.50}}")));
    }

    @Test
    void errorsStillGoThroughTheErrorDecoder() {
        wm.stubFor(get("/submodel/$value").willReturn(aResponse().withStatus(400)
                .withHeader("Content-Type", "application/json")
                .withBody("{\"messages\":[{\"code\":\"400\",\"messageType\":\"Error\",\"text\":\"no value\"}]}")));

        assertThatThrownBy(() -> api().getSubmodelValue()).isInstanceOf(BadRequestException.class)
                .hasMessageContaining("no value");
    }

    @Test
    void invalidJsonFailsWithTheParserMessage() {
        wm.stubFor(get("/submodel/$value").willReturn(okJson("{\"a\":1,\"a\":2}")));

        assertThatThrownBy(() -> api().getSubmodelValue())
                .hasRootCauseInstanceOf(IllegalArgumentException.class)
                .rootCause().hasMessageContaining("duplicate key 'a'");
    }
}
```

- [ ] **Step 2: Run the test to verify it fails**

Run: `mvn -pl aas.clients.core -am test -Dtest=ValueOnlyFeignTest -Dsurefire.failIfNoSpecifiedTests=false -Dgpg.skip=true 2>&1 | grep -E 'Tests run:|FAIL|ERROR|BUILD' | tail -15`
Expected: `Tests run: 6, Failures: 1, Errors: 3` — the decoder fails with "Cannot construct instance of `org.eclipse.slm.aas.clients.core.valueonly.ValueOnly` (no Creators, like default constructor, exist)" and the encoder with "No serializer found for class org.eclipse.slm.aas.clients.core.valueonly.ValueOnly". `errorsStillGoThroughTheErrorDecoder` and `decodesAnEmptyBodyAsNull` already pass.

- [ ] **Step 3: Decode `ValueOnly` in `AasDecoder`**

Replace the whole file with:

```java
package org.eclipse.slm.aas.clients.core.http;

import com.fasterxml.jackson.databind.ObjectMapper;
import feign.Response;
import feign.codec.Decoder;
import feign.jackson.JacksonDecoder;
import org.eclipse.slm.aas.clients.core.valueonly.ValueOnly;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Type;

/**
 * Default response decoder: {@code byte[]}, {@code String} and {@code InputStream} return types get the
 * raw body via Feign's {@link Decoder.Default}; {@link ValueOnly} is parsed with its own exact JSON codec
 * (an empty body gives {@code null}); every other type is read as JSON with the AAS mapper.
 *
 * <p>{@code InputStream} results are buffered in memory, because Feign closes the response after
 * decoding. Endpoints that must stream large payloads need their own decoder (see {@link FeignOptions}).
 *
 * <p><b>Internal:</b> used by client implementations; not part of the public API and may change without notice.
 */
public final class AasDecoder implements Decoder {

    private final Decoder raw = new Decoder.Default();
    private final Decoder json;

    public AasDecoder(ObjectMapper mapper) {
        this.json = new JacksonDecoder(mapper);
    }

    @Override
    public Object decode(Response response, Type type) throws IOException {
        if (type == byte[].class || type == String.class) {
            return raw.decode(response, type);
        }
        if (type == ValueOnly.class) {
            var text = (String) raw.decode(response, String.class);
            return text == null || text.isBlank() ? null : ValueOnly.parse(text);
        }
        if (type == InputStream.class) {
            var bytes = (byte[]) raw.decode(response, byte[].class);
            return new ByteArrayInputStream(bytes != null ? bytes : new byte[0]);
        }
        return json.decode(response, type);
    }
}
```

- [ ] **Step 4: Encode `ValueOnly` in `AasJsonEncoder`**

Replace the whole file with:

```java
package org.eclipse.slm.aas.clients.core.http;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import feign.RequestTemplate;
import feign.codec.EncodeException;
import feign.codec.Encoder;
import org.eclipse.slm.aas.clients.core.valueonly.ValueOnly;

import java.lang.reflect.Type;
import java.nio.charset.StandardCharsets;

/**
 * Serializes request bodies by their runtime type with the AAS mapper; {@link ValueOnly} bodies are written
 * with their own exact JSON codec ({@link ValueOnly#toJson()}).
 */
public class AasJsonEncoder implements Encoder {

    private final ObjectMapper mapper;

    public AasJsonEncoder(ObjectMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    public void encode(Object object, Type bodyType, RequestTemplate template) {
        if (object instanceof ValueOnly valueOnly) {
            template.body(valueOnly.toJson().getBytes(StandardCharsets.UTF_8), StandardCharsets.UTF_8);
        } else {
            try {
                template.body(mapper.writeValueAsBytes(object), StandardCharsets.UTF_8);
            } catch (JsonProcessingException e) {
                throw new EncodeException("Failed to serialize request body: " + e.getMessage(), e);
            }
        }
        if (!template.headers().containsKey("Content-Type")) {
            template.header("Content-Type", "application/json");
        }
    }
}
```

- [ ] **Step 5: Run the tests to verify they pass**

Run: `mvn -pl aas.clients.core -am test -Dtest='ValueOnlyFeignTest,AasFeignClientFactoryTest' -Dsurefire.failIfNoSpecifiedTests=false -Dgpg.skip=true 2>&1 | grep -E 'Tests run:|FAIL|ERROR|BUILD' | tail -15`
Expected: 19 tests pass (`ValueOnlyFeignTest` 6, `AasFeignClientFactoryTest` 13 unchanged).

- [ ] **Step 6: Commit**

```bash
git add aas.clients.core/src/main/java/org/eclipse/slm/aas/clients/core/http/AasDecoder.java \
        aas.clients.core/src/main/java/org/eclipse/slm/aas/clients/core/http/AasJsonEncoder.java \
        aas.clients.core/src/test/java/org/eclipse/slm/aas/clients/core/http/ValueOnlyFeignTest.java
git commit -m "feat(clients-core): Encode and decode ValueOnly bodies in Feign"
```

---

### Task 8: Update the spec and run the full build

**Files:**
- Modify: `docs/superpowers/specs/2026-12-03-aas-clients-redesign-design.md`

- [ ] **Step 1: Replace section 3.7**

Replace everything from the heading `### 3.7 ValueOnly` up to (not including) the heading `### 3.7a Query` with:

```markdown
### 3.7 ValueOnly

ValueOnly ("Format Value") is defined in IDTA-01002 Part 2 clause 11.4 for V3.0 and in IDTA-01001 Part 1 ("Format Value (Value-Only Serialization) in JSON") from V3.1 on. The JSON alone is ambiguous (for example `{"min":1,"max":2}` may be a `Range` or a collection of two properties). Core therefore provides two ways to handle it, in package `org.eclipse.slm.aas.clients.core.valueonly` (aas4j 2.0.2 has no ValueOnly support, so it is implemented in core):

1. **Generic (default):** `ValueOnly` is an immutable wrapper around a root `ValueNode` with `parse(String)`, `toJson()`, `root()`, and `get(String)`/`find(String)` by idShort path (`"a.b[0].c"`, `"[1]"` for a root list; purely structural navigation). `ValueNode` is a sealed tree of records: `ObjectValue` (keeps member order, equality ignores it), `ListValue`, `ScalarValue` (`TextValue`, `NumberValue` with an exact `BigDecimal`, `BooleanValue`) and `NullValue`, with `get(String)`, `get(int)`, `find`, `has`, `size`, `isObject()` …, `asText()`, `asInt()`, `asLong()`, `asBigInteger()`, `asDecimal()`, `asDouble()` and `asBoolean()`. The numeric and boolean accessors also parse text, because BaSyx sends every property value as a string. A package-private Jackson streaming codec keeps numbers exact and rejects duplicate keys. `ValueNode` and `ValueOnly` depend neither on Feign nor on aas4j. This always works.
2. **Typed:** `ValueOnlyMapper` (immutable; `create()` for the latest version, `forVersion(ApiVersion)`, `withPropertyValuesAsStrings(boolean)`, `withLegacyAnnotationKey(boolean)`):
   - `toValueOnly(Submodel)` gives the object keyed by idShort, `toValueOnly(SubmodelElement)` the **bare** value of one element (`5000`, not `{"idShort": 5000}`; spec and BaSyx agree), `toValueOnly(List<? extends SubmodelElement>)` one object keyed by idShort (operation arguments).
   - `applyValues(Submodel | T extends SubmodelElement | List<? extends SubmodelElement>, ValueOnly)` merges the values onto a **deep copy** of a reference model and never modifies the reference. The reference must have the full element structure: a normal GET or a template. `$metadata` is not enough for submodels, collections, lists, entities and annotated relationships, because format "Metadata" leaves out their children.
   - Errors: `ValueOnlyMappingException` with `getIdShortPath()` (e.g. `Coll.L[1]`; empty for the root) for unknown idShorts, unknown members of composite values, keys of Operations/Capabilities, JSON types that do not fit, invalid `xs:` values, invalid Base64 or references, and lists longer than the reference. Members missing from the payload keep their reference value; JSON `null` clears a value.

Rules (details and sources in the phase 3 plan):

- Property and Range values get the JSON type of their `valueType`: numeric `xs:` types → number, `xs:boolean` → boolean (`1`/`0` converted), everything else → string. `INF`/`NaN` cannot be written. JSON numbers are read back as exact integer digits (integer types), plain decimals (`xs:decimal`) or `BigDecimal.toString()` (`xs:double`/`xs:float`); JSON strings are accepted for every type but validated for numeric and boolean types.
- Inside objects, elements without a value, Operations and Capabilities are left out; collections and lists are always written (`{}`/`[]`). Inside lists every item is written (`null` for a Property without value) so that indices stay stable (V3.2 rule, applied to all versions). A list of Operations is left out.
- MultiLanguageProperty: `[{"de":"…"},{"en":"…"}]` (reading also accepts one object with several languages). File/Blob: `{"contentType","value"}`, Blob value Base64, missing parts left out. References in format "Normal". Entity `globalAssetId` is a string; `specificAssetIds` are written as `{"<name>":"<value>"}` plus `externalSubjectId` when set and read in that form or in format "Normal". This is a deliberate decision: it follows the OpenAPI schemas (`SpecificAssetIdValue`) and BaSyx, not the Part 1 text, which describes format "Normal" (BaSyx misreads that form on PATCH).
- **Versions:** V3.0 writes Entity `statements` and AnnotatedRelationshipElement `annotations` as lists of one-member objects; V3.1 and later as one object. Reading accepts both on every version, plus the legacy key `annotation`. The mapper gets the version as a parameter because the client knows its active `ApiVersion`; the payload cannot tell.
- `withPropertyValuesAsStrings(true)` writes `"5000"` instead of `5000`, for servers that reject typed values (BaSyx milestone-15).
- `withLegacyAnnotationKey(true)` writes AnnotatedRelationshipElement annotations under the pre-V3.0.2 key `annotation` instead of `annotations`, in the shape of the API version, for servers that need it (BaSyx milestone-15). Off by default; reading accepts both keys either way.
- Feign: `AasDecoder` decodes a `ValueOnly` return type, `AasJsonEncoder` writes `ValueOnly` bodies (see 3.9).

Covered element types: Property, MultiLanguageProperty, Range, File, Blob, ReferenceElement, RelationshipElement, AnnotatedRelationshipElement, Entity, SubmodelElementCollection, SubmodelElementList, BasicEventElement. Operation and Capability have no values in the ValueOnly format.

**BaSyx milestone-15 deviations (relevant for phase 4 tests):** `GET /submodels/{id}/$value` answers 500 if the submodel contains an Operation or Capability; Property values are always strings and `null` is sent for missing values; Blob values are raw text, not Base64 (the mapper rejects them); `referredSemanticId` is dropped; ARE uses the key `annotation` and Entity `statements` the V3.0 list form. `PATCH …/$value` accepts only string property values and only the key `annotation`, needs all children of collections, entities and annotated relationships (and partially applies failed requests), cannot patch lists (501/500), misreads Normal-form specific asset ids, and `PATCH /submodels/{id}/$value` expects normal SubmodelElements and replaces all elements. Phase 4 patches BaSyx per element with `ValueOnlyMapper.forVersion(V3_0).withPropertyValuesAsStrings(true).withLegacyAnnotationKey(true)`.

**Phase 4 prerequisite (HTTP client for PATCH):** Feign's default client (`HttpURLConnection`, also used by `InsecureClient`) rejects `PATCH` ("Invalid HTTP method: PATCH"). Before adding `patch…` methods, phase 4 switches the core Feign factory to **`feign-hc5`** (`ApacheHttp5Client`, Apache HttpClient 5). `InsecureClient` (trust-all SSL) is rebuilt on HttpClient 5: an `SSLContext` with a trust-all `X509TrustManager` and `NoopHostnameVerifier`. Connect and read timeouts keep coming from `AasClientConfig`. `feign-hc5` is a new core dependency from phase 4 on (see section 2).
```

- [ ] **Step 2: Record `feign-hc5` as a phase 4 core dependency (sections 2 and 5)**

In section 2, make these three replacements:

- In the BOM paragraph, replace `` (`feign-core`, `feign-jackson`, and `feign-form` once added) `` with `` (`feign-core`, `feign-jackson`, and `feign-form` and `feign-hc5` once added) ``.
- In the bullet that starts with `- Feign versions are pinned in the root`, replace `` (`feign-core`, `feign-jackson`, `feign-slf4j` at `${feign.version}`) `` with `` (`feign-core`, `feign-jackson`, `feign-slf4j` at `${feign.version}`; `feign-hc5` is added there in phase 4) ``.
- In the bullet that starts with `- Dependencies of `core`:`, replace the sentence `` `feign-form` is added in phase 4 together with the first multipart endpoint. `` with:

```markdown
`feign-form` is added in phase 4 together with the first multipart endpoint, and `feign-hc5` (Apache HttpClient 5) in phase 4 together with the first PATCH endpoint, because Feign's default client rejects PATCH (see 3.7).
```

In section 5, replace the phase 4 item

```markdown
4. **Service clients:** `submodel-service`, `shell-service`; adds `Modifiers` to core (moved here from phase 1), `$attachment` and multipart (`feign-form`), `$value`/`$metadata`, and operation invocation on top of the generic async types.
```

with

```markdown
4. **Service clients:** `submodel-service`, `shell-service`; adds `Modifiers` to core (moved here from phase 1), `$attachment` and multipart (`feign-form`), `$value`/`$metadata`, and operation invocation on top of the generic async types. Switches the core Feign client to `feign-hc5` (PATCH support) and rebuilds `InsecureClient` on HttpClient 5 (trust-all `SSLContext`, `NoopHostnameVerifier`; timeouts from `AasClientConfig`).
```

- [ ] **Step 3: Fix the operation paths (section 3.8)**

Replace the bullet

```markdown
- ValueOnly variants: `…/$invoke/$value`, `…/operation-results/{handleId}/$value`.
```

with

```markdown
- ValueOnly variants: `…/invoke/$value`, `…/invoke-async/$value` (body `OperationRequestValueOnly`: `inputArguments`/`inoutputArguments` are ValueOnly objects keyed by idShort, see `ValueOnlyMapper.toValueOnly(List)`), `…/operation-results/{handleId}/$value`. The path segment is `invoke`, not `$invoke`.
```

- [ ] **Step 4: Record the decoder behaviour (section 3.9)**

In the paragraph that starts with `The default decoder (`AasDecoder`) hands`, replace the sentence ending ` and everything else to Jackson with the AAS mapper.` so that the paragraph's first two sentences read:

```markdown
The default decoder (`AasDecoder`) hands `byte[]`, `String` and `InputStream` return types to Feign's `Decoder.Default`, parses a `ValueOnly` return type with `ValueOnly.parse` (an empty body gives `null`), and hands everything else to Jackson with the AAS mapper. `AasJsonEncoder` writes `ValueOnly` bodies with `ValueOnly.toJson()`, so numbers stay exact.
```

Leave the rest of the paragraph (from `` `InputStream` results are buffered in memory`` on) unchanged.

- [ ] **Step 5: Update the unit-test level (section 4)**

Replace the line

```markdown
3. **Unit tests**: ValueOnly serializer and mapper (round trips for all element types), profile URI parsing, profile catalog, paging.
```

with

```markdown
3. **Unit tests**: ValueOnly tree, JSON codec and idShort paths; `ValueOnlyMapper` write and apply round trips for all element types on every API version, error cases, and fixtures from the IDTA-01001/IDTA-01002 examples and from recorded BaSyx milestone-15 responses (`aas.clients.core/src/test/resources/valueonly/`); profile URI parsing, profile catalog, paging.
```

- [ ] **Step 6: Run the whole build**

Run: `mvn clean verify -Dgpg.skip=true 2>&1 | grep -E 'Tests run:.*Fail|Reactor Summary|SUCCESS|FAILURE|BUILD' | tail -25`
Expected: the reactor summary lists `SUCCESS` for every module and ends with `BUILD SUCCESS`; the `aas.clients.core` line `Tests run: 305, Failures: 0, Errors: 0, Skipped: 0`. This needs Docker and takes several minutes.

- [ ] **Step 7: Check that no attribution slipped into commits and nothing unrelated was committed**

Run: `git log main..HEAD --format=%B | grep -ci -E 'co-authored-by|generated with|claude'`
Expected: `0`

Run: `git status --short`
Expected: only `?? .claude/` and `?? docs/superpowers/plans/2026-09-17-aas-operation-invoke.md` (plus the spec, until the next step commits it).

- [ ] **Step 8: Commit**

```bash
git add docs/superpowers/specs/2026-12-03-aas-clients-redesign-design.md
git commit -m "docs: Record phase 3 ValueOnly decisions in clients design spec"
```
