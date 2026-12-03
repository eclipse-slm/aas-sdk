package org.eclipse.slm.aas.clients.core.http;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import feign.RequestTemplate;
import feign.codec.EncodeException;
import feign.codec.Encoder;

import java.lang.reflect.Type;
import java.nio.charset.StandardCharsets;

/** Serializes request bodies by their runtime type with the AAS mapper. */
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
