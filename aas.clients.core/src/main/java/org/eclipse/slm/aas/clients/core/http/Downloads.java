package org.eclipse.slm.aas.clients.core.http;

import feign.Response;
import org.eclipse.slm.aas.clients.core.attachment.AttachmentInfo;
import org.eclipse.slm.aas.clients.core.error.AasErrorDecoder;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Objects;

/**
 * Streams download bodies without buffering them in memory (large AASX packages). The Feign method returns
 * {@link Response}: Feign then hands over the open response without decoding it, also for error statuses, and
 * does not close it. Larger bodies and bodies without {@code Content-Length} are not buffered by Feign (bodies of
 * known length up to 8 KiB are). Every method here closes the response, which returns the pooled HttpClient 5
 * connection: after the whole body was read, or after reading the rest of the body if the copy stopped early (an
 * error of the target stream), so a failed copy of a large download still reads it to the end.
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
     * Copies the body of a 2xx response to the file {@code target} (created, or replaced if it exists) and closes
     * the response. The file is only opened after a 2xx status; any other status is mapped like every AAS error
     * and leaves an existing file untouched. If the copy fails, the partly written file is deleted.
     *
     * @param methodKey name of the API method, used in error messages
     * @param response  the raw response of a Feign method that returns {@link Response}
     * @param target    the file to write; its directory must exist
     * @return content type, file name and number of bytes written
     * @throws UncheckedIOException if the body cannot be read or the file cannot be written
     */
    public static AttachmentInfo writeTo(String methodKey, Response response, Path target) {
        Objects.requireNonNull(target, "target");
        try (response) {
            requireSuccess(methodKey, response);
            long size;
            try (var out = Files.newOutputStream(target)) {
                size = copy(response, out);
            } catch (IOException | RuntimeException e) {
                deleteQuietly(target, e);
                throw e;
            }
            return info(response, size);
        } catch (IOException e) {
            throw new UncheckedIOException("Download to " + target + " failed: " + e.getMessage(), e);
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

    private static void deleteQuietly(Path target, Exception failure) {
        try {
            Files.deleteIfExists(target);
        } catch (IOException e) {
            failure.addSuppressed(e);
        }
    }
}
