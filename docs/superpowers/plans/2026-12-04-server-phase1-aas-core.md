# Server Redesign Phase 1: Extract `aas.core` and Replace the BOM — Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Extract the specification layer that clients and the future server share into a new root module `aas.core` (packages `org.eclipse.slm.aas.core.*`, no Feign, HttpClient or Spring), switch every client module to it, replace `aas.clients.bom` with a root-level `aas.bom`, and update the client documentation (imports, BOM coordinates) in the same merge, because Eclipse SLM migrates against `1.1.0-SNAPSHOT`. No behaviour change: all 958 tests stay green (1 skipped).

**Architecture:** Pure moves. 57 main classes and 27 test files (26 test classes and the helper `TestElements`, plus 5 test resources) move with `git mv` from `aas.clients.core` and from the nine service client modules into `aas.core`; their package changes from `org.eclipse.slm.aas.clients.core.<pkg>` to `org.eclipse.slm.aas.core.<pkg>` (same sub-package name), and the per-service profile and operation enums go to the one package `org.eclipse.slm.aas.core.profile`. Imports are rewritten with `perl`; files that stay in a package that loses classes get explicit imports. `aas.clients.core` gets a compile dependency on `aas.core`, so every client module sees the moved types transitively. The BOM directory moves to the root as `aas.bom` (still parentless, with its invoker consumer check) and additionally manages `aas.core`, `aas.model` and `aas.repositories`. No class body changes except three javadoc `{@link}`s to client classes that `aas.core` cannot see.

**Tech Stack:** Java 21, Maven (3.8.7 locally, 3.9 on GitHub Actions), aas4j 2.0.2 (`aas4j-dataformat-json`), Jackson (through aas4j, version from the Spring Boot 4.2.0 BOM of the root), OpenFeign 13.19 (clients only), maven-invoker-plugin 3.9.1, bash + perl for the mechanical moves.

**Spec:** `docs/superpowers/specs/2026-12-04-aas-server-redesign-design.md` (§1 Release paragraph, §2, §2.1, §5 phase 1). Background: `docs/superpowers/specs/2026-12-03-aas-clients-redesign-design.md` (§2, §3.9, §3.14).

---

## Context for the engineer

### Repository and conventions

- Repo root: `/home/operation/Development/aas-sdk`. Multi-module Maven build; root `pom.xml` (groupId `org.eclipse.slm`, artifactId `aas`, version `1.1.0-SNAPSHOT`). Modules today: `aas.clients` (parent `aas.clients.parent`, aggregating `aas.clients.core`, the nine service modules and `aas.clients.bom`), `aas.model`, `aas.repositories`, `aas.test`.
- Work on a new branch `feature/server-phase1-aas-core`, created from the branch that contains the server spec and this plan (`git switch -c feature/server-phase1-aas-core`). Stay on it.
- **Commit messages must not contain any AI or co-author attribution** (no `Co-Authored-By`, no `Claude-Session`, no "Generated with", no session links). This applies to every commit of this plan, whatever a tool suggests.
- The working tree may contain untracked files that are not part of this work: `.claude/` and `docs/superpowers/plans/2026-09-17-aas-operation-invoke.md`. Never commit them. Stage with explicit paths, `git mv` and `git rm`; never `git add -A` or `git add .`.
- Every Maven run needs `-Dgpg.skip=true`. Do not run `mvn install`. **Always build the whole reactor from the root** (no `-pl` without the full upstream): `~/.m2` contains stale `org.eclipse.slm:aas.clients.*:1.1.0-SNAPSHOT` jars from earlier builds, and a partial build would silently compile against them. A full `mvn clean verify -Dgpg.skip=true` takes about 3.5 minutes and needs Docker (`*IntegrationTest` start BaSyx containers).
- Commit style: `refactor(core): …`, `build: …`, `docs: …`, `docs(clients): …` (as in the existing history).

### Verified facts (checked 2026-12-04 in throwaway worktrees of `a0f30c9`)

**Baseline** (`mvn clean verify -Dgpg.skip=true`): BUILD SUCCESS, Tests run 958, skipped 1 (`aas.test` smoke test). Per module: `aas.clients.core` 482, `aas.clients.aasx-file` 42, `aas.clients.concept-description-repository` 40, `aas.clients.discovery` 44, `aas.clients.shell-registry` 86, `aas.clients.submodel-registry` 53, `aas.clients.submodel-service` 82, `aas.clients.shell-service` 38, `aas.clients.submodel-repository` 43, `aas.clients.shell-repository` 34, `aas.model` 1, `aas.repositories` 12, `aas.test` 1 (skipped); invoker consumer check of `aas.clients.bom`: Passed 1.

**Who references the client packages.** Only `aas.clients/**` (Java sources) and documentation. `aas.model`, `aas.repositories`, `aas.test`, `.github/workflows` and every non-Java file under `aas.clients/` (POMs, resources, `META-INF`) contain no `org.eclipse.slm.aas.clients.*` class name. No class is looked up by name (no `ServiceLoader` files, no Spring `AutoConfiguration.imports`). `aas.model` mentions `org.eclipse.slm.aas.clients.IDTASubmodelTemplates` in a javadoc sentence about the removed old module; that is history and stays.

**Workflows.** `.github/workflows/build.yml` runs `mvn --batch-mode verify "-Dgpg.skip=true"` on the root; `publish-snapshot.yml` runs `mvn --batch-mode deploy -DskipTests …`. Neither names a module or the BOM, so neither changes. Both will build and deploy `aas.core` and `aas.bom` and run the BOM consumer check.

**Inventory of the candidates (spec §2.1), checked import by import, including same-package references without import and javadoc links.** "Pure" means: only `java.*`, Jackson, aas4j and other moved classes.

| Today (`org.eclipse.slm.aas.clients.core.`) | Depends on | Decision |
|---|---|---|
| `valueonly.*` (11: `IdShortPath`, `ValueJson`, `ValueNode`, `ValueOnly`, `ValueOnlyApplier`, `ValueOnlyJackson`, `ValueOnlyJsonModule`, `ValueOnlyMapper`, `ValueOnlyMappingException`, `ValueOnlySerializer`, `XsdValues`) | Jackson, aas4j model, `http.AasJson`, `version.ApiVersion` | move → `core.valueonly` |
| `http.AasJson` | aas4j `JsonMapperFactory`, `valueonly.ValueOnlyJackson` (cycle with `valueonly`: move together) | move → `core.http` |
| `http.IdEncoder` | Jackson, aas4j model, `http.AasJson` | move → `core.http` |
| `http.ModifierChecks` | `modifier.Modifiers` only; it *is* the validation rule set, nothing Feign in it, so no split is needed | move whole → `core.http` |
| `modifier.Modifiers` | – | move → `core.modifier` |
| `version.ApiVersion` | – | move → `core.version` |
| `paging.Page`, `PageRequest`, `PagingMetadata`, `PagedResultDto`, `Pages` | Jackson annotations; `Pages.streamAll` is plain Java | move whole package → `core.paging` |
| `error.Result`, `error.Message` | Jackson annotations | move → `core.error` |
| `operation.OperationRequestValueOnly`, `OperationResultValueOnly` | Jackson, `valueonly`, `async.ExecutionState`, `error.Message` | move → `core.operation` |
| `async.ExecutionState`, `async.BaseOperationResult` | Jackson, `error.Message` | move → `core.async` |
| `attachment.Attachment`, `AttachmentInfo` | – | move → `core.attachment` |
| `query.AasQuery`, `QueryPage`, `QueryResultDto` | Jackson, `http.AasJson`, `paging.PagingMetadata`; no Feign | move whole package → `core.query` |
| `profile.ProfileUri`, `ServiceOperation`, `ServiceProfile` | `version.ApiVersion` | move → `core.profile` |
| `description.ServiceDescription` (not in the candidate list) | Jackson annotations. It is the `GET /description` body, which the server must produce | move → `core.description` |
| `serialization.SerializationFormat` (not in the candidate list) | `version.ApiVersion`. Formats and the per-version AASX media type of `/serialization`, which the server serves | move → `core.serialization` |

Per-service profile and operation enums (today in the client modules, package `org.eclipse.slm.aas.clients.<service>`): `SubmodelServiceOperation`, `SubmodelServiceProfile`, `SubmodelSuperpathProfile` (submodel-service); `AasServiceOperation`, `AasServiceProfile`, `AasSuperpathProfile` (shell-service); `SubmodelRepositoryOperation`, `SubmodelRepositoryProfile`; `AasRepositoryOperation`, `AasRepositoryProfile`; `SubmodelRegistryOperation`, `SubmodelRegistryProfile`; `AasRegistryOperation`, `AasRegistryProfile`; `AasDiscoveryOperation`, `AasDiscoveryProfile`; `AasxFileOperation`, `AasxFileProfile`; `ConceptDescriptionRepositoryOperation`, `ConceptDescriptionRepositoryProfile`. Their imports are only `core.profile.*`, `core.version.ApiVersion`, `java.util.*` and each other (repository → service enums, shell-service → submodel-service enums). The superpath profiles are records that the repository profile enums instantiate, so they must move with them. **The move is clean:** no enum references a client class in code. Three operation enums link a client class in javadoc (`{@link AasServiceClient#submodel(String)}`, `{@link AasRepositoryClient#shell(String)}`, `{@link SubmodelRepositoryClient#submodel(String)}`); they become `{@code …}`. The package-private operation sets (`FULL`, `READ`, …) are used only inside the enums and their `*ProfileTest`s, which move along, so visibility does not change in practice. The client classes and the client-side tests use only public members.

**What stays in `aas.clients.core`** (Feign, HttpClient, client builders/config, client exceptions, or client-only logic): `auth.*`, `client.*`, `spring.*`; `http.AasClientConfig`, `AasDecoder`, `AasFeignClientFactory`, `AasJsonEncoder`, `AttachmentCodec`, `Downloads`, `FeignOptions`, `HttpClients`, `InsecureClient` (Feign/HttpClient); `error.AasClientException` and its seven subclasses, `AasErrorDecoder` (client exceptions, Feign); `async.AsyncResponses` (Feign `Response`), `AsyncHandle` (parses the `Location` header a client receives), `AsyncStatus` (client polling state), `AsyncTimeoutException` (client polling timeout), `BulkResult` (client outcome of a bulk call) — the last four are plain Java but client mechanics, not specification payloads; `profile.ActiveProfiles`, `ProfileSelection`, `DetectionFallback`, `ProfileResolver` (reads `/description` for a client, SLF4J), `ProfileDetectionException`, `OperationNotSupportedByProfileException` (client-side profile enforcement); `description.DescriptionApi` (Feign), `DescriptionClient`; `serialization.SerializationApi` (Feign).

