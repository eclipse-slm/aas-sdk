package org.eclipse.slm.aas.clients.core.http;

import org.eclipse.slm.aas.core.json.AasJson;
import com.fasterxml.jackson.databind.ObjectMapper;
import feign.Response;
import feign.codec.Decoder;
import feign.jackson.JacksonDecoder;
import org.eclipse.slm.aas.core.attachment.Attachment;
import org.eclipse.slm.aas.core.valueonly.ValueOnly;
import org.eclipse.slm.aas.core.valueonly.ValueOnlyJackson;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Type;

/**
 * Default response decoder: {@code byte[]}, {@code String} and {@code InputStream} return types get the
 * raw body via Feign's {@link Decoder.Default}; every other type is read as JSON with the AAS mapper.
 *
 * <p>{@link ValueOnly} (also as a field of a DTO) is read exactly by the module from {@link ValueOnlyJackson},
 * which the mapper must have registered (as {@link AasJson#create()} does). For a {@code ValueOnly} return
 * type an empty body (e.g. 204 No Content) gives {@code null}, while a JSON {@code null} body gives
 * {@code ValueOnly.of(ValueNode.nullValue())}, the value of an element without a value.
 *
 * <p>An {@link Attachment} return type gets the whole body together with the {@code Content-Type} header and
 * the file name from {@code Content-Disposition} (see {@link AttachmentCodec#fromResponse}).
 *
 * <p>{@code InputStream} and {@code Attachment} results are buffered in memory, because Feign closes the
 * response after decoding. Endpoints that must stream large payloads (AASX packages) declare {@code feign.Response}
 * as return type, which Feign hands over undecoded and open, and copy it with {@link Downloads}.
 *
 * <p><b>Internal:</b> used by client implementations; not part of the public API and may change without notice.
 */
public final class AasDecoder implements Decoder {

    private final Decoder raw = new Decoder.Default();
    private final Decoder json;

    public AasDecoder(ObjectMapper mapper) {
        this.json = new JacksonDecoder(mapper);
    }

    @Override
    public Object decode(Response response, Type type) throws IOException {
        if (type == byte[].class || type == String.class) {
            return raw.decode(response, type);
        }
        if (type == Attachment.class) {
            return AttachmentCodec.fromResponse(response);
        }
        if (type == InputStream.class) {
            var bytes = (byte[]) raw.decode(response, byte[].class);
            return new ByteArrayInputStream(bytes != null ? bytes : new byte[0]);
        }
        return json.decode(response, type);
    }
}
