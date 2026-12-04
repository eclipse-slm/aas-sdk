# Server Redesign Phase 4: Capabilities — Implementation Plan, Part B

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

Part B of the phase 4 plan: Tasks 12 – 18. **Part A** (`2026-12-04-server-phase4-capabilities.md`) has the context, the decisions, the status codes and the route table, and must be executed first. All conventions of Part A apply, in particular: **commit messages without any AI or co-author attribution** (no `Co-Authored-By`, no `Claude-Session`, no "Generated with"), tell every subagent that commits the same; stage explicit paths only (never `.claude/` or `docs/superpowers/plans/2026-09-17-aas-operation-invoke.md`); Maven always with `-Dgpg.skip=true`, `verify` not `install`, `-pl` only with `-am`. Docker is needed for the Spring module (Tasks 12 – 16, its `BasyxComparisonTest`s) and Task 18.

---

## Tasks (continued)

### Task 12: Spring multipart and writable test endpoints

Decision 13. `SpringAasRequests.formParts` hands the parsed parts to the core. The test sources get in-memory providers with every capability (`MemorySubmodelProvider` seeds `urn:aas-sdk:test:sm:writable`, a copy of the fixture, and `urn:aas-sdk:test:sm:operations` with `Add`, `Sleep` and `Fail`; `MemoryShellProvider` seeds `urn:aas-sdk:test:aas:writable`, which references both) and the endpoints `/w30/{tenant}`, `/w31`, `/w32`. `WritableEndpointHttpTest` sends raw multipart requests in the V3.0 and V3.2 forms and checks that the read-only `/v32` still answers 501.

**Files:**
- Modify: `aas.server/aas.server.spring/src/main/java/org/eclipse/slm/aas/server/spring/SpringAasRequests.java`
- Create: `aas.server/aas.server.spring/src/test/java/org/eclipse/slm/aas/server/spring/MemoryConceptDescriptionProvider.java`
- Create: `aas.server/aas.server.spring/src/test/java/org/eclipse/slm/aas/server/spring/MemoryShellProvider.java`
- Create: `aas.server/aas.server.spring/src/test/java/org/eclipse/slm/aas/server/spring/MemorySubmodelProvider.java`
- Modify: `aas.server/aas.server.spring/src/test/java/org/eclipse/slm/aas/server/spring/SpringAasRequestsTest.java`
- Modify: `aas.server/aas.server.spring/src/test/java/org/eclipse/slm/aas/server/spring/TestApplication.java`
- Create: `aas.server/aas.server.spring/src/test/java/org/eclipse/slm/aas/server/spring/WritableEndpointHttpTest.java`

- [ ] **Step 1: Make the changes**

Apply the patches with `git apply` (or make the same edits by hand) and create the new files exactly as shown.

`aas.server/aas.server.spring/src/main/java/org/eclipse/slm/aas/server/spring/SpringAasRequests.java` (patch):

```diff
diff --git a/aas.server/aas.server.spring/src/main/java/org/eclipse/slm/aas/server/spring/SpringAasRequests.java b/aas.server/aas.server.spring/src/main/java/org/eclipse/slm/aas/server/spring/SpringAasRequests.java
index 51227ee..fa53671 100644
--- a/aas.server/aas.server.spring/src/main/java/org/eclipse/slm/aas/server/spring/SpringAasRequests.java
+++ b/aas.server/aas.server.spring/src/main/java/org/eclipse/slm/aas/server/spring/SpringAasRequests.java
@@ -1,15 +1,20 @@
 package org.eclipse.slm.aas.server.spring;
 
+import jakarta.servlet.ServletException;
 import jakarta.servlet.http.HttpServletRequest;
 import org.eclipse.slm.aas.server.core.http.AasRequest;
+import org.eclipse.slm.aas.server.core.http.FormPart;
 import org.springframework.util.ClassUtils;
 import org.springframework.web.servlet.function.ServerRequest;
 
+import java.io.IOException;
 import java.net.URI;
 import java.security.Principal;
+import java.util.ArrayList;
 import java.util.Collections;
 import java.util.LinkedHashMap;
 import java.util.List;
+import java.util.Locale;
 import java.util.Map;
 import java.util.Optional;
 
@@ -54,7 +59,32 @@ final class SpringAasRequests {
                 .principal(principal.orElse(null))
                 .bearerToken(principal.flatMap(SpringAasRequests::bearerToken)
                         .or(() -> bearerTokenHeader(headers)).orElse(null))
-                .body(servlet::getInputStream).build();
+                .body(servlet::getInputStream).formParts(formParts(servlet)).build();
+    }
+
+    /**
+     * The parts of a {@code multipart/form-data} request, read through the servlet API: Spring's multipart
+     * resolver (and the servlet container) consume the body of such requests, so the raw stream is empty. Without
+     * multipart support ({@code spring.servlet.multipart.enabled=false}) or for a malformed body {@code null}: the
+     * core then parses the raw body itself, and answers 400 if it cannot.
+     */
+    static List<FormPart> formParts(HttpServletRequest servlet) {
+        var contentType = servlet.getContentType();
+        if (contentType == null || !contentType.toLowerCase(Locale.ROOT).startsWith("multipart/form-data")) {
+            return null;
+        }
+        try {
+            var parts = new ArrayList<FormPart>();
+            for (var part : servlet.getParts()) {
+                try (var in = part.getInputStream()) {
+                    parts.add(FormPart.of(part.getName(), part.getSubmittedFileName(), part.getContentType(),
+                            in.readAllBytes()));
+                }
+            }
+            return parts;
+        } catch (IOException | ServletException | IllegalStateException e) {
+            return null;
+        }
     }
 
     /**
```

`aas.server/aas.server.spring/src/test/java/org/eclipse/slm/aas/server/spring/MemoryConceptDescriptionProvider.java` (new, complete content):

```java
package org.eclipse.slm.aas.server.spring;

import org.eclipse.digitaltwin.aas4j.v3.model.ConceptDescription;
import org.eclipse.slm.aas.core.paging.Page;
import org.eclipse.slm.aas.core.paging.PageRequest;
import org.eclipse.slm.aas.server.core.provider.ConceptDescriptionFilter;
import org.eclipse.slm.aas.server.core.provider.PutResult;
import org.eclipse.slm.aas.server.core.provider.RequestContext;
import org.eclipse.slm.aas.server.core.provider.WritableConceptDescriptionProvider;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentSkipListMap;

/** A concept description repository in memory, for the HTTP tests of the writes; handles every id. */
public class MemoryConceptDescriptionProvider implements WritableConceptDescriptionProvider {

    private final Map<String, ConceptDescription> conceptDescriptions = new ConcurrentSkipListMap<>();

    @Override
    public boolean handles(String conceptDescriptionId) {
        return true;
    }

    @Override
    public Optional<ConceptDescription> getConceptDescription(String conceptDescriptionId, RequestContext ctx) {
        return Optional.ofNullable(conceptDescriptions.get(conceptDescriptionId));
    }

    @Override
    public Page<ConceptDescription> listConceptDescriptions(ConceptDescriptionFilter filter, PageRequest page,
                                                            RequestContext ctx) {
        return new Page<>(List.copyOf(conceptDescriptions.values()), Optional.empty());
    }

    @Override
    public PutResult putConceptDescription(String conceptDescriptionId, ConceptDescription conceptDescription,
                                           RequestContext ctx) {
        return conceptDescriptions.put(conceptDescriptionId, conceptDescription) == null ? PutResult.CREATED
                : PutResult.REPLACED;
    }

    @Override
    public boolean deleteConceptDescription(String conceptDescriptionId, RequestContext ctx) {
        return conceptDescriptions.remove(conceptDescriptionId) != null;
    }
}
```

`aas.server/aas.server.spring/src/test/java/org/eclipse/slm/aas/server/spring/MemoryShellProvider.java` (new, complete content):

```java
package org.eclipse.slm.aas.server.spring;

import org.eclipse.digitaltwin.aas4j.v3.model.AssetAdministrationShell;
import org.eclipse.slm.aas.core.attachment.Attachment;
import org.eclipse.slm.aas.core.paging.Page;
import org.eclipse.slm.aas.core.paging.PageRequest;
import org.eclipse.slm.aas.server.core.provider.PutResult;
import org.eclipse.slm.aas.server.core.provider.RequestContext;
import org.eclipse.slm.aas.server.core.provider.ShellFilter;
import org.eclipse.slm.aas.server.core.provider.ThumbnailProvider;
import org.eclipse.slm.aas.server.core.provider.WritableShellProvider;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentSkipListMap;

/**
 * A shell repository in memory with writes and thumbnails, for the HTTP tests of the writes; handles every id.
 * Seeded with {@link #WRITABLE_SHELL_ID}, which references the two seeded submodels of
 * {@link MemorySubmodelProvider} and is the shell of the AAS Service form of the writable endpoints.
 */
public class MemoryShellProvider implements WritableShellProvider, ThumbnailProvider {

    public static final String WRITABLE_SHELL_ID = "urn:aas-sdk:test:aas:writable";

    private final Map<String, AssetAdministrationShell> shells = new ConcurrentSkipListMap<>();
    private final Map<String, Attachment> thumbnails = new ConcurrentSkipListMap<>();

    public MemoryShellProvider() {
        shells.put(WRITABLE_SHELL_ID, FixtureShellProvider.shell(WRITABLE_SHELL_ID, "WritableShell",
                MemorySubmodelProvider.WRITABLE_ID, MemorySubmodelProvider.OPERATIONS_ID));
    }

    @Override
    public boolean handles(String shellId) {
        return true;
    }

    @Override
    public Optional<AssetAdministrationShell> getShell(String shellId, RequestContext ctx) {
        return Optional.ofNullable(shells.get(shellId));
    }

    @Override
    public Page<AssetAdministrationShell> listShells(ShellFilter filter, PageRequest page, RequestContext ctx) {
        return new Page<>(List.copyOf(shells.values()), Optional.empty());
    }

    @Override
    public PutResult putShell(String shellId, AssetAdministrationShell shell, RequestContext ctx) {
        return shells.put(shellId, shell) == null ? PutResult.CREATED : PutResult.REPLACED;
    }

    @Override
    public boolean deleteShell(String shellId, RequestContext ctx) {
        thumbnails.remove(shellId);
        return shells.remove(shellId) != null;
    }

    @Override
    public Optional<Attachment> getThumbnail(String shellId, RequestContext ctx) {
        return Optional.ofNullable(thumbnails.get(shellId));
    }

    @Override
    public void putThumbnail(String shellId, Attachment thumbnail, RequestContext ctx) {
        thumbnails.put(shellId, thumbnail);
    }

    @Override
    public boolean deleteThumbnail(String shellId, RequestContext ctx) {
        return thumbnails.remove(shellId) != null;
    }
}
```

`aas.server/aas.server.spring/src/test/java/org/eclipse/slm/aas/server/spring/MemorySubmodelProvider.java` (new, complete content):