**Tests that move with their classes** (test counts from the baseline): `ApiVersionTest` 3, `ModifiersTest` 3, `ModifierChecksTest` 3, `AttachmentTest` 5, `SerializationFormatTest` 1, `ProfileUriTest` 6 (21); `ValueJsonTest` 22, `ValueNodeTest` 10, `ValueOnlyFixturesTest` 8, `ValueOnlyMapperApplyTest` 65, `ValueOnlyMapperWriteTest` 19, `ValueOnlyTest` 17, `XsdValuesTest` 116, helper `TestElements`, resources `src/test/resources/valueonly/*.json` (5 files), `IdEncoderTest` 12, `PagingTest` 10, `OperationDtoJsonTest` 6, `QueryTest` 5 (290); the per-service `*ProfileTest`s: aasx-file 2, concept-description-repository 3, discovery 6, shell-registry 7, shell-repository 4, shell-service 4, submodel-registry 6, submodel-repository 5, submodel-service 6 (43). None of them uses Feign, WireMock or a client class. **Tests that stay although they touch moved classes:** `http.ValueOnlyJacksonTest` and `http.ValueOnlyFeignTest` (decode through Feign `Response`/WireMock), `async.AsyncResponsesTest`, `profile.ActiveProfilesTest`, `ProfileResolverTest` and their helpers `TestProfile`/`TestOperation`, `SubmodelSuperpathProfileTest` and `AasSuperpathProfileTest` (they build clients against WireMock), all `*ClientProfileTest`s.

**Dry run of this plan.** The shell blocks and every replace/with pair of Tasks 1 – 7 were extracted from this file and executed in order on a fresh worktree of `a0f30c9`: every `old` text matched exactly once, the helper printed 30, 8 and 62 `+ import` lines in Tasks 1, 2 and 3, and the resulting tree was identical to the one that was built and tested below (`mvn clean verify`: BUILD SUCCESS, 958 tests, 1 skipped, BOM consumer check passed).

**Test counts after each task** (measured in the throwaway worktree with exactly the commands of this plan):

| Module | Baseline | After Task 1 | After Task 2 | After Task 3 (final) |
|---|---|---|---|---|
| `aas.core` | – | 21 | 311 | 354 |
| `aas.clients.core` | 482 | 461 | 171 | 171 |
| `aas.clients.aasx-file` | 42 | 42 | 42 | 40 |
| `aas.clients.concept-description-repository` | 40 | 40 | 40 | 37 |
| `aas.clients.discovery` | 44 | 44 | 44 | 38 |
| `aas.clients.shell-registry` | 86 | 86 | 86 | 79 |
| `aas.clients.submodel-registry` | 53 | 53 | 53 | 47 |
| `aas.clients.submodel-service` | 82 | 82 | 82 | 76 |
| `aas.clients.shell-service` | 38 | 38 | 38 | 34 |
| `aas.clients.submodel-repository` | 43 | 43 | 43 | 38 |
| `aas.clients.shell-repository` | 34 | 34 | 34 | 30 |
| `aas.model` | 1 | 1 | 1 | 1 |
| `aas.repositories` | 12 | 12 | 12 | 12 |
| `aas.test` | 1 (skipped) | 1 (skipped) | 1 (skipped) | 1 (skipped) |
| **Total** | **958 / 1 skipped** | **958 / 1** | **958 / 1** | **958 / 1** |

**`aas.core` dependencies.** Derived from the moved classes: Jackson (`jackson-annotations`, `jackson-core`, `jackson-databind`), aas4j model and `aas4j-dataformat-json` (`JsonMapperFactory`, `SimpleAbstractTypeResolverFactory`). One declared dependency, `org.eclipse.digitaltwin.aas4j:aas4j-dataformat-json:${aas.aas4j.version}`, brings all of them (Jackson versions come from the Spring Boot BOM that the root imports, as for the clients today). No declared SLF4J (the only logging class, `ProfileResolver`, stays; `slf4j-api` still arrives transitively through `aas4j-dataformat-core`), no Spring, no Feign, no HttpClient. The root POM adds only test-scoped dependencies (JUnit, AssertJ, `spring-boot-starter-test`), which is what the moved tests need; none of them needs WireMock. Compile-scope tree of `aas.core` (Task 3, Step 6): `aas4j-dataformat-json` → `aas4j-dataformat-core` (`classgraph`, `guava`, `commons-lang3`, `slf4j-api`), Jackson 2.21, `aas4j-model`, `json-schema-validator`; no `io.github.openfeign`, `org.apache.httpcomponents`, `org.springframework`.

**Public API of the client classes.** Unchanged except packages: signatures that use a moved type (`apiVersion()` → `ApiVersion`, `profile(ServiceProfile…)`, `Page<T>`, `PageRequest`, `ValueOnly`, `Modifiers`, `Attachment`, `AasQuery`, `QueryPage<T>`, `OperationResultValueOnly`, `BaseOperationResult`, `AasClientException.getMessages()` → `List<Message>`, `SubmodelRepositoryClient.Builder.profile(SubmodelRepositoryProfile…)`, …) keep their shape; only the type's package changes. No class is renamed, no method changes.

### Decisions

