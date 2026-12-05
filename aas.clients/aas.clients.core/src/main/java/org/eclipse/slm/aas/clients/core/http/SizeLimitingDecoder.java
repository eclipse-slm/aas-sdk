package org.eclipse.slm.aas.clients.core.http;

import feign.Response;
import feign.codec.Decoder;
import org.eclipse.slm.aas.clients.core.error.ResponseTooLargeException;

import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Type;
import java.util.Objects;

/**
 * Decodes with a delegate, but refuses bodies larger than a limit: a {@code Content-Length} above it fails before a
 * byte is read, and a body without (or with a wrong) length fails as soon as more bytes are read. Fails with
 * {@link ResponseTooLargeException}, which Feign passes on unwrapped. Error responses are not decoded here (Feign
 * buffers at most 8 KiB of them for the error decoder).
 *
 * <p><b>Internal:</b> used by client implementations; not part of the public API and may change without notice.
 */
public final class SizeLimitingDecoder implements Decoder {

    private final Decoder delegate;
    private final long maxBytes;

    /**
     * @param delegate the decoder of the bounded body
     * @param maxBytes the largest body accepted, in bytes
     * @throws IllegalArgumentException if {@code maxBytes} is not positive
     */
    public SizeLimitingDecoder(Decoder delegate, long maxBytes) {
        this.delegate = Objects.requireNonNull(delegate, "delegate");
        if (maxBytes < 1) {
            throw new IllegalArgumentException("maxBytes must be positive, was " + maxBytes);
        }
        this.maxBytes = maxBytes;
    }

    @Override
    public Object decode(Response response, Type type) throws IOException {
        var body = response.body();
        if (body == null) {
            return delegate.decode(response, type);
        }
        var length = body.length() != null && body.length() >= 0 ? Long.valueOf(body.length()) : contentLength(response);
        if (length != null && length > maxBytes) {
            throw new ResponseTooLargeException(response.status(), maxBytes, length, response.request());
        }
        var limited = response.toBuilder()
                .body(new Limited(body.asInputStream(), response), body.length())
                .build();
        try {
            return delegate.decode(limited, type);
        } catch (RuntimeException | IOException e) {
            for (Throwable t = e; t != null; t = t.getCause() == t ? null : t.getCause()) {
                if (t instanceof ResponseTooLargeException tooLarge) {
                    throw tooLarge;
                }
            }
            throw e;
        }
    }

    private static Long contentLength(Response response) {
        var values = response.headers().entrySet().stream()
                .filter(e -> e.getKey() != null && e.getKey().equalsIgnoreCase("Content-Length"))
                .flatMap(e -> e.getValue().stream()).toList();
        for (var value : values) {
            try {
                return Long.parseLong(value.trim());
            } catch (NumberFormatException e) {
                // ignored: the stream limit still applies
            }
        }
        return null;
    }

    /** Counts the bytes read and fails past the limit. */
    private final class Limited extends FilterInputStream {

        private final Response response;
        private long read;

        Limited(InputStream in, Response response) {
            super(in);
            this.response = response;
        }

        @Override
        public int read() throws IOException {
            var b = super.read();
            if (b >= 0) {
                count(1);
            }
            return b;
        }

        @Override
        public int read(byte[] buffer, int offset, int length) throws IOException {
            var n = super.read(buffer, offset, length);
            if (n > 0) {
                count(n);
            }
            return n;
        }

        @Override
        public long skip(long n) throws IOException {
            var skipped = super.skip(n);
            count(skipped);
            return skipped;
        }

        private void count(long n) {
            read += n;
            if (read > maxBytes) {
                throw new ResponseTooLargeException(response.status(), maxBytes, null, response.request());
            }
        }
    }
}