```java
package org.eclipse.slm.aas.server.spring;

import org.eclipse.digitaltwin.aas4j.v3.model.DataTypeDefXsd;
import org.eclipse.digitaltwin.aas4j.v3.model.File;
import org.eclipse.digitaltwin.aas4j.v3.model.Operation;
import org.eclipse.digitaltwin.aas4j.v3.model.OperationRequest;
import org.eclipse.digitaltwin.aas4j.v3.model.OperationResult;
import org.eclipse.digitaltwin.aas4j.v3.model.OperationVariable;
import org.eclipse.digitaltwin.aas4j.v3.model.Property;
import org.eclipse.digitaltwin.aas4j.v3.model.Submodel;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultOperation;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultOperationResult;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultOperationVariable;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultProperty;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultSubmodel;
import org.eclipse.slm.aas.core.attachment.Attachment;
import org.eclipse.slm.aas.core.paging.Page;
import org.eclipse.slm.aas.core.paging.PageRequest;
import org.eclipse.slm.aas.server.core.error.ConflictException;
import org.eclipse.slm.aas.server.core.provider.AttachmentProvider;
import org.eclipse.slm.aas.server.core.provider.IdShortPath;
import org.eclipse.slm.aas.server.core.provider.OperationProvider;
import org.eclipse.slm.aas.server.core.provider.PutResult;
import org.eclipse.slm.aas.server.core.provider.RequestContext;
import org.eclipse.slm.aas.server.core.provider.SubmodelFilter;
import org.eclipse.slm.aas.server.core.provider.WritableSubmodelProvider;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentSkipListMap;

/**
 * A submodel repository in memory with every capability, for the HTTP tests of the writes: it handles every id,
 * stores File contents by submodel id and path, and runs the operations of {@link #operations()}. Seeded with a copy
 * of the fixture ({@link #WRITABLE_ID}) and the operations submodel ({@link #OPERATIONS_ID}).
 */
public class MemorySubmodelProvider implements WritableSubmodelProvider, OperationProvider, AttachmentProvider {

    public static final String WRITABLE_ID = "urn:aas-sdk:test:sm:writable";
    public static final String OPERATIONS_ID = "urn:aas-sdk:test:sm:operations";

    private final Map<String, Submodel> submodels = new ConcurrentSkipListMap<>();
    private final Map<String, Attachment> files = new ConcurrentSkipListMap<>();

    public MemorySubmodelProvider() {
        var writable = FixtureProvider.fixture();
        writable.setId(WRITABLE_ID);
        writable.setIdShort("Writable");
        submodels.put(WRITABLE_ID, writable);
        submodels.put(OPERATIONS_ID, operations());
    }

    /**
     * {@code Add} (int inputs {@code a}, {@code b}, output {@code sum}), {@code Sleep} (int input {@code millis},
     * sleeps interruptibly) and {@code Fail} (always throws a {@link ConflictException}).
     */
    public static Submodel operations() {
        return new DefaultSubmodel.Builder().id(OPERATIONS_ID).idShort("Operations")
                .submodelElements(operation("Add", List.of(variable("a"), variable("b")), List.of(variable("sum"))))
                .submodelElements(operation("Sleep", List.of(variable("millis")), List.of()))
                .submodelElements(operation("Fail", List.of(), List.of()))
                .build();
    }

    private static Operation operation(String idShort, List<OperationVariable> in, List<OperationVariable> out) {
        return new DefaultOperation.Builder().idShort(idShort).inputVariables(in).outputVariables(out).build();
    }

    private static OperationVariable variable(String idShort) {
        return new DefaultOperationVariable.Builder()
                .value(new DefaultProperty.Builder().idShort(idShort).valueType(DataTypeDefXsd.INT).build()).build();
    }

    @Override
    public boolean handles(String submodelId) {
        return true;
    }

    @Override
    public Optional<Submodel> getSubmodel(String submodelId, RequestContext ctx) {
        return Optional.ofNullable(submodels.get(submodelId));
    }

    @Override
    public Page<Submodel> listSubmodels(SubmodelFilter filter, PageRequest page, RequestContext ctx) {
        return new Page<>(List.copyOf(submodels.values()), Optional.empty());
    }

    @Override
    public PutResult putSubmodel(String submodelId, Submodel submodel, RequestContext ctx) {
        return submodels.put(submodelId, submodel) == null ? PutResult.CREATED : PutResult.REPLACED;
    }

    @Override
    public boolean deleteSubmodel(String submodelId, RequestContext ctx) {
        return submodels.remove(submodelId) != null;
    }

    @Override
    public Optional<Attachment> getAttachment(String submodelId, IdShortPath path, File file, RequestContext ctx) {
        return Optional.ofNullable(files.get(submodelId + "/" + path));
    }

    @Override
    public void putAttachment(String submodelId, IdShortPath path, File file, Attachment attachment,
                              RequestContext ctx) {
        files.put(submodelId + "/" + path, attachment);
    }

    @Override
    public boolean deleteAttachment(String submodelId, IdShortPath path, File file, RequestContext ctx) {
        return files.remove(submodelId + "/" + path) != null;
    }

    @Override
    public OperationResult invokeOperation(String submodelId, IdShortPath path, Operation operation,
                                           OperationRequest request, RequestContext ctx) {
        return switch (operation.getIdShort()) {
            case "Add" -> {
                var sum = input(request, "a") + input(request, "b");
                yield new DefaultOperationResult.Builder().success(true)
                        .outputArguments(new DefaultOperationVariable.Builder().value(new DefaultProperty.Builder()
                                .idShort("sum").valueType(DataTypeDefXsd.INT).value(String.valueOf(sum)).build())
                                .build())
                        .build();
            }
            case "Sleep" -> {
                try {
                    Thread.sleep(input(request, "millis"));
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new IllegalStateException("interrupted", e);
                }
                yield new DefaultOperationResult.Builder().success(true).build();
            }
            default -> throw new ConflictException("Operation " + operation.getIdShort() + " always fails");
        };
    }

    private static int input(OperationRequest request, String idShort) {
        return request.getInputArguments().stream().map(OperationVariable::getValue)
                .filter(v -> v instanceof Property p && idShort.equals(p.getIdShort()))
                .map(v -> Integer.parseInt(((Property) v).getValue())).findFirst().orElse(0);
    }
}
```

`aas.server/aas.server.spring/src/test/java/org/eclipse/slm/aas/server/spring/SpringAasRequestsTest.java` (patch):

```diff
diff --git a/aas.server/aas.server.spring/src/test/java/org/eclipse/slm/aas/server/spring/SpringAasRequestsTest.java b/aas.server/aas.server.spring/src/test/java/org/eclipse/slm/aas/server/spring/SpringAasRequestsTest.java
index 4136098..74617e0 100644
--- a/aas.server/aas.server.spring/src/test/java/org/eclipse/slm/aas/server/spring/SpringAasRequestsTest.java
+++ b/aas.server/aas.server.spring/src/test/java/org/eclipse/slm/aas/server/spring/SpringAasRequestsTest.java
@@ -67,4 +67,23 @@ class SpringAasRequestsTest {
         assertThat(aas.bearerToken()).contains("from-authentication");
         assertThat(aas.principal()).isPresent();
     }
+
+    @Test
+    void multipartRequestsHandTheirPartsToTheCore() {
+        var request = request("http", "localhost", 8080, "");
+        request.setMethod("PUT");
+        request.setContentType("multipart/form-data; boundary=b");
+        request.addPart(new org.springframework.mock.web.MockPart("fileName", "manual.pdf".getBytes()));
+        var file = new org.springframework.mock.web.MockPart("file", "x.pdf", new byte[] {1, 2});
+        file.getHeaders().setContentType(org.springframework.http.MediaType.APPLICATION_PDF);
+        request.addPart(file);
+
+        var parts = from(request).formParts().orElseThrow();
+        assertThat(parts).extracting(org.eclipse.slm.aas.server.core.http.FormPart::name)
+                .containsExactly("fileName", "file");
+        assertThat(parts.get(1).fileName()).contains("x.pdf");
+        assertThat(parts.get(1).contentType()).contains("application/pdf");
+        assertThat(parts.get(1).content()).containsExactly(1, 2);
+        assertThat(from(request("http", "localhost", 8080, "")).formParts()).isEmpty();
+    }
 }
```

`aas.server/aas.server.spring/src/test/java/org/eclipse/slm/aas/server/spring/TestApplication.java` (patch):

```diff
diff --git a/aas.server/aas.server.spring/src/test/java/org/eclipse/slm/aas/server/spring/TestApplication.java b/aas.server/aas.server.spring/src/test/java/org/eclipse/slm/aas/server/spring/TestApplication.java
index 593fac3..8aefaca 100644
--- a/aas.server/aas.server.spring/src/test/java/org/eclipse/slm/aas/server/spring/TestApplication.java
+++ b/aas.server/aas.server.spring/src/test/java/org/eclipse/slm/aas/server/spring/TestApplication.java
@@ -2,6 +2,7 @@ package org.eclipse.slm.aas.server.spring;
 
 import org.eclipse.slm.aas.core.version.ApiVersion;
 import org.eclipse.slm.aas.server.core.endpoint.AasEndpoint;
+import org.eclipse.slm.aas.server.core.endpoint.AsyncOperations;
 import org.springframework.boot.autoconfigure.SpringBootApplication;
 import org.springframework.context.annotation.Bean;
 import org.springframework.security.config.Customizer;
@@ -14,6 +15,7 @@ import org.springframework.web.bind.annotation.GetMapping;
 import org.springframework.web.bind.annotation.PathVariable;
 import org.springframework.web.bind.annotation.RestController;
 
+import java.time.Duration;
 import java.time.Instant;
 
 /**
@@ -21,7 +23,10 @@ import java.time.Instant;
  * {@link FixtureShellProvider} and one {@link FixtureConceptDescriptionProvider}, each with the AAS Service form for
  * {@link FixtureShellProvider#FIXTURE_SHELL_ID} (V3.0 only for the tenant {@code tenant-1}); a fourth endpoint with
  * submodels only; an application controller below the base paths; and an OAuth2 resource server whose tokens are
- * {@code t-<user>}.
+ * {@code t-<user>}. Three writable endpoints ({@code /w30/{tenant}}, {@code /w31}, {@code /w32}) with in-memory
+ * providers of every capability ({@link MemorySubmodelProvider}, {@link MemoryShellProvider},
+ * {@link MemoryConceptDescriptionProvider}), one set per endpoint, and the AAS Service form for
+ * {@link MemoryShellProvider#WRITABLE_SHELL_ID}.
  */
 @SpringBootApplication
 public class TestApplication {
@@ -96,6 +101,28 @@ public class TestApplication {
                 .aasService(ctx -> "Resource_" + ctx.pathVariable("resourceId")).submodels(provider).build();
     }
 
+    @Bean
+    AasEndpoint w30Endpoint() {
+        return writable("/w30/{tenant}", ApiVersion.V3_0);
+    }
+
+    @Bean
+    AasEndpoint w31Endpoint() {
+        return writable("/w31", ApiVersion.V3_1);
+    }
+
+    @Bean
+    AasEndpoint w32Endpoint() {
+        return writable("/w32", ApiVersion.V3_2);
+    }
+
+    private static AasEndpoint writable(String basePath, ApiVersion version) {
+        return AasEndpoint.builder(basePath).apiVersion(version).submodels(new MemorySubmodelProvider())
+                .shells(new MemoryShellProvider()).conceptDescriptions(new MemoryConceptDescriptionProvider())
+                .aasService(MemoryShellProvider.WRITABLE_SHELL_ID)
+                .asyncOperations(AsyncOperations.builder().defaultTimeout(Duration.ofSeconds(30)).build()).build();
+    }
+
     @Bean
     SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
         return http.authorizeHttpRequests(requests -> requests.anyRequest().permitAll())
```

`aas.server/aas.server.spring/src/test/java/org/eclipse/slm/aas/server/spring/WritableEndpointHttpTest.java` (new, complete content):

