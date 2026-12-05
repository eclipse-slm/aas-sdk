# Agent instructions: migrate a project from `aas.clients` 1.0.x to the `aas.clients.*` 1.1.0 modules

Hand this file to a coding agent (for example a Claude Code session) working in a project that uses the AAS SDK, such as Eclipse SLM.
It is the work procedure.
The facts are in [MIGRATION.md](MIGRATION.md) (mappings, behaviour changes) and [README.md](README.md) (API of the new clients).
Read MIGRATION.md completely before you change code; this file refers to its sections as "MIGRATION §n".

Sources, if the files are not in your working tree:

- `https://github.com/eclipse-slm/aas-sdk/blob/main/docs/clients/MIGRATION.md`
- `https://github.com/eclipse-slm/aas-sdk/blob/main/docs/clients/README.md`
- The client source code: `https://github.com/eclipse-slm/aas-sdk/tree/main/aas.clients`, and for the shared types (`ApiVersion`, profiles, `ValueOnly`, `Page`, ...) `https://github.com/eclipse-slm/aas-sdk/tree/main/aas.core`. When a mapping is unclear, read the client's interface instead of guessing a method name.

## Ground rules

- **Migrate in one step.** Old `aas.clients` and the new modules share fully qualified class names (`org.eclipse.slm.aas.clients.submodelrepository.SubmodelRepositoryClient`). Both on the classpath break at runtime. There is no compatibility layer.
- **Do not add shims** that bring back old method names or the old "return empty on error" behaviour, unless the user asks. Adapt the call sites.
- **Keep behaviour where callers depend on it, and make it explicit.** The old clients swallowed errors and returned `null`, `Optional.empty()` or empty lists. The new ones throw. At each call site decide, and note in your summary, whether the caller should
  - let the exception propagate,
  - use `find...` (empty on 404 only), or
  - catch a specific subclass.
- **Do not change unrelated code**, versions or formatting.
- Work on a branch, commit in logical steps (see Procedure), and follow the project's commit conventions.

## Prerequisite: the SDK artifacts

The new modules are version `1.1.0-SNAPSHOT`. There is no release on Maven Central yet.
The snapshots are published to the Maven Central snapshot repository by the SDK's CI on every push to `main`.

The project must declare that repository.
Without it, Maven does not resolve the BOM.
If the project does not declare it yet, add it to the root POM; if the user prefers, add it to `~/.m2/settings.xml` instead:

```xml
<repositories>
    <repository>
        <id>central-snapshots</id>
        <url>https://central.sonatype.com/repository/maven-snapshots/</url>
        <releases><enabled>false</enabled></releases>
        <snapshots><enabled>true</enabled></snapshots>
    </repository>
</repositories>
```

Check that `mvn -U dependency:get -Dartifact=org.eclipse.slm:aas.bom:1.1.0-SNAPSHOT:pom` succeeds.
`-U` matters: Maven otherwise keeps a cached snapshot for up to a day.

If the repository cannot be reached, for example from a network without internet access, ask the user whether to build the SDK locally instead:

```bash
git clone https://github.com/eclipse-slm/aas-sdk.git   # or use an existing checkout
cd aas-sdk && mvn -q install -DskipTests -Dgpg.skip=true
```

**Stale old module in the snapshot repository.**
The removed module `org.eclipse.slm:aas.clients` still exists there as `1.1.0-SNAPSHOT`.
That artifact is an old build of the module.
Changing `<version>` of an `aas.clients` dependency from `1.0.0-SNAPSHOT` to `1.1.0-SNAPSHOT` therefore resolves without error, but it brings the old classes back.
At runtime they clash with the new modules, which use the same class names.
Never depend on `org.eclipse.slm:aas.clients` in any version.
The checks in steps 2 and 5 must show that it is gone.

**Projects migrated against an earlier snapshot.**
Earlier `1.1.0-SNAPSHOT` builds had the BOM `aas.clients.bom` and kept the specification types (`ApiVersion`, `ValueOnly`, `Page`, the profile and operation enums, ...) in the client packages.
They now live in the module `aas.core` (MIGRATION §3, "Types in `aas.core`"), and the BOM is `org.eclipse.slm:aas.bom`.
`aas.clients.bom:1.1.0-SNAPSHOT` is still in the snapshot repository, but it is stale: never import it.
If the project already uses the new clients, only these parts of the procedure apply: the last two greps of step 1, step 2.2, the `aas.core` import rewrite of step 3, and step 5.

