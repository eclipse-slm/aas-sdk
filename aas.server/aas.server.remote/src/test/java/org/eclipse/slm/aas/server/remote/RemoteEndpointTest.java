package org.eclipse.slm.aas.server.remote;

import com.github.tomakehurst.wiremock.WireMockServer;
import org.eclipse.digitaltwin.aas4j.v3.model.AssetAdministrationShell;
import org.eclipse.digitaltwin.aas4j.v3.model.AssetKind;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultAssetAdministrationShell;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultAssetInformation;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultFile;
import org.eclipse.slm.aas.clients.shellregistry.AasRegistryClient;
import org.eclipse.slm.aas.core.id.IdEncoder;
import org.eclipse.slm.aas.core.version.ApiVersion;
import org.eclipse.slm.aas.server.core.endpoint.AasEndpoint;
import org.eclipse.slm.aas.server.core.handler.AasEndpointHandler;
import org.eclipse.slm.aas.server.core.http.AasRequest;
import org.eclipse.slm.aas.server.core.http.AasResponse;
import org.eclipse.slm.aas.server.core.provider.RequestContext;
import org.eclipse.slm.aas.server.core.provider.ShellProvider;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.Optional;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.options;
import static org.assertj.core.api.Assertions.assertThat;
import static org.eclipse.slm.aas.server.remote.RemoteFixtures.descriptor;
import static org.eclipse.slm.aas.server.remote.RemoteFixtures.json;
import static org.eclipse.slm.aas.server.remote.RemoteFixtures.page;
import static org.eclipse.slm.aas.server.remote.RemoteFixtures.submodel;

/**
 * An endpoint with a local shell and a {@link RemoteSubmodelProvider} over HTTP-like requests to its
 * {@link AasEndpointHandler}; the registry and the remote server are WireMock stubs.
 */
class RemoteEndpointTest {

    private static final String SHELL = "urn:test:shell:local";
    private static final String REMOTE = "urn:test:sm:remote";
    private static final String OPERATION_RESULT = "{\"executionState\":\"Completed\",\"success\":true,"
            + "\"outputArguments\":[{\"value\":{\"modelType\":\"Property\",\"idShort\":\"text\","
            + "\"valueType\":\"xs:string\",\"value\":\"hello\"}}]}";
    private static final String OPERATION_REQUEST = "{\"inputArguments\":[{\"value\":{\"modelType\":\"Property\","
            + "\"idShort\":\"text\",\"valueType\":\"xs:string\",\"value\":\"hello\"}}],"
            + "\"clientTimeoutDuration\":\"PT10S\"}";

    static WireMockServer wireMock;

    private AasEndpointHandler handler;

    /** One shell, {@link #SHELL}, without own submodel references. */
    static final class LocalShells implements ShellProvider {
        @Override
        public boolean handles(String shellId) {
            return SHELL.equals(shellId);
        }

        @Override
        public Optional<AssetAdministrationShell> getShell(String shellId, RequestContext ctx) {
            return Optional.of(new DefaultAssetAdministrationShell.Builder().id(SHELL).idShort("Local")
                    .assetInformation(new DefaultAssetInformation.Builder().assetKind(AssetKind.INSTANCE)
                            .globalAssetId("urn:test:asset:local").build())
                    .build());
        }
    }

    @BeforeAll
    static void start() {
        wireMock = new WireMockServer(options().dynamicPort());
        wireMock.start();
    }

    @AfterAll
    static void stop() {
        wireMock.stop();
    }

    @BeforeEach
    void setUp() {
        wireMock.resetAll();
        var remoteBase = "/remote/submodels/" + IdEncoder.encode(REMOTE);
        wireMock.stubFor(get(urlPathEqualTo("/registry/shell-descriptors/" + IdEncoder.encode(SHELL)
                + "/submodel-descriptors")).willReturn(okJson(page(descriptor(REMOTE,
                wireMock.baseUrl() + remoteBase)))));
        wireMock.stubFor(get(urlPathEqualTo(remoteBase)).willReturn(okJson(json(submodel(REMOTE)))));
        wireMock.stubFor(get(urlPathEqualTo(remoteBase + "/submodel-elements/Nameplate.Serial"))
                .willReturn(okJson(json(RemoteFixtures.property("Serial", "SN-1")))));
        wireMock.stubFor(get(urlPathEqualTo(remoteBase + "/submodel-elements/Echo"))
                .willReturn(okJson(json(submodel(REMOTE).getSubmodelElements().get(1)))));
        wireMock.stubFor(post(urlPathEqualTo(remoteBase + "/submodel-elements/Echo/invoke"))
                .willReturn(okJson(OPERATION_RESULT)));
        wireMock.stubFor(get(urlPathEqualTo(remoteBase + "/submodel-elements/Manual"))
                .willReturn(okJson(json(new DefaultFile.Builder().idShort("Manual").contentType("application/pdf")
                        .value("/aasx/manual.pdf").build()))));
        wireMock.stubFor(get(urlPathEqualTo(remoteBase + "/submodel-elements/Manual/attachment"))
                .willReturn(aResponse().withStatus(200).withHeader("Content-Type", "application/pdf")
                        .withBody("%PDF-remote")));
        var remote = RemoteSubmodelProvider.builder()
                .aasRegistry(AasRegistryClient.builder(wireMock.baseUrl() + "/registry").build())
                .trustedHosts("localhost").allowInsecureHttp().build();
        handler = AasEndpointHandler.of(AasEndpoint.builder("/api").apiVersion(ApiVersion.V3_0)
                .shells(new LocalShells()).submodels(remote).build());
    }

