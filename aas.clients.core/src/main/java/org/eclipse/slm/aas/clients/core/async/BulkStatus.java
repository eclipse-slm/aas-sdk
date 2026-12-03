package org.eclipse.slm.aas.clients.core.async;

/** State of a bulk request: still running (HTTP 200) or finished (HTTP 302 to the result). */
public sealed interface BulkStatus {

    record Running(BaseOperationResult result) implements BulkStatus {
    }

    record Finished() implements BulkStatus {
    }
}
