package org.eclipse.slm.aas.clients.core.async;

import org.eclipse.slm.aas.core.async.BaseOperationResult;
import org.eclipse.slm.aas.core.async.ExecutionState;
import org.eclipse.slm.aas.clients.core.error.BadRequestException;
import org.eclipse.slm.aas.clients.core.error.NotFoundException;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.ArrayDeque;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.eclipse.slm.aas.clients.core.TestResponses.response;

class AsyncResponsesTest {

    @Test
    void acceptedResponseYieldsHandleFromLocation() {
        var handle = AsyncResponses.toHandle("Api#bulk()",
                response(202, Map.of("Location", "http://host/api/v3.1/bulk/status/aGFuZGxlLTE"), null));

        assertThat(handle.handleId()).isEqualTo("aGFuZGxlLTE");
    }

    @Test
    void relativeLocationWorksToo() {
        assertThat(AsyncHandle.fromLocation("bulk/status/abc/").handleId()).isEqualTo("abc");
        assertThat(AsyncHandle.fromLocation("/bulk/status/abc?x=1").handleId()).isEqualTo("abc");
    }

    @Test
    void acceptedWithoutLocationFails() {
        assertThatThrownBy(() -> AsyncResponses.toHandle("Api#bulk()", response(202, null)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Location");
    }

    @Test
    void errorOnSubmitIsThrown() {
        assertThatThrownBy(() -> AsyncResponses.toHandle("Api#bulk()",
                response(400, "{\"messages\":[{\"text\":\"bad\"}]}")))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("bad");
    }

    @Test
    void otherSuccessStatusOnSubmitIsRejected() {
        for (var status : List.of(200, 201, 204)) {
            assertThatThrownBy(() -> AsyncResponses.toHandle("Api#bulk()",
                    response(status, Map.of("Location", "http://host/bulk/status/abc"), null)))
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessage("expected 202 Accepted, got " + status);
        }
    }

    @Test
    void awaitIsGenericInTheResultType() {
        var states = new ArrayDeque<AsyncStatus>(List.of(
                new AsyncStatus.Running(new BaseOperationResult(List.of(), ExecutionState.RUNNING, false)),
                new AsyncStatus.Finished()));

        String result = AsyncResponses.await(states::pop, () -> "operation-result",
                Duration.ofSeconds(5), Duration.ofMillis(1));

        assertThat(result).isEqualTo("operation-result");
        assertThat(states).isEmpty();
    }

    @Test
    void statusRunningAndFinished() {
        var running = AsyncResponses.toStatus("Api#status()",
                response(200, "{\"executionState\":\"Running\",\"success\":false,\"messages\":[]}"));
        var finished = AsyncResponses.toStatus("Api#status()",
                response(302, Map.of("Location", "/bulk/result/abc"), null));

        assertThat(running).isInstanceOfSatisfying(AsyncStatus.Running.class,
                r -> assertThat(r.result().executionState()).isEqualTo(ExecutionState.RUNNING));
        assertThat(finished).isInstanceOf(AsyncStatus.Finished.class);
        assertThatThrownBy(() -> AsyncResponses.toStatus("Api#status()", response(404, null)))
                .isInstanceOf(NotFoundException.class);
    }

    @Test
    void resultSuccessAndFailure() {
        var ok = AsyncResponses.toBulkResult("Api#result()", response(204, null));
        var failed = AsyncResponses.toBulkResult("Api#result()",
                response(400, "{\"messages\":[{\"messageType\":\"Error\",\"text\":\"element 2 invalid\"}]}"));

        assertThat(ok.success()).isTrue();
        assertThat(ok.messages()).isEmpty();
        assertThat(failed.success()).isFalse();
        assertThat(failed.messages()).extracting("text").containsExactly("element 2 invalid");
        assertThatThrownBy(() -> AsyncResponses.toBulkResult("Api#result()", response(404, null)))
                .isInstanceOf(NotFoundException.class);
    }

    @Test
    void awaitPollsUntilFinished() {
        var states = new ArrayDeque<AsyncStatus>(List.of(
                new AsyncStatus.Running(new BaseOperationResult(List.of(), ExecutionState.RUNNING, false)),
                new AsyncStatus.Running(new BaseOperationResult(List.of(), ExecutionState.RUNNING, false)),
                new AsyncStatus.Finished()));

        var result = AsyncResponses.await(states::pop, () -> new BulkResult(true, List.of()),
                Duration.ofSeconds(5), Duration.ofMillis(1));

        assertThat(result.success()).isTrue();
        assertThat(states).isEmpty();
    }

    @Test
    void awaitTimesOut() {
        var running = new AsyncStatus.Running(new BaseOperationResult(List.of(), ExecutionState.RUNNING, false));

        assertThatThrownBy(() -> AsyncResponses.await(() -> running, () -> new BulkResult(true, List.of()),
                Duration.ofMillis(30), Duration.ofMillis(5)))
                .isInstanceOf(AsyncTimeoutException.class);
    }

    @Test
    void fromLocationHandlesVariants() {
        assertThat(AsyncHandle.fromLocation("http://host:8080/api/v3.1/bulk/status/abc").handleId()).isEqualTo("abc");
        assertThat(AsyncHandle.fromLocation("bulk/status/abc").handleId()).isEqualTo("abc");
        assertThat(AsyncHandle.fromLocation("http://host/bulk/status/abc///").handleId()).isEqualTo("abc");
        assertThat(AsyncHandle.fromLocation("http://host/bulk/status/abc?x=1&y=2#f").handleId()).isEqualTo("abc");
    }

    @Test
    void fromLocationRejectsMissingPath() {
        for (var bad : new String[] {null, "", "  ", "http://host", "http://host/", "/"}) {
            assertThatThrownBy(() -> AsyncHandle.fromLocation(bad))
                    .as("location %s", bad)
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining("Location");
        }
    }

    @Test
    void followedRedirectIsDetected() {
        assertThatThrownBy(() -> AsyncResponses.toStatus("Api#status()", response(204, null)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("async status redirect was followed; the status API must be created with followRedirects=false");
    }

    @Test
    void nonResultBadRequestBodyBecomesFallbackMessage() {
        var failed = AsyncResponses.toBulkResult("Api#result()", response(400, "<html>boom</html>"));

        assertThat(failed.success()).isFalse();
        assertThat(failed.messages()).extracting("text").containsExactly("<html>boom</html>");
    }

    @Test
    void fallbackMessageIsTruncatedTo500Chars() {
        var failed = AsyncResponses.toBulkResult("Api#result()", response(400, "x".repeat(2000)));

        assertThat(failed.messages()).hasSize(1);
        assertThat(failed.messages().get(0).text()).hasSize(500);
    }

    @Test
    void emptyBadRequestBodyHasNoMessages() {
        assertThat(AsyncResponses.toBulkResult("Api#result()", response(400, null)).messages()).isEmpty();
    }

    @Test
    void unknownExecutionStateMapsToUnknown() throws Exception {
        var result = org.eclipse.slm.aas.clients.core.http.AasJson.mapper()
                .readValue("{\"executionState\":\"Paused\"}", BaseOperationResult.class);

        assertThat(result.executionState()).isEqualTo(ExecutionState.UNKNOWN);
    }

    @Test
    void awaitRejectsInvalidArguments() {
        java.util.function.Supplier<AsyncStatus> status = AsyncStatus.Finished::new;
        java.util.function.Supplier<BulkResult> result = () -> new BulkResult(true, List.of());

        assertThatThrownBy(() -> AsyncResponses.await(status, result, null, Duration.ofMillis(1)))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> AsyncResponses.await(status, result, Duration.ofSeconds(1), null))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> AsyncResponses.await(status, result, Duration.ofSeconds(1), Duration.ZERO))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> AsyncResponses.await(status, result, Duration.ofSeconds(1), Duration.ofMillis(-1)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> AsyncResponses.await(status, result, Duration.ofMillis(-1), Duration.ofMillis(1)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void finalExecutionStateEndsAwait() {
        for (var state : List.of(ExecutionState.COMPLETED, ExecutionState.FAILED,
                ExecutionState.CANCELED, ExecutionState.TIMEOUT)) {
            var running = new AsyncStatus.Running(new BaseOperationResult(List.of(), state, true));

            var result = AsyncResponses.await(() -> running, () -> new BulkResult(true, List.of()),
                    Duration.ofSeconds(5), Duration.ofMillis(1));

            assertThat(result.success()).as(state.name()).isTrue();
        }
    }

    @Test
    void timeoutMessageContainsLastExecutionState() {
        var running = new AsyncStatus.Running(new BaseOperationResult(List.of(), ExecutionState.INITIATED, false));

        assertThatThrownBy(() -> AsyncResponses.await(() -> running, () -> new BulkResult(true, List.of()),
                Duration.ofMillis(20), Duration.ofMillis(5)))
                .isInstanceOf(AsyncTimeoutException.class)
                .hasMessageContaining("Initiated");
    }

    @Test
    void awaitDoesNotOvershootDeadlineWithLongPollInterval() {
        var running = new AsyncStatus.Running(new BaseOperationResult(List.of(), ExecutionState.RUNNING, false));
        var start = System.nanoTime();

        assertThatThrownBy(() -> AsyncResponses.await(() -> running, () -> new BulkResult(true, List.of()),
                Duration.ofMillis(50), Duration.ofSeconds(30)))
                .isInstanceOf(AsyncTimeoutException.class);

        assertThat(Duration.ofNanos(System.nanoTime() - start)).isLessThan(Duration.ofSeconds(5));
    }
}
