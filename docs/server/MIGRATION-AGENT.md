# Agent instructions: migrate a project from `aas.repositories` to the `aas.server.*` 1.1.0 modules

Hand this file to a coding agent (for example a Claude Code session) working in a project that serves AAS APIs with
`org.eclipse.slm:aas.repositories`, such as Eclipse SLM.
It is the work procedure.
The facts are in [MIGRATION.md](MIGRATION.md) (mapping, URL and behaviour changes) and [README.md](README.md) (API of
the server modules).
Read both completely before you change code; this file refers to MIGRATION.md's sections as "MIGRATION §n".

Sources, if the files are not in your working tree:

- `https://github.com/eclipse-slm/aas-sdk/blob/main/docs/server/MIGRATION.md`
- `https://github.com/eclipse-slm/aas-sdk/blob/main/docs/server/README.md`
- The server source code: `https://github.com/eclipse-slm/aas-sdk/tree/main/aas.server`. When a mapping is unclear,
  read the provider interfaces (`aas.server.core/src/main/java/org/eclipse/slm/aas/server/core/provider`) and
  `AasEndpoint` instead of guessing a method name.

## Ground rules

- **Migrate the clients first.** If the project still uses the old `aas.clients` module, follow
  [the client agent instructions](../clients/MIGRATION-AGENT.md) first and finish that migration. This procedure
  assumes `aas.bom` is imported.
- **Migrate one service (Maven module with AAS controllers) at a time**, but each service completely: old controllers
  and new endpoints serving the same paths at once conflict (router functions win over controllers).
- **Do not add shims** that bring back the old controllers, factories, `PathInspector` or URL forms, unless the user
  asks. Callers adapt to the specification's URLs (MIGRATION §5).
- **One provider per kind of submodel or shell**, not per shell: the old per-`aasId` factories become singleton
  providers that read the id they are asked for.
- **Keep behaviour where callers depend on it, and make it explicit**: list errors (`ListErrorPolicy`), the API version
  (`apiVersion(ApiVersion.V3_0)` keeps what the old controllers spoke), which submodels a shell references.
- **Do not change unrelated code**, versions or formatting.
- Work on a branch, commit in logical steps (see Procedure), and follow the project's commit conventions.

## Prerequisite: the SDK artifacts

As for the clients: the modules are `1.1.0-SNAPSHOT` in the Maven Central snapshot repository
(`https://central.sonatype.com/repository/maven-snapshots/`), see the client instructions, "Prerequisite".
Check that `mvn -U dependency:get -Dartifact=org.eclipse.slm:aas.server.spring:1.1.0-SNAPSHOT` succeeds.

**Stale old module.** `org.eclipse.slm:aas.repositories:1.1.0-SNAPSHOT` may still exist in the snapshot repository
as an old build. Never depend on it in any version; the checks of steps 2 and 6 must show that it is gone.

## Procedure

### 1. Inventory (no changes yet)

Run these in the project root and keep the results; they are your work list.

```bash
# modules that depend on aas.repositories, directly or transitively
mvn -q dependency:tree -Dincludes=org.eclipse.slm:aas.repositories
grep -rln --include=pom.xml '<artifactId>aas.repositories</artifactId>' .

# everything that uses aas.repositories
grep -rn --include=*.java 'org\.eclipse\.slm\.aas\.repositories\.' .

# the parts of the old API, by role
grep -rln --include=*.java -E '\b(SubmodelServiceFactory|AbstractSubmodelService)\b' .           # -> submodel providers
grep -rln --include=*.java -E '\b(SubmodelRepositoryFactory|AbstractSubmodelRepository|addSubmodelServiceFactory)\b' .   # -> endpoint composition
grep -rln --include=*.java -E '\b(AasFactory|AbstractAasService|AasRepository|AbstractAasRepository)\b' .   # -> shell providers, aasService
grep -rn  --include=*.java -E '\b\w+HTTPApiController\b|@RequestMapping\(.*(/aas|\{aasId\})' .  # -> controllers to delete, base paths
grep -rn  --include=*.java -E '\bPathInspector\b' .                                              # -> AasEndpoint URL builders
grep -rn  --include=*.java -E '\b(SubmodelValueOnly|GetSubmodelsValueOnlyResult|MethodNotImplementedException|AasNotFoundException|AasRepositoryNotFoundException)\b' .

# aas.model types that are deleted or moved (MIGRATION §7)
grep -rn --include=*.java -E 'org\.eclipse\.slm\.aas\.model\.(shared\.|submodelrepository\.|submodelregistry\.|shellrepository\.)|SubmodelUtils' .

# BaSyx types the old API used
grep -rn --include=*.java -E 'org\.eclipse\.digitaltwin\.basyx\.' .

# the old URL forms in code, configuration, UI and tests
grep -rn -E '/\{?aasId\}?/aas/submodels|/types/submodels/aas|/aas/submodels' --include=*.java --include=*.ts --include=*.js --include=*.vue --include=*.yml --include=*.yaml --include=*.properties .
```

For each service (Maven module with AAS controllers), write down:

