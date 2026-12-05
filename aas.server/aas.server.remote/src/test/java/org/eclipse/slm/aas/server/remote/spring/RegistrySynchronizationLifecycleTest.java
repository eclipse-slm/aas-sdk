package org.eclipse.slm.aas.server.remote.spring;

import com.github.tomakehurst.wiremock.WireMockServer;
import org.eclipse.digitaltwin.aas4j.v3.model.AssetAdministrationShell;
import org.eclipse.digitaltwin.aas4j.v3.model.AssetKind;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultAssetAdministrationShell;
import org.eclipse.digitaltwin.aas4j.v3.model.impl.DefaultAssetInformation;
import org.eclipse.slm.aas.clients.shellregistry.AasRegistryClient;
import org.eclipse.slm.aas.core.paging.Page;
import org.eclipse.slm.aas.core.paging.PageRequest;
import org.eclipse.slm.aas.server.core.endpoint.AasEndpoint;
import org.eclipse.slm.aas.server.core.provider.RequestContext;
import org.eclipse.slm.aas.server.core.provider.ShellFilter;
import org.eclipse.slm.aas.server.core.provider.ShellProvider;
import org.eclipse.slm.aas.server.remote.RegistrySynchronizer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.net.URI;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.delete;
import static com.github.tomakehurst.wiremock.client.WireMock.deleteRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathMatching;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.options;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

/** {@link RegistrySynchronizationLifecycle} directly, with one shell and a WireMock AAS Registry. */
class RegistrySynchronizationLifecycleTest {

    private static final String SHELL = "urn:lc:shell:1";

    static WireMockServer wireMock;

    /** One shell; {@link #gate} may block {@code getShell}, {@link #failures} make it throw an Error first. */
    static final class Shells implements ShellProvider {
        volatile CountDownLatch gate;
        final AtomicInteger failures = new AtomicInteger();

        @Override
        public boolean handles(String shellId) {
            return shellId.startsWith("urn:lc:");
        }

        @Override
        public Optional<AssetAdministrationShell> getShell(String shellId, RequestContext ctx) {
            if (failures.getAndDecrement() > 0) {
                throw new StackOverflowError("provider bug");
            }
            var latch = gate;
            if (latch != null) {
                try {
                    latch.await(30, TimeUnit.SECONDS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new IllegalStateException("interrupted", e);
                }
            }
            return Optional.of(new DefaultAssetAdministrationShell.Builder().id(shellId).idShort("S")
                    .assetInformation(new DefaultAssetInformation.Builder().assetKind(AssetKind.INSTANCE)
                            .globalAssetId("urn:a").build()).build());
        }

        @Override
        public Page<AssetAdministrationShell> listShells(ShellFilter filter, PageRequest page, RequestContext ctx) {
            return Page.last(List.of(getShell(SHELL, ctx).orElseThrow()));
        }
    }

    private final Shells shells = new Shells();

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
    void reset() {
        wireMock.resetAll();
        wireMock.stubFor(get(urlPathMatching("/shell-descriptors/.+")).willReturn(aResponse().withStatus(404)));
        wireMock.stubFor(post(urlPathEqualTo("/shell-descriptors")).willReturn(aResponse().withStatus(201)
                .withHeader("Content-Type", "application/json").withBody("{}")));
        wireMock.stubFor(delete(urlPathMatching("/shell-descriptors/.+")).willReturn(aResponse().withStatus(204)));
    }

    private RegistrySynchronizer synchronizer() {
        return RegistrySynchronizer.builder(AasEndpoint.builder("/api").shells(shells).build())
                .externalBaseUrl(URI.create("https://app.example"))
                .aasRegistry(AasRegistryClient.builder(wireMock.baseUrl()).build()).build();
    }

    private static RegistrySynchronizationProperties properties(Duration retry, Duration maxRetry,
                                                                Duration interval) {
        var properties = new RegistrySynchronizationProperties();
        properties.setRetryDelay(retry);
        properties.setMaxRetryDelay(maxRetry);
        properties.setSyncInterval(interval);
        return properties;
    }