```java
package org.eclipse.slm.aas.server.spring;

import org.eclipse.slm.aas.core.id.IdEncoder;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;

import java.io.ByteArrayOutputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The writable endpoints over raw HTTP where the request format matters: {@code multipart/form-data} uploads in the
 * V3.0/V3.1 form (part {@code fileName}) and the V3.2 form (file name in the part), and a write to a read-only
 * endpoint.
 */
@SpringBootTest(classes = TestApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class WritableEndpointHttpTest {

    private static final String MANUAL = "/submodels/" + IdEncoder.encode(MemorySubmodelProvider.WRITABLE_ID)
            + "/submodel-elements/Manual/attachment";

    @LocalServerPort
    int port;

    private final HttpClient http = HttpClient.newHttpClient();

    private HttpResponse<byte[]> send(String method, String path, String contentType, byte[] body) throws Exception {
        var builder = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .method(method, body == null ? HttpRequest.BodyPublishers.noBody()
                        : HttpRequest.BodyPublishers.ofByteArray(body));
        if (contentType != null) {
            builder.header("Content-Type", contentType);
        }
        return http.send(builder.build(), HttpResponse.BodyHandlers.ofByteArray());
    }

    private static byte[] form(boolean fileNamePart, String fileName, String content) {
        var out = new ByteArrayOutputStream();
        if (fileNamePart) {
            out.writeBytes(("--b\r\nContent-Disposition: form-data; name=\"fileName\"\r\n\r\n" + fileName + "\r\n")
                    .getBytes(StandardCharsets.UTF_8));
        }
        out.writeBytes(("--b\r\nContent-Disposition: form-data; name=\"file\"; filename=\""
                + (fileNamePart ? "blob" : fileName) + "\"\r\nContent-Type: application/pdf\r\n\r\n" + content
                + "\r\n--b--\r\n").getBytes(StandardCharsets.UTF_8));
        return out.toByteArray();
    }

    @Test
    void uploadsFilesInTheFormsOfAllVersions() throws Exception {
        assertThat(send("PUT", "/w30/t1" + MANUAL, "multipart/form-data; boundary=b",
                form(true, "v30.pdf", "%PDF-30")).statusCode()).isEqualTo(204);
        var v30 = send("GET", "/w30/t1" + MANUAL, null, null);
        assertThat(v30.statusCode()).isEqualTo(200);
        assertThat(new String(v30.body(), StandardCharsets.UTF_8)).isEqualTo("%PDF-30");
        assertThat(v30.headers().firstValue("Content-Disposition")).hasValueSatisfying(v -> assertThat(v)
                .contains("filename=\"v30.pdf\""));

        assertThat(send("PUT", "/w32" + MANUAL, "multipart/form-data; boundary=b", form(false, "v32.pdf", "%PDF-32"))
                .statusCode()).isEqualTo(204);
        var v32 = send("GET", "/w32" + MANUAL, null, null);
        assertThat(v32.headers().firstValue("Content-Type")).contains("application/pdf");
        assertThat(v32.headers().firstValue("Content-Disposition")).hasValueSatisfying(v -> assertThat(v)
                .contains("filename=\"v32.pdf\""));
        assertThat(send("DELETE", "/w32" + MANUAL, null, null).statusCode()).isEqualTo(200);
        assertThat(send("GET", "/w32" + MANUAL, null, null).statusCode()).isEqualTo(404);
        assertThat(send("PUT", "/w32" + MANUAL, "application/json", "{}".getBytes(StandardCharsets.UTF_8))
                .statusCode()).isEqualTo(400);
    }

    @Test
    void readOnlyEndpointsStillAnswer501ForWrites() throws Exception {
        var fixture = "/v32/submodels/" + IdEncoder.encode(FixtureProvider.FIXTURE_ID);
        assertThat(send("PUT", fixture + "/submodel-elements/Manual/attachment", "multipart/form-data; boundary=b",
                form(false, "x.pdf", "x")).statusCode()).isEqualTo(501);
        assertThat(send("DELETE", fixture, null, null).statusCode()).isEqualTo(501);
    }
}
```

- [ ] **Step 2: Run the tests**

```bash
mvn -B verify -Dgpg.skip=true -pl aas.server/aas.server.spring -am \
    -Dtest='org.eclipse.slm.aas.server.spring.**' -Dsurefire.failIfNoSpecifiedTests=false \
    2>&1 | grep -E 'Tests run: [0-9]+, Failures: [0-9]+, Errors: [0-9]+, Skipped: [0-9]+$|BUILD'
```

Expected: the last `Tests run` line is `Tests run: 133, Failures: 0, Errors: 0, Skipped: 0`, then `BUILD SUCCESS`. (needs Docker for the existing `BasyxComparisonTest`.)

- [ ] **Step 3: Commit**

```bash
git add aas.server/aas.server.spring/src/main/java/org/eclipse/slm/aas/server/spring/SpringAasRequests.java \
        aas.server/aas.server.spring/src/test/java/org/eclipse/slm/aas/server/spring/MemoryConceptDescriptionProvider.java \
        aas.server/aas.server.spring/src/test/java/org/eclipse/slm/aas/server/spring/MemoryShellProvider.java \
        aas.server/aas.server.spring/src/test/java/org/eclipse/slm/aas/server/spring/MemorySubmodelProvider.java \
        aas.server/aas.server.spring/src/test/java/org/eclipse/slm/aas/server/spring/SpringAasRequestsTest.java \
        aas.server/aas.server.spring/src/test/java/org/eclipse/slm/aas/server/spring/TestApplication.java \
        aas.server/aas.server.spring/src/test/java/org/eclipse/slm/aas/server/spring/WritableEndpointHttpTest.java
git commit -m "feat(spring): Hand multipart parts to the core and add writable in-memory test endpoints"
```

### Task 13: Submodel contract tests with the SDK client

The SDK's `SubmodelRepositoryClient` detects SSP-001 with `DetectionFallback.FAIL` on all three writable endpoints and uses every submodel and element write, upsert, the PATCH forms, attachments (File and Blob) and `generateSerialization` as XML and AASX (the package contains `docs/manual.pdf` of the fixture's File). The Spring module gets the AAS4J format modules and `commons-compress` 1.28.0 in test scope (see the verified facts).

**Files:**
- Modify: `aas.server/aas.server.spring/pom.xml`
- Create: `aas.server/aas.server.spring/src/test/java/org/eclipse/slm/aas/server/spring/WritableSubmodelContractTest.java`

- [ ] **Step 1: Make the changes**

Apply the patches with `git apply` (or make the same edits by hand) and create the new files exactly as shown.

`aas.server/aas.server.spring/pom.xml` (patch):

```diff
diff --git a/aas.server/aas.server.spring/pom.xml b/aas.server/aas.server.spring/pom.xml
index 609530c..ef6843f 100644
--- a/aas.server/aas.server.spring/pom.xml
+++ b/aas.server/aas.server.spring/pom.xml
@@ -88,6 +88,25 @@
             <version>${project.version}</version>
             <scope>test</scope>
         </dependency>
+        <!-- The optional serialization formats of the server core, for the XML and AASX tests -->
+        <dependency>
+            <groupId>org.eclipse.digitaltwin.aas4j</groupId>
+            <artifactId>aas4j-dataformat-xml</artifactId>
+            <scope>test</scope>
+        </dependency>
+        <dependency>
+            <groupId>org.eclipse.digitaltwin.aas4j</groupId>
+            <artifactId>aas4j-dataformat-aasx</artifactId>
+            <scope>test</scope>
+        </dependency>
+        <!-- poi-ooxml 5.5.1 (AASX) needs commons-compress 1.28; Testcontainers (aas.test) would bring 1.24, which
+             fails with NoSuchMethodError when an AASX package is written -->
+        <dependency>
+            <groupId>org.apache.commons</groupId>
+            <artifactId>commons-compress</artifactId>
+            <version>1.28.0</version>
+            <scope>test</scope>
+        </dependency>
         <dependency>
             <groupId>org.testcontainers</groupId>
             <artifactId>junit-jupiter</artifactId>
```

`aas.server/aas.server.spring/src/test/java/org/eclipse/slm/aas/server/spring/WritableSubmodelContractTest.java` (new, complete content):

