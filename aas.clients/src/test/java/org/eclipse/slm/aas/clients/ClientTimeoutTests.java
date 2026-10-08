package org.eclipse.slm.aas.clients;

import com.sun.net.httpserver.HttpServer;
import org.eclipse.slm.aas.clients.conceptdescriptionrepository.ConceptDescriptionRepositoryClient;
import org.eclipse.slm.aas.clients.shellregistry.AasRegistryClient;
import org.eclipse.slm.aas.clients.shellrepository.AasRepositoryClient;
import org.eclipse.slm.aas.clients.submodelregistry.SubmodelRegistryClient;
import org.eclipse.slm.aas.clients.submodelrepository.SubmodelRepositoryClient;
import org.eclipse.slm.aas.model.shellregistry.requests.GetAllShellDescriptorsFilter;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** The timeout-taking constructors give up on a server that does not answer in time. */
class ClientTimeoutTests {

    private static final Duration CONNECT = Duration.ofSeconds(1);
    private static final Duration READ = Duration.ofMillis(300);
    private static final long SERVER_DELAY_MS = 5_000;

    private HttpServer server;
    private ExecutorService executor;

    @BeforeEach
    void startSlowServer() throws IOException {
        executor = Executors.newCachedThreadPool();
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.setExecutor(executor);
        server.createContext("/", exchange -> {
            try {
                Thread.sleep(SERVER_DELAY_MS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            var bytes = "{}".getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, bytes.length);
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
    void registryClientFailsWhenTheReadTimeoutIsExceeded() {
        var client = new AasRegistryClient(url(), null, false, CONNECT, READ);
        long start = System.nanoTime();

        assertThatThrownBy(() -> client.getAllShellDescriptors(GetAllShellDescriptorsFilter.builder().limit(1).build()))
                .isInstanceOf(RuntimeException.class);
        assertThat(elapsedMs(start)).isLessThan(SERVER_DELAY_MS - 1_000);
    }

    @Test
    void submodelRepositoryClientGivesUpWhenTheReadTimeoutIsExceeded() {
        var client = new SubmodelRepositoryClient(url(), null, false, CONNECT, READ);
        long start = System.nanoTime();

        assertThat(client.getSubmodel("urn:sm:1")).isEmpty();
        assertThat(elapsedMs(start)).isLessThan(SERVER_DELAY_MS - 1_000);
    }

    @Test
    void conceptDescriptionClientGivesUpWhenTheReadTimeoutIsExceeded() {
        var client = new ConceptDescriptionRepositoryClient(url(), CONNECT, READ);
        long start = System.nanoTime();

        assertThat(client.getConceptDescription("urn:cd:1")).isEmpty();
        assertThat(elapsedMs(start)).isLessThan(SERVER_DELAY_MS - 1_000);
    }

    @Test
    void submodelRegistryClientFailsWhenTheReadTimeoutIsExceeded() {
        var client = new SubmodelRegistryClient(url(), null, false, CONNECT, READ);
        long start = System.nanoTime();

        assertThatThrownBy(() -> client.getSubmodelDescriptor("urn:sm:1")).isInstanceOf(RuntimeException.class);
        assertThat(elapsedMs(start)).isLessThan(SERVER_DELAY_MS - 1_000);
    }

    @Test
    void aasRepositoryClientGivesUpWhenTheReadTimeoutIsExceeded() {
        var client = new AasRepositoryClient(url(), null, false, CONNECT, READ);
        long start = System.nanoTime();

        assertThat(client.getAas("urn:aas:1")).isEmpty();
        assertThat(elapsedMs(start)).isLessThan(SERVER_DELAY_MS - 1_000);
    }

    private static long elapsedMs(long startNanos) {
        return Duration.ofNanos(System.nanoTime() - startNanos).toMillis();
    }
}
