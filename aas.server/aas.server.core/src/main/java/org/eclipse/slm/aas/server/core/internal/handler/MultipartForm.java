package org.eclipse.slm.aas.server.core.internal.handler;

import org.eclipse.slm.aas.server.core.error.BadRequestException;
import org.eclipse.slm.aas.server.core.http.FormPart;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * A small {@code multipart/form-data} parser (RFC 7578) for adapters that hand the raw body to the core: the
 * boundary comes from the {@code Content-Type}, each part's name, file name ({@code filename*=UTF-8''…} wins over
 * {@code filename}) and content type from its headers. The whole body is in memory, as for every upload of the SDK;
 * its size is bounded by the endpoint's {@code maxRequestBodySize}, which also bounds the simple byte search.
 *
 * <p><b>Internal:</b> used by the server core; not part of the public API and may change without notice.
 */
public final class MultipartForm {

    private MultipartForm() {
    }

    /**
     * @param contentType the request's {@code Content-Type}, e.g. {@code multipart/form-data; boundary=abc}
     * @throws BadRequestException if it is not {@code multipart/form-data} with a boundary, or the body is malformed
     */
    public static List<FormPart> parse(String contentType, byte[] body) {
        var boundary = boundary(contentType);
        var delimiter = ("--" + boundary).getBytes(StandardCharsets.ISO_8859_1);
        var parts = new ArrayList<FormPart>();
        var position = indexOf(body, delimiter, 0);
        if (position < 0) {
            throw malformed("no part");
        }
        while (true) {
            position += delimiter.length;
            if (startsWith(body, position, "--")) {
                return parts;
            }
            if (!startsWith(body, position, "\r\n")) {
                throw malformed("a boundary must be followed by CRLF");
            }
            position += 2;
            var headersEnd = indexOf(body, "\r\n\r\n".getBytes(StandardCharsets.ISO_8859_1), position);
            if (headersEnd < 0) {
                throw malformed("part without header end");
            }
            var headers = new String(body, position, headersEnd - position, StandardCharsets.UTF_8);
            var contentStart = headersEnd + 4;
            var next = indexOf(body, ("\r\n--" + boundary).getBytes(StandardCharsets.ISO_8859_1), contentStart);
            if (next < 0) {
                throw malformed("part without closing boundary");
            }
            parts.add(part(headers, new java.io.ByteArrayInputStream(body, contentStart, next - contentStart)));
            position = next + 2;
        }
    }

    private static FormPart part(String headers, java.io.InputStream content) {
        String name = null;
        String fileName = null;
        String fileNameStar = null;
        String partType = null;
        for (var line : headers.split("\r\n")) {
            var colon = line.indexOf(':');
            if (colon < 0) {
                continue;
            }
            var header = line.substring(0, colon).trim().toLowerCase(Locale.ROOT);
            var value = line.substring(colon + 1).trim();
            if (header.equals("content-type")) {
                partType = value;
            } else if (header.equals("content-disposition")) {
                for (var parameter : value.split(";")) {
                    var eq = parameter.indexOf('=');
                    if (eq < 0) {
                        continue;
                    }
                    var key = parameter.substring(0, eq).trim().toLowerCase(Locale.ROOT);
                    var raw = unquote(parameter.substring(eq + 1).trim());
                    switch (key) {
                        case "name" -> name = raw;
                        case "filename" -> fileName = raw;
                        case "filename*" -> fileNameStar = decodeExtended(raw);
                        default -> {
                        }
                    }
                }
            }
        }
        if (name == null) {
            throw malformed("a part without name");
        }
        return FormPart.of(name, fileNameStar != null ? fileNameStar : fileName, partType, content);
    }

    private static String boundary(String contentType) {
        if (contentType == null || !contentType.toLowerCase(Locale.ROOT).startsWith("multipart/form-data")) {
            throw new BadRequestException("The request body must be multipart/form-data, not "
                    + (contentType == null ? "missing" : "'" + contentType + "'"));
        }
        for (var parameter : contentType.split(";")) {
            var eq = parameter.indexOf('=');
            if (eq > 0 && parameter.substring(0, eq).trim().equalsIgnoreCase("boundary")) {
                var boundary = unquote(parameter.substring(eq + 1).trim());
                if (!boundary.isEmpty()) {
                    return boundary;
                }
            }
        }
        throw new BadRequestException("The multipart/form-data Content-Type has no boundary");
    }

    private static String unquote(String value) {
        return value.length() >= 2 && value.startsWith("\"") && value.endsWith("\"")
                ? value.substring(1, value.length() - 1) : value;
    }

    private static String decodeExtended(String value) {
        var quote = value.indexOf("''");
        if (quote < 0 || !value.substring(0, quote).equalsIgnoreCase("UTF-8")) {
            return null;
        }
        try {
            return URLDecoder.decode(value.substring(quote + 2).replace("+", "%2B"), StandardCharsets.UTF_8);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private static boolean startsWith(byte[] body, int position, String text) {
        var bytes = text.getBytes(StandardCharsets.ISO_8859_1);
        if (position + bytes.length > body.length) {
            return false;
        }
        for (var i = 0; i < bytes.length; i++) {
            if (body[position + i] != bytes[i]) {
                return false;
            }
        }
        return true;
    }

    private static int indexOf(byte[] body, byte[] pattern, int from) {
        outer:
        for (var i = from; i <= body.length - pattern.length; i++) {
            for (var j = 0; j < pattern.length; j++) {
                if (body[i + j] != pattern[j]) {
                    continue outer;
                }
            }
            return i;
        }
        return -1;
    }

    private static BadRequestException malformed(String reason) {
        return new BadRequestException("Malformed multipart/form-data body: " + reason);
    }
}