## Procedure

### 1. Inventory (no changes yet)

Run these in the project root and keep the results; they are your work list.

```bash
# modules that depend on the old client module, directly or transitively
mvn -q dependency:tree -Dincludes=org.eclipse.slm:aas.clients
grep -rln --include=pom.xml '<artifactId>aas.clients</artifactId>' .

# code that uses the old clients and deleted types
grep -rn --include=*.java -E 'org\.eclipse\.slm\.aas\.clients\.|IDTASubmodelTemplates|FeignResponseException|SubmodelOperationInvoker|SubmodelSanitizer|ShellUtils|SubmodelUtils|FromSubmodelDescriptor|FromShellDescriptor' .
grep -rn --include=*.java -E 'org\.eclipse\.slm\.aas\.model\.(discovery|shellregistry|shellrepository\.exceptions\.SubmodelRuntimeException)' .

# BaSyx types that came transitively through aas.clients
grep -rn --include=*.java -E 'org\.eclipse\.digitaltwin\.basyx\.' .

# types that moved to aas.core, and the old BOM (projects migrated against an earlier 1.1.0-SNAPSHOT)
grep -rn --include='*.java' --include='*.kt' --include='*.groovy' -E 'org\.eclipse\.slm\.aas\.clients\.core\.(version|valueonly|paging|modifier|query|operation|attachment)\b|org\.eclipse\.slm\.aas\.clients\.core\.(http\.(AasJson|IdEncoder|ModifierChecks)|error\.(Result|Message)|async\.(ExecutionState|BaseOperationResult)|description\.ServiceDescription|serialization\.SerializationFormat|profile\.(ServiceProfile|ServiceOperation|ProfileUri))\b|org\.eclipse\.slm\.aas\.clients\.[a-z]+\.(Aas|Submodel|ConceptDescription)\w*(Profile|Operation)\b' .
grep -rn --include=pom.xml 'aas\.clients\.bom' .

# configuration and host names
grep -rn -E 'aas\.(submodel-registry|aas-registry|submodel-repository|aas-repository|concept-descriptions-repository|discovery)\.url' --include=*.yml --include=*.yaml --include=*.properties .
grep -rn -E 'https?://[A-Za-z0-9.-]*_[A-Za-z0-9_.-]*' --include=*.yml --include=*.yaml --include=*.properties --include=*.env --include=docker-compose*.yml .
```

For each Maven module, list:

- which old clients it uses → the new modules it needs (MIGRATION §2, first table);
- which types it used without declaring them (MIGRATION §2, "Transitive dependencies you lose");
- whether it manages AAS4J or Feign versions itself.

If the inventory is large, show the user the plan (modules and order) before you start.

### 2. Build files

For every module from step 1:

1. Remove the `aas.clients` dependency, including through intermediate modules. Do not just raise its version: `aas.clients:1.1.0-SNAPSHOT` is a stale artifact of the old module (see Prerequisite). `mvn dependency:tree -Dincludes=org.eclipse.slm:aas.clients` must print nothing at the end.
2. Import `org.eclipse.slm:aas.bom:1.1.0-SNAPSHOT` (type `pom`, scope `import`) in `<dependencyManagement>`, **before** `spring-cloud-dependencies`. Otherwise Feign 13.17 from Spring Cloud wins over 13.19. Replace an existing import of `aas.clients.bom` by it.
3. Add the needed `aas.clients.*` modules without versions.
4. Declare the dependencies that used to come transitively and are used directly (MIGRATION §2). Typical ones:
   - `aas.repositories`: removed in 1.1.0; migrate its users with [the server agent instructions](../server/MIGRATION-AGENT.md), in a separate step after the clients;
   - `aas.model`;
   - `spring-cloud-starter-openfeign`, for your own `@FeignClient`s;
   - `spring-webflux`;
   - `aas4j-dataformat-aasx`;
   - `spring-security-oauth2-resource-server` and `spring-security-oauth2-jose`, for `JwtAuthenticationToken`;
   - BaSyx core or http types.
