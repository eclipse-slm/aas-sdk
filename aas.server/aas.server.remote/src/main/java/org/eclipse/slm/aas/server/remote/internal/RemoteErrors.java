package org.eclipse.slm.aas.server.remote.internal;

import org.eclipse.slm.aas.clients.core.error.AasClientException;
import org.eclipse.slm.aas.clients.core.error.RedirectException;
import org.eclipse.slm.aas.clients.core.error.ResponseTooLargeException;
import org.eclipse.slm.aas.core.error.Message;
import org.eclipse.slm.aas.server.core.error.BadGatewayException;
import org.eclipse.slm.aas.server.core.error.BadRequestException;
import org.eclipse.slm.aas.server.core.error.ConflictException;
import org.eclipse.slm.aas.server.core.error.ForbiddenException;
import org.eclipse.slm.aas.server.core.error.NotFoundException;
import org.eclipse.slm.aas.server.core.error.NotImplementedException;
import org.eclipse.slm.aas.server.core.error.UnauthorizedException;
import org.eclipse.slm.aas.server.remote.RemoteAccessException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Maps failures of the SDK clients to the exceptions the server answers with. A remote 400, 403, 404, 409 and 501
 * become the server exception of the same status, with the remote message texts but without the remote URL. A remote
 * 401 depends on the credentials that were meant for the call ({@link Credentials}): the caller's token, sent, 403
 * (the caller is authenticated here, the remote server refuses the token); fixed credentials of this server, sent,
 * 502 (a configuration problem of this server, logged); credentials withheld from the host (not trusted with them, or
 * plain http), 502 (the caller cannot cure it by authenticating; logged); none, 401 (the caller may authenticate). A
 * redirect (3xx; the provider's clients follow none, so that a redirect cannot lead to a host that is not allowed) is
 * a 502 whose message does not name the target ({@code Location} is logged at DEBUG only). A body larger than the
 * provider accepts is a 502 (logged). A remote 5xx (except 501) and a transport error (unreachable, timeout, e.g.
 * {@code feign.RetryableException}) are a 502 (a {@link BadGatewayException}, logged at WARN with the URL). Anything
 * else (405, 413, other failures) becomes a {@link RemoteAccessException} (500, logged with the URL).
 *
 * <p>Internal: not API.
 */
public final class RemoteErrors {

    private static final Logger LOG = LoggerFactory.getLogger(RemoteErrors.class);

    /** 4xx statuses of a registry that a retry may cure; the other 4xx are permanent rejections. */
    private static final Set<Integer> RETRYABLE_4XX = Set.of(401, 403, 404, 408, 409, 423, 425, 429);

    /** Which credentials were meant for a remote call. */
    public enum Credentials {
        /** The caller's bearer token, forwarded. */
        CALLER,
        /** Fixed credentials of this server ({@code serviceAuth} or {@code anonymousAuth}), sent. */
        SERVICE,
        /**
         * The caller's token or fixed credentials applied, but were not sent: the host is not trusted with
         * credentials, or the call is plain http.
         */
        WITHHELD,
        /** None: the caller had no token and no fixed credentials apply. */
        NONE
    }

    private RemoteErrors() {
    }

    /** {@link #map(String, RuntimeException, Credentials)} for a call without credentials. */
    public static RuntimeException map(String what, RuntimeException failure) {
        return map(what, failure, Credentials.NONE);
    }

    /**
     * @param what        what was accessed, for the messages, e.g. {@code submodel 'urn:x'}
     * @param failure     the exception of the client
     * @param credentials the credentials meant for the call
     * @return the exception to throw
     */
    public static RuntimeException map(String what, RuntimeException failure, Credentials credentials) {
        Objects.requireNonNull(failure, "failure");
        if (failure instanceof org.eclipse.slm.aas.server.core.error.AasServerException own) {
            return own; // raised by this server (e.g. 503 when too many remote reads run), not by the remote one
        }
        var tooLarge = tooLarge(failure);
        if (tooLarge.isPresent()) {
            LOG.warn("The server of {} sent a body larger than accepted: {}", what, tooLarge.get().getMessage());
            return new BadGatewayException("The server of " + what + " sent more than "
                    + tooLarge.get().maxBytes() + " bytes, more than this server accepts", failure);
        }
        if (failure instanceof RedirectException redirect) {
            LOG.warn("The server of {} answered {} (a redirect), which is not followed", what, redirect.getStatus());
            LOG.debug("The redirect of the server of {} pointed at {}", what,
                    redirect.getLocation().orElse("<no Location>"));
            return new BadGatewayException("The server of " + what + " answered with a redirect ("
                    + redirect.getStatus() + "), which this server does not follow", failure);
        }
        if (!(failure instanceof AasClientException remote)) {
            if (isTransportError(failure)) {
                LOG.warn("The server of {} is not reachable: {}", what, failure.toString());
                return new BadGatewayException("The server of " + what + " is not reachable or did not answer in time",
                        failure);
            }
            return new RemoteAccessException("Access to " + what + " failed: " + failure, failure);
        }
        var message = "The server of " + what + " answered " + remote.getStatus() + texts(remote);
        return switch (remote.getStatus()) {
            case 400 -> new BadRequestException(message, remote);
            case 401 -> switch (credentials) {
                case CALLER -> new ForbiddenException("The server of " + what + " refused the caller's credentials"
                        + texts(remote), remote);
                case SERVICE -> {
                    LOG.warn("The server of {} refused the credentials of this server: {}", what,
                            remote.getMessage());
                    yield new BadGatewayException("The server of " + what
                            + " refused the credentials of this server", remote);
                }
                case WITHHELD -> {
                    LOG.warn("The server of {} requires credentials, which are not sent to it (not a trusted host"
                            + " over https)", what);
                    yield new BadGatewayException("The server of " + what + " requires credentials, which this"
                            + " server does not send to it", remote);
                }
                case NONE -> new UnauthorizedException(message, remote);
            };
            case 403 -> new ForbiddenException(message, remote);
            case 404 -> new NotFoundException(message, remote);
            case 409 -> new ConflictException(message, remote);
            case 501 -> new NotImplementedException(message, remote);
            default -> remote.getStatus() >= 500 ? unavailable(what, remote) : new RemoteAccessException("Access to " + what + " failed: " + remote.getMessage(), remote);
        };
    }

    /** A remote 5xx: the remote server is down or overloaded; a 502 for the caller, logged at WARN with the URL. */
    private static BadGatewayException unavailable(String what, AasClientException remote) {
        LOG.warn("The server of {} failed: {}", what, remote.getMessage());
        return new BadGatewayException("The server of " + what + " answered " + remote.getStatus(), remote);
    }

    /** Whether {@code failure} or a cause is an I/O error (connection refused, timeout, ...), also feign's wrapper. */
    private static boolean isTransportError(Throwable failure) {
        for (var t = failure; t != null; t = t.getCause() == t ? null : t.getCause()) {
            if (t instanceof java.io.IOException || t.getClass().getName().equals("feign.RetryableException")) {
                return true;
            }
        }
        return false;
    }

    /** Whether {@code failure} is a 404 of the remote server. */
    public static boolean isNotFound(RuntimeException failure) {
        return failure instanceof AasClientException remote && remote.getStatus() == 404;
    }

    /**
     * Whether {@code failure} (or a cause) is a 4xx answer that a retry will not cure, e.g. 400 for a descriptor the
     * registry does not accept; not 401, 403, 404, 408, 409, 423, 425 and 429.
     */
    public static boolean isPermanent(Throwable failure) {
        for (var t = failure; t != null; t = t.getCause() == t ? null : t.getCause()) {
            if (t instanceof AasClientException remote) {
                var status = remote.getStatus();
                return status >= 400 && status < 500 && !RETRYABLE_4XX.contains(status);
            }
        }
        return false;
    }

    private static Optional<ResponseTooLargeException> tooLarge(Throwable failure) {
        for (var t = failure; t != null; t = t.getCause() == t ? null : t.getCause()) {
            if (t instanceof ResponseTooLargeException e) {
                return Optional.of(e);
            }
        }
        return Optional.empty();
    }

    private static String texts(AasClientException remote) {
        var texts = remote.getMessages().stream().map(Message::text).filter(Objects::nonNull)
                .collect(Collectors.joining("; "));
        return texts.isEmpty() ? "" : ": " + texts;
    }
}