```java
package org.eclipse.slm.aas.server.spring;

import org.eclipse.digitaltwin.aas4j.v3.model.Blob;
import org.eclipse.digitaltwin.aas4j.v3.model.DataTypeDefXsd;
import org.eclipse.digitaltwin.aas4j.v3.model.Property;
import org.eclipse.digitaltwin.aas4j.v3.model.Submodel;
import org.eclipse.digitaltwin.aas4j.v3.model.SubmodelElementList;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultProperty;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultSubmodel;
import org.eclipse.slm.aas.clients.core.error.BadRequestException;
import org.eclipse.slm.aas.clients.core.error.ConflictException;
import org.eclipse.slm.aas.clients.core.profile.DetectionFallback;
import org.eclipse.slm.aas.clients.submodelrepository.SubmodelNotFoundException;
import org.eclipse.slm.aas.clients.submodelrepository.SubmodelRepositoryClient;
import org.eclipse.slm.aas.core.attachment.Attachment;
import org.eclipse.slm.aas.core.profile.SubmodelRepositoryProfile;
import org.eclipse.slm.aas.core.serialization.SerializationFormat;
import org.eclipse.slm.aas.core.valueonly.ValueOnly;
import org.eclipse.slm.aas.core.version.ApiVersion;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.List;
import java.util.zip.ZipInputStream;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The SDK's Submodel Repository client against the writable endpoints of {@link TestApplication}: it detects the
 * Full profile (SSP-001) with {@link DetectionFallback#FAIL} and uses every write of the Submodel Repository and
 * Submodel Service, the attachments and the serialization formats.
 */
@SpringBootTest(classes = TestApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class WritableSubmodelContractTest {

    @LocalServerPort
    int port;

    static Stream<Arguments> endpoints() {
        return Stream.of(Arguments.of("/w30/tenant-1", ApiVersion.V3_0), Arguments.of("/w31", ApiVersion.V3_1),
                Arguments.of("/w32", ApiVersion.V3_2));
    }

    private SubmodelRepositoryClient client(String basePath) {
        return SubmodelRepositoryClient.builder("http://localhost:" + port + basePath)
                .detectProfile(DetectionFallback.FAIL).build();
    }

    private static Submodel submodel(String name, ApiVersion version) {
        var submodel = FixtureProvider.fixture();
        submodel.setId("urn:aas-sdk:test:sm:" + name + ":" + version);
        submodel.setIdShort(name);
        return submodel;
    }

    private static Property property(String idShort, String value) {
        return new DefaultProperty.Builder().idShort(idShort).valueType(DataTypeDefXsd.INT).value(value).build();
    }

    @ParameterizedTest
    @MethodSource("endpoints")
    void detectsTheFullProfile(String basePath, ApiVersion version) {
        assertThat(client(basePath).activeProfiles().profiles())
                .containsExactly(SubmodelRepositoryProfile.of(version, "SSP-001").orElseThrow());
    }

    @ParameterizedTest
    @MethodSource("endpoints")
    void createsReplacesPatchesAndDeletesSubmodels(String basePath, ApiVersion version) {
        var client = client(basePath);
        var submodel = submodel("Crud", version);

        assertThat(client.postSubmodel(submodel)).isEqualTo(submodel);
        assertThatThrownBy(() -> client.postSubmodel(submodel)).isInstanceOf(ConflictException.class);
        submodel.setIdShort("Replaced");
        client.putSubmodel(submodel);
        assertThat(client.getSubmodel(submodel.getId()).getIdShort()).isEqualTo("Replaced");
        assertThat(client.upsertSubmodel(submodel("Upserted", version)).getIdShort()).isEqualTo("Upserted");

        var service = client.submodel(submodel.getId());
        service.patchSubmodel(new DefaultSubmodel.Builder().id(submodel.getId()).idShort("Patched").build());
        assertThat(client.getSubmodel(submodel.getId()).getIdShort()).isEqualTo("Patched");
        assertThat(client.getSubmodel(submodel.getId()).getSubmodelElements()).hasSize(17);
        service.patchSubmodelMetadata(new DefaultSubmodel.Builder().id(submodel.getId()).idShort("Meta").build());
        assertThat(client.getSubmodel(submodel.getId()).getSemanticId()).isNull();
        assertThat(client.getSubmodel(submodel.getId()).getSubmodelElements()).hasSize(17);
        service.patchSubmodelValue(ValueOnly.parse("{\"Count\":7}"));
        assertThat(service.getSubmodelElementValue("Count").root().toString()).isEqualTo("7");

        client.deleteSubmodel(submodel.getId());
        assertThat(client.findSubmodel(submodel.getId())).isEmpty();
        assertThatThrownBy(() -> client.deleteSubmodel(submodel.getId()))
                .isInstanceOf(SubmodelNotFoundException.class);
    }

    @ParameterizedTest
    @MethodSource("endpoints")
    void writesSubmodelElements(String basePath, ApiVersion version) {
        var client = client(basePath);
        var submodel = submodel("Elements", version);
        client.postSubmodel(submodel);
        var service = client.submodel(submodel.getId());

        assertThat(service.postSubmodelElement(property("Pressure", "1")).getIdShort()).isEqualTo("Pressure");
        assertThat(service.postSubmodelElement("Nameplate", property("Batch", "2")).getIdShort()).isEqualTo("Batch");
        service.postSubmodelElement("Readings", property(null, "9"));
        assertThat(((SubmodelElementList) service.getSubmodelElement("Readings")).getValue()).hasSize(3);
        assertThatThrownBy(() -> service.postSubmodelElement(property("Pressure", "1")))
                .isInstanceOf(ConflictException.class);
        assertThatThrownBy(() -> service.postSubmodelElement(property("9lives", "1")))
                .isInstanceOf(BadRequestException.class);

        service.putSubmodelElement("Nameplate.Batch", property("Batch", "3"));
        assertThat(((Property) service.getSubmodelElement("Nameplate.Batch")).getValue()).isEqualTo("3");
        service.patchSubmodelElementValue("Pressure", ValueOnly.parse("5"));
        service.patchSubmodelElement("Pressure", new DefaultProperty.Builder().category("PARAMETER").build());
        service.patchSubmodelElementMetadata("Pressure", new DefaultProperty.Builder().idShort("Pressure")
                .valueType(DataTypeDefXsd.INT).category("VARIABLE").build());
        var pressure = (Property) service.getSubmodelElement("Pressure");
        assertThat(pressure.getValue()).isEqualTo("5");
        assertThat(pressure.getCategory()).isEqualTo("VARIABLE");

        service.deleteSubmodelElement("Nameplate.Batch");
        assertThat(service.findSubmodelElement("Nameplate.Batch")).isEmpty();
    }

    @ParameterizedTest
    @MethodSource("endpoints")
    void uploadsAndDeletesAttachmentsOfFilesAndBlobs(String basePath, ApiVersion version) {
        var client = client(basePath);
        var submodel = submodel("Attachments", version);
        client.postSubmodel(submodel);
        var service = client.submodel(submodel.getId());

        service.putAttachment("Manual", Attachment.of("%PDF".getBytes(StandardCharsets.UTF_8), "application/pdf",
                "manual.pdf"));
        var manual = service.getAttachment("Manual");
        assertThat(manual.content()).isEqualTo("%PDF".getBytes(StandardCharsets.UTF_8));
        assertThat(manual.fileName()).contains("manual.pdf");
        service.deleteAttachment("Manual");
        assertThatThrownBy(() -> service.getAttachment("Manual"))
                .isInstanceOf(org.eclipse.slm.aas.clients.core.error.NotFoundException.class);

        service.putAttachment("Image", Attachment.of(new byte[] {9, 8}, "image/jpeg", "photo.jpg"));
        var image = (Blob) service.getSubmodelElement("Image",
                org.eclipse.slm.aas.core.modifier.Modifiers.of(org.eclipse.slm.aas.core.modifier.Modifiers.Extent
                        .WITH_BLOB_VALUE));
        assertThat(image.getValue()).containsExactly(9, 8);
        assertThat(image.getContentType()).isEqualTo("image/jpeg");
    }

    @ParameterizedTest
    @MethodSource("endpoints")
    void serializesAsXmlAndAsAasxWithTheFiles(String basePath, ApiVersion version) throws Exception {
        var client = client(basePath);
        var submodel = submodel("Packaged", version);
        client.postSubmodel(submodel);
        client.submodel(submodel.getId()).putAttachment("Manual", Attachment.of("%PDF".getBytes(
                StandardCharsets.UTF_8), "application/pdf", "manual.pdf"));

        var xml = client.generateSerialization(List.of(), List.of(submodel.getId()), false, SerializationFormat.XML);
        assertThat(xml.contentType()).startsWith("application/xml");
        assertThat(new String(xml.content(), StandardCharsets.UTF_8)).contains(submodel.getId());

        var aasx = client.generateSerialization(List.of(), List.of(submodel.getId()), false,
                SerializationFormat.AASX);
        assertThat(aasx.contentType()).startsWith(SerializationFormat.AASX.mediaType(version));
        var names = new HashSet<String>();
        try (var zip = new ZipInputStream(new ByteArrayInputStream(aasx.content()))) {
            for (var entry = zip.getNextEntry(); entry != null; entry = zip.getNextEntry()) {
                names.add(entry.getName());
            }
        }
        assertThat(names).contains("docs/manual.pdf", "aasx/xml/content.xml");
    }
}
```

- [ ] **Step 2: Run the tests**

```bash
mvn -B verify -Dgpg.skip=true -pl aas.server/aas.server.spring -am \
    -Dtest='org.eclipse.slm.aas.server.spring.**' -Dsurefire.failIfNoSpecifiedTests=false \
    2>&1 | grep -E 'Tests run: [0-9]+, Failures: [0-9]+, Errors: [0-9]+, Skipped: [0-9]+$|BUILD'
```

Expected: the last `Tests run` line is `Tests run: 148, Failures: 0, Errors: 0, Skipped: 0`, then `BUILD SUCCESS`.

- [ ] **Step 3: Commit**

```bash
git add aas.server/aas.server.spring/pom.xml \
        aas.server/aas.server.spring/src/test/java/org/eclipse/slm/aas/server/spring/WritableSubmodelContractTest.java
git commit -m "test(spring): Cover submodel, element and attachment writes and XML/AASX serialization with the SDK client"
```

### Task 14: Operation contract tests with the SDK client

`OperationContractTest` calls the operations of `urn:aas-sdk:test:sm:operations` with the SDK's `SubmodelServiceClient` on all three writable endpoints: sync full and `$value`, a failing operation (409 → `ConflictException`), async with `awaitOperationResult[ValueOnly]`, `Finished` status after the 302, unknown and foreign handles (404), a running call (`Running` status), a failed and a timed-out call.

**Files:**
- Create: `aas.server/aas.server.spring/src/test/java/org/eclipse/slm/aas/server/spring/OperationContractTest.java`

- [ ] **Step 1: Make the changes**

Apply the patches with `git apply` (or make the same edits by hand) and create the new files exactly as shown.


`aas.server/aas.server.spring/src/test/java/org/eclipse/slm/aas/server/spring/OperationContractTest.java` (new, complete content):

```java
package org.eclipse.slm.aas.server.spring;

import org.eclipse.digitaltwin.aas4j.v3.model.DataTypeDefXsd;
import org.eclipse.digitaltwin.aas4j.v3.model.ExecutionState;
import org.eclipse.digitaltwin.aas4j.v3.model.OperationVariable;
import org.eclipse.digitaltwin.aas4j.v3.model.Property;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultOperationRequest;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultOperationVariable;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultProperty;
import org.eclipse.slm.aas.clients.core.async.AsyncHandle;
import org.eclipse.slm.aas.clients.core.async.AsyncStatus;
import org.eclipse.slm.aas.clients.core.error.ConflictException;
import org.eclipse.slm.aas.clients.core.error.NotFoundException;
import org.eclipse.slm.aas.clients.core.profile.DetectionFallback;
import org.eclipse.slm.aas.clients.submodelrepository.SubmodelRepositoryClient;
import org.eclipse.slm.aas.clients.submodelservice.SubmodelServiceClient;
import org.eclipse.slm.aas.core.operation.OperationRequestValueOnly;
import org.eclipse.slm.aas.core.valueonly.ValueOnly;
import org.eclipse.slm.aas.core.version.ApiVersion;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;

import javax.xml.datatype.DatatypeFactory;
import java.time.Duration;
import java.util.List;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Synchronous and asynchronous operation calls with the SDK's Submodel Service client against the writable
 * endpoints, in both forms (full and ValueOnly), including the 302 of the status endpoint, failures and timeouts.
 */
@SpringBootTest(classes = TestApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class OperationContractTest {

    private static final Duration WAIT = Duration.ofSeconds(10);
    private static final Duration POLL = Duration.ofMillis(20);

    @LocalServerPort
    int port;

    static Stream<Arguments> endpoints() {
        return Stream.of(Arguments.of("/w30/tenant-1", ApiVersion.V3_0), Arguments.of("/w31", ApiVersion.V3_1),
                Arguments.of("/w32", ApiVersion.V3_2));
    }

    private SubmodelServiceClient operations(String basePath) {
        return SubmodelRepositoryClient.builder("http://localhost:" + port + basePath)
                .detectProfile(DetectionFallback.FAIL).build().submodel(MemorySubmodelProvider.OPERATIONS_ID);
    }

    private static OperationVariable variable(String idShort, int value) {
        return new DefaultOperationVariable.Builder().value(new DefaultProperty.Builder().idShort(idShort)
                .valueType(DataTypeDefXsd.INT).value(String.valueOf(value)).build()).build();
    }

    private static DefaultOperationRequest request(List<OperationVariable> inputs, Duration timeout)
            throws Exception {
        return new DefaultOperationRequest.Builder().inputArguments(inputs)
                .clientTimeoutDuration(DatatypeFactory.newInstance().newDuration(timeout.toMillis())).build();
    }

    @ParameterizedTest
    @MethodSource("endpoints")
    void invokesSynchronously(String basePath, ApiVersion version) throws Exception {
        var client = operations(basePath);

        var result = client.invokeOperation("Add", request(List.of(variable("a", 2), variable("b", 3)), WAIT));
        assertThat(result.getExecutionState()).isEqualTo(ExecutionState.COMPLETED);
        assertThat(result.getSuccess()).isTrue();
        assertThat(((Property) result.getOutputArguments().getFirst().getValue()).getValue()).isEqualTo("5");

        var value = client.invokeOperationValueOnly("Add",
                OperationRequestValueOnly.of(ValueOnly.parse("{\"a\":4,\"b\":5}"), WAIT));
        assertThat(value.isSuccess()).isTrue();
        assertThat(value.output().orElseThrow().get("sum").toString()).isEqualTo("9");

        assertThatThrownBy(() -> client.invokeOperation("Fail", request(List.of(), WAIT)))
                .isInstanceOf(ConflictException.class);
    }

    @ParameterizedTest
    @MethodSource("endpoints")
    void invokesAsynchronouslyAndAwaitsTheResult(String basePath, ApiVersion version) throws Exception {
        var client = operations(basePath);

        var handle = client.invokeOperationAsync("Add", request(List.of(variable("a", 1), variable("b", 2)), WAIT));
        var result = client.awaitOperationResult("Add", handle, WAIT, POLL);
        assertThat(result.getExecutionState()).isEqualTo(ExecutionState.COMPLETED);
        assertThat(((Property) result.getOutputArguments().getFirst().getValue()).getValue()).isEqualTo("3");
        assertThat(client.getOperationStatus("Add", handle)).isInstanceOf(AsyncStatus.Finished.class);

        var valueHandle = client.invokeOperationAsyncValueOnly("Add",
                OperationRequestValueOnly.of(ValueOnly.parse("{\"a\":10,\"b\":20}"), WAIT));
        var value = client.awaitOperationResultValueOnly("Add", valueHandle, WAIT, POLL);
        assertThat(value.output().orElseThrow().get("sum").toString()).isEqualTo("30");

        assertThatThrownBy(() -> client.getOperationStatus("Add", new AsyncHandle("unknown")))
                .isInstanceOf(NotFoundException.class);
        assertThatThrownBy(() -> client.getOperationResult("Sleep", handle))
                .isInstanceOf(NotFoundException.class);
    }

    @ParameterizedTest
    @MethodSource("endpoints")
    void reportsRunningFailedAndTimedOutExecutions(String basePath, ApiVersion version) throws Exception {
        var client = operations(basePath);

        var running = client.invokeOperationAsync("Sleep", request(List.of(variable("millis", 500)), WAIT));
        assertThat(client.getOperationStatus("Sleep", running)).isInstanceOfSatisfying(AsyncStatus.Running.class,
                status -> assertThat(status.result().executionState().value()).isIn("Initiated", "Running"));
        assertThat(client.awaitOperationResult("Sleep", running, WAIT, POLL).getExecutionState())
                .isEqualTo(ExecutionState.COMPLETED);

        var failed = client.awaitOperationResult("Fail",
                client.invokeOperationAsync("Fail", request(List.of(), WAIT)), WAIT, POLL);
        assertThat(failed.getExecutionState()).isEqualTo(ExecutionState.FAILED);
        assertThat(failed.getSuccess()).isFalse();
        assertThat(failed.getMessages().getFirst().getText()).isEqualTo("Operation Fail always fails");

        var timedOut = client.awaitOperationResult("Sleep", client.invokeOperationAsync("Sleep",
                request(List.of(variable("millis", 60_000)), Duration.ofMillis(200))), WAIT, POLL);
        assertThat(timedOut.getExecutionState()).isEqualTo(ExecutionState.TIMEOUT);
    }
}
```

