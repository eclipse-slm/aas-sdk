package org.eclipse.slm.aas.clients.core.http;

import org.eclipse.slm.aas.core.http.AasJson;
import feign.Feign;
import feign.Request;
import feign.Retryer;
import org.eclipse.slm.aas.clients.core.error.AasErrorDecoder;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Objects;
import java.util.concurrent.TimeUnit;

/**
 * Creates Feign targets with AAS JSON handling, error mapping, auth and timeouts. Requests are sent with
 * Apache HttpClient 5 (see {@link HttpClients}), which supports PATCH.
 *
 * <p><b>Internal:</b> used by client implementations; not part of the public API and may change without notice.
 */
public final class AasFeignClientFactory {

    private static final Logger LOG = LoggerFactory.getLogger(AasFeignClientFactory.class);

    private AasFeignClientFactory() {
    }

    public static <T> T create(Class<T> apiType, AasClientConfig config) {
        return create(apiType, config, FeignOptions.defaults());
    }

    /**
     * @param options encoder, decoder and redirect handling for this API; see {@link FeignOptions}
     */
    public static <T> T create(Class<T> apiType, AasClientConfig config, FeignOptions options) {
        Objects.requireNonNull(options, "options");
        var mapper = AasJson.mapper();
        var builder = Feign.builder()
                .encoder(options.encoder())
                .decoder(options.decoder())
                .errorDecoder(new AasErrorDecoder(mapper))
                .retryer(Retryer.NEVER_RETRY)
                .options(new Request.Options(
                        config.connectTimeout().toMillis(), TimeUnit.MILLISECONDS,
                        config.readTimeout().toMillis(), TimeUnit.MILLISECONDS,
                        options.followRedirects()))
                .requestInterceptor(template -> {
                    if (!template.headers().containsKey("Accept")) {
                        template.header("Accept", "application/json");
                    }
                });
        if (config.disableSslCertificateValidation()) {
            LOG.warn("SSL certificate validation is disabled for {}; do not use this in production", config.baseUrl());
            builder.client(HttpClients.insecure());
        } else {
            builder.client(HttpClients.standard());
        }
        if (config.auth() != null) {
            builder.requestInterceptor(config.auth());
        }
        return builder.target(apiType, config.baseUrl());
    }
}
