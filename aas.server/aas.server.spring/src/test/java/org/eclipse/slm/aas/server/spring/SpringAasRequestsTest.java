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

    private static org.eclipse.slm.aas.server.core.http.AasRequest from(MockHttpServletRequest request) {
        return SpringAasRequests.from(org.springframework.web.servlet.function.ServerRequest.create(request,
                java.util.List.<org.springframework.http.converter.HttpMessageConverter<?>>of()));
    }

    @Test
    void theBearerTokenFallsBackToTheAuthorizationHeader() {
        var request = request("http", "localhost", 8080, "");
        request.addHeader("Authorization", "Bearer abc.def");
        assertThat(from(request).bearerToken()).contains("abc.def");

        var lower = request("http", "localhost", 8080, "");
        lower.addHeader("Authorization", "bearer  tok ");
        assertThat(from(lower).bearerToken()).contains("tok");

        for (var other : new String[] {"Basic dXNlcjpwdw==", "Bearer", "Bearer ", "Token abc"}) {
            var unrelated = request("http", "localhost", 8080, "");
            unrelated.addHeader("Authorization", other);
            assertThat(from(unrelated).bearerToken()).as(other).isEmpty();
        }
        assertThat(from(request("http", "localhost", 8080, "")).bearerToken()).isEmpty();
    }

    @Test
    void anOAuth2TokenAuthenticationTakesPrecedenceOverTheHeader() {
        var request = request("http", "localhost", 8080, "");
        request.addHeader("Authorization", "Bearer from-header");
        var jwt = org.springframework.security.oauth2.jwt.Jwt.withTokenValue("from-authentication")
                .header("alg", "none").subject("alice").build();
        request.setUserPrincipal(new org.springframework.security.oauth2.server.resource.authentication
                .JwtAuthenticationToken(jwt));

        var aas = from(request);

        assertThat(aas.bearerToken()).contains("from-authentication");
        assertThat(aas.principal()).isPresent();
    }

    @Test
    void multipartRequestsHandTheirPartsToTheCore() {
        var request = request("http", "localhost", 8080, "");
        request.setMethod("PUT");
        request.setContentType("multipart/form-data; boundary=b");
        request.addPart(new org.springframework.mock.web.MockPart("fileName", "manual.pdf".getBytes()));
        var file = new org.springframework.mock.web.MockPart("file", "x.pdf", new byte[] {1, 2});
        file.getHeaders().setContentType(org.springframework.http.MediaType.APPLICATION_PDF);
        request.addPart(file);

        var parts = from(request).formParts().orElseThrow();
        assertThat(parts).extracting(org.eclipse.slm.aas.server.core.http.FormPart::name)
                .containsExactly("fileName", "file");
        assertThat(parts.get(1).fileName()).contains("x.pdf");
        assertThat(parts.get(1).contentType()).contains("application/pdf");
        assertThat(parts.get(1).content()).containsExactly(1, 2);
        assertThat(from(request("http", "localhost", 8080, "")).formParts()).isEmpty();
    }

    /** A multipart request whose parts the container refuses with {@code failure}. */
    private static MockHttpServletRequest failingMultipart(RuntimeException failure, java.util.concurrent.atomic
            .AtomicInteger calls) {
        var request = new MockHttpServletRequest("PUT", "/submodels") {
            @Override
            public java.util.Collection<jakarta.servlet.http.Part> getParts() {
                calls.incrementAndGet();
                throw failure;
            }
        };
        request.setContentType("multipart/form-data; boundary=b");
        return request;
    }

    @Test
    void formPartsAreReadLazilyAndSizeFailuresBecome413() {
        var calls = new java.util.concurrent.atomic.AtomicInteger();
        var tooLarge = from(failingMultipart(new org.springframework.web.multipart.MaxUploadSizeExceededException(5),
                calls));
        assertThat(calls).hasValue(0);
        org.assertj.core.api.Assertions.assertThatThrownBy(tooLarge::formParts)
                .isInstanceOf(org.eclipse.slm.aas.server.core.error.PayloadTooLargeException.class);
        assertThat(calls).hasValue(1);

        var tomcat = from(failingMultipart(new IllegalStateException(
                new org.apache.tomcat.util.http.fileupload.impl.FileSizeLimitExceededException("too big", 10, 5)),
                calls));
        org.assertj.core.api.Assertions.assertThatThrownBy(tomcat::formParts)
                .isInstanceOf(org.eclipse.slm.aas.server.core.error.PayloadTooLargeException.class);

        // no multipart configuration: the core parses the raw body
        assertThat(from(failingMultipart(new IllegalStateException("no multipart config"), calls)).formParts())
                .isEmpty();
    }
}
