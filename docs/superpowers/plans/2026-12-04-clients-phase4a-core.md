# Clients Redesign Phase 4a: Core Additions for the Service Clients — Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Prepare `aas.clients.core` for the Submodel Service and AAS Service clients of phase 4b: send requests with Apache HttpClient 5 (`feign-hc5`, PATCH support, trust-all mode rebuilt on it), add the serialization `Modifiers` (`level`/`extent`), `Attachment` with multipart upload (`feign-form`) and download decoding, the ValueOnly operation DTOs `OperationRequestValueOnly`/`OperationResultValueOnly`, `AasClientConfig.withBaseUrl` for clients bound to a superpath, and the `GET /serialization` binding with `SerializationFormat`.

**Architecture:** All changes are additive and stay backward compatible: existing public signatures do not change, existing tests stay green (two registry tests get an equivalent raw-URL assertion because HttpClient 5 encodes `/` in query values). `HttpClients` (package-private) owns two shared, pooled `ApacheHttp5Client` instances (standard and trust-all); `AasFeignClientFactory` picks one per `AasClientConfig`. New packages `modifier`, `attachment`, `operation` and `serialization`; the Feign glue for attachments lives in `http/AttachmentCodec`. Operation requests and results without ValueOnly reuse aas4j's `OperationRequest`/`OperationResult`; only the ValueOnly variants are new records.

**Tech Stack:** Java 21, Maven, OpenFeign 13.19 (`feign-core`, `feign-jackson`, new: `feign-hc5`, `feign-form`), Apache HttpClient 5.6 / HttpCore 5.4 (managed by the Spring Boot 4.2 BOM), aas4j 2.0.2, Jackson 2.21, JUnit 5/6, AssertJ, WireMock 3.13.2.

**Spec:** `docs/superpowers/specs/2026-12-03-aas-clients-redesign-design.md` (§2, §3.6, §3.7, §3.7b, §3.8, §3.9). Phase 4b (`docs/superpowers/plans/2026-12-04-clients-phase4b-service-clients.md`) builds the two client modules on top of this plan and updates the spec in its last task.

---

## Context for the engineer

### Repository and conventions

- Repo root: `/home/operation/Development/aas-sdk`. Multi-module Maven build; parent `pom.xml` (groupId `org.eclipse.slm`, artifactId `aas`, version `1.1.0-SNAPSHOT`). This plan touches `aas.clients.core`, the root `pom.xml`, and one test line in each of `aas.clients.shell-registry` and `aas.clients.submodel-registry`. Do not touch the old `aas.clients` module.
- Work on the branch `feature/clients-phase4-services`. It is already checked out; stay on it. Phase 4b continues on the same branch.
- **Commit messages must not contain any AI or co-author attribution** (no `Co-Authored-By`, no "Generated with", no session links). This applies to every commit of this plan, whatever a tool suggests.
- The working tree contains untracked files that are not part of this work: `.claude/` and `docs/superpowers/plans/2026-09-17-aas-operation-invoke.md`. Never commit them. Always `git add` explicit paths, never `git add -A` or `git add .`.
- The root POM puts JUnit 5 (Jupiter 6.1), `junit-jupiter-params`, AssertJ, Mockito and WireMock on the test classpath of the client modules. Do not declare them.
- Feign artifacts are pinned in the root `<dependencyManagement>` at `${feign.version}` (13.19), because the imported `spring-cloud-dependencies` manages an older Feign. Modules declare Feign dependencies **without** a version. `httpclient5`/`httpcore5` versions come from the Spring Boot BOM (5.6.x / 5.4.x); do not pin them.
- Javadoc style: short sentences, `{@code …}`. Public classes that exist only for client modules carry `<p><b>Internal:</b> used by client implementations; not part of the public API and may change without notice.` (`AttachmentCodec`, `SerializationApi`). User-facing types (`Modifiers`, `Attachment`, `OperationRequestValueOnly`, `OperationResultValueOnly`, `SerializationFormat`) do not.
- Test runs: `-Dsurefire.failIfNoSpecifiedTests=false` lets `-Dtest=…` filter across the `-am` reactor; `-Dgpg.skip=true` is needed for every build.
- Baseline before this plan (`mvn test`, unit tests only, no Docker): `aas.clients.core` 421 tests, `aas.clients.shell-registry` 76, `aas.clients.submodel-registry` 46, `aas.clients.discovery` 37.

### Why `feign-hc5` (verified 2026-12-04)

- Feign's default client (`HttpURLConnection`) rejects PATCH (`Invalid HTTP method: PATCH`), and the Submodel Service has eight PATCH endpoints. The spec (§3.7, phase 4 prerequisite) therefore switches the core factory to `feign.hc5.ApacheHttp5Client`.
- Feign 13.19 `ApacheHttp5Client` takes **connect/read timeouts and `followRedirects` per request** from `Request.Options` (`configureTimeoutsAndRedirection`), so the existing `Request.Options` built from `AasClientConfig` and `FeignOptions.followRedirects()` keep working unchanged. One shared `CloseableHttpClient` per trust mode is therefore enough (connection pooling across all clients); it must **not** be created per Feign target.
- HttpClient 5 retries idempotent requests and handles cookies and compression by default. The shared clients disable automatic retries (spec §3.9: never retry), cookie management and content compression (WireMock asserts raw bodies; AAS servers do not need cookies). 503 is therefore sent exactly once.
- `ApacheHttp5Client` re-parses the request URL and re-encodes query values, so a `/` inside a query value is sent as `%2F` instead of `/` (equivalent per RFC 3986; the decoded value is identical). Two registry tests assert the raw URL `cursor=a%2Bb/c%3D%3D`; they change to `cursor=a%2Bb%2Fc%3D%3D`. Path segments are not touched (`%5B`, `%2F` in paths stay).
- Trust-all on HttpClient 5: `DefaultClientTlsStrategy(sslContext, HostnameVerificationPolicy.CLIENT, NoopHostnameVerifier.INSTANCE)`. Two details are essential (both found by the test in Task 1): the trust manager must be an **`X509ExtendedTrustManager`** (a plain `X509TrustManager` is wrapped by the JDK, which then checks the host name itself and fails with `No subject alternative names present` for `https://127.0.0.1`), and the policy must be `CLIENT` (with `BOTH`/`BUILTIN` HttpClient asks the JDK for endpoint identification).
- The standard client uses `useSystemProperties()` on the connection manager, so `javax.net.ssl.*` trust stores and proxies keep working like with `HttpURLConnection`.

### Why `feign-form` and how multipart looks (SwaggerHub, all versions)

- `PUT …/submodel-elements/{idShortPath}/attachment` and `PUT /aas/asset-information/thumbnail` take `multipart/form-data` with exactly two parts: `fileName` (string, required) and `file` (binary). BaSyx milestone-15 answers 400 if `fileName` is missing and stores the part's `Content-Type` as the File element's `contentType`.
- `feign-form` 13.19 (`io.github.openfeign:feign-form`, same version as Feign): `new FormEncoder(delegate)` handles methods with `Content-Type: multipart/form-data`; every `@Param` that is **not** used in the URL template becomes a form part, a `feign.form.FormData(contentType, fileName, byte[])` becomes a file part with its own `Content-Type`. All other bodies go to the delegate, so the multipart encoder can be used for a whole API interface (`new FormEncoder(new AasJsonEncoder(AasJson.mapper()))`).
- Downloads (`GET …/attachment`, `GET …/thumbnail`, `GET /serialization`) answer with the file's own `Content-Type`. BaSyx aas-environment sends `Content-Disposition: attachment; filename="<name>"`; the standalone BaSyx submodel-service and the thumbnail endpoint send none. RFC 6266 also allows `filename*=UTF-8''<percent-encoded>`, which wins over `filename`.

### Stream vs. buffer (decision)

`Attachment` holds the content in a `byte[]`. Reasons: Feign 13 buffers every request body (`RequestTemplate.body(byte[])`), so an `InputStream` upload would be read into memory anyway; for downloads Feign closes the response after decoding, so streaming needs `doNotCloseAfterDecode` plus explicit closing by the caller, an API that is easy to misuse. AAS attachments and thumbnails are small in practice. Streaming of large payloads (AASX packages) is deferred to phase 6 (AASX File Server), which can add a streaming decoder through `FeignOptions.withDecoder`. `Attachment.of(InputStream, …)` exists for convenience and reads the stream completely.

### Serialization modifiers (SwaggerHub, V3.0.2 – V3.2.0; V3.0/V3.0.1 are less strict)

| Representation / method | `level` | `extent` |
|---|---|---|
| normal GET (submodel, element list, element) | `deep`, `core` | `withBlobValue`, `withoutBlobValue` |
| `$value` GET | `deep`, `core` | yes |
| `$path` GET | `deep`, `core` | — |
| `$reference` GET | `core` only (meaningless; we send none) | — |
| `$metadata` GET/PATCH | — | — |
| PUT | `deep` only (we send none) | — |
| PATCH | `core` only (we send none) | — |

Defaults per spec are `deep` and `withoutBlobValue`. `Modifiers` therefore treats `null` as "not sent", and phase 4b exposes `Modifiers` overloads only where the spec allows a real choice (GET normal, `$value`, `$path`). `Modifiers.check(endpoint, allowedLevels, extentAllowed)` is called by each client method before the request and throws `IllegalArgumentException` with the endpoint in the message.

### Operation invocation types (aas4j 2.0.2 and SwaggerHub)

- aas4j 2.0.2 has `OperationRequest`, `OperationResult`, `BaseOperationResult`, `OperationVariable`, `ExecutionState`, `Message` (+ `Default…` builders), and `AasJson.mapper()` (de)serializes them in spec form: `clientTimeoutDuration` (a `javax.xml.datatype.Duration`) is written as `"PT10S"`; a missing `executionState` reads as `null`; an **unknown** `executionState` throws. The non-ValueOnly endpoints therefore use the aas4j types directly (no own DTO).
- ValueOnly variants (`…/invoke/$value`, `…/invoke-async/$value`, `…/operation-results/{handleId}/$value`) have no aas4j type. Schemas: `OperationRequestValueOnly {inputArguments: ValueOnly, inoutputArguments: ValueOnly, clientTimeoutDuration: string (xs:duration)}`; `OperationResultValueOnly {messages, executionState, success, outputArguments: ValueOnly, inoutputArguments: ValueOnly}` (`BaseOperationResult` + values). From V3.1.2 `clientTimeoutDuration` is **required** for async requests; the record makes it optional (`null` = not sent) and validates that it is positive. `executionState` in the ValueOnly result uses the core enum `org.eclipse.slm.aas.clients.core.async.ExecutionState` (unknown values → `UNKNOWN`, see §3.7b), not aas4j's.
- BaSyx milestone-15 answers a synchronous invoke with `{"success":true,"inoutputArguments":[…],"outputArguments":[…]}` — no `executionState`, no `messages`. Both DTO paths must tolerate that (tested in Task 4).

### `GET /serialization` (all versions, all service specs)

