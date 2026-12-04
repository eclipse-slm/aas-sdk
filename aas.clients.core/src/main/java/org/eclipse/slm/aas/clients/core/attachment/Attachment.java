package org.eclipse.slm.aas.clients.core.attachment;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.Arrays;
import java.util.Objects;
import java.util.Optional;

/**
 * File content with its content type and optional file name: the attachment of a File element
 * ({@code …/attachment}), a thumbnail ({@code …/asset-information/thumbnail}) or a serialization package.
 * Immutable.
 *
 * <p>The content is held in memory. {@link #of(InputStream, String, String)} reads the stream completely
 * and closes it. Downloads (attachments, thumbnails and serializations including AASX packages) are buffered
 * completely in memory as well, so their size is limited by the heap; the AASX File Server client can also stream
 * packages to a stream or file (see {@link AttachmentInfo}). Feign buffers every request body anyway, so streaming
 * would not save memory for uploads.
 *
 * <p>The file name of a downloaded attachment comes from the server's {@code X-FileName} header (AASX packages) or
 * {@code Content-Disposition} header and is sanitized: only the part after the last {@code /} or {@code \} is
 * kept and control characters are removed.
 */
public final class Attachment {

    /** Content type used when none is given or the server sends none. */
    public static final String DEFAULT_CONTENT_TYPE = "application/octet-stream";

    private final byte[] content;
    private final String contentType;
    private final String fileName;

    private Attachment(byte[] content, String contentType, String fileName) {
        this.content = content;
        this.contentType = contentType == null || contentType.isBlank() ? DEFAULT_CONTENT_TYPE : contentType.trim();
        this.fileName = fileName == null || fileName.isBlank() ? null : fileName;
    }

    /**
     * @param content     the bytes; copied
     * @param contentType MIME type, e.g. {@code application/pdf}; {@code null} or blank gives
     *                    {@value #DEFAULT_CONTENT_TYPE}
     * @param fileName    file name such as {@code manual.pdf}, or {@code null}
     * @throws NullPointerException if {@code content} is {@code null}
     */
    public static Attachment of(byte[] content, String contentType, String fileName) {
        Objects.requireNonNull(content, "content");
        return new Attachment(content.clone(), contentType, fileName);
    }

    /**
     * Reads {@code content} completely and closes it.
     *
     * @param content     the stream to read; closed afterwards
     * @param contentType MIME type, or {@code null} for {@value #DEFAULT_CONTENT_TYPE}
     * @param fileName    file name, or {@code null}
     * @throws NullPointerException if {@code content} is {@code null}
     * @throws UncheckedIOException if the stream cannot be read
     */
    public static Attachment of(InputStream content, String contentType, String fileName) {
        Objects.requireNonNull(content, "content");
        try (content) {
            return new Attachment(content.readAllBytes(), contentType, fileName);
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot read attachment content", e);
        }
    }

    /** A copy of the content. */
    public byte[] content() {
        return content.clone();
    }

    /** A new stream over the content. */
    public InputStream inputStream() {
        return new ByteArrayInputStream(content);
    }

    /** Number of bytes. */
    public int size() {
        return content.length;
    }

    public String contentType() {
        return contentType;
    }

    public Optional<String> fileName() {
        return Optional.ofNullable(fileName);
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof Attachment that
                && Arrays.equals(content, that.content)
                && contentType.equals(that.contentType)
                && Objects.equals(fileName, that.fileName);
    }

    @Override
    public int hashCode() {
        return Objects.hash(Arrays.hashCode(content), contentType, fileName);
    }

    @Override
    public String toString() {
        return "Attachment{" + contentType + ", " + content.length + " bytes"
                + (fileName == null ? "" : ", fileName=" + fileName) + "}";
    }
}
