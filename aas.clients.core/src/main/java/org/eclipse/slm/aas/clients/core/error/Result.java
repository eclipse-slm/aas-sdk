package org.eclipse.slm.aas.clients.core.error;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.List;

/** AAS {@code Result} object returned in error responses. */
public record Result(@JsonProperty("messages") List<Message> messages) {

    public Result {
        messages = messages == null ? List.of() : List.copyOf(messages);
    }
}
