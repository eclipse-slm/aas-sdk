package org.eclipse.slm.aas.server.remote.internal;

import org.eclipse.slm.aas.clients.core.error.AasClientException;
import org.eclipse.slm.aas.core.error.Message;
import org.eclipse.slm.aas.server.core.error.AasServerException;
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
    @ValueSource(ints = {405, 413, 500, 502, 503})
    void turnsOtherStatusesIntoRemoteAccessFailures(int status) {
        var mapped = RemoteErrors.map("submodel 'urn:x'", remote(status));
        assertThat(mapped).isInstanceOf(RemoteAccessException.class).hasMessageContaining("remote.internal")
                .cause().isInstanceOf(AasClientException.class);
    }

    @Test
    void turnsTransportErrorsIntoRemoteAccessFailures() {
        var mapped = RemoteErrors.map("the AAS registry", new IllegalStateException("Connection refused"));
        assertThat(mapped).isInstanceOf(RemoteAccessException.class)
                .hasMessage("Access to the AAS registry failed: java.lang.IllegalStateException: Connection refused");
        assertThat(RemoteErrors.isNotFound(remote(404))).isTrue();
        assertThat(RemoteErrors.isNotFound(remote(403))).isFalse();
        assertThat(RemoteErrors.isNotFound(new IllegalStateException())).isFalse();
    }
}
