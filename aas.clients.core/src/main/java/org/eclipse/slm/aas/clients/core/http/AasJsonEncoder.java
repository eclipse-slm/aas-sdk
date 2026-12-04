package org.eclipse.slm.aas.clients.core.http;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import feign.RequestTemplate;
import feign.codec.EncodeException;
import feign.codec.Encoder;
import org.eclipse.slm.aas.clients.core.valueonly.ValueOnly;

import java.lang.reflect.Type;
import java.nio.charset.StandardCharsets;

/**
 * Serializes request bodies by their runtime type with the AAS mapper; {@link ValueOnly} bodies are written
 * with their own exact JSON codec ({@link ValueOnly#toJson()}).
 */
public class AasJsonEncoder implements Encoder {

    private final ObjectMapper mapper;

    public AasJsonEncoder(ObjectMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    public void encode(Object object, Type bodyType, RequestTemplate template) {
        if (object instanceof ValueOnly valueOnly) {
            template.body(valueOnly.toJson().getBytes(StandardCharsets.UTF_8), StandardCharsets.UTF_8);
        } else {
            try {
                template.body(mapper.writeValueAsBytes(object), StandardCharsets.UTF_8);
            } catch (JsonProcessingException e) {
                throw new EncodeException("Failed to serialize request body: " + e.getMessage(), e);
            }
        }
        if (!template.headers().containsKey("Content-Type")) {
            template.header("Content-Type", "application/json");
        }
    }
}
