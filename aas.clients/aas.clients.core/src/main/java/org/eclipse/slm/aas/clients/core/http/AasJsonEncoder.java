package org.eclipse.slm.aas.clients.core.http;

import org.eclipse.slm.aas.core.http.AasJson;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import feign.RequestTemplate;
import feign.codec.EncodeException;
import feign.codec.Encoder;
import org.eclipse.slm.aas.core.valueonly.ValueOnly;
import org.eclipse.slm.aas.core.valueonly.ValueOnlyJackson;

import java.lang.reflect.Type;
import java.nio.charset.StandardCharsets;

/**
 * Serializes request bodies by their runtime type with the AAS mapper and sets {@code Content-Type:
 * application/json} unless the request already has a Content-Type. {@link ValueOnly} bodies, and DTOs with
 * {@code ValueOnly} fields, are written exactly as {@link ValueOnly#toJson()} by the module from
 * {@link ValueOnlyJackson}, which the mapper must have registered (as {@link AasJson#create()} does).
 *
 * <p><b>Internal:</b> used by client implementations; not part of the public API and may change without notice.
 */
public class AasJsonEncoder implements Encoder {

    private final ObjectMapper mapper;

    public AasJsonEncoder(ObjectMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    public void encode(Object object, Type bodyType, RequestTemplate template) {
        try {
            template.body(mapper.writeValueAsBytes(object), StandardCharsets.UTF_8);
        } catch (JsonProcessingException e) {
            throw new EncodeException("Failed to serialize request body: " + e.getMessage(), e);
        }
        if (!template.headers().containsKey("Content-Type")) {
            template.header("Content-Type", "application/json");
        }
    }
}
