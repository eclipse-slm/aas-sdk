package org.eclipse.slm.aas.server.spring;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;

import java.net.URI;

import static org.assertj.core.api.Assertions.assertThat;

class SpringAasRequestsTest {

    private static MockHttpServletRequest request(String scheme, String host, int port, String contextPath) {
        var request = new MockHttpServletRequest("GET", contextPath + "/submodels");
        request.setScheme(scheme);
        request.setServerName(host);
        request.setServerPort(port);
        request.setContextPath(contextPath);
        return request;
    }

    @Test
    void baseUrlOmitsDefaultPortsAndKeepsTheContextPath() {
        assertThat(SpringAasRequests.baseUrl(request("https", "slm.example.com", 443, "/ctx")))
                .isEqualTo(URI.create("https://slm.example.com/ctx"));
        assertThat(SpringAasRequests.baseUrl(request("http", "localhost", 80, "")))
                .isEqualTo(URI.create("http://localhost"));
        assertThat(SpringAasRequests.baseUrl(request("http", "localhost", 8080, "")))
                .isEqualTo(URI.create("http://localhost:8080"));
        assertThat(SpringAasRequests.baseUrl(request("https", "::1", 8443, "")))
                .isEqualTo(URI.create("https://[::1]:8443"));
    }
}
