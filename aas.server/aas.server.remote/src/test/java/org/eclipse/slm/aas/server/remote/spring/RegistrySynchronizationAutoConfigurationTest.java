package org.eclipse.slm.aas.server.remote.spring;

import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.stubbing.Scenario;
import org.eclipse.slm.aas.clients.shellregistry.AasRegistryClient;
import org.eclipse.slm.aas.core.id.IdEncoder;
import org.eclipse.slm.aas.server.core.endpoint.AasChangeEvent;
import org.eclipse.slm.aas.server.core.endpoint.AasChangeListener;
import org.eclipse.slm.aas.server.core.endpoint.AasEndpoint;
import org.eclipse.slm.aas.server.core.provider.RequestContext;
import org.eclipse.slm.aas.server.remote.RegistrySynchronizer;
import org.eclipse.slm.aas.server.remote.TestEndpoints;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.context.annotation.ImportCandidates;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.net.URI;
import java.time.Duration;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.delete;
import static com.github.tomakehurst.wiremock.client.WireMock.deleteRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.options;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

/**
 * {@link RegistrySynchronizationAutoConfiguration} with a {@link RegistrySynchronizer} bean over
 * {@link TestEndpoints#local()} and a WireMock AAS Registry.
 */
class RegistrySynchronizationAutoConfigurationTest {

    static WireMockServer wireMock;

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(RegistrySynchronizationAutoConfiguration.class))
            .withPropertyValues("aas.server.registry.retry-delay=100ms");

    @Configuration(proxyBeanMethods = false)
    static class Synchronizers {
        @Bean
        AasEndpoint endpoint() {
            return TestEndpoints.local();
        }

        @Bean
        RegistrySynchronizer synchronizer(AasEndpoint endpoint) {
            return RegistrySynchronizer.builder(endpoint).externalBaseUrl(URI.create("https://app.example"))
                    .aasRegistry(AasRegistryClient.builder(wireMock.baseUrl()).build()).build();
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
    void reset() {
        wireMock.resetAll();
        wireMock.stubFor(get(urlPathEqualTo(path(TestEndpoints.SHELL_B))).willReturn(aResponse().withStatus(404)));
        wireMock.stubFor(post(urlPathEqualTo("/shell-descriptors")).willReturn(aResponse().withStatus(201)
                .withHeader("Content-Type", "application/json").withBody("{}")));
        wireMock.stubFor(delete(urlPathEqualTo(path(TestEndpoints.SHELL_A))).willReturn(aResponse().withStatus(204)));
        wireMock.stubFor(delete(urlPathEqualTo(path(TestEndpoints.SHELL_B))).willReturn(aResponse().withStatus(204)));
    }

    private static String path(String shellId) {
        return "/shell-descriptors/" + IdEncoder.encode(shellId);
    }

    @Test
    void registersAtStartupRetriesFailuresAndUnregistersOnShutdown() {
        wireMock.stubFor(get(urlPathEqualTo(path(TestEndpoints.SHELL_A))).inScenario("flaky")
                .whenScenarioStateIs(Scenario.STARTED).willReturn(aResponse().withStatus(503))
                .willSetStateTo("up"));
        wireMock.stubFor(get(urlPathEqualTo(path(TestEndpoints.SHELL_A))).inScenario("flaky")
                .whenScenarioStateIs("up").willReturn(aResponse().withStatus(404)));
        runner.withUserConfiguration(Synchronizers.class)
                .withPropertyValues("aas.server.registry.unregister-on-shutdown=true")
                .run(context -> {
                    assertThat(context).hasSingleBean(RegistrySynchronizationLifecycle.class);
                    // first run: SHELL_A fails (503), SHELL_B is registered; the retry registers both
                    await().atMost(Duration.ofSeconds(10)).untilAsserted(() ->
                            wireMock.verify(3, postRequestedFor(urlPathEqualTo("/shell-descriptors"))));
                    assertThat(context.getBean(RegistrySynchronizer.class).registeredShellIds())
                            .containsExactlyInAnyOrder(TestEndpoints.SHELL_A, TestEndpoints.SHELL_B);
                });
        wireMock.verify(deleteRequestedFor(urlPathEqualTo(path(TestEndpoints.SHELL_A))));
        wireMock.verify(deleteRequestedFor(urlPathEqualTo(path(TestEndpoints.SHELL_B))));
    }

    @Test
    void keepsTheDescriptorsOnShutdownByDefaultAndCanBeSwitchedOff() {
        wireMock.stubFor(get(urlPathEqualTo(path(TestEndpoints.SHELL_A))).willReturn(aResponse().withStatus(404)));
        runner.withUserConfiguration(Synchronizers.class).run(context -> await().atMost(Duration.ofSeconds(10))
                .untilAsserted(() -> wireMock.verify(2, postRequestedFor(urlPathEqualTo("/shell-descriptors")))));
        wireMock.verify(0, deleteRequestedFor(urlPathEqualTo(path(TestEndpoints.SHELL_A))));

        runner.withUserConfiguration(Synchronizers.class).withPropertyValues("aas.server.registry.enabled=false")
                .run(context -> assertThat(context).doesNotHaveBean(RegistrySynchronizationLifecycle.class));
        runner.run(context -> assertThat(context).doesNotHaveBean(RegistrySynchronizationLifecycle.class));
    }

    @Test
    void updatesTheRegistryAfterWritesUnlessSwitchedOff() {
        wireMock.stubFor(get(urlPathEqualTo(path(TestEndpoints.SHELL_A))).willReturn(aResponse().withStatus(404)));
        runner.withUserConfiguration(Synchronizers.class).run(context -> {
            assertThat(context).hasSingleBean(AasChangeListener.class);
            var listener = context.getBean("registrySynchronizationChangeListener", AasChangeListener.class);
            assertThat(listener).isInstanceOf(RegistrySynchronizationChangeListener.class);
            var endpoint = context.getBean(AasEndpoint.class);
            listener.onChange(AasChangeEvent.builder(AasChangeEvent.Type.SHELL_UPDATED, endpoint,
                    RequestContext.of(endpoint.apiVersion())).shellId(TestEndpoints.SHELL_A).build());
            // two at startup, one after the change
            await().atMost(Duration.ofSeconds(10)).untilAsserted(() ->
                    wireMock.verify(3, postRequestedFor(urlPathEqualTo("/shell-descriptors"))));
        });

        runner.withUserConfiguration(Synchronizers.class)
                .withPropertyValues("aas.server.registry.sync-on-change=false")
                .run(context -> {
                    assertThat(context).hasSingleBean(RegistrySynchronizationLifecycle.class);
                    assertThat(context).doesNotHaveBean(AasChangeListener.class);
                    assertThat(context.getBean(RegistrySynchronizationProperties.class).isSyncOnChange()).isFalse();
                });
    }

    @Test
    void isListedAsAutoConfiguration() {
        assertThat(ImportCandidates.load(AutoConfiguration.class, getClass().getClassLoader()).getCandidates())
                .contains(RegistrySynchronizationAutoConfiguration.class.getName());
    }
}
