package org.eclipse.slm.aas.clients.core.spring;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.cloud.client.DefaultServiceInstance;
import org.springframework.cloud.client.ServiceInstance;
import org.springframework.cloud.client.discovery.DiscoveryClient;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class ServiceUrlResolverTest {

    @Test
    void prefersDiscoveredInstanceIncludingPathMetadata() {
        var discovery = mock(DiscoveryClient.class);
        when(discovery.getInstances("submodel-registry")).thenReturn(List.<ServiceInstance>of(
                new DefaultServiceInstance("i1", "submodel-registry", "reg-host", 8083, false, Map.of("path", "/api/v3.0"))));

        assertThat(ServiceUrlResolver.resolve("http://configured", discovery, "submodel-registry"))
                .isEqualTo("http://reg-host:8083/api/v3.0");
    }

    @Test
    void fallsBackToConfiguredUrl() {
        var discovery = mock(DiscoveryClient.class);
        when(discovery.getInstances("submodel-registry")).thenReturn(List.of());

        assertThat(ServiceUrlResolver.resolve("http://configured", discovery, "submodel-registry"))
                .isEqualTo("http://configured");
        assertThat(ServiceUrlResolver.resolve("http://configured", null, "submodel-registry"))
                .isEqualTo("http://configured");
    }

    @Test
    void logsFallbackToConfiguredUrlOnlyAtDebug() {
        var discovery = mock(DiscoveryClient.class);
        when(discovery.getInstances("submodel-registry")).thenReturn(List.of());
        var logger = (Logger) LoggerFactory.getLogger(ServiceUrlResolver.class);
        var appender = new ListAppender<ILoggingEvent>();
        appender.start();
        var previousLevel = logger.getLevel();
        logger.setLevel(Level.DEBUG);
        logger.addAppender(appender);
        try {
            ServiceUrlResolver.resolve("http://configured", discovery, "submodel-registry");
        } finally {
            logger.detachAppender(appender);
            logger.setLevel(previousLevel);
        }

        assertThat(appender.list)
                .filteredOn(e -> e.getFormattedMessage().contains("using configured URL"))
                .singleElement()
                .satisfies(e -> assertThat(e.getLevel()).isEqualTo(Level.DEBUG));
    }

    @Test
    void failsWithoutAnyUrl() {
        assertThatThrownBy(() -> ServiceUrlResolver.resolve("", null, "submodel-registry"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("submodel-registry");
    }

    private static DiscoveryClient discoveryWith(Map<String, String> metadata, boolean secure) {
        var discovery = mock(DiscoveryClient.class);
        when(discovery.getInstances("svc")).thenReturn(List.<ServiceInstance>of(
                new DefaultServiceInstance("i1", "svc", "host", 8080, secure, metadata)));
        return discovery;
    }

    @Test
    void addsLeadingSlashAndTrimsPath() {
        assertThat(ServiceUrlResolver.resolve(null, discoveryWith(Map.of("path", " api/v3.0 "), false), "svc"))
                .isEqualTo("http://host:8080/api/v3.0");
    }

    @Test
    void missingOrNullOrBlankPathGivesNoSuffix() {
        assertThat(ServiceUrlResolver.resolve(null, discoveryWith(Map.of(), false), "svc"))
                .isEqualTo("http://host:8080");
        var withNull = new java.util.HashMap<String, String>();
        withNull.put("path", null);
        assertThat(ServiceUrlResolver.resolve(null, discoveryWith(withNull, false), "svc"))
                .isEqualTo("http://host:8080");
        assertThat(ServiceUrlResolver.resolve(null, discoveryWith(Map.of("path", "  "), false), "svc"))
                .isEqualTo("http://host:8080");
        assertThat(ServiceUrlResolver.resolve(null, discoveryWith(null, false), "svc"))
                .isEqualTo("http://host:8080");
    }

    @Test
    void secureInstanceUsesHttps() {
        assertThat(ServiceUrlResolver.resolve(null, discoveryWith(Map.of(), true), "svc"))
                .isEqualTo("https://host:8080");
    }

    @Test
    void usesFirstOfMultipleInstances() {
        var discovery = mock(DiscoveryClient.class);
        when(discovery.getInstances("svc")).thenReturn(List.<ServiceInstance>of(
                new DefaultServiceInstance("i1", "svc", "first", 1, false),
                new DefaultServiceInstance("i2", "svc", "second", 2, false)));
        assertThat(ServiceUrlResolver.resolve(null, discovery, "svc")).isEqualTo("http://first:1");
    }

    @Test
    void failsWithNullUrlAndNoInstances() {
        var discovery = mock(DiscoveryClient.class);
        when(discovery.getInstances("svc")).thenReturn(List.of());
        assertThatThrownBy(() -> ServiceUrlResolver.resolve(null, discovery, "svc"))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("svc");
        assertThatThrownBy(() -> ServiceUrlResolver.resolve("  ", discovery, "svc"))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("svc");
    }

    @Test
    void fallsBackToConfiguredUrlWhenDiscoveryFails() {
        var discovery = mock(DiscoveryClient.class);
        when(discovery.getInstances("svc")).thenThrow(new IllegalStateException("consul down"));
        assertThat(ServiceUrlResolver.resolve("http://configured", discovery, "svc")).isEqualTo("http://configured");
    }

    @Test
    void rethrowsDiscoveryFailureWithoutConfiguredUrl() {
        var discovery = mock(DiscoveryClient.class);
        when(discovery.getInstances("svc")).thenThrow(new IllegalStateException("consul down"));
        assertThatThrownBy(() -> ServiceUrlResolver.resolve(null, discovery, "svc"))
                .isInstanceOf(IllegalStateException.class).hasMessage("consul down");
    }
}
