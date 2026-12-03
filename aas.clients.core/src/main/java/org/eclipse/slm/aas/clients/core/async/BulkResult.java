package org.eclipse.slm.aas.clients.core.async;

import org.eclipse.slm.aas.clients.core.error.Message;

import java.util.List;

/**
 * Outcome of a bulk request: {@code success} if all elements were processed (HTTP 204); otherwise the whole
 * transaction was rolled back (HTTP 400) and {@code messages} explain why.
 */
public record BulkResult(boolean success, List<Message> messages) {

    public BulkResult {
        messages = messages == null ? List.of() : List.copyOf(messages);
    }
}
