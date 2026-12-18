package org.eclipse.slm.aas.server.remote.internal;

import org.eclipse.slm.aas.clients.core.error.AasClientException;
import org.eclipse.slm.aas.clients.core.error.RedirectException;
import org.eclipse.slm.aas.clients.core.error.ResponseTooLargeException;
import org.eclipse.slm.aas.core.error.Message;
import org.eclipse.slm.aas.server.core.error.AasServerException;
import org.eclipse.slm.aas.server.core.error.BadGatewayException;
import org.eclipse.slm.aas.server.remote.RemoteAccessException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class RemoteErrorsTest {

    private static AasClientException remote(int status) {
        var message = new Message(null, null, null, "Denied by policy", null);
        return new AasClientException(status, "GET", "http://remote.internal/submodels/eA", List.of(message), "");
    }

    @ParameterizedTest
    @ValueSource(ints = {400, 401, 403, 404, 409, 501})
    void passesOnTheStatusesTheServerKnowsWithoutTheRemoteUrl(int status) {
        var mapped = RemoteErrors.map("submodel 'urn:x'", remote(status));
        assertThat(mapped).isInstanceOf(AasServerException.class);
        assertThat(((AasServerException) mapped).status()).isEqualTo(status);
        assertThat(mapped.getMessage()).isEqualTo("The server of submodel 'urn:x' answered " + status
                + ": Denied by policy").doesNotContain("remote.internal");
    }

    @ParameterizedTest
    @ValueSource(ints = {405, 413})
    void turnsOtherStatusesIntoRemoteAccessFailures(int status) {
        var mapped = RemoteErrors.map("submodel 'urn:x'", remote(status));
        assertThat(mapped).isInstanceOf(RemoteAccessException.class).hasMessageContaining("remote.internal")
                .cause().isInstanceOf(AasClientException.class);
    }

    @Test
    void mapsA401AccordingToTheCredentialsMeantForTheCall() {
        assertThat(((AasServerException) RemoteErrors.map("submodel 'urn:x'", remote(401),
                RemoteErrors.Credentials.CALLER)).status()).isEqualTo(403);
        var service = RemoteErrors.map("submodel 'urn:x'", remote(401), RemoteErrors.Credentials.SERVICE);
        assertThat(((AasServerException) service).status()).isEqualTo(502);
        assertThat(service.getMessage()).doesNotContain("remote.internal");
        assertThat(((AasServerException) RemoteErrors.map("submodel 'urn:x'", remote(401),
                RemoteErrors.Credentials.NONE)).status()).isEqualTo(401);
        assertThat(((AasServerException) RemoteErrors.map("submodel 'urn:x'", remote(403),
                RemoteErrors.Credentials.SERVICE)).status()).isEqualTo(403);
        var withheld = RemoteErrors.map("submodel 'urn:x'", remote(401), RemoteErrors.Credentials.WITHHELD);
        assertThat(((AasServerException) withheld).status()).isEqualTo(502);
        assertThat(withheld.getMessage()).contains("does not send").doesNotContain("remote.internal");
    }

    @Test
    void turnsARedirectInto502WithoutItsTarget() {
        var redirect = new RedirectException(302, "GET", "http://remote.internal/submodels/eA", List.of(), "",
                "http://internal-admin.example/secret");
        var mapped = RemoteErrors.map("submodel 'urn:x'", redirect, RemoteErrors.Credentials.CALLER);
        assertThat(((AasServerException) mapped).status()).isEqualTo(502);
        assertThat(mapped.getMessage()).contains("redirect").doesNotContain("internal-admin")
                .doesNotContain("remote.internal");
    }

    @Test
    void turnsBodiesThatAreTooLargeInto502AndClassifiesPermanentFailures() {
        var request = feign.Request.create(feign.Request.HttpMethod.GET, "http://remote.internal/x", java.util.Map.of(),
                null, java.nio.charset.StandardCharsets.UTF_8, null);
        var tooLarge = new ResponseTooLargeException(200, 10, 20L, request);
        var mapped = RemoteErrors.map("submodel 'urn:x'", new RuntimeException("wrapped", tooLarge));
        assertThat(((AasServerException) mapped).status()).isEqualTo(502);
        assertThat(mapped.getMessage()).contains("10 bytes").doesNotContain("remote.internal");

        assertThat(RemoteErrors.isPermanent(new RemoteAccessException("x", remote(400)))).isTrue();
        assertThat(RemoteErrors.isPermanent(remote(422))).isTrue();
        assertThat(RemoteErrors.isPermanent(remote(429))).isFalse();
        assertThat(RemoteErrors.isPermanent(remote(401))).isFalse();
        assertThat(RemoteErrors.isPermanent(remote(500))).isFalse();
        assertThat(RemoteErrors.isPermanent(new IllegalStateException())).isFalse();
    }

    @ParameterizedTest
    @ValueSource(ints = {500, 502, 503, 504})
    void turnsRemoteServerErrorsIntoBadGateway(int status) {
        var mapped = RemoteErrors.map("submodel 'urn:x'", remote(status));
        assertThat(mapped).isInstanceOf(BadGatewayException.class).hasMessage("The server of submodel 'urn:x' answered "
                + status).cause().isInstanceOf(AasClientException.class);
        assertThat(((AasServerException) mapped).status()).isEqualTo(502);
    }

    @Test
    void turnsTransportErrorsIntoBadGatewayAndOtherFailuresIntoRemoteAccessFailures() {
        var mapped = RemoteErrors.map("the AAS registry", new IllegalStateException("x",
                new java.net.ConnectException("Connection refused")));
        assertThat(mapped).isInstanceOf(BadGatewayException.class)
                .hasMessage("The server of the AAS registry is not reachable or did not answer in time");
        assertThat(RemoteErrors.map("the AAS registry", new IllegalStateException("bug")))
                .isInstanceOf(RemoteAccessException.class)
                .hasMessage("Access to the AAS registry failed: java.lang.IllegalStateException: bug");
        assertThat(RemoteErrors.isNotFound(remote(404))).isTrue();
        assertThat(RemoteErrors.isNotFound(remote(403))).isFalse();
        assertThat(RemoteErrors.isNotFound(new IllegalStateException())).isFalse();
    }
}