5. If the project manages AAS4J, raise it to `2.0.2`. Its own `<dependencyManagement>` wins over the BOM.

Verify with `mvn -q dependency:tree -Dincludes=io.github.openfeign:feign-core` (expect 13.19) and `-Dincludes=org.eclipse.digitaltwin.aas4j` (expect 2.0.2).
Compilation fails at this point; that is expected.
Commit the build changes together with step 3, or keep them uncommitted until the code compiles.

### 3. Code, one client at a time

Work through the compiler errors client by client, in this order:

1. imports;
2. construction;
3. methods;
4. errors.

Use MIGRATION §3–§5 as the lookup tables.

- **Imports:**
  - `clients.auth.*` → `clients.core.auth.*`;
  - `clients.IDTASubmodelTemplates` → `aas.model.IDTASubmodelTemplates`;
  - `DiscoveryClient` → `AasDiscoveryClient`;
  - deleted `aas.model` types → the client types in MIGRATION §3;
  - types that moved to `aas.core` (MIGRATION §3, "Types in `aas.core`"). This command rewrites their fully qualified names; afterwards, add `org.eclipse.slm.aas.core.<package>.*` where a file has a wildcard import of a split package, and let the compiler find the rest:

    ```bash
    grep -rlZE --include='*.java' --include='*.kt' --include='*.groovy' 'org\.eclipse\.slm\.aas\.clients\.' . | xargs -0 -r perl -pi -e '
      s/\borg\.eclipse\.slm\.aas\.clients\.core\.(version|valueonly|paging|modifier|query|operation|attachment)\b/org.eclipse.slm.aas.core.$1/g;
      s/\borg\.eclipse\.slm\.aas\.clients\.core\.http\.AasJson\b/org.eclipse.slm.aas.core.json.AasJson/g;
      s/\borg\.eclipse\.slm\.aas\.clients\.core\.http\.IdEncoder\b/org.eclipse.slm.aas.core.id.IdEncoder/g;
      s/\borg\.eclipse\.slm\.aas\.clients\.core\.http\.ModifierChecks\b/org.eclipse.slm.aas.core.modifier.ModifierChecks/g;
      s/\borg\.eclipse\.slm\.aas\.clients\.core\.(error\.(?:Result|Message)|async\.(?:ExecutionState|BaseOperationResult)|description\.ServiceDescription|serialization\.SerializationFormat|profile\.(?:ServiceProfile|ServiceOperation|ProfileUri))\b/org.eclipse.slm.aas.core.$1/g;
      s/\borg\.eclipse\.slm\.aas\.clients\.(?:submodelservice|shellservice|submodelrepository|shellrepository|submodelregistry|shellregistry|discovery|aasxfile|conceptdescriptionrepository)\.((?:Aas|Submodel|ConceptDescription)\w*(?:Profile|Operation))\b/org.eclipse.slm.aas.core.profile.$1/g'
    ```
- **Same simple names, different packages:** `ShellNotFoundException`, `SubmodelDescriptorNotFoundException` and `SubmodelNotFoundException` exist in the client modules; the server-side classes of the same names (`aas.model`, the removed `aas.repositories`) are deleted. Around client calls, import the client's class. Check every existing `catch` and `import` of these names; server-side code that threw the deleted `aas.model` exceptions uses `org.eclipse.slm.aas.server.core.error.NotFoundException` (server MIGRATION §7).
- **Construction:** replace constructors by `XxxClient.builder(url)...build()` or the Spring factory's `getClient(...)` (MIGRATION §4).
- **API version:** the old clients spoke API V3.0; the new default is V3.2. If the target servers are V3.0 (BaSyx milestone-15 and older Eclipse SLM deployments), add `.apiVersion(ApiVersion.V3_0)` or `.detectProfile()` everywhere a client is built, or configure it centrally. Ask the user if the server version is unknown.
- **Descriptor-based access:**
  - `XxxClientFactory.FromSubmodelDescriptor(d, jwt)`, `FromShellDescriptor` and `SubmodelOperationInvoker` become `SubmodelEndpoints.forDescriptor(d, auth)` and `AasEndpoints.forDescriptor(d, auth)`.
  - These return clients **bound** to one submodel or shell, so drop the id argument in later calls (`.getSubmodel()`, not `.getSubmodel(id)`).
  - For no authentication, pass `(AuthRequestInterceptor) null`.
