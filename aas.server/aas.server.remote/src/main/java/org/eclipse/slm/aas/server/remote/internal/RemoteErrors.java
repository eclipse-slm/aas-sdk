package org.eclipse.slm.aas.server.remote.internal;

import org.eclipse.slm.aas.clients.core.error.AasClientException;
import org.eclipse.slm.aas.core.error.Message;
import org.eclipse.slm.aas.server.core.error.BadRequestException;
import org.eclipse.slm.aas.server.core.error.ConflictException;
import org.eclipse.slm.aas.server.core.error.ForbiddenException;
import org.eclipse.slm.aas.server.core.error.NotFoundException;
import org.eclipse.slm.aas.server.core.error.NotImplementedException;
import org.eclipse.slm.aas.server.core.error.UnauthorizedException;
import org.eclipse.slm.aas.server.remote.RemoteAccessException;

import java.util.Objects;
import java.util.stream.Collectors;

/**
 * Maps failures of the SDK clients to the exceptions the server answers with. A remote 400, 401, 403, 404, 409 and
 * 501 become the server exception of the same status, with the remote message texts but without the remote URL;
 * anything else (other statuses, transport errors such as {@code feign.RetryableException}) becomes a
 * {@link RemoteAccessException} (500, logged with the URL).
 *
 * <p>Internal: not API.
 */
public final class RemoteErrors {

    private RemoteErrors() {
    }

    /**
     * @param what    what was accessed, for the messages, e.g. {@code submodel 'urn:x'}
     * @param failure the exception of the client
     * @return the exception to throw
     */
    public static RuntimeException map(String what, RuntimeException failure) {
        Objects.requireNonNull(failure, "failure");
        if (!(failure instanceof AasClientException remote)) {
            return new RemoteAccessException("Access to " + what + " failed: " + failure, failure);
        }
        var message = "The server of " + what + " answered " + remote.getStatus() + texts(remote);
        return switch (remote.getStatus()) {
            case 400 -> new BadRequestException(message, remote);
            case 401 -> new UnauthorizedException(message, remote);
            case 403 -> new ForbiddenException(message, remote);
            case 404 -> new NotFoundException(message, remote);
            case 409 -> new ConflictException(message, remote);
            case 501 -> new NotImplementedException(message, remote);
            default -> new RemoteAccessException("Access to " + what + " failed: " + remote.getMessage(), remote);
        };
    }

    /** Whether {@code failure} is a 404 of the remote server. */
    public static boolean isNotFound(RuntimeException failure) {
        return failure instanceof AasClientException remote && remote.getStatus() == 404;
    }

    private static String texts(AasClientException remote) {
        var texts = remote.getMessages().stream().map(Message::text).filter(Objects::nonNull)
                .collect(Collectors.joining("; "));
        return texts.isEmpty() ? "" : ": " + texts;
    }
}
