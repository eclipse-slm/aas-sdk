package org.eclipse.slm.aas.clients.core.async;

/**
 * State of an asynchronous request (bulk request or operation invocation): still running (HTTP 200 with a
 * {@link BaseOperationResult}) or finished (HTTP 302 to the result).
 */
public sealed interface AsyncStatus {

    record Running(BaseOperationResult result) implements AsyncStatus {
    }

    record Finished() implements AsyncStatus {
    }
}