- every controller subclass, its `@RequestMapping` base path and the old URL form (MIGRATION §5);
- every submodel kind: its factory, its `AbstractSubmodelService`, its id prefix (from `addSubmodelServiceFactory`) and
  how the entity key is read from the id;
- the shells: who creates them (`AasFactory`, repository) and their ids;
- what the repository does beyond delegating (e.g. merging remote submodels through the registry, filtering `null`);
- which operations are overridden beyond `getSubmodel()` (writes, operations, files);
- who builds URLs to these resources (`PathInspector`, registrars, UI, other services, tests).

Then decide the new base paths with MIGRATION §4 and §5 and the overlap rules of README "Endpoints". Show the user the
plan (base paths, URL changes, API version) before you start; URL changes reach other services and the UI.

### 2. Build files

For every service from step 1:

1. Remove `aas.repositories`. `mvn dependency:tree -Dincludes=org.eclipse.slm:aas.repositories` must print nothing at
   the end.
2. Add `org.eclipse.slm:aas.server.spring` (no version; `aas.bom` manages it), and `aas.server.remote` if the service
   merged remote submodels or registers descriptors.
3. Declare what the code still uses directly and came through `aas.repositories` (MIGRATION §2): BaSyx,
   `spring-boot-starter-web`, `swagger-annotations`, `jakarta.validation-api`, `spring-context`. Usually only
   `spring-boot-starter-web` (or `-webmvc`) remains.
4. If the service uses springdoc, it must be 3.x for Spring Boot 4; the AAS groups appear automatically
   (README "OpenAPI").

Compilation fails at this point; that is expected.

### 3. Providers

Work through the submodel kinds, then the shells:

