package org.eclipse.slm.aas.clients.core.http;

import org.eclipse.slm.aas.core.http.AasJson;
import feign.Response;
import org.eclipse.slm.aas.core.attachment.AttachmentInfo;
import org.eclipse.slm.aas.clients.core.error.AasErrorDecoder;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Objects;

/**
 * Streams download bodies without buffering them in memory (large AASX packages). The Feign method returns
 * {@link Response}: Feign then hands over the open response without decoding it, also for error statuses, and
 * does not close it. Larger bodies and bodies without {@code Content-Length} are not buffered by Feign (bodies of
 * known length up to 8 KiB are). Every method here closes the response, which returns the pooled HttpClient 5
 * connection: after the whole body was read, or after reading the rest of the body if the copy stopped early (an
 * error of the target stream or file). That keeps the connection reusable, at a cost: a failed copy of a large
 * download still reads (and discards) the remaining body, which takes as long as the download itself.
 *
 * <p><b>Internal:</b> used by client implementations; not part of the public API and may change without notice.
 */
public final class Downloads {

    private static final AasErrorDecoder ERROR_DECODER = new AasErrorDecoder(AasJson.mapper());

    private Downloads() {
    }

    /**
     * Copies the body of a 2xx response to {@code out}, which is flushed but not closed, and closes the response.
     * Any other status is mapped like every AAS error (e.g. {@code NotFoundException}) before a byte is written.
     *
     * @param methodKey name of the API method, used in error messages
     * @param response  the raw response of a Feign method that returns {@link Response}
     * @param out       the target stream
     * @return content type, file name (see {@link AttachmentCodec#fromResponse}) and number of bytes copied
     * @throws UncheckedIOException if the body cannot be read or {@code out} cannot be written
     */
    public static AttachmentInfo writeTo(String methodKey, Response response, OutputStream out) {
        Objects.requireNonNull(out, "out");
        try (response) {
            requireSuccess(methodKey, response);
            var size = copy(response, out);
            out.flush();
            return info(response, size);
        } catch (IOException e) {
            throw new UncheckedIOException("Download failed: " + e.getMessage(), e);
        }
    }

    /**
     * Copies the body of a 2xx response to the file {@code target} and closes the response. The body is first
     * written to a temporary file {@code .download-*.part} in the directory of {@code target}, which is then moved
     * to {@code target} (atomically where the file system supports it), replacing an existing file. So
     * {@code target} either keeps its old content or receives the whole body: a non-2xx status (mapped like every
     * AAS error), a transfer that breaks off or any other failure leaves an existing {@code target} untouched and
     * deletes only the temporary file. A symbolic link at {@code target} is replaced by a regular file (the file it
     * points to is not written); a directory at {@code target} is not replaced. If the temporary file cannot be
     * written, the rest of the body is still read and discarded to keep the connection reusable.
     *
     * @param methodKey name of the API method, used in error messages
     * @param response  the raw response of a Feign method that returns {@link Response}
     * @param target    the file to write; its directory must exist and be writable
     * @return content type, file name and number of bytes written
     * @throws UncheckedIOException if the body cannot be read or the file cannot be written
     */
    public static AttachmentInfo writeTo(String methodKey, Response response, Path target) {
        Objects.requireNonNull(target, "target");
        try (response) {
            requireSuccess(methodKey, response);
            var parent = target.toAbsolutePath().getParent();
            var tmp = Files.createTempFile(parent, ".download-", ".part");
            try {
                long size;
                try (var out = Files.newOutputStream(tmp)) {
                    size = copy(response, out);
                }
                move(tmp, target);
                return info(response, size);
            } catch (IOException | RuntimeException e) {
                deleteQuietly(tmp, e);
                throw e;
            }
        } catch (IOException e) {
            throw new UncheckedIOException("Download to " + target + " failed: " + e.getMessage(), e);
        }
    }

    private static void move(Path tmp, Path target) throws IOException {
        try {
            Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException e) {
            Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    private static void requireSuccess(String methodKey, Response response) {
        var status = response.status();
        if (status < 200 || status >= 300) {
            throw (RuntimeException) ERROR_DECODER.decode(methodKey, response);
        }
    }

    private static long copy(Response response, OutputStream out) throws IOException {
        if (response.body() == null) {
            return 0;
        }
        try (InputStream in = response.body().asInputStream()) {
            return in.transferTo(out);
        }
    }

    private static AttachmentInfo info(Response response, long size) {
        return new AttachmentInfo(AttachmentCodec.header(response, "Content-Type"),
                AttachmentCodec.downloadFileName(response), size);
    }

    private static void deleteQuietly(Path tmp, Exception failure) {
        try {
            Files.deleteIfExists(tmp);
        } catch (IOException e) {
            failure.addSuppressed(e);
        }
    }
}
