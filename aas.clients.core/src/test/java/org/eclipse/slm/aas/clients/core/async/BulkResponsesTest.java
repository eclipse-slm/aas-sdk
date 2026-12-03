package org.eclipse.slm.aas.clients.core.async;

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

class BulkResponsesTest {

    @Test
    void acceptedResponseYieldsHandleFromLocation() {
        var handle = BulkResponses.toHandle("Api#bulk()",
                response(202, Map.of("Location", "http://host/api/v3.1/bulk/status/aGFuZGxlLTE"), null));

        assertThat(handle.handleId()).isEqualTo("aGFuZGxlLTE");
    }

    @Test
    void relativeLocationWorksToo() {
        assertThat(BulkHandle.fromLocation("bulk/status/abc/").handleId()).isEqualTo("abc");
        assertThat(BulkHandle.fromLocation("/bulk/status/abc?x=1").handleId()).isEqualTo("abc");
    }

    @Test
    void acceptedWithoutLocationFails() {
        assertThatThrownBy(() -> BulkResponses.toHandle("Api#bulk()", response(202, null)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Location");
    }

    @Test
    void errorOnSubmitIsThrown() {
        assertThatThrownBy(() -> BulkResponses.toHandle("Api#bulk()",
                response(400, "{\"messages\":[{\"text\":\"bad\"}]}")))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("bad");
    }

    @Test
    void statusRunningAndFinished() {
        var running = BulkResponses.toStatus("Api#status()",
                response(200, "{\"executionState\":\"Running\",\"success\":false,\"messages\":[]}"));
        var finished = BulkResponses.toStatus("Api#status()",
                response(302, Map.of("Location", "/bulk/result/abc"), null));

        assertThat(running).isInstanceOfSatisfying(BulkStatus.Running.class,
                r -> assertThat(r.result().executionState()).isEqualTo(ExecutionState.RUNNING));
        assertThat(finished).isInstanceOf(BulkStatus.Finished.class);
        assertThatThrownBy(() -> BulkResponses.toStatus("Api#status()", response(404, null)))
                .isInstanceOf(NotFoundException.class);
    }

    @Test
    void resultSuccessAndFailure() {
        var ok = BulkResponses.toResult("Api#result()", response(204, null));
        var failed = BulkResponses.toResult("Api#result()",
                response(400, "{\"messages\":[{\"messageType\":\"Error\",\"text\":\"element 2 invalid\"}]}"));

        assertThat(ok.success()).isTrue();
        assertThat(ok.messages()).isEmpty();
        assertThat(failed.success()).isFalse();
        assertThat(failed.messages()).extracting("text").containsExactly("element 2 invalid");
        assertThatThrownBy(() -> BulkResponses.toResult("Api#result()", response(404, null)))
                .isInstanceOf(NotFoundException.class);
    }

    @Test
    void awaitPollsUntilFinished() {
        var states = new ArrayDeque<BulkStatus>(List.of(
                new BulkStatus.Running(new BaseOperationResult(List.of(), ExecutionState.RUNNING, false)),
                new BulkStatus.Running(new BaseOperationResult(List.of(), ExecutionState.RUNNING, false)),
                new BulkStatus.Finished()));

        var result = BulkResponses.await(states::pop, () -> new BulkResult(true, List.of()),
                Duration.ofSeconds(5), Duration.ofMillis(1));

        assertThat(result.success()).isTrue();
        assertThat(states).isEmpty();
    }

    @Test
    void awaitTimesOut() {
        var running = new BulkStatus.Running(new BaseOperationResult(List.of(), ExecutionState.RUNNING, false));

        assertThatThrownBy(() -> BulkResponses.await(() -> running, () -> new BulkResult(true, List.of()),
                Duration.ofMillis(30), Duration.ofMillis(5)))
                .isInstanceOf(AsyncTimeoutException.class);
    }

    @Test
    void fromLocationHandlesVariants() {
        assertThat(BulkHandle.fromLocation("http://host:8080/api/v3.1/bulk/status/abc").handleId()).isEqualTo("abc");
        assertThat(BulkHandle.fromLocation("bulk/status/abc").handleId()).isEqualTo("abc");
        assertThat(BulkHandle.fromLocation("http://host/bulk/status/abc///").handleId()).isEqualTo("abc");
        assertThat(BulkHandle.fromLocation("http://host/bulk/status/abc?x=1&y=2#f").handleId()).isEqualTo("abc");
    }

    @Test
    void fromLocationRejectsMissingPath() {
        for (var bad : new String[] {null, "", "  ", "http://host", "http://host/", "/"}) {
            assertThatThrownBy(() -> BulkHandle.fromLocation(bad))
                    .as("location %s", bad)
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining("Location");
        }
    }

    @Test
    void followedRedirectIsDetected() {
        assertThatThrownBy(() -> BulkResponses.toStatus("Api#status()", response(204, null)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("bulk status redirect was followed; the status API must be created with followRedirects=false");
    }

    @Test
    void nonResultBadRequestBodyBecomesFallbackMessage() {
        var failed = BulkResponses.toResult("Api#result()", response(400, "<html>boom</html>"));

        assertThat(failed.success()).isFalse();
        assertThat(failed.messages()).extracting("text").containsExactly("<html>boom</html>");
    }

    @Test
    void fallbackMessageIsTruncatedTo500Chars() {
        var failed = BulkResponses.toResult("Api#result()", response(400, "x".repeat(2000)));

        assertThat(failed.messages()).hasSize(1);
        assertThat(failed.messages().get(0).text()).hasSize(500);
    }

    @Test
    void emptyBadRequestBodyHasNoMessages() {
        assertThat(BulkResponses.toResult("Api#result()", response(400, null)).messages()).isEmpty();
    }

    @Test
    void unknownExecutionStateMapsToUnknown() throws Exception {
        var result = org.eclipse.slm.aas.clients.core.http.AasJson.mapper()
                .readValue("{\"executionState\":\"Paused\"}", BaseOperationResult.class);

        assertThat(result.executionState()).isEqualTo(ExecutionState.UNKNOWN);
    }

    @Test
    void awaitRejectsInvalidArguments() {
        java.util.function.Supplier<BulkStatus> status = BulkStatus.Finished::new;
        java.util.function.Supplier<BulkResult> result = () -> new BulkResult(true, List.of());

        assertThatThrownBy(() -> BulkResponses.await(status, result, null, Duration.ofMillis(1)))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> BulkResponses.await(status, result, Duration.ofSeconds(1), null))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> BulkResponses.await(status, result, Duration.ofSeconds(1), Duration.ZERO))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> BulkResponses.await(status, result, Duration.ofSeconds(1), Duration.ofMillis(-1)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> BulkResponses.await(status, result, Duration.ofMillis(-1), Duration.ofMillis(1)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void finalExecutionStateEndsAwait() {
        for (var state : List.of(ExecutionState.COMPLETED, ExecutionState.FAILED,
                ExecutionState.CANCELED, ExecutionState.TIMEOUT)) {
            var running = new BulkStatus.Running(new BaseOperationResult(List.of(), state, true));

            var result = BulkResponses.await(() -> running, () -> new BulkResult(true, List.of()),
                    Duration.ofSeconds(5), Duration.ofMillis(1));

            assertThat(result.success()).as(state.name()).isTrue();
        }
    }

    @Test
    void timeoutMessageContainsLastExecutionState() {
        var running = new BulkStatus.Running(new BaseOperationResult(List.of(), ExecutionState.INITIATED, false));

        assertThatThrownBy(() -> BulkResponses.await(() -> running, () -> new BulkResult(true, List.of()),
                Duration.ofMillis(20), Duration.ofMillis(5)))
                .isInstanceOf(AsyncTimeoutException.class)
                .hasMessageContaining("Initiated");
    }

    @Test
    void awaitDoesNotOvershootDeadlineWithLongPollInterval() {
        var running = new BulkStatus.Running(new BaseOperationResult(List.of(), ExecutionState.RUNNING, false));
        var start = System.nanoTime();

        assertThatThrownBy(() -> BulkResponses.await(() -> running, () -> new BulkResult(true, List.of()),
                Duration.ofMillis(50), Duration.ofSeconds(30)))
                .isInstanceOf(AsyncTimeoutException.class);

        assertThat(Duration.ofNanos(System.nanoTime() - start)).isLessThan(Duration.ofSeconds(5));
    }
}
