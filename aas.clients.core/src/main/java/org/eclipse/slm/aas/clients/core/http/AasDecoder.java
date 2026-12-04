package org.eclipse.slm.aas.clients.core.http;

import com.fasterxml.jackson.databind.ObjectMapper;
import feign.Response;
import feign.codec.Decoder;
import feign.jackson.JacksonDecoder;
import org.eclipse.slm.aas.clients.core.valueonly.ValueOnly;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Type;

/**
 * Default response decoder: {@code byte[]}, {@code String} and {@code InputStream} return types get the
 * raw body via Feign's {@link Decoder.Default}; {@link ValueOnly} is parsed with its own exact JSON codec
 * (an empty body gives {@code null}); every other type is read as JSON with the AAS mapper.
 *
 * <p>{@code InputStream} results are buffered in memory, because Feign closes the response after
 * decoding. Endpoints that must stream large payloads need their own decoder (see {@link FeignOptions}).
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
        if (type == ValueOnly.class) {
            var text = (String) raw.decode(response, String.class);
            return text == null || text.isBlank() ? null : ValueOnly.parse(text);
        }
        if (type == InputStream.class) {
            var bytes = (byte[]) raw.decode(response, byte[].class);
            return new ByteArrayInputStream(bytes != null ? bytes : new byte[0]);
        }
        return json.decode(response, type);
    }
}
