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

    private static final String ELEMENTS = "/submodel-elements";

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
     * The URL of the element at {@code path}, for a {@code POST …/submodel-elements[/{idShortPath}]} request: the
     * request's path up to {@code /submodel-elements}, followed by the encoded path.
     */
    public static String elementUrl(RequestContext ctx, String rawPath, IdShortPath path) {
        var end = rawPath.lastIndexOf(ELEMENTS);
        return requestUrl(ctx, rawPath.substring(0, end + ELEMENTS.length())) + "/" + encode(path.toString());
    }

    /** {@code invoke-async[/$value]} → {@code operation-status/{handleId}}. */
    public static String operationStatusUrl(RequestContext ctx, String rawPath, String handleId) {
        return operationUrl(ctx, rawPath, "/operation-status/" + handleId);
    }

    /** {@code operation-status/{handleId}} → {@code operation-results/{handleId}[/$value]}. */
    public static String operationResultUrl(RequestContext ctx, String rawPath, String handleId, boolean value) {
        return operationUrl(ctx, rawPath, "/operation-results/" + handleId + (value ? "/$value" : ""));
    }

    private static String operationUrl(RequestContext ctx, String rawPath, String suffix) {
        var elements = rawPath.lastIndexOf(ELEMENTS);
        var elementEnd = rawPath.indexOf('/', elements + ELEMENTS.length() + 1);
        return requestUrl(ctx, rawPath.substring(0, elementEnd)) + suffix;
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
