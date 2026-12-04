package org.eclipse.slm.aas.server.spring;

import jakarta.servlet.http.HttpServletRequest;
import org.eclipse.slm.aas.server.core.http.AasRequest;
import org.springframework.util.ClassUtils;
import org.springframework.web.servlet.function.ServerRequest;

import java.net.URI;
import java.security.Principal;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** Turns a Spring {@link ServerRequest} into the core's {@link AasRequest}. */
final class SpringAasRequests {

    private static final boolean OAUTH2_RESOURCE_SERVER_PRESENT = ClassUtils.isPresent(
            "org.springframework.security.oauth2.server.resource.authentication.AbstractOAuth2TokenAuthenticationToken",
            SpringAasRequests.class.getClassLoader());

    private SpringAasRequests() {
    }

    /** The raw path within the application: percent-encoded, without context path and query. */
    static String rawPath(ServerRequest request) {
        return request.requestPath().pathWithinApplication().value();
    }

    static AasRequest from(ServerRequest request) {
        var servlet = request.servletRequest();
        Map<String, List<String>> headers = new LinkedHashMap<>();
        for (var name : Collections.list(servlet.getHeaderNames())) {
            headers.put(name, Collections.list(servlet.getHeaders(name)));
        }
        var principal = request.principal();
        return AasRequest.builder().method(servlet.getMethod()).rawPath(rawPath(request))
                .rawQuery(servlet.getQueryString()).headers(headers).baseUrl(baseUrl(servlet))
                .principal(principal.orElse(null))
                .bearerToken(principal.flatMap(SpringAasRequests::bearerToken).orElse(null))
                .body(servlet::getInputStream).build();
    }

    /**
     * {@code scheme://host[:port]/contextPath} as the client sees it. Behind a proxy this is only right with
     * {@code server.forward-headers-strategy}; set {@code AasEndpoint.Builder.externalBaseUrl} otherwise.
     */
    static URI baseUrl(HttpServletRequest servlet) {
        var scheme = servlet.getScheme();
        var port = servlet.getServerPort();
        var defaultPort = ("http".equals(scheme) && port == 80) || ("https".equals(scheme) && port == 443);
        var host = servlet.getServerName();
        if (host.contains(":") && !host.startsWith("[")) {
            host = "[" + host + "]";
        }
        return URI.create(scheme + "://" + host + (defaultPort || port < 0 ? "" : ":" + port)
                + servlet.getContextPath());
    }

    private static Optional<String> bearerToken(Principal principal) {
        return OAUTH2_RESOURCE_SERVER_PRESENT ? OAuth2Tokens.tokenValue(principal) : Optional.empty();
    }

    /** Only loaded when spring-security-oauth2-resource-server is on the classpath. */
    private static final class OAuth2Tokens {

        static Optional<String> tokenValue(Principal principal) {
            if (principal instanceof org.springframework.security.oauth2.server.resource.authentication
                    .AbstractOAuth2TokenAuthenticationToken<?> token) {
                return Optional.of(token.getToken().getTokenValue());
            }
            return Optional.empty();
        }
    }
}