- **JWT:** `getClient(jwtToken)` → `getClient(new JwtAuthenticationTokenAuthRequestInterceptor(jwtToken))`.
- **Concept descriptions:** the old client was a `@Component` and was injected. Inject `ConceptDescriptionRepositoryClientFactory` and call `getClient()`.
- **Collections:** `getAllX()` used to return a list. Use `streamAllX().toList()` for everything, or `getAllX(PageRequest)` for one page.
- **Operations:** `invokeOperation(path, OperationVariable[])` → `invokeOperation(path, OperationRequest)` (MIGRATION §5, Operations). A failed execution is in the result (`getExecutionState()`, `getSuccess()`), not thrown. Keep the caller's previous failure handling equivalent.
- **Errors:**
  - Replace `catch (FeignResponseException e)` and status-code checks by `NotFoundException`, `ConflictException`, `BadRequestException` and the other subclasses of `AasClientException`.
  - Use `getStatus()` and `getResponseBody()`.
  - Transport errors (connection refused, timeouts) are `feign.RetryableException`, not `AasClientException`; catch them where the old code expected "server unreachable" to be harmless.
- **Removed helpers** (`ShellUtils`, `SubmodelUtils` of the old clients, `SubmodelSanitizer`; not `org.eclipse.slm.aas.model.SubmodelUtils`, which stays): copy the replacement code from MIGRATION §7 into the project (for example a `util` class in the module that used it). Do not re-add a sanitizer silently. If the old code relied on `createOrUpdateSubmodel` fixing idShorts, tell the user.
- **Duplicates on purpose:** `addSubmodelReferenceToAas` ignored duplicates, but `postSubmodelReference` throws `ConflictException`. Catch it where duplicates are expected (MIGRATION §5, AAS repository).

After each client compiles, run `mvn -q -pl <module> -am compile` and commit, for example `refactor(<module>): Migrate <Client> to aas.clients.<module>`.

### 4. Configuration and environment

- The property keys did not change (MIGRATION §4, "Property keys and discovery ids").
- New optional keys exist for discovery, submodel service, AAS service and the AASX file server.
- The factories no longer fail at startup when a URL property is missing. They fail in `getClient()`. If the project relied on the startup failure, tell the user.
- **Host names with underscores** (`http://aas_env:8081`) do not work with the new HTTP client. Rename them in compose files, Helm values, application properties and test fixtures, or add a network alias with a hyphen. List every change in your summary.

### 5. Tests and verification

1. `mvn -q dependency:tree -Dincludes=org.eclipse.slm:aas.clients` prints nothing.
2. The inventory grep for `org.eclipse.slm.aas.clients.(auth|base|utils)\.`, `FeignResponseException`, `SubmodelOperationInvoker` and `FromSubmodelDescriptor` finds nothing, and so do the two greps of step 1 for types that moved to `aas.core` and for `aas.clients.bom`.
3. Fix the tests that mocked old client methods.
   - Mocks that returned `Optional.empty()` for errors now have to throw, for example `new NotFoundException(...)`, or use `find...`.
   - Prefer adjusting the mock to the new method over changing the assertion.
4. Run the full build, `mvn verify`, and, if they exist, the integration tests against real servers. Report failures with output; do not disable tests to get green.
5. Write a summary for the user:
   - the modules changed;
   - the dependencies added;
   - the API version decision;
   - each call site where error behaviour changed (old: swallowed; new: thrown, caught or `find...`);
   - the renamed hosts;
   - anything you could not migrate.

## When to stop and ask the user

- The server API version (V3.0 or V3.2) is unknown and the code builds clients in many places.
- Code relies on swallowed errors in a way that changes user-visible behaviour, for example a UI that showed an empty list when a server was down.
- Code used BaSyx client-library types such as `ConnectedSubmodelRepository` or `SubmodelValueOnly`, or the removed sanitizer, beyond what MIGRATION.md maps.
- Host names in deployment files outside the repository would need renaming.
- `aas.bom:1.1.0-SNAPSHOT` cannot be resolved even with the snapshot repository declared.