    private static boolean syncThreadAlive() {
        return Thread.getAllStackTraces().keySet().stream()
                .anyMatch(t -> t.getName().equals("aas-registry-sync") && t.isAlive());
    }

    @Test
    void validatesTheDurations() {
        var sync = List.<RegistrySynchronizer>of();
        assertThatThrownBy(() -> new RegistrySynchronizationLifecycle(sync, properties(Duration.ZERO,
                Duration.ofSeconds(1), null))).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("retry-delay");
        assertThatThrownBy(() -> new RegistrySynchronizationLifecycle(sync, properties(Duration.ofSeconds(2),
                Duration.ofSeconds(1), null))).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("max-retry-delay");
        assertThatThrownBy(() -> new RegistrySynchronizationLifecycle(sync, properties(Duration.ofSeconds(1),
                Duration.ofSeconds(1), Duration.ofSeconds(-1)))).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("sync-interval");
    }

    @Test
    void synchronizesEveryIntervalAfterTheFirstCompleteRun() {
        var lifecycle = new RegistrySynchronizationLifecycle(List.of(synchronizer()),
                properties(Duration.ofMillis(50), Duration.ofMillis(100), Duration.ofMillis(100)));
        lifecycle.start();
        try {
            await().atMost(Duration.ofSeconds(10)).untilAsserted(() ->
                    assertThat(wireMock.findAll(postRequestedFor(urlPathEqualTo("/shell-descriptors"))))
                            .hasSizeGreaterThanOrEqualTo(3));
        } finally {
            lifecycle.stop();
        }
    }

    @Test
    void capsTheRetryDelayAndSurvivesErrorsOfARun() {
        shells.failures.set(1);
        wireMock.stubFor(post(urlPathEqualTo("/shell-descriptors")).willReturn(aResponse().withStatus(503)));
        var lifecycle = new RegistrySynchronizationLifecycle(List.of(synchronizer()),
                properties(Duration.ofMillis(20), Duration.ofMillis(40), null));
        lifecycle.start();
        try {
            // doubling without cap: 20, 40, 80, 160, 320, 640 ms ... ; with the cap every 40 ms
            await().atMost(Duration.ofSeconds(10)).untilAsserted(() ->
                    assertThat(wireMock.findAll(postRequestedFor(urlPathEqualTo("/shell-descriptors"))))
                            .hasSizeGreaterThanOrEqualTo(12));
        } finally {
            lifecycle.stop();
        }
        assertThat(shells.failures.get()).isNegative();
    }

    @Test
    void stopsDuringARunningSynchronizationWithoutLeakingTheThreadAndCanStartAgain() throws Exception {
        shells.gate = new CountDownLatch(1);
        var properties = properties(Duration.ofMillis(50), Duration.ofMillis(100), null);
        properties.setUnregisterOnShutdown(true);
        var lifecycle = new RegistrySynchronizationLifecycle(List.of(synchronizer()), properties);
        lifecycle.start();
        await().atMost(Duration.ofSeconds(5)).until(RegistrySynchronizationLifecycleTest::syncThreadAlive);

        lifecycle.stop();
        assertThat(lifecycle.isRunning()).isFalse();
        await().atMost(Duration.ofSeconds(5)).until(() -> !syncThreadAlive());
        wireMock.verify(0, postRequestedFor(urlPathEqualTo("/shell-descriptors")));

        shells.gate = null;
        lifecycle.start();
        await().atMost(Duration.ofSeconds(10)).untilAsserted(() ->
                wireMock.verify(1, postRequestedFor(urlPathEqualTo("/shell-descriptors"))));
        lifecycle.stop();
        wireMock.verify(deleteRequestedFor(urlPathMatching("/shell-descriptors/.+")));
        assertThat(syncThreadAlive()).isFalse();
    }
}
