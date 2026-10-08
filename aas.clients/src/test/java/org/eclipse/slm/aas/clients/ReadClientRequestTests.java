package org.eclipse.slm.aas.clients;

import com.sun.net.httpserver.HttpServer;
import org.eclipse.slm.aas.clients.shellrepository.AasRepositoryClient;
import org.eclipse.slm.aas.clients.submodelregistry.SubmodelRegistryClient;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import static org.assertj.core.api.Assertions.assertThat;

/** Request paths of the read operations of the submodel registry and the AAS repository clients. */
class ReadClientRequestTests {

    /** Standard Base64 of this id contains '/' and padding; base64url without padding is "dXJuOnNtOmE_Pg". */
    private static final String ID_WITH_SLASH_IN_BASE64 = "urn:sm:a?>";
    private static final String ID_BASE64URL = "dXJuOnNtOmE_Pg";

    private HttpServer server;
    private ExecutorService executor;
    private final Map<String, String> bodies = new ConcurrentHashMap<>();
    private final List<String> requests = new CopyOnWriteArrayList<>();

    @BeforeEach
    void startServer() throws IOException {
        executor = Executors.newCachedThreadPool();
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.setExecutor(executor);
        server.createContext("/", exchange -> {
            String path = exchange.getRequestURI().getRawPath();
            requests.add(path);
            String body = bodies.get(path);
            var bytes = (body == null ? "{}" : body).getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(body == null ? 404 : 200, bytes.length);
            exchange.getResponseBody().write(bytes);
            exchange.close();
        });
        server.start();
    }

    @AfterEach
    void stopServer() {
        server.stop(0);
        executor.shutdownNow();
    }

    private String url() {
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    @Test
    void submodelRegistryClientEncodesTheIdAsBase64UrlWithoutPadding() {
        bodies.put("/submodel-descriptors/" + ID_BASE64URL, """
                {"id":"%s","endpoints":[{"interface":"SUBMODEL-3.0","protocolInformation":{"href":"http://x/submodels/y"}}]}
                """.formatted(ID_WITH_SLASH_IN_BASE64));
        var client = new SubmodelRegistryClient(url(), null, false);

        var descriptor = client.getSubmodelDescriptor(ID_WITH_SLASH_IN_BASE64);

        assertThat(requests).containsExactly("/submodel-descriptors/" + ID_BASE64URL);
        assertThat(descriptor).get().extracting(d -> d.getId()).isEqualTo(ID_WITH_SLASH_IN_BASE64);
    }

    @Test
    void aasRepositoryClientReadsTheShellWithASingleRequest() {
        bodies.put("/shells/" + ID_BASE64URL, """
                {"modelType":"AssetAdministrationShell","id":"%s",
                 "assetInformation":{"assetKind":"Instance","globalAssetId":"urn:asset"},
                 "submodels":[{"type":"ModelReference","keys":[{"type":"Submodel","value":"urn:sm:1"}]}]}
                """.formatted(ID_WITH_SLASH_IN_BASE64));
        var client = new AasRepositoryClient(url());

        var aas = client.getAas(ID_WITH_SLASH_IN_BASE64);

        assertThat(aas).get().extracting(shell -> shell.getSubmodels().getFirst().getKeys().getFirst().getValue())
                .isEqualTo("urn:sm:1");
        assertThat(requests).containsExactly("/shells/" + ID_BASE64URL);
    }
}
