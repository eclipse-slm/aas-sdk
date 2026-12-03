package org.eclipse.slm.aas.clients.core.auth;

import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.Base64;

/** OAuth2 client-credentials flow; caches the token until 30 s before it expires. */
public class OAuth2AuthRequestInterceptor extends AuthRequestInterceptor {

    private final String tokenUrl;
    private final String clientId;
    private final String clientSecret;
    private final ObjectMapper mapper = new ObjectMapper();

    private String accessToken;
    private long expiresAt;

    public OAuth2AuthRequestInterceptor(String tokenUrl, String clientId, String clientSecret) {
        this.tokenUrl = tokenUrl;
        this.clientId = clientId;
        this.clientSecret = clientSecret;
    }

    @Override
    public synchronized String getAuthorizationHeaderValue() {
        try {
            if (accessToken == null || System.currentTimeMillis() > expiresAt) {
                fetchToken();
            }
            return "Bearer " + accessToken;
        } catch (IOException e) {
            throw new IllegalStateException("Failed to get OAuth2 token from '" + tokenUrl + "': " + e.getMessage(), e);
        }
    }

    public synchronized String fetchToken() throws IOException {
        var connection = (HttpURLConnection) URI.create(tokenUrl).toURL().openConnection();
        connection.setRequestMethod("POST");
        connection.setDoOutput(true);
        connection.setRequestProperty("Content-Type", "application/x-www-form-urlencoded");
        var basicAuth = Base64.getEncoder()
                .encodeToString((clientId + ":" + clientSecret).getBytes(StandardCharsets.UTF_8));
        connection.setRequestProperty("Authorization", "Basic " + basicAuth);
        try (OutputStream os = connection.getOutputStream()) {
            os.write("grant_type=client_credentials".getBytes(StandardCharsets.UTF_8));
        }
        var status = connection.getResponseCode();
        var stream = (status >= 200 && status < 300) ? connection.getInputStream() : connection.getErrorStream();
        var json = mapper.readTree(stream);
        if (json == null || !json.has("access_token")) {
            throw new IOException("Token response contains no access_token: " + json);
        }
        accessToken = json.get("access_token").asText();
        var expiresIn = json.has("expires_in") ? json.get("expires_in").asInt() : 3600;
        expiresAt = System.currentTimeMillis() + (expiresIn - 30) * 1000L;
        return accessToken;
    }
}
