package org.eclipse.slm.aas.clients.core.http;

import feign.Response;
import feign.codec.Encoder;
import feign.form.FormData;
import feign.form.FormEncoder;
import org.eclipse.slm.aas.clients.core.attachment.Attachment;

import java.io.IOException;
import java.net.URLDecoder;
import java.nio.charset.Charset;
import java.util.Collection;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * Converts {@link Attachment}s to multipart form data ({@code feign-form}) and builds them from download
 * responses. Upload APIs are created with {@code FeignOptions.defaults().withEncoder(AttachmentCodec.multipartEncoder())}
 * and declare {@code @Headers("Content-Type: multipart/form-data")} with the form fields as {@code @Param}s.
 *
 * <p><b>Internal:</b> used by client implementations; not part of the public API and may change without notice.
 */
public final class AttachmentCodec {

    private static final Encoder MULTIPART_ENCODER = new FormEncoder(new AasJsonEncoder(AasJson.mapper()));

    // filename*=charset'lang'percent-encoded (RFC 6266 / RFC 5987)
    private static final Pattern EXTENDED_FILENAME = Pattern.compile(
            "(?i)(?:^|;)\\s*filename\\*\\s*=\\s*([^';]+)'[^']*'([^;]+)");
    // filename="quoted \" value" or filename=token
    private static final Pattern FILENAME = Pattern.compile(
            "(?i)(?:^|;)\\s*filename\\s*=\\s*(?:\"((?:[^\"\\\\]|\\\\.)*)\"|([^;\\s]+))");

    private AttachmentCodec() {
    }

    /** {@code multipart/form-data} for methods with that Content-Type; AAS JSON for all other bodies. */
    public static Encoder multipartEncoder() {
        return MULTIPART_ENCODER;
    }

    /**
     * The {@code file} part of an upload: the content with its content type and file name.
     *
     * @throws IllegalArgumentException if the attachment has no file name (the AAS API sends it as the
     *                                  {@code fileName} form field)
     */
    public static FormData toFormData(Attachment attachment) {
        Objects.requireNonNull(attachment, "attachment");
        var fileName = requireFileName(attachment);
        return new FormData(attachment.contentType(), fileName, attachment.content());
    }

    /** The file name of an upload; required by the AAS API. */
    public static String requireFileName(Attachment attachment) {
        return attachment.fileName().orElseThrow(() -> new IllegalArgumentException(
                "An uploaded attachment needs a file name"));
    }

    /**
     * Builds an attachment from a successful download response: the whole body, the {@code Content-Type}
     * header and the file name from {@code Content-Disposition} ({@code filename*} preferred over
     * {@code filename}). The response is not closed; Feign closes it after decoding.
     */
    public static Attachment fromResponse(Response response) throws IOException {
        var bytes = response.body() == null ? new byte[0] : response.body().asInputStream().readAllBytes();
        return Attachment.of(bytes, header(response, "Content-Type"),
                fileName(header(response, "Content-Disposition")));
    }

    /** Extracts the file name of a {@code Content-Disposition} header value, or {@code null}. */
    static String fileName(String contentDisposition) {
        if (contentDisposition == null) {
            return null;
        }
        var extended = EXTENDED_FILENAME.matcher(contentDisposition);
        if (extended.find()) {
            try {
                var charset = Charset.forName(extended.group(1).trim());
                return URLDecoder.decode(extended.group(2).trim().replace("+", "%2B"), charset);
            } catch (IllegalArgumentException e) {
                // unknown charset or broken encoding: fall back to the plain parameter
            }
        }
        var plain = FILENAME.matcher(contentDisposition);
        if (plain.find()) {
            return plain.group(1) != null ? plain.group(1).replaceAll("\\\\(.)", "$1") : plain.group(2);
        }
        return null;
    }

    private static String header(Response response, String name) {
        Collection<String> values = response.headers().get(name);
        if (values == null) {
            for (var entry : response.headers().entrySet()) {
                if (entry.getKey() != null && entry.getKey().equalsIgnoreCase(name)) {
                    values = entry.getValue();
                    break;
                }
            }
        }
        return values == null ? null : values.stream().findFirst().orElse(null);
    }
}
