package org.eclipse.slm.aas.server.remote.internal;

import org.junit.jupiter.api.Test;

import java.net.URI;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class UrlsAndHostTrustTest {

    @Test
    void normalisesSchemeHostAndDefaultPorts() {
        assertThat(Urls.normalize("HTTPS://Host.Example:443/a/b/")).contains("https://host.example/a/b");
        assertThat(Urls.normalize("http://host.example.:8080/a")).contains("http://host.example:8080/a");
        assertThat(Urls.normalize("ftp://host/a")).isEmpty();
        assertThat(Urls.normalize("not a url")).isEmpty();
    }

    @Test
    void ownUrlFormsAreOnlyTheEndpointsResourcesBelowItsServiceUrl() {
        var root = "https://host";
        assertThat(Urls.isOwn("https://host/submodels/eA", root)).isTrue();
        assertThat(Urls.isOwn("https://HOST:443/shells/eA/submodels/eA", root)).isTrue();
        assertThat(Urls.isOwn("https://host/aas", root)).isTrue();
        assertThat(Urls.isOwn("https://host/aas/submodels/eA", root)).isTrue();
        assertThat(Urls.isOwn("https://host/other-service/submodels/eA", root)).isFalse();
        assertThat(Urls.isOwn("https://host/aasx/x", root)).isFalse();
        assertThat(Urls.isOwn("http://host/submodels/eA", root)).isFalse();

        assertThat(Urls.isOwnShellUrl("https://host/api/shells/dXJuOmE", "https://host/api", "urn:a")).isTrue();
        assertThat(Urls.isOwnShellUrl("https://host/api/shells/dXJuOmI", "https://host/api", "urn:a")).isFalse();
        assertThat(Urls.isOwnSubmodelUrl("https://host/api/shells/x/submodels/dXJuOmE", "https://host/api",
                "urn:a")).isTrue();
        assertThat(Urls.isOwnSubmodelUrl("https://host/api/shells/x/y/submodels/dXJuOmE", "https://host/api",
                "urn:a")).isFalse();
    }

    @Test
    void matchesHostsPortsAndSubdomains() {
        var trust = HostTrust.of(List.of("Registry.Example", "*.factory.example:8443", "[::1]:9000"));
        assertThat(trust.matches(URI.create("https://registry.example/x"))).isTrue();
        assertThat(trust.matches(URI.create("http://registry.example:1234/x"))).isTrue();
        assertThat(trust.matches(URI.create("https://a.factory.example:8443/x"))).isTrue();
        assertThat(trust.matches(URI.create("https://a.b.factory.example:8443/x"))).isTrue();
        assertThat(trust.matches(URI.create("https://factory.example:8443/x"))).isFalse();
        assertThat(trust.matches(URI.create("https://a.factory.example/x"))).isFalse();
        assertThat(trust.matches(URI.create("https://evilfactory.example:8443/x"))).isFalse();
        assertThat(trust.matches(URI.create("http://[::1]:9000/x"))).isTrue();
        assertThat(trust.matches(URI.create("https://registry.example.evil/x"))).isFalse();
        assertThat(HostTrust.of(List.of("h:443")).matches(URI.create("https://h/x"))).isTrue();
    }
}