- [ ] **Step 2: Run the tests**

```bash
mvn -B verify -Dgpg.skip=true -pl aas.server/aas.server.spring -am \
    -Dtest='org.eclipse.slm.aas.server.spring.**' -Dsurefire.failIfNoSpecifiedTests=false \
    2>&1 | grep -E 'Tests run: [0-9]+, Failures: [0-9]+, Errors: [0-9]+, Skipped: [0-9]+$|BUILD'
```

Expected: the last `Tests run` line is `Tests run: 157, Failures: 0, Errors: 0, Skipped: 0`, then `BUILD SUCCESS`.

- [ ] **Step 3: Commit**

```bash
git add aas.server/aas.server.spring/src/test/java/org/eclipse/slm/aas/server/spring/OperationContractTest.java
git commit -m "test(spring): Cover synchronous and asynchronous operation calls with the SDK client"
```

### Task 15: Shell, AAS Service and concept description contract tests

`WritableShellContractTest` uses `AasRepositoryClient`, `AasServiceClient` and `ConceptDescriptionRepositoryClient` with `DetectionFallback.FAIL` (all three detect SSP-001 on the writable endpoints): shell CRUD with 409 and upsert, asset information, thumbnails, submodel references with 409, a superpath element write and `deleteSubmodel` with its reference, `PUT /aas`, concept description CRUD. `WritableEndpointHttpTest` now checks every new route on the read-only `/v32` (501). The phase 3 contract tests (`AasRepositoryContractTest`, `AasServiceContractTest`, `ConceptDescriptionRepositoryContractTest`) stay unchanged and green: the read-only endpoints still announce SSP-002 and nothing for concept descriptions.

**Files:**
- Modify: `aas.server/aas.server.spring/src/test/java/org/eclipse/slm/aas/server/spring/WritableEndpointHttpTest.java`
- Create: `aas.server/aas.server.spring/src/test/java/org/eclipse/slm/aas/server/spring/WritableShellContractTest.java`

- [ ] **Step 1: Make the changes**

Apply the patches with `git apply` (or make the same edits by hand) and create the new files exactly as shown.


`aas.server/aas.server.spring/src/test/java/org/eclipse/slm/aas/server/spring/WritableEndpointHttpTest.java` (patch):

```diff
diff --git a/aas.server/aas.server.spring/src/test/java/org/eclipse/slm/aas/server/spring/WritableEndpointHttpTest.java b/aas.server/aas.server.spring/src/test/java/org/eclipse/slm/aas/server/spring/WritableEndpointHttpTest.java
index 205e6b6..13c8202 100644
--- a/aas.server/aas.server.spring/src/test/java/org/eclipse/slm/aas/server/spring/WritableEndpointHttpTest.java
+++ b/aas.server/aas.server.spring/src/test/java/org/eclipse/slm/aas/server/spring/WritableEndpointHttpTest.java
@@ -16,8 +16,8 @@ import static org.assertj.core.api.Assertions.assertThat;
 
 /**
  * The writable endpoints over raw HTTP where the request format matters: {@code multipart/form-data} uploads in the
- * V3.0/V3.1 form (part {@code fileName}) and the V3.2 form (file name in the part), and a write to a read-only
- * endpoint.
+ * V3.0/V3.1 form (part {@code fileName}) and the V3.2 form (file name in the part), and every route of the
+ * capabilities on a read-only endpoint (501).
  */
 @SpringBootTest(classes = TestApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
 class WritableEndpointHttpTest {
@@ -75,10 +75,30 @@ class WritableEndpointHttpTest {
     }
 
     @Test
-    void readOnlyEndpointsStillAnswer501ForWrites() throws Exception {
-        var fixture = "/v32/submodels/" + IdEncoder.encode(FixtureProvider.FIXTURE_ID);
-        assertThat(send("PUT", fixture + "/submodel-elements/Manual/attachment", "multipart/form-data; boundary=b",
-                form(false, "x.pdf", "x")).statusCode()).isEqualTo(501);
-        assertThat(send("DELETE", fixture, null, null).statusCode()).isEqualTo(501);
+    void readOnlyEndpointsAnswer501ForEveryNewRoute() throws Exception {
+        var shell = "/shells/" + IdEncoder.encode(FixtureShellProvider.FIXTURE_SHELL_ID);
+        var submodel = "/submodels/" + IdEncoder.encode(FixtureProvider.FIXTURE_ID);
+        var element = submodel + "/submodel-elements/Reset";
+        var cd = "/concept-descriptions/" + IdEncoder.encode(FixtureConceptDescriptionProvider.PLAIN_ID);
+        var routes = new String[][] {
+                {"POST", "/shells"}, {"PUT", shell}, {"DELETE", shell}, {"PUT", "/aas"},
+                {"PUT", shell + "/asset-information"}, {"PUT", shell + "/asset-information/thumbnail"},
+                {"DELETE", "/aas/asset-information/thumbnail"}, {"POST", shell + "/submodel-refs"},
+                {"DELETE", shell + "/submodel-refs/" + IdEncoder.encode(FixtureProvider.FIXTURE_ID)},
+                {"POST", "/submodels"}, {"PUT", submodel}, {"PATCH", submodel}, {"DELETE", submodel},
+                {"PATCH", submodel + "/$metadata"}, {"PATCH", submodel + "/$value"},
+                {"POST", submodel + "/submodel-elements"}, {"PUT", element}, {"POST", element}, {"PATCH", element},
+                {"DELETE", element}, {"PATCH", element + "/$metadata"}, {"PATCH", element + "/$value"},
+                {"PUT", submodel + "/submodel-elements/Manual/attachment"},
+                {"DELETE", submodel + "/submodel-elements/Manual/attachment"},
+                {"POST", element + "/invoke"}, {"POST", element + "/invoke/$value"},
+                {"POST", element + "/invoke-async"}, {"POST", element + "/invoke-async/$value"},
+                {"GET", element + "/operation-status/h"}, {"GET", element + "/operation-results/h"},
+                {"GET", element + "/operation-results/h/$value"}, {"DELETE", shell + "/submodels/x"},
+                {"POST", "/concept-descriptions"}, {"PUT", cd}, {"DELETE", cd}};
+        for (var route : routes) {
+            assertThat(send(route[0], "/v32" + route[1], "application/json", "{}".getBytes(StandardCharsets.UTF_8))
+                    .statusCode()).as(route[0] + " " + route[1]).isEqualTo(501);
+        }
     }
 }
```

`aas.server/aas.server.spring/src/test/java/org/eclipse/slm/aas/server/spring/WritableShellContractTest.java` (new, complete content):