`GET /serialization?aasIds=<b64>&aasIds=<b64>&submodelIds=<b64>&includeConceptDescriptions=<bool>` at the **service root** (not below `/submodel` or `/aas`). Ids are Base64URL without padding, repeated per id, optional. The format is selected with `Accept`: `application/json`, `application/xml`, and for AASX `application/asset-administration-shell-package+xml` up to V3.1 and `application/aas+zip` from V3.2. The response body is the file; it is decoded as `Attachment`.

## File structure

```
pom.xml                                                     (modify: pin feign-hc5, feign-form)
aas.clients.core/pom.xml                                    (modify: depend on feign-hc5, feign-form)
aas.clients.core/src/main/java/org/eclipse/slm/aas/clients/core/
    http/HttpClients.java                 package-private: shared pooled ApacheHttp5Client instances
    http/InsecureClient.java              (modify: trust-all on HttpClient 5)
    http/AasFeignClientFactory.java       (modify: always set an HttpClients client)
    modifier/Modifiers.java               public record (Level, Extent) + check(...)
    attachment/Attachment.java            public immutable byte[] + content type + file name
    http/AttachmentCodec.java             Internal: multipart encoder, FormData, response -> Attachment
    http/AasDecoder.java                  (modify: Attachment return type)
    operation/OperationRequestValueOnly.java   public record
    operation/OperationResultValueOnly.java    public record
    http/AasClientConfig.java             (modify: withBaseUrl)
    serialization/SerializationFormat.java     public enum JSON, XML, AASX with mediaType(ApiVersion)
    serialization/SerializationApi.java        Internal Feign binding of GET /serialization
aas.clients.core/src/test/java/org/eclipse/slm/aas/clients/core/
    http/HttpClientsTest.java
    http/ValueOnlyFeignTest.java          (modify: PATCH test)
    modifier/ModifiersTest.java
    attachment/AttachmentTest.java
    http/AttachmentCodecTest.java
    operation/OperationDtoJsonTest.java
    http/AasClientConfigTest.java
    serialization/SerializationFormatTest.java
    serialization/SerializationApiTest.java
aas.clients.shell-registry/src/test/java/org/eclipse/slm/aas/clients/shellregistry/AasRegistryClientRequestTest.java          (modify one assertion)
aas.clients.submodel-registry/src/test/java/org/eclipse/slm/aas/clients/submodelregistry/SubmodelRegistryClientRequestTest.java (modify one assertion)
```

---

### Task 1: Send requests with Apache HttpClient 5 (`feign-hc5`)

**Files:**
- Modify: `pom.xml` (root `<dependencyManagement>`)
- Modify: `aas.clients.core/pom.xml`
- Create: `aas.clients.core/src/main/java/org/eclipse/slm/aas/clients/core/http/HttpClients.java`
- Modify: `aas.clients.core/src/main/java/org/eclipse/slm/aas/clients/core/http/InsecureClient.java`
- Modify: `aas.clients.core/src/main/java/org/eclipse/slm/aas/clients/core/http/AasFeignClientFactory.java`
- Test: `aas.clients.core/src/test/java/org/eclipse/slm/aas/clients/core/http/HttpClientsTest.java`
- Test: `aas.clients.core/src/test/java/org/eclipse/slm/aas/clients/core/http/ValueOnlyFeignTest.java`
- Modify: `aas.clients.shell-registry/src/test/java/org/eclipse/slm/aas/clients/shellregistry/AasRegistryClientRequestTest.java`
- Modify: `aas.clients.submodel-registry/src/test/java/org/eclipse/slm/aas/clients/submodelregistry/SubmodelRegistryClientRequestTest.java`

- [ ] **Step 1: Write the failing test**

Create `aas.clients.core/src/test/java/org/eclipse/slm/aas/clients/core/http/HttpClientsTest.java`:

```java
package org.eclipse.slm.aas.clients.core.http;

import com.fasterxml.jackson.databind.JsonNode;
import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import feign.Headers;
import feign.RequestLine;
import feign.RetryableException;
import org.eclipse.slm.aas.clients.core.error.ServerErrorException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import javax.net.ssl.SSLException;

import static com.github.tomakehurst.wiremock.client.WireMock.*;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** The Feign factory sends requests with Apache HttpClient 5 (PATCH, TLS, redirects, no retries). */
class HttpClientsTest {

    @RegisterExtension
    static WireMockExtension wm = WireMockExtension.newInstance()
            .options(wireMockConfig().dynamicPort().dynamicHttpsPort()).build();

    interface Api {
        @RequestLine("PATCH /things/1")
        @Headers("Content-Type: application/json")
        void patch(JsonNode body);

        @RequestLine("GET /things/1")
        JsonNode get();
    }

    private static Api api(String baseUrl, boolean insecure) {
        return AasFeignClientFactory.create(Api.class,
                new AasClientConfig(baseUrl, null, insecure, null, null, null, null));
    }

    private static String httpUrl() {
        return "http://localhost:" + wm.getRuntimeInfo().getHttpPort();
    }

    private static String httpsUrl() {
        return "https://localhost:" + wm.getRuntimeInfo().getHttpsPort();
    }

    @Test
    void sendsPatchWithBody() throws Exception {
        wm.stubFor(patch(urlEqualTo("/things/1")).willReturn(noContent()));

        api(httpUrl(), false).patch(AasJson.mapper().readTree("{\"idShort\":\"x\"}"));

        wm.verify(patchRequestedFor(urlEqualTo("/things/1"))
                .withHeader("Content-Type", containing("application/json"))
                .withRequestBody(equalToJson("{\"idShort\":\"x\"}")));
    }

    @Test
    void sharesOneClientPerTrustMode() {
        assertThat(HttpClients.standard()).isSameAs(HttpClients.standard());
        assertThat(HttpClients.insecure()).isSameAs(HttpClients.insecure());
        assertThat(HttpClients.standard()).isNotSameAs(HttpClients.insecure());
    }

    @Test
    void rejectsSelfSignedCertificateByDefault() {
        wm.stubFor(get("/things/1").willReturn(okJson("{}")));

        assertThatThrownBy(() -> api(httpsUrl(), false).get())
                .isInstanceOf(RetryableException.class)
                .hasCauseInstanceOf(SSLException.class);
    }

    @Test
    void insecureClientAcceptsSelfSignedCertificateAndAnyHostName() {
        wm.stubFor(get("/things/1").willReturn(okJson("{\"ok\":true}")));

        // WireMock's certificate is issued for "localhost", not for 127.0.0.1
        var body = api("https://127.0.0.1:" + wm.getRuntimeInfo().getHttpsPort(), true).get();

        assertThat(body.get("ok").asBoolean()).isTrue();
    }

    @Test
    void doesNotRetryServiceUnavailable() {
        wm.stubFor(get("/things/1").willReturn(aResponse().withStatus(503).withHeader("Retry-After", "1")));

        assertThatThrownBy(() -> api(httpUrl(), false).get()).isInstanceOf(ServerErrorException.class);
        wm.verify(1, getRequestedFor(urlEqualTo("/things/1")));
    }

    @Test
    void followsRedirectsByDefault() {
        wm.stubFor(get("/things/1").willReturn(aResponse().withStatus(302).withHeader("Location", "/things/2")));
        wm.stubFor(get("/things/2").willReturn(okJson("{\"moved\":true}")));

        assertThat(api(httpUrl(), false).get().get("moved").asBoolean()).isTrue();
    }
}
```

In `aas.clients.core/src/test/java/org/eclipse/slm/aas/clients/core/http/ValueOnlyFeignTest.java`, replace the two lines

```java
        // PATCH cannot be tested here: Feign's default client (HttpURLConnection) rejects that method
        @RequestLine("POST /submodel/submodel-elements/{path}/invoke/$value")
        ValueOnly invokeValueOnly(@Param("path") String idShortPath, ValueOnly request);
```

with

```java
        @RequestLine("POST /submodel/submodel-elements/{path}/invoke/$value")
        ValueOnly invokeValueOnly(@Param("path") String idShortPath, ValueOnly request);

        @RequestLine("PATCH /submodel/submodel-elements/{path}/$value")
        void patchElementValue(@Param("path") String idShortPath, ValueOnly value);
```

and add this test directly before the test method `errorsStillGoThroughTheErrorDecoder`:

```java
    @Test
    void patchesValueOnlyBodiesExactly() {
        wm.stubFor(patch(urlEqualTo("/submodel/submodel-elements/MaxRotationSpeed/$value")).willReturn(noContent()));

        api().patchElementValue("MaxRotationSpeed", ValueOnly.parse("5000.50"));

        wm.verify(patchRequestedFor(urlEqualTo("/submodel/submodel-elements/MaxRotationSpeed/$value"))
                .withHeader("Content-Type", containing("application/json"))
                .withRequestBody(equalTo("5000.50")));
    }

```

- [ ] **Step 2: Run the tests to verify they fail**

Run: `mvn -pl aas.clients.core -am test -Dtest='HttpClientsTest,ValueOnlyFeignTest' -Dsurefire.failIfNoSpecifiedTests=false -Dgpg.skip=true 2>&1 | grep -E 'Tests run:|FAIL|ERROR|BUILD' | tail -15`
Expected: `COMPILATION ERROR` — `cannot find symbol … class HttpClients`.

- [ ] **Step 3: Add the dependency**

In the root `pom.xml`, inside `<dependencyManagement><dependencies>`, directly after the `feign-slf4j` entry, add:

```xml
            <dependency>
                <groupId>io.github.openfeign</groupId>
                <artifactId>feign-hc5</artifactId>
                <version>${feign.version}</version>
            </dependency>
```

In `aas.clients.core/pom.xml`, directly after the `feign-jackson` dependency, add:

```xml
        <dependency>
            <groupId>io.github.openfeign</groupId>
            <artifactId>feign-hc5</artifactId>
        </dependency>
```

- [ ] **Step 4: Implement `HttpClients` and rebuild `InsecureClient`**

Create `aas.clients.core/src/main/java/org/eclipse/slm/aas/clients/core/http/HttpClients.java`:

