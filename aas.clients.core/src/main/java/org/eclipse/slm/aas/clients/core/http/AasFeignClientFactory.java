package org.eclipse.slm.aas.clients.core.http;

import feign.Feign;
import feign.Request;
import feign.Retryer;
import feign.jackson.JacksonDecoder;
import org.eclipse.slm.aas.clients.core.error.AasErrorDecoder;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.concurrent.TimeUnit;

/** Creates Feign targets with AAS JSON handling, error mapping, auth and timeouts. */
public final class AasFeignClientFactory {

    private static final Logger LOG = LoggerFactory.getLogger(AasFeignClientFactory.class);

    private AasFeignClientFactory() {
    }

    public static <T> T create(Class<T> apiType, AasClientConfig config) {
        return create(apiType, config, true);
    }

    /**
     * @param followRedirects {@code false} for endpoints where a redirect is part of the protocol
     *                        (e.g. bulk status: 302 means "finished")
     */
    public static <T> T create(Class<T> apiType, AasClientConfig config, boolean followRedirects) {
        var mapper = AasJson.mapper();
        var builder = Feign.builder()
                .encoder(new AasJsonEncoder(mapper))
                .decoder(new JacksonDecoder(mapper))
                .errorDecoder(new AasErrorDecoder(mapper))
                .retryer(Retryer.NEVER_RETRY)
                .options(new Request.Options(
                        config.connectTimeout().toMillis(), TimeUnit.MILLISECONDS,
                        config.readTimeout().toMillis(), TimeUnit.MILLISECONDS,
                        followRedirects))
                .requestInterceptor(template -> {
                    if (!template.headers().containsKey("Accept")) {
                        template.header("Accept", "application/json");
                    }
                });
        if (config.disableSslCertificateValidation()) {
            LOG.warn("SSL certificate validation is disabled for {}; do not use this in production", config.baseUrl());
            builder.client(InsecureClient.create());
        }
        if (config.auth() != null) {
            builder.requestInterceptor(config.auth());
        }
        return builder.target(apiType, config.baseUrl());
    }
}
