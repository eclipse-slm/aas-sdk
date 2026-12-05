package org.eclipse.slm.aas.server.core.internal.handler;

import org.eclipse.slm.aas.server.core.provider.IdShortPath;
import org.eclipse.slm.aas.server.core.provider.RequestContext;

import java.nio.charset.StandardCharsets;

/**
 * The URLs of {@code Location} headers, built from the external base URL of the request and its raw path, so that
 * they keep the scope of the request (top level, {@code /shells/{aasId}/…} or {@code /aas/…}) and the base-path
 * variables.
 *
 * <p><b>Internal:</b> used by the server core; not part of the public API and may change without notice.
 */
public final class Locations {

    private Locations() {
    }

    /** The URL of the request itself, e.g. for a {@code PUT} that created the resource. */
    public static String requestUrl(RequestContext ctx, String rawPath) {
        var base = ctx.externalBaseUrl().toString();
        while (base.endsWith("/")) {
            base = base.substring(0, base.length() - 1);
        }
        return base + rawPath;
    }

    /**
     * The URL of the element at {@code path}, for a {@code POST …/submodel-elements} ({@code underParent == false})
     * or {@code POST …/submodel-elements/{idShortPath}} ({@code underParent == true}) request: the request's path up
     * to {@code /submodel-elements}, followed by the encoded path. The request path is cut by segments from its end,
     * never by searching for {@code /submodel-elements}, which may also be an idShort or part of the base path.
     */
    public static String elementUrl(RequestContext ctx, String rawPath, boolean underParent, IdShortPath path) {
        var elements = underParent ? dropSegments(rawPath, 1) : rawPath;
        return requestUrl(ctx, elements) + "/" + encode(path.toString());
    }

    /** {@code …/{idShortPath}/invoke-async} or {@code …/invoke-async/$value} → {@code …/operation-status/{handleId}}. */
    public static String operationStatusUrl(RequestContext ctx, String rawPath, boolean value, String handleId) {
        return requestUrl(ctx, dropSegments(rawPath, value ? 2 : 1)) + "/operation-status/" + handleId;
    }

    /**
     * {@code …/{idShortPath}/operation-status/{handleId}} → {@code …/operation-results/{handleId}[/$value]}.
     */
    public static String operationResultUrl(RequestContext ctx, String rawPath, String handleId, boolean value) {
        return requestUrl(ctx, dropSegments(rawPath, 2)) + "/operation-results/" + handleId + (value ? "/$value" : "");
    }

    /** The raw path without its last {@code count} segments. */
    static String dropSegments(String rawPath, int count) {
        var end = rawPath.length();
        for (var i = 0; i < count; i++) {
            end = rawPath.lastIndexOf('/', end - 1);
            if (end <= 0) {
                throw new IllegalArgumentException("The path '" + rawPath + "' has fewer than " + (count + 1)
                        + " segments");
            }
        }
        return rawPath.substring(0, end);
    }

    /** Percent-encodes everything but unreserved characters (RFC 3986), e.g. {@code Readings[2]} → {@code Readings%5B2%5D}. */
    static String encode(String segment) {
        var builder = new StringBuilder();
        for (var b : segment.getBytes(StandardCharsets.UTF_8)) {
            var c = (char) (b & 0xFF);
            if ((c >= 'A' && c <= 'Z') || (c >= 'a' && c <= 'z') || (c >= '0' && c <= '9') || c == '-' || c == '.'
                    || c == '_' || c == '~') {
                builder.append(c);
            } else {
                builder.append('%').append(String.format("%02X", b & 0xFF));
            }
        }
        return builder.toString();
    }
}
