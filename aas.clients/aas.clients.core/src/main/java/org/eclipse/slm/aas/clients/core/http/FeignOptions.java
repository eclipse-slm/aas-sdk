package org.eclipse.slm.aas.clients.core.http;

import org.eclipse.slm.aas.core.http.AasJson;
import feign.codec.Decoder;
import feign.codec.Encoder;

import java.util.Objects;

/**
 * Per-API knobs for {@link AasFeignClientFactory}. Start from {@link #defaults()} and override what an
 * API needs, e.g. {@code FeignOptions.defaults().withFollowRedirects(false)} for async status endpoints
 * (302 means "finished") or {@code withEncoder(...)} for multipart uploads.
 *
 * <p>Error mapping, retry policy, timeouts, TLS and authentication are not configurable here on purpose:
 * they come from {@link AasClientConfig} and must behave the same for every client.
 *
 * <p><b>Internal:</b> used by client implementations; not part of the public API and may change without notice.
 *
 * @param followRedirects whether HTTP redirects are followed
 * @param encoder         request body encoder
 * @param decoder         response body decoder
 */
public record FeignOptions(boolean followRedirects, Encoder encoder, Decoder decoder) {

    private static final FeignOptions DEFAULTS = new FeignOptions(true,
            new AasJsonEncoder(AasJson.mapper()), new AasDecoder(AasJson.mapper()));

    public FeignOptions {
        Objects.requireNonNull(encoder, "encoder");
        Objects.requireNonNull(decoder, "decoder");
    }

    /** Follows redirects, AAS JSON encoder, {@link AasDecoder}. */
    public static FeignOptions defaults() {
        return DEFAULTS;
    }

    public FeignOptions withFollowRedirects(boolean followRedirects) {
        return new FeignOptions(followRedirects, encoder, decoder);
    }

    public FeignOptions withEncoder(Encoder encoder) {
        return new FeignOptions(followRedirects, encoder, decoder);
    }

    public FeignOptions withDecoder(Decoder decoder) {
        return new FeignOptions(followRedirects, encoder, decoder);
    }
}