```java
package org.eclipse.slm.aas.clients.core.http;

import feign.Client;
import feign.hc5.ApacheHttp5Client;
import org.apache.hc.client5.http.impl.classic.HttpClientBuilder;
import org.apache.hc.client5.http.impl.io.PoolingHttpClientConnectionManagerBuilder;
import org.apache.hc.client5.http.ssl.TlsSocketStrategy;

/**
 * Feign clients on Apache HttpClient 5 ({@code feign-hc5}). Feign's default client
 * ({@code HttpURLConnection}) rejects PATCH, which the service APIs need.
 *
 * <p>The standard and the insecure client are each created once and shared by every Feign target, so all
 * AAS clients of an application share one connection pool and creating many clients (e.g. one per
 * submodel) opens no new pools. Timeouts and redirect handling are set per request by Feign from
 * {@code Request.Options}, so sharing is safe. Automatic retries are off (the factory never retries),
 * and so are cookies and transparent decompression, as with {@code HttpURLConnection}. Proxy and TLS
 * system properties ({@code https.proxyHost}, {@code javax.net.ssl.trustStore}, ...) are honoured.
 */
final class HttpClients {

    static final int MAX_CONNECTIONS_PER_ROUTE = 50;
    static final int MAX_CONNECTIONS_TOTAL = 200;

    private HttpClients() {
    }

    /** Shared client that validates certificates and host names. */
    static Client standard() {
        return Standard.CLIENT;
    }

    /** Shared client that accepts every certificate and host name. Only for development setups. */
    static Client insecure() {
        return Insecure.CLIENT;
    }

    /**
     * Creates a new client with its own connection pool.
     *
     * @param tls TLS strategy, or {@code null} for the JVM defaults and system properties
     */
    static Client create(TlsSocketStrategy tls) {
        var connections = PoolingHttpClientConnectionManagerBuilder.create()
                .setMaxConnPerRoute(MAX_CONNECTIONS_PER_ROUTE)
                .setMaxConnTotal(MAX_CONNECTIONS_TOTAL);
        if (tls != null) {
            connections.setTlsSocketStrategy(tls);
        } else {
            connections.useSystemProperties();
        }
        return new ApacheHttp5Client(HttpClientBuilder.create()
                .setConnectionManager(connections.build())
                .useSystemProperties()
                .disableAutomaticRetries()
                .disableCookieManagement()
                .disableContentCompression()
                .build());
    }

    private static final class Standard {
        static final Client CLIENT = create(null);
    }

    private static final class Insecure {
        static final Client CLIENT = InsecureClient.create();
    }
}
```

Replace the whole content of `aas.clients.core/src/main/java/org/eclipse/slm/aas/clients/core/http/InsecureClient.java` with:

```java
package org.eclipse.slm.aas.clients.core.http;

import feign.Client;
import org.apache.hc.client5.http.ssl.DefaultClientTlsStrategy;
import org.apache.hc.client5.http.ssl.HostnameVerificationPolicy;
import org.apache.hc.client5.http.ssl.NoopHostnameVerifier;

import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLEngine;
import javax.net.ssl.TrustManager;
import javax.net.ssl.X509ExtendedTrustManager;
import java.net.Socket;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.security.cert.X509Certificate;

/**
 * Feign client on Apache HttpClient 5 that accepts every certificate and host name (trust-all
 * {@link SSLContext}, {@link NoopHostnameVerifier}). Only for development setups. Use the shared instance
 * {@link HttpClients#insecure()}.
 *
 * <p>The trust manager is an {@link X509ExtendedTrustManager}, so the JDK does not add its own host name
 * check, and the TLS strategy uses {@link HostnameVerificationPolicy#CLIENT}, so HttpClient does not ask
 * the JDK for one either; only the (no-op) client verifier runs.
 */
final class InsecureClient {

    private InsecureClient() {
    }

    static Client create() {
        return HttpClients.create(new DefaultClientTlsStrategy(trustAllContext(),
                HostnameVerificationPolicy.CLIENT, NoopHostnameVerifier.INSTANCE));
    }

    static SSLContext trustAllContext() {
        try {
            TrustManager[] trustAll = {new X509ExtendedTrustManager() {
                @Override
                public void checkClientTrusted(X509Certificate[] chain, String authType) {
                }

                @Override
                public void checkServerTrusted(X509Certificate[] chain, String authType) {
                }

                @Override
                public void checkClientTrusted(X509Certificate[] chain, String authType, Socket socket) {
                }

                @Override
                public void checkServerTrusted(X509Certificate[] chain, String authType, Socket socket) {
                }

                @Override
                public void checkClientTrusted(X509Certificate[] chain, String authType, SSLEngine engine) {
                }

                @Override
                public void checkServerTrusted(X509Certificate[] chain, String authType, SSLEngine engine) {
                }

                @Override
                public X509Certificate[] getAcceptedIssuers() {
                    return new X509Certificate[0];
                }
            }};
            var sslContext = SSLContext.getInstance("TLS");
            sslContext.init(null, trustAll, new SecureRandom());
            return sslContext;
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("Failed to initialize insecure SSL client", e);
        }
    }
}
```

Replace the whole content of `aas.clients.core/src/main/java/org/eclipse/slm/aas/clients/core/http/AasFeignClientFactory.java` with:

```java
package org.eclipse.slm.aas.clients.core.http;

import feign.Feign;
import feign.Request;
import feign.Retryer;
import org.eclipse.slm.aas.clients.core.error.AasErrorDecoder;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Objects;
import java.util.concurrent.TimeUnit;

/**
 * Creates Feign targets with AAS JSON handling, error mapping, auth and timeouts. Requests are sent with
 * Apache HttpClient 5 (see {@link HttpClients}), which supports PATCH.
 *
 * <p><b>Internal:</b> used by client implementations; not part of the public API and may change without notice.
 */
public final class AasFeignClientFactory {

    private static final Logger LOG = LoggerFactory.getLogger(AasFeignClientFactory.class);

    private AasFeignClientFactory() {
    }

    public static <T> T create(Class<T> apiType, AasClientConfig config) {
        return create(apiType, config, FeignOptions.defaults());
    }

    /**
     * @param options encoder, decoder and redirect handling for this API; see {@link FeignOptions}
     */
    public static <T> T create(Class<T> apiType, AasClientConfig config, FeignOptions options) {
        Objects.requireNonNull(options, "options");
        var mapper = AasJson.mapper();
        var builder = Feign.builder()
                .encoder(options.encoder())
                .decoder(options.decoder())
                .errorDecoder(new AasErrorDecoder(mapper))
                .retryer(Retryer.NEVER_RETRY)
                .options(new Request.Options(
                        config.connectTimeout().toMillis(), TimeUnit.MILLISECONDS,
                        config.readTimeout().toMillis(), TimeUnit.MILLISECONDS,
                        options.followRedirects()))
                .requestInterceptor(template -> {
                    if (!template.headers().containsKey("Accept")) {
                        template.header("Accept", "application/json");
                    }
                });
        if (config.disableSslCertificateValidation()) {
            LOG.warn("SSL certificate validation is disabled for {}; do not use this in production", config.baseUrl());
            builder.client(HttpClients.insecure());
        } else {
            builder.client(HttpClients.standard());
        }
        if (config.auth() != null) {
            builder.requestInterceptor(config.auth());
        }
        return builder.target(apiType, config.baseUrl());
    }
}
```

- [ ] **Step 5: Run the tests to verify they pass**

Run: `mvn -pl aas.clients.core -am test -Dtest='HttpClientsTest,ValueOnlyFeignTest,AasFeignClientFactoryTest' -Dsurefire.failIfNoSpecifiedTests=false -Dgpg.skip=true 2>&1 | grep -E 'Tests run:|FAIL|ERROR|BUILD' | tail -15`
Expected: `HttpClientsTest` 6, `ValueOnlyFeignTest` 7, `AasFeignClientFactoryTest` 13 pass; `BUILD SUCCESS`.

- [ ] **Step 6: Adapt the two registry cursor assertions**

In `aas.clients.shell-registry/src/test/java/org/eclipse/slm/aas/clients/shellregistry/AasRegistryClientRequestTest.java` (test `getAllEncodesSpecialCharactersInCursor`) and in `aas.clients.submodel-registry/src/test/java/org/eclipse/slm/aas/clients/submodelregistry/SubmodelRegistryClientRequestTest.java` (test of the same name), replace

```java
        assertThat(rawUrl).contains("cursor=a%2Bb/c%3D%3D");
```

with

```java
        // Apache HttpClient 5 re-encodes query values, so "/" is sent as %2F (equivalent)
        assertThat(rawUrl).contains("cursor=a%2Bb%2Fc%3D%3D");
```

The `withQueryParam("cursor", equalTo("a+b/c=="))` assertion above it stays: the decoded value is unchanged.

- [ ] **Step 7: Run all unit tests of core and the registry modules**

Run: `mvn -pl aas.clients.core,aas.clients.shell-registry,aas.clients.submodel-registry,aas.clients.discovery -am test -Dtest='!*IntegrationTest' -Dsurefire.failIfNoSpecifiedTests=false -Dgpg.skip=true 2>&1 | grep -E 'Tests run: [0-9]+, Fail.*$|FAIL|BUILD|Building' | grep -v ' in ' | tail -14`
Expected: one total line per module in reactor order — `aas.test` 1 (skipped), core 428 (421 + 7), discovery 37, shell-registry 76, submodel-registry 46 — all `Failures: 0, Errors: 0`; `BUILD SUCCESS`. No Docker needed (the integration tests are excluded).

- [ ] **Step 8: Commit**

```bash
git add pom.xml aas.clients.core/pom.xml \
        aas.clients.core/src/main/java/org/eclipse/slm/aas/clients/core/http/HttpClients.java \
        aas.clients.core/src/main/java/org/eclipse/slm/aas/clients/core/http/InsecureClient.java \
        aas.clients.core/src/main/java/org/eclipse/slm/aas/clients/core/http/AasFeignClientFactory.java \
        aas.clients.core/src/test/java/org/eclipse/slm/aas/clients/core/http/HttpClientsTest.java \
        aas.clients.core/src/test/java/org/eclipse/slm/aas/clients/core/http/ValueOnlyFeignTest.java \
        aas.clients.shell-registry/src/test/java/org/eclipse/slm/aas/clients/shellregistry/AasRegistryClientRequestTest.java \
        aas.clients.submodel-registry/src/test/java/org/eclipse/slm/aas/clients/submodelregistry/SubmodelRegistryClientRequestTest.java
git commit -m "feat(clients-core): Send requests with Apache HttpClient 5 for PATCH support"
```

---

### Task 2: Serialization modifiers (`Modifiers`)

**Files:**
- Create: `aas.clients.core/src/main/java/org/eclipse/slm/aas/clients/core/modifier/Modifiers.java`
- Test: `aas.clients.core/src/test/java/org/eclipse/slm/aas/clients/core/modifier/ModifiersTest.java`

- [ ] **Step 1: Write the failing test**