```java
package org.eclipse.slm.aas.server.spring;

import org.eclipse.digitaltwin.aas4j.v3.model.ConceptDescription;
import org.eclipse.digitaltwin.aas4j.v3.model.DataTypeDefXsd;
import org.eclipse.digitaltwin.aas4j.v3.model.KeyTypes;
import org.eclipse.digitaltwin.aas4j.v3.model.Property;
import org.eclipse.digitaltwin.aas4j.v3.model.Reference;
import org.eclipse.digitaltwin.aas4j.v3.model.ReferenceTypes;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultConceptDescription;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultKey;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultProperty;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultReference;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultSubmodel;
import org.eclipse.slm.aas.clients.conceptdescriptionrepository.ConceptDescriptionRepositoryClient;
import org.eclipse.slm.aas.clients.core.error.ConflictException;
import org.eclipse.slm.aas.clients.core.error.NotFoundException;
import org.eclipse.slm.aas.clients.core.profile.DetectionFallback;
import org.eclipse.slm.aas.clients.shellrepository.AasRepositoryClient;
import org.eclipse.slm.aas.clients.shellservice.AasServiceClient;
import org.eclipse.slm.aas.clients.submodelrepository.SubmodelRepositoryClient;
import org.eclipse.slm.aas.core.attachment.Attachment;
import org.eclipse.slm.aas.core.paging.PageRequest;
import org.eclipse.slm.aas.core.profile.AasRepositoryProfile;
import org.eclipse.slm.aas.core.profile.AasServiceProfile;
import org.eclipse.slm.aas.core.profile.ConceptDescriptionRepositoryProfile;
import org.eclipse.slm.aas.core.version.ApiVersion;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;

import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The SDK's AAS Repository, AAS Service and Concept Description Repository clients against the writable endpoints:
 * they detect the Full profiles (SSP-001) with {@link DetectionFallback#FAIL} and use shell, asset information,
 * thumbnail, submodel reference, superpath and concept description writes.
 */
@SpringBootTest(classes = TestApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class WritableShellContractTest {

    @LocalServerPort
    int port;

    static Stream<Arguments> endpoints() {
        return Stream.of(Arguments.of("/w30/tenant-1", ApiVersion.V3_0), Arguments.of("/w31", ApiVersion.V3_1),
                Arguments.of("/w32", ApiVersion.V3_2));
    }

    private String url(String basePath) {
        return "http://localhost:" + port + basePath;
    }

    private AasRepositoryClient shells(String basePath) {
        return AasRepositoryClient.builder(url(basePath)).detectProfile(DetectionFallback.FAIL).build();
    }

    private static String id(String kind, String name, ApiVersion version) {
        return "urn:aas-sdk:test:" + kind + ":" + name + ":" + version;
    }

    @ParameterizedTest
    @MethodSource("endpoints")
    void detectsTheFullProfiles(String basePath, ApiVersion version) {
        assertThat(shells(basePath).activeProfiles().profiles())
                .containsExactly(AasRepositoryProfile.of(version, "SSP-001").orElseThrow());
        assertThat(AasServiceClient.builder(url(basePath)).detectProfile(DetectionFallback.FAIL).build()
                .activeProfiles().profiles()).containsExactly(AasServiceProfile.of(version, "SSP-001").orElseThrow());
        assertThat(ConceptDescriptionRepositoryClient.builder(url(basePath)).detectProfile(DetectionFallback.FAIL)
                .build().activeProfiles().profiles())
                .containsExactly(ConceptDescriptionRepositoryProfile.of(version, "SSP-001").orElseThrow());
    }

    @ParameterizedTest
    @MethodSource("endpoints")
    void createsReplacesAndDeletesShells(String basePath, ApiVersion version) {
        var client = shells(basePath);
        var shell = FixtureShellProvider.shell(id("aas", "Crud", version), "Crud");

        assertThat(client.postShell(shell).getId()).isEqualTo(shell.getId());
        assertThatThrownBy(() -> client.postShell(shell)).isInstanceOf(ConflictException.class);
        shell.setIdShort("Replaced");
        client.putShell(shell);
        assertThat(client.getShell(shell.getId()).getIdShort()).isEqualTo("Replaced");
        assertThat(client.upsertShell(FixtureShellProvider.shell(id("aas", "Upserted", version), "Upserted"))
                .getIdShort()).isEqualTo("Upserted");
        client.deleteShell(shell.getId());
        assertThat(client.findShell(shell.getId())).isEmpty();
        assertThatThrownBy(() -> client.deleteShell(shell.getId())).isInstanceOf(NotFoundException.class);
    }

    @ParameterizedTest
    @MethodSource("endpoints")
    void writesAssetInformationThumbnailsAndReferences(String basePath, ApiVersion version) {
        var client = shells(basePath);
        var shellId = id("aas", "Parts", version);
        client.postShell(FixtureShellProvider.shell(shellId, "Parts"));
        var shell = client.shell(shellId);

        var info = shell.getAssetInformation();
        info.setGlobalAssetId("urn:aas-sdk:test:asset:changed");
        shell.putAssetInformation(info);
        assertThat(shell.getAssetInformation().getGlobalAssetId()).isEqualTo("urn:aas-sdk:test:asset:changed");

        assertThat(shell.findThumbnail()).isEmpty();
        shell.putThumbnail(Attachment.of(new byte[] {1, 2, 3}, "image/png", "parts.png"));
        assertThat(shell.getThumbnail().content()).containsExactly(1, 2, 3);
        shell.deleteThumbnail();
        assertThat(shell.findThumbnail()).isEmpty();

        var submodelId = id("sm", "Referenced", version);
        Reference reference = new DefaultReference.Builder().type(ReferenceTypes.MODEL_REFERENCE)
                .keys(new DefaultKey.Builder().type(KeyTypes.SUBMODEL).value(submodelId).build()).build();
        shell.postSubmodelReference(reference);
        assertThatThrownBy(() -> shell.postSubmodelReference(reference)).isInstanceOf(ConflictException.class);
        assertThat(shell.getAllSubmodelReferences(PageRequest.unpaged()).items()).hasSize(1);
        shell.deleteSubmodelReference(submodelId);
        assertThat(shell.getAllSubmodelReferences(PageRequest.unpaged()).items()).isEmpty();
    }

    @ParameterizedTest
    @MethodSource("endpoints")
    void writesThroughTheSuperpathsAndDeletesSubmodelsWithTheirReference(String basePath, ApiVersion version) {
        var submodelId = id("sm", "Superpath", version);
        SubmodelRepositoryClient.builder(url(basePath)).build()
                .postSubmodel(new DefaultSubmodel.Builder().id(submodelId).idShort("Superpath").build());
        var shellId = id("aas", "Superpath", version);
        var client = shells(basePath);
        client.postShell(FixtureShellProvider.shell(shellId, "Superpath", submodelId));
        var shell = client.shell(shellId);

        shell.submodel(submodelId).postSubmodelElement(new DefaultProperty.Builder().idShort("Speed")
                .valueType(DataTypeDefXsd.INT).value("7").build());
        assertThat(((Property) shell.submodel(submodelId).getSubmodelElement("Speed")).getValue()).isEqualTo("7");

        shell.deleteSubmodel(submodelId);
        assertThat(SubmodelRepositoryClient.builder(url(basePath)).build().findSubmodel(submodelId)).isEmpty();
        assertThat(client.getShell(shellId).getSubmodels()).isEmpty();
    }

    @ParameterizedTest
    @MethodSource("endpoints")
    void replacesTheShellOfTheAasServiceForm(String basePath, ApiVersion version) {
        var service = AasServiceClient.builder(url(basePath)).detectProfile(DetectionFallback.FAIL).build();
        var shell = service.getAssetAdministrationShell();
        shell.setIdShort("Renamed" + version.minor());
        service.putAssetAdministrationShell(shell);
        assertThat(service.getAssetAdministrationShell().getIdShort()).isEqualTo("Renamed" + version.minor());
    }

    @ParameterizedTest
    @MethodSource("endpoints")
    void createsReplacesAndDeletesConceptDescriptions(String basePath, ApiVersion version) {
        var client = ConceptDescriptionRepositoryClient.builder(url(basePath)).detectProfile(DetectionFallback.FAIL)
                .build();
        ConceptDescription conceptDescription = new DefaultConceptDescription.Builder()
                .id(id("cd", "Speed", version)).idShort("Speed").build();

        assertThat(client.postConceptDescription(conceptDescription).getIdShort()).isEqualTo("Speed");
        assertThatThrownBy(() -> client.postConceptDescription(conceptDescription))
                .isInstanceOf(ConflictException.class);
        conceptDescription.setIdShort("Velocity");
        client.putConceptDescription(conceptDescription);
        assertThat(client.getConceptDescription(conceptDescription.getId()).getIdShort()).isEqualTo("Velocity");
        client.deleteConceptDescription(conceptDescription.getId());
        assertThat(client.findConceptDescription(conceptDescription.getId())).isEmpty();
        assertThat(client.getAllConceptDescriptions(PageRequest.unpaged()).items())
                .extracting(ConceptDescription::getId).doesNotContain(conceptDescription.getId());
    }
}
```

- [ ] **Step 2: Run the tests**

```bash
mvn -B verify -Dgpg.skip=true -pl aas.server/aas.server.spring -am \
    -Dtest='org.eclipse.slm.aas.server.spring.**' -Dsurefire.failIfNoSpecifiedTests=false \
    2>&1 | grep -E 'Tests run: [0-9]+, Failures: [0-9]+, Errors: [0-9]+, Skipped: [0-9]+$|BUILD'
```

Expected: the last `Tests run` line is `Tests run: 175, Failures: 0, Errors: 0, Skipped: 0`, then `BUILD SUCCESS`.

- [ ] **Step 3: Commit**

```bash
git add aas.server/aas.server.spring/src/test/java/org/eclipse/slm/aas/server/spring/WritableEndpointHttpTest.java \
        aas.server/aas.server.spring/src/test/java/org/eclipse/slm/aas/server/spring/WritableShellContractTest.java
git commit -m "test(spring): Cover shell, thumbnail, reference, superpath and concept description writes and the 501 of read-only endpoints"
```

### Task 16: BaSyx comparison of write status codes

