package org.eclipse.slm.aas.clients.core.attachment;

import java.util.Objects;
import java.util.Optional;

/**
 * Content type, file name and size of a download that was streamed to an {@code OutputStream} or a file instead of
 * being buffered in an {@link Attachment}. Immutable.
 */
public final class AttachmentInfo {

    private final String contentType;
    private final String fileName;
    private final long size;

    /**
     * @param contentType MIME type; {@code null} or blank gives {@value Attachment#DEFAULT_CONTENT_TYPE}
     * @param fileName    file name, or {@code null}
     * @param size        number of bytes transferred
     */
    public AttachmentInfo(String contentType, String fileName, long size) {
        if (size < 0) {
            throw new IllegalArgumentException("size must not be negative, was " + size);
        }
        this.contentType = contentType == null || contentType.isBlank()
                ? Attachment.DEFAULT_CONTENT_TYPE : contentType.trim();
        this.fileName = fileName == null || fileName.isBlank() ? null : fileName;
        this.size = size;
    }

    public String contentType() {
        return contentType;
    }

    public Optional<String> fileName() {
        return Optional.ofNullable(fileName);
    }

    /** Number of bytes transferred. */
    public long size() {
        return size;
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof AttachmentInfo that
                && size == that.size
                && contentType.equals(that.contentType)
                && Objects.equals(fileName, that.fileName);
    }

    @Override
    public int hashCode() {
        return Objects.hash(contentType, fileName, size);
    }

    @Override
    public String toString() {
        return "AttachmentInfo{" + contentType + ", " + size + " bytes"
                + (fileName == null ? "" : ", fileName=" + fileName) + "}";
    }
}
