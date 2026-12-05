package org.eclipse.slm.aas.server.remote.internal;

import org.eclipse.slm.aas.core.id.IdEncoder;

import java.net.URI;
import java.util.Locale;
import java.util.Optional;

/**
 * URL comparison for self-detection and for the descriptors a server owns. URLs are compared normalised: scheme and
 * host in lower case, the default port (80 for {@code http}, 443 for {@code https}) left out, the raw path without
 * trailing slashes, no query and fragment. An endpoint's own URL forms below its service URL {@code S} are
 * {@code S/submodels/…}, {@code S/shells/…} and {@code S/aas[/…]}; nothing else below the same host or path counts
 * (so an endpoint at the host root does not claim the URLs of other services on the host).
 *
 * <p>Internal: not API.
 */
public final class Urls {

    private Urls() {
    }

    /** The normalised form of an absolute http(s) URL; empty if it is not one. */
    public static Optional<String> normalize(String url) {
        if (url == null || url.isBlank()) {
            return Optional.empty();
        }
        URI uri;
        try {
            uri = URI.create(url.trim());
        } catch (IllegalArgumentException e) {
            return Optional.empty();
        }
        var scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
        if (!(scheme.equals("http") || scheme.equals("https")) || uri.getHost() == null) {
            return Optional.empty();
        }
        var host = uri.getHost().toLowerCase(Locale.ROOT);
        if (host.endsWith(".")) {
            host = host.substring(0, host.length() - 1);
        }
        var port = uri.getPort() == defaultPort(scheme) ? -1 : uri.getPort();
        var path = uri.getRawPath() == null ? "" : uri.getRawPath().replaceAll("/+$", "");
        return Optional.of(scheme + "://" + host + (port < 0 ? "" : ":" + port) + path);
    }

    /** 80 for http, 443 for https, else -1. */
    public static int defaultPort(String scheme) {
        return switch (scheme.toLowerCase(Locale.ROOT)) {
            case "http" -> 80;
            case "https" -> 443;
            default -> -1;
        };
    }

    /** Whether {@code href} is one of the own URL forms below the service URL (see the class comment). */
    public static boolean isOwn(String href, String serviceUrl) {
        var h = normalize(href);
        var s = normalize(serviceUrl);
        if (h.isEmpty() || s.isEmpty()) {
            return false;
        }
        var service = s.get();
        var url = h.get();
        return url.startsWith(service + "/submodels/") || url.startsWith(service + "/shells/")
                || url.equals(service + "/aas") || url.startsWith(service + "/aas/");
    }

    /** Whether {@code href} is exactly a URL the endpoint at {@code serviceUrl} registers for the shell. */
    public static boolean isOwnShellUrl(String href, String serviceUrl, String shellId) {
        var h = normalize(href);
        var s = normalize(serviceUrl);
        return h.isPresent() && s.isPresent() && (h.get().equals(s.get() + "/shells/" + IdEncoder.encode(shellId))
                || h.get().equals(s.get() + "/aas"));
    }

    /** Whether {@code href} is exactly a URL the endpoint at {@code serviceUrl} registers for the submodel. */
    public static boolean isOwnSubmodelUrl(String href, String serviceUrl, String submodelId) {
        var h = normalize(href);
        var s = normalize(serviceUrl);
        if (h.isEmpty() || s.isEmpty()) {
            return false;
        }
        var url = h.get();
        var service = s.get();
        var tail = "/submodels/" + IdEncoder.encode(submodelId);
        if (url.equals(service + tail) || url.equals(service + "/aas" + tail)) {
            return true;
        }
        var shells = service + "/shells/";
        return url.startsWith(shells) && url.endsWith(tail)
                && url.substring(shells.length(), url.length() - tail.length()).matches("[^/]+");
    }
}