```java
package org.eclipse.slm.aas.clients.core.modifier;

import org.eclipse.slm.aas.clients.core.modifier.Modifiers.Extent;
import org.eclipse.slm.aas.clients.core.modifier.Modifiers.Level;
import org.junit.jupiter.api.Test;

import java.util.EnumSet;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ModifiersTest {

    @Test
    void defaultsSendNothing() {
        var defaults = Modifiers.defaults();

        assertThat(defaults.level()).isNull();
        assertThat(defaults.extent()).isNull();
        assertThat(defaults.levelParameter()).isNull();
        assertThat(defaults.extentParameter()).isNull();
        assertThat(Modifiers.defaults()).isSameAs(defaults);
    }

    @Test
    void mapsToSpecQueryValues() {
        var modifiers = Modifiers.of(Level.CORE).withExtent(Extent.WITH_BLOB_VALUE);

        assertThat(modifiers.levelParameter()).isEqualTo("core");
        assertThat(modifiers.extentParameter()).isEqualTo("withBlobValue");
        assertThat(Modifiers.of(Level.DEEP).levelParameter()).isEqualTo("deep");
        assertThat(Modifiers.of(Extent.WITHOUT_BLOB_VALUE).extentParameter()).isEqualTo("withoutBlobValue");
        assertThat(Modifiers.of(Extent.WITHOUT_BLOB_VALUE).levelParameter()).isNull();
    }

    @Test
    void isImmutableValue() {
        var core = Modifiers.of(Level.CORE);
        var both = core.withExtent(Extent.WITH_BLOB_VALUE);

        assertThat(core.extent()).isNull();
        assertThat(both).isEqualTo(new Modifiers(Level.CORE, Extent.WITH_BLOB_VALUE));
        assertThat(both.withLevel(null)).isEqualTo(Modifiers.of(Extent.WITH_BLOB_VALUE));
        assertThatThrownBy(() -> Modifiers.of((Level) null)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> Modifiers.of((Extent) null)).isInstanceOf(NullPointerException.class);
    }

    @Test
    void checkAcceptsAllowedModifiers() {
        var modifiers = Modifiers.of(Level.CORE).withExtent(Extent.WITH_BLOB_VALUE);

        assertThat(modifiers.check("GET /submodel", EnumSet.allOf(Level.class), true)).isSameAs(modifiers);
        assertThat(Modifiers.defaults().check("GET /submodel/$metadata", Set.of(), false))
                .isEqualTo(Modifiers.defaults());
    }

    @Test
    void checkRejectsModifiersTheEndpointDoesNotAccept() {
        assertThatThrownBy(() -> Modifiers.of(Extent.WITH_BLOB_VALUE)
                .check("GET /submodel/$path", EnumSet.allOf(Level.class), false))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("GET /submodel/$path does not accept extent=withBlobValue");
        assertThatThrownBy(() -> Modifiers.of(Level.DEEP).check("GET /submodel/$reference", Set.of(Level.CORE), false))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("GET /submodel/$reference does not accept level=deep; allowed: [core]");
        assertThatThrownBy(() -> Modifiers.of(Level.CORE).check("GET /submodel/$metadata", Set.of(), false))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("GET /submodel/$metadata does not accept level=core");
    }
}
```

- [ ] **Step 2: Run the test to verify it fails**

Run: `mvn -pl aas.clients.core -am test -Dtest='ModifiersTest' -Dsurefire.failIfNoSpecifiedTests=false -Dgpg.skip=true 2>&1 | grep -E 'Tests run:|FAIL|ERROR|BUILD' | tail -15`
Expected: `COMPILATION ERROR` — `package org.eclipse.slm.aas.clients.core.modifier does not exist`.

- [ ] **Step 3: Implement `Modifiers`**

```java
package org.eclipse.slm.aas.clients.core.modifier;

import java.util.Objects;
import java.util.Set;

/**
 * Serialization modifiers {@code level} and {@code extent} of the AAS API (IDTA-01002 Part 2). Immutable.
 *
 * <p>A modifier that is not set is not sent, so the server applies the spec defaults ({@link Level#DEEP},
 * {@link Extent#WITHOUT_BLOB_VALUE}). Each client method checks the modifiers against what the spec allows for
 * its endpoint and throws {@link IllegalArgumentException} before sending a request, e.g. {@code extent} on
 * {@code $path} or any modifier on {@code $metadata}.
 *
 * <pre>{@code
 * client.getSubmodel(Modifiers.of(Level.CORE).withExtent(Extent.WITH_BLOB_VALUE));
 * }</pre>
 *
 * @param level  the level, or {@code null} for the server default
 * @param extent the extent, or {@code null} for the server default
 */
public record Modifiers(Level level, Extent extent) {

    private static final Modifiers DEFAULTS = new Modifiers(null, null);

    /** {@code level}: whether children of elements are included. */
    public enum Level {
        /** All children, recursively (spec default). */
        DEEP("deep"),
        /** Only the element itself and its direct children. */
        CORE("core");

        private final String value;

        Level(String value) {
            this.value = value;
        }

        /** The query parameter value, e.g. {@code deep}. */
        public String value() {
            return value;
        }
    }

    /** {@code extent}: whether Blob values are included. */
    public enum Extent {
        WITH_BLOB_VALUE("withBlobValue"),
        /** Blob values are left out (spec default). */
        WITHOUT_BLOB_VALUE("withoutBlobValue");

        private final String value;

        Extent(String value) {
            this.value = value;
        }

        /** The query parameter value, e.g. {@code withBlobValue}. */
        public String value() {
            return value;
        }
    }

    /** No modifier set: nothing is sent and the server defaults apply. */
    public static Modifiers defaults() {
        return DEFAULTS;
    }

    public static Modifiers of(Level level) {
        return new Modifiers(Objects.requireNonNull(level, "level"), null);
    }

    public static Modifiers of(Extent extent) {
        return new Modifiers(null, Objects.requireNonNull(extent, "extent"));
    }

    public Modifiers withLevel(Level level) {
        return new Modifiers(level, extent);
    }

    public Modifiers withExtent(Extent extent) {
        return new Modifiers(level, extent);
    }

    /** Value of the {@code level} query parameter, or {@code null} if it is not sent. */
    public String levelParameter() {
        return level == null ? null : level.value();
    }

    /** Value of the {@code extent} query parameter, or {@code null} if it is not sent. */
    public String extentParameter() {
        return extent == null ? null : extent.value();
    }

    /**
     * Checks these modifiers against what an endpoint allows.
     *
     * <p><b>Internal:</b> used by client implementations; not part of the public API and may change without notice.
     *
     * @param endpoint      endpoint name for the error message, e.g. {@code GET /submodel/$path}
     * @param allowedLevels the levels the endpoint accepts (empty: no {@code level} parameter)
     * @param extentAllowed whether the endpoint accepts {@code extent}
     * @return these modifiers
     * @throws IllegalArgumentException if a modifier is set that the endpoint does not accept
     */
    public Modifiers check(String endpoint, Set<Level> allowedLevels, boolean extentAllowed) {
        if (level != null && !allowedLevels.contains(level)) {
            throw new IllegalArgumentException(endpoint + " does not accept level=" + level.value()
                    + (allowedLevels.isEmpty() ? "" : "; allowed: " + allowedLevels.stream().map(Level::value).toList()));
        }
        if (extent != null && !extentAllowed) {
            throw new IllegalArgumentException(endpoint + " does not accept extent=" + extent.value());
        }
        return this;
    }
}
```

- [ ] **Step 4: Run the test to verify it passes**

Run: `mvn -pl aas.clients.core -am test -Dtest='ModifiersTest' -Dsurefire.failIfNoSpecifiedTests=false -Dgpg.skip=true 2>&1 | grep -E 'Tests run:|FAIL|ERROR|BUILD' | tail -15`
Expected: 5 tests pass; `BUILD SUCCESS`.

- [ ] **Step 5: Commit**

```bash
git add aas.clients.core/src/main/java/org/eclipse/slm/aas/clients/core/modifier/Modifiers.java \
        aas.clients.core/src/test/java/org/eclipse/slm/aas/clients/core/modifier/ModifiersTest.java
git commit -m "feat(clients-core): Add level and extent serialization modifiers"
```

---

### Task 3: `Attachment`, multipart upload and download decoding

**Files:**
- Modify: `pom.xml` (root `<dependencyManagement>`)
- Modify: `aas.clients.core/pom.xml`
- Create: `aas.clients.core/src/main/java/org/eclipse/slm/aas/clients/core/attachment/Attachment.java`
- Create: `aas.clients.core/src/main/java/org/eclipse/slm/aas/clients/core/http/AttachmentCodec.java`
- Modify: `aas.clients.core/src/main/java/org/eclipse/slm/aas/clients/core/http/AasDecoder.java`
- Test: `aas.clients.core/src/test/java/org/eclipse/slm/aas/clients/core/attachment/AttachmentTest.java`
- Test: `aas.clients.core/src/test/java/org/eclipse/slm/aas/clients/core/http/AttachmentCodecTest.java`

- [ ] **Step 1: Write the failing tests**

Create `aas.clients.core/src/test/java/org/eclipse/slm/aas/clients/core/attachment/AttachmentTest.java`:

```java
package org.eclipse.slm.aas.clients.core.attachment;

import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AttachmentTest {

    @Test
    void copiesContentAndKeepsMetadata() {
        var bytes = "hello".getBytes(StandardCharsets.UTF_8);
        var attachment = Attachment.of(bytes, "text/plain", "hello.txt");
        bytes[0] = 'X';

        assertThat(attachment.content()).asString(StandardCharsets.UTF_8).isEqualTo("hello");
        attachment.content()[0] = 'Y';
        assertThat(attachment.content()).asString(StandardCharsets.UTF_8).isEqualTo("hello");
        assertThat(attachment.size()).isEqualTo(5);
        assertThat(attachment.contentType()).isEqualTo("text/plain");
        assertThat(attachment.fileName()).contains("hello.txt");
    }

    @Test
    void defaultsContentTypeAndDropsBlankFileName() {
        var attachment = Attachment.of(new byte[0], " ", "");

        assertThat(attachment.contentType()).isEqualTo(Attachment.DEFAULT_CONTENT_TYPE);
        assertThat(attachment.fileName()).isEmpty();
        assertThat(Attachment.of(new byte[0], null, null).contentType()).isEqualTo("application/octet-stream");
    }

    @Test
    void readsAndClosesStreams() throws IOException {
        var closed = new AtomicBoolean();
        InputStream in = new ByteArrayInputStream(new byte[] {1, 2, 3}) {
            @Override
            public void close() throws IOException {
                closed.set(true);
                super.close();
            }
        };

        var attachment = Attachment.of(in, "application/octet-stream", "b.bin");

        assertThat(closed).isTrue();
        assertThat(attachment.content()).containsExactly(1, 2, 3);
        try (var again = attachment.inputStream()) {
            assertThat(again.readAllBytes()).containsExactly(1, 2, 3);
        }
    }

    @Test
    void wrapsReadErrors() {
        InputStream broken = new InputStream() {
            @Override
            public int read() throws IOException {
                throw new IOException("boom");
            }
        };

        assertThatThrownBy(() -> Attachment.of(broken, null, null))
                .isInstanceOf(UncheckedIOException.class)
                .hasRootCauseMessage("boom");
    }

    @Test
    void equalityUsesContent() {
        var a = Attachment.of(new byte[] {1}, "image/png", "a.png");

        assertThat(a).isEqualTo(Attachment.of(new byte[] {1}, "image/png", "a.png"))
                .hasSameHashCodeAs(Attachment.of(new byte[] {1}, "image/png", "a.png"))
                .isNotEqualTo(Attachment.of(new byte[] {2}, "image/png", "a.png"))
                .isNotEqualTo(Attachment.of(new byte[] {1}, "image/png", null));
        assertThat(a.toString()).isEqualTo("Attachment{image/png, 1 bytes, fileName=a.png}");
        assertThatThrownBy(() -> Attachment.of((byte[]) null, null, null)).isInstanceOf(NullPointerException.class);
    }
}
```

Create `aas.clients.core/src/test/java/org/eclipse/slm/aas/clients/core/http/AttachmentCodecTest.java`:

```java
package org.eclipse.slm.aas.clients.core.http;

import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import feign.Headers;
import feign.Param;
import feign.RequestLine;
import feign.form.FormData;
import org.eclipse.slm.aas.clients.core.attachment.Attachment;
import org.eclipse.slm.aas.clients.core.error.NotFoundException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import java.nio.charset.StandardCharsets;

import static com.github.tomakehurst.wiremock.client.WireMock.*;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AttachmentCodecTest {

    @RegisterExtension
    static WireMockExtension wm = WireMockExtension.newInstance().options(wireMockConfig().dynamicPort()).build();

    interface FileApi {
        @RequestLine("PUT /files/{path}/attachment")
        @Headers("Content-Type: multipart/form-data")
        void put(@Param("path") String path, @Param("fileName") String fileName, @Param("file") FormData file);

        @RequestLine("GET /files/{path}/attachment")
        Attachment get(@Param("path") String path);
    }

    private static FileApi api() {
        return AasFeignClientFactory.create(FileApi.class,
                new AasClientConfig(wm.baseUrl(), null, false, null, null, null, null),
                FeignOptions.defaults().withEncoder(AttachmentCodec.multipartEncoder()));
    }

    @Test
    void uploadsMultipartWithFileNameAndContentType() {
        wm.stubFor(put("/files/Doc/attachment").willReturn(noContent()));
        var attachment = Attachment.of("%PDF-1.7".getBytes(StandardCharsets.US_ASCII), "application/pdf", "manual.pdf");

        api().put("Doc", AttachmentCodec.requireFileName(attachment), AttachmentCodec.toFormData(attachment));

        wm.verify(putRequestedFor(urlEqualTo("/files/Doc/attachment"))
                .withHeader("Content-Type", containing("multipart/form-data; charset=UTF-8; boundary="))
                .withRequestBodyPart(aMultipart().withName("fileName").withBody(equalTo("manual.pdf")).build())
                .withRequestBodyPart(aMultipart().withName("file")
                        .withHeader("Content-Type", equalTo("application/pdf"))
                        .withHeader("Content-Disposition", containing("filename=\"manual.pdf\""))
                        .withBody(binaryEqualTo("%PDF-1.7".getBytes(StandardCharsets.US_ASCII))).build()));
    }

    @Test
    void multipartEncoderStillWritesJsonBodies() {
        wm.stubFor(post("/json").willReturn(noContent()));

        AasFeignClientFactory.create(JsonApi.class,
                new AasClientConfig(wm.baseUrl(), null, false, null, null, null, null),
                FeignOptions.defaults().withEncoder(AttachmentCodec.multipartEncoder())).post(java.util.Map.of("a", 1));

        wm.verify(postRequestedFor(urlEqualTo("/json"))
                .withHeader("Content-Type", containing("application/json"))
                .withRequestBody(equalToJson("{\"a\":1}")));
    }

    interface JsonApi {
        @RequestLine("POST /json")
        void post(Object body);
    }

    @Test
    void uploadNeedsFileName() {
        var attachment = Attachment.of(new byte[] {1}, null, null);

        assertThatThrownBy(() -> AttachmentCodec.toFormData(attachment))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("An uploaded attachment needs a file name");
    }

    @Test
    void downloadsBodyWithContentTypeAndFileName() {
        wm.stubFor(get("/files/Doc/attachment").willReturn(aResponse().withStatus(200)
                .withHeader("Content-Type", "application/pdf")
                .withHeader("Content-Disposition", "attachment; filename=\"manual.pdf\"")
                .withBody(new byte[] {37, 80, 68, 70})));

        var attachment = api().get("Doc");

        assertThat(attachment.content()).containsExactly(37, 80, 68, 70);
        assertThat(attachment.contentType()).isEqualTo("application/pdf");
        assertThat(attachment.fileName()).contains("manual.pdf");
    }

    @Test
    void downloadWithoutHeadersUsesDefaults() {
        wm.stubFor(get("/files/Raw/attachment").willReturn(aResponse().withStatus(200).withBody(new byte[] {9})));

        var attachment = api().get("Raw");

        assertThat(attachment.contentType()).isEqualTo("application/octet-stream");
        assertThat(attachment.fileName()).isEmpty();
    }

    @Test
    void downloadErrorsAreMapped() {
        wm.stubFor(get("/files/Missing/attachment").willReturn(notFound()));

        assertThatThrownBy(() -> api().get("Missing")).isInstanceOf(NotFoundException.class);
    }

    @Test
    void parsesContentDispositionVariants() {
        assertThat(AttachmentCodec.fileName("attachment; filename=\"a b.pdf\"")).isEqualTo("a b.pdf");
        assertThat(AttachmentCodec.fileName("attachment; filename=plain.txt")).isEqualTo("plain.txt");
        assertThat(AttachmentCodec.fileName("attachment; filename=\"q\\\"uote.txt\"")).isEqualTo("q\"uote.txt");
        assertThat(AttachmentCodec.fileName("attachment; filename=\"fallback.pdf\"; filename*=UTF-8''%E2%82%AC%20rates+1.pdf"))
                .isEqualTo("€ rates+1.pdf");
        assertThat(AttachmentCodec.fileName("inline; FILENAME=\"upper.png\"")).isEqualTo("upper.png");
        assertThat(AttachmentCodec.fileName("attachment; filename*=bogus''x; filename=\"ok.txt\"")).isEqualTo("ok.txt");
        assertThat(AttachmentCodec.fileName("attachment")).isNull();
        assertThat(AttachmentCodec.fileName(null)).isNull();
    }
}
```

- [ ] **Step 2: Run the tests to verify they fail**

Run: `mvn -pl aas.clients.core -am test -Dtest='AttachmentTest,AttachmentCodecTest' -Dsurefire.failIfNoSpecifiedTests=false -Dgpg.skip=true 2>&1 | grep -E 'Tests run:|FAIL|ERROR|BUILD' | tail -15`
Expected: `COMPILATION ERROR` — `package feign.form does not exist` and `package org.eclipse.slm.aas.clients.core.attachment does not exist`.

- [ ] **Step 3: Add the `feign-form` dependency**

In the root `pom.xml`, inside `<dependencyManagement><dependencies>`, directly after the `feign-hc5` entry from Task 1, add:

```xml
            <dependency>
                <groupId>io.github.openfeign</groupId>
                <artifactId>feign-form</artifactId>
                <version>${feign.version}</version>
            </dependency>
```

In `aas.clients.core/pom.xml`, directly after the `feign-hc5` dependency, add:

```xml
        <dependency>
            <groupId>io.github.openfeign</groupId>
            <artifactId>feign-form</artifactId>
        </dependency>
```

- [ ] **Step 4: Implement `Attachment` and `AttachmentCodec`**

Create `aas.clients.core/src/main/java/org/eclipse/slm/aas/clients/core/attachment/Attachment.java`:

```java
package org.eclipse.slm.aas.clients.core.attachment;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.Arrays;
import java.util.Objects;
import java.util.Optional;

/**
 * File content with its content type and optional file name: the attachment of a File element
 * ({@code …/attachment}), a thumbnail ({@code …/asset-information/thumbnail}) or a serialization package.
 * Immutable.
 *
 * <p>The content is held in memory. {@link #of(InputStream, String, String)} reads the stream completely
 * and closes it; downloads are buffered as well. Feign buffers every request body anyway, so streaming would
 * not save memory for uploads; for very large downloads see the javadoc of the client method.
 */
public final class Attachment {

    /** Content type used when none is given or the server sends none. */
    public static final String DEFAULT_CONTENT_TYPE = "application/octet-stream";

    private final byte[] content;
    private final String contentType;
    private final String fileName;

    private Attachment(byte[] content, String contentType, String fileName) {
        this.content = content;
        this.contentType = contentType == null || contentType.isBlank() ? DEFAULT_CONTENT_TYPE : contentType.trim();
        this.fileName = fileName == null || fileName.isBlank() ? null : fileName;
    }

    /**
     * @param content     the bytes; copied
     * @param contentType MIME type, e.g. {@code application/pdf}; {@code null} or blank gives
     *                    {@value #DEFAULT_CONTENT_TYPE}
     * @param fileName    file name such as {@code manual.pdf}, or {@code null}
     */
    public static Attachment of(byte[] content, String contentType, String fileName) {
        Objects.requireNonNull(content, "content");
        return new Attachment(content.clone(), contentType, fileName);
    }

    /**
     * Reads {@code content} completely and closes it.
     *
     * @throws UncheckedIOException if the stream cannot be read
     */
    public static Attachment of(InputStream content, String contentType, String fileName) {
        Objects.requireNonNull(content, "content");
        try (content) {
            return new Attachment(content.readAllBytes(), contentType, fileName);
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot read attachment content", e);
        }
    }

    /** A copy of the content. */
    public byte[] content() {
        return content.clone();
    }

    /** A new stream over the content. */
    public InputStream inputStream() {
        return new ByteArrayInputStream(content);
    }

    /** Number of bytes. */
    public int size() {
        return content.length;
    }

    public String contentType() {
        return contentType;
    }

    public Optional<String> fileName() {
        return Optional.ofNullable(fileName);
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof Attachment that
                && Arrays.equals(content, that.content)
                && contentType.equals(that.contentType)
                && Objects.equals(fileName, that.fileName);
    }

    @Override
    public int hashCode() {
        return Objects.hash(Arrays.hashCode(content), contentType, fileName);
    }

    @Override
    public String toString() {
        return "Attachment{" + contentType + ", " + content.length + " bytes"
                + (fileName == null ? "" : ", fileName=" + fileName) + "}";
    }
}
```

Create `aas.clients.core/src/main/java/org/eclipse/slm/aas/clients/core/http/AttachmentCodec.java`:

```java
package org.eclipse.slm.aas.clients.core.http;

import feign.Response;
import feign.codec.Encoder;
import feign.form.FormData;
import feign.form.FormEncoder;
import org.eclipse.slm.aas.clients.core.attachment.Attachment;

import java.io.IOException;
import java.net.URLDecoder;
import java.nio.charset.Charset;
import java.util.Collection;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * Converts {@link Attachment}s to multipart form data ({@code feign-form}) and builds them from download
 * responses. Upload APIs are created with {@code FeignOptions.defaults().withEncoder(AttachmentCodec.multipartEncoder())}
 * and declare {@code @Headers("Content-Type: multipart/form-data")} with the form fields as {@code @Param}s.
 *
 * <p><b>Internal:</b> used by client implementations; not part of the public API and may change without notice.
 */
public final class AttachmentCodec {

    private static final Encoder MULTIPART_ENCODER = new FormEncoder(new AasJsonEncoder(AasJson.mapper()));

    // filename*=charset'lang'percent-encoded (RFC 6266 / RFC 5987)
    private static final Pattern EXTENDED_FILENAME = Pattern.compile(
            "(?i)(?:^|;)\\s*filename\\*\\s*=\\s*([^';]+)'[^']*'([^;]+)");
    // filename="quoted \" value" or filename=token
    private static final Pattern FILENAME = Pattern.compile(
            "(?i)(?:^|;)\\s*filename\\s*=\\s*(?:\"((?:[^\"\\\\]|\\\\.)*)\"|([^;\\s]+))");

    private AttachmentCodec() {
    }

    /** {@code multipart/form-data} for methods with that Content-Type; AAS JSON for all other bodies. */
    public static Encoder multipartEncoder() {
        return MULTIPART_ENCODER;
    }

    /**
     * The {@code file} part of an upload: the content with its content type and file name.
     *
     * @throws IllegalArgumentException if the attachment has no file name (the AAS API sends it as the
     *                                  {@code fileName} form field)
     */
    public static FormData toFormData(Attachment attachment) {
        Objects.requireNonNull(attachment, "attachment");
        var fileName = requireFileName(attachment);
        return new FormData(attachment.contentType(), fileName, attachment.content());
    }

    /** The file name of an upload; required by the AAS API. */
    public static String requireFileName(Attachment attachment) {
        return attachment.fileName().orElseThrow(() -> new IllegalArgumentException(
                "An uploaded attachment needs a file name"));
    }

    /**
     * Builds an attachment from a successful download response: the whole body, the {@code Content-Type}
     * header and the file name from {@code Content-Disposition} ({@code filename*} preferred over
     * {@code filename}). The response is not closed; Feign closes it after decoding.
     */
    public static Attachment fromResponse(Response response) throws IOException {
        var bytes = response.body() == null ? new byte[0] : response.body().asInputStream().readAllBytes();
        return Attachment.of(bytes, header(response, "Content-Type"),
                fileName(header(response, "Content-Disposition")));
    }

    /** Extracts the file name of a {@code Content-Disposition} header value, or {@code null}. */
    static String fileName(String contentDisposition) {
        if (contentDisposition == null) {
            return null;
        }
        var extended = EXTENDED_FILENAME.matcher(contentDisposition);
        if (extended.find()) {
            try {
                var charset = Charset.forName(extended.group(1).trim());
                return URLDecoder.decode(extended.group(2).trim().replace("+", "%2B"), charset);
            } catch (IllegalArgumentException e) {
                // unknown charset or broken encoding: fall back to the plain parameter
            }
        }
        var plain = FILENAME.matcher(contentDisposition);
        if (plain.find()) {
            return plain.group(1) != null ? plain.group(1).replaceAll("\\\\(.)", "$1") : plain.group(2);
        }
        return null;
    }

    private static String header(Response response, String name) {
        Collection<String> values = response.headers().get(name);
        if (values == null) {
            for (var entry : response.headers().entrySet()) {
                if (entry.getKey() != null && entry.getKey().equalsIgnoreCase(name)) {
                    values = entry.getValue();
                    break;
                }
            }
        }
        return values == null ? null : values.stream().findFirst().orElse(null);
    }
}
```

- [ ] **Step 5: Decode `Attachment` return types**

Replace the whole content of `aas.clients.core/src/main/java/org/eclipse/slm/aas/clients/core/http/AasDecoder.java` with:

```java
package org.eclipse.slm.aas.clients.core.http;

import com.fasterxml.jackson.databind.ObjectMapper;
import feign.Response;
import feign.codec.Decoder;
import feign.jackson.JacksonDecoder;
import org.eclipse.slm.aas.clients.core.attachment.Attachment;
import org.eclipse.slm.aas.clients.core.valueonly.ValueOnly;
import org.eclipse.slm.aas.clients.core.valueonly.ValueOnlyJackson;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Type;

/**
 * Default response decoder: {@code byte[]}, {@code String} and {@code InputStream} return types get the
 * raw body via Feign's {@link Decoder.Default}; every other type is read as JSON with the AAS mapper.
 *
 * <p>{@link ValueOnly} (also as a field of a DTO) is read exactly by the module from {@link ValueOnlyJackson},
 * which the mapper must have registered (as {@link AasJson#create()} does). For a {@code ValueOnly} return
 * type an empty body (e.g. 204 No Content) gives {@code null}, while a JSON {@code null} body gives
 * {@code ValueOnly.of(ValueNode.nullValue())}, the value of an element without a value.
 *
 * <p>An {@link Attachment} return type gets the whole body together with the {@code Content-Type} header and
 * the file name from {@code Content-Disposition} (see {@link AttachmentCodec#fromResponse}).
 *
 * <p>{@code InputStream} and {@code Attachment} results are buffered in memory, because Feign closes the
 * response after decoding. Endpoints that must stream large payloads need their own decoder (see
 * {@link FeignOptions}).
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
        if (type == Attachment.class) {
            return AttachmentCodec.fromResponse(response);
        }
        if (type == InputStream.class) {
            var bytes = (byte[]) raw.decode(response, byte[].class);
            return new ByteArrayInputStream(bytes != null ? bytes : new byte[0]);
        }
        return json.decode(response, type);
    }
}
```

- [ ] **Step 6: Run the tests to verify they pass**

Run: `mvn -pl aas.clients.core -am test -Dtest='AttachmentTest,AttachmentCodecTest,ValueOnlyFeignTest' -Dsurefire.failIfNoSpecifiedTests=false -Dgpg.skip=true 2>&1 | grep -E 'Tests run:|FAIL|ERROR|BUILD' | tail -15`
Expected: `AttachmentTest` 5, `AttachmentCodecTest` 7, `ValueOnlyFeignTest` 7 pass; `BUILD SUCCESS`.

- [ ] **Step 7: Commit**

```bash
git add pom.xml aas.clients.core/pom.xml \
        aas.clients.core/src/main/java/org/eclipse/slm/aas/clients/core/attachment/Attachment.java \
        aas.clients.core/src/main/java/org/eclipse/slm/aas/clients/core/http/AttachmentCodec.java \
        aas.clients.core/src/main/java/org/eclipse/slm/aas/clients/core/http/AasDecoder.java \
        aas.clients.core/src/test/java/org/eclipse/slm/aas/clients/core/attachment/AttachmentTest.java \
        aas.clients.core/src/test/java/org/eclipse/slm/aas/clients/core/http/AttachmentCodecTest.java
git commit -m "feat(clients-core): Add Attachment with multipart upload and download decoding"
```

---

### Task 4: ValueOnly operation DTOs

**Files:**
- Create: `aas.clients.core/src/main/java/org/eclipse/slm/aas/clients/core/operation/OperationRequestValueOnly.java`
- Create: `aas.clients.core/src/main/java/org/eclipse/slm/aas/clients/core/operation/OperationResultValueOnly.java`
- Test: `aas.clients.core/src/test/java/org/eclipse/slm/aas/clients/core/operation/OperationDtoJsonTest.java`

The test also pins the JSON form of the aas4j `OperationRequest`/`OperationResult` that phase 4b sends and receives unchanged, including the BaSyx result without `executionState`.

- [ ] **Step 1: Write the failing test**

```java
package org.eclipse.slm.aas.clients.core.operation;

import org.eclipse.digitaltwin.aas4j.v3.model.DataTypeDefXsd;
import org.eclipse.digitaltwin.aas4j.v3.model.OperationRequest;
import org.eclipse.digitaltwin.aas4j.v3.model.OperationResult;
import org.eclipse.digitaltwin.aas4j.v3.model.Property;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultOperationRequest;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultOperationVariable;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultProperty;
import org.eclipse.slm.aas.clients.core.async.ExecutionState;
import org.eclipse.slm.aas.clients.core.http.AasJson;
import org.eclipse.slm.aas.clients.core.valueonly.ValueNode;
import org.eclipse.slm.aas.clients.core.valueonly.ValueOnly;
import org.junit.jupiter.api.Test;

import javax.xml.datatype.DatatypeFactory;
import java.math.BigDecimal;
import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** JSON form of the operation request and result DTOs (aas4j types and the ValueOnly records). */
class OperationDtoJsonTest {

    @Test
    void aas4jOperationRequestIsWrittenInSpecForm() throws Exception {
        var request = new DefaultOperationRequest.Builder()
                .inputArguments(new DefaultOperationVariable.Builder()
                        .value(new DefaultProperty.Builder().idShort("a").valueType(DataTypeDefXsd.INT).value("5").build())
                        .build())
                .clientTimeoutDuration(DatatypeFactory.newInstance().newDuration("PT10S"))
                .build();

        var json = AasJson.mapper().readTree(AasJson.mapper().writeValueAsString(request));

        assertThat(json.get("clientTimeoutDuration").asText()).isEqualTo("PT10S");
        assertThat(json.at("/inputArguments/0/value/modelType").asText()).isEqualTo("Property");
        assertThat(json.at("/inputArguments/0/value/idShort").asText()).isEqualTo("a");
        assertThat(AasJson.mapper().writeValueAsString(new DefaultOperationRequest.Builder().build())).isEqualTo("{}");
        assertThat(AasJson.mapper().readValue("{\"clientTimeoutDuration\":\"PT1M\"}", OperationRequest.class)
                .getClientTimeoutDuration().toString()).isEqualTo("PT1M");
    }

    @Test
    void aas4jOperationResultIsReadIncludingBasyxForm() throws Exception {
        var full = AasJson.mapper().readValue("""
                {"executionState":"Completed","success":true,"messages":[{"messageType":"Info","text":"done"}],
                 "outputArguments":[{"value":{"modelType":"Property","idShort":"sum","valueType":"xs:int","value":"42"}}],
                 "inoutputArguments":[]}""", OperationResult.class);
        // BaSyx milestone-15 sends neither executionState nor messages
        var basyx = AasJson.mapper().readValue("""
                {"success":true,"inoutputArguments":[],"outputArguments":[{"value":{"modelType":"Property",
                "value":"42","valueType":"xs:int","idShort":"sum"}}]}""", OperationResult.class);

        assertThat(full.getExecutionState()).isEqualTo(org.eclipse.digitaltwin.aas4j.v3.model.ExecutionState.COMPLETED);
        assertThat(full.getSuccess()).isTrue();
        assertThat(full.getMessages()).singleElement().satisfies(m -> assertThat(m.getText()).isEqualTo("done"));
        assertThat(((Property) full.getOutputArguments().get(0).getValue()).getValue()).isEqualTo("42");
        assertThat(basyx.getExecutionState()).isNull();
        assertThat(basyx.getSuccess()).isTrue();
        assertThat(basyx.getOutputArguments()).hasSize(1);
    }

    @Test
    void valueOnlyRequestIsWrittenExactly() throws Exception {
        var request = new OperationRequestValueOnly(ValueOnly.parse("{\"a\":5,\"d\":100000.00}"),
                ValueOnly.parse("{\"io\":\"x\"}"), Duration.ofSeconds(90));

        assertThat(AasJson.mapper().writeValueAsString(request)).isEqualTo(
                "{\"inputArguments\":{\"a\":5,\"d\":100000.00},\"inoutputArguments\":{\"io\":\"x\"},"
                        + "\"clientTimeoutDuration\":\"PT1M30S\"}");
        assertThat(AasJson.mapper().writeValueAsString(OperationRequestValueOnly.of(ValueOnly.parse("{}"), null)))
                .isEqualTo("{\"inputArguments\":{}}");
    }

    @Test
    void valueOnlyRequestRejectsNonPositiveTimeout() {
        assertThatThrownBy(() -> OperationRequestValueOnly.of(null, Duration.ZERO))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> OperationRequestValueOnly.of(null, Duration.ofSeconds(-1)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void valueOnlyResultIsReadExactly() throws Exception {
        var result = AasJson.mapper().readValue("""
                {"executionState":"Completed","success":true,"messages":[{"text":"ok"}],
                 "outputArguments":{"sum":126789675432332938792837429837429837429},"inoutputArguments":{"io":"changed"}}""",
                OperationResultValueOnly.class);

        assertThat(result.executionState()).isEqualTo(ExecutionState.COMPLETED);
        assertThat(result.isSuccess()).isTrue();
        assertThat(result.messages()).extracting("text").containsExactly("ok");
        assertThat(result.outputArguments().get("sum").asDecimal())
                .isEqualTo(new BigDecimal("126789675432332938792837429837429837429"));
        assertThat(result.inoutput()).map(v -> v.get("io")).contains(ValueNode.text("changed"));
    }

    @Test
    void valueOnlyResultToleratesMissingAndUnknownFields() throws Exception {
        var result = AasJson.mapper().readValue("{\"executionState\":\"Paused\",\"extra\":1}",
                OperationResultValueOnly.class);

        assertThat(result.executionState()).isEqualTo(ExecutionState.UNKNOWN);
        assertThat(result.success()).isNull();
        assertThat(result.isSuccess()).isFalse();
        assertThat(result.messages()).isEmpty();
        assertThat(result.output()).isEmpty();
        assertThat(result.inoutput()).isEmpty();
    }
}
```

