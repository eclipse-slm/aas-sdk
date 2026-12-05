package org.eclipse.slm.aas.server.core.http;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.Arrays;
import java.util.Objects;
import java.util.Optional;

/**
 * One part of a {@code multipart/form-data} request body, e.g. the {@code file} and {@code fileName} parts of an
 * attachment or thumbnail upload. An adapter whose framework has already parsed the form (Spring MVC does so for
 * every multipart request) hands the parts over with {@link AasRequest.Builder#formParts(java.util.List)}; otherwise
 * the core parses the raw body. Immutable.
 */
public final class FormPart {

    private final String name;
    private final String fileName;
    private final String contentType;
    private final byte[] content;

    private FormPart(String name, String fileName, String contentType, byte[] content) {
        this.name = Objects.requireNonNull(name, "name");
        this.fileName = fileName == null || fileName.isBlank() ? null : fileName;
        this.contentType = contentType == null || contentType.isBlank() ? null : contentType.trim();
        this.content = content;
    }

    /**
     * @param name        the form field name, e.g. {@code file}
     * @param fileName    the {@code filename} of the part's {@code Content-Disposition}, or {@code null}
     * @param contentType the part's {@code Content-Type}, or {@code null}
     * @param content     the bytes; copied
     */
    public static FormPart of(String name, String fileName, String contentType, byte[] content) {
        return new FormPart(name, fileName, contentType, Objects.requireNonNull(content, "content").clone());
    }

    /**
     * A part whose content is read from a stream, without the extra copy of {@link #of(String, String, String,
     * byte[])}; for adapters that get the part content as a stream.
     *
     * @param content read completely and closed
     * @throws UncheckedIOException if the stream cannot be read
     */
    public static FormPart of(String name, String fileName, String contentType, InputStream content) {
        Objects.requireNonNull(content, "content");
        try (content) {
            return new FormPart(name, fileName, contentType, content.readAllBytes());
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot read the form part '" + name + "'", e);
        }
    }

    public String name() {
        return name;
    }

    public Optional<String> fileName() {
        return Optional.ofNullable(fileName);
    }

    public Optional<String> contentType() {
        return Optional.ofNullable(contentType);
    }

    /** A copy of the content. */
    public byte[] content() {
        return content.clone();
    }

    /** A new stream over the content, without copying it. */
    public InputStream inputStream() {
        return new ByteArrayInputStream(content);
    }

    /** The number of bytes of the content. */
    public int size() {
        return content.length;
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof FormPart other && name.equals(other.name) && Objects.equals(fileName, other.fileName)
                && Objects.equals(contentType, other.contentType) && Arrays.equals(content, other.content);
    }

    @Override
    public int hashCode() {
        return Objects.hash(name, fileName, contentType, Arrays.hashCode(content));
    }

    @Override
    public String toString() {
        return "FormPart[name=" + name + ", fileName=" + fileName + ", contentType=" + contentType + ", "
                + content.length + " bytes]";
    }
}
