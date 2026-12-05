package org.eclipse.slm.aas.clients.core.http;

import feign.Request;
import feign.Response;
import feign.codec.Decoder;
import org.eclipse.slm.aas.clients.core.error.ResponseTooLargeException;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SizeLimitingDecoderTest {

    private static Response response(String body, Integer length, Map<String, Collection<String>> headers) {
        return Response.builder().status(200).headers(headers)
                .request(Request.create(Request.HttpMethod.GET, "http://h/x", Map.of(), null, StandardCharsets.UTF_8,
                        null))
                .body(new ByteArrayInputStream(body.getBytes(StandardCharsets.UTF_8)), length).build();
    }

    @Test
    void refusesADeclaredLengthAboveTheLimitBeforeReading() {
        var read = new AtomicBoolean();
        Decoder delegate = (response, type) -> {
            read.set(true);
            return null;
        };
        var decoder = new SizeLimitingDecoder(delegate, 5);
        assertThatThrownBy(() -> decoder.decode(response("123456", null, Map.of("content-length", List.of("6"))),
                String.class)).isInstanceOf(ResponseTooLargeException.class).hasMessageContaining("(6 bytes)");
        assertThatThrownBy(() -> decoder.decode(response("123456", 6, Map.of()), String.class))
                .isInstanceOf(ResponseTooLargeException.class);
        assertThat(read).isFalse();
    }

    @Test
    void refusesAnUndeclaredBodyWhileReadingAndPassesSmallOnes() throws Exception {
        var decoder = new SizeLimitingDecoder(new AasDecoder(org.eclipse.slm.aas.core.json.AasJson.mapper()), 5);
        assertThatThrownBy(() -> decoder.decode(response("123456", null, Map.of()), String.class))
                .isInstanceOf(ResponseTooLargeException.class);
        assertThat(decoder.decode(response("12345", null, Map.of()), String.class)).isEqualTo("12345");
        assertThatThrownBy(() -> new SizeLimitingDecoder(decoder, 0)).isInstanceOf(IllegalArgumentException.class);
    }
}
