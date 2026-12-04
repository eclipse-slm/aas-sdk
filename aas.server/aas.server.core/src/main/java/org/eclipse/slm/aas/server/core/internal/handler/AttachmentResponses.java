package org.eclipse.slm.aas.server.core.internal.handler;

import org.eclipse.slm.aas.core.attachment.Attachment;
import org.eclipse.slm.aas.server.core.http.AasResponse;

import java.nio.charset.StandardCharsets;

/**
 * The 200 answer of a download ({@code …/attachment}, {@code …/thumbnail}, an AASX package): the content with its
 * content type ({@code application/octet-stream} if none) and a {@code Content-Disposition: attachment} with an ASCII
 * {@code filename} and the UTF-8 {@code filename*}.
 *
 * <p><b>Internal:</b> used by the server core; not part of the public API and may change without notice.
 */
public final class AttachmentResponses {

    private AttachmentResponses() {
    }

    /** An attachment; its file name, or {@code fallbackName} if it has none. */
    public static AasResponse of(Attachment attachment, String fallbackName) {
        return of(attachment.content(), attachment.contentType(), attachment.fileName().orElse(fallbackName));
    }

    /**
     * @param fileName the file name of the {@code Content-Disposition}; {@code attachment} if blank
     */
    public static AasResponse of(byte[] content, String contentType, String fileName) {
        var name = fileName == null || fileName.isBlank() ? "attachment" : fileName;
        return AasResponse.builder(200)
                .header(AasResponse.CONTENT_TYPE, contentType == null || contentType.isBlank()
                        ? Attachment.DEFAULT_CONTENT_TYPE : contentType)
                .header("Content-Disposition", "attachment; filename=\"" + asciiFallback(name)
                        + "\"; filename*=UTF-8''" + Locations.encode(name))
                .body(content).build();
    }

    private static String asciiFallback(String name) {
        return name.replaceAll("[^A-Za-z0-9._-]", "_");
    }

    /** The answer of a successful attachment or thumbnail {@code DELETE}: 200 without body, as all versions allow. */
    public static AasResponse deleted() {
        return AasResponse.builder(200).build();
    }

    static byte[] utf8(String text) {
        return text.getBytes(StandardCharsets.UTF_8);
    }
}
