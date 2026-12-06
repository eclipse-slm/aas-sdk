package org.eclipse.slm.aas.clients.core.auth;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;

/**
 * OAuth2 client-credentials flow. The token is cached until shortly before it expires: the refresh margin is
 * {@code min(30 s, expires_in / 2)}, so a short-lived token is still cached for half of its lifetime.
 *
 * <p>Note: the token request uses the JVM's default SSL settings. It is not affected by
 * {@code AasClientConfig#disableSslCertificateValidation}.
 */
public class OAuth2AuthRequestInterceptor extends AuthRequestInterceptor {

    public static final Duration DEFAULT_CONNECT_TIMEOUT = Duration.ofSeconds(10);
    public static final Duration DEFAULT_READ_TIMEOUT = Duration.ofSeconds(30);
    private static final long MAX_REFRESH_MARGIN_MILLIS = 30_000L;

    private final String tokenUrl;
    private final String clientId;
    private final String clientSecret;
    private final Duration connectTimeout;
    private final Duration readTimeout;
    private final ObjectMapper mapper = new ObjectMapper();

    private String accessToken;
    private long expiresAt;

    public OAuth2AuthRequestInterceptor(String tokenUrl, String clientId, String clientSecret) {
        this(tokenUrl, clientId, clientSecret, DEFAULT_CONNECT_TIMEOUT, DEFAULT_READ_TIMEOUT);
    }

    public OAuth2AuthRequestInterceptor(String tokenUrl, String clientId, String clientSecret,
                                        Duration connectTimeout, Duration readTimeout) {
        this.tokenUrl = tokenUrl;
        this.clientId = clientId;
        this.clientSecret = clientSecret;
        this.connectTimeout = connectTimeout;
        this.readTimeout = readTimeout;
    }

    @Override
    public synchronized String getAuthorizationHeaderValue() {
        try {
            if (accessToken == null || System.currentTimeMillis() >= expiresAt) {
                fetchToken();
            }
            return "Bearer " + accessToken;
        } catch (IOException | RuntimeException e) {
            throw new IllegalStateException("Failed to get OAuth2 token from '" + tokenUrl + "': " + e.getMessage(), e);
        }
    }

    public synchronized String fetchToken() throws IOException {
        var connection = (HttpURLConnection) URI.create(tokenUrl).toURL().openConnection();
        try {
            connection.setConnectTimeout((int) connectTimeout.toMillis());
            connection.setReadTimeout((int) readTimeout.toMillis());
            connection.setRequestMethod("POST");
            connection.setDoOutput(true);
            connection.setRequestProperty("Content-Type", "application/x-www-form-urlencoded");
            var credentials = URLEncoder.encode(clientId, StandardCharsets.UTF_8) + ":"
                    + URLEncoder.encode(clientSecret, StandardCharsets.UTF_8);
            var basicAuth = Base64.getEncoder().encodeToString(credentials.getBytes(StandardCharsets.UTF_8));
            connection.setRequestProperty("Authorization", "Basic " + basicAuth);
            try (OutputStream os = connection.getOutputStream()) {
                os.write("grant_type=client_credentials".getBytes(StandardCharsets.UTF_8));
            }
            var status = connection.getResponseCode();
            var ok = status >= 200 && status < 300;
            JsonNode json = null;
            try (InputStream stream = ok ? connection.getInputStream() : connection.getErrorStream()) {
                if (stream != null) {
                    try {
                        json = mapper.readTree(stream);
                    } catch (JacksonException e) {
                        if (ok) {
                            throw new IOException("Token response is not valid JSON: " + e.getOriginalMessage(), e);
                        }
                    }
                }
            }
            if (!ok) {
                throw new IOException("Token endpoint returned HTTP " + status + (json != null ? ": " + json : ""));
            }
            if (json == null || !json.hasNonNull("access_token")) {
                throw new IOException("Token response contains no access_token: " + json);
            }
            accessToken = json.get("access_token").asString();
            var expiresInMillis = (json.has("expires_in") ? json.get("expires_in").asLong() : 3600L) * 1000L;
            var margin = Math.min(MAX_REFRESH_MARGIN_MILLIS, expiresInMillis / 2);
            expiresAt = System.currentTimeMillis() + expiresInMillis - margin;
            return accessToken;
        } finally {
            connection.disconnect();
        }
    }
}
