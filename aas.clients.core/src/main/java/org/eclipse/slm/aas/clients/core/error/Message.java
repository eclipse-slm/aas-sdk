package org.eclipse.slm.aas.clients.core.error;

import com.fasterxml.jackson.annotation.JsonProperty;

/** One message of an AAS {@code Result}. */
public record Message(@JsonProperty("code") String code,
                      @JsonProperty("correlationId") String correlationId,
                      @JsonProperty("messageType") String messageType,
                      @JsonProperty("text") String text,
                      @JsonProperty("timestamp") String timestamp) {
}