    @AfterEach
    void close() {
        handler.close();
    }

    private AasResponse send(String method, String path, String body) {
        var builder = AasRequest.builder().method(method).rawPath(path.contains("?") ? path.substring(0,
                path.indexOf('?')) : path).rawQuery(path.contains("?") ? path.substring(path.indexOf('?') + 1) : null)
                .baseUrl(URI.create("http://app.example")).bearerToken("caller-token");
        if (body != null) {
            var bytes = body.getBytes(StandardCharsets.UTF_8);
            builder.header("Content-Type", "application/json").body(() -> new ByteArrayInputStream(bytes));
        }
        return handler.handle(builder.build());
    }

    private static String text(AasResponse response) {
        return new String(response.bodyBytes(), StandardCharsets.UTF_8);
    }

    private static String superpath() {
        return "/api/shells/" + IdEncoder.encode(SHELL) + "/submodels/" + IdEncoder.encode(REMOTE);
    }

    @Test
    void servesTheRemoteSubmodelThroughTheShellAndDirectlyOnceTheShellWasRead() {
        // without a Submodel Registry the provider learns the descriptor from the shell's descriptors
        assertThat(send("GET", "/api/submodels/" + IdEncoder.encode(REMOTE), null).status()).isEqualTo(404);
        var refs = send("GET", "/api/shells/" + IdEncoder.encode(SHELL) + "/submodel-refs", null);
        assertThat(refs.status()).isEqualTo(200);
        assertThat(text(refs)).contains(REMOTE);

        var value = send("GET", superpath() + "/submodel-elements/Nameplate.Serial/$value", null);
        assertThat(value.status()).isEqualTo(200);
        assertThat(text(value)).isEqualTo("\"SN-1\"");

        var core = send("GET", "/api/submodels/" + IdEncoder.encode(REMOTE) + "?level=core", null);
        assertThat(core.status()).isEqualTo(200);
        assertThat(text(core)).contains("\"idShort\":\"Nameplate\"").doesNotContain("SN-1");

        assertThat(send("GET", "/api/submodels/" + IdEncoder.encode("urn:unknown"), null).status()).isEqualTo(404);
        assertThat(send("PUT", "/api/submodels/" + IdEncoder.encode(REMOTE), json(submodel(REMOTE))).status())
                .isEqualTo(501);
        assertThat(send("GET", "/api/submodels", null).status()).isEqualTo(200);
    }

    @Test
    void passesOperationsOnWithTheCallersTokenAlsoAsynchronously() throws Exception {
        var echo = superpath() + "/submodel-elements/Echo";
        var sync = send("POST", echo + "/invoke", OPERATION_REQUEST);
        assertThat(sync.status()).isEqualTo(200);
        assertThat(text(sync)).contains("\"value\":\"hello\"");

        var started = send("POST", echo + "/invoke-async", OPERATION_REQUEST);
        assertThat(started.status()).isEqualTo(202);
        var status = started.header("Location").orElseThrow();
        var statusPath = status.substring(status.indexOf("/api/"));
        AasResponse polled = send("GET", statusPath, null);
        for (int i = 0; i < 100 && polled.status() == 200; i++) {
            Thread.sleep(50);
            polled = send("GET", statusPath, null);
        }
        assertThat(polled.status()).isEqualTo(302);
        var result = polled.header("Location").orElseThrow();
        var finished = send("GET", result.substring(result.indexOf("/api/")), null);
        assertThat(text(finished)).contains("\"executionState\":\"Completed\"").contains("\"value\":\"hello\"");
        wireMock.verify(2, postRequestedFor(urlPathEqualTo("/remote/submodels/" + IdEncoder.encode(REMOTE)
                + "/submodel-elements/Echo/invoke")).withHeader("Authorization", equalTo("Bearer caller-token")));
    }

    @Test
    void doesNotResolveRemoteSubmodelsForRequestsOfAnotherServersProvider() {
        var hop = AasRequest.builder().method("GET").rawPath(superpath()).baseUrl(URI.create("http://app.example"))
                .header(RemoteSubmodelProvider.HOP_HEADER, "1").build();
        assertThat(handler.handle(hop).status()).isEqualTo(404);
        var refs = handler.handle(AasRequest.builder().method("GET").rawPath("/api/shells/" + IdEncoder.encode(SHELL)
                + "/submodel-refs").baseUrl(URI.create("http://app.example"))
                .header(RemoteSubmodelProvider.HOP_HEADER, "1").build());
        assertThat(text(refs)).doesNotContain(REMOTE);
        wireMock.verify(0, getRequestedFor(urlPathEqualTo("/remote/submodels/" + IdEncoder.encode(REMOTE))));
    }

    @Test
    void readsAttachmentsAndRefusesToWriteThem() {
        var manual = superpath() + "/submodel-elements/Manual/attachment";
        var attachment = send("GET", manual, null);
        assertThat(attachment.status()).isEqualTo(200);
        assertThat(attachment.header("Content-Type")).contains("application/pdf");
        assertThat(text(attachment)).isEqualTo("%PDF-remote");
        assertThat(send("DELETE", manual, null).status()).isEqualTo(501);
    }
}