- [ ] **Step 2: Run the test to verify it fails**

Run: `mvn -pl aas.clients.core -am test -Dtest='OperationDtoJsonTest' -Dsurefire.failIfNoSpecifiedTests=false -Dgpg.skip=true 2>&1 | grep -E 'Tests run:|FAIL|ERROR|BUILD' | tail -15`
Expected: `COMPILATION ERROR` — `package org.eclipse.slm.aas.clients.core.operation does not exist`.

- [ ] **Step 3: Implement the records**

Create `aas.clients.core/src/main/java/org/eclipse/slm/aas/clients/core/operation/OperationRequestValueOnly.java`:

```java
package org.eclipse.slm.aas.clients.core.operation;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.databind.annotation.JsonSerialize;
import com.fasterxml.jackson.databind.ser.std.ToStringSerializer;
import org.eclipse.slm.aas.clients.core.valueonly.ValueOnly;
import org.eclipse.slm.aas.clients.core.valueonly.ValueOnlyMapper;

import java.time.Duration;

/**
 * Body of {@code POST …/invoke/$value} and {@code …/invoke-async/$value} ({@code OperationRequestValueOnly}):
 * the argument values as ValueOnly objects keyed by idShort, e.g. {@code {"a": 5, "b": "x"}}. Build them from
 * the Operation's variables with {@link ValueOnlyMapper#toValueOnly(java.util.List)}. Fields that are
 * {@code null} are not sent.
 *
 * <p>The non-ValueOnly variant uses aas4j's {@code OperationRequest} ({@code DefaultOperationRequest.Builder}).
 *
 * @param inputArguments        values of the input variables, or {@code null}
 * @param inoutputArguments     values of the in-output variables, or {@code null}
 * @param clientTimeoutDuration how long the client waits, sent as {@code xs:duration} (e.g. {@code PT10S}),
 *                              or {@code null}; required by the asynchronous variant from V3.1.2 on
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record OperationRequestValueOnly(
        @JsonProperty("inputArguments") ValueOnly inputArguments,
        @JsonProperty("inoutputArguments") ValueOnly inoutputArguments,
        @JsonProperty("clientTimeoutDuration") @JsonSerialize(using = ToStringSerializer.class)
        Duration clientTimeoutDuration) {

    public OperationRequestValueOnly {
        if (clientTimeoutDuration != null && (clientTimeoutDuration.isNegative() || clientTimeoutDuration.isZero())) {
            throw new IllegalArgumentException("clientTimeoutDuration must be positive, was " + clientTimeoutDuration);
        }
    }

    /** Only input arguments and a timeout. */
    public static OperationRequestValueOnly of(ValueOnly inputArguments, Duration clientTimeoutDuration) {
        return new OperationRequestValueOnly(inputArguments, null, clientTimeoutDuration);
    }
}
```

Create `aas.clients.core/src/main/java/org/eclipse/slm/aas/clients/core/operation/OperationResultValueOnly.java`:

```java
package org.eclipse.slm.aas.clients.core.operation;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import org.eclipse.slm.aas.clients.core.async.ExecutionState;
import org.eclipse.slm.aas.clients.core.error.Message;
import org.eclipse.slm.aas.clients.core.valueonly.ValueOnly;
import org.eclipse.slm.aas.clients.core.valueonly.ValueOnlyMapper;

import java.util.List;
import java.util.Optional;

/**
 * Result of {@code POST …/invoke/$value} and {@code GET …/operation-results/{handleId}/$value}
 * ({@code OperationResultValueOnly}): the output values as ValueOnly objects keyed by idShort. Merge them onto
 * the Operation's variables with {@link ValueOnlyMapper#applyValues(java.util.List, ValueOnly)}.
 *
 * <p>The non-ValueOnly variant uses aas4j's {@code OperationResult}. Unknown {@code executionState} values map
 * to {@link ExecutionState#UNKNOWN}; a missing one stays {@code null}.
 *
 * @param messages          messages of the server, never {@code null}
 * @param executionState    state of the execution, or {@code null} if not sent
 * @param success           whether the operation succeeded, or {@code null} if not sent
 * @param outputArguments   values of the output variables, or {@code null} if not sent
 * @param inoutputArguments values of the in-output variables, or {@code null} if not sent
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record OperationResultValueOnly(
        @JsonProperty("messages") List<Message> messages,
        @JsonProperty("executionState") ExecutionState executionState,
        @JsonProperty("success") Boolean success,
        @JsonProperty("outputArguments") ValueOnly outputArguments,
        @JsonProperty("inoutputArguments") ValueOnly inoutputArguments) {

    public OperationResultValueOnly {
        messages = messages == null ? List.of() : List.copyOf(messages);
    }

    /** {@code true} only if the server reported {@code success: true}. */
    public boolean isSuccess() {
        return Boolean.TRUE.equals(success);
    }

    public Optional<ValueOnly> output() {
        return Optional.ofNullable(outputArguments);
    }

    public Optional<ValueOnly> inoutput() {
        return Optional.ofNullable(inoutputArguments);
    }
}
```

- [ ] **Step 4: Run the test to verify it passes**

Run: `mvn -pl aas.clients.core -am test -Dtest='OperationDtoJsonTest' -Dsurefire.failIfNoSpecifiedTests=false -Dgpg.skip=true 2>&1 | grep -E 'Tests run:|FAIL|ERROR|BUILD' | tail -15`
Expected: 6 tests pass; `BUILD SUCCESS`.

- [ ] **Step 5: Commit**

```bash
git add aas.clients.core/src/main/java/org/eclipse/slm/aas/clients/core/operation/OperationRequestValueOnly.java \
        aas.clients.core/src/main/java/org/eclipse/slm/aas/clients/core/operation/OperationResultValueOnly.java \
        aas.clients.core/src/test/java/org/eclipse/slm/aas/clients/core/operation/OperationDtoJsonTest.java
git commit -m "feat(clients-core): Add ValueOnly operation request and result"
```

---

### Task 5: `AasClientConfig.withBaseUrl` and the `/serialization` binding

**Files:**
- Modify: `aas.clients.core/src/main/java/org/eclipse/slm/aas/clients/core/http/AasClientConfig.java`
- Create: `aas.clients.core/src/main/java/org/eclipse/slm/aas/clients/core/serialization/SerializationFormat.java`
- Create: `aas.clients.core/src/main/java/org/eclipse/slm/aas/clients/core/serialization/SerializationApi.java`
- Test: `aas.clients.core/src/test/java/org/eclipse/slm/aas/clients/core/http/AasClientConfigTest.java`
- Test: `aas.clients.core/src/test/java/org/eclipse/slm/aas/clients/core/serialization/SerializationFormatTest.java`
- Test: `aas.clients.core/src/test/java/org/eclipse/slm/aas/clients/core/serialization/SerializationApiTest.java`

`withBaseUrl` lets a client create Feign targets for a sub-URL (`{root}/submodel`, `{root}/shells/{id}`) with the same auth, TLS, timeouts, version and profile settings, while `/description` and `/serialization` stay at the root.

- [ ] **Step 1: Write the failing tests**

Create `aas.clients.core/src/test/java/org/eclipse/slm/aas/clients/core/http/AasClientConfigTest.java`:

```java
package org.eclipse.slm.aas.clients.core.http;

import org.eclipse.slm.aas.clients.core.auth.BearerTokenAuthRequestInterceptor;
import org.eclipse.slm.aas.clients.core.profile.ProfileSelection;
import org.eclipse.slm.aas.clients.core.version.ApiVersion;
import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AasClientConfigTest {

    @Test
    void withBaseUrlKeepsAllOtherSettings() {
        var auth = new BearerTokenAuthRequestInterceptor("t");
        var config = new AasClientConfig("http://host/api", auth, true, Duration.ofSeconds(3),
                Duration.ofSeconds(4), ApiVersion.V3_1, ProfileSelection.detect());

        var rebased = config.withBaseUrl("http://host/api/submodels/abc/");

        assertThat(rebased.baseUrl()).isEqualTo("http://host/api/submodels/abc");
        assertThat(rebased.auth()).isSameAs(auth);
        assertThat(rebased.disableSslCertificateValidation()).isTrue();
        assertThat(rebased.connectTimeout()).isEqualTo(Duration.ofSeconds(3));
        assertThat(rebased.readTimeout()).isEqualTo(Duration.ofSeconds(4));
        assertThat(rebased.apiVersion()).isEqualTo(ApiVersion.V3_1);
        assertThat(rebased.profileSelection()).isEqualTo(ProfileSelection.detect());
        assertThat(config.baseUrl()).isEqualTo("http://host/api");
        assertThatThrownBy(() -> config.withBaseUrl(" ")).isInstanceOf(IllegalArgumentException.class);
    }
}
```

Create `aas.clients.core/src/test/java/org/eclipse/slm/aas/clients/core/serialization/SerializationFormatTest.java`:

```java
package org.eclipse.slm.aas.clients.core.serialization;

import org.eclipse.slm.aas.clients.core.version.ApiVersion;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SerializationFormatTest {

    @Test
    void mediaTypesFollowTheApiVersion() {
        assertThat(SerializationFormat.JSON.mediaType(ApiVersion.V3_0)).isEqualTo("application/json");
        assertThat(SerializationFormat.XML.mediaType(ApiVersion.V3_2)).isEqualTo("application/xml");
        assertThat(SerializationFormat.AASX.mediaType(ApiVersion.V3_0))
                .isEqualTo("application/asset-administration-shell-package+xml");
        assertThat(SerializationFormat.AASX.mediaType(ApiVersion.V3_1))
                .isEqualTo("application/asset-administration-shell-package+xml");
        assertThat(SerializationFormat.AASX.mediaType(ApiVersion.V3_2)).isEqualTo("application/aas+zip");
        assertThatThrownBy(() -> SerializationFormat.JSON.mediaType(null)).isInstanceOf(NullPointerException.class);
    }
}
```

