package org.eclipse.slm.aas.clients.core.async;

import com.fasterxml.jackson.annotation.JsonProperty;
import org.eclipse.slm.aas.clients.core.error.Message;

import java.util.List;

/** AAS {@code BaseOperationResult}: state of an asynchronous operation. */
public record BaseOperationResult(@JsonProperty("messages") List<Message> messages,
                                  @JsonProperty("executionState") ExecutionState executionState,
                                  @JsonProperty("success") Boolean success) {

    public BaseOperationResult {
        messages = messages == null ? List.of() : List.copyOf(messages);
    }
}
