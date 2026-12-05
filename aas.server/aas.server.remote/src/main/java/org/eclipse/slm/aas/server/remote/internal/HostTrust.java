package org.eclipse.slm.aas.server.remote.internal;

import java.net.URI;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

/**
 * Host patterns: {@code host}, {@code host:port} or {@code *.domain[:port]} (any subdomain of {@code domain}, not
 * {@code domain} itself); IPv6 literals in brackets ({@code [::1]:8443}). Names are compared in lower case without a
 * trailing dot; a pattern without port matches every port, one with a port only that port (a URL without port has
 * the default port of its scheme).
 *
 * <p>Internal: not API.
 */
public final class HostTrust {

    private record Pattern(String host, boolean wildcard, int port) {
    }

    private final List<Pattern> patterns;

    private HostTrust(List<Pattern> patterns) {
        this.patterns = patterns;
    }

    /**
     * @throws IllegalArgumentException if a pattern is blank or has a scheme, path, user info or an invalid port
     */
    public static HostTrust of(List<String> patterns) {
        return new HostTrust(patterns.stream().map(HostTrust::parse).toList());
    }

    public boolean isEmpty() {
        return patterns.isEmpty();
    }

    /** Whether the host and port of {@code uri} match a pattern. */
    public boolean matches(URI uri) {
        if (uri == null || uri.getHost() == null || uri.getScheme() == null) {
            return false;
        }
        var host = normalizeHost(uri.getHost());
        var port = uri.getPort() >= 0 ? uri.getPort() : Urls.defaultPort(uri.getScheme());
        for (var pattern : patterns) {
            var hostMatches = pattern.wildcard() ? host.endsWith("." + pattern.host()) : host.equals(pattern.host());
            if (hostMatches && (pattern.port() < 0 || pattern.port() == port)) {
                return true;
            }
        }
        return false;
    }

    private static Pattern parse(String text) {
        Objects.requireNonNull(text, "trusted host");
        var value = text.trim().toLowerCase(Locale.ROOT);
        if (value.isEmpty() || value.contains("/") || value.contains("@") || value.contains("?")) {
            throw new IllegalArgumentException("Not a host or host:port: '" + text + "'");
        }
        var wildcard = value.startsWith("*.");
        if (wildcard) {
            value = value.substring(2);
        }
        String host;
        var port = -1;
        if (value.startsWith("[")) {
            var end = value.indexOf(']');
            if (end < 0) {
                throw new IllegalArgumentException("Not a host or host:port: '" + text + "'");
            }
            host = value.substring(0, end + 1);
            var rest = value.substring(end + 1);
            if (!rest.isEmpty()) {
                port = port(rest.startsWith(":") ? rest.substring(1) : "x", text);
            }
        } else {
            var colon = value.lastIndexOf(':');
            if (colon >= 0 && value.indexOf(':') != colon) {
                throw new IllegalArgumentException("IPv6 hosts must be written in brackets: '" + text + "'");
            }
            host = colon < 0 ? value : value.substring(0, colon);
            if (colon >= 0) {
                port = port(value.substring(colon + 1), text);
            }
        }
        host = normalizeHost(host);
        if (host.isEmpty() || host.contains("*") || (wildcard && host.startsWith("["))) {
            throw new IllegalArgumentException("Not a host or host:port: '" + text + "'");
        }
        return new Pattern(host, wildcard, port);
    }

    private static int port(String value, String text) {
        try {
            var port = Integer.parseInt(value);
            if (port < 1 || port > 65535) {
                throw new NumberFormatException();
            }
            return port;
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("Invalid port in '" + text + "'", e);
        }
    }

    private static String normalizeHost(String host) {
        var lower = host.toLowerCase(Locale.ROOT);
        return lower.endsWith(".") ? lower.substring(0, lower.length() - 1) : lower;
    }
}
