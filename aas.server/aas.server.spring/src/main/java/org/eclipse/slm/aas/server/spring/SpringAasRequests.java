package org.eclipse.slm.aas.server.spring;

import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import org.eclipse.slm.aas.server.core.error.BadRequestException;
import org.eclipse.slm.aas.server.core.error.PayloadTooLargeException;
import org.eclipse.slm.aas.server.core.http.AasRequest;
import org.eclipse.slm.aas.server.core.http.FormPart;
import org.springframework.util.ClassUtils;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.servlet.function.ServerRequest;

import java.io.IOException;
import java.net.URI;
import java.security.Principal;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * Turns a Spring {@link ServerRequest} into the core's {@link AasRequest}.
 *
 * <p>Bearer token precedence: the token of an OAuth2 token authentication (JWT or opaque, validated by Spring
 * Security) wins; if there is none, the {@code Authorization: Bearer} request header is used as it is, so that
 * applications behind a gateway can forward the caller's token. Whoever authenticates the caller must do so before
 * the request reaches the endpoint; the SDK only passes the token on.
 */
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

    /**
     * Builds the core request. {@code principal} is {@code ServerRequest.principal()}. {@code bearerToken} is the
     * token of an OAuth2 authentication if there is one (validated by Spring Security); otherwise, whether or not
     * there is another principal (for example behind a gateway), the {@code Authorization: Bearer} header. A token
     * from the header is not validated by the SDK and may not belong to the principal: it is for forwarding
     * downstream only and must not be used for authorisation decisions.
     */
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
                .bearerToken(principal.flatMap(SpringAasRequests::bearerToken)
                        .or(() -> bearerTokenHeader(headers)).orElse(null))
                .body(servlet::getInputStream).formPartsSupplier(() -> formParts(servlet)).build();
    }

    /**
     * The parts of a {@code multipart/form-data} request, read through the servlet API: Spring's multipart
     * resolver (and the servlet container) consume the body of such requests, so the raw stream is empty. Called
     * lazily by the core, only for attachment and thumbnail uploads, so other requests never parse the form.
     *
     * <ul>
     *   <li>Not {@code multipart/form-data}, or no multipart support ({@code spring.servlet.multipart.enabled=false},
     *   the container then refuses {@code getParts()} with an {@code IllegalStateException}): {@code null}, and the
     *   core parses the raw body itself.</li>
     *   <li>A part or the request exceeds the multipart limits: {@link PayloadTooLargeException} (413). Spring Boot's
     *   defaults are small: {@code spring.servlet.multipart.max-file-size} 1 MB and {@code max-request-size} 10 MB;
     *   raise them together with {@code AasEndpoint.Builder.maxRequestBodySize} for larger uploads. With Spring's
     *   eager multipart resolution (the default), the {@code DispatcherServlet} parses the form before routing, and a
     *   size failure is answered by Spring MVC itself (413 without an AAS {@code Result} body). For 413 answers with
     *   an AAS {@code Result} body, set {@code spring.servlet.multipart.resolve-lazily=true}. Only the size
     *   exceptions {@link #isSizeLimit} knows are 413 (Spring's and Tomcat's); on other containers (Jetty,
     *   Undertow, ...) a size failure with lazy resolution may be answered 400 instead.</li>
     *   <li>Any other failure to read the parts: {@link BadRequestException} (400) with the reason.</li>
     * </ul>
     */
    static List<FormPart> formParts(HttpServletRequest servlet) {
        var contentType = servlet.getContentType();
        if (contentType == null || !contentType.toLowerCase(Locale.ROOT).startsWith("multipart/form-data")) {
            return null;
        }
        try {
            var parts = new ArrayList<FormPart>();
            for (var part : servlet.getParts()) {
                parts.add(FormPart.of(part.getName(), part.getSubmittedFileName(), part.getContentType(),
                        part.getInputStream()));
            }
            return parts;
        } catch (IOException | ServletException | RuntimeException e) {
            if (isSizeLimit(e)) {
                throw new PayloadTooLargeException("The multipart/form-data body exceeds the upload limits of the"
                        + " server", e);
            }
            if (e instanceof IllegalStateException) {
                return null; // no multipart configuration: the core reads the raw body
            }
            throw new BadRequestException("The multipart/form-data body could not be read: " + e.getMessage(), e);
        }
    }

    /**
     * Whether a failure of {@code getParts()} is a size limit: Spring's {@link MaxUploadSizeExceededException}, or
     * a size exception of the container in the cause chain (Tomcat's {@code FileSizeLimitExceededException} and
     * {@code SizeLimitExceededException}, matched by class name so that no container is required).
     *
     * <p>Only these map to 413. Other containers (Jetty, Undertow, ...) report their limits with other exceptions
     * (often a plain {@code IllegalStateException} or {@code IOException}), which this method does not recognise:
     * with lazy multipart resolution such a request is answered 400 (or the raw body is parsed by the core) rather
     * than 413. Applications that want AAS-format 413 answers for multipart uploads should run on Tomcat with
     * {@code spring.servlet.multipart.resolve-lazily=true} (with eager resolution, Spring MVC answers the size
     * failure itself, before the AAS endpoint is reached).
     */
    static boolean isSizeLimit(Throwable failure) {
        for (var t = failure; t != null; t = t.getCause() == t ? null : t.getCause()) {
            if (t instanceof MaxUploadSizeExceededException) {
                return true;
            }
            var name = t.getClass().getSimpleName();
            if (name.endsWith("SizeLimitExceededException") || name.equals("SizeException")) {
                return true;
            }
        }
        return false;
    }

    /**
     * {@code scheme://host[:port]/contextPath} as the client sees it. Behind a proxy this is only right with Spring
     * Boot's {@code server.request.header.forwarded.strategy=framework} (formerly
     * {@code server.forward-headers-strategy}), which applies {@code X-Forwarded-Proto/Host/Port}, and
     * {@code server.request.header.forwarded.use-prefix=true}, which makes {@code X-Forwarded-Prefix} the context
     * path; set {@code AasEndpoint.Builder.externalBaseUrl} otherwise.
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

    /**
     * The token of an {@code Authorization: Bearer <token>} header (scheme case-insensitive), the fallback for
     * applications whose callers are authenticated by something other than Spring Security's OAuth2 resource
     * server, for example a gateway. The SDK does not validate this token; it only forwards it.
     */
    private static Optional<String> bearerTokenHeader(Map<String, List<String>> headers) {
        for (var entry : headers.entrySet()) {
            if (!entry.getKey().equalsIgnoreCase("Authorization")) {
                continue;
            }
            for (var value : entry.getValue()) {
                var trimmed = value.strip();
                if (trimmed.length() > 7 && trimmed.regionMatches(true, 0, "Bearer", 0, 6)
                        && Character.isWhitespace(trimmed.charAt(6))) {
                    var token = trimmed.substring(7).strip();
                    if (!token.isEmpty()) {
                        return Optional.of(token);
                    }
                }
            }
        }
        return Optional.empty();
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