- **Package rule.** A class moved from `org.eclipse.slm.aas.clients.core.<pkg>` keeps its sub-package: `org.eclipse.slm.aas.core.<pkg>` (consumers: "drop `.clients`"). This holds for `http.AasJson`/`IdEncoder`/`ModifierChecks` too, which stay "internal" helpers of the AAS HTTP API (wire JSON, path encoding, query-parameter rules) even though `aas.core` has no HTTP stack; the server will use them the same way. The per-service enums leave their client packages and go to the one package `org.eclipse.slm.aas.core.profile`, next to `ServiceProfile`/`ServiceOperation`/`ProfileUri`; their simple names are unique.
- **All nine services' profiles move**, not only the five the server will serve (AAS repository and service, submodel repository and service, concept descriptions): the profiles are specification data, the repository enums depend on the service enums anyway, and one rule ("all IDTA profiles are in `aas.core.profile`") is easier for consumers than a split by "who serves it".
- **Whole packages move where nothing in them touches Feign** (`valueonly`, `version`, `modifier`, `paging` including `Pages`, `query`, `operation`, `attachment`); **split packages** (`http`, `error`, `async`, `profile`, `description`, `serialization`) move exactly the classes listed above. No class is split; nothing needs new code.
- **Dependencies of the client modules.** `aas.clients.core` declares `aas.core` (compile). The service modules do not declare it: they already reach it through `aas.clients.core`, whose public API exposes the moved types. `aas.clients.core` keeps its explicit `aas4j-dataformat-json` declaration (it uses aas4j directly).
- **Order of the tasks.** Each task leaves a compiling, fully green reactor: Task 1 creates `aas.core` with the dependency-free foundation types; Task 2 moves the ValueOnly/JSON cluster (it needs `ApiVersion`, `Message`, `ExecutionState` from Task 1); Task 3 moves the per-service enums (they need `ServiceProfile`/`ApiVersion`); Task 4 replaces the BOM; Tasks 5 – 6 update the docs; Task 7 records the result in the spec and runs the final checks. The tasks that move code use one helper script (written in Task 1) so that every move uses the same, reviewed commands.
- **`aas.clients.bom` is deleted, not kept as a relocation.** The spec says "replace", 1.1.0 is not released, and only SLM (migrating now) uses the snapshot. `git mv` keeps its history in `aas.bom`. The stale `aas.clients.bom:1.1.0-SNAPSHOT` stays in the snapshot repository; the migration docs warn about it.
- **BOM content.** As before (Feign 13.19, HttpClient 5.6.5/5.4.4, aas4j 2.0.2) plus `aas.core`, `aas.model` and `aas.repositories` at `${project.version}`. `aas.test` is not managed (test helper, not in the spec's list). The server modules are added in their phases.
- **Docs.** `docs/clients/README.md` gets a "Packages" table, `MIGRATION.md` a section "Types in `aas.core`" (old → new package, for SLM code already migrated against the earlier snapshot) and the new BOM coordinates, `MIGRATION-AGENT.md` the BOM coordinates, greps and a `perl` rewrite for consumers. The historical plans and the clients spec under `docs/superpowers/` are not rewritten (they document what was built then); the server spec §2.1 gets the final list.

## File structure

```
pom.xml                                         (modify: modules aas.core first, aas.bom last)
aas.core/pom.xml                                (create: parent org.eclipse.slm:aas, one dependency aas4j-dataformat-json,
                                                  source + javadoc jars)
aas.core/src/main/java/org/eclipse/slm/aas/core/
    async/        BaseOperationResult, ExecutionState                                      (git mv from clients.core)
    attachment/   Attachment, AttachmentInfo                                               (git mv from clients.core)
    description/  ServiceDescription                                                       (git mv from clients.core)
    error/        Message, Result                                                          (git mv from clients.core)
    http/         AasJson, IdEncoder, ModifierChecks                                       (git mv from clients.core)
    modifier/     Modifiers                                                                (git mv from clients.core)
    operation/    OperationRequestValueOnly, OperationResultValueOnly                      (git mv from clients.core)
    paging/       Page, PageRequest, PagedResultDto, Pages, PagingMetadata                 (git mv from clients.core)
    profile/      ProfileUri, ServiceOperation, ServiceProfile                             (git mv from clients.core)
                  the 20 per-service enums/records listed above                            (git mv from the 9 service modules)
    query/        AasQuery, QueryPage, QueryResultDto                                      (git mv from clients.core)
    serialization/SerializationFormat                                                      (git mv from clients.core)
    valueonly/    the 11 ValueOnly classes                                                 (git mv from clients.core)
    version/      ApiVersion                                                               (git mv from clients.core)
aas.core/src/test/java/org/eclipse/slm/aas/core/   the 27 test files listed above          (git mv)
aas.core/src/test/resources/valueonly/          5 JSON fixtures                            (git mv from clients.core)
aas.clients/pom.xml                             (modify: drop module aas.clients.bom and its comment)
aas.clients/aas.clients.core/pom.xml            (modify: add dependency aas.core)
aas.clients/**/src/**/*.java                    (modify: imports only; 3 javadoc links in moved enums)
aas.clients/aas.clients.bom/ → aas.bom/         (git mv; modify pom.xml, consumer pom.xml, verify.groovy)
README.md                                       (modify: modules, BOM coordinates, releasing)
docs/clients/README.md                          (modify: modules, packages, BOM, profiles)
docs/clients/MIGRATION.md                       (modify: BOM, "Types in aas.core", checklist)
docs/clients/MIGRATION-AGENT.md                 (modify: BOM, greps, import rewrite)
docs/superpowers/specs/2026-12-04-aas-server-redesign-design.md   (modify: status, §2.1 final list, §5 phase 1 done)
```

---

## Tasks
### Task 1: Module `aas.core` with the foundation types

**Files:**
- Create: `aas.core/pom.xml`, `/tmp/aas-core-move.sh` (helper, outside the repository, never committed)
- Modify: `pom.xml`, `aas.clients/aas.clients.core/pom.xml`
- Move (`git mv`, package and imports change): from `aas.clients/aas.clients.core/src/{main,test}/java/org/eclipse/slm/aas/clients/core/` to `aas.core/src/{main,test}/java/org/eclipse/slm/aas/core/`: `version/ApiVersion` (+`ApiVersionTest`), `modifier/Modifiers` (+`ModifiersTest`), `http/ModifierChecks` (+`ModifierChecksTest`), `error/Message`, `error/Result`, `attachment/Attachment`, `attachment/AttachmentInfo` (+`AttachmentTest`), `async/ExecutionState`, `async/BaseOperationResult`, `description/ServiceDescription`, `serialization/SerializationFormat` (+`SerializationFormatTest`), `profile/ProfileUri`, `profile/ServiceOperation`, `profile/ServiceProfile` (+`ProfileUriTest`)
- Modify (imports only): every `.java` under `aas.clients/` that uses one of them

These types depend only on `java.*`, Jackson annotations and each other, so they can move first.

- [ ] **Step 1: Create the branch and check the starting point**

```bash
git switch -c feature/server-phase1-aas-core
git status --short
```

Expected: only the untracked `.claude/` and `docs/superpowers/plans/2026-09-17-aas-operation-invoke.md` (if present), nothing modified.

- [ ] **Step 2: Write the move helper**

The tasks 1 – 3 use these four shell functions. Save them as `/tmp/aas-core-move.sh` (outside the repository; it is a tool for this plan, not part of the code base):

```bash
cat > /tmp/aas-core-move.sh <<'EOF'
# Helper functions for moving classes from aas.clients.* to aas.core. Source this file from the repository root.
OLD=org/eclipse/slm/aas/clients
NEW=org/eclipse/slm/aas/core

# mv_class <module dir> <old package path below OLD, e.g. core/valueonly> <new package path below NEW> <ClassName>...
#   git mv ClassName.java from src/main and/or src/test (wherever it exists) and set the new package.
#   Tests are moved only when named explicitly.
mv_class() {
    local module=$1 from=$2 to=$3; shift 3
    local kind name src dst found
    for name in "$@"; do
        found=0
        for kind in main test; do
            src=$module/src/$kind/java/$OLD/$from/$name.java
            [ -f "$src" ] || continue
            found=1
            dst=aas.core/src/$kind/java/$NEW/$to/$name.java
            mkdir -p "$(dirname "$dst")"
            git mv "$src" "$dst"
            perl -pi -e "s/^package [\\w.]+;/package org.eclipse.slm.aas.core.${to//\//.};/" "$dst"
        done
        [ $found = 1 ] || { echo "mv_class: $module/src/*/java/$OLD/$from/$name.java not found" >&2; return 1; }
    done
}

# rewrite <perl substitution>...: applies each substitution to every tracked .java file of aas.core and aas.clients
rewrite() {
    local files
    files=$(git ls-files 'aas.core/*.java' 'aas.clients/*.java')
    local s
    for s in "$@"; do
        echo "$files" | xargs perl -pi -e "$s"
    done
}

# add_import <dir> <fully.qualified.Name>: adds the import to every .java file directly in <dir> that uses the
#   simple name in code or in a javadoc reference ({@link}, {@linkplain}, @see, @throws) and does not import it yet.
#   The import goes before the first non-java import (or before the java imports, or after the package line).
add_import() {
    local dir=$1 fqn=$2 simple=${2##*.} f
    [ -d "$dir" ] || return 0
    for f in "$dir"/*.java; do
        [ -f "$f" ] || continue
        [ "$(basename "$f" .java)" = "$simple" ] && continue
        grep -qE "^import ${fqn//./\\.};" "$f" && continue
        if grep -vE '^\s*(\*|//|/\*)' "$f" | grep -qE "\\b$simple\\b" \
           || grep -qE "(\\{@link(plain)? |@see |@throws )$simple\\b" "$f"; then
            FQN=$fqn perl -0pi -e '
                my $i = "import $ENV{FQN};\n";
                if (/^import (?!java\.|javax\.|static )/m) { s/^(?=import (?!java\.|javax\.|static ))/$i/m }
                elsif (/^import /m) { s/^(?=import )/$i\n/m }
                else { s/^(package [^;]+;\n)/$1\n$i/m }' "$f"
            echo "  + import $fqn -> $f"
        fi
    done
}

# drop_same_package_imports: removes imports of a top-level type from the file's own package in aas.core
drop_same_package_imports() {
    local f pkg
    for f in $(git ls-files 'aas.core/*.java'); do
        pkg=$(perl -ne 'print $1 if /^package ([\w.]+);/' "$f")
        perl -ni -e "print unless /^import \\Q$pkg\\E\\.[A-Z]\\w*;\$/" "$f"
    done
}
EOF
```

Why each function exists:
- `mv_class` keeps the history (`git mv`) and fixes the `package` line; it fails loudly on a typo instead of skipping a class.
- `rewrite` changes every fully qualified reference: `import`, `import static`, javadoc `{@link org.eclipse…}` and code.
- `add_import` handles the files that **stay** in a package that loses classes: they used the moved class without an import (same package) and now need one. It ignores mentions in plain comments, so it adds no unused imports.
- `drop_same_package_imports` removes imports that became same-package imports inside `aas.core` (for example `SubmodelRepositoryProfile` importing `SubmodelServiceOperation` in Task 3). Static imports and nested-type imports (`Modifiers.Level`) are kept.

- [ ] **Step 3: Create `aas.core/pom.xml`**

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

    <artifactId>aas.core</artifactId>
    <packaging>jar</packaging>

    <name>Eclipse SLM AAS SDK Core</name>
    <description>Specification layer of the AAS Part 2 HTTP API, shared by the clients and the server: ValueOnly, AAS JSON, identifier encoding, modifiers, API versions, profiles, paging, results, operations, attachments and query. No HTTP stack.</description>

    <!--
        No Feign, no HttpClient, no Spring: aas.core is what the clients and the server both need.
        Everything that touches the HTTP stack stays in aas.clients.core (or, later, aas.server.*).
    -->
    <dependencies>
        <!-- AAS model and JSON; brings aas4j-model, jackson-databind and jackson-annotations -->
        <dependency>
            <groupId>org.eclipse.digitaltwin.aas4j</groupId>
            <artifactId>aas4j-dataformat-json</artifactId>
            <version>${aas.aas4j.version}</version>
        </dependency>
    </dependencies>

    <!-- Sources and javadoc jars, required by Maven Central (as in aas.model and the client modules) -->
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

- [ ] **Step 4: Register the module and let `aas.clients.core` depend on it**

In the root `pom.xml`, replace

```xml
    <modules>
        <module>aas.clients</module>
```

with

```xml
    <modules>
        <module>aas.core</module>
        <module>aas.clients</module>
```

In `aas.clients/aas.clients.core/pom.xml`, replace

```xml
    <dependencies>
        <!-- HTTP -->
```

with

```xml
    <dependencies>
        <!-- Specification layer shared with the server -->
        <dependency>
            <groupId>org.eclipse.slm</groupId>
            <artifactId>aas.core</artifactId>
            <version>${project.version}</version>
        </dependency>
        <!-- HTTP -->
```

- [ ] **Step 5: Move the foundation types**

Run from the repository root:

```bash
set -e
source /tmp/aas-core-move.sh
CC=aas.clients/aas.clients.core
mv_class $CC core/version       version       ApiVersion ApiVersionTest
mv_class $CC core/modifier      modifier      Modifiers ModifiersTest
mv_class $CC core/http          http          ModifierChecks ModifierChecksTest
mv_class $CC core/error         error         Message Result
mv_class $CC core/attachment    attachment    Attachment AttachmentInfo AttachmentTest
mv_class $CC core/async         async         ExecutionState BaseOperationResult
mv_class $CC core/description   description   ServiceDescription
mv_class $CC core/serialization serialization SerializationFormat SerializationFormatTest
mv_class $CC core/profile       profile       ProfileUri ServiceOperation ServiceProfile ProfileUriTest
rewrite 's/\borg\.eclipse\.slm\.aas\.clients\.core\.(version|modifier|attachment)\b/org.eclipse.slm.aas.core.$1/g' \
        's/\borg\.eclipse\.slm\.aas\.clients\.core\.(http\.ModifierChecks|error\.(Message|Result)|async\.(ExecutionState|BaseOperationResult)|description\.ServiceDescription|serialization\.SerializationFormat|profile\.(ProfileUri|ServiceOperation|ServiceProfile))\b/org.eclipse.slm.aas.core.$1/g'
for k in main test; do
    D=$CC/src/$k/java/org/eclipse/slm/aas/clients/core
    add_import $D/http          org.eclipse.slm.aas.core.http.ModifierChecks
    add_import $D/error         org.eclipse.slm.aas.core.error.Message
    add_import $D/error         org.eclipse.slm.aas.core.error.Result
    add_import $D/async         org.eclipse.slm.aas.core.async.ExecutionState
    add_import $D/async         org.eclipse.slm.aas.core.async.BaseOperationResult
    add_import $D/description   org.eclipse.slm.aas.core.description.ServiceDescription
    add_import $D/serialization org.eclipse.slm.aas.core.serialization.SerializationFormat
    add_import $D/profile       org.eclipse.slm.aas.core.profile.ProfileUri
    add_import $D/profile       org.eclipse.slm.aas.core.profile.ServiceOperation
    add_import $D/profile       org.eclipse.slm.aas.core.profile.ServiceProfile
done
drop_same_package_imports
find aas.clients -type d -empty -delete
set +e
```

Expected: no error, and exactly 30 `+ import` lines:
- `error.Message` → `AasClientException`, `AasErrorDecoder` and the seven exception subclasses (`BadRequestException`, `ConflictException`, `ForbiddenException`, `NotFoundException`, `NotImplementedException`, `ServerErrorException`, `UnauthorizedException`), and `AasErrorDecoderTest`; `error.Result` → `AasErrorDecoder`;
- `async.ExecutionState` → `AsyncResponses`, `AsyncResponsesTest`; `async.BaseOperationResult` → `AsyncResponses`, `AsyncStatus`, `AsyncResponsesTest`;
- `description.ServiceDescription` → `DescriptionApi`, `DescriptionClient`;
- `serialization.SerializationFormat` → `SerializationApi` (javadoc `{@link}`), `SerializationApiTest`;
- `profile.ProfileUri` → `ProfileResolver`, `ActiveProfilesTest`; `profile.ServiceOperation` → `ActiveProfiles`, `OperationNotSupportedByProfileException`, `TestOperation`; `profile.ServiceProfile` → `ActiveProfiles`, `OperationNotSupportedByProfileException`, `ProfileResolver`, `ProfileSelection`, `TestProfile`.

`git status --short` shows the moves as `R`/`RM` and the modified client files as `M`.

- [ ] **Step 6: Compile everything**

Run: `mvn -B -q clean test-compile -Dgpg.skip=true -Dinvoker.skip=true 2>&1 | grep -E 'ERROR|BUILD' | head -20`
Expected: no output (`-q` prints nothing on success).

- [ ] **Step 7: Check that no old reference to the moved types is left**

```bash
grep -rnE 'org\.eclipse\.slm\.aas\.clients\.core\.(version|modifier|attachment)\b|org\.eclipse\.slm\.aas\.clients\.core\.(http\.ModifierChecks|error\.(Message|Result)|async\.(ExecutionState|BaseOperationResult)|description\.ServiceDescription|serialization\.SerializationFormat|profile\.(ProfileUri|ServiceOperation|ServiceProfile))\b' \
    --include='*.java' --include='*.xml' --include='*.properties' --include='*.json' --include='*.imports' aas.core aas.clients
```

Expected: no output.

- [ ] **Step 8: Run the full build**

```bash
mvn -B clean verify -Dgpg.skip=true > /tmp/aas-build.log 2>&1; grep -E 'BUILD|Tests run: [0-9]+, Failures: [0-9]+, Errors: [0-9]+, Skipped: [0-9]+$' /tmp/aas-build.log | awk -F'[:,]' '/Tests run/ {r+=$2; s+=$8} /BUILD/ {print} END {print "total", r, "skipped", s}'
for d in aas.core aas.clients/aas.clients.* aas.model aas.repositories aas.test; do [ -d $d/target/surefire-reports ] && printf '%-50s %s\n' $d "$(perl -ne '$t+=$1 if /<testsuite\b[^>]*\btests="(\d+)"/; END{print $t+0}' $d/target/surefire-reports/TEST-*.xml)"; done
```

Expected: `[INFO] BUILD SUCCESS`, `total 958 skipped 1`, and the column "After Task 1" of the table in the context section (`aas.core` 21, `aas.clients.core` 461, every other module unchanged).

- [ ] **Step 9: Commit**

```bash
git add pom.xml aas.core/pom.xml
git add -u aas.clients aas.core
git status --short
git commit -m "refactor(core): Add aas.core with the API version, modifiers, results, profiles and other foundation types"
```

`git status --short` before the commit must show no ` M` (unstaged) line and no `??` line except `.claude/` and the unrelated plan.

---

### Task 2: Move ValueOnly, AAS JSON, identifier encoding, paging, operations and query

**Files:**
- Move: `valueonly/*` (11 classes; tests `TestElements`, `ValueJsonTest`, `ValueNodeTest`, `ValueOnlyFixturesTest`, `ValueOnlyMapperApplyTest`, `ValueOnlyMapperWriteTest`, `ValueOnlyTest`, `XsdValuesTest`), `src/test/resources/valueonly/` (5 JSON files), `http/AasJson`, `http/IdEncoder` (+`IdEncoderTest`), `paging/*` (5 classes, `PagingTest`), `operation/*` (2 classes, `OperationDtoJsonTest`), `query/*` (3 classes, `QueryTest`) — from `aas.clients.core` to `aas.core`, same sub-packages
- Modify (imports only): the client files that use them

`AasJson` and `ValueOnlyJackson` reference each other, and `IdEncoder`, `ValueOnlyMapper`, `AasQuery`, `QueryResultDto` and the tests use `AasJson`; so this cluster moves in one step.

- [ ] **Step 1: Move**

```bash
set -e
source /tmp/aas-core-move.sh
CC=aas.clients/aas.clients.core
mv_class $CC core/valueonly valueonly IdShortPath ValueJson ValueNode ValueOnly ValueOnlyApplier ValueOnlyJackson \
    ValueOnlyJsonModule ValueOnlyMapper ValueOnlyMappingException ValueOnlySerializer XsdValues \
    TestElements ValueJsonTest ValueNodeTest ValueOnlyFixturesTest ValueOnlyMapperApplyTest ValueOnlyMapperWriteTest \
    ValueOnlyTest XsdValuesTest
mv_class $CC core/http      http      AasJson IdEncoder IdEncoderTest
mv_class $CC core/paging    paging    Page PageRequest PagedResultDto Pages PagingMetadata PagingTest
mv_class $CC core/operation operation OperationRequestValueOnly OperationResultValueOnly OperationDtoJsonTest
mv_class $CC core/query     query     AasQuery QueryPage QueryResultDto QueryTest
mkdir -p aas.core/src/test/resources
git mv $CC/src/test/resources/valueonly aas.core/src/test/resources/valueonly
rewrite 's/\borg\.eclipse\.slm\.aas\.clients\.core\.(valueonly|paging|operation|query)\b/org.eclipse.slm.aas.core.$1/g' \
        's/\borg\.eclipse\.slm\.aas\.clients\.core\.(http\.(AasJson|IdEncoder))\b/org.eclipse.slm.aas.core.$1/g'
for k in main test; do
    D=$CC/src/$k/java/org/eclipse/slm/aas/clients/core
    add_import $D/http org.eclipse.slm.aas.core.http.AasJson
    add_import $D/http org.eclipse.slm.aas.core.http.IdEncoder
done
drop_same_package_imports
find aas.clients -type d -empty -delete
set +e
```

Expected: exactly 8 `+ import` lines, all `org.eclipse.slm.aas.core.http.AasJson`: main `AasDecoder` and `AasJsonEncoder` (javadoc `{@link AasJson#create()}`), `AasFeignClientFactory`, `AttachmentCodec`, `Downloads`, `FeignOptions`; tests `HttpClientsTest`, `ValueOnlyJacksonTest`. The regex `http\.AasJson\b` does not touch `http.AasJsonEncoder`. `aas.clients/aas.clients.core/src/test/resources` no longer exists.

- [ ] **Step 2: Compile everything**

Run: `mvn -B -q clean test-compile -Dgpg.skip=true -Dinvoker.skip=true 2>&1 | grep -E 'ERROR|BUILD' | head -20`
Expected: no output.

- [ ] **Step 3: Check for old references**

```bash
grep -rnE 'org\.eclipse\.slm\.aas\.clients\.core\.(valueonly|paging|operation|query)\b|org\.eclipse\.slm\.aas\.clients\.core\.http\.(AasJson|IdEncoder)\b' \
    --include='*.java' --include='*.xml' --include='*.properties' --include='*.json' --include='*.imports' aas.core aas.clients
grep -rn 'valueonly/' aas.clients --include='*.java'
```

Expected: no output from either command (the fixtures are loaded as `/valueonly/<name>` by `TestElements`, which moved with them).

- [ ] **Step 4: Run the full build**

Run the two commands of Task 1, Step 8.
Expected: `BUILD SUCCESS`, `total 958 skipped 1`, column "After Task 2" (`aas.core` 311, `aas.clients.core` 171, other modules unchanged).

- [ ] **Step 5: Commit**

```bash
git add -u aas.clients aas.core
git status --short
git commit -m "refactor(core): Move ValueOnly, AAS JSON, id encoding, paging, operations and query to aas.core"
```

---

### Task 3: Move the per-service profile and operation enums

**Files:**
- Move to `aas.core/src/main/java/org/eclipse/slm/aas/core/profile/` (package `org.eclipse.slm.aas.core.profile`), from `aas.clients/aas.clients.<module>/src/main/java/org/eclipse/slm/aas/clients/<package>/`:

| Module (`<package>`) | Classes | Test moved to `aas.core/src/test/java/org/eclipse/slm/aas/core/profile/` |
|---|---|---|
| `submodel-service` (`submodelservice`) | `SubmodelServiceOperation`, `SubmodelServiceProfile`, `SubmodelSuperpathProfile` | `SubmodelServiceProfileTest` |
| `shell-service` (`shellservice`) | `AasServiceOperation`, `AasServiceProfile`, `AasSuperpathProfile` | `AasServiceProfileTest` |
| `submodel-repository` (`submodelrepository`) | `SubmodelRepositoryOperation`, `SubmodelRepositoryProfile` | `SubmodelRepositoryProfileTest` |
| `shell-repository` (`shellrepository`) | `AasRepositoryOperation`, `AasRepositoryProfile` | `AasRepositoryProfileTest` |
| `submodel-registry` (`submodelregistry`) | `SubmodelRegistryOperation`, `SubmodelRegistryProfile` | `SubmodelRegistryProfileTest` |
| `shell-registry` (`shellregistry`) | `AasRegistryOperation`, `AasRegistryProfile` | `AasRegistryProfileTest` |
| `discovery` (`discovery`) | `AasDiscoveryOperation`, `AasDiscoveryProfile` | `AasDiscoveryProfileTest` |
| `aasx-file` (`aasxfile`) | `AasxFileOperation`, `AasxFileProfile` | `AasxFileProfileTest` |
| `concept-description-repository` (`conceptdescriptionrepository`) | `ConceptDescriptionRepositoryOperation`, `ConceptDescriptionRepositoryProfile` | `ConceptDescriptionRepositoryProfileTest` |

- Stay: `SubmodelSuperpathProfileTest`, `AasSuperpathProfileTest` and every `*ClientProfileTest` (they build clients against WireMock).
- Modify: the three moved operation enums (javadoc links), and the client classes and tests that used the enums from their own package (imports).

- [ ] **Step 1: Move and rewrite**

```bash
set -e
source /tmp/aas-core-move.sh
C=aas.clients/aas.clients
mv_class $C.submodel-service               submodelservice              profile SubmodelServiceOperation SubmodelServiceProfile SubmodelSuperpathProfile SubmodelServiceProfileTest
mv_class $C.shell-service                  shellservice                 profile AasServiceOperation AasServiceProfile AasSuperpathProfile AasServiceProfileTest
mv_class $C.submodel-repository            submodelrepository           profile SubmodelRepositoryOperation SubmodelRepositoryProfile SubmodelRepositoryProfileTest
mv_class $C.shell-repository               shellrepository              profile AasRepositoryOperation AasRepositoryProfile AasRepositoryProfileTest
mv_class $C.submodel-registry              submodelregistry             profile SubmodelRegistryOperation SubmodelRegistryProfile SubmodelRegistryProfileTest
mv_class $C.shell-registry                 shellregistry                profile AasRegistryOperation AasRegistryProfile AasRegistryProfileTest
mv_class $C.discovery                      discovery                    profile AasDiscoveryOperation AasDiscoveryProfile AasDiscoveryProfileTest
mv_class $C.aasx-file                      aasxfile                     profile AasxFileOperation AasxFileProfile AasxFileProfileTest
mv_class $C.concept-description-repository conceptdescriptionrepository profile ConceptDescriptionRepositoryOperation ConceptDescriptionRepositoryProfile ConceptDescriptionRepositoryProfileTest
NAMES='SubmodelServiceOperation|SubmodelServiceProfile|SubmodelSuperpathProfile|AasServiceOperation|AasServiceProfile|AasSuperpathProfile|SubmodelRepositoryOperation|SubmodelRepositoryProfile|AasRepositoryOperation|AasRepositoryProfile|SubmodelRegistryOperation|SubmodelRegistryProfile|AasRegistryOperation|AasRegistryProfile|AasDiscoveryOperation|AasDiscoveryProfile|AasxFileOperation|AasxFileProfile|ConceptDescriptionRepositoryOperation|ConceptDescriptionRepositoryProfile'
rewrite "s/\\borg\\.eclipse\\.slm\\.aas\\.clients\\.(?:submodelservice|shellservice|submodelrepository|shellrepository|submodelregistry|shellregistry|discovery|aasxfile|conceptdescriptionrepository)\\.($NAMES)\\b/org.eclipse.slm.aas.core.profile.\$1/g"
# The moved operation enums linked client classes in their javadoc; aas.core cannot see them
perl -pi -e 's/\{\@link (AasServiceClient|AasRepositoryClient|SubmodelRepositoryClient)#(\w+)\(String\)\}/{\@code $1.$2(String)}/g' \
    aas.core/src/main/java/org/eclipse/slm/aas/core/profile/AasServiceOperation.java \
    aas.core/src/main/java/org/eclipse/slm/aas/core/profile/AasRepositoryOperation.java \
    aas.core/src/main/java/org/eclipse/slm/aas/core/profile/SubmodelRepositoryOperation.java
add_imports_for() { # <module suffix> <package> <ClassName>...
    local m=$1 p=$2 k n; shift 2
    for k in main test; do
        for n in "$@"; do
            add_import $C.$m/src/$k/java/org/eclipse/slm/aas/clients/$p org.eclipse.slm.aas.core.profile.$n
        done
    done
}
add_imports_for submodel-service               submodelservice              SubmodelServiceOperation SubmodelServiceProfile SubmodelSuperpathProfile
add_imports_for shell-service                  shellservice                 AasServiceOperation AasServiceProfile AasSuperpathProfile
add_imports_for submodel-repository            submodelrepository           SubmodelRepositoryOperation SubmodelRepositoryProfile
add_imports_for shell-repository               shellrepository              AasRepositoryOperation AasRepositoryProfile
add_imports_for submodel-registry              submodelregistry             SubmodelRegistryOperation SubmodelRegistryProfile
add_imports_for shell-registry                 shellregistry                AasRegistryOperation AasRegistryProfile
add_imports_for discovery                      discovery                    AasDiscoveryOperation AasDiscoveryProfile
add_imports_for aasx-file                      aasxfile                     AasxFileOperation AasxFileProfile
add_imports_for concept-description-repository conceptdescriptionrepository ConceptDescriptionRepositoryOperation ConceptDescriptionRepositoryProfile
drop_same_package_imports
find aas.clients -type d -empty -delete
set +e
```

Expected: no error and exactly 62 `+ import` lines, all in files of the nine service packages: each `*Client` (its own operation and profile enum, plus `SubmodelSuperpathProfile`/`AasSuperpathProfile` in `SubmodelServiceClient`/`AasServiceClient`), and the tests that stay (`*ClientProfileTest`, `*ClientFactoryTest`, `*ClientIntegrationTest`, `*ClientRequestTest`, `AasxFileClientAsyncTest`, `SubmodelEndpointsTest`, `AasEndpointsTest`, `SubmodelSuperpathProfileTest`, `AasSuperpathProfileTest`).

Then confirm the javadoc fix:

Run: `grep -n 'Client' aas.core/src/main/java/org/eclipse/slm/aas/core/profile/{AasServiceOperation,AasRepositoryOperation,SubmodelRepositoryOperation}.java`
Expected: only `{@code …}` mentions, e.g. `{@code AasServiceClient.submodel(String)}`, `{@code AasRepositoryClient.shell(String)}`, `{@code SubmodelRepositoryClient.submodel(String)}` and the existing `{@code SubmodelServiceClient}`/`{@code AasServiceClient}`; no `{@link`.

- [ ] **Step 2: Compile everything**

Run: `mvn -B -q clean test-compile -Dgpg.skip=true -Dinvoker.skip=true 2>&1 | grep -E 'ERROR|BUILD' | head -20`
Expected: no output.

- [ ] **Step 3: Check for old references**

```bash
grep -rnE "org\.eclipse\.slm\.aas\.clients\.[a-z]+\.(SubmodelServiceOperation|SubmodelServiceProfile|SubmodelSuperpathProfile|AasServiceOperation|AasServiceProfile|AasSuperpathProfile|SubmodelRepositoryOperation|SubmodelRepositoryProfile|AasRepositoryOperation|AasRepositoryProfile|SubmodelRegistryOperation|SubmodelRegistryProfile|AasRegistryOperation|AasRegistryProfile|AasDiscoveryOperation|AasDiscoveryProfile|AasxFileOperation|AasxFileProfile|ConceptDescriptionRepositoryOperation|ConceptDescriptionRepositoryProfile)\b" \
    --include='*.java' --include='*.xml' --include='*.properties' aas.core aas.clients
grep -rn 'org.eclipse.slm.aas.clients' aas.core
```

Expected: no output from either command (`aas.core` mentions no client package at all).

- [ ] **Step 4: Run the full build**

Run the two commands of Task 1, Step 8.
Expected: `BUILD SUCCESS`, `total 958 skipped 1`, column "After Task 3 (final)" of the table (`aas.core` 354; `aas.clients.aasx-file` 40, `concept-description-repository` 37, `discovery` 38, `shell-registry` 79, `submodel-registry` 47, `submodel-service` 76, `shell-service` 34, `submodel-repository` 38, `shell-repository` 30).

- [ ] **Step 5: Check that the javadoc of `aas.core` builds without broken references**

Run: `sed -n '/Building Eclipse SLM AAS SDK Core/,/Building Eclipse SLM/p' /tmp/aas-build.log | grep -iE 'reference not found|error:' | head`
Expected: no output (the javadoc jar was built in Step 4; with `doclint` none only broken references would be reported). One warning is known and harmless: `ValueNode.java: warning: Tag @throws cannot be used in class documentation` — it was already reported for `aas.clients.core` before the move.

- [ ] **Step 6: Check the dependencies of `aas.core`**

```bash
mvn -B -q dependency:tree -Dgpg.skip=true -pl aas.core -Dscope=compile -DoutputFile=/tmp/aas-core-tree.txt
cat /tmp/aas-core-tree.txt
grep -E 'openfeign|httpcomponents|springframework' /tmp/aas-core-tree.txt
```

Expected: the tree starts with `org.eclipse.slm:aas.core:jar:1.1.0-SNAPSHOT`; its only direct child is `org.eclipse.digitaltwin.aas4j:aas4j-dataformat-json:jar:2.0.2:compile`, below which are `aas4j-dataformat-core` (with `classgraph`, `guava`, `commons-lang3`, `slf4j-api`), `jackson-annotations`, `jackson-databind`, `jackson-core`, `aas4j-model` and `json-schema-validator` — exactly what `aas.clients.core` already got through aas4j. The `grep` prints nothing. (`-pl aas.core` alone is safe here: `aas.core` has no reactor dependency.)

- [ ] **Step 7: Commit**

```bash
git add -u aas.clients aas.core
git status --short
git commit -m "refactor(core): Move the profile and operation enums of all services to aas.core"
```

---
### Task 4: Replace `aas.clients.bom` with the root-level `aas.bom`

**Files:**
- Move: `aas.clients/aas.clients.bom/` → `aas.bom/` (`git mv`; `pom.xml`, `src/it/settings.xml`, `src/it/spring-cloud-consumer/{pom.xml,invoker.properties,verify.groovy}`)
- Modify: `aas.bom/pom.xml`, `aas.bom/src/it/spring-cloud-consumer/pom.xml`, `aas.bom/src/it/spring-cloud-consumer/verify.groovy`, `aas.clients/pom.xml`, `pom.xml`

The BOM stays parentless (spec §2 of the clients spec: importing it must not import the Spring BOMs of the root). It is aggregated by the root now. The consumer check is extended first, so that it fails until the BOM manages the new artifacts.

- [ ] **Step 1: Move the directory and re-wire the aggregators**

```bash
git mv aas.clients/aas.clients.bom aas.bom
rm -rf aas.clients/aas.clients.bom   # an old target/ may be left behind
```

In `aas.clients/pom.xml`, delete

```xml
    <!--
        aas.clients.bom is aggregated here but deliberately does not inherit from this POM (see its pom.xml).
    -->
```

and the line

```xml
        <module>aas.clients.bom</module>
```

and replace

```xml
        pom-packaged projects, so this POM and the BOM attach nothing.
```

with

```xml
        pom-packaged projects, so this POM attaches nothing.
```

In the root `pom.xml`, replace

```xml
        <module>aas.test</module>
    </modules>
```

with

```xml
        <module>aas.test</module>
        <module>aas.bom</module>
    </modules>
```

The `<modules>` of the root are now `aas.core`, `aas.clients`, `aas.model`, `aas.repositories`, `aas.test`, `aas.bom`.

In `aas.bom/pom.xml`, replace

```xml
        root POM imports the Spring Boot and Spring Cloud BOMs. It is aggregated by aas.clients/pom.xml but does not
```

with

```xml
        root POM imports the Spring Boot and Spring Cloud BOMs. It is aggregated by the root pom.xml but does not
```

and

```xml
    <artifactId>aas.clients.bom</artifactId>
```

with

```xml
    <artifactId>aas.bom</artifactId>
```

and

```xml
    <name>Eclipse SLM AAS SDK Clients - BOM</name>
    <description>Bill of materials for the AAS SDK client modules, including the Feign and HttpClient 5 versions they need.</description>
```

with

```xml
    <name>Eclipse SLM AAS SDK - BOM</name>
    <description>Bill of materials for the AAS SDK modules (core, clients, model, repositories), including the Feign, HttpClient 5 and AAS4J versions they need.</description>
```

- [ ] **Step 2: Extend the consumer check**

In `aas.bom/src/it/spring-cloud-consumer/pom.xml`, replace

```xml
    <!-- A consumer as the README describes it: aas.clients.bom first, then the Spring Boot and Spring Cloud BOMs. -->
```

with

```xml
    <!-- A consumer as the README describes it: aas.bom first, then the Spring Boot and Spring Cloud BOMs. -->
```

and

```xml
                <artifactId>aas.clients.bom</artifactId>
```

with

```xml
                <artifactId>aas.bom</artifactId>
```

and

```xml
    <dependencies>
        <dependency>
            <groupId>org.eclipse.slm</groupId>
            <artifactId>aas.clients.submodel-repository</artifactId>
        </dependency>
        <dependency>
            <groupId>org.eclipse.slm</groupId>
            <artifactId>aas.clients.concept-description-repository</artifactId>
        </dependency>
```

with

```xml
    <dependencies>
        <dependency>
            <groupId>org.eclipse.slm</groupId>
            <artifactId>aas.core</artifactId>
        </dependency>
        <dependency>
            <groupId>org.eclipse.slm</groupId>
            <artifactId>aas.clients.submodel-repository</artifactId>
        </dependency>
        <dependency>
            <groupId>org.eclipse.slm</groupId>
            <artifactId>aas.clients.concept-description-repository</artifactId>
        </dependency>
        <dependency>
            <groupId>org.eclipse.slm</groupId>
            <artifactId>aas.model</artifactId>
        </dependency>
        <dependency>
            <groupId>org.eclipse.slm</groupId>
            <artifactId>aas.repositories</artifactId>
        </dependency>
```

In `aas.bom/src/it/spring-cloud-consumer/verify.groovy`, replace

```groovy
// Asserts the versions that a consumer importing aas.clients.bom before the Spring BOMs gets.
```

with

```groovy
// Asserts the versions that a consumer importing aas.bom before the Spring BOMs gets.
```

and

```groovy
expect('aas.clients.submodel-repository', bomVersion)
expect('aas.clients.concept-description-repository', bomVersion)
```

with

```groovy
['aas.core', 'aas.clients.submodel-repository', 'aas.clients.concept-description-repository', 'aas.model', 'aas.repositories'].each { expect(it, bomVersion) }
```

- [ ] **Step 3: Run the check to verify it fails**

`aas.bom` has no reactor dependency, so building it alone is safe.

Run: `mvn -B clean verify -Dgpg.skip=true -pl aas.bom 2>&1 | grep -E 'Passed|BUILD'; grep -m3 "is missing" aas.bom/target/it/spring-cloud-consumer/build.log`
Expected: `Passed: 0, Failed: 1`, `BUILD FAILURE`, and in the consumer log `'dependencies.dependency.version' for org.eclipse.slm:aas.core:jar is missing.` (likewise `aas.model`, `aas.repositories`).

- [ ] **Step 4: Manage `aas.core`, `aas.model` and `aas.repositories`**

In `aas.bom/pom.xml`, replace

```xml
            <!-- AAS SDK clients -->
            <dependency>
                <groupId>org.eclipse.slm</groupId>
                <artifactId>aas.clients.core</artifactId>
```

with

```xml
            <!-- AAS SDK: specification layer -->
            <dependency>
                <groupId>org.eclipse.slm</groupId>
                <artifactId>aas.core</artifactId>
                <version>${project.version}</version>
            </dependency>
            <!-- AAS SDK clients -->
            <dependency>
                <groupId>org.eclipse.slm</groupId>
                <artifactId>aas.clients.core</artifactId>
```

and

```xml
                <artifactId>aas.clients.concept-description-repository</artifactId>
                <version>${project.version}</version>
            </dependency>
```

with

```xml
                <artifactId>aas.clients.concept-description-repository</artifactId>
                <version>${project.version}</version>
            </dependency>
            <!-- AAS SDK: model and (until the server modules replace it) repositories -->
            <dependency>
                <groupId>org.eclipse.slm</groupId>
                <artifactId>aas.model</artifactId>
                <version>${project.version}</version>
            </dependency>
            <dependency>
                <groupId>org.eclipse.slm</groupId>
                <artifactId>aas.repositories</artifactId>
                <version>${project.version}</version>
            </dependency>
```

and

```xml
            <!-- aas4j: the clients' model types -->
```

with

```xml
            <!-- aas4j: the model types of core and clients -->
```

The Feign, HttpClient 5 and aas4j entries, the properties, the publishing plugins and the invoker configuration stay as they are.

- [ ] **Step 5: Run the check to verify it passes**

Run: `mvn -B clean verify -Dgpg.skip=true -pl aas.bom 2>&1 | grep -E 'Passed|BUILD'; grep "Managed versions" aas.bom/target/it/spring-cloud-consumer/build.log`
Expected: `Passed: 1, Failed: 0` (twice: `run` and `verify`), `BUILD SUCCESS`, and

```
Managed versions: [aas.core:1.1.0-SNAPSHOT, aas.clients.submodel-repository:1.1.0-SNAPSHOT, aas.clients.concept-description-repository:1.1.0-SNAPSHOT, aas.model:1.1.0-SNAPSHOT, aas.repositories:1.1.0-SNAPSHOT, feign-core:13.19, feign-jackson:13.19, feign-slf4j:13.19, feign-hc5:13.19, feign-form:13.19, httpclient5:5.6.5, aas4j-dataformat-json:2.0.2]
```

- [ ] **Step 6: Check that nothing in the build still names the old BOM**

Run: `grep -rn 'aas.clients.bom' --include=pom.xml --include='*.groovy' --include='*.yml' --include='*.properties' . | grep -v '/target/'`
Expected: no output.

- [ ] **Step 7: Run the full build**

Run the two commands of Task 1, Step 8, then `grep -E 'Reactor Summary' -A 20 /tmp/aas-build.log | grep -E 'BOM|Core'`.
Expected: `BUILD SUCCESS`, `total 958 skipped 1`, the counts of the column "After Task 3 (final)", and the reactor lists `Eclipse SLM AAS SDK Core` first after the root and `Eclipse SLM AAS SDK - BOM` last, both `SUCCESS`.

- [ ] **Step 8: Commit**

```bash
git add pom.xml aas.clients/pom.xml
git add -u aas.bom aas.clients
git status --short
git commit -m "build: Replace aas.clients.bom with aas.bom, which also manages aas.core, aas.model and aas.repositories"
```

---
### Task 5: Clients guide and root README

**Files:**
- Modify: `docs/clients/README.md`, `README.md`

The guide describes the module layout, packages and BOM for users of the snapshot; the root README lists the modules and shows the BOM import. Wording follows the existing style (short sentences, tables, code in backticks).

- [ ] **Step 1: Edit `docs/clients/README.md`**

Apply these 11 replacements (each old text occurs exactly once):

1. *Introduction.* Replace

```markdown
One Maven module per service, all built on `aas.clients.core`.
```

with

```markdown
One Maven module per service, all built on `aas.clients.core`, which in turn builds on `aas.core`: the specification types that the clients share with the AAS server of this SDK.
```

2. *Modules table.* Replace

```markdown
| `aas.clients.core` | shared configuration, errors, paging, ValueOnly, auth | – | – | – |
```

with

```markdown
| `aas.core` | specification types: API versions, profiles, ValueOnly, paging, modifiers, `Result` messages, operation, attachment and query types | – | – | – |
| `aas.clients.core` | shared client configuration, exceptions, auth, HTTP transport; brings `aas.core` | – | – | – |
```

3. *Package sentence.* Replace

```markdown
All packages start with `org.eclipse.slm.aas.clients.`.
```

with

```markdown
The client packages start with `org.eclipse.slm.aas.clients.`; the shared types are in `org.eclipse.slm.aas.core.` (see [Packages of the shared types](#packages-of-the-shared-types)).
```

4. *New subsection "Packages of the shared types" at the end of "Modules".* Replace

```markdown
There is no dependency on BaSyx client libraries.
```

with

```markdown
There is no dependency on BaSyx client libraries.

### Packages of the shared types

`aas.core` holds the types that the clients and the AAS server share.
Every client module brings it in; you do not declare it.

| Package (`org.eclipse.slm.aas.core.`) | Types |
|---|---|
| `version` | `ApiVersion` |
| `profile` | `ServiceProfile`, `ServiceOperation`, `ProfileUri`, the profile and operation enums of every service (`SubmodelRepositoryProfile`, `SubmodelRepositoryOperation`, `AasRegistryProfile`, ...), `SubmodelSuperpathProfile`, `AasSuperpathProfile` |
| `valueonly` | `ValueOnly`, `ValueNode`, `ValueOnlyMapper`, `IdShortPath`, `ValueOnlyMappingException`, ... |
| `paging` | `Page`, `PageRequest`, `Pages` |
| `modifier` | `Modifiers` (with `Level` and `Extent`) |
| `query` | `AasQuery`, `QueryPage` |
| `operation` | `OperationRequestValueOnly`, `OperationResultValueOnly` |
| `async` | `ExecutionState`, `BaseOperationResult` |
| `attachment` | `Attachment`, `AttachmentInfo` |
| `error` | `Result`, `Message` (the error body of the API) |
| `description` | `ServiceDescription` |
| `serialization` | `SerializationFormat` |

The client-side types stay in `org.eclipse.slm.aas.clients.core.`: the exceptions (`error.AasClientException` and its subclasses), `profile.ActiveProfiles`, `ProfileSelection`, `DetectionFallback`, `ProfileDetectionException` and `OperationNotSupportedByProfileException`, `async.AsyncHandle`, `AsyncStatus`, `BulkResult` and `AsyncTimeoutException`, and the packages `auth`, `client`, `http` and `spring`.
```

5. *BOM sentence.* Replace

```markdown
Import the BOM `aas.clients.bom` and declare the client modules without versions:
```

with

```markdown
Import the BOM `aas.bom` and declare the client modules without versions:
```

6. *BOM snippet.* Replace

```markdown
            <artifactId>aas.clients.bom</artifactId>
```

with

```markdown
            <artifactId>aas.bom</artifactId>
```

7. *BOM content.* Replace

```markdown
- the ten client modules;
```

with

```markdown
- `aas.core`, the ten client modules, `aas.model` and `aas.repositories`;
```

8. *Import order.* Replace

```markdown
Import `aas.clients.bom` before it, otherwise you get Feign 13.17.
```

with

```markdown
Import `aas.bom` before it, otherwise you get Feign 13.17.
```

9. *Consumer check path.* Replace

```markdown
The build of this repository checks the order with a consumer project (`aas.clients/aas.clients.bom/src/it/`).
```

with

```markdown
The build of this repository checks the order with a consumer project (`aas.bom/src/it/`).
```

10. *Profiles.* Replace

```markdown
Each module has a profile enum (`SubmodelRepositoryProfile.SSP_002_V3_1`, `AasRegistryProfile.SSP_001_V3_0`, ...) and an operation enum (`SubmodelRepositoryOperation.POST_SUBMODEL`, ...).
```

with

```markdown
Each service has a profile enum (`SubmodelRepositoryProfile.SSP_002_V3_1`, `AasRegistryProfile.SSP_001_V3_0`, ...) and an operation enum (`SubmodelRepositoryOperation.POST_SUBMODEL`, ...), all in `org.eclipse.slm.aas.core.profile`.
```

11. *ValueOnly.* Replace

```markdown
ValueOnly (the "Value" format of IDTA-01001/01002) is handled in core, because AAS4J has no support for it.
```

with

```markdown
ValueOnly (the "Value" format of IDTA-01001/01002) is handled in `aas.core`, because AAS4J has no support for it.
```

- [ ] **Step 2: Edit `README.md`**

Apply these 6 replacements (each old text occurs exactly once):

1. *Module `aas.core`.* Replace

```markdown
- `aas.model` – Shared model classes for working with AAS.
```

with

```markdown
- `aas.core` – Specification layer shared by the clients and the server: API versions, profiles, ValueOnly, AAS JSON, paging, modifiers, results; no HTTP stack.
- `aas.model` – Shared model classes for working with AAS.
```

2. *Module `aas.clients.core`.* Replace

```markdown
  - `aas.clients.core` – shared configuration, errors, paging, ValueOnly and authentication;
```

with

```markdown
  - `aas.clients.core` – shared client configuration, exceptions, HTTP transport and authentication, on top of `aas.core`;
```

3. *Module `aas.bom`.* Replace

```markdown
  - `aas.clients.aasx-file`, `aas.clients.concept-description-repository`;
  - `aas.clients.bom` – BOM for the client modules and the Feign, HttpClient 5 and AAS4J versions they need.
- `aas.test` – Testcontainers for Eclipse BaSyx, used by the tests.
```

with

```markdown
  - `aas.clients.aasx-file`, `aas.clients.concept-description-repository`.
- `aas.test` – Testcontainers for Eclipse BaSyx, used by the tests.
- `aas.bom` – BOM for `aas.core`, the clients, `aas.model` and `aas.repositories`, and the Feign, HttpClient 5 and AAS4J versions they need.
```

4. *BOM snippet.* Replace

```markdown
            <artifactId>aas.clients.bom</artifactId>
```

with

```markdown
            <artifactId>aas.bom</artifactId>
```

5. *Releasing (first sentence).* Replace

```markdown
`aas.clients.bom` has no parent, so its version is hardcoded in `aas.clients/aas.clients.bom/pom.xml`.
```

with

```markdown
`aas.bom` has no parent, so its version is hardcoded in `aas.bom/pom.xml`.
```

6. *Releasing (check).* Replace

```markdown
Then check that `aas.clients/aas.clients.bom/pom.xml` has the new version too.
```

with

```markdown
Then check that `aas.bom/pom.xml` has the new version too.
```

- [ ] **Step 3: Check that no old coordinates or package names are left**

```bash
grep -n 'clients\.bom' README.md docs/clients/README.md
grep -nE 'org\.eclipse\.slm\.aas\.clients\.core\.(version|valueonly|paging|modifier|query|operation|attachment)\b' README.md docs/clients/README.md
```

Expected: no output from either command. Then read both files once in a Markdown preview: the new "Packages of the shared types" subsection sits at the end of "Modules", before "Dependencies", and the anchor link in the package sentence jumps to it.

- [ ] **Step 4: Commit**

```bash
git add README.md docs/clients/README.md
git commit -m "docs(clients): Describe aas.core, its packages and the aas.bom coordinates"
```

---

### Task 6: Migration guide and agent procedure

**Files:**
- Modify: `docs/clients/MIGRATION.md`, `docs/clients/MIGRATION-AGENT.md`

`MIGRATION.md` gets the new BOM coordinates and a section "Types in `aas.core`" (old → new package) for code that SLM already migrated against the earlier snapshot. `MIGRATION-AGENT.md` gets the coordinates, an inventory grep, a `perl` rewrite and a verification for the same case.

- [ ] **Step 1: Edit `docs/clients/MIGRATION.md`**

Apply these 6 replacements (each old text occurs exactly once):

1. *Introduction.* Replace

```markdown
It is replaced by ten modules `aas.clients.*` (see [README.md](README.md)).
```

with

```markdown
It is replaced by ten modules `aas.clients.*` and the module `aas.core`, which holds the specification types that the clients share with the AAS server (see [README.md](README.md)).
```

2. *BOM snippet (section 2).* Replace

```markdown
            <artifactId>aas.clients.bom</artifactId>
```

with

```markdown
            <artifactId>aas.bom</artifactId>
```

3. *Sentence after the module table (section 2).* Replace

```markdown
| `IDTASubmodelTemplates` | `aas.model` |

```

with

```markdown
| `IDTASubmodelTemplates` | `aas.model` |

Every client module brings `aas.core` (API versions, profiles, ValueOnly, paging, ...); you do not declare it.

```

4. *New subsection "Types in `aas.core`" at the end of section 3.* Replace

```markdown
Instead of checking the status code, catch the subclass: `NotFoundException` (404), `ConflictException` (409), `BadRequestException` (400), and so on.
```

with

```markdown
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
| `org.eclipse.slm.aas.clients.core.http.AasJson`, `IdEncoder`, `ModifierChecks` (internal) | `org.eclipse.slm.aas.core.http.AasJson`, `IdEncoder`, `ModifierChecks` |
| BOM `org.eclipse.slm:aas.clients.bom` | BOM `org.eclipse.slm:aas.bom` |

In short: for a type from `clients.core`, drop `.clients` from the package; the profile and operation enums of the services go to `org.eclipse.slm.aas.core.profile`.
These stay where they are: the exceptions in `org.eclipse.slm.aas.clients.core.error`; `ActiveProfiles`, `ProfileSelection`, `DetectionFallback`, `ProfileDetectionException` and `OperationNotSupportedByProfileException` in `clients.core.profile`; `AsyncHandle`, `AsyncStatus`, `BulkResult` and `AsyncTimeoutException` in `clients.core.async`; the packages `auth`, `client`, `http` and `spring`.
A file with a wildcard import of a package that was split (for example `org.eclipse.slm.aas.clients.core.error.*` or `org.eclipse.slm.aas.clients.submodelrepository.*`) also needs the matching `org.eclipse.slm.aas.core.<package>.*`.
The old BOM `aas.clients.bom:1.1.0-SNAPSHOT` stays in the snapshot repository as a stale artifact; do not import it.
```

5. *Checklist, item 1.* Replace

```markdown
1. Remove `aas.clients`; import `aas.clients.bom` before `spring-cloud-dependencies`; add the modules you use.
```

with

```markdown
1. Remove `aas.clients`; import `aas.bom` before `spring-cloud-dependencies`; add the modules you use.
```

6. *Checklist, item 3.* Replace

```markdown
3. Fix imports: `auth` → `core.auth`, `IDTASubmodelTemplates` → `aas.model`, `DiscoveryClient` → `AasDiscoveryClient`, deleted `aas.model` types (section 3).
```

with

```markdown
3. Fix imports: `auth` → `core.auth`, `IDTASubmodelTemplates` → `aas.model`, `DiscoveryClient` → `AasDiscoveryClient`, deleted `aas.model` types, types of `aas.core` (section 3).
```

- [ ] **Step 2: Edit `docs/clients/MIGRATION-AGENT.md`**

Apply these 8 replacements (each old text occurs exactly once):

1. *Sources.* Replace

```markdown
- The client source code: `https://github.com/eclipse-slm/aas-sdk/tree/main/aas.clients`. When a mapping is unclear, read the client's interface instead of guessing a method name.
```

with

```markdown
- The client source code: `https://github.com/eclipse-slm/aas-sdk/tree/main/aas.clients`, and for the shared types (`ApiVersion`, profiles, `ValueOnly`, `Page`, ...) `https://github.com/eclipse-slm/aas-sdk/tree/main/aas.core`. When a mapping is unclear, read the client's interface instead of guessing a method name.
```

2. *Prerequisite: resolve the BOM.* Replace

```markdown
Check that `mvn -U dependency:get -Dartifact=org.eclipse.slm:aas.clients.bom:1.1.0-SNAPSHOT:pom` succeeds.
```

with

```markdown
Check that `mvn -U dependency:get -Dartifact=org.eclipse.slm:aas.bom:1.1.0-SNAPSHOT:pom` succeeds.
```

3. *Prerequisite: projects migrated against an earlier snapshot.* Replace

```markdown
The checks in steps 2 and 5 must show that it is gone.
```

with

```markdown
The checks in steps 2 and 5 must show that it is gone.

**Projects migrated against an earlier snapshot.**
Earlier `1.1.0-SNAPSHOT` builds had the BOM `aas.clients.bom` and kept the specification types (`ApiVersion`, `ValueOnly`, `Page`, the profile and operation enums, ...) in the client packages.
They now live in the module `aas.core` (MIGRATION §3, "Types in `aas.core`"), and the BOM is `org.eclipse.slm:aas.bom`.
`aas.clients.bom:1.1.0-SNAPSHOT` is still in the snapshot repository, but it is stale: never import it.
If the project already uses the new clients, only these parts of the procedure apply: the last two greps of step 1, step 2.2, the `aas.core` import rewrite of step 3, and step 5.
```

4. *Step 1: inventory greps.* Replace

```markdown
# BaSyx types that came transitively through aas.clients
grep -rn --include=*.java -E 'org\.eclipse\.digitaltwin\.basyx\.' .
```

with

```markdown
# BaSyx types that came transitively through aas.clients
grep -rn --include=*.java -E 'org\.eclipse\.digitaltwin\.basyx\.' .

# types that moved to aas.core, and the old BOM (projects migrated against an earlier 1.1.0-SNAPSHOT)
grep -rn --include=*.java -E 'org\.eclipse\.slm\.aas\.clients\.core\.(version|valueonly|paging|modifier|query|operation|attachment)\b|org\.eclipse\.slm\.aas\.clients\.core\.(http\.(AasJson|IdEncoder|ModifierChecks)|error\.(Result|Message)|async\.(ExecutionState|BaseOperationResult)|description\.ServiceDescription|serialization\.SerializationFormat|profile\.(ServiceProfile|ServiceOperation|ProfileUri))\b|org\.eclipse\.slm\.aas\.clients\.[a-z]+\.(Aas|Submodel|ConceptDescription)\w*(Profile|Operation)\b' .
grep -rn --include=pom.xml 'aas\.clients\.bom' .
```

5. *Step 2.2: BOM coordinates.* Replace

```markdown
2. Import `org.eclipse.slm:aas.clients.bom:1.1.0-SNAPSHOT` (type `pom`, scope `import`) in `<dependencyManagement>`, **before** `spring-cloud-dependencies`. Otherwise Feign 13.17 from Spring Cloud wins over 13.19.
```

with

```markdown
2. Import `org.eclipse.slm:aas.bom:1.1.0-SNAPSHOT` (type `pom`, scope `import`) in `<dependencyManagement>`, **before** `spring-cloud-dependencies`. Otherwise Feign 13.17 from Spring Cloud wins over 13.19. Replace an existing import of `aas.clients.bom` by it.
```

6. *Step 3: imports.* Replace

```markdown
  - deleted `aas.model` types → the client types in MIGRATION §3.
```

with

````markdown
  - deleted `aas.model` types → the client types in MIGRATION §3;
  - types that moved to `aas.core` (MIGRATION §3, "Types in `aas.core`"). This command rewrites their fully qualified names; afterwards, add `org.eclipse.slm.aas.core.<package>.*` where a file has a wildcard import of a split package, and let the compiler find the rest:

    ```bash
    grep -rlE --include=*.java 'org\.eclipse\.slm\.aas\.clients\.' . | xargs -r perl -pi -e '
      s/\borg\.eclipse\.slm\.aas\.clients\.core\.(version|valueonly|paging|modifier|query|operation|attachment)\b/org.eclipse.slm.aas.core.$1/g;
      s/\borg\.eclipse\.slm\.aas\.clients\.core\.(http\.(?:AasJson|IdEncoder|ModifierChecks)|error\.(?:Result|Message)|async\.(?:ExecutionState|BaseOperationResult)|description\.ServiceDescription|serialization\.SerializationFormat|profile\.(?:ServiceProfile|ServiceOperation|ProfileUri))\b/org.eclipse.slm.aas.core.$1/g;
      s/\borg\.eclipse\.slm\.aas\.clients\.(?:submodelservice|shellservice|submodelrepository|shellrepository|submodelregistry|shellregistry|discovery|aasxfile|conceptdescriptionrepository)\.((?:Aas|Submodel|ConceptDescription)\w*(?:Profile|Operation))\b/org.eclipse.slm.aas.core.profile.$1/g'
    ```
````

7. *Step 5.2: verification grep.* Replace

```markdown
2. The inventory grep for `org.eclipse.slm.aas.clients.(auth|base|utils)\.`, `FeignResponseException`, `SubmodelOperationInvoker` and `FromSubmodelDescriptor` finds nothing.
```

with

```markdown
2. The inventory grep for `org.eclipse.slm.aas.clients.(auth|base|utils)\.`, `FeignResponseException`, `SubmodelOperationInvoker` and `FromSubmodelDescriptor` finds nothing, and so do the two greps of step 1 for types that moved to `aas.core` and for `aas.clients.bom`.
```

8. *When to stop.* Replace

```markdown
- `aas.clients.bom:1.1.0-SNAPSHOT` cannot be resolved even with the snapshot repository declared.
```

with

```markdown
- `aas.bom:1.1.0-SNAPSHOT` cannot be resolved even with the snapshot repository declared.
```


- [ ] **Step 3: Check the documents**

```bash
grep -n 'clients\.bom' docs/clients/MIGRATION.md docs/clients/MIGRATION-AGENT.md
```

Expected: only the lines that name the old BOM on purpose: `MIGRATION.md` (the table row "BOM `org.eclipse.slm:aas.clients.bom`" and the stale-artifact sentence) and `MIGRATION-AGENT.md` (the "Projects migrated against an earlier snapshot" paragraph, the step 1 grep, step 2.2 and step 5.2).

Check the consumer command of `MIGRATION-AGENT.md` step 3 on a scratch file:

```bash
mkdir -p /tmp/aas-migrate-check && cd /tmp/aas-migrate-check
printf '%s\n' 'import org.eclipse.slm.aas.clients.core.version.ApiVersion;' \
    'import org.eclipse.slm.aas.clients.core.http.AasJsonEncoder;' \
    'import org.eclipse.slm.aas.clients.core.error.NotFoundException;' \
    'import org.eclipse.slm.aas.clients.core.error.Message;' \
    'import org.eclipse.slm.aas.clients.core.profile.ActiveProfiles;' \
    'import org.eclipse.slm.aas.clients.submodelrepository.SubmodelRepositoryProfile;' \
    'import org.eclipse.slm.aas.clients.submodelrepository.SubmodelRepositoryClient;' \
    'import static org.eclipse.slm.aas.clients.submodelservice.SubmodelServiceOperation.GET_SUBMODEL;' > A.java
```

Then run the `grep -rlE … | xargs -r perl -pi -e '…'` command exactly as it stands in `MIGRATION-AGENT.md` (copy it from the file) in `/tmp/aas-migrate-check`, and `cat A.java`.
Expected:

```java
import org.eclipse.slm.aas.core.version.ApiVersion;
import org.eclipse.slm.aas.clients.core.http.AasJsonEncoder;
import org.eclipse.slm.aas.clients.core.error.NotFoundException;
import org.eclipse.slm.aas.core.error.Message;
import org.eclipse.slm.aas.clients.core.profile.ActiveProfiles;
import org.eclipse.slm.aas.core.profile.SubmodelRepositoryProfile;
import org.eclipse.slm.aas.clients.submodelrepository.SubmodelRepositoryClient;
import static org.eclipse.slm.aas.core.profile.SubmodelServiceOperation.GET_SUBMODEL;
```

Then go back to the repository (`cd -`) and delete the scratch directory (`rm -rf /tmp/aas-migrate-check`).

- [ ] **Step 4: Commit**

```bash
git add docs/clients/MIGRATION.md docs/clients/MIGRATION-AGENT.md
git commit -m "docs(clients): Map the types that moved to aas.core and the new BOM coordinates in the migration guides"
```

---

### Task 7: Spec update and final verification

**Files:**
- Modify: `docs/superpowers/specs/2026-12-04-aas-server-redesign-design.md`

- [ ] **Step 1: Edit `docs/superpowers/specs/2026-12-04-aas-server-redesign-design.md`**

Apply these 3 replacements (each old text occurs exactly once):

1. *Status.* Replace

```markdown
**Status:** Approved design, not yet implemented
```

with

```markdown
**Status:** Approved design; phase 1 implemented (`aas.core`, `aas.bom`; final list in §2.1)
```

2. *§2.1: final list.* Replace

```markdown
These are candidates; the phase 1 plan fixes the exact list, and everything that touches Feign stays in `aas.clients.core`:

| Topic | Classes today (`org.eclipse.slm.aas.clients.core.*`) |
|---|---|
| ValueOnly | `valueonly.*` (`ValueNode`, `ValueJson`, `ValueOnly`, `ValueOnlyMapper`, `ValueOnlyApplier`, `ValueOnlyJsonModule`, `XsdValues`, `IdShortPath`, …) |
| AAS JSON | `http.AasJson` (AAS4J `JsonMapperFactory` with `SimpleAbstractTypeResolverFactory`) |
| Identifiers | `http.IdEncoder` |
| Modifiers | `modifier.Modifiers`, and the validation rules from `http.ModifierChecks` |
| Versions | `version.*` (`ApiVersion`) |
| Profiles | `profile.ProfileUri`, `ServiceOperation`, and the per-service profile enums the server must announce, which today live in the client modules |
| Paging | `Page`, `PageRequest`, `PagingMetadata`, the paged result DTO |
| Results | `error.Result`, `error.Message` (the specification's error body) |
| Operations | `OperationRequestValueOnly`, `OperationResultValueOnly`, `async.ExecutionState`, `BaseOperationResult` |
| Attachments | `attachment.Attachment`, `AttachmentInfo` |
| Query | the query model (`AasQuery`), if it has no Feign dependency |
```

with

```markdown
Phase 1 fixed the list (`docs/superpowers/plans/2026-12-04-server-phase1-aas-core.md`).
A class from `org.eclipse.slm.aas.clients.core.<pkg>` keeps its sub-package (`org.eclipse.slm.aas.core.<pkg>`); the profile and operation enums of the services move from their client packages to `org.eclipse.slm.aas.core.profile`.
Everything that touches Feign, HttpClient or the client builders stays in `aas.clients.core`.
`aas.core` declares one dependency, `aas4j-dataformat-json` (which brings the aas4j model and Jackson).

| Topic | Classes in `aas.core` (`org.eclipse.slm.aas.core.*`) |
|---|---|
| ValueOnly | `valueonly.*` (`IdShortPath`, `ValueJson`, `ValueNode`, `ValueOnly`, `ValueOnlyApplier`, `ValueOnlyJackson`, `ValueOnlyJsonModule`, `ValueOnlyMapper`, `ValueOnlyMappingException`, `ValueOnlySerializer`, `XsdValues`) |
| AAS JSON | `http.AasJson` (AAS4J `JsonMapperFactory` with `SimpleAbstractTypeResolverFactory`) |
| Identifiers | `http.IdEncoder` |
| Modifiers | `modifier.Modifiers`, `http.ModifierChecks` (the whole class: it holds only the validation rules) |
| Versions | `version.ApiVersion` |
| Profiles | `profile.ProfileUri`, `ServiceProfile`, `ServiceOperation`, and the profile and operation enums of all nine services (`SubmodelService…`, `AasService…`, `SubmodelRepository…`, `AasRepository…`, `ConceptDescriptionRepository…`, `SubmodelRegistry…`, `AasRegistry…`, `AasDiscovery…`, `AasxFile…` `Profile`/`Operation`), with `SubmodelSuperpathProfile` and `AasSuperpathProfile` |
| Paging | `paging.Page`, `PageRequest`, `PagingMetadata`, `PagedResultDto`, `Pages` |
| Results | `error.Result`, `error.Message` (the specification's error body) |
| Operations | `operation.OperationRequestValueOnly`, `OperationResultValueOnly`, `async.ExecutionState`, `async.BaseOperationResult` |
| Attachments | `attachment.Attachment`, `AttachmentInfo` |
| Query | `query.AasQuery`, `QueryPage`, `QueryResultDto` |
| Description | `description.ServiceDescription` (body of `GET /description`) |
| Serialization | `serialization.SerializationFormat` (formats and AASX media type per API version) |

Client-side and therefore not moved: `async.AsyncResponses`, `AsyncHandle`, `AsyncStatus`, `AsyncTimeoutException`, `BulkResult`; `profile.ActiveProfiles`, `ProfileSelection`, `DetectionFallback`, `ProfileResolver`, `ProfileDetectionException`, `OperationNotSupportedByProfileException`; `description.DescriptionApi`, `DescriptionClient`; `serialization.SerializationApi`; the Feign and HttpClient classes of `http`; `auth`, `client`, `spring`.
```

3. *§5: phase 1 done.* Replace

```markdown
Update `docs/clients/*` (imports, BOM) in the same merge, because SLM is migrating against the snapshot. |
```

with

```markdown
Update `docs/clients/*` (imports, BOM) in the same merge, because SLM is migrating against the snapshot. **Done** (§2.1). |
```


- [ ] **Step 2: Commit the spec**

```bash
git add docs/superpowers/specs/2026-12-04-aas-server-redesign-design.md
git commit -m "docs: Record the final aas.core contents and mark server phase 1 as done"
```

- [ ] **Step 3: Final full build from a clean tree**

```bash
git status --short
mvn -B clean verify -Dgpg.skip=true > /tmp/aas-build.log 2>&1; grep -E 'BUILD|Tests run: [0-9]+, Failures: [0-9]+, Errors: [0-9]+, Skipped: [0-9]+$' /tmp/aas-build.log | awk -F'[:,]' '/Tests run/ {r+=$2; s+=$8} /BUILD/ {print} END {print "total", r, "skipped", s}'
for d in aas.core aas.clients/aas.clients.* aas.model aas.repositories aas.test; do [ -d $d/target/surefire-reports ] && printf '%-50s %s\n' $d "$(perl -ne '$t+=$1 if /<testsuite\b[^>]*\btests="(\d+)"/; END{print $t+0}' $d/target/surefire-reports/TEST-*.xml)"; done
grep -E 'Passed: [0-9]+, Failed' /tmp/aas-build.log
```

Expected: `git status --short` lists only the untracked `.claude/` and `docs/superpowers/plans/2026-09-17-aas-operation-invoke.md` (if present); `[INFO] BUILD SUCCESS`; `total 958 skipped 1`; the per-module counts of the column "After Task 3 (final)"; `Passed: 1, Failed: 0, Errors: 0, Skipped: 0` (twice, the BOM consumer check).

- [ ] **Step 4: Final checklist**

Run each command; each expectation must hold.

1. No old package of a moved type anywhere outside the history documents:

   ```bash
   grep -rnE 'org\.eclipse\.slm\.aas\.clients\.core\.(version|valueonly|paging|modifier|query|operation|attachment)\b|org\.eclipse\.slm\.aas\.clients\.core\.(http\.(AasJson|IdEncoder|ModifierChecks)|error\.(Result|Message)|async\.(ExecutionState|BaseOperationResult)|description\.ServiceDescription|serialization\.SerializationFormat|profile\.(ServiceProfile|ServiceOperation|ProfileUri))\b|org\.eclipse\.slm\.aas\.clients\.[a-z]+\.(Aas|Submodel|ConceptDescription)\w*(Profile|Operation)\b' \
       --exclude-dir=.git --exclude-dir=target --exclude-dir=superpowers . | grep -v 'docs/clients/MIGRATION'
   ```

   Expected: no output. (`docs/clients/MIGRATION*.md` name the old packages on purpose; `docs/superpowers/` holds the earlier plans and specs, which are history.)

2. The old BOM is gone from the build:

   ```bash
   test ! -e aas.clients/aas.clients.bom && echo gone
   grep -rn 'aas.clients.bom' --include=pom.xml --include='*.groovy' --include='*.yml' . | grep -v /target/
   ```

   Expected: `gone`, and no output from the `grep`.

3. `aas.core` has no HTTP stack and no client package:

   ```bash
   mvn -B -q dependency:tree -Dgpg.skip=true -pl aas.core -Dscope=compile -DoutputFile=/tmp/aas-core-tree.txt
   grep -E 'openfeign|httpcomponents|springframework' /tmp/aas-core-tree.txt
   grep -rln 'org.eclipse.slm.aas.clients\|import feign\.' aas.core/src
   ```

   Expected: no output from either `grep`.

4. Every class was moved, not copied, and history follows the moves:

   ```bash
   git diff --stat -M feature/server-redesign...HEAD -- aas.core | tail -1
   git log --follow --oneline -- aas.core/src/main/java/org/eclipse/slm/aas/core/valueonly/ValueOnly.java | tail -1
   find aas.clients -name '*.java' | xargs grep -lE '^public (final )?(enum|record|interface|class) (ApiVersion|ValueOnly|SubmodelRepositoryProfile)\b'
   ```

   Expected: `90 files changed` (57 main classes, 27 test files, 5 resources, the POM); the last line of `git log --follow` is `4c76f7f feat(clients-core): Add ValueOnly wrapper with idShort path access` (the class history is kept), and `find … | xargs grep` prints nothing.

5. No attribution in the commits of this phase:

   ```bash
   git log --format='%H%n%B' feature/server-redesign..HEAD | grep -inE 'co-authored|claude|generated with|anthropic'
   ```

   Expected: no output. (If the branch was created from another base, use that base instead of `feature/server-redesign`.)

- [ ] **Step 5: Remove the helper**

```bash
rm -f /tmp/aas-core-move.sh /tmp/aas-build.log /tmp/aas-core-tree.txt
```

The branch is ready for review and the `--no-ff` merge into `main` (spec §5).
