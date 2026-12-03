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
}