`BasyxWriteComparisonTest` sends the same sequence of 41 write requests to `/w30/tenant-1` and to BaSyx and asserts the SDK's statuses and BaSyx's (the SDK's except the deviations of the verified facts, asserted in `BASYX_DEVIATIONS`, so that a BaSyx upgrade shows a change). It uses its own ids, so it does not disturb the other tests of the shared Spring context.

**Files:**
- Create: `aas.server/aas.server.spring/src/test/java/org/eclipse/slm/aas/server/spring/BasyxWriteComparisonTest.java`

- [ ] **Step 1: Make the changes**

Apply the patches with `git apply` (or make the same edits by hand) and create the new files exactly as shown.


`aas.server/aas.server.spring/src/test/java/org/eclipse/slm/aas/server/spring/BasyxWriteComparisonTest.java` (new, complete content):

```java
package org.eclipse.slm.aas.server.spring;

import org.eclipse.digitaltwin.aas4j.v3.model.AssetAdministrationShell;
import org.eclipse.digitaltwin.aas4j.v3.model.AssetInformation;
import org.eclipse.digitaltwin.aas4j.v3.model.ConceptDescription;
import org.eclipse.digitaltwin.aas4j.v3.model.DataTypeDefXsd;
import org.eclipse.digitaltwin.aas4j.v3.model.KeyTypes;
import org.eclipse.digitaltwin.aas4j.v3.model.Reference;
import org.eclipse.digitaltwin.aas4j.v3.model.ReferenceTypes;
import org.eclipse.digitaltwin.aas4j.v3.model.Submodel;
import org.eclipse.digitaltwin.aas4j.v3.model.SubmodelElement;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultConceptDescription;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultKey;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultProperty;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultReference;
import org.eclipse.slm.aas.core.id.IdEncoder;
import org.eclipse.slm.aas.core.json.AasJson;
import org.eclipse.slm.aas.testcontainers.AasEnvironmentTestContainer;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Compares the status codes of writes of the V3.0 writable endpoint ({@code /w30/tenant-1}) with BaSyx
 * (aas-environment m15, V3.0): the same sequence of requests on both (create, conflict, replace, patch, element,
 * attachment, shell, reference, thumbnail and concept description writes, deletes and their repetition). The SDK
 * answers what {@link Step#expected()} says; BaSyx the same except for {@link #BASYX_DEVIATIONS}. Operations are not
 * compared: BaSyx invokes them only through a configured delegation.
 */
@Testcontainers
@SpringBootTest(classes = TestApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class BasyxWriteComparisonTest {

    @Container
    static final AasEnvironmentTestContainer BASYX = AasEnvironmentTestContainer.builder().build();

    @LocalServerPort
    int port;

    private final HttpClient http = HttpClient.newHttpClient();

    /** A request and the status the SDK answers (the specification's, V3.0). */
    record Step(String name, String method, String path, String contentType, byte[] body, int expected) {
    }

    private static byte[] json(Object model, Class<?> type) {
        try {
            return AasJson.mapper().writerFor(type).writeValueAsBytes(model);
        } catch (Exception e) {
            throw new AssertionError(e);
        }
    }

    private static List<Step> steps() {
        var smId = "urn:aas-sdk:test:sm:compare-writes";
        var sm = "/submodels/" + IdEncoder.encode(smId);
        var submodel = FixtureProvider.fixture();
        submodel.setId(smId);
        var other = FixtureProvider.fixture();
        other.setId("urn:aas-sdk:test:sm:other");
        var missing = FixtureProvider.fixture();
        missing.setId("urn:aas-sdk:test:sm:missing");
        var pressure = new DefaultProperty.Builder().idShort("Pressure").valueType(DataTypeDefXsd.INT).value("1")
                .build();
        var invalid = new DefaultProperty.Builder().idShort("9lives").valueType(DataTypeDefXsd.INT).value("1")
                .build();
        var renamed = new DefaultProperty.Builder().idShort("Other").valueType(DataTypeDefXsd.INT).value("1").build();
        var shellId = "urn:aas-sdk:test:aas:compare-writes";
        var shell = "/shells/" + IdEncoder.encode(shellId);
        AssetAdministrationShell shellBody = FixtureShellProvider.shell(shellId, "CompareWrites");
        var otherShell = FixtureShellProvider.shell("urn:aas-sdk:test:aas:other", "Other");
        Reference reference = new DefaultReference.Builder().type(ReferenceTypes.MODEL_REFERENCE)
                .keys(new DefaultKey.Builder().type(KeyTypes.SUBMODEL).value(smId).build()).build();
        var cdId = "urn:aas-sdk:test:cd:compare-writes";
        ConceptDescription cdBody = new DefaultConceptDescription.Builder().id(cdId).idShort("Compare").build();
        var cd = "/concept-descriptions/" + IdEncoder.encode(cdId);
        var form = ("--b\r\nContent-Disposition: form-data; name=\"fileName\"\r\n\r\nmanual.pdf\r\n"
                + "--b\r\nContent-Disposition: form-data; name=\"file\"; filename=\"manual.pdf\"\r\n"
                + "Content-Type: application/pdf\r\n\r\n%PDF\r\n--b--\r\n").getBytes(StandardCharsets.UTF_8);
        var j = "application/json";
        var multipart = "multipart/form-data; boundary=b";
        return List.of(
                new Step("POST submodel", "POST", "/submodels", j, json(submodel, Submodel.class), 201),
                new Step("POST submodel again", "POST", "/submodels", j, json(submodel, Submodel.class), 409),
                new Step("POST submodel without body", "POST", "/submodels", j, new byte[0], 400),
                new Step("PUT submodel", "PUT", sm, j, json(submodel, Submodel.class), 204),
                new Step("PUT submodel other id", "PUT", sm, j, json(other, Submodel.class), 400),
                new Step("PUT missing submodel", "PUT", "/submodels/" + IdEncoder.encode(missing.getId()),
                        j, json(missing, Submodel.class), 204),
                new Step("PATCH submodel $value", "PATCH", sm + "/$value",
                        j, "{\"Count\":7}".getBytes(StandardCharsets.UTF_8), 204),
                new Step("POST element", "POST", sm + "/submodel-elements",
                        j, json(pressure, SubmodelElement.class), 201),
                new Step("POST element again", "POST", sm + "/submodel-elements",
                        j, json(pressure, SubmodelElement.class), 409),
                new Step("POST element invalid idShort", "POST", sm + "/submodel-elements",
                        j, json(invalid, SubmodelElement.class), 400),
                new Step("POST element below collection", "POST", sm + "/submodel-elements/Nameplate",
                        j, json(pressure, SubmodelElement.class), 201),
                new Step("POST element below missing", "POST", sm + "/submodel-elements/Missing",
                        j, json(pressure, SubmodelElement.class), 404),
                new Step("PUT element", "PUT", sm + "/submodel-elements/Pressure",
                        j, json(pressure, SubmodelElement.class), 204),
                new Step("PUT element other idShort", "PUT", sm + "/submodel-elements/Enabled",
                        j, json(renamed, SubmodelElement.class), 400),
                new Step("PATCH element $value", "PATCH", sm + "/submodel-elements/Pressure/$value",
                        j, "\"5\"".getBytes(StandardCharsets.UTF_8), 204),
                new Step("DELETE element", "DELETE", sm + "/submodel-elements/Pressure", null, null, 204),
                new Step("DELETE element again", "DELETE", sm + "/submodel-elements/Pressure", null, null, 404),
                new Step("PUT attachment", "PUT", sm + "/submodel-elements/Manual/attachment", multipart, form, 204),
                new Step("GET attachment", "GET", sm + "/submodel-elements/Manual/attachment", null, null, 200),
                new Step("DELETE attachment", "DELETE", sm + "/submodel-elements/Manual/attachment", null, null, 200),
                new Step("PUT attachment of property", "PUT", sm + "/submodel-elements/Count/attachment",
                        multipart, form, 405),
                new Step("POST shell", "POST", "/shells", j, json(shellBody, AssetAdministrationShell.class), 201),
                new Step("POST shell again", "POST", "/shells",
                        j, json(shellBody, AssetAdministrationShell.class), 409),
                new Step("PUT shell", "PUT", shell, j, json(shellBody, AssetAdministrationShell.class), 204),
                new Step("PUT shell other id", "PUT", shell, j, json(otherShell, AssetAdministrationShell.class), 400),
                new Step("PUT asset information", "PUT", shell + "/asset-information",
                        j, json(shellBody.getAssetInformation(), AssetInformation.class), 204),
                new Step("POST submodel reference", "POST", shell + "/submodel-refs",
                        j, json(reference, Reference.class), 201),
                new Step("POST submodel reference again", "POST", shell + "/submodel-refs",
                        j, json(reference, Reference.class), 409),
                new Step("DELETE submodel reference", "DELETE", shell + "/submodel-refs/" + IdEncoder.encode(smId),
                        null, null, 204),
                new Step("DELETE submodel reference again", "DELETE",
                        shell + "/submodel-refs/" + IdEncoder.encode(smId), null, null, 404),
                new Step("PUT thumbnail", "PUT", shell + "/asset-information/thumbnail", multipart, form, 204),
                new Step("GET thumbnail", "GET", shell + "/asset-information/thumbnail", null, null, 200),
                new Step("DELETE thumbnail", "DELETE", shell + "/asset-information/thumbnail", null, null, 200),
                new Step("DELETE shell", "DELETE", shell, null, null, 204),
                new Step("DELETE shell again", "DELETE", shell, null, null, 404),
                new Step("POST concept description", "POST", "/concept-descriptions",
                        j, json(cdBody, ConceptDescription.class), 201),
                new Step("POST concept description again", "POST", "/concept-descriptions",
                        j, json(cdBody, ConceptDescription.class), 409),
                new Step("PUT concept description", "PUT", cd, j, json(cdBody, ConceptDescription.class), 204),
                new Step("DELETE concept description", "DELETE", cd, null, null, 204),
                new Step("DELETE submodel", "DELETE", sm, null, null, 204),
                new Step("DELETE submodel again", "DELETE", sm, null, null, 404));
    }

    /**
     * The statuses of BaSyx m15 that differ from the SDK's, keyed by step; every other step must answer the same.
     * Asserted, so that a BaSyx upgrade shows a change.
     */
    private static final Map<String, Integer> BASYX_DEVIATIONS = Map.of(
            // V3.0 PUT defines 204 and 404; the SDK passes on what the provider did (the in-memory provider creates)
            "PUT missing submodel", 404,
            // BaSyx m15 refuses PATCH /submodels/{id}/$value, even with the complete ValueOnly of the submodel
            "PATCH submodel $value", 400,
            // BaSyx does not check the idShort rule [A-Za-z][A-Za-z0-9_-]* nor the idShort of the path
            "POST element invalid idShort", 201,
            "PUT element other idShort", 204,
            // the attachment of an element that is no File or Blob: the specification lists no status, BaSyx 412
            "PUT attachment of property", 412);

    private Map<String, Integer> run(String baseUrl) throws Exception {
        var statuses = new LinkedHashMap<String, Integer>();
        for (var step : steps()) {
            var builder = HttpRequest.newBuilder(URI.create(baseUrl + step.path())).header("Accept", "*/*")
                    .method(step.method(), step.body() == null ? HttpRequest.BodyPublishers.noBody()
                            : HttpRequest.BodyPublishers.ofByteArray(step.body()));
            if (step.contentType() != null) {
                builder.header("Content-Type", step.contentType());
            }
            statuses.put(step.name(), http.send(builder.build(), HttpResponse.BodyHandlers.discarding())
                    .statusCode());
        }
        return statuses;
    }

    @Test
    void writeStatusCodesMatchBasyxExceptForTheKnownDeviations() throws Exception {
        var expected = new LinkedHashMap<String, Integer>();
        steps().forEach(step -> expected.put(step.name(), step.expected()));
        var expectedBasyx = new LinkedHashMap<>(expected);
        expectedBasyx.putAll(BASYX_DEVIATIONS);

        assertThat(run("http://localhost:" + port + "/w30/tenant-1")).containsExactlyEntriesOf(expected);
        assertThat(run(BASYX.getExternalUrl())).containsExactlyEntriesOf(expectedBasyx);
    }
}
```

- [ ] **Step 2: Run the tests**

```bash
mvn -B verify -Dgpg.skip=true -pl aas.server/aas.server.spring -am \
    -Dtest='org.eclipse.slm.aas.server.spring.BasyxWriteComparisonTest' -Dsurefire.failIfNoSpecifiedTests=false \
    2>&1 | grep -E 'Tests run: [0-9]+, Failures: [0-9]+, Errors: [0-9]+, Skipped: [0-9]+$|BUILD'
```

Expected: the last `Tests run` line is `Tests run: 1, Failures: 0, Errors: 0, Skipped: 0`, then `BUILD SUCCESS`. (needs Docker.) Then the Spring command of Task 12: the last `Tests run` line is `Tests run: 176, Failures: 0, Errors: 0, Skipped: 0`, then `BUILD SUCCESS`.

- [ ] **Step 3: Commit**

```bash
git add aas.server/aas.server.spring/src/test/java/org/eclipse/slm/aas/server/spring/BasyxWriteComparisonTest.java
git commit -m "test(spring): Compare the write status codes with BaSyx and record the deviations"
```

### Task 17: Spec notes

Records the phase 4 decisions in the server design (§3.1 capability table: no `$value` PUT, File-only `AttachmentProvider`; §3.3 "Phase 4 decisions" with the AASX path rule and the commons-compress requirement; §5 phase table).

**Files:**
- Modify: `docs/superpowers/specs/2026-12-04-aas-server-redesign-design.md`

- [ ] **Step 1: Make the changes**

Apply the patches with `git apply` (or make the same edits by hand) and create the new files exactly as shown.

`docs/superpowers/specs/2026-12-04-aas-server-redesign-design.md` (patch):

```diff
diff --git a/docs/superpowers/specs/2026-12-04-aas-server-redesign-design.md b/docs/superpowers/specs/2026-12-04-aas-server-redesign-design.md
index d9f8aea..853306f 100644
--- a/docs/superpowers/specs/2026-12-04-aas-server-redesign-design.md
+++ b/docs/superpowers/specs/2026-12-04-aas-server-redesign-design.md
@@ -183,9 +183,9 @@ A matching `TypedShellProvider<K>` exists for shells (`Resource_<uuid>`).
 |---|---|
 | `WritableShellProvider` | POST, PUT and DELETE of shells; `asset-information` PUT; submodel references POST and DELETE |
 | `ThumbnailProvider` | thumbnail GET, PUT, DELETE |
-| `WritableSubmodelProvider` | POST, PUT, PATCH and DELETE of submodels and elements, including `$metadata`/`$value` PATCH and `$value` PUT |
+| `WritableSubmodelProvider` | POST, PUT, PATCH and DELETE of submodels and elements, including `$metadata`/`$value` PATCH (the specification has no `$value` PUT); Blob attachments |
 | `OperationProvider` | synchronous `invoke`. The SDK offers `async` itself: it runs the synchronous call on an executor and keeps handle and status in memory with a configurable TTL. |
-| `AttachmentProvider` | `/attachment` GET, PUT, DELETE |
+| `AttachmentProvider` | `/attachment` GET, PUT, DELETE of File elements |
 | `WritableConceptDescriptionProvider` | POST, PUT, DELETE of concept descriptions |
 
 Without the capability, the endpoint answers 501 with a `Result` body.
@@ -243,6 +243,21 @@ Phase 3 decisions:
 - **`/description`** announces AAS Repository SSP-002 (shell providers), AAS Service SSP-002 (AAS Service form) and Submodel Repository SSP-002 (submodel providers). The Concept Description Repository has no read profile (only Full SSP-001, Query, Signature), so nothing is announced for it. The Concept Description Repository client (and only it) that detects profiles takes the API version from the profiles announced for the other services (they agree on the endpoint's version) and is unrestricted for it, also with `DetectionFallback.FAIL`. An endpoint that serves only concept descriptions announces no profile at all, so that client needs an explicit `apiVersion` there (or the server announces other profiles).
 - **`/serialization`** stays JSON only (XML and AASX answer 501; they need AAS4J's XML serializer and an AASX packager with attachments, which belong to phase 4). Without `aasIds` and `submodelIds` it returns every listable shell and submodel; otherwise exactly the requested ones, each once however often its id is repeated (unknown is 404, a deliberate deviation: the YAML lists 200, 400, 401, 403 and 500 only, but a silently missing shell or submodel would be worse). `includeConceptDescriptions` (default `true`) adds every listable concept description. With `shellRepository(false)` the only shell is the AAS Service shell of the request (§3.3). BaSyx m15 answers 400 without ids and never includes concept descriptions.
 
+Phase 4 decisions:
+- **Capabilities per endpoint and per resource.** A method beyond the read profiles is served (and appears in `Allow`) if at least one provider of the kind has the capability; whether the provider of the addressed resource has it is checked per request: no provider for the id is 404 (400 for `POST`, whose id comes from the body), a provider without the capability 501. Read-only endpoints answer 501 for every write, as before.
+- **Status codes.** `POST` 201 with `Location` and body, 409 if the id or idShort exists, 400 without `id`. `PUT` 204; if the provider returns `PutResult.CREATED`, V3.1 and V3.2 answer 201 with `Location` (the request URL) and body, V3.0 204 (its YAML has no 201). `PATCH` 204. `DELETE` 204, 404 if the provider found nothing. Attachment and thumbnail `PUT` 204, `DELETE` 200 (the YAML). An id or idShort in the body that differs from the path is 400.
+- **idShort** of written elements (and of shells and concept descriptions, if set) must match `[A-Za-z][A-Za-z0-9_-]*` (400); items of a `SubmodelElementList` may have none. BaSyx m15 does not check this.
+- **PATCH** merges the top-level JSON attributes of the body into the current resource (a different `modelType` is 400); `$metadata` PATCH keeps the value attributes; `$value` PATCH applies the ValueOnly through the shared codec (a value that does not fit is 400; Operation and Capability 400). There is no PATCH on `SubmodelElementList` items beyond this and no `$value` PUT.
+- **POST of an element** is checked on a copy of the submodel first (404 parent, 409 duplicate, 400 parent that takes no children), then `createSubmodelElement` is called; `Location` uses the returned path (list items `Readings%5B2%5D`).
+- **Attachments.** File: `AttachmentProvider` (else 501). Blob: the SDK sets or clears `value` and `contentType` and writes the element through `WritableSubmodelProvider`. Other elements 405. Request bodies are `multipart/form-data` with part `file` and, for V3.0/V3.1, part `fileName` (V3.2: the part's file name); the Spring adapter passes the parts it already parsed (`getParts()`), otherwise the core parses the body (RFC 7578).
+- **Thumbnails.** `GET` with a `ThumbnailProvider` serves its content (404 if none); without one, 404 without `defaultThumbnail`, else 501.
+- **Submodel references.** `POST …/submodel-refs` 409 if the merged list already contains the submodel, 400 for a reference without `Submodel` key; `Location` is the superpath (or `/aas/submodels/{id}`). `DELETE` removes only the shell's own reference; a reference contributed through `submodelIdsOf` is 409. `DELETE /shells/{aasId}/submodels/{smId}` (and `/aas/…`) requires the reference (404), deletes the submodel, then the shell's own reference (both providers writable, else 501).
+- **Operations.** `invoke` calls `OperationProvider.invoke`; a `null` result is `success: true`, a missing or non-final `executionState` becomes `Completed`. `$value` requests are parsed as a JSON tree (Jackson has no `java.time.Duration` here) and their arguments applied to copies of the operation's variables; `clientTimeoutDuration` is an xs:duration (400 if invalid); the SDK enforces it for async calls only, synchronous calls pass it to the provider in the request. Not an Operation 405.
+- **Async** (`AsyncOperations` on the endpoint builder: executor, default timeout 1 h, result TTL 10 min, at most 1000 executions, clock). `invoke-async[/$value]` 202 with `Location: …/operation-status/{handleId}` (a random UUID, bound to submodel, path and principal name; anything else is 404). `operation-status` 200 with a `BaseOperationResult` while `Initiated`/`Running`, then 302 to `operation-results/{handleId}[/$value]` (as the call was started). Timeout: `Timeout` and the call is interrupted. A thrown `AasServerException` gives `Failed` with its message, another exception `Failed` with a correlation id (logged). Full store 503. Executions live in memory per endpoint and JVM; they are lost on restart and not shared between instances. V3.1's `invoke-asnyc` typo is not served.
+- **`/serialization`** negotiates `Accept`: JSON (`application/json`, `*/*`, none), XML (`application/xml`, `text/xml`), AASX (`application/asset-administration-shell-package+xml`, `application/aas+zip`); XML and AASX need `aas4j-dataformat-xml` / `-aasx` on the class path (optional dependencies of `aas.server.core`), otherwise 501. AASX packs File contents (`AttachmentProvider`) and thumbnails (`ThumbnailProvider`) whose path is absolute (`/…`); AAS4J cannot pack relative paths and skips them with a warning. `aas4j-dataformat-aasx` (poi-ooxml 5.5) needs commons-compress 1.28; dependency trees that bring an older one (e.g. Testcontainers 1.24) fail at run time with `NoSuchMethodError`, so applications pin it.
+- **`/description`** announces SSP-001 instead of SSP-002 when every provider of the service has every capability of its Full profile: Submodel Repository all submodel providers `WritableSubmodelProvider`, `OperationProvider` and `AttachmentProvider`; AAS Repository and AAS Service all shell providers `WritableShellProvider` and `ThumbnailProvider` and the submodel providers full as above; Concept Description Repository SSP-001 when all its providers are writable (nothing otherwise). Mixed endpoints stay SSP-002 although they serve the writes of their writable providers, so clients that detect profiles allow writes only on fully capable endpoints.
+- **BaSyx comparison** (`BasyxWriteComparisonTest`): the same write sequence answers the same statuses except PUT of a missing submodel (BaSyx 404, SDK what the provider did), `PATCH /submodels/{id}/$value` (BaSyx 400), the idShort checks (BaSyx accepts) and the attachment of a Property (BaSyx 412, SDK 405).
+
 ### 3.4 Serialisation (AAS4J)
 
 Requirement: every AAS model object is serialised with AAS4J, otherwise the output does not conform to the specification.
@@ -365,7 +380,7 @@ Every phase is planned, implemented with reviews, merged into `main` with `--no-
 | 1 | Extract `aas.core` from `aas.clients.core`, switch the clients over, replace `aas.clients.bom` with `aas.bom`. No behaviour change; all client tests stay green. Update `docs/clients/*` (imports, BOM) in the same merge, because SLM is migrating against the snapshot. **Done** (§2.1). |
 | 2 | `aas.server.core` + `aas.server.spring` (foundation): providers, `TypedSubmodelProvider`, `AasEndpoint`, read access to the Submodel Repository (elements, `$value`, `$metadata`, `$reference`, `$path`, `level`/`extent`, paging), errors, `/description`, base-path variables, AAS4J mapper, `RequestContext`, URL building. `/serialization` was pulled forward as JSON of submodels (part of SSP-002, which `/description` announces). **Done** (`docs/superpowers/plans/2026-12-04-server-phase2-core-submodels.md`). |
 | 3 | Shells and concept descriptions, read access: AAS Repository with superpaths, `submodelIdsOf`, `TypedShellProvider`, AAS Service form, Concept Description Repository, `/serialization` with shells and concept descriptions (JSON; XML and AASX moved to phase 4). `RouteParser.isApiRoot` knows `shells`, `aas` and `concept-descriptions`, so that the overlap detection of `AasEndpoint` covers e.g. `/api` vs `/api/shells`. Decisions in §3.3. |
-| 4 | Optional capabilities: writing, operations (sync and SDK-provided async), attachments, thumbnails, `/serialization` as XML and AASX. |
+| 4 | Optional capabilities: writing, operations (sync and SDK-provided async), attachments, thumbnails, `/serialization` as XML and AASX, SSP-001 in `/description`. Decisions in §3.3. |
 | 5 | `aas.server.remote`: `RemoteSubmodelProvider`, `RegistrySynchronizer`. |
 | 6 | OpenAPI groups. Move `SubmodelUtils` to `aas.model`, delete `aas.repositories` and the `aas.model` types only it used. Docs: `docs/server/README.md`, `docs/server/MIGRATION.md` (with the SLM mapping of §3.9 and the URL changes), `docs/server/MIGRATION-AGENT.md`, root README. |
 
```

- [ ] **Step 2: Run the tests**

```bash
git diff --stat HEAD
```

Expected: only the spec file changed.

- [ ] **Step 3: Commit**

```bash
git add docs/superpowers/specs/2026-12-04-aas-server-redesign-design.md
git commit -m "docs(server): Record the phase 4 decisions, the AASX path rule and the commons-compress requirement"
```

### Task 18: Final verification

- [ ] **Step 1: Full build**

```bash
mvn -B clean verify -Dgpg.skip=true > /tmp/aas-build.log 2>&1; echo exit=$?
grep -E 'Tests run: [0-9]+, Failures: [0-9]+, Errors: [0-9]+, Skipped: [0-9]+$' /tmp/aas-build.log \
    | awk -F'[:,]' '{t+=$2; f+=$4; e+=$6; s+=$8} END {print "run", t, "failures", f, "errors", e, "skipped", s}'
grep -E 'BUILD|Passed|Reactor Summary' /tmp/aas-build.log
```

Expected (dry run): `exit=0`, `run 1386 failures 0 errors 0 skipped 1`, BOM consumer check `Passed: 1`, `BUILD SUCCESS` (dry run: 4:17 min). Per module: `aas.server.core` 234, `aas.server.spring` 176; every other module as in the baseline.

- [ ] **Step 2: Check the commits**

```bash
git log --format='%H %s%n%b' main..HEAD | grep -iE 'co-authored|claude|generated with' && echo 'ATTRIBUTION FOUND' || echo 'clean'
git status --short
```

Expected: `clean`; `git status` shows at most the untracked `.claude/` and `docs/superpowers/plans/2026-09-17-aas-operation-invoke.md`.

## Risks and open questions

1. **Contributed references cannot be deleted through the shell** (Decision 8): `DELETE …/submodel-refs/{id}` of a reference from `submodelIdsOf` is 409. The specification knows no contributed references; the alternative (204 without effect) would lie. SLM's type shells rely on contributed references only for reading.
2. **"Every provider" rule for SSP-001** (Decision 12): an endpoint that mixes writable and read-only providers serves the writes of the writable ones but announces SSP-002, so SDK clients that detect profiles refuse those writes (they must configure `allowAllOperations()` or a profile). The alternative (announce SSP-001 when any provider is writable) would make clients expect writes that answer 501. Decide when SLM mixes providers on one endpoint.
3. **PUT `CREATED` on V3.0 answers 204** (Decision 3), because the V3.0 YAML has no 201; clients cannot tell create from replace there.
4. **`clientTimeoutDuration`** is enforced only for async calls; a sync call passes it to the provider, which may ignore it. Its absence is accepted in every version (V3.1+ require it), with `AsyncOperations.defaultTimeout`.
5. **Async executions are in memory, per endpoint and JVM** (Decision 10): lost on restart, not shared behind a load balancer (sticky sessions needed), capacity 503. A pluggable store would be an SPI extension later.
6. **V3.1 `invoke-asnyc`** (typo in the IDTA YAML) is not served; the SDK clients and BaSyx use `invoke-async`.
7. **No request size limit** in the SDK: JSON and multipart bodies are read into memory; the container's limits (`spring.servlet.multipart.max-file-size`, `server.tomcat.max-swallow-size`) apply.
8. **AASX packs absolute paths only** (Decision 11); a File with a relative `value` is in the model but not in the package (AAS4J limitation, logged by AAS4J).
9. **`commons-compress`**: applications that serve AASX need `commons-compress` ≥ 1.28 (for `poi-ooxml` 5.5.1); dependency trees with Testcontainers 1.x bring 1.24 and fail at run time with `NoSuchMethodError` (an `Error`, so Spring answers its own 500). Documented in the spec; the server docs of phase 6 must repeat it.