Create `aas.clients.core/src/test/java/org/eclipse/slm/aas/clients/core/serialization/SerializationApiTest.java`:

```java
package org.eclipse.slm.aas.clients.core.serialization;

import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import org.eclipse.slm.aas.clients.core.http.AasClientConfig;
import org.eclipse.slm.aas.clients.core.http.AasFeignClientFactory;
import org.eclipse.slm.aas.clients.core.version.ApiVersion;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import java.util.List;

import static com.github.tomakehurst.wiremock.client.WireMock.*;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.assertj.core.api.Assertions.assertThat;

class SerializationApiTest {

    @RegisterExtension
    static WireMockExtension wm = WireMockExtension.newInstance().options(wireMockConfig().dynamicPort()).build();

    private SerializationApi api() {
        return AasFeignClientFactory.create(SerializationApi.class,
                new AasClientConfig(wm.baseUrl(), null, false, null, null, null, null));
    }

    @Test
    void repeatsIdsAndSendsAcceptHeader() {
        wm.stubFor(get(urlPathEqualTo("/serialization")).willReturn(aResponse().withStatus(200)
                .withHeader("Content-Type", "application/aas+zip").withBody(new byte[] {80, 75})));

        var aasx = api().generateSerialization(List.of("YQ"), List.of("Yg", "Yw"), false,
                SerializationFormat.AASX.mediaType(ApiVersion.V3_2));

        assertThat(aasx.content()).containsExactly(80, 75);
        assertThat(aasx.contentType()).isEqualTo("application/aas+zip");
        wm.verify(getRequestedFor(urlEqualTo(
                "/serialization?aasIds=YQ&submodelIds=Yg&submodelIds=Yw&includeConceptDescriptions=false"))
                .withHeader("Accept", equalTo("application/aas+zip")));
    }

    @Test
    void leavesOutNullParameters() {
        wm.stubFor(get(urlPathEqualTo("/serialization")).willReturn(okJson("{}")));

        var json = api().generateSerialization(null, null, null, SerializationFormat.JSON.mediaType(ApiVersion.V3_0));

        assertThat(json.contentType()).startsWith("application/json");
        wm.verify(getRequestedFor(urlEqualTo("/serialization")).withHeader("Accept", equalTo("application/json")));
    }
}
```

- [ ] **Step 2: Run the tests to verify they fail**

Run: `mvn -pl aas.clients.core -am test -Dtest='AasClientConfigTest,SerializationFormatTest,SerializationApiTest' -Dsurefire.failIfNoSpecifiedTests=false -Dgpg.skip=true 2>&1 | grep -E 'Tests run:|FAIL|ERROR|BUILD' | tail -15`
Expected: `COMPILATION ERROR` — `cannot find symbol … method withBaseUrl(java.lang.String)` and `package org.eclipse.slm.aas.clients.core.serialization does not exist`.

- [ ] **Step 3: Add `withBaseUrl`**

Replace the whole content of `aas.clients.core/src/main/java/org/eclipse/slm/aas/clients/core/http/AasClientConfig.java` with:

```java
package org.eclipse.slm.aas.clients.core.http;

import org.eclipse.slm.aas.clients.core.auth.AuthRequestInterceptor;
import org.eclipse.slm.aas.clients.core.profile.ProfileSelection;
import org.eclipse.slm.aas.clients.core.version.ApiVersion;

import java.time.Duration;

/**
 * Immutable client configuration. {@code null} values for timeouts and profile selection are
 * replaced by defaults; {@code apiVersion} and {@code auth} may stay {@code null}.
 *
 * @param baseUrl       base URL including any path prefix such as {@code /api/v3.0}; trailing slashes are removed
 * @param apiVersion    API version to use, or {@code null} to derive it from the profiles (default: latest)
 */
public record AasClientConfig(String baseUrl,
                              AuthRequestInterceptor auth,
                              boolean disableSslCertificateValidation,
                              Duration connectTimeout,
                              Duration readTimeout,
                              ApiVersion apiVersion,
                              ProfileSelection profileSelection) {

    public static final Duration DEFAULT_CONNECT_TIMEOUT = Duration.ofSeconds(10);
    public static final Duration DEFAULT_READ_TIMEOUT = Duration.ofSeconds(60);

    public AasClientConfig {
        if (baseUrl == null || baseUrl.isBlank()) {
            throw new IllegalArgumentException("baseUrl must not be null or blank");
        }
        baseUrl = baseUrl.trim().replaceAll("/+$", "");
        if (baseUrl.isEmpty()) {
            throw new IllegalArgumentException("baseUrl must not be empty after removing trailing slashes");
        }
        connectTimeout = connectTimeout != null ? connectTimeout : DEFAULT_CONNECT_TIMEOUT;
        readTimeout = readTimeout != null ? readTimeout : DEFAULT_READ_TIMEOUT;
        if (connectTimeout.isZero() || connectTimeout.isNegative()) {
            throw new IllegalArgumentException("connectTimeout must be positive");
        }
        if (readTimeout.isZero() || readTimeout.isNegative()) {
            throw new IllegalArgumentException("readTimeout must be positive");
        }
        profileSelection = profileSelection != null ? profileSelection : ProfileSelection.none();
    }

    /**
     * The same configuration for another base URL, e.g. the URL of one submodel inside a repository
     * ({@code http://host/submodels/<id>}) for a client bound to it.
     *
     * @param baseUrl the new base URL; normalized like in the constructor
     * @return a copy with the new base URL and all other settings unchanged
     */
    public AasClientConfig withBaseUrl(String baseUrl) {
        return new AasClientConfig(baseUrl, auth, disableSslCertificateValidation, connectTimeout, readTimeout,
                apiVersion, profileSelection);
    }
}
```

- [ ] **Step 4: Implement `SerializationFormat` and `SerializationApi`**

Create `aas.clients.core/src/main/java/org/eclipse/slm/aas/clients/core/serialization/SerializationFormat.java`:

```java
package org.eclipse.slm.aas.clients.core.serialization;

import org.eclipse.slm.aas.clients.core.version.ApiVersion;

import java.util.Objects;

/**
 * Formats of {@code GET /serialization} (operation {@code GenerateSerializationByIds}), selected with the
 * {@code Accept} header.
 */
public enum SerializationFormat {

    /** An {@code Environment} in JSON. */
    JSON,
    /** An {@code Environment} in XML. */
    XML,
    /** An AASX package. Its media type changed in V3.2. */
    AASX;

    /** AASX media type up to V3.1. */
    public static final String AASX_MEDIA_TYPE_V3_0 = "application/asset-administration-shell-package+xml";
    /** AASX media type from V3.2 on. */
    public static final String AASX_MEDIA_TYPE_V3_2 = "application/aas+zip";

    /** The media type to send as {@code Accept} for the given API version. */
    public String mediaType(ApiVersion apiVersion) {
        Objects.requireNonNull(apiVersion, "apiVersion");
        return switch (this) {
            case JSON -> "application/json";
            case XML -> "application/xml";
            case AASX -> apiVersion.isAtLeast(ApiVersion.V3_2) ? AASX_MEDIA_TYPE_V3_2 : AASX_MEDIA_TYPE_V3_0;
        };
    }
}
```

Create `aas.clients.core/src/main/java/org/eclipse/slm/aas/clients/core/serialization/SerializationApi.java`:

```java
package org.eclipse.slm.aas.clients.core.serialization;

import feign.Headers;
import feign.Param;
import feign.RequestLine;
import org.eclipse.slm.aas.clients.core.attachment.Attachment;

import java.util.List;

/**
 * {@code GET /serialization} (operation {@code GenerateSerializationByIds}) at the root of a service. Identifiers
 * are already Base64URL-encoded; {@code null} lists are not sent. The {@code Accept} header selects the format
 * (see {@link SerializationFormat#mediaType}).
 *
 * <p><b>Internal:</b> used by client implementations; not part of the public API and may change without notice.
 */
public interface SerializationApi {

    @RequestLine("GET /serialization?aasIds={aasIds}&submodelIds={submodelIds}"
            + "&includeConceptDescriptions={includeConceptDescriptions}")
    @Headers("Accept: {accept}")
    Attachment generateSerialization(@Param("aasIds") List<String> aasIds,
                                     @Param("submodelIds") List<String> submodelIds,
                                     @Param("includeConceptDescriptions") Boolean includeConceptDescriptions,
                                     @Param("accept") String accept);
}
```

- [ ] **Step 5: Run the tests to verify they pass**

Run: `mvn -pl aas.clients.core -am test -Dtest='AasClientConfigTest,SerializationFormatTest,SerializationApiTest' -Dsurefire.failIfNoSpecifiedTests=false -Dgpg.skip=true 2>&1 | grep -E 'Tests run:|FAIL|ERROR|BUILD' | tail -15`
Expected: `AasClientConfigTest` 1, `SerializationFormatTest` 1, `SerializationApiTest` 2 pass; `BUILD SUCCESS`.

- [ ] **Step 6: Commit**

```bash
git add aas.clients.core/src/main/java/org/eclipse/slm/aas/clients/core/http/AasClientConfig.java \
        aas.clients.core/src/main/java/org/eclipse/slm/aas/clients/core/serialization/SerializationFormat.java \
        aas.clients.core/src/main/java/org/eclipse/slm/aas/clients/core/serialization/SerializationApi.java \
        aas.clients.core/src/test/java/org/eclipse/slm/aas/clients/core/http/AasClientConfigTest.java \
        aas.clients.core/src/test/java/org/eclipse/slm/aas/clients/core/serialization/SerializationFormatTest.java \
        aas.clients.core/src/test/java/org/eclipse/slm/aas/clients/core/serialization/SerializationApiTest.java
git commit -m "feat(clients-core): Add config rebasing and the serialization endpoint binding"
```

---

### Task 6: Verify the whole build

No new code. Phase 4a must leave every existing module green before phase 4b adds the client modules; the spec is updated at the end of phase 4b.

- [ ] **Step 1: Run the whole build**

Run: `mvn clean verify -Dgpg.skip=true 2>&1 | grep -E 'Tests run:.*Fail|Reactor Summary|SUCCESS|FAILURE|BUILD' | tail -25`
Expected: every module `SUCCESS`, `BUILD SUCCESS`. Unit test totals (lines without ` in `): `aas.clients.core` 455 (421 + 6 + 1 + 5 + 5 + 7 + 6 + 1 + 1 + 2), `aas.clients.shell-registry` 86, `aas.clients.submodel-registry` 53, `aas.clients.discovery` 44 (the registry and discovery totals include their Testcontainers integration tests, which run in the same surefire execution). Needs Docker; takes several minutes.

- [ ] **Step 2: Check that no attribution slipped into commits and nothing unrelated was committed**

Run: `git log main..HEAD --format=%B | grep -ci -E 'co-authored-by|generated with|claude'`
Expected: `0`

Run: `git status --short`
Expected: only `?? .claude/` and `?? docs/superpowers/plans/2026-09-17-aas-operation-invoke.md`.