1. **Submodel kind** (`XxxSubmodelServiceFactory` + `XxxSubmodelService`) → one `@Component` extending
   `TypedSubmodelProvider<K>` with the old prefix including its separator (`super("DeviceInfo-")`):
   - `parseKey(rest)`: read the entity key; an invalid key is `Optional.empty()` (not this provider's id), not an
     exception;
   - `generate(key, ctx)`: the body of the old `getSubmodel()`, with the entity found by key; return
     `Optional.empty()` where the old code threw a not-found exception or returned `null`;
   - `submodelIdsOf(shellId, ctx)`: the submodel ids of a shell (the old repository's per-`aasId` composition). Without
     it, the submodel is reachable at `/submodels/{id}` but not through its shell;
   - `listSubmodels(...)` only if the submodels should appear in `GET /submodels` (the old `getAllSubmodels`);
     return `Page.last(all)` unless the store pages natively;
   - writes, operations, files only if the old service overrode them (MIGRATION §3): implement
     `WritableSubmodelProvider`, `OperationProvider`, `AttachmentProvider`.
   - Use `RequestContext` for the caller (`principal()`, `bearerToken()`) where the old code read the
     `SecurityContextHolder` or a JWT; in `invoke-async` calls only the context is available.
2. **Shells** (`AasFactory`, `AasRepository`) → `TypedShellProvider<K>` or `ShellProvider`, with `listShells` if the
   shells were listed; `WritableShellProvider` only if the old repository wrote them.
3. **Exceptions**: `MethodNotImplementedException` disappears (missing capability is 501 by itself); not-found
   exceptions become `Optional.empty()` or `NotFoundException`; other domain errors the `AasServerException`
   subclasses (README "Errors").
4. **Remote submodels** merged by hand through the registry (`FromSubmodelDescriptor`, `SubmodelEndpoints`) →
   a `RemoteSubmodelProvider` bean (README "Remote submodels"). Ask the user for the trusted hosts; never use
   `allowAnyHost()` with forwarded credentials on your own.

Compile per provider: `mvn -q -pl <module> -am compile` fails only on the controllers now.

### 4. Endpoints and controllers

1. Delete the controller subclasses (`…HTTPApiController`), their `…Config.BASE_PATH` constants if only they used
   them, and the repository/service factories and abstract-class subclasses that are now unused.
2. Add one `AasEndpoint` bean per base path (MIGRATION §4):
   - `shells(...)`, `submodels(...)` in the order of the old prefix routing; a `RemoteSubmodelProvider` last;
   - `aasService(id)` and `shellRepository(false)` for the old `AbstractAasService` controllers (single-shell form);
   - `apiVersion(ApiVersion.V3_0)` unless the user decided to move to V3.2;
   - `listErrors(ListErrorPolicy.SKIP_AND_LOG)` where the old code dropped failing factories (`null`) from lists.
3. Replace `PathInspector` and hand-built URLs with `endpoint.submodelUrl(...)`, `shellUrl(...)`,
   `aasServiceUrl(...)`, `aasServiceSubmodelUrl(...)`, `superpathSubmodelUrl(...)`.
4. Code that registered descriptors by hand (registrars) → a `RegistrySynchronizer` bean per endpoint, plus
   `register(shellId)`/`unregister(shellId)` where the application changes entities outside the endpoint (README
   "Registry synchronization"). Keep the hand-written registrar only if the user wants to.
5. Remove a `@ComponentScan` of `org.eclipse.slm.aas.repositories` and any import of `AasHttpConfiguration`. If the
   application relied on its global Jackson settings elsewhere, tell the user.
6. Start the application (or a `@SpringBootTest`): overlapping endpoints fail at startup with both base paths named.

Commit, for example `refactor(<module>): Serve the AAS API with aas.server instead of aas.repositories`.

### 5. URLs, callers and descriptors

1. Rewrite every old URL form found in step 1 (UI, other services, tests, documentation) to the new one (MIGRATION
   §5). Prefer following registry descriptors or the endpoint's URL builders over string concatenation.
2. Registry descriptors written by the old code carry the old URLs. Tell the user: when the `RegistrySynchronizer`
   registers the shells again, submodel descriptors with the same id are replaced, but old-form endpoints in the shell
   descriptors are foreign to it and kept next to the new ones, and `removeStaleDescriptors(true)` does not remove
   them. They need a one-time cleanup by hand, or `unregister(id)` followed by `register(id)` per shell (which also
   deletes the submodel descriptors other servers added to that shell descriptor).
3. Security configuration: matchers for the old paths (`/resources/*/aas/**`) must cover the new ones
   (`/resources/shells/**`, `/resources/submodels/**`, `/resources/aas/**`, `/resources/description`, …).

### 6. Tests and verification

1. `mvn -q dependency:tree -Dincludes=org.eclipse.slm:aas.repositories` prints nothing, and
   `grep -rn 'org\.eclipse\.slm\.aas\.repositories\.' .` finds nothing.
2. Tests of the old services: test the providers directly (call `generate`/`getSubmodel` with a
   `RequestContext.builder()...build()`), and the HTTP side with `@SpringBootTest` against the new URLs. Do not keep
   tests of deleted controllers.
3. Check `GET <base>/description`, a shell, a superpath submodel, `$value` and a list with the new clients (V3.0 or
   the chosen version).
4. Run the full build, `mvn verify`, and the integration tests. Report failures with output; do not disable tests to
   get green.
5. Write a summary for the user:
   - the endpoints (base path, version, providers) per service;
   - the URL changes and every caller you changed;
   - the API version decision;
   - where list errors, not-found or write behaviour changed;
   - the trusted hosts and credentials of remote submodels;
   - registry descriptors that need attention;
   - anything you could not migrate.

## Mapping cheat sheet

| Old | New |
|---|---|
| `implements SubmodelServiceFactory` + `extends AbstractSubmodelService` | `extends TypedSubmodelProvider<K>` (`parseKey`, `formatKey`, `generate`, `submodelIdsOf`) |
| `getSubmodel()` | `generate(key, ctx)` / `getSubmodel(id, ctx)` returning `Optional` |
| `implements SubmodelRepositoryFactory` + `extends AbstractSubmodelRepository` + `addSubmodelServiceFactory(prefix, f)` | `AasEndpoint.builder(base).submodels(p1, p2, …)` |
| overridden `getAllSubmodels` merging registry submodels | `RemoteSubmodelProvider` |
| `implements AasFactory` + `extends AbstractAasService` | `ShellProvider`/`TypedShellProvider` + `aasService(id)` + `shellRepository(false)` |
| `AasRepository` | `ShellProvider` (+ `WritableShellProvider`, `ThumbnailProvider`) |
| `extends …HTTPApiController` with `@RequestMapping` | delete; `AasEndpoint` bean |
| `PathInspector.getRequestPathForMethod(...)` | `AasEndpoint` URL builders |
| `MethodNotImplementedException` | delete (501 automatic) |
| `AasNotFoundException`, `SubmodelNotFoundException` (`aas.repositories` or `aas.model`) | `Optional.empty()` / `NotFoundException` |
| `org.eclipse.slm.aas.model.shellrepository.exceptions.ShellNotFoundException`, `...submodelregistry.exceptions.SubmodelDescriptorNotFoundException` (deleted) | `org.eclipse.slm.aas.server.core.error.NotFoundException` (404) or an exception of your own; `aas.model` no longer brings `spring-web` or `aas4j-dataformat-aasx` (declare the AASX dependency yourself if needed) |
| `SubmodelValueOnly`, `GetSubmodelsValueOnlyResult` | delete; `$value` is served by the SDK |
| `org.eclipse.slm.aas.repositories.submodels.SubmodelUtils` | `org.eclipse.slm.aas.model.SubmodelUtils` |
| `org.eclipse.slm.aas.model.shared.*` paging results | `Page`/`PageRequest` (`aas.core`) |

## When to stop and ask the user

- The new base paths would change URLs used outside the repository (UI deployments, other services, external
  consumers), or two old controllers map to endpoints that overlap.
- The API version (V3.0 or V3.2) is not decided.
- Trusted hosts or credentials for remote submodels are unknown.
- An old service overrides write, operation or file methods with behaviour that MIGRATION §3 does not map.
- Code relies on the old error behaviour (e.g. a 500 or an empty 200 where the new endpoint answers 404).
- Registry descriptors in a shared registry would have to be deleted.
- `aas.server.spring:1.1.0-SNAPSHOT` cannot be resolved even with the snapshot repository declared.
